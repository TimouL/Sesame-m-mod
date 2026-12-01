package io.github.aw1y2z.sesame.model.task.callapp;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;
import io.github.aw1y2z.sesame.util.Log;

/**
 * handleTask 链共享入口：对一个农场任务跑 XR 的完成上报链。
 * <p>核心逻辑从 {@code HandleTaskDebugCall} 原样抽出（调试版改调这里，不再各写一份）。
 * 链路来自 XR（XRadiant）AlipayThirdJumpTask.js 的反汇编实证（handleTask）：
 * 从任务 targetUrl 取 sceneCode → {@code alipay.antmember.callApp.queryCallAppSchema}
 * 取 userToken → {@code mtop.tmall.farm.orchard.task.notifyAlipayTaskFinish} 回告完成。
 * <b>例外：</b>sceneCode 在淘宝生活清单里时，XR 不走 query 链，改走 Mtop
 * {@code mtop.aplatform.taobaolife.get}（bizType achievement.antFinishTask），
 * token/taskType/sceneCode 三者都从 targetUrl 取。
 * 全程纯 RPC，不打开任何页面。美团链已在 0.1863 调试版上证实 TODO→FINISHED。
 * <p>取链接（0.1866，按 XR 完整分发补齐；见 spec-0.1866 §1）：XR 在农场任务上读的链接
 * 一共 4 个位置——function U 只读 taskDisplayConfig.targetUrl；function xb 读
 * （详情对象）.targetUrl || （详情对象）.taskJumpUrl。mod 取两者并集，顺序：
 * 顶层 targetUrl → 顶层 taskJumpUrl → taskDisplayConfig.targetUrl →
 * taskDisplayConfig.taskJumpUrl；任一非空即用。0.1864 只查了第 1、3 个，漏了
 * taskJumpUrl，导致 10:44 轮 handleTask 0 次。
 * <p>本类只做完成上报，不拉任务列表、不找任务、不记调试日志；状态核对由调用方
 * （农场 verifyPendingTasksByList）负责。
 * <p>日志规则（硬性）：永不记 token 值、完整 targetUrl、完整深链。
 */
public class HandleTaskCall {

    private static final String TAG = "HandleTaskCall";

    private static final String API_NOTIFY = "mtop.tmall.farm.orchard.task.notifyAlipayTaskFinish";
    /** XR 脚本写死的 ttid（淘宝客户端标识常量，非用户凭证）与 referer，照原样传 */
    private static final String NOTIFY_HEADERS =
            "{\"ttid\":\"1568860058617@taobao_android_10.62.10\","
                    + "\"referer\":\"https://pages-fast.m.taobao.com/wow/z/hdwk/farm-ssr/tmfarm\"}";

    private static final String API_TAOBAO_LIFE = "mtop.aplatform.taobaolife.get";
    /** 淘宝生活 referer（XR AlipayThirdJumpTask.js function [0] 原样） */
    private static final String TAOBAO_LIFE_HEADERS =
            "{\"ttid\":\"1568860058617@taobao_android_10.62.10\","
                    + "\"referer\":\"https://pages-fast.m.taobao.com/wow/z/tblife/achievement-i/JX4ezmspfN8txPMWyawe\"}";
    /** XR handleTask 里走淘宝生活 Mtop 的 sceneCode 清单（AlipayThirdJumpTask.js function [4] 原样） */
    private static final String TAOBAO_LIFE_SCENECODES =
            " ANTORCHARD_DRAW_TIMES ANTFOREST_ACTIVITY_DRAW_TASK FUGUO ORCHARD "
                    + "ANTFOREST_VITALITY_TASK ANTFARM_ORCHARD_TASK_V2 ANTORCHARD_DRAW_TIMES_TASK "
                    + "ANTFOREST_NORMAL_DRAW_TASK ";

    /** 完成上报结果。 */
    public static final class Result {
        /** notify/taobaoLife 回告成功 */
        public boolean success;
        /** 失败原因（无 targetUrl / 无 sceneCode / 无 token / notify 失败等） */
        public String reason;
        /** 本次用的 sceneCode（URL 优先，字段兜底） */
        public String sceneCode;
        /** 是否走了淘宝生活分支 */
        public boolean taobaoLife;
    }

    /**
     * 按 XR 顺序从任务取链接（0.1866）：顶层 targetUrl → 顶层 taskJumpUrl →
     * taskDisplayConfig.targetUrl → taskDisplayConfig.taskJumpUrl；任一非空即返回，
     * 全空返回 ""。XR：function U 只读 taskDisplayConfig.targetUrl；function xb 读
     * targetUrl || taskJumpUrl（见 spec-0.1866 §1）。农场门控与本类内部提取共用，
     * 保持一致。
     */
    public static String extractTaskUrl(JSONObject task) {
        if (task == null) {
            return "";
        }
        String url = task.optString("targetUrl", "");
        if (!url.isEmpty()) {
            return url;
        }
        url = task.optString("taskJumpUrl", "");
        if (!url.isEmpty()) {
            return url;
        }
        JSONObject dc = task.optJSONObject("taskDisplayConfig");
        if (dc == null) {
            return "";
        }
        url = dc.optString("targetUrl", "");
        if (!url.isEmpty()) {
            return url;
        }
        return dc.optString("taskJumpUrl", "");
    }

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

