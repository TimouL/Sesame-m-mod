package io.github.aw1y2z.sesame.hook;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.aw1y2z.sesame.data.AccountConfigProbe;
import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.RotationWaitStore;
import io.github.aw1y2z.sesame.data.AccountSwitchState;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.hook.accountswitch.RotationRules;
import io.github.aw1y2z.sesame.hook.accountswitch.SwitchPlanner;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.RunGeneration;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 自动切换登录账号调度器（状态机实现）。
 *
 * 设计要点（与早期实现的差异）：
 *   1. 规划与执行分离：切号顺序、目标选择由纯逻辑 {@link SwitchPlanner} 决定；
 *      本类只负责状态机、时序与宿主交互。
 *   2. 运行时状态落盘（{@link AccountSwitchState}）：轮次等待起点、定时触发记录、
 *      失败计数、账号隔离、全局熔断都跨进程保存，宿主重启后按事实恢复。
 *   3. 登录态只有一个事实来源：支付宝账号服务实时读到的 uid。模块内存里的
 *      「当前账号」只是缓存；看门狗每 15 秒对账一次，不一致就按实际账号重载，
 *      切号迟到落地、人工切号都不会造成串号运行。
 *   4. 防串号靠账号纪元：切号开始时推进 {@link RunGeneration} 的全局纪元，
 *      旧账号的任务线程在下一个检查点（sleep/RPC 入口）自动作废，
 *      不再只依赖「等旧线程退出」的时间窗口。
 *   5. 失败分类处理：桥层把切号结果分成已受理/需手动登录/被拒/方法缺失/异常，
 *      需手动登录的账号被隔离（等人工登录后自动解除），单账号连续失败 3 次隔离 1 小时，
 *      全局连续失败 5 次熔断 2 小时；普通失败指数退避，不再每 60 秒无限重试。
 *   6. 切号确认超时不等于失败：进入「未知态」，任务保持暂停并持续对账，
 *      落地到目标就继续加载，落到别处就按实际账号恢复，最长 5 分钟。
 *
 * 轮换资格（2026-12-20 用户定案）：
 *   自动轮换只在总开关开着的号之间切，目标资格含总开关，读不到配置按关；
 *   当前号不在轮换内时（未参与/总开关关/手动切过来的，一律同等）挂常驻通知，
 *   永远不自己切走、不超时自动切——用户原话「都等我点按钮」。定时点在等待期间
 *   同样跳过（那也是自己切）。等待检查在 tick 最前面、独立于任务是否跑起来，
 *   所以总开关关的号上初始化提前返回也走得到这里，不再无日志卡死。
 *
 * 切号顺序与轮次语义（用户配置层面的约定，不变）：
 *   按 config_common.json 的账号列表顺序循环；常态保持账号挪到一轮末尾收尾，
 *   轮次等待从切入它那一刻起算，期间它继续按自己的执行间隔跑任务但不切号；
 *   定时切号到点后立即终止当前任务，20 秒后切到常态保持账号执行一轮。
 */
public final class AccountSwitchController {

    public interface Host {
        String currentUid();

        /** 内存配置加载的是哪个号（currentUid 是实际登录号，两者手动切号后会短暂不一致） */
        String loadedUid();

        boolean isReadyForSwitch();

        /** 初始化指定账号；startMain=false 时只加载配置，不启动任务 */
        boolean initialize(String uid, boolean startMain);

        void pause();

        void resume();

        /** 等待状态已落盘，通知模块 App 过来刷常驻通知（广播丢了守护也会对账） */
        void onRotationWaitChanged();

        /** 播报当前号总开关给守护：等待期间进程没心跳，守护别误判死亡闪前台 */
        void onCurrentMasterState(boolean enabled);
    }

    /** 调度阶段。阶段迁移只发生在 tick 与切换流程里，onAccountRunStarted 不迁移阶段 */
    private enum Phase {
        /** 正常运行，监控任务完成情况 */
        RUNNING,
        /** 一次切换流程正在执行（静默/请求/确认/加载） */
        SWITCHING,
        /** 切号请求已受理但确认超时，登录态未知，持续对账中 */
        CONFIRMING,
        /** 坐在常态保持账号上等轮次间隔结束 */
        ROUND_WAIT,
        /** 今日切号轮次已达上限，停在轮收尾账号上等到午夜 00:00 再开始下一轮 */
        CAP_WAIT,
        /** 当前账号不在轮换内，挂着通知等用户点「开始自动切号任务」；不阻塞任何线程 */
        WAITING_USER
    }

    private static final String TAG = "AccountSwitch";

    /** 任务刚结束时留一点缓冲，避免任务链切换间隙误判为全部完成 */
    private static final long IDLE_GRACE_MILLIS = 5_000L;
    private static final long SWITCH_POLL_INTERVAL_MILLIS = 500L;
    /** 切号确认等待：支付宝风控/网络慢时落地可能超过 20 秒，给到 120 秒 */
    private static final long CONFIRM_TIMEOUT_MILLIS = 120_000L;
    /** 确认超时后未知态的最长对账时间，之后按实际账号恢复 */
    private static final long CONFIRM_UNKNOWN_MILLIS = 5 * 60_000L;
    /** 普通失败的基础重试间隔（指数退避的起点） */
    private static final long FAILED_RETRY_MILLIS = 60_000L;
    /** 指数退避上限 */
    private static final long BACKOFF_CAP_MILLIS = 30 * 60_000L;
    /** 单账号连续失败达到该次数后隔离 */
    private static final int ACCOUNT_FAILURE_BUDGET = 3;
    /** 隔离时长：普通连续失败 */
    private static final long QUARANTINE_REPEATED_MILLIS = 60 * 60_000L;
    /** 隔离时长：需要手动登录（实际由看门狗在检测到手动登录后提前解除） */
    private static final long QUARANTINE_MANUAL_MILLIS = 30L * 24 * 60 * 60_000L;
    /** 全局连续失败达到该次数后熔断 */
    private static final int GLOBAL_FAILURE_BUDGET = 5;
    /** 全局熔断时长（方法缺失也用这个时长） */
    private static final long GLOBAL_DISABLE_MILLIS = 2 * 60 * 60_000L;
    /** 看门狗对账间隔 */
    private static final long WATCHDOG_INTERVAL_MILLIS = 15_000L;
    /** 任务长时间未结束时输出卡点诊断的阈值 */
    private static final long STUCK_DIAGNOSE_MILLIS = 60_000L;
    /** 轮次等待期间输出等待状态的间隔 */
    private static final long ROUND_WAIT_LOG_INTERVAL_MILLIS = 30 * 60_000L;
    /** 账号列表不足时补充读取支付宝账号的最小间隔 */
    private static final long ACCOUNT_SYNC_INTERVAL_MILLIS = 30_000L;
    /** 账号列表够用时的定期复核间隔：新登录的账号会自动追加到列表末尾 */
    private static final long ACCOUNT_RESYNC_INTERVAL_MILLIS = 30 * 60_000L;
    /** 启动后延迟读取支付宝账号，等宿主框架就绪，避免和宿主启动流程抢服务 */
    private static final long STARTUP_SYNC_DELAY_MILLIS = 10_000L;
    /** 进程启动后的冷却时间，期间不切号，避免干扰支付宝自身的启动/登录流程 */
    private static final long STARTUP_SETTLE_MILLIS = 60_000L;
    /** 两次切号之间的最小间隔，避免任务很快结束时连续调用宿主登录接口 */
    private static final long MIN_SWITCH_GAP_MILLIS = 60_000L;
    /**
     * 切号前等待旧账号任务真正退出的超时。
     * <p>退出是协作式的（检查点作废），等不到也不硬卡：账号纪元已推进，
     * 旧线程即使还活着也发不出 RPC。
     */
    private static final long WAIT_TASK_STOPPED_MILLIS = 30_000L;
    /** 定时切号：终止当前任务后到切换之间的固定间隔（20 秒） */
    private static final long SCHEDULE_SWITCH_DELAY_MILLIS = 20_000L;
    /** 定时切号失败后的最大重试次数（每次间隔 FAILED_RETRY_MILLIS） */
    private static final int SCHEDULED_MAX_RETRY = 3;
    /** 定时点在停机期间错过后的最长补触发窗口，超过则跳过该时间点 */
    private static final long SCHEDULE_CATCHUP_MILLIS = 10 * 60_000L;
    /** 定时检查基准落盘的最短间隔（触发时立即落盘，平时节流） */
    private static final long STATE_PERSIST_INTERVAL_MILLIS = 60_000L;
    /** 轮换资格复查间隔：读实际账号要反射，不必每秒；按钮请求倒是每 tick 都看 */
    private static final long MEMBERSHIP_CHECK_INTERVAL_MILLIS = 5_000L;
    /** 等待期间宿主账号列表缓存：算合格目标用，30 秒内的登录变化下轮自然跟上 */
    private static final long HOST_MAP_CACHE_MILLIS = 30_000L;
    /** 总开关重新打开后补加载的最小间隔，防初始化失败时每 tick 重试 */
    private static final long RELOAD_RETRY_INTERVAL_MILLIS = 30_000L;

    private static final Object LOCK = new Object();

    private static volatile Host host;
    private static volatile Phase phase = Phase.RUNNING;
    /** 任务是否被保持停止（切号中/未知态）；ApplicationHook 据此决定是否启动新一轮任务 */
    private static volatile boolean tasksHeld;
    /** 是否有切换流程正在执行（流程串行化，同一时刻最多一个） */
    private static volatile boolean flowActive;
    /** 演练模式：已为当前真实任务轮次出过计划，等下一轮任务开始后再继续推演 */
    private static volatile boolean dryRunAwaitingRun;
    private static volatile long runStartTime;
    private static volatile long tasksStartedAt;
    private static volatile long idleSince;
    private static volatile long nextAttemptAt;
    /** 本账号是否已经输出过「等待切号间隔」的提示，避免重复刷日志 */
    private static volatile boolean intervalWaitLogged;
    /** 是否已经输出过「可切号账号不足 2 个」的提示，避免每秒刷日志 */
    private static volatile boolean switchPauseLogged;
    /** 上限等待时停留的轮收尾账号（保持账号，或保持账号不可用时的回绕收尾点） */
    private static volatile String capWaitUid;
    /** 上一次输出轮次等待状态的时间 */
    private static volatile long roundWaitLastLogAt;
    /** 轮次等待结束时刻 */
    private static volatile long resumeAt;
    /** 轮次等待结束后计划切入的账号（仅用于日志，真正目标由流程按最新配置重算） */
    private static volatile String pendingTargetUid;
    private static volatile long lastAccountSync;
    private static volatile long lastSwitchEndAt;
    private static volatile long processStartAt;
    /** 有待执行的定时切号（已触发、未执行） */
    private static volatile boolean scheduledPending;
    /** 定时切号计划执行时刻 */
    private static volatile long scheduledFireAt;
    /** 定时切号在切换流程进行中触发：流程在步骤边界让路 */
    private static volatile boolean scheduledPreempt;
    /** 定时切号失败后的重试计数，成功后清零 */
    private static volatile int scheduledRetryCount;
    // 未知态对账信息（CONFIRMING 阶段）
    private static volatile String confirmFromUid;
    private static volatile String confirmTargetUid;
    private static volatile boolean confirmArrivingHold;
    /** 未知态对账用的轮次结束标记（与 confirmArrivingHold 同一批次设定） */
    private static volatile boolean confirmRoundEnd;
    private static volatile long confirmDeadline;
    private static volatile String lastConfirmActual;
    private static volatile boolean confirmHandling;
    // 看门狗与诊断
    private static volatile long lastWatchdogAt;
    private static volatile long unfinishedSince;
    private static volatile String lastDiagnosedReason;
    private static volatile long lastStatePersistAt;
    private static volatile boolean disabledBaselineSynced;
    /** 上次实际看到的登录账号：变了就清运行标志，手动切号的残留标志到此为止 */
    private static volatile String observedUid;
    /** 切号等待间隔锚点：这个号任务第一次跑完那一刻，再跑几轮都不挪（见 RotationRules） */
    private static volatile long intervalAnchorAt;
    private static volatile long lastMembershipCheckAt;
    private static volatile RotationWaitStore.Wait currentWait = RotationWaitStore.notWaiting();
    private static volatile long waitingSince;
    private static volatile Map<String, AlipayAccountSwitchBridge.HostAccount> cachedHostMap;
    private static volatile long cachedHostMapAt;
    private static volatile long lastReloadAttemptAt;
    /** 轮次等待停留的轮收尾账号（没保持账号时是回绕收尾点，不一定是保持账号） */
    private static volatile String roundWaitUid;
    private static volatile boolean confirmLeavingRoundEnd;
    /** 调试页手动切号在等待期间点下：当一次明确确认消费，失败不自动连环重试 */
    private static volatile boolean manualStartRequested;
    private static volatile boolean startBlockedLogged;

