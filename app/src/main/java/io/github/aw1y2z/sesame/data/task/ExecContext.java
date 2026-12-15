package io.github.aw1y2z.sesame.data.task;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「执行任务」弹窗的选择结果传递。
 * <p>执行广播线程 {@code set}，模块线程读；每次执行覆盖前值。
 * selectedKeys 为 null 表示未经过弹窗（定时整轮/旧入口），此时视为全部执行。
 * <p>已知边界：分组执行进行中再触发一次整轮执行会覆盖前一次的选择，
 * 弹窗流程下属罕见操作，接受该限制。
 */
public final class ExecContext {

    private static final ExecContext INSTANCE = new ExecContext();

    private volatile Set<String> selectedKeys;
    private volatile boolean force;
    /** 每次 set 递增：结束清理只清自己那一代，不误清并发新触发的选择 */
    private final java.util.concurrent.atomic.AtomicLong generation =
            new java.util.concurrent.atomic.AtomicLong(0);

    private ExecContext() {
    }

    public static ExecContext get() {
        return INSTANCE;
    }

    public static long set(Set<String> selectedKeys, boolean force) {
        if (selectedKeys == null) {
            INSTANCE.selectedKeys = null;
        } else {
            Set<String> copy = Collections.newSetFromMap(new ConcurrentHashMap<>());
            copy.addAll(selectedKeys);
            INSTANCE.selectedKeys = copy;
        }
        INSTANCE.force = force;
        return INSTANCE.generation.incrementAndGet();
    }

    public static void clear() {
        INSTANCE.selectedKeys = null;
        INSTANCE.force = false;
        INSTANCE.generation.incrementAndGet();
    }

    public static long generation() {
        return INSTANCE.generation.get();
    }

    /** 是否经过弹窗选择（selectedKeys 非 null） */
    public static boolean hasSelection() {
        return INSTANCE.selectedKeys != null;
    }

    /**
     * 本轮结束清理：只清仍是同一代的选择（并发新触发已 set 时不动它）。
     * 不清理的后果：force/选择残留到后续定时轮次，开关被长期忽略。
     */
    public static void clearIfCurrent(long generation) {
        if (INSTANCE.generation.get() == generation && INSTANCE.selectedKeys != null) {
            INSTANCE.selectedKeys = null;
            INSTANCE.force = false;
            INSTANCE.generation.incrementAndGet();
        }
    }

    /**
     * 当前功能是否被选中执行。
     * <p>未经过弹窗（{@code selectedKeys == null}）时全部视为选中；
     * 经过弹窗时按 key 匹配（模块级默认单元的 key 为模块类名）。
     */
    public static boolean isSelected(String key) {
        Set<String> keys = INSTANCE.selectedKeys;
        return keys == null || keys.contains(key);
    }

    /**
     * 是否被弹窗明确选中（selectedKeys 非 null 且包含 key）。
     * <p>与 {@link #isSelected(String)} 不同：未经过弹窗（selectedKeys == null，
     * 定时整轮）时返回 false。供“只能手动触发、定时整轮绝不能跑”的一次性测试用。
     */
    public static boolean isExplicitlySelected(String key) {
        Set<String> keys = INSTANCE.selectedKeys;
        return keys != null && keys.contains(key);
    }

    /**
     * 是否定时整轮（未经过弹窗，selectedKeys == null）。
     * <p>供“只能定时触发、手动执行绝不能跑”的一次性测试用（与
     * {@link #isExplicitlySelected(String)} 互补）。
     */
    public static boolean isTimedRound() {
        return INSTANCE.selectedKeys == null;
    }

    /**
     * 强制执行忽略开关：选中的功能单元其入口/子开关关着也跑。
     * 总开关（启用模块）同样忽略，只插件未激活时界面提示不发请求。
     */
    public static boolean switchOn(boolean value, String unitKey) {
        return value || (isForce() && isExplicitlySelected(unitKey));
    }

    /** 弹窗的「强制执行」：忽略开关（含总开关）、跳过当日已完成标记与状态检查 */
    public static boolean isForce() {
        return INSTANCE.force;
    }

    /** 触发方式人话：强制执行/手动（经弹窗选择）/定时（整轮未选） */
    public static String triggerLabel() {
        if (INSTANCE.force) return "强制执行";
        return INSTANCE.selectedKeys != null ? "手动" : "定时";
    }
}