    /** 淘宝生活完成上报（XR function [0] 原样）：bizType 固定，bizParam 为 JSON 字符串 */
    public static String taobaoLifeFinish(String sceneCode, String taskType, String token) {
        try {
            JSONObject bizParam = new JSONObject();
            bizParam.put("source", "taobao");
            bizParam.put("token", token == null ? "" : token);
            bizParam.put("taskType", taskType == null ? "" : taskType);
            bizParam.put("sceneCode", sceneCode == null ? "" : sceneCode);
            JSONObject data = new JSONObject();
            data.put("bizType", "achievement.antFinishTask");
            data.put("bizParam", bizParam.toString());
            return MtopCaller.call(ApplicationHook.getClassLoader(), API_TAOBAO_LIFE,
                    data.toString(), TAOBAO_LIFE_HEADERS, false, false, 15000);
        } catch (Throwable t) {
            Log.err(TAG, "taobaoLifeFinish err:", t);
            return null;
        }
    }

    /** sceneCode 是否在 XR 的淘宝生活清单里 */
    public static boolean isTaobaoLifeScene(String sceneCode) {
        return sceneCode != null && !sceneCode.isEmpty()
                && TAOBAO_LIFE_SCENECODES.contains(" " + sceneCode + " ");
    }

    /** 从 targetUrl 取 token（XR 顺序 userToken → third_token → token） */
    public static String tokenFromUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        for (String key : new String[]{"userToken", "third_token", "token"}) {
            String v = urlParam(targetUrl, key);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /** 从 targetUrl 取 taskType（XR 顺序 iepTaskType → taskType → third_task_type） */
    public static String taskTypeFromUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        for (String key : new String[]{"iepTaskType", "taskType", "third_task_type"}) {
            String v = urlParam(targetUrl, key);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /** 从 targetUrl 取 sceneCode（按 XR 顺序 iepTaskSceneCode → sceneCode → third_scene_code） */
    public static String sceneCodeFromUrl(String targetUrl) {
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
    public static String urlParam(String url, String key) {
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
    public static String extractToken(String resp) {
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
    public static boolean isMtopSuccess(String resp) {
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

    /**
     * 对一个农场任务跑 XR 的 handleTask 链。
     * targetUrl 取法：顶层 targetUrl 为空时读 taskDisplayConfig.targetUrl（0.1863 实证）。
     * sceneCode 取法：URL 参数优先（iepTaskSceneCode→sceneCode→third_scene_code），无则用任务 sceneCode 字段。
     * 淘宝生活清单内 → taobaoLifeFinish（token/taskType 全从 URL 取；taskType 为空用 actionType 兜底；
     * token 为空用 queryCallAppSchema("ORCHARD") 兜底）；清单外 → queryCallAppSchema(sceneCode) 取 token
     * → notifyAlipayTaskFinish。无 targetUrl 时直接返回失败（reason="无 targetUrl"），不发任何 RPC。
     * 本方法内部不拉任务列表、不重拉核对状态——核对由调用方（农场 verifyPendingTasksByList）负责。
     * 日志规则（硬性）：本方法不记调试日志；永不记 token 值、完整 targetUrl、完整深链。
     */
    public static Result completeBrowseTask(JSONObject task) {
        Result r = new Result();
        try {
            String targetUrl = extractTaskUrl(task);
            if (targetUrl.isEmpty()) {
                r.success = false;
                r.reason = "无 targetUrl";
                return r;
            }
            String sceneCode = sceneCodeFromUrl(targetUrl);
            if (sceneCode == null || sceneCode.isEmpty()) {
                sceneCode = task.optString("sceneCode", "");
            }
            r.sceneCode = sceneCode == null ? "" : sceneCode;
            if (sceneCode == null || sceneCode.isEmpty()) {
                r.success = false;
                r.reason = "无 sceneCode";
                return r;
            }
            String actionType = task.optString("actionType", "");
            if (isTaobaoLifeScene(sceneCode)) {
                r.taobaoLife = true;
                String token = tokenFromUrl(targetUrl);
                String taskType = taskTypeFromUrl(targetUrl);
                if (taskType == null || taskType.isEmpty()) {
                    taskType = actionType;
                }
                if (token == null || token.isEmpty()) {
                    String qResp = CallAppRpcCall.queryCallAppSchema("ORCHARD");
                    token = qResp == null ? null : extractToken(qResp);
                }
                if (token == null || token.isEmpty() || taskType == null || taskType.isEmpty()) {
                    r.success = false;
                    r.reason = "淘宝生活缺 token/taskType";
                    return r;
                }
                String resp = taobaoLifeFinish(sceneCode, taskType, token);
                r.success = isMtopSuccess(resp);
                if (!r.success) {
                    r.reason = "taobaoLifeFinish 失败";
                }
                return r;
            }
            String queryResp = CallAppRpcCall.queryCallAppSchema(sceneCode);
            if (queryResp == null || queryResp.isEmpty()) {
                r.success = false;
                r.reason = "queryCallAppSchema 无响应";
                return r;
            }
            String token = extractToken(queryResp);
            if (token == null || token.isEmpty()) {
                r.success = false;
                r.reason = "无 token";
                return r;
            }
            String resp = notifyAlipayTaskFinish(sceneCode, token);
            r.success = isMtopSuccess(resp);
            if (!r.success) {
                r.reason = "notifyAlipayTaskFinish 失败";
            }
            return r;
        } catch (Throwable t) {
            Log.err(TAG, "completeBrowseTask err:", t);
            r.success = false;
            r.reason = "异常";
            return r;
        }
    }
}
