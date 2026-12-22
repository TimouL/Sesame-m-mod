package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.common.rpcCall.BasePromoTaskRpcCall;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 网商银行（2026-12-12 移植自 XR LoanPromoWeb.js，4 函数原样）：
 * ① 福利日/福利金任务：BaseTaskRpcCall.doTask(AP10363203/AP1269301)，mod 对应
 * BasePromoTaskRpcCall.doTask（同 loanpromoweb 推广任务协议）；
 * ② 数币签到：consultSignInInfo 查 signInInfoList，today 且未 signedIn 的调 signIn，
 * 日志「数币签到{continuousNum}天+{prizeAmount}福利金」；XR 的 TaskRecord.hasToday/save
 * 用 Status 当日标记对应；
 * ③ 数币任务：consultTask(AP10338218) 的 taskVOS，未 haveDone 的：canReceive 直接
 * RECEIVE，否则不在黑名单（7 个 appletId）先 SEND 再 RECEIVE，
 * 日志「数币任务[taskName]+{taskPrizeAmount}福利金」；
 * ④ 过期福利金抽奖（XR 开关 WSYH+4，默认关）：pointBanlance 查 assignDateExpirePoint，
 * 今天到期的福利金每 300 抽一次 camp.trigger(CP15205657)，日志「抽奖[prizeName]」；
 * XR 的 isToday() 门禁（每天只跑一次）用 Status 当日标记对应；
 * pointBanlance 的 executeIntervalInt 第三参是宿主节奏参数，mod 无对应，不传。
 * camp.trigger 的 extParams 片段在 XR 里没闭合，手动包 [{...}] 时补齐闭合（未真机验证）。
 * 请求体裸片段按宿主 requestString 包 [{...}] 的形态手动包，空片段包 [{}]（实包已证）。
 *
 * <p>日志合规（2026-12-22）：专项只留带面包屑的一行最终结果
 * （{@link MagicBoxLog}），过程只进运行，原始返回只进诊断/样本，失败出专项
 * 最终行并带诊断字段（appletId/requestId 等标识不进日志）。福利日/福利金
 * 经共享层日志出口回调走严格口径：领奖回包确认才报完成，报名/完成触发
 * 成功未领奖记待处理、不计收益；共享层默认口径（绿色经营）不变。
 * 数币签到/任务的福利金在签到/领奖回包成功确认后才按整数金额计收益
 * （小数/读不出不计，原文进结果行）；抽奖只认奖品名，金额字段未证实，
 * 不计收益、没奖品记待处理。计数键带序号防 appletId 空串/重复互覆。
 * 预期状态（已签到、无日历、无到期福利金）记跳过不进异常；服务端业务
 * 拒绝文案未实证，失败暂全按非预期交诊断。
 */
public class LoanPromoWeb {

    private static final String TAG = "LoanPromoWeb";
    private static final String[] BLACKLIST = {
            "AP10346609", "AP17371431", "AP10346666", "AP15346763",
            "AP17368848", "AP18368956", "AP10368955"
    };

    /**
     * 福利日/福利金（共享层 doTask）的网商日志口径：面包屑结果行、失败带
     * 诊断、触发成功未领奖记待处理。只换日志出口，不改共享层任务逻辑；
     * 不传回调的调用方（绿色经营）保持原口径。
     */
    private static final BasePromoTaskRpcCall.TaskLogReporter PROMO_LOG =
            new BasePromoTaskRpcCall.TaskLogReporter() {
                @Override
                public boolean isSuccess(JSONObject jo) {
                    return MagicBoxLog.success(jo);
                }

                @Override
                public void fail(String key, String display, String stage, String api,
                                 JSONObject jo, String oldDetail, String decision, String params) {
                    MagicBoxLog.fail(key, display, stage, api, jo, decision, false, params);
                }

                @Override
                public void failRaw(String key, String display, String stage, String api,
                                    String errorCode, String message, String rawText,
                                    String oldDetail, String decision, String params) {
                    MagicBoxLog.failRaw(key, display, stage, api, errorCode, message,
                            rawText, decision, false, params);
                }

                @Override
                public void skipped(String key, String display, String detail) {
                    MagicBoxLog.task(key, display, Log.Bucket.SKIPPED, detail);
                }

                @Override
                public void completed(String key, String display, String oldLine,
                                      boolean rewardConfirmed) {
                    if (rewardConfirmed) {
                        MagicBoxLog.task(key, display, Log.Bucket.SUCCESS,
                                "领奖已确认（金额未确认，不计收益）");
                    } else {
                        MagicBoxLog.task(key, display, Log.Bucket.PENDING,
                                "完成触发已确认，待领奖确认，下轮再查，不算完成不计收益");
                    }
                }
            };

