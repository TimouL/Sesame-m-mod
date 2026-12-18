package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;

/**
* 余额宝养鱼（2026-12-11 移植自 XR YebSceneBff.js，1 函数原样）：
* ① 签到日历：registration.query 查 prizeDetailList，状态不是 NOT_STARTED/SIGNED_IN 的逐个
* registration.trigger 领取，日志「签到{prizeDayText}+{prizeName}{prizeAmountText}」；
* ② 喂鱼任务：incomePlusFeedTaskList 的 uncompletedList，NONE_SIGNUP 先 task.trigger、
* SIGNUP_COMPLETE/NOT_DONE 先 task.complete、TO_RECEIVE 直接 task.receive，
* receive 成功且有 TASK_MORPHO_DETAIL 时日志「完成[title]subTitle」；
* ③ 领金泡泡 + 喂鱼：incomePlus.index 拿 contractId/coinOrderList/foodAmount，
* orderStatus!=I 且到领取日的 receiveGold 领取；foodAmount 非 0 时 feedingFish 全喂；
* ④ 金泡泡兑换：queryPrizeRedemptionInfo，临近月末（本月最后两天起）先把快过期金泡泡
* 捐赠兑换 benefitList，再按 currentGoldAmount 兑换 prizeList 里够得着的奖品。
* XR 的 isToday() 门禁（签到段与兑换段）mod 无对应物：签到靠状态幂等、兑换靠余额判断，不加门禁。
* XR 的 isRealName 门禁 mod 无对应物，不加。请求体裸片段按宿主 requestString 包 [{...}] 的形态手动包。
*/
public class YebFish {

private void log(String msg) {
Log.magicBox("余额宝养鱼🐟" + msg);
}

private JSONObject requestString(String api, String fragment) {
try {
String body = fragment == null || fragment.isEmpty()? "[{}]": "[{" + fragment + "}]";
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
Log.printStackTrace(t);
return null;
}
}

private JSONObject requestStringAll(String api, String fragment) {
try {
String body = fragment == null || fragment.isEmpty()? "[{}]": "[{" + fragment + "}]";
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
Log.printStackTrace(t);
return null;
}
}

private JSONObject requestStringNew(String api, String body) {
try {
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
Log.printStackTrace(t);
return null;
}
}

private static List<JSONObject> toList(JSONArray arr) {
List<JSONObject> list = new ArrayList<>();
if (arr!= null) {
for (int i = 0; i < arr.length(); i++) {
JSONObject o = arr.optJSONObject(i);
if (o!= null) {
list.add(o);
}
}
}
return list;
}

private static int parseInt(Object v) {
try {
return Integer.parseInt(String.valueOf(v));
} catch (Throwable t) {
return 0;
}
}

public void run() {
// 开始/结束由框架配置项行管，不再无条件报「完成」
try {
signInSection();
feedTaskSection();
indexSection();
redeemSection();
} catch (Throwable t) {
Log.printStackTrace(t);
MagicBox.reportCatch("余额宝养鱼", t);
}
}

private void signInSection() {
try {
JSONObject resp = requestString("com.alipay.yebscenebff.needle.registration.query",
"\"playActionCode\":\"SIGN_IN_CALENDAR_RECALL\",\"playEntrance\":\"INCOME_PLUS_SIGN_IN_AWARD\"");
JSONObject result = resp == null? null: resp.optJSONObject("result");
JSONArray list = result == null? null: result.optJSONArray("prizeDetailList");
if (list == null) {
Log.reportTask("养鱼签到", false);
return;
}
boolean signedAny = false;
for (JSONObject item: toList(list)) {
String status = item.optString("signStatus", "");
if ("NOT_STARTED".equals(status) || "SIGNED_IN".equals(status)) {
continue;
}
signedAny = true;
JSONObject trig = requestString("com.alipay.yebscenebff.needle.registration.trigger",
"\"playActionCode\": \"SIGNIN_TRIGGER\",\"playEntrance\": \"INCOME_PLUS_SIGN_IN_AWARD\",\"prizeId\": \""
+ item.optString("prizeId", "") + "\"");
if (trig!= null) {
log("签到" + item.optString("prizeDayText", "") + "+"
+ item.optString("prizeName", "") + item.optString("prizeAmountText", ""));
Log.reportTask("养鱼签到", true);
} else {
Log.reportTask("养鱼签到", false);
}
}
if (!signedAny) {
Log.reportTask("养鱼签到", Log.Bucket.SKIPPED);
}
} catch (Throwable t) {
Log.printStackTrace(t);
MagicBox.reportCatch("养鱼签到", t);
}
}

private void feedTaskSection() {
try {
JSONObject resp = requestString("com.alipay.yebscenebff.needle.incomePlusFeedTaskList", "");
JSONObject result = resp == null? null: resp.optJSONObject("result");
JSONObject info = result == null? null: result.optJSONObject("taskListInfo");
JSONArray list = info == null? null: info.optJSONArray("uncompletedList");
if (list == null) {
Log.reportTask("喂鱼任务查询", false);
return;
}
log("喂鱼任务列表[" + list.length() + "个]");
int reported = 0;
for (JSONObject task: toList(list)) {
reported++;
String fragment = "\"appName\": \"yebscenebff\",\"withJson\": false,\"extParams\": {\"appletId\": \""
+ task.optString("appletId", "") + "\",\"taskId\": \""
+ task.optString("taskId", "") + "\",\"version\": 2},\"path\": \"";
String status = task.optString("taskProcessStatus", "");
if ("NONE_SIGNUP".equals(status)) {
requestString("com.alipay.yebscenebff.promosdk.index.forward", fragment + "task.trigger\"");
} else if ("SIGNUP_COMPLETE".equals(status) || "NOT_DONE".equals(status)) {
requestStringAll("com.alipay.yebscenebff.promosdk.index.forward", fragment + "task.complete\"");
} else if (!"TO_RECEIVE".equals(status)) {
// 没见过的任务状态本轮不做：记跳过，不然整表这类时这一段是空的
Log.reportTask(task.optString("taskId", ""), Log.Bucket.SKIPPED);
continue;
}
JSONObject recv = requestString("com.alipay.yebscenebff.promosdk.index.forward",
fragment + "task.receive\"");
if (recv == null) {
Log.reportTask(task.optString("taskId", ""), false);
continue;
}
Log.reportTask(task.optString("taskId", ""), true);
JSONObject ext = task.optJSONObject("taskExtProps");
JSONObject detail = ext == null? null: ext.optJSONObject("TASK_MORPHO_DETAIL");
if (detail!= null) {
log("完成[" + detail.optString("title", "") + "]" + detail.optString("subTitle", ""));
}
}
if (reported == 0) {
Log.reportTask("喂鱼任务（本轮列表为空）", Log.Bucket.SKIPPED);
}
} catch (Throwable t) {
Log.printStackTrace(t);
MagicBox.reportCatch("喂鱼任务", t);
}
}

private void indexSection() {
try {
JSONObject resp = requestString("com.alipay.yebscenebff.needle.incomePlus.index",
"\"bizScenario\":\"YEB_HOME\",\"newScene\":\"otherTask\",\"version\":\"V1\"");
JSONObject result = resp == null? null: resp.optJSONObject("result");
if (result == null) {
log("养鱼主页无数据");
Log.reportTask("养鱼主页", false);
return;
}
String contractId = result.optString("contractId", "");
JSONArray coinList = result.optJSONArray("coinOrderList");
int coinReported = 0;
try {
if (coinList!= null &&!contractId.isEmpty()) {
for (JSONObject coin: toList(coinList)) {
String receiveDate = coin.optString("whenReceiveCoinDate", "");
if ("I".equals(coin.optString("orderStatus", ""))) {
continue;
}
if (!receiveDate.isEmpty()) {
try {
long when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
.parse(receiveDate).getTime();
if (when > System.currentTimeMillis()) {
continue;
}
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
}
JSONObject recv = requestString("com.alipay.yebscenebff.needle.incomePlus.receiveGold",
"\"contractId\": \"" + contractId + "\",\"orderId\": \""
+ coin.optString("orderId", "") + "\"");
coinReported++;
if (recv == null) {
Log.reportTask("金泡泡::" + coin.optString("orderId", ""), false);
break;
}
String coinAmount = coin.optString("amount", coin.optString("coinAmount", ""));
log("领取" + (coinAmount.isEmpty() ? "" : "+" + coinAmount) + "金泡泡");
Log.reportTask("金泡泡::" + coin.optString("orderId", ""), true);
}
}
} catch (Throwable t) {
Log.printStackTrace(t);
MagicBox.reportCatch("领金泡泡", t);
coinReported++;
}
if (coinReported == 0) {
// 没有到领取日的金泡泡（或主页没给订单/contractId）
Log.reportTask("领金泡泡（没有可领的）", Log.Bucket.SKIPPED);
}
JSONObject food = result.optJSONObject("foodAmount");
String foodAmount = food == null? "": food.optString("amount", "");
if (!foodAmount.isEmpty() &&!"0".equals(foodAmount)) {
JSONObject feed = requestString("com.alipay.yebscenebff.needle.incomePlus.feedingFish",
"\"amount\": \"" + foodAmount + "\",\"contractId\": \"" + contractId + "\"");
if (feed!= null) {
log("喂鱼-" + foodAmount + "鱼粮");
Log.reportTask("喂鱼", true);
} else {
Log.reportTask("喂鱼", false);
}
} else {
log("无鱼粮可喂");
Log.reportTask("喂鱼", Log.Bucket.SKIPPED);
}
} catch (Throwable t) {
Log.printStackTrace(t);
MagicBox.reportCatch("养鱼主页", t);
}
}

private void redeemSection() {
try {
JSONObject resp = requestStringNew(
"com.alipay.yebscenebff.needle.incomePlus.queryPrizeRedemptionInfo", "[null]");
JSONObject result = resp == null? null: resp.optJSONObject("result");
if (result == null) {
Log.reportTask("金泡泡兑换查询", false);
return;
}
int redeemReported = 0;
// XR：本月最后两天起（下月1日-2天 00:00 之后）先捐赠快过期金泡泡
Calendar threshold = Calendar.getInstance();
threshold.set(Calendar.DAY_OF_MONTH, 1);
threshold.add(Calendar.MONTH, 1);
threshold.add(Calendar.DAY_OF_MONTH, -2);
threshold.set(Calendar.HOUR_OF_DAY, 0);
threshold.set(Calendar.MINUTE, 0);
threshold.set(Calendar.SECOND, 0);
threshold.set(Calendar.MILLISECOND, 0);
if (System.currentTimeMillis() >= threshold.getTimeInMillis()) {
int expire = parseInt(result.opt("expireGoldAmount"));
JSONArray benefits = result.optJSONArray("benefitList");
if (expire > 0 && benefits!= null) {
for (JSONObject benefit: toList(benefits)) {
if (!"VALID".equals(benefit.optString("status", ""))) {
continue;
}
int amount = parseInt(benefit.opt("amount"));
if (amount <= 0) {
continue;
}
while (expire > 0 && amount <= expire) {
JSONObject redeem = requestString(
"com.alipay.yebscenebff.needle.incomePlus.redeemPrize",
"\"amount\": " + amount + ",\"campId\": \""
+ benefit.optString("campId", "") + "\",\"prizeId\": \""
+ benefit.optString("prizeId", "") + "\"");
redeemReported++;
if (redeem == null) {
Log.reportTask("过期金泡泡捐赠", false);
break;
}
expire -= amount;
log("过期捐赠[" + benefit.optString("title", "") + "]-" + amount + "金泡泡");
Log.reportTask(null, true);
if (expire <= 0) {
break;
}
}
if (expire <= 0) {
break;
}
}
}
}
int current = parseInt(result.opt("currentGoldAmount"));
JSONArray prizes = result.optJSONArray("prizeList");
if (prizes == null) {
if (redeemReported == 0) {
Log.reportTask("金泡泡兑换查询", false);
}
return;
}
log("金泡泡余额[" + current + "]");
for (JSONObject prize: toList(prizes)) {
if (!"VALID".equals(prize.optString("status", ""))) {
continue;
}
int amount = parseInt(prize.opt("amount"));
if (current < amount) {
continue;
}
JSONObject redeem = requestString("com.alipay.yebscenebff.needle.incomePlus.redeemPrize",
"\"amount\": " + amount + ",\"campId\": \"" + prize.optString("campId", "")
+ "\",\"prizeId\": \"" + prize.optString("prizeId", "") + "\"");
redeemReported++;
if (redeem == null) {
Log.reportTask("兑换::" + prize.optString("prizeId", ""), false);
} else {
log("兑换[" + prize.optString("prizeValue", "") + prize.optString("title", "")
+ "]-" + amount + "金泡泡");
Log.reportTask("兑换::" + prize.optString("prizeId", ""), true);
}
}
if (redeemReported == 0) {
// 余额够不着任何有效奖品，也没有快过期的要捐
Log.reportTask("金泡泡兑换（没有够得着的奖品）", Log.Bucket.SKIPPED);
}
} catch (Throwable t) {
Log.printStackTrace(t);
MagicBox.reportCatch("金泡泡兑换", t);
}
}
}
