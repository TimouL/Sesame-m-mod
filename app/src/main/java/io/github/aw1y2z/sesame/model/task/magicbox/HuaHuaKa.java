package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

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
 */
public class HuaHuaKa {

    /** 最近一次合卡没成的原因，收尾行直接带上，不指路去别的日志 */
    private String mergeFailReason = "";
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
        // 两段各是一个配置项；指纹汇总仍在入口层出（它管的是「状态变没变」，
        // 跟本轮计数是两回事）。关着的段不登记配置项，指纹里照旧留 OFF
        SectionState[] sections = new SectionState[2];
        if (doTasks) {
            Log.configItem("做任务", "huaHuaKaTask", () -> sections[0] = doTaskSection());
        } else {
            sections[0] = new SectionState("tasks=OFF", "任务段没开");
        }
        SectionState tasks = sections[0];
        if (!doFlop) {
            // 没查和真 0 分清：翻卡段没开时剩余次数是「没查」，打开后查到 0 要记一行
            sections[1] = new SectionState("remaining=OFF", "翻卡段没开");
        } else {
            Log.configItem("翻卡合卡", "huaHuaKaFlop", () -> {
                String certId = tasks.certId;
                if (certId == null || certId.isEmpty()) {
                    certId = queryCertId();
                }
                if (certId != null && !certId.isEmpty()) {
                    sections[1] = doFlopSection(certId);
                } else {
                    Log.reportTask("翻卡", false);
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
            Log.magicBox("花花卡🌸" + tasks.summary + " · " + flop.summary);
            if (!tasks.detail.isEmpty()) {
                Log.record(tasks.detail);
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
                Log.reportTask("任务查询", false);
                fail.detail = "花花卡任务查询无数据："
                        + (resp == null ? "无响应" : resp.substring(0, Math.min(200, resp.length())));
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
                detailRows.add(taskCenId + " " + title + "（" + status + "/" + type + "/" + source + "）");
                if ("SCENE_TASK".equals(source) && !"look".equals(type)) {
                    skipped++;
                    Log.reportTask(taskCenId, Log.Bucket.SKIPPED);
                    continue;
                }
                if (!"SIGNUP_COMPLETE".equals(status)) {
                    triggersSent++;
                    if (triggerTask(taskCenId, taskId, "signup")) triggersAnswered++;
                }
                triggersSent++;
                if (triggerTask(taskCenId, taskId, "send")) triggersAnswered++;
                actionableTitles.add(title.isEmpty() ? taskCenId : title);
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
                if (prizes.isEmpty()) {
                    // 照实说发了几条、几条有响应：触发全失败时原来也写「已触发可做任务」
                    Log.magicBox("花花卡🌸可做任务[" + String.join("、", actionableTitles)
                            + "]，" + triggerText + "，"
                            + (awardResp == null || awardResp.isEmpty()
                            ? "award 无响应" : "award 没回奖品")
                            + "，奖品未确认，不算完成");
                    for (String id : taskCenIds) {
                        Log.reportTask(id, Log.Bucket.PENDING);
                    }
                } else {
                    // award 批量回奖品、对不回具体哪条任务：奖品逐件记成功，
                    // 不把没对上的任务硬标完成
                    for (int i = 0; i < prizes.size(); i++) {
                        Log.magicBox("花花卡🌸获得[" + prizes.get(i) + "]");
                        Log.reportTask("领奖" + (i + 1) + "::" + prizes.get(i), true);
                    }
                    if (prizes.size() < taskCenIds.size()) {
                        // 奖品比可做任务少：差的那几条没确认。原来它们直接消失，
                        // 汇总看着像这一轮全做成了。对不回具体哪条，就按差额报待处理
                        int unconfirmed = taskCenIds.size() - prizes.size();
                        Log.magicBox("花花卡🌸可做任务 " + taskCenIds.size() + " 个（" + triggerText
                                + "），award 只回了 " + prizes.size() + " 件奖品，"
                                + unconfirmed + " 个任务未确认");
                        for (int i = 0; i < unconfirmed; i++) {
                            Log.reportTask("奖品未确认::" + (i + 1), Log.Bucket.PENDING);
                        }
                    }
                }
            }
            if (tasks.length() == 0) {
                // 查询成功但列表是空的：原来一条不报，做任务配置项是空壳
                Log.reportTask("花花卡任务", Log.Bucket.SKIPPED);
            }
            Collections.sort(identities);
            Collections.sort(detailRows);
            SectionState state = new SectionState(
                    "tasks=" + String.join(";", identities),
                    "任务 " + tasks.length() + " 个（转化类跳过 " + skipped
                            + "，可做 " + actionableTitles.size() + "）");
            state.detail = "花花卡任务明细：" + String.join("；", detailRows);
            state.certId = certId;
            return state;
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "doTaskSection err:", t);
            Log.reportTask("做任务", false);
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
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "queryCertId err:", t);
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
                // 照实说没确认，不写「合卡已发」
                Log.record("花花卡🌸合卡请求有响应"
                        + (campId.isEmpty() || bizNo.isEmpty()
                        ? "，但没回 campId/bizNo" : "")
                        + "，发奖记录里也没有奖品名，合没合成未确认，不算获得");
                Log.reportTask("合卡", Log.Bucket.PENDING);
            } else {
                Log.magicBox("花花卡🌸合卡获得[" + prizeName + "]");
                Log.reportTask("合卡", true);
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
            Log.magicBox("花花卡🌸碎片有重复（某张多于 1），按原规则不合卡，本轮停翻");
            Log.reportTask("合卡", Log.Bucket.SKIPPED);
        } else {
            Log.magicBox("花花卡🌸合卡没成（" + mergeFailReason + "），本轮停翻");
            Log.reportTask("合卡", false);
        }
    }

