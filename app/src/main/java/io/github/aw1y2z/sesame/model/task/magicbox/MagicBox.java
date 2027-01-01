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
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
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
import io.github.aw1y2z.sesame.util.TaskCancelledException;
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
    private BooleanModelField gameCenterP2EExchange;
    private IntegerModelField gameCenterP2EExchangeInterval;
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
    // 体育乐游记（2026-12-19 重构：日常流程内嵌无开关，字段只剩总闸/拉条/开城/帮遛/提现；
    // 预选、帮遛对象、邀请码是结构化数据，进 SportsStore 按账号文件，不进 ConfigV2）
    private BooleanModelField sportsPlay;
    private IntegerModelField sportsMaxForwardPerRun;
    private BooleanModelField sportsAutoOpenCity;
    private BooleanModelField sportsAutoWithdraw;
    private IntegerModelField sportsWithdrawMinFen;
    private BooleanModelField sportsAutoAssist;
    // 旧多码字段留注册只读：首次读到非空迁进 SportsStore，之后再也不读、更不回写。
    // 留着注册比删了再从原文抠稳，两个进程谁先保存都不会把码丢了；界面显式隐藏。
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
    // 3小时公益（2026-12-11 移植自 XR 3小时公益.js）：入口总开关 + TTS；AI 走 AI答统一配置
    private BooleanModelField threeHoursPlay;
    private StringModelField threeHoursTtsUrl;
    // 网商银行（2026-12-12 移植自 XR LoanPromoWeb.js）：入口总开关 + 任务/过期福利金抽奖两个内开关
    private BooleanModelField wsyhPlay;
    private BooleanModelField wsyhTaskPlay;
    private BooleanModelField wsyhLotteryPlay;
    // 天天赚现金（2026-12-12 原样移植自 Sesame-F DailyCash）：入口总开关 + 每日签到/满5元领取两个内开关
    private BooleanModelField dailyCashPlay;
    private BooleanModelField dailyCashCheckIn;
    private BooleanModelField dailyCashReceiveCash;
    private BooleanModelField consumeGoldPlay;
    // 好家缴费金（2026-12-27 恢复入口改名，Lovesky 1.6.9 新协议）：入口总开关 + 内开关
    private BooleanModelField haojiaWuyouPlay;
    private BooleanModelField haojiaWuyou;
    private BooleanModelField entityRedPacketPlay;
    private final PromoprodRewards promoprodRewards = new PromoprodRewards();
    private final JingTanBlessing jingTanBlessing = new JingTanBlessing();
    private IntegerModelField consumeGoldIntervalHours;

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
        // 默认关（2026-12-27 统一口径，只影响新配置）；二级页内各配置项的显示不与它挂钩
        modelFields.addField(gameCenterP2EPlay = new BooleanModelField("gameCenterP2EPlay", "游戏中心赚现金", false).execBypass().setDescription("赚现金入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(gameCenterP2ESignIn = new BooleanModelField("gameCenterP2ESignIn", "游戏中心 | 赚现金签到", false).execBypass().setDescription("游戏中心赚现金签到"));
        modelFields.addField(gameCenterP2ETask = new BooleanModelField("gameCenterP2ETask", "游戏中心 | 赚现金任务", false).execBypass().setDescription("游戏中心赚现金任务"));
        modelFields.addField(gameCenterP2EGameBrowse = new BooleanModelField("gameCenterP2EGameBrowse", "游戏中心 | 赚现金游戏时长任务", true).execBypass().setDescription("游戏中心赚现金游戏时长任务").setDependsOn("gameCenterP2ETask"));
        modelFields.addField(gameCenterP2EMiniGame = new BooleanModelField("gameCenterP2EMiniGame", "游戏中心 | 赚现金小游戏过关", false).execBypass().setDescription("游戏中心赚现金小游戏过关").setDependsOn("gameCenterP2ETask"));
        // 0.1854⑦ 小游戏表快照自动更新：开关默认关；URL 为空时不拉取；每天最多拉一次，失败保留旧表
        modelFields.addField(miniGameTableAutoUpdate = new BooleanModelField("miniGameTableAutoUpdate", "小游戏表 | 自动更新快照", false).execNotListed().setDependsOn("gameCenterP2ETask"));
        modelFields.addField(miniGameTableUpdateUrl = new StringModelField("miniGameTableUpdateUrl", "小游戏表 | 快照更新地址（拉取失败保留旧表）", "").setDependsOn("miniGameTableAutoUpdate"));
        modelFields.addField(gameCenterP2EMilestone = new BooleanModelField("gameCenterP2EMilestone", "游戏中心 | 赚现金累计任务奖励", true).execBypass().setDescription("游戏中心赚现金累计任务奖励").setDependsOn("gameCenterP2ETask"));
        modelFields.addField(gameCenterP2EExchange = new BooleanModelField("gameCenterP2EExchange", "游戏中心 | 自动兑换红包", false).execNotListed().setDescription("只抢10元档，0点蹲点抢额度，金币不够不抢，真钱默认关，不能强制执行"));
        modelFields.addField(gameCenterP2EExchangeInterval = new IntegerModelField("gameCenterP2EExchangeInterval", "游戏中心 | 兑换提交间隔(毫秒)", 500, 100, 5000).setDescription("每次提交间隔，实际在设定值正负100毫秒内随机"));
        P2eExchangeSniper.ensureRunning(
                () -> gameCenterP2EExchange.getValue(),
                () -> gameCenterP2EExchangeInterval.getValue());
        modelFields.addField(AutoMagicBoxP2eTaskList = new BooleanModelField("AutoMagicBoxP2eTaskList", "游戏中心 | 赚现金自动黑名单", true).execNotListed().setDependsOn("gameCenterP2ETask"));
        modelFields.addField(MagicBoxP2eTaskList = new SelectModelField("MagicBoxP2eTaskList", "游戏中心 | 赚现金黑名单列表", new LinkedHashSet<>(), AlipayMagicBoxP2eTaskList::getList).setDependsOn("AutoMagicBoxP2eTaskList"));
        modelFields.addField(chongyaPlay = new BooleanModelField("chongyaPlay", "冲鸭攒话费", false).execBypass().setDescription("冲鸭入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(chongyaSignIn = new BooleanModelField("chongyaSignIn", "冲鸭攒话费 | 签到", false).execBypass().setDescription("冲鸭攒话费签到"));
        modelFields.addField(chongyaTask = new BooleanModelField("chongyaTask", "冲鸭攒话费 | 浏览任务", false).execBypass().setDescription("冲鸭攒话费浏览任务"));
        modelFields.addField(AutoChongyaTaskList = new BooleanModelField("AutoChongyaTaskList", "冲鸭攒话费 | 自动黑名单", true).execNotListed().setDependsOn("chongyaTask"));
        modelFields.addField(ChongyaTaskList = new SelectModelField("ChongyaTaskList", "冲鸭攒话费 | 黑名单列表", new LinkedHashSet<>(), AlipayChongyaTaskList::getList).setDependsOn("AutoChongyaTaskList"));
        // 魔盒各业务字段在一级页只留入口行，字段本体在各自二级页渲染（见 MiuixGroupFieldsActivity 的 MAGICBOX_SUBPAGES）
        modelFields.addField(wanzhuanPlay = new BooleanModelField("wanzhuanPlay", "玩赚支付宝", false).execBypass().setDescription("玩赚入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(wanzhuanSignIn = new BooleanModelField("wanzhuanSignIn", "玩赚 | 签到", false).execBypass().setDescription("玩赚签到"));
        modelFields.addField(wanzhuanTask = new BooleanModelField("wanzhuanTask", "玩赚 | 浏览任务", false).execBypass().setDescription("玩赚浏览任务"));
        modelFields.addField(AutoWanzhuanTaskList = new BooleanModelField("AutoWanzhuanTaskList", "玩赚 | 自动黑名单", true).execNotListed().setDependsOn("wanzhuanTask"));
        modelFields.addField(WanzhuanTaskList = new SelectModelField("WanzhuanTaskList", "玩赚 | 黑名单列表", new LinkedHashSet<>(), AlipayWanzhuanTaskList::getList).setDependsOn("AutoWanzhuanTaskList"));
        // 体育游乐记（2026-12-10 移植自 F + Lovesky 1.5.38 任务自动完成）：字段本体在体育游乐记二级页渲染
        // 体育乐游记（2026-12-19 重构第一批）：跑前领体力、自动领奖励、自动做任务、任务上限 20、
        // 刮刮乐提醒、自动处理前进事件、体力富余自动换城市、开城策略三选一加关键词共 9 个字段
        // 已批删（用户当面定，覆盖原开关保留准则的这几项）。删注册等于下次保存丢旧值，这正是要的；
        // 回滚旧版本这几项会回到默认。字段名保留「体育游乐记 | 」前缀供搜索命中，第二批专用页面
        // 自己按确认稿给标题，不读字段名。
        modelFields.addField(sportsPlay = new BooleanModelField("sportsPlay", "体育游乐记", false).execBypass().setDescription("体育乐游记入口总开关：关掉后前进、做任务、开城都不跑。没开通过的账号定时轮会自动开通，弹窗轮不代开通"));
        modelFields.addField(sportsMaxForwardPerRun = new IntegerModelField("sportsMaxForwardPerRun", "体育游乐记 | 单轮前进次数上限", 200, 0, 200).setDescription("跨城市总预算，拉到 0 不限制、跑到体力没有为止；每步最多 2000，临近站点和终点按剩余距离扣"));
        modelFields.addField(sportsAutoOpenCity = new BooleanModelField("sportsAutoOpenCity", "体育游乐记 | 自动开启新城市", false).execRequireSwitch().setDescription("只开选好奖品的城，没选的不开；默认关。下一轮检查，没开通按预选开通、开通过跳过"));
        modelFields.addField(sportsAutoWithdraw = new BooleanModelField("sportsAutoWithdraw", "体育游乐记 | 自动提现奖励余额", false).execRequireSwitch().setDescription("一天只能提现一次，真钱，默认关"));
        // 2026-12-19 晚用户定：界面是 0–10 元、步进 0.1 的拉条，存储仍是分，所以范围 0–1000。
        // 存量超过 10 元的字段加载时先夹到 1000；非整角的对齐在 SesameSports.normalizeWithdrawMinFen，
        // 界面和运行共用，向上对齐、正数绝不变成 0（0 只表示用户自己拉到不限制）
        modelFields.addField(sportsWithdrawMinFen = new IntegerModelField("sportsWithdrawMinFen", "体育游乐记 | 最低提现金额(分)", 100, 0, SesameSports.WITHDRAW_MIN_MAX_FEN).setDescription("余额大于等于这个数才提现；0 是不限制，有余额就提。一天只能提现一次"));
        modelFields.addField(sportsAutoAssist = new BooleanModelField("sportsAutoAssist", "体育游乐记 | 自动帮遛好友", false).execRequireSwitch().setDescription("只帮单选启用的那一位；关系没到期前只能绑一位，切换了服务端也不认，要等到期"));
        modelFields.addField(sportsAssistCodes = new StringModelField("sportsAssistCodes", "体育游乐记 | 好友邀请码（旧，只读迁移）", "").setDescription("旧字段，已迁到帮遛对象里，这里只留作迁移来源，不用再填"));
        // 种花大作战（2026-12-11 从 OTHER 分组搬进魔盒）：总开关 plantingFlowersPlay 已搬到魔盒一级页的入口行上，
        // 二级页内留 7 个配置项（F 原有的自动任务开关 plantingFlowers 原样补回，排第一），显示不再与 plantingFlowersPlay
        // 挂钩（不 dependsOn），全部常显；每个配置项带小字简要说明（description）；入口开关与自动任务开关默认都关
        modelFields.addField(plantingFlowersPlay = new BooleanModelField("plantingFlowersPlay", "种花大作战", false).execBypass().setDescription("种花大作战入口总开关：关掉后签到、做任务、浇水、收花豆都不跑"));
        modelFields.addField(plantingFlowers = new BooleanModelField("plantingFlowers", "种花大作战 | 自动任务", false).execBypass().setDescription("种花大作战自动任务：签到、做任务、浇水、收花豆"));
        modelFields.addField(plantingFlowersShareEnable = new BooleanModelField("plantingFlowersShareEnable", "种花大作战 | 口令助力", false).execRequireSwitch().setDescription("每天最多帮 3 个好友助力，需填口令池地址"));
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
        modelFields.addField(expressPlay = new BooleanModelField("expressPlay", "我的快递", false).execBypass().setDescription("我的快递入口总开关：关掉后福利加和裹粒橙都不跑"));
        modelFields.addField(KuaiDiFuLiJia = new BooleanModelField("KuaiDiFuLiJia", "福利加", false).execBypass().setDescription("我的快递福利加：推荐任务+普通任务，做完领森林活力、海洋碎片、积分等"));
        modelFields.addField(parcelJourney = new BooleanModelField("parcelJourney", "包裹游历裹粒橙", false).execBypass().setDescription("包裹游历裹粒橙：攒芝麻粒、一键领裹力橙、连续向前冲棋盘领红包"));
        modelFields.addField(huaHuaKaPlay = new BooleanModelField("huaHuaKaPlay", "花花卡", false).execBypass().setDescription("花花卡入口总开关：关掉后做任务和翻卡都不跑"));
        modelFields.addField(huaHuaKaTask = new BooleanModelField("huaHuaKaTask", "花花卡 | 做任务", false).execBypass().setDescription("做花花卡任务得翻卡次数并领奖"));
        modelFields.addField(huaHuaKaFlop = new BooleanModelField("huaHuaKaFlop", "花花卡 | 翻卡合卡", false).execRequireSwitch().setDescription("翻卡集碎片，碎片齐了自动合卡领奖"));
        modelFields.addField(carGodCardPlay = new BooleanModelField("carGodCardPlay", "车神卡", false).execBypass().setDescription("车神卡入口总开关：查可领车主权益并自动领取"));
        modelFields.addField(yebPlay = new BooleanModelField("yebPlay", "余额宝", false).execBypass().setDescription("余额宝入口总开关：关掉后体验金和养鱼都不跑"));
        modelFields.addField(yebExpGoldPlay = new BooleanModelField("yebExpGoldPlay", "余额宝体验金", false).execRequireSwitch().setDescription("签到、做任务领体验金、激活体验金算收益"));
        modelFields.addField(yebFishPlay = new BooleanModelField("yebFishPlay", "余额宝养鱼", false).execRequireSwitch().setDescription("签到、喂鱼任务、领金泡泡、喂鱼、金泡泡兑换奖品"));
        modelFields.addField(stickerWorldPlay = new BooleanModelField("stickerWorldPlay", "贴纸世界", false).execBypass().setDescription("贴纸世界入口总开关：领贴纸、积木合成与章节奖励、贴纸升级、每日产币"));
        modelFields.addField(threeHoursPlay = new BooleanModelField("threeHoursPlay", "3小时公益", false).execRequireSwitch().setDescription("3小时公益入口总开关：投票、捐步、益起读、写回复、派对爱能、捐赠健康能量"));
        modelFields.addField(threeHoursTtsUrl = new StringModelField("threeHoursTtsUrl", "TTS接口地址", "https://fanyi.baidu.com/gettts?lan=zh&text={text}&spd=3&source=web").setDescription("益起读语音合成地址，{text} 为文本占位；默认百度翻译免费朗读"));
        modelFields.addField(wsyhPlay = new BooleanModelField("wsyhPlay", "网商银行", false).execBypass().setDescription("网商银行入口总开关：关掉后福利日/福利金任务、数币签到任务、抽奖都不跑"));
        modelFields.addField(wsyhTaskPlay = new BooleanModelField("wsyhTaskPlay", "网商银行任务", false).execBypass().setDescription("福利日/福利金任务、数币签到、数币任务领福利金"));
        modelFields.addField(wsyhLotteryPlay = new BooleanModelField("wsyhLotteryPlay", "过期福利金抽奖", false).execRequireSwitch().setDescription("今天到期的福利金每 300 抽一次奖，每天只跑一次"));
        modelFields.addField(dailyCashPlay = new BooleanModelField("dailyCashPlay", "天天赚现金", false).execBypass().setDescription("天天赚现金入口总开关：关掉后签到和满5元领取都不跑"));
        modelFields.addField(dailyCashCheckIn = new BooleanModelField("dailyCashCheckIn", "每日签到", false).execBypass().setDescription("搜索入口签到，用查询返回的场景码签"));
        modelFields.addField(dailyCashReceiveCash = new BooleanModelField("dailyCashReceiveCash", "累计满5元领取(每日最多一次)", false).execRequireSwitch().setDescription("累计满5元自动领取到账"));
        modelFields.addField(consumeGoldPlay = new BooleanModelField("consumeGoldPlay", "消费金", false).execRequireSwitch().setDescription("消费金入口总开关：签到开箱、做任务领消费金、投币抽奖；接口风控严，被拒绝（1009）当天自动停"));
        modelFields.addField(consumeGoldIntervalHours = new IntegerModelField("consumeGoldIntervalHours", "运行间隔(小时)", 6, 1, 24).setDescription("多久跑一轮消费金；F 原版固定 6 小时"));
        modelFields.addField(haojiaWuyouPlay = new BooleanModelField("haojiaWuyouPlay", "好家缴费金", false).execBypass().setDescription("好家缴费金入口总开关：关掉后签到和任务都不跑"));
        modelFields.addField(haojiaWuyou = new BooleanModelField("haojiaWuyou", "好家缴费金 | 签到与任务", false).execBypass().setDescription("好家缴费金：每日签到、做任务领缴费金"));
        modelFields.addField(entityRedPacketPlay = new BooleanModelField("entityRedPacketPlay", "支付有礼", false).execBypass().setDescription("支付有礼入口总开关：关掉后六项都不跑，强制只绕入口、内开关决定做哪项"));
        promoprodRewards.addFields(modelFields);
        jingTanBlessing.addFields(modelFields);
        return modelFields;
    }

    /**
     * 17 unit 保留不拆（游戏中心/冲鸭/玩赚已拆签到/任务，其余一入口一行），
     * 手工列表不走字段标注自动生成；字段标注只表强制语义（✓ 良性开关强制绕、
     * △ 消耗/真钱/绑定面强制不绕、✗ 自动黑名单/外部地址拉取不绕），
     * 删本方法改自动生成前必须先把入口 unit 与内部开关的对应关系重新对齐。
     * 3小时公益、消费金无内开关，入口即同意开关，unit 本身是 △；
     * 其余入口 unit 是 ✓，△ 面在入口内开关上（见 run() 分发），
     * 说明里写清哪一项需先开开关，免得选了没跑被当 bug。
     */
    @Override
    public List<ExecUnit> getExecUnits() {
        List<ExecUnit> units = new ArrayList<>();
        units.add(new ExecUnit("gameCenterP2ESignIn", "赚现金签到", "游戏中心赚现金：每日签到领金币"));
        units.add(new ExecUnit("gameCenterP2ETask", "赚现金任务", "游戏中心赚现金：逛一逛任务报名与领奖"));
        units.add(new ExecUnit("chongyaSignIn", "冲鸭攒话费签到", "冲鸭攒话费小程序：每日签到领充值金"));
        units.add(new ExecUnit("chongyaTask", "冲鸭攒话费任务", "冲鸭攒话费小程序：浏览任务报名与完成"));
        units.add(new ExecUnit("wanzhuanSignIn", "玩赚签到", "玩赚支付宝：每日签到领现金与抽卡"));
        units.add(new ExecUnit("wanzhuanTask", "玩赚任务", "玩赚支付宝：浏览任务报名与完成"));
        units.add(new ExecUnit("sportsPlay", "体育游乐记", "体育游乐记：前进刷城市进度、做任务领体力（自动开城/提现/帮遛需先开各自开关，强制不绕；未开通弹窗轮不代开通）"));
        units.add(new ExecUnit("plantingFlowersPlay", "种花大作战", "种花大作战：签到、做任务、浇水、收花豆（口令助力需先开开关，强制不绕）"));
        units.add(new ExecUnit("expressPlay", "我的快递", "我的快递：福利加任务、包裹游历裹粒橙"));
        units.add(new ExecUnit("huaHuaKaPlay", "花花卡", "花花卡：做任务、翻卡集碎片合卡领奖（翻卡合卡需先开开关，强制不绕）"));
        units.add(new ExecUnit("carGodCardPlay", "车神卡", "车神卡：查可领车主权益并自动领取"));
        units.add(new ExecUnit("yebPlay", "余额宝", "余额宝：体验金签到任务激活、养鱼喂鱼领金泡泡兑换（体验金/养鱼需先开各自开关，强制不绕）"));
        units.add(new ExecUnit("stickerWorldPlay", "贴纸世界", "贴纸世界：领贴纸、积木合成、章节奖励、贴纸升级"));
        units.add(new ExecUnit("threeHoursPlay", "3小时公益", "3小时公益：投票、捐步、益起读、写回复、派对爱能（需先开开关）", ExecUnitType.REQUIRE_SWITCH));
        units.add(new ExecUnit("wsyhPlay", "网商银行", "网商银行：福利日/福利金任务、数币签到任务、过期福利金抽奖（过期福利金抽奖需先开开关，强制不绕）"));
        units.add(new ExecUnit("dailyCashPlay", "天天赚现金", "天天赚现金：每日签到、累计满5元领取（满5元领取需先开开关，强制不绕）"));
        units.add(new ExecUnit("haojiaWuyouPlay", "好家缴费金", "好家缴费金：签到、做任务领缴费金"));
        units.add(new ExecUnit("entityRedPacketPlay", "支付有礼", "支付有礼：四福利+直发奖任务"));
        units.add(new ExecUnit("jingTanBlessingPlay", "鲸探祈福", "鲸探祈福：祈福任务、喂鱼、拜访好友、静心室、藏宝阁、烧香（未开通需手动开通）"));
        units.add(new ExecUnit("consumeGoldPlay", "消费金", "消费金：签到开箱、做任务、投币抽奖（需先开开关）", ExecUnitType.REQUIRE_SWITCH));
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
     * 魔盒统一入口分发（2026-12-18 作用域版）：关着的入口和没勾选的入口根本不登记
     * （旧法关着也记一个跳过、入口没上报再兜底跳过1，体育报了体力收益跑 116 秒
     * 也跳过1，分组跳过数分不清是关的还是没做成）。开着才进 Log.entry，
     * 开始/完成/结果词全由框架从作用域推导，跑了没报计数明说未上报。
     */
    private boolean eligible(String code, boolean on) {
        return on && (!ExecContext.hasSelection() || ExecContext.isExplicitlySelected(code));
    }

    private void entry(String name, String code, boolean on, Runnable body) {
        if (!eligible(code, on)) {
            return;
        }
        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule(name);
        Log.entry(name, code, body);
    }

    /** 入口内的配置项：这一项抛异常只记本层，入口里下一项照跑（旧法签到和任务是两个入口、天然隔离）。 */
    private void item(String name, String code, Runnable body) {
        try {
            Log.configItem(name, code, body);
        } catch (Throwable t) {
            Log.err(TAG, name + " err:", t);
        }
    }

    /**
     * 弹窗轮选了 unit 却没跑（开关没开）：记一行跳过说明，不让它无声消失。
     * 非弹窗轮关着不记（日志规范），本方法只在弹窗轮出声。
     */
    private void skipIfSelected(String name, String code, boolean enabled, String reason) {
        if (popupRound() && unitSelected(code) && !enabled) {
            Log.configItemSkipped(name, code, reason);
        }
    }

    /**
     * catch 里的定论（魔盒各入口共用）：Log.err 会记错误、结果词不会假完成，
     * 但没报任务计数时内部任务数还是空的，这里补上；代际作废单列中断，
     * 不把「本轮提前结束」记成这个任务做失败了（Log.err 对它本来也静音，
     * 不补这一笔，吞掉取消的入口会直接变成未上报）。
     */
    static void reportCatch(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            Log.reportTask(key, false);
        }
    }

    @Override
    public void run() {
        // 每个分发点加选择门控（2026-12-22 执行列表补全）：弹窗轮只跑勾选的
        // 17 unit；✓ 入口开关与良性内部开关强制绕（switchOn 按字段标注判定），
        // △ 内部面（花花翻卡合卡、余额宝体验金/养鱼、网商过期福利金抽奖、
        // 天天赚现金满5元领取、体育开城/提现/帮遛、种花口令助力）只读原始值、
        // 强制不绕；3小时公益、消费金无内开关，入口即同意开关，强制不绕入口；
        // 自动黑名单、外部地址拉取（小游戏表快照）不绕。贴纸合成/升级无内
        // 开关随 unit 跑。非弹窗轮 unitSelected 全真、switchOn 读原始值，
        // 行为与改造前一致（良性内部开关关着、△ 开着时入口照跑，同改造前）。
        // 游戏中心/冲鸭/玩赚：一个入口两个配置项（旧法签到和任务各算一个入口，
        // 入口层汇总不出「游戏中心这轮一共怎样」）
        boolean p2eSign = unitSelected("gameCenterP2ESignIn")
                && switchOn(gameCenterP2EPlay, "gameCenterP2ESignIn")
                && switchOn(gameCenterP2ESignIn, "gameCenterP2ESignIn");
        boolean p2eTask = unitSelected("gameCenterP2ETask")
                && switchOn(gameCenterP2EPlay, "gameCenterP2ETask")
                && switchOn(gameCenterP2ETask, "gameCenterP2ETask");
        skipIfSelected("赚现金签到", "gameCenterP2ESignIn", p2eSign,
                "需先开开关：游戏中心赚现金入口和赚现金签到都要开");
        skipIfSelected("赚现金任务", "gameCenterP2ETask", p2eTask,
                "需先开开关：游戏中心赚现金入口和赚现金任务都要开");
        if (p2eSign || p2eTask) {
            io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("游戏中心");
            Log.entry("游戏中心", "gameCenterP2EPlay", () -> {
                if (p2eSign) {
                    item("赚现金签到", "gameCenterP2ESignIn",
                            () -> p2eCheckAndSignIn(ExecContext.forceBypassesDone("gameCenterP2ESignIn")));
                }
                if (p2eTask) {
                    item("赚现金任务", "gameCenterP2ETask", () -> {
                        // 0.1854⑦：每轮开始时检查小游戏表快照更新（开关开且 URL 非空时每天最多拉一次）；
                        // 外部地址拉取强制不绕，只读原始值
                        MiniGameReporter.maybeAutoUpdateTable(miniGameTableAutoUpdate.isRawOn(), miniGameTableUpdateUrl.getValue());
                        p2eDoViewTasks(ExecContext.forceBypassesDone("gameCenterP2ETask"),
                                switchOn(gameCenterP2EGameBrowse, "gameCenterP2ETask"),
                                switchOn(gameCenterP2EMiniGame, "gameCenterP2ETask"),
                                AutoMagicBoxP2eTaskList.isRawOn(),
                                switchOn(gameCenterP2EMilestone, "gameCenterP2ETask"));
                    });
                }
            });
        }
        boolean cySign = unitSelected("chongyaSignIn")
                && switchOn(chongyaPlay, "chongyaSignIn")
                && switchOn(chongyaSignIn, "chongyaSignIn");
        boolean cyTask = unitSelected("chongyaTask")
                && switchOn(chongyaPlay, "chongyaTask")
                && switchOn(chongyaTask, "chongyaTask");
        skipIfSelected("冲鸭签到", "chongyaSignIn", cySign,
                "需先开开关：冲鸭入口和冲鸭签到都要开");
        skipIfSelected("冲鸭浏览任务", "chongyaTask", cyTask,
                "需先开开关：冲鸭入口和冲鸭浏览任务都要开");
        if (cySign || cyTask) {
            io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("冲鸭");
            Log.entry("冲鸭", "chongyaPlay", () -> {
                if (cySign) {
                    item("冲鸭签到", "chongyaSignIn",
                            () -> ChongYaSign.checkAndSignIn(ExecContext.forceBypassesDone("chongyaSignIn")));
                }
                if (cyTask) {
                    item("冲鸭浏览任务", "chongyaTask",
                            () -> ChongYaTask.doTasks(ExecContext.forceBypassesDone("chongyaTask"),
                                    AutoChongyaTaskList.isRawOn()));
                }
            });
        }
        boolean wzSign = unitSelected("wanzhuanSignIn")
                && switchOn(wanzhuanPlay, "wanzhuanSignIn")
                && switchOn(wanzhuanSignIn, "wanzhuanSignIn");
        boolean wzTask = unitSelected("wanzhuanTask")
                && switchOn(wanzhuanPlay, "wanzhuanTask")
                && switchOn(wanzhuanTask, "wanzhuanTask");
        skipIfSelected("玩赚签到", "wanzhuanSignIn", wzSign,
                "需先开开关：玩赚入口和玩赚签到都要开");
        skipIfSelected("玩赚浏览任务", "wanzhuanTask", wzTask,
                "需先开开关：玩赚入口和玩赚浏览任务都要开");
        if (wzSign || wzTask) {
            io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("玩赚");
            Log.entry("玩赚", "wanzhuanPlay", () -> {
                if (wzSign) {
                    item("玩赚签到", "wanzhuanSignIn",
                            () -> wanzhuanCheckAndSignIn(ExecContext.forceBypassesDone("wanzhuanSignIn")));
                }
                if (wzTask) {
                    item("玩赚浏览任务", "wanzhuanTask",
                            () -> wanzhuanDoTasks(ExecContext.forceBypassesDone("wanzhuanTask"),
                                    AutoWanzhuanTaskList.isRawOn()));
                }
            });
        }
        // 体育：入口总开关强制绕；自动开城（实物奖品）、自动提现（真钱）、
        // 自动帮遛（绑定关系）三个 △ 开关传原始值、强制不绕（帮遛此前照绕，
        // 本次改不绕）。新手自动开通弹窗轮抑制在 SesameSports 内，说明行也在那。
        boolean sports = unitSelected("sportsPlay") && switchOn(sportsPlay, "sportsPlay");
        skipIfSelected("体育乐游记", "sportsPlay", sports, "需先开开关：体育游乐记入口");
        entry("体育乐游记", "sportsPlay", sports,
                () -> new SesameSports(new SesameSports.Config(
                        io.github.aw1y2z.sesame.util.idMap.UserIdMap.getCurrentUid(),
                        ExecContext.isForce(),
                        sportsMaxForwardPerRun.getValue(),
                        sportsAutoOpenCity.isRawOn(),
                        sportsAutoAssist.isRawOn(),
                        sportsAutoWithdraw.isRawOn(), sportsWithdrawMinFen.getValue(),
                        sportsAssistCodes.getValue())).run());
        // 入口总开关只管入口是否跑，F 原有的自动任务开关管具体做不做任务：
        // 两处都是良性开关、强制都绕；口令助力是外部共享，△ 不绕、传原始值
        boolean planting = unitSelected("plantingFlowersPlay")
                && switchOn(plantingFlowersPlay, "plantingFlowersPlay")
                && switchOn(plantingFlowers, "plantingFlowersPlay");
        skipIfSelected("种花大作战", "plantingFlowersPlay", planting,
                "需先开开关：种花大作战入口和自动任务都要开");
        entry("种花大作战", "plantingFlowersPlay", planting,
                () -> item("自动任务", "plantingFlowers",
                        () -> new PlantingFlowers(this, plantingFlowersShareEnable.isRawOn(), plantingFlowersManualToken.getValue(),
                                plantingFlowersManualSecret.getValue(), plantingFlowersAssistListUrl.getValue(),
                                plantingFlowersAssistPushUrl.getValue(), plantingFlowersRecordPushUrl.getValue()).run()));
        // 花花卡：入口与做任务强制绕，翻卡合卡 △ 不绕；两项都关整段不登记
        boolean huaTask = switchOn(huaHuaKaTask, "huaHuaKaPlay");
        boolean huaFlop = huaHuaKaFlop.isRawOn();
        boolean hua = unitSelected("huaHuaKaPlay")
                && switchOn(huaHuaKaPlay, "huaHuaKaPlay") && (huaTask || huaFlop);
        skipIfSelected("花花卡", "huaHuaKaPlay", hua,
                "需先开开关：花花卡入口，做任务/翻卡合卡至少开一个（翻卡合卡强制不绕）");
        entry("花花卡", "huaHuaKaPlay", hua,
                () -> new HuaHuaKa(huaTask, huaFlop).run());
        // 车神卡只有入口总开关、无内开关：日志上用同一开关码包一层配置项登记
        // （作用域键含层级，入口层与配置项层同码不冲突），开关语义不变，
        // 关着整段不登记、不记行
        boolean carGod = unitSelected("carGodCardPlay") && switchOn(carGodCardPlay, "carGodCardPlay");
        skipIfSelected("车神卡", "carGodCardPlay", carGod, "需先开开关：车神卡入口");
        entry("车神卡", "carGodCardPlay", carGod,
                () -> item("领取车主权益", "carGodCardPlay", () -> new CarGodCard().run()));
        // 余额宝：入口强制绕，体验金（激活算收益）/养鱼（金泡泡兑换）△ 不绕，
        // 两个内开关都关时入口不跑、弹窗轮记跳过说明
        boolean yebExp = yebExpGoldPlay.isRawOn();
        boolean yebFish = yebFishPlay.isRawOn();
        boolean yeb = unitSelected("yebPlay")
                && switchOn(yebPlay, "yebPlay") && (yebExp || yebFish);
        skipIfSelected("余额宝", "yebPlay", yeb,
                "需先开开关：余额宝入口，体验金/养鱼至少开一个（强制不绕）");
        entry("余额宝", "yebPlay", yeb,
                () -> {
                    if (yebExp) {
                        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("余额宝体验金");
                        item("余额宝体验金", "yebExpGoldPlay", () -> new YebExpGold().run());
                    }
                    if (yebFish) {
                        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("余额宝养鱼");
                        item("余额宝养鱼", "yebFishPlay", () -> new YebFish().run());
                    }
                });
        // 贴纸世界只有入口总开关、无内开关：合成/升级随 unit 跑，入口强制绕。
        // 日志上用同一开关码包一层配置项登记（作用域键含层级，入口层与
        // 配置项层同码不冲突），关着整段不登记、不记行
        boolean sticker = unitSelected("stickerWorldPlay") && switchOn(stickerWorldPlay, "stickerWorldPlay");
        skipIfSelected("贴纸世界", "stickerWorldPlay", sticker, "需先开开关：贴纸世界入口");
        entry("贴纸世界", "stickerWorldPlay", sticker,
                () -> item("贴纸领取与合成", "stickerWorldPlay", () -> new StickerWorld().run()));
        // 3小时公益只有入口总开关、无内开关，内含捐步/捐赠爱能/捐赠健康能量，
        // 入口即同意开关：unit 是 △，强制不绕入口，只读原始值。
        // 日志上用同一开关码包一层配置项登记，关着整段不登记、不记行
        boolean threeHours = unitSelected("threeHoursPlay") && threeHoursPlay.isRawOn();
        skipIfSelected("3小时公益", "threeHoursPlay", threeHours, "需先开开关：3小时公益入口");
        entry("3小时公益", "threeHoursPlay", threeHours,
                () -> item("3小时公益任务", "threeHoursPlay",
                        () -> new ThreeHours(threeHoursTtsUrl.getValue()).run()));
        // 网商银行：入口与任务强制绕，过期福利金抽奖 △ 不绕
        boolean wsyhTask = switchOn(wsyhTaskPlay, "wsyhPlay");
        boolean wsyhLottery = wsyhLotteryPlay.isRawOn();
        boolean wsyh = unitSelected("wsyhPlay")
                && switchOn(wsyhPlay, "wsyhPlay") && (wsyhTask || wsyhLottery);
        skipIfSelected("网商银行", "wsyhPlay", wsyh,
                "需先开开关：网商银行入口，网商银行任务/过期福利金抽奖至少开一个（抽奖强制不绕）");
        entry("网商银行", "wsyhPlay", wsyh,
                () -> new LoanPromoWeb(wsyhTask, wsyhLottery).run());
        // 天天赚现金：入口与每日签到强制绕，累计满5元领取 △ 不绕。
        // 签到和领取都关着就整段不登记（与余额宝/网商/快递一致）；
        // 两个内开关各是一个配置项，关着不登记不记行；同一实例串行跑，
        // 原链顺序与中止语义（日历查不到领取不查）不变
        boolean dailyCheckIn = switchOn(dailyCashCheckIn, "dailyCashPlay");
        boolean dailyReceive = dailyCashReceiveCash.isRawOn();
        boolean dailyCash = unitSelected("dailyCashPlay")
                && switchOn(dailyCashPlay, "dailyCashPlay") && (dailyCheckIn || dailyReceive);
        skipIfSelected("天天赚现金", "dailyCashPlay", dailyCash,
                "需先开开关：天天赚现金入口，每日签到/累计满5元领取至少开一个（领取强制不绕）");
        entry("天天赚现金", "dailyCashPlay", dailyCash,
                () -> {
                    DailyCash daily = new DailyCash(dailyCheckIn, dailyReceive);
                    if (dailyCheckIn) {
                        item("每日签到", "dailyCashCheckIn", daily::runCheckIn);
                    }
                    if (dailyReceive) {
                        item("累计满5元领取", "dailyCashReceiveCash", daily::runReceive);
                    }
                });
        // 消费金（2026-12-18 用户拍板恢复）：默认关，任一接口 1009 当日整模块
        // 熔断只记一行，解析/间隔/计数都已接好，细节见 ConsumeGold 类注释。
        // 只有入口总开关、无内开关，内含投币抽奖，入口即同意开关：
        // unit 是 △，强制不绕入口，只读原始值。日志上用同一开关码包一层
        // 配置项登记，关着整段不登记、不记行
        boolean consumeGold = unitSelected("consumeGoldPlay") && consumeGoldPlay.isRawOn();
        skipIfSelected("消费金", "consumeGoldPlay", consumeGold, "需先开开关：消费金入口");
        entry("消费金", "consumeGoldPlay", consumeGold,
                () -> item("签到任务与投币", "consumeGoldPlay",
                        () -> new ConsumeGold(consumeGoldIntervalHours.getValue()).run()));
        // 好家缴费金：入口与内开关强制都绕（签到/领奖类）
        boolean haojia = unitSelected("haojiaWuyouPlay")
                && switchOn(haojiaWuyouPlay, "haojiaWuyouPlay")
                && switchOn(haojiaWuyou, "haojiaWuyouPlay");
        skipIfSelected("好家缴费金", "haojiaWuyouPlay", haojia,
                "需先开开关：好家缴费金入口和签到与任务都要开");
        entry("好家缴费金", "haojiaWuyouPlay", haojia,
                () -> item("签到与任务", "haojiaWuyou", HaoJiaTask::run));
        boolean entityRed = unitSelected("entityRedPacketPlay")
                && switchOn(entityRedPacketPlay, "entityRedPacketPlay");
        skipIfSelected("支付有礼", "entityRedPacketPlay", entityRed,
                "需先开开关：支付有礼入口");
        entry("支付有礼", "entityRedPacketPlay", entityRed,
                () -> item("支付有礼", "entityRedPacketPlay", promoprodRewards::run));
        boolean jingTan = unitSelected("jingTanBlessingPlay")
                && switchOn(jingTanBlessing.getEnabledField(), "jingTanBlessingPlay");
        skipIfSelected("鲸探祈福", "jingTanBlessingPlay", jingTan,
                "需先开开关：鲸探祈福入口");
        entry("鲸探祈福", "jingTanBlessingPlay", jingTan, () -> {
            jingTanBlessing.resetRound();
            String[][] sections = {
                    {"祈福任务", "jingTanBlessingTask"}, {"放生池", "jingTanBlessingPond"},
                    {"去拜访好友", "jingTanBlessingVisitFriend"}, {"静心室", "jingTanBlessingMeditation"},
                    {"藏宝阁", "jingTanBlessingTreasure"}, {"中堂", "jingTanBlessingIncense"}};
            for (String[] sec : sections) {
                if (switchOn(jingTanBlessing.getSectionField(sec[1]), "jingTanBlessingPlay")) {
                    item(sec[0], sec[1], () -> Log.reportTask(sec[1],
                            jingTanBlessing.runSection(sec[1])));
                }
            }
        });
        // 我的快递：入口、福利加、裹粒橙都是良性开关、强制都绕
        boolean expressFuLiJia = switchOn(KuaiDiFuLiJia, "expressPlay");
        boolean expressParcel = switchOn(parcelJourney, "expressPlay");
        boolean express = unitSelected("expressPlay")
                && switchOn(expressPlay, "expressPlay") && (expressFuLiJia || expressParcel);
        skipIfSelected("我的快递", "expressPlay", express,
                "需先开开关：我的快递入口，福利加/包裹游历裹粒橙至少开一个");
        entry("我的快递", "expressPlay", express,
                () -> {
                    if (expressFuLiJia) {
                        item("福利加", "KuaiDiFuLiJia", () -> new ExpressFuLiJia().run());
                    }
                    if (expressParcel) {
                        item("包裹游历裹粒橙", "parcelJourney", () -> new ParcelJourney().run());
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
            MagicBoxLog.task("赚现金签到", Log.Bucket.SKIPPED, "今日已签到");
            return;
        }
        try {
            JSONObject homeJo = new JSONObject(MagicBoxRpcCall.p2eQueryHomePage());
            if (!MagicBoxLog.success(homeJo)) {
                MagicBoxLog.fail("赚现金签到", "赚现金签到", "赚现金签到 · 查首页",
                        "p2eQueryHomePage", homeJo, "本轮不签到，下轮再查", false, "");
                return;
            }
            JSONObject homeData = homeJo.optJSONObject("data");
            JSONObject signUpModule = homeData == null ? null : homeData.optJSONObject("signUpModuleVO");
            if (signUpModule == null) {
                MagicBoxLog.failRaw("赚现金签到", "赚现金签到", "赚现金签到 · 查首页",
                        "p2eQueryHomePage", "MISSING_SIGNUP_MODULE", "首页响应缺签到模块",
                        homeJo.toString(), "本轮不签到，下轮再查", false, "");
                return;
            }
            JSONObject todayRecord = findTodaySignUpRecord(signUpModule);
            if (todayRecord == null) {
                MagicBoxLog.failRaw("赚现金签到", "赚现金签到", "赚现金签到 · 查首页",
                        "p2eQueryHomePage", "MISSING_TODAY_RECORD", "首页响应缺今日签到记录",
                        homeJo.toString(), "本轮不签到，下轮再查", false, "");
                return;
            }
            if (!"INIT".equals(todayRecord.optString("signUpStatus", ""))) {
                //今日已签，后续轮次不再重查
                Status.flagToday("gameCenterP2eSignIn");
                MagicBoxP2eStats.markSignIn(todayRecord.optString("todayGoldCoinAmount", ""));
                MagicBoxLog.task("赚现金签到", Log.Bucket.SKIPPED, "今日已签到");
                return;
            }
            String todayCoin = todayRecord.optString("todayGoldCoinAmount", "").trim();

            String signInResp = MagicBoxRpcCall.p2eSignIn(
                    signUpModule.optString("date", ""),
                    signUpModule.optInt("index", 0),
                    signUpModule.optString("signSequenceId", ""));
            if (signInResp == null || signInResp.isEmpty()) {
                MagicBoxLog.failRaw("赚现金签到", "赚现金签到", "赚现金签到 · 提交签到",
                        "p2eSignIn", "EMPTY_RESPONSE", "签到接口无返回",
                        "", "本轮不确认，下轮再查", false, "");
                return;
            }
            JSONObject signInJo = new JSONObject(signInResp);
            if (!MagicBoxLog.success(signInJo)) {
                MagicBoxLog.fail("赚现金签到", "赚现金签到", "赚现金签到 · 提交签到",
                        "p2eSignIn", signInJo, "本轮不确认，下轮再查", false, "");
                return;
            }

            //复核：今日记录翻转为 SIGNED 才计成功，奖励金额取今日记录里的 todayGoldCoinAmount
            JSONObject afterJo = new JSONObject(MagicBoxRpcCall.p2eQueryHomePage());
            if (!MagicBoxLog.success(afterJo)) {
                MagicBoxLog.runtime("赚现金签到复核查询失败：" + MagicBoxLog.messageOf(afterJo));
                MagicBoxLog.sample("赚现金签到复核", afterJo.toString());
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
                MagicBoxLog.task("赚现金签到", Log.Bucket.SUCCESS,
                        "获得[" + (todayCoin.isEmpty() ? "?" : todayCoin) + "金币]");
                try { if (!todayCoin.isEmpty()) Log.addReward("金币", Long.parseLong(todayCoin.trim())); } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
                MagicBoxP2eStats.markSignIn(todayCoin);
                Status.flagToday("gameCenterP2eSignIn");
            }
            else {
                Log.taskPending("赚现金签到", "未确认，今日记录["
                        + (afterToday == null ? "无" : afterToday.optString("signUpStatus", "")) + "]");
            }
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("赚现金签到", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "p2eCheckAndSignIn err:", t);
            reportCatch("赚现金签到", t);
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
                // 列表没拉回来/解析不了是查询失败，不是跳过（无模块时取法给的是空列表）
                MagicBoxLog.failRaw("赚现金任务列表", "赚现金任务列表", "赚现金任务 · 拉列表",
                        "p2eQueryTaskList", listResp == null || listResp.isEmpty()
                                ? "EMPTY_RESPONSE" : "PARSE_FAILED",
                        listResp == null || listResp.isEmpty() ? "任务列表无返回" : "任务列表解析失败",
                        listResp, "本轮不做任务，下轮再拉", false, "");
                return;
            }
            int reported = 0;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskId = task.optString("taskId", "").trim();
                if (taskId.isEmpty()) {
                    continue;
                }
                reported++;
                String title = task.optString("title", taskId);
                String status = task.optString("taskStatus", "");
                //listField 已在 MessageUtil 登记（MagicBoxP2eTaskList）：policy 的自动黑名单记账生效
                TaskAttemptPolicy.Site site = TaskAttemptPolicy.site("MagicBoxP2eTaskList", "赚现金任务",
                        p2eTaskType(task), null, MagicBox::probeP2eTask);
                if ("COMPLETED".equals(status)) {
                    TaskAttemptPolicy.handle(P2E_KEY_PREFIX + taskId, title,
                            () -> p2eReceiveTask(task), null, MagicBoxLog::result, site);
                }
                else if ("UN_SIGNUP".equals(status) || "SIGNUP_COMPLETED".equals(status)) {
                    if (isP2eBlackListed(title)) {
                        //黑名单只挡「做」不挡「领」：专项只汇总计数，名单进运行
                        MagicBoxLog.runtime("逛一逛[" + title + "] 跳过：黑名单");
                        Log.reportTask(P2E_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                        continue;
                    }
                    if ("SWITCH_APP_TASK".equals(task.optString("actionType", ""))) {
                        //跳外部 App 完成（如去快手）：回传接口管不到，当日跳过、次日再看
                        MagicBoxLog.runtime("逛一逛[" + title + "] 跳过：需跳外部App");
                        Log.reportTask(P2E_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                        continue;
                    }
                    if (!"VIEW_TASK".equals(task.optString("actionType", "")) && isTransactionTitle(title)) {
                        //policy 的交易识别只认 taskType 里的拼音关键词，中文标题在这里兜一层：永不报名。
                        //浏览类（VIEW_TASK）豁免：标题含「支付/消费」字样的浏览任务（如逛一逛支付有礼）不是交易任务
                        MagicBoxLog.runtime("逛一逛[" + title + "] 跳过：交易/履约类，不报名");
                        Log.reportTask(P2E_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                        continue;
                    }
                    TaskAttemptPolicy.Outcome outcome = TaskAttemptPolicy.handle(P2E_KEY_PREFIX + taskId, title,
                            null, () -> p2eAttemptPlatformTask(task, status), MagicBoxLog::result, site);
                    if (outcome == TaskAttemptPolicy.Outcome.DONE) {
                        //同轮领取：policy 的 handle 一次只走「领奖」或「尝试」一条路（由调用方按列表
                        //状态二选一），尝试成功后立即补一次领奖调用；否则要等下一轮列表快照
                        //变成 COMPLETED 才领，奖励总慢一轮
                        TaskAttemptPolicy.handle(P2E_KEY_PREFIX + taskId, title,
                                () -> p2eReceiveTask(task), null, MagicBoxLog::result, site);
                    }
                }
                else {
                    //其余状态（已领奖残留等）本轮不处理：计数里记跳过，名单进运行
                    MagicBoxLog.runtime("逛一逛[" + title + "] 跳过：状态 " + status + " 本轮不处理");
                    Log.reportTask(P2E_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                }
            }
            if (milestoneEnabled) {
                reported += p2eClaimMileStones(listResp);
            }
            reported += p2eDoGameTasks(listResp, gameBrowseEnabled, miniGameEnabled);
            if (reported == 0) {
                // 平台、游戏两份列表都空，里程碑也没可领的
                MagicBoxLog.task("赚现金任务（本轮列表为空）", "赚现金任务",
                        Log.Bucket.SKIPPED, "本轮列表为空");
            }
            p2eSyncStatsFromServer();
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("赚现金任务", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "p2eDoViewTasks err:", t);
            reportCatch("赚现金任务", t);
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
                if (!MagicBoxLog.success(jo)) {
                    MagicBoxLog.runtime("金币流水同步失败：" + MagicBoxLog.messageOf(jo)
                            + "，保留本地累计");
                    MagicBoxLog.sample("金币流水同步", resp);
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
    public static int p2eDoGameTasks(String listResp, boolean gameBrowseEnabled, boolean miniGameEnabled) {
        try {
            JSONArray gameList = p2eGameTaskList(listResp);
            if (gameList == null) {
                return 0;
            }
            int reported = 0;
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
                // 子开关关着的游戏任务不登记不计数（关着不记）；可领的照常领，不受子开关挡
                boolean browseTask = "GAME_BROWSE".equals(task.optString("actionType", ""));
                boolean miniTask = ("GAME_TRAN_TASK".equals(task.optString("taskType", ""))
                        || "BONUS".equals(task.optString("taskType", "")))
                        && "NORMAL".equals(task.optString("actionType", ""));
                if (!"COMPLETED".equals(status)
                        && ((browseTask && !gameBrowseEnabled) || (miniTask && !miniGameEnabled))) {
                    continue;
                }
                reported++;
                TaskAttemptPolicy.Site site = TaskAttemptPolicy.site("MagicBoxP2eTaskList", "赚现金游戏任务",
                        p2eTaskType(task), null, MagicBox::probeP2eGameTask);
                if ("COMPLETED".equals(status)) {
                    TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                            () -> p2eReceiveTask(task, "玩一玩"), null, MagicBoxLog::result, site);
                }
                else if (gameBrowseEnabled && !isP2eBlackListed(title)
                        && ("SIGNUP_COMPLETED".equals(status) || "UN_SIGNUP".equals(status))
                        && "GAME_BROWSE".equals(task.optString("actionType", ""))) {
                    TaskAttemptPolicy.Outcome outcome = TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                            null, () -> p2eAttemptGameBrowseTask(task, gameModuleId, status), MagicBoxLog::result, site);
                    if (outcome == TaskAttemptPolicy.Outcome.DONE) {
                        //同轮领取（同平台任务）
                        TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                                () -> p2eReceiveTask(task, "玩一玩"), null, MagicBoxLog::result, site);
                    }
                }
                else if (miniGameEnabled && !isP2eBlackListed(title)
                        && ("IN_COMPLETE".equals(status) || "SIGNUP_COMPLETED".equals(status) || "UN_SIGNUP".equals(status))
                        && ("GAME_TRAN_TASK".equals(task.optString("taskType", "")) || "BONUS".equals(task.optString("taskType", "")))
                        && "NORMAL".equals(task.optString("actionType", ""))) {
                    // 0.1853：真实游戏进度任务（过关/订单/推图）走共享上报器向厂商报进度
                    TaskAttemptPolicy.Outcome outcome = TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                            null, () -> p2eAttemptMiniGameTask(task), MagicBoxLog::result, site);
                    if (outcome == TaskAttemptPolicy.Outcome.DONE) {
                        //同轮领取（同平台任务/游戏时长任务）
                        TaskAttemptPolicy.handle(P2E_GAME_KEY_PREFIX + taskId, title,
                                () -> p2eReceiveTask(task, "玩一玩"), null, MagicBoxLog::result, site);
                    }
                }
                else {
                    //其余游戏任务本轮不做（黑名单/状态不对）：计数记跳过，名单进运行
                    MagicBoxLog.runtime("玩一玩[" + title + "] 跳过："
                            + (isP2eBlackListed(title) ? "黑名单" : "状态 " + status + " 本轮不处理"));
                    Log.reportTask(P2E_GAME_KEY_PREFIX + taskId, Log.Bucket.SKIPPED);
                }
            }
            return reported;
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("赚现金游戏任务", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "p2eDoGameTasks err:", t);
            reportCatch("赚现金游戏任务", t);
            return 1;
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
                MagicBoxLog.runtime("玩一玩[" + title + "] 未报名且报名接口未知，今日不再试");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            String gameId = task.optString("gameId", "");
            if (gameId.isEmpty() || gameModuleId == null || gameModuleId.isEmpty()) {
                MagicBoxLog.runtime("玩一玩[" + title + "] 缺 gameId/gameModuleId，今日不再试");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            String consultResp = MagicBoxRpcCall.p2eFloatingBallConsult(gameId, gameModuleId);
            if (consultResp == null || consultResp.isEmpty()) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 悬浮球登记", "p2eFloatingBallConsult",
                        "EMPTY_RESPONSE", "悬浮球登记无返回", "", "稍后重试", false, "任务=" + title, "", "");
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject jo = new JSONObject(consultResp);
            if (!MagicBoxLog.success(jo)) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 悬浮球登记", "p2eFloatingBallConsult",
                        jo, "今日不再试", false, "任务=" + title);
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
                MagicBoxLog.runtime("玩一玩[" + title + "] 缺 appId，无法上报时长，今日不再试");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            //实验三：真实链条是 登记→enterGame→时长上报；实验二缺了 enterGame 一步，
            //服务器收了时长却没记账——这里照真实样本补发进入游戏动作，再等待、再报时长
            String enterResp = MagicBoxRpcCall.p2eSubmitEnterGame(gameAppId);
            if (enterResp == null || enterResp.isEmpty()) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 进入游戏", "p2eSubmitEnterGame",
                        "EMPTY_RESPONSE", "进入游戏动作无返回", "", "稍后重试", false, "任务=" + title, "", "");
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject enterJo = new JSONObject(enterResp);
            if (!MagicBoxLog.success(enterJo)) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 进入游戏", "p2eSubmitEnterGame",
                        enterJo, "今日不再试", false, "任务=" + title);
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            MagicBoxLog.runtime("玩一玩[" + title + "] 已发送进入游戏，等待" + waitSeconds + "秒");
            TimeUtil.sleep((waitSeconds + 1) * 1000L);
            //实验二：登记+等待已被证实不够——服务器认的是游戏引擎的时长上报，
            //这里代发一条 submitUserPlayDurationAction（参数与引擎实发一致，拆包实证），再由探针复核
            String reportResp = MagicBoxRpcCall.p2eSubmitPlayDuration(
                    chInfoOf(task.optString("jumpLink", "")), waitSeconds, gameAppId);
            if (reportResp == null || reportResp.isEmpty()) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 时长上报", "p2eSubmitPlayDuration",
                        "EMPTY_RESPONSE", "时长上报无返回", "", "稍后重试", false,
                        "任务=" + title + "；时长秒=" + waitSeconds, "", "");
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject reportJo = new JSONObject(reportResp);
            if (!MagicBoxLog.success(reportJo)) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 时长上报", "p2eSubmitPlayDuration",
                        reportJo, "今日不再试", false, "任务=" + title + "；时长秒=" + waitSeconds);
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            MagicBoxLog.runtime("玩一玩[" + title + "] 已上报游玩时长" + waitSeconds + "秒");
            //实验四：探针实证真实完成动作是框架组件发的 gameP2eFloatingBallComplete——
            //登记、进游戏、时长都只是前置，记账靠这一步回传
            String completeResp = MagicBoxRpcCall.p2eFloatingBallComplete(gameId, gameModuleId, ballType);
            if (completeResp == null || completeResp.isEmpty()) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 悬浮球完成回传", "p2eFloatingBallComplete",
                        "EMPTY_RESPONSE", "悬浮球完成回传无返回", "", "稍后重试", false, "任务=" + title, "", "");
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject completeJo = new JSONObject(completeResp);
            if (!MagicBoxLog.success(completeJo)) {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 悬浮球完成回传", "p2eFloatingBallComplete",
                        completeJo, "今日不再试", false, "任务=" + title);
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            MagicBoxLog.runtime("玩一玩[" + title + "] 已回传悬浮球完成，待列表复核");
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
                MagicBoxLog.runtime("玩一玩[" + title + "] 缺 appId/gameActionDesc，无法上报进度，今日不再试");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            if (task.optString("taskToken", "").trim().isEmpty()) {
                MagicBoxLog.runtime("玩一玩[" + title + "] 无 taskToken，今日不再试");
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            if (!io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter.supports(appId)) {
                MagicBoxLog.result("玩一玩[" + title + "] 跳过：无已知厂商上报通道");
                return TaskAttemptPolicy.Outcome.NO_CHANNEL;
            }
            io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter.Result result =
                    io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter.reportMiniGame(
                            appId, actionDesc, title, null, "MagicBoxP2eTaskList");
            if (result.ok) {
                MagicBoxLog.runtime("玩一玩[" + title + "] 厂商进度已上报 " + result.done + "/" + result.need + "，待列表复核");
                return TaskAttemptPolicy.Outcome.DONE;
            }
            if (result.unsupported) {
                MagicBoxLog.result("玩一玩[" + title + "] 跳过：" + result.reason);
            } else {
                MagicBoxLog.diagnose("玩一玩[" + title + "] · 厂商上报", "MiniGameReporter.reportMiniGame",
                        "VENDOR_REPORT_FAILED", result.reason, "", "稍后重试", false,
                        "任务=" + title, "厂商确认进度上报", result.reason);
            }
            return result.unsupported ? TaskAttemptPolicy.Outcome.NO_CHANNEL : TaskAttemptPolicy.Outcome.RETRY;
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
            MagicBoxLog.runtime("逛一逛[" + title + "] 无 taskToken，今日不再试");
            return TaskAttemptPolicy.Outcome.UNABLE;
        }
        try {
            if ("UN_SIGNUP".equals(statusAtList) && task.optBoolean("needSignUp", false)) {
                String resp = MagicBoxRpcCall.p2ePlatformTaskSignUp(taskId, taskToken);
                if (resp == null || resp.isEmpty()) {
                    MagicBoxLog.diagnose("逛一逛[" + title + "] · 报名", "p2ePlatformTaskSignUp",
                            "EMPTY_RESPONSE", "报名无返回", "", "稍后重试", false, "任务=" + title, "", "");
                    return TaskAttemptPolicy.Outcome.RETRY;
                }
                JSONObject signJo = new JSONObject(resp);
                if (!MagicBoxLog.success(signJo)) {
                    MagicBoxLog.diagnose("逛一逛[" + title + "] · 报名", "p2ePlatformTaskSignUp",
                            signJo, "稍后重试", false, "任务=" + title);
                    return TaskAttemptPolicy.Outcome.RETRY;
                }
                MagicBoxLog.runtime("逛一逛[" + title + "] 已报名");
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
                MagicBoxLog.diagnose("逛一逛[" + title + "] · 回传完成", "p2ePlatformTaskComplete",
                        "EMPTY_RESPONSE", "回传完成无返回", "", "稍后重试", false, "任务=" + title, "", "");
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject completeJo = new JSONObject(completeResp);
            if (!MagicBoxLog.success(completeJo)) {
                MagicBoxLog.diagnose("逛一逛[" + title + "] · 回传完成", "p2ePlatformTaskComplete",
                        completeJo, "今日不再试", false, "任务=" + title);
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            MagicBoxLog.runtime("逛一逛[" + title + "] 已回传完成，待列表复核");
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
                MagicBoxLog.runtime("赚现金任务列表样本已存档（" + resp.length() + "字节）");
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
    private static int p2eClaimMileStones(String listResp) {
        if (listResp == null || listResp.isEmpty()) {
            return 0;
        }
        int reported = 0;
        try {
            JSONObject data = new JSONObject(listResp).optJSONObject("data");
            JSONObject vo = data == null ? null : data.optJSONObject("taskMileStoneRewardVO");
            JSONArray list = vo == null ? null : vo.optJSONArray("taskMileStoneList");
            if (list == null) {
                return 0;
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject ms = list.optJSONObject(i);
                if (ms == null || !"COMPLETED".equals(ms.optString("status", ""))) {
                    continue;
                }
                String id = ms.optString("taskMileStoneId", "").trim();
                String outBizNo = ms.optString("outBizNo", "").trim();
                String sign = ms.optString("sign", "").trim();
                reported++;
                if (id.isEmpty() || outBizNo.isEmpty() || sign.isEmpty()) {
                    // 可领却缺领取参数：是数据异常，不是没得领
                    MagicBoxLog.failRaw("里程碑::" + (id.isEmpty() ? "缺参数" : id),
                            "累计任务奖励", "累计任务奖励 · 查领取参数", "p2eQueryTaskList",
                            "MISSING_CLAIM_PARAMS", "可领里程碑缺领取参数", ms.toString(),
                            "本轮不领，下轮再看", false, "里程碑=" + id);
                    continue;
                }
                int num = ms.optInt("mileStoneNum", 0);
                int coins = ms.optInt("goldCoinAmount", 0);
                String resp = MagicBoxRpcCall.p2eReceiveTaskMileStoneReward(id, outBizNo, sign);
                if (resp == null || resp.isEmpty()) {
                    MagicBoxLog.failRaw("里程碑::" + id, "累计任务奖励[满" + num + "次]",
                            "累计任务奖励[满" + num + "次] · 领取", "p2eReceiveTaskMileStoneReward",
                            "EMPTY_RESPONSE", "领取无返回", "", "本轮不确认，下轮再看",
                            false, "满次数=" + num);
                    continue;
                }
                JSONObject jo = new JSONObject(resp);
                if (!MagicBoxLog.success(jo)) {
                    MagicBoxLog.fail("里程碑::" + id, "累计任务奖励[满" + num + "次]",
                            "累计任务奖励[满" + num + "次] · 领取", "p2eReceiveTaskMileStoneReward",
                            jo, "本轮不确认，下轮再看", false, "满次数=" + num);
                    continue;
                }
                JSONObject rdata = jo.optJSONObject("data");
                if (rdata != null && rdata.optBoolean("receiveSuccess", false)) {
                    MagicBoxLog.task("里程碑::" + id, "累计任务奖励[满" + num + "次]",
                            Log.Bucket.SUCCESS, "获得[" + coins + "金币]");
                    Log.addReward("金币", coins);
                    MagicBoxP2eStats.addReceive("累计任务奖励", coins);
                    NotificationUtil.notifyReward("游戏中心累计任务奖励：满" + num + "次，获得" + coins + "金币", "2021003125685383");
                }
                else {
                    MagicBoxLog.sample("累计任务奖励[满" + num + "次]领取", resp);
                    MagicBoxLog.task("里程碑::" + id, "累计任务奖励[满" + num + "次]",
                            Log.Bucket.PENDING, "领取未确认，下轮再看");
                }
            }
            return reported;
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("累计任务奖励", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "p2eClaimMileStones err:", t);
            reportCatch("累计任务奖励", t);
            return reported + 1;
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
                MagicBoxLog.diagnose(kind + "[" + title + "] · 领奖", "p2eGameTaskReceive",
                        "EMPTY_RESPONSE", "领奖无返回", "", "交列表复核确认是否已领",
                        false, "任务=" + title, "", "");
                return false;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MagicBoxLog.success(jo)) {
                MagicBoxLog.diagnose(kind + "[" + title + "] · 领奖", "p2eGameTaskReceive",
                        jo, "交列表复核确认是否已领", false, "任务=" + title);
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            if (data != null && data.optBoolean("receiveSuccess", false)) {
                MagicBoxLog.result(kind + "[" + title + "] 完成：获得[" + data.optInt("coinAmount", 0) + "金币]");
                MagicBoxP2eStats.addReceive(kind, data.optInt("coinAmount", 0));
                // 任务本身由 handle 定论，这里只报服务端确认的金币
                Log.addReward("金币", data.optInt("coinAmount", 0));
                return true;
            }
            MagicBoxLog.sample(kind + "[" + title + "]领奖", resp);
            MagicBoxLog.runtime(kind + "[" + title + "] 领取未确认，交列表复核");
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
            MagicBoxLog.task("玩赚签到", Log.Bucket.SKIPPED, "今日已签到");
            return;
        }
        try {
            String resp = WanZhuanRpcCall.signStatusQuery();
            if (resp == null || resp.isEmpty()) {
                MagicBoxLog.failRaw("玩赚签到", "玩赚签到", "玩赚签到 · 查签到状态",
                        "signStatusQuery", "EMPTY_RESPONSE", "查签到状态无返回",
                        "", "本轮不签到，下轮再查", false, "activityId=SIGN_TASK_CENTER");
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MagicBoxLog.success(jo)) {
                MagicBoxLog.fail("玩赚签到", "玩赚签到", "玩赚签到 · 查签到状态",
                        "signStatusQuery", jo, "本轮不签到，下轮再查", false,
                        "activityId=SIGN_TASK_CENTER");
                return;
            }
            JSONObject signInfo = jo.optJSONObject("signInfo");
            if (signInfo == null) {
                MagicBoxLog.failRaw("玩赚签到", "玩赚签到", "玩赚签到 · 查签到状态",
                        "signStatusQuery", "MISSING_SIGN_INFO", "查签到状态响应缺 signInfo",
                        resp, "本轮不签到，下轮再查", false, "activityId=SIGN_TASK_CENTER");
                return;
            }
            if (wanzhuanSignedToday(signInfo)) {
                Status.flagToday("wanzhuanSignIn");
                MagicBoxLog.task("玩赚签到", Log.Bucket.SKIPPED, "今日已签到");
                wanzhuanDrawCard();
                return;
            }
            // 被拒停试标记永不绕：强制执行也照读，次日再试（验证码风控不硬撞）
            if (Status.hasFlagToday("wanzhuanSignInBlocked")) {
                MagicBoxLog.task("玩赚签到", Log.Bucket.SKIPPED,
                        "今日签到已被拒，可能需要验证码，今日跳过");
                return;
            }
            String signResp = WanZhuanRpcCall.doSign();
            if (signResp == null || signResp.isEmpty()) {
                MagicBoxLog.failRaw("玩赚签到", "玩赚签到", "玩赚签到 · 提交签到",
                        "doSign", "EMPTY_RESPONSE", "签到接口无返回",
                        "", "本轮不确认，下轮再查", false, "activityId=SIGN_TASK_CENTER");
                return;
            }
            JSONObject signJo = new JSONObject(signResp);
            if (!MagicBoxLog.success(signJo)) {
                Status.flagToday("wanzhuanSignInBlocked");
                // 裸调被拒多半是验证码风控、今日不再试，属预期业务失败：不进异常，
                // 专项失败行由框架诊断出（fail 预期分支只报计数，避免双行）
                String reason = MagicBoxLog.messageOf(signJo);
                MagicBoxLog.failRaw("玩赚签到", "玩赚签到", "玩赚签到 · 提交签到",
                        "doSign", MagicBoxLog.codeOf(signJo),
                        "签到被拒绝，可能需要验证码，今日跳过"
                                + (reason.isEmpty() ? "" : "（" + reason + "）"),
                        signResp, "今日不再试，次日再试", true,
                        "activityId=SIGN_TASK_CENTER");
                return;
            }
            // 复核：重拉状态，今日项翻转为 SIGNED 才计成功
            boolean signed = false;
            String verifyResp = WanZhuanRpcCall.signStatusQuery();
            if (verifyResp == null || verifyResp.isEmpty()) {
                MagicBoxLog.runtime("玩赚签到复核无返回，入账待下轮复核");
            } else {
                JSONObject verifyJo = new JSONObject(verifyResp);
                if (!MagicBoxLog.success(verifyJo)) {
                    MagicBoxLog.runtime("玩赚签到复核查询失败："
                            + MagicBoxLog.messageOf(verifyJo));
                    MagicBoxLog.sample("玩赚签到复核", verifyResp);
                }
                JSONObject verifyInfo = verifyJo.optJSONObject("signInfo");
                signed = verifyInfo != null && wanzhuanSignedToday(verifyInfo);
            }
            if (!signed) {
                Log.taskPending("玩赚签到", "已提交，签到状态待下轮复核");
                return;
            }
            Status.flagToday("wanzhuanSignIn");
            String amount = signJo.optString("signAmount", "").trim();
            String unit = signJo.optString("signAmountUnit", "").trim();
            if (wanzhuanCountSignReward(amount, unit)) {
                // 服务端已复核 SIGNED 且金额/单位明确：报获得并计收益
                MagicBoxLog.task("玩赚签到", Log.Bucket.SUCCESS,
                        "获得[" + amount + unit + "]");
            } else {
                // 签到已确认，但金额读不到/为零/格式不可计：不报获得、不计收益，
                // 原始回包走调试样本留档供核对字段
                MagicBoxLog.task("玩赚签到", Log.Bucket.SUCCESS,
                        "签到成功（奖励金额未确认，不计收益）");
                MagicBoxLog.sample("玩赚签到奖励未确认", signResp);
            }
            wanzhuanDrawCard();
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("玩赚签到", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "wanzhuanCheckAndSignIn err:", t);
            reportCatch("玩赚签到", t);
        }
    }

    /**
     * 签到奖励计收益：金额与单位都由服务端下发才计。元换算到分（现金分口径与
     * 体育一致）、分须为正整数、其他单位须为正整数才按该单位计；金额为空/为零/
     * 非数值/小数位不可计（如不足 1 分）一律不计，返回 false 交调用方如实记。
     */
    private static boolean wanzhuanCountSignReward(String amount, String unit) {
        if (amount.isEmpty() || unit.isEmpty()) {
            return false;
        }
        double value;
        try {
            value = Double.parseDouble(amount);
        } catch (NumberFormatException e) {
            return false;
        }
        if (!(value > 0) || Double.isInfinite(value) || value > 1e12) {
            return false;
        }
        if ("元".equals(unit)) {
            long fen = Math.round(value * 100);
            if (fen <= 0 || Math.abs(value * 100 - fen) > 1e-6) {
                return false;
            }
            Log.addReward("现金分", fen);
            return true;
        }
        if (value != Math.floor(value)) {
            return false;
        }
        Log.addReward("分".equals(unit) ? "现金分" : unit, (long) value);
        return true;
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
        // 已抽卡标记：✓玩赚签到强制选中时绕过、照查服务端（status 兜底）
        if (Status.hasFlagToday("wanzhuanDrawCard")
                && !ExecContext.forceBypassesDone("wanzhuanSignIn")) {
            MagicBoxLog.task("签到抽卡", Log.Bucket.SKIPPED, "今日已抽卡");
            return;
        }
        try {
            String resp = WanZhuanRpcCall.drawCard();
            if (resp == null || resp.isEmpty()) {
                MagicBoxLog.failRaw("签到抽卡", "签到抽卡", "玩赚签到抽卡 · 抽卡",
                        "drawCard", "EMPTY_RESPONSE", "抽卡接口无返回",
                        "", "本轮不确认，下轮再试", false, "activityId=SIGN_TASK_CENTER");
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MagicBoxLog.success(jo)) {
                MagicBoxLog.fail("签到抽卡", "签到抽卡", "玩赚签到抽卡 · 抽卡",
                        "drawCard", jo, "本轮不确认，下轮再试", false,
                        "activityId=SIGN_TASK_CENTER");
                return;
            }
            Status.flagToday("wanzhuanDrawCard");
            JSONObject prize = jo.optJSONObject("prizeInfo");
            String desc = prize == null ? "" : prize.optString("benefitDesc", "").trim();
            if (!desc.isEmpty()) {
                // 奖品文案由服务端确认（如「+1元话费券」）：报获得，按奖品名计 1 件，
                // 不把券面额冒充现金分
                MagicBoxLog.task("签到抽卡", Log.Bucket.SUCCESS, "获得[" + desc + "]");
                Log.addReward(desc.replaceFirst("^\\+", ""), 1);
            } else {
                // 抽卡已由服务端确认，但奖品文案读不到：不报获得、不计收益，样本留档
                MagicBoxLog.task("签到抽卡", Log.Bucket.SUCCESS,
                        "抽卡成功（奖品未确认，不计收益）");
                MagicBoxLog.sample("玩赚签到抽卡奖品未确认", resp);
            }
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("签到抽卡", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "wanzhuanDrawCard err:", t);
            reportCatch("签到抽卡", t);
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
                MagicBoxLog.failRaw("玩赚任务列表", "玩赚任务列表", "玩赚任务 · 拉列表",
                        "queryTaskList", "EMPTY_RESPONSE", "任务列表无返回",
                        "", "本轮不做任务，下轮再拉", false, "activityId=SIGN_TASK_CENTER");
                return;
            }
            JSONObject jo = new JSONObject(listResp);
            if (!MagicBoxLog.success(jo)) {
                MagicBoxLog.fail("玩赚任务列表", "玩赚任务列表", "玩赚任务 · 拉列表",
                        "queryTaskList", jo, "本轮不做任务，下轮再拉", false,
                        "activityId=SIGN_TASK_CENTER");
                return;
            }
            syncWanzhuanTaskListMap(listResp, autoBlackList);
            JSONArray tasks = wanzhuanTaskArray(jo);
            if (tasks == null) {
                MagicBoxLog.failRaw("玩赚任务列表", "玩赚任务列表", "玩赚任务 · 拉列表",
                        "queryTaskList", "MISSING_TASK_LIST", "任务列表响应缺 taskList",
                        listResp, "本轮不做任务，下轮再拉", false,
                        "activityId=SIGN_TASK_CENTER");
                return;
            }
            int skippedReal = 0;
            int reported = 0;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskCode = task.optString("taskCode", "").trim();
                if (taskCode.isEmpty()) {
                    continue;
                }
                reported++;
                if (!"VIEW_TASK".equals(task.optString("taskType", ""))) {
                    // 真实行为类逐条只计数，专项出一条汇总（见轮末），名单不逐条刷
                    skippedReal++;
                    Log.reportTask(WANZHUAN_KEY_PREFIX + taskCode, Log.Bucket.SKIPPED);
                    continue;
                }
                String title = task.optString("taskName", taskCode);
                if (isWanzhuanBlackListed(title)) {
                    MagicBoxLog.runtime("逛一逛[" + title + "] 跳过：黑名单");
                    Log.reportTask(WANZHUAN_KEY_PREFIX + taskCode, Log.Bucket.SKIPPED);
                    continue;
                }
                JSONObject attemptTask = task;
                TaskAttemptPolicy.handle(WANZHUAN_KEY_PREFIX + taskCode, title,
                        null, () -> wanzhuanAttemptTask(attemptTask), MagicBoxLog::result,
                        TaskAttemptPolicy.site("WanzhuanTaskList", "玩赚任务",
                                task.optString("taskType", ""), null, MagicBox::probeWanzhuanTask));
            }
            if (reported == 0) {
                MagicBoxLog.task("玩赚任务（本轮列表为空）", "玩赚任务",
                        Log.Bucket.SKIPPED, "本轮列表为空");
            }
            if (skippedReal > 0) {
                MagicBoxLog.result("玩赚任务 " + skippedReal
                        + "个真实行为任务（充值/办卡/游戏进度等）跳过");
            }
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("玩赚任务", Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "wanzhuanDoTasks err:", t);
            reportCatch("玩赚任务", t);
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
        // 诊断关键参数只带任务标识，signature/token/bizNo 不进任何日志
        String params = "taskCode=" + task.optString("taskCode", "")
                + "；taskType=" + task.optString("taskType", "") + "；任务=" + title;
        try {
            if ("SIGNUP".equals(task.optString("taskAction", ""))) {
                // 风控归属：当前步骤是「报名」
                io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("报名");
                String upResp = WanZhuanRpcCall.taskSignUp(task);
                if (upResp == null || upResp.isEmpty()) {
                    MagicBoxLog.diagnose("逛一逛[" + title + "] · 报名", "taskSignUp",
                            "EMPTY_RESPONSE", "报名无返回", "", "稍后重试", false,
                            params, "报名成功", "无返回");
                    return TaskAttemptPolicy.Outcome.RETRY;
                }
                JSONObject upJo = new JSONObject(upResp);
                if (!MagicBoxLog.success(upJo)
                        && "CAPTCHA_BLOCK".equals(MagicBoxLog.codeOf(upJo))) {
                    // 遇拼图主动调 puzzle：arm 后等处理结束，通过了立刻重试报名一次
                    MagicBoxLog.runtime("逛一逛[" + title + "] 报名遇拼图，主动调 puzzle 处理");
                    java.util.concurrent.CountDownLatch latch =
                            new java.util.concurrent.CountDownLatch(1);
                    java.util.concurrent.atomic.AtomicBoolean passed =
                            new java.util.concurrent.atomic.AtomicBoolean(false);
                    io.github.aw1y2z.sesame.hook.PuzzleCaptchaSolver.arm("玩赚报名",
                            () -> latch.countDown(),
                            () -> {
                                passed.set(true);
                                latch.countDown();
                            });
                    try {
                        latch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    if (passed.get()) {
                        MagicBoxLog.runtime("逛一逛[" + title + "] puzzle 已通过，1秒后重试报名");
                        TimeUtil.sleep(1000L);
                        upResp = WanZhuanRpcCall.taskSignUp(task);
                        upJo = upResp == null || upResp.isEmpty()
                                ? new JSONObject() : new JSONObject(upResp);
                    }
                }
                if (!MagicBoxLog.success(upJo)) {
                    // 报名被拒多半是验证码风控、当日停试；专项最终行由 policy 出，
                    // 这里诊断走非预期分支只进运行摘要/异常，避免与 policy 双行（冲鸭口径）
                    String reason = MagicBoxLog.messageOf(upJo);
                    MagicBoxLog.diagnose("逛一逛[" + title + "] · 报名", "taskSignUp",
                            MagicBoxLog.codeOf(upJo),
                            "报名遇拼图，等待处理"
                                    + (reason.isEmpty() ? "" : "（" + reason + "）"),
                            upResp, "下轮重试", false, params, "报名成功",
                            reason.isEmpty() ? "服务端未确认成功" : reason);
                    return TaskAttemptPolicy.Outcome.RETRY;
                }
                MagicBoxLog.runtime("逛一逛[" + title + "] 已报名，停留15秒后回传完成");
                // 模拟浏览停留：真实页内流程从报名到完成约 20 秒
                TimeUtil.sleep(15000L);
            }
            // 风控归属：当前步骤是「完成」
            io.github.aw1y2z.sesame.util.RiskControlLogger.setStep("完成");
            String doneResp = WanZhuanRpcCall.taskComplete(task);
            if (doneResp == null || doneResp.isEmpty()) {
                MagicBoxLog.diagnose("逛一逛[" + title + "] · 回传完成", "taskComplete",
                        "EMPTY_RESPONSE", "完成回传无返回", "", "稍后重试", false,
                        params, "完成回传成功（任务从列表消失）", "无返回");
                return TaskAttemptPolicy.Outcome.RETRY;
            }
            JSONObject doneJo = new JSONObject(doneResp);
            if (!MagicBoxLog.success(doneJo)) {
                MagicBoxLog.diagnose("逛一逛[" + title + "] · 回传完成", "taskComplete",
                        doneJo, "今日不再试", false, params);
                return TaskAttemptPolicy.Outcome.UNABLE;
            }
            MagicBoxLog.runtime("逛一逛[" + title + "] 已回传完成，交列表复核确认");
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
                MagicBoxLog.runtime("玩赚任务探针列表无返回（taskCode=" + taskCode + "）");
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MagicBoxLog.success(jo)) {
                MagicBoxLog.runtime("玩赚任务探针列表查询未确认（taskCode=" + taskCode
                        + "）：" + MagicBoxLog.messageOf(jo));
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray tasks = wanzhuanTaskArray(jo);
            if (tasks == null) {
                MagicBoxLog.runtime("玩赚任务探针响应缺 taskList（taskCode=" + taskCode + "）");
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
            // 探针是复核过程，失败只进运行，不进异常、不降级结果词
            MagicBoxLog.runtime("玩赚任务探针查询异常（taskCode=" + taskCode + "）：" + t);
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
