package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.MagicBoxP2eStats;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.StringModelField;
import io.github.aw1y2z.sesame.entity.AlipayChongyaTaskList;
import io.github.aw1y2z.sesame.entity.AlipayMagicBoxP2eTaskList;
import io.github.aw1y2z.sesame.entity.AlipayWanzhuanTaskList;
import io.github.aw1y2z.sesame.util.idMap.MagicBoxP2eTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.WanzhuanTaskListMap;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter;
import io.github.aw1y2z.sesame.model.task.plantingFlowers.PlantingFlowers;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 魔盒：承载外部 HTTP 型活动（业务不经 mobilegw RPC 的活动）。
 * 各功能独立成静态方法，后期云任务下发只需扩展 run() 的调度。
 */
public class MagicBox extends ModelTask {

    private static final String TAG = "MagicBox";

    private BooleanModelField gameCenterP2EPlay;
    private BooleanModelField gameCenterP2ESignIn;
    private BooleanModelField gameCenterP2ETask;
    private BooleanModelField gameCenterP2EGameBrowse;
    private BooleanModelField gameCenterP2EMiniGame;
    private BooleanModelField miniGameTableAutoUpdate;
    private StringModelField miniGameTableUpdateUrl;
    private BooleanModelField gameCenterP2EMilestone;
    private BooleanModelField AutoMagicBoxP2eTaskList;
    private SelectModelField MagicBoxP2eTaskList;
    private BooleanModelField chongyaPlay;
    private BooleanModelField chongyaSignIn;
    private BooleanModelField chongyaTask;
    private BooleanModelField AutoChongyaTaskList;
    private SelectModelField ChongyaTaskList;
    private BooleanModelField wanzhuanPlay;
    private BooleanModelField wanzhuanSignIn;
    private BooleanModelField wanzhuanTask;
    private BooleanModelField AutoWanzhuanTaskList;
    private SelectModelField WanzhuanTaskList;
    // 体育游乐记（2026-12-10 移植自 F + Lovesky 1.5.38 任务自动完成）
    private BooleanModelField sportsPlay;
    private BooleanModelField sportsAutoSupplyPoints;
    private BooleanModelField sportsAutoClaimTaskReward;
    private BooleanModelField sportsAutoDoTasks;
    private IntegerModelField sportsMaxTaskPerRun;
    private BooleanModelField sportsAutoSwitchRecord;
    private IntegerModelField sportsMaxForwardPerRun;
    // 体育完善（2026-12-15 抓包）：前进事件默认开；开新城/提现/帮遛涉及实物与真钱默认关
    private BooleanModelField sportsAutoForwardEvent;
    private BooleanModelField sportsAutoOpenCity;
    private ChoiceModelField sportsOpenCityStrategy;
    private StringModelField sportsOpenCityKeyword;
    private BooleanModelField sportsAutoWithdraw;
    private IntegerModelField sportsWithdrawMinFen;
    private BooleanModelField sportsScratchRemind;
    private BooleanModelField sportsAutoAssist;
    private StringModelField sportsAssistCodes;
    // 种花大作战（2026-12-11 从 OTHER 分组搬进魔盒）：字段本体在种花大作战二级页渲染
    // plantingFlowersPlay 是新增的入口总开关（只管入口内全部是否跑），plantingFlowers 是 F 原有的
    // 自动任务开关（2026-12-11 勘误补回：入口开关不许顶替原开关，原开关原样留在二级页）
    private BooleanModelField plantingFlowersPlay;
    private BooleanModelField plantingFlowers;
    private BooleanModelField plantingFlowersShareEnable;
    private StringModelField plantingFlowersManualToken;
    private StringModelField plantingFlowersManualSecret;
    private StringModelField plantingFlowersAssistListUrl;
    private StringModelField plantingFlowersAssistPushUrl;
    private StringModelField plantingFlowersRecordPushUrl;
    // 我的快递（2026-12-11）：福利加从会员组搬来（字段码 KuaiDiFuLiJia 不变），
    // 裹粒橙从 F 原样移植；字段本体在我的快递二级页渲染
    private BooleanModelField expressPlay;
    private BooleanModelField KuaiDiFuLiJia;
    private BooleanModelField parcelJourney;
    // 花花卡（2026-12-11 移植自 XR HuaHuaKa.js）：入口总开关 + 任务/翻卡两个内开关
    private BooleanModelField huaHuaKaPlay;
    private BooleanModelField huaHuaKaTask;
    private BooleanModelField huaHuaKaFlop;
    // 车神卡（2026-12-11 移植自 XR CarGodCard.js）：只有入口总开关，无内开关
    private BooleanModelField carGodCardPlay;
    // 余额宝（2026-12-11 用户定按组清）：入口总开关 yebPlay，二级页内体验金/养鱼两个内开关
    private BooleanModelField yebPlay;
    private BooleanModelField yebExpGoldPlay;
    private BooleanModelField yebFishPlay;
    // 贴纸世界（2026-12-11 移植自 XR Sticker.js）：只有入口总开关，无内开关
    private BooleanModelField stickerWorldPlay;
    // 3小时公益（2026-12-11 移植自 XR 3小时公益.js）：入口总开关 + 通用 AI 配置
    private BooleanModelField threeHoursPlay;
    private StringModelField threeHoursAiBaseUrl;
    private StringModelField threeHoursAiModel;
    private StringModelField threeHoursAiApiKey;
    private StringModelField threeHoursTtsUrl;
    // 网商银行（2026-12-12 移植自 XR LoanPromoWeb.js）：入口总开关 + 任务/过期福利金抽奖两个内开关
    private BooleanModelField wsyhPlay;
    private BooleanModelField wsyhTaskPlay;
    private BooleanModelField wsyhLotteryPlay;
    // 天天赚现金（2026-12-12 原样移植自 Sesame-F DailyCash）：入口总开关 + 每日签到/满5元领取两个内开关
    private BooleanModelField dailyCashPlay;
    private BooleanModelField dailyCashCheckIn;
    private BooleanModelField dailyCashReceiveCash;
    private BooleanModelField luckCardPlay;
    private IntegerModelField luckCardIntervalHours;
    private BooleanModelField luckCardInspect;
    private BooleanModelField promoprodPlay;
    private IntegerModelField promoprodIntervalHours;
    private BooleanModelField promoprodInspect;
    private BooleanModelField promoprodClaimCompleted;
    private BooleanModelField consumeGoldPlay;
    private IntegerModelField consumeGoldIntervalHours;
    private BooleanModelField videoRewardsPlay;
    private IntegerModelField videoRewardsIntervalHours;
    private IntegerModelField videoRewardsMinPlaybackSeconds;
    private BooleanModelField videoRewardsReserve;
    private BooleanModelField animalGuessPlay;
    private BooleanModelField animalGuessCheckIn;
    private BooleanModelField youthPrivilegePlay;
    private IntegerModelField youthPrivilegeIntervalHours;
    private BooleanModelField youthPrivilegeCheckIn;
    // 小镇/读书听书/理财稳当当（2026-12-14 从 Lovesky 原样移植）：入口总闸新增，原开关保留
    private BooleanModelField omegakoiTownPlay;
    private BooleanModelField antBookReadPlay;
    private BooleanModelField readBook;
    private BooleanModelField dayDaySavePlay;
    private IntegerModelField dayDaySaveIntervalHours;
    private BooleanModelField dayDaySaveCheckIn;
    // 好家无忧卡（2026-12-14 从 Lovesky 原样移植）：入口总闸新增，原开关 haojiaWuyou 保留
    private BooleanModelField haojiaWuyouPlay;
    private BooleanModelField haojiaWuyou;

    /** 玩赚任务在 TaskAttemptPolicy 里的 key 前缀 */
    private static final String WANZHUAN_KEY_PREFIX = "wanzhuan::";

