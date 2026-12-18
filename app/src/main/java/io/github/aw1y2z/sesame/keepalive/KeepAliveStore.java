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

    /** 某 user 上次心跳（毫秒）；从未收到返回 0。主分身分开判活只认这个 */
    public static long getLastAlipaySeen(Context context, int userId) {
        try {
            return prefs(context).getLong(KeepAlive.KEY_LAST_ALIPAY_SEEN_PREFIX + userId, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** 记某 user 心跳，并同步合并展示值（取最新一条，供状态卡/通知显示） */
    public static void setLastAlipaySeen(Context context, int userId, long timeMillis) {
        try {
            prefs(context).edit()
                    .putLong(KeepAlive.KEY_LAST_ALIPAY_SEEN_PREFIX + userId, timeMillis)
                    .putLong(KeepAlive.KEY_LAST_ALIPAY_SEEN, timeMillis)
                    .apply();
        } catch (Throwable t) {
            // 同上
        }
    }

    public static void setLastAlipaySeen(Context context, long timeMillis) {
        try {
            prefs(context).edit().putLong(KeepAlive.KEY_LAST_ALIPAY_SEEN, timeMillis).apply();
        } catch (Throwable t) {
            // 记不下来只影响一次唤醒判断，不值得抛到调用方
        }
    }

    /**
     * 该 user 总开关状态：TRUE 开 / FALSE 关 / null 未知（宿主从没播报过）。
     * 以前缺省按开着算，全新 prefs 或宿主只 attach 没初始化时，守护会对一个
     * 总开关可能关着的支付宝硬拉闪前台（2026-12-18）。未知就不动手，
     * 代价是那种状态下进程真死了守护不救，等宿主下次初始化播报了再说。
     */
    public static Boolean getMasterEnabled(Context context, int userId) {
        try {
            String key = KeepAlive.KEY_MASTER_ENABLED_PREFIX + userId;
            return prefs(context).contains(key) ? prefs(context).getBoolean(key, false) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static void setMasterEnabled(Context context, int userId, boolean enabled) {
        try {
            prefs(context).edit().putBoolean(KeepAlive.KEY_MASTER_ENABLED_PREFIX + userId, enabled).apply();
        } catch (Throwable t) {
            // 同上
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

    // ============ 分 user 状态（主 0 / 分身 999 各一份，落盘不丢） ============

    private static int getInt(Context context, String key) {
        try {
            return prefs(context).getInt(key, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static long getLong(Context context, String key) {
        try {
            return prefs(context).getLong(key, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static void putInt(Context context, String key, int value) {
        try {
            prefs(context).edit().putInt(key, value).apply();
        } catch (Throwable t) {
            // 同上
        }
    }

    private static void putLong(Context context, String key, long value) {
        try {
            prefs(context).edit().putLong(key, value).apply();
        } catch (Throwable t) {
            // 同上
        }
    }

    /** 某 user 上次唤醒尝试时间（频控分 user 算，互不挤占） */
    public static long getLastWakeAttempt(Context context, int userId) {
        return getLong(context, KeepAlive.KEY_LAST_WAKE_ATTEMPT + "_" + userId);
    }

    public static void setLastWakeAttempt(Context context, int userId, long timeMillis) {
        putLong(context, KeepAlive.KEY_LAST_WAKE_ATTEMPT + "_" + userId, timeMillis);
    }

    /** 某 user 广播唤醒连续失败次数 */
    public static int getBroadcastWakeFailCount(Context context, int userId) {
        return getInt(context, KeepAlive.KEY_BROADCAST_WAKE_FAIL_COUNT + "_" + userId);
    }

    public static void setBroadcastWakeFailCount(Context context, int userId, int count) {
        putInt(context, KeepAlive.KEY_BROADCAST_WAKE_FAIL_COUNT + "_" + userId, count);
    }

    /** 某 user 硬拉连续失败次数（落盘：守护进程被杀重启后不清零，满 3 停手才算数） */
    public static int getHardPullFailCount(Context context, int userId) {
        return getInt(context, "hardPullFailCount_" + userId);
    }

    public static void setHardPullFailCount(Context context, int userId, int count) {
        putInt(context, "hardPullFailCount_" + userId, count);
    }

    /** 某 user 硬拉已发起、等心跳验收的起始时间；0 = 无待验收 */
    public static long getHardPullPendingSince(Context context, int userId) {
        return getLong(context, "hardPullPendingSince_" + userId);
    }

    public static void setHardPullPendingSince(Context context, int userId, long timeMillis) {
        putLong(context, "hardPullPendingSince_" + userId, timeMillis);
    }

    /** 某 user 硬拉满 3 次停手通知是否已发（同一轮死亡只通知一次，心跳恢复清掉） */
    public static boolean isHardPullExhaustedNotified(Context context, int userId) {
        return getInt(context, "hardPullExhaustedNotified_" + userId) == 1;
    }

    public static void setHardPullExhaustedNotified(Context context, int userId, boolean notified) {
        putInt(context, "hardPullExhaustedNotified_" + userId, notified ? 1 : 0);
    }

    /** 无障碍曾被用户授权启用过（连接成功即记）：强停掉授权后 root 自愈只恢复曾授权的，不替用户首开 */
    public static boolean wasAccessibilityEnabled(Context context) {
        return getInt(context, "accessibilityWasEnabled") == 1;
    }

    public static void setAccessibilityWasEnabled(Context context) {
        putInt(context, "accessibilityWasEnabled", 1);
    }

    /** 某 user 本轮死亡已用掉的无障碍闪前台次数（落盘：守护重启不清，心跳恢复才清） */
    public static int getAccessibilityWakeUsed(Context context, int userId) {
        return getInt(context, "accessibilityWakeUsed_" + userId);
    }

    public static void setAccessibilityWakeUsed(Context context, int userId, int used) {
        putInt(context, "accessibilityWakeUsed_" + userId, used);
    }

    /** 某 user 无障碍预算用完通知是否已发（同一轮死亡只通知一次） */
    public static boolean isAccessibilityExhaustedNotified(Context context, int userId) {
        return getInt(context, "accessibilityExhaustedNotified_" + userId) == 1;
    }

    public static void setAccessibilityExhaustedNotified(Context context, int userId, boolean notified) {
        putInt(context, "accessibilityExhaustedNotified_" + userId, notified ? 1 : 0);
    }

    /** 心跳验收通过：清该 user 硬拉失败计数、待验收与停手通知标记 */
    public static void clearHardPullState(Context context, int userId) {
        try {
            prefs(context).edit()
                    .putInt("hardPullFailCount_" + userId, 0)
                    .putLong("hardPullPendingSince_" + userId, 0L)
                    .putInt("hardPullExhaustedNotified_" + userId, 0)
                    .putInt("accessibilityWakeUsed_" + userId, 0)
                    .putInt("accessibilityExhaustedNotified_" + userId, 0)
                    .apply();
        } catch (Throwable t) {
            // 同上
        }
    }

    /** 某类提醒上次通知时间（Shizuku 不可用/无障碍未启动等，防每轮刷通知） */
    public static long getLastAlertAt(Context context, String kind) {
        return getLong(context, "lastAlertAt_" + kind);
    }

    public static void setLastAlertAt(Context context, String kind, long timeMillis) {
        putLong(context, "lastAlertAt_" + kind, timeMillis);
    }
}