    private final boolean taskEnabled;
    private final boolean lotteryEnabled;

    public LoanPromoWeb(boolean taskEnabled, boolean lotteryEnabled) {
        this.taskEnabled = taskEnabled;
        this.lotteryEnabled = lotteryEnabled;
    }

    /** 金额原文：整数值去掉 .0（XR 的 String(100.0) 是 "100"），空值回空串。 */
    private static String amountText(Object amount) {
        if (amount == null || JSONObject.NULL.equals(amount)) {
            return "";
        }
        if (amount instanceof Number) {
            double value = ((Number) amount).doubleValue();
            if (value == Math.floor(value) && Math.abs(value) <= 1e12) {
                return String.valueOf((long) value);
            }
        }
        return String.valueOf(amount).trim();
    }

    /** 福利金收益：签到/领奖回包成功确认后才计，整数金额才计（小数不冒充）。 */
    private static void addWelfareReward(Object amount) {
        try {
            double value = Double.parseDouble(amountText(amount));
            if (value > 0 && value == Math.floor(value) && value <= 1e12) {
                Log.addReward("福利金", (long) value);
            }
        } catch (Throwable ignored) { /* 金额读不出不计收益，结果行已带原文 */ }
    }

    private JSONObject requestString(String api, String fragment) {
        try {
            String body = fragment == null || fragment.isEmpty() ? "[{}]" : "[{" + fragment + "}]";
            String resp = ApplicationHook.requestString(api, body);
            return resp == null || resp.isEmpty() ? null : new JSONObject(resp);
        } catch (Throwable t) {
            // 堆栈进异常，调用方按无响应/解析失败出失败最终行并交诊断
            MagicBoxLog.runtime("请求异常（" + api + "）："
                    + t.getClass().getSimpleName());
            Log.printStackTrace(t);
            return null;
        }
    }

    /** 查询类失败定论：无回包与被拒分开写，原始返回只进诊断。 */
    private static void failQuery(String key, String display, String stage, String api,
                                  JSONObject resp, String decision, String params) {
        if (resp == null) {
            MagicBoxLog.failRaw(key, display, stage, api, "EMPTY_RESPONSE",
                    display + "无响应或回包无法解析", "", decision, false, params);
        } else {
            MagicBoxLog.fail(key, display, stage, api, resp, decision, false, params);
        }
    }

    public void run() {
        // 开始/结束由框架的配置项行管，模块不再自己记一对还无条件报「完成」
        if (taskEnabled) {
            Log.configItem("网商银行任务", "wsyhTaskPlay", () -> {
                BasePromoTaskRpcCall.doTask("AP10363203", TAG, "网商银行福利日", PROMO_LOG);
                BasePromoTaskRpcCall.doTask("AP1269301", TAG, "网商银行福利金", PROMO_LOG);
                try {
                    signIn();
                    doPromoTasks();
                } catch (Throwable t) {
                    // 数币签到抛了异常后面数币任务也不跑了：补一笔，别只剩福利日那两段
                    if (!(t instanceof TaskCancelledException)) {
                        MagicBoxLog.task("数币任务", "数币签到与任务", Log.Bucket.FAILED,
                                "执行异常（" + t.getClass().getSimpleName()
                                        + "），本轮结果未确认");
                    }
                    Log.err(TAG, "signIn/doPromoTasks err:", t);
                    MagicBox.reportCatch("数币任务", t);
                }
            });
        }
        if (lotteryEnabled) {
            // 过期福利金抽奖是 △ 面：每天只跑一次的标记强制不绕
            if (Status.hasFlagToday("wsyhLottery")) {
                Log.configItemSkipped("过期福利金抽奖", "wsyhLotteryPlay", "今天已跑过，每天只跑一次");
            } else {
                Log.configItem("过期福利金抽奖", "wsyhLotteryPlay", () -> {
                    try {
                        lottery();
                    } catch (Throwable t) {
                        if (!(t instanceof TaskCancelledException)) {
                            MagicBoxLog.task("过期福利金抽奖", Log.Bucket.FAILED,
                                    "执行异常（" + t.getClass().getSimpleName()
                                            + "），本轮结果未确认");
                        }
                        Log.err(TAG, "lottery err:", t);
                        MagicBox.reportCatch("过期福利金抽奖", t);
                    }
                });
                Status.flagToday("wsyhLottery");
            }
        }
    }

