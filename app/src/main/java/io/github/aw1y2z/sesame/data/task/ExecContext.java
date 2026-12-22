package io.github.aw1y2z.sesame.data.task;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;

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
     * 选择门控：某 unit 本轮是否该跑。弹窗轮只认勾选的 unit；
     * 非弹窗轮（定时整轮/首页整轮，未经过弹窗选择）全部算选中、全跑。
     * <p>模块每个分发点都要过这一道，否则选一项仍跑全模块已启用项（含 ✗ 项）。
     * 基础设施段（进主页、遍历好友）可照跑，其内子动作须各自门控。
     * 模块内优先用 {@code ModelTask.unitSelected(key)}（同义，少写类名）；
     * 非 ModelTask 的 helper 类用本方法。蹲点/定时子任务触发时本轮选择多半已清，
     * 须在创建子任务时 {@link #snapshot()} 捕获，不要在子任务里现读本类。
     */
    public static boolean isUnitSelected(String unitKey) {
        return isSelected(unitKey);
    }

    /** 是否弹窗轮（经过「执行任务」弹窗选择）。弹窗轮才做选择门控。 */
    public static boolean isPopupRound() {
        return hasSelection();
    }

    /**
     * ✗ 整项不列的动作本轮是否允许跑：仅非弹窗轮（定时整轮）按原开关跑，
     * 弹窗轮任何选择都不触发（含选同模块其他 unit 时顺带）。
     * 用法：{@code if (isUnlistedAllowed() && exchangeSwitch.isRawOn()) { ... }}
     */
    public static boolean isUnlistedAllowed() {
        return !hasSelection();
    }

    /**
     * 强制执行是否绕某 unit 的开关/当日已完成标记：强制+明确选中+类型允许才绕。
     * △/✗ 永不绕；type 传 null 按 ✓/旧单元处理（魔盒、芝麻信用现有手工 unit）。
     */
    public static boolean forceBypasses(String unitKey, ExecUnitType type) {
        return isForce() && isExplicitlySelected(unitKey)
                && type != ExecUnitType.REQUIRE_SWITCH
                && type != ExecUnitType.NOT_LISTED;
    }

    /**
     * 强制执行是否绕某 unit 的当日已完成标记（已签到/已领取/已处理类）。
     * <p>只许用于已完成标记：上限/熔断/封控/失败计数/尝试停试/黑名单/计数上限
     * 永不绕，那些直接读 {@code Status} 原值，不要过本方法。
     * 本重载不查 unit 类型，只许 ✓/旧单元用；△/✗ 或拿不准时用
     * {@code ModelTask.doneToday(tag, unitKey)}（按字段标注判定）或
     * {@link #forceBypasses(String, ExecUnitType)}。
     */
    public static boolean forceBypassesDone(String unitKey) {
        return forceBypasses(unitKey, null);
    }

    /**
     * 强制执行忽略开关：选中的功能单元其入口/子开关关着也跑。
     * 总开关（启用模块）同样忽略，只插件未激活时界面提示不发请求。
     * <p>注意：value 若来自 △/✗ 字段的 {@code getValue()}（原始值），
     * 本方法仍会把它绕开——△/✗ 开关必须用
     * {@link #switchOn(BooleanModelField, String)} 或直接读 {@code isRawOn()}，
     * 不要把原始值喂给本重载。本重载只留给现有调用（魔盒/芝麻信用）与
     * 无字段对应的布尔值。
     */
    public static boolean switchOn(boolean value, String unitKey) {
        return value || (isForce() && isExplicitlySelected(unitKey));
    }

    /**
     * 开关判断（字段版）：读原始值；✓/未标注字段在强制+选中 unitKey 时绕开
     * （父开关绕过也走这里，unitKey 传被选中的子 unit）；
     * △/✗ 字段永不绕，unitKey 传什么都不绕。
     * <p>本重载不查 unitKey 对应 unit 的类型：unit 本身是 △ 时，
     * 其未标注父开关仍会被绕——那种情况用 {@code ModelTask.switchOn(field, unitKey)}
     * （按本模块字段标注查 unit 类型）或三参重载显式传类型。
     */
    public static boolean switchOn(BooleanModelField field, String unitKey) {
        return switchOn(field, unitKey, null);
    }

    /** 开关判断（字段+unit 类型版）：unit 为 △/✗ 时任何开关都不绕。 */
    public static boolean switchOn(BooleanModelField field, String unitKey, ExecUnitType unitType) {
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
        return forceBypasses(unitKey, unitType);
    }

    /**
     * 弹窗的「强制执行」：忽略总开关/模块开关/check；
     * 内部开关与当日已完成标记只对 ✓（及旧手工 unit）绕，△/✗ 不绕，
     * 上限/熔断/黑名单/失败计数永不绕。见 {@link ExecUnitType}。
     */
    public static boolean isForce() {
        return INSTANCE.force;
    }

    /**
     * 捕获本轮选择/强制状态的快照，供蹲点/定时子任务迟到触发时判断：
     * 子任务触发时原轮的 ExecContext 多半已被清或被下一轮覆盖，
     * 现读会拿到错的选择。在创建子任务处捕获、子任务内查快照；
     * 明确不继承本轮选择的子任务用 {@link Snapshot#timedRound()}。
     */
    public static Snapshot snapshot() {
        Set<String> keys = INSTANCE.selectedKeys;
        Set<String> copy = null;
        if (keys != null) {
            copy = Collections.newSetFromMap(new ConcurrentHashMap<>());
            copy.addAll(keys);
        }
        return new Snapshot(copy, INSTANCE.force);
    }

    /** 一轮选择/强制状态的不可变快照，语义与 ExecContext 静态方法一致。 */
    public static final class Snapshot {

        private final Set<String> selectedKeys;
        private final boolean force;

        private Snapshot(Set<String> selectedKeys, boolean force) {
            this.selectedKeys = selectedKeys;
            this.force = force;
        }

        /** 非弹窗轮快照：全部 unit 算选中、不强制、✗ 动作按原开关跑。 */
        public static Snapshot timedRound() {
            return new Snapshot(null, false);
        }

        public boolean isPopupRound() {
            return selectedKeys != null;
        }

        public boolean isForce() {
            return force;
        }

        public boolean isExplicitlySelected(String unitKey) {
            return selectedKeys != null && selectedKeys.contains(unitKey);
        }

        /** 选择门控：弹窗轮只认勾选，非弹窗轮全跑。 */
        public boolean isUnitSelected(String unitKey) {
            return selectedKeys == null || selectedKeys.contains(unitKey);
        }

        /** ✗ 动作是否允许跑：仅非弹窗轮。 */
        public boolean isUnlistedAllowed() {
            return selectedKeys == null;
        }

        /** 强制是否绕该 unit 的开关/当日已完成标记（△/✗ 永不绕）。 */
        public boolean forceBypasses(String unitKey, ExecUnitType type) {
            return force && isExplicitlySelected(unitKey)
                    && type != ExecUnitType.REQUIRE_SWITCH
                    && type != ExecUnitType.NOT_LISTED;
        }

        /** 开关判断（字段版，原始值+类型规则同 {@link ExecContext#switchOn(BooleanModelField, String, ExecUnitType)}）。 */
        public boolean switchOn(BooleanModelField field, String unitKey, ExecUnitType unitType) {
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
            return forceBypasses(unitKey, unitType);
        }
    }

    /** 触发方式人话：强制执行/手动（经弹窗选择）/定时（整轮未选） */
    public static String triggerLabel() {
        if (INSTANCE.force) return "强制执行";
        return INSTANCE.selectedKeys != null ? "手动" : "定时";
    }
}
