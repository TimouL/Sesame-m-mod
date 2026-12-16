package io.github.aw1y2z.sesame.util;

import com.elvishew.xlog.LogLevel;
import com.elvishew.xlog.Logger;
import com.elvishew.xlog.XLog;
import com.elvishew.xlog.flattener.PatternFlattener;
import com.elvishew.xlog.printer.Printer;
import com.elvishew.xlog.printer.file.FilePrinter;
import com.elvishew.xlog.printer.file.backup.NeverBackupStrategy;
import com.elvishew.xlog.printer.file.clean.NeverCleanStrategy;
import com.elvishew.xlog.printer.file.naming.FileNameGenerator;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Log {

    static {
        XLog.init(LogLevel.ALL);
    }

    public static final ThreadLocal<SimpleDateFormat> DATE_FORMAT_THREAD_LOCAL = new ThreadLocal<SimpleDateFormat>() {

        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        }

    };

    public static final ThreadLocal<SimpleDateFormat> DATE_TIME_FORMAT_THREAD_LOCAL = new ThreadLocal<SimpleDateFormat>() {

        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        }

    };

    public static final ThreadLocal<SimpleDateFormat> OTHER_DATE_TIME_FORMAT_THREAD_LOCAL = new ThreadLocal<SimpleDateFormat>() {

        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.getDefault());
        }

    };

    /**
     * runtime 日志文件的共用打印机。
     * <p>5 个 tag（RUNTIME / FOREST / GOLDENBEANS / FARM / OTHER）共写同一个 runtime 文件，
     * 共用一组缓冲与后台 worker，避免多个 printer 同时写同一文件带来的行交错与线程浪费。
     */
    private static final Printer RUNTIME_FILE_PRINTER = new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
            .fileNameGenerator(new CustomDateFileNameGenerator("runtime"))
            .backupStrategy(new NeverBackupStrategy())
            .cleanStrategy(new NeverCleanStrategy())
            .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
            .build();

    /** 通用运行日志（不在模块上下文时使用），tag 为 RUNTIME */
    private static final Logger runtimeLogger = XLog.tag("RUNTIME").printers(RUNTIME_FILE_PRINTER).build();

    /**
     * 当前线程所属模块（{@code ModelGroup.getCode()}，如 FOREST/FARM/…）。
     * <p>只决定流程日志在运行日志里的 tag：查看器的 tag 过滤条据此按模块切分流程。
     * 模块结果不经过这里，它们只写各自的分类文件。
     */
    private static final ThreadLocal<String> MODULE_TAG = new ThreadLocal<>();

    /** 按 tag 缓存的运行日志 logger：同一个文件、同一组缓冲，只是 tag 不同 */
    private static final Map<String, Logger> RUNTIME_TAG_LOGGERS = new ConcurrentHashMap<>();

    private static Logger runtimeLoggerOf(String tag) {
        if (StringUtil.isEmpty(tag)) {
            return runtimeLogger;
        }
        Logger logger = RUNTIME_TAG_LOGGERS.get(tag);
        if (logger == null) {
            logger = XLog.tag(tag).printers(RUNTIME_FILE_PRINTER).build();
            RUNTIME_TAG_LOGGERS.put(tag, logger);
        }
        return logger;
    }

    /**
     * 进入模块上下文：本线程后续的流程日志带上该模块 tag。
     *
     * @return 上一个 tag（可能为 null），收尾时原样传回 {@link #endModule} 以支持嵌套
     */
    public static String beginModule(String moduleTag) {
        String prev = MODULE_TAG.get();
        if (StringUtil.isEmpty(moduleTag)) {
            MODULE_TAG.remove();
        } else {
            MODULE_TAG.set(moduleTag);
        }
        return prev;
    }

    /** 恢复模块上下文；{@code prev} 为 null 表示退出最外层（回落到 RUNTIME tag） */
    public static void endModule(String prev) {
        if (StringUtil.isEmpty(prev)) {
            MODULE_TAG.remove();
        } else {
            MODULE_TAG.set(prev);
        }
    }

    /** 写运行日志：受「查看运行日志」开关控制，tag 取当前模块（无则 RUNTIME） */
    private static void runtimeWrite(String s) {
        if (!io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableViewRuntimeLog()) {
            return;
        }
        runtimeLoggerOf(MODULE_TAG.get()).i(withUser(s));
    }

    private static final Logger debugLogger = XLog.tag("DEBUG").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("debug"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    private static final Logger forestLogger = XLog.tag("FOREST").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("forest"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    private static final Logger goldenBeansLogger = XLog.tag("GOLDENBEANS").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("goldenbeans"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    private static final Logger magicBoxLogger = XLog.tag("MAGICBOX").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("magicbox"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    /** 自动切号专用日志：切号事件独立成文件，不再混在运行日志里 */
    private static final Logger accountSwitchLogger = XLog.tag("ACCOUNTSWITCH").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("accountswitch"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    private static final Logger farmLogger = XLog.tag("FARM").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("farm"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    private static final Logger otherLogger = XLog.tag("OTHER").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("other"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    private static final Logger errorLogger = XLog.tag("ERROR").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new CustomDateFileNameGenerator("error"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    /** 风控任务日志：固定名 riskcontrol.log 不跨天清、容量轮转保留最新（同会员兑换），常开 */
    private static final Logger riskControlLogger = XLog.tag("RISKCONTROL").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new FixedFileNameGenerator("riskcontrol.log"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d yyyy-MM-dd HH:mm:ss.SSS} {t}: {m}"))
                    .build()).build();

    /** 会员兑换独立日志：固定名不跨天清，容量轮转保留最新（2026-12-15 定稿） */
    private static final Logger memberExchangeLogger = XLog.tag("MEMBEREXCHANGE").printers(
            new FilePrinter.Builder(FileUtil.LOG_DIRECTORY_FILE.getPath())
                    .fileNameGenerator(new FixedFileNameGenerator("memberexchange.log"))
                    .backupStrategy(new NeverBackupStrategy())
                    .cleanStrategy(new NeverCleanStrategy())
                    .flattener(new PatternFlattener("{d yyyy-MM-dd HH:mm:ss} {t}: {m}"))
                    .build()).build();

    /** 写会员兑换日志并双写运行；只记结果与可读异常，拉库流水不进这里 */
    public static void memberExchange(String s) {
        countModuleLog();
        try {
            rotateIfTooLarge(new java.io.File(FileUtil.LOG_DIRECTORY_FILE, "memberexchange.log"), 8L * 1024 * 1024);
            memberExchangeLogger.i(withUser(s));
        } catch (Throwable ignored) {
        }
        runtimeWrite(s);
    }

    static void rotateIfTooLarge(java.io.File f, long maxBytes) {
        try {
            if (f == null || !f.isFile() || f.length() <= maxBytes) return;
            byte[] all = java.nio.file.Files.readAllBytes(f.toPath());
            int keep = (int) (maxBytes / 2);
            int from = all.length - keep;
            while (from < all.length && all[from] != '\n') from++;
            if (from < all.length) from++;
            java.nio.file.Files.write(f.toPath(), java.util.Arrays.copyOfRange(all, from, all.length));
        } catch (Throwable ignored) {
        }
    }

    public static class FixedFileNameGenerator implements FileNameGenerator {
        private final String name;
        public FixedFileNameGenerator(String name) { this.name = name; }
        @Override public boolean isFileNameChangeable() { return false; }
        @Override public String generateFileName(int logLevel, long timestamp) { return name; }
    }

    /** 写风控任务日志：账号已由调用方写进正文（字段里），这里不再补 [账号N] 前缀，避免重复。 */
    public static void riskControl(String s) {
        try {
            rotateIfTooLarge(new java.io.File(FileUtil.LOG_DIRECTORY_FILE, "riskcontrol.log"), 8L * 1024 * 1024);
            riskControlLogger.i(s);
            runtimeWrite("风控事件：" + (s == null ? "" : s.split("\n", 2)[0]));
        } catch (Throwable ignored) {
            // 日志写入失败也不影响任务
        }
    }

    /**
     * 当前账号简称（账号1、账号2…），由 {@code UserIdMap} 在 uid 变化时写入；未知时为 null。
     * <p>刻意缓存成普通字段，而不是每条日志回头去问 UserIdMap：本模块的 UI 进程里没有
     * libxposed API，而 UserIdMap 引用了 ApplicationHook（继承 XposedModule），在 UI 进程里
     * 触达它可能抛 NoClassDefFoundError 把界面搞崩。日志是全项目最高频的调用，
     * 不能背这个依赖。
     */
    private static volatile String accountLabel = null;

    /**
     * 当前线程绑定的账号简称。
     * <p>切号时全局 {@link #accountLabel} 会立刻变成新账号，而旧账号的线程要等到下一个检查点
     * 才真正退出，这期间它的日志会被打成新账号——看上去就是「两个账号在处理同一个任务」。
     * 任务线程起跑时把当时的账号简称快照进本字段，日志就始终归到它自己所属的账号。
     */
    private static final ThreadLocal<String> THREAD_ACCOUNT_LABEL = new ThreadLocal<>();

    public static void setAccountLabel(String label) {
        accountLabel = StringUtil.isEmpty(label) ? null : label;
    }

    /** 当前全局账号简称（切号后会立刻变成新账号） */
    public static String getAccountLabel() {
        return accountLabel;
    }

    /**
     * 当前线程的账号简称：任务线程起跑时绑定的快照优先（切号后旧账号线程的收尾日志
     * 仍归旧账号），没绑定时回落到全局简称，都没有返回 null。
     */
    public static String getThreadAccountLabel() {
        String label = THREAD_ACCOUNT_LABEL.get();
        return label != null ? label : accountLabel;
    }

    /** 绑定当前线程的账号简称：任务线程起跑时调用，使本线程的日志不再受切号影响 */
    public static void bindThreadAccountLabel(String label) {
        if (StringUtil.isEmpty(label)) {
            THREAD_ACCOUNT_LABEL.remove();
        } else {
            THREAD_ACCOUNT_LABEL.set(label);
        }
    }

    /** 解绑当前线程的账号简称（任务线程收尾时调用） */
    public static void unbindThreadAccountLabel() {
        THREAD_ACCOUNT_LABEL.remove();
    }

    /**
     * 统一日志写入口：在消息前加上账号简称（账号1、账号2…），便于多账号下区分日志来源。
     * <p>序号由 {@code UserIdMap} 首次出现时分配并持久化，与配置页显示的账号序号一致；
     * 日志里**不写 uid、也不写昵称**，避免日志被分享/导出时把账号信息带出去。
     * <p>查看器按「时间 tag: 正文」解析，前缀会落在正文里，不影响解析。
     */
    private static String withUser(String msg) {
        // 线程绑定优先：切号期间旧账号线程的日志仍归旧账号，不会被新账号"抢走"
        String label = THREAD_ACCOUNT_LABEL.get();
        if (label == null) {
            label = accountLabel;
        }
        String safe = desensitize(msg); return label == null ? safe : "[" + label + "]" + safe;
    }

    /**
     * 模块结果日志双写（2026-12-15 定稿）：专项文件简洁结果 + 运行日志完整时间线。
     * 专项开关只管专项文件，关专项不影响运行完整；运行开关只管运行那份。
     */
    private static void writeModuleLog(String s, boolean toFile, Logger fileTarget) {
        if (toFile) {
            fileTarget.i(withUser(s));
        }
        runtimeWrite(s);
    }

    /** 本线程在「代际作废」期间被静音的错误日志条数 */
    private static final ThreadLocal<Integer> staleLogDropped = ThreadLocal.withInitial(() -> 0);

    /** 取出并清零本线程被静音的错误日志条数 */
    public static int takeDroppedStaleLogCount() {
        int dropped = staleLogDropped.get();
        staleLogDropped.set(0);
        return dropped;
    }

    /** 还原上层残留计数：嵌套执行时与 {@link RunGeneration#restore} 一样分层，数字不串 */
    public static void restoreDroppedStaleLogCount(int prev) {
        if (prev == 0) {
            staleLogDropped.remove();
        } else {
            staleLogDropped.set(prev);
        }
    }

    /**
     * 异常分工（2026-12-15 定稿）：完整材料只进异常日志，运行日志只留一行人话摘要；
     * 两边同诊断编号对应。关异常时运行摘要注明诊断已关闭。
     */
    private static void writeError(String s) {
        // 本代已作废：此后本线程的错误日志都是收尾噪音（成片 catch(Throwable) 各打一行），整段静音；
        // 丢弃条数累计，任务收尾时报告，避免把这段时间的真故障无声吞掉
        if (RunGeneration.isStale()) {
            staleLogDropped.set(staleLogDropped.get() + 1);
            return;
        }
        boolean toError = io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableViewErrorLog();
        boolean toRuntime = io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableViewRuntimeLog();
        // 先标失败再 return：日志开关全关也不能让汇总假完成（代际作废走中断单列，不在此标）
        markTaskFailed();
        if (!toError && !toRuntime) {
            return;
        }
        String id = nextDiagnosisId();
        String crumb = breadcrumb();
        String head = "[诊断 " + id + "]" + (crumb.isEmpty() ? "" : " " + crumb);
        if (toError) {
            errorLogger.i(withUser(head + "\n" + s));
        }
        if (toRuntime) {
            String first = s == null ? "" : s.split("\n", 2)[0];
            if (first.length() > 200) first = first.substring(0, 200) + "…";
            runtimeLoggerOf(MODULE_TAG.get()).i(withUser(head + " 失败：" + first
                    + (toError ? "（详情见异常日志）" : "（异常诊断已关闭）")));
        }
    }

    public static void i(String s) {
        runtimeWrite(s);
    }

    public static void i(String tag, String s) {
        i(tag + ", " + s);
    }

    /**
     * 当前任务线程的模块日志计数：用于判断某模块本轮是否产生了实际动作。
     * 计数与各日志开关无关，开关关闭时同样计数。
     */
    private static final ThreadLocal<int[]> MODULE_LOG_COUNTER = new ThreadLocal<>();

    /**
     * 开始统计当前线程的模块日志条数（由 ModelTask 在模块 run() 前调用）
     */
    public static void startModuleLogCount() {
        MODULE_LOG_COUNTER.set(new int[]{0});
    }

    /**
     * 结束统计并返回当前线程的模块日志条数
     */
    public static int stopModuleLogCount() {
        int[] counter = MODULE_LOG_COUNTER.get();
        MODULE_LOG_COUNTER.remove();
        return counter == null ? 0 : counter[0];
    }

    private static void countModuleLog() {
        int[] counter = MODULE_LOG_COUNTER.get();
        if (counter != null) {
            counter[0]++;
        }
    }

    public static void record(String str) {
        countModuleLog();
        // 记录日志(record)已停用,只按「查看运行日志」开关写入运行日志
        runtimeWrite(str);
    }

    /**
     * system 记录(配置加载/保存/重置等)：统一并入运行日志，不再单独写 system.&lt;date&gt;.log。
     * <p>这些调用点旁边本就有一条内容相同的 Log.i，单独建文件只是重复副本，
     * 而且查看器里也没有对应的日志类目。仍受「查看运行日志」开关控制。
     */
    public static void system(String tag, String s) {
        runtimeWrite(tag + ", " + s);
    }

    public static void forest(String s) {
        countModuleLog();
        writeModuleLog(s, io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableForestLog(), forestLogger);
    }

    public static void goldenBeans(String s) {
        countModuleLog();
        writeModuleLog(s, io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableGoldenBeansLog(), goldenBeansLogger);
    }

    public static void magicBox(String s) {
        countModuleLog();
        writeModuleLog(s, io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableMagicBoxLog(), magicBoxLogger);
    }

    /**
     * 自动切号事件日志：只写切号分类文件（accountswitch.&lt;date&gt;.log），
     * 不进运行日志。切号调度/桥层的所有事件都走这里，排查切号问题只看这一个文件；
     * 异常堆栈仍走异常日志（printStackTrace），事件行里会注明。
     */
    public static void accountSwitch(String s) {
        writeModuleLog(s, io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableAccountSwitchLog(), accountSwitchLogger);
    }

    public static void farm(String s) {
        countModuleLog();
        writeModuleLog(s, io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableFarmLog(), farmLogger);
    }

    public static void other(String s) {
        countModuleLog();
        writeModuleLog(s, io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableOtherLog(), otherLogger);
    }

    /**
     * 模块收尾汇总：按当前线程所属模块（{@link #MODULE_TAG}）路由到对应的分类文件。
     * <p>用于 {@code ModelTask} 在模块 run() 结束后打「本轮完成 / 本轮无操作」，是各模块结果汇总的
     * 唯一入口——新增模块只要在 {@code ModelGroup} 里给了 code，这里自动选对分类文件。
     * <p>路由：森林/物种（FOREST/SPECIES）→ forest；庄园/新村/农场（FARM/STALL/ORCHARD）→ farm；
     * 金豆（GOLDENBEANS）→ goldenBeans；其余（海洋/运动/会员/经营/保护/AI/其他）→ other。
     */
    /** 本线程本轮是否还有未处理完的任务（模块可显式声明，见 {@link #markUnresolved}） */
    private static final ThreadLocal<Boolean> MODULE_UNRESOLVED = ThreadLocal.withInitial(() -> false);

    /** 重置本轮未完成标记（由 {@code ModelTask} 在模块 run() 前调用） */
    public static void resetUnresolved() {
        MODULE_UNRESOLVED.set(false);
    }

    /** 模块声明本轮仍有待完成/待领取的任务，收尾汇总会据此打「⏳仍有待处理」 */
    public static void markUnresolved() {
        MODULE_UNRESOLVED.set(true);
    }

    /** 本线程本轮是否有未完成的任务 */
    public static boolean isUnresolved() {
        Boolean v = MODULE_UNRESOLVED.get();
        return v != null && v;
    }

    public static void moduleSummary(String s) {
        String tag = MODULE_TAG.get();
        if ("FOREST".equals(tag) || "SPECIES".equals(tag)) {
            forest(s);
        } else if ("FARM".equals(tag) || "STALL".equals(tag) || "ORCHARD".equals(tag)) {
            farm(s);
        } else if ("GOLDENBEANS".equals(tag)) {
            goldenBeans(s);
        } else if ("MAGIC_BOX".equals(tag)) {
            magicBox(s);
        } else {
            other(s);
        }
    }

    /**
     * 调试诊断行：只在抓包/调试开关开时进运行日志，绝不进抓包文件——
     * 以前走 capture("其他")，安装提示/删除记录ID等非抓包行污染抓包列表与分类筛选。
     */
    public static void debug(String s) {
        if (!io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableDebugLog()) {
            return;
        }
        runtimeWrite("[调试] " + s);
    }

    /**
     * 抓包记录（2026-12-15 定稿）：只按支付宝来源六类 RPC/MTOP/小程序HTTP/H5页面/原生HTTP/WebSocket，
     * 分类结构化存文件（控制符包裹），界面剥离不显示只靠筛选；旧日志无类别归「其他」。
     * 常驻钩子开关决定记不记，开启立即生效不用重启。
     */
    private static final java.util.Set<String> CAPTURE_CATEGORIES = new java.util.HashSet<>(
            java.util.Arrays.asList("RPC", "MTOP", "小程序HTTP", "H5页面", "原生HTTP", "WebSocket"));

    /**
     * 统一跨通道去重：键 = 归一化方法+URL/API + 参数哈希（JSON 排序键、去易变字段），
     * 3 秒窗口内同键只记一条，优先级 MTOP/RPC ＞ 小程序HTTP ＞ 原生HTTP/H5页面。
     * 低优先级先到时延迟 1 秒落盘，给高优先级通道留出到达窗口，到了就丢低的那条；
     * 同通道同键但参数/数据不同是真重复请求，不吞。WebSocket 帧不去重（心跳帧计数有意义）。
     * 旧实现只对 MTOP/RPC 按含时间戳的前 400 字去重，键每次都不同、等于没去重。
     */
    private static final class CaptureEntry {
        final String key;
        final String category;
        final int priority;
        final String paramsHash;
        final String dataHash;
        final long at;
        CaptureEntry(String key, String category, int priority, String paramsHash, String dataHash, long at) {
            this.key = key; this.category = category; this.priority = priority;
            this.paramsHash = paramsHash; this.dataHash = dataHash; this.at = at;
        }
    }

    private static final java.util.List<CaptureEntry> CAPTURE_ENTRIES = new java.util.ArrayList<>();
    private static final java.util.concurrent.ScheduledExecutorService CAPTURE_DELAY =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "Sesame-CaptureDedupe");
                t.setDaemon(true);
                return t;
            });

    private static int capturePriority(String category) {
        if ("MTOP".equals(category) || "RPC".equals(category)) return 3;
        if ("小程序HTTP".equals(category)) return 2;
        return 1;
    }

    private static String captureField(String s, String label, String nextLabel) {
        int start = s.indexOf(label);
        if (start < 0) return "";
        start += label.length();
        int end = nextLabel == null ? s.length() : s.indexOf(nextLabel, start);
        if (end < 0) end = s.length();
        return s.substring(start, end).trim();
    }

    /** 方法行归一化：抽 HTTP 方法+URL（去易变查询参数）或 API 名，通道前缀不进键 */
    private static String normalizeMethodLine(String methodLine) {
        if (methodLine == null) return "";
        String line = methodLine.trim();
        java.util.regex.Matcher urlMatcher =
                java.util.regex.Pattern.compile("(https?://\\S+)").matcher(line);
        if (urlMatcher.find()) {
            String url = urlMatcher.group(1);
            String before = line.substring(0, urlMatcher.start()).trim();
            String method = "";
            for (String token : before.split("\\s+")) {
                if (token.matches("GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS")) method = token;
            }
            int hash = url.indexOf('#');
            if (hash >= 0) url = url.substring(0, hash);
            int q = url.indexOf('?');
            if (q >= 0) {
                StringBuilder kept = new StringBuilder(url.substring(0, q));
                boolean first = true;
                for (String pair : url.substring(q + 1).split("&")) {
                    String name = pair.split("=", 2)[0].toLowerCase(java.util.Locale.ROOT);
                    if (name.equals("timestamp") || name.equals("sign") || name.equals("nonce")
                            || name.equals("_") || name.equals("t") || name.equals("requestid")
                            || name.equals("traceid")) continue;
                    kept.append(first ? "?" : "&").append(pair);
                    first = false;
                }
                url = kept.toString();
            }
            return method + " " + url;
        }
        // 无 URL：MTOP api vX host=.. / RPC api 名，取 API 名本身
        String[] tokens = line.split("\\s+");
        for (String token : tokens) {
            if (!token.equals("MTOP") && !token.equals("RPC") && !token.startsWith("v")
                    && !token.contains("=")) {
                return token;
            }
        }
        return line;
    }

    private static String normalizeParams(String params) {
        if (params == null) return "";
        String trimmed = params.trim();
        if (trimmed.startsWith("{")) {
            try {
                return normalizeJson(new org.json.JSONObject(trimmed));
            } catch (Throwable ignored) {
            }
        }
        return trimmed.replaceAll("\\s+", " ");
    }

    private static String normalizeJson(org.json.JSONObject jo) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        java.util.Iterator<String> it = jo.keys();
        while (it.hasNext()) {
            String k = it.next();
            String lower = k.toLowerCase(java.util.Locale.ROOT);
            if (lower.equals("timestamp") || lower.equals("sign") || lower.equals("nonce")
                    || lower.equals("requestid") || lower.equals("traceid")) continue;
            keys.add(k);
        }
        java.util.Collections.sort(keys);
        StringBuilder sb = new StringBuilder("{");
        for (String k : keys) {
            Object v = jo.opt(k);
            sb.append(k).append('=');
            if (v instanceof org.json.JSONObject) sb.append(normalizeJson((org.json.JSONObject) v));
            else sb.append(String.valueOf(v));
            sb.append(';');
        }
        return sb.append('}').toString();
    }

    private static String shortHash(String s) {
        if (s == null || s.isEmpty()) return "";
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Throwable t) {
            return String.valueOf(s.hashCode());
        }
    }

    private static boolean paramsCompatible(CaptureEntry a, CaptureEntry b) {
        return a.paramsHash.isEmpty() || b.paramsHash.isEmpty()
                || a.paramsHash.equals(b.paramsHash);
    }

    public static void capture(String category, String s) {
        if (!io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableDebugLog()) {
            return;
        }
        if (!CAPTURE_CATEGORIES.contains(category)) {
            // 六类之外不进抓包文件，防调试行再污染分类
            debug(s);
            return;
        }
        if ("WebSocket".equals(category) || s == null) {
            debugLogger.d(withUser("\u0001" + category + "\u0001" + s));
            return;
        }
        String methodLine = captureField(s, "方法: ", "\n参数: ");
        String params = captureField(s, "参数: ", "\n数据: ");
        int dataStart = s.indexOf("\n数据: ");
        String data = dataStart < 0 ? "" : s.substring(dataStart + 5).trim();
        String key = normalizeMethodLine(methodLine);
        if (key.isEmpty()) {
            debugLogger.d(withUser("\u0001" + category + "\u0001" + s));
            return;
        }
        long now = System.currentTimeMillis();
        CaptureEntry entry = new CaptureEntry(key, category, capturePriority(category),
                shortHash(normalizeParams(params)), shortHash(data), now);
        synchronized (CAPTURE_ENTRIES) {
            CAPTURE_ENTRIES.removeIf(e -> now - e.at > 10000);
            for (CaptureEntry prev : CAPTURE_ENTRIES) {
                if (!prev.key.equals(key) || now - prev.at >= 3000
                        || !paramsCompatible(prev, entry)) continue;
                if (prev.priority > entry.priority) return;
                if (prev.priority == entry.priority) {
                    if (!prev.category.equals(category)) return;
                    if (prev.paramsHash.equals(entry.paramsHash)
                            && prev.dataHash.equals(entry.dataHash)) return;
                }
            }
            CAPTURE_ENTRIES.add(entry);
            if (CAPTURE_ENTRIES.size() > 512) {
                CAPTURE_ENTRIES.subList(0, CAPTURE_ENTRIES.size() - 512).clear();
            }
        }
        if (entry.priority >= 3) {
            debugLogger.d(withUser("\u0001" + category + "\u0001" + s));
            return;
        }
        // 低优先级延迟落盘：1 秒内高优先级同键到达则丢弃本条（MTOP/RPC 优先）
        CAPTURE_DELAY.schedule(() -> {
            try {
                if (!io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableDebugLog()) return;
                synchronized (CAPTURE_ENTRIES) {
                    for (CaptureEntry other : CAPTURE_ENTRIES) {
                        if (other != entry && other.key.equals(key)
                                && other.priority > entry.priority
                                && Math.abs(other.at - entry.at) < 3000
                                && paramsCompatible(other, entry)) {
                            return;
                        }
                    }
                }
                debugLogger.d(withUser("\u0001" + category + "\u0001" + s));
            } catch (Throwable ignored) {
            }
        }, 1000, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    public static void error(String s) {
        writeError(s);
    }

    public static void printStackTrace(Throwable t) {
        // 代际作废不是故障：不写堆栈，避免切号/重载时在每个剩余动作上刷屏
        if (t instanceof TaskCancelledException) {
            return;
        }
        writeError(android.util.Log.getStackTraceString(t));
    }

    public static void printStackTrace(String tag, Throwable t) {
        if (t instanceof TaskCancelledException) {
            return;
        }
        writeError(tag + ", " + android.util.Log.getStackTraceString(t));
    }

    /**
     * 记录异常：一次调用同时写异常日志与运行日志，替代成对出现的
     * {@code Log.i(TAG, "xxx err:"); Log.printStackTrace(TAG, t);}。
     * <p>原先那种写法会占两行、只写其中一行时不易察觉，且运行日志里同一个异常会出现两行。
     *
     * @param tag 标签（通常传 TAG）
     * @param msg 说明，如 "answerQuestion err:"
     * @param t   异常
     */
    public static void err(String tag, String msg, Throwable t) {
        if (t instanceof TaskCancelledException) {
            return;
        }
        writeError(tag + ", " + msg + "\n" + android.util.Log.getStackTraceString(t));
    }

    public static String getLogFileName(String logName) {
        SimpleDateFormat sdf = DATE_FORMAT_THREAD_LOCAL.get();
        if (sdf == null) {
            sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        }
        return logName + "." + sdf.format(new Date()) + ".log";
    }

    public static String getFormatDateTime() {
        SimpleDateFormat simpleDateFormat = DATE_TIME_FORMAT_THREAD_LOCAL.get();
        if (simpleDateFormat == null) {
            simpleDateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        }
        return simpleDateFormat.format(new Date());
    }

    public static String getFormatDate() {
        return getFormatDateTime().split(" ")[0];
    }

    public static String getFormatTime() {
        return getFormatDateTime().split(" ")[1];
    }

    /* //日期转换为时间戳 */
    public static long timeToStamp(String timers) {
        Date d = new Date();
        long timeStamp;
        try {
            SimpleDateFormat simpleDateFormat = OTHER_DATE_TIME_FORMAT_THREAD_LOCAL.get();
            if (simpleDateFormat == null) {
                simpleDateFormat = new SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.getDefault());
            }
            Date newD = simpleDateFormat.parse(timers);
            if (newD != null) {
                d = newD;
            }
        } catch (ParseException e) {
            // 解析不了就退回「当前时间」：调用方仍拿到可用值，但要留痕
            debug("时间解析失败，退回当前时间: " + timers);
        }
        timeStamp = d.getTime();
        return timeStamp;
    }


    // ===== 三层面包屑与失败诊断框架（2026-12-15 日志定稿）=====
    private static final ThreadLocal<java.util.Deque<String>> BREADCRUMB = ThreadLocal.withInitial(java.util.ArrayDeque::new);
    private static final ThreadLocal<int[]> RESULT_COUNTER = new ThreadLocal<>(); // 成功/失败/跳过/待处理
    private static final ThreadLocal<java.util.Map<String, Long>> REWARD_COUNTER = new ThreadLocal<>();
    private static final java.util.concurrent.atomic.AtomicLong DIAGNOSIS_SEQ = new java.util.concurrent.atomic.AtomicLong();

    public static String nextDiagnosisId() {
        return Long.toHexString(DIAGNOSIS_SEQ.incrementAndGet() & 0xFFFFF).toUpperCase(Locale.ROOT);
    }

    public static void beginBreadcrumb(String name) {
        if (!StringUtil.isEmpty(name)) BREADCRUMB.get().addLast(name);
    }

    public static void endBreadcrumb() {
        java.util.Deque<String> d = BREADCRUMB.get();
        if (!d.isEmpty()) d.removeLast();
    }

    public static String breadcrumb() {
        return String.join(" › ", BREADCRUMB.get());
    }

    public static void resetResultCounter() {
        RESULT_COUNTER.set(new int[4]);
        REWARD_COUNTER.set(new java.util.LinkedHashMap<>());
    }

    /** 配置启用项开始/完成配对：面包屑带开关字段名，完成行汇总内部计数与耗时；异常标失败后原样抛出 */
    public static void configItem(String name, String code, Runnable body) {
        beginBreadcrumb(name + " › " + code);
        int[] before = resultCounts();
        long startAt = System.currentTimeMillis();
        moduleSummary(breadcrumb() + " 开始");
        boolean ok = true;
        try {
            body.run();
        } catch (RuntimeException | Error e) {
            ok = false;
            countFailed();
            throw e;
        } finally {
            int[] after = resultCounts();
            long costSec = Math.max(0, (System.currentTimeMillis() - startAt) / 1000);
            moduleSummary(breadcrumb() + " 完成：" + (ok ? "完成" : "失败")
                    + "；成功" + (after[0] - before[0]) + "、失败" + (after[1] - before[1])
                    + "、跳过" + (after[2] - before[2]) + "、待处理" + (after[3] - before[3])
                    + "；耗时" + costSec + "秒");
            endBreadcrumb();
        }
    }

    /** 内部任务一行最终结果：成功带服务端确认奖励，失败带人话原因；同时计数供汇总 */
    public static void taskResult(String task, boolean success, String detail) {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[success ? 0 : 1]++;
        String crumb = breadcrumb();
        moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + task + (success ? " 成功" : " 失败")
                + (StringUtil.isEmpty(detail) ? "" : "：" + detail));
    }

    public static void taskSkipped(String task, String reason) {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[2]++;
        String crumb = breadcrumb();
        moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + task + " 跳过：" + reason);
    }

    public static void addReward(String currency, long amount) {
        java.util.Map<String, Long> m = REWARD_COUNTER.get();
        if (m != null && !StringUtil.isEmpty(currency)) m.merge(currency, amount, Long::sum);
    }

    public static String resultSummary() {
        int[] c = RESULT_COUNTER.get();
        if (c == null) return "";
        StringBuilder sb = new StringBuilder("成功").append(c[0]).append("、失败").append(c[1])
                .append("、跳过").append(c[2]).append("、待处理").append(c[3]);
        java.util.Map<String, Long> m = REWARD_COUNTER.get();
        sb.append("；收益 ");
        if (m == null || m.isEmpty()) sb.append("0");
        else {
            boolean first = true;
            for (java.util.Map.Entry<String, Long> e : m.entrySet()) {
                if (!first) sb.append("、");
                sb.append(e.getKey()).append(e.getValue());
                first = false;
            }
        }
        return sb.toString();
    }

    private static final ThreadLocal<String> TRIGGER = new ThreadLocal<>();
    public static void setTrigger(String trigger) { TRIGGER.set(trigger); }
    public static String getTrigger() { String t = TRIGGER.get(); return t == null ? "" : t; }

    private static final ThreadLocal<Boolean> TASK_INTERRUPTED = ThreadLocal.withInitial(() -> false);
    public static void resetTaskInterrupted() { TASK_INTERRUPTED.set(false); }
    public static void markTaskInterrupted() { TASK_INTERRUPTED.set(true); }
    public static boolean isTaskInterrupted() { Boolean v = TASK_INTERRUPTED.get(); return v != null && v; }

    /** 待处理计数 API：内部任务未完成/待领取时调用，计数+标未解决，汇总真实反映 */
    public static void taskPending(String task, String reason) {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[3]++;
        markUnresolved();
        String crumb = breadcrumb();
        moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + task + " 待处理"
                + (StringUtil.isEmpty(reason) ? "" : "：" + reason));
    }

    /** 只计数不记行（入口关着跳过：关着不记行，但汇总计数真实） */
    public static void countSuccess() {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[0]++;
    }

    public static void countFailed() {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[1]++;
    }

    public static void countPending() {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[3]++;
    }

    public static void countSkipped() {
        int[] c = RESULT_COUNTER.get();
        if (c != null) c[2]++;
    }

    /** 本轮计数快照 {成功,失败,跳过,待处理}，无计数器返回全零 */
    public static int[] resultCounts() {
        int[] c = RESULT_COUNTER.get();
        return c == null ? new int[4] : c.clone();
    }

    private static final ThreadLocal<Boolean> TASK_FAILED = ThreadLocal.withInitial(() -> false);
    public static void resetTaskFailed() { TASK_FAILED.set(false); }
    public static void markTaskFailed() { TASK_FAILED.set(true); }
    public static boolean isTaskFailed() { Boolean v = TASK_FAILED.get(); return v != null && v; }

    /** 脱敏：令牌/Cookie/授权/签名/密钥/完整标识/手机号/地址掩码。
     * 覆盖 JSON 字符串形态 "key":"v"、JSON 数字形态 "key":123、key=value、key: v 与 URL 参数。 */
    public static String desensitize(String s) {
        if (s == null) return "";
        String keys = "token|cookie|authorization|sign|secret|password|api[_-]?key|openid|uid|userId|loginId|mobile|phone|address";
        String out = s.replaceAll("(?i)(\"(" + keys + ")\"\\s*:\\s*\")[^\"]*(\")", "$1***$3");
        out = out.replaceAll("(?i)(\"(" + keys + ")\"\\s*:\\s*)[0-9]{6,}", "$1***");
        out = out.replaceAll("(?i)((" + keys + ")(\\s*[:=]\\s*|\\s*:\\s*\"))([^\",\\s}&]+)", "$1***");
        out = out.replaceAll("(?<!\\d)1[3-9]\\d{9}(?!\\d)", "***手机号***");
        out = out.replaceAll("(?<!\\d)\\d{16,}(?!\\d)", "***长账号***");
        return out;
    }

    /** 截断原始返回：统一约 4KB，截断写明原长 */
    public static String truncateRaw(String s) {
        if (s == null) return "";
        String d = desensitize(s);
        if (d.length() <= 4096) return d;
        return d.substring(0, 4096) + "…（原始返回共 " + s.length() + " 字符，已截断）";
    }

    /**
     * 统一失败诊断入口：模块自判失败/MTOP/厂商/RPC success=false 都交这里。
     * 运行留一行摘要，异常留完整材料，同诊断编号；预期业务失败只记结果不进异常。
     */
    public static void diagnosis(String stage, String api, String errorCode, String message,
                                 String rawResponse, String decision, boolean expected) {
        diagnosis(stage, api, errorCode, message, rawResponse, decision, expected,
                1, -1L, "", "", "");
    }

    /** 同类诊断去重：面包屑/接口/错误码/文案相同，10 分钟内后续只计数合并，不重复刷异常日志 */
    private static final java.util.Map<String, long[]> DIAGNOSIS_DEDUPE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 完整诊断：补触发方式/尝试次数/耗时/脱敏参数/预期与实际。
     * @param attempt 尝试次数（从 1 起）；elapsedMs 耗时毫秒（-1 未知）；
     *                params 关键参数（自动脱敏截断）；expectedText 预期；actualText 实际
     */
    public static void diagnosis(String stage, String api, String errorCode, String message,
                                 String rawResponse, String decision, boolean expected,
                                 int attempt, long elapsedMs, String params,
                                 String expectedText, String actualText) {
        String crumb = breadcrumb();
        if (expected) {
            // 预期业务失败不进异常，但必须计数标失败，汇总不得假完成
            int[] c = RESULT_COUNTER.get();
            if (c != null) c[1]++;
            markTaskFailed();
            moduleSummary((crumb.isEmpty() ? "" : crumb + " ") + "失败：" + message);
            return;
        }
        markTaskFailed();
        long now = System.currentTimeMillis();
        String dedupeKey = crumb + "|" + api + "|" + errorCode + "|"
                + (message == null ? "" : message.substring(0, Math.min(80, message.length())));
        long[] seen = DIAGNOSIS_DEDUPE.get(dedupeKey);
        if (seen != null && now - seen[1] < 10 * 60 * 1000L) {
            seen[0]++;
            seen[1] = now;
            runtimeWrite((crumb.isEmpty() ? "" : crumb + " ") + "失败：" + message
                    + "（同类第" + seen[0] + "次，已合并去重；接口=" + api + "；错误码=" + errorCode + "）");
            return;
        }
        DIAGNOSIS_DEDUPE.put(dedupeKey, new long[]{1, now, now});
        if (DIAGNOSIS_DEDUPE.size() > 512) {
            DIAGNOSIS_DEDUPE.entrySet().removeIf(e -> now - e.getValue()[1] > 10 * 60 * 1000L);
        }
        String id = nextDiagnosisId();
        String head = "[诊断 " + id + "]" + (crumb.isEmpty() ? "" : " " + crumb);
        boolean toError = io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getEnableViewErrorLog();
        if (toError) {
            errorLogger.i(withUser(head
                    + "\n触发方式：" + getTrigger()
                    + "\n阶段：" + stage + "\n接口：" + api
                    + "\n尝试次数：" + attempt
                    + "\n耗时：" + (elapsedMs < 0 ? "未知" : elapsedMs + "ms")
                    + "\n错误码：" + errorCode + "\n服务端文案：" + message
                    + "\n关键参数：" + truncateRaw(params)
                    + "\n预期：" + expectedText + "\n实际：" + actualText
                    + "\n原始返回：" + truncateRaw(rawResponse)
                    + "\n处理决定：" + decision));
        }
        runtimeWrite(head + " 失败：" + message + "；接口=" + api + "；错误码=" + errorCode
                + "；处理=" + decision + (toError ? "（详情见异常日志）" : "（异常诊断已关闭）"));
    }

    public static class CustomDateFileNameGenerator implements FileNameGenerator {

        ThreadLocal<SimpleDateFormat> mLocalDateFormat = new ThreadLocal<SimpleDateFormat>() {

            @Override
            protected SimpleDateFormat initialValue() {
                return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            }

        };

        private final String name;

        public CustomDateFileNameGenerator(String name) {
            this.name = name;
        }

        @Override
        public boolean isFileNameChangeable() {
            return true;
        }

        /**
         * Generate a file name which represent a specific date.
         */
        @Override
        public String generateFileName(int logLevel, long timestamp) {
            SimpleDateFormat sdf = mLocalDateFormat.get();
            if (sdf == null) {
                sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            }
            return name + "." + sdf.format(new Date(timestamp)) + ".log";
        }
    }

}
