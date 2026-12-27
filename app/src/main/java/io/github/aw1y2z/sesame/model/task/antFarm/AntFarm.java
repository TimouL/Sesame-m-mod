package io.github.aw1y2z.sesame.model.task.antFarm;

import android.os.Build;

import io.github.aw1y2z.sesame.entity.AlipayAntFarmDoFarmTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntFarmDrawMachineTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntKitchenTaskList;
import io.github.aw1y2z.sesame.entity.GameCenterMallItem;
import io.github.aw1y2z.sesame.model.task.antGame.GameTask;
import io.github.aw1y2z.sesame.model.task.antGame.LinkTaskAlternative;
import io.github.aw1y2z.sesame.util.idMap.AntFarmDoFarmTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.AntFarmDrawMachineTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.GameCenterMallItemMap;
import lombok.Getter;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.*;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.TokenConfig;
import io.github.aw1y2z.sesame.data.modelFieldExt.*;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.entity.CustomOption;
import io.github.aw1y2z.sesame.entity.FarmOrnaments;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.task.callapp.HandleTaskCall;
import io.github.aw1y2z.sesame.model.extensions.ExtensionsHandle;
import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.rpc.intervallimit.RpcIntervalLimit;
import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.FarmOrnamentsIdMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.*;
import java.util.concurrent.TimeUnit;

public class AntFarm extends ModelTask {
    private static final String TAG = AntFarm.class.getSimpleName();
    /** 家庭分享：当日累计"邀请全部失败"次数 */
    private static final String FLAG_FAMILY_SHARE_FAIL_COUNT = "antFarm::familyShareToFriends::failCount";
    /** 家庭分享：当日最多尝试几次，超过后当天不再重试（避免每轮任务都重发邀请请求） */
    private static final int MAX_FAMILY_SHARE_ATTEMPT = 3;
    /** 雇佣NPC：当天已处理过的 NPC 标记前缀（后接枚举名）；农场同时只有一只 NPC，按天标记避免每轮遣返重雇 */
    private static final String FLAG_HIRE_NPC_DONE = "antFarm::hireNpcDone::";

    /**
     * 喂鸡「使用美食」：当天被服务端判定"食谱未配置"的菜品标记前缀（后接 cuisineId）。
     * <p>这类菜是服务端没配喂鸡效果（厨房赛季菜上线初期常见），发了只会回 U05；
     * 按天记忆后不再重复发，第二天自动重试——服务端配好后无需改代码就能喂上。
     */
    private static final String FLAG_UNUSABLE_CUISINE = "antFarm::unusableCuisineV2::";

    /**
     * 公益捐蛋当日标记：当天已经捐过一次公益蛋。只归「每日捐蛋」自己用。
     * <p>持久化 key，**不能改名**。
     */
    private static final String FLAG_CHARITY_DONATION_DONE = "farm::donation";

    /**
     * S2 捐蛋「今日已捐成」标记：只归「爱心鸡结号 | 自动捐蛋」自己用。
     * <p>持久化 key，**不能改名**。
     */
    private static final String FLAG_COMPETITION_DONATED_TODAY = "antFarm::competitionDonatedToday";

    /**
     * S2 捐蛋「今日已尝试」标记：每天最多给 S2 发一次捐蛋请求。
     * <p>有了它，响应没判定成功时不会在后续每轮运行里重发（那种情况由公益兜底）。
     * <p>持久化 key，**不能改名**。
     */
    private static final String FLAG_COMPETITION_DONATE_TRIED = "antFarm::competitionDonateTried";

    /**
     * 小鸡乐园「刷任务」当日已试次数（整型计数，取代原先的整日跳过标记）。
     * <p>上报成功后支付宝侧是**异步**入账的，而回读只做一次且紧跟上报，很容易把已入账的
     * 读成旧值；原先凭这一眼就打「今日不再刷」，当天剩下的宝箱额度就全丢了。
     * <p>改为按次计数：用尽才当日不再试，次日标记随 status.json 跨天清空即恢复。
     */
    private static final String FLAG_GAME_DRAW_TASK_TRY = "antFarm::gameDrawTaskTry";

    /** 刷任务当日最多试几次：既容服务端异步落态，也避免每轮都重发一遍任务上报 */
    private static final int MAX_GAME_DRAW_TASK_TRY = 5;

    /**
     * 小鸡乐园开箱+刷任务的同轮连做上限：上报拿到的新额度要当场开掉，
     * 免得白等下一轮任务运行。正常由「当日额度已满」或「上报未推进」提前收手，
     * 此上限只防服务端恒回可开时停不下来。
     */
    private static final int MAX_GAME_DRAW_ROUND = 6;

    /** 小鸡乐园单次对局的轮次上限：防 remainingGameCount 恒回正值时每 2s 无限重刷 */
    private static final int MAX_GAME_ROUNDS = 20;

    /** 投喂被服务端拒绝的「饲料槽已满」结果码（按码判据，不认文案） */
    private static final String CODE_FEED_TROUGH_FULL = "331";
    /** 小鸡所在空间标识：家庭空间。睡觉/起床靠它区分走家庭接口还是个人小屋接口 */
    private static final String SPACE_TYPE_CHICK_FAMILY = "ChickFamily";

    private String ownerFarmId;
    private String ownerUserId;
    private String ownerGroupId;
    private Animal[] animals;
    private Animal ownerAnimal = new Animal();
    private int foodStock;
    private int foodStockLimit;
    private String rewardProductNum;
    private RewardFriend[] rewardList;
    private double benevolenceScore;
    private double harvestBenevolenceScore;
    private int unReceiveTaskAward = 0;
    /**
     * 本轮是否已被服务端限流（领奖返回 102）。
     * <p>命中后本轮不再继续领其余饲料任务：服务端对领奖的 102 是临时性的，
     * 一轮里连着刷 3 次只是白刷（每轮开头重置，见 {@link #run()}）。
     */
    private boolean farmTaskAwardBusy = false;
    /**
     * 本轮投喂时服务端回了「饲料槽已满」(结果码见 CODE_FEED_TROUGH_FULL)：本轮不再投喂；
     * 槽满后每 10 秒级的重试只是白打接口，每轮开头重置 (见 run())。
     */
    private boolean feedTroughFullThisRun = false;
    /**
     * 本轮领奖时服务端回了「饲料槽已满」（同 {@link #CODE_FEED_TROUGH_FULL}）：本轮不再领其余饲料任务。
     * <p>槽满与任务无关，继续领只会逐个被拒、刷出一串相同的错误（每轮开头重置，见 {@link #run()}）。
     */
    private boolean awardTroughFullThisRun = false;
    private boolean farmGameCompletedThisRun = false;
    /** 计数用：签到一轮会被任务列表调多次，只认第一次结论；道具用成过就别被后面的失败覆盖 */
    private boolean farmSignReported = false;
    private final java.util.Set<String> toolsReported = new java.util.HashSet<>();
    private final java.util.Set<String> toolsUsedOk = new java.util.HashSet<>();

    private void reportToolTask(ToolType toolType, Log.Bucket bucket) {
        if (bucket == Log.Bucket.SUCCESS) {
            toolsUsedOk.add(toolType.name());
        } else if (toolsUsedOk.contains(toolType.name())) {
            return;
        }
        toolsReported.add(toolType.name());
        Log.reportTask("使用道具::" + toolType.name(), bucket);
    }
    // 逐好友/逐只动作合并计数（2026-12-22 日志合规）：一类动作一个内部任务，
    // 逐人明细只进运行，专项一行汇总带人数；部分成功记完成并在行里写清失败数
    private final java.util.Map<String, int[]> mergedCounts = new java.util.HashMap<>();

    private void beginMerged(String key) {
        synchronized (mergedCounts) {
            mergedCounts.put(key, new int[3]);
        }
    }

    private void addMerged(String key, Log.Bucket bucket) {
        synchronized (mergedCounts) {
            int[] c = mergedCounts.computeIfAbsent(key, k -> new int[3]);
            c[bucket == Log.Bucket.SUCCESS ? 0 : bucket == Log.Bucket.FAILED ? 1 : 2]++;
        }
    }

    private void endMerged(String key, String display) {
        endMerged(key, display, "人");
    }

    private void endMerged(String key, String display, String unit) {
        int[] c;
        synchronized (mergedCounts) {
            c = mergedCounts.remove(key);
        }
        if (c == null || c[0] + c[1] + c[2] == 0) {
            return;
        }
        Log.Bucket bucket = c[0] > 0 && c[1] > 0 ? Log.Bucket.PARTIAL
                : c[0] > 0 ? Log.Bucket.SUCCESS
                : c[1] > 0 ? Log.Bucket.FAILED : Log.Bucket.SKIPPED;
        String detail = "成功" + c[0] + unit
                + (c[1] > 0 ? "、失败" + c[1] + unit : "")
                + (c[2] > 0 ? "、跳过" + c[2] + unit : "");
        FarmLog.task(key, display, bucket, detail);
    }

    private boolean skipGameAndCookThisRun = false;
    private double finalScore = 0d;
    private int foodInTrough = 0;

    private FarmTool[] farmTools;

    @Override
    public String getName() {
        return "庄园";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.FARM;
    }

