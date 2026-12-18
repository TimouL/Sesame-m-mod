package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.ChongyaTaskListMap;

/**
 * 冲鸭攒话费浏览任务（实验 A：只报名 + 等待 + 轮询，不打开目标页）。
 * <p>流程（抓包实证，见 CHONGYA_AUTOTASK_DESIGN.md）：拉任务列表 → 只做 BROWSER 任务 →
 * task/signup/V2 报名 → 按服务端下发的 taskBrowseTime 停留（缺失则 25 秒）→
 * task/status/query 轮询（status=2 且 sendStatus=3 即完成）→ 余额核对。
 * <p>没有完成/领奖接口：完成是目标页自己的后端上报的，奖励随完成自动到账（余额 +2 实证），
 * 故 {@link TaskAttemptPolicy} 的 Award 传 null；完成与否一律以状态接口为准，不信任报名响应。
 * <p>范围：TRANSFORMER（转化类）全部跳过（真实转化行为，模块无法代做，实证：真实访问页面
 * 35 秒以上仍未完成）；denghuoClickType（点击3个商品，需真点 3 个商品）留到 v2；
 * 其余 BROWSER 任务都试——设计列的 3 个逛一逛任务与 2026-11-30 新验证的
 * 逛一逛玩赚支付宝/逛一逛支付有礼抽黄金走同一流程，均由类型过滤自动覆盖。
 * <p>报名被拒（如 CAPTCHA_BLOCK 类风控码）→ UNABLE，当日停试（玩赚的教训）。
 */
public final class ChongYaTask {

    private static final String TAG = "ChongYaTask";

    /** TaskAttemptPolicy 定位键前缀，实际键为 {@code chongya::<taskId>} */
    private static final String CHONGYA_KEY_PREFIX = "chongya::";

    /** 本轮报名存下的 taskRecordId（探针查状态用；轮内 Map，每轮开始清空） */
    private static final Map<String, String> RECORD_IDS = new HashMap<>();
    /** 本轮会话（探针查状态用；每轮新建） */
    private static ChongYaHttp.Session currentSession;
    /** 本轮上次核对过的余额（完成时算增量；每轮开始取一次，取不到为 -1 则不计增量） */
    private static int lastBalance = -1;
    /** 本轮已完成任务数 / 到账充值金总数（轮次汇总通知用；每轮开始清零） */
    private static int roundCompleted = 0;
    private static int roundGained = 0;

    private ChongYaTask() {
    }

