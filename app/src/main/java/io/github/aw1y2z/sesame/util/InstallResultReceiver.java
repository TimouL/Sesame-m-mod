package io.github.aw1y2z.sesame.util;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

/**
 * 应用内更新的安装结果接收器（0.1989，照 XR 抓取 2.0.26）。
 * <p>会话安装提交后，系统把结果发到这里：成功报“安装成功”，失败报系统给的
 * 原因，不再静默；需要用户确认时拉起系统确认界面。
 * Manifest 里注册，exported=false，只收本应用的广播。
 * <p>0.1990（同 XR 2.0.28）：① 收到任何结果都记一笔（AppUpdateInstaller.
 * markInstallResult），看门狗靠它判断提交后有没有回音；② 确认界面打不开时
 * （最常见是应用已切后台、后台启动被限制）改发一条通知，点通知就能打开
 * 安装确认，不再静默卡住。通知渠道 smm_update_install，点通知后自动消失。
 */
public class InstallResultReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT =
            "io.github.aw1y2z.sesame.mod.INSTALL_RESULT";

    private static final String NOTIFY_CHANNEL_ID = "smm_update_install";
    private static final int NOTIFY_ID_CONFIRM = 1001;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_INSTALL_RESULT.equals(intent.getAction())) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                AppUpdateInstaller.markInstallResult(context, sessionId,
                        "PENDING_USER_ACTION");
                Intent confirm;
                if (Build.VERSION.SDK_INT >= 33) {
                    confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
                } else {
                    confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        context.startActivity(confirm);
                    } catch (Exception e) {
                        // 后台启动被限制时改发通知，点通知打开安装确认。
                        AppUpdateInstaller.logInstallStep(context,
                                "confirm launch failed: " + e + ", posting notification");
                        postConfirmNotification(context, confirm);
                        Toast.makeText(context, "安装确认被系统拦住了，已发通知，点通知继续安装",
                                Toast.LENGTH_LONG).show();
                    }
                }
                break;
            case PackageInstaller.STATUS_SUCCESS:
                AppUpdateInstaller.markInstallResult(context, sessionId, "SUCCESS");
                Toast.makeText(context, "安装成功", Toast.LENGTH_LONG).show();
                break;
            default:
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                AppUpdateInstaller.markInstallResult(context, sessionId,
                        "FAILURE" + (msg == null || msg.isEmpty() ? "" : ": " + msg));
                Toast.makeText(context, "安装失败："
                                + (msg == null || msg.isEmpty() ? "未知原因" : msg),
                        Toast.LENGTH_LONG).show();
                break;
        }
    }

    /** 确认界面打不开时发通知：点通知打开安装确认（后台也能点）。 */
    private void postConfirmNotification(Context context, Intent confirm) {
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        NOTIFY_CHANNEL_ID, "应用更新安装",
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription("新版本下载后需要确认安装时提醒");
                nm.createNotificationChannel(channel);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent content = PendingIntent.getActivity(
                    context, NOTIFY_ID_CONFIRM, confirm, flags);
            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new Notification.Builder(context, NOTIFY_CHANNEL_ID);
            } else {
                builder = new Notification.Builder(context);
            }
            int icon = context.getApplicationInfo().icon;
            if (icon == 0) {
                icon = android.R.drawable.ic_dialog_info;
            }
            builder.setSmallIcon(icon)
                    .setContentTitle("Sesame-M 有新版待安装")
                    .setContentText("点此打开安装确认")
                    .setContentIntent(content)
                    .setAutoCancel(true);
            nm.notify(NOTIFY_ID_CONFIRM, builder.build());
        } catch (Exception ignored) {
        }
    }
}
