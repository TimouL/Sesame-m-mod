package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 消费金：原样移植 Sesame-F ConsumeGold（2026-12-12），2026-12-18 恢复并加熔断。
 * <p>
 * 先说清事实，免得以后又被「从没成功」带偏：这个模块 12-12 分身真机跑通过——
 * 签到开箱 +10 金币、投 5 币抽 9 次共 +130（other.2026-12-12.log 18:37）；
 * 12-16~18 换成每个接口都回网关 1009「访问被拒绝」，用户确认官方页面还在、
 * 就是接口风控严，原因没查清（XR 不做消费金，没成功抓包可对照；Lovesky
 * 真机同样吃 1009）。所以恢复的定位是：默认关，开着的时候一天最多撞一次
 * 1009 就整模块停，哪天服务端放行了它自己就能跑，不用再发一版。
 * <p>
 * 适配与 12-18 的改法（方案 log-review-fix-plan 附二第 3 点 + 附三验证，
 * 56 条真实回包新解析零异常）：
 * <ul>
 * <li>F 里是 OTHER 分组独立模块、无配置项，check() 用 RuntimeInfo 做 6 小时
 * 间隔 + 能量时间不跑；魔盒里入口开关承担启用，间隔是配置项（默认 6 小时
 * 照 F）。签到/任务/投币的业务逻辑照 F 原文，请求参数一字没动。</li>
 * <li><b>1009 当日熔断</b>：任一接口回码 1009（{@link MessageUtil#isRiskCode}
 * 只认码不混文案），整波立刻停、打当日布尔标记、只记一行人话 + 风控日志一条；
 * 当天后续轮次在入口就跳过、只计数不记行。1009 是预期业务失败，不进异常、
 * 不打堆栈（桥层也声明了消费金族调用方自判，见 RpcBridge）。</li>
 * <li><b>三道门与强制执行</b>：能量时间 / 当日熔断 / 运行间隔。强制执行
 * 跳过能量时间与间隔；熔断关着时强制只发一个只读探针（签到日历），
 * 探成功才清标记并接着跑，探到 1009 或别的失败标记都留着。</li>
 * <li><b>间隔跨午夜</b>：上次运行存 epoch 分钟（Status 跨天保留字段，
 * 抄 decorationWeek），不再用当日标记——23:00 跑过，午夜重置后间隔不失效。
 * 跑完一波、撞 1009、业务失败都写上次运行（失败也冷却一整个间隔）；
 * 网络没响应不写，下轮再试。</li>
 * <li>解析全走 opt* + 共用分类，原来失败分支 {@code getString("resultDesc")}
 * 抛 JSONException 的路没了；真结构异常（成功回包缺业务字段）保留堆栈。
 * 计数按日志规范上报：签到、每个任务、投币分别定论，服务端确认的奖励
 * 才进收益。</li>
 * </ul>
 * 一处有意偏离 F：任务报名后重拉清单 F 是无界递归，状态一直不翻转会无限
 * 递归；这里最多重拉一次（12-12 实跑一轮就够），下个间隔还会再来。
 */
public class ConsumeGold {
    private static final String TAG = ConsumeGold.class.getSimpleName();

    /** 当日熔断标记（布尔，按账号落盘、每日重置自动清）。 */
    private static final String FUSE_FLAG = "consumeGold::fuse1009";

    private static final String[] TASK_SCENES = {
            "CG_TASK_LIST", "HOME_NAVIGATION", "CG_SIGNIN_AD_FEEDS",
            "SURPRISE_TASK", "CG_BROWSER_AD_FEEDS"};

    private final int intervalHours;

    /** 本波有没有真正拿到过服务端回包（网络全灭就不写上次运行）。 */
    private boolean sawResponse;

    public ConsumeGold(int intervalHours) {
        this.intervalHours = intervalHours;
    }

    /** 整波停手信号：1009 熔断或网络没响应。不是异常，不进异常日志。 */
    private static final class StopWave extends RuntimeException {
        StopWave() {
            super(null, null, false, false);
        }
    }

    public void run() {
        boolean force = ExecContext.isForce();
        // 门一：仅收能量时间（魔盒 check() 本来就挡定时轮，这里挡的是
        // 绕过 check 的路；强制执行是用户当场点的，不挡）
        if (Boolean.TRUE.equals(TaskCommon.IS_ENERGY_TIME) && !force) {
            Log.taskSkipped("消费金", "当前为仅收能量时间");
            return;
        }
        boolean fused = Status.hasFlagToday(FUSE_FLAG);
        // 门二：当日熔断。正常轮次直接跳过、只计数不记行（熔断那行当天
        // 已经记过了，每轮再喊一遍就是刷屏）；强制执行放行到探针那一步
        if (fused && !force) {
            Log.reportTask("消费金当日熔断", Log.Bucket.SKIPPED);
            return;
        }
        long nowMinutes = System.currentTimeMillis() / 60000L;
        long lastMinutes = Status.getConsumeGoldLastRunEpochMinutes();
        long elapsed = nowMinutes - lastMinutes;
        // 门三：运行间隔（epoch 分钟，跨午夜照算；时钟回拨出负数就当到期，
        // 别把模块卡死到时钟追上来）
        if (!force && lastMinutes > 0 && elapsed >= 0 && elapsed < intervalHours * 60L) {
            Log.reportTask("消费金间隔未到", Log.Bucket.SKIPPED);
            return;
        }
        try {
            // 签到日历是只读的，先拿它当探针：熔断状态下强制执行也只会
            // 发出这一个请求，成功才清标记
            JSONObject calendar = call("签到日历", ConsumeGoldRpcCall.API_SIGNIN_CALENDAR,
                    ConsumeGoldRpcCall.signinCalendar());
            if (calendar == null) {
                // 业务失败已交诊断。熔断状态下探针没成功就到此为止
                // （标记留着）；平时签到段失败不连坐任务和投币，照 F 各段独立
                Log.reportTask("消费金签到", false);
                if (fused) {
                    return;
                }
            } else {
                if (fused) {
                    Status.clearFlag(FUSE_FLAG);
                    Log.magicBox("消费金✅探针已通（服务端不再拒绝），清掉当日熔断，接着跑");
                }
                signin(calendar);
            }
            for (String scene : TASK_SCENES) {
                taskV2Index(scene, 0);
            }
            consumeGoldIndex();
        } catch (StopWave stop) {
            // 1009 / 网络没响应：定论已在撞上那一步报过，这里只收口
        } catch (TaskCancelledException cancelled) {
            throw cancelled;
        } catch (Throwable t) {
            Log.err(TAG, "run err:", t);
            MagicBox.reportCatch("消费金", t);
        } finally {
            if (sawResponse) {
                Status.setConsumeGoldLastRunEpochMinutes(nowMinutes);
            }
        }
    }

    /**
     * 每包回包的统一分类（附三拿 56 条真实回包验过零异常）：
     * 成功交调用方；1009 熔断并停整波；网络没响应停整波下轮再试；
     * 其他业务失败交诊断（带接口名/错误码/原始返回）后返回 null，
     * 调用方报这一段失败、其余段照跑（F 原来就是各段独立）。
     */
    private JSONObject call(String stage, String api, String raw) {
        if (raw == null || raw.isEmpty()) {
            Log.magicBox("消费金⏳" + stage + "没拿到响应（网络或登录问题），本波停，下轮再试");
            Log.reportTask("消费金" + stage, Log.Bucket.PENDING);
            throw new StopWave();
        }
        JSONObject jo;
        try {
            jo = new JSONObject(raw);
        } catch (Throwable t) {
            sawResponse = true;
            Log.diagnosis("消费金" + stage, api, "", stage + "回包不是 JSON",
                    raw, "本段记失败，其余段照跑", false);
            return null;
        }
        sawResponse = true;
        if (jo.optBoolean("success")) {
            return jo;
        }
        if (MessageUtil.isRiskCode(jo, "1009")) {
            // 当天正常轮次只会走到这里一次：标记一打，后续轮次在入口就
            // 被挡了。强制探针再撞到会再记一行——那是用户当场点的，该让他看见。
            Status.flagToday(FUSE_FLAG);
            MessageUtil.recordRiskSignal(jo);
            Log.magicBox("消费金⏭️服务端拒绝了" + stage + "（1009 "
                    + MessageUtil.readableReason(jo) + "），接口风控严，今天整模块停，明天再试");
            Log.reportTask("消费金当日熔断", Log.Bucket.SKIPPED);
            throw new StopWave();
        }
        MessageUtil.recordRiskSignal(jo);
        String code = MessageUtil.errorCode(jo);
        Log.diagnosis("消费金" + stage, api, code,
                stage + "失败：" + MessageUtil.readableReason(jo),
                raw, "本段记失败，其余段照跑；失败冷却一整个间隔", false,
                1, -1L, "", "success=true", code.isEmpty() ? "响应无错误码" : "错误码=" + code);
        return null;
    }

    /** 签到：日历探针已成功，未签才开箱（F 原逻辑）。 */
    private void signin(JSONObject calendar) {
        try {
            if (calendar.optBoolean("isSignInToday")) {
                Log.reportTask("消费金签到", Log.Bucket.SKIPPED);
                return;
            }
            JSONObject jo = call("签到开箱", ConsumeGoldRpcCall.API_OPEN_BOX,
                    ConsumeGoldRpcCall.openBoxAward());
            if (jo == null) {
                Log.reportTask("消费金签到", false);
                return;
            }
            int amount = jo.getInt("amount");
            Log.magicBox("消费金签到💰[" + amount + "金币]");
            Log.reportTask("消费金签到", true);
            Log.addReward("金币", amount);
        } catch (StopWave | TaskCancelledException stop) {
            throw stop;
        } catch (Throwable t) {
            Log.err(TAG, "signin err:", t);
            MagicBox.reportCatch("消费金签到", t);
        }
    }

    private void taskV2Index(String taskSceneCode, int depth) {
        boolean doubleCheck = false;
        boolean acted = false;
        try {
            JSONObject jo = call("任务清单" + taskSceneCode, ConsumeGoldRpcCall.API_TASK_V2_INDEX,
                    ConsumeGoldRpcCall.taskV2Index(taskSceneCode));
            if (jo == null) {
                Log.reportTask("消费金任务清单::" + taskSceneCode, false);
                return;
            }
            JSONArray taskList = jo.optJSONArray("taskList");
            if (taskList == null) {
                taskList = new JSONArray();
            }
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject item = taskList.optJSONObject(i);
                JSONObject extInfo = item == null ? null : item.optJSONObject("extInfo");
                if (extInfo == null) {
                    continue;
                }
                String taskStatus = extInfo.optString("taskStatus", "");
                String title = extInfo.optString("title", taskSceneCode);
                String taskId = extInfo.optString("actionBizId", "");
                if (taskId.isEmpty()) {
                    continue;
                }
                String key = "消费金任务::" + taskSceneCode + "::" + taskId;
                if ("TO_RECEIVE".equals(taskStatus)) {
                    acted = true;
                    taskV2TriggerReceive(taskId, title, key);
                } else if ("NONE_SIGNUP".equals(taskStatus)) {
                    acted = true;
                    boolean ok = trigger("任务报名[" + title + "]",
                            ConsumeGoldRpcCall.taskV2TriggerSignUp(taskId));
                    Thread.sleep(1000L);
                    // F 原来不管报名成没成都要上报，这里照发，只是定论看两步
                    ok = trigger("任务上报[" + title + "]",
                            ConsumeGoldRpcCall.taskV2TriggerSend(taskId)) && ok;
                    // 上报成功先记待处理，重拉清单领到奖会同键覆盖成成功
                    Log.reportTask(key, ok ? Log.Bucket.PENDING : Log.Bucket.FAILED);
                    doubleCheck = true;
                } else if ("SIGNUP_COMPLETE".equals(taskStatus)) {
                    acted = true;
                    boolean ok = trigger("任务上报[" + title + "]",
                            ConsumeGoldRpcCall.taskV2TriggerSend(taskId));
                    Log.reportTask(key, ok ? Log.Bucket.PENDING : Log.Bucket.FAILED);
                    doubleCheck = true;
                }
            }
            if (doubleCheck && depth < 1) {
                taskV2Index(taskSceneCode, depth + 1);
            } else if (!acted && depth == 0) {
                // 清单拉到了但没可做的（空的或全做完了）：明说跳过，
                // 别让这一段在计数里查无此人
                Log.reportTask("消费金任务清单::" + taskSceneCode, Log.Bucket.SKIPPED);
            }
        } catch (StopWave | TaskCancelledException stop) {
            throw stop;
        } catch (Throwable t) {
            Log.err(TAG, "taskV2Index err:", t);
            MagicBox.reportCatch("消费金任务清单::" + taskSceneCode, t);
        }
    }

    /** 报名/上报这类没奖励的 trigger：只看成没成，失败材料 call() 已交诊断。 */
    private boolean trigger(String stage, String raw) {
        return call(stage, ConsumeGoldRpcCall.API_TASK_V2_TRIGGER, raw) != null;
    }

    private void taskV2TriggerReceive(String taskId, String name, String key) {
        try {
            JSONObject jo = call("任务领奖[" + name + "]", ConsumeGoldRpcCall.API_TASK_V2_TRIGGER,
                    ConsumeGoldRpcCall.taskV2TriggerReceive(taskId));
            if (jo == null) {
                Log.reportTask(key, false);
                return;
            }
            int receiveAmount = jo.getInt("receiveAmount");
            Log.magicBox("赚消费金💰[" + name + "]#" + receiveAmount);
            Log.reportTask(key, true);
            Log.addReward("消费金", receiveAmount);
        } catch (StopWave | TaskCancelledException stop) {
            throw stop;
        } catch (Throwable t) {
            Log.err(TAG, "taskV2TriggerReceive err:", t);
            MagicBox.reportCatch(key, t);
        }
    }

    private void consumeGoldIndex() {
        int ok = 0;
        long total = 0;
        try {
            JSONObject jo = call("首页", ConsumeGoldRpcCall.API_INDEX,
                    ConsumeGoldRpcCall.consumeGoldIndex());
            if (jo == null) {
                Log.reportTask("消费金投币", false);
                return;
            }
            JSONObject homePromoInfoDTO = jo.getJSONObject("homePromoInfoDTO");
            JSONArray homePromoTokenDTOList = homePromoInfoDTO.getJSONArray("homePromoTokenDTOList");
            int tokenLeftAmount = 0;
            for (int i = 0; i < homePromoTokenDTOList.length(); i++) {
                JSONObject token = homePromoTokenDTOList.getJSONObject(i);
                if ("CONSUME_GOLD".equals(token.optString("tokenType", ""))) {
                    tokenLeftAmount = token.getInt("tokenLeftAmount");
                }
            }
            if (tokenLeftAmount <= 0) {
                Log.reportTask("消费金投币", Log.Bucket.SKIPPED);
                return;
            }
            int failed = 0;
            for (int j = 0; j < tokenLeftAmount; j++) {
                JSONObject promo = call("投币抽奖", ConsumeGoldRpcCall.API_PROMO_TRIGGER,
                        ConsumeGoldRpcCall.promoTrigger());
                if (promo == null) {
                    failed++;
                    continue;
                }
                JSONObject prize = promo.getJSONObject("homePromoPrizeInfoDTO");
                int quantity = prize.getInt("quantity");
                Log.magicBox("赚消费金💰[投5币抽]#" + quantity);
                ok++;
                total += quantity;
                JSONObject ad = prize.optJSONObject("promoAdvertisementInfo");
                if (ad != null) {
                    String outBizNo = ad.optString("outBizNo", "");
                    if (!outBizNo.isEmpty()) {
                        // 广告回执 F 原来不看结果；这里照样不单独定论，
                        // 但回包过一遍分类——1009 在这一步撞上也得熔断停波
                        call("投币广告回执", ConsumeGoldRpcCall.API_ADVERTISEMENT,
                                ConsumeGoldRpcCall.advertisement(outBizNo));
                    }
                }
            }
            // 投币整段一个定论：有成功算成功（失败次数诊断里有），全灭才失败
            Log.reportTask("消费金投币", ok > 0);
            if (failed > 0 && ok > 0) {
                Log.magicBox("消费金投币：成功" + ok + "次、失败" + failed + "次");
            }
            Log.addReward("消费金", total);
        } catch (StopWave stop) {
            // 中途熔断/断网：已经投中的币别丢（服务端确认过的收益和成功数）
            if (ok > 0) {
                Log.reportTask("消费金投币", true);
                Log.addReward("消费金", total);
            }
            throw stop;
        } catch (TaskCancelledException cancelled) {
            throw cancelled;
        } catch (Throwable t) {
            Log.err(TAG, "consumeGoldIndex err:", t);
            MagicBox.reportCatch("消费金投币", t);
        }
    }
}
