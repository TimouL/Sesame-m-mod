package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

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

/** 未准入当日标记：admit=false 一天之内不会变，查过一次今天就不再查。 */
private static final String NOT_ADMITTED_FLAG = "carGodNotAdmitted";

private String requestString(String api, String bodyFragment) {
return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
}

public void run() {
// 开始/完成行由框架出，模块不自己再打一份
if (!ExecContext.isForce() && Status.hasFlagToday(NOT_ADMITTED_FLAG)) {
Log.taskSkipped("车神卡权益", "今天已查过：账号没被准入/没开通车神卡，今天不再查");
return;
}
int claimed = 0;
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
if (result != null) {
noBenefit = claimed == 0;
} else if (claimed > 0) {
// 领过之后再查没 result：本轮领到的已经逐条记了，不再添一笔
} else if (jo == null) {
Log.taskResult("车神卡权益查询", false, "权益查询没回包");
} else if (jo.optBoolean("success", false)) {
// 2026-12-19 分身实包：success:true，data 只有 admit/signed/frozen 等
// 准入字段、没有 result——账号没被准入/没开通车神卡时服务端就不给
// 权益列表，这是正常无权益不是拒绝（XR 20 次也没领到过）。
// 只打 admit/signed 两个关键字段，不打整包。
boolean admit = data != null && data.optBoolean("admit", false);
boolean signed = data != null && data.optBoolean("signed", false);
if (data != null && data.has("admit") && !admit) {
Status.flagToday(NOT_ADMITTED_FLAG);
Log.taskSkipped("车神卡权益", "账号没被准入/没开通车神卡（admit=false、signed="
+ signed + "），服务端没给权益列表，今天不再查");
} else {
Log.taskSkipped("车神卡权益", "查询成功但服务端没给权益列表（admit=" + admit
+ "、signed=" + signed + "），本轮无可领权益");
}
} else {
Log.taskResult("车神卡权益查询", false, reason(jo));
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
Log.taskResult("车神卡领取", false, "触发无结果，服务端未确认，" + reason(triggerJo));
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
Log.err("CarGodCard", "run err:", t);
MagicBox.reportCatch("车神卡权益", t);
}
if (noBenefit) {
if (triggerUnconfirmed) {
Log.taskResult("车神卡权益", false, "触发回空、再查又无权益，服务端没确认领取");
} else {
Log.taskSkipped("车神卡权益", "无可领权益");
}
}
}
}
