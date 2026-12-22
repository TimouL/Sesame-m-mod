package io.github.aw1y2z.sesame.model.task.antOrchard;

import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 合种中转客户端：Gitee 私有库 + 一个 JSON 文件（0.1884，G6）。
 * <p>方案（plan-seed-lifecycle-team-2026-12-03 §3.6）：队长写 JSON、队员读 JSON，
 * 没有服务端、没有容器、没有部署；mod 只调 Gitee API v5 内容接口读写文件。
 * JSON 实际是 3 个业务字段（teamId、inviterId、inviteCode）+ 队伍名 + 时间戳——
 * orchardJoinTeam 的体只认 inviteCode，没有码队员加不进队；两个 id 是身份标识。
 * <p>安全：token 只从共享配置读，绝不记日志、不进仓库；inviteCode 是 bearer
 * 凭证（拿到码就能加入），同样绝不记日志——日志只写 teamId/teamName/成败，
 * 不写 token、inviteCode 与文件全文。
 * <p>写文件先 GET 取当前 blob SHA 再 PUT（Gitee 内容 API 要求）；文件不存在时
 * GET 回 404，PUT 不带 sha 即新建。单队长只写、队员只读，无写冲突。
 * <p>HTTP 复用 MiniGameVendorReporter 的 HttpURLConnection 范式（10s 连接/15s 读）。
 */
public class GiteeTeamRelay {

    private static final String TAG = "GiteeTeamRelay";
    private static final String API_BASE = "https://gitee.com/api/v5/repos/";
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;

    /** 最近一次写请求的 Gitee 错误信息（只取 messages/message，不含邀请码）。 */
    private static String lastHttpError = "";

    /** 中转 JSON 的字段名。 */
    public static final String KEY_TEAM_ID = "teamId";
    public static final String KEY_TEAM_NAME = "teamName";
    public static final String KEY_INVITER_ID = "inviterId";
    public static final String KEY_INVITE_CODE = "inviteCode";
    public static final String KEY_UPDATED_AT = "updatedAt";

    private GiteeTeamRelay() {
    }

    /** 中转是否配好（仓库 + token 都有）：没配好时组队步骤不连 Gitee。 */
    public static boolean isConfigured() {
        String repo = AccountSwitchConfig.getGiteeTeamRepo();
        String token = AccountSwitchConfig.getGiteeTeamToken();
        return repo != null && !repo.trim().isEmpty()
                && token != null && !token.trim().isEmpty();
    }