    private static final AtomicBoolean syncRequested = new AtomicBoolean();

    private static ScheduledExecutorService scheduler;
    private static ExecutorService switchExecutor;
    private static ExecutorService syncExecutor;

    private AccountSwitchController() {
    }

    private static AccountSwitchState state() {
        return AccountSwitchState.get();
    }

    /** 发布状态给状态卡片（宿主进程写、UI 进程读同一份落盘状态）；失败不影响调度 */
    private static void publishStatus(Phase p, String uid, String nextUid, String event) {
        try {
            state().publishStatus(p == null ? null : p.name(), uid, nextUid, event);
        } catch (Throwable ignored) {
            // 状态发布失败不影响切号本身
        }
    }

    /** 心跳：刷新状态时间戳与当前账号，让状态卡片能判断调度器是否还活着 */
    private static void publishHeartbeat(String uid) {
        try {
            state().heartbeat(phase.name(), uid);
        } catch (Throwable ignored) {
            // 同上
        }
    }

    public static void configure(Host newHost) {
        synchronized (LOCK) {
            host = newHost;
            if (processStartAt <= 0) {
                // 进程重启后先认落盘的等待状态：不然号已经正常了，
                // 内存里是「没在等」、文件里还挂着旧等待，通知永远撤不掉
                currentWait = RotationWaitStore.read();
                waitingSince = currentWait.since;
                processStartAt = System.currentTimeMillis();
            }
            if (scheduler == null) {
                scheduler = Executors.newSingleThreadScheduledExecutor(new DaemonThreadFactory());
                scheduler.scheduleWithFixedDelay(AccountSwitchController::tick,
                        0, 1, TimeUnit.SECONDS);
            }
            if (switchExecutor == null) {
                switchExecutor = Executors.newSingleThreadExecutor(new DaemonThreadFactory());
            }
            if (syncExecutor == null) {
                syncExecutor = Executors.newSingleThreadExecutor(new DaemonThreadFactory());
            }
        }
    }

    /** 主任务被暂停（切号中/未知态）时，ApplicationHook 不应执行新一轮任务 */
    public static boolean isPaused() {
        return tasksHeld;
    }

    /** 清这个号的运行计时标志；换号时调，上一个号的标志绝不带到新号上 */
    private static void clearRunFlags() {
        runStartTime = 0;
        tasksStartedAt = 0;
        idleSince = 0;
        intervalAnchorAt = 0;
        intervalWaitLogged = false;
        unfinishedSince = 0;
        lastDiagnosedReason = null;
    }

    /**
     * 记下实际登录账号，变了就清运行标志。
     * 手动切到总开关关的号时初始化提前返回、onAccountRunStarted 根本不调，
     * 以前上一个号的 tasksStartedAt/idleSince 就这么残留下来，调度器误判
     * 「任务全部跑完」、等完间隔把人切走。现在资格检查每 5 秒看一次实际账号，
     * 残留标志在这里就被清掉；切不切走只认等待按钮那条路。
     */
    private static void noteActualAccount(String actual) {
        if (StringUtil.isEmpty(actual) || actual.equals(observedUid)) {
            return;
        }
        boolean first = StringUtil.isEmpty(observedUid);
        observedUid = actual;
        if (!first) {
            clearRunFlags();
            dryRunAwaitingRun = false;
        }
    }

    /**
     * 当前登录账号已知：立刻把落盘的当前账号（statusUid）对到实际账号。
     *
     * 界面（首页徽标、账号配置列表、状态卡）只认落盘的 statusUid，而它以前只由
     * 切号调度器在自动切号开着时发布。自动切号关着时用户手动切号，宿主明明在
     * LauncherActivity.onResume 里就发现了新账号，却没人更新状态文件——关闭分支
     * 还传 null 保持原值，于是界面时间很新、账号却停在上一个号（2026-12-20 实测：
     * 真实登录天天3，界面一直显示天天2，帮遛对象因此存错了账号）。
     *
     * 所以更新放在「知道实际账号」的那一刻，不分手动还是自动、也不看自动切号开关：
     * onResume 发现登录账号、runInit 加载账号都调这里。账号没变就什么都不写，
     * onResume 每回前台都调也不会反复落盘；阶段保持原样（传 null），
     * 调度器自己的阶段迁移不受影响，下一目标清掉（换了号，旧目标已经作废）。
     */
    public static void onCurrentAccountKnown(String uid) {
        if (StringUtil.isEmpty(uid)) {
            return;
        }
        noteActualAccount(uid);
        try {
            if (!uid.equals(state().getStatusUid())) {
                state().publishStatus(null, uid, "", "当前登录账号已更新");
            }
        } catch (Throwable ignored) {
            // 状态发布失败不影响切号/初始化本身，下一轮对账还会再写
        }
    }

    /**
     * 当前账号开始运行：只记录本轮运行的计时信息，不迁移阶段、不清退避——
     * 阶段迁移由 tick 与切换流程负责，失败退避由落盘状态负责，
     * 避免 resume()/重载把退避与轮次等待误清掉。
     */
    public static void onAccountRunStarted(String uid) {
        // 同一个号恢复运行（切号失败退回、轮次等待继续跑）不清等待间隔锚点：
        // 锚点是「这个号任务第一次跑完」，清了它，等待间隔比执行间隔长时又攒不够
        noteActualAccount(uid);
        runStartTime = System.currentTimeMillis();
        tasksStartedAt = 0;
        idleSince = 0;
        unfinishedSince = 0;
        lastDiagnosedReason = null;
        // 新一轮真实任务开始：演练推演可以继续出下一份计划
        dryRunAwaitingRun = false;
        // 演练模式下轮次等待是虚拟的：真实账号必然与虚拟保持账号不同，不能据此取消等待
        if (phase == Phase.ROUND_WAIT && !StringUtil.isEmpty(uid)
                && !StringUtil.isEmpty(roundWaitUid) && !uid.equals(roundWaitUid)
                && !AccountSwitchConfig.isAccountSwitchDryRun()) {
            // 轮次等待期间实际跑起来的不是轮收尾账号（人工切号/对账纠正），等待作废。
            // 拿进入等待时记下的 roundWaitUid 对账：没保持账号时收尾点是回绕点，
            // 拿保持账号比会把正常等待误取消
            phase = Phase.RUNNING;
            resumeAt = 0;
            pendingTargetUid = null;
            roundWaitUid = null;
            Log.accountSwitch("自动切号🔄️ 轮次等待期间账号已变更，取消轮次等待");
        }
        // 上限等待同理：实际跑起来的不是等待的轮收尾账号，等待作废（轮收尾账号可能是
        // 回绕收尾点而不一定是保持账号，所以拿进入等待时记下的 capWaitUid 对账，不拿保持账号比）
        if (phase == Phase.CAP_WAIT && !StringUtil.isEmpty(uid)
                && !StringUtil.isEmpty(capWaitUid) && !uid.equals(capWaitUid)
                && !AccountSwitchConfig.isAccountSwitchDryRun()) {
            phase = Phase.RUNNING;
            resumeAt = 0;
            pendingTargetUid = null;
            capWaitUid = null;
            Log.accountSwitch("自动切号🔄️ 轮次上限等待期间账号已变更，取消上限等待");
        }
        publishHeartbeat(uid);
        if (AccountSwitchConfig.read().isAccountSwitchEnabled()) {
            Log.accountSwitch("自动切号🔄️ 账号开始运行: " + label(uid));
        }
    }

    /** 一轮任务已下发，允许开始判断任务是否全部结束 */
    public static void onTasksStarted() {
        tasksStartedAt = System.currentTimeMillis();
        idleSince = 0;
        unfinishedSince = 0;
        // intervalAnchorAt 不动：新一轮任务开始不该把切号等待计时清零，
        // 不然等待间隔比执行间隔长（收能量窗口 5 分钟一跳）时永远切不走
    }