    @Override
    public String getName() {
        return "魔盒";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.MAGIC_BOX;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 入口总开关（2026-12-11）：各二级入口行上的开关，只作该入口任务是否执行的逻辑开关；
        // 默认开，不改变已有用户行为；二级页内各配置项的显示不与它挂钩
        modelFields.addField(gameCenterP2EPlay = new BooleanModelField("gameCenterP2EPlay", "游戏中心赚现金", true).setDescription("赚现金入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(gameCenterP2ESignIn = new BooleanModelField("gameCenterP2ESignIn", "游戏中心 | 赚现金签到", false));
        modelFields.addField(gameCenterP2ETask = new BooleanModelField("gameCenterP2ETask", "游戏中心 | 赚现金任务", false));
        modelFields.addField(gameCenterP2EGameBrowse = new BooleanModelField("gameCenterP2EGameBrowse", "游戏中心 | 赚现金游戏时长任务", true).setDependsOn("gameCenterP2ETask"));
        modelFields.addField(gameCenterP2EMiniGame = new BooleanModelField("gameCenterP2EMiniGame", "游戏中心 | 赚现金小游戏过关", false).setDependsOn("gameCenterP2ETask"));
        // 0.1854⑦ 小游戏表快照自动更新：开关默认关；URL 为空时不拉取；每天最多拉一次，失败保留旧表
        modelFields.addField(miniGameTableAutoUpdate = new BooleanModelField("miniGameTableAutoUpdate", "小游戏表 | 自动更新快照", false).setDependsOn("gameCenterP2ETask"));
        modelFields.addField(miniGameTableUpdateUrl = new StringModelField("miniGameTableUpdateUrl", "小游戏表 | 快照更新地址（拉取失败保留旧表）", "").setDependsOn("miniGameTableAutoUpdate"));
        modelFields.addField(gameCenterP2EMilestone = new BooleanModelField("gameCenterP2EMilestone", "游戏中心 | 赚现金累计任务奖励", true).setDependsOn("gameCenterP2ETask"));
        modelFields.addField(AutoMagicBoxP2eTaskList = new BooleanModelField("AutoMagicBoxP2eTaskList", "游戏中心 | 赚现金自动黑名单", true).setDependsOn("gameCenterP2ETask"));
        modelFields.addField(MagicBoxP2eTaskList = new SelectModelField("MagicBoxP2eTaskList", "游戏中心 | 赚现金黑名单列表", new LinkedHashSet<>(), AlipayMagicBoxP2eTaskList::getList).setDependsOn("AutoMagicBoxP2eTaskList"));
        modelFields.addField(chongyaPlay = new BooleanModelField("chongyaPlay", "冲鸭攒话费", true).setDescription("冲鸭入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(chongyaSignIn = new BooleanModelField("chongyaSignIn", "冲鸭攒话费 | 签到", false));
        modelFields.addField(chongyaTask = new BooleanModelField("chongyaTask", "冲鸭攒话费 | 浏览任务", false));
        modelFields.addField(AutoChongyaTaskList = new BooleanModelField("AutoChongyaTaskList", "冲鸭攒话费 | 自动黑名单", true).setDependsOn("chongyaTask"));
        modelFields.addField(ChongyaTaskList = new SelectModelField("ChongyaTaskList", "冲鸭攒话费 | 黑名单列表", new LinkedHashSet<>(), AlipayChongyaTaskList::getList).setDependsOn("AutoChongyaTaskList"));
        // 魔盒各业务字段在一级页只留入口行，字段本体在各自二级页渲染（见 MiuixGroupFieldsActivity 的 MAGICBOX_SUBPAGES）
        modelFields.addField(wanzhuanPlay = new BooleanModelField("wanzhuanPlay", "玩赚支付宝", true).setDescription("玩赚入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(wanzhuanSignIn = new BooleanModelField("wanzhuanSignIn", "玩赚 | 签到", false));
        modelFields.addField(wanzhuanTask = new BooleanModelField("wanzhuanTask", "玩赚 | 浏览任务", false));
        modelFields.addField(AutoWanzhuanTaskList = new BooleanModelField("AutoWanzhuanTaskList", "玩赚 | 自动黑名单", true).setDependsOn("wanzhuanTask"));
        modelFields.addField(WanzhuanTaskList = new SelectModelField("WanzhuanTaskList", "玩赚 | 黑名单列表", new LinkedHashSet<>(), AlipayWanzhuanTaskList::getList).setDependsOn("AutoWanzhuanTaskList"));
        // 体育游乐记（2026-12-10 移植自 F + Lovesky 1.5.38 任务自动完成）：字段本体在体育游乐记二级页渲染
        // 体育游乐记：总开关 sportsPlay 已搬到魔盒一级页的入口行上（见 MiuixGroupFieldsActivity），
        // 二级页内只留 6 个配置项，显示不再与 sportsPlay 挂钩（不 dependsOn），全部常显；
        // 每个配置项带小字简要说明（description）
        modelFields.addField(sportsPlay = new BooleanModelField("sportsPlay", "体育游乐记", false).setDescription("体育游乐记入口总开关：关掉后前进、做任务、换城市都不跑"));
        modelFields.addField(sportsAutoSupplyPoints = new BooleanModelField("sportsAutoSupplyPoints", "体育游乐记 | 跑前先领体力", true).setDescription("前进前先领每日签到、首页任务和任务中心体力，体力不够没法前进"));
        modelFields.addField(sportsAutoClaimTaskReward = new BooleanModelField("sportsAutoClaimTaskReward", "体育游乐记 | 自动领取任务奖励", true).setDescription("做完的任务自动领体力，不用手动点"));
        modelFields.addField(sportsAutoDoTasks = new BooleanModelField("sportsAutoDoTasks", "体育游乐记 | 自动完成浏览商品/点击类任务", true).setDescription("只认浏览页和点击类任务，下单、多日类不碰"));
        modelFields.addField(sportsMaxTaskPerRun = new IntegerModelField("sportsMaxTaskPerRun", "体育游乐记 | 单轮最多完成任务数", 20, 1, 40).setDescription("一轮最多做 20 个任务"));
        modelFields.addField(sportsAutoSwitchRecord = new BooleanModelField("sportsAutoSwitchRecord", "体育游乐记 | 体力富余时自动换城市", true).setDescription("当前城市走完且体力有余时，换下一个城市继续"));
        modelFields.addField(sportsMaxForwardPerRun = new IntegerModelField("sportsMaxForwardPerRun", "体育游乐记 | 单轮前进次数上限", 200, 1, 2000).setDescription("一轮最多前进 200 次，每次耗 2000 体力"));
        modelFields.addField(sportsAutoForwardEvent = new BooleanModelField("sportsAutoForwardEvent", "体育游乐记 | 自动处理前进事件", true).setDescription("前进触发的体力任务和答题自动处理，答题走 AI 答题库"));
        modelFields.addField(sportsAutoOpenCity = new BooleanModelField("sportsAutoOpenCity", "体育游乐记 | 自动开启新城市", false).setDescription("已开城市全走完后按下面策略选目标奖励开新城；目标是实物，默认关"));
        modelFields.addField(sportsOpenCityStrategy = new ChoiceModelField("sportsOpenCityStrategy", "体育游乐记 | 新城市目标选择", 0, new String[]{"现金奖励优先", "按城市/奖励关键词", "按列表顺序"}).setDescription("开新城时怎么选目标奖励"));
        modelFields.addField(sportsOpenCityKeyword = new StringModelField("sportsOpenCityKeyword", "体育游乐记 | 开城关键词", "").setDescription("策略选关键词时填城市名或奖励名，如杭州或冰箱贴"));
        modelFields.addField(sportsAutoWithdraw = new BooleanModelField("sportsAutoWithdraw", "体育游乐记 | 自动提现奖励余额", false).setDescription("奖励余额攒够或城市走完后提现到支付宝余额；每天只能提1笔，默认关"));
        modelFields.addField(sportsWithdrawMinFen = new IntegerModelField("sportsWithdrawMinFen", "体育游乐记 | 最低提现金额(分)", 100, 1, 100000).setDescription("余额达到这个数才提现，避免浪费每天1笔名额"));
        modelFields.addField(sportsScratchRemind = new BooleanModelField("sportsScratchRemind", "体育游乐记 | 刮刮乐状态提醒", true).setDescription("日志报刮刮乐资格数和离周四开奖多久；自动刮等抓到刮奖接口再加"));
        modelFields.addField(sportsAutoAssist = new BooleanModelField("sportsAutoAssist", "体育游乐记 | 自动帮遛好友", false).setDescription("按下面填的好友邀请码帮遛，预览有体力才确认；默认关"));
        modelFields.addField(sportsAssistCodes = new StringModelField("sportsAssistCodes", "体育游乐记 | 好友邀请码", "").setDescription("一行一个好友邀请码，不要外传；主号分身互帮两边各填对方的"));
        // 种花大作战（2026-12-11 从 OTHER 分组搬进魔盒）：总开关 plantingFlowersPlay 已搬到魔盒一级页的入口行上，
        // 二级页内留 7 个配置项（F 原有的自动任务开关 plantingFlowers 原样补回，排第一），显示不再与 plantingFlowersPlay
        // 挂钩（不 dependsOn），全部常显；每个配置项带小字简要说明（description）；入口开关与自动任务开关默认都关
        modelFields.addField(plantingFlowersPlay = new BooleanModelField("plantingFlowersPlay", "种花大作战", false).setDescription("种花大作战入口总开关：关掉后签到、做任务、浇水、收花豆都不跑"));
        modelFields.addField(plantingFlowers = new BooleanModelField("plantingFlowers", "种花大作战 | 自动任务", false).setDescription("种花大作战自动任务：签到、做任务、浇水、收花豆")); 
        modelFields.addField(plantingFlowersShareEnable = new BooleanModelField("plantingFlowersShareEnable", "种花大作战 | 口令助力", false).setDescription("每天最多帮 3 个好友助力，需填口令池地址"));
        modelFields.addField(plantingFlowersManualToken = new StringModelField("plantingFlowersManualToken", "种花大作战 | 手动Token(可选)", "").setDescription("动态登录失败时才用，留空就走授权码登录"));
        modelFields.addField(plantingFlowersManualSecret = new StringModelField("plantingFlowersManualSecret", "种花大作战 | 手动助力口令(可选)", "").setDescription("填一个好友的助力口令，优先帮他"));
        modelFields.addField(plantingFlowersAssistListUrl = new StringModelField("plantingFlowersAssistListUrl", "种花大作战 | 口令池-取列表URL", "").setDescription("口令池取好友列表的地址，留空不取"));
        modelFields.addField(plantingFlowersAssistPushUrl = new StringModelField("plantingFlowersAssistPushUrl", "种花大作战 | 口令池-上传URL", "").setDescription("上传本账号口令到口令池的地址，留空不传"));
        modelFields.addField(plantingFlowersRecordPushUrl = new StringModelField("plantingFlowersRecordPushUrl", "种花大作战 | 口令池-记录URL", "").setDescription("上报助力记录到口令池的地址，留空不上报"));
        // 我的快递（2026-12-11）：总开关 expressPlay 已搬到魔盒一级页的入口行上，
        // 二级页内只留福利加与裹粒橙两个开关，显示不与 expressPlay 挂钩（不 dependsOn），全部常显；
        // 每个开关带小字简要说明（description）；入口开关默认关。
        // 注意：KuaiDiFuLiJia 字段码与会员组原值相同，但配置按模块分开存，
        // 搬过来后开关会回到默认关（之前在会员组开过的话，搬后需重新打开一次）。
        modelFields.addField(expressPlay = new BooleanModelField("expressPlay", "我的快递", false).setDescription("我的快递入口总开关：关掉后福利加和裹粒橙都不跑"));
        modelFields.addField(KuaiDiFuLiJia = new BooleanModelField("KuaiDiFuLiJia", "福利加", false).setDescription("我的快递福利加：推荐任务+普通任务，做完领森林活力、海洋碎片、积分等"));
        modelFields.addField(parcelJourney = new BooleanModelField("parcelJourney", "包裹游历裹粒橙", false).setDescription("包裹游历裹粒橙：攒芝麻粒、一键领裹力橙、连续向前冲棋盘领红包"));
        modelFields.addField(huaHuaKaPlay = new BooleanModelField("huaHuaKaPlay", "花花卡", false).setDescription("花花卡入口总开关：关掉后做任务和翻卡都不跑"));
        modelFields.addField(huaHuaKaTask = new BooleanModelField("huaHuaKaTask", "花花卡 | 做任务", false).setDescription("做花花卡任务得翻卡次数并领奖"));
        modelFields.addField(huaHuaKaFlop = new BooleanModelField("huaHuaKaFlop", "花花卡 | 翻卡合卡", false).setDescription("翻卡集碎片，碎片齐了自动合卡领奖"));
        modelFields.addField(carGodCardPlay = new BooleanModelField("carGodCardPlay", "车神卡", false).setDescription("车神卡入口总开关：查可领车主权益并自动领取"));
        modelFields.addField(yebPlay = new BooleanModelField("yebPlay", "余额宝", false).setDescription("余额宝入口总开关：关掉后体验金和养鱼都不跑"));
        modelFields.addField(yebExpGoldPlay = new BooleanModelField("yebExpGoldPlay", "余额宝体验金", false).setDescription("签到、做任务领体验金、激活体验金算收益"));
        modelFields.addField(yebFishPlay = new BooleanModelField("yebFishPlay", "余额宝养鱼", false).setDescription("签到、喂鱼任务、领金泡泡、喂鱼、金泡泡兑换奖品"));
        modelFields.addField(stickerWorldPlay = new BooleanModelField("stickerWorldPlay", "贴纸世界", false).setDescription("贴纸世界入口总开关：领贴纸、积木合成与章节奖励、贴纸升级、每日产币"));
        modelFields.addField(threeHoursPlay = new BooleanModelField("threeHoursPlay", "3小时公益", false).setDescription("3小时公益入口总开关：投票、捐步、益起读、写回复、派对爱能、捐赠健康能量"));
        modelFields.addField(threeHoursAiBaseUrl = new StringModelField("threeHoursAiBaseUrl", "AI接口地址", "https://openrouter.ai/api/v1").setDescription("OpenAI 兼容接口地址，自动补 /chat/completions；硅基流动填 https://api.siliconflow.cn/v1"));
        modelFields.addField(threeHoursAiModel = new StringModelField("threeHoursAiModel", "AI模型", "openrouter/free").setDescription("模型名，如 openrouter/free、Qwen/Qwen2.5-7B-Instruct"));
        modelFields.addField(threeHoursAiApiKey = new StringModelField("threeHoursAiApiKey", "AI API Key", "").setDescription("免费供应商的 API Key；不填则投票评论与写回复跳过，其余照跑"));
        modelFields.addField(threeHoursTtsUrl = new StringModelField("threeHoursTtsUrl", "TTS接口地址", "https://fanyi.baidu.com/gettts?lan=zh&text={text}&spd=3&source=web").setDescription("益起读语音合成地址，{text} 为文本占位；默认百度翻译免费朗读"));
        modelFields.addField(wsyhPlay = new BooleanModelField("wsyhPlay", "网商银行", false).setDescription("网商银行入口总开关：关掉后福利日/福利金任务、数币签到任务、抽奖都不跑"));
        modelFields.addField(wsyhTaskPlay = new BooleanModelField("wsyhTaskPlay", "网商银行任务", false).setDescription("福利日/福利金任务、数币签到、数币任务领福利金"));
        modelFields.addField(wsyhLotteryPlay = new BooleanModelField("wsyhLotteryPlay", "过期福利金抽奖", false).setDescription("今天到期的福利金每 300 抽一次奖，每天只跑一次"));
        modelFields.addField(dailyCashPlay = new BooleanModelField("dailyCashPlay", "天天赚现金", false).setDescription("天天赚现金入口总开关：关掉后签到和满5元领取都不跑"));
        modelFields.addField(dailyCashCheckIn = new BooleanModelField("dailyCashCheckIn", "每日签到", false).setDescription("搜索入口签到，用查询返回的场景码签"));
        modelFields.addField(dailyCashReceiveCash = new BooleanModelField("dailyCashReceiveCash", "累计满5元领取(每日最多一次)", false).setDescription("累计满5元自动领取到账"));
        // 好运卡/实体红包/消费金（2026-12-12 从 F 原样移植）：入口开关默认关，内开关照 F 原样
        modelFields.addField(luckCardPlay = new BooleanModelField("luckCardPlay", "好运卡", false).setDescription("好运卡入口总开关：关掉后不查询好运卡任务状态"));
        modelFields.addField(luckCardIntervalHours = new IntegerModelField("luckCardIntervalHours", "查询间隔(小时)", 6, 1, 24).setDescription("多久查一次好运卡任务状态；只查询不做任务"));
        modelFields.addField(luckCardInspect = new BooleanModelField("luckCardInspect", "查询任务状态", false).setDescription("查询好运卡任务总数、已完成、待处理并记日志；不自动做任务"));
        modelFields.addField(promoprodPlay = new BooleanModelField("promoprodPlay", "实体红包任务", false).setDescription("实体红包（问卷红包）入口总开关：关掉后不查询任务状态"));
        modelFields.addField(promoprodIntervalHours = new IntegerModelField("promoprodIntervalHours", "查询间隔(小时)", 6, 1, 24).setDescription("多久查一次实体红包任务状态"));
        modelFields.addField(promoprodInspect = new BooleanModelField("promoprodInspect", "查询任务状态", false).setDescription("查询问卷红包任务总数与已完成数并记日志"));
        modelFields.addField(promoprodClaimCompleted = new BooleanModelField("promoprodClaimCompleted", "领取服务端已完成奖励", false).setDescription("发现已完成任务时尝试领取；领取参数未确认前只记日志、不发送领取请求"));
        modelFields.addField(consumeGoldPlay = new BooleanModelField("consumeGoldPlay", "消费金", false).setDescription("消费金入口总开关：签到开箱、做任务领消费金、投币抽奖"));
        modelFields.addField(consumeGoldIntervalHours = new IntegerModelField("consumeGoldIntervalHours", "运行间隔(小时)", 6, 1, 24).setDescription("多久跑一轮消费金；F 原版固定 6 小时"));
        // 视频红包/动物竞猜/青春特权（2026-12-13 从 F 原样移植）：入口开关默认关，内开关照 F 原样
        modelFields.addField(videoRewardsPlay = new BooleanModelField("videoRewardsPlay", "视频红包", false).setDescription("视频红包入口总开关：关掉后不查询钱包、不预约任务"));
        modelFields.addField(videoRewardsIntervalHours = new IntegerModelField("videoRewardsIntervalHours", "查询间隔(小时)", 6, 1, 24).setDescription("多久查一次视频红包钱包"));
        modelFields.addField(videoRewardsMinPlaybackSeconds = new IntegerModelField("videoRewardsMinPlaybackSeconds", "最小真实播放时长(秒)", 15, 1, 3600).setDescription("F 原字段，真实播放校验未接线时仅保留配置"));
        modelFields.addField(videoRewardsReserve = new BooleanModelField("videoRewardsReserve", "预约可用视频任务", false).setDescription("查询后预约可用视频任务"));
        modelFields.addField(animalGuessPlay = new BooleanModelField("animalGuessPlay", "动物竞猜", false).setDescription("动物竞猜入口总开关：关掉后不登录不签到"));
        modelFields.addField(animalGuessCheckIn = new BooleanModelField("animalGuessCheckIn", "动物竞猜 | 自动签到", false).setDescription("两项目动态登录后自动签到并查当前竞猜局"));
        modelFields.addField(youthPrivilegePlay = new BooleanModelField("youthPrivilegePlay", "青春特权签到", false).setDescription("青春特权入口总开关：需学生认证，关掉后不查询不签到"));
        modelFields.addField(youthPrivilegeIntervalHours = new IntegerModelField("youthPrivilegeIntervalHours", "查询间隔(小时)", 6, 1, 24).setDescription("多久查一次青春特权签到状态"));
        modelFields.addField(youthPrivilegeCheckIn = new BooleanModelField("youthPrivilegeCheckIn", "领取签到奖励", false).setDescription("可签到时领取签到奖励，每天最多一次"));
        modelFields.addField(omegakoiTownPlay = new BooleanModelField("omegakoiTownPlay", "小镇", false).setDescription("小镇入口总开关：领任务奖励、每日签到、房屋产金满500收金，6小时跑一次"));
        modelFields.addField(antBookReadPlay = new BooleanModelField("antBookReadPlay", "读书听书", false).setDescription("读书听书入口总开关：关掉后自动任务不跑"));
        modelFields.addField(readBook = new BooleanModelField("readBook", "读书听书 | 自动任务", false).setDescription("8点后自动同步阅读进度、做阅读任务、开宝箱，6小时跑一次"));
        modelFields.addField(dayDaySavePlay = new BooleanModelField("dayDaySavePlay", "理财稳当当签到", false).setDescription("理财稳当当入口总开关：关掉后不查询不签到"));
        modelFields.addField(dayDaySaveIntervalHours = new IntegerModelField("dayDaySaveIntervalHours", "查询间隔(小时)", 6, 1, 24).setDescription("多久查一次理财稳当当签到状态"));
        modelFields.addField(dayDaySaveCheckIn = new BooleanModelField("dayDaySaveCheckIn", "每日签到", false).setDescription("未签到时自动签到，每天最多尝试一次；关着只报未签到不签"));
        modelFields.addField(haojiaWuyouPlay = new BooleanModelField("haojiaWuyouPlay", "好家无忧卡", false).setDescription("好家无忧卡入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(haojiaWuyou = new BooleanModelField("haojiaWuyou", "好家无忧卡", false).setDescription("每日签到、做生活缴费任务；含流量/话费/理财/保险等标题的任务自动跳过"));
        return modelFields;
    }

    @Override
    public List<ExecUnit> getExecUnits() {
        List<ExecUnit> units = new ArrayList<>();
        units.add(new ExecUnit("gameCenterP2ESignIn", "赚现金签到", "游戏中心赚现金：每日签到领金币"));
        units.add(new ExecUnit("gameCenterP2ETask", "赚现金任务", "游戏中心赚现金：逛一逛任务报名与领奖"));
        units.add(new ExecUnit("chongyaSignIn", "冲鸭攒话费签到", "冲鸭攒话费小程序：每日签到领充值金"));
        units.add(new ExecUnit("chongyaTask", "冲鸭攒话费任务", "冲鸭攒话费小程序：浏览任务报名与完成"));
        units.add(new ExecUnit("wanzhuanSignIn", "玩赚签到", "玩赚支付宝：每日签到领现金与抽卡"));
        units.add(new ExecUnit("wanzhuanTask", "玩赚任务", "玩赚支付宝：浏览任务报名与完成"));
        units.add(new ExecUnit("sportsPlay", "体育游乐记", "体育游乐记：前进刷城市进度、做任务领体力"));
        units.add(new ExecUnit("plantingFlowersPlay", "种花大作战", "种花大作战：签到、做任务、浇水、收花豆"));
        units.add(new ExecUnit("expressPlay", "我的快递", "我的快递：福利加任务、包裹游历裹粒橙"));
        units.add(new ExecUnit("huaHuaKaPlay", "花花卡", "花花卡：做任务、翻卡集碎片合卡领奖"));
        units.add(new ExecUnit("carGodCardPlay", "车神卡", "车神卡：查可领车主权益并自动领取"));
        units.add(new ExecUnit("yebPlay", "余额宝", "余额宝：体验金签到任务激活、养鱼喂鱼领金泡泡兑换"));
        units.add(new ExecUnit("stickerWorldPlay", "贴纸世界", "贴纸世界：领贴纸、积木合成、章节奖励、贴纸升级"));
        units.add(new ExecUnit("threeHoursPlay", "3小时公益", "3小时公益：投票、捐步、益起读、写回复、派对爱能"));
        units.add(new ExecUnit("wsyhPlay", "网商银行", "网商银行：福利日/福利金任务、数币签到任务、过期福利金抽奖"));
        units.add(new ExecUnit("dailyCashPlay", "天天赚现金", "天天赚现金：每日签到、累计满5元领取"));
        units.add(new ExecUnit("luckCardPlay", "好运卡", "好运卡：查询任务状态"));
        units.add(new ExecUnit("promoprodPlay", "实体红包任务", "实体红包任务：查询问卷红包任务状态"));
        units.add(new ExecUnit("consumeGoldPlay", "消费金", "消费金：签到开箱、做任务、投币抽奖"));
        units.add(new ExecUnit("videoRewardsPlay", "视频红包", "视频红包：查询钱包红包、预约视频任务"));
        units.add(new ExecUnit("animalGuessPlay", "动物竞猜", "动物竞猜：动态登录、自动签到、查竞猜局"));
        units.add(new ExecUnit("youthPrivilegePlay", "青春特权签到", "青春特权：学生签到领奖励"));
        units.add(new ExecUnit("omegakoiTownPlay", "小镇", "小镇：领任务奖励、签到、房屋收金"));
        units.add(new ExecUnit("antBookReadPlay", "读书听书", "读书听书：同步阅读、阅读任务、开宝箱"));
        units.add(new ExecUnit("dayDaySavePlay", "理财稳当当签到", "理财稳当当：查签到状态、每日签到"));
        units.add(new ExecUnit("haojiaWuyouPlay", "好家无忧卡", "好家无忧卡：每日签到、做生活缴费任务"));
        return units;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️魔盒:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    /**
     * 魔盒统一入口分发（三层接线）：入口开关关只计数跳过不记行（关着不记）；
     * 开则面包屑入栈、记开始，跑完记完成行带本入口真实计数增量与耗时；
     * 入口内抛异常标失败不拖垮后续入口。内部任务结果由各入口 taskResult/addReward 上报。
     */
    private void entry(String name, String code, boolean on, Runnable body) {
        // 弹窗选择时只跑勾选的入口：开关开着但没勾选的入口不跑
        if (ExecContext.hasSelection() && !ExecContext.isExplicitlySelected(code)) {
            Log.countSkipped();
            return;
        }
        if (!on) {
            Log.countSkipped();
            return;
        }
        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule(name);
        Log.beginBreadcrumb(name + " › " + code);
        String crumb = Log.breadcrumb();
        int[] before = Log.resultCounts();
        boolean failedBefore = Log.isTaskFailed();
        long startAt = System.currentTimeMillis();
        Log.magicBox(crumb + " 开始");
        try {
            body.run();
        } catch (Throwable t) {
            Log.markTaskFailed();
            Log.err(TAG, name + "入口 err:", t);
        }
        int[] after = Log.resultCounts();
        boolean failed = (Log.isTaskFailed() && !failedBefore) || after[1] > before[1];
        boolean pending = after[3] > before[3];
        String result = failed && pending ? "部分完成（有失败，且仍有待处理）"
                : failed ? "部分完成" : pending ? "待处理" : "完成";
        Log.magicBox(crumb + " 完成：" + result
                + " 成功" + (after[0] - before[0]) + "、失败" + (after[1] - before[1])
                + "、跳过" + (after[2] - before[2]) + "、待处理" + (after[3] - before[3])
                + "；耗时" + Math.max(0, (System.currentTimeMillis() - startAt) / 1000) + "秒");
        Log.endBreadcrumb();
    }

    @Override
    public void run() {
        entry("游戏中心", "gameCenterP2ESignIn",
                ExecContext.switchOn(gameCenterP2EPlay.getValue(), "gameCenterP2ESignIn") && ExecContext.switchOn(gameCenterP2ESignIn.getValue(), "gameCenterP2ESignIn"),
                () -> p2eCheckAndSignIn(ExecContext.isForce()));
        entry("游戏中心", "gameCenterP2ETask",
                ExecContext.switchOn(gameCenterP2EPlay.getValue(), "gameCenterP2ETask") && ExecContext.switchOn(gameCenterP2ETask.getValue(), "gameCenterP2ETask"),
                () -> {
                    // 0.1854⑦：每轮开始时检查小游戏表快照更新（开关开且 URL 非空时每天最多拉一次）
                    MiniGameReporter.maybeAutoUpdateTable(miniGameTableAutoUpdate.getValue(), miniGameTableUpdateUrl.getValue());
                    p2eDoViewTasks(ExecContext.isForce(), gameCenterP2EGameBrowse.getValue(), gameCenterP2EMiniGame.getValue(), AutoMagicBoxP2eTaskList.getValue(), gameCenterP2EMilestone.getValue());
                });
        entry("冲鸭", "chongyaSignIn",
                ExecContext.switchOn(chongyaPlay.getValue(), "chongyaSignIn") && ExecContext.switchOn(chongyaSignIn.getValue(), "chongyaSignIn"),
                () -> ChongYaSign.checkAndSignIn(ExecContext.isForce()));
        entry("冲鸭", "chongyaTask",
                ExecContext.switchOn(chongyaPlay.getValue(), "chongyaTask") && ExecContext.switchOn(chongyaTask.getValue(), "chongyaTask"),
                () -> ChongYaTask.doTasks(ExecContext.isForce(), AutoChongyaTaskList.getValue()));
        entry("玩赚", "wanzhuanSignIn",
                ExecContext.switchOn(wanzhuanPlay.getValue(), "wanzhuanSignIn") && ExecContext.switchOn(wanzhuanSignIn.getValue(), "wanzhuanSignIn"),
                () -> wanzhuanCheckAndSignIn(ExecContext.isForce()));
        entry("玩赚", "wanzhuanTask",
                ExecContext.switchOn(wanzhuanPlay.getValue(), "wanzhuanTask") && ExecContext.switchOn(wanzhuanTask.getValue(), "wanzhuanTask"),
                () -> wanzhuanDoTasks(ExecContext.isForce(), AutoWanzhuanTaskList.getValue()));
        entry("体育游乐记", "sportsPlay", ExecContext.switchOn(sportsPlay.getValue(), "sportsPlay"),
                () -> new SesameSports(sportsAutoSupplyPoints.getValue(), sportsAutoClaimTaskReward.getValue(),
                        sportsAutoDoTasks.getValue(), sportsMaxTaskPerRun.getValue(),
                        sportsAutoSwitchRecord.getValue(), sportsMaxForwardPerRun.getValue(),
                        sportsAutoForwardEvent.getValue(), sportsAutoOpenCity.getValue(),
                        sportsOpenCityStrategy.getValue(), sportsOpenCityKeyword.getValue(),
                        sportsAutoWithdraw.getValue(), sportsWithdrawMinFen.getValue(),
                        sportsScratchRemind.getValue(), sportsAutoAssist.getValue(),
                        sportsAssistCodes.getValue()).run());
        entry("种花大作战", "plantingFlowersPlay", ExecContext.switchOn(plantingFlowersPlay.getValue(), "plantingFlowersPlay"),
                () -> {
                    // 入口总开关只管入口是否跑，F 原有的自动任务开关管具体做不做任务：两处都开才跑
                    if (plantingFlowers.getValue()) {
                        new PlantingFlowers(this, plantingFlowersShareEnable.getValue(), plantingFlowersManualToken.getValue(),
                                plantingFlowersManualSecret.getValue(), plantingFlowersAssistListUrl.getValue(),
                                plantingFlowersAssistPushUrl.getValue(), plantingFlowersRecordPushUrl.getValue()).run();
                    } else {
                        Log.countSkipped();
                    }
                });
        entry("花花卡", "huaHuaKaPlay", ExecContext.switchOn(huaHuaKaPlay.getValue(), "huaHuaKaPlay"),
                () -> new HuaHuaKa(huaHuaKaTask.getValue(), huaHuaKaFlop.getValue()).run());
        entry("车神卡", "carGodCardPlay", ExecContext.switchOn(carGodCardPlay.getValue(), "carGodCardPlay"),
                () -> new CarGodCard().run());
        entry("余额宝", "yebPlay", ExecContext.switchOn(yebPlay.getValue(), "yebPlay"),
                () -> {
                    if (yebExpGoldPlay.getValue()) {
                        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("余额宝体验金");
                        new YebExpGold().run();
                    } else {
                        Log.countSkipped();
                    }
                    if (yebFishPlay.getValue()) {
                        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("余额宝养鱼");
                        new YebFish().run();
                    } else {
                        Log.countSkipped();
                    }
                });
        entry("贴纸世界", "stickerWorldPlay", ExecContext.switchOn(stickerWorldPlay.getValue(), "stickerWorldPlay"),
                () -> new StickerWorld().run());
        entry("3小时公益", "threeHoursPlay", ExecContext.switchOn(threeHoursPlay.getValue(), "threeHoursPlay"),
                () -> new ThreeHours(threeHoursTtsUrl.getValue()).run());
        entry("网商银行", "wsyhPlay", ExecContext.switchOn(wsyhPlay.getValue(), "wsyhPlay"),
                () -> new LoanPromoWeb(wsyhTaskPlay.getValue(), wsyhLotteryPlay.getValue()).run());
        entry("天天赚现金", "dailyCashPlay", ExecContext.switchOn(dailyCashPlay.getValue(), "dailyCashPlay"),
                () -> new DailyCash(dailyCashCheckIn.getValue(), dailyCashReceiveCash.getValue()).run());
        entry("好运卡", "luckCardPlay", ExecContext.switchOn(luckCardPlay.getValue(), "luckCardPlay"),
                () -> new LuckCard(luckCardInspect.getValue(), luckCardIntervalHours.getValue()).run());
        entry("实体红包任务", "promoprodPlay", ExecContext.switchOn(promoprodPlay.getValue(), "promoprodPlay"),
                () -> new PromoprodRewards(promoprodInspect.getValue(), promoprodClaimCompleted.getValue(), promoprodIntervalHours.getValue()).run());
        entry("消费金", "consumeGoldPlay", ExecContext.switchOn(consumeGoldPlay.getValue(), "consumeGoldPlay"),
                () -> new ConsumeGold(consumeGoldIntervalHours.getValue()).run());
        entry("视频红包", "videoRewardsPlay", ExecContext.switchOn(videoRewardsPlay.getValue(), "videoRewardsPlay"),
                () -> new VideoRewards(videoRewardsIntervalHours.getValue(), videoRewardsReserve.getValue()).run());
        entry("动物竞猜", "animalGuessPlay", ExecContext.switchOn(animalGuessPlay.getValue(), "animalGuessPlay"),
                () -> new AntAnimalGuess(animalGuessCheckIn.getValue()).run());
        entry("青春特权签到", "youthPrivilegePlay", ExecContext.switchOn(youthPrivilegePlay.getValue(), "youthPrivilegePlay"),
                () -> new YouthPrivilege(youthPrivilegeCheckIn.getValue(), youthPrivilegeIntervalHours.getValue()).run());
        entry("小镇", "omegakoiTownPlay", ExecContext.switchOn(omegakoiTownPlay.getValue(), "omegakoiTownPlay"),
                () -> new OmegakoiTown().run());
        entry("读书听书", "antBookReadPlay", ExecContext.switchOn(antBookReadPlay.getValue(), "antBookReadPlay"),
                () -> new AntBookRead(readBook.getValue()).run());
        entry("理财稳当当", "dayDaySavePlay", ExecContext.switchOn(dayDaySavePlay.getValue(), "dayDaySavePlay"),
                () -> new DayDaySave(dayDaySaveCheckIn.getValue(), dayDaySaveIntervalHours.getValue()).run());
        entry("好家无忧卡", "haojiaWuyouPlay", ExecContext.switchOn(haojiaWuyouPlay.getValue(), "haojiaWuyouPlay"),
                () -> {
                    // 入口总开关只管入口是否跑，原开关管具体做不做：两处都开才跑
                    if (haojiaWuyou.getValue()) {
                        new HaoJia().run();
                    } else {
                        Log.countSkipped();
                    }
                });
        entry("我的快递", "expressPlay", ExecContext.switchOn(expressPlay.getValue(), "expressPlay"),
                () -> {
                    if (KuaiDiFuLiJia.getValue()) {
                        new ExpressFuLiJia().run();
                    } else {
                        Log.countSkipped();
                    }
                    if (parcelJourney.getValue()) {
                        new ParcelJourney().run();
                    } else {
                        Log.countSkipped();
                    }
                });
    }

    /**
     * 赚现金（P2E）累计签到：首页今日记录 signUpStatus=INIT 才签；
     * signIn 响应无数据，入账以重拉首页的今日记录为准，
     * 今日已签或签后复核通过都置当日标记，复核未确认的留给下轮重查
     */
    public static void p2eCheckAndSignIn(boolean force) {
        if (!force && Status.hasFlagToday("gameCenterP2eSignIn")) {
            return;
        }
        try {
            JSONObject homeJo = new JSONObject(MagicBoxRpcCall.p2eQueryHomePage());
            if (!MessageUtil.checkSuccess(TAG, homeJo)) {
                return;
            }
            JSONObject homeData = homeJo.optJSONObject("data");
            JSONObject signUpModule = homeData == null ? null : homeData.optJSONObject("signUpModuleVO");
            if (signUpModule == null) {
                return;
            }
            JSONObject todayRecord = findTodaySignUpRecord(signUpModule);
            if (todayRecord == null) {
                return;
            }
            if (!"INIT".equals(todayRecord.optString("signUpStatus", ""))) {
                //今日已签，后续轮次不再重查
                Status.flagToday("gameCenterP2eSignIn");
                MagicBoxP2eStats.markSignIn(todayRecord.optString("todayGoldCoinAmount", ""));
                return;
            }
            String todayCoin = todayRecord.optString("todayGoldCoinAmount", "").trim();

            String signInResp = MagicBoxRpcCall.p2eSignIn(
                    signUpModule.optString("date", ""),
                    signUpModule.optInt("index", 0),
                    signUpModule.optString("signSequenceId", ""));
            if (signInResp == null || signInResp.isEmpty()) {
                return;
            }
            JSONObject signInJo = new JSONObject(signInResp);
            if (!MessageUtil.checkSuccess(TAG, signInJo)) {
                return;
            }

            //复核：今日记录翻转为 SIGNED 才计成功，奖励金额取今日记录里的 todayGoldCoinAmount
            JSONObject afterJo = new JSONObject(MagicBoxRpcCall.p2eQueryHomePage());
            if (!MessageUtil.checkSuccess(TAG, afterJo)) {
                Log.taskPending("赚现金签到", "已提交，入账待下轮复核");
                return;
            }
            JSONObject afterData = afterJo.optJSONObject("data");
            JSONObject afterModule = afterData == null ? null : afterData.optJSONObject("signUpModuleVO");
            JSONObject afterToday = afterModule == null ? null : findTodaySignUpRecord(afterModule);
            if (afterToday != null && "SIGNED".equals(afterToday.optString("signUpStatus", ""))) {
                if (todayCoin.isEmpty()) {
                    todayCoin = afterToday.optString("todayGoldCoinAmount", "").trim();
                }
                Log.taskResult("赚现金签到", true, "获得[" + (todayCoin.isEmpty() ? "?" : todayCoin) + "金币]");
                try { if (!todayCoin.isEmpty()) Log.addReward("金币", Long.parseLong(todayCoin.trim())); } catch (Throwable ignored) { }
                MagicBoxP2eStats.markSignIn(todayCoin);
                Status.flagToday("gameCenterP2eSignIn");
            }
            else {
                Log.taskPending("赚现金签到未确认，今日记录["
                        + (afterToday == null ? "无" : afterToday.optString("signUpStatus", "")) + "]");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eCheckAndSignIn err:", t);
        }
    }

    /** 从 signUpModuleVO.signRecordVOList 里取 isToday 的签到记录 */
    private static JSONObject findTodaySignUpRecord(JSONObject signUpModule) {
        JSONArray records = signUpModule.optJSONArray("signRecordVOList");
        if (records == null) {
            return null;
        }
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record != null && record.optBoolean("isToday", false)) {
                return record;
            }
        }
        return null;
    }

    /** 平台任务在 TaskAttemptPolicy 里的定位键前缀，实际键为 {@code gameCenterP2e::<taskId>} */
    private static final String P2E_KEY_PREFIX = "gameCenterP2e::";

    /**
     * 赚现金（P2E）「逛一逛/浏览15s」平台任务：服务端任务列表型，统一走 {@link TaskAttemptPolicy}——
     * 每轮按列表状态逐条分派（COMPLETED 走领奖、UN_SIGNUP / SIGNUP_COMPLETED 走完成尝试），
     * 完成与领奖一律以重拉列表的探针复核为准，不信任动作响应；
     * 当日只试一次、临时故障有限重试、交易类不申报都由 policy 管，本方法不再自设当日标记。
     * <p>注意：{@code force} 只表示「立即跑一轮」，尝试节奏由 policy 的当日标记治理，强制执行不绕过。
     * <p>完成尝试（Attempt）：（按需）报名 → 按悬浮球时长停留 → platformTaskComplete 回传
     * （2026-11-28 真机抓包实证的客户端原生完成接口，与报名同构参数，后台直调、探针复核）。
     * 跳外部 App 的 SWITCH_APP_TASK 不回传（完成判定在外部 App 内），当日跳过；
     * 手动在 App 里做完的任务不受影响，下一轮见 COMPLETED 照常领奖。
     * <p>每轮另顺带领累计任务奖励（里程碑，见 {@link #p2eClaimMileStones}）：做满 18/25/30 次
     * 分别领 800/1500/2000 金币，状态与领取参数全取自同一份任务列表。
     * 样本存档（{@link #dumpTaskListSample}）保留，供后续核对字段变化。
     */
    public static void p2eDoViewTasks(boolean force, boolean gameBrowseEnabled, boolean miniGameEnabled, boolean autoBlackList, boolean milestoneEnabled) {
        try {
            String listResp = MagicBoxRpcCall.p2eQueryTaskList();
            dumpTaskListSample(listResp);
            syncP2eTaskListMap(listResp, autoBlackList);
            JSONArray taskList = p2ePlatformTaskList(listResp);
            if (taskList == null) {
                return;
            }
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskId = task.optString("taskId", "").trim();
                if (taskId.isEmpty()) {
                    continue;
                }
                String title = task.optString("title", taskId);
                String status = task.optString("taskStatus", "");
                //listField 已在 MessageUtil 登记（MagicBoxP2eTaskList）：policy 的自动黑名单记账生效
                TaskAttemptPolicy.Site site = TaskAttemptPolicy.site("MagicBoxP2eTaskList", "赚现金任务",
                        p2eTaskType(task), null, MagicBox::probeP2eTask);
                if ("COMPLETED".equals(status)) {
                    TaskAttemptPolicy.handle(P2E_KEY_PREFIX + taskId, title,
                            () -> p2eReceiveTask(task), null, Log::magicBox, site);
                }
                else if ("UN_SIGNUP".equals(status) || "SIGNUP_COMPLETED".equals(status)) {
                    if (isP2eBlackListed(title)) {
                        //黑名单只挡「做」不挡「领」：与农场一致，命中静默跳过
                        continue;
                    }
                    if ("SWITCH_APP_TASK".equals(task.optString("actionType", ""))) {
                        //跳外部 App 完成（如去快手）：回传接口管不到，当日跳过、次日再看
                        if (!Status.hasFlagToday("gameCenterP2eTaskTried::" + taskId)) {
                            Status.flagToday("gameCenterP2eTaskTried::" + taskId);
                            Log.magicBox("游戏中心🪙逛一逛[" + title + "]#需跳外部App，跳过");
                        }
                        continue;
                    }
                    if (!"VIEW_TASK".equals(task.optString("actionType", "")) && isTransactionTitle(title)) {
                        //policy 的交易识别只认 taskType 里的拼音关键词，中文标题在这里兜一层：永不报名。
                        //浏览类（VIEW_TASK）豁免：标题含「支付/消费」字样的浏览任务（如逛一逛支付有礼）不是交易任务
                        if (!Status.hasFlagToday("gameCenterP2eTaskTried::" + taskId)) {
                            Status.flagToday("gameCenterP2eTaskTried::" + taskId);
                            Log.magicBox("游戏中心🪙逛一逛[" + title + "]#交易/履约类，不报名");
                        }
                        continue;
                    }
                    TaskAttemptPolicy.Outcome outcome = TaskAttemptPolicy.handle(P2E_KEY_PREFIX + taskId, title,
                            null, () -> p2eAttemptPlatformTask(task, status), Log::magicBox, site);
                    if (outcome == TaskAttemptPolicy.Outcome.DONE) {
                        //同轮领取：policy 的 handle 一次只走「领奖」或「尝试」一条路（由调用方按列表
                        //状态二选一），尝试成功后立即补一次领奖调用；否则要等下一轮列表快照
                        //变成 COMPLETED 才领，奖励总慢一轮
                        TaskAttemptPolicy.handle(P2E_KEY_PREFIX + taskId, title,
                                () -> p2eReceiveTask(task), null, Log::magicBox, site);
                    }
                }
                //其余状态（领奖后残留等）不处理
            }
            if (milestoneEnabled) {
                p2eClaimMileStones(listResp);
            }
            p2eDoGameTasks(listResp, gameBrowseEnabled, miniGameEnabled);
            p2eSyncStatsFromServer();
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eDoViewTasks err:", t);
        }
    }

    /**
     * 当日统计与服务器对齐：分页拉金币流水（最新在前），只取今日 FLOW_IN 并按文案分类——
     * 「每日签到」计签到、「…浏览任务」计任务、「玩…秒」计游戏时长——扫全今日记录后整表覆盖本地累计；
     * 中途失败/今日记录没扫全则保留本地累计不动（2026-11-28 抓包实证流水结构）。
     */
    private static void p2eSyncStatsFromServer() {
        try {
            String today = MagicBoxP2eStats.today();
            boolean signInDone = false;
            int signInCoins = 0;
            int taskCoins = 0;
            int gameCoins = 0;
            boolean complete = false;
            for (int page = 1; page <= 5 && !complete; page++) {
                String resp = MagicBoxRpcCall.p2eQueryGoldRecord(page, 20);
                if (resp == null || resp.isEmpty()) {
                    return;
                }
                JSONObject jo = new JSONObject(resp);
                if (!MessageUtil.checkSuccess(TAG, jo)) {
                    return;
                }
                JSONObject data = jo.optJSONObject("data");
                JSONArray records = data == null ? null : data.optJSONArray("goldRecords");
                if (records == null) {
                    return;
                }
                boolean stop = false;
                for (int i = 0; i < records.length(); i++) {
                    JSONObject record = records.optJSONObject(i);
                    if (record == null) {
                        continue;
                    }
                    String transTime = record.optString("transTime", "");
                    String recordDate = transTime.length() >= 10 ? transTime.substring(0, 10) : "";
                    if (recordDate.compareTo(today) < 0) {
                        //已扫过今日全部记录
                        stop = true;
                        complete = true;
                        break;
                    }
                    if (!recordDate.equals(today) || !"FLOW_IN".equals(record.optString("transType", ""))) {
                        continue;
                    }
                    String desc = record.optString("desc", "");
                    int amount = record.optInt("goldAmount", 0);
                    if ("每日签到".equals(desc)) {
                        signInDone = true;
                        signInCoins += amount;
                    }
                    else if (desc.contains("浏览任务")) {
                        taskCoins += amount;
                    }
                    else if (desc.contains("里程碑") || desc.contains("累计任务")) {
                        //里程碑领奖入账（文案待实证：2026-11-29 用户手动领 800 后的流水样本待核对，
                        //命中则计任务；未命中时该笔暂不计入当日统计，只影响统计、不影响领取）
                        taskCoins += amount;
                    }
                    else if (desc.startsWith("玩") && desc.contains("秒")) {
                        gameCoins += amount;
                    }
                }
                if (stop) {
                    break;
                }
                if (data == null || !data.optBoolean("hasMore", false)) {
                    complete = true;
                }
            }
            if (complete) {
                MagicBoxP2eStats.alignFromServer(signInDone, signInCoins, taskCoins, gameCoins);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eSyncStatsFromServer err:", t);
        }
    }

    /** 游戏任务在 TaskAttemptPolicy 里的定位键前缀，实际键为 {@code gameCenterP2eGame::<taskId>} */
    private static final String P2E_GAME_KEY_PREFIX = "gameCenterP2eGame::";

    /**
     * 赚现金游戏任务（gameTaskList）：与平台任务分开处理——
     * COMPLETED 的统一走领奖（领奖接口与平台任务共用 gameP2eTaskReceive，taskType 区分）；
     * GAME_BROWSE（LIGHT_TRAN_TASK，如几何王国「玩60秒」）做实验性完成尝试：
     * 悬浮球登记（gameP2eFloatingBallConsult，2026-11-28 抓包实证的客户端原生登记调用）
     * → 按登记响应下发的时长等待 → policy 探针重拉列表复核，翻 COMPLETED 才算成、下一轮领奖。
     * 若服务端实际按游戏引擎上报计时，完成不会翻转，实验自动落空、无副作用（登记本身只是登记）。
     * GAME_TRAN_TASK / BONUS 是真实游戏进度（过关/订单/推图）：开关开时走共享上报器
     * （MiniGameReporter，0.1853 移植自 byff GameCenter）：按 appId + gameActionDesc 向厂商上报进度，
     * 上报完同样以探针重拉列表复核（翻 COMPLETED 才算成、下一轮领奖）；开关关时继续跳过。
     */
    public static void p2eDoGameTasks(String listResp, boolean gameBrowseEnabled, boolean miniGameEnabled) {
        try {
            JSONArray gameList = p2eGameTaskList(listResp);
            if (gameList == null) {
                return;
            }
            String gameModuleId = p2eGameModuleId(listResp);
            for (int i = 0; i < gameList.length(); i++) {
                JSONObject task = gameList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskId = task.optString("taskId", "").trim();
                if (taskId.isEmpty()) {
                    continue;
                }
                String title = task.optString("title", taskId);
                String status = task.optString("taskStatus", "");
                TaskAttemptPolicy.Site site = TaskAttemptPolicy.site("MagicBoxP2eTaskList", "赚现金游戏任务",
                        p2eTaskType(task), null, MagicBox::probeP2eGameTask);
                if ("COMPLETED".equals(status)) {
                    TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                            () -> p2eReceiveTask(task, "玩一玩"), null, Log::magicBox, site);
                }
                else if (gameBrowseEnabled && !isP2eBlackListed(title)
                        && ("SIGNUP_COMPLETED".equals(status) || "UN_SIGNUP".equals(status))
                        && "GAME_BROWSE".equals(task.optString("actionType", ""))) {
                    TaskAttemptPolicy.Outcome outcome = TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                            null, () -> p2eAttemptGameBrowseTask(task, gameModuleId, status), Log::magicBox, site);
                    if (outcome == TaskAttemptPolicy.Outcome.DONE) {
                        //同轮领取（同平台任务）
                        TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                                () -> p2eReceiveTask(task, "玩一玩"), null, Log::magicBox, site);
                    }
                }
                else if (miniGameEnabled && !isP2eBlackListed(title)
                        && ("IN_COMPLETE".equals(status) || "SIGNUP_COMPLETED".equals(status) || "UN_SIGNUP".equals(status))
                        && ("GAME_TRAN_TASK".equals(task.optString("taskType", "")) || "BONUS".equals(task.optString("taskType", "")))
                        && "NORMAL".equals(task.optString("actionType", ""))) {
                    // 0.1853：真实游戏进度任务（过关/订单/推图）走共享上报器向厂商报进度
                    TaskAttemptPolicy.Outcome outcome = TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                            null, () -> p2eAttemptMiniGameTask(task), Log::magicBox, site);
                    if (outcome == TaskAttemptPolicy.Outcome.DONE) {
                        //同轮领取（同平台任务/游戏时长任务）
                        TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                                () -> p2eReceiveTask(task, "玩一玩"), null, Log::magicBox, site);
                    }
                }
                //其余游戏任务为真实进度型，不处理
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eDoGameTasks err:", t);
        }
    }

    /**
     * 游戏浏览任务完成实验：登记悬浮球 → 等满登记响应下发的时长 → 返回 DONE 交 policy 探针复核。
     * UN_SIGNUP 且任务要求报名时不试（游戏任务的报名接口未知）；登记被服务端明确拒绝返回 UNABLE。
     */
    private static TaskAttemptPolicy.Outcome p2eAttemptGameBrowseTask(JSONObject task, String gameModuleId, String statusAtList) {
        String title = task.optString("title", task.optString("taskId", ""));
        try {
            if ("UN_SIGNUP".equals(statusAtList) && task.optBoolean("needSignUp", false)) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#未报名且报名接口未知，跳过");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            String gameId = task.optString("gameId", "");
            if (gameId.isEmpty() || gameModuleId == null || gameModuleId.isEmpty()) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#缺 gameId/gameModuleId，跳过");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            String consultResp = MagicBoxRpcCall.p2eFloatingBallConsult(gameId, gameModuleId);
            if (consultResp == null || consultResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject jo = new JSONObject(consultResp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#悬浮球登记被拒");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            int waitSeconds = 60;
            JSONObject data = jo.optJSONObject("data");
            JSONObject ball = data == null ? null : data.optJSONObject("floatingBallVO");
            int s = ball == null ? 0 : ball.optInt("timeSeconds", 0);
            if (s > 0 && s <= 300) {
                waitSeconds = s;
            }
            //完成回传要带的类型：取 Consult 响应里的 floatingBallTypeList 第一项
            String ballType = "";
            JSONArray typeList = data == null ? null : data.optJSONArray("floatingBallTypeList");
            if (typeList != null && typeList.length() > 0) {
                ballType = typeList.optString(0, "");
            }
            String gameAppId = task.optString("appId", "");
            if (gameAppId.isEmpty()) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#缺 appId，无法上报时长");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            //实验三：真实链条是 登记→enterGame→时长上报；实验二缺了 enterGame 一步，
            //服务器收了时长却没记账——这里照真实样本补发进入游戏动作，再等待、再报时长
            String enterResp = MagicBoxRpcCall.p2eSubmitEnterGame(gameAppId);
            if (enterResp == null || enterResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            if (!MessageUtil.checkSuccess(TAG, new JSONObject(enterResp))) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#进入游戏动作被拒");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            Log.magicBox("游戏中心🪙玩一玩[" + title + "]#已发送进入游戏，等待" + waitSeconds + "秒");
            TimeUtil.sleep((waitSeconds + 1) * 1000L);
            //实验二：登记+等待已被证实不够——服务器认的是游戏引擎的时长上报，
            //这里代发一条 submitUserPlayDurationAction（参数与引擎实发一致，拆包实证），再由探针复核
            String reportResp = MagicBoxRpcCall.p2eSubmitPlayDuration(
                    chInfoOf(task.optString("jumpLink", "")), waitSeconds, gameAppId);
            if (reportResp == null || reportResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject reportJo = new JSONObject(reportResp);
            if (!MessageUtil.checkSuccess(TAG, reportJo)) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#时长上报被拒");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            Log.magicBox("游戏中心🪙玩一玩[" + title + "]#已上报游玩时长" + waitSeconds + "秒");
            //实验四：探针实证真实完成动作是框架组件发的 gameP2eFloatingBallComplete——
            //登记、进游戏、时长都只是前置，记账靠这一步回传
            String completeResp = MagicBoxRpcCall.p2eFloatingBallComplete(gameId, gameModuleId, ballType);
            if (completeResp == null || completeResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            if (!MessageUtil.checkSuccess(TAG, new JSONObject(completeResp))) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#悬浮球完成回传被拒");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            Log.magicBox("游戏中心🪙玩一玩[" + title + "]#已回传悬浮球完成");
            return TaskAttemptPolicy.Outcome.DONE;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eAttemptGameBrowseTask err:", t);
            return TaskAttemptPolicy.Outcome.RETRY;
        }
    }

    /**
     * 游戏进度任务完成尝试（0.1853）：胶水代码——从 P2E 游戏任务里抠出 appId + gameActionDesc，
     * 调共享上报器 MiniGameReporter 向厂商报进度；完成与否以探针重拉列表复核为准（policy 管）。
     * <p>门禁与 byff 的 GameCenter 一致：taskToken 为空的不报（BONUS 类任务常无 taskToken，
     * 如疯狂来解压，byff 同样跳过）；游戏无已知上报通道的不报（当日不再试）。
     * 上报成功但列表未翻 COMPLETED 时 policy 会把 DONE 改判 UNABLE（响应不可信），属正常复核。
     */
    private static TaskAttemptPolicy.Outcome p2eAttemptMiniGameTask(JSONObject task) {
        String title = task.optString("title", task.optString("taskId", ""));
        try {
            String appId = task.optString("appId", "").trim();
            String actionDesc = task.optString("gameActionDesc", "").trim();
            if (appId.isEmpty() || actionDesc.isEmpty()) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#缺 appId/gameActionDesc，无法上报进度");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            if (task.optString("taskToken", "").trim().isEmpty()) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#无taskToken，跳过（当天不再试）");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            if (!io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter.supports(appId)) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#无已知厂商上报通道，跳过");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter.Result result =
                    io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter.reportMiniGame(
                            appId, actionDesc, title, null, "MagicBoxP2eTaskList");
            if (result.ok) {
                Log.magicBox("游戏中心🪙玩一玩[" + title + "]#厂商进度已上报 " + result.done + "/" + result.need);
                return TaskAttemptPolicy.Outcome.DONE;
            }
            Log.magicBox("游戏中心🪙玩一玩[" + title + "]#" + result.reason);
            return result.unsupported ? TaskAttemptPolicy.Outcome.UNABLE : TaskAttemptPolicy.Outcome.RETRY;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eAttemptMiniGameTask err:", t);
            return TaskAttemptPolicy.Outcome.RETRY;
        }
    }

    /** 从任务 jumpLink 里取 chInfo（游戏以任务入口渠道启动时引擎上报时长的 source）；取不到用游戏中心默认渠道 */
    private static String chInfoOf(String jumpLink) {
        if (jumpLink != null) {
            int i = jumpLink.indexOf("chInfo=");
            if (i >= 0) {
                String rest = jumpLink.substring(i + "chInfo=".length());
                int amp = rest.indexOf('&');
                String value = (amp >= 0 ? rest.substring(0, amp) : rest).trim();
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return "ch_appcenter__chsub_9patch";
    }

    /** 游戏任务列表状态探针：重拉列表在 gameTaskList 里按 taskId 查状态，映射同平台探针 */
    private static TaskAttemptPolicy.ProbeResult probeP2eGameTask(String key) {
        String taskId = key.startsWith(P2E_GAME_KEY_PREFIX) ? key.substring(P2E_GAME_KEY_PREFIX.length()) : key;
        try {
            String resp = MagicBoxRpcCall.p2eQueryTaskList();
            if (resp == null || resp.isEmpty()) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray list = p2eGameTaskList(resp);
            if (list == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject task = findPlatformTaskById(list, taskId);
            if (task == null) {
                return TaskAttemptPolicy.ProbeResult.GONE;
            }
            return "COMPLETED".equals(task.optString("taskStatus", ""))
                    ? TaskAttemptPolicy.ProbeResult.FINISHED : TaskAttemptPolicy.ProbeResult.TODO;
        }
        catch (Throwable t) {
            Log.err(TAG, "probeP2eGameTask err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /** 从 queryTaskList 响应取 data.platformGameTaskModule.gameTaskList，异常返回 null，无模块返回空列表 */
    private static JSONArray p2eGameTaskList(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            JSONObject data = new JSONObject(resp).optJSONObject("data");
            JSONObject module = data == null ? null : data.optJSONObject("platformGameTaskModule");
            JSONArray list = module == null ? null : module.optJSONArray("gameTaskList");
            return list == null ? new JSONArray() : list;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eGameTaskList err:", t);
            return null;
        }
    }

    /** 从 queryTaskList 响应取 platformGameTaskModule.gameModuleId（悬浮球登记入参），取不到返回空串 */
    private static String p2eGameModuleId(String resp) {
        if (resp == null || resp.isEmpty()) {
            return "";
        }
        try {
            JSONObject data = new JSONObject(resp).optJSONObject("data");
            JSONObject module = data == null ? null : data.optJSONObject("platformGameTaskModule");
            return module == null ? "" : module.optString("gameModuleId", "");
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eGameModuleId err:", t);
            return "";
        }
    }

    /**
     * 平台任务完成尝试：报名只在任务自带 needSignUp=true 时才做（与 AntMember 游戏中心任务、
     * AntSports 的既有约定一致，字段可能缺失故用 optBoolean 兜底；2026-11-28 实测样本里
     * 10 条平台任务 needSignUp 全为 false，即正常情况下不报名、直接走完成动作）。
     * 报名失败按临时故障 RETRY（policy 当日最多再试 3 次，不再像旧逻辑那样失败一次烧掉一整天）；
     * 报名后（或本就已报名）先按任务下发的 floatingBall.timeSeconds 停留（模拟悬浮球计时，
     * 服务端可能按报名/曝光后的间隔校验），再调 platformTaskComplete 回传完成——
     * 该接口与参数系 2026-11-28 真机抓包实证（客户端悬浮球走完后原样调用，响应 success）。
     * 回传被服务端明确拒绝返回 UNABLE（policy 探一次认账/停试），网络级失败返回 RETRY。
     */
    private static TaskAttemptPolicy.Outcome p2eAttemptPlatformTask(JSONObject task, String statusAtList) {
        String taskId = task.optString("taskId", "").trim();
        String title = task.optString("title", taskId);
        // 0.1851④：任务列表里没有 taskToken 字段的任务（如 LIGHT_AD_TASK_0 逛一逛商品橱窗），
        // 空串发给 platformTaskComplete 会被服务端拒 REQ_PARAM_ILLEGAL；先判空，
        // 不白等 15 秒、不发非法请求，记 UNABLE 当天不再试。
        String taskToken = task.optString("taskToken", "").trim();
        if (taskToken.isEmpty()) {
            Log.magicBox("游戏中心🪙逛一逛[" + title + "]#无taskToken，跳过（当天不再试）");
            return TaskAttemptPolicy.Outcome.UNABLE;
        }
        try {
            if ("UN_SIGNUP".equals(statusAtList) && task.optBoolean("needSignUp", false)) {
                String resp = MagicBoxRpcCall.p2ePlatformTaskSignUp(taskId, taskToken);
                if (resp == null || resp.isEmpty() || !MessageUtil.checkSuccess(TAG, new JSONObject(resp))) {
                    return TaskAttemptPolicy.Outcome.RETRY;
                }
                Log.magicBox("游戏中心🪙逛一逛[" + title + "]#已报名");
            }
            if ("UN_SIGNUP".equals(statusAtList) || "SIGNUP_COMPLETED".equals(statusAtList)) {
                int waitSeconds = 15;
                JSONObject ball = task.optJSONObject("floatingBall");
                int s = ball == null ? 0 : ball.optInt("timeSeconds", 0);
                if (s > 0 && s <= 300) {
                    waitSeconds = s;
                }
                TimeUtil.sleep((waitSeconds + 1) * 1000L);
            }
            String completeResp = MagicBoxRpcCall.p2ePlatformTaskComplete(taskId, taskToken);
            if (completeResp == null || completeResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            if (!MessageUtil.checkSuccess(TAG, new JSONObject(completeResp))) {
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            Log.magicBox("游戏中心🪙逛一逛[" + title + "]#已回传完成");
            return TaskAttemptPolicy.Outcome.DONE;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eAttemptPlatformTask err:", t);
            return TaskAttemptPolicy.Outcome.RETRY;
        }
    }

    /**
     * 列表状态探针（供 TaskAttemptPolicy 复核）：重拉任务列表按 taskId 查状态，
     * COMPLETED 映射 FINISHED、查不到映射 GONE（领后从列表消失）、其余映射 TODO；
     * 响应不可用映射 UNKNOWN，调用方据此不做判定。不能用 ProbeResult.of——它不认 COMPLETED。
     */
    private static TaskAttemptPolicy.ProbeResult probeP2eTask(String key) {
        String taskId = key.startsWith(P2E_KEY_PREFIX) ? key.substring(P2E_KEY_PREFIX.length()) : key;
        try {
            String resp = MagicBoxRpcCall.p2eQueryTaskList();
            if (resp == null || resp.isEmpty()) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject data = new JSONObject(resp).optJSONObject("data");
            JSONObject module = data == null ? null : data.optJSONObject("platformGameTaskModule");
            JSONArray list = module == null ? null : module.optJSONArray("platformTaskList");
            if (list == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject task = findPlatformTaskById(list, taskId);
            if (task == null) {
                return TaskAttemptPolicy.ProbeResult.GONE;
            }
            return "COMPLETED".equals(task.optString("taskStatus", ""))
                    ? TaskAttemptPolicy.ProbeResult.FINISHED : TaskAttemptPolicy.ProbeResult.TODO;
        }
        catch (Throwable t) {
            Log.err(TAG, "probeP2eTask err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /**
     * 任务列表原始响应每日存档一份到日志目录（p2e_tasklist_sample.json），
     * 供确认任务对象字段（taskType / floatingBall / 跳转参数）以定完成动作实现；拉日志时一并取回。
     */
    private static void dumpTaskListSample(String resp) {
        if (resp == null || resp.isEmpty() || Status.hasFlagToday("gameCenterP2eTaskListSample")) {
            return;
        }
        try {
            File file = new File(FileUtil.LOG_DIRECTORY_FILE, "p2e_tasklist_sample.json");
            if (FileUtil.write2File(resp, file)) {
                Status.flagToday("gameCenterP2eTaskListSample");
                Log.magicBox("游戏中心🪙赚现金任务列表样本已存档#[" + resp.length() + "字节]");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "dumpTaskListSample err:", t);
        }
    }

    /** 任务类型：领奖与 policy 的 bizKey 共用同一取值，缺省与领奖侧一致 */
    private static String p2eTaskType(JSONObject task) {
        String taskType = task.optString("taskType", "").trim();
        return taskType.isEmpty() ? "PLATFORM_TRAN_TASK" : taskType;
    }

    /** 中文标题里的交易/履约类关键词（policy 只识别 taskType 拼音关键词，这里补标题一层） */
    private static boolean isTransactionTitle(String title) {
        return title.contains("充值") || title.contains("支付") || title.contains("购买")
                || title.contains("消费") || title.contains("缴费");
    }

    /**
     * 累计任务奖励（里程碑）自动领取：任务列表 data.taskMileStoneRewardVO.taskMileStoneList 里
     * status=COMPLETED 的条目可领（做满 18/25/30 次分别领 800/1500/2000 金币），
     * 领取参数全取自该条目（taskMileStoneId / outBizNo / sign，原样回传），
     * 2026-11-29 用户手动领 800 的真机抓包实证（响应 data.receiveSuccess=true，
     * 随后列表里该条目翻为 RECEIVED，下一轮不再重复领）。
     * 只认 COMPLETED：PROCESSING / UNFINISHED 未达标、RECEIVED 已领过，都跳过。
     */
    private static void p2eClaimMileStones(String listResp) {
        if (listResp == null || listResp.isEmpty()) {
            return;
        }
        try {
            JSONObject data = new JSONObject(listResp).optJSONObject("data");
            JSONObject vo = data == null ? null : data.optJSONObject("taskMileStoneRewardVO");
            JSONArray list = vo == null ? null : vo.optJSONArray("taskMileStoneList");
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject ms = list.optJSONObject(i);
                if (ms == null || !"COMPLETED".equals(ms.optString("status", ""))) {
                    continue;
                }
                String id = ms.optString("taskMileStoneId", "").trim();
                String outBizNo = ms.optString("outBizNo", "").trim();
                String sign = ms.optString("sign", "").trim();
                if (id.isEmpty() || outBizNo.isEmpty() || sign.isEmpty()) {
                    continue;
                }
                int num = ms.optInt("mileStoneNum", 0);
                int coins = ms.optInt("goldCoinAmount", 0);
                String resp = MagicBoxRpcCall.p2eReceiveTaskMileStoneReward(id, outBizNo, sign);
                if (resp == null || resp.isEmpty()) {
                    continue;
                }
                JSONObject jo = new JSONObject(resp);
                if (!MessageUtil.checkSuccess(TAG, jo)) {
                    Log.magicBox("游戏中心🪙累计任务奖励[满" + num + "次]#领取被拒");
                    continue;
                }
                JSONObject rdata = jo.optJSONObject("data");
                if (rdata != null && rdata.optBoolean("receiveSuccess", false)) {
                    Log.magicBox("游戏中心🪙累计任务奖励[满" + num + "次]#获得[" + coins + "金币]");
                    MagicBoxP2eStats.addReceive("累计任务奖励", coins);
                    NotificationUtil.notifyReward("游戏中心累计任务奖励：满" + num + "次，获得" + coins + "金币", "2021003125685383");
                }
                else {
                    Log.magicBox("游戏中心🪙累计任务奖励[满" + num + "次]#领取未确认");
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eClaimMileStones err:", t);
        }
    }

    /** 领取单个平台任务奖励，成功返回 true */
    private static boolean p2eReceiveTask(JSONObject task) {
        return p2eReceiveTask(task, "逛一逛");
    }

    /** 领取单个任务奖励（平台/游戏共用同一领奖接口，kind 只区分日志措辞），成功返回 true */
    private static boolean p2eReceiveTask(JSONObject task, String kind) {
        String taskId = task.optString("taskId", "").trim();
        String title = task.optString("title", taskId);
        try {
            String resp = MagicBoxRpcCall.p2eGameTaskReceive(taskId, task.optString("taskToken", ""),
                    p2eTaskType(task));
            if (resp == null || resp.isEmpty()) {
                return false;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            if (data != null && data.optBoolean("receiveSuccess", false)) {
                Log.magicBox("游戏中心🪙" + kind + "[" + title + "]#获得[" + data.optInt("coinAmount", 0) + "金币]");
                MagicBoxP2eStats.addReceive(kind, data.optInt("coinAmount", 0));
                return true;
            }
            Log.magicBox("游戏中心🪙" + kind + "[" + title + "]#领取未确认");
            return false;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eReceiveTask err:", t);
            return false;
        }
    }

    /** 从 queryTaskList 响应取 data.platformGameTaskModule.platformTaskList，异常返回 null，无模块返回空列表 */
    private static JSONArray p2ePlatformTaskList(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            JSONObject data = new JSONObject(resp).optJSONObject("data");
            JSONObject module = data == null ? null : data.optJSONObject("platformGameTaskModule");
            JSONArray list = module == null ? null : module.optJSONArray("platformTaskList");
            return list == null ? new JSONArray() : list;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2ePlatformTaskList err:", t);
            return null;
        }
    }

    /**
     * 每日一次把当日任务标题（平台 + 游戏两份列表）同步进 MagicBoxP2eTaskListMap，
     * 供黑名单列表的选项来源（与农场 initAntFarmTaskListMap 同构，只是挂在任务运行路径上）；
     * 自动黑名单开启时再把预置项同步进黑名单字段（本模块暂无预置项，登记表为空集）。
     */
    private static void syncP2eTaskListMap(String listResp, boolean autoBlackList) {
        if (Status.hasFlagToday("gameCenterP2eTaskListMapSynced")) {
            return;
        }
        try {
            MagicBoxP2eTaskListMap.load();
            JSONArray[] lists = {p2ePlatformTaskList(listResp), p2eGameTaskList(listResp)};
            for (JSONArray list : lists) {
                if (list == null) {
                    continue;
                }
                for (int i = 0; i < list.length(); i++) {
                    JSONObject task = list.optJSONObject(i);
                    if (task == null) {
                        continue;
                    }
                    String title = task.optString("title", "").trim();
                    if (!title.isEmpty()) {
                        MagicBoxP2eTaskListMap.add(title, title);
                    }
                }
            }
            MagicBoxP2eTaskListMap.save();
            Status.flagToday("gameCenterP2eTaskListMapSynced");
            if (autoBlackList) {
                MessageUtil.syncTaskBlackList("魔盒赚现金任务", "MagicBoxP2eTaskList",
                        MessageUtil.presetBlackList("MagicBox", "MagicBoxP2eTaskList"),
                        new HashSet<>(), p2eBlackListField());
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "syncP2eTaskListMap err:", t);
        }
    }

    /** 从 ConfigV2 取本模块的黑名单列表字段（静态执行路径没有模块实例，与农场 init 的取法一致） */
    private static SelectModelField p2eBlackListField() {
        try {
            ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get("MagicBox");
            if (fields == null) {
                return null;
            }
            Object field = fields.get("MagicBoxP2eTaskList");
            return field instanceof SelectModelField ? (SelectModelField) field : null;
        }
        catch (Throwable t) {
            Log.err(TAG, "p2eBlackListField err:", t);
            return null;
        }
    }

    /** 标题是否在用户/自动黑名单里（字段值即标题集合，与农场的判定方式一致） */
    private static boolean isP2eBlackListed(String title) {
        SelectModelField field = p2eBlackListField();
        if (field == null) {
            return false;
        }
        Set<String> values = field.getValue();
        return values != null && values.contains(title);
    }

    /** 按 taskId 在平台任务列表里找任务 */
    private static JSONObject findPlatformTaskById(JSONArray taskList, String taskId) {
        for (int i = 0; i < taskList.length(); i++) {
            JSONObject task = taskList.optJSONObject(i);
            if (task != null && taskId.equals(task.optString("taskId", "").trim())) {
                return task;
            }
        }
        return null;
    }

    // ================= 玩赚支付宝（会员新任务中心） =================

    /**
     * 玩赚签到：signStatusQuery 的日历里今日项 signStatus=SIGNED 才算已签；
     * 未签则裸调 doSign（不带验证码令牌）并重查复核，成功后顺带每日一次抽卡。
     * 裸调被拒多半是风控要求页内 antcaptcha 验证——令牌由页内 SDK 加密生成、模块无法伪造，
     * 置当日 blocked 标记后不再重试，次日再试（验证码是偶发风控，非常态）。
     */
    public static void wanzhuanCheckAndSignIn(boolean force) {
        if (!force && Status.hasFlagToday("wanzhuanSignIn")) {
            return;
        }
        try {
            String resp = WanZhuanRpcCall.signStatusQuery();
            if (resp == null || resp.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            JSONObject signInfo = jo.optJSONObject("signInfo");
            if (signInfo == null) {
                return;
            }
            if (wanzhuanSignedToday(signInfo)) {
                Status.flagToday("wanzhuanSignIn");
                wanzhuanDrawCard();
                return;
            }
            if (!force && Status.hasFlagToday("wanzhuanSignInBlocked")) {
                return;
            }
            String signResp = WanZhuanRpcCall.doSign();
            if (signResp == null || signResp.isEmpty()) {
                return;
            }
            JSONObject signJo = new JSONObject(signResp);
            if (!MessageUtil.checkSuccess(TAG, signJo)) {
                Status.flagToday("wanzhuanSignInBlocked");
                Log.magicBox("玩赚🎁签到#被拒绝（" + signJo.optString("resultCode", "") + "），可能需要验证码，今日跳过");
                return;
            }
            // 复核：重拉状态，今日项翻转为 SIGNED 才计成功
            boolean signed = false;
            String verifyResp = WanZhuanRpcCall.signStatusQuery();
            if (verifyResp != null && !verifyResp.isEmpty()) {
                JSONObject verifyInfo = new JSONObject(verifyResp).optJSONObject("signInfo");
                signed = verifyInfo != null && wanzhuanSignedToday(verifyInfo);
            }
            if (!signed) {
                return;
            }
            Status.flagToday("wanzhuanSignIn");
            String amount = signJo.optString("signAmount", "").trim();
            String unit = signJo.optString("signAmountUnit", "").trim();
            Log.magicBox("玩赚🎁签到#获得[" + amount + unit + "]");
            wanzhuanDrawCard();
        }
        catch (Throwable t) {
            Log.err(TAG, "wanzhuanCheckAndSignIn err:", t);
        }
    }

    /** 日历项里 signDate=今日 的 signStatus 是否为 SIGNED */
    private static boolean wanzhuanSignedToday(JSONObject signInfo) {
        JSONArray items = signInfo.optJSONArray("calendarItemList");
        if (items == null) {
            return false;
        }
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && today.equals(item.optString("signDate", ""))) {
                return "SIGNED".equals(item.optString("signStatus", ""));
            }
        }
        return false;
    }

    /** 签到抽卡：每日一次，奖品文案取 prizeInfo.benefitDesc */
    private static void wanzhuanDrawCard() {
        if (Status.hasFlagToday("wanzhuanDrawCard")) {
            return;
        }
        try {
            String resp = WanZhuanRpcCall.drawCard();
            if (resp == null || resp.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            Status.flagToday("wanzhuanDrawCard");
            JSONObject prize = jo.optJSONObject("prizeInfo");
            String desc = prize == null ? "" : prize.optString("benefitDesc", "").trim();
            Log.magicBox("玩赚🎁签到抽卡#获得[" + (desc.isEmpty() ? "奖励" : desc) + "]");
        }
        catch (Throwable t) {
            Log.err(TAG, "wanzhuanDrawCard err:", t);
        }
    }

    /**
     * 玩赚任务：只做 VIEW_TASK 浏览类（报名→停留→回传→重拉列表核对，完成即到账）；
     * NORMAL_TASK 多为充值/借呗/办卡/游戏进度等真实行为任务，一律跳过。
     */
    public static void wanzhuanDoTasks(boolean force, boolean autoBlackList) {
        try {
            String listResp = WanZhuanRpcCall.queryTaskList();
            if (listResp == null || listResp.isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(listResp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            syncWanzhuanTaskListMap(listResp, autoBlackList);
            JSONArray tasks = wanzhuanTaskArray(jo);
            if (tasks == null) {
                return;
            }
            int skippedReal = 0;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskCode = task.optString("taskCode", "").trim();
                if (taskCode.isEmpty()) {
                    continue;
                }
                if (!"VIEW_TASK".equals(task.optString("taskType", ""))) {
                    skippedReal++;
                    continue;
                }
                String title = task.optString("taskName", taskCode);
                if (isWanzhuanBlackListed(title)) {
                    continue;
                }
                JSONObject attemptTask = task;
                TaskAttemptPolicy.handle(WANZHUAN_KEY_PREFIX + taskCode, title,
                        null, () -> wanzhuanAttemptTask(attemptTask), Log::magicBox,
                        TaskAttemptPolicy.site("WanzhuanTaskList", "玩赚任务",
                                task.optString("taskType", ""), null, MagicBox::probeWanzhuanTask));
            }
            if (skippedReal > 0 && !Status.hasFlagToday("wanzhuanSkipSummary")) {
                Status.flagToday("wanzhuanSkipSummary");
                Log.magicBox("玩赚🧾本日" + skippedReal + "个真实行为任务（充值/办卡/游戏进度等）已跳过");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "wanzhuanDoTasks err:", t);
        }
    }

    /** 任务数组在 taskGroupList[0].taskList（抓包实证单分组） */
    private static JSONArray wanzhuanTaskArray(JSONObject listJo) {
        JSONArray groups = listJo.optJSONArray("taskGroupList");
        if (groups == null || groups.length() == 0) {
            return null;
        }
        JSONObject first = groups.optJSONObject(0);
        return first == null ? null : first.optJSONArray("taskList");
    }

    /** 单个浏览任务的尝试：待报名先裸调报名（被拒多半是验证码风控，判 UNABLE），停留后回传完成 */
    private static TaskAttemptPolicy.Outcome wanzhuanAttemptTask(JSONObject task) {
        String title = task.optString("taskName", task.optString("taskCode", ""));
        try {
            if ("SIGNUP".equals(task.optString("taskAction", ""))) {
                // 风控归属：当前步骤是「报名」
                io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("报名");
                String upResp = WanZhuanRpcCall.taskSignUp(task);
                if (upResp == null || upResp.isEmpty()) {
                    return TaskAttemptPolicy.Outcome.RETRY;
                }
                JSONObject upJo = new JSONObject(upResp);
                if (!MessageUtil.checkSuccess(TAG, upJo)) {
                    Log.magicBox("玩赚🧾逛一逛[" + title + "]#报名被拒（" + upJo.optString("resultCode", "") + "），可能需要验证码");
                    return TaskAttemptPolicy.Outcome.UNABLE;
                }
                Log.magicBox("玩赚🧾逛一逛[" + title + "]#已报名");
                // 模拟浏览停留：真实页内流程从报名到完成约 20 秒
                TimeUtil.sleep(15000L);
            }
            // 风控归属：当前步骤是「完成」
            io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("完成");
            String doneResp = WanZhuanRpcCall.taskComplete(task);
            if (doneResp == null || doneResp.isEmpty()) {
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            if (!MessageUtil.checkSuccess(TAG, new JSONObject(doneResp))) {
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            Log.magicBox("玩赚🧾逛一逛[" + title + "]#已回传完成");
            return TaskAttemptPolicy.Outcome.DONE;
        }
        catch (Throwable t) {
            Log.err(TAG, "wanzhuanAttemptTask err:", t);
            return TaskAttemptPolicy.Outcome.RETRY;
        }
    }

    /** 列表状态探针：完成即从列表消失（抓包实证），查不到映射 GONE、还在映射 TODO、响应不可用映射 UNKNOWN */
    private static TaskAttemptPolicy.ProbeResult probeWanzhuanTask(String key) {
        String taskCode = key.startsWith(WANZHUAN_KEY_PREFIX) ? key.substring(WANZHUAN_KEY_PREFIX.length()) : key;
        try {
            String resp = WanZhuanRpcCall.queryTaskList();
            if (resp == null || resp.isEmpty()) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray tasks = wanzhuanTaskArray(jo);
            if (tasks == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task != null && taskCode.equals(task.optString("taskCode", "").trim())) {
                    return TaskAttemptPolicy.ProbeResult.TODO;
                }
            }
            return TaskAttemptPolicy.ProbeResult.GONE;
        }
        catch (Throwable t) {
            Log.err(TAG, "probeWanzhuanTask err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /** 每日一次把当日任务标题同步进 WanzhuanTaskListMap，供黑名单列表的选项来源（与 syncP2eTaskListMap 同构） */
    private static void syncWanzhuanTaskListMap(String listResp, boolean autoBlackList) {
        if (Status.hasFlagToday("wanzhuanTaskListMapSynced")) {
            return;
        }
        try {
            JSONArray tasks = wanzhuanTaskArray(new JSONObject(listResp));
            if (tasks == null) {
                return;
            }
            WanzhuanTaskListMap.load();
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String title = task.optString("taskName", "").trim();
                if (!title.isEmpty()) {
                    WanzhuanTaskListMap.add(title, title);
                }
            }
            WanzhuanTaskListMap.save();
            Status.flagToday("wanzhuanTaskListMapSynced");
            if (autoBlackList) {
                MessageUtil.syncTaskBlackList("魔盒玩赚任务", "WanzhuanTaskList",
                        MessageUtil.presetBlackList("MagicBox", "WanzhuanTaskList"),
                        new HashSet<>(), wanzhuanBlackListField());
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "syncWanzhuanTaskListMap err:", t);
        }
    }

    /** 从 ConfigV2 取本模块的玩赚黑名单列表字段（与 p2eBlackListField 同取法） */
    private static SelectModelField wanzhuanBlackListField() {
        try {
            ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get("MagicBox");
            if (fields == null) {
                return null;
            }
            Object field = fields.get("WanzhuanTaskList");
            return field instanceof SelectModelField ? (SelectModelField) field : null;
        }
        catch (Throwable t) {
            Log.err(TAG, "wanzhuanBlackListField err:", t);
            return null;
        }
    }

    /** 标题是否在用户/自动黑名单里（与 isP2eBlackListed 同判定） */
    private static boolean isWanzhuanBlackListed(String title) {
        SelectModelField field = wanzhuanBlackListField();
        if (field == null) {
            return false;
        }
        Set<String> values = field.getValue();
        return values != null && values.contains(title);
    }
}
