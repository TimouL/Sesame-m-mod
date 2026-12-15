package io.github.aw1y2z.sesame.util;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import lombok.Getter;
import io.github.aw1y2z.sesame.R;
import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.keepalive.KeepAlive;

public class NotificationUtil {
    private static Context context;
    /** 任务状态通知 id：199（与官方 M 的 99、XR 的 107 错开） */
    private static final int NOTIFICATION_ID = 199;
    private static final String CHANNEL_ID = "io.github.aw1y2z.sesame.mod.ANTFOREST_NOTIFY_CHANNEL";
    private static NotificationManager mNotifyManager;
    private static Notification.Builder builder;

    @Getter
    private static volatile long lastNoticeTime = 0;
    private static String titleText = "smm 大号";
    private static String contentText = "";
    /** 活跃任务计数，>0 表示有异步任务仍在执行。由 ModelTask 拿到执行槽后 / finally 里增减 */
    private static final AtomicInteger runningCount = new AtomicInteger(0);
    /** 正在执行中的模块任务名（如「森林」「庄园」），用于状态栏展示当前在跑什么 */
    private static final Set<String> runningTasks = ConcurrentHashMap.newKeySet();

    /**
     * 奖励事件通知（XR 式）：拿到有价值奖励时单独发一条提醒，与常驻的状态通知（id 199）互补。
     * <p>id 从 30000 起自增（与 XR 的 20000 起错开），永不覆盖 199/1999；
     * 独立 channel「芝麻粒奖励提醒」（IMPORTANCE_DEFAULT，事件要能提醒到用户）；
     * 标题沿用固定标题机制（smm 大号/小号，事件文本不进标题），事件文本只放内容行 + BigText 展开区；
     * 点完自动消失（autoCancel，与 199 的常驻相反），点击跳目标页（无目标时回落 199 的默认跳转）。
     * <p>无用户开关：与 XR 一致，由模块总开关 gate。
     */
    private static final AtomicInteger rewardIdCounter = new AtomicInteger(30000);
    private static final String REWARD_CHANNEL_ID = "io.github.aw1y2z.sesame.mod.REWARD_NOTIFY_CHANNEL";

