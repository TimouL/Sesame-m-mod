package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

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
 * 当天后续轮次在入口就跳过。1009 是预期业务失败，不进异常、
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
 * <p>
 * 日志合规（2026-12-22）：只有入口总开关、无内开关，调度层用同一开关码
 * consumeGoldPlay 包一层配置项「签到任务与投币」登记（作用域键含层级，
 * 入口层与配置项层同码不冲突；开关语义不变，关着整段不记）。专项只留
 * 带面包屑的一行最终结果（{@link MagicBoxLog}），过程只进运行，原始返回
 * 只进长诊断；三道门开着被挡记跳过加人话原因（12-18 熔断/间隔只计数
 * 不记行的口径按日志规范改掉）。失败分两档定论：最终档（签到/任务清单/
 * 领奖/投币首页）失败当场出专项最终行，中间步骤（报名/上报/投币抽奖/
 * 广告回执）只交诊断或运行、最终行由所属任务合并出，避免一个任务多行、
 * 计数拆键。预期业务失败（已领取/已签到/达上限类文案、1009 熔断）不进
 * 异常、不双行；其余失败交长诊断进异常。报名/上报的定论先挂起，重拉
 * 清单领到奖同键覆盖成完成，整段结束仍未定论才补出那一行。没拿到响应
 * 记所属任务待处理（不再另起一个「阶段待处理」键）；投币段中途停波由
 * 本段收口定论，已投中的收益照计。成功判定照原样只认 success 字段
 * （不借 MagicBoxLog.success 把 isSuccess 也算成功），风控信号照记。
 * 收益只计服务端回包确认的正数金额。任务逻辑/参数/请求/开关/熔断未动。
 */
public class ConsumeGold {
    private static final String TAG = ConsumeGold.class.getSimpleName();

    /** 当日熔断标记（布尔，按账号落盘、每日重置自动清）。 */
    private static final String FUSE_FLAG = "consumeGold::fuse1009";

    private static final String SIGN_KEY = "消费金签到";
    private static final String PROMO_KEY = "消费金投币";
    private static final String FUSE_KEY = "消费金当日熔断";

    private static final String[] TASK_SCENES = {
            "CG_TASK_LIST", "HOME_NAVIGATION", "CG_SIGNIN_AD_FEEDS",
            "SURPRISE_TASK", "CG_BROWSER_AD_FEEDS"};

    private final int intervalHours;

    /** 本波有没有真正拿到过服务端回包（网络全灭就不写上次运行）。 */
    private boolean sawResponse;

    /**
     * 报名/上报已定论但专项行挂起的任务：键 → {展示名, 桶名, 明细}。
     * 计数当场上报（同键后报覆盖），行等重拉清单定论后只出一次；
     * 领奖接手时撤下，整段结束/停波时补出。
     */
    private final Map<String, String[]> deferredTaskLines = new LinkedHashMap<>();

    public ConsumeGold(int intervalHours) {
        this.intervalHours = intervalHours;
    }

    /** 整波停手信号：1009 熔断或网络没响应。不是异常，不进异常日志。 */
    private static final class StopWave extends RuntimeException {
        /** true=没拿到响应（投币段收口记待处理）；false=1009 熔断（熔断行已出）。 */
        final boolean emptyResponse;

        StopWave(boolean emptyResponse) {
            super(null, null, false, false);
            this.emptyResponse = emptyResponse;
        }
    }

