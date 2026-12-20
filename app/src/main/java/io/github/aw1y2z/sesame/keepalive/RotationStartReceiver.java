package io.github.aw1y2z.sesame.keepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.github.aw1y2z.sesame.data.RotationWaitStore;
import io.github.aw1y2z.sesame.ui.HostBridge;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.ToastUtil;

/**
 * 常驻通知上「开始自动切号任务」按钮的接收器（exported=false，
 * 只有本 App 自己造的 PendingIntent 能投进来，外部应用伪造不了这次确认）。
 *
 * 点按钮 = 用户明确确认。顺序是先落盘、再广播催调度器：
 * 落盘是事实，广播丢了（支付宝没在跑、没配对、被频控）也不要紧，
 * 调度器每秒 tick 都会查请求文件。请求带 30 分钟有效期，
 * 陈年请求不会在某次进程重启后突然自己切号。
 */
public class RotationStartReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (intent == null
                    || !RotationWaitNotification.ACTION_START_ROTATION.equals(intent.getAction())) {
                return;
            }
            RotationWaitStore.Wait wait = RotationWaitStore.read();
            if (!wait.waiting) {
                // 通知和状态之间差了几秒：状态已经正常了，把通知撤掉，别假装开始了什么
                RotationWaitNotification.sync(context);
                ToastUtil.show(context, "当前账号已经在轮换内了，不用再点");
                return;
            }
            if (!wait.hasTarget()) {
                ToastUtil.show(context, "名单里没有能切过去的账号，先把切号开关和总开关打开");
                Log.other("切号#用户点了开始自动切号，但名单里没有合格账号，没切（"
                        + wait.reasonText() + "）");
                return;
            }
            if (!RotationWaitStore.requestStart(wait.uid)) {
                ToastUtil.show(context, "请求没存下来，请检查存储权限后再点");
                Log.other("切号#开始自动切号的请求落盘失败");
                return;
            }
            // 广播只是催一下；发不出去（没配对/支付宝没在跑）请求文件还在，
            // 调度器一起来、下一个 tick 就认，所以这里不拿广播结果吓用户
            boolean sent = HostBridge.send(context, "startRotation", null, null, false);
            Log.other("切号#用户点了开始自动切号任务，请求已落盘"
                    + (sent ? "并已通知支付宝调度器" : "（广播没发出去，调度器起来后会自己读到）")
                    + "，目标 " + wait.targetLabel);
            ToastUtil.show(context, "好，正在切到 " + wait.targetLabel + "，之后照常轮换");
        } catch (Throwable t) {
            Log.err("RotationStartReceiver", "切号#开始按钮处理失败:", t);
        }
    }
}
