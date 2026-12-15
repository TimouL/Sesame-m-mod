package io.github.aw1y2z.sesame.util;

import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.ViewAppInfo;

/**
* 日志上传到仓库 issue（2026-12-10，用户定：dev 日志首页加上传所有日志到仓库 issue 的功能，
* 设置项挂在关于应用里面；隧道断时 Muse 改从 issue 看日志）。
* <p>落点是私有仓 TimouL/xr-reverse-research：日志打 zip 传到 {@code logs/}（Contents API），
* issue 只写摘要 + 文件链接，不贴日志原文（issue 正文有长度限制，大日志贴不下；原文也容易带 token）。
* <p>HTTP 照 GiteeTeamRelay 的 HttpURLConnection 范式（10s 连接/15s 读）；GitHub 认证是
* {@code Authorization: Bearer <PAT>}（Gitee 是 {@code token <token>}，别混）。
* <p>安全：token 只从全局配置读，绝不记日志、不写 issue 正文；打包前逐行脱敏凭证类字段，
* uid/userId/loginId/mobile/phone/address 一并掩码（分账号靠[账号N]简称，不靠完整标识）。
* <p>Token 是用户在 GitHub 建的细粒度 PAT（只给 xr-reverse 的 contents:write + issues:write），
* 在关于页粘贴；Muse 保险库里的 token 拿不出来、也不能塞进手机。
*/
public final class GitHubLogUploader {

private static final String TAG = "GitHubLogUploader";
private static final String API_BASE = "https://api.github.com/repos/TimouL/xr-reverse-research";
private static final String LOG_DIR = "logs/";
private static final int CONNECT_TIMEOUT_MS = 10000;
private static final int READ_TIMEOUT_MS = 15000;
/** Contents API 单文件上限 100MB；zip 超过 20MB 直接不传（防呆）。 */
private static final long MAX_ZIP_BYTES = 20L * 1024 * 1024;
/** 上传原始日志总量上限（最新文件优先，超了只传最新的）：15MB。
 * 2026-12-11 分身实测：堆栈显示 OOM 在 scrub 的 Matcher.replaceAll——整文件读进
 * String 后正则替换，StringBuffer 一次扩到约 124MB。15MB 原文 → zip 约 2~3MB，
 * Base64 + JSON 各约 3~4MB，峰值内存可控。 */
private static final long MAX_UPLOAD_RAW_BYTES = 15L * 1024 * 1024;
/** 单个日志文件进包上限（流式写，超了截断该文件）：8MB。 */
private static final long MAX_SINGLE_FILE_BYTES = 8L * 1024 * 1024;
/** 字面 token 替换只对足够长的串做，避免短串误伤正常日志。 */
private static final int MIN_LITERAL_TOKEN_LEN = 20;

/** 凭证类 JSON 字段：值改 ***（token/authCode/accessToken/refreshToken/password/secret/apiKey/http_token）。 */
private static final Pattern JSON_SECRET_FIELD = Pattern.compile(
"(?i)(\"(?:token|authCode|accessToken|refreshToken|password|secret|apiKey|api_key|http_token|uid|userId|loginId|mobile|phone|address)\"\\s*:\\s*\")[^\"]*(\")");
/** JSON 数字形态标识：\"uid\":2088... / \"mobile\":138... 值改 ***。 */
private static final Pattern JSON_ID_NUMBER_FIELD = Pattern.compile(
"(?i)(\"(?:uid|userId|loginId|mobile|phone)\"\\s*:\\s*)\\d{6,}");
/** 裸手机号与长账号（16 位以上纯数字，如支付宝 uid）：掩码，防 JSON 外裸奔。 */
private static final Pattern BARE_PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
private static final Pattern BARE_LONG_ACCOUNT = Pattern.compile("(?<!\\d)\\d{16,}(?!\\d)");
/** URL 参数里的凭证：token=/auth_code=/access_token= 的值改 ***。 */
private static final Pattern URL_SECRET_PARAM = Pattern.compile(
"(?i)([?&](?:token|auth_code|access_token|authCode|uid|userId|loginId|mobile|phone|address)=)[^&\\s\"]+");

private GitHubLogUploader() {
}

/** 上传结果回调（后台线程，调用方负责切到主线程）。 */
public interface UploadCallback {
void onResult(boolean success, String message, String issueUrl);
}

/** 后台线程上传全部日志；无论结果如何都回调一次。 */
public static void uploadAllLogs(final UploadCallback callback) {
new Thread(() -> {
String issueUrl = null;
String message;
try {
String token = AccountSwitchConfig.getGithubLogToken();
if (token == null || token.trim().isEmpty()) {
callbackResult(callback, false, "请先在关于页设置 GitHub Token", null);
return;
}
token = token.trim();
File logDir = FileUtil.LOG_DIRECTORY_FILE;
File[] files = listLogFiles(logDir);
if (files.length == 0) {
callbackResult(callback, false, "没有找到日志文件", null);
return;
}
// 只传最新的日志（总量上限内）：分身日志攒多了全打进去会 OOM。
files = pickNewestWithinBudget(files, MAX_UPLOAD_RAW_BYTES);
String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
String zipName = "sesame-logs-" + stamp + ".zip";
byte[] zipBytes = buildZip(files, token);
if (zipBytes.length > MAX_ZIP_BYTES) {
callbackResult(callback, false, "日志包过大（" + zipBytes.length / 1024 / 1024 + "MB），超过 20MB 上限", null);
return;
}
String fileUrl = uploadFile(zipName, zipBytes, token);
if (fileUrl == null) {
callbackResult(callback, false, "日志文件上传失败#" + lastHttpError(), null);
return;
}
issueUrl = createIssue(zipName, files, fileUrl, token);
if (issueUrl == null) {
callbackResult(callback, false, "issue 创建失败#" + lastHttpError(), null);
return;
}
String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date());
int number = parseIssueNumber(issueUrl);
String summary = now + (number > 0? " · issue #" + number: "");
AccountSwitchConfig.setGithubLogLastUpload(summary);
AccountSwitchConfig.setGithubLogLastIssueUrl(issueUrl);
Log.other("日志上传✅已上传#" + files.length + " 个文件#" + summary);
callbackResult(callback, true, "日志已上传#" + summary, issueUrl);
} catch (Throwable t) {
Log.printStackTrace(TAG + "#上传失败", t);
callbackResult(callback, false, "上传失败#" + t.getMessage(), null);
}
}, "upload-logs").start();
}

