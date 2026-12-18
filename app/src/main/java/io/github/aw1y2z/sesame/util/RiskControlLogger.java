package io.github.aw1y2z.sesame.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 风控任务日志：把分散在各处的风控信号集中记到固定名 riskcontrol.log（容量轮转），
 * 并归属到当前正在跑的任务（分组 / 模块 / 子任务 / 步骤）。
 *
 * <p>识别点都在原有代码里（1009 检查、CAPTCHA_BLOCK、CaptchaHook 弹窗文本、
 * 提示条文案），这里只做集中记录 + 归属，不改任何任务逻辑、不触发停试：
 * 疑似风控只记录，绝不因此停掉任务。
 *
 * <p>归属机制：任务线程起跑时（ModelTask.mainRunnable）登记分组与模块；
 * TaskAttemptPolicy.handle() 登记子任务（任务标题）；子任务内部登记步骤
 * （如冲鸭的「报名 / 查询状态 / 查余额」）。弹窗是异步的（UI 线程），
 * 归属取「弹窗出现时正在跑的任务」，绝大多数时候就是触发者，偶有错位。
 *
 * <p>归属按线程隔离：各模块在线程池里是并发跑的（池核心数 = 模型数），
 * 归属如果只用一个全局静态变量，一个任务收尾时的 clear() 会把正在跑的
 * 别的任务的归属一起抹掉，日志行就全空了（2026-12-02 的两条 1009 就是
 * 这样丢的）。所以 setTask/setSubTask/setStep 同时写两份：本线程的
 * ThreadLocal（任务线程上的事件优先用它）+ 全局静态快照（UI 线程上的
 * 异步弹窗事件兜底用，取「弹窗出现时正在跑的任务」）。
 *
 * <p>日志行格式（XLog 会在行首补「HH:mm:ss.SSS RISKCONTROL: 」）：
 * {@code 账号 | 分组 | 模块 | 子任务 | 步骤 | 事件类型 | 原文案/错误码 | 处理结果}
 * 各段里的竖线与换行会被替换掉，保证按「 | 」切分稳定。
 */
public final class RiskControlLogger {

    private RiskControlLogger() {
    }

    /** 事件类型：与查看页的类型筛选 chips 一一对应。 */
    public enum Type {
        /** 验证码弹窗（拼图/滑动验证出现并由自动验证处理：解掉或需手动） */
        CAPTCHA_DIALOG("验证码弹窗"),
        /** 服务端明确返回 CAPTCHA_BLOCK */
        CAPTCHA_BLOCK("CAPTCHA_BLOCK"),
        /** 服务端 1009 限流（人气太旺） */
        RATE_LIMIT_1009("1009"),
        /** 异常提示条（访问被拒绝 / 人气太旺 / 设置功能存在风险） */
        TIP_BAR("提示条"),
        /** 被自动关闭的弹窗（VPN / 代理 / 人气太旺） */
        BLOCKED("拦截"),
        /** 未分类异常码（如 1006：代码里没有，含义未证实，先记下来再分类） */
        UNKNOWN_CODE("未分类"),
        /** 疑似风控：连续失败、无明确错误码的启发式记录，只记录不停试 */
        SUSPECTED("疑似风控");

        public final String label;

        Type(String label) {
            this.label = label;
        }
    }

    /** 当前任务归属：分组 / 模块 / 子任务 / 步骤 + 归属时的账号简称。 */
    public static final class Context {
        public final String account;
        public final String group;
        public final String module;
        public final String subTask;
        public final String step;

        Context(String account, String group, String module, String subTask, String step) {
            this.account = account;
            this.group = group;
            this.module = module;
            this.subTask = subTask;
            this.step = step;
        }
    }

    /** 正在跑的任务登记表：线程 id -> 归属+最近更新时间。clear 只清自己的，
     * 不再用全局单槽（任一模块收尾会抹掉其他并发模块的兜底归属）。 */
    private static final Map<Long, Entry> RUNNING = new ConcurrentHashMap<>();

    private static final class Entry {
        final Context context;
        final long updatedAt;
        Entry(Context context) { this.context = context; this.updatedAt = System.currentTimeMillis(); }
    }

    private static void register(Context c) {
        LOCAL.set(c);
        RUNNING.put(Thread.currentThread().getId(), new Entry(c));
    }

    /**
     * 本线程的归属（主用）：任务线程起跑时登记，收尾时清空。
     * 各模块并发跑在不同池线程上，归属必须按线程隔离，否则一个任务的
     * clear() 会抹掉别的正在跑的任务的归属（2026-12-02 两条 1009 全空
     * 就是这个原因）。登记表只留作兜底，给没有本线程
     * 归属的调用方（如 UI 线程上的异步弹窗事件）用。
     */
    private static final ThreadLocal<Context> LOCAL = new ThreadLocal<>();

    /** 本线程在当前这次任务尝试里是否已记过一条明确的风控事件（供疑似启发式用）。 */
    private static final ThreadLocal<Boolean> RISK_EVENT_LOGGED = new ThreadLocal<>();

