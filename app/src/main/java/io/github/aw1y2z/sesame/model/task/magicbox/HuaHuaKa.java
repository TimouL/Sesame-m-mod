package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 花花卡（魔盒 → 花花卡）：做任务得翻卡次数、翻卡集碎片、合卡领奖。
 * <p>
 * 2026-12-11 原样移植自 XR HuaHuaKa.js（3 函数全量读透）：
 * 任务段：queryV2 拉任务，跳过 SCENE_TASK 的 look 任务，其余非 SIGNUP_COMPLETE
 * 先 signup 再 send，批量 award 领奖；certId 从首个任务 prizeInfos[0].extInfo.CERT_TEMPLATE_ID 取。
 * 翻卡段（XR HB+2 开关）：index 查剩余次数与碎片，先合卡检查（任一碎片 number==0
 * 则合卡领奖，number&gt;1 则不合），逐张翻未开的卡，每翻一张 refreshFragments 再合卡检查，
 * 合卡失败停翻卡，失败重试上限 3。
 * <p>
 * 适配：日志走 Log.magicBox；requestString 对应 ApplicationHook.requestString，
 * 请求体照 XR 原样（裸 JSON 对象串）。
 */
public class HuaHuaKa {

    private final boolean doTasks;
    private final boolean doFlop;

    public HuaHuaKa(boolean doTasks, boolean doFlop) {
        this.doTasks = doTasks;
        this.doFlop = doFlop;
    }

    /** XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发；mod 不包，这里补上。 */
    private String requestString(String api, String bodyFragment) {
        return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
    }

    public void run() {
        Log.magicBox("【魔盒】花花卡 › huaHuaKaPlay 开始");
        String certId = null;
        if (doTasks) {
            certId = doTaskSection();
        }
        if (doFlop) {
            if (certId == null || certId.isEmpty()) {
                certId = queryCertId();
            }
            if (certId != null && !certId.isEmpty()) {
                doFlopSection(certId);
            } else {
                Log.magicBox("花花卡🌸未取到 certId，跳过翻卡");
            }
        }
        Log.magicBox("【魔盒】花花卡 › huaHuaKaPlay 结束");
    }

