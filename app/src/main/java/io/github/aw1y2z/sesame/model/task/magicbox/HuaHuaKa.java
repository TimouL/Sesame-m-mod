package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 花花卡（魔盒 → 花花卡）：做任务得翻卡次数、翻卡集碎片、合卡领奖。
 * <p>
 * 2026-12-11 原样移植自 XR HuaHuaKa.js（3 函数全量读透）：
 * 任务段：queryV2 拉任务，SCENE_TASK 里只做 look 任务、其余跳过（旧注释把 look
 * 写反了，代码一直是这个方向），非 SIGNUP_COMPLETE 先 signup 再 send，批量 award
 * 领奖；certId 从首个任务 prizeInfos[0].extInfo.CERT_TEMPLATE_ID 取。
 * 翻卡段（XR HB+2 开关）：index 查剩余次数与碎片，先合卡检查（任一碎片 number==0
 * 则合卡领奖，number&gt;1 则不合），逐张翻未开的卡，每翻一张 refreshFragments 再合卡检查，
 * 合卡失败停翻卡，失败重试上限 3。请求参数一律照 XR 原样，本批没动。
 * <p>
 * 日志（2026-12-18）：XR 本来就不记跳过，mod 每轮逐条记 14 条跳过加列表加还可翻，
 * 12-17 一天 576 行。现在按排序指纹汇总——服务端每轮把任务顺序打乱（105 轮
 * 105 种顺序、集合只有 1 种），指纹不先排序一轮都命中不了。没变一行不记，
 * 变了记一行汇总、明细进运行日志。不冷却：每轮两个只读查询、正常一秒内回来，
 * 降频只会晚发现新任务。开始/结束由框架的配置项行管，模块不再自己记一对。
 * 可做任务和奖品不进指纹静默：真动手了每轮都记，但「完成」只认奖品确认，
 * trigger 丢响应无条件记完成的老写法是假完成来源。
 * <p>
 * 日志合规（2026-12-22）：专项只留带面包屑的一行最终结果（{@link MagicBoxLog}），
 * 过程明细只进运行且不带 taskCenId/certId 等不透明标识，原始返回只进诊断/样本，
 * 失败出专项最终行并带诊断字段；奖品名经服务端确认才按 1 件计收益，
 * 未确认只记待处理。关着的段不进汇总行。转化类跳过沿用指纹汇总防刷屏：
 * 每轮只计数，指纹变化时运行日志出明细（不带标识）。
 */
public class HuaHuaKa {

    /** 最近一次合卡没成的原因，收尾行直接带上，不指路去别的日志 */
    private String mergeFailReason = "";
    /** 最近一次取 certId 没成的原因，翻卡段失败行直接带上 */
    private String certIdFailReason = "";
    private final boolean doTasks;
    private final boolean doFlop;

    /** 指纹按账号（Status 文件）+ 日期（值里带）存字符串原样，哈希撞了会吞变化。 */
    private static final String FLAG_FINGERPRINT = "magicbox::huaHuaKaFingerprint";

    public HuaHuaKa(boolean doTasks, boolean doFlop) {
        this.doTasks = doTasks;
        this.doFlop = doFlop;
    }

    /** 一段的指纹片段 + 给人看的汇总；detail 只在指纹变了时进运行日志。 */
    private static final class SectionState {
        String fingerprint;
        String summary;
        String detail = "";
        String certId;

        SectionState(String fingerprint, String summary) {
            this.fingerprint = fingerprint;
            this.summary = summary;
        }
    }

    /**
     * 异常的人话说明，直接写进汇总行。原来汇总只写「任务段异常（见异常日志）」，
     * 可异常日志开关关着时那儿什么都没有，运行日志里也只剩一行被截断的摘要——
     * 指了个不存在的地方。完整堆栈照旧走 Log.err，这行自己就得说清出了什么事。
     */
    private static String describe(Throwable t) {
        String msg = t.getMessage();
        String text = t.getClass().getSimpleName()
                + (msg == null || msg.trim().isEmpty() ? "" : "：" + msg.trim());
        return text.length() > 140 ? text.substring(0, 140) + "…" : text;
    }

    /** XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发；mod 不包，这里补上。 */
    private String requestString(String api, String bodyFragment) {
        return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
    }

