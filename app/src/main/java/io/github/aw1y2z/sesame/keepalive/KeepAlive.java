package io.github.aw1y2z.sesame.keepalive;

/**
 * 保活服务共用常量（XR GuardService 方案的移植版）。
 * <p>本包只依赖 Android 框架 + 本项目与 Xposed 无关的工具类
 * （{@link io.github.aw1y2z.sesame.data.AccountSwitchConfig}、
 * {@link io.github.aw1y2z.sesame.util.Log}），
 * 绝不能引用 hook / rpc / ModelTask 等宿主进程侧的类——
 * 守护服务跑在模块 App 自己的进程里，那里没有 libxposed，
 * 触达 ApplicationHook 会抛 NoClassDefFoundError。
 */
public final class KeepAlive {

    private KeepAlive() {
    }

    /** 模块 App 自己的包名（须与 build.gradle 的 applicationId + ".mod" 一致） */
    public static final String MODULE_PACKAGE_NAME = "io.github.aw1y2z.sesame.mod";
    /** 宿主（支付宝）包名 */
    public static final String HOST_PACKAGE_NAME = "com.eg.android.AlipayGphone";

    /** 宿主进程发来的存活心跳广播 action：显式定向到模块包 */
    public static final String ACTION_ALIVE = MODULE_PACKAGE_NAME + ".keepalive.ALIVE";

    /** 0.1945：宿主进程配置变更通知广播 action：显式定向到模块包（照 ACTION_ALIVE 的样子）。
     * 宿主在自动拉黑/解禁/预置释放落盘成功后发，UI 收到后重载配置并刷新（见 ConfigChangedReceiver）。
     * 不带 token：内容只是“配置变了 + 哪几项”，无敏感信息；接收方按包名验发送方。 */
    public static final String ACTION_CONFIG_CHANGED = MODULE_PACKAGE_NAME + ".config.CHANGED";

    /** 唤醒广播 action：守护服务发给支付宝进程，显式定向到宿主包。
     * 接收器在支付宝进程里由 hook 动态注册（见 ApplicationHook），
     * 收到后在进程内起 LauncherService / RuntimePowerService，全程不跳前台。 */
    public static final String ACTION_WAKE = HOST_PACKAGE_NAME + ".sesame.WAKE";

    /** 守护服务专用的 SharedPreferences 文件名（仅模块 App 进程内读写） */
    public static final String PREFS_NAME = "keepalive";
    /** 上次收到支付宝心跳的 wall clock（毫秒） */
    public static final String KEY_LAST_ALIPAY_SEEN = "lastAlipaySeen";
    /** 上次尝试唤醒支付宝的 wall clock（毫秒），用于唤醒频控 */
    public static final String KEY_LAST_WAKE_ATTEMPT = "lastWakeAttempt";
    /** 守护服务上次活跃的 wall clock（毫秒）：每次心跳写一次，设置页据此判断服务是否还活着 */
    public static final String KEY_LAST_GUARD_TICK = "lastGuardTick";
    /** 广播唤醒连续失败次数：心跳恢复时清零；攒够阈值就改走无障碍兜底 */
    public static final String KEY_BROADCAST_WAKE_FAIL_COUNT = "broadcastWakeFailCount";

    /** 心跳闹钟间隔：15 分钟（照 XR 的 GuardService 心跳） */
    public static final long HEARTBEAT_INTERVAL_MILLIS = 15 * 60 * 1000L;
    /** 宿主心跳发送间隔：5 分钟 */
    public static final long ALIVE_INTERVAL_MILLIS = 5 * 60 * 1000L;
    /** 超过这么久没收到心跳就判定支付宝已死：10 分钟 */
    public static final long WAKE_STALE_MILLIS = 6 * 60 * 1000L; // 判死提速（2026-12-15），不再等45-60分钟
    /** 两次唤醒尝试的最短间隔：15 分钟，避免循环拉起 */
    public static final long WAKE_COOLDOWN_MILLIS = 5 * 60 * 1000L;
    /** 被划掉后自启的延迟：5 秒（照 XR 的 onTaskRemoved） */
    public static final long RESTART_DELAY_MILLIS = 5 * 1000L;
    /** 广播唤醒连续失败多少次后改走无障碍兜底：3 次（照 XR 的 600 秒 3 次限流数） */
    public static final int BROADCAST_WAKE_FAIL_THRESHOLD = 3;

    /** 0.1945：宿主进程配置变更通知：上次收到 CONFIG_CHANGED 广播的 wall clock（毫秒） */
    public static final String KEY_CONFIG_CHANGED_AT = "configChangedAt";
    /** 0.1945：已处理到的 CONFIG_CHANGED 广播时间戳（毫秒）：前台处理完 / onCreate 静默消费时写 */
    public static final String KEY_CONFIG_CHANGED_HANDLED_AT = "configChangedHandledAt";
    /** 0.1945：CONFIG_CHANGED 广播带的账号 */
    public static final String KEY_CONFIG_CHANGED_USER_ID = "configChangedUserId";
    /** 0.1945：CONFIG_CHANGED 广播带的新增标题（\n 连接） */
    public static final String KEY_CONFIG_CHANGED_ADDED = "configChangedAdded";
    /** 0.1945：CONFIG_CHANGED 广播带的移出标题（\n 连接） */
    public static final String KEY_CONFIG_CHANGED_REMOVED = "configChangedRemoved";
    /** 0.1945：CONFIG_CHANGED 广播带的字段编码（, 连接） */
    public static final String KEY_CONFIG_CHANGED_FIELDS = "configChangedFields";

    /** 守护服务前台通知 id（与宿主侧 NotificationUtil 的 199 区分开） */
    public static final int NOTIFICATION_ID = 1999;
    /** 守护服务通知 channel id */
    public static final String CHANNEL_ID = MODULE_PACKAGE_NAME + ".keepalive";
    /** 心跳/重启闹钟 PendingIntent 的 requestCode */
    public static final int REQUEST_CODE_HEARTBEAT = 1001;
    public static final int REQUEST_CODE_RESTART = 1002;
}
