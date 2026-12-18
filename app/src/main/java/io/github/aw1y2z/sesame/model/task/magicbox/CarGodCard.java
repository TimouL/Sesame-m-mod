package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;

/**
* 车神卡（2026-12-11 原样移植自 XR CarGodCard.js，1 个函数）。
*
* <p>循环：benefitQuery 查可领权益（aggregationOfferInfos），为空停；
* benefitTrigger 整包触发领取，逐条记「获得[name-memo]price+unit」，再查下一轮，
* 直到无可领权益或触发无结果。XR 的 isRealName 门禁在 mod 里没有对应物，
* 未实名时服务端查不到权益自然停。
*
* <p>适配：日志走 Log.magicBox；XR requestString 宿主把裸 JSON 片段包成
* [{...}] 再发，mod 不包，这里补上。
*/
public class CarGodCard {

/** XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发；mod 不包，这里补上。 */
private String requestString(String api, String bodyFragment) {
return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
}

public void run() {
// 开始/完成行由框架出，模块不自己再打一份
int claimed = 0;
boolean failed = false;
boolean noBenefit = false;
boolean triggerUnconfirmed = false;
try {
while (true) {
String resp = requestString(
"com.alipay.pcreditbfweb.drpc.cargodcard.v1benefitQuery",
"\"args\":{\"productCode\":\"CAR_MASTER_CARD\"}");
JSONObject jo = resp == null || resp.isEmpty()? null: new JSONObject(resp);
JSONObject data = jo == null? null: jo.optJSONObject("data");
JSONObject result = data == null? null: data.optJSONObject("result");
JSONArray infos = result == null? null: result.optJSONArray("aggregationOfferInfos");
if (infos == null || infos.length() == 0) {
// 查询没回来/结构不对是失败，只有 result 在、权益列表空才是真没可领的。
// 以前两种都记跳过，服务端拒了也看起来像「今天没权益」
if (result == null) {
failed = true;
Log.reportTask("车神卡权益查询", false);
} else {
noBenefit = claimed == 0;
}
break;
}
String triggerResp = requestString(
"com.alipay.pcreditbfweb.drpc.cargodcard.v1benefitTrigger",
"\"args\":{\"offerRequest\":" + infos + "}");
JSONObject triggerJo = triggerResp == null || triggerResp.isEmpty()
? null: new JSONObject(triggerResp);
JSONObject triggerData = triggerJo == null? null: triggerJo.optJSONObject("data");
JSONArray triggerResult = triggerData == null? null: triggerData.optJSONArray("result");
if (triggerResult == null) {
failed = true;
Log.taskResult("车神卡领取", false, "触发无结果，服务端未确认");
break;
}
for (int i = 0; i < triggerResult.length(); i++) {
JSONObject item = triggerResult.optJSONObject(i);
if (item == null) {
continue;
}
String line = "获得[" + item.optString("name", "");
String memo = item.optString("memo", "");
if (!memo.isEmpty()) {
line += "-" + memo;
}
line += "]" + item.optString("price", "") + item.optString("unit", "");
claimed++;
Log.taskResult("车神卡" + line, true, "");
}
if (claimed == 0) {
// 触发回了空结果/全是空条目：下一轮查不到权益时不能记成跳过
triggerUnconfirmed = true;
}
}
} catch (Throwable t) {
failed = true;
Log.err("CarGodCard", "run err:", t);
MagicBox.reportCatch("车神卡权益", t);
}
if (noBenefit) {
Log.reportTask("车神卡权益", triggerUnconfirmed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
}
}
}
