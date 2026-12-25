package io.github.aw1y2z.sesame.mtop.bridge;

import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.mtop.intervallimit.MtopIntervalLimit;
import io.github.aw1y2z.sesame.rpc.bridge.RpcCallTimeout;
import io.github.aw1y2z.sesame.util.Log;

import java.lang.reflect.Method;

/**
 * MTOP 通用调用器（已接入限流）。
 *
 * 默认调用（读类接口，GET、不 WUA、15 秒超时，无 headers）：
 *   String resp = MtopCaller.call(loader,
 *       "mtop.tmall.farm.commonapi.get",
 *       "{\"bizParam\":\"{}\",\"bizType\":\"plantTree.showFruitList\"}");
 *
 * 高级调用（带 headers，headersJson 形如 {"asac":"xxx"}）：
 *   String resp = MtopCaller.call(loader, apiName, dataText,
 *       "{\"asac\":\"xxx\"}", false, true, 15000);
 *
 * 返回体 JSON 字符串；失败返回 null（会打日志）。
 */
public class MtopCaller {

    private static final String TAG = "MtopCaller";

    private static volatile Class<?> jsonClsCache;
    private static volatile Method putCache;
    private static volatile Class<?> methodEnumClsCache;
    private static volatile Method parseObjectMethodCache;

    public static String call(ClassLoader loader, String apiName, String dataText) {
        return call(loader, apiName, dataText, (String) null, false, false, 15000);
    }

    public static String call(ClassLoader loader, String apiName, String dataText,
                              boolean usePost, boolean needWua, int timeoutMs) {
        return call(loader, apiName, dataText, (String) null, usePost, needWua, timeoutMs);
    }

    public static String call(ClassLoader loader, String apiName, String dataText,
                              String headersJson,
                              boolean usePost, boolean needWua, int timeoutMs) {
        return call(loader, apiName, dataText, headersJson, usePost, needWua, timeoutMs, "1.0");
    }

    /**
     * 带 apiVersion 的完整调用：个别接口要求非默认版本（如乐游记登录
     * {@code mtop.alisports.messi.user.auth.query} 要求 "2.0"），其余一律走默认 "1.0"。
     * ttid 默认空（历史行为）；需要带 ttid 的调用走 {@link #call(ClassLoader, String, String, String, boolean, boolean, int, String, String)}。
     */
    public static String call(ClassLoader loader, String apiName, String dataText,
                              String headersJson,
                              boolean usePost, boolean needWua, int timeoutMs, String apiVersion) {
        return call(loader, apiName, dataText, headersJson, usePost, needWua, timeoutMs, apiVersion, "");
    }