    /**
     * XR 翻卡段：失败重试上限 3，每轮查剩余次数、合卡检查、逐张翻卡。
     * 指纹记本轮第一次查到的剩余次数；查询失败、没查到次数、真 0 是三种状态，
     * 原先 optInt 缺省 0 把前两种也记成「还可翻[0]次」。
     */
    private SectionState doFlopSection(String certId) {
        SectionState state = null;
        try {
            int retries = 3;
            while (retries > 0) {
                String indexBody = "\"certId\":\"" + certId
                        + "\",\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"productCodeFlop\":\"CARD_HUA_HUA_CARD_23Y06\",\n"
                        + "                \"sceneCode\":\"HUA_HUA_CARD\",\"sceneCodeFlop\":\"CARD_HUA_HUA_CARD\"";
                String indexResp = requestString(
                        "com.alipay.pcreditbfweb.promo.hhk.index", indexBody);
                if (indexResp == null || indexResp.isEmpty()) {
                    if (state == null) Log.reportTask("翻卡查询", false);
                    return state != null ? state
                            : new SectionState("remaining=FAIL:no-response", "翻卡查询无响应");
                }
                JSONObject indexJo = new JSONObject(indexResp);
                JSONObject data = indexJo.optJSONObject("data");
                if (data == null || !data.has("remainingTimes") || data.isNull("remainingTimes")) {
                    String code = firstNonEmpty(indexJo.optString("code", ""),
                            indexJo.optString("error", ""), indexJo.optString("resultCode", ""));
                    if (state == null) Log.reportTask("翻卡查询", false);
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
                    Log.reportTask("翻卡", Log.Bucket.SKIPPED);
                    return state;
                }
                JSONArray fragments = data.optJSONArray("fragments");
                MergeOutcome firstMerge = tryMergeCards(fragments == null ? new JSONArray() : fragments);
                if (firstMerge != MergeOutcome.OK) {
                    reportMergeStop(firstMerge);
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
                    try {
                        boolean isNewPageBegin = i == 0 || card.optBoolean("isNewPageBegin", false);
                        JSONObject position = card.optJSONObject("position");
                        int lineIndex = position == null ? 0 : position.optInt("index", 0);
                        String flopBody = "\"isNewPageBegin\":" + isNewPageBegin
                                + ",\"lineIndex\":" + lineIndex
                                + ",\n            \"productCode\":\"CARD_HUA_HUA_CARD_23Y06\",\"sceneCode\":\"CARD_HUA_HUA_CARD\"";
                        String flopResp = requestString(
                                "com.alipay.pcreditbfweb.promo.hhk.index.flopcard", flopBody);
                        if (flopResp == null || flopResp.isEmpty()) {
                            // 无响应可重试，但这张卡得先占个待处理：
                            // 重试用尽时它不会再有别的结果
                            Log.reportTask("翻卡位置" + lineIndex, Log.Bucket.PENDING);
                            mergeOk = null;
                        } else {
                            JSONObject flopJo = new JSONObject(flopResp);
                            JSONObject flopData = flopJo.optJSONObject("data");
                            JSONArray playPrizeList = flopData == null ? null
                                    : flopData.optJSONArray("playPrizeList");
                            JSONObject first = playPrizeList == null || playPrizeList.length() == 0
                                    ? null : playPrizeList.optJSONObject(0);
                            String prizeName = first == null ? "" : first.optString("prizeName", "");
                            if (prizeName.isEmpty()) {
                                Log.record("花花卡🌸翻卡响应里没奖品名，不算获得");
                                Log.reportTask("翻卡位置" + lineIndex, Log.Bucket.PENDING);
                            } else {
                                Log.magicBox("花花卡🌸翻卡获得[" + prizeName + "]");
                                Log.reportTask("翻卡位置" + lineIndex, true);
                            }
                            String refreshResp = requestString(
                                    "com.alipay.pcreditbfweb.promo.hhk.index.refreshFragments",
                                    "\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"sceneCode\":\"HUA_HUA_CARD\"");
                            if (refreshResp == null || refreshResp.isEmpty()) {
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
                        Log.magicBox("花花卡🌸翻卡异常（" + describe(t) + "），本轮停翻");
                        flopThrew = true;
                        mergeOk = null;
                    }
                    if (flopThrew) {
                        Log.reportTask("翻卡", false);
                        return state;
                    }
                    if (mergeOk != null && mergeOk != MergeOutcome.OK) {
                        reportMergeStop(mergeOk);
                        return state;
                    }
                    if (mergeOk == null) {
                        retries--;
                    }
                    remaining--;
                    if (remaining <= 0) {
                        return state;
                    }
                }
                if (!flippedAny) {
                    Log.reportTask("翻卡", Log.Bucket.SKIPPED);
                    // 有次数但卡全开着：原循环会原地转圈重查（retries 不减），
                    // 这里直接收尾，次数进指纹、变化时记一行
                    return state;
                }
            }
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "doFlopSection err:", t);
            Log.reportTask("翻卡段", false);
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
        return state != null ? state
                : new SectionState("remaining=FAIL:retries", "翻卡重试用尽（连续无响应），本轮停翻");
    }
}
