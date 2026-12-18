package io.github.aw1y2z.sesame.model.task.xlight;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * xlight 广告互动共享 RPC 助手：facade + interaction.create/finish，纯 RPC，无 UI。
 * <p>链路（XR §5.5、2026-12-01 11:18 分身轮次抓包实证）：
 * <pre>
 * facade（com.alipay.adexchange.ad.facade.xlightPlugin）
 *   → 响应 playingResult.playingBizId（当次现发，只在当次有效）+
 *      playingResult.eventRewardDetail.eventRewardInfoList[]（奖励卡）
 * finish（com.alipay.adtask.biz.mobilegw.service.interaction.finish）
 *   → {extendInfo:{iepTaskSceneCode,iepTaskType}, playBizId, playEventInfo:&lt;卡片 JSON 原样&gt;, source:"staticLinkFeed"}
 * </pre>
 * finish 的 playEventInfo 直接用 facade 返回的卡片 JSONObject 原样，不重建字段
 * （抓包证实：finish 请求里的卡片与 facade 响应里的卡片逐字段一致）。
 * 响应里的 rewardPrice 是 0，克数在卡片的 rewardNumber 里。
 * <p>丰收扩展（BABA_FARM_EXPAND_FEEDS，XR AntOrchard.js [65] Aa 反汇编）走同一 family
 * 的另一条线：create（spaceCode）→ finish（playBizId + source），不经过 facade，
 * 也不带 extendInfo/playEventInfo；finish 响应里 rewardInfo[0].rewardPrice 就是克数。
 */
public final class XlightRpcCall {

    private XlightRpcCall() {
    }

    public static final String FACADE_OP = "com.alipay.adexchange.ad.facade.xlightPlugin";
    public static final String FINISH_OP = "com.alipay.adtask.biz.mobilegw.service.interaction.finish";
    public static final String CREATE_OP = "com.alipay.adtask.biz.mobilegw.service.interaction.create";

    /**
     * finish 的 errCode（544 个历史 adtask 实包 + 2026-12-18 分身实测）：
     * 0 正常；602 发奖失败，每次都是当天最后一包——<b>唯一的到头信号</b>，
     * facade 到头后照样给卡；600 达到频控限制、051 偶发，后续仍能成功，
     * 这两个不许关当天门。
     */
    public static final String FINISH_EXHAUSTED = "602";
    public static final String FINISH_RATE_LIMITED = "600";
    public static final String FINISH_TRANSIENT = "051";

    /** 丰收扩展 spaceCode（XR AntOrchard.js [65] Aa）。 */
    public static final String SPACE_CODE_EXPAND_FEEDS = "BABA_FARM_EXPAND_FEEDS";

    /** facade 固定参数（2026-12-01 11:18 分身轮次抓包实证，只换 session 与 spaceCode）。 */
    private static final String UNION_APP_ID = "2060090000304921";
    private static final String SDK_VERSION = "4.28.66";
    private static final String PAGE_FROM = "ch_url-https://render.alipay.com/p/yuyan/180020010001263018/game.html";
    private static final String PAGE_URL_TEMPLATE = "https://render.alipay.com/p/yuyan/180020010001256918/multi-stage-task.html?caprMode=sync&spaceCodeFeeds=%s&usePlayLink=true";

    /** facade 一次调用的结果：当次现发的 playingBizId + 奖励卡片（原样 JSONObject）。 */
    public static final class FacadeResult {
        public final String playingBizId;
        public final List<JSONObject> cards;
        /**
         * 响应顶层 retCode 原样（缺失为 ""）。只作诊断材料、不作判定：
         * 217「cheating traffic」带卡是正常形态（XR 抓包 101/103），
         * 到头与否只有 finish 的 errCode 说了算。
         */
        public final String retCode;

        public FacadeResult(String playingBizId, List<JSONObject> cards) {
            this(playingBizId, cards, "");
        }

        public FacadeResult(String playingBizId, List<JSONObject> cards, String retCode) {
            this.playingBizId = playingBizId;
            this.cards = cards;
            this.retCode = retCode == null ? "" : retCode;
        }
    }

