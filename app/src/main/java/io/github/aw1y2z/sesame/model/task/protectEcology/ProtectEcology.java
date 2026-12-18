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
        modelFields.addField(protectGroupEnable = new BooleanModelField("protectGroupEnable", "保护分组总开关", true));
        modelFields.addField(cooperateWater = new BooleanModelField("cooperateWater", "合种 | 浇水", false));
        modelFields.addField(cooperateWaterList = new SelectAndCountModelField("cooperateWaterList", "合种 | 日浇水量列表", new LinkedHashMap<>(), CooperateUser::getList, "请填写浇水克数(每日)", 0, 1000).setDependsOn("cooperateWater"));
        modelFields.addField(cooperateWaterTotalLimitList = new SelectAndCountModelField("cooperateWaterTotalLimitList", "合种 | 总浇水量列表", new LinkedHashMap<>(), CooperateUser::getList, "请填写浇水克数(上限总量)", 0, 1000).setDependsOn("cooperateWater"));
        modelFields.addField(protectMarathonType = new ChoiceModelField("protectMarathonType", "碳中和 | 马拉松", ProtectType.NONE, ProtectType.nickNames));
        modelFields.addField(protectMarathonList = new SelectAndCountModelField("protectMarathonList", "碳中和 | 马拉松列表", new LinkedHashMap<>(), AlipayMarathon::getList, "请填写助力能量克数(上限总量)").setDependsOn("protectMarathonType"));
        modelFields.addField(protectNewAncientTreeType = new ChoiceModelField("protectNewAncientTreeType", "碳中和 | " + "古树医生", ProtectType.NONE, ProtectType.nickNames));
        modelFields.addField(protectNewAncientTreeList = new SelectAndCountModelField("protectNewAncientTreeList", "碳中和 | 古树医生列表", new LinkedHashMap<>(), AlipayNewAncientTree::getList, "请填写助力能量克数(上限总量)").setDependsOn("protectNewAncientTreeType"));
        modelFields.addField(protectTree = new BooleanModelField("protectTree", "保护森林 | 植树", false));
        modelFields.addField(protectTreeList = new SelectAndCountModelField("protectTreeList", "保护森林 | 植树列表", new LinkedHashMap<>(), AlipayTree::getList, "请填写保护次数(上限总量)").setDependsOn("protectTree"));
        modelFields.addField(protectReserve = new BooleanModelField("protectReserve", "保护动物 | 保护地", false));
        modelFields.addField(protectReserveList = new SelectAndCountModelField("reserveList", "保护动物 | 保护地列表", new LinkedHashMap<>(), AlipayReserve::getList, "请填写保护次数(每日)", 1, 100).setDependsOn("protectReserve"));
        modelFields.addField(protectReserveMinNum = new BooleanModelField("protectReserveMinNum", "保护地 | 最少保护", false));
        modelFields.addField(protectReserveNum = new IntegerModelField("protectReserveNum", "保护地 |最少保护下限", 1).setDependsOn("protectReserveMinNum"));
        modelFields.addField(protectAnimal = new BooleanModelField("protectAnimal", "保护动物 | 护林员", false));
        modelFields.addField(protectAnimalList = new SelectModelField("protectAnimalList", "保护动物 | 护林员列表", new HashSet<>(), AlipayAnimal::getList, "请选择需要点亮的护林员").setDependsOn("protectAnimal"));
        modelFields.addField(protectBeachMinNum = new BooleanModelField("protectBeachMinNum", "保护海洋 | 单个海滩保护", false));
        modelFields.addField(protectBeachNum = new IntegerModelField("protectBeachNum", "保护海洋 |海滩保护下限", 1).setDependsOn("protectBeachMinNum"));
        modelFields.addField(protectBeach = new BooleanModelField("protectBeach", "保护海洋 | 海滩", false));
        modelFields.addField(protectBeachList = new SelectAndCountModelField("protectOceanList", "保护海洋 | 海滩列表", new LinkedHashMap<>(), AlipayBeach::getList, "请填写保护次数(上限总量)").setDependsOn("protectBeach"));
        return modelFields;
    }
    
    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️生态保护:当前为仅收能量时间");
            return false;
        }
        return true;
    }
    
    @Override
    public void run() {
        if (cooperateWater.getValue()) {
            Log.configItem("合种浇水", "cooperateWater", ProtectEcology::cooperateWater);
        }
        if (protectMarathonType.getValue() != ProtectType.NONE || protectNewAncientTreeType.getValue() != ProtectType.NONE) {
            Log.configItem("保护碳汇", "protectMarathonType", ProtectEcology::protectCarbon);
        }
        if (protectTree.getValue()) {
            Log.configItem("保护古树", "protectTree", ProtectEcology::protectTree);
        }
        if (protectReserve.getValue()) {
            Log.configItem("保护保护区", "protectReserve", ProtectEcology::protectReserve);
        }

        if (protectReserveMinNum.getValue()) {
            Log.configItem("保护区保底", "protectReserveMinNum", () -> protectReserveMinNum(protectReserveNum.getValue()));
        }

        if (protectAnimal.getValue()) {
            Log.configItem("保护动物", "protectAnimal", ProtectEcology::protectAnimal);
        }
        
        if (protectBeachMinNum.getValue()) {
            Log.configItem("海滩保底", "protectBeachMinNum", () -> protectBeachMinNum(protectBeachNum.getValue()));
        }
        
        if (protectBeach.getValue()) {
            Log.configItem("保护海滩", "protectBeach", ProtectEcology::protectBeach);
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
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.queryUserCooperatePlantList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("合种列表", false);
                return;
            }
            String userId = UserIdMap.getCurrentUid();
            JSONArray cooperatePlants = jo.getJSONArray("cooperatePlants");
            int selected = 0;
            for (int i = 0; i < cooperatePlants.length(); i++) {
                jo = cooperatePlants.getJSONObject(i);
                String cooperationId = jo.getString("cooperationId");
                if (queryCooperatePlant(userId, cooperationId)) {
                    selected++;
                }
            }
            CooperationIdMap.save(userId);
            if (selected == 0) {
                // 没合种、或者合种一个都没在日浇水量列表里勾：本轮没得浇，不是没跑
                Log.record("合种浇水🚿跳过：没有勾选了日浇水量的合种");
                Log.reportTask("合种::无勾选", Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "cooperateWater err:", t);
            Log.reportTask("合种列表", false);
        }
    }
    
    /** @return 这个合种勾选了没有；勾选了就一定已经报过它的定论 */
    private static boolean queryCooperatePlant(String userId, String cooperationId) {
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.queryCooperatePlant(cooperationId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                // 查不到详情就不知道勾没勾、更不知道该浇多少；勾选列表里有的才算这一项失败
                if (cooperateWaterList.getValue().containsKey(cooperationId)) {
                    Log.reportTask("合种::" + cooperationId, false);
                    return true;
                }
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
            int energyCount = getEnergyCount(userId, cooperationId, waterDayLimit);
            if (energyCount <= 0) {
                Log.record("合种浇水🚿跳过[" + name + "]#可浇量不足10g(日目标" + waterNum + "g,当日上限" + waterDayLimit + "g)");
                Log.reportTask("合种::" + cooperationId, Log.Bucket.SKIPPED);
                return true;
            }
            if (energyCount > userCurrentEnergy) {
                Log.record("合种浇水🚿跳过[" + name + "]#能量不足,需" + energyCount + "g,当前" + userCurrentEnergy + "g");
                Log.reportTask("合种::" + cooperationId, Log.Bucket.SKIPPED);
                return true;
            }
            if (cooperateWater(userId, cooperationId, energyCount, name)) {
                TimeUtil.sleep(300);
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "queryCooperatePlant err:", t);
            Log.reportTask("合种::" + cooperationId, false);
            return true;
        }
    }
    
    private static Boolean cooperateWater(String userId, String cooperationId, int energyCount, String name) {
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.cooperateWater(userId, cooperationId, energyCount));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.forest("合种浇水🚿[" + name + "]#" + jo.getString("barrageText"));
                Toast.show("合种浇水🚿[" + name + "]#" + jo.getString("barrageText"));
                Log.reportTask("合种::" + cooperationId, true);
                Log.addSpending("能量g", energyCount);
                return true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "cooperateWater err:", t);
        }
        Log.reportTask("合种::" + cooperationId, false);
        return false;
    }
    
    private static int getEnergyCount(String userId, String cooperationId, int waterDayLimit) {
        Integer waterNum = cooperateWaterList.getValue().get(cooperationId);
        if (waterNum == null) {
            return 0;
        }
        // 本次可浇量取三者最小值：日目标剩余、当日上限、总量上限剩余
        int dayWater = getEnergySummation("D", cooperationId, userId);
        int energyCount = Math.min(waterNum - dayWater, waterDayLimit);
        Integer limitNum = cooperateWaterTotalLimitList.getValue().get(cooperationId);
        if (limitNum != null) {
            int allWater = getEnergySummation("A", cooperationId, userId);
            energyCount = Math.min(energyCount, limitNum - allWater);
        }
        return energyCount < 10 ? 0 : energyCount;
    }
    
    private static int getEnergySummation(String bizType, String cooperationId, String userId) {
        try {
            JSONObject jo = new JSONObject(CooperateRpcCall.queryCooperateRank(bizType, cooperationId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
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
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "getEnergySummation err:", t);
        }
        return 0;
    }
    
    private static void protectTree() {
        Map<String, Integer> map = protectTreeList.getValue();
        if (map.isEmpty()) Log.reportTask("植树列表", Log.Bucket.SKIPPED);
        for (Map.Entry<String, Integer> entry : map.entrySet()) {
            Integer count = entry.getValue();
            if (count == null || count < 0) {
                Log.reportTask("项目::" + entry.getKey(), Log.Bucket.SKIPPED);
                continue;
            }
            int projectId = Integer.parseInt(entry.getKey());
            ExchangeableTree exchangeableTree = queryTreeForExchange(projectId);
            if (exchangeableTree.canExchange && exchangeableTree.certCount >= count) {
                // 已达配置的总量：大多数轮次都停在这里，以前这一项就整个未上报
                Log.record("生态保护🏕️[" + exchangeableTree.projectName + "]已达配置次数" + count);
                Log.reportTask("项目::" + projectId, Log.Bucket.SKIPPED);
            }
            while (exchangeableTree.canExchange && exchangeableTree.certCount < count) {
                String projectName = exchangeableTree.projectName;
                int exchangeCount = exchangeableTree.certCount + 1;
                Log.forest("生态保护🏕️申请[" + projectName + "]#第" + exchangeCount + "次");
                if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost)) {
                    break;
                }
                TimeUtil.sleep(300);
                exchangeableTree = queryTreeForExchange(projectId);
            }
        }
    }
    
    private static void protectReserve() {
        Map<String, Integer> map = protectReserveList.getValue();
        if (map.isEmpty()) Log.reportTask("保护地列表", Log.Bucket.SKIPPED);
        for (Map.Entry<String, Integer> entry : map.entrySet()) {
            Integer count = entry.getValue();
            if (count == null || count < 0) {
                Log.reportTask("项目::" + entry.getKey(), Log.Bucket.SKIPPED);
                continue;
            }
            int projectId = Integer.parseInt(entry.getKey());
            if (!Status.canExchangeReserveToday(projectId, count)) {
                Log.record("生态保护🏕️保护地[" + projectId + "]今日已保护满" + count + "次");
                Log.reportTask("项目::" + projectId, Log.Bucket.SKIPPED);
            }
            while (Status.canExchangeReserveToday(projectId, count)) {
                ExchangeableTree exchangeableTree = queryTreeForExchange(projectId);
                if (!exchangeableTree.canExchange) {
                    break;
                }
                String projectName = exchangeableTree.projectName;
                int exchangeCount = Status.getExchangeReserveCountToday(projectId) + 1;
                Log.forest("生态保护🏕️申请[" + projectName + "]#第" + exchangeCount + "次");
                if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost)) {
                    break;
                }
                Status.exchangeReserveToday(projectId);
                TimeUtil.sleep(300);
            }
        }
    }
    
    private static void protectAnimal() {
        Set<String> set = protectAnimalList.getValue();
        if (set.isEmpty()) Log.reportTask("护林员列表", Log.Bucket.SKIPPED);
        for (String s : set) {
            int projectId = Integer.parseInt(s);
            ExchangeableTree exchangeableTree = queryTreeForExchange(projectId);
            while (exchangeableTree.canExchange) {
                String projectName = exchangeableTree.projectName;
                if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost)) {
                    break;
                }
                exchangeableTree = queryTreeForExchange(projectId);
                TimeUtil.sleep(300);
            }
        }
    }
    
    public static JSONArray queryTreeItemsForExchange(String applyActions, String itemTypes) {
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.queryTreeItemsForExchange(applyActions, itemTypes));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                return jo.optJSONArray("treeItems");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryTreeItemsForExchange err:", t);
        }
        return null;
    }
    
    private static ExchangeableTree queryTreeForExchange(int projectId) {
        ExchangeableTree exchangeableTree = new ExchangeableTree(projectId);
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.queryTreeForExchange(projectId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                // 查询失败不是「不能保护」，更不能当跳过
                Log.reportTask("项目::" + projectId, false);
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
                Log.record("生态保护🏕️保护[" + exchangeableTree.projectName + "]停止:数量不足");
                Log.reportTask("项目::" + projectId, Log.Bucket.SKIPPED);
                return exchangeableTree;
            }
            if (currentEnergy < jo.getInt("energy")) {
                Log.record("生态保护🏕️保护[" + exchangeableTree.projectName + "]停止:能量不足");
                Log.reportTask("项目::" + projectId, Log.Bucket.SKIPPED);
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
                        applyGoldAnimalCert(projectId);
                    }
                }
                else {
                    // 护林员已经点亮过了，本轮没得做
                    Log.record("生态保护🏕️[" + exchangeableTree.projectName + "]已点亮");
                    Log.reportTask("项目::" + projectId, Log.Bucket.SKIPPED);
                }
            }
            else {
                exchangeableTree.canExchange = true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryTreeForExchange err:", t);
            Log.reportTask("项目::" + projectId, false);
        }
        return exchangeableTree;
    }
    
    private static Boolean exchangeTree(int projectId, String projectName, int energyCost) {
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.exchangeTree(projectId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask(null, false);
                return false;
            }
            int vitalityAmount = jo.optInt("vitalityAmount", 0);
            String str = "";
            if (vitalityAmount > 0) {
                str = "#获得[" + vitalityAmount + "活力值]";
            }
            jo = jo.getJSONObject("userCertificate");
            if (Objects.equals("ANIMAL", jo.getString("type"))) {
                str = "#获得[" + jo.getString("projectName") + "]";
            }
            Log.forest("生态保护🏕️保护[" + projectName + "]" + str);
            // 同项目一轮能换多次，每次兑换单独算，不按键合并
            Log.reportTask(null, true);
            Log.addReward("活力值", vitalityAmount);
            // 保护是花能量的：花费单列，不和活力值收益混加
            Log.addSpending("能量g", energyCost);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "exchangeTree err:", t);
            Log.reportTask(null, false);
        }
        return false;
    }
    
    private static void applyGoldAnimalCert(int projectId) {
        try {
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.applyGoldAnimalCert(projectId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("点亮::" + projectId, false);
                return;
            }
            jo = jo.getJSONObject("goldAnimalCertVO");
            Log.forest("生态保护🏕️点亮[" + jo.getString("name") + "]");
            Log.reportTask("点亮::" + projectId, true);
        }
        catch (Throwable t) {
            Log.err(TAG, "applyGoldAnimalCert err:", t);
            Log.reportTask("点亮::" + projectId, false);
        }
    }
    
    private static void protectCarbon() {
        try {
            JSONArray treeItems = queryTreeItemsForExchange("AVAILABLE", "special");
            if (treeItems == null) {
                Log.reportTask("碳汇活动列表", false);
                return;
            }
            int activities = 0;
            for (int i = 0; i < treeItems.length(); i++) {
                JSONObject jo = treeItems.getJSONObject(i);
                jo = jo.getJSONObject("extendInfo");
                String activityName = jo.optString("activityName");
                if (Objects.equals("marathon", jo.optString("activityType"))) {
                    String activityId = StringUtil.getSubString(jo.getString("actionUrl"), "activityId%3D", "%26");
                    MarathonIdMap.add(activityId, activityName);
                    if (protectMarathonType.getValue() != ProtectType.NONE) {
                        activities++;
                        marathonQueryActivity(activityId);
                    }
                }
                else if (activityName.contains("古树医生")) {
                    String activityId = StringUtil.getSubString(jo.getString("actionUrl"), "activityId%3D", "%26");
                    NewAncientTreeIdMap.add(activityId, activityName);
                    if (protectNewAncientTreeType.getValue() != ProtectType.NONE) {
                        activities++;
                        carbonQueryActivity(activityId);
                    }
                }
            }
            MarathonIdMap.save();
            NewAncientTreeIdMap.save();
            if (activities == 0) {
                Log.record("生态保护🏕️跳过碳汇：服务端当前没下发马拉松或古树医生活动");
                Log.reportTask("碳汇::无活动", Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "protectCarbon err:", t);
            Log.reportTask("碳汇活动列表", false);
        }
    }
    
    private static void marathonQueryActivity(String activityId) {
        try {
            JSONObject paramMap = new JSONObject();
            paramMap.put("donateQueryActionParam", "marathonWater");
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.doRubickActivity("marathonHome", activityId, paramMap));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("碳汇::" + activityId, false);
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
                        Log.reportTask("碳汇::" + activityId, Log.Bucket.SKIPPED);
                        return;
                    }
                }
                if (currentEnergy >= donateNum) {
                    attempted = true;
                    if (carbonCharityActivity("marathonWater", activityId, donateNum)) {
                        currentEnergy -= donateNum;
                    }
                }
            }
            if (protectMarathonType.getValue() == ProtectType.COLLECT) {
                // 集邮模式:不再助力。已经助力过或者能量不够首捐的，这轮就是跳过
                if (!attempted) {
                    Log.reportTask("碳汇::" + activityId, Log.Bucket.SKIPPED);
                }
                return;
            }
            int energy = jo.getJSONObject("activityCertVO").getInt("energy");
            donateNumber = donateNumber == null ? 0 : donateNumber - energy;
            int secondDonateMinNum = jo.getJSONObject("donateConfigVO").getInt("secondDonateMinNum");
            if (donateNumber >= secondDonateMinNum && currentEnergy >= donateNumber) {
                carbonCharityActivity("marathonWater", activityId, donateNumber);
            }
            else if (!attempted) {
                // 已达配置的总量、差额不够最低续捐，或者能量不够
                Log.record("生态保护🏕️跳过碳汇活动[" + activityId + "]#累计" + energy + "g,本轮没有可续捐的量");
                Log.reportTask("碳汇::" + activityId, Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "marathonQueryActivity err:", t);
            // 单独一个键：首捐可能已经成功了，解析异常不该把成功覆盖成失败
            Log.reportTask("碳汇查询::" + activityId, false);
        }
    }
    
    private static void carbonQueryActivity(String activityId) {
        try {
            JSONObject paramMap = new JSONObject();
            paramMap.put("donateQueryActionParam", "carbonWater");
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.doRubickActivity("carbonHome", activityId, paramMap));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("碳汇::" + activityId, false);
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
                        Log.reportTask("碳汇::" + activityId, Log.Bucket.SKIPPED);
                        return;
                    }
                }
                if (currentEnergy >= donateNum) {
                    attempted = true;
                    if (carbonCharityActivity("carbonWater", activityId, donateNum)) {
                        currentEnergy -= donateNum;
                    }
                }
            }
            if (protectNewAncientTreeType.getValue() == ProtectType.COLLECT) {
                // 集邮模式:不再助力。已经助力过或者能量不够首捐的，这轮就是跳过
                if (!attempted) {
                    Log.reportTask("碳汇::" + activityId, Log.Bucket.SKIPPED);
                }
                return;
            }
            int energy = jo.getJSONObject("activityCertVO").getInt("energy");
            donateNumber = donateNumber == null ? 0 : donateNumber - energy;
            int secondDonateMinNum = jo.getJSONObject("donateConfigVO").getInt("secondDonateMinNum");
            if (donateNumber >= secondDonateMinNum && currentEnergy >= donateNumber) {
                carbonCharityActivity("carbonWater", activityId, donateNumber);
            }
            else if (!attempted) {
                // 已达配置的总量、差额不够最低续捐，或者能量不够
                Log.record("生态保护🏕️跳过碳汇活动[" + activityId + "]#累计" + energy + "g,本轮没有可续捐的量");
                Log.reportTask("碳汇::" + activityId, Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "carbonQueryActivity err:", t);
            // 单独一个键：首捐可能已经成功了，解析异常不该把成功覆盖成失败
            Log.reportTask("碳汇查询::" + activityId, false);
        }
    }
    
    private static Boolean carbonCharityActivity(String actionCode, String activityId, int donateNum) {
        try {
            JSONObject paramMap = new JSONObject();
            paramMap.put("donateNum", donateNum);
            paramMap.put("incrNum", donateNum);
            JSONObject jo = new JSONObject(ProtectTreeRpcCall.doRubickActivity(actionCode, activityId, paramMap));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("碳汇::" + activityId, false);
                return false;
            }
            jo = jo.getJSONObject("resultData").getJSONObject("activityCertVO");
            String name = jo.getString("name");
            int energy = jo.getInt("energy");
            Log.forest("生态保护🏕️助力[" + name + "]#累计[" + energy + "g能量]");
            Log.reportTask("碳汇::" + activityId, true);
            // 花费记这次捐的量，不是回包里的累计量
            Log.addSpending("能量g", donateNum);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "carbonCharityActivity err:", t);
            Log.reportTask("碳汇::" + activityId, false);
        }
        return false;
    }
    
    private static JSONArray queryCultivationList() {
        try {
            JSONObject jo = new JSONObject(ProtectOceanRpcCall.queryCultivationList());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                return jo.optJSONArray("cultivationItemVOList");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryCultivationList err:", t);
        }
        return null;
    }
    private static void protectReserveMinNum(int protectReserveNum) {
        if (protectReserveNum <= 0) {
            Log.record("生态保护🏕️跳过保护地保底：最少保护下限设的是" + protectReserveNum);
            Log.reportTask("保护地保底::下限", Log.Bucket.SKIPPED);
            return;
        }
        int reserves = 0;
        {
            try {
                JSONArray treeItems = queryTreeItemsForExchange("AVAILABLE", "project");
                if (treeItems == null) {
                    Log.reportTask("保护地列表", false);
                    return;
                }
                for (int i = 0; i < treeItems.length(); i++) {
                    JSONObject jo = treeItems.getJSONObject(i);
                    String itemId = jo.getString("itemId");
                    String itemName = jo.getString("itemName");
                    int certCountForAlias=jo.optInt("certCountForAlias");
                    int projectId=jo.optInt("projectId");
                    if (Objects.equals("RESERVE", jo.getString("projectType"))) {
                        reserves++;

                        if(certCountForAlias>=protectReserveNum)
                        {Log.reportTask("项目::" + projectId, Log.Bucket.SKIPPED); continue;}
                        while (certCountForAlias<protectReserveNum) {
                            ExchangeableTree exchangeableTree = queryTreeForExchange(projectId);
                            if (!exchangeableTree.canExchange) {
                                break;
                            }
                            String projectName = exchangeableTree.projectName;
                            certCountForAlias = certCountForAlias + 1;
                            Log.forest("生态保护🏕️申请[" + projectName + "]#第" + certCountForAlias + "次");
                            if (!exchangeTree(projectId, projectName, exchangeableTree.energyCost)) {
                                break;
                            }
                            Status.exchangeReserveToday(projectId);
                            TimeUtil.sleep(300);
                        }
                    }
                }
                if (reserves == 0) {
                    Log.record("生态保护🏕️跳过保护地保底：服务端当前没下发保护地");
                    Log.reportTask("保护地保底::无项目", Log.Bucket.SKIPPED);
                }
            }
            catch (Throwable t) {
                Log.err(TAG, "protectReserveMinNum err:", t);
                Log.reportTask("保护地列表", false);
            }
        }
    }



    private static void protectBeachMinNum(int protectBeachNum) {
        if (protectBeachNum <= 0) {
            Log.record("保护海洋🏖️跳过海滩保底：海滩保护下限设的是" + protectBeachNum);
            Log.reportTask("海滩保底::下限", Log.Bucket.SKIPPED);
            return;
        }
        int beaches = 0;
        {
            try {
                JSONArray cultivationList = queryCultivationList();
                if (cultivationList == null) {
                    Log.reportTask("海滩列表", false);
                    return;
                }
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
                        Log.reportTask("海滩::" + cultivationCode, Log.Bucket.SKIPPED);
                    }
                    while (protectBeachNum > certNum && queryCultivationDetail(cultivationCode, projectCode)) {
                        certNum++;
                        TimeUtil.sleep(300);
                    }
                }
                if (beaches == 0) {
                    // 没有可申请的海滩，或者全都超过 1000g 被上限拦下了
                    Log.record("保护海洋🏖️跳过海滩保底：没有 1000g 以内可申请的海滩");
                    Log.reportTask("海滩保底::无项目", Log.Bucket.SKIPPED);
                }
            }
            catch (Throwable t) {
                Log.err(TAG, "protectBeachMinNum err:", t);
                Log.reportTask("海滩列表", false);
            }
        }
    }
    
    private static void protectBeach() {
        Map<String, Integer> map = protectBeachList.getValue();
        if (map.isEmpty()) Log.reportTask("海滩列表", Log.Bucket.SKIPPED);
        try {
            JSONArray cultivationList = queryCultivationList();
            if (cultivationList == null) {
                if (!map.isEmpty()) {
                    Log.reportTask("海滩列表", false);
                }
                return;
            }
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
                    Log.record("保护海洋🏖️海滩[" + cultivationCode + "]已达配置次数" + count);
                    Log.reportTask("海滩::" + cultivationCode, Log.Bucket.SKIPPED);
                }
                while (count > certNum && queryCultivationDetail(cultivationCode, projectCode)) {
                    certNum++;
                    TimeUtil.sleep(300);
                }
            }
            // 配置了却不在可申请列表里的海滩（下架了或者这期不可申请）也要有着落，
            // 不然全都下架时这一项整个未上报
            for (String code : map.keySet()) {
                if (!seen.contains(code)) {
                    Log.record("保护海洋🏖️跳过海滩[" + code + "]#不在服务端可申请列表里");
                    Log.reportTask("海滩::" + code, Log.Bucket.SKIPPED);
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "protectBeach err:", t);
            Log.reportTask("海滩列表", false);
        }
    }
    
    private static Boolean queryCultivationDetail(String cultivationCode, String projectCode) {
        try {
            JSONObject jo = new JSONObject(ProtectOceanRpcCall.queryCultivationDetail(cultivationCode, projectCode));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("海滩::" + cultivationCode, false);
                return false;
            }
            int currentEnergy = jo.getJSONObject("userInfoVO").getInt("currentEnergy");
            jo = jo.getJSONObject("cultivationDetailVO");
            String cultivationName = jo.getString("cultivationName");
            if (!Objects.equals("AVAILABLE", jo.getString("applyAction"))) {
                Log.record("保护海洋🏖️保护[" + cultivationName + "]停止:数量不足");
                Log.reportTask("海滩::" + cultivationCode, Log.Bucket.SKIPPED);
                return false;
            }
            if (currentEnergy < jo.getInt("energy")) {
                Log.record("保护海洋🏖️保护[" + cultivationName + "]停止:能量不足");
                Log.reportTask("海滩::" + cultivationCode, Log.Bucket.SKIPPED);
                return false;
            }
            int count = jo.getInt("certNum") + 1;
            Log.forest("保护海洋🏖️申请[" + cultivationName + "]#第" + count + "次");
            return oceanExchangeTree(cultivationCode, projectCode, cultivationName, jo.optInt("energy", 0));
        }
        catch (Throwable t) {
            Log.err(TAG, "queryCultivationDetail err:", t);
            Log.reportTask("海滩::" + cultivationCode, false);
        }
        return false;
    }
    
    private static Boolean oceanExchangeTree(String cultivationCode, String projectCode, String cultivationName, int energyCost) {
        try {
            JSONObject jo = new JSONObject(ProtectOceanRpcCall.oceanExchangeTree(cultivationCode, projectCode));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask(null, false);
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
            Log.forest("保护海洋🏖️保护[" + cultivationName + "]#获得[" + award + "]");
            // 奖励是证书之类的名称加件数，不硬塞进能量币种；原日志行已写清
            Log.reportTask(null, true);
            Log.addSpending("能量g", energyCost);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "oceanExchangeTree err:", t);
            Log.reportTask(null, false);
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
