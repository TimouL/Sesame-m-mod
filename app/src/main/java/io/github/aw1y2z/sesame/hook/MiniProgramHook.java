package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.data.AppConfig;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 小程序网络抓包（游戏等小程序数据），移植自上游 1.8.9.1。
 *
 * <p>小程序插件 dex 中的网络类延迟加载，故同时 hook 直接类与 {@code ClassLoader.loadClass}。
 * 只读记录，不修改请求参数与响应内容；开关沿用日志页的「抓包记录」({@code AppConfig.enableDebugLog})，
 * 与 RPC 抓包共用同一开关，可随开关即时装卸。
 */
public final class MiniProgramHook {

    private MiniProgramHook() {
    }

    private static final String MINI_RESP_CLASS =
            "com.alipay.android.phone.event.ariver.network.HttpRequestResponseTrigger";
    private static final String ASYNC_REQUEST_HANDLER_CLASS =
            "com.alipay.android.phone.wallet.aompnetwork.request.AsyncRequestHandler";
    // 小程序 my.request 真实入口（照 gr MiniProgramCaptureHook 实证清单，2027-01-02：
    // AsyncRequestHandler 在奇幻果园路径不触发，请求体一直配不上）
    private static final String[] NETWORK_BRIDGE_CLASSES = {
            "com.alibaba.ariver.commonability.network.jsapi.NetworkBridgeExtension",
            "com.alibaba.ariver.jsapi.network.NetworkBridgeExtension",
            // 候选全挂再排除（照 gr 实证清单，2027-01-02 请求入口未触发）
            "com.alibaba.xriver.android.proxy.CRVNetworkProxy",
            "com.alibaba.xriver.android.proxy.CRVRequestProxy",
            "com.alipay.mobile.nebulacore.plugin.H5HttpPlugin",
            "com.alipay.mobile.common.transport.h5.H5NetworkManager",
            "com.alipay.mobile.common.transport.http.HttpManager",
            "com.alipay.mobile.common.transport.http.HttpUrlRequest",
            "com.alipay.mobile.common.transport.http.HttpWorker",
            "com.alibaba.ariver.kernel.common.network.http.RVHttpRequest$Builder",
            "com.alibaba.ariver.kernel.common.network.http.RVHttpRequest",
            "com.alibaba.ariver.engine.common.bridge.dispatch.BridgeDispatcher",
            "com.alipay.mobile.nebulax.engine.api.network.AlipayNetwork",
            "com.alipay.mobile.nebulax.engine.api.network.AlipayRequest",
            // 2027-01-02 响应调用栈定位：CRVRequestProxy.handleResponse 经 ExtensionInvoker 分发
            "com.alibaba.ariver.kernel.api.invoke.ExtensionInvoker",
            "com.alibaba.ariver.kernel.api.invoke.InvocationHandlerWrapper"
    };

    /** 单条日志最大长度，防止走子记录等超长内容刷爆日志 */
    private static final int MAX_LOG_LEN = 20000;

    /** 非业务域名：日志埋点/监控/小程序包静态资源 CDN，命中即不记录 */
    private static final String[] MINI_HOST_BLACKLIST = {
            "hybrid.alipay-eco.com", "xxl-log", "mmstat", "amdc.", "arms",
            "alicdn.com", "tbcdn.cn", "alipayobjects.com", "gtimg.cn"
    };

    /** 静态资源后缀（按 ? 之前的路径判断）：命中即不记录 */
    private static final String[] MINI_STATIC_SUFFIX = {
            ".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico",
            ".svg", ".woff", ".woff2", ".ttf", ".html", ".htm", ".mp4", ".mp3",
            // .json 不过滤：不少游戏业务接口就以 .json 结尾，滤掉等于抓不到（2026-12-15 收窄）
            // 游戏引擎资源：Unity/白鹭的 AssetBundle、贴图清单、骨骼动画等，实测占抓包量 90%+
            ".txt", ".ab", ".dat", ".bin", ".bytes", ".atlas", ".skel", ".plist", ".prefab", ".asset"
    };

    /** 游戏资源目录：命中即不记录（CDN 路径里 Assets/ab 包占绝大多数） */
    private static final String[] MINI_STATIC_PATH = {
            "/assets/", "/res/", "/static/", "/textures/", "/audio/"
    };

    /** 已 hook 过的类名（跨 loadClass 多次回调去重） */
    private static final Set<String> deferredHookedClasses =
            Collections.synchronizedSet(new HashSet<String>());

