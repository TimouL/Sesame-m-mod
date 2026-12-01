package io.github.aw1y2z.sesame.model.task.callapp;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.task.antOrchard.AntOrchardRpcCall;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * handleTask 链调试：对指定农场任务完整跑一遍 XR 的完成上报链并记日志。
 * <p>链路来自 XR（XRadiant）AlipayThirdJumpTask.js 的反汇编实证（handleTask）：
 * 从任务 targetUrl 取 sceneCode → {@code alipay.antmember.callApp.queryCallAppSchema}
 * 取 userToken → {@code mtop.tmall.farm.orchard.task.notifyAlipayTaskFinish} 回告完成。
 * 全程纯 RPC，不打开任何页面。census 实证：2026-12-02 00:33 轮次 queryCallAppSchema 11 次、
 * prize.trigger 0 次——农场浏览任务 XR 实际走的就是这条链。
 * <p>日志规则（硬性）：永不记 token 值、完整 targetUrl、完整深链；只记 sceneCode、taskId、
 * 成功标志、token 长度（与 CallAppLinkResolver 同款规则）。
 */
public class HandleTaskDebugCall {

    private static final String TAG = "HandleTaskDebug";

    /** 默认调试任务：分身农场 12-02 轮次未完成并拉黑的浏览任务 */
    public static final String DEFAULT_TASK = "逛一逛美团领福利";

    private static final String API_NOTIFY = "mtop.tmall.farm.orchard.task.notifyAlipayTaskFinish";
    /** XR 脚本写死的 ttid（淘宝客户端标识常量，非用户凭证）与 referer，照原样传 */
    private static final String NOTIFY_HEADERS =
            "{\"ttid\":\"1568860058617@taobao_android_10.62.10\","
                    + "\"referer\":\"https://pages-fast.m.taobao.com/wow/z/hdwk/farm-ssr/tmfarm\"}";

    /** mtop 回告完成：sceneCode 固定 FUGUO，convertTag 为任务 sceneCode */
    public static String notifyAlipayTaskFinish(String sceneCode, String userToken) {
        try {
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            data.put("convertTag", sceneCode == null ? "" : sceneCode);
            data.put("userToken", userToken == null ? "" : userToken);
            return MtopCaller.call(ApplicationHook.getClassLoader(), API_NOTIFY,
                    data.toString(), NOTIFY_HEADERS, false, false, 15000);
        } catch (Throwable t) {
            Log.err(TAG, "notifyAlipayTaskFinish err:", t);
            return null;
        }
    }

