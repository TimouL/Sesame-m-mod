package io.github.aw1y2z.sesame.hook;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

/**
 * 真容器离屏探针：主进程写隐形标记，容器 Activity resume 时按 A/B 档改窗口属性；
 * lite 进程只读标记并按标记里的档位执行，标记过期后容器自行关闭。
 * A 档 = x 移出屏幕 + alpha=1f；B 档 = x=0 + alpha=0f；
 * S 档 = x=0 + lp.alpha=1f + SurfaceControl 层 alpha=0。
 */
public final class StealthProbe {

    private static final String MARKER = "sesame_stealth_until";
    private static volatile String processName = "?";
    private static volatile PowerManager.WakeLock probeWakeLock;
    private static volatile String lastSurfaceError = "";

    private StealthProbe() {
    }

    public static void install(ClassLoader classLoader, String proc) {
        processName = proc == null ? "?" : proc;
        try {
            XHelpers.findAndHookMethod("android.app.Instrumentation", classLoader,
                    "callActivityOnResume", Activity.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Activity activity = (Activity) param.args[0];
                                if (activity == null || !isContainer(activity)) {
                                    return;
                                }
                                long until = markerUntil(activity);
                                if (until <= System.currentTimeMillis()) {
                                    return;
                                }
                                Log.record("离屏探针[" + processName + "] 命中容器 "
                                        + activity.getClass().getSimpleName()
                                        + " 档位=" + markerMode(activity)
                                        + " 标记到期=" + until);
                                hide(activity);
                                postHide(activity, 80L);
                                postHide(activity, 260L);
                                postHide(activity, 700L);
                                postHide(activity, 1500L);
                                watch(activity);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            Log.record("离屏探针[" + processName + "] 已安装");
        } catch (Throwable ignored) {
        }
    }

    /** 开隐形并打开目标链接，lifetimeMs 后标记过期容器自关；mode 为 A/B/S。 */
    public static boolean openStealth(Context context, String url, long lifetimeMs, String mode) {
        try {
            String chosen = "S".equals(mode) || "B".equals(mode) ? mode : "A";
            long deadline = System.currentTimeMillis() + lifetimeMs;
            File file = new File(context.getFilesDir(), MARKER);
            Files.write(file.toPath(),
                    (deadline + "|" + chosen).getBytes(StandardCharsets.UTF_8));
            acquireWakeLock(context);
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            Log.record("离屏探针[" + processName + "] 已开隐形并打开链接，档位="
                    + chosen + "，窗口期 " + (lifetimeMs / 1000L) + " 秒");
            return true;
        } catch (Throwable t) {
            Log.record("离屏探针[" + processName + "] 打开失败 " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** 等页内签到按钮就绪并点击，让页内发带风控令牌的原版签到包；不主动 arm，交给页面级被动扫描。 */
    public static void triggerWanzhuanSignIn() {
        new Thread(() -> {
            try {
                long deadline = System.currentTimeMillis() + 20_000L;
                boolean clicked = false;
                while (System.currentTimeMillis() < deadline) {
                    Activity activity = SimplePageManager.getTopActivity();
                    if (activity != null && !activity.isFinishing() && activity.getWindow() != null
                            && markerUntil(activity) > System.currentTimeMillis()) {
                        CountDownLatch latch = new CountDownLatch(1);
                        final boolean[] result = {false};
                        activity.runOnUiThread(() -> {
                            try {
                                View decor = activity.getWindow().getDecorView();
                                View button = findSignInButton(decor);
                                if (button != null) {
                                    button.performClick();
                                    result[0] = true;
                                    Log.record("离屏探针[" + processName + "] 已点击原生签到按钮");
                                    latch.countDown();
                                } else {
                                    View web = findWebView(decor);
                                    if (web == null) {
                                        latch.countDown();
                                    } else {
                                        injectSignInClick(web, result, latch);
                                    }
                                }
                            } catch (Throwable t) {
                                latch.countDown();
                            }
                        });
                        latch.await(2L, TimeUnit.SECONDS);
                        if (result[0]) {
                            clicked = true;
                            break;
                        }
                    }
                    Thread.sleep(500L);
                }
                if (!clicked) {
                    Log.record("离屏探针[" + processName + "] 未找到页内签到按钮，保持页面级被动扫描");
                    return;
                }
                for (int i = 0; i < 10; i++) {
                    Thread.sleep(2000L);
                    Activity current = SimplePageManager.getTopActivity();
                    if (current == null || markerUntil(current) <= System.currentTimeMillis()) {
                        return;
                    }
                    String resp = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.signStatusQuery();
                    if (resp == null || resp.isEmpty()) {
                        continue;
                    }
                    JSONObject signInfo = new JSONObject(resp).optJSONObject("signInfo");
                    if (signInfo == null) {
                        continue;
                    }
                    boolean signed = signInfo.optBoolean("todaySignedFlag")
                            || !"DO_SIGN".equals(signInfo.optString("buttonActionEnum", "DO_SIGN"));
                    if (signed) {
                        Log.record("离屏探针[" + processName + "] 签到回包确认已签，sawPuzzle="
                                + PuzzleCaptchaSolver.sawPuzzle());
                        return;
                    }
                }
                Log.record("离屏探针[" + processName + "] 签到回包未确认已签，sawPuzzle="
                        + PuzzleCaptchaSolver.sawPuzzle());
            } catch (Throwable t) {
                Log.record("离屏探针[" + processName + "] 签到流程诊断异常 "
                        + t.getClass().getSimpleName());
            }
        }, "Sesame-StealthSignProbe").start();
    }

    private static View findWebView(View view) {
        if (view == null) {
            return null;
        }
        if (view.getClass().getName().contains("WebView")) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findWebView(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void injectSignInClick(View web, boolean[] result, CountDownLatch latch) {
        try {
            String script = "(function(){var n=document.querySelectorAll('*');for(var i=0;i<n.length;i++)"
                    + "{var e=n[i];if(!e.children.length&&((e.innerText||'')+(e.textContent||''))"
                    + ".indexOf('立即签到')>=0){e.click();return true;}}return false;})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1].isInterface()) {
                    Object callback = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (proxy, method, args) -> {
                                try {
                                    if ("onReceiveValue".equals(method.getName()) && args != null
                                            && args.length > 0
                                            && "true".equals(String.valueOf(args[0]).replace("\"", ""))) {
                                        result[0] = true;
                                        Log.record("离屏探针[" + processName + "] 已注入 H5 签到点击");
                                    }
                                } finally {
                                    latch.countDown();
                                }
                                return null;
                            });
                    m.invoke(web, script, callback);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
        latch.countDown();
    }

    private static View findSignInButton(View view) {
        if (view == null) {
            return null;
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null && text.toString().contains("立即签到")) {
                return view;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findSignInButton(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    public static void endStealth(Context context) {
        try {
            Files.deleteIfExists(new File(context.getFilesDir(), MARKER).toPath());
            releaseWakeLock();
            Log.record("离屏探针[" + processName + "] 隐形标记已清除");
        } catch (Throwable ignored) {
        }
    }

    private static void acquireWakeLock(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return;
            }
            if (probeWakeLock == null) {
                probeWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SesameStealthProbe:stealth");
            }
            if (!probeWakeLock.isHeld()) {
                probeWakeLock.acquire();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void releaseWakeLock() {
        try {
            if (probeWakeLock != null && probeWakeLock.isHeld()) {
                probeWakeLock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isContainer(Activity activity) {
        String name = activity.getClass().getName();
        return name.contains("XRiverActivity") || name.contains("H5Activity")
                || name.contains("Nebula") || name.contains("nebulax");
    }

    private static String[] markerParts(Activity activity) {
        try {
            File file = new File(activity.getFilesDir(), MARKER);
            if (!file.exists()) {
                return null;
            }
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            return text.split("\\|", 2);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static long markerUntil(Activity activity) {
        String[] parts = markerParts(activity);
        if (parts == null || parts.length == 0) {
            return 0L;
        }
        try {
            return Long.parseLong(parts[0].trim());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static String markerMode(Activity activity) {
        String[] parts = markerParts(activity);
        if (parts != null && parts.length > 1) {
            String mode = parts[1].trim();
            if ("A".equals(mode) || "B".equals(mode) || "S".equals(mode)) {
                return mode;
            }
        }
        return "A";
    }

    private static void hide(final Activity activity) {
        activity.runOnUiThread(() -> applyHidden(activity));
    }

    private static void postHide(final Activity activity, long delayMs) {
        new Handler(activity.getMainLooper()).postDelayed(() -> applyHidden(activity), delayMs);
    }

    private static void applyHidden(Activity activity) {
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            String mode = markerMode(activity);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.y = 0;
            lp.dimAmount = 0f;
            if ("S".equals(mode)) {
                lp.x = 0;
                lp.alpha = 1f;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            } else if ("B".equals(mode)) {
                lp.x = 0;
                lp.alpha = 0f;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            } else {
                lp.x = activity.getResources().getDisplayMetrics().widthPixels;
                lp.alpha = 1f;
                lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            }
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            window.setAttributes(lp);
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setAlpha("B".equals(mode) ? 0f : 1f);
            }
            if ("S".equals(mode)) {
                applySurfaceAlpha(activity, 0f);
            }
            Log.record("离屏探针[" + processName + "] " + activity.getClass().getSimpleName()
                    + " 档位=" + mode + " x=" + lp.x + " alpha=" + lp.alpha
                    + " flags=0x" + Integer.toHexString(lp.flags));
        } catch (Throwable ignored) {
        }
    }

    private static void applySurfaceAlpha(Activity activity, float alpha) {
        if (Build.VERSION.SDK_INT < 29) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            View decor = window.getDecorView();
            Method getViewRootImpl = View.class.getDeclaredMethod("getViewRootImpl");
            getViewRootImpl.setAccessible(true);
            Object vri = getViewRootImpl.invoke(decor);
            if (vri == null) {
                return;
            }
            Object sc = null;
            try {
                Method getSc = vri.getClass().getDeclaredMethod("getSurfaceControl");
                getSc.setAccessible(true);
                sc = getSc.invoke(vri);
            } catch (Throwable ignored) {
                Field field = vri.getClass().getDeclaredField("mSurfaceControl");
                field.setAccessible(true);
                sc = field.get(vri);
            }
            if (sc == null) {
                return;
            }
            Method isValid = sc.getClass().getMethod("isValid");
            if (!Boolean.TRUE.equals(isValid.invoke(sc))) {
                return;
            }
            Class<?> txClass = Class.forName("android.view.SurfaceControl$Transaction");
            Object tx = txClass.newInstance();
            txClass.getMethod("setAlpha", Class.forName("android.view.SurfaceControl"), float.class)
                    .invoke(tx, sc, alpha);
            txClass.getMethod("apply").invoke(tx);
        } catch (Throwable t) {
            String name = t.getClass().getSimpleName();
            if (!name.equals(lastSurfaceError)) {
                lastSurfaceError = name;
                Log.record("离屏探针[" + processName + "] SurfaceControl alpha 设置异常 " + name);
            }
        }
    }

    private static void watch(final Activity activity) {
        Handler handler = new Handler(activity.getMainLooper());
        Runnable runnable = new Runnable() {
            @Override
            public void run() {
                try {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        return;
                    }
                    if (markerUntil(activity) <= System.currentTimeMillis()) {
                        Log.record("离屏探针[" + processName + "] 标记过期，关闭容器");
                        releaseWakeLock();
                        activity.finish();
                        return;
                    }
                    applyHidden(activity);
                    handler.postDelayed(this, 1500L);
                } catch (Throwable ignored) {
                }
            }
        };
        handler.postDelayed(runnable, 1200L);
    }
}
