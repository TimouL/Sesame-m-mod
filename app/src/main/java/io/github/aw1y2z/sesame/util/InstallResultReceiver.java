package io.github.aw1y2z.sesame.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/**
 * 应用内更新的安装结果接收器（0.1989，照 XR 抓取 2.0.26）。
 * <p>会话安装提交后，系统把结果发到这里：成功报“安装成功”，失败报系统给的
 * 原因，不再静默；需要用户确认时拉起系统确认界面。
 * Manifest 里注册，exported=false，只收本应用的广播。
 */
public class InstallResultReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT =
            "io.github.aw1y2z.sesame.mod.INSTALL_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_INSTALL_RESULT.equals(intent.getAction())) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        context.startActivity(confirm);
                    } catch (Exception e) {
                        Toast.makeText(context, "无法拉起安装确认：" + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                }
                break;
            case PackageInstaller.STATUS_SUCCESS:
                Toast.makeText(context, "安装成功", Toast.LENGTH_LONG).show();
                break;
            default:
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(context, "安装失败："
                                + (msg == null || msg.isEmpty() ? "未知原因" : msg),
                        Toast.LENGTH_LONG).show();
                break;
        }
    }
}
