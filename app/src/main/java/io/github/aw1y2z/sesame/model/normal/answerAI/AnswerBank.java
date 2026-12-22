package io.github.aw1y2z.sesame.model.normal.answerAI;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;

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
* 答对登记正确、答错登记排除（二选一答错直接推导另一项为正确）；本地「正确」答错立即改无正确答案并记排除；全排除清排除重学。
* 主分身存储隔离（各自 /sdcard），root 到位后合并同步，没 root 用导入导出。
*/
public final class AnswerBank {

private static final int MAX_ENTRIES = 5000;
private static JSONObject cache;
private static long cacheMtime = -1L;

private AnswerBank() {
}

private static File file() {
return new File(FileUtil.MAIN_DIRECTORY_FILE, "answer_bank.json");
}

private static synchronized JSONObject load() {
try {
File f = file();
if (f.isFile()) {
long mtime = f.lastModified();
if (cache != null && mtime == cacheMtime) return cache;
cache = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
cacheMtime = mtime;
return cache;
}
if (cache != null) return cache;
} catch (Throwable t) {
Log.record("本地题库损坏，已自愈重建");
}
cache = new JSONObject();
return cache;
}

private static synchronized void save() {
try {
JSONObject root = load();
while (root.length() > MAX_ENTRIES) {
evictOldest(root);
}
File f = file();
// tmp 带进程+线程后缀：UI 进程与宿主进程同写固定 tmp 会互相踩坏/rename 错位
File tmp = new File(f.getParentFile(), "answer_bank.json."
+ android.os.Process.myPid() + "." + Thread.currentThread().getId() + ".tmp");
Files.write(tmp.toPath(), root.toString().getBytes(StandardCharsets.UTF_8));
if (!tmp.renameTo(f)) {
Files.write(f.toPath(), root.toString().getBytes(StandardCharsets.UTF_8));
tmp.delete();
}
cacheMtime = f.lastModified();
} catch (Throwable t) {
Log.record("本地题库保存失败，不影响答题");
}
}

/** 超限淘汰最旧：按 updatedAt 最旧先走（未确认种子同龄优先淘汰），不随机删 */
private static void evictOldest(JSONObject root) {
String victim = null;
long victimAt = Long.MAX_VALUE;
boolean victimUnconfirmed = false;
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
String k = it.next();
JSONObject e = root.optJSONObject(k);
long at = e == null ? 0 : e.optLong("updatedAt", 0);
boolean unconfirmed = e != null && e.optBoolean("seed", false) && !e.optBoolean("confirmed", false);
if (at < victimAt || (at == victimAt && unconfirmed && !victimUnconfirmed)) {
victim = k;
victimAt = at;
victimUnconfirmed = unconfirmed;
}
}
if (victim != null) root.remove(victim);
}

/** 归一化去空白与普通标点，保留汉字/字母/数字与有数学含义的符号（+-./%×÷=<>），
 * 否则「1+1」与「11」、「-5」与「5」、「3.14」与「314」会撞键误答。全角转半角、统一小写。
 * 题干近似永不直答，只精确相等命中。 */
static String normalize(String s) {
if (s == null) return "";
StringBuilder sb = new StringBuilder(s.length());
for (int i = 0; i < s.length(); i++) {
char c = s.charAt(i);
if (c >= '！' && c <= '～') c -= 0xFEE0;
if (c == '　') continue;
if (Character.isLetterOrDigit(c) || "+-./%×÷=<>".indexOf(c) >= 0) {
sb.append(Character.toLowerCase(c));
}
}
return sb.toString();
}

/** 选项归一化额外剥序号前缀（A.北京 / 1、北京 与 北京同指纹） */
static String normalizeOption(String s) {
String t = s == null ? "" : s.trim().replaceFirst("^[A-Da-d][.、)]\\s*", "")
.replaceFirst("^\\d+[.、)]\\s*", "");
return normalize(t);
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
for (String o: options) sorted.add(normalizeOption(o));
Collections.sort(sorted);
return hash(normalize(question)) + ":" + hash(String.join("|", sorted));
}

private static boolean timeSensitive(String q) {
return q!= null && (q.contains("今年") || q.contains("今日") || q.contains("今天")
|| q.contains("本次") || q.contains("现在") || q.contains("目前"));
}

