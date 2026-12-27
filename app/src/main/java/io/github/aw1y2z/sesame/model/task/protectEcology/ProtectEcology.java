package io.github.aw1y2z.sesame.model.task.protectEcology;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.entity.AlipayAnimal;
import io.github.aw1y2z.sesame.entity.AlipayBeach;
import io.github.aw1y2z.sesame.entity.AlipayMarathon;
import io.github.aw1y2z.sesame.entity.AlipayNewAncientTree;
import io.github.aw1y2z.sesame.entity.AlipayReserve;
import io.github.aw1y2z.sesame.entity.AlipayTree;
import io.github.aw1y2z.sesame.entity.CooperateUser;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.*;

public class ProtectEcology extends ModelTask {
    private static final String TAG = ProtectEcology.class.getSimpleName();

    // 日志合规聚合计数（2026-12-22）：逐合种/逐项目/逐活动/逐海滩明细只进运行，
    // 每个配置项收尾合并一次定论，不按个体拆计数键、不用匿名键（同项目多次兑换也合并）；
    // 列表/详情查询、兑换、点亮等中间步失败并进所属配置项的失败明细，部分完成写明细。
    private static final class Tally {
        final String key;
        final String display;
        final String okVerb;
        final String okUnit;
        final String amountVerb;
        int ok;
        int failed;
        int skipped;
        long amount;
        String firstFail;
        String firstSkip;
        boolean reported;

        Tally(String key, String display, String okVerb, String okUnit, String amountVerb) {
            this.key = key;
            this.display = display;
            this.okVerb = okVerb;
            this.okUnit = okUnit;
            this.amountVerb = amountVerb;
        }

        void ok(long amt) {
            ok++;
            amount += amt;
        }

        void fail(String message) {
            failed++;
            if (firstFail == null) {
                firstFail = message;
            }
        }

        /** 逐个体跳过：明细只进运行，最终行由 report 聚合。 */
        void skipDetail(String reason) {
            skipped++;
            if (firstSkip == null) {
                firstSkip = reason;
            }
            ProtectEcologyLog.runtime(reason);
        }

        /** 整项没活：不另打过程行，report 出一条跳过定论。 */
        void skipQuiet(String reason) {
            skipped++;
            if (firstSkip == null) {
                firstSkip = reason;
            }
        }

        void report() {
            if (reported) {
                return;
            }
            reported = true;
            String okText = okVerb + " " + ok + " " + okUnit
                    + (amountVerb != null && amount > 0 ? "，" + amountVerb + amount + "g" : "");
            if (failed > 0) {
                ProtectEcologyLog.task(key, display, ok > 0 ? Log.Bucket.PARTIAL : Log.Bucket.FAILED,
                        (ok > 0 ? "部分完成：" + okText + "，" : "")
                                + "失败 " + failed + " 处"
                                + (firstFail == null ? "" : "（" + firstFail + "）")
                                + (skipped > 0 ? "；跳过 " + skipped + " 处" : ""));
            } else if (ok > 0) {
                ProtectEcologyLog.task(key, display, Log.Bucket.SUCCESS,
                        okText + (skipped > 0
                                ? "；跳过 " + skipped + " 处（" + firstSkip + "）" : ""));
            } else {
                ProtectEcologyLog.task(key, display, Log.Bucket.SKIPPED,
                        skipped > 1 ? "跳过 " + skipped + " 处：" + firstSkip
                                : firstSkip != null ? firstSkip : "本轮没有可处理的对象");
            }
        }

        /** 异常穿透时保住已攒的计数；一条都没攒就不凭空补跳过，异常由框架定论。 */
        void reportIfAny() {
            if (ok > 0 || failed > 0 || skipped > 0) {
                report();
            }
        }
    }

    /**
     * 中间步失败：最终行由聚合定论出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = ProtectEcologyLog.messageOf(jo);
        if (ProtectEcologyLog.expectedBusiness(jo)) {
            ProtectEcologyLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            ProtectEcologyLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
    }

    /** 中间步结构异常（响应成功但缺关键列表）：原始返回只经长诊断进异常，最终行聚合出。 */
    private static void diagnoseIntermediateRaw(String stage, String api, String errorCode,
                                                String message, String rawText,
                                                String decision, String params) {
        ProtectEcologyLog.diagnose(stage, api, errorCode, message, rawText, decision, false,
                params, "", "");
    }
    
