package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.data.AppConfig;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 原生 HTTP / WebSocket / H5 fetch-XHR 全文抓包（2026-12-15 定稿补齐）。
 * 挂点照 GR MiniProgramCaptureHook 实证清单：OkHttp RealCall（3/4 两名）、
 * OkHttpClient.newWebSocket + 动态 send/onMessage、Ariver WebSocketBridge*、
 * HttpURLConnectionImpl Tee 流、WebView/UC setWebViewClient/setWebChromeClient
 * + JS fetch/XHR/WebSocket 注入经 console 回传。常驻钩子，开关决定记不记；
 * 静态/埋点过滤复用 MiniProgramHook.isGameApi；MTOP 网关 URL 不重复记
 * （MTOP 通道优先），同 URL+方法 3 秒内跨通道只记一条。
 */
public final class NativeCaptureHook {

    private NativeCaptureHook() {
    }

    private static final int MAX_BODY = 65536;
    private static final int MAX_LOG_LEN = 200000;
    private static final ThreadLocal<Boolean> IN_HOOK = new ThreadLocal<>();
    private static final Set<String> hookedKeys = Collections.synchronizedSet(new HashSet<>());
    private static final List<XC_MethodHook.Unhook> sUnhooks =
            Collections.synchronizedList(new ArrayList<>());
    private static final Map<String, Deque<String[]>> pending = new ConcurrentHashMap<>();
    private static final Map<Object, String> wsUrlMap =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, String> ariverSocketUrl = new ConcurrentHashMap<>();
    private static final Map<Object, String> hucReqBody =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Boolean> hucWrapped =
            Collections.synchronizedMap(new WeakHashMap<>());
    /** 已见 WebView 实例（弱引用）：开关打开时给已打开的页面补注入，不用等刷新 */
    private static final Set<Object> seenWebViews =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final android.os.Handler MAIN_HANDLER =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile ClassLoader sClassLoader;
    private static volatile String sProcessName = "";
    private static volatile boolean deferredInstalled = false;

    private static final String[] TARGETS = {
            "okhttp3.RealCall",
            "okhttp3.internal.connection.RealCall",
            "okhttp3.OkHttpClient",
            "com.alibaba.ariver.commonability.network.websocket.WebSocketBridgeExtension",
            "com.alibaba.ariver.commonability.network.websocket.WebSocketBridgeCallback",
            "com.android.okhttp.internal.huc.HttpURLConnectionImpl",
            "android.webkit.WebView",
            "com.uc.webview.export.WebView",
            "mtopsdk.mtop.intf.MtopBuilder"
    };

