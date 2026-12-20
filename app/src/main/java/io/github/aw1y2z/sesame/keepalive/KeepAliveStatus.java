package io.github.aw1y2z.sesame.keepalive;

import android.app.AlarmManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.RotationWaitStore;

/**
 * 保活实时状态：开关 + 系统实测（无障碍 / 精确闹钟 / 电池豁免）+ 守护服务心跳。
 * <p>设置页的状态卡与守护服务的唤醒决策共用同一份判定，避免两边各算一套。
 * <p>权限状态用系统 API 实测；查不到的（读异常）如实给 null，界面显示“未知”，不写死。
 */
public final class KeepAliveStatus {

    private KeepAliveStatus() {
    }

    /** 守护服务视为存活的最长静默：两倍检查周期 */
    public static final long GUARD_ALIVE_MILLIS = 2 * KeepAlive.HEARTBEAT_INTERVAL_MILLIS;

    /**
     * 实际生效的唤醒能力（0.1943 起：主路一律是广播唤醒，见 GuardService；
     * 这里只区分“有没有无障碍兜底”——无障碍只是后台路连续失败后的最后手段，
     * 不再是首选唤醒方式）。
     */
    public enum WakeMethod {
        /** 不唤醒（总开关关了，或两个唤醒开关都关了/都不可用） */
        NONE,
        /** 广播唤醒为主，无障碍兜底可用（无障碍开关开且服务已启用） */
        ACCESSIBILITY,
        /** 只有广播唤醒（无障碍开关关了或服务未启用，无兜底） */
        ALARM
    }

    public static final class Snapshot {
        /** 保活服务总开关 */
        public final boolean masterOn;
        /** 无障碍唤醒开关 */
        public final boolean wakeAccessibilityOn;
        /** 闹钟唤醒开关 */
        public final boolean wakeAlarmOn;
        /** 系统无障碍服务是否已启用（null = 查不到，按未知显示） */
        public final Boolean accessibilityEnabled;
        /** 精确闹钟是否可用（null = 查不到，按未知显示；API 31 以下恒为 true） */
        public final Boolean exactAlarmAllowed;
        /** 电池优化是否已豁免（null = 查不到，按未知显示） */
        public final Boolean batteryExempt;
        /** 守护服务两个检查周期内是否有心跳 */
        public final boolean guardAlive;
        /** 本 user 上次收到支付宝心跳的时间（毫秒）；从未收到为 0。
         * 只带本 user：另一边的心跳这份守护收不到，状态卡写它就是编（2026-12-18）。 */
        public final long lastAlipaySeen;
        /** 本进程的 Android user（0 主应用 / 999 分身），显示文案据此写 */
        public final int ownUserId;
        /** 守护服务上次活跃的时间（毫秒）；从未活跃为 0 */
        public final long lastGuardTick;
        /** 当前实际生效的唤醒方式 */
        public final WakeMethod effectiveWake;
        /** effectiveWake == NONE 时不唤醒的原因；否则为 null */
        public final String wakeNoneReason;
        /** 本 user 总开关（启用模块）：TRUE 开 / FALSE 关 / null 未知（宿主没播报过） */
        public final Boolean moduleMasterOn;
        /** 当前账号不在轮换内、等用户点「开始自动切号任务」；没在等时 waiting=false */
        public final RotationWaitStore.Wait rotationWait;

        public Snapshot(boolean masterOn, boolean wakeAccessibilityOn, boolean wakeAlarmOn,
                        Boolean accessibilityEnabled, Boolean exactAlarmAllowed, Boolean batteryExempt,
                        boolean guardAlive, long lastAlipaySeen, long lastGuardTick,
                        WakeMethod effectiveWake, String wakeNoneReason,
                        int ownUserId, Boolean moduleMasterOn,
                        RotationWaitStore.Wait rotationWait) {
            this.masterOn = masterOn;
            this.wakeAccessibilityOn = wakeAccessibilityOn;
            this.wakeAlarmOn = wakeAlarmOn;
            this.accessibilityEnabled = accessibilityEnabled;
            this.exactAlarmAllowed = exactAlarmAllowed;
            this.batteryExempt = batteryExempt;
            this.guardAlive = guardAlive;
            this.lastAlipaySeen = lastAlipaySeen;
            this.lastGuardTick = lastGuardTick;
            this.effectiveWake = effectiveWake;
            this.wakeNoneReason = wakeNoneReason;
            this.ownUserId = ownUserId;
            this.moduleMasterOn = moduleMasterOn;
            this.rotationWait = rotationWait;
        }
    }

