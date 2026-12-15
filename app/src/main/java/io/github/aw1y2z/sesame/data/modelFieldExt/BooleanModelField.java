package io.github.aw1y2z.sesame.data.modelFieldExt;


import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import io.github.aw1y2z.sesame.data.ModelField;

public class BooleanModelField extends ModelField<Boolean> {

    public BooleanModelField(String code, String name, Boolean value) {
        super(code, name, value);
    }

    /**
     * 强制执行忽略开关（宿主进程内）：模块开关（enable，含总开关「启用模块」）
     * 与被选中的功能单元开关关着也按开处理。界面进程 ExecContext 未设置，不受影响；
     * 定时轮次 force=false，行为不变。非开关语义的布尔项（仅/只收等）不在此列，
     * 因为只有 code 与选中单元相同才强制。
     */
    @Override
    public Boolean getValue() {
        io.github.aw1y2z.sesame.data.task.ExecContext ctx =
                io.github.aw1y2z.sesame.data.task.ExecContext.get();
        if (ctx != null && io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                && (io.github.aw1y2z.sesame.data.task.ExecContext.isExplicitlySelected(getCode())
                || ("enable".equals(getCode()) && !"启用模块".equals(getName())))) {
            return Boolean.TRUE;
        }
        return super.getValue();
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
