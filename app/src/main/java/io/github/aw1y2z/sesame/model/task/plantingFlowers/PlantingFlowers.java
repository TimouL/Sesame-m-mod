/*
 * 种花大作战：移植自 Sesame-F plantingFlowers（上游 Xu/Sure-Xu），原样移植，
 * 仅改包名/导入。
 * 2026-12-11：从 OTHER 分组搬进魔盒（MagicBox 一级入口 plantingFlowersPlay，
 * 默认关）；本类改成普通执行器（不再是 ModelTask），配置字段收进 MagicBox，
 * 入口开关由 MagicBox.run() 把关，4 小时间隔门控见本类 run() 开头。
 * 日志（2026-12-22 合规）：入口/配置项开始完成行归框架（Log.entry/configItem），
 * 本类不自造开始/完成/本轮完成行；专项只留带面包屑的一行最终结果
 * （MagicBoxLog.task/result），过程只进运行，原始返回只进长诊断，
 * 预期业务情况（已领/上限/水滴不足等）记跳过不进异常；收益只认跑前跑后
 * 生长态差值（服务端确认），逐项 +feeds 只写进结果行、不另计收益防双计；
 * token/口令/完整用户标识不进任何日志。
 * 全周期文档：xr-reverse mod/移植-F-种花大作战-移植全周期.md。
 */
package io.github.aw1y2z.sesame.model.task.plantingFlowers;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.model.task.magicbox.MagicBoxLog;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

/** 种花大作战执行器（魔盒入口）：配置值由 MagicBox 构造时传入。 */
public class PlantingFlowers {

    private static final String TAG = PlantingFlowers.class.getSimpleName();

    /** 主流程执行间隔（毫秒） */
    private static final long RUN_INTERVAL = 4 * 60 * 60 * 1000L;
    /** 日常任务黑名单 taskType */
    private static final int TASK_TYPE_BLACK_MIN = 17;
    private static final int TASK_TYPE_BLACK_MAX = 25;
    /** 口令池 key */
    private static final String ASSIST_KEY = "PlantingFlowersShare";

    private final ModelTask owner;
    private final boolean shareEnable;
    private final String manualToken;
    private final String manualSecret;
    private final String assistListUrl;
    private final String assistPushUrl;
    private final String recordPushUrl;

    public PlantingFlowers(ModelTask owner, boolean shareEnable, String manualToken, String manualSecret,
                           String assistListUrl, String assistPushUrl, String recordPushUrl) {
        this.owner = owner;
        this.shareEnable = shareEnable;
        this.manualToken = manualToken;
        this.manualSecret = manualSecret;
        this.assistListUrl = assistListUrl;
        this.assistPushUrl = assistPushUrl;
        this.recordPushUrl = recordPushUrl;
    }

    // 本轮计数（只进运行日志的差值汇总行，框架完成行另有任务计数与收益）
    private int roundTasksDone;
    private int roundDrawsDone;
    private int roundHelpsDone;
    /**
     * 收花豆一轮调三次（助力后/浇水后/轮末），只在 flushCollectBeans 出一行
     * 最终结果：成功最优先，后面的「没得收」不能把成功覆盖成跳过；
     * 服务端回了话（没得收）比无响应更定论，覆盖先前的失败。
     */
    private Log.Bucket beansOutcome;
    private String beansDetail;
    private boolean beansException;
    /** 最近一次查生长态的原始响应：queryDevelop 只回 obj，失败诊断要带原始返回。 */
    private JSONObject lastDevelopRes;