    private static final String JS_NET_HOOK =
            "(function(){try{"
            + "if(window.__sesameNetHooked)return;window.__sesameNetHooked=true;"
            + "var SKIP_H=['alipayobjects.com','alicdn.com','tbcdn.cn','mmstat','amdc.','arms','xxl-log','gtimg.cn'];"
            + "var SKIP_E=['.js','.css','.png','.jpg','.jpeg','.gif','.webp','.ico','.svg','.woff','.woff2','.ttf','.mp4','.mp3','.wasm','.ogg','.wav','.atlas','.skel','.fnt','.ktx','.pvr'];"
            + "function ok(u){if(!u)return false;var l=String(u).toLowerCase();"
            + "if(!(l.indexOf('http://')===0||l.indexOf('https://')===0||l.indexOf('ws://')===0||l.indexOf('wss://')===0))return false;"
            + "var h=l.split('://')[1].split('/')[0].split(':')[0];"
            + "for(var i=0;i<SKIP_H.length;i++){var s=SKIP_H[i];if(s.indexOf('.')>0&&s.slice(-1)!=='.'){if(h===s||h.slice(-s.length-1)==='.'+s)return false;}else if(h.indexOf(s)>=0)return false;}"
            + "var p=l.split('?')[0];for(var j=0;j<SKIP_E.length;j++){if(p.slice(-SKIP_E[j].length)===SKIP_E[j])return false;}return true;}"
            + "function cut(s){if(s==null)return '';if(typeof s!=='string'){try{s=JSON.stringify(s);}catch(e){s=String(s);}}return s.length>60000?s.slice(0,60000)+'...(cut)':s;}"
            + "function emit(t,m,u,req,res){try{if(window.__sesameCaptureOn===false||!ok(u))return;console.debug('__SESAME_NET__'+JSON.stringify({t:t,m:m,u:String(u),q:cut(req),r:cut(res)}));}catch(e){}}"
            + "if(window.fetch){var _f=window.fetch;window.fetch=function(input,init){"
            + "var u=typeof input==='string'?input:(input&&input.url)||'';"
            + "var m=(init&&init.method)||(input&&input.method)||'GET';"
            + "var b=(init&&init.body)||'';var p=_f.apply(this,arguments);"
            + "if(ok(u)){p.then(function(resp){try{resp.clone().text().then(function(txt){emit('JS_FETCH',m,u,b,txt);}).catch(function(){});}catch(e){}}).catch(function(){});}"
            + "return p;};}"
            + "if(window.XMLHttpRequest){var _o=XMLHttpRequest.prototype.open,_s=XMLHttpRequest.prototype.send;"
            + "XMLHttpRequest.prototype.open=function(m,u){this.__sm_m=m;this.__sm_u=u;return _o.apply(this,arguments);};"
            + "XMLHttpRequest.prototype.send=function(b){var x=this,u=x.__sm_u,m=x.__sm_m||'GET';"
            + "if(ok(u)){x.addEventListener('load',function(){try{var rt=(!x.responseType||x.responseType==='text')?x.responseText:(x.responseType==='json'?x.response:'['+x.responseType+']');emit('JS_XHR',m,u,b,rt);}catch(e){}});}"
            + "return _s.apply(this,arguments);};}"
            + "if(window.WebSocket){var _WS=window.WebSocket;window.WebSocket=function(u,pr){"
            + "var ws=pr!==undefined?new _WS(u,pr):new _WS(u);"
            + "if(ok(u)){emit('JS_WS_OPEN','WS',u,'','');var _sd=ws.send;ws.send=function(d){try{emit('JS_WS_SEND','WS',u,(typeof d==='string')?d:'[binary len='+(d&&d.byteLength||0)+']','');}catch(e){}return _sd.apply(this,arguments);};"
            + "ws.addEventListener('message',function(ev){try{var d=ev.data;emit('JS_WS_RECV','WS',u,'',(typeof d==='string')?d:'[binary len='+(d&&d.byteLength||0)+']');}catch(e){}});}"
            + "return ws;};window.WebSocket.prototype=_WS.prototype;window.WebSocket.CONNECTING=_WS.CONNECTING;window.WebSocket.OPEN=_WS.OPEN;window.WebSocket.CLOSING=_WS.CLOSING;window.WebSocket.CLOSED=_WS.CLOSED;}"
            + "}catch(e){}})();";

    public static synchronized void install(ClassLoader classLoader, String processName) {
        sClassLoader = classLoader;
        sProcessName = processName == null ? "" : processName;
        for (String name : TARGETS) {
            try {
                Class<?> clazz = XHelpers.findClassIfExists(name, classLoader);
                if (clazz != null) {
                    hookTarget(clazz);
                }
            } catch (Throwable ignored) {
            }
        }
        installDeferred();
    }

    /** 常驻钩子是否真装上：延迟监听或任一目标钩子装上才算，供心跳如实上报 */
    public static boolean isInstalled() {
        return deferredInstalled || !hookedKeys.isEmpty();
    }