    /** 数币签到（XR 函数 f） */
    private void signIn() {
        // 已处理标记：✓网商银行任务强制选中时绕过、照查签到日历
        if (Status.hasFlagToday("wsyhConsultSignInInfo")
                && !ExecContext.forceBypassesDone("wsyhPlay")) {
            MagicBoxLog.task("数币签到", Log.Bucket.SKIPPED,
                    "今天已处理（已签到，或服务端没给这个账号下发签到日历）");
            return;
        }
        String consultApi = "alipay.dceppromo.task.consultSignInInfo";
        JSONObject resp = requestString(consultApi, "");
        if (resp == null || !MagicBoxLog.success(resp)) {
            failQuery("数币签到", "数币签到", "数币签到 · 查签到日历", consultApi, resp,
                    "本轮不签到，下轮再查", "无业务参数");
            return;
        }
        JSONArray list = resp.optJSONArray("signInInfoList");
        if (list == null) {
            // 查询成功却不下发日历：和空表一样是这个账号没数币签到，不是失败
            Status.flagToday("wsyhConsultSignInInfo");
            MagicBoxLog.task("数币签到", Log.Bucket.SKIPPED,
                    "服务端没下发签到日历，今天不再查");
            return;
        }
        boolean sawToday = false;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null || !item.optBoolean("today")) {
                continue;
            }
            sawToday = true;
            Object prizeAmount = item.opt("prizeAmount");
            if (item.optBoolean("signedIn")) {
                Status.flagToday("wsyhConsultSignInInfo");
                MagicBoxLog.task("数币签到", Log.Bucket.SKIPPED, "今日已签到");
                continue;
            }
            String signApi = "alipay.dceppromo.task.signIn";
            JSONObject signResp = requestString(signApi,
                    "\"requestId\":\"" + UUID.randomUUID() + "\"");
            if (MagicBoxLog.success(signResp)) {
                String amount = amountText(prizeAmount);
                addWelfareReward(prizeAmount);
                MagicBoxLog.task("数币签到", Log.Bucket.SUCCESS,
                        "连续" + signResp.optInt("continuousNum", 0) + "天"
                                + (amount.isEmpty() ? "" : "，+" + amount + "福利金"));
                Status.flagToday("wsyhConsultSignInInfo");
                return;
            }
            failQuery("数币签到", "数币签到", "数币签到 · 签到", signApi, signResp,
                    "本轮不重试，下轮再查", "requestId 不记");
        }
        if (!sawToday) {
            // 2026-12-19 审计：XR 两份抓包和分身一样，success=true、签到日历空表，
            // XR 循环零次什么都不记。空表是这个账号数币活动没下发日历，不是失败；
            // 当天不会再变，设当日标记省得每轮白查、每轮固定失败1。
            Status.flagToday("wsyhConsultSignInInfo");
            MagicBoxLog.task("数币签到", Log.Bucket.SKIPPED, list.length() == 0
                    ? "签到日历为空（这个账号数币活动没下发日历），今天不再查"
                    : "签到日历里没有今天，今天不再查");
        }
    }

    /** 数币任务（XR 主函数后半） */
    private void doPromoTasks() {
        String consultApi = "alipay.dceppromo.task.consultTask";
        JSONObject resp = requestString(consultApi,
                "\"taskCenId\": \"AP10338218\"");
        if (resp == null || !MagicBoxLog.success(resp)) {
            failQuery("数币任务查询", "数币任务查询", "数币任务 · 查任务列表",
                    consultApi, resp, "本轮不做数币任务，下轮再查",
                    "taskCenId=AP10338218");
            return;
        }
        JSONArray taskVOS = resp.optJSONArray("taskVOS");
        if (taskVOS == null) {
            MagicBoxLog.failRaw("数币任务查询", "数币任务查询", "数币任务 · 查任务列表",
                    consultApi, MagicBoxLog.codeOf(resp),
                    "查询成功但回包没 taskVOS（" + MagicBoxLog.messageOf(resp) + "）",
                    resp.toString(), "本轮不做数币任务，下轮再查", false,
                    "taskCenId=AP10338218");
            return;
        }
        String triggerApi = "alipay.dceppromo.task.trigger";
        int reported = 0;
        for (int i = 0; i < taskVOS.length(); i++) {
            JSONObject task = taskVOS.optJSONObject(i);
            if (task == null) {
                continue;
            }
            reported++;
            String appletId = task.optString("appletId", "");
            String taskName = task.optString("taskName", "");
            String display = taskName.isEmpty() ? "数币任务" : "数币任务[" + taskName + "]";
            // 键带序号防 appletId 空串/重复互覆，展示名说人话不带标识
            String key = "数币任务::" + appletId + "#" + (i + 1);
            if (task.optBoolean("haveDone")) {
                MagicBoxLog.task(key, display, Log.Bucket.SKIPPED, "今日已完成");
                continue;
            }
            Object prizeAmount = task.opt("taskPrizeAmount");
            String prefix = "\"appletId\":\"" + appletId
                    + "\",\"taskCenId\":\"AP10338218\",\"stageCode\":\"";
            if (isBlacklisted(appletId) && !task.optBoolean("canReceive")) {
                MagicBoxLog.task(key, display, Log.Bucket.SKIPPED,
                        "该任务不在自动处理范围");
                continue;
            }
            // SEND/RECEIVE 按 success 判：回包非空就算成的话，拒绝包会打出
            // 「数币任务[X]+N福利金」的假成功
            JSONObject send = null;
            boolean canReceive = task.optBoolean("canReceive");
            if (!canReceive) {
                send = trigger(prefix + "SEND\",\"requestId\":\"" + UUID.randomUUID() + "\"");
                canReceive = MagicBoxLog.success(send);
            }
            if (!canReceive) {
                failQuery(key, display, "数币任务 · 完成触发", triggerApi, send,
                        "本轮不领奖，下轮再查",
                        "taskCenId=AP10338218；stageCode=SEND；requestId 不记");
                continue;
            }
            JSONObject receive = trigger(prefix + "RECEIVE\",\"requestId\":\""
                    + UUID.randomUUID() + "\"");
            if (MagicBoxLog.success(receive)) {
                String amount = amountText(prizeAmount);
                addWelfareReward(prizeAmount);
                MagicBoxLog.task(key, display, Log.Bucket.SUCCESS,
                        amount.isEmpty() ? "领奖已确认" : "+" + amount + "福利金");
            } else {
                failQuery(key, display, "数币任务 · 领奖", triggerApi, receive,
                        "本轮不重试，下轮再查",
                        "taskCenId=AP10338218；stageCode=RECEIVE；requestId 不记");
            }
        }
        if (reported == 0) {
            MagicBoxLog.task("数币任务（本轮列表为空）", "数币任务",
                    Log.Bucket.SKIPPED, "本轮任务列表为空");
        }
    }

    private JSONObject trigger(String fragment) {
        return requestString("alipay.dceppromo.task.trigger", fragment);
    }

    private boolean isBlacklisted(String appletId) {
        for (String id : BLACKLIST) {
            if (id.equals(appletId)) {
                return true;
            }
        }
        return false;
    }

    /** 过期福利金抽奖（XR WSYH+4 段） */
    private void lottery() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
        String balanceApi = "com.alipay.loanpromoweb.promo.group.point.pointBanlance";
        JSONObject resp = requestString(balanceApi,
                "\"queryExpireEndDate\": \"" + today + "\",\"sceneCode\": \"SUPER930\"");
        if (resp == null || !MagicBoxLog.success(resp)) {
            failQuery("福利金余额查询", "福利金余额查询", "过期福利金抽奖 · 查福利金余额",
                    balanceApi, resp, "本轮不抽奖，今天不再查",
                    "sceneCode=SUPER930；queryExpireEndDate=今天");
            return;
        }
        JSONObject result = resp.optJSONObject("result");
        if (result == null) {
            MagicBoxLog.failRaw("福利金余额查询", "福利金余额查询",
                    "过期福利金抽奖 · 查福利金余额", balanceApi,
                    MagicBoxLog.codeOf(resp),
                    "查询成功但回包没 result（" + MagicBoxLog.messageOf(resp) + "）",
                    resp.toString(), "本轮不抽奖，今天不再查", false,
                    "sceneCode=SUPER930；queryExpireEndDate=今天");
            return;
        }
        JSONObject expire = result.optJSONObject("assignDateExpirePoint");
        if (expire == null) {
            // XR 两份抓包同样 success=true、result 里没有 assignDateExpirePoint，
            // XR 静默结束：没有到期福利金数据是正常空结果，不是查询失败
            MagicBoxLog.task("过期福利金抽奖", Log.Bucket.SKIPPED,
                    "服务端没给到期福利金数据（总福利金"
                            + result.optInt("pointBalance", 0) + "），无可抽的");
            return;
        }
        int expiringToday = expire.optInt(today.replace("-", ""), 0);
        // 余额明细是过程信息，只进运行；到期明细整段不打
        MagicBoxLog.runtime("总福利金[" + result.optInt("pointBalance", 0)
                + "]今年快过期[" + result.optInt("currentYearExpirePoint", 0)
                + "]今天到期[" + expiringToday + "]");
        if (expiringToday == 0) {
            MagicBoxLog.task("过期福利金抽奖", Log.Bucket.SKIPPED,
                    "今天没有到期的福利金");
            return;
        }
        String drawApi = "com.alipay.loanpromoweb.promo.camp.trigger";
        int times = expiringToday / 300;
        for (int i = 0; i <= times; i++) {
            String key = "抽奖第" + (i + 1) + "次";
            JSONObject draw = requestString(drawApi,
                    "\"campId\":\"CP15205657\",\"extParams\": {\"bkPointUseMemo\":\"抽奖消耗\","
                            + "\"pcbfcCertMemo\":\"FULICenterUSE\"}");
            if (draw == null) {
                MagicBoxLog.failRaw(key, key, "过期福利金抽奖 · 抽奖", drawApi,
                        "EMPTY_RESPONSE", "抽奖调用无响应或回包无法解析", "",
                        "本轮停止抽奖，今天不再查", false, "campId=CP15205657");
                break;
            }
            String prizeName = "";
            JSONObject drawResult = draw.optJSONObject("result");
            JSONArray prizes = drawResult == null ? null : drawResult.optJSONArray("prizes");
            if (prizes != null && prizes.length() > 0) {
                JSONObject first = prizes.optJSONObject(0);
                if (first != null) {
                    prizeName = first.optString("prizeName", "");
                }
            }
            // 奖品名为空是服务端没给奖，不算成功，也别打「抽奖[]」
            if (prizeName.isEmpty()) {
                MagicBoxLog.success(draw);
                MagicBoxLog.task(key, Log.Bucket.PENDING,
                        "服务端没给奖品（" + MagicBoxLog.messageOf(draw)
                                + "），不算完成不计收益");
                MagicBoxLog.sample("过期福利金抽奖未给奖品", draw.toString());
            } else {
                MagicBoxLog.task(key, Log.Bucket.SUCCESS,
                        "抽中[" + prizeName + "]（金额未确认，不计收益）");
            }
        }
    }
}
