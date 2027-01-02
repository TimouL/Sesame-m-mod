package io.github.aw1y2z.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.UUID;

import io.github.aw1y2z.sesame.entity.RpcEntity;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

public class AntMemberRpcCall {

    private static String getUniqueId() {
        return String.valueOf(System.currentTimeMillis()) + RandomUtil.nextLong();
    }

    public static Boolean check() {
        RpcEntity rpcEntity = ApplicationHook.requestObject("alipay.antmember.biz.rpc.member.h5.queryPointCert", "[{\"page\":" + 1 + ",\"pageSize\":" + 8 + "}]", 1, 0);
        return rpcEntity != null && !rpcEntity.getHasError();
    }

    /* ant member point */
    public static String queryPointCert(int page, int pageSize) {
        String args1 = "[{\"page\":" + page + ",\"pageSize\":" + pageSize + "}]";
        return ApplicationHook.requestString("alipay.antmember.biz.rpc.member.h5.queryPointCert", args1);
    }

    public static String receivePointByUser(String certId) {
        String args1 = "[{\"certId\":" + certId + "}]";
        return ApplicationHook.requestString("alipay.antmember.biz.rpc.member.h5.receivePointByUser", args1);
    }

    public static String queryMemberSigninCalendar() {
        return ApplicationHook.requestString("com.alipay.amic.biz.rpc.signin.h5.queryMemberSigninCalendar", "[{\"autoSignIn\":true,\"invitorUserId\":\"\",\"sceneCode\":\"QUERY\"}]");
    }

    /* 会员任务 */
    public static String signPageTaskList() {
        return ApplicationHook.requestString("alipay.antmember.biz.rpc.membertask.h5.signPageTaskList", "[{\"sourceBusiness\":\"antmember\",\"spaceCode\":\"ant_member_xlight_task\"}]");
    }

    public static String applyTask(String darwinName, Long taskConfigId) {
        return ApplicationHook.requestString("alipay.antmember.biz.rpc.membertask.h5.applyTask", "[{\"darwinExpParams\":{\"darwinName\":\"" + StringUtil.escapeJson(darwinName) + "\"},\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"myTab\",\"unid\":\"\"},\"taskConfigId\":" + taskConfigId + "}]");
    }

    public static String executeTask(String bizParam, String bizSubType) {
        return ApplicationHook.requestString("alipay.antmember.biz.rpc.membertask.h5.executeTask", "[{\"bizOutNo\":\"" + (System.currentTimeMillis() - 16000L) + "\",\"bizParam\":\"" + StringUtil.escapeJson(bizParam) + "\",\"bizSubType\":\"" + StringUtil.escapeJson(bizSubType) + "\",\"bizType\":\"BROWSE\"}]");
    }

    public static String queryAllStatusTaskList() {
        String args = "[{\"sourceBusiness\":\"signInAd\"}]";
        return ApplicationHook.requestString("alipay.antmember.biz.rpc.membertask.h5.queryAllStatusTaskList", args);
    }

