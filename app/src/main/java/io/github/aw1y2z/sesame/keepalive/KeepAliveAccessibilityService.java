package io.github.aw1y2z.sesame.keepalive;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 保活无障碍服务（移植 XR 的 XRAccessibilityService 思路，但只做最小集）。
 * <p>它本身不主动做事，只有两个作用：
 * <ul>
 *   <li>启用即豁免：系统对“已启用无障碍服务的应用”放宽后台启动 Activity 的限制，
 *       守护服务才能在后台直接拉起支付宝（主用唤醒档）；</li>
 *   <li>前台确认：监听窗口变化（分不清主/分身，不刷心跳，判活只认带 user 的心跳）。</li>
 * </ul>
 * <p>配置刻意最小：只监听窗口状态变化，不取窗口内容、不做手势。
 * <p>启用状态用静态标志维护：服务与守护服务跑在同一个 App 进程里，
 * 静态字段就是进程内共享的，不需要跨进程同步。
 * <p>注意：用户必须在系统设置 → 无障碍里手动启用“smm 保活”，
 * 否则 {@link #isEnabled()} 恒为 false，唤醒全部走闹钟兜底。
 * <p>2026-12-11 保活加固（照 GKD 的 KeepAliveOverlay 做法）：服务连上后挂一个
 * 1×1 透明悬浮窗（TYPE_ACCESSIBILITY_OVERLAY，不可触摸、不可聚焦、完全透明），
 * 系统把挂着窗口的服务视为“正在使用”，不易被回收——这是 GKD 无障碍稳的
 * 第一道防线，无需任何特权。窗口在断开/销毁时摘掉；挂窗失败按
 * 250/750/1500ms 重试（只对 BadTokenException 重试）。
 */
public class KeepAliveAccessibilityService extends AccessibilityService {

    private static final String TAG = KeepAliveAccessibilityService.class.getSimpleName();

    /** 服务当前是否已连接（系统已绑定）。只在连接期间为 true */
    private static volatile boolean sEnabled = false;

    /** 保活悬浮窗挂窗失败的重试间隔（照 GKD：250/750/1500ms） */
    private static final long[] OVERLAY_RETRY_DELAYS_MS = {250L, 750L, 1500L};

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private View keepAliveView;
    private int overlayRetryIndex = 0;

    public static boolean isEnabled() {
        return sEnabled;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        sEnabled = true;
        KeepAliveStore.setAccessibilityWasEnabled(this);
        Log.other("保活#无障碍服务已连接，唤醒走无障碍档");
        attachKeepAliveOverlay();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null
                    || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                return;
            }
            CharSequence pkg = event.getPackageName();
            if (pkg != null && KeepAlive.HOST_PACKAGE_NAME.contentEquals(pkg)) {
                // 只证明某个 user 的支付宝在前台，分不清主/分身：
                // 不再刷合并心跳，免得一边活着掩盖另一边已死；判活只认带 user 的心跳
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#无障碍事件处理失败:", t);
        }
    }

    @Override
    public void onInterrupt() {
        // 本服务不做手势/语音反馈，无需处理打断
    }

    @Override
    public boolean onUnbind(Intent intent) {
        sEnabled = false;
        detachKeepAliveOverlay();
        Log.other("保活#无障碍服务已断开，唤醒改走闹钟兜底");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        sEnabled = false;
        detachKeepAliveOverlay();
        super.onDestroy();
    }

    /**
     * 挂 1×1 透明保活悬浮窗（照 GKD KeepAliveOverlay）：窗口由服务进程的
     * WindowManager 持有，系统会把挂着窗口的服务视为“正在使用”，不易被回收。
     * 无障碍服务用 TYPE_ACCESSIBILITY_OVERLAY，无需悬浮窗权限。
     */
    private void attachKeepAliveOverlay() {
        if (keepAliveView != null) {
            return;
        }
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm == null) {
                return;
            }
            View view = new View(this);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    1, 1,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            view.setAlpha(0f);
            wm.addView(view, params);
            keepAliveView = view;
            overlayRetryIndex = 0;
        } catch (WindowManager.BadTokenException e) {
            // 照 GKD：只对 BadTokenException 重试，250/750/1500ms 逐级退避
            if (overlayRetryIndex < OVERLAY_RETRY_DELAYS_MS.length) {
                long delay = OVERLAY_RETRY_DELAYS_MS[overlayRetryIndex++];
                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (sEnabled) {
                            attachKeepAliveOverlay();
                        }
                    }
                }, delay);
            } else {
                Log.other("保活#无障碍保活悬浮窗挂窗失败（重试耗尽），服务仍可用但易被回收");
            }
        } catch (Throwable t) {
            Log.other("保活#无障碍保活悬浮窗挂窗失败：" + t);
        }
    }

    /** 摘掉保活悬浮窗（断开/销毁时）。 */
    private void detachKeepAliveOverlay() {
        if (keepAliveView == null) {
            return;
        }
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm != null) {
                wm.removeView(keepAliveView);
            }
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        keepAliveView = null;
        overlayRetryIndex = 0;
    }
}
