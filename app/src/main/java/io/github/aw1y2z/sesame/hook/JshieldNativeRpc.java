package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.MessageDigest;

/** 流程侧诊断：直接调用支付宝原生 native verify 管理器，不经过 H5 页面。 */
public final class JshieldNativeRpc {

    private static final String MANAGER =
            "com.alipay.apmobilesecuritysdk.captcha.CaptchaNativeVerifyRpcManager";
    private static final String CAPTCHA_ID = "3b8eb406278861fea320fa1b825ca4d3";

    private JshieldNativeRpc() {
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
