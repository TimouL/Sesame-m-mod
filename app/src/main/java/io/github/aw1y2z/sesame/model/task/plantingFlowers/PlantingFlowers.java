/*
 * 种花大作战：移植自 Sesame-F plantingFlowers（上游 Xu/Sure-Xu），原样移植，
 * 仅改包名/导入；日志按 2026-12-11 新约定加分组开始/结束行与本轮收益汇总。
 * 2026-12-11：从 OTHER 分组搬进魔盒（MagicBox 一级入口 plantingFlowersPlay，
 * 默认关）；本类改成普通执行器（不再是 ModelTask），配置字段收进 MagicBox，
 * 入口开关由 MagicBox.run() 把关，4 小时间隔门控见本类 run() 开头。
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
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

/** 种花大作战执行器（魔盒入口）：配置值由 MagicBox 构造时传入。 */
public class PlantingFlowers {

    private static final String TAG = PlantingFlowers.class.getSimpleName();
    private static final String DISPLAY_NAME = "种花大作战";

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

    // 本轮收益累计（2026-12-11 新约定：分组结束行带本轮收益汇总）
    private int roundTasksDone;
    private int roundDrawsDone;
    private int roundHelpsDone;
    /** 本轮收过花豆：collectBeans 一轮调三次，后面的「没得收」不能把成功覆盖成跳过 */
    private boolean roundBeansCollected;

