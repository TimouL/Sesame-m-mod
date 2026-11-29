package io.github.aw1y2z.sesame.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 支付宝存活心跳接收器（manifest 注册，守护服务死了也能记时间戳）。
 * <p>exported 必须是 true：心跳来自支付宝宿主进程（与模块 App 不同 UID），
 * exported=false 时系统根本不会把跨应用的广播投递进来。
 * 发送方校验：Android 14+ 用 getSentFromPackage() 认支付宝包名；
 * 低版本取不到发送方，直接放行——心跳只带一个时间戳，没有敏感信息，
 * 伪造它最多让一次唤醒晚 10 分钟。
 * <p>收到心跳只写时间戳，不每条记日志（5 分钟一条会刷屏）；
 * 只在首次收到、或与上次间隔超过唤醒阈值（说明刚从死亡中恢复）时记一行。
 */
public class AliveReceiver extends BroadcastReceiver {

    private static final String TAG = AliveReceiver.class.getSimpleName();

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null || !KeepAlive.ACTION_ALIVE.equals(intent.getAction())) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                String from = getSentFromPackage();
                if (from != null && !KeepAlive.HOST_PACKAGE_NAME.equals(from)) {
                    Log.other("保活#心跳来源不可信，已忽略[" + from + "]");
                    return;
                }
            }
            long now = System.currentTimeMillis();
            long prev = KeepAliveStore.getLastAlipaySeen(context);
            KeepAliveStore.setLastAlipaySeen(context, now);
            if (prev <= 0 || now - prev > KeepAlive.WAKE_STALE_MILLIS) {
                Log.other("保活#收到支付宝心跳");
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#心跳接收失败:", t);
        }
    }
}