    /** 每轮一次（跟在签到后面）：拉列表 → 逐条 BROWSER 任务报名/等待/轮询/核对 */
    public static void doTasks(boolean force, boolean autoBlackList) {
        // 风控归属：本段子任务的模块记「冲鸭」（不是魔盒）；子任务名由 TaskAttemptPolicy 按标题登记
        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("冲鸭");
        try {
            ChongYaHttp.Session session = ChongYaHttp.newSession("魔盒🦆冲鸭任务");
            if (session == null) {
                // 登录会话没建起来是失败（签到那边一直这么记，任务这边以前静默返回）
                Log.reportTask("冲鸭任务列表", false);
                return;
            }
            currentSession = session;
            RECORD_IDS.clear();
            roundCompleted = 0;
            roundGained = 0;
            lastBalance = queryBalance(session);
            String listResp = ChongYaHttp.queryTaskList(session);
            if (listResp == null || listResp.isEmpty()) {
                Log.reportTask("冲鸭任务列表", false);
                return;
            }
            JSONObject jo = new JSONObject(listResp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.reportTask("冲鸭任务列表", false);
                return;
            }
            dumpTaskListSample(listResp);
            syncChongyaTaskListMap(listResp, autoBlackList);
            JSONArray tasks = jo.optJSONArray("data");
            if (tasks == null) {
                Log.reportTask("冲鸭任务列表", false);
                return;
            }
            int skippedTransformer = 0;
            int reported = 0;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskId = task.optString("taskId", "").trim();
                if (taskId.isEmpty()) {
                    continue;
                }
                reported++;
                String type = task.optString("taskType", "").trim();
                String title = task.optString("taskName", taskId);
                if ("TRANSFORMER".equals(type)) {
                    skippedTransformer++;
                    Log.reportTask(CHONGYA_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                    continue;
                }
                if (!"BROWSER".equals(type)) {
                    if (!Status.hasFlagToday("chongyaUnknownType::" + taskId)) {
                        Status.flagToday("chongyaUnknownType::" + taskId);
                        Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#未知任务类型[" + type + "]，跳过");
                    }
                    Log.reportTask(CHONGYA_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                    continue;
                }
                // v2：要点商品的任务（bizTaskType=denghuoClickType，需真点 3 个商品，不是纯停留）
                if ("denghuoClickType".equals(task.optString("bizTaskType", ""))) {
                    if (!Status.hasFlagToday("chongyaV2Deferred::" + taskId)) {
                        Status.flagToday("chongyaV2Deferred::" + taskId);
                        Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#需点3个商品，第二版再做");
                    }
                    Log.reportTask(CHONGYA_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                    continue;
                }
                if (isChongyaBlackListed(title)) {
                    // 黑名单只挡「做」不挡「领」（与 P2E/农场一致）；冲鸭完成即到账、无领奖接口，
                    // 故命中直接跳过
                    Log.reportTask(CHONGYA_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                    continue;
                }
                TaskAttemptPolicy.handle(CHONGYA_KEY_PREFIX + taskId, title,
                        null, () -> attemptTask(task), Log::magicBox,
                        TaskAttemptPolicy.site("ChongyaTaskList", "冲鸭任务",
                                type, null, ChongYaTask::probeChongyaTask));
            }
            if (reported == 0) {
                Log.reportTask("冲鸭任务（本轮列表为空）", Log.Bucket.SKIPPED);
            }
            if (skippedTransformer > 0 && !Status.hasFlagToday("chongyaSkipSummary")) {
                Status.flagToday("chongyaSkipSummary");
                Log.magicBox("魔盒🦆冲鸭任务🧾本日" + skippedTransformer + "个转化任务（下载/开卡/保险等）已跳过");
            }
            // 轮次汇总通知（XR 式事件粒度）：只发一条，且只有到账 > 0 才发；逐任务发会刷屏
            if (roundGained > 0) {
                Log.addReward("充值金", roundGained);
                NotificationUtil.notifyReward("本轮冲鸭任务完成" + roundCompleted + "个，获得" + roundGained + "充值金", "2021004113642010");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "doTasks err:", t);
            MagicBox.reportCatch("冲鸭任务", t);
        }
    }

    /**
     * 拼拒绝原因：gdbizweb 响应没有 resultCode 字段（只有 code/sub_code/sub_msg），
     * 旧代码读 resultCode 永远是空串，日志里的「报名被拒（）」一直是空括号。
     * sub_code/sub_msg 都缺时退到 msg。
     */
    private static String rejectReason(JSONObject jo) {
        if (jo == null) {
            return "";
        }
        String code = jo.optString("sub_code", "");
        String msg = jo.optString("sub_msg", "");
        String reason = code.isEmpty() ? msg : (msg.isEmpty() ? code : code + " " + msg);
        return reason.isEmpty() ? jo.optString("msg", "") : reason;
    }

    /**
     * 单个浏览任务的尝试（实验 A）：报名 → 按 taskBrowseTime 等待 → 轮询状态。
     * 报名/状态接口明确拒绝（success=false，如 CAPTCHA_BLOCK）→ UNABLE 当日停试；
     * 网络级失败 → RETRY（policy 当日最多再试 3 次）；轮询 60 秒仍未完成 → UNABLE，
     * 次日再试（「访问了也没完成」大概率不是临时故障，见设计 §3.4）。
     */
    private static TaskAttemptPolicy.Outcome attemptTask(JSONObject task) {
        String taskId = task.optString("taskId", "").trim();
        String title = task.optString("taskName", taskId);
        try {
            ChongYaHttp.Session session = currentSession;
            if (session == null) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            // 风控归属：当前步骤是「报名」
            io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("报名");
            String upResp = ChongYaHttp.signup(session, task);
            if (upResp == null || upResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject upJo = new JSONObject(upResp);
            if (!MessageUtil.checkSuccess(TAG, upJo)) {
                Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#报名被拒（" + rejectReason(upJo) + "），今日跳过");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            JSONObject upData = upJo.optJSONObject("data");
            String recordId = upData == null ? "" : upData.optString("taskRecordId", "").trim();
            if (recordId.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            RECORD_IDS.put(taskId, recordId);
            Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#已报名");
            // 实验 A：只等待，不打开目标页（开页逻辑见 openTargetPage，v1 不调用）
            int waitSeconds = waitSecondsOf(task);
            TimeUtil.sleep((waitSeconds + 1) * 1000L);
            boolean sawSignedUp = false;
            // 风控归属：进入「查询状态」轮询
            io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("查询状态");
            for (int round = 0; round < 6; round++) {
                JSONObject stJo;
                try {
                    stJo = ChongYaHttp.status(session, taskId, recordId);
                }
                catch (Throwable t) {
                    // 传输级失败：继续轮询，耗尽再判 RETRY
                    Log.err(TAG, "attemptTask status err:", t);
                    if (round < 5) {
                        TimeUtil.sleep(10_000L);
                    }
                    continue;
                }
                if (stJo == null || !MessageUtil.checkSuccess(TAG, stJo)) {
                    Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#状态查询被拒（"
                            + rejectReason(stJo) + "），今日跳过");
                    return TaskAttemptPolicy.Outcome.UNABLE;
                }
                JSONObject data = stJo.optJSONObject("data");
                JSONObject vo = data == null ? null : data.optJSONObject("taskStatusVO");
                if (vo != null && vo.optInt("status", -1) == 2 && vo.optInt("sendStatus", -1) == 3) {
                    // 风控归属：状态已完成，当前步骤是「查余额」（核对到账）
                    io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("查余额");
                    int gained = checkBalanceGain(session);
                    roundCompleted++;
                    if (gained > 0) {
                        roundGained += gained;
                        Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#已完成，获得[" + gained + "充值金]");
                    }
                    else {
                        Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#已完成");
                    }
                    return TaskAttemptPolicy.Outcome.DONE;
                }
                if (vo != null && ("SIGNUP_COMPLETE".equals(vo.optString("campaignTaskStatus", ""))
                        || vo.optInt("status", -1) == 0)) {
                    sawSignedUp = true;
                }
                if (round < 5) {
                    TimeUtil.sleep(10_000L);
                }
            }
            if (!sawSignedUp) {
                // 6 次轮询都没读到明确状态（响应形态变了或持续传输失败）：不判做不了，留给下一轮
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            Log.magicBox("魔盒🦆冲鸭任务[" + title + "]#已报名未完成，次日再试");
            return TaskAttemptPolicy.Outcome.UNABLE;
        }
        catch (Throwable t) {
            Log.err(TAG, "attemptTask err:", t);
            return TaskAttemptPolicy.Outcome.RETRY;
        }
    }

    /**
     * 状态探针（供 TaskAttemptPolicy 复核）：status=2 且 sendStatus=3 → FINISHED；
     * campaignTaskStatus=SIGNUP_COMPLETE → TODO；其余（拉取失败、形态不明）→ UNKNOWN，不误判。
     * 任务从列表消失不作主判据（状态接口本身在完成后仍返回 2/3，见设计 §1.3）。
     */
    private static TaskAttemptPolicy.ProbeResult probeChongyaTask(String key) {
        String taskId = key.startsWith(CHONGYA_KEY_PREFIX) ? key.substring(CHONGYA_KEY_PREFIX.length()) : key;
        try {
            ChongYaHttp.Session session = currentSession;
            String recordId = RECORD_IDS.get(taskId);
            if (session == null || recordId == null || recordId.isEmpty()) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject stJo = ChongYaHttp.status(session, taskId, recordId);
            if (stJo == null || !MessageUtil.checkSuccess(TAG, stJo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject data = stJo.optJSONObject("data");
            JSONObject vo = data == null ? null : data.optJSONObject("taskStatusVO");
            if (vo == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            if (vo.optInt("status", -1) == 2 && vo.optInt("sendStatus", -1) == 3) {
                return TaskAttemptPolicy.ProbeResult.FINISHED;
            }
            if ("SIGNUP_COMPLETE".equals(vo.optString("campaignTaskStatus", ""))) {
                return TaskAttemptPolicy.ProbeResult.TODO;
            }
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
        catch (Throwable t) {
            Log.err(TAG, "probeChongyaTask err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /**
     * 实验 B 扩展点（v1 不调用）：报名后打开目标页再等待。
     * <p>接线方式与 {@code ApplicationHook.resolveJumpLink} 同款——宿主 Context 上
     * {@code startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link))
     * .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)}；宿主 Context 在 ApplicationHook 内，
     * 模块侧无公开取法，故实验 B 落地时需在 ApplicationHook 侧加一个公开跳转入口
     * （或把开页动作放到宿主侧），再把调用点加到 attemptTask 报名成功后、等待之前。
     * 只开站内目标（ALIPAY_OPERATION / ALIPAY_APPLET）；tbopen:// 外跳与
     * denghuoClickType 不进 B（见设计 §3.3，含前台顶掉用户界面的代价说明）。
     */
    @SuppressWarnings("unused")
    private static void openTargetPage(String link) {
        // v1 不实现：实验 A 先验证只报名能不能完成。
    }

    /** 停留秒数：服务端下发的 taskBrowseTime，无/非法则 25 秒经验值（芝麻粒样本约 25 秒完成） */
    private static int waitSecondsOf(JSONObject task) {
        int s = task.optInt("taskBrowseTime", 0);
        if (s <= 0) {
            return 25;
        }
        return Math.min(s, 300);
    }

    /** 本轮开始时取一次余额；取不到返回 -1（不计增量） */
    private static int queryBalance(ChongYaHttp.Session session) {
        try {
            JSONObject balJo = ChongYaHttp.balance(session);
            if (balJo == null || !MessageUtil.checkSuccess(TAG, balJo)) {
                return -1;
            }
            return parseBalance(balJo.optJSONObject("data"));
        }
        catch (Throwable t) {
            Log.err(TAG, "queryBalance err:", t);
            return -1;
        }
    }

    /** 完成时再查一次余额，与上次核对值比增量（多任务同轮时累计不重复算）；查不到返回 0 */
    private static int checkBalanceGain(ChongYaHttp.Session session) {
        try {
            JSONObject balJo = ChongYaHttp.balance(session);
            if (balJo == null || !MessageUtil.checkSuccess(TAG, balJo)) {
                return 0;
            }
            int now = parseBalance(balJo.optJSONObject("data"));
            if (now < 0 || lastBalance < 0) {
                if (now >= 0) {
                    lastBalance = now;
                }
                return 0;
            }
            int gained = now - lastBalance;
            lastBalance = now;
            return Math.max(gained, 0);
        }
        catch (Throwable t) {
            Log.err(TAG, "checkBalanceGain err:", t);
            return 0;
        }
    }

    /** 余额字段：服务端下发的是字符串（"balance":"117"），数字与字符串两种形态都认 */
    private static int parseBalance(JSONObject data) {
        if (data == null) {
            return -1;
        }
        Object v = data.opt("balance");
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            }
            catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    /**
     * 任务列表原始响应每日存档一份到日志目录（chongya_tasklist_sample.json），
     * 供确认任务对象字段（taskType / bizTaskType / taskBrowseTime / 跳转参数）以定后续实现；拉日志时一并取回。
     */
    private static void dumpTaskListSample(String resp) {
        if (resp == null || resp.isEmpty() || Status.hasFlagToday("chongyaTaskListSample")) {
            return;
        }
        try {
            File file = new File(FileUtil.LOG_DIRECTORY_FILE, "chongya_tasklist_sample.json");
            if (FileUtil.write2File(resp, file)) {
                Status.flagToday("chongyaTaskListSample");
                Log.magicBox("魔盒🦆冲鸭任务列表样本已存档#[" + resp.length() + "字节]");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "dumpTaskListSample err:", t);
        }
    }

    /** 每日一次把当日任务标题同步进 ChongyaTaskListMap，供黑名单列表的选项来源（与玩赚同构） */
    private static void syncChongyaTaskListMap(String listResp, boolean autoBlackList) {
        if (Status.hasFlagToday("chongyaTaskListMapSynced")) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(listResp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            JSONArray tasks = jo.optJSONArray("data");
            if (tasks == null) {
                return;
            }
            ChongyaTaskListMap.load();
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String title = task.optString("taskName", "").trim();
                if (!title.isEmpty()) {
                    ChongyaTaskListMap.add(title, title);
                }
            }
            ChongyaTaskListMap.save();
            Status.flagToday("chongyaTaskListMapSynced");
            if (autoBlackList) {
                MessageUtil.syncTaskBlackList("魔盒冲鸭任务", "ChongyaTaskList",
                        MessageUtil.presetBlackList("MagicBox", "ChongyaTaskList"),
                        new HashSet<>(), chongyaBlackListField());
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "syncChongyaTaskListMap err:", t);
        }
    }

    /** 从 ConfigV2 取本模块的冲鸭黑名单列表字段（与玩赚同取法） */
    private static SelectModelField chongyaBlackListField() {
        try {
            ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get("MagicBox");
            if (fields == null) {
                return null;
            }
            Object field = fields.get("ChongyaTaskList");
            return field instanceof SelectModelField ? (SelectModelField) field : null;
        }
        catch (Throwable t) {
            Log.err(TAG, "chongyaBlackListField err:", t);
            return null;
        }
    }

    /** 标题是否在用户/自动黑名单里（与玩赚同判定） */
    private static boolean isChongyaBlackListed(String title) {
        SelectModelField field = chongyaBlackListField();
        if (field == null) {
            return false;
        }
        Set<String> values = field.getValue();
        return values != null && values.contains(title);
    }
}
