package io.github.aw1y2z.sesame.data.modelFieldExt;

/**
 * 「合种设置」入口行（0.1940）：农场组里合种 5 个平铺字段 + 3 个 Gitee 字段的入口。
 * <p>不存值、不执行动作。类型是专用的 "ORCHARD_TEAM"，不在 FieldItemBody 的通用分支里渲染，
 * 由 MiuixGroupFieldsActivity.GroupFieldRow 单独分支渲染成带当前模式摘要（关/队长/队员）的
 * ArrowPreference，点开同一 Activity 的合种设置二级页（EXTRA_SUBPAGE="orchardTeam"）。
 * <p>clickRunner 为空：旧版 View 渲染（EmptyModelField.getView）里空 clickRunner
 * 只 Toast「无配置项」，不影响 Miuix 页（与 UnsupportedTasksModelField 同款做法）。
 */
public class OrchardTeamModelField extends EmptyModelField {

    public OrchardTeamModelField(String code, String name) {
        super(code, name, (Runnable) null);
    }

    @Override
    public String getType() {
        return "ORCHARD_TEAM";
    }
}
