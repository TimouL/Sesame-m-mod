package io.github.aw1y2z.sesame.model.task.antStall;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ExecUnit;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntStallTaskList;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.task.antFarm.AntFarm.TaskStatus;
import io.github.aw1y2z.sesame.model.task.readingDada.ReadingDada;
import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.AntStallTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * @author Constanline
 * @since 2023/08/22
 */
public class AntStall extends ModelTask {
    private static final String TAG = AntStall.class.getSimpleName();

    /** 异常定论：轮次被打断记中断，其余出一条带面包屑的失败最终行（堆栈由 Log.err 进异常）。 */
    private static void reportException(String key, Throwable t) {
        reportException(key, key, t);
    }

    private static void reportException(String key, String display, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            StallLog.task(key, display, Log.Bucket.FAILED,
                    "异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
    }

    /** 内部任务失败定论：专项一行最终结果 + 长诊断；预期业务失败不进异常。 */
    private static void fail(String key, String display, String stage, String api,
                             JSONObject jo, String decision, String params) {
        StallLog.fail(key, display, stage, api, jo, decision,
                StallLog.expectedBusiness(jo), params);
    }

    /**
     * 中间步失败：最终行由调用方聚合后出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = StallLog.messageOf(jo);
        if (StallLog.expectedBusiness(jo)) {
            StallLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            StallLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
    }

    /** 循环合并计数定论桶：成功与失败/待处理并存记部分完成，只有失败记失败，只有待处理记待处理。 */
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

    /** 聚合后异常/中断的定论桶：已有成功记部分完成，一个没成记失败（与明细的「部分完成」前缀一致）。 */
    private static Log.Bucket partialOrFailed(int success) {
        return success > 0 ? Log.Bucket.PARTIAL : Log.Bucket.FAILED;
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

    /**
     * 木兰币收益：服务端 amount 带两位小数（实测 605.93 这种），框架的收益是长整型，
     * 这里四舍五入到整币记——汇总是给人看的，误差不到一币；要精确得框架支持小数。
     */
    private static void addMulanCoin(double amount) {
        Log.addReward("木兰币", Math.round(amount));
    }
    
    private static class Seat {
        public String userId;
        public int hot;
        
        public Seat(String userId, int hot) {
            this.userId = userId;
            this.hot = hot;
        }
    }
    
    private static final List<String> taskTypeList;
    
    static {
        taskTypeList = new ArrayList<>();
        // 开启收新村收益提醒
        taskTypeList.add("ANTSTALL_NORMAL_OPEN_NOTICE");
        // 添加首页
        taskTypeList.add("tianjiashouye");
        // 【木兰市集】逛精选好物
        // 去饿了么果园逛一逛
        taskTypeList.add("ANTSTALL_ELEME_VISIT");
        // 去点淘赚元宝提现
        taskTypeList.add("ANTSTALL_TASK_diantao202311");
        taskTypeList.add("ANTSTALL_TASK_nongchangleyuan");
    }
    
    @Override
    public String getName() {
        return "新村";
    }
    
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.STALL;
    }
    
    private BooleanModelField AutoAntStallTaskList;
    private SelectModelField AntStallTaskList;
    private ChoiceModelField openShopType;
    private SelectModelField openShopList;
    private BooleanModelField closeShop;
    private IntegerModelField closeShopTime;
    private BooleanModelField sendBackShop;
    private IntegerModelField sendBackShopTime;
    private SelectModelField sendBackShopWhiteList;
    private SelectModelField sendBackShopBlackList;
    private ChoiceModelField inviteOpenShopType;
    private SelectModelField inviteOpenShopList;
    private ChoiceModelField pasteTicketType;
    private SelectModelField pasteTicketList;
    private ChoiceModelField throwManureType;
    private SelectModelField throwManureList;
    
    private BooleanModelField manualCollectManure;
    private BooleanModelField taskList;
    private BooleanModelField doTaskOnce;
    private BooleanModelField donate;
    private BooleanModelField nextVillage;
    private BooleanModelField inviteRegister;
    private SelectModelField inviteRegisterList;
    private BooleanModelField assistFriend;
    private SelectModelField assistFriendList;

    /** 本轮捐赠途中试过解锁没有：试过就不再补「还没攒够」的跳过行，那句话已经不对了。 */
    private boolean unlockTriedInDonate;
    
    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 执行列表标注（计划表 2026-12-22 新村行）：✓强制绕开关与当日已完成标记，
        // △动作配置是长期授权、强制不绕，✗整项不列、弹窗轮不顺带触发
        modelFields.addField(openShopType = new ChoiceModelField("openShopType", "摆摊 | 动作", OpenShopType.NONE, OpenShopType.nickNames).execRequireSwitch());
        modelFields.addField(openShopList = new SelectModelField("openShopList", "摆摊 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("openShopType"));
        modelFields.addField(closeShop = new BooleanModelField("closeShop", "收摊 | 开启", false).execBypass().setDescription("收摊"));
        modelFields.addField(closeShopTime = new IntegerModelField("closeShopTime", "收摊 | 摆摊时长(分钟)", 120, 1, 1440).setDependsOn("closeShop"));
        modelFields.addField(pasteTicketType = new ChoiceModelField("pasteTicketType", "贴罚单 | 动作", PasteTicketType.NONE, PasteTicketType.nickNames).execRequireSwitch());
        modelFields.addField(pasteTicketList = new SelectModelField("pasteTicketList", "贴罚单 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("pasteTicketType"));
        modelFields.addField(throwManureType = new ChoiceModelField("throwManureType", "丢肥料 | 动作", ThrowManureType.NONE, ThrowManureType.nickNames).execRequireSwitch());
        modelFields.addField(throwManureList = new SelectModelField("throwManureList", "丢肥料 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("throwManureType"));
        // 收肥料是反向开关（开=手动收、自动不收），不能拿它当 unit：unit 走 extraExecUnits 的新 key
        // collectManure，判断方向在 collectManureEnabled() 里翻；字段本身不列、强制不绕
        modelFields.addField(manualCollectManure = new BooleanModelField("manualCollectManure", "收肥料 | 手动收取", false).execNotListed());
        modelFields.addField(sendBackShop = new BooleanModelField("sendBackShop", "请走小摊 | 开启", false).execBypass().setDescription("请走小摊"));
        modelFields.addField(sendBackShopTime = new IntegerModelField("sendBackShopTime", "请走小摊 | 允许摆摊时长(分钟)", 121).setDependsOn("sendBackShop"));
        modelFields.addField(sendBackShopWhiteList = new SelectModelField("sendBackShopWhiteList", "请走小摊 | 白名单(超时也不赶)", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("sendBackShop"));
        modelFields.addField(sendBackShopBlackList = new SelectModelField("sendBackShopBlackList", "请走小摊 | 黑名单(不超时也赶)", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("sendBackShop"));
        modelFields.addField(inviteOpenShopType = new ChoiceModelField("inviteOpenShopType", "邀请摆摊 | 动作", InviteOpenShopType.NONE, InviteOpenShopType.nickNames).execRequireSwitch());
        modelFields.addField(inviteOpenShopList = new SelectModelField("inviteOpenShopList", "邀请摆摊 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("inviteOpenShopType"));
        // 新村任务含签到与阅读答答，不单独拆 unit
        modelFields.addField(taskList = new BooleanModelField("taskList", "新村任务 | 加速产币", false).execBypass().setDescription("新村任务加速产币"));
        modelFields.addField(AutoAntStallTaskList = new BooleanModelField("AutoAntStallTaskList", "新村任务 | 自动黑名单", true).setDependsOn("taskList"));
        modelFields.addField(AntStallTaskList = new SelectModelField("AntStallTaskList", "新村任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntStallTaskList::getList).setDependsOn("AutoAntStallTaskList"));
        modelFields.addField(doTaskOnce = new BooleanModelField("doTaskOnce", "新村任务仅执行一次", false).setDependsOn("taskList"));
        // ✗整项不列：捐币、解锁新店（同自动开城）、邀请开通（藏在新村任务里，选任务不得顺带邀请）
        modelFields.addField(donate = new BooleanModelField("donate", "助力就业岗位", false).execNotListed());
        modelFields.addField(nextVillage = new BooleanModelField("nextVillage", "解锁新村新店", false).execNotListed());
        modelFields.addField(inviteRegister = new BooleanModelField("inviteRegister", "邀请开通 | 开启", false).execNotListed());
        modelFields.addField(inviteRegisterList = new SelectModelField("inviteRegisterList", "邀请开通 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("inviteRegister"));
        modelFields.addField(assistFriend = new BooleanModelField("assistFriend", "分享助力 | 开启", false).execBypass().setDescription("分享助力"));
        modelFields.addField(assistFriendList = new SelectModelField("assistFriendList", "分享助力 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("assistFriend"));
        return modelFields;
    }

    /** 无开关字段的 unit：新村收取（每轮都跑的那项）与收肥料（反向开关，见字段标注处）。 */
    @Override
    protected List<ExecUnit> extraExecUnits() {
        return Arrays.asList(
                new ExecUnit("selfHomeSettle", "新村收取", "收小摊结余和经营所得", ExecUnitType.FORCE_BYPASS),
                new ExecUnit("collectManure", "收肥料", "收取新村肥料", ExecUnitType.FORCE_BYPASS));
    }

    /**
     * 收肥料本轮跑不跑：选中 collectManure 且「手动收取」关着（自动收）；
     * 手动收取开着时只有强制执行选中才绕——反向开关不能用 switchOn，
     * 那会把「开=不收」绕成「开=收」。
     */
    private boolean collectManureEnabled() {
        return unitSelected("collectManure")
                && (!manualCollectManure.isRawOn()
                        || ExecContext.forceBypasses("collectManure", ExecUnitType.FORCE_BYPASS));
    }
    
    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            StallLog.runtime("仅收能量时间，本轮新村暂停");
            return false;
        }
        return true;
    }
    
    @Override
    public void run() {
        try {
            JSONObject selfHome = querySelfHome();
            if (selfHome == null) {
                // 主页拿不到整轮就退了，但开着的配置项得有个说法，
                // 不然分组留个「未上报」，看不出是没开通还是查询挂了
                explainSelfHomeMissing();
                return;
            }
            
            selfHomeHandler(selfHome);
            
            //初始任务列表（基础设施：黑名单目录同步，每天首轮跑，不随 unit 选择门控；
            // taskList 强制选中时 getValue 为开，同步照跑）
            if (!Status.hasFlagToday("BlackList::initAntStall")) {
                initAntStallTaskListMap(AutoAntStallTaskList.getValue(), taskList.getValue());
                Status.flagToday("BlackList::initAntStall");
            }
            
            // 每个分发点过选择门控：弹窗轮只跑勾选的 unit，选一项不顺带其他（含✗项）；
            // 选了但开关/动作没开的记跳过说明，强制只绕✓的开关，△动作与上限标记永不绕
            if (unitSelected(throwManureType) && throwManureType.getValue() != ThrowManureType.NONE) {
                if (limitFlagToday("stall::throwManureLimit")) {
                    Log.configItemSkipped("新村投肥", "throwManureType", "今天丢肥料次数已达上限");
                } else {
                    Log.configItem("新村投肥", "throwManureType", this::throwManure);
                }
            } else if (popupRound() && unitSelected(throwManureType)) {
                Log.configItemSkipped("新村投肥", "throwManureType",
                        "丢肥料动作设为不丢肥料，需先在配置里选丢肥料范围");
            }
            if (collectManureEnabled()) {
                if (limitFlagToday("stall::queryManureInfo")) {
                    Log.configItemSkipped("新村收肥", "manualCollectManure", "今天查肥料时系统繁忙，今天不再尝试");
                } else {
                    Log.configItem("新村收肥", "manualCollectManure", this::collectManure);
                }
            } else if (popupRound() && unitSelected("collectManure")) {
                Log.configItemSkipped("新村收肥", "manualCollectManure",
                        "收肥料设为手动收取，自动收肥不跑（强制执行可绕）");
            }

            if (unitSelected(closeShop) && switchOn(closeShop)) {
                Log.configItem("新村关店", "closeShop", this::closeShop);
            } else if (popupRound() && unitSelected(closeShop)) {
                Log.configItemSkipped("新村关店", "closeShop", "需先开开关：收摊 | 开启");
            }
            if (unitSelected(openShopType) && openShopType.getValue() != OpenShopType.NONE) {
                Log.configItem("新村开店", "openShopType", this::openShop);
            } else if (popupRound() && unitSelected(openShopType)) {
                Log.configItemSkipped("新村开店", "openShopType",
                        "摆摊动作设为不摆摊，需先在配置里选摆摊范围");
            }

            if (unitSelected(taskList) && switchOn(taskList)) {
                // blockTask 已拆分：系统繁忙是上限类、永不绕；只做一次是已完成标记，✓强制绕
                // （旧混合标记 antstall::blockTask 按系统繁忙算，过渡日不绕）
                if (limitFlagToday("antstall::blockTaskBusy") || limitFlagToday("antstall::blockTask")) {
                    Log.configItemSkipped("新村任务", "taskList", "今天查新村任务时系统繁忙，今天不再尝试");
                } else if (doneToday("antstall::blockTaskOnce", taskList)) {
                    Log.configItemSkipped("新村任务", "taskList", "设了新村任务仅执行一次，今天已经做过了");
                } else {
                    Log.configItem("新村任务", "taskList", this::taskList);
                }
            } else if (popupRound() && unitSelected(taskList)) {
                Log.configItemSkipped("新村任务", "taskList", "需先开开关：新村任务 | 加速产币");
            }
            if (unitSelected(assistFriend) && switchOn(assistFriend)) {
                if (limitFlagToday("stall::shareP2PLimit")) {
                    Log.configItemSkipped("新村助力好友", "assistFriend", "今天助力他人次数已达上限");
                } else {
                    Log.configItem("新村助力好友", "assistFriend", this::assistFriend);
                }
            } else if (popupRound() && unitSelected(assistFriend)) {
                Log.configItemSkipped("新村助力好友", "assistFriend", "需先开开关：分享助力 | 开启");
            }

            if (unitSelected(pasteTicketType) && pasteTicketType.getValue() != PasteTicketType.NONE) {
                if (limitFlagToday("stall::pasteTicketLimit")) {
                    Log.configItemSkipped("新村贴票", "pasteTicketType", "今日罚单已贴完");
                } else {
                    Log.configItem("新村贴票", "pasteTicketType", this::pasteTicket);
                }
            } else if (popupRound() && unitSelected(pasteTicketType)) {
                Log.configItemSkipped("新村贴票", "pasteTicketType",
                        "贴罚单动作设为不贴罚单，需先在配置里选贴罚单范围");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "AntStall.start.run err:", t);
        }
    }
    
    /**
     * 上一次查主页为什么没拿到（querySelfHome 开头清，run() 拿不到主页时读）。
     * 三种情况说法不一样：没开通/已退出是跳过，查询失败是失败，
     * 轮次被打断记中断、别给每个配置项编一句跳过。
     * 解锁回读和新村任务里「进芭芭农场」也会调 querySelfHome，那时 run() 早就
     * 过了拿不到主页那一关，覆盖这里不影响本轮的说法。实例字段，免得串号。
     */
    private String selfHomeMissingReason;
    private boolean selfHomeNotRegistered;
    private boolean selfHomeCancelled;

    private JSONObject querySelfHome() {
        selfHomeMissingReason = null;
        selfHomeNotRegistered = false;
        selfHomeCancelled = false;
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.selfHome(""));
            if (!StallLog.success(jo)) {
                diagnoseIntermediate("新村主页 · 查询", "com.alipay.antstall.self.home", jo,
                        "本轮新村流程结束，下轮再试", "villageType=当前村");
                selfHomeMissingReason = "查新村主页时服务端没给成功响应（" + StallLog.messageOf(jo) + "）";
                return null;
            }
            boolean hasRegister = jo.getBoolean("hasRegister");
            // 短路照旧：没开通就不读 hasQuit，服务端没给这个字段时别把没开通变成查询失败
            boolean hasQuit = hasRegister && jo.getBoolean("hasQuit");
            if (!hasRegister || hasQuit) {
                StallLog.runtime("请先开启蚂蚁新村");
                selfHomeNotRegistered = true;
                selfHomeMissingReason = hasQuit
                        ? "这个账号已经退出蚂蚁新村了" : "这个账号还没开通蚂蚁新村";
                return null;
            }
            String currentVillageType = jo.getJSONObject("userInfo").getString("currentVillageType");
            String villageType = jo.getJSONObject("currentVillage").getString("villageType");
            if (!Objects.equals(currentVillageType, villageType)) {
                TimeUtil.sleep(2000);
                jo = new JSONObject(AntStallRpcCall.selfHome(currentVillageType));
                if (!StallLog.resultCodeOk(jo)) {
                    diagnoseIntermediate("新村主页 · 切村重查", "com.alipay.antstall.self.home", jo,
                            "本轮新村流程结束，下轮再试", "villageType=" + currentVillageType);
                    selfHomeMissingReason = "切到当前村子重查主页时服务端没给成功响应（" + StallLog.messageOf(jo) + "）";
                    return null;
                }
            }
            return jo;
        }
        catch (Throwable t) {
            Log.err(TAG, "querySelfHome err:", t);
            selfHomeCancelled = t instanceof TaskCancelledException;
            selfHomeMissingReason = "查新村主页时请求或解析失败";
        }
        return null;
    }

    /**
     * 主页没拿到时给整轮一个说法：查询失败先在分组层记一条失败，
     * 开着的配置项逐个记跳过并写明原因（关着的不记，和正常轮一个规矩）。
     * 开关的判法和 run()/selfHomeHandler() 里逐个对齐，包括收肥那项是反着的
     * （「手动收取」关着才自动收）；「新村收取」没开关、每轮都该跑，照样给一句。
     * 邀请开通只在新村任务里顺带做、自己没有配置项，这里也不给它造一项。
     * 弹窗轮只解释勾选的 unit（✗项不出现）；选了但开关/动作没开的照记需先开开关，
     * 和正常轮一个说法，不拿主页原因盖掉它。
     */
    private void explainSelfHomeMissing() {
        if (selfHomeCancelled) {
            Log.markScopeInterrupted();
            return;
        }
        String why = selfHomeMissingReason == null ? "新村主页没查到" : selfHomeMissingReason;
        if (!selfHomeNotRegistered) {
            StallLog.task("新村主页", Log.Bucket.FAILED, why + "，本轮新村没跑成，下轮再试");
        }
        String reason = selfHomeNotRegistered
                ? why + "，本轮不跑" : why + "，本轮没跑成，下轮再试";
        if (unlistedAllowed() && donate.isRawOn()) {
            Log.configItemSkipped("新村捐赠", "donate", reason);
        }
        if (unlistedAllowed() && nextVillage.isRawOn()) {
            Log.configItemSkipped("新村解锁", "nextVillage", reason);
        }
        if (unitSelected("selfHomeSettle")) {
            Log.configItemSkipped("新村收取", "selfHomeSettle", reason);
        }
        if (unitSelected(sendBackShop) && switchOn(sendBackShop)) {
            Log.configItemSkipped("新村请走小摊", "sendBackShop", reason);
        } else if (popupRound() && unitSelected(sendBackShop)) {
            Log.configItemSkipped("新村请走小摊", "sendBackShop", "需先开开关：请走小摊 | 开启");
        }
        if (unitSelected(inviteOpenShopType) && inviteOpenShopType.getValue() != InviteOpenShopType.NONE) {
            Log.configItemSkipped("新村邀请摆摊", "inviteOpenShopType", reason);
        } else if (popupRound() && unitSelected(inviteOpenShopType)) {
            Log.configItemSkipped("新村邀请摆摊", "inviteOpenShopType",
                    "邀请摆摊动作设为不邀请摆摊，需先在配置里选邀请范围");
        }
        if (unitSelected(throwManureType) && throwManureType.getValue() != ThrowManureType.NONE) {
            Log.configItemSkipped("新村投肥", "throwManureType", reason);
        } else if (popupRound() && unitSelected(throwManureType)) {
            Log.configItemSkipped("新村投肥", "throwManureType",
                    "丢肥料动作设为不丢肥料，需先在配置里选丢肥料范围");
        }
        if (collectManureEnabled()) {
            Log.configItemSkipped("新村收肥", "manualCollectManure", reason);
        } else if (popupRound() && unitSelected("collectManure")) {
            Log.configItemSkipped("新村收肥", "manualCollectManure",
                    "收肥料设为手动收取，自动收肥不跑（强制执行可绕）");
        }
        if (unitSelected(closeShop) && switchOn(closeShop)) {
            Log.configItemSkipped("新村关店", "closeShop", reason);
        } else if (popupRound() && unitSelected(closeShop)) {
            Log.configItemSkipped("新村关店", "closeShop", "需先开开关：收摊 | 开启");
        }
        if (unitSelected(openShopType) && openShopType.getValue() != OpenShopType.NONE) {
            Log.configItemSkipped("新村开店", "openShopType", reason);
        } else if (popupRound() && unitSelected(openShopType)) {
            Log.configItemSkipped("新村开店", "openShopType",
                    "摆摊动作设为不摆摊，需先在配置里选摆摊范围");
        }
        if (unitSelected(taskList) && switchOn(taskList)) {
            Log.configItemSkipped("新村任务", "taskList", reason);
        } else if (popupRound() && unitSelected(taskList)) {
            Log.configItemSkipped("新村任务", "taskList", "需先开开关：新村任务 | 加速产币");
        }
        if (unitSelected(assistFriend) && switchOn(assistFriend)) {
            Log.configItemSkipped("新村助力好友", "assistFriend", reason);
        } else if (popupRound() && unitSelected(assistFriend)) {
            Log.configItemSkipped("新村助力好友", "assistFriend", "需先开开关：分享助力 | 开启");
        }
        if (unitSelected(pasteTicketType) && pasteTicketType.getValue() != PasteTicketType.NONE) {
            Log.configItemSkipped("新村贴票", "pasteTicketType", reason);
        } else if (popupRound() && unitSelected(pasteTicketType)) {
            Log.configItemSkipped("新村贴票", "pasteTicketType",
                    "贴罚单动作设为不贴罚单，需先在配置里选贴罚单范围");
        }
    }
    
    private void selfHomeHandler(JSONObject selfHome) {
        try {
            JSONObject currentVillage = selfHome.getJSONObject("currentVillage");
            unlockTriedInDonate = false;
            // 捐赠和解锁都是✗整项不列：只在非弹窗轮按原开关跑，弹窗选任何一项都不顺带
            boolean donateOn = unlistedAllowed() && donate.isRawOn();
            boolean unlockOn = unlistedAllowed() && nextVillage.isRawOn();
            // 捐赠和解锁互斥（攒够了才解锁、没攒够才捐），但开着的那项总要有句话：
            // 没轮到它的记跳过加原因，不留「开了却查无此人」
            if (!canUnlockNewVillage(currentVillage)) {
                if (donateOn) {
                    Log.configItem("新村捐赠", "donate", this::projectList);
                }
                if (unlockOn && !unlockTriedInDonate) {
                    Log.configItemSkipped("新村解锁", "nextVillage", "捐赠次数还没攒够，解锁不了下一村");
                }
            }
            else {
                if (donateOn) {
                    Log.configItemSkipped("新村捐赠", "donate", "捐赠次数已攒够、能解锁下一村，本轮不捐");
                }
                if (unlockOn) {
                    Log.configItem("新村解锁", "nextVillage", this::unlockNewVillage);
                }
            }

            // 收结余和收经营所得没开关、每轮都跑，合一项「新村收取」（新 key selfHomeSettle），
            // 里头两条任务各报各的；seatsMap 要等收完才拿，顺序和原来一样。
            // 没选收取时只直取客位给请走/邀请用，不顺带收取
            JSONObject seatsMap = null;
            if (unitSelected("selfHomeSettle")) {
                JSONObject[] holder = new JSONObject[1];
                Log.configItem("新村收取", "selfHomeSettle", () -> holder[0] = settleHome(selfHome));
                seatsMap = holder[0];
            } else {
                try {
                    seatsMap = selfHome.getJSONObject("seatsMap");
                } catch (Throwable t) {
                    Log.err(TAG, "selfHomeHandler seatsMap err:", t);
                    StallLog.runtime("主页没给客位信息，请走/邀请本轮没跑成");
                }
            }
            if (seatsMap != null) {
                sendBack(seatsMap);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "selfHomeHandler err:", t);
            reportException("新村主页", t);
        }
    }

    /** 主页两笔收取。@return seatsMap（结构对不上时 null，后面的请走/邀请按原样不跑） */
    private JSONObject settleHome(JSONObject selfHome) {
        try {
            JSONObject astReceivableCoinVO = selfHome.getJSONObject("astReceivableCoinVO");
            settleReceivable(astReceivableCoinVO);

            JSONObject seatsMap = selfHome.getJSONObject("seatsMap");
            settle(seatsMap);
            if (Log.currentScopeEmpty()) {
                // 无开关每轮都跑：没活只兜底一条跳过，不逐笔刷
                StallLog.task("新村收取", Log.Bucket.SKIPPED, "没有可收的小摊结余或经营所得");
            }
            return seatsMap;
        }
        catch (Throwable t) {
            Log.err(TAG, "settleHome err:", t);
            if (Log.currentScopeEmpty()) {
                reportException("新村收取", t);
            } else {
                StallLog.runtime("新村收取部分完成后异常（" + t.getClass().getSimpleName() + "），已收的按上面最终行");
            }
            return null;
        }
    }
    
    public static void initAntStallTaskListMap(boolean AutoAntStallTaskList, boolean taskList) {
        try {
            //初始化AntStallTaskListMap
            AntStallTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntStall", "AntStallTaskList");
            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一逛树");
            for (String task : blackList) {
                AntStallTaskListMap.add(task, task);
            }
            
            if (taskList) {
                String jostr = AntStallRpcCall.taskList();
                if (jostr == null) {
                    return;
                }
                JSONObject jo = new JSONObject(jostr);
                if (!StallLog.resultCodeOk(jo)) {
                    diagnoseIntermediate("新村任务列表 · 同步查询", "com.alipay.antstall.task.list", jo,
                            "任务列表同步本轮没成，新村任务项照常跑", "同步黑名单目录");
                } else {
                    JSONArray taskModels = jo.optJSONArray("taskModels");
                    if (taskModels != null) {
                        for (int i = 0; i < taskModels.length(); i++) {
                            JSONObject task = taskModels.optJSONObject(i);
                            if (task == null) {
                                continue;
                            }
                            String bizInfoStr = task.optString("bizInfo", "");
                            if (bizInfoStr.isEmpty()) {
                                continue;
                            }
                            JSONObject bizInfo = new JSONObject(bizInfoStr);
                            String title = bizInfo.optString("title", "");
                            if (!title.isEmpty()) {
                                AntStallTaskListMap.add(title, title);
                            }
                        }
                    }
                }
                //保存任务到配置文件
                AntStallTaskListMap.save();
                StallLog.runtime("同步新村任务列表完成");
                
                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntStallTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntStall = config.getModelFieldsMap().get("AntStall");
                    SelectModelField AntStallTaskList = (SelectModelField) AntStall.get("AntStallTaskList");
                    if (AntStallTaskList == null) {
                        return;
                    }
                    // 2. 批量添加黑名单任务（确保存在）
                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("新村任务", "AntStallTaskList", blackList, whiteList, AntStallTaskList);
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "initAntStallTaskListMap err:", t);
        }
    }
    
    private void settleReceivable(JSONObject astReceivableCoinVO) {
        try {
            if (!astReceivableCoinVO.getBoolean("hasCoin")) {
                // 无开关每轮都查：没结余只记过程，不刷跳过计数（整项没活由 settleHome 兜底）
                StallLog.runtime("收小摊结余：现在没有可收的结余");
                return;
            }
            double amount = astReceivableCoinVO.getJSONObject("receivableCoin").getDouble("amount");
            JSONObject jo = new JSONObject(AntStallRpcCall.settleReceivable());
            if (StallLog.resultCodeOk(jo)) {
                // 币数是主页预告的待收结余，收取回包没确认面额：明说不计收益
                StallLog.task("收小摊结余", Log.Bucket.SUCCESS,
                        "已收取，主页预告 " + amount + " 木兰币，收取回包未确认面额，不计收益");
            } else {
                fail("收小摊结余", "收小摊结余", "收小摊结余 · 收取",
                        "com.alipay.antstall.self.settle.receivable", jo,
                        "本轮没收成，下轮再试", "主页预告木兰币=" + amount);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "settleReceivable err:", t);
            reportException("收小摊结余", t);
        }
    }
    
    /**
     * 请走一个客位上的小摊。邀请摆摊不在这里顺手做了——它有自己的配置项，
     * 嵌在请走项里跑，汇总的配置项层就看不见它；调用方在请走项收口后接着邀，
     * 请求的先后不变。蹲点子任务例外（见 sendBackSeat）。
     * 计数逐客位合并：tally 非空时只累计、最终行由调用方聚合出；
     * tally 为空（蹲点单客位）当场出最终行。
     * @return 预览过了没有：过了就该邀（请走本身失败原代码也照邀），预览失败/异常不邀
     */
    private boolean sendBack(String billNo, String seatId, String shopId, String shopUserId,
                             int[] tally, double[] tallyAmount) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopSendBackPre(billNo, seatId, shopId, shopUserId));
            if (!StallLog.resultCodeOk(jo)) {
                diagnoseIntermediate("请走小摊 · 预览", "com.alipay.antstall.friend.shop.sendback.pre",
                        jo, "这个客位本轮没请走，下轮再试", "客位=" + seatId);
                if (tally != null) {
                    tally[1]++;
                } else {
                    StallLog.task("请走小摊", Log.Bucket.FAILED,
                            "预览失败（" + StallLog.messageOf(jo) + "），本轮没请走");
                }
                return false;
            }
            JSONObject astPreviewShopSettleVO = jo.getJSONObject("astPreviewShopSettleVO");
            JSONObject income = astPreviewShopSettleVO.getJSONObject("income");
            double amount = income.getDouble("amount");
            jo = new JSONObject(AntStallRpcCall.shopSendBack(seatId));
            if (StallLog.resultCodeOk(jo)) {
                StallLog.runtime("请走[" + UserIdMap.getMaskName(shopUserId) + "]的小摊"
                        + (amount > 0 ? "，获得 " + amount + " 木兰币" : ""));
                // 木兰币数来自请走前的预览，请走成功才记收益（和收摊那边一个口径）
                if (amount > 0) {
                    addMulanCoin(amount);
                }
                if (tally != null) {
                    tally[0]++;
                    tallyAmount[0] += amount;
                } else {
                    StallLog.task("请走小摊", Log.Bucket.SUCCESS,
                            "已请走[" + UserIdMap.getMaskName(shopUserId) + "]的小摊"
                                    + (amount > 0 ? "，获得 " + amount + " 木兰币" : ""));
                }
            } else {
                diagnoseIntermediate("请走小摊 · 请走", "com.alipay.antstall.friend.shop.sendback",
                        jo, "这个客位本轮没请走，下轮再试", "客位=" + seatId);
                if (tally != null) {
                    tally[1]++;
                } else {
                    StallLog.task("请走小摊", Log.Bucket.FAILED,
                            "请走失败（" + StallLog.messageOf(jo) + "），下轮再试");
                }
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "sendBack err:", t);
            if (tally != null) {
                if (t instanceof TaskCancelledException) {
                    Log.markScopeInterrupted();
                } else {
                    tally[1]++;
                }
            } else {
                reportException("请走小摊", t);
            }
            return false;
        }
    }

    private synchronized void inviteOpenShop(String seatId, int[] tally) {
        if (inviteOpenShopType.getValue() == InviteOpenShopType.NONE) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.rankInviteOpen());
            if (!StallLog.resultCodeOk(jo)) {
                diagnoseIntermediate("邀请摆摊 · 好友排行查询", "com.alipay.antstall.rank.invite.open",
                        jo, "这个客位本轮没邀请，下轮再试", "客位=" + seatId);
                if (tally != null) {
                    tally[1]++;
                } else {
                    StallLog.task("邀请摆摊", Log.Bucket.FAILED,
                            "查可邀请好友失败（" + StallLog.messageOf(jo) + "），下轮再试");
                }
                return;
            }

            JSONArray friendRankList = jo.getJSONArray("friendRankList");
            int tried = 0;
            String lastMessage = "";
            for (int i = 0; i < friendRankList.length(); i++) {
                JSONObject friend = friendRankList.getJSONObject(i);
                String friendUserId = friend.getString("userId");
                boolean isInviteShop = inviteOpenShopList.getValue().contains(friendUserId);
                if (inviteOpenShopType.getValue() != InviteOpenShopType.INVITE) {
                    isInviteShop = !isInviteShop;
                }
                if (!isInviteShop) {
                    continue;
                }
                if (friend.getBoolean("canOneKeyInviteOpenShop")) {
                    tried++;
                    jo = new JSONObject(AntStallRpcCall.oneKeyInviteOpenShop(friendUserId, seatId));
                    if (StallLog.resultCodeOk(jo)) {
                        StallLog.runtime("邀请[" + UserIdMap.getMaskName(friendUserId) + "]来新村摆摊");
                        if (tally != null) {
                            tally[0]++;
                        } else {
                            StallLog.task("邀请摆摊", Log.Bucket.SUCCESS,
                                    "已邀请[" + UserIdMap.getMaskName(friendUserId) + "]来新村摆摊");
                        }
                        return;
                    }
                    lastMessage = diagnoseIntermediate("邀请摆摊 · 邀请",
                            "com.alipay.antstall.user.shop.oneKeyInviteOpenShop", jo,
                            "换下一个好友继续邀", "客位=" + seatId);
                }
            }
            // 试过的人全被服务端拒了算失败；名单里压根没人可邀才是跳过
            if (tally != null) {
                tally[tried > 0 ? 1 : 2]++;
            } else if (tried > 0) {
                StallLog.task("邀请摆摊", Log.Bucket.FAILED,
                        "邀请了 " + tried + " 个好友都被服务端拒绝（" + lastMessage + "）");
            } else {
                StallLog.task("邀请摆摊", Log.Bucket.SKIPPED, "名单里没有可邀请的好友");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "inviteOpenShop err:", t);
            if (tally != null) {
                if (t instanceof TaskCancelledException) {
                    Log.markScopeInterrupted();
                } else {
                    tally[1]++;
                }
            } else {
                reportException("邀请摆摊", t);
            }
        }
    }

    /** 邀请一个客位：邀请项的一段（两个客位就两段，计数累计在同一项下）。△项弹窗只认勾选。 */
    private void inviteSeat(String seatId, int[] tally) {
        if (unitSelected(inviteOpenShopType) && inviteOpenShopType.getValue() != InviteOpenShopType.NONE) {
            Log.configItem("新村邀请摆摊", "inviteOpenShopType", () -> {
                inviteOpenShop(seatId, tally);
                // 分段完成行先按当前聚合桶暂报（同键），最终行在末段覆盖，不拆计数也不假未上报
                if (tally[0] + tally[1] + tally[2] > 0) {
                    Log.reportTask("邀请摆摊", aggregateBucket(tally[0], tally[1], 0));
                }
            });
        }
    }

    private void sendBack(JSONObject seatsMap) {
        // 逐客位合并计数：请走/邀请各一个内部任务，最终行在两客位都处理完后聚合出
        int[] sendBackTally = new int[3];
        double[] sendBackAmount = new double[1];
        int[] inviteTally = new int[3];
        boolean[] aggregated = new boolean[1];
        try {
            for (int i = 1; i <= 2; i++) {
                JSONObject seat = seatsMap.getJSONObject("GUEST_0" + i);
                String seatId = seat.getString("seatId");
                if ("FREE".equals(seat.getString("status"))) {
                    inviteSeat(seatId, inviteTally);
                    continue;
                }
                // 请走小摊没选或开关没开（✓强制可绕开关）直接跳过：占着的客位不腾，
                // 只选邀请摆摊也不顺带请走，邀请的说法在收尾给
                if (!unitSelected(sendBackShop) || !switchOn(sendBackShop)) {
                    continue;
                }
                Boolean[] inviteAfter = new Boolean[1];
                Log.configItem("新村请走小摊", "sendBackShop", () -> {
                    inviteAfter[0] = sendBackSeat(seat, seatId, sendBackTally, sendBackAmount);
                    if (sendBackTally[0] + sendBackTally[1] + sendBackTally[2] > 0) {
                        Log.reportTask("请走小摊",
                                aggregateBucket(sendBackTally[0], sendBackTally[1], 0));
                    }
                });
                if (inviteAfter[0] == null) {
                    break; // 这个客位解析抛了：按原样停下，后面的客位不碰
                }
                if (inviteAfter[0]) {
                    inviteSeat(seatId, inviteTally);
                }
            }
            emitSendBackAggregate(sendBackTally, sendBackAmount, inviteTally);
            aggregated[0] = true;
            // 选了/开着却一段都没轮到（客位全空着/全占着）的那项，收尾给句跳过；
            // 选了但开关/动作没开的同样给句，和其他分发点一个说法
            if (unitSelected(sendBackShop) && switchOn(sendBackShop)) {
                Log.configItemSkippedIfEmpty("新村请走小摊", "sendBackShop", "两个客位都空着，没有要请走的小摊");
            } else if (popupRound() && unitSelected(sendBackShop)) {
                Log.configItemSkipped("新村请走小摊", "sendBackShop", "需先开开关：请走小摊 | 开启");
            }
            if (unitSelected(inviteOpenShopType) && inviteOpenShopType.getValue() != InviteOpenShopType.NONE) {
                Log.configItemSkippedIfEmpty("新村邀请摆摊", "inviteOpenShopType", "没有空出来的客位，本轮没邀请");
            } else if (popupRound() && unitSelected(inviteOpenShopType)) {
                Log.configItemSkipped("新村邀请摆摊", "inviteOpenShopType",
                        "邀请摆摊动作设为不邀请摆摊，需先在配置里选邀请范围");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "sendBack err:", t);
            if (!aggregated[0] && (sendBackTally[0] + sendBackTally[1] + sendBackTally[2] > 0
                    || inviteTally[0] + inviteTally[1] + inviteTally[2] > 0)) {
                StallLog.runtime("请走/邀请部分完成后异常（" + t.getClass().getSimpleName() + "）");
                emitSendBackAggregate(sendBackTally, sendBackAmount, inviteTally);
            } else if (!aggregated[0]) {
                reportException("请走小摊", t);
            }
        }
    }

    /** 请走/邀请聚合最终行：各自在自己的配置项作用域里出，计数只算一个内部任务。 */
    private void emitSendBackAggregate(int[] sendBackTally, double[] sendBackAmount, int[] inviteTally) {
        if (unitSelected(sendBackShop) && switchOn(sendBackShop)
                && sendBackTally[0] + sendBackTally[1] + sendBackTally[2] > 0) {
            Log.configItem("新村请走小摊", "sendBackShop", () ->
                    StallLog.task("请走小摊",
                            aggregateBucket(sendBackTally[0], sendBackTally[1], 0),
                            (sendBackTally[0] > 0 && sendBackTally[1] > 0 ? "部分完成：" : "")
                                    + tallyText("个客位", sendBackTally[0], sendBackTally[1],
                                            sendBackTally[2], 0)
                                    + (sendBackAmount[0] > 0
                                            ? "，共获得 " + sendBackAmount[0] + " 木兰币" : "")));
        }
        if (unitSelected(inviteOpenShopType) && inviteOpenShopType.getValue() != InviteOpenShopType.NONE
                && inviteTally[0] + inviteTally[1] + inviteTally[2] > 0) {
            Log.configItem("新村邀请摆摊", "inviteOpenShopType", () ->
                    StallLog.task("邀请摆摊",
                            aggregateBucket(inviteTally[0], inviteTally[1], 0),
                            (inviteTally[0] > 0 && inviteTally[1] > 0 ? "部分完成：" : "")
                                    + tallyText("个客位", inviteTally[0], inviteTally[1],
                                            inviteTally[2], 0)));
        }
    }

    /**
     * 一个占着的客位该不该请走、请走没有，计数记在请走项下。
     * @return true=接着邀人，false=不用邀，null=解析异常（调用方按原样停下后面的客位）
     */
    private Boolean sendBackSeat(JSONObject seat, String seatId, int[] tally, double[] tallyAmount) {
        try {
            String rentLastUser = seat.optString("rentLastUser");
            if (StringUtil.isEmpty(rentLastUser)) {
                // 占着却没给摊主，判不了该不该赶
                StallLog.runtime("请走小摊：客位占着却没给摊主，判不了该不该赶");
                tally[2]++;
                return false;
            }
            // 白名单直接跳过
            if (sendBackShopWhiteList.getValue().contains(rentLastUser)) {
                StallLog.runtime("请走小摊：[" + UserIdMap.getMaskName(rentLastUser) + "]在白名单里，不请走");
                tally[2]++;
                return false;
            }
            String rentLastBill = seat.getString("rentLastBill");
            String rentLastShop = seat.getString("rentLastShop");
            // 黑名单直接赶走
            if (sendBackShopBlackList.getValue().contains(rentLastUser)) {
                return sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, tally, tallyAmount);
            }
            long bizStartTime = seat.getLong("bizStartTime");
            long endTime = bizStartTime + TimeUnit.MINUTES.toMillis(sendBackShopTime.getValue());
            if (System.currentTimeMillis() > endTime) {
                return sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, tally, tallyAmount);
            }
            // 还没到请走时间（已蹲点或这轮补蹲点）：时间未到记跳过，和收摊那边同口径
            StallLog.runtime("请走小摊：[" + UserIdMap.getMaskName(rentLastUser)
                    + "]还没到请走时间，蹲点到点再请");
            tally[2]++;
            String taskId = "SB|" + seatId;
            if (!hasChildTask(taskId)) {
                // 捕获创建轮的选择：蹲点迟到触发时本轮选择多半已清，现读会串到下一轮头上。
                // 定时轮快照=全选不强制，开关照读触发时的原始值，和原来一样；
                // 弹窗轮只选请走不顺带邀请，强制选请走开关关着也请
                ExecContext.Snapshot execSnapshot = ExecContext.snapshot();
                addChildTask(new ChildModelTask(taskId, "SB", () -> {
                    if (execSnapshot.switchOn(sendBackShop, "sendBackShop", ExecUnitType.FORCE_BYPASS)) {
                        // 蹲点触发时原轮多半封口了：请走和顺手邀请都记在这项的迟到汇总下，
                        // 不再拆配置项（收摊蹲点顺手摆摊也是这样）
                        if (sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, null, null)
                                && execSnapshot.isUnitSelected("inviteOpenShopType")) {
                            inviteOpenShop(seatId, null);
                        }
                    }
                }, endTime));
                StallLog.runtime("添加蹲点请走，在[" + TimeUtil.getCommonDate(endTime) + "]执行");
            }
            return false;
        }
        catch (Throwable t) {
            Log.err(TAG, "sendBack err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tally[1]++;
            }
            return null;
        }
    }

    private void settle(JSONObject seatsMap) {
        try {
            JSONObject seat = seatsMap.getJSONObject("MASTER");
            if (seat.has("coinsMap")) {
                JSONObject coinsMap = seat.getJSONObject("coinsMap");
                JSONObject master = coinsMap.getJSONObject("MASTER");
                String assetId = master.getString("assetId");
                double settleCoin = master.getJSONObject("money").getDouble("amount");
                boolean fullShow = master.getBoolean("fullShow");
                if (fullShow || settleCoin > 100) {
                    JSONObject jo = new JSONObject(AntStallRpcCall.settle(assetId, settleCoin));
                    if (StallLog.resultCodeOk(jo)) {
                        // 币数是主页预告的经营所得，收取回包没确认面额：明说不计收益
                        StallLog.task("收经营所得", Log.Bucket.SUCCESS,
                                "已收取，主页预告 " + settleCoin + " 木兰币，收取回包未确认面额，不计收益");
                    } else {
                        fail("收经营所得", "收经营所得", "收经营所得 · 收取",
                                "com.alipay.antstall.self.settle", jo,
                                "本轮没收成，下轮再试", "主页预告木兰币=" + settleCoin);
                    }
                } else {
                    // 没攒满、也没过 100 币：留着接着攒，只记过程不刷跳过
                    StallLog.runtime("收经营所得：还没攒满（主页预告 " + settleCoin + " 木兰币），留着接着攒");
                }
            } else {
                StallLog.runtime("收经营所得：主页没给经营所得，本轮没得收");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "settle err:", t);
            reportException("收经营所得", t);
        }
    }
    
    private void closeShop() {
        // 逐摊合并计数：收摊只算一个内部任务，最终行聚合出
        int[] tally = new int[3];
        double[] tallyAmount = new double[1];
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopList());
            if (!StallLog.resultCodeOk(jo)) {
                fail("收摊", "收摊", "收摊 · 小摊列表查询", "com.alipay.antstall.shop.list", jo,
                        "本轮没收摊，下轮再试", "查正在摆的摊");
                return;
            }
            JSONArray astUserShopList = jo.getJSONArray("astUserShopList");
            for (int i = 0; i < astUserShopList.length(); i++) {
                JSONObject shop = astUserShopList.getJSONObject(i);
                if (Objects.equals("OPEN", shop.getString("status"))) {
                    JSONObject rentLastEnv = shop.getJSONObject("rentLastEnv");
                    long gmtLastRent = rentLastEnv.getLong("gmtLastRent");
                    long shopTime = gmtLastRent + TimeUnit.MINUTES.toMillis(closeShopTime.getValue());
                    String shopId = shop.getString("shopId");
                    String rentLastBill = shop.getString("rentLastBill");
                    String rentLastUser = shop.getString("rentLastUser");
                    if (System.currentTimeMillis() > shopTime) {
                        tally[closeShop(shopId, rentLastBill, rentLastUser, tallyAmount) ? 0 : 1]++;
                    }
                    else {
                        // 还没到收摊时间（已蹲点或这轮补蹲点）：时间未到记跳过，不是待处理
                        StallLog.runtime("收摊：在[" + UserIdMap.getMaskName(rentLastUser)
                                + "]新村的摊还没到收摊时间，蹲点到点再收");
                        tally[2]++;
                        String taskId = "SH|" + shopId;
                        if (!hasChildTask(taskId)) {
                            // 捕获创建轮的选择：弹窗轮只选收摊，蹲点到点不顺带摆摊（△项）；
                            // 收摊本身照原样不查开关，定时轮行为不变
                            ExecContext.Snapshot execSnapshot = ExecContext.snapshot();
                            addChildTask(new ChildModelTask(taskId, "SH", () -> {
                                double[] amount = new double[1];
                                boolean closed = closeShop(shopId, rentLastBill, rentLastUser, amount);
                                StallLog.task("收摊", closed ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                                        closed ? "已在[" + UserIdMap.getMaskName(rentLastUser)
                                                + "]的新村收摊，获得 " + amount[0] + " 木兰币"
                                                : "蹲点收摊没收成，下轮再试");
                                TimeUtil.sleep(300L);
                                if (execSnapshot.isUnitSelected("openShopType")
                                        && openShopType.getValue() != OpenShopType.NONE) {
                                    openShop();
                                }
                            }, shopTime));
                            StallLog.runtime("添加蹲点收摊，在[" + TimeUtil.getCommonDate(shopTime) + "]执行");
                        }
                    }
                }
            }
            if (tally[0] + tally[1] + tally[2] == 0) {
                StallLog.task("收摊", Log.Bucket.SKIPPED, "没有正在摆的摊");
            } else {
                StallLog.task("收摊", aggregateBucket(tally[0], tally[1], 0),
                        (tally[0] > 0 && tally[1] > 0 ? "部分完成：" : "")
                                + tallyText("个摊", tally[0], tally[1], tally[2], 0)
                                + (tallyAmount[0] > 0 ? "，共获得 " + tallyAmount[0] + " 木兰币" : ""));
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "closeShop err:", t);
            if (tally[0] + tally[1] + tally[2] > 0) {
                StallLog.task("收摊", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("个摊", tally[0], tally[1], tally[2], 0)
                                + "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("收摊", t);
            }
        }
    }

    private synchronized void openShop() {
        // 逐好友合并计数：摆摊只算一个内部任务，最终行聚合出
        int[] tally = new int[2];
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopList());
            if (!StallLog.resultCodeOk(jo)) {
                fail("摆摊", "摆摊", "摆摊 · 小摊列表查询", "com.alipay.antstall.shop.list", jo,
                        "本轮没摆摊，下轮再试", "查空闲小摊");
                return;
            }
            JSONArray astUserShopList = jo.getJSONArray("astUserShopList");
            Queue<String> shopIds = new LinkedList<>();
            for (int i = 0; i < astUserShopList.length(); i++) {
                JSONObject astUserShop = astUserShopList.getJSONObject(i);
                if ("FREE".equals(astUserShop.getString("status"))) {
                    shopIds.add(astUserShop.getString("shopId"));
                }
            }
            // 没有空闲小摊也照旧查好友排行（请求不动），跳过原因在链尾按这个标志给
            rankCoinDonate(shopIds, !shopIds.isEmpty(), tally);
        }
        catch (Throwable t) {
            Log.err(TAG, "openShop err:", t);
            if (tally[0] + tally[1] > 0) {
                StallLog.task("摆摊", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("个好友", tally[0], tally[1], 0, 0)
                                + "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("摆摊", t);
            }
        }
    }

    private void rankCoinDonate(Queue<String> shopIds, boolean hadFreeShop, int[] tally) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.rankCoinDonate());
            if (!StallLog.resultCodeOk(jo)) {
                fail("摆摊", "摆摊", "摆摊 · 好友排行查询", "com.alipay.antstall.rank.coin.donate", jo,
                        "本轮没摆摊，下轮再试", "查可摆摊好友");
                return;
            }
            JSONArray friendRankList = jo.getJSONArray("friendRankList");
            List<Seat> seats = new ArrayList<>();
            for (int i = 0; i < friendRankList.length(); i++) {
                JSONObject friendRank = friendRankList.getJSONObject(i);
                if (friendRank.getBoolean("canOpenShop")) {
                    String userId = friendRank.getString("userId");
                    boolean isStallOpen = openShopList.getValue().contains(userId);
                    if (openShopType.getValue() != OpenShopType.OPEN) {
                        isStallOpen = !isStallOpen;
                    }
                    if (!isStallOpen) {
                        continue;
                    }
                    int hot = friendRank.getInt("hot");
                    seats.add(new Seat(userId, hot));
                }
            }
            friendHomeOpenShop(seats, shopIds, tally);
            if (tally[0] + tally[1] == 0) {
                StallLog.task("摆摊", Log.Bucket.SKIPPED, !hadFreeShop ? "没有空闲的小摊"
                        : seats.isEmpty() ? "名单里没有可摆摊的好友" : "好友新村都没有空位");
            } else {
                StallLog.task("摆摊", aggregateBucket(tally[0], tally[1], 0),
                        (tally[0] > 0 && tally[1] > 0 ? "部分完成：" : "")
                                + tallyText("个好友", tally[0], tally[1], 0, 0));
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "rankCoinDonate err:", t);
            if (tally[0] + tally[1] > 0) {
                StallLog.task("摆摊", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("个好友", tally[0], tally[1], 0, 0)
                                + "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("摆摊", t);
            }
        }
    }

