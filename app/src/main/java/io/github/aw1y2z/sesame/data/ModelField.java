package io.github.aw1y2z.sesame.data;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.io.Serializable;
import java.lang.reflect.Type;
import java.util.Objects;

import io.github.aw1y2z.sesame.R;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.ToastUtil;
import io.github.aw1y2z.sesame.util.TypeUtil;
import lombok.Data;

@Data
public class ModelField<T> implements Serializable {

    @JsonIgnore
    private final Type valueType;

    @JsonIgnore
    private String code;

    @JsonIgnore
    private String name;

    @JsonIgnore
    private String description;

    @JsonIgnore
    protected T defaultValue;

    protected volatile T value;

    public ModelField() {
        valueType = TypeUtil.getTypeArgument(this.getClass().getGenericSuperclass(), 0);
    }

    public ModelField(T value) {
        this(null, null, value);
    }

    public ModelField(String code, String name, T value) {
        this();
        this.code = code;
        this.name = name;
        this.defaultValue = value;
        this.description = null;
        setObjectValue(value);
    }

    public ModelField(String code, String name, T value, String description) {
        this();
        this.code = code;
        this.name = name;
        this.defaultValue = value;
        this.description = description;
        setObjectValue(value);
    }

    public void setObjectValue(Object objectValue) {
        if (objectValue == null) {
            reset();
            return;
        }
        value = JsonUtil.parseObject(objectValue, valueType);
    }

