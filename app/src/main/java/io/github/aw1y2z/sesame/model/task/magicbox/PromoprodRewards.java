package io.github.aw1y2z.sesame.model.task.magicbox;

import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 实体红包（普通任务）查询与自动完成，以及「支付有礼」页面的四个每日福利：
 * 每日抽好礼、每日金币夺宝、做任务得红包、合成美食得红包。
 * <p>
 * 原有「我的快递 | 福利加」任务里只有「USER_TRIGGER + immediateClaim=true」的任务可以通过
 * alipay.promoprod.applet.trigger 的 signup/send 两段式直接发奖；
 * EVENT_TRIGGER（如填问卷领红包）必须真实在页面完成，这里只统计并明确记录。
 */
public final class PromoprodRewards {
    private static final String TASK_CEN_INFO = "MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA";
    private static final String RPC_LIST = "alipay.promoprod.task.listQuery";
    private static final String RPC_TRIGGER = "alipay.promoprod.applet.trigger";

    /** 支付有礼（appId=20002183）页面接口 */
    private static final String RPC_PAY_HOME_REFRESH = "alipay.ofpgrowth.payawardprod.home.refresh";
    private static final String RPC_LOTTERY_RECEIVE = "alipay.ofpgrowth.payawardprod.lottery.receive";
    private static final String RPC_COIN_HOME = "alipay.ofpgrowth.payawardprod.cg.home";
    private static final String RPC_COIN_BET = "alipay.ofpgrowth.payawardprod.cg.scheduled-draw.bet";
    private static final String RPC_COIN_INSTANT_DRAW = "alipay.ofpgrowth.payawardprod.cg.instant.draw";
    private static final String RPC_COOK_HOME = "alipay.ofpgrowth.payawardprod.gather.atlas.home";
    private static final String RPC_COOK_HOME_REFRESH = "alipay.ofpgrowth.payawardprod.gather.atlas.home.refresh";
    private static final String RPC_COOK_TASK_QUERY = "alipay.ofpgrowth.payawardprod.task.query";
    private static final String RPC_COOK_TASK_RECEIVE = "alipay.ofpgrowth.payawardprod.jz.task.receive";
    private static final String RPC_COOK_SIGN_IN = "alipay.ofpgrowth.payawardprod.goldcoin.signIn";
    private static final String RPC_COOK_MERGE = "alipay.ofpgrowth.payawardprod.gather.atlas.merge";
    private static final String RPC_COOK_RECEIVE = "alipay.ofpgrowth.payawardprod.lottery.commonReceive";

    private static final String PAY_SIGN_DEFAULT = "eyJzb3VyY2UiOiJkZWZhdWx0In0=";
    private static final String CH_ZFYL = "ch_zfyl__chsub_tab1dbqpk_zfylzf_zfyltab1dbqpk";
    private static final String COOK_BIZ_TYPE = "WINTER_CY26";
    private static final String PAY_TASK_CEN_ID = "AP11284352";
    private static final String COOK_TASK_CEN_ID = "AP13391718";

    private BooleanModelField claimCompleted;
    private BooleanModelField inspect;
    private BooleanModelField dailyLottery;
    private BooleanModelField coinGame;
    private BooleanModelField payAwardTasks;
    private BooleanModelField cookGame;
    private IntegerModelField intervalHours;
    private String runUid;
    private long lastCallAt;

    public String getName() {
        return "实体红包任务";
    }

    public void addFields(ModelFields modelFields) {
        BooleanModelField booleanModelField = new BooleanModelField("inspect", "查询任务状态", false).setDescription("查询实体红包任务状态");
        this.inspect = booleanModelField;
        modelFields.addField(booleanModelField);
        BooleanModelField booleanModelField2 = new BooleanModelField("claimCompleted", "自动完成可直接发奖任务", false).setDescription("自动完成可直接发奖的实体红包任务");
        this.claimCompleted = booleanModelField2;
        modelFields.addField(booleanModelField2);
        BooleanModelField fieldLottery = new BooleanModelField("dailyLottery", "每日抽好礼", false).setDescription("每日抽好礼抽奖");
        this.dailyLottery = fieldLottery;
        modelFields.addField(fieldLottery);
        BooleanModelField fieldCoin = new BooleanModelField("coinGame", "每日金币夺宝", false).setDescription("每日金币夺宝下注抽奖，消耗金币");
        this.coinGame = fieldCoin;
        modelFields.addField(fieldCoin);
        BooleanModelField fieldPayTasks = new BooleanModelField("payAwardTasks", "做任务得红包", false).setDescription("做支付有礼任务得红包");
        this.payAwardTasks = fieldPayTasks;
        modelFields.addField(fieldPayTasks);
        BooleanModelField fieldCook = new BooleanModelField("cookGame", "合成美食得红包", false).setDescription("合成美食得红包，消耗食材");
        this.cookGame = fieldCook;
        modelFields.addField(fieldCook);
        intervalHours = new IntegerModelField("entityRedPacketIntervalHours",
                "支付有礼 | 查询间隔(小时)", 6, 1, 24)
                .setDescription("两次自动查询最少间隔，强制执行不受此限");
        modelFields.addField(intervalHours);
    }

    public void run() {
        boolean anyOld = this.inspect.getValue().booleanValue() || this.claimCompleted.getValue().booleanValue();
        boolean anyNew = this.dailyLottery.getValue().booleanValue() || this.coinGame.getValue().booleanValue()
                || this.payAwardTasks.getValue().booleanValue() || this.cookGame.getValue().booleanValue();
        if (!anyOld && !anyNew) {
            MagicBoxLog.task("entityRedPacketPlay", "支付有礼", Log.Bucket.SKIPPED,
                    "需先开内开关");
            return;
        }
        long nowMin = System.currentTimeMillis() / 60000L;
        long pauseUntil = Status.promoprodPauseUntilMinutes();
        if (nowMin < pauseUntil) {
            MagicBoxLog.task("entityRedPacketPlay", "支付有礼", Log.Bucket.SKIPPED,
                    "访问被拒绝暂停中，约" + Math.max(1, (pauseUntil - nowMin + 59) / 60)
                            + "小时后恢复");
            return;
        }
        boolean forced = ExecContext.forceBypassesDone("entityRedPacketPlay");
        if (!forced && nowMin < Status.promoprodNextMinutes()) {
            MagicBoxLog.task("entityRedPacketPlay", "支付有礼", Log.Bucket.SKIPPED,
                    "未到查询间隔");
            return;
        }
        runUid = UserIdMap.getCurrentUid();
        int hours = intervalHours == null ? 6 : intervalHours.getValue();
        Status.markPromoprodNext(nowMin + Math.max(1, hours) * 60L);
        if (this.dailyLottery.getValue().booleanValue()) {
            safeRun("每日抽好礼", new Action() {
                @Override
                public void run() throws Exception {
                    runDailyLottery();
                }
            });
        }
        if (this.coinGame.getValue().booleanValue()) {
            safeRun("每日金币夺宝", new Action() {
                @Override
                public void run() throws Exception {
                    runCoinGame();
                }
            });
        }
        if (this.payAwardTasks.getValue().booleanValue()) {
            safeRun("做任务得红包", new Action() {
                @Override
                public void run() throws Exception {
                    runPayAwardTasks();
                }
            });
        }
        if (this.cookGame.getValue().booleanValue()) {
            safeRun("合成美食得红包", new Action() {
                @Override
                public void run() throws Exception {
                    runCookGame();
                }
            });
        }
        if (anyOld) {
            executeEntityTasks();
        }
    }

