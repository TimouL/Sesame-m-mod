package io.github.aw1y2z.sesame.data.modelFieldExt;

/**
 * 「不支持的任务」入口行（0.1938）：只读清单页的入口，不存值、不执行动作。
 * <p>
 * 类型是专用的 "UNSUPPORTED_TASKS"，不在 FieldItemBody 的通用分支里渲染，
 * 由 MiuixGroupFieldsActivity.GroupFieldRow 单独分支渲染成带总数（「共 N 项」）的
 * ArrowPreference，点开 MiuixUnsupportedTasksActivity。
 * clickRunner 为空：旧版 View 渲染（EmptyModelField.getView）里空 clickRunner
 * 只 Toast「无配置项」，不影响 Miuix 页。
 */
public class UnsupportedTasksModelField extends EmptyModelField {

    public UnsupportedTasksModelField(String code, String name) {
        super(code, name, (Runnable) null);
    }

    @Override
    public String getType() {
        return "UNSUPPORTED_TASKS";
    }
}
