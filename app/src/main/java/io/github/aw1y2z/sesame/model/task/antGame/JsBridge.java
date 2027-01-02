package io.github.aw1y2z.sesame.model.task.antGame;

import android.webkit.JavascriptInterface;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.model.task.xlight.XlightRpcCall;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;

import org.json.JSONObject;

import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 0.1876：QuickJS 脚本的 JS→Java 桥（学 XR：JS 脚本通过桥调 mod 的功能）。
 * <p>在支付宝进程内由 JsScriptRunner 注入 JS 全局作用域，名字是 {@code Sesame}。
 * 脚本里这样调：{@code Sesame.login("2021006113622705")}、
 * {@code Sesame.mtop(JSON.stringify({api:"...", data:"..."}))}。
 * <p>调用约定（全部同步返回字符串）：
 * <ul>
 * <li>成功时返回响应/结果原文；失败时返回以「错误：」开头的文本（脚本可据此判断）。</li>
 * <li>多参数的调用只用一个 JSON 字符串参数（桥的反射调用对多参的支持未经实证，
 * 单 JSON 参数最稳妥，以后加参数也不改方法签名）。</li>
 * <li>桥本身绝不写授权码、uid、token 等敏感值进日志；返回给脚本的值由脚本自己
 * 处理——脚本也不要把这些值写进返回值（返回值会进结果文件并显示在调试页）。
 * getAuthCode 返回原始授权码，只供脚本自己拼自定义请求体用，绝不要把它
 * return 或 log 出来。</li>
 * </ul>
 * <p>只供功能调试页的脚本测试调用（JsScriptRunner，支付宝进程内）。生产路径
 * 绝不经过这里，不读脚本文件。
 */
public class JsBridge {

    /** 脚本里写日志：Sesame.log("...")，记进运行日志（[JS] 前缀）。 */
    @JavascriptInterface
    public String log(String msg) {
        try {
            AntGameLog.runtime("[JS] " + (msg == null ? "" : msg));
        } catch (Throwable ignored) {
        }
        return "ok";
    }