    private BooleanModelField AutoAntFarmDoFarmTaskList;
    private SelectModelField AntFarmDoFarmTaskList;
    private StringModelField sleepTime;
    private IntegerModelField sleepMinutes;
    private BooleanModelField enableSleep;      // 小鸡睡觉开关
    private BooleanModelField feedAnimal;
    private BooleanModelField rewardFriend;
    private ChoiceModelField sendBackAnimalWay;
    private ChoiceModelField sendBackAnimalType;
    private SelectModelField sendBackAnimalList;
    private ChoiceModelField recallAnimalType;
    private BooleanModelField receiveFarmToolReward;
    private BooleanModelField recordFarmGame;
    private ListModelField.ListJoinCommaToStringModelField farmGameTime;
    private BooleanModelField gameCenterBuyMallItem;
    private SelectAndCountModelField gameCenterBuyMallItemList;
    private BooleanModelField kitchen;
    private BooleanModelField aiKitchen;                       // 小鸡大厨(AI 厨房)
    private BooleanModelField aiKitchenCook;                   // 小鸡大厨 | 自动做美食
    private IntegerModelField makeSnackReserveFood;
    private IntegerModelField earliestMakeSnackTime;
    private BooleanModelField enableLinkGameTask;
    private BooleanModelField farmFoodFullCustomEnabled;
    private IntegerModelField farmFoodFullMargin;
    private BooleanModelField aiKitchenFinishTask;             // 小鸡大厨 | 自动完成任务
    private BooleanModelField AutoAntKitchenTaskList;          // 小鸡大厨 | 自动黑名单
    private SelectModelField AntKitchenTaskList;               // 小鸡大厨 | 黑名单列表
    private BooleanModelField useSpecialFood;
    @Getter
    private IntegerModelField useSpecialFoodCountLimit;
    private BooleanModelField useNewEggTool;
    private BooleanModelField harvestProduce;
    private ChoiceModelField donationType;
    private IntegerModelField donationAmount;
    private BooleanModelField receiveFarmTaskAward;
    private BooleanModelField useAccelerateTool;
    private SelectModelField useAccelerateToolOptions;
    private BooleanModelField feedFriendAnimal;
    private SelectAndCountModelField feedFriendAnimalList;
    private ChoiceModelField notifyFriendType;
    private SelectModelField notifyFriendList;
    private BooleanModelField acceptGift;
    private SelectAndCountModelField visitFriendList;
    private BooleanModelField chickenDiary;
    private BooleanModelField drawMachine;
    private BooleanModelField AutoAntFarmDrawMachineTaskList;
    private SelectModelField AntFarmDrawMachineTaskList;
    private BooleanModelField IPexchangeBenefit;
    private BooleanModelField ornamentsDressUp;
    private SelectModelField ornamentsDressUpList;
    private IntegerModelField ornamentsDressUpDays;
    private BooleanModelField hireAnimalEnable;
    private ChoiceModelField hireAnimalType;
    private SelectModelField hireAnimalList;
    private SelectModelField hireNpcList;
    private BooleanModelField drawGameCenterAward;
    private BooleanModelField competition;                    // 爱心鸡结号(S2) | 开启
    private BooleanModelField competitionReceiveTask;          // 爱心鸡结号 | 领取奖励
    private BooleanModelField competitionDonate;               // 爱心鸡结号 | 自动捐蛋
    private BooleanModelField competitionStealRank;            // 爱心鸡结号 | 偷榜
    private IntegerModelField competitionStealMinutes;         // 爱心鸡结号 | 偷榜提前分钟数
    private IntegerModelField competitionStealLimit;           // 爱心鸡结号 | 偷榜捐献上限
    private IntegerModelField competitionDonateAmount;         // 爱心鸡结号 | 自动捐蛋数量
    private BooleanModelField useBigEaterTool;
    //private ChoiceModelField getFeedType;
    private SelectModelField getFeedList;
    private BooleanModelField family;
    private SelectModelField familyOptions;
    private SelectModelField notInviteList; // 新增：不邀请列表
    private BooleanModelField buyFurniture; // XR 220012 购买家具

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(receiveFarmTaskAward = new BooleanModelField("receiveFarmTaskAward", "饲料任务及奖励", false).execBypass().setDescription("饲料任务及奖励"));
        modelFields.addField(farmFoodFullCustomEnabled = new BooleanModelField("farmFoodFullCustomEnabled", "满饲料判定 | 自定义阈值", false).setDescription("开后按下面余量判满；关时余量固定90g"));
        modelFields.addField(farmFoodFullMargin = new IntegerModelField("farmFoodFullMargin", "满饲料判定 | 余量(g，0=不限制)", 90, 0, 1800).setDependsOn("farmFoodFullCustomEnabled").setDescription("库存离上限不足此余量即算满"));
        modelFields.addField(AutoAntFarmDoFarmTaskList = new BooleanModelField("AutoAntFarmDoFarmTaskList", "庄园饲料 | 自动黑名单", true).setDependsOn("receiveFarmTaskAward"));
        modelFields.addField(AntFarmDoFarmTaskList = new SelectModelField("AntFarmDoFarmTaskList", "庄园饲料 | 黑名单列表", new LinkedHashSet<>(), AlipayAntFarmDoFarmTaskList::getList).setDependsOn("AutoAntFarmDoFarmTaskList"));
        modelFields.addField(useNewEggTool = new BooleanModelField("useNewEggTool", "新蛋卡 | 使用", false).execRequireSwitch().setDescription("使用新蛋卡"));
        modelFields.addField(useAccelerateTool = new BooleanModelField("useAccelerateTool", "加速卡 | 使用", false).execRequireSwitch().setDescription("使用加速卡"));
        modelFields.addField(useAccelerateToolOptions = new SelectModelField("useAccelerateToolOptions", "加速卡 | 选项", new LinkedHashSet<>(), CustomOption::getUseAccelerateToolOptions).setDependsOn("useAccelerateTool"));
        modelFields.addField(useBigEaterTool = new BooleanModelField("useBigEaterTool", "加饭卡 | 使用", false).execRequireSwitch().setDescription("使用加饭卡"));
        modelFields.addField(useSpecialFood = new BooleanModelField("useSpecialFood", "特殊食品 | 使用", false).execRequireSwitch().setDescription("使用特殊食品"));
        modelFields.addField(useSpecialFoodCountLimit = new IntegerModelField("useSpecialFoodCountLimit", "特殊食品 | " + "使用上限(无限:0)", 0).setDependsOn("useSpecialFood"));
        modelFields.addField(rewardFriend = new BooleanModelField("rewardFriend", "打赏好友", false).execRequireSwitch().setDescription("打赏好友"));
        modelFields.addField(recallAnimalType = new ChoiceModelField("recallAnimalType", "召回小鸡", RecallAnimalType.ALWAYS, RecallAnimalType.nickNames).execBypass());
        modelFields.addField(feedAnimal = new BooleanModelField("feedAnimal", "投喂小鸡", false).execRequireSwitch().setDescription("投喂小鸡"));
        modelFields.addField(feedFriendAnimal = new BooleanModelField("feedFriendAnimal", "帮喂小鸡 | 开启", true).execRequireSwitch().setDescription("帮好友喂小鸡"));
        modelFields.addField(feedFriendAnimalList = new SelectAndCountModelField("feedFriendAnimalList", "帮喂小鸡 | " + "好友列表", new LinkedHashMap<>(), AlipayUser::getList, "请填写帮喂次数(每日)", 1, 100).setDependsOn("feedFriendAnimal"));
        modelFields.addField(hireAnimalEnable = new BooleanModelField("hireAnimal", "雇佣小鸡 | 开关", false).execRequireSwitch().setDescription("雇佣小鸡"));
        modelFields.addField(hireAnimalType = new ChoiceModelField("hireAnimalType", "雇佣小鸡 | 动作", HireAnimalType.NONE, HireAnimalType.nickNames).setDependsOn("hireAnimal"));
        modelFields.addField(hireAnimalList = new SelectModelField("hireAnimalList", "雇佣小鸡 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("hireAnimalType"));
        modelFields.addField(hireNpcList = new SelectModelField("hireNpcList", "雇佣小鸡 | NPC选项", new LinkedHashSet<>(), CustomOption::getAntFarmHireNpcOptions).setDependsOn("hireAnimal"));
        modelFields.addField(sendBackAnimalWay = new ChoiceModelField("sendBackAnimalWay", "遣返小鸡 | 方式", SendBackAnimalWay.NORMAL, SendBackAnimalWay.nickNames));
        modelFields.addField(sendBackAnimalType = new ChoiceModelField("sendBackAnimalType", "遣返小鸡 | 动作", SendBackAnimalType.NONE, SendBackAnimalType.nickNames).execBypass());
        modelFields.addField(sendBackAnimalList = new SelectModelField("sendFriendList", "遣返小鸡 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("sendBackAnimalType"));
        modelFields.addField(notifyFriendType = new ChoiceModelField("notifyFriendType", "通知赶鸡 | 动作", NotifyFriendType.NONE, NotifyFriendType.nickNames).execBypass());
        modelFields.addField(notifyFriendList = new SelectModelField("notifyFriendList", "通知赶鸡 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("notifyFriendType"));
        modelFields.addField(ornamentsDressUp = new BooleanModelField("ornamentsDressUp", "装扮焕新 | 开启", false).execBypass().setDescription("装扮焕新"));
        modelFields.addField(ornamentsDressUpList = new SelectModelField("ornamentsDressUpList", "装扮焕新 | 套装列表", new LinkedHashSet<>(), FarmOrnaments::getList).setDependsOn("ornamentsDressUp"));
        modelFields.addField(ornamentsDressUpDays = new IntegerModelField("ornamentsDressUpDays", "装扮焕新 | 焕新频率(天)", 7, 1, 30).setDependsOn("ornamentsDressUp"));
        modelFields.addField(drawMachine = new BooleanModelField("drawMachine", "装扮抽抽乐", false).execBypass().setDescription("装扮抽抽乐"));
        modelFields.addField(AutoAntFarmDrawMachineTaskList = new BooleanModelField("AutoAntFarmDrawMachineTaskList", "抽抽乐 | 自动黑名单", true).setDependsOn("drawMachine"));
        modelFields.addField(AntFarmDrawMachineTaskList = new SelectModelField("AntFarmDrawMachineTaskList", "抽抽乐 | 黑名单列表", new LinkedHashSet<>(), AlipayAntFarmDrawMachineTaskList::getList).setDependsOn("AutoAntFarmDrawMachineTaskList"));
        modelFields.addField(IPexchangeBenefit = new BooleanModelField("IPexchangeBenefit", "抽抽乐兑换 | 开启", false).execNotListed());
        modelFields.addField(donationType = new ChoiceModelField("donationType", "每日捐蛋 | 方式", DonationType.ZERO, DonationType.nickNames).execRequireSwitch());
        modelFields.addField(donationAmount = new IntegerModelField("donationAmount", "每日捐蛋 | 倍数(每项)", 1).setDependsOn("donationType"));
        modelFields.addField(competition = new BooleanModelField("competition", "爱心鸡结号 | 开启", false));
        modelFields.addField(competitionReceiveTask = new BooleanModelField("competitionReceiveTask", "爱心鸡结号 | 领取奖励", false).execBypass().setDescription("爱心鸡结号领取奖励").setDependsOn("competition"));
        modelFields.addField(competitionDonate = new BooleanModelField("competitionDonate", "爱心鸡结号 | 自动捐蛋", false).execRequireSwitch().setDescription("捐蛋参加爱心鸡结号").setDependsOn("competition"));
        modelFields.addField(competitionDonateAmount = new IntegerModelField("competitionDonateAmount", "爱心鸡结号 | 自动捐蛋数量", 5, 0, 1000).setDependsOn("competitionDonate"));
        modelFields.addField(competitionStealRank = new BooleanModelField("competitionStealRank", "爱心鸡结号 | 偷榜", false).execRequireSwitch().setDescription("爱心鸡结号偷榜").setDependsOn("competition"));
        modelFields.addField(competitionStealMinutes = new IntegerModelField("competitionStealMinutes", "爱心鸡结号 | 偷榜提前分钟数", 30, 0, 240).setDependsOn("competitionStealRank"));
        modelFields.addField(competitionStealLimit = new IntegerModelField("competitionStealLimit", "爱心鸡结号 | 偷榜捐献上限(0不限)", 0, 0, 1000).setDependsOn("competitionStealRank"));
        modelFields.addField(family = new BooleanModelField("family", "亲密家庭 | 开启", false).execBypass().setDescription("亲密家庭"));
        modelFields.addField(familyOptions = new SelectModelField("familyOptions", "亲密家庭 | 选项", new LinkedHashSet<>(), CustomOption::getAntFarmFamilyOptions).setDependsOn("family"));
        modelFields.addField(notInviteList = new SelectModelField("notInviteList", "亲密家庭 | 不邀请列表", new LinkedHashSet<>(), AlipayUser::getList).execNotListed().setDependsOn("family"));
        // XR 原配置（action 220012，庄园>家庭）：独立开关，标题/小字/默认开照 XR 原样
        modelFields.addField(buyFurniture = new BooleanModelField("buyFurniture", "购买家具", true).execNotListed().setDependsOn("family").setDescription("自动购买装修家具，每周检查一次，直到没有装修金为止"));
        modelFields.addField(enableSleep = new BooleanModelField("enableSleep", "小鸡睡觉 | 允许睡觉", false).execBypass().setDescription("小鸡睡觉允许睡觉"));
        modelFields.addField(sleepTime = new StringModelField("sleepTime", "小鸡睡觉 | 时间", "2001").setDependsOn("enableSleep"));
        modelFields.addField(sleepMinutes = new IntegerModelField("sleepMinutes", "小鸡睡觉 | 时长(分钟)", 10 * 59, 1, 10 * 60).setDependsOn("enableSleep"));
        modelFields.addField(recordFarmGame = new BooleanModelField("recordFarmGame", "小鸡乐园 | 游戏改分(星星球、登山赛、飞行赛、揍小鸡)", false).execBypass().setDescription("小鸡乐园游戏改分(星星球、登山赛、飞行赛、揍小鸡)"));
        modelFields.addField(enableLinkGameTask = new BooleanModelField("enableLinkGameTask", "小鸡乐园 | 三毛/跳转任务增强(GR)", true).setDescription("饲料任务里的游戏跳转任务走替代申报，默认开"));
        List<String> farmGameTimeList = new ArrayList<>();
        farmGameTimeList.add("2200-2400");
        modelFields.addField(farmGameTime = new ListModelField.ListJoinCommaToStringModelField("farmGameTime", "小鸡乐园 " + "| 游戏时间(范围)", farmGameTimeList).setDependsOn("recordFarmGame"));
        modelFields.addField(drawGameCenterAward = new BooleanModelField("drawGameCenterAward", "小鸡乐园 | 游戏宝箱", false).execBypass().setDescription("小鸡乐园游戏宝箱"));
        modelFields.addField(gameCenterBuyMallItem = new BooleanModelField("gameCenterBuyMallItem", "小鸡乐园 | 乐园集市", false).execNotListed());
        // 兑奖次数下限设为 1：勾选即至少兑奖 1 次，避免默认 0 导致勾选不生效
        modelFields.addField(gameCenterBuyMallItemList = new SelectAndCountModelField("gameCenterBuyMallItemList", "小鸡乐园 | 兑奖", new LinkedHashMap<>(), GameCenterMallItem::getList, "请填写兑奖次数(每日)", 1, 100).execNotListed().setDependsOn("gameCenterBuyMallItem"));
        modelFields.addField(kitchen = new BooleanModelField("kitchen", "小鸡厨房", false).execRequireSwitch().setDescription("小鸡厨房"));
        modelFields.addField(aiKitchen = new BooleanModelField("aiKitchen", "小鸡大厨", false));
        modelFields.addField(aiKitchenCook = new BooleanModelField("aiKitchenCook", "小鸡大厨 | 自动做美食", false).execRequireSwitch().setDescription("小鸡大厨自动做美食")
                .setDependsOn("aiKitchen"));
        modelFields.addField(makeSnackReserveFood = new IntegerModelField("makeSnackReserveFood", "做面包剩余饲料数(g)", 900, 0, 1800).setDependsOn("aiKitchenCook").setDescription("超出保留值的饲料做面包，≥1710关闭做面包"));
        modelFields.addField(earliestMakeSnackTime = new IntegerModelField("earliestMakeSnackTime", "做面包 | 最早制作时间(24小时制)", 7, 0, 23).setDependsOn("aiKitchenCook").setDescription("到点后才做面包"));
        // 只申报浏览/签到类任务，充值、游戏、社交类不会自动做
        modelFields.addField(aiKitchenFinishTask = new BooleanModelField("aiKitchenFinishTask", "小鸡大厨 | 自动完成任务", true).execBypass().setDescription("小鸡大厨自动完成任务")
                .setDependsOn("aiKitchen"));
        modelFields.addField(AutoAntKitchenTaskList = new BooleanModelField("AutoAntKitchenTaskList", "小鸡大厨 | 自动黑名单", true).setDependsOn("aiKitchen"));
        modelFields.addField(AntKitchenTaskList = new SelectModelField("AntKitchenTaskList", "小鸡大厨 | 黑名单列表", new LinkedHashSet<>(), AlipayAntKitchenTaskList::getList).setDependsOn("AutoAntKitchenTaskList"));
        modelFields.addField(chickenDiary = new BooleanModelField("chickenDiary", "小鸡日记", false).execBypass().setDescription("小鸡日记"));
        modelFields.addField(harvestProduce = new BooleanModelField("harvestProduce", "收取爱心鸡蛋", false).execBypass().setDescription("收取爱心鸡蛋"));
        modelFields.addField(receiveFarmToolReward = new BooleanModelField("receiveFarmToolReward", "收取道具奖励", false).execBypass().setDescription("收取道具奖励"));
        //modelFields.addField(getFeedType = new ChoiceModelField("getFeedType", "一起拿饲料 | 动作", GetFeedType.NONE, GetFeedType.nickNames));
        //modelFields.addField(getFeedList = new SelectModelField("getFeedList", "一起拿饲料 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList));
        modelFields.addField(acceptGift = new BooleanModelField("acceptGift", "收麦子", false).execBypass().setDescription("收麦子"));
        modelFields.addField(visitFriendList = new SelectAndCountModelField("visitFriendList", "送麦子 | 好友列表", new LinkedHashMap<>(), AlipayUser::getList, "请填写赠送次数(每日)", 1, 100).execRequireSwitch());
        return modelFields;
    }

    @Override
    public void boot(ClassLoader classLoader) {
        super.boot(classLoader);
        RpcIntervalLimit.addIntervalLimit("com.alipay.antfarm.enterFarm", 2000);
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            FarmLog.runtime("任务暂停⏸️蚂蚁庄园:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            farmTaskAwardBusy = false;
            feedTroughFullThisRun = false;
            awardTroughFullThisRun = false;
            farmGameCompletedThisRun = false;
            skipGameAndCookThisRun = false;
            farmSignReported = false;
            toolsReported.clear();
            toolsUsedOk.clear();
            if (enterFarm() == null) {
                return;
            }

            //初始任务列表（只为饲料/抽抽乐任务服务：弹窗轮没选这两项就不顺带同步/改黑名单，
            // 也不打当日标记，留给选了的那轮或定时轮；定时轮两项都算选中，行为不变）
            if ((unitSelected(receiveFarmTaskAward) || unitSelected(drawMachine))
                    && !Status.hasFlagToday("BlackList::initAntFarm")) {
                initAntFarmTaskListMap(
                        unitSelected(receiveFarmTaskAward) && AutoAntFarmDoFarmTaskList.getValue(),
                        unitSelected(drawMachine) && AutoAntFarmDrawMachineTaskList.getValue(),
                        unitSelected(drawMachine) && switchOn(drawMachine));
                Status.flagToday("BlackList::initAntFarm");
            }

            // 顺序1/3：先领饲料补满，再满料改分，最后消耗做面包（Lovesky编排）
            // 开关关着不包配置项（原写法无条件包，关着每轮都留一条未上报）
            if (unitSelected(receiveFarmTaskAward) && switchOn(receiveFarmTaskAward)) {
                Log.configItem("饲料任务及奖励", "receiveFarmTaskAward", this::processFeedTaskLists);
            }
            // 改分没选时不设 skipGameAndCookThisRun：只选做面包不该被没选的改分挡住
            if (unitSelected(recordFarmGame) && switchOn(recordFarmGame) && !isFoodStockFull()) {
                FarmLog.runtime("饲料未满[" + foodStock + "/" + foodStockLimit + "g]，本轮跳过改分与做面包");
                Log.configItemSkipped("游戏改分", "recordFarmGame",
                        "饲料未满[" + foodStock + "/" + foodStockLimit + "g]，改分要满料才划算");
                skipGameAndCookThisRun = true;
            }
            if (unitSelected(recordFarmGame) && switchOn(recordFarmGame) && !skipGameAndCookThisRun) {
                if (!ensureFarmGameCompletedBeforeConsume()) {
                    skipGameAndCookThisRun = true;
                }
            }

            if (unitSelected(rewardFriend) && rewardFriend.isRawOn()) {
                Log.configItem("庄园奖励好友", "rewardFriend", this::rewardFriend);
            } else if (popupRound() && unitSelected(rewardFriend)) {
                Log.configItemSkipped("打赏好友", "rewardFriend", "需先开开关：打赏好友");
            }

            if (unitSelected(sendBackAnimalType)
                    && sendBackAnimalType.getValue() != SendBackAnimalType.NONE) {
                Log.configItem("送回小鸡", "sendBackAnimalType", this::sendBackAnimal);
            } else if (popupRound() && unitSelected(sendBackAnimalType)) {
                // 遣返动作是模式配置（只遣返名单内/名单外），强制不替用户选模式
                Log.configItemSkipped("遣返小鸡", "sendBackAnimalType",
                        "遣返动作没选，需先在配置里选动作");
            }

            if (!AnimalInteractStatus.HOME.name().equals(ownerAnimal.animalInteractStatus)) {
                if ("ORCHARD".equals(ownerAnimal.locationType)) {
                    FarmLog.runtime("庄园通知📣[你家的小鸡给拉去除草了！]");
                    // 弹窗轮没选召回：只报状态，不顺带召回
                    if (unitSelected(recallAnimalType)) {
                        Log.configItem("召回小鸡", "recallAnimalType", () -> {
                            try {
                                JSONObject joRecallAnimal = new JSONObject(AntFarmRpcCall.orchardRecallAnimal(ownerAnimal.animalId, ownerAnimal.currentFarmMasterUserId));
                                if (!FarmLog.memoOk(joRecallAnimal)) {
                                    FarmLog.fail("召回小鸡", "召回小鸡", "召回小鸡 · 果园召回",
                                            "orchardRecallAnimal", joRecallAnimal, "本轮不召回",
                                            FarmLog.expectedBusiness(joRecallAnimal), "阶段=果园召回");
                                    return;
                                }
                                int manureCount = joRecallAnimal.optInt("manureCount", 0);
                                FarmLog.result("召回小鸡📣收获[" + manureCount + "g肥料]");
                                Log.reportTask("召回小鸡", true);
                                Log.addReward("肥料g", manureCount);
                            } catch (Throwable t) {
                                Log.reportTask("召回小鸡", false);
                                Log.err(TAG, "orchardRecallAnimal err:", t);
                            }
                        });
                    }
                } else {
                    syncAnimalStatusAtOtherFarm(ownerAnimal.currentFarmId);
                    boolean guest = false;
                    // 服务端可能下发枚举外的新状态：安全解析，未知值只记一条日志，不能让整轮任务（含后面的喂食）被异常带走
                    SubAnimalType subAnimalType = null;
                    try {
                        subAnimalType = SubAnimalType.valueOf(ownerAnimal.subAnimalType);
                    } catch (Throwable ignored) {
                    }
                    if (subAnimalType == null) {
                        FarmLog.runtime("小鸡不在庄园" + " " + ownerAnimal.subAnimalType);
                    } else {
                        switch (subAnimalType) {
                            case GUEST:
                                guest = true;
                                FarmLog.runtime("小鸡到好友家去做客了");
                                break;
                            case NORMAL:
                                FarmLog.runtime("小鸡太饿，离家出走了");
                                break;
                            case PIRATE:
                                FarmLog.runtime("小鸡外出探险了");
                                break;
                            case WORK:
                                FarmLog.runtime("小鸡出去工作啦");
                                break;
                        }
                    }

                    boolean hungry = false;
                    String userName = UserIdMap.getMaskName(AntFarmRpcCall.farmId2UserId(ownerAnimal.currentFarmId));
                    AnimalFeedStatus feedStatus = null;
                    try {
                        feedStatus = AnimalFeedStatus.valueOf(ownerAnimal.animalFeedStatus);
                    } catch (Throwable ignored) {
                    }
                    if (feedStatus == AnimalFeedStatus.HUNGRY) {
                        hungry = true;
                        FarmLog.runtime("小鸡在[" + userName + "]的庄园里挨饿");
                    } else if (feedStatus == AnimalFeedStatus.EATING) {
                        FarmLog.runtime("小鸡在[" + userName + "]的庄园里吃得津津有味");
                    } else if (feedStatus == null) {
                        FarmLog.runtime("小鸡状态未知" + " " + ownerAnimal.animalFeedStatus);
                    }

                    boolean recall = false;
                    switch ((int) recallAnimalType.getValue()) {
                        case RecallAnimalType.ALWAYS:
                            recall = true;
                            break;
                        case RecallAnimalType.WHEN_THIEF:
                            recall = !guest;
                            break;
                        case RecallAnimalType.WHEN_HUNGRY:
                            recall = hungry;
                            break;
                    }
                    if (recall && unitSelected(recallAnimalType)) {
                        Log.configItem("召回小鸡", "recallAnimalType", () -> {
                            recallAnimal(ownerAnimal.animalId, ownerAnimal.currentFarmId, ownerFarmId, userName);
                            if (Log.currentScopeEmpty()) {
                                // 召回没成功，已排 10 秒后重试
                                Log.reportTask("召回小鸡", Log.Bucket.PENDING);
                            }
                        });
                        syncAnimalStatus(ownerFarmId);
                        // 召回是异步生效的：立刻 sync 可能还读到"在别家"，隔几秒补一次，免得本轮漏喂
                        if (!AnimalInteractStatus.HOME.name().equals(ownerAnimal.animalInteractStatus)) {
                            TimeUtil.sleep(3000);
                            syncAnimalStatus(ownerFarmId);
                        }
                    } else if (popupRound() && unitSelected(recallAnimalType)) {
                        // 召回时机是模式配置（始终/偷吃/饥饿/暂不），强制不替用户改模式
                        Log.configItemSkipped("召回小鸡", "recallAnimalType",
                                "当前召回模式下不召回，需先在配置里改召回方式");
                    }
                }
            }

            if (unitSelected(receiveFarmToolReward) && switchOn(receiveFarmToolReward)) {
                Log.configItem("收取道具奖励", "receiveFarmToolReward", () -> {
                    listFarmTool();
                    receiveToolTaskReward();
                });
            }

            // 乐园集市兑奖整项不列：弹窗轮任何选择都不触发（含乐园限定任务那段，
            // 它在抽抽乐入口下另有路），仅定时轮按原开关跑
            if (unlistedAllowed() && gameCenterBuyMallItem.isRawOn()) {
                gameCenterBuyMallItem();
            }

            if (unitSelected(kitchen) && kitchen.isRawOn()) {
                Log.configItem("小鸡厨房", "kitchen", () -> {
                    collectDailyFoodMaterial(ownerUserId);
                    collectDailyLimitedFoodMaterial();
                    // 新增：判断小鸡是否在睡觉，如果在睡觉则跳过厨房操作
                    if (AnimalFeedStatus.SLEEPY.name().equals(ownerAnimal.animalFeedStatus)) {
                        FarmLog.runtime("小鸡正在睡觉🛌，跳过小鸡厨房👨🏻‍🍳制作");
                        Log.reportTask("厨房制作", Log.Bucket.SKIPPED);
                    } else {
                        cook(ownerUserId);
                    }
                });
            } else if (popupRound() && unitSelected(kitchen)) {
                Log.configItemSkipped("小鸡厨房", "kitchen", "需先开开关：小鸡厨房");
            }

            // 小鸡大厨（AI 厨房）：与上面的小鸡厨房是两套独立玩法，逻辑在 AntKitchen。
            // 领奖/申报/做美食/后面的做面包共用这一项（做面包是同 code 的第二段）：
            // 申报键与领奖键同键转移的前提就是别拆作用域，拆了同一任务会数成两个。
            // 大厨任务✓与做美食△分开门控：选任务不顺带做美食，选做美食不顺带领任务奖。
            // 任务强制绕父开关（小鸡大厨）与自动完成任务开关；做美食父子开关都不绕。
            boolean aiTaskRun = unitSelected(aiKitchenFinishTask)
                    && switchOn(aiKitchen, "aiKitchenFinishTask");
            boolean aiCookRun = unitSelected(aiKitchenCook)
                    && aiKitchen.isRawOn() && aiKitchenCook.isRawOn();
            if (aiTaskRun || aiCookRun) {
                Log.configItem("小鸡大厨", "aiKitchen", () ->
                        AntKitchen.execute(aiCookRun,
                                aiTaskRun && switchOn(aiKitchenFinishTask), aiTaskRun,
                                AntKitchenTaskList.getValue(), AutoAntKitchenTaskList.getValue()));
            } else if (popupRound() && (unitSelected(aiKitchenFinishTask)
                    || unitSelected(aiKitchenCook))) {
                Log.configItemSkipped("小鸡大厨", "aiKitchen",
                        unitSelected(aiKitchenCook) && !unitSelected(aiKitchenFinishTask)
                                ? "需先开开关：小鸡大厨和自动做美食都要开"
                                : "需先开开关：小鸡大厨");
            }

            if (unitSelected(chickenDiary) && switchOn(chickenDiary)) {
                Log.configItem("小鸡日记", "chickenDiary", () -> {
                    queryChickenDiary("");
                    queryChickenDiaryList();
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("小鸡日记贴贴", Log.Bucket.SKIPPED);
                    }
                });
            }

            if (unitSelected(useNewEggTool) && useNewEggTool.isRawOn()) {
                Log.configItem("新蛋卡", "useNewEggTool", () -> {
                    useFarmTool(ownerFarmId, ToolType.NEWEGGTOOL);
                    syncAnimalStatus(ownerFarmId);
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("使用道具::NEWEGGTOOL", Log.Bucket.SKIPPED);
                    }
                });
            } else if (popupRound() && unitSelected(useNewEggTool)) {
                Log.configItemSkipped("新蛋卡", "useNewEggTool", "需先开开关：新蛋卡 | 使用");
            }

            if (unitSelected(harvestProduce) && switchOn(harvestProduce)) {
                if (benevolenceScore >= 1) {
                    FarmLog.runtime("有可收取的爱心鸡蛋");
                    Log.configItem("收取爱心鸡蛋", "harvestProduce", () -> harvestProduce(ownerFarmId));
                } else {
                    Log.configItemSkipped("收取爱心鸡蛋", "harvestProduce", "爱心值不足1颗");
                }
            }

            // 捐蛋每天一次，S2 优先：competition() 返回 true 表示"今天的捐蛋已由 S2 完成"（或今天已捐过），
            // 此时不再做公益；返回 false 表示 S2 没捐成（无活动/未开自动捐蛋/没蛋/取不到项目/请求失败），
            // 回退公益捐蛋，保证这一天至少捐出一次。
            // 爱心鸡结号的领奖励/自动捐蛋/偷榜排期都挂在总开关这一项下（子开关关着不跑不记，
            // 偷榜真跑在子任务里、单独包一项转轮外汇总）；公益捐蛋有自己的方式开关，单独一项
            boolean s2Donated = false;
            // 领奖✓/捐蛋△/偷榜△分开门控：只选每日捐蛋不顺带 S2，只选领奖不顺带捐蛋回退。
            // 领奖强制绕父开关；捐蛋/偷榜父子开关都不绕。定时轮三项都算选中，入口照旧。
            boolean competitionEntry = switchOn(competition, "competitionReceiveTask")
                    && (unitSelected(competitionReceiveTask)
                    || unitSelected(competitionDonate) || unitSelected(competitionStealRank));
            if (competitionEntry) {
                boolean[] s2 = {false};
                Log.configItem("爱心鸡结号", "competition", () -> s2[0] = competition());
                s2Donated = s2[0];
            } else if (popupRound() && (unitSelected(competitionDonate)
                    || unitSelected(competitionStealRank))) {
                Log.configItemSkipped("爱心鸡结号", "competition",
                        "需先开开关：爱心鸡结号 | 开启");
            }
            if (!s2Donated && unitSelected(donationType)
                    && donationType.getValue() != DonationType.ZERO) {
                Log.configItem("每日捐蛋", "donationType", this::donation);
            } else if (!s2Donated && popupRound() && unitSelected(donationType)) {
                Log.configItemSkipped("每日捐蛋", "donationType",
                        "捐蛋方式没选，需先在配置里选方式");
            }

            // 饲料任务已在run开头处理
            if (AnimalInteractStatus.HOME.name().equals(ownerAnimal.animalInteractStatus)) {
                if (AnimalFeedStatus.HUNGRY.name().equals(ownerAnimal.animalFeedStatus)) {
                    FarmLog.runtime("小鸡在挨饿");
                    if (unitSelected(feedAnimal) && feedAnimal.isRawOn()) {
                        Log.configItem("投喂小鸡", "feedAnimal", () -> feedAnimal(ownerFarmId));
                    } else if (popupRound() && unitSelected(feedAnimal)) {
                        Log.configItemSkipped("投喂小鸡", "feedAnimal", "需先开开关：投喂小鸡");
                    }
                } else if (AnimalFeedStatus.EATING.name().equals(ownerAnimal.animalFeedStatus)) {
                    if (unitSelected(useAccelerateTool) && useAccelerateTool.isRawOn()) {
                        Log.configItem("加速卡", "useAccelerateTool", () -> {
                            useAccelerateTool();
                            if (Log.currentScopeEmpty()) {
                                Log.reportTask("使用道具::ACCELERATETOOL", Log.Bucket.SKIPPED);
                            }
                        });
                        TimeUtil.sleep(1000);
                    } else if (popupRound() && unitSelected(useAccelerateTool)) {
                        Log.configItemSkipped("加速卡", "useAccelerateTool",
                                "需先开开关：加速卡 | 使用");
                    }
                    //使用加饭卡
                    if (unitSelected(useBigEaterTool) && useBigEaterTool.isRawOn()) {
                        Log.configItem("加饭卡", "useBigEaterTool", () -> {
                            useFarmTool(ownerFarmId, AntFarm.ToolType.BIG_EATER_TOOL);
                            if (Log.currentScopeEmpty()) {
                                Log.reportTask("使用道具::BIG_EATER_TOOL", Log.Bucket.SKIPPED);
                            }
                        });
                    } else if (popupRound() && unitSelected(useBigEaterTool)) {
                        Log.configItemSkipped("加饭卡", "useBigEaterTool",
                                "需先开开关：加饭卡 | 使用");
                    }
                    if (unitSelected(feedAnimal) && feedAnimal.isRawOn()) {
                        Log.configItem("投喂小鸡", "feedAnimal", () -> {
                            autoFeedAnimal();
                            // 还在吃，本轮只排蹲点没真喂
                            Log.reportTask("投喂小鸡", Log.Bucket.SKIPPED);
                        });
                        TimeUtil.sleep(1000);
                    } else if (popupRound() && unitSelected(feedAnimal)) {
                        Log.configItemSkipped("投喂小鸡", "feedAnimal", "需先开开关：投喂小鸡");
                    }
                } else if (unitSelected(feedAnimal) && feedAnimal.isRawOn()) {
                    Log.configItemSkipped("投喂小鸡", "feedAnimal",
                            "小鸡状态" + ownerAnimal.animalFeedStatus + "，不用喂");
                } else if (popupRound() && unitSelected(feedAnimal)) {
                    Log.configItemSkipped("投喂小鸡", "feedAnimal", "需先开开关：投喂小鸡");
                }

                checkUnReceiveTaskAward();
            }

            // 小鸡换装
            if (unitSelected(ornamentsDressUp) && switchOn(ornamentsDressUp)) {
                Log.configItem("装扮焕新", "ornamentsDressUp", this::ornamentsDressUp);
            }

            // 到访小鸡送礼（无开关的常驻动作，未单列：弹窗轮任何选择都不顺带触发，
            // 仅定时轮照跑；给它一个配置项归属，code 不是字段码）
            if (unlistedAllowed()) {
                Log.configItem("小鸡到访", "visitAnimal", this::visitAnimal);
            }

            // 送麦子（只有好友列表没有开关，名单即授权：强制不替用户填名单）
            if (unitSelected(visitFriendList)
                    && visitFriendList.getValue() != null && !visitFriendList.getValue().isEmpty()) {
                Log.configItem("送麦子", "visitFriendList", () -> {
                    visitFriend();
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("送麦子", Log.Bucket.SKIPPED);
                    }
                });
            } else if (popupRound() && unitSelected(visitFriendList)) {
                Log.configItemSkipped("送麦子", "visitFriendList",
                        "送麦子好友列表没填，需先在配置里填名单");
            }

            // 帮好友喂鸡
            if (unitSelected(feedFriendAnimal) && feedFriendAnimal.isRawOn()) {
                Log.configItem("帮喂小鸡", "feedFriendAnimal", () -> {
                    feedFriend();
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("帮喂小鸡", Log.Bucket.SKIPPED);
                    }
                });
            } else if (popupRound() && unitSelected(feedFriendAnimal)) {
                Log.configItemSkipped("帮喂小鸡", "feedFriendAnimal",
                        "需先开开关：帮喂小鸡 | 开启");
            }

            // 顺序3/3：做面包消耗最后，消耗前复核改分
            if (unitSelected(aiKitchenCook) && aiKitchen.isRawOn()
                    && aiKitchenCook.isRawOn() && makeSnackReserveFood != null) {
                // 做面包是「小鸡大厨」同 code 的第二段；复核改分要在段外做，
                // 改分有自己的配置项，包进来会嵌套到查无此人
                if (skipGameAndCookThisRun) {
                    FarmLog.runtime("本轮游戏改分未完成或饲料不足，跳过做面包");
                    Log.configItem("小鸡大厨", "aiKitchen",
                            () -> Log.reportTask("做面包", Log.Bucket.SKIPPED));
                } else if (!ensureFarmGameCompletedBeforeConsume()) {
                    skipGameAndCookThisRun = true;
                    FarmLog.runtime("做面包前复核游戏改分仍未完成，跳过本轮做面包");
                    Log.configItem("小鸡大厨", "aiKitchen",
                            () -> Log.reportTask("做面包", Log.Bucket.SKIPPED));
                } else {
                    int reserve = makeSnackReserveFood.getValue();
                    if (reserve >= 1710) {
                        // ≥1710 就是用户把做面包关了，关着不记
                        FarmLog.runtime("做面包剩余饲料数[" + reserve + "g]≥1710，已关闭做面包");
                    } else {
                        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
                        int earliest = earliestMakeSnackTime == null ? 7 : earliestMakeSnackTime.getValue();
                        if (hour >= earliest) {
                            Log.configItem("小鸡大厨", "aiKitchen",
                                    () -> AntKitchen.makeSnackByFeed(ownerUserId, reserve));
                        } else {
                            FarmLog.runtime("未到做面包最早时间[" + earliest + "时]，跳过制作面包");
                            Log.configItem("小鸡大厨", "aiKitchen",
                                    () -> Log.reportTask("做面包", Log.Bucket.SKIPPED));
                        }
                    }
                }
            }

            // 通知好友赶鸡
            if (unitSelected(notifyFriendType)
                    && notifyFriendType.getValue() != NotifyFriendType.NONE) {
                Log.configItem("通知赶鸡", "notifyFriendType", () -> {
                    notifyFriend();
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("通知赶鸡", Log.Bucket.SKIPPED);
                    }
                });
            } else if (popupRound() && unitSelected(notifyFriendType)) {
                Log.configItemSkipped("通知赶鸡", "notifyFriendType",
                        "通知动作没选，需先在配置里选动作");
            }

            // 抽抽乐（乐园限定任务/抽抽乐/抽抽乐兑换在里面各自包项，见 drawMachineGroupsInner）
            if (unitSelected(drawMachine) && switchOn(drawMachine)) {
                drawMachineGroups();
            } else if (unlistedAllowed() && IPexchangeBenefit.isRawOn()) {
                // 兑换开关独立、但入口在抽抽乐流程里：抽抽乐没开它永远跑不到，明说别让人猜
                Log.configItemSkipped("抽抽乐兑换", "IPexchangeBenefit", "装扮抽抽乐没开，兑换没有入口");
            }

            // 雇佣小鸡：NPC 放在好友之后，避免 NPC 计入可雇佣好友的位置数。
            // 好友与 NPC 共用这一项、分成两段：hireAnimal 还会被蹲点子任务直接调，
            // 它自己包段，两条路的定论才落在同一项上
            if (unitSelected(hireAnimalEnable) && hireAnimalEnable.isRawOn()) {
                boolean hireFriends = hireAnimalType.getValue() != HireAnimalType.NONE;
                boolean hireNpcs = hireNpcList.getValue() != null && !hireNpcList.getValue().isEmpty();
                if (!hireFriends && !hireNpcs) {
                    Log.configItemSkipped("雇佣小鸡", "hireAnimal", "雇佣动作没选，NPC 也没勾选");
                } else {
                    if (hireFriends) {
                        hireAnimal();
                    }
                    if (hireNpcs) {
                        Log.configItem("雇佣小鸡", "hireAnimal", this::hireNpc);
                    }
                }
            } else if (popupRound() && unitSelected(hireAnimalEnable)) {
                Log.configItemSkipped("雇佣小鸡", "hireAnimal", "需先开开关：雇佣小鸡 | 开关");
            }
            
            /*  注释掉有问题的代码
             if (getFeedType.getValue() != GetFeedType.NONE) {
                letsGetChickenFeedTogether();
            }*/

            if (unitSelected(family) && switchOn(family)) {
                family();
            }

            // 开宝箱
            if (unitSelected(drawGameCenterAward) && switchOn(drawGameCenterAward)) {
                Log.configItem("游戏宝箱", "drawGameCenterAward", this::drawGameCenterAward);
            }

            // 小鸡睡觉&起床（多半只是排蹲点子任务，真睡/真起床在子任务里跑）
            if (unitSelected(enableSleep) && switchOn(enableSleep)) {
                Log.configItem("小鸡睡觉", "enableSleep", () -> {
                    animalSleepAndWake();
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("小鸡睡觉排期", Log.Bucket.SKIPPED);
                    }
                });
            } else if (unitSelected(enableSleep)) {
                // 开关关着的原路径（只记一条跳过说明）；弹窗轮没选睡觉不顺带排期/起床
                animalSleepAndWake();
            }

            // 0.1938：不支持的任务清单轮末写盘（庄园模块；本版只 flush——
            // 庄园抽奖机失败已走自动黑名单（页面读时实时合并），农场记的 ANTFARM_*/
            // 喂鸡也归属庄园，见 AntOrchard.finishOrchardTask）。
            UnsupportedTaskCollector.flush(UserIdMap.getCurrentUid(), ModelGroup.FARM.getCode());

        } catch (Throwable t) {
            Log.err(TAG, "AntFarm.start.run err:", t);
        }
    }

    public static void initAntFarmTaskListMap(boolean AutoAntFarmDoFarmTaskList, boolean AutoAntFarmDrawMachineTaskList, boolean drawMachine) {
        try {
            //初始化AntFarmDoFarmTaskListMap
            AntFarmDoFarmTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntFarm", "AntFarmDoFarmTaskList");
            Set<String> whiteList = new HashSet<>();
            //whiteList.add("逛一逛树");
            for (String task : blackList) {
                AntFarmDoFarmTaskListMap.add(task, task);
            }

            JSONObject jo = new JSONObject(AntFarmRpcCall.listFarmTask());
            if (FarmLog.memoOk(jo)) {
                JSONArray ja = jo.optJSONArray("farmTaskList");
                if (ja != null) {
                    for (int i = 0; i < ja.length(); i++) {
                        jo = ja.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        String title = jo.optString("title", "");
                        if (!title.isEmpty()) {
                            AntFarmDoFarmTaskListMap.add(title, title);
                        }
                    }
                }
            }
            //保存任务到配置文件
            AntFarmDoFarmTaskListMap.save();
            FarmLog.runtime("同步任务🉑庄园饲料任务列表");

            //自动按模块初始化设定调整黑名单和白名单
            if (AutoAntFarmDoFarmTaskList) {
                // 初始化黑白名单（使用集合统一操作）
                ConfigV2 config = ConfigV2.INSTANCE;
                ModelFields AntFarm = config.getModelFieldsMap().get("AntFarm");
                SelectModelField AntFarmDoFarmTaskList = (SelectModelField) AntFarm.get("AntFarmDoFarmTaskList");
                if (AntFarmDoFarmTaskList == null) {
                    return;
                }
                // 2~4. 批量写回黑/白名单并保存
                MessageUtil.syncTaskBlackList("庄园饲料任务", "AntFarmDoFarmTaskList", blackList, whiteList, AntFarmDoFarmTaskList);
            }

            //初始化AntFarmDrawMachineTaskListMap
            AntFarmDrawMachineTaskListMap.load();
            // 注：游戏/开宝箱类不再预置拉黑，交由自动拉黑机制判定；
            // "伸出援手，点亮希望"（需真实捐赠）与"消耗饲料换机会"（需消耗资源）保留
            blackList = MessageUtil.presetBlackList("AntFarm", "AntFarmDrawMachineTaskList");

            whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一逛树");
            for (String task : blackList) {
                AntFarmDrawMachineTaskListMap.add(task, task);
            }

            if (drawMachine) {
                jo = new JSONObject(AntFarmRpcCall.queryLoveCabin(UserIdMap.getCurrentUid()));
                if (FarmLog.memoOk(jo)) {
                    jo = new JSONObject(AntFarmRpcCall.listFarmDrawTask("ANTFARM_DAILY_DRAW_TASK"));
                    if (FarmLog.memoOk(jo)) {
                        JSONArray farmTaskList = jo.optJSONArray("farmTaskList");
                        if (farmTaskList != null) {
                            for (int i = 0; i < farmTaskList.length(); i++) {
                                jo = farmTaskList.optJSONObject(i);
                                if (jo == null) {
                                    continue;
                                }
                                String title = jo.optString("title", "");
                                if (!title.isEmpty()) {
                                    AntFarmDrawMachineTaskListMap.add(title, title);
                                }
                            }
                        }
                        JSONObject queryDrawMachineActivityjo = new JSONObject(AntFarmRpcCall.queryDrawMachineActivity("ipDrawMachine", "dailyDrawMachine"));
                        if (FarmLog.memoOk(queryDrawMachineActivityjo)) {
                            if (queryDrawMachineActivityjo.has("otherDrawMachineActivityIds")) {
                                if (queryDrawMachineActivityjo.getJSONArray("otherDrawMachineActivityIds").length() > 0) {
                                    jo = new JSONObject(AntFarmRpcCall.listFarmDrawTask("ANTFARM_IP_DRAW_TASK"));
                                    if (FarmLog.memoOk(jo)) {
                                        farmTaskList = jo.optJSONArray("farmTaskList");
                                        if (farmTaskList != null) {
                                            for (int i = 0; i < farmTaskList.length(); i++) {
                                                jo = farmTaskList.optJSONObject(i);
                                                if (jo == null) {
                                                    continue;
                                                }
                                                String title = jo.optString("title", "");
                                                if (!title.isEmpty()) {
                                                    AntFarmDrawMachineTaskListMap.add(title, title);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                //保存任务到配置文件
                AntFarmDrawMachineTaskListMap.save();
                FarmLog.runtime("同步任务🉑庄园装扮抽抽乐任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntFarmDrawMachineTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntFarm = config.getModelFieldsMap().get("AntFarm");
                    SelectModelField AntFarmDrawMachineTaskList = (SelectModelField) AntFarm.get("AntFarmDrawMachineTaskList");
                    if (AntFarmDrawMachineTaskList == null) {
                        return;
                    }
                    // 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("庄园装扮抽抽乐任务", "AntFarmDrawMachineTaskList", blackList, whiteList, AntFarmDrawMachineTaskList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntFarmTaskListMap err:", t);
        }
    }

    private void animalSleepAndWake() {
        if (!enableSleep.getValue()) {
            // 关着不记（规范第 6 条）
            return;
        }
        String sleepTimeStr = sleepTime.getValue();
        if ("-1".equals(sleepTimeStr)) {
            return;
        }
        animalWakeUpNow();
        Calendar animalSleepTimeCalendar = TimeUtil.getTodayCalendarByTimeStr(sleepTimeStr);
        if (animalSleepTimeCalendar == null) {
            return;
        }
        Integer sleepMinutesInt = sleepMinutes.getValue();
        Calendar animalWakeUpTimeCalendar = (Calendar) animalSleepTimeCalendar.clone();
        animalWakeUpTimeCalendar.add(Calendar.MINUTE, sleepMinutesInt);
        long animalSleepTime = animalSleepTimeCalendar.getTimeInMillis();
        long animalWakeUpTime = animalWakeUpTimeCalendar.getTimeInMillis();
        if (animalSleepTime > animalWakeUpTime) {
            FarmLog.runtime("小鸡睡觉设置有误，请重新设置");
            return;
        }
        Calendar now = TimeUtil.getNow();
        boolean afterSleepTime = now.compareTo(animalSleepTimeCalendar) > 0;
        boolean afterWakeUpTime = now.compareTo(animalWakeUpTimeCalendar) > 0;
        if (afterSleepTime && afterWakeUpTime) {
            // 睡觉时间后
            if (hasSleepToday()) {
                return;
            }
            FarmLog.runtime("已错过小鸡今日睡觉时间");
            return;
        }
        if (afterSleepTime) {
            // 睡觉时间内
            if (!hasSleepToday()) {
                animalSleepNow();
            }
            animalWakeUpTime(animalWakeUpTime);
            return;
        }
        // 睡觉时间前
        animalWakeUpTimeCalendar.add(Calendar.HOUR_OF_DAY, -24);
        if (now.compareTo(animalWakeUpTimeCalendar) <= 0) {
            animalWakeUpTime(animalWakeUpTimeCalendar.getTimeInMillis());
        }
        animalSleepTime(animalSleepTime);
        animalWakeUpTime(animalWakeUpTime);
    }

    private JSONObject enterFarm() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterFarm("", UserIdMap.getCurrentUid()));
            if (!FarmLog.memoOk(jo)) {
                return null;
            }
            JSONObject globalConfig = jo.optJSONObject("dynamicGlobalConfig");
            rewardProductNum = globalConfig != null ? globalConfig.optString("rewardProductNum") : "";
            JSONObject joFarmVO = jo.optJSONObject("farmVO");
            if (joFarmVO == null) {
                FarmLog.runtime("enterFarm 响应缺少 farmVO，本轮跳过");
                return null;
            }
            foodStock = joFarmVO.optInt("foodStock", 0);
            foodStockLimit = joFarmVO.optInt("foodStockLimit", 0);
            harvestBenevolenceScore = joFarmVO.optDouble("harvestBenevolenceScore", 0d);
            parseSyncAnimalStatusResponse(joFarmVO.toString());
            JSONObject masterUserInfo = joFarmVO.optJSONObject("masterUserInfoVO");
            ownerUserId = masterUserInfo != null ? masterUserInfo.optString("userId") : "";
            if (ownerUserId.isEmpty()) {
                FarmLog.runtime("enterFarm 响应缺少农场主信息，本轮跳过");
                return null;
            }
            ownerGroupId = getFamilyGroupId(ownerUserId);

            // activityData 字段存在但值为 null 时 has() 为真、optJSONObject 为 null：原写法在这里 NPE，
            // 后面的喂食/领奖/捐蛋整轮都被跳过
            JSONObject activityData = jo.optJSONObject("activityData");
            // 惊喜礼包是无开关常驻动作，未单列：弹窗轮不顺带领取，仅定时轮照跑
            if (unlistedAllowed() && activityData != null && activityData.has("springGifts")) {
                JSONArray springGifts = activityData.optJSONArray("springGifts");
                if (springGifts != null) {
                    for (int i = 0; i < springGifts.length(); i++) {
                        JSONObject springGift = springGifts.getJSONObject(i);
                        String foodType = springGift.optString("foodType");
                        int giftIndex = springGift.optInt("giftIndex");
                        String foodSubType = springGift.optString("foodSubType");
                        int foodCount = springGift.optInt("foodCount");
                        JSONObject giftJo = new JSONObject(AntFarmRpcCall.clickForGiftV2(foodType, giftIndex));
                        if (FarmLog.memoOk(giftJo)) {
                            // foodCount 是领取前清单数、回包未确认到账：只记任务不计收益
                            FarmLog.result("惊喜礼包🎁[" + foodSubType + "*" + foodCount + "]（按清单数）");
                            Log.reportTask("惊喜礼包", true);
                        } else {
                            FarmLog.fail("惊喜礼包", "惊喜礼包", "惊喜礼包 · 领取",
                                    "clickForGiftV2", giftJo, "继续领取其余礼包",
                                    FarmLog.expectedBusiness(giftJo), "礼包=" + foodSubType);
                        }
                    }
                }
            }

            if (unitSelected(useSpecialFood) && useSpecialFood.isRawOn()) {
                JSONArray cuisineList = jo.optJSONArray("cuisineList");
                if (cuisineList != null && AnimalInteractStatus.HOME.name().equals(ownerAnimal.animalInteractStatus) && !AnimalFeedStatus.SLEEPY.name().equals(ownerAnimal.animalFeedStatus) && Status.canUseSpecialFoodToday()) {
                    Log.configItem("特殊食品", "useSpecialFood", () -> {
                        useFarmFood(cuisineList);
                        if (Log.currentScopeEmpty()) {
                            Log.reportTask("特殊食品", Log.Bucket.SKIPPED);
                        }
                    });
                } else {
                    Log.configItemSkipped("特殊食品", "useSpecialFood", "小鸡不在家/在睡觉/今日已喂满/没有美食");
                }
            } else if (popupRound() && unitSelected(useSpecialFood)) {
                Log.configItemSkipped("特殊食品", "useSpecialFood",
                        "需先开开关：特殊食品 | 使用");
            }

            if (unlistedAllowed() && jo.has("lotteryPlusInfo")) {
                JSONObject lotteryPlusInfo = jo.getJSONObject("lotteryPlusInfo");
                Log.configItem("惊喜礼包", "drawLotteryPlus", () -> {
                    drawLotteryPlus(lotteryPlusInfo);
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("惊喜礼包", Log.Bucket.SKIPPED);
                    }
                });
            }
            JSONObject subFarmVO = joFarmVO.optJSONObject("subFarmVO");
            if (unitSelected(acceptGift) && switchOn(acceptGift)) {
                if (subFarmVO != null && subFarmVO.has("giftRecord") && foodStockLimit - foodStock >= 10) {
                    Log.configItem("收麦子", "acceptGift", this::acceptGift);
                } else {
                    Log.configItemSkipped("收麦子", "acceptGift", "没有麦子可收或饲料仓快满了");
                }
            }
            return jo;
        } catch (Throwable t) {
            Log.err(TAG, "enterFarm err:", t);
        }
        return null;
    }

    private void autoFeedAnimal() {
        syncAnimalStatus(ownerFarmId);
        if (!AnimalFeedStatus.EATING.name().equals(ownerAnimal.animalFeedStatus)) {
            return;
        }
        double foodHaveEatten = 0d;
        double consumeSpeed = 0d;
        long nowTime = System.currentTimeMillis();
        for (Animal animal : animals) {
            foodHaveEatten += (nowTime - animal.startEatTime) / 1000 * animal.consumeSpeed;
            consumeSpeed += animal.consumeSpeed;
        }
        long nextFeedTime = nowTime + (long) ((foodInTrough - foodHaveEatten) / consumeSpeed) * 1000;
        String taskId = "FA|" + ownerFarmId;
        if (hasChildTask(taskId)) {
            removeChildTask(taskId);
        }
        // 蹲点到点跑、原轮多半已封口：自己包配置项段，定论转轮外汇总不丢
        addChildTask(new ChildModelTask(taskId, "FA",
                () -> Log.configItem("投喂小鸡", "feedAnimal", () -> feedAnimal(ownerFarmId)),
                nextFeedTime));
        FarmLog.runtime("添加蹲点投喂🥣[" + UserIdMap.getCurrentMaskName() + "]在[" + TimeUtil.getCommonDate(nextFeedTime) + "]执行");
    }

    private void animalSleepTime(long animalSleepTime) {
        String sleepTaskId = "AS|" + animalSleepTime;
        if (!hasChildTask(sleepTaskId)) {
            addChildTask(new ChildModelTask(sleepTaskId, "AS",
                    () -> Log.configItem("小鸡睡觉", "enableSleep", () -> {
                        if (!animalSleepNow() && Log.currentScopeEmpty()) {
                            Log.reportTask("小鸡睡觉", Log.Bucket.SKIPPED);
                        }
                    }), animalSleepTime));
            FarmLog.runtime("添加定时睡觉🛌[" + UserIdMap.getCurrentMaskName() + "]在[" + TimeUtil.getCommonDate(animalSleepTime) + "]执行");
        }
    }

    private void animalWakeUpTime(long animalWakeUpTime) {
        String wakeUpTaskId = "AW|" + animalWakeUpTime;
        if (!hasChildTask(wakeUpTaskId)) {
            addChildTask(new ChildModelTask(wakeUpTaskId, "AW",
                    () -> Log.configItem("小鸡睡觉", "enableSleep", () -> {
                        if (!animalWakeUpNow() && Log.currentScopeEmpty()) {
                            Log.reportTask("小鸡起床", Log.Bucket.SKIPPED);
                        }
                    }), animalWakeUpTime));
            FarmLog.runtime("添加定时起床🔆[" + UserIdMap.getCurrentMaskName() + "]在[" + TimeUtil.getCommonDate(animalWakeUpTime) + "]执行");
        }
    }

    private Boolean hasSleepToday() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryLoveCabin(ownerUserId));
            if (!FarmLog.memoOk(jo)) {
                return false;
            }
            jo = jo.getJSONObject("sleepNotifyInfo");
            return jo.optBoolean("hasSleepToday", false);
        } catch (Throwable t) {
            Log.err(TAG, "hasSleepToday err:", t);
        }
        return false;
    }

    private Boolean animalSleepNow() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryLoveCabin(UserIdMap.getCurrentUid()));
            if (!FarmLog.memoOk(jo)) {
                return false;
            }
            JSONObject sleepNotifyInfo = jo.getJSONObject("sleepNotifyInfo");
            if (!sleepNotifyInfo.optBoolean("canSleep", false)) {
                FarmLog.runtime("小鸡无需睡觉🛌");
                return false;
            }
            // 路由优先级：亲密家庭开关开启时优先走"家庭"接口；开关关着时再按 spaceType 兜底（处理小鸡恰在家庭空间、或在好友家等情形）：
            // 开关关着、但小鸡人在家庭空间时，原先会去调个人小屋的睡觉接口 → 小鸡不在那儿，静默失败，
            // 于是"家庭里的小鸡不睡觉"。（起床逻辑本来就按 spaceType 判断，两边不一致才是根因）
            // 只判字段是否存在不够：其它空间（如小鸡在好友家）也可能带 spaceType，必须比对取值
            // 亲密家庭开启时优先在"家庭"睡觉，避免跑到个人小窝（外面）睡；
            // 开关关着时也按 spaceType 兜底（小鸡恰在家庭空间时仍走家庭接口）
            if (family.getValue() || SPACE_TYPE_CHICK_FAMILY.equals(jo.optString("spaceType"))) {
                return familySleep(resolveFamilyGroupId(jo));
            }
            return animalSleep();
        } catch (Throwable t) {
            Log.err(TAG, "animalSleepNow err:", t);
        }
        return false;
    }

    /** 家庭空间睡觉要用的 groupId：优先用本次响应里的，其次用已缓存的 ownerGroupId */
    private String resolveFamilyGroupId(JSONObject loveCabin) {
        String groupId = loveCabin.optString("groupId");
        return StringUtil.isEmpty(groupId) ? ownerGroupId : groupId;
    }

    private Boolean animalWakeUpNow() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryLoveCabin(UserIdMap.getCurrentUid()));
            if (!FarmLog.memoOk(jo)) {
                return false;
            }
            JSONObject ownAnimal = jo.getJSONObject("ownAnimal");
            JSONObject sleepInfo = ownAnimal.getJSONObject("sleepInfo");
            if (sleepInfo.getInt("countDown") == 0) {
                return false;
            }
            if (sleepInfo.getLong("sleepBeginTime") + TimeUnit.MINUTES.toMillis(sleepMinutes.getValue()) <= System.currentTimeMillis()) {
                // 亲密家庭开启时优先在"家庭"起床；否则按 spaceType 兜底
                if (family.getValue() || SPACE_TYPE_CHICK_FAMILY.equals(jo.optString("spaceType"))) {
                    return familyWakeUp();
                }
                return animalWakeUp();
            } else {
                FarmLog.runtime("小鸡无需起床🔆");
            }
        } catch (Throwable t) {
            Log.err(TAG, "animalWakeUpNow err:", t);
        }
        return false;
    }

    private Boolean animalSleep() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.sleep());
            if (FarmLog.memoOk(jo)) {
                FarmLog.result("小鸡睡觉🛌");
                Log.reportTask("小鸡睡觉", true);
                return true;
            }
            FarmLog.fail("小鸡睡觉", "小鸡睡觉", "小鸡睡觉", "sleep", jo, "本轮不睡",
                    FarmLog.expectedBusiness(jo), "阶段=睡觉");
        } catch (Throwable t) {
            Log.err(TAG, "animalSleep err:", t);
        }
        return false;
    }

    private Boolean animalWakeUp() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.wakeUp());
            if (FarmLog.memoOk(jo)) {
                FarmLog.result("小鸡起床🔆");
                Log.reportTask("小鸡起床", true);
                return true;
            }
            FarmLog.fail("小鸡起床", "小鸡起床", "小鸡起床", "wakeUp", jo, "本轮不起床",
                    FarmLog.expectedBusiness(jo), "阶段=起床");
        } catch (Throwable t) {
            Log.err(TAG, "animalWakeUp err:", t);
        }
        return false;
    }

    private void syncAnimalStatus(String farmId) {
        try {
            String s = AntFarmRpcCall.syncAnimalStatus(farmId);
            parseSyncAnimalStatusResponse(s);
        } catch (Throwable t) {
            Log.err(TAG, "syncAnimalStatus err:", t);
        }
    }

    private void syncAnimalStatusAtOtherFarm(String farmId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterFarm(farmId, ""));
            if (!FarmLog.memoOk(jo)) {
                return;
            }
            jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO");
            JSONArray jaAnimals = jo.getJSONArray("animals");
            for (int i = 0; i < jaAnimals.length(); i++) {
                jo = jaAnimals.getJSONObject(i);
                if (jo.getString("masterFarmId").equals(ownerFarmId)) {
                    Animal newOwnerAnimal = new Animal();
                    JSONObject animal = jaAnimals.getJSONObject(i);
                    newOwnerAnimal.animalId = animal.getString("animalId");
                    newOwnerAnimal.currentFarmId = animal.getString("currentFarmId");
                    newOwnerAnimal.currentFarmMasterUserId = animal.getString("currentFarmMasterUserId");
                    newOwnerAnimal.masterFarmId = ownerFarmId;
                    newOwnerAnimal.animalBuff = animal.getString("animalBuff");
                    newOwnerAnimal.locationType = animal.optString("locationType", "");
                    newOwnerAnimal.subAnimalType = animal.getString("subAnimalType");
                    animal = animal.getJSONObject("animalStatusVO");
                    newOwnerAnimal.animalFeedStatus = animal.getString("animalFeedStatus");
                    newOwnerAnimal.animalInteractStatus = animal.getString("animalInteractStatus");
                    ownerAnimal = newOwnerAnimal;
                    break;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "syncAnimalStatusAtOtherFarm err:", t);
        }
    }

    private void rewardFriend() {
        try {
            if (rewardList == null || rewardList.length == 0) {
                Log.reportTask("打赏好友", Log.Bucket.SKIPPED);
                return;
            }
            beginMerged("打赏好友");
            for (RewardFriend rewardFriend : rewardList) {
                JSONObject jo = new JSONObject(AntFarmRpcCall.rewardFriend(rewardFriend.consistencyKey, rewardFriend.friendId, rewardProductNum, rewardFriend.time));
                if (FarmLog.memoOk(jo)) {
                    double rewardCount = benevolenceScore - jo.getDouble("farmProduct");
                    benevolenceScore -= rewardCount;
                    FarmLog.runtime("打赏好友💰[" + UserIdMap.getMaskName(rewardFriend.friendId) + "]#得" + rewardCount + "颗爱心鸡蛋");
                    // rewardCount 是爱心值差额且方向含糊（日志写"得"、本地却扣减），只计任务不猜收益
                    addMerged("打赏好友", Log.Bucket.SUCCESS);
                } else {
                    FarmLog.diagnose("打赏好友", "rewardFriend", jo, "继续打赏其余好友",
                            FarmLog.expectedBusiness(jo), "好友=" + UserIdMap.getMaskName(rewardFriend.friendId));
                    addMerged("打赏好友", Log.Bucket.FAILED);
                }
            }
            endMerged("打赏好友", "打赏好友");
            rewardList = null;
        } catch (Throwable t) {
            Log.err(TAG, "rewardFriend err:", t);
        }
    }

    private void recallAnimal(String animalId, String currentFarmId, String masterFarmId, String user) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.recallAnimal(animalId, currentFarmId, masterFarmId));
            if (!FarmLog.memoOk(jo)) {
                retryRecallAnimal(animalId, currentFarmId, masterFarmId, user);
                return;
            }
            double foodHaveStolen = jo.getDouble("foodHaveStolen");
            FarmLog.result("召回小鸡📣偷吃[" + user + "]饲料" + foodHaveStolen + "g");
            Log.reportTask("召回小鸡", true);
            // 这里不需要加
        } catch (Throwable t) {
            Log.err(TAG, "recallAnimal err:", t);
            retryRecallAnimal(animalId, currentFarmId, masterFarmId, user);
        }
    }

    /** 召回失败后 10 秒静默重试一次：重试失败不再记日志（失败原因上一条已记过），成功照常记录 */
    private void retryRecallAnimal(String animalId, String currentFarmId, String masterFarmId, String user) {
        String taskId = "RA|" + animalId;
        if (hasChildTask(taskId)) {
            removeChildTask(taskId);
        }
        addChildTask(new ChildModelTask(taskId, "RA",
                () -> Log.configItem("召回小鸡", "recallAnimalType", () -> {
                    try {
                        JSONObject jo = new JSONObject(AntFarmRpcCall.recallAnimal(animalId, currentFarmId, masterFarmId));
                        if ("SUCCESS".equals(jo.optString("memo"))) {
                            double foodHaveStolen = jo.getDouble("foodHaveStolen");
                            FarmLog.result("召回小鸡📣偷吃[" + user + "]饲料" + foodHaveStolen + "g");
                            Log.reportTask("召回小鸡", true);
                        } else {
                            FarmLog.fail("召回小鸡", "召回小鸡", "召回小鸡 · 重试", "recallAnimal",
                                    jo, "重试仍未成功，本轮不再重试",
                                    FarmLog.expectedBusiness(jo), "重试=1次");
                        }
                    } catch (Throwable t) {
                        Log.err(TAG, "retryRecallAnimal err:", t);
                        Log.reportTask("召回小鸡", false);
                    }
                }), System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10)));
    }

    private void sendBackAnimal() {
        if (animals == null) {
            Log.reportTask("送回小鸡", Log.Bucket.SKIPPED);
            return;
        }
        boolean any = false;
        try {
            for (Animal animal : animals) {
                // NPC 是雇主自己雇来的，不属于该遣返的偷吃小鸡
                if (AnimalInteractStatus.STEALING.name().equals(animal.animalInteractStatus) && !SubAnimalType.GUEST.name().equals(animal.subAnimalType) && !SubAnimalType.WORK.name().equals(animal.subAnimalType) && !isNpcAnimal(animal)) {
                    // 赶鸡
                    String user = AntFarmRpcCall.farmId2UserId(animal.masterFarmId);
                    boolean isSendBackAnimal = sendBackAnimalList.getValue().contains(user);
                    if (sendBackAnimalType.getValue() != SendBackAnimalType.BACK) {
                        isSendBackAnimal = !isSendBackAnimal;
                    }
                    if (!isSendBackAnimal) {
                        continue;
                    }
                    any = true;
                    String taskKey = "送回小鸡::" + animal.animalId;
                    int sendTypeInt = sendBackAnimalWay.getValue();
                    user = UserIdMap.getMaskName(user);
                    JSONObject jo = new JSONObject(AntFarmRpcCall.sendBackAnimal(SendBackAnimalWay.nickNames[sendTypeInt], animal.animalId, animal.currentFarmId, animal.masterFarmId));
                    if (FarmLog.memoOk(jo)) {
                        String s;
                        if (sendTypeInt == SendBackAnimalWay.HIT) {
                            if (jo.has("hitLossFood")) {
                                s = "胖揍小鸡🤺[" + user + "]，掉落[" + jo.getInt("hitLossFood") + "g]";
                                if (jo.has("finalFoodStorage")) {
                                    foodStock = jo.getInt("finalFoodStorage");
                                }
                                Log.reportTask(taskKey, true);
                                Log.addReward("饲料g", jo.getInt("hitLossFood"));
                            } else {
                                s = "[" + user + "]的小鸡躲开了攻击";
                                Log.reportTask(taskKey, Log.Bucket.PENDING);
                            }
                        } else {
                            s = "驱赶小鸡🧶[" + user + "]";
                            Log.reportTask(taskKey, true);
                        }
                        FarmLog.result(s);
                    } else {
                        Log.reportTask(taskKey, false);
                    }
                }
            }
            if (!any) {
                Log.reportTask("送回小鸡", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "sendBackAnimal err:", t);
        }
    }

    private void receiveToolTaskReward() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listToolTaskDetails());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("道具奖励查询", "道具奖励查询", "道具奖励查询", "listToolTaskDetails", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            boolean anyFinished = false;
            JSONArray jaList = jo.getJSONArray("list");
            for (int i = 0; i < jaList.length(); i++) {
                JSONObject joItem = jaList.getJSONObject(i);
                if (!TaskStatus.FINISHED.name().equals(joItem.optString("taskStatus"))) {
                    continue;
                }
                anyFinished = true;
                JSONObject bizInfo = new JSONObject(joItem.getString("bizInfo"));
                String awardType = bizInfo.optString("awardType");
                ToolType toolType = ToolType.valueOf(awardType);
                boolean isFull = false;
                for (FarmTool farmTool : farmTools) {
                    if (farmTool.toolType == toolType) {
                        if (farmTool.toolCount == farmTool.toolHoldLimit) {
                            isFull = true;
                        }
                        break;
                    }
                }
                if (isFull) {
                    if (toolType.equals(ToolType.NEWEGGTOOL)
                            && (!popupRound()
                            || (unitSelected(useNewEggTool) && useNewEggTool.isRawOn()))) {
                        // 弹窗轮只选收取道具奖励不顺带用新蛋卡△，须同时选新蛋卡且开关开着；
                        // 定时轮照旧（不看新蛋卡开关，满了就用掉腾位）
                        useFarmTool(ownerFarmId, ToolType.NEWEGGTOOL);
                    } else {
                        FarmLog.runtime("领取道具[" + toolType.nickName() + "]#已满，暂不领取");
                        Log.reportTask("道具奖励::" + toolType.name(), Log.Bucket.PENDING);
                        continue;
                    }
                }
                int awardCount = bizInfo.getInt("awardCount");
                String taskType = joItem.getString("taskType");
                String taskTitle = bizInfo.getString("taskTitle");
                jo = new JSONObject(AntFarmRpcCall.receiveToolTaskReward(awardType, awardCount, taskType));
                if (FarmLog.memoOk(jo)) {
                    FarmLog.result("领取道具🎖️[" + taskTitle + "-" + toolType.nickName() + "]#" + awardCount + "张");
                    Log.reportTask("道具奖励::" + taskType + "/" + toolType.name(), true);
                    Log.addReward(toolType.nickName() + "张", awardCount);
                } else {
                    Log.reportTask("道具奖励::" + taskType + "/" + toolType.name(), false);
                }
            }
            if (!anyFinished) {
                Log.reportTask("道具奖励", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveToolTaskReward err:", t);
        }
    }

    private void harvestProduce(String farmId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.harvestProduce(farmId));
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("收取爱心鸡蛋", "收取爱心鸡蛋", "收取爱心鸡蛋", "harvestProduce", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            double harvest = jo.getDouble("harvestBenevolenceScore");
            harvestBenevolenceScore = jo.getDouble("finalBenevolenceScore");
            FarmLog.result("收取鸡蛋🥚[" + harvest + "颗]#剩余" + harvestBenevolenceScore + "颗");
            Log.reportTask("收取爱心鸡蛋", true);
            Log.addReward("爱心鸡蛋颗", Math.round(harvest));
        } catch (Throwable t) {
            Log.err(TAG, "harvestProduce err:", t);
        }
    }

    /* 捐赠爱心鸡蛋 */
    private void donation() {
        if (!canDonationToday()) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listActivityInfo());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("公益捐蛋项目查询", "公益捐蛋项目查询", "公益捐蛋项目查询", "listActivityInfo", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONArray activityInfos = jo.getJSONArray("activityInfos");
            boolean attempted = false;
            for (int i = 0; i < activityInfos.length(); i++) {
                jo = activityInfos.getJSONObject(i);
                int donationTotal = jo.getInt("donationTotal");
                int donationLimit = jo.getInt("donationLimit");

                int donationNum = Math.min(donationAmount.getValue(), donationLimit - donationTotal);
                if (donationNum == 0) {
                    continue;
                }
                String activityId = jo.getString("activityId");
                String projectName = jo.getString("projectName");
                String projectId = jo.getString("projectId");
                int projectDonationNum = getProjectDonationNum(projectId);
                donationNum = Math.min(donationNum, donationAmount.getValue() - projectDonationNum % donationAmount.getValue());
                if (donationNum <= 0) {
                    continue;
                }
                attempted = true;
                boolean isDonation;
                if (donationNum == donationAmount.getValue()) {
                    isDonation = donation(activityId, projectName, donationNum, 1);
                } else {
                    isDonation = donation(activityId, projectName, 1, donationNum);
                }
                if (isDonation && donationType.getValue() != DonationType.ALL) {
                    return;
                }
            }
            if (!attempted) {
                // 项目都捐满了/服务端没下发项目
                Log.reportTask("公益捐蛋", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "donation err:", t);
        }
    }

    // 死代码：无调用方（平均分配版捐蛋），不接计数
    private void donation(int donateNum) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listActivityInfo());
            if (!FarmLog.memoOk(jo)) {
                return;
            }
            if (!jo.has("activityInfos")) {
                return;
            }

            JSONArray activityInfos = jo.getJSONArray("activityInfos");

            // 收集可捐蛋项目
            java.util.ArrayList<JSONObject> availableList = new java.util.ArrayList<>();
            for (int i = 0; i < activityInfos.length(); i++) {
                JSONObject activityInfo = activityInfos.getJSONObject(i);
                int available = activityInfo.getInt("donationLimit") - activityInfo.getInt("donationTotal");
                if (available > 0) {
                    availableList.add(activityInfo);
                }
            }

            if (availableList.isEmpty()) {
                return;
            }

            // 平均分配
            int remaining = donateNum;
            int size = availableList.size();
            for (int i = 0; i < size && remaining > 0; i++) {
                JSONObject activityInfo = availableList.get(i);
                int available = activityInfo.getInt("donationLimit") - activityInfo.getInt("donationTotal");

                // 计算分配数量
                int assign;
                if (i == size - 1) {
                    assign = remaining;
                } else {
                    assign = donateNum / size;
                    if (i < donateNum % size) {
                        assign++;
                    }
                }

                // 不超过可捐限额和剩余数量
                assign = Math.min(assign, available);
                assign = Math.min(assign, remaining);

                if (assign > 0) {
                    String activityId = activityInfo.getString("activityId");
                    String projectName = activityInfo.getString("projectName");
                    donation(activityId, projectName, assign);
                    remaining -= assign;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "donation err:", t);
        }
    }

    private Boolean donation(String activityId, String activityName, int donationAmount, int count) {
        boolean isDonation = false;
        for (int i = 0; i < count; i++) {
            Boolean ok = donation(activityId, activityName, donationAmount);
            if (!Boolean.TRUE.equals(ok)) {
                // 按次记：蛋不够是跳过（ok=null，没发请求），服务端拒/异常才是失败；
                // 前面捐成的几次不被这一次覆盖
                Log.reportTask("公益捐蛋::" + activityId + "#" + (i + 1),
                        ok == null ? Log.Bucket.SKIPPED : Log.Bucket.FAILED);
                break;
            }
            Log.reportTask("公益捐蛋::" + activityId + "#" + (i + 1), true);
            isDonation = true;
            TimeUtil.sleep(1000L);
        }
        return isDonation;
    }

    /** @return true 捐成；false 服务端拒/异常；null 蛋不够、根本没发请求（计数上算跳过） */
    private Boolean donation(String activityId, String activityName, int donationAmount) {
        if (harvestBenevolenceScore < donationAmount) {
            return null;
        }
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.donation(activityId, donationAmount));
            if (!FarmLog.memoOk(jo)) {
                return false;
            }
            jo = jo.getJSONObject("donation");
            harvestBenevolenceScore = jo.getDouble("harvestBenevolenceScore");
            int donationTimesStat = jo.getInt("donationTimesStat");
            FarmLog.result("公益捐赠❤️[捐爱心蛋:" + activityName + "]捐赠" + donationAmount + "颗爱心蛋#累计捐赠" + donationTimesStat + "次");
            Log.addSpending("爱心鸡蛋颗", donationAmount);
            // 与 S2 共用当日标记：同一天只捐一次（谁先捐成都算数）
            Status.flagToday(FLAG_CHARITY_DONATION_DONE);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "donation err:", t);
        }
        return false;
    }

    /**
     * 爱心鸡结号(S2赛季)自动化。
     * <p>
     * S2 为<b>周活动</b>：每周一 00:00:00 ~ 周日 20:00:00 为一轮（旧排位赛为按天）。
     * <p>
     * 返回值 = 「<b>当天的捐蛋是否已经完成</b>」，供调用方决定要不要回退公益捐蛋：
     * <ul>
     *   <li>{@code true}：本轮已把蛋捐给 S2（或今天已经捐过）——S2 优先，不再做公益；</li>
     *   <li>{@code false}：S2 没捐成（无活动 / 「自动捐蛋」没开 / 没蛋 / 取不到项目 / 请求失败），
     *       由调用方回退公益捐蛋，保证这一天至少捐出一次。</li>
     * </ul>
     * <p>
     * 活跃判据用「多信号取或」：轮次号、活动数据字段、捐蛋项目三者任一命中即算有活动。
     * 原先只看 {@code rankRoundId} + 单组活动字段，服务端字段一改就永远判成「无活动」，
     * 表现为每天都跳过爱心鸡结号、只做公益捐蛋。
     */
    private boolean competition() {
        boolean s2DonatedToday = false;
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterDonationCompetitionRank());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("爱心鸡结号入口查询", "爱心鸡结号入口查询", "爱心鸡结号 · 入口查询",
                        "enterDonationCompetitionRank", jo, "本轮回退公益捐蛋",
                        FarmLog.expectedBusiness(jo), "阶段=入口查询");
                return false;
            }
            FarmLog.runtime("爱心鸡结号❤️当前爱心值" + jo.optInt("benevolenceScore"));

            String roundId = findCompetitionRoundId(jo);
            String projectId = "";
            String projectName = "";
            boolean s2Active;
            if (!isCompetitionRoundActive()) {
                s2Active = false;
                FarmLog.runtime("爱心鸡结号❤️已过周活动时间窗口(周日20:00后)，回退公益捐蛋");
            } else if (!roundId.isEmpty() || hasCompetitionActivityData(jo)) {
                s2Active = true;
                FarmLog.runtime("爱心鸡结号❤️判定 S2 活跃#轮次=" + (roundId.isEmpty() ? "未取到" : roundId));
            } else {
                // 兜底判据：字段对不上时，能取到捐蛋项目也算 S2 有活动
                JSONObject project = queryCompetitionProject();
                projectId = project == null ? "" : project.optString("projectId", "");
                projectName = project == null ? "" : project.optString("projectName", "");
                s2Active = !projectId.isEmpty();
                FarmLog.runtime(s2Active ? "爱心鸡结号❤️活动字段未命中，但能取到捐蛋项目，按有活动处理"
                        : "爱心鸡结号❤️未确认到活跃轮次，回退公益捐蛋");
            }

            if (s2Active) {
                // 优先捐 S2。「当天合计一次」：S2 自己已捐成、或公益今天已捐过，都不再多捐
                // （两个标记各记各的，这里只是合起来看）
                // 当日已捐标记不绕（捐蛋△）：没选捐蛋也算今日已捐，免得回退公益再捐一次
                if (Status.hasFlagToday(FLAG_COMPETITION_DONATED_TODAY)
                        || Status.hasFlagToday(FLAG_CHARITY_DONATION_DONE)) {
                    s2DonatedToday = true;
                    FarmLog.runtime("爱心鸡结号❤️今日已捐过蛋，跳过");
                    if (unitSelected(competitionDonate) && competitionDonate.isRawOn()) {
                        Log.reportTask("爱心鸡结号捐蛋", Log.Bucket.SKIPPED);
                    }
                } else if (unitSelected(competitionDonate) && competition.isRawOn()
                        && competitionDonate.isRawOn()) {
                    // 父开关只对领奖✓强制绕：入口靠领奖进来时，捐蛋△仍须父子开关都开
                    s2DonatedToday = donateToCompetition(projectId, projectName);
                } else if (popupRound() && unitSelected(competitionDonate)) {
                    Log.reportTask("爱心鸡结号捐蛋", Log.Bucket.SKIPPED);
                    FarmLog.runtime("爱心鸡结号捐蛋跳过：需先开开关「爱心鸡结号 | 开启」和「自动捐蛋」");
                }
                // 偷榜定时任务（周日20:00前 N 分钟执行一次）
                if (unitSelected(competitionStealRank) && competition.isRawOn()
                        && competitionStealRank.isRawOn()) {
                    setupStealRankTask();
                } else if (popupRound() && unitSelected(competitionStealRank)) {
                    Log.reportTask("偷榜排期", Log.Bucket.SKIPPED);
                    FarmLog.runtime("偷榜跳过：需先开开关「爱心鸡结号 | 开启」和「偷榜」");
                }
            }

            if (!s2Active && unitSelected(competitionDonate) && competitionDonate.isRawOn()) {
                Log.reportTask("爱心鸡结号捐蛋", Log.Bucket.SKIPPED);
            }
            // 偷榜这里只是排期，真跑在子任务里单独定论，排期本身不计数
            // 领取任务 + 成就奖励（与捐蛋互不影响）
            if (unitSelected(competitionReceiveTask) && switchOn(competitionReceiveTask)) {
                receiveCompetitionAward(jo);
                receiveCompetitionTaskAwards();
            }
            if (Log.currentScopeEmpty()) {
                // 无活跃轮次、领奖励也没开之类：这一项确实没活
                Log.reportTask("爱心鸡结号", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "competition err:", t);
        }
        return s2DonatedToday;
    }

    /**
     * S2 轮次号：服务端字段名/层级不唯一，按候选路径探测，取不到返回空串。
     */
    private static String findCompetitionRoundId(JSONObject jo) {
        String[] keys = {"rankRoundId", "roundId"};
        for (String key : keys) {
            String value = jo.optString(key, "");
            if (!value.isEmpty()) {
                return value;
            }
        }
        for (String wrapper : new String[]{"rankRoundInfo", "competitionRankInfo", "donationCompetitionInfo"}) {
            JSONObject sub = jo.optJSONObject(wrapper);
            if (sub == null) {
                continue;
            }
            for (String key : keys) {
                String value = sub.optString(key, "");
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return "";
    }

    /**
     * S2 活动数据是否存在：已知字段任一命中即算（比只看单个字段更抗字段改名/改层级）。
     */
    private static boolean hasCompetitionActivityData(JSONObject jo) {
        for (String key : new String[]{"competitionTaskInfo", "donationCompetitionLevelConfigs", "benevolenceScore"}) {
            if (jo.has(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 查 S2 捐蛋项目（{@code animationInfo.competitionProjectInfo}），失败返回 {@code null}。
     */
    private static JSONObject queryCompetitionProject() {
        try {
            JSONObject info = new JSONObject(AntFarmRpcCall.queryCompetitionEntranceInfo());
            JSONObject animationInfo = info.optJSONObject("animationInfo");
            return animationInfo == null ? null : animationInfo.optJSONObject("competitionProjectInfo");
        } catch (Throwable t) {
            Log.err(TAG, "queryCompetitionProject err:", t);
        }
        return null;
    }

    /**
     * 爱心鸡结号(S2赛季)奖励领取：等级爱心值奖励。
     * <p>
     * 等级奖励列表来自 {@code enterDonationCompetitionRank} 响应的 {@code levelAwardInfoList}，
     * 每项含 {@code rightsId}（形如 "0915_1"）与 {@code status}（unattained/unclaimed/received）。
     * 对 {@code status=="unclaimed"} 的项调用 {@code receiveDonationLevelReward(rightsId)} 领取。
     */
    private void receiveCompetitionAward(JSONObject jo) {
        try {
            JSONArray levelAwardInfoList = jo.optJSONArray("levelAwardInfoList");
            if (levelAwardInfoList == null || levelAwardInfoList.length() == 0) {
                // 无等级奖励列表属每轮恒定的否定状态；日志静默，计数记跳过
                Log.reportTask("爱心鸡结号等级奖励", Log.Bucket.SKIPPED);
                return;
            }
            int claimed = 0;
            boolean claimable = false;
            for (int i = 0; i < levelAwardInfoList.length(); i++) {
                JSONObject item = levelAwardInfoList.getJSONObject(i);
                String status = item.optString("status");
                // unclaimed=可领；received=已领；unattained=未达成
                if (!"unclaimed".equals(status)) {
                    continue;
                }
                String rightsId = item.optString("rightsId");
                if (rightsId.isEmpty()) {
                    continue;
                }
                claimable = true;
                JSONObject rjo = new JSONObject(AntFarmRpcCall.receiveDonationLevelReward(rightsId));
                boolean ok = FarmLog.memoOk(rjo);
                // 回包没给奖励数额，只记任务不猜收益
                Log.reportTask("爱心鸡结号等级奖励::" + rightsId, ok);
                if (ok) {
                    claimed++;
                    FarmLog.result("爱心鸡结号❤️领取等级奖励[" + item.optString("levelName") + "]");
                }
                TimeUtil.sleep(1000L);
            }
            if (!claimable) {
                Log.reportTask("爱心鸡结号等级奖励", Log.Bucket.SKIPPED);
            }
            if (claimed > 0) {
                FarmLog.result("爱心鸡结号❤️[等级爱心值]#本次领取" + claimed + "个");
            } else {
                FarmLog.runtime("爱心鸡结号❤️[等级爱心值]#无待领取");
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveCompetitionAward err:", t);
        }
    }

    /**
     * 爱心鸡结号(S2赛季)任务奖励领取。
     * <p>
     * 任务列表来自 {@code listCompetitionTask} 响应的 {@code taskList}，
     * 每项含 {@code taskType}（如 "TEAM_TASK_ROUND_1_TASK_500"）与 {@code canReceiveAwardCount}（可领数）。
     * 对 {@code canReceiveAwardCount > 0} 的任务调用 {@code receiveCompetitionTaskAward(taskType, count)} 领取。
     */
    private void receiveCompetitionTaskAwards() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listCompetitionTask());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("爱心鸡结号任务列表查询", "爱心鸡结号任务列表查询", "爱心鸡结号任务列表查询", "listCompetitionTask", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONArray taskList = jo.optJSONArray("taskList");
            if (taskList == null || taskList.length() == 0) {
                FarmLog.runtime("爱心鸡结号❤️任务奖励：无任务列表");
                Log.reportTask("爱心鸡结号任务奖励", Log.Bucket.SKIPPED);
                return;
            }
            int claimed = 0;
            boolean claimable = false;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.getJSONObject(i);
                int canReceive = task.optInt("canReceiveAwardCount");
                if (canReceive <= 0) {
                    continue;
                }
                String taskType = task.optString("taskType");
                if (taskType.isEmpty()) {
                    continue;
                }
                claimable = true;
                JSONObject rjo = new JSONObject(AntFarmRpcCall.receiveCompetitionTaskAward(taskType, canReceive));
                boolean ok = FarmLog.memoOk(rjo);
                Log.reportTask("爱心鸡结号任务奖励::" + taskType, ok);
                if (ok) {
                    claimed++;
                    FarmLog.result("爱心鸡结号❤️领取任务奖励[" + task.optString("title") + "]");
                }
                TimeUtil.sleep(1000L);
            }
            if (!claimable) {
                Log.reportTask("爱心鸡结号任务奖励", Log.Bucket.SKIPPED);
            }
            // 只在真领到时打（"无待领取"是每轮恒定的否定状态，静默）
            if (claimed > 0) {
                FarmLog.result("爱心鸡结号❤️[任务奖励]#本次领取" + claimed + "个");
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveCompetitionTaskAwards err:", t);
        }
    }

    /**
     * S2 轮次判断：每周一 00:00:00 ~ 周日 20:00:00 为活动轮次内。
     * 周日 20:00 起轮次结束（结算/发奖期），不捐蛋、不偷榜。
     */
    private boolean isCompetitionRoundActive() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int dow = cal.get(java.util.Calendar.DAY_OF_WEEK); // SUNDAY=1
        int hour = cal.get(java.util.Calendar.HOUR_OF_DAY);
        // 周日 20:00 之后到周一 00:00 之前为轮次外
        return !(dow == java.util.Calendar.SUNDAY && hour >= 20);
    }

    /**
     * 优先给 S2 定向捐蛋（每天一次，数量取「爱心鸡结号 | 自动捐蛋数量」）。
     * <p>返回「今天的捐蛋是否已完成」：捐成功返回 true；「自动捐蛋」没开 / 没蛋 / 取不到项目 /
     * 请求失败一律返回 false，由调用方回退公益捐蛋（S2 捐不了不能让这一天一次都捐不出）。
     * <p>两道防重：
     * <ul>
     *   <li>① 发请求前落「今日已尝试」标记 {@link #FLAG_COMPETITION_DONATE_TRIED}：
     *       S2 每天最多发一次请求，响应判定不成也不会每轮重发；</li>
     *   <li>② 响应没判定成功时回读项目累计捐赠数（{@code userProjectDonationNum}），
     *       涨了就认定其实捐上了，不再回退公益（避免"实际已捐 + 公益再捐一次"）。</li>
     * </ul>
     * <p>确认捐上才落 S2 自己的当日标记 {@link #FLAG_COMPETITION_DONATED_TODAY}：
     * 与公益是「当天合计一次」，但各自记各自的标记。
     */
    private boolean donateToCompetition(String projectId, String projectName) {
        try {
            if (!unitSelected(competitionDonate) || !competition.isRawOn()
                    || !competitionDonate.isRawOn()) {
                return false;
            }
            int amount = competitionDonateAmount.getValue();
            if (amount <= 0) {
                Log.reportTask("爱心鸡结号捐蛋", Log.Bucket.SKIPPED);
                return false;
            }
            int have = (int) harvestBenevolenceScore;
            if (have <= 0) {
                FarmLog.runtime("爱心鸡结号❤️当前无蛋可捐，回退公益捐蛋");
                Log.reportTask("爱心鸡结号捐蛋", Log.Bucket.SKIPPED);
                return false;
            }
            if (Status.hasFlagToday(FLAG_COMPETITION_DONATE_TRIED)) {
                // ① 今天已经给 S2 发过请求（真捐上了会命中 FARM_DONATION_DONE，这里只兜"发起过但没判定成功"）
                FarmLog.runtime("爱心鸡结号❤️今日已尝试过 S2 捐蛋，回退公益捐蛋");
                Log.reportTask("爱心鸡结号捐蛋", Log.Bucket.SKIPPED);
                return false;
            }
            if (projectId.isEmpty()) {
                JSONObject project = queryCompetitionProject();
                projectId = project == null ? "" : project.optString("projectId", "");
                projectName = project == null ? "" : project.optString("projectName", "");
            }
            if (projectId.isEmpty()) {
                FarmLog.runtime("爱心鸡结号❤️未获取到捐蛋项目，回退公益捐蛋");
                Log.reportTask("爱心鸡结号捐蛋", false);
                return false;
            }
            int n = Math.min(amount, have);
            int beforeNum = queryProjectDonationNum(projectId);   // ② 捐前基准（-1=读不到）
            FarmLog.runtime("爱心鸡结号❤️自动捐蛋" + n + "枚到项目[" + projectName + "]");
            Status.flagToday(FLAG_COMPETITION_DONATE_TRIED);
            if (Boolean.TRUE.equals(donationCompetition(projectId, projectName, n))) {
                Status.flagToday(FLAG_COMPETITION_DONATED_TODAY);
                Log.reportTask("爱心鸡结号捐蛋", true);
                Log.addSpending("爱心鸡蛋颗", n);
                return true;
            }
            // ② 响应没判定成功：回读累计捐赠数，涨了说明其实捐上了
            int afterNum = queryProjectDonationNum(projectId);
            if (beforeNum >= 0 && afterNum > beforeNum) {
                FarmLog.runtime("爱心鸡结号❤️响应未判定成功，但项目累计捐赠" + beforeNum + "→" + afterNum + "，按已捐处理");
                Status.flagToday(FLAG_COMPETITION_DONATED_TODAY);
                Log.reportTask("爱心鸡结号捐蛋", true);
                // 花费按累计回读的实际增量记，不按请求量猜
                Log.addSpending("爱心鸡蛋颗", afterNum - beforeNum);
                return true;
            }
            FarmLog.runtime("爱心鸡结号❤️本轮 S2 捐蛋未成功(累计" + beforeNum + "→" + afterNum + ")，回退公益捐蛋");
            Log.reportTask("爱心鸡结号捐蛋", false);
            return false;
        } catch (Throwable t) {
            Log.reportTask("爱心鸡结号捐蛋", false);
            Log.err(TAG, "donateToCompetition err:", t);
        }
        return false;
    }

    /**
     * 设置偷榜定时任务：在每周日 20:00 前 {@code competitionStealMinutes} 分钟执行一次。
     */
    private void setupStealRankTask() {
        int minutes = competitionStealMinutes.getValue();
        if (minutes <= 0) {
            return;
        }
        java.util.Calendar target = java.util.Calendar.getInstance();
        target.set(java.util.Calendar.HOUR_OF_DAY, 20);
        target.set(java.util.Calendar.MINUTE, 0);
        target.set(java.util.Calendar.SECOND, 0);
        target.set(java.util.Calendar.MILLISECOND, 0);
        int dow = target.get(java.util.Calendar.DAY_OF_WEEK);
        int daysUntilSunday = (java.util.Calendar.SATURDAY - dow + 1) % 7;
        target.add(java.util.Calendar.DAY_OF_MONTH, daysUntilSunday);
        long stealRankTime = target.getTimeInMillis() - (long) minutes * 60 * 1000;
        if (stealRankTime <= System.currentTimeMillis()) {
            target.add(java.util.Calendar.DAY_OF_MONTH, 7);
            stealRankTime = target.getTimeInMillis() - (long) minutes * 60 * 1000;
        }
        String taskId = "competitionStealRank_" + minutes;
        if (!hasChildTask(taskId)) {
            addChildTask(new ChildModelTask(taskId, "COMPETITION_STEAL", this::stealRankS2, stealRankTime));
            FarmLog.runtime("爱心鸡结号❤️已设置偷榜[定时]在 " + TimeUtil.getCommonDate(stealRankTime) + " 执行");
        }
    }

    /**
     * 偷榜：读取排行，捐赠至超过当前第1名（定向捐到 S2 项目）。
     */
    private void stealRankS2() {
        // 子任务到点才跑、原轮多半已封口：自己包一项，定论转轮外汇总不丢
        Log.configItem("爱心鸡结号偷榜", "competitionStealRank", this::stealRankS2Inner);
    }

    private void stealRankS2Inner() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterDonationCompetitionRank());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("偷榜排行查询", "偷榜排行查询", "偷榜排行查询", "enterDonationCompetitionRank", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONObject home = jo.optJSONObject("donationRankHomeInfo");
            if (home == null) {
                FarmLog.runtime("爱心鸡结号❤️偷榜：无排行信息");
                Log.reportTask("偷榜排行查询", false);
                return;
            }
            JSONArray list = home.optJSONArray("userDonationRankList");
            if (list == null || list.length() == 0) {
                FarmLog.runtime("爱心鸡结号❤️偷榜：排行榜为空");
                Log.reportTask("偷榜", Log.Bucket.SKIPPED);
                return;
            }
            String myId = UserIdMap.getCurrentUid();
            int myDonation = 0, myRank = 0, rank1Donation = 0;
            for (int i = 0; i < list.length(); i++) {
                JSONObject u = list.getJSONObject(i);
                int rank = u.optInt("rankOrder");
                int dn = u.optInt("donationNum");
                if (rank == 1) {
                    rank1Donation = dn;
                }
                if (myId.equals(u.optString("userId"))) {
                    myDonation = dn;
                    myRank = rank;
                }
            }
            if (myRank == 1) {
                FarmLog.runtime("爱心鸡结号❤️偷榜：已第1名(捐" + myDonation + ")，无需操作");
                Log.reportTask("偷榜", Log.Bucket.SKIPPED);
                return;
            }
            int need = rank1Donation - myDonation + 1;
            if (need <= 0) {
                need = 1;
            }
            int have = (int) harvestBenevolenceScore;
            if (have <= 0) {
                FarmLog.runtime("爱心鸡结号❤️偷榜：当前无蛋可捐");
                Log.reportTask("偷榜", Log.Bucket.SKIPPED);
                return;
            }
            // 蛋不够就不捐：捐了也超不过第1名
            if (have < need) {
                FarmLog.runtime("爱心鸡结号❤️偷榜⏭️跳过：手上的蛋不够超过第1名(有" + have + "需" + need
                        + "，当前第" + myRank + "名捐" + myDonation + "，第1名捐" + rank1Donation + ")");
                Log.reportTask("偷榜", Log.Bucket.SKIPPED);
                return;
            }
            int n = need;
            // 上限按最终捐献量判定
            int stealLimit = competitionStealLimit.getValue();
            if (stealLimit > 0 && n > stealLimit) {
                FarmLog.runtime("爱心鸡结号❤️偷榜⏭️跳过：需捐" + n + "超过上限" + stealLimit
                        + "(当前第" + myRank + "名捐" + myDonation + "，第1名捐" + rank1Donation + ")");
                Log.reportTask("偷榜", Log.Bucket.SKIPPED);
                return;
            }
            // 定向捐到 S2 项目
            JSONObject info = new JSONObject(AntFarmRpcCall.queryCompetitionEntranceInfo());
            String projectId = null, projectName = null;
            JSONObject anim = info.optJSONObject("animationInfo");
            if (anim != null) {
                JSONObject cpi = anim.optJSONObject("competitionProjectInfo");
                if (cpi != null) {
                    projectId = cpi.optString("projectId");
                    projectName = cpi.optString("projectName");
                }
            }
            if (projectId == null || projectId.isEmpty()) {
                FarmLog.runtime("爱心鸡结号❤️偷榜：未获取到捐蛋项目，跳过（无法定向到 S2）");
                Log.reportTask("偷榜", false);
                return;
            }
            FarmLog.runtime("爱心鸡结号❤️偷榜：当前第" + myRank + "名捐" + myDonation + "，第1名捐" + rank1Donation + "，尝试再捐" + n);
            boolean ok = Boolean.TRUE.equals(donationCompetition(projectId, projectName, n));
            Log.reportTask("偷榜", ok);
            if (ok) {
                Log.addSpending("爱心鸡蛋颗", n);
            }
        } catch (Throwable t) {
            Log.err(TAG, "stealRankS2 err:", t);
        }
    }

    /**
     * S2 定向捐蛋：使用 projectId（抓包确认字段），成功后刷新爱心蛋余额。
     */
    private Boolean donationCompetition(String projectId, String projectName, int donationAmount) {
        if (harvestBenevolenceScore < donationAmount) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.donationCompetition(projectId, donationAmount));
            if (!FarmLog.memoOk(jo)) {
                return false;
            }
            // 只用响应刷新余额；缺字段时保留原值，不做本地估算（估算会与服务端漂移叠加）
            try {
                JSONObject d = jo.getJSONObject("donation");
                harvestBenevolenceScore = d.getDouble("harvestBenevolenceScore");
            } catch (Throwable ignore) {
                FarmLog.runtime("爱心鸡结号❤️捐蛋响应缺少 donation 字段，余额暂不更新");
            }
            FarmLog.result("爱心鸡结号❤️[捐爱心蛋:" + projectName + "]捐赠" + donationAmount + "颗爱心蛋");
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "donationCompetition err:", t);
        }
        return false;
    }

    private int getProjectDonationNum(String projectId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.getProjectInfo(projectId));
            if (!FarmLog.memoOk(jo)) {
                return 0;
            }
            return jo.optInt("userProjectDonationNum");
        } catch (Throwable t) {
            Log.err(TAG, "getProjectDonationNum err:", t);
        }
        return 0;
    }

    /**
     * 读项目累计捐赠数（{@code userProjectDonationNum}）。
     * <p>与 {@link #getProjectDonationNum} 的区别：查询失败 / 字段缺失返回 {@code -1}，
     * 把「读不到」与「真的是 0 次」区分开（读不到时不做"是否已捐上"的推断）。
     */
    private int queryProjectDonationNum(String projectId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.getProjectInfo(projectId));
            if (!FarmLog.memoOk(jo)) {
                return -1;
            }
            return jo.optInt("userProjectDonationNum", -1);
        } catch (Throwable t) {
            Log.err(TAG, "queryProjectDonationNum err:", t);
        }
        return -1;
    }

    private Boolean canDonationToday() {
        if (Status.hasFlagToday(FLAG_CHARITY_DONATION_DONE)) {
            Log.reportTask("公益捐蛋", Log.Bucket.SKIPPED);
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.getCharityAccount(ownerUserId));
            if (!FarmLog.memoOk(jo)) {
                // 查询失败不是「今日已捐」，记失败
                Log.reportTask("公益捐蛋记录查询", false);
                return false;
            }
            JSONArray charityRecords = jo.getJSONArray("charityRecords");
            if (charityRecords.length() == 0) {
                return true;
            }
            jo = charityRecords.getJSONObject(0);
            long charityTime = jo.optLong("charityTime", System.currentTimeMillis());
            if (TimeUtil.isLessThanNowOfDays(charityTime)) {
                return true;
            }
            Status.flagToday(FLAG_CHARITY_DONATION_DONE);
            Log.reportTask("公益捐蛋", Log.Bucket.SKIPPED);
        } catch (Throwable t) {
            Log.reportTask("公益捐蛋记录查询", false);
            Log.err(TAG, "canDonationToday err:", t);
        }
        return false;
    }

    /** @return SUCCESS 本轮真打完；SKIPPED 进去发现今日已满/已达三级；FAILED 查询/上报被拒、轮次超限、异常 */
    private Log.Bucket recordFarmGame(GameType gameType) {
        try {
            // remainingGameCount 由服务端下发，一直回正值就会每 2s 无限刷一遍；
            // 加轮次上限，正常对局次数远小于此值
            int loopCount = 0;
            do {
                if (++loopCount > MAX_GAME_ROUNDS) {
                    FarmLog.runtime("小鸡乐园🎮游玩次数超过上限，本轮停止");
                    break;
                }
                try {
                    JSONObject jo = new JSONObject(AntFarmRpcCall.initFarmGame(gameType.name()));
                    if (!FarmLog.memoOk(jo)) {
                        return Log.Bucket.FAILED;
                    }
                    if (jo.getJSONObject("gameAward").getBoolean("level3Get")) {
                        return Log.Bucket.SKIPPED;
                    }
                    if (jo.optInt("remainingGameCount", 1) == 0) {
                        return Log.Bucket.SKIPPED;
                    }
                    jo = new JSONObject(AntFarmRpcCall.recordFarmGame(gameType.name()));
                    if (!FarmLog.memoOk(jo)) {
                        return Log.Bucket.FAILED;
                    }
                    JSONArray awardInfos = jo.getJSONArray("awardInfos");
                    StringBuilder award = new StringBuilder();
                    for (int i = 0; i < awardInfos.length(); i++) {
                        JSONObject awardInfo = awardInfos.getJSONObject(i);
                        award.append(awardInfo.getString("awardName")).append("*").append(awardInfo.getInt("awardCount"));
                        // 奖励名是服务端给的人话名，按名分币种，不猜单位
                        Log.addReward(awardInfo.getString("awardName"), awardInfo.getInt("awardCount"));
                    }
                    if (jo.has("receiveFoodCount")) {
                        award.append(";肥料*").append(jo.getString("receiveFoodCount"));
                        try {
                            Log.addReward("肥料", Math.round(Double.parseDouble(jo.getString("receiveFoodCount"))));
                        } catch (Throwable ignored) {
                        }
                    }
                    FarmLog.result("小鸡乐园🎮游玩[" + gameType.gameName() + "]#获得[" + award + "]");
                    if (jo.optInt("remainingGameCount", 0) > 0) {
                        continue;
                    }
                    return Log.Bucket.SUCCESS;
                } finally {
                    TimeUtil.sleep(2000);
                }
            } while (true);
        } catch (Throwable t) {
            Log.err(TAG, "recordFarmGame err:", t);
        }
        return Log.Bucket.FAILED;
    }


    private void processFeedTaskLists() {
        if (!unitSelected(receiveFarmTaskAward) || !switchOn(receiveFarmTaskAward)) return;
        listFarmTask(TaskStatus.TODO);
        if (!awardTroughFullThisRun) listFarmTask(TaskStatus.FINISHED);
    }

    private boolean isFoodStockFull() {
        if (foodStockLimit <= 0) return false;
        int margin = 90;
        if (farmFoodFullCustomEnabled != null && Boolean.TRUE.equals(farmFoodFullCustomEnabled.getValue())) {
            Integer configured = farmFoodFullMargin.getValue();
            margin = configured == null ? 90 : configured;
        }
        if (margin <= 0) return false;
        return foodStock >= Math.max(0, foodStockLimit - margin);
    }

    private boolean isFarmGameTime() {
        try {
            if (farmGameTime == null || farmGameTime.getValue() == null) return false;
            long now = System.currentTimeMillis();
            for (String time : farmGameTime.getValue()) {
                if (TimeUtil.checkInTimeRange(now, time)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean ensureFarmGameCompletedBeforeConsume() {
        // 弹窗轮没选改分：做面包不顺带改分，也不被没选的改分挡住
        if (popupRound() && !unitSelected(recordFarmGame)) return true;
        if (!switchOn(recordFarmGame)) return true;
        if (farmGameCompletedThisRun) return true;
        if (!isFarmGameTime()) {
            farmGameCompletedThisRun = true;
            Log.configItemSkipped("游戏改分", "recordFarmGame", "不在游戏时间范围内");
            return true;
        }
        if (!isFoodStockFull()) {
            // margin=0表示不限制：不因未满挡消耗（修原实现恒false挡做面包的坑）
            if (farmFoodFullCustomEnabled != null && Boolean.TRUE.equals(farmFoodFullCustomEnabled.getValue())
                    && farmFoodFullMargin.getValue() != null && farmFoodFullMargin.getValue() <= 0) {
                farmGameCompletedThisRun = true;
                Log.configItemSkipped("游戏改分", "recordFarmGame", "满饲料余量设为0（不限制），本轮不改分");
                return true;
            }
            FarmLog.runtime("饲料未满[" + foodStock + "/" + foodStockLimit + "g]，不执行游戏改分");
            Log.configItemSkipped("游戏改分", "recordFarmGame",
                    "饲料未满[" + foodStock + "/" + foodStockLimit + "g]");
            return false;
        }
        boolean[] result = {false};
        Log.configItem("游戏改分", "recordFarmGame", () -> {
            // 重试合并定论：打成过的游戏下一轮进去会是「已满」，别让跳过覆盖成功
            Set<String> played = new HashSet<>();
            GameType[] games = {GameType.starGame, GameType.jumpGame, GameType.flyGame, GameType.hitGame};
            for (int attempt = 1; attempt <= 3; attempt++) {
                FarmLog.runtime("游戏改分开始（第" + attempt + "/3次）");
                boolean ok = true;
                for (GameType game : games) {
                    Log.Bucket bucket = recordFarmGame(game);
                    if (bucket == Log.Bucket.SUCCESS) {
                        played.add(game.name());
                    }
                    if (bucket == Log.Bucket.SUCCESS || !played.contains(game.name())) {
                        Log.reportTask("游戏改分::" + game.name(), bucket);
                    }
                    ok &= bucket != Log.Bucket.FAILED;
                }
                if (ok) {
                    farmGameCompletedThisRun = true;
                    FarmLog.runtime("游戏改分已完成");
                    result[0] = true;
                    return;
                }
                FarmLog.runtime("游戏改分未完成（第" + attempt + "/3次）");
                TimeUtil.sleep(1500);
            }
            FarmLog.runtime("游戏改分连续三次未完成，本轮停止做面包等消耗");
        });
        return result[0];
    }

    private void listFarmTask(TaskStatus Mode) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listFarmTask());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("饲料任务查询", "饲料任务查询", "饲料任务查询", "listFarmTask", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONObject signList = jo.getJSONObject("signList");
            if (sign(signList)) {
                TimeUtil.sleep(1000);
            }
            JSONArray ja = jo.getJSONArray("farmTaskList");
            for (int i = 0; i < ja.length(); i++) {
                // 本轮已遇 102（服务端繁忙）时不再继续领奖，留到下一轮再试
                if (farmTaskAwardBusy) {
                    Log.reportTask("饲料任务剩余待领", Log.Bucket.PENDING);
                    break;
                }
                // 槽已满：后续任务同样领不下，逐个请求只会被拒（提示已在置位时打过，这里不再重复）
                if (awardTroughFullThisRun) {
                    Log.reportTask("饲料任务剩余待领", Log.Bucket.PENDING);
                    break;
                }
                jo = ja.getJSONObject(i);
                TaskStatus taskStatus = TaskStatus.valueOf(jo.getString("taskStatus"));
                String title = jo.getString("title");
                //黑名单只限制「自动去做」，不限制「手动完成后领奖」；
                //但必须遵守本次 Mode：调用方 TODO/FINISHED 各跑一趟，不判 Mode 会重复领同一个任务
                String taskKey = "farm::task::" + jo.optString("bizKey", jo.optString("taskId", title));
                if (AntFarmDoFarmTaskList.getValue().contains(title)) {
                    if (taskStatus == TaskStatus.FINISHED && Mode == TaskStatus.FINISHED) {
                        receiveFarmTaskAward(jo);
                    } else if (taskStatus == TaskStatus.TODO) {
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    }
                    continue;
                }
                if (taskStatus == TaskStatus.RECEIVED) {
                    Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    continue;
                }
                if (taskStatus != Mode) {
                    continue;
                }
                String targetUrl = jo.optString("targetUrl", jo.optString("taskJumpUrl", jo.optString("link", "")));
                String bizKey = jo.optString("bizKey", jo.optString("taskId"));
                boolean gameLike = bizKey.contains("GAME") || bizKey.toUpperCase().contains("HEART_DONAT")
                        || (title + jo.optString("desc", "")).contains("玩游戏得")
                        || (title + jo.optString("desc", "")).contains("去玩");
                if (taskStatus == TaskStatus.TODO && gameLike && !targetUrl.isEmpty()
                        && enableLinkGameTask != null && Boolean.TRUE.equals(enableLinkGameTask.getValue())
                        && LinkTaskAlternative.handleGameTask(new LinkTaskAlternative.GameTask(
                        "AntFarmDoFarmTaskList", title, jo.optString("desc", ""), targetUrl, taskStatus.name())
                        .bizKey(bizKey)
                        .rights(jo.optInt("rightsTimes"), jo.optInt("rightsTimesLimit"))
                        .taskSceneCode(jo.optString("sceneCode", "ANTFARM"))
                        .scene(jo.optString("sceneCode", "ANTFARM"), "ANTFARM"))) {
                    Log.reportTask(taskKey, true);
                    receiveFarmTaskAward(jo);
                    TimeUtil.sleep(1000);
                    continue;
                }
                if (taskStatus == TaskStatus.TODO && !doFarmTask(jo)) {
                    continue;
                }
                if (taskStatus == TaskStatus.FINISHED && !receiveFarmTaskAward(jo)) {
                    continue;
                }
                TimeUtil.sleep(1000);
            }
        } catch (Throwable t) {
            Log.err(TAG, "listFarmTask err:", t);
        }
    }

    private Boolean sign(JSONObject SignList) {
        // 饲料签到是当日已完成标记：强制选饲料任务时绕过，服务端 signed 状态兜底
        if (doneToday("farm::sign", "receiveFarmTaskAward")) {
            if (!farmSignReported) {
                farmSignReported = true;
                Log.reportTask("庄园签到", Log.Bucket.SKIPPED);
            }
            return false;
        }
        boolean signed = false;
        try {
            String currentSignKey = SignList.getString("currentSignKey");
            JSONArray signList = SignList.getJSONArray("signList");
            for (int i = 0; i < signList.length(); i++) {
                JSONObject jo = signList.getJSONObject(i);
                if (!currentSignKey.equals(jo.getString("signKey"))) {
                    continue;
                }
                if (jo.optBoolean("signed")) {
                    FarmLog.runtime("庄园今日已签到");
                    signed = true;
                    if (!farmSignReported) {
                        farmSignReported = true;
                        Log.reportTask("庄园签到", Log.Bucket.SKIPPED);
                    }
                    return false;
                }
                int awardCount = jo.getInt("awardCount");
                if (awardCount + foodStock > foodStockLimit) {
                    // 仓满签不下：待处理，消耗掉饲料后下一轮还能签
                    if (!farmSignReported) {
                        farmSignReported = true;
                        Log.reportTask("庄园签到", Log.Bucket.PENDING);
                    }
                    return false;
                }
                int currentContinuousCount = jo.getInt("currentContinuousCount");
                jo = new JSONObject(AntFarmRpcCall.sign());
                if (FarmLog.memoOk(jo)) {
                    foodStock = jo.getInt("foodStock");
                    FarmLog.result("饲料任务📅签到[坚持" + currentContinuousCount + "天]#获得[" + awardCount + "g饲料]");
                    signed = true;
                    farmSignReported = true;
                    Log.reportTask("庄园签到", true);
                    Log.addReward("饲料g", awardCount);
                    return true;
                }
                if (!farmSignReported) {
                    farmSignReported = true;
                    Log.reportTask("庄园签到", false);
                }
                return false;
            }
            if (!farmSignReported) {
                farmSignReported = true;
                Log.reportTask("庄园签到", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "sign err:", t);
        } finally {
            if (signed) {
                Status.flagToday("farm::sign");
            }
        }
        return false;
    }

    /**
     * 行为伪造：取视频 → 上报播放 → 等 15 秒 → 触发完成。
     * <p>结论按 {@link Outcome} 分类，交由 {@link TaskAttemptPolicy} 决定当天是否再试。
     */
    private Outcome doVideoTask(String title) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryTabVideoUrl());
            if (!FarmLog.memoOk(jo)) {
                //检查并标记黑名单任务
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList", title, jo);
                return retryableOrUnable(jo);
            }
            String videoUrl = jo.getString("videoUrl");
            String contentId = videoUrl.substring(videoUrl.indexOf("&contentId=") + 1, videoUrl.indexOf("&refer"));
            jo = new JSONObject(AntFarmRpcCall.videoDeliverModule(contentId));
            if (jo.optBoolean("success")) {
                TimeUtil.sleep(15100);
                jo = new JSONObject(AntFarmRpcCall.videoTrigger(contentId));
                if (jo.optBoolean("success")) {
                    return Outcome.DONE;
                }
            }
            FarmLog.diagnose("饲料任务 · 视频任务", "videoTrigger", jo,
                    "按可重试/做不了定论，黑名单判定照旧", FarmLog.expectedBusiness(jo),
                    "任务=" + title);
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList", title, jo);
            return retryableOrUnable(jo);
        } catch (Throwable t) {
            Log.err(TAG, "doVideoTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 临时故障（102/限流/异常）按可重试处理，其余按做不了 */
    private Outcome retryableOrUnable(JSONObject jo) {
        return MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo) ? Outcome.RETRY : Outcome.UNABLE;
    }

    /** 视频任务的普通完成尝试：饲料任务的通用申报接口对它无效，失败即交给行为伪造（doVideoTask）接手 */
    private Outcome attemptVideoTask(String title, String bizKey) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.doFarmTask(bizKey));
            //检查并标记黑名单任务（此处是庄园饲料任务，应写入饲料黑名单而非抽抽乐）
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList", title, jo);
            if (FarmLog.resultCodeOk(jo)) {
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
        } catch (Throwable t) {
            Log.err(TAG, "attemptVideoTask err:", t);
            return Outcome.RETRY;
        }
        return Outcome.UNSUPPORTED;
    }

    /** 饲料任务普通完成尝试：完成与否以任务列表为准（probeFarmStatus 复核），故此处只转译响应。
     * 0.1891：走共用包 HandleTaskCall.doFarmTask(bizKey, taskSceneCode)——XR 的
     * AlipayThirdJumpTask.js doFarmTask 体含 taskSceneCode（requestType RPC）；单参版
     *（NORMAL、无 taskSceneCode）被服务端 400000040 拒。taskSceneCode 取法（XR 抠出）：
     * 任务 targetUrl 的 taskSceneCode 参数（点淘任务实证），没有时用 XR 浏览执行器字面量
     * 'ANTFARM_FOOD_TASK'（AntFarm.js 4945 行 doFarmTask(taskId, 'ANTFARM_FOOD_TASK')；
     * 228 个庄园任务里 bizKey 与 taskId 全相等，故 bizKey 可直接当第一参）。 */
    private Outcome attemptFarmTask(String title, String bizKey, String taskSceneCode) {
        try {
            JSONObject jo = HandleTaskCall.doFarmTask(bizKey, taskSceneCode);
            //检查并标记黑名单任务（此处是庄园饲料任务，应写入饲料黑名单而非抽抽乐）
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList", title, jo);
            if (FarmLog.resultCodeOk(jo)) {
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, taskSceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "attemptFarmTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉庄园饲料任务列表，按 bizKey 匹配该任务当前状态。 */
    private TaskAttemptPolicy.ProbeResult probeFarmStatus(String bizKey) {
        return TaskAttemptPolicy.probeByList(TAG, AntFarmRpcCall::listFarmTask, "farmTaskList",
                jo -> FarmLog.memoOk(jo),
                t -> bizKey.equals(t.optString("bizKey")) ? t.optString("taskStatus") : null);
    }

    private Boolean doAnswerTask(String title) {
        try {
            JSONObject jo = new JSONObject(DadaDailyRpcCall.home("100"));
            if (!FarmLog.resultCodeOk(jo)) {
                //检查并标记黑名单任务
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList", title, jo);
                Log.reportTask("庄园答题", false);
                return false;
            }
            JSONObject question = jo.getJSONObject("question");
            long questionId = question.getLong("questionId");
            JSONArray labels = question.getJSONArray("label");
            if (labels.length() == 0) {
                FarmLog.runtime("庄园答题跳过：选项为空");
                Log.reportTask("庄园答题", false);
                return false;
            }
            // title 用 optString：缺该字段时不应让整条答题失败（AI 仍可凭选项作答）
            String answer = AnswerAI.getAnswer(question.optString("title"), JsonUtil.jsonArrayToList(labels));
            jo = new JSONObject(DadaDailyRpcCall.submit("100", answer, questionId));
            if (!FarmLog.resultCodeOk(jo)) {
                //检查并标记黑名单任务
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList", title, jo);
                Log.reportTask("庄园答题", false);
                return false;
            }
            JSONObject extInfo = jo.getJSONObject("extInfo");
            boolean correct = jo.getBoolean("correct");
            AnswerAI.reportResult(question.optString("title"), JsonUtil.jsonArrayToList(labels), answer, correct, "庄园答题");
            String award = extInfo.getString("award");
            Log.taskResult("庄园答题", correct, correct ? award + "g饲料" : "答错，不计奖励");
            if (correct) {
                try { Log.addReward("饲料g", Math.round(Double.parseDouble(award))); } catch (Throwable ignored) {}
            }
            if (jo.has("operationConfigList")) {
                JSONArray operationConfigList = jo.getJSONArray("operationConfigList");
                savePreviewQuestion(operationConfigList);
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "doAnswerTask err:", t);
        }
        return false;
    }

    private void savePreviewQuestion(JSONArray operationConfigList) {
        try {
            for (int i = 0; i < operationConfigList.length(); i++) {
                JSONObject jo = operationConfigList.getJSONObject(i);
                String type = jo.getString("type");
                if (Objects.equals(type, "PREVIEW_QUESTION")) {
                    String question = jo.getString("title");
                    JSONArray ja = new JSONArray(jo.getString("actionTitle"));
                    java.util.List<String> options = new java.util.ArrayList<>();
                    String correctTitle = null;
                    for (int j = 0; j < ja.length(); j++) {
                        jo = ja.getJSONObject(j);
                        options.add(jo.getString("title"));
                        if (jo.getBoolean("correct")) {
                            correctTitle = jo.getString("title");
                            TokenConfig.saveAnswer(question, correctTitle);
                        }
                    }
                    // 预览正确答案同时落本地题库（带选项集+来源），受题库开关控制
                    if (correctTitle != null) {
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.savePreview(
                                question, options, correctTitle, "庄园预览");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "saveAnswerList err:", t);
        }
    }

    private Boolean doFarmTask(JSONObject task) {
        boolean isDoTask = false;
        try {
            String title = task.getString("title");
            String bizKey = task.getString("bizKey");
            String taskId = task.optString("taskId");
            // 诊断：多阶段游戏任务的 bizKey 仅在运行时由服务端下发，App 未写死中文名，
            // 单独打印 title 便于定位具体是哪个小游戏（命中 1009 风控前也能看到）
            if (bizKey.contains("multistage_gametask")) {
                FarmLog.runtime("庄园多阶段游戏任务🎮[" + title + "]");
            }
            if (bizKey.contains("HEART_DONAT") || bizKey.equals("BAIDUJS_202512")) {
                Log.reportTask("farm::task::" + bizKey, Log.Bucket.SKIPPED);
                return false;
            }
            // 按稳定 taskId 分派（2026-09-22 抓包实测）：
            //   视频任务 taskId="VIDEO_TASK"、答题任务 taskId="ANSWER"
            // 注意视频任务的标题实际是「看庄园小视频」——原先写的是 equals("庄园小视频")，
            // 少一个"看"字，导致这两类任务**从来没有走对过接口**（一直落到通用 doFarmTask 分支）
            if ("VIDEO_TASK".equals(taskId)) {
                // 视频任务：普通申报接口做不了，必须把"观看行为"伪造出来（见 doVideoTask）。
                // 完成判定以任务列表为准（探针复核），响应不可信。
                // 由 TaskAttemptPolicy 管节流与失败分类：同一天同一任务只伪造一次，失败不再每轮白等 15 秒
                Outcome outcome = TaskAttemptPolicy.handle("farm::video::" + title, title, null,
                        () -> attemptVideoTask(title, bizKey), FarmLog::result,
                        new TaskAttemptPolicy.Site("AntFarmDoFarmTaskList", "庄园饲料任务", bizKey, "",
                                TaskAlternative.DEFAULT_VERSION,
                                () -> doVideoTask(title) == Outcome.DONE,
                                (k) -> probeFarmStatus(bizKey)));
                isDoTask = outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
            } else if ("ANSWER".equals(taskId)) {
                isDoTask = doAnswerTask(title);
            } else {
                // 0.1891：taskSceneCode 取 targetUrl 的 taskSceneCode 参数，没有时用
                // XR 浏览执行器字面量 'ANTFARM_FOOD_TASK'；走两参版 doFarmTask。
                String taskSceneCode = HandleTaskCall.urlParamDeep(task.optString("targetUrl"), "taskSceneCode");
                if (taskSceneCode == null || taskSceneCode.isEmpty()) {
                    taskSceneCode = "ANTFARM_FOOD_TASK";
                }
                final String sceneCodeArg = taskSceneCode;
                // 完成判定以任务列表为准，不以 doFarmTask 响应为准（见 TaskAttemptPolicy）
                Outcome outcome = TaskAttemptPolicy.handle("farm::task::" + bizKey, title, null,
                        () -> attemptFarmTask(title, bizKey, sceneCodeArg), FarmLog::result,
                        new TaskAttemptPolicy.Site("AntFarmDoFarmTaskList", "庄园饲料任务", bizKey, "",
                                (k) -> probeFarmStatus(bizKey)));
                isDoTask = outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
            }

            if (isDoTask) {
                FarmLog.runtime("饲料任务🧾完成[" + title + "]");
            } else {
            }
        } catch (Throwable t) {
            Log.err(TAG, "doFarmTask err:", t);
        }
        return isDoTask;
    }

    private Boolean receiveFarmTaskAward(JSONObject task) {
        try {
            String taskId = task.getString("taskId");
            String awardType = task.optString("awardType", "");
            int awardCount = task.optInt("awardCount", 0);
            // 申报/领奖同键：做成又领到还是一个任务，领奖失败搬失败桶，不双计
            String claimKey = "farm::task::" + task.optString("bizKey", taskId);
            if (Objects.equals(awardType, "ALLPURPOSE")) {
                if (awardCount + foodStock > foodStockLimit) {
                    unReceiveTaskAward++;
                    // 仓满领不下，喂完鸡还会再试（checkUnReceiveTaskAward），先记待处理
                    Log.reportTask(claimKey, Log.Bucket.PENDING);
                    return false;
                }
            }
            JSONObject jo = new JSONObject(AntFarmRpcCall.receiveFarmTaskAward(taskId));
            if (!FarmLog.memoOk(jo)) {
                // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
                if (TaskAward.confirmReceivedOrBlackList("饲料领取🎖️任务",
                        k -> probeFarmStatus(task.optString("bizKey")), task.optString("bizKey"),
                        task.optString("title", ""),
                        () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDoFarmTaskList",
                                task.optString("title", ""), jo),
                        msg -> FarmLog.result(msg))) {
                    // 列表确认已领到，但失败回包没给可信克数：只记任务
                    Log.reportTask(claimKey, true);
                    return true;
                }
                // 服务端繁忙(102)：本轮不再继续领其余任务，避免整轮反复白刷（请求本身已经发出过）
                if (MessageUtil.isServerBusy(jo) && !farmTaskAwardBusy) {
                    farmTaskAwardBusy = true;
                    FarmLog.runtime("服务端繁忙🌧️本轮跳过剩余饲料任务领取");
                }
                // 槽已满(331)：与具体任务无关，继续领只会逐个被拒
                if (CODE_FEED_TROUGH_FULL.equals(jo.optString("resultCode")) && !awardTroughFullThisRun) {
                    awardTroughFullThisRun = true;
                    FarmLog.runtime("饲料槽已满，本轮跳过剩余饲料任务领取");
                }
                Log.reportTask(claimKey, MessageUtil.isServerBusy(jo)
                        || CODE_FEED_TROUGH_FULL.equals(jo.optString("resultCode"))
                        ? Log.Bucket.PENDING : Log.Bucket.FAILED);
                return false;
            }
            if (awardType.equals("ALLPURPOSE")) {
                add2FoodStock(awardCount);
                String title = task.optString("title", "");
                FarmLog.result("饲料领取🎖️任务[" + title + "]奖励#获得[" + awardCount + "g]");
                Log.reportTask(claimKey, true);
                Log.addReward("饲料g", awardCount);
                return true;
            }
            // 非饲料奖励原代码不打日志也回 false，但服务端已确认领取：记任务，币种只有代码名不猜收益
            Log.reportTask(claimKey, true);
        } catch (Throwable t) {
            Log.err(TAG, "receiveFarmTaskAward err:", t);
        }
        return false;
    }

    private void checkUnReceiveTaskAward() {
        // 补领归饲料任务：弹窗轮没选饲料任务时，投喂/帮喂不顺带补领
        if (unReceiveTaskAward > 0 && unitSelected(receiveFarmTaskAward)) {
            // 计数来自 receiveFarmTaskAward：奖励会撑破饲料仓（awardCount + foodStock > foodStockLimit），
            // 服务端拒收。说清是"仓满领不下"，而不是含糊的"还有待领取"
            FarmLog.result("饲料仓已满[" + foodStock + "/" + foodStockLimit + "g]#"
                    + unReceiveTaskAward + "个任务的饲料奖励暂无法领取");
            unReceiveTaskAward = 0;
            // 喂完鸡后的补领仍归饲料任务配置项（同 code 累计），别游离到分组层
            Log.configItem("饲料任务及奖励", "receiveFarmTaskAward", () -> listFarmTask(TaskStatus.FINISHED));
        }
    }

    private void feedAnimal(String farmId) {
        if (feedTroughFullThisRun) {
            Log.reportTask("投喂小鸡", Log.Bucket.SKIPPED);
            return;
        }
        try {
            syncAnimalStatus(ownerFarmId);
            if (foodStock < 180) {
                FarmLog.runtime("剩余饲料不足以投喂小鸡");
                Log.reportTask("投喂小鸡", Log.Bucket.SKIPPED);
                return;
            }
            JSONObject jo = new JSONObject(AntFarmRpcCall.feedAnimal(farmId));
            boolean ok = FarmLog.memoOk(jo);
            if (!ok && CODE_FEED_TROUGH_FULL.equals(jo.optString("resultCode"))) {
                // 服务端回读：饲料槽已满，本轮不再投喂 (下一轮再看)
                feedTroughFullThisRun = true;
                FarmLog.runtime("投喂小鸡⏭️饲料槽已满，本轮不再投喂");
                Log.reportTask("投喂小鸡", Log.Bucket.SKIPPED);
                return;
            }
            if (ok) {
                int feedFood = foodStock - jo.getInt("foodStock");
                add2FoodStock(-feedFood);
                FarmLog.result("投喂小鸡🥣消耗[" + feedFood + "g]#剩余[" + foodStock + "g饲料]");
                Log.reportTask("投喂小鸡", true);
                Log.addSpending("饲料g", Math.max(feedFood, 0));
                if (unitSelected(useAccelerateTool) && useAccelerateTool.isRawOn()) {
                    TimeUtil.sleep(1000);
                    // 喂完顺手加速：计数记在投喂项下，不嵌套包加速卡配置项；
                    // 弹窗轮只选投喂不顺带加速卡，须同时选加速卡
                    useAccelerateTool();
                }
            } else {
                Log.reportTask("投喂小鸡", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "feedAnimal err:", t);
        } finally {
            long updateTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
            String taskId = "UPDATE|FA|" + farmId;
            addChildTask(new ChildModelTask(taskId, "UPDATE", this::autoFeedAnimal, updateTime));
        }
    }

    private void listFarmTool() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listFarmTool());
            if (!FarmLog.memoOk(jo)) {
                return;
            }
            JSONArray jaToolList = jo.getJSONArray("toolList");
            farmTools = new FarmTool[jaToolList.length()];
            for (int i = 0; i < jaToolList.length(); i++) {
                jo = jaToolList.getJSONObject(i);
                farmTools[i] = new FarmTool();
                farmTools[i].toolId = jo.optString("toolId", "");
                farmTools[i].toolType = ToolType.valueOf(jo.getString("toolType"));
                farmTools[i].toolCount = jo.getInt("toolCount");
                farmTools[i].toolHoldLimit = jo.optInt("toolHoldLimit", 20);
            }
        } catch (Throwable t) {
            Log.err(TAG, "listFarmTool err:", t);
        }
    }

    private void useAccelerateTool() {
        if (!Status.canUseAccelerateToolToday()) {
            reportToolTask(ToolType.ACCELERATETOOL, Log.Bucket.SKIPPED);
            return;
        }
        syncAnimalStatus(ownerFarmId);
        if ((!useAccelerateToolOptions.getValue().contains("useAccelerateToolContinue") && AnimalBuff.ACCELERATING.name().equals(ownerAnimal.animalBuff)) || (useAccelerateToolOptions.getValue().contains("useAccelerateToolWhenMaxEmotion") && finalScore != 100)) {
            reportToolTask(ToolType.ACCELERATETOOL, Log.Bucket.SKIPPED);
            return;
        }
        double consumeSpeed = 0d;
        double foodHaveEatten = 0d;
        long nowTime = System.currentTimeMillis() / 1000;
        for (Animal animal : animals) {
            if (animal.masterFarmId.equals(ownerFarmId)) {
                consumeSpeed = animal.consumeSpeed;
            }
            foodHaveEatten += animal.consumeSpeed * (nowTime - animal.startEatTime / 1000);
        }
        // consumeSpeed: g/s
        // AccelerateTool: -1h = -60m = -3600s
        while (foodInTrough - foodHaveEatten >= consumeSpeed * 3600 && useFarmTool(ownerFarmId, ToolType.ACCELERATETOOL)) {
            TimeUtil.sleep(1000);
            foodHaveEatten += consumeSpeed * 3600;
            Status.useAccelerateToolToday();
            if (!Status.canUseAccelerateToolToday()) {
                break;
            }
            if (!useAccelerateToolOptions.getValue().contains("useAccelerateToolContinue")) {
                break;
            }
        }
        if (!toolsReported.contains(ToolType.ACCELERATETOOL.name())) {
            // 食槽余量不够一小时，本轮没到用卡的时候
            reportToolTask(ToolType.ACCELERATETOOL, Log.Bucket.SKIPPED);
        }
    }

    private Boolean useFarmTool(String targetFarmId, ToolType toolType) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listFarmTool());
            if (!FarmLog.memoOk(jo)) {
                reportToolTask(toolType, Log.Bucket.FAILED);
                return false;
            }
            JSONArray jaToolList = jo.getJSONArray("toolList");
            for (int i = 0; i < jaToolList.length(); i++) {
                jo = jaToolList.getJSONObject(i);
                if (!toolType.name().equals(jo.getString("toolType"))) {
                    continue;
                }
                int toolCount = jo.optInt("toolCount");
                if (toolCount == 0) {
                    reportToolTask(toolType, Log.Bucket.SKIPPED);
                    return false;
                }
                String toolId = jo.optString("toolId");
                jo = new JSONObject(AntFarmRpcCall.useFarmTool(targetFarmId, toolId, toolType.name()));
                if (FarmLog.memoOk(jo)) {
                    FarmLog.result("使用道具🎭[" + toolType.nickName() + "]#剩余" + (toolCount - 1) + "张");
                    reportToolTask(toolType, Log.Bucket.SUCCESS);
                    Log.addSpending(toolType.nickName() + "张", 1);
                    return true;
                } else if (Objects.equals("3D16", jo.optString("resultCode"))) {
                    Status.flagToday("farm::useFarmToolLimit::" + toolType);
                    reportToolTask(toolType, Log.Bucket.SKIPPED);
                } else {
                    reportToolTask(toolType, Log.Bucket.FAILED);
                }
                break;
            }
            if (!toolsReported.contains(toolType.name())) {
                reportToolTask(toolType, Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "useFarmTool err:", t);
        }
        return false;
    }

    private void feedFriend() {
        beginMerged("帮喂小鸡");
        try {
            Map<String, Integer> feedFriendAnimalMap = feedFriendAnimalList.getValue();
            for (Map.Entry<String, Integer> entry : feedFriendAnimalMap.entrySet()) {
                String userId = entry.getKey();
                if (userId.equals(UserIdMap.getCurrentUid())) {
                    continue;
                }
                if (!Status.canFeedFriendToday(userId, entry.getValue())) {
                    continue;
                }
                JSONObject jo = new JSONObject(AntFarmRpcCall.enterFarm("", userId));
                if (!FarmLog.memoOk(jo)) {
                    FarmLog.diagnose("帮喂小鸡 · 进好友庄园", "enterFarm", jo, "继续下一位好友",
                            FarmLog.expectedBusiness(jo), "好友=" + UserIdMap.getMaskName(userId));
                    addMerged("帮喂小鸡", Log.Bucket.FAILED);
                    continue;
                }
                jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO");
                String friendFarmId = jo.getString("farmId");
                int foodInTrough = jo.optInt("foodInTrough", 0);
                
                // 食槽为空时帮喂
                if (foodInTrough == 0) {
                    JSONArray jaAnimals = jo.getJSONArray("animals");
                    for (int j = 0; j < jaAnimals.length(); j++) {
                        JSONObject animal = jaAnimals.getJSONObject(j);
                        String masterFarmId = animal.getString("masterFarmId");
                        
                        // 只处理好友自己的小鸡
                        if (masterFarmId.equals(friendFarmId)) {
                            // 检查小鸡是否太小
                            if (animal.optBoolean("littleChick", false)) {
                                FarmLog.runtime("跳过帮喂：好友的小鸡太小");
                                break;
                            }
                            
                            JSONObject animalStatusVO = animal.getJSONObject("animalStatusVO");
                            String animalInteractStatus = animalStatusVO.getString("animalInteractStatus");
                            String animalFeedStatus = animalStatusVO.getString("animalFeedStatus");
                            
                            // 好友自己的小鸡在家且饥饿 → 帮喂
                            if (AnimalInteractStatus.HOME.name().equals(animalInteractStatus) 
                                && AnimalFeedStatus.HUNGRY.name().equals(animalFeedStatus)) {
                                feedFriendAnimal(friendFarmId, "帮喂小鸡");
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "feedFriend err:", t);
        } finally {
            endMerged("帮喂小鸡", "帮喂小鸡");
        }
    }

    private void feedFriendAnimal(String friendFarmId, String mergedKey) {
        // 当日帮喂总数已达上限（服务端 391 已记录）时直接跳过，避免逐个好友白跑请求
        if (limitFlagToday(Status.FLAG_FEED_FRIEND_ANIMAL_LIMIT)) {
            FarmLog.runtime("今日帮喂次数已达上限🥣，跳过喂养");
            addMerged(mergedKey, Log.Bucket.SKIPPED);
            return;
        }
        try {
            String userId = AntFarmRpcCall.farmId2UserId(friendFarmId);
            String maskName = UserIdMap.getMaskName(userId);
            FarmLog.runtime("[" + maskName + "]的小鸡在挨饿");
            if (foodStock < 180) {
                FarmLog.runtime("喂鸡饲料不足");
                checkUnReceiveTaskAward();
                if (foodStock < 180) {
                    addMerged(mergedKey, Log.Bucket.SKIPPED);
                    return;
                }
            }
            String groupId = null;
            if (family.getValue()) {
                groupId = getFamilyGroupId(userId);
                if (StringUtil.isEmpty(groupId) || !Objects.equals(ownerGroupId, groupId)) {
                    groupId = null;
                }
            }
            if (feedFriendAnimalRpc(friendFarmId, groupId)) {
                String s = StringUtil.isEmpty(groupId) ? "帮喂小鸡🥣帮喂好友" : "亲密家庭🏠帮喂成员";
                s = s + "[" + maskName + "]" + "的小鸡#剩余[" + foodStock + "g饲料]";
                FarmLog.runtime(s);
                Status.feedFriendToday(AntFarmRpcCall.farmId2UserId(friendFarmId));
                addMerged(mergedKey, Log.Bucket.SUCCESS);
            } else {
                addMerged(mergedKey,
                        limitFlagToday(Status.FLAG_FEED_FRIEND_ANIMAL_LIMIT)
                                ? Log.Bucket.SKIPPED : Log.Bucket.FAILED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "feedFriendAnimal err:", t);
        }
    }

    private Boolean feedFriendAnimalRpc(String friendFarmId, String groupId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.feedFriendAnimal(friendFarmId, groupId));
            if (!FarmLog.memoOk(jo)) {
                if (Objects.equals("391", jo.optString("resultCode"))) {
                    Status.flagToday(Status.FLAG_FEED_FRIEND_ANIMAL_LIMIT);
                }
                return false;
            }
            int feedFood = foodStock - jo.getInt("foodStock");
            if (feedFood > 0) {
                add2FoodStock(-feedFood);
                Log.addSpending("饲料g", feedFood);
                return true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "feedFriendAnimal err:", t);
        }
        return false;
    }

    private void notifyFriend() {
        beginMerged("通知赶鸡");
        if (foodStock >= foodStockLimit) {
            Log.reportTask("通知赶鸡", Log.Bucket.SKIPPED);
            return;
        }
        try {
            boolean hasNext = false;
            int pageStartSum = 0;
            String s;
            JSONObject jo;
            do {
                s = AntFarmRpcCall.rankingList(pageStartSum);
                jo = new JSONObject(s);
                if (!FarmLog.memoOk(jo)) {
                    FarmLog.fail("通知赶鸡排行查询", "通知赶鸡排行查询", "通知赶鸡排行查询", "rankingList", jo,
                            "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                    break;
                }
                hasNext = jo.getBoolean("hasNext");
                JSONArray jaRankingList = jo.getJSONArray("rankingList");
                pageStartSum += jaRankingList.length();
                for (int i = 0; i < jaRankingList.length(); i++) {
                    jo = jaRankingList.getJSONObject(i);
                    String userId = jo.getString("userId");
                    String userName = UserIdMap.getMaskName(userId);
                    boolean isNotifyFriend = notifyFriendList.getValue().contains(userId);
                    if (notifyFriendType.getValue() != NotifyFriendType.NOTIFY) {
                        isNotifyFriend = !isNotifyFriend;
                    }
                    if (!isNotifyFriend || userId.equals(UserIdMap.getCurrentUid())) {
                        continue;
                    }
                    boolean starve = jo.has("actionType") && "starve_action".equals(jo.getString("actionType"));
                    if (jo.getBoolean("stealingAnimal") && !starve) {
                        jo = new JSONObject(AntFarmRpcCall.enterFarm("", userId));
                        if (!FarmLog.memoOk(jo)) {
                            continue;
                        }
                        jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO");
                        String friendFarmId = jo.getString("farmId");
                        JSONArray jaAnimals = jo.getJSONArray("animals");
                        for (int j = 0; j < jaAnimals.length(); j++) {
                            jo = jaAnimals.getJSONObject(j);
                            String animalId = jo.getString("animalId");
                            String masterFarmId = jo.getString("masterFarmId");
                            if (!masterFarmId.equals(friendFarmId) && !masterFarmId.equals(ownerFarmId)) {
                                jo = jo.getJSONObject("animalStatusVO");
                                if (notifyFriend(jo, friendFarmId, animalId, userName)) {
                                    break;
                                }
                            }
                        }
                    }
                }
            } while (hasNext);
            FarmLog.runtime("饲料剩余[" + foodStock + "g]");
        } catch (Throwable t) {
            Log.err(TAG, "notifyFriend err:", t);
        } finally {
            endMerged("通知赶鸡", "通知赶鸡");
        }
    }

    private Boolean notifyFriend(JSONObject joAnimalStatusVO, String friendFarmId, String animalId, String user) {
        try {
            if (AnimalInteractStatus.STEALING.name().equals(joAnimalStatusVO.getString("animalInteractStatus")) && AnimalFeedStatus.EATING.name().equals(joAnimalStatusVO.getString("animalFeedStatus"))) {
                JSONObject jo = new JSONObject(AntFarmRpcCall.notifyFriend(animalId, friendFarmId));
                if (!FarmLog.memoOk(jo)) {
                    FarmLog.diagnose("通知赶鸡", "notifyFriend", jo, "继续下一位好友",
                            FarmLog.expectedBusiness(jo), "好友=" + user);
                    addMerged("通知赶鸡", Log.Bucket.FAILED);
                    return false;
                }
                int rewardCount = (int) jo.getDouble("rewardCount");
                if (jo.getBoolean("refreshFoodStock")) {
                    foodStock = (int) jo.getDouble("finalFoodStock");
                } else {
                    add2FoodStock(rewardCount);
                }
                FarmLog.runtime("通知赶鸡📧提醒[" + user + "]被偷吃#获得[" + rewardCount + "g饲料]");
                addMerged("通知赶鸡", Log.Bucket.SUCCESS);
                Log.addReward("饲料g", rewardCount);
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "notifyFriend err:", t);
        }
        return false;
    }

    private void parseSyncAnimalStatusResponse(String resp) {
        try {
            JSONObject jo = new JSONObject(resp);
            if (!jo.has("subFarmVO")) {
                return;
            }
            if (jo.has("emotionInfo")) {
                finalScore = jo.getJSONObject("emotionInfo").getDouble("finalScore");
            }
            JSONObject subFarmVO = jo.getJSONObject("subFarmVO");
            if (subFarmVO.has("foodStock")) {
                foodStock = subFarmVO.getInt("foodStock");
            }
            if (subFarmVO.has("foodInTrough")) {
                foodInTrough = subFarmVO.getInt("foodInTrough");
            }
            if (subFarmVO.has("manureVO")) {
                JSONArray manurePotList = subFarmVO.getJSONObject("manureVO").getJSONArray("manurePotList");
                beginMerged("打扫鸡屎");
                for (int i = 0; i < manurePotList.length(); i++) {
                    JSONObject manurePot = manurePotList.getJSONObject(i);
                    // 打扫鸡屎是无开关常驻动作，未单列：弹窗轮不顺带收取，仅定时轮照跑
                    if (unlistedAllowed() && manurePot.getInt("manurePotNum") >= 100) {
                        JSONObject joManurePot = new JSONObject(AntFarmRpcCall.collectManurePot(manurePot.getString("manurePotNO")));
                        if (joManurePot.optBoolean("success")) {
                            int collectManurePotNum = joManurePot.getInt("collectManurePotNum");
                            FarmLog.runtime("打扫鸡屎🧹获得[" + collectManurePotNum + "g肥料]");
                            Log.addReward("肥料g", collectManurePotNum);
                            addMerged("打扫鸡屎", Log.Bucket.SUCCESS);
                        } else {
                            FarmLog.diagnose("打扫鸡屎", "collectManurePot", joManurePot,
                                    "继续下一盆", FarmLog.expectedBusiness(joManurePot), "阶段=收取");
                            addMerged("打扫鸡屎", Log.Bucket.FAILED);
                        }
                    }
                }
                endMerged("打扫鸡屎", "打扫鸡屎", "盆");
            }
            ownerFarmId = subFarmVO.getString("farmId");
            JSONObject farmProduce = subFarmVO.getJSONObject("farmProduce");
            benevolenceScore = farmProduce.getDouble("benevolenceScore");
            if (subFarmVO.has("rewardList")) {
                JSONArray jaRewardList = subFarmVO.getJSONArray("rewardList");
                if (jaRewardList.length() > 0) {
                    rewardList = new RewardFriend[jaRewardList.length()];
                    for (int i = 0; i < rewardList.length; i++) {
                        JSONObject joRewardList = jaRewardList.getJSONObject(i);
                        if (rewardList[i] == null) {
                            rewardList[i] = new RewardFriend();
                        }
                        rewardList[i].consistencyKey = joRewardList.getString("consistencyKey");
                        rewardList[i].friendId = joRewardList.getString("friendId");
                        rewardList[i].time = joRewardList.getString("time");
                    }
                }
            }
            JSONArray jaAnimals = subFarmVO.getJSONArray("animals");
            animals = new Animal[jaAnimals.length()];
            for (int i = 0; i < animals.length; i++) {
                Animal animal = new Animal();
                JSONObject animalJsonObject = jaAnimals.getJSONObject(i);
                animal.animalId = animalJsonObject.optString("animalId", "");
                animal.currentFarmId = animalJsonObject.optString("currentFarmId", "");
                animal.masterFarmId = animalJsonObject.optString("masterFarmId", "");
                // NPC 条目可能缺字段：一律 opt 取值，避免一只 NPC 中断整段 animals 解析
                animal.animalBuff = animalJsonObject.optString("animalBuff", "");
                animal.subAnimalType = animalJsonObject.optString("subAnimalType", "");
                animal.currentFarmMasterUserId = animalJsonObject.optString("currentFarmMasterUserId", "");
                animal.locationType = animalJsonObject.optString("locationType", "");
                JSONObject animalStatusVO = animalJsonObject.optJSONObject("animalStatusVO");
                if (animalStatusVO != null) {
                    animal.animalFeedStatus = animalStatusVO.optString("animalFeedStatus", "");
                    animal.animalInteractStatus = animalStatusVO.optString("animalInteractStatus", "");
                }
                animal.startEatTime = animalJsonObject.optLong("startEatTime");
                animal.beHiredEndTime = animalJsonObject.optLong("beHiredEndTime");
                animal.consumeSpeed = animalJsonObject.optDouble("consumeSpeed");
                animal.foodHaveEatten = animalJsonObject.optDouble("foodHaveEatten");
                if (animal.masterFarmId.equals(ownerFarmId)) {
                    ownerAnimal = animal;
                }
                animals[i] = animal;
            }
        } catch (Throwable t) {
            Log.err(TAG, "parseSyncAnimalStatusResponse err:", t);
        }
    }

    private void add2FoodStock(int i) {
        foodStock += i;
        if (foodStock > foodStockLimit) {
            foodStock = foodStockLimit;
        }
        if (foodStock < 0) {
            foodStock = 0;
        }
    }

    private void collectDailyFoodMaterial(String userId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterKitchen(userId));
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("小鸡厨房查询", "小鸡厨房查询", "小鸡厨房查询", "enterKitchen", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            boolean canCollectDailyFoodMaterial = jo.getBoolean("canCollectDailyFoodMaterial");
            int dailyFoodMaterialAmount = jo.getInt("dailyFoodMaterialAmount");
            int garbageAmount = jo.optInt("garbageAmount", 0);
            boolean orchardReady = jo.has("orchardFoodMaterialStatus")
                    && "FINISHED".equals(jo.getJSONObject("orchardFoodMaterialStatus").optString("foodStatus"));
            if (orchardReady) {
                jo = new JSONObject(AntFarmRpcCall.farmFoodMaterialCollect());
                if ("100".equals(jo.getString("resultCode"))) {
                    FarmLog.result("小鸡厨房👨🏻‍🍳农场食材#领取[" + jo.getInt("foodMaterialAddCount") + "g食材]");
                    Log.reportTask("农场食材", true);
                    Log.addReward("食材g", jo.getInt("foodMaterialAddCount"));
                } else {
                    FarmLog.fail("农场食材", "农场食材", "小鸡厨房 · 农场食材",
                            "farmFoodMaterialCollect", jo, "本轮不领取",
                            FarmLog.expectedBusiness(jo), "阶段=领取农场食材");
                }
            } else {
                Log.reportTask("农场食材", Log.Bucket.SKIPPED);
            }
            if (canCollectDailyFoodMaterial) {
                jo = new JSONObject(AntFarmRpcCall.collectDailyFoodMaterial(dailyFoodMaterialAmount));
                boolean ok = FarmLog.memoOk(jo);
                Log.reportTask("今日食材", ok);
                if (ok) {
                    FarmLog.result("小鸡厨房👨🏻‍🍳今日食材#领取[" + dailyFoodMaterialAmount + "g食材]");
                    Log.addReward("食材g", dailyFoodMaterialAmount);
                }
            } else {
                Log.reportTask("今日食材", Log.Bucket.SKIPPED);
            }
            if (garbageAmount > 0) {
                jo = new JSONObject(AntFarmRpcCall.collectKitchenGarbage());
                boolean ok = FarmLog.memoOk(jo);
                Log.reportTask("收集厨余", ok);
                if (ok) {
                    FarmLog.result("小鸡厨房👨🏻‍🍳收集厨余#获得[" + jo.getInt("recievedKitchenGarbageAmount") + "g肥料]");
                    Log.addReward("肥料g", jo.getInt("recievedKitchenGarbageAmount"));
                }
            } else {
                Log.reportTask("收集厨余", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectDailyFoodMaterial err:", t);
        }
    }

    private void collectDailyLimitedFoodMaterial() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryFoodMaterialPack());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("爱心食材店查询", "爱心食材店查询", "爱心食材店查询", "queryFoodMaterialPack", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            boolean canCollectDailyLimitedFoodMaterial = jo.optBoolean("canCollectDailyLimitedFoodMaterial", false);
            if (canCollectDailyLimitedFoodMaterial) {
                int dailyLimitedFoodMaterialAmount = jo.optInt("dailyLimitedFoodMaterialAmount", 0);
                if (dailyLimitedFoodMaterialAmount <= 0) {
                    Log.reportTask("爱心食材店食材", Log.Bucket.SKIPPED);
                    return;
                }
                jo = new JSONObject(AntFarmRpcCall.collectDailyLimitedFoodMaterial(dailyLimitedFoodMaterialAmount));
                boolean ok = FarmLog.memoOk(jo);
                Log.reportTask("爱心食材店食材", ok);
                if (ok) {
                    FarmLog.result("小鸡厨房👨🏻‍🍳领取[爱心食材店食材]#" + dailyLimitedFoodMaterialAmount + "g");
                    Log.addReward("食材g", dailyLimitedFoodMaterialAmount);
                }
            } else {
                Log.reportTask("爱心食材店食材", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectDailyLimitedFoodMaterial err:", t);
        }
    }

    private void cook(String userId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterKitchen(userId));
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("厨房制作", "厨房制作", "厨房制作", "enterKitchen", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            int cookTimesAllowed = jo.getInt("cookTimesAllowed");
            if (cookTimesAllowed > 0) {
                beginMerged("厨房制作");
                for (int i = 0; i < cookTimesAllowed; i++) {
                    jo = new JSONObject(AntFarmRpcCall.cook(userId));
                    boolean ok = FarmLog.memoOk(jo);
                    // 逐锅明细只进运行，计数合并一个内部任务
                    addMerged("厨房制作", ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
                    if (ok) {
                        JSONObject cuisineVO = jo.getJSONObject("cuisineVO");
                        FarmLog.runtime("小鸡厨房👨🏻‍🍳制作[" + cuisineVO.getString("name") + "]");
                        Log.addReward("美食份", 1);
                    } else {
                        FarmLog.diagnose("小鸡厨房 · 制作", "cook", jo, "继续下一锅",
                                FarmLog.expectedBusiness(jo), "阶段=制作");
                    }
                    TimeUtil.sleep(RandomUtil.delay());
                }
                endMerged("厨房制作", "厨房制作", "锅");
            } else {
                Log.reportTask("厨房制作", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "cook err:", t);
        }
    }

    private List<JSONObject> getSortedCuisineList(JSONArray cuisineList) {
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < cuisineList.length(); i++) {
            list.add(cuisineList.optJSONObject(i));
        }
        Collections.sort(list, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject jsonObject1, JSONObject jsonObject2) {
                int count1 = jsonObject1.optInt("count");
                int count2 = jsonObject2.optInt("count");
                return count2 - count1;
            }
        });
        return list;
    }

    private void useFarmFood(JSONArray cuisineList) {
        try {
            List<JSONObject> list = getSortedCuisineList(cuisineList);
            for (int i = 0; i < list.size(); i++) {
                if (!useFarmFood(list.get(i))) {
                    return;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "useFarmFood err:", t);
        }
    }

    private Boolean useFarmFood(JSONObject cuisine) {
        if (!Status.canUseSpecialFoodToday()) {
            return false;
        }
        try {
            String cookbookId = cuisine.getString("cookbookId");
            if (cookbookId.startsWith("AIKitchen")) {
                return true;
            }
            String cuisineId = cuisine.getString("cuisineId");
            String name = cuisine.getString("name");
            int count = cuisine.getInt("count");
            // 厨房赛季菜必须原样带上 cuisineType/resultLevel，否则服务端定位不到赛季食谱（回 U05 食谱未配置）
            String cuisineType = cuisine.optString("cuisineType", "");
            String resultLevel = cuisine.optString("resultLevel", "");
            String unusableFlag = FLAG_UNUSABLE_CUISINE + cuisineId;
            if (Status.hasFlagToday(unusableFlag)) {
                // 当天已确认这道菜没配喂鸡食谱：不再发请求（厨房赛季菜配好后第二天自动就能喂）
                return true;
            }
            for (int j = 0; j < count; j++) {
                JSONObject jo = new JSONObject(AntFarmRpcCall.useFarmFood(cookbookId, cuisineId, cuisineType, resultLevel));
                if (!FarmLog.memoOk(jo)) {
                    if (jo.optString("memo", "").contains("食谱未配置")) {
                        // 只是这一道菜不在喂鸡食谱里：跳过它继续下一道，别让整轮就此停住
                        Status.flagToday(unusableFlag);
                        return true;
                    }
                    Log.reportTask("特殊食品::" + cuisineId, false);
                    return false;
                }
                double deltaProduce = jo.getJSONObject("foodEffect").getDouble("deltaProduce");
                FarmLog.result("使用美食🍱[" + name + "]#加速" + deltaProduce + "颗爱心鸡蛋");
                // 加速进度不是到账的鸡蛋，只计任务
                Log.reportTask("特殊食品::" + cuisineId, true);
                Status.useSpecialFoodToday();
                if (!Status.canUseSpecialFoodToday()) {
                    break;
                }
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "useFarmFood err:", t);
        }
        return false;
    }

    private void drawLotteryPlus(JSONObject lotteryPlusInfo) {
        try {
            if (!lotteryPlusInfo.has("userSevenDaysGiftsItem")) {
                return;
            }
            String itemId = lotteryPlusInfo.getString("itemId");
            JSONObject jo = lotteryPlusInfo.getJSONObject("userSevenDaysGiftsItem");
            JSONArray ja = jo.getJSONArray("userEverydayGiftItems");
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                if (jo.getString("itemId").equals(itemId)) {
                    if (!jo.getBoolean("received")) {
                        String singleDesc = jo.getString("singleDesc");
                        int awardCount = jo.getInt("awardCount");
                        if (singleDesc.contains("饲料") && awardCount + foodStock > foodStockLimit) {
                            FarmLog.runtime("暂停领取[" + awardCount + "]克饲料，上限为[" + foodStockLimit + "]克");
                            Log.reportTask("惊喜礼包", Log.Bucket.PENDING);
                            break;
                        }
                        jo = new JSONObject(AntFarmRpcCall.drawLotteryPlus());
                        if (FarmLog.memoOk(jo)) {
                            FarmLog.result("惊喜礼包🎁[" + singleDesc + "*" + awardCount + "]");
                            Log.reportTask("惊喜礼包", true);
                            if (singleDesc.contains("饲料")) {
                                Log.addReward("饲料g", awardCount);
                            }
                        } else {
                            Log.reportTask("惊喜礼包", false);
                        }
                    } else {
                        FarmLog.runtime("当日奖励已领取");
                        Log.reportTask("惊喜礼包", Log.Bucket.SKIPPED);
                    }
                    break;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "drawLotteryPlus err:", t);
        }
    }

    private void visitFriend() {
        beginMerged("送麦子");
        Map<String, Integer> map = visitFriendList.getValue();
        for (Map.Entry<String, Integer> entry : map.entrySet()) {
            String userId = entry.getKey();
            Integer countLimit = entry.getValue();
            if (userId.equals(UserIdMap.getCurrentUid())) {
                continue;
            }
            if (Status.canVisitFriendToday(userId, countLimit)) {
                visitFriend(userId, countLimit);
            }
        }
        endMerged("送麦子", "送麦子");
    }

    private void visitFriend(String userId, int countLimit) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterFarm(userId));
            if (!FarmLog.memoOk(jo)) {
                addMerged("送麦子", Log.Bucket.FAILED);
                return;
            }
            JSONObject farmVO = jo.getJSONObject("farmVO");
            foodStock = farmVO.getInt("foodStock");
            JSONObject subFarmVO = farmVO.getJSONObject("subFarmVO");
            if (subFarmVO.optBoolean("visitedToday", true)) {
                Status.flagToday("farm::visitFriendLimit::" + userId);
                addMerged("送麦子", Log.Bucket.SKIPPED);
                return;
            }
            boolean sent = false;
            boolean failed = false;
            String farmId = subFarmVO.getString("farmId");
            while (Status.canVisitFriendToday(userId, countLimit) && foodStock >= 10) {
                jo = new JSONObject(AntFarmRpcCall.visitFriend(farmId));
                if (!FarmLog.memoOk(jo)) {
                    failed = true;
                    break;
                }
                sent = true;
                TimeUtil.sleep(1000);
                Status.visitFriendToday(userId);
                foodStock = jo.getInt("foodStock");
                FarmLog.runtime("赠送麦子🌾赠送[" + UserIdMap.getMaskName(userId) + "]麦子#消耗[" + jo.getInt("giveFoodNum") + "g饲料]");
                Log.addSpending("饲料g", jo.getInt("giveFoodNum"));
                if (jo.optBoolean("isReachLimit")) {
                    FarmLog.runtime("今日给[" + UserIdMap.getMaskName(userId) + "]送麦子已达上限");
                    Status.flagToday("farm::visitFriendLimit::" + userId);
                    break;
                }
            }
            // 送过算成功（半截失败原日志已记），一次没送成再分失败/饲料不够
            addMerged("送麦子", sent ? Log.Bucket.SUCCESS
                    : failed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
        } catch (Throwable t) {
            Log.err(TAG, "visitFriend err:", t);
        }
    }

    private void acceptGift() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.acceptGift());
            if (FarmLog.memoOk(jo)) {
                int receiveFoodNum = jo.getInt("receiveFoodNum");
                FarmLog.result("收取麦子🌾[" + receiveFoodNum + "g]");
                Log.reportTask("收麦子", true);
                Log.addReward("饲料g", receiveFoodNum);
            } else {
                Log.reportTask("收麦子", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "acceptGift err:", t);
        }
    }

    private void queryChickenDiary(String queryDayStr) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryChickenDiary(queryDayStr));
            if (!FarmLog.resultCodeOk(jo)) {
                FarmLog.fail("小鸡日记查询::" + queryDayStr, "小鸡日记查询", "小鸡日记 · 查询", "queryChickenDiary", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            JSONObject chickenDiary = data.getJSONObject("chickenDiary");
            String diaryDateStr = chickenDiary.getString("diaryDateStr");
            if (data.has("hasTietie")) {
                if (!data.optBoolean("hasTietie", true)) {
                    jo = new JSONObject(AntFarmRpcCall.diaryTietie(diaryDateStr, "NEW"));
                    if (FarmLog.memoOk(jo)) {
                        String prizeType = jo.getString("prizeType");
                        int prizeNum = jo.optInt("prizeNum", 0);
                        FarmLog.result("贴贴小鸡💞奖励[" + prizeType + "*" + prizeNum + "]");
                        Log.reportTask("小鸡日记贴贴::" + diaryDateStr, true); // prizeType 是代码名，不猜收益币种
                    }
                    if (!chickenDiary.has("statisticsList")) {
                        return;
                    }
                    JSONArray statisticsList = chickenDiary.getJSONArray("statisticsList");
                    if (statisticsList.length() > 0) {
                        for (int i = 0; i < statisticsList.length(); i++) {
                            JSONObject tietieStatus = statisticsList.getJSONObject(i);
                            String tietieRoleId = tietieStatus.getString("tietieRoleId");
                            jo = new JSONObject(AntFarmRpcCall.diaryTietie(diaryDateStr, tietieRoleId));
                            if (FarmLog.memoOk(jo)) {
                                String prizeType = jo.getString("prizeType");
                                int prizeNum = jo.optInt("prizeNum", 0);
                                FarmLog.result("贴贴小鸡💞奖励[" + prizeType + "*" + prizeNum + "]");
                        Log.reportTask("小鸡日记贴贴::" + diaryDateStr, true); // prizeType 是代码名，不猜收益币种
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryChickenDiary err:", t);
        }
    }

    private void queryChickenDiaryList() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryChickenDiaryList());
            if (!FarmLog.resultCodeOk(jo)) {
                FarmLog.fail("小鸡日记列表查询", "小鸡日记列表查询", "小鸡日记列表查询", "queryChickenDiaryList", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONArray chickenDiaryBriefList = jo.getJSONObject("data").optJSONArray("chickenDiaryBriefList");
            if (chickenDiaryBriefList != null && chickenDiaryBriefList.length() > 0) {
                for (int i = 0; i < chickenDiaryBriefList.length(); i++) {
                    jo = chickenDiaryBriefList.getJSONObject(i);
                    if (!jo.optBoolean("read", true)) {
                        String dateStr = jo.getString("dateStr");
                        queryChickenDiary(dateStr);
                        TimeUtil.sleep(300);
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryChickenDiaryList err:", t);
        }
    }

    private void visitAnimal() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.visitAnimal());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("小鸡到访", "小鸡到访", "小鸡到访", "visitAnimal", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            if (!jo.has("talkConfigs")) {
                Log.reportTask("小鸡到访", Log.Bucket.SKIPPED);
                return;
            }

            JSONArray talkNodes = jo.getJSONArray("talkNodes");
            JSONArray talkConfigs = jo.getJSONArray("talkConfigs");
            JSONObject data = talkConfigs.getJSONObject(0);
            String farmId = data.getString("farmId");
            jo = new JSONObject(AntFarmRpcCall.feedFriendAnimalVisit(farmId));
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("小鸡到访", "小鸡到访", "小鸡到访", "feedFriendAnimalVisit", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONArray actionNodes = null;
            for (int i = 0; i < talkNodes.length(); i++) {
                jo = talkNodes.getJSONObject(i);
                if (jo.has("actionNodes")) {
                    actionNodes = jo.getJSONArray("actionNodes");
                    break;
                }
            }
            if (actionNodes == null) {
                Log.reportTask("小鸡到访", Log.Bucket.SKIPPED);
                return;
            }
            boolean anyFeed = false;
            for (int i = 0; i < actionNodes.length(); i++) {
                jo = actionNodes.getJSONObject(i);
                if (!"FEED".equals(jo.getString("type"))) {
                    continue;
                }
                anyFeed = true;
                String consistencyKey = jo.getString("consistencyKey");
                jo = new JSONObject(AntFarmRpcCall.visitAnimalSendPrize(consistencyKey));
                if (FarmLog.memoOk(jo)) {
                    String prizeName = jo.getString("prizeName");
                    String userMaskName = UserIdMap.getMaskName(AntFarmRpcCall.farmId2UserId(farmId));
                    FarmLog.result("小鸡到访💞投喂[" + userMaskName + "]#获得[" + prizeName + "]");
                    Log.reportTask("小鸡到访::" + farmId, true);
                } else {
                    Log.reportTask("小鸡到访::" + farmId, false);
                }
            }
            if (!anyFeed) {
                Log.reportTask("小鸡到访", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "visitAnimal err:", t);
        }
    }

    //乐园限定活动（庄园 → 乐园限定活动，bizType=ANTFARM / sceneCode=ANTFARM_COMMON）
    //奖励类型 gameCoin（乐园币），场景码 ANTFARM_LEYUAN_DAILY_TASK
    private void queryOptionalPlay() {
        // 乐园限定任务没自己的开关，乐园集市和抽抽乐两个入口都会带它跑：给它独立一项，
        // code「optionalPlay」不是字段码。两边都开时是同 code 的两段、同键转移，不双计
        Log.configItem("乐园限定任务", "optionalPlay", () -> {
            queryOptionalPlayInner();
            if (Log.currentScopeEmpty()) {
                Log.reportTask("乐园限定任务", Log.Bucket.SKIPPED);
            }
        });
    }

    private void queryOptionalPlayInner() {
        try {
            // 每个任务的每个阶段（taskType#rightsTimes）每轮最多动作一次：
            // 同一阶段重复动作会白跑，但阶段推进（领取后 rightsTimes 递增）要允许再做，故去重键带序号与轮次
            Set<String> attempted = new HashSet<>();
            int round = 0;
            while (round++ < MAX_OPTIONAL_PLAY_ROUNDS) {
                JSONObject jo = new JSONObject(AntFarmRpcCall.queryOptionalPlay());
                if (!FarmLog.success(jo)) {
                    FarmLog.fail("乐园限定任务查询", "乐园限定任务查询", "乐园限定任务查询", "queryOptionalPlay", jo,
                            "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                    return;
                }
                if (!jo.has("taskTriggerPlayInfo")) {
                    // 服务端没下发限定活动；后面几轮重拉到这里时作用域里已有定论，别再塞跳过
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("乐园限定任务", Log.Bucket.SKIPPED);
                    }
                    return;
                }
                JSONObject taskTriggerPlayInfo = jo.optJSONObject("taskTriggerPlayInfo");
                if (taskTriggerPlayInfo == null || !taskTriggerPlayInfo.has("taskList")) {
                    if (Log.currentScopeEmpty()) {
                        Log.reportTask("乐园限定任务", Log.Bucket.SKIPPED);
                    }
                    return;
                }
                JSONArray taskList = taskTriggerPlayInfo.getJSONArray("taskList");
                // 本轮是否还有新的动作（不含已试过的），没有就收工
                boolean progressed = false;

                for (int j = 0; j < taskList.length(); j++) {
                    JSONObject task = taskList.getJSONObject(j);
                    String taskType = task.optString("taskType");
                    String taskStatus = task.optString("taskStatus");
                    String sceneCode = task.optString("sceneCode");
                    String groupId = task.optString("groupId");
                    int alreadyReceiveAwardCount = task.optInt("alreadyReceiveAwardCount");
                    int awardCount = task.optInt("awardCount");
                    int awardCountForReceive = awardCount - alreadyReceiveAwardCount;
                    int rightsTimesLimit = task.optInt("rightsTimesLimit");
                    int rightsTimes = task.optInt("rightsTimes");
                    JSONObject bizInfo = task.optJSONObject("bizInfo");
                    if (bizInfo == null) {
                        continue;
                    }
                    String title = bizInfo.optString("title");
                    // 开箱类任务的完成条件是**服务端的开箱计数**，申报完成不会让计数推进
                    // （申报只会被拒，伪申报被拒后又会被判"兜底未生效"拉黑），只能真去开箱
                    String actionType = bizInfo.optString("actionType", "");
                    // 去重键带轮次与阶段序号：同一轮内同阶段只动作一次（防重复请求），
                    // 但下一轮可再试——服务端状态推进有延迟，跨轮仍可能落到新阶段
                    String attemptKey = taskType + "#" + rightsTimes + "@" + round;
                    // 领奖去重**不带轮次**且**跨调用生效**：发奖是幂等的，服务端对已领过的任务仍会成功
                    // 返回同一个 incAwardCount；只按轮次或单次调用去重会让重跑的每一轮都重复领一次。
                    // 故按"任务+阶段"打当日标记，一天只领一次。
                    String awardKey = "farm::optionalplay::award::" + sceneCode + "/" + taskType
                            + "#" + rightsTimes;
                    // 计数键跟下面 TaskAttemptPolicy 的申报键同一拼法：做完又领奖还是一个任务
                    String taskKey = "farm::optionalplay::" + sceneCode + "/" + taskType
                            + (rightsTimesLimit > 1 ? "#" + rightsTimes : "");

                    // 黑名单任务跳过
                    if (AntFarmDrawMachineTaskList.getValue().contains(title)) {
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                        continue;
                    }
                    // 底线：交易/支付/充值类一律不申报、一次即永久拉黑，绝不伪造。
                    // 必须同时查 groupId：充值的 taskType 是 2026cc_1000lyb_A&h（无关键词），
                    // 真正的判据在 groupId=2026cc_cz6ylyb_fz（cz=充值）
                    if (TaskAlternative.isTransactionTask(taskType)
                            || TaskAlternative.isTransactionTask(groupId)
                            || TaskAlternative.isTransactionTask(sceneCode)) {
                        MessageUtil.MarkTaskBlackListPermanent("AntFarm", "AntFarmDrawMachineTaskList",
                                "庄园乐园限定任务", title);
                        FarmLog.result("小鸡乐园⏭️交易/履约类[" + title + "]#不申报，已永久拉黑");
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                        continue;
                    }

                    // 已完成待领：领奖。已领满（awardCountForReceive<=0）不再重复请求；
                    // 当日已领过的同一阶段也不再重复请求（见 awardKey 注释）
                    if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                        // 乐园限定领奖当日标记：强制选抽抽乐时绕过，服务端可领数兜底
                        if (awardCountForReceive > 0 && !doneToday(awardKey, "drawMachine")) {
                            progressed = true;
                            JSONObject joReceived = new JSONObject(AntFarmRpcCall.receiveTaskAwardantfarm(awardCountForReceive, sceneCode, taskType));
                            boolean claimed = FarmLog.success(joReceived);
                            // awardType 是代码名、单位没证实：只记任务，不猜收益币种。
                            // 已领满/当日已领过的不报，免得重拉列表时拿跳过覆盖刚领到的成功
                            Log.reportTask(taskKey, claimed);
                            if (claimed) {
                                Status.flagToday(awardKey);
                                int incAwardCount = joReceived.optInt("incAwardCount");
                                JSONObject taskConfigResultVO = joReceived.optJSONObject("taskConfigResultVO");
                                String awardType = taskConfigResultVO == null ? "乐园币" : taskConfigResultVO.optString("awardType", "乐园币");
                                FarmLog.result("小鸡乐园🎖️领取[" + title + "]奖励[" + awardType + "*" + incAwardCount + "]");
                            }
                        }
                        continue;
                    }

                    // 待完成 / 多阶段未满：上报完成
                    if (TaskStatus.TODO.name().equals(taskStatus) || rightsTimes < rightsTimesLimit) {
                        if (!attempted.add(attemptKey)) {
                            continue;
                        }
                        String label = rightsTimesLimit > 1
                                ? title + "(" + (rightsTimes + 1) + "/" + rightsTimesLimit + ")" : title;
                        // key 必须带轮次：多次任务每推进一档都是**新的**尝试，不带轮次会让第一档打上的
                        // 当日标记把后续档位全挡下、任务停在第一档。单次任务保持原 key，语义不变。
                        String policyKey = taskKey;
                        // 走统一策略：完成后按列表核对，400000040 时由策略代为伪申报；
                        // 开箱类任务的尝试动作 = 真去开箱（申报完成对它是无效动作）
                        final boolean unwrapTask = isUnwrapAction(actionType);
                        final String taskTitleForLog = title;
                        TaskAttemptPolicy.Site playSite = new TaskAttemptPolicy.Site(
                                "AntFarmDrawMachineTaskList", "庄园乐园限定任务",
                                taskType, sceneCode, TaskAlternative.DEFAULT_VERSION, null,
                                (k) -> probeOptionalPlayStatus(sceneCode, taskType),
                                (k) -> probeOptionalPlayExhausted(sceneCode, taskType),
                                unwrapTask);
                        if (rightsTimesLimit > 1 && rightsTimes + 1 < rightsTimesLimit) {
                            // 多档里程碑的中间档（这次做完还有余量）：列表要打满才变完成，
                            // 列表复核会把它误判"未完成"，进而挡住后续档位
                            playSite = playSite.withTrustResponse();
                        }
                        Outcome outcome = TaskAttemptPolicy.handle(
                                policyKey, label, null,
                                () -> unwrapTask
                                        ? openFarmLeyuanBoxes(taskTitleForLog)
                                        : attemptOptionalPlayTask(sceneCode, taskType, label), FarmLog::result,
                                playSite);
                        // 只有真正推进了才算"本轮有新动作"：做不了（UNABLE）与临时故障（RETRY）
                        // 不该让外层重拉列表空转，被当日标记挡下（TRIED_TODAY）同样不算
                        if (outcome == Outcome.DONE || outcome == Outcome.TRIGGERED
                                || outcome == Outcome.AWARDED) {
                            progressed = true;
                        }
                    }
                }

                // 一整轮里既无可领也无可做：可重复任务已打满次数，收工
                if (!progressed) {
                    break;
                }
                // 服务端状态推进有延迟，留出落态时间再重拉
                TimeUtil.sleep(1500);
            }
        } catch (Throwable th) {
            Log.err(TAG, "queryOptionalPlay err:", th);
        }
    }

    /** 开箱类动作（累计开箱 N 个）：完成条件在服务端的开箱计数上，只能真开箱，申报无效 */
    private static boolean isUnwrapAction(String actionType) {
        return "ACC_UNWRAP".equals(actionType) || "UNWRAP".equals(actionType);
    }

    /**
     * 开箱类乐园任务的尝试动作：把当前可开宝箱逐个开掉（庄园侧接口一次开一个）。
     * <p>没有可开的箱子时返回 UNABLE——任务没完成是"箱子不够"，不是接口不行，不能退到伪申报。
     */
    private Outcome openFarmLeyuanBoxes(String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryGameList());
            if (!jo.optBoolean("success")) {
                return Outcome.RETRY;
            }
            JSONObject drawRights = jo.optJSONObject("gameCenterDrawRights");
            if (drawRights == null) {
                return Outcome.RETRY;
            }
            int quotaCanUse = drawRights.optInt("quotaCanUse");
            if (quotaCanUse <= 0) {
                FarmLog.runtime("小鸡乐园🎁[开宝箱]暂无可开宝箱#待攒够箱子");
                return Outcome.UNABLE;
            }
            int opened = 0;
            // 上限防服务端不扣额度时死循环；正常由 quotaCanUse 归零退出
            for (int i = 0; i < MAX_GAME_DRAW_ROUND && quotaCanUse > 0; i++) {
                JSONObject drawRes = new JSONObject(AntFarmRpcCall.drawGameCenterAward(1));
                if (!drawRes.optBoolean("success")) {
                    break;
                }
                JSONObject nextRights = drawRes.optJSONObject("gameCenterDrawRights");
                quotaCanUse = nextRights != null ? nextRights.optInt("quotaCanUse") : (quotaCanUse - 1);
                opened++;
                TimeUtil.sleep(3000);
            }
            FarmLog.result("小鸡乐园🎁开宝箱×" + opened + "#用于[" + taskTitle + "]");
            return opened > 0 ? Outcome.DONE : Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "openFarmLeyuanBoxes err:", t);
        }
        return Outcome.RETRY;
    }

    /** 乐园限定任务完成上报：{@code com.alipay.antiep.finishTask}。 */
    private Outcome attemptOptionalPlayTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.finishTask(taskType, sceneCode));
            if (FarmLog.success(jo)) {
                FarmLog.result("小鸡乐园🧾完成[" + taskTitle + "]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 400000040 不支持 rpc 调用 → 交回统一策略代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "attemptOptionalPlayTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 乐园限定任务打满判据。 */
    private boolean probeOptionalPlayExhausted(String sceneCode, String taskType) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryOptionalPlay());
            if (!FarmLog.success(jo) || !jo.has("taskTriggerPlayInfo")) {
                return false;
            }
            JSONObject playInfo = jo.optJSONObject("taskTriggerPlayInfo");
            JSONArray taskList = playInfo == null ? null : playInfo.optJSONArray("taskList");
            for (int i = 0; taskList != null && i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null || !taskType.equals(task.optString("taskType"))
                        || !sceneCode.equals(task.optString("sceneCode"))) {
                    continue;
                }
                int limit = task.optInt("rightsTimesLimit", 0);
                return limit > 0 && task.optInt("rightsTimes", 0) >= limit;
            }
        } catch (Throwable t) {
            Log.err(TAG, "probeOptionalPlayExhausted err:", t);
        }
        return false;
    }

    /** 乐园限定任务探针：重拉列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private TaskAttemptPolicy.ProbeResult probeOptionalPlayStatus(String sceneCode, String taskType) {
        // 任务数组嵌在 taskTriggerPlayInfo 内层
        return TaskAttemptPolicy.probeByNestedList(TAG, AntFarmRpcCall::queryOptionalPlay,
                jo -> FarmLog.success(jo),
                jo -> {
                    JSONObject playInfo = jo.optJSONObject("taskTriggerPlayInfo");
                    return playInfo == null ? null : playInfo.optJSONArray("taskList");
                },
                task -> taskType.equals(task.optString("taskType")) && sceneCode.equals(task.optString("sceneCode"))
                        ? task.optString("taskStatus") : null);
    }

    /**
     * 乐园限定任务单轮最大重拉次数：正常由「本轮无任何可执行/可领取动作」提前收工，
     * 此上限只防服务端恒回 TODO 时死循环。
     */
    private static final int MAX_OPTIONAL_PLAY_ROUNDS = 12;

    //小鸡乐园兑奖
    // skuId, sku
    Map<String, JSONObject> skuInfo = new HashMap<>();

    private void gameCenterBuyMallItem() {
        // 集市兑奖包自己的开关项；乐园限定任务在段外跑，它有独立一项（见 queryOptionalPlay）
        Log.configItem("乐园集市", "gameCenterBuyMallItem", this::gameCenterBuyMallItemInner);
        queryOptionalPlay();
    }

    private void gameCenterBuyMallItemInner() {
        try {
            // 清单当日拉一次即可：一次商城首页 + 每个 SPU 一次详情，且它同时是配置页兑奖选项的来源，
            // 不能完全不拉；拉不到 SKU 就不打标记，留给下一轮重试
            if (!Status.hasFlagToday("farm::mallSkuList")) {
                if (getAllSkuInfo()) {
                    Status.flagToday("farm::mallSkuList");
                } else {
                    Log.reportTask("乐园集市商品查询", false);
                }
            }
            Map<String, Integer> buyList = gameCenterBuyMallItemList.getValue();
            boolean anyItem = false;
            for (Map.Entry<String, Integer> entry : buyList.entrySet()) {
                String skuId = entry.getKey();
                Integer count = entry.getValue();
                if (count == null || count < 0) {
                    continue;
                }
                anyItem = true;
                if (!Status.canGameCenterBuyMallItemToday(skuId, count)) {
                    // 今日已兑满/已被上限标记挡下
                    Log.reportTask("乐园集市兑奖::" + skuId, Log.Bucket.SKIPPED);
                    continue;
                }
                beginMerged("乐园集市兑奖::" + skuId);
                while (Status.canGameCenterBuyMallItemToday(skuId, count)) {
                    Log.Bucket bucket = BuyMallItem(skuId);
                    // 逐次明细只进运行，计数按商品合并；部分成功行里写清
                    addMerged("乐园集市兑奖::" + skuId, bucket);
                    if (bucket != Log.Bucket.SUCCESS) {
                        break;
                    }
                    TimeUtil.sleep(3000);
                }
                endMerged("乐园集市兑奖::" + skuId, "乐园集市兑奖", "次");
            }
            if (!anyItem) {
                Log.reportTask("乐园集市兑奖", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "gameCenterBuyMallItem err:", t);
        }
    }

    // 获取乐币购买商店列表
    private JSONArray getGameCenterMallItemList(String bizType) {
        JSONArray mallItemSimpleList = null;
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.getMallHome(bizType));
            if (FarmLog.success(jo)) {
                mallItemSimpleList = jo.optJSONArray("mallItemSimpleList");
            }
        } catch (Throwable th) {
            Log.err(TAG, "getGameCenterMallItemList err:", th);
        }
        return mallItemSimpleList;
    }

    /**
     * 获取乐园商店所有商品信息。
     *
     * @return 是否真的取到 SKU（调用方据此决定要不要打当日标记，取不到时留给下一轮重试）
     */
    private boolean getAllSkuInfo() {
        try {
            int before = skuInfo.size();
            JSONArray mallItemSimpleList = getGameCenterMallItemList("ANTFARM_GAME_CENTER");
            if (mallItemSimpleList == null) {
                return false;
            }
            for (int i = 0; i < mallItemSimpleList.length(); i++) {
                JSONObject itemInfoVO = mallItemSimpleList.getJSONObject(i);
                getSkuInfoByItemInfoVO(itemInfoVO);
            }
            return skuInfo.size() > before;
        } catch (Throwable th) {
            Log.err(TAG, "getAllSkuInfo err:", th);
            return false;
        }
    }

    private void getSkuInfoBySpuId(String spuId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.getMallItemDetail(spuId));
            if (!FarmLog.success(jo)) {
                return;
            }
            if (!jo.has("spuItemInfoVo")) {
                return;
            }
            JSONObject spuItemInfoVo = jo.optJSONObject("spuItemInfoVO");
            getSkuInfoByItemInfoVO(spuItemInfoVo);
        } catch (Throwable th) {
            Log.err(TAG, "getSkuInfoBySpuId err:", th);
        }
    }

    private void getSkuInfoByItemInfoVO(JSONObject spuItem) {
        try {
            String spuId = spuItem.getString("spuId");
            JSONObject jo = new JSONObject(AntFarmRpcCall.getMallItemDetail(spuId));
            if (!FarmLog.success(jo)) {
                return;
            }
            JSONObject mallItemDetail = jo.optJSONObject("mallItemDetail");
            if (!mallItemDetail.has("mallSubItemDetailList")) {
                return;
            }
            JSONArray mallSubItemDetailList = mallItemDetail.getJSONArray("mallSubItemDetailList");
            for (int i = 0; i < mallSubItemDetailList.length(); i++) {
                JSONObject skuModel = mallSubItemDetailList.getJSONObject(i);
                String skuId = skuModel.getString("skuId");
                String skuName = skuModel.getString("skuName");
                if (!skuModel.has("spuId")) {
                    skuModel.put("spuId", spuId);
                }
                skuInfo.put(skuId, skuModel);
                GameCenterMallItemMap.add(skuId, skuName);
            }
            GameCenterMallItemMap.save(UserIdMap.getCurrentUid());
        } catch (Throwable th) {
            Log.err(TAG, "getSkuInfoByItemInfoVO err:", th);
        }
    }

    /** @return SUCCESS 兑成；SKIPPED 达上限/乐币不足（服务端状态位说的，没发兑换）；FAILED 找不到商品/兑换被拒/异常 */
    private Log.Bucket BuyMallItem(String skuId) {
        if (skuInfo.isEmpty()) {
            getAllSkuInfo();
        }
        JSONObject sku = skuInfo.get(skuId);
        if (sku == null) {
            FarmLog.runtime("小鸡乐园🎐找不到要兑奖的权益！");
            return Log.Bucket.FAILED;
        }
        try {
            String skuName = sku.getString("skuName");
            JSONArray itemStatusList = sku.getJSONArray("itemStatusList");
            for (int i = 0; i < itemStatusList.length(); i++) {
                String itemStatus = itemStatusList.getString(i);
                if (ItemStatus.REACH_LIMIT.name().equals(itemStatus) || ItemStatus.REACH_USER_HOLD_LIMIT.name().equals(itemStatus) || ItemStatus.NO_ENOUGH_POINT.name().equals(itemStatus)) {
                    FarmLog.runtime("乐币兑奖🎐[" + skuName + "]停止:" + AntFarm.ItemStatus.valueOf(itemStatus).nickName());
                    if (AntFarm.ItemStatus.REACH_LIMIT.name().equals(itemStatus)) {
                        Status.flagToday("farm::buyLimit::" + skuId);
                    }
                    return Log.Bucket.SKIPPED;
                }
            }
            String spuId = sku.getString("spuId");
            if (BuyMallItem(spuId, skuId, skuName)) {
                // 回包没给价格/乐币数，商品名当币种会污染汇总：不计收益，花费不猜
                return Log.Bucket.SUCCESS;
            }
            getSkuInfoBySpuId(spuId);
        } catch (Throwable th) {
            Log.err(TAG, "BuyMallItem err:", th);
        }
        return Log.Bucket.FAILED;
    }

    public static Boolean BuyMallItem(String spuId, String skuId, String skuName) {
        try {
            if (BuyMallItem(spuId, skuId)) {
                Status.gameCenterBuyMallItemToday(skuId);
                int buyedCount = Status.getGameCenterBuyMallItemCountToday(skuId);
                FarmLog.result("乐币兑奖🎐[" + skuName + "]#第" + buyedCount + "次");
                return true;
            } else {
                // 失败不累加当日次数：该计数用于控制当日兑换额度，成功才算一次，
                // 否则一次可重试的失败会吃掉额度导致当天不再重试（与 AntForestV2.exchangeBenefit 保持一致）
                return false;
            }
        } catch (Throwable th) {
            Log.err(TAG, "BuyMallItem err:", th);
        }
        return false;
    }

    private static Boolean BuyMallItem(String spuId, String skuId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.buyMallItem(spuId, skuId));
            if (jo.has("errorMessage")) {
                String errorMessage = jo.optString("errorMessage");
                //如果出错今天停止兑换
                if (errorMessage.equals("系统繁忙，请稍后再试。")) {
                    Status.flagToday("farm::buyLimit::" + skuId);
                }
            }
            return FarmLog.resultCodeOk(jo);
        } catch (Throwable th) {
            Log.err(TAG, "BuyMallItem err:", th);
        }
        return false;
    }

    // 抽抽乐任务统计：跨场景累加，整个抽抽乐流程跑完只打一行
    // （原先在 doFarmDrawTask 里打，日场/IP 场各一条，一轮下来同一条统计重复出现）
    private int drawStatScenes;
    private int drawStatTotal;
    private int drawStatTodo;
    private int drawStatDone;
    private int drawStatSkipped;
    private int drawStatBlack;

    private void drawMachineGroups() {
        drawStatScenes = 0;
        drawStatTotal = 0;
        drawStatTodo = 0;
        drawStatDone = 0;
        drawStatSkipped = 0;
        drawStatBlack = 0;
        drawMachineGroupsInner();
        // 原来这里凭 drawStatTodo>0 就 markUnresolved：todo 数的是「遇到过的待办」，
        // 全做完也大于 0，整组永远待处理。现在每个任务都报了定论，不用这张统计表兜底了
    }

    private void drawMachineGroupsInner() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryLoveCabin(UserIdMap.getCurrentUid()));
            if (!FarmLog.memoOk(jo)) {
                Log.configItem("装扮抽抽乐", "drawMachine",
                        () -> Log.reportTask("抽抽乐入口查询", false));
                if (unlistedAllowed() && IPexchangeBenefit.isRawOn()) {
                    Log.configItemSkipped("抽抽乐兑换", "IPexchangeBenefit", "抽抽乐入口查询失败");
                }
                return;
            }
            //乐园限定活动（庄园 → 乐园限定活动，乐园币任务）：先做任务再抽奖。
            // 它、抽抽乐、抽抽乐兑换各包一项，所以三段平级排开、谁也不嵌谁，请求顺序不变
            queryOptionalPlay();
            boolean[] hasIp = {false};
            Log.configItem("装扮抽抽乐", "drawMachine", () -> hasIp[0] = drawMachineScenes());
            // 抽抽乐兑换整项不列：选抽抽乐不顺带兑换，仅定时轮按原开关跑
            if (unlistedAllowed() && IPexchangeBenefit.isRawOn()) {
                if (hasIp[0]) {
                    Log.configItem("抽抽乐兑换", "IPexchangeBenefit", this::ipExchange);
                } else {
                    Log.configItemSkipped("抽抽乐兑换", "IPexchangeBenefit", "本轮没有 IP 抽抽乐活动");
                }
            }
        } catch (Throwable t) {
            // 三段各自都兜了异常，走到这里的基本就是入口查询本身炸了
            Log.configItem("装扮抽抽乐", "drawMachine",
                    () -> Log.reportTask("抽抽乐入口查询", false));
            Log.err(TAG, "queryLoveCabin err:", t);
        }
    }

    /** 日场 + IP 场。@return 本轮有没有 IP 活动（抽抽乐兑换有没有入口） */
    private boolean drawMachineScenes() {
        try {
            drawMachine("ANTFARM_DAILY_DRAW_TASK", "dailyDrawMachine", "ipDrawMachine");

            JSONObject queryDrawMachineActivityjo = new JSONObject(AntFarmRpcCall.queryDrawMachineActivity("ipDrawMachine", "dailyDrawMachine"));
            if (!FarmLog.memoOk(queryDrawMachineActivityjo)) {
                FarmLog.fail("IP抽抽乐活动查询", "IP抽抽乐活动查询", "IP抽抽乐活动查询", "queryDrawMachineActivity", queryDrawMachineActivityjo,
                        "本轮跳过该项", FarmLog.expectedBusiness(queryDrawMachineActivityjo), "阶段=查询/执行");
                return false;
            }
            if (!queryDrawMachineActivityjo.has("otherDrawMachineActivityIds")
                    || queryDrawMachineActivityjo.getJSONArray("otherDrawMachineActivityIds").length() == 0) {
                Log.reportTask("IP抽抽乐", Log.Bucket.SKIPPED);
                return false;
            }
            drawMachine("ANTFARM_IP_DRAW_TASK", "ipDrawMachine", "dailyDrawMachine");
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "queryLoveCabin err:", t);
        }
        return false;
    }

    //自动兑换
    private void ipExchange() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryDrawMachineActivity("dailyDrawMachine", "ipDrawMachine"));
            if (!FarmLog.resultCodeOk(jo)) {
                FarmLog.fail("抽抽乐兑换活动查询", "抽抽乐兑换活动查询", "抽抽乐兑换活动查询", "queryDrawMachineActivity", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONObject activity = jo.optJSONObject("drawMachineActivity");
            if (activity == null) {
                Log.reportTask("抽抽乐兑换活动查询", false);
                return;
            }
            String activityId = activity.optString("activityId");
            if (activityId.isEmpty()) {
                Log.reportTask("抽抽乐兑换活动查询", false);
                return;
            }
            //IPexchangeBenefit选择某种类型商品兑换
            //返回false表示有兑换的或碎片不足，返回true表示全部兑换完毕
            if (IPexchangeBenefit(activityId, "DRESS")) {
                if (IPexchangeBenefit(activityId, "REISSUE_CARD")) {
                    if (IPexchangeBenefit(activityId, "DELICIOUS_FOOD")) {
                        IPexchangeBenefit(activityId, "ANTFARM_IP_DRAW_MALL");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "drawMachine err:", t);
        }
    }

    private void drawMachine(String taskSceneCode, String scene, String otherScenes) {
        doFarmDrawTask(taskSceneCode);
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryDrawMachineActivity(otherScenes, scene));
            int drawTimes = jo.optInt("drawTimes", 0);
            if (drawTimes <= 0) {
                // 原代码不判 memo，这里只拿它区分「查询被拒」和「没抽奖次数」，请求照旧
                Log.reportTask("装扮抽奖::" + scene,
                        jo.has("memo") && !"SUCCESS".equals(jo.optString("memo"))
                                ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
            }
            beginMerged("装扮抽奖::" + scene);
            for (int i = 0; i < drawTimes; i++) {
                boolean ok = Boolean.TRUE.equals(drawMachine(scene));
                addMerged("装扮抽奖::" + scene, ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
                if (!ok) {
                    break;
                }
                TimeUtil.sleep(5000);
            }
            endMerged("装扮抽奖::" + scene, "装扮抽奖", "次");
        } catch (Throwable t) {
            Log.err(TAG, "drawMachine err:", t);
        }
    }

    private void doFarmDrawTask(String taskSceneCode) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listFarmDrawTask(taskSceneCode));
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("抽抽乐任务列表查询::" + taskSceneCode, "抽抽乐任务列表查询", "抽抽乐 · 任务列表", "listFarmDrawTask", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONArray farmTaskList = jo.getJSONArray("farmTaskList");
            if (farmTaskList.length() == 0) {
                Log.reportTask("抽抽乐任务::" + taskSceneCode, Log.Bucket.SKIPPED);
            }
            int total = farmTaskList.length();
            int todo = 0, todoDone = 0, todoSkipped = 0;
            int blackSkipped = 0;
            for (int i = 0; i < farmTaskList.length(); i++) {
                jo = farmTaskList.getJSONObject(i);
                String taskStatus = jo.getString("taskStatus");
                String title = jo.getString("title");
                String taskId = jo.optString("taskId");
                String taskKey = drawTaskKey(taskSceneCode, taskId, title);
                if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                    Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    continue;
                }
                if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                    String awardType = jo.optString("awardType");
                    receiveFarmDrawTaskAward(taskId, title, awardType, taskSceneCode);
                    continue;
                }
                //黑名单任务跳过静默：条目由用户在配置页维护，内容恒定，不打日志
                if (AntFarmDrawMachineTaskList.getValue().contains(title)) {
                    todoSkipped++;
                    blackSkipped++;
                    Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    continue;
                }

                if (TaskStatus.TODO.name().equals(taskStatus)) {
                    todo++;
                    int rightsTimesLimit = jo.optInt("rightsTimesLimit");
                    int rightsTimes = jo.optInt("rightsTimes");
                    int remain = rightsTimesLimit - rightsTimes;
                    // 本日已做成：不再重复上报（省一轮全量重做）。但**多次任务**还有剩余次数时不能跳过，
                    // 否则当天只做成第一次就卡住、永远推不满。
                    if (remain <= 0 && TaskAlternative.verifiedToday(taskId)) {
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                        continue;
                    }
                    boolean matched = false;
                    boolean drawMatchedAllSent = false;

                    if (taskId.contains("EXCHANGE") || taskId.contains("FKDWChuodong") || taskId.contains("GYG2") || taskId.equals("jiatingdongrirongrongwu")) {
                        boolean allSent = remain > 0;
                        for (int j = 0; j < remain; j++) {
                            JSONObject jodoFarmTask = new JSONObject(AntFarmRpcCall.doFarmTask(jo.optString("bizKey"), taskSceneCode));
                            //检查并标记黑名单任务
                            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDrawMachineTaskList", title, jodoFarmTask);
                            if (!FarmLog.success(jodoFarmTask)) {
                                allSent = false;
                            }
                        }
                        TimeUtil.sleep(1000);
                        if (allSent) {
                            TaskAlternative.markVerifiedToday(taskId);
                        }
                        drawMatchedAllSent = allSent;
                        matched = true;
                    }
                    // 兜底：其余任务（商业化/玩游戏/开宝箱/浏览等）统一走完成接口。
                    // 不再按 title/desc 关键字分派：服务端文案一改就会整类任务不执行（列表拿到了却没有任何动作），
                    // 这里改为全部尝试，确实做不了的交给自动拉黑机制剔除
                    if (!matched) {
                        String bizKey = jo.optString("bizKey");
                        // 交易/履约类：finishTask 与 doFarmTask 都会被服务端判风险，直接不申报并交自动黑名单
                        // （本路径不经 TaskAttemptPolicy.handle，拉黑只能在这里做）
                        if (TaskAlternative.isTransactionTask(bizKey)) {
                            // 底线：交易/支付类一次即永久拉黑，绝不伪造
                            MessageUtil.MarkTaskBlackListPermanent("AntFarm", "AntFarmDrawMachineTaskList",
                                    "庄园装扮抽抽乐任务", title);
                            todoSkipped++;
                            FarmLog.result("抽抽乐⏭️交易/履约类[" + title + "]#不申报，已永久拉黑");
                            Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                            continue;
                        }
                        // 服务端偶发返回 limit==times 的 TODO 任务，此时仍尝试一次，避免有任务却整轮不执行
                        int tryTimes = remain > 0 ? remain : 1;
                        String via = null;
                        for (int j = 0; j < tryTimes; j++) {
                            JSONObject jofinishTask = new JSONObject(AntFarmRpcCall.finishTask(taskId, taskSceneCode));
                            if (FarmLog.success(jofinishTask)) {
                                via = "finishTask";
                                continue;
                            }
                            // 游戏类任务的 taskType 服务端拒绝走 finishTask（400000040 不支持rpc调用），
                            // 再用任务的 bizKey 走一次 doFarmTask，两条路都失败才判定该任务做不了
                            JSONObject jodoFarmTask = bizKey.isEmpty()
                                    ? null
                                    : new JSONObject(AntFarmRpcCall.doFarmTask(bizKey, taskSceneCode));
                            if (jodoFarmTask != null && FarmLog.success(jodoFarmTask)) {
                                via = "doFarmTask";
                                continue;
                            }
                            //检查并标记黑名单任务
                            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntFarmDrawMachineTaskList", title, jofinishTask);
                        }
                        TimeUtil.sleep(2000);
                        if (via != null) {
                            todoDone++;
                            // 做成即打当日标记，后续轮次不再重复上报
                            TaskAlternative.markVerifiedToday(taskId);
                            FarmLog.result("抽抽乐🧾完成[" + title + "]");
                            Log.reportTask(taskKey, true);
                        } else {
                            todoSkipped++;
                            FarmLog.result("抽抽乐⚠️未完成[" + title + "]，需在支付宝内手动完成");
                            Log.reportTask(taskKey, false);
                        }
                    } else {
                        // 统计表这里无条件 todoDone++，申报被拒也算做成；计数按 allSent 说实话
                        todoDone++;
                        Log.reportTask(taskKey, drawMatchedAllSent);
                    }
                    TimeUtil.sleep(1000);
                }
                TimeUtil.sleep(2000);
                String awardType = jo.optString("awardType");
                receiveFarmDrawTaskAward(taskId, title, awardType, taskSceneCode);
            }

            // 统计累加到 drawStat*，由 drawMachineGroups 在抽抽乐全部场景跑完后统一打一行
            drawStatBlack += blackSkipped;
            drawStatScenes++;
            drawStatTotal += total;
            drawStatTodo += todo;
            drawStatDone += todoDone;
            drawStatSkipped += todoSkipped;
        } catch (Throwable t) {
            Log.err(TAG, "doFarmDrawActivityTimeTask err:", t);
        }
    }

    private static String drawTaskKey(String taskSceneCode, String taskId, String title) {
        return "farm::draw::" + taskSceneCode + "/" + (taskId == null || taskId.isEmpty() ? title : taskId);
    }

    private void receiveFarmDrawTaskAward(String taskId, String title, String awardType, String taskSceneCode) {
        // 键跟申报侧一致：做完又领奖还是一个任务，领奖被拒就搬到失败桶。
        // 待办没做成也会走到这里领一次（原流程如此），被拒同样是失败，不会把失败洗成成功
        String taskKey = drawTaskKey(taskSceneCode, taskId, title);
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.receiveFarmDrawTimesTaskAward(taskId, awardType, taskSceneCode));
            boolean ok = FarmLog.memoOk(jo);
            Log.reportTask(taskKey, ok);
            if (ok) {
                FarmLog.result("装扮抽奖🎖️领取[" + title + "]奖励");
            }
        } catch (Throwable t) {
            Log.reportTask(taskKey, false);
            Log.err(TAG, "receiveFarmDrawTimesTaskAward err:", t);
        }
    }

    private Boolean drawMachine(String scene) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.drawMachine(scene));
            if (FarmLog.memoOk(jo)) {
                if (!jo.has("title")) {
                    jo = jo.optJSONObject("drawMachinePrize");
                }
                String title = jo.optString("title");
                FarmLog.result("装扮抽奖🎁抽中[" + title + "]");
                if (!title.isEmpty()) {
                    Log.addReward(title, 1);
                }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "drawMachine err:", t);
        }
        return false;
    }

    //返回false表示有兑换的或碎片不足，返回true表示全部兑换完毕
    public boolean IPexchangeBenefit(String activityId, String labelType) {
        beginMerged("抽抽乐兑换::" + labelType);
        try {
            return ipExchangeBenefitInner(activityId, labelType);
        } finally {
            endMerged("抽抽乐兑换::" + labelType, "抽抽乐兑换[" + labelType + "]");
        }
    }

    private boolean ipExchangeBenefitInner(String activityId, String labelType) {
        try {
            String response = AntFarmRpcCall.getItemList(activityId, 10, 0);
            JSONObject respJson = new JSONObject(response);

            if (respJson.optBoolean("success", false) || "100000000".equals(respJson.optString("code"))) {
                int totalCent = 0;
                JSONObject mallAccount = respJson.optJSONObject("mallAccountInfoVO");
                if (mallAccount != null) {
                    JSONObject holdingCount = mallAccount.optJSONObject("holdingCount");
                    if (holdingCount != null) {
                        totalCent = holdingCount.optInt("cent", 0);
                    }
                }
                JSONArray itemVOList = respJson.optJSONArray("itemInfoVOList");
                if (itemVOList == null) {
                    addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SKIPPED);
                    return true;
                }
                boolean reported = false;

                List<JSONObject> allSkus = new ArrayList<>();
                for (int i = 0; i < itemVOList.length(); i++) {
                    JSONObject item = itemVOList.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    JSONArray labelTypeList = item.optJSONArray("labelTypeList");
                    if (labelTypeList == null) {
                        continue;
                    }
                    boolean isRightItem = false;
                    for (int j = 0; j < labelTypeList.length(); j++) {
                        String itemLabelType = labelTypeList.optString(j);
                        if (itemLabelType.contains(labelType)) {
                            isRightItem = true;
                        }
                    }
                    if (!isRightItem) {
                        continue;
                    }
                    boolean itemReachedLimit = isReachedLimit(item);
                    JSONObject minPriceObj = item.optJSONObject("minPrice");
                    int cent = minPriceObj != null ? minPriceObj.optInt("cent", 0) : 0;

                    JSONArray skuList = item.optJSONArray("skuModelList");
                    if (skuList == null) {
                        continue;
                    }
                    for (int j = 0; j < skuList.length(); j++) {
                        JSONObject sku = skuList.optJSONObject(j);
                        if (sku == null) {
                            continue;
                        }
                        sku.put("_spuId", item.optString("spuId"));
                        sku.put("_spuName", item.optString("spuName"));
                        sku.put("_isReachLimit", itemReachedLimit || isReachedLimit(sku));
                        sku.put("_cent", cent);
                        allSkus.add(sku);
                    }
                }
                // 按价格从高到低排序
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    allSkus.sort((JSONObject a, JSONObject b) -> Integer.compare(b.optInt("_cent", 0), a.optInt("_cent", 0)));
                } else {
                    // 低版本用 Collections.sort 兼容
                    Collections.sort(allSkus, new Comparator<JSONObject>() {
                        @Override
                        public int compare(JSONObject a, JSONObject b) {
                            return Integer.compare(b.optInt("_cent", 0), a.optInt("_cent", 0));
                        }
                    });
                }

                for (JSONObject sku : allSkus) {
                    if (sku.optBoolean("_isReachLimit")) {
                        continue;
                    }
                    int cent = sku.optInt("_cent", 0);
                    String skuName = sku.optString("skuName");

                    if (isNoEnoughPoint(sku) || (cent > 0 && totalCent < cent)) {
                        FarmLog.runtime("兑换[" + labelType + "]类最高价值[" + skuName + "]碎片不足(持有" + (totalCent / 100) + "需" + (cent / 100) + ")");
                        // 碎片不足是预期业务状态，算跳过不算失败
                        addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SKIPPED);
                        return false;
                    }
                    break;
                }

                // 执行顺序兑换，按价格从高到低
                for (JSONObject sku : allSkus) {
                    if (sku.optBoolean("_isReachLimit")) {
                        continue;
                    }

                    String skuName = sku.optString("skuName");
                    int cent = sku.optInt("_cent", 0);
                    String extendInfo = sku.optString("skuExtendInfo");
                    int limitCount = extendInfo.contains("20次") ? 20 : (extendInfo.contains("5次") ? 5 : 1);

                    // 【核心逻辑】：如果当前项买不起，直接 return 停止，不再尝试后续更便宜的项目
                    if (isNoEnoughPoint(sku) || (cent > 0 && totalCent < cent)) {
                        FarmLog.runtime("剩余碎片不足以兑换[" + labelType + "]类优先级项 [" + skuName + "] (需 " + (cent / 100) + ")，停止后续兑换任务");
                        if (!reported) {
                            addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SKIPPED);
                        }
                        return false;
                    }

                    int sessionExchangedCount = 0;
                    while (sessionExchangedCount < limitCount) {
                        // 预检查当前余额
                        if (cent > 0 && totalCent < cent) {
                            break;
                        }

                        String result = AntFarmRpcCall.exchangeBenefit(sku.optString("_spuId"), sku.optString("skuId"), activityId, "ANTFARM_IP_DRAW_MALL", "antfarm_villa");

                        JSONObject resObj = new JSONObject(result);
                        String resultCode = resObj.optString("resultCode");

                        // 逐次明细只进运行，计数按类别合并；碎片 cent 计价，花费不计
                        if ("SUCCESS".equals(resultCode)) {
                            sessionExchangedCount++;
                            totalCent -= cent; // 减去花费
                            FarmLog.runtime("兑换装扮👔[" + labelType + "]类[" + skuName + "]#剩余碎片" + (totalCent / 100));
                            addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SUCCESS);
                            reported = true;
                            // 商品名当币种会污染收益汇总，件数未由回包确认，不计收益
                            TimeUtil.sleep(800);
                        } else if ("NO_ENOUGH_POINT".equals(resultCode)) {
                            addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SKIPPED);
                            return false;
                        } else if (resultCode.contains("LIMIT") || resultCode.contains("MAX")) {
                            addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SKIPPED);
                            reported = true;
                            break;
                        } else {
                            FarmLog.diagnose("抽抽乐兑换", "exchangeBenefit", resObj,
                                    "停止兑换该商品", FarmLog.expectedBusiness(resObj),
                                    "类别=" + labelType + "；商品=" + skuName);
                            addMerged("抽抽乐兑换::" + labelType, Log.Bucket.FAILED);
                            reported = true;
                            break;
                        }
                    }
                }
                if (!reported) {
                    // 这一类没商品/全达上限/余额刚好兑不动下一件
                    addMerged("抽抽乐兑换::" + labelType, Log.Bucket.SKIPPED);
                }
                return true;
            } else {
                FarmLog.diagnose("抽抽乐兑换 · 商品查询", "getItemList", respJson,
                        "本轮不兑换", FarmLog.expectedBusiness(respJson), "类别=" + labelType);
                addMerged("抽抽乐兑换::" + labelType, Log.Bucket.FAILED);
                return false;
            }
        } catch (Exception e) {
            addMerged("抽抽乐兑换::" + labelType, Log.Bucket.FAILED);
            Log.err(TAG, "自动兑换异常:", e);
        }
        return false;
    }

    private boolean isReachedLimit(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if ("REACH_LIMIT".equals(jo.optString("itemStatus"))) {
            return true;
        }
        JSONArray list = jo.optJSONArray("itemStatusList");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                String status = list.optString(i);
                if ("REACH_LIMIT".equals(status) || status.contains("LIMIT")) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isNoEnoughPoint(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if ("NO_ENOUGH_POINT".equals(jo.optString("itemStatus"))) {
            return true;
        }
        JSONArray list = jo.optJSONArray("itemStatusList");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                if ("NO_ENOUGH_POINT".equals(list.optString(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 雇佣自家农场的 NPC 并做它的任务：勾选里有当前 NPC 就只做任务，不在才遣返换雇；每只每天只处理一次。
     * <p>失败只记一条日志、不做当天封禁：批次失效/冷却/数量超限都可能在后续轮次自行恢复。
     */
    private void hireNpc() {
        try {
            Set<String> selected = hireNpcList.getValue();
            if (selected == null || selected.isEmpty()) {
                return;
            }
            HireNpc target = null;
            for (HireNpc npc : HireNpc.values()) {
                if (selected.contains(npc.name()) && !limitFlagToday(FLAG_HIRE_NPC_DONE + npc.name())) {
                    target = npc;
                    break;
                }
            }
            if (target == null) {
                // 勾选的 NPC 今天都处理过：保持现状，不再换雇，免得每轮重复遣返与雇佣
                Log.reportTask("雇佣NPC", Log.Bucket.SKIPPED);
                return;
            }

            syncAnimalStatus(ownerFarmId);
            Animal current = findNpcAnimal();
            if (current == null && hiredAnyNpcToday()) {
                // 雇过却认不出来时打印真实字段：认不出会反复雇佣并报数量超限
                if (animals != null) {
                    for (Animal a : animals) {
                        FarmLog.runtime("未识别到NPC：subAnimalType=" + a.subAnimalType
                                + " interact=" + a.animalInteractStatus);
                    }
                }
            }
            if (current != null && !target.animalId.equals(current.animalId)) {
                boolean sentBack = sendBackNpc(current);
                Log.reportTask("遣返NPC::" + current.animalId, sentBack);
                if (!sentBack) {
                    return;
                }
                syncAnimalStatus(ownerFarmId);
                current = null;
            }
            if (current == null) {
                boolean hired = hireNpcAnimal(target);
                Log.reportTask("雇佣NPC::" + target.name(), hired);
                if (!hired) {
                    return;
                }
                TimeUtil.sleep(1000);
                syncAnimalStatus(ownerFarmId);
            }

            // 任务没拉成功就不打当日标记，下一轮继续补做（此时当前 NPC 已是对的，不会再换雇）
            if (doNpcTask(target)) {
                Status.flagToday(FLAG_HIRE_NPC_DONE + target.name());
            }
        } catch (Throwable t) {
            Log.err(TAG, "hireNpc err:", t);
        }
    }

    private Animal findNpcAnimal() {
        if (animals == null) {
            return null;
        }
        for (Animal animal : animals) {
            if (isNpcAnimal(animal)) {
                return animal;
            }
        }
        return null;
    }

    /** 服务端子类型或登记的活动批次 ID 任一命中即为 NPC */
    private boolean isNpcAnimal(Animal animal) {
        return SubAnimalType.NPC.name().equals(animal.subAnimalType) || HireNpc.of(animal.animalId) != null;
    }

    /** 今天是否已经处理过任意一只 NPC（用来区分「本来就没有 NPC」和「雇了但认不出来」）。 */
    private boolean hiredAnyNpcToday() {
        for (HireNpc npc : HireNpc.values()) {
            if (limitFlagToday(FLAG_HIRE_NPC_DONE + npc.name())) {
                return true;
            }
        }
        return false;
    }

    private boolean sendBackNpc(Animal npc) {
        HireNpc leaving = HireNpc.of(npc.animalId);
        String name = leaving == null ? "当前NPC" : leaving.nickName;
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.sendBackNpcAnimal(npc.animalId, npc.currentFarmId, npc.masterFarmId, true));
            String memo = jo.optString("memo");
            if ("SUCCESS".equals(memo)) {
                FarmLog.result("雇佣NPC🐤遣返[" + name + "]");
                return true;
            }
            // 领奖失败但动物其实已离开：按实际状态确认，否则会永远卡在换雇这一步
            if (jo.toString().contains("NPC_ANIMAL03")) {
                syncAnimalStatus(ownerFarmId);
                if (findNpcAnimal() == null) {
                    FarmLog.result("雇佣NPC🐤遣返[" + name + "]");
                    return true;
                }
            }
            FarmLog.diagnose("雇佣NPC · 遣返", "sendBackNpcAnimal", jo, "本轮不换雇", FarmLog.expectedBusiness(jo), "NPC=" + name);
        } catch (Throwable t) {
            Log.err(TAG, "sendBackNpc err:", t);
        }
        return false;
    }

    private boolean hireNpcAnimal(HireNpc npc) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.hireNpcAnimal(npc.animalId, npc.source));
            String memo = jo.optString("memo");
            if ("SUCCESS".equals(memo)) {
                FarmLog.result("雇佣NPC🐤[" + npc.nickName + "]");
                return true;
            }
            FarmLog.diagnose("雇佣NPC · 雇佣", "hireNpcAnimal", jo, "本轮不雇佣", FarmLog.expectedBusiness(jo), "NPC=" + npc.nickName);
        } catch (Throwable t) {
            Log.err(TAG, "hireNpcAnimal err:", t);
        }
        return false;
    }

    /**
     * 完成 NPC 任务并领奖：只申报 {@code taskMode=VIEW} 的任务，申报后重拉列表，最多两趟。
     *
     * @return 任务列表是否成功拿到（拿不到时不打当日标记，下一轮重试）
     */
    private boolean doNpcTask(HireNpc npc) {
        boolean listed = false;
        boolean reported = false;
        for (int round = 0; round < 2; round++) {
            JSONObject jo;
            try {
                jo = new JSONObject(AntFarmRpcCall.listNpcFarmTask(npc.taskSceneCode));
            } catch (Throwable t) {
                Log.reportTask("NPC任务列表查询::" + npc.name(), false);
                Log.err(TAG, "listNpcFarmTask err:", t);
                return listed;
            }
            String memo = jo.optString("memo");
            if (!"SUCCESS".equals(memo)) {
                FarmLog.fail("NPC任务列表查询::" + npc.name(), "NPC任务列表查询",
                        "雇佣NPC · 任务列表", "listNpcFarmTask", jo, "下一轮重试",
                        FarmLog.expectedBusiness(jo), "NPC=" + npc.nickName);
                return listed;
            }
            listed = true;
            JSONArray ja = jo.optJSONArray("farmTaskList");
            if (ja == null || ja.length() == 0) {
                if (!reported) {
                    Log.reportTask("NPC任务::" + npc.name(), Log.Bucket.SKIPPED);
                }
                return true;
            }
            boolean acted = false;
            for (int i = 0; i < ja.length(); i++) {
                JSONObject task = ja.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String status = task.optString("taskStatus");
                String taskId = task.optString("taskId");
                String bizKey = task.optString("bizKey");
                // 两趟共用一个键：第一趟申报、第二趟领奖还是同一个任务。
                // 已领完（RECEIVED 等）不报，免得第二趟拿跳过覆盖刚领到的成功
                String taskKey = "NPC任务::" + npc.name() + "/" + (taskId.isEmpty() ? bizKey : taskId);
                if ("TODO".equals(status) && !("VIEW".equals(task.optString("taskMode")) && !bizKey.isEmpty())) {
                    // 不是浏览类/没 bizKey：这条流程做不了
                    Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    reported = true;
                } else if ("TODO".equals(status)) {
                    JSONObject r;
                    try {
                        r = new JSONObject(AntFarmRpcCall.doFarmTask(bizKey, npc.taskSceneCode));
                    } catch (Throwable t) {
                        Log.reportTask(taskKey, false);
                        reported = true;
                        Log.err(TAG, "doNpcTask err:", t);
                        continue;
                    }
                    boolean ok = "SUCCESS".equals(r.optString("memo"));
                    Log.reportTask(taskKey, ok);
                    reported = true;
                    if (ok) {
                        acted = true;
                    } else {
                        FarmLog.diagnose("雇佣NPC · 任务申报", "doFarmTask", r, "继续其余任务", FarmLog.expectedBusiness(r), "NPC=" + npc.nickName);
                    }
                } else if ("FINISHED".equals(status) && !taskId.isEmpty()) {
                    String awardType = task.optString("awardType", "NPC_ANIMAL_FOOD");
                    int awardCount = task.optInt("awardCount");
                    JSONObject r;
                    try {
                        r = new JSONObject(AntFarmRpcCall.receiveNpcTaskAward(taskId, npc.taskSceneCode, awardType));
                    } catch (Throwable t) {
                        Log.reportTask(taskKey, false);
                        reported = true;
                        Log.err(TAG, "receiveNpcTaskAward err:", t);
                        continue;
                    }
                    boolean ok = "SUCCESS".equals(r.optString("memo"));
                    Log.reportTask(taskKey, ok);
                    reported = true;
                    if (ok) {
                        acted = true;
                        FarmLog.result("雇佣NPC🐤[" + npc.nickName + "]任务奖励[" + awardCount + npc.awardUnitOf(awardType) + "]");
                        // 单位按 NPC 定（awardType 与饲料任务同值），数额是任务列表的 awardCount、领奖回包确认成功才计
                        Log.addReward(npc.awardUnitOf(awardType), awardCount);
                    } else {
                        FarmLog.diagnose("雇佣NPC · 领奖", "receiveNpcTaskAward", r, "继续其余任务", FarmLog.expectedBusiness(r), "NPC=" + npc.nickName);
                    }
                }
            }
            if (!acted) {
                if (!reported) {
                    Log.reportTask("NPC任务::" + npc.name(), Log.Bucket.SKIPPED);
                }
                return true;
            }
        }
        return true;
    }

    /* 雇佣好友小鸡 */
    private void hireAnimal() {
        // 蹲点子任务也会直接调这里：自己包「雇佣小鸡」的一段，两条路都落同一项
        Log.configItem("雇佣小鸡", "hireAnimal", this::hireAnimalInner);
    }

    private void hireAnimalInner() {
        try {
            syncAnimalStatus(ownerFarmId);
            if (!AnimalFeedStatus.EATING.name().equals(ownerAnimal.animalFeedStatus)) {
                Log.reportTask("雇佣好友小鸡", Log.Bucket.SKIPPED);
                return;
            }
            int count = 3 - animals.length;
            if (count <= 0) {
                Log.reportTask("雇佣好友小鸡", Log.Bucket.SKIPPED);
                return;
            }
            FarmLog.runtime("雇佣小鸡👷[当前可雇佣小鸡数量:" + count + "只]");
            if (foodStock < 50) {
                FarmLog.runtime("饲料不足，暂不雇佣");
                Log.reportTask("雇佣好友小鸡", Log.Bucket.SKIPPED);
                return;
            }
            boolean attempted = false;
            beginMerged("雇佣好友小鸡");

            boolean hasNext;
            int pageStartSum = 0;
            Set<String> hireAnimalSet = hireAnimalList.getValue();
            do {
                JSONObject jo = new JSONObject(AntFarmRpcCall.rankingList(pageStartSum));
                if (!FarmLog.memoOk(jo)) {
                    FarmLog.fail("雇佣排行查询", "雇佣排行查询", "雇佣小鸡 · 排行查询",
                            "rankingList", jo, "本轮不雇佣", FarmLog.expectedBusiness(jo), "阶段=排行查询");
                    endMerged("雇佣好友小鸡", "雇佣好友小鸡");
                    return;
                }
                JSONArray rankingList = jo.getJSONArray("rankingList");
                hasNext = jo.getBoolean("hasNext");
                pageStartSum += rankingList.length();
                for (int i = 0; i < rankingList.length() && count > 0; i++) {
                    jo = rankingList.getJSONObject(i);
                    String userId = jo.getString("userId");
                    boolean isHireAnimal = hireAnimalSet.contains(userId);
                    if (hireAnimalType.getValue() != HireAnimalType.HIRE) {
                        isHireAnimal = !isHireAnimal;
                    }
                    if (!isHireAnimal || userId.equals(UserIdMap.getCurrentUid())) {
                        continue;
                    }
                    String actionTypeListStr = jo.getJSONArray("actionTypeList").toString();
                    if (actionTypeListStr.contains("can_hire_action")) {
                        attempted = true;
                        boolean hired = Boolean.TRUE.equals(hireAnimalAction(userId));
                        addMerged("雇佣好友小鸡", hired ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
                        if (hired) {
                            count--;
                            autoFeedAnimal();
                        }
                    }
                }
            } while (hasNext && count > 0);

            endMerged("雇佣好友小鸡", "雇佣好友小鸡");
            if (count > 0) {
                FarmLog.runtime("没有足够的小鸡可以雇佣");
                if (!attempted) {
                    Log.reportTask("雇佣好友小鸡", Log.Bucket.SKIPPED);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "hireAnimal err:", t);
        } finally {
            long updateTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
            String taskId = "UPDATE|HIRE|" + ownerFarmId;
            addChildTask(new ChildModelTask(taskId, "UPDATE", this::autoHireAnimal, updateTime));
        }
    }

    // 只排蹲点子任务、自己不雇佣，不计数（真跑的 hireAnimal 自己定论）
    private void autoHireAnimal() {
        try {
            syncAnimalStatus(ownerFarmId);
            for (Animal animal : animals) {
                if (!SubAnimalType.WORK.name().equals(animal.subAnimalType) || isNpcAnimal(animal)) {
                    continue;
                }
                String taskId = "HIRE|" + animal.animalId;
                if (!hasChildTask(taskId)) {
                    long beHiredEndTime = animal.beHiredEndTime;
                    addChildTask(new ChildModelTask(taskId, "HIRE", this::hireAnimal, beHiredEndTime));
                    FarmLog.runtime("添加蹲点雇佣👷在[" + TimeUtil.getCommonDate(beHiredEndTime) + "]执行");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "autoHireAnimal err:", t);
        }
    }

    private Boolean hireAnimalAction(String userId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterFarm("", userId));
            if (!FarmLog.memoOk(jo)) {
                return false;
            }
            jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO");
            String farmId = jo.getString("farmId");
            JSONArray animals = jo.getJSONArray("animals");
            for (int i = 0, len = animals.length(); i < len; i++) {
                JSONObject animal = animals.getJSONObject(i);
                if (Objects.equals(animal.getJSONObject("masterUserInfoVO").getString("userId"), userId)) {
                    String animalId = animal.getString("animalId");
                    jo = new JSONObject(AntFarmRpcCall.hireAnimal(farmId, animalId));
                    if (FarmLog.memoOk(jo)) {
                        foodStock = jo.getInt("foodStock");
                        int reduceFoodNum = jo.getInt("reduceFoodNum");
                        FarmLog.runtime("雇佣小鸡👷雇佣[" + UserIdMap.getMaskName(userId) + "]#消耗[" + reduceFoodNum + "g饲料]");
                        Log.addSpending("饲料g", reduceFoodNum);
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "hireAnimalAction err:", t);
        }
        return false;
    }

    private void drawGameCenterAward() {
        beginMerged("开宝箱");
        try {
            drawGameCenterAwardInner();
        } finally {
            endMerged("开宝箱", "开宝箱");
        }
    }

    private void drawGameCenterAwardInner() {
        try {
            int opened = 0;
            // 同轮内连做：上报新拿到的额度当场开掉，不必等下一轮任务运行
            for (int round = 0; round < MAX_GAME_DRAW_ROUND; round++) {
                JSONObject jo = new JSONObject(AntFarmRpcCall.queryGameList());
                if (!jo.optBoolean("success")) {
                    FarmLog.fail("游戏宝箱查询", "游戏宝箱查询", "游戏宝箱 · 查询",
                            "queryGameList", jo, "本轮不开宝箱", FarmLog.expectedBusiness(jo), "阶段=查询");
                    return;
                }
                // 2. 获取宝箱领取权限数据
                JSONObject drawRights = jo.optJSONObject("gameCenterDrawRights");
                if (drawRights == null) {
                    FarmLog.fail("游戏宝箱查询", "游戏宝箱查询", "游戏宝箱 · 查询",
                            "queryGameList", jo, "本轮不开宝箱", false, "阶段=查询；缺 gameCenterDrawRights");
                    return;
                }
                // 3. 处理当前可开启的宝箱
                int quotaCanUse = drawRights.optInt("quotaCanUse"); // 当前可开宝箱数
                boolean openFailed = false;
                if (quotaCanUse > 0) {
                    FarmLog.runtime("当前有 " + quotaCanUse + " 个宝箱待开启...");

                    while (quotaCanUse > 0) {
                        // 调用开启宝箱接口
                        String drawResStr = AntFarmRpcCall.drawGameCenterAward(1);
                        JSONObject drawRes = new JSONObject(drawResStr);

                        if (drawRes.optBoolean("success")) {
                            // 更新剩余可开启次数
                            JSONObject nextRights = drawRes.optJSONObject("gameCenterDrawRights");
                            quotaCanUse = (nextRights != null) ? nextRights.optInt("quotaCanUse") : (quotaCanUse - 1);

                            // 解析奖励列表并拼接日志
                            JSONArray awardList = drawRes.optJSONArray("gameCenterDrawAwardList");
                            List<String> awardStrings = new ArrayList<>();
                            if (awardList != null) {
                                for (int i = 0; i < awardList.length(); i++) {
                                    JSONObject item = awardList.getJSONObject(i);
                                    String awardName = item.optString("awardName");
                                    int awardCount = item.optInt("awardCount");
                                    awardStrings.add(awardName + "*" + awardCount);
                                    if (!awardName.isEmpty()) {
                                        Log.addReward(awardName, awardCount);
                                    }
                                }
                            }
                            String awardLog = String.join(",", awardStrings);
                            FarmLog.runtime("小鸡乐园🎁开宝箱得[" + awardLog + "]");
                            opened++;
                            addMerged("开宝箱", Log.Bucket.SUCCESS);
                            TimeUtil.sleep(3000);
                        } else {
                            FarmLog.diagnose("游戏宝箱 · 开宝箱", "drawGameCenterAward", drawRes,
                                    "本轮不再开", FarmLog.expectedBusiness(drawRes), "阶段=开宝箱");
                            addMerged("开宝箱", Log.Bucket.FAILED);
                            openFailed = true;
                            break; // 开启失败则退出循环
                        }
                    }
                }
                if (openFailed) {
                    return;
                }

                // 4. 处理剩余任务（判断是否需要刷任务）
                int limit = drawRights.optInt("quotaLimit"); // 每日上限
                int used = drawRights.optInt("usedQuota");   // 今日已开数量
                int remainToTask = limit - used;
                if (remainToTask <= 0) {
                    FarmLog.runtime("今日 " + limit + " 个金蛋任务已全部满额");
                    if (opened == 0) {
                        Log.reportTask("游戏宝箱", Log.Bucket.SKIPPED);
                    }
                    return;
                }
                if (quotaCanUse > 0) {
                    // 开箱中途退出（次数没归零）：服务端可能已入账新额度，重新读一遍再决定
                    continue;
                }
                if (Status.getIntFlagToday(FLAG_GAME_DRAW_TASK_TRY) >= MAX_GAME_DRAW_TASK_TRY) {
                    // 额度还没刷满、但今日尝试次数用完了：待处理，不是没活
                    Log.reportTask("刷宝箱额度", Log.Bucket.PENDING);
                    return;
                }
                // 本地 quotaCanUse/used 已被本次开箱流程改过，不能当基线，先回读一次真实值
                JSONObject beforeJo = new JSONObject(AntFarmRpcCall.queryGameList());
                JSONObject beforeRights = beforeJo.optJSONObject("gameCenterDrawRights");
                int beforeUsed = beforeRights != null ? beforeRights.optInt("usedQuota", used) : used;
                int beforeQuota = beforeRights != null ? beforeRights.optInt("quotaCanUse", quotaCanUse) : quotaCanUse;
                // report 是异步线程，上报完立刻回读会读到旧状态，这里用同步版
                int successes = GameTask.Farm_ddply.reportSync("庄园", remainToTask);
                if (successes <= 0) {
                    Log.reportTask("刷宝箱额度", false);
                    return;
                }
                // 支付宝侧入账仍是异步的：等一会儿再回读，否则会把已入账的读成旧值
                TimeUtil.sleep(3000);
                JSONObject afterJo = new JSONObject(AntFarmRpcCall.queryGameList());
                JSONObject afterRights = afterJo.optJSONObject("gameCenterDrawRights");
                int afterQuota = afterRights != null ? afterRights.optInt("quotaCanUse", beforeQuota) : beforeQuota;
                int afterUsed = afterRights != null ? afterRights.optInt("usedQuota", beforeUsed) : beforeUsed;
                if (afterQuota <= beforeQuota && afterUsed <= beforeUsed) {
                    Status.setIntFlagToday(FLAG_GAME_DRAW_TASK_TRY,
                            Status.getIntFlagToday(FLAG_GAME_DRAW_TASK_TRY) + 1);
                    FarmLog.runtime("小鸡乐园🎁刷任务未推进#稍后重试[第"
                            + Status.getIntFlagToday(FLAG_GAME_DRAW_TASK_TRY) + "/"
                            + MAX_GAME_DRAW_TASK_TRY + "次]");
                    // 上报成了、额度还没入账：待处理
                    Log.reportTask("刷宝箱额度", Log.Bucket.PENDING);
                    return;
                }
                // 有推进就重置计数，回到循环开头把新额度开掉
                Status.setIntFlagToday(FLAG_GAME_DRAW_TASK_TRY, 0);
                FarmLog.runtime("小鸡乐园🎁刷任务生效#可用次数[" + beforeQuota + "→" + afterQuota + "]");
            }
            // 同轮连做上限到了还没满额：剩下的留给下一轮
            Log.reportTask("刷宝箱额度", Log.Bucket.PENDING);

            /*
                JSONObject gameDrawAwardActivity = jo.getJSONObject("gameDrawAwardActivity");
                int canUseTimes = gameDrawAwardActivity.getInt("canUseTimes");
                while (canUseTimes > 0) {
                    try {
                        jo = new JSONObject(AntFarmRpcCall.drawGameCenterAward());
                        if (jo.optBoolean("success")) {
                            canUseTimes = jo.getInt("drawRightsTimes");
                            JSONArray gameCenterDrawAwardList = jo.optJSONArray("gameCenterDrawAwardList");
                            if (gameCenterDrawAwardList != null) {
                                ArrayList<String> awards = new ArrayList<String>();
                                for (int i = 0; i < gameCenterDrawAwardList.length(); i++) {
                                    JSONObject gameCenterDrawAward = gameCenterDrawAwardList.optJSONObject(i);
                                    if (gameCenterDrawAward == null) {
                                        continue;
                                    }
                                    int awardCount = gameCenterDrawAward.optInt("awardCount", 0);
                                    String awardName = gameCenterDrawAward.optString("awardName", "");
                                    if (!awardName.isEmpty()) {
                                        awards.add(awardName + "*" + awardCount);
                                    }
                                }
                                FarmLog.result("小鸡乐园🎮开宝箱得[" + StringUtil.collectionJoinString(",", awards) + "]");
                            }
                        }
                        else {
                            FarmLog.diagnose("游戏宝箱 · 开宝箱", "drawGameCenterAward", jo,
                                    "本轮不再开", FarmLog.expectedBusiness(jo), "阶段=开宝箱");
                        }
                    }
                    catch (Throwable t) {
                        Log.err(TAG, "drawGameCenterAward err:", t);
                    }
                    finally {
                        TimeUtil.sleep(3000);
                    }
                }*/
        } catch (Throwable t) {
            Log.err(TAG, "drawGameCenterAward err:", t);
        }
    }

    // 装扮焕新
    private void ornamentsDressUp() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.listOrnaments());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("装扮焕新", "装扮焕新", "装扮焕新", "listOrnaments", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            List<JSONObject> list = new ArrayList<>();
            JSONArray achievementOrnaments = jo.getJSONArray("achievementOrnaments");
            long takeOffTime = System.currentTimeMillis();
            for (int i = 0; i < achievementOrnaments.length(); i++) {
                jo = achievementOrnaments.getJSONObject(i);
                if (!jo.optBoolean("acquired")) {
                    continue;
                }
                if (jo.has("takeOffTime")) {
                    takeOffTime = jo.getLong("takeOffTime");
                }
                String resourceKey = jo.getString("resourceKey");
                String name = jo.getString("name");
                if (ornamentsDressUpList.getValue().contains(resourceKey)) {
                    list.add(jo);
                }
                FarmOrnamentsIdMap.add(resourceKey, name);
            }
            FarmOrnamentsIdMap.save(UserIdMap.getCurrentUid());
            if (list.isEmpty() || takeOffTime + TimeUnit.DAYS.toMillis(ornamentsDressUpDays.getValue() - 15) > System.currentTimeMillis()) {
                Log.reportTask("装扮焕新", Log.Bucket.SKIPPED);
                return;
            }

            jo = list.get(RandomUtil.nextInt(0, list.size() - 1));
            if (saveOrnaments(jo)) {
                FarmLog.result("装扮焕新✨[" + jo.getString("name") + "]");
                Log.reportTask("装扮焕新", true);
            } else {
                Log.reportTask("装扮焕新", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "ornamentsDressUp err:", t);
        }
    }

    private Boolean saveOrnaments(JSONObject ornaments) {
        try {
            String animalId = ownerAnimal.animalId;
            String farmId = ownerFarmId;
            String ornamentsSets = getOrnamentsSets(ornaments.getJSONArray("sets"));
            JSONObject jo = new JSONObject(AntFarmRpcCall.saveOrnaments(animalId, farmId, ornamentsSets));
            return FarmLog.memoOk(jo);
        } catch (Throwable t) {
            Log.err(TAG, "saveOrnaments err:", t);
        }
        return false;
    }

    private String getOrnamentsSets(JSONArray sets) {
        StringBuilder ornamentsSets = new StringBuilder();
        try {
            for (int i = 0; i < sets.length(); i++) {
                JSONObject set = sets.getJSONObject(i);
                if (i > 0) {
                    ornamentsSets.append(",");
                }
                ornamentsSets.append(set.getString("id"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "getOrnamentsSets err:", t);
        }
        return ornamentsSets.toString();
    }

    // 一起拿小鸡饲料
  /*  private void letsGetChickenFeedTogether() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.letsGetChickenFeedTogether());
            if (jo.optBoolean("success")) {
                String bizTraceId = jo.getString("bizTraceId");
                JSONArray p2pCanInvitePersonDetailList = jo.getJSONArray("p2pCanInvitePersonDetailList");
                
                int canInviteCount = 0;
                int hasInvitedCount = 0;
                List<String> userIdList = new ArrayList<>(); // 保存 userId
                for (int i = 0; i < p2pCanInvitePersonDetailList.length(); i++) {
                    JSONObject personDetail = p2pCanInvitePersonDetailList.optJSONObject(i);
                    if (personDetail == null) {
                        continue;
                    }
                    String inviteStatus = personDetail.optString("inviteStatus", "");
                    String userId = personDetail.optString("userId", "");
                    if (userId.isEmpty()) {
                        continue;
                    }
                    
                    if (inviteStatus.equals("CAN_INVITE")) {
                        userIdList.add(userId);
                        canInviteCount++;
                    }
                    else if (inviteStatus.equals("HAS_INVITED")) {
                        hasInvitedCount++;
                    }
                }
                
                int invitedToday = hasInvitedCount;
                
                int remainingInvites = 5 - invitedToday;
                int invitesToSend = Math.min(canInviteCount, remainingInvites);
                
                if (invitesToSend == 0) {
                    return;
                }
                
                Set<String> getFeedSet = getFeedList.getValue();
                
                //if (getFeedType.getValue() == GetFeedType.GIVE) {
                    //for (String userId : userIdList) {
                        //if (invitesToSend <= 0) {
                            //                            FarmLog.runtime("已达到最大邀请次数限制，停止发送邀请。");
                            //break;
                        //}
                        //if (getFeedSet.contains(userId)) {
                         //   jo = new JSONObject(AntFarmRpcCall.giftOfFeed(bizTraceId, userId));
                            //if (jo.optBoolean("success")) {
                                //FarmLog.runtime("一起拿小鸡饲料🥡 [送饲料：" + UserIdMap.getMaskName(userId) + "]");
                                //invitesToSend--; // 每成功发送一次邀请，减少一次邀请次数
                            //}
                            //else {
                                //FarmLog.result("邀请失败：" + jo);
                                //break;
                            //}
                        //}
                        //else {
                            //                            FarmLog.runtime("用户 " + UserIdMap.getMaskName(userId) + "
                            // 不在勾选的好友列表中，不发送邀请。");
                     //   }
                  //  }
             //   }
                else {
                    Random random = new Random();
                    for (int j = 0; j < invitesToSend; j++) {
                        int randomIndex = random.nextInt(userIdList.size());
                        String userId = userIdList.get(randomIndex);
                        
                        jo = new JSONObject(AntFarmRpcCall.giftOfFeed(bizTraceId, userId));
                        if (jo.optBoolean("success")) {
                            FarmLog.runtime("一起拿小鸡饲料🥡 [送饲料：" + UserIdMap.getMaskName(userId) + "]");
                        }
                        else {
                            FarmLog.diagnose("一起拿饲料 · 邀请", "giftOfFeed", jo,
                                    "停止继续邀请", FarmLog.expectedBusiness(jo), "阶段=邀请");
                            break;
                        }
                        userIdList.remove(randomIndex);
                    }
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "letsGetChickenFeedTogether err:", t);
        }
    }  */

    private void family() {
        if (StringUtil.isEmpty(ownerGroupId)) {
            Log.configItemSkipped("亲密家庭", "family", "没取到家庭 groupId，可能还没加入家庭");
            if (unlistedAllowed() && buyFurniture.isRawOn()) {
                Log.configItemSkipped("购买家具", "buyFurniture", "没取到家庭 groupId");
            }
            return;
        }
        // 检查 ExtensionsHandle 是否存在（ExtensionsHandleAlpha 没打包，这条恒为空操作，不计数）
        try {
            Class.forName("io.github.aw1y2z.sesame.model.extensions.ExtensionsHandle");
            ExtensionsHandle.handleAlphaRequest("antFarm", "doFamilyTask", null);
        } catch (ClassNotFoundException e) {
            FarmLog.runtime("ExtensionsHandle 类未找到，跳过扩展处理");
        }
        // 家庭选项是多选、不是各自的开关字段，统一挂总开关这一项、逐选项记内部任务；
        // 购买家具是独立开关，家庭跑完再平级包它（活动 id 从家庭回包带出来，请求顺序不变）
        String[] decorationCoinActivityId = {null};
        boolean[] reachedBuy = {false};
        Log.configItem("亲密家庭", "family", () -> familyInner(decorationCoinActivityId, reachedBuy));
        // 购买家具整项不列：选亲密家庭不顺带买家具，仅定时轮按原开关跑
        if (unlistedAllowed() && buyFurniture.isRawOn()) {
            if (!reachedBuy[0]) {
                Log.configItemSkipped("购买家具", "buyFurniture", "亲密家庭没跑完，没拿到装修商城活动");
            } else if (StringUtil.isEmpty(decorationCoinActivityId[0])) {
                Log.configItemSkipped("购买家具", "buyFurniture", "服务端没下发装修商城活动");
            } else if (Status.hasDecorationThisWeek()) {
                Log.configItemSkipped("购买家具", "buyFurniture", "本周已检查过，每周一次");
            } else {
                Log.configItem("购买家具", "buyFurniture", () -> {
                    fitmentBoughtCategories = 0;
                    fitmentExchange(decorationCoinActivityId[0], "", 0, false);
                    Status.markDecorationThisWeek();
                    if (Log.currentScopeEmpty()) {
                        // 装修金为 0/全达上限/刚好买不动下一件
                        Log.reportTask("购买家具", Log.Bucket.SKIPPED);
                    }
                });
            }
        }
    }

    private void familyInner(String[] decorationCoinActivityId, boolean[] reachedBuy) {
        try {
            JSONObject joenterFamily = enterFamily();
            JSONObject jo;
            if (joenterFamily == null) {
                Log.reportTask("亲密家庭查询", false);
                return;
            }
            ownerGroupId = joenterFamily.getString("groupId");
            int familyAwardNum = joenterFamily.getInt("familyAwardNum");
            boolean familySignTips = joenterFamily.getBoolean("familySignTips");
            JSONObject assignFamilyMemberInfo = joenterFamily.optJSONObject("assignFamilyMemberInfo");
            boolean feedFriendLimit = joenterFamily.optBoolean("feedFriendLimit", false);
            JSONArray familyAnimals = joenterFamily.getJSONArray("animals");
            JSONArray EatTogetherUserIds = new JSONArray();
            // 修复：创建新的 JSONArray 副本，避免修改原始 familyAnimals
            JSONArray familyAnimalsExceptUser = new JSONArray();
            for (int i = 0; i < familyAnimals.length(); i++) {
                jo = familyAnimals.getJSONObject(i);
                String userId = jo.getString("userId");
                EatTogetherUserIds.put(userId);
                if (!userId.equals(UserIdMap.getCurrentUid())) {
                    familyAnimalsExceptUser.put(jo);
                }
            }
            // 获取家庭成员ID列表
            List<String> familyUserIds = new ArrayList<>();
            boolean fedMember = false;
            beginMerged("帮喂成员");
            for (int i = 0; i < familyAnimals.length(); i++) {
                jo = familyAnimals.getJSONObject(i);
                String animalId = jo.getString("animalId");
                String userId = jo.getString("userId");
                familyUserIds.add(userId);
                if (animalId.equals(ownerAnimal.animalId)) {
                    continue;
                }
                String farmId = jo.getString("farmId");
                JSONObject animalStatusVO = jo.getJSONObject("animalStatusVO");
                String animalFeedStatus = animalStatusVO.getString("animalFeedStatus");
                String animalInteractStatus = animalStatusVO.getString("animalInteractStatus");
                if (AnimalInteractStatus.HOME.name().equals(animalInteractStatus) && AnimalFeedStatus.HUNGRY.name().equals(animalFeedStatus)) {
                    // feedFriendLimit 是服务端"今日帮喂已达上限"的信号，已满就不必逐个成员再试
                    if (familyOptions.getValue().contains("familyFeed") && !feedFriendLimit) {
                        fedMember = true;
                        feedFriendAnimal(farmId, "帮喂成员");
                    }
                }
            }
            if (familyOptions.getValue().contains("familyFeed") && !fedMember) {
                // 今日帮喂已达上限，或没有成员在家挨饿
                Log.reportTask("帮喂成员", Log.Bucket.SKIPPED);
            }
            endMerged("帮喂成员", "帮喂成员");

            // 串门扭蛋（XR AntFamily：无独立开关，家庭一跑有就领，只记更新记录）
            receiveFamilyVisitAwards(joenterFamily);

            // 家庭签到
            if (familyOptions.getValue().contains("familySign")) {
                if (familySignTips) {
                    familySign();
                } else {
                    Log.reportTask("家庭签到", Log.Bucket.SKIPPED);
                }
            }
            // 顶梁柱功能
            if (familyOptions.getValue().contains("assignRights")) {
                if (assignFamilyMemberInfo != null && !"USED".equals(assignFamilyMemberInfo.getJSONObject("assignRights").optString("status"))
                        && UserIdMap.getCurrentUid().equals(assignFamilyMemberInfo.getJSONObject("assignRights").optString("assignRightsOwner"))) {
                    assignFamilyMember(assignFamilyMemberInfo, familyUserIds);
                } else {
                    // 没下发/已用过/不是家里的顶梁柱
                    Log.reportTask("顶梁柱", Log.Bucket.SKIPPED);
                }
                /*else {
                    FarmLog.runtime("家庭任务🏡[使用顶梁柱特权] 不是家里的顶梁柱！");
                     移除选项，避免重复检查
                    familyOptions.getValue().remove("assignRights");
                }*/
            }

            // 领取家庭奖励
            if (familyOptions.getValue().contains("familyClaimReward")) {
                if (familyAwardNum > 0) {
                    familyAwardList();
                } else {
                    Log.reportTask("家庭奖励", Log.Bucket.SKIPPED);
                }
            }

            JSONArray familyInteractActions = joenterFamily.optJSONArray("familyInteractActions");
            JSONObject eatTogetherConfig = joenterFamily.getJSONObject("eatTogetherConfig");
            //家庭请客吃饭
            boolean canEatTogether = true;
            if (familyInteractActions != null) {
                for (int i = 0; i < familyInteractActions.length(); i++) {
                    JSONObject familyInteractAction = familyInteractActions.getJSONObject(i);
                    if ("EatTogether".equals(familyInteractAction.optString("familyInteractType"))) {
                        canEatTogether = false;
                    }
                }
            }
            // 一起吃饭
            if (familyOptions.getValue().contains("familyEatTogether")) {
                if (canEatTogether && eatTogetherConfig.has("periodItemList")) {
                    familyEatTogether(ownerGroupId, EatTogetherUserIds);
                } else {
                    Log.reportTask("美食请客", Log.Bucket.SKIPPED);
                }
            }

            // 道早安
            if (familyOptions.getValue().contains("familyTaskAward")) {
                familyTaskComplete();
            }

            if (familyOptions.getValue().contains("deliverMsgSend")) {
                deliverMsgSend(familyAnimalsExceptUser, familyUserIds);
            }

            // 分享给好友（邀请加入家庭，绑定类整项不列）：选亲密家庭不顺带邀请，
            // 仅定时轮按原选项跑
            if (unlistedAllowed() && familyOptions.getValue().contains("shareToFriends")) {
                familyShareToFriends(ownerGroupId, familyUserIds, notInviteList);
            }

            // 购买家具（XR 220012 独立开关，每周一次）：活动 id 带回 family() 平级包项
            decorationCoinActivityId[0] = joenterFamily.optString("decorationCoinActivityId");
            reachedBuy[0] = true;
            if (Log.currentScopeEmpty()) {
                Log.reportTask("亲密家庭", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "family err:", t);
        }
    }

    /** 串门扭蛋：遍历 familyDrawInfo.visitFamilyAnimalList 无条件领取（XR B bc1304-1467） */
    private void receiveFamilyVisitAwards(JSONObject joenterFamily) {
        try {
            JSONObject familyDrawInfo = joenterFamily.optJSONObject("familyDrawInfo");
            JSONArray visitList = familyDrawInfo == null ? null : familyDrawInfo.optJSONArray("visitFamilyAnimalList");
            if (visitList == null) {
                return;
            }
            beginMerged("串门扭蛋");
            for (int i = 0; i < visitList.length(); i++) {
                JSONObject item = visitList.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String resp = AntFarmRpcCall.receiveFamilyVisitAward(item.optString("friendUserId"), item.optString("uniqueId"));
                // XR 不看回包无条件打领取行；日志规范不假报：按 antfarm 通用的
                // memo=SUCCESS（或 success=true）判定，回包形态没实包证实过
                boolean ok = false;
                JSONObject r = null;
                try {
                    r = new JSONObject(resp);
                    ok = "SUCCESS".equals(r.optString("memo")) || r.optBoolean("success");
                } catch (Throwable ignored) {
                }
                if (ok) {
                    FarmLog.runtime("亲密家庭🏠领取好友[" + item.optString("friendUserNickName") + "]扭蛋");
                } else {
                    FarmLog.diagnose("亲密家庭 · 串门扭蛋", "receiveFamilyVisitAward",
                            FarmLog.codeOf(r), FarmLog.messageOf(r), resp,
                            "继续领取其余扭蛋", r != null && FarmLog.expectedBusiness(r),
                            "好友=" + item.optString("friendUserNickName"), "", "");
                }
                addMerged("串门扭蛋", ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
            }
            endMerged("串门扭蛋", "串门扭蛋");
        } catch (Throwable t) {
            Log.err(TAG, "receiveFamilyVisitAwards err:", t);
        }
    }

    // 装修商城（XR E/H）：余额 F 与买到过的分类数 G 为跨分类全局
    private double fitmentBalance;
    private int fitmentBoughtCategories;

    private void fitmentExchange(String activityId, String labelType, int startIndex, boolean bought) {
        try {
            String response = AntFarmRpcCall.fitmentItemList(activityId, labelType, startIndex);
            if (StringUtil.isEmpty(response)) {
                Log.reportTask("装修商城查询::" + labelType + "/" + startIndex, false);
                return;
            }
            JSONObject jo = new JSONObject(response);
            if (!isFitmentSuccess(jo)) {
                Log.reportTask("装修商城查询::" + labelType + "/" + startIndex, false);
                return;
            }
            JSONArray items = jo.optJSONArray("itemInfoVOList");
            if (items == null) {
                items = new JSONArray();
            }
            JSONObject mallAccount = jo.optJSONObject("mallAccountInfoVO");
            JSONObject holdingCount = mallAccount == null ? null : mallAccount.optJSONObject("holdingCount");
            fitmentBalance = holdingCount == null ? 0 : holdingCount.optDouble("amount", 0);
            if (fitmentBalance <= 0) {
                return;
            }
            boolean allCompleted = true;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null || "REACH_LIMIT".equals(item.optString("itemStatus"))) {
                    continue;
                }
                JSONArray skuList = item.optJSONArray("skuModelList");
                if (skuList == null) {
                    continue;
                }
                boolean itemBought = false;
                boolean completed = true;
                for (int j = 0; j < skuList.length(); j++) {
                    JSONObject sku = skuList.optJSONObject(j);
                    if (sku == null || "REACH_LIMIT".equals(sku.optString("skuRuleResult"))) {
                        continue;
                    }
                    JSONObject price = sku.optJSONObject("price");
                    double amount = price == null ? 0 : price.optDouble("amount", 0);
                    boolean ok = false;
                    if (fitmentBalance >= amount) {
                        String result = AntFarmRpcCall.fitmentExchangeBenefit(activityId, sku.optString("spuId"), sku.optString("skuId"));
                        if (!StringUtil.isEmpty(result) && isFitmentSuccess(new JSONObject(result))) {
                            ok = true;
                        } else {
                            // 钱够却被拒才是失败；装修金不够不报，收尾统一跳过
                            Log.reportTask("购买家具::" + sku.optString("skuId"), false);
                        }
                    }
                    if (!ok) {
                        completed = false;
                        break;
                    }
                    fitmentBalance -= amount;
                    itemBought = true;
                    FarmLog.result("亲密家庭🏠装修商城购买[" + sku.optString("skuName") + "]剩" + formatFitmentAmount(fitmentBalance) + "装修金");
                    Log.reportTask("购买家具::" + sku.optString("skuId"), true);
                    if (!sku.optString("skuName").isEmpty()) {
                        Log.addReward(sku.optString("skuName"), 1);
                    }
                    // 装修金是小数金额，整型花费会丢零头，不计花费
                }
                bought = bought || itemBought;
                if (!completed) {
                    allCompleted = false;
                }
            }
            if (allCompleted) {
                return;
            }
            // XR sleep(executeIntervalInt)，已证实 2000ms（spec-0.1906）
            TimeUtil.sleep(2000);
            if (jo.optBoolean("hasMore")) {
                fitmentExchange(activityId, labelType, startIndex + 10, bought);
                return;
            }
            if (bought) {
                fitmentBoughtCategories++;
            }
            if (fitmentBoughtCategories >= 3) {
                return;
            }
            String currentLabel = StringUtil.isEmpty(labelType) ? jo.optString("itemLabelType") : labelType;
            fitmentNextCategory(activityId, jo.optJSONArray("labelTypeList"), currentLabel);
        } catch (Throwable t) {
            Log.err(TAG, "fitmentExchange err:", t);
        }
    }

    /** XR H：切到 labelTypeList 的下一个分类（bought 重置） */
    private void fitmentNextCategory(String activityId, JSONArray labelTypeList, String currentLabel) {
        if (labelTypeList == null || labelTypeList.length() == 0) {
            return;
        }
        int index = -1;
        for (int i = 0; i < labelTypeList.length(); i++) {
            JSONObject label = labelTypeList.optJSONObject(i);
            if (label != null && label.optString("labelId").equals(currentLabel)) {
                index = i;
                break;
            }
        }
        if (index < 0 || index == labelTypeList.length() - 1) {
            return;
        }
        JSONObject next = labelTypeList.optJSONObject(index + 1);
        if (next == null) {
            return;
        }
        FarmLog.runtime("亲密家庭🏠装修商城切换分类[" + next.optString("labelName") + "]");
        fitmentExchange(activityId, next.optString("labelId"), 0, false);
    }

    /** antiep/commonweal 回包成功口径（同抽抽乐 IPexchangeBenefit 的 success/code 判断，XR 宿主回包为空即失败） */
    private static boolean isFitmentSuccess(JSONObject jo) {
        return jo.optBoolean("success", false)
                || "100000000".equals(jo.optString("code"))
                || "SUCCESS".equals(jo.optString("resultCode"))
                || "SUCCESS".equals(jo.optString("memo"));
    }

    private static String formatFitmentAmount(double amount) {
        return amount == Math.floor(amount) ? String.valueOf((long) amount) : String.valueOf(amount);
    }

    /**
     * 顶梁柱功能
     */
    private void assignFamilyMember(JSONObject jsonObject, List<String> userIds) {
        try {
            userIds.remove(UserIdMap.getCurrentUid());
            if (userIds.isEmpty()) {
                Log.reportTask("顶梁柱", Log.Bucket.SKIPPED);
                return;
            }
            // RandomUtil.nextInt 是右开区间 [min, max)，这里要传 size()/length() 才能取到最后一个
            String beAssignUser = userIds.get(RandomUtil.nextInt(0, userIds.size()));
            JSONArray assignConfigList = jsonObject.getJSONArray("assignConfigList");
            JSONObject assignConfig = assignConfigList.getJSONObject(RandomUtil.nextInt(0, assignConfigList.length()));
            JSONObject jo = new JSONObject(AntFarmRpcCall.assignFamilyMember(assignConfig.getString("assignAction"), beAssignUser));
            boolean ok = FarmLog.memoOk(jo);
            Log.reportTask("顶梁柱", ok);
            if (ok) {
                FarmLog.result("家庭任务🏡[使用顶梁柱特权] " + assignConfig.getString("assignDesc"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "assignFamilyMember err:", t);
        }
    }

    private void familyTaskComplete() {
        try {
            JSONObject res = new JSONObject(AntFarmRpcCall.listFarmDrawTask("ANTFARM_FAMILY_TASK"));
            if (!FarmLog.memoOk(res)) {
                FarmLog.fail("家庭任务列表查询", "家庭任务列表查询", "家庭任务列表查询", "listFarmDrawTask", res,
                        "本轮跳过该项", FarmLog.expectedBusiness(res), "阶段=查询/执行");
                return;
            }
            JSONArray tasks = res.optJSONArray("farmTaskList");
            if (tasks == null || tasks.length() == 0) {
                tasks = res.optJSONArray("taskList");
            }
            if (tasks == null || tasks.length() == 0) {
                tasks = res.optJSONArray("tasks");
            }
            if (tasks == null || tasks.length() == 0) {
                Log.reportTask("家庭任务", Log.Bucket.SKIPPED);
                return;
            }
            int done = 0;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.getJSONObject(i);
                String status = task.optString("taskStatus");
                String title = task.optString("title", task.optString("bizKey", ""));
                String taskId = task.optString("taskId", "");
                String bizKey = task.optString("bizKey", taskId);
                String taskKey = "家庭任务::" + (taskId.isEmpty() ? bizKey : taskId);
                try {
                    if ("TODO".equals(status) && !StringUtil.isEmpty(bizKey)) {
                        int rightsTimes = task.optInt("rightsTimes", 0);
                        int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
                        int times = familyTaskTimes(rightsTimes, rightsTimesLimit);
                        int awardCount = task.optInt("awardCount", task.optInt("canReceiveAwardCount", 0));
                        boolean allOk = true;
                        for (int j = 0; j < times; j++) {
                            boolean ok = false;
                            for (int attempt = 0; attempt < 2; attempt++) {
                                String resp = null;
                                try {
                                    resp = AntFarmRpcCall.doFamilyFarmTask(bizKey);
                                } catch (Throwable ignored) {
                                }
                                if (resp != null) {
                                    JSONObject jo = new JSONObject(resp);
                                    if (FarmLog.memoOk(jo)) {
                                        ok = true;
                                        awardCount = jo.optInt("awardCount", awardCount);
                                        FarmLog.runtime("家庭任务🏠完成[" + title + "](" + (j + 1) + "/" + times + ")");
                                        break;
                                    }
                                    FarmLog.result("家庭任务🏠完成失败[" + title + "] memo=" + jo.optString("memo"));
                                } else {
                                    FarmLog.result("家庭任务🏠完成超时[" + title + "] attempt=" + (attempt + 1));
                                }
                                if (attempt == 0) {
                                    TimeUtil.sleep(3000);
                                }
                            }
                            if (!ok) {
                                allOk = false;
                                break;
                            }
                            if (j + 1 < times) {
                                TimeUtil.sleep(3000);
                            }
                        }
                        if (!allOk) {
                            Log.reportTask(taskKey, false);
                        } else if (StringUtil.isEmpty(taskId)) {
                            Log.reportTask(taskKey, true);
                        } else {
                            boolean awarded = familyTaskAward(taskId, title, awardCount);
                            Log.reportTask(taskKey, awarded);
                            if (awarded) {
                                done++;
                                Log.addReward("亲密值", awardCount);
                            }
                        }
                    } else if ("FINISHED".equals(status) && !StringUtil.isEmpty(taskId)) {
                        int awardCount = task.optInt("awardCount", task.optInt("canReceiveAwardCount", 0));
                        boolean awarded = familyTaskAward(taskId, title, awardCount);
                        Log.reportTask(taskKey, awarded);
                        if (awarded) {
                            done++;
                            Log.addReward("亲密值", awardCount);
                        }
                    } else {
                        // 已领完，或待办没 bizKey/待领没 taskId
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    }
                } catch (Throwable t) {
                    Log.reportTask(taskKey, false);
                    Log.err(TAG, "家庭任务[" + title + "]异常:", t);
                }
                if (i + 1 < tasks.length()) {
                    TimeUtil.sleep(1000);
                }
            }
            if (done > 0) {
                syncFamilyStatus(ownerGroupId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "familyTaskComplete err:", t);
        }
    }

    /** 多档任务还需完成的次数：至少 1 次，最多 10 次，避免服务端异常时死循环 */
    private static int familyTaskTimes(int rightsTimes, int rightsTimesLimit) {
        int times = rightsTimesLimit > rightsTimes ? rightsTimesLimit - rightsTimes : 1;
        if (times < 1) {
            return 1;
        }
        return Math.min(times, 10);
    }

    private boolean familyTaskAward(String taskId, String title, int awardCount) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.familyReceiveFarmTaskAward(taskId));
            if (FarmLog.memoOk(jo)) {
                FarmLog.result("家庭任务🏠领取[" + title + "]" + (awardCount > 0 ? "#亲密值+" + awardCount : ""));
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "familyTaskAward err:", t);
        }
        return false;
    }

    private void familyEatTogether(String groupId, JSONArray EatTogetherUserIds) {
        long currentTime = System.currentTimeMillis();
        String periodName;
        if (TimeUtil.isAfterTimeStr(currentTime, "0600") && TimeUtil.isBeforeTimeStr(currentTime, "1100")) {
            periodName = "早餐";
        } else if (TimeUtil.isAfterTimeStr(currentTime, "1100") && TimeUtil.isBeforeTimeStr(currentTime, "1600")) {
            periodName = "午餐";
        } else if (TimeUtil.isAfterTimeStr(currentTime, "1600") && TimeUtil.isBeforeTimeStr(currentTime, "2000")) {
            periodName = "晚餐";
        } else {
            Log.reportTask("美食请客", Log.Bucket.SKIPPED);
            return;
        }
        try {
            JSONArray cuisines = queryRecentFarmFood(EatTogetherUserIds.length());
            if (cuisines == null) {
                // queryRecentFarmFood 已分清查询失败和美食不够
                return;
            }
            JSONObject jo = new JSONObject(AntFarmRpcCall.familyEatTogether(groupId, cuisines, EatTogetherUserIds));
            boolean ok = FarmLog.memoOk(jo);
            Log.reportTask("美食请客", ok);
            if (ok) {
                FarmLog.result("亲密家庭🏠请客[" + periodName + "]#消耗美食" + EatTogetherUserIds.length() + "份");
                Log.addSpending("美食份", EatTogetherUserIds.length());
                syncFamilyStatus(groupId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "familyEatTogether err:", t);
        }
    }

    /**
     * 家庭「道早安」任务
     * <p>
     * <p>
     * <p>
     * 1）先通过 familyTaskTips 判断今日是否还有「道早安」任务：
     * - 请求方法：com.alipay.antfarm.familyTaskTips
     * - 请求体关键字段：
     * animals      -> 直接复用 enterFamily 返回的家庭 animals 列表
     * taskSceneCode-> "ANTFARM_FAMILY_TASK"
     * sceneCode    -> "ANTFARM"
     * source       -> "H5"
     * requestType  -> "NORMAL"
     * timeZoneId   -> "Asia/Shanghai"
     * - 响应 familyTaskTips 数组中存在 bizKey="GREETING" 且 taskStatus="TODO" 时，说明可以道早安
     * <p>
     * 2）未完成早安任务时，按顺序调用以下 RPC 获取 AI 文案并发送：
     * a. com.alipay.antfarm.deliverSubjectRecommend
     * -> 入参：friendUserIds（家庭其他成员 userId 列表），sceneCode="ChickFamily"，source="H5"
     * -> 取出：ariverRpcTraceId、eventId、eventName、sceneId、sceneName 等上下文
     * b. com.alipay.antfarm.DeliverContentExpand
     * -> 入参：上一步取到的 ariverRpcTraceId / eventId / eventName / sceneId / sceneName 等 + friendUserIds
     * -> 返回：AI 生成的 content 以及 deliverId
     * c. com.alipay.antfarm.QueryExpandContent
     * -> 入参：deliverId
     * -> 用于再次确认 content 与场景（可选安全校验）
     * d. com.alipay.antfarm.DeliverMsgSend
     * -> 入参：content、deliverId、friendUserIds、groupId（家庭 groupId）、sceneCode="ANTFARM"、spaceType="ChickFamily" 等
     * <p>
     * 额外增加保护：
     * - 仅在每天 06:00~10:00 之间执行
     * - 每日仅发送一次（本地 Status 标记 + 远端 familyTaskTips 双重判断）
     * - 自动从家庭成员列表中移除自己，避免接口报参数错误
     *
     * @param familyUserIds 家庭成员 userId 列表（包含自己，方法内部会移除当前账号）
     */
    private void deliverMsgSend(JSONArray familyAnimalsExceptUser, List<String> familyUserIds) {
        try {
            // 时间窗口控制：仅允许在「早安时间段」内自动发送（06:00 ~ 10:00）
            Calendar now = Calendar.getInstance();
            Calendar startTime = Calendar.getInstance();
            startTime.set(Calendar.HOUR_OF_DAY, 6);
            startTime.set(Calendar.MINUTE, 0);
            startTime.set(Calendar.SECOND, 0);
            startTime.set(Calendar.MILLISECOND, 0);

            Calendar endTime = Calendar.getInstance();
            endTime.set(Calendar.HOUR_OF_DAY, 10);
            endTime.set(Calendar.MINUTE, 0);
            endTime.set(Calendar.SECOND, 0);
            endTime.set(Calendar.MILLISECOND, 0);

            if (now.before(startTime) || now.after(endTime)) {
                Log.reportTask("道早安", Log.Bucket.SKIPPED);
                return;
            }

            if (StringUtil.isEmpty(ownerGroupId)) {
                FarmLog.runtime("家庭任务🏠道早安#未检测到家庭 groupId，可能尚未加入家庭，跳过");
                Log.reportTask("道早安", Log.Bucket.SKIPPED);
                return;
            }

            // 本地去重：一天只发送一次
            // 道早安当日已完成标记：强制选亲密家庭时绕过
            if (doneToday("antFarm::deliverMsgSend", "family")) {
                Log.reportTask("道早安", Log.Bucket.SKIPPED);
                return;
            }

            // 远端任务状态校验
            try {
                JSONObject taskTipsRes = new JSONObject(AntFarmRpcCall.familyTaskTips(familyAnimalsExceptUser));
                if (!FarmLog.memoOk(taskTipsRes)) {
                    FarmLog.runtime("家庭任务🏠道早安#familyTaskTips 调用失败，跳过");
                    Log.reportTask("道早安", false);
                    return;
                }

                JSONArray taskTips = taskTipsRes.optJSONArray("familyTaskTips");
                if (taskTips == null || taskTips.length() == 0) {
                    // 列表为空既可能是今日已完成，也可能是响应缺项——不能凭猜就打整日标记，
                    // 否则那天真来任务时也不再发送。留给下一轮重试。
                    FarmLog.runtime("家庭任务🏠道早安#远端未取到任务列表#稍后重试");
                    Log.reportTask("道早安", Log.Bucket.PENDING);
                    return;
                }

                boolean hasGreetingTodo = false;
                for (int i = 0; i < taskTips.length(); i++) {
                    JSONObject item = taskTips.getJSONObject(i);
                    String bizKey = item.optString("bizKey");
                    String taskStatus = item.optString("taskStatus");
                    if ("GREETING".equals(bizKey) && "TODO".equals(taskStatus)) {
                        hasGreetingTodo = true;
                        break;
                    }
                }

                if (!hasGreetingTodo) {
                    // 「非 TODO」不等于「已完成」——也可能是今天还没生成这项。
                    // 真正发成功的那条路径才会打当日标记，这里只跳过本轮，留给下一轮再看。
                    FarmLog.runtime("家庭任务🏠道早安#GREETING 任务非 TODO 状态，本轮跳过");
                    Log.reportTask("道早安", Log.Bucket.SKIPPED);
                    return;
                }
            } catch (Throwable e) {
                Log.reportTask("道早安", false);
                Log.err(TAG, "familyTaskTips 解析失败，跳过道早安:", e);
                return;
            }

            // 构建好友 userId 列表（去掉自己）
            List<String> userIdsCopy = new ArrayList<>(familyUserIds);
            userIdsCopy.remove(UserIdMap.getCurrentUid());
            if (userIdsCopy.isEmpty()) {
                FarmLog.runtime("家庭任务🏠道早安#家庭成员仅自己一人，跳过");
                Log.reportTask("道早安", Log.Bucket.SKIPPED);
                return;
            }

            JSONArray userIds = new JSONArray();
            for (String userId : userIdsCopy) {
                userIds.put(userId);
            }

            // 确认 AI 隐私协议
            JSONObject resp0 = new JSONObject(AntFarmRpcCall.OpenAIPrivatePolicy());
            if (!FarmLog.memoOk(resp0)) {
                FarmLog.runtime("家庭任务🏠道早安#OpenAIPrivatePolicy 调用失败");
                Log.reportTask("道早安", false);
                return;
            }

            // 请求推荐早安场景
            JSONObject resp1 = new JSONObject(AntFarmRpcCall.deliverSubjectRecommend(userIds));
            if (!FarmLog.memoOk(resp1)) {
                FarmLog.runtime("家庭任务🏠道早安#deliverSubjectRecommend 调用失败");
                Log.reportTask("道早安", false);
                return;
            }

            String ariverRpcTraceId = resp1.getString("ariverRpcTraceId");
            String eventId = resp1.getString("eventId");
            String eventName = resp1.getString("eventName");
            String memo = resp1.optString("memo");
            String resultCode = resp1.optString("resultCode");
            String sceneId = resp1.getString("sceneId");
            String sceneName = resp1.getString("sceneName");
            boolean success = resp1.optBoolean("success", true);

            // 调用 DeliverContentExpand
            JSONObject resp2 = new JSONObject(AntFarmRpcCall.deliverContentExpand(ariverRpcTraceId, eventId, eventName, memo, resultCode, sceneId, sceneName, success, userIds));
            if (!FarmLog.memoOk(resp2)) {
                FarmLog.runtime("家庭任务🏠道早安#DeliverContentExpand 调用失败");
                Log.reportTask("道早安", false);
                return;
            }

            String deliverId = resp2.getString("deliverId");
            //String deliverId = System.currentTimeMillis()+UserIdMap.getCurrentUid();

            // 使用 deliverId 确认扩展内容
            JSONObject resp3 = new JSONObject(AntFarmRpcCall.QueryExpandContent(deliverId));
            if (!FarmLog.memoOk(resp3)) {
                FarmLog.runtime("家庭任务🏠道早安#QueryExpandContent 调用失败");
                Log.reportTask("道早安", false);
                return;
            }

            String content = resp3.getString("content");

            // 最终发送早安消息
            JSONObject resp4 = new JSONObject(AntFarmRpcCall.deliverMsgSend(ownerGroupId, userIds, content, deliverId));
            boolean sent = FarmLog.memoOk(resp4);
            Log.reportTask("道早安", sent);
            if (sent) {
                FarmLog.result("家庭任务🌈[道早安]" + StringUtil.truncate(content, 200));
                Status.flagToday("antFarm::deliverMsgSend");
            }
        } catch (Throwable t) {
            Log.err(TAG, "deliverMsgSend err:", t);
        }
    }

    /**
     * 好友分享家庭
     */
    private void familyShareToFriends(String ownerGroupId, List<String> familyUserIds, SelectModelField notInviteList) {
        try {
            if (Status.hasFlagToday("antFarm::familyShareToFriends")) {
                Log.reportTask("家庭分享", Log.Bucket.SKIPPED);
                return;
            }

            Set<String> notInviteSet = notInviteList.getValue();
            List<AlipayUser> allUser = AlipayUser.getList();
            if (allUser.isEmpty()) {
                FarmLog.runtime("allUser is empty");
                Log.reportTask("家庭分享", Log.Bucket.SKIPPED);
                return;
            }

            // 打乱顺序，实现随机选取
            List<AlipayUser> shuffledUsers = new ArrayList<>(allUser);
            Collections.shuffle(shuffledUsers);
            JSONArray inviteList = new JSONArray();
            for (AlipayUser user : shuffledUsers) {
                if (!familyUserIds.contains(user.getId()) && !notInviteSet.contains(user.getId()) && (!user.getId().equals(UserIdMap.getCurrentUid()))) {
                    inviteList.put(user.getId());
                    if (inviteList.length() >= 2) {
                        break;
                    }
                }
            }

            if (inviteList.length() == 0) {
                FarmLog.runtime("没有符合分享条件的好友");
                Log.reportTask("家庭分享", Log.Bucket.SKIPPED);
                return;
            }
            FarmLog.runtime("家庭分享🏠邀请[" + inviteList.length() + "人]");

            //JSONObject jo = new JSONObject(AntFarmRpcCall.inviteFriendVisitFamily(inviteList));
            int invitedCount = 0;
            beginMerged("家庭分享");
            for (int i = 0; i < inviteList.length(); i++) {
                String inviteUID = inviteList.getString(i);
                JSONObject jo = new JSONObject(AntFarmRpcCall.batchInviteP2P(ownerGroupId, inviteUID));
                boolean ok = FarmLog.resultCodeOk(jo);
                addMerged("家庭分享", ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
                if (ok) {
                    FarmLog.runtime("家庭任务🏠分享给好友[" + UserIdMap.getShowName(inviteUID) + "]");
                    invitedCount++;
                } else {
                    FarmLog.diagnose("亲密家庭 · 分享", "batchInviteP2P", jo, "继续邀请其余好友",
                            FarmLog.expectedBusiness(jo), "好友=" + UserIdMap.getMaskName(inviteUID));
                }
            }
            endMerged("家庭分享", "家庭分享");
            // 全部失败时累计失败次数，达到次数上限才置标记：既不会"一次失败就整天不试"，也不会每轮都重发邀请
            if (invitedCount > 0) {
                Status.flagToday("antFarm::familyShareToFriends");
            } else {
                int failCount = Status.getIntFlagToday(FLAG_FAMILY_SHARE_FAIL_COUNT) + 1;
                if (failCount >= MAX_FAMILY_SHARE_ATTEMPT) {
                    Status.flagToday("antFarm::familyShareToFriends");
                    FarmLog.result("家庭分享🏠邀请已连续失败" + failCount + "次，今日不再尝试");
                } else {
                    Status.setIntFlagToday(FLAG_FAMILY_SHARE_FAIL_COUNT, failCount);
                    FarmLog.result("家庭分享🏠邀请全部失败(第" + failCount + "/" + MAX_FAMILY_SHARE_ATTEMPT + "次)，稍后重试");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "familyShareToFriends err:", t);
        }
    }

    /**
     * 时间差格式化
     */
    private String formatDuration(long diffMillis) {
        long absSeconds = Math.abs(diffMillis) / 1000;

        long value;
        String unit;
        if (absSeconds < 60) {
            value = absSeconds;
            unit = "秒";
        } else if (absSeconds < 3600) {
            value = absSeconds / 60;
            unit = "分钟";
        } else if (absSeconds < 86400) {
            value = absSeconds / 3600;
            unit = "小时";
        } else if (absSeconds < 2592000) {
            value = absSeconds / 86400;
            unit = "天";
        } else if (absSeconds < 31536000) {
            value = absSeconds / 2592000;
            unit = "个月";
        } else {
            value = absSeconds / 31536000;
            unit = "年";
        }

        if (absSeconds < 1) {
            return "刚刚";
        } else if (diffMillis > 0) {
            return value + unit + "后";
        } else {
            return value + unit + "前";
        }
    }

    private String getFamilyGroupId(String userId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.queryLoveCabin(userId));
            if (FarmLog.memoOk(jo)) {
                return jo.optString("groupId");
            }
        } catch (Throwable t) {
            Log.err(TAG, "getGroupId err:", t);
        }
        return null;
    }

    private JSONObject enterFamily() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.enterFamily());
            if (FarmLog.memoOk(jo)) {
                return jo;
            }
        } catch (Throwable t) {
            Log.err(TAG, "enterFamily err:", t);
        }
        return null;
    }

    private Boolean familySleep(String groupId) {
        if (StringUtil.isEmpty(groupId)) {
            FarmLog.runtime("小鸡在亲密家庭🏠中，但未取到家庭 groupId，跳过睡觉");
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.familySleep(groupId));
            if (FarmLog.memoOk(jo)) {
                FarmLog.result("亲密家庭🏠小鸡睡觉");
                Log.reportTask("小鸡睡觉", true);
                syncFamilyStatus(groupId);
                return true;
            }
            FarmLog.fail("小鸡睡觉", "小鸡睡觉", "亲密家庭 · 小鸡睡觉", "familySleep", jo,
                    "本轮不睡", FarmLog.expectedBusiness(jo), "阶段=家庭睡觉");
        } catch (Throwable t) {
            Log.err(TAG, "familySleep err:", t);
        }
        return false;
    }

    private Boolean familyWakeUp() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.familyWakeUp());
            if (FarmLog.memoOk(jo)) {
                FarmLog.result("亲密家庭🏠小鸡起床");
                Log.reportTask("小鸡起床", true);
                return true;
            }
            FarmLog.fail("小鸡起床", "小鸡起床", "亲密家庭 · 小鸡起床", "familyWakeUp", jo,
                    "本轮不起床", FarmLog.expectedBusiness(jo), "阶段=家庭起床");
        } catch (Throwable t) {
            Log.err(TAG, "familyWakeUp err:", t);
        }
        return false;
    }

    private void familyAwardList() {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.familyAwardList());
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("家庭奖励查询", "家庭奖励查询", "家庭奖励查询", "familyAwardList", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return;
            }
            JSONArray ja = jo.getJSONArray("familyAwardRecordList");
            boolean claimable = false;
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                if (jo.optBoolean("expired") || jo.optBoolean("received", true) || jo.has("linkUrl") || (jo.has("operability") && !jo.getBoolean("operability"))) {
                    continue;
                }
                claimable = true;
                String rightId = jo.getString("rightId");
                String awardName = jo.getString("awardName");
                int count = jo.optInt("count", 1);
                receiveFamilyAward(rightId, awardName, count);
            }
            if (!claimable) {
                Log.reportTask("家庭奖励", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "familyAwardList err:", t);
        }
    }

    private void receiveFamilyAward(String rightId, String awardName, int count) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.receiveFamilyAward(rightId));
            boolean ok = FarmLog.memoOk(jo);
            Log.reportTask("家庭奖励::" + rightId, ok);
            if (ok) {
                FarmLog.result("亲密家庭🏠领取奖励[" + awardName + "*" + count + "]");
                if (!awardName.isEmpty()) {
                    Log.addReward(awardName, count);
                }
            }
        } catch (Throwable t) {
            Log.reportTask("家庭奖励::" + rightId, false);
            Log.err(TAG, "familyAwardList err:", t);
        }
    }

    private void familyReceiveFarmTaskAward(String taskId, String title) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.familyReceiveFarmTaskAward(taskId));
            boolean ok = FarmLog.memoOk(jo);
            Log.reportTask("家庭签到", ok);
            if (ok) {
                FarmLog.result("亲密家庭🏠提交任务[" + title + "]");
            }
        } catch (Throwable t) {
            Log.reportTask("家庭签到", false);
            Log.err(TAG, "familyReceiveFarmTaskAward err:", t);
        }
    }

    private JSONArray queryRecentFarmFood(int needCount) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.syncAnimalStatus(ownerFarmId));
            if (!FarmLog.memoOk(jo)) {
                FarmLog.fail("美食请客查询", "美食请客查询", "美食请客查询", "syncAnimalStatus", jo,
                        "本轮跳过该项", FarmLog.expectedBusiness(jo), "阶段=查询/执行");
                return null;
            }
            JSONArray cuisineList = jo.getJSONArray("cuisineList");
            if (cuisineList.length() == 0) {
                Log.reportTask("美食请客", Log.Bucket.SKIPPED);
                return null;
            }
            List<JSONObject> list = getSortedCuisineList(cuisineList);
            JSONArray result = new JSONArray();
            int count = 0;
            for (int i = 0; i < list.size() && count < needCount; i++) {
                jo = list.get(i);
                int countTemp = jo.getInt("count");
                if (count + countTemp >= needCount) {
                    countTemp = needCount - count;
                    jo.put("count", countTemp);
                }
                count += countTemp;
                result.put(jo);
            }
            if (count == needCount) {
                return result;
            }
            Log.reportTask("美食请客", Log.Bucket.SKIPPED);
        } catch (Throwable t) {
            Log.reportTask("美食请客查询", false);
            Log.err(TAG, "queryRecentFarmFood err:", t);
        }
        return null;
    }

    private void familySign() {
        familyReceiveFarmTaskAward("FAMILY_SIGN_TASK", "每日签到");
    }

    private void syncFamilyStatus(String groupId) {
        try {
            JSONObject jo = new JSONObject(AntFarmRpcCall.syncFamilyStatus(groupId, "INTIMACY_VALUE", ownerUserId));
            FarmLog.memoOk(jo);
        } catch (Throwable t) {
            Log.err(TAG, "syncFamilyStatus err:", t);
        }
    }

    public interface RecallAnimalType {

        int ALWAYS = 0;
        int WHEN_THIEF = 1;
        int WHEN_HUNGRY = 2;
        int NEVER = 3;

        String[] nickNames = {"始终召回", "偷吃召回", "饥饿召回", "暂不召回"};
    }

    public interface SendBackAnimalWay {

        int HIT = 0;
        int NORMAL = 1;

        String[] nickNames = {"攻击", "常规"};
    }

    public interface SendBackAnimalType {

        int NONE = 0;
        int BACK = 1;
        int NOT_BACK = 2;

        String[] nickNames = {"不遣返小鸡", "遣返已选好友", "遣返未选好友"};
    }

    public enum AnimalBuff {
        ACCELERATING, INJURED, NONE
    }

    public enum AnimalFeedStatus {
        HUNGRY, EATING, SLEEPY
    }

    public enum AnimalInteractStatus {
        HOME, GOTOSTEAL, STEALING
    }

    public enum SubAnimalType {
        NORMAL, GUEST, PIRATE, WORK, NPC
    }

    /** 可雇佣的庄园 NPC：animalId 是活动批次 ID，活动切换后失效（失效只让雇佣失败，不影响其它功能） */
    public enum HireNpc {
        DA_BIAO_GE("大表鸽", "20250901105101013088000000000006", "zhimaxiaoji_lianjin", "ANTFARM_ZHIMA_NPC_TASK", "粒芝麻"),
        // awardType 与饲料任务同值，单位只能按 NPC 定
        HUANG_JIN_JI("黄金鸡", "20250725105101013088000000000004", "licaixiaoji_2025_1", "ANTFARM_CAIFU_NPC_TASK", "份黄金票"),
        NONG_CHANG_XIAO_JI("农场小鸡", "20250613105101013088000000000002", "H5", "feiliaoji_202507", "g肥料");
        // 以下四只暂不启用；解除时把上行分号改回逗号
        // 淘金币需先 npcVisitAnimal 查到访并上报 IMPRESSION 才能雇，现有流程未实现
        // TAO_JIN_BI_XIAO_JI("淘金币小鸡", "202609201051013088000000000018", "H5", "ANTFARM_TAOJINBI_NPC_TASK", "个淘金币"),
        // DAO_DIAN_HONG_BAO_XIAO_JI("到店红包小鸡", "20260115105101013088000000000013", "H5", "ANTFARM_OFFLINE_PAY_NPC_TASK", "元红包"),
        // TONG_YONG_HONG_BAO_XIAO_JI("通用红包小鸡", "202607281051013088000000000015", "H5", "ANTFARM_PWGROWTH_NPC_TASK_A", "元红包"),
        // TONG_YONG_QUAN_BAO_XIAO_JI("通用券包小鸡", "202607281051013088000000000016", "H5", "ANTFARM_PWGROWTH_NPC_TASK_B", "元券包");

        private final String nickName;
        private final String animalId;
        private final String source;
        private final String taskSceneCode;
        /** 奖励单位；null 时按 awardType 推断 */
        private final String awardUnit;

        HireNpc(String nickName, String animalId, String source, String taskSceneCode, String awardUnit) {
            this.nickName = nickName;
            this.animalId = animalId;
            this.source = source;
            this.taskSceneCode = taskSceneCode;
            this.awardUnit = awardUnit;
        }

        /** 未指定单位时按 awardType 推断；认不出的类型原样显示，便于排查 */
        String awardUnitOf(String awardType) {
            if (awardUnit != null) {
                return awardUnit;
            }
            if (awardType == null || awardType.isEmpty()) {
                return "";
            }
            if (awardType.contains("FOOD")) {
                return "g饲料";
            }
            if (awardType.contains("GOLD")) {
                return "份黄金票";
            }
            return "份(" + awardType + ")";
        }

        /** 按 animalId 反查活动批次；批次失效或换了新批次时返回 null。 */
        static HireNpc of(String animalId) {
            for (HireNpc npc : values()) {
                if (npc.animalId.equals(animalId)) {
                    return npc;
                }
            }
            return null;
        }
    }

    public enum ToolType {
        STEALTOOL, ACCELERATETOOL, SHARETOOL, FENCETOOL, NEWEGGTOOL, DOLLTOOL, BIG_EATER_TOOL, ADVANCE_ORNAMENT_TOOL, ORDINARY_ORNAMENT_TOOL, RARE_ORNAMENT_TOOL;

        public static final CharSequence[] nickNames = {"蹭饭卡", "加速卡", "救济卡", "篱笆卡", "新蛋卡", "公仔补签卡", "加饭卡", "高级装扮补签", "普通装扮补签卡", "稀有装扮补签卡"};

        public CharSequence nickName() {
            return nickNames[ordinal()];
        }
    }

    public enum GameType {
        starGame, jumpGame, flyGame, hitGame;

        public static final CharSequence[] gameNames = {"星星球", "登山赛", "飞行赛", "欢乐揍小鸡"};

        public CharSequence gameName() {
            return gameNames[ordinal()];
        }
    }

    private static class Animal {
        public String animalId, currentFarmId, masterFarmId, animalBuff, subAnimalType, animalFeedStatus, animalInteractStatus;
        public String locationType;

        public String currentFarmMasterUserId;

        public Long startEatTime, beHiredEndTime;

        public Double consumeSpeed;

        public Double foodHaveEatten;
    }

    public enum TaskStatus {
        TODO, FINISHED, RECEIVED
    }

    private static class RewardFriend {
        public String consistencyKey, friendId, time;
    }

    private static class FarmTool {
        public ToolType toolType;
        public String toolId;
        public int toolCount, toolHoldLimit;
    }

    public interface HireAnimalType {

        int NONE = 0;
        int HIRE = 1;
        int NOT_HIRE = 2;

        String[] nickNames = {"不雇佣小鸡", "雇佣已选好友", "雇佣未选好友"};
    }

    //  public interface GetFeedType {

    //      int NONE = 0;
    //      int GIVE = 1;
    //     int RANDOM = 2;

    //    String[] nickNames = {"不赠送饲料", "赠送已选好友", "赠送随机好友"};
    // }

    public interface NotifyFriendType {

        int NONE = 0;
        int NOTIFY = 1;
        int NOT_NOTIFY = 2;

        String[] nickNames = {"不通知赶鸡", "通知已选好友", "通知未选好友"};
    }

    public interface DonationType {

        int ZERO = 0;
        int ONE = 1;
        int ALL = 2;

        String[] nickNames = {"不捐赠", "捐赠一个项目", "捐赠所有项目"};
    }

    public enum ItemStatus {
        NO_ENOUGH_POINT, REACH_LIMIT, REACH_USER_HOLD_LIMIT;

        public static final String[] nickNames = {"乐园币不足", "兑换达到上限", "达到用户持有上限"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }
}
