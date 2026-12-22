package io.github.aw1y2z.sesame.data.task;

/**
 * 可执行功能单元：执行弹窗里的一行。
 * <p>key 用于执行广播的选中回传；模块未标注任何字段、也未覆盖
 * {@code getExecUnits()} 时，默认单元的 key 为模块类名（表示整个模块）。
 * <p>type 决定强制执行绕不绕开关/当日已完成标记，见 {@link ExecUnitType}。
 * 旧三参构造（魔盒、芝麻信用现有手工列表）默认 {@link ExecUnitType#FORCE_BYPASS}，
 * 与改造前的强制语义一致；逐模块补全时 △ 项改用四参构造或改走字段标注自动生成。
 */
public final class ExecUnit {

    private final String key;
    private final String title;
    private final String desc;
    private final ExecUnitType type;

    public ExecUnit(String key, String title, String desc) {
        this(key, title, desc, ExecUnitType.FORCE_BYPASS);
    }

    public ExecUnit(String key, String title, String desc, ExecUnitType type) {
        this.key = key;
        this.title = title;
        this.desc = desc == null ? "" : desc;
        this.type = type == null ? ExecUnitType.FORCE_BYPASS : type;
    }

    public String getKey() {
        return key;
    }

    public String getTitle() {
        return title;
    }

    public String getDesc() {
        return desc;
    }

    public ExecUnitType getType() {
        return type;
    }

    /** △ 项：弹窗标注「需先开开关」，强制执行也不绕开关。 */
    public boolean isRequireSwitch() {
        return type == ExecUnitType.REQUIRE_SWITCH;
    }
}
