package io.github.aw1y2z.sesame.model.task.magicbox;

import io.github.aw1y2z.sesame.util.Log;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 好家缴费金执行层（2026-12-27 自 Lovesky OtherTask 原样搬入，
 * 背景与移植详情见 HaoJiaRpcCall.java 顶部注释段）。
 * 与原文件差异：方法改 static、日志文案改名，判定逻辑未动。
 */
public final class HaoJiaTask {
    private static final String TAG = "HaoJiaTask";

    private HaoJiaTask() {
    }

    public static void run() {
        Log.record("好家缴费金开始执行");
        try {
            runHaoJiaSignIn();
            runHaoJiaTasks();
        } catch (Throwable th) {
            Log.i(TAG, "好家缴费金执行异常");
            Log.printStackTrace(TAG, th);
        }
    }

    /** 好家缴费金活动页签到（页面当前组件 independent_component_sign_in_03386004） */
    private static void runHaoJiaSignIn() {
        try {
            String signRaw = HaoJiaRpcCall.querySignIn();
            if (signRaw == null || signRaw.isEmpty()) {
                Log.record("好家缴费金：签到查询无响应");
                return;
            }
            JSONObject signResp = new JSONObject(signRaw);
            if (!ok(signResp)) {
                Log.record("好家缴费金：签到查询未成功" + messageOf(signResp));
                return;
            }
            JSONObject signComponent = findComponent(signResp, "sign_in");
            JSONObject signContent = signComponent == null ? null : signComponent.optJSONObject("content");
            JSONArray signList = findSignList(signContent);
            if (signList == null || signList.length() == 0) {
                Log.record("好家缴费金：当前无可签到项"
                        + (signComponent == null ? "" : "（isDisplay=" + signComponent.opt("isDisplay") + "）"));
                return;
            }
            int signed = 0;
            int already = 0;
            for (int i = 0; i < signList.length(); i++) {
                JSONObject signItem = signList.optJSONObject(i);
                if (signItem == null) {
                    continue;
                }
                JSONObject templateInfo = signItem.optJSONObject("playSignInTemplateInfo");
                String signCode = templateInfo == null ? "" : templateInfo.optString("code", "");
                if (signCode.isEmpty()) {
                    signCode = signItem.optString("code", "");
                }
                if (signCode.isEmpty()) {
                    signCode = signItem.optString("templateCode", "");
                }
                if (signCode.isEmpty()) {
                    Log.record("好家缴费金：签到任务缺少 code，跳过");
                    continue;
                }
                if (hasSignedToday(signItem)) {
                    already++;
                    continue;
                }
                JSONObject signResult = parseObject(HaoJiaRpcCall.doSignIn(signCode));
                JSONObject resultComp = findComponent(signResult, "sign_in");
                boolean success = ok(signResult) && (resultComp == null || resultComp.optBoolean("isSuccess", true));
                if (success) {
                    signed++;
                    Log.record("好家缴费金签到完成");
                } else {
                    Log.record("好家缴费金签到未成功" + messageOf(resultComp == null ? signResult : resultComp));
                }
                sleep(800 + (long) (Math.random() * 600));
            }
            if (signed == 0 && already > 0) {
                Log.record("好家缴费金：今日已签到");
            }
        } catch (Throwable t) {
            Log.record("好家缴费金签到执行异常: " + t.getClass().getSimpleName());
        }
    }

