package io.github.aw1y2z.sesame.keepalive;

import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import io.github.aw1y2z.sesame.R;
import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 保活守护服务（移植 XR 的 GuardService 思路）。
 * <p>跑在模块 App 自己的主进程里（不另开 :guard 进程），常驻前台：
 * <ul>
 *   <li>前台服务 + 常驻通知，START_STICKY，被系统杀掉后由系统拉起；</li>
 *   <li>15 分钟 exact alarm 心跳：服务活着时由 onStartCommand 续挂，
 *       服务死了靠闹钟的 PendingIntent.getForegroundService 拉起；</li>
 *   <li>被划掉时（onTaskRemoved）5 秒自启并重挂心跳；</li>
 *   <li>每次启动都做一次唤醒检查：超过 10 分钟没收到支付宝心跳就尝试唤醒。
 *       唤醒主路是广播（照 XR 的 StartApp 广播 + 进程内起服务，全程不跳前台）；
 *       广播连续失败 {@link KeepAlive#BROADCAST_WAKE_FAIL_THRESHOLD} 次后，
 *       才改走无障碍拉起（会闪一下前台），且记一行明确日志。
 *       两个唤醒开关都关了就不唤醒并记日志。</li>
 * </ul>
 * <p>开关在全局配置 config_common.json（keepAliveEnabled 等），与设置页共用同一份：
 * 关了就停服务并取消闹钟，不再唤醒。
 * <p>本类绝不能引用 hook / rpc / ModelTask 等宿主进程侧的类（见 {@link KeepAlive}）。
 */
public class GuardService extends Service {

    private static final String TAG = GuardService.class.getSimpleName();

    /** 唤醒检查期间持锁的最长时长：只保住一次检查，不长期持有 */
    private static final long WAKE_LOCK_TIMEOUT_MILLIS = 60_000L;

    private PowerManager.WakeLock wakeLock;

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        try {
            startForeground(KeepAlive.NOTIFICATION_ID, buildNotification());
        } catch (Throwable t) {
            Log.err(TAG, "保活#前台服务启动失败:", t);
        }
        Log.other("保活#守护服务启动");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        acquireWakeLock();
        try {
            try {
                startForeground(KeepAlive.NOTIFICATION_ID, buildNotification());
            } catch (Throwable t) {
                Log.err(TAG, "保活#前台服务刷新失败:", t);
            }
            if (!AccountSwitchConfig.isKeepAliveEnabled()) {
                Log.other("保活#开关已关闭，守护服务退出");
                stopGuard(this);
                return START_NOT_STICKY;
            }
            // 守护服务活跃打点：设置页的状态卡据此判断服务是否还活着
            KeepAliveStore.setLastGuardTick(this, System.currentTimeMillis());
            scheduleHeartbeatAlarm(this);
            doWakeCheck();
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.notify(KeepAlive.NOTIFICATION_ID, buildNotification());
                }
            } catch (Throwable t) {
                Log.err(TAG, "保活#通知刷新失败:", t);
            }
            return START_STICKY;
        } finally {
            releaseWakeLock();
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 被划掉就自救：5 秒后拉起来，并重挂 15 分钟心跳（照 XR 的做法）
        scheduleRestartAlarm(this);
        scheduleHeartbeatAlarm(this);
        Log.other("保活#服务被划掉，5 秒后自启");
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ============ 对外入口：BootReceiver 与开关关闭时调用 ============

    /** 启动守护服务（BootReceiver 用；开关在服务里自己读，不合规矩就自己退出） */
    public static void startGuard(Context context) {
        try {
            Intent intent = new Intent(context, GuardService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Throwable t) {
            // Android 12+ 后台启动前台服务受限：改挂 1 分钟后的闹钟再拉起
            // （闹钟下发的 getForegroundService PendingIntent 不受该限制）
            Log.err(TAG, "保活#守护服务启动失败，1 分钟后闹钟重试:", t);
            scheduleDelayedStart(context, 60_000L);
        }
    }

    /** 停服务并取消全部保活闹钟（开关关闭时调用，避免闹钟反复把服务拉起来） */
    public static void stopGuard(Context context) {
        try {
            cancelAlarms(context);
        } catch (Throwable t) {
            Log.err(TAG, "保活#取消闹钟失败:", t);
        }
        try {
            if (context instanceof Service) {
                ((Service) context).stopForeground(Service.STOP_FOREGROUND_REMOVE);
            }
            context.stopService(new Intent(context, GuardService.class));
        } catch (Throwable t) {
            Log.err(TAG, "保活#停服务失败:", t);
        }
    }

    // ============ 闹钟 ============

    /** 15 分钟心跳：ELAPSED_REALTIME_WAKEUP + getForegroundService，服务死了靠它拉起 */
    public static void scheduleHeartbeatAlarm(Context context) {
        scheduleServiceAlarm(context, KeepAlive.REQUEST_CODE_HEARTBEAT,
                SystemClock.elapsedRealtime() + KeepAlive.HEARTBEAT_INTERVAL_MILLIS);
    }

    /** 被划掉后的 5 秒自启 */
    public static void scheduleRestartAlarm(Context context) {
        scheduleServiceAlarm(context, KeepAlive.REQUEST_CODE_RESTART,
                SystemClock.elapsedRealtime() + KeepAlive.RESTART_DELAY_MILLIS);
    }

    /** 延迟拉起服务（启动被系统拒绝时的重试） */
    public static void scheduleDelayedStart(Context context, long delayMillis) {
        scheduleServiceAlarm(context, KeepAlive.REQUEST_CODE_RESTART,
                SystemClock.elapsedRealtime() + delayMillis);
    }

    private static void scheduleServiceAlarm(Context context, int requestCode, long triggerAtElapsed) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            Intent intent = new Intent(context, GuardService.class);
            PendingIntent pi = PendingIntent.getForegroundService(context, requestCode, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                // 精确闹钟权限被收回：降级为非精确闹钟，心跳仍能跑、只是时间不准
                Log.other("保活#无精确闹钟权限，心跳降级为非精确");
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtElapsed, pi);
                return;
            }
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtElapsed, pi);
        } catch (Throwable t) {
            Log.err(TAG, "保活#挂心跳闹钟失败:", t);
        }
    }

    private static void cancelAlarms(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            for (int requestCode : new int[]{KeepAlive.REQUEST_CODE_HEARTBEAT, KeepAlive.REQUEST_CODE_RESTART}) {
                Intent intent = new Intent(context, GuardService.class);
                PendingIntent pi = PendingIntent.getForegroundService(context, requestCode, intent,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                am.cancel(pi);
                pi.cancel();
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#取消闹钟失败:", t);
        }
    }

    // ============ 唤醒检查 ============

    /**
     * 超过 10 分钟没收到支付宝心跳就尝试唤醒；15 分钟内只唤醒一次。
     * <p>唤醒主路是广播：发 {@link KeepAlive#ACTION_WAKE} 给支付宝进程，
     * 进程内 hook 注册的接收器收到后起 LauncherService / RuntimePowerService，
     * 全程不跳前台。广播是 fire-and-forget，成没成要看下次心跳——
     * 心跳恢复时失败计数清零，否则计数 +1；攒够
     * {@link KeepAlive#BROADCAST_WAKE_FAIL_THRESHOLD} 次后，若无障碍可用，
     * 改走无障碍拉起（会闪一下前台）并记一行明确日志。
     * <p>广播只在 hook 已加载、接收器已注册时才有人接。进程已死（冷启动）时
     * 广播没人接，只能等失败计数攒够后走无障碍兜底；装机后第一次重启
     * 由 Muse 经 shell 直接 {@code am startservice} 拉起（模块 App 跨进程
     * 调 startService 会因 exported=false 报 SecurityException，
     * 详见 hook/AlipayWakeHelper 的类注释）。
     * <p>不设 Shizuku/用户服务门控（XR 11-29 当天就死在这步门控上）：
     * 广播直发、失败只记日志、不静默跳过。
     */
    private void doWakeCheck() {
        try {
            long now = System.currentTimeMillis();
            long lastSeen = KeepAliveStore.getLastAlipaySeen(this);
            if (now - lastSeen <= KeepAlive.WAKE_STALE_MILLIS) {
                // 心跳新鲜：说明上次唤醒已生效，广播失败计数清零
                KeepAliveStore.setBroadcastWakeFailCount(this, 0);
                PrivilegeLadder.resetHardPullFails();
                return;
            }
            long lastWake = KeepAliveStore.getLastWakeAttempt(this);
            if (now - lastWake < KeepAlive.WAKE_COOLDOWN_MILLIS) {
                return;
            }
            KeepAliveStatus.Snapshot snap = KeepAliveStatus.snapshot(this);
            if (snap.effectiveWake == KeepAliveStatus.WakeMethod.NONE) {
                Log.other("保活#不唤醒：" + snap.wakeNoneReason);
                return;
            }
            // 先记时间再尝试：失败也算尝试过，避免失败循环里反复拉起
            KeepAliveStore.setLastWakeAttempt(this, now);
            int failCount = KeepAliveStore.getBroadcastWakeFailCount(this);
            boolean accessibilityAvailable = snap.wakeAccessibilityOn
                    && Boolean.TRUE.equals(snap.accessibilityEnabled);
            // 特权阶梯优先：root 后台硬拉主+分身，Shizuku 未启动明确记，无特权才走下面
            if (PrivilegeLadder.tier(this) != PrivilegeLadder.Tier.NONE) {
                PrivilegeLadder.hardPull(this);
                KeepAliveStore.setBroadcastWakeFailCount(this, failCount + 1);
                return;
            }
            if (failCount >= KeepAlive.BROADCAST_WAKE_FAIL_THRESHOLD) {
                if (accessibilityAvailable) {
                    // 后台路连续失败 N 次：进程可能已死、广播没人接，改走最后兜底
                    Log.other("保活#后台唤醒连续失败 " + failCount
                            + " 次，改走无障碍拉起（会闪一下前台）");
                    wakeByAccessibility();
                    return;
                }
                Log.other("保活#后台唤醒连续失败 " + failCount
                        + " 次，无障碍不可用，继续广播唤醒");
            }
            wakeByBroadcast();
            // 广播发没发出去不等于唤醒成功：下次心跳新鲜时计数清零，
            // 否则下次检查时再 +1，攒够阈值就走无障碍兜底
            KeepAliveStore.setBroadcastWakeFailCount(this, failCount + 1);
        } catch (Throwable t) {
            Log.err(TAG, "保活#唤醒检查失败:", t);
        }
    }

    /** 主路：发唤醒广播给支付宝进程（显式定向到宿主包，不跳前台）。 */
    private void wakeByBroadcast() {
        try {
            Intent wake = new Intent(KeepAlive.ACTION_WAKE);
            wake.setPackage(KeepAlive.HOST_PACKAGE_NAME);
            sendBroadcast(wake);
            Log.other("保活#唤醒广播已发（不跳前台）");
        } catch (Throwable t) {
            Log.err(TAG, "保活#唤醒广播发送失败:", t);
        }
    }

    /** 最后兜底：无障碍拉起（会跳前台）。只在后台路连续失败 N 次后走。 */
    private void wakeByAccessibility() {
        try {
            PackageManager pm = getPackageManager();
            Intent launch = pm == null ? null : pm.getLaunchIntentForPackage(KeepAlive.HOST_PACKAGE_NAME);
            if (launch == null) {
                Log.other("保活#无障碍兜底失败：找不到支付宝启动入口");
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            Log.other("保活#无障碍兜底已发起（会闪一下前台）");
        } catch (Throwable t) {
            Log.err(TAG, "保活#无障碍兜底失败:", t);
        }
    }

    // ============ 前台通知 ============

    private void createChannel() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) {
                    return;
                }
                NotificationChannel channel = new NotificationChannel(KeepAlive.CHANNEL_ID, "保活服务",
                        NotificationManager.IMPORTANCE_LOW);
                channel.enableLights(false);
                channel.enableVibration(false);
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#建通知渠道失败:", t);
        }
    }

    private Notification buildNotification() {
        String content = heartbeatText() + " · 唤醒：" + KeepAliveStatus.wakeMethodLabel(KeepAliveStatus.snapshot(this));
        Intent intent = new Intent();
        intent.setClassName(KeepAlive.MODULE_PACKAGE_NAME,
                "io.github.aw1y2z.sesame.ui.miuix.MiuixSettingsActivity");
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, KeepAlive.CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }
        return builder
                .setSmallIcon(R.drawable.logo)
                .setContentTitle("smm｜保活运行中")
                .setContentText(content)
                .setContentIntent(pi)
                .setOngoing(true)
                .setAutoCancel(false)
                .build();
    }

    /** 通知正文：上次支付宝心跳时间（用户一眼能看出保活链是否还活着） */
    private String heartbeatText() {
        try {
            long lastSeen = KeepAliveStore.getLastAlipaySeen(this);
            if (lastSeen <= 0) {
                return "尚未收到支付宝心跳";
            }
            long minutes = Math.max(0, (System.currentTimeMillis() - lastSeen) / 60_000L);
            return "支付宝心跳：" + TimeUtil.getTimeStr(lastSeen) + "（" + minutes + " 分钟前）";
        } catch (Throwable t) {
            return "保活运行中";
        }
    }

    // ============ WakeLock（只保住一次唤醒检查，不长期持有） ============

    @SuppressLint("WakelockTimeout")
    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return;
            }
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG + ":guard");
            wakeLock.acquire(WAKE_LOCK_TIMEOUT_MILLIS);
        } catch (Throwable t) {
            Log.err(TAG, "保活#持 WakeLock 失败:", t);
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Throwable t) {
            // 忽略
        } finally {
            wakeLock = null;
        }
    }
}
