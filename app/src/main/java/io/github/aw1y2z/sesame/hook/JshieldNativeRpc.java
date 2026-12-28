package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;

/** 流程侧诊断：直接调用支付宝原生 native verify 管理器，不经过 H5 页面。 */
public final class JshieldNativeRpc {

    private static final String MANAGER =
            "com.alipay.apmobilesecuritysdk.captcha.CaptchaNativeVerifyRpcManager";
    private static volatile String lastTemplate = null;
    private static volatile String lastBizNo = null;
    private static volatile String lastToken = null;
    private static volatile String lastSignUpTemplate = null;

    public static void captureSignUpTemplate(String rpcArgs) {
        try {
            if (rpcArgs == null || !rpcArgs.contains("newtaskcenter.taskSignUp")
                    || !rpcArgs.contains("signature")) {
                return;
            }
            org.json.JSONObject o = new org.json.JSONObject(rpcArgs);
            org.json.JSONArray arr = o.optJSONArray("requestData");
            if (arr == null || arr.length() == 0) {
                return;
            }
            Object first = arr.get(0);
            String tpl = first instanceof String ? (String) first : first.toString();
            if (tpl.length() > 100 && tpl.contains("taskCode")) {
                lastSignUpTemplate = tpl;
            }
        } catch (Throwable ignored) {
        }
    }

    public static void signUpWithLastPass() {
        try {
            String bizNo = lastBizNo;
            String token = lastToken;
            if (bizNo == null || token == null) {
                Log.record("离屏探针 jshieldSignUp 无 pass 凭证");
                return;
            }
            String tpl = lastSignUpTemplate;
            if (tpl == null) {
                Log.record("离屏探针 jshieldSignUp 未捕获 taskSignUp 模板");
                return;
            }
            android.app.Activity activity = SimplePageManager.getTopActivity();
            if (activity == null || activity.getWindow() == null) {
                Log.record("离屏探针 jshieldSignUp 未找到页面");
                return;
            }
            final android.view.View web = findWebView(activity.getWindow().getDecorView());
            if (web == null) {
                Log.record("离屏探针 jshieldSignUp 未找到 WebView");
                return;
            }
            activity.runOnUiThread(() -> {
                try {
                    org.json.JSONObject args = new org.json.JSONObject(tpl);
                    args.put("bizNo", bizNo);
                    args.put("token", token);
                    callBridgeRpc(web, "alipay.membertangram.biz.rpc.newtaskcenter.taskSignUp",
                            args, "__jshieldSignUpRes", "signUp");
                } catch (Throwable t) {
                    Log.record("离屏探针 jshieldSignUp 异常 " + t.getClass().getSimpleName());
                }
            });
        } catch (Throwable t) {
            Log.record("离屏探针 jshieldSignUp 异常 " + t.getClass().getSimpleName()
                    + " " + String.valueOf(t.getMessage()));
        }
    }

    public static void captureTemplate(String rpcArgs) {
        try {
            if (rpcArgs == null || !rpcArgs.contains("alipay.security.antcaptcha.verify")
                    || !rpcArgs.contains("\"bizNo\":\"\"") || !rpcArgs.contains("encryptedExt")) {
                return;
            }
            org.json.JSONObject o = new org.json.JSONObject(rpcArgs);
            org.json.JSONArray arr = o.optJSONArray("requestData");
            if (arr == null || arr.length() == 0) {
                return;
            }
            Object first = arr.get(0);
            String tpl = first instanceof String ? (String) first : first.toString();
            if (tpl.length() > 200 && tpl.contains("encryptedExt")) {
                lastTemplate = tpl;
                Log.record("离屏探针 jshieldBridge 已捕获当前会话模板 " + tpl.length() + "B");
            }
        } catch (Throwable ignored) {
        }
    }

