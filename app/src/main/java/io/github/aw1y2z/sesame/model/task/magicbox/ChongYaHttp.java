package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Random;

/**
 * 冲鸭攒话费共享 HTTP 会话层（从 {@link ChongYaSign} 抽出，签到与浏览任务共用底座）：
 * 业务走 webgw HTTP 直连（gdbizweb.alipay-eco.com），不经 mobilegw RPC。
 * 会话每轮新建（authCode → getToken → query/key），token/key 不跨轮复用，与客户端行为一致。
 * <p>接口规格经真机抓包验证（2026-11-30，见 CHONGYA_AUTOTASK_DESIGN.md §1）。
 * 报名请求头（经真机抓包验证，2026-11-30 17:54:45 分身手动报名 AP10365749）：
 * Content-Type、User-Agent、userId、authorization、timestamp、nonce、sign、authCode，
 * 其中 authCode 头的值与 URL 里 ?authCode= 的值相同。
 * 0.1836 报名带签名但缺 authCode 头，33 个全报 90910「缺少参数」；0.1838 去掉签名
 * 仍缺 authCode 头，报 90909——缺的那个参数就是 authCode 头（0.1838 上机 30 次
 * 报名每次的码都不同，缓存复用的猜想已证伪；签名算法本身没问题，签到/拉列表全天正常）。
 */
public final class ChongYaHttp {

    private static final String TAG = "ChongYaHttp";

    static final String APP_ID = "2021004113642010";
    private static final String BASE = "https://gdbizweb.alipay-eco.com";
    /** 通用 query：实测缺失时服务端报 30001 参数有误 */
    static final String COMMON_QUERY = "channelSource=self&version=5";

    /**
     * 任务中心 id：来源未确认——已抓的全部任务列表响应里都没有它（2026-11-30，
     * 三个会话、两个账号均为 AP17266821，当天稳定）；先按常量写死，若逐日变化需再找来源
     * （小程序包内配置或入口跳转参数，见设计 §1.6）。
     */
    static final String TASK_CEN_ID = "AP17266821";
    /** 任务中心场景 id：ui/info 的请求参数、响应与任务对象里都有，是固定场景 */
    static final String SCENE_ID = "GDS_99";

    /** 一轮的会话：uid + token + 签名 key */
    public static final class Session {
        public final String uid;
        public final String token;
        public final String key;

        Session(String uid, String token, String key) {
            this.uid = uid;
            this.token = token;
            this.key = key;
        }
    }

    private ChongYaHttp() {
    }

    /**
     * 建新会话：authCode → getToken（取 token + userId）→ query/key（取签名 key）。
     * 任一步失败出长诊断并返回 null，调用方定论计数后结束本轮（专项失败行归调用方）。
     * 诊断原始材料只带码和文案（{@link #failureSummary}），authCode/token/key
     * 绝不进任何日志行——getToken/query-key 的 data 就是凭据本身。
     */
    public static Session newSession() {
        try {
            String authCode = AuthCodeHelper.getAuthCode(APP_ID);
            if (authCode == null || authCode.isEmpty()) {
                MagicBoxLog.diagnose("冲鸭建会话 · 取 authCode", "AuthCodeHelper.getAuthCode",
                        "EMPTY_AUTHCODE", "获取 authCode 失败", "",
                        "本轮不执行，下轮再试", false,
                        "appId=" + APP_ID, "取到 authCode", "authCode 为空");
                return null;
            }
            JSONObject tokenJo = new JSONObject(httpRequest("GET",
                    "/goduck/getToken?authCode=" + authCode + "&" + COMMON_QUERY, null, null, null, null, true));
            if (!MagicBoxLog.success(tokenJo)) {
                MagicBoxLog.diagnose("冲鸭建会话 · getToken", "/goduck/getToken",
                        MagicBoxLog.codeOf(tokenJo), reasonOf(tokenJo),
                        failureSummary(tokenJo), "本轮不执行，下轮再试", false,
                        "appId=" + APP_ID, "getToken 成功并下发 token", reasonOf(tokenJo));
                return null;
            }
            JSONObject tokenData = tokenJo.optJSONObject("data");
            String token = tokenData == null ? null : tokenData.optString("token", "");
            String uid = tokenData == null ? "" : tokenData.optString("userId", "");
            if (token == null || token.isEmpty()) {
                MagicBoxLog.diagnose("冲鸭建会话 · getToken", "/goduck/getToken",
                        "MISSING_TOKEN", "getToken 响应缺 token", failureSummary(tokenJo),
                        "本轮不执行，下轮再试", false,
                        "appId=" + APP_ID, "data.token 非空", "data.token 为空（data 不记）");
                return null;
            }
            JSONObject keyJo = new JSONObject(httpRequest("GET",
                    "/gdbizweb/query/key?authCode=" + authCode, null, null, null, null, true));
            if (!MagicBoxLog.success(keyJo)) {
                MagicBoxLog.diagnose("冲鸭建会话 · query/key", "/gdbizweb/query/key",
                        MagicBoxLog.codeOf(keyJo), reasonOf(keyJo),
                        failureSummary(keyJo), "本轮不执行，下轮再试", false,
                        "appId=" + APP_ID, "query/key 成功并下发签名 key", reasonOf(keyJo));
                return null;
            }
            Object keyData = keyJo.opt("data");
            String key = keyData instanceof JSONObject ? ((JSONObject) keyData).optString("key", "") : String.valueOf(keyData);
            if (key == null || key.isEmpty() || "null".equals(key)) {
                MagicBoxLog.diagnose("冲鸭建会话 · query/key", "/gdbizweb/query/key",
                        "MISSING_KEY", "query/key 响应缺签名 key", failureSummary(keyJo),
                        "本轮不执行，下轮再试", false,
                        "appId=" + APP_ID, "data 下发签名 key", "签名 key 为空（data 不记）");
                return null;
            }
            return new Session(uid, token, key);
        }
        catch (Throwable t) {
            Log.err(TAG, "newSession err:", t);
            return null;
        }
    }