    /**
     * 请求在后台线程同步支付宝登录账号。
     * 反射调用支付宝服务比较重，禁止在宿主主线程直接执行（会造成支付宝卡死）。
     */
    public static void requestAccountSync() {
        ExecutorService executor = syncExecutor;
        if (executor == null) {
            return;
        }
        if (!syncRequested.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    Thread.sleep(STARTUP_SYNC_DELAY_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } finally {
                    syncRequested.set(false);
                }
                syncAccountsFromHost();
            });
        } catch (Throwable t) {
            syncRequested.set(false);
            Log.printStackTrace(TAG + "#提交账号同步失败", t);
        }
    }

    /**
     * 0.1950：调试页「手动执行切号任务」。手动轮不计数、不受设置限制（轮次上限、
     * 轮次间隔、切号间隔全 bypass，只保留任务跑完/60 秒硬底线/熔断等安全门），
     * 跑完本轮清标志（UI 轮询它恢复按钮可用）。
     * 正在轮次等待/上限等待时立即放行（resumeAt 归零，下个 tick 即开始轮换）；
     * 轮次进行中时本轮直接转为手动轮（不计数）。
     */
    public static void requestManualRound() {
        try {
            AccountSwitchState st = state();
            if (st.isManualRoundActive()) {
                Log.accountSwitch("手动切号⏭️已有手动轮次在跑，本次忽略");
                return;
            }
            st.setManualRoundActive(true);
            st.persist();
            // 当前号不在轮换内时，调试页这个按钮和通知按钮一样算用户明确确认
            manualStartRequested = true;
            if (phase == Phase.ROUND_WAIT || phase == Phase.CAP_WAIT) {
                resumeAt = 0;
                Log.accountSwitch("手动切号🔄️手动轮次开始（不计数、不受限制），立即结束等待");
            } else {
                Log.accountSwitch("手动切号🔄️手动轮次开始（不计数、不受限制），本轮转为手动轮");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#手动切号请求失败", t);
        }
    }

    /** 0.1950：当前是否手动轮次（不计数、不受限制） */
    private static boolean isManualRound() {
        try {
            return state().isManualRoundActive();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 定期维护用的账号同步：走后台线程，不阻塞 tick */
    private static void submitAccountSync() {
        ExecutorService executor = syncExecutor;
        if (executor == null) {
            return;
        }
        if (!syncRequested.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    syncAccountsFromHost();
                } finally {
                    syncRequested.set(false);
                }
            });
        } catch (Throwable t) {
            syncRequested.set(false);
            Log.printStackTrace(TAG + "#提交账号同步失败", t);
        }
    }

    /** 模块启动时把支付宝登录账号合并到公共配置，已有顺序不变，新账号追加 */
    public static void syncAccountsFromHost() {
        lastAccountSync = System.currentTimeMillis();
        try {
            List<AccountSwitchConfig.Account> accounts =
                    AlipayAccountSwitchBridge.fetchAccountsForConfig();
            if (accounts.isEmpty()) {
                Log.accountSwitch("自动切号🔄️ 未读取到支付宝登录账号");
                return;
            }
            AccountSwitchConfig.mergeHostAccounts(accounts);
            if (AccountSwitchConfig.read().isAccountSwitchEnabled()) {
                Log.accountSwitch("自动切号🔄️ 账号列表已同步，共 "
                        + AccountSwitchConfig.getAccountSwitchAccounts().size() + " 个账号");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#同步登录账号失败", t);
        }
    }

    // ------------------------------------------------------------------
    // tick：每秒推进状态机
    // ------------------------------------------------------------------

    private static void tick() {
        try {
            Host currentHost = host;
            if (currentHost == null) {
                return;
            }
            AccountSwitchConfig.Snapshot config = AccountSwitchConfig.read();
            long now = System.currentTimeMillis();
            if (!config.isAccountSwitchEnabled()) {
                handleDisabled(currentHost, now);
                return;
            }
            if (disabledBaselineSynced) {
                disabledBaselineSynced = false;
                // 关闭期间兜底对账刚刷过看门狗时间戳：归零让看门狗下一 tick 就发心跳，
                // 不然阶段还是关闭时写的空串，状态卡最多 15 秒显示「未知」
                lastWatchdogAt = 0;
            }
            /*
             * 轮换资格在一切之前查（2026-12-20 定案）。这里不看 init、不看任务跑没跑：
             * 总开关关的号上初始化在「芝麻粒已禁用」就提前返回了，旧调度器要等
             * 「本轮任务跑完」信号，信号永远不来，于是无日志卡死。切换流程进行中
             * 和未知态对账时登录态正在迁移，这两段不查，落地后自然会查。
             * 演练模式不进等待：它不真切，挂一个点了也不会真切的按钮只会误导人。
             */
            if (!flowActive && phase != Phase.CONFIRMING && !config.isAccountSwitchDryRun()) {
                if (now - lastMembershipCheckAt >= MEMBERSHIP_CHECK_INTERVAL_MILLIS) {
                    lastMembershipCheckAt = now;
                    refreshMembership(currentHost, config, now);
                }
                if (currentWait.waiting) {
                    // 定时点照样消费掉，但不切：等待期间自己切走就违背了「都等我点按钮」，
                    // 哪怕那个时间点是用户早先排的。不消费的话它会在点完按钮后立刻补触发
                    if (checkScheduleTrigger(config, now)) {
                        Log.accountSwitch("自动切号🔄️ 定时点到了，但当前账号不在轮换内、"
                                + "正等你点「开始自动切号任务」，这次定时跳过");
                    }
                    tickWaitingUser(currentHost, config, now);
                    return;
                }
            } else if (config.isAccountSwitchDryRun() && currentWait.waiting) {
                if (phase == Phase.WAITING_USER) {
                    phase = Phase.RUNNING;
                }
                publishWait(currentHost, RotationWaitStore.notWaiting());
            }
            // 定时切号优先于一切常规判断。等待状态还在（按钮的流程正跑/对账中）时
            // 只消费不触发，不然定时抢占会把用户刚点的那次确认冲掉
            if (checkScheduleTrigger(config, now)) {
                if (currentWait.waiting) {
                    Log.accountSwitch("自动切号🔄️ 定时点到了，但正按你的确认切换/等你点按钮，"
                            + "这次定时跳过");
                } else {
                    onScheduleFired(currentHost, now);
                }
            }
            // 未知态对账优先于新切换：登录态没落定之前不发起任何新动作
            if (phase == Phase.CONFIRMING) {
                resolveConfirming(currentHost, now);
                return;
            }
            if (flowActive) {
                return;
            }
            if (scheduledPending) {
                if (now >= scheduledFireAt) {
                    scheduledPending = false;
                    scheduledPreempt = false;
                    phase = Phase.SWITCHING;
                    if (!submitFlow(AccountSwitchController::flowScheduled)) {
                        phase = Phase.RUNNING;
                        nextAttemptAt = now + FAILED_RETRY_MILLIS;
                    }
                }
                return;
            }
            maintainAccountSync(config, now);
            if (phase == Phase.ROUND_WAIT || phase == Phase.CAP_WAIT) {
                tickRoundWait(currentHost, now);
                return;
            }
            // 看门狗对账：实际登录账号与已加载账号不一致时按实际账号纠正
            if (now - lastWatchdogAt >= WATCHDOG_INTERVAL_MILLIS) {
                lastWatchdogAt = now;
                if (watchdogReconcile(currentHost, now)) {
                    return;
                }
            }
            if (!currentHost.isReadyForSwitch()) {
                idleSince = 0;
                // 在轮换内却没加载起来：多半是总开关刚被打开（等待刚解除），
                // 或者冷启动时初始化没走完。节流补一次加载，别停在这儿等一个
                // 永远不会自己来的任务信号
                String actual = observedUid;
                if (!StringUtil.isEmpty(actual) && !currentWait.waiting
                        && processStartAt > 0 && now - processStartAt >= STARTUP_SETTLE_MILLIS
                        && now - lastReloadAttemptAt >= RELOAD_RETRY_INTERVAL_MILLIS
                        && AccountConfigProbe.isMasterEnabled(actual)) {
                    lastReloadAttemptAt = now;
                    Log.accountSwitch("自动切号🔄️ 当前账号在轮换内但还没加载起来，补一次加载："
                            + label(actual));
                    currentHost.initialize(actual, true);
                }
                return;
            }
            // 进程刚启动时先让支付宝自己的启动/登录流程跑完
            if (processStartAt > 0 && now - processStartAt < STARTUP_SETTLE_MILLIS) {
                return;
            }
            if (runStartTime <= 0) {
                runStartTime = now;
                return;
            }
            if (tasksStartedAt <= 0) {
                return;
            }
            if (!ModelTask.isAllTaskFinished()) {
                idleSince = 0;
                // 锚点和「等待中」日志标记都不清：这个号在等待间隔里继续按执行间隔
                // 跑任务是正常的，跑新一轮不该把计时打回零（2026-12-20 修的那个 bug）
                if (unfinishedSince <= 0) {
                    unfinishedSince = now;
                }
                // gr切号防卡：间隔不为0且任务未结束超过到点延迟上限，强制切号，
                // 避免单个任务卡死永不切号。间隔为0必须等任务跑完，不套用。
                long intervalMs = config.getAccountSwitchIntervalMinutes() * 60_000L;
                if (intervalMs > 0 && runStartTime > 0
                        && now - runStartTime >= intervalMs
                                + config.getAccountSwitchOvertimeLimitMinutes() * 60_000L
                        && nextAttemptAt <= now
                        && countRotationMembers(config) >= 2) {
                    Log.accountSwitch("自动切号🔄️ 任务超过延迟上限 "
                            + config.getAccountSwitchOvertimeLimitMinutes()
                            + " 分钟仍未结束，终止任务并强制切号");
                    unfinishedSince = 0;
                    submitRotate(false);
                    return;
                }
                if (now - unfinishedSince >= STUCK_DIAGNOSE_MILLIS) {
                    // 长时间等不到任务结束时把卡点打出来，同一种卡点只打一次
                    String reason = ModelTask.diagnoseUnfinished();
                    if (!StringUtil.isEmpty(reason) && !reason.equals(lastDiagnosedReason)) {
                        lastDiagnosedReason = reason;
                        Log.accountSwitch("自动切号🔄️ 任务长时间未结束，暂不切号：" + reason);
                    }
                }
                return;
            }
            unfinishedSince = 0;
            lastDiagnosedReason = null;
            if (idleSince <= 0) {
                idleSince = now;
            }
            intervalAnchorAt = RotationRules.intervalAnchor(intervalAnchorAt, idleSince);
            if (now - idleSince < IDLE_GRACE_MILLIS) {
                return;
            }
            if (nextAttemptAt > now) {
                return;
            }
            if (state().getSwitchDisabledUntil() > now) {
                // 全局熔断中（失败预算耗尽或版本不支持），到点自动恢复
                return;
            }
            if (lastSwitchEndAt > 0 && now - lastSwitchEndAt < MIN_SWITCH_GAP_MILLIS) {
                return;
            }
            // 0.1950：手动轮次 bypass 切号间隔（只保留 60 秒硬底线与其它安全门）。
            long intervalMillis = isManualRound() ? 0 : config.getAccountSwitchIntervalMinutes() * 60_000L;
            /*
             * 「切号等待间隔」从这个号任务第一次跑完（锚点）起算，语义是
             * 「任务跑完再等 N 分钟才切走」。等待期间它照常按执行间隔跑新一轮，
             * 但锚点不挪——旧写法每轮清 idleSince，等待比执行间隔长时
             * （收能量窗口下一跳压到 5 分钟，等待 >5 分钟那半小时）永远切不走。
             * 到点时任务正跑着就等这轮跑完，上面的 isAllTaskFinished 已经挡住了。
             */
            if (!RotationRules.intervalSatisfied(intervalAnchorAt, now, intervalMillis)) {
                if (!intervalWaitLogged) {
                    intervalWaitLogged = true;
                    long remainMinutes = (intervalMillis - (now - intervalAnchorAt) + 59_999L) / 60_000L;
                    Log.accountSwitch("自动切号🔄️ 当前账号任务已全部完成，距离切号间隔还需 "
                            + remainMinutes + " 分钟，等待中（期间继续按执行间隔跑任务，计时不重来）");
                }
                return;
            }
            // 在轮换内的账号少于 2 个时老实待着（2026-12-20：切号开关和总开关都得开着，
            // 读不到配置按关）。以前只数切号开关，只剩一个号总开关开着也会离开它、
            // 切到关着的号卡死。这里数成员不数合格目标：隔离是临时的，
            // 拿合格数卡门会把「隔离到期就恢复」变成永远不提交流程。
            int memberCount = countRotationMembers(config);
            if (memberCount < 2) {
                if (!switchPauseLogged) {
                    switchPauseLogged = true;
                    Log.accountSwitch("自动切号🔄️ 能轮换的账号不足 2 个（仅 " + memberCount
                            + " 个切号开关和总开关都开着），停在当前账号上");
                    publishStatus(Phase.RUNNING, currentHost.currentUid(), "",
                            "能轮换的账号不足 2 个，停在当前账号上");
                }
                return;
            }
            switchPauseLogged = false;
            if (config.getAccountSwitchAccounts().size() < 2) {
                // 账号不足时只补全列表，不提交注定失败的切换（维护逻辑在前面已处理）
                return;
            }
            if (config.isAccountSwitchDryRun() && dryRunAwaitingRun) {
                // 演练模式：一轮真实任务只出一份计划，避免计划以最小间隔连环推进、
                // 把时间线推得比真实执行快得多；等当前账号下一轮任务开始后继续
                return;
            }
            submitRotate(false);
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#自动切号检查失败", t);
        }
    }


    // ------------------------------------------------------------------
    // 当前账号不在轮换内：挂通知等按钮（2026-12-20 用户定案）
    // ------------------------------------------------------------------

    /**
     * 复查当前号在不在轮换内，并把结果发布给通知/状态卡。
     * 实际账号读不到时保持原状：登录态抖动不该弹通知，也不该撤掉真通知。
     */
    private static void refreshMembership(Host currentHost,
                                          AccountSwitchConfig.Snapshot config, long now) {
        String actual = AlipayAccountSwitchBridge.currentUid();
        if (StringUtil.isEmpty(actual)) {
            return;
        }
        noteActualAccount(actual);
        // 手动切了号而内存配置还是旧号：按实际账号重载（看门狗在等待期间走不到，
        // 这里不补，任务会拿旧号配置在新号上跑，按钮切号前存配置也会存错号）。
        // 总开关关的号 initialize 会在「芝麻粒已禁用」返回 false，但配置已经换过来了
        String loaded = currentHost.loadedUid();
        if (!StringUtil.isEmpty(loaded) && !actual.equals(loaded)
                && now - lastReloadAttemptAt >= WATCHDOG_INTERVAL_MILLIS) {
            lastReloadAttemptAt = now;
            Log.accountSwitch("自动切号🔄️ 实际登录账号与已加载账号不一致（实际 "
                    + label(actual) + "，已加载 " + label(loaded) + "），按实际账号重新加载");
            RunGeneration.advanceAccountEpoch();
            currentHost.initialize(actual, true);
        }
        AccountSwitchConfig.Account self = null;
        for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
            if (account != null && actual.equals(account.getUid())) {
                self = account;
                break;
            }
        }
        boolean masterOn = AccountConfigProbe.isMasterEnabled(actual);
        RotationRules.Membership membership = RotationRules.membership(
                self != null, self != null && self.isSwitchEnabled(), masterOn);
        if (membership == RotationRules.Membership.IN_ROTATION) {
            // 旧确认到此为止：号正常了以后再变回不在轮换内，得重新点按钮，
            // 不能拿半小时前那次点击自己切
            manualStartRequested = false;
            if (RotationWaitStore.peekRequest() != null) {
                RotationWaitStore.clearRequest();
            }
            if (currentWait.waiting) {
                Log.accountSwitch("自动切号🔄️ 当前账号 " + label(actual)
                        + " 已经在轮换内了，撤掉等待通知，照常运行");
                waitingSince = 0;
                startBlockedLogged = false;
                if (phase == Phase.WAITING_USER) {
                    phase = Phase.RUNNING;
                }
                publishWait(currentHost, RotationWaitStore.notWaiting());
                publishStatus(Phase.RUNNING, actual, "", "当前账号已在轮换内");
                // 总开关刚打开这类情况进程还没加载这个号：让 tick 的补加载立刻能跑
                lastReloadAttemptAt = 0;
            }
            return;
        }
        // 不在轮换内：算清合格目标，通知里才能如实说「点了会切到谁」或「没人可切」
        if (waitingSince <= 0 || !actual.equals(currentWait.uid)) {
            waitingSince = now;
            startBlockedLogged = false;
        }
        Set<String> eligible = new HashSet<>();
        List<String> uids = new ArrayList<>();
        Map<String, AlipayAccountSwitchBridge.HostAccount> hostMap = cachedHostMap(now);
        for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
            if (account == null || StringUtil.isEmpty(account.getUid())) {
                continue;
            }
            uids.add(account.getUid());
            if (RotationRules.eligibleTarget(account.isSwitchEnabled(),
                    AccountConfigProbe.isMasterEnabled(account.getUid()),
                    !StringUtil.isEmpty(resolveLoginId(account.getUid(), config, hostMap)),
                    state().isQuarantined(account.getUid(), now))) {
                eligible.add(account.getUid());
            }
        }
        String holdUid = config.getAccountSwitchFinalAccountUid();
        List<String> effective = SwitchPlanner.effectiveOrder(uids, holdUid);
        SwitchPlanner.Target target = RotationRules.startTarget(effective, actual, eligible,
                holdUid, SwitchPlanner.isHoldUsable(effective, holdUid, eligible));
        String note = "";
        long disabledUntil = state().getSwitchDisabledUntil();
        if (disabledUntil > now) {
            note = "另外切号现在熔断中（连续失败），"
                    + TimeUtil.getTimeStr(disabledUntil) + " 后才能切。";
        }
        String reason = membership == RotationRules.Membership.NOT_IN_LIST
                ? RotationWaitStore.REASON_NOT_IN_LIST
                : membership == RotationRules.Membership.SWITCH_OFF
                        ? RotationWaitStore.REASON_SWITCH_OFF
                        : RotationWaitStore.REASON_MASTER_OFF;
        RotationWaitStore.Wait wait = RotationWaitStore.waiting(actual, label(actual), reason,
                countRotationMembers(config), target == null ? "" : target.uid,
                target == null ? "" : label(target.uid), waitingSince, note);
        boolean changed = !wait.fingerprint().equals(currentWait.fingerprint());
        phase = Phase.WAITING_USER;
        // 定时流程排着队也取消：它排队时这个号也许还在轮换内，现在不在了
        scheduledPending = false;
        scheduledPreempt = false;
        if (changed) {
            // 守护那边先知道总开关真状态，免得没心跳被误判死亡、闪前台拉一个关着的号
            currentHost.onCurrentMasterState(masterOn);
            Log.accountSwitch("自动切号🔄️ " + wait.reasonText() + "（" + label(actual)
                    + "），自动切号停着等你点「开始自动切号任务」，不会自己切走"
                    + (target == null ? "；名单里现在没有能切过去的账号"
                            : "；点了会切到 " + label(target.uid)));
            publishStatus(Phase.WAITING_USER, actual, target == null ? "" : target.uid,
                    wait.reasonText() + "，等待开始自动切号");
            if (tasksHeld) {
                // 定时切号刚把任务停住就撞上等待：总开关开着的号把任务放回去跑自己的
                tasksHeld = false;
                if (masterOn) {
                    try {
                        currentHost.resume();
                    } catch (Throwable t) {
                        Log.printStackTrace(TAG + "#等待期间恢复任务失败", t);
                    }
                }
            }
        }
        publishWait(currentHost, wait);
        if (now - lastWatchdogAt >= WATCHDOG_INTERVAL_MILLIS) {
            lastWatchdogAt = now;
            publishHeartbeat(actual);
        }
    }

    /** 状态真变了才落盘+广播；每 5 秒原样广播一次只会让通知反复对账 */
    private static void publishWait(Host currentHost, RotationWaitStore.Wait wait) {
        if (wait.fingerprint().equals(currentWait.fingerprint())) {
            return;
        }
        currentWait = wait;
        RotationWaitStore.publish(wait);
        try {
            currentHost.onRotationWaitChanged();
        } catch (Throwable t) {
            // 广播丢了不要紧，守护服务每轮检查都会按落盘状态对账通知
            Log.printStackTrace(TAG + "#通知模块 App 刷等待通知失败", t);
        }
    }

    /**
     * 等待期间每 tick 只做一件事：看用户点没点按钮。不睡、不阻塞、
     * 不计数——这一轮根本没开始，轮次计数只在真切入轮收尾账号时记，
     * 点完按钮切过去那一跳也不算跑完一轮（见 flowRotate 的 userStart）。
     */
    private static void tickWaitingUser(Host currentHost,
                                        AccountSwitchConfig.Snapshot config, long now) {
        maintainAccountSync(config, now);
        boolean manual = manualStartRequested;
        RotationWaitStore.Request request = RotationWaitStore.peekRequest();
        if (request == null && !manual) {
            return;
        }
        if (request != null && request.expired(now)) {
            RotationWaitStore.clearRequest();
            Log.accountSwitch("自动切号🔄️ 有一条过期的「开始自动切号」请求，已作废，"
                    + "想切请再点一次通知按钮");
            request = null;
            if (!manual) {
                return;
            }
        }
        if (request != null && !StringUtil.isEmpty(request.uid)
                && !request.uid.equals(currentWait.uid)) {
            // 点完按钮用户又切走了：那次确认是给旧号的，不能拿来切新号
            RotationWaitStore.clearRequest();
            Log.accountSwitch("自动切号🔄️ 「开始自动切号」请求是给上一个账号的，"
                    + "当前账号已经变了，已作废");
            request = null;
            if (!manual) {
                return;
            }
        }
        if (!currentWait.hasTarget()) {
            RotationWaitStore.clearRequest();
            manualStartRequested = false;
            Log.accountSwitch("自动切号🔄️ 你点了开始，但名单里没有能切过去的账号，"
                    + "先停在这儿（通知还挂着，配好账号它会自己更新）");
            return;
        }
        if (state().getSwitchDisabledUntil() > now) {
            // 熔断是安全门，按钮不绕；请求留着，熔断一过（还在有效期内）就切
            if (!startBlockedLogged) {
                startBlockedLogged = true;
                Log.accountSwitch("自动切号🔄️ 你点了开始，但切号熔断中，"
                        + TimeUtil.getTimeStr(state().getSwitchDisabledUntil())
                        + " 后再切（请求 30 分钟内有效）");
            }
            return;
        }
        RotationWaitStore.clearRequest();
        manualStartRequested = false;
        Log.accountSwitch("自动切号🔄️ 你点了「开始自动切号任务」，马上按切号设置切到 "
                + currentWait.targetLabel);
        submitRotate(true);
    }

    /** 按钮广播催一下：把资格复查提前到下一个 tick，请求文件本身才是事实 */
    public static void requestStartRotation() {
        lastMembershipCheckAt = 0;
    }

    private static Map<String, AlipayAccountSwitchBridge.HostAccount> cachedHostMap(long now) {
        if (cachedHostMap != null && now - cachedHostMapAt < HOST_MAP_CACHE_MILLIS) {
            return cachedHostMap;
        }
        try {
            cachedHostMap = hostMap();
        } catch (Throwable t) {
            // 读不到宿主账号就按配置里存的登录标识算，不让通知挂不出来
            if (cachedHostMap == null) {
                cachedHostMap = new LinkedHashMap<>();
            }
        }
        cachedHostMapAt = now;
        return cachedHostMap;
    }

    /** 开关关闭时的收尾：解除一切等待与暂停，按实际账号恢复运行 */
    private static void handleDisabled(Host currentHost, long now) {
        if (!disabledBaselineSynced) {
            // 关闭期间不参与定时判定：把检查基准推到现在并落盘，重新开启后不补触发
            disabledBaselineSynced = true;
            AccountSwitchState st = state();
            st.setLastScheduleCheckAt(now);
            st.persist();
            try {
                // 当前账号必须带实际值，不能传 null：null 是「保持原值」，关闭前若
                // 已经手动切过号，界面就会一直显示旧号。读不到实际账号（登录态抖动）
                // 时显式保留已发布的值，不拿空串把界面清成未知
                String actual = AlipayAccountSwitchBridge.currentUid();
                if (StringUtil.isEmpty(actual)) {
                    actual = currentHost.currentUid();
                }
                noteActualAccount(actual);
                st.publishStatus("", StringUtil.isEmpty(actual) ? st.getStatusUid() : actual,
                        "", "自动切换已关闭");
            } catch (Throwable ignored) {
                // 状态发布失败不影响关闭流程
            }
            lastWatchdogAt = now;
        } else if (now - lastWatchdogAt >= WATCHDOG_INTERVAL_MILLIS) {
            // 关闭期间的兜底对账：手动切号正常由 onResume/runInit 立刻更新，
            // 但支付宝没回前台、或初始化提前返回时那两处可能都赶不上。
            // 这里按看门狗间隔看一眼实际账号，变了才写（onCurrentAccountKnown
            // 账号没变不落盘），关着也不会每秒反射+写文件
            lastWatchdogAt = now;
            String actual = AlipayAccountSwitchBridge.currentUid();
            if (StringUtil.isEmpty(actual)) {
                actual = currentHost.currentUid();
            }
            onCurrentAccountKnown(actual);
        }
        scheduledPending = false;
        scheduledPreempt = false;
        scheduledFireAt = 0;
        // 轮换关了等待就没有意义了：撤通知、清按钮请求，别留一条点了也没用的通知
        if (currentWait.waiting) {
            waitingSince = 0;
            RotationWaitStore.clearRequest();
            manualStartRequested = false;
            publishWait(currentHost, RotationWaitStore.notWaiting());
        }
        if (phase == Phase.WAITING_USER) {
            phase = Phase.RUNNING;
        }
        if (flowActive) {
            // 流程进行中不硬打断：它会在步骤边界发现已关闭并自行释放；
            // 已发出切号请求的，落地后完成加载比半途丢下更安全
            return;
        }
        if (phase == Phase.CONFIRMING) {
            // 登录态在变动中被关掉：按实际账号恢复，别把任务永久停住
            phase = Phase.RUNNING;
            confirmTargetUid = null;
            confirmRoundEnd = false;
            confirmHandling = false;
            tasksHeld = false;
            currentHost.resume();
            return;
        }
        if (phase == Phase.ROUND_WAIT || phase == Phase.CAP_WAIT) {
            phase = Phase.RUNNING;
            resumeAt = 0;
            pendingTargetUid = null;
            capWaitUid = null;
            roundWaitUid = null;
        }
        if (tasksHeld && !flowActive) {
            tasksHeld = false;
            currentHost.resume();
        }
        // flowActive 时不硬打断：流程会在步骤边界发现已关闭并自行释放
    }

    /** 账号列表维护：不足时补全，够用时定期复核（新登录账号追加到末尾） */
    private static void maintainAccountSync(AccountSwitchConfig.Snapshot config, long now) {
        if (config.getAccountSwitchAccounts().size() < 2) {
            if (processStartAt > 0 && now - processStartAt < STARTUP_SYNC_DELAY_MILLIS) {
                return;
            }
            if (now - lastAccountSync >= ACCOUNT_SYNC_INTERVAL_MILLIS) {
                lastAccountSync = now;
                submitAccountSync();
            }
            return;
        }
        if (now - lastAccountSync >= ACCOUNT_RESYNC_INTERVAL_MILLIS) {
            lastAccountSync = now;
            submitAccountSync();
        }
    }

    /** 轮次等待：保持账号继续跑自己的任务，时间到且任务跑完后提交轮换 */
    private static void tickRoundWait(Host currentHost, long now) {
        // 0.1950：手动轮次不等轮次间隔——每 tick 都把 resumeAt 归零，让下面
        // 的 now >= resumeAt 直接成立（仍等任务跑完才切，安全门不动）。
        if (isManualRound()) {
            resumeAt = 0;
        }
        if (now - lastWatchdogAt >= WATCHDOG_INTERVAL_MILLIS) {
            lastWatchdogAt = now;
            watchdogReconcile(currentHost, now);
            if (phase != Phase.ROUND_WAIT && phase != Phase.CAP_WAIT) {
                return;
            }
        }
        if (phase == Phase.CAP_WAIT) {
            // 用户中途调高了上限（或改成不限），不用等到午夜，立即恢复轮换；
            // 到午夜时日期变化、计数自动归零，这里同样会放行（resumeAt 本来就是午夜）
            AccountSwitchConfig.Snapshot cfg = AccountSwitchConfig.read();
            if (!isDailyRoundLimitReached(cfg, state())) {
                capWaitUid = null;
                resumeAt = now;
                Log.accountSwitch("自动切号🔄️ 全天轮次上限已调整，恢复轮换");
            }
        }
        if (now >= resumeAt) {
            if (!ModelTask.isAllTaskFinished()) {
                // 保持账号还在按自己的执行间隔跑任务，等这一轮跑完再切，避免中途打断
                resumeAt = now + SWITCH_POLL_INTERVAL_MILLIS;
                return;
            }
            resumeAt = 0;
            pendingTargetUid = null;
            boolean wasCapWait = phase == Phase.CAP_WAIT;
            if (wasCapWait) {
                capWaitUid = null;
            }
            phase = Phase.RUNNING;
            Log.accountSwitch(wasCapWait
                    ? "自动切号🔄️ 轮次上限等待结束（已过午夜，今日计数归零），开始下一轮"
                    : "自动切号🔄️ 轮次等待结束，开始下一轮");
            submitRotate(false);
        } else if (now - roundWaitLastLogAt >= ROUND_WAIT_LOG_INTERVAL_MILLIS) {
            roundWaitLastLogAt = now;
            if (phase == Phase.CAP_WAIT) {
                AccountSwitchConfig.Snapshot cfg = AccountSwitchConfig.read();
                int limit = cfg.getAccountSwitchDailyRoundLimit();
                int done = state().getRoundsToday(AccountSwitchState.todayKey(now));
                long remainMinutes = (resumeAt - now + 59_999L) / 60_000L;
                Log.accountSwitch("自动切号🔄️ 今日切号轮次已达上限（" + done + "/" + limit
                        + " 轮），停在轮收尾账号上，还需约 " + remainMinutes + " 分钟到午夜");
                return;
            }
            long remainMinutes = (resumeAt - now + 59_999L) / 60_000L;
            // 演练模式下等待的是虚拟保持账号，日志按虚拟游标报，避免和真实账号对不上
            String waitUid = currentHost.currentUid();
            if (AccountSwitchConfig.isAccountSwitchDryRun()
                    && !StringUtil.isEmpty(state().getDryRunVirtualUid())) {
                waitUid = state().getDryRunVirtualUid();
            }
            Log.accountSwitch("自动切号🔄️ 轮次等待中，当前保持账号: "
                    + label(waitUid)
                    + "，预计还需 " + remainMinutes + " 分钟");
        }
    }

    /**
     * 看门狗对账：以支付宝实时登录 uid 为事实，纠正模块已加载账号。
     * 顺带处理「需手动登录」隔离的自动解除：某账号成为实际登录账号，
     * 说明用户已经手动登录过它了。
     *
     * @return 是否发生了纠正（调用方本 tick 不再做其它判断）
     */
    private static boolean watchdogReconcile(Host currentHost, long now) {
        String actual = AlipayAccountSwitchBridge.currentUid();
        if (StringUtil.isEmpty(actual)) {
            return false;
        }
        noteActualAccount(actual);
        AccountSwitchState st = state();
        if (st.isQuarantined(actual, now)
                && AccountSwitchState.REASON_MANUAL_LOGIN.equals(st.getQuarantineReason(actual))) {
            st.clearQuarantine(actual);
            st.clearFailures(actual);
            st.persist();
            Log.accountSwitch("自动切号🔄️ 检测到账号 " + label(actual) + " 已手动登录，解除隔离");
        }
        publishHeartbeat(actual);
        String loaded = currentHost.currentUid();
        if (StringUtil.isEmpty(loaded) || actual.equals(loaded)) {
            return false;
        }
        Log.accountSwitch("自动切号🔄️ 看门狗：实际登录账号与已加载账号不一致（实际 "
                + label(actual) + "，已加载 " + label(loaded) + "），按实际账号重新加载");
        RunGeneration.advanceAccountEpoch();
        if (!currentHost.initialize(actual, true)) {
            // 宿主侧 uid 缓存可能还没跟上，下一轮对账再试
            Log.accountSwitch("自动切号🔄️ 看门狗：按实际账号加载未完成，等待下一轮对账");
        }
        publishStatus(Phase.RUNNING, actual, "", "看门狗按实际账号重载");
        return true;
    }

    // ------------------------------------------------------------------
    // 定时切号
    // ------------------------------------------------------------------

    /**
     * 判断是否有定时时间点落在（上次检查, 现在] 之间。
     * 检查基准与已触发记录都落盘：进程重启不重复触发；停机错过的时间点
     * 在 {@link #SCHEDULE_CATCHUP_MILLIS} 内补触发，超过则跳过。
     */
    private static boolean checkScheduleTrigger(AccountSwitchConfig.Snapshot config, long now) {
        AccountSwitchState st = state();
        long previous = st.getLastScheduleCheckAt();
        st.setLastScheduleCheckAt(now);
        long todayStart = TimeUtil.getToday().getTimeInMillis();
        st.pruneSchedulePoints(String.valueOf(todayStart));
        boolean fired = false;
        List<String> times = config.getAccountSwitchScheduleTimes();
        if (previous > 0 && now > previous && !times.isEmpty()) {
            for (String time : times) {
                Calendar calendar = TimeUtil.getCalendarByTimeStr(now, time);
                if (calendar == null) {
                    continue;
                }
                long scheduledAt = calendar.getTimeInMillis();
                if (scheduledAt <= previous || scheduledAt > now) {
                    continue;
                }
                String key = todayStart + "|" + time;
                if (st.hasFiredSchedulePoint(key)) {
                    continue;
                }
                st.markSchedulePointFired(key);
                if (now - scheduledAt <= SCHEDULE_CATCHUP_MILLIS) {
                    fired = true;
                } else {
                    Log.accountSwitch("自动切号🔄️ 定时点 " + time + " 已错过超过 "
                            + (SCHEDULE_CATCHUP_MILLIS / 60_000L) + " 分钟，跳过本次");
                }
            }
        }
        if (fired || now - lastStatePersistAt >= STATE_PERSIST_INTERVAL_MILLIS) {
            st.persist();
            lastStatePersistAt = now;
        }
        return fired;
    }

    /** 定时点到达：流程进行中就让它在步骤边界让路，否则立即停任务、20 秒后执行 */
    private static void onScheduleFired(Host currentHost, long now) {
        if (flowActive || phase == Phase.CONFIRMING) {
            scheduledPreempt = true;
            scheduledPending = true;
            // 任务本来就停着，接管不需要再等 20 秒
            scheduledFireAt = now;
            Log.accountSwitch("自动切号🔄️ 定时切号时间到，当前切换收尾后立即接管");
            return;
        }
        // 定时切号不受全天轮次上限限制：上限等待中到点也照常切，所以这里一起取消
        if (phase == Phase.ROUND_WAIT || phase == Phase.CAP_WAIT) {
            phase = Phase.RUNNING;
            resumeAt = 0;
            pendingTargetUid = null;
            capWaitUid = null;
        }
        if (AccountSwitchConfig.isAccountSwitchDryRun()) {
            // 演练模式：到点只记计划，不终止当前账号的任务
            scheduledRetryCount = 0;
            scheduledPending = true;
            scheduledFireAt = now + SCHEDULE_SWITCH_DELAY_MILLIS;
            Log.accountSwitch("自动切号🔄️【演练】定时切号时间到，20 秒后记录计划（不终止当前任务）");
            return;
        }
        tasksHeld = true;
        try {
            currentHost.pause();
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#定时切号终止任务失败", t);
        }
        scheduledRetryCount = 0;
        scheduledPending = true;
        scheduledFireAt = now + SCHEDULE_SWITCH_DELAY_MILLIS;
        Log.accountSwitch("自动切号🔄️ 定时切号时间到，已终止当前账号任务，20 秒后切换到保持账号");
    }

    // ------------------------------------------------------------------
    // 未知态对账（CONFIRMING）
    // ------------------------------------------------------------------

    /** 未知态下每秒对账一次：落地到目标就加载，稳定地落在别处就按事实恢复 */
    private static void resolveConfirming(Host currentHost, long now) {
        if (confirmHandling || flowActive) {
            return;
        }
        String target = confirmTargetUid;
        String actual = AlipayAccountSwitchBridge.currentUid();
        if (!StringUtil.isEmpty(target) && target.equals(actual)) {
            final String fromUid = confirmFromUid;
            final boolean arrivingHold = confirmArrivingHold;
            final boolean roundEnd = confirmRoundEnd;
            confirmHandling = true;
            Log.accountSwitch("自动切号🔄️ 未知态对账：账号已落地到目标 " + label(target));
            if (!submitFlow(() -> {
                confirmTargetUid = null;
                confirmHandling = false;
                loadAccount(currentHost, fromUid, target, arrivingHold,
                        confirmLeavingRoundEnd, roundEnd);
                confirmRoundEnd = false;
            })) {
                confirmHandling = false;
            }
            return;
        }
        if (!StringUtil.isEmpty(actual) && !actual.equals(confirmFromUid)
                && actual.equals(lastConfirmActual)) {
            // 连续两次读到同一个非目标账号：切换落到了别处（或被人工干预），按事实恢复
            final String landed = actual;
            confirmHandling = true;
            Log.accountSwitch("自动切号🔄️ 未知态对账：账号落在 " + label(landed) + "，按实际账号恢复");
            if (!submitFlow(() -> {
                confirmTargetUid = null;
                confirmHandling = false;
                confirmRoundEnd = false;
                recoverToActual(currentHost, FAILED_RETRY_MILLIS);
            })) {
                confirmHandling = false;
            }
            return;
        }
        lastConfirmActual = actual;
        if (now >= confirmDeadline) {
            confirmHandling = true;
            Log.accountSwitch("自动切号🔄️ 未知态对账超时，按实际登录账号恢复");
            if (!submitFlow(() -> {
                confirmTargetUid = null;
                confirmHandling = false;
                confirmRoundEnd = false;
                recoverToActual(currentHost, FAILED_RETRY_MILLIS);
            })) {
                confirmHandling = false;
            }
        }
    }

    // ------------------------------------------------------------------
    // 流程提交
    // ------------------------------------------------------------------

    /** 提交轮换流程：先把任务停住再提交，避免提交到执行之间拉起新一轮任务。
     * userStart=true 表示用户刚点了「开始自动切号任务」（或调试页手动切号），
     * 当前号不在轮换内也照切，但这一跳不算跑完一轮。 */
    private static void submitRotate(boolean userStart) {
        tasksHeld = true;
        phase = Phase.SWITCHING;
        publishStatus(Phase.SWITCHING, null, null, "开始切换");
        if (!submitFlow(() -> flowRotate(userStart))) {
            tasksHeld = false;
            phase = Phase.RUNNING;
            nextAttemptAt = System.currentTimeMillis() + FAILED_RETRY_MILLIS;
        }
    }

    /** 流程串行提交：同一时刻最多一个流程在跑 */
    private static boolean submitFlow(Runnable flow) {
        ExecutorService executor = switchExecutor;
        if (executor == null || flowActive) {
            return false;
        }
        flowActive = true;
        try {
            executor.execute(() -> {
                // 风控归属：切号期间的验证码弹窗记到「切号 / 账号切换」，不再与非任务触发混同
                io.github.aw1y2z.sesame.util.RiskControlLogger.setTask("切号", "账号切换");
                try {
                    flow.run();
                } finally {
                    io.github.aw1y2z.sesame.util.RiskControlLogger.clear();
                    flowActive = false;
                }
            });
            return true;
        } catch (Throwable t) {
            flowActive = false;
            Log.printStackTrace(TAG + "#提交切换流程失败", t);
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 切换流程（在 switchExecutor 上串行执行）
    // ------------------------------------------------------------------

    /**
     * 常规轮换：规划目标 → （轮次等待）→ 静默 → 请求切号 → 确认落地 → 加载。
     * 任何失败都走分类处理并按事实恢复当前账号运行，不让任务永久停住。
     */
    private static void flowRotate(boolean userStart) {
        Host currentHost = host;
        if (currentHost == null) {
            tasksHeld = false;
            phase = Phase.RUNNING;
            return;
        }
        String fromUid = null;
        try {
            // 用磁盘上的最新配置，避免切号过程中用户在设置里改了账号/顺序仍按旧快照执行
            AccountSwitchConfig.Snapshot config = AccountSwitchConfig.readFresh();
            if (!config.isAccountSwitchEnabled()) {
                releaseToCurrent(currentHost, "自动切换登录账号已关闭，取消本次切号");
                return;
            }
            if (scheduledPreempt) {
                abortForScheduled();
                return;
            }
            String currentUid = AlipayAccountSwitchBridge.currentUid();
            if (StringUtil.isEmpty(currentUid)) {
                // 读不到当前账号时不能盲目切号，避免切到错误账号或把登录态切丢
                Log.accountSwitch("自动切号🔄️ 读取当前登录账号失败，稍后重试");
                failRecover(currentHost, FAILED_RETRY_MILLIS);
                return;
            }
            fromUid = currentUid;
            String realUid = currentUid;
            Map<String, AlipayAccountSwitchBridge.HostAccount> hostMap = hostMap();
            AccountSwitchState st = state();
            long now = System.currentTimeMillis();

            // 合格账号（2026-12-20）：切号开关开、总开关开（读不到配置按关）、
            // 有登录记录、不在隔离期内。以前不看总开关，自动切到关着的号就卡死在那儿；
            // 分组全关不算不合格，那种号轮次照开、约一分钟切走
            Set<String> eligible = new HashSet<>();
            List<String> uids = new ArrayList<>();
            for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
                if (account == null || StringUtil.isEmpty(account.getUid())) {
                    continue;
                }
                uids.add(account.getUid());
                if (RotationRules.eligibleTarget(account.isSwitchEnabled(),
                        AccountConfigProbe.isMasterEnabled(account.getUid()),
                        !StringUtil.isEmpty(resolveLoginId(account.getUid(), config, hostMap)),
                        st.isQuarantined(account.getUid(), now))) {
                    eligible.add(account.getUid());
                }
            }
            // 流程提交后用户才改了开关/手动切了号：不在轮换内就收手，
            // 回到 tick 挂通知等按钮，绝不凭着旧快照自己切走
            if (!userStart && !config.isAccountSwitchDryRun()
                    && membershipOf(config, currentUid) != RotationRules.Membership.IN_ROTATION) {
                tasksHeld = false;
                phase = Phase.RUNNING;
                lastMembershipCheckAt = 0;
                Log.accountSwitch("自动切号🔄️ 当前账号已不在轮换内，取消本次切号，等你点按钮");
                return;
            }
            if (!userStart && uids.size() < 2) {
                failRecover(currentHost, FAILED_RETRY_MILLIS);
                return;
            }
            // 成员数兜底：tick 里的 <2 检查是主防线，这里防流程已提交后用户才关开关。
            // 用户点了按钮不走这道：只剩一个合格号也该切过去停着
            if (!userStart && countRotationMembers(config) < 2) {
                Log.accountSwitch("自动切号🔄️ 能轮换的账号不足 2 个，取消本次切号");
                failRecover(currentHost, FAILED_RETRY_MILLIS);
                return;
            }
            // 演练模式：规划从虚拟当前账号出发推进，真实登录账号不动；
            // 关掉演练后清掉虚拟游标，真实规划从实际账号重新开始
            boolean dryRun = config.isAccountSwitchDryRun();
            if (dryRun) {
                String virtual = st.getDryRunVirtualUid();
                if (!StringUtil.isEmpty(virtual) && uids.contains(virtual)) {
                    currentUid = virtual;
                }
            } else if (!StringUtil.isEmpty(st.getDryRunVirtualUid())) {
                st.setDryRunVirtualUid("");
                st.persist();
            }
            String holdUid = config.getAccountSwitchFinalAccountUid();
            List<String> effective = SwitchPlanner.effectiveOrder(uids, holdUid);
            boolean holdUsable = SwitchPlanner.isHoldUsable(effective, holdUid, eligible);
            boolean currentIsHold = holdUsable && currentUid.equals(holdUid);
            // 本次是不是「作为一轮收尾」进入的账号（进入时刻和账号都已落盘，重启后依然成立）。
            // 没保持账号时收尾点是回绕点：以前轮次等待只认保持账号，没选保持账号
            // 就一轮接一轮连着切、轮次间隔形同虚设（2026-12-20 核实后补上）
            boolean atRoundEnd = st.getHoldEnteredAt() > 0
                    && (currentUid.equals(st.getRoundEndUid())
                            || (StringUtil.isEmpty(st.getRoundEndUid())
                                    && (currentIsHold || (!holdUsable
                                            && currentUid.equals(firstEligible(effective, eligible))))));
            boolean holdRoundEnd = currentIsHold && atRoundEnd;
            SwitchPlanner.Target target = userStart
                    ? RotationRules.startTarget(effective, currentUid, eligible, holdUid, holdUsable)
                    : SwitchPlanner.nextTarget(effective, currentUid, holdRoundEnd, eligible,
                            holdUid, holdUsable);
            if (target == null) {
                if (userStart) {
                    // 点按钮到执行这几秒里资格又变了：如实停着，通知下轮对账会更新说法
                    tasksHeld = false;
                    phase = Phase.RUNNING;
                    lastMembershipCheckAt = 0;
                    Log.accountSwitch("自动切号🔄️ 你点了开始，但这会儿名单里没有能切过去的账号，先停在这儿");
                    return;
                }
                Log.accountSwitch("自动切号🔄️ 没有可切换的账号（总开关关/无登录记录/全部隔离中），稍后重试");
                failRecover(currentHost, FAILED_RETRY_MILLIS);
                return;
            }
            // 点按钮切过去那一跳不算跑完一轮：等待期间没计数，这一跳也不计数，
            // 之后真切入轮收尾账号才按正常流程记
            boolean roundEnd = target.roundEnd && !userStart;

            /*
             * 轮次等待：坐在作为一轮收尾进入的账号上就等，保持账号和回绕收尾点一视同仁。
             * 等待从切入那一刻起算（已落盘），期间它继续按自己的执行间隔跑任务；
             * 时间到了之后由 tick 提交新的轮换流程切走。
             */
            long roundIntervalMinutes = config.getAccountSwitchRoundIntervalMinutes();
            // 0.1950：手动轮次不被轮次间隔限制——跳过这段轮次等待，直接往下走去切换。
            // （不加这行时，requestManualRound 置的 resumeAt=0 会被这里按 holdEnteredAt
            // 重新算出的等待覆盖，手动轮次又回到轮次等待。）
            if (!userStart && atRoundEnd && roundIntervalMinutes > 0 && !isManualRound()) {
                long waitRemainMillis = st.getHoldEnteredAt() + roundIntervalMinutes * 60_000L - now;
                if (waitRemainMillis > 0) {
                    phase = Phase.ROUND_WAIT;
                    resumeAt = now + waitRemainMillis;
                    pendingTargetUid = target.uid;
                    roundWaitUid = currentUid;
                    roundWaitLastLogAt = now;
                    tasksHeld = false;
                    // 演练模式下当前账号一栏仍显示真实在跑的账号，虚拟进度看状态里的游标
                    publishStatus(Phase.ROUND_WAIT, dryRun ? realUid : currentUid,
                            target.uid, "进入轮次等待");
                    currentHost.resume();
                    Log.accountSwitch("自动切号🔄️ 轮收尾账号 " + label(currentUid)
                            + " 进入轮次等待，期间按执行间隔继续运行，约 "
                            + ((waitRemainMillis + 59_999L) / 60_000L) + " 分钟后切换到 "
                            + label(target.uid));
                    return;
                }
                Log.accountSwitch("自动切号🔄️ 轮收尾账号 " + label(currentUid)
                        + " 的轮次等待时间已到，直接切换");
            }

            /*
             * 全天轮次上限：只在「离开轮收尾账号、开新一轮」这一刻检查，正在跑的一轮一定跑完。
             * 轮收尾账号 = 保持账号（可用时）；保持账号不可用时是一轮回绕的收尾点，
             * 即生效顺序里第一个合格账号（与 isHoldUsable 退化分支一致）。
             * 演练模式也遵守真实上限（检查读已持久化计数，但演练本身不增加计数）。
             */
            boolean leavingRoundEnd = atRoundEnd;
            // 0.1950：手动轮次 bypass 全天轮次上限（不等午夜）。
            // 点按钮开始也照切：通知承诺的是马上切过去，上限从之后正常轮换再算
            if (!userStart && leavingRoundEnd && !isManualRound()
                    && isDailyRoundLimitReached(config, st)) {
                int limit = config.getAccountSwitchDailyRoundLimit();
                int done = st.getRoundsToday(AccountSwitchState.todayKey(now));
                phase = Phase.CAP_WAIT;
                resumeAt = nextMidnightMillis();
                pendingTargetUid = target.uid;
                roundWaitLastLogAt = now;
                capWaitUid = currentUid;
                tasksHeld = false;
                publishStatus(Phase.CAP_WAIT, dryRun ? realUid : currentUid, target.uid,
                        "今日轮次已达上限（" + done + "/" + limit + " 轮），等午夜恢复");
                currentHost.resume();
                Log.accountSwitch("自动切号🔄️ 今日切号轮次已达上限（" + done + "/" + limit
                        + " 轮），停在 " + label(currentUid) + " 等到午夜 00:00 再开始下一轮");
                return;
            }

            if (dryRun) {
                // 演练：只记计划并推进虚拟游标（到达保持账号时同步模拟轮次等待的起点），
                // 不停任务、不调宿主切换、不记失败；计划节奏由 tick 的单轮一计划闸门控制
                st.setDryRunVirtualUid(target.uid);
                if (roundEnd || target.arrivingHold) {
                    st.setHoldEnteredAt(now);
                    st.setRoundEndUid(target.uid);
                } else if (atRoundEnd) {
                    st.setHoldEnteredAt(0);
                    st.setRoundEndUid("");
                }
                st.persist();
                dryRunAwaitingRun = true;
                tasksHeld = false;
                publishStatus(Phase.RUNNING, realUid, target.uid,
                        "演练：计划切换到 " + label(target.uid));
                Log.accountSwitch("自动切号🔄️【演练】计划切换: " + label(currentUid)
                        + " -> " + label(target.uid)
                        + (roundEnd ? "（本轮结束）" : "")
                        + "，演练模式不真正执行");
                return;
            }

            String loginId = resolveLoginId(target.uid, config, hostMap);
            Log.accountSwitch("自动切号🔄️ 开始切换: " + label(currentUid) + " -> " + label(target.uid)
                    + (roundEnd ? "（本轮结束）" : userStart ? "（你点了开始自动切号）" : ""));
            quiesce(currentHost);
            if (!AccountSwitchConfig.read().isAccountSwitchEnabled()) {
                releaseToCurrent(currentHost, "自动切换登录账号已关闭，取消本次切号");
                return;
            }
            if (scheduledPreempt) {
                abortForScheduled();
                return;
            }
            AlipayAccountSwitchBridge.SwitchResult result =
                    AlipayAccountSwitchBridge.switchToAccount(target.uid, loginId);
            if (!result.isAccepted()) {
                long delay = handleSwitchFailure(st, fromUid, target.uid, result);
                failRecover(currentHost, delay);
                return;
            }
            // 已受理：进入确认阶段。确认期间即使被定时切号抢占也不中断——
            // 登录态正在迁移，硬打断只会把状态搞得更乱，定时流程会在落地后接管
            phase = Phase.CONFIRMING;
            confirmFromUid = fromUid;
            confirmTargetUid = target.uid;
            confirmArrivingHold = target.arrivingHold;
            confirmRoundEnd = roundEnd;
            confirmLeavingRoundEnd = leavingRoundEnd || userStart;
            lastConfirmActual = null;
            publishStatus(Phase.CONFIRMING, fromUid, target.uid, "等待切换落地");
            if (waitForAccount(target.uid, CONFIRM_TIMEOUT_MILLIS)) {
                confirmTargetUid = null;
                confirmRoundEnd = false;
                loadAccount(currentHost, fromUid, target.uid, target.arrivingHold,
                        leavingRoundEnd || userStart, roundEnd);
                return;
            }
            // 确认超时 ≠ 失败：进入未知态，任务保持暂停，tick 持续对账到截止时刻
            confirmDeadline = System.currentTimeMillis() + CONFIRM_UNKNOWN_MILLIS;
            publishStatus(Phase.CONFIRMING, fromUid, target.uid, "确认超时，未知态对账中");
            Log.accountSwitch("自动切号🔄️ 等待账号切换超时，进入未知态继续对账（最长 "
                    + (CONFIRM_UNKNOWN_MILLIS / 60_000L) + " 分钟），期间任务保持暂停");
        } catch (Throwable t) {
            Log.accountSwitch("自动切号🔄️ 切换流程异常（堆栈见异常日志）: " + t);
            Log.printStackTrace(TAG + "#切换账号失败", t);
            failRecover(currentHost, FAILED_RETRY_MILLIS);
        } finally {
            lastSwitchEndAt = System.currentTimeMillis();
            if (phase == Phase.SWITCHING) {
                phase = Phase.RUNNING;
            }
        }
    }

    /**
     * 定时切号：切换到常态保持账号并立即执行一轮；
     * 保持账号不可用（未配置/无登录记录/隔离中）时退回生效顺序里第一个合格账号。
     */
    private static void flowScheduled() {
        Host currentHost = host;
        if (currentHost == null) {
            tasksHeld = false;
            phase = Phase.RUNNING;
            return;
        }
        try {
            AccountSwitchConfig.Snapshot config = AccountSwitchConfig.readFresh();
            if (!config.isAccountSwitchEnabled()) {
                releaseToCurrent(currentHost, "自动切换登录账号已关闭，取消定时切号");
                return;
            }
            String currentUid = AlipayAccountSwitchBridge.currentUid();
            if (StringUtil.isEmpty(currentUid)) {
                Log.accountSwitch("自动切号🔄️ 读取当前登录账号失败，取消定时切号");
                scheduleRetryOrGiveUp(currentHost, "读取当前登录账号失败");
                return;
            }
            Map<String, AlipayAccountSwitchBridge.HostAccount> hostMap = hostMap();
            AccountSwitchState st = state();
            long now = System.currentTimeMillis();
            Set<String> eligible = new HashSet<>();
            List<String> uids = new ArrayList<>();
            for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
                if (account == null || StringUtil.isEmpty(account.getUid())) {
                    continue;
                }
                uids.add(account.getUid());
                if (RotationRules.eligibleTarget(account.isSwitchEnabled(),
                        AccountConfigProbe.isMasterEnabled(account.getUid()),
                        !StringUtil.isEmpty(resolveLoginId(account.getUid(), config, hostMap)),
                        st.isQuarantined(account.getUid(), now))) {
                    eligible.add(account.getUid());
                }
            }
            // 排队这 20 秒里当前号可能已经不在轮换内了：定时也是自己切，收手等按钮
            if (!config.isAccountSwitchDryRun()
                    && membershipOf(config, currentUid) != RotationRules.Membership.IN_ROTATION) {
                lastMembershipCheckAt = 0;
                Log.accountSwitch("自动切号🔄️ 定时点到了，但当前账号不在轮换内，这次定时跳过，"
                        + "等你点「开始自动切号任务」");
                failRecover(currentHost, 0L);
                return;
            }
            // 演练模式：规划同样从虚拟当前账号出发，真实登录账号不动
            boolean dryRun = config.isAccountSwitchDryRun();
            String realUid = currentUid;
            if (dryRun) {
                String virtual = st.getDryRunVirtualUid();
                if (!StringUtil.isEmpty(virtual) && uids.contains(virtual)) {
                    currentUid = virtual;
                }
            } else if (!StringUtil.isEmpty(st.getDryRunVirtualUid())) {
                st.setDryRunVirtualUid("");
                st.persist();
            }
            String holdUid = config.getAccountSwitchFinalAccountUid();
            List<String> effective = SwitchPlanner.effectiveOrder(uids, holdUid);
            /*
             * 保持账号总开关关着（读不到配置也算）：跳过这个时间点，不挑别的号顶上
             * （2026-12-20 定案）。定时点是用户排给保持账号的，拿别的号凑数会把
             * 轮次和计数都搅乱；没选保持账号、或保持账号不在名单里，才走下面的
             * 「第一个合格账号」兜底。隔离/没登录记录这类临时不可用也保持原兜底。
             */
            if (!StringUtil.isEmpty(holdUid) && uids.contains(holdUid)
                    && !AccountConfigProbe.isMasterEnabled(holdUid)) {
                scheduledRetryCount = 0;
                Log.accountSwitch("自动切号🔄️ 定时点到了，但常态保持账号 " + label(holdUid)
                        + " 的总开关关着，这次定时跳过，不挑别的账号顶上");
                if (dryRun) {
                    tasksHeld = false;
                    phase = Phase.RUNNING;
                    return;
                }
                failRecover(currentHost, 0L);
                return;
            }
            String targetUid = null;
            if (SwitchPlanner.isHoldUsable(effective, holdUid, eligible)) {
                targetUid = holdUid;
            } else {
                for (String uid : effective) {
                    if (eligible.contains(uid)) {
                        targetUid = uid;
                        break;
                    }
                }
            }
            if (targetUid == null) {
                Log.accountSwitch("自动切号🔄️ 定时切号未找到可切换的账号");
                failRecover(currentHost, FAILED_RETRY_MILLIS);
                return;
            }
            if (dryRun) {
                // 演练：只记计划并推进虚拟游标（与真实成功一样记下保持账号进入时刻），
                // 不停任务、不调宿主切换、不占用定时重试预算
                st.setDryRunVirtualUid(targetUid);
                st.setHoldEnteredAt(now);
                st.setRoundEndUid(targetUid);
                st.persist();
                dryRunAwaitingRun = true;
                tasksHeld = false;
                scheduledRetryCount = 0;
                publishStatus(Phase.RUNNING, realUid, targetUid,
                        "演练：定时计划切到 " + label(targetUid));
                Log.accountSwitch("自动切号🔄️【演练】定时切号计划: " + label(currentUid)
                        + " -> " + label(targetUid) + "，演练模式不真正执行");
                phase = Phase.RUNNING;
                return;
            }
            String loginId = resolveLoginId(targetUid, config, hostMap);
            boolean sameAccount = targetUid.equals(currentUid);
            Log.accountSwitch("自动切号🔄️ 定时切号开始: " + label(currentUid) + " -> " + label(targetUid));
            publishStatus(Phase.SWITCHING, currentUid, targetUid, "定时切号开始");
            quiesce(currentHost);
            if (!sameAccount) {
                AlipayAccountSwitchBridge.SwitchResult result =
                        AlipayAccountSwitchBridge.switchToAccount(targetUid, loginId);
                if (!result.isAccepted()) {
                    long delay = handleSwitchFailure(st, currentUid, targetUid, result);
                    // 定时切号是硬需求：普通失败按定时重试预算再试，分类处理已隔离/熔断的不硬试
                    if (result.status == AlipayAccountSwitchBridge.SwitchStatus.REJECTED
                            || result.status == AlipayAccountSwitchBridge.SwitchStatus.ERROR) {
                        scheduleRetryOrGiveUp(currentHost, "切号被拒 " + result.status);
                    } else {
                        failRecover(currentHost, delay);
                    }
                    return;
                }
                if (!waitForAccount(targetUid, CONFIRM_TIMEOUT_MILLIS)) {
                    Log.accountSwitch("自动切号🔄️ 定时切号等待账号切换超时");
                    scheduleRetryOrGiveUp(currentHost, "等待账号切换超时");
                    return;
                }
            }
            if (scheduledPreempt) {
                // 执行期间又有新的定时点到达：放弃本次，等新的定时流程重新执行
                Log.accountSwitch("自动切号🔄️ 新的定时切号已接管，取消本次切换");
                abortForScheduled();
                return;
            }
            tasksHeld = false;
            if (currentHost.initialize(targetUid, true)) {
                scheduledRetryCount = 0;
                st.setHoldEnteredAt(System.currentTimeMillis());
                st.setRoundEndUid(targetUid);
                lastMembershipCheckAt = 0;
                if (!sameAccount) {
                    // 定时切到轮收尾账号：这一轮计入全天上限；同账号只是「重开一轮」，
                    // 没有完成一轮，不计（否则同一轮会被重复计数）。
                    // 0.1950：手动轮次不计数，跑完清标志。
                    if (isManualRound()) {
                        st.setManualRoundActive(false);
                        Log.accountSwitch("手动切号✅ 本轮完成（未计数）");
                    } else {
                        st.recordRoundCompleted(AccountSwitchState.todayKey(System.currentTimeMillis()));
                    }
                }
                st.clearFailures(targetUid);
                st.clearGlobalFailures();
                st.recordSwitch(currentUid, targetUid, System.currentTimeMillis(), "scheduled_ok");
                st.persist();
                nextAttemptAt = 0;
                publishStatus(Phase.RUNNING, targetUid, "", "定时切号完成");
                Log.accountSwitch("自动切号🔄️ 定时切号完成，已切换到 " + label(targetUid) + " 并开始执行");
            } else {
                Log.accountSwitch("自动切号🔄️ 切换后加载账号失败");
                scheduleRetryOrGiveUp(currentHost, "切换后加载账号失败");
                return;
            }
            phase = Phase.RUNNING;
        } catch (Throwable t) {
            Log.accountSwitch("自动切号🔄️ 定时切号异常（堆栈见异常日志）: " + t);
            Log.printStackTrace(TAG + "#定时切号失败", t);
            scheduleRetryOrGiveUp(currentHost, "定时切号异常");
        } finally {
            lastSwitchEndAt = System.currentTimeMillis();
            if (phase == Phase.SWITCHING) {
                phase = Phase.RUNNING;
            }
        }
    }

    /** 静默：先推进账号纪元作废旧线程，再停任务并等它们退出（等不到也不硬卡） */
    private static void quiesce(Host currentHost) {
        tasksHeld = true;
        RunGeneration.advanceAccountEpoch();
        currentHost.pause();
        if (!ModelTask.waitForAllTaskStopped(WAIT_TASK_STOPPED_MILLIS)) {
            Log.accountSwitch("自动切号🔄️ 旧账号任务未在 " + (WAIT_TASK_STOPPED_MILLIS / 1000)
                    + " 秒内完全退出；账号纪元已推进，旧线程将在检查点作废，继续切换");
        }
    }

    /**
     * 切号请求被拒的分类处理（两个流程共用）：只更新落盘状态并记录日志，
     * 恢复运行由调用方决定（普通轮换走 failRecover，定时切号走重试预算）。
     * 需手动登录 → 隔离该账号（看门狗检测到手动登录后自动解除）；
     * 方法缺失 → 全局熔断；其余 → 失败计数、单账号预算隔离、全局预算熔断。
     *
     * @return 建议的下次重试间隔
     */
    private static long handleSwitchFailure(AccountSwitchState st,
                                            String fromUid, String targetUid,
                                            AlipayAccountSwitchBridge.SwitchResult result) {
        long now = System.currentTimeMillis();
        switch (result.status) {
            case NEED_MANUAL_LOGIN:
                st.quarantine(targetUid, now + QUARANTINE_MANUAL_MILLIS,
                        AccountSwitchState.REASON_MANUAL_LOGIN);
                st.recordSwitch(fromUid, targetUid, now, "need_manual_login");
                st.persist();
                Log.accountSwitch("自动切号🔄️ 目标账号 " + label(targetUid)
                        + " 需要先手动登录一次，已隔离该账号（手动登录后自动解除），本次跳过");
                return FAILED_RETRY_MILLIS;
            case METHOD_MISSING:
                st.setSwitchDisabledUntil(now + GLOBAL_DISABLE_MILLIS);
                st.recordSwitch(fromUid, targetUid, now, "method_missing");
                st.persist();
                Log.accountSwitch("自动切号🔄️ 当前支付宝版本未找到切号方法，已熔断切号 "
                        + (GLOBAL_DISABLE_MILLIS / 60_000L) + " 分钟，请关注模块更新");
                return FAILED_RETRY_MILLIS;
            default:
                int failures = st.recordFailure(targetUid);
                int global = st.recordGlobalFailure();
                if (failures >= ACCOUNT_FAILURE_BUDGET) {
                    st.quarantine(targetUid, now + QUARANTINE_REPEATED_MILLIS,
                            AccountSwitchState.REASON_REPEATED_FAILURES);
                    Log.accountSwitch("自动切号🔄️ 目标账号 " + label(targetUid) + " 连续失败 "
                            + failures + " 次，已隔离 " + (QUARANTINE_REPEATED_MILLIS / 60_000L)
                            + " 分钟");
                }
                if (global >= GLOBAL_FAILURE_BUDGET) {
                    st.setSwitchDisabledUntil(now + GLOBAL_DISABLE_MILLIS);
                    Log.accountSwitch("自动切号🔄️ 全局连续失败达 " + global + " 次，已熔断切号 "
                            + (GLOBAL_DISABLE_MILLIS / 60_000L) + " 分钟");
                }
                st.recordSwitch(fromUid, targetUid, now, "failed:" + result.status);
                st.persist();
                Log.accountSwitch("自动切号🔄️ 切号被拒（" + result.status + "：" + result.detail
                        + "），目标 " + label(targetUid));
                return backoffMillis(failures);
        }
    }

    /** 指数退避：60s 起，每多失败一次翻倍，上限 30 分钟 */
    private static long backoffMillis(int consecutiveFailures) {
        int shift = Math.min(Math.max(consecutiveFailures - 1, 0), 5);
        return Math.min(FAILED_RETRY_MILLIS << shift, BACKOFF_CAP_MILLIS);
    }

    /**
     * 加载目标账号并收尾：成功清失败计数、维护轮次标记；失败按实际账号恢复。
     * roundEnd 表示本次切换意味着一轮结束（切入保持账号，或保持账号不可用时回绕到
     * 生效顺序第一个合格账号）：此时记一轮完成。演练模式不走这里（演练分支提前返回），
     * 所以这里记的都是真实轮次。
     */
    private static void loadAccount(Host currentHost, String fromUid, String targetUid,
                                    boolean arrivingHold, boolean leavingRoundEnd, boolean roundEnd) {
        tasksHeld = false;
        if (currentHost.initialize(targetUid, true)) {
            AccountSwitchState st = state();
            long now = System.currentTimeMillis();
            st.clearFailures(targetUid);
            st.clearGlobalFailures();
            if (arrivingHold || roundEnd) {
                // 切入轮收尾账号（保持账号，或没保持账号时的回绕点）：
                // 轮次等待从这一刻起算，账号也落盘，重启后不用现猜收尾点是谁。
                // 点按钮直接切到保持账号也走这里，但 roundEnd=false、不计数
                st.setHoldEnteredAt(now);
                st.setRoundEndUid(targetUid);
            } else if (leavingRoundEnd) {
                // 离开轮收尾账号开始新一轮：清掉收尾标记
                st.setHoldEnteredAt(0L);
                st.setRoundEndUid("");
            }
            if (roundEnd) {
                // 0.1950：手动轮次不计数，跑完清标志（UI 轮询它恢复按钮可用）。
                if (isManualRound()) {
                    st.setManualRoundActive(false);
                    Log.accountSwitch("手动切号✅ 本轮完成（未计数）");
                } else {
                    st.recordRoundCompleted(AccountSwitchState.todayKey(now));
                    int limit = AccountSwitchConfig.getAccountSwitchDailyRoundLimit();
                    int done = st.getRoundsToday(AccountSwitchState.todayKey(now));
                    Log.accountSwitch("自动切号🔄️ 本轮完成，今日已完成 " + done + " 轮"
                            + (limit > 0 ? "（上限 " + limit + " 轮）" : ""));
                }
            }
            st.recordSwitch(fromUid, targetUid, now, "ok");
            st.persist();
            nextAttemptAt = 0;
            // 下个 tick 就复查资格：点了按钮切过来，等待通知该马上撤，不等 5 秒节流
            lastMembershipCheckAt = 0;
            publishStatus(Phase.RUNNING, targetUid, "",
                    "已切换到 " + label(targetUid) + (arrivingHold ? "（本轮结束）" : ""));
            Log.accountSwitch("自动切号🔄️ 已切换到账号: " + label(targetUid)
                    + (arrivingHold ? "（本轮结束）" : ""));
        } else {
            Log.accountSwitch("自动切号🔄️ 切换后加载账号失败，按实际登录账号恢复");
            recoverToActual(currentHost, FAILED_RETRY_MILLIS);
            return;
        }
        phase = Phase.RUNNING;
    }

    /** 按事实恢复：实际登录哪个账号就加载哪个；加载不了就走 resume 的对账重载 */
    private static void recoverToActual(Host currentHost, long retryDelayMillis) {
        String actual = AlipayAccountSwitchBridge.currentUid();
        if (StringUtil.isEmpty(actual)) {
            actual = currentHost.currentUid();
        }
        tasksHeld = false;
        boolean loaded = false;
        if (!StringUtil.isEmpty(actual) && !actual.equals(currentHost.currentUid())) {
            loaded = currentHost.initialize(actual, true);
        }
        if (!loaded) {
            try {
                currentHost.resume();
            } catch (Throwable t) {
                Log.printStackTrace(TAG + "#恢复任务失败", t);
            }
        }
        // resume 会触发 onAccountRunStarted，这里在它之后设置退避才不会被覆盖
        nextAttemptAt = System.currentTimeMillis() + retryDelayMillis;
        publishStatus(Phase.RUNNING, actual, "", "按实际账号恢复运行");
        phase = Phase.RUNNING;
    }

    /** 切号未发生（被拒/取消/异常）：恢复当前账号运行并设置退避 */
    private static void failRecover(Host currentHost, long retryDelayMillis) {
        if (scheduledPreempt) {
            abortForScheduled();
            return;
        }
        tasksHeld = false;
        try {
            // resume 内部会核对登录账号与内存配置，登录态其实已变时按实际账号重载
            currentHost.resume();
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#恢复任务失败", t);
        }
        nextAttemptAt = System.currentTimeMillis() + retryDelayMillis;
        publishStatus(Phase.RUNNING, currentHost.currentUid(), "", null);
        phase = Phase.RUNNING;
    }

    /** 开关被关掉时取消本次切换并恢复运行 */
    private static void releaseToCurrent(Host currentHost, String message) {
        Log.accountSwitch("自动切号🔄️ " + message);
        tasksHeld = false;
        try {
            currentHost.resume();
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#恢复任务失败", t);
        }
        publishStatus(Phase.RUNNING, currentHost.currentUid(), "", "已取消切换，恢复运行");
        phase = Phase.RUNNING;
    }

    /** 定时切号已接管：任务保持停止，本流程直接退出，tick 随即提交定时流程 */
    private static void abortForScheduled() {
        Log.accountSwitch("自动切号🔄️ 定时切号已接管，取消本次切号");
        tasksHeld = true;
        phase = Phase.RUNNING;
    }

    /** 定时切号失败：预算内先按实际账号恢复运行、60 秒后重试；预算耗尽则放弃本次 */
    private static void scheduleRetryOrGiveUp(Host currentHost, String reason) {
        if (scheduledRetryCount < SCHEDULED_MAX_RETRY) {
            scheduledRetryCount++;
            scheduledPending = true;
            scheduledFireAt = System.currentTimeMillis() + FAILED_RETRY_MILLIS;
            // 等待确认超时这类失败里，登录态可能正在迁移：按事实恢复，
            // 避免用旧账号的配置在新登录态下跑任务（迟到落地由看门狗兜底）
            recoverToActual(currentHost, 0L);
            Log.accountSwitch("自动切号🔄️ 定时切号失败（" + reason + "），60 秒后重试（第 "
                    + scheduledRetryCount + " 次）");
        } else {
            scheduledRetryCount = 0;
            Log.accountSwitch("自动切号🔄️ 定时切号重试次数已达上限，放弃本次（" + reason + "）");
            failRecover(currentHost, FAILED_RETRY_MILLIS);
            return;
        }
        phase = Phase.RUNNING;
    }

    /** 轮询等待登录态落到目标账号；中途读到目标即成功 */
    private static boolean waitForAccount(String targetUid, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(SWITCH_POLL_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            String currentUid = AlipayAccountSwitchBridge.currentUid();
            if (targetUid.equals(currentUid)) {
                return true;
            }
        }
        return targetUid.equals(AlipayAccountSwitchBridge.currentUid());
    }

    // ------------------------------------------------------------------
    // 账号信息工具
    // ------------------------------------------------------------------

    private static Map<String, AlipayAccountSwitchBridge.HostAccount> hostMap() throws Throwable {
        Map<String, AlipayAccountSwitchBridge.HostAccount> map = new LinkedHashMap<>();
        for (AlipayAccountSwitchBridge.HostAccount account : AlipayAccountSwitchBridge.accounts()) {
            if (account != null) {
                map.put(account.uid, account);
            }
        }
        return map;
    }

    /** 切号用的登录标识：优先支付宝本地登录记录，其次配置里存的 */
    private static String resolveLoginId(String uid, AccountSwitchConfig.Snapshot config,
                                         Map<String, AlipayAccountSwitchBridge.HostAccount> hostMap) {
        AlipayAccountSwitchBridge.HostAccount hostAccount = hostMap.get(uid);
        if (hostAccount != null && !StringUtil.isEmpty(hostAccount.loginId)) {
            return hostAccount.loginId;
        }
        for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
            if (account != null && uid.equals(account.getUid())) {
                return account.getLoginId();
            }
        }
        return null;
    }

    /** 某个号在不在轮换内（名单/切号开关/总开关，读不到配置按关） */
    private static RotationRules.Membership membershipOf(
            AccountSwitchConfig.Snapshot config, String uid) {
        if (config == null || StringUtil.isEmpty(uid)) {
            return RotationRules.Membership.NOT_IN_LIST;
        }
        for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
            if (account != null && uid.equals(account.getUid())) {
                return RotationRules.membership(true, account.isSwitchEnabled(),
                        AccountConfigProbe.isMasterEnabled(uid));
            }
        }
        return RotationRules.Membership.NOT_IN_LIST;
    }

    /** 在轮换内的账号数：切号开关和总开关都开着。隔离/登录记录是临时的，不进这个数 */
    private static int countRotationMembers(AccountSwitchConfig.Snapshot config) {
        int count = 0;
        if (config == null) {
            return 0;
        }
        for (AccountSwitchConfig.Account account : config.getAccountSwitchAccounts()) {
            if (account != null && !StringUtil.isEmpty(account.getUid())
                    && account.isSwitchEnabled()
                    && AccountConfigProbe.isMasterEnabled(account.getUid())) {
                count++;
            }
        }
        return count;
    }

    private static String firstEligible(List<String> effective, Set<String> eligible) {
        if (effective == null || eligible == null) {
            return null;
        }
        for (String uid : effective) {
            if (eligible.contains(uid)) {
                return uid;
            }
        }
        return null;
    }

    /** 全天轮次上限是否已达：上限为 0 表示不限；计数按天归属，跨天自动清零 */
    private static boolean isDailyRoundLimitReached(AccountSwitchConfig.Snapshot config,
                                                    AccountSwitchState st) {
        if (config == null || st == null) {
            return false;
        }
        int limit = config.getAccountSwitchDailyRoundLimit();
        if (limit <= 0) {
            return false;
        }
        return st.getRoundsToday(AccountSwitchState.todayKey(System.currentTimeMillis())) >= limit;
    }

    /** 次日 00:00 的时刻（毫秒）：轮次上限等待的恢复点 */
    private static long nextMidnightMillis() {
        Calendar calendar = TimeUtil.getToday();
        calendar.add(Calendar.DAY_OF_YEAR, 1);
        return calendar.getTimeInMillis();
    }

    /** 日志和通知统一打码显示账号：登录名打码后展示，查不到再退回昵称/打码 uid。
     * 不在名单里的号以前会把完整 uid 打出来，通知上更不该露 */
    private static String label(String uid) {
        if (StringUtil.isEmpty(uid)) {
            return "未知";
        }
        for (AccountSwitchConfig.Account account : AccountSwitchConfig.getAccountSwitchAccounts()) {
            if (account != null && uid.equals(account.getUid())) {
                String masked = AlipayAccountSwitchBridge.maskLoginId(account.getLoginId());
                if (!StringUtil.isEmpty(masked)) {
                    return masked;
                }
                if (!StringUtil.isEmpty(account.getName())) {
                    return account.getName();
                }
                break;
            }
        }
        return uid.length() <= 4 ? "****"
                : uid.substring(0, 2) + "****" + uid.substring(uid.length() - 2);
    }

    private static final class DaemonThreadFactory implements ThreadFactory {

        private int index;

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "AccountSwitch-" + (++index));
            thread.setDaemon(true);
            return thread;
        }
    }
}