    private static final String CAPTCHA_ID = "3b8eb406278861fea320fa1b825ca4d3";
    private static final String DID = "1o1pYbTKHHPFpo8OfDSbHUUNjMgnW8BS";
    private static final String BUILD_ID = "533f8b95b2fac83098be4e4e560888c4";
    private static final String EXT_CIPHER =
            "f1nUe2ItpM8LpTojsrGJx55IIjBPW5iqfuQ308nchLMtJOp/WS367R3hltltqVnl=zKO0S+RTefrSEac=CsVh77mK0bgqs5JlMMCQglMmJ9vqDOGrBrMk26G9Rq81jF8q+ecI/8QQ2ozzsGB653l/JEo7HCnrwHiyxcNqnWkqNPt0WbIrU/LSSvTNpP+NqInhw/9vBtq35iKNFHbjYzUHCkbHNvekYmifFS7PlE5/kfQhlPTp98DDZz4EIotjv7SYf6mrcsOFUBWjZj0Dym0jyQO6ak+wSIjIS1LQLL89wf8hcxLzYi5X7RS8apk1wyJ";
    private static final String PAY_CIPHER =
            "osbIn7g2tODzkQwsAk2kS2Jm/9UAcimNKjqbJgm5SV9h=tE9bX33uxKCN87TItltoM086+183Va7Mb83thIi6JCxK7MMni+v/IyhtpphAlyNylS9SoAZGq3UjothDxuVYGrG5Q5Ju/1R8U0Hwnu5X5y2/ngkSgyPRAFAKZHQs7sVz5lbHZIklsQ=2CB92c8RUWigtGrFnqAjnogNQzI=AHYxYtZ7hWGDomMw8LLAh28AyQuZMjLkc7xvc92zxZZLK/hvPFPgR/XI+21AesSn1sHaLcc0XP0WpO0EUxhh1Xt047b4lFDMj84tXQwzMjsfvvZltfkKQWW4cpc+KFMq1ZeXl3B1/At54ON0aqjF5NZMnNXruJLeB=AB2ADHXPKrpiG6BHChosDPb4vI0gB9NW=jyo2NcRrtlR5aqM9cLkyAoPmbPXAmt+rUDC6HfFvOM7ZWfhav+Uiomn=p6HeTwBvv45mOSZjPPyCEpSgnF=l9E/OwT0e=EXKe0Oc29aQwfgUzm7nH8eZZuXVFL2ev2na0u2iOllk2Uh/U0YAFSJEm7AV9cS+mTNjqNChP1knoukHfOKp2ULavUzySWM92rQNuffptmeXJMylE3qPmt1ZpQnxJkPWFuc2CZnWZmwtcgJmMzUe5GwvnTuBBPRrBZc4lStjqLa6ArenxGzku1zPakho6vZqt8iwvSFwOoVrBG2Q1nD=T9+rHPHINXCLEzKFw7gCgOoLjz5rA1KKgXOuE2wZUfCGIuccbJ3CRW+RRemGvc6mAPYfZBkzRtGQQ+0zUiP4N7BrvY2USKRGEuKW/qNSjSIvF5LUKn/D+IXLumPO/7YDKA=HnCKONFa7lGxeVWrDsFnuOq0u4wJbax5SVualPDj6qxXmhkJHRUgm9k33h/4m302kQHN6P7606wYJARDU1xseVva+=QfKIRkok9jgzfwylxk4xVT+oxWkmR2HvP9vBaNYECfaZF=8bft7yv2=OfoqNTersMxivq3BGGa0V3fg0scF4+G073g9IrY1ew1mtGVMP88Q=E8=DMvGwNswyFeh3Sm26NwjYNP88oAkUZ3YgE5y6+TDewP67aj4pDchc3Fxg9x962EonKscIwRTx1vxA2aKcJ253+eH7Oa7+bv/AEw3PZUj8lM4iN1U3uPSsVbLIZDUvHivIEpMQJaxlUOUUmpMlZAT2RkuPeuGAcGQb1Sk6PexP5y72Jv+9INKSZbGq5kyTyRUNapzaCYSjXBCgo=xBGLFtxro+e1PS1NIhoFVgYeLBTUHl6Zujf0Mzw+/wsa/KzHUcT9vgNoo1T1L4wzBSIe9oXq==qFxCfJBNLiy/YRshKhQJyDeiGzviYJ1Jb67cvcOK5Eurip48oQgUfHp7JR2=g04RlVAMCz4ALW=kHE7Z8XGAnWVw5N7EyA5703PpAkZK7UCBENKtlzZaxgxUHjG5TVWXDEh/Q5fA50aooeAiwOGK";

    static {
        try { System.loadLibrary("jshield-native-hook"); } catch (Throwable ignored) {}
    }

    private static native boolean installInlineDump(String libName, long offset);

    public static void installInlineDump() {
        try {
            boolean ok = installInlineDump("libAPSE_1.9.41.so", 0x232240L);
            Log.record("离屏探针 inlineDump install=" + ok);
        } catch (Throwable t) {
            Log.record("离屏探针 inlineDump 异常 " + t.getClass().getSimpleName());
        }
    }

