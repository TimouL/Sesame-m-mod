package io.github.aw1y2z.sesame.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 开机 / 升级 / 亮屏后重建保活链（移植 XR 的 BootReceiver）。
 * <p>这里不读开关：开机时读配置可能不可靠（外部存储未就绪、配置缓存未建），
 * 直接起服务，让服务自己读开关决定停留还是退出——跟 XR 的 n12.J/z() 同款做法。
 * <p>LOCKED_BOOT_COMPLETED：本组件没声明 directBootAware，系统不会在锁屏状态下投递，
 * 写在 filter 里只是跟 XR 对齐，实际生效的是 BOOT_COMPLETED（解锁后）。
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = BootReceiver.class.getSimpleName();

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            String action = intent == null ? null : intent.getAction();
            if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
                // 锁屏状态下本应用的组件不会被投递；等 BOOT_COMPLETED 再起
                return;
            }
            if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                    || Intent.ACTION_USER_PRESENT.equals(action)) {
                Log.other("保活#开机重建[" + action + "]，启动守护服务");
                GuardService.startGuard(context);
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#开机重建失败:", t);
        }
    }
}
