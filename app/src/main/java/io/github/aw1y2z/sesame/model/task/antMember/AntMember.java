package io.github.aw1y2z.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.MemberBenefitRefreshState;
import io.github.aw1y2z.sesame.data.ModelFields;

import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntMemberAdTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntMemberTaskList;
import io.github.aw1y2z.sesame.entity.AlipayWelfareFundTaskList;
import io.github.aw1y2z.sesame.entity.AlipayGoldTicketTaskList;
import io.github.aw1y2z.sesame.entity.MemberBenefit;
import io.github.aw1y2z.sesame.util.idMap.GoldTicketTaskListMap;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.extensions.ExtensionsHandle;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter;
import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.AntMemberAdTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.AntMemberTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.MemberBenefitIdMap;
import io.github.aw1y2z.sesame.util.idMap.PromiseSimpleTemplateIdMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class AntMember extends BaseAntMember {

    private static final String TAG = AntMember.class.getSimpleName();

    /**
     * `doFarmTask` 已发出、但响应不足以判定成败的游戏中心任务：{@code taskId -> 任务标题}。
     * <p>由 {@link #verifyPendingTasks()} 在列表处理完后按任务列表状态核对。
     */
    private final Map<String, String> pendingVerifyTasks = new LinkedHashMap<>();


    /** 同轮核对配置（见 TaskAlternative.verify） */
    private static final TaskAlternative.VerifyConfig VERIFY_CFG = new TaskAlternative.VerifyConfig(
            "AntMember", "AntMemberTaskList", "会员任务", "游戏中心", true, msg -> Log.other(msg));

    /** 游戏中心宝箱每日上限（首页 {@code taskModule.dailyTaskCertCntUpperLimit} 的兜底值）。 */
    private static final int GAME_CENTER_CERT_LIMIT = 30;

    @Override
    public String getName() {
        return "会员";
    }
    
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.MEMBER;
    }

    private BooleanModelField AntMemberTask;
    private BooleanModelField AutoAntMemberTaskList;
    private SelectModelField AntMemberTaskList;

    // 会员广告任务：独立开关 + 独立黑名单，与会员任务互不干扰（运行共用取数、各自过滤）
    private BooleanModelField enableAdTask;
    private BooleanModelField AutoAntMemberAdTaskList;
    private SelectModelField AntMemberAdTaskList;

    private BooleanModelField memberSign;
    private ChoiceModelField stockMarketGuessStrategy;
    private BooleanModelField memberPointExchangeBenefit;
    private SelectModelField memberPointExchangeBenefitList;

    public BooleanModelField getMemberPointExchangeBenefit() {
        return memberPointExchangeBenefit;
    }

    public SelectModelField getMemberPointExchangeBenefitList() {
        return memberPointExchangeBenefitList;
    }


    private BooleanModelField promise;
    private SelectModelField promiseList;
    private BooleanModelField enableGameCenter;

    /** 黄金票：总开关 enableGoldTicketTask 之下分为签到 / 提取 / 任务三路 */
    private BooleanModelField enableGoldTicketTask;
    private BooleanModelField enableGoldTicketSign;
    private BooleanModelField enableGoldTicketConsume;
    private BooleanModelField enableGoldTicketBrowse;
    private BooleanModelField AutoGoldTicketTaskList;
    private SelectModelField GoldTicketTaskList;

    /** 网商银行福利金 */
    private BooleanModelField welfareFund;
    private BooleanModelField welfareFundSign;
    private BooleanModelField welfareFundTask;
    private BooleanModelField AutoWelfareFundTaskList;
    private SelectModelField WelfareFundTaskList;



    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(AntMemberTask = new BooleanModelField("AntMemberTask", "会员任务", false));
        modelFields.addField(AutoAntMemberTaskList = new BooleanModelField("AutoAntMemberTaskList", "会员任务 | 自动黑名单", true).setDependsOn("AntMemberTask"));
        modelFields.addField(AntMemberTaskList = new SelectModelField("AntMemberTaskList", "会员任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntMemberTaskList::getList).setDependsOn("AutoAntMemberTaskList"));
        modelFields.addField(enableAdTask = new BooleanModelField("AntMemberAdTask", "会员广告任务", false));
        modelFields.addField(AutoAntMemberAdTaskList = new BooleanModelField("AutoAntMemberAdTaskList", "会员广告任务 | 自动黑名单", true).setDependsOn("AntMemberAdTask"));
        modelFields.addField(AntMemberAdTaskList = new SelectModelField("AntMemberAdTaskList", "会员广告任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntMemberAdTaskList::getList).setDependsOn("AutoAntMemberAdTaskList"));
        modelFields.addField(memberSign = new BooleanModelField("memberSign", "会员签到", false));
        modelFields.addField(stockMarketGuessStrategy = new ChoiceModelField("stockMarketGuessStrategy", "天天猜大盘涨跌 | 策略", 0,
                new String[]{"关闭", "跟随多数", "反向", "随机"})
                .setDescription("每天用会员积分投注猜大盘涨跌，档位自动选能负担的最大档（XR 原样）；猜错积分不返还"));
        modelFields.addField(memberPointExchangeBenefit = new BooleanModelField("memberPointExchangeBenefit", "会员积分 | 兑换权益", false));
        modelFields.addField(memberPointExchangeBenefitList = new SelectModelField("memberPointExchangeBenefitList", "会员积分 | 权益列表", new LinkedHashSet<>(), MemberBenefit::getList).setDependsOn("memberPointExchangeBenefit"));
        modelFields.addField(enableGameCenter = new BooleanModelField("enableGameCenter", "游戏中心 | 得乐园豆", false));
        //modelFields.addField(promise = new BooleanModelField("promise", "生活记录 | 坚持做", false));
        //modelFields.addField(promiseList = new SelectModelField("promiseList", "生活记录 | 坚持做列表", new LinkedHashSet<>(), PromiseSimpleTemplate::getList));
        modelFields.addField(enableGoldTicketTask = new BooleanModelField("enableGoldTicketTask", "黄金票 | 开启", false));
        modelFields.addField(enableGoldTicketSign = new BooleanModelField("enableGoldTicketSign", "黄金票 | 签到", false).setDependsOn("enableGoldTicketTask"));
        modelFields.addField(enableGoldTicketConsume = new BooleanModelField("enableGoldTicketConsume", "黄金票 | 提取", false).setDependsOn("enableGoldTicketTask"));
        modelFields.addField(enableGoldTicketBrowse = new BooleanModelField("enableGoldTicketBrowse", "黄金票 | 任务", false).setDependsOn("enableGoldTicketTask"));
        modelFields.addField(AutoGoldTicketTaskList = new BooleanModelField("AutoGoldTicketTaskList", "黄金票任务 | 自动黑名单", true).setDependsOn("enableGoldTicketBrowse"));
        modelFields.addField(GoldTicketTaskList = new SelectModelField("GoldTicketTaskList", "黄金票任务 | 黑名单列表", new LinkedHashSet<>(), AlipayGoldTicketTaskList::getList).setDependsOn("AutoGoldTicketTaskList"));
        modelFields.addField(welfareFund = new BooleanModelField("welfareFund", "福利金 | 开启", false));
        modelFields.addField(welfareFundSign = new BooleanModelField("welfareFundSign", "福利金 | 签到", true).setDependsOn("welfareFund"));
        modelFields.addField(welfareFundTask = new BooleanModelField("welfareFundTask", "福利金 | 任务", true).setDependsOn("welfareFund"));
        modelFields.addField(AutoWelfareFundTaskList = new BooleanModelField("AutoWelfareFundTaskList", "福利金任务 | 自动黑名单", true).setDependsOn("welfareFundTask"));
        modelFields.addField(WelfareFundTaskList = new SelectModelField("WelfareFundTaskList", "福利金任务 | 黑名单列表", new LinkedHashSet<>(), AlipayWelfareFundTaskList::getList).setDependsOn("AutoWelfareFundTaskList"));
        return modelFields;
    }
    
    /** 权益刷新图标的内部选择 key：只启动选中模型时认它，不靠整组放行 */
    @Override
    protected java.util.List<String> extraExecSelectionKeys() {
        return java.util.Collections.singletonList("memberBenefitRefresh");
    }

    /** 权益列表刷新图标手动拉库：绕过模块开关与收能量时段，点了就跑（只拉库不兑换） */
    @Override
    protected boolean allowManualBypass() {
        return ExecContext.isExplicitlySelected("memberBenefitRefresh");
    }

    @Override
    public Boolean check() {
        // 强制执行/手动拉库不被收能量时段挡住（用户明确点了）
        if (ExecContext.isForce() || ExecContext.isExplicitlySelected("memberBenefitRefresh")) {
            return true;
        }
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️蚂蚁会员:当前为仅收能量时间");
            return false;
        }
        return true;
    }
    
    @Override
    public void run() {
        try {
            // 权益列表标题刷新图标手动拉库：只拉库，不跑其他会员任务
            if (ExecContext.isExplicitlySelected("memberBenefitRefresh")) {
                String uid = UserIdMap.getCurrentUid();
                MemberBenefitIdMap.load(uid);
                int before = MemberBenefitIdMap.getMap().size();
                MemberBenefitRefreshState.markRunning(uid);
                Log.record("会员积分[手动刷新权益列表]#开始拉库");
                boolean ok = AntMemberExchange.fetchDynamicBenefits();
                int total = MemberBenefitIdMap.getMap().size();
                if (ok) {
                    MemberBenefitRefreshState.markDone(uid, total, Math.max(0, total - before));
                    Log.record("会员积分[手动刷新权益列表]#拉库完成，权益数=" + total);
                } else {
                    MemberBenefitRefreshState.markFailed(uid, "拉库失败，看日志");
                    Log.record("会员积分[手动刷新权益列表]#拉库失败");
                }
                return;
            }
            // 映射是进程内存态，重启后为空，每轮先按账号载入（当天不会重复拉列表）
            AntMemberTaskListMap.load();
            AntMemberAdTaskListMap.load();
            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initMember")) {
                initMemberTaskListMap(AutoAntMemberTaskList.getValue(), AntMemberTask.getValue());
                Status.flagToday("BlackList::initMember");
            }
            else if (AntMemberTaskListMap.getMap().isEmpty() && !Status.hasFlagToday("BlackList::initMemberRecover")) {
                // 当天已初始化过、映射却为空：补拉一次，否则配置页候选项会一直是空的
                Status.flagToday("BlackList::initMemberRecover");
                initMemberTaskListMap(AutoAntMemberTaskList.getValue(), AntMemberTask.getValue());
            }
            
            if (memberSign.getValue()) {
                Log.configItem("会员签到", "memberSign", this::memberSign);
            }

            if (stockMarketGuessStrategy.getValue() >= 1 && stockMarketGuessStrategy.getValue() <= 3) {
                if (Status.hasFlagToday("MemberTask::stockMarketGuess")) {
                    Log.configItemSkipped("股市竞猜", "stockMarketGuessStrategy", "今日已参与");
                } else {
                    Log.configItem("股市竞猜", "stockMarketGuessStrategy", () -> stockMarketGuess(stockMarketGuessStrategy.getValue()));
                }
            }
            
            if (AntMemberTask.getValue()) {
              Log.configItem("会员任务", "AntMemberTask", () -> {
                if (!Status.hasFlagToday("MemberTask::queryPointCertDone")) {
                    if (queryPointCert(1, 8)) {
                        Status.flagToday("MemberTask::queryPointCertDone");
                    }
                }
                // 两个列表各自限流，互不门控：「可领任务」列表才是浏览任务的主要来源，
                // 不能因为 signPageTaskList 被限流就整体跳过
                runSignPageTaskList(false, AntMemberTaskList.getValue());
                runQueryAllStatusTaskList(false, AntMemberTaskList.getValue());
              });
            }
            if (enableAdTask.getValue()) {
              Log.configItem("会员广告任务", "AntMemberAdTask", () -> {
                if (AutoAntMemberAdTaskList.getValue()) {
                    Set<String> blackList = MessageUtil.presetBlackList("AntMember", "AntMemberAdTaskList");
                    Set<String> whiteList = new LinkedHashSet<>();
                    whiteList.add("会员签到");
                    whiteList.add("会员积分");
                    whiteList.add("游戏中心");
                    whiteList.add("黄金票");
                    whiteList.add("福利金");
                    whiteList.add("网商银行");
                    whiteList.add("蚂蚁积分");
                    whiteList.add("攒积分");
                    MessageUtil.syncTaskBlackList("会员广告任务", "AntMemberAdTaskList", blackList, whiteList, AntMemberAdTaskList);
                }
                // 广告任务：复用会员任务的取数结果(共享缓存)，只处理 adTask=true 且无 targetBusiness 的任务
                runSignPageTaskList(true, AntMemberAdTaskList.getValue());
                runQueryAllStatusTaskList(true, AntMemberAdTaskList.getValue());
              });
            }
            
            // 许愿池每日检查：checkTime 到点 + 领分后各一次；开关关不置标记，
            // 强制执行立即处理不消费每日标记。checkTime 定时线程与秒杀排程每轮重排校准。
            if (memberPointExchangeBenefit.getValue() || ExecContext.isForce()) {
                Log.configItem("会员兑换许愿池", "memberPointExchangeBenefit",
                        () -> AntMemberExchange.dailyWishPoolCheck(ExecContext.isForce()));
            }
            AntMemberExchange.scheduleWishPoolDailyCheck();
            AntMemberExchange.scheduleWishPoolSecKill();
            // 我的快递福利加已搬进魔盒「我的快递」入口（2026-12-11），不在会员组跑了
            if (enableGoldTicketTask.getValue()) {
                Log.configItem("黄金票", "enableGoldTicketTask", this::goldTicket);
            }
            if (enableGameCenter.getValue()) {
              Log.configItem("游戏中心乐园豆", "enableGameCenter", () -> {
                //检查并执行签到
                checkAndDoSignIn();
                //查询并处理任务列表
                queryAndProcessTaskList();
                //游戏中心任务奖励（整场景一键领取；游戏类任务需真实游玩才能推进，不做完成尝试）
                gameCenterTaskPrize("xlyy_WJCNJT");

                //查询玩乐豆小球列表，有则领取
                queryPointBallList();
              });
            }
            if (welfareFund.getValue()) {
                Log.configItem("福利金", "welfareFund", () -> WelfareFund.run(welfareFundSign.getValue(), welfareFundTask.getValue(),
                        AutoWelfareFundTaskList.getValue(), WelfareFundTaskList.getValue()));
            }
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }
    
    public static void initMemberTaskListMap(boolean AutoAntMemberTaskList, boolean AntMemberTask) {
        try {
            //初始化AntMemberTaskListMap
            AntMemberTaskListMap.load();
            AntMemberAdTaskListMap.load();
            // 广告任务的预置黑名单（当前为空）
            for (String task : MessageUtil.presetBlackList("AntMember", "AntMemberAdTaskList")) {
                AntMemberAdTaskListMap.add(task, task);
            }
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntMember", "AntMemberTaskList");
            // 可继续添加更多黑名单任务
            
            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一逛芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntMemberTaskListMap.add(task, task);
            }
            
            JSONObject jo;
            if (AntMemberTask) {
                boolean hasNextPage = true;
                int page = 1;
                do {
                    jo = new JSONObject(AntMemberRpcCall.queryPointCert(page, 8));
                    TimeUtil.sleep(500);
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        break;
                    }
                    hasNextPage = jo.getBoolean("hasNextPage");
                    page++;
                    JSONArray jaCertList = jo.getJSONArray("certList");
                    for (int i = 0; i < jaCertList.length(); i++) {
                        jo = jaCertList.getJSONObject(i);
                        String bizTitle = jo.getString("bizTitle");
                        AntMemberTaskListMap.add(bizTitle, bizTitle);
                    }
                }
                while (hasNextPage);
                
                jo = new JSONObject(AntMemberRpcCall.queryAllStatusTaskList());
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    JSONArray availableTaskList = jo.optJSONArray("availableTaskList");
                    if (availableTaskList != null) {
                        for (int i = 0; i < availableTaskList.length(); i++) {
                            JSONObject task = availableTaskList.optJSONObject(i);
                            JSONObject taskConfigInfo = task == null ? null : task.optJSONObject("taskConfigInfo");
                            String name = taskConfigInfo == null ? "" : taskConfigInfo.optString("name", "");
                            if (!name.isEmpty()) {
                                AntMemberTaskListMap.add(name, name);
                            }
                        }
                    }
                    JSONArray taskHistoryList = jo.optJSONArray("taskHistoryList");
                    if (taskHistoryList != null) {
                        for (int i = 0; i < taskHistoryList.length(); i++) {
                            JSONObject task = taskHistoryList.optJSONObject(i);
                            JSONObject taskConfigInfo = task == null ? null : task.optJSONObject("taskConfigInfo");
                            String name = taskConfigInfo == null ? "" : taskConfigInfo.optString("name", "");
                            if (!name.isEmpty()) {
                                AntMemberTaskListMap.add(name, name);
                            }
                        }
                    }
                }
                
                //保存任务到配置文件
                AntMemberTaskListMap.save();
                if (!AntMemberAdTaskListMap.getMap().isEmpty()) {
                    AntMemberAdTaskListMap.save();
                }
                Log.record("同步任务🉑会员任务列表");
                
                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntMemberTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields antMember = config.getModelFieldsMap().get("AntMember");
                    SelectModelField AntMemberTaskList = (SelectModelField) antMember.get("AntMemberTaskList");
                    if (AntMemberTaskList == null) {
                        return;
                    }
                    
                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("会员任务", "AntMemberTaskList", blackList, whiteList, AntMemberTaskList);
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "initMemberTaskListMap err:", t);
        }
    }
    
    private void memberSign() {
        try {
            if (Status.hasFlagToday("member::sign")) {
                Log.reportTask("会员签到", Log.Bucket.SKIPPED);
            } else {
                JSONObject jo = new JSONObject(AntMemberRpcCall.queryMemberSigninCalendar());
                TimeUtil.sleep(500);
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    if (jo.getBoolean("autoSignInSuccess")) {
                        Log.other("会员任务📅签到[坚持" + jo.getString("signinSumDay") + "天]#获得[" + jo.getString("signinPoint") + "积分]");
                        Log.reportTask("会员签到", true);
                        try { Log.addReward("积分", Long.parseLong(jo.getString("signinPoint").trim())); } catch (Throwable ignored) { }
                    } else {
                        Log.reportTask("会员签到", Log.Bucket.SKIPPED);
                    }
                    Status.flagToday("member::sign");
                } else {
                    // 查询被拒不能当跳过：今日标记也没落，下一轮还会重试
                    Log.reportTask("会员签到查询", false);
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "memberSign err:", t);
        }
    }
    
    /**
     * 列表状态探针：重拉积分凭证列表（该列表是"待领"清单），按 id 逐页匹配——
     * 仍在列表＝确实没领到；消失了＝已领到。一次都没拉到则返回 UNKNOWN（不据此判"已领到"）。
     */
    private static TaskAttemptPolicy.ProbeResult probePointCertStatus(int page, int pageSize, String certId) {
        try {
            boolean anyFetched = false;
            for (int p = 1; p <= page; p++) {
                JSONObject jo = new JSONObject(AntMemberRpcCall.queryPointCert(p, pageSize));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    continue;
                }
                anyFetched = true;
                JSONArray certList = jo.optJSONArray("certList");
                if (certList == null) {
                    continue;
                }
                for (int i = 0; i < certList.length(); i++) {
                    JSONObject cert = certList.optJSONObject(i);
                    if (cert != null && certId.equals(cert.optString("id"))) {
                        return TaskAttemptPolicy.ProbeResult.TODO;
                    }
                }
            }
            // 凭证已不在待领清单里：视为已领到；但一次都没拉到列表时不可据此判定
            return anyFetched ? TaskAttemptPolicy.ProbeResult.RECEIVED : TaskAttemptPolicy.ProbeResult.UNKNOWN;
        } catch (Throwable t) {
            Log.err(TAG, "probePointCertStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    private boolean queryPointCert(int page, int pageSize) {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.queryPointCert(page, pageSize));
            TimeUtil.sleep(500);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.i(TAG, "queryPointCert page=" + page + " 接口返回失败");
                Log.reportTask("积分凭证查询", false);
                return false;
            }
            boolean hasNextPage = jo.getBoolean("hasNextPage");
            JSONArray jaCertList = jo.getJSONArray("certList");
            Log.i(TAG, "queryPointCert page=" + page + " certList.size=" + jaCertList.length() + " hasNextPage=" + hasNextPage);
            if (page == 1 && jaCertList.length() == 0) {
                Log.reportTask("积分凭证", Log.Bucket.SKIPPED);
            }
            for (int i = 0; i < jaCertList.length(); i++) {
                jo = jaCertList.getJSONObject(i);
                String bizTitle = jo.getString("bizTitle");
                String id = jo.getString("id");
                //黑名单任务跳过
                if (AntMemberTaskList.getValue().contains(bizTitle)) {
                    Log.reportTask("积分凭证::" + id, Log.Bucket.SKIPPED);
                    continue;
                }
                int pointAmount = jo.getInt("pointAmount");
                jo = new JSONObject(AntMemberRpcCall.receivePointByUser(id));
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.other("会员任务🎖️领取[" + bizTitle + "]奖励#获得[" + pointAmount + "积分]");
                    Log.reportTask("积分凭证::" + id, true);
                    Log.addReward("积分", pointAmount);
                } else {
                    // 领奖收口：先按积分凭证列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
                    // 失败响应另存 final：jo 在循环里会被反复赋值，不能直接被 lambda 捕获
                    final JSONObject failJo = jo;
                    boolean received = TaskAward.confirmReceivedOrBlackList("会员任务🎖️领取",
                            k -> probePointCertStatus(page, pageSize, id), id, bizTitle,
                            () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", bizTitle, failJo),
                            msg -> Log.other(msg));
                    Log.reportTask("积分凭证::" + id, received);
                    if (received) {
                        // 凭证已不在待领清单：面额就是本轮到账
                        Log.addReward("积分", pointAmount);
                    }
                }
            }
            if (hasNextPage) {
                queryPointCert(page + 1, pageSize);
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "queryPointCert err:", t);
            return false;
        }
    }
    
    
    
    // 生活记录
    private void promise() {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.promiseQueryHome());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            JSONArray promiseSimpleTemplates = jo.getJSONArray("promiseSimpleTemplates");
            for (int i = 0; i < promiseSimpleTemplates.length(); i++) {
                jo = promiseSimpleTemplates.getJSONObject(i);
                String templateId = jo.getString("templateId");
                String promiseName = jo.getString("promiseName");
                String status = jo.getString("status");
                if ("un_join".equals(status) && promiseList.getValue().contains(templateId)) {
                    promiseJoin(querySingleTemplate(templateId));
                }
                PromiseSimpleTemplateIdMap.add(templateId, promiseName);
            }
            PromiseSimpleTemplateIdMap.save(UserIdMap.getCurrentUid());
        }
        catch (Throwable t) {
            Log.err(TAG, "promise err:", t);
        }
    }
    
    private JSONObject querySingleTemplate(String templateId) {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.querySingleTemplate(templateId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return null;
            }
            jo = jo.getJSONObject("data");
            JSONObject result = new JSONObject();
            
            result.put("joinFromOuter", false);
            result.put("templateId", jo.getString("templateId"));
            result.put("autoRenewStatus", Boolean.valueOf(jo.getString("autoRenewStatus")));
            
            JSONObject joinGuarantyRule = jo.getJSONObject("joinGuarantyRule");
            joinGuarantyRule.put("selectValue", joinGuarantyRule.getJSONArray("canSelectValues").getString(0));
            joinGuarantyRule.remove("canSelectValues");
            result.put("joinGuarantyRule", joinGuarantyRule);
            
            JSONObject joinRule = jo.getJSONObject("joinRule");
            joinRule.put("selectValue", joinRule.getJSONArray("canSelectValues").getString(0));
            joinRule.remove("joinRule");
            result.put("joinRule", joinRule);
            
            JSONObject periodTargetRule = jo.getJSONObject("periodTargetRule");
            periodTargetRule.put("selectValue", periodTargetRule.getJSONArray("canSelectValues").getString(0));
            periodTargetRule.remove("canSelectValues");
            result.put("periodTargetRule", periodTargetRule);
            
            JSONObject dataSourceRule = jo.getJSONObject("dataSourceRule");
            dataSourceRule.put("selectValue", dataSourceRule.getJSONArray("canSelectValues").getJSONObject(0).getString("merchantId"));
            dataSourceRule.remove("canSelectValues");
            result.put("dataSourceRule", dataSourceRule);
            return result;
        }
        catch (Throwable t) {
            Log.err(TAG, "querySingleTemplate err:", t);
        }
        return null;
    }
    
    private void promiseJoin(JSONObject data) {
        if (data == null) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.promiseJoin(data));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            String promiseName = jo.getString("promiseName");
            Log.other("生活记录📝加入[" + promiseName + "]");
        }
        catch (Throwable t) {
            Log.err(TAG, "promiseJoin err:", t);
        }
    }
    
    // 查询持续做明细任务
    private JSONObject promiseQueryDetail(String recordId) throws JSONException {
        JSONObject jo = new JSONObject(AntMemberRpcCall.promiseQueryDetail(recordId));
        if (!jo.optBoolean("success")) {
            return null;
        }
        return jo;
    }
    
    

    
    private void goldTicket() {
        try {
            boolean doSignIn = enableGoldTicketSign.getValue();
            boolean doTask = enableGoldTicketBrowse.getValue();
            boolean doConsume = enableGoldTicketConsume.getValue();
            if (!doSignIn && !doTask && !doConsume) {
                Log.reportTask("黄金票", Log.Bucket.SKIPPED);
                return;
            }
            // 收取随签到：待收的票是签到等行为攒下的，归在「签到」这一路
            boolean needCollect = doSignIn && !Status.hasFlagToday("goldTicket::collect");
            boolean needSignIn = doSignIn && !Status.hasFlagToday("goldTicket::sign");
            boolean needHomeCheck = doTask && !Status.hasFlagToday("goldTicket::home");
            boolean needWelfare = doTask && !Status.hasFlagToday("goldTicket::welfare");
            boolean needConsume = doConsume && !Status.hasFlagToday("goldTicket::consume");
            if (!needCollect && !needSignIn && !needHomeCheck && !needWelfare && !needConsume) {
                Log.i("黄金票🎫[今日已处理，跳过]");
                Log.reportTask("黄金票", Log.Bucket.SKIPPED);
                return;
            }
            Log.i("黄金票🎫[开始执行]");
            // 先把预置黑名单落进字段值：任务处理是在循环里读该字段的，晚一步就会先发请求再拉黑
            syncGoldTicketCandidates(null);
            JSONObject home = null;
            if (needCollect || needSignIn || needHomeCheck) {
                home = queryGoldTicketHome();
            }
            if (needCollect || needSignIn) {
                if (home == null) {
                    Log.error("黄金票🎫[首页查询失败]跳过签到与收取");
                    Log.reportTask("黄金票首页查询", false);
                } else {
                    if (needCollect) {
                        doGoldTicketCollect(home);
                        Status.flagToday("goldTicket::collect");
                    }
                    if (needSignIn && doGoldTicketSignIn(home)) {
                        Status.flagToday("goldTicket::sign");
                    }
                }
            }
            // 首页与福利中心的任务列表有重叠，本轮已提交过的任务名记在这里，避免重复提交
            Set<String> handledTitles = new HashSet<>();
            if (needHomeCheck) {
                if (home == null) {
                    Log.error("黄金票🎫[首页查询失败]跳过任务扫描");
                    Log.reportTask("黄金票首页查询", false);
                } else if (handleGoldTicketHomeTasks(home, handledTitles)) {
                    Status.flagToday("goldTicket::home");
                }
            }
            if (needWelfare) {
                if (handleGoldTicketWelfareTasks(handledTitles)) {
                    Status.flagToday("goldTicket::welfare");
                }
            }
            if (needConsume) {
                doGoldTicketConsume();
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /**
     * 黄金票系接口只返回 success:true（无 desc / resultCode），而 checkResultCode 要求 desc="处理成功"，
     * 会把这些响应全部误判为失败；故这里以 success/isSuccess 为准，再回退通用判定。
     */
    private static boolean goldTicketOk(String tag, JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (jo.optBoolean("success") || jo.optBoolean("isSuccess")) {
            return true;
        }
        return MessageUtil.checkResultCode(tag, jo);
    }

    private JSONObject queryGoldTicketHome() {
        try {
            String res = AntMemberRpcCall.queryGoldTicketHome();
            if (res == null || res.isEmpty()) {
                return null;
            }
            JSONObject jo = new JSONObject(res);
            if (!goldTicketOk(TAG, jo)) {
                return null;
            }
            return jo;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    private JSONObject getGoldTicketAssetInfo(JSONObject home) {
        if (home == null) {
            return null;
        }
        // 首页响应在 result.upsertData.assetInfo 下，旧的 result.assetInfo 作兜底
        JSONObject asset = home.optJSONObject("assetInfo");
        if (asset == null) {
            JSONObject result = home.optJSONObject("result");
            if (result != null) {
                JSONObject upsertData = result.optJSONObject("upsertData");
                if (upsertData != null) {
                    asset = upsertData.optJSONObject("assetInfo");
                }
                if (asset == null) {
                    asset = result.optJSONObject("assetInfo");
                }
            }
        }
        return asset;
    }

    private boolean doGoldTicketSignIn(JSONObject home) {
        try {
            JSONObject assetInfo = getGoldTicketAssetInfo(home);
            boolean canSign = assetInfo != null && assetInfo.optBoolean("canSign", false);
            if (!canSign) {
                Log.i("黄金票🎫[今日已签到]");
                Log.reportTask("黄金票签到", Log.Bucket.SKIPPED);
                return true;
            }
            Log.i("黄金票🎫[准备签到]");
            boolean signSuccess = false;
            int collectCount = doGoldTicketIndexCollect("签到尝试");
            JSONObject refreshed = queryGoldTicketHome();
            if (refreshed != null) {
                JSONObject ra = getGoldTicketAssetInfo(refreshed);
                boolean stillCanSign = ra != null && ra.optBoolean("canSign", false);
                if (!stillCanSign) {
                    refreshGoldTicketWelfareCenter("首页收取签到");
                    Log.other(collectCount > 0 ? "黄金票🎫[签到成功]#通过首页收取完成签到" : "黄金票🎫[签到成功]");
                    signSuccess = true;
                }
            }
            if (!signSuccess) {
                String signRes = AntMemberRpcCall.welfareCenterTrigger("SIGN");
                if (signRes != null && !signRes.isEmpty()) {
                    JSONObject signJson = new JSONObject(signRes);
                    if (goldTicketOk(TAG, signJson)) {
                        JSONObject signResult = signJson.optJSONObject("result");
                        String amount = "";
                        if (signResult != null) {
                            JSONObject prize = signResult.optJSONObject("prize");
                            if (prize != null) {
                                amount = prize.optString("amount");
                            }
                        }
                        refreshGoldTicketWelfareCenter("签到");
                        JSONObject refreshed2 = queryGoldTicketHome();
                        JSONObject ra2 = refreshed2 != null ? getGoldTicketAssetInfo(refreshed2) : null;
                        signSuccess = refreshed2 != null && (ra2 == null || !ra2.optBoolean("canSign", false));
                        if (signSuccess || (amount != null && !amount.isEmpty())) {
                            Log.other(amount != null && !amount.isEmpty()
                                    ? "黄金票🎫[签到成功]#获得[" + amount + "]" : "黄金票🎫[签到成功]");
                            // prize.amount 没见过实包：只有纯数字才按份数计，带单位文案不猜
                            if (amount != null && amount.trim().matches("[0-9]+")) {
                                Log.addReward("黄金票份", Long.parseLong(amount.trim()));
                            }
                            signSuccess = true;
                        }
                    }
                }
            }
            if (!signSuccess) {
                Log.error("黄金票🎫[签到失败]未找到可用签到返回");
            }
            Log.reportTask("黄金票签到", signSuccess);
            return signSuccess;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    /** 最近一次收取调用是否被服务端拒绝：收 0 份要分清是没得收还是接口失败 */
    private boolean goldCollectFailed;

    private int doGoldTicketIndexCollect(String source) {
        goldCollectFailed = false;
        String needleResponse = AntMemberRpcCall.goldTicketIndexCollect();
        if (needleResponse != null && !needleResponse.isEmpty()) {
            return logGoldTicketCollectResponse(needleResponse, source);
        }
        return logGoldTicketCollectResponse(AntMemberRpcCall.goldBillCollect(), source + "-旧版兼容");
    }

    private boolean refreshGoldTicketWelfareCenter(String source) {
        try {
            String updateResponse = AntMemberRpcCall.welfareCenterUpdate(9);
            if (updateResponse == null || updateResponse.isEmpty()) {
                Log.error("黄金票🎫[" + source + "]福利中心刷新无返回");
                return false;
            }
            JSONObject updateJson = new JSONObject(updateResponse);
            if (!goldTicketOk(TAG, updateJson)) {
                Log.error("黄金票🎫[" + source + "]福利中心刷新失败："
                        + updateJson.optString("resultDesc", updateJson.optString("memo")));
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private int logGoldTicketCollectResponse(String response, String source) {
        if (response == null || response.isEmpty()) {
            goldCollectFailed = true;
            return 0;
        }
        try {
            JSONObject collectJson = new JSONObject(response);
            if (!goldTicketOk(TAG, collectJson)) {
                goldCollectFailed = true;
                String message = collectJson.optString("resultDesc", collectJson.optString("memo"));
                if (message != null && !message.isEmpty()) {
                    Log.other("黄金票🎫[" + source + "]" + message);
                }
                return 0;
            }
            JSONObject result = collectJson.optJSONObject("result");
            if (result == null) {
                return 0;
            }
            JSONArray collectedList = result.optJSONArray("collectedList");
            if (collectedList == null) {
                return 0;
            }
            int count = 0;
            for (int i = 0; i < collectedList.length(); i++) {
                String item = collectedList.optString(i);
                if (item == null || item.isEmpty()) {
                    continue;
                }
                count++;
                Log.other("黄金票🎫[" + source + "]#" + item);
            }
            if (count > 0) {
                JSONObject collectedCamp = result.optJSONObject("collectedCamp");
                String totalAmount = collectedCamp != null ? collectedCamp.optString("amount") : "";
                if (totalAmount != null && !totalAmount.isEmpty()) {
                    Log.other("黄金票🎫[" + source + "]#本次共得[" + totalAmount + "]份");
                    if (totalAmount.trim().matches("[0-9]+")) {
                        Log.addReward("黄金票份", Long.parseLong(totalAmount.trim()));
                    }
                }
            }
            return count;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return 0;
        }
    }

    private void doGoldTicketCollect(JSONObject home) {
        try {
            JSONObject assetInfo = getGoldTicketAssetInfo(home);
            JSONObject toBeCollectInfo = assetInfo != null ? assetInfo.optJSONObject("toBeCollectInfo") : null;
            int totalProfitValue = toBeCollectInfo != null ? toBeCollectInfo.optInt("totalProfitValue", 0) : 0;
            if (totalProfitValue <= 0) {
                Log.reportTask("黄金票收取", Log.Bucket.SKIPPED);
                return;
            }
            int collectCount = doGoldTicketIndexCollect("场景收取");
            if (collectCount > 0) {
                Log.reportTask("黄金票收取", true);
            } else if (goldCollectFailed) {
                Log.reportTask("黄金票收取", false);
            } else {
                Log.i("黄金票🎫[场景收取]暂无可领取奖励");
                Log.reportTask("黄金票收取", Log.Bucket.SKIPPED);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    private boolean isGoldTicketRewardReady(String status) {
        return "TO_RECEIVE".equals(status) || "WAIT_RECEIVE".equals(status)
                || "FINISHED".equals(status) || "COMPLETE".equals(status);
    }

    private boolean isGoldTicketSignupRequired(String status) {
        return "NONE_SIGNUP".equals(status) || "SIGNUP_EXPIRED".equals(status);
    }

    /**
     * 任务候选同步为黑名单选项。原先是写死 6 个 taskId 的白名单，活动一换任务就全部跳过；
     * 改为随每次列表请求刷新候选，准入交给状态与黑名单生命周期。
     */
    private void syncGoldTicketCandidates(JSONArray list) {
        try {
            GoldTicketTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> preset = MessageUtil.presetBlackList("AntMember", "GoldTicketTaskList");
            int count = 0;
            for (String title : preset) {
                if (GoldTicketTaskListMap.get(title) == null) {
                    GoldTicketTaskListMap.add(title, title);
                    count++;
                }
            }
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject task = list.optJSONObject(i);
                    if (task == null) {
                        continue;
                    }
                    String title = task.optString("title");
                    if (title.isEmpty() || GoldTicketTaskListMap.get(title) != null) {
                        continue;
                    }
                    GoldTicketTaskListMap.add(title, title);
                    count++;
                }
            }
            if (count > 0) {
                GoldTicketTaskListMap.save();
                AlipayGoldTicketTaskList.clear();
                Log.record("同步任务🉑黄金票任务列表[新增" + count + "]");
            }
            // 让预置项出现在配置页勾选列表里（注入进程写盘、配置页独立进程另读）
            MessageUtil.syncTaskBlackList("黄金票任务", "GoldTicketTaskList",
                    preset, new HashSet<>(), GoldTicketTaskList);
        } catch (Throwable t) {
            Log.err(TAG, "syncGoldTicketCandidates err:", t);
        }
    }

    private JSONArray extractGoldTicketHomeTodoTasks(JSONObject home) {
        // 首页响应在 result.upsertData.task 下，旧的 result.task 作兜底
        JSONObject task = home.optJSONObject("task");
        if (task == null) {
            JSONObject result = home.optJSONObject("result");
            if (result != null) {
                JSONObject upsertData = result.optJSONObject("upsertData");
                if (upsertData != null) {
                    task = upsertData.optJSONObject("task");
                }
                if (task == null) {
                    task = result.optJSONObject("task");
                }
            }
        }
        if (task == null) {
            return new JSONArray();
        }
        JSONObject tasks = task.optJSONObject("tasks");
        if (tasks == null) {
            return new JSONArray();
        }
        JSONArray todo = tasks.optJSONArray("todo");
        return todo != null ? todo : new JSONArray();
    }

    private JSONArray queryGoldTicketWelfareTodoTasks() {
        try {
            String welfareResponse = AntMemberRpcCall.queryWelfareHome();
            if (welfareResponse == null || welfareResponse.isEmpty()) {
                return null;
            }
            JSONObject welfareJson = new JSONObject(welfareResponse);
            if (!goldTicketOk(TAG, welfareJson)) {
                return null;
            }
            JSONObject result = welfareJson.optJSONObject("result");
            if (result == null) {
                return null;
            }
            JSONObject goldbillTasks = result.optJSONObject("goldbillTasks");
            if (goldbillTasks == null) {
                return new JSONArray();
            }
            JSONArray todo = goldbillTasks.optJSONArray("todo");
            return todo != null ? todo : new JSONArray();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    /**
     * 推送任务。返回 null 表示未完成，且响应体已放进 {@link #goldTicketPushLastResponse}
     * 供拉黑判定使用（拉黑逻辑读的是响应里的错误文案，丢了响应就无法计数）。
     */
    private JSONObject pushGoldTicketTask(String taskId) {
        goldTicketPushLastResponse = null;
        try {
            String response = AntMemberRpcCall.taskQueryPush(taskId);
            if (response == null || response.isEmpty()) {
                return null;
            }
            JSONObject result = new JSONObject(response);
            goldTicketPushLastResponse = result;
            if (!goldTicketOk(TAG, result)) {
                return null;
            }
            JSONObject r = result.optJSONObject("result");
            JSONObject pushResult = r != null ? r.optJSONObject("pushResult") : null;
            boolean done = pushResult != null ? pushResult.optBoolean("done", true) : true;
            return done ? result : null;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    /** 最近一次推送的响应体，仅用于拉黑判定 */
    private JSONObject goldTicketPushLastResponse;

    /**
     * 未完成项计数；列表自身可能含同名重复项，按任务名去重后再数。
     * 本轮已提交过的与黑名单内的都不计入：前者推送后不会立即置 RECEIVE_SUCCESS，
     * 后者是主动不做；两者若计入会永远残留、当日完成标记永不置位，导致每轮重扫重发。
     */
    private int countGoldTicketPendingAutoTasks(JSONArray todo, Set<String> handledTitles, Set<String> blackList) {
        if (todo == null || todo.length() == 0) {
            return 0;
        }
        Set<String> titles = new HashSet<>();
        for (int i = 0; i < todo.length(); i++) {
            JSONObject task = todo.optJSONObject(i);
            if (task == null) {
                continue;
            }
            if (!"RECEIVE_SUCCESS".equalsIgnoreCase(task.optString("taskProcessStatus"))) {
                String title = task.optString("title", task.optString("taskId"));
                if (handledTitles != null && handledTitles.contains(title)) {
                    continue;
                }
                if (blackList != null && blackList.contains(title)) {
                    continue;
                }
                titles.add(title);
            }
        }
        return titles.size();
    }

    /**
     * 处理黄金票任务列表（首页 / 福利中心共用）。
     * 准入按状态而不按 taskId：未完成就尝试报名+完成，失败交自动黑名单，
     * 由它按「连续 3 次命中」的周期决定何时停手。
     */
    private int processGoldTicketTasks(JSONArray todo, String source, Set<String> blackList) {
        return processGoldTicketTasks(todo, source, blackList, null);
    }

    private int processGoldTicketTasks(JSONArray todo, String source, Set<String> blackList, Set<String> handledTitles) {
        if (todo == null || todo.length() == 0) {
            Log.reportTask("黄金票" + source + "任务", Log.Bucket.SKIPPED);
            return 0;
        }
        syncGoldTicketCandidates(todo);
        int pending = 0;
        for (int i = 0; i < todo.length(); i++) {
            JSONObject task = todo.optJSONObject(i);
            if (task == null) {
                continue;
            }
            String taskId = task.optString("taskId");
            String title = task.optString("title", taskId);
            String status = task.optString("taskProcessStatus");
            if (taskId.isEmpty() || title.isEmpty()) {
                continue;
            }
            // 首页与福利中心同名任务同键，重叠列表不会数成两个
            String taskKey = "黄金票任务::" + title;
            if ("RECEIVE_SUCCESS".equalsIgnoreCase(status)) {
                Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                continue;
            }
            // 黑名单跳过静默：条目由用户在配置页维护，内容恒定，不打日志（计数里记跳过）
            if (blackList != null && blackList.contains(title)) {
                Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                continue;
            }
            // 两处列表重叠时只提交一次
            if (handledTitles != null && !handledTitles.add(title)) {
                continue;
            }
            String amount = task.optString("amount");
            if (isGoldTicketSignupRequired(status)) {
                String triggerRes = AntMemberRpcCall.goldBillTaskTrigger(taskId);
                JSONObject triggerJson = parseGoldTicket(triggerRes);
                if (!goldTicketOk(TAG, triggerJson)) {
                    markGoldTicketBlackList(source, title, triggerJson);
                    Log.reportTask(taskKey, false);
                    pending++;
                    continue;
                }
                Log.i("黄金票🎫[" + source + "任务报名成功]#" + title);
                TimeUtil.sleep(500);
            }
            // 推送响应只有 success，没有回执也没有金额：这里只能记「已提交」，
            // 是否真完成交给随后的复查（复查未完成即进黑名单）
            if (pushGoldTicketTask(taskId) != null) {
                Log.other("黄金票🎫[" + source + "任务已提交]#" + title
                        + (amount.isEmpty() ? "" : "#可得[" + amount + "份]"));
                // 推送只有 success、没有回执：记待处理不假报完成，「可得」份数也不计收益
                Log.reportTask(taskKey, Log.Bucket.PENDING);
            } else {
                markGoldTicketBlackList(source, title, goldTicketPushLastResponse);
                Log.reportTask(taskKey, false);
                pending++;
            }
        }
        return pending;
    }

    /**
     * 任务未完成时交自动黑名单计数。响应体为空（连报文都没拿到）时无法判定原因，
     * 只记日志不计数，避免网络抖动被当成"任务不可做"而误拉黑。
     */
    private void markGoldTicketBlackList(String source, String title, JSONObject jo) {
        Log.record("黄金票📋[" + source + "任务未完成]#" + title);
        if (jo == null) {
            return;
        }
        MessageUtil.checkResultCodeAndMarkTaskBlackList("GoldTicketTaskList", title, jo);
    }

    /** requestString 在请求体非法/宿主解析失败时返回 null，统一兜底 */
    private JSONObject parseGoldTicket(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            Log.err(TAG, "黄金票响应解析失败:" + StringUtil.truncate(raw, 200), t);
            return null;
        }
    }

    private boolean handleGoldTicketHomeTasks(JSONObject home, Set<String> handledTitles) {
        try {
            JSONArray todo = extractGoldTicketHomeTodoTasks(home);
            processGoldTicketTasks(todo, "首页", GoldTicketTaskList.getValue(), handledTitles);
            JSONObject refreshed = queryGoldTicketHome();
            if (refreshed == null) {
                Log.other("黄金票🎫[首页任务复查失败]暂不写入今日完成");
                Log.reportTask("黄金票首页任务复查", false);
                return false;
            }
            int pending = countGoldTicketPendingAutoTasks(extractGoldTicketHomeTodoTasks(refreshed), handledTitles, GoldTicketTaskList.getValue());
            if (pending > 0) {
                Log.i("黄金票🎫[首页任务]#保留" + pending + "项待重试");
            }
            return pending == 0;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    /**
     * 福利中心与首页的任务列表有重叠（同一条任务两处都在列），
     * 上一路已提交过的不再重复提交一遍，否则同一条会被打两次且多挨一次风控。
     */
    private boolean handleGoldTicketWelfareTasks(Set<String> handledTitles) {
        try {
            JSONArray todo = queryGoldTicketWelfareTodoTasks();
            if (todo == null) {
                Log.error("黄金票🎫[福利中心任务查询失败]");
                Log.reportTask("黄金票福利中心任务查询", false);
                return false;
            }
            processGoldTicketTasks(todo, "福利中心", GoldTicketTaskList.getValue(), handledTitles);
            JSONArray refreshed = queryGoldTicketWelfareTodoTasks();
            if (refreshed == null) {
                Log.other("黄金票🎫[福利中心任务复查失败]暂不写入今日完成");
                Log.reportTask("黄金票福利中心任务复查", false);
                return false;
            }
            int pendingRetry = countGoldTicketPendingAutoTasks(refreshed, handledTitles, GoldTicketTaskList.getValue());
            if (pendingRetry > 0) {
                Log.i("黄金票🎫[福利中心任务]#保留" + pendingRetry + "项待重试");
            }
            return pendingRetry == 0;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private void doGoldTicketConsume() {
        boolean consumeDone = false;
        try {
            Log.i("黄金票🎫[准备检查余额及提取]");
            String queryRes = AntMemberRpcCall.queryConsumeHome();
            if (queryRes == null || queryRes.isEmpty()) {
                Log.reportTask("黄金票提取查询", false);
                return;
            }
            JSONObject queryJson = new JSONObject(queryRes);
            if (!goldTicketOk(TAG, queryJson)) {
                Log.reportTask("黄金票提取查询", false);
                return;
            }
            JSONObject result = queryJson.optJSONObject("result");
            if (result == null) {
                Log.reportTask("黄金票提取查询", false);
                return;
            }
            JSONObject assetInfo = result.optJSONObject("assetInfo");
            if (assetInfo == null) {
                Log.reportTask("黄金票提取查询", false);
                return;
            }
            int availableAmount = assetInfo.optInt("availableAmount", 0);
            int minExchangeAmount = assetInfo.optInt("minExchangeAmount", 100);
            int exchangeAmountUnit = assetInfo.optInt("exchangeAmountUnit", minExchangeAmount);
            if (exchangeAmountUnit < 1) {
                exchangeAmountUnit = 1;
            }
            int extractAmount = (availableAmount / exchangeAmountUnit) * exchangeAmountUnit;
            if (extractAmount < minExchangeAmount) {
                Log.other("黄金票🎫[余额不足]#当前[" + availableAmount + "]最低需[" + minExchangeAmount + "]");
                Log.reportTask("黄金票提取", Log.Bucket.SKIPPED);
                consumeDone = true;
                return;
            }
            String productId = "";
            JSONObject product = result.optJSONObject("product");
            if (product != null) {
                productId = product.optString("productId");
            } else if (result.has("productList")) {
                JSONArray productList = result.optJSONArray("productList");
                if (productList != null && productList.length() > 0) {
                    productId = productList.optJSONObject(0).optString("productId");
                }
            } else if (assetInfo.has("mainExchangePrizeList")) {
                JSONArray list = assetInfo.optJSONArray("mainExchangePrizeList");
                if (list != null && list.length() > 0) {
                    productId = list.optJSONObject(0).optString("bizNo");
                }
            } else if (assetInfo.has("footerExchangePrizeList")) {
                JSONArray list = assetInfo.optJSONArray("footerExchangePrizeList");
                if (list != null && list.length() > 0) {
                    productId = list.optJSONObject(0).optString("bizNo");
                }
            } else {
                JSONObject backupPrize = assetInfo.optJSONObject("backupPrize");
                if (backupPrize != null && "GOLD".equalsIgnoreCase(backupPrize.optString("prizeType"))) {
                    productId = backupPrize.optString("bizNo");
                }
            }
            if (productId == null || productId.isEmpty()) {
                Log.error("黄金票🎫[提取异常]未找到有效的基金ID");
                Log.reportTask("黄金票提取", false);
                return;
            }
            int bonusAmount = 0;
            JSONObject bonusInfo = result.optJSONObject("bonusInfo");
            if (bonusInfo != null) {
                bonusAmount = bonusInfo.optInt("bonusAmount", 0);
            }
            String exchangeMoney = null;
            JSONObject calcInfo = result.optJSONObject("calcInfo");
            if (calcInfo != null) {
                exchangeMoney = calcInfo.optString("exchangeMoney");
            }
            if (exchangeMoney == null || exchangeMoney.isEmpty()) {
                exchangeMoney = String.format("%.2f", (double) extractAmount / 1000.0);
            }
            Log.i("黄金票🎫[开始提取]#计划[" + extractAmount + "份]预计[" + exchangeMoney
                    + "元]持有[" + availableAmount + "]");
            String submitRes = AntMemberRpcCall.submitConsume(extractAmount, productId, bonusAmount);
            if (submitRes == null || submitRes.isEmpty()) {
                Log.error("黄金票🎫[提取失败]接口无返回");
                Log.reportTask("黄金票提取", false);
                return;
            }
            JSONObject submitJson = new JSONObject(submitRes);
            if (!goldTicketOk(TAG, submitJson)) {
                String desc = submitJson.optString("resultDesc", submitJson.optString("memo"));
                if (desc != null && !desc.isEmpty()) {
                    Log.error("黄金票🎫[提取失败]" + desc);
                }
                Log.reportTask("黄金票提取", false);
                return;
            }
            JSONObject submitResult = submitJson.optJSONObject("result");
            String writeOffNo = submitResult != null ? submitResult.optString("writeOffNo") : "";
            String successTitle = submitResult != null ? submitResult.optString("successTitle") : "";
            if ((writeOffNo != null && !writeOffNo.isEmpty())
                    || (successTitle != null && successTitle.contains("成功"))) {
                Log.other("黄金票🎫[提取成功]#" + exchangeMoney + "元#" + extractAmount + "份");
                Log.reportTask("黄金票提取", true);
                // 份数是核销成功后确认花出去的；元数来自提取前测算（calcInfo 或本地估算），
                // 提交回包没确认金额，不计现金收益
                Log.addSpending("黄金票份", extractAmount);
                consumeDone = true;
            } else {
                Log.error("黄金票🎫[提取失败]未返回核销码");
                Log.reportTask("黄金票提取", false);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        } finally {
            if (consumeDone) {
                Status.flagToday("goldTicket::consume");
            }
        }
    }
    
    /**
     * 收取黄金票
     */
    private void goldBillCollect(String signInfo) {
        try {
            String str = AntMemberRpcCall.goldBillCollect(signInfo);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".goldBillCollect.goldBillCollect", jsonObject.optString("resultDesc"));
                return;
            }
            JSONObject object = jsonObject.getJSONObject("result");
            JSONArray jsonArray = object.getJSONArray("collectedList");
            int length = jsonArray.length();
            if (length == 0) {
                return;
            }
            for (int i = 0; i < length; i++) {
                Log.other("黄金票🎫[" + jsonArray.getString(i) + "]");
            }
            Log.other("黄金票🏦本次总共获得[" + JsonUtil.getValueByPath(object, "collectedCamp.amount") + "]");
        }
        catch (Throwable th) {
            Log.err(TAG, "signIn err:", th);
        }
    }
    //游戏中心任务
    
    /**
     * 批量领取玩乐豆
     */
    public static void batchReceivePointBall() {
        try {
            JSONObject jsonObject = new JSONObject(AntMemberRpcCall.batchReceivePointBall());
            if (MessageUtil.checkSuccess(TAG, jsonObject)) {
                JSONObject dataObj = jsonObject.getJSONObject("data");
                String totalAmount = dataObj.getString("totalAmount");
                Log.other("游戏中心🎮批量领取#获得[" + totalAmount + "玩乐豆]");
                Log.reportTask("玩乐豆小球", true);
                try { Log.addReward("玩乐豆", Long.parseLong(totalAmount.trim())); } catch (Throwable ignored) { }
            } else {
                Log.reportTask("玩乐豆小球", false);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "batchReceivePointBall err:", t);
        }
    }
    
    /**
     * 每日签到
     *
     * @return 签到是否成功
     */
    public static boolean dailySignIn() {
        try {
            JSONObject jsonObject = new JSONObject(AntMemberRpcCall.continueSignIn());
            if (MessageUtil.checkSuccess(TAG, jsonObject)) {
                JSONObject toastModule = jsonObject.getJSONObject("data").getJSONObject("autoSignInToastModule");
                String desc = toastModule.getString("desc");
                String beanNum = desc.substring(desc.indexOf("玩乐豆+") + 4);
                Log.other("游戏中心🎮每日签到#获得[" + beanNum + "玩乐豆]");
                // desc 是文案，数字后面可能还跟字：只取开头连续数字
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^[0-9]+").matcher(beanNum.trim());
                if (m.find()) {
                    Log.addReward("玩乐豆", Long.parseLong(m.group()));
                }
                return true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "continueSignIn err:", t);
        }
        return false;
    }
    
    /**
     * 处理单个任务
     *
     * @param taskObj 任务JSON对象
     */
    public void processTask(JSONObject taskObj) {
        try {
            String actionType = taskObj.optString("actionType");
            String taskId = taskObj.getString("taskId");
            String subTitle = taskObj.getString("subTitle");
            String taskStatus = taskObj.getString("taskStatus");
            int prizeAmount = taskObj.optInt("prizeAmount", 0);

            //黑名单任务跳过（键与 TaskAttemptPolicy 一致）
            if (AntMemberTaskList.getValue().contains(subTitle)) {
                Log.reportTask("member::game::" + taskId, Log.Bucket.SKIPPED);
                return;
            }
            // 底线：交易/支付类任务一律不申报、一次即永久拉黑（不进"满 N 天解禁重试"生命周期）。
            // 本调用点的 TaskAttemptPolicy.Site 未带 bizKey/listField，handle 顶部那条通用判定到不了这里，
            // 故在此显式拦；bizKey 取值与 attemptDoTask 伪申报时一致。
            String txBizKey = taskObj.optString("bizKey", "").trim();
            if (txBizKey.isEmpty()) {
                txBizKey = taskId;
            }
            if (TaskAlternative.isTransactionTask(txBizKey)) {
                MessageUtil.MarkTaskBlackListPermanent("AntMember", "AntMemberTaskList", "会员任务", subTitle);
                Log.other("游戏中心⏭️交易/履约类[" + subTitle + "]#不申报，已永久拉黑");
                Log.reportTask("member::game::" + taskId, Log.Bucket.SKIPPED);
                return;
            }
            // 任务未完成且需要报名（needSignUp 可能缺字段，用 optBoolean 避免整条任务被异常打断）
            if ("NOT_DONE".equals(taskStatus) && taskObj.optBoolean("needSignUp", false)) {
                JSONObject jsonObject = new JSONObject(AntMemberRpcCall.doTaskSignup(taskId));
                if (!MessageUtil.checkSuccess(TAG, jsonObject)) {
                    //检查并标记黑名单任务
                    MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", subTitle, jsonObject);
                    Log.reportTask("member::game::" + taskId, false);
                    return;
                }
            }

            // 各类任务都尝试一次；做不了的当天只试一次（见 TaskAttemptPolicy）
            // 完成与否一律以任务列表为准（探针 probeMemberStatus 复核），响应不可信；
            // 兜底后的核对交给本模块的 verifyPendingTasks，故 listField 传 null（黑名单由 verify 管）
            TaskAttemptPolicy.handle("member::game::" + taskId, subTitle, null,
                    () -> attemptDoTask(taskObj, taskId, subTitle, actionType, prizeAmount), Log::other,
                    new TaskAttemptPolicy.Site(null, "游戏中心", null, taskObj.optString("sceneCode", "").trim(),
                            (k) -> probeMemberStatus(taskId))
                            // 场景码取任务自带（会员各入口不同），不能用庄园的
                            .withScene(taskObj.optString("sceneCode", "").trim()));
        }
        catch (Throwable t) {
            Log.err(TAG, "doTask err:", t);
        }
    }

    /**
     * 厂商上报前置（2026-12-22 接入）：任务对象带 jumpUrl 类字段且其中 appId 在厂商表里，
     * 先走共享上报器，成功交探针复核。appId 来源未证实：现有代码只读过
     * actionType/taskId/subTitle/taskStatus/prizeAmount/bizKey/sceneCode/needSignUp，
     * 抓包样本里 modular 列表为空、无任务对象实样。故只认「字段真有值 + supports 命中」
     * 才上报，抠不到/无通道/上报失败一律回落原 doTask+伪申报，不拉黑。
     */
    private boolean tryVendorReport(JSONObject taskObj, String subTitle) {
        try {
            String[] urlKeys = {"jumpUrl", "taskJumpUrl", "targetUrl", "link", "url"};
            for (String key : urlKeys) {
                String url = taskObj.optString(key, "").trim();
                if (url.isEmpty()) {
                    continue;
                }
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("appId=(\\d+)").matcher(url);
                if (!m.find() || !MiniGameReporter.supports(m.group(1))) {
                    continue;
                }
                MiniGameReporter.Result r = MiniGameReporter.reportMiniGameByJumpUrl(url, subTitle, null);
                Log.other("游戏中心🎮厂商上报[" + subTitle + "]#"
                        + (r.ok ? "已上报 " + r.done + "/" + r.need : "未完成（" + r.reason + "），回落原流程"));
                return r.ok;
            }
            String appId = taskObj.optString("appId", "").trim();
            if (appId.isEmpty()) {
                appId = taskObj.optString("gameId", "").trim();
            }
            if (!appId.isEmpty() && appId.matches("\\d+") && MiniGameReporter.supports(appId)) {
                MiniGameReporter.Result r = MiniGameReporter.reportMiniGame(appId, subTitle, subTitle);
                Log.other("游戏中心🎮厂商上报[" + subTitle + "]#"
                        + (r.ok ? "已上报 " + r.done + "/" + r.need : "未完成（" + r.reason + "），回落原流程"));
                return r.ok;
            }
        } catch (Throwable t) {
            Log.err(TAG, "tryVendorReport err:", t);
        }
        return false;
    }

    /** 游戏中心任务上报：先试厂商上报（见 tryVendorReport），再 doTaskSend；doTaskSend 常被 400000040 拒绝，改用兜底方案；做不了的不写任务黑名单 */
    private Outcome attemptDoTask(JSONObject taskObj, String taskId, String subTitle, String actionType, int prizeAmount) {
        try {
            if (tryVendorReport(taskObj, subTitle)) {
                return Outcome.DONE;
            }
            JSONObject doTaskjo = new JSONObject(AntMemberRpcCall.doTaskSend(taskId));
            if (MessageUtil.checkSuccess(TAG, doTaskjo)) {
                Log.other("游戏中心🎮完成任务[" + subTitle + "]#待领[" + prizeAmount + "玩乐豆]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(doTaskjo) || MessageUtil.isServerBusy(doTaskjo)) {
                return Outcome.RETRY;
            }
            // 另一种实现方案（见 TaskAlternative）；version 传本模块原值。
            // bizKey 优先取任务自带的：游戏中心任务流的 bizKey/gameId 与 v3 的 taskId 不是一回事
            String sceneCode = taskObj.optString("sceneCode", "").trim();
            // 本模块自行伪申报并登记同轮核对（verifyPendingTasks），故返回 FORGED 而不是交给通用类
            if (TaskAlternative.hit(doTaskjo, sceneCode)) {
                String bizKey = taskObj.optString("bizKey", "").trim();
                if (bizKey.isEmpty()) {
                    bizKey = taskId;
                }
                // 场景码也用任务自带的（原先走兜底默认的庄园，属跨模组冒用）
                TaskAlternative.trigger(pendingVerifyTasks, taskId, subTitle, bizKey, sceneCode,
                        AntMemberRpcCall.DO_FARM_TASK_VERSION, sceneCode, "游戏中心", msg -> Log.other(msg));
                return Outcome.FORGED;
            }
            Log.other("游戏中心⚠️未完成[" + subTitle + "]");
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", subTitle, doTaskjo);
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "doTaskSend err:", t);
        }
        return Outcome.RETRY;
    }

    /**
     * 核对「已触发但响应不可信」的游戏中心任务：重拉任务列表，仍为 NOT_DONE 的才计入自动拉黑。
     * <p>状态由服务端异步推进，只有列表里的 {@code taskStatus} 才是最终判据。
     */
    private void verifyPendingTasks() {
        TaskAlternative.verify(pendingVerifyTasks, VERIFY_CFG, () -> {
            Set<String> notDone = new LinkedHashSet<>();
            collectNotDoneIds(AntMemberRpcCall.queryModularTaskList(), notDone);
            return notDone;
        });
    }

    /** 列表状态探针：重拉游戏中心任务列表，按 taskId 匹配；仅 NOT_DONE 视为未完成（消失即已完成）。 */
    private static TaskAttemptPolicy.ProbeResult probeMemberStatus(String taskId) {
        // 结构为 data.taskModuleList[].taskList[]；用模块数组作"列表"，statusOf 里再向下找任务
        return TaskAttemptPolicy.probeByNestedList(TAG, AntMemberRpcCall::queryModularTaskList,
                jo -> true,
                jo -> {
                    JSONObject data = jo.optJSONObject("data");
                    return data == null ? null : data.optJSONArray("taskModuleList");
                },
                module -> {
                    JSONArray tasks = module.optJSONArray("taskList");
                    if (tasks == null) {
                        return null;
                    }
                    for (int j = 0; j < tasks.length(); j++) {
                        JSONObject task = tasks.optJSONObject(j);
                        if (task == null || !taskId.equals(task.optString("taskId", "").trim())) {
                            continue;
                        }
                        String status = task.optString("taskStatus", "").trim();
                        // 状态词与通用映射不同，这里显式给出
                        if ("NOT_DONE".equals(status)) {
                            return "TODO";
                        }
                        if ("RECEIVED".equals(status)) {
                            return "RECEIVED";
                        }
                        return "FINISHED";
                    }
                    return null;
                });
    }

    /**
     * 从 v3 任务列表响应里收集 {@code taskStatus=NOT_DONE} 的 taskId
     * （{@code data.taskModuleList[].taskList[]}）。
     */
    private static void collectNotDoneIds(String response, Set<String> out) {
        try {
            JSONObject data = new JSONObject(response).optJSONObject("data");
            if (data == null) {
                return;
            }
            JSONArray modules = data.optJSONArray("taskModuleList");
            if (modules != null) {
                for (int i = 0; i < modules.length(); i++) {
                    JSONObject module = modules.optJSONObject(i);
                    collectNotDoneFromArray(module == null ? null : module.optJSONArray("taskList"), out);
                }
            }

        } catch (Throwable t) {
            Log.err(TAG, "collectNotDoneIds err:", t);
        }
    }


    private static void collectNotDoneFromArray(JSONArray tasks, Set<String> out) {
        if (tasks == null) {
            return;
        }
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            if (task == null || !"NOT_DONE".equals(task.optString("taskStatus", "").trim())) {
                continue;
            }
            String taskId = task.optString("taskId", "").trim();
            if (!taskId.isEmpty()) {
                out.add(taskId);
            }
        }
    }
    
    /**
     * 查询并处理任务列表
     */
    public void queryAndProcessTaskList() {
        try {
            JSONObject jsonObject = new JSONObject(AntMemberRpcCall.queryModularTaskList());
            if (!MessageUtil.checkSuccess(TAG, jsonObject) || !jsonObject.has("data")) {
                Log.reportTask("游戏中心任务查询", false);
                return;
            }
            JSONArray taskModuleList = jsonObject.getJSONObject("data").getJSONArray("taskModuleList");
            int taskCount = 0;
            for (int i = 0; i < taskModuleList.length(); i++) {
                JSONObject moduleObj = taskModuleList.getJSONObject(i);
                JSONArray taskList = moduleObj.getJSONArray("taskList");
                for (int j = 0; j < taskList.length(); j++) {
                    taskCount++;
                    processTask(taskList.getJSONObject(j));
                }
            }
            if (taskCount == 0) {
                Log.reportTask("游戏中心任务", Log.Bucket.SKIPPED);
            }
            // 核对本轮 doFarmTask 的结果（响应不可信，以任务列表为准）
            verifyPendingTasks();
        }
        catch (Throwable t) {
            Log.err(TAG, "queryModularTaskList err:", t);
        }
    }
    
    /**
     * 游戏中心（会员场景）宝箱批量领奖完整链（XR qb [413]）：
     * 首页查询 → 完成浏览任务 → 算剩余 → 试玩消耗 → 循环领取（无弹窗或副标题不含“可继续开奖”即停，
     * 通过则每轮末 sleep 2000ms 再下一轮）。
     */
    public void gameCenterTaskPrize(String sceneId) {
        try {
            String homeBody = AntMemberRpcCall.gameCenterHomePageBody(sceneId);
            JSONObject homeJo = new JSONObject(AntMemberRpcCall.gameCenterHomePage(sceneId));
            if (!MessageUtil.checkSuccess(TAG, homeJo)) {
                Log.record("游戏中心首页异常：" + homeJo);
                Log.reportTask("游戏中心宝箱查询", false);
                return;
            }
            JSONObject homeData = homeJo.optJSONObject("data");
            JSONObject taskModule = homeData == null ? null : homeData.optJSONObject("taskModule");
            if (taskModule == null) {
                Log.reportTask("游戏中心宝箱查询", false);
                return;
            }
            AntMemberRpcCall.completeBrowseTask(taskModule.optJSONObject("browseTaskVO"), sceneId);
            boolean reachLimit = taskModule.optBoolean("reachTaskCertLimit", false);
            if (reachLimit) {
                Log.record("游戏中心宝箱已达今日上限（"
                        + taskModule.optString("taskProgressDesc", GAME_CENTER_CERT_LIMIT + "/天") + "）");
            }
            int remaining = reachLimit ? 0
                    : taskModule.optInt("dailyTaskCertCntUpperLimit", 0) - taskModule.optInt("dailyTaskCertCnt", 0);
            int limit = taskModule.optInt("needReceiveTaskCertCnt", 0) * 2;
            if (remaining > 0) {
                // 试玩没推进多半是推荐游戏今日都玩过了，记跳过不记失败
                boolean played = gameCenterTrialPlay(remaining, sceneId);
                Log.reportTask("游戏中心试玩", played ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED);
                if (played) {
                    limit = GAME_CENTER_CERT_LIMIT;
                }
            }
            int opened = 0;
            for (int i = 0; i < limit; i++) {
                JSONObject receiveJo = new JSONObject(AntMemberRpcCall.batchReceiveTaskPrize(homeBody));
                JSONObject receiveData = receiveJo.optJSONObject("data");
                JSONObject prizePopup = receiveData == null ? null : receiveData.optJSONObject("prizePopup");
                if (prizePopup == null) {
                    break;
                }
                JSONArray prizeItems = prizePopup.optJSONArray("prizeItems");
                StringBuilder amounts = new StringBuilder();
                if (prizeItems != null) {
                    for (int j = 0; j < prizeItems.length(); j++) {
                        JSONObject prizeItem = prizeItems.optJSONObject(j);
                        if (amounts.length() > 0) {
                            amounts.append("+");
                        }
                        amounts.append(prizeItem == null ? "" : prizeItem.optString("prizeAmount", ""));
                    }
                }
                // prizeAmount 只有数字、没给币种字段：只记开箱成功，不猜是哪种豆
                Log.other("游戏中心游戏宝箱+" + amounts);
                opened++;
                if (!prizePopup.optString("subTitle", "").contains("可继续开奖")) {
                    break;
                }
                Thread.sleep(2000);
            }
            // 开过算成功（次数与金额在逐箱日志里）；一箱没开是达上限或无待领证书
            Log.reportTask("游戏中心宝箱", opened > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED);
        }
        catch (Throwable t) {
            Log.err(TAG, "gameCenterTaskPrize err:", t);
        }
    }

    /**
     * 推荐游戏试玩消耗（XR tb [415] 的对等物）：逐个推荐游戏调组件任务总查，扣减剩余证书数；
     * 只要本轮有任一游戏成功，最终返回 true。重试次数缺省 3。
     */
    private boolean gameCenterTrialPlay(int remaining, String sceneId) {
        return gameCenterTrialPlay(remaining, sceneId, 3);
    }

    private boolean gameCenterTrialPlay(int remaining, String sceneId, int retries) {
        try {
            JSONArray gameList = AntMemberRpcCall.queryRecommendGames(sceneId);
            boolean success = false;
            for (int i = 0; i < gameList.length() && remaining > 0; i++) {
                JSONObject game = gameList.optJSONObject(i);
                if (game == null) {
                    continue;
                }
                int d = MiniGameReporter.queryGameComponentTask(game.optString("jumpUrl", ""), false, null);
                if (d <= 0) {
                    continue;
                }
                success = true;
                remaining -= d;
            }
            if (remaining > 0 && retries > 0 && success) {
                boolean r = gameCenterTrialPlay(remaining, sceneId, retries - 1);
                return r ? r : success;
            }
            return success;
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    
    /**
     * 查询玩乐豆小球列表，有则领取
     */
    public static void queryPointBallList() {
        try {
            String response = ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.queryPointBallList", "[{}]");
            JSONObject jsonObject = new JSONObject(response);
            if (!MessageUtil.checkSuccess(TAG, jsonObject)) {
                Log.reportTask("玩乐豆小球查询", false);
                return;
            }
            JSONArray pointBallList = jsonObject.optJSONObject("data") == null
                    ? null : jsonObject.getJSONObject("data").optJSONArray("pointBallList");
            if (pointBallList != null && pointBallList.length() > 0) {
                batchReceivePointBall();
            } else {
                Log.reportTask("玩乐豆小球", Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryPointBallList err:", t);
        }
    }
    
    /**
     * 检查并执行签到
     */
    public static void checkAndDoSignIn() {
        if (Status.hasFlagToday("gameCenterSignIn")) {
            Log.reportTask("游戏中心签到", Log.Bucket.SKIPPED);
            return;
        }

        try {
            String str = AntMemberRpcCall.queryPointBallList();
            if (str == null || str.isEmpty()) {
                Log.reportTask("游戏中心签到查询", false);
                return;
            }
            JSONObject jsonObject = new JSONObject(str);
            // 风控/异常时响应可能无 data 字段，用 optJSONObject 避免 JSONException
            if (!MessageUtil.checkSuccess(TAG, jsonObject)) {
                Log.reportTask("游戏中心签到查询", false);
                return;
            }
            JSONObject dataObj = jsonObject.optJSONObject("data");
            JSONObject signInModule = dataObj == null ? null : dataObj.optJSONObject("signInBallModule");
            if (signInModule == null || signInModule.optBoolean("signInStatus")) {
                // 没有签到入口，或服务端说今日已签
                Log.reportTask("游戏中心签到", Log.Bucket.SKIPPED);
                return;
            }
            boolean ok = dailySignIn();
            Log.reportTask("游戏中心签到", ok);
            if (ok) {
                Status.flagToday("gameCenterSignIn");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "querySignInBall err:", t);
        }
    }
    
    /*
    private void enableGameCenter() {
        try {
            try {
                String str = AntMemberRpcCall.querySignInBall();
                JSONObject jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    Log.i(TAG + ".signIn.querySignInBall", jsonObject.optString("resultDesc"));
                    return;
                }
                str = JsonUtil.getValueByPath(jsonObject, "data.signInBallModule.signInStatus");
                if (String.valueOf(true).equals(str)) {
                    return;
                }
                str = AntMemberRpcCall.continueSignIn();
                TimeUtil.sleep(300);
                jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    Log.i(TAG + ".signIn.continueSignIn", jsonObject.optString("resultDesc"));
                    return;
                }
                Log.other("游戏中心🎮签到成功");
            }
            catch (Throwable th) {
                Log.err(TAG, "signIn err:", th);
            }
            try {
                String str = AntMemberRpcCall.queryPointBallList();
                JSONObject jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    Log.i(TAG + ".batchReceive.queryPointBallList", jsonObject.optString("resultDesc"));
                    return;
                }
                JSONArray jsonArray = (JSONArray) JsonUtil.getValueByPathObject(jsonObject, "data.pointBallList");
                if (jsonArray == null || jsonArray.length() == 0) {
                    return;
                }
                str = AntMemberRpcCall.batchReceivePointBall();
                TimeUtil.sleep(300);
                jsonObject = new JSONObject(str);
                if (jsonObject.optBoolean("success")) {
                    Log.other("游戏中心🎮全部领取成功[" + JsonUtil.getValueByPath(jsonObject, "data.totalAmount") + "]乐豆");
                }
                else {
                    Log.i(TAG + ".batchReceive.batchReceivePointBall", jsonObject.optString("resultDesc"));
                }
            }
            catch (Throwable th) {
                Log.err(TAG, "batchReceive err:", th);
            }
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }
    */
    /**
     * 天天猜大盘涨跌（XR AntMember.js [0] 原样移植，2026-12-11）。
     * strategy: 1=跟随多数 2=反向 3=随机。档位选能负担的最大档（XR C 函数）。
     * 每天只跑一次：已参与/投注完成/无可用积分都记当天标记（XR TaskRecord.save 同义）。
     */
    private void stockMarketGuess(int strategy) {
        try {
            JSONObject result = new JSONObject(AntMemberRpcCall.queryLotteryInfos()).optJSONObject("result");
            JSONObject lotteryData = result == null ? null : result.optJSONObject("lotteryData");
            if (result == null || !result.optBoolean("success") || lotteryData == null) {
                Log.reportTask("股市竞猜查询", false);
                return;
            }
            if (lotteryData.optBoolean("dailyPersonalAttendance")) {
                Status.flagToday("MemberTask::stockMarketGuess");
                Log.other("今日已参与天天猜大盘涨跌");
                Log.reportTask("股市竞猜", Log.Bucket.SKIPPED);
                return;
            }
            double bullish = lotteryData.optDouble("dailyBullishRatio", 0);
            double bearish = lotteryData.optDouble("dailyBearishRatio", 0);
            String majority = bullish >= bearish ? "UP" : "DOWN";
            String direction;
            if (strategy == 2) {
                direction = "UP".equals(majority) ? "DOWN" : "UP";
            } else if (strategy == 3) {
                direction = Math.random() > 0.5 ? "UP" : "DOWN";
            } else {
                direction = majority;
            }
            JSONObject bettingResult = new JSONObject(AntMemberRpcCall.queryBettingInfo(direction)).optJSONObject("result");
            JSONObject bettingInfo = bettingResult == null ? null : bettingResult.optJSONObject("bettingInfo");
            if (bettingResult == null || !bettingResult.optBoolean("success") || bettingInfo == null) {
                Log.reportTask("股市竞猜查询", false);
                return;
            }
            String points = pickBettingPoints(bettingInfo.optJSONArray("sortPoints"),
                    lotteryData.opt("myMemberPoint"), bettingInfo.optJSONObject("estimateAwardInfo"));
            if (points.isEmpty()) {
                Log.other("天天猜大盘涨跌无可用投注积分");
                Log.reportTask("股市竞猜", Log.Bucket.SKIPPED);
            } else {
                JSONObject betResult = new JSONObject(AntMemberRpcCall.doBetting(direction, points)).optJSONObject("result");
                if (betResult != null && betResult.optBoolean("success")) {
                    String award = "";
                    JSONObject nonProps = null;
                    JSONObject estimate = bettingInfo.optJSONObject("estimateAwardInfo");
                    if (estimate != null) {
                        nonProps = estimate.optJSONObject("NON_PROPS");
                    }
                    if (nonProps != null && nonProps.optJSONObject(points) != null) {
                        award = nonProps.optJSONObject(points).optString("award", "");
                    }
                    Log.other("天天猜大盘涨跌[" + ("UP".equals(direction) ? "涨" : "跌") + "]投注" + points + "积分，"
                            + (award.isEmpty() ? "" : "预计可得" + award + "积分，")
                            + "涨" + trimRatio(bullish) + "% 跌" + trimRatio(bearish) + "%");
                    String noticeText = betResult.optString("noticeText", "");
                    if (!noticeText.isEmpty()) {
                        Log.other(noticeText);
                    }
                    Log.reportTask("股市竞猜", true);
                    // 投出去的积分记花费；「预计可得」要等开盘结算，未确认不计收益
                    try { Log.addSpending("积分", Long.parseLong(points.trim())); } catch (Throwable ignored) { }
                } else {
                    Log.reportTask("股市竞猜", false);
                }
            }
            Status.flagToday("MemberTask::stockMarketGuess");
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /** XR C 函数原样：档位（缺省 20/50/100/200）过滤有效值、能负担、未超限，取最大。 */
    private static String pickBettingPoints(JSONArray sortPoints, Object myMemberPoint, JSONObject estimateAwardInfo) {
        java.util.List<Integer> tiers = new java.util.ArrayList<>();
        if (sortPoints == null) {
            tiers.addAll(java.util.Arrays.asList(20, 50, 100, 200));
        } else {
            for (int i = 0; i < sortPoints.length(); i++) {
                try {
                    tiers.add(Integer.parseInt(sortPoints.optString(i, ""), 10));
                } catch (NumberFormatException ignored) {
                    // XR parseInt 得 NaN 后被有效值过滤掉
                }
            }
        }
        double myPoint = Double.NaN;
        if (myMemberPoint instanceof Number) {
            myPoint = ((Number) myMemberPoint).doubleValue();
        } else if (myMemberPoint != null) {
            try {
                myPoint = Double.parseDouble(String.valueOf(myMemberPoint));
            } catch (NumberFormatException ignored) { /* 预期失败，不影响主流程 */ }
        }
        Integer best = null;
        for (Integer tier : tiers) {
            if (tier <= 0) {
                continue;
            }
            if (!Double.isNaN(myPoint) && tier > myPoint) {
                continue;
            }
            JSONObject nonProps = estimateAwardInfo == null ? null : estimateAwardInfo.optJSONObject("NON_PROPS");
            JSONObject tierInfo = nonProps == null ? null : nonProps.optJSONObject(String.valueOf(tier));
            if (tierInfo != null && tierInfo.optBoolean("aboveLimit")) {
                continue;
            }
            if (best == null || tier > best) {
                best = tier;
            }
        }
        return best == null ? "" : String.valueOf(best);
    }

    private static String trimRatio(double ratio) {
        if (ratio == Math.floor(ratio)) {
            return String.valueOf((long) ratio);
        }
        return String.valueOf(ratio);
    }
}
