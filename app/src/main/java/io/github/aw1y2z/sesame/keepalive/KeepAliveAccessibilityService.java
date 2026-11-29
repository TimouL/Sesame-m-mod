package io.github.aw1y2z.sesame.keepalive;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 保活无障碍服务（移植 XR 的 XRAccessibilityService 思路，但只做最小集）。
 * <p>它本身不主动做事，只有两个作用：
 * <ul>
 *   <li>启用即豁免：系统对“已启用无障碍服务的应用”放宽后台启动 Activity 的限制，
 *       守护服务才能在后台直接拉起支付宝（主用唤醒档）；</li>
 *   <li>前台确认：监听窗口变化，支付宝回到前台时刷新一次心跳时间戳，
 *       顺带给唤醒结果一个旁证。</li>
 * </ul>
 * <p>配置刻意最小：只监听窗口状态变化，不取窗口内容、不做手势。
 * <p>启用状态用静态标志维护：服务与守护服务跑在同一个 App 进程里，
 * 静态字段就是进程内共享的，不需要跨进程同步。
 * <p>注意：用户必须在系统设置 → 无障碍里手动启用“smm 保活”，
 * 否则 {@link #isEnabled()} 恒为 false，唤醒全部走闹钟兜底。
 */
public class KeepAliveAccessibilityService extends AccessibilityService {

    private static final String TAG = KeepAliveAccessibilityService.class.getSimpleName();

    /** 服务当前是否已连接（系统已绑定）。只在连接期间为 true */
    private static volatile boolean sEnabled = false;

    public static boolean isEnabled() {
        return sEnabled;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        sEnabled = true;
        Log.other("保活#无障碍服务已连接，唤醒走无障碍档");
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
                // 支付宝回到前台 = 肯定活着，刷新一次心跳（不记日志，窗口变化太频繁）
                KeepAliveStore.setLastAlipaySeen(this, System.currentTimeMillis());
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
        Log.other("保活#无障碍服务已断开，唤醒改走闹钟兜底");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        sEnabled = false;
        super.onDestroy();
    }
}