    private Boolean openShop(String seatId, String userId, String shopId) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopOpen(seatId, userId, shopId));
            if (StallLog.resultCodeOk(jo)) {
                StallLog.runtime("在[" + UserIdMap.getMaskName(userId) + "]的新村摆摊");
                return true;
            }
            diagnoseIntermediate("摆摊 · 摆摊", "com.alipay.antstall.user.shop.open", jo,
                    "这个好友处本轮没摆成，继续看下一个", "好友=" + UserIdMap.getMaskName(userId));
        }
        catch (Throwable t) {
            Log.err(TAG, "openShop err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return false;
    }

    /** 逐好友摆摊，成败累计进 tally（没空位的好友不算任务，调用方据此给跳过原因）。 */
    private void friendHomeOpenShop(List<Seat> seats, Queue<String> shopIds, int[] tally) {
        Collections.sort(seats, (e1, e2) -> e2.hot - e1.hot);
        String shopId = null;
        String selfId = UserIdMap.getCurrentUid();
        for (Seat seat : seats) {
            if (shopId == null) {
                shopId = shopIds.poll();
                if (shopId == null) {
                    return;
                }
            }
            String userId = seat.userId;
            try {
                JSONObject jo = new JSONObject(AntStallRpcCall.friendHome(userId));
                if (!StallLog.resultCodeOk(jo)) {
                    diagnoseIntermediate("摆摊 · 好友主页查询", "com.alipay.antstall.friend.home", jo,
                            "本轮摆摊到此为止，下轮再试", "好友=" + UserIdMap.getMaskName(userId));
                    tally[1]++;
                    return;
                }
                JSONObject seatsMap = jo.getJSONObject("seatsMap");
                String seatId = null;
                boolean canOpenShop = true;

                jo = seatsMap.getJSONObject("GUEST_02");
                if (jo.getBoolean("canOpenShop")) {
                    seatId = jo.getString("seatId");
                }
                else if (Objects.equals(selfId, jo.getString("rentLastUser"))) {
                    canOpenShop = false;
                }
                jo = seatsMap.getJSONObject("GUEST_01");
                if (jo.getBoolean("canOpenShop")) {
                    seatId = jo.getString("seatId");
                }
                else if (Objects.equals(selfId, jo.getString("rentLastUser"))) {
                    canOpenShop = false;
                }
                if (canOpenShop && seatId != null) {
                    boolean opened = openShop(seatId, userId, shopId);
                    tally[opened ? 0 : 1]++;
                    if (opened) {
                        shopId = null;
                    }
                }
            }
            catch (Throwable t) {
                Log.err(TAG, "friendHomeOpenShop err:", t);
                if (t instanceof TaskCancelledException) {
                    Log.markScopeInterrupted();
                } else {
                    tally[1]++;
                }
            }
        }
    }

    /** 收一个摊。木兰币数来自收摊前的预览，收摊成功才记收益；amount 出参回填预览币数。 */
    private boolean closeShop(String shopId, String billNo, String userId, double[] amountOut) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopClosePre(shopId, billNo));
            if (!StallLog.resultCodeOk(jo)) {
                diagnoseIntermediate("收摊 · 预览", "com.alipay.antstall.user.shop.close.pre", jo,
                        "这个摊本轮没收成，下轮再试", "好友=" + UserIdMap.getMaskName(userId));
                return false;
            }
            JSONObject income = jo.getJSONObject("astPreviewShopSettleVO").getJSONObject("income");
            jo = new JSONObject(AntStallRpcCall.shopClose(shopId));
            if (StallLog.resultCodeOk(jo)) {
                double amount = income.getDouble("amount");
                amountOut[0] += amount;
                StallLog.runtime("在[" + UserIdMap.getMaskName(userId) + "]的新村收摊，获得 "
                        + amount + " 木兰币");
                addMulanCoin(amount);
                return true;
            }
            diagnoseIntermediate("收摊 · 收摊", "com.alipay.antstall.user.shop.close", jo,
                    "这个摊本轮没收成，下轮再试", "好友=" + UserIdMap.getMaskName(userId));
        }
        catch (Throwable t) {
            Log.err(TAG, "closeShop err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        return false;
    }

    private void taskList() {
        try {
            String jostr = AntStallRpcCall.taskList();
            if (jostr == null) {
                // RPC 层见停试标记直接回 null、不发请求，这不是查询失败。
                // 标记已拆分：系统繁忙（blockTaskBusy/旧混合标记 blockTask）永不绕，
                // 只做一次（blockTaskOnce）是已完成标记、✓强制绕（绕了就不会走到这里）
                boolean busy = limitFlagToday("antstall::blockTaskBusy")
                        || limitFlagToday("antstall::blockTask");
                StallLog.task("新村任务", Log.Bucket.SKIPPED, busy
                        ? "今天查新村任务时系统繁忙，今天不再尝试"
                        : "设了新村任务仅执行一次，今天已经做过了");
                return;
            }
            JSONObject jo = new JSONObject(jostr);
            if (!StallLog.resultCodeOk(jo)) {
                if (jo.has("errorMessage")) {
                    String errorMessage = jo.optString("errorMessage");
                    // 系统繁忙今天停试：上限类标记，强制执行也不绕
                    if (errorMessage.equals("系统繁忙，请稍后再试。")) {
                        Status.flagToday("antstall::blockTaskBusy");
                    }
                }
                fail("新村任务", "新村任务", "新村任务 · 列表查询", "com.alipay.antstall.task.list", jo,
                        "本轮新村任务没跑成，下轮再试", "查任务列表与签到状态");
                return;
            }
            JSONObject signListModel = jo.getJSONObject("signListModel");
            if (signListModel.getBoolean("currentKeySigned")) {
                // 服务端回读 currentKeySigned=true：今日确实已签 → 落当日标记。
                // 强制绕的是本地已签标记，服务端说已签照样不重复签
                Status.flagToday("antstall::signToday");
                StallLog.runtime("新村签到：今天已经签过了");
                Log.reportTask("新村签到", Log.Bucket.SKIPPED);
            } else if (!doneToday("antstall::signToday", taskList)) {
                signToday();
            } else {
                StallLog.runtime("新村签到：今天已经签过了");
                Log.reportTask("新村签到", Log.Bucket.SKIPPED);
            }
            
            JSONArray taskModels = jo.getJSONArray("taskModels");
            for (int i = 0; i < taskModels.length(); i++) {
                JSONObject task = taskModels.getJSONObject(i);
                String taskStatus = task.getString("taskStatus");
                if (Objects.equals(TaskStatus.RECEIVED.name(), taskStatus)) {
                    continue;
                }
                String taskType = task.getString("taskType");
                JSONObject bizInfo = new JSONObject(task.getString("bizInfo"));
                String title = bizInfo.getString("title");
                //黑名单任务跳过
                if (AntStallTaskList.getValue().contains(title)) {
                    Log.reportTask("stall::" + taskType, Log.Bucket.SKIPPED);
                    continue;
                }
                
                // 定位键由实际走的那条路定（答题是 ReadingDada 报的「新村答题」，市集是 xlight 键），
                // 领奖按同一个键转移，不然一个任务数成两个
                String[] key = {"stall::" + taskType};
                boolean confirmed = true;
                if (Objects.equals(TaskStatus.TODO.name(), taskStatus)) {
                    int done = doStallTask(task, title, key);
                    if (done == 0) {
                        continue;
                    }
                    confirmed = done > 0;
                    StallLog.runtime("新村任务[" + title + "]已完成，去领奖");
                    TimeUtil.sleep(1000);
                }
                receiveTaskAward(taskType, title, key[0], confirmed);
            }
            //为了防止异常，新村任务只做一次：已完成标记，✓强制执行可绕
            if (doTaskOnce.isRawOn()) {
                Status.flagToday("antstall::blockTaskOnce");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "taskList err:", t);
            if (Log.currentScopeEmpty()) {
                reportException("新村任务", t);
            } else {
                StallLog.runtime("新村任务部分完成后异常（" + t.getClass().getSimpleName()
                        + "），已做的按上面最终行");
            }
        }
    }
    
    /**
     * 做一个新村任务并上报它（每条返回路都有上报，handle 的由框架报）。
     * @param key 出参：这个任务的定位键，领奖要按它转移
     * @return 1=已确认完成，-1=伪申报刚发出还没确认（领奖没领到仍是待处理），0=没做成或跳过
     */
    private int doStallTask(JSONObject task, String title, String[] key) {
        try {
            String taskType = task.getString("taskType");
            JSONObject bizInfo = new JSONObject(task.getString("bizInfo"));
            // 周期/持续型任务：跳过，不尝试也不拉黑（常驻列表、每轮结果相同；静默，只计数）
            if (TaskAttemptPolicy.isCyclicTask(task)) {
                Log.reportTask(key[0], Log.Bucket.SKIPPED);
                return 0;
            }
            if (Objects.equals("VISIT_AUTO_FINISH", bizInfo.getString("actionType")) || taskTypeList.contains(taskType)) {
                return finishTask(taskType, title) ? 1 : 0;
            }
            switch (taskType) {
                case "ANTSTALL_NORMAL_DAILY_QA":
                    // ReadingDada 自己按「新村答题」出每条返回路的最终行并定论计数
                    // （完成/失败与 answered 同桶），这里同键只计数不重复出最终行，
                    // 领奖也按这个键转移，一个任务只算一次
                    key[0] = "新村答题";
                    boolean answered = ReadingDada.answerQuestion(bizInfo);
                    Log.reportTask(key[0], answered);
                    return answered ? 1 : 0;
                case "ANTSTALL_NORMAL_INVITE_REGISTER": {
                    // 邀请开通是✗整项不列：弹窗轮选新村任务不得顺带邀请，
                    // 也不交黑名单（没试就拉黑会把定时轮的邀请也堵死），留给定时轮
                    if (!unlistedAllowed()) {
                        StallLog.task(key[0], "新村任务[" + title + "]", Log.Bucket.SKIPPED,
                                "邀请开通不在执行列表里，本轮不顺带邀请，留给定时轮");
                        return 0;
                    }
                    // 邀请新用户注册：需要真实好友，模块只能辅助邀请；没邀请成功就用黑名单兜底
                    boolean invited = inviteRegister.isRawOn() && inviteRegister();
                    if (inviteRegister.isRawOn() && !invited) {
                        MessageUtil.MarkTaskBlackList("AntStall", "AntStallTaskList", "新村任务", title);
                    }
                    // 邀请发了还得等好友真注册，算待处理；没开邀请或邀不到人交了黑名单，算跳过
                    StallLog.task(key[0], "新村任务[" + title + "]",
                            invited ? Log.Bucket.PENDING : Log.Bucket.SKIPPED,
                            invited ? "邀请已发出，等好友真注册后下轮复核"
                                    : inviteRegister.isRawOn()
                                            ? "没邀请到可开通的好友，已交黑名单"
                                            : "邀请开通没开，已交黑名单");
                    return 0;
                }
                case "ANTSTALL_P2P_DAILY_SHARER":
                    // 分享助力：需要真人分享给好友，模块没有可执行路径，直接黑名单兜底
                    MessageUtil.MarkTaskBlackList("AntStall", "AntStallTaskList", "新村任务", title);
                    StallLog.task(key[0], "新村任务[" + title + "]", Log.Bucket.SKIPPED,
                            "需要真人分享给好友，模块没有可执行路径，已交黑名单");
                    return 0;
                case "ANTSTALL_TASK_taojinbihuanduan": {
                    // 进入淘宝芭芭农场
                    String sceneCode = JsonUtil.getValueByPath(task, "bizInfo.targetUrl").replaceAll(".*sceneCode%3D([^&]+).*", "$1");
                    if (sceneCode.isEmpty()) {
                        StallLog.task(key[0], "新村任务[" + title + "]", Log.Bucket.FAILED,
                                "任务链接里没给场景码，进不了芭芭农场");
                        return 0;
                    }
                    JSONObject jo = new JSONObject(AntStallRpcCall.queryCallAppSchema(sceneCode));
                    if (!StallLog.resultCodeOk(jo)) {
                        fail(key[0], "新村任务[" + title + "]",
                                "新村任务[" + title + "] · 进芭芭农场",
                                "alipay.antmember.callApp.queryCallAppSchema", jo,
                                "本轮没进成，下轮再试", "sceneCode=" + sceneCode);
                        return 0;
                    }
                    TimeUtil.sleep(5000);
                    querySelfHome();
                    AntStallRpcCall.taskList();
                    TimeUtil.sleep(5000);
                    // 进农场的动作做了，但没复核任务翻没翻，待下一轮列表确认
                    StallLog.task(key[0], "新村任务[" + title + "]", Log.Bucket.PENDING,
                            "已进芭芭农场，没复核任务翻没翻，下轮列表确认");
                    return 0;
                }
                case "ANTSTALL_XLIGHT_VARIABLE_AWARD": {
                    //【木兰市集】逛精选好物：xlightPlugin 调起"逛"的行为，再按 eventRewardInfoList 逐个 finish。
                    // 交给 TaskAttemptPolicy 管节流与分类：同一天只试一次，失败不再每轮重复 5 秒等待
                    key[0] = "stall::xlight::" + title;
                    Outcome outcome = TaskAttemptPolicy.handle(key[0], title, null,
                            () -> attemptXlightTask(title), StallLog::result,
                            new TaskAttemptPolicy.Site("AntStallTaskList", "新村任务", taskType, "ANTSTALL_TASK",
                                    (k) -> probeStallStatus(taskType))
                                    // 本家值：ANTSTALL_TASK + AST
                                    .withScene("ANTSTALL_TASK").withSource("AST"));
                    return outcome == Outcome.DONE ? 1 : outcome == Outcome.TRIGGERED ? -1 : 0;
                }
                default:
                    // 未识别的 taskType 不再静默跳过（原先 switch 无 default，落到方法末尾 return false，
                    // 调用点直接 continue 且无日志，表现为"列表拿到了却没动作"）：先留痕，再兜底走通用完成接口
                    StallLog.runtime("新村任务[" + title + "]是未识别类型（taskType=" + taskType + "），尝试兜底完成");
                    return finishTask(taskType, title) ? 1 : 0;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "doStallTask err:", t);
            reportException(key[0], t);
        }
        return 0;
    }

    /** 【木兰市集】逛精选好物：先调起 xlight 插件（"逛"的行为），再按 eventRewardInfoList 逐个上报 finish */
    private Outcome attemptXlightTask(String title) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.xlightPlugin());
            if (!jo.has("playingResult")) {
                diagnoseIntermediate("新村任务[" + title + "] · 木兰市集插件",
                        "com.alipay.adexchange.ad.facade.xlightPlugin", jo,
                        "今天不再试，已交自动拉黑判定", "spaceCode=ANT_FARM_NEW_VILLAGE");
                return Outcome.UNABLE;
            }
            jo = jo.getJSONObject("playingResult");
            String pid = jo.getString("playingBizId");
            JSONArray jsonArray = (JSONArray) JsonUtil.getValueByPathObject(jo, "eventRewardDetail.eventRewardInfoList");
            if (jsonArray == null || jsonArray.length() == 0) {
                return Outcome.UNABLE;
            }
            TimeUtil.sleep(5000);
            for (int j = 0; j < jsonArray.length(); j++) {
                try {
                    JSONObject jsonObject = jsonArray.getJSONObject(j);
                    TimeUtil.sleep(5000);
                    JSONObject finishJo = new JSONObject(AntStallRpcCall.finish(pid, jsonObject));
                    if (!finishJo.optBoolean("success")) {
                        diagnoseIntermediate("新村任务[" + title + "] · 木兰市集完成上报",
                                "com.alipay.adtask.biz.mobilegw.service.interaction.finish", finishJo,
                                "这一份没报成，继续报下一份", "taskType=ANTSTALL_XLIGHT_VARIABLE_AWARD");
                    }
                }
                catch (Throwable t) {
                    Log.err(TAG, "taskList for err:", t);
                }
            }
            return Outcome.DONE;
        }
        catch (Throwable t) {
            Log.err(TAG, "attemptXlightTask err:", t);
        }
        return Outcome.RETRY;
    }
    
    private void signToday() {
        if (doneToday("antstall::signToday", taskList)) {
            StallLog.runtime("新村签到：今天已经签过了");
            Log.reportTask("新村签到", Log.Bucket.SKIPPED);
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.signToday());
            if (StallLog.resultCodeOk(jo)) {
                StringBuilder signReward = new StringBuilder();
                JSONArray signRewardModelList = jo.optJSONArray("signRewardModelList");
                if (signRewardModelList != null) {
                    for (int i = 0; i < signRewardModelList.length(); i++) {
                        jo = signRewardModelList.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        if (i > 0) {
                            signReward.append(";");
                        }
                        int count = jo.optInt("count", 0);
                        String type = jo.optString("type", "");
                        if (Objects.equals("ANTSTALL_HOT", type)) {
                            signReward.append("产速增加").append(count).append("/小时");
                            Log.addReward("产速/小时", count);
                        }
                        else {
                            signReward.append(type).append("*").append(count);
                        }
                    }
                }
                StallLog.task("新村签到", Log.Bucket.SUCCESS,
                        "已签到" + (signReward.length() > 0 ? "，获得[" + signReward + "]" : ""));
            } else {
                fail("新村签到", "新村签到", "新村签到 · 签到", "com.alipay.antstall.sign.today", jo,
                        "本轮没签成，下轮再试", "今日签到");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "signToday err:", t);
            reportException("新村签到", t);
        }
    }
    
    /**
     * 领奖并按任务的定位键转移状态（完成和领奖是一个任务，不双计）。
     * @param confirmed 完成已确认；伪申报刚发出的领奖没领到仍是待处理
     */
    private static void receiveTaskAward(String taskType, String title, String key, boolean confirmed) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.receiveTaskAward(taskType));
            if (StallLog.success(jo)) {
                int incAwardCount = jo.getInt("incAwardCount");
                Log.reportTask(key, true);
                StallLog.result("新村任务[" + title + "] 完成：领取奖励，产速增加"
                        + incAwardCount + "/小时");
                Log.addReward("产速/小时", incAwardCount);
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"（该调用点不拉黑）。
            // 复核确认的没拿到产速数，不编收益
            TimeUtil.sleep(800);
            boolean claimed = TaskAward.confirmReceivedOrBlackList("新村任务领取",
                    k -> probeStallStatus(taskType), taskType, title, null,
                    StallLog::runtime);
            Log.reportTask(key, claimed ? Log.Bucket.SUCCESS
                    : confirmed ? Log.Bucket.FAILED : Log.Bucket.PENDING);
            if (claimed) {
                StallLog.result("新村任务[" + title + "] 完成：复核已领取，产速数领奖回包未确认，不计收益");
            } else if (confirmed) {
                StallLog.result("新村任务[" + title + "] 失败：领奖未确认（"
                        + StallLog.messageOf(jo) + "）");
                diagnoseIntermediate("新村任务[" + title + "] · 领奖",
                        "com.alipay.antiep.receiveTaskAward", jo,
                        "已交自动拉黑判定，下轮再看", "taskType=" + taskType);
            } else {
                StallLog.result("新村任务[" + title + "] 待处理：伪申报后领奖未确认（"
                        + StallLog.messageOf(jo) + "），下轮复核");
                diagnoseIntermediate("新村任务[" + title + "] · 领奖",
                        "com.alipay.antiep.receiveTaskAward", jo,
                        "已交自动拉黑判定，下轮复核", "taskType=" + taskType);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                Log.reportTask(key, confirmed ? Log.Bucket.FAILED : Log.Bucket.PENDING);
                StallLog.result("新村任务[" + title + "] " + (confirmed ? "失败" : "待处理")
                        + "：领奖异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            }
        }
    }

    private static Boolean finishTask(String taskType, String title) {
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        Outcome outcome = TaskAttemptPolicy.handle("stall::" + taskType, title, null,
                () -> attemptFinishTask(taskType, title), StallLog::result,
                new TaskAttemptPolicy.Site("AntStallTaskList", "新村任务", taskType, "ANTSTALL_TASK",
                        (k) -> probeStallStatus(taskType))
                        .withScene("ANTSTALL_TASK").withSource("AST"));
        // 只有列表已确认完成（DONE）才算做成：TRIGGERED 只是伪申报已发出，
        // 按它返回 true 会让调用点打「完成」——那是假完成
        return outcome == Outcome.DONE;
    }

    /** 新村任务完成上报：不写任务黑名单（失败只代表本次未完成）；taskSceneCode 固定 ANTSTALL_TASK */
    private static Outcome attemptFinishTask(String taskType, String title) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.finishTask(taskType));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntStallTaskList", title, jo);
            if (StallLog.success(jo)) {
                StallLog.runtime("新村任务[" + title + "]完成上报已确认");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                StallLog.runtime("新村任务[" + title + "]完成上报遇临时故障（"
                        + StallLog.messageOf(jo) + "），下轮重试");
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, "ANTSTALL_TASK")) {
                StallLog.runtime("新村任务[" + title + "]不支持直接完成上报，转伪申报");
                return Outcome.UNSUPPORTED;
            }
            StallLog.runtime("新村任务[" + title + "]未完成，需在支付宝内手动完成（"
                    + StallLog.messageOf(jo) + "）");
            diagnoseIntermediate("新村任务[" + title + "] · 完成上报",
                    "com.alipay.antiep.finishTask", jo,
                    "已交自动拉黑判定，今天不再试", "taskType=" + taskType);
            return Outcome.UNABLE;
        }
        catch (Throwable t) {
            Log.err(TAG, "finishTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉新村任务列表，按 taskType 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeStallStatus(String taskType) {
        return TaskAttemptPolicy.probeByList(TAG, AntStallRpcCall::taskList, "taskModels",
                jo -> StallLog.resultCodeOk(jo),
                t -> taskType.equals(t.optString("taskType")) ? t.optString("taskStatus") : null);
    }
    
    private Boolean inviteRegister() {
        // ✗项守卫：弹窗轮任何选择都不触发邀请开通
        if (!unlistedAllowed() || !inviteRegister.isRawOn()) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.rankInviteRegister());
            if (!StallLog.resultCodeOk(jo)) {
                diagnoseIntermediate("新村任务 · 邀请开通好友查询",
                        "com.alipay.antstall.rank.invite.register", jo,
                        "本轮没邀请到人，已交黑名单判定", "查可邀请开通好友");
                return false;
            }
            JSONArray friendRankList = jo.optJSONArray("friendRankList");
            if (friendRankList == null || friendRankList.length() <= 0) {
                return false;
            }
            for (int i = 0; i < friendRankList.length(); i++) {
                JSONObject friend = friendRankList.getJSONObject(i);
                if (!friend.optBoolean("canInviteRegister", false) || !"UNREGISTER".equals(friend.getString("userStatus"))) {
                    continue;
                }
                /* 名单筛选 */
                String userId = friend.getString("userId");
                if (!inviteRegisterList.getValue().contains(userId)) {
                    continue;
                }
                jo = new JSONObject(AntStallRpcCall.friendInviteRegister(userId));
                if (StallLog.resultCodeOk(jo)) {
                    StallLog.runtime("邀请[" + UserIdMap.getMaskName(userId) + "]开通新村");
                    return true;
                }
                diagnoseIntermediate("新村任务 · 邀请开通",
                        "com.alipay.antstall.friend.invite.register", jo,
                        "换下一个好友继续邀", "好友=" + UserIdMap.getMaskName(userId));
            }
            return false;
        }
        catch (Throwable t) {
            Log.err(TAG, "inviteRegister err:", t);
        }
        return false;
    }
    
    private String shareP2P() {
        try {
            String s = AntStallRpcCall.shareP2P();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                String shareId = jo.getString("shareId");
                StallLog.runtime("分享助力链接已生成");
                return shareId;
            }
            else {
                diagnoseIntermediate("分享助力 · 生成链接", "com.alipay.antiep.shareP2P", jo,
                        "本轮没生成分享链接", "sceneCode=ANTSTALL_P2P_SHARER");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "shareP2P err:", t);
        }
        return null;
    }
    
    /**
     * 助力好友
     */
    private void assistFriend() {
        // 逐好友合并计数：助力好友只算一个内部任务，最终行聚合出
        int[] tally = new int[2];
        try {
            if (limitFlagToday("stall::shareP2PLimit")) {
                StallLog.task("助力好友", Log.Bucket.SKIPPED, "今天助力他人次数已达上限");
                return;
            }
            Set<String> friendSet = assistFriendList.getValue();
            if (friendSet.isEmpty()) {
                StallLog.task("助力好友", Log.Bucket.SKIPPED, "没选要助力的好友");
                return;
            }
            for (String friendUserId : friendSet) {
                if (!Status.canStallShareP2PToday(friendUserId)) {
                    continue;
                }
                JSONObject jo = new JSONObject(AntStallRpcCall.achieveBeShareP2P(friendUserId));
                TimeUtil.sleep(5000);
                if (StallLog.success(jo)) {
                    StallLog.runtime("助力[" + UserIdMap.getMaskName(friendUserId) + "]成功");
                    Status.stallShareP2PToday(friendUserId);
                    tally[0]++;
                }
                else if (Objects.equals("600000027", jo.getString("code"))) {
                    Status.flagToday("stall::shareP2PLimit");
                    diagnoseIntermediate("助力好友 · 助力", "com.alipay.antiep.achieveBeShareP2P", jo,
                            "今天助力他人次数已达上限，今天不再助力",
                            "好友=" + UserIdMap.getMaskName(friendUserId));
                    if (tally[0] + tally[1] == 0) {
                        StallLog.task("助力好友", Log.Bucket.SKIPPED, "今天助力他人次数已达上限");
                    } else {
                        StallLog.task("助力好友", partialOrFailed(tally[0]),
                                (tally[0] > 0 ? "部分完成：" : "")
                                        + tallyText("个好友", tally[0], tally[1], 0, 0)
                                        + "，今天助力他人次数已达上限");
                    }
                    return;
                }
                else {
                    Status.flagToday("stall::shareP2PLimit::" + friendUserId);
                    diagnoseIntermediate("助力好友 · 助力", "com.alipay.antiep.achieveBeShareP2P", jo,
                            "这个好友今天不再助力，继续下一个",
                            "好友=" + UserIdMap.getMaskName(friendUserId));
                    tally[1]++;
                }
                // 600000010 人传人邀请关系不存在
                // 600000015 人传人完成邀请，非法用户
                // 600000031 人传人完成邀请过于频繁
                // 600000027 今日助力他人次数上限
                // 600000028 被助力次数上限
                // 600000029 人传人分享一对一接受邀请达到限制
            }
            if (tally[0] + tally[1] == 0) {
                StallLog.task("助力好友", Log.Bucket.SKIPPED, "选中的好友今天都助力过了");
            } else {
                StallLog.task("助力好友", aggregateBucket(tally[0], tally[1], 0),
                        (tally[0] > 0 && tally[1] > 0 ? "部分完成：" : "")
                                + tallyText("个好友", tally[0], tally[1], 0, 0));
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "assistFriend err:", t);
            if (tally[0] + tally[1] > 0) {
                StallLog.task("助力好友", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("个好友", tally[0], tally[1], 0, 0)
                                + "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("助力好友", t);
            }
        }
    }

    // 捐赠项目
    private void projectList() {
        // 逐项目合并计数：捐赠只算一个内部任务，最终行聚合出
        int[] tally = new int[3];
        long[] tallySpending = new long[1];
        if (!canDonateToday()) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.projectList());
            if (!StallLog.resultCodeOk(jo)) {
                fail("捐赠", "捐赠", "捐赠 · 项目列表查询", "com.alipay.antstall.project.list", jo,
                        "本轮没捐成，下轮再试", "查在线捐赠项目");
                return;
            }
            // 获取项目列表中的 astProjectVOS 数组
            JSONArray astProjectVOS = jo.getJSONArray("astProjectVOS");
            int reported = 0;
            for (int i = 0; i < astProjectVOS.length(); i++) {
                jo = astProjectVOS.getJSONObject(i);
                // status: ONLINE FINISH
                if (!Objects.equals("ONLINE", jo.getString("status"))) {
                    break;
                }
                reported++;
                if (!projectDetail(jo.getString("projectId"), tally, tallySpending)) {
                    break;
                }
            }
            if (reported == 0) {
                // 列表为空、或第一个就不是在线项目（原代码 break 不往后看）
                StallLog.task("捐赠", Log.Bucket.SKIPPED, "没有在线的捐赠项目");
            } else {
                StallLog.task("捐赠", aggregateBucket(tally[0], tally[1], 0),
                        (tally[0] > 0 && tally[1] > 0 ? "部分完成：" : "")
                                + tallyText("个项目", tally[0], tally[1], tally[2], 0)
                                + (tallySpending[0] > 0
                                        ? "，共捐 " + tallySpending[0] + " 木兰币" : ""));
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "projectList err:", t);
            if (tally[0] + tally[1] + tally[2] > 0) {
                StallLog.task("捐赠", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("个项目", tally[0], tally[1], tally[2], 0)
                                + "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("捐赠", t);
            }
        }
    }

    private Boolean projectDetail(String projectId, int[] tally, long[] tallySpending) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.projectDetail(projectId));
            if (!StallLog.resultCodeOk(jo)) {
                diagnoseIntermediate("捐赠 · 项目详情查询", "com.alipay.antstall.project.detail", jo,
                        "本轮捐赠到此为止，下轮再试", "项目=" + projectId);
                tally[1]++;
                return false;
            }
            int currentCoin = jo.getJSONObject("astUserInfoVO").getJSONObject("currentCoin").getInt("cent");
            int donateAmount = jo.getJSONObject("astProjectVO").getJSONObject("jobModel").getJSONObject("donateAmount").getInt("cent");
            if (currentCoin < donateAmount) {
                // 木兰币不够捐这个项目（原代码就此停下，不看后面的）
                StallLog.runtime("捐赠：木兰币不够捐这个项目（现有 " + (currentCoin / 100)
                        + "，需要 " + (donateAmount / 100) + "），本轮停下");
                tally[2]++;
                return false;
            }
            return projectDonate(projectId, tally, tallySpending);
        }
        catch (Throwable t) {
            Log.err(TAG, "projectDetail err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tally[1]++;
            }
        }
        return false;
    }

    private Boolean projectDonate(String projectId, int[] tally, long[] tallySpending) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.projectDonate(projectId));
            if (StallLog.resultCodeOk(jo)) {
                JSONObject donateBillVO = jo.getJSONObject("donateBillVO");
                String projectTitle = donateBillVO.getString("projectTitle");
                int donateAmount = donateBillVO.getInt("donateAmount");
                JSONObject astUserVillageVO = jo.getJSONObject("astUserVillageVO");
                StallLog.runtime("捐木兰币[" + projectTitle + "]，捐赠 "
                        + (donateAmount / 100) + " 木兰币");
                tally[0]++;
                // 捐出去的木兰币单列花费（donateAmount 是分），不冒充收益
                long spending = Math.round(donateAmount / 100.0);
                tallySpending[0] += spending;
                Log.addSpending("木兰币", spending);
                if (canUnlockNewVillage(astUserVillageVO)) {
                    if (unlistedAllowed() && nextVillage.isRawOn()) {
                        // 捐满了顺手解锁：解锁成不成决定还捐不捐下一个，计数记在捐赠项下，
                        // 不嵌套包解锁项（嵌进去配置项层也看不见它）
                        unlockTriedInDonate = true;
                        return unlockNewVillage();
                    }
                    return false;
                }
                return true;
            }
            diagnoseIntermediate("捐赠 · 捐赠", "com.alipay.antstall.project.donate", jo,
                    "本轮捐赠到此为止，下轮再试", "项目=" + projectId);
            tally[1]++;
        }
        catch (Throwable t) {
            Log.err(TAG, "projectDonate err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tally[1]++;
            }
        }
        return false;
    }

    /** 今天能不能捐。不能捐的每条路都在这里定论（今天捐过了跳过、查信失败算失败）。 */
    private Boolean canDonateToday() {
        if (limitFlagToday("stall::donate")) {
            StallLog.task("捐赠", Log.Bucket.SKIPPED, "今天已经捐过了");
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.letterList());
            if (!StallLog.resultCodeOk(jo)) {
                fail("捐赠", "捐赠", "捐赠 · 捐赠信查询", "com.alipay.antstall.letter.list", jo,
                        "判不了今天捐没捐，本轮不捐，下轮再试", "查最近捐赠信");
                return false;
            }
            JSONArray ja = jo.getJSONArray("letterList");
            if (ja.length() == 0) {
                return true;
            }
            jo = ja.getJSONObject(0);
            long gmtBiz = jo.getLong("gmtBiz");
            if (TimeUtil.isLessThanNowOfDays(gmtBiz)) {
                return true;
            }
            Status.flagToday("stall::donate");
            StallLog.task("捐赠", Log.Bucket.SKIPPED, "今天已经捐过了");
        }
        catch (Throwable t) {
            Log.err(TAG, "canDonateToday err:", t);
            reportException("捐赠", t);
        }
        return false;
    }

    // 进入下一村
    /** 解锁下一村，计数记在当前作用域（解锁项，或捐赠途中顺手解锁时的捐赠项）。 */
    private Boolean unlockNewVillage() {
        boolean unlocked = false;
        try {
            if (!nextVillage()) {
                StallLog.task("解锁新村", Log.Bucket.FAILED, "解锁请求服务端没确认，下轮再试");
                return false;
            }
            unlocked = true;
            JSONObject jo = querySelfHome();
            if (jo == null) {
                // 解锁请求服务端认了，只是回读主页没拿到：记待处理，不记失败也不假报村名
                StallLog.task("解锁新村", Log.Bucket.PENDING,
                        "解锁请求服务端已确认，回读主页没拿到，下轮确认新村");
                return false;
            }
            jo = jo.getJSONObject("currentVillage");
            String villageName = jo.getString("villageName");
            String villageDesc = jo.getJSONObject("properties").getString("villageDesc");
            StallLog.task("解锁新村", Log.Bucket.SUCCESS,
                    "已解锁[" + villageName + "]，" + villageDesc);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "unlockNewVillage err:", t);
            if (unlocked && !(t instanceof TaskCancelledException)) {
                StallLog.task("解锁新村", Log.Bucket.PENDING,
                        "解锁请求服务端已确认，回读异常（" + t.getClass().getSimpleName()
                                + "），下轮确认新村");
            } else {
                reportException("解锁新村", t);
            }
        }
        return false;
    }

    private Boolean canUnlockNewVillage(JSONObject currentVillage) {
        try {
            int donateCount = currentVillage.getInt("donateCount");
            int donateLimit = currentVillage.getInt("donateLimit");
            return donateCount >= donateLimit;
        }
        catch (Throwable t) {
            Log.err(TAG, "canUnlockNewVillage err:", t);
        }
        return false;
    }

    private static Boolean nextVillage() {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.nextVillage());
            if (StallLog.resultCodeOk(jo)) {
                return true;
            }
            diagnoseIntermediate("解锁新村 · 解锁", "com.alipay.antstall.user.ast.next.village", jo,
                    "本轮没解锁成，下轮再试", "进入下一村");
        }
        catch (Throwable t) {
            Log.err(TAG, "nextVillage err:", t);
        }
        return false;
    }

    private void collectManure() {
        try {
            if (limitFlagToday("stall::queryManureInfo")) {
                    StallLog.task("收肥料", Log.Bucket.SKIPPED, "今天查肥料时系统繁忙，今天不再尝试");
                    return;
            }
            JSONObject jo = new JSONObject(AntStallRpcCall.queryManureInfo());
            if(jo.optString("errorMessage").equals("系统繁忙，请稍后再试。"))
            {
                StallLog.runtime("查肥料时系统繁忙，今天不再尝试");
                Status.flagToday("stall::queryManureInfo");
            }
            if (!StallLog.resultCodeOk(jo)) {
                // 系统繁忙也是查询失败，这一轮按失败记；今天后面的轮次见标记才走跳过
                fail("收肥料", "收肥料", "收肥料 · 查肥料",
                        "com.alipay.antstall.manure.queryManureInfo", jo,
                        "本轮没收成，下轮再试", "查可收肥料");
                return;
            }
            JSONObject astManureInfoVO = jo.getJSONObject("astManureInfoVO");
            if (astManureInfoVO.optBoolean("hasManure")) {
                int manure = astManureInfoVO.getInt("manure");
                jo = new JSONObject(AntStallRpcCall.collectManure());
                if (StallLog.resultCodeOk(jo)) {
                    StallLog.task("收肥料", Log.Bucket.SUCCESS, "已收取 " + manure + "g 肥料");
                    Log.addReward("肥料g", manure);
                } else {
                    fail("收肥料", "收肥料", "收肥料 · 收取",
                            "com.alipay.antstall.manure.collectManure", jo,
                            "本轮没收成，下轮再试", "可收肥料=" + manure + "g");
                }
            } else {
                StallLog.task("收肥料", Log.Bucket.SKIPPED, "现在没有可收的肥料");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "collectManure err:", t);
            reportException("收肥料", t);
        }
    }

    /** 丢一批（最多 5 条动态）。返回 1=丢了，0=今天次数到上限，-1=失败；income 出参回填讨回币数 */
    private int throwManure(JSONArray dynamicList, long[] incomeOut) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.throwManure(dynamicList));
            if (StallLog.resultCodeOk(jo)) {
                int income = jo.getInt("income");
                StallLog.runtime("一键丢肥料，讨回 " + income + " 木兰币");
                incomeOut[0] += income;
                Log.addReward("木兰币", income);
                return 1;
            }
            else if (Objects.equals("B_OVER_LIMIT_COUNT_OF_THROW_FROM", jo.optString("resultCode"))) {
                Status.flagToday("stall::throwManureLimit");
                diagnoseIntermediate("丢肥料 · 丢肥料", "com.alipay.antstall.manure.throwManure", jo,
                        "今天丢肥料次数已达上限，今天不再丢", "本批动态=" + dynamicList.length() + "条");
                return 0;
            }
            diagnoseIntermediate("丢肥料 · 丢肥料", "com.alipay.antstall.manure.throwManure", jo,
                    "本轮丢肥料到此为止，下轮再试", "本批动态=" + dynamicList.length() + "条");
        }
        catch (Throwable th) {
            Log.err(TAG, "throwManure err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            }
        }
        finally {
            TimeUtil.sleep(1000);
        }
        return -1;
    }

    private void throwManure() {
        if (limitFlagToday("stall::throwManureLimit")) {
            StallLog.task("丢肥料", Log.Bucket.SKIPPED, "今天丢肥料次数已达上限");
            return;
        }
        // 逐批合并计数：丢肥料只算一个内部任务，最终行聚合出
        int[] tally = new int[2];
        long[] income = new long[1];
        boolean limitHit = false;
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.dynamicLoss());
            if (!StallLog.resultCodeOk(jo)) {
                fail("丢肥料", "丢肥料", "丢肥料 · 好友动态查询",
                        "com.alipay.antstall.dynamic.loss", jo,
                        "本轮没丢成，下轮再试", "查可丢肥料的好友动态");
                return;
            }
            JSONArray astLossDynamicVOS = jo.getJSONArray("astLossDynamicVOS");
            JSONArray dynamicList = new JSONArray();
            for (int i = 0; i < astLossDynamicVOS.length(); i++) {
                JSONObject lossDynamic = astLossDynamicVOS.getJSONObject(i);
                if (lossDynamic.has("specialEmojiVO")) {
                    continue;
                }
                String objectId = lossDynamic.getString("objectId");
                boolean isThrowManure = throwManureList.getValue().contains(objectId);
                if (throwManureType.getValue() != ThrowManureType.THROW) {
                    isThrowManure = !isThrowManure;
                }
                if (!isThrowManure) {
                    continue;
                }
                JSONObject dynamic = new JSONObject();
                dynamic.put("bizId", lossDynamic.getString("bizId"));
                dynamic.put("bizType", lossDynamic.getString("bizType"));
                dynamicList.put(dynamic);
                if (dynamicList.length() == 5) {
                    int thrown = throwManure(dynamicList, income);
                    if (thrown == 0) {
                        limitHit = true;
                    } else {
                        tally[thrown > 0 ? 0 : 1]++;
                    }
                    if (thrown <= 0) {
                        emitThrowManureAggregate(tally, income, limitHit);
                        return;
                    }
                    dynamicList = new JSONArray();
                }
            }
            if (dynamicList.length() > 0) {
                int thrown = throwManure(dynamicList, income);
                if (thrown == 0) {
                    limitHit = true;
                } else {
                    tally[thrown > 0 ? 0 : 1]++;
                }
            }
            emitThrowManureAggregate(tally, income, limitHit);
        }
        catch (Throwable t) {
            Log.err(TAG, "throwManure err:", t);
            if (tally[0] + tally[1] > 0) {
                StallLog.task("丢肥料", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("批", tally[0], tally[1], 0, 0)
                                + "后异常（" + t.getClass().getSimpleName() + "）");
            } else {
                reportException("丢肥料", t);
            }
        }
    }

    private static void emitThrowManureAggregate(int[] tally, long[] income, boolean limitHit) {
        if (tally[0] + tally[1] == 0) {
            StallLog.task("丢肥料", Log.Bucket.SKIPPED,
                    limitHit ? "今天丢肥料次数已达上限" : "没有可丢肥料的好友动态");
            return;
        }
        StallLog.task("丢肥料", limitHit && tally[0] > 0 ? Log.Bucket.PARTIAL
                        : aggregateBucket(tally[0], tally[1], 0),
                (tally[0] > 0 && (tally[1] > 0 || limitHit) ? "部分完成：" : "")
                        + tallyText("批", tally[0], tally[1], 0, 0)
                        + (income[0] > 0 ? "，共讨回 " + income[0] + " 木兰币" : "")
                        + (limitHit ? "，今天丢肥料次数已达上限" : ""));
    }

    /**
     * 贴罚单
     */
    private void pasteTicket() {
        if (limitFlagToday("stall::pasteTicketLimit")) {
            StallLog.task("贴罚单", Log.Bucket.SKIPPED, "今日罚单已贴完");
            return;
        }
        // 逐好友逐摊合并计数：贴罚单只算一个内部任务，最终行聚合出
        int[] tally = new int[2];
        double[] tallyAmount = new double[1];
        try {
            // 兜底：最多处理 50 个好友。服务端若反复返回同一个（或无法贴罚单的）好友，
            // while(true) 会一直空转并不断发起 RPC；达到上限时不置「今日已贴完」标记，剩余额度留待下一轮
            for (int i = 0; i < 50; i++) {
                JSONObject jo = new JSONObject(AntStallRpcCall.nextTicketFriend());
                if (!StallLog.resultCodeOk(jo)) {
                    if (tally[0] + tally[1] > 0) {
                        diagnoseIntermediate("贴罚单 · 下一个好友查询",
                                "com.alipay.antstall.friend.nextTicketFriend", jo,
                                "本轮贴罚单到此为止，下轮再试", "查下一个可贴罚单好友");
                        StallLog.task("贴罚单", partialOrFailed(tally[0]),
                                (tally[0] > 0 ? "部分完成：" : "") + tallyText("张罚单", tally[0], tally[1], 0, 0)
                                        + "后查下一个好友失败（" + StallLog.messageOf(jo) + "）");
                    } else {
                        fail("贴罚单", "贴罚单", "贴罚单 · 下一个好友查询",
                                "com.alipay.antstall.friend.nextTicketFriend", jo,
                                "本轮没贴成，下轮再试", "查下一个可贴罚单好友");
                    }
                    return;
                }
                if (jo.getInt("canPasteTicketCount") == 0) {
                    StallLog.runtime("今日罚单已贴完");
                    Status.flagToday("stall::pasteTicketLimit");
                    if (tally[0] + tally[1] == 0) {
                        StallLog.task("贴罚单", Log.Bucket.SKIPPED, "今日罚单已贴完");
                    } else {
                        emitPasteTicketAggregate(tally, tallyAmount, false);
                    }
                    return;
                }
                if (!jo.has("friendUserId")) {
                    StallLog.diagnose("贴罚单 · 下一个好友查询",
                            "com.alipay.antstall.friend.nextTicketFriend",
                            "MISSING_FRIEND_USER_ID", "服务端说还有罚单却没给好友",
                            jo.toString(), "本轮贴罚单到此为止，下轮再试", false,
                            "canPasteTicketCount=" + jo.optInt("canPasteTicketCount"), "", "");
                    if (tally[0] + tally[1] > 0) {
                        StallLog.task("贴罚单", partialOrFailed(tally[0]),
                                (tally[0] > 0 ? "部分完成：" : "") + tallyText("张罚单", tally[0], tally[1], 0, 0)
                                        + "后服务端没给下一个好友");
                    } else {
                        StallLog.task("贴罚单", Log.Bucket.FAILED,
                                "服务端说还有罚单却没给好友，下轮再试");
                    }
                    return;
                }
                pasteTicket(jo.getString("friendUserId"), tally, tallyAmount);
            }
            StallLog.runtime("贴罚单达到单轮上限（50 个好友），本轮停止，剩余额度留待下一轮");
            if (tally[0] + tally[1] == 0) {
                StallLog.task("贴罚单", Log.Bucket.SKIPPED, "转了50个好友都没有可贴的摊");
            } else {
                emitPasteTicketAggregate(tally, tallyAmount, true);
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "pasteTicket err:", th);
            if (tally[0] + tally[1] > 0) {
                StallLog.task("贴罚单", partialOrFailed(tally[0]),
                        (tally[0] > 0 ? "部分完成：" : "") + tallyText("张罚单", tally[0], tally[1], 0, 0)
                                + "后异常（" + th.getClass().getSimpleName() + "）");
            } else {
                reportException("贴罚单", th);
            }
        }
    }

    private static void emitPasteTicketAggregate(int[] tally, double[] tallyAmount, boolean capped) {
        Log.Bucket bucket = tally[0] > 0 && tally[1] > 0 ? Log.Bucket.PARTIAL
                : tally[1] > 0 ? Log.Bucket.FAILED
                : capped ? Log.Bucket.PENDING : Log.Bucket.SUCCESS;
        StallLog.task("贴罚单", bucket,
                (tally[0] > 0 && bucket != Log.Bucket.SUCCESS ? "部分完成：" : "")
                        + tallyText("张罚单", tally[0], tally[1], 0, 0)
                        + (tallyAmount[0] > 0 ? "，共获得 " + tallyAmount[0] + " 木兰币" : "")
                        + (capped ? "，本轮转满50个好友，剩余额度下一轮再贴" : ""));
    }

    /** 给一个好友贴罚单，成败累计进 tally（不在名单里、没超时的摊都不算任务）。 */
    private void pasteTicket(String friendUserId, int[] tally, double[] tallyAmount) {
        boolean isStallTicket = pasteTicketList.getValue().contains(friendUserId);
        if (pasteTicketType.getValue() != PasteTicketType.TICKET) {
            isStallTicket = !isStallTicket;
        }
        if (!isStallTicket) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.friendHome(friendUserId));
            if (!StallLog.resultCodeOk(jo)) {
                diagnoseIntermediate("贴罚单 · 好友主页查询", "com.alipay.antstall.friend.home", jo,
                        "这个好友本轮没贴成，继续下一个",
                        "好友=" + UserIdMap.getMaskName(friendUserId));
                tally[1]++;
                return;
            }
            JSONObject seatsMap = jo.getJSONObject("seatsMap");
            for (int i = 1; i <= 2; i++) {
                jo = seatsMap.getJSONObject("GUEST_0" + i);
                if (jo.getBoolean("canOpenShop") || !jo.getBoolean("overTicketProtection")) {
                    continue;
                }
                String seatId = jo.getString("seatId");
                jo = new JSONObject(AntStallRpcCall.pasteTicket(jo.getString("rentLastBill"), seatId, jo.getString("rentLastShop"), jo.getString("rentLastUser"), jo.getString("userId")));
                if (StallLog.resultCodeOk(jo)) {
                    double amount = jo.getJSONObject("pasteIncome").getDouble("amount");
                    StallLog.runtime("在[" + UserIdMap.getMaskName(friendUserId)
                            + "]的新村贴罚单，获得 " + amount + " 木兰币");
                    tally[0]++;
                    tallyAmount[0] += amount;
                    addMulanCoin(amount);
                } else {
                    diagnoseIntermediate("贴罚单 · 贴罚单",
                            "com.alipay.antstall.friend.paste.ticket", jo,
                            "这张罚单本轮没贴成，继续下一张",
                            "好友=" + UserIdMap.getMaskName(friendUserId) + "；客位=" + seatId);
                    tally[1]++;
                }
                TimeUtil.sleep(1000);
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "pasteTicket err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                tally[1]++;
            }
        }
    }

    public interface OpenShopType {
        
        int NONE = 0;
        int OPEN = 1;
        int NOT_OPEN = 2;
        
        String[] nickNames = {"不摆摊", "摆摊已选好友", "摆摊未选好友"};
        
    }
    
    public interface PasteTicketType {
        
        int NONE = 0;
        int TICKET = 1;
        int NOT_TICKET = 2;
        
        String[] nickNames = {"不贴罚单", "贴已选好友", "贴未选好友"};
        
    }
    
    public interface ThrowManureType {
        
        int NONE = 0;
        int THROW = 1;
        int NOT_THROW = 2;
        
        String[] nickNames = {"不丢肥料", "丢已选好友", "丢未选好友"};
        
    }
    
    public interface InviteOpenShopType {
        
        int NONE = 0;
        int INVITE = 1;
        int NOT_INVITE = 2;
        
        String[] nickNames = {"不邀请摆摊", "邀请已选好友", "邀请未选好友"};
    }
    
}