    private interface Action {
        void run() throws Exception;
    }

    private void safeRun(String label, Action action) {
        try {
            action.run();
            MagicBoxLog.task("entityRedPacketPlay::" + label, label,
                    Log.Bucket.SUCCESS, "已处理");
        } catch (Throwable t) {
            MagicBoxLog.failRaw("entityRedPacketPlay::" + label, label, "执行",
                    "promoprod", t.getClass().getSimpleName(),
                    String.valueOf(t.getMessage()), "", "本项失败", false, "");
        }
    }

    // ------------------------------------------------------------ 原有「我的快递 | 福利加」任务

    private void executeEntityTasks() {
        JSONObject resp = call(RPC_LIST, "[{\"consultAccessFlag\":true,\"taskCenInfo\":\"" + TASK_CEN_INFO + "\"}]");
        if (resp == null) { MagicBoxLog.runtime("实体红包：任务列表无响应"); return; }
        JSONArray tasks = resp.optJSONArray("taskDetailList");
        if (tasks == null || tasks.length() > 100) {
            MagicBoxLog.runtime(getName() + "：任务列表格式不明确[" + resp.optString("resultMsg", resp.optString("errorMessage", "")) + "]");
            return;
        }
        int total = 0;
        int completed = 0;
        int eventTasks = 0;
        int done = 0;
        int failed = 0;
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            if (task == null) {
                continue;
            }
            total++;
            String title = taskTitle(task);
            String status = task.optString("taskProcessStatus");
            if ("RECEIVE_SUCCESS".equals(status)) {
                completed++;
                continue;
            }
            if (!this.claimCompleted.getValue().booleanValue()) {
                MagicBoxLog.runtime("待处理[" + title + "] status=" + status);
                continue;
            }
            String appletId = task.optString("taskId", "");
            if (appletId.isEmpty()) {
                JSONObject base = task.optJSONObject("taskBaseInfo");
                appletId = base == null ? "" : base.optString("appletId", "");
            }
            boolean direct = "USER_TRIGGER".equals(task.optString("sendCampTriggerType")) && isImmediateClaim(task);
            if (!direct || appletId.isEmpty()) {
                eventTasks++;
                MagicBoxLog.runtime("需页面手动完成[" + title + "] status=" + status + " trigger=" + task.optString("sendCampTriggerType"));
                continue;
            }
            boolean canAccess = task.optBoolean("canAccess", false);
            boolean needSignUp = task.optBoolean("needSignUp", true);
            boolean ok = false;
            if (canAccess) {
                ok = trigger(appletId, "send");
            }
            if (!ok) {
                if (needSignUp && !canAccess) {
                    MagicBoxLog.runtime("[" + title + "] 今日报名次数已用完");
                    failed++;
                    continue;
                }
                if (trigger(appletId, "signup")) {
                    TimeUtil.sleep(900);
                    ok = trigger(appletId, "send");
                }
            }
            if (ok) {
                done++;
                MagicBoxLog.task("实体红包::" + title, title, Log.Bucket.SUCCESS, "");
            } else {
                failed++;
                MagicBoxLog.runtime("任务未成功[" + title + "]");
            }
        }
        if (done == 0 && failed == 0) {
            MagicBoxLog.task("entityRedPacketPlay::实体红包", "实体红包",
                    Log.Bucket.SKIPPED, "无可做任务");
        }
        String summary = getName() + "：本轮自动完成=" + done + "，事件任务=" + eventTasks + "，失败=" + failed;
        if (total > 0 && eventTasks == total - completed && done == 0) {
            summary += "（其余任务需在实体红包页面手动完成）";
        }
        MagicBoxLog.runtime(summary);
    }

    private boolean trigger(String appletId, String stageCode) {
        try {
            JSONObject body = new JSONObject();
            body.put("appletId", appletId);
            body.put("retryFlag", "true");
            body.put("stageCode", stageCode);
            body.put("taskCenInfo", TASK_CEN_INFO);
            JSONObject resp = call(RPC_TRIGGER, "[" + body + "]");
            if (resp == null) {
                return false;
            }
            if (isRisk(resp)) {
                MagicBoxLog.runtime(getName() + "：访问被拒绝，暂停24小时");
                return false;
            }
            JSONObject camp = resp.optJSONObject("campTriggerInfo");
            String status = camp == null ? "" : camp.optString("status");
            if (resp.optBoolean("success", false) && "SUCCESS".equals(status)) {
                return true;
            }
            MagicBoxLog.runtime("trigger " + appletId + " " + stageCode + " 未成功 status=" + status
                    + " msg=" + resp.optString("sub_msg", resp.optString("msg", "")));
            return false;
        } catch (Throwable t) {
            MagicBoxLog.runtime("trigger 异常: " + t.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isImmediateClaim(JSONObject task) {
        JSONObject ext = task.optJSONObject("taskExtProps");
        if (ext != null) {
            String detail = ext.optString("TASK_MORPHO_DETAIL", "");
            if (!detail.isEmpty()) {
                try {
                    if (new JSONObject(detail).optBoolean("immediateClaim", false)) {
                        return true;
                    }
                } catch (JSONException ignored) {
                }
            }
        }
        JSONObject material = task.optJSONObject("taskMaterial");
        return material != null && material.optBoolean("immediateClaim", false);
    }

    private static String taskTitle(JSONObject task) {
        JSONObject material = task.optJSONObject("taskMaterial");
        if (material != null) {
            String main = material.optString("taskMainTitle", "");
            String sub = material.optString("subTitle", "");
            if (!main.isEmpty()) {
                return sub.isEmpty() ? main : main + "(" + sub + ")";
            }
            if (!sub.isEmpty()) {
                return sub;
            }
        }
        JSONObject base = task.optJSONObject("taskBaseInfo");
        if (base != null) {
            String name = base.optString("appletName", "");
            if (!name.isEmpty()) {
                return name;
            }
        }
        return task.optString("taskId", "未知任务");
    }

    // ------------------------------------------------------------ 支付有礼公共请求辅助

    private JSONObject call(String method, String requestData) {
        try {
            if (runUid != null && !runUid.equals(UserIdMap.getCurrentUid())) {
                MagicBoxLog.runtime("支付有礼账号已切换，本轮停止");
                return null;
            }
            long wait = 1500L - (System.currentTimeMillis() - lastCallAt);
            if (lastCallAt > 0 && wait > 0) {
                TimeUtil.sleep(wait);
            }
            lastCallAt = System.currentTimeMillis();
            String raw = ApplicationHook.requestString(method, requestData, 1, -1);
            if (raw == null || raw.isEmpty()) {
                MagicBoxLog.runtime(method + " 无响应");
                return null;
            }
            JSONObject resp = new JSONObject(raw);
            if (isRisk(resp)) {
                Status.markPromoprodPauseUntil(
                        System.currentTimeMillis() / 60000L + 24L * 60L);
            }
            return resp;
        } catch (Throwable t) {
            MagicBoxLog.runtime(method + " 请求异常: " + t.getClass().getSimpleName());
            return null;
        }
    }

    private static boolean isRisk(JSONObject resp) {
        if (resp == null) {
            return false;
        }
        String code = resp.optString("errorCode", "");
        return resp.optInt("error", 0) == 1009
                || "1009".equals(code)
                || "访问被拒绝".equals(resp.optString("errorMessage"))
                || "访问被拒绝".equals(resp.optString("errorMsg"));
    }

    private static String brief(JSONObject resp) {
        if (resp == null) {
            return "无响应";
        }
        return "errorCode=" + resp.optString("errorCode", resp.optString("error", ""))
                + " errorMsg=" + resp.optString("errorMsg", resp.optString("errorMessage", ""));
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static JSONObject parseDetail(JSONObject task) {
        JSONObject ext = task.optJSONObject("taskExtProps");
        JSONObject detail = new JSONObject();
        if (ext != null) {
            String raw = ext.optString("TASK_MORPHO_DETAIL", "");
            if (!raw.isEmpty()) {
                try {
                    detail = new JSONObject(raw);
                } catch (JSONException ignored) {
                }
            }
            // 有些接口把 taskType/browseTime/taskTitle 等直接放在 taskExtProps 一级，缺的字段补进来
            java.util.Iterator<String> keys = ext.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if ("TASK_MORPHO_DETAIL".equals(key) || detail.has(key)) {
                    continue;
                }
                try {
                    detail.put(key, ext.opt(key));
                } catch (Throwable ignored) {
                }
            }
        }
        if (detail.optString("taskTitle", "").isEmpty()) {
            JSONObject material = task.optJSONObject("taskMaterial");
            if (material != null) {
                try {
                    detail.put("taskTitle", material.optString("taskTitle", ""));
                    if (detail.optString("taskType", "").isEmpty()) {
                        detail.put("taskType", material.optString("taskType", ""));
                    }
                    if (detail.optString("browseTime", "").isEmpty()) {
                        detail.put("browseTime", material.optString("browseTime", ""));
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return detail;
    }

    private JSONObject triggerWithBody(JSONObject body) {
        return call(RPC_TRIGGER, "[" + body + "]");
    }

    /** applet.trigger 成功判定：成功且返回 SUCCESS/PROCESS/RECEIVE_SUCCESS，或带发奖明细 */
    private static boolean campOk(JSONObject resp) {
        if (resp == null || !resp.optBoolean("success", false)) {
            return false;
        }
        JSONObject camp = resp.optJSONObject("campTriggerInfo");
        String status = camp == null ? "" : camp.optString("status");
        if ("SUCCESS".equals(status) || "PROCESS".equals(status)
                || "RECEIVE_SUCCESS".equals(status) || "RECEIVE_COMPLETE".equals(status)) {
            return true;
        }
        JSONArray prize = resp.optJSONArray("prizeSendInfo");
        return prize != null && prize.length() > 0;
    }

    // ------------------------------------------------------------ 1) 每日抽好礼

    private void runDailyLottery() throws Exception {
        String flag = "PromoprodRewards::lottery";
        if (Status.hasFlagToday(flag)) {
            MagicBoxLog.runtime("每日抽好礼：今日已处理");
            return;
        }
        JSONObject resp = call(RPC_PAY_HOME_REFRESH, payHomeBody("[\"LOTTERY_BENEFIT\"]"));
        if (resp == null) {
            return;
        }
        if (isRisk(resp)) {
            MagicBoxLog.runtime(getName() + "：每日抽好礼 访问被拒绝，稍后重试");
            return;
        }
        if (!resp.optBoolean("success", false)) {
            MagicBoxLog.runtime(getName() + "：每日抽好礼 查询未成功(" + brief(resp) + ")");
            return;
        }
        JSONObject data = resp.optJSONObject("data");
        JSONObject model = data == null ? null : data.optJSONObject("lotteryBenefitModel");
        if (model == null) {
            MagicBoxLog.runtime(getName() + "：每日抽好礼 未返回抽奖信息");
            return;
        }
        int remain = model.optInt("remainCount", 0);
        if (remain <= 0) {
            Status.flagToday(flag);
            MagicBoxLog.runtime(getName() + "：每日抽好礼 今日次数已用完");
            return;
        }
        // 每次最多连抽 5 次并放慢间隔，避免触发访问限制；剩余次数留给后续轮次继续
        int max = Math.min(remain, 5);
        int ok = 0;
        boolean risk = false;
        for (int i = 0; i < max; i++) {
            JSONObject r = call(RPC_LOTTERY_RECEIVE, lotteryBody());
            if (r == null) {
                break;
            }
            if (isRisk(r)) {
                risk = true;
                MagicBoxLog.runtime(getName() + "：每日抽好礼 访问被拒绝，稍后重试");
                break;
            }
            if (!r.optBoolean("success", false)) {
                MagicBoxLog.runtime("每日抽好礼 未成功(" + brief(r) + ")");
                break;
            }
            ok++;
            TimeUtil.sleep(2500L);
        }
        if (!risk && (ok >= remain || ok == 0)) {
            Status.flagToday(flag);
        }
        MagicBoxLog.runtime(getName() + "：每日抽好礼 本轮完成" + ok + "次"
                + (ok < remain ? "，剩余约" + Math.max(0, remain - ok) + "次(后续轮次继续)" : ""));
    }

    private String payHomeBody(String models) throws JSONException {
        JSONObject ext = payAppExt();
        JSONObject body = new JSONObject();
        body.put("extInfo", ext);
        body.put("models", models);
        body.put("sign", PAY_SIGN_DEFAULT);
        return "[" + body + "]";
    }

    private JSONObject payAppExt() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("ALIPAY_APP_VERSION", "12.12.50.8000");
        ext.put("appBundleVersion", "1.0.261223180335");
        ext.put("appVersion", "12.12.50.8000");
        ext.put("bundleVersion", "45");
        ext.put("certSourceType", "zfyl");
        ext.put("chInfo", "ch_shenquan");
        ext.put("codeToken", "45");
        ext.put("meetingBenefitBundleVersion", "45");
        ext.put("osType", "Android");
        ext.put("osVersion", "13");
        ext.put("regionEdition", "");
        ext.put("sysTriger", "Android");
        return ext;
    }

    private String lotteryBody() throws JSONException {
        JSONObject ext = payAppExt();
        ext.put("deviceModel", "XiaomiMi10");
        ext.put("phoneBrand", "Xiaomi");
        ext.put("phoneModelId", "Xiaomi Mi 10");
        JSONObject body = new JSONObject();
        body.put("extInfo", ext);
        body.put("stageCode", "RECOMMEND");
        body.put("version", "v2");
        return "[" + body + "]";
    }

    // ------------------------------------------------------------ 2) 每日金币夺宝

    private void runCoinGame() throws Exception {
        String flag = "PromoprodRewards::coinGame";
        if (Status.hasFlagToday(flag)) {
            MagicBoxLog.runtime("每日金币夺宝：今日已处理");
            return;
        }
        JSONObject home = call(RPC_COIN_HOME, coinHomeBody());
        if (home == null) {
            return;
        }
        if (isRisk(home)) {
            MagicBoxLog.runtime(getName() + "：每日金币夺宝 访问被拒绝，稍后重试");
            return;
        }
        if (!home.optBoolean("success", false)) {
            MagicBoxLog.runtime(getName() + "：每日金币夺宝 查询未成功(" + brief(home) + ")");
            return;
        }
        JSONObject data = home.optJSONObject("data");
        if (data == null) {
            return;
        }
        boolean didSign = false;
        boolean signedToday = false;
        JSONObject taskModel = data.optJSONObject("taskModel");
        JSONArray taskList = taskModel == null ? null : taskModel.optJSONArray("taskList");
        if (taskList != null) {
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                JSONObject detail = parseDetail(task);
                JSONObject extProps = task.optJSONObject("taskExtProps");
                boolean signTask = "true".equals(detail.optString("signTaskFlag", ""))
                        || (extProps != null && "true".equals(String.valueOf(extProps.opt("signTaskFlag"))));
                String title = detail.optString("taskTitle", "");
                String taskType = detail.optString("TASK_TYPE", "");
                if (!signTask && !(title.contains("签到") && "SIGNUP".equals(taskType))) {
                    continue;
                }
                String status = task.optString("taskStatus", "");
                if ("RECEIVE_COMPLETE".equals(status) || "RECEIVE_SUCCESS".equals(status)) {
                    signedToday = true;
                    break;
                }
                String taskId = task.optString("taskId", "");
                String taskCenId = task.optString("taskCenId", "");
                if (taskId.isEmpty()) {
                    continue;
                }
                JSONObject memo = new JSONObject();
                memo.put("scene", "BROWSE_TASK");
                memo.put("subjectId", taskId);
                memo.put("subjectName", title.isEmpty() ? "今日签到" : title);
                JSONObject ext = new JSONObject();
                ext.put("BIZ_MEMO", memo.toString());
                JSONObject body = new JSONObject();
                body.put("appletId", taskId);
                body.put("extInfo", ext);
                body.put("stageCode", "receive");
                body.put("taskCenId", taskCenId);
                JSONObject r = triggerWithBody(body);
                if (isRisk(r)) {
                    MagicBoxLog.runtime(getName() + "：每日金币夺宝 访问被拒绝，稍后重试");
                    return;
                }
                if (campOk(r)) {
                    didSign = true;
                    signedToday = true;
                    MagicBoxLog.runtime(getName() + "：每日金币夺宝 签到成功[" + (title.isEmpty() ? "今日签到" : title) + "]");
                } else {
                    MagicBoxLog.runtime("每日金币夺宝 签到未成功(" + brief(r) + ")");
                }
                break;
            }
        }
        if (!didSign && !signedToday && taskModel != null) {
            JSONArray completed = taskModel.optJSONArray("completedTaskList");
            if (completed != null) {
                for (int i = 0; i < completed.length(); i++) {
                    JSONObject done = completed.optJSONObject(i);
                    if (done == null) {
                        continue;
                    }
                    JSONObject extProps = done.optJSONObject("taskExtProps");
                    if (extProps != null && "true".equals(String.valueOf(extProps.opt("signTaskFlag")))) {
                        signedToday = true;
                        break;
                    }
                }
            }
        }
        if (signedToday && !didSign) {
            MagicBoxLog.runtime("每日金币夺宝 今日已签到");
        }
        if (didSign) {
            // 签到后金币余额变化，重新拉取首页数据
            JSONObject refreshed = call(RPC_COIN_HOME, coinHomeBody());
            if (refreshed != null && refreshed.optBoolean("success", false) && refreshed.optJSONObject("data") != null) {
                data = refreshed.optJSONObject("data");
            } else {
                JSONObject gc = data.optJSONObject("goldCoin");
                if (gc != null) {
                    gc.put("coinBalance", gc.optInt("coinBalance", 0) + 10);
                }
            }
        }
        int coinBalance = 0;
        JSONObject goldCoin = data.optJSONObject("goldCoin");
        if (goldCoin != null) {
            coinBalance = goldCoin.optInt("coinBalance", 0);
        }
        int actionCount = didSign ? 1 : 0;
        // 周周夺宝：同一期活动只参与 1 份
        JSONObject scheduledDraw = data.optJSONObject("scheduledDraw");
        if (scheduledDraw != null) {
            String activityNo = scheduledDraw.optString("activityNo", "");
            String activityStatus = scheduledDraw.optString("activityStatus", "");
            int cost = parseInt(scheduledDraw.optString("coinCost", "10"), 10);
            String lastActivity = RuntimeInfo.getInstance().getString("PromoprodRewards.coinBetActivity");
            boolean already = lastActivity != null && !activityNo.isEmpty() && activityNo.equals(lastActivity);
            if ("BETTING".equals(activityStatus) && !already && cost > 0 && coinBalance >= cost) {
                JSONObject body = new JSONObject();
                body.put("activityNo", activityNo);
                body.put("betCount", 1);
                body.put("requestId", UUID.randomUUID().toString());
                JSONObject r = call(RPC_COIN_BET, "[" + body + "]");
                if (isRisk(r)) {
                    MagicBoxLog.runtime(getName() + "：每日金币夺宝 参与夺宝被拒绝，稍后重试");
                    return;
                }
                JSONObject rd = r == null ? null : r.optJSONObject("data");
                String st = rd == null ? "" : rd.optString("status", "");
                if (r != null && r.optBoolean("success", false) && "DEBIT_SUCCESS".equals(st)) {
                    coinBalance -= cost;
                    actionCount++;
                    RuntimeInfo.getInstance().put("PromoprodRewards.coinBetActivity", activityNo);
                    MagicBoxLog.runtime(getName() + "：每日金币夺宝 已参与" + activityNo + "（消耗" + cost + "金币）");
                } else {
                    String msg = r == null ? "" : r.optString("errorMsg", r.optString("errorMessage", ""));
                    if (msg.contains("已参与") || msg.contains("已兑换") || msg.contains("重复") || msg.contains("参与过") || msg.contains("上限")) {
                        RuntimeInfo.getInstance().put("PromoprodRewards.coinBetActivity", activityNo);
                    }
                    MagicBoxLog.runtime("每日金币夺宝 参与夺宝未成功(" + brief(r) + " status=" + st + ")");
                }
            } else if (already) {
                MagicBoxLog.runtime("每日金币夺宝 本期" + activityNo + "已参与");
            }
        }
        // 天天夺好物：每日最多自动抽 1 次，优先支付红包，其次最便宜的可抽商品
        String instantFlag = "PromoprodRewards::coinInstant";
        JSONObject instantDraw = data.optJSONObject("instantDraw");
        JSONArray goodsList = instantDraw == null ? null : instantDraw.optJSONArray("goodsList");
        if (!Status.hasFlagToday(instantFlag) && goodsList != null && goodsList.length() > 0) {
            JSONObject best = null;
            int bestCost = Integer.MAX_VALUE;
            boolean bestIsRedPacket = false;
            for (int i = 0; i < goodsList.length(); i++) {
                JSONObject g = goodsList.optJSONObject(i);
                if (g == null || !g.optBoolean("canDraw", false) || !"AVAILABLE".equals(g.optString("status", ""))) {
                    continue;
                }
                String cardNo = g.optString("cardNo", "");
                int cost = parseInt(g.optString("coinCost", ""), Integer.MAX_VALUE);
                if (cardNo.isEmpty() || cost > coinBalance) {
                    continue;
                }
                boolean red = cardNo.contains("red_packet");
                if (best == null || (red && !bestIsRedPacket) || (red == bestIsRedPacket && cost < bestCost)) {
                    best = g;
                    bestCost = cost;
                    bestIsRedPacket = red;
                }
            }
            if (best != null) {
                JSONObject body = new JSONObject();
                body.put("bizType", "COIN_CENTER");
                body.put("cardNo", best.optString("cardNo", ""));
                body.put("extInfo", coinExt());
                body.put("version", "v1");
                JSONObject r = call(RPC_COIN_INSTANT_DRAW, "[" + body + "]");
                if (isRisk(r)) {
                    MagicBoxLog.runtime(getName() + "：每日金币夺宝 立即抽奖被拒绝，稍后重试");
                    return;
                }
                if (r != null && r.optBoolean("success", false)) {
                    actionCount++;
                    Status.flagToday(instantFlag);
                    JSONObject rd = r.optJSONObject("data");
                    JSONObject benefit = rd == null ? null : rd.optJSONObject("lotteryBenefit");
                    String drawStatus = benefit == null ? "" : benefit.optString("drawStatus", "");
                    MagicBoxLog.runtime(getName() + "：每日金币夺宝 已抽[" + best.optString("name", best.optString("cardNo", ""))
                            + "]" + ("WIN".equals(drawStatus) ? "中奖" : ""));
                } else {
                    MagicBoxLog.runtime("每日金币夺宝 立即抽奖未成功(" + brief(r) + ")");
                }
            }
        }
        Status.flagToday(flag);
        MagicBoxLog.runtime(getName() + "：每日金币夺宝 本轮动作" + actionCount + "个，金币余额约" + Math.max(0, coinBalance));
    }

    private String coinHomeBody() throws JSONException {
        JSONObject body = new JSONObject();
        body.put("extInfo", coinExt());
        return "[" + body + "]";
    }

    private JSONObject coinExt() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("appVersion", "12.12.50.8000");
        ext.put("bundleVersion", "99999999");
        ext.put("certSourceType", "zfyl");
        ext.put("chInfo", "ch_homepage");
        ext.put("codeToken", "99999999");
        ext.put("meetingBenefitBundleVersion", "99999999");
        ext.put("nfcEnabled", 0);
        ext.put("osVersion", "13");
        ext.put("phoneBrand", "Xiaomi");
        ext.put("phoneModelId", "Xiaomi Mi 10");
        ext.put("regionEdition", "");
        ext.put("sysTriger", "Android");
        return ext;
    }

    // ------------------------------------------------------------ 3) 做任务得红包

    private void runPayAwardTasks() throws Exception {
        JSONObject resp = call(RPC_PAY_HOME_REFRESH, payHomeTaskBody());
        if (resp == null) {
            return;
        }
        if (isRisk(resp)) {
            MagicBoxLog.runtime(getName() + "：做任务得红包 访问被拒绝，稍后重试");
            return;
        }
        if (!resp.optBoolean("success", false)) {
            MagicBoxLog.runtime(getName() + "：做任务得红包 查询未成功(" + brief(resp) + ")");
            return;
        }
        JSONObject data = resp.optJSONObject("data");
        JSONObject model = data == null ? null : data.optJSONObject("payAwardTaskModel");
        JSONArray tasks = model == null ? null : model.optJSONArray("taskList");
        if (tasks == null) {
            MagicBoxLog.runtime(getName() + "：做任务得红包 任务列表为空");
            return;
        }
        int total = 0;
        int alreadyDone = 0;
        int eventCount = 0;
        int done = 0;
        int failed = 0;
        int attempted = 0;
        int pending = 0;
        boolean risk = false;
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            if (task == null) {
                continue;
            }
            total++;
            JSONObject detail = parseDetail(task);
            String taskType = detail.optString("taskType", "");
            String title = detail.optString("taskTitle", task.optString("taskId", "未知任务"));
            if (!"BROWSE_TASK".equals(taskType)) {
                eventCount++;
                continue;
            }
            String status = task.optString("taskProcessStatus", task.optString("taskStatus", ""));
            String taskId = task.optString("taskId", "");
            String taskCenId = task.optString("taskCenId", "");
            if (taskCenId.isEmpty()) {
                taskCenId = PAY_TASK_CEN_ID;
            }
            if ("TO_RECEIVE".equals(status)) {
                // 已完成待领奖（此时 period 也是满的，必须先处理领取）：直接调用 receive 领取
                if (attempted >= 6) {
                    pending++;
                    continue;
                }
                if (taskId.isEmpty()) {
                    continue;
                }
                attempted++;
                JSONObject rr = payReceive(taskId, taskCenId);
                if (isRisk(rr)) {
                    risk = true;
                    MagicBoxLog.runtime(getName() + "：做任务得红包 领奖被拒绝，稍后重试");
                    break;
                }
                if (campOk(rr)) {
                    done++;
                    MagicBoxLog.runtime(getName() + "：做任务得红包 领取[" + title + "]");
                } else {
                    failed++;
                    MagicBoxLog.runtime("做任务得红包[" + title + "]领奖未成功 " + brief(rr));
                }
                continue;
            }
            int cur = task.optInt("periodCurrentCompleteNum", 0);
            int totalPer = task.optInt("periodTotalCompleteNum", 0);
            if ("RECEIVE_SUCCESS".equals(status) || "RECEIVE_COMPLETE".equals(status)
                    || (totalPer > 0 && cur >= totalPer)) {
                alreadyDone++;
                continue;
            }
            if (attempted >= 6) {
                pending++;
                continue;
            }
            if (taskId.isEmpty()) {
                continue;
            }
            int browseTime = parseInt(detail.optString("browseTime", "15"), 15);
            if (browseTime < 3) {
                browseTime = 3;
            } else if (browseTime > 30) {
                browseTime = 30;
            }
            String origStatus = status;
            boolean needSignup = "NONE_SIGNUP".equals(status);
            if (needSignup) {
                JSONObject ext = payTaskExt();
                ext.put("regSourceCode", "TASK_CARD_LIST");
                JSONObject body = new JSONObject();
                body.put("appletId", taskId);
                body.put("extInfo", ext);
                body.put("stageCode", "signup");
                body.put("taskCenId", taskCenId);
                JSONObject sr = triggerWithBody(body);
                if (isRisk(sr)) {
                    risk = true;
                    MagicBoxLog.runtime(getName() + "：做任务得红包 访问被拒绝，稍后重试");
                    break;
                }
                if (!campOk(sr)) {
                    failed++;
                    attempted++;
                    MagicBoxLog.runtime("做任务得红包[" + title + "]报名未成功 " + brief(sr));
                    continue;
                }
            }
            attempted++;
            TimeUtil.sleep((browseTime + 1) * 1000L);
            JSONObject sendExt = new JSONObject();
            sendExt.put("experimentName", detail.optString("experimentName", ""));
            sendExt.put("prizeAmount", detail.optString("prizeAmount", ""));
            JSONObject spm = new JSONObject();
            spm.put("taskCenId", taskCenId);
            spm.put("taskId", taskId);
            spm.put("taskStatus", origStatus);
            JSONObject body = new JSONObject();
            body.put("appletId", taskId);
            body.put("browseTime", String.valueOf(browseTime));
            body.put("extInfo", sendExt);
            body.put("spmParams", spm);
            body.put("stageCode", "send");
            body.put("taskCenId", taskCenId);
            JSONObject sendResp = triggerWithBody(body);
            if (isRisk(sendResp)) {
                risk = true;
                MagicBoxLog.runtime(getName() + "：做任务得红包 访问被拒绝，稍后重试");
                break;
            }
            if (campOk(sendResp)) {
                // 浏览完成后还需调用 receive 才真正到账（页面按钮会变为「去领取」）
                TimeUtil.sleep(800L);
                JSONObject rr = payReceive(taskId, taskCenId);
                if (isRisk(rr)) {
                    risk = true;
                    MagicBoxLog.runtime(getName() + "：做任务得红包 领奖被拒绝，稍后重试");
                    break;
                }
                if (campOk(rr)) {
                    done++;
                    MagicBoxLog.runtime(getName() + "：做任务得红包 完成并领取[" + title + "]" + (browseTime != 0 ? "(" + browseTime + "秒)" : ""));
                } else {
                    MagicBoxLog.runtime("做任务得红包[" + title + "]待领奖 " + brief(rr));
                }
            } else {
                failed++;
                MagicBoxLog.runtime("做任务得红包[" + title + "]发奖未成功 " + brief(sendResp));
            }
        }
        String summary = getName() + "：做任务得红包 任务=" + total + "，已完成=" + alreadyDone + "，本轮完成=" + done
                + "，事件任务=" + eventCount + "，待下轮=" + pending + "，失败=" + failed;
        if (risk) {
            summary += "（触发访问限制，稍后重试）";
        }
        MagicBoxLog.runtime(summary);
    }

    private String payHomeTaskBody() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("ALIPAY_APP_VERSION", "12.12.50.8000");
        ext.put("appBundleVersion", "1.0.261223180335");
        ext.put("bundleVersion", "45");
        ext.put("certSourceType", "zfyl");
        ext.put("codeToken", "45");
        ext.put("meetingBenefitBundleVersion", "45");
        ext.put("regionEdition", "");
        ext.put("sysTriger", "Android");
        ext.put("taskPageNum", 1);
        ext.put("taskPageSize", 100);
        JSONObject body = new JSONObject();
        body.put("extInfo", ext);
        body.put("models", "[\"TASK_BENEFIT\"]");
        body.put("sign", PAY_SIGN_DEFAULT);
        return "[" + body + "]";
    }

    private JSONObject payTaskExt() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("ALIPAY_APP_VERSION", "12.12.50.8000");
        ext.put("appBundleVersion", "1.0.261223180335");
        ext.put("bundleVersion", "45");
        ext.put("certSourceType", "zfyl");
        ext.put("codeToken", "45");
        ext.put("meetingBenefitBundleVersion", "45");
        ext.put("regionEdition", "");
        ext.put("sysTriger", "Android");
        return ext;
    }

    /** 做任务得红包：已完成待领奖的任务调用 receive 领取奖励 */
    private JSONObject payReceive(String taskId, String taskCenId) {
        try {
            JSONObject body = new JSONObject();
            body.put("appletId", taskId);
            body.put("extInfo", payTaskExt());
            body.put("stageCode", "receive");
            body.put("taskCenId", taskCenId);
            return triggerWithBody(body);
        } catch (Throwable t) {
            MagicBoxLog.runtime("做任务得红包 receive 异常: " + t.getClass().getSimpleName());
            return null;
        }
    }

    // ------------------------------------------------------------ 4) 合成美食得红包

    private void runCookGame() throws Exception {
        JSONObject home = call(RPC_COOK_HOME, cookHomeBody());
        if (home == null) {
            return;
        }
        if (isRisk(home)) {
            MagicBoxLog.runtime(getName() + "：合成美食得红包 访问被拒绝，稍后重试");
            return;
        }
        if (!home.optBoolean("success", false)) {
            MagicBoxLog.runtime(getName() + "：合成美食得红包 查询未成功(" + brief(home) + ")");
            return;
        }
        JSONObject data = home.optJSONObject("data");
        if (data == null) {
            return;
        }
        int actions = 0;
        // 1) 每日签到领碰金币
        JSONObject signIn = data.optJSONObject("signIn");
        JSONArray signList = signIn == null ? null : signIn.optJSONArray("signInList");
        boolean signable = false;
        if (signList != null) {
            long today = signIn.optLong("today", 0L);
            for (int i = 0; i < signList.length(); i++) {
                JSONObject item = signList.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                boolean isToday = today > 0 ? item.optLong("date", -1L) == today : i == signList.length() - 1;
                if (isToday && "SIGNABLE".equals(item.optString("status", ""))) {
                    signable = true;
                    break;
                }
            }
        }
        if (signable) {
            JSONObject r = call(RPC_COOK_SIGN_IN, cookSignInBody());
            if (isRisk(r)) {
                MagicBoxLog.runtime(getName() + "：合成美食得红包 访问被拒绝，稍后重试");
                return;
            }
            if (r != null && r.optBoolean("success", false)) {
                actions++;
                MagicBoxLog.runtime(getName() + "：合成美食得红包 签到成功");
            } else {
                MagicBoxLog.runtime("合成美食得红包 签到未成功(" + brief(r) + ")");
            }
        }
        // 2) 做任务得食材（只做浏览任务）
        JSONObject userAtlas = data.optJSONObject("userAtlas");
        JSONObject atlasAccess = data.optJSONObject("atlasAccess");
        int taskDone = 0;
        int taskClaimed = 0;
        int taskAttempted = 0;
        boolean risk = false;
        boolean needClaim = false;
        JSONObject tq = call(RPC_COOK_TASK_QUERY, cookTaskQueryBody());
        if (isRisk(tq)) {
            MagicBoxLog.runtime(getName() + "：合成美食得红包 访问被拒绝，稍后重试");
            return;
        }
        JSONArray taskList = tq == null || tq.optJSONObject("data") == null ? null : tq.optJSONObject("data").optJSONArray("taskList");
        if (taskList != null) {
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String status = task.optString("taskStatus", task.optString("taskProcessStatus", ""));
                if ("TO_RECEIVE".equals(status)) {
                    boolean[] rf = new boolean[1];
                    int claimedNow = cookClaimOne(task, rf);
                    if (rf[0]) {
                        risk = true;
                        break;
                    }
                    if (claimedNow > 0) {
                        taskClaimed += claimedNow;
                        actions += claimedNow;
                    }
                    continue;
                }
                JSONObject detail = parseDetail(task);
                if (!"BROWSE_TASK".equals(detail.optString("taskType", ""))) {
                    continue;
                }
                if ("RECEIVE_SUCCESS".equals(status) || "RECEIVE_COMPLETE".equals(status)) {
                    continue;
                }
                if (taskAttempted >= 6) {
                    break;
                }
                String taskId = task.optString("taskId", "");
                if (taskId.isEmpty()) {
                    continue;
                }
                String taskCenId = task.optString("taskCenId", "");
                if (taskCenId.isEmpty()) {
                    taskCenId = COOK_TASK_CEN_ID;
                }
                String title = detail.optString("taskTitle", taskId);
                int browseTime = parseInt(detail.optString("browseTime", "15"), 15);
                if (browseTime < 3) {
                    browseTime = 3;
                } else if (browseTime > 30) {
                    browseTime = 30;
                }
                if ("NONE_SIGNUP".equals(status)) {
                    JSONObject body = new JSONObject();
                    body.put("appletId", taskId);
                    body.put("extInfo", cookExt());
                    body.put("stageCode", "signup");
                    body.put("taskCenId", taskCenId);
                    JSONObject sr = triggerWithBody(body);
                    if (isRisk(sr)) {
                        risk = true;
                        MagicBoxLog.runtime(getName() + "：合成美食得红包 访问被拒绝，稍后重试");
                        break;
                    }
                    if (!campOk(sr)) {
                        taskAttempted++;
                        MagicBoxLog.runtime("合成美食得红包[" + title + "]报名未成功 " + brief(sr));
                        continue;
                    }
                }
                taskAttempted++;
                TimeUtil.sleep((browseTime + 1) * 1000L);
                JSONObject body = new JSONObject();
                body.put("appletId", taskId);
                body.put("extInfo", cookSendExt());
                body.put("stageCode", "send");
                body.put("taskCenId", taskCenId);
                JSONObject sendResp = triggerWithBody(body);
                if (isRisk(sendResp)) {
                    risk = true;
                    MagicBoxLog.runtime(getName() + "：合成美食得红包 访问被拒绝，稍后重试");
                    break;
                }
                if (campOk(sendResp)) {
                    taskDone++;
                    actions++;
                    needClaim = true;
                    MagicBoxLog.runtime(getName() + "：合成美食得红包 完成任务[" + title + "](" + browseTime + "秒)");
                } else {
                    MagicBoxLog.runtime("合成美食得红包[" + title + "]发奖未成功 " + brief(sendResp));
                }
            }
        }
        if (risk) {
            MagicBoxLog.runtime(getName() + "：合成美食得红包 触发访问限制，本轮已提前结束");
            return;
        }
        if (needClaim) {
            // 浏览任务完成后状态变为「待领奖」，刷新任务列表拿到 taskOrderId 再领取
            TimeUtil.sleep(700L);
            JSONObject tq2 = call(RPC_COOK_TASK_QUERY, cookTaskQueryBody());
            if (isRisk(tq2)) {
                MagicBoxLog.runtime(getName() + "：合成美食得红包 访问被拒绝，稍后重试");
                return;
            }
            JSONArray list2 = tq2 == null || tq2.optJSONObject("data") == null ? null : tq2.optJSONObject("data").optJSONArray("taskList");
            if (list2 != null) {
                for (int i = 0; i < list2.length(); i++) {
                    JSONObject task = list2.optJSONObject(i);
                    if (task == null || !"TO_RECEIVE".equals(task.optString("taskStatus", task.optString("taskProcessStatus", "")))) {
                        continue;
                    }
                    boolean[] rf = new boolean[1];
                    int claimedNow = cookClaimOne(task, rf);
                    if (rf[0]) {
                        risk = true;
                        break;
                    }
                    if (claimedNow > 0) {
                        taskClaimed += claimedNow;
                        actions += claimedNow;
                    }
                }
            }
            if (risk) {
                MagicBoxLog.runtime(getName() + "：合成美食得红包 领奖被拒绝，稍后重试");
                return;
            }
        }
        if (taskDone > 0) {
            // 浏览任务会发放食材，刷新图鉴进度后再判断能否合成
            JSONObject rf = call(RPC_COOK_HOME_REFRESH, cookHomeRefreshBody());
            if (rf != null && rf.optBoolean("success", false) && rf.optJSONObject("data") != null) {
                JSONObject rd = rf.optJSONObject("data");
                if (rd.optJSONObject("userAtlas") != null) {
                    userAtlas = rd.optJSONObject("userAtlas");
                }
                if (rd.optJSONObject("atlasAccess") != null) {
                    atlasAccess = rd.optJSONObject("atlasAccess");
                }
            }
        }
        // 3) 抢红包/抽食材，直到可合成或次数用完
        int drawDone = 0;
        String status = progressStatus(userAtlas);
        boolean canMerge = progressCanMerge(userAtlas);
        boolean merged = false;
        boolean awarded = false;
        if (!"AWARED".equals(status) && !(("COMPLETED".equals(status)) || ("INCOMPLETE".equals(status) && canMerge))) {
            int remain = atlasAccess == null ? 0 : atlasAccess.optInt("remainCount", 0);
            // 每次最多抽 8 次并放慢间隔，避免触发访问限制；没合成完后续轮次继续
            int maxDraws = Math.min(remain, 8);
            for (int i = 0; i < maxDraws; i++) {
                JSONObject dr = call(RPC_COOK_RECEIVE, cookLotteryBody());
                if (dr == null) {
                    break;
                }
                if (isRisk(dr)) {
                    MagicBoxLog.runtime(getName() + "：合成美食得红包 抢红包被拒绝，稍后重试");
                    break;
                }
                if (!dr.optBoolean("success", false)) {
                    MagicBoxLog.runtime("合成美食得红包 抢红包未成功(" + brief(dr) + ")");
                    break;
                }
                drawDone++;
                TimeUtil.sleep(2000L);
                JSONObject rf = call(RPC_COOK_HOME_REFRESH, cookHomeRefreshBody());
                if (rf != null && rf.optBoolean("success", false)) {
                    JSONObject rd = rf.optJSONObject("data");
                    if (rd != null) {
                        if (rd.optJSONObject("userAtlas") != null) {
                            userAtlas = rd.optJSONObject("userAtlas");
                        }
                        if (rd.optJSONObject("atlasAccess") != null) {
                            atlasAccess = rd.optJSONObject("atlasAccess");
                        }
                    }
                }
                status = progressStatus(userAtlas);
                canMerge = progressCanMerge(userAtlas);
                if ("INCOMPLETE".equals(status) && canMerge) {
                    break;
                }
                if (!"INCOMPLETE".equals(status)) {
                    break;
                }
                if (atlasAccess == null || atlasAccess.optInt("remainCount", 0) <= 0) {
                    break;
                }
            }
            actions += drawDone;
            MagicBoxLog.runtime(getName() + "：合成美食得红包 抢红包" + drawDone + "次，当前状态=" + status);
        }
        // 4) 合成/领奖
        if ("INCOMPLETE".equals(status) && canMerge) {
            JSONObject mr = cookMerge("MERGE");
            if (isRisk(mr)) {
                MagicBoxLog.runtime(getName() + "：合成美食得红包 合成被拒绝，稍后重试");
                return;
            }
            if (mr != null && mr.optBoolean("success", false)) {
                merged = true;
                status = "COMPLETED";
                MagicBoxLog.runtime(getName() + "：合成美食得红包 合成八宝饭成功");
                TimeUtil.sleep(900L);
            } else {
                MagicBoxLog.runtime("合成美食得红包 合成未成功(" + brief(mr) + ")");
            }
        }
        if ("COMPLETED".equals(status)) {
            JSONObject ar = cookMerge("AWARD");
            if (isRisk(ar)) {
                MagicBoxLog.runtime(getName() + "：合成美食得红包 领奖被拒绝，稍后重试");
                return;
            }
            if (ar != null && ar.optBoolean("success", false)) {
                awarded = true;
                actions++;
                MagicBoxLog.runtime(getName() + "：合成美食得红包 领取合成红包成功");
            } else {
                MagicBoxLog.runtime("合成美食得红包 领奖未成功(" + brief(ar) + ")");
            }
        }
        MagicBoxLog.runtime(getName() + "：合成美食得红包 本轮完成=任务" + taskDone + "/领任务奖" + taskClaimed + "/抽奖" + drawDone
                + "/合成" + (merged ? "1" : "0") + "/领合成奖" + (awarded ? "1" : "0") + "，状态=" + status);
    }

    /** 合成美食任务「待领奖」：调用 jz.task.receive 领取；成功返回 1 */
    private int cookClaimOne(JSONObject task, boolean[] riskFlag) {
        try {
            String taskId = task.optString("taskId", "");
            String orderId = task.optString("taskOrderId", "");
            if (taskId.isEmpty() || orderId.isEmpty()) {
                return 0;
            }
            String title = parseDetail(task).optString("taskTitle", taskId);
            JSONObject ext = cookSendExt();
            ext.put("bizSource", "TASK_PANEL");
            JSONObject body = new JSONObject();
            body.put("taskId", taskId);
            body.put("taskOrderId", orderId);
            body.put("bizType", COOK_BIZ_TYPE);
            body.put("extInfo", ext);
            JSONObject r = call(RPC_COOK_TASK_RECEIVE, "[" + body + "]");
            if (isRisk(r)) {
                riskFlag[0] = true;
                MagicBoxLog.runtime(getName() + "：合成美食得红包 领奖被拒绝，稍后重试");
                return 0;
            }
            if (r != null && r.optBoolean("success", false)) {
                MagicBoxLog.runtime(getName() + "：合成美食得红包 领取任务奖励[" + title + "]");
                return 1;
            }
            MagicBoxLog.runtime("合成美食得红包[" + title + "]领奖未成功 " + brief(r));
            return 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String progressStatus(JSONObject userAtlas) {
        JSONObject progress = userAtlas == null ? null : userAtlas.optJSONObject("progress");
        return progress == null ? "" : progress.optString("status", "");
    }

    private static boolean progressCanMerge(JSONObject userAtlas) {
        JSONObject progress = userAtlas == null ? null : userAtlas.optJSONObject("progress");
        return progress != null && progress.optBoolean("canMerge", false);
    }

    private String cookHomeBody() throws JSONException {
        JSONObject body = new JSONObject();
        body.put("bizType", COOK_BIZ_TYPE);
        body.put("extInfo", cookExt());
        body.put("source", "OTHER");
        return "[" + body + "]";
    }

    private String cookHomeRefreshBody() throws JSONException {
        JSONObject body = new JSONObject();
        body.put("bizType", COOK_BIZ_TYPE);
        body.put("extInfo", cookExt());
        body.put("models", new JSONArray("[\"GATHER_USER_ATLAS\",\"ATLAS_ACCESS\"]"));
        body.put("source", "OTHER");
        return "[" + body + "]";
    }

    private String cookTaskQueryBody() throws JSONException {
        JSONObject ext = cookExt();
        ext.put("consultTask", 1);
        JSONObject body = new JSONObject();
        body.put("bizType", COOK_BIZ_TYPE);
        body.put("consultTask", 1);
        body.put("extInfo", ext);
        return "[" + body + "]";
    }

    private String cookSignInBody() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("ALIPAY_APP_VERSION", "12.12.50");
        ext.put("bundleVersion", "99999999");
        ext.put("certSourceType", "winter26");
        ext.put("chInfo", CH_ZFYL);
        ext.put("codeToken", "99999999");
        ext.put("meetingBenefitBundleVersion", "99999999");
        ext.put("nfcEnabled", 0);
        ext.put("sign", "");
        ext.put("source", "OTHER");
        ext.put("sysTriger", "Android");
        JSONObject body = new JSONObject();
        body.put("extInfo", ext);
        return "[" + body + "]";
    }

    private String cookLotteryBody() throws JSONException {
        JSONObject ext = cookExt();
        ext.put("actionType", "MANUAL_LOTTERY");
        ext.put("deviceModel", "XiaomiMi10");
        ext.put("nfcEnabled", 0);
        ext.put("phoneBrand", "Xiaomi");
        ext.put("phoneModelId", "Xiaomi Mi 10");
        JSONObject body = new JSONObject();
        body.put("bizType", COOK_BIZ_TYPE);
        body.put("extInfo", ext);
        body.put("source", "OTHER");
        body.put("stageCode", "RECOMMEND");
        body.put("version", "v2");
        return "[" + body + "]";
    }

    private JSONObject cookExt() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("ALIPAY_APP_VERSION", "12.12.50");
        ext.put("bundleVersion", "99999999");
        ext.put("certSourceType", "winter26");
        ext.put("chInfo", CH_ZFYL);
        ext.put("codeToken", "99999999");
        ext.put("meetingBenefitBundleVersion", "99999999");
        ext.put("regionEdition", "");
        ext.put("sysTriger", "Android");
        return ext;
    }

    /** 任务完成上报(send)时页面只带这三个字段 */
    private JSONObject cookSendExt() throws JSONException {
        JSONObject ext = new JSONObject();
        ext.put("chInfo", CH_ZFYL);
        ext.put("regionEdition", "");
        ext.put("sysTriger", "Android");
        return ext;
    }

    private JSONObject cookMerge(String type) {
        try {
            JSONObject body = new JSONObject();
            body.put("bizType", COOK_BIZ_TYPE);
            body.put("extInfo", cookExt());
            body.put("source", "OTHER");
            body.put("type", type);
            return call(RPC_COOK_MERGE, "[" + body + "]");
        } catch (Throwable t) {
            MagicBoxLog.runtime("合成美食得红包 merge 异常: " + t.getClass().getSimpleName());
            return null;
        }
    }
}