private static void callbackResult(UploadCallback callback, boolean success, String message, String issueUrl) {
if (callback!= null) {
callback.onResult(success, message, issueUrl);
}
}

/** 日志目录下全部.log 文件，按文件名排序；目录不存在返回空数组。 */
private static File[] listLogFiles(File logDir) {
if (logDir == null ||!logDir.isDirectory()) {
return new File[0];
}
File[] all = logDir.listFiles();
if (all == null) {
return new File[0];
}
List<File> logs = new ArrayList<>();
for (File f: all) {
if (f.isFile() && f.getName().endsWith(".log")) {
logs.add(f);
}
}
logs.sort(Comparator.comparing(File::getName));
return logs.toArray(new File[0]);
}

/** 打包：逐文件流式读行、逐行脱敏、写 zip；返回 zip 字节。
 * 不再整文件读进 String（大文件会在读全文 + 脱敏 + 转字节里同时占多份大内存）。 */
private static byte[] buildZip(File[] files, String token) throws Exception {
String giteeToken = AccountSwitchConfig.getGiteeTeamToken();
ByteArrayOutputStream bos = new ByteArrayOutputStream();
try (ZipOutputStream zos = new ZipOutputStream(bos)) {
for (File f: files) {
zos.putNextEntry(new ZipEntry(f.getName()));
writeFileScrubbed(zos, f, token, giteeToken);
zos.closeEntry();
}
}
return bos.toByteArray();
}

/** 流式写一个文件：逐行读、逐行脱敏、逐行写 zip；写超单文件上限就截断该文件。 */
private static void writeFileScrubbed(ZipOutputStream zos, File f, String githubToken, String giteeToken) throws Exception {
long written = 0;
FileInputStream fis = new FileInputStream(f);
if (f.length() > MAX_SINGLE_FILE_BYTES) {
// 单文件截尾保留最新：跳到尾部上限处并对齐到下一行首，旧内容丢弃
long skip = f.length() - MAX_SINGLE_FILE_BYTES;
long skipped = 0;
while (skipped < skip) {
long n = fis.skip(skip - skipped);
if (n <= 0) break;
skipped += n;
}
int b;
while ((b = fis.read()) != -1 && b != '\n') { }
String note = "...（文件过大，已截尾保留最新 " + (MAX_SINGLE_FILE_BYTES / 1024 / 1024) + "MB）\n";
zos.write(note.getBytes(StandardCharsets.UTF_8));
written += note.getBytes(StandardCharsets.UTF_8).length;
}
try (BufferedReader reader = new BufferedReader(new InputStreamReader(
fis, StandardCharsets.UTF_8))) {
String line;
while ((line = reader.readLine())!= null) {
String scrubbed = scrub(line, githubToken, giteeToken);
byte[] bytes = (scrubbed + "\n").getBytes(StandardCharsets.UTF_8);
if (written + bytes.length > MAX_SINGLE_FILE_BYTES) {
String note = "...（已达单文件上限，后续截断）\n";
zos.write(note.getBytes(StandardCharsets.UTF_8));
break;
}
zos.write(bytes);
written += bytes.length;
}
}
}