    public void run() {
        if (!doTasks && !doFlop) {
            // 两个内开关都关：整段不记（调度层已拦，这里兜底不记汇总行）
            return;
        }
        // 两段各是一个配置项；指纹汇总仍在入口层出（它管的是「状态变没变」，
        // 跟本轮计数是两回事）。关着的段不登记配置项、不进汇总行，
        // 指纹里照旧留 OFF，开关变化时汇总会再出一行
        SectionState[] sections = new SectionState[2];
        if (doTasks) {
            Log.configItem("做任务", "huaHuaKaTask", () -> sections[0] = doTaskSection());
        } else {
            sections[0] = new SectionState("tasks=OFF", "");
        }
        SectionState tasks = sections[0];
        if (!doFlop) {
            // 没查和真 0 分清：翻卡段没开时剩余次数是「没查」，打开后查到 0 要记一行
            sections[1] = new SectionState("remaining=OFF", "");
        } else {
            Log.configItem("翻卡合卡", "huaHuaKaFlop", () -> {
                String certId = tasks.certId;
                if (certId == null || certId.isEmpty()) {
                    certId = queryCertId();
                }
                if (certId != null && !certId.isEmpty()) {
                    sections[1] = doFlopSection(certId);
                } else {
                    MagicBoxLog.task("翻卡", Log.Bucket.FAILED,
                            certIdFailReason.isEmpty() ? "未取到 certId，没翻卡" : certIdFailReason);
                    sections[1] = new SectionState("remaining=FAIL:certId", "未取到 certId，没翻卡");
                }
            });
        }
        SectionState flop = sections[1];
        // 失败态覆盖成功指纹：恢复那轮会再记一行汇总，恢复看得见；
        // 连续失败指纹相同，只记第一行
        String fingerprint = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date())
                + "|" + tasks.fingerprint + "|" + flop.fingerprint;
        if (!fingerprint.equals(Status.getStringFlagToday(FLAG_FINGERPRINT))) {
            Status.setStringFlagToday(FLAG_FINGERPRINT, fingerprint);
            String summary = tasks.summary.isEmpty() ? flop.summary
                    : flop.summary.isEmpty() ? tasks.summary
                    : tasks.summary + " · " + flop.summary;
            MagicBoxLog.result(summary);
            if (!tasks.detail.isEmpty()) {
                MagicBoxLog.runtime(tasks.detail);
            }
        }
    }

    /**
     * XR k()：任务触发，outBizNo = appletId + 分钟取整时间戳。
     * XR 把响应丢掉、流程照走，这里也照走；但返回「有没有拿到响应」，
     * 不然触发全抛异常或全无响应时，日志还写着「已触发可做任务」。
     * 有响应也不等于任务做成了——完成只认 award 回来的奖品。
     */
    private boolean triggerTask(String taskCenId, String appletId, String stageCode) {
        try {
            long minuteTs = System.currentTimeMillis() / 60000 * 60000;
            String body = "\"appletId\": \"" + appletId + "\",\"outBizNo\": \"" + appletId + minuteTs
                    + "\",\n            \"taskCenId\": \"" + taskCenId
                    + "\",\"retryFlag\": true,\"stageCode\":\"" + stageCode + "\"";
            String resp = requestString("com.alipay.pcreditbfweb.sdk.task.trigger", body);
            return resp != null && !resp.isEmpty();
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "triggerTask err:", t);
            return false;
        }
    }

    /** XR 任务段；可做任务当场做、奖品当场记，指纹只管跳过集合那类静止状态。 */
    private SectionState doTaskSection() {
        String certId = null;
        try {
            String resp = requestString(
                    "com.alipay.pcreditbfweb.sdk.task.queryV2",
                    "\"requestFrom\": \"pccp\",\"scene\":\"HUA_HUA_CARD\"");
            JSONObject jo = resp == null || resp.isEmpty() ? null : new JSONObject(resp);
            JSONArray tasks = jo == null ? null : jo.optJSONArray("data");
            if (tasks == null) {
                String code = jo == null ? "" : firstNonEmpty(jo.optString("code", ""),
                        jo.optString("error", ""), jo.optString("resultCode", ""));
                SectionState fail = new SectionState("tasks=FAIL:" + code,
                        "任务查询失败" + (resp == null || resp.isEmpty() ? "（无响应）"
                                : code.isEmpty() ? "（响应里没有任务列表）" : "（错误码 " + code + "）"));
                MagicBoxLog.fail("任务查询", "任务查询", "做任务 · 查任务列表",
                        "com.alipay.pcreditbfweb.sdk.task.queryV2", jo,
                        "本轮不做任务，下轮再查", false,
                        "requestFrom=pccp；scene=HUA_HUA_CARD");
                return fail;
            }
            List<String> taskCenIds = new ArrayList<>();
            List<String> taskIds = new ArrayList<>();
            List<String> actionableTitles = new ArrayList<>();
            List<String> identities = new ArrayList<>();
            List<String> detailRows = new ArrayList<>();
            int skipped = 0;
            int triggersSent = 0;
            int triggersAnswered = 0;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                if (certId == null) {
                    JSONObject base = task.optJSONObject("taskBaseInfo");
                    JSONArray prizeInfos = base == null ? null : base.optJSONArray("prizeInfos");
                    JSONObject first = prizeInfos == null || prizeInfos.length() == 0
                            ? null : prizeInfos.optJSONObject(0);
                    JSONObject ext = first == null ? null : first.optJSONObject("extInfo");
                    if (ext != null) {
                        certId = ext.optString("CERT_TEMPLATE_ID", null);
                    }
                }
                String taskId = task.optString("taskId", "");
                String taskCenId = task.optString("taskCenId", "");
                String status = task.optString("taskStatus", "");
                String type = task.optString("taskType", "");
                String source = task.optString("taskSource", "");
                JSONObject show = task.optJSONObject("taskShowInfo");
                String title = show == null ? "" : show.optString("title", "");
                // 身份用 taskCenId 打头：taskId 当 appletId 用，同一小程序挂两条
                // 任务时可能重复，只用它会把两条并成一条
                identities.add(taskCenId + "+" + taskId + "+" + status + "+" + type + "+" + source);
                detailRows.add((title.isEmpty() ? "未命名任务" : title)
                        + "（" + status + "/" + type + "/" + source + "）");
                if ("SCENE_TASK".equals(source) && !"look".equals(type)) {
                    skipped++;
                    // 转化类跳过沿用指纹汇总防刷屏：只计数，明细指纹变化时进运行
                    Log.reportTask("转化任务::" + i, Log.Bucket.SKIPPED);
                    continue;
                }
                if (!"SIGNUP_COMPLETE".equals(status)) {
                    triggersSent++;
                    if (triggerTask(taskCenId, taskId, "signup")) triggersAnswered++;
                }
                triggersSent++;
                if (triggerTask(taskCenId, taskId, "send")) triggersAnswered++;
                actionableTitles.add(title.isEmpty() ? "未命名任务" : title);
                taskCenIds.add(taskCenId);
                taskIds.add(taskId);
            }
            if (!taskCenIds.isEmpty()) {
                // 可做任务不静默，但完成只认 award 回来的奖品：trigger 的响应
                // XR 本来就丢，拿它记「完成任务」是假完成
                List<String> prizes = new ArrayList<>();
                String awardBody = "\"taskCenIds\":" + new JSONArray(taskCenIds)
                        + ",\"taskIds\":" + new JSONArray(taskIds);
                String awardResp = requestString(
                        "com.alipay.pcreditbfweb.sdk.task.award", awardBody);
                JSONObject awardJo = awardResp == null || awardResp.isEmpty()
                        ? null : new JSONObject(awardResp);
                JSONObject data = awardJo == null ? null : awardJo.optJSONObject("data");
                JSONArray resultData = data == null ? null : data.optJSONArray("resultData");
                if (resultData != null) {
                    for (int i = 0; i < resultData.length(); i++) {
                        JSONObject item = resultData.optJSONObject(i);
                        JSONArray orders = item == null ? null : item.optJSONArray("prizeSendOrderList");
                        JSONObject first = orders == null || orders.length() == 0
                                ? null : orders.optJSONObject(0);
                        String prizeName = first == null ? "" : first.optString("prizeName", "");
                        if (!prizeName.isEmpty()) {
                            prizes.add(prizeName);
                        }
                    }
                }
                String triggerText = "触发请求发了 " + triggersSent + " 条、"
                        + triggersAnswered + " 条有响应";
                MagicBoxLog.runtime("可做任务[" + String.join("、", actionableTitles)
                        + "]，" + triggerText);
                if (prizes.isEmpty()) {
                    // 照实说发了几条、几条有响应：触发全失败时原来也写「已触发可做任务」。
                    // 奖品未确认逐条记待处理，award 原始返回只留样本
                    String awardReason = awardResp == null || awardResp.isEmpty()
                            ? "领奖无响应" : "领奖没回奖品（" + MagicBoxLog.messageOf(awardJo) + "）";
                    if (awardResp != null && !awardResp.isEmpty()) {
                        MagicBoxLog.sample("花花卡领奖未回奖品", awardResp);
                    }
                    for (int i = 0; i < actionableTitles.size(); i++) {
                        MagicBoxLog.task("可做任务::" + i, actionableTitles.get(i),
                                Log.Bucket.PENDING, awardReason + "，奖品未确认，不算完成");
                    }
                } else {
                    // award 批量回奖品、对不回具体哪条任务：奖品逐件记成功，
                    // 不把没对上的任务硬标完成；奖品名经服务端确认，按 1 件计收益
                    for (int i = 0; i < prizes.size(); i++) {
                        MagicBoxLog.task("领奖" + (i + 1) + "::" + prizes.get(i),
                                "领奖", Log.Bucket.SUCCESS, "获得[" + prizes.get(i) + "]");
                        Log.addReward(prizes.get(i), 1);
                    }
                    if (prizes.size() < taskCenIds.size()) {
                        // 奖品比可做任务少：差的那几条没确认。原来它们直接消失，
                        // 汇总看着像这一轮全做成了。对不回具体哪条，就按差额报待处理
                        int unconfirmed = taskCenIds.size() - prizes.size();
                        MagicBoxLog.runtime("可做任务 " + taskCenIds.size() + " 个，领奖只回了 "
                                + prizes.size() + " 件奖品，" + unconfirmed + " 个任务未确认");
                        MagicBoxLog.sample("花花卡领奖奖品不足", awardResp);
                        for (int i = 0; i < unconfirmed; i++) {
                            MagicBoxLog.task("奖品未确认::" + (i + 1), "奖品未确认",
                                    Log.Bucket.PENDING, "领奖奖品少于可做任务，未确认，不算完成");
                        }
                    }
                }
            }
            if (tasks.length() == 0) {
                // 查询成功但列表是空的：原来一条不报，做任务配置项是空壳
                MagicBoxLog.task("花花卡任务", Log.Bucket.SKIPPED, "本轮任务列表为空");
            }
            Collections.sort(identities);
            Collections.sort(detailRows);
            SectionState state = new SectionState(
                    "tasks=" + String.join(";", identities),
                    "任务 " + tasks.length() + " 个（转化类跳过 " + skipped
                            + "，可做 " + actionableTitles.size() + "）");
            state.detail = "任务明细：" + String.join("；", detailRows);
            state.certId = certId;
            return state;
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "doTaskSection err:", t);
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("做任务", Log.Bucket.FAILED,
                        "任务段中途异常停下（" + describe(t) + "），本轮任务结果未确认");
            }
            // 异常可能出在触发之后（award 解析之类），所以说「中途停下」，
            // 不说「任务没做」；异常本身写进汇总，指纹带异常类型，
            // 换了个异常会再记一行，不会被同一指纹吞掉
            SectionState fail = new SectionState(
                    "tasks=FAIL:exception:" + t.getClass().getSimpleName(),
                    "任务段中途异常停下（" + describe(t) + "），本轮任务结果未确认");
            fail.certId = certId;
            return fail;
        }
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }

    private String queryCertId() {
        certIdFailReason = "";
        try {
            String resp = requestString(
                    "com.alipay.pcreditbfweb.sdk.task.queryV2",
                    "\"requestFrom\": \"pccp\",\"scene\":\"HUA_HUA_CARD\"");
            JSONObject jo = resp == null || resp.isEmpty() ? null : new JSONObject(resp);
            JSONArray tasks = jo == null ? null : jo.optJSONArray("data");
            if (tasks != null) {
                for (int i = 0; i < tasks.length(); i++) {
                    JSONObject task = tasks.optJSONObject(i);
                    JSONObject base = task == null ? null : task.optJSONObject("taskBaseInfo");
                    JSONArray prizeInfos = base == null ? null : base.optJSONArray("prizeInfos");
                    JSONObject first = prizeInfos == null || prizeInfos.length() == 0
                            ? null : prizeInfos.optJSONObject(0);
                    JSONObject ext = first == null ? null : first.optJSONObject("extInfo");
                    if (ext != null && !ext.optString("CERT_TEMPLATE_ID", "").isEmpty()) {
                        return ext.optString("CERT_TEMPLATE_ID", "");
                    }
                }
            }
            // 没取到 certId：诊断带原始返回，失败行由调用方出（不在这里双行）
            certIdFailReason = resp == null || resp.isEmpty()
                    ? "查 certId 无响应，没翻卡"
                    : tasks == null ? "查 certId 响应里没有任务列表，没翻卡"
                    : "任务列表里没有 certId，没翻卡";
            MagicBoxLog.diagnose("翻卡合卡 · 取 certId",
                    "com.alipay.pcreditbfweb.sdk.task.queryV2", jo,
                    "本轮不翻卡，下轮再查", false,
                    "requestFrom=pccp；scene=HUA_HUA_CARD（certId 不记录）");
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "queryCertId err:", t);
            certIdFailReason = "查 certId 异常（" + describe(t) + "），没翻卡";
        }
        return null;
    }

    /**
     * 合卡检查的三种结果。原来用 boolean：碎片有重复（压根没发合卡请求）、
     * 合卡请求无响应、合卡抛异常，全挤在 false 里，调用方一律记「合卡失败，
     * 停止翻卡」——第一种根本没合过卡，说失败是假的，排查时还会往接口上想。
     */
    private enum MergeOutcome {
        /** 合成了，或无需合卡：可以继续翻 */
        OK,
        /** 碎片有重复（某张多于 1），按 XR 规则不合卡，本轮停翻 */
        DUPLICATE_FRAGMENTS,
        /** 真发了合卡但没成（无响应/发奖记录查不到/异常） */
        FAILED
    }

    /**
     * XR l() 合卡检查：碎片任一 number&gt;1 不合（{@link MergeOutcome#DUPLICATE_FRAGMENTS}）；
     * 任一 number==0 则走 merge 合卡并查发奖记录，成功记「合卡获得」；
     * 无碎片或全为 1 无需合卡。停不停翻的判断跟 XR 一样，只是说法分开了。
     */
    private MergeOutcome tryMergeCards(JSONArray fragments) {
        try {
            if (fragments == null || fragments.length() == 0) {
                return MergeOutcome.OK;
            }
            boolean hasZero = false;
            for (int i = 0; i < fragments.length(); i++) {
                JSONObject fragment = fragments.optJSONObject(i);
                int number = fragment == null ? 0 : fragment.optInt("number", 0);
                if (number == 0) {
                    hasZero = true;
                    break;
                }
                if (number > 1) {
                    return MergeOutcome.DUPLICATE_FRAGMENTS;
                }
            }
            if (!hasZero) {
                return MergeOutcome.OK;
            }
            String mergeResp = requestString(
                    "com.alipay.pcreditbfweb.promo.hhk.index.merge",
                    "\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"sceneCode\":\"HUA_HUA_CARD\"");
            if (mergeResp == null || mergeResp.isEmpty()) {
                mergeFailReason = "合卡请求无响应";
                MagicBoxLog.diagnose("翻卡合卡 · 合卡",
                        "com.alipay.pcreditbfweb.promo.hhk.index.merge",
                        "EMPTY_RESPONSE", "合卡请求无响应（网络或服务端未返回）", "",
                        "本轮停翻，下轮再试", false,
                        "productCode=HUA_HUA_CARD_NORMAL_23Y06；sceneCode=HUA_HUA_CARD",
                        "合卡成功并回 campId/bizNo", "无响应");
                return MergeOutcome.FAILED;
            }
            JSONObject mergeJo = new JSONObject(mergeResp);
            JSONObject data = mergeJo.optJSONObject("data");
            String campId = data == null ? "" : data.optString("campId", "");
            String bizNo = data == null ? "" : data.optString("bizNo", "");
            String queryBody = "\"args\":{\"campIds\":[\"" + campId + "\"],\"outBizNo\":\"" + bizNo
                    + "\",\"pageNum\":1,\"perPageSize\":10}";
            String queryResp = requestString(
                    "com.alipay.pcreditbfweb.drpc.pageQueryPrizeSendOrderLite", queryBody);
            if (queryResp == null || queryResp.isEmpty()) {
                mergeFailReason = "合卡后查发奖记录无响应，合没合成未确认";
                MagicBoxLog.diagnose("翻卡合卡 · 查发奖记录",
                        "com.alipay.pcreditbfweb.drpc.pageQueryPrizeSendOrderLite",
                        "EMPTY_RESPONSE", "查发奖记录无响应（网络或服务端未返回）", "",
                        "本轮停翻，下轮再试", false,
                        "pageNum=1；perPageSize=10（campId/outBizNo 不记录）",
                        "发奖记录回奖品名确认合卡", "无响应");
                return MergeOutcome.FAILED;
            }
            JSONObject queryJo = new JSONObject(queryResp);
            JSONObject qData = queryJo.optJSONObject("data");
            JSONObject result = qData == null ? null : qData.optJSONObject("result");
            JSONObject resultData = result == null ? null : result.optJSONObject("resultData");
            JSONArray dataList = resultData == null ? null : resultData.optJSONArray("dataList");
            JSONObject first = dataList == null || dataList.length() == 0
                    ? null : dataList.optJSONObject(0);
            String prizeName = first == null ? "" : first.optString("prizeName", "");
            if (prizeName.isEmpty()) {
                // merge 有响应不等于合成：campId/bizNo 都可能是空的（错误响应也是 JSON）。
                // 照实说没确认，不写「合卡已发」；原始返回只留样本
                MagicBoxLog.task("合卡", Log.Bucket.PENDING,
                        "合卡请求有响应"
                                + (campId.isEmpty() || bizNo.isEmpty()
                                ? "，但没回 campId/bizNo" : "")
                                + "，发奖记录里也没有奖品名，合没合成未确认，不算获得");
                MagicBoxLog.sample("花花卡合卡未确认", mergeResp);
                MagicBoxLog.sample("花花卡发奖记录未确认", queryResp);
            } else {
                MagicBoxLog.task("合卡", Log.Bucket.SUCCESS, "获得[" + prizeName + "]");
                Log.addReward(prizeName, 1);
            }
            return MergeOutcome.OK;
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "tryMergeCards err:", t);
            mergeFailReason = "合卡异常（" + describe(t) + "）";
            return MergeOutcome.FAILED;
        }
    }

    /** 合卡没过时的收尾：两种情况说法不同，计数也不同（跳过 vs 失败），停翻的行为一样。 */
    private void reportMergeStop(MergeOutcome outcome) {
        if (outcome == MergeOutcome.DUPLICATE_FRAGMENTS) {
            MagicBoxLog.task("合卡", Log.Bucket.SKIPPED,
                    "碎片有重复（某张多于 1），按原规则不合卡，本轮停翻");
        } else {
            // 诊断材料已在 tryMergeCards 失败点交出（异常走 Log.err），这里只出最终行
            MagicBoxLog.task("合卡", Log.Bucket.FAILED,
                    "合卡没成（" + mergeFailReason + "），本轮停翻");
        }
    }

    /** 待重试位置收尾：逐个出待处理最终行（同键覆盖计数，不双计），出完清空。 */
    private void flushRetryPending(Map<String, String> retryPending, String detail) {
        for (Map.Entry<String, String> e : retryPending.entrySet()) {
            MagicBoxLog.task(e.getKey(), e.getValue(), Log.Bucket.PENDING, detail);
        }
        retryPending.clear();
    }

    /**
     * XR 翻卡段：失败重试上限 3，每轮查剩余次数、合卡检查、逐张翻卡。
     * 指纹记本轮第一次查到的剩余次数；查询失败、没查到次数、真 0 是三种状态，
     * 原先 optInt 缺省 0 把前两种也记成「还可翻[0]次」。
     */
    private SectionState doFlopSection(String certId) {
        SectionState state = null;
        // 无响应待重试的翻卡位置（键→展示名）：重试过程只进运行，
        // 重试用尽时才逐个出待处理最终行；同位置后来翻成会覆盖计数并移出
        Map<String, String> retryPending = new LinkedHashMap<>();
        String lastRetryStage = "";
        String lastRetryApi = "";
        String lastRetryParams = "";
        boolean retriesExhausted = false;
        try {
            int retries = 3;
            while (retries > 0) {
                String indexBody = "\"certId\":\"" + certId
                        + "\",\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"productCodeFlop\":\"CARD_HUA_HUA_CARD_23Y06\",\n"
                        + "                \"sceneCode\":\"HUA_HUA_CARD\",\"sceneCodeFlop\":\"CARD_HUA_HUA_CARD\"";
                String indexResp = requestString(
                        "com.alipay.pcreditbfweb.promo.hhk.index", indexBody);
                if (indexResp == null || indexResp.isEmpty()) {
                    MagicBoxLog.failRaw("翻卡查询", "翻卡查询", "翻卡合卡 · 查剩余次数",
                            "com.alipay.pcreditbfweb.promo.hhk.index",
                            "EMPTY_RESPONSE", "翻卡查询无响应（网络或服务端未返回）", "",
                            "本轮停翻，下轮再查", false,
                            "productCode=HUA_HUA_CARD_NORMAL_23Y06；sceneCode=HUA_HUA_CARD"
                                    + "（certId 不记录）");
                    flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                    return state != null ? state
                            : new SectionState("remaining=FAIL:no-response", "翻卡查询无响应");
                }
                JSONObject indexJo = new JSONObject(indexResp);
                JSONObject data = indexJo.optJSONObject("data");
                if (data == null || !data.has("remainingTimes") || data.isNull("remainingTimes")) {
                    String code = firstNonEmpty(indexJo.optString("code", ""),
                            indexJo.optString("error", ""), indexJo.optString("resultCode", ""));
                    MagicBoxLog.fail("翻卡查询", "翻卡查询", "翻卡合卡 · 查剩余次数",
                            "com.alipay.pcreditbfweb.promo.hhk.index", indexJo,
                            "本轮停翻，下轮再查", false,
                            "productCode=HUA_HUA_CARD_NORMAL_23Y06；sceneCode=HUA_HUA_CARD"
                                    + "（certId 不记录）");
                    flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                    return state != null ? state
                            : new SectionState("remaining=FAIL:" + code,
                            "翻卡次数没查到" + (code.isEmpty() ? "（响应里没有 remainingTimes）"
                                    : "（错误码 " + code + "）"));
                }
                int remaining = data.optInt("remainingTimes", 0);
                if (state == null) {
                    state = new SectionState("remaining=" + remaining, "还可翻 " + remaining + " 次");
                }
                if (remaining == 0) {
                    flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                    MagicBoxLog.task("翻卡", Log.Bucket.SKIPPED, "还可翻 0 次");
                    return state;
                }
                JSONArray fragments = data.optJSONArray("fragments");
                MergeOutcome firstMerge = tryMergeCards(fragments == null ? new JSONArray() : fragments);
                if (firstMerge != MergeOutcome.OK) {
                    reportMergeStop(firstMerge);
                    flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                    return state;
                }
                JSONArray cardPrizes = data.optJSONArray("cardPrizes");
                if (cardPrizes == null) {
                    cardPrizes = new JSONArray();
                }
                boolean flippedAny = false;
                for (int i = 0; i < cardPrizes.length() && retries > 0; i++) {
                    JSONObject card = cardPrizes.optJSONObject(i);
                    if (card == null || card.optBoolean("isOpen", false)) {
                        continue;
                    }
                    flippedAny = true;
                    // null = 这张无响应、可重试；其余是翻完之后的合卡结果
                    MergeOutcome mergeOk;
                    boolean flopThrew = false;
                    int lineIndex = -1;
                    try {
                        boolean isNewPageBegin = i == 0 || card.optBoolean("isNewPageBegin", false);
                        JSONObject position = card.optJSONObject("position");
                        lineIndex = position == null ? 0 : position.optInt("index", 0);
                        String flopBody = "\"isNewPageBegin\":" + isNewPageBegin
                                + ",\"lineIndex\":" + lineIndex
                                + ",\n            \"productCode\":\"CARD_HUA_HUA_CARD_23Y06\",\"sceneCode\":\"CARD_HUA_HUA_CARD\"";
                        String flopResp = requestString(
                                "com.alipay.pcreditbfweb.promo.hhk.index.flopcard", flopBody);
                        if (flopResp == null || flopResp.isEmpty()) {
                            // 无响应可重试，但这张卡得先占个待处理：
                            // 重试过程只进运行，用尽时出待处理最终行
                            Log.reportTask("翻卡位置" + lineIndex, Log.Bucket.PENDING);
                            retryPending.put("翻卡位置" + lineIndex, "翻卡");
                            lastRetryStage = "翻卡合卡 · 翻卡";
                            lastRetryApi = "com.alipay.pcreditbfweb.promo.hhk.index.flopcard";
                            lastRetryParams = "lineIndex=" + lineIndex
                                    + "；productCode=CARD_HUA_HUA_CARD_23Y06"
                                    + "；sceneCode=CARD_HUA_HUA_CARD";
                            MagicBoxLog.runtime("翻卡无响应（位置 " + lineIndex
                                    + "），待重试（剩余重试 " + (retries - 1) + " 次）");
                            mergeOk = null;
                        } else {
                            JSONObject flopJo = new JSONObject(flopResp);
                            JSONObject flopData = flopJo.optJSONObject("data");
                            JSONArray playPrizeList = flopData == null ? null
                                    : flopData.optJSONArray("playPrizeList");
                            JSONObject first = playPrizeList == null || playPrizeList.length() == 0
                                    ? null : playPrizeList.optJSONObject(0);
                            String prizeName = first == null ? "" : first.optString("prizeName", "");
                            retryPending.remove("翻卡位置" + lineIndex);
                            if (prizeName.isEmpty()) {
                                MagicBoxLog.task("翻卡位置" + lineIndex, "翻卡",
                                        Log.Bucket.PENDING, "翻卡响应里没奖品名，不算获得");
                                MagicBoxLog.sample("花花卡翻卡未确认", flopResp);
                            } else {
                                MagicBoxLog.task("翻卡位置" + lineIndex, "翻卡",
                                        Log.Bucket.SUCCESS, "获得[" + prizeName + "]");
                                Log.addReward(prizeName, 1);
                            }
                            String refreshResp = requestString(
                                    "com.alipay.pcreditbfweb.promo.hhk.index.refreshFragments",
                                    "\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"sceneCode\":\"HUA_HUA_CARD\"");
                            if (refreshResp == null || refreshResp.isEmpty()) {
                                lastRetryStage = "翻卡合卡 · 刷新碎片";
                                lastRetryApi = "com.alipay.pcreditbfweb.promo.hhk.index.refreshFragments";
                                lastRetryParams = "productCode=HUA_HUA_CARD_NORMAL_23Y06"
                                        + "；sceneCode=HUA_HUA_CARD";
                                MagicBoxLog.runtime("刷新碎片无响应，待重试（剩余重试 "
                                        + (retries - 1) + " 次）");
                                mergeOk = null;
                            } else {
                                JSONObject refreshJo = new JSONObject(refreshResp);
                                JSONObject refreshData = refreshJo.optJSONObject("data");
                                JSONArray charNumberList = refreshData == null ? null
                                        : refreshData.optJSONArray("charNumberList");
                                mergeOk = tryMergeCards(charNumberList == null
                                        ? new JSONArray() : charNumberList);
                            }
                        }
                    } catch (Throwable t) {
                        Log.err("HuaHuaKa", "flopCard err:", t);
                        // 翻卡自己抛的异常，原来跟合卡失败共用 false，
                        // 日志记成「合卡失败」——合卡那一步压根还没走到
                        if (lineIndex >= 0) {
                            retryPending.remove("翻卡位置" + lineIndex);
                        }
                        if (!(t instanceof TaskCancelledException)) {
                            MagicBoxLog.task(lineIndex >= 0 ? "翻卡位置" + lineIndex : "翻卡",
                                    "翻卡", Log.Bucket.FAILED,
                                    "翻卡异常（" + describe(t) + "），本轮停翻");
                        }
                        flopThrew = true;
                        mergeOk = null;
                    }
                    if (flopThrew) {
                        flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                        return state;
                    }
                    if (mergeOk != null && mergeOk != MergeOutcome.OK) {
                        reportMergeStop(mergeOk);
                        flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                        return state;
                    }
                    if (mergeOk == null) {
                        retries--;
                    }
                    remaining--;
                    if (remaining <= 0) {
                        flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                        return state;
                    }
                }
                if (!flippedAny) {
                    flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
                    MagicBoxLog.task("翻卡", Log.Bucket.SKIPPED,
                            "还可翻 " + remaining + " 次，但卡全开着");
                    // 有次数但卡全开着：原循环会原地转圈重查（retries 不减），
                    // 这里直接收尾，次数进指纹、变化时记一行
                    return state;
                }
            }
            retriesExhausted = true;
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "doFlopSection err:", t);
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("翻卡段", Log.Bucket.FAILED,
                        "翻卡段异常（" + describe(t) + "）");
            }
            if (state == null) {
                return new SectionState(
                        "remaining=FAIL:exception:" + t.getClass().getSimpleName(),
                        "翻卡段异常（" + describe(t) + "），本轮没翻卡");
            }
            // 次数查到了、之后才异常：原来汇总照旧是「还可翻 N 次」，
            // 指纹也没变，这一轮异常在花花卡日志里等于没发生过
            state.summary = state.summary + "，翻卡段中途异常停下（" + describe(t) + "）";
            state.fingerprint = state.fingerprint
                    + "|FAIL:exception:" + t.getClass().getSimpleName();
        }
        if (!retriesExhausted) {
            // 异常路径（state 非空时汇总已在 catch 里补过）：待重试位置只补最终行
            flushRetryPending(retryPending, "翻卡无响应，本轮未确认");
            return state;
        }
        // 重试用尽（连续无响应）：待处理逐个出最终行，诊断交一份
        flushRetryPending(retryPending, "翻卡连续无响应，重试用尽，本轮停翻");
        if (lastRetryApi.endsWith("refreshFragments")) {
            MagicBoxLog.task("刷新碎片", Log.Bucket.PENDING,
                    "刷新碎片连续无响应，重试用尽，本轮停翻");
        }
        if (!lastRetryApi.isEmpty()) {
            MagicBoxLog.diagnose(lastRetryStage, lastRetryApi,
                    "EMPTY_RESPONSE", "连续无响应，重试用尽（网络或服务端未返回）", "",
                    "本轮停翻，下轮再试", false, lastRetryParams,
                    "接口有响应并确认结果", "连续无响应");
        }
        if (state == null) {
            return new SectionState("remaining=FAIL:retries", "翻卡重试用尽（连续无响应），本轮停翻");
        }
        state.summary = state.summary + "，翻卡重试用尽（连续无响应），本轮停翻";
        state.fingerprint = state.fingerprint + "|FAIL:retries";
        return state;
    }
}