    /** 读中转 JSON：返回解析后的对象；读不到/解析失败/字段缺失返回 null（调用方记一行跳过）。 */
    public static JSONObject readTeamJson() {
        if (!isConfigured()) {
            return null;
        }
        try {
            String url = contentsUrl();
            if (url == null) {
                return null;
            }
            String resp = httpGet(url);
            if (resp == null || resp.isEmpty()) {
                OrchardLog.runtime("合种中转读取未成：中转无响应或文件不存在");
                return null;
            }
            JSONObject jo = new JSONObject(resp);
            String content = jo.optString("content", "");
            if (content.isEmpty()) {
                OrchardLog.runtime("合种中转读取未成：文件为空或不存在");
                return null;
            }
            String jsonText = new String(Base64.decode(
                    content.replaceAll("\\s+", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
            JSONObject team = new JSONObject(jsonText);
            if (team.optString(KEY_TEAM_ID, "").isEmpty()
                    || team.optString(KEY_INVITER_ID, "").isEmpty()
                    || team.optString(KEY_INVITE_CODE, "").isEmpty()) {
                OrchardLog.runtime("合种中转读取未成：中转数据不完整");
                return null;
            }
            return team;
        } catch (Throwable t) {
            Log.err(TAG, "readTeamJson err:", t);
            return null;
        }
    }

    /**
     * 写中转 JSON（队长）：先 GET 取当前 blob SHA 再 PUT；文件不存在时 PUT 不带 sha 即新建。
     * 成功返回 true。updatedAt 由本方法取当前毫秒。
     */
    public static boolean writeTeamJson(String teamId, String teamName, String inviterId, String inviteCode) {
        if (!isConfigured()) {
            return false;
        }
        try {
            String url = contentsUrl();
            if (url == null) {
                return false;
            }
            String sha = fetchSha(url);
            JSONObject team = new JSONObject();
            team.put(KEY_TEAM_ID, teamId == null ? "" : teamId);
            team.put(KEY_TEAM_NAME, teamName == null ? "" : teamName);
            team.put(KEY_INVITER_ID, inviterId == null ? "" : inviterId);
            team.put(KEY_INVITE_CODE, inviteCode == null ? "" : inviteCode);
            team.put(KEY_UPDATED_AT, System.currentTimeMillis());
            String content = Base64.encodeToString(
                    team.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            JSONObject body = new JSONObject();
            body.put("content", content);
            body.put("message", "update team");
            int code;
            if (sha != null && !sha.isEmpty()) {
                // Gitee：PUT 改旧文件，必须带 sha。
                body.put("sha", sha);
                code = httpPut(url, body.toString());
            } else {
                // Gitee：POST 建新文件；PUT 不带 sha 建文件会报 400（sha is missing）。
                code = httpPost(url, body.toString());
            }
            if (code >= 200 && code <= 299) {
                OrchardLog.runtime("合种中转已上传邀请码，队伍[" + teamName + "]（邀请码不进日志）");
                return true;
            }
            String err = lastHttpError == null ? "" : lastHttpError;
            OrchardLog.runtime("合种中转写入未成：HTTP " + code + (err.isEmpty() ? "" : "，" + err));
            return false;
        } catch (Throwable t) {
            Log.err(TAG, "writeTeamJson err:", t);
            return false;
        }
    }

    /**
     * GET 当前文件的 blob SHA：文件不存在返回 null（POST 新建）。
     * Gitee 怪点：不存在的文件 GET 回的不是 404，是 200 + []（空数组），显式判数组。
     */
    private static String fetchSha(String url) {
        try {
            String resp = httpGet(url);
            if (resp == null || resp.isEmpty()) {
                return null;
            }
            if (resp.trim().startsWith("[")) {
                // 目录/空数组：文件不存在。
                return null;
            }
            JSONObject jo = new JSONObject(resp);
            String sha = jo.optString("sha", "");
            return sha.isEmpty() ? null : sha;
        } catch (Throwable t) {
            return null;
        }
    }

    /** contents API 地址：https://gitee.com/api/v5/repos/{owner}/{repo}/contents/{path}。 */
    private static String contentsUrl() {
        try {
            String repo = AccountSwitchConfig.getGiteeTeamRepo();
            String path = AccountSwitchConfig.getGiteeTeamPath();
            if (repo == null || repo.trim().isEmpty()) {
                return null;
            }
            repo = repo.trim();
            if (repo.startsWith("/")) {
                repo = repo.substring(1);
            }
            if (repo.endsWith("/")) {
                repo = repo.substring(0, repo.length() - 1);
            }
            if (path == null || path.trim().isEmpty()) {
                path = "team.json";
            }
            path = path.trim();
            StringBuilder sb = new StringBuilder(API_BASE);
            String[] repoParts = repo.split("/");
            for (int i = 0; i < repoParts.length; i++) {
                if (i > 0) {
                    sb.append('/');
                }
                sb.append(URLEncoder.encode(repoParts[i], "UTF-8"));
            }
            sb.append("/contents/");
            String[] pathParts = path.split("/");
            for (int i = 0; i < pathParts.length; i++) {
                if (i > 0) {
                    sb.append('/');
                }
                sb.append(URLEncoder.encode(pathParts[i], "UTF-8"));
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String authHeader() {
        return "token " + AccountSwitchConfig.getGiteeTeamToken();
    }

    /** GET：成功（2xx）返回响应体；404 返回 null（文件不存在）；其它失败返回 null。 */
    private static String httpGet(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Authorization", authHeader());
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code == 404) {
                return null;
            }
            if (code < 200 || code > 299) {
                return null;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                return sb.toString();
            }
        } catch (Throwable t) {
            Log.err(TAG, "httpGet err:", t);
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** PUT 改旧文件：返回 HTTP 状态码；异常返回 -1。 */
    private static int httpPut(String url, String body) {
        return httpWrite("PUT", url, body);
    }

    /** POST 建新文件：返回 HTTP 状态码；异常返回 -1。 */
    private static int httpPost(String url, String body) {
        return httpWrite("POST", url, body);
    }

    /**
     * 写文件（POST 建 / PUT 改）：返回 HTTP 状态码；异常返回 -1。
     * 非 2xx 时把 Gitee 的错误信息记到 lastHttpError（错误体只有 messages，不含 inviteCode）。
     */
    private static int httpWrite(String method, String url, String body) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod(method);
            conn.setDoOutput(true);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Authorization", authHeader());
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body);
            }
            int code = conn.getResponseCode();
            // 读掉响应体，避免连接复用异常。
            String respBody = readAll(conn, code >= 200 && code <= 299);
            lastHttpError = (code >= 200 && code <= 299) ? "" : parseGiteeError(respBody);
            return code;
        } catch (Throwable t) {
            Log.err(TAG, "httpWrite err:", t);
            return -1;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 读掉响应体（成功读 input，失败读 error），返回字符串；读不到返回 ""。 */
    private static String readAll(HttpURLConnection conn, boolean success) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                success ? conn.getInputStream() : conn.getErrorStream(),
                StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 从 Gitee 错误体里取 messages/message，拼成一行；取不到返回 ""。 */
    private static String parseGiteeError(String respBody) {
        try {
            if (respBody == null || respBody.isEmpty()) {
                return "";
            }
            JSONObject jo = new JSONObject(respBody);
            org.json.JSONArray messages = jo.optJSONArray("messages");
            if (messages != null && messages.length() > 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < messages.length(); i++) {
                    if (sb.length() > 0) {
                        sb.append('；');
                    }
                    sb.append(String.valueOf(messages.opt(i)));
                }
                return sb.toString();
            }
            return jo.optString("message", "");
        } catch (Throwable t) {
            return "";
        }
    }
}