    /* 广告任务(adTask=true): 申请, extMap 为任务自带的 lightsAdExtMap; scene/sourcePassMap/spaceCode 等字段抓包确认必传 */
    public static String applyAdTask(String adBizId, String adId, int awardNum, JSONObject extMap) {
        JSONObject body = new JSONObject();
        try {
            body.put("adBizId", adBizId);
            body.put("adId", adId);
            body.put("awardNum", awardNum);
            body.put("bizNo", adBizId);
            body.put("extMap", extMap == null ? new JSONObject() : extMap);
            body.put("scene", "TASK_WALL");
            JSONObject sourcePassMap = new JSONObject();
            sourcePassMap.put("innerSource", "");
            sourcePassMap.put("source", "mytab");
            sourcePassMap.put("unid", "");
            body.put("sourcePassMap", sourcePassMap);
            body.put("spaceCode", "ant_member_xlight_task");
            body.put("subScene", "");
            body.put("userId", "");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return ApplicationHook.requestString("com.alipay.amic.memtask.h5.MemTaskAdFacade.applyAdTask", "[" + body + "]");
    }

    /* 广告任务: 查询状态(ORDER) */
    public static String queryAdTask(String bizId) {
        return ApplicationHook.requestString("com.alipay.adtask.biz.mobilegw.service.task.query", "[{\"bizId\":\"" + StringUtil.escapeJson(bizId) + "\",\"eventType\":\"ORDER\"}]");
    }

    /* 广告任务: 完成 */
    public static String finishAdTask(String bizId) {
        return ApplicationHook.requestString("com.alipay.adtask.biz.mobilegw.service.task.finish", "[{\"bizId\":\"" + StringUtil.escapeJson(bizId) + "\",\"extendInfo\":{}}]");
    }

    /**
     * 黄金票收取
     *
     * @param str signInfo
     * @return 结果
     */
    public static String goldBillCollect(String str) {
        return ApplicationHook.requestString("com.alipay.wealthgoldtwa.goldbill.v2.index.collect", "[{" + str + "\"trigger\":\"Y\"}]");
    }

    /**
     * 黄金票收取（兼容）
     */
    public static String goldBillCollect() {
        return ApplicationHook.requestString("com.alipay.wealthgoldtwa.goldbill.v2.index.collect", "[{}]");
    }

    /**
     * 黄金票首页数据
     */
    public static String queryGoldTicketHome() {
        try {
            JSONObject args = new JSONObject();
            args.put("bizScene", "ch_alipaysearch__chsub_normal");
            args.put("chInfo", "ch_alipaysearch__chsub_normal");
            args.put("taskId", "");
            return ApplicationHook.requestString("com.alipay.wealthgoldtwa.needle.v2.index",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 黄金票首页场景收取（新版）
     */
    public static String goldTicketIndexCollect() {
        try {
            JSONObject args = new JSONObject();
            args.put("directModeDisableCollect", 1);
            args.put("from", "antfarm");
            args.put("trigger", "Y");
            return ApplicationHook.requestString("com.alipay.wealthgoldtwa.needle.index.collect",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 福利中心刷新
     */
    public static String welfareCenterUpdate(int modeBitMask) {
        try {
            JSONObject args = new JSONObject();
            args.put("modeBitMask", modeBitMask);
            return ApplicationHook.requestString("com.alipay.finaggexpbff.needle.welfareCenter.update",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新增] 查询黄金票提取页信息
     * 用于获取最新的可用数量、基金ID (productId) 和 赠送份数 (bonusAmount)
     */
    public static String queryConsumeHome() {
        try {
            JSONObject args = new JSONObject();
            args.put("tabBubbleDeliverParam", new JSONObject());
            args.put("tabTypeDeliverParam", new JSONObject());
            return ApplicationHook.requestString("com.alipay.wealthgoldtwa.needle.consume.query",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新增] 提交提取黄金
     * @param amount 提取数量 (如 100, 200, 2900)
     * @param productId 基金ID
     * @param bonusAmount 额外赠送数量
     */
    public static String submitConsume(int amount, String productId, int bonusAmount) {
        try {
            JSONObject args = new JSONObject();
            args.put("exchangeAmount", amount);
            args.put("exchangeMoney", String.format("%.2f", amount / 1000.0));
            args.put("prizeType", "GOLD");
            args.put("productId", productId);
            args.put("bonusAmount", bonusAmount);
            return ApplicationHook.requestString("com.alipay.wealthgoldtwa.needle.consume.submit",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新增] 任务查询推送
     * @param taskId 任务ID
     */
    public static String taskQueryPush(String taskId) {
        try {
            JSONObject args = new JSONObject();
            args.put("mode", 1);
            args.put("taskId", taskId);
            return ApplicationHook.requestString("com.alipay.wealthgoldtwa.needle.taskQueryPush",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新增] 任务触发/报名
     * @param taskId 任务ID
     */
    public static String goldBillTaskTrigger(String taskId) {
        try {
            JSONObject args = new JSONObject();
            args.put("taskId", taskId);
            return ApplicationHook.requestString("com.alipay.wealthgoldtwa.goldbill.v4.task.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新增] 福利中心首页
     */
    public static String queryWelfareHome() {
        try {
            JSONObject args = new JSONObject();
            args.put("isResume", true);
            return ApplicationHook.requestString("com.alipay.finaggexpbff.needle.welfareCenter.index",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新增] 签到 / 领取奖励
     * @param type "SIGN"
     */
    public static String welfareCenterTrigger(String type) {
        try {
            JSONObject args = new JSONObject();
            args.put("type", type);
            return ApplicationHook.requestString("com.alipay.finaggexpbff.needle.welfareCenter.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 游戏中心签到查询
     */
    public static String querySignInBall() {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.querySignInBall", "[{\"source\":\"ch_appcenter__chsub_9patch\"}]");
    }

    /**
     * 游戏中心签到
     */
    public static String continueSignIn() {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.continueSignIn", "[{\"sceneId\":\"GAME_CENTER\",\"signType\":\"NORMAL_SIGN\"}]");
    }

    /**
     * 游戏中心查询待领取乐豆列表
     */
    public static String queryPointBallList() {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.queryPointBallList", "[{\"source\":\"ch_appcenter__chsub_9patch\"}]");
    }

    /**
     * 游戏中心全部领取
     */
    public static String batchReceivePointBall() {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.batchReceivePointBall", "[{}]");
    }
    
    public static String doTaskSignup(String taskId) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSignup", "[{\"taskId\":\"" + taskId + "\"}]");
    }
    
    public static String doTaskSend(String taskId) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSend", "[{\"taskId\":\"" + taskId + "\"}]");
    }
    
    public static String queryModularTaskList() {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.queryModularTaskList", "[{\"deviceLevel\":\"high\",\"source\":\"ch_appcollect__chsub_my-recentlyUsed\",\"sourceTab\":\"luckydraw\",\"unityDeviceLevel\":\"high\"}]");
    }
    
    /**
     * 游戏中心（会员场景）首页：任务进度与是否有待领奖励。
     * 体按 XR qb [413]：9 字段，source="zmxy_mc_xctsup08"，无 __git。
     */
    public static String gameCenterHomePage(String sceneId) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.queryHomePage",
                gameCenterHomePageBody(sceneId));
    }

    /**
     * 游戏中心首页请求体（完整 JSON 数组串），供 batchReceiveTaskPrize 复用
     * （XR 的“体复用同一个字符串 a”）。
     */
    public static String gameCenterHomePageBody(String sceneId) {
        return "[{\"alreadyDisplayedGeneralDeliveryPopups\":[],\"channelTaskPassThrough\":\"\",\"cantShowGeneralDeliveryPopups\":[\"VOUCHER\"],\"deviceLevel\":\"high\",\"guideType\":\"\",\"moduleId\":\"\",\"sceneId\":\"" + sceneId + "\",\"source\":\"zmxy_mc_xctsup08\",\"unityDeviceLevel\":\"high\"}]";
    }

    public static String gameCenterHomePage() {
        return gameCenterHomePage("xlyy_WJCNJT");
    }

    /**
     * 游戏中心任务流（feedsList 里是「去玩某个游戏」的任务）
     */
    public static String gameCenterGameFeeds(int pageNum, int pageSize) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.queryGameFeeds",
                "[{\"__git\":\"9e159d58cce04c13a\",\"deviceLevel\":\"high\",\"filterGameIdList\":[],\"pageNum\":" + pageNum
                        + ",\"pageSize\":" + pageSize
                        + ",\"sceneId\":\"xlyy_WJCNJT\",\"source\":\"zfbhy_mc_wkenoz66\",\"unityDeviceLevel\":\"high\"}]");
    }

    /**
     * 游戏中心一键领取任务奖励（整场景批量，无需任务 id）。
     * 体复用首页体原样（XR qb [413] 的“体复用同一个字符串 a”）。
     */
    public static String batchReceiveTaskPrize(String homeBody) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.batchReceiveTaskPrize",
                homeBody);
    }

    /**
     * 游戏中心浏览任务完成（XR sb [414]）。
     * 只取 browseTaskVO 的 sceneExtInfo 字段再 JSON 编码；成功 = 响应非空，
     * 不看任何响应字段、不重试、无返回值。
     */
    public static void completeBrowseTask(JSONObject browseTaskVO, String sceneId) {
        if (browseTaskVO == null) {
            return;
        }
        // sceneExtInfo 在线上是 JSON 字符串：JSON.stringify 的等价写法是 quote（转义后加引号）；
        // 若为对象/数字则直接 toString，缺失时为 "null"。
        Object sceneExtInfo = browseTaskVO.opt("sceneExtInfo");
        String sceneExtInfoJson = sceneExtInfo instanceof String
                ? JSONObject.quote((String) sceneExtInfo) : String.valueOf(sceneExtInfo);
        String resp = ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.completeBrowseTask",
                "[{\"sceneExtInfo\":" + sceneExtInfoJson
                        + ",\"sceneId\": \"" + sceneId + "\"}]");
        if (resp != null && !resp.isEmpty()) {
            // 浏览任务完成是宝箱链的过程步，最终行由宝箱汇总出
            MemberLog.runtime("游戏中心浏览任务[" + browseTaskVO.optString("taskTitle", "")
                    + "]已上报完成");
        } else {
            MemberLog.runtime("游戏中心浏览任务[" + browseTaskVO.optString("taskTitle", "")
                    + "]上报无返回");
        }
    }

    /**
     * 游戏中心推荐游戏列表（XR tb [415]）。
     * 返回 data.todayRecommendVO.gameList，任一层空 → 空数组（不返回 null）。
     */
    public static JSONArray queryRecommendGames(String sceneId) {
        String resp = ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.queryRecommendGames",
                "[{\"sceneId\":\"" + sceneId + "\",\"source\":\"zmxy_mc_xctsup08\",\"creativeId\":\"\",\"topGameId\":\"\"}]");
        try {
            JSONObject respJo = new JSONObject(resp);
            JSONObject data = respJo.optJSONObject("data");
            JSONObject todayRecommendVO = data == null ? null : data.optJSONObject("todayRecommendVO");
            JSONArray gameList = todayRecommendVO == null ? null : todayRecommendVO.optJSONArray("gameList");
            return gameList == null ? new JSONArray() : gameList;
        } catch (Throwable t) {
            return new JSONArray();
        }
    }
    
    /**
     * 收取芝麻粒
     *
     * @param creditFeedbackId creditFeedbackId
     * @return 结果
     */
    //{"chInfo":"ch_zhimahome__chsub_zml_doudi","deliverStatus":"","deliveryTemplateId":"","sceneCode":"DAILY_MUST_DO_CARD","searchAddToHomeTask":true,"searchGuidePopFlag":true,"searchShareAssistTask":true,"searchSubscribeTask":true,"version":"new"}]}
    public static String CreditAccumulateStrategyRpcManager(String creditFeedbackId) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3", "[{\"chInfo\":\"ch_zhimahome__chsub_zml_doudi\",\"deliverStatus\":\"\",\"deliveryTemplateId\":\"\",\"sceneCode\":\"DAILY_MUST_DO_CARD\"," +
                "\"searchAddToHomeTask\":true,\"searchGuidePopFlag\":true,\"searchShareAssistTask\":true,\"searchSubscribeTask\":true,\"version\":\"new\"}]");
    }

    /**
     * 查询生活记录
     *
     * @return 结果
     */
    public static String promiseQueryHome() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.queryHome", null);
    }

    public static String querySingleTemplate(String templateId) {
        String args = "[{\"templateId\":\"" + templateId + "\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.querySingleTemplate", args);
    }

    public static String promiseJoin(JSONObject data) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.join", "[" + data + "]");
    }

    /**
     * 查询生活记录明细
     *
     * @param recordId recordId
     * @return 结果
     */
    public static String promiseQueryDetail(String recordId) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.queryDetail", "[{\"recordId\":\"" + recordId + "\"}]");
    }

    /**
     * 查询会员积分兑换福利列表方法1
     *
     * @param userId     userId
     * @param deliveryId 分类码
     *                   94000SR2023102305988003: 0元起
     *                   94000SR2024011106752003: 0元起/公益道具
     *                   94000SR2024071108523003: 0元起/皮肤
     *                   94000SR2024071808609003: 皮肤
     * @return 分类下商品列表
     * @ param naviCode 导航分类码
     * 皮肤："bb82b"、0元起："全积分"、影音："13"
     */
    public static String queryDeliveryZoneDetail(String userId, String deliveryId) {
        String uniqueId = System.currentTimeMillis() + "全积分0and99999999INTELLIGENT_SORT" + userId;
        String args = "[{\"cityCode\":\"\",\"deliveryId\":\"" + deliveryId + "\",\"pageNum\":1,\"pageSize\":18,\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"myTab\",\"unid\":\"\"},\"topIdList\":[],\"uniqueId\":\"" + uniqueId + "\"}]";
        return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryDeliveryZoneDetail", args);
    }

    /**
     * 查询会员积分兑换福利列表方法2
     *
     * @param userId   userId
     * @param naviCode 导航分类码
     *                 特色："14"、出行："1"、美食："11"、日用："12"、上新：""
     * @return 分类下商品列表
     */
    public static String queryIndexNaviBenefitFlowV2(String userId, String naviCode, int pageNum) {
        String sortStrategy = "INTELLIGENT_SORT";
        String upperPoint = "99999999";
        String uniqueId = System.currentTimeMillis() + naviCode + "0and" + upperPoint + sortStrategy + userId;
        String args =
                "[\n" + "        {\n" + "            \"adCopyId\": \"\",\n" + "            \"benefitFlowSource\": \"REC\",\n" + "            \"cityCode\": \"\",\n" + "            \"excludeIds\": \"\",\n" + "            \"exposeChannel\": \"antmember\",\n" + "            \"fastTag\": \"\"," + "\n" + "            \"lowerPoint\": 0,\n" + "            \"naviCode\": \"" + naviCode + "\",\n" + "            \"pageNum\": " + pageNum + ",\n" + "            \"pageSize\": 50,\n" + "            \"requestSourceInfo\": \"-|feeds\",\n" + "            \"sortStrategy\": \"" + sortStrategy + "\",\n" + "            \"sourcePassMap\": {\n" + "                \"innerSource\": \"\",\n" + "                \"source\": \"myTab\",\n" + "                \"unid\": \"\"\n" + "            },\n" + "            \"stickyIdList\": [],\n" + "            \"tagCodeIdx\": -1,\n" + "            \"uniqueId\": \"" + uniqueId + "\",\n" + "            \"upperPoint\": " + upperPoint + ",\n" + "            \"withPointRange\": false\n" + "        }\n" + "    ]";
        return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryIndexNaviBenefitFlowV2", args);
    }

    /** 过期积分感知（实包接口，queryPointCert 口径不含此批不能替代） */
    public static String batchQueryExpirePointGuideInfo() {
        return ApplicationHook.requestString(
                "com.alipay.alipaymember.biz.rpc.component.h5.batchQueryExpirePointGuideInfo",
                "[{\"requestMap\":{\"HOMEPAGE_EXPIRED_POINTS\":{},\"HOMEPAGE_FEED_EXPIRED_POINTS\":{}}}]");
    }

    /** 会员积分兑换福利 */
    public static String exchangeBenefit(String benefitId, String itemId) {
        String requestId = "requestId" + System.currentTimeMillis();
        String alipayClientVersion = ApplicationHook.getAlipayVersion().getVersionString();
        String args =
                "[{\"benefitId\":\"" + benefitId + "\",\"cityCode\":\"\",\"exchangeType\":\"POINT_PAY\",\"itemId\":\"" + itemId + "\",\"miniAppId\":\"\",\"orderSource\":\"\",\"requestId\":\"" + requestId + "\",\"requestSourceInfo\":\"\",\"sourcePassMap\":{\"alipayClientVersion\":\"" + alipayClientVersion + "\",\"innerSource\":\"\",\"mobileOsType\":\"Android\",\"source\":\"\",\"unid\":\"\"},\"userOutAccount\":\"\"}]";
        return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.exchange.h5.exchangeBenefit", args);
    }

    /**
     * 会员积分兑换（带支付策略）
     *
     * @param benefitId    权益ID
     * @param itemId       商品ID
     * @param strategyType POINT_PAY / POINT_CASH_PAY
     * @return 结果
     */
    public static String exchangeMemberBenefit(String benefitId, String itemId, String strategyType) {
        String requestId = "requestId" + System.currentTimeMillis();
        String alipayClientVersion = ApplicationHook.getAlipayVersion().getVersionString();
        String exchangeType = "POINT_PAY".equals(strategyType) ? "POINT_PAY" : "POINT_CASH_PAY";
        String args =
                "[{\"benefitId\":\"" + benefitId + "\",\"cityCode\":\"\",\"exchangeType\":\"" + exchangeType + "\",\"itemId\":\"" + itemId + "\",\"miniAppId\":\"\",\"orderSource\":\"\",\"requestId\":\"" + requestId + "\",\"requestSourceInfo\":\"SID:|5\",\"sourcePassMap\":{\"alipayClientVersion\":\"" + alipayClientVersion + "\",\"innerSource\":\"a159.b52659\",\"mobileOsType\":\"Android\",\"source\":\"\",\"unid\":\"" + UUID.randomUUID().toString() + "\"},\"userOutAccount\":\"\"}]";
        return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.exchange.h5.exchangeBenefit", args);
    }

    /**
     * 查询会员信息（积分余额）
     * @return 结果，data.pointBalance 为可用积分
     */
    public static String queryMemberInfo() {
        return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.member.h5.queryMemberInfo", "[{\"needGrade\":true,\"needPoint\":true,\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"\",\"unid\":\"\"}}]");
    }

    /**
     * 按关键词搜索会员权益
     */
    public static String searchMemberBenefit(String keyword, int pageNo, int pageSize) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("cityCode", "");
            obj.put("clientOs", "Android");
            obj.put("clientVersion", "12.12.20.8000");
            obj.put("pageNum", pageNo);
            obj.put("pageSize", pageSize);
            obj.put("paramsMap", new JSONObject());
            obj.put("prePageAllZeroStock", false);
            obj.put("previewCopyDbId", "");
            obj.put("query", keyword);
            obj.put("recommend", false);
            obj.put("searchId", String.valueOf(System.currentTimeMillis()));
            obj.put("sessionId", "session_" + System.currentTimeMillis());
            JSONObject spm = new JSONObject();
            spm.put("innerSource", "");
            spm.put("source", "");
            spm.put("unid", "");
            obj.put("sourcePassMap", spm);
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.benefitSearchV2", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC searchMemberBenefit err:", t);
            return "{}";
        }
    }

    /**
     * 查询单个权益详情
     */
    public static String querySingleBenefitDetail(String benefitId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("benefitId", benefitId);
            obj.put("cityCode", "");
            obj.put("miniAppId", "");
            obj.put("requestSourceInfo", "SID:|5");
            JSONObject spm = new JSONObject();
            spm.put("innerSource", "a159.b52659");
            spm.put("source", "");
            spm.put("unid", UUID.randomUUID().toString());
            obj.put("sourcePassMap", spm);
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.querySingleBenefitDetail", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC querySingleBenefitDetail err:", t);
            return "{}";
        }
    }

    /** 订单页 sourcePassMap（2026-12-15 分身实包）：订单列表/订单详情/积分收支同口径 */
    private static JSONObject orderSourcePassMap() throws Exception {
        JSONObject spm = new JSONObject();
        spm.put("bid", "");
        spm.put("feedsIndex", "0");
        spm.put("innerSource", "a159.b22642");
        spm.put("isCpc", "");
        spm.put("source", "myTab");
        spm.put("unid", UUID.randomUUID().toString());
        spm.put("uniqueId", getUniqueId());
        return spm;
    }

    /**
     * 积分兑换订单列表（2026-12-15 实包）：orderList[] 带 benefitId/point/needCash/
     * payStatus（待付款=WAIT_PAY）/lmOrderId/outBizNo/gmtBizDt。
     * 混合待付以此为判断节点，不再隔天盲目重拉收银台。
     */
    public static String listItemOrder(int pageSize) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("pageSize", pageSize > 0 ? pageSize : 50);
            obj.put("sourcePassMap", orderSourcePassMap());
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString(
                    "com.alipay.alipaymember.biz.rpc.order.h5.listItemOrder", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC listItemOrder err:", t);
            return "{}";
        }
    }

    /** 单个兑换订单详情：纯积分实包 orderStatus=SUCCESS；混合待付同 outBizNo 复核。 */
    public static String querySingleExchangeOrderDetail(String benefitId, String bizType, String outBizNo) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("benefitId", benefitId == null ? "" : benefitId);
            obj.put("bizType", bizType == null || bizType.isEmpty() ? "ALIYUN" : bizType);
            obj.put("miniAppId", "");
            obj.put("outBizNo", outBizNo == null ? "" : outBizNo);
            obj.put("sourcePassMap", orderSourcePassMap());
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString(
                    "com.alipay.alipaymember.biz.rpc.exchange.h5.querySingleExchangeOrderDetail",
                    arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC querySingleExchangeOrderDetail err:", t);
            return "{}";
        }
    }

    /** 积分收支流水：待付超时退回以同 outBizNo 的正积分流水证实，不靠余额差猜。 */
    public static String queryPointRecordV2(int pageSize) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("flowinSinceId", 0);
            obj.put("flowoutSinceId", 0);
            obj.put("init", true);
            obj.put("pageSize", pageSize > 0 ? pageSize : 50);
            obj.put("type", 0);
            obj.put("sourcePassMap", orderSourcePassMap());
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString(
                    "com.alipay.alipaymember.biz.rpc.member.h5.queryPointRecordV2", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC queryPointRecordV2 err:", t);
            return "{}";
        }
    }

    /**
     * 查询下单确认信息
     */
    public static String queryPromoBenefitOrderConfirmInfo(String benefitId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("benefitId", benefitId);
            obj.put("requestSourceInfo", "SID:|5");
            JSONObject spm = new JSONObject();
            spm.put("innerSource", "a159.b52659");
            spm.put("source", "");
            spm.put("unid", UUID.randomUUID().toString());
            obj.put("sourcePassMap", spm);
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryPromoBenefitOrderConfirmInfo", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC queryPromoBenefitOrderConfirmInfo err:", t);
            return "{}";
        }
    }

    /**
     * 查询导航分类（无参）
     *
     * @return 结果，data.naviInfoList 为分类列表
     */
    public static String queryNavigationWithFilter() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("exposeChannel", "antmember");
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryNavigationWithFilter", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC queryNavigationWithFilter err:", t);
            return "{}";
        }
    }

    /**
     * 查询单个分类下的权益列表
     */
    public static String queryDeliveryZoneDetail(String deliveryId) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("deliveryId", deliveryId);
            obj.put("cityCode", "");
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryDeliveryZoneDetail", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC queryDeliveryZoneDetail err:", t);
            return "{}";
        }
    }

    /**
     * 查询导航权益流
     *
     * @param naviCode      分类码，可为空
     * @param withPointRange 是否按积分区间过滤
     * @param lowerPoint    积分下限
     * @param upperPoint    积分上限
     * @param pageNum       页码
     * @param pageSize      每页条数
     */
    public static String queryIndexNaviBenefitFlowV2(String naviCode, boolean withPointRange, int lowerPoint, int upperPoint, int pageNum, int pageSize) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("exposeChannel", "antmember");
            obj.put("naviCode", naviCode == null ? "" : naviCode);
            obj.put("benefitFlowSource", "REC");
            obj.put("withPointRange", withPointRange);
            obj.put("lowerPoint", lowerPoint);
            obj.put("upperPoint", upperPoint);
            obj.put("pageNum", pageNum);
            obj.put("pageSize", pageSize);
            obj.put("cityCode", "");
            obj.put("sortStrategy", "INTELLIGENT_SORT");
            obj.put("requestSourceInfo", "-|feeds");
            JSONObject spm = new JSONObject();
            spm.put("source", "");
            spm.put("passInfo", "");
            spm.put("dhNewItem", "true");
            obj.put("sourcePassMap", spm);
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryIndexNaviBenefitFlowV2", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC queryIndexNaviBenefitFlowV2 err:", t);
            return "{}";
        }
    }

    /** 全积分区间第 1 页 */
    public static String queryIndexNaviBenefitFlowV2(int pageNum, int pageSize) {
        return queryIndexNaviBenefitFlowV2("", false, 0, 99999999, pageNum, pageSize);
    }

    /**
     * 查询闪蝶专区实体列表
     *
     * @param deliveryIds deliveryId 列表（与 entityIds 二选一）
     * @param entityIds   实体ID列表（与 deliveryIds 二选一）
     * @param topIds      置顶ID列表，可为空
     * @param pageNum     页码
     * @param pageSize    每页条数
     */
    public static String queryShandieEntityList(List<String> deliveryIds, List<String> entityIds, List<String> topIds, int pageNum, int pageSize) {
        try {
            JSONObject obj = new JSONObject();
            if (deliveryIds != null && !deliveryIds.isEmpty()) {
                obj.put("queryType", "DELIVERY_ID_LIST");
                JSONArray arr = new JSONArray();
                for (String s : deliveryIds) {
                    arr.put(s);
                }
                obj.put("deliveryIdList", arr);
            } else if (entityIds != null && !entityIds.isEmpty()) {
                obj.put("queryType", "ENTITY_ID_LIST");
                JSONArray arr = new JSONArray();
                for (String s : entityIds) {
                    arr.put(s);
                }
                obj.put("entityIdList", arr);
            }
            if (topIds != null && !topIds.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (String s : topIds) {
                    arr.put(s);
                }
                obj.put("topIds", arr);
            }
            obj.put("cityCode", "");
            obj.put("pageNum", pageNum);
            obj.put("pageSize", pageSize);
            obj.put("filterStockNoEnough", false);
            obj.put("filterPointNoEnough", false);
            obj.put("filterExchangeTime", false);
            obj.put("filterTimesLimit", false);
            obj.put("filterTimesLimitForPromo", false);
            JSONArray arr = new JSONArray();
            arr.put(obj);
            return ApplicationHook.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryShandieEntityList", arr.toString());
        } catch (Throwable t) {
            Log.err("AntMemberRpcCall", "会员RPC queryShandieEntityList err:", t);
            return "{}";
        }
    }


    // 我的快递任务。taskCenInfo 写死值会过期（2027-01-02 旧值服务端拒），
    // 动态兜底：抓包 hook 抓到页面 listQuery 的 taskCenInfo 存 Status，查询优先用抓到的。
    private static final String TASK_CEN_INFO_FALLBACK = "MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA";

    public static String taskCenInfo() {
        String captured = io.github.aw1y2z.sesame.util.Status.capturedTaskCenInfo();
        return captured != null && !captured.isEmpty() ? captured : TASK_CEN_INFO_FALLBACK;
    }

    public static String queryRecommendTask() {
        String args1 = "[{\"consultAccessFlag\":true,\"extInfo\":{\"componentCode\":\"musi_test\"},\"taskCenInfo\":\"" + taskCenInfo() + "\"}]";
        return ApplicationHook.requestString("alipay.promoprod.task.listQuery", args1);
    }

    // 积分、肥料
    public static String trigger(String appletId) {
        String args1 = "[{\"appletId\":\"" + appletId + "\",\"taskCenInfo\":\"MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA\",\"stageCode\":\"send\"}]";
        return ApplicationHook.requestString("alipay.promoprod.applet.trigger", args1);
    }

    // 森林活力值
    public static String queryforestHomePage() {
        String args1 = "[{\"activityParam\":{},\"configVersionMap\":{\"wateringBubbleConfig\":\"0\"},\"skipWhackMole\":false,\"source\":\"kuaidivitality\",\"version\":\"20240606\"}]";
        return ApplicationHook.requestString("alipay.antforest.forest.h5.queryHomePage", args1);
    }

    public static String forestTask() {
        String args1 = "[{\"extend\":{\"firstTaskType\":\"KUAIDI_VITALITY\"},\"fromAct\":\"home_task_list\",\"source\":\"kuaidivitality\",\"version\":\"20240105\"}]";
        return ApplicationHook.requestString("alipay.antforest.forest.h5.queryTaskList", args1);
    }

    public static String forestreceiveTaskAward() {
        String args1 = "[{\"ignoreLimit\":false,\"requestType\":\"H5\",\"sceneCode\":\"ANTFOREST_VITALITY_TASK\",\"source\":\"ANTFOREST\",\"taskType\":\"KUAIDI_VITALITY\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.receiveTaskAward", args1);
    }

    // 海洋碎片
    public static String queryoceanHomePage() {
        String args1 = "[{\"firstTaskType\":\"DAOLIU_WODEKUAIDIQUANYI\",\"source\":\"wodekuaidiquanyi\",\"uniqueId\":\"" + getUniqueId() + "\",\"version\":\"20240115\"}]";
        return ApplicationHook.requestString("alipay.antocean.ocean.h5.queryHomePage", args1);
    }

    public static String oceanTask() {
        String args1 = "[{\"extend\":{\"firstTaskType\":\"DAOLIU_WODEKUAIDIQUANYI\"},\"fromAct\":\"dynamic_task\",\"sceneCode\":\"ANTOCEAN_TASK\",\"source\":\"wodekuaidiquanyi\",\"uniqueId\":\"" + getUniqueId() + "\",\"version\":\"20240115\"}]";
        return ApplicationHook.requestString("alipay.antocean.ocean.h5.queryTaskList", args1);
    }

    public static String oceanreceiveTaskAward() {
        String args1 = "[{\"ignoreLimit\":false,\"requestType\":\"RPC\",\"sceneCode\":\"ANTOCEAN_TASK\",\"source\":\"ANT_FOREST\",\"taskType\":\"DAOLIU_WODEKUAIDIQUANYI\",\"uniqueId\":\"" + getUniqueId() + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.receiveTaskAward", args1);
    }

    // 普通任务
    public static String queryOrdinaryTask() {
        String args1 = "[{\"consultAccessFlag\":true,\"taskCenInfo\":\"MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA\"}]";
        return ApplicationHook.requestString("alipay.promoprod.task.listQuery", args1);
    }

    public static String signuptrigger(String appletId) {
        String args1 = "[{\"appletId\":\"" + appletId + "\",\"taskCenInfo\":\"MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA\",\"stageCode\":\"signup\"}]";
        return ApplicationHook.requestString("alipay.promoprod.applet.trigger", args1);
    }

    public static String sendtrigger(String appletId) {
        String args1 = "[{\"appletId\":\"" + appletId + "\",\"taskCenInfo\":\"MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA\",\"stageCode\":\"send\"}]";
        return ApplicationHook.requestString("alipay.promoprod.applet.trigger", args1);
    }

    /**
     * 芝麻信用获取任务回调
     */
    public static String feedBackSesameTask(String taskTemplateId) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.taskFeedback", "[{\"actionType\":\"TO_COMPLETE\",\"templateId\":\"" + taskTemplateId + "\"}]");
    }

    /**
     * 查询可收取的芝麻粒
     */

    // ==================== 新增芝麻信用相关RPC方法 ====================

    /**
     * 芝麻信用-查询签到领粒任务列表
     * @return RPC调用结果字符串
     */
    public static String checkInQueryTaskLists() {
        String requestData = "[{\"version\":\"2025-10-22\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists", requestData);
    }

    /**
     * 芝麻信用-完成签到领粒任务
     * @param checkInDate 签到日期，格式为 "yyyyMMdd"
     * @return RPC调用结果字符串
     */
    public static String checkInCompleteTask(String checkInDate) {
        String requestData = "[{\"checkInDate\":\"" + checkInDate + "\",\"sceneCode\":\"zml\"}]";
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask", requestData);
    }

    /** 另一种实现方案的 version：取值勿改 */
    public static final String DO_FARM_TASK_VERSION = "20250812.01";

    /**
     * 另一种实现方案：按 bizKey 完成任务（{@code com.alipay.antfarm.doFarmTask}）。
     * <p>主接口 {@code doTaskSend} 被 400000040 拒绝时改用本接口；其响应不可作成败依据，
     * 调用方须用任务列表状态核对。
     */
    public static String doFarmTask(String bizKey, String taskSceneCode) {
        return TaskAlternative.request(bizKey, taskSceneCode, DO_FARM_TASK_VERSION);
    }

    /**
     * 芝麻炼金 - 查询主页信息
     */
    public static String alchemyQueryHome() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.queryHome", "[{}]");
    }

    /**
     * 芝麻炼金 - 查询攒粒日常任务列表
     */
    public static String alchemyQueryTasks() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3",
                "[{\"chInfo\":\"\",\"deliverStatus\":\"\",\"deliveryTemplateId\":\"\",\"searchSubscribeTask\":true,\"version\":\"alchemy\"}]");
    }

    /**
     * 芝麻炼金 - 查询签到任务状态
     */
    public static String alchemyQueryCheckInTasks() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists",
                "[{\"sceneCode\":\"alchemy\",\"version\":\"2025-10-22\"}]");
    }

    /**
     * 芝麻炼金 - 完成签到任务
     * @param checkInDate YYYYMMDD格式的日期字符串
     */
    public static String completeAlchemyCheckIn(String checkInDate) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask",
                "[{\"checkInDate\":\"" + checkInDate + "\",\"sceneCode\":\"alchemy\"}]");
    }

    /**
     * 芝麻炼金 - 领取奖励 (用于领取次日礼包)
     */
    public static String alchemyClaimAward() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.claimAward", "[{}]");
    }

    /**
     * 芝麻炼金 - 查询限时任务(早/中/晚饭)
     */
    public static String alchemyQueryTimeLimitedTask() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.queryTask", "[{}]");
    }

    /**
     * 芝麻炼金 - 完成限时任务(早/中/晚饭)
     * @param templateId 任务模板ID
     */
    public static String alchemyCompleteTimeLimitedTask(String templateId) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.completeTask",
                "[{\"templateId\":\"" + templateId + "\"}]");
    }

    /**
     * 芝麻炼金 - 查询主页入口列表（签到/限时补贴/阶段奖励/游戏奖励）
     * 响应 entryList: entryCode=ALCHEMY_STAGE_REWARD 时 nextDayAwardDTO.awardAvailable 标识阶段奖励可领
     * （0.1850 补：照 gr AlchemyRpcCall.queryEntryList，原样照抄 op 与参数）
     */
    public static String alchemyQueryEntryList() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.queryEntryList", "[{\"version\":\"2025-10-22\"}]");
    }

    /**
     * 芝麻炼金 - 查询可用道具（如 BOTTLE 瓶子，用后获得免耗/体力）
     * （0.1850 补：照 gr AlchemyRpcCall.queryAvailableItems，原样照抄 op 与参数）
     */
    public static String alchemyQueryAvailableItems() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.ItemRpcManager.queryAvailableItems", "[{\"bizScene\":\"ALCHEMY\"}]");
    }

    /**
     * 芝麻炼金 - 使用道具
     * @param itemId 道具 id，取自 queryAvailableItems 响应 items[].itemId
     * @param itemType 道具类型（如 BOTTLE）
     * （0.1850 补：照 gr AlchemyRpcCall.useItem，原样照抄 op 与参数）
     */
    public static String alchemyUseItem(String itemId, String itemType) {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.ItemRpcManager.useItem",
                "[{\"itemId\":\"" + itemId + "\",\"itemType\":\"" + itemType + "\"}]");
    }

    /**
     * 芝麻积分 - 查询主页宝箱
     * 响应 data: hasBox 是否有宝箱 / status（WAIT_CLAIM 可领取，HANGING 倒计时中）/ rewardAmount 奖励 / countdownSeconds
     * （0.1850 补：照 gr AlchemyRpcCall.queryPointTreasureBox，原样照抄 op 与参数）
     */
    public static String queryPointTreasureBox() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.PointHomeRpcManager.queryTreasureBox", "[{}]");
    }

    /**
     * 芝麻积分 - 开启主页宝箱
     * 响应 data: status（HANGING 进入倒计时）/ rewardAmount 奖励 / countdownSeconds 下次可开秒数
     * （0.1850 补：照 gr AlchemyRpcCall.openPointTreasureBox，原样照抄 op 与参数）
     */
    public static String openPointTreasureBox() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.PointHomeRpcManager.openTreasureBox", "[{}]");
    }

    /**
     * 芝麻炼金 - 执行炼金动作
     * 参数照 gr AlchemyRpcCall.alchemy（[{"outerNewHand":false}]）；此前 "[null]" 从未被调用过，未实证，改成 gr 实证过的参数。
     */
    public static String doAlchemy() {
        return ApplicationHook.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.alchemy", "[{\"outerNewHand\":false}]");
    }

    // ================= 保障金相关RPC方法 =================

    /**
     * 获取所有可领取的保障金
     */
    public static String queryAvailableCollectInsuredGold() {
        return ApplicationHook.requestString("com.alipay.insgiftbff.insgiftMain.queryMultiSceneWaitToGainList",
                "[{\"entrance\":\"wealth_entry\",\"eventToWaitParamDTO\":{\"giftProdCode\":\"GIFT_UNIVERSAL_COVERAGE\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]},\"helpChildParamDTO\":{\"giftProdCode\":\"GIFT_HEALTH_GOLD_CHILD\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]},\"priorityChannelParamDTO\":{\"giftProdCode\":\"GIFT_UNIVERSAL_COVERAGE\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]},\"signInParamDTO\":{\"giftProdCode\":\"GIFT_UNIVERSAL_COVERAGE\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]}}]");
    }

    /**
     * 领取保障金
     */
    public static String collectInsuredGold(JSONObject goldBallObj) {
        return ApplicationHook.requestString("com.alipay.insgiftbff.insgiftMain.gainMyAndFamilySumInsured",
                goldBallObj.toString());
    }

    // ================= 安心豆相关RPC方法 =================

    /**
     * 安心豆签到查询
     */
    public static String querySignInProcess(String appletId, String scene) {
        return ApplicationHook.requestString("com.alipay.insmarketingbff.bean.querySignInProcess",
                "[{\"appletId\":\"" + appletId + "\",\"scene\":\"" + scene + "\"}]");
    }

    /**
     * 安心豆签到触发
     */
    public static String signInTrigger(String appletId, String scene) {
        return ApplicationHook.requestString("com.alipay.insmarketingbff.bean.signInTrigger",
                "[{\"appletId\":\"" + appletId + "\",\"scene\":\"" + scene + "\"}]");
    }

    /**
     * 安心豆兑换详情查询
     */
    public static String beanExchangeDetail(String itemId) {
        return ApplicationHook.requestString("com.alipay.insmarketingbff.onestop.planTrigger",
                "[{\"extParams\":{\"itemId\":\"" + itemId + "\"}," +
                        "\"planCode\":\"bluebean_onestop\",\"planOperateCode\":\"exchangeDetail\"}]");
    }

    /**
     * 安心豆兑换
     */
    public static String beanExchange(String itemId, int pointAmount) {
        return ApplicationHook.requestString("com.alipay.insmarketingbff.onestop.planTrigger",
                "[{\"extParams\":{\"itemId\":\"" + itemId + "\",\"pointAmount\":\"" + Integer.toString(pointAmount) + "\"}," +
                        "\"planCode\":\"bluebean_onestop\",\"planOperateCode\":\"exchange\"}]");
    }

    /**
     * 查询用户账户信息
     */
    public static String queryUserAccountInfo(String pointProdCode) {
        return ApplicationHook.requestString("com.alipay.insmarketingbff.point.queryUserAccountInfo",
                "[{\"channel\":\"HiChat\",\"pointProdCode\":\"" + pointProdCode + "\",\"pointUnitType\":\"COUNT\"}]");
    }

    // ================= 年度回顾相关RPC方法 =================

    public static final String ANNUAL_REVIEW_OPERATION_IDENTIFY =
            "independent_component_program2025111803036407";
    public static final String ANNUAL_REVIEW_COMPONENT_PREFIX =
            "independent_component_task_reward_v2_02888775";
    public static final String ANNUAL_REVIEW_QUERY_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_query";
    public static final String ANNUAL_REVIEW_APPLY_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_apply";
    public static final String ANNUAL_REVIEW_PROCESS_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_process";
    public static final String ANNUAL_REVIEW_GET_REWARD_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_get_reward";

    /**
     * 年度回顾 - 查询任务列表
     */
    public static String annualReviewQueryTasks() {
        try {
            JSONObject body = new JSONObject();
            body.put("channel", "share");
            body.put("cityCode", "110000");
            body.put("operationParamIdentify", ANNUAL_REVIEW_OPERATION_IDENTIFY);
            body.put("source", ANNUAL_REVIEW_QUERY_COMPONENT);

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_QUERY_COMPONENT, new JSONObject());
            body.put("components", components);

            return ApplicationHook.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 年度回顾 - 领取单个任务（apply）
     */
    public static String annualReviewApplyTask(String code) {
        try {
            JSONObject body = new JSONObject();
            body.put("channel", "share");
            body.put("cityCode", "110000");
            body.put("operationParamIdentify", ANNUAL_REVIEW_OPERATION_IDENTIFY);
            body.put("source", ANNUAL_REVIEW_APPLY_COMPONENT);

            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("consultAfterLuckDraw", "false");
            compBody.put("skipLuckDrawConsult", "true");

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_APPLY_COMPONENT, compBody);

            body.put("components", components);

            return ApplicationHook.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 年度回顾 - 提交任务完成（process）
     */
    public static String annualReviewProcessTask(String code, String recordNo) {
        try {
            JSONObject body = new JSONObject();
            body.put("channel", "share");
            body.put("cityCode", "110000");
            body.put("operationParamIdentify", ANNUAL_REVIEW_OPERATION_IDENTIFY);
            body.put("source", ANNUAL_REVIEW_PROCESS_COMPONENT);

            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("recordNo", recordNo);

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_PROCESS_COMPONENT, compBody);

            body.put("components", components);

            return ApplicationHook.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 年度回顾 - 领取奖励（get_reward）
     */
    public static String annualReviewGetReward(String code, String recordNo) {
        try {
            JSONObject body = new JSONObject();
            body.put("channel", "share");
            body.put("cityCode", "110000");
            body.put("operationParamIdentify", ANNUAL_REVIEW_OPERATION_IDENTIFY);
            body.put("source", ANNUAL_REVIEW_GET_REWARD_COMPONENT);

            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("consultAfterLuckDraw", "false");
            compBody.put("recordNo", recordNo);
            compBody.put("skipLuckDrawConsult", "true");

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_GET_REWARD_COMPONENT, compBody);

            body.put("components", components);

            return ApplicationHook.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /* 天天猜大盘涨跌（XR AntMember.js 原样：三调用都带 headers h5appid=68687158） */
    private static final String STOCK_GUESS_HEADERS = "\"headers\":{\"h5appid\":\"68687158\"}";

    public static String queryLotteryInfos() {
        return ApplicationHook.requestString("com.alipay.finscbff.activitiesV2.lotteryInfo.queryLotteryInfos",
                "[{\"isFirst\":true}]", STOCK_GUESS_HEADERS);
    }

    public static String queryBettingInfo(String direction) {
        return ApplicationHook.requestString("com.alipay.finscbff.activitiesV2.betting.queryBettingInfo",
                "[{\"direction\":\"" + direction + "\",\"version\":2}]", STOCK_GUESS_HEADERS);
    }

    public static String doBetting(String direction, String points) {
        return ApplicationHook.requestString("com.alipay.finscbff.activitiesV2.betting.doBetting",
                "[{\"direction\":\"" + direction + "\",\"points\":\"" + points + "\"}]", STOCK_GUESS_HEADERS);
    }

    // ===== 赚工分（职业权益中心，照 gr 2.1.5 移植 2026-12-25）=====
    private static final String JOB_RIGHT_OPERATION_ID = "independent_component_program2024121902034600";
    private static final String JIAOFEI_QUERY_COMPONENT =
            "independent_component_task_reward_01961455_independent_component_task_reward_query";
    private static final String JIAOFEI_APPLY_COMPONENT =
            "independent_component_task_reward_01961455_independent_component_task_reward_apply";
    private static final String JIAOFEI_PROCESS_COMPONENT =
            "independent_component_task_reward_01961455_independent_component_task_reward_process";
    private static final String JIAOFEI_SIGNIN_COMPONENT =
            "independent_component_sign_in_01961456_independent_component_sign_in";
    private static final String JIAOFEI_SIGNIN_CODE = "SIG2025010702647012";

    public static String jiaoFeiProgramInvoke(JSONObject components) {
        try {
            JSONObject body = new JSONObject();
            body.put("channel", "job-right-center");
            body.put("operationParamIdentify", JOB_RIGHT_OPERATION_ID);
            body.put("source", "job-right-center");
            body.put("components", components);
            return ApplicationHook.requestString("alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString());
        } catch (Throwable th) {
            return null;
        }
    }

    public static String jiaoFeiCardQueryTask() {
        try {
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_QUERY_COMPONENT, new JSONObject());
            return jiaoFeiProgramInvoke(components);
        } catch (Throwable th) {
            return null;
        }
    }

    public static String jiaoFeiCardApplyTask(String code) {
        try {
            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_APPLY_COMPONENT, compBody);
            return jiaoFeiProgramInvoke(components);
        } catch (Throwable th) {
            return null;
        }
    }

    public static String jiaoFeiCardProcessTask(String code, String recordNo) {
        try {
            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("outBizNo", System.currentTimeMillis());
            compBody.put("recordNo", recordNo);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_PROCESS_COMPONENT, compBody);
            return jiaoFeiProgramInvoke(components);
        } catch (Throwable th) {
            return null;
        }
    }

    public static String jiaoFeiCardSignIn() {
        try {
            JSONObject component = new JSONObject();
            component.put("code", JIAOFEI_SIGNIN_CODE);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_SIGNIN_COMPONENT, component);
            return jiaoFeiProgramInvoke(components);
        } catch (Throwable th) {
            return null;
        }
    }

    /* 积分许愿 wishCamp（照 F 3.9.2）：batchDecide→playId，consult→剩余/单次/主订单，wishMake 扣积分 */
    public static String wishCampBatchDecide() {
        try {
            JSONObject sp = new JSONObject();
            sp.put("innerSource", ""); sp.put("source", ""); sp.put("unid", "");
            JSONObject body = new JSONObject();
            body.put("sourcePassMap", sp);
            return ApplicationHook.requestString(
                    "com.alipay.amic.biz.rpc.activity.h5.WishCampFacade.batchDecide",
                    new JSONArray().put(body).toString());
        } catch (Throwable e) { return null; }
    }

    public static String wishCampConsult(String playId) {
        try {
            JSONObject sp = new JSONObject();
            sp.put("innerSource", ""); sp.put("source", ""); sp.put("unid", "");
            JSONObject body = new JSONObject();
            body.put("operation", "wishCampConsult");
            body.put("outBizNo", wishOutBizNo());
            body.put("playId", playId);
            body.put("sourcePassMap", sp);
            return ApplicationHook.requestString(
                    "com.alipay.amic.biz.rpc.activity.h5.PlayConsultFacade.consult",
                    new JSONArray().put(body).toString());
        } catch (Throwable e) { return null; }
    }

    public static String wishCampMake(String playId, String mainOrderId, int costPoint) {
        try {
            JSONObject params = new JSONObject();
            params.put("costPoint", costPoint);
            params.put("mainOrderId", mainOrderId);
            JSONObject sp = new JSONObject();
            sp.put("innerSource", ""); sp.put("source", ""); sp.put("unid", "");
            JSONObject body = new JSONObject();
            body.put("operation", "wishCampWishMake");
            body.put("outBizNo", wishOutBizNo());
            body.put("params", params);
            body.put("playId", playId);
            body.put("sourcePassMap", sp);
            return ApplicationHook.requestString(
                    "com.alipay.amic.biz.rpc.activity.h5.PlayTriggerFacade.trigger",
                    new JSONArray().put(body).toString());
        } catch (Throwable e) { return null; }
    }

    private static String wishOutBizNo() {
        return RandomUtil.nextInt(10000000, 99999999) + "-" + System.currentTimeMillis() + "-outBizNo";
    }
}
