package io.github.aw1y2z.sesame.model.task.antOrchard;

import android.util.Base64;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

public class AntOrchardRpcCall {

    private static final String VERSION = "20250812.01";

    public static String orchardIndex() {
        return ApplicationHook.requestString("com.alipay.antfarm.orchardIndex", "[{\"inHomepage\":\"true\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String mowGrassInfo() {
        return ApplicationHook.requestString("com.alipay.antorchard.mowGrassInfo", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"showRanking\":true,\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String batchHireAnimalRecommend(String orchardUserId) {
        return ApplicationHook.requestString("com.alipay.antorchard.batchHireAnimalRecommend", "[{\"orchardUserId\":\"" + orchardUserId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"sceneType\":\"weed\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String batchHireAnimal(List<String> recommendGroupList) {
        return ApplicationHook.requestString("com.alipay.antorchard.batchHireAnimal", "[{\"recommendGroupList\":[" + String.join(",", recommendGroupList) + "],\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"sceneType\":\"weed\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String extraInfoGet() {
        return ApplicationHook.requestString("com.alipay.antorchard.extraInfoGet", "[{\"from\":\"entry\",\"requestType\":\"NORMAL\",\"sceneCode\":\"FUGUO\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String extraInfoSet() {
        return ApplicationHook.requestString("com.alipay.antorchard.extraInfoSet", "[{\"bizCode\":\"fertilizerPacket\",\"bizParam\":{\"action\":\"queryCollectFertilizerPacket\"},\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String querySubplotsActivity(String treeLevel) {
        return ApplicationHook.requestString("com.alipay.antorchard.querySubplotsActivity", "[{\"activityType\":[\"WISH\",\"BATTLE\",\"HELP_FARMER\",\"DEFOLIATION\",\"CAMP_TAKEOVER\"],\"inHomepage\":false,\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\"," + "\"source" + "\":\"ch_appcenter__chsub_9patch\",\"treeLevel\":\"" + treeLevel + "\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String triggerSubplotsActivity(String activityId, String activityType, String optionKey) {
        return ApplicationHook.requestString("com.alipay.antorchard.triggerSubplotsActivity", "[{\"activityId\":\"" + activityId + "\",\"activityType\":\"" + activityType + "\",\"optionKey\":\"" + optionKey + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\"," + "\"source" + "\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String receiveOrchardRights(String activityId, String activityType) {
        return ApplicationHook.requestString("com.alipay.antorchard.receiveOrchardRights", "[{\"activityId\":\"" + activityId + "\",\"activityType\":\"" + activityType + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    /* 七日礼包 */
    public static String drawLottery() {
        return ApplicationHook.requestString("com.alipay.antorchard.drawLottery", "[{\"lotteryScene\":\"receiveLotteryPlus\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String orchardSyncIndex() {
        return ApplicationHook.requestString("com.alipay.antorchard.orchardSyncIndex", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"syncIndexTypes\":\"QUERY_MAIN_ACCOUNT_INFO\",\"version\":\"" + VERSION + "\"}]");
    }

    /**
     * 施肥。{@code plantScene} 必须是当前已切换到的场景（{@code main}/{@code yeb}）：
     * 报文里声明成别的场景，服务端会回 P03「平行场景信息异常」，余额宝(摇钱树)场景就施肥失败。
     */
    public static String orchardSpreadManure(String plantScene, Boolean useBatchSpread, String wua) {
        String useBatchSpreadStr = Boolean.TRUE.equals(useBatchSpread) ? "true" : "false";
        String scene = (plantScene == null || plantScene.isEmpty()) ? "main" : plantScene;
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSpreadManure", "[{\"plantScene\":\"" + scene + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"useBatchSpread\":" + useBatchSpreadStr + ",\"version\":\"" + VERSION + "\",\"wua\":\"" + (wua != null ? wua : "") + "\"}]");
    }

    public static String receiveTaskAward(String sceneCode, String taskType) {
        return ApplicationHook.requestString("com.alipay.antiep.receiveTaskAward", "[{\"ignoreLimit\":false,\"requestType\":\"NORMAL\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"ch_appcenter__chsub_9patch\",\"taskType\":\"" + taskType + "\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String orchardListTask() {
        // 0.1882 P2-1：照 XR za [60] + 午夜抓包补齐四字段；version 改 F() 的 20261022.01；
        // source 不再写死 9patch——照 za 的 p 表轮换（见 nextListSource）。
        String args = "[{\"enableSwitchSceneList\":[\"main\",\"yeb\"],\"enableTeamType\":[\"help\",\"team\"],\"addWidget\":false,\"hasYebActivityEntrance\":true,\"plantHiddenMMC\":\"false\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"" + nextListSource() + "\",\"version\":\"" + LIST_TASK_VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardListTask", args);
    }

    /** orchardListTask 的 version：XR 侧 F() 的统一版本（finishTask/triggerTbTask 同款）。 */
    private static final String LIST_TASK_VERSION = "20261022.01";

    /**
     * orchardListTask 的 source 轮换（XR za [60] / _eval_ 行 467–495）：
     * p = [zhifujianglizhitiao1000, wodekuaidi, senlinluoye, gonggexiguan, xianyu]，
     * 每拉一次取一个当日未用过的，用完则随机（照 za：r 用完取随机）。
     * sceneCode 恒为 ORCHARD（F 默认值），轮换的是 source——报告初版“sceneCode 轮换”是错的。
     */
    private static final String[] LIST_SOURCES = {
            "zhifujianglizhitiao1000", "wodekuaidi", "senlinluoye", "gonggexiguan", "xianyu"
    };
    private static String listSourceDate = "";
    private static final Set<String> listSourcesUsedToday = new HashSet<>();

    private static synchronized String nextListSource() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (!today.equals(listSourceDate)) {
            listSourceDate = today;
            listSourcesUsedToday.clear();
        }
        for (String s : LIST_SOURCES) {
            if (!listSourcesUsedToday.contains(s)) {
                listSourcesUsedToday.add(s);
                return s;
            }
        }
        String s = LIST_SOURCES[(int) (Math.random() * LIST_SOURCES.length)];
        listSourcesUsedToday.add(s);
        return s;
    }

    public static String orchardSign() {
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSign", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"signScene\":\"ANTFARM_ORCHARD_SIGN_V2\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    /** finishTask 完成上报专用 source/version（0.1868，照 XR 成功请求）：
     * 共用 VERSION 不改——那是全模块其它 RPC 的版本，只改 finishTask 这两个字段。 */
    private static final String FINISH_TASK_SOURCE = "ch_appcenter__chsub_commonapp";
    private static final String FINISH_TASK_VERSION = "20261022.01";

    public static String finishTask(String sceneCode, String taskType) {
        String userId = UserIdMap.getCurrentUid();
        String args = "[{\"outBizNo\":\"" + userId + System.currentTimeMillis() + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + FINISH_TASK_SOURCE + "\",\"taskType\":\"" + taskType + "\",\"userId\":\"" + userId + "\",\"version\":\"" + FINISH_TASK_VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.finishTask", args);
    }

    /**
     * 按 bizKey 完成任务（{@code com.alipay.antfarm.doFarmTask}）。
     * <p>乐园游戏类任务（taskId 形如 {@code ORCHARD_NCLY_*}、groupId {@code ORCHARD_NCLY_GAME_IAA} 等）
     * 服务端拒绝 {@code com.alipay.antiep.finishTask}（400000040 不支持rpc调用），与庄园抽抽乐同型；
     * 庄园的正解就是这条接口（2026-09-22 实测 cclyx / ipccl 前缀的游戏任务走它全部成功）。
     */
    public static String doFarmTask(String bizKey, String taskSceneCode) {
        // 另一种实现方案 payload 只剩一份实现，见 TaskAlternative.request（version 沿用本模块的 VERSION）。
        // 场景码必须传本模组的 ORCHARD：兜底默认是庄园的 ANTFARM，会被判"场景不合法"
        return TaskAlternative.request(bizKey, taskSceneCode, VERSION, "ORCHARD");
    }

    public static String triggerTbTask(String taskId, String taskPlantType) {
        // 0.1882 P2-3：照 XR U 的 triggerTbTask（F() 默认）：source 改 commonapp、
        // version 改 20261022.01（mod 原 9patch/20250812.01 已验证可领奖，低优先级对齐）。
        return ApplicationHook.requestString("com.alipay.antfarm.triggerTbTask", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"" + FINISH_TASK_SOURCE + "\",\"taskId\":\"" + taskId + "\",\"taskPlantType\":\"" + taskPlantType + "\",\"version\":\"" + FINISH_TASK_VERSION + "\"}]");
    }

    public static String orchardSeedList() {
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSeedList", "[{\"from\":\"SEED_LIST\",\"page\":0,\"pvuuid\":\"" + System.currentTimeMillis() + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcollect__chsub_my-recentlyUsed\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String orchardSelectSeed(String seedCode) {
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSelectSeed", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"seedCode\":\"" + seedCode + "\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    /* 砸金蛋 */
    public static String queryGameCenter() {
        return ApplicationHook.requestString("com.alipay.antorchard.queryGameCenter", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String noticeGame(String appId) {
        return ApplicationHook.requestString("com.alipay.antorchard.noticeGame", "[{\"appId\":\"" + appId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String submitUserAction(String gameId) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.submitUserAction", "[{\"actionCode\":\"enterGame\",\"gameId\":\"" + gameId + "\",\"paladinxVersion\":\"2.0.13\",\"source\":\"gameFramework\"}]");
    }

    public static String submitUserPlayDurationAction(String gameAppId, String source) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.submitUserPlayDurationAction", "[{\"gameAppId\":\"" + gameAppId + "\",\"playTime\":32,\"source\":\"" + source + "\",\"statisticTag\":\"\"}]");
    }

    public static String smashedGoldenEgg() {
        return ApplicationHook.requestString("com.alipay.antorchard.smashedGoldenEgg", "[{\"requestType\":\"NORMAL\",\"seneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    /* 助力好友 */
    public static String achieveBeShareP2P(String friendUserId) {
        String shareId = Base64.encodeToString((friendUserId + "-" + RandomUtil.getRandom(5) + "ANTFARM_ORCHARD_SHARE_P2P").getBytes(), Base64.NO_WRAP);
        String args = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM_ORCHARD_SHARE_P2P\",\"shareId\":\"" + shareId + "\",\"source\":\"share\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.achieveBeShareP2P", args);
    }

    public static String switchPlantScene(String sceneName) {
        return ApplicationHook.requestString("com.alipay.antorchard.switchPlantScene", "[{\"plantScene\":\"" + StringUtil.escapeJson(sceneName) + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ANTFARM_ORCHARD\"}]");
    }

    public static String choosePrize(String orderId) {
        return ApplicationHook.requestString("com.alipay.antfarmlite.choosePrize", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"sendOrderId\":\"" + orderId + "\",\"source\":\"ANTFARM_ORCHARD\"}]");
    }

    public static String yebPlantSceneRevenuePage() {
        // gamecenteruprod 系列接口不吃 sceneCode（那是 antorchard 系列的参数），传 ORCHARD 会被服务端
        // 判为 error 3000「系统出错」；同系列的 queryPointBallList 用极简参数即可
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.yebPlantSceneRevenuePage", "[{}]");
    }

    public static String triggerYebMoneyTree() {
        return ApplicationHook.requestString("com.alipay.yebbffweb.needle.yebHome.moneyTree.trigger", "[{\"sceneType\":\"default\",\"type\":\"trigger\"}]");
    }

    /**
     * 领取回访奖励
     */
    public static String receiveOrchardVisitAward() {
        // 2026-09-22 抓包（logs/chk_orchard 14:20:10）：官方报文带 diversionSource=DEFAULT；
        // 缺这个字段服务端回 102「参数异常」（模块 14:23 实测命中）
        return ApplicationHook.requestString("com.alipay.antorchard.receiveOrchardVisitAward", "[{\"diversionSource\":\"DEFAULT\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }


    public static String queryOptionalPlay() {
        String args1 = "[{\"bizType\":\"ANTORCHARD\",\"commonDegradeFilterRequest\":{\"appMode\":\"normal\",\"deviceLevel\":\"high\",\"initialized\":true,\"platform\":\"Android\",\"unityDeviceLevel\":\"high\"},\"playTypeList\":[\"TASK_TRIGGER\",\"TOP_UP_COUPON\"],\"recentAppRecordList\":[],\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.charitygamecenter.queryOptionalPlay", args1);
    }

    public static String receiveTaskAwardantorchard(int awardCountForReceive, String sceneCode, String taskType) {
        String args1 = "[{\"awardCountForReceive\":" + awardCountForReceive + ",\"ignoreLimit\":true,\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + taskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantorchard", args1);
    }

    /* ============ 农场抽抽乐（阿肥寻宝记 / 农场抽抽乐普通版） ============ */

    /**
     * 农场抽抽乐-进入/查询活动
     */
    public static String enterDrawActivityantorchard(String activityId, String sceneCode, String source) {
        String args = "[{\"activityId\":\"" + activityId + "\",\"context\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + source + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiepdrawprod.enterDrawActivityantorchard", args);
    }

    /**
     * 农场抽抽乐-请求任务列表
     */
    public static String listTaskantorchard(String sceneCode, String source) {
        String args = "[{\"extend\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + source + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.listTaskantorchard", args);
    }

    /**
     * 农场抽抽乐-领取任务奖励（与 {@link #receiveTaskAwardantorchard} 区分：抽抽乐场景无 awardCountForReceive 字段）
     */
    public static String receiveDrawTaskAwardantorchard(String sceneCode, String taskType) {
        String args = "[{\"ignoreLimit\":true,\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + taskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantorchard", args);
    }

    /**
     * 农场抽抽乐-抽奖
     */
    public static String drawantorchard(String activityId, String sceneCode, String source, String userId) {
        String args = "[{\"activityId\":\"" + activityId + "\",\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + source + "\",\"userId\":\"" + userId + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiepdrawprod.drawantorchard", args);
    }

    /**
     * 农场抽抽乐-同步抽奖次数
     */
    public static String drawSyncantorchard(String activityId, String source) {
        String args = "[{\"activityId\":\"" + activityId + "\",\"context\":{\"appMode\":\"INT\"},\"requestType\":\"RPC\",\"sceneCode\":\"ANTORCHARD_DRAW_TIMES\",\"source\":\"" + source + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiepdrawprod.drawSyncantorchard", args);
    }

    /**
     * 农场抽抽乐-完成任务（小游戏/广告等 TODO 任务，尝试自动完成，失败由调用方拉黑）
     * 与 listTaskantorchard 同 facade(antieptask)。
     * <p>0.1882 P1-3：体对齐 XR Bb [110] + 午夜抓包实证（2 条 XR 真实包均 success:true）：
     * 去掉 requestType，outBizNo 改 taskType+时间戳+8 位随机串、无 {@code _} 分隔。
     * mod 旧体（requestType RPC + {@code _} 分隔）的成功率无法证实——farm.log 3 条完成行
     * 两条腿记同一行、runtime log 无记录，无法归因；以 XR 实证为准对齐。
     */
    public static String finishTaskantorchard(String taskType, String sceneCode) {
        String taskTypeRandom = taskType + System.currentTimeMillis() + RandomUtil.getRandomString(8);
        String requestData = "[{\"outBizNo\":\"" + taskTypeRandom + "\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + taskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.finishTaskantorchard", requestData);
    }

    /**
     * tb 形 finishTaskantorchard（金豆/矿工/财运签执行器 tb [90] 行 436–508）：
     * body = finishBusinessInfo.bizType + outBizNo(userId+时间戳) + X(bizType)。
     * bizType 只取 'MASTER' / 'ZHIMA'（pa 循环变量；'babafarm' 只是 X 的 source 默认值，
     * 从未作为 tb 的 arg1 出现）。
     */
    public static String finishTaskantorchardTb(String taskType, String sceneCode, String bizType) {
        String userId = UserIdMap.getCurrentUid();
        String requestData = "[{\"finishBusinessInfo\":{\"bizType\":\"" + bizType + "\"},\"outBizNo\":\"" + userId + System.currentTimeMillis() + "\",\"sceneCode\":\"" + sceneCode + "\",\"taskType\":\"" + taskType + "\",\"bizType\":\"" + bizType + "\",\"source\":\"babafarm\",\"version\":\"20260901.01\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.finishTaskantorchard", requestData);
    }

    /**
     * TAB3 prize.trigger（XR U [61] 行 261–306）：除 contentId=taskId 外全写死。
     */
    public static String prizeTrigger(String taskId) {
        String args = "[{\"activityType\":\"antorchard\",\"seriesId\":\"\",\"contentId\":\"" + taskId + "\"}]";
        return ApplicationHook.requestString("alipay.content.cntactivitymodule.activity.prize.trigger", args);
    }

    /**
     * adtask task.finish（xa [69] 与 tb-spmExtend [90] 行 125–204 共用）：
     * bizId 取广告活动 id，extendInfo 由调用方按 XR 传——xa 传
     * {@code {"multiStageRewardCount":"1"}}，tb-spmExtend 传 {@code {}}。
     */
    public static String adtaskTaskFinish(String bizId, String extendInfoJson) {
        String args = "[{\"bizId\":\"" + bizId + "\",\"extendInfo\":" + extendInfoJson + "}]";
        return ApplicationHook.requestString("com.alipay.adtask.biz.mobilegw.service.task.finish", args);
    }

    /**
     * Ga：orchardIndexDelivery（XR [79] + 午夜抓包实证：inTeam/teamType 等全写死，F() 默认）。
     */
    public static String orchardIndexDelivery() {
        String args = "[{\"commonDegradeResult\":{\"deviceLevel\":\"high\",\"resultReason\":0,\"resultType\":0},\"enableTeamType\":[\"team\"],\"inTeam\":true,\"teamPositionSwitch\":true,\"teamType\":\"team\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]";
        return ApplicationHook.requestString("com.alipay.antorchard.orchardIndexDelivery", args);
    }

    /**
     * Ha：indexFeeds（XR [113] + 午夜抓包实证：pageNum 运行时，resultType=0，F() 默认）。
     */
    public static String indexFeeds(int pageNum) {
        String args = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\",\"pageNum\":" + pageNum + ",\"resultType\":0}]";
        return ApplicationHook.requestString("com.alipay.antorchard.indexFeeds", args);
    }

    /**
     * Fa：orchardLazyIndex（XR [114] + 午夜抓包实证：appMode/currentPlantScene/diversionSource/
     * hasWaitExchange 全写死，F() 默认）。
     */
    public static String orchardLazyIndex() {
        String args = "[{\"appMode\":\"normal\",\"canAddHome\":true,\"currentPlantScene\":\"main\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\",\"diversionSource\":\"DEFAULT\",\"hasWaitExchange\":true}]";
        return ApplicationHook.requestString("com.alipay.antorchard.orchardLazyIndex", args);
    }

    /**
     * 悬浮球 consult（GameTask.js ib [416]）：body = {"passThrough": &lt;解码后的 JSON 对象&gt;,
     * "source": chInfo}。passThrough 由调用方把 URL 里的 channelTaskPassThrough 解码后原样传入。
     */
    public static String floatingBallConsult(String passThroughJson, String chInfo) {
        try {
            JSONObject args = new JSONObject();
            args.put("passThrough", new JSONObject(passThroughJson));
            args.put("source", chInfo == null ? "" : chInfo);
            return ApplicationHook.requestString(
                    "com.alipay.gamecenteruprod.biz.rpc.channeltask.floatingball.consult",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 悬浮球 complete（GameTask.js ib [416]）：与 consult 同体；仅当 consult 响应里有
     * data.floatingBallVO 时才调。
     */
    public static String floatingBallComplete(String passThroughJson, String chInfo) {
        try {
            JSONObject args = new JSONObject();
            args.put("passThrough", new JSONObject(passThroughJson));
            args.put("source", chInfo == null ? "" : chInfo);
            return ApplicationHook.requestString(
                    "com.alipay.gamecenteruprod.biz.rpc.channeltask.floatingball.complete",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 农场抽抽乐-完成任务（互备腿：基于抓包证据，果园任务完成走 com.alipay.antiep.finishTask，NORMAL+userId+version 格式）
     */
    public static String finishTaskantorchardV2(String taskType, String sceneCode, String userId) {
        String outBizNo = userId + System.currentTimeMillis();
        String requestData = "[{\"outBizNo\":\"" + outBizNo + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + taskType + "\",\"userId\":\"" + userId + "\",\"version\":\"20250812.01\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.finishTask", requestData);
    }


    /**
     * 带参数的 orchardSyncIndex（适配第二个文件中的调用）
     * 注意：这里参数被忽略，调用无参版本
     */
    public static String orchardSyncIndex(String param) {
        return orchardSyncIndex();
    }

}