    private static volatile boolean nativeDumpInstalled = false;
    private static volatile int nativeDumpCount = 0;

    public static void installNativeDump(ClassLoader cl) {
        if (nativeDumpInstalled) {
            Log.record("离屏探针 nativeDump 已安装");
            return;
        }
        try {
            String[] classes = {
                    "com.alipay.edge.impl.EdgeNativeBridge",
                    "com.alipay.apmobilesecuritysdk.secencrypt.bridge.SecEncryptNativeBridge",
                    "com.alipay.mobile.security.senative.APSE",
                    "com.alipay.apmobilesecuritysdk.apdidgen.ApdidNativeBridge",
                    "com.alipay.edge.impl.DeviceColorNativeBridge",
                    "com.alipay.apmobilesecuritysdk.secstore.bridge.SecStoreNativeBridge",
                    "com.alipay.apmobilesecuritysdk.edge.EdgeNativeUtil",
                    "com.alipay.apmobilesecuritysdk.tool.crypto.AesCrypto"
            };
            int hooked = 0;
            for (String cn : classes) {
                Class<?> c;
                try { c = cl.loadClass(cn); } catch (Throwable ignored) { continue; }
                final String tag = cn.substring(cn.lastIndexOf('.') + 1);
                for (final Method m : c.getDeclaredMethods()) {
                    if ((m.getModifiers() & Modifier.NATIVE) == 0) continue;
                    XHelpers.hookMember(m, new XC_MethodHook() {
                        private void log(String s) {
                            if (nativeDumpCount < 1200) {
                                nativeDumpCount++;
                                Log.record("离屏探针 nativeDump " + tag + "." + s);
                            }
                        }
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            StringBuilder s = new StringBuilder(m.getName()).append(" in(");
                            for (Object a : p.args) s.append(desc(a)).append(',');
                            log(s.append(')').toString());
                        }
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            log(m.getName() + " out=" + desc(p.getResult()));
                        }
                    });
                    hooked++;
                }
            }
            Log.record("离屏探针 nativeDump 方法数=" + hooked);
            nativeDumpInstalled = true;
            Log.record("离屏探针 nativeDump 安装完成");
        } catch (Throwable t) {
            Log.record("离屏探针 nativeDump 安装失败 " + t.getClass().getSimpleName()
                    + " " + String.valueOf(t.getMessage()));
        }
    }

    private static String desc(Object o) {
        if (o == null) return "null";
        if (o instanceof byte[]) {
            byte[] b = (byte[]) o;
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < Math.min(16, b.length); i++) s.append((char) ('a' + (b[i] & 15)));
            return "byte[" + b.length + "]:" + md5(s.toString());
        }
        if (o instanceof String) return "str[" + ((String) o).length() + "]:" + md5((String) o);
        return o.getClass().getSimpleName() + "[" + String.valueOf(o).length() + "]";
    }

    private JshieldNativeRpc() {
    }

    public static void verifyByBridge() {
        try {
            android.app.Activity activity = SimplePageManager.getTopActivity();
            if (activity == null || activity.getWindow() == null) {
                Log.record("离屏探针 jshieldBridge 未找到页面");
                return;
            }
            final android.view.View web = findWebView(activity.getWindow().getDecorView());
            if (web == null) {
                Log.record("离屏探针 jshieldBridge 未找到 WebView");
                return;
            }
            activity.runOnUiThread(() -> {
                try {
                    String tpl = lastTemplate;
                    if (tpl == null) {
                        org.json.JSONObject req = new org.json.JSONObject();
                        req.put("apiVersion", "2.0");
                        req.put("bizNo", "");
                        req.put("buildId", BUILD_ID);
                        req.put("captchaId", CAPTCHA_ID);
                        req.put("clientType", "web");
                        req.put("did", DID);
                        req.put("encryptedExt", new org.json.JSONObject().put("cipher", EXT_CIPHER).put("wbType", 2));
                        req.put("interaction", "");
                        req.put("lang", "zh-CN");
                        req.put("payload", new org.json.JSONObject().put("cipher", PAY_CIPHER));
                        tpl = req.toString();
                    }
                    callBridgeRpc(web, "alipay.security.antcaptcha.verify",
                            new org.json.JSONObject(tpl), "__jshieldBridgeRes", "verify");
                } catch (Throwable t) {
                    Log.record("离屏探针 jshieldBridge 异常 " + t.getClass().getSimpleName());
                }
            });
        } catch (Throwable t) {
            Log.record("离屏探针 jshieldBridge 异常 " + t.getClass().getSimpleName());
        }
    }

    /** 所有 JSBridge RPC 的唯一发送入口：requestData 固定对象数组，避免逐 op 格式分叉。 */
    private static void callBridgeRpc(android.view.View web, String op,
            org.json.JSONObject params, String resKey, String tag) {
        try {
            String script = "(function(){var d=" + org.json.JSONObject.quote(params.toString()) + ";"
                    + "window." + resKey + "='';"
                    + "window.AlipayJSBridge.call('rpc',{operationType:'" + op + "',"
                    + "requestData:[JSON.parse(d)]},"
                    + "function(r){window." + resKey + "=JSON.stringify(r||{});});"
                    + "return 'sent';})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[1].isInterface()) {
                    Object cb = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (p, mm, a) -> {
                                Log.record("离屏探针 jshieldRpc " + tag + " eval=" + String.valueOf(a[0]));
                                return null;
                            });
                    m.invoke(web, script, cb);
                    web.postDelayed(() -> readBridgeResult(web, resKey, tag), 8000L);
                    return;
                }
            }
            Log.record("离屏探针 jshieldRpc " + tag + " 无 evaluateJavascript");
        } catch (Throwable t) {
            Log.record("离屏探针 jshieldRpc " + tag + " 异常 " + t.getClass().getSimpleName());
        }
    }

    private static void readBridgeResult(android.view.View web, String resKey, String tag) {
        try {
            String script = "(function(){var r=window." + resKey + "||'';"
                    + "window." + resKey + "='';return r;})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[1].isInterface()) {
                    Object cb = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (p, mm, args) -> {
                                String raw = String.valueOf(args[0]).trim();
                                if (raw.startsWith("\"") && raw.endsWith("\"")) {
                                    raw = new org.json.JSONObject("{\"v\":" + raw + "}").getString("v");
                                }
                                if (raw == null || raw.isEmpty() || "null".equals(raw)) {
                                    Log.record("离屏探针 jshieldRpc " + tag + " 回包为空");
                                    return null;
                                }
                                try {
                                    org.json.JSONObject r = new org.json.JSONObject(raw);
                                    org.json.JSONObject d = r.optJSONObject("data");
                                    String bizNo = d == null ? "" : d.optString("bizNo", "");
                                    String token = d == null ? "" : d.optString("token", "");
                                    String result = d == null ? "" : d.optString("result", "");
                                    if ("pass".equals(result) && token.length() > 0) {
                                        lastBizNo = bizNo;
                                        lastToken = token;
                                    }
                                    Log.record("离屏探针 jshieldRpc " + tag
                                            + " result=" + result
                                            + " success=" + r.optBoolean("success")
                                            + " resultCode=" + r.optString("resultCode", "")
                                            + " errorCode=" + r.optString("errorCode", "")
                                            + " error=" + r.optString("error", "")
                                            + " bizNo=" + bizNo.length() + "B"
                                            + " token=" + token.length() + "B:" + md5(token)
                                            + " hasConfig=" + (d != null && d.has("captchaConfig"))
                                            + " taskCode=" + r.optString("taskCode", ""));
                                } catch (Throwable ignored) {
                                    Log.record("离屏探针 jshieldRpc " + tag + " 原始长度=" + raw.length());
                                }
                                return null;
                            });
                    m.invoke(web, script, cb);
                    return;
                }
            }
        } catch (Throwable t) {
            Log.record("离屏探针 jshieldRpc " + tag + " 读取异常 " + t.getClass().getSimpleName());
        }
    }

    private static android.view.View findWebView(android.view.View v) {
        if (v == null) {
            return null;
        }
        if (v.getClass().getName().contains("WebView")) {
            return v;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View f = findWebView(g.getChildAt(i));
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    public static void verifyByRpc() {
        try {
            org.json.JSONObject req = new org.json.JSONObject();
            req.put("apiVersion", "2.0");
            req.put("bizNo", "");
            req.put("buildId", BUILD_ID);
            req.put("captchaId", CAPTCHA_ID);
            req.put("clientType", "web");
            req.put("did", DID);
            req.put("encryptedExt", new org.json.JSONObject().put("cipher", EXT_CIPHER).put("wbType", 2));
            req.put("interaction", "");
            req.put("lang", "zh-CN");
            req.put("payload", new org.json.JSONObject().put("cipher", PAY_CIPHER));
            String raw = ApplicationHook.requestString(
                    "alipay.security.antcaptcha.verify",
                    new org.json.JSONArray().put(req).toString());
            if (raw == null || raw.isEmpty()) {
                Log.record("离屏探针 jshieldRpc 响应为空");
                return;
            }
            org.json.JSONObject res = new org.json.JSONObject(raw);
            String out = "errorCode=" + res.optString("errorCode")
                    + " msg=" + res.optString("msg");
            org.json.JSONObject data = res.optJSONObject("data");
            if (data != null) {
                String bizNo = data.optString("bizNo", "");
                String token = data.optString("token", "");
                out += " result=" + data.optString("result")
                        + " bizNo=" + bizNo.length() + "B:" + (bizNo.length() > 8 ? bizNo.substring(0, 8) : bizNo)
                        + " token=" + token.length() + "B:" + md5(token)
                        + " hasConfig=" + (data.has("captchaConfig"));
            }
            Log.record("离屏探针 jshieldRpc " + out);
        } catch (Throwable t) {
            Log.record("离屏探针 jshieldRpc 异常 " + t.getClass().getSimpleName()
                    + " " + String.valueOf(t.getMessage()));
        }
    }

    public static void verifyOnce(ClassLoader cl) {
        try {
            if (cl == null) {
                cl = Thread.currentThread().getContextClassLoader();
            }
            Class<?> mgr = XHelpers.findClassIfExists(MANAGER, cl);
            if (mgr == null) {
                Log.record("离屏探针 jshieldNativeRpc 未找到 " + MANAGER);
                return;
            }
            Object instance = null;
            try {
                Method b = mgr.getDeclaredMethod("b");
                b.setAccessible(true);
                instance = b.invoke(null);
            } catch (Throwable ignored) {
            }
            if (instance == null) {
                try {
                    instance = mgr.newInstance();
                } catch (Throwable ignored) {
                }
            }
            Log.record("离屏探针 jshieldNativeRpc instance="
                    + (instance == null ? "null" : instance.getClass().getName()));
            Method c = mgr.getDeclaredMethod("c", String.class);
            c.setAccessible(true);
            Object req = c.invoke(instance, CAPTCHA_ID);
            if (req == null) {
                Log.record("离屏探针 jshieldNativeRpc 构造请求为空");
                return;
            }
            String ext = readObject(req, "encryptedExt");
            Log.record("离屏探针 jshieldNativeRpc req did=" + readObject(req, "did")
                    + " captchaId=" + readObject(req, "captchaId")
                    + " encryptedExt=" + (ext == null ? "null" : ext.length() + "B"));
            Method a = mgr.getDeclaredMethod("a", req.getClass());
            a.setAccessible(true);
            Object res;
            try {
                res = a.invoke(instance, req);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                Throwable cause = ite.getCause();
                Log.record("离屏探针 jshieldNativeRpc a() 异常 "
                        + (cause == null ? "null" : cause.getClass().getSimpleName()
                        + " " + String.valueOf(cause.getMessage())));
                return;
            }
            Log.record("离屏探针 jshieldNativeRpc " + summarize(res));
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null
                    ? t.getCause() : t;
            Log.record("离屏探针 jshieldNativeRpc 异常 " + c.getClass().getSimpleName()
                    + " " + String.valueOf(c.getMessage()));
        }
    }

    private static String summarize(Object res) {
        if (res == null) {
            return "result=null";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("errorCode=").append(read(res, "errorCode"));
        sb.append(" msg=").append(read(res, "msg"));
        Object data = readObject(res, "data");
        if (data != null) {
            sb.append(" result=").append(read(data, "result"));
            String bizNo = read(data, "bizNo");
            sb.append(" bizNo=").append(bizNo == null ? "null" : bizNo.length() + "B:" + bizNo.substring(0, 8));
            String token = read(data, "token");
            sb.append(" token=").append(token == null ? "null" : token.length() + "B:" + md5(token));
        }
        return sb.toString();
    }

    private static String read(Object obj, String name) {
        String v = readObject(obj, name);
        return v;
    }

    private static String readObject(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                Object v = f.get(obj);
                return v == null ? null : String.valueOf(v);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.substring(0, 12);
        } catch (Throwable ignored) {
            return "n/a";
        }
    }
}
