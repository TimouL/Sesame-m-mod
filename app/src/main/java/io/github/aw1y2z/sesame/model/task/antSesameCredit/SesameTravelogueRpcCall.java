package io.github.aw1y2z.sesame.model.task.antSesameCredit;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;

/**
 * 芝麻粒乐游记 mtop 调用（反编译自 XR 云脚本 {@code 芝麻粒乐游记.js}）。
 * <p>接口与请求参数均来自该脚本的反编译（execute_57757c5e.dis.txt），未凭空编造：
 * <ul>
 * <li>登录：{@code mtop.alisports.messi.user.auth.query}，data {@code {"forceRefresh":true}}，
 * apiVersion "2.0"，取响应 {@code data.ssoToken} 作为后续调用的 accessToken / alty_sso_token。</li>
 * <li>首页 / 城市列表 / 切城市 / 查奖励 / 选奖：data 与 headers 均按脚本原样拼装，
 * headers 固定 {@code {"alty_ext":"version=2","alty_sso_token":ssoToken}}。</li>
 * <li>任务中心 predone / queryusertaskdetail / done：data 为
 * {@code {"extendParams":"{\"chn\":\"\",\"dis-point\":\"a21i0.leyouji_zml.0.0\"}","taskId":N}}，
 * 其中 done 带 needWua=true，其余不带。</li>
 * <li>forward：data 含 accessToken / extendData({@code {"chn":""}}) / playingKey，
 * 有上一任务时追加 extraData({@code {"backwardTaskId":taskId}})，needWua=true。</li>
 * <li>queryExchangeAward：data {}，无 headers，仅用于提醒待领奖励（不自动兑换）。</li>
 * </ul>
 * <p>返回原始响应字符串；mtop 失败时 MtopCaller 返回 null，调用方只记日志、不抛异常。
 */
public class SesameTravelogueRpcCall {

    private static final String API_AUTH_QUERY = "mtop.alisports.messi.user.auth.query";
    private static final String API_INDEX = "mtop.alisports.play.sesamedog.index";
    private static final String API_LIST_RECORD = "mtop.alisports.play.sesamedog.listparticipateplayingrecord";
    private static final String API_CHANGE_RECORD = "mtop.alisports.play.sesamedog.changecurplayingrecord";
    private static final String API_QUERY_AWARD = "mtop.alisports.play.sesamedog.queryaward";
    private static final String API_CHOOSE_AWARD = "mtop.alisports.play.sesamedog.chooseawardplay";
    private static final String API_PREDONE = "mtop.alisports.messi.taskcenter.predone";
    private static final String API_QUERY_TASK_DETAIL = "mtop.alisports.activity.taskcenter.queryusertaskdetail";
    private static final String API_DONE = "mtop.alisports.activity.taskcenter.done";
    private static final String API_QUERY_EXCHANGE_AWARD = "mtop.alisports.play.sesamedog.queryExchangeAward";
    private static final String API_FORWARD = "mtop.alisports.play.sesamedog.forward";

    /** 任务中心统一的 dis-point（脚本写死的值）。 */
    private static final String TASK_DIS_POINT = "a21i0.leyouji_zml.0.0";

    private static ClassLoader loader() {
        return ApplicationHook.getClassLoader();
    }

