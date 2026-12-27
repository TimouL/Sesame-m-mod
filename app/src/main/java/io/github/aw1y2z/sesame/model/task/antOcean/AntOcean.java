package io.github.aw1y2z.sesame.model.task.antOcean;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntOceanAntiepTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntOceanFishBlackList;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.model.task.antFarm.AntFarm.TaskStatus;
import io.github.aw1y2z.sesame.model.task.antForest.AntForestRpcCall;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Statistics;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.AntOceanAntiepTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.AntOceanFishBlackListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * @author Constanline
 * @since 2023/08/01
 */
public class AntOcean extends ModelTask {
    private static final String TAG = AntOcean.class.getSimpleName();

    /** 异常定论：轮次被打断记中断，其余出一条带面包屑的失败最终行（堆栈由 Log.err 进异常）。 */
    private static void reportException(String key, Throwable t) {
        reportException(key, key, t);
    }

    private static void reportException(String key, String display, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            OceanLog.task(key, display, Log.Bucket.FAILED,
                    "异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
    }

    /** 内部任务失败定论：专项一行最终结果 + 长诊断；预期业务失败不进异常。 */
    private static void fail(String key, String display, String stage, String api,
                             JSONObject jo, String decision, String params) {
        OceanLog.fail(key, display, stage, api, jo, decision,
                OceanLog.expectedBusiness(jo), params);
    }

    private static void failRaw(String key, String display, String stage, String api,
                                String errorCode, String message, String rawText,
                                String decision, String params) {
        OceanLog.failRaw(key, display, stage, api, errorCode, message, rawText,
                decision, false, params);
    }

    /**
     * 中间步失败：最终行由调用方聚合后出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = OceanLog.messageOf(jo);
        if (OceanLog.expectedBusiness(jo)) {
            OceanLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            OceanLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
    }

    private static String diagnoseIntermediateRaw(String stage, String api, String errorCode,
                                                  String message, String rawText,
                                                  String decision, String params) {
        OceanLog.diagnose(stage, api, errorCode, message, rawText, decision, false,
                params, "", "");
        return message;
    }

    /** 循环合并计数定论桶：有失败记失败（部分完成写进明细），只有待处理记待处理。 */
    private static Log.Bucket aggregateBucket(int success, int failed, int pending) {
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

    /**
     * 获取任务名称
     *
     * @return 海洋任务名称
     */
    @Override
    public String getName() {
        return "海洋";
    }

    /**
     * 获取任务分组
     *
     * @return 森林分组
     */
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OCEAN;
    }

    private BooleanModelField queryTaskList;
    private BooleanModelField AutoAntOceanAntiepTaskList;
    private SelectModelField AntOceanAntiepTaskList;
    private BooleanModelField AutoAntOceanFishBlackList;  // 自动添加摸鱼黑名单
    private SelectModelField AntOceanFishBlackList;  // 摸鱼黑名单列表
    private ChoiceModelField cleanOceanType;
    private SelectModelField cleanOceanList;
    private BooleanModelField exchangeUniversalPiece;
    private BooleanModelField useUniversalPiece;
    private BooleanModelField replica;
    private BooleanModelField antfishEnable;  // 开启摸鱼功能
    private BooleanModelField antfishAppraise;  // 摸鱼点赞得能量
    private BooleanModelField antfishAutoTask;  // 自动完成任务获得次数


    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 执行列表标注（计划表 2026-12-22 海洋行）：✓海洋任务/摸鱼点赞/摸鱼任务
        // 强制绕开关（摸鱼两项含父开关 antfishEnable）与答题已答标记；
        // △清理海域/万能拼图制作/使用/潘多拉海域消耗与进度类，开关与名单等参数
        // 强制都不绕；海洋主页/摸鱼本体无独立开关字段，走 extraExecUnits 新 key
        // 按 △ 列。antfishEnable 本身不标注：标 △ 会让 switchOn 按字段类型
        // 永不绕，✓点赞/任务就绕不了父开关；摸鱼本体 △ 的不绕由 extra unit
        // 类型 + 分发处读 isRawOn() 保证。黑名单/名单等参数字段不标注不进列表。
        // ✗开启新海域无开关字段，靠 run 分发处 unlistedAllowed() 守卫不列不顺带。
        modelFields.addField(queryTaskList = new BooleanModelField("queryTaskList", "海洋任务", false).execBypass().setDescription("海洋任务"));
        modelFields.addField(AutoAntOceanAntiepTaskList = new BooleanModelField("AutoAntOceanAntiepTaskList", "海洋任务 | 自动黑名单", true).setDependsOn("queryTaskList"));
        modelFields.addField(AntOceanAntiepTaskList = new SelectModelField("AntOceanAntiepTaskList", "海洋任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOceanAntiepTaskList::getList).setDependsOn("AutoAntOceanAntiepTaskList"));
        modelFields.addField(cleanOceanType = new ChoiceModelField("cleanOceanType", "清理海域 | 动作", CleanOceanType.NONE, CleanOceanType.nickNames).execRequireSwitch());
        modelFields.addField(cleanOceanList = new SelectModelField("cleanOceanList", "清理海域 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("cleanOceanType"));
        modelFields.addField(exchangeUniversalPiece = new BooleanModelField("exchangeUniversalPiece", "万能拼图 | 制作", false).execRequireSwitch().setDescription("制作万能拼图"));
        modelFields.addField(useUniversalPiece = new BooleanModelField("useUniversalPiece", "万能拼图 | 使用", false).execRequireSwitch().setDescription("使用万能拼图"));
        modelFields.addField(replica = new BooleanModelField("replica", "潘多拉海域", false).execRequireSwitch().setDescription("潘多拉海域"));
        modelFields.addField(antfishEnable = new BooleanModelField("antfishEnable", "海洋摸鱼 | 开启摸鱼", false));
        modelFields.addField(antfishAppraise = new BooleanModelField("antfishAppraise", "海洋摸鱼|点赞30次", false).execBypass().setDescription("海洋摸鱼|点赞30次").setDependsOn("antfishEnable"));
        modelFields.addField(antfishAutoTask = new BooleanModelField("antfishAutoTask", "海洋摸鱼 | 摸鱼任务", false).execBypass().setDescription("海洋摸鱼摸鱼任务").setDependsOn("antfishEnable"));
        modelFields.addField(AutoAntOceanFishBlackList = new BooleanModelField("AutoAntOceanFishBlackList", "海洋摸鱼 | 自动黑名单", true).setDependsOn("antfishAutoTask"));
        modelFields.addField(AntOceanFishBlackList = new SelectModelField("AntOceanFishBlackList", "摸鱼任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOceanFishBlackList::getList).setDependsOn("AutoAntOceanFishBlackList"));
        return modelFields;
    }

    /**
     * △海洋主页 / △摸鱼本体：无独立开关字段（主页每轮都跑、摸鱼本体开关
     * antfishEnable 同时是 ✓点赞/任务的父开关，见 getFields 注释），走
     * extraExecUnits 新 key。主页含开惊喜拼图/迎回鱼/切章节等进度动作，
     * 按 △ 随本项勾选跑；摸鱼本体强制不绕 antfishEnable，分发处读原始值。
     */
    @Override
    protected List<ExecUnit> extraExecUnits() {
        return Arrays.asList(
                new ExecUnit("queryHomePage", "海洋主页",
                        "收海洋能量、清理自己海域、开惊喜拼图、迎回鱼、切换章节（含进度动作）；无独立开关",
                        ExecUnitType.REQUIRE_SWITCH),
                new ExecUnit("antfish", "海洋摸鱼",
                        "摸鱼本体：查状态/主页、解救鱼、摸鱼得能量；需先开开关：海洋摸鱼 | 开启摸鱼，强制不绕",
                        ExecUnitType.REQUIRE_SWITCH));
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            OceanLog.runtime("任务暂停：当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            if (!queryOceanStatus()) {
                return;
            }

            //初始任务列表（黑名单目录同步为基础设施，每天首轮照跑，不随选择门控；
            // 强制选中海洋任务/摸鱼任务时两开关 getValue() 按 ✓ 绕开关，同步照常跟上）
            if (!Status.hasFlagToday("BlackList::initAntOceanAntiep")) {
                initAntOceanAntiepTaskListMap(AutoAntOceanAntiepTaskList.getValue(), queryTaskList.getValue(),AutoAntOceanFishBlackList.getValue(),antfishAutoTask.getValue());
                Status.flagToday("BlackList::initAntOceanAntiep");
            }

            // 每个分发点加选择门控：弹窗轮只跑勾选的 unit，选一项不顺带其余已启用项；
            // ✓ 强制绕开关与答题已答标记，△ 开关强制不绕、选了没开记跳过说明，
            // ✗ 开启新海域弹窗轮任何选择都不触发。非弹窗轮 unitSelected 全真、照原开关跑。
            if (unitSelected("queryHomePage")) {
                queryHomePage(ExecContext.snapshot());
            }

            if (unitSelected(queryTaskList) && switchOn(queryTaskList)) {
                Log.configItem("海洋任务", "queryTaskList", this::queryTaskList);
            } else if (popupRound() && unitSelected(queryTaskList)) {
                Log.configItemSkipped("海洋任务", "queryTaskList", "需先开开关：海洋任务");
            }
            if (unitSelected(cleanOceanType)
                    && cleanOceanType.getValue() != CleanOceanType.NONE) {
                Log.configItem("清理海域", "cleanOceanType", this::queryUserRanking);
            } else if (popupRound() && unitSelected(cleanOceanType)) {
                Log.configItemSkipped("清理海域", "cleanOceanType",
                        "需先开开关：清理海域 | 动作当前为不清理海域，需先选清理已选好友或清理未选好友");
            }
            if (unitSelected(exchangeUniversalPiece) && switchOn(exchangeUniversalPiece)) {
                Log.configItem("万能拼图制作", "exchangeUniversalPiece", AntOcean::exchangeUniversalPiece);
            } else if (popupRound() && unitSelected(exchangeUniversalPiece)) {
                Log.configItemSkipped("万能拼图制作", "exchangeUniversalPiece",
                        "需先开开关：万能拼图 | 制作");
            }
            if (unitSelected(useUniversalPiece) && switchOn(useUniversalPiece)) {
                Log.configItem("万能拼图使用", "useUniversalPiece", AntOcean::useUniversalPiece);
            } else if (popupRound() && unitSelected(useUniversalPiece)) {
                Log.configItemSkipped("万能拼图使用", "useUniversalPiece",
                        "需先开开关：万能拼图 | 使用");
            }

            // ✗开启新海域整项不列：仅非弹窗轮照跑，弹窗轮选任何 unit 都不顺带开启
            if (unlistedAllowed()) {
                openWAIT_FOR_UNLOCK();
            }

            if (unitSelected(replica) && switchOn(replica)) {
                Log.configItem("潘多拉海域", "replica", AntOcean::queryReplicaHome);
            } else if (popupRound() && unitSelected(replica)) {
                Log.configItemSkipped("潘多拉海域", "replica", "需先开开关：潘多拉海域");
            }

            //添加蹲点清理自己海洋（海洋主页 △ 的一部分：弹窗轮只随主页勾选排蹲点，
            // 选其他 unit 不排；已排的蹲点子任务按创建轮快照判断，见 autocleanOcean）
            if (unitSelected("queryHomePage")) {
                autocleanOcean(UserIdMap.getCurrentUid());
            }

            // 神秘海洋（摸鱼）：本体 △ 强制不绕父开关，点赞/任务 ✓ 强制绕两层开关；
            // 三段各自门控，只选点赞不顺带状态/主页/摸鱼（画鱼开通在状态段内另守卫）
            boolean fishBodyRun = unitSelected("antfish") && antfishEnable.isRawOn();
            boolean fishAppraiseRun = unitSelected(antfishAppraise)
                    && switchOn(antfishEnable, "antfishAppraise") && switchOn(antfishAppraise);
            boolean fishTaskRun = unitSelected(antfishAutoTask)
                    && switchOn(antfishEnable, "antfishAutoTask") && switchOn(antfishAutoTask);
            if (popupRound() && unitSelected("antfish") && !fishBodyRun) {
                Log.configItemSkipped("海洋摸鱼", "antfish",
                        "需先开开关：海洋摸鱼 | 开启摸鱼");
            }
            if (popupRound() && unitSelected(antfishAppraise) && !fishAppraiseRun) {
                Log.configItemSkipped("摸鱼点赞", "antfishAppraise",
                        "需先开开关：海洋摸鱼 | 开启摸鱼与海洋摸鱼|点赞30次");
            }
            if (popupRound() && unitSelected(antfishAutoTask) && !fishTaskRun) {
                Log.configItemSkipped("摸鱼任务", "antfishAutoTask",
                        "需先开开关：海洋摸鱼 | 开启摸鱼与海洋摸鱼 | 摸鱼任务");
            }
            if (fishBodyRun || fishAppraiseRun || fishTaskRun) {
                Log.configItem("海洋摸鱼", "antfishEnable",
                        () -> antfishRun(fishBodyRun, fishAppraiseRun, fishTaskRun));
            }

        } catch (Throwable t) {
            Log.err(TAG, "AntOcean.start.run err:", t);
        }
    }

    private Boolean queryOceanStatus() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanStatus());
            if (OceanLog.resultCodeOk(jo)) {
                if (!jo.getBoolean("opened")) {
                    // 未开启置模块 enable=false 是持久副作用：仅非弹窗轮照旧置，
                    // 弹窗轮（含强制）只报跳过、不改用户开关
                    if (unlistedAllowed()) {
                        getEnableField().setValue(false);
                    }
                    OceanLog.task("海洋状态", Log.Bucket.SKIPPED,
                            "请先开启神奇海洋，并完成引导教程"
                                    + (popupRound() ? "；弹窗轮不改模块开关" : ""));
                    return false;
                }
                return true;
            }
            fail("海洋状态", "海洋状态", "海洋状态 · 查询", "queryOceanStatus", jo,
                    "本轮海洋流程结束，下轮再试", "source=chInfo_ch_appcenter__chsub_9patch");
        } catch (Throwable t) {
            Log.err(TAG, "queryOceanStatus err:", t);
            reportException("海洋状态", t);
        }
        return false;
    }

    public static void initAntOceanAntiepTaskListMap(boolean AutoAntOceanAntiepTaskList, boolean queryTaskList,boolean AutoAntOceanFishBlackList,boolean antfishAutoTask) {
        try {
            //初始化AntOceanAntiepTaskListMap
            AntOceanAntiepTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 注：battleTile 类实验任务（如"随机任务：玩一玩得拼图"）不再预置拉黑，
            // 交由自动拉黑机制判定（释放清单见 MessageUtil.sweepReleasedDefaults）
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntOcean", "AntOceanAntiepTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntOceanAntiepTaskListMap.add(task, task);
            }

            if (queryTaskList) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.queryTaskList());
                if (!OceanLog.resultCodeOk(jo)) {
                    diagnoseIntermediate("海洋普通任务列表同步", "queryTaskList", jo,
                            "任务列表同步未完成，下轮再同步", "sceneCode=ANTOCEAN_TASK");
                } else {

                    JSONArray ja = jo.optJSONArray("antOceanTaskVOList");
                    if (ja != null) {
                        for (int i = 0; i < ja.length(); i++) {
                            jo = ja.optJSONObject(i);
                            if (jo == null) {
                                continue;
                            }
                            String bizInfoStr = jo.optString("bizInfo", "");
                            if (bizInfoStr.isEmpty()) {
                                continue;
                            }
                            JSONObject bizInfo = new JSONObject(bizInfoStr);
                            String taskTitle = bizInfo.optString("taskTitle", "");
                            if (!taskTitle.isEmpty()) {
                                AntOceanAntiepTaskListMap.add(taskTitle, taskTitle);
                            }
                        }
                    }
                }
                //保存任务到配置文件
                AntOceanAntiepTaskListMap.save();
                OceanLog.runtime("同步任务：海洋普通任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntOceanAntiepTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntOcean = config.getModelFieldsMap().get("AntOcean");
                    SelectModelField AntOceanAntiepTaskList = (SelectModelField) AntOcean.get("AntOceanAntiepTaskList");
                    if (AntOceanAntiepTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("海洋普通任务", "AntOceanAntiepTaskList", blackList, whiteList, AntOceanAntiepTaskList);
                }
            }

            //初始化AntOceanFishBlackListMap
            AntOceanFishBlackListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 注：小游戏类任务（如"玩一玩向僵尸开炮"）不再预置拉黑，交由自动拉黑机制判定
            blackList = MessageUtil.presetBlackList("AntOcean", "AntOceanFishBlackList");
            // 可继续添加更多黑名单任务
            whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntOceanFishBlackListMap.add(task, task);
            }

            //初始化AntOceanFishBlackListMap
            if (antfishAutoTask) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.antfishListTask());
                    if (!OceanLog.resultCodeOk(jo)) {
                        diagnoseIntermediate("海洋摸鱼任务列表同步", "antfishListTask", jo,
                                "任务列表同步未完成，下轮再同步", "sceneCode=ANTAIFISH");
                        return;
                    }
                    JSONArray taskInfoList = jo.optJSONArray("taskInfoList");
                    if (taskInfoList == null || taskInfoList.length() == 0) {
                        return;
                    }
                    for (int i = 0; i < taskInfoList.length(); i++) {
                        JSONObject taskInfo = taskInfoList.optJSONObject(i);
                        if (taskInfo == null) continue;
                        JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                        if (taskBaseInfo == null) continue;
                        JSONObject bizInfo = new JSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                        String taskTitle = bizInfo.getString("taskTitle");
                        AntOceanFishBlackListMap.add(taskTitle, taskTitle);
                    }