/** 选项内容变了的提示层：同题干不同选项指纹的旧正确答案只作提示不直答 */
public static synchronized String hint(String question, List<String> options) {
try {
String prefix = hash(normalize(question)) + ":";
String exact = key(question, options);
java.util.Iterator<String> it = load().keys();
while (it.hasNext()) {
String k = it.next();
if (!k.startsWith(prefix) || k.equals(exact)) continue;
JSONObject e = load().optJSONObject(k);
if (e == null) continue;
String c = e.optString("correct", "");
if (!c.isEmpty() && options.contains(c)) return c;
}
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
return null;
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
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
out.retainAll(options);
if (out.size() >= options.size() && !options.isEmpty()) {
out.clear();
try { JSONObject e2 = load().optJSONObject(key(question, options));
if (e2 != null) { e2.put("excluded", new JSONArray()); save(); } } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
}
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
String derivedCorrect = null;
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
// 二选一推导（2026-12-22）：只有两个互异选项且答错一个，另一个必正确，直接落库。
// 守卫：答错项须是选项原文（多选拼接答案不推导）；另一项归一后须与答错项不同
// （同义重复选项不推导）；另一项已被排除属证据冲突，不推导、不覆盖排除记录。
String other = binaryOther(options, answer);
String existingCorrect = e.optString("correct", "");
if (other != null && !jsonArrayContains(ex, other)
&& (existingCorrect.isEmpty() || existingCorrect.equals(other))) {
e.put("correct", other);
derivedCorrect = other;
}
}
// 种子条目随回传转正/作废：答对才算确认，答错立即删种子不再直答
String seedKey = hash(normalize(question)) + ":seed";
JSONObject seed = root.optJSONObject(seedKey);
if (seed != null && answer.equals(seed.optString("correct", ""))) {
if (correct) {
seed.put("confirmed", true);
seed.put("updatedAt", System.currentTimeMillis());
} else {
root.remove(seedKey);
}
} else if (seed != null && derivedCorrect != null
&& derivedCorrect.equals(seed.optString("correct", ""))) {
// 二选一推导与种子一致：种子转正
seed.put("confirmed", true);
seed.put("updatedAt", System.currentTimeMillis());
} else if (seed != null && (correct || derivedCorrect != null)
&& !seed.optString("correct", "").isEmpty()) {
// 已确认/推导答案与种子冲突：以本机证据为准，种子丢弃
root.remove(seedKey);
}
save();
} catch (Throwable t) {
Log.record("本地题库学习失败，不影响答题");
}
}

/** 二选一另一项：选项恰两个、答错项为选项原文、两项归一互异才返回另一项，否则 null */
private static String binaryOther(List<String> options, String answer) {
if (options == null || options.size() != 2 || !options.contains(answer)) return null;
String other = options.get(0).equals(answer) ? options.get(1) : options.get(0);
if (other == null || other.isEmpty() || other.equals(answer)) return null;
if (normalizeOption(other).equals(normalizeOption(answer))) return null;
return other;
}

private static boolean jsonArrayContains(JSONArray ja, String v) {
for (int i = 0; i < ja.length(); i++) if (v.equals(ja.optString(i))) return true;
return false;
}

/** 服务端预览正确答案登记（最高可信） */
public static void savePreview(String question, List<String> options, String answer, String source) {
report(question, options, answer, true, source);
}

/** 导入结果：成功/失败数 + 失败行清单（行号+原因），界面逐行回报不中断整批 */
public static final class ImportResult {
public int ok;
public int fail;
public final java.util.List<String> failures = new java.util.ArrayList<>();
}

/** 导入 txt 逐行「题目|答案」（第一个 | 分隔）：种子未确认状态入池，答对才转正；
 * 与已确认答案/已有种子/排除名单冲突的行直接丢弃并计入失败清单。 */
public static synchronized ImportResult importTxtDetailed(String text, String source) {
ImportResult result = new ImportResult();
if (text == null) return result;
String[] lines = text.split("\n", -1);
for (int i = 0; i < lines.length; i++) {
String t = lines[i].trim();
if (t.isEmpty()) continue;
int idx = t.indexOf('|');
if (idx <= 0 || idx == t.length() - 1) {
result.fail++;
result.failures.add("第" + (i + 1) + "行：格式不对（应为 题目|答案）");
continue;
}
String q = t.substring(0, idx).trim();
String a = t.substring(idx + 1).trim();
try {
JSONObject root = load();
String conflict = importConflict(root, q, a);
if (conflict != null) {
result.fail++;
result.failures.add("第" + (i + 1) + "行：" + conflict);
continue;
}
JSONObject e = new JSONObject();
e.put("question", q);
e.put("correct", a);
e.put("options", new JSONArray());
if (source != null) e.put("source", source);
e.put("seed", true);
e.put("confirmed", false);
if (timeSensitive(q)) e.put("expireAt", System.currentTimeMillis() + 7L * 24 * 3600 * 1000);
e.put("updatedAt", System.currentTimeMillis());
root.put(hash(normalize(q)) + ":seed", e);
result.ok++;
} catch (Throwable th) {
result.fail++;
result.failures.add("第" + (i + 1) + "行：写入失败");
}
}
save();
return result;
}

