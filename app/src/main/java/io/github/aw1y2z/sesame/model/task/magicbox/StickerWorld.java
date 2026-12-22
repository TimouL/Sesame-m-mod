package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
* 贴纸世界（2026-12-11 原样移植自 XR Sticker.js，19 个函数）。
*
* <p>四段：① 按月领取可领贴纸；② 积木世界状态机（每日一次标记）：
* 循环单步 K——章节任务完成先领章节奖励，其次画布上同款同级（3 级以下）
* 两块合成，其次放置待收贴纸、放置仓库可合成贴纸（无空位先回收一块腾位），
* 最后回收任务未完成则回收一块；每步后刷新主页，最多 100 步；
* 收尾复查无待处理才写当日完成标记。③ 可升级贴纸逐个升级；
* ④ 每日领取产币（XR 只查当日标记不写，照原样）。
*
* <p>适配：XR requestString/requestStringAll 宿主把裸
* JSON 片段包成 [{...}] 再发，mod 不包，这里补上；requestStringNew 那处体
* 已是 [null] 数组形态，直接发不包；TaskRecord 当日标记对应
* Status.hasFlagToday/flagToday。
*
* <p>日志合规（2026-12-22）：只有入口总开关、无内开关，调度层用同一开关码
* stickerWorldPlay 包一层配置项「贴纸领取与合成」登记（作用域键含层级，
* 入口层与配置项层同码不冲突；开关语义不变，关着整段不记）。
* 专项只留带面包屑的一行最终结果（{@link MagicBoxLog}）：领贴纸/贴纸升级
* 逐张一计数一行（计数键带本轮序号，贴纸标识不进日志），积木合成整段
* 一计数一行、状态机每步只进运行，失败材料（阶段/接口/错误码/原始返回）
* 暂存到整段定论时交诊断；过程只进运行，原始返回只进诊断/样本。
* 假成功只改日志口径：领贴纸/升级/每日产币回包非空不等于服务端确认，
* 只认顶层 success/isSuccess 为真才报完成并计收益，未确认记待处理、
* 不计收益，逻辑分支与当日标记照原样不动（每日产币标记 XR 只查不写，
* 照原样）。各接口确认字段形态未实证，success/isSuccess 之外的确认形态
* 暂记待处理，待实包复核。积木动作接口缺 success 字段按 XR 原样视为
* 成功（逻辑未动），整段完成以刷新主页后无待处理状态为准；章节奖励
* 回包带明确金额才计收益，金额缺失不猜。预期状态（没有可领/可升级、
* 今日已处理）记跳过不进异常；服务端业务拒绝文案未实证，失败暂全按
* 非预期交诊断。请求层异常照旧吞成 null（取消异常也被吞，属原逻辑
* 未动），堆栈走 Log.err，上层按无响应/异常出最终行。
*/
public class StickerWorld {

private JSONObject home;

/** 积木合成整段定论前暂存的失败材料：定论行与诊断同出一处，不双行。 */
private static class Fail {
String stage;
String api;
String code;
String message;
String raw;
String params;
}

private Fail lastFail;
private String stopDetail = "";

/** 异常的人话说明，直接写进最终行；完整堆栈照旧走 Log.err。 */
private static String describe(Throwable t) {
String msg = t.getMessage();
String text = t.getClass().getSimpleName()
+ (msg == null || msg.trim().isEmpty()? "": "：" + msg.trim());
return text.length() > 140? text.substring(0, 140) + "…": text;
}

private static String displayName(String name) {
return name == null || name.isEmpty()? "未命名贴纸": name;
}

private void recordFail(String stage, String api, String code, String message,
String raw, String params, String detail) {
Fail fail = new Fail();
fail.stage = stage;
fail.api = api;
fail.code = code;
fail.message = message;
fail.raw = raw;
fail.params = params;
lastFail = fail;
stopDetail = detail;
}

/** 整段定论行已出后交诊断材料（原始返回只经这里进异常），交完即清防重复。 */
private void diagnoseLastFail(String decision) {
if (lastFail == null) {
return;
}
MagicBoxLog.diagnose(lastFail.stage, lastFail.api, lastFail.code,
lastFail.message, lastFail.raw, decision, false, lastFail.params, "", "");
lastFail = null;
}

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

private static JSONArray arr(JSONObject obj, String key) {
JSONArray a = obj == null? null: obj.optJSONArray(key);
return a == null? new JSONArray(): a;
}

private static String nameOf(JSONObject block) {
String name = block.optString("blockName", "");
// 名称缺失不拿配置标识顶替进日志
return name.isEmpty()? "未命名贴纸": name;
}

/** XR q()：success 为 false 记失败并返回 null，否则返回整包。失败只进运行，材料暂存待整段定论交诊断。 */
private JSONObject q(String api, String body, String label) {
try {
JSONObject jo = parse(requestString(api, body));
if (jo!= null &&!jo.has("success") || jo!= null && jo.optBoolean("success", true)) {
return jo;
}
if (jo!= null) {
MagicBoxLog.success(jo);
}
String msg = MagicBoxLog.messageOf(jo);
recordFail("积木合成 · " + label, api,
jo == null? "EMPTY_RESPONSE": MagicBoxLog.codeOf(jo), msg,
jo == null? "": jo.toString(),
"动作=" + label + "；标识参数不记录",
label + "失败（" + msg + "）");
MagicBoxLog.runtime(label + "失败：" + msg);
return null;
} catch (Throwable t) {
Log.err("StickerWorld", label + " err:", t);
recordFail("积木合成 · " + label, api, "EXCEPTION", describe(t), "",
"动作=" + label + "；标识参数不记录",
label + "异常（" + describe(t) + "）");
return null;
}
}

/** XR u()：刷新积木主页，失败记运行并暂存诊断材料，返回 null。label 带时点，如「收集待收后」。 */
private JSONObject refreshHome(String label) {
JSONObject jo = null;
JSONObject data = null;
Throwable error = null;
try {
jo = parse(requestString("alipay.memberasset.block.queryBlockHome", ""));
data = jo == null? null: jo.optJSONObject("data");
} catch (Throwable t) {
error = t;
Log.err("StickerWorld", "query home err:", t);
}
if (data == null) {
String detail = label + "刷新主页失败，停止本轮以避免重复操作";
if (error!= null) {
recordFail("积木合成 · 刷新主页", "alipay.memberasset.block.queryBlockHome",
"EXCEPTION", describe(error), "", "阶段=" + label,
detail + "（" + describe(error) + "）");
} else {
if (jo!= null && jo.has("success") &&!jo.optBoolean("success", true)) {
MagicBoxLog.success(jo);
}
String msg = jo == null? MagicBoxLog.messageOf(null)
: "主页回包没 data（" + MagicBoxLog.messageOf(jo) + "）";
recordFail("积木合成 · 刷新主页", "alipay.memberasset.block.queryBlockHome",
jo == null? "EMPTY_RESPONSE": MagicBoxLog.codeOf(jo), msg,
jo == null? "": jo.toString(), "阶段=" + label,
detail + "（" + msg + "）");
}
MagicBoxLog.runtime(detail);
}
return data;
}

private static boolean isNormal(JSONObject block) {
return block!= null && "NORMAL".equals(block.optString("blockType", ""))
&&!block.optString("blockConfigId", "").isEmpty()
&&!block.optString("blockRecordId", "").isEmpty();
}

private static int level(JSONObject block) {
int lv = block == null? 0: block.optInt("level", 0);
return lv == 0? 1: lv;
}

private static String groupKey(JSONObject block) {
return block.optString("blockConfigId", "") + "_" + level(block);
}

private static final Comparator<JSONObject> BY_LEVEL_THEN_ID = (a, b) -> {
int d = level(a) - level(b);
if (d!= 0) {
return d;
}
return a.optString("blockRecordId", "").compareTo(b.optString("blockRecordId", ""));
};

/** XR A()：找第一组可合成对（同款同级、3 级以下、普通块）。 */
private JSONObject[] findMergePair(List<JSONObject> blocks) {
Map<String, List<JSONObject>> groups = new TreeMap<>();
for (JSONObject block: blocks) {
if (!isNormal(block) || level(block) >= 3) {
continue;
}
groups.computeIfAbsent(groupKey(block), k -> new ArrayList<>()).add(block);
}
for (List<JSONObject> group: groups.values()) {
if (group.size() >= 2) {
group.sort(BY_LEVEL_THEN_ID);
return new JSONObject[]{group.get(0), group.get(1)};
}
}
return null;
}

private static List<JSONObject> toList(JSONArray array) {
List<JSONObject> list = new ArrayList<>();
for (int i = 0; i < array.length(); i++) {
JSONObject o = array.optJSONObject(i);
if (o!= null) {
list.add(o);
}
}
return list;
}

/** XR B()：仓库里有可合成对的一块时返回那块。 */
private JSONObject storageMergeCandidate(JSONObject home) {
List<JSONObject> storage = toList(arr(home, "storageBlocks"));
if (storage.isEmpty()) {
return null;
}
List<JSONObject> all = toList(arr(home, "placedBlocks"));
all.addAll(storage);
JSONObject[] pair = findMergePair(all);
if (pair == null) {
return null;
}
Set<String> storageIds = new HashSet<>();
for (JSONObject block: storage) {
storageIds.add(block.optString("blockRecordId", ""));
}
if (storageIds.contains(pair[0].optString("blockRecordId", ""))) {
return pair[0];
}
if (storageIds.contains(pair[1].optString("blockRecordId", ""))) {
return pair[1];
}
return null;
}

/** XR F()：挑一块可回收的普通贴纸（优先同款同级有重复的）。 */
private JSONObject reclaimCandidate(JSONObject home) {
List<JSONObject> placed = new ArrayList<>();
for (JSONObject block: toList(arr(home, "placedBlocks"))) {
if (isNormal(block)) {
placed.add(block);
}
}
if (placed.isEmpty()) {
return null;
}
Map<String, Integer> counts = new HashMap<>();
for (JSONObject block: placed) {
counts.merge(groupKey(block), 1, Integer::sum);
}
List<JSONObject> dup = new ArrayList<>();
for (JSONObject block: placed) {
if (counts.getOrDefault(groupKey(block), 0) > 1) {
dup.add(block);
}
}
List<JSONObject> candidates = dup.isEmpty()? placed: dup;
candidates.sort(BY_LEVEL_THEN_ID);
return candidates.get(0);
}

/** XR G()：回收章节任务是否未完成。 */
private boolean reclaimTaskPending(JSONObject home) {
for (JSONObject item: toList(arr(home, "chapterTasks"))) {
JSONObject task = item.optJSONObject("task");
String targetType = task == null? "": task.optString("targetType", "");
if ("RECLAIM_BLOCK".equals(targetType)
&&!"REWARDED".equals(item.optString("status", ""))) {
JSONObject t = task == null? new JSONObject(): task;
return t.optInt("targetValue", 0) > t.optInt("currentValue", 0);
}
}
return false;
}

private static class ChapterCheck {
boolean queryFailed;
JSONObject chapterTask;
}

/** XR H()：查章节任务进度，返回第一个已完成待领奖的章节。 */
private ChapterCheck checkChapter(JSONObject home) {
ChapterCheck check = new ChapterCheck();
JSONObject canvas = home == null? null: home.optJSONObject("canvas");
String seasonId = canvas == null? "": canvas.optString("seasonId", "");
JSONArray tasks = arr(home, "chapterTasks");
if (!seasonId.isEmpty()) {
try {
JSONObject jo = parse(requestString(
"alipay.memberasset.block.queryTaskProgress",
"\"seasonId\": \"" + seasonId + "\""));
if (jo!= null && jo.optBoolean("success", true)) {
JSONObject data = jo.optJSONObject("data");
tasks = data == null? new JSONArray(): arr(data, "chapterTasks");
} else {
if (jo!= null) {
MagicBoxLog.success(jo);
}
String msg = MagicBoxLog.messageOf(jo);
recordFail("积木合成 · 查章节任务进度",
"alipay.memberasset.block.queryTaskProgress",
jo == null? "EMPTY_RESPONSE": MagicBoxLog.codeOf(jo), msg,
jo == null? "": jo.toString(), "赛季标识不记录",
"查章节任务进度失败（" + msg + "）");
MagicBoxLog.runtime("查章节任务进度失败：" + msg);
tasks = null;
}
} catch (Throwable t) {
Log.err("StickerWorld", "query task progress err:", t);
recordFail("积木合成 · 查章节任务进度",
"alipay.memberasset.block.queryTaskProgress",
"EXCEPTION", describe(t), "", "赛季标识不记录",
"查章节任务进度异常（" + describe(t) + "）");
tasks = null;
}
if (tasks == null) {
check.queryFailed = true;
return check;
}
}
for (JSONObject item: toList(tasks)) {
if (item.optString("chapterId", "").isEmpty()
|| "REWARDED".equals(item.optString("status", ""))) {
continue;
}
JSONObject task = item.optJSONObject("task");
if (task == null) {
task = new JSONObject();
}
boolean completed = item.optBoolean("completed", false)
|| "COMPLETED".equals(item.optString("status", ""))
|| "COMPLETED".equals(task.optString("status", ""))
|| (task.optInt("targetValue", 0) > 0
&& task.optInt("currentValue", 0) >= task.optInt("targetValue", 0));
if (completed) {
check.chapterTask = item;
return check;
}
}
return check;
}

private static class Step {
JSONObject home;
boolean changed;
boolean noSpace;
boolean stop;

Step(JSONObject home, boolean changed, boolean noSpace, boolean stop) {
this.home = home;
this.changed = changed;
this.noSpace = noSpace;
this.stop = stop;
}
}

/** XR I()：把一块贴纸放上画布空位。 */
private Step placeBlock(JSONObject home, JSONObject block, String label) {
JSONObject canvas = home.optJSONObject("canvas");
int canvasWidth = canvas == null? 0: canvas.optInt("canvasWidth", 0);
int canvasLength = canvas == null? 0: canvas.optInt("canvasLength", 0);
int width = block.optInt("width", 0) == 0? 1: block.optInt("width", 0);
int length = block.optInt("length", 0) == 0? 1: block.optInt("length", 0);
int[] pos = null;
if (canvasWidth > 0 && canvasLength > 0 && width <= canvasWidth && length <= canvasLength) {
Set<String> occupied = new HashSet<>();
for (JSONObject placed: toList(arr(home, "placedBlocks"))) {
int w = placed.optInt("width", 0) == 0? 1: placed.optInt("width", 0);
int l = placed.optInt("length", 0) == 0? 1: placed.optInt("length", 0);
int px = placed.optInt("posX", 0);
int py = placed.optInt("posY", 0);
for (int x = px; x < px + w; x++) {
for (int y = py; y < py + l; y++) {
occupied.add(x + "_" + y);
}
}
}
outer:
for (int y = 0; y <= canvasLength - length; y++) {
for (int x = 0; x <= canvasWidth - width; x++) {
boolean free = true;
for (int dx = 0; dx < width && free; dx++) {
for (int dy = 0; dy < length; dy++) {
if (occupied.contains((x + dx) + "_" + (y + dy))) {
free = false;
break;
}
}
}
if (free) {
pos = new int[]{x, y};
break outer;
}
}
}
}
if (pos == null) {
return new Step(home, false, true, false);
}
JSONObject result = q("alipay.memberasset.block.collectBlock",
"\"blockRecordId\": \"" + block.optString("blockRecordId", "")
+ "\",\"posX\": " + pos[0] + ",\"posY\": " + pos[1],
"收集" + label + "[" + nameOf(block) + "]");
if (result == null) {
return new Step(home, false, false, true);
}
MagicBoxLog.runtime("放置" + label + "贴纸[" + nameOf(block) + "](" + pos[0] + "," + pos[1] + ")");
JSONObject newHome = refreshHome("收集" + label + "后");
return new Step(newHome == null? home: newHome, newHome!= null, false, newHome == null);
}

/** XR J()：回收一块贴纸到仓库。 */
private Step reclaimBlock(JSONObject home, JSONObject block, String label) {
JSONObject result = q("alipay.memberasset.block.reclaimBlock",
"\"blockRecordId\": \"" + block.optString("blockRecordId", "") + "\"",
"回收[" + nameOf(block) + "]");
if (result == null) {
return new Step(home, false, false, true);
}
MagicBoxLog.runtime(label + "回收贴纸[" + nameOf(block) + "]到仓库");
JSONObject newHome = refreshHome("回收贴纸后");
return new Step(newHome == null? home: newHome, newHome!= null, false, newHome == null);
}

/** XR K()：积木世界单步状态机。 */
private Step step() {
ChapterCheck check = checkChapter(home);
if (check.queryFailed) {
return new Step(home, false, false, true);
}
if (check.chapterTask!= null) {
JSONObject chapter = check.chapterTask;
String chapterName = chapter.optString("chapterName", "");
if (chapterName.isEmpty()) {
chapterName = "未命名章节";
}
JSONObject result = q("alipay.memberasset.block.advanceChapter",
"\"chapterId\": \"" + chapter.optString("chapterId", "") + "\"",
"领取章节奖励[" + chapterName + "]");
if (result == null) {
return new Step(home, false, false, true);
}
List<String> rewards = new ArrayList<>();
for (JSONObject reward: toList(arr(result, "rewards"))) {
String type = reward.optString("rewardType", "");
if (type.isEmpty()) {
// 奖励标识不进日志/收益名，类型缺失统一记章节奖励
type = "章节奖励";
}
int amount = reward.optInt("rewardAmount", 0) == 0? 1: reward.optInt("rewardAmount", 0);
rewards.add(type + "x" + amount);
// 章节奖励回包带明确金额才计收益，金额缺失时上面展示的 x1 不进收益
if (reward.optInt("rewardAmount", 0) > 0) {
Log.addReward(type,
reward.optInt("rewardAmount", 0));
}
}
MagicBoxLog.runtime("领取章节奖励[" + chapterName + "]"
+ (rewards.isEmpty()? "": "[" + String.join(",", rewards) + "]"));
JSONObject newHome = refreshHome("领取章节奖励后");
return new Step(newHome == null? home: newHome, newHome!= null, false, newHome == null);
}
JSONObject[] pair = findMergePair(toList(arr(home, "placedBlocks")));
if (pair!= null) {
if (level(pair[0]) >= 3 || level(pair[1]) >= 3) {
return new Step(home, false, false, false);
}
JSONObject result = q("alipay.memberasset.block.mergeBlock",
"\"mainBlockId\": \"" + pair[0].optString("blockRecordId", "")
+ "\",\"mergedBlockIds\":[\"" + pair[1].optString("blockRecordId", "")
+ "\"],\"posX\": " + pair[1].optInt("posX", 0)
+ ",\"posY\": " + pair[1].optInt("posY", 0),
"合成[" + nameOf(pair[0]) + "]");
if (result == null) {
return new Step(home, false, false, true);
}
int newLevel = result.optInt("newLevel", 0) == 0
? level(pair[0]) + 1: result.optInt("newLevel", 0);
MagicBoxLog.runtime("合成贴纸[" + nameOf(pair[0]) + "]lv." + newLevel);
JSONObject newHome = refreshHome("合成贴纸后");
return new Step(newHome == null? home: newHome, newHome!= null, false, newHome == null);
}
JSONObject pending = null;
for (JSONObject block: toList(arr(home, "pendingBlocks"))) {
if (!block.optString("blockRecordId", "").isEmpty()) {
pending = block;
break;
}
}
if (pending!= null) {
Step placed = placeBlock(home, pending, "待收");
if (!placed.noSpace || placed.stop) {
return placed;
}
JSONObject candidate = reclaimCandidate(home);
if (candidate!= null) {
return reclaimBlock(home, candidate, "为放置待收贴纸腾位，");
}
stopDetail = "画布无空位且无可回收普通贴纸，待收贴纸暂不放置";
MagicBoxLog.runtime(stopDetail);
return new Step(home, false, false, true);
}
JSONObject storageCandidate = storageMergeCandidate(home);
if (storageCandidate!= null) {
Step placed = placeBlock(home, storageCandidate, "仓库");
if (!placed.noSpace || placed.stop) {
return placed;
}
JSONObject candidate = reclaimCandidate(home);
if (candidate!= null) {
return reclaimBlock(home, candidate, "为合成仓库贴纸腾位，");
}
stopDetail = "画布无空位且无可回收普通贴纸，仓库待合成贴纸暂不放置";
MagicBoxLog.runtime(stopDetail);
return new Step(home, false, false, true);
}
if (!reclaimTaskPending(home)) {
return new Step(home, false, false, false);
}
JSONObject candidate = reclaimCandidate(home);
if (candidate!= null) {
return reclaimBlock(home, candidate, "完成回收任务，");
}
stopDetail = "回收任务未完成，但没有可回收普通贴纸";
MagicBoxLog.runtime(stopDetail);
return new Step(home, false, false, true);
}

private static String[] monthYear() {
java.util.Calendar cal = java.util.Calendar.getInstance();
return new String[]{String.format("%02d", cal.get(java.util.Calendar.MONTH) + 1),
String.valueOf(cal.get(java.util.Calendar.YEAR))};
}

private void receiveStickers() {
String[] my = monthYear();
String queryParams = "年月=" + my[1] + "-" + my[0];
JSONObject jo = parse(requestString(
"alipay.memberasset.sticker.queryStickerCanReceive",
"\"month\": \"" + my[0] + "\",\"year\": \"" + my[1] + "\""));
if (jo == null) {
MagicBoxLog.failRaw("领贴纸查询", "领贴纸查询", "领贴纸 · 查可领贴纸",
"alipay.memberasset.sticker.queryStickerCanReceive",
"EMPTY_RESPONSE", "查可领贴纸无响应（网络或服务端未返回）", "",
"本轮跳过领贴纸，下轮再查", false, queryParams);
return;
}
// 查询明确失败也不改原流程（照旧读列表），只影响最后无可领时的定论口径
boolean queryRejected = jo.has("success") &&!jo.optBoolean("success", true);
if (queryRejected) {
MagicBoxLog.success(jo);
}
int reported = 0;
JSONArray pages = arr(jo, "canReceivePageList");
for (JSONObject page: toList(pages)) {
List<String> ids = new ArrayList<>();
List<String> cfgIds = new ArrayList<>();
List<String> names = new ArrayList<>();
for (JSONObject sticker: toList(arr(page, "stickerCanReceiveList"))) {
String id = sticker.optString("id", "");
String cfgId = sticker.optString("stickerConfigId", "");
if (!id.isEmpty() &&!cfgId.isEmpty()) {
names.add(sticker.optString("name", ""));
ids.add(id);
cfgIds.add(cfgId);
}
}
if (ids.isEmpty()) {
continue;
}
// 逐张一计数一行，计数键带本轮序号防同名互覆，贴纸标识不进日志
int firstSeq = reported + 1;
reported += ids.size();
JSONObject result = parse(requestString(
"alipay.memberasset.sticker.receiveSticker",
"\"month\": \"" + page.optString("month", "")
+ "\",\"year\": \"" + page.optString("year", "")
+ "\",\"stickerCfgIds\":" + new JSONArray(cfgIds)
+ ",\"stickerIds\":" + new JSONArray(ids)));
String pageParams = "年月=" + page.optString("year", "") + "-"
+ page.optString("month", "") + "；贴纸=" + ids.size()
+ "张；标识参数不记录";
if (result == null) {
for (int i = 0; i < ids.size(); i++) {
MagicBoxLog.task("领贴纸::" + (firstSeq + i), "领贴纸",
Log.Bucket.FAILED, "[" + displayName(names.get(i))
+ "]领取无响应，服务端未确认");
}
MagicBoxLog.diagnose("领贴纸 · 领取贴纸",
"alipay.memberasset.sticker.receiveSticker",
"EMPTY_RESPONSE", "领取贴纸无响应（网络或服务端未返回）", "",
"本轮不再重试，下轮再查可领列表", false, pageParams, "", "");
} else if (MagicBoxLog.success(result)) {
for (int i = 0; i < ids.size(); i++) {
MagicBoxLog.task("领贴纸::" + (firstSeq + i), "领贴纸",
Log.Bucket.SUCCESS, "获得[" + displayName(names.get(i)) + "]");
Log.addReward(names.get(i).isEmpty()? "贴纸": names.get(i), 1);
}
} else {
for (int i = 0; i < ids.size(); i++) {
MagicBoxLog.task("领贴纸::" + (firstSeq + i), "领贴纸",
Log.Bucket.PENDING, "[" + displayName(names.get(i))
+ "]领取有响应但服务端未确认成功（"
+ MagicBoxLog.messageOf(result) + "），不算完成");
}
MagicBoxLog.sample("领贴纸未确认", result.toString());
}
}
if (reported == 0) {
if (queryRejected) {
MagicBoxLog.fail("领贴纸查询", "领贴纸查询", "领贴纸 · 查可领贴纸",
"alipay.memberasset.sticker.queryStickerCanReceive", jo,
"本轮跳过领贴纸，下轮再查", false, queryParams);
} else {
MagicBoxLog.task("领贴纸", Log.Bucket.SKIPPED, "没有可领的贴纸");
}
}
}

private void blockWorld() {
// 已处理标记：贴纸随 unit 跑（✓），强制选中时绕过、照查服务端状态
if (Status.hasFlagToday("stickerBlockWorld")
        && !ExecContext.forceBypassesDone("stickerWorldPlay")) {
MagicBoxLog.task("积木合成", Log.Bucket.SKIPPED,
"今日已处理（当日标记已存在），不再跑状态机");
return;
}
home = refreshHome("积木合成开始时");
if (home == null) {
MagicBoxLog.task("积木合成", Log.Bucket.FAILED,
stopDetail + "；不写入完成标记，下轮再试");
diagnoseLastFail("本轮停止积木合成，不写入完成标记，下轮再试");
return;
}
int changes = 0;
boolean stopped = false;
while (changes < 100) {
Step result = step();
if (result.home!= null) {
home = result.home;
}
if (result.stop) {
stopped = true;
break;
}
if (!result.changed) {
break;
}
changes++;
}
if (stopped) {
MagicBoxLog.task("积木合成",
changes > 0? Log.Bucket.PENDING: Log.Bucket.FAILED,
(changes > 0? "已完成" + changes + "个状态变更后停止：": "")
+ stopDetail + "；不写入完成标记，下轮再试");
diagnoseLastFail("本轮停止积木合成，不写入完成标记，下轮再试");
return;
}
if (changes >= 100) {
MagicBoxLog.task("积木合成", Log.Bucket.PENDING,
"达到100次动作保护上限，停止本轮；不写入完成标记，下轮再试");
return;
}
JSONObject finalHome = refreshHome("积木合成收尾时");
if (finalHome == null) {
MagicBoxLog.task("积木合成", Log.Bucket.FAILED,
(changes > 0? "已完成" + changes + "个状态变更，但": "")
+ stopDetail + "；不写入完成标记，下轮再试");
diagnoseLastFail("本轮停止积木合成，不写入完成标记，下轮再试");
return;
}
ChapterCheck check = checkChapter(finalHome);
boolean pending = check.queryFailed || check.chapterTask!= null
|| findMergePair(toList(arr(finalHome, "placedBlocks")))!= null
|| arr(finalHome, "pendingBlocks").length() > 0
|| storageMergeCandidate(finalHome)!= null
|| (reclaimTaskPending(finalHome) && reclaimCandidate(finalHome)!= null);
if (pending) {
MagicBoxLog.task("积木合成", Log.Bucket.PENDING,
(changes > 0? "已完成" + changes + "个状态变更，但": "")
+ (check.queryFailed? stopDetail: "仍有待处理状态")
+ "，本轮不写入完成标记，下轮再试");
diagnoseLastFail("本轮不写入完成标记，下轮再试");
return;
}
Status.flagToday("stickerBlockWorld");
if (changes > 0) {
MagicBoxLog.task("积木合成", Log.Bucket.SUCCESS,
"本轮完成" + changes + "个状态变更，已写入当日完成标记");
} else {
MagicBoxLog.task("积木合成", Log.Bucket.SKIPPED,
"无待处理状态，已写入当日完成标记");
}
}

private void upgradeStickers() {
String[] my = monthYear();
String monthYearBody = "\"month\": \"" + my[0] + "\",\"year\": \"" + my[1] + "\"";
String queryParams = "年月=" + my[1] + "-" + my[0]
+ "；scene=billIncomingExpenditurePage";
JSONObject jo = parse(requestString(
"alipay.memberasset.sticker.queryHomePage",
monthYearBody + ",\"scene\": \"billIncomingExpenditurePage\""));
JSONObject common = jo == null? null: jo.optJSONObject("commonStickerRes");
if (common == null) {
if (jo!= null && jo.has("success") &&!jo.optBoolean("success", true)) {
MagicBoxLog.success(jo);
}
MagicBoxLog.failRaw("贴纸升级查询", "贴纸升级查询", "贴纸升级 · 查贴纸主页",
"alipay.memberasset.sticker.queryHomePage",
jo == null? "EMPTY_RESPONSE": MagicBoxLog.codeOf(jo),
jo == null? "查贴纸主页无响应（网络或服务端未返回）"
: "贴纸主页回包没 commonStickerRes（" + MagicBoxLog.messageOf(jo) + "）",
jo == null? "": jo.toString(),
"本轮跳过贴纸升级，下轮再查", false, queryParams);
return;
}
int reported = 0;
JSONArray details = arr(common, "stickerDetailList");
for (JSONObject sticker: toList(details)) {
JSONObject upgradable = sticker.optJSONObject("upgradableLevel");
if (upgradable == null) {
continue;
}
reported++;
JSONObject current = sticker.optJSONObject("currentLevel");
String name = sticker.optString("name", "");
String levelName = upgradable.optString("levelName", "");
// 逐张一计数一行，计数键带本轮序号，贴纸标识与等级代码不进日志
String key = "升级::" + reported;
String params = "年月=" + my[1] + "-" + my[0] + "；贴纸=["
+ displayName(name) + "]；目标等级=" + levelName
+ "；标识与等级代码不记录";
JSONObject result = parse(requestString(
"alipay.memberasset.sticker.upgradeSticker",
"\"stickerConfigId\": \"" + sticker.optString("stickerConfigId", "")
+ "\"," + monthYearBody
+ ",\"currentLevelCode\": \""
+ (current == null? "": current.optString("levelCode", ""))
+ "\",\"upgradableLevelCode\": \""
+ upgradable.optString("levelCode", "") + "\""));
if (result == null) {
MagicBoxLog.failRaw(key, "贴纸升级", "贴纸升级 · 升级贴纸",
"alipay.memberasset.sticker.upgradeSticker",
"EMPTY_RESPONSE", "[" + displayName(name)
+ "]升级无响应，服务端未确认", "",
"本轮不再重试，下轮再查", false, params);
} else if (MagicBoxLog.success(result)) {
MagicBoxLog.task(key, "贴纸升级", Log.Bucket.SUCCESS,
"[" + displayName(name) + "]" + levelName);
} else {
MagicBoxLog.task(key, "贴纸升级", Log.Bucket.PENDING,
"[" + displayName(name) + "]升级有响应但服务端未确认成功（"
+ MagicBoxLog.messageOf(result) + "），不算完成");
MagicBoxLog.sample("贴纸升级未确认", result.toString());
}
}
if (reported == 0) {
MagicBoxLog.task("贴纸升级", Log.Bucket.SKIPPED, "没有可升级的贴纸");
}
}

private void collectDailyCoin() {
if (Status.hasFlagToday("collectDailyProductCoin")
        && !ExecContext.forceBypassesDone("stickerWorldPlay")) {
MagicBoxLog.task("每日产币", Log.Bucket.SKIPPED,
"今日已处理（当日标记已存在），不再领取");
return;
}
JSONObject jo = parse(ApplicationHook.requestString(
"alipay.memberasset.block.collectDailyProductCoin", "[null]"));
if (jo == null) {
MagicBoxLog.failRaw("每日产币", "每日产币", "每日产币 · 领取产币",
"alipay.memberasset.block.collectDailyProductCoin",
"EMPTY_RESPONSE", "领取产币无响应，服务端未确认", "",
"本轮结束，下轮再试", false, "无参数");
} else if (MagicBoxLog.success(jo)) {
String gained = jo.optString("gainedCoinAmt", "");
String balance = jo.optString("coinBalance", "");
MagicBoxLog.task("每日产币", Log.Bucket.SUCCESS,
"领取成功" + (gained.isEmpty()? "": "+" + gained)
+ (balance.isEmpty()? "": "，当前余额" + balance));
try {
Log.addReward("贴纸币", Long.parseLong(gained.trim()));
} catch (Throwable ignored) { /* 金额不是整数就不进收益，不猜 */ }
} else {
MagicBoxLog.task("每日产币", Log.Bucket.PENDING,
"领取有响应但服务端未确认成功（" + MagicBoxLog.messageOf(jo)
+ "），不算完成、不计收益");
MagicBoxLog.sample("每日产币未确认", jo.toString());
}
}

public void run() {
// 开始/完成行由框架出（入口层 + 配置项层），四段各出自己的最终行
try {
receiveStickers();
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("领贴纸", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("StickerWorld", "receiveStickers err:", t);
MagicBox.reportCatch("领贴纸", t);
}
try {
blockWorld();
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("积木合成", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("StickerWorld", "blockWorld err:", t);
MagicBox.reportCatch("积木合成", t);
}
try {
upgradeStickers();
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("贴纸升级", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("StickerWorld", "upgradeStickers err:", t);
MagicBox.reportCatch("贴纸升级", t);
}
try {
collectDailyCoin();
} catch (Throwable t) {
if (!(t instanceof TaskCancelledException)) {
MagicBoxLog.task("每日产币", Log.Bucket.FAILED,
"执行异常（" + describe(t) + "），本轮结果未确认");
}
Log.err("StickerWorld", "collectDailyCoin err:", t);
MagicBox.reportCatch("每日产币", t);
}
}
}
