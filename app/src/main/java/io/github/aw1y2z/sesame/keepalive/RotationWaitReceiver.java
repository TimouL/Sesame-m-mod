package io.github.aw1y2z.sesame.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 宿主调度器发来的「等待状态变了」广播（manifest 注册，守护服务死了也能刷通知）。
 * 广播本身不带内容，收到就重读 rotation_wait.json 对账通知，
 * 所以伪造它最多让通知多对账一次，造不出假状态。
 * Android 14+ 仍按包名认支付宝，低版本取不到发送方就放行（照 AliveReceiver）。
 */
public class RotationWaitReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null
                    || !RotationWaitNotification.ACTION_WAIT_CHANGED.equals(intent.getAction())) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                String from = getSentFromPackage();
                if (from != null && !KeepAlive.HOST_PACKAGE_NAME.equals(from)) {
                    return;
                }
            }
            RotationWaitNotification.sync(context);
        } catch (Throwable t) {
            Log.err("RotationWaitReceiver", "切号#等待通知对账失败:", t);
        }
    }
}