    /** 任务线程起跑时登记：分组 + 模块（子任务与步骤清空），并快照当时账号。 */
    public static void setTask(String group, String module) {
        Context c = new Context(
                Log.getThreadAccountLabel(),
                group == null ? "" : group,
                module == null ? "" : module,
                "", "");
        register(c);
    }

    /** 子业务入口登记：模块名改成子业务（如魔盒里的「冲鸭 / 玩赚 / 游戏中心」）。 */
    public static void setModule(String module) {
        Context c = resolve();
        Context next = new Context(c.account, c.group, module == null ? "" : module, c.subTask, c.step);
        register(next);
    }

    /** 一次任务尝试开始时登记子任务（任务标题），步骤清空。 */
    public static void setSubTask(String subTask) {
        Context c = resolve();
        Context next = new Context(c.account, c.group, c.module, subTask == null ? "" : subTask, "");
        register(next);
    }

    /** 子任务内部登记当前步骤（如「报名 / 查询状态 / 查余额」）。 */
    public static void setStep(String step) {
        Context c = resolve();
        Context next = new Context(c.account, c.group, c.module, c.subTask, step == null ? "" : step);
        register(next);
    }

    /** 任务线程收尾时清空归属，避免空闲期的弹窗错归到上一轮。 */
    public static void clear() {
        LOCAL.remove();
        RUNNING.remove(Thread.currentThread().getId());
    }

    /** 当前归属：本线程的优先，没有本线程归属时回落到全局快照。 */
    public static Context snapshot() {
        return resolve();
    }

    /**
     * 只取本线程归属（{@code Log.wrap} 捕获用）：不能用 {@link #snapshot}，
     * 它会回落到「最近在跑的任务」，非任务线程 wrap 时会把别人的归属偷过来。
     */
    public static Context currentLocal() {
        return LOCAL.get();
    }

    /** 装上/还原本线程归属（wrap 进出子线程用）；null 表示本线程没有归属，登记表一并清。 */
    public static void installLocal(Context context) {
        if (context == null) {
            clear();
        } else {
            register(context);
        }
    }

    /** 取本线程归属，没有时回落到全局快照（UI 线程异步事件用）。 */
    private static Context resolve() {
        Context c = LOCAL.get();
        if (c != null) {
            return c;
        }
        // UI 线程异步弹窗/子线程：取最近更新的正在跑的任务归属
        Entry latest = null;
        for (Entry e : RUNNING.values()) {
            if (latest == null || e.updatedAt > latest.updatedAt) {
                latest = e;
            }
        }
        return latest != null ? latest.context : new Context("", "", "", "", "");
    }

    /**
     * 记一条风控事件。绝不抛异常（日志不能把任务拖垮），也不改任务流程。
     *
     * @param type   事件类型
     * @param detail 原文案 / 错误码（会被截断并去掉竖线与换行）
     * @param result 处理结果（已自动解掉 / 已关闭 / 当日跳过 / 需手动 / 仅记录）
     */
    public static void log(Type type, String detail, String result) {
        try {
            // 归属取本线程的（任务线程上的事件）；没有本线程归属时（如 UI 线程的
            // 异步弹窗）回落到全局快照。绝不能只读全局静态：并发跑的任务收尾时会
            // 把它清掉，别的正在跑的任务的事件就全空了。
            Context c = resolve();
            String account = c.account;
            if (account == null || account.isEmpty()) {
                account = Log.getThreadAccountLabel();
            }
            if (account == null) {
                account = "";
            }
            // 无任何任务在跑（切号已单独登记、手动操作、其他模块触发等）：
            // 明确记非任务触发，不再留空让人分不清是丢归属还是非任务
            String group = c.group;
            String module = c.module;
            if ((group == null || group.isEmpty()) && (module == null || module.isEmpty())) {
                group = "非任务触发";
                module = "来源未记录";
            }
            String line = sanitize(account) + " | "
                    + sanitize(group) + " | "
                    + sanitize(module) + " | "
                    + sanitize(c.subTask) + " | "
                    + sanitize(c.step) + " | "
                    + type.label + " | "
                    + sanitize(detail) + " [诊断 " + Log.nextDiagnosisId() + "] | "
                    + sanitize(result);
            Log.riskControl(line);
            RISK_EVENT_LOGGED.set(Boolean.TRUE);
        } catch (Throwable ignored) {
            // 日志写入失败也不影响任务
        }
    }

    /** 取出并清零「本次尝试已记过明确风控事件」标志（TaskAttemptPolicy 疑似启发式用）。 */
    public static boolean takeRiskEventLogged() {
        Boolean v = RISK_EVENT_LOGGED.get();
        RISK_EVENT_LOGGED.remove();
        return Boolean.TRUE.equals(v);
    }

    private static String sanitize(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replace('|', '/').replace('\n', ' ').replace('\r', ' ');
        if (t.length() > 160) {
            t = t.substring(0, 160) + "…";
        }
        return t.trim();
    }
}