    /** 一次取齐全部状态：开关读全局配置，权限走系统 API，心跳读保活 prefs */
    public static Snapshot snapshot(Context context) {
        boolean masterOn = AccountSwitchConfig.isKeepAliveEnabled();
        boolean wakeAccessibilityOn = AccountSwitchConfig.isKeepAliveWakeAccessibilityEnabled();
        boolean wakeAlarmOn = AccountSwitchConfig.isKeepAliveWakeAlarmEnabled();
        Boolean accessibilityEnabled = isAccessibilityServiceEnabled(context);
        Boolean exactAlarmAllowed = canScheduleExactAlarms(context);
        Boolean batteryExempt = isBatteryExempt(context);
        int ownUserId = KeepAlive.ownUserId();
        long lastAlipaySeen = KeepAliveStore.getLastAlipaySeen(context, ownUserId);
        long lastGuardTick = KeepAliveStore.getLastGuardTick(context);
        boolean guardAlive = lastGuardTick > 0
                && System.currentTimeMillis() - lastGuardTick <= GUARD_ALIVE_MILLIS;
        WakeMethod effectiveWake;
        String wakeNoneReason = null;
        // 特权阶梯不被旧的无障碍/闹钟唤醒开关门控：总开关开着，root 硬拉与
        // 广播唤醒恒在；旧开关只决定最后是否允许无障碍闪前台兜底。
        Boolean moduleMasterOn = KeepAliveStore.getMasterEnabled(context, ownUserId);
        if (!masterOn) {
            effectiveWake = WakeMethod.NONE;
            wakeNoneReason = "保活总开关已关闭";
        } else if (Boolean.FALSE.equals(moduleMasterOn)) {
            effectiveWake = WakeMethod.NONE;
            wakeNoneReason = RotationWaitStore.read().waiting
                    ? "当前账号不在轮换内，等待开始自动切号"
                    : "总开关已关闭";
        } else if (moduleMasterOn == null) {
            effectiveWake = WakeMethod.NONE;
            wakeNoneReason = "总开关状态未知";
        } else if (wakeAccessibilityOn && Boolean.TRUE.equals(accessibilityEnabled)) {
            effectiveWake = WakeMethod.ACCESSIBILITY;
        } else {
            effectiveWake = WakeMethod.ALARM;
        }
        return new Snapshot(masterOn, wakeAccessibilityOn, wakeAlarmOn,
                accessibilityEnabled, exactAlarmAllowed, batteryExempt,
                guardAlive, lastAlipaySeen, lastGuardTick, effectiveWake, wakeNoneReason,
                ownUserId, moduleMasterOn, RotationWaitStore.read());
    }

    /** 当前实际生效的唤醒方式文案（设置页状态卡与守护通知共用） */
    public static String wakeMethodLabel(Snapshot snapshot) {
        switch (snapshot.effectiveWake) {
            case ACCESSIBILITY:
                return "阶梯唤醒（无障碍兜底）";
            case ALARM:
                return "阶梯唤醒";
            default:
                return "未启用";
        }
    }

    /**
     * 系统无障碍服务是否已启用：读 Settings.Secure 的已启用服务列表，看里面有没有本服务。
     * <p>比服务自身的静态标志更可靠——静态标志只在服务已连接过的进程里才为 true，
     * 而这里是系统级实测。查不到（读异常）返回 null，不冒充已启用/未启用。
     */
    public static Boolean isAccessibilityServiceEnabled(Context context) {
        try {
            String enabled = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) {
                return null;
            }
            ComponentName cn = new ComponentName(context, KeepAliveAccessibilityService.class);
            return enabled.contains(cn.flattenToString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** 精确闹钟是否可用（API 31 以下无需申请，恒为 true） */
    public static Boolean canScheduleExactAlarms(Context context) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return true;
            }
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return null;
            }
            return am.canScheduleExactAlarms();
        } catch (Throwable t) {
            return null;
        }
    }

    /** smm 自身是否已豁免电池优化 */
    public static Boolean isBatteryExempt(Context context) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                return true;
            }
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return null;
            }
            return pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable t) {
            return null;
        }
    }
}