    /**
     * 带 ttid 的完整调用：ttid 为淘宝客户端标识。
     * <p>农场分组按 XR 对齐（XR Y 桥 [104] 写死 {@code 1568860058617@taobao_android_10.69.20}，
     * 所有经 Y 桥的 mtop 调用都带它；XR sa [35] 直接调的不带，传空即可）。
     * ttid 传 null 或空时与历史行为一致（置空）。
     */
    public static String call(ClassLoader loader, String apiName, String dataText,
                              String headersJson,
                              boolean usePost, boolean needWua, int timeoutMs, String apiVersion, String ttid) {
        MtopIntervalLimit.enterIntervalLimit(apiName);

        try {
            Object svc = MtopHook.resolveInstance(loader);
            if (svc == null) {
                Log.i(TAG, "call 失败：MtopService 为 null，api=" + apiName);
                return null;
            }

            Class<?> jsonCls = ensureJsonCls(loader);
            if (jsonCls == null) {
                Log.i(TAG, "call 失败：fastjson JSONObject 不可用，api=" + apiName);
                return null;
            }
            Method put = ensurePut(jsonCls);
            if (put == null) {
                Log.i(TAG, "call 失败：JSONObject.put 不可用，api=" + apiName);
                return null;
            }

            Object map = XHelpers.newInstance(jsonCls);
            put.invoke(map, "apiName", apiName);
            put.invoke(map, "apiVersion", apiVersion == null || apiVersion.isEmpty() ? "1.0" : apiVersion);
            put.invoke(map, "dataText", dataText);
            put.invoke(map, "usePost", resolveMethodEnum(loader, usePost));
            put.invoke(map, "type", "originaljson");
            put.invoke(map, "timeout", timeoutMs > 0 ? timeoutMs : 15000);
            put.invoke(map, "needHttps", Boolean.TRUE);
            put.invoke(map, "needSpdy", Boolean.TRUE);
            put.invoke(map, "needWua", needWua ? Boolean.TRUE : Boolean.FALSE);
            put.invoke(map, "needEcodeSign", Boolean.FALSE);
            put.invoke(map, "shouldSkipAutoLogin", Boolean.FALSE);
            put.invoke(map, "ignore_aliauth_autologin", Boolean.FALSE);
            put.invoke(map, "isvOpenAppkey", "DEFAULT_AUTH");
            put.invoke(map, "isvAccessToken", "");
            put.invoke(map, "customHost", "");
            put.invoke(map, "ttid", ttid == null ? "" : ttid);
            put.invoke(map, "tb_eagleeyex_scm_project", "");

            Object headersObj;
            if (headersJson != null && !headersJson.isEmpty()) {
                headersObj = parseJson(loader, headersJson);
                if (headersObj == null) {
                    headersObj = XHelpers.newInstance(jsonCls);
                }
            } else {
                headersObj = XHelpers.newInstance(jsonCls);
            }
            put.invoke(map, "headers", headersObj);

            long startAt = System.currentTimeMillis();
            // 硬超时兜底（照 F v3.9.1）：syncRequestFastJson 阻塞调用基座异常时可能无限挂起，
            // 超时（请求超时 + 5 秒余量）放弃等待，本轮快速失败不拖死线程
            int hardTimeoutMs = (timeoutMs > 0 ? timeoutMs : 15000) + 5000;
            Object ret;
            try {
                ret = RpcCallTimeout.call(() -> XHelpers.callMethod(svc, "syncRequestFastJson", map), hardTimeoutMs);
            } catch (java.util.concurrent.TimeoutException e) {
                Log.i(TAG, "call 超时(" + hardTimeoutMs + "ms)已放弃等待，api=" + apiName);
                return null;
            }
            Log.capture("MTOP", "记录\n时间: " + startAt + "\n方法: MTOP " + apiName + " v" + apiVersion
                    + "\n参数: " + dataText + "\n数据: " + String.valueOf(ret) + "\n");
            if (ret == null) {
                Log.i(TAG, "call 返回 null，api=" + apiName);
                return null;
            }

            try {
                Object second = XHelpers.getObjectField(ret, "second");
                if (second != null) return String.valueOf(second);
                Object first = XHelpers.getObjectField(ret, "first");
                if (first != null) return String.valueOf(first);
            } catch (Throwable ignored) {
            }
            return String.valueOf(ret);
        } catch (Throwable t) {
            Log.i(TAG, "call 异常，api=" + apiName + " : " + t);
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    private static Class<?> ensureJsonCls(ClassLoader loader) {
        if (jsonClsCache != null) return jsonClsCache;
        try {
            Class<?> c = XHelpers.findClass("com.alibaba.fastjson.JSONObject", loader);
            jsonClsCache = c;
            return c;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method ensurePut(Class<?> jsonCls) {
        if (putCache != null) return putCache;
        try {
            Method m = jsonCls.getMethod("put", String.class, Object.class);
            putCache = m;
            return m;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object resolveMethodEnum(ClassLoader loader, boolean usePost) {
        try {
            if (methodEnumClsCache == null) {
                methodEnumClsCache = XHelpers.findClass(
                        "mtopsdk.mtop.domain.MethodEnum", loader);
            }
            return XHelpers.getStaticObjectField(
                    methodEnumClsCache, usePost ? "POST" : "GET");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object parseJson(ClassLoader loader, String json) {
        try {
            if (parseObjectMethodCache == null) {
                Class<?> jsonParserCls = XHelpers.findClass(
                        "com.alibaba.fastjson.JSON", loader);
                parseObjectMethodCache = jsonParserCls.getMethod("parseObject", String.class);
            }
            return parseObjectMethodCache.invoke(null, json);
        } catch (Throwable t) {
            Log.i(TAG, "parseJson 失败: " + t);
            return null;
        }
    }
}
