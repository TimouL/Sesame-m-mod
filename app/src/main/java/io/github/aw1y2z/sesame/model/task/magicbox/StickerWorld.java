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

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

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
* <p>适配：日志走 Log.magicBox；XR requestString/requestStringAll 宿主把裸
* JSON 片段包成 [{...}] 再发，mod 不包，这里补上；requestStringNew 那处体
* 已是 [null] 数组形态，直接发不包；TaskRecord 当日标记对应
* Status.hasFlagToday/flagToday。
*/
public class StickerWorld {

private JSONObject home;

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
return name.isEmpty()? block.optString("blockConfigId", ""): name;
}

/** XR q()：success 为 false 记失败并返回 null，否则返回整包。 */
private JSONObject q(String api, String body, String label) {
try {
JSONObject jo = parse(requestString(api, body));
if (jo!= null &&!jo.has("success") || jo!= null && jo.optBoolean("success", true)) {
return jo;
}
String msg = jo == null? "": jo.optString("message", "");
if (msg.isEmpty() && jo!= null) {
msg = jo.optString("resultMsg", "");
}
Log.magicBox("贴纸世界" + label + "失败[" + msg + "]");
return null;
} catch (Throwable t) {
Log.err("StickerWorld", label + " err:", t);
return null;
}
}

/** XR u()：刷新积木主页，失败记日志返回 null。 */
private JSONObject refreshHome(String label) {
JSONObject data = null;
try {
JSONObject jo = parse(requestString("alipay.memberasset.block.queryBlockHome", ""));
data = jo == null? null: jo.optJSONObject("data");
} catch (Throwable t) {
Log.err("StickerWorld", "query home err:", t);
}
if (data == null) {
Log.magicBox("贴纸世界" + label + "后刷新主页失败，停止本轮以避免重复操作");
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
tasks = null;
}
} catch (Throwable t) {
Log.err("StickerWorld", "query task progress err:", t);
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
Log.magicBox("贴纸世界放置" + label + "贴纸[" + nameOf(block) + "](" + pos[0] + "," + pos[1] + ")");
JSONObject newHome = refreshHome("收集" + label);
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
Log.magicBox("贴纸世界" + label + "回收贴纸[" + nameOf(block) + "]到仓库");
JSONObject newHome = refreshHome("回收贴纸");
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
chapterName = chapter.optString("chapterId", "");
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
type = reward.optString("rewardId", "");
}
if (type.isEmpty()) {
type = "reward";
}
int amount = reward.optInt("rewardAmount", 0) == 0? 1: reward.optInt("rewardAmount", 0);
rewards.add(type + "x" + amount);
}
Log.magicBox("贴纸世界领取章节奖励[" + chapterName + "]"
+ (rewards.isEmpty()? "": "[" + String.join(",", rewards) + "]"));
JSONObject newHome = refreshHome("领取章节奖励");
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
Log.magicBox("贴纸世界合成贴纸[" + nameOf(pair[0]) + "]lv." + newLevel);
JSONObject newHome = refreshHome("合成贴纸");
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
Log.magicBox("贴纸世界画布无空位且无可回收普通贴纸，待收贴纸暂不放置");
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
Log.magicBox("贴纸世界画布无空位且无可回收普通贴纸，仓库待合成贴纸暂不放置");
return new Step(home, false, false, true);
}
if (!reclaimTaskPending(home)) {
return new Step(home, false, false, false);
}
JSONObject candidate = reclaimCandidate(home);
if (candidate!= null) {
return reclaimBlock(home, candidate, "完成回收任务，");
}
Log.magicBox("贴纸世界回收任务未完成，但没有可回收普通贴纸");
return new Step(home, false, false, true);
}

private static String[] monthYear() {
java.util.Calendar cal = java.util.Calendar.getInstance();
return new String[]{String.format("%02d", cal.get(java.util.Calendar.MONTH) + 1),
String.valueOf(cal.get(java.util.Calendar.YEAR))};
}

private void receiveStickers() {
String[] my = monthYear();
JSONObject jo = parse(requestString(
"alipay.memberasset.sticker.queryStickerCanReceive",
"\"month\": \"" + my[0] + "\",\"year\": \"" + my[1] + "\""));
if (jo == null) {
Log.reportTask("领贴纸查询", false);
return;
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
reported += ids.size();
JSONObject result = parse(requestString(
"alipay.memberasset.sticker.receiveSticker",
"\"month\": \"" + page.optString("month", "")
+ "\",\"year\": \"" + page.optString("year", "")
+ "\",\"stickerCfgIds\":" + new JSONArray(cfgIds)
+ ",\"stickerIds\":" + new JSONArray(ids)));
if (result!= null) {
Log.magicBox("贴纸世界领取成功[" + String.join(",", names) + "]");
for (String id: ids) {
Log.reportTask("领贴纸::" + id, true);
}
} else {
for (String id: ids) {
Log.reportTask("领贴纸::" + id, false);
}
}
}
if (reported == 0) {
Log.reportTask("领贴纸（没有可领的）", Log.Bucket.SKIPPED);
}
}

