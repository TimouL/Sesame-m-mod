package io.github.aw1y2z.sesame.model.task.antOrchard;

import io.github.aw1y2z.sesame.data.ActivityFertilizerDailyStats;
import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.entity.AlipayAntOrchardTaskList;
import io.github.aw1y2z.sesame.entity.AlipayOrchardChouChouLeTaskList;
import io.github.aw1y2z.sesame.entity.AlipayPlantScene;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchGiteePathModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchGiteeRepoModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchGiteeTokenModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.OrchardTeamModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.StringModelField;
import io.github.aw1y2z.sesame.model.task.antGame.GameTask;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameTaskTable;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameVendorReporter;
import io.github.aw1y2z.sesame.model.task.callapp.HandleTaskCall;
import io.github.aw1y2z.sesame.model.task.goldenbeans.GoldenBeansGameCenter;
import io.github.aw1y2z.sesame.model.task.goldenbeans.GoldenBeansMiner;
import io.github.aw1y2z.sesame.model.task.goldenbeans.GoldenBeansSupport;
import io.github.aw1y2z.sesame.model.task.xlight.XlightRpcCall;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.AntOrchardTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.OrchardChouChouLeTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.PlantSceneIdMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.*;


public class AntOrchard extends ModelTask {
    private static final String TAG = "AntOrchard";
    private static final String NAME = "农场";
    private static final ModelGroup GROUP = ModelGroup.ORCHARD;
    private String[] wuaList;
    private String userId;

    // 模型字段定义
    private IntegerModelField executeInterval;
    private BooleanModelField orchardListTask;
    private BooleanModelField AutoAntOrchardTaskList;
    private SelectModelField AntOrchardTaskList;
    private BooleanModelField orchardSpreadManure;
    private SelectModelField orchardSpreadManureSceneList;
    private IntegerModelField orchardSpreadManureCount;
    private BooleanModelField activityFertilizer;
    private BooleanModelField activityFertilizerExpand;

    // 0.1909：单开关 orchardAutoPlant 替代 orchardHarvest + orchardPlantNew（已删）。
    private BooleanModelField orchardAutoPlant;
    private BooleanModelField orchardAutoChangeSeed;
    private ChoiceModelField orchardTeamMode;
    private SelectModelField orchardTeamInviteList;
    private SelectModelField orchardTeamAcceptList;
    private StringModelField orchardTeamName;
    private ChoiceModelField orchardTeamType;
    /** 合种设置入口行（0.1940）：农场一级页只留这一行，5 个合种字段 + 3 个 Gitee 字段下沉到二级页。 */
    private OrchardTeamModelField orchardTeamEntry;
    /** 合种中转 Gitee 私人令牌（全局配置，见 AccountSwitchGiteeTokenModelField）。 */
    private AccountSwitchGiteeTokenModelField giteeTeamToken;
    /** 合种中转 Gitee 私有库 owner/repo（全局配置，见 AccountSwitchGiteeRepoModelField）。 */
    private AccountSwitchGiteeRepoModelField giteeTeamRepo;
    /** 合种中转 Gitee JSON 文件路径（全局配置，见 AccountSwitchGiteePathModelField）。 */
    private AccountSwitchGiteePathModelField giteeTeamPath;
    private BooleanModelField drawGameCenterAward;
    private BooleanModelField receiveOrchardGameStay;
    private ChoiceModelField driveAnimalType;
    private SelectModelField driveAnimalList;
    private BooleanModelField batchHireAnimal;
    private SelectModelField doNotHireList;
    private SelectModelField doNotWeedingList;
    private BooleanModelField assistFriend;
    private SelectModelField assistFriendList;
    private BooleanModelField orchardChouChouLe;
    private BooleanModelField orchardYebTree;
    private BooleanModelField AutoOrchardChouChouLeTaskList;
    private SelectModelField OrchardChouChouLeTaskList;
    /** 助农刮刮乐独立开关（0.1971，Sesame-F 移植的最小集）：与抽抽乐开关解耦，单独跑助农专线。 */
    private BooleanModelField supportAgriDraw;
    /** 限时挑战独立开关（2026-12-22 接线，照 gr）：实现 limitedTimeChallenge() 早已在仓但无开关无调用点。 */
    private BooleanModelField orchardLimitedTimeChallenge;
    /** 兔子肥料开关（2026-12-22 照 gr 移植）：满 50g 收取，见 OrchardRabbitGain。 */
    private BooleanModelField orchardRabbitGain;
    /** 本轮 extraInfoGet 快照里的兔子存量（-1=快照缺失，收取时走淘宝 H5 补查）。 */
    private static double rabbitAmount = -1;
    private static int rabbitMaxAmount = -1;
    private static int fertilizerProgress = 0;

    /** 本次施肥响应的 canExchange（新鲜值，供浇后复查 afterSpreadCheck 用）。 */
    private static boolean lastSpreadCanExchange = false;

    /** 本次施肥是否用一键5次批量（由 canSpreadManure 判定，doSpreadManure 消费） */
    private static boolean spreadUseBatchThisTime = false;

    /** 0.1912 P0-6：本次施肥是否走 20 次道具批量（由 canSpreadManure 主场景按 Ua [20] 判定，doSpreadManure 消费；只走 tb 接口）。 */
    private static boolean spreadCount20ThisTime = false;

    /** 0.1917 P0-10：XR va 模块变量 A 的单接口统计项（Va [29] / Wa [30]）。会话级内存，收获时清空（resetSpreadStats）；不进 TaskRecord（XR 的写盘分支是死代码，见 spec-0.1917 §1.8）。 */
    private static final class SpreadIfaceStats {
        int sampleCount;
        int totalProgress;
        int totalManure;
        boolean disabled;
        /** tb 的 20 次道具不可用（XR A['tb'].item20Disabled；0.1912 的 item20Disabled 字段搬进这里）。 */
        boolean item20Disabled;
        /** 近期单次增益环形缓冲，上限 5（XR Wa 的 Ma；均值即 Va 的 [26] 分数）。 */
        final ArrayDeque<Double> recentProgress = new ArrayDeque<>();
        /** 连续低增益次数（2026-12-11：单次采样可能读数滞后一拍，连续 2 次才停用接口）。 */
        int lowGainStreak;
    }

    private static final HashMap<String, SpreadIfaceStats> spreadStats = new HashMap<>();
    /** 0.1917 P0-10：XR Va 的 _choice 状态机（Va [29] off 97–304）。会话级内存，收获时不清（XR 只清 A 不清 _choice）。 */
    private static String spreadChoiceId = null;
    private static int spreadChoiceHold = 0;
    private static int spreadChoiceChallenge = 0;
    /** 0.1917 P0-10：XR _eval_ 常量（Ka/La/Ma/Na/Oa/Pa/L）。 */
    private static final int SPREAD_SAMPLE_BUDGET_MAX = 2; // Ka
    private static final int SPREAD_LOW_GAIN = 1; // La
    private static final int SPREAD_RECENT_MAX = 5; // Ma
    private static final double SPREAD_CHALLENGE_ADVANTAGE = 0.1; // Na
    private static final int SPREAD_CHALLENGE_WINS = 3; // Oa
    private static final int SPREAD_HOLD_MIN = 3; // Pa
    private static final int SPREAD_COUNT_20 = 20; // L
    /** 0.1917 P0-10：XR Sa 的接口顺序与 batchSizes——ap [1,5]、tb [1,5,20]（_eval_ off 673–756）。 */
    private static final String[] SPREAD_IFACE_ORDER = {"ap", "tb"};
    /** 0.1917 P0-10：本轮已因两接口均 transport 失败而停用的场景（XR va 的 return 的 mod 等价物；每轮清，不是当日标记）。 */
    private static final HashSet<String> spreadStoppedScenesThisRun = new HashSet<>();
    /** 0.1917 P0-10：本轮是否已记过「施肥接口均低回报」（XR va 的空表日志，每轮一行）。 */
    private static boolean spreadAllDisabledLoggedThisRun = false;
    /** 本次施肥用的接口（canSpreadManure 判定，doSpreadManure 消费）："ap" 或 "tb"。 */
    private static String spreadInterfaceThisTime = "ap";
    /** 本轮已施肥次数（XR 日志“剩 N 次”与轮末复核用）。 */
    private static int spreadUsedThisRound = 0;
    /** 上次已知的树阶段（XR 日志用；tb 响应无阶段信息时用上次值）。 */
    private static int spreadLastStageLevel = -1;
    private static int spreadLastStagePercent = -1;
    /** 0.1944 日志降噪：本轮已记过的跳过/失败行（按 key 去重），resetRoundCounters() 每轮清。 */
    private static final HashSet<String> roundLoggedKeys = new HashSet<>();
    /** 0.1944：本轮被静默的重复跳过/失败行数（轮末汇总用）。 */
    private static int roundRepeatSkipCount = 0;
    /** 0.1944：本轮是否已用过 20 倍道具施肥（汇总行用；spreadCount20ThisTime 是单次调用级的）。 */
    private static boolean spreadUsed20ThisRound = false;
    /** 0.1944：本轮施肥是否因肥料不足提前结束（汇总行用）。 */
    private static boolean spreadShortageThisRound = false;
    /** 0.1944：服务端剩余施肥次数（canSpreadManure 读盘时缓存；20 倍回退重决策用，见 trySpreadWithInterface）。 */
    private static int spreadLeftTimesThisTime = -1;
    /** 0.1981：本轮施肥计划——批量上限（正常批量浇到的已用上限）与收尾步。 */
    /** 批量上限：配置目标<200 时=目标；配置目标>=200 时=199（剩 1 次时收尾）。 */
    private static int spreadPlanBatchLimit = -1;
    /** 收尾步：0=无收尾（目标<200，直接浇到目标）；5=一键 5 次（目标=200，得 204）；20=20 次道具（目标>200，得 219，失败回退 5 次得 204）。 */
    private static int spreadPlanFinalStep = 0;
    /** 0.1944：乐园上轮任务数（查询行只在任务数变化时打，见 queryOptionalPlayPass）。 */
    private static int lastOrchardGameTaskCount = -1;

    /** trySpreadWithInterface 返回：成功。 */
    private static final int SPREAD_OK = 1;
    /** trySpreadWithInterface 返回：接口级失败（可换另一接口再试）。 */
    private static final int SPREAD_INTERFACE_FAILED = 0;
    /** trySpreadWithInterface 返回：场景级拒绝（P03/P14，不换接口）。 */
    private static final int SPREAD_SCENE_DEAD = -1;

    /** 本轮是否已记过「已达次数上限」：主场景额度用完后每轮还会再查一次，只留一行 */
    private static boolean spreadLimitLoggedThisRun = false;

    /** 本轮是否已记过树状态门跳过行（0.1907，与 spreadLimitLoggedThisRun 同形） */
    private static boolean spreadTreeGateLoggedThisRun = false;

    /** 主账号肥料余额与单次消耗（本轮缓存，主场景施肥用；0.1922 起 yeb 不再走
     * 主施肥循环，改由 Ia 直调，见 runYebTree） */
    private static int spreadHappyPoint = -1;
    private static int spreadWateringCost = -1;

    /** 本轮是否已记过「肥料不足」：同池的另一个场景不再重复播报同一事实 */
    private static boolean spreadShortageLoggedThisRun = false;
    private static final ArrayList<String> enableSceneList = new ArrayList<>();

    /** 活动肥料 finish 参数（70000 家族）：2026-12-01 11:18 分身轮次抓包实证。
     * 0.1927 起只作 finish 参数映射、不再作广告过滤（D4；见 xlightFertilizerUnified）。 */
    private static final String XLIGHT_SCENE_CODE_70000 = "BABA_FARM_TASK";
    private static final String XLIGHT_TASK_TYPE_70000 = "70000";
    /** 0.1888：XR Ca [67] 的 refinedOperation actionId 清单（xlight 主路，每 id 最多 2 次迭代）。 */
    private static final String[] XLIGHT_REFINED_ACTION_IDS = {
            "RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD", "BABAFARM_WATER_BTN_UPGRADE", "ENTERORCHARD"};

    /** 丰收扩展：interaction.create(BABA_FARM_EXPAND_FEEDS) → finish（XR AntOrchard.js [65] Aa）。 */
    private static final String XLIGHT_SPACE_CODE_EXPAND_FEEDS = "BABA_FARM_EXPAND_FEEDS";
    /** 丰收扩展每轮最多 create 会话数（XR 每天固定 5 次，留余量防空转）。 */
    private static final int MAX_XLIGHT_EXPAND_SESSIONS = 3;

    /* ============ 种子生命周期 + 自动合种（0.1884，照 XR AntOrchard.js） ============ */

    /** 自动合种模式（orchardTeamMode 的 Choice 下标）：0 关、1 队长、2 队员。 */
    private static final int TEAM_MODE_OFF = 0;
    private static final int TEAM_MODE_CAPTAIN = 1;
    private static final int TEAM_MODE_MEMBER = 2;
    private static final String[] TEAM_MODE_NAMES = {"关", "队长", "队员"};
    /** 队伍类型（orchardTeamType 的 Choice 下标）：0 家人 family、1 朋友 friend。 */
    private static final String[] TEAM_TYPE_NAMES = {"家人", "朋友"};
    private static final String[] TEAM_TYPE_VALUES = {"family", "friend"};
    /** 队长邀请队员名单上限（队容量 5 = 1 队长 + 4 队员）；接受邀请名单不限。 */
    private static final int TEAM_INVITE_LIST_MAX = 4;
    /** 队伍满员人数（1 队长 + 4 队员）。注意：TEAM_INVITE_LIST_MAX=4 是最多邀请人数，不是队容量，别混用。 */
    private static final int TEAM_SIZE_MAX = 5;
    /** 队长补充写 JSON 的间隔：邀请码约 2.5 小时后仍可用，2 小时重发一次。 */
    private static final long TEAM_INVITE_REFRESH_MILLIS = 2L * 60 * 60 * 1000;
    /** 自动换种阈值（XR ua [105]）：110000 = 12 级 0%，113000 = 12 级 30%（10000/级）。 */
    private static final int CHANGE_SEED_TOTAL_LOW = 110000;
    private static final int CHANGE_SEED_TOTAL_HIGH = 113000;
    /** 自动换种档位分界（XR ua [105]）：seedValueNum < 20 走 farmPlant20，>= 20 走 farmPlant10。 */
    private static final int CHANGE_SEED_VALUE_SPLIT = 20;
    /** 兑换页无可兑换商品时的默认 petId（XR sa [35] 写死）。 */
    private static final String EXCHANGE_DEFAULT_PET_ID = "111235894000";

    /**
     * 0.1952：需手动操作的日志标记。种下/收获因需授权地址失败时，记一行带此标记的
     * 提示；日志查看器把含此标记的行染成红色，提醒用户手动处理（用户自己去支付宝
     * 农场里设置/授权地址，mod 不自动跳授权页）。
     */
    private static final String MANUAL_MARK = "⚠️【需手动】";

    /* ============ P2P 互助框架（0.1905，XR AntOrchard.js [0]–[6] + AssistTask.js D/F） ============ */

    /** XR ma [6] 注册的适配器 key（D 的 TaskRecord tag 前缀）。 */
    private static final String P2P_ASSIST_KEY = "AntOrchardP2P";
    /** D 每日门控 tag：key + ':已助力'（isDone 缺省 → hasToday 该 tag；DAILY_LIMIT 时打上）。 */
    private static final String P2P_DONE_FLAG = "orchardAssist:" + P2P_ASSIST_KEY + ":已助力";
    /** D 周满 tag：key + ':周助力已满'（classify 永不返回 WEEK_LIMIT，该支是死代码、为框架完整保留）。 */
    private static final String P2P_WEEK_DONE_FLAG = "orchardAssist:" + P2P_ASSIST_KEY + ":周助力已满";
    /** F 上传码每日门控 tag：key + ':助力码已上传'。 */
    private static final String P2P_CODE_UPLOADED_FLAG = "orchardAssist:" + P2P_ASSIST_KEY + ":助力码已上传";
    /** D 缺省 maxFailures = 3（FAIL/单项异常各耗 1，IGNORE 与 SUCCESS 不耗）。 */
    private static final int P2P_MAX_FAILURES = 3;
    /** D 的 RATE_LIMIT 睡眠是 executeIntervalInt；02:00 拉数证实 executeIntervalInt=2000（见 spec-0.1906 §1）。 */
    private static final long P2P_RATE_LIMIT_SLEEP_MS = 2000;
    /** 好友间节流 4000ms（02:00 拉数：XR 16 次助力调用、11 次间隔 4114–4142ms，即 4000ms pacing + 约 130ms 请求耗时；D 本身无 itemSleep，该间隔来自 invoke 第三参 2×executeIntervalInt，mod 以项间 sleep 复现）。 */
    private static final long P2P_ITEM_SLEEP_MS = 4000;

    /** 本轮是否已因收获失败停轮（XR oa/va：sa 失败即停轮，不浇水；任务已跑完，不跳过任务）。 */
    private static boolean harvestFailedThisRound = false;
    /** 农场任务三段全空时给配置项兜底用的原因（主清单那段定，轮末收口时读）。 */
    private String orchardListEmptyReason = null;
    /** 自动换种每轮标志（XR ua 的 ja/ka，_eval_ 每轮初始化 false）。 */
    private static boolean changeSeedLowDoneThisRound = false;
    private static boolean changeSeedHighDoneThisRound = false;
    /** 本轮 Gitee JSON 是否已写过（队长补充规则：每轮最多写一次）。 */
    private static boolean teamJsonWrittenThisRound = false;
    /** 本轮是否已重新种下（Ya 成功后）：新种子的档位/进度未知，ua 本轮不再触发（防旧数据误判）。 */
    private static boolean treeReplantedThisRound = false;
    /** 本轮 orchardIndex 响应原文（checkOrchardOpen 存；Ia [80] 读它取 currentPlantScene
     * + yebSceneActivityInfo.yebSceneStatus——XR ra 把 oa 的响应 a 传给 Ia）。 */
    private static JSONObject orchardIndexRespThisRound = null;

    /** 本轮 orchardIndex 的果树快照（handleTaobaoData 解析，见 parseTaobaoDataSnapshot）。 */
    private static boolean treeCanExchange = false;
    private static String treeSeedName = "";
    private static String treeSeedSubTitle = "";
    private static int treeStageLevel = 0;
    private static int treeTotalValue = 0;
    private static int treeSeedValueNum = -1;
    private static boolean treeHasSeed = false;
    /** 0.1908：真有树 = seedStage 里 seedName 非空。没种树时服务端照样返回空 seedStage {}，
     * treeHasSeed（seedStage != null 即 true）会误判为 true，是 0.1907 门失效的根因，
     * 所以施肥门与生命周期改查本字段；treeHasSeed 本身不动（自动换种
     * 守卫还读它，重定义会连带改换种行为；runSeedLifecycle 0.1909 起改查本字段）。 */
    private static boolean treeSeedPlanted = false;
    /** 队伍状态（G5 db，见 computeTeamPresence）： */
    private static boolean teamInTeam = false;
    /** D 门（XR db 的 isLeader 字段，实为「本人在不在这棵树上」）：teamMembers 非数组时恒真。 */
    private static boolean teamD = true;
    private static int teamMemberCount = 0;
    private static String teamId = "";
    private static String teamName = "";
    private static String teamTypeCode = "";

    /**
     * XR U [61] 的 kb 入口写死表（0.1882，照 AntOrchard.js _eval_ 行 467–546）：
     * TRIGGER 家族（U 行 128）、da 趣头条（行 164）、ea 金豆 3000（行 207，<b>排除用</b>）、
     * fa 金豆任务 6 项（tb 行 228，见 GOLDENBEAN_TASK_TYPES）。
     * <p>ea 是 kb 循环的排除条件，不是分支——taskId ∈ ea 时跳过 kb，进通用分支 D。
     */
    private static final Set<String> TRIGGER_ACTION_TYPES = new HashSet<>(Arrays.asList(
            "TRIGGER", "ADD_HOME", "WIDGET", "PUSH_SUBSCRIBE", "WUFU_CENTER", "MULTI_STAGE"));
    private static final String ORCHARD_NORMAL_QUTOUTIAOXCX = "ORCHARD_NORMAL_QUTOUTIAOXCX";
    private static final String GOLDENBEAN_3000_TASK_ID = "goldenbean_receive3000bean";
    /**
     * 0.1894：ob side effect 完成型的金豆农场任务（见 finishOrchardTask 的豁免注释
     * 与 spec-0.1894 §1.8/§2）。TODO 时静默跳过 U、不拉黑；FINISHED 时就地领奖。
     * 0.1895 修正：只有 goldenbean_receive3000bean（攒3000豆）是真正的进度任务
     * （taskProgress=3000/taskRequire=3000），ob 的 side effect 只翻它；
     * ORCHARD_NORMAL_JINDOUDUOBAO（金豆夺宝）与 ORCHARD_NORMAL_ZHIMAXINYONG_JINDOU_NEW
     * （芝麻金豆）是普通 VISIT 任务、无进度字段，side effect 不翻它们——
     * 0.1895 把它俩移出本表，改走 KB_VISIT_FINISH_TASK_IDS 直调 finishTask。
     */
    private static final Set<String> GOLDENBEAN_SIDE_EFFECT_TASK_IDS = new HashSet<>(Arrays.asList(
            "goldenbean_receive3000bean"));
    /**
     * 0.1897：Da 砸蛋 side effect 完成型的主清单任务（见 finishOrchardTask 的豁免注释
     * 与 spec-0.1897 §1/§4）。TODO 时静默跳过 U、不拉黑；FINISHED 时 handleTaskList
     * 的 FINISHED 路（不走 finishOrchardTask）就地领奖，豁免不挡领奖。
     * 机制与攒3000豆（ob side effect）同款，只是驱动方是 Da 砸蛋链：
     * 玩游戏赚机会（Da [73] mb/nb→handleGame）→砸蛋（Da smashedGoldenEgg）
     * →任务翻 FINISHED（taskProgress 0/2→2/2）→就地领 +500g。
     */
    private static final Set<String> ORCHARD_EGG_SIDE_EFFECT_TASK_IDS = new HashSet<>(Arrays.asList(
            "ORCHARD_NCLY_ZADAN2_500"));
    /**
     * 0.1895：VISIT 任务直调 finishTask（kb 体）的 taskId 表。
     * 金豆夺宝 ORCHARD_NORMAL_JINDOUDUOBAO：XR 2026-12-03 10:51:50 直调 finishTask
     * 成功 +300g（当时 actionType=TRIGGER）；12-04 变 VISIT，U 的 kb 分支不再适用、
     * 四段全堵死；服务端既已认过同一 taskId+sceneCode 的 finishTask，actionType
     * 只是当日路由提示，直调是 XR 自身方法、参数是任务实值。
     * 芝麻金豆 ORCHARD_NORMAL_ZHIMAXINYONG_JINDOU_NEW：同页同型（金豆 render 页、
     * VISIT、300g），无 XR 直接证据，按金豆夺宝类推。
     * 0.1911：服务端 12-05 起下发无 _NEW 形式 ORCHARD_NORMAL_ZHIMAXINYONG_JINDOU
     * （12-04 还是 _NEW；12-05 清单 38 项里无任何 _NEW），两形式并列。
     * 点淘 ANTFARM_ORCHARD_NORMAL_DIANTAO_CH：handleTask/queryCallAppSchema 两条路
     * 均已证实走不通（URL 无 sceneCode；queryCallAppSchema(ANTFARM_ORCHARD_TASK_V2)
     * success=false、无 token，2026-12-04 只读查询证实）；finishTask 是 XR 的
     * 浏览任务完成法，无直接证据，失败则下轮再试、永不拉黑。
     * 0.1896：逛助农好货得肥料 "104322"：VISIT，天猫 H5（pages.tmall.com），
     * tdcType=other，taskPlantType=TAOBAO，sceneCode 字段="10021"（淘宝侧 sceneId，
     * 非农场 sceneCode），taskId 为数字型淘宝 deliveryId。全量 JSON 见
     * logs-1204-0022/query-zhunong-result.txt（desc「浏览15秒助农专场，得100肥料」）。
     * 证据等级：<b>无 XR 直接证据</b>——XR 的 AntOrchard.js 全文无 taobaoTaskParams/
     * 10021/TAOBAO 处理；XR 全部 finishTask 包里 0 次出现 104322/"10021"；
     * XR farm.log 0 条「助农好货」完成记录；今日清单里 2 个 TAOBAO 任务（104322、
     * 58298）全部 TODO、0 个已完成。直调 finishTask 是 XR 自身的浏览任务完成法
     * （kb [63]），参数是任务实值（sceneCode=10021、taskType=104322），按 0.1895
     * 点淘的先例加入本表：服务端接受即完成，拒绝（400000040 等）则下轮再试、
     * 永不拉黑，届时定论为「做不了」。注意：本任务的 sceneCode 与金豆夺宝等不同
     * （10021 是淘宝侧 sceneId，非 ANTFARM_ORCHARD_TASK_V2），类推强度低于点淘。
     */
    private static final Set<String> KB_VISIT_FINISH_TASK_IDS = new HashSet<>(Arrays.asList(
            "ORCHARD_NORMAL_JINDOUDUOBAO", "ORCHARD_NORMAL_ZHIMAXINYONG_JINDOU_NEW",
            "ORCHARD_NORMAL_ZHIMAXINYONG_JINDOU",
            // 2026-12-22：逛一逛农场限时福利活动。XR 12-20 01:06 抓包实证直调
            // com.alipay.antiep.finishTask（taskType=任务 taskId、sceneCode=任务顶层
            // sceneCode ANTFARM_ORCHARD_TASK_V2），回 success +500 后 triggerTbTask 领奖，
            // 全程无 token。mod 原先不在 kb 名单、落进 D 通用分支走淘宝生活 helper，
            // URL 无 token/taskType/sceneCode 必然缺参失败、还被自动拉黑。
            // 注意 taskId 带日期后缀（_1208），换期可能失效，届时按新 taskId 补表。
            "GYGRW_1208"));
    /**
     * 0.1923：点淘与 104322 已移出本表（2026-12-05 18:13 调查确认、用户 18:14 批准）——
     * 它俩的直调 finishTask 全是虚假完成：104322 当日 30 次「完成+0g」、点淘 35 次
     * 「完成+100g」，服务端从未认过、任务至今仍 TODO；104322 在 XR 全文 0 命中、
     * kb 准入一条都不满足。移出后它俩走正常 D 分支（四段回落），失败进 pendingVerify
     * 由列表核对。金豆夺宝/芝麻金豆不动（有 XR 抓包证明，见上）。
     */
    private static final String ORCHARD_NORMAL_TAB3 = "ORCHARD_NORMAL_TAB3";
    private static final String DENGHUO_ORDER_GROUP = "DENGHUO_ORDER";
    private static final Set<String> GOLDENBEAN_TASK_TYPES = new HashSet<>(Arrays.asList(
            "GOLDEN_BEAN_TASK_YUEBAO", "GOLDEN_BEAN_TASK_XIANXIAZHIFU", "FORTUNE_DRAW_KUAISHOU_PLUS",
            "GOLDEN_BEAN_TASK_XIANSHANGZHIFU", "GOLDEN_BEAN_TASK_CHANGYONGFANGWEN", "GOLDEN_BEAN_TASK_ZHUHUDNG"));
    /** 时长类判定：taskId 含数字+秒/s/分钟/min（U 行 182、Bb 行 240、tb 行 342 三处一致）。
     * 0.1902：加 CASE_INSENSITIVE——XR 的正则匹配 "30S"（SFLB 任务抓包证实）。 */
    private static final Pattern DURATION_PATTERN = Pattern.compile("\\d+(秒|s|分钟|min)", Pattern.CASE_INSENSITIVE);
    /** 游戏类跳过 finish 的时长后缀：taskType 含 _数字+s/min（Bb 行 240、tb 行 342）。 */
    private static final Pattern GAME_DURATION_PATTERN = Pattern.compile("_\\d+(s|min)");

    /**
     * 0.1890：金豆进度型抽抽乐任务（不是游戏任务）。ZJD5000 是第二清单「攒5000支金豆
     * 得1次机会」，taskType {@code CHOUCHOULE_GAME_ZJD5000}（无 _30s 后缀，XR Bb
     * 本来就跳过它的直接 finish）；攒够 5000 支金豆（做金豆任务，即 tb）自动得
     * 抽奖机会，没有厂商上报通道。taskType 含 ZJD5000 或 targetUrl 含
     * goldenbean_farm_task 即判定为金豆进度任务，不走游戏路（不上报、不打
     * 「游戏」字样的日志）。主清单派生的 {@code CHOUCHOULE_GAME_ZJD5000_30s}
     * 同样命中（含 ZJD5000 子串），一并排除。
     */
    private static boolean isGoldenBeanChouChouLe(String taskType, String targetUrl) {
        if (taskType != null && taskType.contains("ZJD5000")) {
            return true;
        }
        return targetUrl != null && targetUrl.contains("goldenbean_farm_task");
    }
    /** xlight 兜底 lb [70] 的最多重试次数。 */
    private static final int XLIGHT_FALLBACK_MAX_TRIES = 3;
    /** 0.1959：lb 内循环的安全上限（总 facade 调用次数）。XR 实包 SFLBQFDC
     * 51 次/4 分钟；0.1855 写死版上限 60 会话。facade 到日额度后自然不给卡，
     * 连续 3 次失败即停，上限只是防无限循环的兜底。 */
    private static final int XLIGHT_LOOP_MAX_ATTEMPTS = 60;
    /** Ha [113] indexFeeds 的递归深度上限（XR 默认 8）。 */
    private static final int INDEX_FEEDS_MAX_DEPTH = 8;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public ModelGroup getGroup() {
        return GROUP;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(executeInterval = new IntegerModelField("executeInterval", "执行间隔(毫秒)", 500, 500, null));
        // 执行列表标注（计划表 2026-12-22 农场行）：✓强制绕开关与当日已完成标记，
        // △消耗类开关即长期授权+参数、强制不绕，✗自动合种整项不列、弹窗轮不顺带触发
        modelFields.addField(orchardListTask = new BooleanModelField("orchardListTask", "农场任务", false).execBypass().setDescription("农场任务"));
        modelFields.addField(AutoAntOrchardTaskList = new BooleanModelField("AutoAntOrchardTaskList", "农场任务 | 自动黑名单", true).setDependsOn("orchardListTask"));
        modelFields.addField(AntOrchardTaskList = new SelectModelField("AntOrchardTaskList", "农场任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOrchardTaskList::getList).setDependsOn("AutoAntOrchardTaskList"));
        // 0.1976：施肥 5 行挪到农场任务行之后、种树行之前——分块按字段顺序归组，
        // 不在块表里的字段跟进当前分区；原来施肥行在种树行之后，落进了种树卡。
        // 挪后第一卡 = 农场任务行 + 施肥行（无标题），种树卡 = 种树行 + 合种设置。
        modelFields.addField(orchardSpreadManure = new BooleanModelField("orchardSpreadManure", "农场施肥 | 开启", false).execRequireSwitch().setDescription("农场施肥"));
        modelFields.addField(orchardSpreadManureSceneList = new SelectModelField("orchardSpreadManureSceneList", "农场施肥 | 场景列表", new LinkedHashSet<>(), AlipayPlantScene::getList)
                .setDependsOn("orchardSpreadManure")
                .setDescription("只对勾选且服务端已下发的场景施肥"));
        modelFields.addField(orchardSpreadManureCount = new IntegerModelField("orchardSpreadManureCount", "农场施肥 | 每日次数", 3, 0, 219)
                .setDependsOn("orchardSpreadManure")
                .setDescription("目标次数（上限 219）：设 200 时实际到 204（先单次采样、再 5 次批量，剩 1 次仍浇 5 次）；设大于 200 时剩最后 1 次且肥料够 20 次的量会走 20 倍道具施肥（XR Qa 兑换 watering_times_20，一次浇 20 次）到 219；背包无道具或兑换失败时自动改回普通批次（199+5=204）。批量全自动，与「一键施肥5次」开关无关。"));
        modelFields.addField(activityFertilizer = new BooleanModelField("activityFertilizer", "活动肥料", true).execBypass().setDescription("活动肥料"));
        modelFields.addField(activityFertilizerExpand = new BooleanModelField("activityFertilizerExpand", "丰收扩展", true).execBypass().setDescription("丰收扩展"));
        // 0.1909 单开关“自动种树”替代 orchardHarvest + orchardPlantNew（0.1908 删）。
        // 开时每轮按顺序：有树可收获 → 先收（sa）再种（Ya）；没树 → 直接种（Ya）；
        // 有树未熟 → 不种，走现有施肥流程。默认关。
        // 与 XR 的两处差异（不是“照 XR 的”）：
        // ① “没树就种”XR 里不存在——oa 里 seedStage 为空只记“未种果树！”直接返回；
        // ② “一个开关”也是 mod 的设计——XR 里没有种下/收获总开关，收获只认服务端
        // canExchange，ia/50019 只选 Ya 走新路还是老路。
        // 兑换只是服务端状态流转（清树、允许种新树），不是真商品订单（U-12，用户观察）。
        modelFields.addField(orchardAutoPlant = new BooleanModelField("orchardAutoPlant", "自动种树 | 开启", false).execRequireSwitch()
                .setDescription("树熟了自动收获再种新树；没树时自动种下。种哪档看自动换种：开种 30 档（淘宝芭芭农场才有），关种 20 档（支付宝芭芭农场）。默认关。兑换只清树、不发货。"));
        modelFields.addField(orchardAutoChangeSeed = new BooleanModelField("orchardAutoChangeSeed", "自动换种 | 开启", false).execRequireSwitch()
                .setDescription("对应 XR 开关 50019：先种 30 档到 12 级 30% 时自动换种成 20 档（代码比描述低一档，按代码实现，档位以实测为准）；也控制种下走新路还是老路。"));
        // 0.1922 P0-15：XR aa = baseHook.getBoolean(50004)（余额宝种树）。
        // 开时跑 Ia 全流程（切 yeb → totalSpreadChance 单次施肥 → 切回 main →
        // 有未领收益直接 trigger）；关时只在已是 yeb 场景时切回 main，其余不做。
        // 默认开（此前 yeb 施肥走场景列表、无独立开关；XR 50004 的缺省值未证实）。
        modelFields.addField(orchardYebTree = new BooleanModelField("orchardYebTree", "余额宝种树 | 开启", true).execRequireSwitch()
                .setDescription("对应 XR 开关 50004：余额宝（金钱树）施肥 + 收益领取。07:00 后、每天只跑一次。"));
        // 0.1940：合种 5 个字段 + 3 个 Gitee 字段下沉到「合种设置」二级页，
        // 农场一级页只留一行入口。5 个字段的定义本身不动（队长/队员分支读的就是它们），
        // 只是主页面过滤掉它们（见 MiuixGroupFieldsActivity.ORCHARD_TEAM_FIELD_CODES）。
        modelFields.addField(orchardTeamEntry = new OrchardTeamModelField("orchardTeamEntry", "合种设置").execNotListed());
        // ✗整项不列：自动合种（建队/入队/邀请/写中转，绑定类），仅非弹窗轮按模式跑，选种树不得顺带建队
        modelFields.addField(orchardTeamMode = new ChoiceModelField("orchardTeamMode", "自动合种 | 模式", TEAM_MODE_OFF, TEAM_MODE_NAMES).execNotListed()
                .setDescription("按账号设：关=不组队；队长=建队、定向邀请、把队伍 id/邀请码写进 Gitee 私有库；队员=从私有库取码、接受邀请进队。"));
        // 邀请/接受名单的 dependsOn 只能表达「模式≠关」（框架的 CHOICE 父激活条件是值≠默认值，
        // 区分不了队长/队员）；运行时队长分支只读邀请名单、队员分支只读接受名单，见 runTeamFlow。
        modelFields.addField(orchardTeamInviteList = new SelectModelField("orchardTeamInviteList", "合种 | 邀请队员名单", new LinkedHashSet<>(), AlipayUser::getList).execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("队长模式用：固定邀请的队员（队容量 5，最多 4 人，运行时只取前 4）。StartInvite 本身没有好友参数，定向靠私有库 + 队员侧接受名单保证。"));
        modelFields.addField(orchardTeamAcceptList = new SelectModelField("orchardTeamAcceptList", "合种 | 接受邀请名单", new LinkedHashSet<>(), AlipayUser::getList).execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("队员模式用：只接受名单里的人的邀请（按邀请人 id 校验）；名单为空时不加入。"));
        modelFields.addField(orchardTeamName = new StringModelField("orchardTeamName", "合种 | 队伍名", "相亲相爱一家人").execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("队长建队用；默认「相亲相爱一家人」（家人队）。"));
        modelFields.addField(orchardTeamType = new ChoiceModelField("orchardTeamType", "合种 | 队伍类型", 0, TEAM_TYPE_NAMES).execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("家人=family（11-30 实测证实）、朋友=friend（XR 代码证实）。"));
        // Gitee 中转设置（全局配置，存在 config_common.json，不跟账号走）：
        // 私有库 2026-12-08 已建（outj/sesame-team-relay，私有，默认分支 master），
        // team.json 由队长第一次建队写盘时创建；令牌由用户在子页面填同一份（不进公开仓库、不记日志）。
        modelFields.addField(giteeTeamToken = new AccountSwitchGiteeTokenModelField("giteeTeamToken", "合种 | Gitee 私人令牌", "").execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("队长写、队员读共用；只存设置、不进公开仓库、不记日志。"));
        modelFields.addField(giteeTeamRepo = new AccountSwitchGiteeRepoModelField("giteeTeamRepo", "合种 | Gitee 私有库", "").execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("格式 owner/repo；已建私有库 outj/sesame-team-relay。文件路径默认 team.json。"));
        modelFields.addField(giteeTeamPath = new AccountSwitchGiteePathModelField("giteeTeamPath", "合种 | Gitee JSON 路径", "").execNotListed()
                .setDependsOn("orchardTeamMode")
                .setDescription("文件路径默认 team.json。"));
        modelFields.addField(drawGameCenterAward = new BooleanModelField("drawGameCenterAward", "农场乐园 | 游戏宝箱", true).execBypass().setDescription("农场乐园游戏宝箱"));
        modelFields.addField(receiveOrchardGameStay = new BooleanModelField("receiveOrchardGameStay", "游戏时长任务 | 开启", false).execBypass().setDescription("游戏时长任务"));
        //modelFields.addField(driveAnimalType = new ChoiceModelField("driveAnimalType", "驱赶小鸡 | 动作", DriveAnimalType.NONE, DriveAnimalType.nickNames));
        //modelFields.addField(driveAnimalList = new SelectModelField("driveAnimalList", "驱赶小鸡 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList));
        //modelFields.addField(batchHireAnimal = new BooleanModelField("batchHireAnimal", "捉鸡除草 | 开启", false));
        //modelFields.addField(doNotHireList = new SelectModelField("doNotHireList", "捉鸡除草 | 不捉鸡列表", new LinkedHashSet<>(), AlipayUser::getList));
        //modelFields.addField(doNotWeedingList = new SelectModelField("doNotWeedingList", "捉鸡除草 | 不除草列表", new LinkedHashSet<>(), AlipayUser::getList));
        modelFields.addField(orchardChouChouLe = new BooleanModelField("orchardChouChouLe", "抽抽乐(阿肥寻宝记)", false).execBypass().setDescription("抽抽乐(阿肥寻宝记)"));
        modelFields.addField(AutoOrchardChouChouLeTaskList = new BooleanModelField("AutoOrchardChouChouLeTaskList", "抽抽乐任务 | 自动黑名单", true).setDependsOn("orchardChouChouLe"));
        modelFields.addField(OrchardChouChouLeTaskList = new SelectModelField("OrchardChouChouLeTaskList", "抽抽乐任务 | 黑名单列表", new LinkedHashSet<>(), AlipayOrchardChouChouLeTaskList::getList).setDependsOn("AutoOrchardChouChouLeTaskList"));
        // 0.1971：助农刮刮乐独立开关（Sesame-F 移植的最小集）。与抽抽乐开关解耦：
        // 开时单独跑助农专线（领阶段奖励 + 抽奖）；关时助农只跟抽抽乐开关走 GOODS_DRAW 分支。
        // 抽奖本体继续走 mod 现有的 orchardChouChouLeScene（XR qa [108]/Ab 验证过的 RPC 体），
        // 不搬 Sesame-F 的 NORMAL 体 enter/draw/batch 与单抽逻辑。
        modelFields.addField(supportAgriDraw = new BooleanModelField("supportAgriDraw", "助农刮刮乐 | 开启", false).execBypass()
                .setDescription("自动领取助农成就奖励（各阶段肥料）并刮刮乐，与「抽抽乐(阿肥寻宝记)」是两个不同活动。"));
        modelFields.addField(orchardLimitedTimeChallenge = new BooleanModelField("orchardLimitedTimeChallenge", "限时挑战 | 开启", false).execBypass()
                .setDescription("农场限时挑战活动：子任务含施肥、游戏中心、浏览三类，做完领奖。施肥子任务受「农场施肥」开关门控，排在主施肥之后跑。"));
        modelFields.addField(orchardRabbitGain = new BooleanModelField("orchardRabbitGain", "兔子肥料 | 满50g 收取", false).execBypass()
                .setDescription("兔子每秒产 0.5g，满 50g 封顶。满了才收、没满跳过，6 点前不动，每天最多收 8 次。"));
        modelFields.addField(assistFriend = new BooleanModelField("assistFriend", "分享助力 | 开启", false).execBypass().setDescription("分享助力"));
        modelFields.addField(assistFriendList = new SelectModelField("assistFriendList", "分享助力 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("assistFriend"));
        return modelFields;
    }

    /** 无开关字段的 unit：每日肥料包（extraInfoGet，每轮都查的那项）。 */
    @Override
    protected List<ExecUnit> extraExecUnits() {
        return Collections.singletonList(
                new ExecUnit("dailyFertilizerPacket", "每日肥料包", "领取每日肥料包", ExecUnitType.FORCE_BYPASS));
    }

    /**
     * 无独立开关的顺带动作（七日礼包随农场任务、其他肥料随活动肥料、助力码随分享助力）
     * 本轮跑不跑：非弹窗轮照旧每轮跑（不跟开关，定时行为不变）；弹窗轮只在对应
     * unit 真跑（选中且开关开/强制绕）时顺带，选别的 unit 不触发。
     */
    private boolean sideActionAllowed(BooleanModelField unitField) {
        return !popupRound() || (unitSelected(unitField) && switchOn(unitField));
    }

    /** △自动种树本轮真跑：选中且开关开着（强制不绕开关）；浇后复查的收获/种下同此门。 */
    private boolean autoPlantAllowed() {
        return orchardAutoPlant != null && unitSelected(orchardAutoPlant) && switchOn(orchardAutoPlant);
    }

    /** △自动换种本轮真跑：选中且开关开着（强制不绕开关）；浇后复查的换种同此门。 */
    private boolean autoChangeSeedAllowed() {
        return orchardAutoChangeSeed != null && unitSelected(orchardAutoChangeSeed)
                && switchOn(orchardAutoChangeSeed);
    }

    @Override
    public Boolean check() {
        // 假设TaskCommon.IS_ENERGY_TIME存在
        // 如果没有这个字段，可以注释掉或创建
        if (TaskCommon.IS_ENERGY_TIME) {
            OrchardLog.runtime("芭芭农场跳过：当前为只收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            userId = UserIdMap.getCurrentUid();
            // 0.1884：本轮生命周期标志清零（run() 开头；0.1909 起生命周期在 run() 里
            // 任务之后跑，resetRoundCounters 只清轮次计数、不碰这些标志，顺序隐患已消除）。
            harvestFailedThisRound = false;
            changeSeedLowDoneThisRound = false;
            changeSeedHighDoneThisRound = false;
            teamJsonWrittenThisRound = false;
            treeReplantedThisRound = false;
            orchardIndexRespThisRound = null;
            rabbitAmount = -1;
            rabbitMaxAmount = -1;
            // 0.1905 P0-5：XR na [11]——runAssist 在 oa（checkOrchardOpen）之前跑，
            // 与农场是否开通无关。
            if (unitSelected(assistFriend) && switchOn(assistFriend)) {
                Log.configItem("农场助力好友", "assistFriend", this::orchardAssistFriend);
            } else if (popupRound() && unitSelected(assistFriend)) {
                Log.configItemSkipped("农场助力好友", "assistFriend", "需先开开关：分享助力 | 开启");
            }
            if (!checkOrchardOpen()) {
                return;
            }
            // 0.1869④：本轮计数清零
            resetRoundCounters();
            // 2026-12-22：缺参误拉黑五项一次性解禁（按账号，只清一次）
            MessageUtil.sweepMisblacklistedOrchardOnce();
            // 2026-12-30：奇幻果园材料不足误拉黑解禁（按账号，只清一次）
            MessageUtil.sweepQhgyMisblacklistedOnce();

            // 0.1905 P0-5：XR ra [14]——uploadAssistCode 在轮首（wa 之后、xa 之前）；
            // mod 近似位置：checkOrchardOpen 之后、extraInfoGet 之前。XR 无开关，
            // 每轮都调、每日标记拦第二次；mod 同样不跟 assistFriend 开关。
            // 弹窗轮只随分享助力真跑时顺带（sideActionAllowed），选别的 unit 不取码。
            if (sideActionAllowed(assistFriend)) {
                uploadOrchardAssistCode();
            }

            //初始任务列表（目录同步属基础设施，每天首轮照跑，弹窗轮不隔离；
            // 参数读 getValue：强制选中农场任务/抽抽乐时对应清单也一并同步）
            if (!Status.hasFlagToday("BlackList::initAntOrchard")) {
                initAntOrchardTaskListMap(AutoAntOrchardTaskList.getValue(), orchardListTask.getValue(), orchardChouChouLe.getValue(), AutoOrchardChouChouLeTaskList.getValue());
                Status.flagToday("BlackList::initAntOrchard");
            }
            // 额外信息获取（每日肥料包，无开关字段，走 extraExecUnits 的新 key）
            if (unitSelected("dailyFertilizerPacket")) {
                Log.configItem("每日肥料包", "dailyFertilizerPacket", this::extraInfoGet);
            }

            // 兔子自产肥料：吃上面 extraInfoGet 的快照，满了才收；快照缺失
            // （弹窗轮没选每日肥料包/支付宝 RPC 没下发）时收取内部走淘宝 H5 补查
            if (unitSelected(orchardRabbitGain) && switchOn(orchardRabbitGain)) {
                Log.configItem("兔子肥料", "orchardRabbitGain",
                        () -> OrchardRabbitGain.collect(rabbitAmount, rabbitMaxAmount));
            } else if (popupRound() && unitSelected(orchardRabbitGain)) {
                Log.configItemSkipped("兔子肥料", "orchardRabbitGain", "需先开开关：兔子肥料 | 满50g 收取");
            }

            // 执行农场任务（三段共用一个 unit，跳过说明只在第一段记一次）
            boolean orchardTaskRun = unitSelected(orchardListTask) && switchOn(orchardListTask);
            if (orchardTaskRun) {
                Log.configItem("农场任务", "orchardListTask", this::orchardListTask);
            } else if (popupRound() && unitSelected(orchardListTask)) {
                Log.configItemSkipped("农场任务", "orchardListTask", "需先开开关：农场任务");
            }

            // 0.1953：金蛋（Da）与乐园（Ea）——XR ra [14] 顺序：za → Da → Ea。
            // Da：queryGameCenter 查机会 → mb 玩游戏赚机会（赚不满老路农场上车车补足）
            // → 重查 → smashedGoldenEgg 砸蛋；Ea：乐园领奖（含砸金蛋10次 +3000g）。
            // 之前在 checkOrchardOpen 里、主清单之前跑是顺序倒置；现移到主清单之后、
            // Fa/Ga/Ha 之前。兜底保持老路，不改文字秀。开关仍是 drawGameCenterAward。
            if (unitSelected(drawGameCenterAward) && switchOn(drawGameCenterAward)) {
                Log.configItem("农场乐园", "drawGameCenterAward", () -> {
                    earnGoldenEggChancesAndSmash(orchardIndexRespThisRound == null ? null
                            : orchardIndexRespThisRound.optJSONObject("goldenEggInfo"));
                    queryOptionalPlay();
                });
            } else if (popupRound() && unitSelected(drawGameCenterAward)) {
                Log.configItemSkipped("农场乐园", "drawGameCenterAward", "需先开开关：农场乐园 | 游戏宝箱");
            }

            // 0.1882 P2-4：Ga/Ha/Fa 三入口（主清单外的独有任务，午夜抓包证实）——
            // Fa 懒加载清单（营销弹窗任务走 U）、Ga 快递/配送入口（走 kb）、Ha 信息流（走 kb）。
            // 与主清单共用 orchardListTask 开关（同属农场任务执行），无新增开关。
            if (orchardTaskRun) {
                // 同 code 第二段：框架拿同一个作用域累计，完成行标段数
                Log.configItem("农场任务", "orchardListTask", () -> {
                    orchardLazyIndexTask();
                    orchardIndexDeliveryTask();
                    orchardIndexFeedsTask();
                });
            }

            // 0.1909：种子生命周期（XR oa [12]：ra 全部任务跑完之后、va 施肥之前）。
            // 0.1908 之前它在 checkOrchardOpen 内、任务清单之前跑，是顺序倒置
            // （parity 审计 [12] 注 (b)）。
            // 配置项在 runSeedLifecycle 里包：种树/换种/合种全关时它只记一行
            // 树状态，不该登记一个关着的配置项（关着不记）
            runSeedLifecycle();

            // 执行施肥逻辑（XR oa/va：收获失败即停轮，不浇水；任务已跑完，不跳过任务）
            // △施肥：开关/场景/次数配置不绕，强制选中开关关着也不浇；熔断与次数上限照旧不绕
            if (unitSelected(orchardSpreadManure) && switchOn(orchardSpreadManure)) {
                if (harvestFailedThisRound) {
                    OrchardLog.runtime("农场收获失败，本轮停轮不施肥（施肥项跳过见下行）");
                    Log.configItemSkipped("农场施肥", "orchardSpreadManure",
                            "本轮收获失败停轮，不施肥");
                } else {
                    Log.configItem("农场施肥", "orchardSpreadManure", this::orchardSpreadManure);
                }
            } else if (popupRound() && unitSelected(orchardSpreadManure)) {
                Log.configItemSkipped("农场施肥", "orchardSpreadManure", "需先开开关：农场施肥 | 开启");
            }

            // 限时挑战（2026-12-22 接线）：子任务含施肥，排在主施肥之后用剩下的次数（照 gr 顺序）
            if (unitSelected(orchardLimitedTimeChallenge) && switchOn(orchardLimitedTimeChallenge)) {
                Log.configItem("限时挑战", "orchardLimitedTimeChallenge", this::limitedTimeChallenge);
            } else if (popupRound() && unitSelected(orchardLimitedTimeChallenge)) {
                Log.configItemSkipped("限时挑战", "orchardLimitedTimeChallenge", "需先开开关：限时挑战 | 开启");
            }

            // 农场抽抽乐
            if (unitSelected(orchardChouChouLe) && switchOn(orchardChouChouLe)) {
                Log.configItem("农场抽抽乐", "orchardChouChouLe", this::orchardChouChouLe);
            } else if (popupRound() && unitSelected(orchardChouChouLe)) {
                Log.configItemSkipped("农场抽抽乐", "orchardChouChouLe", "需先开开关：抽抽乐(阿肥寻宝记)");
            }

            // 助农刮刮乐（独立开关，0.1971 Sesame-F 最小集）：与抽抽乐开关解耦，
            // 单独跑助农专线（领阶段奖励 + 抽奖）。顺序照 Sesame-F：抽抽乐 → 助农 → 游戏时长。
            // 与抽抽乐同时开时 GOODS_DRAW 会跑两遍，但领奖（claimable 翻 false）与抽奖
            //（drawSync 取 blance，抽完为 0）都是幂等的，第二遍自然空转。
            if (unitSelected(supportAgriDraw) && switchOn(supportAgriDraw)) {
                Log.configItem("助农刮刮乐", "supportAgriDraw", this::orchardSupportAgriDraw);
            } else if (popupRound() && unitSelected(supportAgriDraw)) {
                Log.configItemSkipped("助农刮刮乐", "supportAgriDraw", "需先开开关：助农刮刮乐 | 开启");
            }

            // 完成游戏时长任务: 极速模拟游玩悬浮球游戏领肥料
            if (unitSelected(receiveOrchardGameStay) && switchOn(receiveOrchardGameStay)) {
                Log.configItem("游戏时长任务", "receiveOrchardGameStay", AntOrchardGameStayTask::execute);
            } else if (popupRound() && unitSelected(receiveOrchardGameStay)) {
                Log.configItemSkipped("游戏时长任务", "receiveOrchardGameStay", "需先开开关：游戏时长任务 | 开启");
            }

            // 活动肥料（500/1000 任务）：0.1956 起 Ca [67] 形状统一执行器——每轮只拉一次
            // refinedOperation 清单，两分支同一批处理，有新处理才重拉；XR 的 Ca 是单一执行器，
            // mod 的 500/1000 两开关已合并为一个（0.1956，2026-12-08 21:00 定）。
            if (unitSelected(activityFertilizer) && switchOn(activityFertilizer)) {
                Log.configItem("活动肥料", "activityFertilizer", this::xlightFertilizerUnified);
            } else if (popupRound() && unitSelected(activityFertilizer)) {
                Log.configItemSkipped("活动肥料", "activityFertilizer", "需先开开关：活动肥料");
            }

            // 丰收扩展：interaction.create(BABA_FARM_EXPAND_FEEDS) → finish，每次 1000g，每天 5 次
            if (unitSelected(activityFertilizerExpand) && switchOn(activityFertilizerExpand)) {
                Log.configItem("丰收扩展", "activityFertilizerExpand", this::xlightFertilizerExpand);
            } else if (popupRound() && unitSelected(activityFertilizerExpand)) {
                Log.configItemSkipped("丰收扩展", "activityFertilizerExpand", "需先开开关：丰收扩展");
            }

            // 0.1901 P0-1：Ba [65]——子场景活动（XR ra 顺序：Aa 之后、Ca 之前；mod 的 Ca
            // 在 Aa 之前，故 Ba 接在 Aa 之后，为当前顺序下最接近 XR 的位置）。WISH /
            // DEFOLIATION / LOTTERY_PLUS 按 Ba 分发；BATTLE / HELP_FARMER /
            // LIMITED_TIME_CHALLENGE 按 XR 无分支；CAMP_TAKEOVER 现有处理保留。
            // 与主清单同一 orchardListTask 开关，无新增开关。
            if (orchardTaskRun) {
                Log.configItem("农场任务", "orchardListTask", this::querySubplotsActivity);
                // 三段（主清单/懒加载快递信息流/子场景）都跑完了还一条没报，
                // 说明本轮真没活可做：记跳过并写明原因，别留「未上报」让人猜
                // 是计数没接还是任务都做完了。任一段报过东西这里什么都不做。
                Log.configItemSkippedIfEmpty("农场任务", "orchardListTask",
                        orchardListEmptyReason != null ? orchardListEmptyReason
                                : "本轮没有可做的农场任务（清单里的都已完成或已领奖，子场景也没活动）");
            }

            // 0.1922 P0-15：XR Ia [80] 余额宝（ra 顺序最末；不跟 orchardListTask
            // 开关，XR Ia 也无任务清单门控；内部有小时/当日/50004 三联门控）。
            // 配置项在 runYebTree 里包：没到 7 点、今天跑过、开关关着，
            // 三种情况的说法不一样，不能无条件包一层再静默返回
            runYebTree();

            // 0.1869④：本轮汇总（只在农场任务本轮真跑时写，任务轮才有汇总意义）
            if (orchardTaskRun) {
                logRoundSummary();
            }

            // 0.1938：不支持的任务清单轮末写盘（只在跑完一轮时；checkOrchardOpen
            // 失败提前 return 时不写——那一轮没跑，没有可对账的内容）。
            UnsupportedTaskCollector.flush(userId, ModelGroup.ORCHARD.getCode());

        } catch (Throwable t) {
            Log.err(TAG, "start.run err:", t);
        }
    }

    /** 异常计数（和新村/海洋一个口径）：轮次被打断记中断，其余记一条失败，计数不留空。 */
    private static void reportException(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            Log.reportTask(key, Log.Bucket.FAILED);
        }
    }

    /**
     * 0.1944 日志降噪：本轮首次记某行（按 key 去重）。首次打日志返回 true；
     * 重复只计入 roundRepeatSkipCount、返回 false（调用方静默）。
     * 约定：跳过/失败日志按「首次记 + 变化记 + 汇总数」——首次记全套，重复的只进轮末汇总数。
     */
    private static boolean logFarmOncePerRound(String key, String line) {
        if (roundLoggedKeys.add(key)) {
            // 调用方都是过程行（领奖异常/handleTask 失败，最终行由定论处出）：只进运行
            OrchardLog.runtime(line);
            return true;
        }
        roundRepeatSkipCount++;
        return false;
    }

    /**
     * 0.1977：任务跳过行首遍记到运行日志（不进农场日志），去重与轮末汇总计数与
     * {@link #logFarmOncePerRound} 共用同一套 key/计数——农场日志只留结果（完成/失败/
     * 得奖），跳过详情仍在运行日志里可查，轮末“重复跳过 N”口径不变。
     */
    private static boolean logSkipOncePerRound(String key, String line) {
        return logSkipOncePerRound(key, line, true);
    }

    /** emitProcess=false：紧跟最终行双写运行+专项，过程行不再重复进运行。 */
    private static boolean logSkipOncePerRound(String key, String line, boolean emitProcess) {
        if (roundLoggedKeys.add(key)) {
            if (emitProcess) {
                OrchardLog.runtime(line);
            }
            return true;
        }
        roundRepeatSkipCount++;
        return false;
    }

    /**
     * 0.1944 日志降噪：每日首轮记一次（Status 每日标记，按账号持久化；key 需带 LOG_ 前缀防串）。
     * 当日首次打日志返回 true，之后返回 false（调用方静默）。进程重启后不重复记。
     */
    private static boolean logRuntimeOncePerDay(String key, String line) {
        if (Status.hasFlagToday(key)) {
            return false;
        }
        Status.flagToday(key);
        OrchardLog.runtime(line);
        return true;
    }

    /** 0.1869④：本轮计数清零（run() 开头）。 */
    private static void resetRoundCounters() {
        roundTasks = 0;
        roundSuccess = 0;
        roundBlacklisted = 0;
        roundManure = 0;
        roundDraws = 0;
        noUrlSkippedTasks.clear();
        // 0.1944：本轮去重集合与重复计数每轮清；error 去重同步清（MessageUtil 侧）。
        roundLoggedKeys.clear();
        roundRepeatSkipCount = 0;
        // 2026-12-18：熔断计数与乐园已报的同轮去重每轮清（阈值的「轮」原来按遍数）
        roundCountedFuseKeys.clear();
        playReportedThisRound.clear();
        gameReportedThisRound.clear();
        MessageUtil.resetFailureDedup("AntOrchard");
    }

    /**
     * 0.1869④：本轮汇总行（共享 farm.log）。待定 = 任务 - 成功 - 拉黑（下限 0），
     * 含可疑错误未满 3 次、游戏上报推迟核对等本轮未定论的任务。
     * 0.1944：追加被静默的重复行数（#重复跳过N / #重复报错N），只在 >0 时出现。
     */
    private static void logRoundSummary() {
        int pending = Math.max(0, roundTasks - roundSuccess - roundBlacklisted);
        int repeatErrors = MessageUtil.getFailureRepeatCount("AntOrchard");
        OrchardLog.runtime("农场本轮自有计数汇总（过程核对，专项汇总见分组完成行）：任务" + roundTasks + "#成功" + roundSuccess
                + "#拉黑" + roundBlacklisted + "#待定" + pending
                + "#肥料" + roundManure + "g#抽奖" + roundDraws + "次"
                + (roundRepeatSkipCount > 0 ? "#重复跳过" + roundRepeatSkipCount : "")
                + (repeatErrors > 0 ? "#重复报错" + repeatErrors : ""));
    }

        /**
     * 活动肥料（500/1000 任务）：XR Ca [67] 形状的统一执行器，xlight facade + interaction.finish，纯 RPC，无 UI。
     * <p>0.1956：按 Ca [67] 直译（JS 转 Java，不自创）：
     * 每个 actionId 最多 2 轮；每轮只拉一次 refinedOperation 清单，两分支同一批处理，
     * 边扫边执行；只有本轮处理了新条目（hasNew）才重拉，否则停。
     * <ul>
     * <li>有 taskInfo：H [115] 解析任务，取 taskId，本轮没处理过就调 U(task, false)
     * （finishOrchardTaskInner，不走内联领奖）；成功记进本轮已处理集合 + hasNew = 真。</li>
     * <li>没 taskInfo：jumpUrl 里抠 spaceCodeFeeds（urlParamDeep），存在且不在今天失败
     * 清单里就调 lb(K, "", K)（xlightProcessAd：场景码空、任务类型即编号本身）；
     * lb 真尝试了才 hasNew = 真；入口命中当日门（今天已到头）直接返回，
     * 不记失败、不置 hasNew（2026-12-18 装回 XR 两道门，见 xlightProcessAd）。</li>
     * <li>收尾：失败清单由 isXlightFailed / markXlightFailed 按天存（XR Ca 的 TaskRecord
     * description），Status 按自然日清，无需另存。</li>
     * </ul>
     * <p>finish 参数只映射、不决定试不试：70000 家族用实证过的 (BABA_FARM_TASK, "70000")；
     * 其余用 XR lb(K, "", K) 的形状（sceneCode 空、taskType 即 spaceCode 本身）。
     * <p>计数口径：成功只计真正领到克数的；已试过（当日门命中）/没领到（无卡）/
     * 到头（finish 602）由 XlightAdResult 分清，不再全挤在 0 里。
     * 日志：有克数时记一条得奖行，中间过程不逐会话打（0.1977 删掉“本轮广告 N 条”汇总行）。
     */
    private void xlightFertilizerUnified() {
        // 2026-12-18：删掉每轮开头清空 Ca 失败列表（0.1958 清脏数据的临时动作
        // 留成了常驻，等于把 XR 的第二道门每轮拆一次）。列表按天存、次日由
        // Status 每日重置清；写入方是 lb 入口命中当日门时（XR 原语义，见下）。
        final LinkedHashMap<Integer, Integer> denomCount = new LinkedHashMap<>();
        String stopReason = null;
        boolean exhaustedToday = false;
        // 空转原因分两种：服务端没下发，跟下发了但广告位今天都试过/在失败列表里
        boolean sawContent = false;
        boolean sawGatedAd = false;
        try {
            for (String actionId : XLIGHT_REFINED_ACTION_IDS) {
                // Ca [67]：每个 actionId 最多 2 轮；每轮拉一次清单，立即处理，有新处理才重拉。
                for (int iter = 0; iter < 2; iter++) {
                    String res = AntOrchardRpcCall.refinedOperation(actionId);
                    if (res == null || res.isEmpty()) {
                        break;
                    }
                    JSONObject jo = new JSONObject(res);
                    JSONArray contentList = jo.optJSONArray("contentList");
                    if (contentList == null) {
                        JSONObject data = jo.optJSONObject("data");
                        if (data != null) {
                            contentList = data.optJSONArray("contentList");
                        }
                    }
                    if (contentList == null || contentList.length() == 0) {
                        break;
                    }
                    sawContent = true;
                    boolean hasNew = false;
                    Set<String> processedTaskIds = new HashSet<>();
                    for (int i = 0; i < contentList.length(); i++) {
                        JSONObject item = contentList.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        JSONObject bizExtInfo = item.optJSONObject("bizExtInfo");
                        if (bizExtInfo == null) {
                            String bizExtStr = item.optString("bizExtInfo", "");
                            if (!bizExtStr.isEmpty()) {
                                try {
                                    bizExtInfo = new JSONObject(bizExtStr);
                                } catch (Throwable ignored) {
                                    continue;
                                }
                            }
                        }
                        if (bizExtInfo == null) {
                            continue;
                        }
                        if (bizExtInfo.has("taskInfo")) {
                            // Ca taskInfo 分支：H [115] 解析任务，U(task, false)。
                            JSONObject task = parseXlightTaskInfo(bizExtInfo);
                            if (task == null) {
                                continue;
                            }
                            String taskId = task.optString("taskId", "");
                            if (taskId.isEmpty() || processedTaskIds.contains(taskId)) {
                                continue;
                            }
                            String title = resolveXlightTaskTitle(task);
                            if (AntOrchardTaskList.getValue().contains(title)) {
                                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SKIPPED,
                                        "黑名单任务，活动肥料清单分支不做");
                                continue;
                            }
                            Boolean dispatched = finishOrchardTaskFused(task, title, taskId);
                            if (dispatched == null) {
                                if (roundLoggedKeys.add("finalskip:" + taskId)) {
                                    OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SKIPPED,
                                            "本轮不分发（熔断/核对窗/交易类等，原因见运行过程行）");
                                } else {
                                    Log.reportTask(taskId, Log.Bucket.SKIPPED);
                                }
                                continue;
                            }
                            boolean ok = dispatched;
                            pendingVerifyTasks.remove(taskId);
                            pendingVerifyNoBlacklist.remove(taskId);
                            pendingVerifyBlacklistEligible.remove(taskId);
                            gameReportedThisRound.remove(taskId);
                            // Ca 任务不在主清单里，落盘的游戏待核对也要摘，
                            // 否则主清单核对会因「不在列表」记一行
                            removePendingGameReport(taskId);
                            if (ok) {
                                processedTaskIds.add(taskId);
                                hasNew = true;
                                int awardCount = task.has("confAwardCount")
                                        ? task.optInt("confAwardCount", 0) : task.optInt("awardCount", 0);
                                TaskAlternative.markVerifiedToday(taskId);
                                // 分发成功不等于领奖确认（本分支不内联领奖）：面额只作
                                // 待确认说明，不计收益，记待处理等清单/下轮定论
                                JSONObject tdc = task.optJSONObject("taskDisplayConfig");
                                String desc = tdc != null ? tdc.optString("desc", "") : "";
                                OrchardLog.task(taskId, "[" + title + desc + "]",
                                        Log.Bucket.PENDING,
                                        "已触发，领奖未确认"
                                                + (awardCount > 0
                                                ? "（任务面额" + awardCount + "g，未确认不计收益）" : ""));
                            } else {
                                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.PENDING,
                                        "分发未完成，下轮再试");
                            }
                        } else {
                            // Ca 广告分支：取 spaceCodeFeeds，调 lb(K, "", K)。
                            String jumpUrl = bizExtInfo.optString("jumpUrl", "");
                            if (jumpUrl.isEmpty()) {
                                continue;
                            }
                            String spaceCode = HandleTaskCall.urlParamDeep(jumpUrl, "spaceCodeFeeds");
                            if (spaceCode == null || spaceCode.isEmpty()) {
                                continue;
                            }
                            // Ca 级失败列表（XR Ca 的 !f.includes(K)）。
                            // 0.1944 D 类：今天首轮记 1 次，之后静默（Status 每日标记，按账号）。
                            if (TaskAlternative.isXlightFailed(spaceCode)) {
                                sawGatedAd = true;
                                logRuntimeOncePerDay("LOG_CA_SKIP_" + spaceCode,
                                        "活动肥料广告位 " + spaceCode + " 在当日失败列表里，今天跳过（过程）");
                                continue;
                            }
                            final String finishSceneCode = spaceCode.contains("70000")
                                    ? XLIGHT_SCENE_CODE_70000 : "";
                            final String finishTaskType = spaceCode.contains("70000")
                                    ? XLIGHT_TASK_TYPE_70000 : spaceCode;
                            XlightAdHandler handler = result -> {
                                int grams = 0;
                                for (JSONObject card : result.cards) {
                                    int rewardNumber = card.optInt("rewardNumber", 0);
                                    if (rewardNumber <= 0) {
                                        continue; // 非肥料卡不 finish
                                    }
                                    String finishResp = finishXlightCardRaw(card, result.playingBizId,
                                            finishSceneCode, finishTaskType, true);
                                    if (!XlightRpcCall.isFinishSuccess(finishResp)) {
                                        // errCode 原样带回：602 到头、600/051 不关门，
                                        // 判定在 xlightProcessAd；已领到的克数不丢
                                        return XlightFinishOutcome.failed(grams,
                                                XlightRpcCall.finishErrCode(finishResp), finishResp);
                                    }
                                    grams += rewardNumber;
                                    denomCount.merge(rewardNumber, 1, Integer::sum);
                                }
                                return grams == 0 ? XlightFinishOutcome.NO_MATCHING_CARD
                                        : XlightFinishOutcome.ok(grams);
                            };
                            XlightAdResult ad = xlightProcessAd(spaceCode, jumpUrl, handler);
                            if (ad.state == XlightAdState.ALREADY_TRIED) {
                                // XR 的 lb-false：今天已到头，不记失败、不置 hasNew，
                                // 本遍没新处理就不再重拉清单
                                sawGatedAd = true;
                                continue;
                            }
                            hasNew = true;
                            if (ad.state == XlightAdState.EXHAUSTED) {
                                exhaustedToday = true;
                            } else if (ad.state == XlightAdState.NO_REWARD) {
                                stopReason = "本轮无匹配卡";
                            } else if (ad.state == XlightAdState.FINISH_FAILED) {
                                stopReason = "finish 失败（errCode=" + ad.detail + "）";
                            }
                            TimeUtil.sleep(1000);
                        }
                    }
                    if (!hasNew) {
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "xlightFertilizerUnified err:", t);
        }
        int totalGrams = 0;
        for (Map.Entry<Integer, Integer> e : denomCount.entrySet()) {
            totalGrams += e.getKey() * e.getValue();
        }
        // 汇总里“成功”只计真正 finish 到卡的（grams > 0）。
        // 0.1944：0 广告时不打汇总行（0 条无信息），与丰收扩展行合并省 1–2 行/空轮。
        // 0.1977：删掉“本轮广告 N 条”汇总行（计数不准、没必要）。
        if (totalGrams > 0) {
            StringBuilder sb = new StringBuilder("活动肥料广告 完成：");
            boolean first = true;
            for (Map.Entry<Integer, Integer> e : denomCount.entrySet()) {
                if (!first) {
                    sb.append("，");
                }
                first = false;
                sb.append(e.getKey()).append("g ×").append(e.getValue());
            }
            sb.append("，共 ").append(totalGrams).append("g");
            if (exhaustedToday) {
                sb.append("，今天额度已到头");
            }
            OrchardLog.result(sb.toString());
            // 0.1885：活动肥料按方法调用计 1 个任务（不按卡数计），肥料进本轮汇总。
            roundManure += totalGrams;
            roundTasks++;
            roundSuccess++;
            // 0.1944 改动 3：按面额记当日得肥统计（500/1000 开关小字显示用；只记数，不改收集）。
            // userId 是 run() 开头赋值的实例字段（见 :493），不用再调 UserIdMap.getCurrentUid()。
            ActivityFertilizerDailyStats.record(userId, denomCount);
            Log.reportTask("活动肥料广告", true);
            Log.addReward("肥料g", totalGrams);
        } else if (exhaustedToday) {
            // 602 当天只会撞到一次（撞到就关门），这行天然一天一行
            OrchardLog.task("活动肥料广告", Log.Bucket.SKIPPED,
                    "今天额度已到头（finish 602 发奖失败，预期业务失败），今天不再试");
        } else if (stopReason != null) {
            OrchardLog.task("活动肥料广告", Log.Bucket.PENDING,
                    "本轮未领到肥料（" + stopReason + "），下轮再试");
        } else if (Log.currentScopeEmpty()) {
            // 最常见的空轮：额度早就领满了，广告位全在当日门/失败列表里，
            // taskInfo 也没有。原来这一轮配置项是「未上报」，看不出是领满了还是没接计数
            Log.taskSkipped("活动肥料", sawGatedAd
                    ? "今天的广告位都试过了（额度到头或在失败列表里），本轮没新卡可领"
                    : sawContent ? "下发的清单里没有可做的任务，也没有广告位"
                    : "服务端本轮没下发活动肥料清单");
        }
        // 单广告位的当日门由 xlightProcessAd 管（"xlight::"+spaceCode，
        // 只在 finish 602 时关）；Ca 级失败列表由 isXlightFailed /
        // markXlightFailed 管，两道门都按天清。
    }

    /**
     * H [115] 式解析 taskInfo：字符串 → JSON.parse，非字符串原样，空值/解析失败返回 null。
     * （原 xlightTaskInfoViaRefinedOperation 里的解析逻辑，Ca 直译后只做解析，不拉清单。）
     */
    private static JSONObject parseXlightTaskInfo(JSONObject bizExtInfo) {
        Object taskInfo = bizExtInfo.opt("taskInfo");
        if (taskInfo instanceof JSONObject) {
            return (JSONObject) taskInfo;
        }
        if (taskInfo instanceof String) {
            String s = ((String) taskInfo).trim();
            if (!s.isEmpty()) {
                try {
                    return new JSONObject(s);
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }
        return null;
    }


    /** 单广告的卡片处理：对一次 facade 返回做 finish，结果带 errCode 回来判定。 */
    private interface XlightAdHandler {
        XlightFinishOutcome finish(XlightRpcCall.FacadeResult result);
    }

    /** 一次 facade 的卡 finish 结果：领到的克数 + 失败时的 errCode/原始返回。 */
    private static final class XlightFinishOutcome {
        static final XlightFinishOutcome NO_MATCHING_CARD = new XlightFinishOutcome(0, null, null);
        final int grams;
        /** null=没失败（成功或无匹配卡）；非 null=finish 失败的 errCode（可能为空串） */
        final String errCode;
        final String rawResponse;

        private XlightFinishOutcome(int grams, String errCode, String rawResponse) {
            this.grams = grams;
            this.errCode = errCode;
            this.rawResponse = rawResponse;
        }

        static XlightFinishOutcome ok(int grams) {
            return new XlightFinishOutcome(grams, null, null);
        }

        static XlightFinishOutcome failed(int gramsSoFar, String errCode, String rawResponse) {
            return new XlightFinishOutcome(gramsSoFar, errCode == null ? "" : errCode, rawResponse);
        }
    }

    /**
     * 单广告位一轮的定论（2026-12-18）：原先 int 克数把「已试过」和「没领到」
     * 全挤在 0 里，Ca 分不清该不该置 hasNew、日志也说不清为什么停。
     */
    private enum XlightAdState {
        /** 入口命中当日门：今天已到头，本轮一个请求都没发 */
        ALREADY_TRIED,
        /** 本轮 finish 回 602：额度到头，当日门已关（grams 可能是本轮刚领满的） */
        EXHAUSTED,
        /** 领到了，循环以连续无卡正常收尾 */
        GOT_REWARD,
        /** 试过了、连续无卡，一克没领到；不关门，下轮再试 */
        NO_REWARD,
        /** finish 非 602 失败（600 频控/051 偶发/未知）：不关门，下轮再试 */
        FINISH_FAILED
    }

    private static final class XlightAdResult {
        final XlightAdState state;
        final int grams;
        /** FINISH_FAILED 时的 errCode，其余为空 */
        final String detail;

        XlightAdResult(XlightAdState state, int grams, String detail) {
            this.state = state;
            this.grams = grams;
            this.detail = detail == null ? "" : detail;
        }
    }

            /**
     * 0.1902 P0-2：XR U [61] 的标题回落链（日志标题用）。
     * tdc.title → task.gameTitle → tdc.floatBallConfig.floatBallText
     * → bizInfo.floatBallConfig.floatBallText → tdc.completeBtn → "任务"。
     * 实测：CGNNC 有 tdc.title「玩闯关挪挪车30s」；NCDDP 无 title，tdc 与 bizInfo
     * 的 floatBallText 均为「玩小游戏30s得肥料」，与 XR farm.log 的完成行一致。
     */
    private static String resolveXlightTaskTitle(JSONObject task) {
        JSONObject tdc = task.optJSONObject("taskDisplayConfig");
        if (tdc != null) {
            String title = tdc.optString("title", "");
            if (!title.isEmpty()) {
                return title;
            }
        }
        String gameTitle = task.optString("gameTitle", "");
        if (!gameTitle.isEmpty()) {
            return gameTitle;
        }
        if (tdc != null) {
            JSONObject fb = tdc.optJSONObject("floatBallConfig");
            if (fb != null) {
                String text = fb.optString("floatBallText", "");
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        JSONObject bizInfo = task.optJSONObject("bizInfo");
        if (bizInfo != null) {
            JSONObject fb = bizInfo.optJSONObject("floatBallConfig");
            if (fb != null) {
                String text = fb.optString("floatBallText", "");
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        if (tdc != null) {
            String btn = tdc.optString("completeBtn", "");
            if (!btn.isEmpty()) {
                return btn;
            }
        }
        return "任务";
    }

    /**
     * 处理单个 xlight 广告位（XR lb 形状 + 2026-12-18 装回两道门）。
     * <p>内循环照 XR：facade 只要给卡就继续调（累计克数），连续 3 次没卡才停，
     * 60 次安全上限。0.1957 拆入口门的理由是误读——XR 连调 12 次 facade 在一次
     * lb 循环内部，门拦的是「下一轮再进 lb」，不是循环里的重复；0.1959 内循环
     * 已能一次领干净，拆门只剩额度领完后每轮白调。
     * <p>关门口径比 XR 窄一格、按实包定（用户 2026-12-18 批准）：XR 试过就关，
     * 这里只有 finish 回 602（发奖失败，544 个历史包里每次都是当天最后一包，
     * 12-18 分身实测到头后 facade 照样给 1000g 卡、finish 602）才关当天门；
     * 600 频控、051 偶发后续仍能成功，无卡也可能是服务端没重置，都不关门。
     * <p>第二道门（Ca 失败列表）照 XR 原语义：lb 返回 false——即入口命中当日门
     * ——时才把 spaceCode 记进列表，之后 Ca 在调 lb 之前就跳过。不记失败计数、
     * 不打失败行：到头是正常收尾，不是失败。
     * <p>pageUrl 形态与调用间隔本批不动（间隔在 XR 原生桥内、未证实，不猜 sleep）。
     */
    private XlightAdResult xlightProcessAd(String spaceCode, String pageUrl, XlightAdHandler handler) {
        String marker = "xlight::" + spaceCode;
        if (TaskAlternative.verifiedToday(marker)) {
            TaskAlternative.markXlightFailed(spaceCode);
            return new XlightAdResult(XlightAdState.ALREADY_TRIED, 0, "");
        }
        int totalGrams = 0;
        int consecutiveFails = 0;
        int attempts = 0;
        String lastRetCode = "";
        String lastRaw = "";
        String lastNoCardReason = "facade 未返回卡";
        boolean facadeThrew = false;
        long startedAt = System.currentTimeMillis();
        try {
            for (int attempt = 0; attempt < XLIGHT_LOOP_MAX_ATTEMPTS; attempt++) {
                String resp;
                try {
                    attempts++;
                    resp = XlightRpcCall.facade(spaceCode, pageUrl);
                } catch (Throwable t) {
                    facadeThrew = true;
                    Log.err(TAG, "活动肥料 facade err:", t);
                    break;
                }
                if (resp == null || resp.isEmpty()) {
                    lastNoCardReason = "facade 响应为空";
                    lastRaw = "";
                    if (++consecutiveFails >= XLIGHT_FALLBACK_MAX_TRIES) {
                        break;
                    }
                    TimeUtil.sleep(500);
                    continue;
                }
                lastRaw = resp;
                XlightRpcCall.FacadeResult result = XlightRpcCall.parseFacade(resp);
                if (result != null) {
                    lastRetCode = result.retCode;
                }
                if (result == null || result.playingBizId == null || result.playingBizId.isEmpty()
                        || result.cards == null || result.cards.isEmpty()) {
                    // 没卡才算一次失败；retCode=217 本身不是（带卡的 217 是正常形态）。
                    // 桥免判不代表风控信号一起免：1009/验证码照样记
                    recordRiskSignalRaw(resp);
                    lastNoCardReason = result == null ? "facade 响应解析失败" : "facade 未返回卡";
                    if (++consecutiveFails >= XLIGHT_FALLBACK_MAX_TRIES) {
                        break;
                    }
                    TimeUtil.sleep(500);
                    continue;
                }
                XlightFinishOutcome outcome = handler.finish(result);
                totalGrams += outcome.grams;
                if (outcome.errCode != null) {
                    if (XlightRpcCall.FINISH_EXHAUSTED.equals(outcome.errCode)) {
                        // 唯一的到头信号：关当天门，今天这个广告位不再碰
                        TaskAlternative.markVerifiedToday(marker);
                        return new XlightAdResult(XlightAdState.EXHAUSTED, totalGrams, outcome.errCode);
                    }
                    // 照 XR lb 预算：finish 失败计连续失败，满 3 次关当天门，不分 errCode
                    // （2026-12-27：001 逐码判定漏掉连试 25 次，整套对齐 lb）
                    String failKey = "xlightFinishFail::" + spaceCode;
                    Status.incrCountToday(failKey);
                    int failCount = Status.getCountToday(failKey);
                    boolean gate = failCount >= XLIGHT_FALLBACK_MAX_TRIES;
                    if (gate) {
                        TaskAlternative.markVerifiedToday(marker);
                    }
                    Log.diagnosis("活动肥料 finish", XlightRpcCall.FINISH_OP, outcome.errCode,
                            "广告位 " + spaceCode + " finish 失败 errCode=" + outcome.errCode
                                    + (XlightRpcCall.finishErrMessage(outcome.rawResponse).isEmpty() ? ""
                                    : "：" + XlightRpcCall.finishErrMessage(outcome.rawResponse))
                                    + "（facade retCode=" + lastRetCode + "，今日失败 " + failCount + " 次）",
                            outcome.rawResponse, gate ? "连续失败满 3 次，关当天门" : "本轮停这个广告位，下轮再试", false,
                            attempts, System.currentTimeMillis() - startedAt,
                            "spaceCode=" + spaceCode, "errCode=0 或 602（到头）",
                            "errCode=" + outcome.errCode);
                    return new XlightAdResult(XlightAdState.FINISH_FAILED, totalGrams, outcome.errCode);
                }
                if (outcome.grams == 0) {
                    lastNoCardReason = "facade 给的卡没有肥料卡";
                    if (++consecutiveFails >= XLIGHT_FALLBACK_MAX_TRIES) {
                        break;
                    }
                    TimeUtil.sleep(500);
                    continue;
                }
                consecutiveFails = 0;
                TimeUtil.sleep(1000);
            }
        } catch (Throwable t) {
            Log.err(TAG, "xlightProcessAd err:", t);
        }
        if (totalGrams > 0) {
            // 领到过再无卡是循环正常收尾，不是失败，不进诊断
            return new XlightAdResult(XlightAdState.GOT_REWARD, totalGrams, "");
        }
        if (!facadeThrew) {
            Log.diagnosis("活动肥料 facade", XlightRpcCall.FACADE_OP, lastRetCode,
                    "广告位 " + spaceCode + " " + lastNoCardReason
                            + "（retCode=" + lastRetCode + "，连续 " + consecutiveFails + " 次）",
                    lastRaw, "不关当天门，下轮再试", false,
                    attempts, System.currentTimeMillis() - startedAt,
                    "spaceCode=" + spaceCode, "playingResult 带奖励卡", lastNoCardReason);
        }
        return new XlightAdResult(XlightAdState.NO_REWARD, 0, lastRetCode);
    }

    /** 原始响应里若有风控信号（1009/验证码/1006）就记一笔；解析不了就算了。 */
    private static void recordRiskSignalRaw(String raw) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        try {
            MessageUtil.recordRiskSignal(new JSONObject(raw));
        } catch (Throwable ignored) {
            // 不是 JSON 就没有可记的信号
        }
    }

    /**
     * finish 一张 xlight 奖励卡，返回原始响应（调用方按 errCode 判，
     * 不再压成 boolean 把 602/600/051 混在一起）。调用抛异常返回 null；
     * logErr 为真时记一条 Log.err。
     */
    private String finishXlightCardRaw(JSONObject card, String playingBizId, String sceneCode, String taskType, boolean logErr) {
        try {
            return XlightRpcCall.finish(sceneCode, taskType, playingBizId, card);
        } catch (Throwable t) {
            if (logErr) {
                Log.err(TAG, "活动肥料 finish err:", t);
            }
            return null;
        }
    }

    /**
     * 丰收扩展：interaction.create(BABA_FARM_EXPAND_FEEDS) → interaction.finish，纯 RPC，无 UI。
     * 每轮 create→finish 一次得 1000g；循环只在 create 报已达每日上限、未返回 playBizId、
     * 或 finish 未返回奖励时停。create/finish 参数照 XR AntOrchard.js [65] Aa 的片段
     * （数组体，未经抓包实证——若上机失败先看本轮日志的 stopReason）。
     * 日志：每轮只打一条汇总（丰收扩展 ×N，共 Xg），中间过程不逐次打。
     */
    private void xlightFertilizerExpand() {
        // 0.1892：不加 Ca 级失败列表。XR 的 Aa [68]（丰收扩展）不走 Ca/lb，
        // 没有 description 门控；失败由 frequencyLimit / finish 无奖励停，
        // 与 Ca 级列表无关。按 XR 不自创。
        if (Status.hasFlagToday("xlightExpand::dayGate")) {
            OrchardLog.task("丰收扩展", Log.Bucket.SKIPPED, "今日已试满，当日关门");
            return;
        }
        int count = 0;
        int totalGrams = 0;
        String stopReason = null;
        try {
            for (int i = 0; i < MAX_XLIGHT_EXPAND_SESSIONS; i++) {
                String resp;
                try {
                    resp = XlightRpcCall.createExpandFeeds();
                } catch (Throwable t) {
                    stopReason = "create 调用异常";
                    Log.err(TAG, "丰收扩展 create err:", t);
                    break;
                }
                if (resp == null || resp.isEmpty()) {
                    stopReason = "create 响应为空";
                    break;
                }
                XlightRpcCall.CreateResult created = XlightRpcCall.parseCreate(resp);
                if (created == null) {
                    stopReason = "create 响应解析失败";
                    break;
                }
                if (created.reachFrequencyLimit) {
                    stopReason = "已达每日上限";
                    break;
                }
                if (created.playingBizId == null || created.playingBizId.isEmpty()) {
                    stopReason = "create 未返回 playBizId";
                    break;
                }
                String finishResp;
                try {
                    finishResp = XlightRpcCall.finishExpand(created.playingBizId);
                } catch (Throwable t) {
                    stopReason = "finish 调用异常";
                    Log.err(TAG, "丰收扩展 finish err:", t);
                    break;
                }
                int grams = XlightRpcCall.parseExpandFinish(finishResp);
                if (grams <= 0) {
                    stopReason = "finish 未返回奖励";
                    // 会话建起来了、finish 没给奖励：待处理；循环合并计数，
                    // 不按 playingBizId 拆（最终行在段尾统一出）
                    break;
                }
                count++;
                totalGrams += grams;
                // 循环合并计数：多次会话是同一个内部任务，段尾一行最终结果
                //（成功次数/克数写进详情），不按 playingBizId 拆计数
                TimeUtil.sleep(1000);
            }
        } catch (Throwable t) {
            Log.err(TAG, "xlightFertilizerExpand err:", t);
        }
        // 当轮试过或服务端报上限，当日关门（XR 无门，用户 2026-12-24 定）；
        // 一次都没试成（异常）不关门，下轮再试
        if (count > 0 || stopReason != null) {
            Status.flagToday("xlightExpand::dayGate");
        }
        if (totalGrams > 0) {
            OrchardLog.task("丰收扩展", Log.Bucket.SUCCESS,
                    "完成" + count + "次，共" + totalGrams + "g"
                            + (stopReason != null ? "（后停：" + stopReason + "）" : ""));
            // 0.1885：同 xlightFertilizer，按方法调用计 1 个任务。
            roundManure += totalGrams;
            roundTasks++;
            roundSuccess++;
            Log.addReward("肥料g", totalGrams);
        } else if (stopReason != null) {
            // 一次都没领到：已达每日上限是跳过（今天做完了，预期业务失败），
            // create/finish 出问题是待处理（下轮还要再试）。失败必有专项最终行，
            // 不再按日静默（计数与最终行同键，只报一次）
            OrchardLog.task("丰收扩展", "已达每日上限".equals(stopReason)
                            ? Log.Bucket.SKIPPED : Log.Bucket.PENDING,
                    "本轮未领到肥料（" + stopReason + "）");
        }
    }

    /**
     * 农场抽抽乐（阿肥寻宝记 / 农场抽抽乐普通版）
     * 流程：进入活动 → 遍历场景领取已完成任务奖励 → 同步次数 → 循环抽奖至次数为 0
     */
    private void orchardChouChouLe() {
        try {
            // XR na [110] 每轮调 qa [108] 两次：ANTORCHARD_DRAW_TIMES（抽抽乐）
            // 与 ORCHARD_GOODS_DRAW（助农刮刮乐）。弹窗轮只选抽抽乐时不顺带助农：
            // GOODS_DRAW 只在非弹窗轮（照旧随抽抽乐开关跑）或助农 unit 真跑时进。
            orchardChouChouLeByScene("ANTORCHARD_DRAW_TIMES");
            if (sideActionAllowed(supportAgriDraw)) {
                orchardChouChouLeByScene("ORCHARD_GOODS_DRAW");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardChouChouLe err:", t);
        }
    }

    /**
     * XR qa [108]：抽奖入口。入口先查“抽奖不存在”标记（今天已确认则不再查，
     * &gt;10 点用 New 键）；活动不存在则记标记返回。
     */
    private void orchardChouChouLeByScene(String sceneCode) {
        try {
            String absentKey = "农场抽抽乐不存在"
                    + (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) > 10 ? "New" : "");
            // 「活动不存在」当日标记按已完成类处理：对应 unit 强制选中时绕过重查，服务端状态兜底
            if (doneToday("TaskAlternative::verify::" + absentKey,
                    "ORCHARD_GOODS_DRAW".equals(sceneCode) ? supportAgriDraw : orchardChouChouLe)) {
                // 今天早些时候已经确认活动不存在：跳过，但得报，
                // 不然一整天的抽抽乐配置项都是「未上报」
                OrchardLog.task("抽抽乐::" + sceneCode, "农场抽抽乐", Log.Bucket.SKIPPED, "今天已确认活动不存在，不再查");
                return;
            }
            String res = AntOrchardRpcCall.enterDrawActivityantorchard("", sceneCode, "antorchard");
            JSONObject resData = new JSONObject(res);
            // 活动不存在 → 记标记，今天不再查
            if (resData.optString("resultMessage", "").contains("活动不存在")) {
                TaskAlternative.markVerifiedToday(absentKey);
                OrchardLog.task("抽抽乐::" + sceneCode, "农场抽抽乐", Log.Bucket.SKIPPED,
                        "活动不存在，已标记今天不再查");
                return;
            }
            // 该接口只回 code=100000000 + desc=处理成功，没有 success 字段，checkSuccess 会误判失败
            if (!"100000000".equals(resData.optString("code")) && !OrchardLog.success(resData)) {
                // 服务端明确没认进活动：失败最终行 + 诊断（原始返回只进诊断）
                OrchardLog.fail("抽抽乐::" + sceneCode, "农场抽抽乐进活动",
                        "抽抽乐进活动", "enterDrawActivityantorchard", resData,
                        "本轮停这个场景，下轮再试", false, "sceneCode=" + sceneCode);
                return;
            }
            // 当前响应把 drawActivity 直接放在顶层（对象，非数组）；旧结构才是 drawSceneGroups/drawScene
            JSONObject drawActivity = resData.optJSONObject("drawActivity");
            if (drawActivity != null) {
                orchardChouChouLeGroup(drawActivity,
                        drawActivity.optString("sceneCode", sceneCode));
                return;
            }
            JSONArray drawSceneGroups = resData.optJSONArray("drawSceneGroups");
            if (drawSceneGroups == null) {
                JSONObject drawScene = resData.optJSONObject("drawScene");
                if (drawScene != null) {
                    drawSceneGroups = new JSONArray();
                    drawSceneGroups.put(drawScene);
                }
            }
            if (drawSceneGroups == null || drawSceneGroups.length() == 0) {
                Log.taskSkipped("抽抽乐::" + sceneCode, "服务端没下发抽奖场景");
                return;
            }
            boolean anyGroup = false;
            for (int i = 0; i < drawSceneGroups.length(); i++) {
                JSONObject drawScene = drawSceneGroups.optJSONObject(i);
                if (drawScene == null) {
                    continue;
                }
                JSONObject inner = drawScene.optJSONObject("drawActivity");
                if (inner == null) {
                    continue;
                }
                // qa [108]：d = group.sceneCode，f = group.drawActivity
                String groupScene = drawScene.optString("sceneCode", "");
                if (groupScene.isEmpty()) {
                    groupScene = inner.optString("sceneCode", sceneCode);
                }
                anyGroup = true;
                orchardChouChouLeGroup(inner, groupScene);
            }
            if (!anyGroup) {
                Log.taskSkipped("抽抽乐::" + sceneCode, "下发的抽奖场景里没有活动");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardChouChouLe err:", t);
        }
    }

    /**
     * XR qa [108] 第 5–8 步：单 group 处理。endTime 已过的 group 跳过；
     * ORCHARD_GOODS_DRAW 先走助农专线领阶段奖励，再抽奖；其余先跑第二清单 zb，
     * 再抽奖（0.1903 P0-3：qa 只对非 GOODS_DRAW 的 group 调 zb）。
     */
    private void orchardChouChouLeGroup(JSONObject drawActivity, String groupSceneCode) {
        try {
            String activityId = drawActivity.optString("activityId");
            String name = drawActivity.optString("name");
            // endTime < now 的 group 跳过（秒/毫秒都兼容：>1e12 当毫秒，否则 ×1000）
            long endTime = drawActivity.optLong("endTime", 0);
            if (endTime > 0) {
                long endMs = endTime > 1_000_000_000_000L ? endTime : endTime * 1000L;
                if (endMs < System.currentTimeMillis()) {
                    OrchardLog.task("抽奖::" + groupSceneCode, "农场抽抽乐[" + name + "]", Log.Bucket.SKIPPED, "活动已结束");
                    return;
                }
            }
            OrchardLog.runtime("农场抽抽乐开始处理[" + name + "]（过程）");
            if ("ORCHARD_GOODS_DRAW".equals(groupSceneCode)) {
                if (SUPPORT_AGRI_ENABLED) {
                    orchardSupportAgriStages();
                }
            } else {
                // 0.1903 P0-3：XR qa [108]——非 GOODS_DRAW 的 group 先跑第二清单 zb
                //（sceneCode + "_TASK"，默认递归 3），再抽奖。
                orchardSecondListTasks(groupSceneCode + "_TASK");
            }
            orchardChouChouLeScene(activityId, name, groupSceneCode);
        } catch (Throwable t) {
            Log.err(TAG, "orchardChouChouLeGroup err:", t);
        }
    }

    /**
     * XR qa [108] 第 7 步：助农刮刮乐领阶段奖励。
     * querySupportAgriActivity → personal.stages[]，claimable 的逐个
     * claimSupportAgriReward，成功记「领取[奖牌名]+Xg」。
     * 完成标准是“阶段奖励已领 + 抽奖已做”，不因任务未翻 FINISHED 拉黑。
     */
    private void orchardSupportAgriStages() {
        try {
            String res = AntOrchardRpcCall.querySupportAgriActivity();
            if (res == null || res.isEmpty()) {
                return;
            }
            orchardSupportAgriStages(new JSONObject(res));
        } catch (Throwable t) {
            Log.err(TAG, "orchardSupportAgriStages err:", t);
        }
    }

    /**
     * 助农刮刮乐独立入口（0.1971，Sesame-F 移植的最小集）：
     * query → 活动进行中判定（status=="COUNTING" 且 drawActivityId 非空）→
     * 领阶段奖励 → 抽奖。抽奖走 mod 现有的 orchardChouChouLeScene
     *（XR qa [108]/Ab 验证过的 RPC 体 + drawSync 取次数），不搬 Sesame-F 的
     * NORMAL 体 enter/draw/batch 与单抽逻辑。
     */
    /** 助农刮刮乐活动已下线（2026-12-28 Lovesky、12-29 上游均隐藏，mod 实轮服务端
     *  不再下发）：代码保留，恒跳过不执行；活动恢复下发时改回 true。 */
    private static final boolean SUPPORT_AGRI_ENABLED = false;

    private void orchardSupportAgriDraw() {
        if (!SUPPORT_AGRI_ENABLED) {
            Log.taskSkipped("助农刮刮乐", "活动已下线，跳过");
            return;
        }
        try {
            String res = AntOrchardRpcCall.querySupportAgriActivity();
            if (res == null || res.isEmpty()) {
                Log.taskPending("助农刮刮乐", "查活动无响应，下轮再试");
                return;
            }
            JSONObject jo = new JSONObject(res);
            JSONObject activity = jo.optJSONObject("activity");
            if (activity == null) {
                Log.taskSkipped("助农刮刮乐", "服务端没下发助农活动");
                return;
            }
            // 活动进行中判定：status 有值且不是 COUNTING 时跳过；status 缺失时照旧跑
            //（mod 原有逻辑不看 status，缺失不拦截）。
            String status = activity.optString("status", null);
            if (status != null && !"COUNTING".equals(status)) {
                Log.taskSkipped("助农刮刮乐", "活动不在进行中（status=" + status + "）");
                return;
            }
            String activityId = activity.optString("drawActivityId");
            if (activityId == null || activityId.isEmpty()) {
                Log.taskSkipped("助农刮刮乐", "活动里没有 drawActivityId，没法抽奖");
                return;
            }
            orchardSupportAgriStages(jo);
            orchardChouChouLeScene(activityId, "助农刮刮乐", "ORCHARD_GOODS_DRAW");
            if (Log.currentScopeEmpty()) {
                Log.taskSkipped("助农刮刮乐", "没有可领的阶段奖励，抽奖也没机会");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardSupportAgriDraw err:", t);
        }
    }

    /**
     * XR qa [108] 第 7 步：助农刮刮乐领阶段奖励（已解析的 query 响应）。
     * personal.stages[]，claimable 的逐个 claimSupportAgriReward，
     * 成功记「领取[奖牌名]+Xg」。
     * 完成标准是“阶段奖励已领 + 抽奖已做”，不因任务未翻 FINISHED 拉黑。
     */
    private void orchardSupportAgriStages(JSONObject jo) {
        try {
            JSONObject personal = jo.optJSONObject("personal");
            if (personal == null) {
                return;
            }
            JSONArray stages = personal.optJSONArray("stages");
            if (stages == null) {
                return;
            }
            for (int i = 0; i < stages.length(); i++) {
                JSONObject stage = stages.optJSONObject(i);
                if (stage == null || !stage.optBoolean("claimable", false)) {
                    continue;
                }
                String stageId = stage.optString("stageId");
                if (stageId == null || stageId.isEmpty()) {
                    continue;
                }
                String claimRes = AntOrchardRpcCall.claimSupportAgriReward(stageId);
                if (claimRes == null || claimRes.isEmpty()) {
                    OrchardLog.task("助农阶段::" + stageId, "助农阶段奖励", Log.Bucket.PENDING,
                            "领奖无响应，下轮再试");
                    continue;
                }
                // 响应形状未抓包实证：success:false 明确失败时跳过，其余按成功记（XR 只判 falsy）
                try {
                    JSONObject claimJo = new JSONObject(claimRes);
                    if (claimJo.has("success") && !claimJo.optBoolean("success", true)) {
                        // success:false 是服务端明确拒绝：失败最终行 + 诊断，不冒充跳过
                        OrchardLog.fail("助农阶段::" + stageId, "助农阶段奖励领奖",
                                "助农阶段领奖", "claimSupportAgriReward", claimJo,
                                "本轮停这一阶段，下轮再试", false, "stageId=" + stageId);
                        continue;
                    }
                } catch (Throwable ignored) {
                    // 非 JSON 响应：按成功记
                }
                JSONObject badge = stage.optJSONObject("badge");
                JSONObject badgeInfo = badge == null ? null : badge.optJSONObject("badgeDisplayInfo");
                String medalName = badgeInfo == null ? "奖励" : badgeInfo.optString("medalName", "奖励");
                int amount = badgeInfo == null ? 0 : badgeInfo.optInt("rewardManureAmount", 0);
                if (amount <= 0) {
                    amount = stage.optInt("rewardManureAmount", 0);
                }
                OrchardLog.task("助农阶段::" + stageId, "助农阶段奖励[" + medalName + "]",
                        Log.Bucket.SUCCESS, "+" + amount + "g（克数取阶段面额，领奖响应未带克数）");
                if (amount > 0) {
                    roundManure += amount;
                }
                Log.addReward("肥料g", amount);
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardSupportAgriStages err:", t);
        }
    }

    /**
     * XR zb [109]：第二清单独立执行器（0.1903 P0-3）。
     * <p>listTaskantorchard 拉清单，倒序遍历；每任务最多做
     * {@code max(rightsTimesLimit - rightsTimes, 1)} 次，每次 Bb 成功记
     * {@code 完成[标题]+&lt;awardCount&gt;次}；有任务完成且 recursions &gt; 0 时递归重拉
     * （默认 3，即最多 4 遍）。Bb 失败静默（不拉黑、不伪申报），只黑名单预检跳过。
     */
    private void orchardSecondListTasks(String taskSceneCode) {
        orchardSecondListTasks(taskSceneCode, 3);
    }

    private void orchardSecondListTasks(String taskSceneCode, int recursions) {
        try {
            String listRes = AntOrchardRpcCall.listTaskantorchard(taskSceneCode, "antorchard");
            JSONObject listTask = new JSONObject(listRes);
            if (!OrchardLog.success(listTask)) {
                return;
            }
            JSONArray taskList = listTask.optJSONArray("taskInfoList");
            if (taskList == null) {
                return;
            }
            boolean anyDone = false;
            for (int i = taskList.length() - 1; i >= 0; i--) {
                JSONObject taskInfo = taskList.optJSONObject(i);
                if (taskInfo == null) {
                    continue;
                }
                JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                if (taskBaseInfo == null) {
                    continue;
                }
                JSONObject bizInfo = new JSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                String taskName = bizInfo.optString("title", "");
                // 黑名单任务跳过（用户定：mod 黑名单保留；XR 的 zb 无此检查）。
                // 0.1944 C 类：首遍记 1 次，后几遍静默（已进 unsupported-tasks.json，信息不丢）。
                if (OrchardChouChouLeTaskList.getValue().contains(taskName)) {
                    if (logSkipOncePerRound("lotteryblacklist:" + taskName,
                            "抽抽乐第二清单[" + taskName + "]在黑名单里（过程）", false)) {
                        OrchardLog.task(taskSceneCode + "::" + taskName,
                                "抽抽乐第二清单[" + taskName + "]", Log.Bucket.SKIPPED, "在黑名单里");
                    } else {
                        Log.reportTask(taskSceneCode + "::" + taskName, Log.Bucket.SKIPPED);
                    }
                    continue;
                }
                JSONObject taskRights = taskInfo.optJSONObject("taskRights");
                int rightsTimes = taskRights != null ? taskRights.optInt("rightsTimes") : 0;
                int rightsTimesLimit = taskRights != null ? taskRights.optInt("rightsTimesLimit") : 0;
                int awardCount = taskRights != null ? taskRights.optInt("awardCount", 0) : 0;
                int remain = Math.max(rightsTimesLimit - rightsTimes, 1);
                for (int m = 0; m < remain; m++) {
                    if (!secondListTaskFinish(taskBaseInfo, bizInfo)) {
                        // XR 的 zb 失败静默（不拉黑、不伪申报），行为照旧；
                        // 但计数得有这一条，不然「任务全做不下来、抽奖没机会」
                        // 的一轮汇总里只剩一个抽奖跳过，看着像没活
                        if (m == 0) {
                            OrchardLog.task(taskSceneCode + "::" + taskName,
                                    "抽抽乐第二清单[" + taskName + "]", Log.Bucket.PENDING,
                                    "未完成，抽奖机会未确认");
                        }
                        break;
                    }
                    anyDone = true;
                    roundTasks++;
                    roundSuccess++;
                    // 同任务多遍/多次同键，框架只算一个任务（自有 round 计数会重复加，不当基准）
                    OrchardLog.task(taskSceneCode + "::" + taskName,
                            "抽抽乐第二清单[" + taskName + "]", Log.Bucket.SUCCESS,
                            "+" + awardCount + "次抽奖机会");
                }
            }
            if (anyDone && recursions > 0) {
                orchardSecondListTasks(taskSceneCode, recursions - 1);
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardSecondListTasks err:", t);
        }
    }

    /** 0.1918 P0-11：XR Ab [112] 的奖品显示名表（循环外只建一次）。只有
     * ANTIEP_OUTER_RIGHTS 有非空映射（'肥料'）；其余三项为 null，走 prizeName。
     * HashMap 允许 null 值，与 XR 的 `b[f] || prizeName` 同形。 */
    private static final java.util.Map<String, String> DRAW_PRIZE_NAMES = new java.util.HashMap<>();
    static {
        DRAW_PRIZE_NAMES.put("ANTIEP_OUTER_RIGHTS", "肥料");
        DRAW_PRIZE_NAMES.put("ANTIEP_PROP", null);
        DRAW_PRIZE_NAMES.put("RIGHTS_IS_POND", null);
        DRAW_PRIZE_NAMES.put("PROMOKERNEL", null);
    }

    /** 0.1918 P0-11：XR Ab 的 `b[f] || prizeName`——显示键。 */
    private static String drawPrizeKey(String prizeType, String prizeName) {
        String mapped = prizeType == null ? null : DRAW_PRIZE_NAMES.get(prizeType);
        return mapped != null ? mapped : prizeName;
    }

    /** 0.1918 P0-11：XR Ab 的 `Number(decideAwardCount)`。decideAwardCount
     * 可能是数字或数字字符串（类型未抓包证实，见 spec §6）；非数值记 0，不写 NaN。 */
    private static long drawAwardCount(JSONObject prizeVO) {
        try {
            Object v = prizeVO.opt("decideAwardCount");
            if (v instanceof Number) {
                return ((Number) v).longValue();
            }
            if (v instanceof String) {
                return Long.parseLong(((String) v).trim());
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 0.1918 P0-11：XR Ab 的 `drawAsset.blance || 0`。drawAsset 缺失按 0。 */
    private static int drawBlance(JSONObject jo) {
        JSONObject drawAsset = jo == null ? null : jo.optJSONObject("drawAsset");
        return drawAsset == null ? 0 : drawAsset.optInt("blance", 0);
    }

    /**
     * XR qa [108] 的 Ab 段：抽奖本体（0.1918 P0-11 按 Ab [112] 重写）。
     * drawSync（Z(sceneCode)+activityId）取 blance → 每批 min(10, blance)
     * 调 batchDrawantorchard 直至 blance 为 0，响应失败即停 → 每批聚合
     * drawResultList（XR 实显 `key*value` 汇总）并记抽奖行 →
     * ANTIEP_PROP / PROMOKERNEL 类奖品发抽中通知。
     * 不再单抽、不再为取 drawAsset 重调 enterDrawActivity、不再每抽 sleep。
     */
    private void orchardChouChouLeScene(String activityId, String drawScenename, String sceneCode) {
        try {
            // ① drawSync：XR 只判响应 falsy；mod 判空串/解析失败（不用 checkSuccess，见 spec §3）
            String syncRes = AntOrchardRpcCall.drawSyncantorchard(activityId, sceneCode);
            if (syncRes == null || syncRes.isEmpty()) {
                OrchardLog.task("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                        Log.Bucket.PENDING, "同步抽奖次数无响应，下轮再试");
                return;
            }
            JSONObject syncJo;
            try {
                syncJo = new JSONObject(syncRes);
            } catch (Throwable ignored) {
                OrchardLog.failRaw("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                        "抽抽乐同步次数", "drawSyncantorchard", "PARSE_FAILED",
                        "同步抽奖次数响应解析失败", syncRes,
                        "本轮停抽奖，下轮再试", false, "sceneCode=" + sceneCode);
                return;
            }
            // ② times = min(10, blance||0)
            int times = Math.min(10, drawBlance(syncJo));
            if (times <= 0) {
                OrchardLog.task("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                        Log.Bucket.SKIPPED, "本轮无抽奖机会");
                return;
            }
            // ③ 批量抽奖循环（XR 的 while(times>0)；30 批是 mod 安全上限，见 spec §4）
            int batches = 0;
            while (times > 0 && batches < 30) {
                batches++;
                String batchRes = AntOrchardRpcCall.batchDrawantorchard(sceneCode, activityId, times, userId);
                if (batchRes == null || batchRes.isEmpty()) {
                    if (batches == 1) {
                        OrchardLog.task("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                                Log.Bucket.PENDING, "批量抽奖无响应，本轮停，下轮再抽");
                    } else {
                        OrchardLog.runtime("农场抽抽乐[" + drawScenename
                                + "]批量抽奖无响应，本轮停（前面批次已完成，过程）");
                    }
                    return; // XR：batchDraw 响应 falsy 即停
                }
                JSONObject batchJo;
                try {
                    batchJo = new JSONObject(batchRes);
                } catch (Throwable ignored) {
                    if (batches == 1) {
                        OrchardLog.failRaw("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                                "抽抽乐批量抽奖", "batchDrawantorchard", "PARSE_FAILED",
                                "批量抽奖响应解析失败", batchRes,
                                "本轮停抽奖，下轮再抽", false, "sceneCode=" + sceneCode);
                    } else {
                        OrchardLog.runtime("农场抽抽乐[" + drawScenename
                                + "]批量抽奖响应解析失败，本轮停（前面批次已完成，过程）");
                    }
                    return; // 解析失败即停（XR：响应 falsy 即停的等价处理）
                }
                JSONArray drawResultList = batchJo.optJSONArray("drawResultList");
                if (drawResultList == null) {
                    if (batches == 1) {
                        OrchardLog.failRaw("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                                "抽抽乐批量抽奖", "batchDrawantorchard", "NO_RESULT_LIST",
                                "批量抽奖响应无结果列表", batchRes,
                                "本轮停抽奖，下轮再抽", false, "sceneCode=" + sceneCode);
                    } else {
                        OrchardLog.runtime("农场抽抽乐[" + drawScenename
                                + "]批量抽奖无结果列表，本轮停（前面批次已完成，过程）");
                    }
                    return; // 无结果列表即停（XR：for_of undefined 会抛；mod 停循环保本轮，见 spec §4）
                }
                // ③a 逐项聚合（每批新建聚合表；LinkedHashMap 保首次出现顺序，与 JS Object.entries 同形）
                java.util.Map<String, Long> agg = new java.util.LinkedHashMap<>();
                for (int i = 0; i < drawResultList.length(); i++) {
                    JSONObject item = drawResultList.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    JSONObject prizeVO = item.optJSONObject("prizeVO");
                    if (prizeVO == null) {
                        continue; // XR：prizeVO 缺失会抛；mod 跳过该项保本轮，见 spec §4
                    }
                    String prizeType = prizeVO.optString("prizeType", "");
                    String prizeName = prizeVO.optString("prizeName", "未知");
                    String key = drawPrizeKey(prizeType, prizeName);
                    long prev = agg.containsKey(key) ? agg.get(key) : 0;
                    agg.put(key, prev + drawAwardCount(prizeVO));
                    // ③b 抽中通知（XR：每中一次调一次；文本用显示键 g）
                    if ("ANTIEP_PROP".equals(prizeType) || "PROMOKERNEL".equals(prizeType)) {
                        NotificationUtil.notifyReward("农场抽抽乐🎰️抽中了[" + key + "]", "");
                    }
                }
                // ③c 汇总行（XR 实显 `key*value`，顿号 join）+ 本批日志
                StringBuilder summary = new StringBuilder();
                for (java.util.Map.Entry<String, Long> e : agg.entrySet()) {
                    if (summary.length() > 0) {
                        summary.append("、");
                    }
                    summary.append(e.getKey()).append("*").append(e.getValue());
                }
                // 循环合并计数：每批只进运行过程，段尾一行最终结果
                OrchardLog.runtime("农场抽抽乐[" + drawScenename + "]本批抽奖" + times
                        + "次[" + summary + "]（过程）");
                // ④ 从本批 batchDraw 响应重算 times
                times = Math.min(10, drawBlance(batchJo));
            }
            if (batches > 0) {
                OrchardLog.task("抽奖::" + sceneCode, "农场抽抽乐[" + drawScenename + "]",
                        Log.Bucket.SUCCESS, "抽奖" + batches + "批"
                                + (batches >= 30 && times > 0
                                ? "，已达30批上限，剩余机会下轮再抽" : "，机会已抽完"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardChouChouLeScene err:", t);
        }
    }

    /**
     * 检查农场是否已开启
     */
    private boolean checkOrchardOpen() {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            if (!OrchardLog.resultCodeOk(jo)) {
                OrchardLog.fail("农场首页", "农场首页查询", "农场首页查询",
                        "orchardIndex", jo, "本轮停农场，下轮再试", false, "阶段=checkOrchardOpen");
                return false;
            }

            if (!jo.optBoolean("userOpenOrchard")) {
                getEnableField().setValue(false);
                OrchardLog.task("农场首页", Log.Bucket.SKIPPED, "芭芭农场未开启，请先在支付宝里开启");
                return false;
            }
            // 0.1922 P0-15：Ia [80] 读本轮响应取 currentPlantScene + yebSceneStatus。
            orchardIndexRespThisRound = jo;

            // 处理七日礼包（无开关顺带动作，随农场任务 unit；弹窗选别的 unit 不领）
            if (jo.has("lotteryPlusInfo") && sideActionAllowed(orchardListTask)) {
                drawLotteryPlus(jo.getJSONObject("lotteryPlusInfo"));
            }

            //获取场景列表
            initPlantScene(jo);

            // 处理可用场景列表
            handleEnableScenes(jo);

            // 处理淘宝数据（果树状态）
            handleTaobaoData(jo.getString("taobaoData"));

            // 0.1882 P1-4：xa [69]——orchardIndex 里的 xlightAdActivity（TODO 时）
            // 调 adtask task.finish（ra 顺序第 3 步，在拉主清单之前）。
            // 无开关顺带动作，随活动肥料 unit；弹窗选别的 unit 不触发。
            if (sideActionAllowed(activityFertilizer)) {
                orchardAdTaskFinish(jo);
            }

            // 0.1953：金蛋（Da）与乐园（Ea）已移出 checkOrchardOpen，改到 run() 里主清单
            // 之后跑（XR ra [14] 顺序：za → Da → Ea；之前在清单之前跑是顺序倒置）。
            // 兜底保持老路（农场上车车），不改文字秀。
            // 0.1916 P0-9：回访奖励不在这里调——XR 的 jb 只在 za（主清单）内调，
            // 门控参数 signTaskInfo.currentSignItem 只能从清单响应取；见 orchardListTask()。

            // 0.1909：种子生命周期已移出 checkOrchardOpen，改到 run() 里任务清单跑完
            // 之后、施肥之前（XR oa [12] 的顺序；parity 审计 [12] 注 (b) 的顺序倒置已修）。
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "orchardIndex err:", t);
            return false;
        }
    }

    /**
     * xa [69]：其他肥料——orchardIndex 响应里的 xlightAdActivity，bizId 取其 bizId，
     * status 须为 TODO，title 取 schemaInfo.title（无则“其他肥料”）；调 adtask task.finish，
     * body {"bizId","extendInfo":{"multiStageRewardCount":"1"}}。成功记一行
     * （奖励克数取响应 extendInfo.rewardInfo.rewardAmount）。
     */
    private void orchardAdTaskFinish(JSONObject orchardIndexResp) {
        try {
            JSONObject ad = orchardIndexResp == null ? null : orchardIndexResp.optJSONObject("xlightAdActivity");
            if (ad == null) {
                return;
            }
            String bizId = ad.optString("bizId", "");
            if (bizId.isEmpty() || !"TODO".equals(ad.optString("status", ""))) {
                return;
            }
            String title = "";
            JSONObject schemaInfo = ad.optJSONObject("schemaInfo");
            if (schemaInfo != null) {
                title = schemaInfo.optString("title", "");
            }
            if (title.isEmpty()) {
                title = "其他肥料";
            }
            // 0.1885：活动肥料（其他肥料）也计入本轮汇总。
            roundTasks++;
            String resp = AntOrchardRpcCall.adtaskTaskFinish(bizId, "{\"multiStageRewardCount\":\"1\"}");
            // 0.1904 P0-4 / U-1：XR xa [69] 是 `if (resp) 记完成行`——有响应对象即
            // 成功，不读 success/code。旧 checkSuccess 更严，错误码响应会被误判失败。
            if (resp == null || resp.isEmpty()) {
                OrchardLog.task("农场广告::" + title, "农场广告[" + title + "]",
                        Log.Bucket.PENDING, "finish 无响应，下轮再试");
                return;
            }
            JSONObject respJo = new JSONObject(resp);
            int reward = 0;
            JSONObject extendInfo = respJo.optJSONObject("extendInfo");
            JSONObject rewardInfo = extendInfo == null ? null : extendInfo.optJSONObject("rewardInfo");
            if (rewardInfo != null) {
                reward = rewardInfo.optInt("rewardAmount", 0);
            }
            if (reward > 0) {
                // 克数取 finish 响应 rewardAmount：服务端确认的数才计收益
                OrchardLog.task("农场广告::" + title, "农场广告[" + title + "]",
                        Log.Bucket.SUCCESS, "+" + reward + "g");
                roundManure += reward;
                roundSuccess++;
                Log.addReward("肥料g", reward);
            } else {
                // 有响应但没带奖励克数：成功未确认，不计收益记待处理，原始回包走调试样本
                OrchardLog.sample("农场广告[" + title + "] finish", resp);
                OrchardLog.task("农场广告::" + title, "农场广告[" + title + "]",
                        Log.Bucket.PENDING, "finish 已触发但响应未带奖励克数，收益未确认不计");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardAdTaskFinish err:", t);
        }
    }

    /**
     * Fa [114]：懒加载清单——orchardLazyIndex 取 marketingPopupTask，走 U（b=false，
     * 即不内联 triggerTbTask；主清单 0.1887 起内联领奖，Fa 任务不在主清单里，
     * 故 Fa 仍不内联、自己 orchardLazyIndex 重拉核对）。
     * marketingPopupTaskList（CONTINUOUS_SIGN_START 等）Fa 不处理——Fa 只取单字段。
     * <p>Fa 任务不在主清单里：U 触发后立即把它从 pendingVerifyTasks /
     * 游戏待核对表摘出来，改由下面的 orchardLazyIndex 重拉核对。
     * <p>2026-12-18 补漏奖口子：入口原先只认 TODO，触发后隔 500 毫秒重拉一次，
     * 慢翻转的任务在它眼里永远是「下轮再定」，真翻成 FINISHED 反而在入口直接
     * 返回、不领奖。现在 FINISHED 先领奖（熔断不挡领奖），重拉见 FINISHED
     * 也真调 triggerTbTask——原先那处只记一行「✅+Ng」、根本没发领奖请求。
     * TODO 分发过熔断外壳（ZHTC0 就是这个入口）。
     */
    private void orchardLazyIndexTask() {
        try {
            String resp = AntOrchardRpcCall.orchardLazyIndex();
            if (resp == null || resp.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!OrchardLog.resultCodeOk(jo)) {
                return;
            }
            JSONObject task = jo.optJSONObject("marketingPopupTask");
            if (task == null) {
                return;
            }
            String taskStatus = task.optString("taskStatus", "");
            if (!"TODO".equals(taskStatus) && !"FINISHED".equals(taskStatus)) {
                return;
            }
            String taskId = task.optString("taskId", "");
            if (taskId.isEmpty()) {
                return;
            }
            JSONObject tdc = task.optJSONObject("taskDisplayConfig");
            String title = tdc == null ? "" : tdc.optString("title", "");
            if (title.isEmpty()) {
                title = taskId;
            }
            if ("FINISHED".equals(taskStatus)) {
                // 上轮触发、这轮才翻的（或手动做完的）：领奖排在熔断之前
                claimLazyIndexAward(task, title, taskId);
                return;
            }
            // 场景码缺省时按 XR 的 F() 默认 ORCHARD（Fa 任务可能不带 sceneCode）。
            if (task.optString("sceneCode", "").isEmpty()) {
                task.put("sceneCode", "ORCHARD");
            }
            // Fa 调 U(task, false)：b=false 即跳过内联 triggerTbTask。
            // 熔断外壳与主清单/Ca 共用（ZHTC0 内层恒 false，满 FUSE_LIMIT 轮当日停）
            Boolean dispatched = finishOrchardTaskFused(task, title, taskId);
            if (dispatched == null) {
                if (roundLoggedKeys.add("finalskip:" + taskId)) {
                    OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SKIPPED,
                            "当日熔断或还在游戏核对窗里，本轮不分发");
                } else {
                    Log.reportTask(taskId, Log.Bucket.SKIPPED);
                }
                return;
            }
            boolean ok = dispatched;
            // Fa 任务不在主清单里：摘出主清单的待核对集合，改由下面的重拉核对。
            pendingVerifyTasks.remove(taskId);
            pendingVerifyNoBlacklist.remove(taskId);
            pendingVerifyBlacklistEligible.remove(taskId);
            gameReportedThisRound.remove(taskId);
            removePendingGameReport(taskId);
            if (!ok) {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.PENDING,
                        "懒加载任务分发未完成，下轮再定");
                return;
            }
            TimeUtil.sleep(500);
            String resp2 = AntOrchardRpcCall.orchardLazyIndex();
            if (resp2 == null || resp2.isEmpty()) {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.PENDING,
                        "懒加载任务已触发，重拉核对无响应，下轮再定");
                return;
            }
            JSONObject jo2 = new JSONObject(resp2);
            JSONObject task2 = jo2.optJSONObject("marketingPopupTask");
            if (task2 != null && "FINISHED".equals(task2.optString("taskStatus", ""))) {
                claimLazyIndexAward(task2, title, taskId);
            } else {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.PENDING,
                        "懒加载任务已触发、还没翻完成，下轮重拉再定");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardLazyIndexTask err:", t);
        }
    }

    /**
     * Fa 领奖：triggerTbTask（与主清单同一接口、同一组参数，任务对象同族）。
     * <p>不套 claimTaskAwardInline：那处领不到会按主清单探针收口拉黑，Fa 任务
     * 不在主清单里，探针恒「不在列表」，会把领奖失败误判成拉黑理由。领奖不熔断、
     * 不拉黑，领不到记一行带服务端原因，下轮 FINISHED 还在就再领。
     * <p>未装机实证：marketingPopupTask 的 triggerTbTask 还没有一条真实成功包
     * （之前压根没发过），首轮装机看这行日志定。
     */
    private void claimLazyIndexAward(JSONObject task, String title, String taskId) {
        try {
            int awardCount = task.has("confAwardCount")
                    ? task.optInt("confAwardCount", 0) : task.optInt("awardCount", 0);
            roundTasks++;
            String resp = AntOrchardRpcCall.triggerTbTask(taskId, task.optString("taskPlantType", ""));
            JSONObject jo = resp == null || resp.isEmpty() ? null : new JSONObject(resp);
            if (jo != null && OrchardLog.resultCodeOk(jo)) {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SUCCESS,
                        "+" + awardCount + "g（克数取任务面额，领奖响应已确认成功）");
                roundManure += awardCount;
                roundSuccess++;
                Log.addReward("肥料g", awardCount);
                Status.flagToday("orchard::tbAward::" + taskId, userId);
                // 上面已经报过成功和收益了：任务同键不双计，收益是累加的，
                // 再报一遍肥料就翻倍（原来这里就重复了一份）
            } else if (jo == null) {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.PENDING,
                        "懒加载任务已完成、领奖无响应，下轮再领");
            } else {
                OrchardLog.fail(taskId, "[" + title + "]领奖", "懒加载任务领奖",
                        "triggerTbTask", jo, "本轮停领奖，下轮再领", false,
                        "taskId=" + taskId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "claimLazyIndexAward err:", t);
        }
    }

    /**
     * Ga [79]：快递/配送入口——orchardIndexDelivery 取 indexDeliveryList，
     * deliveryBenefitInfo.awardCount > 0 → kb（finishTaskGaHa）；成功记
     * 「完成[btnText]+Ng」。inTeam=true 是 XR 写死的（午夜抓包泰君 inTeam=true）；
     * 若本号未入队，响应里无可做项，自然空转。
     */
    private void orchardIndexDeliveryTask() {
        try {
            String resp = AntOrchardRpcCall.orchardIndexDelivery();
            if (resp == null || resp.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!OrchardLog.resultCodeOk(jo)) {
                return;
            }
            JSONArray list = jo.optJSONArray("indexDeliveryList");
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                JSONObject benefit = item.optJSONObject("deliveryBenefitInfo");
                if (benefit == null) {
                    continue;
                }
                int awardCount = benefit.optInt("awardCount", 0);
                if (awardCount <= 0) {
                    continue;
                }
                String sceneCode = benefit.optString("iepSceneCode", "");
                String taskId = benefit.optString("iepTaskId", "");
                if (sceneCode.isEmpty() || taskId.isEmpty()) {
                    continue;
                }
                String btnText = "";
                JSONObject displayInfo = item.optJSONObject("deliveryDisplayInfo");
                if (displayInfo != null) {
                    btnText = displayInfo.optString("btnText", "");
                }
                if (btnText.isEmpty()) {
                    // 0.1885：无显示名时标明（不要只打 taskId，页面上对不上名）。
                    // 抓包核实：Ga 响应里除 btnText 外无其他可用名字段
                    //（benefitText 是「得${awardCount}肥」模板，deliveryId/contentId 是 id）。
                    btnText = taskId + "（btnText为空）";
                }
                // 0.1885：Ga 派送任务也计入本轮汇总（原先只计主清单/Fa，19:29 轮
                // 12 个浏览完成都没进汇总）。尝试即计任务，成功计成功。
                roundTasks++;
                String via = finishTaskGaHa(sceneCode, btnText, taskId);
                if (via != null) {
                    // finish 有响应不等于领奖确认（无领奖步、面额取清单）：记待处理不计收益
                    OrchardLog.task(taskId, "[" + btnText + "]", Log.Bucket.PENDING,
                            "已触发 finish，领奖未确认（任务面额" + awardCount
                                    + "g，未确认不计收益）");
                } else {
                    OrchardLog.task(taskId, "[" + btnText + "]", Log.Bucket.PENDING,
                            "finish 无响应，下轮再试");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardIndexDeliveryTask err:", t);
        }
    }

    /**
     * Ha [113]：信息流——indexFeeds(pageNum) 取 feedsInfoList，逐条取
     * itemOutExtMap.orchardBenefitInfo（可能是 JSON 字符串）里的 iepSceneCode /
     * iepTaskId，manureInfo.manureAmount > 0 → kb（finishTaskGaHa）；
     * 成功记「完成[gameName]+Ng」。有成功则睡 2 秒后同页递归，深度自 8 起。
     */
    private void orchardIndexFeedsTask() {
        orchardIndexFeedsTask(1, INDEX_FEEDS_MAX_DEPTH);
    }

    private void orchardIndexFeedsTask(int pageNum, int depthLeft) {
        if (depthLeft <= 0) {
            return;
        }
        try {
            String resp = AntOrchardRpcCall.indexFeeds(pageNum);
            if (resp == null || resp.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!OrchardLog.resultCodeOk(jo)) {
                return;
            }
            JSONArray list = jo.optJSONArray("feedsInfoList");
            if (list == null) {
                return;
            }
            boolean anySuccess = false;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                JSONObject extMap = item.optJSONObject("itemOutExtMap");
                JSONObject benefit = null;
                if (extMap != null) {
                    benefit = extMap.optJSONObject("orchardBenefitInfo");
                    if (benefit == null) {
                        // orchardBenefitInfo 可能是 JSON 字符串
                        String benefitStr = extMap.optString("orchardBenefitInfo", "");
                        if (!benefitStr.isEmpty()) {
                            try {
                                benefit = new JSONObject(benefitStr);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
                if (benefit == null) {
                    continue;
                }
                String sceneCode = benefit.optString("iepSceneCode", "");
                String taskId = benefit.optString("iepTaskId", "");
                if (sceneCode.isEmpty() || taskId.isEmpty()) {
                    continue;
                }
                JSONObject manureInfo = item.optJSONObject("manureInfo");
                int manureAmount = manureInfo == null ? 0 : manureInfo.optInt("manureAmount", 0);
                if (manureAmount <= 0) {
                    continue;
                }
                // 0.1885：显示名在嵌套的 gameItem.gameName 里（顶层 gameName 恒为空，
                // 午夜抓包核实：XXYX_BROWSE_TASK_2→"玩60秒小小英雄" 等均在 gameItem 内）。
                String gameName = item.optString("gameName", "");
                if (gameName.isEmpty()) {
                    JSONObject gameItem = item.optJSONObject("gameItem");
                    if (gameItem != null) {
                        gameName = gameItem.optString("gameName", "");
                    }
                }
                if (gameName.isEmpty()) {
                    gameName = taskId + "（无显示名）";
                }
                // 0.1885：Ha 信息流任务也计入本轮汇总（同 Ga）。
                roundTasks++;
                String via = finishTaskGaHa(sceneCode, gameName, taskId);
                if (via != null) {
                    // 同 Ga：finish 有响应不等于领奖确认，面额未确认不计收益；
                    // anySuccess 只管递归重拉的行为，照旧置真
                    anySuccess = true;
                    OrchardLog.task(taskId, "[" + gameName + "]", Log.Bucket.PENDING,
                            "已触发 finish，领奖未确认（任务面额" + manureAmount
                                    + "g，未确认不计收益）");
                } else {
                    OrchardLog.task(taskId, "[" + gameName + "]", Log.Bucket.PENDING,
                            "finish 无响应，下轮再试");
                }
            }
            if (anySuccess) {
                // XR：睡 2×interval 再同页递归；mod 无 interval 字段，取 2000 ms。
                TimeUtil.sleep(2000);
                orchardIndexFeedsTask(pageNum, depthLeft - 1);
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardIndexFeedsTask err:", t);
        }
    }

    /**
     * Ga/Ha 专用 kb（0.1882 P2-4）：直调 finishTask，成功返回 "finishTask"，失败返回 null。
     * 不入 pendingVerifyTasks（Ga/Ha 任务不在主清单里，列表核对会误认完成）、
     * 失败不拉黑（XR 的 Ga/Ha 没有黑名单；下轮再试）。
     * <p>0.1904 P0-4 / U-1：XR kb [63] 返 {@code !!resp}——requestString 有响应
     * 对象即成功，错误码响应也是 truthy 对象（02:00 主应用抓包：1313 条 rpc
     * 0 空响应；ob.F hook 录的是方法返回值）。旧 checkSuccess 更严，
     * 错误码响应会被误判失败。无响应（null/空串）才失败。
     */
    private static String finishTaskGaHa(String sceneCode, String taskTitle, String taskId) {
        try {
            String resp = AntOrchardRpcCall.finishTask(sceneCode, taskId);
            if (resp != null && !resp.isEmpty()) {
                return "finishTask";
            }
            OrchardLog.runtime("[" + taskTitle + "] finishTask 无响应（过程，最终行由调用方出）");
        } catch (Throwable t) {
            Log.err(TAG, "finishTaskGaHa err:", t);
        }
        return null;
    }

    //乐园限定活动
    /** 乐园当日锁存键（XR Ea 的 TaskRecord 'queryOptionalPlay'，见 spec-0.1915 §1.2）。 */
    private static final String FLAG_QUERY_OPTIONAL_PLAY = "orchard::queryOptionalPlay";

    /**
     * 乐园这一趟报过任何任务没有（queryOptionalPlay 开头清）。收尾靠它判断要不要
     * 补一句跳过：金蛋和乐园同在一个配置项里，拿 currentScopeEmpty() 判会被
     * 金蛋的上报骗过去，乐园这边就又成了查无此人。
     */
    private boolean playAnyReported;
    /** 乐园这一趟没任务可报的原因（活动/任务清单没下发这类）；有任务上报时不用它。 */
    private String playEmptyReason;
    /** 本遍已经领完奖（RECEIVED）的乐园任务数；全是这种时收尾拿它写跳过原因。 */
    private int playReceivedCount;

    /** 乐园任务的去重键：标题优先（黑名单、熔断、同轮已报都按标题认），空了才退任务 id。 */
    private static String playTaskKey(JSONObject task, String title) {
        return "乐园任务::" + (title == null || title.isEmpty() ? task.optString("taskId") : title);
    }

    /** 乐园任务上报的统一入口：报了就记下这一趟不空，收尾不再塞假跳过。 */
    private void reportPlayTask(String key, Log.Bucket bucket) {
        playAnyReported = true;
        Log.reportTask(key, bucket);
    }

    /**
     * 0.1915 P0-8：照 XR Ea [78]——整轮门控 hasToday + endTime 锁存；每轮最多 4 遍
     * （arg 3→0），有进展且 arg>0 才递归，无 sleep；TODO 先走 V（悬浮球 1 次 +
     * 游戏上报），V 真立即领奖、V 假直接跳过（无 finishTask 回落）；FINISHED
     * 直接领奖（全任务对象展开体）；其余状态跳过。
     */
    private void queryOptionalPlay() {
        playAnyReported = false;
        playEmptyReason = null;
        playReceivedCount = 0;
        try {
            int passes = 0;
            boolean anyProgressed = false;
            for (int arg = 3; ; arg--) {
                if (limitFlagToday(FLAG_QUERY_OPTIONAL_PLAY)) {
                    // 这个当日门只有活动 endTime 已过那一处会关（活动结束锁存，非已完成标记，强制不绕），原因写死没错
                    if (!playAnyReported) {
                        Log.taskSkipped("农场乐园限定", "活动已经结束了，今天不再查询");
                    }
                    return;
                }
                boolean progressed = queryOptionalPlayPass(arg);
                passes++;
                if (progressed) {
                    anyProgressed = true;
                }
                if (!progressed || arg <= 0) {
                    break;
                }
            }
            // 0.1944：多遍合 1 行（原每遍 1 行「第N遍#任务M#进展有/无」；任务数 -1（从未取到列表）时按 0 显示）。
            OrchardLog.runtime("农场乐园本轮共" + passes + "遍，任务"
                    + Math.max(0, lastOrchardGameTaskCount) + "个，进展"
                    + (anyProgressed ? "有" : "无") + "（过程汇总）");
            if (!playAnyReported) {
                // 跑了几遍却一条任务都没报：不是计数没接，是真没活——
                // 原因按这一趟实际看到的写，别留「未上报」让人猜
                Log.taskSkipped("农场乐园限定", playEmptyReason != null ? playEmptyReason
                        : playReceivedCount > 0
                                ? "下发的任务都已经领完奖了（" + playReceivedCount + "个）"
                                : "本轮没活可做（下发的任务都不在待做或待领奖状态，或缺任务信息）");
            }
        } catch (Throwable th) {
            Log.err(TAG, "queryOptionalPlay err:", th);
            if (!playAnyReported) {
                reportException("农场乐园限定", th);
            } else if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
    }

    /** Ea [78] 的一遍：查询 → endTime 检查 → 逐项分发；返回本遍有无领奖进展。 */
    private boolean queryOptionalPlayPass(int arg) {
        JSONObject jo;
        try {
            jo = new JSONObject(AntOrchardRpcCall.queryOptionalPlay());
        } catch (Throwable t) {
            // 查询本身失败是失败、不是跳过；打断轮次的除外，那记中断
            playAnyReported = true;
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                Log.taskResult("乐园查询", false, "查乐园任务时请求或解析失败，下轮再试");
            }
            return false;
        }
        if (!OrchardLog.success(jo)) {
            playAnyReported = true;
            OrchardLog.fail("乐园查询", "农场乐园查询", "乐园查询", "queryOptionalPlay",
                    jo, "本轮停乐园，下轮再试", false, "阶段=queryOptionalPlayPass");
            return false;
        }
        JSONObject playInfo = jo.optJSONObject("taskTriggerPlayInfo");
        if (playInfo == null) {
            playEmptyReason = "服务端本轮没下发乐园活动";
            return false;
        }
        // Ea off 91–147：endTime < now 则 save 后返回。缺失（-1）时照常继续
        // （undefined < now 为假）；endTime == 0 时 0 < now 为真，锁存返回（与 XR 同形）。
        long endTime = playInfo.optLong("endTime", -1);
        if (endTime != -1 && endTime < System.currentTimeMillis()) {
            Status.flagToday(FLAG_QUERY_OPTIONAL_PLAY, userId);
            playAnyReported = true;
            OrchardLog.task("农场乐园限定", Log.Bucket.SKIPPED,
                    "活动已结束（endTime 已过），今日不再查询");
            // 0.1944：活动已结束，任务数归 0（轮末汇总不再用旧数）。
            lastOrchardGameTaskCount = 0;
            return false;
        }
        JSONArray taskList = playInfo.optJSONArray("taskList");
        if (taskList == null || taskList.length() == 0) {
            playEmptyReason = "活动还在，但服务端本轮没下发乐园任务";
            if (taskList == null) {
                return false;
            }
        }
        // 首遍打一行查询摘要（endTime 单位核对用，见 spec-0.1915 §6；只在 arg==3 时打）。
        // 0.1944：任务数不变时省（只在变化时打，endTime 同日不变）。
        if (arg == 3 && taskList.length() != lastOrchardGameTaskCount) {
            OrchardLog.runtime("农场乐园查询成功，任务" + taskList.length() + "个（过程）");
        }
        // 0.1944：记下本遍任务数（供下轮查询行去重与轮末汇总用）。
        lastOrchardGameTaskCount = taskList.length();
        // 已领完的按本遍数：上一遍刚领成的这一遍会变 RECEIVED，
        // 但那条已经报过成功，收尾的跳过根本不会触发，不怕它把成功顶掉
        playReceivedCount = 0;
        boolean progressed = false;
        for (int j = 0; j < taskList.length(); j++) {
            JSONObject task = taskList.optJSONObject(j);
            if (task == null) {
                continue;
            }
            JSONObject bizInfo = task.optJSONObject("bizInfo");
            if (bizInfo == null) {
                continue;
            }
            String title = bizInfo.optString("title");
            String taskStatus = task.optString("taskStatus");
            // FINISHED：直接领奖（领奖在黑名单检查之前——黑名单只拦“尝试完成”，不拦领奖）。
            if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                if (claimOptionalPlayAward(task)) {
                    progressed = true;
                }
                continue;
            }
            if (!TaskStatus.TODO.name().equals(taskStatus)) {
                // 已领完的不逐个报（报跳过会把本轮刚领成的成功同键顶掉），只数个数
                if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                    playReceivedCount++;
                }
                continue;
            }
            String playKey = playTaskKey(task, title);
            // 黑名单任务跳过（只拦截待完成任务的尝试；黑名单机制本身不动）。
            // 0.1944：按「首次记 + 变化记 + 汇总数」约定，首遍记 1 次，后几遍静默。
            if (AntOrchardTaskList.getValue().contains(title)) {
                playAnyReported = true;
                if (logSkipOncePerRound("blacklist:" + title,
                        "[" + title + "]黑名单任务，不做（过程）", false)) {
                    OrchardLog.task(playKey, "[" + title + "]", Log.Bucket.SKIPPED, "黑名单任务，不做");
                } else {
                    Log.reportTask(playKey, Log.Bucket.SKIPPED);
                }
                continue;
            }
            // 交易/支付/充值类一律不做（mod 安全底线；XR Ea 内无此检查，有意保留）。
            String taskType = task.optString("taskType");
            String sceneCode = task.optString("sceneCode");
            String groupId = task.optString("groupId");
            if (TaskAlternative.isTransactionTask(taskType)
                    || TaskAlternative.isTransactionTask(groupId)
                    || TaskAlternative.isTransactionTask(sceneCode)) {
                MessageUtil.MarkTaskBlackListPermanent("AntOrchard", "AntOrchardTaskList",
                        "农场乐园限定任务", title, taskType, groupId);
                playAnyReported = true;
                OrchardLog.task(playKey, "[" + title + "]", Log.Bucket.SKIPPED,
                        "交易/履约类不申报，已永久拉黑");
                continue;
            }
            // TODO：先走 V；V 真 → 同遍立即领奖（Ea off 222–259）；V 假 → 直接跳过本项，
            // 无 finishTask 回落（Ea off 240–243）。
            // 0.1962：厂商上报成功即算进展，触发下遍重查列表领奖。服务端任务状态
            // 更新有滞后，同遍用旧任务对象领奖会报“任务未完成”或空响应（花园世界
            // 10:55 轮上报后空响应、progressed 假，领奖拖到下一轮）；置 progressed
            // 保下遍重查用新状态领奖，不必等下一轮。
            String playFailKey = "farmPlayFail:" + title;
            if (Status.getIntFlagToday(playFailKey) >= FUSE_LIMIT) {
                playAnyReported = true;
                if (logSkipOncePerRound("playcircuit:" + title,
                        "[" + title + "]今日已失败" + FUSE_LIMIT + "轮，当日跳过（过程）", false)) {
                    OrchardLog.task(playKey, "[" + title + "]", Log.Bucket.SKIPPED,
                            "今日已失败" + FUSE_LIMIT + "轮，当日熔断跳过（领奖不受影响）");
                } else {
                    Log.reportTask(playKey, Log.Bucket.SKIPPED);
                }
                continue;
            }
            // 2026-12-18：同轮已上报成功的后几遍不再重报——后几遍的用处是重查
            // 列表领奖（FINISHED 在上面已领），隔几秒再报一次厂商没有意义，
            // 招募英雄原先就是这样一轮报四遍
            if (playReportedThisRound.contains(title)) {
                // 上一遍报过厂商、也报过计数（领成成功/没领成待处理），这里不重报
                continue;
            }
            if (tryOptionalPlayVendor(task, bizInfo, title)) {
                progressed = true;
                playReportedThisRound.add(title);
                if (!claimOptionalPlayAward(task)) {
                    // TODO 态领不到 = 上报没翻转的代理信号；FINISHED 领奖在上面、
                    // 不进熔断，手动玩完照样领得到
                    countFuseOncePerRound(playFailKey);
                }
            } else {
                countFuseOncePerRound(playFailKey);
                // 悬浮球和厂商上报都没成：记待处理，下轮再试，攒满 FUSE_LIMIT 轮熔断后改记跳过
                playAnyReported = true;
                OrchardLog.task(playKey, "[" + title + "]", Log.Bucket.PENDING,
                        "悬浮球和厂商上报都没完成，下轮再试");
            }
        }
        // 0.1944：遍数行移出（多遍合 1 行，见 queryOptionalPlay 轮末汇总）。
        return progressed;
    }

    /**
     * Ea [78] off 259–451 领奖段：全任务对象展开体；响应 truthy（非空可解析）
     * 即记进展；日志克数取任务对象自身的 awardCount（不是响应 incAwardCount）。
     * 响应非空但 checkSuccess 失败时不记假成功行，只记异常行，仍算进展
     * （XR 只看响应 truthy；下遍重查列表定论，见 spec-0.1915 §4）。
     */
    private boolean claimOptionalPlayAward(JSONObject task) {
        JSONObject bizInfo = task.optJSONObject("bizInfo");
        String title = bizInfo == null ? "" : bizInfo.optString("title");
        String desc = bizInfo == null ? "" : bizInfo.optString("desc");
        int awardCount = task.optInt("awardCount");
        String playKey = playTaskKey(task, title);
        try {
            String resp = AntOrchardRpcCall.receiveOptionalPlayAward(task);
            if (resp == null || resp.isEmpty()) {
                playAnyReported = true;
                OrchardLog.task(playKey, "[" + title + "]", Log.Bucket.PENDING,
                        "领奖无响应，下遍重查再定");
                return false;
            }
            JSONObject joReceived = new JSONObject(resp);
            if (!OrchardLog.success(joReceived)) {
                // 0.1953：领奖响应异常改首遍记（每轮每任务只记一次，治 84 次刷屏），
                // 并带服务端码/描述，下次失败直接看得到根因线索；判定不动（仍不算成功）。
                // 没领成先记待处理：下遍重查领成了同键覆盖成成功；原始返回只进诊断样本
                OrchardLog.sample("农场乐园[" + title + "]领奖", resp);
                playAnyReported = true;
                if (logSkipOncePerRound("claimfail:" + title,
                        "农场乐园[" + title + "]领奖未确认，下遍重查（过程）", false)) {
                    OrchardLog.task(playKey, "[" + title + "]", Log.Bucket.PENDING,
                            "领奖未确认（" + MessageUtil.readableReason(joReceived)
                                    + "），下遍重查再定");
                } else {
                    Log.reportTask(playKey, Log.Bucket.PENDING);
                }
                return false;
            }
            playAnyReported = true;
            OrchardLog.task(playKey, "[" + title + (desc.isEmpty() ? "" : "-" + desc) + "]",
                    Log.Bucket.SUCCESS, awardCount > 0
                            ? "+" + awardCount + "g（克数取任务面额，领奖响应已确认成功）"
                            : "领奖响应已确认成功");
            // 服务端确认了领奖才计收益，克数和日志行一个来源（任务对象自身的 awardCount）；
            // 同一任务领成后就变 RECEIVED，后几遍不会再进领奖，不会重复加
            Log.addReward("肥料g", awardCount);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "claimOptionalPlayAward err:", t);
            playAnyReported = true;
            reportException(playKey, t);
            return false;
        }
    }

    /**
     * Ea 的 V [62]（type 置 nongchangleyuan，照 Ea off 222–239）：悬浮球 1 次，
     * 再游戏上报。任一真即真；都假即假——假时调用方直接跳过本项，不再回落。
     * （旧 attemptOptionalPlayTask 的 finishTask 后备随本版删掉。）
     */
    private boolean tryOptionalPlayVendor(JSONObject task, JSONObject bizInfo, String title) {
        String targetUrl = bizInfo.optString("targetUrl", "");
        if (targetUrl.isEmpty()) {
            targetUrl = task.optString("targetUrl", "");
        }
        if (targetUrl.isEmpty()) {
            return false;
        }
        if (floatingBall(targetUrl, 1, title)) {
            OrchardLog.runtime("农场乐园悬浮球[" + title + "]已完成，结果以任务列表为准（过程）");
            return true;
        }
        JSONObject vTdc = new JSONObject();
        try {
            vTdc.put("type", "nongchangleyuan");
        } catch (Throwable ignored) {
        }
        MiniGameReporter.Result gr = reportGameByType(vTdc, targetUrl, title, ModelGroup.ORCHARD.getCode());
        if (gr != null && gr.ok) {
            OrchardLog.runtime("农场乐园厂商上报[" + title + "]进度" + gr.done + "/" + gr.need + "，结果以任务列表为准（过程）");
            // 0.1938：不支持的任务清单——上报成功即完成，轮末从清单里摘掉。
            UnsupportedTaskCollector.markDone(UnsupportedTaskCollector.keyForGame(appIdFromUrl(targetUrl)));
            return true;
        }
        return false;
    }

    /** 丰收礼包探针：重拉 {@code orchardIndex}，读 {@code spreadManureActivity.spreadManureStage.status}。 */
    private TaskAttemptPolicy.ProbeResult probeSpreadManureStageStatus() {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            if (!OrchardLog.resultCodeOk(jo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject activity = jo.optJSONObject("spreadManureActivity");
            JSONObject stage = activity == null ? null : activity.optJSONObject("spreadManureStage");
            if (stage == null) {
                return TaskAttemptPolicy.ProbeResult.GONE;
            }
            // 仍为 FINISHED = 未领到；离开 FINISHED = 已领
            return "FINISHED".equals(stage.optString("status"))
                    ? TaskAttemptPolicy.ProbeResult.FINISHED : TaskAttemptPolicy.ProbeResult.RECEIVED;
        } catch (Throwable t) {
            Log.err(TAG, "probeSpreadManureStageStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /** 肥料任务领奖探针：重拉 {@code orchardListTask}，按 taskId 找该任务状态。 */
    private TaskAttemptPolicy.ProbeResult probeOrchardTaskAwardStatus(String taskId) {
        return TaskAttemptPolicy.probeByList(TAG, AntOrchardRpcCall::orchardListTask, "taskList",
                jo -> OrchardLog.resultCodeOk(jo),
                task -> taskId.equals(task.optString("taskId")) ? task.optString("taskStatus") : null);
    }

    /** 限时挑战广告子任务完成上报：{@code com.alipay.antiep.finishTask}。 */
    private Outcome attemptLimitedTimeVisit(String sceneCode, String childTaskId) {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.finishTask(sceneCode, childTaskId));
            if (OrchardLog.success(jo)) {
                OrchardLog.runtime("农场限时挑战广告子任务 finish 已确认（过程，最终行由限时挑战定论）");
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
            Log.err(TAG, "attemptLimitedTimeVisit err:", t);
        }
        return Outcome.RETRY;
    }

    /** 限时挑战子任务探针：重拉 {@code orchardSyncIndex}，按 taskId 找该子任务状态。 */
    private TaskAttemptPolicy.ProbeResult probeLimitedTimeChildStatus(String childTaskId) {
        try {
            JSONObject root = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
            if (!OrchardLog.resultCodeOk(root)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject challenge = root.optJSONObject("limitedTimeChallenge");
            JSONArray taskArray = challenge == null ? null : challenge.optJSONArray("limitedTimeChallengeTasks");
            if (taskArray == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < taskArray.length(); i++) {
                JSONObject roundTask = taskArray.optJSONObject(i);
                JSONArray childTasks = roundTask == null ? null : roundTask.optJSONArray("childTaskList");
                for (int j = 0; childTasks != null && j < childTasks.length(); j++) {
                    JSONObject child = childTasks.optJSONObject(j);
                    if (child == null || !childTaskId.equals(child.optString("taskId"))) {
                        continue;
                    }
                    String status = child.optString("taskStatus");
                    if ("FINISHED".equals(status)) {
                        return TaskAttemptPolicy.ProbeResult.FINISHED;
                    }
                    if ("RECEIVED".equals(status)) {
                        return TaskAttemptPolicy.ProbeResult.RECEIVED;
                    }
                    return TaskAttemptPolicy.ProbeResult.TODO;
                }
            }
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable t) {
            Log.err(TAG, "probeLimitedTimeChildStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /**
     * XR Bb [110]：第二清单单任务执行（0.1903 P0-3），返是否成功。
     * <p>FINISHED → 当场领奖；TODO 按序：CALL_APP_OUT_TASK → handleTask，
     * 成功 → 领奖；V（title=desc，type 置 nongchangleyuan；悬浮球 1 次 + 游戏上报），
     * 成功 → 领奖；游戏类（taskType 含 CHOUCHOULE_GAME_ / CCL_GAME_ZH_
     * 且不含 _数字+s/min）跳过；其余调 finishTaskantorchard（Bb 体，XR 只有这一腿），
     * 成功 → 领奖。任何成功路径都当场领奖（旧实现靠 doublecheck 下一遍补领，已删）；
     * 失败静默（不拉黑、不进统一策略、不伪申报）。
     * <p>引号转义：XR 的 Bb 拼字符串体故手动转义 taskType 的双引号；mod 全程 JSONObject
     * 拼体，org.json 自动转义，效果等价，不单做。
     */
    private boolean secondListTaskFinish(JSONObject taskBaseInfo, JSONObject bizInfo) {
        try {
            String taskStatus = taskBaseInfo == null ? "" : taskBaseInfo.optString("taskStatus", "");
            String taskType = taskBaseInfo == null ? "" : taskBaseInfo.optString("taskType", "");
            String taskSceneCode = taskBaseInfo == null ? "" : taskBaseInfo.optString("sceneCode", "");
            String taskName = bizInfo == null ? "" : bizInfo.optString("title", "");
            if ("FINISHED".equals(taskStatus)) {
                return claimSecondListTask(taskSceneCode, taskType, taskName);
            }
            if (!"TODO".equals(taskStatus)) {
                return false;
            }
            String taskProdPlayType = taskBaseInfo.optString("taskProdPlayType", "");
            String targetUrl = bizInfo == null ? "" : bizInfo.optString("targetUrl", "");
            if (targetUrl.isEmpty() && bizInfo != null) {
                targetUrl = bizInfo.optString("taskJumpUrl", "");
            }
            // Bb：CALL_APP_OUT_TASK → handleTask(targetUrl || taskJumpUrl)。
            if ("CALL_APP_OUT_TASK".equals(taskProdPlayType) && !targetUrl.isEmpty()) {
                JSONObject task = new JSONObject();
                task.put("taskDisplayConfig", bizInfo == null ? new JSONObject() : bizInfo);
                HandleTaskCall.Result browse = HandleTaskCall.completeBrowseTask(task);
                if (browse.success) {
                    // 0.1944：抽抽乐每任务 3 行并 1 行——内层完成行降级，只留调用方「🎖️完成[标题]+N次」。
                    OrchardLog.runtime("抽抽乐第二清单[" + taskName + "] handleTask 回告成功，领奖（过程）");
                    return claimSecondListTask(taskSceneCode, taskType, taskName);
                }
                // handleTask 失败 → Bb 落到 V（不直接返回）。
            }
            // Bb：V（title=desc，type 置 nongchangleyuan；悬浮球 1 次 + 游戏上报）。
            if (!targetUrl.isEmpty()) {
                String title = bizInfo == null ? taskName : bizInfo.optString("desc", taskName);
                if (title.isEmpty()) {
                    title = taskName;
                }
                if (floatingBall(targetUrl, 1, title)) {
                    // 0.1944：抽抽乐每任务 3 行并 1 行——内层完成行降级，只留调用方「🎖️完成[标题]+N次」。
                    OrchardLog.runtime("抽抽乐第二清单[" + taskName + "]悬浮球完成，领奖（过程）");
                    return claimSecondListTask(taskSceneCode, taskType, taskName);
                }
                // 0.1890：金豆进度任务不走游戏上报（没有厂商上报通道，查表白白浪费一次）。
                if (!isGoldenBeanChouChouLe(taskType, targetUrl)) {
                    JSONObject vTdc = new JSONObject();
                    try {
                        vTdc.put("type", "nongchangleyuan");
                    } catch (Throwable ignored) {
                    }
                    MiniGameReporter.Result gr = reportGameByType(vTdc, targetUrl, title, ModelGroup.ORCHARD.getCode());
                    if (gr != null && gr.ok) {
                        // 0.1944：抽抽乐每任务 3 行并 1 行——内层完成行降级，只留调用方「🎖️完成[标题]+N次」。
                        OrchardLog.runtime("抽抽乐第二清单[" + taskName + "]厂商进度已上报" + gr.done + "/" + gr.need + "，领奖（过程）");
                        // 0.1938：不支持的任务清单——上报成功即完成，轮末从清单里摘掉。
                        UnsupportedTaskCollector.markDone(UnsupportedTaskCollector.keyForGame(appIdFromUrl(targetUrl)));
                        return claimSecondListTask(taskSceneCode, taskType, taskName);
                    }
                }
            }
            // Bb：游戏类跳过 finish（只由 V 做，V 已失败则本轮不再试）。
            // ZJD5000（金豆进度任务）正落在此处：含 CHOUCHOULE_GAME_ 且无 _数字+s/min 后缀。
            // 2026-12-18：CCL 判定去月份。写死 2611 时 12 月的
            // 2612CCL_GAME_ZH_XWDSH（玩向往的生活合成30次，XR 也做不了）漏过
            // 跳过判定、落到 finish 每轮吃 400000040；XR 现行轮次不调它（12-12~14
            // 间改过判定，之后 24 份清单零 finish，明文 sealed 抓不到）。
            // 36 份清单回放：CCL_GAME_ZH_ 只多挡 XWDSH，10 种能做的任务零误伤；
            // 换 2612 字面量最差（11 月的四种又会漏）。用户 12-18 批准去月份写法。
            if ((taskType.contains("CHOUCHOULE_GAME_") || taskType.contains("CCL_GAME_ZH_"))
                    && !GAME_DURATION_PATTERN.matcher(taskType).find()) {
                // 0.1944 C 类：首遍记 1 次，后几遍静默（已进 unsupported-tasks.json，信息不丢）。
                logSkipOncePerRound("lotteryskip:" + taskName,
                        "[" + taskName + "]游戏类任务不在第二清单上报（过程）");
                return false;
            }
            // 其余 → finishTaskantorchard（Bb 体）。2026-12-18 删 V2 互备腿：
            // mod 自加、XR 没有，59 条实包全是 XWDSH、零独立成功（用户批准删除）。
            // 400000040 兜底门只装在 finish 段入口：清单照拉、浏览/悬浮球/厂商
            // 上报照做，FINISHED 领奖在方法开头、更不被挡——手动玩完照样领得到。
            String finishFuseKey = "orchard::secondFinishUnsupported::" + taskSceneCode + "::" + taskType;
            // finish 熔断标记永不绕（服务端明确拒绝类）
            if (limitFlagToday(finishFuseKey)) {
                logSkipOncePerRound("lotteryfinishfuse:" + taskSceneCode + ":" + taskType,
                        "[" + taskName + "] finish 今日已被服务端明确拒绝（400000040），当日不再调（过程）");
                return false;
            }
            String finishRaw = AntOrchardRpcCall.finishTaskantorchard(taskType, taskSceneCode);
            JSONObject jo = finishRaw == null || finishRaw.isEmpty() ? null : new JSONObject(finishRaw);
            // 不走 checkSuccess：它对 400000040 裸 Log.error 整包、不带接口名，
            // 材料不合格还刷异常。这里自判，失败交 Log.diagnosis
            if (jo != null && (jo.optBoolean("success") || jo.optBoolean("isSuccess"))) {
                // 0.1944：抽抽乐每任务 3 行并 1 行——内层完成行降级，只留调用方「🎖️完成[标题]+N次」。
                OrchardLog.runtime("抽抽乐第二清单[" + taskName + "] finish 已确认，领奖（过程）");
                return claimSecondListTask(taskSceneCode, taskType, taskName);
            }
            MessageUtil.recordRiskSignal(jo);
            String finishCode = MessageUtil.errorCode(jo);
            boolean unsupported = MessageUtil.isUnsupportedRpc(jo);
            if (unsupported) {
                Status.flagToday(finishFuseKey);
            }
            Log.diagnosis("抽抽乐第二清单 finish", "com.alipay.antieptask.finishTaskantorchard",
                    finishCode,
                    "[" + taskName + "] finish 失败：接口=com.alipay.antieptask.finishTaskantorchard"
                            + " taskType=" + taskType + " sceneCode=" + taskSceneCode
                            + " 错误码=" + (finishCode.isEmpty() ? "（响应里没有）" : finishCode)
                            + " " + MessageUtil.readableReason(jo),
                    finishRaw,
                    unsupported ? "当日只关这个任务的 finish 段，领奖与厂商上报保留"
                            : "不拉黑、不伪申报，下轮重拉清单再试",
                    // 400000040 是服务端明确说这个实例不支持 RPC 完成，属预期，不进异常
                    unsupported, 1, -1L,
                    "taskType=" + taskType + " sceneCode=" + taskSceneCode,
                    "success=true", jo == null ? "响应为空" : "错误码=" + finishCode);
            // Bb 失败不拉黑、不进统一策略、不伪申报，下轮重拉清单再试。
            return false;
        } catch (Throwable t) {
            Log.err(TAG, "secondListTaskFinish err:", t);
        }
        return false;
    }

    /**
     * XR Bb [110] 领奖段：receiveTaskAwardantorchard（ignoreLimit:true），返是否领到。
     * 体含 extend.appMode（抓包证实，0.1903 补上）。XR 返 !!result；mod 用 checkSuccess 更严。
     */
    private boolean claimSecondListTask(String taskSceneCode, String taskType, String taskName) {
        try {
            String awardRes = AntOrchardRpcCall.receiveDrawTaskAwardantorchard(taskSceneCode, taskType);
            JSONObject sginRes = new JSONObject(awardRes);
            if (OrchardLog.success(sginRes)) {
                int incAwardCount = sginRes.optInt("incAwardCount", 0);
                roundDraws += incAwardCount;
                // 0.1944：抽抽乐每任务 3 行并 1 行——得奖行降级，只留调用方「🎖️完成[标题]+N次」。
                OrchardLog.runtime("抽抽乐第二清单[" + taskName + "]领奖响应确认抽奖机会*" + incAwardCount + "（过程）");
                return true;
            }
            return false;
        } catch (Throwable t) {
            Log.err(TAG, "claimSecondListTask err:", t);
        }
        return false;
    }

    public static void initAntOrchardTaskListMap(boolean AutoAntOrchardTaskList, boolean orchardListTask, boolean orchardChouChouLe, boolean AutoOrchardChouChouLeTaskList) {
        try {
            //初始化AntOrchardTaskListMap
            AntOrchardTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 注：浏览/外跳类、下载APP类不再预置拉黑，交由自动拉黑机制判定；
            // 需真实完成或存在风险的（旧衣回收、数码回收）保留
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntOrchard", "AntOrchardTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntOrchardTaskListMap.add(task, task);
            }

            if (orchardListTask) {
                String result = AntOrchardRpcCall.orchardListTask();
                JSONObject jo = new JSONObject(result);
                if (OrchardLog.resultCodeOk(jo)) {
                    JSONArray taskArray = jo.optJSONArray("taskList");
                    if (taskArray != null) {
                        for (int i = 0; i < taskArray.length(); i++) {
                            jo = taskArray.optJSONObject(i);
                            if (jo == null) {
                                continue;
                            }
                            JSONObject displayConfig = jo.optJSONObject("taskDisplayConfig");
                            if (displayConfig != null && displayConfig.has("title")) {
                                String title = displayConfig.optString("title", "");
                                if (!title.isEmpty()) {
                                    AntOrchardTaskListMap.add(title, title);
                                }
                            }
                        }
                    }
                }
                //保存任务到配置文件
                AntOrchardTaskListMap.save();
                OrchardLog.runtime("同步农场肥料任务列表（过程）");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntOrchardTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntOrchard = config.getModelFieldsMap().get("AntOrchard");
                    SelectModelField AntOrchardTaskList = (SelectModelField) AntOrchard.get("AntOrchardTaskList");
                    if (AntOrchardTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("芭芭农场肥料任务", "AntOrchardTaskList", blackList, whiteList, AntOrchardTaskList);
                }
            }

            // ============ 农场抽抽乐任务黑名单初始化 ============
            OrchardChouChouLeTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> chouChouLeBlackList = MessageUtil.presetBlackList("AntOrchard", "OrchardChouChouLeTaskList");
            Set<String> chouChouLeWhiteList = new HashSet<>();
            if (orchardChouChouLe) {
                String res = AntOrchardRpcCall.enterDrawActivityantorchard("", "ANTORCHARD_DRAW_TIMES", "antorchard");
                JSONObject resData = new JSONObject(res);
                if (OrchardLog.success(resData)) {
                    JSONArray drawSceneGroups = resData.optJSONArray("drawSceneGroups");
                    if (drawSceneGroups == null) {
                        JSONObject drawScene = resData.optJSONObject("drawScene");
                        if (drawScene != null) {
                            drawSceneGroups = new JSONArray();
                            drawSceneGroups.put(drawScene);
                        }
                    }
                    if (drawSceneGroups != null) {
                        for (int i = 0; i < drawSceneGroups.length(); i++) {
                            JSONObject drawScene = drawSceneGroups.optJSONObject(i);
                            if (drawScene == null) {
                                continue;
                            }
                            JSONObject drawActivity = drawScene.optJSONObject("drawActivity");
                            if (drawActivity == null) {
                                continue;
                            }
                            String sceneCode = drawActivity.optString("sceneCode");
                            String listRes = AntOrchardRpcCall.listTaskantorchard(sceneCode + "_TASK", "antorchard");
                            JSONObject listTask = new JSONObject(listRes);
                            if (OrchardLog.success(listTask)) {
                                JSONArray taskList = listTask.optJSONArray("taskInfoList");
                                if (taskList != null) {
                                    for (int j = 0; j < taskList.length(); j++) {
                                        JSONObject taskInfo = taskList.optJSONObject(j);
                                        if (taskInfo == null) {
                                            continue;
                                        }
                                        JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                                        if (taskBaseInfo == null) {
                                            continue;
                                        }
                                        JSONObject bizInfo = new JSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                                        String taskName = bizInfo.optString("title");
                                        if (!taskName.isEmpty()) {
                                            OrchardChouChouLeTaskListMap.add(taskName, taskName);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                OrchardChouChouLeTaskListMap.save();
                OrchardLog.runtime("同步农场抽抽乐任务列表（过程）");
                if (AutoOrchardChouChouLeTaskList) {
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntOrchardFields = config.getModelFieldsMap().get("AntOrchard");
                    SelectModelField OrchardChouChouLeTaskListField = (SelectModelField) AntOrchardFields.get("OrchardChouChouLeTaskList");
                    if (OrchardChouChouLeTaskListField == null) {
                        return;
                    }
                    MessageUtil.syncTaskBlackList("农场抽抽乐任务", "OrchardChouChouLeTaskList", chouChouLeBlackList, chouChouLeWhiteList, OrchardChouChouLeTaskListField);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntOrchardTaskListMap err:", t);
        }
    }

    /**
     * 处理可用场景列表
     */

    public static void initPlantScene(JSONObject jo) {
        try {
            JSONArray sceneArray = jo.getJSONArray("enableSwitchSceneList");
            if (sceneArray == null) {
                return;
            }
            PlantSceneIdMap.load();
            for (int i = 0; i < sceneArray.length(); i++) {
                String scene = sceneArray.getString(i);
                PlantSceneIdMap.add(scene, getSceneDisplayName(scene));
            }
            PlantSceneIdMap.save();
        } catch (Throwable t) {
            Log.err(TAG, "initPlantScene err:", t);
        }
    }

    private static String getSceneDisplayName(String scene) {
        switch (scene) {
            case "main": return "果树";
            case "yeb": return "金钱树";
            default: return scene;
        }
    }

    private void handleEnableScenes(JSONObject jo) {
        try {

            JSONArray sceneArray = jo.getJSONArray("enableSwitchSceneList");
            enableSceneList.clear();
            for (int i = 0; i < sceneArray.length(); i++) {
                String scene = sceneArray.getString(i);
                enableSceneList.add(scene);

                // 主场景处理
                if ("main".equals(scene)) {
                    if (jo.getString("currentPlantScene").equals(scene) || switchPlantScene(PlantScene.main)) {
                        // 处理限时挑战活动
                    }
                }

                // 余额宝场景处理
                // 0.1922 P0-15：只留 NOT_PLANTED 剔除；revenueNotReceived 不再
                // 在这里提前触发——XR Ia [80] 在施肥循环之后直接 trigger 一次，
                // 旧的提前触发会与 Ia 同轮重复触发。queryYebRevenueDetail 已删。
                if ("yeb".equals(scene)) {
                    JSONObject yebInfo = jo.getJSONObject("yebSceneActivityInfo");
                    if ("NOT_PLANTED".equals(yebInfo.getString("yebSceneStatus"))) {
                        enableSceneList.remove(scene);
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleEnableScenes err:", t);
        }
    }

    /**
     * 处理淘宝数据（果树生长状态）
     */
    private void handleTaobaoData(String taobaoData) {
        try {
            parseTaobaoDataSnapshot(taobaoData);
            // 检查是否可兑换
            if (treeCanExchange) {
                OrchardLog.runtime("农场果树似乎可以兑换了！");
                Toast.show("芭芭农场果树似乎可以兑换了！");
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleTaoBaoData err:", t);
        }
    }

    /**
     * 0.1884：解析 orchardIndex 的 taobaoData，填本轮果树快照 + 队伍状态（G5 db）。
     * 防御式解析：任一字段缺失只留默认值，不抛异常（树为空时 seedStage 本来就没有）。
     * 调用方注意：本方法先清零再解析——只在拿到有效 taobaoData 时调（验证失败时不碰快照）。
     */
    private void parseTaobaoDataSnapshot(String taobaoData) {
        // 先清零，防上一轮残留（orchardIndex 失败/树被收走时快照不能是旧值）。
        treeCanExchange = false;
        treeSeedName = "";
        treeSeedSubTitle = "";
        treeStageLevel = 0;
        treeTotalValue = 0;
        treeSeedValueNum = -1;
        treeHasSeed = false;
        treeSeedPlanted = false;
        teamInTeam = false;
        teamD = true;
        teamMemberCount = 0;
        teamId = "";
        teamName = "";
        teamTypeCode = "";
        try {
            if (taobaoData == null || taobaoData.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(taobaoData);
            JSONObject gameInfo = jo.optJSONObject("gameInfo");
            if (gameInfo == null) {
                return;
            }
            JSONObject plantInfo = gameInfo.optJSONObject("plantInfo");
            if (plantInfo != null) {
                treeCanExchange = plantInfo.optBoolean("canExchange", false);
                JSONObject seedStage = plantInfo.optJSONObject("seedStage");
                if (seedStage != null) {
                    treeHasSeed = true;
                    treeSeedName = seedStage.optString("seedName", "");
                    // 0.1908：空 seedStage {} 时 seedName 为空 → 未种植（见 treeSeedPlanted 注释）。
                    treeSeedPlanted = !treeSeedName.isEmpty();
                    treeSeedSubTitle = seedStage.optString("seedSubTitle", "");
                    treeStageLevel = seedStage.optInt("stageLevel", 0);
                    if (seedStage.has("totalValue")) {
                        // 更新施肥进度（原 handleTaobaoData 的行为）。
                        treeTotalValue = seedStage.optInt("totalValue", 0);
                        fertilizerProgress = treeTotalValue;
                    }
                    treeSeedValueNum = seedStage.optInt("seedValueNum", -1);
                }
            }
            computeTeamPresence(gameInfo);
        } catch (Throwable t) {
            Log.err(TAG, "parseTaobaoDataSnapshot err:", t);
        }
    }

    /**
     * 0.1884 G5：队伍状态 db [50]（XR AntOrchard.js 行 3360–3440）。
     * <p>XR 的算法：members = bb(teamMembers)（数组时逐个取 alipayId/role，非数组时返回 [] 且
     * D=true）；presence = members.length > 0 ? ACTIVE : ABSENT；inTeam = members.length > 0；
     * isLeader = D（字段名误导——置位条件只是「本人在成员列表里」，不是队长判断）。
     * <p><b>与 XR 字面实现的一处偏差（有实证）：</b>服务端从不在 orchardIndex 里发 teamMembers——
     * 4 次独立抓包（午夜泰君 3 次 + 17:31 天天2）teamPlantInfo 里都没有该字段，按字面算 inTeam
     * 恒为 false（天天2 明明在队里）。mod 的 inTeam 改用响应里实际有的信号：
     * teamId 非空 或 plantMode=='team' 或 plantInfo.teamPlant==true。
     * D 门照 XR bb 原样：teamMembers 非数组 → true；是数组 → 本人在列表里才真。
     * memberCount：优先读 teamPlantInfo.teamSize（服务端给的当前人数；2026-12-09
     * 实测 teamSize=4，teamMembers 不存在、partnerList 只有 1 条，老算法算出 2 是错的）；
     * teamSize 缺失或为 0 时才回退到 teamMembers 计数 / partnerList+1。
     */
    private void computeTeamPresence(JSONObject gameInfo) {
        teamInTeam = false;
        teamD = true;
        teamMemberCount = 0;
        teamId = "";
        teamName = "";
        teamTypeCode = "";
        try {
            if (gameInfo == null) {
                return;
            }
            JSONObject teamPlantInfo = gameInfo.optJSONObject("teamPlantInfo");
            JSONObject plantInfo = gameInfo.optJSONObject("plantInfo");
            boolean teamPlant = plantInfo != null && plantInfo.optBoolean("teamPlant", false);
            if (teamPlantInfo == null) {
                teamInTeam = teamPlant;
                return;
            }
            teamId = teamPlantInfo.optString("teamId", "");
            teamName = teamPlantInfo.optString("teamName", "");
            teamTypeCode = teamPlantInfo.optString("teamTypeCode", "");
            String plantMode = teamPlantInfo.optString("plantMode", "");
            // inTeam：响应里实际有的信号（见上文偏差说明）。
            teamInTeam = !teamId.isEmpty() || "team".equals(plantMode) || teamPlant;
            // 0.1978：人数优先读 teamPlantInfo.teamSize——服务端给的当前人数。
            // 2026-12-09 主号实测：teamSize=4（队里 4 人），teamMembers 字段不存在，
            // partnerList 只有 1 条且无账号（不是全队名单），老算法算出 2 是错的。
            // teamSize>0 才用；为 0 或缺失时回退到下面的老逻辑。
            int teamSize = teamPlantInfo.optInt("teamSize", 0);
            if (teamSize > 0) {
                teamMemberCount = teamSize;
            } else {
                // D 门 + memberCount：teamMembers 在时按 XR [47]/bb 原样算。
                JSONArray members = teamPlantInfo.optJSONArray("teamMembers");
                if (members != null) {
                    teamD = false;
                    int count = 0;
                    for (int i = 0; i < members.length(); i++) {
                        JSONObject m = members.optJSONObject(i);
                        if (m == null) {
                            continue;
                        }
                        String alipayId = m.optString("alipayId", "");
                        if (alipayId.isEmpty()) {
                            continue;
                        }
                        count++;
                        if (alipayId.equals(userId)) {
                            teamD = true;
                        }
                    }
                    teamMemberCount = count;
                } else {
                    // teamMembers 非数组 → D=true（XR bb）；人数用 partnerList + 自己估算。
                    teamD = true;
                    JSONArray partners = teamPlantInfo.optJSONArray("partnerList");
                    teamMemberCount = teamInTeam ? (partners == null ? 1 : partners.length() + 1) : 0;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "computeTeamPresence err:", t);
        }
    }

    /** 取响应里的 taobaoData（可能是对象或 JSON 串），解析后返回；取不到返回 null。 */
    private static JSONObject optTaobaoData(JSONObject resp) {
        if (resp == null) {
            return null;
        }
        JSONObject td = resp.optJSONObject("taobaoData");
        if (td != null) {
            return td;
        }
        String text = resp.optString("taobaoData", "");
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(text);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取 seedList 里第一个 goodsStatus=='OK' 的种子（XR Ya/yb 的 find 写法）；无则 null。 */
    private static JSONObject firstOkSeed(JSONArray seedList) {
        if (seedList == null) {
            return null;
        }
        for (int i = 0; i < seedList.length(); i++) {
            JSONObject seed = seedList.optJSONObject(i);
            if (seed != null && "OK".equals(seed.optString("goodsStatus", ""))) {
                return seed;
            }
        }
        return null;
    }

    /**
     * 0.1909 种子生命周期（XR oa [12] 的 canExchange 分支；va [32] 的浇后复查由施肥循环负责）。
     * 位置：run() 里任务清单跑完之后、施肥之前（0.1908 之前在 checkOrchardOpen 内、任务之前，
     * 是顺序倒置，parity 审计 [12] 注 (b)）。
     * 顺序：种下/收获（自动种树）→ 组队（ta/db）。0.1950 起自动种树先于自动合种
     * （队长发起合种的前提是有种树；XR 是组队在任务流里先跑，mod 为满足该前提改了顺序）。
     * 单开关 orchardAutoPlant（默认关）：开时可收获 → 先收再种，没树 → 直接种，
     * 有树未熟 → 不种、走施肥；关时不收不种（0.1908 行为保持）。
     * “有没有树”用 treeSeedPlanted（seedName 非空），不用 treeHasSeed
     * （0.1907 已证实：没树时服务端照样返回空 seedStage {}，treeHasSeed 恒 true）。
     * 收获失败 → 置 harvestFailedThisRound 并立即返回（不种、不换种、不浇水、不组队）。
     */
    private void runSeedLifecycle() {
        // △自动种树/△自动换种各自选中+开关开才真跑（强制不绕开关，互不顺带：
        // 只选换种不收获种下，只选种树不换种；种下走新路老路读换种开关是参数、照读）。
        // ✗自动合种只在非弹窗轮按模式跑，选种树/换种不得顺带建队入队邀请写中转。
        boolean plantRun = autoPlantAllowed();
        boolean changeRun = autoChangeSeedAllowed();
        Integer mode = orchardTeamMode == null ? null : orchardTeamMode.getValue();
        boolean teamOn = mode != null && mode != TEAM_MODE_OFF;
        boolean teamRun = unlistedAllowed() && teamOn;
        if (!plantRun && !changeRun && !teamRun) {
            if (popupRound()) {
                // 弹窗选了种树/换种但开关关着：记跳过说明；都没选则整段不跑（含合种✗不触发）
                if (unitSelected(orchardAutoPlant)) {
                    Log.configItemSkipped("自动种树", "orchardAutoPlant", "需先开开关：自动种树 | 开启");
                }
                if (unitSelected(orchardAutoChangeSeed)) {
                    Log.configItemSkipped("自动换种", "orchardAutoChangeSeed", "需先开开关：自动换种 | 开启");
                }
                return;
            }
            // 非弹窗轮全关：照旧记一行树状态（未种果树/可兑换仅记录），但不登记配置项。
            // 原来无条件包一层，关着的账号每轮多一个「自动种树 未上报」
            runAutoPlantPhase(false, false);
            return;
        }
        // 弹窗选了但开关关着的那项记跳过说明（另一项真跑时也不吞掉这句）
        if (popupRound() && unitSelected(orchardAutoPlant) && !plantRun) {
            Log.configItemSkipped("自动种树", "orchardAutoPlant", "需先开开关：自动种树 | 开启");
        }
        if (popupRound() && unitSelected(orchardAutoChangeSeed) && !changeRun) {
            Log.configItemSkipped("自动换种", "orchardAutoChangeSeed", "需先开开关：自动换种 | 开启");
        }
        // 配置项面包屑：种树真跑或合种（非弹窗轮）走自动种树项；只有换种真跑时走自动换种项
        String itemName = (plantRun || teamRun) ? "自动种树" : "自动换种";
        String itemCode = (plantRun || teamRun) ? "orchardAutoPlant" : "orchardAutoChangeSeed";
        Log.configItem(itemName, itemCode, () -> {
            try {
                // 0.1950：自动种树先于自动合种。
                runAutoPlantPhase(plantRun, changeRun);
                if (!harvestFailedThisRound && teamRun) {
                    // 组队（只在不在队里、且模式开时跑；已在队里时队长按需补写 JSON）。
                    runTeamFlow();
                }
            } catch (Throwable t) {
                Log.err(TAG, "runSeedLifecycle err:", t);
            }
            if (Log.currentScopeEmpty()) {
                // 绝大多数轮次就是这样：有树未熟、换种没到档位、合种没事要做。
                // 写明是哪一种，别让「未上报」跟计数没接混在一起
                Log.taskSkipped(itemName, !treeSeedPlanted
                        ? "当前没种树，本轮也没种下"
                        : treeCanExchange && !plantRun
                        ? "树可兑换了，但自动种树本轮没跑（未选或开关未开），本轮没收获"
                        : "有树未熟，本轮不用收种"
                        + (changeRun ? "，换种也没到档位" : "")
                        + (teamRun ? (teamInTeam ? "，合种已在队里、邀请码不用重发" : "，合种本轮无需动作") : ""));
            }
        });
    }

    /**
     * 0.1950：自动种树阶段（先于合种）。单开关 orchardAutoPlant：
     * 开时没树 → 直接种下；可收获 → sa 收获 + Ya 种下原子执行；有树未熟 → 自动换种检查。
     * 关时不收不种（0.1908 行为保持），只记一行。返回不代表种树成功，调用方只看
     * harvestFailedThisRound 与 treeSeedPlanted。
     */
    private void runAutoPlantPhase(boolean plantRun, boolean changeRun) {
        try {
            // 0.1909：单开关“自动种树”。本轮不跑（开关关/弹窗未选）时不收不种
            //（0.1908 行为保持），只记一行；有树未熟时换种按 changeRun 单独判断。
            if (!plantRun) {
                // 自动种树本轮不跑不记专项，只在运行日志留状态说明
                if (!treeSeedPlanted) {
                    OrchardLog.runtime("当前未种果树，自动种树本轮没跑（状态说明）");
                } else if (treeCanExchange) {
                    OrchardLog.runtime("果树可兑换[" + treeSeedName
                            + "]，自动种树本轮没跑，本轮不收获（状态说明）");
                } else if (changeRun) {
                    checkAutoChangeSeed();
                }
                return;
            }
            // 开关开：没树 → 直接种下（Ya）。
            // 与 XR 的差异（mod 自加扩展）：XR oa 里 seedStage 为空只记“未种果树！”
            // 直接返回，不调 Ya、不调 sa、不施肥；没树就种是 mod 的扩展。
            if (!treeSeedPlanted) {
                OrchardLog.runtime("当前未种果树，开始种下（过程）");
                if (plantNewSeed()) {
                    refreshSeedSnapshotAfterPlant();
                }
                return;
            }
            if (treeCanExchange) {
                // 可收获 → sa 收获 + Ya 种下原子执行；收获失败停轮（XR oa：sa 失败即返回）。
                if (!harvestTree()) {
                    harvestFailedThisRound = true;
                    OrchardLog.runtime("农场收获失败，本轮停轮（过程，收获失败最终行见上）");
                    return;
                }
                // 兑换已清树，快照先标无树/不可兑换；种下成功后重拉快照拿新树状态。
                treeSeedPlanted = false;
                treeCanExchange = false;
                if (plantNewSeed()) {
                    refreshSeedSnapshotAfterPlant();
                }
                return;
            }
            // 有树未熟：自动换种检查（XR oa 的 !canExchange 分支 ta+ua），
            // 只在换种本轮真跑时查（只选种树不顺带换种）
            if (changeRun) {
                checkAutoChangeSeed();
            }
        } catch (Throwable t) {
            Log.err(TAG, "runAutoPlantPhase err:", t);
        }
    }

    /**
     * 0.1909：种下成功后重拉 orchardIndex 刷新快照——否则快照还是旧树状态，
     * 施肥门（canSpreadManure 查 treeSeedPlanted）会把新树当无树拦掉。
     * 重拉失败时乐观置位（种下 RPC 已成功，树一定在），seedName 保持旧值、
     * 只影响日志里的树名显示，不影响门控。
     */
    private void refreshSeedSnapshotAfterPlant() {
        if (!refreshOrchardIndexSnapshot()) {
            treeSeedPlanted = true;
            treeCanExchange = false;
        }
    }

    /**
     * 0.1884 G1 收获 sa [35]（4 步，照原文）：
     * mtop extra.set 查地址 → exchangePageInit → 取 tabList 里 goodsStatus=='OK' 的 petId
     * （无则默认 111235894000）→ exchangePart(code:"exchange")。
     * 成功返回 true；任一步失败返回 false（调用方置停轮标志）。
     * 兑换是否真的执行/发货未证实——只按代码实现，不作断言。
     */
    /** 收获成败在这里统一上报：成功那行在内层（带树名），失败的五六处返回不用逐个记。 */
    private boolean harvestTree() {
        boolean ok = harvestTreeInner();
        if (!ok) {
            Log.reportTask("农场收获", false);
        }
        return ok;
    }

    private boolean harvestTreeInner() {
        try {
            String displayName = treeSeedSubTitle + treeSeedName;
            OrchardLog.runtime("农场收获开始[" + displayName + "]（过程）");
            // 1. 查地址
            String extraResp = AntOrchardRpcCall.exchangePageExtraInfo();
            JSONObject extra = AntOrchardRpcCall.parseMtopData(extraResp);
            if (extra == null) {
                OrchardLog.result("农场收获 失败：查地址无响应");
                return false;
            }
            JSONObject addressInfo = extra.optJSONObject("addressInfo");
            String areaId = addressInfo == null ? "" : addressInfo.optString("areaId", "");
            // 0.1952：没配收货地址时兑换走不下去——直接记一行需手动提示（查看器染红），
            // 不再拿空 areaId 去调 exchangePart、白白报“提交兑换失败”。
            if (addressInfo == null || areaId.isEmpty()) {
                OrchardLog.result(MANUAL_MARK + "农场收获 失败：需要授权地址，该账号未设置收货地址，请在支付宝农场里手动设置/授权收货地址后重试");
                return false;
            }
            // 2. 初始化兑换页
            String initResp = AntOrchardRpcCall.exchangePageInit();
            JSONObject init = AntOrchardRpcCall.parseMtopData(initResp);
            if (init == null || !init.optBoolean("succeed", false)) {
                OrchardLog.result("农场收获 失败：初始化兑换页未成功");
                return false;
            }
            // 3. 取可兑换商品的 petId：2026-12-23 实包 tabList 已无 goodsStatus，
            // 改认 anchor/hasEligibility；旧字段保留兼容。找不到不拿默认 petId 硬提
            // （默认提交服务端回权益资格查询异常，07:37 实证）。
            String petId = "";
            JSONObject model = init.optJSONObject("model");
            JSONArray tabList = model == null ? null : model.optJSONArray("tabList");
            if (tabList != null) {
                for (int pass = 0; pass < 3 && petId.isEmpty(); pass++) {
                    for (int i = 0; i < tabList.length(); i++) {
                        JSONObject tab = tabList.optJSONObject(i);
                        if (tab == null) {
                            continue;
                        }
                        boolean match = pass == 0
                                ? tab.optBoolean("anchor") && tab.optBoolean("hasEligibility")
                                : pass == 1 ? tab.optBoolean("hasEligibility")
                                : "OK".equals(tab.optString("goodsStatus", ""));
                        String id = tab.optString("petId", "");
                        if (match && !id.isEmpty()) {
                            petId = id;
                            break;
                        }
                    }
                }
            }
            if (petId.isEmpty()) {
                OrchardLog.fail("农场收获", "农场收获", "自动种树 · 收获取 petId",
                        "plantTree.exchangePageInit", init, "本轮停收获，下轮再试", false,
                        "tabList 无 anchor/hasEligibility/goodsStatus=OK 的 petId");
                return false;
            }
            // 4. 提交兑换
            String partResp = AntOrchardRpcCall.exchangePart(areaId, petId);
            JSONObject part = AntOrchardRpcCall.parseMtopData(partResp);
            if (part == null || !part.optBoolean("succeed", false)) {
                OrchardLog.fail("农场收获", "农场收获", "自动种树 · 提交兑换",
                        "plantTree.exchangePart", part, "本轮停收获，下轮再试", false,
                        "petId 来源=tabList");
                return false;
            }
            OrchardLog.task("农场收获", Log.Bucket.SUCCESS, "[" + displayName + "]");
            // 0.1917 P0-10：XR va 收获分支 / oa 入口可兑换分支的 A={}——统计表清空，
            // 低增益停用与 item20Disabled 一并清零，下轮重采样；_choice 不清（XR 只清 A）。
            resetSpreadStats();
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "harvestTree err:", t);
            return false;
        }
    }

    /**
     * 0.1952：种下失败时看服务端回包里有没有“需授权”的信号（授权地址/链接字段，
     * 或 resultCode/resultDesc/memo 里含 授权/auth）。有则记一行带标记的需手动
     * 提示（查看器染红），返回 true；没有则返回 false（调用方记普通失败行）。
     * 未证实的点：服务端“需授权”的确切字段/码还没拿到真包，先按这几个常见信号
     * 认；认不到时只记失败码，不误报需手动。
     */
    private boolean logPlantNeedManualAuth(String seedTitle, JSONObject plantResp) {
        if (plantResp == null) {
            return false;
        }
        String authUrl = "";
        for (String key : new String[]{"authUrl", "authAddress", "authorizeUrl", "jumpUrl", "url"}) {
            String v = plantResp.optString(key, "");
            if (!v.isEmpty()) {
                authUrl = v;
                break;
            }
        }
        String code = plantResp.optString("resultCode", "");
        String desc = plantResp.optString("resultDesc", "");
        String memo = plantResp.optString("memo", "");
        String joined = (code + " " + desc + " " + memo).toLowerCase();
        boolean authHint = joined.contains("auth") || joined.contains("授权") || !authUrl.isEmpty();
        if (!authHint) {
            return false;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(MANUAL_MARK).append("农场种下 失败：需要授权地址，");
        if (!seedTitle.isEmpty()) {
            sb.append("[").append(seedTitle).append("] ");
        }
        sb.append("请在支付宝农场里手动打开授权地址完成授权后重试");
        // 授权链接可能带凭证，不进日志；只留服务端文案/码
        if (!desc.isEmpty()) {
            sb.append("（服务端：").append(desc).append("）");
        } else if (!code.isEmpty()) {
            sb.append("（服务端码：").append(code).append("）");
        }
        OrchardLog.result(sb.toString());
        return true;
    }

    /**
     * 0.1884 G2 种下 Ya [37]：ia（自动换种开关）真走新路、假走老路，二选一，不是先后。
     * 新路：seedListV2 → model.seedList 里第一个 goodsStatus=='OK' → plantTree.plant。
     * 老路：orchardSeedList → 取 [0] 的 seedCode → orchardSelectSeed。
     * 成功记「种下[<title>]」，并置 treeReplantedThisRound（新种子状态未知，ua 本轮停）。
     */
    /** 种下成败统一上报（新路老路、合种保险种树、浇后重种都走这里，键同一个不双计）。 */
    private boolean plantNewSeed() {
        boolean ok = plantNewSeedInner();
        Log.reportTask("农场种下", ok);
        return ok;
    }

    private boolean plantNewSeedInner() {
        try {
            boolean useNewPath = orchardAutoChangeSeed != null && orchardAutoChangeSeed.getValue();
            if (useNewPath) {
                String listResp = AntOrchardRpcCall.seedListV2();
                JSONObject list = AntOrchardRpcCall.parseMtopData(listResp);
                JSONObject model = list == null ? null : list.optJSONObject("model");
                JSONArray seedList = model == null ? null : model.optJSONArray("seedList");
                JSONObject seed = firstOkSeed(seedList);
                if (seed == null) {
                    OrchardLog.result("农场种下 失败：新路无可种种子");
                    return false;
                }
                String seedCode = seed.optString("seedCode", "");
                String title = seed.optString("title", seedCode);
                String plantResp = AntOrchardRpcCall.plantTreePlant(seedCode);
                JSONObject plant = AntOrchardRpcCall.parseMtopData(plantResp);
                if (plant == null || !plant.optBoolean("succeed", false)) {
                    // 0.1952：先看是不是需授权地址（是则记需手动红字提示），不是再记普通失败行并带服务端码。
                    if (!logPlantNeedManualAuth(title, plant)) {
                        String code = plant == null ? "" : plant.optString("resultCode", "");
                        String desc = plant == null ? "" : plant.optString("resultDesc", "");
                        OrchardLog.result("农场种下 失败：新路种下未成功" + (code.isEmpty() ? "" : "[" + code + "]") + (desc.isEmpty() ? "" : desc));
                    }
                    return false;
                }
                OrchardLog.result("农场种下 完成：[" + title + "]");
                treeReplantedThisRound = true;
                return true;
            }
            // 老路
            String listResp = AntOrchardRpcCall.orchardSeedList();
            if (listResp == null || listResp.isEmpty()) {
                OrchardLog.result("农场种下 失败：老路查表无响应");
                return false;
            }
            JSONObject listJo = new JSONObject(listResp);
            JSONObject taobaoData = optTaobaoData(listJo);
            JSONArray seedList = taobaoData == null ? null : taobaoData.optJSONArray("seedList");
            // XR 的 Ya 老路取 seedList[0]（不按 goodsStatus 过滤），与 H() 解析一致。
            if (seedList == null || seedList.length() == 0) {
                OrchardLog.result("农场种下 失败：老路无可种种子");
                return false;
            }
            JSONObject seed = seedList.optJSONObject(0);
            if (seed == null) {
                OrchardLog.result("农场种下 失败：老路无可种种子");
                return false;
            }
            String seedCode = seed.optString("seedCode", "");
            String title = seed.optString("seedTitle", seedCode);
            String subTitle = seed.optString("seedSubTitle", "");
            String selectResp = AntOrchardRpcCall.orchardSelectSeed(seedCode);
            if (selectResp == null || selectResp.isEmpty()) {
                OrchardLog.result("农场种下 失败：老路选种无响应");
                return false;
            }
            JSONObject selectJo = new JSONObject(selectResp);
            if (!OrchardLog.resultCodeOk(selectJo)) {
                // 0.1952：老路选种失败也看一眼是不是需授权地址（是则记需手动红字提示）。
                if (!logPlantNeedManualAuth(subTitle + title, selectJo)) {
                    OrchardLog.result("农场种下 失败：老路选种未成功");
                }
                return false;
            }
            OrchardLog.result("农场种下 完成：[" + subTitle + title + "]");
            treeReplantedThisRound = true;
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "plantNewSeed err:", t);
            return false;
        }
    }

    /**
     * 0.1884 G3 自动换种触发 ua [105]（照原文）：
     * 开关开 + D 真；每轮标志 ja/ka 各只能触发一次。
     * 分支一：totalValue < 110000（12级0%）且 seedValueNum < 20 且 !ja → yb('farmPlant20')。
     * 分支二：seedValueNum >= 20 且 totalValue >= 113000（12级30%）且 !ka → yb('farmPlant10')。
     * 新种子状态未知（本轮已重种）时不触发，防旧数据误判。
     */
    private void checkAutoChangeSeed() {
        try {
            // △自动换种：选中且开关开才换（浇后复查也过这道，只选施肥不顺带换种）
            if (!autoChangeSeedAllowed()) {
                return;
            }
            if (!teamD) {
                OrchardLog.runtime("农场换种：不在队里，本轮不换种（过程）");
                return;
            }
            if (treeReplantedThisRound || !treeHasSeed || treeSeedValueNum < 0) {
                return;
            }
            int total = treeTotalValue;
            int valueNum = treeSeedValueNum;
            if (total < CHANGE_SEED_TOTAL_LOW && valueNum < CHANGE_SEED_VALUE_SPLIT && !changeSeedLowDoneThisRound) {
                changeSeedLowDoneThisRound = true;
                changeSeed("farmPlant20");
                return;
            }
            if (valueNum >= CHANGE_SEED_VALUE_SPLIT && total >= CHANGE_SEED_TOTAL_HIGH && !changeSeedHighDoneThisRound) {
                changeSeedHighDoneThisRound = true;
                changeSeed("farmPlant10");
            }
        } catch (Throwable t) {
            Log.err(TAG, "checkAutoChangeSeed err:", t);
        }
    }

    /**
     * 0.1884 G3 自动换种执行 yb [106]（4 步，照原文）：
     * changeSeedList → model.seedList 里第一个 goodsStatus=='OK' → changeSeedPop
     * （取 newTreeInfo/preTreeInfo）→ changeSeed（同体）→ 成功记「换种[原~lv级-进度->新~lv级-进度]」。
     * deliveryCode 原值照传（'farmPlant20' / 'farmPlant10'），档位以实测为准，不猜。
     */
    private void changeSeed(String deliveryCode) {
        Log.reportTask("农场换种", changeSeedInner(deliveryCode));
    }

    private boolean changeSeedInner(String deliveryCode) {
        try {
            String listResp = AntOrchardRpcCall.changeSeedList(deliveryCode);
            JSONObject list = AntOrchardRpcCall.parseMtopData(listResp);
            JSONObject model = list == null ? null : list.optJSONObject("model");
            JSONArray seedList = model == null ? null : model.optJSONArray("seedList");
            JSONObject seed = firstOkSeed(seedList);
            if (seed == null) {
                OrchardLog.result("农场换种 失败：无可换种子（" + deliveryCode + "）");
                return false;
            }
            String seedCode = seed.optString("seedCode", "");
            String popResp = AntOrchardRpcCall.changeSeedPop(seedCode);
            JSONObject pop = AntOrchardRpcCall.parseMtopData(popResp);
            JSONObject popModel = pop == null ? null : pop.optJSONObject("model");
            if (popModel == null) {
                OrchardLog.result("农场换种 失败：换种弹窗无响应");
                return false;
            }
            JSONObject newTree = popModel.optJSONObject("newTreeInfo");
            JSONObject preTree = popModel.optJSONObject("preTreeInfo");
            if (newTree == null || preTree == null) {
                OrchardLog.result("农场换种 失败：换种弹窗无树信息");
                return false;
            }
            String changeResp = AntOrchardRpcCall.changeSeed(seedCode);
            JSONObject change = AntOrchardRpcCall.parseMtopData(changeResp);
            if (change == null || !change.optBoolean("succeed", false)) {
                OrchardLog.result("农场换种 失败：换种提交未成功");
                return false;
            }
            int newLevel = newTree.optInt("level", 0);
            int newProgress = newTree.optInt("progress", 0);
            OrchardLog.result("农场换种 完成：[" + preTree.optString("seedName", "") + "~lv" + preTree.optInt("level", 0)
                    + "-" + preTree.optInt("progress", 0) + "->" + newTree.optString("seedName", "")
                    + "~lv" + newLevel + "-" + newProgress + "]");
            // 更新 z/v（XR yb 末尾）：z=(level-1)*totalProgress+progress，v=level。
            int totalProgress = newTree.optInt("totalProgress", 10000);
            treeTotalValue = (newLevel - 1) * totalProgress + newProgress;
            fertilizerProgress = treeTotalValue;
            treeStageLevel = newLevel;
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "changeSeed err:", t);
            return false;
        }
    }

    /**
     * 0.1884 浇后复查（XR va [32]：每次施肥成功、totalValue 更新后；va 里的顺序是
     * canExchange/sa 在前（偏移 513）、ua 在后（偏移 730），这里照这个顺序）。
     * 收获失败返回 false（停掉本轮施肥循环）。
     */
    private boolean afterSpreadCheck() {
        try {
            // 可兑换检查：用本次施肥响应的 canExchange（新鲜值）。
            if (lastSpreadCanExchange) {
                // 0.1909：单开关“自动种树”——XR va：树一熟立即 sa（收+种），失败停轮。
                // △门控同种子生命周期：只选施肥（种树未选）时浇熟也不顺带收获种下。
                if (!autoPlantAllowed()) {
                    OrchardLog.runtime("果树可兑换[" + treeSeedName + "]，自动种树本轮没跑，本轮不收获（状态说明）");
                } else if (!harvestTree()) {
                    harvestFailedThisRound = true;
                    OrchardLog.runtime("农场收获失败，本轮停轮（过程，收获失败最终行见上）");
                    return false;
                } else {
                    // sa 成功后无条件 Ya（XR [35]）；种下失败只记日志（plantNewSeed 内已记），
                    // 不停轮——XR 的 sa 在 Ya 后仍返回 true。快照不重拉：下一轮门控走
                    // treeReplantedThisRound 豁免（重拉会动 treeTotalValue，干扰循环内进度）。
                    plantNewSeed();
                }
                return true;
            }
            // 未到可兑换：自动换种检查（XR va 的 ua 位置在 canExchange 检查之后）。
            checkAutoChangeSeed();
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "afterSpreadCheck err:", t);
            return true;
        }
    }

    /**
     * 0.1884 G4 组队 ta [57] / db [50]（队长/队员两分支，按账号的 orchardTeamMode 设置分流；
     * XR 的 ta 由 eb [51] 按服务端快照决策并受开关 50017 门控，mod 改用设置项——这是 mod 侧设计）。
     * 只在不在队里时跑；已在队里时队长按需补写 JSON（§2.1 补充规则）。
     */
    private void runTeamFlow() {
        try {
            // ✗自动合种整项不列：弹窗轮任何选择都不触发（建队/入队/邀请/写中转），
            // 仅非弹窗轮按模式跑；选种树不得顺带建队（入口再守一道）
            if (!unlistedAllowed()) {
                return;
            }
            Integer mode = orchardTeamMode == null ? null : orchardTeamMode.getValue();
            if (mode == null || mode == TEAM_MODE_OFF) {
                return;
            }
            if (teamInTeam) {
                // 已在队里：队长补写 JSON（JSON 为空或码超 2 小时才重发，每轮最多写一次）。
                if (mode == TEAM_MODE_CAPTAIN) {
                    refreshCaptainRelayIfNeeded();
                }
                return;
            }
            if (mode == TEAM_MODE_CAPTAIN) {
                runCaptainFlow();
            } else if (mode == TEAM_MODE_MEMBER) {
                runMemberFlow();
            }
        } catch (Throwable t) {
            Log.err(TAG, "runTeamFlow err:", t);
        }
    }

    /**
     * 0.1950：合种保险。当前有树直接返回 true；没树先种一棵，再重拉 orchardIndex 查实。
     * 查实有树才返回 true，否则返回 false（调用方跳过合种）。不查 orchardAutoPlant 开关——
     * 合种的前提就是要有树，保险为合种种一棵。
     */
    private boolean ensureTreePlanted() {
        try {
            if (treeSeedPlanted) {
                return true;
            }
            OrchardLog.runtime("合种：当前未种树，尝试种树（过程）");
            if (!plantNewSeed()) {
                return false;
            }
            refreshSeedSnapshotAfterPlant();
            return treeSeedPlanted;
        } catch (Throwable t) {
            Log.err(TAG, "ensureTreePlanted err:", t);
            return false;
        }
    }

    /** 0.1884 G4 队长分支：建队 → orchardIndex 验证 → StartInvite → 写 Gitee JSON。 */
    private void runCaptainFlow() {
        try {
            // 0.1950：队长发起合种的前提是有种树。没树先种，查实有树再建队。
            if (!ensureTreePlanted()) {
                OrchardLog.task("合种建队", Log.Bucket.PENDING, "未种树，队长本轮不建队");
                return;
            }
            String name = orchardTeamName == null ? "" : orchardTeamName.getValue();
            if (name == null || name.trim().isEmpty()) {
                name = "相亲相爱一家人";
            }
            Integer typeIdx = orchardTeamType == null ? null : orchardTeamType.getValue();
            String type = (typeIdx != null && typeIdx == 1) ? TEAM_TYPE_VALUES[1] : TEAM_TYPE_VALUES[0];
            // 邀请名单（最多 4 人，运行时只取前 4；StartInvite 本身没有好友参数，名单是固定成员记录）。
            Set<String> inviteList = orchardTeamInviteList == null ? null : orchardTeamInviteList.getValue();
            // 0.1978：邀请名单里排除自己——队长不用邀请自己。建新集合过滤，不原地改
            // getValue() 返回的集合（不知道它是不是配置的 live 引用，改了可能脏写回配置）。
            if (inviteList != null && userId != null && inviteList.contains(userId)) {
                Set<String> filtered = new LinkedHashSet<>(inviteList);
                filtered.remove(userId);
                inviteList = filtered;
            }
            int inviteCount = inviteList == null ? 0 : Math.min(inviteList.size(), TEAM_INVITE_LIST_MAX);
            if (inviteList != null && inviteList.size() > TEAM_INVITE_LIST_MAX) {
                OrchardLog.runtime("合种邀请名单超4人，只取前4人（过程）");
            }
            OrchardLog.runtime("合种队长开始建队[" + name + "]，邀请名单" + inviteCount + "人（过程）");
            String createResp = AntOrchardRpcCall.orchardCreateTeam(name.trim(), type);
            if (createResp == null || createResp.isEmpty()) {
                OrchardLog.task("合种建队", Log.Bucket.PENDING, "建队无响应，下轮再试");
                return;
            }
            JSONObject createJo = new JSONObject(createResp);
            if (!OrchardLog.success(createJo)) {
                OrchardLog.fail("合种建队", "合种建队", "合种建队", "orchardCreateTeam",
                        createJo, "本轮停建队，下轮再试", false, "阶段=runCaptainFlow");
                return;
            }
            // orchardIndex 验证（XR 的 ib 做法）：inTeam 真才算建队成功。
            if (!refreshOrchardIndexSnapshot() || !teamInTeam) {
                OrchardLog.task("合种建队", Log.Bucket.PENDING, "建队后验证未入队，下轮再定");
                return;
            }
            OrchardLog.task("合种建队", Log.Bucket.SUCCESS, "已建队[" + teamName + "]");
            startInviteAndUpload();
        } catch (Throwable t) {
            Log.err(TAG, "runCaptainFlow err:", t);
        }
    }

    /** StartInvite 取码 → 写 Gitee JSON（队长）。未配置中转时只建队不上传，记一行。 */
    private void startInviteAndUpload() {
        try {
            if (teamJsonWrittenThisRound) {
                return;
            }
            String inviteResp = AntOrchardRpcCall.orchardStartInvite();
            if (inviteResp == null || inviteResp.isEmpty()) {
                OrchardLog.task("合种邀请", Log.Bucket.PENDING, "邀请无响应，下轮再试");
                return;
            }
            JSONObject inviteJo = new JSONObject(inviteResp);
            JSONObject td = optTaobaoData(inviteJo);
            String inviteCode = td == null ? "" : td.optString("inviteCode", "");
            if (inviteCode.isEmpty()) {
                OrchardLog.fail("合种邀请", "合种邀请", "合种邀请取码", "orchardStartInvite",
                        inviteJo, "本轮停邀请，下轮再试", false, "阶段=startInviteAndUpload");
                return;
            }
            if (!GiteeTeamRelay.isConfigured()) {
                OrchardLog.task("合种邀请", Log.Bucket.PENDING,
                        "中转未配置，已建队但邀请码未上传（请在农场组「合种设置」里填 Gitee 私有库与 Token）");
                return;
            }
            // 0.1977：只有写成功才标本轮已写；写失败不标，下次调用可重试（原来写之前就标，
            // 失败也被当成已写、悄悄吞掉）。
            if (!GiteeTeamRelay.writeTeamJson(teamId, teamName, userId, inviteCode)) {
                OrchardLog.task("合种邀请", Log.Bucket.FAILED, "上传邀请码到中转失败，下轮再试");
                return;
            }
            teamJsonWrittenThisRound = true;
            OrchardLog.task("合种邀请", Log.Bucket.SUCCESS, "邀请码已上传中转");
        } catch (Throwable t) {
            Log.err(TAG, "startInviteAndUpload err:", t);
        }
    }

    /** 队长已在队里时的补充规则（§2.1）：Gitee JSON 为空或码超 2 小时 → 重新 StartInvite + 写 JSON。 */
    private void refreshCaptainRelayIfNeeded() {
        try {
            if (teamJsonWrittenThisRound || !GiteeTeamRelay.isConfigured()) {
                return;
            }
            JSONObject team = GiteeTeamRelay.readTeamJson();
            long updatedAt = team == null ? 0 : team.optLong(GiteeTeamRelay.KEY_UPDATED_AT, 0);
            boolean stale = team == null || updatedAt <= 0
                    || System.currentTimeMillis() - updatedAt > TEAM_INVITE_REFRESH_MILLIS;
            if (!stale) {
                return;
            }
            // 0.1978：队满了就没必要重发邀请（没空位，没人能进）。满队判断放保险种树之前——
            // 反正不重邀，也就不用为重邀去种树。人数是 computeTeamPresence 算好的
            // teamMemberCount（优先读 teamSize，见该函数注释）。
            if (teamMemberCount >= TEAM_SIZE_MAX) {
                OrchardLog.task("合种邀请", Log.Bucket.SKIPPED, "队伍已满，不重发邀请");
                return;
            }
            // 0.1950：已在队里但树没了也不重发邀请。先保险种树，查实有树再重邀。
            if (!ensureTreePlanted()) {
                OrchardLog.task("合种邀请", Log.Bucket.PENDING, "未种树，本轮不重发邀请");
                return;
            }
            OrchardLog.runtime("合种队长：邀请码过期或缺失，重新邀请（过程）");
            startInviteAndUpload();
        } catch (Throwable t) {
            Log.err(TAG, "refreshCaptainRelayIfNeeded err:", t);
        }
    }

    /** 0.1884 G4 队员分支：读 Gitee JSON → 校验接受名单 → JoinTeam → orchardIndex 验证。 */
    private void runMemberFlow() {
        try {
            if (!GiteeTeamRelay.isConfigured()) {
                OrchardLog.task("合种加入", Log.Bucket.SKIPPED,
                        "中转未配置，无法取码（请在农场组「合种设置」里填 Gitee 私有库与 Token）");
                return;
            }
            JSONObject team = GiteeTeamRelay.readTeamJson();
            if (team == null) {
                OrchardLog.task("合种加入", Log.Bucket.SKIPPED, "无可加入的队伍（中转无有效数据）");
                return;
            }
            String inviterId = team.optString(GiteeTeamRelay.KEY_INVITER_ID, "");
            String inviteCode = team.optString(GiteeTeamRelay.KEY_INVITE_CODE, "");
            String remoteTeamId = team.optString(GiteeTeamRelay.KEY_TEAM_ID, "");
            // 定向的队员侧 enforcement：邀请人必须在接受邀请名单里；名单为空时不加入。
            Set<String> acceptList = orchardTeamAcceptList == null ? null : orchardTeamAcceptList.getValue();
            if (acceptList == null || acceptList.isEmpty()) {
                OrchardLog.task("合种加入", Log.Bucket.SKIPPED, "接受邀请名单为空，不加入");
                return;
            }
            // 0.1978：邀请人是自己时不加入——自己不能接受自己的邀请。接受名单里有自己
            // 也不影响这道判断，只看邀请人是不是自己；这道放接受名单校验之前。
            if (userId != null && userId.equals(inviterId)) {
                OrchardLog.task("合种加入", Log.Bucket.SKIPPED, "邀请人是自己，不加入");
                return;
            }
            if (!acceptList.contains(inviterId)) {
                OrchardLog.task("合种加入", Log.Bucket.SKIPPED, "邀请人不在接受名单，不加入");
                return;
            }
            OrchardLog.runtime("合种队员开始加入队伍[" + team.optString(GiteeTeamRelay.KEY_TEAM_NAME, "") + "]（过程）");
            String joinResp = AntOrchardRpcCall.orchardJoinTeam(inviteCode);
            if (joinResp == null || joinResp.isEmpty()) {
                OrchardLog.task("合种加入", Log.Bucket.PENDING, "加入无响应，下轮再试");
                return;
            }
            JSONObject joinJo = new JSONObject(joinResp);
            if (!OrchardLog.success(joinJo)) {
                OrchardLog.fail("合种加入", "合种加入", "合种加入", "orchardJoinTeam",
                        joinJo, "本轮停加入，下轮再试", false, "阶段=runMemberFlow");
                return;
            }
            // orchardIndex 验证（XR 的 ib 做法）。验证失败时按 TEAM_JOIN_NOT_CONFIRMED 记。
            if (!refreshOrchardIndexSnapshot() || !teamInTeam) {
                OrchardLog.task("合种加入", Log.Bucket.PENDING, "加入后验证未入队，下轮再定");
                return;
            }
            OrchardLog.task("合种加入", Log.Bucket.SUCCESS, "已加入队伍");
        } catch (Throwable t) {
            Log.err(TAG, "runMemberFlow err:", t);
        }
    }

    /**
     * 重新拉 orchardIndex 并刷新快照（XR ta 的 ib 做法：建队/加入后验证 inTeam）。
     * 返回拉取是否成功（响应可用）。验证失败时不碰快照（不把轮首的有效快照清掉）。
     */
    private boolean refreshOrchardIndexSnapshot() {
        try {
            String resp = AntOrchardRpcCall.orchardIndex();
            if (resp == null || resp.isEmpty()) {
                return false;
            }
            JSONObject jo = new JSONObject(resp);
            if (!OrchardLog.resultCodeOk(jo)) {
                return false;
            }
            if (!jo.has("taobaoData")) {
                return false;
            }
            // 只刷新快照，不重复 Toast（handleTaobaoData 的 Toast 只在轮首跑一次）。
            parseTaobaoDataSnapshot(jo.optString("taobaoData", ""));
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "refreshOrchardIndexSnapshot err:", t);
            return false;
        }
    }

    /**
     * 农场施肥逻辑
     */
    private void orchardSpreadManure() {
        try {
            spreadLimitLoggedThisRun = false;
            spreadTreeGateLoggedThisRun = false;
            spreadShortageLoggedThisRun = false;
            spreadHappyPoint = -1;
            spreadWateringCost = -1;
            // 0.1917 P0-10：停用只在统计表里（会话级，收获时清空），不再每轮重置；
            // 本轮场景停用集与空表日志标志每轮清。
            spreadStoppedScenesThisRun.clear();
            spreadAllDisabledLoggedThisRun = false;
            spreadInterfaceThisTime = "ap";
            spreadUsedThisRound = 0;
            // 0.1944：20 倍用过标志与肥料不足标志每轮清（汇总行用）。
            spreadUsed20ThisRound = false;
            spreadShortageThisRound = false;
            // 0.1981：轮首先算施肥计划（只由配置目标定）+ 拉一次服务端剩余次数与肥料。
            // 计划：目标<200 → 批量上限=目标、无收尾；目标=200 → 批量上限 199、收尾一键 5 次（得 204）；
            // 目标>200 → 批量上限 199、收尾 20 次（得 219，失败回退 5 次得 204）。199 是分水岭：正常批量只浇到 199，
            // 剩 1 次时才收尾；浇到 200（剩 0）就没法收尾了。
            // 剩 0 次时整轮跳过（不进循环）；肥料不足只记标志、进循环由 canSpreadManure
            // 拦下来，轮末“肥料不足提前结束”汇总才能正常打出来。拉取失败不拦轮
            // （canSpreadManure 每轮现查，剩 0 即停）。
            Integer cfgCount = orchardSpreadManureCount.getValue();
            int cfgTarget = cfgCount == null ? 0 : Math.max(cfgCount, 0);
            if (cfgTarget < MAIN_SPREAD_DAILY_LIMIT) {
                spreadPlanBatchLimit = cfgTarget;
                spreadPlanFinalStep = 0;
            } else if (cfgTarget == MAIN_SPREAD_DAILY_LIMIT) { // =200
                spreadPlanBatchLimit = MAIN_SPREAD_DAILY_LIMIT - 1; // 199
                spreadPlanFinalStep = BATCH_SPREAD_SIZE; // 5
            } else { // >200
                spreadPlanBatchLimit = MAIN_SPREAD_DAILY_LIMIT - 1; // 199
                spreadPlanFinalStep = SPREAD_COUNT_20; // 20
            }
            // 轮首取数（2026-12-11）：开始行要报已施肥/需施肥/肥料/树等级，取数放方法作用域；
            // 拉取失败时对应项显示未知、不拦轮；只有确实读到剩 0 次才跳过。
            // 开始行走运行过程出口（OrchardLog.runtime）：配置项开始行由框架出。
            int planLeft = -1;
            int planHappy = -1;
            int planCost = -1;
            if (cfgTarget > 0) {
                try {
                    JSONObject planIdx = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
                    if (OrchardLog.resultCodeOk(planIdx)) {
                        JSONObject planInfo = planIdx.getJSONObject("farmMainAccountInfo");
                        planLeft = planInfo.getInt("wateringLeftTimes");
                        planHappy = Integer.parseInt(planInfo.getString("happyPoint"));
                        planCost = planInfo.getInt("wateringCost");
                    }
                } catch (Throwable ignored) {
                    // 轮首拉取失败不拦轮
                }
                // 施肥开始行（2026-12-11，替换上版简版计划行）：目标是实际设置值；
                // 已施肥 = 200 - 服务端剩余；本次需施肥 = 200 - 已施肥（上限 200，
                // 最后靠 +5/+20 冲到 204/219）；完成目标：设置 200 → 204，
                // 大于 200 → 219，其余按设置值；目标 219 才需要道具。
                int usedToday = planLeft >= 0 ? MAIN_SPREAD_DAILY_LIMIT - planLeft : -1;
                int needToday = planLeft >= 0 ? planLeft : -1;
                int doneTarget = cfgTarget == MAIN_SPREAD_DAILY_LIMIT ? MAIN_SPREAD_BURST_LIMIT
                        : (cfgTarget > MAIN_SPREAD_DAILY_LIMIT ? 219 : cfgTarget);
                String treeLevel = (spreadLastStageLevel >= 0 && spreadLastStagePercent >= 0)
                        ? spreadLastStageLevel + "级" + spreadLastStagePercent + "%" : "未知";
                OrchardLog.runtime("农场施肥计划：目标总次数" + cfgTarget + "次|已施肥" + (usedToday >= 0 ? usedToday + "次" : "未知")
                        + "|本次需施肥" + (needToday >= 0 ? needToday + "次" : "未知")
                        + "|肥料" + (planHappy >= 0 ? planHappy + "g" : "未知")
                        + "|果树" + treeLevel
                        + "|完成目标" + doneTarget + "次|" + (doneTarget == 219 ? "需要道具" : "不需要道具") + "]");
                if (planLeft == 0) {
                    // 提前 return 绕过了轮末兜底：这里出跳过最终行
                    OrchardLog.task("农场施肥", Log.Bucket.SKIPPED, "剩余0次，已达今日上限");
                    return;
                }
                if (planHappy >= 0 && planCost >= 0 && planHappy < planCost) {
                    // 肥料不足不直接 return：只记标志，让循环走一遍、canSpreadManure
                    // 拦下来，轮末“肥料不足提前结束”汇总才能正常打出来。
                    logSpreadShortage(planHappy, planCost);
                    spreadShortageThisRound = true;
                }
            }
            // 轮次上限兜底：每轮最多施肥一次，按「上限/批量步长 + 余量」估算并留足两场景的量
            final int MAX_SPREAD_ROUND = (MAIN_SPREAD_DAILY_LIMIT / BATCH_SPREAD_SIZE + 10) * 8;
            int round = 0;
            for (; round < MAX_SPREAD_ROUND; round++) {
                boolean hasSpread = false;
                boolean anySceneQualified = false;
                // 遍历可用场景进行施肥
                // 0.1922 P0-15：XR va [32] 只浇主场景，yeb 只走 Ia [80] 独立循环；
                // yeb 再进本循环会与 Ia 同轮双重施肥（配置次数 + totalSpreadChance）。
                for (PlantScene scene : PlantScene.getEntries()) {
                    if (scene == PlantScene.yeb) {
                        continue;
                    }
                    if (enableSceneList.contains(scene.name()) && orchardSpreadManureSceneList.contains(scene.name()) && targetSpreadTimes() > 0) {
                        anySceneQualified = true;
                        // 切换场景
                        if (!switchPlantScene(scene)) {
                            OrchardLog.runtime("农场施肥切换场景失败[" + scene.name() + "]（过程）");
                            continue;
                        }
                        // 检查是否可施肥
                        if (!canSpreadManure(scene)) {
                            continue;
                        }
                        // 执行施肥
                        if (doSpreadManure(scene)) {
                            hasSpread = true;
                            // 0.1884：浇后复查（XR va [32]：每次施肥成功、totalValue 更新后）。
                            // 收获失败 → 停掉本轮施肥循环（XR va：sa 失败即 return）。
                            if (!afterSpreadCheck()) {
                                // 收获失败停轮（收获那条已在 harvestTree 报失败）：
                                // 已经浇下去的次数是真浇了，不能跟着一起消失
                                OrchardLog.task("农场施肥",
                                        spreadUsedThisRound > 0
                                                ? Log.Bucket.SUCCESS : Log.Bucket.PENDING,
                                        "收获失败停轮，本轮已施肥 " + spreadUsedThisRound + " 次");
                                return;
                            }
                            break;
                        }
                    }
                }

                // 场景没对上（服务端未下发该场景/配置里没勾）时静默跳过，留一行便于定位
                if (!anySceneQualified) {
                    OrchardLog.runtime("农场施肥场景未启用：可用" + enableSceneList + "，配置" + orchardSpreadManureSceneList + "（过程）");
                }

                // 查询施肥活动奖励
                querySpreadManureActivity();

                // 等待间隔时间
                int interval = executeInterval.getValue() != null ? executeInterval.getValue() : 500;
                TimeUtil.sleep(interval);

                if (!hasSpread) {
                    break;
                }
            }
            if (round >= MAX_SPREAD_ROUND) {
                OrchardLog.runtime("农场施肥已达单轮循环上限" + MAX_SPREAD_ROUND + "，本轮停止（过程）");
            }
            // 0.1944：轮末汇总取代 0.1888 的复核行——复核的 [已用N/目标M] 是假数
            // （N=200-leftTimes，leftTimes 到 0 封顶，204/219 都显示成 200）；
            // 「实际」用 mod 自累计 spreadUsedThisRound（服务端没有该字段）。
            // 只在当轮施过肥或因肥料不足提前结束时打 1 行；没施肥的轮不打。
            if (spreadUsedThisRound > 0 || spreadShortageThisRound) {
                int target = targetSpreadTimes();
                // 2026-12-11：汇总行「配置」原来是封顶后的目标（min(设置,204)），设 219
                // 也显示 204，误导排查。改成原始设置 + 封顶后目标两栏都打。
                Integer cfgValue = orchardSpreadManureCount.getValue();
                int cfgSet = cfgValue == null ? 0 : Math.max(cfgValue, 0);
                String use20 = spreadUsed20ThisRound ? "20倍已用" : "20倍未用";
                String tree = (spreadLastStageLevel >= 0 && spreadLastStagePercent >= 0)
                        ? "|树" + spreadLastStageLevel + "级" + spreadLastStagePercent + "%" : "";
                // 0.1953：汇总行补“用肥量”——本次施肥次数 × 单次成本（g）。
                String usedGrams = (spreadWateringCost > 0)
                        ? "|用肥" + (spreadUsedThisRound * spreadWateringCost) + "g"
                        : "";
                if (spreadShortageThisRound) {
                    String remain = (spreadHappyPoint >= 0 && spreadWateringCost > 0)
                            ? "|剩余肥料" + spreadHappyPoint + "g/单次" + spreadWateringCost + "g" : "";
                    OrchardLog.task("农场施肥", Log.Bucket.PENDING,
                            "肥料不足提前结束：配置" + cfgSet + "，已施" + spreadUsedThisRound
                            + "次" + usedGrams + "，" + use20 + remain + tree);
                } else {
                    // 剩 N 次：重拉 orchardIndex 取服务端 wateringLeftTimes（到 0 封顶）；
                    // 失败时按配置-已用估算。
                    int leftTimes = -1;
                    try {
                        JSONObject idx = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
                        if (OrchardLog.resultCodeOk(idx)) {
                            leftTimes = idx.getJSONObject("farmMainAccountInfo").getInt("wateringLeftTimes");
                        }
                    } catch (Throwable ignored) {
                        // 复核失败不影响本轮结果
                    }
                    if (leftTimes < 0) {
                        leftTimes = Math.max(0, target - spreadUsedThisRound);
                    }
                    OrchardLog.task("农场施肥", Log.Bucket.SUCCESS,
                            "配置" + cfgSet + "，实际" + spreadUsedThisRound
                            + "次" + usedGrams + "，" + use20 + "，肥料充足" + tree + "，剩" + leftTimes + "次");
                }
            } else {
                // 没施肥也不是肥料不足：原因要写出来，光一个跳过数分不清
                // 是次数设成 0、场景没对上，还是无树/待收获被树状态门拦了
                Integer cfgValue = orchardSpreadManureCount.getValue();
                int cfgSet = cfgValue == null ? 0 : Math.max(cfgValue, 0);
                Log.taskSkipped("农场施肥", cfgSet <= 0
                        ? "每日次数设的是 0，本轮不施肥"
                        : !treeSeedPlanted ? "当前没种树，没法施肥"
                        : treeCanExchange && !treeReplantedThisRound
                        ? "树可兑换了、还没收获，不带着熟树施肥"
                        : spreadAllDisabledLoggedThisRun ? "施肥接口均低回报，今日停止施肥"
                        : spreadLimitLoggedThisRun ? "已达今天的施肥次数上限"
                        : "没有可施肥的场景（服务端没下发，或设置里没勾）");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardSpreadManure err:", t);
        }
    }

    /**
     * 0.1912 P0-6：XR Ua [20] 的 isWateringCount20（ha = ba > 200；ba 对应本 mod 的
     * 每日次数配置 orchardSpreadManureCount，见 spec-0.1912 §6：ba 来源 U-31 未完全证实，
     * 但该配置是 mod 施肥目标的唯一来源）。
     */
    private boolean isWateringCount20() {
        Integer limit = orchardSpreadManureCount.getValue();
        return limit != null && limit > MAIN_SPREAD_DAILY_LIMIT;
    }

    private static SpreadIfaceStats spreadStatsFor(String iface) {
        SpreadIfaceStats st = spreadStats.get(iface);
        if (st == null) {
            st = new SpreadIfaceStats();
            spreadStats.put(iface, st);
        }
        return st;
    }

    /** 未停用的接口数（XR va 的 l.length，即过滤后表长，供 budget 计算）。 */
    private static int enabledSpreadCount() {
        int n = 0;
        for (String id : SPREAD_IFACE_ORDER) {
            if (!spreadStatsFor(id).disabled) {
                n++;
            }
        }
        return n;
    }

    /** XR [26]：recentProgress 均值，空记 0。 */
    private static double spreadMeanScore(String iface) {
        SpreadIfaceStats st = spreadStatsFor(iface);
        if (st.recentProgress.isEmpty()) {
            return 0;
        }
        double sum = 0;
        for (double v : st.recentProgress) {
            sum += v;
        }
        return sum / st.recentProgress.size();
    }

    /**
     * 0.1917 P0-10：XR Ua [20]（left==1 && isWateringCount20 &&
     * allowItem20!==false && batchSizes 含 20 && happyPoint >= wateringCost*20）。
     * allowItem20 = !stats.item20Disabled（Va 的 [22] / Xa 的快照构造同形）。
     * ap 的 batchSizes 无 20，恒假——只有 tb 能命中。
     */
    private static boolean spreadUaEligible(String iface, int leftTimes, boolean count20,
            int happyPoint, int wateringCost) {
        if (leftTimes != 1 || !count20) {
            return false;
        }
        if (spreadStatsFor(iface).item20Disabled) {
            return false;
        }
        if (!"tb".equals(iface)) {
            return false; // batchSizes 含 20 的只有 tb（Sa，_eval_ off 733–740）
        }
        return happyPoint >= wateringCost * SPREAD_COUNT_20;
    }

    /**
     * 0.1917 P0-10：XR Va [29] 接口选择器（Sa 顺序 ap、tb）。
     * ① 过滤 disabled；② 快照非空时优先找满足 Ua 的接口；③ budget>0 时优先
     * sampleCount<budget，否则 sampleCount==0；④ budget==0 时按近期平均增益
     * 最高选（ties 留首个，[27] 严格大于才换）；⑤ _choice 挑战状态机：
     * 新最优立即切换并清零；挑战者需连续 3 次以超 10% 优势击败现任（或现任
     * hold<3、或现任分数<=0）才切换。无可用接口返回 null（调用方记 XR 的
     * “施肥接口均低回报，今日停止施肥！”）。
     */
    private static String selectSpreadInterface(int leftTimes, boolean count20,
            int happyPoint, int wateringCost, int budget) {
        ArrayList<String> enabled = new ArrayList<>();
        for (String id : SPREAD_IFACE_ORDER) {
            if (!spreadStatsFor(id).disabled) {
                enabled.add(id);
            }
        }
        if (enabled.isEmpty()) {
            return null;
        }
        for (String id : enabled) {
            if (spreadUaEligible(id, leftTimes, count20, happyPoint, wateringCost)) {
                return id;
            }
        }
        if (budget > 0) {
            for (String id : enabled) {
                if (spreadStatsFor(id).sampleCount < budget) {
                    return id;
                }
            }
            for (String id : enabled) {
                if (spreadStatsFor(id).sampleCount == 0) {
                    return id;
                }
            }
        }
        String best = enabled.get(0);
        for (String id : enabled) {
            if (spreadMeanScore(id) > spreadMeanScore(best)) {
                best = id;
            }
        }
        if (spreadChoiceId == null) {
            spreadChoiceId = best;
            spreadChoiceHold = 0;
            spreadChoiceChallenge = 0;
        }
        if (!enabled.contains(spreadChoiceId)) {
            spreadChoiceId = best;
            spreadChoiceHold = 0;
            spreadChoiceChallenge = 0;
            return best;
        }
        if (best.equals(spreadChoiceId)) {
            spreadChoiceChallenge = 0;
            return spreadChoiceId;
        }
        double current = spreadMeanScore(spreadChoiceId);
        double challenger = spreadMeanScore(best);
        if (spreadChoiceHold < SPREAD_HOLD_MIN || current <= 0
                || challenger < current * (1 + SPREAD_CHALLENGE_ADVANTAGE)) {
            spreadChoiceChallenge = 0;
            return spreadChoiceId;
        }
        spreadChoiceChallenge++;
        if (spreadChoiceChallenge >= SPREAD_CHALLENGE_WINS) {
            spreadChoiceId = best;
            spreadChoiceHold = 0;
            spreadChoiceChallenge = 0;
            return best;
        }
        return spreadChoiceId;
    }

    /**
     * 0.1917 P0-10：XR Wa [30] 统计更新（只由主场景成功施肥调，yeb 不进统计）。
     * sampleCount++；连续 2 次增量/count<=1 → 该接口 disabled=true（会话级内存，不写
     * TaskRecord——XR 的写盘分支是死代码，见 spec-0.1917 §1.8）；单次低增益只记警告
     * 不停用（2026-12-11 实测：tb 探针 totalValue 只 +1，紧接着的 5 次批每次都正常
     * +30，单次采样撞上读数滞后就误杀了 tb，而 20 次只有 tb 能出）；否则推入
     * recentProgress（上限 5，超了 shift），totalProgress/totalManure 累加，
     * 是当前 _choice 则 hold++。delta<0 时调用方不调（XR va：h<0 不调 Wa）。
     * 日志：XR 的 '单次肥料增益≤1，今日停用该接口' 在 XR 里永不打印（死分支），
     * mod 沿用既有观测行（去“本轮”二字，停用已是会话级），不是 XR 原文。
     */
    private static void recordSpreadSample(String iface, int delta, int count) {
        SpreadIfaceStats st = spreadStatsFor(iface);
        st.sampleCount++;
        if (count <= 0 || (double) delta / count <= SPREAD_LOW_GAIN) {
            st.lowGainStreak++;
            if (st.lowGainStreak < 2) {
                OrchardLog.runtime("农场施肥单次增益≤1（第1次，暂不停用" + iface + "接口，过程）");
            } else {
                st.disabled = true;
                OrchardLog.runtime("农场施肥单次增益≤1，停用" + iface + "接口（过程）");
            }
            return;
        }
        st.lowGainStreak = 0;
        st.recentProgress.addLast((double) delta / count);
        while (st.recentProgress.size() > SPREAD_RECENT_MAX) {
            st.recentProgress.removeFirst();
        }
        st.totalProgress += delta;
        st.totalManure += count;
        if (iface.equals(spreadChoiceId)) {
            spreadChoiceHold++;
        }
    }

    /**
     * 0.1917 P0-10：XR Xa [33] 批量判定。
     * probe 真 → 1；Ua 真 → 20；否则 (left>5||left==1) 且该接口 batchSizes
     * 含 5 且 happyPoint>=cost*5 → 5，否则 1。batchSizes：ap/tb 都有 5。
     */
    private static int decideSpreadCount(String iface, boolean probe, int leftTimes,
            boolean count20, int happyPoint, int wateringCost) {
        if (probe) {
            return 1;
        }
        // 0.1981：20 次只在收尾步就是 20 时才出（配置>200）。配置=200 的收尾是一键 5 次
        // （Ua 要求配置>200，200 本来就不命中，这里是双保险）。
        if (spreadPlanFinalStep == SPREAD_COUNT_20
                && spreadUaEligible(iface, leftTimes, count20, happyPoint, wateringCost)) {
            return SPREAD_COUNT_20;
        }
        // 0.1981：5 批只在不超批量上限时才出（已用+5<=批量上限），或剩 1 次时收尾
        // （配置>=200 的一键 5 次）。不拦上限会超目标（配置 100、已用 98 时旧逻辑
        // 仍出 5 批，浇成 103）。
        int usedToday = MAIN_SPREAD_DAILY_LIMIT - leftTimes;
        boolean fitsBatchLimit = spreadPlanBatchLimit >= 0
                && usedToday + BATCH_SPREAD_SIZE <= spreadPlanBatchLimit;
        if ((fitsBatchLimit || leftTimes == 1)
                && happyPoint >= wateringCost * BATCH_SPREAD_SIZE) {
            return BATCH_SPREAD_SIZE;
        }
        return 1;
    }

    /** XR va 的 A={}：清空接口统计（含 disabled 与 item20Disabled）；_choice 保持。 */
    private static void resetSpreadStats() {
        spreadStats.clear();
    }

    /**
     * 0.1912 P0-6：XR Qa [101]——兑换 watering_times_20 道具，返回可用 itemId，无则 null。
     * <p>① queryBagInfo；② itemList 找 itemCode=='watering_times_20'（[99]），有 id 则
     * 跳过兑换直查；无则 shopItemList 再找（[100]），有则 latour2 issue
     * （strategyCode 取背包响应顶层 shopStrategyCode）取内层 data.outerInstanceId；
     * ③ queryItem(itemId)，响应 data 为 null 即失败。任一步失败返回 null，
     * 调用方按 XR 置 item20Disabled 并改用普通批次（不拉黑、不记当日标记）。
     */
    private String exchangeWateringTimes20() {
        try {
            JSONObject bag = AntOrchardRpcCall.parseMtopData(AntOrchardRpcCall.queryBagInfo());
            if (bag == null) {
                OrchardLog.runtime("农场施肥20次道具：背包查询无响应（过程）");
                return null;
            }
            String itemId = findWateringItemId(bag.optJSONArray("itemList"));
            if (itemId == null) {
                JSONObject shopItem = findWateringItem(bag.optJSONArray("shopItemList"));
                if (shopItem == null) {
                    OrchardLog.runtime("农场施肥20次道具：背包无watering_times_20（过程）");
                    return null;
                }
                JSONObject benefitInfo = shopItem.optJSONObject("benefitInfo");
                String benefitCode = benefitInfo == null ? null : benefitInfo.optString("code", null);
                JSONObject issueData = AntOrchardRpcCall.parseMtopData(
                        AntOrchardRpcCall.issueFarmItem(bag.optString("shopStrategyCode", null), benefitCode));
                if (issueData == null) {
                    OrchardLog.runtime("农场施肥20次道具：兑换无响应（过程）");
                    return null;
                }
                // 0.1928：issue 响应是双层结构，parseMtopData 只解一层得到
                // {attributes, data, success}，outerInstanceId 在内层 data 里
                // （2026-12-06 RPC 桥实测：内层字段含 outerInstanceId）。
                // XR 的 Qa 能拿到是因为它的 Y 桥已解一层，Qa 再取一次 .data。
                JSONObject issueInner = issueData.optJSONObject("data");
                if (issueInner == null) {
                    Object innerRaw = issueData.opt("data");
                    if (innerRaw instanceof String) {
                        try {
                            issueInner = new JSONObject((String) innerRaw);
                        } catch (Throwable ignored) {
                            issueInner = null;
                        }
                    }
                }
                if (issueInner == null) {
                    OrchardLog.runtime("农场施肥20次道具：兑换响应无内层data（过程）");
                    return null;
                }
                itemId = issueInner.optString("outerInstanceId", null);
                if (itemId == null || itemId.isEmpty()) {
                    OrchardLog.runtime("农场施肥20次道具：兑换未返回outerInstanceId（过程）");
                    return null;
                }
                OrchardLog.runtime("农场施肥20次道具兑换成功（过程）");
            } else {
                OrchardLog.runtime("农场施肥20次道具背包已有（过程）");
            }
            JSONObject itemData = AntOrchardRpcCall.parseMtopData(AntOrchardRpcCall.queryFarmItem(itemId));
            if (itemData == null) {
                OrchardLog.runtime("农场施肥20次道具查道具无响应（过程）");
                return null;
            }
            return itemId;
        } catch (Throwable t) {
            Log.err(TAG, "exchangeWateringTimes20 err:", t);
            return null;
        }
    }

    /** 在 JSONArray 里找 itemCode=='watering_times_20' 的项，返回其 id（无 id 视同未找到）。 */
    private static String findWateringItemId(JSONArray items) {
        JSONObject item = findWateringItem(items);
        if (item == null) {
            return null;
        }
        String id = item.optString("id", null);
        return (id == null || id.isEmpty()) ? null : id;
    }

    /** 在 JSONArray 里找 itemCode=='watering_times_20' 的项（XR [99]/[100] 谓词）。 */
    private static JSONObject findWateringItem(JSONArray items) {
        if (items == null) {
            return null;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && "watering_times_20".equals(item.optString("itemCode"))) {
                return item;
            }
        }
        return null;
    }

    /**
     * 执行施肥操作（0.1917 P0-10：照 XR Va [29] 接口切换——选定接口优先，接口级
     * transport 失败则试另一接口（各一次）；两接口都失败时该场景本轮不再试
     * （XR va 的 execute 无数据即返回）；P03/P14 是场景级拒绝，不换接口。
     * 低增益停用只由 Wa 在 trySpreadWithInterface 里置（会话级），这里不置。
     */
    private boolean doSpreadManure(PlantScene scene) {
        String first = spreadInterfaceThisTime;
        String second = "tb".equals(first) ? "ap" : "tb";
        int r = trySpreadWithInterface(scene, first);
        if (r == SPREAD_OK) {
            return true;
        }
        if (r == SPREAD_SCENE_DEAD) {
            return false;
        }
        // 接口级 transport 失败：换另一接口再试一次（0.1888 的重试结构保留；是否可试读统计表）。
        if (!spreadStatsFor(second).disabled) {
            int r2 = trySpreadWithInterface(scene, second);
            if (r2 == SPREAD_OK) {
                return true;
            }
            if (r2 == SPREAD_SCENE_DEAD) {
                return false;
            }
        }
        // 两接口都 transport 失败（或另一接口已低增益停用、无可换）：XR va 在 execute
        // 无数据时直接返回——mod 等价物是该场景本轮不再试，避免无停用标志下的重试风暴。
        spreadStoppedScenesThisRun.add(scene.name());
        OrchardLog.runtime("农场施肥[" + scene.name() + "]接口均无响应，本轮不再试该场景（过程）");
        return false;
    }

    /** 0.1912 P0-6：XR va 原文行——20 次道具不可用，改用普通批次（同时置统计表 tb 项的
     * item20Disabled 并清本次 20 标志；调用方换另一接口以普通次数再试）。 */
    private static void markItem20Disabled() {
        spreadStatsFor("tb").item20Disabled = true;
        spreadCount20ThisTime = false;
        OrchardLog.runtime("农场施肥20次道具不可用，改用普通批次（过程）");
    }

    /**
     * 0.1953（用户 2026-12-08 17:56 定）：20 次失败后，跟兑换失败一样——
     * 在 tb 上重决策到普通批次（5 或 1）再试一次，不直接回 INTERFACE_FAILED 切 ap 单次。
     * 调用前已置 item20Disabled（Ua 已假），所以重决策永不回 20；防御性兜底仍保留。
     * 返回重决策的次数；调用方用该次数调一次 wateringMtop。
     */
    private int redecideSpreadCountAfter20() {
        int retryCount = decideSpreadCount("tb", false, spreadLeftTimesThisTime,
                isWateringCount20(), spreadHappyPoint, spreadWateringCost);
        if (retryCount == SPREAD_COUNT_20) {
            retryCount = 1; // 防御：重决策不应再回 20（Ua 已假）
        }
        spreadCount20ThisTime = false;
        spreadUseBatchThisTime = (retryCount == BATCH_SPREAD_SIZE);
        return retryCount;
    }

    /** 0.1917 P0-10：20 次道具是否不可用（XR A['tb'].item20Disabled；会话级内存，不进 TaskRecord，不每轮重置，收获时随统计表清空）。 */
    private static boolean isItem20Disabled() {
        return spreadStatsFor("tb").item20Disabled;
    }

    /**
     * 单接口施肥一次。返回 SPREAD_OK / SPREAD_INTERFACE_FAILED / SPREAD_SCENE_DEAD。
     * <p>日志照 XR 格式：芭芭农场💩&lt;A|T&gt;施肥&lt;n&gt;次[&lt;级&gt;级&lt;百分比&gt;%-&lt;totalValue&gt;]剩&lt;剩余&gt;次/&lt;肥料&gt;g
     * （A=ap RPC，T=tb mtop；剩余=目标-已用；肥料=响应 leftHappyPoint，无则用缓存）。
     */
    private int trySpreadWithInterface(PlantScene scene, String iface) {
        try {
            String sceneName = scene.name();
            boolean batch = spreadUseBatchThisTime;
            int count = spreadCount20ThisTime ? 20 : (batch ? BATCH_SPREAD_SIZE : 1);
            if (count == 20 && !"tb".equals(iface)) {
                // 防御：20 次只走 tb（XR 只有 tb 的 batchSizes 含 20）；ap 收到 20 标志是状态残留，退回单次。
                count = 1;
            }
            // 0.1981：删逐次“开始浇水”行（用户 2026-12-09：浇水过程中的日志不用输出，
            // 一轮 224 行刷屏）。只留轮末汇总与 20 次道具行。
            int newTotalValue = -1;
            int happyPoint = -1;
            // 0.1953：20 倍本次用的 itemId，失败诊断行里带上（看是哪个道具被拒）。
            // 2026-12-11：放方法作用域，轮末 20 次成功行也要用。
            String itemIdForLog = "";
            if ("tb".equals(iface)) {
                // 0.1912 P0-6：20 次时先走 Qa 兑换道具（XR [18] → Qa [101] → Ra [102]），
                // 再用 wateringMtopWithItem(itemId) 一次浇 20 次；Qa 失败或响应无数据时
                // 按 XR va 置 item20Disabled、改用普通批次（返回 INTERFACE_FAILED 换 ap 单次）。
                String mtopResp;
                if (count == 20) {
                    String itemId = exchangeWateringTimes20();
                    if (itemId == null) {
                        // 0.1944 改动 2：XR va [32] off 746-888——20 倍道具不可用时置
                        // item20Disabled、记一行，递归 va 重决策（Xa），而不是直接换接口单次。
                        // mod 等价物：置标志后重跑 decideSpreadCount（Ua 已假；left==1 落 5 批，
                        // 肥料不够 5 批成本时逐级退到 1 次，见 decideSpreadCount）；
                        // 用重决策的次数继续走 tb wateringMtop，不换接口、不返回 FAILED。
                        // probe 传 false：这是同一次浇水的重决策，不是新的采样探针。
                        markItem20Disabled();
                        count = redecideSpreadCountAfter20();
                        mtopResp = AntOrchardRpcCall.wateringMtop(count);
                    } else {
                        itemIdForLog = itemId;
                        mtopResp = AntOrchardRpcCall.wateringMtopWithItem(itemId);
                    }
                } else {
                    // tb 接口（XR Ra [102] mtop watering）：响应无抓包实证，防御解析。
                    // 无响应/解析失败/明确失败 → 本轮停用 tb（调用方换 ap）。
                    mtopResp = AntOrchardRpcCall.wateringMtop(count);
                }
                // 0.1953（用户 2026-12-08 17:56 定）：20 次浇水失败后，跟兑换失败一样——
                // 在 tb 上重决策到普通批次再试一次，不直接回 INTERFACE_FAILED 切 ap 单次。
                // 重试只发生一次（重决策的次数永不为 20）；重试的响应重新走下面的校验。
                boolean retried20 = false;
                JSONObject data = null;
                JSONObject tbStage = null;
                while (true) {
                    if (mtopResp == null || mtopResp.isEmpty()) {
                        if (count == 20) {
                            markItem20Disabled();
                            // 0.1953：20 倍浇水无响应时记原因，方便定位是网络/桥问题还是服务端拒。
                            OrchardLog.runtime("农场施肥20次浇水无响应（过程）");
                            if (!retried20) {
                                retried20 = true;
                                count = redecideSpreadCountAfter20();
                                itemIdForLog = "";
                                mtopResp = AntOrchardRpcCall.wateringMtop(count);
                                continue;
                            }
                        }
                        OrchardLog.runtime("农场施肥[tb]无响应（过程）");
                        return SPREAD_INTERFACE_FAILED;
                    }
                    data = AntOrchardRpcCall.parseMtopData(mtopResp);
                    if (data == null) {
                        if (count == 20) {
                            markItem20Disabled();
                            OrchardLog.runtime("农场施肥20次浇水响应解析失败（过程）");
                            if (!retried20) {
                                retried20 = true;
                                count = redecideSpreadCountAfter20();
                                itemIdForLog = "";
                                mtopResp = AntOrchardRpcCall.wateringMtop(count);
                                continue;
                            }
                        }
                        OrchardLog.runtime("农场施肥[tb]响应解析失败（过程）");
                        return SPREAD_INTERFACE_FAILED;
                    }
                    if (data.has("success") && !data.optBoolean("success", true)) {
                        if (count == 20) {
                            markItem20Disabled();
                            // 0.1953：20 倍被服务端拒时记码/描述，下次就知道是道具问题还是次数问题。
                            OrchardLog.runtime("农场施肥20次浇水被服务端拒绝（过程）：码"
                                    + data.optString("resultCode", "") + "，"
                                    + data.optString("resultDesc", "")
                                    + "#memo=" + data.optString("memo", ""));
                            if (!retried20) {
                                retried20 = true;
                                count = redecideSpreadCountAfter20();
                                itemIdForLog = "";
                                mtopResp = AntOrchardRpcCall.wateringMtop(count);
                                continue;
                            }
                        }
                        OrchardLog.runtime("农场施肥[tb]被服务端拒绝（过程）");
                        return SPREAD_INTERFACE_FAILED;
                    }
                    tbStage = data.optJSONObject("currentStage");
                    if (tbStage == null && count == 20) {
                        // 0.1980（D1 更正，用户 2026-12-09 定，取代 0.1979 的停轮做法）：
                        // 20 次浇完有数据、成功、但缺 currentStage 就是道具失败——标道具不可用，
                        // 退回一键 5 次（199+5=204，道具只试一次）。与上面无响应/解析失败/被拒
                        // 三处同款：重决策永不回 20（redecideSpreadCountAfter20 有兜底），补浇
                        // 的 5 次走完这轮循环就正常结束，不会再进 20 次分支。0.1979 回
                        // SPREAD_SCENE_DEAD 停在 199 是错的；0.1978 当成功走 SPREAD_OK
                        // 无限循环 251 次也是错的。
                        markItem20Disabled();
                        OrchardLog.runtime("农场施肥20次浇水无阶段信息（过程）：码"
                                + data.optString("resultCode", "") + "，"
                                + data.optString("resultDesc", ""));
                        if (!retried20) {
                            retried20 = true;
                            count = redecideSpreadCountAfter20();
                            itemIdForLog = "";
                            mtopResp = AntOrchardRpcCall.wateringMtop(count);
                            continue;
                        }
                        OrchardLog.runtime("农场施肥[tb]20次无阶段信息（过程）");
                        return SPREAD_INTERFACE_FAILED;
                    }
                    break;
                }
                // totalValue / 阶段信息若在响应里，取来做低增益判定与日志；没有则跳过（不猜）。
                // canExchange 读不到：lastSpreadCanExchange 保持上次 ap 值
                //（浇后复查用；纯 tb 轮次可能漏一次收获判定，下一轮 ap 会补上）。
                newTotalValue = spreadTotalValueFrom(data);
                happyPoint = data.optInt("leftHappyPoint", -1);
                if (tbStage != null) {
                    spreadLastStageLevel = tbStage.optInt("stageLevel", spreadLastStageLevel);
                    spreadLastStagePercent = tbStage.optInt("currentLevelProgressPercentage", spreadLastStagePercent);
                }
            } else {
                String wua = getWua();
                String result = AntOrchardRpcCall.orchardSpreadManure(sceneName, batch, wua);
                JSONObject jo = new JSONObject(result);
                String resultCode = jo.optString("resultCode", "");
                if ("P03".equals(resultCode) || "P14".equals(resultCode)) {
                    // 场景级拒绝（场景未就绪/摇钱树已达持仓金额上限）：不换接口、不记当日标记，本轮不再试该场景。
                    OrchardLog.runtime("农场施肥[" + sceneName + "]被服务端拒绝：" + jo.optString("memo", resultCode));
                    return SPREAD_SCENE_DEAD;
                }
                if (!OrchardLog.resultCodeOk(jo)) {
                    OrchardLog.runtime("农场施肥[ap]调用失败（过程）");
                    return SPREAD_INTERFACE_FAILED;
                }
                JSONObject taobaoData = new JSONObject(jo.getString("taobaoData"));
                // 0.1884：本次施肥响应的 canExchange（新鲜值，供浇后复查用；41 次午夜抓包里
                // taobaoData 顶层就有 canExchange）。
                lastSpreadCanExchange = taobaoData.optBoolean("canExchange", false);
                happyPoint = taobaoData.optInt("leftHappyPoint", -1);
                if (taobaoData.has("currentStage")) {
                    JSONObject stage = taobaoData.getJSONObject("currentStage");
                    newTotalValue = stage.optInt("totalValue", -1);
                    spreadLastStageLevel = stage.optInt("stageLevel", spreadLastStageLevel);
                    spreadLastStagePercent = stage.optInt("currentLevelProgressPercentage", spreadLastStagePercent);
                }
            }

            // 0.1917 P0-10：XR Wa [30]——只在读到 totalValue 且 delta>=0 时更新统计
            // （h<0 时 XR 不调 Wa）；主场景才进统计，yeb 不进（XR 的 Ia 不走 Va/Wa/Xa）。
            // 2026-12-11：delta 留给 tb 行用（本次成长值）。
            int spreadDelta = -1;
            if (newTotalValue >= 0) {
                spreadDelta = newTotalValue - fertilizerProgress;
                if (spreadDelta >= 0 && scene == PlantScene.main) {
                    recordSpreadSample(iface, spreadDelta, count);
                }
                fertilizerProgress = newTotalValue;
                // 0.1884：同步快照的 totalValue（ua 读的就是施肥后更新的 totalValue，XR va 行 642）。
                treeTotalValue = newTotalValue;
            }
            spreadUsedThisRound += count;
            if (count == SPREAD_COUNT_20) {
                spreadUsed20ThisRound = true; // 0.1944：汇总行用
            }
            int remaining = Math.max(0, targetSpreadTimes() - spreadUsedThisRound);
            int hp = happyPoint >= 0 ? happyPoint : spreadHappyPoint;
            String hpStr = hp >= 0 ? String.valueOf(hp) : "?";
            String tag = "tb".equals(iface) ? "T" : "A";
            // 0.1944：每批日志降级到 runtime.log（44 行/大轮 → 轮末汇总 1 行，见 orchardSpreadManure）。
            // 2026-12-11：tb 每次施肥附类型（普通/一键5次/+20道具）与本次成长值；20 次成功另打道具行。
            String typeLabel;
            if (count == SPREAD_COUNT_20) {
                typeLabel = "+20道具施肥";
            } else if (count == BATCH_SPREAD_SIZE) {
                typeLabel = "一键5次施肥";
            } else if (count == 1) {
                typeLabel = "普通施肥";
            } else {
                typeLabel = "一键" + count + "次施肥";
            }
            String growthLabel = "tb".equals(iface) && spreadDelta >= 0 ? "|成长+" + spreadDelta : "";
            if (spreadLastStageLevel >= 0 && spreadLastStagePercent >= 0 && newTotalValue >= 0) {
                OrchardLog.runtime("农场施肥" + tag + "施肥" + count + "次[" + ("tb".equals(iface) ? typeLabel + growthLabel + "|" : "")
                        + spreadLastStageLevel + "级"
                        + spreadLastStagePercent + "%-" + newTotalValue + "]剩" + remaining + "次/" + hpStr + "g");
            } else {
                OrchardLog.runtime("农场施肥" + tag + "施肥" + count + "次[剩" + remaining + "次/" + hpStr + "g]");
            }
            if (count == SPREAD_COUNT_20 && !itemIdForLog.isEmpty()) {
                OrchardLog.runtime("农场施肥20次道具使用成功（过程）"
                        + (spreadDelta >= 0 ? "，成长+" + spreadDelta : ""));
            }
            return SPREAD_OK;
        } catch (Throwable t) {
            Log.err(TAG, "trySpreadWithInterface err:", t);
            return SPREAD_INTERFACE_FAILED;
        }
    }

    /** 从 mtop watering 响应 data 里取 totalValue（currentStage.totalValue 优先，其次顶层 totalValue；都没有返回 -1）。 */
    private static int spreadTotalValueFrom(JSONObject data) {
        if (data == null) {
            return -1;
        }
        JSONObject stage = data.optJSONObject("currentStage");
        if (stage != null && stage.has("totalValue")) {
            return stage.optInt("totalValue", -1);
        }
        if (data.has("totalValue")) {
            return data.optInt("totalValue", -1);
        }
        return -1;
    }


    public String getWua() {
        if (wuaList == null) {
            try {
                String content = FileUtil.readFromFile(FileUtil.getWuaFile());
                if (content != null && !content.trim().isEmpty()) {
                    wuaList = content.split("\n");
                } else {
                    wuaList = new String[0];
                }
            } catch (Throwable ignored) {
                wuaList = new String[0];
            }
        }
        if (wuaList.length > 0) {
            // 修复：修正数组索引边界
            int index = RandomUtil.nextInt(0, wuaList.length);
            return wuaList[index];
        }
        return ""; // 返回空字符串而不是null
    }

    /** 服务端每日施肥次数名义上限（单次计，`wateringLeftTimes` 是剩余次数） */
    private static final int MAIN_SPREAD_DAILY_LIMIT = 200;

    /** 一键施肥一次顶 5 次（服务端按单次累加已施肥次数） */
    private static final int BATCH_SPREAD_SIZE = 5;

    /**
     * 利用边界漏洞可达的实际日上限：已施肥达 {@code MAIN_SPREAD_DAILY_LIMIT - 1}（199）次后，
     * 再用一次「一键5次」批量，服务端允许该批量 5 次全部生效，总次数 = 199 + 5 = 204。
     * 主场景与余额宝(yeb)场景通用。
     */
    private static final int MAIN_SPREAD_BURST_LIMIT = MAIN_SPREAD_DAILY_LIMIT - 1 + BATCH_SPREAD_SIZE; // 199 + 5 = 204

    /**
     * 「每日次数」折算成服务端的单次施肥次数目标，封顶漏洞可达上限 204。
     * <p>批量全自动（decideSpreadCount 判定），恰好推进到该目标。
     */
    private int targetSpreadTimes() {
        Integer limit = orchardSpreadManureCount.getValue();
        int times = limit == null ? 0 : Math.max(limit, 0);
        return Math.min(times, MAIN_SPREAD_BURST_LIMIT);
    }

    /** 肥料不足只播报一次：两个场景同池，另一个场景不再重复同一事实 */
    private static void logSpreadShortage(int happyPoint, int needCost) {
        if (spreadShortageLoggedThisRun) {
            return;
        }
        spreadShortageLoggedThisRun = true;
        OrchardLog.runtime("农场施肥肥料不足[" + happyPoint + "/" + needCost + "g]（过程）");
    }

    /** 树状态门只记一行/轮（0.1907，与 spreadLimitLoggedThisRun 同形）。 */
    private static void logSpreadTreeGate(String line) {
        if (spreadTreeGateLoggedThisRun) {
            return;
        }
        spreadTreeGateLoggedThisRun = true;
        OrchardLog.runtime("农场施肥" + line + "（过程）");
    }

    /**
     * 检查是否可以施肥
     */
    private boolean canSpreadManure(PlantScene scene) {
        // 0.1888：不再查 spreadManureLimit 当日标记（死刑标记已删；停用只在统计表里，
        // 见 spreadStats，Va 下一轮重选；收获时清空）。
        // 0.1912 P0-6：每轮决策先清 20 批标志，只由主场景的 Ua 判定重新置起。
        // 0.1922：yeb 不再走本函数（只走 Ia 直调），本行只防主场景内残留。
        spreadCount20ThisTime = false;
        // 0.1917 P0-10：该场景本轮两接口已均 transport 失败（XR va 的 return），不再试。
        if (spreadStoppedScenesThisRun.contains(scene.name())) {
            return false;
        }

        int limit = targetSpreadTimes();
        if (limit <= 0) {
            return false;
        }

        try {
            switch (scene) {
                case main:
                    // 0.1908：树状态门改查 treeSeedPlanted（seedName 非空才算有树）。
                    // 0.1907 查 treeHasSeed（seedStage != null 即 true），但没种树时
                    // 服务端照样返回空 seedStage {}，门一次都没拦住（0.1907 验证轮仍浇
                    // 400 次 tb）。treeHasSeed 定义不动（runSeedLifecycle 与自动换种
                    // 守卫还读它）。
                    if (!treeSeedPlanted) {
                        logSpreadTreeGate("无树跳过[main]#未种植");
                        return false;
                    }
                    // canExchange 腿：treeReplantedThisRound 豁免——收获后刚种下时快照还是
                    // 旧树的 canExchange=true，拦了会漏掉新树首轮施肥。门在 orchardSyncIndex()
                    // 之前：无树轮直接省一次 RPC，也省掉 ap 的 H14 失败 + tb 的盲目浇水。
                    if (treeCanExchange && !treeReplantedThisRound) {
                        logSpreadTreeGate("待收获跳过[main]#可兑换[" + treeSeedName + "]");
                        return false;
                    }
                    // 主场景施肥检查
                    JSONObject mainAccount = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
                    if (!OrchardLog.resultCodeOk(mainAccount)) {
                        return false;
                    }
                    JSONObject accountInfo = mainAccount.getJSONObject("farmMainAccountInfo");
                    int happyPoint = Integer.parseInt(accountInfo.getString("happyPoint"));
                    int wateringCost = accountInfo.getInt("wateringCost");
                    spreadHappyPoint = happyPoint;
                    spreadWateringCost = wateringCost;
                    int leftTimes = accountInfo.getInt("wateringLeftTimes");
                    int usedTimes = MAIN_SPREAD_DAILY_LIMIT - leftTimes;
                    // 0.1944：缓存服务端剩余次数，供 20 倍回退重决策用（见 trySpreadWithInterface）。
                    spreadLeftTimesThisTime = leftTimes;

                    // 0.1981：剩 0 次即停——服务端已无剩余，继续浇只会空转（0.1980 主应用实测：
                    // 剩 0 后 1 次浇水服务端回成功但不扣肥料、不记数，mod 却当成功累计，
                    // 直到 400 上限）。目标>200 时 usedTimes 最大只到 200，永远到不了 204，
                    // 所以「已用>=目标」拦不住，必须以剩 0 为准。
                    if (leftTimes <= 0) {
                        if (!spreadLimitLoggedThisRun) {
                            spreadLimitLoggedThisRun = true;
                            OrchardLog.runtime("农场施肥剩0次停止[已用" + usedTimes + "/目标" + limit + "]（过程）");
                        }
                        return false;
                    }
                    // 0.1917 P0-10：XR va [32] 入口门控——肥料不够单次、或已用>=目标时停
                    // （va off 8–25，门控在 Va 之前）。目标取配置上限 204 的 burst 目标（§4 偏差）。
                    if (happyPoint < wateringCost) {
                        logSpreadShortage(happyPoint, wateringCost);
                        spreadShortageThisRound = true; // 0.1944：汇总行用
                        return false;
                    }
                    if (usedTimes >= limit) {
                        if (!spreadLimitLoggedThisRun) {
                            spreadLimitLoggedThisRun = true;
                            OrchardLog.runtime("农场施肥已达次数上限[" + usedTimes + "/" + limit + "]（过程）");
                        }
                        return false;
                    }
                    // 0.1917 P0-10：Va [29] 选接口 → probe → Xa [33] 定批量。
                    // budget 用名义目标 min(配置,200)（XR 的 arg0 = min(ba,200)），不用 204。
                    int nominalTarget = Math.min(limit, MAIN_SPREAD_DAILY_LIMIT);
                    int nEnabled = enabledSpreadCount();
                    int budget = nEnabled == 0 ? 0 : Math.min(SPREAD_SAMPLE_BUDGET_MAX,
                            Math.max(0, nominalTarget - usedTimes) / nEnabled);
                    String iface = selectSpreadInterface(leftTimes, isWateringCount20(),
                            happyPoint, wateringCost, budget);
                    if (iface == null) {
                        // XR va：过滤后空表记 “施肥接口均低回报，今日停止施肥！”；mod 的循环
                        // 每轮都会调 canSpreadManure，每轮只记一行。
                        if (!spreadAllDisabledLoggedThisRun) {
                            spreadAllDisabledLoggedThisRun = true;
                            OrchardLog.runtime("农场施肥接口均低回报，今日停止施肥（过程，最终行见配置项收尾）");
                        }
                        return false;
                    }
                    // XR Xa 的 probe：Ua 命中时必假；否则采样预算未用完时真。
                    boolean probe = !spreadUaEligible(iface, leftTimes, isWateringCount20(), happyPoint, wateringCost)
                            && spreadStatsFor(iface).sampleCount < budget;
                    int count = decideSpreadCount(iface, probe, leftTimes, isWateringCount20(), happyPoint, wateringCost);
                    // Xa 的 20/5 分支自带肥料判据（够 20 倍 / 够 5 倍才返回该数）；count==1 时
                    // 只需单次余额，入口门控已验过（happyPoint >= wateringCost）。
                    spreadInterfaceThisTime = iface;
                    spreadUseBatchThisTime = count == BATCH_SPREAD_SIZE;
                    spreadCount20ThisTime = count == SPREAD_COUNT_20;
                    return true;

                // 0.1922 P0-15：case yeb 已删——XR va [32] 只浇主场景，yeb 施肥
                // 只走 Ia [80]（runYebTree，直调单次 RPC）；主循环也不再进 yeb。
                default:
                    return false;
            }
        } catch (Throwable t) {
            Log.err(TAG, "canSpreadManure err:", t);
            return false;
        }
    }

    /**
     * 切换种植场景
     */
    private boolean switchPlantScene(PlantScene scene) {
        try {
            String sceneName = scene.name();
            String result = AntOrchardRpcCall.switchPlantScene(sceneName);
            return OrchardLog.resultCodeOk(new JSONObject(result));
        } catch (Throwable t) {
            Log.err(TAG, "switchPlantScene err:", t);
            return false;
        }
    }

    /**
     * 0.1922 P0-15：XR W [81] 场景切换整函数（反汇编行 7342–7375）。
     * <p>W(scene, status='')：status == 'NOT_PLANTED' 调 openPlantScene，
     * 否则调 switchPlantScene；体 = "plantScene": "&lt;scene&gt;", + F() 缺省。
     * XR 不读返回值（恒返回 undefined）；本方法返回布尔仅供排障，
     * Ia 调用方一律忽略（与 XR 的 drop 语义一致）。
     */
    private boolean switchPlantSceneXr(String scene, String status) {
        try {
            String result;
            if ("NOT_PLANTED".equals(status)) {
                result = AntOrchardRpcCall.openPlantScene(scene);
            } else {
                result = AntOrchardRpcCall.switchPlantScene(scene);
            }
            return OrchardLog.resultCodeOk(new JSONObject(result));
        } catch (Throwable t) {
            Log.err(TAG, "switchPlantSceneXr err:", t);
            return false;
        }
    }

    /**
     * 0.1922 P0-15：XR Ia [80] 余额宝（金钱树）整函数（反汇编行 7127–7341；
     * 参数来源见 spec-0.1922 §5）。
     * <p>入口门控：小时 &gt;= 7（ca = new Date().getHours()，_eval_ 行 10822–10824；
     * mod 在调用时取当前小时，XR 是加载时取值，见 spec §6 U-10b）且当日未记
     * yebTreeTalk 才继续；isRealName mod 无等价布尔，不设此门（与 P0-12
     * ZHIMA 同类明示偏差，见 spec §4）。aa = getBoolean(50004)（余额宝种树）。
     * <p>aa 假：当前已是 yeb 才 W('main') 切回，否则不做、不置标志。aa 真：
     * 当前非 yeb → W('yeb', yebSceneStatus)；重拉 orchardIndex，失败 →
     * W('main') 并返回（不置标志）；循环 totalSpreadChance 次直调单次施肥
     * （不走 Va/Wa/Xa，useBatchSpread:false 显式发，失败即停循环）；
     * 循环结束 W('main')；revenueNotReceived 为真则直接 trigger 领收益
     * （不查 revenuePage）；末尾置当日 yebTreeTalk 标志
     * （XR 末尾 expand='yebTreeTalk' 的 mod 等价物）。
     */
    private void runYebTree() {
        // △余额宝种树：弹窗未选整段不跑（含切回 main 的收尾，选别的 unit 不动场景）；
        // 选中但开关关着记跳过说明，强制不绕开关；7 点门与当日标记同样不绕
        if (!unitSelected(orchardYebTree)) {
            return;
        }
        boolean yebEnabled = switchOn(orchardYebTree);
        if (popupRound() && !yebEnabled) {
            Log.configItemSkipped("余额宝种树", "orchardYebTree", "需先开开关：余额宝种树 | 开启");
            return;
        }
        // 三道门原来全是静默返回：7 点前的轮次、今天跑过之后的每一轮、
        // 开关关着的账号，余额宝配置项一律「未上报」，三种情况分不出来
        if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 7) {
            if (yebEnabled) {
                Log.configItemSkipped("余额宝种树", "orchardYebTree", "7 点后才跑，本轮还没到时间");
            }
            return;
        }
        if (limitFlagToday("yebTreeTalk")) {
            if (yebEnabled) {
                Log.configItemSkipped("余额宝种树", "orchardYebTree", "今天已经跑过了");
            }
            return;
        }
        JSONObject indexResp = orchardIndexRespThisRound;
        String currentScene = indexResp != null ? indexResp.optString("currentPlantScene", "") : "";
        if (!yebEnabled) {
            // XR aa 假分支（偏移 452–470）：已是 yeb 才切回 main，否则不做；不置标志。
            // 开关关着不登记配置项（关着不记），切场景这个收尾动作照做
            if ("yeb".equals(currentScene)) {
                switchPlantSceneXr("main", "");
            }
            return;
        }
        Log.configItem("余额宝种树", "orchardYebTree",
                () -> runYebTreeInner(indexResp, currentScene));
    }

    private void runYebTreeInner(JSONObject indexResp, String currentScene) {
        try {
            if (indexResp == null) {
                Log.taskPending("余额宝种树", "本轮没拿到农场首页响应，不知道当前场景，下轮再试");
                return;
            }
            String yebStatus = "";
            JSONObject yebActivity = indexResp.optJSONObject("yebSceneActivityInfo");
            if (yebActivity != null) {
                yebStatus = yebActivity.optString("yebSceneStatus", "");
            }
            if (!"yeb".equals(currentScene)) {
                switchPlantSceneXr("yeb", yebStatus);
            }
            JSONObject jo;
            try {
                jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            } catch (Throwable t) {
                switchPlantSceneXr("main", "");
                Log.taskPending("余额宝种树", "切到余额宝后查首页失败，下轮再试");
                return;
            }
            if (!OrchardLog.resultCodeOk(jo)) {
                switchPlantSceneXr("main", "");
                Log.taskPending("余额宝种树", "切到余额宝后首页没回数据（"
                        + MessageUtil.readableReason(jo) + "），下轮再试");
                return;
            }
            // totalSpreadChance：yebScenePlantInfo.plantProgressInfo.totalSpreadChance，
            // 缺失按 0（02:00 活体包 16:26:46：scene=yeb 时该字段=3；scene=main 时
            // yebScenePlantInfo 缺失）。revenueNotReceived 同样读 yebScenePlantInfo
            // （不是 yebSceneActivityInfo 的同名字段）。
            JSONObject yebPlant = jo.optJSONObject("yebScenePlantInfo");
            int totalSpreadChance = 0;
            boolean revenueNotReceived = false;
            if (yebPlant != null) {
                JSONObject progress = yebPlant.optJSONObject("plantProgressInfo");
                if (progress != null) {
                    totalSpreadChance = progress.optInt("totalSpreadChance", 0);
                }
                revenueNotReceived = yebPlant.optBoolean("revenueNotReceived", false);
            }
            // 循环合并计数：几次机会是同一个内部任务，段尾一行最终结果，不按次拆
            int yebSpreadDone = 0;
            boolean yebSpreadStopped = false;
            for (int i = 0; i < totalSpreadChance; i++) {
                String resp = AntOrchardRpcCall.orchardSpreadManureYeb(getWua());
                boolean ok = false;
                try {
                    ok = resp != null && !resp.isEmpty()
                            && OrchardLog.resultCodeOk(new JSONObject(resp));
                } catch (Throwable ignored) {
                    ok = false;
                }
                if (!ok) {
                    // 这一格机会没浇下去就停（行为照旧），前面浇成的写进最终行详情
                    yebSpreadStopped = true;
                    OrchardLog.runtime("余额宝施肥第" + (i + 1) + "次没成功，本轮停（过程）");
                    break;
                }
                yebSpreadDone++;
                OrchardLog.runtime("余额宝施肥第" + (i + 1) + "次已确认（过程）");
            }
            if (totalSpreadChance > 0) {
                OrchardLog.task("余额宝施肥",
                        yebSpreadStopped ? Log.Bucket.PENDING : Log.Bucket.SUCCESS,
                        "机会" + totalSpreadChance + "次，浇成" + yebSpreadDone + "次"
                                + (yebSpreadStopped ? "，中途没成功停下，下轮再试" : ""));
            }
            switchPlantSceneXr("main", "");
            if (revenueNotReceived) {
                triggerYebMoneyTreeOnce();
            }
            if (Log.currentScopeEmpty()) {
                Log.taskSkipped("余额宝种树", "今天没有施肥机会，也没有未领的收益");
            }
            Status.flagToday("yebTreeTalk", userId);
        } catch (Throwable t) {
            Log.err(TAG, "runYebTree err:", t);
        }
    }

    /**
     * 查询施肥活动奖励
     */
    private void querySpreadManureActivity() {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            if (OrchardLog.resultCodeOk(jo) && jo.has("spreadManureActivity")) {
                JSONObject activity = jo.getJSONObject("spreadManureActivity");
                JSONObject stage = activity.getJSONObject("spreadManureStage");
                if ("FINISHED".equals(stage.getString("status"))) {
                    String sceneCode = stage.getString("sceneCode");
                    String taskType = stage.getString("taskType");
                    // 0.1885：丰收礼包领奖也计入本轮汇总。
                    roundTasks++;
                    String result = AntOrchardRpcCall.receiveTaskAward(sceneCode, taskType);
                    JSONObject awardJo = new JSONObject(result);
                    if (OrchardLog.resultCodeOk(awardJo)) {
                        int awardCount = awardJo.getInt("incAwardCount");
                        OrchardLog.task("丰收礼包::" + sceneCode + "::" + taskType,
                                "丰收礼包", Log.Bucket.SUCCESS,
                                "获得" + awardCount + "g肥料（克数取领奖响应）");
                        roundManure += awardCount;
                        roundSuccess++;
                        Log.addReward("肥料g", awardCount);
                    } else {
                        // 领奖收口：先按列表复核"已领到"，未确认才交自动拉黑
                        boolean confirmed = TaskAward.confirmReceivedOrBlackList("丰收礼包",
                                k -> probeSpreadManureStageStatus(), taskType, "丰收礼包",
                                () -> MessageUtil.checkResultCodeAndMarkTaskBlackList(
                                        "AntOrchardTaskList", "丰收礼包", awardJo),
                                msg -> OrchardLog.result(msg + "（克数未确认，不计收益）"));
                        if (!confirmed) {
                            OrchardLog.task("丰收礼包::" + sceneCode + "::" + taskType,
                                    "丰收礼包", Log.Bucket.PENDING,
                                    "领奖未确认（" + MessageUtil.readableReason(awardJo)
                                            + "），下轮再定");
                        } else {
                            Log.reportTask("丰收礼包::" + sceneCode + "::" + taskType, true);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySpreadManureActivity err:", t);
        }
    }

    /**
     * 农场任务列表处理
     * <p>0.1914 P0-7：照 XR za [60]——每遍全量重跑；本遍无任何任务成功（!b）
     * 且遍数 &lt;4 才重拉，最多 5 遍/4 次重拉。XR 是递归 za(a+1)，mod 用等价的
     * depth 循环（省栈，语义相同）。旧 0.1868⑥“无条件重拉 1 次、只补新 taskId”
     * 整段删除：全量重跑是它的超集（新 taskId 在重拉遍的全表里自然会被处理，
     * 已做过的由既有守卫跳过）。
     */
    private void orchardListTask() {
        try {
            // 0.1944：5 遍合轮末 1 行（原每遍 1 行「第N遍#任务M#成功有/无#重拉/停」+ 拉取失败行）。
            int listPasses = 0;
            int listLastTaskCount = 0;
            boolean listAnySuccess = false;
            boolean listAnyPullFail = false;
            for (int depth = 0; depth < 5; depth++) {
                int passNo = depth + 1;
                boolean passSuccess = false;
                int taskCount = 0;
                JSONObject jo = null;
                try {
                    String result = AntOrchardRpcCall.orchardListTask();
                    jo = new JSONObject(result);
                } catch (Throwable t) {
                    Log.err(TAG, "orchardListTask err:", t);
                }
                listPasses = passNo;
                if (jo != null && OrchardLog.resultCodeOk(jo)) {
                    if (depth == 0) {
                        boolean inTeam = jo.optBoolean("inTeam", false);
                        OrchardLog.runtime(inTeam ? "当前为合种模式（过程）" : "当前为普通单人模式（过程）");
                    }

                    // 0.1916 P0-9：jb [64]——回访奖励（za 里拉取成功后、任务循环前；
                    // 门控读本遍响应的 signTaskInfo.currentSignItem，signed==true 或
                    // 不存在时不执行；重拉每遍都调，见 za off 112 与 spec-0.1916 §1.6）。
                    JSONObject signTaskInfo = jo.optJSONObject("signTaskInfo");
                    receiveOrchardVisitAward(signTaskInfo == null ? null : signTaskInfo.optJSONObject("currentSignItem"));

                    // 处理签到任务（首遍后由 Status 当日标记挡住，见 spec-0.1914 §1.6）。
                    if (jo.has("signTaskInfo")) {
                        handleSignTask(jo.getJSONObject("signTaskInfo"));
                    }

                    // 处理任务列表（TODO 分发 + FINISHED 就地领奖，见 handleTaskList；
                    // 0.1887：照 XR U [61] 每做完一个就地领奖，不再先报完再统一 triggerTbTask 扫尾）。
                    JSONArray taskArray = jo.optJSONArray("taskList");
                    if (taskArray != null) {
                        taskCount = taskArray.length();
                        passSuccess = handleTaskList(taskArray);
                    }
                } else {
                    // 拉取失败 / 响应无 taskList：XR 里 c=null → taskList=[] →
                    // b=false → 照样重拉（spec-0.1914 §1.3/§1.5），不是直接结束。
                    // 0.1944：不逐遍打行，轮末汇总里带「#拉取失败有」。
                    listAnyPullFail = true;
                }
                listLastTaskCount = taskCount;
                if (passSuccess) {
                    listAnySuccess = true;
                }
                if (passSuccess || depth >= 4) {
                    break;
                }
            }
            // 0.1944：清单轮末汇总 1 行（取代每遍的「第N遍」行）。
            OrchardLog.runtime("农场清单本轮共" + listPasses + "遍，任务" + listLastTaskCount
                    + "个，进展" + (listAnySuccess ? "有" : "无")
                    + (listAnyPullFail ? "，有拉取失败" : "") + "（过程汇总）");
            // 三段全空时的原因在这里定：清单压根没拉到，跟清单拉到了但都做完了，
            // 是两回事，兜底行不能都写成「没有可做的任务」
            orchardListEmptyReason = listAnyPullFail && listLastTaskCount == 0
                    ? "任务清单没拉到（" + listPasses + " 遍都失败或响应里没有任务列表），其余入口也没下发任务"
                    : listLastTaskCount == 0
                    ? "服务端本轮没下发农场任务，其余入口也没任务"
                    : "清单里 " + listLastTaskCount + " 个任务都已完成、已领奖或不归农场做，其余入口也没新任务";

            // 本轮新上报的游戏任务上报那一刻已落盘登记（recordGameReport），
            // 这里只留一行交代；核对在下轮分发前做，距上报满 20 分钟才定论。
            if (!gameReportedThisRound.isEmpty()) {
                OrchardLog.runtime("肥料任务游戏上报推迟核对["
                        + String.join("、", gameReportedThisRound.values())
                        + "]，满20分钟后清单再定（过程）");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardListTask err:", t);
        }
    }

    /**
     * 处理签到任务
     */
    private void handleSignTask(JSONObject signInfo) {
        // 已签当日标记：农场任务✓强制选中绕过，服务端 signed 回读兜底不重复签
        if (doneToday("orchardSign", orchardListTask)) {
            return;
        }

        try {
            JSONObject currentSign = signInfo.getJSONObject("currentSignItem");
            if (currentSign.getBoolean("signed")) {
                Status.flagToday("orchardSign", userId);
                OrchardLog.task("七天签到", Log.Bucket.SKIPPED, "今日已签到");
                return;
            }

            // 执行签到
            // 0.1885：七天签到也计入本轮汇总。
            roundTasks++;
            String result = AntOrchardRpcCall.orchardSign();
            JSONObject signJo = new JSONObject(result);
            if (OrchardLog.resultCodeOk(signJo)) {
                JSONObject newSignInfo = signJo.getJSONObject("signTaskInfo").getJSONObject("currentSignItem");
                int continuousDays = newSignInfo.getInt("currentContinuousCount");
                int award = newSignInfo.getInt("awardCount");
                OrchardLog.task("七天签到", Log.Bucket.SUCCESS,
                        "第" + continuousDays + "天，获得" + award + "g肥料（克数取签到响应）");
                roundManure += award;
                roundSuccess++;
                Status.flagToday("orchardSign", userId);
                Log.addReward("肥料g", award);
            } else if ("H85".equals(signJo.optString("resultCode"))) {
                // 列表 signed=false 但服务端已签（H85 重复签到）：按今日已签处理，
                // 打当日标记记跳过，不进异常（2026-12-25）
                Status.flagToday("orchardSign", userId);
                OrchardLog.task("七天签到", Log.Bucket.SKIPPED, "今日已签到（服务端 H85 重复签到）");
            } else {
                // 签到请求发出去了、服务端明确没认：失败最终行+诊断，下轮还会再试
                OrchardLog.fail("七天签到", "七天签到", "七天签到", "orchardSign",
                        signJo, "本轮停签到，下轮再试", false, "阶段=handleSignTask");
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleSignTask err:", t);
        }
    }

    /**
     * 处理一遍任务列表。
     *
     * @return 0.1914 P0-7：本遍有无 XR-U-真成功（任一任务领奖成功，或列表核对确认
     * 有任务翻 FINISHED）——照 XR za [60] 的 b，供 orchardListTask 决定停/重拉。
     * 分发成功但任务未翻 FINISHED 不算成功（XR 的 U 在该情形返回 false）。
     */
    private boolean handleTaskList(JSONArray taskArray) {
        boolean anySuccess = false;
        claimOkThisPass = false;
        try {
            // 2026-12-18：游戏上报核对挪到分发前、拿本遍清单做（版 C）。
            // 满阈值的那一轮不会先报一次才熔断；距上报不到 20 分钟的原样保留，
            // 分发那边见条目就不重报
            verifyPendingGameReports(taskArray);
            for (int i = 0; i < taskArray.length(); i++) {
                JSONObject jo = taskArray.getJSONObject(i);
                String taskStatus = jo.getString("taskStatus");
                if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                    continue;
                }

                String groupId = jo.optString("groupId", "");
                JSONObject displayConfig = jo.optJSONObject("taskDisplayConfig");
                String title = displayConfig != null ? displayConfig.optString("title", "未知任务") : "未知任务";

                // 0.1887：照 XR U [61]，已是 FINISHED 的任务就地领奖（上一轮完成未领 /
                // 别处完成），不经过黑名单——XR 无黑名单，旧 triggerTbTask 扫尾也不查
                // 黑名单；领到即一条完成日志，领不到走 TaskAward 兜底。
                if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                    claimTaskAwardInline(jo, title, jo.optString("taskId", ""), true);
                    continue;
                }

                // 跳过黑名单任务
                // 0.1944：按「首次记 + 变化记 + 汇总数」约定，首遍记 1 次，后 4 遍静默。
                if (AntOrchardTaskList.getValue().contains(title)) {
                    String key = jo.optString("taskId", title);
                    if (logSkipOncePerRound("blacklist:" + title,
                            "[" + title + "]黑名单任务，不做（过程）", false)) {
                        OrchardLog.task(key, "[" + title + "]", Log.Bucket.SKIPPED, "黑名单任务，不做");
                    } else {
                        Log.reportTask(key, Log.Bucket.SKIPPED);
                    }
                    continue;
                }

                if (TaskStatus.TODO.name().equals(taskStatus)) {
                    // 底线：交易/支付类任务一律不申报、一次即**永久**拉黑。
                    // taskId 与 groupId 都查（服务端两处键名不统一：ORCHARD_NORMAL_CHONGZHI9 /
                    // ORCHARD_NCLY_CHARGE1_XDDQ 这类"充值"任务正是靠这两个键识别的）。
                    if (TaskAlternative.isTransactionTask(jo.optString("taskId"))
                            || TaskAlternative.isTransactionTask(groupId)) {
                        MessageUtil.MarkTaskBlackListPermanent("AntOrchard", "AntOrchardTaskList",
                                "农场肥料任务", title, jo.optString("taskId"), groupId);
                        roundBlacklisted++;
                        OrchardLog.task(jo.optString("taskId"), "[" + title + "]",
                                Log.Bucket.SKIPPED, "交易/履约类不申报，已永久拉黑");
                        continue;
                    }
                    // 本日已按列表核对通过：不再重复上报（省一轮全量重做）。
                    // 但**多次任务**（rightsTimes < rightsTimesLimit）还有剩余次数时不能跳过——
                    // 否则当天只做成第一次就卡住，永远推不满。
                    int rightsTimes = jo.optInt("rightsTimes", 0);
                    int rightsTimesLimit = jo.optInt("rightsTimesLimit", 0);
                    boolean exhausted = rightsTimesLimit > 0 && rightsTimes >= rightsTimesLimit;
                    if (exhausted && TaskAlternative.verifiedToday(jo.optString("taskId"))) {
                        continue;
                    }
                    // 0.1871③：计数移到 finishOrchardTask 里（标题取到后才计），
                    // 无标题/无显示配置的任务不产生日志行，不应计入本轮。
                    if (!finishOrchardTask(jo)) {
                        continue;
                    }
                    TimeUtil.sleep(500);
                }
            }
            // 本日已完成的不再重复上报：静默（每轮恒定的状态，模块汇总行已交代本轮跑过）。
            // 首轮做成时的「肥料任务🧾完成[…]第N次」由 finishTaskTwice 打，那才是结果，照常保留。
            // 核对本轮已触发的结果（响应不可信，以任务列表为准）
            if (verifyPendingTasksByList()) {
                anySuccess = true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleTaskList err:", t);
        }
        if (claimOkThisPass) {
            anySuccess = true;
        }
        return anySuccess;
    }

    /**
     * 完成农场任务。
     * 0.1871③：本方法先做标题门控与计数——标题取不到的任务不产生日志行，不计入
     * 本轮（记一行跳过便于追踪）；标题能取到才计入（此后各分支都会产生日志行）。
     * 内层返回后若任务未进入任何待核对/已完成/拉黑状态，补一条了结行并交任务
     * 列表核对，避免任务只留一条 🔗 行就挂在「待定」里（如淘宝生活失败后兜底
     * 分支静默返回的 去淘宝农场得肥料，16:10 轮次 farm.log 实证）。
     */
    private boolean finishOrchardTask(JSONObject task) {
        String title;
        String taskId;
        try {
            // 0.1938：清单用的展示标题（正式 title 在 GKQDRW 检查后才取，
            // 这里先用 opt 安全读一次；取不到就用 taskId 兜底）。
            String displayTitle = task.optString("taskId");
            JSONObject displayConfig0 = task.optJSONObject("taskDisplayConfig");
            if (displayConfig0 != null && !displayConfig0.optString("title", "").isEmpty()) {
                displayTitle = displayConfig0.optString("title");
            }
            // 0.1886：ANTFARM_* 是庄园任务（漏进农场清单，如 ANTFARM_COLLECT_MANURE
            // 收集肥料），农场不处理，静默跳过不记日志不计数；庄园模块另行处理。
            // 0.1895 修正：农场任务自己的 taskId 也可以是 ANTFARM_ORCHARD_*
            // （逛一逛支付宝会员 ANTFARM_ORCHARD_NORMAL_HUIYUAN、逛一逛点淘
            // ANTFARM_ORCHARD_NORMAL_DIANTAO_CH、天天分享得肥料 ANTFARM_ORCHARD_P2P_SHARER），
            // 0.1886 的无条件前缀拦截把它们也静默跳过了（farm.log 0 行）。改：只跳过
            // 不含 ORCHARD 的 ANTFARM_*（即真正的庄园漏网任务，如 ANTFARM_COLLECT_MANURE）。
            if (task.optString("taskId").startsWith("ANTFARM_")
                    && !task.optString("taskId").contains("ORCHARD")) {
                // 0.1938：不支持的任务清单——庄园任务漏进农场清单（其他，归属庄园）。
                UnsupportedTaskCollector.record(ModelGroup.FARM.getCode(), "饲料任务",
                        UnsupportedTaskCollector.keyForTask(task.optString("taskId")),
                        displayTitle, UnsupportedTaskCollector.REASON_OTHER,
                        "庄园任务漏进农场清单，农场不处理（庄园模块处理）");
                return false;
            }
            // 0.1890：去庄园喂鸡（ORCHARD_NORMAL_MYZY_ZHRW）是庄园任务漏进农场清单，
            // XR 的农场也不做它（XR farm.log 0 条）；农场不处理、不拉黑，静默跳过，
            // 庄园模块另行处理。注意：同家族的「逛一逛蚂蚁庄园」（MYZY_FWRW 等）是
            // 浏览任务，正常做，只跳过喂鸡这一个 taskId。
            if ("ORCHARD_NORMAL_MYZY_ZHRW".equals(task.optString("taskId"))) {
                // 0.1938：不支持的任务清单——喂鸡（其他，归属庄园）。
                UnsupportedTaskCollector.record(ModelGroup.FARM.getCode(), "饲料任务",
                        UnsupportedTaskCollector.keyForTask(task.optString("taskId")),
                        displayTitle, UnsupportedTaskCollector.REASON_OTHER,
                        "庄园任务漏进农场清单，农场不做（庄园模块处理）");
                return false;
            }
            // 0.1890：合种/帮帮种多人施肥（groupId ORCHARD_TEAM_SPREAD_PERSON，
            // taskId ORCHARD_TEAM_SPREAD_PERSON_N）是多人计数任务，XR 的 U 里没有任何
            // 分支能主动做它（kb/TAB3/四段全败——无 targetUrl、无游戏 type、无
            // spaceCodeFeeds）；XR 是等队友施肥满 N 人、任务翻 FINISHED 后在 FINISHED
            // 路领奖（triggerTbTask，+500g）。mod 的 TODO 路失败与 XR 一致，错的是
            // 失败之后：XR 永不拉黑、每遍重拉等它翻；mod 一轮失败就拉黑，之后队友浇满
            // 了也永远不再看它。改：TODO 时静默跳过，不调 finishOrchardTaskInner、不记
            // pending、不拉黑、不计数；FINISHED 时 handleTaskList 的 FINISHED 路
            // （绕过黑名单）就地领奖 +500g。注意：跳过不等于放弃——任务还在清单里，
            // 每轮都看一眼，翻了就领。
            if ("ORCHARD_TEAM_SPREAD_PERSON".equals(task.optString("groupId"))
                    || task.optString("taskId").startsWith("ORCHARD_TEAM_SPREAD_PERSON_")) {
                // 0.1938：不支持的任务清单——合种多人（待定：等队友施肥满 N 人后领奖）。
                UnsupportedTaskCollector.record(ModelGroup.ORCHARD.getCode(), "合种",
                        UnsupportedTaskCollector.keyForTask(task.optString("taskId")),
                        displayTitle, UnsupportedTaskCollector.REASON_PENDING,
                        "等队友施肥满 N 人后领奖；TODO 时不做");
                return false;
            }
            // 0.1894：金豆任务去金豆夺宝攒3000豆（goldenbean_receive3000bean）是 ob side
            // effect 完成型——它是进度任务（taskProgress=3000/taskRequire=3000），XR 的
            // U 通用分支四段对它全堵死（handleTask 无 token/sceneCode/taskType；V 不认；
            // 悬浮球 URL 无 trafficDriverId/channelTaskPassThrough；xlight 无
            // spaceCodeFeeds），失败是预期的；XR 全脚本无黑名单、永不拉黑，靠 ob 跑金豆
            // 功能后服务端把任务标 FINISHED（见 spec-0.1894 §1.8/§2；11:52 轮已证实
            // +1000g）。TODO 时静默跳过，不调 finishOrchardTaskInner、不记 pending、
            // 不拉黑、不计数；FINISHED 时 handleTaskList 的 FINISHED 路（绕过黑名单）
            // 就地领奖。豁免按 taskId 列（完成机制是任务固有的，不是参数提取问题）。
            // 0.1895：ORCHARD_NORMAL_JINDOUDUOBAO（金豆夺宝）与
            // ORCHARD_NORMAL_ZHIMAXINYONG_JINDOU_NEW（芝麻金豆）已从本表移出——它俩是
            // 普通 VISIT 任务、无进度字段，side effect 不翻它们，改走
            // KB_VISIT_FINISH_TASK_IDS 直调 finishTask（见 finishOrchardTaskInner）。
            if (GOLDENBEAN_SIDE_EFFECT_TASK_IDS.contains(task.optString("taskId"))) {
                // 0.1938：不支持的任务清单——金豆 3000（待定：等服务端翻 FINISHED 后领奖）。
                UnsupportedTaskCollector.record(ModelGroup.GOLDENBEANS.getCode(), "任务",
                        UnsupportedTaskCollector.keyForTask(task.optString("taskId")),
                        displayTitle, UnsupportedTaskCollector.REASON_PENDING,
                        "进度任务，等服务端翻 FINISHED 后领奖");
                return false;
            }
            // 0.1897：砸蛋2次得500肥料（ORCHARD_NCLY_ZADAN2_500）是 Da 砸蛋 side effect
            // 完成型——玩小游戏赚砸蛋机会（Da [73] mb/nb→handleGame）→砸蛋（Da
            // smashedGoldenEgg）→任务翻 FINISHED（taskProgress 0/2→2/2）→就地领 +500g。
            // XR 的 U 对它四段全败（见 spec-0.1897 §2：handleTask 无 URL；V→
            // handleGame(undefined) 落到悬浮球亦 false；悬浮球无参数；xlight 无
            // spaceCodeFeeds），XR farm.log 0 条完成、XR 自己 12-02/12-03 清单里也是
            // TODO——XR 也不走 U 做它。0.1890 的无 targetUrl 拦截把它挡在 U 门外是对的
            // （不进 handleTask、不拉黑），但「下轮再试」是误导——U 里没有任何一步能
            // 改变它的状态，每轮 1 行跳过日志纯属噪音（12-04 一天 40 行）。改：按
            // 0.1894 金豆 side effect 同款豁免——TODO 时静默跳过，不调
            // finishOrchardTaskInner、不记 pending、不拉黑、不计数；FINISHED 时
            // handleTaskList 的 FINISHED 路（绕过黑名单）就地领奖。注意：蛋链本身仍被
            // 4007 挡住（见 spec-0.1897 §5），本豁免只修分发、不产蛋。
            if (ORCHARD_EGG_SIDE_EFFECT_TASK_IDS.contains(task.optString("taskId"))) {
                return false;
            }
            // 0.1888：助农刮刮乐（GKQDRW_*，drawScene=ORCHARD_GOODS_DRAW）由抽抽乐专线
            // orchardChouChouLe() 的 qa [108] 路处理（querySupportAgriActivity + 抽奖），
            // 不走任务列表分发；静默跳过不记日志不计数、不拉黑——完成标准是
            // “阶段奖励已领 + 抽奖已做”，不是任务翻 FINISHED（XR 自己完成它也未证实）。
            JSONObject taskBaseInfo = task.optJSONObject("taskBaseInfo");
            if (task.optString("taskId").startsWith("GKQDRW_")
                    || "ORCHARD_GOODS_DRAW".equals(task.optString("drawScene"))
                    || (taskBaseInfo != null && "ORCHARD_GOODS_DRAW".equals(taskBaseInfo.optString("drawScene")))) {
                return false;
            }
            if (!task.has("taskDisplayConfig")
                    || !task.getJSONObject("taskDisplayConfig").has("title")) {
                // 0.1944 A 类：固定跳过首遍记 1 次，后 4 遍静默（本轮已记标志，按任务 key）。
                logSkipOncePerRound("notitle:" + task.optString("taskId"),
                        "无标题任务缺少显示配置，不计入本轮（过程）");
                return false;
            }
            title = task.getJSONObject("taskDisplayConfig").getString("title");
            taskId = task.optString("taskId");
        } catch (Throwable t) {
            Log.err(TAG, "finishOrchardTask err:", t);
            return false;
        }
        int blacklistedBefore = roundBlacklisted;
        Boolean dispatched = finishOrchardTaskFused(task, title, taskId);
        if (dispatched == null) {
            if (roundLoggedKeys.add("finalskip:" + taskId)) {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SKIPPED,
                        "当日熔断或还在游戏核对窗里，本轮不分发");
            } else {
                Log.reportTask(taskId, Log.Bucket.SKIPPED);
            }
            return false;
        }
        boolean ok = dispatched;
        if (ok) {
            // 0.1887：照 XR U [61]，分发成功就地领奖（内联 triggerTbTask），
            // 一条任务一条完成日志，不再等扫尾 sweep。领奖失败（任务还没翻转，
            // 如游戏上报需厂商回传）不阻塞：任务仍在待核对，由
            // verifyPendingTasksByList 定论；下轮任务变 FINISHED 时就地领。
            // Fa（orchardLazyIndexTask）直接调内层、不走这里，故不受影响（b=false）。
            if (claimTaskAwardInline(task, title, taskId, false)) {
                // 当场领到了就不必再核对：留着条目会被核对再记一次成功（双计）
                pendingVerifyTasks.remove(taskId);
                pendingVerifyNoBlacklist.remove(taskId);
                pendingVerifyBlacklistEligible.remove(taskId);
                gameReportedThisRound.remove(taskId);
                removePendingGameReport(taskId);
            }
        }
        boolean resolved = pendingVerifyTasks.containsKey(taskId)
                || gameReportedThisRound.containsKey(taskId)
                || loadPendingGameReports().containsKey(taskId)
                || noUrlSkippedTasks.contains(taskId)
                || TaskAlternative.verifiedToday(taskId)
                || roundBlacklisted > blacklistedBefore
                || AntOrchardTaskList.getValue().contains(title);
        if (!resolved) {
            OrchardLog.runtime("[" + title + "]本轮未进入待核对，交任务列表核对（过程）");
            // 分类不明时按原规则；已标不拉黑的保持不拉黑
            putPendingVerify(taskId, title, !pendingVerifyNoBlacklist.contains(taskId));
        }
        if (pendingVerifyTasks.containsKey(taskId) || gameReportedThisRound.containsKey(taskId)) {
            // 定论在核对处（TaskAlternative 同键状态转移），这里先占待处理
            Log.reportTask(taskId, Log.Bucket.PENDING);
        } else if (noUrlSkippedTasks.contains(taskId)) {
            if (logSkipOncePerRound("nourl-final:" + taskId,
                    "[" + title + "]无 targetUrl（过程）", false)) {
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SKIPPED,
                        "无 targetUrl，非浏览任务，本轮不做");
            } else {
                Log.reportTask(taskId, Log.Bucket.SKIPPED);
            }
        }
        return ok;
    }

    /**
     * 熔断外壳下沉（2026-12-18）：主清单、Ca taskInfo、Fa 懒加载三个调用方都过这里。
     * <p>原先熔断只接在主清单的 finishOrchardTask 上，注释写着要治 ZHTC0，可 ZHTC0
     * 是 Fa 懒加载入口、直调内层，恰好不在守的门里（每轮 1 次、内层恒 false，
     * 12-17 报 38 次，冰河登录 312 条大半是它和招募）。Ca 同理。
     * <p>返回 null = 本轮不分发（已熔断，或游戏上报距上次不到 20 分钟）；
     * 否则是内层结果，失败在这里计熔断（同轮去重，一轮多遍只计一次）。
     * 厂商上报成功但进度不翻转的那种失败内层回 true、这里计不到，由
     * {@link #verifyPendingGameReports} 在核对处计——两个计数点共用同一个熔断键。
     * <p>领奖不在这道门里：各入口 FINISHED 都排在调用本方法之前。
     */
    private Boolean finishOrchardTaskFused(JSONObject task, String title, String taskId) {
        PendingGameReport pending = loadPendingGameReports().get(taskId);
        if (pending != null && System.currentTimeMillis() - pending.reportedAt < GAME_VERIFY_INTERVAL_MS) {
            logSkipOncePerRound("gamewindow:" + taskId,
                    "[" + title + "]游戏已上报、还在核对窗里，本轮不重报（过程）", false);
            return null;
        }
        String failKey = "farmTaskFail:" + taskId;
        if (Status.getIntFlagToday(failKey) >= FUSE_LIMIT) {
            logSkipOncePerRound("circuit:" + taskId,
                    "[" + title + "]今日已失败" + FUSE_LIMIT + "轮，当日跳过（过程）", false);
            return null;
        }
        roundTasks++;
        boolean ok = finishOrchardTaskInner(task, title, taskId);
        if (!ok) {
            countFuseOncePerRound(failKey);
        }
        return ok;
    }

    /**
     * finishOrchardTask 的内层：照 XR AntOrchard.js U [61] 的分发形状（0.1882 手术式移除
     * TaskCompletionRouter 后，AntOrchard 自己直接分发；路由器只剩这一个调用方，价值已尽）。
     * <p>TODO 分支按判断顺序，先中先走：
     * <ol>
     *   <li>A1/A2/A3/f：actionType ∈ TRIGGER 家族、taskId ∈ da（趣头条）、taskId 含时长、
     *       groupId == DENGHUO_ORDER，且 taskId ∉ ea（金豆 3000）→ kb（finishTaskTwice）
     *       循环 m 次，一次失败即停；全部成功才算分支成功。ea 是 kb 的<b>排除条件</b>不是分支——
     *       报告初版与任务指令里的“B 金豆 3000→kb”都是错的（U 行 207–222：taskId ∈ ea → 跳过 kb）。
     *       0.1895：taskId ∈ KB_VISIT_FINISH_TASK_IDS（金豆夺宝/芝麻金豆）也进 kb——
     *       金豆夺宝有 XR 抓包证明服务端接受直调 finishTask（2026-12-03 10:51:50，+300g），
     *       芝麻金豆按同型类推。0.1923：点淘与 104322 已移出本表；KB 任务不再豁免
     *       pendingVerify，失败由列表核对（仍 TODO 则自动拉黑），见 spec-0.1923 §1.4。</li>
     *   <li>C：taskId == ORCHARD_NORMAL_TAB3 → prize.trigger。</li>
     *   <li>D：通用分支（taskDisplayConfig 非空）：handleTask → V（悬浮球 1 次 + 游戏上报）
     *       → 悬浮球（m 次）→ xlight 兜底 lb。lb 的结果按 XR 被丢弃——即使 xlight 做成了，
     *       U 也返回 false，由下一轮拉表定论（任务进 pendingVerify）。0.1890：删掉
     *       0.1889 的 2.5 段（主清单 CHOUCHOULE_GAME 直调 finish）——Bb 的直调只对
     *       第二清单实例有效，主清单实例会被服务端 400000057 拒绝（12-04 实证）。</li>
     * </ol>
     * 0.1887：领奖改 XR U [61] 式就地领——分发成功后由调用方 finishOrchardTask
     * 立即调 claimTaskAwardInline 内联领奖（DENGHUO_ORDER 除外），领到即一条
     * 「完成[标题]+Xg」日志；Fa（orchardLazyIndexTask）直接调本方法、不走
     * finishOrchardTask，故不内联领奖（U 的 b=false），由 Fa 自己重拉核对。
     * <p>响应成功 ≠ 服务端已推进：各分支成功后只进 pendingVerify / 游戏待核对表（落盘），
     * 内联领奖失败不阻塞，由 verifyPendingTasksByList 用任务列表定论。
     */
    private boolean finishOrchardTaskInner(JSONObject task, String title, String taskId) {
        try {
            String actionType = task.optString("actionType", "");
            String sceneCode = task.optString("sceneCode");
            String groupId = task.optString("groupId", "");
            JSONObject tdc = task.optJSONObject("taskDisplayConfig");
            int m = remainingTimes(task);

            // A1/A2/A3/f：kb 循环（U 行 128–258）。ea 是排除条件，不是分支。
            // 0.1895：KB_VISIT_FINISH_TASK_IDS（金豆夺宝/芝麻金豆）也进 kb——
            // 金豆夺宝有 XR 抓包证明服务端接受直调 finishTask，芝麻金豆同型类推。
            // 0.1923：点淘与 104322 已移出本表；KB 任务不再豁免 pendingVerify。
            boolean kbEntry = (TRIGGER_ACTION_TYPES.contains(actionType)
                    || ORCHARD_NORMAL_QUTOUTIAOXCX.equals(taskId)
                    || DURATION_PATTERN.matcher(taskId).find()
                    || DENGHUO_ORDER_GROUP.equals(groupId)
                    || KB_VISIT_FINISH_TASK_IDS.contains(taskId))
                    && !GOLDENBEAN_3000_TASK_ID.equals(taskId);
            if (kbEntry) {
                // 0.1911：KB 表命中的任务打一行 taskId + 任务顶层 sceneCode（farm 日志），
                // 验证 KB 路径是否走通；复核 00:26 的空 sceneCode 之用（那行打的是
                // browse.sceneCode，不是任务顶层 sceneCode）。
                // 0.1944：该复核已完成，KB 直调行删除（完成行已含结果）。
                int remain = m;
                boolean allOk = true;
                while (remain > 0) {
                    String via = finishTaskTwice(sceneCode, title, taskId);
                    if (via == null) {
                        allOk = false;
                        break;
                    }
                    // 0.1887：kb 逐次成功不再单记行——领到后调用方只打一条「完成[标题]+Xg」
                    //（XR U 式）；失败由 finishTaskTwice 记行。
                    putPendingVerify(taskId, title, true);
                    remain--;
                    TimeUtil.sleep(500);
                }
                // XR：k = (m <= 0)。循环跑满（或 m 本来就 ≤0）→ 分支成功；中途失败 → 返回 false，
                // 任务已在 pendingVerify 里（0.1890：kb 失败不直接拉黑，照 XR 的静默失败），
                // 由列表核对定论。
                // 0.1923：取消 0.1895 的 KB 豁免——KB 任务（现只剩金豆夺宝/芝麻金豆）失败后
                // 也留在 pendingVerify 里，由列表核对定论（仍 TODO 则自动拉黑；黑名单机制本身
                // 不动，见 spec-0.1923 §1.4）。成功时同样留在待核对里，列表确认翻转后计 confirmed。
                return allOk;
            }

            // C：TAB3 → prize.trigger（U 行 261–306）。
            if (ORCHARD_NORMAL_TAB3.equals(taskId)) {
                String resp = AntOrchardRpcCall.prizeTrigger(taskId);
                boolean ok = false;
                try {
                    ok = resp != null && !resp.isEmpty() && OrchardLog.success(new JSONObject(resp));
                } catch (Throwable ignored) {
                }
                if (ok) {
                    // 0.1887：prize.trigger 成功不再单记行——领到后调用方只打一条「完成[标题]+Xg」。
                    putPendingVerify(taskId, title, true);
                    return true;
                }
                OrchardLog.runtime("[" + title + "] prize.trigger 未成功，结果以任务列表为准（过程）");
                // 无响应不拉黑；服务端回了拒绝才走原拉黑（2026-12-22 失败分类）
                putPendingVerify(taskId, title, resp != null && !resp.isEmpty());
                return false;
            }

            // D：通用分支（U 行 309–565）。tdc 为空 → XR 返回 false。
            if (tdc == null || tdc.length() == 0) {
                OrchardLog.runtime("[" + title + "]无任务显示配置，结果以任务列表为准（过程）");
                // 没发任何请求，不拉黑（2026-12-22）
                putPendingVerify(taskId, title, false);
                return false;
            }
            String targetUrl = HandleTaskCall.extractTaskUrl(task);
            // 0.1890：无 targetUrl 的任务不要进 handleTask——handleTask 第一步就是
            // 取 URL，没有 URL 的任务（合种/帮帮种多人施肥、天天分享得肥料）根本不是
            // 浏览任务，进 handleTask 是分发错误，四段回落全失败后会被拉黑。跳过即定论
            // （记入 noUrlSkippedTasks，不进 pendingVerify、不拉黑），下轮清单里还在就
            // 再试。注：CHOUCHOULE_GAME 任务都有 targetUrl（SGBHSD 有 URL，只是无
            // sceneCode），不受此拦截影响；砸蛋2次得500肥料（ORCHARD_NCLY_ZADAN2_500）
            // 0.1897 已在 finishOrchardTask 作 Da side effect 豁免，不到这里。
            if (targetUrl == null || targetUrl.isEmpty()) {
                noUrlSkippedTasks.add(taskId);
                // 0.1944 A 类：固定跳过首遍记 1 次，后 4 遍静默（本轮已记标志，按任务 key）。
                logSkipOncePerRound("nourl:" + taskId,
                        "[" + title + "]无 targetUrl，不进 handleTask（过程）");
                return false;
            }
            // 1. handleTask（XR 取 tdc.targetUrl；mod 的 extractTaskUrl 是 0.1866 的四位置并集，
            //    含 tdc.targetUrl，保留——严格超集，不丢 XR 的取值）。
            HandleTaskCall.Result browse = HandleTaskCall.completeBrowseTask(task);
            if (browse.success) {
                // 0.1887：handleTask 成功不再单记行——领到后调用方只打一条「完成[标题]+Xg」。
                TaskAlternative.markVerifiedToday(taskId);
                putPendingVerify(taskId, title, true);
                return true;
            }
            // 0.1944 B 类：失败任务首次记全套（含原因），同一任务一轮内重复分发只记轮末汇总 1 行。
            logFarmOncePerRound("handlefail:" + taskId,
                    "肥料任务🔗handleTask[" + title + "]#taskId=" + taskId
                    + "#taskSceneCode=" + sceneCode
                    + "#sceneCode=" + browse.sceneCode
                    + "#淘宝生活=" + (browse.taobaoLife ? "是" : "否")
                    + "#失败（" + browse.reason + "）");
            // 2026-12-22 失败分类：四段里只要有一段真发了请求且被服务端/厂商明确拒绝，
            // 才许进自动拉黑；全程缺参/无响应/游戏无通道只当天熔断、记跳过。
            boolean blacklistEligible = browse.failKind == HandleTaskCall.FailKind.REJECTED;
            // 悬浮球只有 URL 带 driverId/passThrough 才真发请求，缺参返回 false 不算被拒
            boolean floatingAttempted = hasFloatingBallParams(targetUrl);
            // 2. V：悬浮球 1 次 + 游戏上报（V [62]）。
            if (floatingBall(targetUrl, 1, title)) {
                // 0.1887：悬浮球成功不再单记行——领到后调用方只打一条「完成[标题]+Xg」。
                putPendingVerify(taskId, title, true);
                return true;
            }
            if (floatingAttempted) {
                blacklistEligible = true;
            }
            MiniGameReporter.Result gr = reportGameByType(tdc, targetUrl, title, ModelGroup.ORCHARD.getCode());
            if (gr != null) {
                if (gr.ok) {
                    OrchardLog.runtime("肥料任务厂商上报[" + title + "]进度"
                            + gr.done + "/" + gr.need + "，结果以任务列表为准（过程）");
                    recordGameReport(taskId, title, task.optInt("rightsTimes", 0));
                    // 0.1938：不支持的任务清单——上报成功即完成，轮末从清单里摘掉。
                    UnsupportedTaskCollector.markDone(UnsupportedTaskCollector.keyForGame(appIdFromUrl(targetUrl)));
                    return true;
                }
                // 0.1944 B 类：上报失败首次记，重复分发只记轮末汇总。
                logSkipOncePerRound("gamereport:" + taskId,
                        "[" + title + "]厂商上报未完成（" + gr.reason + "），走原有流程（过程）");
                // unsupported=游戏无通道（没发上报）、skipped=材料不足等预期状态，均不拉黑；
                // 真上报了没进展才算被拒
                if (!gr.unsupported && !gr.skipped) {
                    blacklistEligible = true;
                }
            }
            // 0.1890：删掉 0.1889 的 2.5 段（主清单 CHOUCHOULE_GAME 直调 finish）。
            // 挖 XR 的 U 分支证实：Bb [110] 的直调只对第二清单实例有效（taskType =
            // CHOUCHOULE_GAME_<CODE>_30s，sceneCode = ANTORCHARD_DRAW_TIMES_TASK）；
            // 主清单实例（ORCHARD_NCLY_ZHTC0_SGBHSD，sceneCode = ANTFARM_ORCHARD_TASK_V2）
            // 是另一个任务实例，服务端按实例校验，直调被 400000057「任务实例无效且不可以
            // 直接完成」拒绝（12-04 00:01:39 实证）。U 里也没有 ORCHARD_NCLY_ZHTC0_*
            // 的分支——主清单这类任务走通用四段原样，失败进 pendingVerify 由列表核对，
            // 与 XR 的 U 行为一致。chouChouLeGameTaskType 保留给第二清单（secondListTaskFinish
            // 的 V 段 / Bb 路）用，不再用于主清单。
            // 3. U 的悬浮球（m 次，try/catch 包裹，异常 → false；U 行 379–439）。
            if (m > 0 && floatingBall(targetUrl, m, title)) {
                // 0.1887：悬浮球成功不再单记行——领到后调用方只打一条「完成[标题]+Xg」。
                putPendingVerify(taskId, title, true);
                return true;
            }
            // 4. xlight 兜底 lb（U 行 520–565）：结果按 XR 被丢弃——即使做成了也返回 false，
            //    由下一轮拉表定论；任务进 pendingVerify。
            String spaceCodeFeeds = HandleTaskCall.urlParam(targetUrl, "spaceCodeFeeds");
            if (xlightFallback(spaceCodeFeeds, sceneCode, taskId, title)) {
                blacklistEligible = true;
            }
            // 0.1944 B 类：四段回落首次记，重复分发只记轮末汇总。
            logSkipOncePerRound("fallback:" + taskId,
                    "[" + title + "]四段回落均未完成，结果以任务列表为准（过程）");
            // 0.1938：不支持的任务清单——四段回落均未完成，进待核对（待定）。
            // 失败详情带 handleTask 的原因（补充⑤）。browse 在本方法内已声明（上文）。
            UnsupportedTaskCollector.record(ModelGroup.ORCHARD.getCode(), "主清单",
                    UnsupportedTaskCollector.keyForTask(taskId), title,
                    UnsupportedTaskCollector.REASON_PENDING,
                    "四段回落均未完成（handleTask：" + browse.reason + "）");
            putPendingVerify(taskId, title, blacklistEligible);
            return false;
        } catch (Throwable t) {
            Log.err(TAG, "finishOrchardTask err:", t);
            return false;
        }
    }

    /**
     * 0.1889：取抽奖次数类游戏任务的 taskType（XR Bb [110] 的直调 finish 用）。
     * 0.1890：只用于第二清单（secondListTaskFinish 的 V 段 / Bb 路）——主清单
     * 不再直调（Bb 的直调只对第二清单实例有效，主清单实例会被服务端 400000057 拒绝）。
     * 来源优先级：① targetUrl 参数（iepTaskType → taskType → third_task_type，
     * {@link HandleTaskCall#taskTypeFromUrl}，XR 顺序）；② 任务顶层 taskType 字段。
     * ③ 任务数据里都没有时，从 taskId 派生：主清单任务 ORCHARD_NCLY_ZHTC0_&lt;CODE&gt;
     * 的尾段即游戏代码；第二清单实测（2026-12-02 05:01:31 listTaskantorchard，
     * sceneCode ANTORCHARD_DRAW_TIMES_TASK）里同款游戏的 taskType 是
     * CHOUCHOULE_GAME_&lt;CODE&gt;_30s（SGBHSD、SJWY 均为 _30s），故拼
     * CHOUCHOULE_GAME_&lt;CODE&gt;_30s。注意：_30s 只对这两个已实证的游戏成立；
     * ZJD5000 在第二清单里是无后缀的 CHOUCHOULE_GAME_ZJD5000（Bb 本来就跳过它），
     * 若它出现在主清单，派生出的 _30s 形式是错的——finish 会被服务端拒绝，
     * 任务落回 pendingVerify，与今天的行为一致，不拉黑。主清单任务对象本身
     * 没有顶层 taskType 字段（8 份 XR orchardListTask 响应全都没有），所以
     * ①② 取不到时只能靠 ③；不要凭空拼别的后缀。
     */
    private String chouChouLeGameTaskType(JSONObject task, String targetUrl) {
        String fromUrl = HandleTaskCall.taskTypeFromUrl(targetUrl);
        if (fromUrl != null && !fromUrl.isEmpty()) {
            return fromUrl;
        }
        String top = task.optString("taskType", "");
        if (!top.isEmpty()) {
            return top;
        }
        String id = task.optString("taskId", "");
        if (id.startsWith("ORCHARD_NCLY_ZHTC0_")) {
            String code = id.substring("ORCHARD_NCLY_ZHTC0_".length());
            if (!code.isEmpty()) {
                return "CHOUCHOULE_GAME_" + code + "_30s";
            }
        }
        return null;
    }

    /**
     * 剩余次数 m = (rightsTimesLimit||1) − (rightsTimes||0)（XR U/kb/tb 三处一致）。
     * mod 的 extend 回落保留：顶层无 rightsTimesLimit 时读 extend.rightsTimesLimit（字符串）。
     */
    private static int remainingTimes(JSONObject task) {
        int rightsTimes = task.optInt("rightsTimes", 0);
        int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
        JSONObject extend = task.optJSONObject("extend");
        if (extend != null && rightsTimesLimit <= 0) {
            String limitStr = extend.optString("rightsTimesLimit", "");
            if (!limitStr.isEmpty()) {
                try {
                    rightsTimesLimit = Integer.parseInt(limitStr);
                } catch (Exception ignored) {
                    OrchardLog.runtime("rightsTimesLimit 非法，按单档处理: " + limitStr);
                }
            }
        }
        int limit = rightsTimesLimit > 0 ? rightsTimesLimit : 1;
        return Math.max(0, limit - rightsTimes);
    }

    /**
     * V [62] 的游戏上报一步（不含悬浮球）：type 须为 nongchangleyuan/goldenbean/zmxy_jdrwlb；
     * 其余 type 返回 null。
     * <p>zmxy_jdrwlb（0.1883）：走 MiniGameReporter.queryGameComponentTask（XR GameTask.js
     * jb [408] 原样），返回 &gt; 0 即 ok（证书数/已领奖数），0 则失败、调用方落到下一段回落。
     * <p>返回 null = 不是游戏任务 / 不在表里；否则返回上报结果（调用方按 ok 与否记行）。
     * 0.1885：不再传 {@code format}——登录与上报的格式由各厂商的适配器各自决定
     * （见 MiniGameVendorReporter 顶部注册表与 spec-0.1885 §1）。
     */
    private MiniGameReporter.Result reportGameByType(JSONObject tdc, String targetUrl, String title, String module) {
        String type = tdc == null ? "" : tdc.optString("type", "");
        if ("zmxy_jdrwlb".equals(type)) {
            int done = MiniGameReporter.queryGameComponentTask(targetUrl);
            if (done > 0) {
                return MiniGameReporter.Result.ok(MiniGameTaskTable.name(appIdFromUrl(targetUrl)),
                        "queryGameComponent", done, done);
            }
            return MiniGameReporter.Result.fail("游戏组件任务无进展（0）", "", "", 0, 0, false);
        }
        if (!"nongchangleyuan".equals(type) && !"goldenbean".equals(type)) {
            return null;
        }
        String appId = appIdFromUrl(targetUrl);
        if (appId.isEmpty() || MiniGameTaskTable.get(appId) == null) {
            if (!appId.isEmpty() && !"20002133".equals(appId)) {
                // 0.1944 B 类：游戏不在表里首次记，重复分发只记轮末汇总（按游戏 key）。
                logSkipOncePerRound("nogame:" + appId,
                        "[" + title + "]游戏不在表里，走原有流程（过程）");
                // 0.1938：不支持的任务清单——游戏不在表里（没有动作表）。
                // module 由调用方传：主清单/抽抽乐第二清单/农场乐园走 ORCHARD，
                // tb（金豆任务）走 GOLDENBEANS。
                UnsupportedTaskCollector.record(module, "游戏厂商",
                        UnsupportedTaskCollector.keyForGame(appId), title,
                        UnsupportedTaskCollector.REASON_NOACTION,
                        "游戏不在表里（appId=" + appId + "）");
            }
            return null;
        }
        // XR：bizInfo type 即厂商 channel（nongchangleyuan / goldenbean）。
        // 之前传 null，reportMiniGame 兜底成写死的 P2E_GAME_TRAN_CHANNEL，
        // 导致 hnyc/microfun 登录 scene 与上报 channel 全错，服务端不认进度、
        // 领奖报 400000004。实包证实：XR 发 nongchangleyuan，mod 发 P2E_GAME_TRAN_CHANNEL。
        return MiniGameReporter.reportMiniGameByJumpUrl(targetUrl, title, type);
    }

    /** 悬浮球这一步会不会真发请求（URL 带 driverId 或 passThrough 才发，见 floatingBall）。 */
    private static boolean hasFloatingBallParams(String targetUrl) {
        String driverId = HandleTaskCall.urlParam(targetUrl, "trafficDriverId");
        String passThrough = HandleTaskCall.urlParam(targetUrl, "channelTaskPassThrough");
        return (driverId != null && !driverId.isEmpty())
                || (passThrough != null && !passThrough.isEmpty());
    }

    /**
     * 悬浮球（GameTask.js ib [416] handleGameFloatingBall）：按 URL 参数分流。
     * <p>无 trafficDriverId 且无 channelTaskPassThrough → 直接 false（午夜抓包 151 个农场
     * 任务链接里 0 个带这两个参数，该步对农场任务基本恒为 false，走后续回落）。
     * driverId 分支（ub [417]）已接线（spec-0.1934 F-6）：每轮调
     * AntOrchardRpcCall.floatingBallDriverComplete(driverId, chInfo)，失败立即返回 false；
     * 成功则跳过 consult/complete、进下一轮。0/151 的农场任务链接带该参数，触发面极小。
     * consult/complete 分支按 XR 原样：body = {"passThrough": &lt;解码后的 JSON 对象&gt;,
     * "source": chInfo}；consult 无 floatingBallVO → false；complete 失败 → false；
     * 任一 attempt 失败立即返回 false，全部成功才返回 true。
     * <p>ib 的 ctx 参数：农场流程里 U 传 2 参、V 传 1 参，都不传 ctx，故不拼 sceneId。
     */
    private boolean floatingBall(String targetUrl, int count, String title) {
        if (targetUrl == null || targetUrl.isEmpty() || count <= 0) {
            return false;
        }
        try {
            String passThrough = HandleTaskCall.urlParam(targetUrl, "channelTaskPassThrough");
            String chInfo = HandleTaskCall.urlParam(targetUrl, "chInfo");
            String driverId = HandleTaskCall.urlParam(targetUrl, "trafficDriverId");
            if ((driverId == null || driverId.isEmpty())
                    && (passThrough == null || passThrough.isEmpty())) {
                return false;
            }
            for (int i = 0; i < count; i++) {
                if (driverId != null && !driverId.isEmpty()) {
                    String driverResp = AntOrchardRpcCall.floatingBallDriverComplete(driverId, chInfo);
                    boolean driverOk = false;
                    try {
                        driverOk = driverResp != null && !driverResp.isEmpty()
                                && OrchardLog.success(new JSONObject(driverResp));
                    } catch (Throwable ignored) {
                    }
                    if (!driverOk) {
                        return false;
                    }
                    continue;
                }
                String consultResp = AntOrchardRpcCall.floatingBallConsult(passThrough, chInfo);
                boolean hasBall = false;
                try {
                    JSONObject consultJo = new JSONObject(consultResp);
                    JSONObject data = consultJo.optJSONObject("data");
                    hasBall = data != null && data.optJSONObject("floatingBallVO") != null;
                } catch (Throwable ignored) {
                }
                if (!hasBall) {
                    return false;
                }
                String completeResp = AntOrchardRpcCall.floatingBallComplete(passThrough, chInfo);
                boolean completeOk = false;
                try {
                    completeOk = completeResp != null && !completeResp.isEmpty()
                            && OrchardLog.success(new JSONObject(completeResp));
                } catch (Throwable ignored) {
                }
                if (!completeOk) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "floatingBall err:", t);
            return false;
        }
    }

    /**
     * xlight 兜底 lb [70]：spaceCodeFeeds 为空或当日已试过 → false；否则最多 3 次调
     * xlight（facade 取 playingBizId/卡片 → 每张卡 interaction.finish，与
     * xlightFertilizer 同款调用；lb 的 xlightPlugin 是服务端侧同款驱动）。
     * 结果为 false 时重试；循环结束后无论成败都记当日已试（TaskAlternative 每日标记，
     * 相当于 XR 的 TaskRecord.save），返回 true 表示“已尝试”——调用方仍按 U 的语义
     * 返回 false、由下一轮拉表定论。
     */
    private boolean xlightFallback(String spaceCodeFeeds, String sceneCode, String taskId, String title) {
        if (spaceCodeFeeds == null || spaceCodeFeeds.isEmpty()) {
            return false;
        }
        String marker = "xlight::" + taskId;
        if (TaskAlternative.verifiedToday(marker)) {
            return false;
        }
        boolean attempted = false;
        try {
            int tries = XLIGHT_FALLBACK_MAX_TRIES;
            boolean ok = false;
            while (tries > 0) {
                String resp = XlightRpcCall.facade(spaceCodeFeeds);
                XlightRpcCall.FacadeResult result = XlightRpcCall.parseFacade(resp);
                if (result == null || result.playingBizId == null || result.playingBizId.isEmpty()
                        || result.cards == null || result.cards.isEmpty()) {
                    ok = false;
                } else {
                    ok = true;
                    for (JSONObject card : result.cards) {
                        if (!XlightRpcCall.isFinishSuccess(finishXlightCardRaw(card, result.playingBizId, sceneCode, taskId, false))) {
                            ok = false;
                            break;
                        }
                    }
                }
                if (ok) {
                    OrchardLog.runtime("肥料任务 xlight 兜底[" + title + "]已完成，结果以任务列表为准（过程）");
                    break;
                }
                tries--;
                if (tries > 0) {
                    TimeUtil.sleep(500);
                }
            }
            if (!ok) {
                OrchardLog.runtime("肥料任务 xlight 兜底[" + title + "]3次尝试未完成，结果以任务列表为准（过程）");
            }
            attempted = true;
        } catch (Throwable t) {
            Log.err(TAG, "xlightFallback err:", t);
        } finally {
            // lb：循环结束后无论成败都 TaskRecord.save（当日不再试）。
            TaskAlternative.markVerifiedToday(marker);
        }
        return attempted;
    }

    /**
     * `doFarmTask` 已发出、但响应不足以判定成败的任务：{@code taskId -> 标题}。
     * <p>由 {@link #verifyPendingTasksByList()} 在列表处理完后用任务列表状态核对。
     */
    private static final LinkedHashMap<String, String> pendingVerifyTasks = new LinkedHashMap<>();

    /**
     * 待核对里不许拉黑的任务（2026-12-22）：失败分类是缺参没发请求 / 无响应 / 本地异常 /
     * 游戏无通道，不是服务端明确不认。核对仍 TODO 只记跳过（当天熔断），永不进自动拉黑。
     * 与 pendingVerifyTasks 同生命周期，核对时整表传给 TaskAlternative 后清空。
     */
    private static final Set<String> pendingVerifyNoBlacklist = new HashSet<>();
    /** 同批待核对里已证实「真发且被拒」的任务：分类只升不降，后一遍缺参不许洗掉前一遍的被拒。 */
    private static final Set<String> pendingVerifyBlacklistEligible = new HashSet<>();

    /** 登记待核对；blacklistEligible=false 表示这次失败不许拉黑（见上）。 */
    private static void putPendingVerify(String taskId, String title, boolean blacklistEligible) {
        pendingVerifyTasks.put(taskId, title);
        if (blacklistEligible) {
            pendingVerifyBlacklistEligible.add(taskId);
            pendingVerifyNoBlacklist.remove(taskId);
        } else if (!pendingVerifyBlacklistEligible.contains(taskId)) {
            pendingVerifyNoBlacklist.add(taskId);
        }
    }

    /** 本轮新上报成功的游戏任务标题，只供轮末「推迟核对」一行；待核对本体落盘，见下。 */
    private static final LinkedHashMap<String, String> gameReportedThisRound = new LinkedHashMap<>();

    /**
     * 本轮已经计过熔断的键（2026-12-18）。主清单一轮最多 5 遍、乐园 4 遍，
     * 计数原先在遍循环里面又没去重，日志写着已失败满轮，实际第一两轮
     * 就关门了（乐园招募英雄四遍报四次）。去重放计数前，四个计数点共用：
     * 主清单/Ca/Fa 的分发失败、游戏核对仍 TODO、乐园领奖没领到、乐园上报失败。
     */
    private static final Set<String> roundCountedFuseKeys = new HashSet<>();

    /** 乐园本轮厂商已上报成功的任务标题：同轮后几遍只重查领奖，不重复上报。 */
    private static final Set<String> playReportedThisRound = new HashSet<>();

    /** 熔断阈值：3 轮（2026-12-22 由 5 改 3）。游戏任务那一路另有 20 分钟间隔，最快也要 60 分钟才关门。 */
    private static final int FUSE_LIMIT = 3;

    /**
     * 给熔断键计一次，同轮已计过的不再计。返回计数后的值。
     * <p>领奖永远不走这里——熔断只挡重报，FINISHED 的领奖在各入口都排在熔断检查之前。
     */
    private static int countFuseOncePerRound(String fuseKey) {
        if (!roundCountedFuseKeys.add(fuseKey)) {
            return Status.getIntFlagToday(fuseKey);
        }
        int next = Status.getIntFlagToday(fuseKey) + 1;
        Status.setIntFlagToday(fuseKey, next);
        return next;
    }

    // ---------- 游戏上报待核对表（2026-12-18 推荐版 C：落盘 + 间隔绑上报 + 核对前置） ----------

    /**
     * 待核对表在 Status 字符串标记里的键。原先是纯内存静态表：12-17 有 12 轮的
     * pending 被重启/装机吃掉，熔断一直往后拖；跨午夜的 pending 还在拿新一天的
     * 清单核对旧一天的上报，任务每天重置、当然还是 TODO，那一次计数是假的。
     * 落盘带上报时间、日期、账号，三件一起治。Status 文件本身按账号分、每日
     * 重置，字段再带一遍是防「昨天的还没重置就被读到」和切号瞬间。
     */
    private static final String FLAG_PENDING_GAME_VERIFY = "orchard::pendingGameVerify";

    /**
     * 上报到核对的最小间隔。能翻的游戏任务五天实证最慢 19 秒（本地 spec 最慢
     * 97 秒），20 分钟是五十倍余量；间隔绑上报时间、不绑计数——只挡计数的话，
     * 每 2 分钟一轮的连点里上报一次都不少（回放：58 分钟照样报 30 次，绑上报只报 3 次）。
     */
    private static final long GAME_VERIFY_INTERVAL_MS = 20 * 60 * 1000L;

    private static final class PendingGameReport {
        String taskId;
        String title;
        long reportedAt;
        String date;
        String uid;
        /** 上报那一刻的 rightsTimes；核对时涨了说明进度动过，熔断清零 */
        int rightsTimes;
    }

    private static String todayKey() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /** 读待核对表；顺手丢掉跨天和不属于当前账号的条目，丢过就回写。 */
    private static LinkedHashMap<String, PendingGameReport> loadPendingGameReports() {
        LinkedHashMap<String, PendingGameReport> map = new LinkedHashMap<>();
        String raw = Status.getStringFlagToday(FLAG_PENDING_GAME_VERIFY);
        if (raw.isEmpty()) {
            return map;
        }
        boolean dropped = false;
        try {
            JSONArray arr = new JSONArray(raw);
            String today = todayKey();
            String uid = UserIdMap.getCurrentUid();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject jo = arr.optJSONObject(i);
                if (jo == null) {
                    continue;
                }
                PendingGameReport r = new PendingGameReport();
                r.taskId = jo.optString("taskId", "");
                r.title = jo.optString("title", "");
                r.reportedAt = jo.optLong("reportedAt", 0);
                r.date = jo.optString("date", "");
                r.uid = jo.optString("uid", "");
                r.rightsTimes = jo.optInt("rightsTimes", 0);
                if (r.taskId.isEmpty() || !today.equals(r.date)
                        || (uid != null && !uid.isEmpty() && !uid.equals(r.uid))) {
                    dropped = true;
                    continue;
                }
                map.put(r.taskId, r);
            }
        } catch (Throwable t) {
            // 表坏了就当空表：最坏是多报一轮，不能让它挡住整轮任务
            Log.err(TAG, "loadPendingGameReports err:", t);
            dropped = true;
        }
        if (dropped) {
            savePendingGameReports(map);
        }
        return map;
    }

    private static void savePendingGameReports(Map<String, PendingGameReport> map) {
        try {
            JSONArray arr = new JSONArray();
            for (PendingGameReport r : map.values()) {
                JSONObject jo = new JSONObject();
                jo.put("taskId", r.taskId);
                jo.put("title", r.title);
                jo.put("reportedAt", r.reportedAt);
                jo.put("date", r.date);
                jo.put("uid", r.uid);
                jo.put("rightsTimes", r.rightsTimes);
                arr.put(jo);
            }
            Status.setStringFlagToday(FLAG_PENDING_GAME_VERIFY, arr.length() == 0 ? "" : arr.toString());
        } catch (Throwable t) {
            Log.err(TAG, "savePendingGameReports err:", t);
        }
    }

    /** 厂商上报成功即落盘登记（不等轮末，进程当轮被杀也丢不了）。 */
    private static void recordGameReport(String taskId, String title, int rightsTimes) {
        LinkedHashMap<String, PendingGameReport> map = loadPendingGameReports();
        PendingGameReport r = new PendingGameReport();
        r.taskId = taskId;
        r.title = title;
        r.reportedAt = System.currentTimeMillis();
        r.date = todayKey();
        r.uid = UserIdMap.getCurrentUid();
        r.rightsTimes = rightsTimes;
        map.put(taskId, r);
        savePendingGameReports(map);
        gameReportedThisRound.put(taskId, title);
    }

    private static void removePendingGameReport(String taskId) {
        LinkedHashMap<String, PendingGameReport> map = loadPendingGameReports();
        if (map.remove(taskId) != null) {
            savePendingGameReports(map);
        }
    }

    /**
     * 核对落盘的游戏上报（2026-12-18 版 C），在分发<b>之前</b>、拿本遍刚拉的清单做，
     * 不另发请求。核对挪到分发后的话，满阈值的那一轮已经先报过一次了。
     * <ul>
     * <li>距上报不到 20 分钟：不计数、保留条目，分发那边也不重报。</li>
     * <li>FINISHED：摘掉条目，领奖交给本遍分发的 FINISHED 路（熔断不挡领奖，
     * 这里不计成功，免得和领奖双计——12-17 玩个倒水领了 +500g 又被核对记一次成功）。</li>
     * <li>RECEIVED：摘掉并打当日标记，不计本轮成功（奖不是本轮领的）。</li>
     * <li>仍 TODO 且进度涨了（rightsTimes 比上报时大）：熔断清零，摘掉条目，
     * 本轮可以再报——多次任务进度涨一半还要再报，不能误杀。</li>
     * <li>仍 TODO 没动静：熔断 +1（同轮去重），摘掉条目；没满阈值本轮照常再报，
     * 满阈值分发那边直接跳过。招募武将就是这一路：厂商每次回成功、进度永不翻转，
     * 原先核对处只记一行、不给任何计数器 +1，一天报 151 次。</li>
     * <li>不在列表：只记一行，不算成功不计数（见 TaskAlternative 三路核对同理）。</li>
     * </ul>
     */
    private static void verifyPendingGameReports(JSONArray taskArray) {
        LinkedHashMap<String, PendingGameReport> map = loadPendingGameReports();
        if (map.isEmpty() || taskArray == null) {
            return;
        }
        Map<String, JSONObject> byId = new HashMap<>();
        for (int i = 0; i < taskArray.length(); i++) {
            JSONObject task = taskArray.optJSONObject(i);
            if (task != null && !task.optString("taskId", "").isEmpty()) {
                byId.put(task.optString("taskId"), task);
            }
        }
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (PendingGameReport r : new ArrayList<>(map.values())) {
            if (now - r.reportedAt < GAME_VERIFY_INTERVAL_MS) {
                continue;
            }
            JSONObject task = byId.get(r.taskId);
            String status = task == null ? null : task.optString("taskStatus", "");
            map.remove(r.taskId);
            changed = true;
            if ("FINISHED".equals(status)) {
                OrchardLog.runtime("肥料任务[" + r.title + "]游戏上报已翻转，本遍就地领奖（过程）");
            } else if ("RECEIVED".equals(status)) {
                TaskAlternative.markVerifiedToday(r.taskId);
            } else if ("TODO".equals(status)) {
                int rightsTimes = task.optInt("rightsTimes", 0);
                if (rightsTimes > r.rightsTimes) {
                    Status.setIntFlagToday("farmTaskFail:" + r.taskId, 0);
                    OrchardLog.runtime("肥料任务[" + r.title + "]游戏进度动过（" + r.rightsTimes
                            + "→" + rightsTimes + "），熔断清零，本轮再报（过程）");
                } else {
                    int fails = countFuseOncePerRound("farmTaskFail:" + r.taskId);
                    OrchardLog.task(r.taskId, "[" + r.title + "]", Log.Bucket.PENDING,
                            "游戏上报后仍未完成（第" + fails + "次）"
                                    + (fails >= FUSE_LIMIT ? "，今日熔断，不再上报" : "，本轮再报"));
                }
            } else {
                OrchardLog.runtime("肥料任务[" + r.title + "]核对时不在任务列表里，不算完成也不计数（过程）");
            }
        }
        if (changed) {
            savePendingGameReports(map);
        }
    }

    /** 0.1869④：本轮计数（静态，与 pendingVerifyTasks 同风格；run() 开头清零）。 */
    private static int roundTasks = 0;
    private static int roundSuccess = 0;
    private static int roundBlacklisted = 0;
    private static int roundManure = 0;
    private static int roundDraws = 0;

    /**
     * 0.1914 P0-7：本遍 handleTaskList 内有无领奖成功（XR za [60] 的 b 在 mod
     * 里的等价信号：U 返回 true ⟺ 分支成功且任务 FINISHED 且领奖成功；mod 里
     * 领奖成功即 claimTaskAwardInline 返回 true）。每遍 handleTaskList 入口清零，
     * claimTaskAwardInline 成功时置真；写入方只有 claimTaskAwardInline，
     * 其调用方（finishOrchardTask / handleTaskList FINISHED 路）都在
     * handleTaskList 内，故一遍内有效。
     */
    private boolean claimOkThisPass = false;

    /**
     * 0.1890：本轮因「无 targetUrl」跳过的任务（taskId 集合，run() 开头清零）。
     * 这类任务不是浏览任务，不进 handleTask；跳过即「已定论」（不进 pendingVerify、
     * 不拉黑），下轮清单里还在就再试——照 XR 的做法（XR 无黑名单，每轮都试）。
     */
    private static final Set<String> noUrlSkippedTasks = new HashSet<>();

    /** 同轮核对配置（见 TaskAlternative.verify）
     * 0.1944 F 类：sink 走 OrchardLog.result——每任务一条最终行
     * 不再进 farm.log（只留 runtime.log + 拉黑文件 + unsupported-tasks.json），
     * 拉黑计数仍由 verify 的 Outcome 流入 roundBlacklisted → 本轮汇总 #拉黑N。 */
    private static final TaskAlternative.VerifyConfig VERIFY_CFG = new TaskAlternative.VerifyConfig(
            "AntOrchard", "AntOrchardTaskList", "农场肥料任务", "肥料任务", true, msg -> OrchardLog.result(msg));

    /** 从启动链接里取 appId（alipays://platformapi/startapp?appId=...）；没有返回 ""。 */
    private static String appIdFromUrl(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        int i = url.indexOf("appId=");
        if (i < 0) {
            return "";
        }
        int s = i + "appId=".length();
        int e = s;
        while (e < url.length() && Character.isDigit(url.charAt(e))) {
            e++;
        }
        return e > s ? url.substring(s, e) : "";
    }

    /**
     * 完成任务（0.1868②⑦：只剩 finishTask 一条腿）。
     * <p>0.1868 起不再调 doFarmTask 冒充成功：finishTask 失败即返回 null。
     * 失败去向不变：非 400000040 按原规则直接拉黑；400000040 进待核对，
     * 由 verify 按任务列表定论（仍 TODO → 拉黑）。拉黑链路一字不动。
     * 跳过必记一条 farm 日志（任务名 + finishTask 失败码）。
     *
     * @return "finishTask"（首选成功）；失败返回 null
     */
    private static String finishTaskTwice(String sceneCode, String taskTitle, String taskId) {
        try {
            String finishResp = AntOrchardRpcCall.finishTask(sceneCode, taskId);
            if (finishResp == null || finishResp.isEmpty()) {
                // 无响应不拉黑，只当天熔断（2026-12-22 失败分类）
                putPendingVerify(taskId, taskTitle, false);
                OrchardLog.runtime("[" + taskTitle + "] finishTask 无响应，结果以任务列表为准（过程）");
                return null;
            }
            JSONObject finishResponse = new JSONObject(finishResp);
            // 首选接口对多数任务必然回错（400000040 不支持调用、400000001 任务未配置），属预期：
            // 静默判定，交给列表核对；其它错误仍照常记录
            String finishCode = finishResponse.optString("code", "").trim();
            boolean expectedFail = MessageUtil.isUnsupportedRpc(finishResponse) || "400000001".equals(finishCode);
            // 0.1923：恢复 0.1904 之前的判定（resultCode/success 检查，报错体判失败）。
            // 0.1904（U-1）改成的 `!!resp`（有响应即成功）已撤回，reconciling 见 spec-0.1923 §1.3：
            // XR kb [63] 的 `!!resp` 判的是 XR 自己的 rpc 包装返回值（ob.F hook 录的方法返回值，
            // 出错时抛/返空，不会把报错体当对象返回）；mod 的 RPC 桥原样返回报错体字符串，
            // `!!resp` 在这一层会把 400000001/400000040 报错体也算成功——12-05 当日 104322 的
            // 30 次「完成+0g」就是这么来的（服务端从未认过，任务至今仍 TODO）。0.1904 的
            // “验证”（06:51 失败、06:58 同任务完成 +100g/+0g）也要重读：06:58 那些“完成”行
            // 本身就是虚假完成，不是“报错体也算成功”的证明。
            if (!expectedFail && OrchardLog.success(finishResponse)) {
                // 首选直接成功：打当日标记，后续轮次不再重复上报（本轮连发在循环内照常进行）
                TaskAlternative.markVerifiedToday(taskId);
                return "finishTask";
            }
            // 0.1868：finishTask 失败不再兜底 doFarmTask（假成功拆除）。
            // 0.1890：XR 的 kb 失败是静默的（U 偏移 588–591 直接 return false，无记录），
            // 不直接拉黑。所有 kb 失败都进 pendingVerify，交 verifyPendingTasksByList 用任务列表核对
            //（仍 TODO 的才计入自动拉黑）；黑名单本身保留，只是决策权交给列表，不由一次 RPC 失败定。
            // 服务端回了拒绝（400000040/400000001 等），走原拉黑判据
            putPendingVerify(taskId, taskTitle, true);
            OrchardLog.runtime("[" + taskTitle + "] finishTask 未确认（"
                    + MessageUtil.readableReason(finishResponse)
                    + "），结果以任务列表为准（过程）");
        } catch (Throwable t) {
            // 本地异常不拉黑（2026-12-22）
            putPendingVerify(taskId, taskTitle, false);
            Log.err(TAG, "finishTaskTwice err:", t);
        }
        return null;
    }

    /**
     * 核对「已触发但响应不可信」的任务：等几秒后重拉任务列表，**仍未完成**的才计入自动拉黑。
     * <p>为什么以任务列表为准：见 {@link #finishTaskTwice} 的注释——响应会撒谎（回 102 但已做成），
     * 服务端是异步推进状态的，只有任务列表的 {@code taskStatus} 才是最终判据。
     * <p>游戏上报不在这里核对：落盘登记后由 {@link #verifyPendingGameReports}
     * 在分发前定论（2026-12-18 版 C；0.1878「不拉黑」保留，补的是熔断上限，
     * 慢翻转实证都在 2 分钟内，阈值乘 20 分钟不会误杀）。
     * 0.1869④：核对结果计入本轮汇总（成功/拉黑）；不在列表的不计。
     *
     * @return 0.1914 P0-7：本遍有无核对确认（任一任务确认已翻 FINISHED）——
     * 照 XR za [60] 的 b 的一部分：XR 里同一翻转会在下一遍被 U 的 FINISHED 路
     * 领奖并返回 true；mod 的 verify 在同一遍末尾已经确认，效果等价，计入成功。
     */
    private static boolean verifyPendingTasksByList() {
        // 游戏上报那一路 2026-12-18 起在分发前核对（verifyPendingGameReports，
        // 落盘 + 20 分钟间隔），这里只剩本轮已触发任务的同轮核对。
        // 三路定论：仍 TODO 交自动拉黑；FINISHED/RECEIVED 确认；
        // 不在列表只记一行——旧两路版把「消失」算成功，是 70000 假完成的来源
        java.util.Set<String> noBlacklist = new HashSet<>(pendingVerifyNoBlacklist);
        pendingVerifyNoBlacklist.clear();
        pendingVerifyBlacklistEligible.clear();
        TaskAlternative.VerifyOutcome outcome = TaskAlternative.verifyDetailedByStatus(
                pendingVerifyTasks, VERIFY_CFG, () -> {
                    JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardListTask());
                    if (!OrchardLog.resultCodeOk(jo)) {
                        return null;
                    }
                    JSONArray taskArray = jo.optJSONArray("taskList");
                    if (taskArray == null) {
                        return null;
                    }
                    Map<String, String> statuses = new HashMap<>();
                    for (int i = 0; i < taskArray.length(); i++) {
                        JSONObject task = taskArray.optJSONObject(i);
                        if (task == null) {
                            continue;
                        }
                        String taskId = task.optString("taskId", "");
                        if (!taskId.isEmpty()) {
                            statuses.put(taskId, task.optString("taskStatus", ""));
                        }
                    }
                    return statuses;
                }, noBlacklist);
        roundSuccess += outcome.confirmed;
        roundBlacklisted += outcome.blacklisted;
        return outcome.confirmed > 0;
    }

    /**
     * 0.1887：XR U [61] 就地领奖——任务完成（或已是 FINISHED）后立即调
     * com.alipay.antfarm.triggerTbTask 领奖，领到即一条「完成[标题]+Xg」日志。
     * <p>旧 triggerTbTask() 扫尾（重拉清单、逐个 FINISHED 领奖）已撤掉：主清单
     * TODO 任务分发成功后由 finishOrchardTask 调（alreadyFinished=false），
     * 已是 FINISHED 的任务由 handleTaskList 调（alreadyFinished=true）。
     * Fa（orchardLazyIndexTask）不走这里（U 的 b=false），自己重拉核对。
     * <p>alreadyFinished=false 时领奖失败是预期的（任务还没翻转，如游戏上报需
     * 厂商回传），只返回 false、不拉黑、不走 confirmReceivedOrBlackList，
     * 任务仍在待核对里由 verifyPendingTasksByList 定论；下轮任务变
     * FINISHED 时再就地领。alreadyFinished=true 时领奖失败是真问题，
     * 照旧扫尾走 confirmReceivedOrBlackList。
     * <p>计数照旧扫尾（0.1885）：每次领奖尝试计 1 任务，领到计 1 成功 + 肥料，
     * 汇总口径不变。
     *
     * @return true = 已领到；false = 未领到
     */
    private boolean claimTaskAwardInline(JSONObject task, String title, String taskId, boolean alreadyFinished) {
        try {
            // 0.1882：XR U 的 FINISHED 分支跳过 DENGHUO_ORDER（U 行 606–610）。
            // 午夜抓包主清单里无此 groupId（0 条），按 XR 实现（无实际影响）。
            if (DENGHUO_ORDER_GROUP.equals(task.optString("groupId", ""))) {
                return false;
            }
            String taskPlantType = task.optString("taskPlantType", "");
            // 0.1890：XR U 读 confAwardCount（U 偏移 576）；浏览类任务对象里没有
            // awardCount，只有 confAwardCount（XR 抓包证实：镇邪人、金豆夺宝攒3000豆
            // 均无 awardCount、有 confAwardCount）。先读 confAwardCount，缺失时
            // 回落 awardCount。否则 +0g（12-04 轮次约 15 条浏览任务漏记约 3000-5000g）。
            int awardCount = task.has("confAwardCount")
                    ? task.optInt("confAwardCount", 0) : task.optInt("awardCount", 0);
            // 计数照旧扫尾：每次领奖尝试计 1 任务。
            roundTasks++;
            String triggerResponse = AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType);
            JSONObject triggerJo = new JSONObject(triggerResponse);
            // 只在任务已是 FINISHED 时才按响应拉黑：刚分发完的任务可能还没翻转，
            // 领奖失败是预期的，不能因此拉黑。
            if (alreadyFinished) {
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOrchardTaskList", title, triggerJo);
            }
            // 0.1923：恢复 checkResultCode 判定（0.1904 的 `!!resp` 已撤回，reconciling 见
            // finishTaskTwice 的注释与 spec-0.1923 §1.3）——报错体判未领到，不记完成行、
            // 不计肥料，由 pendingVerify 列表核对定论；alreadyFinished=true 时下方的
            // confirmReceivedOrBlackList 收口照旧。
            if (OrchardLog.resultCodeOk(triggerJo)) {
                // XR U 式单行完成日志：完成[标题]+Xg（Fa/Ga 同款格式）。
                OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.SUCCESS,
                        "+" + awardCount + "g（克数取任务面额，领奖响应已确认成功）");
                roundManure += awardCount;
                roundSuccess++;
                // 0.1914 P0-7：领奖成功即本遍 XR-U-真成功（za [60] 的 b），
                // 供 handleTaskList 决定停/重拉。
                claimOkThisPass = true;
                // 已领到：打当日标记，后续轮次不再逐个核对
                Status.flagToday("orchard::tbAward::" + taskId, userId);
                // 0.1938：不支持的任务清单——领到奖即完成，轮末从清单里摘掉。
                UnsupportedTaskCollector.markDone(UnsupportedTaskCollector.keyForTask(taskId));
                // 服务端确认领到了才算完成、肥料才进收益。这一处原先只加自有
                // round 计数、没进框架：TODO 路靠列表核对补一条成功（肥料还是漏），
                // FINISHED 路（上轮做完这轮领）则整个任务在汇总里查无此人。
                // 按 taskId 报，跟核对处同键，核对再确认一次也不会双计。
                Log.addReward("肥料g", awardCount);
                return true;
            }
            if (alreadyFinished) {
                // 领奖收口：先按列表复核"已领到"，未确认才交自动拉黑
                boolean confirmed = TaskAward.confirmReceivedOrBlackList("肥料领取",
                        k -> probeOrchardTaskAwardStatus(taskId), taskId, title, null,
                        msg -> OrchardLog.result(msg + "（克数未确认，不计收益）"));
                // 任务已完成、奖没领到：待处理；列表确认已领到则成功（克数未确认不计收益）
                // alreadyFinished=false 那种不报——它还在待核对表里，核对处定论
                if (!confirmed) {
                    OrchardLog.task(taskId, "[" + title + "]", Log.Bucket.PENDING,
                            "任务已完成、领奖未确认（" + MessageUtil.readableReason(triggerJo)
                                    + "），下轮再领");
                } else {
                    Log.reportTask(taskId, true);
                }
            }
            return false;
        } catch (Throwable t) {
            Log.err(TAG, "claimTaskAwardInline err:", t);
            return false;
        }
    }

    /**
     * 领取七日礼包
     */
    private void drawLotteryPlus(JSONObject lotteryInfo) {
        // 已领当日标记随农场任务✓：强制选中绕过，服务端 received 回读兜底
        if (doneToday("orchardLotteryPlus", orchardListTask)) {
            return;
        }

        try {
            if (!lotteryInfo.has("userSevenDaysGiftsItem")) {
                return;
            }

            JSONObject giftItem = lotteryInfo.getJSONObject("userSevenDaysGiftsItem");
            JSONArray dailyGifts = giftItem.getJSONArray("userEverydayGiftItems");
            String itemId = lotteryInfo.getString("itemId");

            // 检查今日是否已领取
            for (int i = 0; i < dailyGifts.length(); i++) {
                JSONObject daily = dailyGifts.getJSONObject(i);
                if (daily.getString("itemId").equals(itemId) && daily.getBoolean("received")) {
                    OrchardLog.task("七日礼包", Log.Bucket.SKIPPED, "今日奖励已领取");
                    Status.flagToday("orchardLotteryPlus", userId);
                    return;
                }
            }

            // 领取礼包
            // 0.1885：七日礼包也计入本轮汇总；肥料数之前漏计，这里补上。
            roundTasks++;
            String result = AntOrchardRpcCall.drawLottery();
            JSONObject drawJo = new JSONObject(result);
            if (OrchardLog.resultCodeOk(drawJo)) {
                JSONObject lotteryPlusInfo = drawJo.optJSONObject("lotteryPlusInfo");
                JSONObject sevenDaysGiftsItem = lotteryPlusInfo == null
                        ? null : lotteryPlusInfo.optJSONObject("userSevenDaysGiftsItem");
                JSONArray awardArray = sevenDaysGiftsItem == null
                        ? null : sevenDaysGiftsItem.optJSONArray("userEverydayGiftItems");

                if (awardArray != null) {
                    for (int i = 0; i < awardArray.length(); i++) {
                        JSONObject award = awardArray.optJSONObject(i);
                        if (award == null) {
                            continue;
                        }
                        if (award.optString("itemId", "").equals(itemId)) {
                            int count = award.optInt("awardCount", 0);
                            Status.flagToday("orchardLotteryPlus", userId);
                            if (count > 0) {
                                roundManure += count;
                                roundSuccess++;
                                OrchardLog.task("七日礼包", Log.Bucket.SUCCESS,
                                        "获得 " + count + "g 肥料（克数取领取响应）");
                                Log.addReward("肥料g", count);
                            } else {
                                OrchardLog.task("七日礼包", Log.Bucket.PENDING,
                                        "领取已确认，但响应未带克数，收益未计");
                            }
                            return;
                        }
                    }
                }
            }
            OrchardLog.task("七日礼包", Log.Bucket.PENDING,
                    "领取未确认（服务端未确认或响应无今日礼包），下轮再试");
        } catch (Throwable t) {
            Log.err(TAG, "drawLotteryPlus err:", t);
        }
    }

    /**
     * 获取额外信息（每日肥料包）
     */
    private void extraInfoGet() {
        // 已领完当日标记：每日肥料包✓强制选中绕过重查，服务端 status 回读兜底
        if (doneToday("orchard::fertilizerPacket", "dailyFertilizerPacket")) {
            Log.taskSkipped("每日肥料包", "今日已领完（当日标记）");
            return;
        }
        try {
            String result = AntOrchardRpcCall.extraInfoGet();
            JSONObject jo = new JSONObject(result);
            if (OrchardLog.resultCodeOk(jo)) {
                // 兔子自产肥料快照：data.selfProduct（部分版本嵌在 extraData 下），
                // 缺失保持 -1，收取时走淘宝 H5 补查（照 gr）
                JSONObject data = jo.optJSONObject("data");
                if (data != null) {
                    JSONObject self = data.optJSONObject("selfProduct");
                    if (self == null) {
                        JSONObject extra = data.optJSONObject("extraData");
                        self = extra == null ? null : extra.optJSONObject("selfProduct");
                    }
                    if (self != null) {
                        try {
                            rabbitAmount = Double.parseDouble(self.optString("amount", "-1"));
                        } catch (Throwable ignored) {
                            rabbitAmount = -1;
                        }
                        rabbitMaxAmount = self.optInt("maxAmount", -1);
                    }
                }
                JSONObject fertilizerPacket = jo.getJSONObject("data").getJSONObject("extraData").getJSONObject("fertilizerPacket");
                String status = fertilizerPacket.getString("status");
                if ("todayFertilizerFinish".equals(status)) {
                    // 服务端回读：今日这个包已是「已领完」态（响应同时带 tomorrowFertilizerNum）→ 落当日标记
                    Status.flagToday("orchard::fertilizerPacket", userId);
                    OrchardLog.task("每日肥料包", Log.Bucket.SKIPPED, "今日已领完");
                    return;
                }

                if ("todayFertilizerWaitTake".equals(status)) {
                    int fertilizerNum = fertilizerPacket.getInt("todayFertilizerNum");
                    // 0.1885：每日肥料包也计入本轮汇总。
                    roundTasks++;
                    String takeResult = AntOrchardRpcCall.extraInfoSet();
                    if (OrchardLog.resultCodeOk(new JSONObject(takeResult))) {
                        roundManure += fertilizerNum;
                        roundSuccess++;
                        OrchardLog.task("每日肥料包", Log.Bucket.SUCCESS,
                                "获得 " + fertilizerNum + "g 肥料（克数取待领取包面额，领取响应已确认）");
                        Log.addReward("肥料g", fertilizerNum);
                        // 回读确认服务端已离开「待领取」态才落当日标记；状态未知时宁可不打，下轮再查
                        JSONObject verify = new JSONObject(AntOrchardRpcCall.extraInfoGet());
                        if (OrchardLog.resultCodeOk(verify)
                                && !"todayFertilizerWaitTake".equals(verify.getJSONObject("data")
                                .getJSONObject("extraData").getJSONObject("fertilizerPacket")
                                .optString("status"))) {
                            Status.flagToday("orchard::fertilizerPacket", userId);
                        }
                    }
                }
            }
            if (Log.currentScopeEmpty()) {
                // 包了配置项就不能静默：服务端没回可领状态也得有一行交代
                Log.taskSkipped("每日肥料包", "本轮没查到可领的肥料包（服务端没下发或状态不对）");
            }
        } catch (Throwable t) {
            Log.err(TAG, "extraInfoGet err:", t);
        }
    }

    /**
     * 0.1905 P0-5：[2] isSuccess——`!!resp.success`（只读 success 字段；
     * 旧 checkResultCode 读 resultCode 是另一字段，不等价）。
     */
    private boolean p2pIsSuccess(JSONObject jo) {
        return jo != null && jo.optBoolean("success", false);
    }

    /**
     * 0.1905 P0-5：[3] classify——按响应 code 分桶：600000027→DAILY_LIMIT；
     * 600000031→RATE_LIMIT；600000028/029/010→IGNORE；其余→FAIL。
     */
    private String p2pClassify(JSONObject jo) {
        String code = jo == null ? "" : jo.optString("code", "");
        if ("600000027".equals(code)) {
            return "DAILY_LIMIT";
        }
        if ("600000031".equals(code)) {
            return "RATE_LIMIT";
        }
        if ("600000028".equals(code) || "600000029".equals(code) || "600000010".equals(code)) {
            return "IGNORE";
        }
        return "FAIL";
    }

    /**
     * 0.1905 P0-5：[4] failMessage——`resp.desc || ''`。
     */
    private String p2pFailMessage(JSONObject jo) {
        return jo == null ? "" : jo.optString("desc", "");
    }

    /**
     * 0.1905 P0-5：[5] fetchCode——调 shareP2P 取自己的分享码；无 shareId 或
     * finishShareTired 为真则返回 null。解析失败也返回 null（F 的外层 catch 同效）。
     */
    private String p2pFetchCode() {
        try {
            String result = AntOrchardRpcCall.shareP2P();
            if (result == null || result.isEmpty()) {
                return null;
            }
            JSONObject jo = new JSONObject(result);
            String shareId = jo.optString("shareId", "");
            if (shareId.isEmpty() || jo.optBoolean("finishShareTired", false)) {
                return null;
            }
            return shareId;
        } catch (Throwable t) {
            Log.err(TAG, "p2pFetchCode err:", t);
            return null;
        }
    }

    /**
     * 0.1905 P0-5：[6] ma 的 upload.uploadAssistCode——AssistTask.js F [6]：
     * 当日已传（hasToday(key+':助力码已上传')）则返 false；否则 fetchCode 取码，
     * 无码返 false；有码则 XR POST 到 HttpSettings.ADD_ASSIST_CODE + key + '/' + userId
     * 并记当日标记。mod 无 XR 服务端、POST 无法移植（见 spec-0.1905 §4③）：取到码后
     * 只记一行不带码值的日志并打当日标记，返回 true；无码返回 false。
     */
    private boolean uploadOrchardAssistCode() {
        try {
            // 已上传当日标记随分享助力✓：强制选中绕过重取（码值不进日志、无副作用）
            if (doneToday(P2P_CODE_UPLOADED_FLAG, assistFriend)) {
                return false;
            }
            String shareId = p2pFetchCode();
            if (shareId == null) {
                return false;
            }
            // 0.1906 补遗：码值不进日志（shareId 含 userId，日志不记标识符）。
            OrchardLog.runtime("助力码已取回（码值不进日志）");
            Status.flagToday(P2P_CODE_UPLOADED_FLAG, userId);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "uploadOrchardAssistCode err:", t);
            return false;
        }
    }

    /**
     * 好友助力——0.1905 P0-5：AssistTask.js D runAssist 的完整移植（适配器 [6] 缺省值版）。
     * 流程：① 每日门控（XR isDone 缺省 → hasToday('AntOrchardP2P:已助力')，即
     * P2P_DONE_FLAG；旧 orchardAssistLimit 旗改名对齐，见 spec §4）；② 逐好友 extract→invoke→
     * isSuccess/classify；③ SUCCESS 记成功行（XR：displayName+'助力成功['+userId+']'，
     * mod 沿用好友显示名）；④ DAILY_LIMIT/WEEK_LIMIT 记上限行并停轮（DAILY_LIMIT 打
     * 当日完成标记，WEEK_LIMIT 打周满标记；classify 永不返回 WEEK_LIMIT，该支是死代码、
     * 为框架完整保留）；⑤ RATE_LIMIT 睡 P2P_RATE_LIMIT_SLEEP_MS 后继续；
     * ⑥ IGNORE 不耗预算、FAIL 耗 1 预算（maxFailures=3，耗尽停轮）；⑦ 单项异常
     * （含无响应/解析失败）记栈、耗 1 预算，abortOnItemError=true 故立即断轮。
     * XR 无对应物的 mod 保留：逐好友当日标记（静态列表需自过滤）、好友间 4s 节流
     * （XR 适配器无 itemSleep；D 的 itemSleep 检查只在非末项且预算未耗尽时跑，本实现同形；
     * 4s 取 02:00 拉数实测 pacing，见 spec-0.1906 §1）。
     */
    private void orchardAssistFriend() {
        // 助力上限标记永不绕（上限类），强制选中也照读
        if (limitFlagToday(P2P_DONE_FLAG)) {
            Log.taskSkipped("农场助力", "今天助力他人的次数已到上限");
            return;
        }
        Set<String> friendList = assistFriendList.getValue();
        if (friendList == null || friendList.isEmpty()) {
            Log.taskSkipped("农场助力", "助力好友列表是空的");
            return;
        }
        int alreadyDone = 0;
        int noCode = 0;
        int assistSuccess = 0;
        int assistFail = 0;
        boolean assistLimit = false;
        int failuresLeft = P2P_MAX_FAILURES;
        try {
            int index = 0;
            int size = friendList.size();
            for (String friendId : friendList) {
                if (failuresLeft <= 0) {
                    break;
                }
                boolean isLast = (++index >= size);
                try {
                    // 逐好友当日标记（成功/失败都打）不绕：绕了会对同一人重复助力
                    if (limitFlagToday("orchardAssist:" + friendId)) {
                        alreadyDone++;
                        continue;
                    }
                    // [0] extract：mod 无好友已存 shareId 来源（XR 列表由服务端带 shareId），
                    // 恒走合成支；复用支保留在 p2pShareCode 内。
                    String code = AntOrchardRpcCall.p2pShareCode(friendId, null);
                    if (code == null || code.isEmpty()) {
                        noCode++;
                        continue;
                    }
                    // [1] invoke：无响应/空串时 new JSONObject 抛错，走单项异常支
                    //（XR：null.success 抛 TypeError，同样走 D 的单项 catch）。
                    String result = AntOrchardRpcCall.achieveBeShareP2P(code);
                    JSONObject jo = new JSONObject(result);
                    String outcome = p2pIsSuccess(jo) ? "SUCCESS" : p2pClassify(jo);
                    String showName = UserIdMap.getShowName(friendId);
                    if ("SUCCESS".equals(outcome)) {
                        // successCostsBudget 未定义 → 成功不耗预算。
                        assistSuccess++;
                        OrchardLog.runtime("助力成功[" + showName + "]");
                        Status.flagToday("orchardAssist:" + friendId, userId);
                    } else if ("DAILY_LIMIT".equals(outcome) || "WEEK_LIMIT".equals(outcome)) {
                        if ("DAILY_LIMIT".equals(outcome)) {
                            Status.flagToday(P2P_DONE_FLAG, userId);
                        } else {
                            Status.flagToday(P2P_WEEK_DONE_FLAG, userId);
                        }
                        assistLimit = true;
                        OrchardLog.runtime("今日助力他人次数已到上限");
                        failuresLeft = 0;
                    } else {
                        if ("RATE_LIMIT".equals(outcome)) {
                            TimeUtil.sleep(P2P_RATE_LIMIT_SLEEP_MS);
                        } else if (!"IGNORE".equals(outcome)) {
                            failuresLeft--;
                        }
                        assistFail++;
                        OrchardLog.runtime("助力失败[" + showName + "]" + p2pFailMessage(jo));
                        Status.flagToday("orchardAssist:" + friendId, userId);
                    }
                } catch (Throwable t) {
                    // D 单项 catch：记栈、耗 1 预算；abortOnItemError=true → 断轮。
                    Log.err(TAG, "orchardAssistFriend err:", t);
                    assistFail++;
                    failuresLeft--;
                    break;
                }
                // D 的 itemSleep 检查：有 sleep 且非末项且预算未耗尽才睡。
                // XR 适配器无 itemSleep，mod 保留 5s 节流（见方法注释）。
                if (!isLast && failuresLeft > 0) {
                    TimeUtil.sleep(P2P_ITEM_SLEEP_MS);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardAssistFriend err:", t);
        }
        if (assistSuccess > 0 || assistFail > 0 || assistLimit) {
            // 计数不按人拆：整轮一个「农场助力」任务，逐人结果只进运行过程行
            String detail = "成功 " + assistSuccess + " 人、失败 " + assistFail + " 人"
                    + (assistLimit ? "，今日助力他人次数已到上限" : "")
                    + (alreadyDone > 0 ? "，今天已助力过 " + alreadyDone + " 人" : "")
                    + (noCode > 0 ? "，取不到分享码 " + noCode + " 人" : "");
            if (assistFail > 0) {
                OrchardLog.task("农场助力", assistSuccess > 0 ? Log.Bucket.PARTIAL : Log.Bucket.FAILED,
                        (assistSuccess > 0 ? "部分完成：" : "") + detail);
            } else if (assistSuccess > 0) {
                OrchardLog.task("农场助力", Log.Bucket.SUCCESS, detail);
            } else {
                OrchardLog.task("农场助力", Log.Bucket.SKIPPED, detail);
            }
        }
        if (Log.currentScopeEmpty()) {
            // 列表里的人今天全助力过了（或全取不到分享码）：这是最常见的空轮，
            // 原来配置项是「未上报」，跟助力根本没跑长得一样
            Log.taskSkipped("农场助力", noCode > 0 && alreadyDone == 0
                    ? "列表里 " + noCode + " 个好友都取不到分享码"
                    : "列表里的好友今天都助力过了（" + alreadyDone + " 个"
                    + (noCode > 0 ? "，另有 " + noCode + " 个取不到分享码" : "") + "）");
        }
    }

    /**
     * 0.1901 P0-1：Ba [65]——子场景活动入口（XR ra 顺序：Aa 之后、Ca 之前）。
     * 查询全部 7 类活动并按 activityType 分发。WISH FINISHED 时按 XR 递归重查全表。
     * 注意：0.1901 之前本方法取 activityType 参数、却原样传给 RpcCall 当 treeLevel
     * （拼成 treeLevel:"WISH" 的参数错位 bug），现已改为无参、treeLevel 传当前树等级。
     */
    private void querySubplotsActivity() {
        try {
            // U-3：treeLevel 取当前树等级（首轮 1）；treeStageLevel 在 checkOrchardOpen
            // 的 handleTaobaoData 里已解析（无树/未解析时为 0，取 1）。
            int level = treeStageLevel > 0 ? treeStageLevel : 1;
            String result = AntOrchardRpcCall.querySubplotsActivity(String.valueOf(level));
            JSONObject jo = new JSONObject(result);
            if (!OrchardLog.resultCodeOk(jo)) {
                return;
            }

            JSONArray activityList = jo.optJSONArray("subplotsActivityList");
            if (activityList == null) {
                return;
            }
            for (int i = 0; i < activityList.length(); i++) {
                JSONObject activity = activityList.optJSONObject(i);
                if (activity == null) {
                    continue;
                }
                String type = activity.optString("activityType", "");
                if ("WISH".equals(type)) {
                    handleWishActivity(activity);
                } else if ("DEFOLIATION".equals(type)) {
                    handleDefoliationActivity(activity);
                } else if ("LOTTERY_PLUS".equals(type)) {
                    handleLotteryPlusActivity(activity);
                } else if ("CAMP_TAKEOVER".equals(type)) {
                    // 0.1901：XR 的 Ba 不处理 CAMP_TAKEOVER（U-25）；mod 现有处理保留，不动。
                    handleCampTakeoverActivity(activity);
                }
                // BATTLE / HELP_FARMER / LIMITED_TIME_CHALLENGE：XR 的 Ba 无分支，直接跳过。
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySubplotsActivity err:", t);
        }
    }

    /**
     * 0.1901 P0-1：DEFOLIATION 落叶（Ba [65] 偏移 773–921）。
     * extend.convertManureStatus 为真 → triggerSubplotsActivity（activityId 写死
     * "antorchard_defoliation"，无 optionKey，source "senlinluoye"），响应 extend 取
     * manureCount 记“农场落叶+Ng”。
     */
    private void handleDefoliationActivity(JSONObject activity) {
        try {
            JSONObject extend = new JSONObject(activity.optString("extend", "{}"));
            if (!extend.optBoolean("convertManureStatus", false)) {
                return;
            }
            String result = AntOrchardRpcCall.triggerSubplotsActivityDefoliation();
            JSONObject jo = new JSONObject(result);
            if (!OrchardLog.resultCodeOk(jo)) {
                OrchardLog.fail("农场落叶", "农场落叶", "落叶兑换",
                        "triggerSubplotsActivity(DEFOLIATION)", jo,
                        "记失败，下轮再试", false, "阶段=handleDefoliationActivity");
                return;
            }
            JSONObject respExtend = jo.optJSONObject("extend");
            if (respExtend == null) {
                respExtend = new JSONObject(jo.optString("extend", "{}"));
            }
            int manure = respExtend.optInt("manureCount", 0);
            if (manure > 0) {
                roundManure += manure;
                roundSuccess++;
                OrchardLog.task("农场落叶", Log.Bucket.SUCCESS,
                        "获得 " + manure + "g 肥料（克数取兑换响应）");
                Log.addReward("肥料g", manure);
                roundTasks++;
            } else {
                OrchardLog.task("农场落叶", Log.Bucket.PENDING,
                        "兑换已确认，但响应未带克数，收益未计");
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleDefoliationActivity err:", t);
        }
    }

    /**
     * 0.1901 P0-1：LOTTERY_PLUS 七日礼包（Ba [65] 偏移 368–772）。
     * extend.endTime 为未来时间戳才继续（XR 门控）；其余逻辑复用现有 drawLotteryPlus
     *（extend 含 itemId 与 userSevenDaysGiftsItem，与其入参 shape 一致）。
     * 与 checkOrchardOpen 处的 drawLotteryPlus 调用幂等（当日标记 + received 检查）。
     */
    private void handleLotteryPlusActivity(JSONObject activity) {
        try {
            JSONObject extend = new JSONObject(activity.optString("extend", "{}"));
            long endTime = extend.optLong("endTime", 0);
            if (endTime <= 0 || endTime < System.currentTimeMillis()) {
                return;
            }
            if (!extend.has("itemId") || !extend.has("userSevenDaysGiftsItem")) {
                return;
            }
            drawLotteryPlus(extend);
        } catch (Throwable t) {
            Log.err(TAG, "handleLotteryPlusActivity err:", t);
        }
    }

    /**
     * 处理许愿活动
     */
    private void handleWishActivity(JSONObject activity) {
        try {
            String activityId = activity.getString("activityId");
            String status = activity.getString("status");

            // 已完成则领取奖励
            if ("FINISHED".equals(status)) {
                // 0.1904 P0-4：wa [66] 的体只有 activityId + F()，无 activityType 字段。
                String result = AntOrchardRpcCall.receiveOrchardRights(activityId);
                JSONObject jo = new JSONObject(result);
                if (OrchardLog.resultCodeOk(jo)) {
                    int amount = jo.getInt("amount");
                    // 递归重查会再碰到这个活动：同键报，领过了状态也变了，不会双计；
                    // 收益是累加的，所以只在真领到这一处加
                    OrchardLog.task("农场许愿::" + activityId, "农场许愿", Log.Bucket.SUCCESS,
                            "完成承诺，获得 " + amount + "g 肥料（克数取领奖响应）");
                    Log.addReward("肥料g", amount);
                    querySubplotsActivity(); // 重新查询状态（0.1901：XR 的 Ba 递归，重查全表）
                } else {
                    OrchardLog.fail("农场许愿::" + activityId, "农场许愿", "许愿领奖",
                            "receiveOrchardRights", jo,
                            "记失败，下轮再试", false, "阶段=handleWishActivity");
                }
                return;
            }

            // 未开始则许下承诺
            if ("NOT_STARTED".equals(status)) {
                Integer mainCount = orchardSpreadManureCount.getValue();
                int targetCount = mainCount != null && mainCount >= 10 ? 10 : (mainCount != null && mainCount >= 3 ? 3 : 0);

                if (targetCount > 0) {
                    String extendStr = activity.optString("extend", "");
                    if (extendStr.isEmpty()) {
                        return;
                    }
                    JSONObject extend = new JSONObject(extendStr);
                    JSONArray options = extend.optJSONArray("wishActivityOptionList");
                    if (options == null) {
                        return;
                    }

                    for (int i = 0; i < options.length(); i++) {
                        JSONObject option = options.optJSONObject(i);
                        if (option == null) {
                            continue;
                        }
                        if (option.optInt("taskRequire", -1) == targetCount) {
                            String result = AntOrchardRpcCall.triggerSubplotsActivity(activityId, "WISH", option.getString("optionKey"));
                            if (OrchardLog.resultCodeOk(new JSONObject(result))) {
                                // 承诺许下了、肥料还没到：待处理，不算完成也不计收益
                                OrchardLog.task("农场许愿::" + activityId, "农场许愿",
                                        Log.Bucket.PENDING,
                                        "已许下承诺（每日施肥 " + targetCount + " 次），奖励未到");
                            } else {
                                OrchardLog.task("农场许愿::" + activityId, "农场许愿",
                                        Log.Bucket.PENDING, "许下承诺未确认，下轮再试");
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleWishActivity err:", t);
        }
    }

    /**
     * 处理营地接管活动
     */
    private void handleCampTakeoverActivity(JSONObject activity) {
        try {
            JSONObject extend = new JSONObject(activity.optString("extend", "{}"));
            JSONObject currentInfo = extend.optJSONObject("currentActivityInfo");
            if (currentInfo == null) {
                return;
            }
            String status = currentInfo.optString("activityStatus");

            // 待选择奖励
            if ("TO_CHOOSE_PRIZE".equals(status)) {
                JSONArray prizes = currentInfo.getJSONArray("recommendPrizeList");
                for (int i = 0; i < prizes.length(); i++) {
                    JSONObject prize = prizes.getJSONObject(i);
                    if ("FEILIAO".equals(prize.getString("prizeType"))) {
                        String result = AntOrchardRpcCall.choosePrize(prize.getString("sendOrderId"));
                        JSONObject jo = new JSONObject(result);
                        if (OrchardLog.resultCodeOk(jo)) {
                            JSONObject ci = jo.optJSONObject("currentActivityInfo");
                            JSONObject cp = ci == null ? null : ci.optJSONObject("currentPrize");
                            String prizeName = cp == null ? "" : cp.optString("prizeName");
                            // 只是选了奖、任务还没做：待处理
                            OrchardLog.task("速成奖励选奖", Log.Bucket.PENDING,
                                    "已接受挑战并选择奖励[" + prizeName + "]，任务未完成");
                        }
                        break;
                    }
                }
            }

            // 待完成任务
            if ("TO_DO_TASK".equals(status)) {
                JSONArray tasks = currentInfo.getJSONArray("taskList");
                handleTaskList(tasks);
                querySubplotsActivity(); // 重新查询状态（0.1901：XR 的 Ba 递归，重查全表）
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleCampTakeoverActivity err:", t);
        }
    }

    /**
     * 0.1922 P0-15：触发摇钱树领奖（XR Ia [80] 直接触发，不查 revenuePage）。
     * 无论成败都留痕（原实现失败时静默，导致"到底是没收益还是接口不通"无法判断）。
     * <p>金额取 XR 的 result.awardInfo.awardList[0].amountStr，记
     * 「余额宝+{amountStr}元」；amountStr 缺失时退回旧 totalAmount，再缺失
     * 记通用行（XR 会原样记 `余额宝+undefined元`，mod 不复现该字面）。
     */
    private void triggerYebMoneyTreeOnce() {
        try {
            String triggerResult = AntOrchardRpcCall.triggerYebMoneyTree();
            JSONObject triggerJo = new JSONObject(triggerResult);
            // 该接口响应内容在 result 对象里（外层无 resultCode/success），checkResultCode 会误判失败，
            // 故优先看 result 是否存在；无 result 时才退回通用判定
            JSONObject result = triggerJo.optJSONObject("result");
            boolean ok = result != null || OrchardLog.resultCodeOk(triggerJo);
            if (!ok) {
                // 原始返回只进诊断，专项/运行只留人话摘要
                OrchardLog.failRaw("摇钱树领奖", "摇钱树领奖", "摇钱树触发领奖", "triggerYebMoneyTree",
                        OrchardLog.codeOf(triggerJo), OrchardLog.messageOf(triggerJo), triggerResult,
                        "记失败，下轮再试", false, "阶段=triggerYebMoneyTreeOnce");
                return;
            }
            // 只记"已受理"：金额是触发响应当次返回的值，不作为"已到账收益"上报
            String amount = "";
            JSONObject awardInfo = result != null ? result.optJSONObject("awardInfo") : null;
            if (awardInfo != null) {
                JSONArray awardList = awardInfo.optJSONArray("awardList");
                if (awardList != null && awardList.length() > 0 && awardList.optJSONObject(0) != null) {
                    amount = awardList.optJSONObject(0).optString("amountStr", "");
                }
                if (amount.isEmpty()) {
                    amount = awardInfo.optString("totalAmount", "");
                }
            }
            // 只证实服务端受理了触发，金额未证实到账：记待处理、不计收益
            OrchardLog.task("摇钱树领奖", Log.Bucket.PENDING,
                    "触发已受理" + (!amount.isEmpty()
                            ? "，响应金额 " + amount + " 元未确认到账，收益未计"
                            : "，到账未确认，收益未计"));
        } catch (Throwable t) {
            Log.err(TAG, "triggerYebMoneyTree err:", t);
        }
    }

    /**
     * 金蛋 Da [73]（0.1898，见 spec-0.1898 §2/§5）：queryGameCenter → mb 赚机会 → 砸蛋。
     * <p>XR Da 原样（`__3385d818.dis.txt` 行 6462–6764）：hasToday('smashedGoldenEgg')
     * 则跳过；queryGameCenter 取 goldenEggInfoVO；c=unsmashed，d=limit-smashed-c；
     * d&gt;0 则 mb 赚机会，赚满（返回 true）时 c+=d；c&gt;0 则一次批量砸 c 个蛋；
     * d&lt;=0 且当前小时&gt;=4 时记今日完成。
     * <p>与旧版的两处偏差已改：① 旧版只在 unsmashed==0 时才赚机会，XR 是 d&gt;0 就赚
     * （无论 unsmashed）；② 旧版赚机会步写死单个 vendor 游戏农场上车车
     * （第一上报即 4007）——XR 的 mb 遍历
     * queryGameCenter 的全部 gameInfoVOS、走厂商上报（db）赚机会，见
     * {@link #earnGoldenEggChances}。queryGameCenter 调失败时退化为只砸
     * orchardIndex 里的现成蛋（不赚机会），下轮再试。
     * <p>0.1899 修正 0.1898 的机制错误：0.1898 的 nb 只建会话（enterGame + 首帧），
     * 真机验证（15:31 轮 + 只读脚本 v2/v3）证明会话本身一分机会都赚不到
     * （表内游戏 + 全套模拟游玩，会话与时长上报全 success，rights 仍 0-&gt;0）；
     * XR farm.log 12-03 11:00 轮证明机会是厂商上报赚的——一步两步登录后连报 8 次、
     * 森林小车车登录后连报 20 次、智商乐消消登录后连报 2 次（见 spec-0.1899 §2）。
     * 故 nb 改走 {@link MiniGameVendorReporter#report}（db），按机会数折算提交次数。
     * <p>0.1900：砸前重查（见方法内注释）——厂商授信异步到账，假设的 c += d 不可靠，
     * 赚完重查 queryGameCenter、砸新鲜的 unsmashedGoldenEggs；新鲜为 0 本轮不砸，
     * 重查失败回退假设值。
     *
     * @param orchardGoldenEggInfo orchardIndex 响应里的 goldenEggInfo（仅作 queryGameCenter
     *                             失败时的退化来源；正常走 queryGameCenter 的 goldenEggInfoVO）
     */
    private void earnGoldenEggChancesAndSmash(JSONObject orchardGoldenEggInfo) {
        // 砸没砸已经有定论了没有：异常收尾靠它，别把砸成的成功同键顶成失败
        boolean eggSettled = false;
        try {
            if (doneToday("AntOrchard::smashedGoldenEgg", drawGameCenterAward)) {
                // 这个当日门只有「机会到上限且过了 4 点」那一处会关；乐园宝箱✓强制选中绕过重查，服务端机会数兜底
                Log.taskSkipped("砸金蛋", "今天的金蛋机会已经到上限了，今天不再查");
                return;
            }
            String resp = AntOrchardRpcCall.queryGameCenter();
            JSONObject gc = null;
            JSONObject egg = null;
            if (resp != null && resp.length() > 0) {
                try {
                    gc = new JSONObject(resp);
                    egg = gc.optJSONObject("goldenEggInfoVO");
                } catch (Throwable t) {
                    OrchardLog.runtime("金蛋 queryGameCenter 解析失败: " + t.getMessage());
                }
            }
            if (egg == null) {
                // 查询失败记失败、不是跳过；退化砸成的蛋另报，两件事不互相遮
                Log.taskResult("金蛋查询", false, (resp == null || resp.length() == 0
                        ? "查游戏中心时服务端没响应" : "游戏中心响应里没有金蛋信息")
                        + "，本轮不赚机会，下轮再试");
                // 退化：只砸 orchardIndex 里的现成蛋，不赚机会（下轮再试）。
                int unsmashed = orchardGoldenEggInfo == null ? 0
                        : orchardGoldenEggInfo.optInt("unsmashedGoldenEggs");
                if (unsmashed > 0) {
                    smashedGoldenEgg(unsmashed);
                } else {
                    Log.taskPending("砸金蛋", "农场首页里也没有现成蛋，本轮没得砸");
                }
                return;
            }
            int limit = egg.optInt("goldenEggLimit");
            int smashed = egg.optInt("smashedGoldenEggs");
            int unsmashed = egg.optInt("unsmashedGoldenEggs");
            int c = unsmashed;
            int d = limit - smashed - c;
            boolean allEarned = false;
            if (d > 0 && gc != null) {
                allEarned = earnGoldenEggChances(gc, d);
                if (allEarned) {
                    c += d;
                }
            }
            // 0.1929：恢复老路——0.1848 的写死农场上车车 hammer（0.1898 删调用，0.1925 只修了
            // 格式没恢复）。遍历（XR Da/mb/nb）先跑；没赚满时用老路补足剩余 d 个机会：
            // GameTask.Orchard_ncscc.report("农场", d)，每机会 3 次上报（requestsPerEgg=2+1 保险）。
            // 2026-12-06 22:33–22:35 RPC 桥实测：taskInfoList 为空仍记账，3 次→+1、46 次→+17，
            // 全 code=1。report() 是异步新线程（1–3 秒间隔），本轮重查时可能未到账，
            // 补上的机会下轮 Da 再砸——与 0.1848 的“本轮 hammer、下轮砸”一致。
            // mb 兜底不移植（2026-12-06 18:27 定：老路管用就只恢复老路）。
            if (d > 0 && !allEarned) {
                OrchardLog.runtime("金蛋老路补足：遍历未赚满，hammer 上车车补 " + d + " 个机会");
                GameTask.Orchard_ncscc.report("农场", d);
                // 老路是异步新线程上报，补的机会这轮多半还没到账，记待处理不记成功
                OrchardLog.task("金蛋机会::农场上车车老路", "金蛋赚机会（农场上车车老路）", Log.Bucket.PENDING, "已异步上报补 " + d + " 个机会，到账未确认，下轮再砸");
            }
            // 0.1900：砸前重查——厂商授信异步到账（0.1899：15:58:14 砸时服务端说 0 个，
            // 16:02 再查已到账 10 个；XR 间隔约 4 秒，mod 只隔 0.2 秒），假设的 c += d
            // 不可靠。重查取新鲜的 unsmashedGoldenEggs 砸；新鲜为 0 本轮不砸（机会在
            // 服务端还在，下轮 Da 会砸）；重查本身失败才回退到假设值 c（不加 sleep，
            // 见 spec-0.1900 §2.1）。
            int smashCount = c;
            boolean requeryOk = false;
            try {
                String freshResp = AntOrchardRpcCall.queryGameCenter();
                if (freshResp != null && freshResp.length() > 0) {
                    JSONObject freshEgg = new JSONObject(freshResp).optJSONObject("goldenEggInfoVO");
                    if (freshEgg != null) {
                        smashCount = freshEgg.optInt("unsmashedGoldenEggs", c);
                        requeryOk = true;
                        OrchardLog.runtime("金蛋砸前重查：新鲜 unsmashed=" + smashCount + "（假设 " + c + "）");
                    }
                }
            } catch (Throwable t) {
                OrchardLog.runtime("金蛋砸前重查失败，回退假设值 " + c + ": " + t.getMessage());
            }
            eggSettled = true;
            if (requeryOk && smashCount <= 0) {
                OrchardLog.runtime("金蛋本轮不砸：重查新鲜 unsmashed=0（机会未到账或已无，下轮再试）");
                if (d > 0) {
                    Log.taskPending("砸金蛋", "本轮报的机会还没到账（重查还是 0 个蛋），下轮再砸");
                } else {
                    Log.taskSkipped("砸金蛋", "今天没有未砸的金蛋了（已砸 " + smashed
                            + (limit > 0 ? "/" + limit : "") + "）");
                }
            } else if (smashCount > 0) {
                smashedGoldenEgg(smashCount);
            } else if (d > 0) {
                // 重查没成功、假设值也是 0：机会没赚满，蛋到没到账也不知道
                Log.taskPending("砸金蛋", "机会没赚满，砸前重查也没成功，本轮没蛋可砸，下轮再试");
            } else {
                Log.taskSkipped("砸金蛋", "今天没有未砸的金蛋了（已砸 " + smashed
                        + (limit > 0 ? "/" + limit : "") + "）");
            }
            if (d <= 0 && java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) >= 4) {
                Status.flagToday("AntOrchard::smashedGoldenEgg", UserIdMap.getCurrentUid());
            }
        } catch (Throwable t) {
            Log.err(TAG, "earnGoldenEggChancesAndSmash err:", t);
            if (!eggSettled) {
                reportException("砸金蛋", t);
            } else if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
    }

    /**
     * mb [74]（0.1898）：遍历 queryGameCenter 的 gameInfoVOS，逐个 nb 赚机会。
     * <p>XR 原样（`__3385d818.dis.txt` 行 6635–6764）：remaining 扣到 &lt;=0 即返回 true；
     * gameThemeList 的 orchardGameInfoList 在真包里不存在（只有 gameThemeItemList），
     * 故主题循环是空操作；兜底 handleTask('2021004170628696', remaining*10,
     * 'nongchangleyuan') 是 aslk2018 厂商游戏「农场文字秀」，走 vendor 上报必 4007
     * （见 spec-0.1898 §1.5），本版不调——赚不满即返回 false，Da 只砸现成蛋，下轮再试。
     *
     * @return true 表示机会已赚满（remaining &lt;= 0）
     */
    private boolean earnGoldenEggChances(JSONObject gameCenterResp, int chancesNeeded) {
        JSONArray games = gameCenterResp.optJSONArray("gameInfoVOS");
        if (games == null) {
            return false;
        }
        int remaining = chancesNeeded;
        for (int i = 0; i < games.length() && remaining > 0; i++) {
            JSONObject game = games.optJSONObject(i);
            if (game == null) {
                continue;
            }
            remaining = playGameCenterGame(game, remaining);
        }
        return remaining <= 0;
    }

    /**
     * nb [77]（0.1899）：取 taskInfoList 里剩余最多的那项，走厂商上报赚机会。
     * <p>XR 原样（`__3385d818.dis.txt` 行 6765–6878）：taskInfoList 为空直接返回；
     * 任一 taskInfo 的 min(remaining, limit-rights) &lt;= 0 即整游戏跳过（[76] some 守卫）；
     * maxRemaining = 各 taskInfo 的 min 值取最大；handleGame 成功才扣减。
     * <p>handleGame 的落点（0.1899 修正）：XR nb 调 B.handleGame(gameUrl, newTodoDesc,
     * 'nongchangleyuan', maxRemaining, true)；hb [402] 按 desc 分流，但 gameInfoVOS 的
     * newTodoDesc 全是「通过1关/合成30次」型（167 个里 0 个匹配 duration 正则），故全走
     * gb（厂商上报）分支——0.1899 之前注释误写「全走 ib 悬浮球分支」，0.1900 修正。
     * XR farm.log 12-03 11:00 轮证明实际赚机会是厂商上报（db）：
     * 一步两步登录后连报 8 次、森林小车车登录后连报 20 次、智商乐消消登录后连报 2 次，
     * 提交数 = ceil(机会数 × 每机会动作数 / every)，与 newTodoDesc 的动作数对得上
     * （见 spec-0.1899 §2）。0.1898 只建会话是错的——真机 v2/v3 脚本证明会话本身
     * （含全套模拟游玩）一分机会都赚不到。故本版直接调
     * {@link MiniGameVendorReporter#report}（db，内含建会话 + 登录 + 提交），
     * 按赚到的机会数扣减 remaining；上报 0 次（不在表里/动作码不明/登录失败，如
     * aslk2018 的 4007）即返回原值、mb 继续下一个游戏，与 XR 遇登录失败跳过的行为一致。
     * gameId 直接取 gameInfoVOS[].gameId（等于 gameUrl 里的 appId）。
     * <p>0.1900：① desc 匹配 XR hb [402] duration 正则时不调厂商上报，改走悬浮球
     * （蛋语境 gameUrl 无悬浮球参数，与 XR 的 ib 同样返回 false，等于跳过）；
     * ② TUYOO/YXMNYS 仅登录厂商直接跳过（登录成功也赚不到机会）。
     *
     * @return 扣减后的 remaining；跳过/失败返回原值
     */
    private int playGameCenterGame(JSONObject game, int remaining) {
        JSONArray taskInfos = game.optJSONArray("taskInfoList");
        if (taskInfos == null || taskInfos.length() == 0) {
            return remaining;
        }
        int maxRemaining = 0;
        for (int i = 0; i < taskInfos.length(); i++) {
            JSONObject t = taskInfos.optJSONObject(i);
            if (t == null) {
                continue;
            }
            int r = Math.min(remaining,
                    t.optInt("rightsTimesLimit", 0) - t.optInt("rightsTimes", 0));
            if (r <= 0) {
                return remaining;
            }
            if (r > maxRemaining) {
                maxRemaining = r;
            }
        }
        if (maxRemaining <= 0) {
            return remaining;
        }
        String gameId = game.optString("gameId", "");
        if (gameId.isEmpty()) {
            return remaining;
        }
        String title = game.optString("title", gameId);
        String desc = game.optString("newTodoDesc", "");
        // 0.1900：XR hb [402] 分流——desc 匹配 duration 正则（测试/观战/做客/体验/玩 +
        // 数字 + 秒/分钟）走悬浮球 ib，不走厂商上报。12-03 包 167 个 desc 里 0 个匹配，
        // 故今日行为不变；匹配时走现成的 floatingBall（蛋语境 gameUrl 无
        // channelTaskPassThrough/trafficDriverId，与 XR 的 ib 同样返回 false，不发 RPC），
        // 记日志后跳过。
        if (isDurationDesc(desc)) {
            floatingBall(game.optString("gameUrl", ""), maxRemaining, title);
            OrchardLog.runtime("金蛋赚机会[" + title + "]跳过：时长型 desc，XR 走悬浮球（本语境无悬浮球参数）：" + desc);
            return remaining;
        }
        // 0.1900：仅登录厂商（TUYOO/YXMNYS）登录成功也赚不到机会——report() 只登录
        // 不提交却返回 n 次（三国冰河时代假「10/10」），蛋路径直接跳过。
        if (MiniGameVendorReporter.isLoginOnlyVendor(gameId)) {
            OrchardLog.runtime("金蛋赚机会[" + title + "]跳过：仅登录厂商（"
                    + MiniGameVendorReporter.vendorName(gameId) + "），登录不赚机会");
            return remaining;
        }
        // 解析 newTodoDesc：'<动作><N><单位>+<M>#egg#'，N=每得 1 次机会要做的游戏内动作数，
        // M=每完成一次给的机会数（如 '通过1关+1#egg#' N=1 M=1；'开20辆车+1#egg#' N=20 M=1）。
        int[] nm = parseEggDesc(desc);
        if (nm == null) {
            OrchardLog.runtime("金蛋赚机会[" + title + "]跳过：newTodoDesc 无法解析（" + desc + "）");
            return remaining;
        }
        int perChance = nm[0];
        int perComplete = nm[1];
        String action = MiniGameVendorReporter.resolveAction(gameId, desc);
        if (action.isEmpty()) {
            OrchardLog.runtime("金蛋赚机会[" + title + "]跳过：无法确定动作码（" + desc + "）");
            return remaining;
        }
        int every = MiniGameTaskTable.everyOf(gameId, action);
        if (every <= 0) {
            OrchardLog.runtime("金蛋赚机会[" + title + "]跳过：动作 " + action + " 无 every");
            return remaining;
        }
        // 目标游戏内动作数 = 机会数 × 每机会动作数 / 每完成机会数；提交次数 = ceil(目标 / every)。
        // 与 XR farm.log 12-03 11:00 对得上：一步两步 8 机会×1/1 every=1 → 8 次；
        // 森林小车车 10 机会×20/1 every=10 → 20 次；智商乐消消 1 机会×20/1 every=10 → 2 次。
        int target = maxRemaining * perChance / perComplete;
        int times = Math.max(1, (target + every - 1) / every);
        int done = MiniGameVendorReporter.report(gameId, title, "nongchangleyuan", action, times, "AntOrchard");
        // 只报真发了厂商上报的游戏：前面那些时长型、仅登录厂商、解析不了的是
        // 资格筛选（游戏中心一两百个游戏），数成跳过会把计数淹了
        String chanceKey = "金蛋机会::" + gameId;
        if (done <= 0) {
            // 厂商一次都没收（登录失败这类）：遍历还会接着试后面的游戏，记待处理
            OrchardLog.task(chanceKey, "金蛋赚机会[" + title + "]", Log.Bucket.PENDING,
                    "厂商上报未被接收，机会未赚到");
            return remaining;
        }
        int earned = done * every * perComplete / perChance;
        if (earned <= 0) {
            OrchardLog.task(chanceKey, "金蛋赚机会[" + title + "]", Log.Bucket.PENDING,
                    "上报已发，但折算机会为 0，到账未确认");
            return remaining;
        }
        // 上报成算这个游戏做完了；机会数是本地折算、服务端还没确认到账，不进收益，
        // 真到账的蛋在砸蛋那一步按回包的肥料克数记
        OrchardLog.task(chanceKey, "金蛋赚机会[" + title + "]", Log.Bucket.SUCCESS,
                "上报 " + done + "/" + times + " 次，折算 +" + earned + " 次机会（到账未确认，收益未计）");
        return remaining - earned;
    }

    /** XR hb [402] 的 duration 正则：desc 匹配则走悬浮球 ib，不走厂商上报。 */
    private static final java.util.regex.Pattern DURATION_DESC_PATTERN =
            java.util.regex.Pattern.compile("(测试|观战|做客|体验|玩)[\\S\\s]*\\d+\\s*(秒|s|分钟|min)");

    private static boolean isDurationDesc(String desc) {
        return desc != null && DURATION_DESC_PATTERN.matcher(desc).find();
    }

    /**
     * 解析砸蛋机会描述：'&lt;动作&gt;&lt;N&gt;&lt;单位&gt;+&lt;M&gt;#egg#'。
     * @return int[2] = {N 每机会动作数, M 每完成机会数}；解析失败返回 null。
     */
    private static int[] parseEggDesc(String desc) {
        if (desc == null || desc.isEmpty()) {
            return null;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)[^0-9+]*\\+(\\d+)#egg#").matcher(desc);
        if (!m.find()) {
            return null;
        }
        try {
            int n = Integer.parseInt(m.group(1));
            int mm = Integer.parseInt(m.group(2));
            if (n <= 0 || mm <= 0) {
                return null;
            }
            return new int[]{n, mm};
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 砸金蛋（XR Da [73] 原样）。
     * <p>0.1897：旧版逐个调 smashedGoldenEgg（注释称“RPC 方法不支持批量”）是错的——
     * XR Da 一次调 batchSmashCount=c（c=unsmashedGoldenEggs），体是
     * {@code "batchSmashCount": c + F()}（F() 默认 sceneCode ORCHARD、
     * source ch_appcenter__chsub_commonapp、version 20261022.01，见 F [7] 行 192–248）；
     * 旧体缺 batchSmashCount、"seneCode" 拼错（少个 c）、source 9patch、
     * version 20250812.01，四处与 XR 不符。响应 batchSmashedList 逐项 manureCount
     * 求和记一条「砸金蛋+Xg」（Da 行 193–280）。无蛋可砸时不调（调用方已守卫）。
     * <p>0.1898：蛋的来源由 Da/mb/nb（{@link #earnGoldenEggChancesAndSmash}）接管——
     * queryGameCenter 遍历建会话赚机会，不再走 vendor（见 spec-0.1898 §2）。
     */
    private void smashedGoldenEgg(int unsmashedGoldenEggs) {
        try {
            if (unsmashedGoldenEggs <= 0) {
                return;
            }
            String response = AntOrchardRpcCall.smashedGoldenEgg(unsmashedGoldenEggs);
            JSONObject jo = new JSONObject(response);
            if (!OrchardLog.resultCodeOk(jo)) {
                OrchardLog.fail("砸金蛋", "砸金蛋", "砸金蛋", "smashedGoldenEgg", jo,
                        "记失败，下轮再试", false, "砸蛋个数=" + unsmashedGoldenEggs);
                return;
            }
            int total = 0;
            JSONArray batchSmashedList = jo.optJSONArray("batchSmashedList");
            if (batchSmashedList != null) {
                for (int j = 0; j < batchSmashedList.length(); j++) {
                    JSONObject smashedItem = batchSmashedList.optJSONObject(j);
                    if (smashedItem != null) {
                        total += smashedItem.optInt("manureCount", 0);
                    }
                }
            }
            if (total > 0) {
                OrchardLog.task("砸金蛋", Log.Bucket.SUCCESS,
                        "获得 " + total + "g 肥料（克数取砸蛋响应合计）");
                Log.addReward("肥料g", total);
            } else {
                OrchardLog.task("砸金蛋", Log.Bucket.PENDING,
                        "砸蛋已确认，但响应未带肥料克数，收益未计");
            }
        } catch (Throwable t) {
            Log.err(TAG, "smashedGoldenEgg err:", t);
            reportException("砸金蛋", t);
        }
    }

    /**
     * 回访奖励（XR jb [64]，0.1916 P0-9）。
     * <p>门控：currentSignItem 不存在或 signed==true 时直接返回（jb off 0–18）；
     * 否则调 receiveOrchardVisitAward 两次（tmall 体 + widget 体），合并两次
     * 响应的 orchardVisitAwardList，逐项记「完成[awardDesc]+awardCount g」
     * （jb off 130–204）。不查 success/resultCode，不碰轮次计数（jb 不碰）。
     * 调用点：orchardListTask() 每遍拉取成功后、handleSignTask 之前
     * （XR za [60] off 112，jb 在任务循环之前；重拉每遍都调）。
     *
     * @param currentSignItem 本遍 orchardListTask 响应的
     *                        signTaskInfo.currentSignItem（可为 null）
     */
    private void receiveOrchardVisitAward(JSONObject currentSignItem) {
        try {
            if (currentSignItem == null || currentSignItem.optBoolean("signed", false)) {
                return;
            }
            JSONArray awards = new JSONArray();
            appendVisitAwards(awards, AntOrchardRpcCall.receiveOrchardVisitAwardTmall());
            appendVisitAwards(awards, AntOrchardRpcCall.receiveOrchardVisitAwardWidget());
            int visitTotal = 0;
            int visitItems = 0;
            for (int i = 0; i < awards.length(); i++) {
                JSONObject award = awards.optJSONObject(i);
                if (award == null) {
                    continue;
                }
                visitItems++;
                visitTotal += award.optInt("awardCount");
                OrchardLog.runtime("回访奖励[" + award.optString("awardDesc") + "] +"
                        + award.optInt("awardCount") + "g");
            }
            if (visitItems > 0) {
                // 计数不按奖励项拆：合并一个「回访奖励」，克数取领奖响应列表合计
                OrchardLog.task("回访奖励", Log.Bucket.SUCCESS,
                        visitItems + " 项，获得 " + visitTotal + "g 肥料（克数取领奖响应合计）");
                if (visitTotal > 0) {
                    Log.addReward("肥料g", visitTotal);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveOrchardVisitAward err:", t);
        }
    }

    /**
     * jb [64] off 40–60 / 98–127：取响应 ?.orchardVisitAwardList ?? [] 并入
     * 累计列表；响应为空、解析失败或字段缺失即跳过该路（XR 的 ?? [] 同形）。
     * XR 里 requestString 直接返回对象、无解析步；mod 的字符串解析失败无 XR
     * 对应物——跳过该路后继续走另一路（XR 里第一路返回 null 时第二路照常执行，
     * 不是全函数返回）。
     */
    private void appendVisitAwards(JSONArray awards, String response) {
        try {
            if (response == null || response.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(response);
            JSONArray list = jo.optJSONArray("orchardVisitAwardList");
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.length(); i++) {
                awards.put(list.opt(i));
            }
        } catch (Throwable t) {
            Log.err(TAG, "appendVisitAwards err:", t);
        }
    }

    /**
     * 限时挑战活动
     */
    private void limitedTimeChallenge() {
        try {
            // 使用无参版本，因为你的RPC方法不支持参数
            String response = AntOrchardRpcCall.orchardSyncIndex();
            JSONObject root = new JSONObject(response);

            if (!OrchardLog.resultCodeOk(root)) {
                OrchardLog.failRaw("农场限时挑战", "农场限时挑战", "限时挑战查询", "orchardSyncIndex",
                        OrchardLog.codeOf(root), OrchardLog.messageOf(root), response,
                        "记失败，本轮结束", false, "阶段=limitedTimeChallenge");
                return;
            }

            JSONObject challenge = root.optJSONObject("limitedTimeChallenge");
            if (challenge == null) {
                OrchardLog.task("农场限时挑战", Log.Bucket.SKIPPED, "当前没有限时挑战活动");
                return;
            }

            int currentRound = challenge.optInt("currentRound", 0);
            if (currentRound <= 0) {
                OrchardLog.task("农场限时挑战", Log.Bucket.PENDING, "活动轮次信息不完整，下轮再试");
                return;
            }

            JSONArray taskArray = challenge.optJSONArray("limitedTimeChallengeTasks");
            if (taskArray == null) {
                OrchardLog.task("农场限时挑战", Log.Bucket.PENDING, "活动任务列表不完整，下轮再试");
                return;
            }

            int targetIdx = currentRound - 1;
            if (targetIdx < 0 || targetIdx >= taskArray.length()) {
                OrchardLog.task("农场限时挑战", Log.Bucket.PENDING, "当前轮次与任务列表对不上，下轮再试");
                return;
            }

            JSONObject roundTask = taskArray.optJSONObject(targetIdx);
            if (roundTask == null) {
                OrchardLog.task("农场限时挑战", Log.Bucket.PENDING, "第 " + currentRound + " 轮任务信息不完整，下轮再试");
                return;
            }

            boolean ongoing = roundTask.optBoolean("ongoing", false);
            String MtaskStatus = roundTask.optString("taskStatus");
            String MtaskId = roundTask.optString("taskId");
            int MawardCount = roundTask.optInt("awardCount", 0);

            if ("FINISHED".equals(MtaskStatus) && ongoing) {
                OrchardLog.runtime("第 " + currentRound + " 轮 奖励未领取，尝试领取");
                String awardResp = AntOrchardRpcCall.receiveTaskAward("ORCHARD_LIMITED_TIME_CHALLENGE", MtaskId);
                JSONObject joo = new JSONObject(awardResp);
                if (OrchardLog.resultCodeOk(joo)) {
                    OrchardLog.task("农场限时挑战", Log.Bucket.SUCCESS,
                            "第 " + currentRound + " 轮奖励已领取"
                                    + (MawardCount > 0
                                            ? "，面额 " + MawardCount + "g（克数取任务面额，领取响应已确认，收益未计）"
                                            : "，响应未带克数，收益未计"));
                } else {
                    OrchardLog.fail("农场限时挑战", "农场限时挑战", "限时挑战领奖", "receiveTaskAward", joo,
                            "记失败，下轮再试", false, "轮次=" + currentRound);
                }
                return;
            }

            if (!"TODO".equals(roundTask.optString("taskStatus"))) {
                OrchardLog.task("农场限时挑战", Log.Bucket.SKIPPED, "第 " + currentRound + " 轮任务当前不用做");
                return;
            }

            JSONArray childTasks = roundTask.optJSONArray("childTaskList");
            if (childTasks == null) {
                OrchardLog.task("农场限时挑战", Log.Bucket.PENDING, "第 " + currentRound + " 轮子任务列表不完整，下轮再试");
                return;
            }

            OrchardLog.runtime("限时挑战第 " + currentRound + " 轮共 " + childTasks.length() + " 个子任务，开始处理");

            for (int i = 0; i < childTasks.length(); i++) {
                JSONObject child = childTasks.optJSONObject(i);
                if (child == null || !"TODO".equals(child.optString("taskStatus"))) {
                    continue;
                }

                String childTaskId = child.optString("taskId", "未知ID");
                String actionType = child.optString("actionType");
                String groupId = child.optString("groupId");
                String sceneCode = child.optString("sceneCode");

                if ("GROUP_1_STEP_3_GAME_WZZT_30s".equals(groupId)) {
                    continue;
                }

                OrchardLog.runtime("限时挑战子任务 " + (i + 1) + " 开始处理");

                switch (actionType) {
                    case "SPREAD_MANURE":
                        int taskRequire = child.optInt("taskRequire", 0);
                        int taskProgress = child.optInt("taskProgress", 0);
                        int need = taskRequire - taskProgress;
                        if (need > 0 && !switchOn(orchardSpreadManure)) {
                            // 施肥是消耗类：限时挑战开关/强制选中不替用户决定施肥，
                            // 「农场施肥」开关关着就跳过该子任务（照 gr 门控）
                            OrchardLog.task("农场限时挑战施肥", Log.Bucket.SKIPPED,
                                    "需先开开关：农场施肥 | 开启，本轮跳过施肥子任务");
                        } else if (need > 0) {
                            need = Math.min(need, 20);
                            OrchardLog.runtime("施肥任务需补充 " + need + " 次");
                            for (int j = 0; j < need; j++) {
                                // 修复：传递正确的wua参数
                                String wua = getWua();
                                String spreadResultStr = AntOrchardRpcCall.orchardSpreadManure("main", false, wua);
                                JSONObject resultJson = new JSONObject(spreadResultStr);
                                if (!OrchardLog.resultCodeOk(resultJson)) {
                                    OrchardLog.fail("农场限时挑战施肥", "农场限时挑战施肥", "限时挑战施肥",
                                            "orchardSpreadManure", resultJson,
                                            "记失败，本轮结束", false, "第几次=" + (j + 1));
                                    return;
                                }
                                OrchardLog.runtime("限时挑战施肥第 " + (j + 1) + " 次已确认");
                            }
                            OrchardLog.task("农场限时挑战施肥", Log.Bucket.SUCCESS, "已施肥 " + need + " 次");
                        }
                        break;

                    case "GAME_CENTER":
                        String r = AntOrchardRpcCall.noticeGame("2021004165643274");
                        JSONObject jr = new JSONObject(r);
                        if (OrchardLog.resultCodeOk(jr)) {
                            OrchardLog.task("农场限时挑战游戏任务", Log.Bucket.PENDING,
                                    "游戏触发已受理，子任务完成未确认");
                        } else {
                            OrchardLog.fail("农场限时挑战游戏任务", "农场限时挑战游戏任务", "限时挑战游戏触发",
                                    "noticeGame", jr,
                                    "记失败，下轮再试", false, "阶段=limitedTimeChallenge");
                        }
                        break;

                    case "VISIT":
                        // 广告任务处理（简化为直接完成）
                        JSONObject displayCfg = child.optJSONObject("taskDisplayConfig");
                        if (displayCfg == null || displayCfg.optString("targetUrl", "").isEmpty()) {
                            OrchardLog.runtime("限时挑战广告子任务缺少展示配置，跳过该子任务");
                            continue;
                        }

                        // 走统一策略：完成后按列表核对；400000040 时由策略代为伪申报
                        // 注意：这里 childTaskId 作为 taskType 参数传递
                        TaskAttemptPolicy.handle(
                                "orchard::limitedtime::" + sceneCode + "/" + childTaskId,
                                "农场限时挑战广告任务", null,
                                () -> attemptLimitedTimeVisit(sceneCode, childTaskId), OrchardLog::result,
                                new TaskAttemptPolicy.Site("AntOrchardTaskList", "农场限时挑战",
                                        childTaskId, sceneCode,
                                        (k) -> probeLimitedTimeChildStatus(childTaskId))
                                        .withScene("ORCHARD").withSource("ANTFARM_ORCHARD"));
                        break;

                    default:
                        OrchardLog.runtime("限时挑战子任务类型暂不支持，跳过该子任务");
                        break;
                }
            }
        } catch (Throwable t) {
            OrchardLog.task("农场限时挑战", Log.Bucket.FAILED, "限时挑战处理异常，下轮再试");
            Log.err(TAG, "limitedTimeChallenge err:", t);
        }
    }

    // 内部枚举定义
    public enum PlantScene {
        main("主场景"), yeb("余额宝场景");

        private final String nickname;

        PlantScene(String nickname) {
            this.nickname = nickname;
        }

        public String nickname() {
            return nickname;
        }

        public static PlantScene[] getEntries() {
            return values();
        }

        // 用于获取选项列表的静态方法
        public static List<String> getList() {
            List<String> list = new ArrayList<>();
            for (PlantScene scene : values()) {
                list.add(scene.name());
            }
            return list;
        }
    }

    public interface DriveAnimalType {
        int NONE = 0;
        int ALL = 1;
        String[] nickNames = {"不操作", "驱赶所有"};
    }

    public enum TaskStatus {
        TODO, FINISHED, RECEIVED
    }
}