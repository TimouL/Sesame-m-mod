package io.github.aw1y2z.sesame.model.task.antSesameCredit;

import org.json.JSONArray;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 芝麻信用 RPC（从 AntMemberRpcCall 原样移入：芝麻粒领取 / 攒芝麻分进度 / 芝麻树）。
 * <p>方法名、参数、请求体与原版一致，只换了所属类；AntMember 侧已删除这些方法。
 */
public class AntSesameCreditRpcCall {

    /**
     * 查询可收取的芝麻粒
     *
     * @return 结果
     */
    public static String queryCreditFeedback() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.queryCreditFeedback", "[{\"queryPotential\":false,\"size\":20,\"status\":\"UNCLAIMED\"}]");
    }

    /**
     * 芝麻信用首页
     *
     * @return 结果
     */
    public static String queryHome() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryHome",
                "[{\"invokeSource\":\"zmHome\",\"miniZmGrayInside\":\"\",\"version\":\"week\"}]");
    }

    /**
     * 查询芝麻分进度任务列表
     * <p>0.1988（P0-2 附带 D-8）：体按 XR GrowthTask.js [7] 全量——guideBehaviorId 是 chechan
     * （不是 yuebao_7d），另补 creditIdentityVersion/growthAiVersion/hitExperiment/jumpSource/
     * newSpecialRecommend（实包 clone-1203-1122 #444 原样）。
     * @return RPC响应
     */
    public static String queryGrowthBehaviorToDoList() {
        String requestData = "[{\"creditIdentityVersion\":\"V5\",\"growthAiVersion\":\"V1\",\"guideBehaviorId\":\"chechan\",\"hitExperiment\":true,\"invokeVersion\":\"1.0.2025.10.27\",\"jumpSource\":\"CREDIT_IDENTITY\",\"newSpecialRecommend\":true,\"switchNewPage\":true}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.queryToDoList", requestData);
    }

    /**
     * 接受/开启一个行为任务
     * @param behaviorId 任务ID
     * @return RPC响应
     */
    public static String openBehaviorCollect(String behaviorId) {
        String requestData = "[{\"behaviorId\":\"" + behaviorId + "\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.openBehaviorCollect", requestData);
    }

    /**
     * 查询视频答题的题目信息
     * @return RPC响应
     */
    public static String queryDailyQuiz(String behaviorId) {
        String requestData = "[{\"behaviorId\":\""+behaviorId+"\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.queryDailyQuiz", requestData);
    }

    /**
     * 提交视频答题的答案
     * @param bizDate 从queryDailyQuiz获取的bizDate
     * @param questionId 问题ID
     * @param answerId 选择的答案ID
     * @return RPC响应
     */
    public static String pushDailyQuizAnswer(String behaviorId,long bizDate,String answerId, String questionId, String answerStatus) {
        String extInfo = "{\"answerId\":\"" + answerId + "\",\"answerStatus\":\""+answerStatus+"\",\"questionId\":\"" + questionId + "\"}";
        String requestData = "[{\"behaviorId\":\""+behaviorId+"\",\"bizDate\":" + bizDate + ",\"extInfo\":" + extInfo + "}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.pushDailyTask", requestData);
    }

    /**
     * 查询当前可领取的进度球
     * <p>0.1988（P0-2）：体按 XR GrowthTask.js [7]——补 channelCode:"" 与 hitExperiment:true
     * （实包 midnight-1203 #185 原样；线格式 [{...}] 包裹不动）。
     * @return RPC响应
     */
    public static String queryScoreProgress() {
        String requestData = "[{\"channelCode\":\"\",\"hitExperiment\":true,\"needTotalProcess\":\"TRUE\",\"queryGuideInfo\":true,\"switchNewPage\":true}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryScoreProgress", requestData);
    }

    /**
     * 收集一个或多个进度球
     * <p>0.1988（P0-2 附带 D-9）：体按 XR GrowthTask.js [7] + 实包 midnight-1203 #186 原样——
     * ballIdList 为空数组，ID 全进 newProgressBallIds，另带 hitExperiment:true。
     * ID 在回包里是字符串，XR 用 join(',') 拼成不带引号的裸数字；这里逐个 optString 手拼，
     * 不用 JSONArray.join（它会给字符串加引号，与实包不符）。
     * @param newProgressBallIds queryScoreProgress 顶层 newProgressBallIds 数组
     * @return RPC响应
     */
    public static String collectProgressBall(JSONArray newProgressBallIds) {
        if (newProgressBallIds == null || newProgressBallIds.length() == 0) {
            return "{\"success\":false, \"resultView\":\"newProgressBallIds为空\"}";
        }
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < newProgressBallIds.length(); i++) {
            if (ids.length() > 0) {
                ids.append(',');
            }
            ids.append(newProgressBallIds.optString(i));
        }
        String requestData = "[{\"ballIdList\":[],\"hitExperiment\":true,\"newProgressBallIds\":[" + ids + "]}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.collectProgressBall", requestData);
    }

    public static String collectCreditFeedback(String creditFeedbackId) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.collectCreditFeedback", "[{\"collectAll\":false,\"creditFeedbackId\":\"" + creditFeedbackId + "\",\"status\":\"UNCLAIMED\"}]");
    }

    /**
     * 芝麻签到 - 通用完成接口（芝麻粒/炼金等）
     * 对应: com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask
     *
     * @param checkInDate yyyyMMdd
     * @param sceneCode   "zml" 对应芝麻粒福利签到, "alchemy" 对应芝麻炼金签到
     */
    public static String zmCheckInCompleteTask(String checkInDate, String sceneCode) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask", "[{\"checkInDate\":\"" + checkInDate + "\",\"sceneCode\":\"" + sceneCode + "\"}]");
    }

    /**
     * 获取芝麻信用任务列表。
     * <p>D-7（XR SesameSeeds.js 函数 L）：主列表 queryListV3 不是空体，XR 发 11 字段满参
     * （chInfo ch_zhimahome__chsub_zml_doudi、sceneCode DAILY_MUST_DO_CARD、version new，
     * 另 deliverStatus/supportRewardLJCS/searchGuidePopFlag/searchShareAssistTask/
     * searchAddToHomeTask/supportJumpAuth/searchSubscribeTask/deliveryTemplateId）。
     * mod 原先发 [{}] 空体；gr/F 发 9 字段（缺 supportRewardLJCS、supportJumpAuth）。
     * 本方法只给主列表用（初始化、主列表拉取、回读刷新），炼金拉列表走 alchemyQueryTasks。
     */
    public static String CreditAccumulateStrategyRpcManager() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3", "[{\"deliverStatus\":\"\",\"supportRewardLJCS\":true,\"searchGuidePopFlag\":true,\"searchShareAssistTask\":true,\"searchAddToHomeTask\":true,\"supportJumpAuth\":true,\"searchSubscribeTask\":true,\"deliveryTemplateId\":\"\",\"chInfo\":\"ch_zhimahome__chsub_zml_doudi\",\"sceneCode\":\"DAILY_MUST_DO_CARD\",\"version\":\"new\"}]");
    }

    /**
     * 芝麻信用领取任务
     * <p>D-5（XR SesameSeeds.js）：XR 的 join 带“炼金”开关——主列表加入不写
     * sceneCode，炼金页加入追加 ,"sceneCode":"alchemy"。mod 原先两路都写
     * sceneCode:"zml"，与 XR 两处都不符；gr 无 sceneCode（对），F 写 zml（同错）。</p>
     *
     * @param alchemy 炼金页加入时为 true（追加 sceneCode alchemy），主列表加入时为 false（不写 sceneCode）
     */
    public static String joinSesameTask(String taskTemplateId, boolean alchemy) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.joinActivity", "[{\"chInfo\":\"seasameList\",\"joinFromOuter\":false,\"templateId\":\"" + taskTemplateId + "\"" + (alchemy ? ",\"sceneCode\":\"alchemy\"" : "") + "}]");
    }

    /**
     * 芝麻信用 pushActivity：须带 recordId 推完记录；extCheck 通常传空。
     */
    public static String finishSesameTask(String recordId, String extCheck) {
        String body = StringUtil.isEmpty(extCheck)
                ? "[{\"recordId\":\"" + recordId + "\"}]"
                : "[{\"promiseActivityExtCheck\":\"" + extCheck + "\",\"recordId\":\"" + recordId + "\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.pushActivity", body);
    }

    /**
     * 芝麻粒 zml_eduka_renwu 跳转回告（XR SesameSeeds.js N [12] 原样）：
     * MsgBroker 发 isClick 消息，成功即判完成，不走 handleTask/push。
     */
    public static String msgBrokerZhimaliClick() {
        return ApplicationHook.requestString("com.alipay.creditquatacard.biz.rpc.msgbroker.MsgBrokerMessageRpcManager.sendMessage",
                "[{\"bizAction\":\"zhimali\",\"messageContent\":{\"isClick\":\"Y\"}}]");
    }

    /**
     * 无模板广告任务完成（XR SesameSeeds.js O [14] 原样）：
     * bizId 取 logExtMap.bizId 或 adTaskBizId。
     */
    public static String adTaskFinish(String bizId) {
        return ApplicationHook.requestString("com.alipay.adtask.biz.mobilegw.service.task.finish",
                "[{\"bizId\":\"" + bizId + "\",\"extendInfo\":{}}]");
    }

    /**
     * 一键收取芝麻粒
     */
    public static String collectAllCreditFeedback() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.collectCreditFeedback", "[{\"collectAll\":true,\"status\":\"UNCLAIMED\"}]");
    }

    public static String alchemyQueryCheckIn(String scenecode) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists", "[{\"sceneCode\":\"" + scenecode + "\",\"version\":\"2025-10-22\"}]");
    }

    /**
     * 获取芝麻信用任务列表
     */
    public static String queryAvailableSesameTask() {
        String requestData = "[{\"chInfo\":\"ch_zmxy_zmlsy__chsub_zmsy_jingangwei_lianjin\",\"deliverStatus\":\"\",\"deliveryTemplateId\":\"\",\"sceneCode\":\"DAILY_MUST_DO_CARD\",\"searchGuidePopFlag\":true,\"searchSubscribeTask\":true,\"version\":\"new\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3", requestData);
    }

    /**
     * 查询「最近一次操作任务」：join 被 {@code PROMISE_HAS_PROCESSING_TEMPLATE}（存在进行中的生活记录）拒绝时，
     * 用它取回那条记录的 {@code recordId} 继续推完。
     */
    public static String queryLastOperateTask() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryLastOperateTask", "[{\"version\":\"new\"}]");
    }

    /**
     * 芝麻树通用触发器
     * @param operation 操作类型
     * @param extInfoJson 额外信息JSON字符串
     * @return RPC响应
     */
    private static String sesameTreeTrigger(String operation, String extInfoJson) {
        String playInfo = "SwbtxJSo8OOUrymAU%2FHnY2jyFRc%2BkCJ3";
        String refer = "https://render.alipay.com/p/yuyan/180020010001269849/zmTree.html?caprMode=sync&chInfo=ch_zmzlzms__chsub_zlsy_icon";
        String requestData = String.format("[{\"operation\":\"%s\",\"playInfo\":\"%s\",\"refer\":\"%s\",\"extInfo\":%s}]",
                operation, playInfo, refer, extInfoJson);
        String resp = ApplicationHook.requestString("alipay.promoprod.play.trigger", requestData);
        // XR w() [12]：errorCode=20030303 记「四同功能已关闭」；存值映射无法证实，只记日志（D-11 已定）
        if (resp != null && resp.contains("\"20030303\"")) {
            io.github.aw1y2z.sesame.util.Log.other("芝麻树🌳四同功能已关闭");
        }
        return resp;
    }

    /**
     * 兑换芝麻树奖品（0.1852；参数照 XR 芝麻树.js 备份 function [8]，只接已证实的参数）。
     * operation=ZHIMA_TREE_PLAY_PRIZE_RECEIVE，extInfo 带 campId/prizeId/treeCode=ZHIMA_TREE。
     * 复用芝麻树通用触发器（同 playInfo/refer），不另造 RPC。
     * @param campId 活动 campId（首页奖品列表里取）
     * @param prizeId 奖品 prizeId
     * @return RPC响应
     */
    public static String receiveSesameTreePrize(String campId, String prizeId) {
        String extInfo = String.format(
                "{\"campId\":\"%s\",\"prizeId\":\"%s\",\"treeCode\":\"ZHIMA_TREE\"}",
                campId, prizeId);
        return sesameTreeTrigger("ZHIMA_TREE_PLAY_PRIZE_RECEIVE", extInfo);
    }

    /**
     * 获取芝麻树主页信息
     * @return RPC响应
     */
    public static String getSesameTreeHomePage() {
        return sesameTreeTrigger("ZHIMA_TREE_HOME_PAGE", "{}");
    }

    /**
     * 获取芝麻树任务列表
     * @return RPC响应
     */
    public static String getSesameTreeTaskList() {
        String extInfo = "{\"batchId\":\"\",\"chInfo\":\"ch_zmzlzms__chsub_zlsy_icon\"}";
        return sesameTreeTrigger("RENT_GREEN_TASK_LIST_QUERY", extInfo);
    }

    /**
     * 净化芝麻树（通过点击按钮，消耗净化次数）
     * <p>0.1988（P0-3）：按 XR 芝麻树.js [8]——treeCode 取自树对象（不是写死），trash 有才带
     * （每轮从 trashList 尾部取一个：trashCampId=relateCampId，trashCode=trashCode）。
     * trashCode 冒号后的空格是 XR 原样（`","trashCode": "`），JSON 里空格无意义，照抄保一致。
     * @param treeCode 树对象的 treeCode
     * @param trashCampId 本轮要清的垃圾 campId（relateCampId），没有传 null/空
     * @param trashCode 本轮要清的垃圾 code，没有传 null/空
     * @return RPC响应
     */
    public static String cleanSesameTreeByClick(String treeCode, String trashCampId, String trashCode) {
        StringBuilder extInfo = new StringBuilder("{\"clickNum\":\"1\",\"treeCode\":\"");
        extInfo.append(treeCode == null || treeCode.isEmpty() ? "ZHIMA_TREE" : treeCode).append('"');
        if (trashCampId != null && !trashCampId.isEmpty() && trashCode != null && !trashCode.isEmpty()) {
            extInfo.append(",\"trashCampId\":\"").append(trashCampId)
                    .append("\",\"trashCode\": \"").append(trashCode).append('"');
        }
        extInfo.append('}');
        return sesameTreeTrigger("ZHIMA_TREE_CLEAN_AND_PUSH", extInfo.toString());
    }

    /**
     * 完成芝麻树任务
     * @param taskId 任务ID
     * @return RPC响应
     */
    public static String finishSesameTreeTask(String taskId) {
        String chInfo = "ch_zmzlzms__chsub_zlsy_icon";
        String extInfo = String.format(
                "{\"chInfo\":\"%s\",\"stageCode\":\"send\",\"taskId\":\"%s\"}",
                chInfo, taskId);
        return sesameTreeTrigger("RENT_GREEN_TASK_FINISH", extInfo);
    }

    /**
     * 领取芝麻树任务奖励
     * @param taskId 任务ID
     * @return RPC响应
     */
    public static String receiveSesameTreeTaskReward(String taskId) {
        String chInfo = "ch_zmzlzms__chsub_zlsy_icon";
        String extInfo = String.format(
                "{\"chInfo\":\"%s\",\"stageCode\":\"receive\",\"taskId\":\"%s\"}",
                chInfo, taskId);
        return sesameTreeTrigger("RENT_GREEN_TASK_FINISH", extInfo);
    }

    /** 芝麻树任务报名（XR A() NONE_SIGNUP → stageCode=signup）。 */
    public static String signupSesameTreeTask(String taskId) {
        String extInfo = String.format(
                "{\"chInfo\":\"ch_zmzlzms__chsub_zlsy_icon\",\"stageCode\":\"signup\",\"taskId\":\"%s\"}",
                taskId);
        return sesameTreeTrigger("RENT_GREEN_TASK_FINISH", extInfo);
    }

    /** 芝麻树限时活动（XR x() limitedProcessingActivities → GREEN_TREE_ACTIVITY_CONSULT）。 */
    public static String consultSesameTreeActivity(String activityId, String action) {
        String extInfo = String.format(
                "{\"activityId\":\"%s\",\"action\":\"%s\"}", activityId, action);
        return sesameTreeTrigger("GREEN_TREE_ACTIVITY_CONSULT", extInfo);
    }
}
