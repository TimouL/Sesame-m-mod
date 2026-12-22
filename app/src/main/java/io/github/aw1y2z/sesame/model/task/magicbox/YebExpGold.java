package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
* 余额宝体验金（2026-12-11 原样移植自 XR YebExpGold.js，1 个函数三段）。
*
* <p>① 签到：queryMain 拉 signInData.list，今天未签（signStatus 非 SIGNED）
* 才调 signIn，记「签到成功[金额+单位]」；② 任务：taskList 逐个，
* simplifiedStatus 为 not_sign 先 forward trigger，再 forward complete，
* 记「完成任务[标题]+金额单位」；③ 激活：yebTrialAsset 查 trialInfoList，
* status 非 A（未激活）的逐个 yebTrial.active 激活，记收益日期。
*
* <p>适配：XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发，mod 不包，
* 这里补上；requestStringNew 那处体已是 [null] 数组形态，直接发不包。
* XR 的 isRealName 门禁在 mod 里没有对应物。
*
* <p>日志合规（2026-12-22）：专项只留带面包屑的一行最终结果
* （{@link MagicBoxLog}），过程只进运行，原始返回只进诊断/样本，失败出专项
* 最终行并带诊断字段（taskId/appletId/trialId 等标识不进日志）。
* 签到/任务完成只认奖品订单、激活只认回包金额，确认了才按整数金额计
* 「体验金」收益（小数/读不出金额不计，原文进结果行）；未确认记待处理。
* 计数键带序号防 taskId 空串/重复互覆。预期状态（已签到、无待激活列表）
* 记跳过不进异常；服务端业务拒绝文案未实证，失败暂全按非预期交诊断。
*/
public class YebExpGold {

/** XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发；mod 不包，这里补上。 */
private String requestString(String api, String bodyFragment) {
return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
}

private static JSONObject parse(String resp) {
try {
return resp == null || resp.isEmpty()? null: new JSONObject(resp);
} catch (Throwable t) {
return null;
}
}

/** 异常的人话说明，直接写进失败最终行；完整堆栈照旧走 Log.err。 */
private static String describe(Throwable t) {
String msg = t.getMessage();
String text = t.getClass().getSimpleName()
+ (msg == null || msg.trim().isEmpty() ? "" : "：" + msg.trim());
return text.length() > 140 ? text.substring(0, 140) + "…" : text;
}

/**
* 体验金收益：奖品订单/激活金额经服务端确认才计。金额是整数才按「体验金」
* 计（单位原文进结果行明细），小数或读不出不计、不冒充现金。
*/
private static void addExpGoldReward(String amountText) {
try {
double value = Double.parseDouble(amountText.trim());
if (value > 0 && value == Math.floor(value) && value <= 1e12) {
Log.addReward("体验金", (long) value);
}
} catch (Throwable ignored) { /* 金额读不出不计收益，结果行已带原文 */ }
}

public void run() {
// 开始/结束由框架配置项行管
try {
signInAndTasks();
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("体验金主页", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebExpGold", "signInAndTasks err:", t);
MagicBox.reportCatch("体验金主页", t);
}
try {
activateTrials();
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("体验金激活", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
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
if (jo == null) {
MagicBoxLog.failRaw("体验金主页", "体验金主页", "体验金 · 查主页",
"com.alipay.yebscenebff.needle.yebExpGold.queryMain",
"EMPTY_RESPONSE", "主页查询无响应（网络或服务端未返回）", "",
"本轮不签到不做任务，下轮再查", false,
"strategyCode=YEB_TRIAL_ASSET_TASK_BLOCK_REC；daysOfQuerySignInData=21");
} else {
MagicBoxLog.failRaw("体验金主页", "体验金主页", "体验金 · 查主页",
"com.alipay.yebscenebff.needle.yebExpGold.queryMain",
MagicBoxLog.codeOf(jo),
"主页回包没 resultData（" + MagicBoxLog.messageOf(jo) + "）",
jo.toString(), "本轮不签到不做任务，下轮再查", false,
"strategyCode=YEB_TRIAL_ASSET_TASK_BLOCK_REC；daysOfQuerySignInData=21");
}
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
MagicBoxLog.failRaw("体验金签到", "体验金签到", "体验金 · 读签到日历",
"com.alipay.yebscenebff.needle.yebExpGold.queryMain",
"NO_SIGN_CALENDAR", "主页有数据却没签到日历，判不了签没签",
a.toString(), "本轮不签到，下轮再查", false,
"daysOfQuerySignInData=21");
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
MagicBoxLog.task("体验金签到", Log.Bucket.SKIPPED, "今日已签到");
return;
}
needSign = true;
break;
}
if (!needSign) {
// 日历里没有「今天」这一项，判不了签没签
MagicBoxLog.failRaw("体验金签到", "体验金签到", "体验金 · 读签到日历",
"com.alipay.yebscenebff.needle.yebExpGold.queryMain",
"NO_TODAY_ITEM", "签到日历里没有「今天」，判不了签没签",
a.toString(), "本轮不签到，下轮再查", false,
"daysOfQuerySignInData=21");
return;
}
JSONObject jo = parse(requestString(
"com.alipay.yebscenebff.needle.yebExpGold.signIn",
"\"signInPlayId\":\"PLAY102253251\""));
if (jo == null) {
MagicBoxLog.failRaw("体验金签到", "体验金签到", "体验金 · 签到",
"com.alipay.yebscenebff.needle.yebExpGold.signIn",
"EMPTY_RESPONSE", "签到调用无响应，服务端未确认", "",
"本轮不确认，下轮再查日历", false, "signInPlayId=PLAY102253251");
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
MagicBoxLog.task("体验金签到", Log.Bucket.SUCCESS, line);
addExpGoldReward(customMemo.optString("PRIZE_AMOUNT", ""));
} else {
MagicBoxLog.task("体验金签到", Log.Bucket.PENDING,
"服务端没回奖品订单，签没签上未确认（" + MagicBoxLog.messageOf(jo)
+ "），不算签到");
MagicBoxLog.sample("体验金签到未回奖品订单", jo.toString());
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("体验金签到", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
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
MagicBoxLog.failRaw("体验金任务查询", "体验金任务查询", "体验金 · 读任务列表",
"com.alipay.yebscenebff.needle.yebExpGold.queryMain",
"NO_TASK_LIST", "主页回包里没任务列表",
a.toString(), "本轮不做任务，下轮再查", false,
"strategyCode=YEB_TRIAL_ASSET_TASK_BLOCK_REC");
return;
}
MagicBoxLog.runtime("任务列表[" + taskList.length() + "个]");
int reported = 0;
for (int i = 0; i < taskList.length(); i++) {
JSONObject task = taskList.optJSONObject(i);
if (task == null) {
continue;
}
reported++;
// 计数键带序号：taskId 空串/重复时逐条计数不互相覆盖，键不进日志正文
String key = "体验金任务::" + i;
String title = task.optString("title", "");
String display = "任务[" + (title.isEmpty() ? "未命名任务" : title) + "]";
try {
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
MagicBoxLog.failRaw(key, display, "体验金 · 任务报名触发",
"com.alipay.yebscenebff.promosdk.index.forward",
"EMPTY_RESPONSE", "报名触发无响应，服务端未确认", "",
"本轮不做这个任务，下轮再试", false,
"path=task.trigger；version=2（appletId/taskId 不记录）");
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
MagicBoxLog.task(key, display, Log.Bucket.SUCCESS,
"+" + extInfo.optString("PRIZE_AMOUNT", "")
+ extInfo.optString("PRIZE_UNIT", ""));
addExpGoldReward(extInfo.optString("PRIZE_AMOUNT", ""));
} else if (jo == null) {
MagicBoxLog.task(key, display, Log.Bucket.PENDING,
"完成调用无响应，未领到奖（状态 "
+ task.optString("simplifiedStatus", "") + "），不算完成");
} else {
MagicBoxLog.task(key, display, Log.Bucket.PENDING,
"未领到奖（状态 " + task.optString("simplifiedStatus", "")
+ "，" + MagicBoxLog.messageOf(jo) + "），不算完成");
MagicBoxLog.sample("体验金任务未领到奖", jo.toString());
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task(key, display, Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebExpGold", "doTask err:", t);
MagicBox.reportCatch(key, t);
}
}
if (reported == 0) {
MagicBoxLog.task("体验金任务", Log.Bucket.SKIPPED, "本轮任务列表为空");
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
MagicBoxLog.failRaw("体验金激活查询", "体验金激活查询", "体验金 · 查待激活列表",
"alipay.yebprod.promo.yebTrialAsset",
"EMPTY_RESPONSE", "激活查询无响应（网络或服务端未返回）", "",
"本轮不激活，下轮再查", false, "请求体=[null]");
return;
}
if (!jo.optBoolean("success", false)) {
// 分支判定照原样只认 success 字段；success() 在这里只为记风控信号
MagicBoxLog.success(jo);
MagicBoxLog.fail("体验金激活查询", "体验金激活查询", "体验金 · 查待激活列表",
"alipay.yebprod.promo.yebTrialAsset", jo,
"本轮不激活，下轮再查", false, "请求体=[null]");
return;
}
JSONArray trialInfoList = jo.optJSONArray("trialInfoList");
if (trialInfoList == null) {
MagicBoxLog.task("体验金激活", Log.Bucket.SKIPPED,
"服务端没下发待激活列表（没有旧式体验金券）");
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
// 计数键带序号：trialId 缺失/重复时逐条计数不互相覆盖，标识不进日志
String key = "激活::" + reported;
if (trialId.isEmpty()) {
// 未激活却没 trialId，激活不了：数据异常记失败
MagicBoxLog.failRaw(key, "激活体验金", "体验金 · 读待激活项",
"alipay.yebprod.promo.yebTrialAsset",
"NO_TRIAL_ID", "待激活项没 trialId，激活不了",
item.toString(), "本轮跳过这一项，下轮再查", false,
"status=" + item.optString("status", ""));
continue;
}
try {
JSONObject p = parse(requestString(
"alipay.yebprod.promo.yebTrial.active",
"\"couponId\":\"" + trialId + "\",\"type\":\"YEB_TRIAL\""));
JSONObject amount = p == null? null: p.optJSONObject("amount");
String amountText = amount == null? "": amount.optString("amount", "");
if (p == null) {
MagicBoxLog.failRaw(key, "激活体验金", "体验金 · 激活",
"alipay.yebprod.promo.yebTrial.active",
"EMPTY_RESPONSE", "激活调用无响应，服务端未确认", "",
"本轮不确认，下轮再查", false,
"type=YEB_TRIAL（couponId 不记录）");
} else if (amountText.isEmpty()) {
// 回包非空不等于激活成：XR 直接取 p.amount.amount，缺了抛错等于校验过；
// 这里显式校验，拒绝包别记成「使用[元]」的假成功
MagicBoxLog.failRaw(key, "激活体验金", "体验金 · 激活",
"alipay.yebprod.promo.yebTrial.active",
MagicBoxLog.codeOf(p),
"服务端没确认激活（回包没金额，" + MagicBoxLog.messageOf(p) + "）",
p.toString(), "本轮不确认，下轮再查", false,
"type=YEB_TRIAL（couponId 不记录）");
} else {
MagicBoxLog.task(key, "激活体验金", Log.Bucket.SUCCESS,
"使用[" + amountText + "元]开始计算收益["
+ p.optString("confirmDate", "") + "]第一笔收益到账["
+ p.optString("profitDate", "") + "]");
addExpGoldReward(amountText);
}
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task(key, "激活体验金", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("YebExpGold", "activate err:", t);
MagicBox.reportCatch(key, t);
}
}
if (reported == 0) {
// 列表空或全部已激活（status=A）
MagicBoxLog.task("体验金激活", Log.Bucket.SKIPPED,
"没有待激活的（列表空或全部已激活）");
}
}
}