/** 导入冲突判定：同题已有不同答案（确认/种子）或导入答案在排除名单里，返回丢弃原因 */
private static String importConflict(JSONObject root, String q, String a) {
String nq = normalize(q);
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
JSONObject e = root.optJSONObject(it.next());
if (e == null || !nq.equals(normalize(e.optString("question", "")))) continue;
JSONArray ex = e.optJSONArray("excluded");
if (ex != null) {
for (int i = 0; i < ex.length(); i++) {
if (a.equals(ex.optString(i))) return "答案已被本机排除，丢弃";
}
}
String correct = e.optString("correct", "");
if (!correct.isEmpty()) {
if (correct.equals(a)) return "与已有条目重复，跳过";
return e.optBoolean("seed", false) && !e.optBoolean("confirmed", false)
? "与已有未确认种子冲突，丢弃" : "与已确认答案冲突，丢弃";
}
}
return null;
}

public static synchronized int[] importTxt(String text, String source) {
ImportResult r = importTxtDetailed(text, source);
return new int[]{r.ok, r.fail};
}

/** 种子/导入条目按题干精确匹配（选项集未知时），答对后才算确认 */
public static synchronized String lookupSeed(String question, List<String> options) {
try {
JSONObject e = load().optJSONObject(hash(normalize(question)) + ":seed");
if (e == null) return null;
long expire = e.optLong("expireAt", 0);
if (expire > 0 && System.currentTimeMillis() > expire) return null;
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
// 未确认种子不导出，防未经本机验证的答案扩散到别的设备
boolean confirmed = !e.optBoolean("seed", false) || e.optBoolean("confirmed", false);
if (!correct.isEmpty() && confirmed) {
sb.append(e.optString("question", "")).append('|').append(correct).append('\n');
}
}
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
return sb.toString();
}

/** 维护界面列表：[题目, 答案, 已排除, 来源, 状态]，含无正确答案/只有排除记录的条目 */
public static synchronized java.util.List<String[]> entries() {
java.util.List<JSONObject> all = new ArrayList<>();
try {
JSONObject root = load();
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
JSONObject e = root.optJSONObject(it.next());
if (e != null && !e.optString("question", "").isEmpty()) all.add(e);
}
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
all.sort((x, y) -> Long.compare(y.optLong("updatedAt", 0), x.optLong("updatedAt", 0)));
java.util.List<String[]> out = new ArrayList<>();
for (JSONObject e : all) {
String correct = e.optString("correct", "");
StringBuilder excluded = new StringBuilder();
JSONArray ex = e.optJSONArray("excluded");
if (ex != null) {
for (int i = 0; i < ex.length(); i++) {
if (excluded.length() > 0) excluded.append("、");
excluded.append(ex.optString(i));
}
}
String status;
if (correct.isEmpty()) status = excluded.length() > 0 ? "无正确答案（已排除" + (ex == null ? 0 : ex.length()) + "项）" : "无正确答案";
else if (e.optBoolean("seed", false) && !e.optBoolean("confirmed", false)) status = "种子未确认";
else status = "已确认";
out.add(new String[]{e.optString("question", ""), correct, excluded.toString(),
e.optString("source", ""), status});
}
return out;
}

