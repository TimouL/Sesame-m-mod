package io.github.aw1y2z.sesame.model.task.callapp;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.model.task.antOrchard.AntOrchardRpcCall;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * handleTask 链调试：对指定农场任务完整跑一遍 XR 的完成上报链并记日志。
 * <p>链路（queryCallAppSchema 取 token → notifyAlipayTaskFinish 回告；淘宝生活清单的走
 * Mtop taobaolife.get）已抽到共享类 {@link HandleTaskCall}，这里只保留调试版特有的：
 * 按标题找任务、记任务键/URL 位置日志、睡 2 秒重拉核对状态并打 verdict 行。
 * 全程纯 RPC，不打开任何页面。美团链已在 0.1863 上证实 TODO→FINISHED。
 * <p>日志规则（硬性）：统一走 {@link CallAppLog}——调试过程只进运行带面包屑
 * （无作用域回落共享桥），不计数、不出任务最终行；调试响应不进运行，成功走
 * 调试样本、失败经长诊断进异常（预期业务失败只进运行）。永不记 token 值、
 * 完整 targetUrl、完整深链；只记 sceneCode、taskId、成功标志、token 长度
 * （与 CallAppLinkResolver 同款规则）。
 */
public class HandleTaskDebugCall {

    private static final String API_LIST_TASK = "com.alipay.antfarm.orchardListTask";
    private static final String API_NOTIFY =
            "mtop.tmall.farm.orchard.task.notifyAlipayTaskFinish";
    private static final String API_TAOBAO_LIFE = "mtop.aplatform.taobaolife.get";

    /** 默认调试任务：分身农场 12-02 轮次未完成并拉黑的浏览任务 */
    public static final String DEFAULT_TASK = "逛一逛美团领福利";

