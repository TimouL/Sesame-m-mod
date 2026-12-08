package io.github.aw1y2z.sesame.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 0.1945：宿主进程配置变更通知接收器（manifest 注册，进程死了也能记标记）。
 * <p>照 AliveReceiver 的样子：exported 必须是 true（通知来自支付宝宿主进程，与模块 App 不同 UID），
 * Android 14+ 用 getSentFromPackage() 认支付宝包名；低版本取不到发送方，直接放行——
 * 通知只带“配置变了 + 哪几项”，没有敏感信息，伪造它最多让界面多重载一次。
 * <p>收到只写 SharedPreferences 标记（见 {@link ConfigChangeStore}），不碰 UI；
 * 前台页面由动态 receiver 直接处理，onResume 读标记兜底。
 */
public class ConfigChangedReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null || !KeepAlive.ACTION_CONFIG_CHANGED.equals(intent.getAction())) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                String from = getSentFromPackage();
                if (from != null && !KeepAlive.HOST_PACKAGE_NAME.equals(from)) {
                    return;
                }
            }
            long at = intent.getLongExtra("at", System.currentTimeMillis());
            ConfigChangeStore.markChanged(context, at,
                    intent.getStringExtra("userId"),
                    intent.getStringArrayExtra("added"),
                    intent.getStringArrayExtra("removed"),
                    intent.getStringArrayExtra("fieldCodes"));
        } catch (Throwable t) {
            // 记不下来只影响一次横幅提示，不值得抛到调用方
        }
    }
}