    @Override
    public String getName() {
        return "保护";
    }
    
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.PROTECT;
    }

    /**
     * 保护分组总开关是否开着。未初始化时按开处理，不改变现有行为。
     */
    public static boolean isProtectGroupEnabled() {
        return protectGroupEnable == null || Boolean.TRUE.equals(protectGroupEnable.getValue());
    }

    @Override
    protected boolean isGroupEnabled() {
        return isProtectGroupEnabled();
    }
    
    private static BooleanModelField cooperateWater;
    private static SelectAndCountModelField cooperateWaterList;
    private static SelectAndCountModelField cooperateWaterTotalLimitList;
    private static ChoiceModelField protectMarathonType;
    private static SelectAndCountModelField protectMarathonList;
    private static ChoiceModelField protectNewAncientTreeType;
    private static SelectAndCountModelField protectNewAncientTreeList;
    private static BooleanModelField protectTree;
    private static SelectAndCountModelField protectTreeList;
    private static BooleanModelField protectReserve;
    private static SelectAndCountModelField protectReserveList;
    private static BooleanModelField protectReserveMinNum;
    private IntegerModelField protectReserveNum;
    private static BooleanModelField protectBeachMinNum;
    private IntegerModelField protectBeachNum;
    private static BooleanModelField protectBeach;
    private static SelectAndCountModelField protectBeachList;
    private static BooleanModelField protectAnimal;
    private static SelectModelField protectAnimalList;
    // 保护分组总开关：PROTECT 两个模块（保护/古树）共用的一道门，只在分组目录入口行渲染，页里不渲染。
    // 默认 true：升级后行为与之前一致（分组门默认开着，实际生效仍由各模块自己的 enable 决定），
    // 只在用户主动关掉时才拦住两个模块。
    private static BooleanModelField protectGroupEnable;
    
    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 保护分组总开关：PROTECT 两个模块共用的一道门。关着则保护/古树都不跑，
        // 开着则各按自己的 enable 跑；它绝不改任何模块自己的开关值。
        // 执行任务列表（2026-12-22 补全）：保护全部 △——耗能量保护/捐赠，可单独选跑，
        // 但开关/Choice 模式/清单上限/下限/当日计数强制都不绕，选了开关没开记跳过。
        // 分组总开关与清单/下限字段不标注、不进列表。
        modelFields.addField(protectGroupEnable = new BooleanModelField("protectGroupEnable", "保护分组总开关", true));
        modelFields.addField(cooperateWater = new BooleanModelField("cooperateWater", "合种 | 浇水", false).execRequireSwitch().setDescription("合种浇水"));
        modelFields.addField(cooperateWaterList = new SelectAndCountModelField("cooperateWaterList", "合种 | 日浇水量列表", new LinkedHashMap<>(), CooperateUser::getList, "请填写浇水克数(每日)", 0, 1000).setDependsOn("cooperateWater"));
        modelFields.addField(cooperateWaterTotalLimitList = new SelectAndCountModelField("cooperateWaterTotalLimitList", "合种 | 总浇水量列表", new LinkedHashMap<>(), CooperateUser::getList, "请填写浇水克数(上限总量)", 0, 1000).setDependsOn("cooperateWater"));
        modelFields.addField(protectMarathonType = new ChoiceModelField("protectMarathonType", "碳中和 | 马拉松", ProtectType.NONE, ProtectType.nickNames).execRequireSwitch());
        modelFields.addField(protectMarathonList = new SelectAndCountModelField("protectMarathonList", "碳中和 | 马拉松列表", new LinkedHashMap<>(), AlipayMarathon::getList, "请填写助力能量克数(上限总量)").setDependsOn("protectMarathonType"));
        modelFields.addField(protectNewAncientTreeType = new ChoiceModelField("protectNewAncientTreeType", "碳中和 | " + "古树医生", ProtectType.NONE, ProtectType.nickNames).execRequireSwitch());
        modelFields.addField(protectNewAncientTreeList = new SelectAndCountModelField("protectNewAncientTreeList", "碳中和 | 古树医生列表", new LinkedHashMap<>(), AlipayNewAncientTree::getList, "请填写助力能量克数(上限总量)").setDependsOn("protectNewAncientTreeType"));
        modelFields.addField(protectTree = new BooleanModelField("protectTree", "保护森林 | 植树", false).execRequireSwitch().setDescription("植树保护森林"));
        modelFields.addField(protectTreeList = new SelectAndCountModelField("protectTreeList", "保护森林 | 植树列表", new LinkedHashMap<>(), AlipayTree::getList, "请填写保护次数(上限总量)").setDependsOn("protectTree"));
        modelFields.addField(protectReserve = new BooleanModelField("protectReserve", "保护动物 | 保护地", false).execRequireSwitch().setDescription("保护地保护动物"));
        modelFields.addField(protectReserveList = new SelectAndCountModelField("reserveList", "保护动物 | 保护地列表", new LinkedHashMap<>(), AlipayReserve::getList, "请填写保护次数(每日)", 1, 100).setDependsOn("protectReserve"));
        modelFields.addField(protectReserveMinNum = new BooleanModelField("protectReserveMinNum", "保护地 | 最少保护", false).execRequireSwitch().setDescription("保护地最少保护"));
        modelFields.addField(protectReserveNum = new IntegerModelField("protectReserveNum", "保护地 |最少保护下限", 1).setDependsOn("protectReserveMinNum"));
        modelFields.addField(protectAnimal = new BooleanModelField("protectAnimal", "保护动物 | 护林员", false).execRequireSwitch().setDescription("保护动物护林员"));
        modelFields.addField(protectAnimalList = new SelectModelField("protectAnimalList", "保护动物 | 护林员列表", new HashSet<>(), AlipayAnimal::getList, "请选择需要点亮的护林员").setDependsOn("protectAnimal"));
        modelFields.addField(protectBeachMinNum = new BooleanModelField("protectBeachMinNum", "保护海洋 | 单个海滩保护", false).execRequireSwitch().setDescription("保护海洋单个海滩保护"));
        modelFields.addField(protectBeachNum = new IntegerModelField("protectBeachNum", "保护海洋 |海滩保护下限", 1).setDependsOn("protectBeachMinNum"));
        modelFields.addField(protectBeach = new BooleanModelField("protectBeach", "保护海洋 | 海滩", false).execRequireSwitch().setDescription("海滩保护海洋"));
        modelFields.addField(protectBeachList = new SelectAndCountModelField("protectOceanList", "保护海洋 | 海滩列表", new LinkedHashMap<>(), AlipayBeach::getList, "请填写保护次数(上限总量)").setDependsOn("protectBeach"));
        return modelFields;
    }
    
    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            ProtectEcologyLog.runtime("任务暂停：当前为仅收能量时间");
            return false;
        }
        return true;
    }
    
    @Override
    public void run() {
        // 全部 △：弹窗轮只跑勾选的 unit，强制也不绕开关/Choice 模式，
        // 选了开关没开记跳过说明；非弹窗轮 unitSelected 全真、照原开关跑。
        if (unitSelected(cooperateWater) && switchOn(cooperateWater)) {
            Log.configItem("合种浇水", "cooperateWater", ProtectEcology::cooperateWater);
        } else if (popupRound() && unitSelected(cooperateWater)) {
            Log.configItemSkipped("合种浇水", "cooperateWater", "需先开开关：合种 | 浇水");
        }
        // 马拉松与古树医生原合并在一个「保护碳汇」分发里，现拆成两个 unit 各自门控，
        // 选一个不顺带跑另一个（活动清单查询与 id 映射刷新仍共用同一条路）。
        if (unitSelected(protectMarathonType) && protectMarathonType.getValue() != ProtectType.NONE) {
            Log.configItem("碳中和马拉松", "protectMarathonType", () -> protectCarbon(true));
        } else if (popupRound() && unitSelected(protectMarathonType)) {
            Log.configItemSkipped("碳中和马拉松", "protectMarathonType",
                    "需先开开关：碳中和 | 马拉松当前为不保护，需先选集邮模式或列表模式");
        }
        if (unitSelected(protectNewAncientTreeType)
                && protectNewAncientTreeType.getValue() != ProtectType.NONE) {
            Log.configItem("古树医生", "protectNewAncientTreeType", () -> protectCarbon(false));
        } else if (popupRound() && unitSelected(protectNewAncientTreeType)) {
            Log.configItemSkipped("古树医生", "protectNewAncientTreeType",
                    "需先开开关：碳中和 | 古树医生当前为不保护，需先选集邮模式或列表模式");
        }
        if (unitSelected(protectTree) && switchOn(protectTree)) {
            Log.configItem("保护古树", "protectTree", ProtectEcology::protectTree);
        } else if (popupRound() && unitSelected(protectTree)) {
            Log.configItemSkipped("保护古树", "protectTree", "需先开开关：保护森林 | 植树");
        }
        if (unitSelected(protectReserve) && switchOn(protectReserve)) {
            Log.configItem("保护保护区", "protectReserve", ProtectEcology::protectReserve);
        } else if (popupRound() && unitSelected(protectReserve)) {
            Log.configItemSkipped("保护保护区", "protectReserve", "需先开开关：保护动物 | 保护地");
        }

        if (unitSelected(protectReserveMinNum) && switchOn(protectReserveMinNum)) {
            Log.configItem("保护区保底", "protectReserveMinNum", () -> protectReserveMinNum(protectReserveNum.getValue()));
        } else if (popupRound() && unitSelected(protectReserveMinNum)) {
            Log.configItemSkipped("保护区保底", "protectReserveMinNum", "需先开开关：保护地 | 最少保护");
        }

        if (unitSelected(protectAnimal) && switchOn(protectAnimal)) {
            Log.configItem("保护动物", "protectAnimal", ProtectEcology::protectAnimal);
        } else if (popupRound() && unitSelected(protectAnimal)) {
            Log.configItemSkipped("保护动物", "protectAnimal", "需先开开关：保护动物 | 护林员");
        }

        if (unitSelected(protectBeachMinNum) && switchOn(protectBeachMinNum)) {
            Log.configItem("海滩保底", "protectBeachMinNum", () -> protectBeachMinNum(protectBeachNum.getValue()));
        } else if (popupRound() && unitSelected(protectBeachMinNum)) {
            Log.configItemSkipped("海滩保底", "protectBeachMinNum", "需先开开关：保护海洋 | 单个海滩保护");
        }

        if (unitSelected(protectBeach) && switchOn(protectBeach)) {
            Log.configItem("保护海滩", "protectBeach", ProtectEcology::protectBeach);
        } else if (popupRound() && unitSelected(protectBeach)) {
            Log.configItemSkipped("保护海滩", "protectBeach", "需先开开关：保护海洋 | 海滩");
        }
    }
    
    public static void initForest() {
        try {
            JSONArray treeItems = queryTreeItemsForExchange("AVAILABLE", "project");
            if (treeItems == null) {
                return;
            }
            ReserveIdMap.load();
            for (int i = 0; i < treeItems.length(); i++) {
                JSONObject jo = treeItems.getJSONObject(i);
                String itemId = jo.getString("itemId");
                String itemName = jo.getString("itemName");
                if (Objects.equals("TREE", jo.getString("projectType"))) {
                    String organization = jo.getString("organization");
                    String region = jo.getString("region");
                    itemName = itemName + "[" + region + "|" + organization + "]";
                    TreeIdMap.add(itemId, itemName + "(" + jo.getInt("energy") + "g)");
                }
                else if (Objects.equals("RESERVE", jo.getString("projectType"))) {
                    ReserveIdMap.add(itemId, itemName + "(" + jo.getInt("energy") + "g)");
                }
                else if (Objects.equals("ANIMAL", jo.getString("projectType"))) {
                    AnimalIdMap.add(itemId, itemName + "(" + jo.getInt("energy") + "g)");
                }
            }
            TreeIdMap.save();
            ReserveIdMap.save();
            AnimalIdMap.save();
            
        }
        catch (Throwable t) {
            Log.err(TAG, "initForest err:", t);
        }
    }
    
    public static void initOcean() {
        try {
            JSONArray cultivationList = queryCultivationList();
            if (cultivationList == null) {
                return;
            }
            BeachIdMap.load();
            for (int i = 0; i < cultivationList.length(); i++) {
                JSONObject jo = cultivationList.getJSONObject(i);
                if (!Objects.equals("AVAILABLE", jo.getString("applyAction"))) {
                    continue;
                }
                if (Objects.equals("BEACH", jo.optString("templateSubType")) || Objects.equals("COOPERATE_PLANT", jo.getString("templateType")) || Objects.equals("PROTECT", jo.getString("templateType"))) {
                    BeachIdMap.add(jo.getString("templateCode"), jo.getString("cultivationName") + "(" + jo.getInt("energy") + "g)");
                }
            }
            BeachIdMap.save();
        }
        catch (Throwable t) {
            Log.err(TAG, "initOcean err:", t);
        }
    }
    
    private static void cooperateWater() {
        Tally tally = new Tally("合种浇水", "合种浇水", "成功浇水", "个合种", "共");
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.queryUserCooperatePlantList());
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("合种列表查询",
                        "alipay.antmember.forest.h5.queryUserCooperatePlantList", jo,
                        "本轮不浇水，下轮再试", "");
                tally.fail("合种列表查询失败：" + message);
            } else {
                String userId = UserIdMap.getCurrentUid();
                JSONArray cooperatePlants = jo.getJSONArray("cooperatePlants");
                int selected = 0;
                for (int i = 0; i < cooperatePlants.length(); i++) {
                    jo = cooperatePlants.getJSONObject(i);
                    String cooperationId = jo.getString("cooperationId");
                    if (queryCooperatePlant(userId, cooperationId, tally)) {
                        selected++;
                    }
                }
                CooperationIdMap.save(userId);
                if (selected == 0) {
                    // 没合种、或者合种一个都没在日浇水量列表里勾：本轮没得浇，不是没跑
                    tally.skipQuiet("没有勾选了日浇水量的合种");
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "cooperateWater err:", t);
            tally.fail("异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        tally.report();
    }

    /** @return 这个合种勾选了没有；勾选了就一定已经并进聚合定论 */
    private static boolean queryCooperatePlant(String userId, String cooperationId, Tally tally) {
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.queryCooperatePlant(cooperationId));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                // 查不到详情就不知道该浇多少；勾选列表里有的才算这一项失败，
                // 没勾的不是本轮任务，只记运行过程，不把整项拖成失败
                if (cooperateWaterList.getValue().containsKey(cooperationId)) {
                    String message = diagnoseIntermediate("合种详情查询",
                            "alipay.antmember.forest.h5.queryCooperatePlant", jo,
                            "该合种本轮不浇水，继续下一个", "cooperationId=" + cooperationId);
                    tally.fail("合种详情查询失败：" + message);
                    return true;
                }
                ProtectEcologyLog.runtime("合种[" + cooperationId + "]详情查询失败："
                        + ProtectEcologyLog.messageOf(jo) + "；未勾选日浇水量，不计入本轮");
                return false;
            }
            int userCurrentEnergy = jo.getInt("userCurrentEnergy");
            jo = jo.getJSONObject("cooperatePlant");
            String name = jo.getString("name");
            CooperationIdMap.add(cooperationId, name);
            Integer waterNum = cooperateWaterList.getValue().get(cooperationId);
            if (waterNum == null) {
                // 未在「合种 | 日浇水量列表」里勾选该合种，静默跳过（没勾的不进计数）
                return false;
            }
            int waterDayLimit = jo.getInt("waterDayLimit");
            int energyCount = getEnergyCount(userId, cooperationId, waterDayLimit, tally);
            if (energyCount <= 0) {
                tally.skipDetail("合种[" + name + "]可浇量不足10g（日目标" + waterNum
                        + "g，当日上限" + waterDayLimit + "g）");
                return true;
            }
            if (energyCount > userCurrentEnergy) {
                tally.skipDetail("合种[" + name + "]能量不足，需" + energyCount
                        + "g，当前" + userCurrentEnergy + "g");
                return true;
            }
            if (cooperateWater(userId, cooperationId, energyCount, name, tally)) {
                TimeUtil.sleep(300);
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "queryCooperatePlant err:", t);
            tally.fail("合种[" + cooperationId + "]异常（" + t.getClass().getSimpleName() + "）");
            return true;
        }
    }

    private static Boolean cooperateWater(String userId, String cooperationId, int energyCount,
                                          String name, Tally tally) {
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.cooperateWater(userId, cooperationId, energyCount));
            if (ProtectEcologyLog.resultCodeOk(jo)) {
                ProtectEcologyLog.runtime("合种[" + name + "]浇水完成：" + jo.getString("barrageText"));
                Toast.show("合种浇水🚿[" + name + "]#" + jo.getString("barrageText"));
                tally.ok(energyCount);
                Log.addSpending("能量g", energyCount);
                return true;
            }
            String message = diagnoseIntermediate("合种[" + name + "]浇水",
                    "alipay.antmember.forest.h5.cooperateWater", jo,
                    "该合种本轮未浇水，下轮再试",
                    "cooperationId=" + cooperationId + "；energyCount=" + energyCount + "g");
            tally.fail("合种[" + name + "]浇水失败：" + message);
        }
        catch (Throwable t) {
            Log.err(TAG, "cooperateWater err:", t);
            tally.fail("合种[" + name + "]浇水异常（" + t.getClass().getSimpleName()
                    + "），结果未确认");
        }
        return false;
    }

    private static int getEnergyCount(String userId, String cooperationId, int waterDayLimit,
                                      Tally tally) {
        Integer waterNum = cooperateWaterList.getValue().get(cooperationId);
        if (waterNum == null) {
            return 0;
        }
        // 本次可浇量取三者最小值：日目标剩余、当日上限、总量上限剩余
        int dayWater = getEnergySummation("D", cooperationId, userId, tally);
        int energyCount = Math.min(waterNum - dayWater, waterDayLimit);
        Integer limitNum = cooperateWaterTotalLimitList.getValue().get(cooperationId);
        if (limitNum != null) {
            int allWater = getEnergySummation("A", cooperationId, userId, tally);
            energyCount = Math.min(energyCount, limitNum - allWater);
        }
        return energyCount < 10 ? 0 : energyCount;
    }

    private static int getEnergySummation(String bizType, String cooperationId, String userId,
                                          Tally tally) {
        // 空/失败响应的返回值口径不在本次日志改造范围：查不到仍按已浇 0g 返回，只补日志
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.queryCooperateRank(bizType, cooperationId));
            if (ProtectEcologyLog.resultCodeOk(jo)) {
                JSONArray cooperateRankInfos = jo.optJSONArray("cooperateRankInfos");
                if (cooperateRankInfos != null) {
                    for (int i = 0; i < cooperateRankInfos.length(); i++) {
                        jo = cooperateRankInfos.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        if (Objects.equals(userId, jo.optString("userId", ""))) {
                            return jo.optInt("energySummation", 0);
                        }
                    }
                }
            } else {
                String stage = "合种浇水量排行查询（" + ("D".equals(bizType) ? "当日" : "累计") + "）";
                String message = diagnoseIntermediate(stage,
                        "alipay.antmember.forest.h5.queryCooperateRank", jo,
                        "已浇量按0g继续计算本轮可浇量",
                        "bizType=" + bizType + "；cooperationId=" + cooperationId);
                tally.fail(stage + "失败：" + message + "，已浇量按0g计算");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "getEnergySummation err:", t);
            tally.fail("合种浇水量排行查询异常（" + t.getClass().getSimpleName()
                    + "），已浇量按0g计算");
        }
        return 0;
    }

    private static void protectTree() {
        Tally tally = new Tally("保护古树", "保护古树", "成功保护", "次", null);
        boolean completed = false;
        try {
            Map<String, Integer> map = protectTreeList.getValue();
            if (map.isEmpty()) tally.skipQuiet("植树列表是空的，没有勾选要保护的项目");
            for (Map.Entry<String, Integer> entry : map.entrySet()) {
                Integer count = entry.getValue();
                if (count == null || count < 0) {
                    tally.skipDetail("项目[" + entry.getKey() + "]配置次数无效（" + count + "），跳过");
                    continue;
                }
                int projectId = Integer.parseInt(entry.getKey());
                ExchangeableTree exchangeableTree = queryTreeForExchange(projectId, tally);
                if (exchangeableTree.canExchange && exchangeableTree.certCount >= count) {
                    // 已达配置的总量：大多数轮次都停在这里
                    tally.skipDetail("项目[" + exchangeableTree.projectName + "]已达配置次数" + count);
                }
                while (exchangeableTree.canExchange && exchangeableTree.certCount < count) {
                    String projectName = exchangeableTree.projectName;
                    int exchangeCount = exchangeableTree.certCount + 1;
                    ProtectEcologyLog.runtime("申请保护[" + projectName + "]第" + exchangeCount + "次");
                    if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost, tally)) {
                        break;
                    }
                    TimeUtil.sleep(300);
                    exchangeableTree = queryTreeForExchange(projectId, tally);
                }
            }
            completed = true;
        } finally {
            if (completed) {
                tally.report();
            } else {
                tally.reportIfAny();
            }
        }
    }

    private static void protectReserve() {
        Tally tally = new Tally("保护保护区", "保护保护区", "成功保护", "次", null);
        boolean completed = false;
        try {
            Map<String, Integer> map = protectReserveList.getValue();
            if (map.isEmpty()) tally.skipQuiet("保护地列表是空的，没有勾选要保护的保护地");
            for (Map.Entry<String, Integer> entry : map.entrySet()) {
                Integer count = entry.getValue();
                if (count == null || count < 0) {
                    tally.skipDetail("保护地[" + entry.getKey() + "]配置次数无效（" + count + "），跳过");
                    continue;
                }
                int projectId = Integer.parseInt(entry.getKey());
                if (!Status.canExchangeReserveToday(projectId, count)) {
                    tally.skipDetail("保护地[" + projectId + "]今日已保护满" + count + "次");
                }
                while (Status.canExchangeReserveToday(projectId, count)) {
                    ExchangeableTree exchangeableTree = queryTreeForExchange(projectId, tally);
                    if (!exchangeableTree.canExchange) {
                        break;
                    }
                    String projectName = exchangeableTree.projectName;
                    int exchangeCount = Status.getExchangeReserveCountToday(projectId) + 1;
                    ProtectEcologyLog.runtime("申请保护[" + projectName + "]第" + exchangeCount + "次");
                    if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost, tally)) {
                        break;
                    }
                    Status.exchangeReserveToday(projectId);
                    TimeUtil.sleep(300);
                }
            }
            completed = true;
        } finally {
            if (completed) {
                tally.report();
            } else {
                tally.reportIfAny();
            }
        }
    }

    private static void protectAnimal() {
        Tally tally = new Tally("保护动物", "保护动物", "成功处理", "次", null);
        boolean completed = false;
        try {
            Set<String> set = protectAnimalList.getValue();
            if (set.isEmpty()) tally.skipQuiet("护林员列表是空的，没有勾选要保护的护林员");
            for (String s : set) {
                int projectId = Integer.parseInt(s);
                ExchangeableTree exchangeableTree = queryTreeForExchange(projectId, tally);
                while (exchangeableTree.canExchange) {
                    String projectName = exchangeableTree.projectName;
                    if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost, tally)) {
                        break;
                    }
                    exchangeableTree = queryTreeForExchange(projectId, tally);
                    TimeUtil.sleep(300);
                }
            }
            completed = true;
        } finally {
            if (completed) {
                tally.report();
            } else {
                tally.reportIfAny();
            }
        }
    }

    public static JSONArray queryTreeItemsForExchange(String applyActions, String itemTypes) {
        // 后台刷新列表不在配置项作用域内：失败只交诊断，不造任务计数（tally 传 null）
        return queryTreeItemsForExchange(applyActions, itemTypes, null,
                "保护项目列表刷新", "本次不刷新保护项目列表，下轮再试");
    }

    private static JSONArray queryTreeItemsForExchange(String applyActions, String itemTypes,
                                                       Tally tally, String stage, String decision) {
        String params = "applyActions=" + applyActions + "；itemTypes=" + itemTypes;
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.queryTreeItemsForExchange(applyActions, itemTypes));
            if (ProtectEcologyLog.resultCodeOk(jo)) {
                JSONArray treeItems = jo.optJSONArray("treeItems");
                if (treeItems == null) {
                    // 回包成功却没有项目列表：结构对不上，不当成「服务端没下发项目」
                    diagnoseIntermediateRaw(stage,
                            "alipay.antforest.forest.h5.queryTreeItemsForExchange",
                            "MISSING_TREE_ITEMS", "回包成功但缺项目列表", jo.toString(),
                            decision, params);
                    if (tally != null) {
                        tally.fail(stage + "失败：回包成功但缺项目列表");
                    }
                }
                return treeItems;
            }
            String message = diagnoseIntermediate(stage,
                    "alipay.antforest.forest.h5.queryTreeItemsForExchange", jo, decision, params);
            if (tally != null) {
                tally.fail(stage + "失败：" + message);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryTreeItemsForExchange err:", t);
            if (tally != null) {
                tally.fail(stage + "异常（" + t.getClass().getSimpleName() + "）");
            }
        }
        return null;
    }

    private static ExchangeableTree queryTreeForExchange(int projectId, Tally tally) {
        ExchangeableTree exchangeableTree = new ExchangeableTree(projectId);
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.queryTreeForExchange(projectId));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                // 查询失败不是「不能保护」，更不能当跳过
                String message = diagnoseIntermediate("保护项目详情查询",
                        "alipay.antforest.forest.h5.queryTreeForExchange", jo,
                        "该项目本轮不保护，继续下一个", "projectId=" + projectId);
                tally.fail("保护项目[" + projectId + "]详情查询失败：" + message);
                return exchangeableTree;
            }
            String applyAction = jo.getString("applyAction");
            int currentEnergy = jo.getInt("currentEnergy");
            JSONArray subTreeVOs = jo.getJSONArray("subTreeVOs");
            jo = jo.getJSONObject("exchangeableTree");
            exchangeableTree.certCount = jo.getInt("certCount");
            exchangeableTree.projectName = jo.getString("projectName");
            exchangeableTree.energyCost = jo.optInt("energy", 0);
            if (!Objects.equals("AVAILABLE", applyAction)) {
                tally.skipDetail("保护[" + exchangeableTree.projectName + "]数量不足，本轮停止保护");
                return exchangeableTree;
            }
            if (currentEnergy < jo.getInt("energy")) {
                tally.skipDetail("保护[" + exchangeableTree.projectName + "]能量不足，需"
                        + jo.getInt("energy") + "g，当前" + currentEnergy + "g，本轮停止保护");
                return exchangeableTree;
            }
            if (Objects.equals("ANIMAL", jo.getString("type"))) {
                if (exchangeableTree.certCount == 0) {
                    for (int i = 0; i < subTreeVOs.length(); i++) {
                        jo = subTreeVOs.getJSONObject(i);
                        int certCountForAlias = jo.getInt("certCountForAlias");
                        if (certCountForAlias == 0) {
                            exchangeableTree.canExchange = true;
                            break;
                        }
                    }
                    if (!exchangeableTree.canExchange) {
                        applyGoldAnimalCert(projectId, tally);
                    }
                }
                else {
                    // 护林员已经点亮过了，本轮没得做
                    tally.skipDetail("护林员[" + exchangeableTree.projectName + "]已点亮");
                }
            }
            else {
                exchangeableTree.canExchange = true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryTreeForExchange err:", t);
            tally.fail("保护项目[" + projectId + "]详情查询异常（"
                    + t.getClass().getSimpleName() + "）");
        }
        return exchangeableTree;
    }

    private static Boolean exchangeTree(int projectId, String projectName, int energyCost,
                                        Tally tally) {
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.exchangeTree(projectId));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("保护[" + projectName + "]兑换",
                        "alipay.antmember.forest.h5.exchangeTree", jo,
                        "该项目本轮停止保护，下轮再试", "projectId=" + projectId);
                tally.fail("保护[" + projectName + "]失败：" + message);
                return false;
            }
            int vitalityAmount = jo.optInt("vitalityAmount", 0);
            String str = "";
            if (vitalityAmount > 0) {
                str = "，获得[" + vitalityAmount + "活力值]";
            }
            jo = jo.getJSONObject("userCertificate");
            if (Objects.equals("ANIMAL", jo.getString("type"))) {
                str = "，获得[" + jo.getString("projectName") + "]";
            }
            ProtectEcologyLog.runtime("保护[" + projectName + "]完成" + str);
            // 同项目一轮能换多次，每次兑换的明细进运行，计数合并进所属配置项一次定论
            tally.ok(0);
            Log.addReward("活力值", vitalityAmount);
            // 保护是花能量的：花费单列，不和活力值收益混加
            Log.addSpending("能量g", energyCost);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "exchangeTree err:", t);
            tally.fail("保护[" + projectName + "]兑换异常（" + t.getClass().getSimpleName()
                    + "），结果未确认");
        }
        return false;
    }

    private static void applyGoldAnimalCert(int projectId, Tally tally) {
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.applyGoldAnimalCert(projectId));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("点亮护林员",
                        "alipay.antforest.forest.h5.applyGoldAnimalCert", jo,
                        "该护林员本轮未点亮，下轮再试", "projectId=" + projectId);
                tally.fail("点亮护林员[" + projectId + "]失败：" + message);
                return;
            }
            jo = jo.getJSONObject("goldAnimalCertVO");
            ProtectEcologyLog.runtime("点亮护林员[" + jo.getString("name") + "]完成");
            tally.ok(0);
        }
        catch (Throwable t) {
            Log.err(TAG, "applyGoldAnimalCert err:", t);
            tally.fail("点亮护林员[" + projectId + "]异常（" + t.getClass().getSimpleName() + "）");
        }
    }

    /**
     * 碳汇助力：马拉松与古树医生拆成两个 △ unit 后共用活动清单查询，
     * {@code marathon} 决定本轮执行哪一类；另一类的 id 映射照旧顺带刷新
     * （只读映射，与合并分发时一致），但不助力、不计入本 unit。
     */
    private static void protectCarbon(boolean marathon) {
        String name = marathon ? "碳中和马拉松" : "古树医生";
        Tally tally = new Tally(name, name, "成功助力", "次", "共");
        try {
            JSONArray treeItems = queryTreeItemsForExchange("AVAILABLE", "special", tally,
                    "碳汇活动列表查询", "本轮不" + (marathon ? "助力马拉松" : "助力古树医生") + "，下轮再试");
            if (treeItems != null) {
                int activities = 0;
                for (int i = 0; i < treeItems.length(); i++) {
                    JSONObject jo = treeItems.getJSONObject(i);
                    jo = jo.getJSONObject("extendInfo");
                    String activityName = jo.optString("activityName");
                    if (Objects.equals("marathon", jo.optString("activityType"))) {
                        String activityId = StringUtil.getSubString(jo.getString("actionUrl"), "activityId%3D", "%26");
                        MarathonIdMap.add(activityId, activityName);
                        if (marathon && protectMarathonType.getValue() != ProtectType.NONE) {
                            activities++;
                            marathonQueryActivity(activityId, tally);
                        }
                    }
                    else if (activityName.contains("古树医生")) {
                        String activityId = StringUtil.getSubString(jo.getString("actionUrl"), "activityId%3D", "%26");
                        NewAncientTreeIdMap.add(activityId, activityName);
                        if (!marathon && protectNewAncientTreeType.getValue() != ProtectType.NONE) {
                            activities++;
                            carbonQueryActivity(activityId, tally);
                        }
                    }
                }
                MarathonIdMap.save();
                NewAncientTreeIdMap.save();
                if (activities == 0) {
                    tally.skipQuiet("服务端当前没下发" + (marathon ? "马拉松" : "古树医生") + "活动");
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "protectCarbon err:", t);
            tally.fail("异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        tally.report();
    }

    private static void marathonQueryActivity(String activityId, Tally tally) {
        try {
            JSONObject paramMap = new JSONObject();
            paramMap.put("donateQueryActionParam", "marathonWater");
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.doRubickActivity("marathonHome", activityId, paramMap));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("马拉松活动查询",
                        "com.alipay.charityactivity.rubick.rpc.h5.doRubickActivity", jo,
                        "该活动本轮不助力，继续下一个",
                        "actionCode=marathonHome；activityId=" + activityId);
                tally.fail("马拉松活动[" + activityId + "]查询失败：" + message);
                return;
            }
            boolean attempted = false;
            jo = jo.getJSONObject("resultData");
            int currentEnergy = jo.getInt("currentEnergy");
            // 如果未曾助力:助力一次
            Integer donateNumber = protectMarathonList.getValue().get(activityId);
            if (!jo.optBoolean("certLockStatus", true)) {
                int donateNum = jo.getJSONObject("donateConfigVO").getInt("donateNum");
                if (protectMarathonType.getValue() == ProtectType.SELECT) {
                    if (donateNumber == null || donateNumber < donateNum) {
                        // 列表模式下没勾这个活动，或者勾的克数不够首捐
                        tally.skipDetail("马拉松活动[" + activityId
                                + "]未勾选或勾选克数不足首捐（需" + donateNum + "g）");
                        return;
                    }
                }
                if (currentEnergy >= donateNum) {
                    attempted = true;
                    if (carbonCharityActivity("marathonWater", activityId, donateNum, tally)) {
                        currentEnergy -= donateNum;
                    }
                }
            }
            if (protectMarathonType.getValue() == ProtectType.COLLECT) {
                // 集邮模式:不再助力。已经助力过或者能量不够首捐的，这轮就是跳过
                if (!attempted) {
                    tally.skipDetail("马拉松活动[" + activityId
                            + "]集邮模式本轮不再助力（已助力过或能量不足首捐）");
                }
                return;
            }
            int energy = jo.getJSONObject("activityCertVO").getInt("energy");
            donateNumber = donateNumber == null ? 0 : donateNumber - energy;
            int secondDonateMinNum = jo.getJSONObject("donateConfigVO").getInt("secondDonateMinNum");
            if (donateNumber >= secondDonateMinNum && currentEnergy >= donateNumber) {
                carbonCharityActivity("marathonWater", activityId, donateNumber, tally);
            }
            else if (!attempted) {
                // 已达配置的总量、差额不够最低续捐，或者能量不够
                tally.skipDetail("碳汇活动[" + activityId + "]累计" + energy
                        + "g，本轮没有可续捐的量");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "marathonQueryActivity err:", t);
            // 首捐可能已经成功了，解析异常并进聚合记失败、不覆盖已成的成功（部分完成）
            tally.fail("马拉松活动[" + activityId + "]查询异常（"
                    + t.getClass().getSimpleName() + "）");
        }
    }

    private static void carbonQueryActivity(String activityId, Tally tally) {
        try {
            JSONObject paramMap = new JSONObject();
            paramMap.put("donateQueryActionParam", "carbonWater");
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.doRubickActivity("carbonHome", activityId, paramMap));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("古树医生碳汇活动查询",
                        "com.alipay.charityactivity.rubick.rpc.h5.doRubickActivity", jo,
                        "该活动本轮不助力，继续下一个",
                        "actionCode=carbonHome；activityId=" + activityId);
                tally.fail("古树医生碳汇活动[" + activityId + "]查询失败：" + message);
                return;
            }
            boolean attempted = false;
            jo = jo.getJSONObject("resultData");
            int currentEnergy = jo.getInt("currentEnergy");
            // 如果未曾助力:助力一次
            Integer donateNumber = protectNewAncientTreeList.getValue().get(activityId);
            if (!jo.optBoolean("certLockStatus", true)) {
                int donateNum = jo.getJSONObject("donateConfigVO").getInt("donateNum");
                if (protectNewAncientTreeType.getValue() == ProtectType.SELECT) {
                    if (donateNumber == null || donateNumber < donateNum) {
                        // 列表模式下没勾这个活动，或者勾的克数不够首捐
                        tally.skipDetail("古树医生碳汇活动[" + activityId
                                + "]未勾选或勾选克数不足首捐（需" + donateNum + "g）");
                        return;
                    }
                }
                if (currentEnergy >= donateNum) {
                    attempted = true;
                    if (carbonCharityActivity("carbonWater", activityId, donateNum, tally)) {
                        currentEnergy -= donateNum;
                    }
                }
            }
            if (protectNewAncientTreeType.getValue() == ProtectType.COLLECT) {
                // 集邮模式:不再助力。已经助力过或者能量不够首捐的，这轮就是跳过
                if (!attempted) {
                    tally.skipDetail("古树医生碳汇活动[" + activityId
                            + "]集邮模式本轮不再助力（已助力过或能量不足首捐）");
                }
                return;
            }
            int energy = jo.getJSONObject("activityCertVO").getInt("energy");
            donateNumber = donateNumber == null ? 0 : donateNumber - energy;
            int secondDonateMinNum = jo.getJSONObject("donateConfigVO").getInt("secondDonateMinNum");
            if (donateNumber >= secondDonateMinNum && currentEnergy >= donateNumber) {
                carbonCharityActivity("carbonWater", activityId, donateNumber, tally);
            }
            else if (!attempted) {
                // 已达配置的总量、差额不够最低续捐，或者能量不够
                tally.skipDetail("碳汇活动[" + activityId + "]累计" + energy
                        + "g，本轮没有可续捐的量");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "carbonQueryActivity err:", t);
            // 首捐可能已经成功了，解析异常并进聚合记失败、不覆盖已成的成功（部分完成）
            tally.fail("古树医生碳汇活动[" + activityId + "]查询异常（"
                    + t.getClass().getSimpleName() + "）");
        }
    }

    private static Boolean carbonCharityActivity(String actionCode, String activityId, int donateNum,
                                                 Tally tally) {
        try {
            JSONObject paramMap = new JSONObject();
            paramMap.put("donateNum", donateNum);
            paramMap.put("incrNum", donateNum);
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.doRubickActivity(actionCode, activityId, paramMap));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("碳汇助力",
                        "com.alipay.charityactivity.rubick.rpc.h5.doRubickActivity", jo,
                        "该活动本轮未助力，下轮再试",
                        "actionCode=" + actionCode + "；activityId=" + activityId
                                + "；donateNum=" + donateNum + "g");
                tally.fail("碳汇活动[" + activityId + "]助力失败：" + message);
                return false;
            }
            jo = jo.getJSONObject("resultData").getJSONObject("activityCertVO");
            String name = jo.getString("name");
            int energy = jo.getInt("energy");
            ProtectEcologyLog.runtime("助力[" + name + "]完成，累计[" + energy + "g能量]");
            tally.ok(donateNum);
            // 花费记这次捐的量，不是回包里的累计量
            Log.addSpending("能量g", donateNum);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "carbonCharityActivity err:", t);
            tally.fail("碳汇活动[" + activityId + "]助力异常（"
                    + t.getClass().getSimpleName() + "），结果未确认");
        }
        return false;
    }

    private static JSONArray queryCultivationList() {
        // 后台刷新列表不在配置项作用域内：失败只交诊断，不造任务计数（tally 传 null）
        return queryCultivationList(null, "海滩列表刷新", "本次不刷新海滩列表，下轮再试");
    }

    private static JSONArray queryCultivationList(Tally tally, String stage, String decision) {
        try {
            JSONObject jo = new JSONObject(ProtectOceanRpcCall.queryCultivationList());
            if (ProtectEcologyLog.resultCodeOk(jo)) {
                JSONArray cultivationList = jo.optJSONArray("cultivationItemVOList");
                if (cultivationList == null) {
                    // 回包成功却没有海滩列表：结构对不上，不当成「服务端没下发海滩」
                    diagnoseIntermediateRaw(stage,
                            "alipay.antocean.ocean.h5.queryCultivationList",
                            "MISSING_CULTIVATION_LIST", "回包成功但缺海滩列表", jo.toString(),
                            decision, "source=ANT_FOREST");
                    if (tally != null) {
                        tally.fail(stage + "失败：回包成功但缺海滩列表");
                    }
                }
                return cultivationList;
            }
            String message = diagnoseIntermediate(stage,
                    "alipay.antocean.ocean.h5.queryCultivationList", jo, decision,
                    "source=ANT_FOREST");
            if (tally != null) {
                tally.fail(stage + "失败：" + message);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryCultivationList err:", t);
            if (tally != null) {
                tally.fail(stage + "异常（" + t.getClass().getSimpleName() + "）");
            }
        }
        return null;
    }

    private static void protectReserveMinNum(int protectReserveNum) {
        Tally tally = new Tally("保护区保底", "保护区保底", "成功保护", "次", null);
        if (protectReserveNum <= 0) {
            tally.skipQuiet("最少保护下限设的是" + protectReserveNum + "，本轮不做保护地保底");
            tally.report();
            return;
        }
        int reserves = 0;
        try {
            JSONArray treeItems = queryTreeItemsForExchange("AVAILABLE", "project", tally,
                    "保护地列表查询", "本轮不做保护地保底，下轮再试");
            if (treeItems != null) {
                for (int i = 0; i < treeItems.length(); i++) {
                    JSONObject jo = treeItems.getJSONObject(i);
                    String itemId = jo.getString("itemId");
                    String itemName = jo.getString("itemName");
                    int certCountForAlias = jo.optInt("certCountForAlias");
                    int projectId = jo.optInt("projectId");
                    if (Objects.equals("RESERVE", jo.getString("projectType"))) {
                        reserves++;

                        if (certCountForAlias >= protectReserveNum) {
                            tally.skipDetail("保护地[" + itemName + "]已达最少保护下限"
                                    + protectReserveNum + "次（已有" + certCountForAlias + "次）");
                            continue;
                        }
                        while (certCountForAlias < protectReserveNum) {
                            ExchangeableTree exchangeableTree = queryTreeForExchange(projectId, tally);
                            if (!exchangeableTree.canExchange) {
                                break;
                            }
                            String projectName = exchangeableTree.projectName;
                            certCountForAlias = certCountForAlias + 1;
                            ProtectEcologyLog.runtime("申请保护[" + projectName + "]第"
                                    + certCountForAlias + "次");
                            if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost, tally)) {
                                break;
                            }
                            Status.exchangeReserveToday(projectId);
                            TimeUtil.sleep(300);
                        }
                    }
                }
                if (reserves == 0) {
                    tally.skipQuiet("服务端当前没下发保护地");
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "protectReserveMinNum err:", t);
            tally.fail("异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        tally.report();
    }

    private static void protectBeachMinNum(int protectBeachNum) {
        Tally tally = new Tally("海滩保底", "海滩保底", "成功保护", "次", null);
        if (protectBeachNum <= 0) {
            tally.skipQuiet("海滩保护下限设的是" + protectBeachNum + "，本轮不做海滩保底");
            tally.report();
            return;
        }
        int beaches = 0;
        try {
            JSONArray cultivationList = queryCultivationList(tally,
                    "海滩列表查询", "本轮不做海滩保底，下轮再试");
            if (cultivationList != null) {
                for (int i = 0; i < cultivationList.length(); i++) {
                    JSONObject jo = cultivationList.getJSONObject(i);
                    if (!Objects.equals("AVAILABLE", jo.getString("applyAction"))) {
                        continue;
                    }
                    String cultivationCode = jo.getString("cultivationCode");
                    String projectCode = jo.getJSONObject("projectConfigVO").getString("code");
                    int certNum = jo.getInt("certNum");
                    int energy = jo.optInt("energy", 0);
                    if (energy > 1000) {
                        continue;
                    }
                    beaches++;
                    if (protectBeachNum <= certNum) {
                        tally.skipDetail("海滩[" + cultivationCode + "]已达海滩保护下限"
                                + protectBeachNum + "次（已有" + certNum + "次）");
                    }
                    while (protectBeachNum > certNum
                            && queryCultivationDetail(cultivationCode, projectCode, tally)) {
                        certNum++;
                        TimeUtil.sleep(300);
                    }
                }
                if (beaches == 0) {
                    // 没有可申请的海滩，或者全都超过 1000g 被上限拦下了
                    tally.skipQuiet("没有1000g以内可申请的海滩");
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "protectBeachMinNum err:", t);
            tally.fail("异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        tally.report();
    }

    private static void protectBeach() {
        Tally tally = new Tally("保护海滩", "保护海滩", "成功保护", "次", null);
        Map<String, Integer> map = protectBeachList.getValue();
        if (map.isEmpty()) tally.skipQuiet("海滩列表是空的，没有勾选要保护的海滩");
        try {
            // 配置为空时原口径只报跳过、列表查询失败不另报失败：诊断照交，计数不并
            JSONArray cultivationList = queryCultivationList(map.isEmpty() ? null : tally,
                    "海滩列表查询", "本轮不保护海滩，下轮再试");
            if (cultivationList != null) {
                java.util.Set<String> seen = new HashSet<>();
                for (int i = 0; i < cultivationList.length(); i++) {
                    JSONObject jo = cultivationList.getJSONObject(i);
                    if (!Objects.equals("AVAILABLE", jo.getString("applyAction"))) {
                        continue;
                    }
                    String cultivationCode = jo.getString("cultivationCode");
                    String projectCode = jo.getJSONObject("projectConfigVO").getString("code");
                    int certNum = jo.getInt("certNum");
                    Integer count = map.get(cultivationCode);
                    if (count == null) {
                        continue;
                    }
                    seen.add(cultivationCode);
                    if (count <= certNum) {
                        tally.skipDetail("海滩[" + cultivationCode + "]已达配置次数" + count);
                    }
                    while (count > certNum
                            && queryCultivationDetail(cultivationCode, projectCode, tally)) {
                        certNum++;
                        TimeUtil.sleep(300);
                    }
                }
                // 配置了却不在可申请列表里的海滩（下架了或者这期不可申请）也要有着落，
                // 不然全都下架时这一项整个未上报
                for (String code : map.keySet()) {
                    if (!seen.contains(code)) {
                        tally.skipDetail("海滩[" + code + "]不在服务端可申请列表里");
                    }
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "protectBeach err:", t);
            tally.fail("异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        tally.report();
    }

    private static Boolean queryCultivationDetail(String cultivationCode, String projectCode,
                                                  Tally tally) {
        try {
            JSONObject jo = new JSONObject(ProtectOceanRpcCall.queryCultivationDetail(cultivationCode, projectCode));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("海滩详情查询",
                        "alipay.antocean.ocean.h5.queryCultivationDetail", jo,
                        "该海滩本轮不保护，继续下一个",
                        "cultivationCode=" + cultivationCode + "；projectCode=" + projectCode);
                tally.fail("海滩[" + cultivationCode + "]详情查询失败：" + message);
                return false;
            }
            int currentEnergy = jo.getJSONObject("userInfoVO").getInt("currentEnergy");
            jo = jo.getJSONObject("cultivationDetailVO");
            String cultivationName = jo.getString("cultivationName");
            if (!Objects.equals("AVAILABLE", jo.getString("applyAction"))) {
                tally.skipDetail("保护海滩[" + cultivationName + "]数量不足，本轮停止保护");
                return false;
            }
            if (currentEnergy < jo.getInt("energy")) {
                tally.skipDetail("保护海滩[" + cultivationName + "]能量不足，需"
                        + jo.getInt("energy") + "g，当前" + currentEnergy + "g，本轮停止保护");
                return false;
            }
            int count = jo.getInt("certNum") + 1;
            ProtectEcologyLog.runtime("申请保护海滩[" + cultivationName + "]第" + count + "次");
            return oceanExchangeTree(cultivationCode, projectCode, cultivationName,
                    jo.optInt("energy", 0), tally);
        }
        catch (Throwable t) {
            Log.err(TAG, "queryCultivationDetail err:", t);
            tally.fail("海滩[" + cultivationCode + "]详情查询异常（"
                    + t.getClass().getSimpleName() + "）");
        }
        return false;
    }

    private static Boolean oceanExchangeTree(String cultivationCode, String projectCode,
                                             String cultivationName, int energyCost, Tally tally) {
        try {
            JSONObject jo = new JSONObject(ProtectOceanRpcCall.oceanExchangeTree(cultivationCode, projectCode));
            if (!ProtectEcologyLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("海滩保护兑换",
                        "alipay.antocean.ocean.h5.exchangeTree", jo,
                        "该海滩本轮停止保护，下轮再试",
                        "cultivationCode=" + cultivationCode + "；projectCode=" + projectCode);
                tally.fail("保护海滩[" + cultivationName + "]失败：" + message);
                return false;
            }
            JSONArray awardInfos = jo.getJSONArray("rewardItemVOs");
            StringBuilder award = new StringBuilder();
            for (int i = 0; i < awardInfos.length(); i++) {
                jo = awardInfos.getJSONObject(i);
                if (i > 0) {
                    award.append(";");
                }
                award.append(jo.getString("name")).append("*").append(jo.getInt("num"));
            }
            ProtectEcologyLog.runtime("保护海滩[" + cultivationName + "]完成，获得[" + award + "]");
            // 奖励是证书之类的名称加件数，不硬塞进能量币种；运行明细已写清
            tally.ok(0);
            Log.addSpending("能量g", energyCost);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "oceanExchangeTree err:", t);
            tally.fail("保护海滩[" + cultivationName + "]兑换异常（"
                    + t.getClass().getSimpleName() + "），结果未确认");
        }
        return false;
    }

    public static class ExchangeableTree {
        boolean canExchange;
        int projectId;
        String projectName;
        int certCount;
        int energyCost;
        
        ExchangeableTree(int projectId) {
            canExchange = false;
            this.projectId = projectId;
        }
    }
    
    public interface ProtectType {
        int NONE = 0;
        int COLLECT = 1;
        int SELECT = 2;
        
        String[] nickNames = {"不保护", "集邮模式", "列表模式"};
    }
}
