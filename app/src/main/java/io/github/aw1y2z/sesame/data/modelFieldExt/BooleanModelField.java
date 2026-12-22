package io.github.aw1y2z.sesame.data.modelFieldExt;


import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.aw1y2z.sesame.data.ModelField;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;

public class BooleanModelField extends ModelField<Boolean> {

    public BooleanModelField(String code, String name, Boolean value) {
        super(code, name, value);
    }

    /**
     * 强制执行忽略开关（宿主进程内）：模块开关（enable，含总开关「启用模块」）
     * 与被选中的功能单元开关关着也按开处理。界面进程 ExecContext 未设置，不受影响；
     * 定时轮次 force=false，行为不变。非开关语义的布尔项（仅/只收等）不在此列，
     * 因为只有 code 与选中单元相同才强制。
     * <p>△（{@link ExecUnitType#REQUIRE_SWITCH}）与 ✗（{@link ExecUnitType#NOT_LISTED}）
     * 字段永不被强制绕：开关即长期授权+参数，选中+强制也必须读原始值。
     * ✓ 与未标注字段（魔盒/芝麻信用现有手工 unit、enable）保持原绕过行为。
     * 父开关（code 与选中单元不同）的绕过走 {@code ModelTask.switchOn(field, unitKey)}。
     */
    @Override
    public Boolean getValue() {
        ExecUnitType type = getExecUnitType();
        if (type == ExecUnitType.REQUIRE_SWITCH || type == ExecUnitType.NOT_LISTED) {
            return super.getValue();
        }
        io.github.aw1y2z.sesame.data.task.ExecContext ctx =
                io.github.aw1y2z.sesame.data.task.ExecContext.get();
        if (ctx != null && io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                && (io.github.aw1y2z.sesame.data.task.ExecContext.isExplicitlySelected(getCode())
                || ("enable".equals(getCode()) && !"启用模块".equals(getName())))) {
            return Boolean.TRUE;
        }
        return super.getValue();
    }

    /**
     * 开关原始值是否为开：强制执行不绕，△/✗ 项与「开关即授权」位置用这个，
     * 不要用 {@link #getValue()}（✓/未标注字段强制选中时会自动返回 true）。
     */
    @JsonIgnore
    public boolean isRawOn() {
        return Boolean.TRUE.equals(getRawValue());
    }

    @Override
    public String getType() {
        return "BOOLEAN";
    }

    @Override
    public View getView(Context context) {
        Switch sw = new Switch(context);
        sw.setText(getName());
        sw.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sw.setMinHeight(150);
        sw.setMaxHeight(180);
        sw.setPaddingRelative(40, 0, 40, 0);
        sw.setChecked(getValue());
        sw.setOnClickListener(v -> setObjectValue(((Switch) v).isChecked()));
        return sw;
    }

}