    /** 从 targetUrl 取 sceneCode（按 XR 顺序 iepTaskSceneCode → sceneCode → third_scene_code） */
    private static String sceneCodeFromUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        for (String key : new String[]{"iepTaskSceneCode", "sceneCode", "third_scene_code"}) {
            String v = urlParam(targetUrl, key);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /** 最小 URL 参数解析（不依赖 Android Uri，避免宿主进程外行为差异） */
    private static String urlParam(String url, String key) {
        try {
            int q = url.indexOf('?');
            if (q < 0) {
                return null;
            }
            String query = url.substring(q + 1);
            int hash = query.indexOf('#');
            if (hash >= 0) {
                query = query.substring(0, hash);
            }
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                if (pair.substring(0, eq).equals(key)) {
                    String v = pair.substring(eq + 1);
                    try {
                        return java.net.URLDecoder.decode(v, "UTF-8");
                    } catch (Throwable ignored) {
                        return v;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 按 XR 逻辑从 queryCallAppSchema 响应取 userToken（只返回值，不记日志） */
    private static String extractToken(String resp) {
        try {
            JSONObject root = new JSONObject(resp);
            JSONObject obj = root.optJSONObject("data");
            if (obj == null) {
                obj = root;
            }
            if (!obj.optBoolean("success", false)) {
                return null;
            }
            String[] keys = {"userToken", "token", "user_token", "tToken", "Token"};
            String url = obj.optString("channelLandingUrlLink", null);
            if (url != null && !url.isEmpty()) {
                for (String k : keys) {
                    String v = urlParam(url, k);
                    if (v != null && !v.isEmpty()) {
                        return v;
                    }
                }
            }
            JSONArray list = obj.optJSONArray("schemaConfigList");
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    for (String field : new String[]{"channelDeepLink", "channelMarketLink"}) {
                        String link = item.optString(field, null);
                        if (link == null || link.isEmpty()) {
                            continue;
                        }
                        for (String k : keys) {
                            String v = urlParam(link, k);
                            if (v != null && !v.isEmpty()) {
                                return v;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** mtop 响应是否成功：顶层 success / data.success / ret 含 SUCCESS 任一即认 */
    private static boolean isMtopSuccess(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        try {
            JSONObject root = new JSONObject(resp);
            if (root.optBoolean("success", false)) {
                return true;
            }
            JSONObject data = root.optJSONObject("data");
            if (data != null && data.optBoolean("success", false)) {
                return true;
            }
            JSONArray ret = root.optJSONArray("ret");
            if (ret != null) {
                for (int i = 0; i < ret.length(); i++) {
                    String r = ret.optString(i, "");
                    if (r.startsWith("SUCCESS")) {
                        return true;
                    }
                }
            }
            return resp.contains("SUCCESS::");
        } catch (Throwable ignored) {
            return resp.contains("SUCCESS::");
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
     * 调试点：对指定农场任务跑 XR 的 handleTask 链。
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
                Log.record("handleTask 调试#" + taskName + "：拉任务列表无响应");
                return;
            }
            JSONObject task = findTaskByTitle(listResp, taskName);
            if (task == null) {
                Log.record("handleTask 调试#" + taskName + "：任务未在列表中找到，当日列表=" + listTitles(listResp));
                return;
            }
            String taskId = task.optString("taskId", "");
            String groupId = task.optString("groupId", "");
            String actionType = task.optString("actionType", "");
            String statusBefore = task.optString("taskStatus", "");
            String sceneField = task.optString("sceneCode", "");
            String targetUrl = task.optString("targetUrl", "");
            int rightsTimes = task.optInt("rightsTimes", 0);
            int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
            Log.record("handleTask 调试#" + taskName + "：taskId=" + taskId + "，groupId=" + groupId
                    + "，actionType=" + actionType + "，状态=" + statusBefore
                    + "，次数=" + rightsTimes + "/" + rightsTimesLimit
                    + "，sceneCode字段=" + sceneField
                    + "，targetUrl=" + (targetUrl.isEmpty() ? "无" : "有，长度" + targetUrl.length()));

            String sceneCode = sceneCodeFromUrl(targetUrl);
            String sceneSource;
            if (sceneCode != null && !sceneCode.isEmpty()) {
                sceneSource = "url";
            } else {
                sceneCode = sceneField;
                sceneSource = "字段";
            }
            if (sceneCode == null || sceneCode.isEmpty()) {
                Log.record("handleTask 调试#" + taskName + "：取不到 sceneCode（url 与字段均无），停止");
                return;
            }
            Log.record("handleTask 调试#" + taskName + "：sceneCode=" + sceneCode + "（来源" + sceneSource + "）");

            String queryResp = CallAppRpcCall.queryCallAppSchema(sceneCode);
            if (queryResp == null || queryResp.isEmpty()) {
                Log.record("handleTask 调试#" + taskName + "：queryCallAppSchema 无响应");
                return;
            }
            String token = extractToken(queryResp);
            boolean queryOk = token != null && !token.isEmpty();
            Log.record("handleTask 调试#" + taskName + "：queryCallAppSchema "
                    + (queryOk ? "成功，已取到 token（长度" + token.length() + "）" : "失败，未取到 token"));

            boolean notifyOk = false;
            String notifyResp = null;
            if (queryOk) {
                notifyResp = notifyAlipayTaskFinish(sceneCode, token);
                notifyOk = isMtopSuccess(notifyResp);
                Log.record("handleTask 调试#" + taskName + "：notifyAlipayTaskFinish "
                        + (notifyOk ? "成功" : "失败")
                        + "，响应=" + (notifyResp == null ? "null"
                                : notifyResp.substring(0, Math.min(300, notifyResp.length()))));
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
            Log.record("handleTask 调试#" + taskName + "：query "
                    + (queryOk ? "成功" : "失败") + "，notify "
                    + (notifyOk ? "成功" : "失败") + "，任务状态 " + statusBefore + " → " + statusAfter);
        } catch (Throwable th) {
            Log.err(TAG, "testHandleTask err:", th);
        }
    }
}
