package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** 流程侧诊断：命中 jshield captcha.js 时返回插桩版，把白盒加密明文/密文对写入 window.__jshieldDump。 */
public final class JshieldDumpHook {

    private static final String DUMP_FILE = "/data/local/tmp/jshield-instrumented.js";
    private static final String[] WEBVIEW_CLASSES = {
            "android.webkit.WebView",
            "com.alipay.mywebview.sdk.WebView",
            "com.alipay.mobile.nebula.webview.APWebView"
    };
    private static final String NEBULA_CLIENT = "com.alipay.mobile.nebula.webview.APWebViewClient";

    private static final Set<String> hookedWebViews = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> hookedLoadUrlClasses = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> hookedClients = Collections.synchronizedSet(new HashSet<>());
    private static volatile boolean enabled = false;

    private JshieldDumpHook() {
    }

    public static synchronized void install(ClassLoader classLoader) {
        if (enabled) {
            return;
        }
        enabled = true;
        for (String name : WEBVIEW_CLASSES) {
            try {
                Class<?> clazz = XHelpers.findClassIfExists(name, classLoader);
                if (clazz != null) {
                    hookLoadUrl(clazz);
                    hookSetClient(clazz);
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            Class<?> client = XHelpers.findClassIfExists(NEBULA_CLIENT, classLoader);
            if (client != null) {
                hookClient(client);
            }
        } catch (Throwable ignored) {
        }
        try {
            hookClient(android.webkit.WebViewClient.class);
        } catch (Throwable ignored) {
        }
        Log.record("离屏探针 jshield dump hook 已安装");
    }

    private static void hookLoadUrl(Class<?> clazz) {
        if (!hookedLoadUrlClasses.add(clazz.getName())) {
            return;
        }
        for (Method method : clazz.getDeclaredMethods()) {
            String name = method.getName();
            if (!"loadUrl".equals(name) && !"evaluateJavascript".equals(name)) {
                continue;
            }
            if (method.getParameterTypes().length == 0 || method.getParameterTypes()[0] != String.class) {
                continue;
            }
            try {
                method.setAccessible(true);
                XHelpers.hookMember(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            Object client = XHelpers.callMethod(p.thisObject, "getWebViewClient");
                            if (client != null) {
                                hookClient(client.getClass());
                            }
                        } catch (Throwable ignored) {
                        }
                        instrumentJs(p, name);
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    private static void instrumentJs(XC_MethodHook.MethodHookParam p, String methodName) {
        if (!enabled || p.args == null || p.args.length == 0 || !(p.args[0] instanceof String)) {
            return;
        }
        String js = (String) p.args[0];
        if (js.length() < 32 || js.length() > 2_000_000) {
            return;
        }
        if (!(js.contains("J3(") || js.contains("wbType") || js.contains("alipay-prod-captcha")
                || js.contains("antcaptcha.verify"))) {
            return;
        }
        Log.record("离屏探针 jshieldDump JS入口 " + methodName + " len=" + js.length()
                + " head=" + js.substring(0, Math.min(120, js.length())));
        String key1 = "function J3(LF){return J4[_zb(0x238)](this,arguments);}";
        String val1 = "function J3(LF){try{(window.__jshieldDump=window.__jshieldDump||[])"
                + ".push({t:'J3_in',v:String(LF)});}catch(_e){}"
                + "return J4[_zb(0x238)](this,arguments);}";
        String key2 = "'cipher':C0(Array['from'](LJ))";
        String val2 = "try{(window.__jshieldDump=window.__jshieldDump||[])"
                + ".push({t:'J4_out',c:C0(Array['from'](LJ)),b:tb_v,n:Array['from'](LJ).length});}"
                + "catch(_e){}" + key2;
        if (js.contains(key1) && js.contains(key2)) {
            p.args[0] = js.replace(key1, val1).replace(key2, val2);
            Log.record("离屏探针 jshieldDump JS字符串插桩完成 " + methodName);
        }
    }

    private static void hookSetClient(Class<?> clazz) {
        if (!hookedWebViews.add(clazz.getName())) {
            return;
        }
        for (Method method : clazz.getDeclaredMethods()) {
            if (!"setWebViewClient".equals(method.getName()) || method.getParameterTypes().length != 1) {
                continue;
            }
            try {
                method.setAccessible(true);
                XHelpers.hookMember(method, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (p.args != null && p.args[0] != null) {
                            hookClient(p.args[0].getClass());
                        }
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    private static void hookClient(Class<?> clazz) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            if (hookedClients.add(current.getName())) {
                for (Method method : current.getDeclaredMethods()) {
                    if (!"shouldInterceptRequest".equals(method.getName())) {
                        continue;
                    }
                    try {
                        method.setAccessible(true);
                        final Class<?> returnType = method.getReturnType();
                        XHelpers.hookMember(method, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam p) {
                                if (!enabled || p.args == null || p.args.length < 2) {
                                    return;
                                }
                                String url = null;
                                Object req = p.args[1];
                                if (req instanceof String) {
                                    url = (String) req;
                                } else if (req != null) {
                                    try {
                                        Object u = XHelpers.callMethod(req, "getUrl");
                                        if (u != null) {
                                            url = u.toString();
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                                if (url == null || !(url.contains("jshield")
                                        || (url.contains("captcha") && url.contains(".js")))) {
                                    return;
                                }
                                Log.record("离屏探针 jshieldDump 命中资源 " + url
                                        + " ret=" + returnType.getName()
                                        + " cached=" + (p.getResult() != null));
                                byte[] js = readDumpJs();
                                if (js == null) {
                                    Log.record("离屏探针 jshieldDump 插桩JS文件缺失 " + DUMP_FILE);
                                    return;
                                }
                                Object resp = buildResponse(returnType, js);
                                if (resp != null) {
                                    p.setResult(resp);
                                    Log.record("离屏探针 jshield 插桩JS已注入 " + js.length + "B");
                                } else {
                                    Log.record("离屏探针 jshieldDump 响应构造失败 " + returnType.getName());
                                }
                            }
                        });
                    } catch (Throwable ignored) {
                    }
                }
            }
            current = current.getSuperclass();
        }
    }

    private static byte[] readDumpJs() {
        try {
            File file = new File(DUMP_FILE);
            return file.isFile() ? Files.readAllBytes(file.toPath()) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object buildResponse(Class<?> type, byte[] js) {
        if (type == null || type == void.class || !type.getName().contains("ResourceResponse")) {
            return null;
        }
        Object[][] candidates = new Object[][]{
                {"application/javascript", "UTF-8", new ByteArrayInputStream(js)},
                {"application/javascript", new ByteArrayInputStream(js)},
                {"application/javascript", "UTF-8", js},
                {"application/javascript", js},
                {"application/javascript", "UTF-8", 200, "OK", null, new ByteArrayInputStream(js)},
                {"application/javascript", "UTF-8", 200, "OK", java.util.Collections.emptyMap(),
                        new ByteArrayInputStream(js)}
        };
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Class<?>[] params = constructor.getParameterTypes();
            for (Object[] args : candidates) {
                if (params.length != args.length) {
                    continue;
                }
                boolean match = true;
                for (int i = 0; i < params.length; i++) {
                    if (!params[i].isInstance(args[i])) {
                        match = false;
                        break;
                    }
                }
                if (!match) {
                    continue;
                }
                try {
                    constructor.setAccessible(true);
                    return constructor.newInstance(args);
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}