/** 服务端已知正确答案落库（芝麻分等）：有选项走精确条目，无选项走已确认种子条目 */
public static synchronized void recordKnown(String question, java.util.List<String> options,
String answer, String source) {
if (question == null || question.isEmpty() || answer == null || answer.isEmpty()) return;
if (options != null && options.size() > 1) {
report(question, options, answer, true, source);
return;
}
try {
JSONObject root = load();
String k = hash(normalize(question)) + ":seed";
JSONObject e = root.optJSONObject(k);
if (e == null) e = new JSONObject();
e.put("question", question);
e.put("correct", answer);
if (!e.has("options")) e.put("options", new JSONArray());
if (source != null) e.put("source", source);
e.put("seed", true);
e.put("confirmed", true);
e.put("updatedAt", System.currentTimeMillis());
root.put(k, e);
save();
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
}

/** 只记题干与来源、不臆造答案（动物竞猜局/视频问答无正确答案时） */
public static synchronized void recordSourceOnly(String question, String source) {
if (question == null || question.isEmpty()) return;
try {
JSONObject root = load();
String k = hash(normalize(question)) + ":seed";
JSONObject e = root.optJSONObject(k);
if (e == null) {
e = new JSONObject();
e.put("question", question);
e.put("options", new JSONArray());
root.put(k, e);
}
if (source != null) e.put("source", source);
e.put("updatedAt", System.currentTimeMillis());
save();
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
}

public static synchronized void upsert(String question, String answer, String source) {
// 手动维护是用户明确意愿：直接写已确认条目，并清掉该答案的排除记录
try {
JSONObject root = load();
String nq = normalize(question);
boolean found = false;
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) {
JSONObject e = root.optJSONObject(it.next());
if (e == null || !nq.equals(normalize(e.optString("question", "")))) continue;
found = true;
e.put("correct", answer);
if (e.optBoolean("seed", false)) e.put("confirmed", true);
if (source != null) e.put("source", source);
e.put("updatedAt", System.currentTimeMillis());
JSONArray ex = e.optJSONArray("excluded");
if (ex != null) {
JSONArray kept = new JSONArray();
for (int i = 0; i < ex.length(); i++) {
if (!answer.equals(ex.optString(i))) kept.put(ex.optString(i));
}
e.put("excluded", kept);
}
}
if (!found) {
JSONObject e = new JSONObject();
e.put("question", question);
e.put("correct", answer);
e.put("options", new JSONArray());
if (source != null) e.put("source", source);
e.put("seed", true);
e.put("confirmed", true);
e.put("updatedAt", System.currentTimeMillis());
root.put(hash(nq) + ":seed", e);
}
save();
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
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
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
}

/** 两份题库合并（root 守护主/分身共享用）：并集，同键新者胜、排除取并集、计数取大 */
public static JSONObject mergeJson(JSONObject a, JSONObject b) {
JSONObject out = new JSONObject();
try {
java.util.Set<String> keys = new HashSet<>();
for (JSONObject src : new JSONObject[]{a, b}) {
if (src == null) continue;
java.util.Iterator<String> it = src.keys();
while (it.hasNext()) keys.add(it.next());
}
for (String k : keys) {
JSONObject ea = a == null ? null : a.optJSONObject(k);
JSONObject eb = b == null ? null : b.optJSONObject(k);
if (ea == null) { out.put(k, new JSONObject(eb.toString())); continue; }
if (eb == null) { out.put(k, new JSONObject(ea.toString())); continue; }
JSONObject newer = ea.optLong("updatedAt", 0) >= eb.optLong("updatedAt", 0) ? ea : eb;
JSONObject merged = new JSONObject(newer.toString());
String correct = newer.optString("correct", "");
// 新者无正确答案=已推翻，不捡旧答案
java.util.Set<String> excluded = new java.util.LinkedHashSet<>();
for (JSONObject e : new JSONObject[]{ea, eb}) {
JSONArray ex = e.optJSONArray("excluded");
if (ex != null) for (int i = 0; i < ex.length(); i++) excluded.add(ex.optString(i));
}
excluded.remove(correct);
merged.put("excluded", new JSONArray(excluded));
merged.put("hit", Math.max(ea.optInt("hit"), eb.optInt("hit")));
merged.put("wrong", Math.max(ea.optInt("wrong"), eb.optInt("wrong")));
merged.put("updatedAt", Math.max(ea.optLong("updatedAt", 0), eb.optLong("updatedAt", 0)));
if (!ea.optBoolean("seed", false) || !eb.optBoolean("seed", false)) merged.remove("seed");
if (ea.optBoolean("confirmed", false) || eb.optBoolean("confirmed", false)) {
merged.put("confirmed", true);
}
out.put(k, merged);
}
} catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
return out;
}

/** 规范化文本（键排序）：判断合并结果与原文件是否真不同，避免每轮无谓回写 */
public static String canonical(JSONObject root) {
if (root == null) return "";
java.util.List<String> keys = new ArrayList<>();
java.util.Iterator<String> it = root.keys();
while (it.hasNext()) keys.add(it.next());
Collections.sort(keys);
StringBuilder sb = new StringBuilder();
for (String k : keys) {
JSONObject e = root.optJSONObject(k);
sb.append(k).append('=');
if (e == null) { sb.append(root.opt(k)); }
else {
java.util.List<String> fields = new ArrayList<>();
java.util.Iterator<String> fit = e.keys();
while (fit.hasNext()) fields.add(fit.next());
Collections.sort(fields);
for (String f : fields) sb.append(f).append(':').append(e.opt(f)).append(';');
}
sb.append('\n');
}
return sb.toString();
}

public static synchronized int size() {
return load().length();
}

public static synchronized void clear() {
cache = new JSONObject();
save();
}
}
