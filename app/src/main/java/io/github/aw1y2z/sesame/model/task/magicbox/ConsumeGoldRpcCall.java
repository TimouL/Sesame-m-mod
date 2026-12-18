package io.github.aw1y2z.sesame.model.task.magicbox;

import java.util.UUID;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

public class ConsumeGoldRpcCall {
    // private static final String VERSION = "20230522";

    // 接口名常量：诊断日志要带接口名，和请求共用一份，免得两处写漂移
    public static final String API_TASK_V2_INDEX = "alipay.mobile.ipsponsorprod.consume.gold.taskV2.index";
    public static final String API_INDEX = "alipay.mobile.ipsponsorprod.consume.gold.index";
    public static final String API_SIGNIN_CALENDAR = "alipay.mobile.ipsponsorprod.consume.gold.task.signin.calendar";
    public static final String API_OPEN_BOX = "alipay.mobile.ipsponsorprod.consume.gold.task.openBoxAward";
    public static final String API_TASK_V2_TRIGGER = "alipay.mobile.ipsponsorprod.consume.gold.taskV2.trigger";
    public static final String API_PROMO_TRIGGER = "alipay.mobile.ipsponsorprod.consume.gold.index.promo.trigger";
    public static final String API_ADVERTISEMENT = "alipay.mobile.ipsponsorprod.consume.gold.send.promo.advertisement";

    private static String getRequestId() {
        StringBuilder sb = new StringBuilder();
        for (String str : UUID.randomUUID().toString().split("-")) {
            sb.append(str.substring(str.length() / 2));
        }
        return sb.toString().toUpperCase();
    }

    public static String taskV2Index(String taskSceneCode) {
        return ApplicationHook.requestString(API_TASK_V2_INDEX,
                "[{\"alipayAppVersion\":\"10.5.36.8100\",\"appClient\":\"Android\",\"appSource\":\"consumeGold\",\"cacheMap\":{},\"clientTraceId\":\""
                        + UUID.randomUUID().toString()
                        + "\",\"clientVersion\":\"6.3.0\",\"favoriteStatus\":\"LowVersion\",\"taskSceneCode\":\""
                        + taskSceneCode + "\",\"userType\":\"new\"}]");
    }

    public static String consumeGoldIndex() {
        return ApplicationHook.requestString(API_INDEX,
                "[{\"appSource\":\"consumeGold\",\"cacheMap\":{},\"clientTraceId\":\""
                        + UUID.randomUUID().toString()
                        + "\",\"clientVersion\":\"6.3.0\",\"favoriteStatus\":\"LowVersion\"}]");
    }

    public static String signinCalendar() {
        return ApplicationHook.requestString(API_SIGNIN_CALENDAR,
                "[{}]");
    }

    public static String openBoxAward() {
        return ApplicationHook.requestString(API_OPEN_BOX,
                "[{\"actionAwardDetails\":[{\"actionType\":\"date_sign_start\"}],\"bizType\":\"CONSUME_GOLD\",\"boxType\":\"CONSUME_GOLD_SIGN_DATE\",\"clientVersion\":\"6.3.0\",\"timeScaleType\":0,\"userType\":\"new\"}]");
    }

    public static String taskV2TriggerSignUp(String taskId) {
        return ApplicationHook.requestString(API_TASK_V2_TRIGGER,
                "[{\"taskId\":\"" + taskId + "\",\"triggerAction\":\"SIGN_UP\"}]");
    }

    public static String taskV2TriggerSend(String taskId) {
        return ApplicationHook.requestString(API_TASK_V2_TRIGGER,
                "[{\"taskId\":\"" + taskId + "\",\"triggerAction\":\"SEND\"}]");
    }

    public static String taskV2TriggerReceive(String taskId) {
        return ApplicationHook.requestString(API_TASK_V2_TRIGGER,
                "[{\"taskId\":\"" + taskId + "\",\"triggerAction\":\"RECEIVE\"}]");
    }

    public static String promoTrigger() {
        return ApplicationHook.requestString(API_PROMO_TRIGGER,
                "[{\"appSource\":\"consumeGold\",\"cacheMap\":{},\"clientTraceId\":\""
                        + UUID.randomUUID().toString()
                        + "\",\"clientVersion\":\"6.3.0\",\"favoriteStatus\":\"UnFavorite\",\"requestId\":\""
                        + getRequestId() + "\"}]");
    }

    public static String advertisement(String outBizNo) {
        return ApplicationHook.requestString(API_ADVERTISEMENT,
                "[{\"appSource\":\"consumeGold\",\"cacheMap\":{},\"clientTraceId\":\""
                        + UUID.randomUUID().toString()
                        + "\",\"clientVersion\":\"6.3.0\",\"favoriteStatus\":\"UnFavorite\",\"outBizNo\":\""
                        + outBizNo
                        + "\",\"type\":\"HOME_PROMO_ADVERTISEMENT\",\"userType\":\"new\"}]");
    }
}