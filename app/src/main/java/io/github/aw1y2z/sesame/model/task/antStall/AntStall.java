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

    /** 顶层异常计数：轮次被打断记中断，其余记一条失败（Log.err 已记错误，这条让计数不留空）。 */
    private static void reportException(String key, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            Log.reportTask(key, Log.Bucket.FAILED);
        }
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
        modelFields.addField(openShopType = new ChoiceModelField("openShopType", "摆摊 | 动作", OpenShopType.NONE, OpenShopType.nickNames));
        modelFields.addField(openShopList = new SelectModelField("openShopList", "摆摊 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("openShopType"));
        modelFields.addField(closeShop = new BooleanModelField("closeShop", "收摊 | 开启", false));
        modelFields.addField(closeShopTime = new IntegerModelField("closeShopTime", "收摊 | 摆摊时长(分钟)", 120, 1, 1440).setDependsOn("closeShop"));
        modelFields.addField(pasteTicketType = new ChoiceModelField("pasteTicketType", "贴罚单 | 动作", PasteTicketType.NONE, PasteTicketType.nickNames));
        modelFields.addField(pasteTicketList = new SelectModelField("pasteTicketList", "贴罚单 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("pasteTicketType"));
        modelFields.addField(throwManureType = new ChoiceModelField("throwManureType", "丢肥料 | 动作", ThrowManureType.NONE, ThrowManureType.nickNames));
        modelFields.addField(throwManureList = new SelectModelField("throwManureList", "丢肥料 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("throwManureType"));
        modelFields.addField(manualCollectManure = new BooleanModelField("manualCollectManure", "收肥料 | 手动收取", false));
        modelFields.addField(sendBackShop = new BooleanModelField("sendBackShop", "请走小摊 | 开启", false));
        modelFields.addField(sendBackShopTime = new IntegerModelField("sendBackShopTime", "请走小摊 | 允许摆摊时长(分钟)", 121).setDependsOn("sendBackShop"));
        modelFields.addField(sendBackShopWhiteList = new SelectModelField("sendBackShopWhiteList", "请走小摊 | 白名单(超时也不赶)", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("sendBackShop"));
        modelFields.addField(sendBackShopBlackList = new SelectModelField("sendBackShopBlackList", "请走小摊 | 黑名单(不超时也赶)", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("sendBackShop"));
        modelFields.addField(inviteOpenShopType = new ChoiceModelField("inviteOpenShopType", "邀请摆摊 | 动作", InviteOpenShopType.NONE, InviteOpenShopType.nickNames));
        modelFields.addField(inviteOpenShopList = new SelectModelField("inviteOpenShopList", "邀请摆摊 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("inviteOpenShopType"));
        modelFields.addField(taskList = new BooleanModelField("taskList", "新村任务 | 加速产币", false));
        modelFields.addField(AutoAntStallTaskList = new BooleanModelField("AutoAntStallTaskList", "新村任务 | 自动黑名单", true).setDependsOn("taskList"));
        modelFields.addField(AntStallTaskList = new SelectModelField("AntStallTaskList", "新村任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntStallTaskList::getList).setDependsOn("AutoAntStallTaskList"));
        modelFields.addField(doTaskOnce = new BooleanModelField("doTaskOnce", "新村任务仅执行一次", false).setDependsOn("taskList"));
        modelFields.addField(donate = new BooleanModelField("donate", "助力就业岗位", false));
        modelFields.addField(nextVillage = new BooleanModelField("nextVillage", "解锁新村新店", false));
        modelFields.addField(inviteRegister = new BooleanModelField("inviteRegister", "邀请开通 | 开启", false));
        modelFields.addField(inviteRegisterList = new SelectModelField("inviteRegisterList", "邀请开通 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("inviteRegister"));
        modelFields.addField(assistFriend = new BooleanModelField("assistFriend", "分享助力 | 开启", false));
        modelFields.addField(assistFriendList = new SelectModelField("assistFriendList", "分享助力 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("assistFriend"));
        return modelFields;
    }
    
    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️蚂蚁新村:当前为仅收能量时间");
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
            
            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntStall")) {
                initAntStallTaskListMap(AutoAntStallTaskList.getValue(), taskList.getValue());
                Status.flagToday("BlackList::initAntStall");
            }
            
            if (throwManureType.getValue() != ThrowManureType.NONE) {
                if (Status.hasFlagToday("stall::throwManureLimit")) {
                    Log.configItemSkipped("新村投肥", "throwManureType", "今天丢肥料次数已达上限");
                } else {
                    Log.configItem("新村投肥", "throwManureType", this::throwManure);
                }
            }
            if (!manualCollectManure.getValue()) {
                if (Status.hasFlagToday("stall::queryManureInfo")) {
                    Log.configItemSkipped("新村收肥", "manualCollectManure", "今天查肥料时系统繁忙，今天不再尝试");
                } else {
                    Log.configItem("新村收肥", "manualCollectManure", this::collectManure);
                }
            }
            
            if (closeShop.getValue()) {
                Log.configItem("新村关店", "closeShop", this::closeShop);
            }
            if (openShopType.getValue() != OpenShopType.NONE) {
                Log.configItem("新村开店", "openShopType", this::openShop);
            }
            
            if (taskList.getValue()) {
                if (Status.hasFlagToday("antstall::blockTask")) {
                    // AntStallRpcCall.taskList() 见这个标记直接回 null、不发请求
                    Log.configItemSkipped("新村任务", "taskList", "今天新村任务已停（设了只做一次，或系统繁忙）");
                } else {
                    Log.configItem("新村任务", "taskList", this::taskList);
                }
                
            }
            if (assistFriend.getValue()) {
                if (Status.hasFlagToday("stall::shareP2PLimit")) {
                    Log.configItemSkipped("新村助力好友", "assistFriend", "今天助力他人次数已达上限");
                } else {
                    Log.configItem("新村助力好友", "assistFriend", this::assistFriend);
                }
            }
            
            if (pasteTicketType.getValue() != PasteTicketType.NONE) {
                if (Status.hasFlagToday("stall::pasteTicketLimit")) {
                    Log.configItemSkipped("新村贴票", "pasteTicketType", "今日罚单已贴完");
                } else {
                    Log.configItem("新村贴票", "pasteTicketType", this::pasteTicket);
                }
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
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                selfHomeMissingReason = "查新村主页时服务端没给成功响应";
                return null;
            }
            boolean hasRegister = jo.getBoolean("hasRegister");
            // 短路照旧：没开通就不读 hasQuit，服务端没给这个字段时别把没开通变成查询失败
            boolean hasQuit = hasRegister && jo.getBoolean("hasQuit");
            if (!hasRegister || hasQuit) {
                Log.i("蚂蚁新村⛪请先开启蚂蚁新村");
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
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    selfHomeMissingReason = "切到当前村子重查主页时服务端没给成功响应";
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
     */
    private void explainSelfHomeMissing() {
        if (selfHomeCancelled) {
            Log.markScopeInterrupted();
            return;
        }
        String why = selfHomeMissingReason == null ? "新村主页没查到" : selfHomeMissingReason;
        if (!selfHomeNotRegistered) {
            Log.taskResult("新村主页查询", false, why + "，本轮新村没跑成，下轮再试");
        }
        String reason = selfHomeNotRegistered
                ? why + "，本轮不跑" : why + "，本轮没跑成，下轮再试";
        if (donate.getValue()) {
            Log.configItemSkipped("新村捐赠", "donate", reason);
        }
        if (nextVillage.getValue()) {
            Log.configItemSkipped("新村解锁", "nextVillage", reason);
        }
        Log.configItemSkipped("新村收取", "selfHomeSettle", reason);
        if (sendBackShop.getValue()) {
            Log.configItemSkipped("新村请走小摊", "sendBackShop", reason);
        }
        if (inviteOpenShopType.getValue() != InviteOpenShopType.NONE) {
            Log.configItemSkipped("新村邀请摆摊", "inviteOpenShopType", reason);
        }
        if (throwManureType.getValue() != ThrowManureType.NONE) {
            Log.configItemSkipped("新村投肥", "throwManureType", reason);
        }
        if (!manualCollectManure.getValue()) {
            Log.configItemSkipped("新村收肥", "manualCollectManure", reason);
        }
        if (closeShop.getValue()) {
            Log.configItemSkipped("新村关店", "closeShop", reason);
        }
        if (openShopType.getValue() != OpenShopType.NONE) {
            Log.configItemSkipped("新村开店", "openShopType", reason);
        }
        if (taskList.getValue()) {
            Log.configItemSkipped("新村任务", "taskList", reason);
        }
        if (assistFriend.getValue()) {
            Log.configItemSkipped("新村助力好友", "assistFriend", reason);
        }
        if (pasteTicketType.getValue() != PasteTicketType.NONE) {
            Log.configItemSkipped("新村贴票", "pasteTicketType", reason);
        }
    }
    
    private void selfHomeHandler(JSONObject selfHome) {
        try {
            JSONObject currentVillage = selfHome.getJSONObject("currentVillage");
            unlockTriedInDonate = false;
            // 捐赠和解锁互斥（攒够了才解锁、没攒够才捐），但开着的那项总要有句话：
            // 没轮到它的记跳过加原因，不留「开了却查无此人」
            if (!canUnlockNewVillage(currentVillage)) {
                if (donate.getValue()) {
                    Log.configItem("新村捐赠", "donate", this::projectList);
                }
                if (nextVillage.getValue() && !unlockTriedInDonate) {
                    Log.configItemSkipped("新村解锁", "nextVillage", "捐赠次数还没攒够，解锁不了下一村");
                }
            }
            else {
                if (donate.getValue()) {
                    Log.configItemSkipped("新村捐赠", "donate", "捐赠次数已攒够、能解锁下一村，本轮不捐");
                }
                if (nextVillage.getValue()) {
                    Log.configItem("新村解锁", "nextVillage", this::unlockNewVillage);
                }
            }

            // 收结余和收经营所得没开关、每轮都跑，合一项「新村收取」，
            // 里头两条任务各报各的；seatsMap 要等收完才拿，顺序和原来一样
            JSONObject[] seatsMap = new JSONObject[1];
            Log.configItem("新村收取", "selfHomeSettle", () -> seatsMap[0] = settleHome(selfHome));
            if (seatsMap[0] != null) {
                sendBack(seatsMap[0]);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "selfHomeHandler err:", t);
            reportException("新村主页异常", t);
        }
    }

    /** 主页两笔收取。@return seatsMap（结构对不上时 null，后面的请走/邀请按原样不跑） */
    private JSONObject settleHome(JSONObject selfHome) {
        try {
            JSONObject astReceivableCoinVO = selfHome.getJSONObject("astReceivableCoinVO");
            settleReceivable(astReceivableCoinVO);

            JSONObject seatsMap = selfHome.getJSONObject("seatsMap");
            settle(seatsMap);
            return seatsMap;
        }
        catch (Throwable t) {
            Log.err(TAG, "settleHome err:", t);
            reportException("新村收取异常", t);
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
                if (MessageUtil.checkResultCode(TAG, jo)) {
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
                Log.record("同步任务🉑新村任务列表");
                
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
                Log.reportTask("收小摊结余", Log.Bucket.SKIPPED);
                return;
            }
            double amount = astReceivableCoinVO.getJSONObject("receivableCoin").getDouble("amount");
            JSONObject jo = new JSONObject(AntStallRpcCall.settleReceivable());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.farm("蚂蚁新村⛪收取小摊结余#获得[" + amount + "木兰币]");
                Log.reportTask("收小摊结余", true);
                // 币数来自主页的待收结余，收取成功才记收益（和收摊那边一个口径）
                addMulanCoin(amount);
            } else {
                Log.reportTask("收小摊结余", false);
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
     * @return 预览过了没有：过了就该邀（请走本身失败原代码也照邀），预览失败/异常不邀
     */
    private boolean sendBack(String billNo, String seatId, String shopId, String shopUserId) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopSendBackPre(billNo, seatId, shopId, shopUserId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("请走小摊::" + seatId, Log.Bucket.FAILED);
                return false;
            }
            JSONObject astPreviewShopSettleVO = jo.getJSONObject("astPreviewShopSettleVO");
            JSONObject income = astPreviewShopSettleVO.getJSONObject("income");
            double amount = income.getDouble("amount");
            jo = new JSONObject(AntStallRpcCall.shopSendBack(seatId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.farm("蚂蚁新村⛪请走[" + UserIdMap.getMaskName(shopUserId) + "]的小摊" + (amount > 0 ? "#获得[" + amount + "木兰币]" : ""));
                Log.reportTask("请走小摊::" + seatId, true);
                // 木兰币数来自请走前的预览，请走成功才记收益（和收摊那边一个口径）
                if (amount > 0) {
                    addMulanCoin(amount);
                }
            } else {
                Log.reportTask("请走小摊::" + seatId, false);
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "sendBack err:", t);
            reportException("请走小摊::" + seatId, t);
            return false;
        }
    }
    
    private synchronized void inviteOpenShop(String seatId) {
        if (inviteOpenShopType.getValue() == InviteOpenShopType.NONE) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.rankInviteOpen());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("邀请摆摊::" + seatId, Log.Bucket.FAILED);
                return;
            }
            
            JSONArray friendRankList = jo.getJSONArray("friendRankList");
            int tried = 0;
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
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        Log.farm("蚂蚁新村⛪邀请[" + UserIdMap.getMaskName(friendUserId) + "]来新村摆摊");
                        Log.reportTask("邀请摆摊::" + seatId, true);
                        return;
                    }
                }
            }
            // 试过的人全被服务端拒了算失败；名单里压根没人可邀才是跳过
            Log.reportTask("邀请摆摊::" + seatId, tried > 0 ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
        }
        catch (Throwable t) {
            Log.err(TAG, "inviteOpenShop err:", t);
            reportException("邀请摆摊::" + seatId, t);
        }
    }

    /** 邀请一个客位：邀请项的一段（两个客位就两段，计数累计在同一项下）。 */
    private void inviteSeat(String seatId) {
        if (inviteOpenShopType.getValue() != InviteOpenShopType.NONE) {
            Log.configItem("新村邀请摆摊", "inviteOpenShopType", () -> inviteOpenShop(seatId));
        }
    }
    
    private void sendBack(JSONObject seatsMap) {
        try {
            for (int i = 1; i <= 2; i++) {
                JSONObject seat = seatsMap.getJSONObject("GUEST_0" + i);
                String seatId = seat.getString("seatId");
                if ("FREE".equals(seat.getString("status"))) {
                    inviteSeat(seatId);
                    continue;
                }
                // 请走小摊 未开启直接跳过（关着不记）
                if (!sendBackShop.getValue()) {
                    continue;
                }
                Boolean[] inviteAfter = new Boolean[1];
                Log.configItem("新村请走小摊", "sendBackShop",
                        () -> inviteAfter[0] = sendBackSeat(seat, seatId));
                if (inviteAfter[0] == null) {
                    break; // 这个客位解析抛了：按原样停下，后面的客位不碰
                }
                if (inviteAfter[0]) {
                    inviteSeat(seatId);
                }
            }
            // 开着却一段都没轮到（客位全空着/全占着）的那项，收尾给句跳过
            if (sendBackShop.getValue()) {
                Log.configItemSkippedIfEmpty("新村请走小摊", "sendBackShop", "两个客位都空着，没有要请走的小摊");
            }
            if (inviteOpenShopType.getValue() != InviteOpenShopType.NONE) {
                Log.configItemSkippedIfEmpty("新村邀请摆摊", "inviteOpenShopType", "没有空出来的客位，本轮没邀请");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "sendBack err:", t);
            reportException("请走小摊异常", t);
        }
    }

    /**
     * 一个占着的客位该不该请走、请走没有，计数记在请走项下。
     * @return true=接着邀人，false=不用邀，null=解析异常（调用方按原样停下后面的客位）
     */
    private Boolean sendBackSeat(JSONObject seat, String seatId) {
        try {
            String rentLastUser = seat.optString("rentLastUser");
            if (StringUtil.isEmpty(rentLastUser)) {
                // 占着却没给摊主，判不了该不该赶
                Log.reportTask("请走小摊::" + seatId, Log.Bucket.SKIPPED);
                return false;
            }
            // 白名单直接跳过
            if (sendBackShopWhiteList.getValue().contains(rentLastUser)) {
                Log.reportTask("请走小摊::" + seatId, Log.Bucket.SKIPPED);
                return false;
            }
            String rentLastBill = seat.getString("rentLastBill");
            String rentLastShop = seat.getString("rentLastShop");
            // 黑名单直接赶走
            if (sendBackShopBlackList.getValue().contains(rentLastUser)) {
                return sendBack(rentLastBill, seatId, rentLastShop, rentLastUser);
            }
            long bizStartTime = seat.getLong("bizStartTime");
            long endTime = bizStartTime + TimeUnit.MINUTES.toMillis(sendBackShopTime.getValue());
            if (System.currentTimeMillis() > endTime) {
                return sendBack(rentLastBill, seatId, rentLastShop, rentLastUser);
            }
            // 还没到请走时间（已蹲点或这轮补蹲点）：时间未到记跳过，和收摊那边同口径
            Log.reportTask("请走小摊::" + seatId, Log.Bucket.SKIPPED);
            String taskId = "SB|" + seatId;
            if (!hasChildTask(taskId)) {
                addChildTask(new ChildModelTask(taskId, "SB", () -> {
                    if (sendBackShop.getValue()) {
                        // 蹲点触发时原轮多半封口了：请走和顺手邀请都记在这项的迟到汇总下，
                        // 不再拆配置项（收摊蹲点顺手摆摊也是这样）
                        if (sendBack(rentLastBill, seatId, rentLastShop, rentLastUser)) {
                            inviteOpenShop(seatId);
                        }
                    }
                }, endTime));
                Log.record("添加蹲点请走⛪在[" + TimeUtil.getCommonDate(endTime) + "]执行");
            }
            return false;
        }
        catch (Throwable t) {
            Log.err(TAG, "sendBack err:", t);
            reportException("请走小摊::" + seatId, t);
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
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        Log.farm("蚂蚁新村⛪收取经营所得#获得[" + settleCoin + "木兰币]");
                        Log.reportTask("收经营所得", true);
                        // 币数来自主页的经营所得，收取成功才记收益
                        addMulanCoin(settleCoin);
                    } else {
                        Log.reportTask("收经营所得", false);
                    }
                } else {
                    // 没攒满、也没过 100 币：留着接着攒
                    Log.reportTask("收经营所得", Log.Bucket.SKIPPED);
                }
            } else {
                Log.reportTask("收经营所得", Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "settle err:", t);
            reportException("收经营所得", t);
        }
    }
    
    private void closeShop() {
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("收摊", Log.Bucket.FAILED);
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
                        Log.reportTask("收摊::" + shopId, closeShop(shopId, rentLastBill, rentLastUser));
                        reported++;
                    }
                    else {
                        // 还没到收摊时间（已蹲点或这轮补蹲点）：时间未到记跳过，不是待处理
                        Log.reportTask("收摊::" + shopId, Log.Bucket.SKIPPED);
                        reported++;
                        String taskId = "SH|" + shopId;
                        if (!hasChildTask(taskId)) {
                            addChildTask(new ChildModelTask(taskId, "SH", () -> {
                                Log.reportTask("收摊::" + shopId, closeShop(shopId, rentLastBill, rentLastUser));
                                TimeUtil.sleep(300L);
                                if (openShopType.getValue() != OpenShopType.NONE) {
                                    openShop();
                                }
                            }, shopTime));
                            Log.record("添加蹲点收摊⛪在[" + TimeUtil.getCommonDate(shopTime) + "]执行");
                        } /*else {
                                addChildTask(new ChildModelTask(taskId, "SH", () -> {
                                    if (stallAutoClose.getValue()) {
                                        shopClose(shopId, rentLastBill, rentLastUser);
                                    }
                                }, shopTime));
                            }*/
                    }
                }
            }
            if (reported == 0) {
                Log.taskSkipped("收摊", "没有正在摆的摊");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "closeShop err:", t);
            reportException("收摊异常", t);
        }
    }
    
    private synchronized void openShop() {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("摆摊", Log.Bucket.FAILED);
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
            rankCoinDonate(shopIds, !shopIds.isEmpty());
        }
        catch (Throwable t) {
            Log.err(TAG, "openShop err:", t);
            reportException("摆摊异常", t);
        }
    }
    
    private void rankCoinDonate(Queue<String> shopIds, boolean hadFreeShop) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.rankCoinDonate());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("摆摊好友查询", Log.Bucket.FAILED);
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
            int reported = friendHomeOpenShop(seats, shopIds);
            if (reported == 0) {
                Log.taskSkipped("摆摊", !hadFreeShop ? "没有空闲的小摊"
                        : seats.isEmpty() ? "名单里没有可摆摊的好友" : "好友新村都没有空位");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "rankCoinDonate err:", t);
            reportException("摆摊异常", t);
        }
    }
    
    private Boolean openShop(String seatId, String userId, String shopId) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopOpen(seatId, userId, shopId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.farm("蚂蚁新村⛪在[" + UserIdMap.getMaskName(userId) + "]的新村摆摊");
                return true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "openShop err:", t);
        }
        return false;
    }
    
    /** @return 上报了几个好友（没空位的好友不算任务，调用方据此给跳过原因） */
    private int friendHomeOpenShop(List<Seat> seats, Queue<String> shopIds) {
        int reported = 0;
        Collections.sort(seats, (e1, e2) -> e2.hot - e1.hot);
        String shopId = null;
        String selfId = UserIdMap.getCurrentUid();
        for (Seat seat : seats) {
            if (shopId == null) {
                shopId = shopIds.poll();
                if (shopId == null) {
                    return reported;
                }
            }
            String userId = seat.userId;
            try {
                JSONObject jo = new JSONObject(AntStallRpcCall.friendHome(userId));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    Log.reportTask("摆摊::" + userId, Log.Bucket.FAILED);
                    return reported + 1;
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
                    Log.reportTask("摆摊::" + userId, opened);
                    reported++;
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
                    Log.reportTask("摆摊::" + userId, Log.Bucket.FAILED);
                    reported++;
                }
            }
        }
        return reported;
    }
    
    /** 收一个摊。木兰币数来自收摊前的预览，收摊成功才记收益。 */
    private boolean closeShop(String shopId, String billNo, String userId) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.shopClosePre(shopId, billNo));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            JSONObject income = jo.getJSONObject("astPreviewShopSettleVO").getJSONObject("income");
            jo = new JSONObject(AntStallRpcCall.shopClose(shopId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                double amount = income.getDouble("amount");
                Log.farm("蚂蚁新村⛪在[" + UserIdMap.getMaskName(userId) + "]的新村收摊#获得[" + amount + "木兰币]");
                addMulanCoin(amount);
                return true;
            }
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
                // RPC 层见 antstall::blockTask 直接回 null、不发请求，这不是查询失败
                Log.taskSkipped("新村任务", "今天新村任务已停（设了只做一次，或系统繁忙）");
                return;
            }
            JSONObject jo = new JSONObject(jostr);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                if (jo.has("errorMessage")) {
                    String errorMessage = jo.optString("errorMessage");
                    //如果出错今天停止兑换
                    if (errorMessage.equals("系统繁忙，请稍后再试。")) {
                        Status.flagToday("antstall::blockTask");
                    }
                }
                Log.reportTask("新村任务查询", Log.Bucket.FAILED);
                return;
            }
            JSONObject signListModel = jo.getJSONObject("signListModel");
            if (signListModel.getBoolean("currentKeySigned")) {
                // 服务端回读 currentKeySigned=true：今日确实已签 → 落当日标记
                Status.flagToday("antstall::signToday");
                Log.reportTask("新村签到", Log.Bucket.SKIPPED);
            } else if (!Status.hasFlagToday("antstall::signToday")) {
                signToday();
            } else {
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
                    Log.farm("新村任务🧾完成[" + title + "]");
                    TimeUtil.sleep(1000);
                }
                receiveTaskAward(taskType, title, key[0], confirmed);
            }
            //为了防止异常，新村任务只做一次
            if (doTaskOnce.getValue()) {
                Status.flagToday("antstall::blockTask");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "taskList err:", t);
            reportException("新村任务异常", t);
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
                    // ReadingDada 自己按「新村答题」报提交结果，这里同键补齐它没报的路
                    // （已答过、拿不到题、选项为空），领奖也按这个键转移
                    key[0] = "新村答题";
                    boolean answered = ReadingDada.answerQuestion(bizInfo);
                    Log.reportTask(key[0], answered);
                    return answered ? 1 : 0;
                case "ANTSTALL_NORMAL_INVITE_REGISTER": {
                    // 邀请新用户注册：需要真实好友，模块只能辅助邀请；没邀请成功就用黑名单兜底
                    boolean invited = inviteRegister.getValue() && inviteRegister();
                    if (inviteRegister.getValue() && !invited) {
                        MessageUtil.MarkTaskBlackList("AntStall", "AntStallTaskList", "新村任务", title);
                    }
                    // 邀请发了还得等好友真注册，算待处理；没开邀请或邀不到人交了黑名单，算跳过
                    Log.reportTask(key[0], invited ? Log.Bucket.PENDING : Log.Bucket.SKIPPED);
                    return 0;
                }
                case "ANTSTALL_P2P_DAILY_SHARER":
                    // 分享助力：需要真人分享给好友，模块没有可执行路径，直接黑名单兜底
                    MessageUtil.MarkTaskBlackList("AntStall", "AntStallTaskList", "新村任务", title);
                    Log.reportTask(key[0], Log.Bucket.SKIPPED);
                    return 0;
                case "ANTSTALL_TASK_taojinbihuanduan": {
                    // 进入淘宝芭芭农场
                    String sceneCode = JsonUtil.getValueByPath(task, "bizInfo.targetUrl").replaceAll(".*sceneCode%3D([^&]+).*", "$1");
                    if (sceneCode.isEmpty()) {
                        Log.reportTask(key[0], Log.Bucket.FAILED);
                        return 0;
                    }
                    JSONObject jo = new JSONObject(AntStallRpcCall.queryCallAppSchema(sceneCode));
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        Log.reportTask(key[0], Log.Bucket.FAILED);
                        return 0;
                    }
                    TimeUtil.sleep(5000);
                    querySelfHome();
                    AntStallRpcCall.taskList();
                    TimeUtil.sleep(5000);
                    // 进农场的动作做了，但没复核任务翻没翻，待下一轮列表确认
                    Log.reportTask(key[0], Log.Bucket.PENDING);
                    return 0;
                }
                case "ANTSTALL_XLIGHT_VARIABLE_AWARD": {
                    //【木兰市集】逛精选好物：xlightPlugin 调起"逛"的行为，再按 eventRewardInfoList 逐个 finish。
                    // 交给 TaskAttemptPolicy 管节流与分类：同一天只试一次，失败不再每轮重复 5 秒等待
                    key[0] = "stall::xlight::" + title;
                    Outcome outcome = TaskAttemptPolicy.handle(key[0], title, null,
                            () -> attemptXlightTask(title), Log::farm,
                            new TaskAttemptPolicy.Site("AntStallTaskList", "新村任务", taskType, "ANTSTALL_TASK",
                                    (k) -> probeStallStatus(taskType))
                                    // 本家值：ANTSTALL_TASK + AST
                                    .withScene("ANTSTALL_TASK").withSource("AST"));
                    return outcome == Outcome.DONE ? 1 : outcome == Outcome.TRIGGERED ? -1 : 0;
                }
                default:
                    // 未识别的 taskType 不再静默跳过（原先 switch 无 default，落到方法末尾 return false，
                    // 调用点直接 continue 且无日志，表现为"列表拿到了却没动作"）：先留痕，再兜底走通用完成接口
                    Log.i("新村任务⚠️未识别类型[" + title + "]#taskType=" + taskType + "，尝试兜底完成");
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
                Log.i(TAG, "taskList.xlightPlugin err:" + jo.optString("resultDesc"));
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
                        Log.i(TAG, "taskList.finish err:" + finishJo.optString("resultDesc"));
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
        if (Status.hasFlagToday("antstall::signToday")) {
            Log.reportTask("新村签到", Log.Bucket.SKIPPED);
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.signToday());
            if (MessageUtil.checkResultCode(TAG, jo)) {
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
                Log.farm("新村任务📅签到#获得[" + signReward + "]");
                Log.reportTask("新村签到", true);
            } else {
                Log.reportTask("新村签到", false);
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
            if (MessageUtil.checkSuccess(TAG, jo)) {
                int incAwardCount = jo.getInt("incAwardCount");
                Log.farm("新村任务🎖️领取[" + title + "]奖励#获得[产速增加" + incAwardCount + "/小时]");
                Log.reportTask(key, true);
                Log.addReward("产速/小时", incAwardCount);
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"（该调用点不拉黑）。
            // 复核确认的没拿到产速数，不编收益
            TimeUtil.sleep(800);
            boolean claimed = TaskAward.confirmReceivedOrBlackList("新村任务🎖️领取",
                    k -> probeStallStatus(taskType), taskType, title, null,
                    msg -> Log.farm(msg));
            Log.reportTask(key, claimed ? Log.Bucket.SUCCESS
                    : confirmed ? Log.Bucket.FAILED : Log.Bucket.PENDING);
        }
        catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
            if (t instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                Log.reportTask(key, confirmed ? Log.Bucket.FAILED : Log.Bucket.PENDING);
            }
        }
    }
    
    private static Boolean finishTask(String taskType, String title) {
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        Outcome outcome = TaskAttemptPolicy.handle("stall::" + taskType, title, null,
                () -> attemptFinishTask(taskType, title), Log::farm,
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
            if (MessageUtil.checkSuccess(TAG, jo)) {
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, "ANTSTALL_TASK")) {
                return Outcome.UNSUPPORTED;
            }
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
                jo -> MessageUtil.checkResultCode(TAG, jo),
                t -> taskType.equals(t.optString("taskType")) ? t.optString("taskStatus") : null);
    }
    
    private Boolean inviteRegister() {
        if (!inviteRegister.getValue()) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.rankInviteRegister());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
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
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.farm("蚂蚁新村⛪邀请[" + UserIdMap.getMaskName(userId) + "]开通新村");
                    return true;
                }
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
                Log.farm("蚂蚁新村⛪[分享助力]");
                return shareId;
            }
            else {
                Log.record("shareP2P err:" + " " + s);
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
        int reported = 0;
        try {
            if (Status.hasFlagToday("stall::shareP2PLimit")) {
                Log.taskSkipped("助力好友", "今天助力他人次数已达上限");
                return;
            }
            Set<String> friendSet = assistFriendList.getValue();
            if (friendSet.isEmpty()) {
                Log.taskSkipped("助力好友", "没选要助力的好友");
                return;
            }
            for (String friendUserId : friendSet) {
                if (!Status.canStallShareP2PToday(friendUserId)) {
                    continue;
                }
                JSONObject jo = new JSONObject(AntStallRpcCall.achieveBeShareP2P(friendUserId));
                TimeUtil.sleep(5000);
                if (MessageUtil.checkSuccess(TAG, jo)) {
                    Log.farm("新村助力🧾助力[" + UserIdMap.getMaskName(friendUserId) + "]成功");
                    Status.stallShareP2PToday(friendUserId);
                    Log.reportTask("助力::" + friendUserId, true);
                    reported++;
                }
                else if (Objects.equals("600000027", jo.getString("code"))) {
                    Status.flagToday("stall::shareP2PLimit");
                    Log.taskSkipped("助力好友", "今天助力他人次数已达上限");
                    return;
                }
                else {
                    Status.flagToday("stall::shareP2PLimit::" + friendUserId);
                    Log.reportTask("助力::" + friendUserId, false);
                    reported++;
                }
                // 600000010 人传人邀请关系不存在
                // 600000015 人传人完成邀请，非法用户
                // 600000031 人传人完成邀请过于频繁
                // 600000027 今日助力他人次数上限
                // 600000028 被助力次数上限
                // 600000029 人传人分享一对一接受邀请达到限制
            }
            if (reported == 0) {
                Log.taskSkipped("助力好友", "选中的好友今天都助力过了");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "assistFriend err:", t);
            reportException("助力好友异常", t);
        }
    }
    
    // 捐赠项目
    private void projectList() {
        if (!canDonateToday()) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.projectList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("捐赠项目查询", Log.Bucket.FAILED);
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
                if (!projectDetail(jo.getString("projectId"))) {
                    break;
                }
            }
            if (reported == 0) {
                // 列表为空、或第一个就不是在线项目（原代码 break 不往后看）
                Log.taskSkipped("捐赠", "没有在线的捐赠项目");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "projectList err:", t);
            reportException("捐赠异常", t);
        }
    }
    
    private Boolean projectDetail(String projectId) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.projectDetail(projectId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("捐赠::" + projectId, Log.Bucket.FAILED);
                return false;
            }
            int currentCoin = jo.getJSONObject("astUserInfoVO").getJSONObject("currentCoin").getInt("cent");
            int donateAmount = jo.getJSONObject("astProjectVO").getJSONObject("jobModel").getJSONObject("donateAmount").getInt("cent");
            if (currentCoin < donateAmount) {
                // 木兰币不够捐这个项目（原代码就此停下，不看后面的）
                Log.reportTask("捐赠::" + projectId, Log.Bucket.SKIPPED);
                return false;
            }
            return projectDonate(projectId);
        }
        catch (Throwable t) {
            Log.err(TAG, "projectDetail err:", t);
            reportException("捐赠::" + projectId, t);
        }
        return false;
    }
    
    private Boolean projectDonate(String projectId) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.projectDonate(projectId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject donateBillVO = jo.getJSONObject("donateBillVO");
                String projectTitle = donateBillVO.getString("projectTitle");
                int donateAmount = donateBillVO.getInt("donateAmount");
                JSONObject astUserVillageVO = jo.getJSONObject("astUserVillageVO");
                Log.farm("公益捐赠❤️[捐木兰币:" + projectTitle + "]#捐赠[" + (donateAmount / 100) + "木兰币]");
                Log.reportTask("捐赠::" + projectId, true);
                // 捐出去的木兰币单列花费（donateAmount 是分），不冒充收益
                Log.addSpending("木兰币", Math.round(donateAmount / 100.0));
                if (canUnlockNewVillage(astUserVillageVO)) {
                    if (nextVillage.getValue()) {
                        // 捐满了顺手解锁：解锁成不成决定还捐不捐下一个，计数记在捐赠项下，
                        // 不嵌套包解锁项（嵌进去配置项层也看不见它）
                        unlockTriedInDonate = true;
                        return unlockNewVillage();
                    }
                    return false;
                }
                return true;
            }
            Log.reportTask("捐赠::" + projectId, Log.Bucket.FAILED);
        }
        catch (Throwable t) {
            Log.err(TAG, "projectDonate err:", t);
            reportException("捐赠::" + projectId, t);
        }
        return false;
    }
    
    /** 今天能不能捐。不能捐的每条路都在这里定论（今天捐过了跳过、查信失败算失败）。 */
    private Boolean canDonateToday() {
        if (Status.hasFlagToday("stall::donate")) {
            Log.taskSkipped("捐赠", "今天已经捐过了");
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.letterList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("捐赠", Log.Bucket.FAILED);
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
            Log.taskSkipped("捐赠", "今天已经捐过了");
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
                Log.reportTask("解锁新村", Log.Bucket.FAILED);
                return false;
            }
            unlocked = true;
            JSONObject jo = querySelfHome();
            if (jo == null) {
                // 解锁请求服务端认了，只是回读主页没拿到：记待处理，不记失败也不假报村名
                Log.reportTask("解锁新村", Log.Bucket.PENDING);
                return false;
            }
            jo = jo.getJSONObject("currentVillage");
            String villageName = jo.getString("villageName");
            String villageDesc = jo.getJSONObject("properties").getString("villageDesc");
            Log.farm("蚂蚁新村⛪解锁[" + villageName + "]#" + villageDesc);
            Log.reportTask("解锁新村", true);
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "unlockNewVillage err:", t);
            if (unlocked && !(t instanceof TaskCancelledException)) {
                Log.reportTask("解锁新村", Log.Bucket.PENDING);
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
            return MessageUtil.checkResultCode(TAG, jo);
        }
        catch (Throwable t) {
            Log.err(TAG, "nextVillage err:", t);
        }
        return false;
    }
    
    private void collectManure() {
        try {
            if (Status.hasFlagToday("stall::queryManureInfo")) {
                    Log.taskSkipped("收肥料", "今天查肥料时系统繁忙，今天不再尝试");
                    return;
            }
            JSONObject jo = new JSONObject(AntStallRpcCall.queryManureInfo());
            if(jo.optString("errorMessage").equals("系统繁忙，请稍后再试。"))
            {
                Log.record("新村queryManureInfo有点黑了，今天不再尝试");
                Status.flagToday("stall::queryManureInfo");
            }
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                // 系统繁忙也是查询失败，这一轮按失败记；今天后面的轮次见标记才走跳过
                Log.reportTask("收肥料", Log.Bucket.FAILED);
                return;
            }
            JSONObject astManureInfoVO = jo.getJSONObject("astManureInfoVO");
            if (astManureInfoVO.optBoolean("hasManure")) {
                int manure = astManureInfoVO.getInt("manure");
                jo = new JSONObject(AntStallRpcCall.collectManure());
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.farm("蚂蚁新村⛪收取[" + manure + "g肥料]");
                    Log.reportTask("收肥料", true);
                    Log.addReward("肥料g", manure);
                } else {
                    Log.reportTask("收肥料", false);
                }
            } else {
                Log.taskSkipped("收肥料", "现在没有可收的肥料");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "collectManure err:", t);
            reportException("收肥料", t);
        }
    }
    
    /** 丢一批（最多 5 条动态）。返回 1=丢了，0=今天次数到上限，-1=失败 */
    private int throwManure(JSONArray dynamicList) {
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.throwManure(dynamicList));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                int income = jo.getInt("income");
                Log.farm("蚂蚁新村⛪一键丢肥料#讨回[" + income + "木兰币]");
                Log.addReward("木兰币", income);
                return 1;
            }
            else if (Objects.equals("B_OVER_LIMIT_COUNT_OF_THROW_FROM", jo.optString("resultCode"))) {
                Status.flagToday("stall::throwManureLimit");
                return 0;
            }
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
        if (Status.hasFlagToday("stall::throwManureLimit")) {
            Log.taskSkipped("丢肥料", "今天丢肥料次数已达上限");
            return;
        }
        int batch = 0;
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.dynamicLoss());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("丢肥料", Log.Bucket.FAILED);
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
                    int thrown = throwManure(dynamicList);
                    batch++;
                    if (thrown == 0) {
                        Log.taskSkipped("丢肥料", "今天丢肥料次数已达上限");
                    } else {
                        Log.reportTask("丢肥料::批次" + batch, thrown > 0);
                    }
                    if (thrown <= 0) {
                        return;
                    }
                    dynamicList = new JSONArray();
                }
            }
            if (dynamicList.length() > 0) {
                int thrown = throwManure(dynamicList);
                batch++;
                if (thrown == 0) {
                    Log.taskSkipped("丢肥料", "今天丢肥料次数已达上限");
                } else {
                    Log.reportTask("丢肥料::批次" + batch, thrown > 0);
                }
            }
            if (batch == 0) {
                Log.taskSkipped("丢肥料", "没有可丢肥料的好友动态");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "throwManure err:", t);
            reportException("丢肥料异常", t);
        }
    }
    
    /**
     * 贴罚单
     */
    private void pasteTicket() {
        if (Status.hasFlagToday("stall::pasteTicketLimit")) {
            Log.taskSkipped("贴罚单", "今日罚单已贴完");
            return;
        }
        int reported = 0;
        try {
            // 兜底：最多处理 50 个好友。服务端若反复返回同一个（或无法贴罚单的）好友，
            // while(true) 会一直空转并不断发起 RPC；达到上限时不置「今日已贴完」标记，剩余额度留待下一轮
            for (int i = 0; i < 50; i++) {
                JSONObject jo = new JSONObject(AntStallRpcCall.nextTicketFriend());
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    Log.reportTask("贴罚单好友查询", Log.Bucket.FAILED);
                    return;
                }
                if (jo.getInt("canPasteTicketCount") == 0) {
                    Log.farm("蚂蚁新村👍今日罚单已贴完");
                    Status.flagToday("stall::pasteTicketLimit");
                    if (reported == 0) {
                        Log.reportTask("贴罚单", Log.Bucket.SKIPPED);
                    }
                    return;
                }
                if (!jo.has("friendUserId")) {
                    Log.taskResult("贴罚单好友查询", false, "服务端说还有罚单却没给好友");
                    return;
                }
                reported += pasteTicket(jo.getString("friendUserId"));
            }
            Log.i(TAG, "pasteTicket 达到单轮上限(50)，本轮停止，剩余额度留待下一轮");
            if (reported == 0) {
                Log.taskSkipped("贴罚单", "转了50个好友都没有可贴的摊");
            } else {
                Log.taskPending("贴罚单剩余", "本轮转满50个好友，剩余额度下一轮再贴");
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "pasteTicket err:", th);
            reportException("贴罚单异常", th);
        }
    }
    
    /** @return 这个好友上报了几个摊（不在名单里、没超时的摊都不算任务） */
    private int pasteTicket(String friendUserId) {
        boolean isStallTicket = pasteTicketList.getValue().contains(friendUserId);
        if (pasteTicketType.getValue() != PasteTicketType.TICKET) {
            isStallTicket = !isStallTicket;
        }
        if (!isStallTicket) {
            return 0;
        }
        int reported = 0;
        try {
            JSONObject jo = new JSONObject(AntStallRpcCall.friendHome(friendUserId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("贴罚单::" + friendUserId, Log.Bucket.FAILED);
                return 1;
            }
            JSONObject seatsMap = jo.getJSONObject("seatsMap");
            for (int i = 1; i <= 2; i++) {
                jo = seatsMap.getJSONObject("GUEST_0" + i);
                if (jo.getBoolean("canOpenShop") || !jo.getBoolean("overTicketProtection")) {
                    continue;
                }
                String seatId = jo.getString("seatId");
                jo = new JSONObject(AntStallRpcCall.pasteTicket(jo.getString("rentLastBill"), seatId, jo.getString("rentLastShop"), jo.getString("rentLastUser"), jo.getString("userId")));
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    double amount = jo.getJSONObject("pasteIncome").getDouble("amount");
                    Log.farm("蚂蚁新村⚠️在[" + UserIdMap.getMaskName(friendUserId) + "]的新村贴罚单#获得[" + amount + "木兰币]");
                    Log.reportTask("贴罚单::" + friendUserId + "::" + seatId, true);
                    addMulanCoin(amount);
                } else {
                    Log.reportTask("贴罚单::" + friendUserId + "::" + seatId, false);
                }
                reported++;
                TimeUtil.sleep(1000);
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "pasteTicket err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                Log.reportTask("贴罚单::" + friendUserId, Log.Bucket.FAILED);
                reported++;
            }
        }
        return reported;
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