    private static void installDeferred() {
        if (deferredInstalled) {
            return;
        }
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (p.getResult() instanceof Class) {
                        Class<?> clazz = (Class<?>) p.getResult();
                        for (String name : TARGETS) {
                            if (name.equals(clazz.getName())) {
                                hookTarget(clazz);
                                break;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            XC_MethodHook.Unhook u = XHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class, hook);
            if (u != null) { addUnhook(u); deferredInstalled = true; }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> base = XHelpers.findClassIfExists("dalvik.system.BaseDexClassLoader", null);
            if (base != null) {
                XC_MethodHook.Unhook u = XHelpers.findAndHookMethod(base, "loadClass", String.class, hook);
                if (u != null) { addUnhook(u); deferredInstalled = true; }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void hookTarget(Class<?> clazz) {
        String name = clazz.getName();
        if (!hookedKeys.add("CLS:" + name)) {
            return;
        }
        try {
            if (name.endsWith("RealCall")) {
                hookOkHttpCall(clazz);
            } else if ("okhttp3.OkHttpClient".equals(name)) {
                hookOkHttpWebSocket(clazz);
            } else if (name.endsWith("WebSocketBridgeExtension")) {
                hookAriverWs(clazz, true);
            } else if (name.endsWith("WebSocketBridgeCallback")) {
                hookAriverWs(clazz, false);
            } else if (name.endsWith("HttpURLConnectionImpl")) {
                hookHuc(clazz);
            } else if (name.endsWith("WebView")) {
                hookWebView(clazz);
            } else if (name.endsWith("MtopBuilder")) {
                hookMtopBuilder(clazz);
            }
        } catch (Throwable ignored) {
            hookedKeys.remove("CLS:" + name);
        }
    }

    private static boolean enabled() {
        try {
            return AppConfig.INSTANCE.getEnableDebugLog();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isMtopGateway(String url) {
        // 收窄：只认 host 里的 mtop/acs.m. 或路径 /gw/，URL 参数里带 mtop 字样不算网关
        String lower = url.toLowerCase(Locale.ROOT);
        String host = MiniProgramHook.hostOf(lower);
        int pathStart = lower.indexOf('/', lower.indexOf("://") + 3);
        String path = pathStart >= 0 ? lower.substring(pathStart) : "";
        return host.contains("mtop") || host.startsWith("acs.m.") || path.startsWith("/gw/");
    }

    private static boolean recordable(String url) {
        return url != null && MiniProgramHook.isGameApi(url) && !isMtopGateway(url);
    }

    private static boolean recordableWs(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.startsWith("ws://") || lower.startsWith("wss://"))
                && MiniProgramHook.isGameApi("https://" + url.substring(url.indexOf("://") + 3));
    }

    private static void writeRecord(String category, String time, String methodLine,
                                    String params, String data) {
        // 福利加动态兜底：页面 listQuery 带的 taskCenInfo 抓下来存 Status
        try {
            if (methodLine != null && methodLine.contains("promoprod.task.listQuery")
                    && params != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"taskCenInfo\"\\s*:\\s*\"([^\"]+)\"").matcher(params);
                if (m.find()) {
                    io.github.aw1y2z.sesame.util.Status.markCapturedTaskCenInfo(m.group(1));
                }
            }
        } catch (Throwable ignored) {
        }
        // 跨通道去重统一在 Log.capture（方法+URL+参数哈希，MTOP/RPC 优先），这里不再自去重
        Log.capture(category, "记录\n时间: " + time
                + "\n方法: " + clip(methodLine)
                + "\n参数: " + clip(params)
                + "\n数据: " + clip(data) + "\n");
    }

    // ---------- OkHttp 原生 HTTP 全文 ----------
    private static void hookOkHttpCall(Class<?> clazz) {
        hookAllByName(clazz, "getResponseWithInterceptorChain", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    Object request = XHelpers.callMethod(p.thisObject, "request");
                    if (request == null) {
                        return;
                    }
                    String url = safe(XHelpers.callMethod(request, "url"));
                    if (!recordable(url)) {
                        return;
                    }
                    String method = safe(XHelpers.callMethod(request, "method"));
                    String body = peekRequestBody(XHelpers.callMethod(request, "body"));
                    Deque<String[]> q = pending.computeIfAbsent(url, k -> new ConcurrentLinkedDeque<>());
                    q.addLast(new String[]{String.valueOf(System.currentTimeMillis()),
                            "HTTP " + (method.isEmpty() ? "?" : method) + " " + url, body});
                    while (q.size() > 8) {
                        q.pollFirst();
                    }
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled() || p.getResult() == null) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    Object request = XHelpers.callMethod(p.thisObject, "request");
                    if (request == null) {
                        return;
                    }
                    String url = safe(XHelpers.callMethod(request, "url"));
                    if (!recordable(url)) {
                        return;
                    }
                    String resp = peekResponseBody(p.getResult());
                    Deque<String[]> q = pending.get(url);
                    String[] rec = q == null ? null : q.pollFirst();
                    writeRecord("原生HTTP",
                            rec != null ? rec[0] : String.valueOf(System.currentTimeMillis()),
                            rec != null ? rec[1] : "HTTP ? " + url,
                            rec != null ? rec[2] : "", resp);
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
    }

    private static String peekRequestBody(Object bodyObj) {
        if (bodyObj == null) {
            return "";
        }
        try {
            if (Boolean.TRUE.equals(XHelpers.callMethod(bodyObj, "isOneShot"))) {
                return "[oneShot body]";
            }
        } catch (Throwable ignored) {
        }
        try {
            Object len = XHelpers.callMethod(bodyObj, "contentLength");
            if (len instanceof Long && (Long) len > MAX_BODY) {
                return "[body len=" + len + "]";
            }
            ClassLoader cl = bodyObj.getClass().getClassLoader();
            Class<?> bufferCls = XHelpers.findClass("okio.Buffer", cl != null ? cl : sClassLoader);
            Object buffer = XHelpers.newInstance(bufferCls);
            XHelpers.callMethod(bodyObj, "writeTo", buffer);
            byte[] raw = (byte[]) XHelpers.callMethod(buffer, "readByteArray");
            return formatBytes(raw);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String peekResponseBody(Object response) {
        try {
            Object bodyObj = XHelpers.callMethod(response, "body");
            if (bodyObj == null) {
                return "";
            }
            String ct = safe(XHelpers.callMethod(bodyObj, "contentType")).toLowerCase(Locale.ROOT);
            if (ct.startsWith("image/") || ct.startsWith("audio/") || ct.startsWith("video/")
                    || ct.contains("font/") || ct.contains("wasm") || ct.contains("zip")
                    || ct.contains("octet-stream")) {
                return "[binary content-type=" + ct + "]";
            }
            Object peeked = XHelpers.callMethod(response, "peekBody", (long) MAX_BODY);
            if (peeked == null) {
                return "";
            }
            byte[] bytes = (byte[]) XHelpers.callMethod(peeked, "bytes");
            return formatBytes(bytes);
        } catch (Throwable t) {
            return "[peekErr:" + t.getMessage() + "]";
        }
    }

    // ---------- OkHttp WebSocket ----------
    private static void hookOkHttpWebSocket(Class<?> clazz) {
        hookAllByName(clazz, "newWebSocket", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    Object req = p.args != null && p.args.length > 0 ? p.args[0] : null;
                    Object listener = p.args != null && p.args.length > 1 ? p.args[1] : null;
                    Object ws = p.getResult();
                    String url = req != null ? safe(XHelpers.callMethod(req, "url")) : "";
                    if (!recordableWs(url) && !recordable(url)) {
                        return;
                    }
                    writeRecord("WebSocket", String.valueOf(System.currentTimeMillis()),
                            "WS_OPEN " + url, "", "");
                    if (ws != null) {
                        wsUrlMap.put(ws, url);
                        hookWsSend(ws.getClass());
                    }
                    if (listener != null) {
                        wsUrlMap.put(listener, url);
                        hookWsListener(listener.getClass());
                    }
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
    }

    private static void hookWsSend(Class<?> clazz) {
        if (!hookedKeys.add("WS_SEND:" + clazz.getName())) {
            return;
        }
        hookAllByName(clazz, "send", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()
                        || p.args == null || p.args.length == 0) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    String url = wsUrlMap.get(p.thisObject);
                    writeRecord("WebSocket", String.valueOf(System.currentTimeMillis()),
                            "WS_SEND " + (url == null ? "?" : url), wsPayload(p.args[0]), "");
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
    }

    private static void hookWsListener(Class<?> clazz) {
        if (!hookedKeys.add("WS_RECV:" + clazz.getName())) {
            return;
        }
        hookAllByName(clazz, "onMessage", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()
                        || p.args == null || p.args.length < 2) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    String url = wsUrlMap.get(p.args[0]);
                    if (url == null) {
                        url = wsUrlMap.get(p.thisObject);
                    }
                    writeRecord("WebSocket", String.valueOf(System.currentTimeMillis()),
                            "WS_RECV " + (url == null ? "?" : url), "", wsPayload(p.args[1]));
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
    }

    private static String wsPayload(Object obj) {
        if (obj == null) {
            return "";
        }
        if (obj instanceof String) {
            return clip((String) obj);
        }
        if (obj instanceof byte[]) {
            return formatBytes((byte[]) obj);
        }
        try {
            Object bytes = XHelpers.callMethod(obj, "toByteArray");
            if (bytes instanceof byte[]) {
                return formatBytes((byte[]) bytes);
            }
        } catch (Throwable ignored) {
        }
        return clip(String.valueOf(obj));
    }

    // ---------- Ariver WebSocket JSAPI ----------
    private static void hookAriverWs(Class<?> clazz, boolean extension) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers())
                    || !Modifier.isPublic(m.getModifiers())) {
                continue;
            }
            String mn = m.getName();
            String lower = mn.toLowerCase(Locale.ROOT);
            boolean hit = extension
                    ? (lower.contains("socket") || lower.contains("connect") || lower.contains("send"))
                    : (lower.contains("socket") || lower.contains("message")
                            || lower.contains("open") || lower.contains("recv"));
            if (!hit || !hookedKeys.add("M:" + clazz.getName() + "#" + mn)) {
                continue;
            }
            final String methodName = mn;
            hookAllByName(clazz, mn, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()) {
                        return;
                    }
                    IN_HOOK.set(Boolean.TRUE);
                    try {
                        String summary = summarize(p.args);
                        String url = firstUrl(summary);
                        String socketId = findSocketId(summary);
                        if (!url.isEmpty() && !socketId.isEmpty()) {
                            ariverSocketUrl.put(socketId, url);
                        } else if (url.isEmpty() && !socketId.isEmpty()) {
                            String mapped = ariverSocketUrl.get(socketId);
                            if (mapped != null) {
                                url = mapped;
                            }
                        }
                        if (!url.isEmpty() && !recordableWs(url) && !recordable(url)) {
                            return;
                        }
                        String target = !url.isEmpty() ? url
                                : (!socketId.isEmpty() ? "socketId=" + socketId : "");
                        writeRecord("WebSocket", String.valueOf(System.currentTimeMillis()),
                                "WS_ARIVER " + methodName + (target.isEmpty() ? "" : " " + target),
                                extension ? summary : "", extension ? "" : summary);
                    } catch (Throwable ignored) {
                    } finally {
                        IN_HOOK.remove();
                    }
                }
            });
        }
    }