/** 打包挑选：按 mtime 新→旧填预算，装不下的跳过继续试更小的（不 break）；
 * 类别保底：会员兑换/风控/异常各类别最新一个无论预算如何都进包（单文件截尾兜底大小）。 */
private static File[] pickNewestWithinBudget(File[] files, long budgetBytes) {
List<File> byMtime = new ArrayList<>(Arrays.asList(files));
byMtime.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
java.util.Set<File> picked = new java.util.LinkedHashSet<>();
long total = 0;
// 类别保底先占位
for (String prefix : new String[]{"memberexchange", "riskcontrol", "error"}) {
for (File f : byMtime) {
if (f.getName().startsWith(prefix)) {
if (picked.add(f)) total += Math.min(f.length(), MAX_SINGLE_FILE_BYTES);
break;
}
}
}
for (File f : byMtime) {
if (picked.contains(f)) continue;
long size = Math.min(f.length(), MAX_SINGLE_FILE_BYTES);
if (!picked.isEmpty() && total + size > budgetBytes) continue;
picked.add(f);
total += size;
}
List<File> result = new ArrayList<>(picked);
result.sort(Comparator.comparing(File::getName));
return result.toArray(new File[0]);
}

/** 脱敏：凭证类字段值改 ***；token 字面值（够长才换）也改 ***。 */
private static String scrub(String text, String githubToken, String giteeToken) {
if (text == null || text.isEmpty()) {
return "";
}
String out = JSON_SECRET_FIELD.matcher(text).replaceAll("$1***$2");
out = JSON_ID_NUMBER_FIELD.matcher(out).replaceAll("$1***");
out = URL_SECRET_PARAM.matcher(out).replaceAll("$1***");
out = BARE_PHONE.matcher(out).replaceAll("***手机号***");
out = BARE_LONG_ACCOUNT.matcher(out).replaceAll("***长账号***");
if (githubToken!= null && githubToken.length() >= MIN_LITERAL_TOKEN_LEN) {
out = out.replace(githubToken, "***");
}
if (giteeToken!= null && giteeToken.length() >= MIN_LITERAL_TOKEN_LEN) {
out = out.replace(giteeToken, "***");
}
return out;
}

/** 传文件到 logs/：先 GET 取 sha（不存在返回 null 即新建），再 PUT；成功返回文件页链接，失败返回 null。 */
private static String uploadFile(String zipName, byte[] zipBytes, String token) {
String path = LOG_DIR + zipName;
String url = API_BASE + "/contents/" + path;
try {
String sha = fetchSha(url, token);
JSONObject body = new JSONObject();
body.put("message", "upload sesame logs " + zipName);
body.put("content", Base64.encodeToString(zipBytes, Base64.NO_WRAP));
if (sha!= null &&!sha.isEmpty()) {
body.put("sha", sha);
}
int code = httpWrite("PUT", url, body.toString(), token);
if (code < 200 || code > 299) {
return null;
}
return "https://github.com/TimouL/xr-reverse-research/blob/main/" + path;
} catch (Throwable t) {
Log.printStackTrace(TAG + "#uploadFile err", t);
return null;
}
}

/** GET 当前文件的 blob SHA：不存在（404）返回 null。 */
private static String fetchSha(String url, String token) {
try {
String resp = httpGet(url, token);
if (resp == null || resp.isEmpty()) {
return null;
}
JSONObject jo = new JSONObject(resp);
String sha = jo.optString("sha", "");
return sha.isEmpty()? null: sha;
} catch (Throwable t) {
return null;
}
}

