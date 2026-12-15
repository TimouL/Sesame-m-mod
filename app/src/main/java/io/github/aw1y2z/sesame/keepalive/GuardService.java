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
 *   <li>5 分钟 exact alarm 检查（<= 判死阈值 6 分钟）：服务活着时由 onStartCommand 续挂，
 *       服务死了靠闹钟的 PendingIntent.getForegroundService 拉起；</li>
 *   <li>被划掉时（onTaskRemoved）5 秒自启并重挂心跳；</li>
 *   <li>每次启动都做一次唤醒检查：某 user 超过 6 分钟没心跳就按阶梯唤醒它。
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
            // 强停掉无障碍授权的 root 自愈（后台线程跑 su，不堵主线程）
            new Thread(() -> PrivilegeLadder.restoreAccessibilityIfDropped(this),
                    "Sesame-A11yRestore").start();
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
        // 被划掉就自救：5 秒后拉起来，并重挂检查闹钟（照 XR 的做法）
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

    /** 5 分钟检查闹钟：ELAPSED_REALTIME_WAKEUP + getForegroundService，服务死了靠它拉起 */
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
     * 主分身分开判活、分开唤醒：某 user 超过判死阈值没心跳才对它动手，
     * 另一边活着不掩盖它。唤醒走特权阶梯，不被旧的无障碍/闹钟开关门控
     * （旧开关只决定最后是否允许无障碍闪前台）：
     * <ul>
     *   <li>root：硬拉该 user，发起后落盘待验收；下轮心跳仍不新鲜记一次失败，
     *       心跳恢复由 AliveReceiver 清计数；失败满 3 次停手并通知一次，
     *       之后只走广播/无障碍下层，不再硬拉。</li>
     *   <li>Shizuku 不可用：如实记日志+节流通知，立即降级广播/无障碍，不堵下层。</li>
     *   <li>无特权：广播唤醒（只达主应用）；连续失败满阈值后无障碍兜底闪前台，
     *       无障碍开关开着但服务未启动时发通知提醒，不静默。</li>
     * </ul>
     * 档位每轮强制重探：root 刚授权/Shizuku 刚启动下一轮就生效。
     */
    private void doWakeCheck() {
        try {
            long now = System.currentTimeMillis();
            PrivilegeLadder.Tier tier = PrivilegeLadder.tier(this, true);
            KeepAliveStatus.Snapshot snap = KeepAliveStatus.snapshot(this);
            java.util.List<Integer> users = PrivilegeLadder.expectedUsers(this);
            for (int userId : users) {
                checkUser(userId, now, tier, snap);
            }
            // root 到位时守护顺带合并主/分身题库（没 root 各自独立，靠导入导出）
            if (tier == PrivilegeLadder.Tier.ROOT && users.contains(KeepAlive.USER_CLONE)) {
                mergeAnswerBankViaRootAsync();
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#唤醒检查失败:", t);
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean BANK_MERGING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** 后台合并主/分身 answer_bank.json 并回写两边；无变化不写，失败只记日志 */
    private void mergeAnswerBankViaRootAsync() {
        if (!BANK_MERGING.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                java.io.File mainFile = new java.io.File(
                        io.github.aw1y2z.sesame.util.FileUtil.MAIN_DIRECTORY_FILE, "answer_bank.json");
                String mainPath = mainFile.getAbsolutePath();
                String clonePath = mainPath.replace("/emulated/0/", "/emulated/999/");
                if (clonePath.equals(mainPath)) return;
                String cloneText = PrivilegeLadder.runRootCommand("cat '" + clonePath + "'");
                if (cloneText == null || cloneText.trim().isEmpty()) return;
                org.json.JSONObject cloneJson = new org.json.JSONObject(cloneText.trim());
                org.json.JSONObject mainJson = mainFile.isFile()
                        ? new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(
                                mainFile.toPath()), java.nio.charset.StandardCharsets.UTF_8))
                        : new org.json.JSONObject();
                org.json.JSONObject merged =
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerBank.mergeJson(mainJson, cloneJson);
                String mergedCanonical =
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerBank.canonical(merged);
                boolean mainDiff = !mergedCanonical.equals(
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerBank.canonical(mainJson));
                boolean cloneDiff = !mergedCanonical.equals(
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerBank.canonical(cloneJson));
                if (!mainDiff && !cloneDiff) return;
                // 先写主文件（tmp 带 pid 后缀再 rename），再 root 拷到分身并改回分身属主
                java.io.File tmp = new java.io.File(mainFile.getParentFile(),
                        "answer_bank.json." + android.os.Process.myPid() + ".guard.tmp");
                java.nio.file.Files.write(tmp.toPath(),
                        merged.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                if (!tmp.renameTo(mainFile)) {
                    java.nio.file.Files.write(mainFile.toPath(),
                            merged.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    tmp.delete();
                }
                String cloneDir = clonePath.substring(0, clonePath.lastIndexOf('/'));
                String out = PrivilegeLadder.runRootCommand("cp '" + mainPath + "' '" + clonePath
                        + "' && chown $(stat -c %u:%g '" + cloneDir + "') '" + clonePath
                        + "' && chmod 660 '" + clonePath + "'");
                Log.other("题库root合并：主" + mainJson.length() + "条+分身" + cloneJson.length()
                        + "条→合并" + merged.length() + "条，回写分身" + (out != null ? "成功" : "失败"));
            } catch (Throwable t) {
                Log.other("题库root合并失败（不影响保活）：" + t.getMessage());
            } finally {
                BANK_MERGING.set(false);
            }
        }, "Sesame-BankMerge").start();
    }

    private void checkUser(int userId, long now, PrivilegeLadder.Tier tier,
                           KeepAliveStatus.Snapshot snap) {
        String label = PrivilegeLadder.userLabel(userId);
        long lastSeen = KeepAliveStore.getLastAlipaySeen(this, userId);
        if (lastSeen > 0 && now - lastSeen <= KeepAlive.WAKE_STALE_MILLIS) {
            return; // 该 user 心跳新鲜，验收/清计数已由 AliveReceiver 做
        }
        // 待验收的硬拉到这一轮心跳仍不新鲜：记一次失败（落盘）
        long pendingSince = KeepAliveStore.getHardPullPendingSince(this, userId);
        if (pendingSince > 0 && now - pendingSince >= KeepAlive.WAKE_COOLDOWN_MILLIS) {
            KeepAliveStore.setHardPullPendingSince(this, userId, 0L);
            recordHardPullFailure(userId, label, "硬拉后心跳未恢复");
        }
        if (now - KeepAliveStore.getLastWakeAttempt(this, userId)
                < KeepAlive.WAKE_COOLDOWN_MILLIS) {
            return;
        }
        KeepAliveStore.setLastWakeAttempt(this, userId, now);

        if (tier == PrivilegeLadder.Tier.ROOT
                && KeepAliveStore.getHardPullFailCount(this, userId)
                        < PrivilegeLadder.MAX_HARD_PULL) {
            PrivilegeLadder.PullResult result = PrivilegeLadder.hardPullUser(this, userId);
            if (result == PrivilegeLadder.PullResult.INITIATED) {
                KeepAliveStore.setHardPullPendingSince(this, userId, now);
                return;
            }
            if (result == PrivilegeLadder.PullResult.COMMAND_FAILED) {
                recordHardPullFailure(userId, label, "硬拉命令失败");
                return;
            }
            // NOT_ROOT：档位刚变，落到下面降级
        }
        if (tier == PrivilegeLadder.Tier.SHIZUKU) {
            Log.other("保活#Shizuku 不可用（未启动/未授权或未接入），" + label
                    + "降级广播/无障碍唤醒");
            notifyAlertThrottled("shizuku", NOTIFICATION_ID_SHIZUKU,
                    "保活：Shizuku 不可用",
                    "Shizuku 未启动/未授权，已降级广播/无障碍唤醒，不能后台冷启");
        }
        wakeByLowerRungs(userId, label, snap, tier);
    }

    /** 硬拉失败 +1 落盘；满 3 次停手并通知一次（同一轮死亡不重复通知） */
    private void recordHardPullFailure(int userId, String label, String reason) {
        int fails = KeepAliveStore.getHardPullFailCount(this, userId) + 1;
        KeepAliveStore.setHardPullFailCount(this, userId, fails);
        Log.other("保活#" + label + "硬拉失败第 " + fails + "/"
                + PrivilegeLadder.MAX_HARD_PULL + " 次（" + reason + "）");
        if (fails >= PrivilegeLadder.MAX_HARD_PULL
                && !KeepAliveStore.isHardPullExhaustedNotified(this, userId)) {
            KeepAliveStore.setHardPullExhaustedNotified(this, userId, true);
            notifyAlert(NOTIFICATION_ID_HARD_PULL + userId,
                    "保活：" + label + "支付宝拉不起来",
                    "root 硬拉已失败 " + fails + " 次停手，请手动打开" + label + "支付宝");
        }
    }

    /** 阶梯下层：广播唤醒，连续失败满阈值后无障碍兜底（仅主应用可达） */
    private void wakeByLowerRungs(int userId, String label, KeepAliveStatus.Snapshot snap, PrivilegeLadder.Tier tier) {
        if (userId != KeepAlive.USER_MAIN) {
            // 广播/无障碍都只达主应用 user，分身无 root 时如实记+节流通知，不假装已唤醒
            boolean rootExhausted = tier == PrivilegeLadder.Tier.ROOT;
            Log.other("保活#" + label + "心跳已停且" + (rootExhausted ? "root硬拉已停手" : "无 root") + "，广播/无障碍达不到分身，无法冷启");
            notifyAlertThrottled("cloneNoRoot", NOTIFICATION_ID_CLONE,
                    "保活：分身支付宝已停",
                    (rootExhausted ? "root硬拉已停手" : "无 root") + "，广播/无障碍达不到分身，请手动打开分身支付宝");
            return;
        }
        int failCount = KeepAliveStore.getBroadcastWakeFailCount(this, userId);
        boolean accessibilityAvailable = snap.wakeAccessibilityOn
                && Boolean.TRUE.equals(snap.accessibilityEnabled);
        if (failCount >= KeepAlive.BROADCAST_WAKE_FAIL_THRESHOLD) {
            if (accessibilityAvailable) {
                Log.other("保活#后台唤醒连续失败 " + failCount
                        + " 次，改走无障碍拉起（会闪一下前台）");
                wakeByAccessibility();
                return;
            }
            if (snap.wakeAccessibilityOn) {
                // 开关开着但服务没启动：明确通知，不静默继续广播
                Log.other("保活#后台唤醒连续失败 " + failCount
                        + " 次，无障碍服务未启动，继续广播唤醒");
                notifyAlertThrottled("accessibility", NOTIFICATION_ID_ACCESSIBILITY,
                        "保活：无障碍未启动",
                        "无障碍保活服务未启用，后台唤醒失败后没有兜底，请到系统设置开启");
            } else {
                Log.other("保活#后台唤醒连续失败 " + failCount
                        + " 次，无障碍兜底已关闭，继续广播唤醒");
            }
        }
        wakeByBroadcast();
        // 广播发出去不等于唤醒成功：下次心跳新鲜时计数清零，否则继续攒
        KeepAliveStore.setBroadcastWakeFailCount(this, userId, failCount + 1);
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

    // ============ 提醒通知（Shizuku 不可用/无障碍未启动/硬拉停手） ============

    private static final int NOTIFICATION_ID_HARD_PULL = 2010;
    private static final int NOTIFICATION_ID_SHIZUKU = 2020;
    private static final int NOTIFICATION_ID_ACCESSIBILITY = 2021;
    private static final int NOTIFICATION_ID_CLONE = 2022;
    /** 同类提醒最短间隔：6 小时，防每轮检查刷通知 */
    private static final long ALERT_THROTTLE_MILLIS = 6 * 60 * 60_000L;

    private void notifyAlertThrottled(String kind, int id, String title, String text) {
        long now = System.currentTimeMillis();
        if (now - KeepAliveStore.getLastAlertAt(this, kind) < ALERT_THROTTLE_MILLIS) {
            return;
        }
        KeepAliveStore.setLastAlertAt(this, kind, now);
        notifyAlert(id, title, text);
    }

    private void notifyAlert(int id, String title, String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        KeepAlive.CHANNEL_ID + ".alert", "保活提醒",
                        NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(channel);
            }
            Intent intent = new Intent();
            intent.setClassName(KeepAlive.MODULE_PACKAGE_NAME,
                    "io.github.aw1y2z.sesame.ui.miuix.MiuixSettingsActivity");
            PendingIntent pi = PendingIntent.getActivity(this, id, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, KeepAlive.CHANNEL_ID + ".alert")
                    : new Notification.Builder(this).setPriority(Notification.PRIORITY_DEFAULT);
            nm.notify(id, builder
                    .setSmallIcon(R.drawable.logo)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build());
            Log.other("保活#已发提醒通知：" + title);
        } catch (Throwable t) {
            Log.err(TAG, "保活#提醒通知发送失败:", t);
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
            long main = KeepAliveStore.getLastAlipaySeen(this, KeepAlive.USER_MAIN);
            long clone = KeepAliveStore.getLastAlipaySeen(this, KeepAlive.USER_CLONE);
            if (main <= 0 && clone <= 0) {
                return "尚未收到支付宝心跳";
            }
            StringBuilder sb = new StringBuilder("心跳 主");
            sb.append(main > 0 ? TimeUtil.getTimeStr(main) : "无");
            if (clone > 0) {
                sb.append(" · 分身").append(TimeUtil.getTimeStr(clone));
            }
            return sb.toString();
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
