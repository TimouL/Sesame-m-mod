package io.github.aw1y2z.sesame.hook;

import android.content.Context;
import android.content.Intent;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 支付宝进程内唤醒入口（移植 XR 的 {@code ob.L()} 做法）。
 * <p>跑在支付宝进程里（hook 代码），用宿主 ClassLoader 找支付宝自己的服务并
 * {@code startService} 拉起，全程不碰 Activity，所以不跳前台。
 * <p>拉两个服务，互为兜底：
 * <ul>
 *   <li>LauncherService（主路，XR 用的就是它）：支付宝自己的前台服务，
 *       被拉起后自己调 {@code startForeground}，进程随之变成前台状态——
 *       这就是 XR「前台吉吉宝」不跳前台又能保持前台的原理。
 *       10.8.66.7100 的 dex 已证实它的 onStartCommand 调 startForeground；
 *       10.6.58.9100 上是否同样，未证实（见 spec-0.1943 §6 U-1943-2）。</li>
 *   <li>RuntimePowerService（第二路）：mod 自己的任务循环起跳点
 *       （Service.onCreate hook 认它）。已实测 shell 拉它能跑一轮。</li>
 * </ul>
 * <p>限流照抄 XR：600 秒窗口内最多 3 次，超了直接 return 记日志。
 * <p>调用方是支付宝进程里动态注册的唤醒广播接收器（见
 * {@link ApplicationHook#registerBroadcastReceiver}）。注意：广播只在 hook
 * 已加载、接收器已注册时才有人接——进程已死（冷启动）时广播没人接，
 * 那种情况不在本类处理：装机验证时由 Muse 经 shell 直接 {@code am startservice}
 * 拉起；日常由守护服务的无障碍兜底接管（见 GuardService）。
 * <p>本类只做唤醒，不调 {@code startForeground}：在支付宝进程里起前台服务
 * 会弹支付宝的常驻通知，还可能因无前台服务类型声明而抛异常（XR 也没这么干）。
 */
public final class AlipayWakeHelper {

    private static final String TAG = AlipayWakeHelper.class.getSimpleName();

    /** XR 拉 LauncherService 的目标类（manifest 里有，exported=false） */
    private static final String LAUNCHER_SERVICE_CLASS =
            "com.alipay.android.launcher.service.LauncherService";
    /** mod 任务循环的起跳服务（manifest 里有，exported=false） */
    private static final String RUNTIME_POWER_SERVICE_CLASS =
            "com.alipay.dexaop.power.RuntimePowerService";

    /** XR 传给 LauncherService 的 extra：递增的重启计数 */
    private static final String EXTRA_RPC_RESTART_COUNT = "RpcRestartCount";
    /** XR 传给 LauncherService 的 extra：核心服务标志 */
    private static final String EXTRA_CORE_SERVICE_FLAG = "CORE_SERVICE_FLAG";

    /** 限流窗口：600 秒（照 XR） */
    private static final long RATE_LIMIT_WINDOW_MILLIS = 600_000L;
    /** 限流上限：一个窗口内最多 3 次（照 XR） */
    private static final int RATE_LIMIT_MAX = 3;

    /** 当前限流窗口的起点（wall clock 毫秒） */
    private static long windowStartMillis = 0L;
    /** 当前窗口内已尝试唤醒的次数 */
    private static int wakeCount = 0;

    private AlipayWakeHelper() {
    }

    /**
     * 在支付宝进程内拉起 LauncherService（主路）+ RuntimePowerService（第二路）。
     * <p>同进程内起自己应用的服务，不受 exported=false 限制；跨进程（模块 App
     * 的 GuardService）直接调 startService 会报 SecurityException，
     * 所以跨进程必须走唤醒广播，由本进程的接收器调本方法。
     * @param context 支付宝进程的 Context（广播接收器的 onReceive 参数）
     * @return 至少一个服务拉起成功返回 true；两个都失败或被限流返回 false
     */
    public static synchronized boolean wake(Context context) {
        if (context == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - windowStartMillis > RATE_LIMIT_WINDOW_MILLIS) {
            windowStartMillis = now;
            wakeCount = 0;
        }
        wakeCount++;
        if (wakeCount > RATE_LIMIT_MAX) {
            Log.record("唤醒限流：600 秒内已唤醒 " + RATE_LIMIT_MAX + " 次，跳过");
            return false;
        }
        boolean ok = false;
        ok |= startService(context, LAUNCHER_SERVICE_CLASS, true, wakeCount);
        ok |= startService(context, RUNTIME_POWER_SERVICE_CLASS, false, 0);
        return ok;
    }

    /**
     * 起一个支付宝自己的服务。
     * @param withExtras 是否带 XR 的两个 extra（只给 LauncherService）
     * @param restartCount RpcRestartCount 的值（只给 LauncherService）
     */
    private static boolean startService(Context context, String className,
                                        boolean withExtras, int restartCount) {
        try {
            Class<?> clazz = context.getClassLoader().loadClass(className);
            Intent intent = new Intent(context, clazz);
            if (withExtras) {
                intent.putExtra(EXTRA_RPC_RESTART_COUNT, restartCount);
                intent.putExtra(EXTRA_CORE_SERVICE_FLAG, true);
            }
            context.startService(intent);
            Log.record("唤醒已发起#" + simpleName(className));
            return true;
        } catch (Throwable t) {
            Log.record("唤醒失败#" + simpleName(className) + "：" + t.getMessage());
            return false;
        }
    }

    private static String simpleName(String className) {
        int i = className.lastIndexOf('.');
        return i >= 0 ? className.substring(i + 1) : className;
    }
}
