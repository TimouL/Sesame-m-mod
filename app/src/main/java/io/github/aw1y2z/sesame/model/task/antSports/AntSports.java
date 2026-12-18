package io.github.aw1y2z.sesame.model.task.antSports;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.StringModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntSportsTaskList;
import io.github.aw1y2z.sesame.entity.WalkPathThemeMapList;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.entity.WalkPath;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.extensions.ExtensionsHandle;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.AntSportsTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.PathThemeMapListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

public class AntSports extends ModelTask {

    private static final String TAG = AntSports.class.getSimpleName();

    private int tmpStepCount = -1;
    private BooleanModelField walk;
    private ChoiceModelField PathThemeMapList;
    private BooleanModelField walkMinimumCompleteCount;
    private BooleanModelField receiveCoinAsset;
    private ChoiceModelField donateCharityCoinType;
    private IntegerModelField donateCharityCoinAmount;
    private BooleanModelField coinExchangeDoubleCard;
    private IntegerModelField minExchangeCount;
    private IntegerModelField earliestSyncStepTime;
    private IntegerModelField latestExchangeTime;
    private IntegerModelField syncStepCount;
    private IntegerModelField walkPaceMs;
    private BooleanModelField tiyubiz;
    private BooleanModelField club;
    private ChoiceModelField clubTrainItemType;
    private ChoiceModelField clubTradeMemberType;
    private SelectModelField clubTradeMemberList;
    private BooleanModelField sportsTasks;
    private BooleanModelField AutoAntSportsTaskList;
    private SelectModelField AntSportsTaskList;
    private BooleanModelField neverLand;

    // 处理签到
    private BooleanModelField QUERY_SIGN;
    // 处理任务中心

    private BooleanModelField QUERY_TASK_CENTER;

    // 处理气泡任务
    private BooleanModelField QUERY_BUBBLE_TASK;

    //能量泵
    private BooleanModelField WALK_GRID;

    private IntegerModelField WALK_GRID_LIMIT;

    private IntegerModelField WALK_GRID_MAX;

    private BooleanModelField MapListSwitch;

    private BooleanModelField awardspecialActivityReceive;

    // 健康岛红包碎片兑换（F HealthIslandRewards 原样移植，2026-12-12）
    private BooleanModelField neverlandExchangeEnable;
    private IntegerModelField neverlandExchangeIntervalHours;
    private BooleanModelField neverlandExchangePieces;
    private StringModelField neverlandExchangePrizeId;
    private IntegerModelField neverlandExchangeMaxPieces;

    //private SelectModelField neverLandOptions;
    private ChoiceModelField energyStrategy;

    // 本轮计数定论状态：行走路线/文体行走/能量泵都是循环或递归，成败攒到收尾一次定论，
    // 免得后一跳的跳过覆盖前几跳的成功（同键 reportTask 是状态转移，不是累加）。
    private int walkOkSteps;
    private boolean walkGoFailed;
    private boolean walkQueryFailed;
    private boolean tiyuWalkDone;
    private boolean tiyuWalkFailed;
    private boolean tiyuWalkQueryFailed;
    private boolean clubReported;
    private static boolean neverlandPumpSeen;
    private static int neverlandPumpOk;
    private static boolean neverlandPumpFailed;