    /** catch 定论：代际作废单列中断，其余记失败（与 MagicBox.reportCatch 同口径，本类不在 magicbox 包里）。 */
    private static void reportCatch(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            Log.reportTask(key, false);
        }
    }

    /** catch 一行最终结果 + 计数：代际作废不记失败行，只标中断。调用方随后 Log.err 记堆栈。 */
    private static void catchTask(String key, String display, Throwable t) {
        if (!(t instanceof TaskCancelledException)) {
            MagicBoxLog.task(key, display, Log.Bucket.FAILED, "执行异常，详情见异常日志");
        }
        reportCatch(key, t);
    }

    /** 厂商拒绝文案：message/data.message 优先，通用 readableReason 不读 message 字段。 */
    private static String reasonOf(JSONObject res) {
        String msg = PlantingFlowersRpcCall.extractMessage(res);
        if (!msg.isEmpty() && !"null".equals(msg)) {
            return msg;
        }
        return MagicBoxLog.messageOf(res);
    }

    /**
     * 内部任务失败定论：专项一行最终结果 + 长诊断（原始返回只进诊断，框架脱敏截断）。
     * 厂商成功判定是 code==200（isOk），不是 success 布尔，MagicBoxLog.success 不适用。
     * 含口令的响应（登录/取口令/助力）调用方不得把原始返回传进来，改传码+文案摘要。
     */
    private static void fail(String key, String display, String stage, String api,
                             JSONObject res, String decision, String params) {
        MagicBoxLog.failRaw(key, display, stage, api, MagicBoxLog.codeOf(res), reasonOf(res),
                res == null ? "" : res.toString(), decision, false, params);
    }

    /** 同 {@link #fail}，但失败文案由调用方给（响应缺 obj 等结构问题，服务端文案说不清）。 */
    private static void failMsg(String key, String display, String stage, String api,
                                JSONObject res, String message, String decision, String params) {
        MagicBoxLog.failRaw(key, display, stage, api, MagicBoxLog.codeOf(res), message,
                res == null ? "" : res.toString(), decision, false, params);
    }

    /** 完整用户标识不进日志：只留尾 4 位区分好友。 */
    private static String maskId(String id) {
        if (id == null || id.length() <= 4) {
            return "好友";
        }
        return "好友…" + id.substring(id.length() - 4);
    }

    public void run() {
        // 4 小时间隔门控（原 check()）：开着但时间未到，记跳过带原因；入口/配置项
        // 开始完成行归框架，本类不自造。仅收能量时间由 MagicBox.check() 拦。
        long lastRun = RuntimeInfo.getInstance().getLong("plantingFlowers", 0);
        if (System.currentTimeMillis() - lastRun < RUN_INTERVAL) {
            MagicBoxLog.task("自动任务", Log.Bucket.SKIPPED, "距上次运行未满4小时");
            return;
        }
        try {
            RuntimeInfo.getInstance().put("plantingFlowers", System.currentTimeMillis());
            roundTasksDone = 0;
            roundDrawsDone = 0;
            roundHelpsDone = 0;
            beansOutcome = null;
            beansDetail = null;
            beansException = false;

            PlantingFlowersRpcCall.LoginSession session = PlantingFlowersRpcCall.login(manualToken);
            if (session == null) {
                // 登录失败的长诊断已由 PlantingFlowersRpcCall 出（不含 token/口令），这里只定论
                MagicBoxLog.task("种花登录", Log.Bucket.FAILED, "登录失败，详情见异常日志");
                return;
            }
            if (session.uid.isEmpty()) {
                MagicBoxLog.runtime("未获取到 uid，口令池与日常任务将跳过");
            }
            JSONObject devBefore = queryDevelop(session);
            if (devBefore == null) {
                MagicBoxLog.runtime("跑前生长状态未查到，本轮收益差值不计");
            }

            doNewUserReward(session);
            roundHelpsDone = doShareAssist(session);
            collectBeans(session);
            doTomorrowReward(session);
            doSignIn(session);
            doWeeding(session);
            doCloudReward(session);
            doBugWormReward(session);
            doFeedFactory(session);
            roundDrawsDone = doDailyDraw(session);
            roundTasksDone = doTasks(session);
            doAcceleratorCardTasks(session);
            doWatering(session);
            collectBeans(session);
            flushCollectBeans();

            // 本轮结论归框架配置项/入口完成行（按内部任务实际结果定论，不无条件报完成）；
            // 这里只把服务端确认的差值收益报给框架，差值明细进运行日志
            JSONObject devAfter = queryDevelop(session);
            if (devBefore != null && devAfter != null) {
                // 收益只认跑前跑后两次查的差值（服务端确认），分币种；水滴浇掉的是花费，
                // 差值为负时不记负收益，任务预计数更不进收益
                if (beansOf(devAfter) > beansOf(devBefore)) {
                    Log.addReward("花豆", beansOf(devAfter) - beansOf(devBefore));
                }
                if (waterOf(devAfter) > waterOf(devBefore)) {
                    Log.addReward("水滴ml", waterOf(devAfter) - waterOf(devBefore));
                }
                if (cardsOf(devAfter) > cardsOf(devBefore)) {
                    Log.addReward("加速卡", cardsOf(devAfter) - cardsOf(devBefore));
                }
            }
            if (devAfter == null) {
                MagicBoxLog.runtime("跑后生长状态未查到，本轮收益差值不计");
            }
            MagicBoxLog.runtime("本轮差值/计数：" + buildSummary(devBefore, devAfter));
        } catch (Throwable t) {
            // 子方法各自 catch 定论，能逃到这里的是登录/查生长态/汇总等整段异常：
            // 收花豆已攒的定论先出，再给整段记失败，框架完成行不会假报完成
            if (!(t instanceof TaskCancelledException)) {
                flushCollectBeans();
                MagicBoxLog.task("自动任务", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "run err:", t);
            reportCatch("自动任务", t);
        }
    }

    /** 花豆/水滴/加速卡：跑前跑后各查一次生长态，差值就是本轮收益。 */
    private String buildSummary(JSONObject before, JSONObject after) {
        StringBuilder sb = new StringBuilder();
        if (before != null && after != null) {
            sb.append("花豆 ").append(signed(beansOf(after) - beansOf(before))).append(" 颗");
            sb.append(" | 水滴 ").append(signed(waterOf(after) - waterOf(before))).append("ml");
            sb.append(" | 加速卡 ").append(signed(cardsOf(after) - cardsOf(before))).append(" 张");
            sb.append(" | ");
        }
        sb.append("日常任务 ").append(roundTasksDone).append(" 个");
        sb.append(" | 抽奖 ").append(roundDrawsDone).append(" 次");
        sb.append(" | 助力 ").append(roundHelpsDone).append(" 人");
        return sb.toString();
    }

    private static String signed(int n) {
        return n >= 0 ? "+" + n : String.valueOf(n);
    }

    private static int beansOf(JSONObject dev) {
        if (dev == null) {
            return 0;
        }
        int beans = dev.optInt("goldenBeansNumber", -1);
        if (beans < 0) {
            beans = dev.optInt("numberCoffeeBeans", 0);
        }
        return beans;
    }

    private static int waterOf(JSONObject dev) {
        return dev == null ? 0 : dev.optInt("numberWater", 0);
    }

    private static int cardsOf(JSONObject dev) {
        if (dev == null) {
            return 0;
        }
        int cards = dev.optInt("acceleratorCardNumber", -1);
        if (cards < 0) {
            cards = dev.optInt("accelerateCard", 0);
        }
        return cards;
    }

    // ═══════════════════ 新人奖励 ═══════════════════

    private void doNewUserReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/acceleratorCard/newUserReward", "POST",
                    new JSONObject(), session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                MagicBoxLog.task("新人奖励", Log.Bucket.SUCCESS, "新人加速卡奖励已领取");
            } else if (res == null) {
                fail("新人奖励", "新人奖励", "新人奖励 · 领取",
                        "/plantingFlowers/api/acceleratorCard/newUserReward", null,
                        "本轮不确认，下轮再试", "接口=newUserReward");
            } else {
                // 服务端回了话（不是新人/已领）是预期业务情况，记跳过不进异常
                MagicBoxLog.task("新人奖励", Log.Bucket.SKIPPED, reasonOf(res));
            }
        } catch (Throwable t) {
            catchTask("新人奖励", "新人奖励", t);
            Log.err(TAG, "newUserReward err:", t);
        }
    }

    // ═══════════════════ 口令助力（口令池可选） ═══════════════════

    private int doShareAssist(PlantingFlowersRpcCall.LoginSession session) {
        // 口令助力开关关着不记任何行（关着不记）
        String currentAssistKey = "口令助力";
        String currentAssistDisplay = "口令助力";
        int helped = 0;
        try {
            if (!shareEnable) {
                return 0;
            }
            // 1. 获取本账号口令（message 优先，兼容 obj）
            String mySec = null;
            JSONObject secRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/getShareSecret", "POST",
                    new JSONObject(), session.token, session.uid);
            if (secRes != null) {
                String msg = PlantingFlowersRpcCall.extractMessage(secRes);
                if (!msg.isEmpty()) {
                    mySec = msg;
                } else {
                    Object obj = PlantingFlowersRpcCall.extractObjOrArray(secRes);
                    if (obj != null) {
                        mySec = obj.toString();
                    }
                }
            }

            if (mySec == null) {
                // 取口令响应里 message 就是口令本身，原始返回与文案都不进日志
                MagicBoxLog.runtime("未取到本账号口令，不上传口令池");
            }

            // 2. 上传本账号口令至口令池（旁路动作，失败只进运行，不影响助力定论）
            String pushUrl = assistPushUrl;
            if (mySec != null && !pushUrl.isEmpty() && !session.uid.isEmpty()) {
                try {
                    JSONObject map = new JSONObject();
                    map.put("shareId", mySec);
                    PlantingFlowersRpcCall.requestRaw(pushUrl + ASSIST_KEY + "/" + session.uid,
                            "POST", map.toString(), simpleHeaders(session));
                } catch (Throwable t) {
                    MagicBoxLog.runtime("上传本账号口令到口令池失败（口令与地址不记），不影响助力");
                }
            }

            // 3. 检查今日是否已达助力上限
            if (isShareRecallLimited(session)) {
                MagicBoxLog.task("口令助力", Log.Bucket.SKIPPED, "今日助力他人次数已达上限");
                return 0;
            }

            // 4. 获取待助力列表（口令池 URL 直接拼 ASSIST_KEY/uid，响应为 JSON 数组）
            JSONArray targetList = new JSONArray();
            String listUrl = assistListUrl;
            if (!listUrl.isEmpty() && !session.uid.isEmpty()) {
                try {
                    String listStr = PlantingFlowersRpcCall.requestRaw(
                            listUrl + ASSIST_KEY + "/" + session.uid, "GET", null, simpleHeaders(session));
                    if (listStr != null && !listStr.isEmpty()) {
                        Object parsed = new JSONArray(listStr);
                        if (parsed instanceof JSONArray) {
                            targetList = (JSONArray) parsed;
                        }
                    } else {
                        MagicBoxLog.runtime("口令池列表无返回，只用手动口令");
                    }
                } catch (Throwable t) {
                    // 列表里全是好友口令，原始内容不进诊断；只交阶段/决定材料
                    MagicBoxLog.diagnose("口令助力 · 取口令池列表", "口令池列表接口",
                            "LIST_PARSE_FAILED", "口令池列表解析失败", "",
                            "只用手动口令继续", false,
                            "口令池地址与列表内容含口令，不记",
                            "取到待助力列表", "列表解析失败（" + t.getClass().getSimpleName() + "）");
                    Log.err(TAG, "口令池列表解析失败:", t);
                }
            }

            // 5. 手动口令并入列表
            String manualSecretVal = manualSecret;
            if (manualSecretVal != null && !manualSecretVal.isEmpty()) {
                boolean exists = false;
                for (int i = 0; i < targetList.length(); i++) {
                    JSONObject item = targetList.optJSONObject(i);
                    if (item != null) {
                        String sid = item.optString("shareId", "");
                        if (sid.isEmpty()) {
                            sid = item.optString("shareSecret", "");
                        }
                        if (manualSecretVal.equals(sid)) {
                            exists = true;
                            break;
                        }
                    }
                }
                if (!exists) {
                    JSONObject manual = new JSONObject();
                    manual.put("shareId", manualSecretVal);
                    manual.put("userId", "manual");
                    JSONArray merged = new JSONArray();
                    merged.put(manual);
                    for (int i = 0; i < targetList.length(); i++) {
                        merged.put(targetList.opt(i));
                    }
                    targetList = merged;
                }
            }

            if (targetList.length() == 0) {
                MagicBoxLog.task("口令助力", Log.Bucket.SKIPPED, "暂无待助力好友口令");
                return 0;
            }

            // 6. 逐条助力
            JSONArray taskRecords = new JSONArray();
            int remainHelpCount = 3;
            for (int i = 0; i < targetList.length(); i++) {
                if (remainHelpCount <= 0) {
                    break;
                }
                JSONObject item = targetList.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String targetSecret = item.optString("shareId", "");
                if (targetSecret.isEmpty()) {
                    targetSecret = item.optString("shareSecret", "");
                }
                if (targetSecret.isEmpty()) {
                    targetSecret = item.optString("secret", "");
                }
                String targetUser = item.optString("userId", "");
                if (targetUser.isEmpty()) {
                    targetUser = "friend";
                }
                if (targetSecret.isEmpty() || targetSecret.equals(mySec)) {
                    continue;
                }

                JSONObject body = new JSONObject();
                body.put("shareSecret", targetSecret);
                JSONObject assistRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/clickFriendShare/addFriend", "POST",
                        body, session.token, session.uid);
                Object assistObj = PlantingFlowersRpcCall.extractObjOrArray(assistRes);
                String state = "";
                if (assistObj instanceof JSONObject) {
                    state = ((JSONObject) assistObj).optString("state", "");
                }
                if (state.isEmpty()) {
                    state = PlantingFlowersRpcCall.extractMessage(assistRes);
                }
                JSONObject tr = new JSONObject();
                tr.put("userId", targetUser);
                tr.put("shareId", targetSecret);
                tr.put("state", 0);

                currentAssistKey = "助力::" + targetUser;
                currentAssistDisplay = "口令助力[" + maskId(targetUser) + "]";
                if ("success".equals(state) || PlantingFlowersRpcCall.isOk(assistRes)) {
                    tr.put("state", 2);
                    remainHelpCount--;
                    helped++;
                    MagicBoxLog.task(currentAssistKey, currentAssistDisplay,
                            Log.Bucket.SUCCESS, "助力成功");
                } else if ("today_have_help".equals(state)) {
                    MagicBoxLog.task(currentAssistKey, currentAssistDisplay,
                            Log.Bucket.SKIPPED, "今日已帮该好友助力过");
                } else if ("helper_to_limit".equals(state)) {
                    MagicBoxLog.task(currentAssistKey, currentAssistDisplay,
                            Log.Bucket.SKIPPED, "今日助力他人次数已达上限");
                    markShareRecallLimited(session);
                    taskRecords.put(tr);
                    break;
                } else if ("inviter_to_upper_limit".equals(state)) {
                    MagicBoxLog.task(currentAssistKey, currentAssistDisplay,
                            Log.Bucket.SKIPPED, "该好友今日被助力次数已达上限");
                } else if ("inviter_eq_helper".equals(state)) {
                    // 自己无需助力
                    MagicBoxLog.task(currentAssistKey, currentAssistDisplay,
                            Log.Bucket.SKIPPED, "自己的口令，无需助力");
                } else {
                    remainHelpCount--;
                    // 助力请求体带口令，原始返回不整包进诊断，只交码/文案/state 摘要
                    MagicBoxLog.failRaw(currentAssistKey, currentAssistDisplay,
                            "口令助力 · 提交助力",
                            "/plantingFlowers/api/clickFriendShare/addFriend",
                            MagicBoxLog.codeOf(assistRes),
                            state.isEmpty() ? reasonOf(assistRes) : "助力反馈：" + state,
                            "code=" + MagicBoxLog.codeOf(assistRes)
                                    + "；message=" + reasonOf(assistRes) + "；state=" + state,
                            "本轮不确认，下轮再试", false,
                            "好友=" + maskId(targetUser) + "；口令不记");
                }
                taskRecords.put(tr);
                TimeUtil.sleep(1000);
            }

            // 7. 上报助力执行记录给口令池（旁路动作，失败只进运行）
            String recordUrl = recordPushUrl;
            if (taskRecords.length() > 0 && !recordUrl.isEmpty() && !session.uid.isEmpty()) {
                try {
                    PlantingFlowersRpcCall.requestRaw(recordUrl + ASSIST_KEY + "/" + session.uid,
                            "POST", taskRecords.toString(), simpleHeaders(session));
                } catch (Throwable t) {
                    MagicBoxLog.runtime("上报助力记录到口令池失败（记录含口令不记），不影响助力定论");
                }
            }
            if (taskRecords.length() == 0) {
                // 列表里全是自己的口令/空口令，一条都没真帮
                MagicBoxLog.task("口令助力", Log.Bucket.SKIPPED, "没有可帮的好友");
            }
            return helped;
        } catch (Throwable t) {
            catchTask(currentAssistKey, currentAssistDisplay, t);
            Log.err(TAG, "shareAssist err:", t);
            return helped;
        }
    }

    private boolean isShareRecallLimited(PlantingFlowersRpcCall.LoginSession session) {
        String key = "plantingFlowersShareRecall|" + (session.uid.isEmpty() ? session.token : session.uid);
        return RuntimeInfo.getInstance().getLong(key, 0) == todayLong();
    }

    private void markShareRecallLimited(PlantingFlowersRpcCall.LoginSession session) {
        String key = "plantingFlowersShareRecall|" + (session.uid.isEmpty() ? session.token : session.uid);
        RuntimeInfo.getInstance().put(key, todayLong());
    }

    private long todayLong() {
        return Long.parseLong(new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()));
    }

    // ═══════════════════ 收花豆 ═══════════════════

    private void collectBeans(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/collect/goldenBeans", "GET",
                    null, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                beansOutcome = Log.Bucket.SUCCESS;
                beansDetail = "花豆已收取";
                beansException = false;
                MagicBoxLog.runtime("收取花豆：服务端已确认");
            } else if (beansOutcome == Log.Bucket.SUCCESS) {
                // 本轮已收过，后面的没得收不改判，最终行只出一次（flushCollectBeans）
                MagicBoxLog.runtime("收取花豆：本轮已收过，本次没得收不改判");
            } else if (res == null) {
                // 无响应先记失败，后面服务端回了话（没得收）会覆盖成跳过
                if (beansOutcome == null) {
                    beansOutcome = Log.Bucket.FAILED;
                    beansDetail = null;
                            beansException = false;
                }
                MagicBoxLog.runtime("收取花豆：无响应");
            } else {
                beansOutcome = Log.Bucket.SKIPPED;
                beansDetail = reasonOf(res);
                beansException = false;
                MagicBoxLog.runtime("收取花豆：没得收（" + beansDetail + "）");
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (beansOutcome != Log.Bucket.SUCCESS) {
                beansOutcome = Log.Bucket.FAILED;
                beansException = true;
            }
            Log.err(TAG, "collectBeans err:", t);
        }
    }

    /** 收花豆一行最终结果：一轮三次调用合并定论，计数只算一次。 */
    private void flushCollectBeans() {
        if (beansOutcome == null) {
            return;
        }
        if (beansOutcome == Log.Bucket.FAILED && !beansException) {
            fail("收取花豆", "收取花豆", "收取花豆 · 收取",
                    "/plantingFlowers/api/collect/goldenBeans", null,
                    "本轮不确认，下轮再收", "接口=collect/goldenBeans");
        } else if (beansOutcome == Log.Bucket.FAILED) {
            MagicBoxLog.task("收取花豆", Log.Bucket.FAILED, "执行异常，详情见异常日志");
        } else {
            MagicBoxLog.task("收取花豆", beansOutcome, beansDetail);
        }
        beansOutcome = null;
        beansDetail = null;
        beansException = false;
    }

    // ═══════════════════ 明日奖励 ═══════════════════

    private void doTomorrowReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/waterTomorrowReward/query", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                failMsg("昨日施肥奖励", "昨日施肥奖励", "昨日施肥奖励 · 查询",
                        "/plantingFlowers/api/waterTomorrowReward/query", res,
                        res == null ? reasonOf(null) : "查询响应缺 obj 数据：" + reasonOf(res),
                        "本轮不领取，下轮再查", "接口=waterTomorrowReward/query");
                return;
            }
            if (obj.optInt("yesterdayFertilizationReward") <= 0 || obj.optBoolean("todayIsReceived")) {
                MagicBoxLog.task("昨日施肥奖励", Log.Bucket.SKIPPED,
                        obj.optBoolean("todayIsReceived") ? "今日已领取" : "没有昨日施肥奖励");
            } else {
                JSONObject body = new JSONObject();
                body.put("rewardSource", 3);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/waterTomorrowReward/receivedFeed", "POST",
                        body, session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(rewardRes)) {
                    MagicBoxLog.task("昨日施肥奖励", Log.Bucket.SUCCESS, "昨日施肥奖励已领取");
                } else {
                    fail("昨日施肥奖励", "昨日施肥奖励", "昨日施肥奖励 · 领取",
                            "/plantingFlowers/api/waterTomorrowReward/receivedFeed", rewardRes,
                            "本轮不确认，下轮再领", "rewardSource=3");
                }
            }
        } catch (Throwable t) {
            catchTask("昨日施肥奖励", "昨日施肥奖励", t);
            Log.err(TAG, "tomorrowReward err:", t);
        }
    }

    // ═══════════════════ 签到 ═══════════════════

    private void doSignIn(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/signTask/querySignInStatus", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                failMsg("种花签到", "种花签到", "种花签到 · 查签到状态",
                        "/plantingFlowers/api/signTask/querySignInStatus", res,
                        res == null ? reasonOf(null) : "查签到状态响应缺 obj 数据：" + reasonOf(res),
                        "本轮不签到，下轮再查", "接口=signTask/querySignInStatus");
                return;
            }
            if (obj.optBoolean("todayAlreadySign")) {
                MagicBoxLog.task("种花签到", Log.Bucket.SKIPPED, "今日已签到");
                return;
            }
            JSONObject body = new JSONObject();
            body.put("rewardSource", 3);
            JSONObject signRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/signTask/finish2", "POST",
                    body, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(signRes)) {
                MagicBoxLog.task("种花签到", Log.Bucket.SUCCESS, "签到成功");
            } else {
                fail("种花签到", "种花签到", "种花签到 · 提交签到",
                        "/plantingFlowers/api/signTask/finish2", signRes,
                        "本轮不确认，下轮再查", "rewardSource=3");
            }
        } catch (Throwable t) {
            catchTask("种花签到", "种花签到", t);
            Log.err(TAG, "signIn err:", t);
        }
    }

    // ═══════════════════ 除草 ═══════════════════

    private void doWeeding(PlantingFlowersRpcCall.LoginSession session) {
        try {
            // 除草是给小程序好友除：先查好友榜，取 isWeeding 的好友（官方账号 id=0 也算），
            // 没可除的好友就跳过。接口 GET，friendId 必填（2026-12-27 抓包+脚本实测）。
            JSONObject rankRes = PlantingFlowersRpcCall.requestApi(
                    "/plantingFlowers/api/userFriend/queryFriendRank?pageIndex=1&size=10", "GET",
                    null, session.token, session.uid);
            JSONObject rankObj = PlantingFlowersRpcCall.extractObj(rankRes);
            int friendId = -1;
            if (rankObj != null) {
                org.json.JSONArray friends = rankObj.optJSONArray("friendList");
                if (friends != null) {
                    for (int i = 0; i < friends.length(); i++) {
                        JSONObject f = friends.optJSONObject(i);
                        if (f != null && f.optBoolean("isWeeding", false)) {
                            friendId = f.optInt("id", -1);
                            break;
                        }
                    }
                }
                if (friendId < 0) {
                    JSONObject official = rankObj.optJSONObject("official");
                    if (official != null && official.optBoolean("isWeeding", false)) {
                        friendId = official.optInt("id", 0);
                    }
                }
            }
            if (friendId < 0) {
                MagicBoxLog.task("除草奖励", Log.Bucket.SKIPPED, "没有可除草的好友");
                return;
            }
            JSONObject res = PlantingFlowersRpcCall.requestApi(
                    "/plantingFlowers/api/sendWeedingReward?friendId=" + friendId + "&taskSource=1", "GET",
                    null, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                MagicBoxLog.task("除草奖励", Log.Bucket.SUCCESS, "除草奖励已领取");
            } else if (res == null) {
                fail("除草奖励", "除草奖励", "除草奖励 · 领取",
                        "/plantingFlowers/api/sendWeedingReward", null,
                        "本轮不确认，下轮再试", "taskSource=1");
            } else {
                // 服务端回了话（没得领/已领）是预期业务情况，记跳过不进异常
                MagicBoxLog.task("除草奖励", Log.Bucket.SKIPPED, reasonOf(res));
            }
        } catch (Throwable t) {
            catchTask("除草奖励", "除草奖励", t);
            Log.err(TAG, "weeding err:", t);
        }
    }

    // ═══════════════════ 云朵奖励 ═══════════════════

    private void doCloudReward(PlantingFlowersRpcCall.LoginSession session) {
        int cloudGot = 0;
        int cloudFeeds = 0;
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/cloudRewardConfig", "GET",
                    null, session.token, session.uid);
            JSONArray cloudList = toArrayOrContainerArray(res);
            if (cloudList == null) {
                failMsg("云朵水滴", "云朵水滴", "云朵水滴 · 查询",
                        "/plantingFlowers/api/cloudRewardConfig", res,
                        res == null ? reasonOf(null) : "查询响应缺云朵列表：" + reasonOf(res),
                        "本轮不领取，下轮再查", "接口=cloudRewardConfig");
                return;
            }
            int cloudAttempted = 0;
            JSONObject lastRewardRes = null;
            for (int i = 0; i < cloudList.length(); i++) {
                JSONObject item = cloudList.optJSONObject(i);
                if (item == null || !item.optBoolean("currently") || item.optBoolean("isFinish")) {
                    continue;
                }
                cloudAttempted++;
                JSONObject body = new JSONObject();
                body.put("rewardType", 4);
                body.put("type", 2);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugReward", "POST",
                        body, session.token, session.uid);
                lastRewardRes = rewardRes;
                Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                int feeds = 0;
                if (rewObj instanceof JSONObject) {
                    feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                }
                if (feeds > 0) {
                    cloudGot++;
                    cloudFeeds += feeds;
                    MagicBoxLog.runtime("云朵水滴：收获 +" + feeds + "ml");
                }
                TimeUtil.sleep(600);
            }
            // 循环合并一行最终结果、单键计数；+feeds 是服务端确认数，收益由差值统一计
            if (cloudGot > 0) {
                MagicBoxLog.task("云朵水滴", Log.Bucket.SUCCESS,
                        "收获云朵水滴 +" + cloudFeeds + "ml"
                                + (cloudAttempted > cloudGot
                                        ? "（" + (cloudAttempted - cloudGot) + "次未确认）" : ""));
            } else if (cloudAttempted > 0) {
                // 试了没领到是待处理不是跳过；原始回包走调试样本留档
                MagicBoxLog.sample("云朵水滴未确认", lastRewardRes == null ? "" : lastRewardRes.toString());
                MagicBoxLog.task("云朵水滴", Log.Bucket.PENDING,
                        "已尝试" + cloudAttempted + "次，水滴未确认");
            } else {
                MagicBoxLog.task("云朵水滴", Log.Bucket.SKIPPED, "当前没有可领的云朵水滴");
            }
        } catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("云朵水滴", cloudGot > 0 ? Log.Bucket.PENDING : Log.Bucket.FAILED,
                        cloudGot > 0 ? "已收获 +" + cloudFeeds + "ml，后续执行异常，详情见异常日志"
                                : "执行异常，详情见异常日志");
            }
            Log.err(TAG, "cloudReward err:", t);
            // 部分成功已按待处理定论，reportCatch 会覆盖成失败，只处理代际作废
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
    }

    // ═══════════════════ 虫害奖励 ═══════════════════

    private void doBugWormReward(PlantingFlowersRpcCall.LoginSession session) {
        int bugGot = 0;
        int bugFeeds = 0;
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugRewardConfig", "GET",
                    null, session.token, session.uid);
            JSONArray bugList = toArrayOrContainerArray(res);
            if (bugList == null) {
                failMsg("捉虫", "捉虫", "捉虫 · 查询",
                        "/plantingFlowers/api/bugRewardConfig", res,
                        res == null ? reasonOf(null) : "查询响应缺虫害列表：" + reasonOf(res),
                        "本轮不领取，下轮再查", "接口=bugRewardConfig");
                return;
            }
            int bugAttempted = 0;
            JSONObject lastRewardRes = null;
            for (int i = 0; i < bugList.length(); i++) {
                JSONObject item = bugList.optJSONObject(i);
                if (item == null || !item.optBoolean("currently")) {
                    continue;
                }
                if (item.optInt("rewardNum") <= 0 || item.optBoolean("alreadyFinish")) {
                    continue;
                }
                bugAttempted++;
                JSONObject body = new JSONObject();
                body.put("rewardType", 1);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugReward", "POST",
                        body, session.token, session.uid);
                lastRewardRes = rewardRes;
                Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                int feeds = 0;
                if (rewObj instanceof JSONObject) {
                    feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                }
                if (feeds > 0) {
                    bugGot++;
                    bugFeeds += feeds;
                    MagicBoxLog.runtime("捉虫：驱赶小蜜蜂/捉虫 +" + feeds + "ml水滴");
                }
                TimeUtil.sleep(600);
            }
            if (bugGot > 0) {
                MagicBoxLog.task("捉虫", Log.Bucket.SUCCESS,
                        "驱赶小蜜蜂/捉虫 +" + bugFeeds + "ml水滴"
                                + (bugAttempted > bugGot
                                        ? "（" + (bugAttempted - bugGot) + "次未确认）" : ""));
            } else if (bugAttempted > 0) {
                MagicBoxLog.sample("捉虫未确认", lastRewardRes == null ? "" : lastRewardRes.toString());
                MagicBoxLog.task("捉虫", Log.Bucket.PENDING,
                        "已尝试" + bugAttempted + "次，水滴未确认");
            } else {
                MagicBoxLog.task("捉虫", Log.Bucket.SKIPPED, "当前没有可领的捉虫奖励");
            }
        } catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("捉虫", bugGot > 0 ? Log.Bucket.PENDING : Log.Bucket.FAILED,
                        bugGot > 0 ? "已获得 +" + bugFeeds + "ml水滴，后续执行异常，详情见异常日志"
                                : "执行异常，详情见异常日志");
            }
            Log.err(TAG, "bugWormReward err:", t);
            // 部分成功已按待处理定论，reportCatch 会覆盖成失败，只处理代际作废
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
    }

    /** 响应 obj 为数组则直接用；兼容 obj 为 {currently:[...]} 容器 */
    private JSONArray toArrayOrContainerArray(JSONObject res) {
        Object obj = PlantingFlowersRpcCall.extractObjOrArray(res);
        if (obj instanceof JSONArray) {
            return (JSONArray) obj;
        }
        if (obj instanceof JSONObject) {
            return ((JSONObject) obj).optJSONArray("currently");
        }
        return null;
    }

    // ═══════════════════ 饲料厂 ═══════════════════

    private void doFeedFactory(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/feedFactory/info", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                failMsg("水滴加工厂", "水滴加工厂", "水滴加工厂 · 查询",
                        "/plantingFlowers/api/feedFactory/info", res,
                        res == null ? reasonOf(null) : "查询响应缺 obj 数据：" + reasonOf(res),
                        "本轮不领取，下轮再查", "接口=feedFactory/info");
                return;
            }
            int todayCount = obj.optInt("todayCount");
            if (todayCount < 5) {
                long endMs = parseEndTimeMs(obj.optString("endTime", ""));
                if (endMs > 0 && (endMs - System.currentTimeMillis()) <= 1000) {
                    JSONObject body = new JSONObject();
                    body.put("rewardSource", 1);
                    JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/feedFactory/reward", "POST",
                            body, session.token, session.uid);
                    Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                    if (rewObj instanceof Number && ((Number) rewObj).intValue() > 0) {
                        // 服务端 obj 直接是水滴数（数字），不是对象（2026-12-25 实包 obj=5）
                        int feeds = ((Number) rewObj).intValue();
                        MagicBoxLog.task("水滴加工厂", Log.Bucket.SUCCESS,
                                "生产完成 +" + feeds + "ml水滴");
                    } else if (rewObj instanceof JSONObject) {
                        int feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                        if (feeds > 0) {
                            MagicBoxLog.task("水滴加工厂", Log.Bucket.SUCCESS,
                                    "生产完成 +" + feeds + "ml水滴");
                        } else {
                            MagicBoxLog.sample("水滴加工厂水滴数未确认", rewardRes.toString());
                            MagicBoxLog.task("水滴加工厂", Log.Bucket.PENDING,
                                    "生产完成但水滴数未确认");
                        }
                    } else {
                        failMsg("水滴加工厂", "水滴加工厂", "水滴加工厂 · 领生产奖励",
                                "/plantingFlowers/api/feedFactory/reward", rewardRes,
                                rewardRes == null ? reasonOf(null)
                                        : "领奖响应缺 obj 数据：" + reasonOf(rewardRes),
                                "本轮不确认，下轮再领", "rewardSource=1");
                    }
                } else {
                    MagicBoxLog.task("水滴加工厂", Log.Bucket.SKIPPED, "还没生产完");
                }
            } else if (todayCount >= 5) {
                MagicBoxLog.task("水滴加工厂", Log.Bucket.SKIPPED, "今日已达上限");
            }
        } catch (Throwable t) {
            catchTask("水滴加工厂", "水滴加工厂", t);
            Log.err(TAG, "feedFactory err:", t);
        }
    }

    /** 解析 "yyyy-MM-dd HH:mm:ss"（兼容 yyyy/MM/dd 分隔）→ 毫秒，失败返回 0 */
    private long parseEndTimeMs(String endTime) {
        if (endTime == null || endTime.isEmpty()) {
            return 0;
        }
        try {
            String normalized = endTime.replace("-", "/");
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT);
            return sdf.parse(normalized).getTime();
        } catch (Throwable t) {
            Log.err(TAG, "endTime 解析失败: " + endTime, t);
            return 0;
        }
    }

    // ═══════════════════ 每日抽奖 ═══════════════════

    private int doDailyDraw(PlantingFlowersRpcCall.LoginSession session) {
        int ok = 0;
        StringBuilder prizes = new StringBuilder();
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/dailyDraw/activity/info", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                failMsg("每日抽奖", "每日抽奖", "每日抽奖 · 查抽奖状态",
                        "/plantingFlowers/api/dailyDraw/activity/info", res,
                        res == null ? reasonOf(null) : "查抽奖状态响应缺 obj 数据：" + reasonOf(res),
                        "本轮不抽奖，下轮再查", "接口=dailyDraw/activity/info");
                return 0;
            }
            int used = obj.optInt("activityUseNumber");
            int max = obj.optInt("activityMaxNumber");
            int remain = max - used;
            if (remain <= 0) {
                MagicBoxLog.task("每日抽奖", Log.Bucket.SKIPPED, "今日抽奖次数已用完");
                return 0;
            }
            while (remain > 0) {
                JSONObject drawRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/dailyDraw/lottery", "GET",
                        null, session.token, session.uid);
                Object drawObj = PlantingFlowersRpcCall.extractObjOrArray(drawRes);
                if (PlantingFlowersRpcCall.isOk(drawRes) && drawObj instanceof JSONObject) {
                    String prizeName = ((JSONObject) drawObj).optString("awardName", "");
                    if (prizeName.isEmpty()) {
                        prizeName = ((JSONObject) drawObj).optInt("awardPrice", 0) > 0
                                ? ((JSONObject) drawObj).optInt("awardPrice") + "水滴" : "奖励";
                    }
                    if (prizes.length() > 0) {
                        prizes.append("、");
                    }
                    prizes.append(prizeName);
                    MagicBoxLog.runtime("每日抽奖：扭蛋成功，获得[" + prizeName + "]");
                    ok++;
                    remain--;
                } else {
                    // 单键定论：已抽到的是部分完成记待处理，一次没抽到记失败；
                    // 不再匿名成功与聚合失败叠加计数
                    if (ok > 0) {
                        MagicBoxLog.task("每日抽奖", Log.Bucket.PENDING,
                                "已抽" + ok + "次获得[" + prizes + "]，还剩" + remain
                                        + "次未抽成：" + reasonOf(drawRes));
                        MagicBoxLog.diagnose("每日抽奖 · 抽奖",
                                "/plantingFlowers/api/dailyDraw/lottery",
                                MagicBoxLog.codeOf(drawRes), reasonOf(drawRes),
                                drawRes == null ? "" : drawRes.toString(),
                                "已抽到的保留，剩余下轮再抽", false,
                                "已抽=" + ok + "；剩余=" + remain,
                                "抽奖成功并确认奖品", reasonOf(drawRes));
                    } else {
                        fail("每日抽奖", "每日抽奖", "每日抽奖 · 抽奖",
                                "/plantingFlowers/api/dailyDraw/lottery", drawRes,
                                "本轮不确认，下轮再抽", "剩余=" + remain);
                    }
                    break;
                }
                TimeUtil.sleep(1000);
            }
            if (remain <= 0 && ok > 0) {
                MagicBoxLog.task("每日抽奖", Log.Bucket.SUCCESS,
                        "共抽" + ok + "次，获得[" + prizes + "]");
            }
            return ok;
        } catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("每日抽奖", ok > 0 ? Log.Bucket.PENDING : Log.Bucket.FAILED,
                        ok > 0 ? "已抽" + ok + "次获得[" + prizes + "]，后续执行异常，详情见异常日志"
                                : "执行异常，详情见异常日志");
            }
            Log.err(TAG, "dailyDraw err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
            return ok;
        }
    }

    // ═══════════════════ 日常任务（数据中心） ═══════════════════

    private int doTasks(PlantingFlowersRpcCall.LoginSession session) {
        String currentTaskKey = "日常任务";
        int done = 0;
        try {
            if (session.uid.isEmpty()) {
                MagicBoxLog.task("日常任务", Log.Bucket.SKIPPED, "未获取到 uid");
                return 0;
            }
            String listUrl = PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/list?mark=PLANTING_FLOWERS_JJEGG_LIST&uid="
                    + URLEncoder.encode(session.uid, StandardCharsets.UTF_8.name()) + "&versions=2";
            JSONObject res = PlantingFlowersRpcCall.requestApi(listUrl, "GET", null, session.token, session.uid);
            Object dataObj = PlantingFlowersRpcCall.extractObjOrArray(res);
            if (dataObj == null) {
                // 列表 URL 带 uid，诊断接口只记路径、参数不记 uid
                failMsg("日常任务", "日常任务", "日常任务 · 拉列表",
                        "/dataCenter/api/task/list", res,
                        res == null ? reasonOf(null) : "任务列表响应缺数据：" + reasonOf(res),
                        "本轮不做日常任务，下轮再拉", "mark=PLANTING_FLOWERS_JJEGG_LIST；versions=2");
                return 0;
            }
            String dataCenterUserId = "";
            JSONArray taskList = null;
            if (dataObj instanceof JSONArray) {
                taskList = (JSONArray) dataObj;
            } else if (dataObj instanceof JSONObject) {
                JSONObject dobj = (JSONObject) dataObj;
                dataCenterUserId = dobj.optString("userId", "");
                taskList = dobj.optJSONArray("taskList");
            }
            if (taskList == null || taskList.length() == 0) {
                MagicBoxLog.task("日常任务", Log.Bucket.SKIPPED, "暂无日常任务");
                return 0;
            }
            int seen = 0;
            int skipped = 0;
            int succeeded = 0;
            int failed = 0;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskId = task.optString("id", "");
                if (taskId.isEmpty()) {
                    taskId = task.optString("taskId", "");
                }
                int taskType = task.optInt("taskType");
                if (taskId.isEmpty() || taskType == 0) {
                    continue;
                }
                seen++;
                String taskName = task.optString("title", "");
                if (taskName.isEmpty()) {
                    taskName = taskId;
                }
                currentTaskKey = "日常::" + taskId;
                if (taskType >= TASK_TYPE_BLACK_MIN && taskType <= TASK_TYPE_BLACK_MAX) {
                    skipped++;
                    MagicBoxLog.runtime("日常任务[" + taskName + "] 跳过：任务类型在黑名单内");
                    Log.reportTask(currentTaskKey, Log.Bucket.SKIPPED);
                    continue;
                }
                if (task.optBoolean("alreadyFinish") || task.optBoolean("finished")) {
                    skipped++;
                    MagicBoxLog.runtime("日常任务[" + taskName + "] 跳过：今日已完成");
                    Log.reportTask(currentTaskKey, Log.Bucket.SKIPPED);
                    continue;
                }
                // 1. 任务点击上报（数据中心）
                JSONObject clickBody = new JSONObject();
                clickBody.put("uid", session.uid);
                clickBody.put("taskId", taskId);
                clickBody.put("mark", "PLANTING_FLOWERS_JJEGG_LIST");
                PlantingFlowersRpcCall.requestApi(PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/click", "POST",
                        clickBody, session.token, session.uid);
                // 2. 模拟浏览停留耗时（按任务配置 visitSeconds，至多 3 秒）
                int visitSec = task.optInt("visitSeconds", 2);
                if (visitSec <= 0) {
                    visitSec = 2;
                }
                TimeUtil.sleep(Math.min(visitSec, 3) * 1000L);
                // 3. 上报动作完成（数据中心，GET 拼 query）
                String finishUrl = PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/action/finish?uid="
                        + URLEncoder.encode(session.uid, StandardCharsets.UTF_8.name())
                        + "&taskId=" + URLEncoder.encode(taskId, StandardCharsets.UTF_8.name())
                        + "&mark=" + URLEncoder.encode("PLANTING_FLOWERS_JJEGG_LIST", StandardCharsets.UTF_8.name());
                PlantingFlowersRpcCall.requestApi(finishUrl, "GET", null, session.token, session.uid);
                TimeUtil.sleep(800);
                // 4. 领取任务水滴奖励（业务端）
                JSONObject recordBody = new JSONObject();
                recordBody.put("isReward", true);
                recordBody.put("taskId", taskId);
                recordBody.put("taskType", taskType);
                recordBody.put("outUserId", dataCenterUserId);
                recordBody.put("positionMark", "PLANTING_FLOWERS_JJEGG_LIST");
                JSONObject recordRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/task/record", "POST",
                        recordBody, session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(recordRes)) {
                    JSONObject robj = PlantingFlowersRpcCall.extractObj(recordRes);
                    int reward = robj != null ? robj.optInt("reward") : 0;
                    MagicBoxLog.runtime("日常任务[" + taskName + "] 完成：奖励" + reward);
                    Log.reportTask(currentTaskKey, Log.Bucket.SUCCESS);
                    succeeded++;
                } else {
                    MagicBoxLog.runtime("日常任务[" + taskName + "] 失败：" + reasonOf(recordRes));
                    Log.reportTask(currentTaskKey, Log.Bucket.FAILED);
                    failed++;
                }
                done++;
            }
            currentTaskKey = "日常任务";
            if (seen == 0) {
                MagicBoxLog.task("日常任务", Log.Bucket.SKIPPED, "列表里没有可用任务");
            } else if (done > 0) {
                MagicBoxLog.result("日常任务 完成：成功" + succeeded + "个，失败" + failed + "个"
                        + (skipped > 0 ? "；跳过" + skipped + "个" : ""));
            } else {
                MagicBoxLog.result("日常任务 跳过：" + skipped + "个（黑名单/今日已完成）");
            }
            return done;
        } catch (Throwable t) {
            catchTask(currentTaskKey, "日常任务", t);
            Log.err(TAG, "doTasks err:", t);
            return done;
        }
    }

    // ═══════════════════ 加速卡任务 ═══════════════════

    private void doAcceleratorCardTasks(PlantingFlowersRpcCall.LoginSession session) {
        String currentKey = "加速卡任务";
        String currentDisplay = "加速卡任务";
        try {
            int[][] configs = {{1, 5, 2}, {2, 10, 3}, {3, 15, 3}};
            boolean anyConclusion = false;
            for (int[] cfg : configs) {
                currentKey = "加速卡任务::" + cfg[0];
                currentDisplay = "加速卡任务[类型" + cfg[0] + "]";
                JSONObject res = PlantingFlowersRpcCall.requestApi(
                        "/plantingFlowers/api/receive/acceleratorCardTask?isFinish=false&type=" + cfg[0], "GET",
                        null, session.token, session.uid);
                JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
                if (obj == null) {
                    anyConclusion = true;
                    failMsg(currentKey, currentDisplay, currentDisplay + " · 查询",
                            "/plantingFlowers/api/receive/acceleratorCardTask", res,
                            res == null ? reasonOf(null) : "查询响应缺 obj 数据：" + reasonOf(res),
                            "本轮不确认，下轮再查", "type=" + cfg[0] + "；isFinish=false");
                    continue;
                }
                if (obj.optBoolean("state") && !obj.optBoolean("alreadyFinish")) {
                    anyConclusion = true;
                    JSONObject finishRes = PlantingFlowersRpcCall.requestApi(
                            "/plantingFlowers/api/receive/acceleratorCardTask?isFinish=true&type=" + cfg[0], "GET",
                            null, session.token, session.uid);
                    if (PlantingFlowersRpcCall.isOk(finishRes)) {
                        MagicBoxLog.task(currentKey, currentDisplay, Log.Bucket.SUCCESS,
                                "服务端已确认完成");
                    } else {
                        fail(currentKey, currentDisplay, currentDisplay + " · 完成领取",
                                "/plantingFlowers/api/receive/acceleratorCardTask", finishRes,
                                "本轮不确认，下轮再试", "type=" + cfg[0] + "；isFinish=true");
                    }
                } else if (!obj.optBoolean("alreadyFinish")) {
                    anyConclusion = true;
                    MagicBoxLog.task(currentKey, currentDisplay, Log.Bucket.SKIPPED, "条件未达成");
                }
                // 已完成不逐个报跳过（日志规范 2026-12-23）
            }
            if (!anyConclusion) {
                MagicBoxLog.task("加速卡任务", Log.Bucket.SKIPPED, "无可做任务");
            }
        } catch (Throwable t) {
            catchTask(currentKey, currentDisplay, t);
            Log.err(TAG, "acceleratorCardTasks err:", t);
        }
    }

    // ═══════════════════ 浇水 + 预约浇水 ═══════════════════

    private void doWatering(PlantingFlowersRpcCall.LoginSession session) {
        boolean waterConcluded = false;
        try {
            JSONObject dev = queryDevelop(session);
            if (dev == null) {
                failMsg("浇水", "浇水", "浇水 · 查生长状态",
                        "/plantingFlowers/api/coffeeBeans/develop", lastDevelopRes,
                        lastDevelopRes == null ? reasonOf(null)
                                : "查生长状态响应缺 obj 数据：" + reasonOf(lastDevelopRes),
                        "本轮不浇水，下轮再查", "接口=coffeeBeans/develop");
                return;
            }
            logDevelop(dev);
            // 吸收期且持有加速卡 → 使用加速卡
            if (fastCardCount(dev) > 0 && dev.optInt("isWatering") == 1) {
                JSONObject useRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/use/acceleratorCard", "POST",
                        new JSONObject(), session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(useRes)) {
                    MagicBoxLog.task("使用加速卡", Log.Bucket.SUCCESS, "已使用加速卡");
                } else {
                    fail("使用加速卡", "使用加速卡", "使用加速卡 · 使用",
                            "/plantingFlowers/api/use/acceleratorCard", useRes,
                            "本轮不确认，下轮再试", "接口=use/acceleratorCard");
                }
                TimeUtil.sleep(1500);
                dev = queryDevelop(session);
                if (dev == null) {
                    failMsg("浇水", "浇水", "浇水 · 用卡后查生长状态",
                            "/plantingFlowers/api/coffeeBeans/develop", lastDevelopRes,
                            lastDevelopRes == null ? reasonOf(null)
                                    : "查生长状态响应缺 obj 数据：" + reasonOf(lastDevelopRes),
                            "本轮不浇水，下轮再查", "接口=coffeeBeans/develop");
                    return;
                }
            }
            int waterNum = dev.optInt("numberWater");
            int isWatering = dev.optInt("isWatering");
            long endWaterTime = dev.optLong("endWaterTime");
            if (waterNum >= 100) {
                JSONObject body = new JSONObject();
                body.put("isWaterTomorrow", true);
                JSONObject waterRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/water/coffeeTree", "POST",
                        body, session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(waterRes)) {
                    waterConcluded = true;
                    MagicBoxLog.task("浇水", Log.Bucket.SUCCESS, "浇水成功，等待下一次生长");
                    collectBeans(session);
                    TimeUtil.sleep(1000);
                    JSONObject fresh = queryDevelop(session);
                    if (fresh != null) {
                        isWatering = fresh.optInt("isWatering");
                        endWaterTime = fresh.optLong("endWaterTime");
                    } else {
                        isWatering = 0;
                    }
                } else {
                    fail("浇水", "浇水", "浇水 · 提交浇水",
                            "/plantingFlowers/api/water/coffeeTree", waterRes,
                            "本轮不确认，下轮再浇", "isWaterTomorrow=true；水滴=" + waterNum + "ml");
                }
            } else {
                waterConcluded = true;
                MagicBoxLog.task("浇水", Log.Bucket.SKIPPED,
                        "水滴不足（" + waterNum + "/100），暂不浇水");
            }
            if (isWatering == 1 && endWaterTime > 0) {
                scheduleWater(session, endWaterTime);
            }
        } catch (Throwable t) {
            // 浇水已定论后（查新状态/预约浇水）异常不覆盖定论，只记堆栈
            if (waterConcluded) {
                if (t instanceof TaskCancelledException) {
                    Log.markScopeInterrupted();
                } else {
                    MagicBoxLog.runtime("浇水已定论，后续处理异常，详情见异常日志");
                }
            } else {
                catchTask("浇水", "浇水", t);
            }
            Log.err(TAG, "watering err:", t);
        }
    }

    private JSONObject queryDevelop(PlantingFlowersRpcCall.LoginSession session) {
        JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/coffeeBeans/develop", "GET",
                null, session.token, session.uid);
        lastDevelopRes = res;
        return PlantingFlowersRpcCall.extractObj(res);
    }

    private void logDevelop(JSONObject dev) {
        int beans = dev.optInt("goldenBeansNumber");
        if (beans == 0) {
            beans = dev.optInt("numberCoffeeBeans");
        }
        int waterNum = dev.optInt("numberWater");
        int progress = dev.optInt("coffeeBeansProgress");
        int fastCards = fastCardCount(dev);
        // 生长状态是过程信息，只进运行
        MagicBoxLog.runtime("生长状态：花豆" + beans + "颗 | 水滴" + waterNum
                + "ml | 生长进度" + progress + "% | 加速卡" + fastCards + "张");
    }

    /** 加速卡数量：acceleratorCardNumber 优先，兼容 accelerateCard */
    private int fastCardCount(JSONObject dev) {
        int count = dev.optInt("acceleratorCardNumber");
        if (count == 0) {
            count = dev.optInt("accelerateCard");
        }
        return count;
    }

    /**
     * 预约浇水：在 endWaterTime 时刻后 5s 触发一次浇水（参照脚本 timerDelay + 5000）
     * 同一 id 的旧任务会被替换，天然去重
     */
    private void scheduleWater(PlantingFlowersRpcCall.LoginSession session, long endWaterTime) {
        long execTime = endWaterTime + 5000;
        String id = "PlantingWater|" + (session.uid.isEmpty() ? session.token : session.uid) + "|" + endWaterTime;
        // 预约浇水子任务挂在归属模块（MagicBox）名下走框架子任务执行器，与原来挂在自己名下等价。
        owner.addChildTask(new ModelTask.ChildModelTask(id, execTime) {
            @Override
            public Runnable setRunnable() {
                // 触发时原轮早已封口：wrap 带归属，定论转轮外汇总，不污染已出的轮。
                // 不自造开始/结束行，只出最终结果行
                return () -> {
                    try {
                        PlantingFlowersRpcCall.LoginSession newSession = PlantingFlowersRpcCall.login(manualToken);
                        if (newSession == null) {
                            MagicBoxLog.task("种花预约浇水", Log.Bucket.FAILED,
                                    "登录失败，详情见异常日志");
                            return;
                        }
                        JSONObject dev = queryDevelop(newSession);
                        if (dev == null) {
                            failMsg("种花预约浇水", "种花预约浇水", "种花预约浇水 · 查生长状态",
                                    "/plantingFlowers/api/coffeeBeans/develop", lastDevelopRes,
                                    lastDevelopRes == null ? reasonOf(null)
                                            : "查生长状态响应缺 obj 数据：" + reasonOf(lastDevelopRes),
                                    "本次不浇水，下轮自动任务再浇", "接口=coffeeBeans/develop");
                            return;
                        }
                        if (dev.optInt("numberWater") >= 100) {
                            JSONObject body = new JSONObject();
                            body.put("isWaterTomorrow", true);
                            JSONObject waterRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/water/coffeeTree", "POST",
                                    body, newSession.token, newSession.uid);
                            if (PlantingFlowersRpcCall.isOk(waterRes)) {
                                MagicBoxLog.task("种花预约浇水", Log.Bucket.SUCCESS, "浇水成功");
                                collectBeans(newSession);
                                flushCollectBeans();
                            } else {
                                fail("种花预约浇水", "种花预约浇水", "种花预约浇水 · 提交浇水",
                                        "/plantingFlowers/api/water/coffeeTree", waterRes,
                                        "本次不确认，下轮自动任务再浇",
                                        "isWaterTomorrow=true；水滴=" + dev.optInt("numberWater") + "ml");
                            }
                        } else {
                            MagicBoxLog.task("种花预约浇水", Log.Bucket.SKIPPED,
                                    "水滴不足（" + dev.optInt("numberWater") + "/100）");
                        }
                    } catch (Throwable t) {
                        catchTask("种花预约浇水", "种花预约浇水", t);
                        Log.err(TAG, "预约浇水异常:", t);
                    }
                };
            }
        });
        MagicBoxLog.runtime("已预约浇水（吸收结束触发）");
    }

    // ═══════════════════ 工具 ═══════════════════

    private JSONObject simpleHeaders(PlantingFlowersRpcCall.LoginSession session) throws JSONException {
        JSONObject headers = new JSONObject();
        headers.put("Content-Type", "application/json;charset=UTF-8");
        headers.put("channel", "fenxiang");
        if (session.token != null && !session.token.isEmpty()) {
            headers.put("token", session.token);
        }
        if (session.uid != null && !session.uid.isEmpty()) {
            headers.put("uid", session.uid);
        }
        return headers;
    }
}