    /** catch 定论：代际作废单列中断，其余记失败（与 MagicBox.reportCatch 同口径，本类不在 magicbox 包里）。 */
    private static void reportCatch(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            Log.reportTask(key, false);
        }
    }

    public void run() {
        // 4 小时间隔门控（原 check()）：未到间隔静默跳过，不记日志；仅收能量时间由 MagicBox.check() 拦。
        long lastRun = RuntimeInfo.getInstance().getLong("plantingFlowers", 0);
        if (System.currentTimeMillis() - lastRun < RUN_INTERVAL) {
            Log.reportTask("种花自动任务", Log.Bucket.SKIPPED);
            return;
        }
        // 分组开始行：带分组名与任务块开关字段名（2026-12-11 新约定）
        long startMs = System.currentTimeMillis();
        Log.magicBox("【魔盒】种花大作战🌸（plantingFlowersPlay）开始");
        try {
            RuntimeInfo.getInstance().put("plantingFlowers", System.currentTimeMillis());
            roundTasksDone = 0;
            roundDrawsDone = 0;
            roundHelpsDone = 0;
            roundBeansCollected = false;

            PlantingFlowersRpcCall.LoginSession session = PlantingFlowersRpcCall.login(manualToken);
            if (session == null) {
                Log.magicBox("【魔盒】种花大作战🌸 本轮结束：失败：登录失败 | 耗时 " + elapsedSec(startMs));
                Log.reportTask("种花登录", false);
                return;
            }
            if (session.uid.isEmpty()) {
                Log.magicBox(DISPLAY_NAME + " 未获取到 uid，口令助力与日常任务将跳过");
            }
            JSONObject devBefore = queryDevelop(session);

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

            // 分组结束行：带本轮收益汇总（2026-12-11 新约定），收益为零也照常打印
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
            Log.magicBox("【魔盒】种花大作战🌸 本轮完成：" + buildSummary(devBefore, devAfter)
                    + " | 耗时 " + elapsedSec(startMs));
        } catch (Throwable t) {
            Log.err(TAG, DISPLAY_NAME + " start.run err:", t);
            reportCatch("种花自动任务", t);
            Log.magicBox("【魔盒】种花大作战🌸 本轮结束：失败：" + readableReason(t)
                    + " | 耗时 " + elapsedSec(startMs));
        }
    }

    /** 本轮耗时（秒），单行日志用。 */
    private static String elapsedSec(long startMs) {
        return ((System.currentTimeMillis() - startMs) / 1000) + "s";
    }

    /** 失败原因写人话，不写错误码（2026-12-11 新约定）。 */
    private static String readableReason(Throwable t) {
        String msg = t.getMessage();
        if (msg != null && !msg.isEmpty()) {
            return msg;
        }
        return t.getClass().getSimpleName();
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
                Log.magicBox(DISPLAY_NAME + " 新人加速卡奖励已领取");
                Log.reportTask("新人奖励", true);
            } else {
                String msg = PlantingFlowersRpcCall.extractMessage(res);
                if (!msg.isEmpty() && !"null".equals(msg)) {
                    Log.magicBox(DISPLAY_NAME + " 新人奖励: " + msg);
                }
                // 没回来是失败；服务端回了话（不是新人/已领）是跳过
                Log.reportTask("新人奖励", res == null ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "newUserReward err:", t);
            reportCatch("新人奖励", t);
        }
    }

    // ═══════════════════ 口令助力（口令池可选） ═══════════════════

    private int doShareAssist(PlantingFlowersRpcCall.LoginSession session) {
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

            // 2. 上传本账号口令至口令池
            String pushUrl = assistPushUrl;
            if (mySec != null && !pushUrl.isEmpty() && !session.uid.isEmpty()) {
                try {
                    JSONObject map = new JSONObject();
                    map.put("shareId", mySec);
                    PlantingFlowersRpcCall.requestRaw(pushUrl + ASSIST_KEY + "/" + session.uid,
                            "POST", map.toString(), simpleHeaders(session));
                } catch (Throwable ignored) {
                }
            }

            // 3. 检查今日是否已达助力上限
            if (isShareRecallLimited(session)) {
                Log.magicBox(DISPLAY_NAME + " 今日助力他人次数已达上限");
                Log.reportTask("种花助力", Log.Bucket.SKIPPED);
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
                    }
                } catch (Throwable t) {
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
                Log.magicBox(DISPLAY_NAME + " 暂无待助力好友口令");
                Log.reportTask("口令助力", Log.Bucket.SKIPPED);
                return 0;
            }

            // 6. 逐条助力
            JSONArray taskRecords = new JSONArray();
            int remainHelpCount = 3;
            int helped = 0;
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

                if ("success".equals(state) || PlantingFlowersRpcCall.isOk(assistRes)) {
                    tr.put("state", 2);
                    remainHelpCount--;
                    helped++;
                    Log.magicBox(DISPLAY_NAME + " 助力成功: 为好友 [" + targetUser + "] 助力");
                    Log.reportTask("助力::" + targetUser, true);
                } else if ("today_have_help".equals(state)) {
                    Log.magicBox(DISPLAY_NAME + " 今日已帮好友 [" + targetUser + "] 助力过");
                    Log.reportTask("助力::" + targetUser, Log.Bucket.SKIPPED);
                } else if ("helper_to_limit".equals(state)) {
                    Log.magicBox(DISPLAY_NAME + " 今日助力他人次数已达上限");
                    Log.reportTask("助力::" + targetUser, Log.Bucket.SKIPPED);
                    markShareRecallLimited(session);
                    taskRecords.put(tr);
                    break;
                } else if ("inviter_to_upper_limit".equals(state)) {
                    Log.magicBox(DISPLAY_NAME + " 好友 [" + targetUser + "] 今日被助力次数已达上限");
                    Log.reportTask("助力::" + targetUser, Log.Bucket.SKIPPED);
                } else if ("inviter_eq_helper".equals(state)) {
                    // 自己无需助力
                    Log.reportTask("助力::" + targetUser, Log.Bucket.SKIPPED);
                } else {
                    remainHelpCount--;
                    if (!state.isEmpty()) {
                        Log.magicBox(DISPLAY_NAME + " 为 [" + targetUser + "] 助力反馈: " + state);
                    }
                    Log.reportTask("助力::" + targetUser, false);
                }
                taskRecords.put(tr);
                TimeUtil.sleep(1000);
            }

            // 7. 上报助力执行记录给口令池
            String recordUrl = recordPushUrl;
            if (taskRecords.length() > 0 && !recordUrl.isEmpty() && !session.uid.isEmpty()) {
                try {
                    PlantingFlowersRpcCall.requestRaw(recordUrl + ASSIST_KEY + "/" + session.uid,
                            "POST", taskRecords.toString(), simpleHeaders(session));
                } catch (Throwable ignored) {
                }
            }
            if (taskRecords.length() == 0) {
                // 列表里全是自己的口令/空口令，一条都没真帮
                Log.reportTask("口令助力（没有可帮的好友）", Log.Bucket.SKIPPED);
            }
            return helped;
        } catch (Throwable t) {
            Log.err(TAG, "shareAssist err:", t);
            reportCatch("口令助力", t);
            return 0;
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
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/collect/goldenBeans", "POST",
                    new JSONObject(), session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                Log.magicBox(DISPLAY_NAME + " 收取花豆成功");
                Log.reportTask("收取花豆", true);
                roundBeansCollected = true;
            } else if (!roundBeansCollected) {
                // 没回来是失败；服务端回了但没花豆可收是跳过。本轮收过就不再改判
                Log.reportTask("收取花豆", res == null ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectBeans err:", t);
            reportCatch("收取花豆", t);
        }
    }

    // ═══════════════════ 明日奖励 ═══════════════════

    private void doTomorrowReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/waterTomorrowReward/query", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                Log.reportTask("昨日施肥奖励查询", false);
                return;
            }
            if (obj.optInt("yesterdayFertilizationReward") <= 0 || obj.optBoolean("todayIsReceived")) {
                Log.reportTask("昨日施肥奖励（没有或已领）", Log.Bucket.SKIPPED);
            } else {
                JSONObject body = new JSONObject();
                body.put("rewardSource", 3);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/waterTomorrowReward/receivedFeed", "POST",
                        body, session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(rewardRes)) {
                    Log.magicBox(DISPLAY_NAME + " 昨日施肥奖励已领取");
                    Log.reportTask("昨日施肥奖励", true);
                } else {
                    Log.magicBox(DISPLAY_NAME + " 昨日施肥奖励领取失败: " + PlantingFlowersRpcCall.extractMessage(rewardRes));
                    Log.reportTask("昨日施肥奖励", false);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "tomorrowReward err:", t);
            reportCatch("昨日施肥奖励", t);
        }
    }

    // ═══════════════════ 签到 ═══════════════════

    private void doSignIn(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/signTask/querySignInStatus", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                Log.reportTask("种花签到", false);
                return;
            }
            if (obj.optBoolean("todayAlreadySign")) {
                Log.magicBox(DISPLAY_NAME + " 今日已签到");
                Log.reportTask("种花签到", Log.Bucket.SKIPPED);
                return;
            }
            JSONObject body = new JSONObject();
            body.put("rewardSource", 3);
            JSONObject signRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/signTask/finish2", "POST",
                    body, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(signRes)) {
                Log.magicBox(DISPLAY_NAME + " 签到成功");
                Log.reportTask("种花签到", true);
            } else {
                Log.magicBox(DISPLAY_NAME + " 签到失败: " + PlantingFlowersRpcCall.extractMessage(signRes));
                Log.reportTask("种花签到", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "signIn err:", t);
            reportCatch("种花签到", t);
        }
    }

    // ═══════════════════ 除草 ═══════════════════

    private void doWeeding(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject body = new JSONObject();
            body.put("taskSource", 1);
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/sendWeedingReward", "POST",
                    body, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                Log.magicBox(DISPLAY_NAME + " 除草奖励已领取");
                Log.reportTask("除草奖励", true);
            } else {
                Log.reportTask("除草奖励", res == null ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "weeding err:", t);
            reportCatch("除草奖励", t);
        }
    }

    // ═══════════════════ 云朵奖励 ═══════════════════

    private void doCloudReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/cloudRewardConfig", "GET",
                    null, session.token, session.uid);
            JSONArray cloudList = toArrayOrContainerArray(res);
            if (cloudList == null) {
                Log.reportTask("云朵水滴查询", false);
                return;
            }
            int cloudAttempted = 0;
            int cloudGot = 0;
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
                Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                int feeds = 0;
                if (rewObj instanceof JSONObject) {
                    feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                }
                if (feeds > 0) {
                    cloudGot++;
                    Log.magicBox(DISPLAY_NAME + " 收获云朵水滴: +" + feeds + "ml");
                    Log.reportTask("云朵水滴", true);
                }
                TimeUtil.sleep(600);
            }
            if (cloudGot == 0) {
                // 试了没领到是没做成；压根没有当前云朵才是跳过
                Log.reportTask("云朵水滴", cloudAttempted > 0 ? Log.Bucket.PENDING : Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "cloudReward err:", t);
            reportCatch("云朵水滴", t);
        }
    }

    // ═══════════════════ 虫害奖励 ═══════════════════

    private void doBugWormReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugRewardConfig", "GET",
                    null, session.token, session.uid);
            JSONArray bugList = toArrayOrContainerArray(res);
            if (bugList == null) {
                Log.reportTask("捉虫查询", false);
                return;
            }
            int bugAttempted = 0;
            int bugGot = 0;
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
                Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                int feeds = 0;
                if (rewObj instanceof JSONObject) {
                    feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                }
                if (feeds > 0) {
                    bugGot++;
                    Log.magicBox(DISPLAY_NAME + " 驱赶小蜜蜂/捉虫: +" + feeds + "ml水滴");
                    Log.reportTask("捉虫", true);
                }
                TimeUtil.sleep(600);
            }
            if (bugGot == 0) {
                Log.reportTask("捉虫", bugAttempted > 0 ? Log.Bucket.PENDING : Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "bugWormReward err:", t);
            reportCatch("捉虫", t);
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
                Log.reportTask("水滴加工厂查询", false);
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
                    if (rewObj instanceof JSONObject) {
                        Log.magicBox(DISPLAY_NAME + " 水滴加工厂生产完成: +" + ((JSONObject) rewObj).optInt("feeds", 0) + "ml水滴");
                        // 以前生产完成只打日志不报计数，成功反而是这一段唯一没定论的路
                        Log.reportTask("水滴加工厂", ((JSONObject) rewObj).optInt("feeds", 0) > 0
                                ? Log.Bucket.SUCCESS : Log.Bucket.PENDING);
                    } else {
                        Log.reportTask("水滴加工厂", false);
                    }
                } else {
                    Log.reportTask("水滴加工厂（还没生产完）", Log.Bucket.SKIPPED);
                }
            } else if (todayCount >= 5) {
                Log.magicBox(DISPLAY_NAME + " 饲料厂今日已达上限");
                Log.reportTask("水滴加工厂", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "feedFactory err:", t);
            reportCatch("水滴加工厂", t);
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
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/dailyDraw/activity/info", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                Log.reportTask("每日抽奖查询", false);
                return 0;
            }
            int used = obj.optInt("activityUseNumber");
            int max = obj.optInt("activityMaxNumber");
            int remain = max - used;
            if (remain <= 0) {
                Log.magicBox(DISPLAY_NAME + " 今日抽奖次数已用完");
                Log.reportTask("每日抽奖", Log.Bucket.SKIPPED);
                return 0;
            }
            int ok = 0;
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
                    Log.magicBox(DISPLAY_NAME + " 扭蛋抽奖成功: 获得 [" + prizeName + "]");
                    Log.reportTask(null, true);
                    ok++;
                    remain--;
                } else {
                    // 还剩次数却抽不动：抽到的匿名成功另计，这一笔记失败
                    Log.reportTask("每日抽奖", false);
                    break;
                }
                TimeUtil.sleep(1000);
            }
            if (ok > 0) {
                Log.magicBox(DISPLAY_NAME + " 每日抽奖完成 " + ok + " 次");
            }
            return ok;
        } catch (Throwable t) {
            Log.err(TAG, "dailyDraw err:", t);
            reportCatch("每日抽奖", t);
            return 0;
        }
    }

    // ═══════════════════ 日常任务（数据中心） ═══════════════════

    private int doTasks(PlantingFlowersRpcCall.LoginSession session) {
        try {
            if (session.uid.isEmpty()) {
                Log.magicBox(DISPLAY_NAME + " 未登录获取uid，跳过日常任务");
                Log.reportTask("日常任务", Log.Bucket.SKIPPED);
                return 0;
            }
            String listUrl = PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/list?mark=PLANTING_FLOWERS_JJEGG_LIST&uid="
                    + URLEncoder.encode(session.uid, StandardCharsets.UTF_8.name()) + "&versions=2";
            JSONObject res = PlantingFlowersRpcCall.requestApi(listUrl, "GET", null, session.token, session.uid);
            Object dataObj = PlantingFlowersRpcCall.extractObjOrArray(res);
            if (dataObj == null) {
                Log.magicBox(DISPLAY_NAME + " 日常任务列表获取失败");
                Log.reportTask("日常任务查询", false);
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
                Log.magicBox(DISPLAY_NAME + " 暂无日常任务");
                Log.reportTask("日常任务", Log.Bucket.SKIPPED);
                return 0;
            }
            int done = 0;
            int seen = 0;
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
                if (taskType >= TASK_TYPE_BLACK_MIN && taskType <= TASK_TYPE_BLACK_MAX) {
                    Log.reportTask("日常::" + taskId, Log.Bucket.SKIPPED);
                    continue;
                }
                if (task.optBoolean("alreadyFinish") || task.optBoolean("finished")) {
                    Log.reportTask("日常::" + taskId, Log.Bucket.SKIPPED);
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
                PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/task/record", "POST",
                        recordBody, session.token, session.uid);
                // 四个请求的响应 F 原版都没看，done 是无条件加的：记待处理不假报完成
                Log.reportTask("日常::" + taskId, Log.Bucket.PENDING);
                done++;
            }
            if (seen == 0) {
                Log.reportTask("日常任务（列表里没有可用任务）", Log.Bucket.SKIPPED);
            }
            Log.magicBox(DISPLAY_NAME + " 日常任务完成 " + done + " 个");
            return done;
        } catch (Throwable t) {
            Log.err(TAG, "doTasks err:", t);
            reportCatch("日常任务", t);
            return 0;
        }
    }

    // ═══════════════════ 加速卡任务 ═══════════════════

    private void doAcceleratorCardTasks(PlantingFlowersRpcCall.LoginSession session) {
        try {
            int[][] configs = {{1, 5, 2}, {2, 10, 3}, {3, 15, 3}};
            for (int[] cfg : configs) {
                JSONObject body = new JSONObject();
                body.put("type", cfg[0]);
                body.put("isFinish", false);
                JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/receive/acceleratorCard", "POST",
                        body, session.token, session.uid);
                JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
                if (obj == null) {
                    Log.reportTask("加速卡任务::" + cfg[0], false);
                    continue;
                }
                if (obj.optBoolean("state") && !obj.optBoolean("alreadyFinish")) {
                    JSONObject finishBody = new JSONObject();
                    finishBody.put("type", cfg[0]);
                    finishBody.put("isFinish", true);
                    JSONObject finishRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/receive/acceleratorCard", "POST",
                            finishBody, session.token, session.uid);
                    if (PlantingFlowersRpcCall.isOk(finishRes)) {
                        Log.magicBox(DISPLAY_NAME + " 加速卡任务(type=" + cfg[0] + ")完成");
                        Log.reportTask("加速卡任务::" + cfg[0], true);
                    } else {
                        Log.reportTask("加速卡任务::" + cfg[0], false);
                    }
                } else {
                    // 已完成或还没达成：整段以前一个计数都没有
                    Log.reportTask("加速卡任务::" + cfg[0], Log.Bucket.SKIPPED);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "acceleratorCardTasks err:", t);
            reportCatch("加速卡任务", t);
        }
    }

    // ═══════════════════ 浇水 + 预约浇水 ═══════════════════

    private void doWatering(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject dev = queryDevelop(session);
            if (dev == null) {
                Log.magicBox(DISPLAY_NAME + " 获取生长信息失败");
                Log.reportTask("浇水", false);
                return;
            }
            logDevelop(dev);
            // 吸收期且持有加速卡 → 使用加速卡
            if (fastCardCount(dev) > 0 && dev.optInt("isWatering") == 1) {
                JSONObject useRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/use/acceleratorCard", "POST",
                        new JSONObject(), session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(useRes)) {
                    Log.magicBox(DISPLAY_NAME + " 已使用加速卡");
                    Log.reportTask("使用加速卡", true);
                } else {
                    Log.reportTask("使用加速卡", false);
                }
                TimeUtil.sleep(1500);
                dev = queryDevelop(session);
                if (dev == null) {
                    Log.reportTask("浇水", false);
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
                    Log.magicBox(DISPLAY_NAME + " 浇水成功，等待下一次生长");
                    Log.reportTask("浇水", true);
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
                    Log.magicBox(DISPLAY_NAME + " 浇水失败: " + PlantingFlowersRpcCall.extractMessage(waterRes));
                    Log.reportTask("浇水", false);
                }
            } else {
                Log.magicBox(DISPLAY_NAME + " 水滴不足(" + waterNum + "/100)，暂不浇水");
                Log.reportTask("浇水", Log.Bucket.SKIPPED);
            }
            if (isWatering == 1 && endWaterTime > 0) {
                scheduleWater(session, endWaterTime);
            }
        } catch (Throwable t) {
            Log.err(TAG, "watering err:", t);
            reportCatch("浇水", t);
        }
    }

    private JSONObject queryDevelop(PlantingFlowersRpcCall.LoginSession session) {
        JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/coffeeBeans/develop", "GET",
                null, session.token, session.uid);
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
        Log.magicBox(DISPLAY_NAME + " 花豆:" + beans + "颗 | 水滴:" + waterNum + "ml | 生长进度:" + progress + "% | 加速卡:" + fastCards + "张");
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
                // 触发时原轮早已封口：wrap 带归属，定论转轮外汇总，不污染已出的轮
                return () -> {
                    try {
                        Log.magicBox("【魔盒】种花大作战🌸 预约浇水开始");
                        PlantingFlowersRpcCall.LoginSession newSession = PlantingFlowersRpcCall.login(manualToken);
                        if (newSession == null) {
                            Log.magicBox("【魔盒】种花大作战🌸 预约浇水结束：失败：登录失败");
                            Log.reportTask("种花预约浇水", false);
                            return;
                        }
                        JSONObject dev = queryDevelop(newSession);
                        if (dev == null) {
                            Log.magicBox("【魔盒】种花大作战🌸 预约浇水结束：失败：查不到生长状态");
                            Log.reportTask("种花预约浇水", false);
                            return;
                        }
                        if (dev.optInt("numberWater") >= 100) {
                            JSONObject body = new JSONObject();
                            body.put("isWaterTomorrow", true);
                            JSONObject waterRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/water/coffeeTree", "POST",
                                    body, newSession.token, newSession.uid);
                            if (PlantingFlowersRpcCall.isOk(waterRes)) {
                                Log.magicBox("【魔盒】种花大作战🌸 预约浇水结束：成功");
                                Log.reportTask("种花预约浇水", true);
                                collectBeans(newSession);
                            } else {
                                String msg = PlantingFlowersRpcCall.extractMessage(waterRes);
                                Log.magicBox("【魔盒】种花大作战🌸 预约浇水结束：失败：" + (msg.isEmpty() ? "浇水被拒" : msg));
                                Log.reportTask("种花预约浇水", false);
                            }
                        } else {
                            Log.magicBox("【魔盒】种花大作战🌸 预约浇水结束：水滴不足：" + dev.optInt("numberWater") + "/100");
                            Log.reportTask("种花预约浇水", Log.Bucket.SKIPPED);
                        }
                    } catch (Throwable t) {
                        Log.err(TAG, "预约浇水异常:", t);
                        Log.magicBox("【魔盒】种花大作战🌸 预约浇水结束：失败：" + readableReason(t));
                        Log.reportTask("种花预约浇水", false);
                    }
                };
            }
        });
        Log.magicBox(DISPLAY_NAME + " 已预约浇水(吸收结束触发)");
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
