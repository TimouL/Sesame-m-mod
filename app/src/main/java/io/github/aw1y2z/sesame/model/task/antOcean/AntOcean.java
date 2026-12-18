package io.github.aw1y2z.sesame.model.task.antOcean;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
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

    /** 顶层异常计数：轮次被打断记中断，其余记一条失败（Log.err 已记错误，这条让计数不留空）。 */
    private static void reportException(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            Log.reportTask(key, Log.Bucket.FAILED);
        }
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
        modelFields.addField(queryTaskList = new BooleanModelField("queryTaskList", "海洋任务", false));
        modelFields.addField(AutoAntOceanAntiepTaskList = new BooleanModelField("AutoAntOceanAntiepTaskList", "海洋任务 | 自动黑名单", true).setDependsOn("queryTaskList"));
        modelFields.addField(AntOceanAntiepTaskList = new SelectModelField("AntOceanAntiepTaskList", "海洋任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOceanAntiepTaskList::getList).setDependsOn("AutoAntOceanAntiepTaskList"));
        modelFields.addField(cleanOceanType = new ChoiceModelField("cleanOceanType", "清理海域 | 动作", CleanOceanType.NONE, CleanOceanType.nickNames));
        modelFields.addField(cleanOceanList = new SelectModelField("cleanOceanList", "清理海域 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("cleanOceanType"));
        modelFields.addField(exchangeUniversalPiece = new BooleanModelField("exchangeUniversalPiece", "万能拼图 | 制作", false));
        modelFields.addField(useUniversalPiece = new BooleanModelField("useUniversalPiece", "万能拼图 | 使用", false));
        modelFields.addField(replica = new BooleanModelField("replica", "潘多拉海域", false));
        modelFields.addField(antfishEnable = new BooleanModelField("antfishEnable", "海洋摸鱼 | 开启摸鱼", false));
        modelFields.addField(antfishAppraise = new BooleanModelField("antfishAppraise", "海洋摸鱼|点赞30次", false).setDependsOn("antfishEnable"));
        modelFields.addField(antfishAutoTask = new BooleanModelField("antfishAutoTask", "海洋摸鱼 | 摸鱼任务", false).setDependsOn("antfishEnable"));
        modelFields.addField(AutoAntOceanFishBlackList = new BooleanModelField("AutoAntOceanFishBlackList", "海洋摸鱼 | 自动黑名单", true).setDependsOn("antfishAutoTask"));
        modelFields.addField(AntOceanFishBlackList = new SelectModelField("AntOceanFishBlackList", "摸鱼任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOceanFishBlackList::getList).setDependsOn("AutoAntOceanFishBlackList"));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️神奇海洋:当前为仅收能量时间");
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

            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntOceanAntiep")) {
                initAntOceanAntiepTaskListMap(AutoAntOceanAntiepTaskList.getValue(), queryTaskList.getValue(),AutoAntOceanFishBlackList.getValue(),antfishAutoTask.getValue());
                Status.flagToday("BlackList::initAntOceanAntiep");
            }

            queryHomePage();

            if (queryTaskList.getValue()) {
                Log.configItem("海洋任务", "queryTaskList", this::queryTaskList);
            }
            if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                Log.configItem("清理海域", "cleanOceanType", this::queryUserRanking);
            }
            if (exchangeUniversalPiece.getValue()) {
                Log.configItem("万能拼图制作", "exchangeUniversalPiece", AntOcean::exchangeUniversalPiece);
            }
            if (useUniversalPiece.getValue()) {
                Log.configItem("万能拼图使用", "useUniversalPiece", AntOcean::useUniversalPiece);
            }

            //开启新海域修复
            openWAIT_FOR_UNLOCK();

            if (replica.getValue()) {
                Log.configItem("潘多拉海域", "replica", AntOcean::queryReplicaHome);
            }

            //添加蹲点清理自己海洋
            autocleanOcean(UserIdMap.getCurrentUid());

            // 神秘海洋（摸鱼）功能
            if (antfishEnable.getValue()) {
                Log.configItem("海洋摸鱼", "antfishEnable", this::antfishRun);
            }

        } catch (Throwable t) {
            Log.err(TAG, "AntOcean.start.run err:", t);
        }
    }

    private Boolean queryOceanStatus() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanStatus());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                if (!jo.getBoolean("opened")) {
                    getEnableField().setValue(false);
                    Log.record("请先开启神奇海洋，并完成引导教程");
                    return false;
                }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryOceanStatus err:", t);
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
                if (MessageUtil.checkResultCode(TAG, jo)) {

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
                Log.record("同步任务🉑海洋普通任务列表");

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
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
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
                Log.record("同步任务🉑海洋去摸鱼任务列表");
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
     * 同一轮里再跑是同一项的下一段：泡泡和鱼按个体键、不会串；「没得收」这类跳过
     * 用单独的键，免得后一趟的跳过把前一趟真收到的成功覆盖掉。
     */
    private void queryHomePage() {
        Log.configItem("海洋主页", "queryHomePage", this::queryHomePageOnce);
    }

    private void queryHomePageOnce() {
        try {
            String homePage = AntOceanRpcCall.queryHomePage();
            if (StringUtil.isEmpty(homePage)) {
                Log.record(TAG + "queryHomePage返回为空");
                Log.reportTask("海洋主页查询", Log.Bucket.FAILED);
                return;
            }
            JSONObject joHomePage = new JSONObject(homePage);
            if (!MessageUtil.checkResultCode(TAG, joHomePage)) {
                Log.reportTask("海洋主页查询", Log.Bucket.FAILED);
                return;
            }

            if (joHomePage.has("bubbleVOList")) {
                collectEnergy(joHomePage.getJSONArray("bubbleVOList"));
            } else {
                Log.reportTask("收海洋能量", Log.Bucket.SKIPPED);
            }

            JSONObject userInfoVO = joHomePage.optJSONObject("userInfoVO");
            if (userInfoVO == null) {
                Log.reportTask("海洋主页查询", Log.Bucket.FAILED);
                return;
            }
            int rubbishNumber = userInfoVO.optInt("rubbishNumber", 0);
            String userId = userInfoVO.optString("userId", "");
            if (userId.isEmpty()) {
                Log.reportTask("海洋主页查询", Log.Bucket.FAILED);
                return;
            }
            cleanOcean(userId, rubbishNumber);

            JSONObject ipVO = userInfoVO.optJSONObject("ipVO");
            if (ipVO != null && ipVO.optInt("surprisePieceNum", 0) > 0) {
                ipOpenSurprise();
            } else {
                // 没给 ipVO 也按没有惊喜拼图算（没实包证实它缺席是异常）
                Log.reportTask("惊喜拼图（无）", Log.Bucket.SKIPPED);
            }

            queryMiscInfo();
        } catch (Throwable t) {
            Log.err(TAG, "queryHomePage err:", t);
            reportException("海洋主页异常", t);
        }
    }

    private static void collectEnergy(JSONArray bubbleVOList) {
        int available = 0;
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
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        Log.reportTask("收海洋能量::" + bubbleId, Log.Bucket.FAILED);
                        continue;
                    }
                    JSONArray retBubbles = jo.optJSONArray("bubbles");
                    int collected = 0;
                    if (retBubbles != null) {
                        for (int j = 0; j < retBubbles.length(); j++) {
                            JSONObject retBubble = retBubbles.optJSONObject(j);
                            if (retBubble != null) {
                                collected++;
                                int collectedEnergy = retBubble.getInt("collectedEnergy");
                                Log.other("神奇海洋🐳收取[" + UserIdMap.getMaskName(userId) + "]的海洋能量#" + collectedEnergy + "g");
                                Log.addReward("海洋能量g", collectedEnergy);
                                Statistics.addData(Statistics.DataType.COLLECTED, collectedEnergy);
                            }
                        }
                        Statistics.save();
                    }
                    // 一个泡泡一条任务（回包里拆成几个 bubbles 也不数成几个）；
                    // 服务端认了却没给能量明细的记待处理，收益不猜
                    Log.reportTask("收海洋能量::" + bubbleId,
                            collected > 0 ? Log.Bucket.SUCCESS : Log.Bucket.PENDING);
                }
            }
            if (available == 0) {
                Log.reportTask("收海洋能量", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectEnergy err:", t);
            reportException("收海洋能量异常", t);
        }
    }

    private static void cleanOcean(String userId, int rubbishNumber) {
        if (rubbishNumber <= 0) {
            Log.reportTask("清理自己海域（无垃圾）", Log.Bucket.SKIPPED);
            return;
        }
        try {
            for (int i = 0; i < rubbishNumber; i++) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.cleanOcean(userId));
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    JSONArray cleanRewardVOS = jo.optJSONArray("cleanRewardVOS");
                    if (cleanRewardVOS != null) {
                        checkReward(cleanRewardVOS);
                    }
                    Log.other("神奇海洋🐳清理[" + UserIdMap.getMaskName(userId) + "]海域");
                    // 垃圾没个体 id，按这一趟的第几堆记（收潘多拉能量也是这样）；
                    // 同轮蹲点再跑会同键覆盖，堆数可能少计，但成败不假
                    Log.reportTask("清理自己海域::" + i, true);
                } else {
                    Log.reportTask("清理自己海域::" + i, false);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "cleanOcean err:", t);
            reportException("清理自己海域异常", t);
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
                Log.record(TAG + "queryHomePage返回为空");
                Log.taskResult("蹲点清理自己海洋", false,
                        "查主页时服务端没响应，这轮的蹲点没排上，下轮再排");
                return;
            }
            JSONObject joHomePage = new JSONObject(homePage);
            if (!MessageUtil.checkResultCode(TAG, joHomePage)) {
                Log.taskResult("蹲点清理自己海洋", false,
                        "查主页时服务端没给成功响应，这轮的蹲点没排上，下轮再排");
                return;
            }
            JSONObject userInfoVO = joHomePage.optJSONObject("userInfoVO");
            if (userInfoVO == null) {
                Log.taskResult("蹲点清理自己海洋", false,
                        "主页响应里没有用户信息，拿不到可清理时间，这轮的蹲点没排上");
                return;
            }
            long canCleanLaterTime = userInfoVO.optLong("canCleanLaterTime", 0L);
            long updateTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
            addChildTask(new ChildModelTask(UserId, "Ocean", this::queryHomePage, updateTime));
            String taskId = "Ocean|" + UserId;
            if (!hasChildTask(taskId)) {
                addChildTask(new ChildModelTask(taskId, "Ocean", this::queryHomePage, canCleanLaterTime));
                Log.i(TAG + "神奇海洋🐳蹲添加蹲点在[" + TimeUtil.getCommonDate(canCleanLaterTime) + "]执行清理海洋");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryHomePage err:", t);
            reportException("蹲点清理自己海洋", t);
        }
    }

    private static void ipOpenSurprise() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.ipOpenSurprise());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                // 惊喜拼图一条任务；开出哪几块拼图是奖励明细（checkReward 记名字，
                // 原代码没解析数量，不编收益），凑齐迎回的鱼在 combineFish 里单记
                Log.reportTask("惊喜拼图", true);
                JSONArray rewardVOS = jo.optJSONArray("surpriseRewardVOS");
                if (rewardVOS != null) {
                    checkReward(rewardVOS);
                }
            } else {
                Log.reportTask("惊喜拼图", false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "ipOpenSurprise err:", t);
            reportException("惊喜拼图", t);
        }
    }

    /**
     * 迎回一条鱼，计数记在当前作用域：主页（拼图凑齐/海域详情）、清理海域和
     * 日常任务帮清理时凑齐的都走这里，哪儿触发的算哪儿的，不另包配置项。
     */
    private static void combineFish(String fishId) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.combineFish(fishId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject fishDetailVO = jo.getJSONObject("fishDetailVO");
                String name = fishDetailVO.getString("name");
                Log.other("神奇海洋🐳迎回[" + name + "]");
                Log.reportTask("迎回鱼::" + fishId, true);
            } else {
                Log.reportTask("迎回鱼::" + fishId, false);
            }
            //检测是否能开启限时挑战
            createSeaAreaExtraCollect();
        } catch (Throwable t) {
            Log.err(TAG, "combineFish err:", t);
            reportException("迎回鱼::" + fishId, t);
        }
    }

    /**
     * 神秘海域（限时挑战）开没开成，三处调用共用一个判法（请求各发各的，没统一）：
     * 服务端认了又给了 seaAreaExtraCollectVO 才算开成，认了没给的记待处理。
     */
    private static void reportExtraCollect(JSONObject extraJo) {
        if (!MessageUtil.checkResultCode(TAG, extraJo)) {
            Log.reportTask("神秘海域", Log.Bucket.FAILED);
            return;
        }
        if (extraJo.has("seaAreaExtraCollectVO")) {
            Log.other("神奇海洋🐳开启了神秘海域");
            Log.reportTask("神秘海域", true);
        } else {
            Log.reportTask("神秘海域", Log.Bucket.PENDING);
        }
    }

    /**
     * 修复海域：原代码发了请求就不看响应（没实包证实回包长什么样），
     * 记待处理不假报修好——下轮海域状态变了自然不再触发。
     */
    private static void repairSeaArea() {
        AntOceanRpcCall.repairSeaArea();
        Log.reportTask("修复海域", Log.Bucket.PENDING);
    }

    private static void checkReward(JSONArray rewards) {
        try {
            for (int i = 0; i < rewards.length(); i++) {
                JSONObject reward = rewards.getJSONObject(i);
                String name = reward.getString("name");
                JSONArray attachReward = reward.getJSONArray("attachRewardBOList");
                if (attachReward.length() > 0) {
                    Log.other("神奇海洋🐳获得[" + name + "]拼图");
                    boolean canCombine = true;
                    for (int j = 0; j < attachReward.length(); j++) {
                        JSONObject detail = attachReward.getJSONObject(j);
                        if (detail.optInt("count", 0) == 0) {
                            canCombine = false;
                            break;
                        }
                    }
                    if (canCombine && reward.optBoolean("unlock", false)) {
                        String fishId = reward.getString("id");
                        combineFish(fishId);
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "checkReward err:", t);
            reportException("拼图奖励异常", t);
        }
    }

    private static void queryReplicaHome() {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryReplicaHome());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("潘多拉海域", Log.Bucket.FAILED);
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
                Log.taskSkipped("潘多拉海域", "没有可收的潘多拉能量，也没有已完成可领的任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryReplicaHome err:", t);
            reportException("潘多拉海域异常", t);
        }
    }

    private static int collectReplicaAsset(int canCollectAssetNum) {
        int reported = 0;
        try {
            for (int i = 0; i < canCollectAssetNum; i++) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.collectReplicaAsset());
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.other("神奇海洋🐳[学习海洋科普知识]#获得[潘多拉能量*1]");
                    Log.reportTask("收潘多拉能量::" + i, true);
                    Log.addReward("潘多拉能量", 1);
                } else {
                    Log.reportTask("收潘多拉能量::" + i, false);
                }
                reported++;
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectReplicaAsset err:", t);
            reportException("收潘多拉能量异常", t);
            reported++;
        }
        return reported;
    }

    private static int unLockReplicaPhase(String replicaCode, String replicaPhaseCode) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.unLockReplicaPhase(replicaCode, replicaPhaseCode));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                String name = jo.getJSONObject("currentPhaseInfo").getJSONObject("extInfo").getString("name");
                Log.other("神奇海洋🐳迎回[" + name + "]");
                Log.reportTask("解锁潘多拉阶段::" + replicaPhaseCode, true);
            } else {
                Log.reportTask("解锁潘多拉阶段::" + replicaPhaseCode, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "unLockReplicaPhase err:", t);
            reportException("解锁潘多拉阶段::" + replicaPhaseCode, t);
        }
        return 1;
    }

    private static int queryReplicaTaskList() {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryReplicaTaskList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("潘多拉任务查询", Log.Bucket.FAILED);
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
            reportException("潘多拉任务异常", t);
            reported++;
        }
        return reported;
    }

    private static void receiveReplicaTaskAward(String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.receiveReplicaTaskAward(taskType));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                int incAwardCount = jo.getInt("incAwardCount");
                Log.other("神奇海洋🐳领取[" + taskTitle + "]奖励#获得[潘多拉能量*" + incAwardCount + "]");
                Log.reportTask("replica::" + taskType, true);
                Log.addReward("潘多拉能量", incAwardCount);
            } else {
                Log.reportTask("replica::" + taskType, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveReplicaTaskAward err:", t);
            reportException("replica::" + taskType, t);
        }
    }

    private static void queryMiscInfo() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryMiscInfo());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("迎回鱼查询", Log.Bucket.FAILED);
                return;
            }
            JSONObject miscHandlerVOMap = jo.getJSONObject("miscHandlerVOMap");
            JSONObject homeTipsRefresh = miscHandlerVOMap.getJSONObject("HOME_TIPS_REFRESH");
            if (homeTipsRefresh.optBoolean("fishCanBeCombined") || homeTipsRefresh.optBoolean("canBeRepaired")) {
                querySeaAreaDetailList();
            } else {
                // 服务端说现在没鱼可迎回、也没海域可修复，连海域详情都不用查
                Log.reportTask("迎回鱼（无）", Log.Bucket.SKIPPED);
            }
            switchOceanChapter();
        } catch (Throwable t) {
            Log.err(TAG, "queryMiscInfo err:", t);
            reportException("迎回鱼查询", t);
        }
    }

    private static void createSeaAreaExtraCollect() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("神秘海域查询", Log.Bucket.FAILED);
                return;
            }
            //判断神秘海域
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect) {
                reportExtraCollect(new JSONObject(AntOceanRpcCall.createSeaAreaExtraCollect()));
            } else {
                Log.reportTask("神秘海域（不能开）", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "createSeaAreaExtraCollect err:", t);
            reportException("神秘海域", t);
        }
    }

    private static void querySeaAreaDetailList() {
        int fish = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("海域详情查询", Log.Bucket.FAILED);
                return;
            }
            //判断神秘海域
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect) {
                reportExtraCollect(new JSONObject(AntOceanRpcCall.createSeaAreaExtraCollect()));
            } else {
                Log.reportTask("神秘海域（不能开）", Log.Bucket.SKIPPED);
            }
            int seaAreaNum = jo.getInt("seaAreaNum");
            int fixSeaAreaNum = jo.getInt("fixSeaAreaNum");
            int currentSeaAreaIndex = jo.getInt("currentSeaAreaIndex");
            if (currentSeaAreaIndex < fixSeaAreaNum && seaAreaNum > fixSeaAreaNum) {
                queryOceanPropList();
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
                        combineFish(fishId);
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
                                combineFish(ExtrafishId);
                            }
                        }
                    }
                }
            }
            // 「最后一个海域待解锁」是整份响应级别的判断，放在循环外，避免逐海域重复触发修复
            if (seaAreaVOs.length() > 0) {
                JSONObject lastSeaAreaVO = seaAreaVOs.getJSONObject(seaAreaVOs.length() - 1);
                if ("WAIT_FOR_UNLOCK".equals(lastSeaAreaVO.optString("status"))) {
                    repairSeaArea();
                }
            }
            if (fish == 0) {
                // 主页提示说有得迎回/修复，详情里却一条凑齐的鱼都没有（多半是来修复的）
                Log.reportTask("迎回鱼（无）", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySeaAreaDetailList err:", t);
            reportException("海域详情异常", t);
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
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    Log.reportTask("海域详情查询", Log.Bucket.FAILED);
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
                    repairSeaArea();
                }
                if (acted == 0) {
                    Log.taskSkipped("新海域", "没有可开的神秘海域，最后一片也没待解锁");
                }
            } catch (Throwable t) {
                Log.err(TAG, "querySeaAreaDetailList err:", t);
                reportException("开启新海域异常", t);
            }
        });
    }

    private static void queryOceanPropList() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanPropList());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                repairSeaArea();
            } else {
                Log.reportTask("修复海域", Log.Bucket.FAILED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryOceanPropList err:", t);
            reportException("修复海域", t);
        }
    }

    private static void switchOceanChapter() {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanChapterList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("章节查询", Log.Bucket.FAILED);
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
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.i("神奇海洋🐳切换到[" + dstChapterName + "]系列");
                    Log.reportTask("切换章节::" + dstChapterCode, true);
                } else {
                    Log.reportTask("切换章节::" + dstChapterCode, false);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "switchOceanChapter err:", t);
            reportException("切换章节异常", t);
        }
    }

    private void queryUserRanking() {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryUserRanking());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("清理海域", Log.Bucket.FAILED);
                return;
            }
            if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                Log.taskSkipped("清理海域", "今天帮好友清理已达上限");
                return;
            }
            JSONArray fillFlagVOList = jo.getJSONArray("fillFlagVOList");
            for (int i = 0; i < fillFlagVOList.length(); i++) {
                JSONObject fillFlag = fillFlagVOList.getJSONObject(i);
                if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                    reported += cleanFriendOcean(fillFlag);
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
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        Log.reportTask("清理海域好友查询", Log.Bucket.FAILED);
                        return;
                    }
                    fillFlagVOList = jo.getJSONArray("fillFlagVOList");
                    for (int i = 0; i < fillFlagVOList.length(); i++) {
                        JSONObject fillFlag = fillFlagVOList.getJSONObject(i);
                        if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                            reported += cleanFriendOcean(fillFlag);
                            if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                                return;
                            }
                        }
                    }
                    idList.clear();
                }
            }
            if (!idList.isEmpty()) {
                jo = new JSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    Log.reportTask("清理海域好友查询", Log.Bucket.FAILED);
                    return;
                }
                fillFlagVOList = jo.getJSONArray("fillFlagVOList");
                for (int i = 0; i < fillFlagVOList.length(); i++) {
                    JSONObject fillFlag = fillFlagVOList.getJSONObject(i);
                    if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                        reported += cleanFriendOcean(fillFlag);
                        if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                            return;
                        }
                    }
                }
            }
            if (reported == 0) {
                Log.taskSkipped("清理海域", "没有可清理的好友海域");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryUserRanking err:", t);
            reportException("清理海域异常", t);
        }
    }

    /** @return 这个好友上报了没有（不能清、不在名单里都不算任务） */
    private int cleanFriendOcean(JSONObject fillFlag) {
        if (!fillFlag.optBoolean("canClean")) {
            return 0;
        }
        try {
            String userId = fillFlag.getString("userId");
            boolean isCleanOcean = cleanOceanList.getValue().contains(userId);
            if (cleanOceanType.getValue() != CleanOceanType.CLEAN) {
                isCleanOcean = !isCleanOcean;
            }
            if (!isCleanOcean) {
                return 0;
            }
            int cleaned = cleanFriendOcean(userId);
            if (cleaned > 0) {
                TimeUtil.sleep(1000);
            }
            // 达上限记跳过（服务端文案已记一行），其余没清成才算失败
            Log.reportTask("帮清理::" + userId, cleaned > 0 ? Log.Bucket.SUCCESS
                    : cleaned == 0 ? Log.Bucket.SKIPPED : Log.Bucket.FAILED);
            return 1;
        } catch (Throwable t) {
            Log.err(TAG, "cleanFriendOcean err:", t);
            reportException("清理海域异常", t);
            return 1;
        }
    }

    /**
     * 清一个好友的海域，自己不报计数——批量清理按好友报，
     * 日常任务「帮好友清理垃圾」按任务报（试几个好友是过程，不是几个任务）。
     * 清理给的拼图在 cleanRewardVOS 里，原代码只记名字没解析数量，不编收益。
     * @return 1=清了，0=今天达上限，-1=失败
     */
    private int cleanFriendOcean(String userId) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryFriendPage(userId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return -1;
            }
            if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                return 0;
            }
            jo = new JSONObject(AntOceanRpcCall.cleanFriendOcean(userId));
            if (jo.has("resultDesc")) {
                if (jo.getString("resultDesc").contains("上限")) {
                    Log.other("神奇海洋🐳" + jo.getString("resultDesc"));
                    Status.flagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT");
                    return 0;
                }
                return -1;
            }
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("神奇海洋🐳帮助[" + UserIdMap.getMaskName(userId) + "]清理海域");
                JSONArray cleanRewardVOS = jo.getJSONArray("cleanRewardVOS");
                checkReward(cleanRewardVOS);
                return 1;
            }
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
            if (!MessageUtil.checkResultCode(TAG, jo)) {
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
            if (!MessageUtil.checkResultCode(TAG, jo)) {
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
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("海洋任务查询", Log.Bucket.FAILED);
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
                Log.taskSkipped("海洋任务", received > 0 ? "任务都已领取" : "服务端没下发任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryTaskList err:", t);
            reportException("海洋任务异常", t);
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
            if (MessageUtil.checkSuccess(TAG, jo)) {
                String awardCount = jo.optString("incAwardCount");
                Log.other("海洋任务🎖️领取[" + taskTitle + "]奖励#获得[" + awardCount + "块拼图]");
                try { Log.addReward("拼图", Long.parseLong(awardCount.trim())); } catch (Throwable ignored) { }
                for (String key : doneKeys.keySet()) {
                    Log.reportTask(key, true);
                }
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）。
            // 复核确认的没拿到拼图数，不编收益
            TimeUtil.sleep(800);
            boolean claimed = TaskAward.confirmReceivedOrBlackList("海洋任务🎖️领取",
                    k -> probeOceanStatus(sceneCode, taskType), taskTitle, taskTitle,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanAntiepTaskList", taskTitle, jo),
                    msg -> Log.other(msg));
            for (Map.Entry<String, Boolean> e : doneKeys.entrySet()) {
                Log.reportTask(e.getKey(), claimed ? Log.Bucket.SUCCESS
                        : e.getValue() ? Log.Bucket.FAILED : Log.Bucket.PENDING);
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                for (Map.Entry<String, Boolean> e : doneKeys.entrySet()) {
                    Log.reportTask(e.getKey(), e.getValue() ? Log.Bucket.FAILED : Log.Bucket.PENDING);
                }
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
                    Log.other("海洋任务🧾完成[" + taskTitle + "]");
                    Log.reportTask(key, true);
                    doneKeys.put(key, true);
                    return true;
                }
                Log.reportTask(key, answered == 0 ? Log.Bucket.SKIPPED : Log.Bucket.FAILED);
                return false;
            }
            // 帮好友清理垃圾：服务端 bizInfo.autoCompleteTask=false ⇒ finishTask 必被拒（400000040 不支持rpc调用）。
            // 实测（2026-09-22 抓包 logs/chk_ocean）官方动作 = queryFriendPage + cleanFriendOcean(cleanedUserId)，
            // 清理成功后服务端**自行**把该任务翻成 FINISHED，随后由调用点的 receiveTaskAward 领奖，
            // 全程没有 finishTask，也不需要客户端申报
            if ("FRIENDRUBBISCLEAN_EVERYDAY_NEW".equals(taskType) || taskTitle.contains("帮好友清理垃圾")) {
                int cleaned = helpCleanOneFriend();
                if (cleaned > 0) {
                    Log.other("海洋任务🧾完成[" + taskTitle + "]#帮好友清理垃圾");
                    Log.reportTask(key, true);
                    doneKeys.put(key, true);
                    return true;
                }
                Log.other("海洋任务⚠️未完成[" + taskTitle + "]，本次没找到可清理的好友");
                // 没好友可清是条件不满足；排行榜查询失败或试的好友都被拒才是失败
                Log.reportTask(key, cleaned == 0 ? Log.Bucket.SKIPPED : Log.Bucket.FAILED);
                return false;
            }
            // 限时任务不自动完成（自动完成易触发风控），显式记录而不是静默跳过
            if (taskTitle.startsWith("限时任务：")) {
                Log.other("海洋任务⏭️跳过[" + taskTitle + "]，限时任务不自动完成");
                Log.reportTask(key, Log.Bucket.SKIPPED);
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
                        () -> attemptFinishOceanTask(sceneCode, taskType, taskTitle), Log::other,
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
            reportException(key, t);
        }
        return false;
    }

    /** 海洋任务完成上报：做不了的只记一行、不拉黑；"不支持rpc"交给通用类伪申报 */
    private static Outcome attemptFinishOceanTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.finishTask(sceneCode, taskType));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanAntiepTaskList", taskTitle, jo);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.other("海洋任务🧾完成[" + taskTitle + "]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            Log.other("海洋任务⚠️未完成[" + taskTitle + "]，需在支付宝内手动完成");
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
                jo -> MessageUtil.checkResultCode(TAG, jo),
                t -> sceneCode.equals(t.optString("sceneCode")) && taskType.equals(t.optString("taskType"))
                        ? t.optString("taskStatus") : null);
    }

    // 海洋答题任务。返回 1=提交了，0=今天已答过，-1=拿题或提交失败；
    // 计数由调用方按任务的键报，这里再报一条「海洋答题」会把一个任务数成两个
    private static int answerQuestion() {
        // 与海洋其它任务一致：当天成功过就不再重复请求（服务端的 answered 只作兜底）
        if (Status.hasFlagToday("Ocean::ANSWER_QUESTION")) {
            return 0;
        }
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.getQuestion());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return -1;
            }
            if (jo.getBoolean("answered")) {
                Log.record("问题已经被回答过，跳过答题流程");
                return 0;
            }
            String questionId = jo.getString("questionId");
            JSONArray options = jo.getJSONArray("options");
            if (options.length() == 0) {
                Log.record("海洋答题：选项为空，跳过");
                return -1;
            }
            // 与蚂蚁新村每日答题用的是同一个 dada 接口，这里同样交给 AI 作答
            String title = jo.optString("title");
            java.util.List<String> optionList = JsonUtil.jsonArrayToList(options);
            String answer = AnswerAI.getAnswer(title, optionList, "海洋答题");
            TimeUtil.sleep(500);
            jo = new JSONObject(AntOceanRpcCall.submitAnswer(answer, questionId));
            AnswerAI.reportResult(title, optionList, answer, AnswerAI.probeCorrect(jo, "海洋答题"), "海洋答题");
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("海洋答题📝成功");
                Status.flagToday("Ocean::ANSWER_QUESTION");
                return 1;
            }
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
        try {
            // 获取道具兑换列表的JSON数据
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanPropList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("万能拼图制作", Log.Bucket.FAILED);
                return;
            }
            // 获取重复拼图数量
            int duplicatePieceNum = jo.getInt("duplicatePieceNum");
            if (duplicatePieceNum < 10) {
                Log.taskSkipped("万能拼图制作", "重复拼图不到10块（现" + duplicatePieceNum + "块）");
                return;
            }
            int batch = 0;
            while (duplicatePieceNum >= 10) {
                // 如果重复拼图数量大于等于10，则执行道具兑换操作
                int exchangeNum = Math.min(duplicatePieceNum / 10, 50);
                batch++;
                boolean exchanged = exchangeUniversalPiece(exchangeNum);
                Log.reportTask("万能拼图制作::批次" + batch, exchanged);
                if (!exchanged) {
                    break;
                }
                TimeUtil.sleep(1000);
                duplicatePieceNum -= exchangeNum * 10;
            }
        } catch (Throwable t) {
            Log.err(TAG, "exchangeUniversalPiece error:", t);
            reportException("万能拼图制作异常", t);
        }
    }

    private static Boolean exchangeUniversalPiece(int number) {
        try {
            JSONObject jo = new JSONObject(AntOceanRpcCall.exchangeUniversalPiece(number));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                String duplicatePieceNum = jo.getString("duplicatePieceNum");
                String exchangeNum = jo.getString("exchangeNum");
                Log.other("神奇海洋🐳制作[万能拼图*" + exchangeNum + "]#剩余[重复拼图*" + duplicatePieceNum + "]");
                try { Log.addReward("万能拼图", Long.parseLong(exchangeNum.trim())); } catch (Throwable ignored) { }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "exchangeUniversalPiece error:", t);
        }
        return false;
    }

    // 使用万能拼图
    private static void useUniversalPiece() {
        try {
            // 获取道具使用类型列表的JSON数据
            JSONObject jo = new JSONObject(AntOceanRpcCall.queryOceanPropList("UNIVERSAL_PIECE"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("万能拼图使用", Log.Bucket.FAILED);
                return;
            }
            int[] reported = {0};
            int totalHolds = 0;
            // 获取道具类型列表中的holdsNum值
            JSONArray oceanPropVOByTypeList = jo.getJSONArray("oceanPropVOByTypeList");
            // 遍历每个道具类型信息
            for (int i = 0; i < oceanPropVOByTypeList.length(); i++) {
                JSONObject oceanPropVO = oceanPropVOByTypeList.getJSONObject(i);
                int holdsNum = oceanPropVO.getInt("holdsNum");
                totalHolds += holdsNum;
                int pageNum = 0;
                boolean hasMore = true;
                // 兜底：最多翻 50 页。原先只看 hasMore，服务端若恒返回 true 且每页都没消耗，会无限翻页发 RPC
                while (holdsNum > 0 && hasMore && pageNum < 50) {
                    // 查询鱼列表的JSON数据
                    pageNum++;
                    jo = new JSONObject(AntOceanRpcCall.queryFishList(pageNum));
                    // 检查是否成功获取到鱼列表并且 hasMore 为 true
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        // 如果没有成功获取到鱼列表或者 hasMore 为 false，则停止后续操作
                        Log.reportTask("鱼列表查询", Log.Bucket.FAILED);
                        return;
                    }
                    hasMore = jo.optBoolean("hasMore");
                    // 获取鱼列表中的fishVOS数组
                    if (!jo.has("fishVOS")) {
                        Log.taskResult("鱼列表查询", false, "服务端没给鱼列表");
                        return;
                    }
                    JSONArray fishVOS = jo.getJSONArray("fishVOS");
                    int used = useUniversalPiece(fishVOS, holdsNum, reported);
                    if (used <= 0) {
                        // 本页没有可用拼图（或替换失败）：持有数不会减少，继续翻页也是空转，直接结束
                        break;
                    }
                    holdsNum -= used;
                }
            }
            if (reported[0] == 0) {
                Log.taskSkipped("万能拼图使用", totalHolds <= 0 ? "没有万能拼图" : "没有缺拼图的鱼");
            }
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            reportException("万能拼图使用异常", t);
        }
    }

    private static int useUniversalPiece(JSONArray fishVOS, int holdsNum, int[] reported) {
        int count = 0;
        try {
            for (int i = 0; i < fishVOS.length() && count < holdsNum; i++) {
                JSONObject fishVO = fishVOS.getJSONObject(i);
                if (!fishVO.has("pieces")) {
                    continue;
                }
                count += useUniversalPiece(fishVO, holdsNum - count, reported);
            }
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            reportException("万能拼图使用异常", t);
            reported[0]++;
        }
        return count;
    }

    private static int useUniversalPiece(JSONObject fishVO, int holdsNum, int[] reported) {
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
            if (useUniversalPiece(assetsDetails, name, holdsNum - assetsDetails.length(), reported)) {
                TimeUtil.sleep(1000);
                return assetsDetails.length();
            }
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            reportException("万能拼图使用异常", t);
            reported[0]++;
        }
        return 0;
    }

    private static Boolean useUniversalPiece(JSONArray assetsDetails, String name, int holdsNum, int[] reported) {
        try {
            if (assetsDetails.length() == 0) {
                // 这条鱼不缺拼图，不算任务
                return false;
            }
            JSONObject jo = new JSONObject(AntOceanRpcCall.useUniversalPiece(assetsDetails));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                int userCount = assetsDetails.length();
                Log.other("神奇海洋🐳使用[万能拼图*" + userCount + "]迎回[" + name + "]#剩余[万能拼图*" + holdsNum + "]");
                Log.reportTask("迎回::" + name, true);
                Log.addSpending("万能拼图", userCount);
                reported[0]++;
                return true;
            }
            Log.reportTask("迎回::" + name, false);
            reported[0]++;
        } catch (Throwable t) {
            Log.err(TAG, "useUniversalPiece error:", t);
            reportException("迎回::" + name, t);
            reported[0]++;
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
     * 神秘海洋主方法
     */
    private void antfishRun() {
        try {
            // 1. 查询海洋状态
            if (!antfishQueryStatus()) {
                Log.reportTask("摸鱼状态查询", Log.Bucket.FAILED);
                return;
            }

            // 2. 查询主页信息
            antfishQueryHomePage();

            // 3. 点赞得能量
            if (antfishAppraise.getValue()) {
                antfishAppraiseFish();
            }

            // 4. 查询并处理任务
            if (antfishAutoTask.getValue()) {
                antfishHandleTasks();
            }

            // 5. 执行摸鱼
            touchfish();


        } catch (Throwable t) {
            Log.err(TAG, "antfishRun err:", t);
            reportException("海洋摸鱼异常", t);
        }
    }

    /**
     * 查询海洋状态
     */
    private boolean antfishQueryStatus() {
        try {
            String result = AntOceanRpcCall.antfishStatus();
            JSONObject jo = new JSONObject(result);

            if (MessageUtil.checkResultCode(TAG, jo)) {
                String fishStatus = jo.optString("fishStatus", "DEFAULT_AI_FISH");
                int level = jo.optInt("level", 0);
                if("DEFAULT_AI_FISH".equals(fishStatus)){
                    drawFish();
                }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishQueryStatus err:", t);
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

            if (MessageUtil.checkResultCode(TAG, jo)) {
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
                            String ownerUserId = owner.optString("userId", "");
                            if (!ownerNickName.isEmpty()) {
                                Log.i(TAG + "海洋摸鱼🐟当前鱼状态["+ fishInteractStatus +"]主人[" + ownerNickName + "](" + ownerUserId + ")");
                            }
                        }
                    }
                }
                Log.i(TAG + "海洋摸鱼🐟当前赛季[" + seasonTitle + "](" + seasonId + ")项目[" + projectName + "](" + region + ")用户[" + nickName + "]鱼状态["+ fishInteractStatus +"]等级[" + fishLevelName + "]可摸鱼"+remainTouchChance+"累计摸" + touchTotal + "累计获得能量" + touchEnergy + "g(总"+energy+"g)");
                //鱼被困了，解救鱼
                if("CAPTURED".equals(fishInteractStatus)){
                    rescueFish();
                }
            } else {
                Log.reportTask("摸鱼主页查询", Log.Bucket.FAILED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishQueryHomePage err:", t);
            reportException("摸鱼主页查询", t);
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

            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("开通摸鱼🐟提交画鱼成功");
                Toast.show("开通摸鱼🐟提交画鱼成功");
                Log.reportTask("开通摸鱼", true);
                return true;
            }
            Log.reportTask("开通摸鱼", false);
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
            if (MessageUtil.checkResultCode(TAG, jo)) {
                // 解析解救后的状态
                JSONObject myFish = jo.optJSONObject("myFish");
                if (myFish != null) {
                    JSONObject interactVO = myFish.optJSONObject("interactVO");
                    if (interactVO != null) {
                        String fishInteractStatus = interactVO.optString("fishInteractStatus", "");
                        int remainChance = interactVO.optInt("remainTouchChance", 0);
                        int touchTotal = interactVO.optInt("touchTotal", 0);
                        
                        Log.other("摸鱼解救🐟解救成功[" + fishInteractStatus + "]可摸鱼次数" + remainChance + "累计摸鱼" + touchTotal);
                        Toast.show("摸鱼解救🐟解救成功[" + fishInteractStatus + "]");
                    } else {
                        Log.other("摸鱼任务🐟解救成功");
                    }
                } else {
                    Log.other("摸鱼任务🐟解救成功");
                }
                Log.reportTask("解救鱼", true);
                return true;
            }
            Log.reportTask("解救鱼", false);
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
        if (Status.hasFlagToday("Ocean::FISH_APPRAISE_LIMIT")) {
            Log.taskSkipped("摸鱼点赞", "今天点赞次数已达上限");
            return;
        }
        int totalEnergy = 0;
        int count = 0;
        boolean failed = false;
        try {
            // 护底：服务端若一直返回可评价的鱼（评价过却仍标 canAppraise），避免死循环
            final int MAX_APPRAISE = 40;
            outer:
            while (count < MAX_APPRAISE) {
                JSONObject jo = new JSONObject(AntOceanRpcCall.antfishQueryNeedAppraiseFishList());
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    failed = true;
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
                    if (!MessageUtil.checkResultCode(TAG, appraiseJo)) {
                        Log.other("海洋摸鱼🐟点赞失败");
                        failed = true;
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
            // 点赞几十次合并成一条任务计数（原有汇总行已带次数和能量）
            if (count > 0 && totalEnergy == 0) {
                // 点赞成功却无奖励：服务端剩余次数并未归零，仍会推出可评的鱼，据此认定今日已满额
                Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                Log.i(TAG + "点赞摸鱼：今日已达上限（本轮点" + count + "次无奖励）");
                Log.taskSkipped("摸鱼点赞", "今天点赞已满额，本轮点了" + count + "次没能量");
            } else if (count > 0) {
                Log.other("海洋摸鱼🎖️点赞[" + count + "]次共获得" + totalEnergy + "g能量");
                Log.reportTask("摸鱼点赞", true);
                Log.addReward("能量g", totalEnergy);
            } else if (failed) {
                Log.reportTask("摸鱼点赞", false);
            } else {
                Log.i(TAG + "点赞摸鱼：今日无可点赞次数");
                Log.taskSkipped("摸鱼点赞", "今天没有可点赞的鱼或次数已满");
            }
            if (failed && count > 0) {
                // 点了一部分后查询或点赞被拒：已点的算成功，断的那截单独记失败
                Log.reportTask("摸鱼点赞::后续", Log.Bucket.FAILED);
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishAppraiseFish err:", t);
            if (count > 0 && totalEnergy > 0) {
                Log.reportTask("摸鱼点赞", true);
                Log.addReward("能量g", totalEnergy);
            }
            reportException("摸鱼点赞异常", t);
        }
    }

    /**
     * 处理任务（查询并完成任务获取摸鱼次数）
     */
    private void antfishHandleTasks() {
        try {
            String result = AntOceanRpcCall.antfishListTask();
            JSONObject jo = new JSONObject(result);

            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("摸鱼任务查询", Log.Bucket.FAILED);
                return;
            }

            JSONArray taskInfoList = jo.optJSONArray("taskInfoList");
            if (taskInfoList == null || taskInfoList.length() == 0) {
                Log.i("海洋摸鱼🐟暂无任务");
                Log.taskSkipped("摸鱼任务", "服务端没下发摸鱼任务");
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

                // 解析任务奖励信息
                JSONObject taskRights = taskInfo.optJSONObject("taskRights");
                int awardCount = taskRights != null ? taskRights.optInt("awardCount", 0) : 0;

                String key = "ocean::fish::" + taskType;
                // 已完成任务领取奖励
                if ("FINISHED".equals(taskStatus)) {
                    int claimed = antfishReceiveTaskAward(taskType);
                    if (claimed > 0) {
                        Log.other("摸鱼任务🎖️领取[" + taskTitle + "]获得摸鱼次数*" + awardCount);
                        Log.addReward("摸鱼次数", awardCount);
                    }
                    // 今天已停领奖的还欠着，算待处理
                    Log.reportTask(key, claimed > 0 ? Log.Bucket.SUCCESS
                            : claimed == 0 ? Log.Bucket.PENDING : Log.Bucket.FAILED);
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
                            Log.other("摸鱼任务🎖️领取[" + taskTitle + "]获得摸鱼次数*" + awardCount);
                            Log.addReward("摸鱼次数", awardCount);
                            Log.reportTask(key, true);
                        } else if (claimed == 0) {
                            Log.reportTask(key, Log.Bucket.PENDING);
                        } else if (outcome == Outcome.DONE) {
                            // 伪申报刚发出的领奖没领到仍是待处理，不改判
                            Log.reportTask(key, Log.Bucket.FAILED);
                        }
                    }
                } else {
                    received++;
                }
            }
            if (reported == 0) {
                Log.taskSkipped("摸鱼任务", received > 0 ? "摸鱼任务都已领取" : "服务端没下发摸鱼任务");
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishHandleTasks err:", t);
            reportException("摸鱼任务异常", t);
        }
    }

    /**
     * 完成任务：完成与否以任务列表为准（探针复核），响应不可信；
     * 400000040「不支持rpc调用」由 TaskAttemptPolicy 代为伪申报（同 antiep 家族）。
     */
    private Outcome antfishFinishTask(String taskTitle, String taskType) {
        Outcome outcome = TaskAttemptPolicy.handle("ocean::fish::" + taskType, taskTitle, null,
                () -> attemptAntfishFinishTask(taskTitle, taskType), Log::other,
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
            if (MessageUtil.checkResultCode(TAG, jo)) {
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, "ANTAIFISH")) {
                return Outcome.UNSUPPORTED;
            }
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
                jo -> MessageUtil.checkResultCode(TAG, jo),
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
            if (Status.hasFlagToday("Ocean::ANTAIFISH_TaskAward")) {
                return 0;
            }
            String result = AntOceanRpcCall.antfishReceiveTaskAward(taskType);
            JSONObject jo = new JSONObject(result);
            if (!jo.optBoolean("success", false)) {
                Log.record("领取海洋摸鱼[" + jo.optString("desc", "无返回结果") + "]今天不再执行");
                Status.flagToday("Ocean::ANTAIFISH_TaskAward_Limitid");
            }
            if (MessageUtil.checkResultCode(TAG, jo)) {
                return 1;
            }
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

            if (!MessageUtil.checkResultCode(TAG, homeJo)) {
                Log.reportTask("摸鱼", Log.Bucket.FAILED);
                return;
            }

            // 从主页响应中获取摸鱼相关信息
            JSONObject myFish = homeJo.optJSONObject("myFish");
            if (myFish == null) {
                Log.record("海洋摸鱼未获取到[我的鱼信息]");
                Log.reportTask("摸鱼", Log.Bucket.FAILED);
                return;
            }

            // 获取交互状态
            JSONObject interactVO = myFish.optJSONObject("interactVO");
            if (interactVO == null) {
                Log.i("海洋摸鱼🐟未获取到交互状态信息");
                Log.reportTask("摸鱼", Log.Bucket.FAILED);
                return;
            }

            int remainTouchChance = interactVO.optInt("remainTouchChance", 0);


            if (remainTouchChance <= 0) {
                Log.taskSkipped("摸鱼", "没有剩余摸鱼次数");
                return;
            }

            // 执行摸鱼循环
            // 护底：防止服务端未返回剩余摸鱼次数导致 while 永不退出（线程永久挂起，只能重启进程恢复）
            int touchGuard = 0;
            boolean failed = false;
            final int MAX_TOUCH = 200;
            while (remainTouchChance > 0 && touchGuard < MAX_TOUCH) {
                touchGuard++;
                String touchResult = AntOceanRpcCall.antfishTouchfish();
                JSONObject touchJo = new JSONObject(touchResult);

                if (!MessageUtil.checkResultCode(TAG, touchJo)) {
                    Log.other("海洋摸鱼🐟摸鱼失败");
                    failed = true;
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
                        String captureUserId = captureInfoVO.optString("userId", "未知ID");
                        String displayName = captureNickName.isEmpty() ? captureUserId : captureNickName;
                        Log.other("海洋摸鱼🐟摸到了[" + displayName + "]的鱼获得" + popup.optInt("rightsNums", 0) + "g能量");
                        Toast.show("海洋摸鱼🐟获得" + popup.optInt("rightsNums", 0) + "g能量");
                    } else {
                        Log.other("海洋摸鱼🐟[" + popup.optString("name", "") + "]" + popup.optInt("rightsNums", 0) + "g");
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
                    Log.record("海洋摸鱼🐟服务端未返回剩余摸鱼次数，结束摸鱼循环避免死循环");
                    break;
                }
            }

            if (touchGuard >= MAX_TOUCH) {
                Log.record("海洋摸鱼🐟摸鱼循环达到上限[" + MAX_TOUCH + "]，强制退出（疑似服务端未正确递减剩余次数）");
            }

            // 摸几十次合并成一条任务计数（原有汇总行已带次数和能量）
            if (touchCount > 0) {
                Log.other("海洋摸鱼🐟[本次]#摸鱼" + touchCount + "次#获得" + totalEnergy + "g能量");
                Log.reportTask("摸鱼", true);
                Log.addReward("能量g", totalEnergy);
                Toast.show("海洋摸鱼🐟获得" + totalEnergy + "g能量");
                if (failed) {
                    Log.reportTask("摸鱼::后续", Log.Bucket.FAILED);
                } else if (touchGuard >= MAX_TOUCH) {
                    Log.taskPending("摸鱼剩余", "本轮摸满" + MAX_TOUCH + "次护底，剩下的下一轮再摸");
                }
            } else {
                Log.reportTask("摸鱼", false);
            }

        } catch (Throwable t) {
            Log.err(TAG, "antfishDrawFish err:", t);
            if (touchCount > 0) {
                // 已经摸到的能量是服务端确认过的，异常不能把这截吞掉
                Log.reportTask("摸鱼", true);
                Log.addReward("能量g", totalEnergy);
            }
            reportException("摸鱼异常", t);
        }
    }

}
