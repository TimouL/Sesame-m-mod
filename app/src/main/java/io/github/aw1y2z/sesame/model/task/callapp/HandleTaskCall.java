package io.github.aw1y2z.sesame.model.task.callapp;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.task.readingDada.ReadingDada;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;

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
 * <p>本类只做完成上报，不拉任务列表、不找任务；状态核对与计数/最终行由调用方
 * （农场 verifyPendingTasksByList 等）负责，本层不双记。
 * <p>日志规则（硬性）：统一走 {@link CallAppLog}（过程只进运行带调用方面包屑，
 * 失败原始回包经中间腿长诊断进异常、不降级回落成功结果词）；永不记 token 值、完整 targetUrl、完整深链。
 */
public class HandleTaskCall {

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
    /** XR handleTask 里走淘宝生活 Mtop 的 sceneCode 清单（AlipayThirdJumpTask.js function [4] 原样）。
     * 0.1890：清单对应反汇编 [4] 槽 2；[1] 的 seen-memo 是另一个独立空数组（var_idx 映射已纠正），
     * 不要与清单混淆。 */
    private static final String TAOBAO_LIFE_SCENECODES =
            " ANTORCHARD_DRAW_TIMES ANTFOREST_ACTIVITY_DRAW_TASK FUGUO ORCHARD "
                    + "ANTFOREST_VITALITY_TASK ANTFARM_ORCHARD_TASK_V2 ANTORCHARD_DRAW_TIMES_TASK "
                    + "ANTFOREST_NORMAL_DRAW_TASK ";

    /**
     * 失败分类（2026-12-22）：决定失败能不能进自动拉黑。
     * 缺参没发请求 / 无响应 / 本地异常都不是服务端明确不认，只当天熔断、永不永久拉黑；
     * 只有请求真发了、服务端回了拒绝（REJECTED）才走原拉黑规则。
     */
    public enum FailKind {
        /** 成功，或尚未失败 */
        NONE,
        /** 缺参数，请求根本没发出去（无 targetUrl、淘宝生活缺 token/taskType/sceneCode、无 token） */
        MISSING_PARAM,
        /** 请求发了但无响应（空返回） */
        NO_RESPONSE,
        /** 请求发了，服务端明确回了失败 */
        REJECTED,
        /** 本地异常 */
        EXCEPTION
    }

    /** 完成上报结果。 */
    public static final class Result {
        /** notify/taobaoLife 回告成功 */
        public boolean success;
        /** 失败原因（无 targetUrl / 淘宝生活缺参数 / 无 token / notify 失败等） */
        public String reason;
        /** 本次用的 sceneCode（只从 URL 取，0.1868③删掉字段兜底） */
        public String sceneCode;
        /** 是否走了淘宝生活分支 */
        public boolean taobaoLife;
        /** 失败分类，成功为 NONE（2026-12-22，拉黑判据用） */
        public FailKind failKind = FailKind.NONE;
    }

