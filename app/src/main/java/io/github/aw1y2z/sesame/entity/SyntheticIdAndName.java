package io.github.aw1y2z.sesame.entity;

/**
 * 0.1871②：选择编辑页的占位选项——已选值不在候选项里时（黑名单里有、但已知任务
 * 列表里没有的任务，如 逛一逛菜鸟），用 id 本身作显示名，保证真实数据在界面上
 * 可见、可搜索、可取消勾选。界面看到的必须是真实数据，界面上的改动必须改真实数据。
 */
public class SyntheticIdAndName extends IdAndName {
    public SyntheticIdAndName(String idAndName) {
        id = idAndName;
        name = idAndName;
    }
}