    public void run() {
        boolean force = ExecContext.isForce();
        // 门一：仅收能量时间（魔盒 check() 本来就挡定时轮，这里挡的是
        // 绕过 check 的路；强制执行是用户当场点的，不挡）
        if (Boolean.TRUE.equals(TaskCommon.IS_ENERGY_TIME) && !force) {
            MagicBoxLog.task("消费金", "本轮", Log.Bucket.SKIPPED, "当前为仅收能量时间");
            return;
        }
        boolean fused = Status.hasFlagToday(FUSE_FLAG);
        // 门二：当日熔断。正常轮次直接跳过并记跳过原因；强制执行放行到探针那一步
        if (fused && !force) {
            MagicBoxLog.task(FUSE_KEY, "当日熔断", Log.Bucket.SKIPPED,
                    "今天已被服务端拒绝（1009），整模块停，明天再试");
            return;
        }
        long nowMinutes = System.currentTimeMillis() / 60000L;
        long lastMinutes = Status.consumeGoldLastRunMinutes();
        long elapsed = nowMinutes - lastMinutes;
        // 门三：运行间隔（epoch 分钟，跨午夜照算；时钟回拨出负数就当到期，
        // 别把模块卡死到时钟追上来）
        if (!force && lastMinutes > 0 && elapsed >= 0 && elapsed < intervalHours * 60L) {
            MagicBoxLog.task("消费金间隔未到", "运行间隔", Log.Bucket.SKIPPED,
                    "距上次运行未满" + intervalHours + "小时，还差约"
                            + (intervalHours * 60L - elapsed) + "分钟");
            return;
        }
        try {
            // 签到日历是只读的，先拿它当探针：熔断状态下强制执行也只会
            // 发出这一个请求，成功才清标记
            JSONObject calendar = call(SIGN_KEY, "签到", "签到 · 查签到日历",
                    ConsumeGoldRpcCall.API_SIGNIN_CALENDAR, "请求体为空对象",
                    "签到记失败，其余段照跑；失败冷却一整个间隔", true, false,
                    ConsumeGoldRpcCall.signinCalendar());
            if (calendar == null) {
                // 失败已定论并出专项最终行。熔断状态下探针没成功就到此为止
                // （标记留着）；平时签到段失败不连坐任务和投币，照 F 各段独立
                if (fused) {
                    return;
                }
            } else {
                if (fused) {
                    Status.clearFlag(FUSE_FLAG);
                    MagicBoxLog.runtime("探针已通（服务端不再拒绝），清掉当日熔断，接着跑");
                }
                signin(calendar);
            }
            for (String scene : TASK_SCENES) {
                taskV2Index(scene, 0);
            }
            flushDeferredTaskLines();
            consumeGoldIndex();
        } catch (StopWave stop) {
            // 1009 / 网络没响应：定论已在撞上那一步报过，这里只收口；
            // 先前挂起的任务行补出，别让已定论的任务在专项里查无此人
            flushDeferredTaskLines();
        } catch (TaskCancelledException cancelled) {
            throw cancelled;
        } catch (Throwable t) {
            flushDeferredTaskLines();
            catchReport("消费金", "本轮", "run", t);
        } finally {
            if (sawResponse) {
                Status.markConsumeGoldLastRun(nowMinutes);
            }
        }
    }

    /**
     * 每包回包的统一分类（附三拿 56 条真实回包验过零异常）：
     * 成功交调用方；1009 熔断并停整波；网络没响应停整波下轮再试；
     * 其他业务失败返回 null，调用方其余段照跑（F 原来就是各段独立）。
     * <p>
     * 定论分两档：{@code finalConclusion=true} 是所属内部任务的最终一步，
     * 失败当场出专项最终行并计数，调用方不再另报；false 是中间步骤，
     * 失败只交诊断（预期业务失败只进运行），最终行由所属任务合并出。
     * {@code deferStopConclusion=true} 只给投币段：没拿到响应/熔断停波时
     * 不在这里定论，由投币段收口合并已投中次数出那一行。
     */
    private JSONObject call(String key, String display, String stage, String api,
                            String params, String decision, boolean finalConclusion,
                            boolean deferStopConclusion, String raw) {
        if (raw == null || raw.isEmpty()) {
            if (!deferStopConclusion) {
                MagicBoxLog.task(key, display, Log.Bucket.PENDING,
                        stage + "没拿到响应（网络或登录问题），本波停，下轮再试");
            }
            throw new StopWave(true);
        }
        JSONObject jo;
        try {
            jo = new JSONObject(raw);
        } catch (Throwable t) {
            sawResponse = true;
            if (finalConclusion) {
                MagicBoxLog.failRaw(key, display, stage, api, "NON_JSON_RESPONSE",
                        stage + "回包不是 JSON", raw, decision, false, params);
            } else {
                MagicBoxLog.diagnose(stage, api, "NON_JSON_RESPONSE",
                        stage + "回包不是 JSON", raw, decision, false,
                        params, "回包是 JSON 且 success=true", "回包不是 JSON");
            }
            return null;
        }
        sawResponse = true;
        // 成功判定照原样只认 success；失败分支下面统一记风控信号，
        // 不借 MagicBoxLog.success 把 isSuccess 也算成功（那是改判定）
        if (jo.optBoolean("success")) {
            return jo;
        }
        if (MessageUtil.isRiskCode(jo, "1009")) {
            // 当天正常轮次只会走到这里一次：标记一打，后续轮次在入口就
            // 被挡了。强制探针再撞到会再记一行——那是用户当场点的，该让他看见。
            Status.flagToday(FUSE_FLAG);
            MessageUtil.recordRiskSignal(jo);
            MagicBoxLog.result("服务端拒绝了" + stage + "（1009 "
                    + MessageUtil.readableReason(jo) + "），接口风控严，今天整模块停，明天再试");
            Log.reportTask(FUSE_KEY, Log.Bucket.SKIPPED);
            throw new StopWave(false);
        }
        MessageUtil.recordRiskSignal(jo);
        boolean expected = expectedBusiness(jo);
        if (finalConclusion) {
            // 预期失败的专项行由框架诊断出、这里只报计数；非预期先出
            // 专项失败行再交长诊断进异常。两种都只一行、不双计
            MagicBoxLog.fail(key, display, stage, api, jo, decision, expected, params);
        } else if (expected) {
            // 中间步骤的预期业务失败只进运行：专项最终行等所属任务合并出，
            // 在这里出框架失败行会跟最终行双行
            MagicBoxLog.runtime(stage + "失败（预期业务失败）："
                    + MessageUtil.readableReason(jo) + "；" + decision);
        } else {
            MagicBoxLog.diagnose(stage, api, jo, decision, false, params);
        }
        return null;
    }