    /** alty 请求头：version=2 + ssoToken（脚本里每个带 headers 的调用都一样）。 */
    private static String altyHeaders(String ssoToken) {
        try {
            JSONObject headers = new JSONObject();
            headers.put("alty_ext", "version=2");
            headers.put("alty_sso_token", ssoToken == null ? "" : ssoToken);
            return headers.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 登录取 ssoToken（apiVersion 须为 "2.0"，脚本原样）。 */
    public static String queryAuth() {
        return MtopCaller.call(loader(), API_AUTH_QUERY, "{\"forceRefresh\":true}",
                null, false, false, 15000, "2.0");
    }

    /** 乐游记首页：当前城市进度、站点、芝麻粒余额。 */
    public static String index(String ssoToken) {
        try {
            JSONObject extendData = new JSONObject();
            extendData.put("exposureNum", 0);
            extendData.put("dogVersion", "3.0");
            JSONObject data = new JSONObject();
            data.put("accessToken", ssoToken == null ? "" : ssoToken);
            data.put("extendData", extendData.toString());
            return MtopCaller.call(loader(), API_INDEX, data.toString(),
                    altyHeaders(ssoToken), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 参与中的游玩记录（城市列表）。data 为空对象。 */
    public static String listParticipatePlayingRecord(String ssoToken) {
        return MtopCaller.call(loader(), API_LIST_RECORD, "{}",
                altyHeaders(ssoToken), false, false, 15000);
    }

    /** 切换当前城市。 */
    public static String changeCurPlayingRecord(String ssoToken, String playingRecordId) {
        try {
            JSONObject data = new JSONObject();
            data.put("playingRecordId", playingRecordId);
            return MtopCaller.call(loader(), API_CHANGE_RECORD, data.toString(),
                    altyHeaders(ssoToken), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 查奖励（城市奖品列表）。 */
    public static String queryAward(String ssoToken) {
        try {
            JSONObject data = new JSONObject();
            data.put("extendData", "{\"channelSource\":\"multiPlaying\"}");
            data.put("pageSize", 10);
            return MtopCaller.call(loader(), API_QUERY_AWARD, data.toString(),
                    altyHeaders(ssoToken), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 选奖玩法（自动选第一个奖品）。 */
    public static String chooseAwardPlay(String ssoToken, String awardId) {
        try {
            JSONObject data = new JSONObject();
            data.put("awardKey", awardId);
            data.put("extendData", "{\"chn\":\"\"}");
            return MtopCaller.call(loader(), API_CHOOSE_AWARD, data.toString(),
                    altyHeaders(ssoToken), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 任务中心请求参数（predone / queryusertaskdetail / done 三接口共用）。 */
    private static String taskCenterData(long taskId) {
        try {
            JSONObject extendParams = new JSONObject();
            extendParams.put("chn", "");
            extendParams.put("dis-point", TASK_DIS_POINT);
            JSONObject data = new JSONObject();
            data.put("extendParams", extendParams.toString());
            data.put("taskId", taskId);
            return data.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 任务预完成。 */
    public static String predone(long taskId) {
        String data = taskCenterData(taskId);
        if (data == null) {
            return null;
        }
        return MtopCaller.call(loader(), API_PREDONE, data, null, false, false, 15000);
    }

    /** 查任务详情（含 browseTime）。 */
    public static String queryUserTaskDetail(long taskId) {
        String data = taskCenterData(taskId);
        if (data == null) {
            return null;
        }
        return MtopCaller.call(loader(), API_QUERY_TASK_DETAIL, data, null, false, false, 15000);
    }

    /** 任务完成（脚本原样带 needWua=true）。 */
    public static String done(long taskId) {
        String data = taskCenterData(taskId);
        if (data == null) {
            return null;
        }
        return MtopCaller.call(loader(), API_DONE, data, null, false, true, 15000);
    }

    /** 查可兑换奖励（仅提醒用，不自动兑换）。data 为空对象，无 headers。 */
    public static String queryExchangeAward() {
        return MtopCaller.call(loader(), API_QUERY_EXCHANGE_AWARD, "{}", null, false, false, 15000);
    }

    /**
     * 临时调试（2026-12-10，用完删）：查乐游记 queryaward 回包，看 cityList 里有没有未开通城市。
     * 走 mod 自己的 queryAward（带 alty 请求头）。只记城市结构摘要，不记 token。
     */
    public static String debugQueryAwardCityList() {
        try {
            String authResp = queryAuth();
            if (authResp == null || authResp.isEmpty()) {
                return "乐游记城市列表调试：登录取 ssoToken 失败";
            }
            String ssoToken = parseSsoToken(authResp);
            if (ssoToken == null || ssoToken.isEmpty()) {
                // 诊断：只记回包结构（顶层键、retCode、data 有无与键），不记 token 值。
                StringBuilder diag = new StringBuilder("乐游记城市列表调试：登录未返回 ssoToken | 回包结构：");
                try {
                    JSONObject jo = new JSONObject(authResp);
                    diag.append("顶层键[");
                    java.util.Iterator<String> keys = jo.keys();
                    boolean first = true;
                    while (keys.hasNext()) {
                        if (!first) {
                            diag.append(",");
                        }
                        first = false;
                        diag.append(keys.next());
                    }
                    diag.append("] retCode=").append(jo.optString("retCode", jo.optString("ret", "")))
                            .append(" success=").append(jo.opt("success"));
                    JSONObject data = jo.optJSONObject("data");
                    if (data == null) {
                        String dataStr = jo.optString("data", "");
                        diag.append(" data=").append(dataStr.isEmpty() ? "无" : "字符串" + dataStr.length() + "字符");
                    } else {
                        diag.append(" data键[");
                        java.util.Iterator<String> dkeys = data.keys();
                        first = true;
                        while (dkeys.hasNext()) {
                            if (!first) {
                                diag.append(",");
                            }
                            first = false;
                            diag.append(dkeys.next());
                        }
                        diag.append("]");
                    }
                } catch (Throwable t) {
                    diag.append("解析失败，长度=").append(authResp.length());
                }
                return diag.toString();
            }
            String awardResp = queryAward(ssoToken);
            if (awardResp == null || awardResp.isEmpty()) {
                return "乐游记城市列表调试：queryaward 无响应";
            }
            JSONObject jo = new JSONObject(awardResp);
            JSONObject data = jo.optJSONObject("data");
            if (data == null) {
                String dataStr = jo.optString("data", "");
                if (!dataStr.isEmpty()) {
                    try {
                        data = new JSONObject(dataStr);
                    } catch (Throwable ignored) {
                        data = null;
                    }
                }
            }
            if (data == null) {
                data = jo;
            }
            JSONArray cityList = data.optJSONArray("cityList");
            StringBuilder sb = new StringBuilder();
            sb.append("乐游记城市列表调试：cityList共").append(cityList == null ? 0 : cityList.length()).append("个\n");
            if (cityList != null) {
                for (int i = 0; i < cityList.length(); i++) {
                    JSONObject c = cityList.optJSONObject(i);
                    if (c == null) {
                        continue;
                    }
                    sb.append(i).append(": cityName=").append(c.optString("cityName", ""))
                            .append(" cityId=").append(c.optString("cityId", ""))
                            .append(" | 字段[");
                    java.util.Iterator<String> keys = c.keys();
                    boolean first = true;
                    while (keys.hasNext()) {
                        if (!first) {
                            sb.append(",");
                        }
                        first = false;
                        sb.append(keys.next());
                    }
                    sb.append("] | 状态类=")
                            .append(c.optString("state", c.optString("status",
                                    c.optString("nodeState", c.optString("playingState",
                                            c.optString("openState", ""))))))
                            .append("\n");
                }
            }
            JSONObject cur = data.optJSONObject("currentCity");
            sb.append("currentCity: cityName=").append(cur == null ? "" : cur.optString("cityName", ""))
                    .append(" cityId=").append(cur == null ? "" : cur.optString("cityId", "")).append("\n");
            JSONArray awardList = data.optJSONArray("awardList");
            sb.append("awardList: ").append(awardList == null ? 0 : awardList.length()).append("个");
            return sb.toString();
        } catch (Throwable t) {
            return "乐游记城市列表调试异常：" + t;
        }
    }

    /** 取 ssoToken：顶层或 data 里都试（与 AntSesameCredit.parseSsoToken 同逻辑）。 */
    private static String parseSsoToken(String authResp) {
        try {
            JSONObject jo = new JSONObject(authResp);
            String token = jo.optString("ssoToken", "");
            if (!token.isEmpty()) {
                return token;
            }
            JSONObject data = jo.optJSONObject("data");
            if (data != null) {
                token = data.optString("ssoToken", "");
                if (!token.isEmpty()) {
                    return token;
                }
            }
            String dataStr = jo.optString("data", "");
            if (!dataStr.isEmpty()) {
                try {
                    JSONObject d = new JSONObject(dataStr);
                    token = d.optString("ssoToken", "");
                    if (!token.isEmpty()) {
                        return token;
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 前进（消耗 5 颗芝麻粒玩一次）。
     *
     * @param backwardTaskId 上一轮浏览任务的 taskId（首轮传 null，脚本只在有值时才带 extraData）
     */
    public static String forward(String ssoToken, String playingKey, String backwardTaskId) {
        try {
            JSONObject extendData = new JSONObject();
            extendData.put("chn", "");
            JSONObject data = new JSONObject();
            data.put("accessToken", ssoToken == null ? "" : ssoToken);
            data.put("extendData", extendData.toString());
            data.put("playingKey", playingKey);
            if (backwardTaskId != null && !backwardTaskId.isEmpty()) {
                JSONObject extraData = new JSONObject();
                extraData.put("backwardTaskId", backwardTaskId);
                data.put("extraData", extraData.toString());
            }
            return MtopCaller.call(loader(), API_FORWARD, data.toString(), null, false, true, 15000);
        } catch (Throwable t) {
            return null;
        }
    }
}