                AntOceanFishBlackListMap.save();
                OceanLog.runtime("同步任务：海洋去摸鱼任务列表");
                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntOceanFishBlackList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntForestV2 = config.getModelFieldsMap().get("AntOcean");
                    SelectModelField AntOceanFishBlackList = (SelectModelField) AntForestV2.get("AntOceanFishBlackList");
                    if (AntOceanFishBlackList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("海洋去摸鱼任务", "AntOceanFishBlackList", blackList, whiteList, AntOceanFishBlackList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntOceanAntiepTaskListMap err:", t);
        }
    }

    /**
     * 海洋主页一趟：收自己能量、清理自己海域、惊喜拼图，再看有没有鱼可迎回/海域可修复。
     * 这一串没开关、每轮都跑，蹲点子任务还会再跑（+10 秒和到可清理时间各一次），
     * 所以配置项包在方法里而不是调用处——蹲点那趟也带归属，不再匿名报分组。
     * 同一轮里再跑是同一项的下一段：逐泡/逐鱼合并计数，「没得收」只记运行过程，
     * 整项没活才由 currentScopeEmpty 兜底一条跳过，免得后一趟跳过覆盖前一趟成功。
     */
    private void queryHomePage(ExecContext.Snapshot execSnapshot) {
        Log.configItem("海洋主页", "queryHomePage", () -> queryHomePageOnce(execSnapshot));
    }

    private void queryHomePageOnce(ExecContext.Snapshot execSnapshot) {
        try {
            String homePage = AntOceanRpcCall.queryHomePage();
            if (StringUtil.isEmpty(homePage)) {
                failRaw("海洋主页", "海洋主页", "海洋主页 · 查询", "queryHomePage",
                        "EMPTY_RESPONSE", "服务端没响应", "",
                        "本轮主页流程结束，下轮再试", "source=ANT_FOREST");
                return;
            }
            JSONObject joHomePage = new JSONObject(homePage);
            if (!OceanLog.resultCodeOk(joHomePage)) {
                fail("海洋主页", "海洋主页", "海洋主页 · 查询", "queryHomePage", joHomePage,
                        "本轮主页流程结束，下轮再试", "source=ANT_FOREST");
                return;
            }
            if (joHomePage.has("bubbleVOList")) {
                collectEnergy(joHomePage.getJSONArray("bubbleVOList"));
            } else {
                OceanLog.runtime("收海洋能量：主页没给泡泡列表，本轮没得收");
            }
            JSONObject userInfoVO = joHomePage.optJSONObject("userInfoVO");
            if (userInfoVO == null) {
                failRaw("海洋主页", "海洋主页", "海洋主页 · 查询", "queryHomePage",
                        "MISSING_USER_INFO", "主页响应里没有用户信息", homePage,
                        "清理海域/惊喜拼图/迎回鱼本轮没跑，下轮再试", "source=ANT_FOREST");
                return;
            }
            int rubbishNumber = userInfoVO.optInt("rubbishNumber", 0);
            String userId = userInfoVO.optString("userId", "");
            if (userId.isEmpty()) {
                failRaw("海洋主页", "海洋主页", "海洋主页 · 查询", "queryHomePage",
                        "MISSING_USER_ID", "主页响应里没有用户标识", homePage,
                        "清理海域/惊喜拼图/迎回鱼本轮没跑，下轮再试", "source=ANT_FOREST");
                return;
            }
            cleanOcean(userId, rubbishNumber, execSnapshot);
            JSONObject ipVO = userInfoVO.optJSONObject("ipVO");
            if (ipVO != null && ipVO.optInt("surprisePieceNum", 0) > 0) {
                ipOpenSurprise(execSnapshot);
            } else {
                // 没给 ipVO 也按没有惊喜拼图算（没实包证实它缺席是异常）；没活只记过程
                OceanLog.runtime("惊喜拼图：没有可开的惊喜拼图");
            }
            queryMiscInfo(execSnapshot);
            if (Log.currentScopeEmpty()) {
                OceanLog.task("海洋主页", Log.Bucket.SKIPPED,
                        "没有可收的海洋能量、可清理的垃圾、惊喜拼图或可迎回的鱼");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryHomePage err:", t);
            reportException("海洋主页", t);
        }
    }

    private static void collectEnergy(JSONArray bubbleVOList) {
        int available = 0;
        int success = 0;
        int failed = 0;
        int pending = 0;
        int totalEnergy = 0;
        try {
            for (int i = 0; i < bubbleVOList.length(); i++) {
                JSONObject bubble = bubbleVOList.getJSONObject(i);
                if (!"ocean".equals(bubble.getString("channel"))) {
                    continue;
                }
                if ("AVAILABLE".equals(bubble.getString("collectStatus"))) {
                    available++;
                    long bubbleId = bubble.getLong("id");
                    String userId = bubble.getString("userId");
                    JSONObject jo = new JSONObject(AntForestRpcCall.collectEnergy(null, userId, bubbleId));
                    if (!OceanLog.resultCodeOk(jo)) {
                        failed++;
                        diagnoseIntermediate("收海洋能量 · 收取", "collectEnergy", jo,
                                "这个泡泡本轮没收成，下轮再看", "channel=ocean");
                        continue;
                    }
                    JSONArray retBubbles = jo.optJSONArray("bubbles");
                    int collected = 0;
                    int bubbleEnergy = 0;
                    if (retBubbles != null) {
                        for (int j = 0; j < retBubbles.length(); j++) {
                            JSONObject retBubble = retBubbles.optJSONObject(j);
                            if (retBubble != null) {
                                collected++;
                                bubbleEnergy += retBubble.getInt("collectedEnergy");
                            }
                        }
                        Statistics.addData(Statistics.DataType.COLLECTED, bubbleEnergy);
                        Statistics.save();
                    }
                    if (collected > 0) {
                        success++;
                        totalEnergy += bubbleEnergy;
                        OceanLog.runtime("收取[" + UserIdMap.getMaskName(userId)
                                + "]的海洋能量 " + bubbleEnergy + "g");
                    } else {
                        // 服务端认了却没给能量明细：记待处理，收益不猜
                        pending++;
                        OceanLog.runtime("收取海洋能量：服务端认了收取但没给能量明细，记待处理");
                    }
                }
            }
            if (available == 0) {
                OceanLog.runtime("收海洋能量：没有可收的海洋能量泡泡");
                return;
            }
            // 逐泡合并计数：一趟收能量只算一个内部任务，最终行汇总
            Log.addReward("海洋能量g", totalEnergy);
            String detail = (success > 0 && (failed > 0 || pending > 0) ? "部分完成：" : "")
                    + "收取 " + success + " 个泡泡，获得 " + totalEnergy + "g 海洋能量"
                    + (failed > 0 ? "，失败 " + failed + " 个" : "")
                    + (pending > 0 ? "，待处理 " + pending + " 个" : "");
            OceanLog.task("收海洋能量", aggregateBucket(success, failed, pending), detail);
        } catch (Throwable t) {
            Log.err(TAG, "collectEnergy err:", t);
            if (success > 0 || failed > 0 || pending > 0) {
                Log.addReward("海洋能量g", totalEnergy);
                OceanLog.task("收海洋能量", Log.Bucket.PARTIAL,
                        "部分完成：已收取 " + success + " 个泡泡，获得 " + totalEnergy
                                + "g 海洋能量后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("收海洋能量", t);
            }
        }
    }

    private static void cleanOcean(String userId, int rubbishNumber, ExecContext.Snapshot execSnapshot) {
        if (rubbishNumber <= 0) {
            OceanLog.runtime("清理自己海域：没有垃圾可清理");
            return;
        }
        int success = 0;
        int failed = 0;
        StringBuilder pieces = new StringBuilder();
        try {
            for (int i = 0; i < rubbishNumber; i++) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.cleanOcean(userId));
                if (OceanLog.resultCodeOk(jo)) {
                    success++;
                    JSONArray cleanRewardVOS = jo.optJSONArray("cleanRewardVOS");
                    if (cleanRewardVOS != null) {
                        String piece = checkReward(cleanRewardVOS, execSnapshot);
                        if (!piece.isEmpty()) {
                            pieces.append(pieces.length() == 0 ? "" : "；").append(piece);
                        }
                    }
                    OceanLog.runtime("清理[" + UserIdMap.getMaskName(userId) + "]海域一堆垃圾");
                } else {
                    failed++;
                    diagnoseIntermediate("清理自己海域 · 清理", "cleanOcean", jo,
                            "这堆垃圾本轮没清成，下轮再看", "source=ANT_FOREST");
                }
            }
            // 逐堆合并计数：一趟清理只算一个内部任务
            String detail = (success > 0 && failed > 0 ? "部分完成：" : "")
                    + "清理 " + success + " 堆垃圾"
                    + (failed > 0 ? "，失败 " + failed + " 堆" : "")
                    + (pieces.length() == 0 ? "" : "；" + pieces);
            OceanLog.task("清理自己海域", aggregateBucket(success, failed, 0), detail);
        } catch (Throwable t) {
            Log.err(TAG, "cleanOcean err:", t);
            if (success > 0 || failed > 0) {
                OceanLog.task("清理自己海域", Log.Bucket.PARTIAL,
                        "部分完成：已清理 " + success + " 堆垃圾后异常（"
                                + t.getClass().getSimpleName() + "）"
                                + (pieces.length() == 0 ? "" : "；" + pieces));
            } else {
                reportException("清理自己海域", t);
            }
        }
    }

