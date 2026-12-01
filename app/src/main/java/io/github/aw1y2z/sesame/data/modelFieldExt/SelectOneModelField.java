package io.github.aw1y2z.sesame.data.modelFieldExt;

import android.content.Context;
import android.view.View;


import com.fasterxml.jackson.annotation.JsonSetter;
import io.github.aw1y2z.sesame.data.ModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.common.SelectModelFieldFunc;
import io.github.aw1y2z.sesame.entity.IdAndName;

import java.util.List;
import java.util.Objects;

public class SelectOneModelField extends ModelField<String> implements SelectModelFieldFunc {

    private SelectListFunc selectListFunc;

    private List<? extends IdAndName> expandValue;

    public SelectOneModelField(String code, String name, String value, List<? extends IdAndName> expandValue) {
        super(code, name, value);
        this.expandValue = expandValue;
    }

    public SelectOneModelField(String code, String name, String value, SelectListFunc selectListFunc) {
        super(code, name, value);
        this.selectListFunc = selectListFunc;
    }

    @Override
    public String getType() {
        return "SELECT_ONE";
    }

    /**
     * Jackson 反序列化入口（0.1852）：单选字段的值是 String，但旧版多选字段存的是数组。
     * 读到数组时取第一个有效值（忽略其余），空数组变空串——否则整份配置加载会抛
     * MismatchedInputException 而重置为默认。字符串原样赋值。
     * <p>方法名不用 setValue：父类 ModelField 有 Lombok 生成的 setValue(String)，
     * 同名不同参会擦除冲突；@JsonSetter("value") 让 Jackson 把它认作 value 属性的 setter。
     */
    @JsonSetter("value")
    public void setValueFromJson(Object newValue) {
        if (newValue == null) {
            value = defaultValue;
            return;
        }
        if (newValue instanceof String) {
            value = (String) newValue;
            return;
        }
        if (newValue instanceof java.util.Collection) {
            for (Object o : (java.util.Collection<?>) newValue) {
                if (o != null && !o.toString().isEmpty()) {
                    value = o.toString();
                    return;
                }
            }
            value = defaultValue;
            return;
        }
        value = newValue.toString();
    }

    /**
     * 程序侧赋值入口（0.1852）：与 setValueFromJson 同样的旧版数组兼容（取第一个有效值）。
     * 覆盖父类实现，否则 convertValue(数组 → String) 会抛 IllegalArgumentException。
     */
    @Override
    public void setObjectValue(Object objectValue) {
        if (objectValue instanceof java.util.Collection) {
            Object first = null;
            for (Object o : (java.util.Collection<?>) objectValue) {
                if (o != null && !o.toString().isEmpty()) {
                    first = o.toString();
                    break;
                }
            }
            super.setObjectValue(first == null ? defaultValue : first);
            return;
        }
        super.setObjectValue(objectValue);
    }

    public List<? extends IdAndName> getExpandValue() {
        return selectListFunc == null ? expandValue : selectListFunc.getList();
    }

    @Override
    public View getView(Context context) {
        return null;
    }

    @Override
    public void clear() {
        value = defaultValue;
    }

    @Override
    public Integer get(String id) {
        return 0;
    }

    @Override
    public void add(String id, Integer count) {
        value = id;
    }

    @Override
    public void remove(String id) {
        if (Objects.equals(value, id)) {
            value = defaultValue;
        }
    }

    @Override
    public Boolean contains(String id) {
        return Objects.equals(value, id);
    }

    public interface SelectListFunc {
        List<? extends IdAndName> getList();
    }
}