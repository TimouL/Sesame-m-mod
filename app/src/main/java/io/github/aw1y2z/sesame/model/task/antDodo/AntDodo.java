package io.github.aw1y2z.sesame.model.task.antDodo;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntDodoTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntDodoTaskList;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.entity.CustomOption;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.task.antFarm.AntFarm.TaskStatus;
import io.github.aw1y2z.sesame.model.task.antForest.AntForestV2;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.AntDodoTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class AntDodo extends ModelTask {
    private static final String TAG = AntDodo.class.getSimpleName();

    // 日志合规聚合计数（2026-12-22）：同类循环逐个明细只进运行，收尾合并一次定论，
    // 不按卡/好友/道具实例拆计数键；查询/辅助失败并进主任务的失败明细。
    private int instantGiftOk;
    private int instantGiftFail;
    private int propCards;
    private int giftOk;
    private int giftFail;
    private int scratchOk;
    private int scratchFail;
    private int scratchEnergy;

    /** 异常定论：轮次被打断记中断，其余出一条带面包屑的失败最终行（堆栈由 Log.err 进异常）。 */
    private static void reportException(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            DodoLog.task(key, Log.Bucket.FAILED,
                    "异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
    }

    /** 内部任务失败定论：专项一行最终结果 + 长诊断；预期业务失败不进异常。 */
    private static void fail(String key, String display, String stage, String api,
                             JSONObject jo, String decision, String params) {
        DodoLog.fail(key, display, stage, api, jo, decision,
                DodoLog.expectedBusiness(jo), params);
    }

    private static void failRaw(String key, String display, String stage, String api,
                                String errorCode, String message, String rawText,
                                String decision, String params) {
        DodoLog.failRaw(key, display, stage, api, errorCode, message, rawText,
                decision, false, params);
    }

    /**
     * 中间步失败：最终行由调用方聚合后出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = DodoLog.messageOf(jo);
        if (DodoLog.expectedBusiness(jo)) {
            DodoLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            DodoLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
    }

    /** 中间步结构异常（响应成功但缺关键字段）：原始返回只经长诊断进异常，最终行调用方出。 */
    private static void diagnoseIntermediateRaw(String stage, String api, String errorCode,
                                                String message, String rawText,
                                                String decision, String params) {
        DodoLog.diagnose(stage, api, errorCode, message, rawText, decision, false,
                params, "", "");
    }

    /** 循环合并计数定论桶：有失败记失败（部分完成写进明细），只有待处理记待处理。 */
    private static Log.Bucket aggregateBucket(int success, int failed, int pending) {
        if (success > 0 && (failed > 0 || pending > 0)) {
            return Log.Bucket.PARTIAL;
        }
        if (success > 0 && (failed > 0 || pending > 0)) {
            return Log.Bucket.PARTIAL;
        }
        if (failed > 0) {
            return Log.Bucket.FAILED;
        }
        if (pending > 0) {
            return Log.Bucket.PENDING;
        }
        return success > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED;
    }

    /** 循环聚合明细的计数段：成功/失败/跳过/待处理只写非零的。 */
    private static String tallyText(String unit, int success, int failed, int skipped, int pending) {
        StringBuilder sb = new StringBuilder();
        if (success > 0) sb.append("成功 ").append(success).append(" ").append(unit);
        if (failed > 0) sb.append(sb.length() > 0 ? "，" : "").append("失败 ").append(failed).append(" ").append(unit);
        if (skipped > 0) sb.append(sb.length() > 0 ? "，" : "").append("跳过 ").append(skipped).append(" ").append(unit);
        if (pending > 0) sb.append(sb.length() > 0 ? "，" : "").append("待处理 ").append(pending).append(" ").append(unit);
        return sb.toString();
    }

    @Override
    public String getName() {
        return "物种";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.SPECIES;
    }

    private BooleanModelField dodoTaskList;
    private BooleanModelField AutoAntDodoTaskList;
    private SelectModelField AntDodoTaskList;
    private BooleanModelField useProp;
    private BooleanModelField useUniversalCardBookCollectedhasCollected;
    private SelectModelField usePropList;
    private ChoiceModelField useCollectTimingType;
    private ChoiceModelField useUniversalCardBookStatusType;
    private ChoiceModelField useUniversalCardBookCollectedStatusType;
    private ChoiceModelField useUniversalCardMedalGenerationStatusType;
    private ChoiceModelField useUniversalCardFantasticLevelType;
    private BooleanModelField scratchCard;
    private BooleanModelField bookMedal;
    private SelectModelField bookMedalOptions;
    private ChoiceModelField collectToFriendType;
    private SelectModelField collectToFriendList;
    private BooleanModelField giftToFriend;
    private ChoiceModelField giftToFriendBookStatusType;
    private ChoiceModelField giftToFriendBookCollectedStatusType;
    private ChoiceModelField giftToFriendMedalGenerationStatusType;
    private ChoiceModelField giftToFriendFantasticLevelType;
    private SelectModelField giftToFriendList;

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 执行列表标注（计划表 2026-12-22 神奇物种行）：✓物种任务/图鉴勋章/自动刮卡
        // （每日抽卡无开关字段，走 extraExecUnits 新 key）强制绕开关与当日已完成标记；
        // △使用道具/帮抽卡片消耗类，开关/Choice 动作与道具清单、时机、万能卡条件、
        // 帮抽名单等参数强制都不绕；✗赠送卡片整项不列、弹窗轮不顺带触发。
        // 其余清单/时机/条件字段不标注、不进列表。
        modelFields.addField(dodoTaskList = new BooleanModelField("dodoTaskList", "物种任务", false).execBypass().setDescription("物种任务"));
        modelFields.addField(AutoAntDodoTaskList = new BooleanModelField("AutoAntDodoTaskList", "物种任务 | 自动黑名单", true).setDependsOn("dodoTaskList"));
        modelFields.addField(AntDodoTaskList = new SelectModelField("AntDodoTaskList", "物种任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntDodoTaskList::getList).setDependsOn("AutoAntDodoTaskList"));
        modelFields.addField(useProp = new BooleanModelField("useProp", "使用道具 | 开启", false).execRequireSwitch().setDescription("使用物种道具"));
        modelFields.addField(usePropList = new SelectModelField("usePropList", "使用道具 | 道具列表", new LinkedHashSet<>(), CustomOption::getAntDodoPropList).setDependsOn("useProp"));
        modelFields.addField(useCollectTimingType = new ChoiceModelField("useCollectTimingType", "抽卡道具 | 使用时机", TimingType.EVERY_DAY, TimingType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookStatusType = new ChoiceModelField("useUniversalCardBookStatusType", "万能卡片 | 图鉴状态类型", BookStatusType.END, BookStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookCollectedStatusType = new ChoiceModelField("useUniversalCardBookCollectedStatusType", "万能卡片 | 图鉴收集状态", BookCollectedStatusType.ALL, BookCollectedStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookCollectedhasCollected = new BooleanModelField("useUniversalCardBookCollectedhasCollected", "万能卡片 | 优先兑换未获得状态卡片", false).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardMedalGenerationStatusType = new ChoiceModelField("useUniversalCardMedalGenerationStatusType", "万能卡片 | 勋章合成状态", MedalGenerationStatusType.ALL, MedalGenerationStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardFantasticLevelType = new ChoiceModelField("useUniversalCardFantasticLevelType", "万能卡片 | 最低等级", FantasticLevelType.MAGIC, FantasticLevelType.nickNames).setDependsOn("useProp"));
        modelFields.addField(scratchCard = new BooleanModelField("scratchCard", "自动刮卡 | 开启", false).execBypass().setDescription("自动刮卡"));
        modelFields.addField(bookMedal = new BooleanModelField("bookMedal", "图鉴勋章 | 开启", false).execBypass().setDescription("图鉴勋章"));
        modelFields.addField(bookMedalOptions = new SelectModelField("bookMedalOptions", "图鉴勋章 | 选项", new LinkedHashSet<>(), CustomOption::getAntDodoBookMedalOptions).setDependsOn("bookMedal"));
        modelFields.addField(collectToFriendType = new ChoiceModelField("collectToFriendType", "帮抽卡片 | 动作", CollectToFriendType.NONE, CollectToFriendType.nickNames).execRequireSwitch());
        modelFields.addField(collectToFriendList = new SelectModelField("collectToFriendList", "帮抽卡片 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("collectToFriendType"));
        // ✗赠送卡片是资产转让，整项不列：仅非弹窗轮按原开关跑，
        // 抽卡/用道具内顺手赠送的旁路在 checkAnimalAndGiftToFriend 一并抑制
        modelFields.addField(giftToFriend = new BooleanModelField("giftToFriend", "赠送卡片 | 开启", false).execNotListed());
        modelFields.addField(giftToFriendBookStatusType = new ChoiceModelField("giftToFriendBookStatusType", "赠送卡片 | " + "图鉴状态类型", BookStatusType.ALL, BookStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendBookCollectedStatusType = new ChoiceModelField("giftToFriendBookCollectedStatusType", "赠送卡片 | 图鉴收集状态", BookCollectedStatusType.ALL, BookCollectedStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendMedalGenerationStatusType = new ChoiceModelField("giftToFriendMedalGenerationStatusType", "赠送卡片 | 勋章合成状态", MedalGenerationStatusType.ALL, MedalGenerationStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendFantasticLevelType = new ChoiceModelField("giftToFriendFantasticLevelType", "赠送卡片 | 最低等级", FantasticLevelType.COMMON, FantasticLevelType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendList = new SelectModelField("giftToFriendList", "赠送卡片 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList, "会赠送所有满足条件的卡片给已选择的好友").setDependsOn("giftToFriend"));
        return modelFields;
    }

    /** ✓每日抽卡：无开关字段（每轮都跑的那项），走 extraExecUnits 的新 key；
     *  强制选中绕当日已收集标记，服务端收集状态与免费额度兜底。 */
    @Override
    protected List<ExecUnit> extraExecUnits() {
        return Collections.singletonList(
                new ExecUnit("dailyCollect", "每日抽卡", "抽取每日免费物种卡",
                        ExecUnitType.FORCE_BYPASS));
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            DodoLog.runtime("神奇物种暂停：当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            //初始任务列表（黑名单目录同步为基础设施，每天首轮照跑，不随选择门控；
            // 强制选中物种任务时 dodoTaskList.getValue() 按 ✓ 绕开关，同步照常跟上）
            if (!Status.hasFlagToday("BlackList::initAntDodo")) {
                initAntDodoTaskListMap(AutoAntDodoTaskList.getValue(), dodoTaskList.getValue());
                Status.flagToday("BlackList::initAntDodo");
            }

            // 每个分发点加选择门控：弹窗轮只跑勾选的 unit，选一项不顺带其余已启用项；
            // ✓ 强制绕开关与当日已完成标记，△ 开关/Choice 动作强制不绕、选了没开记跳过说明，
            // ✗ 赠送弹窗轮任何选择都不触发。非弹窗轮 unitSelected 全真、照原开关跑。
            if (unitSelected("dailyCollect")) {
                if (doneToday("dodo::collect", "dailyCollect")) {
                    // 收集没开关、今天已收集：定时轮没活只记运行过程，不每轮刷专项跳过；
                    // 弹窗轮明确勾了却被当日标记挡下，记配置项跳过说明
                    if (popupRound()) {
                        Log.configItemSkipped("神奇物种收集", "dailyCollect", "今天已经收集过了");
                    } else {
                        DodoLog.runtime("神奇物种收集：今天已经收集过了，本轮不再查");
                    }
                } else {
                    Log.configItem("神奇物种收集", "dailyCollect", this::collect);
                }
            }
            if (unitSelected(dodoTaskList) && switchOn(dodoTaskList)) {
                Log.configItem("神奇物种任务", "dodoTaskList", this::taskList);
            } else if (popupRound() && unitSelected(dodoTaskList)) {
                Log.configItemSkipped("神奇物种任务", "dodoTaskList", "需先开开关：物种任务");
            }
            if (unitSelected(useProp) && switchOn(useProp)) {
                Log.configItem("神奇物种道具", "useProp", this::propList);
            } else if (popupRound() && unitSelected(useProp)) {
                Log.configItemSkipped("神奇物种道具", "useProp", "需先开开关：使用道具 | 开启");
            }
            if (unitSelected(collectToFriendType)
                    && collectToFriendType.getValue() != CollectToFriendType.NONE) {
                Log.configItem("帮好友收集", "collectToFriendType", this::collectToFriend);
            } else if (popupRound() && unitSelected(collectToFriendType)) {
                Log.configItemSkipped("帮好友收集", "collectToFriendType",
                        "需先开开关：帮抽卡片 | 动作当前为不帮抽，需先选帮抽已选好友或帮抽未选好友");
            }
            if (unitSelected(bookMedal) && switchOn(bookMedal)) {
                Log.configItem("图鉴勋章", "bookMedal", this::generateBookMedal);
            } else if (popupRound() && unitSelected(bookMedal)) {
                Log.configItemSkipped("图鉴勋章", "bookMedal", "需先开开关：图鉴勋章 | 开启");
            }
            // ✗赠送卡片整项不列：仅非弹窗轮按原开关跑，弹窗轮选任何 unit 都不顺带赠送
            if (unlistedAllowed() && giftToFriend.isRawOn()) {
                if (getGiftToFriendTargetUserId() == null) {
                    Log.configItemSkipped("赠送好友", "giftToFriend", "没选要赠送的好友");
                } else {
                    Log.configItem("赠送好友", "giftToFriend", this::giftToFriend);
                }
            }
            if (unitSelected(scratchCard) && switchOn(scratchCard)) {
                Log.configItem("刮刮卡", "scratchCard", this::scratchAnimalCard);
            } else if (popupRound() && unitSelected(scratchCard)) {
                Log.configItemSkipped("刮刮卡", "scratchCard", "需先开开关：自动刮卡 | 开启");
            }
        } catch (Throwable t) {
            Log.err(TAG, "AntoDodo.start.run err:", t);
        }
    }

    public void initAntDodoTaskListMap(boolean AutoAntDodoTaskList, boolean dodoTaskList) {
        try {
            //初始化AntDodoTaskListMap
            AntDodoTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntDodo", "AntDodoTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntDodoTaskListMap.add(task, task);
            }

            if (dodoTaskList) {
                JSONObject jo = new JSONObject(AntDodoRpcCall.taskList());
                if (!DodoLog.resultCodeOk(jo)) {
                    diagnoseIntermediate("神奇物种任务列表 · 同步查询",
                            "alipay.antdodo.rpc.h5.taskList", jo,
                            "本轮不同步任务列表，物种任务配置项内再定论", "初始化同步神奇物种任务列表");
                } else {
                    jo = jo.getJSONObject("data");
                    JSONArray taskGroupInfoList = jo.optJSONArray("taskGroupInfoList");
                    if (taskGroupInfoList != null) {
                        for (int i = 0; i < taskGroupInfoList.length(); i++) {
                            JSONObject antDodoTask = taskGroupInfoList.getJSONObject(i);
                            JSONArray taskInfoList = antDodoTask.getJSONArray("taskInfoList");
                            for (int j = 0; j < taskInfoList.length(); j++) {
                                JSONObject taskInfo = taskInfoList.getJSONObject(j);
                                JSONObject taskBaseInfo = taskInfo.getJSONObject("taskBaseInfo");
                                JSONObject bizInfo = new JSONObject(taskBaseInfo.getString("bizInfo"));
                                String taskTitle = bizInfo.getString("taskTitle");
                                AntDodoTaskListMap.add(taskTitle, taskTitle);
                            }
                        }
                    }
                }

                //保存任务到配置文件
                AntDodoTaskListMap.save();
                DodoLog.runtime("神奇物种任务列表已同步");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntDodoTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntDodo = config.getModelFieldsMap().get("AntDodo");
                    SelectModelField AntDodoTaskList = (SelectModelField) AntDodo.get("AntDodoTaskList");
                    if (AntDodoTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("神奇物种任务", "AntDodoTaskList", blackList, whiteList, AntDodoTaskList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntDodoTaskListMap err:", t);
        }
    }


    /*
     * 神奇物种
     */
    private long getEndDateTime() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!DodoLog.resultCodeOk(jo)) {
                diagnoseIntermediate("使用道具 · 专辑结束日查询",
                        "alipay.antdodo.rpc.h5.homePage", jo,
                        "拿不到专辑结束日，按原逻辑继续判断使用时机", "查询专辑结束日");
                return 0;
            }
            jo = jo.getJSONObject("data");
            jo = jo.getJSONObject("animalBook");
            String endDate = jo.getString("endDate") + " 23:59:59";
            return Log.timeToStamp(endDate);
        } catch (Throwable t) {
            Log.err(TAG, "getEndDateTime err:", t);
        }
        return 0;
    }

    private boolean isLastDay() {
        return getEndDateTime() - TimeUnit.DAYS.toMillis(1) < System.currentTimeMillis();
    }

    private void collect() {
        instantGiftOk = 0;
        instantGiftFail = 0;
        // ✓每日抽卡当日已收集标记：强制选中绕过，服务端收集状态与免费额度兜底
        if (doneToday("dodo::collect", "dailyCollect")) {
            DodoLog.task("每日抽卡", Log.Bucket.SKIPPED, "今天已经收集过了");
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryAnimalStatus());
            if (!DodoLog.resultCodeOk(jo)) {
                // 查询失败不是跳过：不知道今天抽没抽，本项按失败记
                fail("每日抽卡", "每日抽卡", "每日抽卡 · 收集状态查询",
                        "alipay.antdodo.rpc.h5.queryAnimalStatus", jo,
                        "本轮不抽卡，下轮再试", "查询今日收集状态");
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            if (data.getBoolean("collect")) {
                DodoLog.task("每日抽卡", Log.Bucket.SKIPPED, "卡片今日已收集");
            } else {
                collectAnimalCard();
            }
            Status.flagToday("dodo::collect");
        } catch (Throwable t) {
            Log.err(TAG, "collect err:", t);
            if (t instanceof TaskCancelledException || Log.currentScopeEmpty()) {
                reportException("每日抽卡", t);
            } else {
                DodoLog.runtime("每日抽卡部分完成后异常（" + t.getClass().getSimpleName()
                        + "），已抽的按上面最终行");
            }
        }
    }

    private void collectAnimalCard() {
        int ok = 0;
        int failed = 0;
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!DodoLog.resultCodeOk(jo)) {
                fail("每日抽卡", "每日抽卡", "每日抽卡 · 首页查询",
                        "alipay.antdodo.rpc.h5.homePage", jo,
                        "本轮不抽卡，下轮再试", "查询每日抽卡额度");
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONArray ja = data == null ? null : data.optJSONArray("limit");
            int index = -1;
            if (ja != null) {
                for (int i = 0; i < ja.length(); i++) {
                    jo = ja.optJSONObject(i);
                    if (jo == null) {
                        continue;
                    }
                    if ("DAILY_COLLECT".equals(jo.optString("actionCode", ""))) {
                        index = i;
                        break;
                    }
                }
            }
            if (index < 0 || jo == null) {
                failRaw("每日抽卡", "每日抽卡", "每日抽卡 · 首页查询",
                        "alipay.antdodo.rpc.h5.homePage", "MISSING_DAILY_LIMIT",
                        "首页没给每日抽卡额度", data == null ? "" : data.toString(),
                        "本轮不抽卡，下轮再试", "查询每日抽卡额度");
                return;
            }
            int leftFreeQuota = jo.optInt("leftFreeQuota", 0);
            if (leftFreeQuota <= 0) {
                DodoLog.task("每日抽卡", Log.Bucket.SKIPPED, "今天的免费抽卡次数用完了");
                return;
            }
            for (int j = 0; j < leftFreeQuota; j++) {
                jo = new JSONObject(AntDodoRpcCall.collect());
                if (DodoLog.resultCodeOk(jo)) {
                    data = jo.getJSONObject("data");
                    JSONObject animal = data.getJSONObject("animal");
                    // 逐抽明细只进运行，收尾合并计数一次定论；卡片服务端确认才计收益
                    DodoLog.runtime("每日抽卡抽到" + getAnimalInfo(animal));
                    Log.addReward("物种卡片", 1);
                    ok++;
                    checkAnimalAndGiftToFriend(animal);
                } else {
                    diagnoseIntermediate("每日抽卡 · 抽卡",
                            "alipay.antdodo.rpc.h5.collect", jo,
                            "这一抽没抽成，继续下一抽", "第" + (j + 1) + "抽");
                    failed++;
                }
            }
            DodoLog.task("每日抽卡", aggregateBucket(ok, failed, 0),
                    tallyText("抽", ok, failed, 0, 0)
                            + (ok > 0 ? "，物种卡片 +" + ok : ""));
            reportInstantGift();
        } catch (Throwable t) {
            Log.err(TAG, "collectAnimalCard err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (ok + failed == 0) {
                reportException("每日抽卡", t);
            } else {
                DodoLog.task("每日抽卡", Log.Bucket.FAILED,
                        tallyText("抽", ok, failed, 0, 0)
                                + (ok > 0 ? "，物种卡片 +" + ok : "")
                                + "；其后异常（" + t.getClass().getSimpleName() + "），剩余抽卡未确认");
                reportInstantGift();
            }
        }
    }

    /** 抽到神奇卡顺手赠送的聚合定论：逐卡明细已进运行，这里合并计数一次出最终行。 */
    private void reportInstantGift() {
        if (instantGiftOk + instantGiftFail > 0) {
            DodoLog.task("赠送神奇卡", aggregateBucket(instantGiftOk, instantGiftFail, 0),
                    tallyText("张", instantGiftOk, instantGiftFail, 0, 0));
        }
    }

    private void taskList() {
        int reported = 0;
        int received = 0;
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.taskList());
            if (!DodoLog.resultCodeOk(jo)) {
                // 查询键并进主任务，不再另拆「神奇物种任务查询」计数
                fail("神奇物种任务", "神奇物种任务", "神奇物种任务 · 列表查询",
                        "alipay.antdodo.rpc.h5.taskList", jo,
                        "本轮不做物种任务，下轮再试", "查询神奇物种任务列表");
                return;
            }
            jo = jo.getJSONObject("data");
            JSONArray taskGroupInfoList = jo.optJSONArray("taskGroupInfoList");
            if (taskGroupInfoList == null) {
                failRaw("神奇物种任务", "神奇物种任务", "神奇物种任务 · 列表查询",
                        "alipay.antdodo.rpc.h5.taskList", "MISSING_TASK_LIST",
                        "服务端没给任务列表", jo.toString(),
                        "本轮不做物种任务，下轮再试", "查询神奇物种任务列表");
                return;
            }
            for (int i = 0; i < taskGroupInfoList.length(); i++) {
                JSONObject antDodoTask = taskGroupInfoList.getJSONObject(i);
                String taskGroupName = antDodoTask.getString("taskGroupName");
                JSONArray taskInfoList = antDodoTask.getJSONArray("taskInfoList");
                for (int j = 0; j < taskInfoList.length(); j++) {
                    JSONObject taskInfo = taskInfoList.getJSONObject(j);
                    JSONObject taskBaseInfo = taskInfo.getJSONObject("taskBaseInfo");
                    String taskStatus = taskBaseInfo.getString("taskStatus");
                    if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                        received++;
                        continue;
                    }
                    String sceneCode = taskBaseInfo.getString("sceneCode");
                    String taskType = taskBaseInfo.getString("taskType");
                    JSONObject bizInfo = new JSONObject(taskBaseInfo.getString("bizInfo"));
                    String taskTitle = bizInfo.getString("taskTitle");
                    String key = "dodo::" + sceneCode + "/" + taskType;
                    if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                        receiveTaskAward(sceneCode, taskType, taskTitle, key, true);
                        reported++;
                        continue;
                    }
                    if (TaskStatus.TODO.name().equals(taskStatus)) {
                        // 周期/持续型任务：由真实行为推进、常驻列表且无 RPC 可完成，跳过（不尝试、不拉黑）
                        // 常驻列表、每轮结果相同；静默跳过（只计数，不记行）
                        if (TaskAttemptPolicy.isCyclicTask(taskBaseInfo)) {
                            Log.reportTask(key, Log.Bucket.SKIPPED);
                            reported++;
                            continue;
                        }
                        Outcome outcome = finishTask(sceneCode, taskType, taskTitle, key);
                        reported++;
                        if (outcome == Outcome.RETRY) {
                            // 计数已由 TaskAttemptPolicy 按同键定论，这里只补最终行
                            DodoLog.result("物种任务[" + taskTitle + "] 待处理：临时故障，下轮重试");
                        }
                        if (outcome == Outcome.DONE || outcome == Outcome.TRIGGERED) {
                            // 伪申报刚发出还没确认时领奖失败仍是待处理，不能把待处理改判失败
                            receiveTaskAward(sceneCode, taskType, taskTitle, key, outcome == Outcome.DONE);
                        }
                    }
                }
            }
            if (reported == 0) {
                DodoLog.task("神奇物种任务", Log.Bucket.SKIPPED,
                        received > 0 ? "任务都已领取" : "服务端没下发任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "taskList err:", t);
            if (t instanceof TaskCancelledException || Log.currentScopeEmpty()) {
                reportException("神奇物种任务", t);
            } else {
                DodoLog.runtime("神奇物种任务部分完成后异常（" + t.getClass().getSimpleName()
                        + "），已定论的任务按上面最终行");
            }
        }
    }

    private Outcome finishTask(String sceneCode, String taskType, String taskTitle, String key) {
        //黑名单任务跳过
        if (AntDodoTaskList.getValue().contains(taskTitle)) {
            Log.reportTask(key, Log.Bucket.SKIPPED);
            return Outcome.SKIPPED;
        }
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）；handle 已按 key 上报
        Outcome outcome = TaskAttemptPolicy.handle(key, taskTitle, null,
                () -> attemptFinishTask(sceneCode, taskType, taskTitle), DodoLog::result,
                new TaskAttemptPolicy.Site("AntDodoTaskList", "神奇物种", taskType, sceneCode,
                        (k) -> probeDodoStatus(sceneCode, taskType))
                        // 本家值：任务场景 + af-biodiversity
                        .withScene(sceneCode).withSource("af-biodiversity"));
        return outcome;
    }

    /** 完成上报：做不了只记一行、不拉黑；物种暂无游戏类任务，TaskAlternative 属同型兜底 */
    private Outcome attemptFinishTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.finishTask(sceneCode, taskType));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntDodoTaskList", taskTitle, jo);
            if (DodoLog.success(jo)) {
                DodoLog.runtime("物种任务[" + taskTitle + "]完成上报已确认，去领奖");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                DodoLog.runtime("物种任务[" + taskTitle + "]完成上报遇临时故障（"
                        + DodoLog.messageOf(jo) + "），下轮重试");
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                DodoLog.runtime("物种任务[" + taskTitle + "]不支持直接完成上报，转伪申报");
                return Outcome.UNSUPPORTED;
            }
            diagnoseIntermediate("物种任务[" + taskTitle + "] · 完成上报",
                    "com.alipay.antiep.finishTask", jo,
                    "已交自动拉黑判定，今天不再试",
                    "sceneCode=" + sceneCode + "；taskType=" + taskType);
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "finishTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉神奇物种任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private TaskAttemptPolicy.ProbeResult probeDodoStatus(String sceneCode, String taskType) {
        // 结构为 data.taskGroupInfoList[].taskInfoList[].taskBaseInfo：
        // 用分组数组作为"列表"，statusOf 里再向下找匹配的 taskBaseInfo
        return TaskAttemptPolicy.probeByNestedList(TAG, AntDodoRpcCall::taskList,
                jo -> DodoLog.resultCodeOk(jo),
                jo -> {
                    JSONObject data = jo.optJSONObject("data");
                    return data == null ? null : data.optJSONArray("taskGroupInfoList");
                },
                group -> {
                    JSONArray taskInfoList = group.optJSONArray("taskInfoList");
                    if (taskInfoList == null) {
                        return null;
                    }
                    for (int j = 0; j < taskInfoList.length(); j++) {
                        JSONObject taskInfo = taskInfoList.optJSONObject(j);
                        JSONObject taskBaseInfo = taskInfo == null ? null : taskInfo.optJSONObject("taskBaseInfo");
                        if (taskBaseInfo == null
                                || !sceneCode.equals(taskBaseInfo.optString("sceneCode"))
                                || !taskType.equals(taskBaseInfo.optString("taskType"))) {
                            continue;
                        }
                        return taskBaseInfo.optString("taskStatus");
                    }
                    return null;
                });
    }

    /**
     * 领奖并按任务的定位键转移状态（完成和领奖是一个任务，不双计）。
     * 奖励是什么响应里没解析（原代码只记「领取奖励」），不编收益数。
     * @param confirmed 任务完成已由列表确认（FINISHED 或 handle 的 DONE）；
     *                  伪申报刚发出的（TRIGGERED）领奖没领到仍是待处理
     */
    private void receiveTaskAward(String sceneCode, String taskType, String taskTitle, String key, boolean confirmed) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.receiveTaskAward(sceneCode, taskType));
            if (DodoLog.success(jo)) {
                // 奖励面额响应里没解析，不编收益数，只记已领取
                DodoLog.task(key, "物种任务[" + taskTitle + "]", Log.Bucket.SUCCESS,
                        "奖励已领取，面额未确认不计收益");
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            TimeUtil.sleep(800);
            boolean claimed = TaskAward.confirmReceivedOrBlackList("物种任务领取",
                    k -> probeDodoStatus(sceneCode, taskType), taskTitle, taskTitle,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntDodoTaskList", taskTitle, jo),
                    DodoLog::runtime);
            if (claimed) {
                DodoLog.task(key, "物种任务[" + taskTitle + "]", Log.Bucket.SUCCESS,
                        "奖励已按列表确认领取，面额未确认不计收益");
            } else {
                String message = diagnoseIntermediate("物种任务[" + taskTitle + "] · 领奖",
                        "com.alipay.antiep.receiveTaskAward", jo,
                        "已交自动拉黑判定，下轮再看",
                        "sceneCode=" + sceneCode + "；taskType=" + taskType);
                DodoLog.task(key, "物种任务[" + taskTitle + "]",
                        confirmed ? Log.Bucket.FAILED : Log.Bucket.PENDING,
                        "领奖未确认：" + message);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                DodoLog.task(key, "物种任务[" + taskTitle + "]",
                        confirmed ? Log.Bucket.FAILED : Log.Bucket.PENDING,
                        "异常（" + t.getClass().getSimpleName() + "），领奖结果未确认");
            }
        }
    }

    private void propList() {
        instantGiftOk = 0;
        instantGiftFail = 0;
        propCards = 0;
        int ok = 0;
        int failed = 0;
        int skipped = 0;
        boolean sawProp = false;
        try {
            th:
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.propList());
                if (!DodoLog.resultCodeOk(jo)) {
                    // 查询键并进主任务：首查失败本项就是失败；用掉一件后重查失败并进聚合
                    if (ok + failed + skipped == 0) {
                        fail("使用道具", "使用道具", "使用道具 · 道具列表查询",
                                "alipay.antdodo.rpc.h5.propList", jo,
                                "本轮不用道具，下轮再试", "查询道具列表");
                        return;
                    }
                    diagnoseIntermediate("使用道具 · 道具列表查询",
                            "alipay.antdodo.rpc.h5.propList", jo,
                            "重查道具列表失败，本轮到此为止", "查询道具列表");
                    failed++;
                    break;
                }
                jo = jo.getJSONObject("data");
                JSONArray propList = jo.getJSONArray("propList");
                sawProp = sawProp || propList.length() > 0;
                for (int i = 0; i < propList.length(); i++) {
                    JSONObject prop = propList.getJSONObject(i);
                    String propType = prop.getString("propType");
                    String propGroup = prop.getJSONObject("propConfig").getString("propGroup");
                    JSONArray propIdList = prop.getJSONArray("propIdList");
                    String propId = propIdList.getString(0);
                    long recentExpireTime = prop.getLong("recentExpireTime");
                    boolean willExpireSoon = recentExpireTime - TimeUnit.DAYS.toMillis(1) < System.currentTimeMillis();
                    boolean isUseProp = usePropList.getValue().contains(propType);
                    if (!isUseProp && !willExpireSoon) {
                        continue;
                    }
                    // 逐件明细只进运行，收尾合并计数一次定论，不按道具实例拆键
                    if (PropGroup.UNIVERSAL_CARD.name().equals(propGroup)) {
                        int used = usePropUniversalCard(propId, propType);
                        if (used > 0) {
                            ok++;
                        } else if (used == 0) {
                            DodoLog.runtime("使用道具[" + propType + "]跳过：没找到合条件的卡");
                            skipped++;
                        } else {
                            failed++;
                        }
                        if (used <= 0) {
                            continue;
                        }
                    } else {
                        if (PropGroup.COLLECT_ANIMAL.name().equals(propGroup) && !willExpireSoon && useCollectTimingType.getValue() == TimingType.LAST_DAY && !isLastDay()) {
                            // 抽卡道具设了专辑最后一天再用，今天不到时间
                            DodoLog.runtime("使用道具[" + propType + "]跳过：设了专辑最后一天再用，今天不到时间");
                            skipped++;
                            continue;
                        }
                        if (consumeProp(propId, propType)) {
                            ok++;
                        } else {
                            failed++;
                            continue;
                        }
                    }
                    if (prop.optInt("holdsNum", 1) > 1) {
                        continue th;
                    }
                }
                break;
            } while (true);
            if (ok + failed + skipped == 0) {
                DodoLog.task("使用道具", Log.Bucket.SKIPPED,
                        sawProp ? "没有选中或快过期的道具" : "没有道具");
            } else {
                DodoLog.task("使用道具", aggregateBucket(ok, failed, 0),
                        tallyText("件", ok, failed, skipped, 0)
                                + (propCards > 0 ? "，物种卡片 +" + propCards : ""));
            }
            reportInstantGift();
        } catch (Throwable th) {
            Log.err(TAG, "propList err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (ok + failed + skipped == 0) {
                reportException("使用道具", th);
            } else {
                DodoLog.task("使用道具", Log.Bucket.FAILED,
                        tallyText("件", ok, failed, skipped, 0)
                                + (propCards > 0 ? "，物种卡片 +" + propCards : "")
                                + "；其后异常（" + th.getClass().getSimpleName() + "），剩余道具未确认");
                reportInstantGift();
            }
        }
    }

    // 使用万能卡。返回 1=用掉了，0=没找到合条件的卡（跳过），-1=查询或使用失败
    private int usePropUniversalCard(String propId, String propType) {
        try {
            boolean hasMore;
            boolean queryFailed = false;
            int pageStart = 0;
            JSONObject animal = null;
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookList(9, pageStart));
                if (!DodoLog.resultCodeOk(jo)) {
                    diagnoseIntermediate("使用道具 · 万能卡图鉴查询",
                            "alipay.antdodo.rpc.h5.queryBookList", jo,
                            "图鉴没查全，这件万能卡本轮不用", "propType=" + propType);
                    queryFailed = true;
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    jo = bookForUserList.getJSONObject(i);
                    if (isQueryBookInfo(jo, 0)) {
                        JSONObject animalBookResult = jo.getJSONObject("animalBookResult");
                        String bookId = animalBookResult.getString("bookId");
                        animal = queryUniversalAnimal(bookId, animal);
                    }
                }
            } while (hasMore);
            if (animal == null) {
                // 图鉴没查全就没资格说「没合条件的卡」
                return queryFailed ? -1 : 0;
            }
            return consumeProp(propId, propType, animal.getString("animalId")) ? 1 : -1;
        } catch (Throwable t) {
            Log.err(TAG, "usePropUniversalCard err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
    }

    private Boolean isQueryBookInfo(JSONObject bookForUser, int type) {
        int statusType = type == 0 ? useUniversalCardBookStatusType.getValue() : giftToFriendBookStatusType.getValue();
        String bookStatus = bookForUser.optString("bookStatus");
        if (!BookStatus.valueOf(bookStatus).match(BookStatusType.types[statusType])) {
            return false;
        }

        int bookCollectedStatusType = type == 0 ? useUniversalCardBookCollectedStatusType.getValue() : giftToFriendBookCollectedStatusType.getValue();
        String bookCollectedStatus = bookForUser.optString("bookCollectedStatus");
        if (!BookCollectedStatus.valueOf(bookCollectedStatus).match(BookCollectedStatusType.types[bookCollectedStatusType])) {
            return false;
        }

        int medalGenerationStatusType = type == 0 ? useUniversalCardMedalGenerationStatusType.getValue() : giftToFriendMedalGenerationStatusType.getValue();
        String medalGenerationStatus = bookForUser.optString("medalGenerationStatus");
        return MedalGenerationStatus.valueOf(medalGenerationStatus).match(MedalGenerationStatusType.types[medalGenerationStatusType]);
    }

    private JSONObject queryUniversalAnimal(String bookId, JSONObject animal) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookInfo(bookId));
            if (!DodoLog.resultCodeOk(jo)) {
                diagnoseIntermediate("使用道具 · 万能卡图鉴详情查询",
                        "alipay.antdodo.rpc.h5.queryBookInfo", jo,
                        "这本图鉴本轮不参与选卡", "bookId=" + bookId);
                return animal;
            }
            // data: animalBookResult{}
            // data: animalForUserList[]
            JSONArray animalForUserList = jo.getJSONObject("data").getJSONArray("animalForUserList");
            for (int i = 0; i < animalForUserList.length(); i++) {
                jo = animalForUserList.getJSONObject(i);
                int star = jo.getInt("star");
                if (star < FantasticLevelType.stars[useUniversalCardFantasticLevelType.getValue()]) {
                    break;
                }
                JSONObject collectDetail = jo.getJSONObject("collectDetail");
                int count = collectDetail.optInt("count", 1 << 30);
                boolean hasCollected = collectDetail.optBoolean("hasCollected", false);
                //hasCollected=true(曾经获取);hasCollected=false(未获取)
                boolean isbetteranimal = false;
                //animal为空直接选该animal
                if (animal == null) {
                    isbetteranimal = true;
                }
                //开启优先搜集“未获取”
                else if (useUniversalCardBookCollectedhasCollected.getValue()) {
                    // 规则1: 如果之前的最优是“已收集”，而当前是“未收集”，则当前更好
                    if (animal.optBoolean("hasCollected", true) && !hasCollected) {
                        isbetteranimal = true;
                    }
                    // 规则2: 如果两者状态相同（都已收集或都未收集），则比较数量和星级
                    if (animal.optBoolean("hasCollected", true) == hasCollected) {
                        if (count < animal.getInt("count") || (count == animal.getInt("count") && star > animal.getInt("star"))) {
                            isbetteranimal = true;
                        }
                    }
                }
                //对比搜集数量和星级，优先选数量少的，数量相同选星级高的
                else {
                    if (count < animal.getInt("count") || (count == animal.getInt("count") && star > animal.getInt("star"))) {
                        isbetteranimal = true;
                    }
                }
                if (isbetteranimal) {
                    animal = jo.getJSONObject("animal");
                    animal.put("star", star);
                    animal.put("count", count);
                    animal.put("hasCollected", hasCollected);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryUniversalAnimal err:", t);
        }
        return animal;
    }

    private Boolean consumeProp(String propId, String propType) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.consumeProp(propId, propType));
            if (!DodoLog.resultCodeOk(jo)) {
                diagnoseIntermediate("使用道具 · 消耗道具",
                        "alipay.antdodo.rpc.h5.consumeProp", jo,
                        "这件道具没用成", "propType=" + propType);
                return false;
            }
            jo = jo.getJSONObject("data");
            String propName = jo.getJSONObject("propConfig").getString("propName");
            JSONObject animal = jo.getJSONObject("useResult").optJSONObject("animal");
            // 逐件明细只进运行；卡片服务端确认才计收益
            DodoLog.runtime("使用道具[" + propName + "]" + getAnimalInfo(animal));
            if (animal != null) {
                Log.addReward("物种卡片", 1);
                propCards++;
            }
            checkAnimalAndGiftToFriend(animal);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "consumeProp err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return false;
    }

    private Boolean consumeProp(String propId, String propType, String animalId) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.consumeProp(propId, propType, animalId));
            if (!DodoLog.resultCodeOk(jo)) {
                diagnoseIntermediate("使用道具 · 消耗道具",
                        "alipay.antdodo.rpc.h5.consumeProp", jo,
                        "这件道具没用成", "propType=" + propType + "；animalId=" + animalId);
                return false;
            }
            jo = jo.getJSONObject("data");
            String propName = jo.getJSONObject("propConfig").getString("propName");
            JSONObject animal = jo.getJSONObject("useResult").optJSONObject("animal");
            DodoLog.runtime("使用道具[" + propName + "]" + getAnimalInfo(animal));
            if (animal != null) {
                Log.addReward("物种卡片", 1);
                propCards++;
            }
            checkAnimalAndGiftToFriend(animal);
            return true;
        } catch (Throwable th) {
            Log.err(TAG, "consumeProp err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return false;
    }

    private void collectToFriend() {
        int ok = 0;
        int failed = 0;
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryFriend());
            if (!DodoLog.resultCodeOk(jo)) {
                fail("帮好友收集", "帮好友收集", "帮好友收集 · 好友列表查询",
                        "alipay.antdodo.rpc.h5.queryFriend", jo,
                        "本轮不帮抽，下轮再试", "查询好友列表与帮抽额度");
                return;
            }
            int count = 0;
            boolean sawLimit = false;
            JSONObject dodoData = jo.optJSONObject("data");
            JSONObject extend = dodoData == null ? null : dodoData.optJSONObject("extend");
            JSONArray limitList = extend == null ? null : extend.optJSONArray("limit");
            if (limitList != null) {
                for (int i = 0; i < limitList.length(); i++) {
                    JSONObject limit = limitList.optJSONObject(i);
                    if (limit == null) {
                        continue;
                    }
                    if ("COLLECT_TO_FRIEND".equals(limit.optString("actionCode", ""))) {
                        sawLimit = true;
                        if (limit.optLong("startTime", 0L) > System.currentTimeMillis()) {
                            DodoLog.task("帮好友收集", Log.Bucket.SKIPPED, "还没到可以帮抽的时间");
                            return;
                        }
                        count = limit.optInt("leftLimit", 0);
                        break;
                    }
                }
            }
            JSONArray friendList = dodoData == null ? null : dodoData.optJSONArray("friends");
            if (friendList == null) {
                failRaw("帮好友收集", "帮好友收集", "帮好友收集 · 好友列表查询",
                        "alipay.antdodo.rpc.h5.queryFriend", "MISSING_FRIEND_LIST",
                        "服务端没给好友列表", jo.toString(),
                        "本轮不帮抽，下轮再试", "查询好友列表与帮抽额度");
                return;
            }
            if (!sawLimit) {
                failRaw("帮好友收集", "帮好友收集", "帮好友收集 · 好友列表查询",
                        "alipay.antdodo.rpc.h5.queryFriend", "MISSING_COLLECT_LIMIT",
                        "服务端没给帮抽额度", jo.toString(),
                        "本轮不帮抽，下轮再试", "查询好友列表与帮抽额度");
                return;
            }
            if (count <= 0) {
                DodoLog.task("帮好友收集", Log.Bucket.SKIPPED, "今天帮抽次数用完了");
                return;
            }
            for (int i = 0; i < friendList.length() && count > 0; i++) {
                JSONObject friend = friendList.optJSONObject(i);
                if (friend == null) {
                    continue;
                }
                if (friend.optBoolean("dailyCollect", false)) {
                    continue;
                }
                String useId = friend.optString("userId", "");
                if (useId.isEmpty()) {
                    continue;
                }
                boolean isCollectToFriend = collectToFriendList.getValue().contains(useId);
                if (collectToFriendType.getValue() != CollectToFriendType.COLLECT) {
                    isCollectToFriend = !isCollectToFriend;
                }
                if (!isCollectToFriend) {
                    continue;
                }
                jo = new JSONObject(AntDodoRpcCall.collect(useId));
                String userName = UserIdMap.getMaskName(useId);
                if (DodoLog.resultCodeOk(jo)) {
                    JSONObject animal = jo.getJSONObject("data").optJSONObject("animal");
                    // 逐好友明细只进运行（只记脱敏名），收尾合并计数；卡是好友的，不记自己的收益
                    DodoLog.runtime("帮抽卡片[" + userName + "]" + getAnimalInfo(animal));
                    ok++;
                    count--;
                } else {
                    diagnoseIntermediate("帮好友收集 · 帮抽",
                            "alipay.antdodo.rpc.h5.collect", jo,
                            "这位好友本轮没帮抽成", "好友=" + userName);
                    failed++;
                }
            }
            if (ok + failed == 0) {
                DodoLog.task("帮好友收集", Log.Bucket.SKIPPED,
                        "没有可帮抽的好友（都已抽过或不在名单里）");
            } else {
                DodoLog.task("帮好友收集", aggregateBucket(ok, failed, 0),
                        tallyText("位好友", ok, failed, 0, 0));
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectHelpFriend err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (ok + failed == 0) {
                reportException("帮好友收集", t);
            } else {
                DodoLog.task("帮好友收集", Log.Bucket.FAILED,
                        tallyText("位好友", ok, failed, 0, 0)
                                + "；其后异常（" + t.getClass().getSimpleName() + "），剩余好友未确认");
            }
        }
    }

    private void generateBookMedal() {
        // 图鉴合成状态 合成 可以合成 不能合成
        // medalGenerationStatus: GENERATED CAN_GENERATE CAN_NOT_GENERATE

        // 卡片收集情况 完成 未完成
        // bookCollectedStatus: COMPLETED NOT_COMPLETED

        // 卡片收集进度
        // collectProgress 10/10 2/10
        int ok = 0;
        int failed = 0;
        try {
            boolean hasMore;
            int pageStart = 0;
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookList(9, pageStart));
                if (!DodoLog.resultCodeOk(jo)) {
                    // 查询键并进主任务：还没合成过就是本项失败，已合成的并进聚合
                    if (ok + failed == 0) {
                        fail("图鉴勋章", "图鉴勋章", "图鉴勋章 · 图鉴列表查询",
                                "alipay.antdodo.rpc.h5.queryBookList", jo,
                                "本轮不合成勋章，下轮再试", "查询图鉴列表");
                        return;
                    }
                    diagnoseIntermediate("图鉴勋章 · 图鉴列表查询",
                            "alipay.antdodo.rpc.h5.queryBookList", jo,
                            "图鉴列表没查全，本轮到此为止", "查询图鉴列表");
                    failed++;
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    jo = bookForUserList.getJSONObject(i);
                    MedalGenerationStatus medalGenerationStatus = MedalGenerationStatus.valueOf(jo.optString("medalGenerationStatus"));
                    if (medalGenerationStatus == MedalGenerationStatus.CAN_GENERATE) {
                        if (bookMedalOptions.getValue().contains("generateBookMedal")) {
                            JSONObject animalBookResult = jo.getJSONObject("animalBookResult");
                            String bookId = animalBookResult.getString("bookId");
                            String ecosystem = animalBookResult.getString("ecosystem");
                            jo = new JSONObject(AntDodoRpcCall.generateBookMedal(bookId));
                            if (!DodoLog.resultCodeOk(jo)) {
                                diagnoseIntermediate("图鉴勋章 · 合成勋章",
                                        "alipay.antdodo.rpc.h5.generateBookMedal", jo,
                                        "这本图鉴的勋章本轮没合成", "bookId=" + bookId);
                                failed++;
                                break;
                            }
                            // 逐本明细只进运行，收尾合并计数；勋章服务端确认才计收益
                            DodoLog.runtime("合成勋章[" + ecosystem + "]");
                            Log.addReward("图鉴勋章", 1);
                            ok++;
                        }
                    } else if (medalGenerationStatus == MedalGenerationStatus.CAN_NOT_GENERATE) {
                        if (bookMedalOptions.getValue().contains("collectHistoryAnimal") && Objects.equals("END", jo.optString("bookStatus")) && usePropList.getValue().contains("COLLECT_HISTORY_ANIMAL_7_DAYS") && useProp.getValue()) {
                            //if (Status.canVitalityExchangeBenefitToday("SK20230518000062", 1)) {
                            //AntForestV2.exchangeBenefit("SP20230518000022", "SK20230518000062", "神奇物种抽历史卡机会");
                            //}
                        }
                    }
                }
            } while (hasMore);
            if (ok + failed == 0) {
                DodoLog.task("图鉴勋章", Log.Bucket.SKIPPED,
                        bookMedalOptions.getValue().contains("generateBookMedal")
                                ? "没有集齐可合成勋章的图鉴" : "没勾选合成勋章");
            } else {
                DodoLog.task("合成勋章", aggregateBucket(ok, failed, 0),
                        tallyText("枚", ok, failed, 0, 0)
                                + (ok > 0 ? "，图鉴勋章 +" + ok : ""));
            }
        } catch (Throwable t) {
            Log.err(TAG, "generateBookMedal err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (ok + failed == 0) {
                reportException("图鉴勋章", t);
            } else {
                DodoLog.task("合成勋章", Log.Bucket.FAILED,
                        tallyText("枚", ok, failed, 0, 0)
                                + (ok > 0 ? "，图鉴勋章 +" + ok : "")
                                + "；其后异常（" + t.getClass().getSimpleName() + "），剩余图鉴未确认");
            }
        }
    }

    /**
     * 刮开待刮卡：先取首页确认 showSpeciesV2（未推送该功能的账号直接跳过），再遍历 curCollection 逐个处理。
     */
    private void scratchAnimalCard() {
        scratchOk = 0;
        scratchFail = 0;
        scratchEnergy = 0;
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!DodoLog.resultCodeOk(jo)) {
                fail("刮刮卡", "刮刮卡", "刮刮卡 · 首页查询",
                        "alipay.antdodo.rpc.h5.homePage", jo,
                        "本轮不刮卡，下轮再试", "查询待刮卡");
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            //showSpeciesV2=false表示账号未推送刮卡功能, 直接跳过兼容旧版
            if (data == null || !data.optBoolean("showSpeciesV2", false)) {
                DodoLog.task("刮刮卡", Log.Bucket.SKIPPED, "这个账号还没推送刮卡功能");
                return;
            }
            JSONArray curCollection = data.optJSONArray("curCollection");
            if (curCollection != null) {
                for (int i = 0; i < curCollection.length(); i++) {
                    JSONObject collection = curCollection.optJSONObject(i);
                    if (collection == null) {
                        continue;
                    }
                    reported += scratchNewCard(collection);
                }
            }
            if (reported == 0) {
                DodoLog.task("刮刮卡", Log.Bucket.SKIPPED, "没有待刮的卡");
            } else {
                // 逐卡明细只进运行，这里合并计数一次定论；能量服务端确认才计收益
                DodoLog.task("刮刮卡", aggregateBucket(scratchOk, scratchFail, 0),
                        tallyText("张", scratchOk, scratchFail, 0, 0)
                                + (scratchOk > 0 ? "，能量 +" + scratchEnergy + "g" : ""));
            }
        } catch (Throwable t) {
            Log.err(TAG, "scratchAnimalCard err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (scratchOk + scratchFail == 0) {
                reportException("刮刮卡", t);
            } else {
                DodoLog.task("刮刮卡", Log.Bucket.FAILED,
                        tallyText("张", scratchOk, scratchFail, 0, 0)
                                + (scratchOk > 0 ? "，能量 +" + scratchEnergy + "g" : "")
                                + "；其后异常（" + t.getClass().getSimpleName() + "），剩余卡未确认");
            }
        }
    }

    /**
     * 刮开单次获卡响应中待刮的新卡（每日抽卡 collect / 道具 consumeProp / 帮抽交换 exchange 返回体同构）：
     * 节点内含 animal 与 collectDetail.cardList[]，仅刮 scratchable=true 且 scratched=false 的卡。
     * 旧版账号响应无 scratchable 字段，optBoolean 默认 false，不会发起任何刮卡调用。
     */
    /** @return 本节点上报了几张卡（调用方据此判「没有待刮的卡」并聚合定论） */
    private int scratchNewCard(JSONObject cardData) {
        int reported = 0;
        try {
            if (cardData == null) {
                return 0;
            }
            JSONObject animal = cardData.optJSONObject("animal");
            JSONObject collectDetail = cardData.optJSONObject("collectDetail");
            JSONArray cardList = collectDetail == null ? null : collectDetail.optJSONArray("cardList");
            if (animal == null || cardList == null) {
                return 0;
            }
            String animalId = animal.optString("animalId");
            String bookId = animal.optString("bookId");
            for (int i = 0; i < cardList.length(); i++) {
                JSONObject card = cardList.optJSONObject(i);
                if (card == null || !card.optBoolean("scratchable", false) || card.optBoolean("scratched", false)) {
                    continue;
                }
                String cardInstanceId = card.optString("cardInstanceId");
                if (cardInstanceId.isEmpty()) {
                    continue;
                }
                JSONObject res = new JSONObject(AntDodoRpcCall.scratchCard(animalId, bookId, cardInstanceId));
                if (DodoLog.resultCodeOk(res)) {
                    JSONObject resData = res.optJSONObject("data");
                    int energyGram = resData == null ? 0 : resData.optInt("energyGram");
                    DodoLog.runtime("刮刮卡" + getAnimalInfo(animal) + "获得" + energyGram + "g能量");
                    Log.addReward("能量g", energyGram);
                    scratchOk++;
                    scratchEnergy += energyGram;
                    reported++;
                    TimeUtil.sleep(500L);
                } else {
                    diagnoseIntermediate("刮刮卡 · 刮卡",
                            "alipay.antdodo.rpc.h5.scratchCard", res,
                            "这张卡本轮没刮成", "animalId=" + animalId + "；bookId=" + bookId);
                    scratchFail++;
                    reported++;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "scratchNewCard err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                // 异常并进刮刮卡聚合失败，不再另拆「刮刮卡异常」计数
                scratchFail++;
                reported++;
            }
        }
        return reported;
    }

    private static String getAnimalInfo(JSONObject animal) {
        if (animal == null) {
            return "";
        }
        String ecosystem = animal.optString("ecosystem", "未知专辑");
        String name = animal.optString("name", "未知动物");
        String fantasticLevel = animal.optString("fantasticLevel", "Unknown");
        return "#[" + ecosystem + "]" + name + "[" + FantasticLevel.valueOf(fantasticLevel).nickName() + "]";
    }

    private void checkAnimalAndGiftToFriend(JSONObject animal) {
        // ✗顺手赠送旁路（每日抽卡/使用道具抽到神奇卡时触发）：弹窗轮一律抑制，
        // 选每日抽卡或使用道具不顺带赠送；仅非弹窗轮按赠送开关与时机配置跑，两者强制都不绕
        if (animal == null || !unlistedAllowed() || !giftToFriend.isRawOn()
                || useCollectTimingType.getValue() != TimingType.LAST_DAY) {
            return;
        }
        String targetUserId = getGiftToFriendTargetUserId();
        if (targetUserId == null) {
            return;
        }
        try {
            if (!FantasticLevel.MAGIC.name().equals(animal.getString("fantasticLevel"))) {
                return;
            }
            if ("SPECIAL".equals(animal.optString("quality"))) {
                DodoLog.runtime("赠送卡片[" + UserIdMap.getMaskName(targetUserId) + "]"
                        + getAnimalInfo(animal) + "为特典卡，跳过赠送");
                return;
            }
            String bookId = animal.getString("bookId");
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!DodoLog.resultCodeOk(jo)) {
                diagnoseIntermediate("赠送神奇卡 · 首页查询",
                        "alipay.antdodo.rpc.h5.homePage", jo,
                        "这张神奇卡本轮不顺手赠送", "bookId=" + bookId);
                instantGiftFail++;
                Log.reportTask("赠送神奇卡", aggregateBucket(instantGiftOk, instantGiftFail, 0));
                return;
            }
            jo = jo.getJSONObject("data").getJSONObject("animalBook");
            if (!bookId.equals(jo.getString("bookId"))) {
                return;
            }
            // 抽到神奇卡顺手赠送：算在当前配置项里，逐卡明细只进运行，聚合计数不拆键
            if (giftToFriend(animal, targetUserId)) {
                instantGiftOk++;
            } else {
                instantGiftFail++;
            }
            Log.reportTask("赠送神奇卡", aggregateBucket(instantGiftOk, instantGiftFail, 0));
        } catch (Throwable t) {
            Log.err(TAG, "checkAnimalAndGiftToFriend err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                instantGiftFail++;
                Log.reportTask("赠送神奇卡", aggregateBucket(instantGiftOk, instantGiftFail, 0));
            }
        }
    }

    /** 统计收集详情中特典卡(quality=SPECIAL)数量，旧版响应无cardList字段时返回0（照 gr 2.1.5） */
    private static int countSpecialCard(JSONObject collectDetail) {
        if (collectDetail == null) {
            return 0;
        }
        JSONArray cardList = collectDetail.optJSONArray("cardList");
        if (cardList == null) {
            return 0;
        }
        int specialCount = 0;
        for (int i = 0; i < cardList.length(); i++) {
            JSONObject card = cardList.optJSONObject(i);
            if (card != null && "SPECIAL".equals(card.optString("quality"))) {
                specialCount++;
            }
        }
        return specialCount;
    }

    private String getGiftToFriendTargetUserId() {
        Set<String> set = giftToFriendList.getValue();
        if (set.isEmpty()) {
            return null;
        }
        for (String userId : set) {
            if (UserIdMap.getCurrentUid() == null || Objects.equals(UserIdMap.getCurrentUid(), userId)) {
                continue;
            }
            return userId;
        }
        return null;
    }

    private void giftToFriend() {
        String targetUserId = getGiftToFriendTargetUserId();
        if (targetUserId == null) {
            DodoLog.task("赠送好友", Log.Bucket.SKIPPED, "没选要赠送的好友");
            return;
        }
        giftToFriend(targetUserId);
    }

    private void giftToFriend(String targetUserId) {
        giftOk = 0;
        giftFail = 0;
        int reported = 0;
        try {
            boolean hasMore;
            int pageStart = 0;
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookList(9, pageStart));
                if (!DodoLog.resultCodeOk(jo)) {
                    // 查询键并进主任务：还没赠送过就是本项失败，已赠送的并进聚合
                    if (giftOk + giftFail == 0) {
                        fail("赠送好友", "赠送好友", "赠送好友 · 图鉴列表查询",
                                "alipay.antdodo.rpc.h5.queryBookList", jo,
                                "本轮不赠送卡片，下轮再试", "查询图鉴列表");
                        return;
                    }
                    diagnoseIntermediate("赠送好友 · 图鉴列表查询",
                            "alipay.antdodo.rpc.h5.queryBookList", jo,
                            "图鉴列表没查全，本轮到此为止", "查询图鉴列表");
                    giftFail++;
                    reported++;
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    jo = bookForUserList.getJSONObject(i);
                    String collectProgress = jo.getString("collectProgress");
                    if (collectProgress.startsWith("0/") || !isQueryBookInfo(jo, 1)) {
                        continue;
                    }
                    String bookId = jo.getJSONObject("animalBookResult").getString("bookId");
                    reported += giftToFriend(bookId, targetUserId);
                }
            } while (hasMore);
            if (reported == 0) {
                DodoLog.task("赠送好友", Log.Bucket.SKIPPED, "没有符合条件的卡片可赠送");
            } else {
                // 逐卡明细只进运行，这里合并计数一次定论
                DodoLog.task("赠送好友", aggregateBucket(giftOk, giftFail, 0),
                        tallyText("张", giftOk, giftFail, 0, 0));
            }
        } catch (Throwable t) {
            Log.err(TAG, "giftToFriend err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (giftOk + giftFail == 0) {
                reportException("赠送好友", t);
            } else {
                DodoLog.task("赠送好友", Log.Bucket.FAILED,
                        tallyText("张", giftOk, giftFail, 0, 0)
                                + "；其后异常（" + t.getClass().getSimpleName() + "），剩余卡片未确认");
            }
        }
    }

    /** @return 这本图鉴上报了几张（查询失败算一条失败，并进赠送聚合） */
    private int giftToFriend(String bookId, String targetUserId) {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookInfo(bookId));
            if (!DodoLog.resultCodeOk(jo)) {
                diagnoseIntermediate("赠送好友 · 图鉴详情查询",
                        "alipay.antdodo.rpc.h5.queryBookInfo", jo,
                        "这本图鉴本轮不赠送", "bookId=" + bookId);
                giftFail++;
                return 1;
            }
            JSONArray animalForUserList = jo.getJSONObject("data").optJSONArray("animalForUserList");
            if (animalForUserList == null) {
                diagnoseIntermediateRaw("赠送好友 · 图鉴详情查询",
                        "alipay.antdodo.rpc.h5.queryBookInfo", "MISSING_ANIMAL_LIST",
                        "服务端没给图鉴动物列表", jo.toString(),
                        "这本图鉴本轮不赠送", "bookId=" + bookId);
                giftFail++;
                return 1;
            }
            int star = FantasticLevelType.stars[giftToFriendFantasticLevelType.getValue()];
            for (int i = 0; i < animalForUserList.length(); i++) {
                JSONObject animalForUser = animalForUserList.getJSONObject(i);
                if (animalForUser.optInt("star") < star) {
                    continue;
                }
                JSONObject collectDetail = animalForUser.getJSONObject("collectDetail");
                int count = collectDetail.optInt("count");
                if (count <= 0) {
                    continue;
                }
                JSONObject animal = animalForUser.getJSONObject("animal");
                // 特典卡不能赠送（照 gr 2.1.5）：从可赠数里扣掉，不拿它试赠挡住后面的卡
                int specialCount = countSpecialCard(collectDetail);
                if (specialCount > 0) {
                    DodoLog.runtime("赠送卡片[" + UserIdMap.getMaskName(targetUserId) + "]"
                            + getAnimalInfo(animal) + "含特典卡" + specialCount + "张，跳过赠送");
                    count = Math.max(0, count - specialCount);
                }
                for (int j = 0; j < count; j++) {
                    if (!giftToFriend(animal, targetUserId)) {
                        giftFail++;
                        return reported + 1;
                    }
                    giftOk++;
                    reported++;
                    TimeUtil.sleep(500L);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "giftToFriend err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                giftFail++;
                reported++;
            }
        }
        return reported;
    }

    private Boolean giftToFriend(JSONObject animal, String targetUserId) {
        try {
            String animalId = animal.getString("animalId");
            if (targetUserId.equals(UserIdMap.getCurrentUid())) {
                return false;
            }
            JSONObject jo = new JSONObject(AntDodoRpcCall.social(animalId, targetUserId));
            if (DodoLog.resultCodeOk(jo)) {
                // 逐卡明细只进运行，只记脱敏好友名
                DodoLog.runtime("赠送卡片[" + UserIdMap.getMaskName(targetUserId) + "]"
                        + getAnimalInfo(animal));
                return true;
            }
            diagnoseIntermediate("赠送卡片 · 赠送",
                    "alipay.antdodo.rpc.h5.social", jo,
                    "这张卡本轮没赠送成",
                    "好友=" + UserIdMap.getMaskName(targetUserId) + "；animalId=" + animalId);
        } catch (Throwable th) {
            Log.err(TAG, "giftToFriend err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return false;
    }

    public enum PropGroup {
        COLLECT_ANIMAL, COLLECT_HISTORY_ANIMAL, ADD_COLLECT_TO_FRIEND_LIMIT, UNIVERSAL_CARD;

        public final String[] nickNames = {"抽卡道具", "历史图鉴随机卡道具", "抽好友卡道具", "万能卡道具"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }

    public enum BookStatus {
        NOT_START, DOING, END;

        public final String[] nickNames = {"未开启", "进行中", "已结束"};

        public String nickName() {
            return nickNames[ordinal()];
        }

        public Boolean match(String status) {
            if (name().equals(NOT_START.name())) {
                return false;
            }
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum BookCollectedStatus {
        NOT_COMPLETED, COMPLETED;

        public Boolean match(String status) {
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum MedalGenerationStatus {
        CAN_NOT_GENERATE, CAN_GENERATE, GENERATED;

        public final String[] nickNames = {"收集中", "已集齐", "已合成"};

        public String nickName() {
            return nickNames[ordinal()];
        }

        public Boolean match(String status) {
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum FantasticLevel {
        COMMON, RARE, MAGIC;

        public final String[] nickNames = {"普通", "稀有", "神奇"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }

    public interface TimingType {
        int EVERY_DAY = 0;
        int LAST_DAY = 1;

        String[] nickNames = {"每天使用", "专辑最后一天"};
    }

    public interface CollectToFriendType {

        int NONE = 0;
        int COLLECT = 1;
        int NOT_COLLECT = 2;

        String[] nickNames = {"不帮抽", "帮抽已选好友", "帮抽未选好友"};

    }

    public interface BookStatusType {
        int ALL = 0;
        int END = 1;
        int DOING = 2;

        String[] nickNames = {"全部图鉴", "往期图鉴", "本期图鉴"};
        String[] types = {"ALL", "END", "DOING"};
    }

    public interface BookCollectedStatusType {
        int ALL = 0;
        int NOT_COMPLETED = 1;
        int COMPLETED = 2;

        String[] nickNames = {"全部状态", "未完成收集", "已完成收集"};
        String[] types = {"ALL", "NOT_COMPLETED", "COMPLETED"};
    }

    public interface MedalGenerationStatusType {
        int ALL = 0;
        int CAN_NOT_GENERATE = 1;
        int CAN_GENERATE = 2;
        int GENERATED = 3;

        String[] nickNames = {"全部类型", "未能合成", "可以合成", "已经合成"};
        String[] types = {"ALL", "CAN_NOT_GENERATE", "CAN_GENERATE", "GENERATED"};
    }

    public interface FantasticLevelType {
        int COMMON = 0;
        int RARE = 1;
        int MAGIC = 2;

        String[] nickNames = {"普通", "稀有", "神奇"};
        int[] stars = {1, 2, 3};
    }
}