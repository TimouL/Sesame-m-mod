package io.github.aw1y2z.sesame.model.task.antSesameCredit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.SesameTreeStats;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectOneModelField;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.entity.AlipayMemberCreditSesameTaskList;
import io.github.aw1y2z.sesame.entity.AlipaySesameTreePrizeList;
import io.github.aw1y2z.sesame.entity.SesameTreeExchangeStrategy;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.task.antOrchard.AntOrchard;
import io.github.aw1y2z.sesame.model.task.antOrchard.AntOrchardRpcCall;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter;
import io.github.aw1y2z.sesame.model.task.antMember.AntMemberRpcCall;
import io.github.aw1y2z.sesame.model.task.callapp.HandleTaskCall;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.MemberCreditSesameTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.SesameTreePrizeMap;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 芝麻信用（0.1849 新分组，从会员模块移入芝麻粒/芝麻分，新增芝麻树与芝麻粒乐游记）。
 * <p>芝麻粒领取与攒芝麻分进度的字段、方法均从 AntMember 原样搬入（字段 id 不变，只换所属模块）；
 * 芝麻树接线用既有 RPC；芝麻粒乐游记走 mtop（见 SesameTravelogueRpcCall）。
 */
public class AntSesameCredit extends ModelTask {

    private static final String TAG = AntSesameCredit.class.getSimpleName();

    // 本轮计数定论状态：循环/递归/多遍的成败攒到收尾一次定论，
    // 免得后一跳的跳过覆盖前几跳的成功（同键 reportTask 是状态转移，不是累加）。
    private int treeTaskOutcome; // 0=失败 1=成功 2=跳过 3=待领取，processSesameTreeTask 每圈写
    private double treePurificationGot;
    private boolean treeTasksQueryFailed;
    private final java.util.Set<String> treeTasksOk = new java.util.HashSet<>();
    private int travelogueForwardOk;
    private boolean travelogueForwardFailed;
    private boolean travelogueNeedsManual;
    private Log.Bucket sesameReportBucket;
    // 以下均为日志定论材料（2026-12-22 日志合规）：过程步只进运行，最终行在定论处
    // 一次出，失败原始返回随定论交长诊断；不参与任务逻辑判断。
    private String treeTaskDetail = "";
    private String treeTaskFailRaw = "";
    private String treeTaskFailApi = "";
    private String treeTasksQueryRaw = "";
    private String treeTasksQueryReason = "";
    private String sesameReportDetail = "";
    private String sesameReportRaw = "";
    private String sesameReportApi = "";
    private final Map<String, Long> sesameClaimedReward = new HashMap<>();
    private final Map<String, String> sesameClaimFailDetail = new HashMap<>();
    private final Map<String, String> sesameClaimFailRaw = new HashMap<>();
    private String sesameFeedbackFailRaw = "";
    private String sesameFeedbackFailDetail = "";
    /** 多遍循环里静态跳过/待处理最终行只出一次（同键同桶），计数照报不双记。 */
    private final Set<String> finalLineOnce = new HashSet<>();
    private String travelogueStopReason = "";
    private String travelogueFailRaw = "";
    private String travelogueFailApi = "";
    private final Map<String, int[]> travelogueBrowseCounts = new LinkedHashMap<>();
    private final Map<String, String> travelogueBrowseDetail = new HashMap<>();
    private final Map<String, String> travelogueBrowseFailRaw = new HashMap<>();
    private final Map<String, String> travelogueBrowseFailApi = new HashMap<>();

    /** 最终行只出一次版 task：多遍重拉时静态定论不刷屏，计数同键覆盖不双计。 */
    private void taskOnce(String key, String display, Log.Bucket bucket, String detail) {
        if (finalLineOnce.add(key + "|" + bucket)) {
            SesameCreditLog.task(key, display, bucket, detail);
        } else {
            Log.reportTask(key, bucket);
        }
    }

    /** 芝麻粒/炼金任务上报未成定论：失败带原始返回交长诊断，待处理/跳过只出最终行。 */
    private void reportSesameOutcome(String key, String display) {
        Log.Bucket bucket = sesameReportBucket == null ? Log.Bucket.FAILED : sesameReportBucket;
        if (bucket == Log.Bucket.FAILED) {
            boolean expected = SesameCreditLog.expectedRaw(sesameReportRaw);
            if (expected) {
                Log.reportTask(key, Log.Bucket.FAILED);
            } else {
                SesameCreditLog.task(key, display, Log.Bucket.FAILED, sesameReportDetail);
            }
            SesameCreditLog.diagnose(display + " · 上报",
                    sesameReportApi.isEmpty() ? "reportSesameTask" : sesameReportApi,
                    SesameCreditLog.codeOfRaw(sesameReportRaw), sesameReportDetail,
                    sesameReportRaw, "本轮未登记回读，下轮再试", expected,
                    "任务=" + display, "", "");
        } else {
            taskOnce(key, display, bucket, sesameReportDetail);
        }
    }

    private String claimedSuffix(String title) {
        Long amount = sesameClaimedReward.get(title);
        return amount == null || amount <= 0 ? "" : "，已领取芝麻粒*" + amount;
    }

    @Override
    public String getName() {
        return "芝麻信用";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.SESAME_CREDIT;
    }

    private BooleanModelField collectSesame;
    private BooleanModelField AutoMemberCreditSesameTaskList;
    private SelectModelField MemberCreditSesameTaskList;
    private BooleanModelField SesameGrowthBehavior;
    private BooleanModelField sesameTree;
    private BooleanModelField sesameTreeAutoExchange;
    private SelectOneModelField sesameTreePrizeList;
    private SelectOneModelField sesameTreeExchangeStrategy;
    private BooleanModelField sesameTravelogue;
    private BooleanModelField sesameAlchemy;
    private BooleanModelField sesameAlchemySign;
    private BooleanModelField sesameAlchemyGrainTask;
    private BooleanModelField pointTreasureBox;

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 字段顺序 = 分组页分块顺序（C2）：芝麻粒 → 芝麻树 → 芝麻分 → 芝麻炼金 → 芝麻积分
        modelFields.addField(collectSesame = new BooleanModelField("collectSesame", "芝麻粒 | 领取", false).execBypass().setDescription("做芝麻粒任务并领取奖励"));
        modelFields.addField(AutoMemberCreditSesameTaskList = new BooleanModelField("AutoMemberCreditSesameTaskList", "芝麻粒任务 | 自动黑名单", true).setDependsOn("collectSesame"));
        modelFields.addField(MemberCreditSesameTaskList = new SelectModelField("MemberCreditSesameTaskList", "芝麻粒任务 | 黑名单列表", new LinkedHashSet<>(), AlipayMemberCreditSesameTaskList::getList).setDependsOn("AutoMemberCreditSesameTaskList"));
        modelFields.addField(sesameTravelogue = new BooleanModelField("sesameTravelogue", "芝麻粒 | 乐游记", false).execRequireSwitch().setDescription("8500颗一个奖品/城市，每天可5个城市分别10次，每次消耗5颗"));
        modelFields.addField(sesameTree = new BooleanModelField("sesameTree", "芝麻树 | 拯救计划", false).execBypass().setDescription("芝麻树拯救计划"));
        // 0.1851：自动兑换不再依赖拯救计划，始终可见（用户 2026-12-01 决定）
        modelFields.addField(sesameTreeAutoExchange = new BooleanModelField("sesameTreeAutoExchange", "芝麻树 | 自动兑换", false).execNotListed().setDescription("自动兑换选中的商品，兑换后仍需手动购买付款"));
        modelFields.addField(sesameTreePrizeList = new SelectOneModelField("sesameTreePrizeList", "芝麻树 | 兑换商品", "", AlipaySesameTreePrizeList::getList).setDependsOn("sesameTreeAutoExchange").setDescription("树满 8 级时换选中的 1 份；有库存排前面"));
        modelFields.addField(sesameTreeExchangeStrategy = new SelectOneModelField("sesameTreeExchangeStrategy", "芝麻树 | 缺货策略", SesameTreeExchangeStrategy.NOTIFY, SesameTreeExchangeStrategy::getList).setDependsOn("sesameTreeAutoExchange").setDescription("首选商品缺货时怎么办"));
        modelFields.addField(SesameGrowthBehavior = new BooleanModelField("SesameGrowthBehavior", "攒芝麻分进度", false).execBypass().setDescription("领任务、做能做的任务"));
        modelFields.addField(sesameAlchemy = new BooleanModelField("sesameAlchemy", "芝麻炼金 | 消耗芝麻粒炼金", false).execRequireSwitch().setDescription("需消耗芝麻粒，每次6粒，每天可炼30次"));
        modelFields.addField(sesameAlchemySign = new BooleanModelField("sesameAlchemySign", "芝麻炼金 | 签到", false).execBypass().setDescription("炼金页每日签到"));
        modelFields.addField(sesameAlchemyGrainTask = new BooleanModelField("sesameAlchemyGrainTask", "芝麻粒 | 芝麻炼金任务", false).execBypass().setDescription("做炼金页的任务"));
        modelFields.addField(pointTreasureBox = new BooleanModelField("pointTreasureBox", "芝麻积分 | 宝箱", false).execBypass().setDescription("芝麻积分主页宝箱，待领取时打开"));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            SesameCreditLog.runtime("芝麻信用暂停：当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            // 每个分发点加选择门控：弹窗轮只跑勾选的 unit，✓ 强制绕其开关，
            // △ 乐游记/消耗芝麻粒炼金强制不绕开关（switchOn 对 △ 字段读原始值），
            // 选了开关没开逐项记跳过说明。非弹窗轮 unitSelected 全真、switchOn
            // 读原始值，行为与改造前一致（炼金任务改独立分发，见下）。
            boolean collectEnabled = unitSelected(collectSesame) && switchOn(collectSesame);
            boolean grainEnabled = unitSelected(sesameAlchemyGrainTask) && switchOn(sesameAlchemyGrainTask);
            boolean growthEnabled = unitSelected(SesameGrowthBehavior) && switchOn(SesameGrowthBehavior);
            boolean treeEnabled = unitSelected(sesameTree) && switchOn(sesameTree);
            boolean travelogueEnabled = unitSelected(sesameTravelogue) && switchOn(sesameTravelogue);
            boolean alchemySignEnabled = unitSelected(sesameAlchemySign) && switchOn(sesameAlchemySign);
            boolean alchemyEnabled = unitSelected(sesameAlchemy) && switchOn(sesameAlchemy);
            boolean pointEnabled = unitSelected(pointTreasureBox) && switchOn(pointTreasureBox);
            if (popupRound()) {
                if (unitSelected(collectSesame) && !collectEnabled) {
                    Log.configItemSkipped("芝麻粒领取", "collectSesame", "需先开开关：芝麻粒 | 领取");
                }
                if (unitSelected(sesameAlchemyGrainTask) && !grainEnabled) {
                    Log.configItemSkipped("芝麻炼金任务", "sesameAlchemyGrainTask", "需先开开关：芝麻粒 | 芝麻炼金任务");
                }
                if (unitSelected(SesameGrowthBehavior) && !growthEnabled) {
                    Log.configItemSkipped("攒芝麻分进度", "SesameGrowthBehavior", "需先开开关：攒芝麻分进度");
                }
                if (unitSelected(sesameTree) && !treeEnabled) {
                    Log.configItemSkipped("芝麻树拯救计划", "sesameTree", "需先开开关：芝麻树 | 拯救计划");
                }
                if (unitSelected(sesameTravelogue) && !travelogueEnabled) {
                    Log.configItemSkipped("芝麻粒乐游记", "sesameTravelogue", "需先开开关：芝麻粒 | 乐游记");
                }
                if (unitSelected(sesameAlchemySign) && !alchemySignEnabled) {
                    Log.configItemSkipped("炼金签到", "sesameAlchemySign", "需先开开关：芝麻炼金 | 签到");
                }
                if (unitSelected(sesameAlchemy) && !alchemyEnabled) {
                    Log.configItemSkipped("消耗芝麻粒炼金", "sesameAlchemy", "需先开开关：芝麻炼金 | 消耗芝麻粒炼金");
                }
                if (unitSelected(pointTreasureBox) && !pointEnabled) {
                    Log.configItemSkipped("芝麻积分宝箱", "pointTreasureBox", "需先开开关：芝麻积分 | 宝箱");
                }
            }
            // 映射是进程内存态，重启后为空，每轮先按账号载入（当天不会重复拉列表）
            MemberCreditSesameTaskListMap.load();
            // 初始任务列表：基础设施，非弹窗轮照旧；弹窗轮只随芝麻粒领取/
            // 炼金任务勾选跑对应那半，选其他项不顺带同步。弹窗轮不落当日
            // 标记：只勾一项时另一半还没同步，落了标记后续轮次整天不再补。
            if (!popupRound() || collectEnabled || grainEnabled) {
                if (!Status.hasFlagToday("BlackList::initSesameCredit")) {
                    initSesameTaskListMap(AutoMemberCreditSesameTaskList.getValue(), collectEnabled, grainEnabled);
                    if (!popupRound()) {
                        Status.flagToday("BlackList::initSesameCredit");
                    }
                } else if (MemberCreditSesameTaskListMap.getMap().isEmpty() && !Status.hasFlagToday("BlackList::initSesameCreditRecover")) {
                    // 当天已初始化过、映射却为空：补拉一次，否则配置页候选项会一直是空的
                    if (!popupRound()) {
                        Status.flagToday("BlackList::initSesameCreditRecover");
                    }
                    initSesameTaskListMap(AutoMemberCreditSesameTaskList.getValue(), collectEnabled, grainEnabled);
                }
            }

            // 炼金任务独立分发防双跑：原先只在芝麻粒领取内部调用，单选炼金
            // 任务不跑、芝麻粒领取关着也永不跑。两项都跑时仍按原顺序——
            // 芝麻粒主列表 → 炼金任务 → 一键收取（炼金奖励随一键收取一起领），
            // 芝麻粒领取拆首末两段共用一个配置项作用域，炼金任务插在中间
            // 独立成项；只跑炼金任务时单独分发，不顺带签到/主列表/一键收取。
            if (collectEnabled) {
                boolean[] collectProceed = {false};
                try {
                    Log.configItemFirstPart("芝麻粒领取", "collectSesame", () -> {
                        CheckInTaskRpcManager();
                        collectProceed[0] = collectSesame();
                    });
                    if (grainEnabled) {
                        Log.configItem("芝麻炼金任务", "sesameAlchemyGrainTask", this::collectAlchemyGrainTasks);
                    }
                } finally {
                    Log.configItemLastPart("芝麻粒领取", "collectSesame", () -> {
                        if (collectProceed[0]) {
                            collectAllSesameFeedback();
                        }
                    });
                }
            } else if (grainEnabled) {
                Log.configItem("芝麻炼金任务", "sesameAlchemyGrainTask", this::collectAlchemyGrainTasks);
            }

            //芝麻积攒进度
            if (growthEnabled) {
                Log.configItem("攒芝麻分进度", "SesameGrowthBehavior", () -> {
                    handleGrowthGuideTasks();
                    queryAndCollect();
                });
            }

            if (treeEnabled) {
                Log.configItem("芝麻树拯救计划", "sesameTree", this::runSesameTree);
            }

            if (travelogueEnabled) {
                Log.configItem("芝麻粒乐游记", "sesameTravelogue", this::runTravelogue);
            }

            // 芝麻炼金拆两项分发：签到（✓）与消耗芝麻粒炼金（△，含限时补贴/
            // 炼金循环/阶段奖励）各归各的配置项，单选一项不顺带另一项。
            // 金豆部分在 GoldenBeans，不在这里。
            if (alchemySignEnabled) {
                Log.configItem("炼金签到", "sesameAlchemySign", this::runAlchemySign);
            }
            if (alchemyEnabled) {
                Log.configItem("消耗芝麻粒炼金", "sesameAlchemy", this::runSesameAlchemy);
            }

            //芝麻积分宝箱
            if (pointEnabled) {
                Log.configItem("芝麻积分宝箱", "pointTreasureBox", this::runPointTreasureBox);
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻信用 err:", t);
        }
    }

