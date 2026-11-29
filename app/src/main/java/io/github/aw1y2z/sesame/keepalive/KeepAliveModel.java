package io.github.aw1y2z.sesame.keepalive;

import io.github.aw1y2z.sesame.data.Model;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.FeatureFlagBooleanModelField;
import lombok.Getter;

/**
 * 保活设置模型：独立「保活」分组（设置页顶级入口，不再埋在基础分组里）。
 * <p>三个开关全部是全局配置（config_common.json），不跟随账号；
 * 设置页的保活分区用自定义行渲染它们（状态卡 + 开关 + 权限行），
 * 见 MiuixGroupFieldsActivity 的保活分区。
 * <p>本类只依赖 data 层（Model / ModelField），不碰 hook / rpc，
 * 宿主进程构造模型列表时同样安全。
 */
public class KeepAliveModel extends Model {

    /** 总开关：守护服务常驻 + 开机重建 + 支付宝被杀后唤醒 */
    @Getter
    private static final FeatureFlagBooleanModelField keepAliveEnabled =
            new FeatureFlagBooleanModelField("keepAlive", "保活服务", true,
                    FeatureFlagBooleanModelField.Flag.KEEP_ALIVE)
                    .setDescription("总开关：守护服务常驻 + 开机重建 + 支付宝被杀后唤醒。关掉后守护服务退出，不再唤醒。");

    /** 无障碍唤醒：唤醒时优先用无障碍服务拉起支付宝 */
    @Getter
    private static final FeatureFlagBooleanModelField keepAliveWakeAccessibilityEnabled =
            new FeatureFlagBooleanModelField("keepAliveWakeAccessibility", "无障碍唤醒", true,
                    FeatureFlagBooleanModelField.Flag.KEEP_ALIVE_WAKE_ACCESSIBILITY)
                    .setDependsOn("keepAlive")
                    .setDescription("唤醒时优先用无障碍服务拉起支付宝。需先在系统设置 → 无障碍中启用“smm 保活”，否则这档不生效，改走闹钟唤醒。");

    /** 闹钟唤醒：无障碍不可用时的兜底，用精确闹钟拉起支付宝 */
    @Getter
    private static final FeatureFlagBooleanModelField keepAliveWakeAlarmEnabled =
            new FeatureFlagBooleanModelField("keepAliveWakeAlarm", "闹钟唤醒", true,
                    FeatureFlagBooleanModelField.Flag.KEEP_ALIVE_WAKE_ALARM)
                    .setDependsOn("keepAlive")
                    .setDescription("无障碍不可用时的兜底：用精确闹钟拉起支付宝。精确闹钟权限被收回时会降级为非精确闹钟，仍可唤醒、时间不准。");

    @Override
    public String getName() {
        return "保活";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.KEEP_ALIVE;
    }

    @Override
    public String getEnableFieldName() {
        return "启用保活";
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(keepAliveEnabled);
        modelFields.addField(keepAliveWakeAccessibilityEnabled);
        modelFields.addField(keepAliveWakeAlarmEnabled);
        return modelFields;
    }
}
