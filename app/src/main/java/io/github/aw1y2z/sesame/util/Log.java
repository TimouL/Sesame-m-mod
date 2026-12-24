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

    /** 写风控任务日志：账号已由调用方写进正文（字段里），这里不再补 [账号N] 前缀，避免重复。
     *  脱敏走框架唯一一份规则（2026-12-18：此前这里是唯一完全绕开脱敏的写入口）。 */
    public static void riskControl(String s) {
        try {
            rotateIfTooLarge(new java.io.File(FileUtil.LOG_DIRECTORY_FILE, "riskcontrol.log"), 8L * 1024 * 1024);
            riskControlLogger.i(desensitize(s));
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
     * 抓包专用前缀：只补账号简称，<b>不脱敏</b>（2026-12-18 用户定：抓包与本地日志
     * 不脱敏，脱敏只管运行/异常日志那条路，抓包原样留着抠参数用）。
     * 此前抓包跟运行日志共用 withUser，旧规则已经在悄悄洗它；新规则更严，
     * 再共用会把链路关联 id 和 URL 内部参数一起洗废，所以抓包单独走这里。
     */
    private static String withUserRaw(String msg) {
        String label = THREAD_ACCOUNT_LABEL.get();
        if (label == null) {
            label = accountLabel;
        }
        return label == null ? msg : "[" + label + "]" + msg;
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
        // 先记错误再 return：日志开关全关也不能让汇总假完成（代际作废走中断单列，不在此标）
        recordScopeError();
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
     * 模块日志条数记到分组作用域上：只用来分清「本轮无操作」和「打过日志却没报计数」，
     * 不再当计数用。计数与各日志开关无关，开关关闭时同样计数。
     */
    private static void countModuleLog() {
        Scope scope = CURRENT_SCOPE.get();
        if (scope != null) {
            Scope root = scope.root();
            synchronized (root.lock) { root.logLines++; }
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
            debugLogger.d(withUserRaw("\u0001" + category + "\u0001" + s));
            return;
        }
        String methodLine = captureField(s, "方法: ", "\n参数: ");
        String params = captureField(s, "参数: ", "\n数据: ");
        int dataStart = s.indexOf("\n数据: ");
        String data = dataStart < 0 ? "" : s.substring(dataStart + 5).trim();
        String key = normalizeMethodLine(methodLine);
        if (key.isEmpty()) {
            debugLogger.d(withUserRaw("\u0001" + category + "\u0001" + s));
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
            debugLogger.d(withUserRaw("\u0001" + category + "\u0001" + s));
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
                debugLogger.d(withUserRaw("\u0001" + category + "\u0001" + s));
            } catch (Throwable ignored) {
            }
        }, 1000, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    public static void error(String s) {
        writeError(s);
    }

    public static void error(String tag, String s) {
        writeError(tag + ": " + s);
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


    // ===== 作用域计数与失败诊断框架（2026-12-15 定稿，2026-12-18 换作用域对象）=====
    // 旧法是 ThreadLocal int[4] 加拍快照求差：子线程计数器为 null 静默丢数、同任务调几次
    // 加几次、关着的入口/入口兜底跳过1/内部任务挤一个计数器、配置项结果词只看抛没抛异常。
    // 12-17 日志复审的「全零还报部分完成、体育跑 116 秒跳过1」就这么来的。
    // 新法照验证原型 verify-2026-12-18/scope_counter.py（13/13 过）：显式作用域对象树
    // 分组›入口›配置项，内部任务按键状态转移，错误只降级结果词不进任务计数，关着不登记，
    // 空壳明说未上报，同父同 code 多段累计，子线程靠 wrap 显式捕获（禁 InheritableThreadLocal，
    // 池复用会把上报记回上一轮），作用域封口后的迟到上报转轮外汇总，不丢也不污染已出汇总的轮。
    private static final java.util.concurrent.atomic.AtomicLong DIAGNOSIS_SEQ = new java.util.concurrent.atomic.AtomicLong();

    public static String nextDiagnosisId() {
        return Long.toHexString(DIAGNOSIS_SEQ.incrementAndGet() & 0xFFFFF).toUpperCase(Locale.ROOT);
    }

    /** 内部任务的四个桶；结果词（完成/部分完成/失败/跳过/待处理/中断/未上报）由作用域推导，模块不自己拼。 */
    public enum Bucket { SUCCESS, FAILED, SKIPPED, PENDING, PARTIAL }

    private enum ScopeKind { GROUP, ENTRY, CONFIG, ORPHAN }

    /**
     * 一层作用域：分组、魔盒入口、配置启用项，或轮外汇总。
     * <p>键是（父作用域, 层级, code）——农场和新村都有 assistFriend，只用 code 会串；
     * 同一父下同 code 跑多段拿到同一个对象，计数累计。整棵树共用一把锁，
     * 保护分组两个模型并发往同一分组里报也不会丢数。
     */
    public static final class Scope {
        final ScopeKind kind;
        final String name;
        final String code;
        final Scope parent;
        final Object lock;
        final Map<String, Scope> children = new java.util.LinkedHashMap<>();
        final Map<String, Bucket> tasks = new java.util.LinkedHashMap<>();
        final Map<String, Long> rewards = new java.util.LinkedHashMap<>();
        /** 花费单列：会员兑换花的积分不是收益，混进去轮末「收益积分500」就是假的。 */
        final Map<String, Long> spending = new java.util.LinkedHashMap<>();
        int errors;
        int segments;
        // 分段配置项（configItemFirstPart/LastPart）：开始行记过了、完成行还没出；
        // 耗时只累各段自身的运行时间，段与段之间插进来的别项不算这项的耗时
        boolean stagedOpen;
        long stagedCostMs;
        int anonSeq;
        int logLines;
        String skipReason;
        boolean exception;
        boolean interrupted;
        boolean unresolved;
        volatile boolean sealed;
        // 分组登记簿用：派发时引用计数、首个模型起跑时快照的账号/触发/起始时刻
        long roundId;
        int refs;
        boolean started;
        long startAt;
        String accountLabel;
        String moduleTag;

        Scope(ScopeKind kind, String name, String code, Scope parent) {
            this.kind = kind;
            this.name = name == null ? "" : name;
            this.code = code == null ? "" : code;
            this.parent = parent;
            this.lock = parent != null ? parent.lock : new Object();
        }

        /** 面包屑：分组只带名，入口/配置项带「名 › code」（2026-12-15 定稿的形状不变）。 */
        public String path() {
            String self = (kind == ScopeKind.GROUP || kind == ScopeKind.ORPHAN || code.isEmpty())
                    ? name : name + " › " + code;
            return parent == null ? self : parent.path() + " › " + self;
        }

        Scope child(ScopeKind childKind, String childName, String childCode) {
            synchronized (lock) {
                String key = childKind + "|" + childCode;
                Scope c = children.get(key);
                if (c == null) {
                    c = new Scope(childKind, childName, childCode, this);
                    children.put(key, c);
                }
                return c;
            }
        }

        Scope root() {
            Scope s = this;
            while (s.parent != null) s = s.parent;
            return s;
        }

        boolean sealedChain() {
            for (Scope s = this; s != null; s = s.parent) {
                if (s.sealed) return true;
            }
            return false;
        }

        /** 内部任务层计数 {成功,失败,跳过,待处理}，含全部下层。 */
        public int[] counts() {
            synchronized (lock) {
                int[] c = new int[5];
                collectCounts(c);
                return c;
            }
        }

        private void collectCounts(int[] c) {
            for (Bucket b : tasks.values()) c[b.ordinal()]++;
            for (Scope s : children.values()) s.collectCounts(c);
        }

        private Map<String, Long> collectAmounts(boolean spend) {
            Map<String, Long> out = new java.util.LinkedHashMap<>();
            collectAmounts(out, spend);
            return out;
        }

        private void collectAmounts(Map<String, Long> out, boolean spend) {
            for (Map.Entry<String, Long> e : (spend ? spending : rewards).entrySet()) {
                out.merge(e.getKey(), e.getValue(), Long::sum);
            }
            for (Scope s : children.values()) s.collectAmounts(out, spend);
        }

        int allErrors() {
            int n = errors;
            for (Scope s : children.values()) n += s.allErrors();
            return n;
        }

        private boolean anyUnresolved() {
            if (unresolved) return true;
            for (Scope s : children.values()) if (s.anyUnresolved()) return true;
            return false;
        }

        private boolean anyException() {
            if (exception) return true;
            for (Scope s : children.values()) if (s.anyException()) return true;
            return false;
        }

        private boolean anyInterrupted() {
            if (interrupted) return true;
            for (Scope s : children.values()) if (s.anyInterrupted()) return true;
            return false;
        }

        /**
         * 结果词只从作用域推导（原型 result_word）：有错误/异常最多部分完成、绝不假完成；
         * 中断保留已成计数但结果词不报完成；什么都没报就是未上报，不兜底算跳过或成功。
         */
        public String resultWord() {
            synchronized (lock) {
                if (skipReason != null) return "跳过";
                int[] c = new int[5];
                collectCounts(c);
                boolean pending = c[3] > 0 || anyUnresolved();
                if (anyInterrupted()) return "中断";
                if (anyException() || allErrors() > 0) return c[0] > 0 ? "部分完成" : "失败";
                if (c[4] > 0) return "部分完成";
                if (c[1] > 0) return c[0] > 0 ? "部分完成" : "失败";
                if (pending) return c[0] > 0 ? "部分完成" : "待处理";
                if (c[0] > 0 || !collectAmounts(false).isEmpty()) return "完成";
                if (c[2] > 0) return "跳过";
                return "未上报";
            }
        }

        /**
         * 配置项层计数（与内部任务层分开，规范第 2 条）：配置项各算一项；
         * 没包配置项的入口（体育这类内部开关一堆、整段跑的）按入口算一项，
         * 不然它跑了却在配置项层查无此人。跳过的配置项不污染内部任务数。
         */
        Map<String, Integer> itemCounts() {
            Map<String, Integer> out = new java.util.LinkedHashMap<>();
            synchronized (lock) {
                collectItems(out);
            }
            return out;
        }

        private void collectItems(Map<String, Integer> out) {
            for (Scope s : children.values()) {
                if (s.kind == ScopeKind.CONFIG) {
                    out.merge(s.resultWord(), 1, Integer::sum);
                } else if (s.kind == ScopeKind.ENTRY && !s.hasConfig()) {
                    out.merge(s.resultWord(), 1, Integer::sum);
                } else {
                    s.collectItems(out);
                }
            }
        }

        private boolean hasConfig() {
            for (Scope s : children.values()) {
                if (s.kind == ScopeKind.CONFIG || s.hasConfig()) return true;
            }
            return false;
        }

        boolean isEmpty() {
            synchronized (lock) {
                return children.isEmpty() && tasks.isEmpty() && rewards.isEmpty()
                        && spending.isEmpty() && errors == 0 && !exception && !unresolved;
            }
        }

        /** 「成功2、失败0、跳过1、待处理0[；错误1][；收益 体力6000][；花费 积分500]」；收益为零也打印（规范第 2 条）。 */
        String summaryText() {
            synchronized (lock) {
                int[] c = new int[5];
                collectCounts(c);
                StringBuilder sb = new StringBuilder("成功").append(c[0])
                        .append("、失败").append(c[1])
                        .append("、跳过").append(c[2])
                        .append("、待处理").append(c[3])
                        .append("、部分完成").append(c[4]);
                int err = allErrors();
                if (err > 0) sb.append("；错误").append(err);
                sb.append("；收益 ").append(amountText(collectAmounts(false)));
                Map<String, Long> spend = collectAmounts(true);
                if (!spend.isEmpty()) sb.append("；花费 ").append(amountText(spend));
                return sb.toString();
            }
        }

        private static String amountText(Map<String, Long> m) {
            if (m.isEmpty()) return "0";
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Long> e : m.entrySet()) {
                if (sb.length() > 0) sb.append("、");
                sb.append(e.getKey()).append(e.getValue());
            }
            return sb.toString();
        }

        String itemCountsText() {
            Map<String, Integer> m = itemCounts();
            if (m.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (String word : new String[]{"完成", "部分完成", "失败", "跳过", "待处理", "中断", "未上报"}) {
                Integer n = m.get(word);
                if (n == null || n == 0) continue;
                if (sb.length() > 0) sb.append("、");
                sb.append(word).append(n);
            }
            return sb.toString();
        }
    }

    private static final ThreadLocal<Scope> CURRENT_SCOPE = new ThreadLocal<>();
    /** 本线程的轮外汇总：轮外线程或封口后的迟到上报先攒这里，wrap 收尾时出汇总行。 */
    private static final ThreadLocal<Scope> ORPHAN_SCOPE = new ThreadLocal<>();

    public static String breadcrumb() {
        Scope s = CURRENT_SCOPE.get();
        return s == null ? "" : s.path();
    }

    /** 装上作用域，返回上一个（收尾原样传回 {@link #restoreScope}，嵌套不串）。 */
    public static Scope installScope(Scope scope) {
        Scope prev = CURRENT_SCOPE.get();
        if (scope == null) CURRENT_SCOPE.remove();
        else CURRENT_SCOPE.set(scope);
        return prev;
    }

    public static void restoreScope(Scope prev) {
        installScope(prev);
    }

    /**
     * 上报落点：当前作用域没封口就落它；封口了（打地鼠异步不 join、3 小时定时提交、
     * 许愿池到点线程）转轮外汇总并标明迟到来源，没有作用域（轮外线程）也落轮外。
     * 已出汇总的轮不被污染，上报也不像旧法那样静默丢。
     */
    private static Scope targetScope() {
        Scope cur = CURRENT_SCOPE.get();
        if (cur != null && !cur.sealedChain()) return cur;
        Scope orphan = ORPHAN_SCOPE.get();
        if (orphan == null) {
            orphan = new Scope(ScopeKind.ORPHAN, "轮外", Thread.currentThread().getName(), null);
            ORPHAN_SCOPE.set(orphan);
        }
        return cur == null ? orphan
                : orphan.child(ScopeKind.CONFIG, "迟到：" + cur.path(), "late:" + cur.path());
    }

    /** 轮外汇总出账：wrap 收尾调。没攒下东西就不记行，正常轮次零噪声。 */
    private static void flushOrphanScope() {
        Scope orphan = ORPHAN_SCOPE.get();
        ORPHAN_SCOPE.remove();
        if (orphan == null || orphan.isEmpty()) return;
        String items = orphan.itemCountsText();
        moduleSummary("轮外汇总（" + Thread.currentThread().getName() + "）：" + orphan.resultWord()
                + (items.isEmpty() ? "" : "；" + items)
                + "；" + orphan.summaryText());
    }

    // ===== 分组登记簿：同分组多模型（保护=古树+生态，用户 2026-12-18 定汇总成一组）=====
    // 引用计数在派发抢槽成功时加（不是线程起来时），派发完且引用归零才关组出汇总；
    // 裸引用计数会让先跑完的古树提前关组、生态还没派发就出第一次分组行（原型用例 11）。
    private static final Object GROUP_LOCK = new Object();
    private static final Map<String, Scope> GROUP_SCOPES = new java.util.LinkedHashMap<>();
    private static final java.util.Set<Long> DISPATCHING_ROUNDS = new java.util.HashSet<>();

    public static void beginGroupDispatch(long roundId) {
        synchronized (GROUP_LOCK) {
            DISPATCHING_ROUNDS.add(roundId);
        }
    }

    /** 派发抢槽成功时登记：同轮同分组拿到同一个作用域，引用 +1。 */
    public static Scope registerGroupScope(long roundId, String code, String name, String moduleTag) {
        synchronized (GROUP_LOCK) {
            String key = roundId + "|" + code;
            Scope s = GROUP_SCOPES.get(key);
            if (s == null) {
                s = new Scope(ScopeKind.GROUP, name, code, null);
                s.roundId = roundId;
                s.moduleTag = moduleTag;
                s.startAt = System.currentTimeMillis();
                GROUP_SCOPES.put(key, s);
            }
            s.refs++;
            return s;
        }
    }

    /** 首个模型起跑才返回 true（分组开始行只记一次），顺手快照账号与起始时刻。 */
    public static boolean markGroupStarted(Scope scope, String account) {
        synchronized (GROUP_LOCK) {
            if (scope.started) return false;
            scope.started = true;
            scope.startAt = System.currentTimeMillis();
            scope.accountLabel = account;
            return true;
        }
    }

    /** 一个模型跑完：引用 -1，派发已结束且归零就关组出汇总。 */
    public static void finishGroupScope(Scope scope) {
        if (scope == null) return;
        Scope closed = null;
        synchronized (GROUP_LOCK) {
            scope.refs--;
            if (scope.refs <= 0 && !DISPATCHING_ROUNDS.contains(scope.roundId)
                    && GROUP_SCOPES.remove(scope.roundId + "|" + scope.code) == scope) {
                scope.sealed = true;
                closed = scope;
            }
        }
        if (closed != null) printGroupSummary(closed);
    }

    /** 派发结束：这一轮引用已归零的分组（同步模型、跑得比派发快的）现在才关组。 */
    public static void groupDispatchDone(long roundId) {
        java.util.List<Scope> closed = new java.util.ArrayList<>();
        synchronized (GROUP_LOCK) {
            DISPATCHING_ROUNDS.remove(roundId);
            java.util.Iterator<Map.Entry<String, Scope>> it = GROUP_SCOPES.entrySet().iterator();
            while (it.hasNext()) {
                Scope s = it.next().getValue();
                if (s.roundId == roundId && s.refs <= 0) {
                    it.remove();
                    s.sealed = true;
                    closed.add(s);
                }
            }
        }
        for (Scope s : closed) printGroupSummary(s);
    }

    /**
     * 分组完成行（规范第 2、5 条）：配置项层与内部任务层分开报，收益分币种不混加，
     * 收益为零也打印。有配置项抛异常/有错误最多部分完成；整组什么都没登记也没打日志
     * 才算本轮无操作，打过日志却没上报的明说未上报。
     */
    private static void printGroupSummary(Scope scope) {
        String prevModule = beginModule(scope.moduleTag);
        String prevAccount = THREAD_ACCOUNT_LABEL.get();
        if (scope.accountLabel != null) bindThreadAccountLabel(scope.accountLabel);
        try {
            long costSec = Math.max(0, (System.currentTimeMillis() - scope.startAt) / 1000);
            if (scope.isEmpty() && scope.logLines == 0) {
                moduleSummary(scope.name + " ✅本轮无操作；耗时" + costSec + "秒");
                return;
            }
            String word = scope.resultWord();
            String head;
            switch (word) {
                case "完成": head = " ✅本轮完成"; break;
                case "待处理": head = " ⏳仍有待完成或待领取任务"; break;
                case "中断": head = " ⏹本轮中断"; break;
                case "跳过": head = " ⏭️本轮跳过"; break; // 跳过不是成功，不挂对勾
                case "失败": head = " ⚠️本轮失败"; break;
                case "未上报": head = " ⚠️本轮未上报（跑了但没报计数）"; break;
                default: head = " ⚠️本轮部分完成"; break;
            }
            String items = scope.itemCountsText();
            moduleSummary(scope.name + head
                    + (items.isEmpty() ? "" : "：配置项 " + items)
                    + (items.isEmpty() ? "：" : "；内部 ") + scope.summaryText()
                    + "；耗时" + costSec + "秒");
        } finally {
            bindThreadAccountLabel(prevAccount);
            endModule(prevModule);
        }
    }

    /**
     * 配置启用项开始/完成配对：面包屑带开关字段名，完成行汇总本项累计计数、收益与耗时，
     * 结果词从作用域推导（空壳明说未上报，不再「没抛异常就算完成」）。
     * 异常记在本层后原样抛出，模块顶层 catch 全部也瞒不住这一项失败。
     * 关着的配置项根本不调这里（关着不记）。
     */
    public static void configItem(String name, String code, Runnable body) {
        runScope(ScopeKind.CONFIG, name, code, body, false);
    }

    /**
     * 分段配置项的第一段：只记开始行、不记完成行。给体育日常这种一项被别项
     * （自动开城）从中间劈开、实际跑两段的配置项用——旧法调两次 {@link #configItem}，
     * 出两对开始/完成，第二对还写「第2段/累计」，读日志的人得自己把两对拼回去，
     * 中间开城的耗时也说不清算谁的。分段口子下两段共用同一个作用域（计数本来
     * 就累计），开始行在第一段出，完成行等 {@link #configItemLastPart} 或
     * {@link #closeConfigItem} 才出，耗时只加各段自身的运行时间。
     * <p>一轮里一项只用一对首末段；关着的配置项照旧根本不调这里。
     */
    public static void configItemFirstPart(String name, String code, Runnable body) {
        runConfigPart(name, code, body, false);
    }

    /** 分段配置项的最后一段：跑完就出整项的完成行（累计计数、收益、两段耗时之和）。 */
    public static void configItemLastPart(String name, String code, Runnable body) {
        runConfigPart(name, code, body, true);
    }

    /**
     * 分段配置项提前收口：第一段就判定本轮跑不下去（体育探测 fatal）、或段间
     * 插进来的别项抛了异常、最后一段不会再跑时，调用方拿它把开始行配上完成行，
     * 不留一个只有开始没有完成的悬空项。没开过分段、或已经收过口的，什么都不做，
     * 也不凭空登记一个空配置项。
     */
    public static void closeConfigItem(String name, String code) {
        Scope parent = targetScope();
        Scope scope;
        synchronized (parent.lock) {
            scope = parent.children.get(ScopeKind.CONFIG + "|" + code);
        }
        if (scope != null) closeStaged(scope);
    }

    private static void runConfigPart(String name, String code, Runnable body, boolean last) {
        Scope parent = targetScope();
        Scope scope = parent.child(ScopeKind.CONFIG, name, code);
        boolean printStart;
        synchronized (scope.lock) {
            scope.segments++;
            scope.skipReason = null; // 之前跳过、这段真跑了：以真跑为准（同 runScope）
            printStart = !scope.stagedOpen;
            if (printStart) {
                scope.stagedOpen = true;
                scope.stagedCostMs = 0;
            }
        }
        Scope prev = installScope(scope);
        long startAt = System.currentTimeMillis();
        // 最后一段没等到第一段（调用方漏了首段）也先补开始行，不出没头没尾的完成行
        if (printStart) moduleSummary(scope.path() + " 开始");
        boolean cancelled = false;
        try {
            body.run();
        } catch (TaskCancelledException e) {
            synchronized (scope.lock) { scope.interrupted = true; }
            cancelled = true;
            throw e;
        } catch (RuntimeException | Error e) {
            // 普通异常不收口：调用方可能还要跑最后一段，或判定 fatal 后自己 close；
            // 这里抢先出完成行，后面那段的计数就没地方交代了
            synchronized (scope.lock) { scope.exception = true; }
            throw e;
        } finally {
            synchronized (scope.lock) {
                scope.stagedCostMs += Math.max(0, System.currentTimeMillis() - startAt);
            }
            // 代际作废是整轮收尾，最后一段不会再跑了，当场配上完成行（结果词中断）
            if (last || cancelled) closeStaged(scope);
            restoreScope(prev);
        }
    }

    private static void closeStaged(Scope scope) {
        long costMs;
        synchronized (scope.lock) {
            if (!scope.stagedOpen) return;
            scope.stagedOpen = false;
            costMs = scope.stagedCostMs;
        }
        moduleSummary(scope.path() + " 完成：" + scope.resultWord()
                + "；" + scope.summaryText() + "；耗时" + Math.max(0, costMs / 1000) + "秒");
    }

    /**
     * 魔盒入口一层：入口内抛异常记本层、不拖垮后续入口（旧 entry 的行为保留）；
     * 没有「四计数没动就跳过1」的兜底了，跑了没报就明说未上报，有收益没任务算完成。
     */
    public static void entry(String name, String code, Runnable body) {
        runScope(ScopeKind.ENTRY, name, code, body, true);
    }

    private static void runScope(ScopeKind kind, String name, String code, Runnable body,
                                 boolean swallow) {
        Scope parent = targetScope();
        Scope scope = parent.child(kind, name, code);
        int segment;
        synchronized (scope.lock) {
            segment = ++scope.segments;
            scope.skipReason = null; // 之前跳过、这段真跑了：以真跑为准
        }
        Scope prev = installScope(scope);
        long startAt = System.currentTimeMillis();
        moduleSummary(scope.path() + " 开始" + (segment > 1 ? "（第" + segment + "段）" : ""));
        try {
            body.run();
        } catch (TaskCancelledException e) {
            synchronized (scope.lock) { scope.interrupted = true; }
            if (!swallow) throw e;
        } catch (RuntimeException | Error e) {
            synchronized (scope.lock) { scope.exception = true; }
            if (!swallow) throw e;
            err("Log", name + "入口 err:", e);
        } finally {
            long costSec = Math.max(0, (System.currentTimeMillis() - startAt) / 1000);
            moduleSummary(scope.path() + " 完成：" + scope.resultWord()
                    + (segment > 1 ? "（累计）" : "")
                    + "；" + scope.summaryText() + "；耗时" + costSec + "秒");
            restoreScope(prev);
        }
    }

    /** 开着但时间未到/今日已完成/条件不满足：记跳过加人话原因（关着的不调，关着不记）。 */
    public static void configItemSkipped(String name, String code, String reason) {
        Scope scope = targetScope().child(ScopeKind.CONFIG, name, code);
        synchronized (scope.lock) {
            scope.segments++;
            if (scope.tasks.isEmpty() && scope.children.isEmpty()) scope.skipReason = reason;
        }
        moduleSummary(scope.path() + " 跳过：" + reason);
    }

    /**
     * 当前作用域是否还没有任何上报（任务、收益、错误、子作用域都没有）。
     * 给「跑完了但可能一条都没报」的模块收尾兜底用：空着才补一条带原因的跳过，
     * 已经报过东西的不许再塞一条假跳过把计数弄脏。
     */
    public static boolean currentScopeEmpty() {
        Scope scope = targetScope();
        synchronized (scope.lock) {
            return scope.isEmpty() && scope.skipReason == null && !scope.interrupted;
        }
    }

    /**
     * 多段配置项的收尾兜底：几段都跑完之后作用域还空着，才把整项记成跳过并写明原因；
     * 任一段报过东西（哪怕只是一个待处理）就什么都不做。跟 {@link #configItemSkipped}
     * 的区别是它不假定这一项没跑过——跑过、但服务端没下发任何可做的东西，也得有个说法，
     * 不能留「未上报」让人猜是代码没接计数还是真没活。
     */
    public static void configItemSkippedIfEmpty(String name, String code, String reason) {
        Scope scope = targetScope().child(ScopeKind.CONFIG, name, code);
        synchronized (scope.lock) {
            if (!scope.isEmpty() || scope.skipReason != null || scope.interrupted) return;
            if (scope.segments == 0) scope.segments = 1;
            scope.skipReason = reason;
        }
        moduleSummary(scope.path() + " 跳过：" + reason);
    }

    /**
     * 内部任务上报（只计数不记行，模块自己的结果行照旧打）：按键状态转移，
     * 同键覆盖——DONE 后补领奖 AWARDED 不双计，DONE 后领奖失败搬到失败桶。
     * 键要在本配置项内稳定唯一（taskType、好友 id、商品 id 这类）；传 null 算匿名一次，
     * 只适合确实分不出个体的场合。
     */
    public static void reportTask(String key, Bucket bucket) {
        Scope scope = targetScope();
        synchronized (scope.lock) {
            scope.tasks.put(key == null || key.isEmpty() ? "#anon" + (++scope.anonSeq) : key, bucket);
        }
    }

    public static void reportTask(String key, boolean success) {
        reportTask(key, success ? Bucket.SUCCESS : Bucket.FAILED);
    }

    /** 内部任务一行最终结果：成功带服务端确认奖励，失败带人话原因；任务名就是去重键。 */
    public static void taskResult(String task, boolean success, String detail) {
        reportTask(task, success ? Bucket.SUCCESS : Bucket.FAILED);
        String crumb = breadcrumb();
        moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + task + (success ? " 成功" : " 失败")
                + (StringUtil.isEmpty(detail) ? "" : "：" + detail));
    }

    public static void taskSkipped(String task, String reason) {
        reportTask(task, Bucket.SKIPPED);
        String crumb = breadcrumb();
        moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + task + " 跳过：" + reason);
    }

    /** 待处理：内部任务未完成/待领取时调用，汇总真实反映。 */
    public static void taskPending(String task, String reason) {
        reportTask(task, Bucket.PENDING);
        String crumb = breadcrumb();
        moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + task + " 待处理"
                + (StringUtil.isEmpty(reason) ? "" : "：" + reason));
    }

    /** 服务端确认过的收益才进这里（未确认不计，规范第 4 条），币种带单位如「饲料g」「体力」。 */
    public static void addReward(String currency, long amount) {
        if (StringUtil.isEmpty(currency) || amount == 0) return;
        Scope scope = targetScope();
        synchronized (scope.lock) {
            scope.rewards.merge(currency, amount, Long::sum);
        }
    }

    /** 花费（会员兑换积分这类）单列，不冒充收益。 */
    public static void addSpending(String currency, long amount) {
        if (StringUtil.isEmpty(currency) || amount == 0) return;
        Scope scope = targetScope();
        synchronized (scope.lock) {
            scope.spending.merge(currency, amount, Long::sum);
        }
    }

    /**
     * 错误只降级结果词、不进任务计数（附二）：writeError 和非预期 diagnosis 都走这里。
     * 任务本身成败由调用方 reportTask 定论，厂商失败 diagnosis 已标错误，
     * 调用方再报失败任务也不会把一个任务数成两个。
     */
    static void recordScopeError() {
        Scope cur = CURRENT_SCOPE.get();
        if (cur == null) return; // 任务外线程的错误不硬造轮外汇总
        Scope scope = targetScope();
        synchronized (scope.lock) { scope.errors++; }
    }

    public static void markScopeException() {
        Scope scope = targetScope();
        synchronized (scope.lock) { scope.exception = true; }
    }

    public static void markScopeInterrupted() {
        Scope scope = targetScope();
        synchronized (scope.lock) { scope.interrupted = true; }
    }

    /** 模块声明本轮仍有待完成/待领取的任务（数不出个体时的兜底；能数就用 PENDING）。 */
    public static void markUnresolved() {
        Scope scope = targetScope();
        synchronized (scope.lock) { scope.unresolved = true; }
    }

    private static final ThreadLocal<String> TRIGGER = new ThreadLocal<>();
    public static void setTrigger(String trigger) { TRIGGER.set(trigger); }
    public static String getTrigger() { String t = TRIGGER.get(); return t == null ? "" : t; }

    /**
     * 子线程/线程池/定时器的显式捕获：作用域（面包屑随它走）、模块标签、触发方式、
     * 账号简称、风控归属一起带过去，用完在 finally 还原——池线程下一轮复用不串轮，
     * 这正是不能用 InheritableThreadLocal 的原因（原型用例 2）。
     * 捕获的作用域到执行时已封口的，上报自动转轮外汇总，收尾出汇总行。
     */
    private static final class CapturedContext {
        final Scope scope = CURRENT_SCOPE.get();
        final String moduleTag = MODULE_TAG.get();
        final String trigger = TRIGGER.get();
        final String account = THREAD_ACCOUNT_LABEL.get();
        final RiskControlLogger.Context risk = RiskControlLogger.currentLocal();

        CapturedContext install() {
            CapturedContext prev = new CapturedContext();
            installScope(scope);
            beginModule(moduleTag);
            if (trigger == null) TRIGGER.remove(); else TRIGGER.set(trigger);
            bindThreadAccountLabel(account);
            RiskControlLogger.installLocal(risk);
            return prev;
        }

        void restore() {
            installScope(scope);
            beginModule(moduleTag);
            if (trigger == null) TRIGGER.remove(); else TRIGGER.set(trigger);
            bindThreadAccountLabel(account);
            RiskControlLogger.installLocal(risk);
        }
    }

    public static Runnable wrap(Runnable body) {
        CapturedContext captured = new CapturedContext();
        return () -> {
            CapturedContext prev = captured.install();
            try {
                body.run();
            } finally {
                flushOrphanScope();
                prev.restore();
            }
        };
    }

    public static <T> java.util.concurrent.Callable<T> wrapCallable(
            java.util.concurrent.Callable<T> body) {
        CapturedContext captured = new CapturedContext();
        return () -> {
            CapturedContext prev = captured.install();
            try {
                return body.call();
            } finally {
                flushOrphanScope();
                prev.restore();
            }
        };
    }

    /**
     * 脱敏唯一规则（2026-12-18 定死，验证脚本 verify-2026-12-18/verify_desensitize.py
     * 在 12-11 真实运行日志上跑过：2677 条明文清零，诊断字段基本全留；本方法照脚本原样搬，
     * 改规则先改脚本重跑）。只管运行/异常日志这条路（含专项、风控、上传打包），
     * 抓包走 {@link #withUserRaw} 原样留。全仓不许再写第二份名单。
     * <p>三层：①字段名判定（JSON 字符串/数字、转义嵌套 JSON、key=value、URL 查询串都认），
     * 豁免字段先护住再放回，免得 appId/taskType 这类排查必需品被形态兜底洗掉
     * （旧规则就毁过 appid）；②code/key 看长度（授权码 32 位、业务码不超过 9 位），
     * ip 看原始大小写（yxtIp 中，errorTip/tips 不中），sign 只认本名或长值后缀；
     * ③值形态兜底，不管键名：JWT、IPv4、手机号、24 位以上 hex（指纹掩码，
     * 同一值同一个指纹，请求响应还能对上）、40 位以上且数字大小写齐全的 base64 载荷、
     * 16 位以上长数字。
     */
    private static final java.util.Set<String> DESENSITIZE_EXEMPT = new java.util.HashSet<>();
    static {
        for (String k : ("taskType spaceCode sceneCode action_code sub_code retCode errorCode"
                + " resultCode errCode sspErrorCode loginErrCode submitErrCode appId appid"
                + " unionAppId gameid gameId gameCode chInfo sign_type signStatus signFlag"
                + " signActivityId signResult creativeSignId creativeSignIdForDeduplicate"
                + " hasToken hasUid hasCode changePwdCount phone_model lbsAuthStatus trackerKey"
                + " rewardNumber rewardDisplayAmount rewardType playingType taskId pitId playingId"
                + " awardId siteId currentSiteId cityId moduleId tabId taskActivityId browseTime"
                + " goalFinishCount finishCount api apiName apiVersion bizCode shareBizCode chn"
                + " scope mode").split(" ")) {
            DESENSITIZE_EXEMPT.add(desensitizeNorm(k));
        }
    }

    // 字符串值用展开写法 [^"\\]*(?:\\.[^"\\]*)*，跟脚本的 (?:\\.|[^"\\])* 认的一样；
    // Java 正则对后者在长字符串上会爆栈（真日志实测 StackOverflow），不能照抄
    private static final java.util.regex.Pattern DESENSITIZE_JSON = java.util.regex.Pattern.compile(
            "(\\\\?\")([A-Za-z_][A-Za-z0-9_\\-\\.]{0,60})(\\\\?\"\\s*:\\s*)"
                    + "(?:(\\\\?\")([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)(\\\\?\")|(-?\\d+(?:\\.\\d+)?))");
    private static final java.util.regex.Pattern DESENSITIZE_KV = java.util.regex.Pattern.compile(
            "(^|[&?\\s;,\\{\\(])([A-Za-z_][A-Za-z0-9_\\-]{1,40})=([^&\\s,\\]}\"]*)",
            java.util.regex.Pattern.MULTILINE);
    private static final java.util.regex.Pattern DESENSITIZE_JWT = java.util.regex.Pattern.compile(
            "eyJ[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{5,}");
    private static final java.util.regex.Pattern DESENSITIZE_IPV4 = java.util.regex.Pattern.compile(
            "(?<!\\d)(?:\\d{1,3}\\.){3}\\d{1,3}(?!\\d)");
    private static final java.util.regex.Pattern DESENSITIZE_PHONE = java.util.regex.Pattern.compile(
            "(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final java.util.regex.Pattern DESENSITIZE_HEX = java.util.regex.Pattern.compile(
            "\\b[0-9a-fA-F]{24,}\\b");
    private static final java.util.regex.Pattern DESENSITIZE_B64 = java.util.regex.Pattern.compile(
            "[A-Za-z0-9+/_-]{40,}={0,2}");
    private static final java.util.regex.Pattern DESENSITIZE_LONG_DIGITS = java.util.regex.Pattern.compile(
            "(?<!\\d)\\d{16,}(?!\\d)");
    private static final java.util.regex.Pattern DESENSITIZE_PLACEHOLDER = java.util.regex.Pattern.compile(
            "\u0000(\\d+)\u0000");

    /** 字段名归一：小写并去掉下划线横线等分隔符，open_id/openId 归到同一个 */
    private static String desensitizeNorm(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** 字段敏感判定：豁免表优先；词根定死（朴素包含 sign/ip/code 会误伤一堆排查字段，脚本验过） */
    private static boolean desensitizeSensitive(String key, String val) {
        String k = desensitizeNorm(key);
        if (DESENSITIZE_EXEMPT.contains(k)) return false;
        if (k.equals("code") || k.equals("key")) return val.length() >= 16;
        switch (k) {
            case "ip": case "account": case "nick": case "uname": case "bgid": case "sig":
            case "alipayminimark": case "track": case "session": case "uid": case "mobile":
            case "avatar": case "address": case "cert": case "nonce": case "salt":
                return true;
            default:
                break;
        }
        if (k.equals("sign") || (k.endsWith("sign") && val.length() >= 16)) return true;
        for (String root : new String[]{"token", "cookie", "secret", "password", "openid",
                "unionid", "authcode", "authorcode", "authinfo", "authorization",
                "authentication", "authtoken", "minimark", "apikey", "privatekey", "sessionid",
                "deviceid", "androidid", "idfa", "udid", "uuid", "usercode", "username",
                "useremail", "nickname", "credential", "snsid", "trackid", "refreshtoken"}) {
            if (k.contains(root)) return true;
        }
        if (k.contains("pwd") || k.contains("sso")) return true;
        if (k.endsWith("uid") || k.endsWith("userid") || k.endsWith("avatar")
                || k.endsWith("avatarurl") || k.endsWith("mobile") || k.endsWith("email")) {
            return true;
        }
        // ip 看原始大小写：yxtIp/clientIP/user_ip 中，errorTip/tips 不中
        if (key.equals("ip") || key.endsWith("Ip") || key.endsWith("IP") || key.endsWith("_ip")) {
            return true;
        }
        return k.startsWith("device") && !k.equals("deviceos");
    }

    public static String desensitize(String s) {
        if (s == null) return "";
        if (s.isEmpty()) return s;
        java.util.List<String> protectedValues = new java.util.ArrayList<>();
        String out = desensitizeFields(s, protectedValues);
        out = DESENSITIZE_JWT.matcher(out).replaceAll("***JWT***");
        out = desensitizeReplace(out, DESENSITIZE_IPV4, m -> {
            for (String part : m.group().split("\\.")) {
                if (Integer.parseInt(part) > 255) return m.group(); // 版本号之类不是 IP
            }
            return "***IP***";
        });
        out = DESENSITIZE_PHONE.matcher(out).replaceAll("***手机号***");
        out = desensitizeReplace(out, DESENSITIZE_HEX, m -> "***hex:"
                + shortHash(m.group().toLowerCase(Locale.ROOT)).substring(0, 8)
                + ":" + m.group().length() + "***");
        out = desensitizeReplace(out, DESENSITIZE_B64, m -> {
            String v = m.group();
            boolean digit = false, lower = false, upper = false;
            for (int i = 0; i < v.length(); i++) {
                char c = v.charAt(i);
                digit |= c >= '0' && c <= '9';
                lower |= c >= 'a' && c <= 'z';
                upper |= c >= 'A' && c <= 'Z';
            }
            // 防误伤：数字+大小写齐全才当载荷（taskType 等已在字段层护住）
            return digit && lower && upper ? "***b64:" + v.length() + "***" : v;
        });
        out = DESENSITIZE_LONG_DIGITS.matcher(out).replaceAll("***长账号***");
        // 占位符可能被外层再护一层（嵌套里的豁免值回外层又被 key=value 认走），
        // 循环放到没有为止；下标越界的（原文自带控制符）原样留着
        for (int i = 0; i < 16 && out.indexOf('\u0000') >= 0; i++) {
            String before = out;
            out = desensitizeReplace(out, DESENSITIZE_PLACEHOLDER, m -> {
                int index = Integer.parseInt(m.group(1));
                return index < protectedValues.size() ? protectedValues.get(index) : m.group();
            });
            if (out.equals(before)) break;
        }
        return out;
    }

    /** 字段层：敏感值换 ***，豁免值先换成占位符护住，形态兜底跑完再放回 */
    private static String desensitizeFields(String s, java.util.List<String> protectedValues) {
        String out = desensitizeReplace(s, DESENSITIZE_JSON, m -> {
            String key = m.group(2);
            if (m.group(5) != null) {
                String v = m.group(5);
                if (!v.isEmpty() && desensitizeSensitive(key, v)) {
                    return m.group(1) + key + m.group(3) + m.group(4) + "***" + m.group(6);
                }
                if (v.contains("\\\"")) {
                    // 转义嵌套 JSON：外层匹配会一口吞掉整串，不递归的话内层 token 短一点
                    // 就漏（脚本在真日志上没撞到短凭据，合成用例撞到了）。豁免也不整串护，
                    // 内层该护的豁免字段递归里照样护。
                    return m.group(1) + key + m.group(3) + m.group(4)
                            + desensitizeNested(v, protectedValues) + m.group(6);
                }
                String k = desensitizeNorm(key);
                if (DESENSITIZE_EXEMPT.contains(k)
                        || ((k.equals("code") || k.equals("key")) && !desensitizeSensitive(key, v))) {
                    return m.group(1) + key + m.group(3) + m.group(4)
                            + desensitizeProtect(v, protectedValues) + m.group(6);
                }
                return m.group();
            }
            String v = m.group(7);
            if (desensitizeSensitive(key, v)) return m.group(1) + key + m.group(3) + "***";
            String k = desensitizeNorm(key);
            if (DESENSITIZE_EXEMPT.contains(k) || k.equals("code")) {
                return m.group(1) + key + m.group(3) + desensitizeProtect(v, protectedValues);
            }
            return m.group();
        });
        return desensitizeReplace(out, DESENSITIZE_KV, m -> {
            String key = m.group(2);
            String v = m.group(3);
            if (!v.isEmpty() && desensitizeSensitive(key, v)) return m.group(1) + key + "=***";
            if (DESENSITIZE_EXEMPT.contains(desensitizeNorm(key))) {
                return m.group(1) + key + "=" + desensitizeProtect(v, protectedValues);
            }
            return m.group();
        });
    }


    /**
     * 转义嵌套 JSON 递归一层：先把 \" 还原成裸引号（\\\" 变回 \"，层数减一），
     * 跑同一套字段规则，再把引号转义回去。直接拿原串递归不行——分隔符本身是 \"，
     * 字符串值会贪心吃过后面的字段。外层值里不可能有裸引号（有就提前结束了），
     * 所以还原是无损的。
     */
    private static String desensitizeNested(String v, java.util.List<String> protectedValues) {
        StringBuilder unescaped = new StringBuilder(v.length());
        for (int i = 0; i < v.length();) {
            int slashes = 0;
            while (i + slashes < v.length() && v.charAt(i + slashes) == '\\') slashes++;
            if (slashes > 0 && i + slashes < v.length() && v.charAt(i + slashes) == '"'
                    && slashes % 2 == 1) {
                for (int n = (slashes - 1) / 2; n > 0; n--) unescaped.append('\\');
                unescaped.append('"');
                i += slashes + 1;
            } else if (slashes > 0) {
                unescaped.append(v, i, i + slashes);
                i += slashes;
            } else {
                unescaped.append(v.charAt(i++));
            }
        }
        String done = desensitizeFields(unescaped.toString(), protectedValues);
        StringBuilder reescaped = new StringBuilder(done.length());
        for (int i = 0; i < done.length();) {
            int slashes = 0;
            while (i + slashes < done.length() && done.charAt(i + slashes) == '\\') slashes++;
            if (i + slashes < done.length() && done.charAt(i + slashes) == '"') {
                for (int n = slashes * 2 + 1; n > 0; n--) reescaped.append('\\');
                reescaped.append('"');
                i += slashes + 1;
            } else if (slashes > 0) {
                reescaped.append(done, i, i + slashes);
                i += slashes;
            } else {
                reescaped.append(done.charAt(i++));
            }
        }
        return reescaped.toString();
    }

    private static String desensitizeProtect(String v, java.util.List<String> protectedValues) {
        protectedValues.add(v);
        return "\u0000" + (protectedValues.size() - 1) + "\u0000";
    }

    private interface DesensitizeReplacement {
        String apply(java.util.regex.Matcher m);
    }

    private static String desensitizeReplace(String s, java.util.regex.Pattern pattern,
                                             DesensitizeReplacement replacement) {
        java.util.regex.Matcher m = pattern.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement.apply(m)));
        }
        m.appendTail(sb);
        return sb.toString();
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

    /** 同类诊断去重：面包屑/阶段/接口/错误码/文案相同，10 分钟内后续只计数合并，不重复刷异常日志 */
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
        diagnosisInternal(stage, api, errorCode, message, rawResponse, decision, expected,
                attempt, elapsedMs, params, expectedText, actualText, true);
    }

    /**
     * 中间腿长诊断（2026-12-22 共享层残留）：失败原始返回照样经长诊断进异常
     * （脱敏截断、诊断编号、去重与 {@link #diagnosis} 同一套），运行留一行人话
     * 摘要，但**不记 scope error、不计数**——这一腿失败后调用方还有回落腿/
     * 列表核对定论，回落成功时结果词与计数不许被中间腿降级；回落也失败时
     * 由调用方定论处 reportTask 失败，结果词照样如实降级。预期业务失败不走
     * 这里（调用方先分流，只进运行/专项摘要，不进异常）。
     */
    public static void diagnosisDeferred(String stage, String api, String errorCode, String message,
                                         String rawResponse, String decision,
                                         int attempt, long elapsedMs, String params,
                                         String expectedText, String actualText) {
        diagnosisInternal(stage, api, errorCode, message, rawResponse, decision, false,
                attempt, elapsedMs, params, expectedText, actualText, false);
    }

    private static void diagnosisInternal(String stage, String api, String errorCode, String message,
                                          String rawResponse, String decision, boolean expected,
                                          int attempt, long elapsedMs, String params,
                                          String expectedText, String actualText,
                                          boolean downgrade) {
        String crumb = breadcrumb();
        // 阶段拼进运行摘要和去重键（2026-12-20 体育审计）：面包屑只到配置项为止，
        // 同一配置项里几个任务在同一个接口上以同一种文案失败时，旧法去重键分不出
        // 任务、第二条起全被合并掉，运行摘要也不说是哪个任务哪一步。调用方把
        // 「任务标签 · 步骤」放进 stage，这里负责让三条线（预期失败、去重、摘要）
        // 都带上；stage 空着就不拼，旧调用方的行样不变。
        stage = stage == null ? "" : stage.trim();
        String where = crumb.isEmpty() ? stage
                : stage.isEmpty() ? crumb : crumb + " › " + stage;
        if (expected) {
            // 预期业务失败不进异常，也不在这里计数：任务落哪个桶由调用方定论处上报
            // （400000040 当日关腿是跳过、达上限是跳过），这里硬记一个失败会跟定论双计、
            // 还把跳过说成失败。调用方没上报的，配置项会明说未上报，不会假完成。
            moduleSummary((where.isEmpty() ? "" : where + " ") + "跳过：" + message);
            return;
        }
        // 非预期：只记错误降级结果词，不进任务计数。厂商失败走这里已经标了错误，
        // 调用方再把任务报失败是一个任务一个数，不双计。中间腿（downgrade=false）
        // 不记：定论未出，回落成功不许被这一腿降级（见 diagnosisDeferred）。
        if (downgrade) {
            recordScopeError();
        }
        String verdict = downgrade ? "失败：" : "未确认成功：";
        long now = System.currentTimeMillis();
        String dedupeKey = crumb + "|" + stage + "|" + api + "|" + errorCode + "|"
                + (message == null ? "" : message.substring(0, Math.min(80, message.length())));
        long[] seen = DIAGNOSIS_DEDUPE.get(dedupeKey);
        if (seen != null && now - seen[1] < 10 * 60 * 1000L) {
            seen[0]++;
            seen[1] = now;
            runtimeWrite((where.isEmpty() ? "" : where + " ") + verdict + message
                    + "（同类第" + seen[0] + "次，已合并去重；接口=" + api + "；错误码=" + errorCode + "）");
            return;
        }
        DIAGNOSIS_DEDUPE.put(dedupeKey, new long[]{1, now, now});
        if (DIAGNOSIS_DEDUPE.size() > 512) {
            DIAGNOSIS_DEDUPE.entrySet().removeIf(e -> now - e.getValue()[1] > 10 * 60 * 1000L);
        }
        String id = nextDiagnosisId();
        String head = "[诊断 " + id + "]" + (where.isEmpty() ? "" : " " + where);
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
        runtimeWrite(head + " " + verdict + message + "；接口=" + api + "；错误码=" + errorCode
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
