package io.github.aw1y2z.sesame.hook;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

/**
 * 真容器离屏探针（2026-12-25，照 Lovesky 1.6.7 LiteStealthHook/SesameSportsWindow）：
 * 主进程写隐形标记文件，容器 Activity resume 时把全尺寸窗口移出屏幕；
 * lite 进程只读标记。用于验证玩赚拼图能否在离屏真容器里弹出并被 solver 处理。
 */
public final class StealthProbe {

    private static final String MARKER = "sesame_stealth_until";

    private StealthProbe() {
    }

    public static void install(ClassLoader classLoader) {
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
                                if (markerUntil(activity) <= System.currentTimeMillis()) {
                                    return;
                                }
                                Log.record("离屏探针：容器 " + activity.getClass().getSimpleName() + " 移出屏幕");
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
        } catch (Throwable ignored) {
        }
    }

    /** 开隐形并打开目标链接，lifetimeMs 后标记过期容器自关。 */
    public static boolean openStealth(Context context, String url, long lifetimeMs) {
        try {
            File file = new File(context.getFilesDir(), MARKER);
            Files.write(file.toPath(),
                    String.valueOf(System.currentTimeMillis() + lifetimeMs).getBytes(StandardCharsets.UTF_8));
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            Log.record("离屏探针：已开隐形并打开链接，窗口期 " + (lifetimeMs / 1000L) + " 秒");
            return true;
        } catch (Throwable t) {
            Log.record("离屏探针：打开失败 " + t.getClass().getSimpleName());
            return false;
        }
    }

    public static void endStealth(Context context) {
        try {
            Files.deleteIfExists(new File(context.getFilesDir(), MARKER).toPath());
        } catch (Throwable ignored) {
        }
    }

    private static boolean isContainer(Activity activity) {
        String name = activity.getClass().getName();
        return name.contains("XRiverActivity") || name.contains("H5Activity")
                || name.contains("Nebula") || name.contains("nebulax");
    }

    private static long markerUntil(Activity activity) {
        try {
            File file = new File(activity.getFilesDir(), MARKER);
            if (!file.exists()) {
                return 0L;
            }
            return Long.parseLong(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim());
        } catch (Throwable ignored) {
            return 0L;
        }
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
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = activity.getResources().getDisplayMetrics().widthPixels;
            lp.y = 0;
            lp.alpha = 1f;
            lp.dimAmount = 0f;
            lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            window.setAttributes(lp);
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setAlpha(1f);
            }
        } catch (Throwable ignored) {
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
                        Log.record("离屏探针：标记过期，关闭容器");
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
