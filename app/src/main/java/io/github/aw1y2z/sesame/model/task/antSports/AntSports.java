package io.github.aw1y2z.sesame.model.task.antSports;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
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
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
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
import io.github.aw1y2z.sesame.util.TaskCancelledException;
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
    private static boolean neverlandPumpSeen;
    private static int neverlandPumpOk;
    private static boolean neverlandPumpFailed;

    // 日志合规聚合计数（2026-12-22）：同类循环逐个明细只进运行，收尾合并一次定论，
    // 不按气泡/好友/房间/宝箱拆计数键；查询/辅助失败并进主任务的失败明细。
    private String walkFailDetail;
    private boolean tiyuAnyTodo;
    private boolean tiyuRightsAny;
    private boolean tiyuQueryFailed;
    private String tiyuQueryFailDetail;
    private boolean tiyuBoxSeen;
    private int tiyuBoxOk;
    private int tiyuBoxFail;
    private int clubBubbleOk;
    private int clubBubbleFail;
    private int clubTrainOk;
    private int clubTrainFail;
    private int clubTrainSkip;
    private int clubBuyOk;
    private int clubBuyFail;
    private int clubBuySkip;
    private String clubQueryFailDetail;
    private boolean clubVerdictsEmitted;
    private boolean clubTrainNone;
    private static int neverlandBubbleOk;
    private static int neverlandBubbleFail;

    /** 异常定论：轮次被打断记中断，其余出一条带面包屑的失败最终行（堆栈由 Log.err 进异常）。 */
    private static void reportException(String key, Throwable t) {
        reportException(key, key, t);
    }

    private static void reportException(String key, String display, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            SportsLog.task(key, display, Log.Bucket.FAILED,
                    "异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
    }

    /** 内部任务失败定论：专项一行最终结果 + 长诊断；预期业务失败不进异常。 */
    private static void fail(String key, String display, String stage, String api,
                             JSONObject jo, String decision, String params) {
        SportsLog.fail(key, display, stage, api, jo, decision,
                SportsLog.expectedBusiness(jo), params);
    }

    /**
     * 中间步失败：最终行由调用方聚合后出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = SportsLog.messageOf(jo);
        if (SportsLog.expectedBusiness(jo)) {
            SportsLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            SportsLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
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
        // 执行列表标注（计划表 2026-12-22 运动行）：✓行走路线/文体中心/运动任务/
        // 收运动币/健康岛签到/做任务/领能量球/自动切岛/领活动奖励（日常浏览无开关
        // 字段，走 extraExecUnits 新 key），强制绕开关（健康岛含父开关 neverLand）
        // 与签到币/健康岛签到已签标记；△同步步数/行走捐（整数参数即开关：步数/
        // 最小捐步步数大于 0 才跑）/抢好友训练（Choice 动作，从抢好友拆出）/健康岛
        // 能量泵，开关与参数强制都不绕；✗抢好友抢购/健康岛红包碎片兑换不进列表，
        // 弹窗轮任何选择都不触发。club/neverLand 父开关本身不标注：标了会进列表，
        // 且标 △ 会让 switchOn 永不绕、✓子项绕不了父开关；训练 △ 不绕父开关由
        // 分发处读 club.isRawOn() 保证。主题/名单/次数/时间等参数字段不标注。
        // 捐运动币/兑双击卡字段已注释停用（已死不列），相关方法无活调用方。
        modelFields.addField(walk = new BooleanModelField("walk", "行走路线 | 开启", false).execBypass().setDescription("行走路线"));
        // modelFields.addField(PathThemeMapList = new SelectModelField("PathThemeMapList", "行走路线 | 路线主题", new LinkedHashSet<>(), WalkPathThemeMapList::getList, "请选择要行走的主题，选择多条则随机走其中一个主题下的路线"));
        // 确保 nickNames 和 values 已初始化
        WalkPathThemeMapList.getList();
        modelFields.addField(PathThemeMapList = new ChoiceModelField("PathThemeMapList", "行走路线 | 路线主题", 0, WalkPathThemeMapList.nickNames).setDependsOn("walk"));
        modelFields.addField(walkMinimumCompleteCount = new BooleanModelField("walkMinimumCompleteCount", "全主题路线(选最少完成数) | 开启", false).setDependsOn("walk"));
        modelFields.addField(walkPaceMs = new IntegerModelField("walkPaceMs", "行走路线 | 每步间隔(毫秒)", 50, 50, 2000)
                .setDependsOn("walk")
                .setDescription("每上报 1 步等待的毫秒数：默认 50ms≈20 步/秒（22000 步约 18 分钟），调大更保守；不限速的步频会被风控 1009 拦截，1009 后连只读查询都不可用"));
        //modelFields.addField(walkCustomPathIdList = new SelectModelField("walkCustomPathIdList", "行走路线 | 自定义路线列表", new LinkedHashSet<>(), WalkPath::getThemeListFromRpc, "请选择要行走的路线，选择多条则随机走其中一条"));
        modelFields.addField(sportsTasks = new BooleanModelField("sportsTasks", "运动任务", false).execBypass().setDescription("运动任务"));
        modelFields.addField(AutoAntSportsTaskList = new BooleanModelField("AutoAntSportsTaskList", "运动任务 | 自动黑名单", true).setDependsOn("sportsTasks"));
        modelFields.addField(AntSportsTaskList = new SelectModelField("AntSportsTaskList", "运动任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntSportsTaskList::getList).setDependsOn("AutoAntSportsTaskList"));
        modelFields.addField(receiveCoinAsset = new BooleanModelField("receiveCoinAsset", "收运动币", false).execBypass().setDescription("收运动币"));
        //modelFields.addField(donateCharityCoinType = new ChoiceModelField("donateCharityCoinType", "捐运动币 | 方式", DonateCharityCoinType.ZERO, DonateCharityCoinType.nickNames));
        //modelFields.addField(donateCharityCoinAmount = new IntegerModelField("donateCharityCoinAmount", "捐运动币 | 数量" + "(每次)", 100));
        //modelFields.addField(coinExchangeDoubleCard = new BooleanModelField("coinExchangeDoubleCard", "运动币兑换限时能量双击卡", false));
        modelFields.addField(club = new BooleanModelField("club", "抢好友 | 开启", false));
        modelFields.addField(clubTrainItemType = new ChoiceModelField("clubTrainItemType", "抢好友 | 训练动作", TrainItemType.NONE, TrainItemType.nickNames).execRequireSwitch().setDependsOn("club"));
        modelFields.addField(clubTradeMemberType = new ChoiceModelField("clubTradeMemberType", "抢好友 | 抢购动作", TradeMemberType.NONE, TradeMemberType.nickNames).execNotListed().setDependsOn("club"));
        modelFields.addField(clubTradeMemberList = new SelectModelField("clubTradeMemberList", "抢好友 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("club"));
        modelFields.addField(tiyubiz = new BooleanModelField("tiyubiz", "文体中心", false).execBypass().setDescription("文体中心"));
        modelFields.addField(syncStepCount = new IntegerModelField("syncStepCount", "同步步数 | 自定义", 22000, 0, 78000).execRequireSwitch().setDescription("同步步数自定义"));
        modelFields.addField(earliestSyncStepTime = new IntegerModelField("earliestSyncStepTime", "同步步数 | 最早同步时间(24小时制)", 0, 0, 23));
        modelFields.addField(latestExchangeTime = new IntegerModelField("latestExchangeTime", "行走捐 | 最晚捐步时间(24小时制)", 22));
        modelFields.addField(minExchangeCount = new IntegerModelField("minExchangeCount", "行走捐 | 最小捐步步数", 10).execRequireSwitch().setDescription("行走捐最小捐步步数"));
        modelFields.addField(neverLand = new BooleanModelField("neverLand", "健康岛 | 开启", false));
        modelFields.addField(QUERY_SIGN = new BooleanModelField("QUERY_SIGN", "健康岛 | 每日签到", false).execBypass().setDescription("健康岛每日签到").setDependsOn("neverLand"));
        modelFields.addField(QUERY_TASK_CENTER = new BooleanModelField("QUERY_TASK_CENTER", "健康岛 | 做任务 加能量", false).execBypass().setDescription("健康岛做任务 加能量").setDependsOn("neverLand"));
        modelFields.addField(QUERY_BUBBLE_TASK = new BooleanModelField("QUERY_BUBBLE_TASK", "健康岛 | 领取能量球奖励", false).execBypass().setDescription("健康岛领取能量球奖励").setDependsOn("neverLand"));
        modelFields.addField(WALK_GRID = new BooleanModelField("WALK_GRID", "健康岛 | 能量泵", false).execRequireSwitch().setDescription("健康岛能量泵").setDependsOn("neverLand"));
        modelFields.addField(WALK_GRID_MAX = new IntegerModelField("WALK_GRID_MAX", "健康岛 | 单次执行能量泵最大次数(不限:0)", 5).setDependsOn("neverLand"));
        modelFields.addField(WALK_GRID_LIMIT = new IntegerModelField("WALK_GRID_LIMIT", "健康岛 | 使用能量泵剩余能量值(低于该值停止使用)", 10000).setDependsOn("neverLand"));
        modelFields.addField(MapListSwitch = new BooleanModelField("MapListSwitch", "健康岛 | 自动切岛", false).execBypass().setDescription("健康岛自动切岛").setDependsOn("neverLand"));
        modelFields.addField(awardspecialActivityReceive = new BooleanModelField("awardspecialActivityReceive", "健康岛 | 领取活动岛奖励", false).execBypass().setDescription("健康岛领取活动岛奖励").setDependsOn("neverLand"));
        modelFields.addField(neverlandExchangeEnable = new BooleanModelField("neverlandExchangeEnable", "健康岛 | 红包碎片兑换启用", false).execNotListed().setDependsOn("neverLand").setDescription("碎片兑换功能总开关；关着时不查询、不兑换。还需同时打开下面的「兑换即将到期的碎片」才会真正兑换"));
        modelFields.addField(neverlandExchangeIntervalHours = new IntegerModelField("neverlandExchangeIntervalHours", "健康岛 | 碎片兑换查询间隔(小时)", 6, 1, 24).setDependsOn("neverLand").setDescription("多久查一次到期碎片和可兑换礼品目录；查到可换且开关都开时才兑换，兑换每天最多一次"));
        modelFields.addField(neverlandExchangePieces = new BooleanModelField("neverlandExchangePieces", "健康岛 | 兑换即将到期的碎片", false).setDependsOn("neverLand").setDescription("只用即将过期的红包碎片兑换，不动未到期的碎片；没有到期碎片时不兑换"));
        modelFields.addField(neverlandExchangePrizeId = new StringModelField("neverlandExchangePrizeId", "健康岛 | 指定兑换礼品ID", "").setDependsOn("neverLand").setDescription("要兑换的礼品ID，需与官方兑换目录里的礼品ID一致；留空只查询不兑换，日志会报目录条目数"));
        modelFields.addField(neverlandExchangeMaxPieces = new IntegerModelField("neverlandExchangeMaxPieces", "健康岛 | 单次最多消耗碎片", 500, 1, 100000).setDependsOn("neverLand").setDescription("一次兑换最多消耗多少碎片；礼品所需碎片超过这个数或超过到期碎片数时不兑换"));
        return modelFields;
    }

    /**
     * ✓健康岛日常浏览：原实现无开关字段、健康岛开着每轮都跑，走
     * extraExecUnits 新 key；强制绕父开关 neverLand（分发处 switchOn）。
     */
    @Override
    protected List<ExecUnit> extraExecUnits() {
        return Arrays.asList(
                new ExecUnit("neverlandBrowse", "健康岛 | 日常浏览",
                        "浏览任务得健康能量；无独立开关，强制绕健康岛父开关",
                        ExecUnitType.FORCE_BYPASS));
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
            SportsLog.runtime("支付宝运动暂停：当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            int hour = Integer.parseInt(Log.getFormatTime().split(":")[0]);
            // 每个分发点加选择门控：弹窗轮只跑勾选的 unit，选一项不顺带其余已启用项
            // （含 ✗抢购/碎片兑换）；✓ 强制绕开关，△ 开关与参数强制不绕、选了没开
            // 记跳过说明。非弹窗轮 unitSelected 全真、照原开关跑，行为不变。
            // △同步步数：整数参数即开关（自定义步数大于 0），最早同步时间与当日
            // 已推送标记强制都不绕。readDailyStep hook 是常驻注入、不在本分发内，
            // 照原参数工作，不受选择门控。
            // 主动推送使用独立标记 sport::syncStepPush，失败/废弃都不再影响 readDailyStep hook
            boolean syncStepRun = unitSelected(syncStepCount) && syncStepCount.getValue() > 0
                    && !limitFlagToday("sport::syncStepPush")
                    && hour >= earliestSyncStepTime.getValue();
            if (popupRound() && unitSelected(syncStepCount) && !syncStepRun) {
                Log.configItemSkipped("同步步数", "syncStepCount",
                        syncStepCount.getValue() <= 0
                                ? "需先开开关：同步步数 | 自定义当前为 0，需先填大于 0 的步数"
                                : limitFlagToday("sport::syncStepPush")
                                ? "今日已同步步数，强制不绕当日标记"
                                : "未到最早同步时间，强制不绕时间参数");
            }
            if (syncStepRun) {
                JSONObject jo = new JSONObject(AntSportsRpcCall.queryWalkStep());
                if (!SportsLog.resultCodeOk(jo)) {
                    // 同步步数无配置项归属、子任务未排上：失败只交诊断，不另拆计数
                    diagnoseIntermediate("同步步数 · 步数查询", "alipay.antsports.steps.query", jo,
                            "本轮不排同步步数子任务", "同步步数前查询当前步数");
                    // 非弹窗轮照旧整轮停（原行为）；弹窗轮只停同步步数这一项，
                    // 不连带勾选的其他 unit
                    if (!popupRound()) {
                        return;
                    }
                } else {
                    int stepCount = jo.optInt("stepCount");
                    // 蹲点子任务迟到触发时本轮选择多半已清/被覆盖：捕获创建轮快照，
                    // 子任务只认快照里的同步步数勾选，不现读 ExecContext
                    ExecContext.Snapshot syncSnapshot = ExecContext.snapshot();
                    addChildTask(new ChildModelTask("syncStep", () -> {
                        if (!syncSnapshot.isUnitSelected("syncStepCount")) {
                            return;
                        }
                        int step = tmpStepCount();
                        if (stepCount < step) {
                            // a(int, boolean, String) 是【实例方法】。旧实现为两步：
                            //   XHelpers.callMethod(XHelpers.callStaticMethod(RpcManager.class, "a"), "a", {step, false, "system"})
                            // 即先用静态无参 a() 取单例，再在该实例上调用；此前误写成 Method.invoke(null, …) 传 null 接收者 → null receiver NPE
                            try {
                                ClassLoader classLoader = ApplicationHook.getClassLoader();
                                Class<?> rpcManagerClass = classLoader.loadClass("com.alibaba.health.pedometer.intergation.rpc.RpcManager");
                                Object rpcManager;
                                try {
                                    rpcManager = XHelpers.callStaticMethod(rpcManagerClass, "a");
                                } catch (Throwable oldVersionError) {
                                    // gr 兜底：静态 a() 不存在时从 holder 字段取（2027-01-02 分身 JS 验证推送 true）
                                    Class<?> holderClass = classLoader.loadClass("com.alipay.mobile.healthcommon.obfuscated.c.a");
                                    try {
                                        rpcManager = XHelpers.getStaticObjectField(holderClass, "a");
                                    } catch (Throwable fieldError) {
                                        rpcManager = XHelpers.getStaticObjectField(holderClass, "f198771a");
                                    }
                                }
                                if ((Boolean) XHelpers.callMethod(rpcManager, "a", step, Boolean.FALSE, "system")) {
                                    Toast.show("同步步数🏃🏻‍♂️[" + step + "步]");
                                    SportsLog.result("同步步数 完成：" + step + " 步");
                                    Status.flagToday("sport::syncStepPush");
                                } else {
                                    SportsLog.result("同步步数 失败：主动推送未被受理，目标 " + step + " 步");
                                }
                            } catch (Throwable t) {
                                // XHelpers 会把 NoSuchMethodException 包装进 RuntimeException，这里统一处理
                                if (t.getCause() instanceof NoSuchMethodException) {
                                    SportsLog.result("同步步数 跳过：主动推送接口已不可用（新版支付宝移除）；readDailyStep hook 不受影响");
                                } else {
                                    SportsLog.result("同步步数 失败：主动推送异常（"
                                            + t.getClass().getSimpleName() + "），已跳过；readDailyStep hook 不受影响");
                                    Log.printStackTrace(TAG, t);
                                }
                                // 标记已尝试，避免每次运行都重试刷日志（readDailyStep hook 已能独立工作）
                                Status.flagToday("sport::syncStepPush");
                            }
                        }
                    }));
                }
            }

            if (unitSelected(walk) && switchOn(walk)) {
                Log.configItem("运动走路", "walk", () -> walk(syncStepCount.getValue()));
            } else if (popupRound() && unitSelected(walk)) {
                Log.configItemSkipped("运动走路", "walk", "需先开开关：行走路线 | 开启");
            }

            //初始任务列表（黑名单/主题目录同步为基础设施，每天首轮照跑，
            // 不随选择门控；强制选中运动任务时 sportsTasks.getValue() 按 ✓ 绕开关）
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

            // △行走捐：整数参数即开关（最小捐步步数大于 0），最晚捐步时间与
            // 当日已捐标记（queryWalkStep 内）强制都不绕
            if (unitSelected(minExchangeCount) && minExchangeCount.getValue() > 0) {
                Log.configItem("运动兑换", "minExchangeCount", this::queryWalkStep);
            } else if (popupRound() && unitSelected(minExchangeCount)) {
                Log.configItemSkipped("运动兑换", "minExchangeCount",
                        "需先开开关：行走捐 | 最小捐步步数当前为 0，需先填大于 0 的步数");
            }

            if (unitSelected(tiyubiz) && switchOn(tiyubiz)) {
                Log.configItem("文体中心", "tiyubiz", this::tiyubizRun);
                //{"error":3000,"errorMessage":"系统出错，正在排查","errorNo":3,"errorTip":"3000"}
            } else if (popupRound() && unitSelected(tiyubiz)) {
                Log.configItemSkipped("文体中心", "tiyubiz", "需先开开关：文体中心");
            }

            // 抢好友拆分：△训练可列（父开关 club 与训练动作强制都不绕），
            // ✗抢购不列、弹窗轮任何选择都不触发；俱乐部气泡无独立开关，
            // 弹窗轮随训练段收取，非弹窗轮照旧 club 开着就收
            boolean clubTrainRun;
            boolean clubBuyRun;
            boolean clubBubbleRun;
            if (popupRound()) {
                clubTrainRun = unitSelected(clubTrainItemType) && club.isRawOn()
                        && clubTrainItemType.getValue() != TrainItemType.NONE;
                clubBuyRun = false;
                clubBubbleRun = clubTrainRun;
                if (unitSelected(clubTrainItemType) && !clubTrainRun) {
                    Log.configItemSkipped("抢好友训练", "clubTrainItemType",
                            "需先开开关：抢好友 | 开启，并把抢好友 | 训练动作选为具体动作（当前为不训练或父开关未开）");
                }
            } else {
                clubTrainRun = club.isRawOn();
                clubBuyRun = club.isRawOn();
                clubBubbleRun = club.isRawOn();
            }
            if (clubTrainRun || clubBuyRun || clubBubbleRun) {
                Log.configItem("运动俱乐部", "club",
                        () -> queryClubHome(clubBubbleRun, clubBuyRun, clubTrainRun));
            }

            if (unitSelected(sportsTasks) && switchOn(sportsTasks)) {
                Log.configItem("运动任务", "sportsTasks", this::sportsTasks);
            } else if (popupRound() && unitSelected(sportsTasks)) {
                Log.configItemSkipped("运动任务", "sportsTasks", "需先开开关：运动任务");
            }

            if (unitSelected(receiveCoinAsset) && switchOn(receiveCoinAsset)) {
                Log.configItem("收运动币", "receiveCoinAsset", () -> {
                    receiveCoinAsset();
                    pickAllEnergyBall();
                });
            } else if (popupRound() && unitSelected(receiveCoinAsset)) {
                Log.configItemSkipped("收运动币", "receiveCoinAsset", "需先开开关：收运动币");
            }

            //执行悦动健康岛：弹窗轮勾了任一健康岛 unit 就进（各子项在
            // neverlandrun 内逐处门控，✓ 绕两层开关、△能量泵不绕、✗兑换不触发）；
            // 非弹窗轮照旧父开关开着才进
            //if (neverLand.getValue() && checkAuth()) {
            if (popupRound() ? anyNeverlandUnitSelected() : neverLand.isRawOn()) {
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
                if (!SportsLog.success(jo)) {
                    if (!markIfRisk(jo)) {
                        diagnoseIntermediate("运动任务列表 · 同步查询",
                                "com.alipay.sportshealth.biz.rpc.SportsHealthCoinTaskRpc.queryCoinTaskPanel",
                                jo, "本轮不同步任务列表，运动任务配置项内再定论", "初始化同步运动任务列表");
                    }
                }
                if (SportsLog.success(jo)) {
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
                SportsLog.runtime("运动任务列表已同步");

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
            SportsLog.runtime("行走路线主题已同步");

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
        SportsLog.runtime("命中风控(1009)，今日不再执行运动任务");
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
        // 风控标记永不绕：强制选中运动任务也照停
        if (limitFlagToday(FLAG_RISK_TODAY)) {
            // 今日已命中风控：主动停手算跳过，不是失败
            SportsLog.task("运动任务", Log.Bucket.SKIPPED, "今日已命中风控(1009)，不再执行");
            return;
        }
        try {
            signInCoinTask();
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryCoinTaskPanel());
            if (!SportsLog.success(jo)) {
                // 查询失败并进主任务定论，不另拆查询键
                if (markIfRisk(jo)) {
                    SportsLog.task("运动任务", Log.Bucket.SKIPPED, "命中风控(1009)，今日不再执行");
                } else {
                    fail("运动任务", "运动任务", "运动任务 · 任务列表查询",
                            "com.alipay.sportshealth.biz.rpc.SportsHealthCoinTaskRpc.queryCoinTaskPanel",
                            jo, "本轮不做运动任务，下轮再试", "查询运动币任务面板");
                }
                return;
            }
            jo = jo.getJSONObject("data");
            if (!jo.has("taskList") || jo.getJSONArray("taskList").length() == 0) {
                SportsLog.task("运动任务", Log.Bucket.SKIPPED, "服务端未下发任务");
                return;
            }
            JSONArray taskList = jo.getJSONArray("taskList");
            for (int i = 0; i < taskList.length(); i++) {
                jo = taskList.getJSONObject(i);
                String taskName = jo.getString("taskName");
                String taskStatus = jo.getString("taskStatus");
                if (TaskStatus.HAS_RECEIVED.name().equals(taskStatus)) {
                    // 今日已领完算跳过（此处原样 return 结束整轮列表处理，只加计数不动逻辑）
                    SportsLog.task("sports::" + jo.optString("taskId", taskName),
                            "运动任务[" + taskName + "]", Log.Bucket.SKIPPED, "今日已领完");
                    return;
                }

                if (TaskStatus.WAIT_RECEIVE.name().equals(taskStatus)) {
                    String assetId = jo.getString("assetId");
                    int prizeAmount = jo.getInt("prizeAmount");
                    String taskId = jo.optString("taskId", "");
                    // 领奖是否成功以任务列表"奖励是否已领到"为准：响应不可信（102 等也可能已发放）
                    // 复核已在 receiveCoinAsset 内部（拉黑之前）完成，这里无需重复。
                    // 键与 TaskAttemptPolicy 的完成键一致，本轮做完又领奖还是一个任务
                    long claimedAmount = receiveCoinAsset(assetId, prizeAmount, taskName, taskId);
                    boolean claimed = claimedAmount >= 0;
                    if (claimed) {
                        SportsLog.task("sports::" + (taskId.isEmpty() ? taskName : taskId),
                                "运动任务[" + taskName + "]", Log.Bucket.SUCCESS,
                                claimedAmount > 0 ? "领取奖励，运动能量 +" + claimedAmount
                                        : "领取已确认，面额未确认不计收益");
                    } else {
                        SportsLog.task("sports::" + (taskId.isEmpty() ? taskName : taskId),
                                "运动任务[" + taskName + "]", Log.Bucket.FAILED, "领奖未确认");
                    }
                    if (claimed) {
                        sleepTaskInterval();
                    }
                    continue;
                }
                //黑名单任务跳过
                if (AntSportsTaskList.getValue().contains(taskName)) {
                    SportsLog.task("sports::" + jo.optString("taskId", taskName),
                            "运动任务[" + taskName + "]", Log.Bucket.SKIPPED, "在黑名单中");
                    continue;
                }
                if (!jo.has("taskAction")) {
                    // 服务端没给动作入口：做不了，记跳过不假报
                    SportsLog.task("sports::" + jo.optString("taskId", taskName),
                            "运动任务[" + taskName + "]", Log.Bucket.SKIPPED, "服务端未给动作入口");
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
                        // 报名失败的诊断材料已在 signUpTask 交中间步，这里出最终行
                        SportsLog.task("sports::" + taskId, "运动任务[" + taskName + "]",
                                Log.Bucket.FAILED, "报名未成功");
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
            reportException("运动任务", t);
        }
    }

    private Boolean signUpTask(String taskId, String taskName) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.signUpTask(taskId));
            if (SportsLog.success(jo)) {
                SportsLog.runtime("运动任务[" + taskName + "]报名已确认");
                return true;
            }
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntSportsTaskList", taskName, jo);
            diagnoseIntermediate("运动任务[" + taskName + "] · 报名",
                    "com.alipay.sportshealth.biz.rpc.SportsHealthCoinTaskRpc.signUpTask", jo,
                    "已交自动拉黑判定，本轮不做该任务", "taskId=" + taskId);
        } catch (Throwable t) {
            Log.err(TAG, "signUpTask err:", t);
        }
        return false;
    }

    private Boolean completeTask(String taskAction, String taskId, String taskName, String sceneCode) {
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        Outcome outcome = TaskAttemptPolicy.handle("sports::" + taskId, taskName, null,
                () -> attemptCompleteTask(taskAction, taskId, taskName, sceneCode), SportsLog::result,
                new TaskAttemptPolicy.Site("AntSportsTaskList", "运动任务", taskId, sceneCode,
                        (k) -> probeSportsStatus(taskId, sceneCode)));
        // 计数已由 TaskAttemptPolicy 按同键定论；这里只补它不出的最终行，不重复计数。
        // UNABLE/SKIPPED 类已由 policy 经 SportsLog::result 出行。
        if (outcome == Outcome.DONE) {
            SportsLog.result("运动任务[" + taskName + "] 完成");
        } else if (outcome == Outcome.TRIGGERED) {
            SportsLog.result("运动任务[" + taskName + "] 待处理：已申报，下轮列表复核");
        } else if (outcome == Outcome.RETRY) {
            SportsLog.result("运动任务[" + taskName + "] 待处理：临时故障，下轮重试");
        }
        return outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
    }

    /** 运动任务完成上报：不写任务黑名单；运动历史上从未出现 400000040，TaskAlternative 属休眠兜底 */
    private Outcome attemptCompleteTask(String taskAction, String taskId, String taskName, String sceneCode) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.completeTask(taskAction, taskId));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntSportsTaskList", taskName, jo);
            if (SportsLog.success(jo)) {
                SportsLog.runtime("运动任务[" + taskName + "]完成上报已确认");
                TimeUtil.sleep(1000);
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                SportsLog.runtime("运动任务[" + taskName + "]完成上报遇临时故障（"
                        + SportsLog.messageOf(jo) + "），下轮重试");
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                SportsLog.runtime("运动任务[" + taskName + "]不支持直接完成上报，转伪申报");
                return Outcome.UNSUPPORTED;
            }
            diagnoseIntermediate("运动任务[" + taskName + "] · 完成上报",
                    "com.alipay.sportshealth.biz.rpc.SportsHealthCoinTaskRpc.completeTask", jo,
                    "已交自动拉黑判定，今天不再试", "taskId=" + taskId + "；taskAction=" + taskAction);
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
                jo -> SportsLog.success(jo),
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
            if (!SportsLog.success(jo) || !jo.has("data") || !jo.getJSONObject("data").has("taskInfos")) {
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
        // ✓运动任务强制选中时绕签到币已签标记，服务端 signed 状态兜底
        if (doneToday(FLAG_SIGN_IN_COIN_TASK, sportsTasks)) {
            SportsLog.task("运动签到", Log.Bucket.SKIPPED, "今日已签到");
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.signInCoinTask());

            if (!SportsLog.success(jo)) {
                fail("运动签到", "运动签到", "运动签到 · 签到",
                        "com.alipay.sportshealth.biz.rpc.SportsHealthCoinTaskRpc.signInCoinTask",
                        jo, "本轮未签到，下轮再试", "做任务得运动币签到");
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.getBoolean("signed")) {
                // 本次调用即签到动作，服务端已受理；toast 里的运动币数没有结构化字段，
                // 面额未确认不计收益，只在明细里明说
                String detail = "签到已受理，奖励面额未确认不计收益";
                if (data.has("subscribeConfig")) {
                    JSONObject subscribeConfig = data.getJSONObject("subscribeConfig");
                    detail = "签到" + subscribeConfig.getString("subscribeExpireDays")
                            + "天，奖励" + data.getString("toast") + "运动币（面额未确认不计收益）";
                }
                SportsLog.task("运动签到", Log.Bucket.SUCCESS, detail);
            } else {
                // 服务端回读确认「今日已签到」：落当日标记，后续运行不再调签到接口
                Status.flagToday(FLAG_SIGN_IN_COIN_TASK);
                SportsLog.task("运动签到", Log.Bucket.SKIPPED, "今日已签到");
            }
        } catch (Throwable t) {
            Log.err(TAG, "signInCoinTask err:", t);
            reportException("运动签到", t);
        }
    }

    private void receiveCoinAsset() {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryCoinBubbleModule());
            if (!SportsLog.success(jo)) {
                fail("运动气泡", "运动气泡", "运动气泡 · 查询",
                        "com.alipay.sportshealth.biz.rpc.sportsHealthHomeRpc.queryEnergyBubbleModule",
                        jo, "本轮不收气泡，下轮再试", "查询可收运动气泡");
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            JSONArray ja = data.optJSONArray("recBubbleList");
            if (ja == null || ja.length() == 0) {
                SportsLog.task("运动气泡", Log.Bucket.SKIPPED, "没有可收气泡");
                return;
            }
            boolean any = false;
            int ok = 0;
            int failed = 0;
            long confirmedAmount = 0;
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
                long claimedAmount = receiveCoinAsset(assetId, coinAmount, simpleSourceName, jo.optString("taskId"));
                if (claimedAmount >= 0) {
                    ok++;
                    confirmedAmount += claimedAmount;
                    TimeUtil.sleep(500);
                } else {
                    failed++;
                }
            }
            if (!any) {
                SportsLog.task("运动气泡", Log.Bucket.SKIPPED, "气泡缺资产标识，没有可收的");
            } else {
                // 逐气泡明细只进运行，这里合并计数一次定论
                SportsLog.task("运动气泡", aggregateBucket(ok, failed, 0),
                        tallyText("个", ok, failed, 0, 0)
                                + (confirmedAmount > 0 ? "，运动能量 +" + confirmedAmount
                                        : ok > 0 ? "，面额未确认不计收益" : ""));
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveCoinAsset err:", t);
            reportException("运动气泡", t);
        }
    }

    /** 一键收全部能量球：与单球领取同一接口，data.changeAmount 是服务端确认的到账量。 */
    private void pickAllEnergyBall() {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.pickAllEnergyBall());
            if (!SportsLog.success(jo)) {
                fail("一键收能量球", "一键收能量球", "一键收能量球 · 领取",
                        "com.alipay.neverland.biz.rpc.pickBubbleTaskEnergy",
                        jo, "本轮未收，下轮再试", "一键收全部能量球");
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            long amount = data == null ? 0 : parseAmount(data.optString("changeAmount", "0"));
            if (amount > 0) {
                SportsLog.task("一键收能量球", Log.Bucket.SUCCESS, "运动能量 +" + amount);
                Log.addReward("运动能量", amount);
            } else {
                // 逐个气泡刚收完，这里通常没球可收，算跳过不算失败
                SportsLog.task("一键收能量球", Log.Bucket.SKIPPED, "没有可收能量球");
            }
        } catch (Throwable t) {
            Log.err(TAG, "pickAllEnergyBall err:", t);
            reportException("一键收能量球", t);
        }
    }

    /**
     * 领单个气泡/任务奖：返回服务端确认到账量；0=领取已确认但面额未确认（不计收益），
     * -1=未确认领取。最终行与计数由调用方聚合后出，这里只记运行过程与诊断材料。
     * coinAmount 是任务/气泡列表给的面额，未经领奖回包确认，不拿它记收益。
     */
    private long receiveCoinAsset(String assetId, int coinAmount, String title, String taskId) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.receiveCoinAsset(assetId));
            if (SportsLog.success(jo)) {
                JSONObject data = jo.optJSONObject("data");
                long amount = data == null ? 0 : parseAmount(data.optString("changeAmount", "0"));
                if (amount > 0) {
                    Log.addReward("运动能量", amount);
                    SportsLog.runtime("领取[" + title + "]奖励，运动能量 +" + amount);
                } else {
                    SportsLog.runtime("领取[" + title + "]已确认，面额未确认不计收益");
                }
                return amount;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            TaskAttemptPolicy.StatusProbe probe = (taskId == null || taskId.isEmpty())
                    ? null : k -> probeSportsStatus(taskId, "");
            if (TaskAward.confirmReceivedOrBlackList("运动中心领取", probe, taskId, title,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntSportsTaskList", title, jo),
                    SportsLog::runtime)) {
                // 任务列表只确认领到、没确认到账量：列表面额不计收益
                SportsLog.runtime("领取[" + title + "]已按列表确认，面额未确认不计收益");
                return 0;
            }
            diagnoseIntermediate("领取[" + title + "] · 领奖",
                    "com.alipay.neverland.biz.rpc.pickBubbleTaskEnergy", jo,
                    "已交自动拉黑判定，下轮再看", "title=" + title);
        } catch (Throwable t) {
            Log.err(TAG, "receiveCoinAsset err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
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
                        if (SportsLog.success(queryWorldMapJo)) {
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
                                if (SportsLog.success(queryCityPathJo)) {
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
            SportsLog.runtime("切换路线选择主题[" + minThemeName + "]城市[" + MinName + "]线路[" + MinCityPathName + "]目前完成 " + minCompleteCount + " 次");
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
        walkFailDetail = null;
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
                                // 加入失败并进主任务定论，不另拆辅助键
                                walkQueryFailed = true;
                                if (walkFailDetail == null) {
                                    walkFailDetail = "加入行走路线未成功";
                                }
                                return;
                            }
                            goingPathId = joinPathId;
                        }
                    }
                }
            } while (walkGo(queryPath(goingPathId), syncStepCount));
        } catch (Throwable t) {
            // 定论在 finally 合并出；异常原样上抛，不改变后续配置项的原有走向
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                walkQueryFailed = true;
                if (walkFailDetail == null) {
                    walkFailDetail = "异常（" + t.getClass().getSimpleName() + "），本轮结果未确认";
                }
            }
            throw t;
        } finally {
            // 循环整体定论：走了算成功（步数在逐跳运行日志里，步数本身不是收益币种）；
            // 一步没走时分清是上报被拒、查询/加入失败，还是今日已达上限/步数不够的正常跳过。
            // 上报/查询/加入等辅助键一律并进主任务，不拆计数。
            if (walkOkSteps > 0) {
                SportsLog.task("行走路线", (walkGoFailed || walkQueryFailed)
                                ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                        "前进了 " + walkOkSteps + " 步"
                                + ((walkGoFailed || walkQueryFailed)
                                        ? "，部分未完成" + (walkFailDetail == null ? "" : "（" + walkFailDetail + "）")
                                        : ""));
            } else if (walkGoFailed || walkQueryFailed) {
                SportsLog.task("行走路线", Log.Bucket.FAILED,
                        walkFailDetail == null ? "行走未成功" : walkFailDetail);
            } else {
                SportsLog.task("行走路线", Log.Bucket.SKIPPED, "今日已达上限或可走步数不够");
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
        // 宝箱上限标记永不绕
        if (limitFlagToday("sport::treasureBoxLimit")) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryMailList());
            if (!SportsLog.resultCodeOk(jo)) {
                diagnoseIntermediate("行走路线 · 宝箱邮件查询",
                        "alipay.antsports.walk.mail.queryMailList", jo,
                        "本轮按无宝箱处理", "查询今日宝箱邮件数");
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
            if (SportsLog.success(jo)) {
                result = true;
                walkOkSteps += useStepCount;
                SportsLog.runtime("行走路线[" + pathName + "]前进了 " + useStepCount + " 步");
                // 按上报步数限速：不限速时上层 walk() 循环只 sleep(1000)，该步频会被风控 1009 拦截
                paceWalk(useStepCount);
                jo = jo.getJSONObject("data");
                if (jo.has("completeInfo")) {
                    SportsLog.runtime("行走路线[" + pathName + "]已完成");
                }
                // 本跳回包里的中奖/终点奖励是服务端刚确认的，可以计收益；
                // 查询回包里同样的字段可能每轮都在，计了会重复（见 queryPath）
                parseRewardsByJSONObjectData(jo, true);
            } else {
                walkGoFailed = true;
                walkFailDetail = diagnoseIntermediate("行走路线[" + pathName + "] · 行走上报",
                        "com.alipay.sportsplay.biz.rpc.walk.go", jo,
                        "本轮停止行走，下轮再试", "pathId=" + pathId + "；useStepCount=" + useStepCount);
            }
        } catch (Throwable t) {
            Log.err(TAG, "walkGo err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                walkGoFailed = true;
                walkFailDetail = "行走上报异常（" + t.getClass().getSimpleName() + "）";
            }
        }
        return result;
    }

    private JSONObject queryWorldMap(String themeId) {
        JSONObject theme = null;
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryWorldMap(themeId));
            if (SportsLog.success(jo)) {
                theme = jo.getJSONObject("data");
            } else {
                diagnoseIntermediate("行走路线 · 世界地图查询",
                        "com.alipay.sportsplay.biz.rpc.walk.queryWorldMap", jo,
                        "本轮跳过该主题", "themeId=" + themeId);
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
            if (SportsLog.success(jo)) {
                city = jo.getJSONObject("data");
            } else {
                diagnoseIntermediate("行走路线 · 城市路线查询",
                        "com.alipay.sportsplay.biz.rpc.walk.queryCityPath", jo,
                        "本轮跳过该城市", "cityId=" + cityId);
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
            if (SportsLog.success(jo)) {
                path = jo.getJSONObject("data");
                parseRewardsByJSONObjectData(path, false);
            } else {
                diagnoseIntermediate("行走路线 · 路线查询",
                        "com.alipay.sportsplay.biz.rpc.walk.queryPath", jo,
                        "本轮按查询失败处理", "pathId=" + pathId);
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
            if (SportsLog.success(jo)) {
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
            } else {
                diagnoseIntermediate("行走路线 · 开宝箱",
                        "com.alipay.sportsplay.biz.rpc.walk.receiveEvent", jo,
                        "本轮未开成，下轮再看", "eventBillNo=" + eventBillNo);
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
                // 逐项奖励是过程明细只进运行；查询回包里的面额未确认，明说不计收益
                SportsLog.runtime("行走路线" + rewardsTypeName + "[" + jo.getString("rewardName")
                        + "*" + jo.getInt("count") + "]"
                        + (countReward ? "" : "（查询面额未确认不计收益）"));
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
            if (SportsLog.success(jo)) {
                jo = jo.getJSONObject("data");
                goingPathId = jo.optString("goingPathId");
            } else {
                walkQueryFailed = true;
                walkFailDetail = diagnoseIntermediate("行走路线 · 当前路线查询",
                        "com.alipay.sportsplay.biz.rpc.walk.queryPath", jo,
                        "本轮按无当前路线处理", "查询进行中路线");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryGoingPathId err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                walkQueryFailed = true;
                walkFailDetail = "当前路线查询异常（" + t.getClass().getSimpleName() + "）";
            }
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
            if (SportsLog.success(jo)) {
                JSONObject pathData = queryPath(pathId);
                String pathName = pathData.getJSONObject("path").getString("name");
                SportsLog.runtime("加入行走路线[" + pathName + "]");
                return true;
            }
            diagnoseIntermediate("行走路线 · 加入路线",
                    "com.alipay.sportsplay.biz.rpc.walk.joinPath", jo,
                    "本轮未加入，下轮再试", "pathId=" + pathId);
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
            if (!SportsLog.resultCodeOk(jo)) {
                diagnoseIntermediate("捐运动币 · 捐赠记录查询",
                        "alipay.antsports.walk.charity.queryDonateRecord", jo,
                        "本轮不捐运动币", "查询捐赠记录");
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
            if (!SportsLog.resultCodeOk(jo)) {
                diagnoseIntermediate("捐运动币 · 项目查询",
                        "alipay.antsports.walk.charity.queryProjectList", jo,
                        "本轮不捐运动币", "查询公益项目列表");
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
            if (SportsLog.resultCodeOk(jo)) {
                SportsLog.result("捐运动币 完成：[" + title + "]捐赠 " + donateCharityCoin + " 运动币");
                return true;
            }
            diagnoseIntermediate("捐运动币[" + title + "] · 捐赠",
                    "alipay.antsports.walk.charity.donate", jo,
                    "本轮未捐成", "projectId=" + projectId + "；donateCharityCoin=" + donateCharityCoin);
        } catch (Throwable t) {
            Log.err(TAG, "donate err:", t);
        }
        return false;
    }

    private Boolean canDonateWalkExchangeToday() {
        if (limitFlagToday("sport::donateWalk")) {
            SportsLog.task("捐步做公益", Log.Bucket.SKIPPED, "今日已捐步");
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.donateExchangeRecord());
            if (!SportsLog.resultCodeOk(jo)) {
                fail("捐步做公益", "捐步做公益", "捐步做公益 · 捐步记录查询",
                        "alipay.charity.mobile.donate.exchange.record", jo,
                        "本轮不捐步，下轮再试", "查询今日捐步记录");
                return false;
            }
            JSONArray userExchangeRecords = jo.optJSONArray("userExchangeRecords");
            if (userExchangeRecords == null) {
                SportsLog.failRaw("捐步做公益", "捐步做公益", "捐步做公益 · 捐步记录查询",
                        "alipay.charity.mobile.donate.exchange.record", "EMPTY_RECORDS",
                        "捐步记录响应缺 userExchangeRecords", jo.toString(),
                        "本轮不捐步，下轮再试", false, "查询今日捐步记录");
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
            SportsLog.task("捐步做公益", Log.Bucket.SKIPPED, "今日已捐步");
        } catch (Throwable t) {
            Log.err(TAG, "canDonateWalkExchangeToday err:", t);
            reportException("捐步做公益", t);
        }
        return false;
    }

    private void queryWalkStep() {
        if (!canDonateWalkExchangeToday()) {
            return;
        }
        if (limitFlagToday("sport::donateWalk")) {
            SportsLog.task("捐步做公益", Log.Bucket.SKIPPED, "今日已捐步");
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryWalkStep());
            if (!SportsLog.resultCodeOk(jo)) {
                fail("捐步做公益", "捐步做公益", "捐步做公益 · 步数查询",
                        "alipay.antsports.steps.query", jo,
                        "本轮不捐步，下轮再试", "查询当前步数");
                return;
            }
            //jo = jo.getJSONObject("dailyStepModel");
            //long stepLastTime = jo.getLong("stepLastTime");
            int hour = Integer.parseInt(Log.getFormatTime().split(":")[0]);

            int stepCount = jo.optInt("stepCount");
            if (stepCount < minExchangeCount.getValue() && hour < latestExchangeTime.getValue()) {
                // 步数还没攒够、也没到最晚捐步时间：本轮跳过，晚些轮次再捐
                SportsLog.task("捐步做公益", Log.Bucket.SKIPPED,
                        "步数 " + stepCount + " 未达最小捐步步数，晚些再捐");
                return;
            }
            AntSportsRpcCall.walkDonateSignInfo(stepCount);
            jo = new JSONObject(AntSportsRpcCall.donateWalkHome(stepCount));
            if (!SportsLog.resultCodeOk(jo)) {
                fail("捐步做公益", "捐步做公益", "捐步做公益 · 捐步首页查询",
                        "alipay.charity.mobile.donate.walk.home", jo,
                        "本轮不捐步，下轮再试", "stepCount=" + stepCount);
                return;
            }
            JSONObject walkDonateHomeModel = jo.getJSONObject("walkDonateHomeModel");
            JSONObject walkUserInfoModel = walkDonateHomeModel.getJSONObject("walkUserInfoModel");
            if (!walkUserInfoModel.has("exchangeFlag")) {
                // 首页查到了但没给可兑换标记：本轮没得捐，算跳过（不是查询失败）
                SportsLog.task("捐步做公益", Log.Bucket.SKIPPED, "服务端未给可兑换标记");
                return;
            }

            String donateToken = walkDonateHomeModel.getString("donateToken");
            JSONObject walkCharityActivityModel = walkDonateHomeModel.getJSONObject("walkCharityActivityModel");
            String activityId = walkCharityActivityModel.getString("activityId");

            jo = new JSONObject(AntSportsRpcCall.donateWalkExchange(activityId, stepCount, donateToken));
            if (!SportsLog.resultCodeOk(jo)) {
                fail("捐步做公益", "捐步做公益", "捐步做公益 · 捐步兑换",
                        "alipay.charity.mobile.donate.walk.exchange", jo,
                        "本轮未捐成，下轮再试", "stepCount=" + stepCount);
                return;
            }
            JSONObject donateExchangeResultModel = jo.getJSONObject("donateExchangeResultModel");
            int userCount = donateExchangeResultModel.getInt("userCount");
            double amount = donateExchangeResultModel.getJSONObject("userAmount").getDouble("amount");
            String donateTitle = donateExchangeResultModel.getString("donateTitle");
            SportsLog.task("捐步做公益", Log.Bucket.SUCCESS,
                    "[" + donateTitle + "]捐赠 " + userCount + " 步，兑换 " + amount + " 元公益金");
            Log.addReward("公益金分", Math.round(amount * 100));
            Status.flagToday("sport::donateWalk");

        } catch (Throwable t) {
            Log.err(TAG, "queryWalkStep err:", t);
            reportException("捐步做公益", t);
        }
    }

    /* 文体中心 */
    private void tiyubizRun() {
        tiyuWalkDone = false;
        tiyuWalkFailed = false;
        tiyuWalkQueryFailed = false;
        tiyuAnyTodo = false;
        tiyuRightsAny = false;
        tiyuQueryFailed = false;
        tiyuQueryFailDetail = null;
        tiyuBoxSeen = false;
        tiyuBoxOk = 0;
        tiyuBoxFail = 0;
        userTaskGroupQuery("SPORTS_DAILY_SIGN_GROUP");
        userTaskGroupQuery("SPORTS_DAILY_GROUP");
        userTaskRightsReceive();
        // 两组任务与领奖都没活时只出一条聚合定论，不按组/领奖拆跳过计数；
        // 查询失败并进这条定论，不另拆查询键
        if (!tiyuAnyTodo && !tiyuRightsAny) {
            if (tiyuQueryFailed) {
                SportsLog.task("文体任务", Log.Bucket.FAILED,
                        tiyuQueryFailDetail == null ? "任务查询未成功" : tiyuQueryFailDetail);
            } else {
                SportsLog.task("文体任务", Log.Bucket.SKIPPED, "没有待做或待领的任务");
            }
        }
        pathFeatureQuery();
        // 宝箱逐个明细只进运行，收尾合并计数一次定论
        if (tiyuBoxSeen) {
            SportsLog.task("文体宝箱", aggregateBucket(tiyuBoxOk, tiyuBoxFail, 0),
                    tallyText("个", tiyuBoxOk, tiyuBoxFail, 0, 0));
        }
        // 行走是递归的（加入/走完都会重进 pathFeatureQuery），收尾一次定论：
        // 走过算成功；没走时分清上报被拒、查询失败、还是可走步数不够的正常跳过。
        // 上报/查询辅助键一律并进主任务，不拆计数。
        if (tiyuWalkDone) {
            SportsLog.task("文体行走", (tiyuWalkFailed || tiyuWalkQueryFailed)
                            ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                    (tiyuWalkFailed || tiyuWalkQueryFailed) ? "已行走，部分上报/查询未成功" : "已行走");
        } else if (tiyuWalkFailed || tiyuWalkQueryFailed) {
            SportsLog.task("文体行走", Log.Bucket.FAILED,
                    tiyuWalkFailed ? "行走上报未成功" : "行走查询未成功");
        } else {
            SportsLog.task("文体行走", Log.Bucket.SKIPPED, "可走步数不够或没有可走线路");
        }
    }

    // SPORTS_DAILY_SIGN_GROUP SPORTS_DAILY_GROUP
    private void userTaskGroupQuery(String groupId) {
        try {
            String s = AntSportsRpcCall.userTaskGroupQuery(groupId);
            JSONObject jo = new JSONObject(s);
            if (SportsLog.success(jo)) {
                JSONObject group = jo.optJSONObject("group");
                JSONArray userTaskList = group == null ? null : group.optJSONArray("userTaskList");
                if (userTaskList == null || userTaskList.length() == 0) {
                    SportsLog.runtime("文体任务组[" + groupId + "]没有任务");
                    return;
                }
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
                    tiyuAnyTodo = true;
                    String taskName = taskInfo.optString("taskName", taskId);
                    jo = new JSONObject(AntSportsRpcCall.userTaskComplete(bizType, taskId));
                    if (SportsLog.success(jo)) {
                        SportsLog.task("文体任务::" + taskId, "文体任务[" + taskName + "]",
                                Log.Bucket.SUCCESS, "完成任务");
                    } else {
                        fail("文体任务::" + taskId, "文体任务[" + taskName + "]",
                                "文体任务[" + taskName + "] · 完成上报",
                                "alipay.tiyubiz.sports.userTask.complete", jo,
                                "本轮未完成，下轮再试", "taskId=" + taskId + "；bizType=" + bizType);
                    }
                }
            } else {
                // 查询失败并进文体任务聚合定论，原始返回只交诊断
                tiyuQueryFailed = true;
                tiyuQueryFailDetail = diagnoseIntermediate("文体任务 · 任务组查询",
                        "alipay.tiyubiz.sports.userTaskGroup.query", jo,
                        "本轮不做该组任务", "groupId=" + groupId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "userTaskGroupQuery err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tiyuQueryFailed = true;
                tiyuQueryFailDetail = "任务组查询异常（" + t.getClass().getSimpleName() + "）";
            }
        }
    }

    private void participate() {
        try {
            String s = AntSportsRpcCall.queryAccount();
            JSONObject jo = new JSONObject(s);
            if (SportsLog.success(jo)) {
                double balance = jo.getDouble("balance");
                if (balance < 100) {
                    return;
                }
                jo = new JSONObject(AntSportsRpcCall.queryRoundList());
                if (SportsLog.success(jo)) {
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
                        if (SportsLog.success(jo)) {
                            jo = jo.getJSONObject("data");
                            String roundDescription = jo.getString("roundDescription");
                            int targetStepCount = jo.getInt("targetStepCount");
                            SportsLog.result("走路挑战 完成：[" + roundDescription + "]目标 "
                                    + targetStepCount + " 步");
                        } else {
                            diagnoseIntermediate("走路挑战 · 报名",
                                    "alipay.tiyubiz.wenti.walk.participate", jo,
                                    "本轮未报名", "roundId=" + roundId);
                        }
                    }
                } else {
                    diagnoseIntermediate("走路挑战 · 轮次查询",
                            "alipay.tiyubiz.wenti.walk.queryRoundList", jo,
                            "本轮不参加走路挑战", "查询走路挑战轮次");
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
            if (SportsLog.success(jo)) {
                JSONObject group = jo.optJSONObject("group");
                JSONArray userTaskList = group == null ? null : group.optJSONArray("userTaskList");
                if (userTaskList == null || userTaskList.length() == 0) {
                    SportsLog.runtime("文体任务没有待领奖励");
                    return;
                }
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
                    tiyuRightsAny = true;
                    String taskName = taskInfo.optString("taskName", taskId);
                    jo = new JSONObject(AntSportsRpcCall.userTaskRightsReceive(taskId, userTaskId));
                    // 与完成同键：本轮做完又领奖还是一个任务，领奖失败搬到失败桶
                    if (SportsLog.success(jo)) {
                        JSONArray rightsRuleList = taskInfo.optJSONArray("rightsRuleList");
                        StringBuilder award = new StringBuilder();
                        if (rightsRuleList != null) {
                            for (int j = 0; j < rightsRuleList.length(); j++) {
                                JSONObject rule = rightsRuleList.optJSONObject(j);
                                if (rule == null) {
                                    continue;
                                }
                                award.append(rule.optString("rightsName", "")).append("*").append(rule.optInt("baseAwardCount", 0));
                            }
                        }
                        // rightsRuleList 是任务列表里的规则面额，领奖回包未确认到账量，不计收益
                        SportsLog.task("文体任务::" + taskId, "文体任务[" + taskName + "]",
                                Log.Bucket.SUCCESS,
                                "领取奖励" + (award.length() > 0 ? " " + award : "")
                                        + "（规则面额未确认不计收益）");
                    } else {
                        fail("文体任务::" + taskId, "文体任务[" + taskName + "]",
                                "文体任务[" + taskName + "] · 领奖",
                                "alipay.tiyubiz.sports.userTaskRights.receive", jo,
                                "本轮未领到，下轮再试", "taskId=" + taskId);
                    }
                }
            } else {
                tiyuQueryFailed = true;
                tiyuQueryFailDetail = diagnoseIntermediate("文体任务 · 领奖查询",
                        "alipay.tiyubiz.sports.userTaskGroup.query", jo,
                        "本轮不领奖", "groupId=SPORTS_DAILY_GROUP");
            }
        } catch (Throwable t) {
            Log.err(TAG, "userTaskRightsReceive err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tiyuQueryFailed = true;
                tiyuQueryFailDetail = "领奖查询异常（" + t.getClass().getSimpleName() + "）";
            }
        }
    }

    private void pathFeatureQuery() {
        try {
            String s = AntSportsRpcCall.pathFeatureQuery();
            JSONObject jo = new JSONObject(s);
            if (SportsLog.success(jo)) {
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
                        if (SportsLog.success(jo)) {
                            int canGoStepCount = jo.getInt("canGoStepCount");
                            if (canGoStepCount >= minGoStepCount) {
                                String userPathRecordId = userPath.getString("userPathRecordId");
                                tiyubizGo(countDate, title, canGoStepCount, pathId, userPathRecordId);
                            }
                            // 可走步数不够一跳：收尾按跳过定论
                        } else {
                            tiyuWalkQueryFailed = true;
                            diagnoseIntermediate("文体行走 · 可走步数查询",
                                    "alipay.tiyubiz.path.map.step.query", jo,
                                    "本轮不行走，下轮再试", "pathId=" + pathId);
                        }
                    }
                } else {
                    pathMapJoin(title, pathId);
                }
            } else {
                tiyuWalkQueryFailed = true;
                diagnoseIntermediate("文体行走 · 线路查询",
                        "alipay.tiyubiz.path.feature.query", jo,
                        "本轮不行走，下轮再试", "查询文体行走线路");
            }
        } catch (Throwable t) {
            Log.err(TAG, "pathFeatureQuery err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tiyuWalkQueryFailed = true;
            }
        }
    }

    private void pathMapHomepage(String pathId) {
        try {
            String s = AntSportsRpcCall.pathMapHomepage(pathId);
            JSONObject jo = new JSONObject(s);
            if (SportsLog.success(jo)) {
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
                    tiyuBoxSeen = true;
                    jo = new JSONObject(AntSportsRpcCall.rewardReceive(pathId, userPathRewardId));
                    if (SportsLog.success(jo)) {
                        jo = jo.getJSONObject("userPathRewardDetail");
                        JSONArray rightsRuleList = jo.getJSONArray("userPathRewardRightsList");
                        StringBuilder award = new StringBuilder();
                        for (int j = 0; j < rightsRuleList.length(); j++) {
                            jo = rightsRuleList.getJSONObject(j).getJSONObject("rightsContent");
                            award.append(jo.getString("name")).append("*").append(jo.getInt("count"));
                            Log.addReward(jo.getString("name"), jo.getInt("count"));
                        }
                        // 宝箱奖励在领奖回包里确认，计收益；逐个明细只进运行，收尾合并定论
                        SportsLog.runtime("文体宝箱领取[" + award + "]");
                        tiyuBoxOk++;
                    } else {
                        tiyuBoxFail++;
                        diagnoseIntermediate("文体宝箱 · 领奖",
                                "alipay.tiyubiz.path.map.reward.receive", jo,
                                "本轮未领到，下轮再试", "pathId=" + pathId);
                    }
                }
            } else {
                tiyuBoxSeen = true;
                tiyuBoxFail++;
                diagnoseIntermediate("文体宝箱 · 宝箱查询",
                        "alipay.tiyubiz.path.map.homepage", jo,
                        "本轮不开宝箱，下轮再试", "pathId=" + pathId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "pathMapHomepage err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tiyuBoxSeen = true;
                tiyuBoxFail++;
            }
        }
    }

    private void pathMapJoin(String title, String pathId) {
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.pathMapJoin(pathId));
            if (SportsLog.success(jo)) {
                SportsLog.runtime("加入文体线路[" + title + "]");
                pathFeatureQuery();
            } else {
                // 加入失败并进文体行走定论，不按线路拆计数
                tiyuWalkQueryFailed = true;
                diagnoseIntermediate("文体行走 · 加入线路",
                        "alipay.tiyubiz.path.map.join", jo,
                        "本轮未加入，下轮再试", "pathId=" + pathId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "pathMapJoin err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tiyuWalkQueryFailed = true;
            }
        }
    }

    private void tiyubizGo(String countDate, String title, int goStepCount, String pathId, String userPathRecordId) {
        try {
            String s = AntSportsRpcCall.tiyubizGo(countDate, goStepCount, pathId, userPathRecordId);
            JSONObject jo = new JSONObject(s);
            if (SportsLog.success(jo)) {
                tiyuWalkDone = true;
                jo = jo.getJSONObject("userPath");
                SportsLog.runtime("文体线路[" + title + "]前进了 "
                        + jo.getInt("userPathRecordForwardStepCount") + " 步");
                pathMapHomepage(pathId);
                boolean completed = "COMPLETED".equals(jo.getString("userPathRecordStatus"));
                if (completed) {
                    SportsLog.runtime("文体线路[" + title + "]已完成");
                    pathFeatureQuery();
                }
            } else {
                tiyuWalkFailed = true;
                diagnoseIntermediate("文体行走 · 行走上报",
                        "alipay.tiyubiz.path.map.go", jo,
                        "本轮停止行走，下轮再试", "pathId=" + pathId + "；goStepCount=" + goStepCount);
            }
        } catch (Throwable t) {
            Log.err(TAG, "tiyubizGo err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tiyuWalkFailed = true;
            }
        }
    }

    // 抢好友大战
    // 俱乐部首页，执行抢好友、训练动作、抢购等操作（具体逻辑依赖配置的 clubTrainItemType、clubTradeMemberType 等）
    /** 俱乐部聚合定论：逐气泡/逐好友/逐房明细只进运行，这里合并计数一次出最终行。 */
    private void emitClubVerdicts() {
        if (clubVerdictsEmitted) {
            return;
        }
        clubVerdictsEmitted = true;
        boolean any = false;
        if (clubBubbleOk + clubBubbleFail > 0) {
            any = true;
            SportsLog.task("俱乐部气泡", aggregateBucket(clubBubbleOk, clubBubbleFail, 0),
                    tallyText("个", clubBubbleOk, clubBubbleFail, 0, 0));
        }
        if (clubTrainOk + clubTrainFail + clubTrainSkip > 0 || clubTrainNone) {
            any = true;
            int skip = clubTrainSkip + (clubTrainNone && clubTrainOk + clubTrainFail + clubTrainSkip == 0 ? 1 : 0);
            SportsLog.task("训练好友", aggregateBucket(clubTrainOk, clubTrainFail, 0),
                    clubTrainNone && clubTrainOk + clubTrainFail == 0
                            ? "训练动作选了不训练"
                            : tallyText("人", clubTrainOk, clubTrainFail, skip, 0));
        }
        if (clubBuyOk + clubBuyFail + clubBuySkip > 0) {
            any = true;
            SportsLog.task("抢购好友", aggregateBucket(clubBuyOk, clubBuyFail, 0),
                    tallyText("房", clubBuyOk, clubBuyFail, clubBuySkip, 0));
        }
        if (!any) {
            if (clubQueryFailDetail != null) {
                // 查询失败并进主任务定论，不另拆查询键
                SportsLog.task("运动俱乐部", Log.Bucket.FAILED, clubQueryFailDetail);
            } else {
                SportsLog.task("运动俱乐部", Log.Bucket.SKIPPED,
                        popupRound() ? "没有可收气泡或可训好友"
                                : "没有可收气泡、可抢空房或可训好友");
            }
        }
    }

    /**
     * 俱乐部三段是否跑由 run 分发处按选择门控+开关算好传入：气泡收取、
     * ✗抢购（仅非弹窗轮）、△训练各自独立，弹窗轮只选训练不顺带抢购。
     * 首页查询为只读基础设施照跑，子动作逐处门控。
     */
    private void queryClubHome(boolean bubbleRun, boolean buyRun, boolean trainRun) {
        clubBubbleOk = 0;
        clubBubbleFail = 0;
        clubTrainOk = 0;
        clubTrainFail = 0;
        clubTrainSkip = 0;
        clubTrainNone = false;
        clubBuyOk = 0;
        clubBuyFail = 0;
        clubBuySkip = 0;
        clubQueryFailDetail = null;
        clubVerdictsEmitted = false;
        try {
            // 收运动能量
            JSONObject joBubble = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!SportsLog.resultCodeOk(joBubble)) {
                clubQueryFailDetail = diagnoseIntermediate("运动俱乐部 · 俱乐部查询",
                        "alipay.antsports.club.home.queryClubHome", joBubble,
                        "本轮不做俱乐部任务，下轮再试", "查询俱乐部首页");
                emitClubVerdicts();
                return;
            }
            JSONObject mainRoom = joBubble.getJSONObject("mainRoom");
            if (bubbleRun && mainRoom.has("bubbleList")) {
                JSONArray bubbleList = mainRoom.getJSONArray("bubbleList");
                for (int k = 0; k < bubbleList.length(); k++) {
                    String bubbleId = bubbleList.getJSONObject(k).getString("bubbleId");
                    collectBubble(bubbleId, "[买卖]");
                    TimeUtil.sleep(200);
                }
            }

            JSONObject jo = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!SportsLog.resultCodeOk(jo)) {
                clubQueryFailDetail = diagnoseIntermediate("运动俱乐部 · 俱乐部查询",
                        "alipay.antsports.club.home.queryClubHome", jo,
                        "本轮俱乐部任务到此为止，下轮再试", "查询俱乐部首页");
                emitClubVerdicts();
                return;
            }
            JSONArray roomList = jo.getJSONArray("roomList");
            for (int i = 0; i < roomList.length(); i++) {
                // 检查可以购买好友的房号i
                JSONObject room = roomList.getJSONObject(i);
                String roomId = room.getString("roomId");

                // 收取训练好友能量
                if (bubbleRun && room.has("bubbleList")) {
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

                // 购买好友（✗整项不列：buyRun 仅非弹窗轮为真，弹窗轮任何选择都不触发）
                if (buyRun && clubTradeMemberType.getValue() != TradeMemberType.NONE) {
                    queryMemberPriceRanking(roomId);
                    TimeUtil.sleep(200);
                }
            }
            TimeUtil.sleep(200);

            // 训练好友
            JSONObject joTrain = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!SportsLog.resultCodeOk(joTrain)) {
                clubQueryFailDetail = diagnoseIntermediate("运动俱乐部 · 俱乐部查询",
                        "alipay.antsports.club.home.queryClubHome", joTrain,
                        "本轮俱乐部任务到此为止，下轮再试", "查询俱乐部首页");
                emitClubVerdicts();
                return;
            }
            JSONArray roomListTrain = joTrain.getJSONArray("roomList");
            if (trainRun) {
                for (int j = 0; j < roomListTrain.length(); j++) {
                    JSONObject roomTrain = roomListTrain.getJSONObject(j);
                    if (roomTrain.getJSONArray("memberList").length() != 0) {
                        JSONObject member = roomTrain.getJSONArray("memberList").getJSONObject(0);
                        trainMember(member);
                        TimeUtil.sleep(1000);
                    }
                }
            }

            //蹲点训练好友
            JSONObject autoTrain = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!SportsLog.resultCodeOk(autoTrain)) {
                clubQueryFailDetail = diagnoseIntermediate("运动俱乐部 · 俱乐部查询",
                        "alipay.antsports.club.home.queryClubHome", autoTrain,
                        "本轮俱乐部任务到此为止，下轮再试", "查询俱乐部首页");
                emitClubVerdicts();
                return;
            }
            roomListTrain = autoTrain.getJSONArray("roomList");
            // 蹲点训练随 △训练段：弹窗轮只随训练勾选排蹲点；子任务迟到触发
            // 只认创建轮快照，不现读 ExecContext
            if (trainRun) {
                ExecContext.Snapshot trainSnapshot = ExecContext.snapshot();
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
                                if (trainSnapshot.isUnitSelected("clubTrainItemType")) {
                                    autoTrainMember(roomId, gmtEnd, trainSnapshot);
                                }
                            }, updateTime));
                        }
                        TimeUtil.sleep(200);
                    }
                }
            }
            // 没气泡、没空房可抢、也没人可训时由聚合定论出一条跳过
            // （蹲点子任务只是排期查询，不算本轮动作）
            emitClubVerdicts();
        } catch (Throwable t) {
            Log.err(TAG, "queryClubHome err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (clubQueryFailDetail == null) {
                clubQueryFailDetail = "俱乐部查询异常（" + t.getClass().getSimpleName() + "）";
            }
            emitClubVerdicts();
        }
    }

    // 抢好友大战-收集运动能量
    private void collectBubble(String bubbleId, String bubbleType) {
        boolean counted = false;
        try {
            JSONObject jo = new JSONObject(AntSportsRpcCall.collectBubble(bubbleId));
            if (SportsLog.success(jo)) {
                JSONObject ja = jo.getJSONObject("data");
                String collectCoin = ja.getString("changeAmount");
                SportsLog.runtime("俱乐部气泡收取" + bubbleType + "获得 " + collectCoin + " 运动能量");
                clubBubbleOk++;
                counted = true;
                Log.addReward("运动能量", parseAmount(collectCoin));
            } else {
                clubBubbleFail++;
                counted = true;
                diagnoseIntermediate("俱乐部气泡 · 收取",
                        "com.alipay.neverland.biz.rpc.pickBubbleTaskEnergy", jo,
                        "本轮未收成，下轮再试", "bubbleType=" + bubbleType);
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectBubble err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (!counted) {
                clubBubbleFail++;
            }
        }
    }

    // 抢好友大战-训练好友
    private void trainMember(JSONObject member) {
        boolean counted = false;
        try {
            String memberId = member.getString("memberId");
            String originBossId = member.getString("originBossId");
            JSONObject trainInfo = member.getJSONObject("trainInfo");

            String userName = UserIdMap.getShowName(originBossId);
            if (trainInfo.getBoolean("training")) {
                // 还在训练中，本轮没得训
                SportsLog.runtime("训练好友[" + userName + "]还在训练中，本轮跳过");
                clubTrainSkip++;
                counted = true;
                return;
            }
            {
                String itemType = TrainItemType.itemTypes[clubTrainItemType.getValue()];
                if (StringUtil.isEmpty(itemType)) {
                    // 训练动作选了「不训练」：整项记一个跳过，不按人头刷
                    clubTrainNone = true;
                    counted = true;
                    return;
                }

                String name = TrainItemType.nickNames[clubTrainItemType.getValue()];
                JSONObject queryTrainItemjo = new JSONObject(AntSportsRpcCall.queryTrainItem());
                if (!SportsLog.resultCodeOk(queryTrainItemjo)) {
                    clubTrainFail++;
                    counted = true;
                    diagnoseIntermediate("训练好友[" + userName + "] · 训练道具查询",
                            "alipay.antsports.club.train.queryTrainItem", queryTrainItemjo,
                            "本轮未训练，下轮再试", "查询训练道具");
                    return;
                }

                // 可以翻倍训练
                if (queryTrainItemjo.has("bizId")) {
                    String bizId = queryTrainItemjo.getString("bizId");
                    String taskAction = "SHOW_AD";
                    queryTrainItemjo = queryTrainItemjo.getJSONObject("taskDetail");
                    String taskId = queryTrainItemjo.getString("taskId");
                    JSONObject jo = new JSONObject(AntSportsRpcCall.DoubletrainMember(itemType, bizId, memberId, originBossId));
                    if (!SportsLog.resultCodeOk(jo)) {
                        clubTrainFail++;
                        counted = true;
                        diagnoseIntermediate("训练好友[" + userName + "] · 训练",
                                "alipay.antsports.club.train.trainMember", jo,
                                "本轮未训练，下轮再试", "itemType=" + itemType);
                        return;
                    }
                    SportsLog.runtime("训练好友[" + userName + "]" + name);
                    TimeUtil.sleep(7000);
                    jo = new JSONObject(AntSportsRpcCall.duublecompleteTask(bizId, taskAction, taskId));
                    if (!SportsLog.success(jo)) {
                        // 训练本身已成、翻倍未成：合并计数记一次失败，明细写明部分完成
                        clubTrainFail++;
                        counted = true;
                        diagnoseIntermediate("训练好友[" + userName + "] · 翻倍训练",
                                "com.alipay.sportshealth.biz.rpc.SportsHealthCoinTaskRpc.completeTask", jo,
                                "训练已成、翻倍未成，下轮再看", "taskId=" + taskId);
                        return;
                    }
                    SportsLog.runtime("翻倍训练好友[" + userName + "]" + name);
                    clubTrainOk++;
                    counted = true;
                } else {
                    JSONObject jo = new JSONObject(AntSportsRpcCall.trainMember(itemType, memberId, originBossId));
                    if (!SportsLog.resultCodeOk(jo)) {
                        clubTrainFail++;
                        counted = true;
                        diagnoseIntermediate("训练好友[" + userName + "] · 训练",
                                "alipay.antsports.club.train.trainMember", jo,
                                "本轮未训练，下轮再试", "itemType=" + itemType);
                        return;
                    }
                    SportsLog.runtime("训练好友[" + userName + "]" + name);
                    clubTrainOk++;
                    counted = true;
                }
            }

        } catch (Throwable t) {
            Log.err(TAG, "trainMember err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (!counted) {
                clubTrainFail++;
            }
        }
    }

    // 抢好友大战-蹲点训练
    private void autoTrainMember(String roomId, Long gmtEnd, ExecContext.Snapshot trainSnapshot) {
        String taskId = "TRAIN|" + roomId;
        if (!hasChildTask(taskId)) {
            addChildTask(new ChildModelTask(taskId, "TRAIN", () -> {
                if (trainSnapshot.isUnitSelected("clubTrainItemType")) {
                    AntSportsRpcCall.queryClubRoom(roomId);
                }
            }, gmtEnd));
            // 原先直接 substring(2, 8) + parseInt：roomId 长度不足或含非数字都会抛异常，连带整个模块出错；
            // 这里只用于日志展示，取不到就原样打 roomId
            String roomIdText = roomId.length() > 8 ? roomId.substring(2, 8) : roomId;
            SportsLog.runtime("蹲点训练添加[" + roomIdText + "号房]，在 " + TimeUtil.getCommonDate(gmtEnd) + " 执行");
        }
    }

    // 抢好友大战-抢购好友
    private void queryMemberPriceRanking(String roomId) {
        int energyBalance;
        boolean counted = false;
        try {
            JSONObject jo1 = new JSONObject(AntSportsRpcCall.queryClubHome());
            if (!SportsLog.resultCodeOk(jo1)) {
                clubBuyFail++;
                counted = true;
                diagnoseIntermediate("抢购好友 · 俱乐部查询",
                        "alipay.antsports.club.home.queryClubHome", jo1,
                        "本轮不抢购，下轮再试", "抢购前查询俱乐部首页");
                return;
            }
            JSONObject assetsInfo = jo1.getJSONObject("assetsInfo");
            energyBalance = assetsInfo.getInt("energyBalance");
            TimeUtil.sleep(200);
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryMemberPriceRankingEnergy(energyBalance));
            if (!SportsLog.resultCodeOk(jo)) {
                clubBuyFail++;
                counted = true;
                diagnoseIntermediate("抢购好友 · 价格榜查询",
                        "alipay.antsports.club.ranking.queryMemberPriceRanking", jo,
                        "本轮不抢购，下轮再试", "energyBalance=" + energyBalance);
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
                if (!SportsLog.resultCodeOk(joTrain)) {
                    clubBuyFail++;
                    counted = true;
                    diagnoseIntermediate("抢购好友 · 俱乐部查询",
                            "alipay.antsports.club.home.queryClubHome", joTrain,
                            "本轮不抢购，下轮再试", "抢购前复查训练房间");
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
                    if (buyMember(roomId, queryClubMember(jo))) {
                        clubBuyOk++;
                    } else {
                        clubBuyFail++;
                    }
                    counted = true;
                    return;
                }
            }
            // 榜单看完没有可抢的（太贵/已是自己人/不在名单）：本轮跳过
            SportsLog.runtime("抢购好友没有可抢的（太贵/已是自己人/不在名单），本轮跳过");
            clubBuySkip++;
            counted = true;
        } catch (Throwable t) {
            Log.err(TAG, "queryMemberPriceRanking err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else if (!counted) {
                clubBuyFail++;
            }
        }
    }

    private JSONObject queryClubMember(JSONObject member) {
        try {
            String memberId = member.getString("memberId");
            String originBossId = member.getString("originBossId");
            JSONObject jo = new JSONObject(AntSportsRpcCall.queryClubMember(memberId, originBossId));
            if (SportsLog.resultCodeOk(jo)) {
                JSONObject priceInfo = jo.getJSONObject("member").getJSONObject("priceInfo");
                member.put("priceInfo", priceInfo);

                return member;
            }
            diagnoseIntermediate("抢购好友 · 好友价格查询",
                    "alipay.antsports.club.trade.queryClubMember", jo,
                    "本轮不抢购该好友", "查询好友价格信息");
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
            if (SportsLog.resultCodeOk(jo)) {
                String userName = UserIdMap.getShowName(originBossId);
                int price = member.getInt("price");
                SportsLog.runtime("抢购好友[" + userName + "]来自[" + currentBossShowName
                        + "]，花费 " + price + " 运动能量");
                Log.addSpending("运动能量", price);
                Toast.show("好友大战🉐抢购[" + userName + "]来自[" + currentBossShowName + "]花费[" + price + "健康能量]");
                return true;
            } else {
                diagnoseIntermediate("抢购好友 · 抢购",
                        "alipay.antsports.club.trade.buyMember", jo,
                        "本轮未抢成，下轮再试", "抢购好友");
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
            if (!SportsLog.success(jo)) {
                diagnoseIntermediate("运动币兑好礼 · 商品查询",
                        "com.alipay.sportshealth.biz.rpc.SportsHealthItemCenterRpc.queryItemDetail", jo,
                        "本轮不兑换", "itemId=" + itemId);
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
            if (!SportsLog.success(jo)) {
                diagnoseIntermediate("运动币兑好礼[" + itemTitle + "] · 兑换",
                        "com.alipay.sportshealth.biz.rpc.SportsHealthItemCenterRpc.exchangeItem", jo,
                        "本轮未兑成", "itemId=" + itemId + "；valueCoinCount=" + valueCoinCount);
                return;
            }
            jo = jo.getJSONObject("data");
            if (jo.optBoolean("exgSuccess")) {
                SportsLog.result("运动币兑好礼 完成：兑换[" + itemTitle + "]花费 "
                        + valueCoinCount + " 运动币");
                Log.addSpending("运动币", valueCoinCount);
            } else {
                SportsLog.runtime("运动币兑好礼[" + itemTitle + "]兑换未确认成功");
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
            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                int energy = data.getInt("modifyCount");
                if (energy > 0) {
                    SportsLog.runtime("健康岛领取奖励[" + rewardName + "]获得 " + energy + "g 健康能量");
                    Log.addReward("健康能量g", energy);
                }
                return true;
            }
            diagnoseIntermediate("健康岛领取奖励[" + rewardName + "] · 领奖",
                    "com.alipay.neverland.biz.rpc.receiveSpecialPrize", jsonResult,
                    "本轮未领到，下轮再试", "sceneType=" + sceneType);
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
            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                int continuousDay = data.getJSONObject("continuousSignInfo").getInt("continuitySignedDayCount");
                int reward = data.getJSONObject("continuousDoSignInVO").getInt("rewardAmount");
                SportsLog.runtime("健康岛连续签到第 " + continuousDay + " 天，获得 "
                        + reward + "g 健康能量");
                Log.addReward("健康能量g", reward);
                return true;
            }
            diagnoseIntermediate("健康岛签到 · 签到",
                    "com.alipay.neverland.biz.rpc.takeSign", jsonResult,
                    "本轮未签到，下轮再试", "健康岛每日签到");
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

            if (SportsLog.success(jsonResult)) {
                String taskName = task.getString("title");
                JSONObject data = jsonResult.getJSONObject("data");
                JSONArray rewards = data.optJSONArray("userItems");
                if (rewards == null) {
                    SportsLog.runtime("健康岛任务[" + taskName + "]领奖响应缺奖励列表");
                    return false;
                }
                ArrayList<String> rewardList = parseRewards(rewards);
                SportsLog.runtime("健康岛任务[" + taskName + "]领取奖励，获得 " + rewardList);
                return true;
            }
            diagnoseIntermediate("健康岛任务[" + task.optString("title") + "] · 领奖",
                    "com.alipay.neverland.biz.rpc.taskReceive", jsonResult,
                    "本轮未领到，下轮再试", "健康岛任务中心领奖");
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
            if (SportsLog.success(jsonResult)) {
                String taskName = task.getString("title");
                SportsLog.runtime("健康岛任务[" + taskName + "]完成上报已确认");
                TimeUtil.sleep(1000);
                return true;
            }
            diagnoseIntermediate("健康岛任务[" + task.optString("title") + "] · 完成上报",
                    "com.alipay.neverland.biz.rpc.taskSend", jsonResult,
                    "本轮未完成，下轮再试", "健康岛任务中心完成上报");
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
            if (SportsLog.success(jsonResult)) {
                neverlandPumpOk++;
                JSONObject data = jsonResult.getJSONObject("data");
                JSONArray mapAwards = data.optJSONArray("mapAwards");
                int step = mapAwards == null || mapAwards.length() == 0
                        ? 0 : mapAwards.optJSONObject(0).optInt("step", 0);
                int leftCount = data.optInt("leftCount", 0);
                SportsLog.runtime("健康岛能量泵[" + mapName + "]前进了 " + step + " 步");

                JSONArray rewards = data.optJSONArray("userItems");
                ArrayList<String> rewardList = rewards == null ? new ArrayList<>() : parseRewards(rewards);
                if (!rewardList.isEmpty()) {
                    SportsLog.runtime("健康岛能量泵[" + mapName + "]获得 " + rewardList);
                }

                JSONObject starData = data.optJSONObject("starData");
                int currentStar = starData == null ? 0 : starData.optInt("curr", 0);
                int totalStar = starData == null ? 0 : starData.optInt("count", 0);
                return leftCount >= 5 && currentStar < totalStar;
            }
            neverlandPumpFailed = true;
            diagnoseIntermediate("健康岛能量泵[" + mapName + "] · 前进",
                    "com.alipay.neverland.biz.rpc.walkGrid", jsonResult,
                    "本轮停止能量泵，下轮再试", "mapId=" + mapId);
        } catch (Exception e) {
            neverlandPumpFailed = true;
            Log.err(TAG, "walkGrid err:", e);
        }
        return false;
    }

    public static int build(String branchId, String mapId, String mapName, int multiNum) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.build(branchId, mapId, multiNum));
            if (SportsLog.success(jsonResult)) {
                neverlandPumpOk++;
                // 建造消耗健康能量（日志口径 multiNum*5g），记花费不混收益
                Log.addSpending("健康能量g", multiNum * 5L);
                JSONObject data = jsonResult.getJSONObject("data");
                JSONObject endStageInfo = data.getJSONObject("endStageInfo");
                int buildingEnergyFinal = endStageInfo.optInt("buildingEnergyFinal");
                String buildingId = endStageInfo.optString("buildingId");
                int endbuildingEnergyProcess = endStageInfo.optInt("buildingEnergyProcess");
                SportsLog.runtime("健康岛能量泵[" + mapName + "]建造进度 " + endbuildingEnergyProcess + "/" + buildingEnergyFinal + "，消耗 " + multiNum * 5 + "g 能量");
                JSONArray rewards = data.getJSONArray("rewards");
                ArrayList<String> rewardList = parseRewards(rewards);
                if (!rewardList.isEmpty()) {
                    SportsLog.runtime("健康岛能量泵[" + mapName + "]获得 " + rewardList);
                }
                return buildingEnergyFinal - endbuildingEnergyProcess;
            }
            neverlandPumpFailed = true;
            diagnoseIntermediate("健康岛能量泵[" + mapName + "] · 建造",
                    "com.alipay.neverland.biz.rpc.build", jsonResult,
                    "本轮停止建造，下轮再试", "mapId=" + mapId + "；multiNum=" + multiNum);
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

            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                JSONArray prizes = data.getJSONArray("prizes");
                int totalEnergy = 0;
                for (int i = 0; i < prizes.length(); i++) {
                    totalEnergy += prizes.getJSONObject(i).getInt("prizeCount");
                }

                String taskName = task.optString("title", "浏览商品15s得健康能量");
                SportsLog.runtime("健康岛浏览任务[" + taskName + "]获得 "
                        + totalEnergy + "g 健康能量");
                Log.addReward("健康能量g", totalEnergy);
                return true;
            }
            diagnoseIntermediate("健康岛浏览任务[" + task.optString("title", "浏览商品15s得健康能量") + "] · 领奖",
                    "com.alipay.neverland.biz.rpc.energyReceive", jsonResult,
                    "本轮未领到，下轮再试", "健康岛浏览任务领奖");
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
            if (!SportsLog.success(jsonResult)) {
                fail("健康岛离线奖励", "健康岛离线奖励", "健康岛离线奖励 · 领奖",
                        "com.alipay.neverland.biz.rpc.offlineAward", jsonResult,
                        "本轮未领到，下轮再试", "领取健康岛离线奖励");
                return;
            }
            JSONObject data = jsonResult.getJSONObject("data");
            JSONArray rewards = data.optJSONArray("userItems");
            ArrayList<String> rewardList = rewards == null ? new ArrayList<>() : parseRewards(rewards);
            if (!rewardList.isEmpty()) {
                SportsLog.task("健康岛离线奖励", Log.Bucket.SUCCESS, "获得 " + rewardList);
            } else {
                SportsLog.task("健康岛离线奖励", Log.Bucket.SKIPPED, "没有可领离线奖励");
            }
        } catch (Exception e) {
            Log.err(TAG, "offlineAward err:", e);
            reportException("健康岛离线奖励", e);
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
            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                String energy = data.getString("changeAmount");
                SportsLog.runtime("健康岛气泡领取奖励[" + rewardName + "]获得 "
                        + energy + "g 健康能量");
                Log.addReward("健康能量g", parseAmount(energy));
                return true;
            }
            diagnoseIntermediate("健康岛气泡[" + rewardName + "] · 领奖",
                    "com.alipay.neverland.biz.rpc.pickBubbleTaskEnergy", jsonResult,
                    "本轮未领到，下轮再试", "健康岛气泡领奖");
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
            if (!SportsLog.success(jsonResult)) {
                // 首页查询失败并进主任务定论，不另拆查询键
                fail("健康岛首页", "健康岛首页", "健康岛首页 · 查询",
                        "com.alipay.neverland.biz.rpc.queryBaseinfo", jsonResult,
                        "本轮不做首页相关任务，下轮再试", "查询健康岛首页");
                return;
            }
            JSONObject data = jsonResult.getJSONObject("data");
            // 处理离线奖励（无独立开关，随首页段领取；首页段弹窗轮只随
            // 能量泵/活动奖励勾选进，选其他健康岛项不顺带）
            if (data.getJSONArray("offlineAwards").length() > 0) {
                receiveOfflineReward();
            }
            if (neverlandPumpRun()) {
                // 能量泵本轮进过判断：走没走、成没成都由 neverlandrun 收尾定论
                neverlandPumpSeen = true;
            }

            // 处理普通岛能量泵任务
            if (!data.optBoolean("newGame") && neverlandPumpRun()) {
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
            if (data.optBoolean("newGame") && neverlandPumpRun()) {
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
            if (neverlandActivityRun()) {
                //领取活动岛奖励
                if (!data.optBoolean("newGame")) {
                    SportsLog.task("活动岛奖励", Log.Bucket.SKIPPED, "当前不是活动岛");
                } else {
                    String branchId = data.getString("branchId");
                    String mapId = data.getString("mapId");
                    String mapName = data.getString("mapName");
                    jsonResult = new JSONObject(AntSportsRpcCall.queryMapDetail(mapId));
                    if (!SportsLog.success(jsonResult)) {
                        fail("活动岛奖励", "活动岛奖励", "活动岛奖励 · 地图查询",
                                "com.alipay.neverland.biz.rpc.queryMapDetail", jsonResult,
                                "本轮不领活动岛奖励，下轮再试", "mapId=" + mapId);
                    } else {
                        JSONObject dataMapDetail = jsonResult.getJSONObject("data");
                        JSONObject baseMapInfo = dataMapDetail.getJSONObject("baseMapInfo");
                        boolean any = false;
                        int awardOk = 0;
                        int awardFail = 0;
                        if (baseMapInfo.getInt("currentPercent") == 100 && baseMapInfo.optString("status").equals("FINISH_NOT_REWARD")) {
                            JSONArray rewards = baseMapInfo.getJSONArray("rewards");
                            for (int i = 0; i < rewards.length(); i++) {
                                JSONObject reward = rewards.getJSONObject(i);
                                if (reward.optString("prizeStatus").equals("待领取")) {
                                    any = true;
                                    String itemId = reward.optString("itemId");
                                    JSONObject mapChooseRewardjo = new JSONObject(AntSportsRpcCall.mapChooseReward(branchId, mapId, itemId));
                                    if (SportsLog.success(mapChooseRewardjo)) {
                                        data = mapChooseRewardjo.getJSONObject("data");
                                        JSONObject specialActivityReceiveResult = data.getJSONObject("specialActivityReceiveResult");
                                        JSONArray prizes = specialActivityReceiveResult.getJSONArray("prizes");
                                        JSONObject prize = prizes.getJSONObject(0);
                                        String subTitle = prize.optString("subTitle");
                                        String title = prize.optString("title");
                                        // 奖品只有标题文案、没有结构化数量，只记任务不猜收益
                                        SportsLog.runtime("活动岛领取奖励[" + subTitle
                                                + "]获得[" + title + "]（面额未确认不计收益）");
                                        awardOk++;
                                    } else {
                                        awardFail++;
                                        diagnoseIntermediate("活动岛奖励 · 领奖",
                                                "com.alipay.neverland.biz.rpc.mapChooseReward",
                                                mapChooseRewardjo, "本轮未领到，下轮再试",
                                                "mapId=" + mapId);
                                    }
                                }
                            }
                        }
                        if (!any) {
                            // 岛还没建满，或满了但没有待领取的
                            SportsLog.task("活动岛奖励", Log.Bucket.SKIPPED,
                                    "岛未建满或没有待领取奖励");
                        } else {
                            // 逐奖品明细只进运行，合并计数一次定论
                            SportsLog.task("活动岛奖励", aggregateBucket(awardOk, awardFail, 0),
                                    tallyText("份", awardOk, awardFail, 0, 0)
                                            + (awardOk > 0 ? "，面额未确认不计收益" : ""));
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.err(TAG, "queryBaseInfo err:", e);
            reportException("健康岛首页", e);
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
        if (attempt == 0) {
            neverlandBubbleOk = 0;
            neverlandBubbleFail = 0;
        }
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryBubbleTask());
            if (!SportsLog.success(jsonResult)) {
                if (attempt == 0) {
                    // 查询失败并进主任务定论，不另拆查询键
                    fail("健康岛气泡", "健康岛气泡", "健康岛气泡 · 查询",
                            "com.alipay.neverland.biz.rpc.queryBubbleTask", jsonResult,
                            "本轮不做气泡任务，下轮再试", "查询健康岛气泡任务");
                } else {
                    neverlandBubbleFail++;
                    diagnoseIntermediate("健康岛气泡 · 复查",
                            "com.alipay.neverland.biz.rpc.queryBubbleTask", jsonResult,
                            "本轮停止气泡任务，下轮再试", "复查健康岛气泡任务");
                }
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
                        if (ok) {
                            neverlandBubbleOk++;
                            TimeUtil.sleep(1000);
                            needRetry = true;
                        } else {
                            neverlandBubbleFail++;
                        }
                    } else if ("STRATEGY_BALL".equals(task.getString("taskId"))) {
                        any = true;
                        if (receiveSpecialPrize(task.getString("taskId") + "_ACTIVITY", title)) {
                            neverlandBubbleOk++;
                        } else {
                            neverlandBubbleFail++;
                        }
                    } else if ("SIGN_BALL".equals(task.getString("taskId"))) {
                        any = true;
                        // 签到与每日签到同键定论，不并进气泡计数
                        boolean ok = signIn();
                        SportsLog.task("健康岛签到", ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                                ok ? "气泡签到已确认" : "气泡签到未成功");
                    }
                    break;
                }
                if (bubbleTaskStatus.equals("TO_RECEIVE")) {
                    any = true;
                    // 已完成任务，领取奖励
                    String recordId = task.getString("medEnergyBallInfoRecordId");
                    if (receiveBubbleReward(recordId, title)) {
                        neverlandBubbleOk++;
                    } else {
                        neverlandBubbleFail++;
                    }
                    break;
                }
            }
            // 如果有任务触发了状态变更，重试一次
            if (needRetry) {
                if (attempt >= MAX_SELF_RETRY) {
                    SportsLog.runtime("健康岛气泡任务重试达到上限，本轮停止");
                } else {
                    queryAndProcessBubbleTasks(attempt + 1);
                }
            }
            if (attempt == 0) {
                // 逐气泡明细只进运行，跨递归合并计数一次定论
                if (neverlandBubbleOk + neverlandBubbleFail > 0) {
                    SportsLog.task("健康岛气泡",
                            aggregateBucket(neverlandBubbleOk, neverlandBubbleFail, 0),
                            tallyText("个", neverlandBubbleOk, neverlandBubbleFail, 0, 0));
                } else if (!any) {
                    SportsLog.task("健康岛气泡", Log.Bucket.SKIPPED, "没有可做的气泡任务");
                }
            }
        } catch (Exception e) {
            Log.err(TAG, "queryBubbleTask err:", e);
            if (attempt == 0) {
                reportException("健康岛气泡", e);
            } else if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                neverlandBubbleFail++;
            }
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
            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                JSONObject starData = data.getJSONObject("starData");
                return data.getBoolean("canWalk") && starData.getInt("curr") < starData.getInt("count");
            }
            neverlandPumpFailed = true;
            diagnoseIntermediate("健康岛能量泵 · 地图查询",
                    "com.alipay.neverland.biz.rpc.queryMapInfo", jsonResult,
                    "本轮不前进，下轮再试", "mapId=" + mapId);
        } catch (Exception e) {
            Log.err(TAG, "canWalkGrid err:", e);
            if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                neverlandPumpFailed = true;
            }
        }
        return false;
    }

    public static boolean canBuild(String mapId) {
        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryMapDetail(mapId));
            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                JSONObject baseMapInfo = data.getJSONObject("baseMapInfo");
                return baseMapInfo.getBoolean("newIsLandFlg") && baseMapInfo.getInt("currentPercent") < 100;
            }
            neverlandPumpFailed = true;
            diagnoseIntermediate("健康岛能量泵 · 地图查询",
                    "com.alipay.neverland.biz.rpc.queryMapDetail", jsonResult,
                    "本轮不建造，下轮再试", "mapId=" + mapId);
        } catch (Exception e) {
            Log.err(TAG, "canBuild err:", e);
            if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                neverlandPumpFailed = true;
            }
        }
        return false;
    }

    /**
     * 处理签到逻辑
     */
    public void processSignIn() {
        // ✓健康岛签到强制选中时绕已签标记，服务端 signedToday 状态兜底
        if (doneToday("NeverLand::SIGN", QUERY_SIGN)) {
            SportsLog.task("健康岛签到", Log.Bucket.SKIPPED, "今日已签到");
            return;
        }

        try {
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.querySign());
            if (!SportsLog.success(jsonResult)) {
                fail("健康岛签到", "健康岛签到", "健康岛签到 · 签到查询",
                        "com.alipay.neverland.biz.rpc.querySign", jsonResult,
                        "本轮未签到，下轮再试", "查询健康岛签到状态");
                return;
            }

            JSONObject data = jsonResult.getJSONObject("data");
            if (!data.has("days")) {
                SportsLog.failRaw("健康岛签到", "健康岛签到", "健康岛签到 · 签到查询",
                        "com.alipay.neverland.biz.rpc.querySign", "EMPTY_DAYS",
                        "签到查询响应缺 days", jsonResult.toString(),
                        "本轮未签到，下轮再试", false, "查询健康岛签到状态");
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
                        SportsLog.task("健康岛签到", Log.Bucket.SUCCESS, "签到已确认");
                        return;
                    }
                }
            }

            // 检查连续签到状态（请求顺序与原来一致：服务端说今日已签就不再调签到）
            if (data.has("continuousSignInfo")) {
                JSONObject continuousInfo = data.getJSONObject("continuousSignInfo");
                if (continuousInfo.optBoolean("signedToday")) {
                    Status.flagToday("NeverLand::SIGN");
                    SportsLog.task("健康岛签到", Log.Bucket.SKIPPED, "今日已签到");
                    return;
                }
                tried = true;
                if (signIn()) {
                    Status.flagToday("NeverLand::SIGN");
                    SportsLog.task("健康岛签到", Log.Bucket.SUCCESS, "签到已确认");
                    return;
                }
            }
            // 试过没成是失败；列表里今天本就签着、没得签是跳过
            SportsLog.task("健康岛签到", tried ? Log.Bucket.FAILED : Log.Bucket.SKIPPED,
                    tried ? "签到未成功" : "今日已签到");
        } catch (Exception e) {
            Log.err(TAG, "processSignIn err:", e);
            reportException("健康岛签到", e);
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
            if (!SportsLog.success(jsonResult)) {
                if (attempt == 0) {
                    fail("健康岛任务中心", "健康岛任务中心", "健康岛任务中心 · 查询",
                            "com.alipay.neverland.biz.rpc.queryTaskCenter", jsonResult,
                            "本轮不做任务中心任务，下轮再试", "查询健康岛任务中心");
                } else {
                    diagnoseIntermediate("健康岛任务中心 · 复查",
                            "com.alipay.neverland.biz.rpc.queryTaskCenter", jsonResult,
                            "本轮停止任务中心任务，下轮再试", "复查健康岛任务中心");
                }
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
                        SportsLog.task(taskKey, "健康岛任务[" + task.optString("title", taskKey) + "]",
                                Log.Bucket.SKIPPED, "轻任务暂不支持");
                    } else if ("PROMOKERNEL_TASK".equals(taskType)) {
                        any = true;
                        boolean ok = completeTask(task);
                        SportsLog.task(taskKey, "健康岛任务[" + task.optString("title", taskKey) + "]",
                                ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                                ok ? "完成上报已确认" : "完成上报未成功");
                        if (ok) {
                            task.put("taskStatus", "TO_RECEIVE");
                            TimeUtil.sleep(2000);
                            needRetry = true;
                        }
                    }
                } else if ("TO_RECEIVE".equals(status)) {
                    any = true;
                    boolean ok = receiveTaskReward(task);
                    SportsLog.task(taskKey, "健康岛任务[" + task.optString("title", taskKey) + "]",
                            ok ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                            ok ? "领取奖励已确认" : "领奖未成功");
                    if (ok) {
                        TimeUtil.sleep(1000);
                        needRetry = true;
                    }
                }
            }
            if (!any && attempt == 0) {
                SportsLog.task("健康岛任务中心", Log.Bucket.SKIPPED, "没有待做或待领的任务");
            }

            if (needRetry) {
                if (attempt >= MAX_SELF_RETRY) {
                    SportsLog.runtime("健康岛任务中心重试达到上限，本轮停止");
                    return;
                }
                processTaskCenter(attempt + 1);
            }
        } catch (Exception e) {
            Log.err(TAG, "processTaskCenter err:", e);
            if (attempt == 0) {
                reportException("健康岛任务中心", e);
            } else if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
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
            if (!SportsLog.success(jsonResult)) {
                if (attempt == 0) {
                    fail("健康岛浏览任务", "健康岛浏览任务", "健康岛浏览任务 · 查询",
                            "com.alipay.neverland.biz.rpc.queryTaskInfo", jsonResult,
                            "本轮不做浏览任务，下轮再试", "查询健康岛浏览任务");
                } else {
                    diagnoseIntermediate("健康岛浏览任务 · 复查",
                            "com.alipay.neverland.biz.rpc.queryTaskInfo", jsonResult,
                            "本轮停止浏览任务，下轮再试", "复查健康岛浏览任务");
                }
                return;
            }

            JSONObject data = jsonResult.getJSONObject("data");
            JSONArray tasks = data.optJSONArray("taskInfos");
            if (tasks == null || tasks.length() == 0) {
                if (attempt == 0) {
                    SportsLog.task("健康岛浏览任务", Log.Bucket.SKIPPED, "没有可做的浏览任务");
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
                        SportsLog::result, new TaskAttemptPolicy.Site("AntSportsTaskList", "运动任务", taskName, "",
                                (k) -> probeBrowseStatus(taskName)));
                // 计数已由 TaskAttemptPolicy 按同键定论；这里只补它不出的最终行
                if (outcome == Outcome.DONE) {
                    SportsLog.result("健康岛浏览任务[" + taskName + "] 完成");
                    hasNewTask = true;
                } else if (outcome == Outcome.TRIGGERED) {
                    SportsLog.result("健康岛浏览任务[" + taskName + "] 待处理：已申报，下轮列表复核");
                } else if (outcome == Outcome.RETRY) {
                    SportsLog.result("健康岛浏览任务[" + taskName + "] 待处理：临时故障，下轮重试");
                }
            }

            if (hasNewTask) {
                if (attempt >= MAX_SELF_RETRY) {
                    SportsLog.runtime("健康岛浏览任务重试达到上限，本轮停止");
                    return;
                }
                processBrowseTasks(attempt + 1);
            }
        } catch (Exception e) {
            Log.err(TAG, "processBrowseTasks err:", e);
            if (attempt == 0) {
                reportException("健康岛浏览任务", e);
            } else if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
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
            if (SportsLog.success(jsonResult)) {
                JSONObject data = jsonResult.getJSONObject("data");
                return Integer.parseInt(data.getString("balance"));
            }
            neverlandPumpFailed = true;
            diagnoseIntermediate("健康岛能量泵 · 能量查询",
                    "com.alipay.neverland.biz.rpc.queryUserAccount", jsonResult,
                    "本轮按能量不足处理，下轮再试", "查询健康岛能量余额");
        } catch (Exception e) {
            Log.err(TAG, "queryUserEnergy err:", e);
            if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                neverlandPumpFailed = true;
            }
        }
        return 0;
    }

    /** 弹窗轮是否勾了任一健康岛 unit（决定 run 是否进健康岛段）。 */
    private boolean anyNeverlandUnitSelected() {
        return unitSelected(QUERY_SIGN) || unitSelected(QUERY_TASK_CENTER)
                || unitSelected("neverlandBrowse") || unitSelected(QUERY_BUBBLE_TASK)
                || unitSelected(WALK_GRID) || unitSelected(MapListSwitch)
                || unitSelected(awardspecialActivityReceive);
    }

    /** △能量泵本轮是否跑：父开关与自身开关强制都不绕，次数/能量下限参数照原值。 */
    private boolean neverlandPumpRun() {
        return unitSelected(WALK_GRID) && neverLand.isRawOn() && WALK_GRID.isRawOn();
    }

    /** ✓领活动奖励本轮是否跑：强制绕父开关 neverLand 与自身开关两层。 */
    private boolean neverlandActivityRun() {
        return unitSelected(awardspecialActivityReceive)
                && switchOn(neverLand, "awardspecialActivityReceive")
                && switchOn(awardspecialActivityReceive);
    }

    /**
     * 健康岛首页段（离线奖励/能量泵/活动奖励）本轮是否进：非弹窗轮照旧每轮进；
     * 弹窗轮只随能量泵或活动奖励勾选进，选签到/任务等不顺带首页段。
     * 离线奖励无独立开关，随首页段领取。
     */
    private boolean neverlandBaseInfoRun() {
        return unlistedAllowed() || neverlandPumpRun() || neverlandActivityRun();
    }

    public void neverlandrun() {
        neverlandPumpSeen = false;
        neverlandPumpOk = 0;
        neverlandPumpFailed = false;
        try {
            // 健康岛子项逐处门控：✓ 强制绕父开关 neverLand 与自身开关，
            // △能量泵不绕，✗红包碎片兑换弹窗轮不触发；选了开关没开记跳过说明
            // 处理签到
            if (unitSelected(QUERY_SIGN) && switchOn(neverLand, "QUERY_SIGN")
                    && switchOn(QUERY_SIGN)) {
                processSignIn();
            } else if (popupRound() && unitSelected(QUERY_SIGN)) {
                Log.configItemSkipped("健康岛签到", "QUERY_SIGN",
                        "需先开开关：健康岛 | 开启与健康岛 | 每日签到");
            }
            // 处理任务中心
            if (unitSelected(QUERY_TASK_CENTER) && switchOn(neverLand, "QUERY_TASK_CENTER")
                    && switchOn(QUERY_TASK_CENTER)) {
                processTaskCenter();
            } else if (popupRound() && unitSelected(QUERY_TASK_CENTER)) {
                Log.configItemSkipped("健康岛做任务", "QUERY_TASK_CENTER",
                        "需先开开关：健康岛 | 开启与健康岛 | 做任务 加能量");
            }
            // 处理浏览任务（✓日常浏览无独立开关，强制绕父开关）
            if (unitSelected("neverlandBrowse") && switchOn(neverLand, "neverlandBrowse")) {
                processBrowseTasks();
            } else if (popupRound() && unitSelected("neverlandBrowse")) {
                Log.configItemSkipped("健康岛日常浏览", "neverlandBrowse",
                        "需先开开关：健康岛 | 开启");
            }
            // 处理气泡任务
            if (unitSelected(QUERY_BUBBLE_TASK) && switchOn(neverLand, "QUERY_BUBBLE_TASK")
                    && switchOn(QUERY_BUBBLE_TASK)) {
                queryAndProcessBubbleTasks();
            } else if (popupRound() && unitSelected(QUERY_BUBBLE_TASK)) {
                Log.configItemSkipped("健康岛领能量球", "QUERY_BUBBLE_TASK",
                        "需先开开关：健康岛 | 开启与健康岛 | 领取能量球奖励");
            }
            if (popupRound() && unitSelected(WALK_GRID) && !neverlandPumpRun()) {
                Log.configItemSkipped("健康岛能量泵", "WALK_GRID",
                        "需先开开关：健康岛 | 开启与健康岛 | 能量泵");
            }
            if (popupRound() && unitSelected(awardspecialActivityReceive)
                    && !neverlandActivityRun()) {
                Log.configItemSkipped("健康岛领活动奖励", "awardspecialActivityReceive",
                        "需先开开关：健康岛 | 开启与健康岛 | 领取活动岛奖励");
            }
            // 处理基础信息相关任务（能量泵/活动奖励在段内各自门控）
            if (neverlandBaseInfoRun()) {
                queryBaseInfoAndProcess();
            }
            // 自动切岛
            if (unitSelected(MapListSwitch) && switchOn(neverLand, "MapListSwitch")
                    && switchOn(MapListSwitch)) {
                queryMapListSwitch();
            } else if (popupRound() && unitSelected(MapListSwitch)) {
                Log.configItemSkipped("健康岛自动切岛", "MapListSwitch",
                        "需先开开关：健康岛 | 开启与健康岛 | 自动切岛");
            }
            // 红包碎片兑换（F 原样：只换即将到期碎片、指定礼品、每日一次；
            // ✗整项不列，仅非弹窗轮按原开关跑，弹窗轮任何选择都不触发）
            if (unlistedAllowed() && neverLand.isRawOn()
                    && neverlandExchangeEnable.isRawOn()) {
                exchangeExpiringPieces();
            }
        } catch (Exception e) {
            Log.err(TAG, "run err:", e);
        } finally {
            // 能量泵/建造是循环（切岛后还会再跑一遍首页），收尾一次定论：
            // 动过算成功；一次没动分清是接口被拒，还是能量不够/岛已满的正常跳过
            if (neverlandPumpSeen) {
                if (neverlandPumpOk > 0) {
                    SportsLog.task("健康岛能量泵",
                            neverlandPumpFailed ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                            "成功 " + neverlandPumpOk + " 次"
                                    + (neverlandPumpFailed ? "，部分上报/查询未成功" : ""));
                } else if (neverlandPumpFailed) {
                    SportsLog.task("健康岛能量泵", Log.Bucket.FAILED, "能量泵上报/查询未成功");
                } else {
                    SportsLog.task("健康岛能量泵", Log.Bucket.SKIPPED,
                            "能量不够、岛已满或当前不可前进/建造");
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
            int lastMinutes = limitCountToday("neverlandExchangeLastQueryMinutes");
            if (lastMinutes > 0 && nowMinutes - lastMinutes < neverlandExchangeIntervalHours.getValue() * 60) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED, "未到查询间隔，本轮不查");
                return;
            }
            Status.setIntFlagToday("neverlandExchangeLastQueryMinutes", nowMinutes);
            JSONObject exchangeJo = new JSONObject(AntSportsRpcCall.neverlandQueryExchangeModule());
            JSONObject data = exchangeJo.optJSONObject("data");
            JSONObject mediumModule = data == null ? null : data.optJSONObject("mediumModule");
            JSONObject exchangePrizeModule = data == null ? null : data.optJSONObject("exchangePrizeModule");
            if (mediumModule == null || exchangePrizeModule == null) {
                SportsLog.failRaw("红包碎片兑换", "红包碎片兑换", "红包碎片兑换 · 兑换信息查询",
                        "com.alipay.neverland.biz.rpc.queryExchangeModule",
                        SportsLog.codeOf(exchangeJo), "未返回完整兑换信息", exchangeJo.toString(),
                        "本轮不兑换，下轮再试", SportsLog.expectedBusiness(exchangeJo),
                        "查询到期碎片与兑换目录");
                return;
            }
            String expiringAmount = mediumModule.optString("expiringAmount", "");
            if (!expiringAmount.matches("[0-9]{1,9}")) {
                SportsLog.failRaw("红包碎片兑换", "红包碎片兑换", "红包碎片兑换 · 兑换信息查询",
                        "com.alipay.neverland.biz.rpc.queryExchangeModule", "BAD_EXPIRING_AMOUNT",
                        "到期碎片数量格式不明确", exchangeJo.toString(),
                        "本轮不兑换，下轮再试", false, "查询到期碎片与兑换目录");
                return;
            }
            long expiring = Long.parseLong(expiringAmount);
            JSONArray exchangePrizes = exchangePrizeModule.optJSONArray("exchangePrizes");
            if (exchangePrizes == null || exchangePrizes.length() > 100) {
                SportsLog.failRaw("红包碎片兑换", "红包碎片兑换", "红包碎片兑换 · 兑换信息查询",
                        "com.alipay.neverland.biz.rpc.queryExchangeModule", "BAD_EXCHANGE_PRIZES",
                        "兑换目录格式不明确", exchangeJo.toString(),
                        "本轮不兑换，下轮再试", false, "查询到期碎片与兑换目录");
                return;
            }
            if (expiring == 0) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED, "没有即将到期的红包碎片");
                return;
            }
            String prizeId = neverlandExchangePrizeId.getValue();
            if (!neverlandExchangePieces.getValue() || prizeId == null || prizeId.isEmpty()) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED,
                        "有到期碎片，兑换未开启或尚未选择礼品；目录条目 " + exchangePrizes.length());
                return;
            }
            if (prizeId.length() > 128) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED, "指定礼品ID过长，不兑换");
                return;
            }
            JSONObject target = null;
            for (int i = 0; i < exchangePrizes.length(); i++) {
                JSONObject item = exchangePrizes.optJSONObject(i);
                if (item != null && prizeId.equals(item.optString("prizeId"))) {
                    if (target != null) {
                        SportsLog.failRaw("红包碎片兑换", "红包碎片兑换", "红包碎片兑换 · 目录核对",
                                "com.alipay.neverland.biz.rpc.queryExchangeModule", "DUPLICATE_PRIZE_ID",
                                "礼品ID重复，停止本轮", exchangeJo.toString(),
                                "本轮不兑换", false, "核对兑换目录");
                        return;
                    }
                    target = item;
                }
            }
            if (target == null) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED, "指定礼品不在当前目录");
                return;
            }
            String statusCode = target.optString("statusCode", "");
            String consumeAmount = target.optString("consumeMediumAmount", "");
            if (statusCode.isEmpty() || "POINT_NOT_ENOUGH".equals(statusCode) || !consumeAmount.matches("[0-9]{1,9}")) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED,
                        "POINT_NOT_ENOUGH".equals(statusCode)
                                ? "碎片不足，不满足兑换条件" : "礼品数量或状态不满足兑换条件");
                return;
            }
            long consume = Long.parseLong(consumeAmount);
            if (consume <= 0 || consume > expiring || consume > neverlandExchangeMaxPieces.getValue()) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED,
                        "兑换消耗超出到期碎片或配置上限");
                return;
            }
            String campId = exchangePrizeModule.optString("campId", "");
            if (campId.isEmpty() || campId.length() > 128) {
                SportsLog.failRaw("红包碎片兑换", "红包碎片兑换", "红包碎片兑换 · 兑换信息查询",
                        "com.alipay.neverland.biz.rpc.queryExchangeModule", "BAD_CAMP_ID",
                        "兑换活动标识缺失或过长", exchangeJo.toString(),
                        "本轮不兑换，下轮再试", false, "查询到期碎片与兑换目录");
                return;
            }
            if (limitFlagToday("neverlandExchangePieces")) {
                SportsLog.task("红包碎片兑换", Log.Bucket.SKIPPED, "今日已兑换过");
                return;
            }
            JSONObject result = new JSONObject(AntSportsRpcCall.neverlandDoMediumExchangePrize(prizeId, campId));
            if (!SportsLog.success(result)) {
                fail("红包碎片兑换", "红包碎片兑换", "红包碎片兑换 · 兑换",
                        "com.alipay.neverland.biz.rpc.doMediumExchangePrize", result,
                        "本轮未兑成，下轮再试", "consume=" + consume);
                return;
            }
            Status.flagToday("neverlandExchangePieces");
            SportsLog.task("红包碎片兑换", Log.Bucket.SUCCESS,
                    "兑换接口返回成功，消耗 " + consume + " 碎片，请核对官方奖励记录");
            // 碎片是花出去的，记花费；礼品本身没有结构化面额，不猜收益
            Log.addSpending("红包碎片", consume);
        } catch (Exception e) {
            Log.err(TAG, "exchangeExpiringPieces err:", e);
            reportException("红包碎片兑换", e);
        }
    }

    private void queryMapListSwitch() {
        try {
            //获取当前岛名字
            JSONObject jsonResult = new JSONObject(AntSportsRpcCall.queryBaseinfo());
            if (!SportsLog.success(jsonResult)) {
                fail("自动切岛", "自动切岛", "自动切岛 · 当前岛查询",
                        "com.alipay.neverland.biz.rpc.queryBaseinfo", jsonResult,
                        "本轮不切岛，下轮再试", "查询当前岛");
                return;
            }
            JSONObject thisdata = jsonResult.getJSONObject("data");
            String thismapName = thisdata.optString("mapName");

            //获取岛地图
            JSONObject jsonLandMap = new JSONObject(AntSportsRpcCall.queryMapList());
            if (!SportsLog.success(jsonLandMap)) {
                fail("自动切岛", "自动切岛", "自动切岛 · 岛列表查询",
                        "com.alipay.neverland.biz.rpc.queryMapList", jsonLandMap,
                        "本轮不切岛，下轮再试", "查询岛列表");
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
                    SportsLog.task("自动切岛", Log.Bucket.SKIPPED, "当前岛未完成，无需切换");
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
                                if (SportsLog.success(jo)) {
                                    SportsLog.runtime("自动切岛切换到[" + mapName + "]");
                                    switched = true;
                                    break;
                                }
                                diagnoseIntermediate("自动切岛 · 切换",
                                        "com.alipay.neverland.biz.rpc.mapChooseFree", jo,
                                        "继续尝试其他岛", "mapId=" + mapId);
                            }
                        }
                    }
                    // 当前岛已满却没切成（没可选岛或切换被拒）是失败，不是跳过
                    SportsLog.task("自动切岛", switched ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                            switched ? "已切换到新岛" : "当前岛已满但没切成（没可选岛或切换被拒）");
                    // 切岛后重跑首页段同样门控：弹窗轮只选切岛不顺带能量泵/活动奖励
                    if (neverlandBaseInfoRun()) {
                        queryBaseInfoAndProcess();
                    }
                }

            }
        } catch (Exception e) {
            Log.err(TAG, "queryMapListSwitch err:", e);
            reportException("自动切岛", e);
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
            if (SportsLog.success(jsonResult)) {
                return jsonResult.getJSONObject("resultObj").optBoolean("authStatus");
            }
            diagnoseIntermediate("健康岛 · 授权查询",
                    "alipay.antsigncenter.checkAuth", jsonResult,
                    "按未授权处理", "查询健康岛授权状态");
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
