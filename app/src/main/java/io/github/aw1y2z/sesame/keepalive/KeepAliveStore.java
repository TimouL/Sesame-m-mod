package io.github.aw1y2z.sesame.keepalive;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 保活服务的状态存取：只用模块 App 进程私有的 SharedPreferences，
 * 守护服务、AliveReceiver、无障碍服务三方共用。
 * <p>不走 config_common.json：心跳时间戳是高频更新的运行时状态，
 * 不适合进那个带 1 秒缓存、整份回写的全局配置文件。
 */
public final class KeepAliveStore {

    private KeepAliveStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(KeepAlive.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** 上次收到支付宝心跳的时间（毫秒）；从未收到返回 0 */
    public static long getLastAlipaySeen(Context context) {
        try {
            return prefs(context).getLong(KeepAlive.KEY_LAST_ALIPAY_SEEN, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setLastAlipaySeen(Context context, long timeMillis) {
        try {
            prefs(context).edit().putLong(KeepAlive.KEY_LAST_ALIPAY_SEEN, timeMillis).apply();
        } catch (Throwable t) {
            // 记不下来只影响一次唤醒判断，不值得抛到调用方
        }
    }

    /** 上次尝试唤醒支付宝的时间（毫秒）；从未尝试返回 0 */
    public static long getLastWakeAttempt(Context context) {
        try {
            return prefs(context).getLong(KeepAlive.KEY_LAST_WAKE_ATTEMPT, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setLastWakeAttempt(Context context, long timeMillis) {
        try {
            prefs(context).edit().putLong(KeepAlive.KEY_LAST_WAKE_ATTEMPT, timeMillis).apply();
        } catch (Throwable t) {
            // 同上
        }
    }

    /** 守护服务上次活跃的时间（毫秒）：每次心跳写一次；从未活跃返回 0 */
    public static long getLastGuardTick(Context context) {
        try {
            return prefs(context).getLong(KeepAlive.KEY_LAST_GUARD_TICK, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setLastGuardTick(Context context, long timeMillis) {
        try {
            prefs(context).edit().putLong(KeepAlive.KEY_LAST_GUARD_TICK, timeMillis).apply();
        } catch (Throwable t) {
            // 同上
        }
    }

    /** 广播唤醒连续失败次数；从未失败返回 0 */
    public static int getBroadcastWakeFailCount(Context context) {
        try {
            return prefs(context).getInt(KeepAlive.KEY_BROADCAST_WAKE_FAIL_COUNT, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void setBroadcastWakeFailCount(Context context, int count) {
        try {
            prefs(context).edit().putInt(KeepAlive.KEY_BROADCAST_WAKE_FAIL_COUNT, count).apply();
        } catch (Throwable t) {
            // 同上
        }
    }
}
