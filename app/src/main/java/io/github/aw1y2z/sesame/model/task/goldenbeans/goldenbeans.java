package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.entity.AlipayGoldenBeansTaskList;
import io.github.aw1y2z.sesame.entity.AlipayGoldenBeansMallItem;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.UnsupportedTaskCollector;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 金豆夺宝任务模块：只管理配置项与执行编排。
 * <p>
 * 玩法按业务域拆到独立处理器——{@link GoldenBeansTasks}（入口日常与任务列表）、
 * {@link GoldenBeansGameCenter}（乐园抽奖与游戏权益）、{@link GoldenBeansMiner}（金猫矿工）、
 * {@link GoldenBeansExchange}（两种换豆）、{@link GoldenBeansMall}（商城兑换）；
 * 两个入口（芭芭农场 / 芝麻炼金）由 {@link GoldenBeansEntry} 描述，bizType / source / sceneCode 不可混用。
 */
public class goldenbeans extends ModelTask {

    /** 任务黑白名单初始化标记 */
    private static final String FLAG_BLACKLIST_INIT = "BlackList::initGoldenBeans";

    private BooleanModelField goldenBeansMain;
    private BooleanModelField goldenBeansAutoTask;
    private BooleanModelField goldenBeansSign;
    private BooleanModelField goldenBeansGameDraw;
    private BooleanModelField goldenBeansAutoMine;
    private BooleanModelField goldenBeansCollectReward;
    private BooleanModelField AutoGoldenBeansTaskList;
    private SelectModelField GoldenBeansTaskList;
    private BooleanModelField goldenBeansAutoManureExchange;
    private IntegerModelField goldenBeansManureExchangeLimit;
    private BooleanModelField goldenBeansAutoSesameExchange;
    private IntegerModelField goldenBeansSesameExchangeLimit;
    private IntegerModelField goldenBeansSesameExchangeReserve;
    private BooleanModelField goldenBeansMallExchange;
    private SelectAndCountModelField GoldenBeansMallItemList;
    private IntegerModelField executeInterval;

