package io.github.aw1y2z.sesame.model.normal.answerAI;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
* 本地题库（2026-12-15 AI答四级保障定稿）：独立 answer_bank.json，原子写、损坏自愈、5000 上限。
* 键 = 题目哈希 + 选项集指纹（不含场景）；来源可空只记录筛选，答题不限制来源。
* 答对登记正确、答错登记排除；本地「正确」答错立即改无正确答案并记排除；全排除清排除重学。
* 账号隔离（2026-12-15 补）：按 userId 分文件落账号目录，同一宿主切号不串题库；
* 界面进程 bindUser 绑定页面账号，宿主按当前登录账号解析，账号未知只读空库不落盘；
* 旧单文件首次按账号访问一次性迁移（改名留底）。root 到位后合并同步，没 root 用导入导出。
*/
public final class AnswerBank {

private static final int MAX_ENTRIES = 5000;
private static JSONObject cache;
private static long cacheMtime = -1L;
private static String cachePath;
/** 界面进程绑定的页面账号；宿主进程不绑定，走当前登录账号 */
private static volatile String boundUserId;

private AnswerBank() {
}

/** 界面进程进入题库维护时绑定页面账号；切页面账号时缓存随之失效 */
public static synchronized void bindUser(String userId) {
if (userId == null ? boundUserId != null : !userId.equals(boundUserId)) {
boundUserId = userId;
cache = null;
cacheMtime = -1L;
cachePath = null;
}
}

/** 当前应读写的账号；界面绑定优先，其次宿主当前登录账号；都拿不到返回 null（账号未知） */
private static String effectiveUserId() {
if (FileUtil.isValidUserId(boundUserId)) return boundUserId;
String current = null;
try {
current = UserIdMap.getCurrentUid();
} catch (Throwable ignored) {
}
return FileUtil.isValidUserId(current) ? current : null;
}

private static synchronized JSONObject load() {
String userId = effectiveUserId();
if (userId == null) {
// 账号未知：不读任何账号的题库，也不把旧账号缓存串出来
return new JSONObject();
}
try {
File f = FileUtil.getAnswerBankFile(userId);
if (!f.isFile()) {
FileUtil.migrateLegacyAccountFile(FileUtil.getLegacyAnswerBankFile(), f);
}
if (f.isFile()) {
long mtime = f.lastModified();
if (cache != null && mtime == cacheMtime && f.getAbsolutePath().equals(cachePath)) return cache;
cache = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
cacheMtime = mtime;
cachePath = f.getAbsolutePath();
return cache;
}
if (cache != null && f.getAbsolutePath().equals(cachePath)) return cache;
cache = new JSONObject();
cacheMtime = -1L;
cachePath = f.getAbsolutePath();
return cache;
} catch (Throwable t) {
Log.record("本地题库损坏，已自愈重建");
}
cache = new JSONObject();
cacheMtime = -1L;
cachePath = null;
return cache;
}

private static synchronized void save() {
String userId = effectiveUserId();
if (userId == null) {
Log.i("本地题库账号未知，未保存（防串号）");
return;
}
try {
JSONObject root = load();
while (root.length() > MAX_ENTRIES) {
root.remove(root.keys().next());
}
File f = FileUtil.getAnswerBankFile(userId);
File parent = f.getParentFile();
if (parent != null && !parent.isDirectory()) parent.mkdirs();
File tmp = new File(parent, "answer_bank.json.tmp");
Files.write(tmp.toPath(), root.toString().getBytes(StandardCharsets.UTF_8));
if (!tmp.renameTo(f)) {
Files.write(f.toPath(), root.toString().getBytes(StandardCharsets.UTF_8));
tmp.delete();
}
cacheMtime = f.lastModified();
cachePath = f.getAbsolutePath();
} catch (Throwable t) {
Log.record("本地题库保存失败，不影响答题");
}
}

/** 归一化只去空白标点，保留汉字数字：题干近似永不直答，只精确相等命中 */
static String normalize(String s) {
return s == null? "": s.replaceAll("[\\s\\p{Punct}，。？！、；：·…—「」『』（）《》]", "");
}

private static String hash(String s) {
try {
byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
StringBuilder sb = new StringBuilder();
for (byte b: d) sb.append(String.format("%02x", b));
return sb.toString();
} catch (Exception e) {
return String.valueOf(s.hashCode());
}
}

static String key(String question, List<String> options) {
List<String> sorted = new ArrayList<>();
for (String o: options) sorted.add(normalize(o));
Collections.sort(sorted);
return hash(normalize(question)) + ":" + hash(String.join("|", sorted));
}

private static boolean timeSensitive(String q) {
return q!= null && (q.contains("今年") || q.contains("今日") || q.contains("今天")
|| q.contains("本次") || q.contains("现在") || q.contains("目前"));
}

/** 本地正确答（须在当前选项内、未过期）；无则 null */
public static synchronized String lookup(String question, List<String> options) {
try {
JSONObject e = load().optJSONObject(key(question, options));
if (e == null) return null;
String correct = e.optString("correct", "");
if (correct.isEmpty() ||!options.contains(correct)) return null;
long expire = e.optLong("expireAt", 0);
if (expire > 0 && System.currentTimeMillis() > expire) return null;
return correct;
} catch (Throwable t) {
return null;
}
}

public static synchronized Set<String> excluded(String question, List<String> options) {
Set<String> out = new HashSet<>();
try {
JSONObject e = load().optJSONObject(key(question, options));
if (e!= null) {
JSONArray ja = e.optJSONArray("excluded");
if (ja!= null) for (int i = 0; i < ja.length(); i++) out.add(ja.optString(i));
}
} catch (Throwable ignored) {
}
out.retainAll(options);
if (out.size() >= options.size()) out.clear(); // 全排除=答案变了，清排除重学
return out;
}

/** 回传对错：correct 为 null 表示未知，不学习 */
public static synchronized void report(String question, List<String> options, String answer,
Boolean correct, String source) {
if (correct == null || answer == null || answer.isEmpty()) return;
try {
JSONObject root = load();
String k = key(question, options);
JSONObject e = root.optJSONObject(k);
if (e == null) {
e = new JSONObject();
e.put("question", question);
e.put("options", new JSONArray(options));
root.put(k, e);
}
if (source!= null) e.put("source", source);
e.put("updatedAt", System.currentTimeMillis());
if (timeSensitive(question)) {
e.put("expireAt", System.currentTimeMillis() + 7L * 24 * 3600 * 1000);
}
JSONArray ex = e.optJSONArray("excluded");
if (ex == null) ex = new JSONArray();
if (correct) {
e.put("correct", answer);
JSONArray kept = new JSONArray();
for (int i = 0; i < ex.length(); i++) {
if (!answer.equals(ex.optString(i))) kept.put(ex.optString(i));
}
e.put("excluded", kept);
e.put("hit", e.optInt("hit") + 1);
} else {
if (answer.equals(e.optString("correct", ""))) e.remove("correct");
boolean exists = false;
for (int i = 0; i < ex.length(); i++) if (answer.equals(ex.optString(i))) exists = true;
if (!exists) ex.put(answer);
e.put("excluded", ex);
e.put("wrong", e.optInt("wrong") + 1);
}
save();
} catch (Throwable t) {
Log.record("本地题库学习失败，不影响答题");
}
}

/** 服务端预览正确答案登记（最高可信） */
public static void savePreview(String question, List<String> options, String answer, String source) {
report(question, options, answer, true, source);
}

/** 导入 txt 逐行「题目|答案」：不覆盖本地已确认，与排除冲突丢弃；返回 [成功,失败] */
public static synchronized int[] importTxt(String text, String source) {
int ok = 0, fail = 0;
if (text == null) return new int[]{0, 0};
if (effectiveUserId() == null) {
// 账号未知不落盘，导入如实报失败，不假装成功
for (String line: text.split("\n")) if (!line.trim().isEmpty()) fail++;
return new int[]{0, fail};
}
for (String line: text.split("\n")) {
String t = line.trim();
if (t.isEmpty()) continue;
int idx = t.lastIndexOf('|');
if (idx <= 0 || idx == t.length() - 1) { fail++; continue;}
String q = t.substring(0, idx).trim();
String a = t.substring(idx + 1).trim();
try {
JSONObject root = load();
String k = hash(normalize(q)) + ":seed";
JSONObject e = root.optJSONObject(k);
if (e!= null &&!e.optString("correct", "").isEmpty()) { fail++; continue;}
e = new JSONObject();
e.put("question", q);
e.put("correct", a);
e.put("options", new JSONArray());
if (source!= null) e.put("source", source);
e.put("seed", true);
root.put(k, e);
ok++;
} catch (Throwable th) {
fail++;
}
}
save();
return new int[]{ok, fail};
}

/** 种子/导入条目按题干精确匹配（选项集未知时），答对后才算确认 */
public static synchronized String lookupSeed(String question, List<String> options) {
try {
JSONObject e = load().optJSONObject(hash(normalize(question)) + ":seed");
if (e == null) return null;
String correct = e.optString("correct", "");
return options.contains(correct)? correct: null;
} catch (Throwable t) {
return null;
}
}

public static synchronized String exportTxt() {
StringBuilder sb = new StringBuilder();
try {
JSONObject root = load();
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
JSONObject e = root.optJSONObject(it.next());
if (e == null) continue;
String correct = e.optString("correct", "");
if (!correct.isEmpty()) {
sb.append(e.optString("question", "")).append('|').append(correct).append('\n');
}
}
} catch (Throwable ignored) {
}
return sb.toString();
}