    /** 服务端金额字段多为数字字符串（偶有小数），解析不了按 0 处理，不猜收益。 */
    private static long parseAmount(String v) {
        try {
            return Math.round(Double.parseDouble(v.trim()));
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public String getName() {
        return "运动";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.SPORTS;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(walk = new BooleanModelField("walk", "行走路线 | 开启", false));
        // modelFields.addField(PathThemeMapList = new SelectModelField("PathThemeMapList", "行走路线 | 路线主题", new LinkedHashSet<>(), WalkPathThemeMapList::getList, "请选择要行走的主题，选择多条则随机走其中一个主题下的路线"));
        // 确保 nickNames 和 values 已初始化
        WalkPathThemeMapList.getList();
        modelFields.addField(PathThemeMapList = new ChoiceModelField("PathThemeMapList", "行走路线 | 路线主题", 0, WalkPathThemeMapList.nickNames).setDependsOn("walk"));
        modelFields.addField(walkMinimumCompleteCount = new BooleanModelField("walkMinimumCompleteCount", "全主题路线(选最少完成数) | 开启", false).setDependsOn("walk"));
        modelFields.addField(walkPaceMs = new IntegerModelField("walkPaceMs", "行走路线 | 每步间隔(毫秒)", 50, 50, 2000)
                .setDependsOn("walk")
                .setDescription("每上报 1 步等待的毫秒数：默认 50ms≈20 步/秒（22000 步约 18 分钟），调大更保守；不限速的步频会被风控 1009 拦截，1009 后连只读查询都不可用"));
        //modelFields.addField(walkCustomPathIdList = new SelectModelField("walkCustomPathIdList", "行走路线 | 自定义路线列表", new LinkedHashSet<>(), WalkPath::getThemeListFromRpc, "请选择要行走的路线，选择多条则随机走其中一条"));
        modelFields.addField(sportsTasks = new BooleanModelField("sportsTasks", "运动任务", false));
        modelFields.addField(AutoAntSportsTaskList = new BooleanModelField("AutoAntSportsTaskList", "运动任务 | 自动黑名单", true).setDependsOn("sportsTasks"));
        modelFields.addField(AntSportsTaskList = new SelectModelField("AntSportsTaskList", "运动任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntSportsTaskList::getList).setDependsOn("AutoAntSportsTaskList"));
        modelFields.addField(receiveCoinAsset = new BooleanModelField("receiveCoinAsset", "收运动币", false));
        //modelFields.addField(donateCharityCoinType = new ChoiceModelField("donateCharityCoinType", "捐运动币 | 方式", DonateCharityCoinType.ZERO, DonateCharityCoinType.nickNames));
        //modelFields.addField(donateCharityCoinAmount = new IntegerModelField("donateCharityCoinAmount", "捐运动币 | 数量" + "(每次)", 100));
        //modelFields.addField(coinExchangeDoubleCard = new BooleanModelField("coinExchangeDoubleCard", "运动币兑换限时能量双击卡", false));
        modelFields.addField(club = new BooleanModelField("club", "抢好友 | 开启", false));
        modelFields.addField(clubTrainItemType = new ChoiceModelField("clubTrainItemType", "抢好友 | 训练动作", TrainItemType.NONE, TrainItemType.nickNames).setDependsOn("club"));
        modelFields.addField(clubTradeMemberType = new ChoiceModelField("clubTradeMemberType", "抢好友 | 抢购动作", TradeMemberType.NONE, TradeMemberType.nickNames).setDependsOn("club"));
        modelFields.addField(clubTradeMemberList = new SelectModelField("clubTradeMemberList", "抢好友 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("club"));
        modelFields.addField(tiyubiz = new BooleanModelField("tiyubiz", "文体中心", false));
        modelFields.addField(syncStepCount = new IntegerModelField("syncStepCount", "同步步数 | 自定义", 22000, 0, 78000));
        modelFields.addField(earliestSyncStepTime = new IntegerModelField("earliestSyncStepTime", "同步步数 | 最早同步时间(24小时制)", 0, 0, 23));
        modelFields.addField(latestExchangeTime = new IntegerModelField("latestExchangeTime", "行走捐 | 最晚捐步时间(24小时制)", 22));
        modelFields.addField(minExchangeCount = new IntegerModelField("minExchangeCount", "行走捐 | 最小捐步步数", 10));
        modelFields.addField(neverLand = new BooleanModelField("neverLand", "健康岛 | 开启", false));
        modelFields.addField(QUERY_SIGN = new BooleanModelField("QUERY_SIGN", "健康岛 | 每日签到", false).setDependsOn("neverLand"));
        modelFields.addField(QUERY_TASK_CENTER = new BooleanModelField("QUERY_TASK_CENTER", "健康岛 | 做任务 加能量", false).setDependsOn("neverLand"));
        modelFields.addField(QUERY_BUBBLE_TASK = new BooleanModelField("QUERY_BUBBLE_TASK", "健康岛 | 领取能量球奖励", false).setDependsOn("neverLand"));
        modelFields.addField(WALK_GRID = new BooleanModelField("WALK_GRID", "健康岛 | 能量泵", false).setDependsOn("neverLand"));
        modelFields.addField(WALK_GRID_MAX = new IntegerModelField("WALK_GRID_MAX", "健康岛 | 单次执行能量泵最大次数(不限:0)", 5).setDependsOn("neverLand"));
        modelFields.addField(WALK_GRID_LIMIT = new IntegerModelField("WALK_GRID_LIMIT", "健康岛 | 使用能量泵剩余能量值(低于该值停止使用)", 10000).setDependsOn("neverLand"));
        modelFields.addField(MapListSwitch = new BooleanModelField("MapListSwitch", "健康岛 | 自动切岛", false).setDependsOn("neverLand"));
        modelFields.addField(awardspecialActivityReceive = new BooleanModelField("awardspecialActivityReceive", "健康岛 | 领取活动岛奖励", false).setDependsOn("neverLand"));
        modelFields.addField(neverlandExchangeEnable = new BooleanModelField("neverlandExchangeEnable", "健康岛 | 红包碎片兑换启用", false).setDependsOn("neverLand").setDescription("碎片兑换功能总开关；关着时不查询、不兑换。还需同时打开下面的「兑换即将到期的碎片」才会真正兑换"));
        modelFields.addField(neverlandExchangeIntervalHours = new IntegerModelField("neverlandExchangeIntervalHours", "健康岛 | 碎片兑换查询间隔(小时)", 6, 1, 24).setDependsOn("neverLand").setDescription("多久查一次到期碎片和可兑换礼品目录；查到可换且开关都开时才兑换，兑换每天最多一次"));
        modelFields.addField(neverlandExchangePieces = new BooleanModelField("neverlandExchangePieces", "健康岛 | 兑换即将到期的碎片", false).setDependsOn("neverLand").setDescription("只用即将过期的红包碎片兑换，不动未到期的碎片；没有到期碎片时不兑换"));
        modelFields.addField(neverlandExchangePrizeId = new StringModelField("neverlandExchangePrizeId", "健康岛 | 指定兑换礼品ID", "").setDependsOn("neverLand").setDescription("要兑换的礼品ID，需与官方兑换目录里的礼品ID一致；留空只查询不兑换，日志会报目录条目数"));
        modelFields.addField(neverlandExchangeMaxPieces = new IntegerModelField("neverlandExchangeMaxPieces", "健康岛 | 单次最多消耗碎片", 500, 1, 100000).setDependsOn("neverLand").setDescription("一次兑换最多消耗多少碎片；礼品所需碎片超过这个数或超过到期碎片数时不兑换"));
        return modelFields;
    }

    public static final String DISPLAY_NAME = "悦动健康岛";
    public static final ModelGroup MODULE_GROUP = ModelGroup.SPORTS;

    @Override
    public void boot(ClassLoader classLoader) {
        try {
            XHelpers.findAndHookMethod("com.alibaba.health.pedometer.core.datasource.PedometerAgent", classLoader, "readDailyStep", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    int hour = Integer.parseInt(Log.getFormatTime().split(":")[0]);
                    int originStep = (Integer) param.getResult();
                    int step = tmpStepCount();
                    if (hour >= earliestSyncStepTime.getValue() && originStep < step) {
                        param.setResult(step);
                    }
                }
            });
        } catch (Throwable t) {
            Log.err(TAG, "hook readDailyStep err:", t);
        }
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️支付宝运动:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            int hour = Integer.parseInt(Log.getFormatTime().split(":")[0]);
            // 主动推送使用独立标记 sport::syncStepPush，失败/废弃都不再影响 readDailyStep hook
            if (!Status.hasFlagToday("sport::syncStepPush") && hour >= earliestSyncStepTime.getValue()) {
                JSONObject jo = new JSONObject(AntSportsRpcCall.queryWalkStep());
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    return;
                }
                int stepCount = jo.optInt("stepCount");
                addChildTask(new ChildModelTask("syncStep", () -> {
                    int step = tmpStepCount();
                    if (stepCount < step) {
                        // a(int, boolean, String) 是【实例方法】。旧实现为两步：
                        //   XHelpers.callMethod(XHelpers.callStaticMethod(RpcManager.class, "a"), "a", {step, false, "system"})
                        // 即先用静态无参 a() 取单例，再在该实例上调用；此前误写成 Method.invoke(null, …) 传 null 接收者 → null receiver NPE
                        try {
                            ClassLoader classLoader = ApplicationHook.getClassLoader();
                            Class<?> rpcManagerClass = classLoader.loadClass("com.alibaba.health.pedometer.intergation.rpc.RpcManager");
                            Object rpcManager = XHelpers.callStaticMethod(rpcManagerClass, "a");
                            if ((Boolean) XHelpers.callMethod(rpcManager, "a", step, Boolean.FALSE, "system")) {
                                Toast.show("同步步数🏃🏻‍♂️[" + step + "步]");
                                Log.i("同步步数🏃🏻‍♂️[" + step + "步]");
                                Status.flagToday("sport::syncStepPush");
                            } else {
                                Log.record("同步运动步数失败:" + step);
                            }
                        } catch (Throwable t) {
                            // XHelpers 会把 NoSuchMethodException 包装进 RuntimeException，这里统一处理
                            if (t.getCause() instanceof NoSuchMethodException) {
                                Log.record("同步步数主动推送⚠️接口已不可用（新版支付宝移除），已跳过；readDailyStep hook 不受影响");
                            } else {
                                Log.record("同步步数主动推送⚠️异常，已跳过；readDailyStep hook 不受影响");
                                Log.printStackTrace(TAG, t);
                            }
                            // 标记已尝试，避免每次运行都重试刷日志（readDailyStep hook 已能独立工作）
                            Status.flagToday("sport::syncStepPush");
                        }
                    }
                }));
            }

            if (walk.getValue()) {
                Log.configItem("运动走路", "walk", () -> walk(syncStepCount.getValue()));
            }

            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntSports")) {
                initAntSportsTaskListMap(AutoAntSportsTaskList.getValue(), sportsTasks.getValue());
                Status.flagToday("BlackList::initAntSports");
            }

            //初始化行走主题列表
            if (!Status.hasFlagToday("WalkPathTheme::init")) {
                initWalkPathThemeMap();
                Status.flagToday("WalkPathTheme::init");
            }

            //if (coinExchangeDoubleCard.getValue()) {
            //    coinExchangeItem("AMS2024032927086104");
           // }

            if (minExchangeCount.getValue() > 0) {
                Log.configItem("运动兑换", "minExchangeCount", this::queryWalkStep);
            }

            if (tiyubiz.getValue()) {
                Log.configItem("文体中心", "tiyubiz", this::tiyubizRun);
                //{"error":3000,"errorMessage":"系统出错，正在排查","errorNo":3,"errorTip":"3000"}
            }

            if (club.getValue()) {
                Log.configItem("运动俱乐部", "club", this::queryClubHome);
            }

            if (sportsTasks.getValue()) {
                Log.configItem("运动任务", "sportsTasks", this::sportsTasks);
            }

            if (receiveCoinAsset.getValue()) {
                Log.configItem("收运动币", "receiveCoinAsset", () -> {
                    receiveCoinAsset();
                    pickAllEnergyBall();
                });
            }

            //执行悦动健康岛
            //if (neverLand.getValue() && checkAuth()) {
            if (neverLand.getValue()) {
                Log.configItem("悦动健康岛", "neverLand", this::neverlandrun);
            }

        } catch (Throwable t) {
            Log.err(TAG, "start.run err:", t);
        }
    }

    public int tmpStepCount() {
        if (tmpStepCount >= 0) {
            return tmpStepCount;
        }
        tmpStepCount = syncStepCount.getValue();
        if (tmpStepCount > 0) {
            tmpStepCount = RandomUtil.nextInt(tmpStepCount, tmpStepCount + 2000);
            if (tmpStepCount > 78000) {
                tmpStepCount = 78000;
            }
        }
        return tmpStepCount;
    }

    public static void initAntSportsTaskListMap(boolean AutoAntSportsTaskList, boolean sportsTasks) {
        try {
            //初始化AntSportsTaskListMap
            AntSportsTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntSports", "AntSportsTaskList");

            Set<String> whiteList = new HashSet<>();
            //whiteList.add("逛一逛树");
            for (String task : blackList) {
                AntSportsTaskListMap.add(task, task);
            }

            if (sportsTasks && !Status.hasFlagToday(FLAG_RISK_TODAY)) {
                JSONObject jo = new JSONObject(AntSportsRpcCall.queryCoinTaskPanel());
                if (!MessageUtil.checkSuccess(TAG, jo)) {
                    markIfRisk(jo);
                }
                if (MessageUtil.checkSuccess(TAG, jo)) {
                    jo = jo.getJSONObject("data");
                    if (jo.has("taskList")) {
                        JSONArray taskLists = jo.getJSONArray("taskList");
                        for (int i = 0; i < taskLists.length(); i++) {
                            JSONObject taskList = taskLists.getJSONObject(i);
                            String taskName = taskList.getString("taskName");
                            AntSportsTaskListMap.add(taskName, taskName);
                        }
                    }
                }

                //保存任务到配置文件
                AntSportsTaskListMap.save();
                Log.record("同步任务🉑运动任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntSportsTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntSports = config.getModelFieldsMap().get("AntSports");
                    SelectModelField AntSportsTaskList = (SelectModelField) AntSports.get("AntSportsTaskList");
                    if (AntSportsTaskList == null) {
                        return;
                    }
                    // 2. 批量添加黑名单任务（确保存在）
                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("运动任务", "AntSportsTaskList", blackList, whiteList, AntSportsTaskList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initSportsTaskListMap err:", t);
        }
    }

    private void initWalkPathThemeMap() {
        //初始化PathThemeMapListMap
        PathThemeMapListMap.load();
        try {
            String result = AntSportsRpcCall.queryThemeList();
            JSONObject jo = new JSONObject(result);
            JSONObject data = jo.optJSONObject("data");
            if (data != null) {
                JSONArray themeList = data.optJSONArray("themeList");
                if (themeList != null) {
                    for (int i = 0; i < themeList.length(); i++) {
                        JSONObject theme = themeList.optJSONObject(i);
                        String themeId = theme.optString("themeId");
                        String themeName = theme.optString("themeName");
                        if (themeId != null && !themeId.isEmpty() && themeName != null && !themeName.isEmpty()) {
                            PathThemeMapListMap.add(themeId, themeName);
                        }
                    }
                }
            }
            PathThemeMapListMap.save();
            Log.record("同步路线主题" + PathThemeMapListMap.getMap());

        } catch (Throwable t) {
            Log.err(TAG, "initWalkPathThemeMap err:", t);
        }

    }

    /** 运动任务之间的间隔（毫秒，随机抖动）：原先 1~2 秒连刷曾被风控（1009），放慢到 5~9 秒 */
    private static final int TASK_INTERVAL_MIN_MS = 5000;
    private static final int TASK_INTERVAL_MAX_MS = 9000;

    /**
     * 健康岛任务的自递归上限：任务上报成功但服务端状态不前进时，
     * 原实现会一轮轮自调用直到 StackOverflowError
     */
    private static final int MAX_SELF_RETRY = 3;

    /** 命中风控（1009）当天的标记：被拦后官方连只读查询也不放行，本模块当天不再执行运动侧操作 */
    private static final String FLAG_RISK_TODAY = "sports::risk1009";

    /** 运动「做任务得运动币:签到」当日完成标记（服务端回读 signed=true 才落） */
    private static final String FLAG_SIGN_IN_COIN_TASK = "sports::signInCoinTask";

    /** 命中风控就打当日标记并记一条结果日志；返回是否命中 */
    private static boolean markIfRisk(JSONObject jo) {
        if (!isRisk(jo)) {
            return false;
        }
        Status.flagToday(FLAG_RISK_TODAY);
        Log.other("运动任务⚠️命中风控(1009)，今日不再执行");
        return true;
    }

    /** 1009 判定：顶层与 data 两层都要查（部分接口把 error 包在 data 里） */
    private static boolean isRisk(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (isRiskFields(jo)) {
            return true;
        }
        JSONObject data = jo.optJSONObject("data");
        return data != null && isRiskFields(data);
    }

    private static boolean isRiskFields(JSONObject jo) {
        return "1009".equals(jo.optString("errorTip", "").trim()) || jo.optInt("error", 0) == 1009;
    }

    /** 任务之间随机间隔，避免机器式的固定频率 */
    private void sleepTaskInterval() {
        TimeUtil.sleep(RandomUtil.nextInt(TASK_INTERVAL_MIN_MS, TASK_INTERVAL_MAX_MS));
    }

    // 运动
    private void sportsTasks() {
        if (Status.hasFlagToday(FLAG_RISK_TODAY)) {
            // 今日已命中风控：主动停手算跳过，不是失败
            Log.reportTask("运动任务", Log.Bucket.SKIPPED);
            return;
        }
        try {
            signInCoinTask();
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryCoinTaskPanel());
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                markIfRisk(jo);
                Log.reportTask("运动任务查询", false);
                return;
            }
            jo = jo.getJSONObject("data");
            if (!jo.has("taskList") || jo.getJSONArray("taskList").length() == 0) {
                Log.reportTask("运动任务", Log.Bucket.SKIPPED);
                return;
            }
            JSONArray taskList = jo.getJSONArray("taskList");
            for (int i = 0; i < taskList.length(); i++) {
                jo = taskList.getJSONObject(i);
                String taskName = jo.getString("taskName");
                String taskStatus = jo.getString("taskStatus");
                if (TaskStatus.HAS_RECEIVED.name().equals(taskStatus)) {
                    // 今日已领完算跳过（此处原样 return 结束整轮列表处理，只加计数不动逻辑）
                    Log.reportTask("sports::" + jo.optString("taskId", taskName), Log.Bucket.SKIPPED);
                    return;
                }

                if (TaskStatus.WAIT_RECEIVE.name().equals(taskStatus)) {
                    String assetId = jo.getString("assetId");
                    int prizeAmount = jo.getInt("prizeAmount");
                    String taskId = jo.optString("taskId", "");
                    // 领奖是否成功以任务列表"奖励是否已领到"为准：响应不可信（102 等也可能已发放）
                    // 复核已在 receiveCoinAsset 内部（拉黑之前）完成，这里无需重复。
                    // 键与 TaskAttemptPolicy 的完成键一致，本轮做完又领奖还是一个任务
                    boolean claimed = receiveCoinAsset(assetId, prizeAmount, taskName, taskId);
                    Log.reportTask("sports::" + (taskId.isEmpty() ? taskName : taskId), claimed);
                    if (claimed) {
                        sleepTaskInterval();
                    }
                    continue;
                }
                //黑名单任务跳过
                if (AntSportsTaskList.getValue().contains(taskName)) {
                    Log.reportTask("sports::" + jo.optString("taskId", taskName), Log.Bucket.SKIPPED);
                    continue;
                }
                if (!jo.has("taskAction")) {
                    // 服务端没给动作入口：做不了，记跳过不假报
                    Log.reportTask("sports::" + jo.optString("taskId", taskName), Log.Bucket.SKIPPED);
                    continue;
                }
                if (TaskStatus.WAIT_COMPLETE.name().equals(taskStatus)) {
                    String taskAction = jo.getString("taskAction");
                    String taskId = jo.getString("taskId");
                    if (jo.optBoolean("multiTask")) {
                        int currentNum = jo.getInt("currentNum") + 1;
                        int limitConfigNum = jo.getInt("limitConfigNum");
                        taskName = taskName.replaceAll("（.*/.*）", "(" + currentNum + "/" + limitConfigNum + ")");
                    }
                    if (jo.optBoolean("needSignUp") && !signUpTask(taskId, taskName)) {
                        Log.reportTask("sports::" + taskId, false);
                        continue;
                    }
                    if (completeTask(taskAction, taskId, taskName, jo.optString("sceneCode", ""))) {
                        sleepTaskInterval();
                    }
                    continue;
                }

                //兜底操作
                String taskAction = jo.getString("taskAction");
                String taskId = jo.getString("taskId");
                if (completeTask(taskAction, taskId, taskName, jo.optString("sceneCode", ""))) {
                    sleepTaskInterval();
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "sportsTasks err:", t);
        }
    }

    private Boolean signUpTask(String taskId, String taskName) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.signUpTask(taskId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                return true;
            }
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntSportsTaskList", taskName, jo);
        } catch (Throwable t) {
            Log.err(TAG, "signUpTask err:", t);
        }
        return false;
    }

    private Boolean completeTask(String taskAction, String taskId, String taskName, String sceneCode) {
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        Outcome outcome = TaskAttemptPolicy.handle("sports::" + taskId, taskName, null,
                () -> attemptCompleteTask(taskAction, taskId, taskName, sceneCode), Log::other,
                new TaskAttemptPolicy.Site("AntSportsTaskList", "运动任务", taskId, sceneCode,
                        (k) -> probeSportsStatus(taskId, sceneCode)));
        return outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
    }

    /** 运动任务完成上报：不写任务黑名单；运动历史上从未出现 400000040，TaskAlternative 属休眠兜底 */
    private Outcome attemptCompleteTask(String taskAction, String taskId, String taskName, String sceneCode) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.completeTask(taskAction, taskId));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntSportsTaskList", taskName, jo);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.other("运动任务🧾完成[得运动币:" + taskName + "]");
                TimeUtil.sleep(1000);
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "completeTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉运动币任务面板，按 taskId 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeSportsStatus(String taskId, String sceneCode) {
        // 运动币的状态词组与通用映射不同，这里把映射显式写在探针里
        return TaskAttemptPolicy.probeByNestedList(TAG, AntSportsRpcCall::queryCoinTaskPanel,
                jo -> MessageUtil.checkSuccess(TAG, jo),
                jo -> {
                    JSONObject data = jo.optJSONObject("data");
                    return data == null ? null : data.optJSONArray("taskList");
                },
                t -> {
                    if (!taskId.equals(t.optString("taskId"))) {
                        return null;
                    }
                    String status = t.optString("taskStatus");
                    if ("WAIT_COMPLETE".equals(status) || "TODO".equals(status)) {
                        return "TODO";
                    }
                    if ("WAIT_RECEIVE".equals(status)) {
                        return "FINISHED";
                    }
                    if ("HAS_RECEIVED".equals(status) || "RECEIVED".equals(status)) {
                        return "RECEIVED";
                    }
                    return "FINISHED";
                });
    }

    /** 列表状态探针：重拉浏览任务列表，按标题匹配；完成后服务端移出，故仍在列表即视为未完成。 */
    private static TaskAttemptPolicy.ProbeResult probeBrowseStatus(String taskName) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryTaskInfo());
            if (!MessageUtil.checkSuccess(TAG, jo) || !jo.has("data") || !jo.getJSONObject("data").has("taskInfos")) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray taskInfos = jo.getJSONObject("data").getJSONArray("taskInfos");
            for (int i = 0; i < taskInfos.length(); i++) {
                JSONObject t = taskInfos.getJSONObject(i);
                if (taskName.equals(t.optString("title"))) {
                    return TaskAttemptPolicy.ProbeResult.TODO;
                }
            }
            // 任务已从列表消失：视为已完成且已领
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable t) {
            Log.err(TAG, "probeBrowseStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    private void signInCoinTask() {
        if (Status.hasFlagToday(FLAG_SIGN_IN_COIN_TASK)) {
            Log.reportTask("运动签到", Log.Bucket.SKIPPED);
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.signInCoinTask());

            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.reportTask("运动签到", false);
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.getBoolean("signed")) {
                // 本次调用即签到动作，服务端已受理；toast 里的运动币数没有结构化字段，不猜收益
                Log.reportTask("运动签到", true);
                JSONObject subscribeConfig;
                if (data.has("subscribeConfig")) {
                    subscribeConfig = data.getJSONObject("subscribeConfig");
                    Log.other("运动任务🧾[做任务得运动币:签到" + subscribeConfig.getString("subscribeExpireDays") + "天]奖励" + data.getString("toast") + "运动币");
                } else {
                }
            } else {
                // 服务端回读确认「今日已签到」：落当日标记，后续运行不再调签到接口
                Status.flagToday(FLAG_SIGN_IN_COIN_TASK);
                Log.record("运动签到今日已签到");
                Log.reportTask("运动签到", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "signInCoinTask err:", t);
        }
    }

    private void receiveCoinAsset() {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryCoinBubbleModule());
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.reportTask("运动气泡查询", false);
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            JSONArray ja = data.optJSONArray("recBubbleList");
            if (ja == null || ja.length() == 0) {
                Log.reportTask("运动气泡", Log.Bucket.SKIPPED);
                return;
            }
            boolean any = false;
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.optJSONObject(i);
                if (jo == null) {
                    continue;
                }
                // 原实现判的是外层 data 有没有 assetId：气泡的资产在单条记录里，外层永远没有，
                // 于是整个功能一次都不会发请求。改为逐条判，缺字段只跳过当前气泡
                String assetId = jo.optString("assetId");
                if (assetId.isEmpty()) {
                    continue;
                }
                int coinAmount = jo.optInt("coinAmount", 0);
                String simpleSourceName = jo.optString("simpleSourceName");
                any = true;
                boolean claimed = receiveCoinAsset(assetId, coinAmount, simpleSourceName, jo.optString("taskId"));
                Log.reportTask("运动气泡::" + assetId, claimed);
                if (claimed) {
                    TimeUtil.sleep(500);
                }
            }
            if (!any) {
                Log.reportTask("运动气泡", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveCoinAsset err:", t);
        }
    }

    /** 一键收全部能量球：与单球领取同一接口，data.changeAmount 是服务端确认的到账量。 */
    private void pickAllEnergyBall() {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.pickAllEnergyBall());
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.reportTask("一键收能量球", false);
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            long amount = data == null ? 0 : parseAmount(data.optString("changeAmount", "0"));
            if (amount > 0) {
                Log.reportTask("一键收能量球", true);
                Log.addReward("运动能量", amount);
            } else {
                // 逐个气泡刚收完，这里通常没球可收，算跳过不算失败
                Log.reportTask("一键收能量球", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "pickAllEnergyBall err:", t);
        }
    }

    private Boolean receiveCoinAsset(String assetId, int coinAmount, String title, String taskId) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.receiveCoinAsset(assetId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.other("运动中心🧊领取[" + title + "]奖励[" + coinAmount + "运动能量]");
                Log.addReward("运动能量", coinAmount);
                return true;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            TaskAttemptPolicy.StatusProbe probe = (taskId == null || taskId.isEmpty())
                    ? null : k -> probeSportsStatus(taskId, "");
            if (TaskAward.confirmReceivedOrBlackList("运动中心🧊领取", probe, taskId, title,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntSportsTaskList", title, jo),
                    msg -> Log.other(msg))) {
                // 任务列表已确认领到：面额就是本轮到账，计收益
                Log.addReward("运动能量", coinAmount);
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveCoinAsset err:", t);
        }
        return false;
    }

    /*
     * 新版行走路线 -- begin
     */
    //选择最小路线逻辑
    private String getWalkPathMinCompleteCount() {
        int minCompleteCount = 0;
        String minPathId = null;
        String minThemeName = null;
        String MinName = null;
        String MinCityPathName = null;
        boolean inited = false;
        try {
            String result = AntSportsRpcCall.queryThemeList();
            JSONObject jo = new JSONObject(result);
            JSONObject data = jo.optJSONObject("data");
            if (data != null) {
                //获取线路主题列表
                JSONArray themeList = data.optJSONArray("themeList");
                if (themeList != null) {
                    for (int i = 0; i < themeList.length(); i++) {
                        JSONObject theme = themeList.optJSONObject(i);
                        String themeId = theme.optString("themeId");
                        String themeName = theme.optString("themeName");
                        JSONObject queryWorldMapJo = new JSONObject(AntSportsRpcCall.queryWorldMap(themeId));
                        if (MessageUtil.checkSuccess(TAG, queryWorldMapJo)) {
                            JSONObject queryWorldMapData = queryWorldMapJo.getJSONObject("data");
                            //获取线路城市列表
                            JSONArray cityList = queryWorldMapData.getJSONArray("cityList");
                            for (int j = 0; j < cityList.length(); j++) {
                                JSONObject city = cityList.getJSONObject(j);
                                String cityId = city.getString("cityId");
                                String name;
                                if (city.has("name")) {
                                    name = city.getString("name");
                                } else {
                                    name = null;
                                }
                                if (cityId.equals("000000") || cityId.equals("232700") || cityId.equals("620900") || cityId.equals("653100") || cityId.equals("710100")) {
                                    continue;
                                }
                                JSONObject queryCityPathJo = new JSONObject(AntSportsRpcCall.queryCityPath(cityId));
                                if (MessageUtil.checkSuccess(TAG, queryCityPathJo)) {
                                    JSONObject queryCityPathData = queryCityPathJo.getJSONObject("data");
                                    //获取城市包含的路线
                                    JSONArray cityPathList = queryCityPathData.getJSONArray("cityPathList");
                                    for (int k = 0; k < cityPathList.length(); k++) {
                                        JSONObject cityPath = cityPathList.getJSONObject(k);
                                        String pathId = cityPath.getString("pathId");
                                        String queryCityPathName = cityPath.getString("name");
                                        int completeCount = cityPath.optInt("completeCount");
                                        boolean locked = cityPath.optBoolean("locked", true);
                                        if (!inited && !locked) {
                                            minCompleteCount = completeCount;
                                            minThemeName = themeName;
                                            MinName = name;
                                            MinCityPathName = queryCityPathName;
                                            minPathId = pathId;
                                            inited = true;
                                        }
                                        if (completeCount < minCompleteCount && !locked) {
                                            minCompleteCount = completeCount;
                                            minThemeName = themeName;
                                            MinName = name;
                                            MinCityPathName = queryCityPathName;
                                            minPathId = pathId;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Log.i("切换路线🚶🏻‍♂️选择主题[" + minThemeName + "]城市[" + MinName + "]线路[" + MinCityPathName + "](" + minPathId + ")目前" + minCompleteCount + "次");
        } catch (Throwable t) {
            Log.err(TAG, "getWalkPathMinCompleteCount err:", t);
        }
        return minPathId;
    }

    /**
     * 行走限速：每上报 1 步等待 {@code walkPaceMs} 毫秒，把步频摊到"像人/像跑步"的量级。
     * <p>分片等待（每片最长 5s）以便任务作废时能及时退出（{@link TimeUtil#sleep} 在作废时抛 TaskCancelledException）。
     * <p>默认 50ms/步 ≈ 20 步/秒；不限速时单次上报数百到上千步、间隔仅 1 秒，这种步频会被风控 1009 拦截，
     * 而 1009 之后连只读查询也不可用，代价远超一天的步数收益。
     */
    private void paceWalk(int useStepCount) {
        long wait = (long) walkPaceMs.getValue() * Math.max(useStepCount, 0);
        while (wait > 0) {
            long slice = Math.min(wait, 5000L);
            TimeUtil.sleep(slice);
            wait -= slice;
        }
    }

    private void walk(int syncStepCount) {
        walkOkSteps = 0;
        walkGoFailed = false;
        walkQueryFailed = false;
        try {
            String goingPathId = queryGoingPathId();
            do {
                String tempPathId = (String) ExtensionsHandle.handleAlphaRequest("antSports", "walk", null);
                if (tempPathId != null) {
                    goingPathId = tempPathId;
                }
                TimeUtil.sleep(1000);
                if (isNeedJoinNewPath(goingPathId)) {
                    if (walkMinimumCompleteCount.getValue()) {
                        goingPathId = getWalkPathMinCompleteCount();
                    } else {
                        String joinPathId = queryJoinPathId();
                        if (checkJoinPathId(joinPathId)) {
                            if (!joinPath(joinPathId)) {
                                Log.reportTask("加入行走路线", false);
                                return;
                            }
                            goingPathId = joinPathId;
                        }
                    }
                }
            } while (walkGo(queryPath(goingPathId), syncStepCount));
        } finally {
            // 循环整体定论：走了算成功（步数在逐跳日志里，步数本身不是收益币种）；
            // 一步没走时分清是上报被拒、查询失败，还是今日已达上限/步数不够的正常跳过
            if (walkOkSteps > 0) {
                Log.reportTask("行走路线", true);
                if (walkGoFailed) {
                    Log.reportTask("行走路线上报", false);
                }
            } else if (walkGoFailed) {
                Log.reportTask("行走路线", false);
            } else if (walkQueryFailed) {
                Log.reportTask("行走路线查询", false);
            } else {
                Log.reportTask("行走路线", Log.Bucket.SKIPPED);
            }
        }
    }

    private Boolean isNeedJoinNewPath(String goingPathId) {
        if (goingPathId.isEmpty()) {
            return true;
        }
        try {
            JSONObject jo = queryPath(goingPathId);
            jo = jo.getJSONObject("userPathStep");
            if (jo.optBoolean("dayLimit")) {
                return true;
            }
            String pathCompleteStatus = jo.getString("pathCompleteStatus");
            if (PathCompleteStatus.COMPLETED.name().equals(pathCompleteStatus)) {
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "isNeedJoinNewPath err:", t);
        }
        return false;
    }

    private Boolean hasTreasureBox() {
        if (Status.hasFlagToday("sport::treasureBoxLimit")) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryMailList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            JSONArray ja = jo.getJSONArray("userMailList");
            int count = 0;
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                if (!"SPORTSPROD_GOPATH_AWARD_BOX".equals(jo.getString("templateId"))) {
                    continue;
                }
                if (!TimeUtil.isToday(jo.getLong("receiveTime"))) {
                    break;
                }
                count++;
            }
            if (count < 20) {
                return true;
            }
            Status.flagToday("sport::treasureBoxLimit");
        } catch (Throwable t) {
            Log.err(TAG, "hasTreasureBox err:", t);
        }
        return false;
    }

    private Boolean walkGo(JSONObject pathData, int syncStepCount) {
        //按照每天走路20次收获宝箱奖励得健康能量
        int MIN_STEP_FOR_TREASURE = 500;
        int MAX_STEP_FOR_TREASURE = 1000;
        if (syncStepCount > 20000) {
            int walkcountmax = syncStepCount / 20;
            int walkcountmin = (syncStepCount - 10000) / 20;
            MAX_STEP_FOR_TREASURE = walkcountmax;
            MIN_STEP_FOR_TREASURE = walkcountmin;
        }
        try {
            if (pathData == null || !pathData.has("path")) {
                walkQueryFailed = true;
                return false;
            }
            JSONObject path = pathData.getJSONObject("path");
            JSONObject userPathStep = pathData.getJSONObject("userPathStep");
            int minGoStepCount = path.getInt("minGoStepCount");
            int pathStepCount = path.getInt("pathStepCount");
            if (path.has("dailyMaxGoStepCount")) {
                pathStepCount = path.getInt("dailyMaxGoStepCount");
            }
            int forwardStepCount = userPathStep.getInt("forwardStepCount");
            int remainStepCount = userPathStep.getInt("remainStepCount");
            boolean dayLimit = userPathStep.getBoolean("dayLimit");
            int useStepCount = Math.min(Math.min(remainStepCount, hasTreasureBox() ? RandomUtil.nextInt(MIN_STEP_FOR_TREASURE, MAX_STEP_FOR_TREASURE) : remainStepCount), Math.max(pathStepCount - forwardStepCount % pathStepCount, minGoStepCount));
            if (useStepCount < minGoStepCount || dayLimit) {
                return false;
            }
            String pathId = path.getString("pathId");
            String pathName = path.getString("name");
            return walkGo(pathName, pathId, useStepCount);
        } catch (Throwable t) {
            Log.err(TAG, "walkGo err:", t);
        }
        return false;
    }

    private Boolean walkGo(String pathName, String pathId, int useStepCount) {
        boolean result = false;
        try {
            String date = Log.getFormatDate();
            JSONObject jo = new JSONObject(AntSportsRpcCall.walkGo(date, pathId, useStepCount));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                result = true;
                walkOkSteps += useStepCount;
                Log.i("行走路线🚶🏻‍♂️行走[" + pathName + "]#前进了" + useStepCount + "步");
                // 按上报步数限速：不限速时上层 walk() 循环只 sleep(1000)，该步频会被风控 1009 拦截
                paceWalk(useStepCount);
                jo = jo.getJSONObject("data");
                if (jo.has("completeInfo")) {
                    Log.other("行走路线🚶🏻‍♂️完成[" + pathName + "]");
                }
                // 本跳回包里的中奖/终点奖励是服务端刚确认的，可以计收益；
                // 查询回包里同样的字段可能每轮都在，计了会重复（见 queryPath）
                parseRewardsByJSONObjectData(jo, true);
            } else {
                walkGoFailed = true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "walkGo err:", t);
        }
        return result;
    }

    private JSONObject queryWorldMap(String themeId) {
        JSONObject theme = null;
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryWorldMap(themeId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                theme = jo.getJSONObject("data");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryWorldMap err:", t);
        }
        return theme;
    }

    private JSONObject queryCityPath(String cityId) {
        JSONObject city = null;
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryCityPath(cityId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                city = jo.getJSONObject("data");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryCityPath err:", t);
        }
        return city;
    }

    private static JSONObject queryPath(String pathId) {
        JSONObject path = null;
        try {
            String date = Log.getFormatDate();
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryPath(date, pathId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                path = jo.getJSONObject("data");
                parseRewardsByJSONObjectData(path, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryPath err:", t);
        }
        return path;
    }

    private static void openTreasureBox(JSONArray treasureBoxList) {
        try {
            for (int i = 0; i < treasureBoxList.length(); i++) {
                JSONObject treasureBox = treasureBoxList.getJSONObject(i);
                receiveEvent(treasureBox.getString("boxNo"));
                TimeUtil.sleep(1000);
            }
        } catch (Throwable t) {
            Log.err(TAG, "openTreasureBox err:", t);
        }
    }

    private static void receiveEvent(String eventBillNo) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.receiveEvent(eventBillNo));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                JSONObject data = jo.optJSONObject("data");
                if (data == null) {
                    return;
                }
                JSONArray rewards = data.optJSONArray("rewards");
                if (rewards == null) {
                    return;
                }
                // 宝箱是本轮现开的，回包奖励计收益
                parseRewardsByJSONArrayRewards(rewards, 0, true);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveEvent err:", t);
        }
    }

    private static void parseRewardsByJSONArrayRewards(JSONArray rewards, int rewardsType, boolean countReward) {
        String rewardsTypeName;
        switch (rewardsType) {
            case 0:
                rewardsTypeName = "宝箱奖励";
                break;
            case 1:
                rewardsTypeName = "中奖奖励";
                break;
            case 2:
                rewardsTypeName = "终点奖励";
                break;
            default:
                rewardsTypeName = "未知奖励";
                break;
        }
        try {
            for (int i = 0; i < rewards.length(); i++) {
                JSONObject jo = rewards.getJSONObject(i);
                if (jo.has("rewardStatus") && !"SUCCESS".equals(jo.getString("rewardStatus"))) {
                    // rewardStatus : SUCCESS NOT_HIT
                    continue;
                }
                Log.other("行走路线🚶🏻‍♂️[收获]" + rewardsTypeName + "[" + jo.getString("rewardName") + "*" + jo.getInt("count") + "]");
                if (countReward) {
                    // 奖励五花八门（能量/卡券等），按服务端给的名字分币种，不混加
                    Log.addReward(jo.getString("rewardName"), jo.getInt("count"));
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "parseRewardsByJSONArrayRewards err:", t);
        }
    }

    private static void parseRewardsByJSONObjectData(JSONObject data, boolean countInlineRewards) {
        try {
            JSONArray treasureBoxList = data.getJSONArray("treasureBoxList");
            openTreasureBox(treasureBoxList);
            if (data.has("brandRewardVOs")) {
                JSONArray brandRewardVOs = data.getJSONArray("brandRewardVOs");
                parseRewardsByJSONArrayRewards(brandRewardVOs, 1, countInlineRewards);
            }
            if (data.has("completeInfo")) {
                data = data.getJSONObject("completeInfo");
                JSONArray completeRewards = data.getJSONArray("completeRewards");
                parseRewardsByJSONArrayRewards(completeRewards, 2, countInlineRewards);
            }
        } catch (Throwable t) {
            Log.err(TAG, "parseRewardsByJSONObjectData err:", t);
        }
    }

    private String queryGoingPathId() {
        String goingPathId = "";
        try {
            String date = Log.getFormatDate();
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryPath(date, ""));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                jo = jo.getJSONObject("data");
                goingPathId = jo.optString("goingPathId");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryGoingPathId err:", t);
        }
        return goingPathId;
    }

    private String queryJoinPathId() {
        String pathId = null;

        try {
            int index = PathThemeMapList.getValue();
            if (index < 0 || index >= WalkPathThemeMapList.values.length) {
                return pathId;
            }
            String themeId = WalkPathThemeMapList.values[index];
            JSONObject theme = queryWorldMap(themeId);
            if (theme == null) {
                return pathId;
            }
            JSONArray cityList = theme.getJSONArray("cityList");
            for (int i = 0; i < cityList.length(); i++) {
                String cityId = cityList.getJSONObject(i).getString("cityId");
                if (cityId.equals("000000") || cityId.equals("232700") || cityId.equals("620900") || cityId.equals("653100") || cityId.equals("710100")) {
                    continue;
                }
                JSONObject city = queryCityPath(cityId);
                if (city == null) {
                    continue;
                }
                JSONArray cityPathList = city.getJSONArray("cityPathList");
                for (int j = 0; j < cityPathList.length(); j++) {
                    JSONObject cityPath = cityPathList.getJSONObject(j);
                    pathId = cityPath.getString("pathId");
                    String pathCompleteStatus = cityPath.optString("pathCompleteStatus");
                    if (!PathCompleteStatus.COMPLETED.name().equals(pathCompleteStatus)) {
                        return pathId;
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryJoinPathId err:", t);
        }
        return pathId;
    }

    public static Boolean checkJoinPathId(String joinPathId) {
        try {
            JSONObject jo = queryPath(joinPathId);
            String goingPathId = jo.optString("goingPathId");
            if (Objects.equals(goingPathId, joinPathId)) {
                return false;
            }
            jo = jo.getJSONObject("userPathStep");
            return !jo.optBoolean("dayLimit");
        } catch (Throwable t) {
            Log.err(TAG, "checkJoinPathId err:", t);
        }
        return false;
    }

    public static Boolean joinPath(String pathId) {
        if (pathId == null) {
            // 守护体育梦
            pathId = "p000202408231708";
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.joinPath(pathId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                JSONObject pathData = queryPath(pathId);
                String pathName = pathData.getJSONObject("path").getString("name");
                Log.other("行走路线🚶🏻‍♂️加入[" + pathName + "]");
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "joinPath err:", t);
        }
        return false;
    }

    /*
     * 新版行走路线 -- end
     */
    private Boolean canDonateCharityCoinToday() {
        if (Status.hasFlagToday("sport::donateCharityCoin")) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryDonateRecord());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            JSONArray footballFieldLongModel = jo.getJSONArray("footballFieldLongModel");
            if (footballFieldLongModel.length() == 0) {
                return true;
            }
            jo = footballFieldLongModel.getJSONObject(0);
            jo = jo.getJSONObject("personStatModel");
            long lastDonationTime = jo.getLong("lastDonationTime");
            if (TimeUtil.isLessThanNowOfDays(lastDonationTime)) {
                return true;
            }
            Status.flagToday("sport::donateCharityCoin");
        } catch (Throwable t) {
            Log.err(TAG, "canDonateCharityCoinToday err:", t);
        }
        return false;
    }

    private void queryProjectList() {
        if (!canDonateCharityCoinToday()) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryProjectList(0));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            int charityCoinCount = jo.getInt("charityCoinCount");
            int donateCharityCoin = donateCharityCoinAmount.getValue();
            if (charityCoinCount < donateCharityCoin) {
                return;
            }
            JSONArray ja = jo.getJSONObject("projectPage").getJSONArray("data");
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i).getJSONObject("basicModel");
                if (jo.optInt("acwProjectStatus") == 0) {
                    // acwProjectStatus: 0 1
                    continue;
                }
                // footballFieldStatus: OPENING_DONATE DONATE_COMPLETED
                if ("DONATE_COMPLETED".equals(jo.getString("footballFieldStatus"))) {
                    break;
                }
                if (donate(donateCharityCoin, jo.getString("projectId"), jo.getString("title"))) {
                    charityCoinCount -= donateCharityCoin;
                    if (donateCharityCoinType.getValue() != DonateCharityCoinType.ALL) {
                        break;
                    }
                    if (charityCoinCount < donateCharityCoin) {
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryProjectList err:", t);
        }
    }

    private Boolean donate(int donateCharityCoin, String projectId, String title) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.donate(donateCharityCoin, projectId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("公益捐赠❤️[捐赠运动币:" + title + "]捐赠" + donateCharityCoin + "运动币");

                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "donate err:", t);
        }
        return false;
    }

    private Boolean canDonateWalkExchangeToday() {
        if (Status.hasFlagToday("sport::donateWalk")) {
            Log.reportTask("捐步做公益", Log.Bucket.SKIPPED);
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.donateExchangeRecord());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("捐步记录查询", false);
                return false;
            }
            JSONArray userExchangeRecords = jo.optJSONArray("userExchangeRecords");
            if (userExchangeRecords == null) {
                Log.reportTask("捐步记录查询", false);
                return false;
            }
            if (userExchangeRecords.length() == 0) {
                return true;
            }
            jo = userExchangeRecords.getJSONObject(0);
            long gmtCreate = jo.getLong("gmtCreate");
            if (TimeUtil.isLessThanNowOfDays(gmtCreate)) {
                return true;
            }
            Status.flagToday("sport::donateWalk");
            Log.reportTask("捐步做公益", Log.Bucket.SKIPPED);
        } catch (Throwable t) {
            Log.err(TAG, "canDonateWalkExchangeToday err:", t);
        }
        return false;
    }

    private void queryWalkStep() {
        if (!canDonateWalkExchangeToday()) {
            return;
        }
        if (Status.hasFlagToday("sport::donateWalk")) {
            Log.reportTask("捐步做公益", Log.Bucket.SKIPPED);
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryWalkStep());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("步数查询", false);
                return;
            }
            //jo = jo.getJSONObject("dailyStepModel");
            //long stepLastTime = jo.getLong("stepLastTime");
            int hour = Integer.parseInt(Log.getFormatTime().split(":")[0]);

            int stepCount = jo.optInt("stepCount");
            if (stepCount < minExchangeCount.getValue() && hour < latestExchangeTime.getValue()) {
                // 步数还没攒够、也没到最晚捐步时间：本轮跳过，晚些轮次再捐
                Log.reportTask("捐步做公益", Log.Bucket.SKIPPED);
                return;
            }
            AntSportsRpcCall.walkDonateSignInfo(stepCount);
            jo = new JSONObject(AntSportsRpcCall.donateWalkHome(stepCount));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("捐步首页查询", false);
                return;
            }
            JSONObject walkDonateHomeModel = jo.getJSONObject("walkDonateHomeModel");
            JSONObject walkUserInfoModel = walkDonateHomeModel.getJSONObject("walkUserInfoModel");
            if (!walkUserInfoModel.has("exchangeFlag")) {
                // 首页查到了但没给可兑换标记：本轮没得捐，算跳过（不是查询失败）
                Log.reportTask("捐步做公益", Log.Bucket.SKIPPED);
                return;
            }

            String donateToken = walkDonateHomeModel.getString("donateToken");
            JSONObject walkCharityActivityModel = walkDonateHomeModel.getJSONObject("walkCharityActivityModel");
            String activityId = walkCharityActivityModel.getString("activityId");

            jo = new JSONObject(AntSportsRpcCall.donateWalkExchange(activityId, stepCount, donateToken));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("捐步做公益", false);
                return;
            }
            JSONObject donateExchangeResultModel = jo.getJSONObject("donateExchangeResultModel");
            int userCount = donateExchangeResultModel.getInt("userCount");
            double amount = donateExchangeResultModel.getJSONObject("userAmount").getDouble("amount");
            String donateTitle = donateExchangeResultModel.getString("donateTitle");
            Log.other("公益捐赠❤️[捐步做公益:" + donateTitle + "]捐赠" + userCount + "步,兑换" + amount + "元公益金");
            Log.reportTask("捐步做公益", true);
            Log.addReward("公益金分", Math.round(amount * 100));
            Status.flagToday("sport::donateWalk");

        } catch (Throwable t) {
            Log.err(TAG, "queryWalkStep err:", t);
        }
    }

    /* 文体中心 */
    private void tiyubizRun() {
        tiyuWalkDone = false;
        tiyuWalkFailed = false;
        tiyuWalkQueryFailed = false;
        userTaskGroupQuery("SPORTS_DAILY_SIGN_GROUP");
        userTaskGroupQuery("SPORTS_DAILY_GROUP");
        userTaskRightsReceive();
        pathFeatureQuery();
        // 行走是递归的（加入/走完都会重进 pathFeatureQuery），收尾一次定论：
        // 走过算成功；没走时分清上报被拒、查询失败、还是可走步数不够的正常跳过
        if (tiyuWalkDone) {
            Log.reportTask("文体行走", true);
            if (tiyuWalkFailed) {
                Log.reportTask("文体行走上报", false);
            }
        } else if (tiyuWalkFailed) {
            Log.reportTask("文体行走", false);
        } else if (tiyuWalkQueryFailed) {
            Log.reportTask("文体行走查询", false);
        } else {
            Log.reportTask("文体行走", Log.Bucket.SKIPPED);
        }
    }

    // SPORTS_DAILY_SIGN_GROUP SPORTS_DAILY_GROUP
    private void userTaskGroupQuery(String groupId) {
        try {
            String s = AntSportsRpcCall.userTaskGroupQuery(groupId);
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject group = jo.optJSONObject("group");
                JSONArray userTaskList = group == null ? null : group.optJSONArray("userTaskList");
                if (userTaskList == null || userTaskList.length() == 0) {
                    Log.reportTask("文体任务组::" + groupId, Log.Bucket.SKIPPED);
                    return;
                }
                boolean any = false;
                for (int i = 0; i < userTaskList.length(); i++) {
                    jo = userTaskList.optJSONObject(i);
                    if (jo == null) {
                        continue;
                    }
                    if (!"TODO".equals(jo.optString("status", ""))) {
                        continue;
                    }
                    JSONObject taskInfo = jo.optJSONObject("taskInfo");
                    if (taskInfo == null) {
                        continue;
                    }
                    String bizType = taskInfo.optString("bizType", "");
                    String taskId = taskInfo.optString("taskId", "");
                    if (bizType.isEmpty() || taskId.isEmpty()) {
                        continue;
                    }
                    any = true;
                    jo = new JSONObject(AntSportsRpcCall.userTaskComplete(bizType, taskId));
                    if (jo.optBoolean("success")) {
                        String taskName = taskInfo.optString("taskName", taskId);
                        Log.other("文体中心🧾完成任务[" + taskName + "]");
                        Log.reportTask("文体任务::" + taskId, true);
                    } else {
                        Log.record("文体每日任务" + " " + jo);
                        Log.reportTask("文体任务::" + taskId, false);
                    }
                }
                if (!any) {
                    // 列表里没有待做的：今日已做完，算跳过
                    Log.reportTask("文体任务组::" + groupId, Log.Bucket.SKIPPED);
                }
            } else {
                Log.record("文体每日任务" + " " + s);
                Log.reportTask("文体任务查询::" + groupId, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "userTaskGroupQuery err:", t);
        }
    }

    private void participate() {
        try {
            String s = AntSportsRpcCall.queryAccount();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                double balance = jo.getDouble("balance");
                if (balance < 100) {
                    return;
                }
                jo = new JSONObject(AntSportsRpcCall.queryRoundList());
                if (jo.optBoolean("success")) {
                    JSONArray dataList = jo.optJSONArray("dataList");
                    if (dataList == null) {
                        return;
                    }
                    for (int i = 0; i < dataList.length(); i++) {
                        jo = dataList.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        if (!"P".equals(jo.optString("status", ""))) {
                            continue;
                        }
                        if (jo.has("userRecord")) {
                            continue;
                        }
                        JSONArray instanceList = jo.getJSONArray("instanceList");
                        int pointOptions = 0;
                        String roundId = jo.getString("id");
                        String InstanceId = null;
                        String ResultId = null;
                        for (int j = instanceList.length() - 1; j >= 0; j--) {
                            jo = instanceList.getJSONObject(j);
                            if (jo.getInt("pointOptions") < pointOptions) {
                                continue;
                            }
                            pointOptions = jo.getInt("pointOptions");
                            InstanceId = jo.getString("id");
                            ResultId = jo.getString("instanceResultId");
                        }
                        jo = new JSONObject(AntSportsRpcCall.participate(pointOptions, InstanceId, ResultId, roundId));
                        if (jo.optBoolean("success")) {
                            jo = jo.getJSONObject("data");
                            String roundDescription = jo.getString("roundDescription");
                            int targetStepCount = jo.getInt("targetStepCount");
                            Log.i("走路挑战🚶🏻‍♂️[" + roundDescription + "]#" + targetStepCount);
                        } else {
                            Log.record("走路挑战赛" + " " + jo);
                        }
                    }
                } else {
                    Log.record("queryRoundList" + " " + jo);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "participate err:", t);
        }
    }

    private void userTaskRightsReceive() {
        try {
            String s = AntSportsRpcCall.userTaskGroupQuery("SPORTS_DAILY_GROUP");
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject group = jo.optJSONObject("group");
                JSONArray userTaskList = group == null ? null : group.optJSONArray("userTaskList");
                if (userTaskList == null || userTaskList.length() == 0) {
                    Log.reportTask("文体任务领奖", Log.Bucket.SKIPPED);
                    return;
                }
                boolean any = false;
                for (int i = 0; i < userTaskList.length(); i++) {
                    jo = userTaskList.optJSONObject(i);
                    if (jo == null) {
                        continue;
                    }
                    if (!"COMPLETED".equals(jo.optString("status", ""))) {
                        continue;
                    }
                    String userTaskId = jo.optString("userTaskId", "");
                    if (userTaskId.isEmpty()) {
                        continue;
                    }
                    JSONObject taskInfo = jo.optJSONObject("taskInfo");
                    if (taskInfo == null) {
                        continue;
                    }
                    String taskId = taskInfo.optString("taskId", "");
                    if (taskId.isEmpty()) {
                        continue;
                    }
                    any = true;
                    jo = new JSONObject(AntSportsRpcCall.userTaskRightsReceive(taskId, userTaskId));
                    // 与完成同键：本轮做完又领奖还是一个任务，领奖失败搬到失败桶
                    if (jo.optBoolean("success")) {
                        String taskName = taskInfo.optString("taskName", taskId);
                        JSONArray rightsRuleList = taskInfo.optJSONArray("rightsRuleList");
                        StringBuilder award = new StringBuilder();
                        if (rightsRuleList != null) {
                            for (int j = 0; j < rightsRuleList.length(); j++) {
                                JSONObject rule = rightsRuleList.optJSONObject(j);
                                if (rule == null) {
                                    continue;
                                }
                                award.append(rule.optString("rightsName", "")).append("*").append(rule.optInt("baseAwardCount", 0));
                                // 领奖已被服务端受理，权益规则里的面额就是到账量，按权益名分币种
                                Log.addReward(rule.optString("rightsName", ""), rule.optInt("baseAwardCount", 0));
                            }
                        }
                        Log.other("领取奖励🎖️[" + taskName + "]#" + award);
                        Log.reportTask("文体任务::" + taskId, true);
                    } else {
                        Log.other("文体中心⚠️[领取奖励]#失败");
                        Log.i(jo.toString());
                        Log.reportTask("文体任务::" + taskId, false);
                    }
                }
                if (!any) {
                    Log.reportTask("文体任务领奖", Log.Bucket.SKIPPED);
                }
            } else {
                Log.other("文体中心⚠️[领取奖励]#失败");
                Log.i(s);
                Log.reportTask("文体任务领奖查询", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "userTaskRightsReceive err:", t);
        }
    }

    private void pathFeatureQuery() {
        try {
            String s = AntSportsRpcCall.pathFeatureQuery();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject path = jo.optJSONObject("path");
                if (path == null) {
                    // 查到了但没给线路：本轮没得走，收尾按跳过定论
                    return;
                }
                String pathId = path.optString("pathId", "");
                String title = path.optString("title", "");
                int minGoStepCount = path.optInt("minGoStepCount", 0);
                if (jo.has("userPath")) {
                    JSONObject userPath = jo.getJSONObject("userPath");
                    String userPathRecordStatus = userPath.getString("userPathRecordStatus");
                    if ("COMPLETED".equals(userPathRecordStatus)) {
                        pathMapHomepage(pathId);
                        pathMapJoin(title, pathId);
                    } else if ("GOING".equals(userPathRecordStatus)) {
                        pathMapHomepage(pathId);
                        String countDate = Log.getFormatDate();
                        jo = new JSONObject(AntSportsRpcCall.stepQuery(countDate, pathId));
                        if (jo.optBoolean("success")) {
                            int canGoStepCount = jo.getInt("canGoStepCount");
                            if (canGoStepCount >= minGoStepCount) {
                                String userPathRecordId = userPath.getString("userPathRecordId");
                                tiyubizGo(countDate, title, canGoStepCount, pathId, userPathRecordId);
                            }
                            // 可走步数不够一跳：收尾按跳过定论
                        } else {
                            tiyuWalkQueryFailed = true;
                        }
                    }
                } else {
                    pathMapJoin(title, pathId);
                }
            } else {
                tiyuWalkQueryFailed = true;
                Log.i(TAG, jo.optString("resultDesc"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "pathFeatureQuery err:", t);
        }
    }

    private void pathMapHomepage(String pathId) {
        try {
            String s = AntSportsRpcCall.pathMapHomepage(pathId);
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                if (!jo.has("userPathGoRewardList")) {
                    return;
                }
                JSONArray userPathGoRewardList = jo.getJSONArray("userPathGoRewardList");
                for (int i = 0; i < userPathGoRewardList.length(); i++) {
                    jo = userPathGoRewardList.getJSONObject(i);
                    if (!"UNRECEIVED".equals(jo.getString("status"))) {
                        continue;
                    }
                    String userPathRewardId = jo.getString("userPathRewardId");
                    jo = new JSONObject(AntSportsRpcCall.rewardReceive(pathId, userPathRewardId));
                    if (jo.optBoolean("success")) {
                        jo = jo.getJSONObject("userPathRewardDetail");
                        JSONArray rightsRuleList = jo.getJSONArray("userPathRewardRightsList");
                        StringBuilder award = new StringBuilder();
                        for (int j = 0; j < rightsRuleList.length(); j++) {
                            jo = rightsRuleList.getJSONObject(j).getJSONObject("rightsContent");
                            award.append(jo.getString("name")).append("*").append(jo.getInt("count"));
                            Log.addReward(jo.getString("name"), jo.getInt("count"));
                        }
                        Log.other("文体宝箱🎁[" + award + "]");
                        Log.reportTask("文体宝箱::" + userPathRewardId, true);
                    } else {
                        Log.other("文体中心⚠️[开宝箱]#失败");
                        Log.i(jo.toString());
                        Log.reportTask("文体宝箱::" + userPathRewardId, false);
                    }
                }
            } else {
                Log.other("文体中心⚠️[开宝箱]#失败");
                Log.i(s);
                Log.reportTask("文体宝箱查询", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "pathMapHomepage err:", t);
        }
    }

    private void pathMapJoin(String title, String pathId) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.pathMapJoin(pathId));
            if (jo.optBoolean("success")) {
                Log.other("加入线路🚶🏻‍♂️[" + title + "]");
                Log.reportTask("文体加入线路::" + pathId, true);
                pathFeatureQuery();
            } else {
                Log.i(TAG, jo.toString());
                Log.reportTask("文体加入线路::" + pathId, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "pathMapJoin err:", t);
        }
    }

    private void tiyubizGo(String countDate, String title, int goStepCount, String pathId, String userPathRecordId) {
        try {
            String s = AntSportsRpcCall.tiyubizGo(countDate, goStepCount, pathId, userPathRecordId);
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                tiyuWalkDone = true;
                jo = jo.getJSONObject("userPath");
                Log.i("行走线路🚶🏻‍♂️[" + title + "]#前进了" + jo.getInt("userPathRecordForwardStepCount") + "步");
                pathMapHomepage(pathId);
                boolean completed = "COMPLETED".equals(jo.getString("userPathRecordStatus"));
                if (completed) {
                    Log.other("完成线路🚶🏻‍♂️[" + title + "]");
                    pathFeatureQuery();
                }
            } else {
                tiyuWalkFailed = true;
                Log.i(TAG, s);
            }
        } catch (Throwable t) {
            Log.err(TAG, "tiyubizGo err:", t);
        }
    }

    // 抢好友大战
    // 俱乐部首页，执行抢好友、训练动作、抢购等操作（具体逻辑依赖配置的 clubTrainItemType、clubTradeMemberType 等）
    private void queryClubHome() {
        clubReported = false;
        try {
            // 收运动能量
            JSONObject joBubble = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!MessageUtil.checkResultCode(TAG, joBubble)) {
                Log.reportTask("俱乐部查询", false);
                return;
            }
            JSONObject mainRoom = joBubble.getJSONObject("mainRoom");
            if (mainRoom.has("bubbleList")) {
                JSONArray bubbleList = mainRoom.getJSONArray("bubbleList");
                for (int k = 0; k < bubbleList.length(); k++) {
                    String bubbleId = bubbleList.getJSONObject(k).getString("bubbleId");
                    collectBubble(bubbleId, "[买卖]");
                    TimeUtil.sleep(200);
                }
            }

            JSONObject jo = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("俱乐部查询", false);
                return;
            }
            JSONArray roomList = jo.getJSONArray("roomList");
            for (int i = 0; i < roomList.length(); i++) {
                // 检查可以购买好友的房号i
                JSONObject room = roomList.getJSONObject(i);
                String roomId = room.getString("roomId");

                // 收取训练好友能量
                if (room.has("bubbleList")) {
                    JSONArray roombubbleList = room.getJSONArray("bubbleList");
                    for (int l = 0; l < roombubbleList.length(); l++) {
                        String bubbleId = roombubbleList.getJSONObject(l).getString("bubbleId");
                        // 收取第i号房间需要收取训练好友的第l个能量球
                        collectBubble(bubbleId, "[训练]");
                        TimeUtil.sleep(200);
                    }
                }

                if (room.getJSONArray("memberList").length() != 0) {
                    continue;
                }

                // 购买好友
                if (clubTradeMemberType.getValue() != TradeMemberType.NONE) {
                    queryMemberPriceRanking(roomId);
                    TimeUtil.sleep(200);
                }
            }
            TimeUtil.sleep(200);

            // 训练好友
            JSONObject joTrain = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!MessageUtil.checkResultCode(TAG, joTrain)) {
                Log.reportTask("俱乐部查询", false);
                return;
            }
            JSONArray roomListTrain = joTrain.getJSONArray("roomList");
            for (int j = 0; j < roomListTrain.length(); j++) {
                JSONObject roomTrain = roomListTrain.getJSONObject(j);
                if (roomTrain.getJSONArray("memberList").length() != 0) {
                    JSONObject member = roomTrain.getJSONArray("memberList").getJSONObject(0);
                    trainMember(member);
                    TimeUtil.sleep(1000);
                }
            }

            //蹲点训练好友
            JSONObject autoTrain = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!MessageUtil.checkResultCode(TAG, autoTrain)) {
                Log.reportTask("俱乐部查询", false);
                return;
            }
            roomListTrain = autoTrain.getJSONArray("roomList");
            for (int j = 0; j < roomListTrain.length(); j++) {
                JSONObject roomTrain = roomListTrain.getJSONObject(j);
                String roomId = roomTrain.getString("roomId");
                if (roomTrain.getJSONArray("memberList").length() != 0) {
                    JSONObject member = roomTrain.getJSONArray("memberList").getJSONObject(0);
                    JSONObject trainInfo = member.getJSONObject("trainInfo");
                    if (trainInfo.has("gmtEnd")) {
                        Long gmtEnd = trainInfo.getLong("gmtEnd");
                        long updateTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
                        addChildTask(new ChildModelTask(roomId, "", () -> {
                            autoTrainMember(roomId, gmtEnd);
                        }, updateTime));
                    }
                    TimeUtil.sleep(200);
                }
            }
            if (!clubReported) {
                // 没气泡、没空房可抢、也没人可训（蹲点子任务只是排期查询，不算本轮动作）
                Log.reportTask("运动俱乐部", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryClubHome err:", t);
        }
    }

    // 抢好友大战-收集运动能量
    private void collectBubble(String bubbleId, String bubbleType) {
        try {
            clubReported = true;
            JSONObject jo = new JSONObject(AntSportsRpcCall.collectBubble(bubbleId));
            if (jo.optBoolean("success")) {
                JSONObject ja = jo.getJSONObject("data");
                String collectCoin = ja.getString("changeAmount");
                Log.other("好友大战🧊收取" + bubbleType + "获得[" + collectCoin + "运动能量]" + "");
                Log.reportTask("俱乐部气泡::" + bubbleId, true);
                Log.addReward("运动能量", parseAmount(collectCoin));
            } else {
                Log.reportTask("俱乐部气泡::" + bubbleId, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectBubble err:", t);
        }
    }

    // 抢好友大战-训练好友
    private void trainMember(JSONObject member) {
        try {
            String memberId = member.getString("memberId");
            String originBossId = member.getString("originBossId");
            JSONObject trainInfo = member.getJSONObject("trainInfo");

            String userName = UserIdMap.getShowName(originBossId);
            clubReported = true;
            if (trainInfo.getBoolean("training")) {
                // 还在训练中，本轮没得训
                Log.reportTask("训练好友::" + memberId, Log.Bucket.SKIPPED);
                return;
            }
            {
                String itemType = TrainItemType.itemTypes[clubTrainItemType.getValue()];
                if (StringUtil.isEmpty(itemType)) {
                    // 训练动作选了「不训练」：整项记一个跳过，不按人头刷
                    Log.reportTask("训练好友", Log.Bucket.SKIPPED);
                    return;
                }

                String name = TrainItemType.nickNames[clubTrainItemType.getValue()];
                JSONObject queryTrainItemjo = new JSONObject(AntSportsRpcCall.queryTrainItem());
                if (!MessageUtil.checkResultCode(TAG, queryTrainItemjo)) {
                    Log.reportTask("训练好友::" + memberId, false);
                    return;
                }

                // 可以翻倍训练
                if (queryTrainItemjo.has("bizId")) {
                    String bizId = queryTrainItemjo.getString("bizId");
                    String taskAction = "SHOW_AD";
                    queryTrainItemjo = queryTrainItemjo.getJSONObject("taskDetail");
                    String taskId = queryTrainItemjo.getString("taskId");
                    JSONObject jo = new JSONObject(AntSportsRpcCall.DoubletrainMember(itemType, bizId, memberId, originBossId));
                    Log.other("好友大战💪训练[" + userName + "]" + name + "");
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        Log.reportTask("训练好友::" + memberId, false);
                        return;
                    }
                    Log.reportTask("训练好友::" + memberId, true);
                    TimeUtil.sleep(7000);
                    jo = new JSONObject(AntSportsRpcCall.duublecompleteTask(bizId, taskAction, taskId));
                    if (!MessageUtil.checkSuccess(TAG, jo)) {
                        // 训练本身已成，翻倍广告任务单独记失败
                        Log.reportTask("翻倍训练::" + memberId, false);
                        return;
                    }
                    Log.other("好友大战💪翻倍训练[" + userName + "]" + name + "");
                    Log.reportTask("翻倍训练::" + memberId, true);
                } else {
                    JSONObject jo = new JSONObject(AntSportsRpcCall.trainMember(itemType, memberId, originBossId));
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        Log.reportTask("训练好友::" + memberId, false);
                        return;
                    }
                    Log.other("好友大战💪训练[" + userName + "]" + name + "");
                    Log.reportTask("训练好友::" + memberId, true);
                }
            }

        } catch (Throwable t) {
            Log.err(TAG, "trainMember err:", t);
        }
    }

    // 抢好友大战-蹲点训练
    private void autoTrainMember(String roomId, Long gmtEnd) {
        String taskId = "TRAIN|" + roomId;
        if (!hasChildTask(taskId)) {
            addChildTask(new ChildModelTask(taskId, "TRAIN", () -> {
                AntSportsRpcCall.queryClubRoom(roomId);
            }, gmtEnd));
            // 原先直接 substring(2, 8) + parseInt：roomId 长度不足或含非数字都会抛异常，连带整个模块出错；
            // 这里只用于日志展示，取不到就原样打 roomId
            String roomIdText = roomId.length() > 8 ? roomId.substring(2, 8) : roomId;
            Log.record("蹲点训练💪添加[" + roomIdText + "号房]在[" + TimeUtil.getCommonDate(gmtEnd) + "]执行");
        }
    }

    // 抢好友大战-抢购好友
    private void queryMemberPriceRanking(String roomId) {
        int energyBalance;
        clubReported = true;
        try {
            JSONObject jo1 = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!MessageUtil.checkResultCode(TAG, jo1)) {
                Log.reportTask("抢购好友::" + roomId, false);
                return;
            }
            JSONObject assetsInfo = jo1.getJSONObject("assetsInfo");
            energyBalance = assetsInfo.getInt("energyBalance");
            TimeUtil.sleep(200);
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryMemberPriceRankingEnergy(energyBalance));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("抢购好友::" + roomId, false);
                return;
            }
            energyBalance = jo.getInt("energyBalance");
            jo = jo.getJSONObject("rank");
            JSONArray ja = jo.getJSONArray("data");
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                int price = jo.getInt("price");
                if (price > energyBalance) {
                    continue;
                }
                String originBossId = jo.getString("originBossId");
                String currentBossId = jo.getString("currentBossId");

                // 判断如果老板是当前账号则查找下一个
                if (currentBossId.equals(UserIdMap.getCurrentUid())) {
                    continue;
                }

                // 判断是否为购买列表中的好友
                boolean isTradeMember = clubTradeMemberList.getValue().contains(originBossId);
                // 判断是选中购买还是未选中购买
                if (clubTradeMemberType.getValue() != TradeMemberType.TRADE) {
                    isTradeMember = !isTradeMember;
                }
                if (!isTradeMember) {
                    continue;
                }

                // 标识为可购买的好友，如果在当前账户的训练房间中则标识为false
                boolean canbuyMember = true;
                JSONObject joTrain = new JSONObject(AntSportsRpcCall.queryClubHome());
                if (!MessageUtil.checkResultCode(TAG, joTrain)) {
                    Log.reportTask("抢购好友::" + roomId, false);
                    return;
                }
                JSONArray roomListTrain = joTrain.getJSONArray("roomList");
                for (int j = 0; j < roomListTrain.length(); j++) {
                    JSONObject roomTrain = roomListTrain.getJSONObject(j);
                    if (roomTrain.getJSONArray("memberList").length() != 0) {
                        JSONObject member = roomTrain.getJSONArray("memberList").getJSONObject(0);
                        if (originBossId.equals(member.getString("originBossId"))) {
                            canbuyMember = false;
                        }
                    }
                }
                // 不管是否购买好友成功，都返回继续检测下一个房间
                if (canbuyMember) {
                    Log.reportTask("抢购好友::" + roomId, buyMember(roomId, queryClubMember(jo)));
                    return;
                }
            }
            // 榜单看完没有可抢的（太贵/已是自己人/不在名单）：本轮跳过
            Log.reportTask("抢购好友::" + roomId, Log.Bucket.SKIPPED);
        } catch (Throwable t) {
            Log.err(TAG, "queryMemberPriceRanking err:", t);
        }
    }

    private JSONObject queryClubMember(JSONObject member) {
        try {
            String memberId = member.getString("memberId");
            String originBossId = member.getString("originBossId");
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryClubMember(memberId, originBossId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject priceInfo = jo.getJSONObject("member").getJSONObject("priceInfo");
                member.put("priceInfo", priceInfo);

                return member;
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryClubMember err:", t);
        }
        return null;
    }

    private Boolean buyMember(String roomId, JSONObject member) {
        if (member == null) {
            return false;
        }
        try {
            String currentBossId = member.getString("currentBossId");
            String currentBossShowName = UserIdMap.getShowName(currentBossId) != null ? UserIdMap.getShowName(currentBossId) : currentBossId;
            String memberId = member.getString("memberId");
            String originBossId = member.getString("originBossId");
            JSONObject priceInfo = member.getJSONObject("priceInfo");
            JSONObject jo = new JSONObject(AntSportsRpcCall.buyMember(currentBossId, memberId, originBossId, priceInfo, roomId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                String userName = UserIdMap.getShowName(originBossId);
                int price = member.getInt("price");
                Log.other("好友大战🉐抢购[" + userName + "]来自[" + currentBossShowName + "]花费[" + price + "健康能量]" + "");
                Log.addSpending("运动能量", price);
                Toast.show("好友大战🉐抢购[" + userName + "]来自[" + currentBossShowName + "]花费[" + price + "健康能量]");
                return true;
            } else {
                return false;
            }
        } catch (Throwable t) {
            Log.err(TAG, "buyMember err:", t);
        }
        return false;
    }

    private void coinExchangeItem(String itemId) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryItemDetail(itemId));
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            if (!"OK".equals(jo.optString("exchangeBtnStatus"))) {
                return;
            }
            jo = jo.getJSONObject("itemBaseInfo");
            String itemTitle = jo.getString("itemTitle");
            int valueCoinCount = jo.getInt("valueCoinCount");
            jo = new JSONObject(AntSportsRpcCall.exchangeItem(itemId, valueCoinCount));
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            if (jo.optBoolean("exgSuccess")) {
                Log.other("运动好礼🎐兑换[" + itemTitle + "]花费" + valueCoinCount + "运动币");
            }
        } catch (Throwable t) {
            Log.err(TAG, "trainMember err:", t);
        }
    }

    /**
     * 领取特殊奖励
     *
     * @param sceneType  场景类型
     * @param rewardName 奖励名称
     */
    public static boolean receiveSpecialPrize(String sceneType, String rewardName) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.receiveSpecialPrize(sceneType));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                int energy = data.getInt("modifyCount");
                if (energy > 0) {
                    Log.other("悦动健康🧾领取奖励[" + rewardName + "]#获得[" + energy + "g健康能量]");
                    Log.addReward("健康能量g", energy);
                }
                return true;
            }
        } catch (Exception e) {
            Log.err(TAG, "receiveSpecialPrize err:", e);
        }
        return false;
    }

    /**
     * 签到
     *
     * @return 是否签到成功
     */
    public static boolean signIn() {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.takeSign());
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                int continuousDay = data.getJSONObject("continuousSignInfo").getInt("continuitySignedDayCount");
                int reward = data.getJSONObject("continuousDoSignInVO").getInt("rewardAmount");
                Log.other("悦动健康🧾连续签到[第" + continuousDay + "天]#获得[" + reward + "g健康能量]");
                Log.addReward("健康能量g", reward);
                return true;
            }
        } catch (Exception e) {
            Log.err(TAG, "takeSign err:", e);
        }
        return false;
    }

    /**
     * 领取任务奖励
     *
     * @param task 任务JSON对象
     * @return 是否领取成功
     */
    public static boolean receiveTaskReward(JSONObject task) {
        try {
            task.put("scene", "MED_TASK_HALL").put("source", "jkdprizesign");
            String arg = "[" + task.toString() + "]";
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.neverlandtaskReceive(arg));

            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                String taskName = task.getString("title");
                JSONObject data = jsonResult.getJSONObject("data");
                JSONArray rewards = data.optJSONArray("userItems");
                if (rewards == null) {
                    return false;
                }
                ArrayList<String> rewardList = parseRewards(rewards);
                Log.other("悦动健康🧾领取奖励[" + taskName + "]#获得" + rewardList);
                return true;
            }
        } catch (Exception e) {
            Log.err(TAG, "taskReceive err:", e);
        }
        return false;
    }

    /**
     * 完成任务
     *
     * @param task 任务JSON对象
     * @return 是否完成成功
     */
    public static boolean completeTask(JSONObject task) {
        try {
            task.put("scene", "MED_TASK_HALL");
            String arg = "[" + task.toString() + "]";
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.neverlandtaskSend(arg));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                String taskName = task.getString("title");
                Log.other("悦动健康🧾完成任务[" + taskName + "]");
                TimeUtil.sleep(1000);
                return true;
            }
        } catch (Exception e) {
            Log.err(TAG, "taskSend err:", e);
        }
        return false;
    }

    /**
     * 能量泵前进
     *
     * @param branchId 分支ID
     * @param mapId    地图ID
     * @param mapName  地图名称
     * @return 是否继续前进
     */
    public static boolean walkGrid(String branchId, String mapId, String mapName) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.neverlandwalkGrid(branchId, mapId));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                neverlandPumpOk++;
                JSONObject data = jsonResult.getJSONObject("data");
                JSONArray mapAwards = data.optJSONArray("mapAwards");
                int step = mapAwards == null || mapAwards.length() == 0
                        ? 0 : mapAwards.optJSONObject(0).optInt("step", 0);
                int leftCount = data.optInt("leftCount", 0);
                Log.i("悦动健康🧾能量泵[" + mapName + "]#前进[" + step + "步]");

                JSONArray rewards = data.optJSONArray("userItems");
                ArrayList<String> rewardList = rewards == null ? new ArrayList<>() : parseRewards(rewards);
                if (!rewardList.isEmpty()) {
                    Log.other("悦动健康🧾能量泵[" + mapName + "]#获得" + rewardList);
                }

                JSONObject starData = data.optJSONObject("starData");
                int currentStar = starData == null ? 0 : starData.optInt("curr", 0);
                int totalStar = starData == null ? 0 : starData.optInt("count", 0);
                return leftCount >= 5 && currentStar < totalStar;
            }
            neverlandPumpFailed = true;
        } catch (Exception e) {
            neverlandPumpFailed = true;
            Log.err(TAG, "walkGrid err:", e);
        }
        return false;
    }

    public static int build(String branchId, String mapId, String mapName, int multiNum) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.build(branchId, mapId, multiNum));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                neverlandPumpOk++;
                // 建造消耗健康能量（日志口径 multiNum*5g），记花费不混收益
                Log.addSpending("健康能量g", multiNum * 5L);
                JSONObject data = jsonResult.getJSONObject("data");
                JSONObject endStageInfo = data.getJSONObject("endStageInfo");
                int buildingEnergyFinal = endStageInfo.optInt("buildingEnergyFinal");
                String buildingId = endStageInfo.optString("buildingId");
                int endbuildingEnergyProcess = endStageInfo.optInt("buildingEnergyProcess");
                Log.i("悦动健康🧾能量泵[" + mapName + "]建造[" + buildingId + "]进度(" + endbuildingEnergyProcess + "/" + buildingEnergyFinal + ")#消耗" + multiNum * 5 + "g能量");
                JSONArray rewards = data.getJSONArray("rewards");
                ArrayList<String> rewardList = parseRewards(rewards);
                if (!rewardList.isEmpty()) {
                    Log.other("悦动健康🧾能量泵[" + mapName + "]#获得" + rewardList);
                }
                return buildingEnergyFinal - endbuildingEnergyProcess;
            }
            neverlandPumpFailed = true;
        } catch (Exception e) {
            neverlandPumpFailed = true;
            Log.err(TAG, "build err:", e);
        }
        return 0;
    }

    /**
     * 领取浏览任务奖励
     *
     * @param task 任务JSON对象
     * @return 是否领取成功
     */
    public static boolean receiveBrowseReward(JSONObject task) {
        if (!task.has("encryptValue") || !task.has("energyNum")) {
            return false;
        }

        try {
            task.put("type", "LIGHT_FEEDS_TASK");
            String arg = "[" + task.toString() + "]";
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.neverlandenergyReceive(arg));

            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                JSONArray prizes = data.getJSONArray("prizes");
                int totalEnergy = 0;
                for (int i = 0; i < prizes.length(); i++) {
                    totalEnergy += prizes.getJSONObject(i).getInt("prizeCount");
                }

                String taskName = task.optString("title", "浏览商品15s得健康能量");
                Log.other("悦动健康🧾完成任务[" + taskName + "]#获得[" + totalEnergy + "g健康能量]");
                Log.addReward("健康能量g", totalEnergy);
                return true;
            }
        } catch (Exception e) {
            Log.err(TAG, "energyReceive err:", e);
        }
        return false;
    }

    /**
     * 领取离线奖励
     */
    public static void receiveOfflineReward() {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.offlineAward());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("健康岛离线奖励", false);
                return;
            }
            JSONObject data = jsonResult.getJSONObject("data");
            JSONArray rewards = data.optJSONArray("userItems");
            ArrayList<String> rewardList = rewards == null ? new ArrayList<>() : parseRewards(rewards);
            if (!rewardList.isEmpty()) {
                Log.other("悦动健康🧾领取奖励[离线奖励]#获得" + rewardList);
                Log.reportTask("健康岛离线奖励", true);
            } else {
                Log.reportTask("健康岛离线奖励", Log.Bucket.SKIPPED);
            }
        } catch (Exception e) {
            Log.err(TAG, "offlineAward err:", e);
        }
    }

    /**
     * 解析奖励列表
     *
     * @param rewards 奖励JSON数组
     * @return 格式化后的奖励列表
     */
    public static ArrayList<String> parseRewards(JSONArray rewards) {
        ArrayList<String> rewardList = new ArrayList<>();
        try {
            for (int i = 0; i < rewards.length(); i++) {
                JSONObject reward = rewards.getJSONObject(i);
                int count = reward.optInt("modifyCount");
                if (count <= 0) {
                    continue;
                }

                String unit = "H1".equals(reward.optString("itemId")) ? "g" : "";
                String name = reward.optString("name", "");
                if (name.isEmpty()) continue;
                rewardList.add(count + unit + name);
                // 本方法的调用方都在服务端成功回包之后（领奖/能量泵/建造/离线），
                // modifyCount 就是确认到账量；按奖励名带单位分币种（健康能量g 与别处同名）
                Log.addReward(name + unit, count);
            }
        } catch (Exception e) {
            Log.err(TAG, "parseRewards err:", e);
        }
        return rewardList;
    }

    /**
     * 领取气泡任务奖励
     *
     * @param recordId   记录ID
     * @param rewardName 奖励名称
     */
    public static boolean receiveBubbleReward(String recordId, String rewardName) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.neverlandpickBubbleTaskEnergy(recordId));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                String energy = data.getString("changeAmount");
                Log.other("悦动健康🧾领取奖励[" + rewardName + "]#获得[" + energy + "g健康能量]");
                Log.addReward("健康能量g", parseAmount(energy));
                return true;
            }
        } catch (Exception e) {
            Log.err(TAG, "pickBubbleTaskEnergy err:", e);
        }
        return false;
    }

    /**
     * 查询基础信息并处理相关任务
     */
    public void queryBaseInfoAndProcess() {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryBaseinfo());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("健康岛首页查询", false);
                return;
            }
            JSONObject data = jsonResult.getJSONObject("data");
            // 处理离线奖励
            if (data.getJSONArray("offlineAwards").length() > 0) {
                receiveOfflineReward();
            }
            if (WALK_GRID.getValue()) {
                // 能量泵本轮进过判断：走没走、成没成都由 neverlandrun 收尾定论
                neverlandPumpSeen = true;
            }

            // 处理普通岛能量泵任务
            if (!data.optBoolean("newGame") && WALK_GRID.getValue()) {
                String branchId = data.getString("branchId");
                String mapId = data.getString("mapId");
                String mapName = data.getString("mapName");
                int walkGridcount = 0;
                if (canWalkGrid(branchId, mapId) && queryUserEnergy() >= 5 && queryUserEnergy() >= WALK_GRID_LIMIT.getValue()) {
                    while (walkGrid(branchId, mapId, mapName)) {
                        TimeUtil.sleep(2000);
                        if (WALK_GRID_MAX.getValue() == 0) {
                            continue;
                        }
                        walkGridcount++;
                        if (walkGridcount >= WALK_GRID_MAX.getValue() || queryUserEnergy() < 5 || queryUserEnergy() <= WALK_GRID_LIMIT.getValue()) {
                            break;
                        }
                    }
                }
            }
            // 处理活动岛能量泵任务
            if (data.optBoolean("newGame") && WALK_GRID.getValue()) {
                String branchId = data.getString("branchId");
                String mapId = data.getString("mapId");
                String mapName = data.getString("mapName");
                int buildcount = 0;
                if (canBuild(mapId) && queryUserEnergy() >= 5 && queryUserEnergy() >= WALK_GRID_LIMIT.getValue()) {
                    int remainBuildingEnergyProcess = build(branchId, mapId, mapName, 1);
                    buildcount++;
                    if (buildcount >= WALK_GRID_MAX.getValue() && WALK_GRID_MAX.getValue() != 0) {
                        return;
                    }
                    while (remainBuildingEnergyProcess > 0 && canBuild(mapId)) {
                        TimeUtil.sleep(2000);
                        if (remainBuildingEnergyProcess >= 50 && ((WALK_GRID_MAX.getValue() - buildcount) >= 10 || WALK_GRID_MAX.getValue() == 0) && queryUserEnergy() >= 50) {
                            remainBuildingEnergyProcess = build(branchId, mapId, mapName, 10);
                            buildcount = buildcount + 10;
                        } else if (remainBuildingEnergyProcess >= 25 && ((WALK_GRID_MAX.getValue() - buildcount) >= 5 || WALK_GRID_MAX.getValue() == 0) && queryUserEnergy() >= 25) {
                            remainBuildingEnergyProcess = build(branchId, mapId, mapName, 5);
                            buildcount = buildcount + 5;
                        } else {
                            remainBuildingEnergyProcess = build(branchId, mapId, mapName, 1);
                            buildcount++;
                        }
                        if (WALK_GRID_MAX.getValue() == 0) {
                            continue;
                        }
                        if (buildcount >= WALK_GRID_MAX.getValue() || queryUserEnergy() < 5 || queryUserEnergy() <= WALK_GRID_LIMIT.getValue()) {
                            break;
                        }
                    }
                }
            }
            if (awardspecialActivityReceive.getValue()) {
                //领取活动岛奖励
                if (!data.optBoolean("newGame")) {
                    Log.reportTask("活动岛奖励", Log.Bucket.SKIPPED);
                } else {
                    String branchId = data.getString("branchId");
                    String mapId = data.getString("mapId");
                    String mapName = data.getString("mapName");
                    jsonResult = new JSONObject(AntSportsRpcCall.queryMapDetail(mapId));
                    if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                        Log.reportTask("活动岛奖励查询", false);
                    } else {
                        JSONObject dataMapDetail = jsonResult.getJSONObject("data");
                        JSONObject baseMapInfo = dataMapDetail.getJSONObject("baseMapInfo");
                        boolean any = false;
                        if (baseMapInfo.getInt("currentPercent") == 100 && baseMapInfo.optString("status").equals("FINISH_NOT_REWARD")) {
                            JSONArray rewards = baseMapInfo.getJSONArray("rewards");
                            for (int i = 0; i < rewards.length(); i++) {
                                JSONObject reward = rewards.getJSONObject(i);
                                if (reward.optString("prizeStatus").equals("待领取")) {
                                    any = true;
                                    String itemId = reward.optString("itemId");
                                    JSONObject mapChooseRewardjo = new JSONObject(AntSportsRpcCall.mapChooseReward(branchId, mapId, itemId));
                                    if (MessageUtil.checkSuccess(TAG, mapChooseRewardjo)) {
                                        data = mapChooseRewardjo.getJSONObject("data");
                                        JSONObject specialActivityReceiveResult = data.getJSONObject("specialActivityReceiveResult");
                                        JSONArray prizes = specialActivityReceiveResult.getJSONArray("prizes");
                                        JSONObject prize = prizes.getJSONObject(0);
                                        String subTitle = prize.optString("subTitle");
                                        String title = prize.optString("title");
                                        // 奖品只有标题文案、没有结构化数量，只记任务不猜收益
                                        Log.other("悦动健康🧾领取奖励[" + subTitle + "]#获得[" + title + "]");
                                        Log.reportTask("活动岛奖励::" + itemId, true);
                                    } else {
                                        Log.reportTask("活动岛奖励::" + itemId, false);
                                    }
                                }
                            }
                        }
                        if (!any) {
                            // 岛还没建满，或满了但没有待领取的
                            Log.reportTask("活动岛奖励", Log.Bucket.SKIPPED);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.err(TAG, "queryBaseInfo err:", e);
        }
    }

    /**
     * 查询气泡任务并处理
     */
    public static void queryAndProcessBubbleTasks() {
        queryAndProcessBubbleTasks(0);
    }

    /**
     * @param attempt 已自递归的次数：服务端回「操作成功」但状态不前进时原实现会无限加深调用栈
     */
    private static void queryAndProcessBubbleTasks(int attempt) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryBubbleTask());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("健康岛气泡查询", false);
                return;
            }
            JSONObject data = jsonResult.getJSONObject("data");
            JSONArray tasks = data.getJSONArray("bubbleTaskVOS");
            boolean needRetry = false;
            boolean any = false;

            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.getJSONObject(i);
                if (!task.has("bubbleTaskStatus")) {
                    continue;
                }
                String title = task.getString("title");
                String bubbleTaskStatus = task.getString("bubbleTaskStatus");

                if (bubbleTaskStatus.equals("INIT")) {
                    // 原逻辑每轮只处理第一个可做的气泡就 break，只加计数不动这个节奏
                    if ("AD_BALL".equals(task.getString("taskId"))) {
                        any = true;
                        task.put("lightTaskId", "adBubble");
                        boolean ok = receiveBrowseReward(task);
                        Log.reportTask("健康岛气泡::AD_BALL", ok);
                        if (ok) {
                            TimeUtil.sleep(1000);
                            needRetry = true;
                        }
                    } else if ("STRATEGY_BALL".equals(task.getString("taskId"))) {
                        any = true;
                        Log.reportTask("健康岛气泡::STRATEGY_BALL",
                                receiveSpecialPrize(task.getString("taskId") + "_ACTIVITY", title));
                    } else if ("SIGN_BALL".equals(task.getString("taskId"))) {
                        any = true;
                        Log.reportTask("健康岛签到", signIn());
                    }
                    break;
                }
                if (bubbleTaskStatus.equals("TO_RECEIVE")) {
                    any = true;
                    // 已完成任务，领取奖励
                    String recordId = task.getString("medEnergyBallInfoRecordId");
                    Log.reportTask("健康岛气泡::" + recordId, receiveBubbleReward(recordId, title));
                    break;
                }
            }
            if (!any && attempt == 0) {
                Log.reportTask("健康岛气泡", Log.Bucket.SKIPPED);
            }
            // 如果有任务触发了状态变更，重试一次
            if (needRetry) {
                if (attempt >= MAX_SELF_RETRY) {
                    Log.i(TAG, "气泡任务重试达到上限，本轮停止");
                    return;
                }
                queryAndProcessBubbleTasks(attempt + 1);
            }
        } catch (Exception e) {
            Log.err(TAG, "queryBubbleTask err:", e);
        }
    }

    /**
     * 检查是否可进行能量泵前进
     *
     * @param branchId 分支ID
     * @param mapId    地图ID
     * @return 是否可前进
     */
    public static boolean canWalkGrid(String branchId, String mapId) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryMapInfo(branchId, mapId));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                JSONObject starData = data.getJSONObject("starData");
                return data.getBoolean("canWalk") && starData.getInt("curr") < starData.getInt("count");
            }
        } catch (Exception e) {
            Log.err(TAG, "canWalkGrid err:", e);
        }
        return false;
    }

    public static boolean canBuild(String mapId) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryMapDetail(mapId));
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                JSONObject baseMapInfo = data.getJSONObject("baseMapInfo");
                return baseMapInfo.getBoolean("newIsLandFlg") && baseMapInfo.getInt("currentPercent") < 100;
            }
        } catch (Exception e) {
            Log.err(TAG, "canBuild err:", e);
        }
        return false;
    }

    /**
     * 处理签到逻辑
     */
    public static void processSignIn() {
        if (Status.hasFlagToday("NeverLand::SIGN")) {
            Log.reportTask("健康岛签到", Log.Bucket.SKIPPED);
            return;
        }

        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.querySign());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("健康岛签到查询", false);
                return;
            }

            JSONObject data = jsonResult.getJSONObject("data");
            if (!data.has("days")) {
                Log.reportTask("健康岛签到查询", false);
                return;
            }

            boolean tried = false;
            JSONArray days = data.getJSONArray("days");
            for (int i = 0; i < days.length(); i++) {
                JSONObject day = days.getJSONObject(i);
                if (day.optBoolean("current") && !day.optBoolean("signIn")) {
                    tried = true;
                    if (signIn()) {
                        Status.flagToday("NeverLand::SIGN");
                        Log.reportTask("健康岛签到", true);
                        return;
                    }
                }
            }

            // 检查连续签到状态（请求顺序与原来一致：服务端说今日已签就不再调签到）
            if (data.has("continuousSignInfo")) {
                JSONObject continuousInfo = data.getJSONObject("continuousSignInfo");
                if (continuousInfo.optBoolean("signedToday")) {
                    Status.flagToday("NeverLand::SIGN");
                    Log.reportTask("健康岛签到", Log.Bucket.SKIPPED);
                    return;
                }
                tried = true;
                if (signIn()) {
                    Status.flagToday("NeverLand::SIGN");
                    Log.reportTask("健康岛签到", true);
                    return;
                }
            }
            // 试过没成是失败；列表里今天本就签着、没得签是跳过
            Log.reportTask("健康岛签到", tried ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
        } catch (Exception e) {
            Log.err(TAG, "processSignIn err:", e);
        }
    }

    /**
     * 处理任务中心任务
     */
    public static void processTaskCenter() {
        processTaskCenter(0);
    }

    /** @param attempt 已自递归的次数，见 {@link #MAX_SELF_RETRY} */
    private static void processTaskCenter(int attempt) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryTaskCenter());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("健康岛任务中心查询", false);
                return;
            }

            JSONObject data = jsonResult.getJSONObject("data");
            JSONArray tasks = data.getJSONArray("taskCenterTaskVOS");
            boolean needRetry = false;
            boolean any = false;

            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.getJSONObject(i);
                String status = task.getString("taskStatus");
                // 完成与领奖同键：本轮做完又领奖还是一个任务
                String taskKey = "健康岛任务::" + task.optString("taskId", task.optString("title", String.valueOf(i)));

                if ("SIGNUP_COMPLETE".equals(status)) {
                    String taskType = task.getString("taskType");
                    if ("LIGHT_TASK".equals(taskType)) {
                        if (task.has("logExtMap")) {
                            JSONObject logExtMap = task.getJSONObject("logExtMap");
                            //if (TaskHelper.checkTaskCompleted(logExtMap.getString("taskType"), logExtMap.getString("bizId"))) {
                            //
                            //    needRetry = true;
                            //}
                        }
                        // 轻任务的完成逻辑一直是注释状态：做不了，记跳过不假报
                        any = true;
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    } else if ("PROMOKERNEL_TASK".equals(taskType)) {
                        any = true;
                        boolean ok = completeTask(task);
                        Log.reportTask(taskKey, ok);
                        if (ok) {
                            task.put("taskStatus", "TO_RECEIVE");
                            TimeUtil.sleep(2000);
                            needRetry = true;
                        }
                    }
                } else if ("TO_RECEIVE".equals(status)) {
                    any = true;
                    boolean ok = receiveTaskReward(task);
                    Log.reportTask(taskKey, ok);
                    if (ok) {
                        TimeUtil.sleep(1000);
                        needRetry = true;
                    }
                }
            }
            if (!any && attempt == 0) {
                Log.reportTask("健康岛任务中心", Log.Bucket.SKIPPED);
            }

            if (needRetry) {
                if (attempt >= MAX_SELF_RETRY) {
                    Log.i(TAG, "任务中心重试达到上限，本轮停止");
                    return;
                }
                processTaskCenter(attempt + 1);
            }
        } catch (Exception e) {
            Log.err(TAG, "processTaskCenter err:", e);
        }
    }

    /**
     * 处理浏览任务
     */
    public static void processBrowseTasks() {
        processBrowseTasks(0);
    }

    /** @param attempt 已自递归的次数，见 {@link #MAX_SELF_RETRY} */
    private static void processBrowseTasks(int attempt) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryTaskInfo());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("健康岛浏览任务查询", false);
                return;
            }

            JSONObject data = jsonResult.getJSONObject("data");
            JSONArray tasks = data.optJSONArray("taskInfos");
            if (tasks == null || tasks.length() == 0) {
                if (attempt == 0) {
                    Log.reportTask("健康岛浏览任务", Log.Bucket.SKIPPED);
                }
                return;
            }
            boolean hasNewTask = false;

            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.getJSONObject(i);
                String taskName = task.optString("title", "浏览商品15s得健康能量");
                long viewMillis = TimeUnit.SECONDS.toMillis(task.getInt("viewSec"));
                // 行为伪造：真人要"看够 viewSec 秒"，这里按服务端给的时长等待后领奖（服务端只认客户端等待）。
                // 交给 TaskAttemptPolicy 管：同一天同一任务只伪造一次，失败不再每轮白等 15 秒
                Outcome outcome = TaskAttemptPolicy.handle("sports::browse::" + taskName, taskName, null,
                        () -> {
                            TimeUtil.sleep(viewMillis);
                            return receiveBrowseReward(task) ? Outcome.DONE : Outcome.UNABLE;
                        },
                        Log::other, new TaskAttemptPolicy.Site("AntSportsTaskList", "运动任务", taskName, "",
                                (k) -> probeBrowseStatus(taskName)));
                if (outcome == Outcome.DONE) {
                    hasNewTask = true;
                }
            }

            if (hasNewTask) {
                if (attempt >= MAX_SELF_RETRY) {
                    Log.i(TAG, "浏览任务重试达到上限，本轮停止");
                    return;
                }
                processBrowseTasks(attempt + 1);
            }
        } catch (Exception e) {
            Log.err(TAG, "processBrowseTasks err:", e);
        }
    }

    /**
     * 查询用户能量值
     *
     * @return 能量值
     */
    public static int queryUserEnergy() {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryUserAccount());
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                return Integer.parseInt(data.getString("balance"));
            }
        } catch (Exception e) {
            Log.err(TAG, "queryUserEnergy err:", e);
        }
        return 0;
    }

    public void neverlandrun() {
        neverlandPumpSeen = false;
        neverlandPumpOk = 0;
        neverlandPumpFailed = false;
        try {
            // 处理签到
            if (QUERY_SIGN.getValue()) {
                processSignIn();
            }
            // 处理任务中心
            if (QUERY_TASK_CENTER.getValue()) {
                processTaskCenter();
            }
            // 处理浏览任务
            processBrowseTasks();
            // 处理气泡任务
            if (QUERY_BUBBLE_TASK.getValue()) {
                queryAndProcessBubbleTasks();
            }
            // 处理基础信息相关任务
            queryBaseInfoAndProcess();
            // 自动切岛
            if (MapListSwitch.getValue()) {
                queryMapListSwitch();
            }
            // 红包碎片兑换（F 原样：只换即将到期碎片、指定礼品、每日一次）
            if (neverlandExchangeEnable.getValue()) {
                exchangeExpiringPieces();
            }
        } catch (Exception e) {
            Log.err(TAG, "run err:", e);
        } finally {
            // 能量泵/建造是循环（切岛后还会再跑一遍首页），收尾一次定论：
            // 动过算成功；一次没动分清是接口被拒，还是能量不够/岛已满的正常跳过
            if (neverlandPumpSeen) {
                if (neverlandPumpOk > 0) {
                    Log.reportTask("健康岛能量泵", true);
                    if (neverlandPumpFailed) {
                        Log.reportTask("健康岛能量泵上报", false);
                    }
                } else if (neverlandPumpFailed) {
                    Log.reportTask("健康岛能量泵", false);
                } else {
                    Log.reportTask("健康岛能量泵", Log.Bucket.SKIPPED);
                }
            }
        }
    }

    /**
     * 健康岛红包碎片兑换：原样移植 Sesame-F HealthIslandRewards（2026-12-12）。
     * 适配：IsolatedRewardTask.Run.query -> AntSportsRpcCall 直调解析；
     * onceToday -> Status.hasFlagToday/flagToday，仅兑换成功后置位；
     * 日志文案照 F 原文（前缀改健康岛红包碎片兑换）。
     * 注：F 原逻辑兑换开关关或未填礼品ID时仍拉目录报条目数；此处入口已由
     * neverlandExchangePieces 把关，未填 ID 时保留该日志便于用户看目录规模。
     */
    private void exchangeExpiringPieces() {
        try {
            // 查询间隔节流（F 基类 intervalHours）：距上次查询不足间隔时本轮不查
            int nowMinutes = (int) (System.currentTimeMillis() / 60000L);
            int lastMinutes = Status.getIntFlagToday("neverlandExchangeLastQueryMinutes");
            if (lastMinutes > 0 && nowMinutes - lastMinutes < neverlandExchangeIntervalHours.getValue() * 60) {
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            Status.setIntFlagToday("neverlandExchangeLastQueryMinutes", nowMinutes);
            JSONObject data = new JSONObject(AntSportsRpcCall.neverlandQueryExchangeModule()).optJSONObject("data");
            JSONObject mediumModule = data == null ? null : data.optJSONObject("mediumModule");
            JSONObject exchangePrizeModule = data == null ? null : data.optJSONObject("exchangePrizeModule");
            if (mediumModule == null || exchangePrizeModule == null) {
                Log.record("健康岛红包碎片兑换：未返回完整兑换信息");
                Log.reportTask("红包碎片兑换查询", false);
                return;
            }
            String expiringAmount = mediumModule.optString("expiringAmount", "");
            if (!expiringAmount.matches("[0-9]{1,9}")) {
                Log.record("健康岛红包碎片兑换：到期碎片数量格式不明确");
                Log.reportTask("红包碎片兑换查询", false);
                return;
            }
            long expiring = Long.parseLong(expiringAmount);
            JSONArray exchangePrizes = exchangePrizeModule.optJSONArray("exchangePrizes");
            if (exchangePrizes == null || exchangePrizes.length() > 100) {
                Log.record("健康岛红包碎片兑换：兑换目录格式不明确");
                Log.reportTask("红包碎片兑换查询", false);
                return;
            }
            if (expiring == 0) {
                Log.record("健康岛红包碎片兑换：没有即将到期的红包碎片");
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            String prizeId = neverlandExchangePrizeId.getValue();
            if (!neverlandExchangePieces.getValue() || prizeId == null || prizeId.isEmpty()) {
                Log.record("健康岛红包碎片兑换：有到期碎片，兑换未开启或尚未选择礼品；目录条目=" + exchangePrizes.length());
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            if (prizeId.length() > 128) {
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            JSONObject target = null;
            for (int i = 0; i < exchangePrizes.length(); i++) {
                JSONObject item = exchangePrizes.optJSONObject(i);
                if (item != null && prizeId.equals(item.optString("prizeId"))) {
                    if (target != null) {
                        Log.record("健康岛红包碎片兑换：礼品ID重复，停止本轮");
                        Log.reportTask("红包碎片兑换", false);
                        return;
                    }
                    target = item;
                }
            }
            if (target == null) {
                Log.record("健康岛红包碎片兑换：指定礼品不在当前目录");
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            String statusCode = target.optString("statusCode", "");
            String consumeAmount = target.optString("consumeMediumAmount", "");
            if (statusCode.isEmpty() || "POINT_NOT_ENOUGH".equals(statusCode) || !consumeAmount.matches("[0-9]{1,9}")) {
                Log.record("健康岛红包碎片兑换：礼品数量或状态不满足兑换条件");
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            long consume = Long.parseLong(consumeAmount);
            if (consume <= 0 || consume > expiring || consume > neverlandExchangeMaxPieces.getValue()) {
                Log.record("健康岛红包碎片兑换：兑换消耗超出到期碎片或配置上限");
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            String campId = exchangePrizeModule.optString("campId", "");
            if (campId.isEmpty() || campId.length() > 128) {
                Log.reportTask("红包碎片兑换查询", false);
                return;
            }
            if (Status.hasFlagToday("neverlandExchangePieces")) {
                Log.record("健康岛红包碎片兑换：今日已兑换过，跳过");
                Log.reportTask("红包碎片兑换", Log.Bucket.SKIPPED);
                return;
            }
            JSONObject result = new JSONObject(AntSportsRpcCall.neverlandDoMediumExchangePrize(prizeId, campId));
            if (!result.optBoolean("success")) {
                Log.record("健康岛红包碎片兑换：兑换接口未成功");
                Log.reportTask("红包碎片兑换", false);
                return;
            }
            Status.flagToday("neverlandExchangePieces");
            Log.record("健康岛红包碎片兑换：兑换接口返回成功，请核对官方奖励记录");
            Log.reportTask("红包碎片兑换", true);
            // 碎片是花出去的，记花费；礼品本身没有结构化面额，不猜收益
            Log.addSpending("红包碎片", consume);
        } catch (Exception e) {
            Log.err(TAG, "exchangeExpiringPieces err:", e);
        }
    }

    private void queryMapListSwitch() {
        try {
            //获取当前岛名字
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryBaseinfo());
            if (!MessageUtil.checkSuccess(TAG, jsonResult)) {
                Log.reportTask("自动切岛查询", false);
                return;
            }
            JSONObject thisdata = jsonResult.getJSONObject("data");
            String thismapName = thisdata.optString("mapName");

            //获取岛地图
            JSONObject jsonLandMap = new JSONObject(AntSportsRpcCall.queryMapList());
            if (!MessageUtil.checkSuccess(TAG, jsonLandMap)) {
                Log.reportTask("自动切岛查询", false);
            } else {
                JSONObject data = jsonLandMap.getJSONObject("data");

                JSONArray mapList = data.getJSONArray("mapList");
                boolean needSwitch = false;

                for (int i = 0; i < mapList.length(); i++) {
                    JSONObject map = mapList.getJSONObject(i);
                    String mapName = map.getString("mapName");
                    String status = map.getString("status");

                    if (mapName.equals(thismapName) && status.contains("FINISH")) {
                        needSwitch = true;
                    }
                }
                if (!needSwitch) {
                    Log.reportTask("自动切岛", Log.Bucket.SKIPPED);
                } else {
                    boolean switched = false;
                    for (int i = 0; i < mapList.length(); i++) {
                        JSONObject map = mapList.getJSONObject(i);
                        String mapName = map.getString("mapName");
                        String mapId = map.getString("mapId");
                        String status = map.getString("status");
                        String branchId = map.getString("branchId");
                        //boolean newIsLandFlg = map.optBoolean("newIsLandFlg");

                        if (!mapName.equals(thismapName)) {
                            //if (!status.contains("FINISH") && !newIsLandFlg) {
                            if (!status.contains("FINISH")) {
                                JSONObject jo = new JSONObject(AntSportsRpcCall.mapChooseFree(branchId, mapId));
                                if (MessageUtil.checkSuccess(TAG, jo)) {
                                    Log.i("悦动健康🧾切换到[" + mapName + "](" + mapId + ")");
                                    switched = true;
                                    break;
                                }
                            }
                        }
                    }
                    // 当前岛已满却没切成（没可选岛或切换被拒）是失败，不是跳过
                    Log.reportTask("自动切岛", switched);
                    queryBaseInfoAndProcess();
                }

            }
        } catch (Exception e) {
            Log.err(TAG, "queryMapListSwitch err:", e);
        }
    }

    /**
     * 检查权限
     *
     * @return 是否有权限
     */
    private boolean checkAuth() {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.checkAuth());
            if (MessageUtil.checkSuccess(TAG, jsonResult)) {
                return jsonResult.getJSONObject("resultObj").optBoolean("authStatus");
            }
        } catch (Exception e) {
            Log.err(TAG, "checkAuth err:", e);
        }
        return false;
    }

    // 任务状态枚举
    public enum neverlandTaskStatus {
        TODO, FINISHED, EXPIRED, DISABLED
    }

    // 能量策略枚举
    public interface EnergyStrategy {
        int NONE = 0;
        int CONSERVE = 1;
        int MAXIMIZE = 2;
        String[] nickNames = {"不操作", "保守策略", "最大化收益"};
    }

    // 任务选项接口
    public interface NeverLandOption {
    }

    public enum PathCompleteStatus {
        NOT_JOIN, JOIN, NOT_COMPLETED, COMPLETED, INTERRUPT;
    }

    public enum TaskStatus {
        WAIT_COMPLETE, WAIT_RECEIVE, HAS_RECEIVED;
    }


    public interface WalkPathTheme {
        int DA_MEI_ZHONG_GUO = 0;
        int GONG_YI_YI_XIAO_BU = 1;
        int DENG_DING_ZHI_MA_SHAN = 2;
        int WEI_C_DA_TIAO_ZHAN = 3;
        int LONG_NIAN_QI_FU = 4;
        int SHOU_HU_TI_YU_MENG = 5;

        String[] nickNames = {"大美中国", "公益一小步", "登顶芝麻山", "维C大挑战", "龙年祈福", "守护体育梦"};
        String[] walkPathThemeIds = {"M202308082226", "M202401042147", "V202405271625", "202404221422", "WF202312050200", "V202409061650"};
    }

    public interface DonateCharityCoinType {

        int ZERO = 0;
        int ONE = 1;
        int ALL = 2;

        String[] nickNames = {"不捐赠", "捐赠一个项目", "捐赠所有项目"};
    }

    public interface TradeMemberType {

        int NONE = 0;
        int TRADE = 1;
        int NOT_TRADE = 2;

        String[] nickNames = {"不抢购", "抢购已选好友", "抢购未选好友"};
    }

    public interface TrainItemType {

        int NONE = 0;
        int BALLET = 1;
        int SANDBAG = 2;
        int BARBELL = 3;
        int YANGKO = 4;
        int SKATE = 5;
        int MUD = 6;

        String[] nickNames = {"不训练", "跳芭蕾", "打沙包", "举杠铃", "扭秧歌", "玩滑板", "踩泥坑"};
        String[] itemTypes = {"", "ballet", "sandbag", "barbell", "yangko", "skate", "mud"};
    }
}
