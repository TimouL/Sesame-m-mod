package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.Calendar;
import java.util.TimeZone;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
* 天天赚现金（2026-12-12 原样移植自 Sesame-F DailyCash，与玩赚支付宝同活动
* SIGN_TASK_CENTER、不同入口 source=sousuo；用户要亲自对比两套打法，玩赚代码不动）：
* ① signStatusQuery 查 signInfo.signDayInfos，定位今日项（signDate=今日零点毫秒），
* 未签且签到开关开：取今日项 sceneCode 填 signSceneCode 调 doSign（不带 bizNo/token）；
* ② benefitInfosQuery 查 signTotalAmount，满 5 元且领取开关开：receiveCash 领取。
* F 的 IsolatedRewardTask.Run.query/onceToday 对应：query 直接 requestString 解析；
* onceToday 用 Status 当日标记（调用成功才置标，失败下轮可重试）。
* 日志文案照 F 原样，通道改 Log.magicBox。
*/
public class DailyCash {

private static final String PREFIX = "alipay.membertangram.biz.rpc.newtaskcenter.";
private static final String QUERY = "[{\"activityId\":\"SIGN_TASK_CENTER\",\"source\":\"sousuo\"}]";

private final boolean checkIn;
private final boolean receiveCash;

public DailyCash(boolean checkIn, boolean receiveCash) {
this.checkIn = checkIn;
this.receiveCash = receiveCash;
}

private String getName() {
return "天天赚现金";
}

private void log(String msg) {
Log.magicBox(msg);
}

private JSONObject query(String api, String body) {
try {
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? new JSONObject(): new JSONObject(resp);
} catch (Throwable t) {
Log.printStackTrace(t);
return new JSONObject();
}
}

private JSONObject onceToday(String tag, String api, String body) {
if (Status.hasFlagToday("dailyCash::" + tag)) {
return null;
}
JSONObject resp = query(api, body);
if (resp.optBoolean("success", false)) {
Status.flagToday("dailyCash::" + tag);
return resp;
}
log(getName() + "：" + tag + " 接口未成功 " + resp.optString("resultCode", resp.optString("code", "")));
return null;
}

private JSONObject args() throws Exception {
return new JSONObject().put("activityId", "SIGN_TASK_CENTER").put("source", "sousuo");
}

public void run() {
// 开始/结束由框架入口行管；签到和领取在同一条链上（领取要看签到后的累计），
// 拆不成两个独立配置项，按内部任务分别定论
try {
execute();
} catch (Throwable t) {
Log.printStackTrace(t);
// 查询本身有兜底，走到这里多半是解析/日期出了意外：补一笔失败，别让入口空着
MagicBox.reportCatch("天天赚现金", t);
}
}

private void execute() throws Exception {
JSONObject jSONObjectOptJSONObject = query(PREFIX + "signStatusQuery", QUERY).optJSONObject("signInfo");
JSONObject jSONObject = null;
JSONArray jSONArrayOptJSONArray = jSONObjectOptJSONObject == null? null: jSONObjectOptJSONObject.optJSONArray("signDayInfos");
if (jSONArrayOptJSONArray == null || jSONArrayOptJSONArray.length() > 62) {
log(getName() + "：缺少有效签到日历，停止本轮");
Log.reportTask("天天赚现金签到", false);
return;
}
Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
calendar.set(11, 0);
calendar.set(12, 0);
calendar.set(13, 0);
calendar.set(14, 0);
for (int i = 0; i < jSONArrayOptJSONArray.length(); i++) {
JSONObject jSONObjectOptJSONObject2 = jSONArrayOptJSONArray.optJSONObject(i);
if (jSONObjectOptJSONObject2!= null && jSONObjectOptJSONObject2.optLong("signDate", -1L) == calendar.getTimeInMillis()) {
if (jSONObject!= null) {
log(getName() + "：签到日历重复，停止本轮");
Log.reportTask("天天赚现金签到", false);
return;
}
jSONObject = jSONObjectOptJSONObject2;
}
}
if (jSONObject == null ||!(jSONObject.opt("todaySignFlag") instanceof Boolean)) {
log(getName() + "：今日签到状态不明确，停止本轮");
Log.reportTask("天天赚现金签到", false);
return;
}
if (!jSONObject.getBoolean("todaySignFlag") && this.checkIn) {
String strOptString = jSONObject.optString("sceneCode");
if (strOptString.isEmpty() || strOptString.length() > 128) {
log(getName() + "：缺少签到场景，停止本轮");
// 服务端已不下发 sceneCode（2026-12-12 实证，用户定先不改打法）：是跳过不是失败
Log.reportTask("天天赚现金签到", Log.Bucket.SKIPPED);
return;
}
if (Status.hasFlagToday("dailyCash::doSign")) {
Log.reportTask("天天赚现金签到", Log.Bucket.SKIPPED);
} else if (onceToday("doSign", PREFIX + "doSign",
new JSONArray().put(args().put("signSceneCode", strOptString)).toString())!= null) {
log(getName() + "：签到接口返回成功");
Log.reportTask("天天赚现金签到", true);
} else {
Log.reportTask("天天赚现金签到", false);
}
} else {
StringBuilder sb = new StringBuilder();
sb.append(getName());
sb.append(jSONObject.getBoolean("todaySignFlag")? "：今日已签到": "：签到开关未开启");
log(sb.toString());
if (jSONObject.getBoolean("todaySignFlag")) {
Log.reportTask("天天赚现金签到", Log.Bucket.SKIPPED);
}
}
String strOptString2 = query(PREFIX + "benefitInfosQuery", QUERY).optString("signTotalAmount", "");
if (!strOptString2.matches("[0-9]{1,9}(\\.[0-9]{1,2})?")) {
log(getName() + "：金额格式不明确，停止本轮");
Log.reportTask("天天赚现金领取", false);
return;
}
BigDecimal bigDecimal = new BigDecimal(strOptString2);
if (bigDecimal.compareTo(new BigDecimal("5")) < 0) {
log(getName() + "：尚未达到领取门槛（累计" + strOptString2 + "元）");
Log.reportTask("天天赚现金领取", Log.Bucket.SKIPPED);
return;
}
if (!this.receiveCash) {
log(getName() + "：达到门槛，领取开关未开启");
return;
}
if (Status.hasFlagToday("dailyCash::receiveCash")) {
Log.reportTask("天天赚现金领取", Log.Bucket.SKIPPED);
} else if (onceToday("receiveCash", PREFIX + "receiveCash",
new JSONArray().put(args().put("cashAmount", "5.0").put("totalAmount", bigDecimal.toPlainString())).toString())!= null) {
log(getName() + "：领取接口返回成功，请在官方页面核对到账");
// 接口成功但到账没复核过：记待处理，不把没确认的钱算收益
Log.reportTask("天天赚现金领取", Log.Bucket.PENDING);
} else {
Log.reportTask("天天赚现金领取", false);
}
}
}