    /**
     * 取指定游戏的授权码（只能在支付宝进程内取，UI 进程里永远返回空串）。
     * 返回原始授权码或空串（取不到时）。调用方脚本绝不要把返回值 return 或
     * log 出来——它只用来在脚本内拼自定义请求体。
     */
    @JavascriptInterface
    public String getAuthCode(String appId) {
        try {
            if (appId == null || appId.isEmpty()) {
                return "";
            }
            String code = AuthCodeHelper.getAuthCode(appId);
            return code == null ? "" : code;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] getAuthCode 异常: " + t);
            return "";
        }
    }

    /**
     * 对指定游戏跑一次厂商登录（gamesapi2），登录体按热配置参数组装（与生产
     * 同一套 gamesapi2LoginBody，只差 hot 参数），复用 testGamesapi2Login，
     * 不重复拼登录体。返回结果文本（只写成败与厂商报错，不含敏感值）。
     */
    @JavascriptInterface
    public String login(String appId) {
        try {
            HotConfig.Effective hot = HotConfig.load();
            hot.testAppId = (appId == null || appId.isEmpty()) ? "2021006113622705" : appId;
            hot.testAction = "login";
            return MiniGameVendorReporter.testGamesapi2Login(hot);
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] login 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * 对指定游戏跑一次厂商登录，成功后再上报一次（testAction=login_submit）。
     * 返回结果文本（登录与上报两行，不含敏感值）。
     */
    @JavascriptInterface
    public String loginSubmit(String appId) {
        try {
            HotConfig.Effective hot = HotConfig.load();
            hot.testAppId = (appId == null || appId.isEmpty()) ? "2021006113622705" : appId;
            hot.testAction = "login_submit";
            return MiniGameVendorReporter.testGamesapi2Login(hot);
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] loginSubmit 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * 调一个 Mtop 接口。参数是一个 JSON 字符串：
     * {@code {"api":"mtop.xxx.yyy","data":"{...}"}}（data 缺省 "{}"）。
     * 返回响应体原文；失败返回以「错误：」开头的文本（响应本身可能含敏感字段，
     * 脚本不要把整段响应原样 return，取要看的字段再返回）。
     */
    @JavascriptInterface
    public String mtop(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String api = args.optString("api", "");
            if (api.isEmpty()) {
                return "错误：mtop 缺 api（参数形如 {\"api\":\"mtop.xxx\",\"data\":\"{}\"})";
            }
            String data = args.optString("data", "{}");
            String resp = MtopCaller.call(ApplicationHook.getClassLoader(), api, data);
            if (resp == null) {
                return "错误：mtop 返回 null（api=" + api + "，见运行日志）";
            }
            return resp;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] mtop 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * 调一个支付宝 RPC。参数是一个 JSON 字符串：
     * {@code {"op":"com.alipay.antfarm.xxx","args":"[{...}]"}}（args 缺省 "[]"）。
     * 返回响应体原文；失败返回以「错误：」开头的文本（响应本身可能含敏感字段，
     * 脚本不要把整段响应原样 return，取要看的字段再返回）。
     */
    @JavascriptInterface
    public String rpc(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String op = args.optString("op", "");
            if (op.isEmpty()) {
                return "错误：rpc 缺 op（参数形如 {\"op\":\"com.alipay.xxx\",\"args\":\"[{}]\"})";
            }
            String rpcArgs = args.optString("args", "[]");
            String resp = ApplicationHook.requestString(op, rpcArgs);
            if (resp == null) {
                return "错误：rpc 返回 null（op=" + op + "，见运行日志）";
            }
            return resp;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] rpc 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * JS 反射调本地类（调试用）。参数 JSON：
     * {"class":"com.x.Y","staticMethod":"a"} 取单例后调实例方法
     * {"class":"com.x.Y","holderClass":"com.x.Z","holderField":"a","method":"a","args":[22000,false,"system"]}
     * 返回结果 toString，失败返回错误文本。
     */
    @JavascriptInterface
    public String reflect(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            ClassLoader cl = ApplicationHook.getClassLoader();
            Object target = null;
            String holderClass = args.optString("holderClass", "");
            if (!holderClass.isEmpty()) {
                Class<?> hc = cl.loadClass(holderClass);
                String field = args.optString("holderField", "a");
                try {
                    target = io.github.aw1y2z.sesame.util.XHelpers.getStaticObjectField(hc, field);
                } catch (Throwable e) {
                    target = io.github.aw1y2z.sesame.util.XHelpers.getStaticObjectField(hc, "f198771a");
                }
            } else {
                Class<?> clazz = cl.loadClass(args.optString("class", ""));
                target = io.github.aw1y2z.sesame.util.XHelpers.callStaticMethod(clazz,
                        args.optString("staticMethod", "a"));
            }
            String method = args.optString("method", "");
            if (method.isEmpty()) {
                return "target=" + target;
            }
            org.json.JSONArray ja = args.optJSONArray("args");
            Object[] callArgs = new Object[ja == null ? 0 : ja.length()];
            for (int i = 0; i < callArgs.length; i++) {
                callArgs[i] = ja.opt(i);
            }
            Object result = io.github.aw1y2z.sesame.util.XHelpers.callMethod(target, method, callArgs);
            return "result=" + result;
        } catch (Throwable t) {
            return "错误：" + t;
        }
    }

    /**
     * 跑一次 Xlight facade（取 playingBizId）。参数是 spaceCode 字符串。
     * 返回 JSON 摘要 {@code {"playingBizId":"...","cards":N}}；
     * 失败返回以「错误：」开头的文本。不返回 facade 原始响应全文。
     */
    @JavascriptInterface
    public String xlight(String spaceCode) {
        try {
            if (spaceCode == null || spaceCode.isEmpty()) {
                return "错误：xlight 缺 spaceCode";
            }
            String resp = XlightRpcCall.facade(spaceCode);
            XlightRpcCall.FacadeResult r = XlightRpcCall.parseFacade(resp);
            if (r == null) {
                return "错误：xlight facade 无响应或解析失败（spaceCode=" + spaceCode + "）";
            }
            JSONObject out = new JSONObject();
            out.put("playingBizId", r.playingBizId == null ? "" : r.playingBizId);
            out.put("cards", r.cards == null ? 0 : r.cards.size());
            return out.toString();
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] xlight 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * 通用 HTTP POST（供脚本测自定义厂商请求体用，例如自己拼登录体）。
     * 参数是一个 JSON 字符串：
     * {@code {"url":"https://...","body":"...","headers":{"k":"v"}}}（body 与
     * headers 可缺省）。只记 URL，不记请求体与响应体（请求体可能含授权码，
     * 响应可能含 uid/token）。返回响应体原文；失败返回以「错误：」开头的文本。
     * 脚本不要把整段响应原样 return，取要看的字段（ok/msg）再返回。
     */
    /**
     * 主动触发 WebSocket 抓包验收：走宿主 ClassLoader 的 OkHttp（钩子挂宿主类，
     * mod 自带 OkHttp 不会被抓）。脚本 Sesame.wsTest("wss://...") 同步等回显。
     */
    @JavascriptInterface
    public String wsTest(String url) {
        try {
            ClassLoader cl = ApplicationHook.getClassLoader();
            Class<?> clientCls = Class.forName("okhttp3.OkHttpClient", true, cl);
            Class<?> reqCls = Class.forName("okhttp3.Request", true, cl);
            Class<?> builderCls = Class.forName("okhttp3.Request$Builder", true, cl);
            Class<?> listenerCls = Class.forName("okhttp3.WebSocketListener", true, cl);
            Object builder = builderCls.getConstructor().newInstance();
            builderCls.getMethod("url", String.class).invoke(builder, url);
            Object req = builderCls.getMethod("build").invoke(builder);
            java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            StringBuilder result = new StringBuilder();
            Object listener = java.lang.reflect.Proxy.newProxyInstance(cl,
                    new Class<?>[]{listenerCls}, (proxy, method, args) -> {
                        if ("onOpen".equals(method.getName())) {
                            AntGameLog.runtime("[JS] WS open");
                            args[0].getClass().getMethod("send", String.class)
                                    .invoke(args[0], "ping-sesame");
                        } else if ("onMessage".equals(method.getName())) {
                            result.append("msg=").append(args[1]);
                            args[0].getClass().getMethod("close", int.class, String.class)
                                    .invoke(args[0], 1000, "done");
                            latch.countDown();
                        } else if ("onFailure".equals(method.getName())) {
                            result.append("fail=").append(args[1]);
                            latch.countDown();
                        }
                        return null;
                    });
            Object client = clientCls.getConstructor().newInstance();
            clientCls.getMethod("newWebSocket", reqCls, listenerCls).invoke(client, req, listener);
            latch.await(10, java.util.concurrent.TimeUnit.SECONDS);
            return result.length() == 0 ? "错误：WS 超时无回显" : result.toString();
        } catch (Throwable t) {
            return "错误：wsTest " + t;
        }
    }

    @JavascriptInterface
    public String httpPost(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String url = args.optString("url", "");
            if (url.isEmpty()) {
                return "错误：httpPost 缺 url";
            }
            String body = args.optString("body", "");
            JSONObject headers = args.optJSONObject("headers");
            AntGameLog.runtime("[JS] httpPost POST " + AntGameLog.urlLabel(url));
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            if (headers != null) {
                java.util.Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    String v = headers.optString(k, "");
                    if (!v.isEmpty()) {
                        conn.setRequestProperty(k, v);
                    }
                }
            }
            if (body != null && !body.isEmpty()) {
                conn.setDoOutput(true);
                // 调用方没设 content-type 才默认 application/json；lewan 的 ha() 要
                // application/x-www-form-urlencoded，不能被写死覆盖（C-1，XR [12]）。
                boolean hasContentType = false;
                if (headers != null) {
                    java.util.Iterator<String> keys = headers.keys();
                    while (keys.hasNext()) {
                        if ("content-type".equalsIgnoreCase(keys.next())) {
                            hasContentType = true;
                            break;
                        }
                    }
                }
                if (!hasContentType) {
                    conn.setRequestProperty("content-type", "application/json; charset=utf-8");
                }
                try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                    writer.write(body);
                }
            }
            int code = conn.getResponseCode();
            java.io.InputStream in;
            try {
                in = conn.getInputStream();
            } catch (Throwable ignored) {
                in = conn.getErrorStream();
            }
            if (in == null) {
                return "错误：httpPost HTTP " + code + " 且无响应体";
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            String resp = new String(out.toByteArray(), StandardCharsets.UTF_8);
            AntGameLog.runtime("[JS] httpPost HTTP " + code + "（响应体不记日志）");
            return resp;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] httpPost 异常: " + t);
            return "错误：" + t;
        }
    }

    /** HTTP GET：argsJson = {url, headers}，返回响应体。 */
    @JavascriptInterface
    public String httpGet(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String url = args.optString("url", "");
            if (url.isEmpty()) {
                return "错误：httpGet 缺 url";
            }
            JSONObject headers = args.optJSONObject("headers");
            AntGameLog.runtime("[JS] httpGet GET " + AntGameLog.urlLabel(url));
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            if (headers != null) {
                java.util.Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    String v = headers.optString(k, "");
                    if (!v.isEmpty()) {
                        conn.setRequestProperty(k, v);
                    }
                }
            }
            int code = conn.getResponseCode();
            java.io.InputStream in;
            try {
                in = conn.getInputStream();
            } catch (Throwable ignored) {
                in = conn.getErrorStream();
            }
            if (in == null) {
                return "错误：httpGet HTTP " + code + " 且无响应体";
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            String resp = new String(out.toByteArray(), StandardCharsets.UTF_8);
            AntGameLog.runtime("[JS] httpGet HTTP " + code + "（响应体不记日志）");
            return resp;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] httpGet 异常: " + t);
            return "错误：" + t;
        }
    }

    /** 供脚本生成随机请求 id 等：返回一个随机 UUID 字符串。 */
    @JavascriptInterface
    public String uuid() {
        return UUID.randomUUID().toString();
    }

    /**
     * C-1：lewan 加密（XR 宿主 {@code CryptoUtil.lwEncrypt}，见 {@link LwCrypto}）。
     * 参数是一个 JSON 字符串：{@code {"plain":"...","password":"..."}}。
     * 返回 Base64 密文；失败返回以「错误：」开头的文本。不记日志（明文可能含敏感值）。
     */
    @JavascriptInterface
    public String lwEncrypt(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String plain = args.optString("plain", "");
            String password = args.optString("password", "");
            if (plain.isEmpty() || password.isEmpty()) {
                return "错误：lwEncrypt 缺 plain/password（参数形如 {\"plain\":\"...\",\"password\":\"...\"})";
            }
            String enc = LwCrypto.lwEncrypt(plain, password);
            if (enc == null) {
                return "错误：lwEncrypt 加密失败（见运行日志）";
            }
            return enc;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] lwEncrypt 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * C-1：lewan 解密（XR 宿主 {@code CryptoUtil.lwDecrypt}，见 {@link LwCrypto}）。
     * 参数是一个 JSON 字符串：{@code {"base64":"...","password":"..."}}。
     * 返回明文；失败返回以「错误：」开头的文本。不记日志（明文可能含敏感值）。
     */
    @JavascriptInterface
    public String lwDecrypt(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String base64 = args.optString("base64", "");
            String password = args.optString("password", "");
            if (base64.isEmpty() || password.isEmpty()) {
                return "错误：lwDecrypt 缺 base64/password（参数形如 {\"base64\":\"...\",\"password\":\"...\"})";
            }
            String plain = LwCrypto.lwDecrypt(base64, password);
            if (plain == null) {
                return "错误：lwDecrypt 解密失败（长度不足/magic 不符/密码错误，见运行日志）";
            }
            return plain;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] lwDecrypt 异常: " + t);
            return "错误：" + t;
        }
    }

    /**
     * C-1：MD5 小写 hex（XR 宿主 {@code CryptoUtil.md5Encode}，见 {@link LwCrypto}）。
     * 参数是一个 JSON 字符串：{@code {"s":"..."}}。返回 32 位小写 hex；
     * 失败返回以「错误：」开头的文本。
     */
    @JavascriptInterface
    public String md5Encode(String argsJson) {
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            String s = args.optString("s", "");
            if (s.isEmpty()) {
                return "错误：md5Encode 缺 s（参数形如 {\"s\":\"...\"})";
            }
            String hex = LwCrypto.md5Encode(s);
            if (hex == null) {
                return "错误：md5Encode 计算失败（见运行日志）";
            }
            return hex;
        } catch (Throwable t) {
            AntGameLog.runtime("[JS] md5Encode 异常: " + t);
            return "错误：" + t;
        }
    }
}