private void blockWorld() {
if (Status.hasFlagToday("stickerBlockWorld")) {
Log.reportTask("积木合成", Log.Bucket.SKIPPED);
return;
}
home = refreshHome("initialization");
if (home == null) {
Log.reportTask("积木合成", false);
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
Log.reportTask("积木合成", changes > 0 ? Log.Bucket.PENDING : Log.Bucket.FAILED);
return;
}
if (changes >= 100) {
Log.magicBox("贴纸世界达到100次动作保护上限，停止本轮");
Log.reportTask("积木合成", Log.Bucket.PENDING);
return;
}
JSONObject finalHome = refreshHome("finalization");
if (finalHome == null) {
Log.reportTask("积木合成", false);
return;
}
ChapterCheck check = checkChapter(finalHome);
boolean pending = check.queryFailed || check.chapterTask!= null
|| findMergePair(toList(arr(finalHome, "placedBlocks")))!= null
|| arr(finalHome, "pendingBlocks").length() > 0
|| storageMergeCandidate(finalHome)!= null
|| (reclaimTaskPending(finalHome) && reclaimCandidate(finalHome)!= null);
if (pending) {
Log.magicBox("贴纸世界仍有待处理状态，本轮不写入完成标记");
Log.reportTask("积木合成", Log.Bucket.PENDING);
return;
}
Status.flagToday("stickerBlockWorld");
Log.reportTask("积木合成", changes > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED);
if (changes > 0) {
Log.magicBox("贴纸世界本轮完成" + changes + "个状态变更");
}
}

private void upgradeStickers() {
String[] my = monthYear();
String monthYearBody = "\"month\": \"" + my[0] + "\",\"year\": \"" + my[1] + "\"";
JSONObject jo = parse(requestString(
"alipay.memberasset.sticker.queryHomePage",
monthYearBody + ",\"scene\": \"billIncomingExpenditurePage\""));
JSONObject common = jo == null? null: jo.optJSONObject("commonStickerRes");
if (common == null) {
Log.reportTask("贴纸升级查询", false);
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
JSONObject result = parse(requestString(
"alipay.memberasset.sticker.upgradeSticker",
"\"stickerConfigId\": \"" + sticker.optString("stickerConfigId", "")
+ "\"," + monthYearBody
+ ",\"currentLevelCode\": \""
+ (current == null? "": current.optString("levelCode", ""))
+ "\",\"upgradableLevelCode\": \""
+ upgradable.optString("levelCode", "") + "\""));
if (result!= null) {
Log.magicBox("贴纸世界升级成功[" + sticker.optString("name", "") + "]"
+ upgradable.optString("levelName", ""));
Log.reportTask("升级::" + sticker.optString("stickerConfigId", ""), true);
} else {
Log.reportTask("升级::" + sticker.optString("stickerConfigId", ""), false);
}
}
if (reported == 0) {
Log.reportTask("贴纸升级（没有可升级的）", Log.Bucket.SKIPPED);
}
}

private void collectDailyCoin() {
if (Status.hasFlagToday("collectDailyProductCoin")) {
Log.reportTask("每日产币", Log.Bucket.SKIPPED);
return;
}
JSONObject jo = parse(ApplicationHook.requestString(
"alipay.memberasset.block.collectDailyProductCoin", "[null]"));
if (jo!= null) {
Log.magicBox("贴纸世界领取成功+" + jo.optString("gainedCoinAmt", "")
+ ",当前余额" + jo.optString("coinBalance", ""));
Log.reportTask("每日产币", true);
try {
Log.addReward("贴纸币", Long.parseLong(jo.optString("gainedCoinAmt", "0").trim()));
} catch (Throwable ignored) { /* 金额不是整数就不进收益，不猜 */ }
} else {
Log.reportTask("每日产币", false);
}
}

public void run() {
try {
receiveStickers();
} catch (Throwable t) {
Log.err("StickerWorld", "receiveStickers err:", t);
MagicBox.reportCatch("领贴纸", t);
}
try {
blockWorld();
} catch (Throwable t) {
Log.err("StickerWorld", "blockWorld err:", t);
MagicBox.reportCatch("积木合成", t);
}
try {
upgradeStickers();
} catch (Throwable t) {
Log.err("StickerWorld", "upgradeStickers err:", t);
MagicBox.reportCatch("贴纸升级", t);
}
try {
collectDailyCoin();
} catch (Throwable t) {
Log.err("StickerWorld", "collectDailyCoin err:", t);
MagicBox.reportCatch("每日产币", t);
}
}
}
