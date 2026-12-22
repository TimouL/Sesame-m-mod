package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.Calendar;
import java.util.TimeZone;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 天天赚现金（2026-12-12 原样移植自 Sesame-F DailyCash，与玩赚支付宝同活动
 * SIGN_TASK_CENTER、不同入口 source=sousuo；用户要亲自对比两套打法，玩赚代码不动）：
 * ① signStatusQuery 查 signInfo.signDayInfos，定位今日项（signDate=今日零点毫秒），
 * 未签且签到开关开：取今日项 sceneCode 填 signSceneCode 调 doSign（不带 bizNo/token）；
 * ② benefitInfosQuery 查 signTotalAmount，满 5 元且领取开关开：receiveCash 领取。
 * F 的 IsolatedRewardTask.Run.query/onceToday 对应：query 直接 requestString 解析；
 * onceToday 用 Status 当日标记（调用成功才置标，失败下轮可重试）。
 * <p>
 * 日志合规（2026-12-22）：签到/领取两个内开关各是一个配置项（调度层 item 包裹，
 * 同一实例串行跑，原链顺序与中止语义不变：日历查不到/今日状态不明确/缺签到场景
 * 时领取不查；签到接口失败领取照查）。关着的项不登记、不记行，领取关时也不再
 * 发 benefitInfosQuery（原先只为打一行门槛状态）；签到关、领取开时日历查询保留
 * 为领取前置，失败记领取失败，不给关着的签到记行。专项只留带面包屑的一行最终
 * 结果，原始返回只进诊断/样本，sceneCode 等不透明参数不进日志。
 * 签到/领取接口返回成功都没复核过（无现成复核查询，不新增请求）：记待处理，
 * 不报完成、不计收益；当日标记照原样置（残留：下轮靠 todaySignFlag/标记跳过，
 * 服务端实际状态未确认）。服务端业务拒绝文案未实证，失败暂全按非预期交诊断。
 */
public class DailyCash {

    private static final String TAG = "DailyCash";
    private static final String PREFIX = "alipay.membertangram.biz.rpc.newtaskcenter.";
    private static final String QUERY = "[{\"activityId\":\"SIGN_TASK_CENTER\",\"source\":\"sousuo\"}]";
    private static final String PARAMS = "activityId=SIGN_TASK_CENTER；source=sousuo";
    private static final String SIGN_KEY = "天天赚现金签到";
    private static final String RECEIVE_KEY = "天天赚现金领取";

    private final boolean checkIn;
    private final boolean receiveCash;

    /** 签到段是否放行领取段（原链中止语义）；abortReason 给领取项的跳过行用。 */
    private boolean proceedToReceive = true;
    private String abortReason = "";
    private boolean cancelled;

    public DailyCash(boolean checkIn, boolean receiveCash) {
        this.checkIn = checkIn;
        this.receiveCash = receiveCash;
    }

    private JSONObject query(String api, String body) {
        try {
            String resp = ApplicationHook.requestString(api, body);
            return resp == null || resp.isEmpty() ? new JSONObject() : new JSONObject(resp);
        } catch (Throwable t) {
            // 堆栈进异常，调用方按无响应出失败最终行并交诊断
            MagicBoxLog.runtime("请求异常（" + api + "）："
                    + t.getClass().getSimpleName());
            Log.printStackTrace(t);
            return new JSONObject();
        }
    }

    private JSONObject args() throws Exception {
        return new JSONObject().put("activityId", "SIGN_TASK_CENTER").put("source", "sousuo");
    }

    /** 配置项「每日签到」：只在签到开关开时由调度层登记调用。 */
    public void runCheckIn() {
        if (!checkIn) {
            return;
        }
        try {
            checkInPhase();
        } catch (Throwable t) {
            proceedToReceive = false;
            abortReason = "签到执行异常，本轮未查领取";
            cancelled = t instanceof TaskCancelledException;
            catchReport(SIGN_KEY, "签到", t);
        }
    }