/** 维护界面列表：[题目, 答案]，只列有正确答案的条目 */
public static synchronized java.util.List<String[]> entries() {
java.util.List<String[]> out = new ArrayList<>();
try {
JSONObject root = load();
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
JSONObject e = root.optJSONObject(it.next());
if (e == null) continue;
String q = e.optString("question", "");
String a = e.optString("correct", "");
if (!q.isEmpty() && !a.isEmpty()) out.add(new String[]{q, a});
}
} catch (Throwable ignored) {}
return out;
}

public static synchronized void upsert(String question, String answer, String source) {
importTxt(question + "|" + answer, source);
// 已有种子条目时 importTxt 不覆盖，手动维护须能改：直接改同题种子/精确条目
try {
JSONObject root = load();
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
JSONObject e = root.optJSONObject(it.next());
if (e != null && question.equals(e.optString("question", ""))) e.put("correct", answer);
}
save();
} catch (Throwable ignored) {}
}

public static synchronized void removeByQuestion(String question) {
try {
JSONObject root = load();
java.util.List<String> keys = new ArrayList<>();
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
String k = it.next();
JSONObject e = root.optJSONObject(k);
if (e != null && question.equals(e.optString("question", ""))) keys.add(k);
}
for (String k : keys) root.remove(k);
save();
} catch (Throwable ignored) {}
}

public static synchronized int size() {
return load().length();
}

public static synchronized void clear() {
if (effectiveUserId() == null) return;
cache = new JSONObject();
cacheMtime = -1L;
save();
}
}