    /**
     * gdbizweb 拒绝原因：响应没有 resultCode，只有 code/sub_code/sub_msg/msg，
     * 通用 readableReason 读不到 sub_msg；sub_code/sub_msg 都缺时退到 msg，
     * 再缺退到通用文案。只拼码和文案，不带 data。
     */
    static String reasonOf(JSONObject jo) {
        if (jo == null) {
            return "无响应（网络或服务端未返回）";
        }
        String code = jo.optString("sub_code", "").trim();
        String msg = jo.optString("sub_msg", "").trim();
        String reason = code.isEmpty() ? msg : (msg.isEmpty() ? code : code + " " + msg);
        if (!reason.isEmpty()) {
            return reason;
        }
        String plain = jo.optString("msg", "").trim();
        return plain.isEmpty() ? MagicBoxLog.messageOf(jo) : plain;
    }


    /**
     * 建会话失败只记码和文案，绝不记 data（2026-12-18）：getToken/query-key 的
     * data 里就是 token 和签名 key，整包进日志等于把凭据写进运行日志；
     * 签名 key 的键名没样本证实，靠脱敏名单兜不住，不记 data 才关得死。
     */
    private static String failureSummary(JSONObject jo) {
        if (jo == null) return "无响应";
        StringBuilder sb = new StringBuilder();
        for (String key : new String[]{"success", "code", "errorCode", "resultCode",
                "msg", "message", "errorMsg", "errorMessage", "desc"}) {
            if (jo.has(key) && !jo.isNull(key)) {
                String v = String.valueOf(jo.opt(key));
                if (v.length() > 80) v = v.substring(0, 80) + "…";
                sb.append(sb.length() == 0 ? "" : " ").append(key).append('=').append(v);
            }
        }
        return sb.length() == 0 ? "响应无码和文案（data 不记）" : sb.toString();
    }

    /** 签名 GET（返回原始响应字符串，调用方解析；余额查询用） */
    public static String getRaw(Session session, String path) throws Exception {
        return httpRequest("GET", path, null, session.uid, session.token, session.key, true);
    }

    /** 签名 POST（返回原始响应字符串，调用方解析；任务列表用——样本存档要原文） */
    public static String postRaw(Session session, String path, JSONObject body) throws Exception {
        return httpRequest("POST", path, body, session.uid, session.token, session.key, true);
    }

    /** 签名 POST + authCode 请求头（返回原始响应字符串；报名专用） */
    public static String postRaw(Session session, String path, JSONObject body, String authCode) throws Exception {
        return httpRequest("POST", path, body, session.uid, session.token, session.key, true, authCode);
    }

    /** 不签名 POST（返回原始响应字符串；保留作实验路径，当前报名已改回签名路径） */
    public static String postRawUnsigned(Session session, String path, JSONObject body) throws Exception {
        return httpRequest("POST", path, body, session.uid, session.token, null, false);
    }

    /** 签名 GET（解析为 JSONObject；签到类接口用） */
    public static JSONObject get(Session session, String path) throws Exception {
        return new JSONObject(getRaw(session, path));
    }

    /** 签名 POST（解析为 JSONObject；签到类接口用） */
    public static JSONObject post(Session session, String path, JSONObject body) throws Exception {
        return new JSONObject(postRaw(session, path, body));
    }

    /** 拉任务列表：POST /gdbizweb/task/list/query，body {taskCenId, sceneId} */
    public static String queryTaskList(Session session) throws Exception {
        JSONObject body = new JSONObject();
        body.put("taskCenId", TASK_CEN_ID);
        body.put("sceneId", SCENE_ID);
        return postRaw(session, "/gdbizweb/task/list/query?" + COMMON_QUERY, body);
    }

