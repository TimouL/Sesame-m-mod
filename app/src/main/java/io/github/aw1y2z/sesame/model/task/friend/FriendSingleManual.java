package io.github.aw1y2z.sesame.model.task.friend;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.aw1y2z.sesame.entity.UserEntity;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 单向好友手动删除（2026-12-27 定稿）：不进轮次/执行弹窗，页面手动刷新勾选确认后
 * 后台线程逐个删，间隔 5–8 秒，风控立即停，连续失败 3 次停，账号变化停。
 * 名单缓存按账号存 config/friend-single-&lt;uid&gt;.txt，每行 userId\t昵称\taccount。
 */
public final class FriendSingleManual {
    public static final String ACTION_STOP = "com.eg.android.AlipayGphone.sesame.friendSingle.stop";
    private static final int NOTIFY_ID = 0x46524945;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile boolean stopRequested;

    private FriendSingleManual() {
    }

    private static File markerFile(String uid) {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, "friend-single-running-" + uid + ".txt");
    }

    public static File cacheFile(String uid) {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, "friend-single-" + uid + ".txt");
    }

    /** 刷新单向名单写缓存，返回人数；只检测不删除。 */
    public static int refresh(String uid) {
        try {
            if (!RUNNING.get() && markerFile(uid).isFile()) {
                Log.record("单向好友👋上轮删除中断（进程被杀或重启），不自动续删，请重新确认");
                Files.deleteIfExists(markerFile(uid).toPath());
            }
            UserIdMap.initUser(uid);
            StringBuilder sb = new StringBuilder();
            int count = 0;
            for (UserEntity ue : UserIdMap.getUserEntityCollection()) {
                Integer fs = ue.getFriendStatus();
                if (fs == null || fs != 1) {
                    sb.append(ue.getUserId()).append('\t')
                            .append(ue.getShowName() == null ? "" : ue.getShowName().replace('\t', ' '))
                            .append('\t')
                            .append(ue.getAccount() == null ? "" : ue.getAccount())
                            .append('\n');
                    count++;
                }
            }
            Files.write(cacheFile(uid).toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            Log.record("单向好友👋手动刷新：单向" + count + "人");
            return count;
        } catch (Throwable t) {
            Log.printStackTrace("FriendSingleManual", t);
            return -1;
        }
    }

    public static void stop() {
        stopRequested = true;
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    /** 后台删除勾选名单；已在跑返回 false。 */
    public static boolean startDelete(String uid, List<String[]> targets) {
        if (targets == null || targets.isEmpty() || !RUNNING.compareAndSet(false, true)) {
            return false;
        }
        stopRequested = false;
        try {
            Files.write(markerFile(uid).toPath(),
                    String.valueOf(targets.size()).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
        Thread thread = new Thread(() -> {
            int success = 0;
            int failed = 0;
            int consecutiveFail = 0;
            String endReason = "完成";
            try {
                notifyProgress(uid, success, failed, targets.size(), true, false);
                for (int idx = 0; idx < targets.size(); idx++) {
                    String[] target = targets.get(idx);
                    if (stopRequested) {
                        endReason = "已停止";
                        break;
                    }
                    if (!uid.equals(UserIdMap.getCurrentUid())) {
                        endReason = "账号已切换，已停止";
                        break;
                    }
                    String userId = target[0];
                    String name = target.length > 1 ? target[1] : "";
                    String account = target.length > 2 ? target[2] : "";
                    boolean risk = false;
                    boolean ok = false;
                    try {
                        String res = FriendManageRpcCall.handleFriendship(userId, account);
                        JSONObject jo = new JSONObject(res);
                        String text = res == null ? "" : res;
                        risk = jo.optInt("error", 0) == 1009
                                || text.contains("访问被拒绝") || text.contains("频繁")
                                || text.contains("稍候") || text.contains("验证码")
                                || text.contains("风控");
                        ok = Boolean.TRUE.equals(MessageUtil.checkResultCode("FriendSingleManual", jo))
                                || jo.optBoolean("success");
                    } catch (Throwable t) {
                        Log.printStackTrace("FriendSingleManual", t);
                    }
                    if (ok) {
                        success++;
                        consecutiveFail = 0;
                        UserIdMap.remove(userId);
                        Log.other("单向好友👋手动删除[" + name + "]成功");
                    } else {
                        failed++;
                        consecutiveFail++;
                        Log.record("单向好友👋手动删除[" + name + "]失败");
                    }
                    notifyProgress(uid, success, failed, targets.size(), true, false);
                    if (risk) {
                        endReason = "遇风控已停止";
                        break;
                    }
                    if (consecutiveFail >= 3) {
                        endReason = "连续失败3次已停止";
                        break;
                    }
                    if (idx < targets.size() - 1) {
                        TimeUtil.sleep(5000L + (long) (Math.random() * 3000));
                    }
                }
            } finally {
                RUNNING.set(false);
                try {
                    Files.deleteIfExists(markerFile(uid).toPath());
                } catch (Throwable ignored) {
                }
                int remain = uid.equals(UserIdMap.getCurrentUid()) ? refresh(uid) : -1;
                Log.other("单向好友👋手动删除" + endReason + "：成功" + success
                        + "，失败" + failed + "，剩余单向" + Math.max(remain, 0) + "人");
                notifyProgress(uid, success, failed, targets.size(), false, true, endReason, remain);
            }
        }, "Sesame-FriendSingleDelete");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    private static void notifyProgress(String uid, int success, int failed, int total,
                                       boolean running, boolean alert) {
        notifyProgress(uid, success, failed, total, running, alert, null, -1);
    }

    private static void notifyProgress(String uid, int success, int failed, int total,
                                       boolean running, boolean alert,
                                       String endReason, int remain) {
        try {
            Context ctx = ApplicationHook.getContext();
            if (ctx == null) {
                return;
            }
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            String channelId = "sesame_friend_single";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(new NotificationChannel(
                        channelId, "单向好友删除",
                        NotificationManager.IMPORTANCE_DEFAULT));
            }
            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(ctx, channelId)
                    : new Notification.Builder(ctx);
            builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("单向好友删除" + (running ? "进行中" : "已结束") + " · " + accountLabel(uid))
                    .setContentText((endReason == null ? "" : endReason + "；") + "成功" + success + "，失败" + failed + "，共" + total + "人" + (remain >= 0 ? "，剩余单向" + remain + "人" : ""))
                    .setOngoing(false)
                    .setOnlyAlertOnce(!alert);
            if (running) {
                Intent stop = new Intent(ACTION_STOP);
                stop.setPackage(ctx.getPackageName());
                PendingIntent pi = PendingIntent.getBroadcast(ctx, 1, stop,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止任务", pi);
            }
            nm.notify(NOTIFY_ID, builder.build());
        } catch (Throwable ignored) {
        }
    }

    private static String accountLabel(String uid) {
        try {
            String name = UserIdMap.getShowName(uid);
            if (name != null && !name.isEmpty()) {
                return name;
            }
        } catch (Throwable ignored) {
        }
        return uid != null && uid.length() > 4 ? "账号…" + uid.substring(uid.length() - 4) : "账号";
    }

    /** 从缓存按勾选 id 组装目标名单。 */
    public static List<String[]> targetsFromCache(String uid, List<String> ids) {
        List<String[]> out = new ArrayList<>();
        try {
            File f = cacheFile(uid);
            if (!f.isFile()) {
                return out;
            }
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                String[] parts = line.split("\t", -1);
                if (parts.length >= 1 && ids.contains(parts[0])) {
                    out.add(parts);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
