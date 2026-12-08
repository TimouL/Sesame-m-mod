package io.github.aw1y2z.sesame.data.modelFieldExt;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.GlobalConfigField;

/**
 * 合种中转 Gitee 私人令牌（全局配置，0.1940）。
 * <p>值统一读写 config/config_common.json，不跟随当前账号的 config_v2 保存；
 * {@link GlobalConfigField} 会被 ConfigV2#setModelFieldsMap 排除在 modelFieldsMap 之外，
 * 因此令牌不会随账号配置序列化，也不会被旧值回灌。
 * <p>类型是专用的 "PASSWORD"：行摘要只显示是否已设置（不明文），编辑框用密码掩码。
 * 唯一落盘路径是 {@link #applyGlobalValue(Object)}（界面改动时调用）；
 * setObjectValue/setConfigValue 只动内存副本——令牌绝不能被模型初始化或配置加载写盘覆盖。
 */
public class AccountSwitchGiteeTokenModelField extends StringModelField implements GlobalConfigField {

    public AccountSwitchGiteeTokenModelField(String code, String name, String value) {
        super(code, name, value);
    }

    @Override
    public String getType() {
        return "PASSWORD";
    }

    @Override
    public String getValue() {
        String token = AccountSwitchConfig.getGiteeTeamToken();
        return token == null ? "" : token;
    }

    @Override
    @JsonIgnore
    public String getConfigValue() {
        return getValue();
    }

    @Override
    public void applyGlobalValue(Object value) {
        String token = value == null ? "" : String.valueOf(value);
        AccountSwitchConfig.setGiteeTeamToken(token);
        super.setObjectValue(token);
    }
}