    /**
     * 报名：POST /gdbizweb/task/signup/V2，authCode 每次现取（抓包实证三次报名用了三个不同的
     * authCode，不能复用会话建好时的那个）；body 原样照抄抓包（needSignUp 取任务字段，
     * type 取 taskType，acType 为空串）。
     */
    public static String signup(Session session, JSONObject task) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(APP_ID);
        if (authCode == null || authCode.isEmpty()) {
            MagicBoxLog.runtime("冲鸭任务报名取 authCode 失败，本次不报名");
            return null;
        }
        // authCode 是秘密：长度与首尾片段也不进任何日志（2026-12-22 合规），过程只记已现取
        MagicBoxLog.runtime("冲鸭任务报名 authCode 已现取（码不记日志）");
        JSONObject body = new JSONObject();
        body.put("needSignUp", task.optBoolean("needSignUp", false));
        body.put("taskId", task.optString("taskId", ""));
        body.put("taskName", task.optString("taskName", ""));
        body.put("type", task.optString("taskType", ""));
        body.put("taskCenId", TASK_CEN_ID);
        body.put("sceneId", SCENE_ID);
        body.put("acType", "");
        // 报名走签名路径，并把本次现取的 authCode 以请求头 authCode 发出去（与手动抓包一致；
        // 0.1836 缺这个头报 90910，0.1838 去签名仍缺这个头报 90909）
        return postRaw(session, "/gdbizweb/task/signup/V2?" + COMMON_QUERY + "&authCode=" + authCode, body, authCode);
    }

    /** 查单个任务状态：POST /gdbizweb/task/status/query，body {taskId, taskRecordId, taskCenId, sceneId} */
    public static JSONObject status(Session session, String taskId, String taskRecordId) throws Exception {
        JSONObject body = new JSONObject();
        body.put("taskId", taskId);
        body.put("taskRecordId", taskRecordId);
        body.put("taskCenId", TASK_CEN_ID);
        body.put("sceneId", SCENE_ID);
        return new JSONObject(postRaw(session, "/gdbizweb/task/status/query?" + COMMON_QUERY, body));
    }

    /** 充值金余额：签名 GET /gdbizweb/recharge/query/balance（无参数），data.balance 为余额 */
    public static JSONObject balance(Session session) throws Exception {
        return new JSONObject(getRaw(session, "/gdbizweb/recharge/query/balance?" + COMMON_QUERY));
    }

    private static String httpRequest(String method, String path, JSONObject body,
                                      String uid, String token, String key, boolean signed) throws Exception {
        return httpRequest(method, path, body, uid, token, key, signed, null);
    }

    private static String httpRequest(String method, String path, JSONObject body,
                                      String uid, String token, String key, boolean signed, String authCode) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        conn.setRequestMethod(method);
        // 防外部网关挂起冻结任务线程（GameTask 同款约束）
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(15_000);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("User-Agent", getUA());
        if (uid != null) {
            if (signed) {
                signHeaders(conn, uid, token, key);
            } else {
                // 不签名：只发 userId + authorization（与小程序 my.httpRequest 的头一致）
                conn.setRequestProperty("userId", uid);
                conn.setRequestProperty("authorization", token);
            }
        }
        if (authCode != null) {
            // 报名专用：authCode 既在 URL query 里，也要以请求头单独发一份（手动抓包实证）
            conn.setRequestProperty("authCode", authCode);
        }
        if (body != null) {
            conn.setDoOutput(true);
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body.toString());
            }
        }
        int respCode = conn.getResponseCode();
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                respCode >= 200 && respCode <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line);
            }
        } finally {
            conn.disconnect();
        }
        return text.toString();
    }

    /** 签名头五件套：userId + authorization + timestamp + nonce + sign（md5 拼串） */
    private static HttpURLConnection signHeaders(HttpURLConnection conn, String uid, String token, String key) {
        String ts = String.valueOf(System.currentTimeMillis());
        String nonce = randomStr(16);
        String sign = md5("timestamp=" + ts + "&nonce=" + nonce + "&" + key);
        conn.setRequestProperty("userId", uid);
        conn.setRequestProperty("authorization", token);
        conn.setRequestProperty("timestamp", ts);
        conn.setRequestProperty("nonce", nonce);
        conn.setRequestProperty("sign", sign);
        return conn;
    }

    private static String randomStr(int len) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        Random random = new Random();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String getUA() {
        String systemUa = System.getProperty("http.agent");
        if (systemUa == null || systemUa.isEmpty()) {
            systemUa = "Mozilla/5.0 (Linux; Android 13)";
        }
        String alipayVer = String.valueOf(ApplicationHook.getAlipayVersion());
        return systemUa + " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + alipayVer + ") AlipayClient/" + alipayVer;
    }
}
