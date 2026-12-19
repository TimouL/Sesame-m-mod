package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;

/**
* 余额宝体验金（2026-12-11 原样移植自 XR YebExpGold.js，1 个函数三段）。
*
* <p>① 签到：queryMain 拉 signInData.list，今天未签（signStatus 非 SIGNED）
* 才调 signIn，记「签到成功[金额+单位]」；② 任务：taskList 逐个，
* simplifiedStatus 为 not_sign 先 forward trigger，再 forward complete，
* 记「完成任务[标题]+金额单位」；③ 激活：yebTrialAsset 查 trialInfoList，
* status 非 A（未激活）的逐个 yebTrial.active 激活，记收益日期。
*
* <p>适配：日志走 Log.magicBox；XR requestString 宿主把裸 JSON 片段包成
* [{...}] 再发，mod 不包，这里补上；requestStringNew 那处体已是 [null]
* 数组形态，直接发不包。XR 的 isRealName 门禁在 mod 里没有对应物。
*/
public class YebExpGold {

/** XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发；mod 不包，这里补上。 */
private String requestString(String api, String bodyFragment) {
return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
}

/** 服务端文案（只取码和文案几个关键字段，不打整包）：失败行要能看出服务端说了什么。 */
private static String reason(JSONObject jo) {
if (jo == null) {
return "没回包";
}
StringBuilder sb = new StringBuilder();
for (String k: new String[]{"resultCode", "errorCode", "code"}) {
String v = jo.optString(k, "");
if (!v.isEmpty()) { sb.append(k).append("=").append(v).append(" "); break; }
}
for (String k: new String[]{"resultDesc", "resultView", "msg", "message", "memo", "errorMsg"}) {
String v = jo.optString(k, "").replaceAll("\\s+", " ").trim();
if (!v.isEmpty()) { sb.append(v.length() > 120? v.substring(0, 120) + "…": v); break; }
}
String r = sb.toString().trim();
return r.isEmpty()? "回包没带文案（success=" + jo.opt("success") + "）": "服务端回 " + r;
}

private static JSONObject parse(String resp) {
try {
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
return null;
}
}

public void run() {
// 开始/结束由框架配置项行管
try {
signInAndTasks();
} catch (Throwable t) {
Log.err("YebExpGold", "signInAndTasks err:", t);
MagicBox.reportCatch("体验金主页", t);
}
try {
activateTrials();
} catch (Throwable t) {
Log.err("YebExpGold", "activateTrials err:", t);
MagicBox.reportCatch("体验金激活", t);
}
}

private void signInAndTasks() {
String body = "\"chInfo\":\"ch_url-https://2021001192699414.hybrid.alipay-eco.com/index.html\","
+ "\"signIn\":{\"daysOfQuerySignInData\":21,"
+ "\"displaySignInTextList\":[{\"value\":\"持\"},{\"value\":\"续\"},{\"value\":\"签\"},"
+ "{\"value\":\"到\"},{\"value\":\"可\"},{\"value\":\"领\"},{\"value\":\"\"}],"
+ "\"downgrade\":false,\"todayRedDotText\":\"戳这里\",\"tomorrowRedDotText\":\"\"},"
+ "\"task\":{\"downgrade\":false,\"queryComplete\":false,\"startTime\":"
+ System.currentTimeMillis()
+ ",\"strategyCode\":\"YEB_TRIAL_ASSET_TASK_BLOCK_REC\"}";
JSONObject jo = parse(requestString(
"com.alipay.yebscenebff.needle.yebExpGold.queryMain", body));
JSONObject a = jo == null? null: jo.optJSONObject("resultData");
if (a == null) {
Log.taskResult("体验金主页", false, jo == null? "主页查询没回包": "主页回包没 resultData，" + reason(jo));
return;
}
signIn(a);
doTasks(a);
}

private void signIn(JSONObject a) {
try {
JSONObject signInData = a.optJSONObject("signInData");
JSONArray list = signInData == null? null: signInData.optJSONArray("list");
if (list == null) {
// 主页有数据却没签到日历：结构异常，记失败不记跳过
Log.taskResult("体验金签到", false, "主页有数据却没签到日历");
return;
}
boolean needSign = false;
for (int i = 0; i < list.length(); i++) {
JSONObject item = list.optJSONObject(i);
if (item == null ||!"今天".equals(item.optString("displayDate", ""))) {
continue;
}
JSONObject signInfo = item.optJSONObject("signInfo");
String signStatus = signInfo == null? "": signInfo.optString("signStatus", "");
if ("SIGNED".equals(signStatus)) {
Log.magicBox("余额宝体验金💰今日已签到");
Log.reportTask("体验金签到", Log.Bucket.SKIPPED);
return;
}
needSign = true;
break;
}
if (!needSign) {
// 日历里没有「今天」这一项，判不了签没签
Log.taskResult("体验金签到", false, "签到日历里没有「今天」，判不了签没签");
return;
}
JSONObject jo = parse(requestString(
"com.alipay.yebscenebff.needle.yebExpGold.signIn",
"\"signInPlayId\":\"PLAY102253251\""));
if (jo == null) {
Log.taskResult("体验金签到", false, "签到调用没回包");
return;
}
JSONObject resultData = jo.optJSONObject("resultData");
JSONObject inner = resultData == null? null: resultData.optJSONObject("resultData");
JSONArray orders = inner == null? null: inner.optJSONArray("prizeOrderDTOList");
JSONObject first = orders == null || orders.length() == 0? null: orders.optJSONObject(0);
JSONObject customMemo = first == null? null: first.optJSONObject("customMemo");
String line = "签到成功";
if (customMemo!= null) {
line += "[" + customMemo.optString("PRIZE_AMOUNT", "")
+ customMemo.optString("PRIZE_UNIT", "") + "]";
}
// 签到响应回来不等于领到：有奖品订单才算成功，没订单别再打「签到成功」
if (customMemo != null) {
Log.magicBox("余额宝体验金💰" + line);
Log.reportTask("体验金签到", true);
} else {
Log.taskPending("体验金签到", "服务端没回奖品订单，签没签上没确认，" + reason(jo));
}
} catch (Throwable t) {
Log.err("YebExpGold", "signIn err:", t);
MagicBox.reportCatch("体验金签到", t);
}
}

private void doTasks(JSONObject a) {
JSONObject taskData = a.optJSONObject("taskData");
JSONObject taskListRes = taskData == null? null: taskData.optJSONObject("taskListRes");
JSONObject resultData = taskListRes == null? null: taskListRes.optJSONObject("resultData");
JSONArray taskList = resultData == null? null: resultData.optJSONArray("taskList");
if (taskList == null) {
Log.taskResult("体验金任务查询", false, "主页回包里没任务列表");
return;
}
Log.magicBox("余额宝体验金💰任务列表[" + taskList.length() + "个]");
int reported = 0;
for (int i = 0; i < taskList.length(); i++) {
JSONObject task = taskList.optJSONObject(i);
if (task == null) {
continue;
}
reported++;
try {
String title = task.optString("title", "");
String params = "\"params\":{\"appletId\":\"" + task.optString("appletId", "")
+ "\",\"taskId\":\"" + task.optString("taskId", "")
+ "\",\"version\":2},\"path\":\"task.";
boolean goComplete;
if (!"not_sign".equals(task.optString("simplifiedStatus", ""))) {
goComplete = true;
} else {
String triggerResp = requestString(
"com.alipay.yebscenebff.promosdk.index.forward", params + "trigger\"");
goComplete = triggerResp!= null &&!triggerResp.isEmpty();
}
if (!goComplete) {
Log.taskResult(task.optString("taskId", title), false, "任务[" + title + "]报名触发没回包");
continue;
}
JSONObject jo = parse(requestString(
"com.alipay.yebscenebff.promosdk.index.forward", params + "complete\""));
JSONObject result = jo == null? null: jo.optJSONObject("result");
JSONArray orders = result == null? null: result.optJSONArray("prizeSendOrderList");
JSONObject first = orders == null || orders.length() == 0? null: orders.optJSONObject(0);
JSONObject displayInfo = first == null? null
: first.optJSONObject("prizeCustomDisplayInfoDTO");
JSONObject extInfo = displayInfo == null? null: displayInfo.optJSONObject("extInfo");
if (extInfo!= null) {
Log.magicBox("余额宝体验金💰完成任务[" + title + "]+"
+ extInfo.optString("PRIZE_AMOUNT", "")
+ extInfo.optString("PRIZE_UNIT", ""));
Log.reportTask(task.optString("taskId", title), true);
} else {
Log.magicBox("余额宝体验金💰任务[" + title + "]未领到奖#status="
+ task.optString("simplifiedStatus", ""));
Log.reportTask(task.optString("taskId", title), Log.Bucket.PENDING);
}
} catch (Throwable t) {
Log.err("YebExpGold", "doTask err:", t);
MagicBox.reportCatch(task.optString("taskId", "体验金任务"), t);
}
}
if (reported == 0) {
Log.reportTask("体验金任务（本轮列表为空）", Log.Bucket.SKIPPED);
}
}

private void activateTrials() {
JSONObject jo = parse(ApplicationHook.requestString(
"alipay.yebprod.promo.yebTrialAsset", "[null]"));
// 三种情况分开判（2026-12-19 审计）：没回包/服务端拒绝是失败；
// 查询成功但不下发 trialInfoList 是这个接口的正常空形态——XR 两份实包
// 都是 success:true 没这个字段（签到的体验金走新玩法账户，不进旧式券列表），
// XR 静默结束。以前三种压成一个失败，每轮固定失败1。
if (jo == null) {
Log.taskResult("体验金激活查询", false, "激活查询没回包");
return;
}
if (!jo.optBoolean("success", false)) {
Log.taskResult("体验金激活查询", false, reason(jo));
return;
}
JSONArray trialInfoList = jo.optJSONArray("trialInfoList");
if (trialInfoList == null) {
Log.taskSkipped("体验金激活", "服务端没下发待激活列表（没有旧式体验金券）");
return;
}
int reported = 0;
for (int i = 0; i < trialInfoList.length(); i++) {
JSONObject item = trialInfoList.optJSONObject(i);
if (item == null || "A".equals(item.optString("status", ""))) {
continue;
}
String trialId = item.optString("trialId", "");
reported++;
if (trialId.isEmpty()) {
// 未激活却没 trialId，激活不了：数据异常记失败
Log.taskResult("激活::缺trialId", false, "待激活项没 trialId，激活不了");
continue;
}
try {
JSONObject p = parse(requestString(
"alipay.yebprod.promo.yebTrial.active",
"\"couponId\":\"" + trialId + "\",\"type\":\"YEB_TRIAL\""));
JSONObject amount = p == null? null: p.optJSONObject("amount");
String amountText = amount == null? "": amount.optString("amount", "");
if (p == null) {
Log.taskResult("激活::" + trialId, false, "激活调用没回包");
} else if (amountText.isEmpty()) {
// 回包非空不等于激活成：XR 直接取 p.amount.amount，缺了抛错等于校验过；
// 这里显式校验，拒绝包别记成「使用[元]」的假成功
Log.taskResult("激活::" + trialId, false, "服务端没确认激活（回包没金额），" + reason(p));
} else {
Log.magicBox("余额宝体验金💰使用[" + amountText
+ "元]开始计算收益[" + p.optString("confirmDate", "")
+ "]第一笔收益到账[" + p.optString("profitDate", "") + "]");
Log.reportTask("激活::" + trialId, true);
}
} catch (Throwable t) {
Log.err("YebExpGold", "activate err:", t);
MagicBox.reportCatch("激活::" + trialId, t);
}
}
if (reported == 0) {
// 列表空或全部已激活（status=A）
Log.taskSkipped("体验金激活", "没有待激活的（列表空或全部已激活）");
}
}
}