    /** 配置项「累计满5元领取」：只在领取开关开时由调度层登记调用。 */
    public void runReceive() {
        if (!receiveCash || cancelled) {
            // 本轮已中断：作用域已标中断，领取项不再补跳过行
            return;
        }
        try {
            if (!checkIn) {
                // 签到关、领取开：日历查询是原链前置（查不到领取也不跑），
                // 请求照发，失败归领取定论，不给关着的签到记行
                if (loadToday(RECEIVE_KEY, "领取", "累计满5元领取 · 查签到日历") == null) {
                    return;
                }
            } else if (!proceedToReceive) {
                MagicBoxLog.task(RECEIVE_KEY, "领取", Log.Bucket.SKIPPED, abortReason);
                return;
            }
            receivePhase();
        } catch (Throwable t) {
            catchReport(RECEIVE_KEY, "领取", t);
        }
    }

    private void catchReport(String key, String display, Throwable t) {
        if (!(t instanceof TaskCancelledException)) {
            MagicBoxLog.task(key, display, Log.Bucket.FAILED,
                    "执行异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
        Log.err(TAG, display + " err:", t);
        MagicBox.reportCatch(key, t);
    }

    /**
     * 查签到日历并定位今日项；结构不成立时按归属键出失败最终行+诊断并返回 null
     * （原链此时整轮停止，领取不查）。不看 success，只认结构，与原打法一致。
     */
    private JSONObject loadToday(String key, String display, String stage) {
        String api = PREFIX + "signStatusQuery";
        JSONObject resp = query(api, QUERY);
        JSONObject signInfo = resp.optJSONObject("signInfo");
        JSONArray signDayInfos = signInfo == null ? null : signInfo.optJSONArray("signDayInfos");
        if (signDayInfos == null || signDayInfos.length() > 62) {
            failStructural(key, display, stage, api, resp, "MISSING_SIGN_DAY_INFOS",
                    "缺少有效签到日历，停止本轮");
            return null;
        }
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
        calendar.set(11, 0);
        calendar.set(12, 0);
        calendar.set(13, 0);
        calendar.set(14, 0);
        JSONObject today = null;
        for (int i = 0; i < signDayInfos.length(); i++) {
            JSONObject day = signDayInfos.optJSONObject(i);
            if (day != null && day.optLong("signDate", -1L) == calendar.getTimeInMillis()) {
                if (today != null) {
                    failStructural(key, display, stage, api, resp, "DUPLICATE_TODAY",
                            "签到日历重复，停止本轮");
                    return null;
                }
                today = day;
            }
        }
        if (today == null || !(today.opt("todaySignFlag") instanceof Boolean)) {
            failStructural(key, display, stage, api, resp, "TODAY_FLAG_UNCLEAR",
                    "今日签到状态不明确，停止本轮");
            return null;
        }
        return today;
    }

    /** 结构类失败：无回包与服务端拒绝分开写，原始返回只进诊断。 */
    private void failStructural(String key, String display, String stage, String api,
                                JSONObject resp, String structuralCode, String message) {
        boolean empty = resp.length() == 0;
        boolean rejected = !empty
                && !resp.optBoolean("success") && !resp.optBoolean("isSuccess");
        MagicBoxLog.failRaw(key, display, stage, api,
                empty ? "EMPTY_RESPONSE" : rejected ? MagicBoxLog.codeOf(resp) : structuralCode,
                empty ? message + "（无响应或回包无法解析）"
                        : rejected ? message + "（" + MagicBoxLog.messageOf(resp) + "）"
                        : message,
                resp.toString(), "本轮停止，下轮再查", false, PARAMS);
    }

    private void checkInPhase() throws Exception {
        JSONObject today = loadToday(SIGN_KEY, "签到", "每日签到 · 查签到日历");
        if (today == null) {
            proceedToReceive = false;
            abortReason = "签到日历查询失败，本轮未查领取";
            return;
        }
        if (today.getBoolean("todaySignFlag")) {
            MagicBoxLog.task(SIGN_KEY, "签到", Log.Bucket.SKIPPED, "今日已签到");
            return;
        }
        String sceneCode = today.optString("sceneCode");
        if (sceneCode.isEmpty() || sceneCode.length() > 128) {
            // 服务端已不下发 sceneCode（2026-12-12 实证，用户定先不改打法）：是跳过不是失败
            MagicBoxLog.task(SIGN_KEY, "签到", Log.Bucket.SKIPPED,
                    "缺少签到场景（服务端未下发），停止本轮");
            proceedToReceive = false;
            abortReason = "缺少签到场景，本轮未查领取";
            return;
        }
        // 已调用签到标记：✓每日签到强制选中时绕过、照查服务端（todaySignFlag 兜底）
        if (Status.hasFlagToday("dailyCash::doSign")
                && !ExecContext.forceBypassesDone("dailyCashPlay")) {
            MagicBoxLog.task(SIGN_KEY, "签到", Log.Bucket.SKIPPED,
                    "今日已调用签到接口，待复核确认");
            return;
        }
        String api = PREFIX + "doSign";
        JSONObject resp = query(api,
                new JSONArray().put(args().put("signSceneCode", sceneCode)).toString());
        if (MagicBoxLog.success(resp)) {
            Status.flagToday("dailyCash::doSign");
            // 接口成功但没复核过：记待处理，不报完成、不计收益
            MagicBoxLog.task(SIGN_KEY, "签到", Log.Bucket.PENDING,
                    "签到接口返回成功，待复核确认，不算完成不计收益");
            MagicBoxLog.sample("天天赚现金签到待复核", resp.toString());
        } else {
            MagicBoxLog.fail(SIGN_KEY, "签到", "每日签到 · 签到", api, resp,
                    "本轮未签到，下轮再试", false,
                    PARAMS + "；signSceneCode=服务端下发（原文不记）");
        }
    }

    private void receivePhase() throws Exception {
        String queryApi = PREFIX + "benefitInfosQuery";
        JSONObject resp = query(queryApi, QUERY);
        String amountText = resp.optString("signTotalAmount", "");
        if (!amountText.matches("[0-9]{1,9}(\\.[0-9]{1,2})?")) {
            failStructural(RECEIVE_KEY, "领取", "累计满5元领取 · 查累计金额", queryApi,
                    resp, "AMOUNT_FORMAT_UNCLEAR", "金额格式不明确，停止本轮");
            return;
        }
        BigDecimal amount = new BigDecimal(amountText);
        if (amount.compareTo(new BigDecimal("5")) < 0) {
            MagicBoxLog.task(RECEIVE_KEY, "领取", Log.Bucket.SKIPPED,
                    "尚未达到领取门槛（累计" + amountText + "元）");
            return;
        }
        // 满5元领取是 △ 面：已调用领取标记强制不绕，防重复领取真钱
        if (Status.hasFlagToday("dailyCash::receiveCash")) {
            MagicBoxLog.task(RECEIVE_KEY, "领取", Log.Bucket.SKIPPED,
                    "今日已调用领取接口，待核对到账");
            return;
        }
        String api = PREFIX + "receiveCash";
        JSONObject receiveResp = query(api, new JSONArray().put(args()
                .put("cashAmount", "5.0").put("totalAmount", amount.toPlainString())).toString());
        if (MagicBoxLog.success(receiveResp)) {
            Status.flagToday("dailyCash::receiveCash");
            // 接口成功但到账没复核过：记待处理，不把没确认的钱算收益
            MagicBoxLog.task(RECEIVE_KEY, "领取", Log.Bucket.PENDING,
                    "领取接口返回成功，待核对到账，不计收益");
            MagicBoxLog.sample("天天赚现金领取待核对", receiveResp.toString());
        } else {
            MagicBoxLog.fail(RECEIVE_KEY, "领取", "累计满5元领取 · 领取", api, receiveResp,
                    "本轮未领取，下轮再试", false,
                    PARAMS + "；cashAmount=5.0；totalAmount=" + amount.toPlainString());
        }
    }
}