    /** 任务对象顶层键列表（找 targetUrl 藏在哪；只记键名，不记值） */
    private static String taskKeys(JSONObject task) {
        try {
            JSONArray names = task.names();
            if (names == null) {
                return "（无键）";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < names.length(); i++) {
                if (i > 0) {
                    sb.append("、");
                }
                sb.append(names.optString(i, "?"));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "（读取失败）";
        }
    }

    /** 嵌套对象里有没有含 url/link 的键（只记键名，不记值） */
    private static String urlLikeKeys(JSONObject task, String field) {
        try {
            JSONObject obj = task.optJSONObject(field);
            if (obj == null) {
                return "无" + field;
            }
            JSONArray names = obj.names();
            if (names == null) {
                return field + "=（空）";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < names.length(); i++) {
                String k = names.optString(i, "");
                if (k.toLowerCase().contains("url") || k.toLowerCase().contains("link")) {
                    if (sb.length() > 0) {
                        sb.append("、");
                    }
                    sb.append(k);
                }
            }
            return sb.length() == 0 ? field + "无url类键" : field + "含：" + sb;
        } catch (Throwable ignored) {
            return field + "（读取失败）";
        }
    }

    /** 在任务列表里按标题找任务，找不到返回 null */
    private static JSONObject findTaskByTitle(String listResp, String taskName) {
        try {
            JSONObject jo = new JSONObject(listResp);
            JSONArray taskList = jo.optJSONArray("taskList");
            if (taskList == null) {
                return null;
            }
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                JSONObject displayConfig = task.optJSONObject("taskDisplayConfig");
                String title = displayConfig != null ? displayConfig.optString("title", "") : "";
                if (taskName.equals(title)) {
                    return task;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 列出当日任务标题（任务找不到时记日志用） */
    private static String listTitles(String listResp) {
        try {
            JSONObject jo = new JSONObject(listResp);
            JSONArray taskList = jo.optJSONArray("taskList");
            if (taskList == null) {
                return "（无 taskList）";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                JSONObject displayConfig = task.optJSONObject("taskDisplayConfig");
                String title = displayConfig != null ? displayConfig.optString("title", "") : "";
                if (i > 0) {
                    sb.append("、");
                }
                sb.append(title);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "（解析失败）";
        }
    }

    /**
     * 调试点：对指定农场任务跑 XR 的 handleTask 链（走共享类 {@link HandleTaskCall}）。
     * 步骤：拉列表找任务 → 取 sceneCode → queryCallAppSchema 取 token →
     * notifyAlipayTaskFinish 回告 → 睡 2 秒重拉列表核对任务状态。结果记日志。
     */
    public static void testHandleTask(String taskName) {
        if (taskName == null || taskName.isEmpty()) {
            taskName = DEFAULT_TASK;
        }
        try {
            String listResp = AntOrchardRpcCall.orchardListTask();
            if (listResp == null || listResp.isEmpty()) {
                CallAppLog.failure("handleTask 调试#" + taskName + " · 拉任务列表",
                        API_LIST_TASK, "EMPTY_RESPONSE",
                        "handleTask 调试#" + taskName + "：拉任务列表无响应", listResp,
                        "调试停止，不做任务定论", "任务=" + taskName);
                return;
            }
            JSONObject task = findTaskByTitle(listResp, taskName);
            if (task == null) {
                CallAppLog.runtime("handleTask 调试#" + taskName + "：任务未在列表中找到，当日列表=" + listTitles(listResp));
                return;
            }
            String taskId = task.optString("taskId", "");
            String groupId = task.optString("groupId", "");
            String actionType = task.optString("actionType", "");
            String statusBefore = task.optString("taskStatus", "");
            String sceneField = task.optString("sceneCode", "");
            String targetUrl = task.optString("targetUrl", "");
            // 0.1862 上机发现：顶层 targetUrl 为空，真正的 URL 藏在 taskDisplayConfig.targetUrl 里
            String displayTargetUrl = "";
            JSONObject displayConfig = task.optJSONObject("taskDisplayConfig");
            if (displayConfig != null) {
                displayTargetUrl = displayConfig.optString("targetUrl", "");
            }
            if (targetUrl.isEmpty() && !displayTargetUrl.isEmpty()) {
                targetUrl = displayTargetUrl;
            }
            int rightsTimes = task.optInt("rightsTimes", 0);
            int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
            CallAppLog.runtime("handleTask 调试#" + taskName + "：taskId=" + taskId + "，groupId=" + groupId
                    + "，actionType=" + actionType + "，状态=" + statusBefore
                    + "，次数=" + rightsTimes + "/" + rightsTimesLimit
                    + "，sceneCode字段=" + sceneField
                    + "，targetUrl=" + (targetUrl.isEmpty() ? "无" : "有，长度" + targetUrl.length())
                    + "（顶层" + (task.optString("targetUrl", "").isEmpty() ? "无" : "有")
                    + "，taskDisplayConfig " + (displayTargetUrl.isEmpty() ? "无" : "有，长度" + displayTargetUrl.length()) + "）");
            CallAppLog.runtime("handleTask 调试#" + taskName + "：任务顶层键=" + taskKeys(task)
                    + "；" + urlLikeKeys(task, "taskDisplayConfig")
                    + "；" + urlLikeKeys(task, "extend"));

            String sceneCode = HandleTaskCall.sceneCodeFromUrl(targetUrl);
            String sceneSource;
            if (sceneCode != null && !sceneCode.isEmpty()) {
                sceneSource = "url";
            } else {
                sceneCode = sceneField;
                sceneSource = "字段";
            }
            if (sceneCode == null || sceneCode.isEmpty()) {
                CallAppLog.runtime("handleTask 调试#" + taskName + "：取不到 sceneCode（url 与字段均无），停止");
                return;
            }
            CallAppLog.runtime("handleTask 调试#" + taskName + "：sceneCode=" + sceneCode + "（来源" + sceneSource + "）"
                    + "，淘宝生活清单=" + (HandleTaskCall.isTaobaoLifeScene(sceneCode) ? "是" : "否"));

            boolean queryOk = false;
            boolean notifyOk = false;
            String notifyResp = null;
            if (HandleTaskCall.isTaobaoLifeScene(sceneCode)) {
                // 淘宝生活路（XR function [0]）：token/taskType/sceneCode 都从 targetUrl 取；
                // 无 url 时 taskType 用 actionType 兜底，token 用 queryCallAppSchema("ORCHARD") 兜底
                String token = HandleTaskCall.tokenFromUrl(targetUrl);
                String taskType = HandleTaskCall.taskTypeFromUrl(targetUrl);
                String tokenSource = "url";
                String typeSource = "url";
                if (taskType == null || taskType.isEmpty()) {
                    taskType = actionType;
                    typeSource = "actionType兜底";
                }
                if (token == null || token.isEmpty()) {
                    String qResp = CallAppRpcCall.queryCallAppSchema("ORCHARD");
                    token = qResp == null ? null : HandleTaskCall.extractToken(qResp);
                    tokenSource = "query(ORCHARD)兜底";
                }
                CallAppLog.runtime("handleTask 调试#" + taskName + "：淘宝生活路，taskType=" + taskType
                        + "（来源" + typeSource + "），token="
                        + (token == null || token.isEmpty() ? "无（来源" + tokenSource + "）"
                                : "有，长度" + token.length() + "（来源" + tokenSource + "）"));
                if (token == null || token.isEmpty() || taskType == null || taskType.isEmpty()) {
                    CallAppLog.runtime("handleTask 调试#" + taskName + "：淘宝生活路缺 token/taskType，无法上报，停止");
                } else {
                    notifyResp = HandleTaskCall.taobaoLifeFinish(sceneCode, taskType, token);
                    notifyOk = HandleTaskCall.isMtopSuccess(notifyResp);
                    if (notifyOk) {
                        CallAppLog.runtime("handleTask 调试#" + taskName
                                + "：taobaoLifeFinish 成功（过程）");
                        CallAppLog.sample("handleTask 调试#" + taskName
                                + " taobaoLifeFinish", notifyResp);
                    } else {
                        CallAppLog.failure("handleTask 调试#" + taskName
                                        + " · taobaoLifeFinish",
                                API_TAOBAO_LIFE,
                                notifyResp == null || notifyResp.isEmpty()
                                        ? "EMPTY_RESPONSE" : "MTOP_NOT_SUCCESS",
                                "handleTask 调试#" + taskName
                                        + "：taobaoLifeFinish 未确认成功",
                                notifyResp, "调试继续核对任务状态，不做任务定论",
                                "任务=" + taskName + "；sceneCode=" + sceneCode
                                        + "；taskType=" + taskType + "；token=有");
                    }
                }
                queryOk = token != null && !token.isEmpty();
            } else {
                String queryResp = CallAppRpcCall.queryCallAppSchema(sceneCode);
                if (queryResp == null || queryResp.isEmpty()) {
                    CallAppLog.failure("handleTask 调试#" + taskName
                                    + " · queryCallAppSchema",
                            CallAppRpcCall.OP, "EMPTY_RESPONSE",
                            "handleTask 调试#" + taskName
                                    + "：queryCallAppSchema 无响应",
                            queryResp, "调试停止，不做任务定论",
                            "任务=" + taskName + "；sceneCode=" + sceneCode);
                    return;
                }
                String token = HandleTaskCall.extractToken(queryResp);
                queryOk = token != null && !token.isEmpty();
                if (queryOk) {
                    CallAppLog.runtime("handleTask 调试#" + taskName
                            + "：queryCallAppSchema 成功，已取到 token（长度"
                            + token.length() + "）（过程）");
                } else {
                    CallAppLog.failure("handleTask 调试#" + taskName
                                    + " · queryCallAppSchema",
                            CallAppRpcCall.OP, "NO_TOKEN",
                            "handleTask 调试#" + taskName
                                    + "：queryCallAppSchema 未取到 token",
                            queryResp, "调试继续核对任务状态，不做任务定论",
                            "任务=" + taskName + "；sceneCode=" + sceneCode);
                }

                if (queryOk) {
                    notifyResp = HandleTaskCall.notifyAlipayTaskFinish(sceneCode, token);
                    notifyOk = HandleTaskCall.isMtopSuccess(notifyResp);
                    if (notifyOk) {
                        CallAppLog.runtime("handleTask 调试#" + taskName
                                + "：notifyAlipayTaskFinish 成功（过程）");
                        CallAppLog.sample("handleTask 调试#" + taskName
                                + " notifyAlipayTaskFinish", notifyResp);
                    } else {
                        CallAppLog.failure("handleTask 调试#" + taskName
                                        + " · notifyAlipayTaskFinish",
                                API_NOTIFY,
                                notifyResp == null || notifyResp.isEmpty()
                                        ? "EMPTY_RESPONSE" : "MTOP_NOT_SUCCESS",
                                "handleTask 调试#" + taskName
                                        + "：notifyAlipayTaskFinish 未确认成功",
                                notifyResp, "调试继续核对任务状态，不做任务定论",
                                "任务=" + taskName + "；sceneCode=" + sceneCode
                                        + "；token=有");
                    }
                }
            }

            TimeUtil.sleep(2000);
            String listResp2 = AntOrchardRpcCall.orchardListTask();
            String statusAfter = "（重拉失败）";
            if (listResp2 != null && !listResp2.isEmpty()) {
                JSONObject task2 = findTaskByTitle(listResp2, taskName);
                if (task2 != null) {
                    statusAfter = task2.optString("taskStatus", "");
                } else {
                    statusAfter = "（重拉后不在列表中）";
                }
            }
            CallAppLog.runtime("handleTask 调试#" + taskName + "：query "
                    + (queryOk ? "成功" : "失败") + "，notify "
                    + (notifyOk ? "成功" : "失败") + "，任务状态 " + statusBefore + " → " + statusAfter);
        } catch (Throwable th) {
            CallAppLog.exception("handleTask 调试#" + taskName,
                    API_LIST_TASK + " / " + CallAppRpcCall.OP, th, "调试停止");
        }
    }
}