    private static Result fail(Result r, FailKind kind, String reason) {
        r.success = false;
        r.failKind = kind;
        r.reason = reason;
        return r;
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
            CallAppLog.exception("完成回告 notifyAlipayTaskFinish", API_NOTIFY, t,
                    "返回无响应");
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
            CallAppLog.exception("淘宝生活回告 taobaoLifeFinish", API_TAOBAO_LIFE, t,
                    "返回无响应");
            return null;
        }
    }

    /** sceneCode 是否在 XR 的淘宝生活清单里 */
    public static boolean isTaobaoLifeScene(String sceneCode) {
        return sceneCode != null && !sceneCode.isEmpty()
                && TAOBAO_LIFE_SCENECODES.contains(" " + sceneCode + " ");
    }

    /** 从 targetUrl 取 token（XR 顺序 userToken → third_token → token；0.1868③：含嵌套 url 递归） */
    public static String tokenFromUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        for (String key : new String[]{"userToken", "third_token", "token"}) {
            String v = urlParamDeep(targetUrl, key);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /** 从 targetUrl 取 taskType（XR 顺序 iepTaskType → taskType → third_task_type；0.1868③：含嵌套 url 递归） */
    public static String taskTypeFromUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        for (String key : new String[]{"iepTaskType", "taskType", "third_task_type"}) {
            String v = urlParamDeep(targetUrl, key);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /** 从 targetUrl 取 sceneCode（按 XR 顺序 iepTaskSceneCode → sceneCode → third_scene_code；0.1868③：含嵌套 url 递归） */
    public static String sceneCodeFromUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        for (String key : new String[]{"iepTaskSceneCode", "sceneCode", "third_scene_code"}) {
            String v = urlParamDeep(targetUrl, key);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /** URL 参数解析（含嵌套递归，0.1868③/0.1893）：外层没有时，往嵌套参数里找
     *（URL-decode 后再 parse query），最多 3 层。
     * 0.1893：嵌套键从只有 url 扩到 url/targetUrl/query，并加 external_task_param JSON。
     * 证据（2026-12-04 09:19 真机清单，query-14-tdc-type-result.txt）：
     * 日历通的 token/sceneCode/taskType 藏在编码的 query 参数里
     * （third_token/third_scene_code/third_task_type）；淘宝拍照的藏在
     * targetUrl 内层 URL 的 external_task_param JSON 的 params 里
     * （iepTaskType/iepTaskSceneCode/userToken）；淘金币的藏在 targetUrl 内层 URL 里
     * （taskType/sceneCode=ORCHARD，但无 token，仍做不完）。
     * 注意：XR 的 getUrlParam 不钻这些嵌套参数（0.1890 日历通实证），所以 XR 做不了
     * 日历通/淘宝拍照；本修法是 mod 超出 XR 的提取——值全是服务端在任务 URL 里下发的，
     * 不是猜的；上报方法仍是 XR 自己的 Taobao Life Mtop（AlipayThirdJumpTask.js [0]）。
     * 只影响外层无该 key 的任务（外层有则直接返回，不受影响）。 */
    public static String urlParamDeep(String url, String key) {
        return urlParamDeep(url, key, 3);
    }

    private static String urlParamDeep(String url, String key, int depth) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        String v = urlParam(url, key);
        if (v != null && !v.isEmpty()) {
            return v;
        }
        if (depth <= 0) {
            return null;
        }
        // 嵌套 URL 参数：url（金豆夺宝等 render 链接）、targetUrl（星链中转）、
        // query（日历通的 alipays 跳转）。urlParam 已 URL-decode 取值；query 的值是
        // 裸查询串（无 ?），补一个 ? 再解析。
        for (String nestedKey : new String[]{"url", "targetUrl", "query"}) {
            String nested = urlParam(url, nestedKey);
            if (nested == null || nested.isEmpty()) {
                continue;
            }
            String toParse = nested.contains("?") ? nested : ("?" + nested);
            String found = urlParamDeep(toParse, key, depth - 1);
            if (found != null && !found.isEmpty()) {
                return found;
            }
        }
        // external_task_param：URL 编码的 JSON（淘宝拍照），params 里带
        // iepTaskType/iepTaskSceneCode/userToken。urlParam 已 decode，直接解析。
        String jsonStr = urlParam(url, "external_task_param");
        if (jsonStr != null && !jsonStr.isEmpty()) {
            try {
                JSONObject jo = new JSONObject(jsonStr);
                JSONObject params = jo.optJSONObject("params");
                if (params != null && params.has(key)) {
                    String pv = params.optString(key, "");
                    if (!pv.isEmpty()) {
                        return pv;
                    }
                }
                if (jo.has(key)) {
                    String jv = jo.optString(key, "");
                    if (!jv.isEmpty()) {
                        return jv;
                    }
                }
            } catch (Throwable ignored) {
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

    /** 按 XR 逻辑从 queryCallAppSchema 响应取 userToken（只返回值，不记日志）。
     * 0.1868④：直接参数查不到时，下挖嵌套（见 {@link #extractNestedToken}）。 */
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
                // 0.1890：XR [1] 在 landing URL 上只查 userToken 一个键（偏移 175–217）；
                // 5 键全查只发生在 schemaConfigList 的 deep/market 链接（下面一段）。
                String v = urlParam(url, "userToken");
                if (v != null && !v.isEmpty()) {
                    return v;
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
            // 直接参数全无：下挖嵌套（汽水音乐的 token 只在 schemeParams→callback_param→JSON 里）。
            if (url != null && !url.isEmpty()) {
                String v = extractNestedToken(url, 4);
                if (v != null && !v.isEmpty()) {
                    return v;
                }
            }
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
                        String v = extractNestedToken(link, 4);
                        if (v != null && !v.isEmpty()) {
                            return v;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 嵌套取 token（0.1868④）：在一段文本（URL 或 JSON 字符串）里递归找 token。
     * <p>URL 文本：先查直接参数，再往嵌套的 url / schemeParams / callback_param 参数里钻
     *（值经 {@link #urlParam} 解码一次后递归）；JSON 文本：先查 user_token / userToken / token
     * 键，再往同名嵌套键的值里钻（值先 URL-decode 一次再递归，因为 callback_param 这类值本身
     * 是 URL 编码过的 JSON 字符串）。深度上限 4 层。汽水音乐的链路：
     * channelDeepLink → schemeParams(JSON) → callback_param(编码 JSON) → user_token。
     * <p>0.1890：这是超出 XR 的自研修补——XR 的 [1] 只查直挂参数，在汽水音乐上取不到 token
     *（该任务在 XR 的午夜轮里始终 TODO），mod 靠嵌套挖掘抠到了；保留可用，但不要写成「按 XR」。 */
    private static String extractNestedToken(String text, int depth) {
        if (text == null || text.isEmpty() || depth <= 0) {
            return null;
        }
        String[] keys = {"userToken", "token", "user_token", "tToken", "Token"};
        String[] nestedKeys = {"url", "schemeParams", "callback_param"};
        String t = text.trim();
        if (t.startsWith("{")) {
            try {
                JSONObject jo = new JSONObject(t);
                for (String k : keys) {
                    String v = jo.optString(k, null);
                    if (v != null && !v.isEmpty()) {
                        return v;
                    }
                }
                for (String nk : nestedKeys) {
                    String nv = jo.optString(nk, null);
                    if (nv == null || nv.isEmpty()) {
                        continue;
                    }
                    String decoded = nv;
                    try {
                        decoded = java.net.URLDecoder.decode(nv, "UTF-8");
                    } catch (Throwable ignored) {
                    }
                    String found = extractNestedToken(decoded, depth - 1);
                    if (found != null) {
                        return found;
                    }
                }
            } catch (Throwable ignored) {
            }
            return null;
        }
        if (t.contains("?")) {
            for (String k : keys) {
                String v = urlParam(t, k);
                if (v != null && !v.isEmpty()) {
                    return v;
                }
            }
            for (String nk : nestedKeys) {
                String nv = urlParam(t, nk);
                if (nv == null || nv.isEmpty()) {
                    continue;
                }
                String found = extractNestedToken(nv, depth - 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** 失败回包错误码（诊断材料用）：mtop ret 前段 / RPC 常见码字段，取不到回 UNKNOWN。 */
    private static String failCode(String resp) {
        try {
            JSONObject root = new JSONObject(resp);
            for (String field : new String[]{"resultCode", "errorCode", "code", "error", "sub_code"}) {
                String v = root.optString(field, "").trim();
                if (!v.isEmpty()) {
                    return v;
                }
            }
            JSONArray ret = root.optJSONArray("ret");
            if (ret != null && ret.length() > 0) {
                String first = ret.optString(0, "");
                int sep = first.indexOf("::");
                if (sep > 0) {
                    return first.substring(0, sep);
                }
            }
        } catch (Throwable ignored) {
        }
        return "UNKNOWN";
    }

    /** 失败回包人话文案（诊断摘要用）：常见文案字段 / mtop ret 后段，都没有用兜底话。 */
    private static String failMessage(String resp, String fallback) {
        try {
            JSONObject root = new JSONObject(resp);
            for (String field : new String[]{"resultDesc", "desc", "errorMsg", "errorMessage",
                    "memo", "resultView", "resultMsg", "sub_msg"}) {
                String v = root.optString(field, "").trim();
                if (!v.isEmpty()) {
                    return v;
                }
            }
            JSONArray ret = root.optJSONArray("ret");
            if (ret != null && ret.length() > 0) {
                String first = ret.optString(0, "");
                int sep = first.indexOf("::");
                if (sep >= 0 && sep + 2 < first.length()) {
                    return first.substring(sep + 2);
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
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
     * XR 淘宝 helper [0]（AlipayThirdJumpTask.js）：token/taskType/sceneCode 全从 URL 取，
     * 无任何兜底，缺一即返回失败，不发请求。sceneCode 由调用方传入（已从 URL 取到，
     * 与 helper [0] 的 iepTaskSceneCode→sceneCode→third_scene_code 优先级一致）。
     * 0.1890：删掉 0.1868 的两步自创兜底——taskType 为空用 actionType 兜底、
     * token 为空调 queryCallAppSchema("ORCHARD") 兜底——XR 全文 0 次出现这两步，
     * 兜底会编造出 XR 从不发出的 taobaoLifeFinish('FUGUO','SYSTEM_SWITCH',token) 调用
     *（去淘宝农场得肥料 58298 就是这么被编造的；XR 在两轮里都把它留在 TODO）。
     * 0.1913：补上 sceneCode 必查（照 helper [0] off 197–205，三者缺一即失败、
     * 不发请求）。之前只查 token/taskType，因为调用方保证 sceneCode 非空
     *（completeBrowseTask 在空时已提前返回）；本版空 sceneCode 也按 XR [1]
     * 路由进 helper，这里必须补查，否则会对 URL 有 token+taskType 但无 sceneCode
     * 的任务发出 XR 从不发的 taobaoLifeFinish 调用。
     */
    private static Result tryTaobaoLife(String targetUrl, String sceneCode, Result r) {
        r.taobaoLife = true;
        String token = tokenFromUrl(targetUrl);
        String taskType = taskTypeFromUrl(targetUrl);
        if (token == null || token.isEmpty() || taskType == null || taskType.isEmpty()
                || sceneCode == null || sceneCode.isEmpty()) {
            return fail(r, FailKind.MISSING_PARAM,
                    "淘宝生活缺 " + missingTaobaoLifeParts(token, taskType, sceneCode));
        }
        String resp = taobaoLifeFinish(sceneCode, taskType, token);
        r.success = isMtopSuccess(resp);
        if (r.success) {
            r.failKind = FailKind.NONE;
        } else if (resp == null || resp.isEmpty()) {
            fail(r, FailKind.NO_RESPONSE, "taobaoLifeFinish 无响应");
        } else {
            // 中间腿长诊断：原始回包进异常留材料，不降级回落/调用方定论
            CallAppLog.failureDeferred("淘宝生活回告 taobaoLifeFinish", API_TAOBAO_LIFE,
                    failCode(resp), failMessage(resp, "淘宝生活回告未确认成功"), resp,
                    "交回落/调用方列表核对定论，本层不计数",
                    "sceneCode=" + sceneCode);
            fail(r, FailKind.REJECTED, "taobaoLifeFinish 失败");
        }
        return r;
    }

    /** 0.1913：tryTaobaoLife 失败原因按实际缺失项拼（SGBHSD → token/taskType/sceneCode）。 */
    private static String missingTaobaoLifeParts(String token, String taskType, String sceneCode) {
        StringBuilder missing = new StringBuilder();
        if (token == null || token.isEmpty()) {
            missing.append("token");
        }
        if (taskType == null || taskType.isEmpty()) {
            if (missing.length() > 0) {
                missing.append("/");
            }
            missing.append("taskType");
        }
        if (sceneCode == null || sceneCode.isEmpty()) {
            if (missing.length() > 0) {
                missing.append("/");
            }
            missing.append("sceneCode");
        }
        return missing.toString();
    }

    /**
     * 对一个农场任务跑 XR 的 handleTask 链。
     * targetUrl 取法：顶层 targetUrl 为空时读 taskDisplayConfig.targetUrl（0.1863 实证）。
     * sceneCode 取法：只从 URL 取（iepTaskSceneCode→sceneCode→third_scene_code，
     * 外层没有就递归解析嵌套 url，0.1868③）；URL 里找不到时不再回落到任务 sceneCode 字段
     *（字段值 ANTFARM_ORCHARD_TASK_V2 是任务自己的场景码，但 XR 从不读任务字段，
     * 0.1868③删掉该兜底；0.1913 维持——字段兜底会对 URL 有 token+taskType 但无
     * sceneCode 的任务发出 XR 从不发的 taobaoLifeFinish 调用）。
     * 0.1913：URL 里无 sceneCode 时不再提前返回「无 sceneCode」，改按 XR [1]
     *（AlipayThirdJumpTask.js fn [1] off 68–89）走淘宝 helper [0] 再定：
     * helper 的 token/sceneCode/taskType 全从 URL 取、缺一即失败、不发请求
     *（见 tryTaobaoLife）。SGBHSD 的 URL 三者全无，故仍失败，但失败原因是
     * XR 流内的真实原因，不再是 mod 自造的提前返回。
     * 淘宝生活清单内 → taobaoLifeFinish（token/taskType 全从 URL 取，缺一即失败，不发请求，
     * 0.1890 删掉 0.1868 的两步自创兜底）；清单外 → queryCallAppSchema(sceneCode) 取 token
     * → notifyAlipayTaskFinish。query 三路失败（无响应/无 token/notify 失败）时按 XR [1]
     * 收尾先回落淘宝 helper 再定（0.1890：只影响 URL 自带三者的任务，其余 URL helper 必返回
     * null，行为不变）。无 targetUrl 时直接返回失败（reason="无 targetUrl"），不发任何 RPC。
     * 本方法内部不拉任务列表、不重拉核对状态——核对由调用方（农场 verifyPendingTasksByList）负责。
     * 日志规则（硬性）：本方法不计数、不出最终行，失败原始回包经中间腿长诊断进异常
     * （不降级回落成功结果词/计数，定论归调用方）；
     * 永不记 token 值、完整 targetUrl、完整深链。
     * 0.1890：XR 的 [1] 有 seen-memo（每进程每 sceneCode 最多一次 query），mod 不照搬——
     * 每轮调一次 completeBrowseTask、query 是只读 RPC，重查无正确性风险；照搬反而会在
     * 同轮两个任务共用 sceneCode 时少一次 query 机会。
     */
    public static Result completeBrowseTask(JSONObject task) {
        Result r = new Result();
        try {
            String targetUrl = extractTaskUrl(task);
            if (targetUrl.isEmpty()) {
                return fail(r, FailKind.MISSING_PARAM, "无 targetUrl");
            }
            String sceneCode = sceneCodeFromUrl(targetUrl);
            r.sceneCode = sceneCode == null ? "" : sceneCode;
            if (sceneCode == null || sceneCode.isEmpty()) {
                // 0.1913：按 XR [1]（AlipayThirdJumpTask.js fn [1] off 68–89），URL 里无
                // sceneCode 时不直接失败，改走淘宝 helper [0] 再定；helper 三者缺一即
                // 失败、不发请求（见 tryTaobaoLife）。
                return tryTaobaoLife(targetUrl, sceneCode, r);
            }
            if (isTaobaoLifeScene(sceneCode)) {
                return tryTaobaoLife(targetUrl, sceneCode, r);
            }
            String queryResp = CallAppRpcCall.queryCallAppSchema(sceneCode);
            if (queryResp == null || queryResp.isEmpty()) {
                // 0.1890：按 XR [1] 收尾（偏移 511–521），query 失败先回落淘宝 helper 再定。
                Result helper = tryTaobaoLife(targetUrl, sceneCode, r);
                if (helper.success) {
                    return helper;
                }
                return fail(r, FailKind.NO_RESPONSE, "queryCallAppSchema 无响应");
            }
            String token = extractToken(queryResp);
            if (token == null || token.isEmpty()) {
                CallAppLog.failureDeferred("queryCallAppSchema 取 token", CallAppRpcCall.OP,
                        failCode(queryResp), "queryCallAppSchema 未取到 token", queryResp,
                        "先回落淘宝 helper，定论交调用方，本层不计数",
                        "sceneCode=" + sceneCode);
                // 0.1890：同上，无 token 时先回落淘宝 helper 再定。
                Result helper = tryTaobaoLife(targetUrl, sceneCode, r);
                if (helper.success) {
                    return helper;
                }
                return fail(r, FailKind.MISSING_PARAM, "无 token");
            }
            String resp = notifyAlipayTaskFinish(sceneCode, token);
            r.success = isMtopSuccess(resp);
            if (r.success) {
                r.failKind = FailKind.NONE;
                return r;
            }
            if (resp != null && !resp.isEmpty()) {
                CallAppLog.failureDeferred("完成回告 notifyAlipayTaskFinish", API_NOTIFY,
                        failCode(resp), failMessage(resp, "完成回告未确认成功"), resp,
                        "先回落淘宝 helper，定论交调用方，本层不计数",
                        "sceneCode=" + sceneCode);
            }
            // notify 已真发：分类以 notify 的结果为准，helper 回落失败（多半缺参）
            // 不许把「服务端已拒绝」降级成缺参，否则拉黑判据被回落洗掉。
            FailKind notifyKind = (resp == null || resp.isEmpty())
                    ? FailKind.NO_RESPONSE : FailKind.REJECTED;
            String notifyReason = notifyKind == FailKind.NO_RESPONSE
                    ? "notifyAlipayTaskFinish 无响应" : "notifyAlipayTaskFinish 失败";
            // 0.1890：同上，notify 失败时先回落淘宝 helper 再定。
            Result helper = tryTaobaoLife(targetUrl, sceneCode, r);
            if (helper.success) {
                return helper;
            }
            return fail(r, notifyKind, notifyReason);
        } catch (Throwable t) {
            CallAppLog.exception("handleTask 完成回告 completeBrowseTask",
                    CallAppRpcCall.OP + " / " + API_NOTIFY + " / " + API_TAOBAO_LIFE, t,
                    "按异常返回");
            return fail(r, FailKind.EXCEPTION, "异常");
        }
    }

    /** XR handleTask [1] 排除表 l（AlipayThirdJumpTask.js [4] 槽 3 原样）：
     * sceneCode 在表里直接走淘宝 helper [0]，不查 queryCallAppSchema。 */
    private static final java.util.Set<String> HANDLE_TASK_EXCLUDE = new java.util.HashSet<>(
            java.util.Arrays.asList(
                    "FOREST_CONTINUOUS_COLLECT_ENERGY_7", "2026cc_1000lyb_A&h", "ANTFARM_pay_6",
                    "20260525_chouchoulechoukuan2", "IP_chouchoule_juankuan", "HEART_DONATE",
                    "HEART_DONATION_ADVANCED_FOOD_V2", "MYZY_pay_xjsl_xddq", "monthlyCard"));

    /**
     * XR AlipayThirdJumpTask.js {@code handleTask} 的 URL 形入口（SesameSeeds.js N [12]
     * 对芝麻任务 actionUrl 直接调用）：sceneCode 只取 URL 的 sceneCode 参数；
     * 无 sceneCode 或在排除表 l 里 → 淘宝 helper [0]；在淘宝生活清单 g 里 → helper [0]；
     * 否则 queryCallAppSchema(sceneCode) 取 userToken → notifyAlipayTaskFinish，
     * 任一步失败回落 helper [0]。helper 的 token/sceneCode/taskType 全从 URL 取、
     * 缺一不发请求（tryTaobaoLife）。
     * 与农场 {@link #completeBrowseTask} 的区别：入参是现成 URL，不从任务 JSON 提取；
     * sceneCode 判定只认 sceneCode 参数（XR [1] 原样），helper 内才按三名顺序取。
     */
    public static boolean handleTaskUrl(String url) {
        try {
            if (url == null || url.isEmpty()) {
                return false;
            }
            String sceneCode = urlParam(url, "sceneCode");
            if (sceneCode == null || sceneCode.isEmpty() || HANDLE_TASK_EXCLUDE.contains(sceneCode)) {
                return tryTaobaoLife(url, sceneCodeFromUrl(url), new Result()).success;
            }
            if (isTaobaoLifeScene(sceneCode)) {
                return tryTaobaoLife(url, sceneCodeFromUrl(url), new Result()).success;
            }
            String queryResp = CallAppRpcCall.queryCallAppSchema(sceneCode);
            String token = extractToken(queryResp);
            if (token == null || token.isEmpty()) {
                if (queryResp != null && !queryResp.isEmpty()) {
                    CallAppLog.failureDeferred("queryCallAppSchema 取 token", CallAppRpcCall.OP,
                            failCode(queryResp), "queryCallAppSchema 未取到 token", queryResp,
                            "回落淘宝 helper，定论交调用方，本层不计数",
                            "sceneCode=" + sceneCode);
                }
            } else {
                String resp = notifyAlipayTaskFinish(sceneCode, token);
                if (isMtopSuccess(resp)) {
                    return true;
                }
                if (resp != null && !resp.isEmpty()) {
                    CallAppLog.failureDeferred("完成回告 notifyAlipayTaskFinish", API_NOTIFY,
                            failCode(resp), failMessage(resp, "完成回告未确认成功"), resp,
                            "回落淘宝 helper，定论交调用方，本层不计数",
                            "sceneCode=" + sceneCode);
                }
            }
            return tryTaobaoLife(url, sceneCode, new Result()).success;
        } catch (Throwable t) {
            CallAppLog.exception("handleTask 完成回告 handleTaskUrl",
                    CallAppRpcCall.OP + " / " + API_NOTIFY + " / " + API_TAOBAO_LIFE, t,
                    "按失败返回");
            return false;
        }
    }

    /**
     * XR AlipayThirdJumpTask.js {@code doFarmTask} 的共用入口（0.1891：AlipayThirdJumpTask.js
     * 完整移植——handleTask / doFarmTask / answerQuestion 三导出全进共用包 model/task/callapp，
     * 各分组直接调共用函数，不做分发、不设路由器）。
     * <p>请求体按 XR fn [2] 原样：{"requestType":"RPC","sceneCode":"ANTFARM",
     * "bizKey":"&lt;bizKey&gt;","source":"H5","taskSceneCode":"&lt;taskSceneCode&gt;"}；
     * 经 {@link TaskAlternative#request} 发送，另加 version 字段（值与 AntFarmRpcCall
     * 两参版完全一致，DEFAULT_VERSION == AntFarmRpcCall.VERSION == 1.8.2302070202.46）。
     * <p>返回原始响应 JSONObject；XR 的「仅 success 且 taskStatus=='FINISHED' 才返回任务」
     * 语义由调用方判定——庄园 attemptFarmTask 需区分 RETRY / UNSUPPORTED / UNABLE，
     * 不能只拿一个 null。交易类任务由 TaskAlternative.request 内 isTransactionTask 拦截。
     * <p>排除表 m：XR fn [2] 闭包引用的 m 在旧版模块初始化 fn [4] 里未赋值，无法抠出内容，
     * 故 0.1891 未设排除表；**0.1903 按新版 AlipayThirdJumpTask.js fn [4] 逐字补 15 值表**
     * （{@code _APP__0fae82ac.dis.txt} L26），bizKey 在表里直接返空对象、不发包。
     */
    private static final java.util.Set<String> DO_FARM_TASK_EXCLUDE = new java.util.HashSet<>(
            java.util.Arrays.asList(
                    "FOREST_CONTINUOUS_COLLECT_ENERGY_7", "2026cc_1000lyb_A&h", "ANTFARM_pay_6",
                    "20260525_chouchoulechoukuan2", "IP_chouchoule_juankuan", "HEART_DONATE",
                    "HEART_DONATION_ADVANCED_FOOD_V2", "MYZY_pay_xjsl_xddq", "monthlyCard",
                    "SHANGOU_xiadan", "SHOUQIANMA_DN260828", "OFFLINE_PAY",
                    "FAMILY_TREAD_MALL", "GREETING", "TREAT"));

    public static JSONObject doFarmTask(String bizKey, String taskSceneCode) {
        try {
            if (bizKey != null && DO_FARM_TASK_EXCLUDE.contains(bizKey)) {
                CallAppLog.runtime("doFarmTask 跳过[" + bizKey
                        + "]：在 XR 排除表 m 里，未发请求，定论交调用方");
                return new JSONObject();
            }
            return new JSONObject(TaskAlternative.request(bizKey, taskSceneCode, TaskAlternative.DEFAULT_VERSION));
        } catch (Throwable t) {
            CallAppLog.exception("doFarmTask 完成申报", "TaskAlternative.request", t,
                    "返回空结果");
            return new JSONObject();
        }
    }

    /**
     * XR AlipayThirdJumpTask.js {@code answerQuestion} 的共用入口（0.1891）。
     * 实现在 {@link ReadingDada#answerQuestion}（getQuestion → answered 判 → AI 选题 →
     * submitAnswer，按 XR fn [3] 原样；activityId/outBizId 从任务跳转链接取）。
     * 本方法只是共用包的转发入口，让各分组从同一个地方调到三个导出函数。
     */
    public static boolean answerQuestion(JSONObject bizInfo) {
        return ReadingDada.answerQuestion(bizInfo);
    }
}