    @Override
    public String getName() {
        return "金豆夺宝";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.GOLDENBEANS;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(goldenBeansMain = new BooleanModelField("goldenBeansVisitGarden", "签到、任务、矿工与乐园奖励", false));
        modelFields.addField(goldenBeansAutoTask = new BooleanModelField("goldenBeansAutoTask", "自动完成任务与领奖", false).execBypass().setDescription("自动完成任务与领奖"));
        modelFields.addField(goldenBeansSign = new BooleanModelField("goldenBeansSign", "自动签到", false).execBypass().setDescription("自动签到"));
        modelFields.addField(goldenBeansGameDraw = new BooleanModelField("goldenBeansGameDraw", "金豆乐园奖励(抽奖/游戏)", false).execBypass().setDescription("金豆乐园奖励(抽奖/游戏)"));
        modelFields.addField(goldenBeansAutoMine = new BooleanModelField("goldenBeansAutoMine", "自动挖矿", false).execBypass().setDescription("自动挖矿"));
        modelFields.addField(goldenBeansCollectReward = new BooleanModelField("goldenBeansCollectReward", "领奖后数据同步", false).execBypass().setDescription("领奖后数据同步"));
        modelFields.addField(AutoGoldenBeansTaskList = new BooleanModelField("AutoGoldenBeansTaskList", "金豆夺宝 | 自动黑名单", true));
        modelFields.addField(GoldenBeansTaskList = new SelectModelField("GoldenBeansTaskList", "金豆夺宝 | 黑名单列表", new LinkedHashSet<>(), AlipayGoldenBeansTaskList::getList).setDependsOn("AutoGoldenBeansTaskList"));
        modelFields.addField(goldenBeansAutoManureExchange = new BooleanModelField("goldenBeansAutoManureExchange", "金豆夺宝 | 自动肥料换豆", false).execNotListed());
        modelFields.addField(goldenBeansManureExchangeLimit = new IntegerModelField("goldenBeansManureExchangeLimit", "金豆夺宝 | 肥料换豆单日上限(0不限)", 0, 0, null).setDependsOn("goldenBeansAutoManureExchange"));
        modelFields.addField(goldenBeansAutoSesameExchange = new BooleanModelField("goldenBeansAutoSesameExchange", "金豆夺宝 | 自动芝麻粒换豆", false).execNotListed());
        modelFields.addField(goldenBeansSesameExchangeLimit = new IntegerModelField("goldenBeansSesameExchangeLimit", "金豆夺宝 | 芝麻粒换豆单日上限(0不限)", 0, 0, null).setDependsOn("goldenBeansAutoSesameExchange"));
        // 0.1850：剩余芝麻粒下限（照 gr sesameAlchemyReserveZml）。只放金豆模块，不进芝麻信用分组。
        modelFields.addField(goldenBeansSesameExchangeReserve = new IntegerModelField("goldenBeansSesameExchangeReserve", "金豆夺宝 | 芝麻粒换豆剩余下限(0不限)", 0, 0, null).setDependsOn("goldenBeansAutoSesameExchange"));
        modelFields.addField(goldenBeansMallExchange = new BooleanModelField("goldenBeansMallExchange", "金豆夺宝 | 商城兑换权益", false).execNotListed());
        modelFields.addField(GoldenBeansMallItemList = new SelectAndCountModelField("GoldenBeansMallItemList", "金豆夺宝 | 商城可兑列表", new LinkedHashMap<>(), AlipayGoldenBeansMallItem::getList, "请填写每日兑换次数(0为不限)", 0, 99).setDependsOn("goldenBeansMallExchange"));
        modelFields.addField(executeInterval = new IntegerModelField("executeInterval", "操作间隔(毫秒)", 500, 500, null));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            GoldenBeansLog.runtime("金豆夺宝跳过：当前为仅收能量时间");
            return false;
        }
        return true;
    }

    /**
     * ✓营销弹窗：开关字段 goldenBeansVisitGarden 的显示名是整组名
     * （「签到、任务、矿工与乐园奖励」），标字段会让弹窗行名与实际只跑
     * 营销弹窗不符，故字段不标注、走 extra unit 同 key 列「营销弹窗」；
     * 强制绕开关由 switchOn 按本 unit 类型判定（字段未标注不挡绕）。
     * 其余 ✓ 自动签到/自动任务/乐园抽奖/自动挖矿/数据同步标字段自动生成，
     * ✗ 肥料换豆/芝麻粒换豆/商城兑换权益标 execNotListed 不进列表。
     */
    @Override
    protected List<ExecUnit> extraExecUnits() {
        return Collections.singletonList(new ExecUnit("goldenBeansVisitGarden", "营销弹窗",
                "触发农场/炼金两入口营销弹窗；强制绕开关",
                ExecUnitType.FORCE_BYPASS));
    }

    @Override
    public void run() {
        try {
            int interval = Math.max(executeInterval.getValue() != null ? executeInterval.getValue() : 500, 500);

            // 每个分发点加选择门控：弹窗轮只跑勾选的 ✓ 项（强制绕其开关），
            // 选了开关没开记跳过说明；✗ 换豆/商城兑换弹窗轮任何选择都不触发，
            // 仅非弹窗轮按原开关跑。非弹窗轮 unitSelected 全真、switchOn 读
            // 原始值，行为与改造前一致。
            boolean signEnabled = unitSelected(goldenBeansSign) && switchOn(goldenBeansSign);
            boolean popupEnabled = unitSelected(goldenBeansMain) && switchOn(goldenBeansMain);
            boolean taskEnabled = unitSelected(goldenBeansAutoTask) && switchOn(goldenBeansAutoTask);
            boolean gameEnabled = unitSelected(goldenBeansGameDraw) && switchOn(goldenBeansGameDraw);
            boolean mineEnabled = unitSelected(goldenBeansAutoMine) && switchOn(goldenBeansAutoMine);
            boolean resyncEnabled = unitSelected(goldenBeansCollectReward) && switchOn(goldenBeansCollectReward);
            boolean manureEnabled = unlistedAllowed() && switchOn(goldenBeansAutoManureExchange);
            boolean sesameEnabled = unlistedAllowed() && switchOn(goldenBeansAutoSesameExchange);
            boolean mallEnabled = unlistedAllowed() && switchOn(goldenBeansMallExchange);

            if (popupRound()) {
                if (unitSelected(goldenBeansSign) && !signEnabled) {
                    Log.configItemSkipped("金豆签到", "goldenBeansSign", "需先开开关：自动签到");
                }
                if (unitSelected(goldenBeansMain) && !popupEnabled) {
                    Log.configItemSkipped("金豆营销弹窗", "goldenBeansVisitGarden",
                            "需先开开关：签到、任务、矿工与乐园奖励");
                }
                if (unitSelected(goldenBeansAutoTask) && !taskEnabled) {
                    Log.configItemSkipped("金豆任务", "goldenBeansAutoTask", "需先开开关：自动完成任务与领奖");
                }
                if (unitSelected(goldenBeansGameDraw) && !gameEnabled) {
                    Log.configItemSkipped("金豆乐园", "goldenBeansGameDraw", "需先开开关：金豆乐园奖励(抽奖/游戏)");
                }
                if (unitSelected(goldenBeansAutoMine) && !mineEnabled) {
                    Log.configItemSkipped("金猫矿工", "goldenBeansAutoMine", "需先开开关：自动挖矿");
                }
                if (unitSelected(goldenBeansCollectReward) && !resyncEnabled) {
                    Log.configItemSkipped("金豆补领", "goldenBeansCollectReward", "需先开开关：领奖后数据同步");
                }
            }

            boolean anyEnabled = signEnabled || popupEnabled || taskEnabled || gameEnabled
                    || mineEnabled || resyncEnabled || manureEnabled || sesameEnabled || mallEnabled;
            if (!anyEnabled) {
                // 关着不记：全部未开（弹窗轮选了没开的已在上面记跳过说明），本轮无行
                return;
            }

            GoldenBeansTasks tasks = new GoldenBeansTasks(GoldenBeansTaskList,
                    GoldenBeansSupport.enabled(AutoGoldenBeansTaskList));

            // 每日初始化任务黑白名单：基础设施，非弹窗轮照旧（任一开关开即跑，
            // 三开关全关时同步查询照跑供配置页、不记行）；弹窗轮只随签到/弹窗/
            // 任务勾选跑，选其他项不顺带同步、不落当日标记，留给下轮
            if (!Status.hasFlagToday(FLAG_BLACKLIST_INIT)
                    && (!popupRound() || signEnabled || popupEnabled || taskEnabled)) {
                tasks.initTaskListMap(signEnabled || popupEnabled || taskEnabled);
                Status.flagToday(FLAG_BLACKLIST_INIT);
            }

            // 两个入口分别执行：主页查询 → 签到 → 营销弹窗 → 任务列表
            boolean taskResolved = true;
            if (signEnabled || popupEnabled || taskEnabled) {
                for (GoldenBeansEntry entry : GoldenBeansEntry.ALL) {
                    if (!tasks.processEntry(entry, interval, signEnabled, popupEnabled, taskEnabled)) {
                        taskResolved = false;
                    }
                }
            }

            // 乐园奖励与金猫矿工只存在于农场入口
            boolean gameResolved = true;
            if (gameEnabled) {
                boolean[] gr = {true}; Log.configItem("金豆乐园", "goldenBeansGameDraw", () -> gr[0] = GoldenBeansGameCenter.run(interval)); gameResolved = gr[0];
            }
            if (mineEnabled) {
                Log.configItem("金猫矿工", "goldenBeansAutoMine", () -> GoldenBeansMiner.run(interval));
            }

            if (manureEnabled) {
                Log.configItem("金豆换肥料", "goldenBeansAutoManureExchange", () -> GoldenBeansExchange.exchangeManure(interval, dailyLimit(goldenBeansManureExchangeLimit)));
            }
            if (sesameEnabled) {
                Log.configItem("金豆换芝麻", "goldenBeansAutoSesameExchange", () -> GoldenBeansExchange.exchangeSesame(interval, dailyLimit(goldenBeansSesameExchangeLimit), dailyLimit(goldenBeansSesameExchangeReserve)));
            }

            // 商城可兑列表同步只读（供配置页勾选），可随其他 unit 跑；
            // 兑换是 ✗ 项，mallEnabled 已含 unlistedAllowed，弹窗轮只同步目录不兑换
            GoldenBeansMall.run(interval, GoldenBeansMallItemList.getValue(), mallEnabled);

            if (resyncEnabled) {
                Log.configItem("金豆补领", "goldenBeansCollectReward", () -> resync(interval));
            }

            // 汇总行由 ModelTask 收尾统一打（Log.moduleSummary），这里只声明是否还有未处理任务
            if (!(taskResolved && gameResolved)) {
                Log.markUnresolved();
            }

            // 0.1938：不支持的任务清单轮末写盘（金豆模块；本版只 flush，record 点
            // 在农场代码里——金豆 3000 由农场 finishOrchardTask 记）。
            UnsupportedTaskCollector.flush(UserIdMap.getCurrentUid(), ModelGroup.GOLDENBEANS.getCode());
        } catch (Throwable th) {
            Log.err(GoldenBeansSupport.TAG, "金豆夺宝 err:", th);
        }
    }

    /** 读取配置的单日上限，非法值按 0（不限）处理 */
    private int dailyLimit(IntegerModelField field) {
        return field != null && field.getValue() != null ? Math.max(field.getValue(), 0) : 0;
    }

    /** 领奖后数据同步回查 */
    private void resync(int interval) {
        try {
            GoldenBeansSupport.pause(interval);
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.pull("JAR_INFO", "TASK_LIST"));
            if (GoldenBeansSupport.ok(jo)) {
                GoldenBeansLog.task("金豆数据同步", Log.Bucket.SUCCESS, "领奖后回查已确认");
            } else {
                GoldenBeansLog.fail("金豆数据同步", "金豆数据同步",
                        "金豆数据同步 · 回查", "goldenbean.pull(JAR_INFO,TASK_LIST)",
                        jo, "本轮同步未确认，下轮再试", "");
            }
        } catch (Throwable th) {
            GoldenBeansLog.task("金豆数据同步", Log.Bucket.FAILED,
                    "数据同步异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, "金豆数据同步 err:", th);
        }
    }
}