    /**
     * 扫描好家缴费金活动页任务并自动完成：
     * 每个未完成任务先 apply 领取（拿到 recordNo），再 process 提交完成；
     * 页面上的 userPush/clickJump 逛一逛类任务与 eventPush 任务都会尝试。
     */
    private static void runHaoJiaTasks() {
        try {
            JSONObject taskResp = parseObject(HaoJiaRpcCall.queryTaskList());
            if (taskResp == null) {
                Log.record("好家缴费金：任务列表查询无响应");
                return;
            }
            if (!ok(taskResp)) {
                Log.record("好家缴费金：任务列表查询未成功" + messageOf(taskResp));
                return;
            }
            JSONObject taskComponent = findComponent(taskResp, "task_reward");
            JSONObject taskContent = taskComponent == null ? null : taskComponent.optJSONObject("content");
            JSONArray tasks = taskContent == null ? null : taskContent.optJSONArray("playTaskOrderInfoList");
            if (tasks == null) {
                Log.record("好家缴费金：未返回任务列表");
                return;
            }
            int total = 0;
            int userPush = 0;
            int eventPush = 0;
            int actionable = 0;
            int done = 0;
            int escaped = 0;
            int finished = 0;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                total++;
                String name = haoJiaTaskName(task);
                String status = task.optString("taskStatus");
                String code = task.optString("code");
                boolean isEventPush = "eventPush".equals(task.optString("advanceType"));
                String recordNo = task.optString("recordNo", "");
                if ("finish".equals(status) || "rewarded".equals(status)) {
                    finished++;
                    continue;
                }
                if (!"init".equals(status) && !"claim".equals(status) && !"receive".equals(status)) {
                    finished++;
                    continue;
                }
                if (isEventPush) {
                    eventPush++;
                } else {
                    userPush++;
                }
                if (code.isEmpty()) {
                    continue;
                }
                // 服务端对任务提交有频率限制（1 秒 1 个会触发"操作太频繁"），逐个之间留随机间隔
                if (actionable > 0) {
                    sleep(1500 + (long) (Math.random() * 1000));
                }
                actionable++;
                boolean success = false;
                try {
                    if (recordNo.isEmpty()) {
                        JSONObject applyResp = parseObject(HaoJiaRpcCall.applyTask(code));
                        JSONObject applyComp = findComponent(applyResp, "task_reward");
                        boolean applyOk = ok(applyResp) && (applyComp == null || applyComp.optBoolean("isSuccess", true));
                        JSONObject applyContent = applyComp == null ? null : applyComp.optJSONObject("content");
                        JSONObject claimed = applyContent == null ? null : applyContent.optJSONObject("claimedTask");
                        recordNo = claimed == null ? "" : claimed.optString("recordNo", "");
                        if (recordNo.isEmpty() && applyContent != null) {
                            recordNo = applyContent.optString("recordNo", "");
                        }
                        if (!recordNo.isEmpty()) {
                            Log.i(TAG, "好家缴费金任务已领取[" + name + "]#" + recordNo
                                    + (isEventPush ? "（事件任务）" : ""));
                        } else {
                            String error = messageOf(applyContent == null ? (applyComp == null ? applyResp : applyComp) : applyContent);
                            if (error.isEmpty()) {
                                error = messageOf(applyComp == null ? applyResp : applyComp);
                            }
                            Log.i(TAG, "好家缴费金任务领取未成功[" + name + "]" + error
                                    + (isEventPush ? "（事件任务）" : ""));
                        }
                    }
                    if (!recordNo.isEmpty()) {
                        sleep(700 + (long) (Math.random() * 400));
                        JSONObject processResp = parseObject(HaoJiaRpcCall.processTask(code, recordNo));
                        JSONObject processComp = findComponent(processResp, "task_reward");
                        JSONObject processContent = processComp == null ? null : processComp.optJSONObject("content");
                        JSONObject processed = processContent == null ? null : processContent.optJSONObject("processedTask");
                        String afterStatus = processed == null ? "" : processed.optString("taskStatus", "");
                        String rewardStatus = processed == null ? "" : processed.optString("rewardStatus", "");
                        boolean processOk = ok(processResp)
                                && (processComp == null || processComp.optBoolean("isSuccess", true))
                                && ("finish".equals(afterStatus) || "rewarded".equals(afterStatus)
                                || "success".equalsIgnoreCase(rewardStatus));
                        if (processOk) {
                            success = true;
                            done++;
                            Log.record("好家缴费金完成任务 " + name
                                    + (isEventPush ? "（事件任务）" : "")
                                    + ("success".equalsIgnoreCase(rewardStatus) ? "#奖励已发" : ""));
                        } else {
                            String error = messageOf(processContent == null ? (processComp == null ? processResp : processComp) : processContent);
                            if (error.isEmpty()) {
                                error = messageOf(processComp == null ? processResp : processComp);
                            }
                            Log.i(TAG, "好家缴费金任务提交未完成[" + name + "] status=" + afterStatus
                                    + " reward=" + rewardStatus + error
                                    + (isEventPush ? "（事件规则任务）" : ""));
                        }
                    }
                } catch (Throwable t) {
                    Log.record("好家缴费金任务提交异常[" + name + "]: " + t.getClass().getSimpleName());
                }
                if (!success) {
                    escaped++;
                }
            }
            Log.record("好家缴费金：任务共" + total + "个，逛一逛/推送任务" + userPush + "个，事件任务" + eventPush
                    + "个，非待完成" + finished + "个，本轮完成" + done + "个，未完成" + escaped + "个");
        } catch (Throwable th) {
            Log.i(TAG, "好家缴费金任务执行异常");
            Log.printStackTrace(TAG, th);
        }
    }

    private static String haoJiaTaskName(JSONObject task) {
        String name = "";
        JSONObject templateExt = task.optJSONObject("templateExtInfo");
        if (templateExt != null) {
            name = templateExt.optString("activityName", "");
        }
        if (name.isEmpty()) {
            JSONObject ext = task.optJSONObject("extInfo");
            name = ext == null ? "" : ext.optString("activityName", "");
        }
        if (name.isEmpty()) {
            JSONObject displayInfo = task.optJSONObject("displayInfo");
            name = displayInfo == null ? "" : displayInfo.optString("activityName", "");
        }
        if (name.isEmpty()) {
            name = task.optString("code", "未知任务");
        }
        return name;
    }

    private static JSONObject parseObject(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String messageOf(JSONObject obj) {
        if (obj == null) {
            return "";
        }
        String msg = obj.optString("desc", "");
        if (msg.isEmpty()) {
            msg = obj.optString("msg", "");
        }
        if (msg.isEmpty()) {
            msg = obj.optString("resultMsg", "");
        }
        if (msg.isEmpty()) {
            msg = obj.optString("errorMessage", "");
        }
        return msg.isEmpty() ? "" : "[" + msg + "]";
    }

    private static JSONObject component(JSONObject jSONObject, String str) {
        JSONObject jSONObjectOptJSONObject = jSONObject == null ? null : jSONObject.optJSONObject("components");
        if (jSONObjectOptJSONObject == null) {
            return null;
        }
        return jSONObjectOptJSONObject.optJSONObject(str);
    }

    /** 按关键字模糊查找组件（组件 code 版本变化时兜底） */
    private static JSONObject findComponent(JSONObject json, String keyword) {
        JSONObject components = json == null ? null : json.optJSONObject("components");
        if (components == null) {
            return null;
        }
        java.util.Iterator<String> keys = components.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key != null && key.contains(keyword)) {
                JSONObject value = components.optJSONObject(key);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    /** 兼容多种签到列表字段名 */
    private static JSONArray findSignList(JSONObject content) {
        if (content == null) {
            return null;
        }
        for (String key : new String[]{"playSignInOrderInfoList", "signInOrderInfoList",
                "playSignInOrderList", "signInList", "taskList"}) {
            JSONArray array = content.optJSONArray(key);
            if (array != null) {
                return array;
            }
        }
        return null;
    }

    private static boolean containsRisk(String str) {
        return str.contains("流量") || str.contains("话费") || str.contains("理财") || str.contains("保险") || str.contains("购车") || str.contains("开通") || str.contains("办理") || str.contains("咨询") || str.contains("黄金");
    }

    private static boolean hasSignedToday(JSONObject signItem) {
        if (signItem == null) {
            return false;
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        String today = format.format(new Date());
        if (today.equals(signItem.optString("latestSignInDate", ""))) {
            return true;
        }
        if (hasSignedToday(signItem.optJSONArray("signInRecordInfoList"))) {
            return true;
        }
        JSONArray cycles = signItem.optJSONArray("playSignInCycleInstanceInfoList");
        for (int i = 0; cycles != null && i < cycles.length(); i++) {
            JSONObject cycle = cycles.optJSONObject(i);
            if (cycle == null) {
                continue;
            }
            if (today.equals(cycle.optString("latestSignInDate", ""))) {
                return true;
            }
            if (hasSignedToday(cycle.optJSONArray("signInRecordInfoList"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSignedToday(JSONArray jSONArray) {
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
        String today = format.format(new Date());
        for (int i = 0; jSONArray != null && i < jSONArray.length(); i++) {
            JSONObject record = jSONArray.optJSONObject(i);
            if (record == null) {
                continue;
            }
            for (String key : new String[]{"date", "signDate", "signInDate", "createTime", "gmtCreate", "signTime"}) {
                Object value = record.opt(key);
                if (value == null || value == JSONObject.NULL) {
                    continue;
                }
                if (value instanceof Number) {
                    long millis = ((Number) value).longValue();
                    if (millis > 100000000000L && today.equals(format.format(new Date(millis)))) {
                        return true;
                    }
                }
                String digits = String.valueOf(value).replaceAll("[^0-9]", "");
                if (digits.startsWith(today)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean ok(JSONObject jSONObject) {
        return jSONObject != null && (jSONObject.optBoolean("success") || jSONObject.optBoolean("isSuccess") || "SUCCESS".equalsIgnoreCase(jSONObject.optString("resultCode")) || "200".equals(jSONObject.optString("resultCode")) || "处理成功".equals(jSONObject.optString("desc")));
    }

    private static void sleep(long j) {
        try {
            Thread.sleep(j);
        } catch (InterruptedException unused) {
            Thread.currentThread().interrupt();
        }
    }
}
