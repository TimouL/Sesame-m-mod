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
import io.github.aw1y2z.sesame.util.TaskCancelledException;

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
*
* <p>日志合规（2026-12-22）：专项只留带面包屑的一行最终结果
* （{@link MagicBoxLog}），过程只进运行，原始返回只进诊断/样本，失败出专项
* 最终行并带诊断字段（prizeId/taskId/contractId/orderId 等标识不进日志）。
* 假成功只改日志口径：领取/喂鱼/兑换回包非空不等于服务端确认，只认顶层
* success/isSuccess 为真才报完成并计收益/花费；未确认记待处理、不计收益，
* 逻辑分支与内部标记（捐赠扣 expire、金泡泡继续下一条等）照原样不动。
* 各接口确认字段形态未实证，success/isSuccess 之外的确认形态暂记待处理，
* 待实包复核。计数键带序号防空串/同名互覆。预期状态（无可领、无鱼粮、
* 列表空）记跳过不进异常；服务端业务拒绝文案未实证，失败暂全按非预期
* 交诊断。请求层异常照旧吞成 null（取消异常也被吞，属原逻辑未动），
* 堆栈改走 Log.err 带接口名，上层按无响应出失败行。
*/
public class YebFish {

/** 异常的人话说明，直接写进失败最终行；完整堆栈照旧走 Log.err。 */
private static String describe(Throwable t) {
String msg = t.getMessage();
String text = t.getClass().getSimpleName()
+ (msg == null || msg.trim().isEmpty() ? "" : "：" + msg.trim());
return text.length() > 140 ? text.substring(0, 140) + "…" : text;
}

/** 整数金额才计收益/花费（读不出不计，结果行已带原文）。 */
private static long parseLongOrZero(String text) {
try {
return Long.parseLong(text.trim());
} catch (Throwable ignored) {
return 0;
}
}

private JSONObject requestString(String api, String fragment) {
try {
String body = fragment == null || fragment.isEmpty()? "[{}]": "[{" + fragment + "}]";
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
Log.err("YebFish", api + " err:", t);
return null;
}
}

private JSONObject requestStringAll(String api, String fragment) {
try {
String body = fragment == null || fragment.isEmpty()? "[{}]": "[{" + fragment + "}]";
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
Log.err("YebFish", api + " err:", t);
return null;
}
}

private JSONObject requestStringNew(String api, String body) {
try {
String resp = ApplicationHook.requestString(api, body);
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
Log.err("YebFish", api + " err:", t);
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
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("余额宝养鱼", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebFish", "run err:", t);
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
if (resp == null) {
MagicBoxLog.failRaw("养鱼签到查询", "养鱼签到查询", "养鱼签到 · 查签到日历",
"com.alipay.yebscenebff.needle.registration.query",
"EMPTY_RESPONSE", "签到日历查询无响应（网络或服务端未返回）", "",
"本轮不签到，下轮再查", false,
"playActionCode=SIGN_IN_CALENDAR_RECALL；playEntrance=INCOME_PLUS_SIGN_IN_AWARD");
} else {
MagicBoxLog.failRaw("养鱼签到查询", "养鱼签到查询", "养鱼签到 · 查签到日历",
"com.alipay.yebscenebff.needle.registration.query",
MagicBoxLog.codeOf(resp),
"签到日历查询没回奖品列表（" + MagicBoxLog.messageOf(resp) + "）",
resp.toString(), "本轮不签到，下轮再查", false,
"playActionCode=SIGN_IN_CALENDAR_RECALL；playEntrance=INCOME_PLUS_SIGN_IN_AWARD");
}
return;
}
boolean signedAny = false;
int seq = 0;
for (JSONObject item: toList(list)) {
String status = item.optString("signStatus", "");
if ("NOT_STARTED".equals(status) || "SIGNED_IN".equals(status)) {
continue;
}
signedAny = true;
seq++;
// 计数键带序号：多条可领签到逐条计数不互相覆盖
String key = "养鱼签到::" + seq;
JSONObject trig = requestString("com.alipay.yebscenebff.needle.registration.trigger",
"\"playActionCode\": \"SIGNIN_TRIGGER\",\"playEntrance\": \"INCOME_PLUS_SIGN_IN_AWARD\",\"prizeId\": \""
+ item.optString("prizeId", "") + "\"");
if (trig == null) {
MagicBoxLog.failRaw(key, "养鱼签到", "养鱼签到 · 领取签到奖",
"com.alipay.yebscenebff.needle.registration.trigger",
"EMPTY_RESPONSE", "签到领取无响应，服务端未确认", "",
"本轮不确认，下轮再查日历", false,
"playActionCode=SIGNIN_TRIGGER；playEntrance=INCOME_PLUS_SIGN_IN_AWARD（prizeId 不记录）");
} else if (MagicBoxLog.success(trig)) {
String prizeName = item.optString("prizeName", "");
MagicBoxLog.task(key, "养鱼签到", Log.Bucket.SUCCESS,
"签到" + item.optString("prizeDayText", "") + "+"
+ prizeName + item.optString("prizeAmountText", ""));
Log.addReward(prizeName.isEmpty() ? "养鱼签到奖品" : prizeName, 1);
} else {
// 回包非空未确认不报完成、不计收益（逻辑照原样继续下一条）
MagicBoxLog.task(key, "养鱼签到", Log.Bucket.PENDING,
"签到领取有响应但服务端未确认成功（" + MagicBoxLog.messageOf(trig)
+ "），不算签到");
MagicBoxLog.sample("养鱼签到领取未确认", trig.toString());
}
}
if (!signedAny) {
MagicBoxLog.task("养鱼签到", Log.Bucket.SKIPPED,
"没有可领的签到（未开始或已签）");
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("养鱼签到", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebFish", "signInSection err:", t);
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
if (resp == null) {
MagicBoxLog.failRaw("喂鱼任务查询", "喂鱼任务查询", "喂鱼任务 · 查任务列表",
"com.alipay.yebscenebff.needle.incomePlusFeedTaskList",
"EMPTY_RESPONSE", "喂鱼任务查询无响应（网络或服务端未返回）", "",
"本轮不做喂鱼任务，下轮再查", false, "请求体=[{}]");
} else {
MagicBoxLog.failRaw("喂鱼任务查询", "喂鱼任务查询", "喂鱼任务 · 查任务列表",
"com.alipay.yebscenebff.needle.incomePlusFeedTaskList",
MagicBoxLog.codeOf(resp),
"喂鱼任务查询没回任务列表（" + MagicBoxLog.messageOf(resp) + "）",
resp.toString(), "本轮不做喂鱼任务，下轮再查", false, "请求体=[{}]");
}
return;
}
MagicBoxLog.runtime("喂鱼任务列表[" + list.length() + "个]");
int reported = 0;
List<JSONObject> tasks = toList(list);
for (int i = 0; i < tasks.size(); i++) {
JSONObject task = tasks.get(i);
reported++;
// 计数键带序号：taskId 空串/重复时逐条计数不互相覆盖，标识不进日志
String key = "喂鱼任务::" + i;
JSONObject ext = task.optJSONObject("taskExtProps");
JSONObject detail = ext == null? null: ext.optJSONObject("TASK_MORPHO_DETAIL");
String title = detail == null? "": detail.optString("title", "");
String display = title.isEmpty() ? "喂鱼任务" : "喂鱼任务[" + title + "]";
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
MagicBoxLog.task(key, display, Log.Bucket.SKIPPED,
"任务状态 " + status + " 本轮不做");
continue;
}
JSONObject recv = requestString("com.alipay.yebscenebff.promosdk.index.forward",
fragment + "task.receive\"");
if (recv == null) {
MagicBoxLog.failRaw(key, display, "喂鱼任务 · 领取任务奖励",
"com.alipay.yebscenebff.promosdk.index.forward",
"EMPTY_RESPONSE", "领取无响应，服务端未确认", "",
"本轮不确认，下轮再查任务列表", false,
"path=task.receive；version=2（appletId/taskId 不记录）");
continue;
}
if (MagicBoxLog.success(recv)) {
// 任务奖励没有结构化奖品字段（只有 title/subTitle 文案），不计收益
MagicBoxLog.task(key, display, Log.Bucket.SUCCESS,
detail != null
? "完成[" + title + "]" + detail.optString("subTitle", "")
: "服务端已确认领取");
} else {
// 回包非空未确认不报完成（逻辑照原样继续下一条）
MagicBoxLog.task(key, display, Log.Bucket.PENDING,
"领取有响应但服务端未确认成功（" + MagicBoxLog.messageOf(recv)
+ "），不算完成");
MagicBoxLog.sample("喂鱼任务领取未确认", recv.toString());
}
}
if (reported == 0) {
MagicBoxLog.task("喂鱼任务", Log.Bucket.SKIPPED, "本轮任务列表为空");
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("喂鱼任务", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebFish", "feedTaskSection err:", t);
MagicBox.reportCatch("喂鱼任务", t);
}
}

private void indexSection() {
try {
JSONObject resp = requestString("com.alipay.yebscenebff.needle.incomePlus.index",
"\"bizScenario\":\"YEB_HOME\",\"newScene\":\"otherTask\",\"version\":\"V1\"");
JSONObject result = resp == null? null: resp.optJSONObject("result");
if (result == null) {
if (resp == null) {
MagicBoxLog.failRaw("养鱼主页", "养鱼主页", "养鱼主页 · 查金泡泡与鱼粮",
"com.alipay.yebscenebff.needle.incomePlus.index",
"EMPTY_RESPONSE", "养鱼主页查询无响应（网络或服务端未返回）", "",
"本轮不领金泡泡不喂鱼，下轮再查", false,
"bizScenario=YEB_HOME；newScene=otherTask；version=V1");
} else {
MagicBoxLog.failRaw("养鱼主页", "养鱼主页", "养鱼主页 · 查金泡泡与鱼粮",
"com.alipay.yebscenebff.needle.incomePlus.index",
MagicBoxLog.codeOf(resp),
"养鱼主页没回数据（" + MagicBoxLog.messageOf(resp) + "）",
resp.toString(), "本轮不领金泡泡不喂鱼，下轮再查", false,
"bizScenario=YEB_HOME；newScene=otherTask；version=V1");
}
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
// 计数键带序号：orderId 空串/重复时逐条计数不互相覆盖，标识不进日志
String key = "金泡泡::" + coinReported;
if (recv == null) {
MagicBoxLog.failRaw(key, "领金泡泡", "领金泡泡 · 领取",
"com.alipay.yebscenebff.needle.incomePlus.receiveGold",
"EMPTY_RESPONSE", "领取无响应，服务端未确认", "",
"本轮停领，下轮再查主页", false,
"contractId/orderId 不记录");
break;
}
String coinAmount = coin.optString("amount", coin.optString("coinAmount", ""));
if (MagicBoxLog.success(recv)) {
MagicBoxLog.task(key, "领金泡泡", Log.Bucket.SUCCESS,
"领取" + (coinAmount.isEmpty() ? "" : "+" + coinAmount) + "金泡泡");
Log.addReward("金泡泡", parseLongOrZero(coinAmount));
} else {
// 回包非空未确认不报完成、不计收益（逻辑照原样继续下一条）
MagicBoxLog.task(key, "领金泡泡", Log.Bucket.PENDING,
"领取有响应但服务端未确认成功（" + MagicBoxLog.messageOf(recv)
+ "），不算领到");
MagicBoxLog.sample("领金泡泡未确认", recv.toString());
}
}
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("领金泡泡", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebFish", "receiveGold err:", t);
MagicBox.reportCatch("领金泡泡", t);
coinReported++;
}
if (coinReported == 0) {
// 没有到领取日的金泡泡（或主页没给订单/contractId）
MagicBoxLog.task("领金泡泡", Log.Bucket.SKIPPED,
"没有可领的（没到领取日或主页没给订单）");
}
JSONObject food = result.optJSONObject("foodAmount");
String foodAmount = food == null? "": food.optString("amount", "");
if (!foodAmount.isEmpty() &&!"0".equals(foodAmount)) {
JSONObject feed = requestString("com.alipay.yebscenebff.needle.incomePlus.feedingFish",
"\"amount\": \"" + foodAmount + "\",\"contractId\": \"" + contractId + "\"");
if (feed == null) {
MagicBoxLog.failRaw("喂鱼", "喂鱼", "喂鱼 · 全喂鱼粮",
"com.alipay.yebscenebff.needle.incomePlus.feedingFish",
"EMPTY_RESPONSE", "喂鱼无响应，服务端未确认", "",
"本轮不确认，下轮再查主页", false,
"amount=" + foodAmount + "（contractId 不记录）");
} else if (MagicBoxLog.success(feed)) {
MagicBoxLog.task("喂鱼", Log.Bucket.SUCCESS,
"喂鱼-" + foodAmount + "鱼粮");
Log.addSpending("鱼粮", parseLongOrZero(foodAmount));
} else {
// 回包非空未确认不报完成、不计花费
MagicBoxLog.task("喂鱼", Log.Bucket.PENDING,
"喂鱼有响应但服务端未确认成功（" + MagicBoxLog.messageOf(feed)
+ "），不算喂成");
MagicBoxLog.sample("喂鱼未确认", feed.toString());
}
} else {
MagicBoxLog.task("喂鱼", Log.Bucket.SKIPPED, "无鱼粮可喂");
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("养鱼主页", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebFish", "indexSection err:", t);
MagicBox.reportCatch("养鱼主页", t);
}
}

private void redeemSection() {
try {
JSONObject resp = requestStringNew(
"com.alipay.yebscenebff.needle.incomePlus.queryPrizeRedemptionInfo", "[null]");
JSONObject result = resp == null? null: resp.optJSONObject("result");
if (result == null) {
if (resp == null) {
MagicBoxLog.failRaw("金泡泡兑换查询", "金泡泡兑换查询", "金泡泡兑换 · 查余额与奖品",
"com.alipay.yebscenebff.needle.incomePlus.queryPrizeRedemptionInfo",
"EMPTY_RESPONSE", "兑换查询无响应（网络或服务端未返回）", "",
"本轮不兑换，下轮再查", false, "请求体=[null]");
} else {
MagicBoxLog.failRaw("金泡泡兑换查询", "金泡泡兑换查询", "金泡泡兑换 · 查余额与奖品",
"com.alipay.yebscenebff.needle.incomePlus.queryPrizeRedemptionInfo",
MagicBoxLog.codeOf(resp),
"兑换查询没回数据（" + MagicBoxLog.messageOf(resp) + "）",
resp.toString(), "本轮不兑换，下轮再查", false, "请求体=[null]");
}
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
// 计数键带序号：多次捐赠逐条计数不互相覆盖，标识不进日志
String key = "过期金泡泡捐赠::" + redeemReported;
if (redeem == null) {
MagicBoxLog.failRaw(key, "过期金泡泡捐赠", "金泡泡兑换 · 捐赠快过期金泡泡",
"com.alipay.yebscenebff.needle.incomePlus.redeemPrize",
"EMPTY_RESPONSE", "捐赠无响应，服务端未确认", "",
"本轮停捐这一项，下轮再查", false,
"amount=" + amount + "（campId/prizeId 不记录）");
break;
}
expire -= amount;
if (MagicBoxLog.success(redeem)) {
MagicBoxLog.task(key, "过期金泡泡捐赠", Log.Bucket.SUCCESS,
"过期捐赠[" + benefit.optString("title", "") + "]-" + amount + "金泡泡");
Log.addSpending("金泡泡", amount);
} else {
// 回包非空未确认不报完成、不计花费；expire 照原逻辑扣减，
// 与待处理口径不一致属假成功改造残留，逻辑未动
MagicBoxLog.task(key, "过期金泡泡捐赠", Log.Bucket.PENDING,
"捐赠有响应但服务端未确认成功（" + MagicBoxLog.messageOf(redeem)
+ "），不算捐成");
MagicBoxLog.sample("过期金泡泡捐赠未确认", redeem.toString());
}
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
MagicBoxLog.failRaw("金泡泡兑换查询", "金泡泡兑换查询", "金泡泡兑换 · 查余额与奖品",
"com.alipay.yebscenebff.needle.incomePlus.queryPrizeRedemptionInfo",
"NO_PRIZE_LIST", "兑换查询没回奖品列表",
resp.toString(), "本轮不兑换，下轮再查", false, "请求体=[null]");
}
return;
}
MagicBoxLog.runtime("金泡泡余额[" + current + "]");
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
// 计数键带序号：prizeId 空串/重复时逐条计数不互相覆盖，标识不进日志
String key = "兑换::" + redeemReported;
if (redeem == null) {
MagicBoxLog.failRaw(key, "兑换奖品", "金泡泡兑换 · 兑换",
"com.alipay.yebscenebff.needle.incomePlus.redeemPrize",
"EMPTY_RESPONSE", "兑换无响应，服务端未确认", "",
"本轮不确认，下轮再查余额", false,
"amount=" + amount + "（campId/prizeId 不记录）");
} else if (MagicBoxLog.success(redeem)) {
String prizeName = prize.optString("prizeValue", "")
+ prize.optString("title", "");
MagicBoxLog.task(key, "兑换奖品", Log.Bucket.SUCCESS,
"兑换[" + prizeName + "]-" + amount + "金泡泡");
Log.addReward(prizeName.isEmpty() ? "金泡泡兑换奖品" : prizeName, 1);
Log.addSpending("金泡泡", amount);
} else {
// 回包非空未确认不报完成、不计收益/花费（逻辑照原样继续下一条）
MagicBoxLog.task(key, "兑换奖品", Log.Bucket.PENDING,
"兑换有响应但服务端未确认成功（" + MagicBoxLog.messageOf(redeem)
+ "），不算兑成");
MagicBoxLog.sample("金泡泡兑换未确认", redeem.toString());
}
}
if (redeemReported == 0) {
// 余额够不着任何有效奖品，也没有快过期的要捐
MagicBoxLog.task("金泡泡兑换", Log.Bucket.SKIPPED,
"没有够得着的奖品，也没有快过期的要捐");
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("金泡泡兑换", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebFish", "redeemSection err:", t);
MagicBox.reportCatch("金泡泡兑换", t);
}
}
}
