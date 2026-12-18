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
 * 伪造它最多让一次唤醒晚一轮检查。
 * <p>收到心跳只写时间戳，不每条记日志（5 分钟一条会刷屏）；
 * 只在首次收到、或与上次间隔超过唤醒阈值（说明刚从死亡中恢复）时记一行。
 */
public class AliveReceiver extends BroadcastReceiver {

    private static final String TAG = AliveReceiver.class.getSimpleName();

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null || (!KeepAlive.ACTION_ALIVE.equals(intent.getAction())
                    && !KeepAlive.ACTION_MASTER_STATE.equals(intent.getAction()))) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                String from = getSentFromPackage();
                if (from != null && !KeepAlive.HOST_PACKAGE_NAME.equals(from)) {
                    Log.other("保活#心跳来源不可信，已忽略[" + from + "]");
                    return;
                }
            }
            // 心跳带 user；广播只在本 user 内投递，收到的必然是本 user，旧版宿主没带时按本 user 记
            int userId = intent.getIntExtra(KeepAlive.EXTRA_USER_ID, KeepAlive.ownUserId());
            if (KeepAlive.ACTION_MASTER_STATE.equals(intent.getAction())) {
                boolean enabled = intent.getBooleanExtra(KeepAlive.EXTRA_ENABLED, true);
                KeepAliveStore.setMasterEnabled(context, userId, enabled);
                // 刷新守护通知标题（未运行+原因），不等下个检查周期
                try {
                    android.content.Intent svc = new android.content.Intent(context, GuardService.class);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(svc);
                    } else {
                        context.startService(svc);
                    }
                } catch (Throwable ignored) { /* 守护下个周期自会刷新 */ }
                Log.other("保活#" + (userId == KeepAlive.USER_CLONE ? "分身" : "主应用")
                        + "总开关已" + (enabled ? "开启，保活恢复" : "关闭，保活未运行（原因：总开关已关闭）"));
                return;
            }
            // 心跳只证明进程活着，绝不碰总开关状态（2026-12-18）：以前收到心跳就无条件
            // 翻 true，总开关关着、强制执行复活的心跳会把 false 盖掉，守护照样拉。
            // 总开关状态只认 ACTION_MASTER_STATE，宿主初始化两分支都会播报。
            long now = System.currentTimeMillis();
            long prev = KeepAliveStore.getLastAlipaySeen(context, userId);
            KeepAliveStore.setLastAlipaySeen(context, userId, now);
            // 心跳恢复即硬拉验收通过：清该 user 的硬拉失败计数/待验收/已通知标记
            KeepAliveStore.clearHardPullState(context, userId);
            KeepAliveStore.setBroadcastWakeFailCount(context, userId, 0);
            if (prev <= 0 || now - prev > KeepAlive.WAKE_STALE_MILLIS) {
                Log.other("保活#收到支付宝心跳 user=" + userId
                        + (userId == KeepAlive.USER_CLONE ? "（分身）" : "（主应用）"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "保活#心跳接收失败:", t);
        }
    }
}
