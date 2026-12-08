package io.github.aw1y2z.sesame.data.modelFieldExt;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.GlobalConfigField;

/**
 * 合种中转 Gitee 私有库里的 JSON 文件路径（全局配置，0.1947）：默认 team.json。
 * <p>值统一读写 config/config_common.json，不跟随当前账号的 config_v2 保存；
 * {@link GlobalConfigField} 会被 ConfigV2#setModelFieldsMap 排除在 modelFieldsMap 之外。
 * <p>唯一落盘路径是 {@link #applyGlobalValue(Object)}（界面改动时调用）；
 * setObjectValue/setConfigValue 只动内存副本。
 */
public class AccountSwitchGiteePathModelField extends StringModelField implements GlobalConfigField {

    public AccountSwitchGiteePathModelField(String code, String name, String value) {
        super(code, name, value);
    }

    @Override
    public String getValue() {
        String path = AccountSwitchConfig.getGiteeTeamPath();
        return path == null ? "" : path;
    }

    @Override
    @JsonIgnore
    public String getConfigValue() {
        return getValue();
    }

    @Override
    public void applyGlobalValue(Object value) {
        String path = value == null ? "" : String.valueOf(value);
        AccountSwitchConfig.setGiteeTeamPath(path);
        super.setObjectValue(path);
    }
}