    /** 调一次 facade，返回原始响应字符串（为空或抛异常由调用方处理）。 */
    public static String facade(String spaceCode) {
        return facade(spaceCode, null);
    }

    /**
     * 0.1888：调一次 facade，{@code pageUrl} 为服务端广告 jumpUrl（当前值）；
     * 为 null 时用模板（旧行为，作兜底）。
     */
    public static String facade(String spaceCode, String pageUrl) {
        String session = buildSession();
        return ApplicationHook.requestString(FACADE_OP, buildFacadeParams(spaceCode, session, pageUrl));
    }

    /**
     * 解析 facade 响应：取 playingBizId 与奖励卡片列表。
     * 响应为空、解析失败返回 null；playingBizId 缺失时结果里 playingBizId 为 null、cards 为空。
     */
    public static FacadeResult parseFacade(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(resp);
            String retCode = root.optString("retCode", "");
            JSONObject playingResult = root.optJSONObject("playingResult");
            if (playingResult == null) {
                return new FacadeResult(null, new ArrayList<>(), retCode);
            }
            String playingBizId = playingResult.optString("playingBizId", null);
            if (playingBizId != null && playingBizId.isEmpty()) {
                playingBizId = null;
            }
            List<JSONObject> cards = new ArrayList<>();
            JSONObject detail = playingResult.optJSONObject("eventRewardDetail");
            JSONArray list = detail == null ? null : detail.optJSONArray("eventRewardInfoList");
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject card = list.optJSONObject(i);
                    if (card != null) {
                        cards.add(card);
                    }
                }
            }
            return new FacadeResult(playingBizId, cards, retCode);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * finish 一张奖励卡：playEventInfo 直接用 facade 返回的卡片 JSON 原样。
     * 返回原始响应字符串（为空或抛异常由调用方处理）。
     */
    public static String finish(String sceneCode, String taskType, String playingBizId, JSONObject card) {
        try {
            JSONObject req = new JSONObject();
            JSONObject extendInfo = new JSONObject();
            extendInfo.put("iepTaskSceneCode", sceneCode);
            extendInfo.put("iepTaskType", taskType);
            req.put("extendInfo", extendInfo);
            req.put("playBizId", playingBizId);
            req.put("playEventInfo", card);
            req.put("source", "staticLinkFeed");
            JSONArray arr = new JSONArray();
            arr.put(req);
            return ApplicationHook.requestString(FINISH_OP, arr.toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** finish 响应是否成功：errCode == "0" 且 success == true。 */
    public static boolean isFinishSuccess(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(resp);
            return "0".equals(jo.optString("errCode")) && jo.optBoolean("success", false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** finish 响应的 errCode（解析失败返回 ""，便于区分 600 频控等业务失败）。 */
    public static String finishErrCode(String resp) {
        if (resp == null || resp.isEmpty()) {
            return "";
        }
        try {
            return new JSONObject(resp).optString("errCode", "");
        } catch (Throwable t) {
            return "";
        }
    }

    /** finish 响应的服务端文案（errMsg/errMessage/resultDesc，取不到为 ""），诊断用。 */
    public static String finishErrMessage(String resp) {
        if (resp == null || resp.isEmpty()) {
            return "";
        }
        try {
            JSONObject jo = new JSONObject(resp);
            for (String field : new String[]{"errMsg", "errMessage", "errorMsg", "resultDesc", "memo"}) {
                String v = jo.optString(field, "").trim();
                if (!v.isEmpty()) {
                    return v;
                }
            }
            return "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** 丰收扩展 create 的结果：是否已达每日上限 + 当次现发的 playBizId。 */
    public static final class CreateResult {
        public final boolean reachFrequencyLimit;
        public final String playingBizId;

        public CreateResult(boolean reachFrequencyLimit, String playingBizId) {
            this.reachFrequencyLimit = reachFrequencyLimit;
            this.playingBizId = playingBizId;
        }
    }

    /**
     * 丰收扩展 create：spaceCode 固定 BABA_FARM_EXPAND_FEEDS。
     * 请求体照 XR [65] Aa 的参数片段拼成数组（source + spaceCode）；响应为空或抛异常由调用方处理。
     */
    public static String createExpandFeeds() {
        return ApplicationHook.requestString(CREATE_OP,
                "[{\"source\":\"staticLinkFeed\",\"spaceCode\":\"" + SPACE_CODE_EXPAND_FEEDS + "\"}]");
    }

    /**
     * 解析 create 响应：frequencyLimitInfo.reachFrequencyLimit + interactionInfo.playBizId。
     * 响应为空、解析失败返回 null。
     */
    public static CreateResult parseCreate(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(resp);
            JSONObject freq = root.optJSONObject("frequencyLimitInfo");
            boolean limited = freq != null && freq.optBoolean("reachFrequencyLimit", false);
            JSONObject info = root.optJSONObject("interactionInfo");
            String playBizId = info == null ? null : info.optString("playBizId", null);
            if (playBizId != null && playBizId.isEmpty()) {
                playBizId = null;
            }
            return new CreateResult(limited, playBizId);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 丰收扩展 finish：只带 playBizId + source，不带 extendInfo/playEventInfo
     * （与 xlight 多阶段任务的 finish 不同，照 XR [65] Aa 的参数片段）。
     * 返回原始响应字符串（为空或抛异常由调用方处理）。
     */
    public static String finishExpand(String playingBizId) {
        return ApplicationHook.requestString(FINISH_OP,
                "[{\"playBizId\":\"" + playingBizId + "\",\"source\":\"staticLinkFeed\"}]");
    }

    /**
     * 丰收扩展 finish 响应的奖励克数：rewardInfo[0].rewardPrice。
     * 响应为空、解析失败、无奖励时返回 -1。
     */
    public static int parseExpandFinish(String resp) {
        if (resp == null || resp.isEmpty()) {
            return -1;
        }
        try {
            JSONObject root = new JSONObject(resp);
            JSONArray rewardInfo = root.optJSONArray("rewardInfo");
            if (rewardInfo == null || rewardInfo.length() == 0) {
                return -1;
            }
            JSONObject first = rewardInfo.optJSONObject(0);
            if (first == null) {
                return -1;
            }
            return first.optInt("rewardPrice", -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** session 现拼：u_ + 5 个随机小写字母数字 + _ + 毫秒时间戳的 16 进制（抓到的例子：u_vns48_1a22f9c8322）。 */
    private static String buildSession() {
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        Random r = new Random();
        StringBuilder sb = new StringBuilder("u_");
        for (int i = 0; i < 5; i++) {
            sb.append(chars.charAt(r.nextInt(chars.length())));
        }
        sb.append('_').append(Long.toHexString(System.currentTimeMillis()));
        return sb.toString();
    }

    /** facade 参数：照抄 2026-12-01 11:18 分身轮次抓到的真实请求，只换 session 与 spaceCode。 */
    private static String buildFacadeParams(String spaceCode, String session) {
        return buildFacadeParams(spaceCode, session, null);
    }

    /** facade 参数（0.1888：pageUrl 为服务端广告 jumpUrl 时用它，null 时用模板）。 */
    private static String buildFacadeParams(String spaceCode, String session, String pageUrl) {
        String url = (pageUrl == null || pageUrl.isEmpty())
                ? String.format(PAGE_URL_TEMPLATE, spaceCode) : pageUrl;
        return "[{\"positionRequest\":{\"extMap\":{},\"referInfo\":{},\"searchInfo\":{},"
                + "\"spaceCode\":\"" + spaceCode + "\"},"
                + "\"sdkPageInfo\":{\"adComponentType\":\"FEEDS\",\"adComponentVersion\":\"" + SDK_VERSION + "\","
                + "\"enableFusion\":true,\"networkType\":\"WIFI\","
                + "\"pageFrom\":\"" + PAGE_FROM + "\","
                + "\"pageNo\":1,"
                + "\"pageUrl\":\"" + url + "\","
                + "\"session\":\"" + session + "\","
                + "\"unionAppId\":\"" + UNION_APP_ID + "\",\"usePlayLink\":\"true\","
                + "\"xlightRuntimeSDKversion\":\"" + SDK_VERSION + "\",\"xlightSDKType\":\"h5\",\"xlightSDKVersion\":\"" + SDK_VERSION + "\"}}]";
    }
}
