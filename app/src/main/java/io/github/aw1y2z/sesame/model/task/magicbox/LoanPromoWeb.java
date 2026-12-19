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
 */
public class LoanPromoWeb {

    private static final String TAG = "LoanPromoWeb";
    private static final String[] BLACKLIST = {
            "AP10346609", "AP17371431", "AP10346666", "AP15346763",
            "AP17368848", "AP18368956", "AP10368955"
    };

    private final boolean taskEnabled;
    private final boolean lotteryEnabled;

    public LoanPromoWeb(boolean taskEnabled, boolean lotteryEnabled) {
        this.taskEnabled = taskEnabled;
        this.lotteryEnabled = lotteryEnabled;
    }

    private void log(String msg) {
        Log.magicBox("网商银行🏦" + msg);
    }

    /** 服务端文案（只取码和文案几个关键字段，不打整包）：失败行要能看出服务端说了什么。 */
    private static String reason(JSONObject jo) {
        if (jo == null) {
            return "没回包";
        }
        StringBuilder sb = new StringBuilder();
        for (String k : new String[]{"resultCode", "errorCode", "code"}) {
            String v = jo.optString(k, "");
            if (!v.isEmpty()) { sb.append(k).append("=").append(v).append(" "); break; }
        }
        for (String k : new String[]{"resultDesc", "resultView", "msg", "message", "memo", "errorMsg"}) {
            String v = jo.optString(k, "").replaceAll("\\s+", " ").trim();
            if (!v.isEmpty()) { sb.append(v.length() > 120 ? v.substring(0, 120) + "…" : v); break; }
        }
        String r = sb.toString().trim();
        return r.isEmpty() ? "回包没带文案（success=" + jo.opt("success") + "）" : "服务端回 " + r;
    }

    /** 回包非空不算成：按 success 判，拒绝包别记成假成功（2026-12-19 审计建议3）。 */
    private static boolean ok(JSONObject jo) {
        return jo != null && jo.optBoolean("success", false);
    }

    private JSONObject requestString(String api, String fragment) {
        try {
            String body = fragment == null || fragment.isEmpty() ? "[{}]" : "[{" + fragment + "}]";
            String resp = ApplicationHook.requestString(api, body);
            return resp == null || resp.isEmpty() ? null : new JSONObject(resp);
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return null;
        }
    }

    public void run() {
        // 开始/结束由框架的配置项行管，模块不再自己记一对还无条件报「完成」
        if (taskEnabled) {
            Log.configItem("网商银行任务", "wsyhTaskPlay", () -> {
                BasePromoTaskRpcCall.doTask("AP10363203", TAG, "网商银行福利日");
                BasePromoTaskRpcCall.doTask("AP1269301", TAG, "网商银行福利金");
                try {
                    signIn();
                    doPromoTasks();
                } catch (Throwable t) {
                    Log.printStackTrace(t);
                    // 数币签到抛了异常后面数币任务也不跑了：补一笔，别只剩福利日那两段
                    MagicBox.reportCatch("数币任务", t);
                }
            });
        }
        if (lotteryEnabled) {
            if (Status.hasFlagToday("wsyhLottery")) {
                Log.configItemSkipped("过期福利金抽奖", "wsyhLotteryPlay", "今天已跑过，每天只跑一次");
            } else {
                Log.configItem("过期福利金抽奖", "wsyhLotteryPlay", () -> {
                    try {
                        lottery();
                    } catch (Throwable t) {
                        Log.printStackTrace(t);
                        MagicBox.reportCatch("过期福利金抽奖", t);
                    }
                });
                Status.flagToday("wsyhLottery");
            }
        }
    }