    // ---------- HttpURLConnection Tee ----------
    private static void hookHuc(Class<?> clazz) {
        hookAllByName(clazz, "getOutputStream", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()) {
                    return;
                }
                Object res = p.getResult();
                if (!(res instanceof OutputStream) || res instanceof CapturingOutputStream
                        || !(p.thisObject instanceof HttpURLConnection)) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    HttpURLConnection conn = (HttpURLConnection) p.thisObject;
                    URL u = conn.getURL();
                    String url = u == null ? "" : u.toString();
                    if (!recordable(url) || Boolean.TRUE.equals(hucWrapped.put(conn, Boolean.TRUE))) {
                        return;
                    }
                    p.setResult(new CapturingOutputStream((OutputStream) res, conn));
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
        hookAllByName(clazz, "getInputStream", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()) {
                    return;
                }
                Object res = p.getResult();
                if (!(res instanceof InputStream) || res instanceof CapturingInputStream
                        || !(p.thisObject instanceof HttpURLConnection)) {
                    return;
                }
                IN_HOOK.set(Boolean.TRUE);
                try {
                    HttpURLConnection conn = (HttpURLConnection) p.thisObject;
                    URL u = conn.getURL();
                    String url = u == null ? "" : u.toString();
                    if (!recordable(url)) {
                        return;
                    }
                    String ct = conn.getContentType();
                    if (ct != null && (ct.startsWith("image/") || ct.contains("octet-stream"))) {
                        return;
                    }
                    String reqBody = hucReqBody.remove(conn);
                    String method = conn.getRequestMethod();
                    p.setResult(new CapturingInputStream((InputStream) res,
                            String.valueOf(System.currentTimeMillis()),
                            "HTTP " + (method == null ? "?" : method) + " " + url,
                            reqBody == null ? "" : reqBody));
                } catch (Throwable ignored) {
                } finally {
                    IN_HOOK.remove();
                }
            }
        });
    }

    private static final class CapturingOutputStream extends FilterOutputStream {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final Object conn;
        private boolean done = false;

        CapturingOutputStream(OutputStream out, Object conn) {
            super(out);
            this.conn = conn;
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            if (buffer.size() < MAX_BODY) {
                buffer.write(b);
            }
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            int remain = MAX_BODY - buffer.size();
            if (remain > 0 && len > 0) {
                buffer.write(b, off, Math.min(len, remain));
            }
        }

        @Override
        public void flush() throws IOException {
            out.flush();
            snapshot();
        }

        @Override
        public void close() throws IOException {
            try {
                snapshot();
            } finally {
                super.close();
            }
        }

        private void snapshot() {
            if (!done && buffer.size() > 0) {
                done = true;
                hucReqBody.put(conn, formatBytes(buffer.toByteArray()));
            }
        }
    }

    private static final class CapturingInputStream extends FilterInputStream {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final String time;
        private final String methodLine;
        private final String params;
        private boolean logged = false;

        CapturingInputStream(InputStream in, String time, String methodLine, String params) {
            super(in);
            this.time = time;
            this.methodLine = methodLine;
            this.params = params;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b == -1) {
                emit();
            } else if (buffer.size() < MAX_BODY) {
                buffer.write(b);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n == -1) {
                emit();
            } else if (n > 0) {
                int remain = MAX_BODY - buffer.size();
                if (remain > 0) {
                    buffer.write(b, off, Math.min(n, remain));
                }
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            try {
                emit();
            } finally {
                super.close();
            }
        }

        private void emit() {
            if (logged) {
                return;
            }
            logged = true;
            writeRecord("原生HTTP", time, methodLine, params, formatBytes(buffer.toByteArray()));
        }
    }

    // ---------- WebView H5 fetch/XHR/WS 全文 ----------
    private static void hookWebView(Class<?> clazz) {
        hookAllByName(clazz, "setWebViewClient", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject != null) seenWebViews.add(p.thisObject);
                if (p.args != null && p.args.length > 0 && p.args[0] != null) {
                    hookWebViewClient(p.args[0].getClass());
                }
            }
        });
        hookAllByName(clazz, "setWebChromeClient", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject != null) seenWebViews.add(p.thisObject);
                if (p.args != null && p.args.length > 0 && p.args[0] != null) {
                    hookChromeClient(p.args[0].getClass());
                }
            }
        });
        // 已打开/已设 client 的页面：loadUrl 时登记实例并补挂已设的 client 类，
        // 否则 setWebViewClient 在钩子装上之前调过，onPageFinished 注入永远等不到
        hookAllByName(clazz, "loadUrl", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject == null) return;
                seenWebViews.add(p.thisObject);
                try {
                    Object client = XHelpers.callMethod(p.thisObject, "getWebViewClient");
                    if (client != null) hookWebViewClient(client.getClass());
                } catch (Throwable ignored) {
                }
                try {
                    Object chrome = XHelpers.callMethod(p.thisObject, "getWebChromeClient");
                    if (chrome != null) hookChromeClient(chrome.getClass());
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 注入 JS 钩子并同步页面内开关标志；常驻注入、开关决定记不记 */
    private static void injectInto(Object webView) {
        if (webView == null) return;
        seenWebViews.add(webView);
        MAIN_HANDLER.post(() -> {
            try {
                XHelpers.callMethod(webView, "evaluateJavascript",
                        JS_NET_HOOK + ";window.__sesameCaptureOn=" + enabled() + ";", null);
            } catch (Throwable ignored) {
            }
        });
    }

    /**
     * 抓包开关变化时调用：给所有已见 WebView 补注入/同步开关标志，
     * 已打开的 H5 页不用刷新就能开始（或停止）记录。
     */
    public static void onCaptureSwitchChanged() {
        java.util.List<Object> snapshot;
        synchronized (seenWebViews) {
            snapshot = new ArrayList<>(seenWebViews);
        }
        for (Object webView : snapshot) injectInto(webView);
    }

    private static void hookWebViewClient(Class<?> clazz) {
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            if (hookedKeys.add("WVC:" + cur.getName())) {
                XC_MethodHook inject = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        // 常驻注入不看开关：页面打开时开关关着、之后再开，也能靠标志位开始记；
                        // 记不记由页面标志 + console 回传侧开关双重决定
                        if (p.args == null || p.args.length == 0 || p.args[0] == null) {
                            return;
                        }
                        injectInto(p.args[0]);
                    }
                };
                hookAllByName(cur, "onPageStarted", inject);
                hookAllByName(cur, "onPageFinished", inject);
            }
            cur = cur.getSuperclass();
        }
    }

    private static void hookChromeClient(Class<?> clazz) {
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            if (hookedKeys.add("WCC:" + cur.getName())) {
                hookAllByName(cur, "onConsoleMessage", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (!enabled() || p.args == null || p.args.length == 0 || p.args[0] == null) {
                            return;
                        }
                        try {
                            String msg = p.args[0] instanceof String
                                    ? (String) p.args[0]
                                    : safe(XHelpers.callMethod(p.args[0], "message"));
                            if (!msg.startsWith("__SESAME_NET__")) {
                                return;
                            }
                            JSONObject jo = new JSONObject(msg.substring("__SESAME_NET__".length()));
                            String type = jo.optString("t", "JS_NET");
                            String url = jo.optString("u", "");
                            String category = type.contains("WS") ? "WebSocket" : "H5页面";
                            writeRecord(category, String.valueOf(System.currentTimeMillis()),
                                    type + " " + jo.optString("m", "") + " " + url,
                                    jo.optString("q", ""), jo.optString("r", ""));
                            p.setResult(true);
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
            cur = cur.getSuperclass();
        }
    }

    // ---------- MTOP 支付宝自身流量（Xu MtopBuilder 实证挂点） ----------
    private static void hookMtopBuilder(Class<?> clazz) {
        for (Method m : clazz.getDeclaredMethods()) {
            String n = m.getName();
            if (!n.startsWith("syncRequest") && !n.startsWith("asyncRequest")) {
                continue;
            }
            try {
                m.setAccessible(true);
                addUnhook(XHelpers.hookMember(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (Boolean.TRUE.equals(IN_HOOK.get()) || !enabled()) {
                            return;
                        }
                        IN_HOOK.set(Boolean.TRUE);
                        try {
                            Object builder = p.thisObject;
                            Object req = null;
                            try { req = XHelpers.callMethod(builder, "getRequest"); } catch (Throwable ignored) {}
                            String api = req == null ? "" : tryStr(req, "getApiName");
                            String ver = req == null ? "" : tryStr(req, "getVersion");
                            String data = req == null ? "" : tryStr(req, "getData", "getDataText");
                            if (data.isEmpty()) data = tryStr(builder, "getData");
                            if (api.isEmpty() && data.isEmpty()) return;
                            String host = tryStr(builder, "getCustomHost", "getCustomDomain");
                            String ttid = tryStr(builder, "getTtid");
                            String resp = "";
                            Object result = p.getResult();
                            if (result != null) {
                                String retCode = tryStr(result, "getRetCode");
                                if (!retCode.isEmpty()) {
                                    resp = "retCode=" + retCode + " retMsg=" + tryStr(result, "getRetMsg")
                                            + " " + tryStr(result, "getDataJsonObject");
                                }
                            }
                            writeRecord("MTOP", String.valueOf(System.currentTimeMillis()),
                                    "MTOP " + api + " v" + ver
                                            + (host.isEmpty() ? "" : " host=" + host)
                                            + (ttid.isEmpty() ? "" : " ttid=" + ttid),
                                    data, resp);
                        } catch (Throwable ignored) {
                        } finally {
                            IN_HOOK.remove();
                        }
                    }
                }));
            } catch (Throwable ignored) {
            }
        }
    }

    private static String tryStr(Object obj, String... getters) {
        for (String g : getters) {
            try {
                Object v = XHelpers.callMethod(obj, g);
                if (v != null && !String.valueOf(v).isEmpty()) return String.valueOf(v);
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    // ---------- 工具 ----------
    private static int hookAllByName(Class<?> clazz, String name, XC_MethodHook callback) {
        int count = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.isSynthetic() || m.isBridge()) {
                continue;
            }
            try {
                m.setAccessible(true);
                addUnhook(XHelpers.hookMember(m, callback));
                count++;
            } catch (Throwable ignored) {
            }
        }
        return count;
    }

    private static void addUnhook(XC_MethodHook.Unhook unhook) {
        if (unhook != null) {
            sUnhooks.add(unhook);
        }
    }

    private static String safe(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String clip(String s) {
        if (s == null) {
            return "";
        }
        String out = s.replaceAll("\\r?\\n", " ");
        return out.length() > MAX_LOG_LEN
                ? out.substring(0, MAX_LOG_LEN) + "...(truncated)" : out;
    }

    private static String formatBytes(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        int printable = 0;
        for (byte b : raw) {
            int v = b & 0xFF;
            if (v == 9 || v == 10 || v == 13 || (v >= 32 && v < 127) || v >= 128) {
                printable++;
            }
        }
        if (printable * 100 / raw.length < 85) {
            return "[binary len=" + raw.length + "]";
        }
        return clip(new String(raw, StandardCharsets.UTF_8));
    }

    private static String summarize(Object[] args) {
        if (args == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Object a : args) {
            if (a == null) {
                continue;
            }
            String s = a instanceof byte[] ? formatBytes((byte[]) a) : String.valueOf(a);
            if (s.length() > 4000) {
                s = s.substring(0, 4000);
            }
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(s);
            if (sb.length() > 20000) {
                break;
            }
        }
        return clip(sb.toString());
    }

    private static final Pattern URL_PATTERN =
            Pattern.compile("(wss?|https?)://[^\\s\"'\\\\]+");

    private static String firstUrl(String text) {
        if (text == null) {
            return "";
        }
        Matcher m = URL_PATTERN.matcher(text);
        return m.find() ? m.group() : "";
    }

    private static String findSocketId(String text) {
        if (text == null) {
            return "";
        }
        Matcher m = Pattern.compile("socketId[\"']?\\s*[:=]\\s*[\"']?([A-Za-z0-9_-]+)").matcher(text);
        return m.find() ? m.group(1) : "";
    }
}