    /**
     * mod 自己的 logo：本类代码跑在支付宝进程里，支付宝的 Resources 解不了 mod 的 drawable，
     * 须从 mod 自己的包取资源（getResourcesForApplication）解成 Bitmap。
     * 取不到（如 mod 未装到当前用户）返回 null，调用方回落系统通用图标，保证通知一定能发。
     */
    private static Bitmap modLogoBitmap(Context context) {
        try {
            Resources modRes = context.getPackageManager()
                    .getResourcesForApplication(KeepAlive.MODULE_PACKAGE_NAME);
            return BitmapFactory.decodeResource(modRes, R.drawable.logo);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 给通知换上 mod 自己的 logo：small icon 用 Icon.createWithBitmap（minSdk 26），
     * large icon 直接用 Bitmap。取不到 logo 时回落系统通用图标。
     */
    private static void applyModLogo(Notification.Builder builder, Context context) {
        Bitmap logo = modLogoBitmap(context);
        if (logo != null) {
            builder.setSmallIcon(Icon.createWithBitmap(logo));
            builder.setLargeIcon(logo);
            return;
        }
        builder.setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setLargeIcon(BitmapFactory.decodeResource(context.getResources(), android.R.drawable.sym_def_app_icon));
    }

    public static void notifyReward(String text, String targetAppId) {
        try {
            if (context == null || StringUtil.isEmpty(text)) {
                return;
            }
            NotificationManager nm = mNotifyManager;
            if (nm == null) {
                nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            }
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(REWARD_CHANNEL_ID, "芝麻粒奖励提醒",
                        NotificationManager.IMPORTANCE_DEFAULT);
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
            }
            int id = rewardIdCounter.getAndIncrement();
            String url = "alipays://platformapi/startapp?appId="
                    + (StringUtil.isEmpty(targetAppId) ? "" : targetAppId);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setData(Uri.parse(url));
            PendingIntent pi = PendingIntent.getActivity(context, id, it,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder rb;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                rb = new Notification.Builder(context, REWARD_CHANNEL_ID);
            } else {
                rb = new Notification.Builder(context).setPriority(Notification.PRIORITY_DEFAULT);
            }
            applyModLogo(rb, context);
            rb.setSubText("芝麻粒")
                    .setContentTitle(titleText)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setShowWhen(true)
                    .setAutoCancel(true)
                    .setOngoing(false)
                    .setContentIntent(pi);
            nm.notify(id, rb.build());
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 新一轮开始：清零本轮收取能量。由 {@code ApplicationHook.startMainTask} 在起跳成功时调用。
     * <p>不能用 runningCount==0 判定：模块各自拿执行槽、依次跑，模块之间该值会短暂回到 0。
     */
    public static void startRound() {
        Statistics.resetRoundCollected();
    }

    /**
     * 通知标题同步当前账号的运行模式：小号开关开 = 小号，关 = 大号。
     * <p>标题固定为 {@code smm 大号} 或 {@code smm 小号}（空格分隔，不用 ｜），克数只放内容行/展开区；
     * 与 XR 的“应用名 + 运行模式”同款做法。模式没变时不重复发通知。
     */
    public static void setAccountMode(boolean smallAccount) {
        try {
            String target = "smm " + (smallAccount ? "小号" : "大号");
            if (target.equals(titleText)) {
                return;
            }
            titleText = target;
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    public static void trackTaskStart(String name) {
        if (!StringUtil.isEmpty(name)) {
            runningTasks.add(name);
        }
        runningCount.incrementAndGet();
        updateRunningText();
    }

    public static void trackTaskEnd(String name) {
        // 不再有实例锁串行化，增减来自不同线程 ⇒ 原子操作
        if (runningCount.decrementAndGet() < 0) {
            runningCount.set(0);
        }
        if (!StringUtil.isEmpty(name)) {
            runningTasks.remove(name);
        }
        updateRunningText();
    }

    /**
     * 执行中刷新通知正文：列出当前正在跑的模块任务；全部结束时交由「上次执行」文案。
     */
    private static void updateRunningText() {
        long now = System.currentTimeMillis();
        if (runningTasks.isEmpty()) {
            if (runningCount.get() == 0) {
                updateLastExecText();
            }
            return;
        }
        contentText = "执行中：" + String.join(" / ", runningTasks);
        lastNoticeTime = now;
        sendText();
    }

    public static int getRunningCount() {
        return runningCount.get();
    }

    public static void start(Context context) {
        try {
            NotificationUtil.context = context;
            NotificationUtil.stop();
            titleText = "smm 大号";
            contentText = "启动中";
            mNotifyManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setData(Uri.parse("alipays://platformapi/startapp?appId="));
            PendingIntent pi = PendingIntent.getActivity(context, 0, it,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel notificationChannel = new NotificationChannel(CHANNEL_ID, "芝麻粒能量提醒",
                        NotificationManager.IMPORTANCE_LOW);
                notificationChannel.enableLights(false);
                notificationChannel.enableVibration(false);
                notificationChannel.setShowBadge(false);
                mNotifyManager.createNotificationChannel(notificationChannel);
                builder = new Notification.Builder(context, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(context).setPriority(Notification.PRIORITY_LOW);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builder.setCategory(Notification.CATEGORY_NAVIGATION);
            }
            applyModLogo(builder, context);
            builder
                    .setSubText("芝麻粒")
                    .setAutoCancel(false)
                    .setContentIntent(pi);
            if (io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableOnGoing()) {
                builder.setOngoing(true);
            }
            // 先把标题/正文/展开区填上：否则重载后不跑任务时，状态栏只剩一个没有文字的空通知
            // （正常路径随后会被 setRunning/updateLastExecText 覆盖，这里只是保证不会空）
            applyText();
            Notification mNotification = builder.build();
            if (context instanceof Service) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    mNotifyManager.notify(NOTIFICATION_ID, mNotification);
                } else {
                    ((Service) context).startForeground(NOTIFICATION_ID, mNotification);
                }
            } else {
                mNotifyManager.notify(NOTIFICATION_ID, mNotification);
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    public static void stop() {
        try {
            if (context instanceof Service) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ((Service) context).stopForeground(Service.STOP_FOREGROUND_REMOVE);
                } else {
                    ((Service) context).stopForeground(true);
                }
            } else {
                if (mNotifyManager != null) {
                    mNotifyManager.cancel(NOTIFICATION_ID);
                } else if (context != null) {
                    NotificationManager systemService = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (systemService != null) {
                        systemService.cancel(NOTIFICATION_ID);
                    }
                }
            }
            mNotifyManager = null;
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    public static void updateStatusText(String status) {
        try {
            long forestPauseTime = RuntimeInfo.getInstance().getLong(RuntimeInfo.RuntimeInfoKey.ForestPauseTime);
            if (forestPauseTime > System.currentTimeMillis()) {
                status = "触发异常，等待至" + TimeUtil.getCommonDate(forestPauseTime);
            }
            contentText = status;
            lastNoticeTime = System.currentTimeMillis();
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /** 下次执行时间，由 execDelayedHandler 设置，updateLastExecText 时一并写入 */
    private static volatile long nextExecTime = 0;

    public static void setNextExecTime(long nextExecTime) {
        NotificationUtil.nextExecTime = nextExecTime;
    }

    /**
     * 所有任务完成时调用：更新「上次执行」时间，并写入「下次执行」时间。
     * 由 ModelTask.finally 中 runningCount == 0 时统一触发。
     */
    public static void updateLastExecText() {
        try {
            long now = System.currentTimeMillis();
            String lastPart = "上次执行  " + TimeUtil.getTimeStr(now);
            if (nextExecTime > 0) {
                lastPart += "  下次执行 " + TimeUtil.getTimeStr(nextExecTime);
                nextExecTime = 0;
            }
            contentText = lastPart;
            lastNoticeTime = now;
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 任务运行中持续刷新通知，防止系统因「长时间无更新」将通知折叠/隐藏。
     * 每次调用只更新 lastNoticeTime，不改变文本内容。
     */
    public static void setRunning() {
        try {
            lastNoticeTime = System.currentTimeMillis();
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 展开区里的完整能量行：本轮 / 本日收取能量。
     */
    private static String energyText() {
        return "本轮收取能量 " + Statistics.getRoundCollected() + "g"
                + "  本日收取能量 " + Statistics.getData(Statistics.TimeType.DAY, Statistics.DataType.COLLECTED) + "g";
    }

    /** 把标题/正文/展开区样式应用到 builder（不发通知）；标题固定只写模式，克数在展开区 energyText() 里 */
    private static void applyText() {
        if (builder == null) return;
        builder.setContentTitle(titleText);
        if (!StringUtil.isEmpty(contentText)) {
            builder.setContentText(contentText);
        }
        String bigText = StringUtil.isEmpty(contentText)
                ? energyText()
                : contentText + "\n" + energyText();
        builder.setStyle(new Notification.BigTextStyle().bigText(bigText));
    }

    private static void sendText() {
        if (builder == null || mNotifyManager == null) return;
        try {
            applyText();
            mNotifyManager.notify(NOTIFICATION_ID, builder.build());
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 重载后未执行时刷新一次：只写「等待执行 + 下次执行时间」与能量行。
     * <p>不写「上次执行」——这一轮并没有跑过，写现在的时刻会让人误以为刚执行完。
     */
    public static void updateIdleText() {
        try {
            String text = "等待执行";
            if (nextExecTime > 0) {
                text += "  下次执行 " + TimeUtil.getTimeStr(nextExecTime);
            }
            contentText = text;
            lastNoticeTime = System.currentTimeMillis();
            sendText();
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

}