    /** 数币签到（XR 函数 f） */
    private void signIn() {
        if (!ExecContext.isForce() && Status.hasFlagToday("wsyhConsultSignInInfo")) {
            Log.taskSkipped("数币签到", "今天已处理（已签到，或服务端没给这个账号下发签到日历）");
            return;
        }
        JSONObject resp = requestString("alipay.dceppromo.task.consultSignInInfo", "");
        if (resp == null) {
            Log.taskResult("数币签到", false, "签到日历查询没回包");
            return;
        }
        if (!ok(resp)) {
            Log.taskResult("数币签到", false, "签到日历查询被拒，" + reason(resp));
            return;
        }
        JSONArray list = resp.optJSONArray("signInInfoList");
        if (list == null) {
            // 查询成功却不下发日历：和空表一样是这个账号没数币签到，不是失败
            Status.flagToday("wsyhConsultSignInInfo");
            Log.taskSkipped("数币签到", "服务端没下发签到日历，今天不再查");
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
                Log.taskSkipped("数币签到", "今日已签到");
                continue;
            }
            JSONObject signResp = requestString("alipay.dceppromo.task.signIn",
                    "\"requestId\":\"" + UUID.randomUUID() + "\"");
            if (ok(signResp)) {
                log("数币签到" + signResp.optInt("continuousNum", 0) + "天+" + prizeAmount + "福利金");
                Log.reportTask("数币签到", true);
                Status.flagToday("wsyhConsultSignInInfo");
                return;
            }
            Log.taskResult("数币签到", false, "签到没成，" + reason(signResp));
        }
        if (!sawToday) {
            // 2026-12-19 审计：XR 两份抓包和分身一样，success=true、签到日历空表，
            // XR 循环零次什么都不记。空表是这个账号数币活动没下发日历，不是失败；
            // 当天不会再变，设当日标记省得每轮白查、每轮固定失败1。
            Status.flagToday("wsyhConsultSignInInfo");
            Log.taskSkipped("数币签到", list.length() == 0
                    ? "签到日历为空（这个账号数币活动没下发日历），今天不再查"
                    : "签到日历里没有今天，今天不再查");
        }
    }

    /** 数币任务（XR 主函数后半） */
    private void doPromoTasks() {
        JSONObject resp = requestString("alipay.dceppromo.task.consultTask",
                "\"taskCenId\": \"AP10338218\"");
        if (resp == null) {
            Log.taskResult("数币任务查询", false, "数币任务查询没回包");
            return;
        }
        if (!ok(resp)) {
            Log.taskResult("数币任务查询", false, "数币任务查询被拒，" + reason(resp));
            return;
        }
        JSONArray taskVOS = resp.optJSONArray("taskVOS");
        if (taskVOS == null) {
            Log.taskResult("数币任务查询", false, "查询成功但回包没 taskVOS，" + reason(resp));
            return;
        }
        int reported = 0;
        for (int i = 0; i < taskVOS.length(); i++) {
            JSONObject task = taskVOS.optJSONObject(i);
            if (task == null) {
                continue;
            }
            reported++;
            if (task.optBoolean("haveDone")) {
                // 今日已完成：整表都做完时这一段以前是空的
                Log.reportTask("数币任务::" + task.optString("appletId", ""), Log.Bucket.SKIPPED);
                continue;
            }
            String appletId = task.optString("appletId", "");
            Object prizeAmount = task.opt("taskPrizeAmount");
            String taskName = task.optString("taskName", "");
            String prefix = "\"appletId\":\"" + appletId
                    + "\",\"taskCenId\":\"AP10338218\",\"stageCode\":\"";
            if (isBlacklisted(appletId) && !task.optBoolean("canReceive")) {
                Log.reportTask("数币任务::" + appletId, Log.Bucket.SKIPPED);
                continue;
            }
            // SEND/RECEIVE 按 success 判：回包非空就算成的话，拒绝包会打出
            // 「数币任务[X]+N福利金」的假成功
            JSONObject send = null;
            boolean canReceive = task.optBoolean("canReceive");
            if (!canReceive) {
                send = trigger(prefix + "SEND\",\"requestId\":\"" + UUID.randomUUID() + "\"");
                canReceive = ok(send);
            }
            if (!canReceive) {
                Log.taskResult("数币任务::" + appletId, false,
                        "任务[" + taskName + "]完成触发没成，" + reason(send));
                continue;
            }
            JSONObject receive = trigger(prefix + "RECEIVE\",\"requestId\":\""
                    + UUID.randomUUID() + "\"");
            if (ok(receive)) {
                log("数币任务[" + taskName + "]+" + prizeAmount + "福利金");
                Log.reportTask("数币任务::" + appletId, true);
            } else {
                Log.taskResult("数币任务::" + appletId, false,
                        "任务[" + taskName + "]领奖没成，" + reason(receive));
            }
        }
        if (reported == 0) {
            Log.reportTask("数币任务（本轮列表为空）", Log.Bucket.SKIPPED);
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
        JSONObject resp = requestString("com.alipay.loanpromoweb.promo.group.point.pointBanlance",
                "\"queryExpireEndDate\": \"" + today + "\",\"sceneCode\": \"SUPER930\"");
        if (resp == null) {
            Log.taskResult("福利金余额查询", false, "福利金余额查询没回包");
            return;
        }
        if (!ok(resp)) {
            Log.taskResult("福利金余额查询", false, "福利金余额查询被拒，" + reason(resp));
            return;
        }
        JSONObject result = resp.optJSONObject("result");
        if (result == null) {
            Log.taskResult("福利金余额查询", false, "查询成功但回包没 result，" + reason(resp));
            return;
        }
        JSONObject expire = result.optJSONObject("assignDateExpirePoint");
        if (expire == null) {
            // XR 两份抓包同样 success=true、result 里没有 assignDateExpirePoint，
            // XR 静默结束：没有到期福利金数据是正常空结果，不是查询失败
            Log.taskSkipped("过期福利金抽奖", "服务端没给到期福利金数据（总福利金"
                    + result.optInt("pointBalance", 0) + "），无可抽的");
            return;
        }
        log("总福利金[" + result.optInt("pointBalance", 0) + "]今年快过期["
                + result.optInt("currentYearExpirePoint", 0) + "]过期[" + expire + "]");
        int expiringToday = expire.optInt(today.replace("-", ""), 0);
        if (expiringToday == 0) {
            Log.taskSkipped("过期福利金抽奖", "今天没有到期的福利金");
            return;
        }
        int times = expiringToday / 300;
        for (int i = 0; i <= times; i++) {
            JSONObject draw = requestString("com.alipay.loanpromoweb.promo.camp.trigger",
                    "\"campId\":\"CP15205657\",\"extParams\": {\"bkPointUseMemo\":\"抽奖消耗\","
                            + "\"pcbfcCertMemo\":\"FULICenterUSE\"}");
            if (draw == null) {
                Log.taskResult("抽奖第" + (i + 1) + "次", false, "抽奖调用没回包");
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
                Log.taskPending("抽奖第" + (i + 1) + "次", "服务端没给奖品，" + reason(draw));
            } else {
                log("抽奖[" + prizeName + "]");
                Log.reportTask("抽奖第" + (i + 1) + "次", true);
            }
        }
    }
}
