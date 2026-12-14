package io.github.aw1y2z.sesame.model.task.magicbox;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;

/**
* 好家无忧卡：原样移植 Lovesky OtherTask.runHaoJia（2026-12-14）。
* 魔盒入口总闸 haojiaWuyouPlay 新增；原开关 haojiaWuyou「好家无忧卡」原样保留在二级页，两开才跑。
* 动作照原：每日签到、任务列表逐个申报（1.5~2.5 秒随机间隔防限流、风险标题过滤、浏览时长先等够）。
* 原版无运行间隔、无子配置，照原每轮跑。
*/
public class HaoJia {
private static final String TAG = "HaoJia";

public void run() {
long start = System.currentTimeMillis();
Log.magicBox("好家无忧卡 › haojiaWuyouPlay 开始");
Log.magicBox("好家无忧卡开始执行");
try {
JSONObject jSONObject = new JSONObject(HaoJiaRpcCall.querySignIn());
JSONArray jSONArrayOptJSONArray = null;
if (ok(jSONObject)) {
JSONObject jSONObjectComponent = component(jSONObject, "independent_component_sign_in_00966139_independent_component_sign_in_recall");
JSONObject jSONObjectOptJSONObject = jSONObjectComponent == null? null: jSONObjectComponent.optJSONObject("content");
JSONArray jSONArrayOptJSONArray2 = jSONObjectOptJSONObject == null? null: jSONObjectOptJSONObject.optJSONArray("playSignInOrderInfoList");
if (jSONArrayOptJSONArray2!= null && jSONArrayOptJSONArray2.length() > 0) {
JSONObject jSONObjectOptJSONObject2 = jSONArrayOptJSONArray2.optJSONObject(0);
JSONObject jSONObjectOptJSONObject3 = jSONObjectOptJSONObject2 == null? null: jSONObjectOptJSONObject2.optJSONObject("playSignInTemplateInfo");
String strOptString = jSONObjectOptJSONObject3 == null? "": jSONObjectOptJSONObject3.optString("code");
JSONArray jSONArrayOptJSONArray3 = jSONObjectOptJSONObject2 == null? null: jSONObjectOptJSONObject2.optJSONArray("signInRecordInfoList");
if (!strOptString.isEmpty() &&!hasSignedToday(jSONArrayOptJSONArray3) && ok(new JSONObject(HaoJiaRpcCall.doSignIn(strOptString)))) {
Log.magicBox("好家无忧卡签到完成");
}
}
}
JSONObject jSONObjectComponent2 = component(new JSONObject(HaoJiaRpcCall.queryTaskList()), "independent_component_task_reward_00793835_independent_component_task_reward_query");
JSONObject jSONObjectOptJSONObject4 = jSONObjectComponent2 == null? null: jSONObjectComponent2.optJSONObject("content");
if (jSONObjectOptJSONObject4!= null) {
jSONArrayOptJSONArray = jSONObjectOptJSONObject4.optJSONArray("playTaskOrderInfoList");
}
if (jSONArrayOptJSONArray!= null) {
for (int i = 0; i < jSONArrayOptJSONArray.length(); i++) {
// 服务端对任务提交有频率限制（1 秒 1 个会触发"操作太频繁"），
// 逐个之间留 1.5~2.5 秒随机间隔，宁可慢一点也不要被限流整轮失败
if (i > 0) {
sleep(1500 + (long) (Math.random() * 1000));
}
JSONObject jSONObjectOptJSONObject5 = jSONArrayOptJSONArray.optJSONObject(i);
if (jSONObjectOptJSONObject5!= null && "init".equals(jSONObjectOptJSONObject5.optString("taskStatus")) &&!"eventPush".equals(jSONObjectOptJSONObject5.optString("advanceType"))) {
JSONObject jSONObjectOptJSONObject6 = jSONObjectOptJSONObject5.optJSONObject("displayInfo");
String strOptString2 = jSONObjectOptJSONObject6 == null? "": jSONObjectOptJSONObject6.optString("activityName");
if (!containsRisk(strOptString2)) {
String strOptString3 = jSONObjectOptJSONObject5.optString("code");
int iOptInt = jSONObjectOptJSONObject6 == null? 0: jSONObjectOptJSONObject6.optInt("browseTime", 0);
if (iOptInt > 0) {
sleep(((long) iOptInt) * 1000);
}
if (!strOptString3.isEmpty() && ok(new JSONObject(HaoJiaRpcCall.applyTask(strOptString3)))) {
Log.magicBox("好家无忧卡完成任务 " + strOptString2);
}
}
}
}
}
} catch (Throwable th) {
Log.i(TAG, "好家无忧卡执行异常");
Log.printStackTrace(TAG, th);
}
Log.magicBox("好家无忧卡 › haojiaWuyouPlay 结束：完成，耗时"
+ (System.currentTimeMillis() - start) / 1000 + "s");
}

private static JSONObject component(JSONObject jSONObject, String str) {
JSONObject jSONObjectOptJSONObject = jSONObject == null? null: jSONObject.optJSONObject("components");
if (jSONObjectOptJSONObject == null) {
return null;
}
return jSONObjectOptJSONObject.optJSONObject(str);
}

private static boolean containsRisk(String str) {
return str.contains("流量") || str.contains("话费") || str.contains("理财") || str.contains("保险") || str.contains("购车") || str.contains("开通") || str.contains("办理") || str.contains("咨询") || str.contains("黄金");
}

private static boolean hasSignedToday(JSONArray jSONArray) {
String str = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date());
for (int i = 0; jSONArray!= null && i < jSONArray.length(); i++) {
JSONObject jSONObjectOptJSONObject = jSONArray.optJSONObject(i);
if (jSONObjectOptJSONObject!= null && str.equals(jSONObjectOptJSONObject.optString("date").replaceAll("[^0-9]", ""))) {
return true;
}
}
return false;
}

private static boolean ok(JSONObject jSONObject) {
return jSONObject!= null && (jSONObject.optBoolean("success") || jSONObject.optBoolean("isSuccess") || "SUCCESS".equalsIgnoreCase(jSONObject.optString("resultCode")) || "200".equals(jSONObject.optString("resultCode")) || "处理成功".equals(jSONObject.optString("desc")));
}

private static void sleep(long j) {
try {
Thread.sleep(j);
} catch (InterruptedException unused) {
Thread.currentThread().interrupt();
}
}
}
