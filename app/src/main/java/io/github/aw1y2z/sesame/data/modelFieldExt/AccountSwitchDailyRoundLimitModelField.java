package io.github.aw1y2z.sesame.data.modelFieldExt;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.GlobalConfigField;

/**
 * 全天切号轮次上限（轮/天，0 = 不限）。
 * <p>值统一读写 config/config_common.json，不跟随当前账号的 config_v2 保存。
 * 一轮 = 把所有开启切号的账号走一遍、最后落在轮收尾账号上；计数按天归属，
 * 存在 account_switch_state.json，跨天自动清零。到上限后停在轮收尾账号上
 * 等到午夜 00:00 再开始下一轮；定时切号照常执行（定时那一轮也计入上限）。
 */
public class AccountSwitchDailyRoundLimitModelField extends IntegerModelField
        implements GlobalConfigField {

    public AccountSwitchDailyRoundLimitModelField(String code, String name, Integer value,
                                                 Integer minLimit, Integer maxLimit) {
        super(code, name, value, minLimit, maxLimit);
    }

    @Override
    public Integer getValue() {
        return AccountSwitchConfig.getAccountSwitchDailyRoundLimit();
    }

    @Override
    public String getConfigValue() {
        return String.valueOf(getValue());
    }

    @Override
    @JsonIgnore
    public void setConfigValue(String configValue) {
        applyGlobalValue(configValue);
    }

    /**
     * 只更新内存副本，不落盘：公共配置文件的写入只发生在 {@link #applyGlobalValue(Object)}，
     * 避免字段构造时（模型初始化）就把默认值写进文件、覆盖用户设置。
     */
    @Override
    public void setObjectValue(Object objectValue) {
        super.setObjectValue(parseCount(objectValue));
    }

    @Override
    public void applyGlobalValue(Object value) {
        int count = parseCount(value);
        AccountSwitchConfig.setAccountSwitchDailyRoundLimit(count);
        super.setObjectValue(count);
    }

    private static int parseCount(Object value) {
        int count = 0;
        if (value != null) {
            try {
                count = Integer.parseInt(String.valueOf(value).trim());
            } catch (Exception ignored) {
                count = 0;
            }
        }
        return Math.max(0, Math.min(count, AccountSwitchConfig.MAX_DAILY_ROUND_LIMIT));
    }
}
