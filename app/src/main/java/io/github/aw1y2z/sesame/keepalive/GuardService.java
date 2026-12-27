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
 *   <li>15 分钟 exact alarm 检查：服务活着时由 onStartCommand 续挂，
 *       服务死了靠闹钟的 PendingIntent.getForegroundService 拉起；</li>
 *   <li>被划掉时（onTaskRemoved）5 秒自启并重挂心跳；</li>
 *   <li>每次启动都做一次唤醒检查：本 user 超过 20 分钟没心跳（宿主 5 分钟一发，
 *       4 条全丢）就按阶梯唤醒。只判本 user——广播只在本 user 内投递，
 *       对看不见心跳的 user 动手必然误判（2026-12-18，分身那份天天认定
 *       主应用死了、一天闪前台 84 次）。总开关状态未知或从未见过心跳都不动手。
 *       无障碍一轮死亡最多闪 {@link KeepAlive#ACCESSIBILITY_WAKE_BUDGET} 次，
 *       用完只发广播。</li>
 * </ul>
 * <p>开关在全局配置 config_common.json（keepAliveEnabled 等），与设置页共用同一份：
 * 关了就停服务并取消闹钟，不再唤醒。
 * <p>本类绝不能引用 hook / rpc / ModelTask 等宿主进程侧的类（见 {@link KeepAlive}）。
 */
public class GuardService extends Service {

    private static final String TAG = GuardService.class.getSimpleName();
    private static final java.util.concurrent.atomic.AtomicBoolean A11Y_RESTORING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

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
            // 切号等待通知对账不看保活开关：保活关了，按钮通知也得挂着/撤掉
            RotationWaitNotification.sync(this);
            if (!AccountSwitchConfig.isKeepAliveEnabled()) {
                Log.other("保活#开关已关闭，守护服务退出");
                stopGuard(this);
                return START_NOT_STICKY;
            }
            // 守护服务活跃打点：设置页的状态卡据此判断服务是否还活着
            KeepAliveStore.setLastGuardTick(this, System.currentTimeMillis());
            // 强停掉无障碍授权的 root 自愈（后台线程跑 su，不堵主线程）
            if (A11Y_RESTORING.compareAndSet(false, true)) {
                new Thread(() -> {
                    try {
                        PrivilegeLadder.restoreAccessibilityIfDropped(this);
                    } finally {
                        A11Y_RESTORING.set(false);
                    }
                }, "Sesame-A11yRestore").start();
            }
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

    /** 15 分钟检查闹钟：ELAPSED_REALTIME_WAKEUP + getForegroundService，服务死了靠它拉起 */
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
     * 只判本 user（2026-12-18 三用途拆分）：每份守护只收得到自己 user 的心跳，
     * 主和分身各有一份守护各管各的。没了「主守护 root 拉分身」的跨 user 救援，
     * 但那条救援本来就是假的——看不见分身心跳、活着也判死、硬拉 3 次就停；
     * 真要跨 user 救援得先有跨 user 心跳通道，手动重启仍可跨 user 冷启。
     * 唤醒走特权阶梯，不被旧的无障碍/闹钟开关门控
     * （旧开关只决定最后是否允许无障碍闪前台）：
     * <ul>
     *   <li>root/Shizuku：硬拉本 user，发起后落盘待验收；下轮心跳仍不新鲜记一次失败，
     *       心跳恢复由 AliveReceiver 清计数；失败满 3 次停手并通知一次，
     *       之后只走广播/无障碍下层，不再硬拉。</li>
     *   <li>下层：广播唤醒（本 user 必然可达，分身也一样）；连续失败满阈值后
     *       无障碍兜底闪前台，一轮死亡最多 3 次，用完只广播并通知一次。</li>
     * </ul>
     * 档位每轮强制重探：root 刚授权/Shizuku 刚启动下一轮就生效。
     * 题库合并单独判条件，不跟判活走。
     */
    private void doWakeCheck() {
        try {
            long now = System.currentTimeMillis();
            PrivilegeLadder.Tier tier = PrivilegeLadder.tier(this, true);
            KeepAliveStatus.Snapshot snap = KeepAliveStatus.snapshot(this);
            checkUser(PrivilegeLadder.judgedUser(), now, tier, snap);
            // root 到位时主应用那份守护顺带合并主/分身题库（没 root 各自独立，靠导入导出）
            if (PrivilegeLadder.shouldMergeAnswerBank(this)) {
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
        Boolean master = KeepAliveStore.getMasterEnabled(this, userId);
        if (Boolean.FALSE.equals(master)) {
            // 总开关关了不需要保活，不唤醒。当前号不在轮换内、等用户点按钮时
            // 同样走这里（调度器会播报总开关真状态）：绝不为了「把调度器拉回来切号」
            // 闪前台，用户定的是都等他点按钮，状态卡写清原因就行
            return;
        }
        if (master == null) {
            // 宿主从没播报过总开关（只 attach 没初始化、全新 prefs）：未知不动手，
            // 缺省按开着算正是以前闪前台的一条路。代价是这种状态下进程真死了不救。
            logThrottled("masterUnknown", "保活#" + label
                    + "总开关状态未知（宿主还没初始化播报），不动手");
            return;
        }
        long lastSeen = KeepAliveStore.getLastAlipaySeen(this, userId);
        if (lastSeen <= 0) {
            // 总开关开着却一次心跳都没见过：多半宿主还没真正跑起来过，
            // 只记日志不动手，别对一个没存在过的心跳硬拉
            logThrottled("neverSeen", "保活#" + label + "从未收到心跳，只记录不动手");
            return;
        }
        if (now - lastSeen <= KeepAlive.WAKE_STALE_MILLIS) {
            return; // 本 user 心跳新鲜，验收/清计数已由 AliveReceiver 做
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

        if (tier != PrivilegeLadder.Tier.NONE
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

    /**
     * 阶梯下层：广播唤醒，连续失败满阈值后无障碍兜底。
     * 判活只剩本 user 以后广播和无障碍必然可达（分身那份守护拉的就是分身自己），
     * 以前写死「只有主应用走下层」会让分身整个失去兜底，2026-12-18 一并去掉。
     * 无障碍一轮死亡最多闪 3 次（用户定）：计数落盘、心跳恢复才清，用完只广播
     * 并通知一次。广播失败计数每条路都递增——以前无障碍可用就 return 不计数，
     * 计数恒在 9、闪了 84 次日志上看不出来。
     */
    private void wakeByLowerRungs(int userId, String label, KeepAliveStatus.Snapshot snap, PrivilegeLadder.Tier tier) {
        int failCount = KeepAliveStore.getBroadcastWakeFailCount(this, userId);
        boolean accessibilityAvailable = snap.wakeAccessibilityOn
                && Boolean.TRUE.equals(snap.accessibilityEnabled);
        if (failCount >= KeepAlive.BROADCAST_WAKE_FAIL_THRESHOLD && accessibilityAvailable) {
            int used = KeepAliveStore.getAccessibilityWakeUsed(this, userId);
            if (used < KeepAlive.ACCESSIBILITY_WAKE_BUDGET) {
                KeepAliveStore.setAccessibilityWakeUsed(this, userId, used + 1);
                KeepAliveStore.setBroadcastWakeFailCount(this, userId, failCount + 1);
                Log.other("保活#" + label + "后台唤醒连续失败 " + failCount
                        + " 次，无障碍拉起第 " + (used + 1) + "/"
                        + KeepAlive.ACCESSIBILITY_WAKE_BUDGET + " 次（会闪一下前台）");
                wakeByAccessibility();
                if (used + 1 >= KeepAlive.ACCESSIBILITY_WAKE_BUDGET
                        && !KeepAliveStore.isAccessibilityExhaustedNotified(this, userId)) {
                    KeepAliveStore.setAccessibilityExhaustedNotified(this, userId, true);
                    notifyAlert(NOTIFICATION_ID_ACCESSIBILITY + userId,
                            "保活：" + label + "支付宝拉不起来",
                            "无障碍已闪前台 " + KeepAlive.ACCESSIBILITY_WAKE_BUDGET
                                    + " 次停手，之后只发广播，请手动打开" + label + "支付宝");
                }
                return;
            }
            Log.other("保活#" + label + "无障碍预算已用完（" + used + " 次），只发广播");
        } else if (failCount >= KeepAlive.BROADCAST_WAKE_FAIL_THRESHOLD) {
            if (snap.wakeAccessibilityOn) {
                // 开关开着但服务没启动：明确通知，不静默继续广播
                Log.other("保活#" + label + "后台唤醒连续失败 " + failCount
                        + " 次，无障碍服务未启动，继续广播唤醒");
                notifyAlertThrottled("accessibility", NOTIFICATION_ID_ACCESSIBILITY,
                        "保活：无障碍未启动",
                        "无障碍保活服务未启用，后台唤醒失败后没有兜底，请到系统设置开启");
            } else {
                Log.other("保活#" + label + "后台唤醒连续失败 " + failCount
                        + " 次，无障碍兜底已关闭，继续广播唤醒");
            }
        }
        wakeByBroadcast();
        // 广播发出去不等于唤醒成功：下次心跳新鲜时计数清零，否则继续攒
        KeepAliveStore.setBroadcastWakeFailCount(this, userId, failCount + 1);
    }

    /** 同类只记日志不动手的行节流到 6 小时一条，免得每 15 分钟刷一行 */
    private void logThrottled(String kind, String message) {
        long now = System.currentTimeMillis();
        if (now - KeepAliveStore.getLastAlertAt(this, "log_" + kind) < ALERT_THROTTLE_MILLIS) {
            return;
        }
        KeepAliveStore.setLastAlertAt(this, "log_" + kind, now);
        Log.other(message);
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
                .setContentTitle(io.github.aw1y2z.sesame.data.RotationWaitStore.read().waiting
                        && Boolean.FALSE.equals(
                                KeepAliveStore.getMasterEnabled(this, KeepAlive.ownUserId()))
                        ? "smm｜保活未运行（当前账号不在轮换内，等待开始自动切号）"
                        : Boolean.FALSE.equals(
                                KeepAliveStore.getMasterEnabled(this, KeepAlive.ownUserId()))
                        ? "smm｜保活未运行（原因：总开关已关闭）"
                        : KeepAliveStore.getMasterEnabled(this, KeepAlive.ownUserId()) == null
                                ? "smm｜保活未运行（原因：总开关状态未知）" : "smm｜保活运行中")
                .setContentText(content)
                .setContentIntent(pi)
                .setOngoing(true)
                .setAutoCancel(false)
                .build();
    }

    /** 通知正文：本 user 上次支付宝心跳时间（用户一眼能看出保活链是否还活着）。
     * 只显示本 user——另一边的守护有它自己的通知，这边看不见它的心跳，写了就是编。 */
    private String heartbeatText() {
        try {
            int userId = KeepAlive.ownUserId();
            long seen = KeepAliveStore.getLastAlipaySeen(this, userId);
            if (seen <= 0) {
                return "尚未收到支付宝心跳";
            }
            return "心跳 " + PrivilegeLadder.userLabel(userId) + TimeUtil.getTimeStr(seen);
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