    /** 已暂存未配对请求：精确 URL -> {时间, 方法行, 请求体}（LRU 上限，防止无响应请求堆积） */
    private static final Map<String, String[]> pendingMiniRequests =
            Collections.synchronizedMap(new LinkedHashMap<String, String[]>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String[]> eldest) {
                    return size() > 128;
                }
            });

    /** 各类实例字段缓存（含父类链），避免网络热路径重复反射 */
    private static final Map<Class<?>, List<Field>> modelFieldsCache = new ConcurrentHashMap<>();

    private static final java.util.concurrent.atomic.AtomicInteger diagCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger respDiagCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger reqDiagCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicBoolean crvInstalled =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static volatile boolean deferredInstalled = false;
    private static volatile ClassLoader sClassLoader = null;
    private static volatile String sProcessName = "";

    /** 已安装的 unhook 句柄，便于「抓包记录」关闭时卸载 */
    private static final List<XC_MethodHook.Unhook> sUnhooks =
            Collections.synchronizedList(new ArrayList<XC_MethodHook.Unhook>());

    /**
     * 安装小程序抓包 hook。由 {@code ApplicationHook} 在宿主进程 attach 后调用。
     * 开关沿用日志页的「抓包记录」，未开启时直接返回。
     */
    public static synchronized void install(ClassLoader classLoader, String processName) {
        sClassLoader = classLoader;
        sProcessName = processName == null ? "" : processName;
        // 常驻钩子（2026-12-15）：开关决定记不记，开启立即生效
        tryHookMiniNetworkClass(MINI_RESP_CLASS);
        tryHookMiniNetworkClass(ASYNC_REQUEST_HANDLER_CLASS);
        for (String cls : NETWORK_BRIDGE_CLASSES) {
            tryHookMiniNetworkClass(cls);
        }
        installDeferredNetworkHook();
        startPollingInstall();
    }

    private static volatile boolean pollingStarted = false;

    /** 插件 dex 类 loadClass 监听抓不到（defineClass），轮询补装直到全挂上或 10 分钟 */
    private static synchronized void startPollingInstall() {
        if (pollingStarted) {
            return;
        }
        pollingStarted = true;
        Thread t = new Thread(() -> {
            for (int i = 0; i < 120; i++) {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    return;
                }
                boolean all = deferredHookedClasses.contains(MINI_RESP_CLASS)
                        && deferredHookedClasses.contains(ASYNC_REQUEST_HANDLER_CLASS);
                for (String cls : NETWORK_BRIDGE_CLASSES) {
                    if (!deferredHookedClasses.contains(cls)) {
                        all = false;
                        tryHookMiniNetworkClass(cls);
                    }
                }
                if (!deferredHookedClasses.contains(MINI_RESP_CLASS)) {
                    tryHookMiniNetworkClass(MINI_RESP_CLASS);
                }
                if (!deferredHookedClasses.contains(ASYNC_REQUEST_HANDLER_CLASS)) {
                    tryHookMiniNetworkClass(ASYNC_REQUEST_HANDLER_CLASS);
                }
                if (all) {
                    return;
                }
            }
        }, "Sesame-MiniHookPoll");
        t.setDaemon(true);
        t.start();
    }

    /** 常驻钩子是否真装上：延迟监听装上即算（目标类加载时补挂），供心跳如实上报 */
    public static boolean isInstalled() {
        return deferredInstalled || !sUnhooks.isEmpty();
    }

    /** 卸载已安装的 hook；「抓包记录」关闭时调用 */
    public static synchronized void uninstall() {
        synchronized (sUnhooks) {
            for (XC_MethodHook.Unhook unhook : sUnhooks) {
                try {
                    unhook.unhook();
                } catch (Throwable ignored) {
                }
            }
            sUnhooks.clear();
        }
        deferredHookedClasses.clear();
        deferredInstalled = false;
    }

    private static void tryHookMiniNetworkClass(String className) {
        if (deferredHookedClasses.contains(className)) {
            return;
        }
        try {
            Class<?> clazz = XHelpers.findClassIfExists(className, sClassLoader);
            if (clazz != null) {
                hookMiniNetworkClass(clazz);
            }
        } catch (Throwable ignored) {
            // 类尚未加载，交给 loadClass 延迟监听
        }
    }

    /** 请求暂存：域名白名单过滤后按精确 URL 保存，等待 onHandleResponse 配对（只读，不修改原请求） */
    private static void pendingMiniRequest(String url, String method, String data) {
        if (url == null || url.length() == 0 || !isGameApi(url)) {
            return;
        }
        String body = "";
        if (data != null && data.length() > 0) {
            body = data;
            // rantu 走 application/x-www-form-urlencoded：data=<urlencoded JSON>；
            // gamesapi2 等接口直接是裸 JSON，不能 URLDecoder 解码（'+' 会被误转为空格）
            if (body.startsWith("data=")) {
                body = body.substring(5);
                try {
                    body = URLDecoder.decode(body, "UTF-8");
                } catch (Throwable ignored) {
                }
            }
            String decoded = decodeBase64Json(body);
            if (decoded != null) {
                body = clip(deepPrettyJson(decoded) + " |请求体原文:" + body);
            } else {
                body = clip(deepPrettyJson(body));
            }
        }
        // timestamp+sign 使每次请求的完整 URL 唯一，天然可作为请求/响应配对键
        pendingMiniRequests.put(url, new String[]{
                String.valueOf(System.currentTimeMillis()),
                "MINI " + (method == null || method.length() == 0 ? "?" : method) + " " + url,
                body
        });
    }

    /** 记录小程序响应：与暂存请求按 URL 配对，按 时间/方法/参数/数据 单条输出，只保留游戏业务接口 */
    private static void logMiniResponse(Object[] args, Object thisObject) {
        if (!miniDebugEnabled() || args == null || args.length < 2 || args[0] == null) {
            return;
        }
        String url = args[0].toString();
        if (!isGameApi(url)) {
            return;
        }
        ClassLoader respLoader = thisObject != null ? thisObject.getClass().getClassLoader() : sClassLoader;
        ensureAsyncRequestHook(respLoader);
        // 枚举类加载器已加载类，找插件网络类（loadClass/findClass 监听可能已错过）
        try {
            java.util.Set<ClassLoader> loaders = Collections.newSetFromMap(new IdentityHashMap<ClassLoader, Boolean>());
            loaders.add(respLoader);
            loaders.add(sClassLoader);
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                try {
                    if (t.getContextClassLoader() != null) loaders.add(t.getContextClassLoader());
                } catch (Throwable ignored) {
                }
            }
            for (ClassLoader start : loaders) {
            ClassLoader cl = start;
            while (cl != null) {
                try {
                    Field cf = ClassLoader.class.getDeclaredField("classes");
                    cf.setAccessible(true);
                    java.util.Vector<?> loaded = (java.util.Vector<?>) cf.get(cl);
                    if (loaded != null) {
                        for (Object o : loaded.toArray()) {
                            if (o instanceof Class) {
                                hookMiniNetworkClass((Class<?>) o);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                cl = cl.getParent();
            }
            }
        } catch (Throwable ignored) {
        }
        // CRV 类单独无条件试挂（不受诊断计数限制）
        try {
            Class<?> crv = Class.forName(
                    "com.alibaba.xriver.android.proxy.CRVRequestProxy", false, respLoader);
            hookMiniNetworkClass(crv);
        } catch (Throwable ignored) {
        }
        for (String cls : NETWORK_BRIDGE_CLASSES) {
            if (!deferredHookedClasses.contains(cls)) {
                ClassLoader cl = respLoader;
                while (cl != null && !deferredHookedClasses.contains(cls)) {
                    try {
                        Class<?> clazz = Class.forName(cls, false, cl);
                        hookMiniNetworkClass(clazz);
                    } catch (Throwable ignored) {
                    }
                    cl = cl.getParent();
                }
            }
        }
        String body = args[1] != null ? clip(deepPrettyJson(args[1].toString())) : "";
        String[] record = pendingMiniRequests.remove(url);
        if (record == null) {
            // 请求模型里的 URL 可能还没拼 time/sn 等参数，与响应 URL 不完全一致：
            // 按 host+path 前缀配对最近一条暂存（2027-01-02 奇幻果园参数栏空）
            synchronized (pendingMiniRequests) {
                String bestKey = null;
                for (String key : pendingMiniRequests.keySet()) {
                    if (url.startsWith(key) || key.startsWith(url)
                            || sameHostPath(key, url)) {
                        bestKey = key;
                    }
                }
                if (bestKey != null) {
                    record = pendingMiniRequests.remove(bestKey);
                }
            }
        }
        String time;
        String methodLine;
        String params;
        if (record != null) {
            time = record[0];
            methodLine = record[1];
            params = record[2];
        } else {
            // 请求先于 hook 安装等情况下没有暂存，仍单独记录响应
            time = String.valueOf(System.currentTimeMillis());
            methodLine = "MINI ? " + url;
            params = "";
        }
        Log.capture("小程序HTTP", "记录\n时间: " + time + "\n方法: " + methodLine + "\n参数: " + params + "\n数据: " + body + "\n");
        if ((url.contains("jinzewenhua") || url.contains("wozhangwan"))
                && respDiagCount.incrementAndGet() <= 30) {
            List<String> strings = new ArrayList<>();
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
            if (thisObject != null) collectStrings(thisObject, visited, strings);
            StringBuilder shapes = new StringBuilder();
            for (String str : strings) {
                if (shapes.length() > 800) break;
                if (shapes.length() > 0) shapes.append(" | ");
                shapes.append(str.length()).append(":")
                        .append(str.substring(0, Math.min(24, str.length()))
                                .replaceAll("\\s+", " "));
            }
            StringBuilder stack = new StringBuilder();
            for (StackTraceElement e : new Throwable().getStackTrace()) {
                if (stack.length() > 3000) break;
                stack.append(e.getClassName()).append(".").append(e.getMethodName()).append(" <- ");
            }
            StringBuilder loadersInfo = new StringBuilder();
            try {
                ClassLoader cl = respLoader;
                while (cl != null) {
                    loadersInfo.append(cl.getClass().getSimpleName()).append(":");
                    try {
                        Class<?> crv = Class.forName(
                                "com.alibaba.xriver.android.proxy.CRVRequestProxy", false, cl);
                        loadersInfo.append("CRV=").append(crv.getClassLoader() == cl).append(";");
                        hookMiniNetworkClass(crv);
                    } catch (Throwable t) {
                        loadersInfo.append("CRVERR=").append(t.getClass().getSimpleName()).append(";");
                    }
                    try {
                        Field cf = ClassLoader.class.getDeclaredField("classes");
                        cf.setAccessible(true);
                        java.util.Vector<?> loaded = (java.util.Vector<?>) cf.get(cl);
                        loadersInfo.append(loaded == null ? -1 : loaded.size());
                    } catch (Throwable t) {
                        loadersInfo.append("ERR").append(t.getClass().getSimpleName());
                    }
                    loadersInfo.append(" <- ");
                    cl = cl.getParent();
                }
            } catch (Throwable ignored) {
            }
            Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                    + "\n方法: MINI-RESP-DIAG loaders=" + loadersInfo + " stack=" + stack + " this="
                    + (thisObject == null ? "null" : thisObject.getClass().getName())
                    + " argTypes=" + (args.length > 0 && args[0] != null ? args[0].getClass().getSimpleName() : "?")
                    + "," + (args.length > 1 && args[1] != null ? args[1].getClass().getSimpleName() : "?")
                    + " strings=" + strings.size() + " 进程=" + sProcessName
                    + "\n参数: " + shapes + "\n数据: \n");
        }
    }

    /**
     * 响应首包到达时兜底补装 AsyncRequestHandler hook（正常情况下类加载时已在
     * hookMiniNetworkClass 中装好；此处防止 loadClass 监听漏回调）。
     */
    private static void ensureAsyncRequestHook(ClassLoader loader) {
        if (deferredHookedClasses.contains(ASYNC_REQUEST_HANDLER_CLASS)) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(ASYNC_REQUEST_HANDLER_CLASS, false, loader);
            if (!deferredHookedClasses.add(ASYNC_REQUEST_HANDLER_CLASS)) {
                return;
            }
            installAsyncRequestHookOnClass(clazz);
        } catch (Throwable ignored) {
            // 类尚未加载：loadClass 监听命中后会安装，这里不打日志避免噪音
        }
    }

    /**
     * 定点 hook 真实请求入口（由响应调用栈与方法清单确认）：
     * AsyncRequestHandler.processAsyncRequest(ApiContext,App,Page,RequestModel,ParamsModel,...,String,...)
     * paramsJson 在到达此处前已被拆进 RequestModel/ParamsModel 的字段，故递归收集模型中的字符串。
     */
    private static void installAsyncRequestHookOnClass(Class<?> clazz) {
        hookAllMethodsByName(clazz, "processAsyncRequest", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    logRequestFromModels(p.args);
                } catch (Throwable ignored) {
                }
            }
        });
        if (miniDebugEnabled()) {
            Log.debug("小程序抓包hook已安装: AsyncRequestHandler.processAsyncRequest 进程=" + sProcessName);
        }
    }

    /** 候选类全方法挂（2027-01-02：NetworkBridgeExtension 公开声明方法为空，
     *  真入口在父类或非公开方法；提取层按游戏 URL 过滤，无关调用直接返回） */
    private static void installNetworkBridgeHookOnClass(Class<?> clazz) {
        java.util.Set<String> names = new java.util.HashSet<>();
        int hooked = 0;
        Class<?> cur = clazz;
        int guard = 0;
        while (cur != null && cur != Object.class && guard++ < 8) {
            java.util.Set<String> levelNames = new java.util.HashSet<>();
            for (Method m : cur.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers())) {
                    continue;
                }
                levelNames.add(m.getName());
            }
            final Class<?> level = cur;
            for (String name : levelNames) {
                names.add(level.getSimpleName() + "." + name);
                hooked += hookAllMethodsByName(level, name, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            logRequestFromModels(combine(p), level.getSimpleName() + "." + name);
                        } catch (Throwable ignored) {
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            // HttpUrlRequest.getReqData 等返回值才是请求体
                            if (p.getResult() instanceof String
                                    || p.getResult() instanceof byte[]) {
                                logRequestFromModels(combine(p),
                                        level.getSimpleName() + "." + name + "->ret");
                            }
                        } catch (Throwable ignored) {
                        }
                    }

                    private Object[] combine(MethodHookParam p) {
                        java.util.List<Object> all = new java.util.ArrayList<>();
                        if (p.thisObject != null) all.add(p.thisObject);
                        if (p.args != null) {
                            for (Object a : p.args) all.add(a);
                        }
                        try {
                            Object r = p.getResult();
                            if (r != null) all.add(r);
                        } catch (Throwable ignored) {
                        }
                        return all.toArray();
                    }
                });
            }
            cur = cur.getSuperclass();
        }
        Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                + "\n方法: MINI-HOOK " + clazz.getName() + " 方法=" + names
                + " hooked=" + hooked + " 进程=" + sProcessName
                + "\n参数: \n数据: \n");
    }

    /** 从 processAsyncRequest 的模型参数中提取游戏请求（先找完整 paramsJson，再按 url/body 拼装） */
    private static void logRequestFromModels(Object[] args) {
        logRequestFromModels(args, "AsyncRequestHandler");
    }

    private static void logRequestFromModels(Object[] args, String source) {
        if (!miniDebugEnabled() || args == null) {
            return;
        }
        List<String> strings = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        // AlipayRequest 对象图巨大，全量收集会先爆预算；只收浅层字符串字段 + 第二参数
        if (source.startsWith("CRVRequestProxy.")) {
            // CRVPage/CRVApp 对象图巨大，只收 JSONObject/String 参数（paramsJson 在其中）
            for (Object arg : args) {
                if (arg instanceof JSONObject || arg instanceof JSONArray
                        || arg instanceof String || arg instanceof byte[]
                        || arg instanceof Map) {
                    collectStrings(arg, visited, strings);
                }
            }
        } else if (source.startsWith("AlipayRequest.") && args.length > 0 && args[0] != null) {
            for (Field f : modelFieldsCache.computeIfAbsent(args[0].getClass(),
                    MiniProgramHook::resolveInstanceFields)) {
                try {
                    Object v = f.get(args[0]);
                    if (v instanceof String || v instanceof byte[]
                            || v instanceof JSONObject || v instanceof JSONArray
                            || v instanceof Map) {
                        collectStrings(v, visited, strings);
                    }
                } catch (Throwable ignored) {
                }
            }
            for (int i = 1; i < args.length; i++) {
                collectStrings(args[i], visited, strings);
            }
        } else {
            for (Object arg : args) {
                collectStrings(arg, visited, strings);
                if (strings.size() > 256) {
                    break;
                }
            }
        }
        // 1) 模型里若仍保留完整 paramsJson
        for (String s : strings) {
            if (s.length() >= 8 && s.indexOf('"') >= 0) {
                try {
                    JSONObject jo = new JSONObject(s);
                    String u = jo.optString("url");
                    if (u.length() > 0 && isGameApi(u)) {
                        Object dataObj = jo.opt("data");
                        pendingMiniRequest(u, jo.optString("method", "GET"),
                                dataObj == null ? "" : dataObj.toString());
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        // 2) url 与 body 被拆成独立字段：模型里可能有多个 URL（referer/广告配置等），
        //    给所有候选 URL 登记同一份暂存，响应回来时精确 URL 自然命中真实请求
        String method = null;
        for (String s : strings) {
            if ("GET".equals(s) || "POST".equals(s) || "PUT".equals(s) || "DELETE".equals(s)) {
                method = s;
                break;
            }
        }
        String body = null;
        for (String s : strings) {
            if (s.startsWith("data=")) {
                body = s;
                break;
            }
        }
        if (body == null) {
            // 奇幻果园等 japi 请求体是 base64(JSON)；优先于裸 JSON，
            // 否则会把回调里的响应 JSON 当请求体（2027-01-02 实测）
            for (String s : strings) {
                if (s.length() >= 16 && decodeBase64Json(s) != null
                        && (body == null || s.length() > body.length())) {
                    body = s;
                }
            }
        }
        if (body == null) {
            for (String s : strings) {
                if (s.startsWith("{") && s.length() > 16 && s.length() < 4096
                        && (body == null || s.length() > body.length())) {
                    body = s;
                }
            }
        }
        Set<String> candidates = new LinkedHashSet<>();
        for (String s : strings) {
            if (s.startsWith("http") && isGameApi(s)) {
                candidates.add(s.trim());
                if (candidates.size() >= 3) {
                    break;
                }
            }
        }
        for (String url : candidates) {
            pendingMiniRequest(url, method, body);
        }
        // 请求与响应可能不在同一进程（请求 :lite、响应主进程），暂存配对跨进程失效：
        // 请求侧直接落一条带参数的记录，响应记录照常单独出（2027-01-02）
        for (String url : candidates) {
            String[] rec = pendingMiniRequests.get(url);
            if (rec != null && rec[2] != null && !rec[2].isEmpty()) {
                Log.capture("小程序HTTP", "记录\n时间: " + rec[0]
                        + "\n方法: " + rec[1] + "\n参数: " + rec[2] + "\n数据: \n");
            }
        }
        boolean reqDiag = source.startsWith("CRVRequestProxy.")
                || source.contains("AlipayRequest.sendRequest")
                || source.contains("AlipayRequest.asyncRequest")
                || source.contains("AlipayRequest.handleAppxRequest");
        if ((reqDiag && reqDiagCount.incrementAndGet() <= 60)
                || (!candidates.isEmpty() && diagCount.incrementAndGet() <= 60)) {
            StringBuilder types = new StringBuilder();
            for (Object a : args) {
                if (types.length() > 0) types.append(",");
                types.append(a == null ? "null" : a.getClass().getSimpleName());
            }
            StringBuilder shapes = new StringBuilder();
            for (String str : strings) {
                if (shapes.length() > 600) break;
                if (shapes.length() > 0) shapes.append(" | ");
                shapes.append(str.length()).append(":")
                        .append(str.substring(0, Math.min(24, str.length()))
                                .replaceAll("\\s+", " "));
            }
            Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                    + "\n方法: MINI-DIAG " + source + " strings=" + strings.size()
                    + " candidates=" + candidates.size()
                    + " bodyLen=" + (body == null ? -1 : body.length())
                    + " method=" + method + " 进程=" + sProcessName
                    + " argTypes=" + types
                    + "\n参数: " + shapes + "\n数据: \n");
        }
    }

    /**
     * 递归收集对象图中的 String：字段读取含父类链，com.alipay 模型对象继续下钻，
     * Map/Collection 取元素，深度与对象数双重上限，只读。
     */
    // 不写死层数：对象图预算封顶（visited 512 / strings 256），防环防爆
    private static void collectStrings(Object obj, Set<Object> visited, List<String> out) {
        if (obj == null || visited.size() > 512 || out.size() > 256) {
            return;
        }
        if (obj instanceof byte[]) {
            try {
                String s = new String((byte[]) obj, java.nio.charset.StandardCharsets.UTF_8);
                if (s.length() > 0) {
                    out.add(s);
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        if (obj instanceof String) {
            String s = (String) obj;
            if (s.length() > 0) {
                out.add(s);
            }
            return;
        }
        if (obj instanceof JSONObject || obj instanceof JSONArray) {
            if (!visited.add(obj)) {
                return;
            }
            out.add(obj.toString());
            try {
                if (obj instanceof JSONObject) {
                    JSONArray names = ((JSONObject) obj).names();
                    if (names != null) {
                        for (int i = 0; i < names.length(); i++) {
                            collectStrings(((JSONObject) obj).opt(names.optString(i)), visited, out);
                        }
                    }
                } else {
                    JSONArray arr = (JSONArray) obj;
                    for (int i = 0; i < arr.length(); i++) {
                        collectStrings(arr.opt(i), visited, out);
                    }
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        Class<?> c = obj.getClass();
        if (c.isPrimitive() || c.isArray() || obj instanceof Number || obj instanceof Boolean
                || obj instanceof Character || obj instanceof Enum) {
            return;
        }
        if (obj instanceof Map) {
            if (!visited.add(obj)) {
                return;
            }
            for (Object v : ((Map<?, ?>) obj).values()) {
                collectStrings(v, visited, out);
            }
            return;
        }
        if (obj instanceof Collection) {
            if (!visited.add(obj)) {
                return;
            }
            for (Object v : (Collection<?>) obj) {
                collectStrings(v, visited, out);
            }
            return;
        }
        if (!(c.getName().startsWith("com.alipay") || c.getName().startsWith("com.alibaba"))
                || !visited.add(obj)) {
            return;
        }
        for (Field f : modelFieldsCache.computeIfAbsent(c, MiniProgramHook::resolveInstanceFields)) {
            try {
                collectStrings(f.get(obj), visited, out);
            } catch (Throwable ignored) {
            }
        }
    }

    private static List<Field> resolveInstanceFields(Class<?> clazz) {
        List<Field> list = new ArrayList<>();
        Class<?> cur = clazz;
        int guard = 0;
        while (cur != null && cur != Object.class && guard++ < 6) {
            for (Field fld : cur.getDeclaredFields()) {
                int mods = fld.getModifiers();
                if (Modifier.isStatic(mods)) {
                    continue;
                }
                Class<?> t = fld.getType();
                if (t == String.class || t == byte[].class || t.getName().startsWith("com.alipay")
                        || t.getName().startsWith("com.alibaba")
                        || t == JSONObject.class || t == JSONArray.class
                        || Map.class.isAssignableFrom(t) || Collection.class.isAssignableFrom(t)) {
                    try {
                        fld.setAccessible(true);
                        list.add(fld);
                    } catch (Throwable ignored) {
                    }
                }
            }
            cur = cur.getSuperclass();
        }
        return list;
    }

    /**
     * 是否记录该小程序请求：抓包开关打开期间默认记录全部小程序 API 请求，
     * 仅排除埋点/日志/监控域名和静态资源，避免白名单域名导致其他游戏抓不到。
     * 包内可见：H5CaptureHook 复用同一套过滤（埋点/监控/CDN 与静态资源不记）。
     */
    private static boolean sameHostPath(String a, String b) {
        try {
            java.net.URL ua = new java.net.URL(a);
            java.net.URL ub = new java.net.URL(b);
            return ua.getHost().equalsIgnoreCase(ub.getHost())
                    && ua.getPath().equals(ub.getPath());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 取 URL 的 host（小写、无端口）；过滤只对 host 判定，不误伤路径/参数里带黑名单字样的业务接口 */
    static String hostOf(String lowerUrl) {
        if (lowerUrl == null) return "";
        int start = lowerUrl.indexOf("://");
        if (start < 0) return "";
        String rest = lowerUrl.substring(start + 3);
        int end = rest.length();
        for (char c : new char[]{'/', ':', '?', '#'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        return rest.substring(0, end);
    }

    private static boolean hostBlacklisted(String host) {
        for (String entry : MINI_HOST_BLACKLIST) {
            if (entry.contains(".") && !entry.endsWith(".")) {
                // 完整域名：只认本域与子域
                if (host.equals(entry) || host.endsWith("." + entry)) return true;
            } else if (host.contains(entry)) {
                // mmstat/amdc./arms/xxl-log 这类片段：只在 host 里找
                return true;
            }
        }
        return false;
    }

    static boolean isGameApi(String url) {
        if (url == null || url.length() < 8) {
            return false;
        }
        String lower = url.toLowerCase();
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        if (hostBlacklisted(hostOf(lower))) {
            return false;
        }
        int query = lower.indexOf('?');
        String path = query >= 0 ? lower.substring(0, query) : lower;
        int slash = path.indexOf('/', 8);
        if (slash >= 0) {
            path = path.substring(slash);
        }
        for (String suffix : MINI_STATIC_SUFFIX) {
            if (path.endsWith(suffix)) {
                return false;
            }
        }
        for (String dir : MINI_STATIC_PATH) {
            if (path.contains(dir)) {
                return false;
            }
        }
        return true;
    }

    /** 把 JSON 中嵌套转义的 JSON 字符串逐层展开为单行紧凑形式；非 JSON 原样返回并折掉换行 */
    private static String deepPrettyJson(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        try {
            Object parsed;
            if (s.startsWith("{")) {
                parsed = deepParseJson(new JSONObject(s));
            } else if (s.startsWith("[")) {
                parsed = deepParseJson(new JSONArray(s));
            } else {
                return raw.replaceAll("\\r?\\n", " ");
            }
            // toString() 为单行紧凑输出，保证每条日志只占一行
            String out = (parsed instanceof JSONObject)
                    ? ((JSONObject) parsed).toString()
                    : ((JSONArray) parsed).toString();
            return out.replaceAll("\\r?\\n", " ");
        } catch (Throwable t) {
            return raw.replaceAll("\\r?\\n", " ");
        }
    }

    private static Object deepParseJson(Object value) {
        try {
            if (value instanceof JSONObject) {
                JSONObject obj = (JSONObject) value;
                JSONObject out = new JSONObject();
                JSONArray names = obj.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String key = names.optString(i);
                        out.put(key, deepParseJson(obj.opt(key)));
                    }
                }
                return out;
            }
            if (value instanceof JSONArray) {
                JSONArray arr = (JSONArray) value;
                JSONArray out = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    out.put(deepParseJson(arr.opt(i)));
                }
                return out;
            }
            if (value instanceof String) {
                String str = ((String) value).trim();
                boolean jsonObj = str.startsWith("{") && str.endsWith("}");
                boolean jsonArr = str.startsWith("[") && str.endsWith("]");
                if (jsonObj || jsonArr) {
                    return jsonObj ? deepParseJson(new JSONObject(str)) : deepParseJson(new JSONArray(str));
                }
            }
        } catch (Throwable ignored) {
        }
        return value;
    }

    /** base64(JSON) 请求体解码；不是 base64 或解出来不是 JSON 返回 null */
    private static String decodeBase64Json(String s) {
        if (s == null || s.length() < 16 || (s.length() & 3) != 0) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '+' || c == '/' || c == '=';
            if (!ok) {
                return null;
            }
        }
        try {
            String decoded = new String(java.util.Base64.getDecoder().decode(s),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
            return decoded.startsWith("{") ? decoded : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String clip(String s) {
        if (s != null && s.length() > MAX_LOG_LEN) {
            return s.substring(0, MAX_LOG_LEN) + "...(truncated)";
        }
        return s;
    }

    /**
     * 监听 ClassLoader.loadClass：小程序插件 dex 中的网络类被加载时动态安装 hook。
     * 同时 hook ClassLoader 和 BaseDexClassLoader（后者重写了 loadClass）。
     */
    private static void installDeferredNetworkHook() {
        XC_MethodHook loadClassHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object result = p.getResult();
                    if (result instanceof Class) {
                        hookMiniNetworkClass((Class<?>) result);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            XC_MethodHook.Unhook u = XHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class, loadClassHook);
            if (u != null) { addUnhook(u); deferredInstalled = true; }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> baseDexClassLoader = XHelpers.findClassIfExists("dalvik.system.BaseDexClassLoader", null);
            if (baseDexClassLoader != null) {
                XC_MethodHook.Unhook u = XHelpers.findAndHookMethod(baseDexClassLoader, "loadClass", String.class, loadClassHook);
                if (u != null) { addUnhook(u); deferredInstalled = true; }
                // 插件 dex 类常经 findClass/defineClass 加载，loadClass 监听抓不到
                XC_MethodHook.Unhook u2 = XHelpers.findAndHookMethod(baseDexClassLoader, "findClass", String.class, loadClassHook);
                if (u2 != null) { addUnhook(u2); }
                // CRV 响应经 Proxy 分发，抓 Proxy 创建时的 handler 类再挂
                try {
                    XC_MethodHook.Unhook up = XHelpers.findAndHookMethod(java.lang.reflect.Proxy.class,
                            "newProxyInstance", ClassLoader.class, Class[].class,
                            java.lang.reflect.InvocationHandler.class, new XC_MethodHook() {
                                @Override
                                protected void beforeHookedMethod(MethodHookParam p) {
                                    try {
                                        Object handler = p.args[2];
                                        if (handler != null) {
                                            hookMiniNetworkClass(handler.getClass());
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                            });
                    if (up != null) { addUnhook(up); }
                } catch (Throwable ignored) {
                }
                Class<?> dexFile = XHelpers.findClassIfExists("dalvik.system.DexFile", null);
                if (dexFile != null) {
                    XC_MethodHook.Unhook u3 = XHelpers.findAndHookMethod(dexFile, "loadClass",
                            String.class, ClassLoader.class, loadClassHook);
                    if (u3 != null) { addUnhook(u3); }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 对小程序网络请求/响应类安装定点 hook（只记录，不修改参数和返回值） */
    private static void hookMiniNetworkClass(Class<?> clazz) {
        String name = clazz.getName();
        if (name.contains("CRV")) {
            Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                    + "\n方法: MINI-HOOK-TRY " + name + " loader="
                    + (clazz.getClassLoader() == null ? "null"
                            : clazz.getClassLoader().getClass().getSimpleName())
                    + " 进程=" + sProcessName + "\n参数: \n数据: \n");
        }
        boolean isBridge = false;
        for (String cls : NETWORK_BRIDGE_CLASSES) {
            if (cls.equals(name)) { isBridge = true; break; }
        }
        if (name.contains("CRV")) {
            Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                    + "\n方法: MINI-HOOK-CHECK " + name + " isBridge=" + isBridge
                    + " crvInstalled=" + crvInstalled.get()
                    + " 进程=" + sProcessName + "\n参数: \n数据: \n");
        }
        if (!MINI_RESP_CLASS.equals(name) && !ASYNC_REQUEST_HANDLER_CLASS.equals(name) && !isBridge) {
            return;
        }
        String dedupKey = name + "@" + System.identityHashCode(clazz);
        if (name.endsWith("CRVRequestProxy")) {
            synchronized (crvInstalled) {
                if (crvInstalled.get()) {
                    return;
                }
                crvInstalled.set(true);
            }
        } else if (!deferredHookedClasses.add(dedupKey)) {
            return;
        }
        deferredHookedClasses.add(dedupKey);
        deferredHookedClasses.add(name);
        if (name.contains("CRV")) {
            Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                    + "\n方法: MINI-HOOK-INSTALL " + name
                    + " 进程=" + sProcessName + "\n参数: \n数据: \n");
        }
        try {
            if (MINI_RESP_CLASS.equals(name)) {
                int hooked = hookMethodInHierarchy(clazz, "onHandleResponse", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            logMiniResponse(p.args, p.thisObject);
                        } catch (Throwable ignored) {
                        }
                    }
                });
                if (miniDebugEnabled()) {
                    Log.debug("小程序抓包hook已安装: " + name + " onHandleResponse方法=" + hooked + " 进程=" + sProcessName);
                }
            } else if (isBridge) {
                installNetworkBridgeHookOnClass(clazz);
            } else {
                installAsyncRequestHookOnClass(clazz);
            }
        } catch (Throwable t) {
            Log.capture("小程序HTTP", "记录\n时间: " + System.currentTimeMillis()
                    + "\n方法: MINI-HOOK-FAIL " + name + " " + t
                    + " 进程=" + sProcessName + "\n参数: \n数据: \n");
            if (miniDebugEnabled()) {
                Log.debug("小程序抓包hook安装失败: " + name + " " + t.getMessage());
            }
        }
    }

    /**
     * 沿继承链逐层 hook 同名方法并返回 hook 到的方法总数。
     * onHandleResponse 可能定义在父类上，必须向上追溯。
     */
    private static int hookMethodInHierarchy(Class<?> clazz, String methodName, XC_MethodHook callback) {
        int count = 0;
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            count += hookAllMethodsByName(current, methodName, callback);
            current = current.getSuperclass();
        }
        return count;
    }

    /** 等价于 XposedBridge.hookAllMethods：遍历本类声明的同名方法逐个挂载 */
    private static int hookAllMethodsByName(Class<?> clazz, String methodName, XC_MethodHook callback) {
        int count = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (!m.getName().equals(methodName)) {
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

    /** 是否记录小程序抓包：沿用日志页「抓包记录」开关，与 RPC 抓包一致 */
    private static boolean miniDebugEnabled() {
        try {
            return AppConfig.INSTANCE.getEnableDebugLog();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void addUnhook(XC_MethodHook.Unhook unhook) {
        if (unhook != null) {
            sUnhooks.add(unhook);
        }
    }
}