/** 建 issue：成功返回 issue 页链接，失败返回 null。 */
private static String createIssue(String zipName, File[] files, String fileUrl, String token) {
try {
String version = ViewAppInfo.getAppVersion();
String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date());
StringBuilder body = new StringBuilder();
body.append("版本：").append(version == null? "": version).append("\n");
body.append("时间：").append(now).append("\n");
body.append("文件：[").append(zipName).append("](").append(fileUrl).append(")\n");
body.append("日志文件（已脱敏，凭证类字段值已改 ***）：\n");
for (File f: files) {
body.append("- ").append(f.getName()).append("（").append(f.length() / 1024).append(" KB）\n");
}
JSONObject req = new JSONObject();
req.put("title", "" + now + " " + (version == null? "": version));
req.put("body", body.toString());
int code = httpWrite("POST", API_BASE + "/issues", req.toString(), token);
if (code < 200 || code > 299) {
return null;
}
String respBody = lastResponseBody;
if (respBody == null || respBody.isEmpty()) {
return null;
}
return new JSONObject(respBody).optString("html_url", "");
} catch (Throwable t) {
Log.printStackTrace(TAG + "#createIssue err", t);
return null;
}
}

/** 从 issue 链接尾部取 issue 号，取不到返回 0。 */
private static int parseIssueNumber(String issueUrl) {
try {
String tail = issueUrl.substring(issueUrl.lastIndexOf('/') + 1);
return Integer.parseInt(tail);
} catch (Throwable t) {
return 0;
}
}

/** 最近一次写请求的 GitHub 错误信息（只取 message，不含 token、不含文件内容）。 */
private static String lastError = "";
/** 最近一次写请求的响应体（只给 createIssue 读 html_url 用）。 */
private static String lastResponseBody = "";

private static String lastHttpError() {
return lastError == null || lastError.isEmpty()? "网络异常": lastError;
}

/** GET：成功（2xx）返回响应体；其它返回 null。 */
private static String httpGet(String url, String token) {
HttpURLConnection conn = null;
try {
conn = (HttpURLConnection) new URL(url).openConnection();
conn.setRequestMethod("GET");
conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
conn.setReadTimeout(READ_TIMEOUT_MS);
conn.setRequestProperty("Authorization", "Bearer " + token);
conn.setRequestProperty("Accept", "application/vnd.github+json");
int code = conn.getResponseCode();
if (code < 200 || code > 299) {
return null;
}
return readAll(conn, true);
} catch (Throwable t) {
return null;
} finally {
if (conn!= null) {
conn.disconnect();
}
}
}

/** 写请求（PUT/POST）：返回 HTTP 状态码；异常返回 -1；错误信息记到 lastError。 */
private static int httpWrite(String method, String url, String body, String token) {
HttpURLConnection conn = null;
try {
conn = (HttpURLConnection) new URL(url).openConnection();
conn.setRequestMethod(method);
conn.setDoOutput(true);
conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
conn.setReadTimeout(READ_TIMEOUT_MS);
conn.setRequestProperty("Authorization", "Bearer " + token);
conn.setRequestProperty("Accept", "application/vnd.github+json");
conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
writer.write(body);
}
int code = conn.getResponseCode();
String respBody = readAll(conn, code >= 200 && code <= 299);
lastResponseBody = respBody;
lastError = (code >= 200 && code <= 299)? "": parseGithubError(respBody, code);
return code;
} catch (Throwable t) {
Log.printStackTrace(TAG + "#httpWrite err", t);
lastError = "网络异常";
return -1;
} finally {
if (conn!= null) {
conn.disconnect();
}
}
}

/** 读掉响应体（成功读 input，失败读 error），返回字符串；读不到返回 ""。 */
private static String readAll(HttpURLConnection conn, boolean success) {
try (BufferedReader reader = new BufferedReader(new InputStreamReader(
success? conn.getInputStream(): conn.getErrorStream(),
StandardCharsets.UTF_8))) {
StringBuilder sb = new StringBuilder();
String line;
while ((line = reader.readLine())!= null) {
sb.append(line);
}
return sb.toString();
} catch (Throwable ignored) {
return "";
}
}

/** 从 GitHub 错误体里取 message，拼上 HTTP 码；取不到返回 "HTTP <码>"。 */
private static String parseGithubError(String respBody, int code) {
try {
if (respBody!= null &&!respBody.isEmpty()) {
String msg = new JSONObject(respBody).optString("message", "");
if (!msg.isEmpty()) {
return "HTTP " + code + " " + msg;
}
}
} catch (Throwable ignored) {
}
return "HTTP " + code;
}
}