    /**
     * 排蹲点清理自己海洋。排上不计数——这一步只是排期，真清理在蹲点子任务里
     * 按「海洋主页」报，记成功就是把没干的活算成干完了。查主页失败得报：
     * 这轮的蹲点没排上，原来什么都不记，日志里看不出蹲点为什么断了。
     */
    private void autocleanOcean(String UserId) {
        try {
            String homePage = AntOceanRpcCall.queryHomePage();
            if (StringUtil.isEmpty(homePage)) {
                failRaw("蹲点清理自己海洋", "蹲点清理自己海洋", "蹲点清理自己海洋 · 查主页",
                        "queryHomePage", "EMPTY_RESPONSE", "查主页时服务端没响应", "",
                        "这轮的蹲点没排上，下轮再排", "source=ANT_FOREST");
                return;
            }
            JSONObject joHomePage = new JSONObject(homePage);
            if (!OceanLog.resultCodeOk(joHomePage)) {
                fail("蹲点清理自己海洋", "蹲点清理自己海洋", "蹲点清理自己海洋 · 查主页",
                        "queryHomePage", joHomePage,
                        "这轮的蹲点没排上，下轮再排", "source=ANT_FOREST");
                return;
            }
            JSONObject userInfoVO = joHomePage.optJSONObject("userInfoVO");
            if (userInfoVO == null) {
                failRaw("蹲点清理自己海洋", "蹲点清理自己海洋", "蹲点清理自己海洋 · 查主页",
                        "queryHomePage", "MISSING_USER_INFO",
                        "主页响应里没有用户信息，拿不到可清理时间", homePage,
                        "这轮的蹲点没排上，下轮再排", "source=ANT_FOREST");
                return;
            }
            long canCleanLaterTime = userInfoVO.optLong("canCleanLaterTime", 0L);
            long updateTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
            // 蹲点子任务迟到触发时本轮选择多半已清/被覆盖：捕获创建轮快照，
            // 子任务只认快照里的海洋主页勾选（定时轮快照全真，照旧蹲点清理），
            // 不现读 ExecContext，免得串到触发时正在跑的弹窗轮选择上；
            // 快照穿整条主页链，链内开启/修复新海域（✗）守卫也读快照——
            // 只在入口判勾选、链内现读全局的话，弹窗轮排的蹲点迟到触发时
            // 上下文已清，✗ 会被当成定时轮顺带触发
            ExecContext.Snapshot execSnapshot = ExecContext.snapshot();
            Runnable homePageChild = () -> {
                if (execSnapshot.isUnitSelected("queryHomePage")) {
                    queryHomePage(execSnapshot);
                }
            };
            addChildTask(new ChildModelTask(UserId, "Ocean", homePageChild, updateTime));
            String taskId = "Ocean|" + UserId;
            if (!hasChildTask(taskId)) {
                addChildTask(new ChildModelTask(taskId, "Ocean", homePageChild, canCleanLaterTime));
                OceanLog.runtime("蹲点清理自己海洋：已排蹲点在["
                        + TimeUtil.getCommonDate(canCleanLaterTime) + "]执行清理海洋");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryHomePage err:", t);
            reportException("蹲点清理自己海洋", t);
        }
    }

    private static void ipOpenSurprise(ExecContext.Snapshot execSnapshot) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.ipOpenSurprise());
            if (OceanLog.resultCodeOk(jo)) {
                // 惊喜拼图一条任务；开出哪几块拼图是奖励明细（checkReward 汇总名字，
                // 原代码没解析数量，不编收益），凑齐迎回的鱼并进这一条最终行
                String piece = "";
                JSONArray rewardVOS = jo.optJSONArray("surpriseRewardVOS");
                if (rewardVOS != null) {
                    piece = checkReward(rewardVOS, execSnapshot);
                }
                OceanLog.task("惊喜拼图", Log.Bucket.SUCCESS,
                        piece.isEmpty() ? "已开启惊喜拼图" : piece);
            } else {
                fail("惊喜拼图", "惊喜拼图", "惊喜拼图 · 开启", "ipOpenSurprise", jo,
                        "本轮没开成，下轮再看", "source=chInfo_ch_appcenter__chsub_9patch");
            }
        } catch (Throwable t) {
            Log.err(TAG, "ipOpenSurprise err:", t);
            reportException("惊喜拼图", t);
        }
    }

    /**
     * 迎回一条鱼：逐条结果只记运行过程，计数由调用方聚合后报（不逐鱼拆计数）；
     * 哪儿触发的算哪儿的，不另包配置项。@return 结果明细，失败为以「失败」开头的明细
     */
    private static String combineFish(String fishId, ExecContext.Snapshot execSnapshot) {
        String detail;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.combineFish(fishId));
            if (OceanLog.resultCodeOk(jo)) {
                JSONObject fishDetailVO = jo.getJSONObject("fishDetailVO");
                String name = fishDetailVO.getString("name");
                OceanLog.runtime("迎回[" + name + "]");
                detail = "迎回[" + name + "]";
            } else {
                String message = diagnoseIntermediate("迎回鱼 · 迎回", "combineFish", jo,
                        "这条鱼本轮没迎回，下轮再看", "source=ANT_FOREST");
                detail = "失败：迎回鱼未确认（" + message + "）";
            }
            //检测是否能开启限时挑战
            createSeaAreaExtraCollect(execSnapshot);
        } catch (Throwable t) {
            Log.err(TAG, "combineFish err:", t);
            detail = "失败：迎回鱼异常（" + t.getClass().getSimpleName() + "）";
        }
        return detail;
    }

    /**
     * 神秘海域（限时挑战）开没开成，三处调用共用一个判法（请求各发各的，没统一）：
     * 服务端认了又给了 seaAreaExtraCollectVO 才算开成，认了没给的记待处理。
     */
    private static void reportExtraCollect(JSONObject extraJo) {
        if (!OceanLog.resultCodeOk(extraJo)) {
            fail("神秘海域", "神秘海域", "神秘海域 · 开启", "createSeaAreaExtraCollect",
                    extraJo, "本轮没开成，下轮再看",
                    "source=chInfo_ch_appcollect__chsub_my-recentlyUsed");
            return;
        }
        if (extraJo.has("seaAreaExtraCollectVO")) {
            OceanLog.task("神秘海域", Log.Bucket.SUCCESS, "已开启神秘海域");
        } else {
            OceanLog.task("神秘海域", Log.Bucket.PENDING,
                    "服务端认了开启请求但没给神秘海域信息，下轮再看");
        }
    }

    /**
     * 修复海域：原代码发了请求就不看响应（没实包证实回包长什么样），
     * 记待处理不假报修好——下轮海域状态变了自然不再触发。
     */
    private static void repairSeaArea(ExecContext.Snapshot execSnapshot) {
        // ✗开启/修复新海域整项不列：主页迎回鱼等旁路走到这里弹窗轮也抑制，
        // 选任何 unit 都不顺带修复；仅非弹窗轮照跑
        if (!execSnapshot.isUnlistedAllowed()) {
            OceanLog.runtime("修复海域：弹窗轮不触发开启新海域，本轮不修复");
            return;
        }
        AntOceanRpcCall.repairSeaArea();
        OceanLog.task("修复海域", Log.Bucket.PENDING,
                "已发修复请求，服务端回包未核实，下轮看海域状态");
    }

    /** @return 拼图/迎回鱼明细汇总（并进调用方最终行），没有明细返回空串 */
    private static String checkReward(JSONArray rewards, ExecContext.Snapshot execSnapshot) {
        StringBuilder detail = new StringBuilder();
        try {
            for (int i = 0; i < rewards.length(); i++) {
                JSONObject reward = rewards.getJSONObject(i);
                String name = reward.getString("name");
                JSONArray attachReward = reward.getJSONArray("attachRewardBOList");
                if (attachReward.length() > 0) {
                    OceanLog.runtime("获得[" + name + "]拼图");
                    detail.append(detail.length() == 0 ? "" : "；")
                            .append("获得[").append(name).append("]拼图");
                    boolean canCombine = true;
                    for (int j = 0; j < attachReward.length(); j++) {
                        JSONObject detailJo = attachReward.getJSONObject(j);
                        if (detailJo.optInt("count", 0) == 0) {
                            canCombine = false;
                            break;
                        }
                    }
                    if (canCombine && reward.optBoolean("unlock", false)) {
                        String fishId = reward.getString("id");
                        detail.append("；").append(combineFish(fishId, execSnapshot));
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "checkReward err:", t);
            detail.append(detail.length() == 0 ? "" : "；")
                    .append("失败：拼图奖励处理异常（")
                    .append(t.getClass().getSimpleName()).append("）");
        }
        return detail.toString();
    }

    private static void queryReplicaHome() {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryReplicaHome());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("潘多拉海域", "潘多拉海域", "潘多拉海域 · 主页查询", "queryReplicaHome",
                        jo, "本轮潘多拉流程结束，下轮再试", "replicaCode=avatar");
                return;
            }

            if (jo.has("userReplicaAssetVO")) {
                JSONObject userReplicaAssetVO = jo.getJSONObject("userReplicaAssetVO");
                int canCollectAssetNum = userReplicaAssetVO.getInt("canCollectAssetNum");
                reported += collectReplicaAsset(canCollectAssetNum);
            }

            if (jo.has("userCurrentPhaseVO")) {
                JSONObject userCurrentPhaseVO = jo.getJSONObject("userCurrentPhaseVO");
                String phaseCode = userCurrentPhaseVO.getString("phaseCode");
                String code = jo.getJSONObject("userReplicaInfoVO").getString("code");
                if ("COMPLETED".equals(userCurrentPhaseVO.getString("phaseStatus"))) {
                    reported += unLockReplicaPhase(code, phaseCode);
                }
            }

            reported += queryReplicaTaskList();
            if (reported == 0) {
                // 没完成的潘多拉任务模块本来就不做（只领已完成的），不按待处理刷计数
                OceanLog.task("潘多拉海域", Log.Bucket.SKIPPED,
                        "没有可收的潘多拉能量，也没有已完成可领的任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryReplicaHome err:", t);
            reportException("潘多拉海域", t);
        }
    }

    private static int collectReplicaAsset(int canCollectAssetNum) {
        if (canCollectAssetNum <= 0) {
            return 0;
        }
        int success = 0;
        int failed = 0;
        try {
            for (int i = 0; i < canCollectAssetNum; i++) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.collectReplicaAsset());
                if (OceanLog.resultCodeOk(jo)) {
                    success++;
                    OceanLog.runtime("学习海洋科普知识：获得潘多拉能量*1");
                } else {
                    failed++;
                    diagnoseIntermediate("收潘多拉能量 · 收取", "collectReplicaAsset", jo,
                            "这份潘多拉能量本轮没收成，下轮再看", "replicaCode=avatar");
                }
            }
            // 逐份合并计数；每份面额 1 由服务端逐次确认收取后计
            Log.addReward("潘多拉能量", success);
            OceanLog.task("收潘多拉能量", aggregateBucket(success, failed, 0),
                    (success > 0 && failed > 0 ? "部分完成：" : "")
                            + "获得潘多拉能量*" + success
                            + (failed > 0 ? "，失败 " + failed + " 份" : ""));
        } catch (Throwable t) {
            Log.err(TAG, "collectReplicaAsset err:", t);
            Log.addReward("潘多拉能量", success);
            OceanLog.task("收潘多拉能量", Log.Bucket.PARTIAL,
                    "部分完成：已获得潘多拉能量*" + success + " 后异常（"
                            + t.getClass().getSimpleName() + "）");
        }
        return 1;
    }

    private static int unLockReplicaPhase(String replicaCode, String replicaPhaseCode) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.unLockReplicaPhase(replicaCode, replicaPhaseCode));
            if (OceanLog.resultCodeOk(jo)) {
                String name = jo.getJSONObject("currentPhaseInfo").getJSONObject("extInfo").getString("name");
                OceanLog.task("解锁潘多拉阶段", Log.Bucket.SUCCESS, "迎回[" + name + "]");
            } else {
                fail("解锁潘多拉阶段", "解锁潘多拉阶段", "解锁潘多拉阶段 · 解锁",
                        "unLockReplicaPhase", jo, "本轮没解锁成，下轮再看",
                        "replicaPhaseCode=" + replicaPhaseCode);
            }
        } catch (Throwable t) {
            Log.err(TAG, "unLockReplicaPhase err:", t);
            reportException("解锁潘多拉阶段", t);
        }
        return 1;
    }

    private static int queryReplicaTaskList() {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryReplicaTaskList());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("潘多拉任务", "潘多拉任务", "潘多拉任务 · 列表查询", "queryTaskList",
                        jo, "本轮没领到潘多拉任务奖励，下轮再试",
                        "sceneCode=ANTOCEAN_AVATAR_TASK");
                return 1;
            }
            JSONArray ja = jo.getJSONArray("antOceanTaskVOList");
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                String taskStatus = jo.getString("taskStatus");
                if (!TaskStatus.FINISHED.name().equals(taskStatus)) {
                    continue;
                }
                String taskType = jo.getString("taskType");
                JSONObject bizInfo = new JSONObject(jo.getString("bizInfo"));
                String taskTitle = bizInfo.getString("taskTitle");
                receiveReplicaTaskAward(taskType, taskTitle);
                reported++;
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryReplicaTaskList err:", t);
            reportException("潘多拉任务", t);
            reported++;
        }
        return reported;
    }

    private static void receiveReplicaTaskAward(String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.receiveReplicaTaskAward(taskType));
            if (OceanLog.success(jo)) {
                int incAwardCount = jo.getInt("incAwardCount");
                OceanLog.task("replica::" + taskType, "潘多拉任务[" + taskTitle + "]",
                        Log.Bucket.SUCCESS, "获得潘多拉能量*" + incAwardCount);
                Log.addReward("潘多拉能量", incAwardCount);
            } else {
                fail("replica::" + taskType, "潘多拉任务[" + taskTitle + "]",
                        "潘多拉任务[" + taskTitle + "] · 领奖", "receiveTaskAward", jo,
                        "本轮没领到，下轮再看", "sceneCode=ANTOCEAN_AVATAR_TASK；taskType=" + taskType);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveReplicaTaskAward err:", t);
            reportException("replica::" + taskType, "潘多拉任务[" + taskTitle + "]", t);
        }
    }

    private static void queryMiscInfo(ExecContext.Snapshot execSnapshot) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryMiscInfo());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("迎回鱼", "迎回鱼", "迎回鱼 · 主页提示查询", "queryMiscInfo", jo,
                        "本轮没查到可迎回的鱼，下轮再试", "queryBizTypes=HOME_TIPS_REFRESH");
                return;
            }
            JSONObject miscHandlerVOMap = jo.getJSONObject("miscHandlerVOMap");
            JSONObject homeTipsRefresh = miscHandlerVOMap.getJSONObject("HOME_TIPS_REFRESH");
            if (homeTipsRefresh.optBoolean("fishCanBeCombined") || homeTipsRefresh.optBoolean("canBeRepaired")) {
                querySeaAreaDetailList(execSnapshot);
            } else {
                // 服务端说现在没鱼可迎回、也没海域可修复，连海域详情都不用查；没活只记过程
                OceanLog.runtime("迎回鱼：没有可迎回的鱼，也没有可修复的海域");
            }
            switchOceanChapter();
        } catch (Throwable t) {
            Log.err(TAG, "queryMiscInfo err:", t);
            reportException("迎回鱼", t);
        }
    }

    private static void createSeaAreaExtraCollect(ExecContext.Snapshot execSnapshot) {
        // ✗开启神秘海域与开启新海域同属不列项：迎回鱼后顺带检测的这条旁路
        // 弹窗轮一律抑制，选主页/清理/任务都不顺带开启；仅非弹窗轮照跑
        if (!execSnapshot.isUnlistedAllowed()) {
            OceanLog.runtime("神秘海域：弹窗轮不触发开启新海域，本轮不开启");
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("神秘海域", "神秘海域", "神秘海域 · 海域详情查询",
                        "querySeaAreaDetailList", jo, "本轮没开成，下轮再看", "seaAreaCode=");
                return;
            }
            //判断神秘海域
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect) {
                reportExtraCollect(new JSONObject(AntOceanRpcCall.createSeaAreaExtraCollect()));
            } else {
                OceanLog.runtime("神秘海域：现在不能开启");
            }
        } catch (Throwable t) {
            Log.err(TAG, "createSeaAreaExtraCollect err:", t);
            reportException("神秘海域", t);
        }
    }

    private static void querySeaAreaDetailList(ExecContext.Snapshot execSnapshot) {
        int fish = 0;
        int fishSuccess = 0;
        int fishFailed = 0;
        StringBuilder fishDetail = new StringBuilder();
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("迎回鱼", "迎回鱼", "迎回鱼 · 海域详情查询",
                        "querySeaAreaDetailList", jo, "本轮没迎回鱼，下轮再试", "seaAreaCode=");
                return;
            }
            //判断神秘海域（✗开启新海域旁路：弹窗轮抑制，迎回鱼本身随主页 △ 照跑）
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect && execSnapshot.isUnlistedAllowed()) {
                reportExtraCollect(new JSONObject(AntOceanRpcCall.createSeaAreaExtraCollect()));
            } else if (awardSeaAreaCanCreateExtraCollect) {
                OceanLog.runtime("神秘海域：弹窗轮不触发开启新海域，本轮不开启");
            } else {
                OceanLog.runtime("神秘海域：现在不能开启");
            }
            int seaAreaNum = jo.getInt("seaAreaNum");
            int fixSeaAreaNum = jo.getInt("fixSeaAreaNum");
            int currentSeaAreaIndex = jo.getInt("currentSeaAreaIndex");
            // 这条只为修复海域查道具，✗弹窗轮整条抑制（repairSeaArea 内另有守卫）
            if (currentSeaAreaIndex < fixSeaAreaNum && seaAreaNum > fixSeaAreaNum
                    && execSnapshot.isUnlistedAllowed()) {
                queryOceanPropList(execSnapshot);
            }
            JSONArray seaAreaVOs = jo.getJSONArray("seaAreaVOs");
            for (int i = 0; i < seaAreaVOs.length(); i++) {
                JSONObject seaAreaVO = seaAreaVOs.getJSONObject(i);
                JSONArray fishVOs = seaAreaVO.getJSONArray("fishVO");
                for (int j = 0; j < fishVOs.length(); j++) {
                    JSONObject fishVO = fishVOs.getJSONObject(j);
                    if (!fishVO.getBoolean("unlock") && "COMPLETED".equals(fishVO.getString("status"))) {
                        fish++;
                        String fishId = fishVO.getString("id");
                        String combined = combineFish(fishId, execSnapshot);
                        if (combined.startsWith("失败")) { fishFailed++; } else { fishSuccess++; }
                        fishDetail.append(fishDetail.length() == 0 ? "" : "；").append(combined);
                    }
                }
                if (seaAreaVO.has("seaAreaExtraCollectVO")) {
                    JSONObject seaAreaExtraCollectVO = seaAreaVO.getJSONObject("seaAreaExtraCollectVO");
                    String ExtraStatus = seaAreaExtraCollectVO.optString("status");
                    if (!ExtraStatus.equals("FINISHED")) {
                        JSONArray ExtrafishVOs = seaAreaExtraCollectVO.optJSONArray("fishVO");
                    if (ExtrafishVOs == null) {
                        continue;
                    }
                        for (int j = 0; j < ExtrafishVOs.length(); j++) {
                            JSONObject ExtrafishVO = ExtrafishVOs.getJSONObject(j);
                            if (!ExtrafishVO.getBoolean("unlock") && "COMPLETED".equals(ExtrafishVO.getString("status"))) {
                                fish++;
                                String ExtrafishId = ExtrafishVO.getString("id");
                                String combined = combineFish(ExtrafishId, execSnapshot);
                                if (combined.startsWith("失败")) { fishFailed++; } else { fishSuccess++; }
                                fishDetail.append(fishDetail.length() == 0 ? "" : "；").append(combined);
                            }
                        }
                    }
                }
            }
            // 「最后一个海域待解锁」是整份响应级别的判断，放在循环外，避免逐海域重复触发修复
            if (seaAreaVOs.length() > 0) {
                JSONObject lastSeaAreaVO = seaAreaVOs.getJSONObject(seaAreaVOs.length() - 1);
                if ("WAIT_FOR_UNLOCK".equals(lastSeaAreaVO.optString("status"))) {
                    repairSeaArea(execSnapshot);
                }
            }
            if (fish == 0) {
                // 主页提示说有得迎回/修复，详情里却一条凑齐的鱼都没有（多半是来修复的）；没活只记过程
                OceanLog.runtime("迎回鱼：海域详情里没有凑齐拼图的鱼");
            } else {
                // 逐鱼合并计数：一趟迎回只算一个内部任务
                OceanLog.task("迎回鱼", aggregateBucket(fishSuccess, fishFailed, 0),
                        (fishSuccess > 0 && fishFailed > 0 ? "部分完成：" : "") + fishDetail);
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySeaAreaDetailList err:", t);
            if (fish > 0) {
                OceanLog.task("迎回鱼", Log.Bucket.PARTIAL,
                        "部分完成：" + fishDetail + "；后异常（"
                                + t.getClass().getSimpleName() + "）");
            } else {
                reportException("迎回鱼", t);
            }
        }
    }

    /**
     * 开启新海域修复：没开关、每轮都查一遍海域详情，所以单独一项归属。
     * 多数轮次什么都开不了——那就明说跳过加原因，不留未上报。
     */
    private static void openWAIT_FOR_UNLOCK() {
        Log.configItem("开启新海域", "openWaitForUnlock", () -> {
            int acted = 0;
            try {
                JSONObject jo = new JSONObject(AntOceanRpcCall.querySeaAreaDetailList());
                if (!OceanLog.resultCodeOk(jo)) {
                    fail("开启新海域", "开启新海域", "开启新海域 · 海域详情查询",
                            "querySeaAreaDetailList", jo, "本轮没开成，下轮再看", "seaAreaCode=");
                    return;
                }
                //判断神秘海域
                boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
                if (awardSeaAreaCanCreateExtraCollect) {
                    acted++;
                    String args = "[{\"source\":\"chInfo_ch_appcenter__chsub_9patch\",\"uniqueId\":\"" + AntOceanRpcCall.getUniqueId() + "\"}]";
                    String Extrastr = ApplicationHook.requestString("alipay.antocean.ocean.h5.createSeaAreaExtraCollect", args);
                    reportExtraCollect(new JSONObject(Extrastr == null ? "{}" : Extrastr));
                }
                JSONArray seaAreaVOs = jo.getJSONArray("seaAreaVOs");
                JSONObject seaAreaVO = seaAreaVOs.getJSONObject(seaAreaVOs.length() - 1);
                String LastseaAreaStatus = seaAreaVO.optString("status");
                if (LastseaAreaStatus.equals("WAIT_FOR_UNLOCK")) {
                    acted++;
                    repairSeaArea(ExecContext.snapshot());
                }
                if (acted == 0) {
                    OceanLog.task("开启新海域", Log.Bucket.SKIPPED, "没有可开的神秘海域，最后一片也没待解锁");
                }
            } catch (Throwable t) {
                Log.err(TAG, "querySeaAreaDetailList err:", t);
                reportException("开启新海域", t);
            }
        });
    }

    private static void queryOceanPropList(ExecContext.Snapshot execSnapshot) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanPropList());
            if (OceanLog.resultCodeOk(jo)) {
                repairSeaArea(execSnapshot);
            } else {
                fail("修复海域", "修复海域", "修复海域 · 道具查询", "queryOceanPropList",
                        jo, "本轮没修复成，下轮再看", "source=ANT_FOREST");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryOceanPropList err:", t);
            reportException("修复海域", t);
        }
    }

    private static void switchOceanChapter() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanChapterList());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("切换章节", "切换章节", "切换章节 · 章节查询", "queryOceanChapterList",
                        jo, "本轮没切换章节，下轮再看", "source=atlasOcean");
                return;
            }
            String currentChapterCode = jo.getString("currentChapterCode");
            JSONArray chapterVOs = jo.getJSONArray("userChapterDetailVOList");
            boolean isFinish = false;
            String dstChapterCode = "";
            String dstChapterName = "";
            for (int i = 0; i < chapterVOs.length(); i++) {
                JSONObject chapterVO = chapterVOs.getJSONObject(i);
                int repairedSeaAreaNum = chapterVO.getInt("repairedSeaAreaNum");
                int seaAreaNum = chapterVO.getInt("seaAreaNum");
                if (chapterVO.getString("chapterCode").equals(currentChapterCode)) {
                    isFinish = repairedSeaAreaNum >= seaAreaNum;
                } else {
                    if (repairedSeaAreaNum >= seaAreaNum || !chapterVO.getBoolean("chapterOpen")) {
                        continue;
                    }
                    dstChapterName = chapterVO.getString("chapterName");
                    dstChapterCode = chapterVO.getString("chapterCode");
                }
            }
            // 当前系列没修完就不切，也不报——那不是一轮的活，报了每轮多一条跳过
            if (isFinish && !StringUtil.isEmpty(dstChapterCode)) {
                jo = new JSONObject(AntOceanRpcCall.switchOceanChapter(dstChapterCode));
                if (OceanLog.resultCodeOk(jo)) {
                    OceanLog.task("切换章节", Log.Bucket.SUCCESS,
                            "已切换到[" + dstChapterName + "]系列");
                } else {
                    fail("切换章节", "切换章节", "切换章节 · 切换", "switchOceanChapter",
                            jo, "本轮没切换成，下轮再看", "chapterCode=" + dstChapterCode);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "switchOceanChapter err:", t);
            reportException("切换章节", t);
        }
    }

    /** 帮清理聚合最终行：逐好友合并计数，只算一个内部任务。tally=[成功,跳过,失败] */
    private static void finishCleanOcean(int[] tally, String extraDetail) {
        int attempted = tally[0] + tally[1] + tally[2];
        if (attempted == 0 && extraDetail == null) {
            OceanLog.task("清理海域", Log.Bucket.SKIPPED, "没有可清理的好友海域");
            return;
        }
        Log.Bucket bucket = tally[0] > 0 && (tally[2] > 0 || extraDetail != null) ? Log.Bucket.PARTIAL
                : tally[2] > 0 || extraDetail != null ? Log.Bucket.FAILED
                : tally[0] > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED;
        String detail = (tally[0] > 0 && bucket == Log.Bucket.PARTIAL ? "部分完成：" : "")
                + "帮清理成功 " + tally[0] + " 位好友"
                + (tally[1] > 0 ? "，达上限跳过 " + tally[1] + " 位" : "")
                + (tally[2] > 0 ? "，失败 " + tally[2] + " 位" : "")
                + (extraDetail == null ? "" : "；" + extraDetail);
        OceanLog.task("清理海域", bucket, detail);
    }

    private void queryUserRanking() {
        int[] tally = new int[3];
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryUserRanking());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("清理海域", "清理海域", "清理海域 · 好友排行查询", "queryUserRanking",
                        jo, "本轮没帮好友清理，下轮再试", "source=ANT_FOREST");
                return;
            }
            if (limitFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                OceanLog.task("清理海域", Log.Bucket.SKIPPED, "今天帮好友清理已达上限");
                return;
            }
            JSONArray fillFlagVOList = jo.getJSONArray("fillFlagVOList");
            for (int i = 0; i < fillFlagVOList.length(); i++) {
                JSONObject fillFlag = fillFlagVOList.getJSONObject(i);
                if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                    cleanFriendOcean(fillFlag, tally);
                }
            }
            int pos = 20;
            List<String> idList = new ArrayList<>();
            JSONArray allRankingList = jo.getJSONArray("allRankingList");
            while (pos < allRankingList.length()) {
                JSONObject friend = allRankingList.getJSONObject(pos);
                String userId = friend.optString("userId", "");
                if (userId.equals(UserIdMap.getCurrentUid()) || userId.isEmpty()) {
                    pos++;
                    continue;
                }
                idList.add(userId);
                pos++;
                if (pos % 20 == 0) {
                    jo = new JSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
                    if (!OceanLog.resultCodeOk(jo)) {
                        if (tally[0] + tally[1] + tally[2] > 0) {
                            String message = diagnoseIntermediate("清理海域 · 好友标记查询",
                                    "fillUserFlag", jo, "后续好友本轮没查到，下轮再看",
                                    "batchSize=" + idList.size());
                            finishCleanOcean(tally, "后续好友查询失败：" + message);
                        } else {
                            fail("清理海域", "清理海域", "清理海域 · 好友标记查询",
                                    "fillUserFlag", jo, "本轮没帮好友清理，下轮再试",
                                    "batchSize=" + idList.size());
                        }
                        return;
                    }
                    fillFlagVOList = jo.getJSONArray("fillFlagVOList");
                    for (int i = 0; i < fillFlagVOList.length(); i++) {
                        JSONObject fillFlag = fillFlagVOList.getJSONObject(i);
                        if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                            cleanFriendOcean(fillFlag, tally);
                            if (limitFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                                finishCleanOcean(tally, null);
                                return;
                            }
                        }
                    }
                    idList.clear();
                }
            }
            if (!idList.isEmpty()) {
                jo = new JSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
                if (!OceanLog.resultCodeOk(jo)) {
                    if (tally[0] + tally[1] + tally[2] > 0) {
                        String message = diagnoseIntermediate("清理海域 · 好友标记查询",
                                "fillUserFlag", jo, "后续好友本轮没查到，下轮再看",
                                "batchSize=" + idList.size());
                        finishCleanOcean(tally, "后续好友查询失败：" + message);
                    } else {
                        fail("清理海域", "清理海域", "清理海域 · 好友标记查询",
                                "fillUserFlag", jo, "本轮没帮好友清理，下轮再试",
                                "batchSize=" + idList.size());
                    }
                    return;
                }
                fillFlagVOList = jo.getJSONArray("fillFlagVOList");
                for (int i = 0; i < fillFlagVOList.length(); i++) {
                    JSONObject fillFlag = fillFlagVOList.getJSONObject(i);
                    if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                        cleanFriendOcean(fillFlag, tally);
                        if (limitFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                            finishCleanOcean(tally, null);
                            return;
                        }
                    }
                }
            }
            finishCleanOcean(tally, null);
        } catch (Throwable t) {
            Log.err(TAG, "queryUserRanking err:", t);
            if (tally[0] + tally[1] + tally[2] > 0) {
                finishCleanOcean(tally, "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("清理海域", t);
            }
        }
    }

    /** 逐好友结果进 tally 聚合（不能清、不在名单里都不算任务），最终行由调用方出。 */
    private void cleanFriendOcean(JSONObject fillFlag, int[] tally) {
        if (!fillFlag.optBoolean("canClean")) {
            return;
        }
        try {
            String userId = fillFlag.getString("userId");
            boolean isCleanOcean = cleanOceanList.getValue().contains(userId);
            if (cleanOceanType.getValue() != CleanOceanType.CLEAN) {
                isCleanOcean = !isCleanOcean;
            }
            if (!isCleanOcean) {
                return;
            }
            int cleaned = cleanFriendOcean(userId);
            if (cleaned > 0) {
                TimeUtil.sleep(1000);
                tally[0]++;
            } else if (cleaned == 0) {
                tally[1]++;
            } else {
                tally[2]++;
            }
        } catch (Throwable t) {
            Log.err(TAG, "cleanFriendOcean err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
            tally[2]++;
        }
    }

    /**
     * 清一个好友的海域，自己不报计数——批量清理聚合后报，
     * 日常任务「帮好友清理垃圾」按任务报（试几个好友是过程，不是几个任务）。
     * 清理给的拼图在 cleanRewardVOS 里，原代码只记名字没解析数量，不编收益。
     * @return 1=清了，0=今天达上限，-1=失败
     */
    private int cleanFriendOcean(String userId) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryFriendPage(userId));
            if (!OceanLog.resultCodeOk(jo)) {
                diagnoseIntermediate("帮清理海域 · 好友主页查询", "queryFriendPage", jo,
                        "这位好友本轮没清成", "source=ANT_FOREST");
                return -1;
            }
            if (limitFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                return 0;
            }
            jo = new JSONObject(AntOceanRpcCall.cleanFriendOcean(userId));
            if (jo.has("resultDesc")) {
                if (jo.getString("resultDesc").contains("上限")) {
                    OceanLog.runtime("帮清理海域：" + jo.getString("resultDesc"));
                    Status.flagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT");
                    return 0;
                }
                diagnoseIntermediate("帮清理海域 · 清理好友", "cleanFriendOcean", jo,
                        "这位好友本轮没清成", "source=ANT_FOREST");
                return -1;
            }
            if (OceanLog.resultCodeOk(jo)) {
                JSONArray cleanRewardVOS = jo.getJSONArray("cleanRewardVOS");
                String piece = checkReward(cleanRewardVOS, ExecContext.snapshot());
                OceanLog.runtime("帮助[" + UserIdMap.getMaskName(userId) + "]清理海域"
                        + (piece.isEmpty() ? "" : "；" + piece));
                return 1;
            }
            diagnoseIntermediate("帮清理海域 · 清理好友", "cleanFriendOcean", jo,
                    "这位好友本轮没清成", "source=ANT_FOREST");
        } catch (Throwable t) {
            Log.err(TAG, "cleanFriendOcean err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
    }

    /**
     * 帮**一位**好友清理海洋，用于完成「每日任务：帮好友清理垃圾」。
     * <p>与 {@link #queryUserRanking()} 的批量清理不同：不受「清理海域|动作」「清理海域|好友列表」开关约束，
     * 只为完成该日常任务清理一个 canClean=true 的好友即止（官方动作实测 = queryFriendPage + cleanFriendOcean）。
     *
     * @return 1=清了一个，0=没有可清的好友或今天达上限，-1=查询失败或试的好友都没清成
     */
    private int helpCleanOneFriend() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryUserRanking());
            if (!OceanLog.resultCodeOk(jo)) {
                diagnoseIntermediate("帮好友清理垃圾 · 好友排行查询", "queryUserRanking", jo,
                        "本轮没找到可清理的好友", "source=ANT_FOREST");
                return -1;
            }
            int cleaned = cleanOneFromFillFlagList(jo.optJSONArray("fillFlagVOList"));
            if (cleaned > 0) {
                return 1;
            }
            // 排行榜中较后位置的好友可能没带 canClean 标记，向服务端补问一批（最多 20 个）
            JSONArray allRankingList = jo.optJSONArray("allRankingList");
            if (allRankingList == null) {
                return cleaned;
            }
            List<String> idList = new ArrayList<>();
            for (int i = 0; i < allRankingList.length() && idList.size() < 20; i++) {
                String userId = allRankingList.getJSONObject(i).optString("userId", "");
                if (userId.isEmpty() || userId.equals(UserIdMap.getCurrentUid())) {
                    continue;
                }
                idList.add(userId);
            }
            if (idList.isEmpty()) {
                return cleaned;
            }
            jo = new JSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
            if (!OceanLog.resultCodeOk(jo)) {
                diagnoseIntermediate("帮好友清理垃圾 · 好友标记查询", "fillUserFlag", jo,
                        "本轮没找到可清理的好友", "batchSize=" + idList.size());
                return -1;
            }
            int second = cleanOneFromFillFlagList(jo.optJSONArray("fillFlagVOList"));
            return second != 0 ? second : cleaned;
        } catch (Throwable t) {
            Log.err(TAG, "helpCleanOneFriend err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
    }

    /**
     * 从 fillFlagVOList 里挑一个好友清理，最多试 3 个，成功即止。
     * <p>只做"能不能清"的筛选，不看「好友列表」配置——配置为空时也要能完成日常任务。
     */
    /** @return 1=清了一个，0=没有可清的好友或达上限，-1=试了都没清成 */
    private int cleanOneFromFillFlagList(JSONArray fillFlagVOList) {
        if (fillFlagVOList == null) {
            return 0;
        }
        int tried = 0;
        boolean failed = false;
        try {
            for (int i = 0; i < fillFlagVOList.length() && tried < 3; i++) {
                JSONObject fillFlag = fillFlagVOList.optJSONObject(i);
                if (fillFlag == null || !fillFlag.optBoolean("canClean")) {
                    continue;
                }
                String userId = fillFlag.optString("userId", "");
                if (userId.isEmpty() || userId.equals(UserIdMap.getCurrentUid())) {
                    continue;
                }
                tried++;
                int cleaned = cleanFriendOcean(userId);
                if (cleaned > 0) {
                    return 1;
                }
                failed = failed || cleaned < 0;
            }
        } catch (Throwable t) {
            Log.err(TAG, "cleanOneFromFillFlagList err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
            return -1;
        }
        return failed ? -1 : 0;
    }

    private void queryTaskList() {
        int reported = 0;
        int received = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryTaskList());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("海洋任务", "海洋任务", "海洋任务 · 任务列表查询", "queryTaskList",
                        jo, "本轮海洋任务没跑，下轮再试", "sceneCode=ANTOCEAN_TASK");
                return;
            }
            JSONArray ja = jo.getJSONArray("antOceanTaskVOList");
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                String taskStatus = jo.optString("taskStatus");
                String sceneCode = jo.getString("sceneCode");
                String taskType = jo.getString("taskType");
                JSONObject bizInfo = new JSONObject(jo.getString("bizInfo"));
                String taskTitle = bizInfo.optString("taskTitle");
                if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                    received++;
                    continue;
                }
                // 这轮做成的档位键 → 完成是否已确认；领奖按这些键转移，多档任务不另造一个
                Map<String, Boolean> doneKeys = new LinkedHashMap<>();
                if (TaskStatus.TODO.name().equals(taskStatus)) {
                    reported++;
                    if (!finishOceanTask(jo, doneKeys)) {
                        continue;
                    }
                } else {
                    reported++;
                }
                TimeUtil.sleep(500);

                receiveTaskAward(sceneCode, taskType, taskTitle, doneKeys);
            }
            if (reported == 0) {
                OceanLog.task("海洋任务", Log.Bucket.SKIPPED, received > 0 ? "任务都已领取" : "服务端没下发任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryTaskList err:", t);
            reportException("海洋任务", t);
        }
    }

    /**
     * 日常任务领奖，并按这轮做成的档位键转移状态（完成和领奖是一个任务，不双计）。
     * 列表上本来就是已完成的没有档位键，按任务本身的键报；
     * 伪申报刚发出的档领奖没领到仍是待处理，已确认的档没领到算失败。
     */
    private static void receiveTaskAward(String sceneCode, String taskType, String taskTitle,
                                         Map<String, Boolean> doneKeys) {
        if (doneKeys.isEmpty()) {
            doneKeys.put("ocean::" + sceneCode + "/" + taskType, true);
        }
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.receiveTaskAward(sceneCode, taskType));
            TimeUtil.sleep(500);
            if (OceanLog.success(jo)) {
                String awardCount = jo.optString("incAwardCount");
                for (String key : doneKeys.keySet()) {
                    Log.reportTask(key, true);
                }
                OceanLog.result("海洋任务[" + taskTitle + "] 完成：获得 " + awardCount + " 块拼图");
                try { Log.addReward("拼图", Long.parseLong(awardCount.trim())); } catch (Throwable ignored) { }
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）。
            // 复核确认的没拿到拼图数，不编收益
            TimeUtil.sleep(800);
            boolean claimed = TaskAward.confirmReceivedOrBlackList("海洋任务领取",
                    k -> probeOceanStatus(sceneCode, taskType), taskTitle, taskTitle,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanAntiepTaskList", taskTitle, jo),
                    OceanLog::runtime);
            boolean anyConfirmed = false;
            for (Map.Entry<String, Boolean> e : doneKeys.entrySet()) {
                anyConfirmed = anyConfirmed || e.getValue();
                Log.reportTask(e.getKey(), claimed ? Log.Bucket.SUCCESS
                        : e.getValue() ? Log.Bucket.FAILED : Log.Bucket.PENDING);
            }
            if (claimed) {
                OceanLog.result("海洋任务[" + taskTitle
                        + "] 完成：复核已领取，拼图数领奖回包未确认，不计收益");
            } else if (anyConfirmed) {
                // 计数已按档位键报过，这里只补最终行与诊断，不再同键重复定论
                OceanLog.result("海洋任务[" + taskTitle + "] 失败：领奖未确认（"
                        + OceanLog.messageOf(jo) + "）");
                diagnoseIntermediate("海洋任务[" + taskTitle + "] · 领奖", "receiveTaskAward",
                        jo, "已交自动拉黑判定，下轮再看",
                        "sceneCode=" + sceneCode + "；taskType=" + taskType);
            } else {
                OceanLog.result("海洋任务[" + taskTitle + "] 待处理：伪申报后领奖未确认（"
                        + OceanLog.messageOf(jo) + "），下轮复核");
                diagnoseIntermediate("海洋任务[" + taskTitle + "] · 领奖", "receiveTaskAward",
                        jo, "已交自动拉黑判定，下轮复核",
                        "sceneCode=" + sceneCode + "；taskType=" + taskType);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                boolean anyConfirmed = false;
                for (Map.Entry<String, Boolean> e : doneKeys.entrySet()) {
                    anyConfirmed = anyConfirmed || e.getValue();
                    Log.reportTask(e.getKey(), e.getValue() ? Log.Bucket.FAILED : Log.Bucket.PENDING);
                }
                OceanLog.result("海洋任务[" + taskTitle + "] "
                        + (anyConfirmed ? "失败" : "待处理") + "：领奖异常（"
                        + t.getClass().getSimpleName() + "），本轮结果未确认");
            }
        }
    }

    /**
     * 做一个海洋任务并上报它（每条返回路都有上报，handle 的档位由框架报）。
     * @param doneKeys 出参：这轮做成的档位键 → 完成是否已确认，领奖按它转移
     */
    private Boolean finishOceanTask(JSONObject task, Map<String, Boolean> doneKeys) {
        String key = "ocean::" + task.optString("sceneCode") + "/" + task.optString("taskType");
        try {
            if (task.has("taskProgress")) {
                // 进度类任务（如"连续N天来海洋"）无法用 RPC 直接完成，也不能拉黑（否则会永久跳过真任务）。
                // 常驻列表、每轮结果相同；静默，只计数（与周期任务跳过同类）
                Log.reportTask(key, Log.Bucket.SKIPPED);
                return false;
            }
            // 周期/持续型任务：跳过，不尝试也不拉黑（常驻列表、每轮结果相同；静默，只计数）
            if (TaskAttemptPolicy.isCyclicTask(task)) {
                Log.reportTask(key, Log.Bucket.SKIPPED);
                return false;
            }
            JSONObject bizInfo = new JSONObject(task.getString("bizInfo"));
            String taskTitle = bizInfo.optString("taskTitle");
            //黑名单任务跳过
            if (AntOceanAntiepTaskList.getValue().contains(taskTitle)) {
                Log.reportTask(key, Log.Bucket.SKIPPED);
                return false;
            }
            String sceneCode = task.getString("sceneCode");
            String taskType = task.getString("taskType");
            // 答题任务走独立流程
            if (taskTitle.equals("每日任务：答题学海洋知识")) {
                int answered = answerQuestion();
                if (answered > 0) {
                    OceanLog.runtime("海洋任务[" + taskTitle + "]答题已提交，去领奖");
                    Log.reportTask(key, true);
                    doneKeys.put(key, true);
                    return true;
                }
                OceanLog.task(key, "海洋任务[" + taskTitle + "]",
                        answered == 0 ? Log.Bucket.SKIPPED : Log.Bucket.FAILED,
                        answered == 0 ? "今天已答过" : "答题未完成，下轮再试");
                return false;
            }
            // 帮好友清理垃圾：服务端 bizInfo.autoCompleteTask=false ⇒ finishTask 必被拒（400000040 不支持rpc调用）。
            // 实测（2026-09-22 抓包 logs/chk_ocean）官方动作 = queryFriendPage + cleanFriendOcean(cleanedUserId)，
            // 清理成功后服务端**自行**把该任务翻成 FINISHED，随后由调用点的 receiveTaskAward 领奖，
            // 全程没有 finishTask，也不需要客户端申报
            if ("FRIENDRUBBISCLEAN_EVERYDAY_NEW".equals(taskType) || taskTitle.contains("帮好友清理垃圾")) {
                int cleaned = helpCleanOneFriend();
                if (cleaned > 0) {
                    OceanLog.runtime("海洋任务[" + taskTitle + "]已帮好友清理垃圾，去领奖");
                    Log.reportTask(key, true);
                    doneKeys.put(key, true);
                    return true;
                }
                // 没好友可清是条件不满足；排行榜查询失败或试的好友都被拒才是失败
                OceanLog.task(key, "海洋任务[" + taskTitle + "]",
                        cleaned == 0 ? Log.Bucket.SKIPPED : Log.Bucket.FAILED,
                        cleaned == 0 ? "本次没找到可清理的好友或今天已达上限"
                                : "帮好友清理未完成，下轮再试");
                return false;
            }
            // 限时任务不自动完成（自动完成易触发风控），显式记录而不是静默跳过
            if (taskTitle.startsWith("限时任务：")) {
                OceanLog.task(key, "海洋任务[" + taskTitle + "]", Log.Bucket.SKIPPED,
                        "限时任务不自动完成");
                return false;
            }
            // 其余 TODO 一律尝试完成：原先按中文文案 + taskType 白名单精确分派，服务端一改文案
            // 或换个 taskType 变体就会整类任务一个请求都不发（列表拿到了却没动作、日志也没有）。
            // 做不了的由自动拉黑机制接管，避免用"服务端字符串精确相等"这种不稳定假设当开关
            // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
            // 多次任务（rightsTimesLimit>1）一次补齐：逐档取不同的策略键，否则第一档落下当日标记后
            // 后续档位全被挡下、任务停在第一档
            int rightsTimes = task.optInt("rightsTimes", 0);
            int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
            int remain = rightsTimesLimit > rightsTimes ? rightsTimesLimit - rightsTimes : 1;
            boolean progressed = false;
            for (int cnt = 0; cnt < remain; cnt++) {
                String tierKey = "ocean::" + sceneCode + "/" + taskType + "#" + (rightsTimes + cnt);
                Outcome outcome = TaskAttemptPolicy.handle(
                        tierKey, taskTitle, null,
                        () -> attemptFinishOceanTask(sceneCode, taskType, taskTitle), OceanLog::result,
                        new TaskAttemptPolicy.Site("AntOceanAntiepTaskList", "海洋任务", taskType, sceneCode,
                                (k) -> probeOceanStatus(sceneCode, taskType))
                                // 本家值：任务场景 + ANTFOCEAN
                                .withScene(sceneCode).withSource("ANTFOCEAN"));
                if (outcome == Outcome.TRIED_TODAY || outcome == Outcome.SKIPPED) {
                    break;
                }
                progressed = progressed || outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
                if (outcome == Outcome.DONE || outcome == Outcome.TRIGGERED) {
                    doneKeys.put(tierKey, outcome == Outcome.DONE);
                }
                if (outcome != Outcome.DONE && outcome != Outcome.TRIGGERED) {
                    break; // 做不了就收手，不再空转剩余次数
                }
                TimeUtil.sleep(1000);
            }
            return progressed;
        } catch (Throwable t) {
            Log.err(TAG, "finishOceanTask err:", t);
            reportException(key, "海洋任务", t);
        }
        return false;
    }

    /** 海洋任务完成上报：做不了的只记一行、不拉黑；"不支持rpc"交给通用类伪申报 */
    private static Outcome attemptFinishOceanTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.finishTask(sceneCode, taskType));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanAntiepTaskList", taskTitle, jo);
            if (OceanLog.success(jo)) {
                OceanLog.runtime("海洋任务[" + taskTitle + "]完成上报已确认");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                OceanLog.runtime("海洋任务[" + taskTitle + "]完成上报遇临时故障（"
                        + OceanLog.messageOf(jo) + "），下轮重试");
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                OceanLog.runtime("海洋任务[" + taskTitle + "]不支持直接完成上报，转伪申报");
                return Outcome.UNSUPPORTED;
            }
            OceanLog.runtime("海洋任务[" + taskTitle + "]未完成，需在支付宝内手动完成（"
                    + OceanLog.messageOf(jo) + "）");
            diagnoseIntermediate("海洋任务[" + taskTitle + "] · 完成上报", "finishTask", jo,
                    "已交自动拉黑判定，今天不再试",
                    "sceneCode=" + sceneCode + "；taskType=" + taskType);
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "finishOceanTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉海洋任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeOceanStatus(String sceneCode, String taskType) {
        // statusOf 返回 null 表示该项不匹配
        return TaskAttemptPolicy.probeByList(TAG, AntOceanRpcCall::queryTaskList, "antOceanTaskVOList",
                jo -> OceanLog.resultCodeOk(jo),
                t -> sceneCode.equals(t.optString("sceneCode")) && taskType.equals(t.optString("taskType"))
                        ? t.optString("taskStatus") : null);
    }

    // 海洋答题任务。返回 1=提交了，0=今天已答过，-1=拿题或提交失败；
    // 计数由调用方按任务的键报，这里再报一条「海洋答题」会把一个任务数成两个
    private int answerQuestion() {
        // 与海洋其它任务一致：当天成功过就不再重复请求（服务端的 answered 只作兜底）；
        // ✓海洋任务强制选中时绕答题已答标记，服务端 answered 状态兜底
        if (doneToday("Ocean::ANSWER_QUESTION", queryTaskList)) {
            return 0;
        }
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.getQuestion());
            if (!OceanLog.resultCodeOk(jo)) {
                diagnoseIntermediate("海洋答题 · 取题", "getQuestion", jo,
                        "本轮没答成，下轮再试", "activityId=363");
                return -1;
            }
            if (jo.getBoolean("answered")) {
                OceanLog.runtime("海洋答题：问题已经被回答过，跳过答题流程");
                return 0;
            }
            String questionId = jo.getString("questionId");
            JSONArray options = jo.getJSONArray("options");
            if (options.length() == 0) {
                diagnoseIntermediateRaw("海洋答题 · 取题", "getQuestion", "EMPTY_OPTIONS",
                        "服务端没给答题选项", jo.toString(),
                        "本轮没答成，下轮再试", "activityId=363");
                return -1;
            }
            // 与蚂蚁新村每日答题用的是同一个 dada 接口，这里同样交给 AI 作答
            String title = jo.optString("title");
            java.util.List<String> optionList = JsonUtil.jsonArrayToList(options);
            String answer = AnswerAI.getAnswer(title, optionList, "海洋答题");
            TimeUtil.sleep(500);
            jo = new JSONObject(AntOceanRpcCall.submitAnswer(answer, questionId));
            AnswerAI.reportResult(title, optionList, answer, AnswerAI.probeCorrect(jo, "海洋答题"), "海洋答题");
            if (OceanLog.resultCodeOk(jo)) {
                OceanLog.runtime("海洋答题：答案已提交");
                Status.flagToday("Ocean::ANSWER_QUESTION");
                return 1;
            }
            diagnoseIntermediate("海洋答题 · 提交", "submitAnswer", jo,
                    "本轮没答成，下轮再试", "activityId=363");
        } catch (Throwable t) {
            Log.err(TAG, "answerQuestion err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
    }

    // 制作万能拼图
    private static void exchangeUniversalPiece() {
        int batch = 0;
        int successBatch = 0;
        int totalExchanged = 0;
        boolean failed = false;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanPropList());
            if (!OceanLog.resultCodeOk(jo)) {
                fail("万能拼图制作", "万能拼图制作", "万能拼图制作 · 道具查询",
                        "queryOceanPropList", jo, "本轮没制作，下轮再试", "source=ANT_FOREST");
                return;
            }
            int duplicatePieceNum = jo.getInt("duplicatePieceNum");
            if (duplicatePieceNum < 10) {
                OceanLog.task("万能拼图制作", Log.Bucket.SKIPPED,
                        "重复拼图不到10块（现" + duplicatePieceNum + "块）");
                return;
            }
            while (duplicatePieceNum >= 10) {
                int exchangeNum = Math.min(duplicatePieceNum / 10, 50);
                batch++;
                int exchanged = exchangeUniversalPiece(exchangeNum);
                if (exchanged < 0) {
                    failed = true;
                    break;
                }
                successBatch++;
                totalExchanged += exchanged;
                TimeUtil.sleep(1000);
                duplicatePieceNum -= exchangeNum * 10;
            }
            // 逐批合并计数；收益按每批回包 exchangeNum 累计后一次记
            Log.addReward("万能拼图", totalExchanged);
            OceanLog.task("万能拼图制作", failed ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                    (successBatch > 0 && failed ? "部分完成：" : "")
                            + "制作万能拼图*" + totalExchanged + "（" + successBatch + " 批）"
                            + (failed ? "，后续批次失败" : ""));
        } catch (Throwable t) {
            Log.err(TAG, "exchangeUniversalPiece error:", t);
            if (batch > 0) {
                Log.addReward("万能拼图", totalExchanged);
                OceanLog.task("万能拼图制作", Log.Bucket.PARTIAL,
                        "部分完成：已制作万能拼图*" + totalExchanged + " 后异常（"
                                + t.getClass().getSimpleName() + "）");
            } else {
                reportException("万能拼图制作", t);
            }
        }
    }

    /** @return 本批回包确认的制作数，失败 -1 */
    private static int exchangeUniversalPiece(int number) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.exchangeUniversalPiece(number));
            if (OceanLog.resultCodeOk(jo)) {
                String duplicatePieceNum = jo.getString("duplicatePieceNum");
                String exchangeNum = jo.getString("exchangeNum");
                OceanLog.runtime("制作万能拼图*" + exchangeNum
                        + "，剩余重复拼图*" + duplicatePieceNum);
                try {
                    return Integer.parseInt(exchangeNum.trim());
                } catch (Throwable ignored) {
                    return 0;
                }
            }
            diagnoseIntermediate("万能拼图制作 · 制作", "exchangeProp", jo,
                    "这批没制作成，本轮停手", "exchangeNum=" + number + "；propCode=UNIVERSAL_PIECE");
        } catch (Throwable t) {
            Log.err(TAG, "exchangeUniversalPiece error:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
    }

    /** 万能拼图使用聚合最终行。tally=[迎回成功鱼数,失败鱼数,已用拼图数] */
    private static void finishUseUniversalPiece(int[] tally, int totalHolds, String extraDetail) {
        if (tally[0] + tally[1] == 0 && extraDetail == null) {
            OceanLog.task("万能拼图使用", Log.Bucket.SKIPPED,
                    totalHolds <= 0 ? "没有万能拼图" : "没有缺拼图的鱼");
            return;
        }
        Log.Bucket bucket = tally[0] > 0 && (tally[1] > 0 || extraDetail != null) ? Log.Bucket.PARTIAL
                : tally[1] > 0 || extraDetail != null ? Log.Bucket.FAILED : Log.Bucket.SUCCESS;
        OceanLog.task("万能拼图使用", bucket,
                (tally[0] > 0 && bucket == Log.Bucket.PARTIAL ? "部分完成：" : "")
                        + "使用万能拼图*" + tally[2] + "，迎回 " + tally[0] + " 条鱼"
                        + (tally[1] > 0 ? "，失败 " + tally[1] + " 条" : "")
                        + (extraDetail == null ? "" : "；" + extraDetail));
    }

    // 使用万能拼图
    private static void useUniversalPiece() {
        int[] tally = new int[3];
        int totalHolds = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanPropList("UNIVERSAL_PIECE"));
            if (!OceanLog.resultCodeOk(jo)) {
                fail("万能拼图使用", "万能拼图使用", "万能拼图使用 · 道具查询",
                        "queryOceanPropList", jo, "本轮没使用，下轮再试",
                        "propTypeList=UNIVERSAL_PIECE");
                return;
            }
            JSONArray oceanPropVOByTypeList = jo.getJSONArray("oceanPropVOByTypeList");
            for (int i = 0; i < oceanPropVOByTypeList.length(); i++) {
                JSONObject oceanPropVO = oceanPropVOByTypeList.getJSONObject(i);
                int holdsNum = oceanPropVO.getInt("holdsNum");
                totalHolds += holdsNum;
                int pageNum = 0;
                boolean hasMore = true;
                // 兜底：最多翻 50 页。原先只看 hasMore，服务端若恒返回 true 且每页都没消耗，会无限翻页发 RPC
                while (holdsNum > 0 && hasMore && pageNum < 50) {
                    pageNum++;
                    jo = new JSONObject(AntOceanRpcCall.queryFishList(pageNum));
                    if (!OceanLog.resultCodeOk(jo)) {
                        if (tally[0] + tally[1] > 0) {
                            String message = diagnoseIntermediate("万能拼图使用 · 鱼列表查询",
                                    "queryFishList", jo, "后续页本轮没查到，下轮再看",
                                    "pageNum=" + pageNum);
                            finishUseUniversalPiece(tally, totalHolds,
                                    "后续鱼列表查询失败：" + message);
                        } else {
                            fail("万能拼图使用", "万能拼图使用", "万能拼图使用 · 鱼列表查询",
                                    "queryFishList", jo, "本轮没使用，下轮再试",
                                    "pageNum=" + pageNum);
                        }
                        return;
                    }
                    hasMore = jo.optBoolean("hasMore");
                    if (!jo.has("fishVOS")) {
                        if (tally[0] + tally[1] > 0) {
                            diagnoseIntermediateRaw("万能拼图使用 · 鱼列表查询", "queryFishList",
                                    "MISSING_FISH_LIST", "服务端没给鱼列表", jo.toString(),
                                    "后续页本轮没查到，下轮再看", "pageNum=" + pageNum);
                            finishUseUniversalPiece(tally, totalHolds, "后续鱼列表查询失败：服务端没给鱼列表");
                        } else {
                            failRaw("万能拼图使用", "万能拼图使用", "万能拼图使用 · 鱼列表查询",
                                    "queryFishList", "MISSING_FISH_LIST", "服务端没给鱼列表",
                                    jo.toString(), "本轮没使用，下轮再试", "pageNum=" + pageNum);
                        }
                        return;
                    }
                    JSONArray fishVOS = jo.getJSONArray("fishVOS");
                    int used = useUniversalPiece(fishVOS, holdsNum, tally);
                    if (used <= 0) {
                        // 本页没有可用拼图（或替换失败）：持有数不会减少，继续翻页也是空转，直接结束
                        break;
                    }
                    holdsNum -= used;
                }
            }
            finishUseUniversalPiece(tally, totalHolds, null);
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            if (tally[0] + tally[1] > 0) {
                finishUseUniversalPiece(tally, totalHolds,
                        "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("万能拼图使用", t);
            }
        }
    }

    private static int useUniversalPiece(JSONArray fishVOS, int holdsNum, int[] tally) {
        int count = 0;
        try {
            for (int i = 0; i < fishVOS.length() && count < holdsNum; i++) {
                JSONObject fishVO = fishVOS.getJSONObject(i);
                if (!fishVO.has("pieces")) {
                    continue;
                }
                count += useUniversalPiece(fishVO, holdsNum - count, tally);
            }
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
            tally[1]++;
        }
        return count;
    }

    private static int useUniversalPiece(JSONObject fishVO, int holdsNum, int[] tally) {
        JSONArray assetsDetails = new JSONArray();
        try {
            int order = fishVO.getInt("order");
            String name = fishVO.getString("name");
            JSONArray pieces = fishVO.getJSONArray("pieces");
            for (int i = 0; i < pieces.length(); i++) {
                JSONObject piece = pieces.getJSONObject(i);
                if (piece.getInt("num") > 1) {
                    continue;
                }
                JSONObject assetsDetail = new JSONObject();
                assetsDetail.put("assets", order);
                assetsDetail.put("assetsNum", 1);
                assetsDetail.put("attachAssets", Integer.parseInt(piece.getString("id")));
                assetsDetail.put("propCode", "UNIVERSAL_PIECE");
                assetsDetails.put(assetsDetail);
                if (assetsDetails.length() == holdsNum) {
                    break;
                }
            }
            if (useUniversalPiece(assetsDetails, name, holdsNum - assetsDetails.length(), tally)) {
                TimeUtil.sleep(1000);
                return assetsDetails.length();
            }
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
            tally[1]++;
        }
        return 0;
    }

    private static Boolean useUniversalPiece(JSONArray assetsDetails, String name, int holdsNum, int[] tally) {
        try {
            if (assetsDetails.length() == 0) {
                // 这条鱼不缺拼图，不算任务
                return false;
            }
            JSONObject jo = new JSONObject(AntOceanRpcCall.useUniversalPiece(assetsDetails));
            if (OceanLog.resultCodeOk(jo)) {
                int userCount = assetsDetails.length();
                OceanLog.runtime("使用万能拼图*" + userCount + "迎回[" + name
                        + "]，剩余万能拼图*" + holdsNum);
                Log.addSpending("万能拼图", userCount);
                tally[0]++;
                tally[2] += userCount;
                return true;
            }
            diagnoseIntermediate("万能拼图使用 · 使用", "usePropByType", jo,
                    "这条鱼本轮没迎回，下轮再看", "propCode=UNIVERSAL_PIECE；fish=" + name);
            tally[1]++;
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
            tally[1]++;
        }
        return false;
    }

    public interface CleanOceanType {

        int NONE = 0;
        int CLEAN = 1;
        int NOT_CLEAN = 2;

        String[] nickNames = {"不清理海域", "清理已选好友", "清理未选好友"};

    }

    // ========== 神秘海洋（摸鱼）相关方法 ==========

    /**
     * 神秘海洋主方法。三段是否跑由 run 分发处按选择门控+开关算好传入：
     * 本体（状态/主页/摸鱼）△、点赞 ✓、任务 ✓ 各自独立，只选点赞/任务
     * 不顺带状态查询（画鱼开通分支在状态段内）与主页解救/摸鱼。
     */
    private void antfishRun(boolean fishBodyRun, boolean fishAppraiseRun, boolean fishTaskRun) {
        try {
            if (fishBodyRun) {
                // 1. 查询海洋状态
                if (!antfishQueryStatus()) {
                    return;
                }

                // 2. 查询主页信息
                antfishQueryHomePage();
            }

            // 3. 点赞得能量
            if (fishAppraiseRun) {
                antfishAppraiseFish();
            }

            // 4. 查询并处理任务
            if (fishTaskRun) {
                antfishHandleTasks();
            }

            // 5. 执行摸鱼
            if (fishBodyRun) {
                touchfish();
            }


        } catch (Throwable t) {
            Log.err(TAG, "antfishRun err:", t);
            reportException("海洋摸鱼", t);
        }
    }

    /**
     * 查询海洋状态
     */
    private boolean antfishQueryStatus() {
        try {
            String result = AntOceanRpcCall.antfishStatus();
            JSONObject jo = new JSONObject(result);

            if (OceanLog.resultCodeOk(jo)) {
                String fishStatus = jo.optString("fishStatus", "DEFAULT_AI_FISH");
                int level = jo.optInt("level", 0);
                OceanLog.runtime("摸鱼状态：鱼状态[" + fishStatus + "]等级 " + level);
                if("DEFAULT_AI_FISH".equals(fishStatus)){
                    // ✗画鱼开通整项不列：弹窗轮抑制开通分支，未开通只记待处理，
                    // 不顺带开通；仅非弹窗轮按摸鱼开关照旧画鱼开通
                    if (!unlistedAllowed()) {
                        OceanLog.task("开通摸鱼", Log.Bucket.PENDING,
                                "摸鱼未开通，弹窗轮不自动画鱼开通，等定时轮按开关开通或手动开通");
                        return false;
                    }
                    drawFish();
                }
                return true;
            }
            fail("摸鱼状态", "摸鱼状态", "摸鱼状态 · 查询", "antfishStatus", jo,
                    "本轮摸鱼流程结束，下轮再试", "source=chInfo_ch_appcollect__chsub_my-recentlyUsed");
        } catch (Throwable t) {
            Log.err(TAG, "antfishQueryStatus err:", t);
            reportException("摸鱼状态", t);
        }
        return false;
    }

    /**
     * 查询主页信息
     */
    private void antfishQueryHomePage() {
        try {
            String result = AntOceanRpcCall.antfishHomepage();
            JSONObject jo = new JSONObject(result);

            if (OceanLog.resultCodeOk(jo)) {
                // 获取当前赛季信息
                String seasonTitle = "";
                String seasonId = "";
                String projectName = "";
                String region = "";
                String fishLevelName = "";
                String fishInteractStatus= "";
                String nickName = "";
                int touchEnergy = 0;
                int touchTotal = 0;
                int remainTouchChance = 0;
                JSONObject currentSeasonInfo = jo.optJSONObject("currentSeasonInfo");
                if (currentSeasonInfo != null) {
                    seasonId = currentSeasonInfo.optString("seasonId", "");
                    seasonTitle = "";
                    JSONObject extInfo = currentSeasonInfo.optJSONObject("extInfo");
                    if (extInfo != null) {
                        seasonTitle = extInfo.optString("seasonTitle", "");
                    }
                }

                // 获取能量
                long energy = jo.optLong("energy", 0);

                // 获取项目信息
                JSONObject project = jo.optJSONObject("project");
                if (project != null) {
                    projectName = project.optString("projectName", "");
                    region = project.optString("region", "");
                }
                // 获取摸鱼信息
                JSONObject myFish = jo.optJSONObject("myFish");
                if (myFish != null) {
                    nickName = myFish.optString("nickName", "");
                    touchEnergy = myFish.optInt("touchEnergy", 0);

                    // 获取鱼等级信息
                    JSONObject currentLevel = myFish.optJSONObject("currentLevel");
                    if (currentLevel != null) {
                        fishLevelName = currentLevel.optString("name", "");
                    }
                    JSONObject interactVO = myFish.optJSONObject("interactVO");
                    if (interactVO != null) {
                        touchTotal = interactVO.optInt("touchTotal", 0);
                        fishInteractStatus = interactVO.optString("fishInteractStatus", "");
                        remainTouchChance = interactVO.optInt("remainTouchChance", 0);
                        
                        // 解析鱼主人信息
                        JSONObject owner = interactVO.optJSONObject("owner");
                        if (owner != null) {
                            String ownerNickName = owner.optString("nickName", "");
                            if (!ownerNickName.isEmpty()) {
                                OceanLog.runtime("摸鱼主页：当前鱼状态[" + fishInteractStatus
                                        + "]主人[" + ownerNickName + "]");
                            }
                        }
                    }
                }
                OceanLog.runtime("摸鱼主页：当前赛季[" + seasonTitle + "](" + seasonId + ")项目[" + projectName
                        + "](" + region + ")用户[" + nickName + "]鱼状态[" + fishInteractStatus
                        + "]等级[" + fishLevelName + "]可摸鱼 " + remainTouchChance
                        + " 次，累计摸 " + touchTotal + " 次，累计获得能量 "
                        + touchEnergy + "g（总 " + energy + "g）");
                //鱼被困了，解救鱼
                if("CAPTURED".equals(fishInteractStatus)){
                    rescueFish();
                }
            } else {
                fail("摸鱼主页", "摸鱼主页", "摸鱼主页 · 查询", "antfishHomepage", jo,
                        "本轮没查到摸鱼主页，后续摸鱼照常试", "source=ANT_OCEAN");
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishQueryHomePage err:", t);
            reportException("摸鱼主页", t);
        }
    }

    private boolean drawFish() {
        try {
            // 鱼图片URL列表
            String[] fishImgUrls = {
                "https://mdn.alipayobjects.com/afts/img/JNVwTJAPzqMAAAAAQOAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/ZK3FTK8eQ-IAAAAAQIAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/Se_RQ7215tsAAAAAQQAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/n8yQSYH-lvgAAAAAQGAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/_rKKT6IJRWcAAAAAQKAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/_zy6QaSffRMAAAAAQGAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/3tFWT43StnAAAAAAQHAAAAgA9KBtAQJr/original?bz=ai_fish"
            };
            
            // 随机选择一张图片
            int randomIndex = (int) (Math.random() * fishImgUrls.length);
            String imgUrl = fishImgUrls[randomIndex];
            
            // 从URL中提取imgId（img/和/original之间的部分）
            String imgId = imgUrl.substring(imgUrl.indexOf("img/") + 4, imgUrl.indexOf("/original"));
            
            String result = AntOceanRpcCall.drawFish(imgId, imgUrl);
            JSONObject jo = new JSONObject(result);

            if (OceanLog.resultCodeOk(jo)) {
                Toast.show("开通摸鱼🐟提交画鱼成功");
                OceanLog.task("开通摸鱼", Log.Bucket.SUCCESS, "提交画鱼成功");
                return true;
            }
            fail("开通摸鱼", "开通摸鱼", "开通摸鱼 · 提交画鱼", "drawFish", jo,
                    "本轮没开通成，下轮再试", "source=ANT_OCEAN");
        } catch (Throwable t) {
            Log.err(TAG, "antfishFinishTask err:", t);
            reportException("开通摸鱼", t);
        }
        return false;
    }

    //解救鱼
    private boolean rescueFish() {
        try {
            String result = AntOceanRpcCall.rescueFish();
            JSONObject jo = new JSONObject(result);
            if (OceanLog.resultCodeOk(jo)) {
                String detail = "解救成功";
                JSONObject myFish = jo.optJSONObject("myFish");
                if (myFish != null) {
                    JSONObject interactVO = myFish.optJSONObject("interactVO");
                    if (interactVO != null) {
                        String fishInteractStatus = interactVO.optString("fishInteractStatus", "");
                        int remainChance = interactVO.optInt("remainTouchChance", 0);
                        int touchTotal = interactVO.optInt("touchTotal", 0);
                        detail = "解救成功[" + fishInteractStatus + "]，可摸鱼 "
                                + remainChance + " 次，累计摸鱼 " + touchTotal + " 次";
                        Toast.show("摸鱼解救🐟解救成功[" + fishInteractStatus + "]");
                    }
                }
                OceanLog.task("解救鱼", Log.Bucket.SUCCESS, detail);
                return true;
            }
            fail("解救鱼", "解救鱼", "解救鱼 · 解救", "rescueFish", jo,
                    "本轮没解救成，下轮再试", "source=ANT_OCEAN");
        } catch (Throwable t) {
            Log.err(TAG, "rescueFish err:", t);
            reportException("解救鱼", t);
        }
        return false;
    }

    /**
     * 点赞别人的鱼得能量。
     * <p>点赞(LIKE)与点踩(DISLIKE)奖励相同，均为每次 1g，此处固定用 LIKE，不伤他人。
     * <p>每日上限由服务端 {@code appraiseRewardRemainNum} 给出（实测满额 30 次），归零即停。
     * <p>一次列表可批量评价：列表每页约 10 条，逐条评完再重拉，避免每条都拉一次列表。
     */
    private void antfishAppraiseFish() {
        if (limitFlagToday("Ocean::FISH_APPRAISE_LIMIT")) {
            OceanLog.task("摸鱼点赞", Log.Bucket.SKIPPED, "今天点赞次数已达上限");
            return;
        }
        int totalEnergy = 0;
        int count = 0;
        boolean failed = false;
        JSONObject lastFailJo = null;
        String lastFailStage = "";
        String lastFailApi = "";
        try {
            // 护底：服务端若一直返回可评价的鱼（评价过却仍标 canAppraise），避免死循环
            final int MAX_APPRAISE = 40;
            outer:
            while (count < MAX_APPRAISE) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.antfishQueryNeedAppraiseFishList());
                if (!OceanLog.resultCodeOk(jo)) {
                    failed = true;
                    lastFailJo = jo;
                    lastFailStage = "待评价鱼列表查询";
                    lastFailApi = "antfishQueryNeedAppraiseFishList";
                    break;
                }
                // 剩余可评价次数：0 表示今日上限已到
                if (jo.optInt("appraiseRewardRemainNum", -1) == 0) {
                    Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                    break;
                }
                JSONArray fishList = jo.optJSONArray("fishList");
                if (fishList == null || fishList.length() == 0) {
                    break;
                }

                boolean appraisedAny = false;
                for (int i = 0; i < fishList.length() && count < MAX_APPRAISE; i++) {
                    JSONObject fish = fishList.optJSONObject(i);
                    if (fish == null) {
                        continue;
                    }
                    JSONObject appraiseVO = fish.optJSONObject("appraiseVO");
                    if (appraiseVO == null || !appraiseVO.optBoolean("canAppraise", false)) {
                        continue;
                    }

                    String imageId = fish.optString("imageId", "");
                    String seasonId = fish.optString("seasonId", "");
                    // 兜底：被评价人优先取 appraiseVO 里的字段
                    String targetUserId = appraiseVO.optString("receiveAppraiseUserId", "");
                    if (targetUserId.isEmpty()) {
                        targetUserId = fish.optString("userId", "");
                    }
                    if (imageId.isEmpty() || seasonId.isEmpty() || targetUserId.isEmpty()) {
                        continue;
                    }

                    JSONObject appraiseJo = new JSONObject(AntOceanRpcCall.antfishFishAppraise(imageId, seasonId, targetUserId));
                    if (!OceanLog.resultCodeOk(appraiseJo)) {
                        OceanLog.runtime("摸鱼点赞：点赞失败（"
                                + OceanLog.messageOf(appraiseJo) + "）");
                        failed = true;
                        lastFailJo = appraiseJo;
                        lastFailStage = "点赞";
                        lastFailApi = "antfishFishAppraise";
                        break outer;
                    }
                    // rightsNums 是字符串，按字符串取再转数值
                    JSONArray rewardList = appraiseJo.optJSONArray("appraiseRewardList");
                    int energyThis = 0;
                    for (int j = 0; rewardList != null && j < rewardList.length(); j++) {
                        JSONObject reward = rewardList.optJSONObject(j);
                        if (reward == null) {
                            continue;
                        }
                        JSONObject extInfo = reward.optJSONObject("extInfo");
                        JSONObject popup = extInfo == null ? null : extInfo.optJSONObject("popup");
                        if (popup != null) {
                            Integer nums = StringUtil.parseIntOrNull(popup.optString("rightsNums", "0"));
                            if (nums != null) {
                                energyThis += nums;
                            }
                        }
                    }
                    totalEnergy += energyThis;
                    count++;
                    appraisedAny = true;
                    // 点了却没有奖励：今日已满额，立即停手（此时服务端仍会返回可评的鱼）
                    if (energyThis == 0) {
                        Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                        break outer;
                    }
                    // 上限归零则本轮结束，不必再翻下一页
                    if (appraiseJo.optInt("appraiseRewardRemainNum", -1) == 0) {
                        Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                        break outer;
                    }
                    TimeUtil.sleep(1000);
                }
                // 整页没有一条可评：再拉也是同一批，结束
                if (!appraisedAny) {
                    break;
                }
            }
            // 点赞几十次合并成一条任务计数，最终行汇总次数和能量；后续失败并进同一条
            if (count > 0 && totalEnergy == 0 && !failed) {
                // 点赞成功却无奖励：服务端剩余次数并未归零，仍会推出可评的鱼，据此认定今日已满额
                Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                OceanLog.task("摸鱼点赞", Log.Bucket.SKIPPED,
                        "今天点赞已满额，本轮点了 " + count + " 次没能量");
            } else if (count > 0) {
                if (totalEnergy == 0) {
                    Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                }
                Log.addReward("能量g", totalEnergy);
                OceanLog.task("摸鱼点赞", failed ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                        (failed ? "部分完成：" : "") + "点赞 " + count + " 次，共获得 "
                                + totalEnergy + "g 能量"
                                + (failed ? "，后续" + lastFailStage + "失败（"
                                        + OceanLog.messageOf(lastFailJo) + "）" : ""));
                if (failed) {
                    diagnoseIntermediate("摸鱼点赞 · " + lastFailStage, lastFailApi,
                            lastFailJo, "已点的能量已确认，断的这截下轮再看", "appraiseType=LIKE");
                }
            } else if (failed) {
                fail("摸鱼点赞", "摸鱼点赞", "摸鱼点赞 · " + lastFailStage, lastFailApi,
                        lastFailJo, "本轮没点成，下轮再试", "appraiseType=LIKE");
            } else {
                OceanLog.task("摸鱼点赞", Log.Bucket.SKIPPED,
                        "今天没有可点赞的鱼或次数已满");
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishAppraiseFish err:", t);
            if (count > 0) {
                Log.addReward("能量g", totalEnergy);
                OceanLog.task("摸鱼点赞", Log.Bucket.PARTIAL,
                        "部分完成：已点赞 " + count + " 次，共获得 " + totalEnergy
                                + "g 能量后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("摸鱼点赞", t);
            }
        }
    }

    /**
     * 处理任务（查询并完成任务获取摸鱼次数）
     */
    private void antfishHandleTasks() {
        try {
            String result = AntOceanRpcCall.antfishListTask();
            JSONObject jo = new JSONObject(result);

            if (!OceanLog.resultCodeOk(jo)) {
                fail("摸鱼任务", "摸鱼任务", "摸鱼任务 · 任务列表查询", "antfishListTask",
                        jo, "本轮摸鱼任务没跑，下轮再试", "sceneCode=ANTAIFISH");
                return;
            }

            JSONArray taskInfoList = jo.optJSONArray("taskInfoList");
            if (taskInfoList == null || taskInfoList.length() == 0) {
                OceanLog.task("摸鱼任务", Log.Bucket.SKIPPED, "服务端没下发摸鱼任务");
                return;
            }
            int reported = 0;
            int received = 0;


            for (int i = 0; i < taskInfoList.length(); i++) {
                JSONObject taskInfo = taskInfoList.optJSONObject(i);
                if (taskInfo == null) continue;

                // 解析任务基础信息
                JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                if (taskBaseInfo == null) continue;

                String taskType = taskBaseInfo.optString("taskType", "");
                String taskStatus = taskBaseInfo.optString("taskStatus", "");
                String taskMode = taskBaseInfo.optString("taskMode", "");

                // 解析 bizInfo
                JSONObject bizInfo = new JSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                String taskTitle = bizInfo.optString("taskTitle", "未知任务");

                // 任务列表面额只作明细参考：领奖回包没确认次数，不拿它计收益
                JSONObject taskRights = taskInfo.optJSONObject("taskRights");
                int awardCount = taskRights != null ? taskRights.optInt("awardCount", 0) : 0;

                String key = "ocean::fish::" + taskType;
                // 已完成任务领取奖励
                if ("FINISHED".equals(taskStatus)) {
                    int claimed = antfishReceiveTaskAward(taskType);
                    // 今天已停领奖的还欠着，算待处理；面额取自任务列表未确认，不计收益
                    OceanLog.task(key, "摸鱼任务[" + taskTitle + "]",
                            claimed > 0 ? Log.Bucket.SUCCESS
                                    : claimed == 0 ? Log.Bucket.PENDING : Log.Bucket.FAILED,
                            claimed > 0 ? "领奖完成，摸鱼次数面额领奖回包未确认"
                                    + "（任务列表面额 " + awardCount + " 次），不计收益"
                                    : claimed == 0 ? "今天已停领奖，奖励还欠着，下轮再领"
                                    : "领奖未确认，下轮再看");
                    reported++;
                    continue;
                }
                //黑名单任务跳过
                if (AntOceanFishBlackList.getValue().contains(taskTitle)) {
                    Log.reportTask(key, Log.Bucket.SKIPPED);
                    reported++;
                    continue;
                }
                // 处理其他 TODO 状态任务（handle 已按 key 上报）
                if ("TODO".equals(taskStatus)) {
                    Outcome outcome = antfishFinishTask(taskTitle, taskType);
                    reported++;
                    if (outcome == Outcome.DONE || outcome == Outcome.TRIGGERED) {
                        int claimed = antfishReceiveTaskAward(taskType);
                        if (claimed > 0) {
                            OceanLog.task(key, "摸鱼任务[" + taskTitle + "]",
                                    Log.Bucket.SUCCESS,
                                    "领奖完成，摸鱼次数面额领奖回包未确认"
                                            + "（任务列表面额 " + awardCount + " 次），不计收益");
                        } else if (claimed == 0) {
                            OceanLog.task(key, "摸鱼任务[" + taskTitle + "]",
                                    Log.Bucket.PENDING, "今天已停领奖，奖励还欠着，下轮再领");
                        } else if (outcome == Outcome.DONE) {
                            OceanLog.task(key, "摸鱼任务[" + taskTitle + "]",
                                    Log.Bucket.FAILED, "领奖未确认，下轮再看");
                        } else {
                            // 伪申报刚发出的领奖没领到仍是待处理，不改判（policy 已定论）
                            OceanLog.runtime("摸鱼任务[" + taskTitle
                                    + "]伪申报后领奖未确认，记待处理下轮复核");
                        }
                    }
                } else {
                    received++;
                }
            }
            if (reported == 0) {
                OceanLog.task("摸鱼任务", Log.Bucket.SKIPPED, received > 0 ? "摸鱼任务都已领取" : "服务端没下发摸鱼任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishHandleTasks err:", t);
            reportException("摸鱼任务", t);
        }
    }

    /**
     * 完成任务：完成与否以任务列表为准（探针复核），响应不可信；
     * 400000040「不支持rpc调用」由 TaskAttemptPolicy 代为伪申报（同 antiep 家族）。
     */
    private Outcome antfishFinishTask(String taskTitle, String taskType) {
        Outcome outcome = TaskAttemptPolicy.handle("ocean::fish::" + taskType, taskTitle, null,
                () -> attemptAntfishFinishTask(taskTitle, taskType), OceanLog::result,
                new TaskAttemptPolicy.Site("AntOceanFishBlackList", "摸鱼任务", taskType, "ANTAIFISH",
                        (k) -> probeAntfishStatus(taskType))
                        // 本家值：ANTAIFISH
                        .withScene("ANTAIFISH").withSource("ANTAIFISH"));
        return outcome;
    }

    private Outcome attemptAntfishFinishTask(String taskTitle, String taskType) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.antfishFinishTask(taskType));
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanFishBlackList", taskTitle, jo);
            if (OceanLog.resultCodeOk(jo)) {
                OceanLog.runtime("摸鱼任务[" + taskTitle + "]完成上报已确认");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                OceanLog.runtime("摸鱼任务[" + taskTitle + "]完成上报遇临时故障（"
                        + OceanLog.messageOf(jo) + "），下轮重试");
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, "ANTAIFISH")) {
                OceanLog.runtime("摸鱼任务[" + taskTitle + "]不支持直接完成上报，转伪申报");
                return Outcome.UNSUPPORTED;
            }
            OceanLog.runtime("摸鱼任务[" + taskTitle + "]未完成（"
                    + OceanLog.messageOf(jo) + "）");
            diagnoseIntermediate("摸鱼任务[" + taskTitle + "] · 完成上报", "antfishFinishTask",
                    jo, "已交自动拉黑判定，今天不再试", "sceneCode=ANTAIFISH；taskType=" + taskType);
        } catch (Throwable t) {
            Log.err(TAG, "attemptAntfishFinishTask err:", t);
            return Outcome.RETRY;
        }
        return Outcome.UNABLE;
    }

    /** 列表状态探针：重拉摸鱼任务列表（ANTAIFISH），按 taskType 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeAntfishStatus(String taskType) {
        // 摸鱼任务的状态在 taskBaseInfo 子对象内，故用 statusOf 形态：不匹配返回 null
        return TaskAttemptPolicy.probeByList(TAG, AntOceanRpcCall::antfishListTask, "taskInfoList",
                jo -> OceanLog.resultCodeOk(jo),
                taskInfo -> {
                    JSONObject base = taskInfo.optJSONObject("taskBaseInfo");
                    if (base == null || !taskType.equals(base.optString("taskType"))) {
                        return null;
                    }
                    return base.optString("taskStatus");
                });
    }

    /** 领取任务奖励。返回 1=领到了，0=今天已停领奖，-1=没领到 */
    private int antfishReceiveTaskAward(String taskType) {
        try {
            if (limitFlagToday("Ocean::ANTAIFISH_TaskAward")) {
                return 0;
            }
            String result = AntOceanRpcCall.antfishReceiveTaskAward(taskType);
            JSONObject jo = new JSONObject(result);
            if (!jo.optBoolean("success", false)) {
                OceanLog.runtime("摸鱼任务领奖：" + jo.optString("desc", "无返回结果")
                        + "，今天不再执行");
                Status.flagToday("Ocean::ANTAIFISH_TaskAward_Limitid");
            }
            if (OceanLog.resultCodeOk(jo)) {
                return 1;
            }
            diagnoseIntermediate("摸鱼任务 · 领奖", "antfishReceiveTaskAward", jo,
                    "本轮没领到，下轮再看", "sceneCode=ANTAIFISH；taskType=" + taskType);
        } catch (Throwable t) {
            Log.err(TAG, "antfishReceiveTaskAward err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return -1;
    }

    /**
     * 执行摸鱼
     */
    private void touchfish() {
        int touchCount = 0;
        int totalEnergy = 0;
        try {
            // 先查询主页获取剩余摸鱼次数
            String homeResult = AntOceanRpcCall.antfishHomepage();
            JSONObject homeJo = new JSONObject(homeResult);

            if (!OceanLog.resultCodeOk(homeJo)) {
                fail("摸鱼", "摸鱼", "摸鱼 · 主页查询", "antfishHomepage", homeJo,
                        "本轮没摸成，下轮再试", "source=ANT_OCEAN");
                return;
            }

            // 从主页响应中获取摸鱼相关信息
            JSONObject myFish = homeJo.optJSONObject("myFish");
            if (myFish == null) {
                failRaw("摸鱼", "摸鱼", "摸鱼 · 主页查询", "antfishHomepage",
                        "MISSING_MY_FISH", "主页响应里没有我的鱼信息", homeResult,
                        "本轮没摸成，下轮再试", "source=ANT_OCEAN");
                return;
            }

            // 获取交互状态
            JSONObject interactVO = myFish.optJSONObject("interactVO");
            if (interactVO == null) {
                failRaw("摸鱼", "摸鱼", "摸鱼 · 主页查询", "antfishHomepage",
                        "MISSING_INTERACT", "主页响应里没有交互状态信息", homeResult,
                        "本轮没摸成，下轮再试", "source=ANT_OCEAN");
                return;
            }

            int remainTouchChance = interactVO.optInt("remainTouchChance", 0);


            if (remainTouchChance <= 0) {
                OceanLog.task("摸鱼", Log.Bucket.SKIPPED, "没有剩余摸鱼次数");
                return;
            }

            // 执行摸鱼循环
            // 护底：防止服务端未返回剩余摸鱼次数导致 while 永不退出（线程永久挂起，只能重启进程恢复）
            int touchGuard = 0;
            boolean failed = false;
            JSONObject lastFailJo = null;
            boolean remainMissing = false;
            final int MAX_TOUCH = 200;
            while (remainTouchChance > 0 && touchGuard < MAX_TOUCH) {
                touchGuard++;
                String touchResult = AntOceanRpcCall.antfishTouchfish();
                JSONObject touchJo = new JSONObject(touchResult);

                if (!OceanLog.resultCodeOk(touchJo)) {
                    OceanLog.runtime("摸鱼：摸鱼失败（" + OceanLog.messageOf(touchJo) + "）");
                    failed = true;
                    lastFailJo = touchJo;
                    break;
                }

                touchCount++;

                // 解析摸鱼结果
                String touchType = touchJo.optString("touchType", "");
                JSONArray touchRewardList = touchJo.optJSONArray("touchRewardList");

                int energyGain = 0;
                String rewardDesc = "";
                String rewardType = "";

                // 循环处理奖励列表
                for (int i = 0; touchRewardList != null && i < touchRewardList.length(); i++) {
                    JSONObject reward = touchRewardList.optJSONObject(i);
                    if (reward == null) continue;

                    JSONObject extInfo = reward.optJSONObject("extInfo");
                    if (extInfo == null) continue;

                    JSONObject popup = extInfo.optJSONObject("popup");
                    if (popup == null) continue;

                    energyGain += popup.optInt("rightsNums", 0);
                    if (rewardDesc.isEmpty()) {
                        rewardDesc = popup.optString("name", "");
                    }
                    if (rewardType.isEmpty()) {
                        rewardType = reward.optString("rewardType", "");
                    }

                    // 检查是否摸到鱼
                    JSONObject captureInfoVO = touchJo.optJSONObject("captureInfoVO");
                    if (captureInfoVO != null && "touchFish".equals(touchType)) {
                        String captureNickName = captureInfoVO.optString("nickName", "");
                        OceanLog.runtime("摸鱼：摸到了[" + captureNickName + "]的鱼，获得 "
                                + popup.optInt("rightsNums", 0) + "g 能量");
                        Toast.show("海洋摸鱼🐟获得" + popup.optInt("rightsNums", 0) + "g能量");
                    } else {
                        OceanLog.runtime("摸鱼：[" + popup.optString("name", "") + "] "
                                + popup.optInt("rightsNums", 0) + "g");
                        Toast.show("海洋摸鱼🐟获得" + popup.optInt("rightsNums", 0) + "g能量");
                    }

                    totalEnergy += energyGain;
                    Statistics.addData(Statistics.DataType.COLLECTED, energyGain);
                }

                // 更新剩余次数：仅当响应明确带回 myFish.interactVO 时才采用，否则视为无法继续，安全退出避免死循环
                boolean remainUpdated = false;
                JSONObject myFishResult = touchJo.optJSONObject("myFish");
                if (myFishResult != null) {
                    JSONObject interactResult = myFishResult.optJSONObject("interactVO");
                    if (interactResult != null) {
                        remainTouchChance = interactResult.optInt("remainTouchChance", 0);
                        remainUpdated = true;
                    }
                }
                if (!remainUpdated) {
                    remainMissing = true;
                    OceanLog.runtime("摸鱼：服务端未返回剩余摸鱼次数，结束摸鱼循环避免死循环");
                    break;
                }
            }

            if (touchGuard >= MAX_TOUCH) {
                OceanLog.runtime("摸鱼：摸鱼循环达到上限 " + MAX_TOUCH
                        + " 次，强制退出（疑似服务端未正确递减剩余次数）");
            }

            // 摸几十次合并成一条任务计数，最终行汇总；后续失败/护底并进同一条
            if (touchCount > 0) {
                Log.addReward("能量g", totalEnergy);
                Toast.show("海洋摸鱼🐟获得" + totalEnergy + "g能量");
                Log.Bucket bucket = failed || touchGuard >= MAX_TOUCH ? Log.Bucket.PARTIAL : Log.Bucket.SUCCESS;
                OceanLog.task("摸鱼", bucket,
                        (bucket != Log.Bucket.SUCCESS ? "部分完成：" : "")
                                + "摸鱼 " + touchCount + " 次，获得 " + totalEnergy + "g 能量"
                                + (failed ? "，后续摸鱼失败（"
                                        + OceanLog.messageOf(lastFailJo) + "）" : "")
                                + (!failed && touchGuard >= MAX_TOUCH
                                        ? "，本轮摸满 " + MAX_TOUCH + " 次护底，剩下的下一轮再摸" : "")
                                + (remainMissing ? "，服务端没给剩余次数已停" : ""));
                if (failed) {
                    diagnoseIntermediate("摸鱼 · 摸鱼", "antfishTouchfish", lastFailJo,
                            "已摸到的能量已确认，断的这截下轮再看", "source=ANT_OCEAN");
                }
            } else if (failed) {
                fail("摸鱼", "摸鱼", "摸鱼 · 摸鱼", "antfishTouchfish", lastFailJo,
                        "本轮没摸成，下轮再试", "source=ANT_OCEAN");
            } else {
                OceanLog.task("摸鱼", Log.Bucket.FAILED,
                        "本轮一次都没摸成" + (remainMissing ? "（服务端没给剩余次数）" : ""));
            }

        } catch (Throwable t) {
            Log.err(TAG, "antfishDrawFish err:", t);
            if (touchCount > 0) {
                // 已经摸到的能量是服务端确认过的，异常不能把这截吞掉
                Log.addReward("能量g", totalEnergy);
                OceanLog.task("摸鱼", Log.Bucket.PARTIAL,
                        "部分完成：已摸鱼 " + touchCount + " 次，获得 " + totalEnergy
                                + "g 能量后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("摸鱼", t);
            }
        }
    }

}