    /**
     * 初始化芝麻粒任务黑名单候选项（从 AntMember.initMemberTaskListMap 拆出的芝麻部分）。
     */
    public static void initSesameTaskListMap(boolean AutoMemberCreditSesameTaskList, boolean collectSesame, boolean sesameAlchemyGrainTask) {
        try {
            //初始化MemberCreditSesameTaskListMap
            MemberCreditSesameTaskListMap.load();
            // 只预置拉黑真实交易/履约类（下单/租赁/订酒店/回收/雇佣/付钱/查车）：没真做就申报"完成"属虚假履约，有风控风险
            // 其余任务类型交给任务循环自动完成；预置集登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntSesameCredit", "MemberCreditSesameTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                MemberCreditSesameTaskListMap.add(task, task);
            }

            JSONObject jo;
            if (collectSesame) {
                jo = new JSONObject(AntSesameCreditRpcCall.queryHome());
                if (SesameCreditLog.resultCodeOk(jo)) {
                    JSONObject entrance = jo.getJSONObject("entrance");
                    if (entrance.optBoolean("openApp")) {
                        jo = new JSONObject(AntSesameCreditRpcCall.CreditAccumulateStrategyRpcManager());
                        TimeUtil.sleep(300);
                        if (SesameCreditLog.resultCodeOk(jo)) {
                            if (jo.has("data")) {
                                JSONObject data = jo.getJSONObject("data");
                                if (data.has("completeVOS")) {
                                    JSONArray completeVOS = data.getJSONArray("completeVOS");
                                    for (int i = 0; i < completeVOS.length(); i++) {
                                        JSONObject toCompleteVO = completeVOS.getJSONObject(i);
                                        String title = toCompleteVO.optString("title");
                                        if (title.isEmpty()) {
                                            continue;
                                        }
                                        MemberCreditSesameTaskListMap.add(title, title);
                                    }
                                }
                                if (data.has("toCompleteVOS")) {
                                    JSONArray toCompleteVOS = data.getJSONArray("toCompleteVOS");
                                    for (int i = 0; i < toCompleteVOS.length(); i++) {
                                        JSONObject toCompleteVO = toCompleteVOS.getJSONObject(i);
                                        String title = toCompleteVO.optString("title");
                                        if (title.isEmpty()) {
                                            continue;
                                        }
                                        MemberCreditSesameTaskListMap.add(title, title);
                                    }
                                }
                            }
                        }
                    }
                }
                //保存任务到配置文件
                MemberCreditSesameTaskListMap.save();
                SesameCreditLog.runtime("同步会员芝麻信用任务芝麻粒列表（过程）");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoMemberCreditSesameTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields sesameCredit = config.getModelFieldsMap().get("AntSesameCredit");
                    SelectModelField MemberCreditSesameTaskList = (SelectModelField) sesameCredit.get("MemberCreditSesameTaskList");
                    if (MemberCreditSesameTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("会员芝麻信用任务芝麻粒", "MemberCreditSesameTaskList", blackList, whiteList, MemberCreditSesameTaskList);
                }
            }

            // 攒粒任务（炼金页）标题同步，受「芝麻粒|芝麻炼金任务」开关控制（照 gr initMemberTaskListMap 的 sesameAlchemyGrainTask 分支）：
            // 炼金页任务列表（version=alchemy）里的待完成任务标题并进黑名单候选项，与 collectSesame 的同步相互独立。
            if (sesameAlchemyGrainTask) {
                try {
                    JSONObject alchemyJo = new JSONObject(AntMemberRpcCall.alchemyQueryTasks());
                    TimeUtil.sleep(300);
                    if (SesameCreditLog.resultCodeOk(alchemyJo) && alchemyJo.has("data")) {
                        JSONObject alchemyData = alchemyJo.getJSONObject("data");
                        if (alchemyData.has("toCompleteVOS")) {
                            JSONArray alchemyTasks = alchemyData.getJSONArray("toCompleteVOS");
                            for (int i = 0; i < alchemyTasks.length(); i++) {
                                String grainTitle = alchemyTasks.getJSONObject(i).optString("title");
                                if (!grainTitle.isEmpty()) {
                                    MemberCreditSesameTaskListMap.add(grainTitle, grainTitle);
                                }
                            }
                        }
                    }
                    MemberCreditSesameTaskListMap.save();
                    SesameCreditLog.runtime("同步会员芝麻信用任务芝麻粒列表（炼金页，过程）");
                } catch (Throwable t) {
                    Log.err(TAG, "芝麻粒任务列表同步（炼金页） err:", t);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻粒任务列表同步 err:", t);
        }
    }

    // ================= 芝麻树（直接动作型 + 服务端任务列表型） =================
    //
    // 真实结构已实证（2026-12-01 分身抓包）：
    // 首页：trees[last] 带 treeLevel/topLevel/availablePrizeList（prizeId/prizeStatus/campId/displayName）、
    // remainPurificationClickNum/trashList/treeCode；
    // 任务列表：extInfo.taskDetailList.taskDetailList，状态字段 taskProcessStatus，
    // 标题在 taskMaterial.title，净化值在 taskMaterial.finishOneTaskGetPurificationValue。
    // 兑换不走任务列表：树满 8 级时直接调 ZHIMA_TREE_PLAY_PRIZE_RECEIVE（XR 芝麻树.js 备份）。

    /** 首页解不出树时缺哪一层，parseSesameTreeHome 填，失败行带出（2026-12-22 补原因）。 */
    private String sesameTreeHomeParseFailReason = "";

    /** 芝麻树首页查询失败统一出口：最终行归芝麻树本体，原始返回只经长诊断进异常。 */
    private void failSesameTreeHome(String reason, String errorCode, String rawResponse,
                                    String decision) {
        SesameCreditLog.failRaw("芝麻树", "芝麻树首页", "芝麻树首页查询", "ZHIMA_TREE_HOME_PAGE",
                errorCode, reason, rawResponse == null ? "" : rawResponse, decision,
                SesameCreditLog.expectedRaw(rawResponse), "");
    }

    private static String firstNonEmpty(JSONObject jo, String... keys) {
        for (String key : keys) {
            String value = jo.optString(key, "").trim();
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    private void runSesameTree() {
        treePurificationGot = 0;
        try {
            SesameTreePrizeMap.load();
            String homeResp = AntSesameCreditRpcCall.getSesameTreeHomePage();
            if (homeResp == null || homeResp.isEmpty()) {
                failSesameTreeHome("首页查询无返回", "EMPTY_RESPONSE", homeResp, "本轮芝麻树整项跳过，下轮再试");
                return;
            }
            JSONObject home = new JSONObject(homeResp);
            // 0.1851⑥：触发器响应是 {"success":true,...}，无 desc 也无 resultCode，
            // checkResultCode 永远判 false，改认触发器自己的 success:true。
            if (!home.optBoolean("success", false)) {
                String code = firstNonEmpty(home, "errorCode", "resultCode", "code", "retCode");
                String message = firstNonEmpty(home, "errorMsg", "errorMessage", "message",
                        "desc", "resultDesc", "memo");
                failSesameTreeHome("服务端未受理" + (message.isEmpty() ? "" : "：" + message),
                        code.isEmpty() ? "SUCCESS_FALSE" : code, homeResp, "本轮芝麻树整项跳过，下轮再试");
                return;
            }
            // 首页快照：等级/进度写文件供设置页摘要读；奖品列表刷新库存映射
            SesameTreeHomeInfo info = parseSesameTreeHome(home);
            boolean treeComplete = false;
            if (info != null) {
                SesameTreeStats.record(info.treeLevel, info.topLevel, info.progress);
                treeComplete = info.treeLevel > 0 && info.treeLevel >= info.topLevel;
                refreshSesameTreePrizeMap(info.prizeList);
            }
            if (info == null) {
                // 首页受理了却解不出树：限时活动/浏览/净化都无从下手，记查询失败，任务列表照跑
                failSesameTreeHome("首页已受理但解不出树："
                        + (sesameTreeHomeParseFailReason.isEmpty()
                                ? "原因未记录" : sesameTreeHomeParseFailReason),
                        "HOME_PARSE_FAILED", homeResp, "本轮跳过限时活动/浏览/净化，任务列表照跑");
            }
            // D-11 按 XR x() [8]：限时活动 → 浏览任务 → 任务列表（最多 2 遍）→ 兑换 → 净化
            if (info != null) {
                handleSesameTreeLimitedActivities(info.limitedProcessingActivities);
                processSesameTreeTaskList(info.browseTaskList);
            }
            doSesameTreeTasks(treeComplete);
            // 净化：XR 芝麻树.js [8] 是先任务、后净化（之前先净化后任务，顺序反了）——0.1988 P0-3
            tryCleanSesameTree(info);
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树 err:", t);
        } finally {
            // 净化值可能带小数：整轮攒完再取整入账，逐圈取整会把零头全丢了
            Log.addReward("净化值", Math.round(treePurificationGot));
        }
    }

    /** 首页 trees[last] 的等级/进度/奖品列表/净化状态（路径 extInfo.zhimaTreeHomePageQueryResult.trees[last]，防御式）。
     * <p>0.1988（P0-3）：XR 芝麻树.js [8] 取最后一棵树（不是 trees[0]），净化次数/垃圾列表/treeCode 都取自该树对象。 */
    private static class SesameTreeHomeInfo {
        int treeLevel;
        int topLevel;
        double progress;
        JSONArray prizeList;
        String treeCode;
        int remainPurificationClickNum;
        JSONArray trashList;
        JSONArray limitedProcessingActivities;
        JSONArray browseTaskList;
    }

    private SesameTreeHomeInfo parseSesameTreeHome(JSONObject home) {
        sesameTreeHomeParseFailReason = "";
        try {
            JSONObject ext = home.optJSONObject("extInfo");
            if (ext == null) {
                sesameTreeHomeParseFailReason = "返回缺 extInfo";
                return null;
            }
            JSONObject result = ext.optJSONObject("zhimaTreeHomePageQueryResult");
            if (result == null) {
                sesameTreeHomeParseFailReason = "返回缺 zhimaTreeHomePageQueryResult";
                return null;
            }
            JSONArray trees = result.optJSONArray("trees");
            if (trees == null || trees.length() == 0) {
                sesameTreeHomeParseFailReason = "树列表为空";
                return null;
            }
            // XR [8]：取最后一棵树
            JSONObject tree = trees.optJSONObject(trees.length() - 1);
            if (tree == null) {
                sesameTreeHomeParseFailReason = "最后一棵树不是对象";
                return null;
            }
            SesameTreeHomeInfo info = new SesameTreeHomeInfo();
            info.treeLevel = tree.optInt("treeLevel", 0);
            info.topLevel = tree.optInt("topLevel", SesameTreeStats.TOP_LEVEL);
            info.progress = tree.optDouble("currentLevelProcessStateWithDecimals",
                    tree.optDouble("currentLevelProcessState", 0));
            info.prizeList = tree.optJSONArray("availablePrizeList");
            info.treeCode = tree.optString("treeCode", "ZHIMA_TREE");
            info.remainPurificationClickNum = tree.optInt("remainPurificationClickNum", 0);
            info.trashList = tree.optJSONArray("trashList");
            info.limitedProcessingActivities = result.optJSONArray("limitedProcessingActivities");
            info.browseTaskList = result.optJSONArray("browseTaskList");
            return info;
        } catch (Throwable t) {
            sesameTreeHomeParseFailReason = "解析异常 " + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : "：" + t.getMessage());
            Log.err(TAG, "芝麻树首页解析 err:", t);
            return null;
        }
    }

    /** 首页奖品列表刷新进映射（非空才整表替换，空表不抹掉旧数据）。 */
    private void refreshSesameTreePrizeMap(JSONArray prizeList) {
        try {
            if (prizeList == null || prizeList.length() == 0) {
                return;
            }
            SesameTreePrizeMap.clear();
            for (int i = 0; i < prizeList.length(); i++) {
                JSONObject prize = prizeList.optJSONObject(i);
                if (prize == null) {
                    continue;
                }
                String prizeId = prize.optString("prizeId", "");
                if (prizeId.isEmpty()) {
                    continue;
                }
                String name = prize.optString("displayName", prizeId);
                String status = prize.optString("prizeStatus", "OTHER");
                String campId = prize.optString("campId", "");
                SesameTreePrizeMap.add(prizeId, name + "|" + status + "|" + campId);
            }
            SesameTreePrizeMap.save();
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树奖品列表刷新 err:", t);
        }
    }

    /** 树等级文案（日志用）：取最近一次首页快照，没有则“未知”。 */
    private String treeLevelText() {
        try {
            SesameTreeStats stats = SesameTreeStats.readFresh();
            if (stats == null || stats.treeLevel <= 0) {
                return "未知";
            }
            return stats.treeLevel + " 级 " + Math.round(stats.progress) + "%";
        } catch (Throwable t) {
            return "未知";
        }
    }

    /** 已选的兑换商品（单个 prizeId）；字段未初始化或值异常时返回空串。 */
    private String selectedSesameTreePrize() {
        try {
            if (sesameTreePrizeList == null) {
                return "";
            }
            Object v = sesameTreePrizeList.getValue();
            if (v instanceof String) {
                return (String) v;
            }
            // 兼容旧版多选存的数组（SelectOneModelField 读时已取首个，这里再兜一层）
            if (v instanceof Set) {
                for (Object o : (Set<?>) v) {
                    if (o != null && !o.toString().isEmpty()) {
                        return o.toString();
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树兑换商品读取 err:", t);
        }
        return "";
    }

    /** 缺货策略当前值；字段未初始化或值为空时默认“仅通知”。 */
    private String strategyValue() {
        try {
            if (sesameTreeExchangeStrategy != null) {
                String v = sesameTreeExchangeStrategy.getValue();
                if (v != null && !v.isEmpty()) {
                    return v;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树缺货策略读取 err:", t);
        }
        return SesameTreeExchangeStrategy.NOTIFY;
    }

    /** 列表里下一个有库存的奖品（排除指定 id；按列表顺序，有库存在前），没有返回空串。 */
    private String nextAvailableSesameTreePrize(String excludeId) {
        try {
            for (AlipaySesameTreePrizeList opt : AlipaySesameTreePrizeList.getList()) {
                if (!opt.getId().equals(excludeId)
                        && "AVAILABLE".equals(SesameTreePrizeMap.prizeStatus(opt.getId()))) {
                    return opt.getId();
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树下一有库存商品 err:", t);
        }
        return "";
    }

    /** 任务标题：先读 taskMaterial.title，再回落到顶层 title/taskName/name。 */
    private String sesameTreeTaskTitle(JSONObject task) {
        try {
            JSONObject mat = task.optJSONObject("taskMaterial");
            if (mat != null) {
                String t = mat.optString("title", "");
                if (!t.isEmpty()) {
                    return t;
                }
            }
            String t = task.optString("title", "");
            if (!t.isEmpty()) {
                return t;
            }
            t = task.optString("taskName", "");
            if (!t.isEmpty()) {
                return t;
            }
            return task.optString("name", "");
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 首选商品无库存时的处理：跳过策略只记日志；仅通知策略发通知；自动换下一个在没有下一个可换时也发通知。 */
    private void handleSesameTreeOutOfStock(String prizeId, String strategy) {
        try {
            String name = SesameTreePrizeMap.displayName(prizeId);
            if (SesameTreeExchangeStrategy.SKIP.equals(strategy)) {
                SesameCreditLog.runtime("芝麻树兑换：所选商品[" + name + "]暂无库存，按策略跳过本轮（过程）");
                return;
            }
            // 仅通知与自动换下一个在“没有下一个可换”时都通知用户（让用户决策；文案照 XR）
            NotificationUtil.notifyReward("芝麻树🌳" + name + "没货了，来手动选择其他的吧~", "2021002135657012");
            SesameCreditLog.runtime("芝麻树兑换：所选商品[" + name + "]暂无库存，已通知（过程）");
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树兑换缺货处理 err:", t);
        }
    }

    /** 兑换成功通知（文案照 XR：prizeTitle + “，快来卡包中兑换吧~”；兑换后仍需手动购买付款，点通知打开芝麻树小程序）。 */
    private void notifySesameTreeExchanged(String prizeTitle) {
        try {
            NotificationUtil.notifyReward("芝麻树🌳已兑换[" + prizeTitle + "]，快来卡包中兑换吧~还需手动购买付款", "2021002135657012");
            SesameCreditLog.task("芝麻树兑换", "芝麻树兑换[" + prizeTitle + "]",
                    Log.Bucket.SUCCESS, "已兑换，快来卡包中兑换吧~还需手动购买付款");
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树兑换通知 err:", t);
        }
    }

    /**
     * 兑换处理（0.1852③，官方规则：树满 8 级才能换，一棵树只换 1 份）。
     * <p>不走任务列表（任务列表里没有兑换任务，0.1851 的任务匹配分支已删）：
     * 直接调 ZHIMA_TREE_PLAY_PRIZE_RECEIVE（XR 芝麻树.js 备份），参数只用已证实的
     * campId/prizeId/treeCode。成功看 prizeSendResultDTO[0].status == "SEND_SUCCESS"。
     * <p>返回 {finish数, receive数, skip数}（兑换成功计 1 个领取）。
     */
    private int[] handleSesameTreeExchange(boolean treeComplete) {
        int finished = 0;
        int received = 0;
        int skipped = 0;
        try {
            // 自动兑换不补 unit、随芝麻树跑，强制不绕其开关（✗ 标注读原始值）；
            // 拯救计划关时不兑的现状（死开关附带项）按计划表待定、未动
            if (!sesameTreeAutoExchange.isRawOn()) {
                // XR [8] 偏移 971–1435：满级且今日未通知 → 非常驻通知提醒领奖（每日一次）
                if (treeComplete && !limitFlagToday("SesameTree::prizeReceiveNotified")) {
                    NotificationUtil.notifyReward("芝麻树🌳净化完成，快来领取奖品吧~", "2021002135657012");
                    SesameCreditLog.runtime("芝麻树净化完成，已通知领取奖品（过程）");
                    Status.flagToday("SesameTree::prizeReceiveNotified");
                }
                if (treeComplete) {
                    // 自动兑换关着、树已满级：奖品等用户手动领，记待处理
                    SesameCreditLog.task("芝麻树兑换", Log.Bucket.PENDING,
                            "树已满级，自动兑换未开启，奖品待手动领取");
                }
                return new int[]{0, 0, 0};
            }
            if (!treeComplete) {
                SesameCreditLog.task("芝麻树兑换", Log.Bucket.SKIPPED,
                        "树未满级（" + treeLevelText() + "），本轮不兑换，只做任务和净化");
                return new int[]{0, 0, 0};
            }
            String selected = selectedSesameTreePrize();
            if (selected.isEmpty()) {
                if (!limitFlagToday("SesameTree::prizeReceiveNotified")) {
                    NotificationUtil.notifyReward("芝麻树🌳净化完成，快来领取奖品吧~", "2021002135657012");
                    SesameCreditLog.runtime("芝麻树净化完成，已通知领取奖品（过程）");
                    Status.flagToday("SesameTree::prizeReceiveNotified");
                }
                // 满级待领但没选商品：要用户动手，记待处理
                SesameCreditLog.task("芝麻树兑换", Log.Bucket.PENDING,
                        "树已满级，但未选兑换商品（请先在商品列表里选 1 个），本轮不兑换");
                return new int[]{0, 0, 0};
            }
            if (limitFlagToday("SesameTree::exchangedToday")) {  // 兑换当日标记强制不绕
                SesameCreditLog.task("芝麻树兑换", Log.Bucket.SKIPPED,
                        "今日已兑换 1 份（每棵树限 1 份），本轮不再兑换");
                return new int[]{0, 0, 0};
            }
            String strategy = strategyValue();
            // 所选商品是否还在首页奖品列表里（不在 = 已下架，提醒用户重选）
            boolean inList = false;
            for (AlipaySesameTreePrizeList opt : AlipaySesameTreePrizeList.getList()) {
                if (selected.equals(opt.getId())) {
                    inList = true;
                    break;
                }
            }
            if (!inList) {
                NotificationUtil.notifyReward("芝麻树🌳所选商品已不在兑换列表，请重新选择", "2021002135657012");
                SesameCreditLog.task("芝麻树兑换", Log.Bucket.PENDING,
                        "所选商品[" + SesameTreePrizeMap.displayName(selected) + "]已不在兑换列表，请重新选择");
                return new int[]{0, 0, 0};
            }
            String targetPrizeId = selected;
            String targetStatus = SesameTreePrizeMap.prizeStatus(selected);
            if (!"AVAILABLE".equals(targetStatus)) {
                if (SesameTreeExchangeStrategy.NEXT.equals(strategy)) {
                    String next = nextAvailableSesameTreePrize(selected);
                    if (!next.isEmpty()) {
                        SesameCreditLog.runtime("芝麻树兑换：首选[" + SesameTreePrizeMap.displayName(selected)
                                + "]暂无库存，按策略换下一个有库存的[" + SesameTreePrizeMap.displayName(next) + "]（过程）");
                        targetPrizeId = next;
                    } else {
                        handleSesameTreeOutOfStock(selected, strategy);
                        SesameCreditLog.task("芝麻树兑换", Log.Bucket.PENDING,
                                "首选商品[" + SesameTreePrizeMap.displayName(selected) + "]暂无库存，且无下一个可换，本轮不兑换");
                        return new int[]{0, 0, 0};
                    }
                } else {
                    handleSesameTreeOutOfStock(selected, strategy);
                    SesameCreditLog.task("芝麻树兑换", Log.Bucket.PENDING,
                            "首选商品[" + SesameTreePrizeMap.displayName(selected) + "]暂无库存，本轮不兑换");
                    return new int[]{0, 0, 0};
                }
            }
            String campId = SesameTreePrizeMap.campId(targetPrizeId);
            if (campId.isEmpty()) {
                SesameCreditLog.failRaw("芝麻树兑换", "芝麻树兑换", "芝麻树兑换 · 取 campId",
                        "ZHIMA_TREE_PLAY_PRIZE_RECEIVE", "MISSING_CAMP_ID",
                        "[" + SesameTreePrizeMap.displayName(targetPrizeId) + "]无 campId，本轮不兑换",
                        "", "本轮不兑换，下轮再试", false, "商品=" + SesameTreePrizeMap.displayName(targetPrizeId));
                return new int[]{0, 0, 0};
            }
            String resp = AntSesameCreditRpcCall.receiveSesameTreePrize(campId, targetPrizeId);
            if (resp == null || resp.isEmpty()) {
                SesameCreditLog.failRaw("芝麻树兑换", "芝麻树兑换", "芝麻树兑换 · 兑换请求",
                        "ZHIMA_TREE_PLAY_PRIZE_RECEIVE", "EMPTY_RESPONSE",
                        "兑换请求无响应，本轮不兑换（下轮再试）", resp,
                        "本轮不兑换，下轮再试", false, "商品=" + SesameTreePrizeMap.displayName(targetPrizeId));
                return new int[]{0, 0, 0};
            }
            JSONObject jo = new JSONObject(resp);
            if (!jo.optBoolean("success", false)) {
                SesameCreditLog.failRaw("芝麻树兑换", "芝麻树兑换", "芝麻树兑换 · 兑换请求",
                        "ZHIMA_TREE_PLAY_PRIZE_RECEIVE", SesameCreditLog.codeOf(jo),
                        "兑换请求未成功：" + SesameCreditLog.messageOf(jo) + "，本轮不兑换（下轮再试）",
                        resp, "本轮不兑换，下轮再试", SesameCreditLog.expectedBusiness(jo),
                        "商品=" + SesameTreePrizeMap.displayName(targetPrizeId));
                return new int[]{0, 0, 0};
            }
            JSONObject ext = jo.optJSONObject("extInfo");
            JSONObject result = ext == null ? null : ext.optJSONObject("zhimaTreePlayPrizeReceiveResult");
            JSONArray dto = result == null ? null : result.optJSONArray("prizeSendResultDTO");
            JSONObject first = (dto == null || dto.length() == 0) ? null : dto.optJSONObject(0);
            if (first == null) {
                SesameCreditLog.failRaw("芝麻树兑换", "芝麻树兑换", "芝麻树兑换 · 解析兑换响应",
                        "ZHIMA_TREE_PLAY_PRIZE_RECEIVE", "MISSING_PRIZE_SEND_RESULT",
                        "兑换响应无 prizeSendResultDTO，本轮不兑换（下轮再试）", resp,
                        "本轮不兑换，下轮再试", false, "商品=" + SesameTreePrizeMap.displayName(targetPrizeId));
                return new int[]{0, 0, 0};
            }
            String status = first.optString("status", "");
            if ("SEND_SUCCESS".equals(status)) {
                received++;
                Status.flagToday("SesameTree::exchangedToday");
                String prizeTitle = first.optString("prizeTitle", SesameTreePrizeMap.displayName(targetPrizeId));
                notifySesameTreeExchanged(prizeTitle);
            } else {
                boolean expected = status.contains("STOCK") || status.contains("LIMIT")
                        || SesameCreditLog.expectedBusiness(jo);
                SesameCreditLog.failRaw("芝麻树兑换", "芝麻树兑换", "芝麻树兑换 · 兑换结果",
                        "ZHIMA_TREE_PLAY_PRIZE_RECEIVE", status.isEmpty() ? "SEND_NOT_SUCCESS" : status,
                        "兑换未成功（status=" + status + "），本轮不兑换（下轮再试）", resp,
                        "本轮不兑换，下轮再试", expected,
                        "商品=" + SesameTreePrizeMap.displayName(targetPrizeId));
            }
            return new int[]{finished, received, skipped};
        } catch (Throwable t) {
            SesameCreditLog.task("芝麻树兑换", Log.Bucket.FAILED,
                    "兑换异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "芝麻树兑换 err:", t);
            return new int[]{finished, received, skipped};
        }
    }

    /** 拉一次任务列表并逐条处理，最后重拉列表复核，汇总打一条日志。兑换不走任务列表（0.1852③），任务跑完后直接调兑换接口。
     * <p>0.1853：游戏任务（taskMaterial.jumpUrl 里带 appId、subTitle 是“通N关”）在开关开时先走共享上报器
     * （MiniGameReporter）向厂商报进度，报成了再调完成接口；报不成（无通道/登录失败）本轮跳过完成调用，
     * 等下一轮再试——没进度调完成接口也是白调。开关关时与老版本一致，直接调完成接口。 */
    /**
     * 芝麻树任务列表（D-11，XR x() [8] 偏移 447–534）：最多 2 遍，
     * 每遍拉列表调 y()；y() 返回 true 才再跑一遍，false 或列表为空停。
     * 兑换与汇总日志保留 mod 现有（兑换在任务后、净化前，与原顺序一致）。
     */
    private void doSesameTreeTasks(boolean treeComplete) {
        try {
            treeTasksOk.clear();
            finalLineOnce.clear();
            int passes = 0;
            for (int pass = 0; pass < 2; pass++) {
                JSONArray tasks = fetchSesameTreeTasks();
                if (tasks == null) {
                    if (pass == 0) {
                        // 查询被拒是失败（归芝麻树任务本体）；受理了但没任务数组是跳过
                        if (treeTasksQueryFailed) {
                            SesameCreditLog.failRaw("芝麻树任务", "芝麻树任务", "芝麻树任务 · 任务列表查询",
                                    "RENT_GREEN_TASK_LIST_QUERY",
                                    SesameCreditLog.codeOfRaw(treeTasksQueryRaw),
                                    treeTasksQueryReason, treeTasksQueryRaw,
                                    "本轮任务列表跳过，下轮再试",
                                    SesameCreditLog.expectedRaw(treeTasksQueryRaw), "");
                        } else {
                            SesameCreditLog.task("芝麻树任务", Log.Bucket.SKIPPED,
                                    treeTasksQueryReason.isEmpty() ? "无任务列表" : treeTasksQueryReason);
                        }
                    } else if (treeTasksQueryFailed) {
                        SesameCreditLog.runtime("芝麻树任务列表第二遍拉取失败，沿用第一遍定论："
                                + treeTasksQueryReason + "（过程）");
                        if (!SesameCreditLog.expectedRaw(treeTasksQueryRaw)) {
                            SesameCreditLog.diagnose("芝麻树任务 · 任务列表查询（第二遍）",
                                    "RENT_GREEN_TASK_LIST_QUERY",
                                    SesameCreditLog.codeOfRaw(treeTasksQueryRaw),
                                    treeTasksQueryReason, treeTasksQueryRaw,
                                    "沿用第一遍定论", false, "", "", "");
                        }
                    }
                    break;
                }
                passes++;
                if (!processSesameTreeTaskList(tasks)) {
                    break;
                }
            }
            if (Log.currentScopeEmpty()) {
                SesameCreditLog.task("芝麻树任务", Log.Bucket.SKIPPED, "无可做任务");
            }
            int[] exchangeResult = handleSesameTreeExchange(treeComplete);
            int remain = 0;
            JSONArray fresh = fetchSesameTreeTasks();
            if (fresh != null) {
                for (int i = 0; i < fresh.length(); i++) {
                    JSONObject task = fresh.optJSONObject(i);
                    if (task != null && sesameTreeTaskAction(task) != null) {
                        remain++;
                    }
                }
            }
            SesameCreditLog.runtime("芝麻树任务跑" + passes + "遍，兑换领取" + exchangeResult[1] + "个"
                    + (fresh == null ? "，复核列表未拉到，剩余数未知"
                            : remain > 0 ? "，仍有" + remain + "个待处理" : "") + "（过程汇总）");
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树任务 err:", t);
        }
    }

    /** XR x() 限时活动（偏移 102–434）：ENABLE 先 signup，成功或 PROCESSING 且不在排除名单再 send。 */
    private void handleSesameTreeLimitedActivities(JSONArray activities) {
        if (activities == null || activities.length() == 0) {
            return;
        }
        String currentKey = "芝麻树限时活动";
        String currentDisplay = "芝麻树限时活动";
        try {
            for (int i = 0; i < activities.length(); i++) {
                JSONObject activity = activities.optJSONObject(i);
                if (activity == null) {
                    continue;
                }
                String activityId = activity.optString("activityId", "");
                JSONObject status = activity.optJSONObject("status");
                String statusName = status == null ? "" : status.optString("name", "");
                String taskKey = "芝麻树限时活动::" + activityId;
                String display = "芝麻树限时活动[" + activityId + "]";
                currentKey = taskKey;
                currentDisplay = display;
                if ("ENABLE".equals(statusName)) {
                    String resp = AntSesameCreditRpcCall.consultSesameTreeActivity(activityId, "signup");
                    if (!sesameTreeTriggerSuccess(resp)) {
                        SesameCreditLog.failRaw(taskKey, display, display + " · 报名",
                                "consultSesameTreeActivity(signup)",
                                SesameCreditLog.codeOfRaw(resp),
                                "报名未成功：" + SesameCreditLog.messageOfRaw(resp), resp,
                                "本轮跳过该活动，下轮再试", SesameCreditLog.expectedRaw(resp),
                                "活动=" + activityId);
                        continue;
                    }
                } else if (!"PROCESSING".equals(statusName)) {
                    continue;
                }
                if ("feedsPurificationExpand".equals(activityId)) {
                    SesameCreditLog.task(taskKey, display, Log.Bucket.SKIPPED,
                            "该活动在排除名单，本轮不做");
                    continue;
                }
                String resp = AntSesameCreditRpcCall.consultSesameTreeActivity(activityId, "send");
                if (sesameTreeTriggerSuccess(resp)) {
                    SesameCreditLog.task(taskKey, display, Log.Bucket.SUCCESS, "浏览任务完成");
                } else {
                    SesameCreditLog.failRaw(taskKey, display, display + " · 完成上报",
                            "consultSesameTreeActivity(send)",
                            SesameCreditLog.codeOfRaw(resp),
                            "完成上报未成功：" + SesameCreditLog.messageOfRaw(resp), resp,
                            "本轮跳过该活动，下轮再试", SesameCreditLog.expectedRaw(resp),
                            "活动=" + activityId);
                }
            }
        } catch (Throwable t) {
            SesameCreditLog.task(currentKey, currentDisplay, Log.Bucket.FAILED,
                    "限时活动异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "芝麻树限时活动 err:", t);
        }
    }

    private boolean sesameTreeTriggerSuccess(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        try {
            return new JSONObject(resp).optBoolean("success", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * XR y() [9]：逐任务按剩余次数循环调 A()，A() 返回 false 本任务停；
     * 任一任务全部轮次成功返回 true；空列表返回 false。
     */
    private boolean processSesameTreeTaskList(JSONArray tasks) {
        if (tasks == null || tasks.length() == 0) {
            return false;
        }
        boolean anySuccess = false;
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            if (task == null) {
                continue;
            }
            String title = sesameTreeTaskTitle(task);
            String taskKey = "芝麻树::" + (title.isEmpty() ? task.optString("taskId", "") : title);
            String display = "芝麻树任务[" + (title.isEmpty() ? task.optString("taskId", "") : title) + "]";
            try {
                int remain = task.optInt("periodTotalCompleteNum", 1)
                        - task.optInt("periodCurrentCompleteNum", 0);
                if (remain <= 0) {
                    // 已完成任务不逐个报跳过、不计数（日志全局规范 2026-12-23）：
                    // 本轮无新完成时由配置项汇总报无可做任务，历史完成数不再报。
                    continue;
                }
                boolean taskSuccess = true;
                int okRounds = 0;
                int lastOutcome = 2;
                for (int n = 0; n < remain; n++) {
                    boolean cont = processSesameTreeTask(task);
                    lastOutcome = treeTaskOutcome;
                    if (lastOutcome == 1) {
                        okRounds++;
                    }
                    if (!cont) {
                        taskSuccess = false;
                        break;
                    }
                }
                // 一个任务多圈合并一个计数：全成成功；成过又半截被拒/待领取记部分完成
                // （失败/待处理桶明示），不再拆「剩余轮次」辅助键双记
                boolean previouslyOk = treeTasksOk.contains(taskKey);
                if (okRounds > 0) {
                    treeTasksOk.add(taskKey);
                }
                if (okRounds > 0 && (lastOutcome == 1 || lastOutcome == 2)) {
                    SesameCreditLog.task(taskKey, display, Log.Bucket.SUCCESS,
                            "完成" + okRounds + "轮" + (treeTaskDetail.isEmpty() ? "" : "：" + treeTaskDetail));
                } else if (lastOutcome == 0) {
                    String detail = (okRounds > 0 || previouslyOk
                            ? "部分完成：已完成" + Math.max(okRounds, previouslyOk ? 1 : 0) + "轮，剩余轮次失败："
                            : "") + treeTaskDetail;
                    boolean expected = SesameCreditLog.expectedRaw(treeTaskFailRaw);
                    if (expected) {
                        Log.reportTask(taskKey, Log.Bucket.FAILED);
                    } else {
                        SesameCreditLog.task(taskKey, display, Log.Bucket.FAILED, detail);
                    }
                    SesameCreditLog.diagnose(display + " · 任务执行",
                            treeTaskFailApi.isEmpty() ? "processSesameTreeTask" : treeTaskFailApi,
                            SesameCreditLog.codeOfRaw(treeTaskFailRaw), detail,
                            treeTaskFailRaw, "本轮停该任务剩余轮次，下轮再试", expected,
                            "任务=" + display, "", "");
                } else if (lastOutcome == 3) {
                    SesameCreditLog.task(taskKey, display, Log.Bucket.PENDING,
                            (okRounds > 0 || previouslyOk ? "部分完成：" : "") + treeTaskDetail);
                    if (!SesameCreditLog.expectedRaw(treeTaskFailRaw)) {
                        SesameCreditLog.diagnose(display + " · 领奖",
                                treeTaskFailApi.isEmpty() ? "receiveSesameTreeTaskReward" : treeTaskFailApi,
                                SesameCreditLog.codeOfRaw(treeTaskFailRaw), treeTaskDetail,
                                treeTaskFailRaw, "奖待领取，下轮再试", false,
                                "任务=" + display, "", "");
                    }
                } else if (!previouslyOk) {
                    taskOnce(taskKey, display, Log.Bucket.SKIPPED, treeTaskDetail);
                }
                if (taskSuccess && remain > 0) {
                    anySuccess = true;
                }
            } catch (Throwable t) {
                SesameCreditLog.task(taskKey, display, Log.Bucket.FAILED,
                        "任务异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
                Log.err(TAG, "芝麻树任务 err:", t);
            }
        }
        return anySuccess;
    }

    /**
     * XR A() [11] 单任务分发（D-11，字节码逐行对齐）：
     * NONE_SIGNUP 先 signup 再往下；TO_RECEIVE 直接 receive；
     * NOT_DONE/SIGNUP_COMPLETE 走特殊 taskId → B() 游戏引擎 → TRANSFORMER 不发 →
     * send → 不在 5 个排除名单才 receive。返回值语义照 XR（false=本任务停轮次）。
     */
    private boolean processSesameTreeTask(JSONObject task) {
        treeTaskOutcome = 0;
        treeTaskDetail = "";
        treeTaskFailRaw = "";
        treeTaskFailApi = "";
        String taskId = task.optString("taskId", "");
        String taskType = task.optString("taskType", "");
        JSONObject material = task.optJSONObject("taskMaterial");
        String title = material == null ? sesameTreeTaskTitle(task) : material.optString("title", "");
        double purificationValue = material == null ? 0
                : material.optDouble("finishOneTaskGetPurificationValue", 0);
        String purification = material == null ? "" : formatJsNumber(purificationValue);
        String status = task.optString("taskProcessStatus", "");
        JSONObject signupResp = null;
        if ("NONE_SIGNUP".equals(status)) {
            String resp = AntSesameCreditRpcCall.signupSesameTreeTask(taskId);
            if (resp != null && !resp.isEmpty()) {
                try {
                    signupResp = new JSONObject(resp);
                } catch (Throwable ignored) {
                }
            }
        } else if ("TO_RECEIVE".equals(status)) {
            String resp = AntSesameCreditRpcCall.receiveSesameTreeTaskReward(taskId);
            if (!sesameTreeTriggerSuccess(resp)) {
                treeTaskOutcome = 3; // 任务已成、奖没领到
                treeTaskDetail = "任务已成、奖没领到：" + SesameCreditLog.messageOfRaw(resp);
                treeTaskFailRaw = resp == null ? "" : resp;
                treeTaskFailApi = "receiveSesameTreeTaskReward";
                return false;
            }
            SesameCreditLog.runtime("芝麻树任务[" + title + "]领奖完成，净化值+" + purification + "（过程）");
            treePurificationGot += purificationValue;
            treeTaskOutcome = 1;
            treeTaskDetail = "领奖确认净化值+" + purification;
            return true;
        } else if (!"NOT_DONE".equals(status) && !"SIGNUP_COMPLETE".equals(status)) {
            treeTaskOutcome = 2; // 已领完等状态，本轮没得做
            treeTaskDetail = "状态[" + status + "]本轮无可做";
            return false;
        }
        if ("AP10325843".equals(taskId)) {
            StringBuilder sb = new StringBuilder();
            JSONArray prizeSendInfo = signupResp == null ? null : signupResp.optJSONArray("prizeSendInfo");
            if (prizeSendInfo != null) {
                for (int i = 0; i < prizeSendInfo.length(); i++) {
                    JSONObject prize = prizeSendInfo.optJSONObject(i);
                    if (prize == null) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append("、");
                    }
                    JSONObject memo = prize.optJSONObject("customMemo");
                    sb.append(prize.optString("prizeName", "")).append("-")
                            .append(memo == null ? "" : memo.optString("PRIZE_PREFERENTIAL", ""))
                            .append(memo == null ? "" : memo.optString("PRIZE_UNIT", ""))
                            .append(memo == null ? "" : memo.optString("PRIZE_DISPLAY_NAME", ""));
                }
            }
            // signup 回包真给了奖品才算成功，空回包只是报了名
            treeTaskOutcome = sb.length() > 0 ? 1 : 2;
            treeTaskDetail = sb.length() > 0 ? "获得奖品[" + sb + "]"
                    : "报名回包未返回奖品，本轮不算完成";
            if (sb.length() > 0) {
                SesameCreditLog.runtime("芝麻树任务获得奖品[" + sb + "]（过程）");
            }
            return true;
        }
        if ("AP12311374".equals(taskId)) {
            treeTaskOutcome = 2; // XR 就不做这条
            treeTaskDetail = "该任务不自动做";
            return true;
        }
        if ("AP12314235".equals(taskId)) {
            uploadSesameTreeAssistCode();
            treeTaskOutcome = 2; // 助力类，mod 无助力服务端
            treeTaskDetail = "助力类任务，无助力服务端，本轮不做";
            return false;
        }
        if (trySesameTreeGame(task, title, purification)) {
            // 游戏引擎报完进度没走领奖接口，净化值未确认不入账
            treeTaskOutcome = 1;
            treeTaskDetail = "游戏引擎完成，净化值未领奖确认不入账";
            return true;
        }
        if ("TRANSFORMER".equals(taskType)) {
            treeTaskOutcome = 2;
            treeTaskDetail = "该类型任务不自动做";
            return false;
        }
        String sendResp = AntSesameCreditRpcCall.finishSesameTreeTask(taskId);
        if (!sesameTreeTriggerSuccess(sendResp)) {
            treeTaskDetail = "完成上报未成功：" + SesameCreditLog.messageOfRaw(sendResp);
            treeTaskFailRaw = sendResp == null ? "" : sendResp;
            treeTaskFailApi = "finishSesameTreeTask";
            return false;
        }
        java.util.Set<String> receiveExclude = new java.util.HashSet<>(java.util.Arrays.asList(
                "AP13307461", "AP16321465", "AP16324483", "AP15307399", "AP11321496"));
        boolean claimed = false;
        if (!receiveExclude.contains(taskId)) {
            String receiveResp = AntSesameCreditRpcCall.receiveSesameTreeTaskReward(taskId);
            if (!sesameTreeTriggerSuccess(receiveResp)) {
                treeTaskOutcome = 3; // send 成了、奖没领到
                treeTaskDetail = "完成上报已受理、奖没领到：" + SesameCreditLog.messageOfRaw(receiveResp);
                treeTaskFailRaw = receiveResp == null ? "" : receiveResp;
                treeTaskFailApi = "receiveSesameTreeTaskReward";
                return false;
            }
            claimed = true;
        }
        if (claimed) {
            treePurificationGot += purificationValue;
            treeTaskDetail = "领奖确认净化值+" + purification;
            SesameCreditLog.runtime("芝麻树任务[" + title + "]完成，净化值+" + purification + "（过程）");
        } else {
            treeTaskDetail = "完成上报已受理，该任务不走领奖，净化值不入账";
            SesameCreditLog.runtime("芝麻树任务[" + title + "]完成上报已受理（过程）");
        }
        treeTaskOutcome = 1;
        return true;
    }

    /**
     * XR B() [13]：先 handleGameFloatingBall(jumpUrl)，不成再 handleGame(jumpUrl, subTitle, 频道)；
     * 任一接手记完成返回 true。mod 对应物：共享 handleGameFloatingBall（remaining=1、频道
     * zmxyzms_game_task）+ reportMiniGameByJumpUrl。
     */
    private boolean trySesameTreeGame(JSONObject task, String title, String purification) {
        try {
            JSONObject material = task.optJSONObject("taskMaterial");
            String jumpUrl = material == null ? "" : material.optString("jumpUrl", "");
            boolean handled = io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter
                    .handleGameFloatingBall(jumpUrl, 1, "zmxyzms_game_task");
            if (!handled) {
                String subTitle = material == null ? "" : material.optString("subTitle", "");
                handled = io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter
                        .reportMiniGameByJumpUrl(jumpUrl, subTitle, "zmxyzms_game_task").ok;
            }
            if (!handled) {
                return false;
            }
            SesameCreditLog.runtime("芝麻树任务[" + title + "]游戏引擎完成（过程，净化值未确认不入账）");
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树游戏任务 err:", t);
            return false;
        }
    }

    /**
     * XR AP12314235 助力码上传（v() 回调 [6] fetchCode：{shareUid: userId, taskId}）。
     * mod 无 XR 助力服务端，与农场 uploadOrchardAssistCode 同形：记日志 + 当日标记。
     */
    private void uploadSesameTreeAssistCode() {
        try {
            if (limitFlagToday("sesameTreeAssist:助力码已上传")) {
                return;
            }
            SesameCreditLog.runtime("芝麻树助力码已取回（过程）");
            Status.flagToday("sesameTreeAssist:助力码已上传");
        } catch (Throwable t) {
            Log.err(TAG, "芝麻树助力 err:", t);
        }
    }

    /** 从任务列表响应里找任务数组（结构未实证，常见键逐个试）。 */
    private JSONArray fetchSesameTreeTasks() {
        treeTasksQueryFailed = false;
        treeTasksQueryRaw = "";
        treeTasksQueryReason = "";
        try {
            String resp = AntSesameCreditRpcCall.getSesameTreeTaskList();
            if (resp == null || resp.isEmpty()) {
                treeTasksQueryFailed = true;
                treeTasksQueryReason = "任务列表查询无响应";
                return null;
            }
            JSONObject jo = new JSONObject(resp);
            // 0.1851⑥：任务列表同样走 trigger，认 success:true，不用 checkResultCode
            if (!jo.optBoolean("success", false)) {
                treeTasksQueryFailed = true;
                treeTasksQueryRaw = resp;
                treeTasksQueryReason = "任务列表查询未成功：" + SesameCreditLog.messageOf(jo);
                return null;
            }
            JSONArray tasks = findSesameTreeTaskArray(jo);
            if (tasks == null) {
                // 结构未实证：只记顶层键，方便首轮上机后对照
                StringBuilder keys = new StringBuilder();
                java.util.Iterator<String> it = jo.keys();
                while (it.hasNext()) {
                    if (keys.length() > 0) {
                        keys.append(",");
                    }
                    keys.append(it.next());
                }
                treeTasksQueryReason = "任务列表结构未识别，顶层键=" + keys;
                SesameCreditLog.runtime("芝麻树" + treeTasksQueryReason + "（过程）");
                SesameCreditLog.sample("芝麻树任务列表结构未识别", resp);
            }
            return tasks;
        } catch (Throwable t) {
            treeTasksQueryFailed = true;
            treeTasksQueryReason = "任务列表查询异常（" + t.getClass().getSimpleName() + "）";
            Log.err(TAG, "芝麻树任务列表查询 err:", t);
            return null;
        }
    }

    /**
     * 芝麻树净化循环（0.1988 P0-3，按 XR 芝麻树.js [8] 偏移 602–968）。
     * <p>之前猜 6 个键（cleanCount/cleanNum/…），真实响应里都不存在，净化永远不触发。
     * XR：读树对象的 remainPurificationClickNum；remain>0 且未满级时循环调
     * ZHIMA_TREE_CLEAN_AND_PUSH（clickNum=1 + 树上取的 treeCode），每轮从 trashList 尾部取一个垃圾带上
     * （trashCampId=relateCampId，trashCode=trashCode）；回包从
     * extInfo.zhimaTreeCleanAndPushResult.currentTreeInfo 更新 remain/等级，拿不到就停。
     */
    private void tryCleanSesameTree(SesameTreeHomeInfo info) {
        try {
            if (info == null) {
                return; // 首页查询失败已记过，净化不再重复报
            }
            int remain = info.remainPurificationClickNum;
            if (remain <= 0 || info.treeLevel == info.topLevel) {
                SesameCreditLog.task("芝麻树净化", Log.Bucket.SKIPPED,
                        info.treeLevel == info.topLevel ? "树已满级，无需净化" : "无剩余净化次数");
                return;
            }
            // trashList 没有时当空列表（XR 的 || []）；pop 从尾部取，取完就不再带 trash 字段
            java.util.ArrayList<JSONObject> trash = new java.util.ArrayList<>();
            if (info.trashList != null) {
                for (int i = 0; i < info.trashList.length(); i++) {
                    JSONObject t = info.trashList.optJSONObject(i);
                    if (t != null) {
                        trash.add(t);
                    }
                }
            }
            int treeLevel = info.treeLevel;
            int topLevel = info.topLevel;
            String treeCode = info.treeCode;
            // XR [8] 偏移 718：while(remain>0 && level!=top) 无轮数上限，remain 每轮以回包为准。
            // mod 旧上限用首页快照的初始 remain，任务完成后净化次数会增加（2026-12-11 实证：
            // 首页 5 次、做完任务剩 17 次），上限误停。删上限照 XR。
            int clicks = 0;
            boolean cleanFailed = false;
            String cleanFailRaw = "";
            String cleanFailReason = "";
            while (remain > 0 && treeLevel != topLevel) {
                String trashCampId = null;
                String trashCode = null;
                if (!trash.isEmpty()) {
                    JSONObject t = trash.remove(trash.size() - 1);
                    trashCampId = t.optString("relateCampId", "");
                    trashCode = t.optString("trashCode", "");
                    if (trashCampId.isEmpty() || trashCode.isEmpty()) {
                        trashCampId = null;
                        trashCode = null;
                    }
                }
                String resp = AntSesameCreditRpcCall.cleanSesameTreeByClick(treeCode, trashCampId, trashCode);
                if (resp == null || resp.isEmpty()) {
                    cleanFailed = true;
                    cleanFailReason = "净化请求无响应";
                    break;
                }
                JSONObject current = null;
                try {
                    JSONObject jo = new JSONObject(resp);
                    JSONObject ext = jo.optJSONObject("extInfo");
                    JSONObject result = ext == null ? null : ext.optJSONObject("zhimaTreeCleanAndPushResult");
                    current = result == null ? null : result.optJSONObject("currentTreeInfo");
                } catch (Throwable ignored) {
                    current = null;
                }
                if (current == null) {
                    // XR：拿不到 currentTreeInfo 就整个函数退出
                    cleanFailed = true;
                    cleanFailRaw = resp;
                    cleanFailReason = "净化响应无 currentTreeInfo：" + SesameCreditLog.messageOfRaw(resp);
                    break;
                }
                clicks++;
                remain = current.optInt("remainPurificationClickNum", 0);
                treeLevel = current.optInt("treeLevel", treeLevel);
                topLevel = current.optInt("topLevel", topLevel);
                double process = current.optDouble("currentLevelProcessState", 0);
                SesameCreditLog.runtime("芝麻树净化[" + treeLevel + "/" + topLevel + "-"
                        + formatJsNumber(process) + "%]剩" + remain + "次（过程）");
            }
            // 净化整体定论一个计数：逐次进度只进运行；点过又失败记部分完成，不拆上报辅助键
            if (clicks > 0 && !cleanFailed) {
                SesameCreditLog.task("芝麻树净化", Log.Bucket.SUCCESS,
                        "净化" + clicks + "次，等级" + treeLevel + "/" + topLevel + "，剩" + remain + "次");
            } else {
                String detail = (clicks > 0 ? "部分完成：已净化" + clicks + "次后失败：" : "")
                        + cleanFailReason;
                boolean expected = SesameCreditLog.expectedRaw(cleanFailRaw);
                if (expected) {
                    Log.reportTask("芝麻树净化", Log.Bucket.FAILED);
                } else {
                    SesameCreditLog.task("芝麻树净化", Log.Bucket.FAILED, detail);
                }
                SesameCreditLog.diagnose("芝麻树净化 · 净化请求", "ZHIMA_TREE_CLEAN_AND_PUSH",
                        SesameCreditLog.codeOfRaw(cleanFailRaw), detail, cleanFailRaw,
                        "本轮停净化，下轮再试", expected, "", "", "");
            }
        } catch (Throwable t) {
            SesameCreditLog.task("芝麻树净化", Log.Bucket.FAILED,
                    "净化异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "芝麻树净化 err:", t);
        }
    }

    /**
     * 从任务列表响应里找任务数组。真实结构（2026-12-01 分身抓包）：
     * extInfo.taskDetailList.taskDetailList（双层嵌套）；其余键只作兼容回落。
     */
    private JSONArray findSesameTreeTaskArray(JSONObject resp) {
        JSONObject ext = resp.optJSONObject("extInfo");
        if (ext != null) {
            JSONObject inner = ext.optJSONObject("taskDetailList");
            if (inner != null) {
                JSONArray arr = inner.optJSONArray("taskDetailList");
                if (arr != null && arr.length() > 0) {
                    return arr;
                }
            }
            // 兼容：extInfo.taskDetailList 本身就是数组
            JSONArray arr = ext.optJSONArray("taskDetailList");
            if (arr != null && arr.length() > 0) {
                return arr;
            }
        }
        String[] keys = {"taskList", "tasks", "list", "taskVOList", "toDoList", "completeVOS", "toCompleteVOS"};
        for (String k : keys) {
            JSONArray arr = resp.optJSONArray(k);
            if (arr != null && arr.length() > 0) {
                return arr;
            }
        }
        JSONObject data = resp.optJSONObject("data");
        if (data != null) {
            for (String k : keys) {
                JSONArray arr = data.optJSONArray(k);
                if (arr != null && arr.length() > 0) {
                    return arr;
                }
            }
        }
        return null;
    }

    /**
     * 任务状态 → 动作：可领的 receive、可做的 finish、已领完或认不出的跳过。
     * <p>状态字段以 taskProcessStatus 为准（实证取值：RECEIVE_SUCCESS 已领完、NOT_DONE 待做、
     * SIGNUP_COMPLETE 待做、TO_RECEIVE/WAIT_RECEIVE/CAN_RECEIVE 待领）；其余键只作回落。
     * <p>注意：RECEIVE_SUCCESS 含 RECEIVE，必须先精确匹配为“已领完”，不能误判为可领。
     */
    private String sesameTreeTaskAction(JSONObject task) {
        String status = task.optString("taskProcessStatus", "");
        if (status.isEmpty()) {
            status = task.optString("status", "");
        }
        if (status.isEmpty()) {
            status = task.optString("taskStatus", "");
        }
        if (status.isEmpty()) {
            status = task.optString("state", "");
        }
        if (status.isEmpty()) {
            if (task.optBoolean("canReceive", false) || task.optBoolean("canClaim", false)) {
                return "receive";
            }
            if (task.optBoolean("canDo", false) || task.optBoolean("canFinish", false)) {
                return "finish";
            }
            return null;
        }
        String s = status.toUpperCase(java.util.Locale.ROOT);
        // 精确匹配优先：RECEIVE_SUCCESS 是已领完（含 RECEIVE，绝不能落到下面的 receive 分支）
        if ("RECEIVE_SUCCESS".equals(s)) {
            return null;
        }
        // 待做：NOT_DONE / SIGNUP_COMPLETE（实证取值）→ finish
        if ("NOT_DONE".equals(s) || "SIGNUP_COMPLETE".equals(s)) {
            return "finish";
        }
        if (s.contains("RECEIVE") || "FINISHED".equals(s) || "COMPLETED".equals(s)
                || s.contains("TO_RECEIVE") || s.contains("WAIT_RECEIVE") || s.contains("CAN_RECEIVE")) {
            return "receive";
        }
        if (s.contains("TODO") || s.contains("DOING") || s.contains("WAIT_DOING")
                || s.contains("TO_DO") || s.contains("UNFINISHED") || s.contains("CAN_DO")
                || s.contains("UNDONE")) {
            return "finish";
        }
        if ("RECEIVED".equals(s) || "DONE".equals(s) || s.contains("CLAIMED")) {
            return null;
        }
        SesameCreditLog.runtime("芝麻树未知任务状态[" + status + "]（" + sesameTreeTaskTitle(task) + "），跳过（过程）");
        return null;
    }

    // ================= 芝麻粒乐游记（mtop） =================
    //
    // 流程与参数均来自 XR 云脚本 芝麻粒乐游记.js 的反编译：
    // 登录取 ssoToken → 首页看当前城市 → forward 前进（每次 5 颗）→ 弹窗浏览任务
    // （predone → 等浏览秒数 → done）→ 城市满 10 次后切下一个城市，每天 5 个城市。

    private static final int TRAVELOGUE_MAX_ROUNDS = 300;
    private static final int TRAVELOGUE_DAILY_PER_CITY = 10;

    private String travelogueSsoToken;
    private boolean travelogueAwardSelected;
    private final Set<String> travelogueVisitedThisRun = new HashSet<>();

    /** 浏览任务逐跳只记过程，定论在 runTravelogue 收尾按标题合并一个计数。 */
    private void travelogueBrowseOutcome(String title, int index, String detail,
                                         String failRaw, String failApi) {
        int[] counts = travelogueBrowseCounts.get(title);
        if (counts == null) {
            counts = new int[4];
            travelogueBrowseCounts.put(title, counts);
        }
        counts[index]++;
        if (detail != null && !detail.isEmpty()) {
            travelogueBrowseDetail.put(title, detail);
        }
        if (failRaw != null) {
            travelogueBrowseFailRaw.put(title, failRaw);
            travelogueBrowseFailApi.put(title, failApi == null ? "" : failApi);
        }
    }

    private void runTravelogue() {
        travelogueForwardOk = 0;
        travelogueForwardFailed = false;
        travelogueNeedsManual = false;
        travelogueStopReason = "";
        travelogueFailRaw = "";
        travelogueFailApi = "";
        travelogueBrowseCounts.clear();
        travelogueBrowseDetail.clear();
        travelogueBrowseFailRaw.clear();
        travelogueBrowseFailApi.clear();
        boolean loggedIn = false;
        try {
            travelogueAwardSelected = false;
            travelogueVisitedThisRun.clear();
            String backwardTaskId = null;
            // 1. 登录取 ssoToken
            String authResp = SesameTravelogueRpcCall.queryAuth();
            String ssoToken = parseSsoToken(authResp);
            if (ssoToken == null || ssoToken.isEmpty()) {
                SesameCreditLog.failRaw("乐游记前进", "乐游记登录", "乐游记登录 · 取 ssoToken",
                        "queryAuth", SesameCreditLog.codeOfRaw(authResp),
                        "登录未返回 ssoToken：" + SesameCreditLog.messageOfRaw(authResp),
                        authResp, "本轮乐游记跳过，下轮再试",
                        SesameCreditLog.expectedRaw(authResp), "");
                return;
            }
            loggedIn = true;
            travelogueSsoToken = ssoToken;
            // 2. 待领奖励提醒（每日一次，只提醒、不自动兑换）
            checkTravelogueExchangeAward();
            // 3. 主循环：前进 → 浏览任务 → 满了换城市
            Map<String, Integer> taskDedup = new HashMap<>();
            for (int round = 0; round < TRAVELOGUE_MAX_ROUNDS; round++) {
                TravelogueState state = getTravelogueState();
                if (state == null) {
                    break;
                }
                String forwardResp = SesameTravelogueRpcCall.forward(ssoToken, state.playingId, backwardTaskId);
                if (forwardResp == null || forwardResp.isEmpty()) {
                    travelogueStopReason = "前进请求无响应";
                    travelogueFailRaw = "";
                    travelogueFailApi = "forward";
                    SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                    travelogueForwardFailed = true;
                    break;
                }
                if (forwardResp.contains("SESAME_DOG_DAILY_LIMIT")) {
                    // 当日次数已满：记下该城市，换下一个城市
                    Status.flagToday("SesameTravelogue::doneCity::" + state.playingId);
                    travelogueVisitedThisRun.add(state.playingId);
                    if (!switchTravelogueCity(state.playingId)) {
                        break;
                    }
                    continue;
                }
                JSONObject forwardJo;
                try {
                    forwardJo = new JSONObject(forwardResp);
                } catch (Throwable t) {
                    travelogueStopReason = "前进返回解析异常";
                    travelogueFailRaw = forwardResp;
                    travelogueFailApi = "forward";
                    SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                    travelogueForwardFailed = true;
                    break;
                }
                // P0-1：MtopCaller 返回的是 mtop 信封原文，playingId 等业务字段在 data 里；
                // XR 的 Mtop.requestData 直接返回 data 对象（乐游记.js [17] 读顶层 playingId）。
                // Sesame-F 的 MtopSender 也是先取 data 再给调用方。这里先解一层信封，
                // 后面 logTravelogueProgress / doTravelogueBrowseTask 都按 data 对象读。
                // data 可能是对象也可能是 JSON 串，两头都试；没有 data 时按顶层读（兼容）。
                JSONObject forwardData = forwardJo.optJSONObject("data");
                if (forwardData == null) {
                    String dataStr = forwardJo.optString("data", "");
                    if (!dataStr.isEmpty()) {
                        try {
                            forwardData = new JSONObject(dataStr);
                        } catch (Throwable ignored) {
                            forwardData = null;
                        }
                    }
                }
                if (forwardData != null) {
                    forwardJo = forwardData;
                }
                if (!forwardJo.has("playingId")) {
                    travelogueStopReason = "前进未返回 playingId：" + SesameCreditLog.messageOf(forwardJo);
                    travelogueFailRaw = forwardResp;
                    travelogueFailApi = "forward";
                    SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                    travelogueForwardFailed = true;
                    break;
                }
                travelogueForwardOk++;
                // 前进已被服务端受理，这一步的芝麻粒是花出去的
                Log.addSpending("芝麻粒", state.consumePoints);
                logTravelogueProgress(state, forwardJo);
                TravelogueTaskResult result = doTravelogueBrowseTask(forwardJo, taskDedup);
                if (result == null || !result.ok) {
                    break;
                }
                backwardTaskId = result.taskId;
            }
        } catch (Throwable t) {
            if (travelogueStopReason.isEmpty()) {
                travelogueStopReason = "乐游记异常（" + t.getClass().getSimpleName() + "），本轮结果未确认";
            }
            travelogueForwardFailed = true;
            Log.err(TAG, "芝麻粒乐游记 err:", t);
        } finally {
            // 浏览任务合并定论：同标题多跳一个计数，部分完成明示，逐跳过程只进运行
            for (Map.Entry<String, int[]> entry : travelogueBrowseCounts.entrySet()) {
                String title = entry.getKey();
                int[] c = entry.getValue();
                String key = "乐游记::" + title;
                String display = "乐游记任务[" + title + "]";
                String detail = travelogueBrowseDetail.get(title);
                String countsText = "成功" + c[0] + "次"
                        + (c[1] > 0 ? "、失败" + c[1] + "次" : "")
                        + (c[3] > 0 ? "、待处理" + c[3] + "次" : "")
                        + (c[2] > 0 ? "、跳过" + c[2] + "次" : "");
                if (c[1] > 0) {
                    String failDetail = (c[0] > 0 ? "部分完成：" + countsText + "；" : "")
                            + (detail == null ? "" : detail);
                    String raw = travelogueBrowseFailRaw.get(title);
                    boolean expected = SesameCreditLog.expectedRaw(raw);
                    if (expected) {
                        Log.reportTask(key, Log.Bucket.FAILED);
                    } else {
                        SesameCreditLog.task(key, display, Log.Bucket.FAILED, failDetail);
                    }
                    SesameCreditLog.diagnose(display + " · 浏览任务",
                            travelogueBrowseFailApi.getOrDefault(title, "doTravelogueBrowseTask"),
                            SesameCreditLog.codeOfRaw(raw), failDetail, raw,
                            "本轮停该任务，下轮再试", expected, "任务=" + title, "", "");
                } else if (c[3] > 0) {
                    SesameCreditLog.task(key, display, Log.Bucket.PENDING,
                            (c[0] > 0 ? "部分完成：" + countsText + "；" : "")
                                    + (detail == null ? "" : detail));
                } else if (c[0] > 0) {
                    SesameCreditLog.task(key, display, Log.Bucket.SUCCESS,
                            countsText + (detail == null || detail.isEmpty() ? "" : "：" + detail));
                } else {
                    SesameCreditLog.task(key, display, Log.Bucket.SKIPPED,
                            detail == null ? countsText : detail);
                }
            }
            // 前进整体定论一个计数：走过又失败记部分完成，不拆上报辅助键；
            // 一步没走分清失败、要手动选奖、还是没得走
            if (loggedIn) {
                if (travelogueForwardOk > 0 && !travelogueForwardFailed && !travelogueNeedsManual) {
                    SesameCreditLog.task("乐游记前进", Log.Bucket.SUCCESS,
                            "前进" + travelogueForwardOk + "次"
                                    + (travelogueStopReason.isEmpty() ? "" : "；" + travelogueStopReason));
                } else if (travelogueForwardFailed) {
                    String detail = (travelogueForwardOk > 0
                            ? "部分完成：已前进" + travelogueForwardOk + "次后失败：" : "")
                            + (travelogueStopReason.isEmpty() ? "前进失败" : travelogueStopReason);
                    boolean expected = SesameCreditLog.expectedRaw(travelogueFailRaw);
                    if (expected) {
                        Log.reportTask("乐游记前进", Log.Bucket.FAILED);
                    } else {
                        SesameCreditLog.task("乐游记前进", Log.Bucket.FAILED, detail);
                    }
                    if (!travelogueFailApi.isEmpty()) {
                        SesameCreditLog.diagnose("乐游记前进 · 前进",
                                travelogueFailApi, SesameCreditLog.codeOfRaw(travelogueFailRaw),
                                detail, travelogueFailRaw, "本轮停乐游记，下轮再试",
                                expected, "", "", "");
                    }
                } else if (travelogueNeedsManual) {
                    SesameCreditLog.task("乐游记前进", Log.Bucket.PENDING,
                            (travelogueForwardOk > 0
                                    ? "部分完成：已前进" + travelogueForwardOk + "次；" : "")
                                    + (travelogueStopReason.isEmpty() ? "需手动处理" : travelogueStopReason));
                } else {
                    SesameCreditLog.task("乐游记前进", Log.Bucket.SKIPPED,
                            travelogueStopReason.isEmpty() ? "本轮无可前进" : travelogueStopReason);
                }
            }
        }
    }

    /** 取 ssoToken：顶层或 data 里都试（MtopCaller 返回的可能是 data 部分，也可能是完整信封）。 */
    private String parseSsoToken(String authResp) {
        JSONObject jo = parseTravelogueResp(authResp);
        if (jo == null) {
            return null;
        }
        String token = jo.optString("ssoToken", "");
        if (!token.isEmpty()) {
            return token;
        }
        JSONObject data = jo.optJSONObject("data");
        if (data != null) {
            token = data.optString("ssoToken", "");
            if (!token.isEmpty()) {
                return token;
            }
        }
        return null;
    }

    private JSONObject parseTravelogueResp(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(resp);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 字段先看顶层、再看 data（同 parseSsoToken 的原因）。 */
    private String optTravelogueStr(JSONObject root, String key) {
        if (root == null) {
            return "";
        }
        String v = root.optString(key, "");
        if (!v.isEmpty()) {
            return v;
        }
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            return data.optString(key, "");
        }
        return "";
    }

    private JSONObject optTravelogueObj(JSONObject root, String key) {
        if (root == null) {
            return null;
        }
        JSONObject o = root.optJSONObject(key);
        if (o != null) {
            return o;
        }
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            return data.optJSONObject(key);
        }
        return null;
    }

    private JSONArray optTravelogueArr(JSONObject root, String key) {
        if (root == null) {
            return null;
        }
        JSONArray a = root.optJSONArray(key);
        if (a != null) {
            return a;
        }
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            return data.optJSONArray(key);
        }
        return null;
    }

    /** 待领奖励提醒（每日一次）：可兑换且未过期且 TO_RECEIVE 的只打日志，需手动兑换。 */
    private void checkTravelogueExchangeAward() {
        try {
            // 待领提醒已处理标记：△ 开关强制不绕，但提醒是免费查询，
            // 强制选中乐游记时按计划表绕本标记照查（服务端状态兜底）
            if (Status.hasFlagToday("SesameTravelogue::queryExchangeAward")
                    && !ExecContext.forceBypassesDone("sesameTravelogue")) {
                return;
            }
            String resp = SesameTravelogueRpcCall.queryExchangeAward();
            JSONObject jo = parseTravelogueResp(resp);
            if (jo == null) {
                SesameCreditLog.runtime("乐游记待领奖励查询无有效返回，本轮不提醒（过程）："
                        + SesameCreditLog.messageOfRaw(resp));
                if (!SesameCreditLog.expectedRaw(resp)) {
                    SesameCreditLog.sample("乐游记待领奖励查询", resp);
                }
                return;
            }
            JSONArray result = optTravelogueArr(jo, "result");
            if (result == null) {
                SesameCreditLog.runtime("乐游记待领奖励查询无奖励列表，本轮不提醒（过程）");
                return;
            }
            long now = System.currentTimeMillis();
            for (int i = 0; i < result.length(); i++) {
                JSONObject item = result.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                if (!item.optBoolean("canExchange", false)) {
                    continue;
                }
                long deadline = item.optLong("exchangeDeadline", 0);
                if (deadline > 0 && deadline <= now) {
                    continue;
                }
                if (!"TO_RECEIVE".equals(item.optString("state", ""))) {
                    continue;
                }
                String name = item.optString("name", "");
                String deadlineStr = deadline > 0
                        ? new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(new java.util.Date(deadline))
                        : "";
                SesameCreditLog.task("乐游记待领奖励::" + name, "乐游记待领奖励[" + name + "]",
                        Log.Bucket.PENDING,
                        (deadlineStr.isEmpty() ? "" : deadlineStr + "过期，") + "快来兑换吧~（需手动兑换）");
            }
            Status.flagToday("SesameTravelogue::queryExchangeAward");
        } catch (Throwable t) {
            Log.err(TAG, "乐游记待领奖励检查 err:", t);
        }
    }

    /** 当前游玩状态（脚本 function w）：首页 → 非进行中时自动选奖一次 → 再刷新。 */
    private TravelogueState getTravelogueState() {
        try {
            String indexResp = SesameTravelogueRpcCall.index(travelogueSsoToken);
            JSONObject idx = parseTravelogueResp(indexResp);
            if (idx == null) {
                travelogueStopReason = "首页拉取失败：" + SesameCreditLog.messageOfRaw(indexResp);
                travelogueFailRaw = indexResp == null ? "" : indexResp;
                travelogueFailApi = "index";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                travelogueForwardFailed = true;
                return null;
            }
            String nodeState = optTravelogueStr(idx, "nodeState");
            if (!"PLAYING".equals(nodeState)) {
                // 自动选奖是无开关开通面：弹窗轮抑制（选了乐游记也不代开通），
                // 记待处理请手动选奖；非弹窗轮照旧自动选奖
                if (popupRound() || !autoSelectTravelogueAward()) {
                    travelogueStopReason = "TO_OPEN".equals(nodeState)
                            ? "请手动选择城市奖品" : "未知游戏状态[" + nodeState + "]，需手动处理";
                    SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                    travelogueNeedsManual = true;
                    return null;
                }
                indexResp = SesameTravelogueRpcCall.index(travelogueSsoToken);
                idx = parseTravelogueResp(indexResp);
                if (idx == null) {
                    travelogueStopReason = "选奖后首页拉取失败：" + SesameCreditLog.messageOfRaw(indexResp);
                    travelogueFailRaw = indexResp == null ? "" : indexResp;
                    travelogueFailApi = "index";
                    SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                    travelogueForwardFailed = true;
                    return null;
                }
                nodeState = optTravelogueStr(idx, "nodeState");
                if (!"PLAYING".equals(nodeState)) {
                    travelogueStopReason = "选奖后仍非进行中[" + nodeState + "]，需手动处理";
                    SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                    travelogueNeedsManual = true;
                    return null;
                }
            }
            JSONObject playing = optTravelogueObj(idx, "playingIndexResult");
            if (playing == null) {
                playing = idx;
            }
            String playingId = playing.optString("playingId", "");
            JSONObject userPoints = optTravelogueObj(idx, "userPointsInfo");
            if (playingId.isEmpty() || userPoints == null) {
                travelogueStopReason = "首页未返回游玩记录或用户信息";
                travelogueFailRaw = indexResp == null ? "" : indexResp;
                travelogueFailApi = "index";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                travelogueForwardFailed = true;
                return null;
            }
            int points = userPoints.optInt("points", 0);
            int consume = userPoints.optInt("singleConsumePoints", 5);
            if (consume <= 0) {
                consume = 5;
            }
            if (points < consume) {
                travelogueStopReason = "芝麻粒不足（剩" + points + "颗，每次需" + consume + "颗）";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                return null;
            }
            String currentSiteId = playing.optString("currentSiteId", "");
            String siteName = "";
            JSONObject site = null;
            JSONArray sites = playing.optJSONArray("playingSites");
            if (sites != null) {
                for (int i = 0; i < sites.length(); i++) {
                    JSONObject s = sites.optJSONObject(i);
                    if (s != null && currentSiteId.equals(s.optString("siteId", ""))) {
                        site = s;
                        break;
                    }
                }
            }
            if (site != null) {
                siteName = site.optString("siteName", "");
            }
            if (siteName.isEmpty()) {
                JSONObject awardInfo = playing.optJSONObject("awardInfo");
                if (awardInfo != null) {
                    siteName = awardInfo.optString("name", "");
                }
            }
            if (siteName.isEmpty()) {
                JSONObject city = playing.optJSONObject("playingCity");
                if (city != null) {
                    siteName = city.optString("cityName", "");
                }
            }
            if (siteName.isEmpty()) {
                siteName = "未知站点";
            }
            int siteUsed = site != null ? site.optInt("siteUsedPoints", -1) : -1;
            if (siteUsed < 0) {
                siteUsed = playing.optInt("usedPoints", 0);
            }
            int siteUnlock = site != null ? site.optInt("siteUnlockPoints", -1) : -1;
            if (siteUnlock < 0) {
                siteUnlock = playing.optInt("unlockPoints", 0);
            }
            TravelogueState st = new TravelogueState();
            st.playingId = playingId;
            st.points = points;
            st.consumePoints = consume;
            st.siteName = siteName;
            st.siteUsedPoints = siteUsed;
            st.siteUnlockPoints = siteUnlock;
            return st;
        } catch (Throwable t) {
            travelogueStopReason = "游玩状态查询异常（" + t.getClass().getSimpleName() + "）";
            travelogueForwardFailed = true;
            Log.err(TAG, "乐游记游玩状态 err:", t);
            return null;
        }
    }

    /** 自动选奖（脚本 function v，本轮只跑一次）：查奖励 → 选第一个奖品。 */
    private boolean autoSelectTravelogueAward() {
        if (travelogueAwardSelected) {
            return false;
        }
        travelogueAwardSelected = true;
        try {
            String awardResp = SesameTravelogueRpcCall.queryAward(travelogueSsoToken);
            JSONObject awardJo = parseTravelogueResp(awardResp);
            if (awardJo == null) {
                SesameCreditLog.runtime("乐游记自动选奖查询无有效返回（过程）："
                        + SesameCreditLog.messageOfRaw(awardResp));
                return false;
            }
            JSONArray cityList = optTravelogueArr(awardJo, "cityList");
            if (cityList == null || cityList.length() == 0) {
                SesameCreditLog.runtime("乐游记自动选奖无城市列表（过程）");
                return false;
            }
            JSONArray awardList = optTravelogueArr(awardJo, "awardList");
            if (awardList == null || awardList.length() == 0) {
                SesameCreditLog.runtime("乐游记自动选奖无奖品列表（过程）");
                return false;
            }
            JSONObject award = awardList.optJSONObject(0);
            if (award == null) {
                SesameCreditLog.runtime("乐游记自动选奖奖品数据异常（过程）");
                return false;
            }
            String awardId = award.optString("awardId", "");
            if (awardId.isEmpty()) {
                SesameCreditLog.runtime("乐游记自动选奖奖品无 awardId（过程）");
                return false;
            }
            String chooseResp = SesameTravelogueRpcCall.chooseAwardPlay(travelogueSsoToken, awardId);
            if (chooseResp == null || chooseResp.isEmpty()) {
                SesameCreditLog.runtime("乐游记自动选奖请求无响应（过程）");
                return false;
            }
            JSONObject currentCity = optTravelogueObj(awardJo, "currentCity");
            String cityName = currentCity == null ? "" : currentCity.optString("cityName", "");
            SesameCreditLog.runtime("乐游记自动选择[" + cityName + "-" + award.optString("name", "") + "]（过程）");
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "乐游记自动选奖 err:", t);
            return false;
        }
    }

    /** 切换城市（脚本 function r）：挑当日次数最少的未完成城市，次数满 10 的跳过。 */
    private boolean switchTravelogueCity(String currentPlayingId) {
        try {
            String listResp = SesameTravelogueRpcCall.listParticipatePlayingRecord(travelogueSsoToken);
            JSONObject listJo = parseTravelogueResp(listResp);
            if (listJo == null) {
                travelogueStopReason = "切换城市列表拉取失败：" + SesameCreditLog.messageOfRaw(listResp);
                travelogueFailRaw = listResp == null ? "" : listResp;
                travelogueFailApi = "listParticipatePlayingRecord";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                travelogueForwardFailed = true;
                return false;
            }
            JSONArray records = optTravelogueArr(listJo, "result");
            if (records == null || records.length() == 0) {
                travelogueStopReason = "今日所有城市次数均已满";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                return false;
            }
            JSONObject best = null;
            int bestCount = Integer.MAX_VALUE;
            String currentCityName = "";
            for (int i = 0; i < records.length(); i++) {
                JSONObject rec = records.optJSONObject(i);
                if (rec == null) {
                    continue;
                }
                String pid = rec.optString("playingId", "");
                if (pid.isEmpty()) {
                    continue;
                }
                if (pid.equals(currentPlayingId)) {
                    currentCityName = rec.optString("cityName", "");
                    if (currentCityName.isEmpty()) {
                        currentCityName = rec.optString("cityId", "");
                    }
                    continue;
                }
                if (travelogueVisitedThisRun.contains(pid)) {
                    continue;
                }
                if (limitFlagToday("SesameTravelogue::doneCity::" + pid)) {  // 每日次数标记强制不绕
                    continue;
                }
                int todayCount = 0;
                JSONObject extend = rec.optJSONObject("extend");
                if (extend != null) {
                    todayCount = extend.optInt("todayForwardCount", 0);
                    // 非当天的计数不算
                    String lastDate = extend.optString("lastPlayingForwardDate", "");
                    if (!lastDate.isEmpty() && !isTodayDate(lastDate)) {
                        todayCount = 0;
                    }
                }
                if (todayCount >= TRAVELOGUE_DAILY_PER_CITY) {
                    continue;
                }
                if (todayCount < bestCount) {
                    bestCount = todayCount;
                    best = rec;
                }
            }
            if (best == null) {
                travelogueStopReason = "今日所有城市次数均已满";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                return false;
            }
            String newPid = best.optString("playingId", "");
            String changeResp = SesameTravelogueRpcCall.changeCurPlayingRecord(travelogueSsoToken, newPid);
            if (changeResp == null || changeResp.isEmpty()) {
                travelogueStopReason = "切换城市请求无响应";
                travelogueFailRaw = "";
                travelogueFailApi = "changeCurPlayingRecord";
                SesameCreditLog.runtime("乐游记" + travelogueStopReason + "（过程）");
                travelogueForwardFailed = true;
                return false;
            }
            String newCityName = best.optString("cityName", "");
            if (newCityName.isEmpty()) {
                newCityName = best.optString("cityId", "");
            }
            SesameCreditLog.runtime("乐游记切换城市[" + (currentCityName.isEmpty() ? "未知" : currentCityName)
                    + "->" + (newCityName.isEmpty() ? "未知" : newCityName) + "]（过程）");
            travelogueVisitedThisRun.add(newPid);
            return true;
        } catch (Throwable t) {
            travelogueStopReason = "切换城市异常（" + t.getClass().getSimpleName() + "）";
            travelogueForwardFailed = true;
            Log.err(TAG, "乐游记切换城市 err:", t);
            return false;
        }
    }

    /** lastPlayingForwardDate 是否今天（时间戳毫秒或 yyyy-MM-dd 都认）。 */
    private boolean isTodayDate(String lastDate) {
        if (lastDate == null || lastDate.isEmpty()) {
            return false;
        }
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault());
            String today = fmt.format(new java.util.Date());
            if (lastDate.length() >= 10 && lastDate.substring(0, 10).equals(today)) {
                return true;
            }
            try {
                long ms = Long.parseLong(lastDate);
                return fmt.format(new java.util.Date(ms)).equals(today);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 前进进度日志（脚本主循环里的进度行）。 */
    private void logTravelogueProgress(TravelogueState state, JSONObject forwardJo) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("乐游记进度[").append(state.siteName).append("-")
                    .append(state.siteUsedPoints + state.consumePoints).append("/")
                    .append(state.siteUnlockPoints > 0 ? state.siteUnlockPoints : "?")
                    .append("]剩[").append(state.points - state.consumePoints).append("颗]");
            JSONObject eventInfo = forwardJo.optJSONObject("eventInfo");
            if (eventInfo != null) {
                JSONObject eventAward = eventInfo.optJSONObject("eventAwardInfo");
                if (eventAward != null) {
                    String awardName = eventAward.optString("name", "");
                    if (!awardName.isEmpty()) {
                        sb.append("获得[").append(awardName).append("]");
                    }
                }
            }
            JSONObject awardInfo = forwardJo.optJSONObject("awardInfo");
            if (awardInfo != null) {
                String awardName = awardInfo.optString("name", "");
                if (!awardName.isEmpty()) {
                    sb.append("获得[").append(awardName).append("]");
                }
            }
            SesameCreditLog.runtime(sb.toString() + "（过程）");
        } catch (Throwable t) {
            Log.err(TAG, "乐游记进度日志 err:", t);
        }
    }

    /**
     * 弹窗浏览任务（脚本 function x）：predone → 等浏览秒数 → done。
     * <p>同一任务一轮内重复达上限（脚本上限 3 次）即跳过；BROWSE_EXTERNAL_PAGE 只等不等 done。
     */
    private TravelogueTaskResult doTravelogueBrowseTask(JSONObject forwardResp, Map<String, Integer> dedup) {
        String browseTitle = "未知任务";
        try {
            JSONObject task = forwardResp.optJSONObject("taskPopupInfo");
            if (task == null) {
                return new TravelogueTaskResult(true, null);
            }
            long taskId = task.optLong("taskId", 0);
            String taskType = task.optString("taskType", "");
            String title = task.optString("taskTitle", "");
            if (title.isEmpty()) {
                title = String.valueOf(taskId);
            }
            if (title.isEmpty()) {
                title = "未知任务";
            }
            browseTitle = title;
            if (taskId <= 0) {
                travelogueBrowseOutcome(title, 1, "任务无有效 taskId", task.toString(), "taskPopupInfo");
                SesameCreditLog.runtime("乐游记任务[" + title + "]无有效 taskId（过程）");
                return new TravelogueTaskResult(false, null);
            }
            if (taskType == null || !taskType.contains("BROWSE_")) {
                travelogueBrowseOutcome(title, 2, "暂不支持任务类型[" + taskType + "]", null, null);
                SesameCreditLog.runtime("乐游记暂不支持任务[" + title + "][" + taskType + "]（过程）");
                return new TravelogueTaskResult(false, null);
            }
            String playingId = forwardResp.optString("playingId", "");
            String progress = forwardResp.optString("currentSiteProgress", "");
            String dedupKey = playingId + "|" + progress + "|" + taskId;
            int count = dedup.getOrDefault(dedupKey, 0) + 1;
            dedup.put(dedupKey, count);
            if (count > 3) {
                travelogueBrowseOutcome(title, 3, "同一任务重复达上限，本轮停", null, null);
                SesameCreditLog.runtime("乐游记任务[" + title + "]重复达上限（过程）");
                return new TravelogueTaskResult(false, null);
            }
            String taskDesc = task.optString("taskDescription", "");
            String predoneResp = SesameTravelogueRpcCall.predone(taskId);
            if (predoneResp == null || predoneResp.isEmpty()) {
                travelogueBrowseOutcome(title, 1, "浏览登记请求无响应", "", "predone");
                SesameCreditLog.runtime("乐游记任务[" + title + "]浏览登记请求无响应（过程）");
                return new TravelogueTaskResult(false, null);
            }
            int waitSecs = parseBrowseSeconds(null, title + taskDesc);
            if (waitSecs <= 0) {
                String detailResp = SesameTravelogueRpcCall.queryUserTaskDetail(taskId);
                JSONObject detailJo = parseTravelogueResp(detailResp);
                if (detailJo == null) {
                    travelogueBrowseOutcome(title, 1,
                            "浏览秒数查询无有效返回：" + SesameCreditLog.messageOfRaw(detailResp),
                            detailResp == null ? "" : detailResp, "queryUserTaskDetail");
                    SesameCreditLog.runtime("乐游记任务[" + title + "]浏览秒数查询失败（过程）");
                    return new TravelogueTaskResult(false, null);
                }
                waitSecs = parseBrowseSeconds(detailJo, title);
            }
            if (waitSecs > 0) {
                TimeUtil.sleep(waitSecs * 1000L);
            }
            if ("BROWSE_EXTERNAL_PAGE".equals(taskType)) {
                // 外部页只等够秒数、不调 done：完成与否没回执，记待处理
                travelogueBrowseOutcome(title, 3, "外部页已等够浏览秒数，无完成回执待确认", null, null);
                SesameCreditLog.runtime("乐游记任务[" + title + "]外部页已等够秒数（过程）");
                return new TravelogueTaskResult(true, String.valueOf(taskId));
            }
            String doneResp = SesameTravelogueRpcCall.done(taskId);
            if (doneResp == null || doneResp.isEmpty()) {
                travelogueBrowseOutcome(title, 1, "浏览完成请求无响应", "", "done");
                SesameCreditLog.runtime("乐游记任务[" + title + "]浏览完成请求无响应（过程）");
                return new TravelogueTaskResult(false, null);
            }
            travelogueBrowseOutcome(title, 0, "浏览完成", null, null);
            SesameCreditLog.runtime("乐游记任务[" + title + "]浏览完成（过程）");
            return new TravelogueTaskResult(true, String.valueOf(taskId));
        } catch (Throwable t) {
            travelogueBrowseOutcome(browseTitle, 1,
                    "浏览任务异常（" + t.getClass().getSimpleName() + "），本轮结果未确认", "", "doTravelogueBrowseTask");
            Log.err(TAG, "乐游记浏览任务 err:", t);
            return new TravelogueTaskResult(false, null);
        }
    }

    /**
     * 浏览秒数（脚本 function y）：服务端 taskData.browseTime 优先（有则用），
     * 否则从任务文案里取“(\d+)秒”，都没有默认 5 秒，上限 60 秒。
     */
    private int parseBrowseSeconds(JSONObject detailJo, String text) {
        double fromServer = Double.NaN;
        if (detailJo != null) {
            JSONObject taskData = optTravelogueObj(detailJo, "taskData");
            if (taskData != null) {
                fromServer = taskData.optDouble("browseTime", Double.NaN);
            }
        }
        int fromText = 5;
        if (text != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*秒").matcher(text);
            if (m.find()) {
                try {
                    fromText = Integer.parseInt(m.group(1));
                } catch (Throwable ignored) {
                }
            }
        }
        double v = Double.isFinite(fromServer) ? fromServer : fromText;
        if (v > 60) {
            v = 60;
        }
        if (v < 0) {
            v = 0;
        }
        return (int) v;
    }

    private static class TravelogueState {
        String playingId;
        int points;
        int consumePoints;
        String siteName;
        int siteUsedPoints;
        int siteUnlockPoints;
    }

    private static class TravelogueTaskResult {
        final boolean ok;
        final String taskId;

        TravelogueTaskResult(boolean ok, String taskId) {
            this.ok = ok;
            this.taskId = taskId;
        }
    }

    /** 从 questionVo 里 defensive 提取选项文本（回包有才有，没有返回空表不预设字段） */
    private static java.util.List<String> quizOptions(JSONObject qVo) {
        java.util.List<String> options = new java.util.ArrayList<>();
        if (qVo == null) return options;
        for (String key : new String[]{"options", "answerList", "answers", "optionList", "labels"}) {
            JSONArray arr = qVo.optJSONArray(key);
            if (arr == null || arr.length() == 0) continue;
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.opt(i);
                String text = "";
                if (item instanceof String) {
                    text = (String) item;
                } else if (item instanceof JSONObject) {
                    JSONObject o = (JSONObject) item;
                    for (String k : new String[]{"answerContent", "content", "title", "text", "label"}) {
                        text = o.optString(k, "");
                        if (!text.isEmpty()) break;
                    }
                }
                if (!text.isEmpty() && !options.contains(text)) options.add(text);
            }
            if (!options.isEmpty()) break;
        }
        return options;
    }

    /**
     * 芝麻分任务处理（每日问答、公益任务、芭芭农场施肥等）
     */
    private void handleGrowthGuideTasks() {
        try {
            JSONObject jo = new JSONObject(AntSesameCreditRpcCall.queryHome());
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("攒芝麻分任务", "攒芝麻分任务", "攒芝麻分任务 · 首页查询",
                        "queryHome", jo, "本轮攒芝麻分任务跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(jo), "");
                return;
            }
            JSONObject root = new JSONObject(AntSesameCreditRpcCall.queryGrowthBehaviorToDoList());
            if (!SesameCreditLog.resultCodeOk(root)) {
                SesameCreditLog.fail("攒芝麻分任务", "攒芝麻分任务", "攒芝麻分任务 · 任务列表查询",
                        "queryGrowthBehaviorToDoList", root, "本轮攒芝麻分任务跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(root), "");
                return;
            }
            
            // 待处理任务列表：XR GrowthTask.js [7] 读 fulfillmentBehaviorToDoList，不是 toDoList
            //（实包 clone-1203-1122 #444：两列表都在顶层，toDoList 23 条、fulfillment 22 条，内容不同；
            // 项结构完全相同，下游读 behaviorId/title/status/subTitle 不受影响）——0.1988 D-8
            JSONArray toDoList = root.optJSONArray("fulfillmentBehaviorToDoList");
            int toDoCount = toDoList == null ? 0 : toDoList.length();
            if (toDoList == null || toDoCount == 0) {
                SesameCreditLog.task("攒芝麻分任务", Log.Bucket.SKIPPED, "无待处理任务");
                return;
            }

            boolean anyGrowth = false;
            for (int i = 0; i < toDoList.length(); i++) {
                JSONObject task = toDoList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                
                String behaviorId = task.optString("behaviorId", "");
                String title = task.optString("title", "");
                String status = task.optString("status", "");
                String subTitle = task.optString("subTitle", "");
                
                // 公益类任务（待领取）
                if ("wait_receive".equals(status)) {
                    anyGrowth = true;
                    String openResp = AntSesameCreditRpcCall.openBehaviorCollect(behaviorId);
                    JSONObject openJo = new JSONObject(openResp);
                    String growthKey = "攒芝麻分::" + (behaviorId.isEmpty() ? title : behaviorId);
                    if (SesameCreditLog.resultCodeOk(openJo)) {
                        SesameCreditLog.task(growthKey, "攒芝麻分[" + title + "]",
                                Log.Bucket.SUCCESS, "任务领取完成");
                    } else {
                        SesameCreditLog.fail(growthKey, "攒芝麻分[" + title + "]",
                                "攒芝麻分[" + title + "] · 任务领取", "openBehaviorCollect",
                                openJo, "本轮领取失败，下轮再试",
                                SesameCreditLog.expectedBusiness(openJo), "任务=" + title);
                    }
                    continue;
                }
                
                // 每日问答
                if ("meiriwenda".equals(behaviorId) && "wait_doing".equals(status)) {
                    anyGrowth = true;
                    if (subTitle.contains("今日已参与")) {
                        SesameCreditLog.task("芝麻分每日答题", Log.Bucket.SKIPPED,
                                subTitle + "，跳过答题");
                        continue;
                    }

                    // 查询题目
                    JSONObject quizJo = new JSONObject(AntSesameCreditRpcCall.queryDailyQuiz(behaviorId));
                    JSONObject data = SesameCreditLog.success(quizJo) ? quizJo.optJSONObject("data") : null;
                    JSONObject qVo = data == null ? null : data.optJSONObject("questionVo");
                    JSONObject rightAnswer = qVo == null ? null : qVo.optJSONObject("rightAnswer");
                    if (rightAnswer == null) {
                        SesameCreditLog.fail("芝麻分每日答题", "芝麻分每日答题",
                                "芝麻分每日答题 · 查询题目", "queryDailyQuiz", quizJo,
                                "本轮答题跳过，下轮再试",
                                SesameCreditLog.expectedBusiness(quizJo), "");
                        continue;
                    }
                    
                    long bizDate = data.optLong("bizDate", 0L);
                    String questionId = qVo.optString("questionId", "");
                    String questionContent = qVo.optString("questionContent", "");
                    String answerId = rightAnswer.optString("answerId", "");
                    String answerContent = rightAnswer.optString("answerContent", "");
                    
                    if (bizDate <= 0 || questionId.isEmpty() || answerId.isEmpty()) {
                        SesameCreditLog.failRaw("芝麻分每日答题", "芝麻分每日答题",
                                "芝麻分每日答题 · 解析题目", "queryDailyQuiz", "MISSING_QUIZ_FIELDS",
                                "题目缺少 bizDate/questionId/answerId，本轮不提交",
                                quizJo.toString(), "本轮答题跳过，下轮再试", false, "");
                        continue;
                    }

                    // 答法不变（服务端 rightAnswer），只把题干/选项/正确答案落本地题库记来源
                    io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.recordKnown(
                            questionContent, quizOptions(qVo), answerContent, "芝麻分每日问答");

                    // 提交答案
                    JSONObject pushJo = new JSONObject(AntSesameCreditRpcCall.pushDailyQuizAnswer(behaviorId, bizDate, answerId, questionId, "RIGHT"));
                    if (SesameCreditLog.resultCodeOk(pushJo)) {
                        SesameCreditLog.runtime("芝麻分每日答题题目："
                                + StringUtil.truncate(questionContent, 200)
                                + " | 答案=" + StringUtil.truncate(answerContent, 200)
                                + (subTitle.isEmpty() ? "" : " | " + subTitle) + "（过程）");
                        SesameCreditLog.task("芝麻分每日答题", Log.Bucket.SUCCESS, "答案已提交");
                    } else {
                        SesameCreditLog.fail("芝麻分每日答题", "芝麻分每日答题",
                                "芝麻分每日答题 · 提交答案", "pushDailyQuizAnswer", pushJo,
                                "本轮提交失败，下轮再试",
                                SesameCreditLog.expectedBusiness(pushJo), "");
                    }
                }

                // 视频问答：按 XR（GrowthTask.js）先查题再提交——queryDailyQuiz 从支付宝服务端取真题与正确答案，
                // 不再写死 question3/A/本地毫秒；与每日问答（meiriwenda）同一套路
                if ("shipingwenda".equals(behaviorId) && "wait_doing".equals(status)) {
                    anyGrowth = true;
                    // 查询题目
                    JSONObject quizJo = new JSONObject(AntSesameCreditRpcCall.queryDailyQuiz(behaviorId));
                    JSONObject data = SesameCreditLog.success(quizJo) ? quizJo.optJSONObject("data") : null;
                    JSONObject qVo = data == null ? null : data.optJSONObject("questionVo");
                    if (qVo == null) {
                        SesameCreditLog.fail("芝麻分视频问答", "芝麻分视频问答",
                                "芝麻分视频问答 · 查询题目", "queryDailyQuiz", quizJo,
                                "本轮答题跳过，下轮再试",
                                SesameCreditLog.expectedBusiness(quizJo), "");
                        continue;
                    }

                    // 按 XR（GrowthTask.js）：rightAnswer 为空时不跳过，照样提交，
                    // answerId 填 undefined（JS 里拼进 JSON 后就是字面量 "undefined"），
                    // 由服务端决定拒不拒绝；先照 XR 的做法，观察服务端回包再定
                    JSONObject rightAnswer = qVo.optJSONObject("rightAnswer");
                    String answerId = (rightAnswer == null) ? "undefined" : rightAnswer.optString("answerId", "");
                    String answerContent = (rightAnswer == null) ? "" : rightAnswer.optString("answerContent", "");

                    long bizDate = data.optLong("bizDate", 0L);
                    String questionId = qVo.optString("questionId", "");
                    String questionContent = qVo.optString("questionContent", "");

                    if (bizDate <= 0 || questionId.isEmpty() || answerId.isEmpty()) {
                        SesameCreditLog.failRaw("芝麻分视频问答", "芝麻分视频问答",
                                "芝麻分视频问答 · 解析题目", "queryDailyQuiz", "MISSING_QUIZ_FIELDS",
                                "题目缺少 bizDate/questionId/answerId，本轮不提交",
                                quizJo.toString(), "本轮答题跳过，下轮再试", false, "");
                        continue;
                    }

                    // 同每日问答只落库记来源；rightAnswer 为空时只记题干、不臆造答案
                    if (!answerContent.isEmpty()) {
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.recordKnown(
                                questionContent, quizOptions(qVo), answerContent, "芝麻分视频问答");
                    } else {
                        io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.recordSourceOnly(
                                questionContent, "芝麻分视频问答");
                    }

                    // 提交答案
                    jo = new JSONObject(AntSesameCreditRpcCall.pushDailyQuizAnswer(behaviorId, bizDate, answerId, questionId, "RIGHT"));

                    if (SesameCreditLog.resultCodeOk(jo)) {
                        SesameCreditLog.runtime("芝麻分视频问答题目："
                                + StringUtil.truncate(questionContent, 200)
                                + " | 答案=" + StringUtil.truncate(answerContent, 200)
                                + (subTitle.isEmpty() ? "" : " | " + subTitle) + "（过程）");
                        SesameCreditLog.task("芝麻分视频问答", Log.Bucket.SUCCESS, "答案已提交");
                    } else {
                        SesameCreditLog.fail("芝麻分视频问答", "芝麻分视频问答",
                                "芝麻分视频问答 · 提交答案", "pushDailyQuizAnswer", jo,
                                "本轮提交失败，下轮再试",
                                SesameCreditLog.expectedBusiness(jo), "");
                    }
                }

                // 芭芭农场施肥
                if ("babanongchang_7d".equals(behaviorId) && "wait_doing".equals(status)) {
                    anyGrowth = true;
                    
                    // 获取WUA
                    String wua = new AntOrchard().getWua();
                    String source = "DNHZ_NC_zhimajingnangSF";
                    
                    JSONObject spreadManureData = new JSONObject(AntOrchardRpcCall.orchardSpreadManure("main", false, wua));
                    
                    if (!"100".equals(spreadManureData.optString("resultCode"))) {
                        SesameCreditLog.fail("攒芝麻分::babanongchang_7d", "芭芭农场施肥[" + title + "]",
                                "芭芭农场施肥 · 施肥请求", "orchardSpreadManure", spreadManureData,
                                "本轮施肥失败，下轮再试",
                                SesameCreditLog.expectedBusiness(spreadManureData), "任务=" + title);
                        continue;
                    }

                    String taobaoDataStr = spreadManureData.optString("taobaoData", "");
                    if (taobaoDataStr.isEmpty()) {
                        SesameCreditLog.failRaw("攒芝麻分::babanongchang_7d", "芭芭农场施肥[" + title + "]",
                                "芭芭农场施肥 · 解析施肥响应", "orchardSpreadManure", "MISSING_TAOBAO_DATA",
                                "施肥响应缺少 taobaoData", spreadManureData.toString(),
                                "本轮施肥结果未确认，下轮再试", false, "任务=" + title);
                        continue;
                    }

                    JSONObject spreadTaobaoData = new JSONObject(taobaoDataStr);

                    JSONObject currentStage = spreadTaobaoData.optJSONObject("currentStage");
                    if (currentStage == null) {
                        SesameCreditLog.failRaw("攒芝麻分::babanongchang_7d", "芭芭农场施肥[" + title + "]",
                                "芭芭农场施肥 · 解析施肥响应", "orchardSpreadManure", "MISSING_CURRENT_STAGE",
                                "施肥响应缺少 currentStage", spreadManureData.toString(),
                                "本轮施肥结果未确认，下轮再试", false, "任务=" + title);
                        continue;
                    }

                    String stageText = currentStage.optString("stageText", "");
                    JSONObject statistics = spreadTaobaoData.optJSONObject("statistics");
                    int dailyAppWateringCount = statistics == null ? 0 : statistics.optInt("dailyAppWateringCount", 0);

                    // 施肥只出一行最终结果（原 farm+other 两专项双写已合并）
                    SesameCreditLog.task("攒芝麻分::babanongchang_7d", "芭芭农场施肥[" + title + "]",
                            Log.Bucket.SUCCESS,
                            "已施肥" + dailyAppWateringCount + "次"
                                    + (stageText.isEmpty() ? "" : "[" + stageText + "]"));
                }
            }
            if (!anyGrowth) {
                // 列表里没有本模块会做的（待领/问答/施肥之外都是真人行为任务）
                SesameCreditLog.task("攒芝麻分任务", Log.Bucket.SKIPPED,
                        "列表里无可自动做的任务");
            }
        }
        catch (Throwable e) {
            Log.err(TAG, "攒芝麻分任务 err:", e);
        }
    }

    /**
     * 6005 进度球：查 + 收（0.1988 P0-2，按 XR GrowthTask.js [7] 偏移 212–675）。
     * <p>之前读 totalWaitProcessVO.totalProgressIdList——真实响应里根本没有这个字段，
     * totalWait==null 直接 return，进度球一次都收不到。XR 读顶层 newProgressBallIds，
     * 领取体是空 ballIdList + hitExperiment + newProgressBallIds（实包 midnight-1203 #185/#186）。
     */
    public static void queryAndCollect() {
        try {
            // 1. 查询进度球状态
            String queryResp = AntSesameCreditRpcCall.queryScoreProgress();
            if (queryResp == null || queryResp.isEmpty()) {
                SesameCreditLog.failRaw("芝麻分进度球", "芝麻分进度球", "芝麻分进度球 · 查询",
                        "queryScoreProgress", "EMPTY_RESPONSE", "进度球查询无响应", queryResp,
                        "本轮进度球跳过，下轮再试", false, "");
                return;
            }

            JSONObject json = new JSONObject(queryResp);

            // 检查 success（静默判定，整包只进诊断）
            if (!SesameCreditLog.success(json)) {
                SesameCreditLog.fail("芝麻分进度球", "芝麻分进度球", "芝麻分进度球 · 查询",
                        "queryScoreProgress", json, "本轮进度球跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(json), "");
                return;
            }

            // XR 读顶层 newProgressBallIds（字符串 ID 数组）；没有就是本轮无球可收
            JSONArray idList = json.optJSONArray("newProgressBallIds");
            if (idList == null || idList.length() == 0) {
                SesameCreditLog.task("芝麻分进度球", Log.Bucket.SKIPPED, "本轮无球可收");
                return;
            }

            String collectResp = AntSesameCreditRpcCall.collectProgressBall(idList);
            if (collectResp == null) {
                SesameCreditLog.failRaw("芝麻分进度球", "芝麻分进度球", "芝麻分进度球 · 收取",
                        "collectProgressBall", "EMPTY_RESPONSE", "进度球收取无响应", collectResp,
                        "本轮收取失败，下轮再试", false, "球数=" + idList.length());
                return;
            }

            // XR 日志：收取[维度名+进度~百分比%~当前/目标]，社会/经济两个维度用顿号连接
            JSONObject collectJson = new JSONObject(collectResp);
            StringBuilder log = new StringBuilder("收取[");
            int collectedSocial = collectJson.optInt("collectedSocialProgress", 0);
            int collectedEconomic = collectJson.optInt("collectedEconomicProgress", 0);
            if (collectedSocial > 0) {
                JSONObject social = collectJson.optJSONObject("socialDimension");
                appendProgressBallLog(log, social, collectedSocial);
            }
            if (collectedEconomic > 0) {
                if (collectedSocial > 0) {
                    log.append('、');
                }
                JSONObject economic = collectJson.optJSONObject("economicDimension");
                appendProgressBallLog(log, economic, collectedEconomic);
            }
            log.append(']');
            if (collectedSocial > 0 || collectedEconomic > 0) {
                // 收取量取收取回包，服务端确认才计收益
                Log.addReward("社会进度", collectedSocial);
                Log.addReward("经济进度", collectedEconomic);
                SesameCreditLog.task("芝麻分进度球", Log.Bucket.SUCCESS, log.toString());
            } else {
                // 查到有球却一颗没收成，是失败不是跳过
                SesameCreditLog.failRaw("芝麻分进度球", "芝麻分进度球", "芝麻分进度球 · 收取",
                        "collectProgressBall", SesameCreditLog.codeOf(collectJson),
                        "查到" + idList.length() + "颗进度球却一颗没收成："
                                + SesameCreditLog.messageOf(collectJson),
                        collectResp, "本轮收取失败，下轮再试",
                        SesameCreditLog.expectedBusiness(collectJson), "球数=" + idList.length());
            }
        }
        catch (JSONException e) {
            SesameCreditLog.task("芝麻分进度球", Log.Bucket.FAILED,
                    "进度球响应解析异常，本轮结果未确认");
            Log.err(TAG, "芝麻分进度球解析 err:", e);
        }
        catch (Exception e) {
            SesameCreditLog.task("芝麻分进度球", Log.Bucket.FAILED,
                    "进度球异常（" + e.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "芝麻分进度球 err:", e);
        }
    }

    /** 进度球日志一段：维度名+进度~百分比%~当前/目标（XR [7] 的拼法）。 */
    private static void appendProgressBallLog(StringBuilder log, JSONObject dimension, int collected) {
        if (dimension == null) {
            return;
        }
        String name = dimension.optString("dimensionName", "");
        double current = dimension.optDouble("currentProgress", 0);
        double target = dimension.optDouble("targetProgress", 0);
        double pct = target > 0 ? current / target * 100 : 0;
        log.append(name).append('+').append(collected).append('~')
                .append(String.format(java.util.Locale.US, "%.2f", pct)).append("%~")
                .append(formatJsNumber(current)).append('/').append(formatJsNumber(target));
    }

    /** 按 JS 数字转字符串的习惯显示：整数不带 .0。 */
    private static String formatJsNumber(double v) {
        if (v == Math.floor(v) && !Double.isInfinite(v)) {
            return String.valueOf((long) v);
        }
        return String.valueOf(v);
    }

    /**
     * 主列表单遍（P1-3，XR SesameSeeds.js L [10] 一遍的本体）：重拉列表、逐条上报。
     * 返回本遍有无进展（任一 reportSesameTask 返回 true）；拉表失败返回 false。
     * reported/beforeComplete 跨遍累计，回读校验在全部遍跑完后由调用方做一次。
     */
    private boolean collectSesamePass(LinkedHashMap<String, String> reported,
            LinkedHashMap<String, Integer> beforeComplete) {
        try {
            JSONObject jo;
            jo = new JSONObject(AntSesameCreditRpcCall.CreditAccumulateStrategyRpcManager());
            TimeUtil.sleep(300);
            if (!SesameCreditLog.resultCodeOk(jo) || !jo.has("data")) {
                SesameCreditLog.fail("芝麻粒任务", "芝麻粒任务", "芝麻粒任务 · 任务列表查询",
                        "CreditAccumulateStrategyRpcManager", jo,
                        "本轮芝麻粒任务跳过，下轮再试", SesameCreditLog.expectedBusiness(jo), "");
                return false;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.has("toCompleteVOS")) {
                SesameCreditLog.failRaw("芝麻粒任务", "芝麻粒任务", "芝麻粒任务 · 任务列表查询",
                        "CreditAccumulateStrategyRpcManager", "MISSING_TO_COMPLETE_VOS",
                        "任务列表响应缺少 toCompleteVOS", jo.toString(),
                        "本轮芝麻粒任务跳过，下轮再试", false, "");
                return false;
            }
            JSONArray toCompleteVOS = data.getJSONArray("toCompleteVOS");
            if (toCompleteVOS.length() == 0 && reported.isEmpty()) {
                SesameCreditLog.task("芝麻粒任务", Log.Bucket.SKIPPED, "无待完成任务");
            }
            boolean passProgress = false;
            boolean anyNonCompleted = false;
            for (int i = 0; i < toCompleteVOS.length(); i++) {
                JSONObject toCompleteVO = toCompleteVOS.getJSONObject(i);
                String taskTitle = toCompleteVO.has("title") ? toCompleteVO.getString("title") : "未知任务";
                //黑名单任务跳过
                if (MemberCreditSesameTaskList.getValue().contains(taskTitle)) {
                    anyNonCompleted = true;
                    taskOnce("芝麻粒::" + taskTitle, "芝麻粒任务[" + taskTitle + "]",
                            Log.Bucket.SKIPPED, "在黑名单");
                    continue;
                }

                boolean finishFlag = toCompleteVO.optBoolean("finishFlag", false);
                String actionText = toCompleteVO.optString("actionText", "");

                // 已完成不逐个报跳过（日志规范 2026-12-23）；本轮刚上报的回读定论不受影响
                if (finishFlag || "已完成".equals(actionText)) {
                    continue;
                }
                anyNonCompleted = true;

                if (!toCompleteVO.has("templateId") || toCompleteVO.optString("templateId", "").isEmpty()) {
                    // P2-2（XR SesameSeeds.js O [14]）：无模板广告任务走 adtask finish，恒计进展
                    if (reportNoTemplateAdTask(toCompleteVO, taskTitle, "芝麻粒::")) {
                        passProgress = true;
                    }
                    continue;
                }

                String taskTemplateId = toCompleteVO.getString("templateId");
                int needCompleteNum = toCompleteVO.has("needCompleteNum") ? toCompleteVO.getInt("needCompleteNum") : 1;
                int completedNum = toCompleteVO.optInt("completedNum", 0);
                // 今日已上报且回读确认状态没推进：不再重复上报（次日再试），避免每轮刷同一批
                if (limitFlagToday("AntSesameCredit::sesame::" + taskTitle)) {  // 停试标记强制不绕
                    if (!reported.containsKey(taskTemplateId)) {
                        taskOnce("芝麻粒::" + taskTitle, "芝麻粒任务[" + taskTitle + "]",
                                Log.Bucket.PENDING, "今日已上报未推进，次日再试");
                    }
                    continue;
                }

                // 上报被受理 ≠ 任务完成：无论走到哪一步都登记回读，真实状态一律以回读为准
                String recordId = activeSesameRecordId(data, taskTemplateId);
                if (recordId == null) {
                    taskOnce("芝麻粒::" + taskTitle, "芝麻粒任务[" + taskTitle + "]",
                            Log.Bucket.PENDING, "进行中记录校验未通过，本轮跳过");
                    continue;
                }
                if (!reportSesameTask(toCompleteVO, taskTitle, taskTemplateId, recordId, false)) {
                    if (sesameReportBucket != null) {
                        reportSesameOutcome("芝麻粒::" + taskTitle, "芝麻粒任务[" + taskTitle + "]");
                    }
                    continue;
                }
                reported.put(taskTemplateId, taskTitle);
                passProgress = true;
                beforeComplete.put(taskTemplateId, completedNum);
                
                jo = new JSONObject(AntSesameCreditRpcCall.queryCreditFeedback());
                TimeUtil.sleep(300);
                if (!SesameCreditLog.resultCodeOk(jo)) {
                    // 反馈查询失败归当前任务定论（回读时合并），不拆反馈查询辅助键
                    sesameFeedbackFailRaw = jo.toString();
                    sesameFeedbackFailDetail = "奖励反馈查询失败：" + SesameCreditLog.messageOf(jo);
                    SesameCreditLog.runtime("芝麻粒任务[" + taskTitle + "]"
                            + sesameFeedbackFailDetail + "（过程）");
                    return false;
                }
                sesameFeedbackFailRaw = "";
                sesameFeedbackFailDetail = "";
                JSONArray ja = jo.getJSONArray("creditFeedbackVOS");
                for (int j = 0; j < ja.length(); j++) {
                    jo = ja.getJSONObject(j);
                    if (!"UNCLAIMED".equals(jo.getString("status"))) {
                        continue;
                    }
                    //String title = jo.getString("title");
                    String creditFeedbackId = jo.getString("creditFeedbackId");
                    String potentialSize = jo.getString("potentialSize");
                    jo = new JSONObject(AntSesameCreditRpcCall.collectCreditFeedback(creditFeedbackId));
                    TimeUtil.sleep(300);
                    if (SesameCreditLog.resultCodeOk(jo)) {
                        // 领取成功确认收益；任务定论等回读合并一行，不先报成功再覆盖
                        SesameCreditLog.runtime("芝麻粒任务[" + taskTitle + "]领取奖励[芝麻粒*"
                                + potentialSize + "]（过程）");
                        sesameClaimFailDetail.remove(taskTitle);
                        sesameClaimFailRaw.remove(taskTitle);
                        try {
                            long amount = Long.parseLong(potentialSize.trim());
                            Log.addReward("芝麻粒", amount);
                            sesameClaimedReward.merge(taskTitle, amount, Long::sum);
                        } catch (Throwable ignored) { }
                    } else {
                        sesameClaimFailDetail.put(taskTitle,
                                "奖励领取失败：" + SesameCreditLog.messageOf(jo));
                        sesameClaimFailRaw.put(taskTitle, jo.toString());
                        SesameCreditLog.runtime("芝麻粒任务[" + taskTitle + "]"
                                + sesameClaimFailDetail.get(taskTitle) + "（过程）");
                    }
                }
            }
            if (!anyNonCompleted && toCompleteVOS.length() > 0 && reported.isEmpty()) {
                SesameCreditLog.task("芝麻粒任务", Log.Bucket.SKIPPED, "无可做任务");
            }
            return passProgress;
        } catch (Throwable t) {
            Log.err(TAG, "芝麻粒任务单遍 err:", t);
            return false;
        }
    }

    /**
     * 芝麻粒主列表（签到在调用方先跑）。返回是否走到可一键收取：
     * 首页查询失败/未开通/异常时 false，调用方不再跑一键收取（与拆分前
     * 提前 return 跳过炼金任务与一键收取一致；炼金任务现独立分发，
     * 不受本返回值影响）。
     */
    private boolean collectSesame() {
        finalLineOnce.clear();
        sesameClaimedReward.clear();
        sesameClaimFailDetail.clear();
        sesameClaimFailRaw.clear();
        sesameFeedbackFailRaw = "";
        sesameFeedbackFailDetail = "";
        try {
            JSONObject jo = new JSONObject(AntSesameCreditRpcCall.queryHome());
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("芝麻粒任务", "芝麻粒任务", "芝麻粒任务 · 芝麻信用首页查询",
                        "queryHome", jo, "本轮芝麻粒任务跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(jo), "");
                return false;
            }
            JSONObject entrance = jo.getJSONObject("entrance");
            if (!entrance.optBoolean("openApp")) {
                SesameCreditLog.task("芝麻粒任务", Log.Bucket.SKIPPED, "芝麻信用未开通");
                return false;
            }
            
            // P1-3（XR L [10]）：一遍有进展且深度 <3 即重拉再跑；深度从 0 起
            LinkedHashMap<String, String> reported = new LinkedHashMap<>();
            LinkedHashMap<String, Integer> beforeComplete = new LinkedHashMap<>();
            boolean hasProgress = collectSesamePass(reported, beforeComplete);
            int depth = 0;
            while (hasProgress && depth < 3) {
                depth++;
                hasProgress = collectSesamePass(reported, beforeComplete);
            }
            // 回读校验：上报被受理不等于任务完成，按服务端最新完成度判定，日志只写真实结果
            if (!reported.isEmpty()) {
                TimeUtil.sleep(500);
                JSONObject freshJo = new JSONObject(AntSesameCreditRpcCall.CreditAccumulateStrategyRpcManager());
                LinkedHashMap<String, String> freshProgress = new LinkedHashMap<>();
                boolean freshOk = false;
                if (SesameCreditLog.resultCodeOk(freshJo) && freshJo.has("data")) {
                    JSONArray freshList = freshJo.getJSONObject("data").optJSONArray("toCompleteVOS");
                    freshOk = true;
                    if (freshList != null) {
                        for (int k = 0; k < freshList.length(); k++) {
                            JSONObject vo = freshList.getJSONObject(k);
                            String tid = vo.optString("templateId", "");
                            if (tid.isEmpty()) {
                                continue;
                            }
                            int need = vo.has("needCompleteNum") ? vo.getInt("needCompleteNum") : 1;
                            if (vo.optBoolean("finishFlag", false) || "已完成".equals(vo.optString("actionText", ""))) {
                                freshProgress.put(tid, "DONE");
                            } else {
                                freshProgress.put(tid, vo.optInt("completedNum", 0) + "/" + need);
                            }
                        }
                    }
                }
                if (!freshOk && !SesameCreditLog.expectedBusiness(freshJo)) {
                    SesameCreditLog.diagnose("芝麻粒任务 · 回读校验",
                            "CreditAccumulateStrategyRpcManager",
                            SesameCreditLog.codeOf(freshJo),
                            "回读校验未执行：" + SesameCreditLog.messageOf(freshJo),
                            freshJo.toString(), "已上报任务记待处理，下轮再核对",
                            false, "", "", "");
                }
                for (Map.Entry<String, String> entry : reported.entrySet()) {
                    String tid = entry.getKey();
                    String title = entry.getValue();
                    String display = "芝麻粒任务[" + title + "]";
                    String claimFail = sesameClaimFailDetail.get(title);
                    Integer before = beforeComplete.get(tid);
                    int beforeNum = before == null ? 0 : before;
                    if (!freshOk) {
                        // 上报被受理但没校验成：待处理，不沿用上报时的乐观结论
                        SesameCreditLog.task("芝麻粒::" + title, display, Log.Bucket.PENDING,
                                "已上报，回读校验未执行" + claimedSuffix(title)
                                        + (claimFail == null ? "" : "；" + claimFail));
                        continue;
                    }
                    String progress = freshProgress.get(tid);
                    if (progress == null || "DONE".equals(progress)) {
                        String doneDetail = progress == null ? "已不在待完成列表" : "已标记完成";
                        if (claimFail != null || !sesameFeedbackFailDetail.isEmpty()) {
                            String pendingDetail = doneDetail + "，但"
                                    + (claimFail != null ? claimFail : sesameFeedbackFailDetail)
                                    + claimedSuffix(title);
                            SesameCreditLog.task("芝麻粒::" + title, display,
                                    Log.Bucket.PENDING, pendingDetail);
                            String raw = claimFail != null
                                    ? sesameClaimFailRaw.get(title) : sesameFeedbackFailRaw;
                            if (!SesameCreditLog.expectedRaw(raw)) {
                                SesameCreditLog.diagnose(display + " · 奖励领取",
                                        claimFail != null ? "collectCreditFeedback" : "queryCreditFeedback",
                                        SesameCreditLog.codeOfRaw(raw), pendingDetail, raw,
                                        "奖励待领取，下轮再试", false, "任务=" + title, "", "");
                            }
                        } else {
                            SesameCreditLog.task("芝麻粒::" + title, display,
                                    Log.Bucket.SUCCESS, doneDetail + claimedSuffix(title));
                        }
                        continue;
                    }
                    int slash = progress.indexOf('/');
                    int nowNum = slash <= 0 ? 0 : Integer.parseInt(progress.substring(0, slash));
                    int needNum = slash <= 0 ? 1 : Integer.parseInt(progress.substring(slash + 1));
                    if (nowNum <= beforeNum) {
                        SesameCreditLog.task("芝麻粒::" + title, display, Log.Bucket.PENDING,
                                "上报未生效，仍为(" + progress + "天)，今日不再重试"
                                        + claimedSuffix(title));
                        Status.flagToday("AntSesameCredit::sesame::" + title);
                        // 这类任务服务端要求真实参与（push 的 promiseActivityExtCheck 校验），自动完成不了：
                        // 走"连续命中确认"（累计 3 次才真拉黑），避免把服务端异步未落状态的正常任务一次误杀
                        if (AutoMemberCreditSesameTaskList.getValue()) {
                            MessageUtil.MarkTaskBlackListConfirm("AntSesameCredit", "MemberCreditSesameTaskList", "芝麻粒任务", title);
                        }
                    } else if (nowNum >= needNum) {
                        SesameCreditLog.task("芝麻粒::" + title, display, Log.Bucket.SUCCESS,
                                "进度(" + progress + "天)" + claimedSuffix(title));
                    } else {
                        // 多天任务：今天只推进一份，剩下的留给次日
                        SesameCreditLog.task("芝麻粒::" + title, display, Log.Bucket.SUCCESS,
                                "进度(" + progress + "天)，剩余次日继续" + claimedSuffix(title));
                        Status.flagToday("AntSesameCredit::sesame::" + title);
                    }
                }
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "芝麻粒领取 err:", t);
            return false;
        }
    }

    /**
     * 芝麻粒一键收取：芝麻粒领取的末段（炼金任务独立分发插在主列表与
     * 本段之间时，本轮炼金任务的奖励随本段一起领，与拆分前一致）。
     * 只随芝麻粒领取跑，单选炼金任务不顺带一键收取。
     */
    private void collectAllSesameFeedback() {
        try {
            JSONObject jo;
            jo = new JSONObject(AntSesameCreditRpcCall.queryCreditFeedback());
            TimeUtil.sleep(300);
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("芝麻粒一键收取", "芝麻粒一键收取",
                        "芝麻粒一键收取 · 反馈查询", "queryCreditFeedback", jo,
                        "本轮一键收取跳过，下轮再试", SesameCreditLog.expectedBusiness(jo), "");
                return;
            }
            JSONArray creditFeedbackVOS = jo.getJSONArray("creditFeedbackVOS");
            if (creditFeedbackVOS.length() == 0) {
                SesameCreditLog.task("芝麻粒一键收取", Log.Bucket.SKIPPED, "无待领取反馈");
            } else {
                jo = new JSONObject(AntSesameCreditRpcCall.collectAllCreditFeedback());
                if (SesameCreditLog.resultCodeOk(jo)) {
                    String resultCode = jo.optString("resultCode");
                    // 一键收取回包只有 resultCode、没有粒数：只记任务，粒数以逐条领取的为准
                    SesameCreditLog.task("芝麻粒一键收取", Log.Bucket.SUCCESS,
                            "一键收取完成" + (resultCode.isEmpty() ? "" : "（" + resultCode + "）")
                                    + "，粒数以逐条领取为准");
                } else {
                    SesameCreditLog.fail("芝麻粒一键收取", "芝麻粒一键收取",
                            "芝麻粒一键收取 · 一键收取", "collectAllCreditFeedback", jo,
                            "本轮收取失败，下轮再试", SesameCreditLog.expectedBusiness(jo), "");
                }
            }

        }
        catch (Throwable t) {
            Log.err(TAG, "芝麻粒领取 err:", t);
        }
    }

    /**
     * 0.1880：炼金页攒粒任务执行（此前只同步标题进黑名单候选、从未执行）。
     * 拉炼金页列表（version=alchemy，与 initSesameTaskListMap 同一个查询），逐条走与主列表
     * 同一套 join→游戏引擎→完成流程（reportSesameTask，P1-2）；游戏引擎做完即判完成。
     * 本轮不做回读校验：下轮拉列表时任务消失即完成、仍在即重试（与主列表次日再试一致）。
     */
    /**
     * 炼金页单遍（P1-3，XR L [10] 一遍的本体）：重拉炼金列表、逐条上报。
     * 返回本遍有无进展（上报数 > 0）；拉表失败返回 false。reportedTitles 跨遍累计，
     * 当日停试标志与重拉核对在全部遍跑完后由调用方做一次。
     */
    private boolean collectAlchemyGrainTasksPass(List<String> reportedTitles) {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.alchemyQueryTasks());
            TimeUtil.sleep(300);
            if (!SesameCreditLog.resultCodeOk(jo) || !jo.has("data")) {
                SesameCreditLog.fail("炼金页任务", "炼金页任务", "炼金页任务 · 任务列表查询",
                        "alchemyQueryTasks", jo, "本轮炼金页任务跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(jo), "");
                return false;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.has("toCompleteVOS")) {
                SesameCreditLog.failRaw("炼金页任务", "炼金页任务", "炼金页任务 · 任务列表查询",
                        "alchemyQueryTasks", "MISSING_TO_COMPLETE_VOS",
                        "任务列表响应缺少 toCompleteVOS", jo.toString(),
                        "本轮炼金页任务跳过，下轮再试", false, "");
                return false;
            }
            JSONArray toCompleteVOS = data.getJSONArray("toCompleteVOS");
            if (toCompleteVOS.length() == 0 && reportedTitles.isEmpty()) {
                SesameCreditLog.task("炼金页任务", Log.Bucket.SKIPPED, "无待完成任务");
            }
            int attempted = 0;
            int reported = 0;
            boolean anyNonCompleted = false;
            for (int i = 0; i < toCompleteVOS.length(); i++) {
                JSONObject toCompleteVO = toCompleteVOS.getJSONObject(i);
                String taskTitle = toCompleteVO.has("title") ? toCompleteVO.getString("title") : "未知任务";
                if (MemberCreditSesameTaskList.getValue().contains(taskTitle)) {
                    anyNonCompleted = true;
                    taskOnce("炼金任务::" + taskTitle, "炼金任务[" + taskTitle + "]",
                            Log.Bucket.SKIPPED, "在黑名单");
                    continue;
                }
                boolean finishFlag = toCompleteVO.optBoolean("finishFlag", false);
                String actionText = toCompleteVO.optString("actionText", "");
                if (finishFlag || "已完成".equals(actionText)) {
                    // 已完成不逐个报跳过（日志规范 2026-12-23）
                    continue;
                }
                anyNonCompleted = true;
                if (!toCompleteVO.has("templateId") || toCompleteVO.optString("templateId", "").isEmpty()) {
                    // P2-2（XR SesameSeeds.js O [14]）：无模板广告任务走 adtask finish，恒计进展
                    attempted++;
                    if (reportNoTemplateAdTask(toCompleteVO, taskTitle, "炼金任务::")) {
                        reported++;
                    }
                    continue;
                }
                String taskTemplateId = toCompleteVO.getString("templateId");
                if (limitFlagToday("AntSesameCredit::alchemy::" + taskTitle)) {  // 停试标记强制不绕
                    if (!reportedTitles.contains(taskTitle)) {
                        taskOnce("炼金任务::" + taskTitle, "炼金任务[" + taskTitle + "]",
                                Log.Bucket.PENDING, "今日已上报，次日再试");
                    }
                    continue;
                }
                attempted++;
                String recordId = activeSesameRecordId(data, taskTemplateId);
                if (recordId == null) {
                    taskOnce("炼金任务::" + taskTitle, "炼金任务[" + taskTitle + "]",
                            Log.Bucket.PENDING, "进行中记录校验未通过，本轮跳过");
                    continue;
                }
                if (!reportSesameTask(toCompleteVO, taskTitle, taskTemplateId, recordId, true)) {
                    if (sesameReportBucket != null) {
                        reportSesameOutcome("炼金任务::" + taskTitle, "炼金任务[" + taskTitle + "]");
                    }
                    continue;
                }
                reported++;
                reportedTitles.add(taskTitle);
                SesameCreditLog.runtime("炼金任务[" + taskTitle + "]已上报，待当轮核对（过程）");
            }
            if (!anyNonCompleted && toCompleteVOS.length() > 0 && reportedTitles.isEmpty()) {
                SesameCreditLog.task("炼金页任务", Log.Bucket.SKIPPED, "无可做任务");
            }
            SesameCreditLog.runtime("炼金页本轮待完成" + toCompleteVOS.length()
                    + "、尝试" + attempted + "、上报" + reported + "（过程汇总）");
            return reported > 0;
        } catch (Throwable t) {
            Log.err(TAG, "炼金页任务单遍 err:", t);
            return false;
        }
    }

    private void collectAlchemyGrainTasks() {
        // 独立分发时没有芝麻粒领取先清最终行去重集，残留会吞本轮最终行
        finalLineOnce.clear();
        try {
            // P1-3（XR L [10]）：一遍有进展且深度 <3 即重拉再跑；深度从 0 起
            List<String> reportedTitles = new ArrayList<>();
            boolean progress = collectAlchemyGrainTasksPass(reportedTitles);
            int depth = 0;
            while (progress && depth < 3) {
                depth++;
                progress = collectAlchemyGrainTasksPass(reportedTitles);
            }
            // 当日停试标志改到全部遍跑完后再设（本轮内的遍不被上一遍的标志挡住）
            for (String title : reportedTitles) {
                Status.flagToday("AntSesameCredit::alchemy::" + title);
            }
            // 0.1881：XR 的过关类任务一轮内完成（玩个倒水上报后 4.4 秒翻转、森林挪了个箭 24 秒内开宝箱），
            // 不跨轮。炼金页上报后当轮重拉列表核对（与主列表回读校验同款），当轮定成败。
            if (!reportedTitles.isEmpty()) {
                TimeUtil.sleep(500);
                JSONObject freshJo = new JSONObject(AntMemberRpcCall.alchemyQueryTasks());
                if (SesameCreditLog.resultCodeOk(freshJo) && freshJo.has("data")) {
                    JSONObject freshData = freshJo.getJSONObject("data");
                    Set<String> stillTodo = new HashSet<>();
                    if (freshData.has("toCompleteVOS")) {
                        JSONArray freshList = freshData.getJSONArray("toCompleteVOS");
                        for (int i = 0; i < freshList.length(); i++) {
                            JSONObject t = freshList.getJSONObject(i);
                            if (t.has("title")) {
                                stillTodo.add(t.getString("title"));
                            }
                        }
                    }
                    for (String title : reportedTitles) {
                        if (stillTodo.contains(title)) {
                            SesameCreditLog.task("炼金任务::" + title, "炼金任务[" + title + "]",
                                    Log.Bucket.PENDING, "已上报未完成，仍在待完成列表");
                        } else {
                            SesameCreditLog.task("炼金任务::" + title, "炼金任务[" + title + "]",
                                    Log.Bucket.SUCCESS, "已完成，当轮翻转");
                        }
                    }
                } else {
                    // 核对没跑成：已上报的都记待处理，不沿用上报时的乐观结论
                    if (!SesameCreditLog.expectedBusiness(freshJo)) {
                        SesameCreditLog.diagnose("炼金任务 · 当轮核对", "alchemyQueryTasks",
                                SesameCreditLog.codeOf(freshJo),
                                "核对未执行：" + SesameCreditLog.messageOf(freshJo),
                                freshJo.toString(), "已上报任务记待处理，下轮再核对",
                                false, "", "", "");
                    }
                    for (String title : reportedTitles) {
                        SesameCreditLog.task("炼金任务::" + title, "炼金任务[" + title + "]",
                                Log.Bucket.PENDING, "已上报，核对未执行");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "炼金页任务 err:", t);
        }
    }

    /**
     * P2-2（XR SesameSeeds.js O [14]）：无 templateId 的广告任务，
     * bizId 取 logExtMap.bizId 或 adTaskBizId，有 bizId 调 adtask finish；
     * XR 无论成败恒返 true 计本遍进展，mod 照此。
     */
    private boolean reportNoTemplateAdTask(JSONObject task, String taskTitle, String keyPrefix) {
        String display = (keyPrefix.startsWith("炼金") ? "炼金任务[" : "芝麻粒任务[") + taskTitle + "]";
        try {
            String bizId = "";
            JSONObject logExtMap = task == null ? null : task.optJSONObject("logExtMap");
            if (logExtMap != null) {
                bizId = logExtMap.optString("bizId", "");
            }
            if (bizId.isEmpty() && task != null) {
                bizId = task.optString("adTaskBizId", "");
            }
            if (bizId.isEmpty()) {
                taskOnce(keyPrefix + taskTitle, display, Log.Bucket.SKIPPED,
                        "无模板广告任务缺少 bizId，本轮不做");
            } else {
                JSONObject jo = new JSONObject(AntSesameCreditRpcCall.adTaskFinish(bizId));
                // adTaskFinish 成功形态 success=true/errCode=0，无 resultCode（2026-12-23 实证）
                if (jo.optBoolean("success") || SesameCreditLog.resultCodeOk(jo)) {
                    taskOnce(keyPrefix + taskTitle, display,
                            Log.Bucket.SUCCESS, "无模板广告任务完成");
                } else {
                    SesameCreditLog.fail(keyPrefix + taskTitle, display,
                            display + " · 无模板广告完成上报", "adTaskFinish", jo,
                            "本轮上报失败，下轮再试", SesameCreditLog.expectedBusiness(jo),
                            "任务=" + taskTitle);
                }
            }
        } catch (Throwable t) {
            SesameCreditLog.task(keyPrefix + taskTitle, display, Log.Bucket.FAILED,
                    "无模板广告任务异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "无模板广告任务 err:", t);
        }
        return true;
    }

    /**
     * 芝麻粒任务上报：joinActivity → 跳转回告（P1-1）→ 游戏引擎 → pushActivity（D-1：XR/gr/F 的芝麻组都不调
     * taskFeedback，流程是 join → 跳转/玩游戏 → push；mod 原先多发 taskFeedback
     * 且反馈不受理就不 push，导致做完的任务不算完成，已删）。
     * P1-2（XR N [12] → Q [17]）：join 后、push 前先走游戏引擎，引擎做完即判完成、不调 push。
     * join 因"存在进行中的记录"被拒时，刷新列表取本任务那条记录继续推完。
     * <p>返回任务是否完成（游戏引擎做完或 push 已发）；未发送 push 且引擎没做成的不计失败，也不登记回读。
     *
     * @param task 任务原始 JSON（取 actionUrl/gameAppId/needCompleteNum/completedNum/rewardAmount）
     * @param recordId 任务列表已给出的进行中记录，为空时才发 join
     * @param alchemy 炼金页任务为 true（join 追加 sceneCode alchemy），主列表任务为 false（join 不写 sceneCode）；D-5 按 XR
     */
    private boolean reportSesameTask(JSONObject task, String taskTitle, String taskTemplateId, String recordId, boolean alchemy) {
        sesameReportBucket = Log.Bucket.FAILED;
        sesameReportDetail = "上报未完成";
        sesameReportRaw = "";
        sesameReportApi = "reportSesameTask";
        String display = (alchemy ? "炼金任务[" : "芝麻粒任务[") + taskTitle + "]";
        try {
            if (StringUtil.isEmpty(recordId)) {
                JSONObject joinJo = new JSONObject(AntSesameCreditRpcCall.joinSesameTask(taskTemplateId, alchemy));
                TimeUtil.sleep(500);
                if (SesameCreditLog.resultCodeOk(joinJo)) {
                    JSONObject joinData = joinJo.optJSONObject("data");
                    recordId = joinData == null ? "" : joinData.optString("recordId", "");
                } else {
                    sesameReportDetail = "加入任务未成功：" + SesameCreditLog.messageOf(joinJo);
                    sesameReportRaw = joinJo.toString();
                    sesameReportApi = "joinSesameTask";
                    SesameCreditLog.runtime(display + sesameReportDetail + "，尝试沿用进行中的记录（过程）");
                    // 全局只允许一条进行中记录：刷新列表取本任务那条，取不到再回落到最近操作记录
                    if ("PROMISE_HAS_PROCESSING_TEMPLATE".equals(joinJo.optString("resultCode"))) {
                        JSONObject fresh = new JSONObject(AntSesameCreditRpcCall.queryAvailableSesameTask());
                        TimeUtil.sleep(300);
                        if (SesameCreditLog.resultCodeOk(fresh) && fresh.optJSONObject("data") != null) {
                            recordId = activeSesameRecordId(fresh.optJSONObject("data"), taskTemplateId);
                            if (recordId == null) {
                                sesameReportBucket = Log.Bucket.PENDING;
                                sesameReportDetail = "进行中记录校验未通过，本轮跳过";
                                return false;
                            }
                        } else {
                            SesameCreditLog.runtime(display + "刷新进行中记录失败："
                                    + SesameCreditLog.messageOf(fresh) + "（过程）");
                            SesameCreditLog.sample(display + "刷新进行中记录", fresh.toString());
                        }
                    }
                    if (StringUtil.isEmpty(recordId)) {
                        recordId = lastOperateRecordId(taskTemplateId);
                    }
                    if (!StringUtil.isEmpty(recordId)) {
                        SesameCreditLog.runtime(display + "沿用进行中的记录（过程）");
                    }
                }
            }
            String actionUrl = task == null ? "" : task.optString("actionUrl", "");
            String gameAppId = task == null ? "" : task.optString("gameAppId", "");
            String label = "[" + taskTitle + "]+" + (task == null ? "" : task.optString("rewardAmount", ""));
            // P1-1（XR SesameSeeds.js N [12]）：join 后、游戏引擎前先走跳转回告；
            // zml_eduka_renwu 走 MsgBroker isClick，其余走 handleTask(actionUrl)；
            // 回告成功即判完成、不调 push。actionUrl 无 sceneCode/token 时恒 false，
            // 行为与原来一致（2026-12-11 复检：芝麻游戏任务链接正是这种形态）。
            if ("zml_eduka_renwu".equals(taskTemplateId)) {
                JSONObject clickJo = new JSONObject(AntSesameCreditRpcCall.msgBrokerZhimaliClick());
                if (SesameCreditLog.resultCodeOk(clickJo)) {
                    // 回告受理只是过程，定论等回读合并一行
                    SesameCreditLog.runtime(display + "跳转回告已受理，待回读确认（过程）");
                    return true;
                }
                SesameCreditLog.runtime(display + "跳转回告未成功："
                        + SesameCreditLog.messageOf(clickJo) + "（过程）");
                SesameCreditLog.sample(display + "跳转回告", clickJo.toString());
            } else if (HandleTaskCall.handleTaskUrl(actionUrl)) {
                SesameCreditLog.runtime(display + "跳转回告已受理，待回读确认（过程）");
                return true;
            }
            // P1-2（XR SesameSeeds.js N [12] → Q [17]）：剩余次数 > 0 时先走游戏引擎；
            // 引擎做完即判完成、不调 push；引擎没做成（或不是游戏任务）才落到 push。
            // Q 不用 recordId，所以放在无记录早退之前；actionUrl 缺失时 Q 恒 false，
            // 行为与原来一致。
            int remaining = (task == null ? 1 : task.optInt("needCompleteNum", 1))
                    - (task == null ? 0 : task.optInt("completedNum", 0));
            if (remaining > 0) {
                if (MiniGameReporter.handleSesameGameTask(actionUrl, label, gameAppId, remaining)) {
                    SesameCreditLog.runtime(display + "游戏引擎完成，待回读确认（过程）");
                    return true;
                }
            }
            if (StringUtil.isEmpty(recordId)) {
                sesameReportBucket = Log.Bucket.PENDING;
                if (sesameReportRaw.isEmpty()) {
                    sesameReportDetail = "无可用记录，未发送完成上报";
                } else {
                    sesameReportDetail = sesameReportDetail + "，且无可用记录未发送完成上报";
                }
                SesameCreditLog.runtime(display + sesameReportDetail + "（过程）");
                return false;
            }

            // D-1：不调 taskFeedback（XR/gr/F 的芝麻组都没有这一步），join 后直接 push。
            JSONObject pushJo = new JSONObject(AntSesameCreditRpcCall.finishSesameTask(recordId, ""));
            TimeUtil.sleep(500);
            // g 门禁（XR SesameSeeds.js N [12]）：游戏时长类任务（有 gameAppId 且标题
            // 带浏览/观看/停留/体验/玩+时长）绕过芝麻粒NotIds 暂存，每轮都重试 push；
            // mod 对应保护：这类任务 push 被拒不进永久黑名单、不走自动拉黑标记。
            boolean gameDuration = !gameAppId.isEmpty()
                    && java.util.regex.Pattern.compile("(浏览|观看|停留|体验|玩)\\s*\\d+\\s*(秒|s|分钟|min)")
                            .matcher(label).find();
            // 黑名单检查原来挂在反馈回包上，taskFeedback 删掉后改挂 push 回包：
            // push 被服务端拒（“不支持rpc调用”等）时仍能拉黑，避免无限重试。
            if (!gameDuration) {
                MessageUtil.checkResultCodeAndMarkTaskBlackList("MemberCreditSesameTaskList", taskTitle, pushJo);
            }
            if ("ILLEGAL_ARGUMENT".equals(pushJo.optString("resultCode"))) {
                // 真实跳转类任务不可能自动完成，服务端固定拒 push：预期业务态，不进异常
                if (gameDuration) {
                    sesameReportDetail = "游戏时长类完成上报被拒，下轮重试（不拉黑）";
                } else if (AutoMemberCreditSesameTaskList.getValue()) {
                    MessageUtil.MarkTaskBlackListPermanent("AntSesameCredit", "MemberCreditSesameTaskList", "芝麻粒任务", taskTitle);
                    sesameReportDetail = "真实跳转类，无法自动完成，已加入永久黑名单";
                } else {
                    sesameReportDetail = "真实跳转类，无法自动完成";
                }
                SesameCreditLog.runtime(display + sesameReportDetail + "（过程）");
                // 真实跳转类做不了（已拉黑或下轮重试），计数里是跳过/待处理不是失败
                sesameReportBucket = gameDuration ? Log.Bucket.PENDING : Log.Bucket.SKIPPED;
                return false;
            }
            if (!SesameCreditLog.resultCodeOk(pushJo)) {
                SesameCreditLog.runtime(display + "完成上报被拒（"
                        + SesameCreditLog.messageOf(pushJo) + "），不影响回读完成判定（过程）");
                SesameCreditLog.sample(display + "完成上报被拒", pushJo.toString());
            } else {
                SesameCreditLog.runtime(display + "完成上报已受理，待回读确认（过程）");
            }
            return true;

        } catch (Throwable t) {
            sesameReportBucket = Log.Bucket.FAILED;
            sesameReportDetail = "上报异常（" + t.getClass().getSimpleName() + "），本轮结果未确认";
            sesameReportRaw = "";
            sesameReportApi = "reportSesameTask";
            Log.err(TAG, "芝麻粒任务上报 err:", t);
        }
        return false;
    }

    /**
     * 取回「最近一次操作任务」的 recordId：仅当它就是本任务且仍在进行中（finishFlag=false）时返回，否则 null。
     * <p>用途见 {@link #reportSesameTask}：join 被「存在进行中的生活记录」拒绝时，必须用原记录的 recordId 才能推完它。
     */
    private String lastOperateRecordId(String taskTemplateId) {
        try {
            JSONObject jo = new JSONObject(AntSesameCreditRpcCall.queryLastOperateTask());
            TimeUtil.sleep(300);
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.runtime("芝麻粒最近操作记录查询失败："
                        + SesameCreditLog.messageOf(jo) + "（过程）");
                SesameCreditLog.sample("芝麻粒最近操作记录查询", jo.toString());
                return null;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject vo = data == null ? null : data.optJSONObject("lastOperateTaskVO");
            if (vo == null || !taskTemplateId.equals(vo.optString("templateId", ""))) {
                return null;
            }
            if (vo.optBoolean("finishFlag", false)) {
                return null;
            }
            String recordId = vo.optString("recordId", "");
            return StringUtil.isEmpty(recordId) ? null : recordId;
        } catch (Throwable t) {
            Log.err(TAG, "芝麻粒最近操作记录 err:", t);
        }
        return null;
    }

    /**
     * 从任务列表取本任务进行中的记录：recordId 须为字符串且仍在进行中，同一任务出现多条不一致记录时返回 null。
     *
     * @return 进行中的 recordId；空串表示列表无本任务记录，null 表示列表数据可疑
     */
    private String activeSesameRecordId(JSONObject data, String taskTemplateId) {
        JSONObject daily = data.optJSONObject("dailyTaskListVO");
        JSONArray[] lists = {data.optJSONArray("toCompleteVOS"),
                daily == null ? null : daily.optJSONArray("waitCompleteTaskVOS"),
                daily == null ? null : daily.optJSONArray("waitJoinTaskVOS")};
        String recordId = "";
        for (JSONArray list : lists) {
            for (int i = 0; list != null && i < list.length(); i++) {
                JSONObject task = list.optJSONObject(i);
                if (task == null || !taskTemplateId.equals(task.optString("templateId", ""))) {
                    continue;
                }
                Object value = task.opt("recordId");
                if (value == null || JSONObject.NULL.equals(value) || "".equals(value)) {
                    continue;
                }
                boolean valid = value instanceof String && !((String) value).trim().isEmpty()
                        && Boolean.FALSE.equals(task.opt("finishFlag"))
                        && task.optInt("completedNum", 0) < task.optInt("needCompleteNum", 1)
                        && (recordId.isEmpty() || recordId.equals(value));
                if (!valid) {
                    SesameCreditLog.runtime("芝麻粒记录校验未通过[" + taskTemplateId + "]，跳过（过程）");
                    return null;
                }
                recordId = (String) value;
            }
        }
        return recordId;
    }

    // ================= 芝麻炼金（照 gr SesameAlchemy，只接炼金部分，不碰金豆） =================
    //
    // 注意：炼金签到 sceneCode 是 "alchemy"，与现有芝麻粒签到 sceneCode "zml"（CheckInTaskRpcManager）
    // 是两个不同的签到，必须分开接、分别去重；doSesameAlchemy 那个方法名有误导性，它只是 zml 签到。
    // 炼金次数/上限不写死，全部读 queryHome 响应（alchemyNum 剩余次数、alchemyDailyCap 每日上限）；
    // gr 注释称每次 5 粒/每日 25 次，XR 6008 描述称每次 6 粒/每天 30 次，以服务端下发的实际值为准。

    /** 炼金签到（✓ 独立分发）：每日签到，场景码 alchemy。 */
    private void runAlchemySign() {
        try {
            // 已签标记：✓炼金签到强制选中时绕过、照查服务端（status 兜底）
            if (doneToday("SesameAlchemy::alchemySign", sesameAlchemySign)) {
                SesameCreditLog.task("炼金签到", Log.Bucket.SKIPPED, "今日已签到");
            } else {
                if (alchemySign()) {
                    Status.flagToday("SesameAlchemy::alchemySign");
                }
                TimeUtil.sleep(500);
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻炼金 err:", t);
        }
    }

    /**
     * 消耗芝麻粒炼金（△ 独立分发，开关强制不绕）：限时补贴 + 炼金循环
     * + 阶段奖励。限时补贴/阶段奖励是免费领取面，其已处理标记在强制
     * 选中本项时按计划表绕过照查服务端；炼金消耗本身无当日标记，
     * 每轮按服务端次数/余额跑，开关关着整项不进。
     */
    private void runSesameAlchemy() {
        try {
            // 限时补贴任务（早/中/晚饭，时段内完成，跟随自动炼金执行）
            if (Status.hasFlagToday("SesameAlchemy::timeLimited")
                    && !ExecContext.forceBypassesDone("sesameAlchemy")) {
                SesameCreditLog.task("限时补贴", Log.Bucket.SKIPPED, "今日已处理");
            } else {
                if (timeLimitedTask()) {
                    Status.flagToday("SesameAlchemy::timeLimited");
                }
                TimeUtil.sleep(500);
            }
            doAlchemyLoop();

            // 阶段奖励（炼金次数达标后的次日礼包）
            if (Status.hasFlagToday("SesameAlchemy::stageAward")
                    && !ExecContext.forceBypassesDone("sesameAlchemy")) {
                SesameCreditLog.task("炼金阶段奖励", Log.Bucket.SKIPPED, "今日已处理");
            } else if (claimStageAward()) {
                Status.flagToday("SesameAlchemy::stageAward");
            }
        } catch (Throwable t) {
            Log.err(TAG, "芝麻炼金 err:", t);
        }
    }

    /**
     * 炼金每日签到：queryTaskLists(sceneCode=alchemy) 当日 CAN_COMPLETE 时 completeTask。
     *
     * @return true=已处理完（成功或无可签），false=本轮失败待重试
     */
    private boolean alchemySign() {
        try {
            JSONObject checkInJo = new JSONObject(AntSesameCreditRpcCall.alchemyQueryCheckIn("alchemy"));
            TimeUtil.sleep(500);
            if (!SesameCreditLog.resultCodeOk(checkInJo)) {
                SesameCreditLog.fail("炼金签到", "炼金签到", "炼金签到 · 查询",
                        "alchemyQueryCheckIn(alchemy)", checkInJo,
                        "本轮签到失败，下轮再试", SesameCreditLog.expectedBusiness(checkInJo), "");
                return false;
            }
            JSONObject data = checkInJo.optJSONObject("data");
            JSONObject currentDay = data == null ? null : data.optJSONObject("currentDateCheckInTaskVO");
            if (currentDay == null) {
                SesameCreditLog.task("炼金签到", Log.Bucket.SKIPPED, "无当日签到任务");
                return true;
            }
            String status = currentDay.optString("status");
            if (!"CAN_COMPLETE".equals(status)) {
                SesameCreditLog.task("炼金签到", Log.Bucket.SKIPPED,
                        "今日已签到或状态[" + status + "]不可签");
                return true;
            }
            String checkInDate = currentDay.optString("checkInDate");
            if (checkInDate.isEmpty()) {
                SesameCreditLog.failRaw("炼金签到", "炼金签到", "炼金签到 · 解析签到任务",
                        "alchemyQueryCheckIn(alchemy)", "MISSING_CHECK_IN_DATE",
                        "签到任务缺少 checkInDate，本轮不提交", checkInJo.toString(),
                        "本轮签到跳过，下轮再试", false, "");
                return true;
            }
            JSONObject completeJo = new JSONObject(AntSesameCreditRpcCall.zmCheckInCompleteTask(checkInDate, "alchemy"));
            TimeUtil.sleep(500);
            if (SesameCreditLog.resultCodeOk(completeJo)) {
                int num = 0;
                JSONObject prize = completeJo.optJSONObject("data");
                if (prize != null) {
                    num = prize.optInt("zmlNum", prize.optJSONObject("prize") != null ? prize.optJSONObject("prize").optInt("num", 0) : 0);
                    if (num == 0) {
                        num = prize.optInt("awardPoint", 0);
                    }
                }
                Log.addReward("芝麻粒", num);
                SesameCreditLog.task("炼金签到", Log.Bucket.SUCCESS,
                        num > 0 ? "签到获得" + num + "芝麻粒" : "签到完成，回包未带粒数");
                return true;
            }
            SesameCreditLog.fail("炼金签到", "炼金签到", "炼金签到 · 提交签到",
                    "zmCheckInCompleteTask(alchemy)", completeJo,
                    "本轮签到失败，下轮再试", SesameCreditLog.expectedBusiness(completeJo), "");
            return false;
        } catch (Throwable t) {
            SesameCreditLog.task("炼金签到", Log.Bucket.FAILED,
                    "签到异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "炼金签到 err:", t);
            return false;
        }
    }

    /**
     * 限时补贴任务（早/中/晚饭）：当天时段内 state=1 时 completeTask。
     *
     * @return true=已处理完（成功或无任务），false=本轮失败待重试
     */
    private boolean timeLimitedTask() {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.alchemyQueryTimeLimitedTask());
            TimeUtil.sleep(500);
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("限时补贴", "限时补贴", "限时补贴 · 查询",
                        "alchemyQueryTimeLimitedTask", jo, "本轮补贴跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(jo), "");
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject taskVO = data == null ? null : data.optJSONObject("timeLimitedTaskVO");
            if (taskVO == null || taskVO.optBoolean("tomorrow", false)) {
                SesameCreditLog.task("限时补贴", Log.Bucket.SKIPPED,
                        taskVO == null ? "无限时补贴任务" : "补贴为明日任务");
                return true;
            }
            int startHour = taskVO.optInt("startHour", -1);
            int endHour = taskVO.optInt("endHour", -1);
            int state = taskVO.optInt("state", 0);
            String templateId = taskVO.optString("templateId");
            if (templateId.isEmpty() || state != 1) {
                SesameCreditLog.task("限时补贴", Log.Bucket.SKIPPED,
                        "补贴状态[" + state + "]未到可领");
                return true;
            }
            // 仅在任务时段内提交（如晚饭补贴 19~21 时）
            int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            if (startHour >= 0 && endHour > startHour && (hour < startHour || hour >= endHour)) {
                SesameCreditLog.task("限时补贴", Log.Bucket.SKIPPED,
                        "不在补贴时段[" + startHour + "-" + endHour + "时]");
                return true;
            }
            String title = taskVO.optString("longTitle", taskVO.optString("shortTitle", "限时补贴"));
            JSONObject completeJo = new JSONObject(AntMemberRpcCall.alchemyCompleteTimeLimitedTask(templateId));
            TimeUtil.sleep(500);
            if (SesameCreditLog.resultCodeOk(completeJo)) {
                JSONObject completeData = completeJo.optJSONObject("data");
                // 收益只认 completeTask 响应 data.zmlNum；缺失时 queryTask 的 rewardAmount
                // 只是预告面额，未确认不计收益
                boolean awardConfirmed = completeData != null && completeData.has("zmlNum");
                int award = awardConfirmed ? completeData.optInt("zmlNum", 0)
                        : taskVO.optInt("rewardAmount", 0);
                if (awardConfirmed) {
                    Log.addReward("芝麻粒", award);
                }
                SesameCreditLog.task("限时补贴", "限时补贴[" + title + "]", Log.Bucket.SUCCESS,
                        awardConfirmed ? "获得" + award + "芝麻粒"
                                : "已领取，回包未带粒数（预告" + award + "芝麻粒未确认不计）");
            } else {
                SesameCreditLog.fail("限时补贴", "限时补贴[" + title + "]",
                        "限时补贴[" + title + "] · 领取", "alchemyCompleteTimeLimitedTask",
                        completeJo, "本轮领取失败，下轮再试",
                        SesameCreditLog.expectedBusiness(completeJo), "任务=" + title);
            }
            return true;
        } catch (Throwable t) {
            SesameCreditLog.task("限时补贴", Log.Bucket.FAILED,
                    "限时补贴异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "限时补贴 err:", t);
            return false;
        }
    }

    /**
     * 自动炼金：每轮检查（无当日标记），有剩余次数即循环炼金；
     * 按 XR（芝麻粒炼金.js）：不读体力、不因体力停，只按剩余次数和服务端响应走。
     * 体力只在起始日志里展示。满级（levelFull）时停止。
     */
    private void doAlchemyLoop() {
        long goldGot = 0;
        int done = 0;
        try {
            JSONObject home = new JSONObject(AntMemberRpcCall.alchemyQueryHome());
            TimeUtil.sleep(500);
            if (!SesameCreditLog.resultCodeOk(home)) {
                SesameCreditLog.fail("芝麻炼金", "芝麻炼金", "芝麻炼金 · 查询主页",
                        "alchemyQueryHome", home, "本轮未炼，下轮再试",
                        SesameCreditLog.expectedBusiness(home), "");
                return;
            }
            JSONObject data = home.optJSONObject("data");
            if (data == null) {
                SesameCreditLog.failRaw("芝麻炼金", "芝麻炼金", "芝麻炼金 · 查询主页",
                        "alchemyQueryHome", "MISSING_DATA", "炼金主页无数据，本轮未炼",
                        home.toString(), "本轮未炼，下轮再试", false, "");
                return;
            }
            int remaining = data.optInt("alchemyNum", 0);
            if (data.optBoolean("capReached", false)) {
                remaining = 0;
            }
            int dailyCap = data.optInt("alchemyDailyCap", 0);
            // 起始状态只记一次（XR 同款）：剩余次数/上限/等级/金币/体力；体力只展示，不做门
            int staminaCurrent = data.optInt("staminaCurrent", -1);
            int progress = data.optInt("alchemyProgress", -1);
            SesameCreditLog.runtime("芝麻炼金可炼[" + remaining + "次]"
                    + (dailyCap > 0 ? "，每日上限[" + dailyCap + "次]" : "")
                    + "，等级[lv" + data.optInt("currentLevel", 0)
                    + (progress >= 0 ? "-" + progress + "%" : "") + "]"
                    + "，金币余额[" + data.optLong("goldBalance", 0) + "]"
                    + (staminaCurrent >= 0 ? "，体力[" + staminaCurrent + "]" : "") + "（过程）");
            if (remaining <= 0) {
                SesameCreditLog.task("芝麻炼金", Log.Bucket.SKIPPED, "今日次数已用完，本轮未炼");
                return;
            }
            // 炼金前使用可用道具（如 BOTTLE 瓶子）
            useAlchemyItems();

            int levelUpCount = 0;
            String stopReason = "次数用完";
            JSONObject lastAlchemyFailJo = null;
            // 死循环保护：剩余次数 + 富余量
            int guard = remaining + 5;
            while (remaining > 0 && guard-- > 0) {
                JSONObject alchemyJo = new JSONObject(AntMemberRpcCall.doAlchemy());
                TimeUtil.sleep(500);
                if (!SesameCreditLog.resultCodeOk(alchemyJo)) {
                    stopReason = "服务端拒绝：" + SesameCreditLog.messageOf(alchemyJo);
                    lastAlchemyFailJo = alchemyJo;
                    break;
                }
                JSONObject alchemyData = alchemyJo.optJSONObject("data");
                if (alchemyData == null || !alchemyData.optBoolean("success", true)) {
                    stopReason = "服务端返回失败：" + SesameCreditLog.messageOf(alchemyJo);
                    lastAlchemyFailJo = alchemyJo;
                    break;
                }
                // 用响应的累计已炼次数回校剩余次数（炼金响应 .alchemyNum=累计，与 queryHome 语义相反），
                // 防止本地计数漂移（如用户在 App 内手动炼金插队消耗次数导致多发一次失败请求）
                if (dailyCap > 0 && alchemyData.has("alchemyNum")) {
                    int left = dailyCap - alchemyData.optInt("alchemyNum", 0);
                    if (left >= 0 && left < remaining) {
                        remaining = left;
                    }
                }
                // 本次炼金已发生，先计入（XR 也计入满级那一次），再判断满级停
                goldGot += alchemyData.optLong("goldNum", 0);
                done++;
                if (alchemyData.optBoolean("levelUp", false)) {
                    levelUpCount++;
                }
                remaining--;
                // 满级不再炼金（服务端可能仍下发剩余次数，继续炼无效）
                if (alchemyData.optBoolean("levelFull", false)) {
                    stopReason = "已满级";
                    break;
                }
            }
            // 炼金后重新查询主页拿最新状态（金币余额/等级/芝麻粒余额）
            JSONObject newHome = new JSONObject(AntMemberRpcCall.alchemyQueryHome());
            TimeUtil.sleep(500);
            if (SesameCreditLog.resultCodeOk(newHome) && newHome.optJSONObject("data") != null) {
                data = newHome.optJSONObject("data");
            } else {
                SesameCreditLog.runtime("芝麻炼金复查主页失败，沿用炼金前状态："
                        + SesameCreditLog.messageOf(newHome) + "（过程）");
                SesameCreditLog.sample("芝麻炼金复查主页", newHome.toString());
            }
            // 每轮都出一条最终结果（含 0 次），带停因；循环合并一个计数
            summaryAlchemy(data, done, goldGot, levelUpCount, stopReason, lastAlchemyFailJo);
        } catch (Throwable t) {
            if (done > 0) {
                Log.addReward("炼金金币", goldGot);
            }
            SesameCreditLog.task("芝麻炼金", done > 0 ? Log.Bucket.PARTIAL : Log.Bucket.FAILED,
                    (done > 0 ? "部分完成：已炼金" + done + "次获得" + goldGot + "金币后异常："
                            : "炼金异常：")
                            + t.getClass().getSimpleName() + "，本轮结果未确认");
            Log.err(TAG, "芝麻炼金循环 err:", t);
        }
    }

    /**
     * 使用炼金可用道具（queryAvailableItems bizScene=ALCHEMY，逐个 useItem）。
     */
    private void useAlchemyItems() {
        String currentKey = "炼金道具";
        String currentDisplay = "炼金道具";
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.alchemyQueryAvailableItems());
            TimeUtil.sleep(500);
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("炼金道具", "炼金道具", "炼金道具 · 查询",
                        "alchemyQueryAvailableItems", jo, "本轮不用道具，炼金照常",
                        SesameCreditLog.expectedBusiness(jo), "");
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONArray items = data == null ? null : data.optJSONArray("items");
            if (items == null) {
                SesameCreditLog.failRaw("炼金道具", "炼金道具", "炼金道具 · 查询",
                        "alchemyQueryAvailableItems", "MISSING_ITEMS",
                        "道具查询响应缺少 items", jo.toString(),
                        "本轮不用道具，炼金照常", false, "");
                return;
            }
            if (items.length() == 0) {
                SesameCreditLog.task("炼金道具", Log.Bucket.SKIPPED, "无可用道具");
                return;
            }
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String itemId = item.optString("itemId");
                String itemType = item.optString("itemType");
                if (itemId.isEmpty()) {
                    continue;
                }
                currentKey = "炼金道具::" + itemId;
                currentDisplay = "炼金道具[" + itemType + "]";
                JSONObject useJo = new JSONObject(AntMemberRpcCall.alchemyUseItem(itemId, itemType));
                TimeUtil.sleep(500);
                if (SesameCreditLog.resultCodeOk(useJo)) {
                    SesameCreditLog.task(currentKey, currentDisplay,
                            Log.Bucket.SUCCESS, "使用完成");
                } else {
                    SesameCreditLog.fail(currentKey, currentDisplay,
                            currentDisplay + " · 使用道具", "alchemyUseItem", useJo,
                            "本轮该道具未用上，炼金照常",
                            SesameCreditLog.expectedBusiness(useJo), "道具=" + itemType);
                }
            }
        } catch (Throwable t) {
            SesameCreditLog.task(currentKey, currentDisplay, Log.Bucket.FAILED,
                    "道具异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "炼金道具 err:", t);
        }
    }

    /**
     * 炼金概况输出：每轮一条日志带炼金次数/产出/等级/余额/停因；0 次也出（不再静默）。
     */
    private void summaryAlchemy(JSONObject data, int done, long goldGot, int levelUpCount,
                                String stopReason, JSONObject lastFailJo) {
        try {
            if (data == null) {
                return;
            }
            long goldBalance = data.optLong("goldBalance", 0);
            int level = data.optInt("currentLevel", 0);
            long zmlBalance = data.optLong("zmlBalance", 0);
            int finishCount = data.optInt("finishAlchemyCount", 0);
            String detail = "炼金" + done + "次，获得" + goldGot + "金币，今日累计" + finishCount + "次"
                    + (levelUpCount > 0 ? "，升级" + levelUpCount + "级→lv" + level : "")
                    + "，金币余额" + goldBalance + "，芝麻粒余额" + zmlBalance
                    + (stopReason == null || stopReason.isEmpty() ? "" : "，停因[" + stopReason + "]");
            // 金币逐次取炼金回包 goldNum，服务端确认才计；循环合并一个计数，
            // 炼过又被服务端拒记部分完成，不拆上报辅助键
            Log.addReward("炼金金币", goldGot);
            boolean serverStopped = stopReason != null && stopReason.startsWith("服务端");
            if (done > 0 && !serverStopped) {
                SesameCreditLog.task("芝麻炼金", Log.Bucket.SUCCESS, detail);
            } else {
                String failDetail = (done > 0 ? "部分完成：" : "") + detail;
                boolean expected = lastFailJo != null && SesameCreditLog.expectedBusiness(lastFailJo);
                if (expected) {
                    Log.reportTask("芝麻炼金", Log.Bucket.FAILED);
                } else {
                    SesameCreditLog.task("芝麻炼金", Log.Bucket.FAILED, failDetail);
                }
                if (lastFailJo != null) {
                    SesameCreditLog.diagnose("芝麻炼金 · 炼金请求", "doAlchemy",
                            SesameCreditLog.codeOf(lastFailJo), failDetail,
                            lastFailJo.toString(), "本轮停炼金，下轮再试", expected,
                            "", "", "");
                }
            }
        } catch (Throwable t) {
            SesameCreditLog.task("芝麻炼金", Log.Bucket.FAILED,
                    "炼金汇总异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "芝麻炼金汇总 err:", t);
        }
    }

    /**
     * 炼金阶段奖励：queryEntryList 中 ALCHEMY_STAGE_REWARD.awardAvailable 时 claimAward。
     *
     * @return true=已处理完（成功或无可领），false=本轮失败待重试
     */
    private boolean claimStageAward() {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.alchemyQueryEntryList());
            TimeUtil.sleep(500);
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("炼金阶段奖励", "炼金阶段奖励", "炼金阶段奖励 · 查询",
                        "alchemyQueryEntryList", jo, "本轮阶段奖励跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(jo), "");
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONArray entryList = data == null ? null : data.optJSONArray("entryList");
            if (entryList == null) {
                SesameCreditLog.task("炼金阶段奖励", Log.Bucket.SKIPPED, "无阶段奖励入口列表");
                return true;
            }
            for (int i = 0; i < entryList.length(); i++) {
                JSONObject entry = entryList.optJSONObject(i);
                if (entry == null || !"ALCHEMY_STAGE_REWARD".equals(entry.optString("entryCode"))) {
                    continue;
                }
                JSONObject nextDayAwardDTO = entry.optJSONObject("nextDayAwardDTO");
                if (nextDayAwardDTO == null || !nextDayAwardDTO.optBoolean("awardAvailable", false)) {
                    SesameCreditLog.task("炼金阶段奖励", Log.Bucket.SKIPPED, "阶段奖励未达可领");
                    return true;
                }
                JSONObject claimJo = new JSONObject(AntMemberRpcCall.alchemyClaimAward());
                TimeUtil.sleep(500);
                if (SesameCreditLog.resultCodeOk(claimJo)) {
                    // pointValue 没证实是芝麻粒还是金币，只记任务不猜币种、不计收益
                    SesameCreditLog.task("炼金阶段奖励", Log.Bucket.SUCCESS,
                            "阶段奖励已领取，pointValue=" + nextDayAwardDTO.optInt("pointValue", 0)
                                    + "（币种未证实不计收益）");
                } else {
                    SesameCreditLog.fail("炼金阶段奖励", "炼金阶段奖励", "炼金阶段奖励 · 领取",
                            "alchemyClaimAward", claimJo, "本轮领取失败，下轮再试",
                            SesameCreditLog.expectedBusiness(claimJo), "");
                }
                return true;
            }
            SesameCreditLog.task("炼金阶段奖励", Log.Bucket.SKIPPED, "无阶段奖励入口");
            return true;
        } catch (Throwable t) {
            SesameCreditLog.task("炼金阶段奖励", Log.Bucket.FAILED,
                    "阶段奖励异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "炼金阶段奖励 err:", t);
            return false;
        }
    }

    // ================= 芝麻积分宝箱（照 gr SesameAlchemy.pointTreasureBox） =================

    /**
     * 芝麻积分主页宝箱：hasBox 且 status=WAIT_CLAIM 时打开，打开后进倒计时（HANGING）。
     */
    private void runPointTreasureBox() {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.queryPointTreasureBox());
            TimeUtil.sleep(500);
            if (!SesameCreditLog.resultCodeOk(jo)) {
                SesameCreditLog.fail("芝麻积分宝箱", "芝麻积分宝箱", "芝麻积分宝箱 · 查询",
                        "queryPointTreasureBox", jo, "本轮宝箱跳过，下轮再试",
                        SesameCreditLog.expectedBusiness(jo), "");
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            if (data == null || !data.optBoolean("hasBox", false)
                    || !"WAIT_CLAIM".equals(data.optString("status"))) {
                // 没宝箱，或还在倒计时（HANGING）：本轮跳过
                SesameCreditLog.task("芝麻积分宝箱", Log.Bucket.SKIPPED,
                        data == null || !data.optBoolean("hasBox", false)
                                ? "无宝箱" : "宝箱状态[" + data.optString("status") + "]未到可开");
                return;
            }
            JSONObject openJo = new JSONObject(AntMemberRpcCall.openPointTreasureBox());
            TimeUtil.sleep(500);
            if (SesameCreditLog.resultCodeOk(openJo)) {
                JSONObject openData = openJo.optJSONObject("data");
                // 收益只认打开回包 rewardAmount；查询预告面额未确认不计
                boolean amountConfirmed = openData != null && openData.has("rewardAmount");
                int amount = amountConfirmed ? openData.optInt("rewardAmount", 0)
                        : data.optInt("rewardAmount", 0);
                if (amountConfirmed) {
                    Log.addReward("芝麻粒", amount);
                }
                SesameCreditLog.task("芝麻积分宝箱", Log.Bucket.SUCCESS,
                        amountConfirmed ? "宝箱获得" + amount + "芝麻粒"
                                : "宝箱已打开，回包未带粒数（预告" + amount + "芝麻粒未确认不计）");
            } else {
                SesameCreditLog.fail("芝麻积分宝箱", "芝麻积分宝箱", "芝麻积分宝箱 · 打开宝箱",
                        "openPointTreasureBox", openJo, "本轮打开失败，下轮再试",
                        SesameCreditLog.expectedBusiness(openJo), "");
            }
        } catch (Throwable t) {
            SesameCreditLog.task("芝麻积分宝箱", Log.Bucket.FAILED,
                    "宝箱异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "芝麻积分宝箱 err:", t);
        }
    }

    private void CheckInTaskRpcManager() {
        // 芝麻粒签到已签标记：✓芝麻粒领取强制选中时绕过、照查服务端
        if (doneToday("AntSesameCredit::zmlCheckIn", collectSesame)) {
            SesameCreditLog.task("芝麻粒签到", Log.Bucket.SKIPPED, "今日已签到");
            return;
        }
        // 领取是否失败：失败时不置今日标记，留给下一轮重试（否则当天不再重试 → 漏领）
        boolean claimFailed = false;
        boolean signReported = false;
        String claimFailDetail = "";
        String claimFailRaw = "";
        try {

            String checkInRes = AntSesameCreditRpcCall.alchemyQueryCheckIn("zml");
            JSONObject checkInJo = new JSONObject(checkInRes);
            if (!SesameCreditLog.resultCodeOk(checkInJo)) {
                SesameCreditLog.fail("芝麻粒签到", "芝麻粒签到", "芝麻粒签到 · 查询",
                        "alchemyQueryCheckIn(zml)", checkInJo, "本轮签到失败，下轮再试",
                        SesameCreditLog.expectedBusiness(checkInJo), "");
                signReported = true;
            } else {
                JSONObject data = checkInJo.optJSONObject("data");
                if (data != null) {
                    JSONObject currentDay = data.optJSONObject("currentDateCheckInTaskVO");
                    if (currentDay != null) {
                        String status = currentDay.optString("status");
                        String checkInDate = currentDay.optString("checkInDate");
                        if ("CAN_COMPLETE".equals(status) && !checkInDate.isEmpty()) {
                            String completeRes = AntSesameCreditRpcCall.zmCheckInCompleteTask(checkInDate, "zml");
                            try {
                                JSONObject completeJo = new JSONObject(completeRes);
                                if (SesameCreditLog.resultCodeOk(completeJo)) {
                                    JSONObject prize = completeJo.optJSONObject("data");
                                    int num = 0;
                                    if (prize != null) {
                                        num = prize.optInt("zmlNum", prize.optJSONObject("prize") != null ? prize.optJSONObject("prize").optInt("num", 0) : 0);
                                    }
                                    Log.addReward("芝麻粒", num);
                                    SesameCreditLog.task("芝麻粒签到", Log.Bucket.SUCCESS,
                                            num > 0 ? "每日签到获得" + num + "粒"
                                                    : "每日签到完成，回包未带粒数");
                                    signReported = true;
                                }
                                else {
                                    claimFailed = true;
                                    claimFailDetail = "签到领取失败："
                                            + SesameCreditLog.messageOf(completeJo);
                                    claimFailRaw = completeRes;
                                    SesameCreditLog.runtime("芝麻粒签到" + claimFailDetail + "（过程）");
                                }
                            }
                            catch (Throwable e) {
                                claimFailed = true;
                                claimFailDetail = "签到领取响应解析异常";
                                claimFailRaw = completeRes == null ? "" : completeRes;
                                Log.err(TAG, "芝麻粒签到领取解析 err:", e);
                            }
                        }
                    }
                }
            }
            if (claimFailed) {
                String detail = claimFailDetail + "，本轮不置今日标记，稍后重试";
                SesameCreditLog.task("芝麻粒签到", Log.Bucket.PENDING, detail);
                if (!SesameCreditLog.expectedRaw(claimFailRaw)) {
                    SesameCreditLog.diagnose("芝麻粒签到 · 提交签到",
                            "zmCheckInCompleteTask(zml)",
                            SesameCreditLog.codeOfRaw(claimFailRaw), detail, claimFailRaw,
                            "不置今日标记，稍后重试", false, "", "", "");
                }
            }
            else {
                if (!signReported) {
                    // 查询通了但今日没得签（已签或无当日任务）
                    SesameCreditLog.task("芝麻粒签到", Log.Bucket.SKIPPED,
                            "今日无可签任务或已签到");
                }
                Status.flagToday("AntSesameCredit::zmlCheckIn");
            }
        }
        catch (Throwable t) {
            if (!signReported && !claimFailed) {
                SesameCreditLog.task("芝麻粒签到", Log.Bucket.FAILED,
                        "签到异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            }
            Log.err(TAG, "芝麻粒签到 err:", t);
        }
    }
}
