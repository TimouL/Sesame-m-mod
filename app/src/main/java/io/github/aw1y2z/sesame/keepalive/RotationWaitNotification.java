package io.github.aw1y2z.sesame.keepalive;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import io.github.aw1y2z.sesame.R;
import io.github.aw1y2z.sesame.data.RotationWaitStore;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 「当前账号不在轮换内」的常驻通知，由模块 App 发，不由支付宝进程发。
 *
 * 为什么在模块 App：后台直接弹窗走不通（支付宝进程没有界面令牌），
 * 通知是唯一能把按钮递到用户手里的路；而模块 App 这边有守护服务常驻、
 * 有 manifest 接收器，支付宝被杀了通知还在，按钮点下去请求先落盘、
 * 调度器起来再认。主应用和分身各有一份模块 App，通知各发各的，正文写清是哪边。
 *
 * 用户定案（2026-12-20）：只有一个按钮「开始自动切号任务」；
 * 不点就永远不切，没有超时、没有推迟几分钟再问。通知固定 id 原地更新，
 * 同一状态只提醒一次，之后静默更新；状态变正常通知自己撤。
 *
 * 通知权限没了不许静默失败：记日志说明通知发不出去、去哪看，
 * 切号状态卡和保活状态卡照样显示等待原因（状态在 rotation_wait.json 里，
 * 不靠通知活着）。
 */
public final class RotationWaitNotification {

    /** 固定 id：199 是宿主任务状态、1999 是保活、2010-2022 是保活提醒 */
    public static final int NOTIFICATION_ID = 2030;
    private static final String CHANNEL_ID = KeepAlive.MODULE_PACKAGE_NAME + ".rotation_wait";
    /** 按钮动作：只投给本 App 的 RotationStartReceiver（exported=false，外部发不进来） */
    public static final String ACTION_START_ROTATION =
            KeepAlive.MODULE_PACKAGE_NAME + ".rotation.START";
    /** 宿主调度器 → 模块 App：等待状态变了，过来重读 rotation_wait.json 刷通知 */
    public static final String ACTION_WAIT_CHANGED =
            KeepAlive.MODULE_PACKAGE_NAME + ".rotation.WAIT_CHANGED";

    private static final String KEY_ALERTED_FINGERPRINT = "rotationWaitAlerted";
    private static final String KEY_PERMISSION_LOGGED = "rotationWaitPermissionLogged";

    private RotationWaitNotification() {
    }

    /**
     * 按落盘状态对账通知：等待就挂/更新，不等待就撤。
     * 调度器广播、守护服务每轮检查、按钮点完都调这里，幂等。
     */
    public static void sync(Context context) {
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            RotationWaitStore.Wait wait = RotationWaitStore.read();
            SharedPreferences prefs = context.getSharedPreferences(
                    KeepAlive.PREFS_NAME, Context.MODE_PRIVATE);
            if (!wait.waiting) {
                nm.cancel(NOTIFICATION_ID);
                if (prefs.contains(KEY_ALERTED_FINGERPRINT)) {
                    prefs.edit().remove(KEY_ALERTED_FINGERPRINT)
                            .remove(KEY_PERMISSION_LOGGED).apply();
                }
                return;
            }
            ensureChannel(nm);
            if (!notificationsUsable(nm)) {
                // 降级：通知发不出去就明说，一次等待只记一条，别每轮刷
                String fingerprint = wait.fingerprint();
                if (!fingerprint.equals(prefs.getString(KEY_PERMISSION_LOGGED, ""))) {
                    prefs.edit().putString(KEY_PERMISSION_LOGGED, fingerprint).apply();
                    Log.other("切号#当前账号不在轮换内（" + wait.reasonText()
                            + "），但 smm 的通知权限没开，「开始自动切号任务」按钮挂不出去；"
                            + "切号状态卡里能看到这个状态，开通知权限后按钮会自动补上");
                    android.util.Log.w("SesameRotationWait",
                            "notification permission off, wait state only in status card");
                }
                return;
            }
            String fingerprint = wait.fingerprint();
            boolean alreadyAlerted = fingerprint.equals(
                    prefs.getString(KEY_ALERTED_FINGERPRINT, ""));
            nm.notify(NOTIFICATION_ID, build(context, wait, alreadyAlerted));
            if (!alreadyAlerted) {
                prefs.edit().putString(KEY_ALERTED_FINGERPRINT, fingerprint).apply();
            }
        } catch (Throwable t) {
            Log.err("RotationWaitNotification", "切号#等待通知刷新失败:", t);
        }
    }

    /** 系统层通知开关 + 本渠道开关都得开着，缺一个通知就是白发 */
    private static boolean notificationsUsable(NotificationManager nm) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    && !nm.areNotificationsEnabled()) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = nm.getNotificationChannel(CHANNEL_ID);
                return channel == null
                        || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
            }
            return true;
        } catch (Throwable t) {
            return true;
        }
    }

    private static void ensureChannel(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        if (nm.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "自动切号",
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("当前账号不在轮换内时挂着，等你点「开始自动切号任务」");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    private static Notification build(Context context, RotationWaitStore.Wait wait, boolean silent) {
        String side = KeepAlive.ownUserId() == KeepAlive.USER_CLONE ? "分身" : "主应用";
        String current = wait.label.isEmpty() ? "当前账号" : wait.label;
        String text;
        if (!wait.hasTarget()) {
            text = side + "：" + wait.reasonText() + "（" + current + "）。"
                    + "名单里现在没有能切过去的账号（要切号开关和总开关都开着、"
                    + "有登录记录、没在隔离期），我先停在这儿不切；"
                    + "你把账号配好之后，这条通知会自己更新。";
        } else if (wait.memberCount < 2) {
            text = side + "：" + wait.reasonText() + "（" + current + "），自动切号先停着，"
                    + "不会自己切走。点下面的按钮就切到 " + wait.targetLabel
                    + "；能轮换的账号现在只有这一个，切过去就停在它上面。";
        } else {
            text = side + "：" + wait.reasonText() + "（" + current + "），自动切号先停着，"
                    + "不会自己切走。点下面的按钮就按切号设置切到 " + wait.targetLabel
                    + "，之后照常轮换。";
        }
        if (!wait.note.isEmpty()) {
            text += wait.note;
        }
        Intent open = new Intent();
        open.setClassName(KeepAlive.MODULE_PACKAGE_NAME,
                "io.github.aw1y2z.sesame.ui.miuix.MiuixAccountSwitchActivity");
        PendingIntent contentIntent = PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent start = new Intent(ACTION_START_ROTATION);
        start.setClass(context, RotationStartReceiver.class);
        PendingIntent startIntent = PendingIntent.getBroadcast(context, NOTIFICATION_ID, start,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context).setPriority(Notification.PRIORITY_DEFAULT);
        builder.setSmallIcon(R.drawable.logo)
                .setContentTitle("smm｜当前账号不在轮换内")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(wait.since > 0)
                .addAction(new Notification.Action.Builder(null, "开始自动切号任务", startIntent)
                        .build());
        if (wait.since > 0) {
            builder.setWhen(wait.since);
        }
        if (silent) {
            // 同一状态已经提醒过：原地更新靠 onlyAlertOnce 不再响，
            // 这里再把声音/震动关死（setSilent 是 AndroidX 的，框架 Builder 没有）
            builder.setDefaults(0);
            builder.setSound(null);
            builder.setVibrate(null);
        }
        return builder.build();
    }
}