    @JsonIgnore
    public String getType() {
        return "DEFAULT";
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    /**
     * 配置页在标题下渲染的补充说明（为空则不渲染）。
     * 用泛型自返回以支持链式调用（如 {@code new XxxField(...).setDescription("...")}）。
     */
    public <F extends ModelField<T>> F setDescription(String description) {
        this.description = description;
        @SuppressWarnings("unchecked")
        F f = (F) this;
        return f;
    }

    /** 依赖链最大层数，仅用于防御配置成环 */
    private static final int MAX_DEPENDS_ON_DEPTH = 16;

    @JsonIgnore
    private String dependsOn;

    /**
     * 声明依赖的父字段 code：本字段仅在父字段“激活”时才在配置界面显示。
     * 用泛型自返回以支持链式调用（如 {@code new XxxField(...).setDependsOn("parent")}）。
     */
    public <F extends ModelField<T>> F setDependsOn(String parentCode) {
        this.dependsOn = parentCode;
        @SuppressWarnings("unchecked")
        F f = (F) this;
        return f;
    }

    public String getDependsOn() {
        return dependsOn;
    }

    /**
     * 互斥依赖最大层数，仅用于防御配置成环（与 dependsOn 共用上限）。
     * 注意 disabledWhen 只查直接父字段，不沿链上溯：互斥是“父开则子禁”的一对关系，
     * 链式上溯会让禁用原因难以追溯，排障时说不清是谁禁了谁。
     */
    @JsonIgnore
    private String disabledWhen;

    @JsonIgnore
    private String disabledReason;

    /**
     * 声明互斥的父字段 code：父字段“激活”时本字段在配置界面置灰禁用（值保留，不重置；
     * 父字段关掉后自动恢复原来的值继续生效）。
     * 与 {@link #setDependsOn} 极性相反：dependsOn 是“父关则隐藏”，disabledWhen 是“父开则禁用”。
     * 用泛型自返回以支持链式调用（如 {@code new XxxField(...).setDisabledWhen("parent")}）。
     */
    public <F extends ModelField<T>> F setDisabledWhen(String parentCode) {
        this.disabledWhen = parentCode;
        @SuppressWarnings("unchecked")
        F f = (F) this;
        return f;
    }

    public String getDisabledWhen() {
        return disabledWhen;
    }

    /**
     * 置灰时显示的原因文案（为空则按父字段名自动拼一句）。
     * 用泛型自返回以支持链式调用。
     */
    public <F extends ModelField<T>> F setDisabledReason(String reason) {
        this.disabledReason = reason;
        @SuppressWarnings("unchecked")
        F f = (F) this;
        return f;
    }

    public String getDisabledReason() {
        return disabledReason;
    }

    /**
     * 是否应在配置界面置灰禁用。无互斥声明时恒为 false；有声明时取决于父字段是否激活
     * （激活判据与 {@link #isVisible} 共用 {@link #isParentActive}：BOOLEAN 父看值是否为 true，
     * CHOICE 父看值是否不等于默认值，SELECT 类父看值是否非空）。
     * 父字段不存在时一律不禁用，避免配置项被误锁。
     */
    @JsonIgnore
    public boolean isDisabled(ModelConfig config) {
        if (disabledWhen == null || disabledWhen.isEmpty()) return false;
        ModelField<?> parent = config != null ? config.getModelField(disabledWhen) : null;
        if (parent == null) return false;
        return isParentActive(parent);
    }

    /**
     * 置灰时显示的原因：优先用 {@link #setDisabledReason} 指定的文案，否则按父字段名拼一句。
     */
    @JsonIgnore
    public String getDisabledReasonText(ModelConfig config) {
        if (disabledReason != null && !disabledReason.isEmpty()) return disabledReason;
        ModelField<?> parent = (config != null && disabledWhen != null && !disabledWhen.isEmpty())
                ? config.getModelField(disabledWhen) : null;
        String parentName = parent != null && parent.getName() != null ? parent.getName() : disabledWhen;
        return "「" + parentName + "」开启时不可用";
    }

    /**
     * 是否应在配置界面显示。无依赖时恒为 true；有依赖时取决于父字段是否激活：
     * - BOOLEAN 父：值为 true
     * - CHOICE 父：值不等于默认值（如 NONE / CLOSE）
     * - SELECT/SELECT_AND_COUNT 父：值非空（含至少一项）
     * 父字段不存在时一律显示，避免配置项丢失。
     */
    @JsonIgnore
    public boolean isVisible(ModelConfig config) {
        if (dependsOn == null || dependsOn.isEmpty()) return true;
        ModelField<?> parent = config != null ? config.getModelField(dependsOn) : null;
        // 沿依赖链逐级向上判断：链条上任一环未激活，本字段就不显示。
        // 只查直接父字段不够——A→B→C 时 B 自身可能已被隐藏，C 却仍会显示
        // （例如"自动黑名单"默认开启，功能开关一关就会出现"自动黑名单行消失、黑名单列表行还在"）。
        // 深度上限仅用于防御配置里的环。
        for (int depth = 0; parent != null && depth < MAX_DEPENDS_ON_DEPTH; depth++) {
            if (!isParentActive(parent)) {
                return false;
            }
            String parentCode = parent.getDependsOn();
            parent = (config == null || parentCode == null || parentCode.isEmpty())
                    ? null : config.getModelField(parentCode);
        }
        return true;
    }

    private static boolean isParentActive(ModelField<?> parent) {
        switch (parent.getType()) {
            case "BOOLEAN":
                return Boolean.TRUE.equals(parent.getValue());
            case "CHOICE": {
                Object def = parent.getDefaultValue();
                Object val = parent.getValue();
                return val != null && !val.equals(def);
            }
            case "SELECT":
            case "SELECT_ONE":
            case "SELECT_AND_COUNT":
            case "SELECT_AND_COUNT_ONE": {
                Object v = parent.getValue();
                if (v == null) return false;
                if (v instanceof java.util.Set) return !((java.util.Set<?>) v).isEmpty();
                if (v instanceof java.util.Map) return !((java.util.Map<?, ?>) v).isEmpty();
                if (v instanceof String) return !((String) v).isEmpty();
                return false;
            }
            default:
                return true;
        }
    }

    public T getValue() {
        return value;
    }

    /**
     * 原始值：不带任何强制执行绕过，配置里存的是什么就返回什么。
     * <p>与 {@link #getValue()} 的区别只在布尔开关上：{@code BooleanModelField.getValue()}
     * 在强制执行+本字段被选中时可能自动返回 true（✓/未标注的旧单元），
     * △/✗ 字段的开关判断、以及任何「开关即授权」的位置必须读原始值，
     * 不能只靠不写 {@code switchOn}。见 {@link ExecUnitType#REQUIRE_SWITCH}。
     */
    @JsonIgnore
    public T getRawValue() {
        return value;
    }

    @JsonIgnore
    private ExecUnitType execUnitType;

    /**
     * 本字段在「执行任务」弹窗里的列法；未标注（null）默认不进弹窗列表。
     * 模块一个字段都没标注时弹窗仍是整模块一行；一旦标注了任意字段，
     * 弹窗只列标注为 ✓/△ 的字段（及 {@code extraExecUnits()}），
     * 所以逐模块补全必须在同一提交里把分发门控一并接上，
     * 否则选一项仍跑全模块已启用项（含 ✗ 项）。
     */
    @JsonIgnore
    public ExecUnitType getExecUnitType() {
        return execUnitType;
    }

    /**
     * 标注本字段的执行列法。用泛型自返回以支持链式调用，
     * 如 {@code new BooleanModelField(...).execBypass().setDescription("...")}。
     * 三个快捷标注与本方法等价，字段声明处优先用快捷标注，免 import 枚举。
     */
    public <F extends ModelField<T>> F setExecUnitType(ExecUnitType execUnitType) {
        this.execUnitType = execUnitType;
        @SuppressWarnings("unchecked")
        F f = (F) this;
        return f;
    }

    /** ✓ 可列，强制绕开关与当日已完成标记。见 {@link ExecUnitType#FORCE_BYPASS}。 */
    public <F extends ModelField<T>> F execBypass() {
        return setExecUnitType(ExecUnitType.FORCE_BYPASS);
    }

    /** △ 可列，强制不绕开关（弹窗标注「需先开开关」）。见 {@link ExecUnitType#REQUIRE_SWITCH}。 */
    public <F extends ModelField<T>> F execRequireSwitch() {
        return setExecUnitType(ExecUnitType.REQUIRE_SWITCH);
    }

    /**
     * ✗ 整项不列：弹窗不出现、任何选择不触发，仅非弹窗轮按原开关跑。
     * 标注本身只管列表与强制不绕；分发处还须用 {@code unlistedAllowed()} 守卫，
     * 否则选同模块其他 unit 时本动作仍会顺带跑。见 {@link ExecUnitType#NOT_LISTED}。
     */
    public <F extends ModelField<T>> F execNotListed() {
        return setExecUnitType(ExecUnitType.NOT_LISTED);
    }

    @JsonIgnore
    public Object getExpandKey() {
        return null;
    }

    @JsonIgnore
    public Object getExpandValue() {
        return null;
    }

    public Object toConfigValue(T value) {
        return value;
    }

    public Object fromConfigValue(String value) {
        return value;
    }

    @JsonIgnore
    public String getConfigValue() {
        return JsonUtil.toJsonString(toConfigValue(value));
    }

    @JsonIgnore
    public void setConfigValue(String configValue) {
        if (configValue == null || configValue.isEmpty()) {
            reset();
            return;
        }
        try {
            Object objectValue = fromConfigValue(configValue);
            if (Objects.equals(objectValue, configValue)) {
                value = JsonUtil.parseObject(configValue, valueType);
            } else {
                value = JsonUtil.parseObject(objectValue, valueType);
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
            reset();
        }
    }

    public void reset() {
        value = defaultValue;
    }

    /**
     * 加载后按本字段自身的刻度语义夹一遍越界值，默认不处理。
     * <p>不能放进 {@link #setValue}：那是 Jackson 的入口，带单位换算的子类会被按错误刻度截断。
     */
    public void clampValue() {
    }

    @JsonIgnore
    public View getView(Context context) {
        TextView btn = new TextView(context);
        btn.setText(getName());
        btn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btn.setTextColor(ContextCompat.getColor(context, R.color.button));
        btn.setBackground(ContextCompat.getDrawable(context, R.drawable.button));
        btn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        btn.setMinHeight(150);
        btn.setMaxHeight(180);
        btn.setPaddingRelative(40, 0, 40, 0);
        btn.setAllCaps(false);
        btn.setOnClickListener(v -> ToastUtil.show(context, "无配置项"));
        return btn;
    }

}
