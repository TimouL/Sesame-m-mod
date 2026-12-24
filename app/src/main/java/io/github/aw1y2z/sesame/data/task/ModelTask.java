package io.github.aw1y2z.sesame.data.task;

import static io.github.aw1y2z.sesame.model.normal.base.BaseModel.taskRpcRequest;

import io.github.aw1y2z.sesame.entity.UserEntity;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;
import lombok.Getter;
import io.github.aw1y2z.sesame.data.Model;
import io.github.aw1y2z.sesame.data.ModelConfig;
import io.github.aw1y2z.sesame.data.ModelField;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.ModelType;
import io.github.aw1y2z.sesame.data.ScriptRunState;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.model.normal.base.BaseModel;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.RunGeneration;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public abstract class ModelTask extends Model {

    /**
     * 正在运行的模型任务：模型实例 → 本次运行记录。
     * <p>key 是模型实例（同一实例的下一代会复用同一个 key），value 记录代际号与线程。
     */
    private static final Map<ModelTask, TaskRun> MAIN_TASK_MAP = new ConcurrentHashMap<>();

    /** 一次模型运行的记录 */
    private static final class TaskRun {

        /** 本次运行的代际号 */
        final long generation;
        /** 派发时快照的轮次号：异步起跑也归到派发的那一轮 */
        volatile long roundId;
        /** 真正跑起来的线程；线程池异步提交，起来之前为 null */
        volatile Thread thread;
        /** 线程是否已经起来过（起来过又退出才算结束） */
        volatile boolean started;
        /** 派发时登记的分组作用域：同分组多模型（保护）共享一个，汇总成一组 */
        volatile Log.Scope groupScope;
        /** 派发时快照的触发方式：线程池晚起跑时全局值可能已被下一轮改掉，不能现读 */
        volatile String trigger;

        TaskRun(long generation) {
            this.generation = generation;
        }
    }

    /** 本模型的代际编号：stopTask 递增，旧代在下一个检查点作废退出，无需 join 阻塞调用方 */
    private volatile long generation = 0;

    /**
     * 起跑前登记的运行记录：{@link #startTask} 同步写入，线程真正开始时回填线程。
     * <p>必须与「线程开始」解耦：线程池是异步的，若等到线程真正跑起来才登记，
     * 登记与「本轮是否已结束」的判断之间会有空窗，调度器可能误判任务已全部结束。
     */
    private volatile TaskRun startRun;

    /** 执行槽（只限本实例；重载后是新对象，跨实例靠代际令牌在检查点退出）：抢不到即放弃，不用实例锁 */
    private final AtomicBoolean running = new AtomicBoolean(false);

    public boolean isRunning() {
        return running.get();
    }

    private static final int MODEL_COUNT = Math.max(getModelArray().length, 1);

    /**
     * 是否正在「派发一轮任务」。
     * <p>一轮任务里模型是逐个起跑的（每个模型之间有 750ms 间隔），
     * 前一个模型刚结束、后一个还没起跑的那一小段时间里，线程表也是空的。
     * 若只看线程表，切号会在这段空窗里误判「本轮已跑完」，
     * 于是把后面还没跑的模型连同这一轮一起丢掉，账号就只剩零星几个模型在跑。
     * 派发期间一律视为「本轮未完成」。
     */
    private static volatile boolean roundDispatching = false;

    /**
     * 轮次号：整轮（startAllTask）与单分组执行（startGroupTask）都算新一轮，
     * 开始时递增；派发时写进 TaskRun，供起跑的模型记轮次与风控归属去重用。
     */
    private static final java.util.concurrent.atomic.AtomicLong ROUND_SEQ =
            new java.util.concurrent.atomic.AtomicLong(0);
    private static volatile long currentRoundId = 0;

    /**
     * 主任务线程池：每个模型占一条线程（core = 模型数），上限 2 倍模型数，饱和后回退到调用线程执行。
     * <p>SynchronousQueue 不排队，故不存在「撤销已提交但尚未开始的那一轮」这种操作。
     */
    private static final ThreadPoolExecutor MAIN_THREAD_POOL = new ThreadPoolExecutor(MODEL_COUNT, MODEL_COUNT * 2, 30L, TimeUnit.SECONDS, new SynchronousQueue<>(), new ThreadPoolExecutor.CallerRunsPolicy());

    private final Map<String, ChildModelTask> childTaskMap = new ConcurrentHashMap<>();

    private ChildTaskExecutor childTaskExecutor;

    /** 上轮中断持久标记：分组开始写标记文件、正常结束删；进程被杀标记留存，
     * 下次进程首轮该分组开始时补记「上轮中断」。同分组并发模型用引用计数，
     * 最后一个结束才删标记。 */
    private static final Map<String, Integer> GROUP_RUNNING_REFS = new ConcurrentHashMap<>();
    private static final java.util.Set<String> GROUP_MARKER_CHECKED =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static volatile String lastTriggerLabel = "定时";

    /**
     * 下一轮的触发方式，由真正发起这一轮的人写（界面手动、弹窗、闹钟、定时 tick），
     * {@link #startAllTask} / {@link #startGroupTask} 开轮时取走并清空。
     * <p>为什么不能只靠 {@code ExecContext.triggerLabel()}：它拿「有没有弹窗选择」
     * 猜触发方式，而首页「执行一轮」不带选择、宿主收到时还把 ExecContext 清了，
     * 走 initHandler → 主循环 → startAllTask，跟定时 tick 长得一模一样，
     * 于是手动一轮在日志里写成定时（0.2205 实轮发现）。发起方知道自己是谁，就让它说。
     */
    private static final java.util.concurrent.atomic.AtomicReference<String> NEXT_ROUND_TRIGGER =
            new java.util.concurrent.atomic.AtomicReference<>();

    /** 发起方标注下一轮怎么来的（「手动」/「强制执行」/「定时」）。 */
    public static void markNextRoundTrigger(String label) {
        NEXT_ROUND_TRIGGER.set(label);
    }

    /** 开轮时定触发方式：发起方标了就用它，没标（进程起来自己跑的首轮之类）才回落到 ExecContext 猜。 */
    private static String takeRoundTrigger(String fallback) {
        String marked = NEXT_ROUND_TRIGGER.getAndSet(null);
        lastTriggerLabel = marked != null ? marked : fallback;
        return lastTriggerLabel;
    }

    private static java.io.File groupMarkerFile(String groupCode) {
        return new java.io.File(FileUtil.CONFIG_DIRECTORY_FILE,
                "round_running_" + groupCode.replaceAll("[^A-Za-z0-9_]", "_") + ".mark");
    }

    private static void groupRoundBegin(ModelGroup group) {
        if (group == null) return;
        String code = group.getCode();
        try {
            java.io.File marker = groupMarkerFile(code);
            if (GROUP_MARKER_CHECKED.add(code) && marker.isFile()) {
                Log.moduleSummary("上轮中断：" + group.getName() + "未正常结束（标记于"
                        + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                        .format(new java.util.Date(marker.lastModified())) + "）");
            }
            GROUP_RUNNING_REFS.merge(code, 1, Integer::sum);
            FileUtil.write2File(String.valueOf(System.currentTimeMillis()), marker);
        } catch (Throwable ignored) {
            // 标记失败不影响任务
        }
    }

    private static void groupRoundEnd(ModelGroup group) {
        if (group == null) return;
        String code = group.getCode();
        try {
            Integer refs = GROUP_RUNNING_REFS.compute(code,
                    (k, v) -> v == null || v <= 1 ? null : v - 1);
            if (refs == null) {
                java.io.File marker = groupMarkerFile(code);
                if (marker.isFile()) marker.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    @Getter
    private final Runnable mainRunnable = new Runnable() {

        private final ModelTask task = ModelTask.this;

        @Override
        public void run() {
            // 执行槽已由 startTask 抢住；此处只取快照，stopTask 递增后本代作废
            TaskRun run = task.startRun;
            long myGen = run == null ? task.generation : run.generation;
            run.thread = Thread.currentThread();
            run.started = true;
            // 绑定本代令牌：本线程的 sleep / RPC 入口据此感知作废
            RunGeneration prevGen = RunGeneration.bind(myGen, () -> task.generation);
            // 绑定本线程的账号简称：切号后全局简称会变成新账号，
            // 这里固定成本线程所属账号，避免旧账号的收尾日志被算到新账号头上
            Log.bindThreadAccountLabel(Log.getAccountLabel());
            // 静音计数分层：记下上层残留，本轮只统计自己这段
            int droppedPrev = Log.takeDroppedStaleLogCount();
            // 与执行槽配对：只有真正拿到槽的线程才计入 runningCount；同时驱动状态栏显示当前在跑的模块
            NotificationUtil.trackTaskStart(task.getName());
            // 首页脚本状态徽标的信号源：有任务开始执行即发布执行中
            ScriptRunState.publish(true);
            ModelGroup group = task.getGroup();
            String prevModule = Log.beginModule(group == null ? null : group.getCode());
            long execGeneration = ExecContext.generation();
            // 派发时快照的那份为准：本线程晚起跑时 ExecContext/lastTriggerLabel
            // 都可能已经是下一轮的了，现读会把上一轮标成下一轮的触发方式
            String trigger = run.trigger != null ? run.trigger
                    : io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                    ? "强制执行" : lastTriggerLabel;
            Log.setTrigger(trigger);
            groupRoundBegin(group);
            String account = Log.getThreadAccountLabel();
            // 分组开始行只记一次（保护两个模型并发，首个起跑的记）；开始行打在装作用域之前，
            // 不然它自己会把「本轮无操作」的日志条数撑起来
            Log.Scope groupScope = run.groupScope;
            if (groupScope != null && Log.markGroupStarted(groupScope, account)) {
                // 分组开始行带账号备注/昵称（2026-12-20 用户定）：每行 [账号N] 前缀不动，
                // 只在开始行把「天天3」这类人认得的名字写出来，省得对着序号猜是哪个号。
                // 备注优先、其次昵称；不用 getShowName——它查不到人时回 uid 原文，
                // 查到但没备注昵称时兜底实名，两样都不该进日志。拿不到就回落账号N。
                String nick = null;
                try {
                    String uid = UserIdMap.getCurrentUid();
                    // 账号序号对得上才用这个昵称：本线程的账号简称是起跑时绑的快照，
                    // 万一中间切了号，现读的 uid 已经是别人的了，不能把别人的名字安上来
                    if (!StringUtil.isEmpty(uid) && account != null
                            && account.equals(UserIdMap.getAccountLabel(uid))) {
                        UserEntity self = UserIdMap.get(uid);
                        if (self != null) {
                            nick = !StringUtil.isEmpty(self.getRemarkName())
                                    ? self.getRemarkName().trim()
                                    : !StringUtil.isEmpty(self.getNickName())
                                    ? self.getNickName().trim() : null;
                        }
                    }
                } catch (Throwable ignored) {
                    // 名字只是锦上添花，通讯录没载入/查表抛错都回落账号N，不挡分组开跑
                }
                Log.moduleSummary(groupScope.path() + " 开始"
                        + (account == null ? ""
                                : StringUtil.isEmpty(nick) ? "（" + account + "）"
                                : "（" + nick + " · " + account + "）")
                        + "（触发方式：" + trigger + "）");
            }
            Log.Scope prevScope = Log.installScope(groupScope);
            // 风控归属：本轮的风控事件记到这个分组 / 模块名下；收尾时清空
            io.github.aw1y2z.sesame.util.RiskControlLogger.setTask(
                    group == null ? "" : group.getName(), task.getName());
            // 分组轮次计数：同一轮一个分组只记一次（去重在 GroupRoundCounter 里）
            io.github.aw1y2z.sesame.data.GroupRoundCounter.record(
                    io.github.aw1y2z.sesame.util.idMap.UserIdMap.getCurrentUid(),
                    group == null ? "" : group.getCode(), run.roundId);
            try {
                task.run();
            } catch (TaskCancelledException e) {
                // 取消单列中断，不与失败混算，汇总单独报中断
                Log.markScopeInterrupted();
                Log.record(task.getName() + "⏹中断：代际已作废，本轮提前结束");
            } catch (Throwable t) {
                // Error 也要兜住记在本层，不能穿透 finally 后汇总假完成/线程无声死；
                // 异常只降级结果词，不硬造一个失败任务数（旧法这里加一次、configItem 再加一次）
                Log.markScopeException();
                Log.printStackTrace(t);
            } finally {
                // 作废期间被静音的错误日志条数一并报告，避免真故障无声丢失
                int dropped = Log.takeDroppedStaleLogCount();
                if (dropped > 0) {
                    Log.record(task.getName() + "⏹代际已作废，其间静音错误日志 " + dropped + " 条");
                }
                Log.restoreDroppedStaleLogCount(droppedPrev);
                // 还原而非清空：isSync 会在同一线程嵌套起跑，清掉会抹掉外层令牌
                RunGeneration.restore(prevGen);
                // 分组完成行由登记簿出：引用归零且派发结束才关组，保护两个模型只出一行；
                // 还没到时候（同步模型、派发中跑完的）等 groupDispatchDone 出
                Log.restoreScope(prevScope);
                groupRoundEnd(group);
                Log.finishGroupScope(groupScope);
                Log.endModule(prevModule);
                io.github.aw1y2z.sesame.util.RiskControlLogger.clear();
                // 身份化移除：只删本代登记的那条，避免旧代收尾误删新一代条目
                MAIN_TASK_MAP.remove(task, run);
                task.running.set(false);
                // 本轮最后一个模型结束且不在派发中：清理弹窗选择/force，
                // 不让它残留污染后续定时轮次（同代才清，防误清新触发）
                if (MAIN_TASK_MAP.isEmpty() && !roundDispatching) {
                    ExecContext.clearIfCurrent(execGeneration);
                }
                // 首页脚本状态徽标的信号源：表空了就说明没有任务在跑，发布待机
                publishScriptIdleIfEmpty();
                NotificationUtil.trackTaskEnd(task.getName());
                Log.unbindThreadAccountLabel();
            }
        }

    };

    public ModelTask() {
    }

    @Override
    public final void prepare() {
        childTaskExecutor = newTimedTaskExecutor();
    }

    public String getId() {
        return toString();
    }

    public ModelType getType() {
        return ModelType.TASK;
    }

    public abstract String getName();

    public abstract ModelFields getFields();

    public abstract Boolean check();

    public Boolean isSync() {
        return false;
    }

    public abstract void run();

    public Boolean hasChildTask(String childId) {
        return childTaskMap.containsKey(childId);
    }

    public ChildModelTask getChildTask(String childId) {
        return childTaskMap.get(childId);
    }

    public Boolean addChildTask(ChildModelTask childTask) {
        String childId = childTask.getId();
        childTask.modelTask = this;
        // 执行器可能被 stopTask 清空过（clearAllChildTask 会关掉线程池），
        // 此时重新建一个，否则子任务永远提交不进去（表现为「定时任务再也不执行」）
        ChildTaskExecutor executor = childTaskExecutor;
        if (executor == null || !executor.isUsable()) {
            executor = newTimedTaskExecutor();
            childTaskExecutor = executor;
        }
        // 提交放锁外：池满时 CallerRunsPolicy 会让提交线程就地跑完整段子任务，放进 compute 会卡住整桶
        if (!executor.addChildTask(childTask)) {
            return false;
        }
        ChildModelTask oldTask = childTaskMap.put(childId, childTask);
        if (oldTask != null) {
            oldTask.cancel();
        }
        return true;
    }

    public void removeChildTask(String childId) {
        ChildModelTask childTask = childTaskMap.remove(childId);
        if (childTask != null) {
            ChildTaskExecutor executor = childTaskExecutor;
            if (executor != null) {
                // 通知执行器放锁外，别在 CHM 桶锁内调用可能阻塞的代码
                executor.removeChildTask(childTask);
            }
        }
    }

    public Integer countChildTask() {
        return childTaskMap.size();
    }

    public Boolean startTask() {
        return startTask(false);
    }

    /**
     * 启动一轮。不加 {@code synchronized}：互斥由 {@code running} 执行槽（CAS）保证，被挡住的只是执行
     * 线程自己，不像实例锁那样把整轮时间压给 {@link #stopTask()} 的调用方（宿主 onDestroy 在主线程）。
     * <p>抢槽在本方法内完成，故返回值如实反映「是否真的开始跑」：抢不到返回 false。
     */
    /**
     * 手动一次性动作（如权益列表刷新图标拉库）绕过模块开关与 check 的门：
     * 用户点了就必须跑，不能因为模块没开启/收能量时段静默没反应。默认不绕过。
     */
    protected boolean allowManualBypass() {
        return false;
    }

    public Boolean startTask(Boolean force) {
        if (force) {
            stopTask();
        }
        try {
            // 强制执行忽略模块开关与 check（如收能量时段）；总开关同样忽略，只插件未激活不跑
            if (!allowManualBypass() && !ExecContext.isForce() && (!isEnable() || !check())) {
                return false;
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
            return false;
        }
        if (!running.compareAndSet(false, true)) {
            Log.record(getName() + "⏭本实例上一代未退出，本轮跳过");
            return false;
        }
        // 同步登记：线程池是异步的，若等到线程真正跑起来才登记，
        // 「本轮是否已结束」会在这段空窗里误判为已结束（切号就会切在半路上）
        TaskRun run = new TaskRun(generation);
        run.roundId = currentRoundId;
        run.trigger = lastTriggerLabel;
        startRun = run;
        MAIN_TASK_MAP.put(this, run);
        // 分组作用域在抢槽成功时登记（不是线程起来时）：先跑完的模型才不会在
        // 同组下一个还没派发时把组关掉。没能提交的下面要把引用还回去。
        ModelGroup group = getGroup();
        run.groupScope = Log.registerGroupScope(run.roundId,
                group == null ? "MODEL:" + getName() : group.getCode(),
                group == null ? getName() : group.getName(),
                group == null ? null : group.getCode());
        try {
            if (isSync()) {
                mainRunnable.run();
            } else {
                try {
                    MAIN_THREAD_POOL.execute(mainRunnable);
                } catch (Throwable t) {
                    // 没能提交就要归还槽，否则该模型再也起不来
                    running.set(false);
                    MAIN_TASK_MAP.remove(this, run);
                    Log.finishGroupScope(run.groupScope);
                    publishScriptIdleIfEmpty();
                    throw t;
                }
            }
            return true;
        } catch (Exception e) {
            Log.printStackTrace(e);
            running.set(false);
            MAIN_TASK_MAP.remove(this, run);
            // 同步模型在 mainRunnable 里已经还过引用，这里只兜没跑起来的；
            // finishGroupScope 对已关的组无害（引用减成负数也不会重复出汇总）
            if (!run.started) {
                Log.finishGroupScope(run.groupScope);
            }
            publishScriptIdleIfEmpty();
            return false;
        }
    }

    /**
     * 同步脚本执行状态：任务表空了就说明没有任务在跑，发布待机。
     * （首页账号徽标的信号源，见 ScriptRunState；只在表空时写盘。）
     */
    private static void publishScriptIdleIfEmpty() {
        if (MAIN_TASK_MAP.isEmpty()) {
            ScriptRunState.publish(false);
        }
    }

    public synchronized void stopTask() {
        // 递增代际：旧代在下一个检查点自行退出，无需 join 阻塞调用方。
        // 令牌只覆盖模型主线程；子任务线程未绑定，其取消仍依赖 cancel() 与 clearAllChildTask()
        generation++;
        for (ChildModelTask childModelTask : childTaskMap.values()) {
            try {
                childModelTask.cancel();
            } catch (Exception e) {
                Log.printStackTrace(e);
            }
        }
        if (childTaskExecutor != null) {
            childTaskExecutor.clearAllChildTask();
        }
        childTaskMap.clear();
        // 这里刻意**不**把本实例从 MAIN_TASK_MAP 里摘掉：
        // 递增代际只是「通知」，旧线程要到下一个检查点才真正退出，
        // 提前摘掉会让 isAllTaskFinished() 误判为「任务已全部结束」，
        // 切号就会在旧账号任务还在跑的时候切走 —— 表现就是两个账号同时在处理任务。
        // 真正退出时由线程自己 remove（按代际身份化移除）。
    }

    public static void startAllTask() {
        startAllTask(false);
    }

    public static void startAllTask(Boolean force) {
        takeRoundTrigger(force ? "强制执行"
                : io.github.aw1y2z.sesame.data.task.ExecContext.triggerLabel());
        // 整轮开始：清零本轮收取能量。单分组执行（startGroupTask）不算整轮，故不在此清零
        NotificationUtil.startRound();
        // 新一轮：轮次号递增，派发的模型都归到这一轮（分组轮次计数与风控归属用）
        currentRoundId = ROUND_SEQ.incrementAndGet();
        final long roundId = currentRoundId;
        // 自动触发备份配置文件
        if (!Status.hasFlagToday("Config::backup")) {
            FileUtil.backupConfigV2WithRolling(UserIdMap.getCurrentUid());
            Status.flagToday("Config::backup");
        }
        // 执行BaseModel中自定义执行请求
        taskRpcRequest();
        // 本轮开始：派发期间一律视为「本轮未完成」，直到最后一个模型起跑完
        roundDispatching = true;
        Log.beginGroupDispatch(roundId);
        int startedCount = 0;
        try {
            for (Model model : getModelArray()) {
                // 已停止就不再启动后续模型，否则 MAIN_TASK 会把整轮跑完
                if (RunGeneration.isStale()) {
                    Log.record("⏹已停止，本轮不再启动后续任务");
                    return;
                }
                if (model != null) {
                    if (ModelType.TASK == model.getType()
                            && ((ModelTask) model).matchesExecSelection()) {
                        if (((ModelTask) model).startTask(force)) {
                            startedCount++;
                            // 带代际检查的睡眠：停止时在下一个边界结束整轮（未绑定时同 Thread.sleep）
                            try {
                                TimeUtil.sleep(750);
                            } catch (TaskCancelledException e) {
                                return;
                            }
                        }
                    }
                }
            }
        } finally {
            roundDispatching = false;
            Log.groupDispatchDone(roundId);
            // 一个都没启动（如选中模型全被开关/check 挡）：选择到此消费完，立即清理
            if (startedCount == 0 && MAIN_TASK_MAP.isEmpty()) {
                ExecContext.clearIfCurrent(ExecContext.generation());
            }
        }
    }

    /** 弹窗单元之外的内部选择 key（如权益刷新图标），默认无 */
    protected List<String> extraExecSelectionKeys() {
        return Collections.emptyList();
    }

    /**
     * 本模型是否被弹窗选中：未经过弹窗（定时整轮）全部算选中；
     * 经过弹窗只认勾选的单元/内部 key，未选中的模型不启动，
     * 不能因为同组就把整组模型都跑一遍。
     */
    public boolean matchesExecSelection() {
        if (!ExecContext.hasSelection()) {
            return true;
        }
        try {
            for (ExecUnit unit : getExecUnits()) {
                if (unit != null && ExecContext.isExplicitlySelected(unit.getKey())) {
                    return true;
                }
            }
            for (String key : extraExecSelectionKeys()) {
                if (ExecContext.isExplicitlySelected(key)) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return false;
        }
        return false;
    }

    /**
     * 本模块的可执行功能单元（「执行任务」弹窗的列表行）。
     * <p>默认从字段标注自动生成：标注 ✓（{@code execBypass()}）/△
     * （{@code execRequireSwitch()}）的字段各成一行，key 取字段 code、
     * 名称取字段显示名、说明取字段 description，△ 行说明后标注「需先开开关」；
     * ✗（{@code execNotListed()}）与未标注字段不进列表。另可经
     * {@link #extraExecUnits()} 补无对应开关字段的 unit（新 key 类）。
     * <p>一个字段都没标注、也没有 extra unit 时回落旧行为：整模块一行
     * （key 取类名）。一旦标注了任意字段，整模块行消失、弹窗只列标注项，
     * 所以逐模块补全必须在同一提交里把每个分发点的选择门控
     * （{@link #unitSelected(String)}）与 ✗ 守卫（{@link #unlistedAllowed()}）
     * 一并接上，否则选一项仍跑全模块已启用项（含 ✗ 项）。
     * <p>魔盒、芝麻信用覆盖本方法手工列 unit，不走自动生成，行为不变；
     * 其 △ 项逐模块补全时改四参 {@link ExecUnit} 构造或字段标注。
     * <p>字段从 ModelConfig 注册表读，不再调 {@code getFields()}——
     * 那会新建一整套字段对象顶掉成员变量，配置里加载的值全丢。
     * UI 进程也会调用（弹窗列数据），实现不得依赖 libxposed 类。
     */
    public List<ExecUnit> getExecUnits() {
        List<ExecUnit> units = new ArrayList<>();
        // 是否已按新口径标注过（含只标了 ✗）：标过就不再回落整模块一行，
        // 否则全 ✗ 模块仍会在弹窗出现整模块行、强制选中跑全模块
        boolean migrated = false;
        try {
            ModelConfig config = getModelConfigMap().get(getClass().getSimpleName());
            if (config != null) {
                for (ModelField<?> field : config.getFields().values()) {
                    if (field == null || field.getCode() == null) {
                        continue;
                    }
                    ExecUnitType type = field.getExecUnitType();
                    if (type != null) {
                        migrated = true;
                    }
                    if (type != ExecUnitType.FORCE_BYPASS
                            && type != ExecUnitType.REQUIRE_SWITCH) {
                        continue;
                    }
                    String title = StringUtil.isEmpty(field.getName())
                            ? field.getCode() : field.getName();
                    String desc = field.getDescription() == null ? "" : field.getDescription();
                    if (type == ExecUnitType.REQUIRE_SWITCH
                            && !desc.contains("需先开开关")) {
                        desc = desc.isEmpty() ? "需先开开关" : desc + "（需先开开关）";
                    }
                    units.add(new ExecUnit(field.getCode(), title, desc, type));
                }
            }
            List<ExecUnit> extras = extraExecUnits();
            if (extras != null && !extras.isEmpty()) {
                migrated = true;
            }
            for (ExecUnit extra : extras == null ? Collections.<ExecUnit>emptyList() : extras) {
                if (extra == null || extra.getKey() == null
                        || extra.getType() == ExecUnitType.NOT_LISTED) {
                    continue;
                }
                boolean duplicate = false;
                for (ExecUnit unit : units) {
                    if (extra.getKey().equals(unit.getKey())) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    String desc = extra.getDesc();
                    if (extra.isRequireSwitch() && !desc.contains("需先开开关")) {
                        desc = desc.isEmpty() ? "需先开开关" : desc + "（需先开开关）";
                        extra = new ExecUnit(extra.getKey(), extra.getTitle(), desc, extra.getType());
                    }
                    units.add(extra);
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
            units.clear();
            migrated = true; // fail-closed: 异常不回落整模块
        }
        if (units.isEmpty() && !migrated) {
            return Collections.singletonList(new ExecUnit(getClass().getSimpleName(), getName(), ""));
        }
        return units;
    }

    /**
     * 无对应开关字段的补充 unit（计划表里的「新 key」类，如新村收取、每日肥料包）：
     * 覆盖返回手工 unit，与字段标注自动生成的合并（同 key 时字段标注优先）。
     * △ extra unit 的说明同样自动标注「需先开开关」；✗ extra unit 不进列表。
     * 实现须廉价、无副作用：弹窗列数据与分发判断都会调。
     */
    protected List<ExecUnit> extraExecUnits() {
        return Collections.emptyList();
    }

    /**
     * 选择门控：某 unit 本轮是否该跑。弹窗轮只认勾选的 unit；
     * 非弹窗轮（定时整轮）全部算选中、全跑。每个分发点都要过这一道，
     * 基础设施段（进主页、遍历好友）可照跑、其内子动作各自门控。
     * <pre>{@code
     * if (unitSelected("collectEnergy") && switchOn(collectEnergy, "collectEnergy")) { ... }
     * }</pre>
     */
    protected final boolean unitSelected(String unitKey) {
        return ExecContext.isUnitSelected(unitKey);
    }

    /** 选择门控（字段版）：unit key 取字段 code。 */
    protected final boolean unitSelected(ModelField<?> field) {
        return field != null && unitSelected(field.getCode());
    }

    /** 是否弹窗轮（经过「执行任务」弹窗选择）。弹窗轮才做选择门控。 */
    protected final boolean popupRound() {
        return ExecContext.isPopupRound();
    }

    /**
     * ✗ 整项不列的动作本轮是否允许跑：仅非弹窗轮按原开关跑，
     * 弹窗轮任何选择都不触发。✗ 分发点必须加这道守卫：
     * <pre>{@code
     * if (unlistedAllowed() && exchangeSwitch.isRawOn()) { ... }
     * }</pre>
     */
    protected final boolean unlistedAllowed() {
        return ExecContext.isUnlistedAllowed();
    }

    /**
     * 本模块某 unit 的标注类型：先查同 code 字段标注，再查 {@link #extraExecUnits()}；
     * 都没有返回 null（旧手工 unit/整模块 unit，按 ✓ 语义处理）。
     */
    protected final ExecUnitType execUnitTypeOf(String unitKey) {
        if (unitKey == null) {
            return null;
        }
        try {
            ModelConfig config = getModelConfigMap().get(getClass().getSimpleName());
            if (config != null) {
                ModelField<?> field = config.getModelField(unitKey);
                if (field != null && field.getExecUnitType() != null) {
                    return field.getExecUnitType();
                }
            }
            for (ExecUnit extra : extraExecUnits()) {
                if (extra != null && unitKey.equals(extra.getKey())) {
                    return extra.getType();
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        return null;
    }

    /** 强制执行是否绕某 unit 的开关/当日已完成标记（按本模块标注判定，△/✗ 永不绕）。 */
    private boolean forceBypassesUnit(String unitKey) {
        // 非强制/未选中时不必查标注类型，定时轮开关判断不增加开销
        if (!ExecContext.isForce() || !ExecContext.isExplicitlySelected(unitKey)) {
            return false;
        }
        return ExecContext.forceBypasses(unitKey, execUnitTypeOf(unitKey));
    }

    /**
     * 开关判断：读原始值；强制+选中 unitKey 且 unit 为 ✓/旧单元时绕开
     * （父开关绕过传子 unit 的 key）；△/✗ 字段永不绕，△/✗ unit 的任何开关都不绕。
     * <pre>{@code
     * // ✓ 项：自身开关与父开关强制都绕
     * if (unitSelected(signIn) && switchOn(parentSwitch, "signIn")
     *         && switchOn(signIn, "signIn") && !doneToday("signIn::done", "signIn")) { ... }
     * // △ 项：开关关着强制选中也不跑，记跳过说明
     * if (unitSelected(waterFriend)) {
     *     if (!switchOn(waterFriend, "waterFriend")) { logSkip("需先开开关"); }
     *     else { ... }
     * }
     * }</pre>
     */
    protected final boolean switchOn(BooleanModelField field, String unitKey) {
        if (field == null) {
            return false;
        }
        if (field.isRawOn()) {
            return true;
        }
        ExecUnitType fieldType = field.getExecUnitType();
        if (fieldType == ExecUnitType.REQUIRE_SWITCH
                || fieldType == ExecUnitType.NOT_LISTED) {
            return false;
        }
        return forceBypassesUnit(unitKey);
    }

    /** 开关判断（自身 unit）：unit key 取字段 code。 */
    protected final boolean switchOn(BooleanModelField field) {
        return field != null && switchOn(field, field.getCode());
    }

    /**
     * 当日已完成标记（已签到/已领取/已处理类）是否已置：
     * ✓/旧 unit 在强制+选中时绕过（返回 false，照跑、服务端状态兜底）；
     * △/✗ 不绕。与 {@link #limitFlagToday(String)} 区分：
     * 上限/熔断/黑名单/失败计数类标记永不绕，用后者。
     */
    protected final boolean doneToday(String flagTag, String unitKey) {
        return Status.hasFlagToday(flagTag) && !forceBypassesUnit(unitKey);
    }

    /** 当日已完成标记（字段版）：unit key 取字段 code。 */
    protected final boolean doneToday(String flagTag, ModelField<?> field) {
        return doneToday(flagTag, field == null ? null : field.getCode());
    }

    /**
     * 当日上限/熔断/封控/黑名单/停试类标记是否已置：永不绕，
     * 强制执行也照读原值。与 {@link #doneToday(String, String)} 的区别
     * 只在语义标注，方便逐模块审计时 grep 区分两类标记。
     */
    protected final boolean limitFlagToday(String flagTag) {
        return Status.hasFlagToday(flagTag);
    }

    /** 当日计数（次数上限/失败计数类）：永不绕，强制执行也照读原值。 */
    protected final int limitCountToday(String flagTag) {
        return Status.getIntFlagToday(flagTag);
    }

    /**
     * 只执行指定分组下的任务（{@code groupCode} 取 {@link ModelGroup#getCode()}）。
     * <p>配置页的"执行"按钮必须通过广播交给<strong>注入进程</strong>跑：模块 App 自己的进程没有
     * libxposed 类（{@code ApplicationHook}/{@code hook.Toast}/{@code NotificationUtil} 一碰就是
     * NoClassDefFoundError），而且那是个 UI 进程，把任务循环压在主线程上会直接卡死界面。
     *
     * @return 实际触发的任务数
     */
    public static int startGroupTask(String groupCode) {
        // 先把触发方式取走：下面没目标就直接返回，标注留着会串到下一轮头上
        takeRoundTrigger(io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                ? "强制执行" : "手动");
        List<Model> targets = new ArrayList<>();
        for (Model model : getModelArray()) {
            if (model == null || ModelType.TASK != model.getType()) {
                continue;
            }
            ModelGroup group = model.getGroup();
            if (group == null || !groupCode.equals(group.getCode())) {
                continue;
            }
            if (!((ModelTask) model).matchesExecSelection()) {
                continue;
            }
            targets.add(model);
        }
        if (targets.isEmpty()) {
            ExecContext.clearIfCurrent(ExecContext.generation());
            return 0;
        }
        // 手动执行分组也算新一轮：先清零本轮收取能量，再起跑
        NotificationUtil.startRound();
        // 新一轮：轮次号递增（与 startAllTask 同款语义）
        currentRoundId = ROUND_SEQ.incrementAndGet();
        final long roundId = currentRoundId;
        int count = 0;
        roundDispatching = true;
        Log.beginGroupDispatch(roundId);
        try {
            for (Model model : targets) {
                if (((ModelTask) model).startTask(false)) {
                    count++;
                }
            }
        } finally {
            roundDispatching = false;
            Log.groupDispatchDone(roundId);
            if (count == 0 && MAIN_TASK_MAP.isEmpty()) {
                ExecContext.clearIfCurrent(ExecContext.generation());
            }
        }
        return count;
    }

    public static void stopAllTask() {
        for (Model model : getModelArray()) {
            if (model != null) {
                try {
                    if (ModelType.TASK == model.getType()) {
                        ((ModelTask) model).stopTask();
                    }
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            }
        }
    }

    /**
     * 本轮任务是否已全部结束（不含未来到点的定时子任务）。
     * <p>自动切号用它判断"当前账号跑完了没有"：模型线程都退出、且没有仍在等待触发的子任务，才允许切号。
     */
    public static boolean isAllTaskFinished() {
        // 正在派发新一轮：还有模型没起跑，此时线程表为空也不代表本轮跑完
        if (roundDispatching) {
            return false;
        }
        if (!MAIN_TASK_MAP.isEmpty()) {
            // 线程已死却还挂在表里（收尾异常）：按已结束处理，避免永久卡住切号
            for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
                if (isStillRunning(entry.getValue())) {
                    return false;
                }
            }
            MAIN_TASK_MAP.clear();
        }
        long now = System.currentTimeMillis();
        for (Model model : getModelArray()) {
            if (model == null || ModelType.TASK != model.getType()) {
                continue;
            }
            ModelTask task = (ModelTask) model;
            for (ChildModelTask childTask : task.childTaskMap.values()) {
                if (childTask == null || Boolean.TRUE.equals(childTask.getIsCancel())) {
                    continue;
                }
                Long execTime = childTask.getExecTime();
                if (execTime == null || execTime <= 0 || execTime <= now) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 只读诊断：任务为什么还没全部结束。返回空串表示已全部结束。
     * <p>与 {@link #isAllTaskFinished()} 的区别：不修改任何状态（不清理线程表），
     * 供切号调度在长时间等不到任务结束时定位卡点——哪个模型线程还活着、
     * 哪个子任务条目一直不退出，避免「切号静默失效却查不到原因」。
     */
    public static String diagnoseUnfinished() {
        if (roundDispatching) {
            return "新一轮任务派发中";
        }
        for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
            if (isStillRunning(entry.getValue())) {
                TaskRun run = entry.getValue();
                String state = run.thread == null
                        ? "线程未启动" : "线程存活 " + run.thread.getName();
                return "模型任务运行中: " + entry.getKey().getName() + "（" + state + "）";
            }
        }
        long now = System.currentTimeMillis();
        for (Model model : getModelArray()) {
            if (model == null || ModelType.TASK != model.getType()) {
                continue;
            }
            ModelTask task = (ModelTask) model;
            for (ChildModelTask childTask : task.childTaskMap.values()) {
                if (childTask == null || Boolean.TRUE.equals(childTask.getIsCancel())) {
                    continue;
                }
                Long execTime = childTask.getExecTime();
                if (execTime == null || execTime <= 0) {
                    return "子任务条目异常: " + task.getName() + "/" + childTask.getId()
                            + "（execTime=" + execTime + "）";
                }
                if (execTime <= now) {
                    return "子任务未退出: " + task.getName() + "/" + childTask.getId()
                            + "（已到期 " + ((now - execTime) / 1000L) + " 秒仍在表中）";
                }
            }
        }
        return "";
    }

    /**
     * 仍在运行的模型任务数量（含正在收尾的旧代线程）。
     * <p>切号时用它判断"旧账号的线程真的退出了没有"：{@link #isAllTaskFinished()}
     * 只能反映瞬时状态，线程退出是异步的，需要轮询确认。
     */
    public static int getRunningTaskCount() {
        return MAIN_TASK_MAP.size();
    }

    /**
     * 某次模型运行是否仍在进行。
     * <p>线程还没起来（线程池排队中）也算在进行中——那种情况很快就会起来。
     * 线程起来过又已经死掉、却没把自己从表里摘掉（收尾异常）算已结束，
     * 否则一次异常就能把切号永久卡死。
     */
    private static boolean isStillRunning(TaskRun run) {
        if (run == null) {
            return false;
        }
        Thread thread = run.thread;
        if (thread == null) {
            // 还没起来：要么正在排队，要么提交后立刻被取消
            return !run.started;
        }
        return thread.isAlive();
    }

    /**
     * 等待所有模型线程真正退出（最多等 {@code timeoutMillis}）。
     * <p>切号前必须调用：{@link #stopTask()} 只是递增代际通知旧线程退出，
     * 旧线程要到下一个检查点才真正结束。不等它退出会出现「旧账号的收尾动作」
     * 与「新账号的任务」重叠——表现就是两个账号同时在处理同一个任务。
     *
     * @return 是否在超时内全部退出
     */
    public static boolean waitForAllTaskStopped(long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            boolean allStopped = true;
            for (Map.Entry<ModelTask, TaskRun> entry : MAIN_TASK_MAP.entrySet()) {
                if (isStillRunning(entry.getValue())) {
                    allStopped = false;
                    break;
                }
            }
            if (allStopped) {
                MAIN_TASK_MAP.clear();
                return true;
            }
            if (System.currentTimeMillis() >= deadline) {
                return false;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private ChildTaskExecutor newTimedTaskExecutor() {
        ChildTaskExecutor childTaskExecutor;
        Integer timedTaskModel = BaseModel.getTimedTaskModel().getValue();
        if (timedTaskModel == BaseModel.TimedTaskModel.SYSTEM) {
            childTaskExecutor = new SystemChildTaskExecutor();
        } else if (timedTaskModel == BaseModel.TimedTaskModel.PROGRAM) {
            childTaskExecutor = new ProgramChildTaskExecutor();
        } else {
            throw new RuntimeException("not found childTaskExecutor");
        }
        return childTaskExecutor;
    }

    public static class ChildModelTask implements Runnable {

        @Getter
        private ModelTask modelTask;

        @Getter
        private final String id;

        @Getter
        private final String group;

        private final Runnable runnable;

        @Getter
        private final Long execTime;

        private CancelTask cancelTask;

        @Getter
        private Boolean isCancel = false;

        public ChildModelTask() {
            this(null, null, () -> {
            }, 0L);
        }

        public ChildModelTask(String id) {
            this(id, null, () -> {
            }, 0L);
        }

        public ChildModelTask(String id, String group) {
            this(id, group, () -> {
            }, 0L);
        }

        protected ChildModelTask(String id, long execTime) {
            this(id, null, null, execTime);
        }

        /*protected ChildModelTask(String id, String group, Long time) {
            this(id, group, null, time);
        }*/

        public ChildModelTask(String id, Runnable runnable) {
            this(id, null, runnable, 0L);
        }

        public ChildModelTask(String id, String group, Runnable runnable) {
            this(id, group, runnable, 0L);
        }

        public ChildModelTask(String id, String group, Runnable runnable, Long execTime) {
            if (StringUtil.isEmpty(id)) {
                id = toString();
            }
            if (StringUtil.isEmpty(group)) {
                group = "DEFAULT";
            }
            if (runnable == null) {
                runnable = setRunnable();
            }
            this.id = id;
            this.group = group;
            // 子任务（能量蹲点/喂鸡定时/预约浇水等）触发时原轮多半已封口：
            // 构造时捕获作用域与归属，迟到定论转轮外汇总，不污染已出的轮，也不静默丢
            this.runnable = Log.wrap(runnable);
            this.execTime = execTime;
        }

        public Runnable setRunnable() {
            return null;
        }

        public final void run() {
            // 子任务线程继承所属模块：这些流程日志也带模块 tag（嵌套时恢复上层）
            ModelTask owner = modelTask;
            ModelGroup group = owner == null ? null : owner.getGroup();
            String prevModule = Log.beginModule(group == null ? null : group.getCode());
            try {
                runnable.run();
            } finally {
                Log.endModule(prevModule);
            }
        }

        protected void setCancelTask(CancelTask cancelTask) {
            this.cancelTask = cancelTask;
        }

        /**
         * 叠加一个取消动作，而不是覆盖已有的。
         * <p>子任务的取消往往需要同时做两件事（如：撤掉延迟投递 + 取消线程池里的 future），
         * 覆盖式赋值会丢掉前一个，导致切号后已投递的子任务仍会醒来执行。
         */
        protected void appendCancelTask(CancelTask extra) {
            CancelTask previous = cancelTask;
            cancelTask = () -> {
                if (previous != null) {
                    previous.cancel();
                }
                extra.cancel();
            };
        }

        public final void cancel() {
            if (cancelTask != null) {
                try {
                    cancelTask.cancel();
                    isCancel = true;
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            }
        }

    }

    public interface CancelTask {

        void cancel();

    }

}
