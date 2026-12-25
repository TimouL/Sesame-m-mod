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
 * 真容器离屏探针：主进程写隐形标记，容器 Activity resume 时按 A/B 档改窗口属性；
 * lite 进程只读标记并按标记里的档位执行，标记过期后容器自行关闭。
 * A 档 = x 移出屏幕 + alpha=1f；B 档 = x=0 + alpha=0f。
 */
public final class StealthProbe {

    private static final String MARKER = "sesame_stealth_until";
    private static volatile String processName = "?";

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
                                        + " 档位=" + (markerAlphaMode(activity) ? "B" : "A")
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

    /** 开隐形并打开目标链接，lifetimeMs 后标记过期容器自关；alphaMode=false 为 A 档，true 为 B 档。 */
    public static boolean openStealth(Context context, String url, long lifetimeMs, boolean alphaMode) {
        try {
            long deadline = System.currentTimeMillis() + lifetimeMs;
            File file = new File(context.getFilesDir(), MARKER);
            Files.write(file.toPath(),
                    (deadline + "|" + (alphaMode ? "B" : "A")).getBytes(StandardCharsets.UTF_8));
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            Log.record("离屏探针[" + processName + "] 已开隐形并打开链接，档位="
                    + (alphaMode ? "B" : "A") + "，窗口期 " + (lifetimeMs / 1000L) + " 秒");
            return true;
        } catch (Throwable t) {
            Log.record("离屏探针[" + processName + "] 打开失败 " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** 离屏窗口打开后裸调一次玩赚签到；被拒时启动拼图扫描，仅作诊断，不写 Status 标记。 */
    public static void triggerWanzhuanSignIn() {
        new Thread(() -> {
            try {
                Thread.sleep(1500L);
                String resp = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.doSign();
                if (resp == null || resp.isEmpty()) {
                    Log.record("离屏探针[" + processName + "] 玩赚签到无返回，arm 拼图扫描");
                    PuzzleCaptchaSolver.arm("玩赚签到");
                    return;
                }
                org.json.JSONObject jo = new org.json.JSONObject(resp);
                boolean ok = io.github.aw1y2z.sesame.model.task.magicbox.MagicBoxLog.success(jo);
                String code = io.github.aw1y2z.sesame.model.task.magicbox.MagicBoxLog.codeOf(jo);
                Log.record("离屏探针[" + processName + "] 玩赚签到返回 success=" + ok + " code=" + code);
                if (!ok) {
                    boolean armed = PuzzleCaptchaSolver.arm("玩赚签到");
                    Log.record("离屏探针[" + processName + "] 玩赚签到被拒，arm 拼图=" + armed);
                }
            } catch (Throwable t) {
                Log.record("离屏探针[" + processName + "] 玩赚签到诊断异常 "
                        + t.getClass().getSimpleName());
            }
        }, "Sesame-StealthSignProbe").start();
    }

    public static void endStealth(Context context) {
        try {
            Files.deleteIfExists(new File(context.getFilesDir(), MARKER).toPath());
            Log.record("离屏探针[" + processName + "] 隐形标记已清除");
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

    private static boolean markerAlphaMode(Activity activity) {
        String[] parts = markerParts(activity);
        return parts != null && parts.length > 1 && "B".equals(parts[1].trim());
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
            boolean alphaMode = markerAlphaMode(activity);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.y = 0;
            lp.alpha = alphaMode ? 0f : 1f;
            lp.dimAmount = 0f;
            if (alphaMode) {
                lp.x = 0;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            } else {
                lp.x = activity.getResources().getDisplayMetrics().widthPixels;
                lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            }
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            window.setAttributes(lp);
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setAlpha(alphaMode ? 0f : 1f);
            }
            Log.record("离屏探针[" + processName + "] " + activity.getClass().getSimpleName()
                    + " 档位=" + (alphaMode ? "B" : "A") + " x=" + lp.x + " alpha=" + lp.alpha
                    + " flags=0x" + Integer.toHexString(lp.flags));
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
                        Log.record("离屏探针[" + processName + "] 标记过期，关闭容器");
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