    /**
     * 预期业务失败：服务端明确表示已领取/已签到/达上限这类正常态，
     * 不进异常。只认已证实的文案口径（isAlreadyDone 的词表 + 上限类），
     * 其余失败一律按非预期交长诊断，不拿猜的码表把真故障吞掉。
     */
    private static boolean expectedBusiness(JSONObject jo) {
        if (MessageUtil.isAlreadyDone(jo)) {
            return true;
        }
        String reason = MessageUtil.readableReason(jo);
        return reason.contains("上限") || reason.contains("次数用完")
                || reason.contains("已完成") || reason.contains("今日已");
    }

    /** 异常定论：专项失败最终行 + 堆栈进异常 + 计数（同键，reportCatch 不双计）。 */
    private void catchReport(String key, String display, String stage, Throwable t) {
        if (!(t instanceof TaskCancelledException)) {
            MagicBoxLog.task(key, display, Log.Bucket.FAILED,
                    "执行异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        Log.err(TAG, stage + " err:", t);
        MagicBox.reportCatch(key, t);
    }

    /** 报名/上报定论挂起：计数当场上报，专项行等重拉清单定论后只出一次。 */
    private void deferTaskLine(String key, String display, Log.Bucket bucket, String detail) {
        Log.reportTask(key, bucket);
        deferredTaskLines.put(key, new String[]{display, bucket.name(), detail});
    }

    private void flushDeferredTaskLines() {
        for (String[] line : deferredTaskLines.values()) {
            String word = Log.Bucket.SUCCESS.name().equals(line[1]) ? "完成"
                    : Log.Bucket.FAILED.name().equals(line[1]) ? "失败"
                    : Log.Bucket.SKIPPED.name().equals(line[1]) ? "跳过" : "待处理";
            MagicBoxLog.result(line[0] + " " + word
                    + (line[2].isEmpty() ? "" : "：" + line[2]));
        }
        deferredTaskLines.clear();
    }

    /** 签到：日历探针已成功，未签才开箱（F 原逻辑）。 */
    private void signin(JSONObject calendar) {
        try {
            if (calendar.optBoolean("isSignInToday")) {
                MagicBoxLog.task(SIGN_KEY, "签到", Log.Bucket.SKIPPED, "今日已签到");
                return;
            }
            JSONObject jo = call(SIGN_KEY, "签到", "签到 · 开箱",
                    ConsumeGoldRpcCall.API_OPEN_BOX,
                    "bizType=CONSUME_GOLD；boxType=CONSUME_GOLD_SIGN_DATE",
                    "签到记失败，其余段照跑；失败冷却一整个间隔", true, false,
                    ConsumeGoldRpcCall.openBoxAward());
            if (jo == null) {
                return;
            }
            int amount = jo.getInt("amount");
            MagicBoxLog.task(SIGN_KEY, "签到", Log.Bucket.SUCCESS,
                    "开箱获得" + amount + "金币");
            if (amount > 0) {
                Log.addReward("金币", amount);
            }
        } catch (StopWave | TaskCancelledException stop) {
            throw stop;
        } catch (Throwable t) {
            catchReport(SIGN_KEY, "签到", "signin", t);
        }
    }

    private void taskV2Index(String taskSceneCode, int depth) {
        String listKey = "消费金任务清单::" + taskSceneCode;
        String listDisplay = "任务清单（" + taskSceneCode + "）";
        boolean doubleCheck = false;
        boolean acted = false;
        try {
            JSONObject jo = call(listKey, listDisplay, "任务清单 · 拉清单",
                    ConsumeGoldRpcCall.API_TASK_V2_INDEX, "taskSceneCode=" + taskSceneCode,
                    "本场景记失败，其余场景照跑；失败冷却一整个间隔", true, false,
                    ConsumeGoldRpcCall.taskV2Index(taskSceneCode));
            if (jo == null) {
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
                String display = "任务[" + title + "]";
                if ("TO_RECEIVE".equals(taskStatus)) {
                    acted = true;
                    taskV2TriggerReceive(taskId, title, key);
                } else if ("NONE_SIGNUP".equals(taskStatus)) {
                    acted = true;
                    boolean signUpOk = trigger(key, display, "任务[" + title + "] · 报名",
                            "triggerAction=SIGN_UP；taskId=服务端下发（原文不记）",
                            ConsumeGoldRpcCall.taskV2TriggerSignUp(taskId));
                    Thread.sleep(1000L);
                    // F 原来不管报名成没成都要上报，这里照发，只是定论看两步
                    boolean sendOk = trigger(key, display, "任务[" + title + "] · 上报",
                            "triggerAction=SEND；taskId=服务端下发（原文不记）",
                            ConsumeGoldRpcCall.taskV2TriggerSend(taskId));
                    // 定论先挂起：重拉清单领到奖同键覆盖成完成，只出最终一行
                    deferTaskLine(key, display,
                            signUpOk && sendOk ? Log.Bucket.PENDING : Log.Bucket.FAILED,
                            signUpOk && sendOk ? "已报名并上报，领奖待确认"
                                    : !signUpOk && !sendOk ? "报名和上报都失败，详情见诊断"
                                    : !signUpOk ? "报名失败，详情见诊断"
                                    : "上报失败，详情见诊断");
                    doubleCheck = true;
                } else if ("SIGNUP_COMPLETE".equals(taskStatus)) {
                    acted = true;
                    boolean sendOk = trigger(key, display, "任务[" + title + "] · 上报",
                            "triggerAction=SEND；taskId=服务端下发（原文不记）",
                            ConsumeGoldRpcCall.taskV2TriggerSend(taskId));
                    deferTaskLine(key, display,
                            sendOk ? Log.Bucket.PENDING : Log.Bucket.FAILED,
                            sendOk ? "已上报，领奖待确认" : "上报失败，详情见诊断");
                    doubleCheck = true;
                }
            }
            if (doubleCheck && depth < 1) {
                taskV2Index(taskSceneCode, depth + 1);
            } else if (!acted && depth == 0) {
                // 清单拉到了但没可做的（空的或全做完了）：明说跳过，
                // 别让这一段在计数里查无此人
                MagicBoxLog.task(listKey, listDisplay, Log.Bucket.SKIPPED,
                        "本场景无可做任务");
            }
        } catch (StopWave | TaskCancelledException stop) {
            throw stop;
        } catch (Throwable t) {
            catchReport(listKey, listDisplay, "taskV2Index", t);
        }
    }

    /** 报名/上报这类没奖励的 trigger：中间步骤，只看成没成，失败材料 call() 已交诊断/运行。 */
    private boolean trigger(String key, String display, String stage, String params,
                            String raw) {
        return call(key, display, stage, ConsumeGoldRpcCall.API_TASK_V2_TRIGGER, params,
                "本任务记失败或待确认，其余任务照跑；失败冷却一整个间隔",
                false, false, raw) != null;
    }

    private void taskV2TriggerReceive(String taskId, String name, String key) {
        String display = "任务[" + name + "]";
        // 领奖接手定论：先撤下报名/上报挂起的行，最终只出领奖这一行
        deferredTaskLines.remove(key);
        try {
            JSONObject jo = call(key, display, "任务[" + name + "] · 领奖",
                    ConsumeGoldRpcCall.API_TASK_V2_TRIGGER,
                    "triggerAction=RECEIVE；taskId=服务端下发（原文不记）",
                    "本任务记失败，其余任务照跑；失败冷却一整个间隔", true, false,
                    ConsumeGoldRpcCall.taskV2TriggerReceive(taskId));
            if (jo == null) {
                return;
            }
            int receiveAmount = jo.getInt("receiveAmount");
            MagicBoxLog.task(key, display, Log.Bucket.SUCCESS,
                    "获得" + receiveAmount + "消费金");
            if (receiveAmount > 0) {
                Log.addReward("消费金", receiveAmount);
            }
        } catch (StopWave | TaskCancelledException stop) {
            throw stop;
        } catch (Throwable t) {
            catchReport(key, display, "taskV2TriggerReceive", t);
        }
    }

    private void consumeGoldIndex() {
        int ok = 0;
        int failed = 0;
        long total = 0;
        try {
            JSONObject jo = call(PROMO_KEY, "投币抽奖", "投币抽奖 · 查首页",
                    ConsumeGoldRpcCall.API_INDEX, "appSource=consumeGold",
                    "投币记失败；失败冷却一整个间隔", true, true,
                    ConsumeGoldRpcCall.consumeGoldIndex());
            if (jo == null) {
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
                MagicBoxLog.task(PROMO_KEY, "投币抽奖", Log.Bucket.SKIPPED,
                        "无可用投币次数");
                return;
            }
            MagicBoxLog.runtime("可用投币次数" + tokenLeftAmount + "，开始投币抽奖");
            for (int j = 0; j < tokenLeftAmount; j++) {
                JSONObject promo = call(PROMO_KEY, "投币抽奖", "投币抽奖 · 投币",
                        ConsumeGoldRpcCall.API_PROMO_TRIGGER, "appSource=consumeGold",
                        "本次投币记失败，剩余次数照投；失败冷却一整个间隔",
                        false, true, ConsumeGoldRpcCall.promoTrigger());
                if (promo == null) {
                    failed++;
                    continue;
                }
                JSONObject prize = promo.getJSONObject("homePromoPrizeInfoDTO");
                int quantity = prize.getInt("quantity");
                ok++;
                total += quantity;
                MagicBoxLog.runtime("第" + (j + 1) + "次投币抽奖获得" + quantity + "消费金");
                JSONObject ad = prize.optJSONObject("promoAdvertisementInfo");
                if (ad != null) {
                    String outBizNo = ad.optString("outBizNo", "");
                    if (!outBizNo.isEmpty()) {
                        // 广告回执 F 原来不看结果；这里照样不单独定论，
                        // 但回包过一遍分类——1009 在这一步撞上也得熔断停波
                        call(PROMO_KEY, "投币抽奖", "投币抽奖 · 广告回执",
                                ConsumeGoldRpcCall.API_ADVERTISEMENT,
                                "type=HOME_PROMO_ADVERTISEMENT；outBizNo=服务端下发（原文不记）",
                                "广告回执失败不影响已投中结果；失败冷却一整个间隔",
                                false, true, ConsumeGoldRpcCall.advertisement(outBizNo));
                    }
                }
            }
            // 投币整段一个定论：有成功算完成（失败次数写进明细），全灭才失败
            if (ok > 0) {
                MagicBoxLog.task(PROMO_KEY, "投币抽奖", Log.Bucket.SUCCESS,
                        "成功" + ok + "次，共" + total + "消费金"
                                + (failed > 0 ? "；失败" + failed + "次" : ""));
            } else {
                MagicBoxLog.task(PROMO_KEY, "投币抽奖", Log.Bucket.FAILED,
                        "投币抽奖全部失败（" + failed + "次），详情见诊断");
            }
            if (total > 0) {
                Log.addReward("消费金", total);
            }
        } catch (StopWave stop) {
            // 中途熔断/断网：已经投中的币别丢（服务端确认过的收益和成功数），
            // 本段收口出投币最终一行；一币未投中又撞熔断的，熔断行已出不另定论
            if (ok > 0) {
                MagicBoxLog.task(PROMO_KEY, "投币抽奖", Log.Bucket.SUCCESS,
                        "成功" + ok + "次，共" + total + "消费金"
                                + (failed > 0 ? "；失败" + failed + "次" : "")
                                + "，随后本波中断");
                if (total > 0) {
                    Log.addReward("消费金", total);
                }
            } else if (stop.emptyResponse) {
                MagicBoxLog.task(PROMO_KEY, "投币抽奖", Log.Bucket.PENDING,
                        "没拿到响应（网络或登录问题），本波停，下轮再试");
            }
            throw stop;
        } catch (TaskCancelledException cancelled) {
            if (total > 0) {
                Log.addReward("消费金", total);
            }
            throw cancelled;
        } catch (Throwable t) {
            if (total > 0) {
                Log.addReward("消费金", total);
            }
            catchReport(PROMO_KEY, "投币抽奖", "consumeGoldIndex", t);
        }
    }
}