    /** XR k()：任务触发，outBizNo = appletId + 分钟取整时间戳。 */
    private void triggerTask(String taskCenId, String appletId, String stageCode) {
        try {
            long minuteTs = System.currentTimeMillis() / 60000 * 60000;
            String body = "\"appletId\": \"" + appletId + "\",\"outBizNo\": \"" + appletId + minuteTs
                    + "\",\n            \"taskCenId\": \"" + taskCenId
                    + "\",\"retryFlag\": true,\"stageCode\":\"" + stageCode + "\"";
            requestString("com.alipay.pcreditbfweb.sdk.task.trigger", body);
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "triggerTask err:", t);
        }
    }

    /** XR 任务段，返回 certId（可能为 null）。 */
    private String doTaskSection() {
        String certId = null;
        try {
            String resp = requestString(
                    "com.alipay.pcreditbfweb.sdk.task.queryV2",
                    "\"requestFrom\": \"pccp\",\"scene\":\"HUA_HUA_CARD\"");
            JSONObject jo = resp == null || resp.isEmpty() ? null : new JSONObject(resp);
            JSONArray tasks = jo == null ? null : jo.optJSONArray("data");
            if (tasks == null) {
                Log.magicBox("花花卡🌸任务查询无数据#"
                        + (resp == null ? "无响应" : resp.substring(0, Math.min(200, resp.length()))));
                return null;
            }
            Log.magicBox("花花卡🌸任务列表[" + tasks.length() + "个]");
            List<String> taskCenIds = new ArrayList<>();
            List<String> taskIds = new ArrayList<>();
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
                if ("SCENE_TASK".equals(task.optString("taskSource", ""))
                        && !"look".equals(task.optString("taskType", ""))) {
                    JSONObject showSkip = task.optJSONObject("taskShowInfo");
                    Log.magicBox("花花卡🌸跳过任务["
                            + (showSkip == null ? "" : showSkip.optString("title", ""))
                            + "]#source=" + task.optString("taskSource", "")
                            + " type=" + task.optString("taskType", "")
                            + " status=" + task.optString("taskStatus", ""));
                    continue;
                }
                JSONObject show = task.optJSONObject("taskShowInfo");
                String title = show == null ? "" : show.optString("title", "");
                if (!"SIGNUP_COMPLETE".equals(task.optString("taskStatus", ""))) {
                    triggerTask(taskCenId, taskId, "signup");
                }
                triggerTask(taskCenId, taskId, "send");
                Log.magicBox("花花卡🌸完成任务[" + title + "]");
                taskCenIds.add(taskCenId);
                taskIds.add(taskId);
            }
            if (!taskCenIds.isEmpty()) {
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
                        Log.magicBox("花花卡🌸获得[" + prizeName + "]");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "doTaskSection err:", t);
        }
        return certId;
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
     * XR l() 合卡检查：碎片任一 number&gt;1 返回 false（不合）；
     * 任一 number==0 则走 merge 合卡并查发奖记录，成功记「合卡获得」返回 true；
     * 无碎片或全为 1 返回 true（无需合卡）。
     */
    private boolean tryMergeCards(JSONArray fragments) {
        try {
            if (fragments == null || fragments.length() == 0) {
                return true;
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
                    return false;
                }
            }
            if (!hasZero) {
                return true;
            }
            String mergeResp = requestString(
                    "com.alipay.pcreditbfweb.promo.hhk.index.merge",
                    "\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"sceneCode\":\"HUA_HUA_CARD\"");
            if (mergeResp == null || mergeResp.isEmpty()) {
                return false;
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
                return false;
            }
            JSONObject queryJo = new JSONObject(queryResp);
            JSONObject qData = queryJo.optJSONObject("data");
            JSONObject result = qData == null ? null : qData.optJSONObject("result");
            JSONObject resultData = result == null ? null : result.optJSONObject("resultData");
            JSONArray dataList = resultData == null ? null : resultData.optJSONArray("dataList");
            JSONObject first = dataList == null || dataList.length() == 0
                    ? null : dataList.optJSONObject(0);
            String prizeName = first == null ? "" : first.optString("prizeName", "");
            Log.magicBox("花花卡🌸合卡获得[" + prizeName + "]");
            return true;
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "tryMergeCards err:", t);
            return false;
        }
    }

    /** XR 翻卡段：失败重试上限 3，每轮查剩余次数、合卡检查、逐张翻卡。 */
    private void doFlopSection(String certId) {
        try {
            int retries = 3;
            while (retries > 0) {
                String indexBody = "\"certId\":\"" + certId
                        + "\",\"productCode\":\"HUA_HUA_CARD_NORMAL_23Y06\",\"productCodeFlop\":\"CARD_HUA_HUA_CARD_23Y06\",\n"
                        + "                \"sceneCode\":\"HUA_HUA_CARD\",\"sceneCodeFlop\":\"CARD_HUA_HUA_CARD\"";
                String indexResp = requestString(
                        "com.alipay.pcreditbfweb.promo.hhk.index", indexBody);
                if (indexResp == null || indexResp.isEmpty()) {
                    return;
                }
                JSONObject indexJo = new JSONObject(indexResp);
                JSONObject data = indexJo.optJSONObject("data");
                if (data == null) {
                    data = new JSONObject();
                }
                int remaining = data.optInt("remainingTimes", 0);
                if (remaining == 0) {
                    Log.magicBox("花花卡🌸还可翻[0]次");
                    return;
                }
                Log.magicBox("花花卡🌸还可翻[" + remaining + "]次");
                JSONArray fragments = data.optJSONArray("fragments");
                if (!tryMergeCards(fragments == null ? new JSONArray() : fragments)) {
                    Log.magicBox("花花卡🌸合卡失败，停止翻卡");
                    return;
                }
                JSONArray cardPrizes = data.optJSONArray("cardPrizes");
                if (cardPrizes == null) {
                    cardPrizes = new JSONArray();
                }
                for (int i = 0; i < cardPrizes.length() && retries > 0; i++) {
                    JSONObject card = cardPrizes.optJSONObject(i);
                    if (card == null || card.optBoolean("isOpen", false)) {
                        continue;
                    }
                    Boolean mergeOk;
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
                            mergeOk = null;
                        } else {
                            JSONObject flopJo = new JSONObject(flopResp);
                            JSONObject flopData = flopJo.optJSONObject("data");
                            JSONArray playPrizeList = flopData == null ? null
                                    : flopData.optJSONArray("playPrizeList");
                            JSONObject first = playPrizeList == null || playPrizeList.length() == 0
                                    ? null : playPrizeList.optJSONObject(0);
                            String prizeName = first == null ? "" : first.optString("prizeName", "");
                            Log.magicBox("花花卡🌸翻卡获得[" + prizeName + "]");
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
                        mergeOk = false;
                    }
                    if (Boolean.FALSE.equals(mergeOk)) {
                        Log.magicBox("花花卡🌸合卡失败，停止翻卡");
                        return;
                    }
                    if (mergeOk == null) {
                        retries--;
                    }
                    remaining--;
                    if (remaining <= 0) {
                        return;
                    }
                }
            }
        } catch (Throwable t) {
            Log.err("HuaHuaKa", "doFlopSection err:", t);
        }
    }
}
