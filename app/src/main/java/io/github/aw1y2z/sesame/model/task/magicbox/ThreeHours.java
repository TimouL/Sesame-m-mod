package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import io.github.aw1y2z.sesame.hook.AlipayMiniMarkHelper;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 3小时公益（2026-12-11 原样移植自 XR 3小时公益.js，24 个函数）。
 *
 * <p>authCode 登录 3hours.taobao.com（csr 头 + Cookie 维护 + c_csrf 刷新），
 * 依次：热议投票/分享/评论、机会任务（心愿助力/天天正能量/捐步）、
 * 爱豆任务（收藏任务/益起读/无屏阅读）、写回复/推荐回复、戳一戳、
 * 派对（捐赠/收爱能/加入/偷爱能）、收取爱能、心愿完成、捐赠健康能量。
 *
 * <p>适配（用户 2026-12-11 定）：XR 宿主 AI 接口 mod 没有，改通用
 * OpenAI 兼容协议——接口地址/模型/Key 三个配置项，地址自动补
 * /chat/completions，响应兼容 choices 与 content 两种形态，没填 Key
 * 时评论与写回复跳过。益起读的百度 TTS + OSS 上传用 HttpURLConnection
 * 复刻。无屏阅读的 15 分钟定时提交用进程内定时器 + 本地文件存会话，
 * 下轮到点也能补交（XR 两条路都有）。TaskRecord 当日标记对应 Status。
 *
 * <p>日志口径（2026-12-22 合规改造，只改日志不改任务逻辑/参数/请求/开关）：
 * 每个内部任务一行带面包屑的最终结果（MagicBoxLog.task/fail，同键只算一次，
 * 跳过原因进明细不再拆键）；过程判断/逐次循环只进运行；原始返回与解析失败
 * 整包只进诊断/样本，不进专项；请求层失败材料（HTTP 状态/解析失败/异常）
 * 暂存，交调用方定论时一并进长诊断。收益只认成功回包里带回的金额
 * （公益时/爱能/爱豆），页面或配置里预告的金额只写明细、不计收益；
 * 公益时带小数时按「公益时×100」缩放计入汇总（整数按原单位），
 * 待实包确认形态后可统一。成功但回包数据不全记待处理不报完成；
 * 服务端业务拒绝文案未实证，失败暂全按非预期交诊断（加入派对无社区
 * 201 是已实证预期状态，记跳过不进异常）。登录回包带会话标识，
 * 不进诊断/样本；标识类参数（心愿/问题/回复/书/用户/社区等）不进日志。
 */
public class ThreeHours {

    private static final String APP_ID = "2019052265312523";
    private static final String BASE = "https://m.3hours.taobao.com";
    private static final String BASE_WWW = "https://3hours.taobao.com";
    private static final Random RANDOM = new Random();
    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "threehours-timer");
                t.setDaemon(true);
                return t;
            });

    private final String ttsUrl;

    private String sid = "";
    private String csrf = "";
    private final Map<String, String> cookies = new LinkedHashMap<>();

    /** 请求层最近一次失败材料：调用方出最终行时交诊断，原始返回不进专项。 */
    private String lastReqApi = "";
    private String lastReqCode = "";
    private String lastReqMsg = "";
    private String lastReqRaw = "";

    /** 登录失败材料（回包带会话标识，原始返回不记录，只留码与文案）。 */
    private String loginFailStage = "";
    private String loginFailApi = "";
    private String loginFailCode = "";
    private String loginFailMsg = "";

    /** 派对偷爱能整段聚合：一计数一行，逐次只进运行。 */
    private int stealAttempts;
    private int stealOk;
    private double stealTotal;
    private boolean stealQueryOk;
    private JSONObject stealFailJo;
    private JSONObject stealUnconfirmedJo;

    public ThreeHours(String ttsUrl) {
        this.ttsUrl = ttsUrl == null || ttsUrl.trim().isEmpty()
                ? "https://fanyi.baidu.com/gettts?lan=zh&text={text}&spd=3&source=web"
                : ttsUrl.trim();
    }

    /** 异常的人话说明，直接写进最终行/运行行；完整堆栈照旧走 Log.err。 */
    private static String describe(Throwable t) {
        String msg = t.getMessage();
        String text = t.getClass().getSimpleName()
                + (msg == null || msg.trim().isEmpty() ? "" : "：" + msg.trim());
        return text.length() > 140 ? text.substring(0, 140) + "…" : text;
    }

    private void stashReqFail(String api, String code, String msg, String raw) {
        lastReqApi = api == null ? "" : api;
        lastReqCode = code;
        lastReqMsg = msg;
        lastReqRaw = raw == null ? "" : raw;
    }

    /**
     * 内部任务失败定论：专项一行最终结果 + 长诊断（原始返回只经诊断进异常）。
     * jo 为空时用请求层暂存材料（HTTP/解析/异常），对不上接口就记空回包。
     * 服务端业务拒绝文案未实证，暂全按非预期交诊断。
     */
    private void failTask(String key, String display, String stage, String api,
                          JSONObject jo, String decision, String params) {
        if (jo != null) {
            if (!success(jo)) {
                MagicBoxLog.success(jo);
            }
            MagicBoxLog.failRaw(key, display, stage, api, MagicBoxLog.codeOf(jo),
                    reason(jo), jo.toString(), decision, false, params);
        } else if (api.equals(lastReqApi) && !lastReqCode.isEmpty()) {
            MagicBoxLog.failRaw(key, display, stage, api, lastReqCode,
                    lastReqMsg, lastReqRaw, decision, false, params);
        } else {
            MagicBoxLog.failRaw(key, display, stage, api, "EMPTY_RESPONSE",
                    "没回包", "", decision, false, params);
        }
    }

    /** 成功但数据不全/未确认：记待处理不报完成，原始回包走样本留档。 */
    private void pendingTask(String key, String display, String detail, JSONObject jo) {
        MagicBoxLog.task(key, display, Log.Bucket.PENDING, detail);
        if (jo != null) {
            MagicBoxLog.sample(display + "未确认", jo.toString());
        }
    }

    private void skipTask(String key, String display, String detail) {
        MagicBoxLog.task(key, display, Log.Bucket.SKIPPED, detail);
    }

    /** 收益只认成功回包带回的金额；小数按「币种×100」缩放，整数按原单位。 */
    private static void reward(String currency, Object value) {
        double d = num(value);
        if (!Double.isFinite(d) || d <= 0) {
            return;
        }
        if (d == Math.rint(d)) {
            Log.addReward(currency, (long) d);
        } else {
            Log.addReward(currency + "×100", Math.round(d * 100));
        }
    }

    /** 金额明细：回包没带金额就明说，不写 undefined。 */
    private static String amountText(Object value, String unit) {
        return value == null || value == JSONObject.NULL
                ? "（回包没带金额）" : "+" + value + unit;
    }

    private JSONObject parse(String text, String label) {
        if (text == null || text.isEmpty()) {
            stashReqFail(label, "EMPTY_RESPONSE", "回包为空", "");
            return null;
        }
        try {
            return new JSONObject(text);
        } catch (Throwable t) {
            stashReqFail(label, "PARSE_FAILED", "响应解析失败", text);
            MagicBoxLog.runtime("响应解析失败[" + label + "]，原始返回交诊断");
            return null;
        }
    }

    private static boolean success(JSONObject jo) {
        return jo != null && jo.optBoolean("success", false);
    }

    /** 服务端文案（只取 code/msg，不打整包）：失败行要能看出服务端说了什么。 */
    private static String reason(JSONObject jo) {
        if (jo == null) {
            return "没回包";
        }
        if (jo.optBoolean("success", false)) {
            return "服务端说成功但数据不全";
        }
        String msg = jo.optString("msg", jo.optString("message", ""))
                .replaceAll("\\s+", " ").trim();
        if (msg.length() > 120) {
            msg = msg.substring(0, 120) + "…";
        }
        String code = jo.optString("code", "");
        if (code.isEmpty() && msg.isEmpty()) {
            return "服务端说失败（没带文案）";
        }
        return "服务端回" + (code.isEmpty() ? "" : " " + code) + (msg.isEmpty() ? "" : " " + msg);
    }

    private static boolean hasValue(Object v) {
        if (v == null || v == JSONObject.NULL) {
            return false;
        }
        if (v instanceof String) {
            return !((String) v).trim().isEmpty();
        }
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return Double.isFinite(d) && d > 0;
        }
        return false;
    }

    private static double num(Object v) {
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (Throwable t) {
            return Double.NaN;
        }
    }

    private static String str(Object v) {
        return v == null || v == JSONObject.NULL ? "undefined" : String.valueOf(v);
    }

    private static JSONObject dataOf(JSONObject jo) {
        return jo == null ? null : jo.optJSONObject("data");
    }

    private static JSONArray arrOf(JSONObject jo, String key) {
        JSONArray a = jo == null ? null : jo.optJSONArray(key);
        return a == null ? new JSONArray() : a;
    }

    private static List<JSONObject> toList(JSONArray array) {
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o != null) {
                list.add(o);
            }
        }
        return list;
    }

    private static <T> T pick(List<T> list) {
        return list.get(RANDOM.nextInt(list.size()));
    }

    private Map<String, String> headers() {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Accept-Charset", "UTF-8");
        h.put("Content-Type", "application/json");
        h.put("x-release-type", "ONLINE");
        h.put("accept", "application/json, text/plain, */*");
        h.put("csr-account-v2", "true");
        h.put("csr-front-v", "1.4.7");
        h.put("csr-token", sid);
        h.put("csr-csrf", csrf);
        String miniMark = "";
        try {
            miniMark = AlipayMiniMarkHelper.getAlipayMiniMark(APP_ID, "0.2.2606251504.37");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        h.put("alipayMiniMark", miniMark == null ? "" : miniMark);
        String ua = System.getProperty("http.agent");
        h.put("User-Agent", ua == null ? "" : ua);
        if (!cookies.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : cookies.entrySet()) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(e.getKey()).append("=").append(e.getValue());
            }
            h.put("Cookie", sb.toString());
        }
        return h;
    }

    private static class Resp {
        int status;
        String body;
        List<String> setCookies = new ArrayList<>();
        Map<String, List<String>> headers = new LinkedHashMap<>();
    }

    private Resp exchange(String method, String url, String body,
                          Map<String, String> headers) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(false);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            conn.setRequestProperty(e.getKey(), e.getValue());
        }
        if (body != null) {
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        Resp resp = new Resp();
        resp.status = conn.getResponseCode();
        resp.headers.putAll(conn.getHeaderFields());
        for (Map.Entry<String, List<String>> e : resp.headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("Set-Cookie")) {
                resp.setCookies.addAll(e.getValue());
            }
        }
        InputStream in = resp.status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        resp.body = in == null ? "" : new String(readAll(in), StandardCharsets.UTF_8);
        conn.disconnect();
        return resp;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    /** XR u()：统一请求（query 拼 p_csrf/渠道、Cookie 与 c_csrf 维护、状态检查、间隔）。 */
    private JSONObject request(String method, String base, String path, JSONObject body,
                               JSONObject query, boolean addChannel) {
        JSONObject q = new JSONObject();
        try {
            if (query != null) {
                JSONArray names = query.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        q.put(names.getString(i), query.get(names.getString(i)));
                    }
                }
            }
            if (!csrf.isEmpty()) {
                q.put("p_csrf", csrf);
            }
            if (addChannel && !q.has("threehours-from-channel")) {
                q.put("threehours-from-channel", "renwu");
            }
            StringBuilder url = new StringBuilder(base).append(path);
            JSONArray names = q.names();
            if (names != null && names.length() > 0) {
                url.append("?");
                for (int i = 0; i < names.length(); i++) {
                    if (i > 0) {
                        url.append("&");
                    }
                    String k = names.getString(i);
                    url.append(URLEncoder.encode(k, "UTF-8")).append("=")
                            .append(URLEncoder.encode(String.valueOf(q.get(k)), "UTF-8"));
                }
            }
            Resp resp = exchange(method, url.toString(),
                    body == null ? null : body.toString(), headers());
            for (String setCookie : resp.setCookies) {
                String first = setCookie.split(";", 2)[0];
                int eq = first.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = first.substring(0, eq).trim();
                String value = first.substring(eq + 1);
                if (setCookie.matches("(?i).*;\\s*max-age\\s*=\\s*0(?:;|$).*")) {
                    cookies.remove(name);
                } else {
                    cookies.put(name, value);
                }
            }
            for (Map.Entry<String, List<String>> e : resp.headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase("c_csrf")) {
                    for (String v : e.getValue()) {
                        if (v != null && !v.isEmpty()) {
                            csrf = v;
                        }
                    }
                }
            }
            if (resp.status < 200 || resp.status >= 300) {
                stashReqFail(path, "HTTP_" + resp.status,
                        "请求失败（HTTP " + resp.status + "）", resp.body);
                MagicBoxLog.runtime("请求失败: " + path + " (" + resp.status
                        + ")，原始返回交诊断");
                return null;
            }
            Thread.sleep(1200);
            return parse(resp.body, path);
        } catch (Throwable t) {
            stashReqFail(path, "EXCEPTION", "请求异常（" + describe(t) + "）", "");
            MagicBoxLog.runtime("请求异常: " + path + "（" + describe(t) + "）");
            Log.err("ThreeHours", path + " err:", t);
            return null;
        }
    }

    private JSONObject get(String path, JSONObject query, boolean addChannel) {
        return request("GET", BASE, path, null, query, addChannel);
    }

    private JSONObject get(String path, JSONObject query, boolean addChannel, String base) {
        return request("GET", base, path, null, query, addChannel);
    }

    private JSONObject post(String path, JSONObject body, boolean addChannel) {
        return request("POST", BASE, path, body, new JSONObject(), addChannel);
    }

    private JSONObject post(String path, JSONObject body, boolean addChannel, String base) {
        return request("POST", base, path, body, new JSONObject(), addChannel);
    }

    /** XR z()：GET + market 渠道。 */
    private JSONObject getMarket(String path, JSONObject query) {
        JSONObject q = query == null ? new JSONObject() : query;
        try {
            q.put("threehours-from-channel", "market");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return get(path, q, true);
    }

    private JSONObject getMarket(String path, JSONObject query, String base) {
        JSONObject q = query == null ? new JSONObject() : query;
        try {
            q.put("threehours-from-channel", "market");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return get(path, q, true, base);
    }

    /** XR A()：POST + market 渠道。 */
    private JSONObject postMarket(String path, JSONObject body) {
        JSONObject q = new JSONObject();
        try {
            q.put("threehours-from-channel", "market");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return request("POST", BASE, path, body, q, true);
    }

    private JSONObject postMarket(String path, JSONObject body, String base) {
        JSONObject q = new JSONObject();
        try {
            q.put("threehours-from-channel", "market");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return request("POST", base, path, body, q, true);
    }

    private static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < kv.length; i += 2) {
                o.put(String.valueOf(kv[i]), kv[i + 1] == null ? JSONObject.NULL : kv[i + 1]);
            }
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return o;
    }

    private void loginFail(String stage, String api, JSONObject jo, String fallbackMsg) {
        loginFailStage = stage;
        loginFailApi = api;
        if (jo != null) {
            if (!success(jo)) {
                MagicBoxLog.success(jo);
            }
            loginFailCode = MagicBoxLog.codeOf(jo);
            loginFailMsg = reason(jo);
        } else if (api.equals(lastReqApi) && !lastReqCode.isEmpty()) {
            loginFailCode = lastReqCode;
            loginFailMsg = lastReqMsg;
        } else {
            loginFailCode = "EMPTY_RESPONSE";
            loginFailMsg = fallbackMsg;
        }
        MagicBoxLog.runtime(stage + "失败：" + loginFailMsg);
    }

    /** XR fa()：登录。失败材料暂存，run 出一行最终结果（回包不进日志）。 */
    private boolean login() {
        String authCode = AuthCodeHelper.getAuthCode(APP_ID);
        if (authCode == null || authCode.isEmpty()) {
            loginFailStage = "3小时登录 · 取登录授权";
            loginFailApi = "authCode";
            loginFailCode = "AUTH_CODE_EMPTY";
            loginFailMsg = "未获取到登录授权";
            MagicBoxLog.runtime("未获取到登录授权");
            return false;
        }
        JSONObject jo = post("/user/v2/login",
                obj("authCode", authCode, "namespace", 50), false, BASE_WWW);
        if (!success(jo)) {
            loginFail("3小时登录 · 登录", "/user/v2/login", jo, "登录没回包");
            return false;
        }
        JSONObject data = dataOf(jo);
        sid = data == null ? "" : data.optString("sid", "");
        csrf = data == null ? "" : data.optString("token", "");
        if (sid.isEmpty()) {
            loginFailStage = "3小时登录 · 登录";
            loginFailApi = "/user/v2/login";
            loginFailCode = "SID_MISSING";
            loginFailMsg = "登录未返回 SID";
            MagicBoxLog.runtime("登录未返回 SID");
            return false;
        }
        if (csrf.isEmpty()) {
            JSONObject refresh = get("/user/v2/refreshCsrf", new JSONObject(), true);
            JSONObject rd = dataOf(refresh);
            String token = rd == null ? "" : rd.optString("csrfToken", "");
            if (!token.isEmpty()) {
                csrf = token;
            }
        }
        if (!csrf.isEmpty()) {
            JSONObject index = get("/user/userIndex", new JSONObject(), true);
            if (!success(index)) {
                loginFail("3小时登录 · 登录后查首页", "/user/userIndex", index,
                        "登录后查首页没回包");
                return false;
            }
            return true;
        }
        loginFailStage = "3小时登录 · 刷新 CSRF";
        loginFailApi = "/user/v2/refreshCsrf";
        loginFailCode = "CSRF_MISSING";
        loginFailMsg = "未获取到 CSRF";
        MagicBoxLog.runtime("未获取到 CSRF");
        return false;
    }

    /**
     * XR ha() 的通用版：OpenAI 兼容 chat/completions。
     * 地址自动补全（…/v1 → …/v1/chat/completions；已含 chat/completions 原样）；
     * 响应兼容 choices[0].message.content 与 XR 宿主的 content 形态。
     * 没填 Key 返回空串（上层跳过）。
     */
    private String aiGenerate(String prompt, double temperature, double topP) {
        // 文本生成统一走 AI答配置（不进题库）；AI 不通返回空串，上层跳过评论/回复其余照跑
        String r = io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.generateText(prompt, temperature, topP);
        return r == null ? "" : r.trim();
    }

    /**
     * AI 正文长度收口：目标长度在 80–130 内随机取、与上一条不一样（上一条长度存当日标记），
     * 超长按句号往前断、不截半句。服务端字数上限未抠到，130 是提示词原上限。
     */
    private String fitLength(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int last = Status.getIntFlagToday("threeHours::lastTextLength");
        int target;
        do {
            target = 80 + RANDOM.nextInt(51);
        } while (target == last);
        String out = text;
        if (out.length() > target) {
            int cut = -1;
            for (int i = target - 1; i >= 20; i--) {
                char c = out.charAt(i);
                if (c == '。' || c == '！' || c == '？' || c == '…' || c == '\n') {
                    cut = i + 1;
                    break;
                }
            }
            out = cut > 0 ? out.substring(0, cut) : out.substring(0, target);
        }
        Status.setIntFlagToday("threeHours::lastTextLength", out.length());
        return out;
    }

    private static int remaining(JSONObject task) {
        double target = num(task == null ? null : task.opt("targetValue"));
        double process = num(task == null ? null : task.opt("processValue"));
        if (Double.isFinite(target) && Double.isFinite(process)) {
            return (int) Math.max(target - process, 0);
        }
        return 1;
    }

    /** XR ja()：初始化心愿。 */
    private void initWish() {
        JSONObject jo = postMarket("/udc/wish/choose", new JSONObject(), BASE_WWW);
        if (!success(jo)) {
            failTask("初始化心愿", "初始化心愿", "初始化心愿 · 选心愿",
                    "/udc/wish/choose", jo, "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject data = dataOf(jo);
        JSONObject wish = data == null ? null : data.optJSONObject("wishResponse");
        String name = null;
        if (wish != null) {
            JSONObject material = wish.optJSONObject("wishMaterial");
            // 只写心愿名，wishId 是标识不进日志
            name = material == null ? null : material.optString("wishItemName", null);
        }
        MagicBoxLog.task("初始化心愿", Log.Bucket.SUCCESS,
                name == null ? "" : "[" + name + "]");
    }

    /** XR ka()：心愿完成检查。 */
    private void checkWish() {
        JSONObject jo = getMarket("/udc/wish/current", new JSONObject(), BASE_WWW);
        if (!success(jo)) {
            failTask("心愿查询", "心愿查询", "心愿查询 · 查当前心愿",
                    "/udc/wish/current", jo, "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject data = dataOf(jo);
        Object currentWish = data == null ? null : data.opt("currentWish");
        if (Boolean.FALSE.equals(currentWish)) {
            initWish();
            return;
        }
        if (!Boolean.TRUE.equals(currentWish)) {
            pendingTask("心愿查询", "心愿查询",
                    "回包 currentWish 不是真也不是假，判不了有没有心愿", jo);
            return;
        }
        JSONObject space = postMarket("/love_energy/space/index", new JSONObject());
        if (!success(space)) {
            failTask("完成心愿", "完成心愿", "完成心愿 · 查心愿进度",
                    "/love_energy/space/index", space,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject spaceData = dataOf(space);
        JSONObject wishInfo = spaceData == null ? null : spaceData.optJSONObject("wishInfo");
        double target = num(wishInfo == null ? null : wishInfo.opt("targetValue"));
        double process = num(wishInfo == null ? null : wishInfo.opt("processValue"));
        boolean done = !(!Double.isFinite(target) || !Double.isFinite(process)
                || target <= 0 || process < target);
        if (!done) {
            // 心愿还没攒满是条件不满足：记跳过，记待处理会让入口天天部分完成
            skipTask("完成心愿", "完成心愿", "还没攒满");
            return;
        }
        Object wishId = data.opt("wishId");
        JSONObject beneficiary = null;
        if (wishInfo != null && hasValue(wishInfo.opt("id"))
                && String.valueOf(wishInfo.opt("id")).equals(String.valueOf(wishId))) {
            JSONObject list = getMarket("/udc/wish/beneficiary",
                    obj("wishId", wishId, "pageIndex", 1, "pageSize", 30), BASE_WWW);
            if (!success(list)) {
                MagicBoxLog.runtime("完成心愿受助人查询失败：" + reason(list));
            }
            if (success(list)) {
                JSONObject ld = dataOf(list);
                JSONObject page = ld == null ? null
                        : ld.optJSONObject("beneficiarySecondResponsePage");
                JSONArray items = page == null ? null : page.optJSONArray("list");
                if (items != null) {
                    for (JSONObject item : toList(items)) {
                        if (hasValue(item.opt("secondBeneficiaryId"))) {
                            beneficiary = item;
                            break;
                        }
                    }
                }
            }
        }
        if (beneficiary == null) {
            // 攒满了却查不到受助人：这一步没做成，不是没得做
            MagicBoxLog.task("完成心愿", Log.Bucket.PENDING, "攒满了却查不到受助人");
            return;
        }
        JSONObject finish = postMarket("/udc/wish/finish",
                obj("wishId", wishId,
                        "secondBeneficiaryId", beneficiary.opt("secondBeneficiaryId")),
                BASE_WWW);
        if (!success(finish)) {
            failTask("完成心愿", "完成心愿", "完成心愿 · 完成心愿",
                    "/udc/wish/finish", finish, "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject fd = dataOf(finish);
        Object consume = fd == null ? null : fd.opt("consumeValue");
        MagicBoxLog.task("完成心愿", Log.Bucket.SUCCESS,
                consume == null || consume == JSONObject.NULL ? "" : "消耗" + consume);
        initWish();
    }

    /** XR na()：派对偷爱能（单个事件组）。 */
    private boolean stealFromGroup(JSONObject group, Set<String> seen) {
        if (group == null) {
            return false;
        }
        String type = group.optString("eventGroupType", "");
        if (!"init_area_info".equals(type) && !"flush_stage_area_info".equals(type)) {
            return false;
        }
        JSONArray events = group.optJSONArray("events");
        if (events == null) {
            return false;
        }
        for (JSONObject event : toList(events)) {
            if (!"init_stage_area_bean_info".equals(event.optString("eventType", ""))) {
                continue;
            }
            JSONObject ctx = event.optJSONObject("contextParam");
            JSONArray beans = ctx == null ? new JSONArray() : arrOf(ctx, "loveBeans");
            for (JSONObject bean : toList(beans)) {
                Object userId = bean.opt("userId");
                if (!bean.optBoolean("canBeStolen", false) || !hasValue(userId)) {
                    continue;
                }
                String id = String.valueOf(userId);
                if (seen.contains(id)) {
                    continue;
                }
                seen.add(id);
                stealAttempts++;
                JSONObject jo = postMarket("/love_energy/energy/party_batch_steal",
                        obj("leftLoveEnergyBallNum", 5, "beStealUserId", userId));
                JSONObject data = dataOf(jo);
                if (success(jo) && data != null) {
                    stealOk++;
                    double gained = num(data.opt("loveEnergyValue"));
                    if (Double.isFinite(gained) && gained > 0) {
                        stealTotal += gained;
                    }
                    MagicBoxLog.runtime("派对偷爱能"
                            + amountText(data.opt("loveEnergyValue"), "爱能"));
                    if (data.optBoolean("isStealNumUpLimit", false)) {
                        return true;
                    }
                } else if (success(jo)) {
                    stealUnconfirmedJo = jo;
                    MagicBoxLog.runtime("派对偷爱能回包没数据，偷没偷到没确认");
                } else {
                    stealFailJo = jo;
                    MagicBoxLog.runtime("派对偷爱能失败：" + reason(jo));
                }
            }
            return false;
        }
        return false;
    }

    private boolean stealFromGroups(JSONArray groups, Set<String> seen) {
        if (groups == null) {
            return false;
        }
        for (JSONObject group : toList(groups)) {
            if (stealFromGroup(group, seen)) {
                return true;
            }
        }
        return false;
    }

    /** XR la()：拉派对互动信息偷爱能，最多重试 3 次。 */
    private void partySteal(Set<String> seen, int retries) {
        JSONObject jo = getMarket("/love_energy/community/party_interaction_info",
                obj("inviteToken", "timestamp", "neighborhoodCode", "",
                        "inviterId", "", "projectCode", "null"));
        if (!success(jo)) {
            // 重试也走这里，同键覆盖不重复计数；偷爱能整段在 partySection 末尾定论
            failTask("派对互动查询", "派对互动查询", "派对偷爱能 · 查派对互动",
                    "/love_energy/community/party_interaction_info", jo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        stealQueryOk = true;
        JSONObject data = dataOf(jo);
        JSONArray groups = data == null ? null : data.optJSONArray("eventGroups");
        if (!stealFromGroups(groups, seen) && retries > 0) {
            partySteal(seen, retries - 1);
        }
    }

    /** XR oa()：分享得公益时。 */
    private void sharePage(String name, Object opportunityId, String opportunityType) {
        JSONObject jo = postMarket("/user_action/share_page",
                obj("opportunityId", opportunityId, "opportunityType", opportunityType,
                        "opportunityName", name));
        if (success(jo)) {
            JSONObject data = dataOf(jo);
            Object amount = data == null ? null : data.opt("charityTimeHour");
            reward("公益时", amount);
            MagicBoxLog.task(name, Log.Bucket.SUCCESS, amountText(amount, "公益时"));
        } else {
            failTask(name, name, name + " · 分享页面", "/user_action/share_page",
                    jo, "本轮停这一步，下轮再试", "标识参数不记录");
        }
    }

    /** XR pa()：音频上传 OSS，返回链接。 */
    private String uploadAudio(String base64Audio) {
        if (base64Audio == null || base64Audio.isEmpty()) {
            return null;
        }
        JSONObject jo = get("/wow/getOssInfo", obj("dir", "e_read/voice", "suffix", ".mp3"),
                false, BASE_WWW);
        JSONObject data = dataOf(jo);
        if (data == null || data.optString("accessId", "").isEmpty()
                || data.optString("key", "").isEmpty()) {
            // 上传凭证类回包不进日志，只记人话原因
            MagicBoxLog.runtime("音频上传凭证没拿到：" + reason(jo));
            return null;
        }
        String host = String.valueOf(data.opt("host"))
                .replaceFirst("^//", "https://").replaceFirst("/?$", "/");
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder rand = new StringBuilder();
        for (int i = 0; i < 23; i++) {
            rand.append(chars.charAt(RANDOM.nextInt(36)));
        }
        try {
            String boundary = "----ThreeHours" + System.currentTimeMillis();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("OSSAccessKeyId", data.optString("accessId", ""));
            fields.put("signature", data.optString("signature", ""));
            fields.put("success_action_status", "200");
            fields.put("name", "test.audio");
            fields.put("key", data.optString("key", ""));
            fields.put("policy", data.optString("encPolicy", ""));
            for (Map.Entry<String, String> e : fields.entrySet()) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                        + e.getKey() + "\"\r\n\r\n" + e.getValue() + "\r\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary
                    + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                    + rand + ".mp3\"\r\nContent-Type: audio/mpeg\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            body.write(Base64.getDecoder().decode(base64Audio));
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            HttpURLConnection conn = (HttpURLConnection) new URL(host).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toByteArray());
            }
            int status = conn.getResponseCode();
            conn.disconnect();
            if (status != 200) {
                MagicBoxLog.runtime("音频上传失败(" + status + ")");
                return null;
            }
            return host + data.optString("key", "");
        } catch (Throwable t) {
            MagicBoxLog.runtime("音频上传失败：" + describe(t));
            Log.err("ThreeHours", "uploadAudio err:", t);
            return null;
        }
    }

    /** 益起读：分句合成语音并提交。 */
    private void eRead(JSONObject task) {
        double target = num(task.opt("targetValue"));
        double process = num(task.opt("processValue"));
        int need = process == 0 ? 5 : (int) (target - process);
        if (need <= 0) {
            skipTask("益起读", "益起读", "进度已满");
            return;
        }
        int needTotal = need;
        int submitted = 0;
        JSONObject donateFailJo = null;
        String subFailDetail = "";
        JSONObject subjects = get("/read/get_subject_text",
                obj("pageSize", 20, "pageIndex", 1, "topicCode", ""), false);
        JSONObject sd = dataOf(subjects);
        JSONArray list = sd == null ? null : sd.optJSONArray("list");
        if (list == null) {
            if (success(subjects)) {
                pendingTask("益起读", "益起读", "题单回包没带列表，判不了读哪本", subjects);
            } else {
                failTask("益起读", "益起读", "益起读 · 查题单", "/read/get_subject_text",
                        subjects, "本轮停这一步，下轮再试", "标识参数不记录");
            }
            return;
        }
        if (list.length() == 0) {
            skipTask("益起读", "益起读", "没有可读的书");
            return;
        }
        Set<String> doneBooks = new HashSet<>();
        JSONObject records = get("/read/donateRecord",
                obj("pageIndex", 1, "pageSize", 50), false);
        JSONObject rd = dataOf(records);
        JSONArray recordList = rd == null ? null : rd.optJSONArray("list");
        if (!success(records)) {
            MagicBoxLog.runtime("益起读捐赠记录查询失败：" + reason(records)
                    + "，已读记录判不了，照常读");
        }
        if (success(records) && recordList != null) {
            for (JSONObject record : toList(recordList)) {
                Object bookId = record.opt("bookId");
                if (bookId != null && bookId != JSONObject.NULL) {
                    doneBooks.add(String.valueOf(bookId));
                }
            }
        }
        for (JSONObject book : toList(list)) {
            if (need <= 0) {
                break;
            }
            Object bookId = book.opt("bookId");
            String content = book.optString("content", "");
            if (bookId == null || bookId == JSONObject.NULL || content.isEmpty()
                    || doneBooks.contains(String.valueOf(bookId))) {
                continue;
            }
            doneBooks.add(String.valueOf(bookId));
            List<String> chunks = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("[^。！？；!?;\\n]+[。！？；!?;\\n]?").matcher(content);
            while (m.find()) {
                String sentence = m.group();
                if (sentence.isEmpty()) {
                    continue;
                }
                if (current.length() + sentence.length() > 450 && current.length() > 0) {
                    chunks.add(current.toString());
                    current = new StringBuilder();
                }
                current.append(sentence);
            }
            if (current.length() > 0) {
                chunks.add(current.toString());
            }
            if (chunks.isEmpty()) {
                continue;
            }
            List<byte[]> audioParts = new ArrayList<>();
            boolean ttsFailed = false;
            for (String chunk : chunks) {
                try {
                    String url = ttsUrl.replace("{text}",
                            URLEncoder.encode(chunk, "UTF-8"));
                    Map<String, String> h = new LinkedHashMap<>();
                    h.put("Referer", "https://fanyi.baidu.com/");
                    String ua = System.getProperty("http.agent");
                    h.put("User-Agent", ua == null || ua.isEmpty() ? "Mozilla/5.0" : ua);
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    for (Map.Entry<String, String> e : h.entrySet()) {
                        conn.setRequestProperty(e.getKey(), e.getValue());
                    }
                    byte[] bytes = readAll(conn.getInputStream());
                    conn.disconnect();
                    String head = bytes.length >= 3
                            ? new String(bytes, 0, 3, StandardCharsets.ISO_8859_1) : "";
                    if (bytes.length < 1024 || (!head.startsWith("ID3")
                            && !(bytes.length > 1 && (bytes[0] & 0xFF) == 0xFF))) {
                        MagicBoxLog.runtime("文字转语音失败，原始返回走样本留档");
                        MagicBoxLog.sample("文字转语音失败",
                                new String(bytes, 0, Math.min(bytes.length, 200),
                                        StandardCharsets.UTF_8));
                        subFailDetail = "文字转语音没合成出音频";
                        ttsFailed = true;
                        break;
                    }
                    audioParts.add(bytes);
                    Thread.sleep(1200);
                } catch (Throwable t) {
                    MagicBoxLog.runtime("文字转语音失败：" + describe(t));
                    Log.err("ThreeHours", "tts err:", t);
                    subFailDetail = "文字转语音异常（" + describe(t) + "）";
                    ttsFailed = true;
                    break;
                }
            }
            if (ttsFailed) {
                continue;
            }
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            for (byte[] part : audioParts) {
                try {
                    all.write(part);
                } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            }
            String audioLink = uploadAudio(Base64.getEncoder().encodeToString(all.toByteArray()));
            if (audioLink == null) {
                subFailDetail = "音频上传没成";
                continue;
            }
            double minTime = num(book.opt("minTime"));
            int voiceTime = (int) Math.max(Math.ceil(content.length() / 4.3),
                    Double.isFinite(minTime) && minTime > 0 ? Math.ceil(minTime) : 1);
            JSONObject donate = post("/read/donate",
                    obj("teamId", null, "bookId", bookId, "voiceTime", voiceTime,
                            "projectId", null, "audioLink", audioLink,
                            "fromChannel", "LOVE_BEAN_SPACE"), false);
            if (success(donate)) {
                need--;
                submitted++;
                MagicBoxLog.runtime("益起读[" + book.optString("title", "") + "]已提交");
                try {
                    Thread.sleep(1200);
                } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            } else {
                donateFailJo = donate;
                subFailDetail = "提交没成，" + reason(donate);
                MagicBoxLog.runtime("益起读提交失败：" + reason(donate));
            }
        }
        // 整段一计数一行：交满才完成，交了一部分记待处理，一本没交上也待处理
        if (submitted > 0 && need <= 0) {
            MagicBoxLog.task("益起读", Log.Bucket.SUCCESS, "已提交" + submitted + "本");
        } else {
            String detail = submitted == 0
                    ? "一本没交上" + (subFailDetail.isEmpty()
                            ? "（书都读过或没有能读的）" : "：" + subFailDetail)
                    : "已提交" + submitted + "/" + needTotal + "本，还差" + need + "本"
                            + (subFailDetail.isEmpty() ? "" : "（" + subFailDetail + "）");
            MagicBoxLog.task("益起读", Log.Bucket.PENDING, detail);
            if (donateFailJo != null) {
                MagicBoxLog.diagnose("益起读 · 提交朗读", "/read/donate",
                        donateFailJo, "本轮停这一步，下轮再试", false, "标识参数不记录");
            }
        }
    }

    private File screenlessFile() {
        String uid = ApplicationHook.getUserId();
        File dir = new File(FileUtil.CONFIG_DIRECTORY_FILE, uid == null ? "" : uid);
        return new File(dir, "threehours-screenless.json");
    }

    private JSONObject loadScreenless() {
        try {
            File f = screenlessFile();
            if (!f.exists()) {
                return null;
            }
            return new JSONObject(new String(
                    java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return null;
        }
    }

    private void saveScreenless(String sessionId, long startMillis) {
        try {
            File f = screenlessFile();
            if (f.getParentFile() != null) {
                f.getParentFile().mkdirs();
            }
            java.nio.file.Files.write(f.toPath(),
                    obj("sessionId", sessionId, "startMillis", startMillis)
                            .toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    private void completeScreenless(String sessionId) {
        JSONObject jo = postMarket("/screenless-reading/session/complete",
                obj("sessionId", sessionId));
        JSONObject data = dataOf(jo);
        if (success(jo) && data != null && data.optBoolean("success", false)) {
            reward("公益时", data.opt("charityTime"));
            MagicBoxLog.task("无屏阅读", Log.Bucket.SUCCESS,
                    amountText(data.opt("charityTime"), "公益时"));
            Status.flagToday("无屏阅读完成");
        } else if (success(jo)) {
            pendingTask("无屏阅读", "无屏阅读",
                    "提交有响应但服务端未确认完成，下轮再补交", jo);
        } else {
            failTask("无屏阅读", "无屏阅读", "无屏阅读 · 提交会话",
                    "/screenless-reading/session/complete", jo,
                    "本轮停这一步，下轮再补交", "标识参数不记录");
        }
    }

    /** 无屏阅读：开始会话，15 分钟后定时提交（下轮到点也可补交）。 */
    private void screenlessReading() {
        if (Status.hasFlagToday("无屏阅读完成")) {
            skipTask("无屏阅读", "无屏阅读", "今日已完成");
            return;
        }
        JSONObject saved = loadScreenless();
        String sessionId = saved == null ? "" : saved.optString("sessionId", "");
        long startMillis = saved == null ? System.currentTimeMillis()
                : saved.optLong("startMillis", System.currentTimeMillis());
        if (sessionId.isEmpty()) {
            JSONObject jo = postMarket("/screenless-reading/session/start",
                    obj("durationMinutes", 15));
            JSONObject data = dataOf(jo);
            if (!success(jo)) {
                failTask("无屏阅读", "无屏阅读", "无屏阅读 · 开会话",
                        "/screenless-reading/session/start", jo,
                        "本轮停这一步，下轮再试", "时长分钟=15；标识参数不记录");
                return;
            }
            if (data == null) {
                pendingTask("无屏阅读", "无屏阅读", "开会话回包没数据，判不了开没开成", jo);
                return;
            }
            sessionId = data.optString("sessionId", "");
            startMillis = System.currentTimeMillis();
            saveScreenless(sessionId, startMillis);
        }
        long delay = startMillis + 900000 - System.currentTimeMillis() + 10000;
        if (delay > 0) {
            // 本轮只开了会话、还没交：待处理。15 分钟后那次提交走轮外汇总另行定论
            MagicBoxLog.task("无屏阅读", Log.Bucket.PENDING, "会话已开，15分钟后提交");
            String sidCopy = sessionId;
            String csrfCopy = csrf;
            String sidTokenCopy = sid;
            Map<String, String> cookiesCopy = new LinkedHashMap<>(cookies);
            // 15 分钟后才提交，本轮早封口了：wrap 带归属过去，上报落轮外汇总
            TIMER.schedule(Log.wrap(() -> {
                ThreeHours later = new ThreeHours(ttsUrl);
                later.csrf = csrfCopy;
                later.sid = sidTokenCopy;
                later.cookies.putAll(cookiesCopy);
                later.completeScreenless(sidCopy);
            }), delay, TimeUnit.MILLISECONDS);
        } else {
            completeScreenless(sessionId);
        }
    }

    private void voteSection() {
        JSONObject jo = post("/index/mergerIndex", new JSONObject(), true);
        if (!success(jo)) {
            failTask("投票查询", "投票查询", "投票 · 查热议话题", "/index/mergerIndex",
                    jo, "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject data = dataOf(jo);
        JSONObject hotVote = data == null ? null : data.optJSONObject("hotVote");
        if (hotVote == null || hotVote.opt("voteId") == null
                || hotVote.opt("voteId") == JSONObject.NULL) {
            skipTask("投票", "投票", "没有热议话题");
            return;
        }
        int userOption = (int) num(hotVote.opt("userOption"));
        if (userOption != 1 && userOption != 2) {
            userOption = RANDOM.nextDouble() > 0.5 ? 1 : 2;
            JSONObject vote = post("/content/vote/create",
                    obj("voteId", hotVote.opt("voteId"), "userOption", userOption), true);
            JSONObject vd = dataOf(vote);
            if (!success(vote)) {
                failTask("投票", "投票", "投票 · 提交投票", "/content/vote/create",
                        vote, "本轮停这一步，下轮再试", "标识参数不记录");
                return;
            }
            if (vd == null) {
                pendingTask("投票", "投票", "投票回包没数据，判不了投没投上", vote);
                return;
            }
            JSONObject award = vd.optJSONObject("sendAwardResponse");
            Object amount = award == null ? null : award.opt("charityTimeHour");
            reward("公益时", amount);
            MagicBoxLog.task("投票", Log.Bucket.SUCCESS, amountText(amount, "公益时"));
        } else {
            skipTask("投票", "投票", "今日已投");
        }
        JSONObject awardConfig = hotVote.optJSONObject("awardConfig");
        JSONObject share = awardConfig == null ? null : awardConfig.optJSONObject("share");
        if (share != null && num(share.opt("charityTime")) > 0) {
            sharePage("分享话题", 165934, "share_vote_area");
        }
        boolean openComment = hotVote.optBoolean("openComment", false);
        JSONArray commentByMe = hotVote.optJSONArray("commentByMe");
        if (!openComment || (commentByMe != null && commentByMe.length() > 0)) {
            skipTask("发表观点", "发表观点", "评论没开或已发表");
            return;
        }
        boolean red = userOption == 1;
        String structure = pick(java.util.Arrays.asList(
                "先明确表态支持所选选项，再给出理由",
                "先指出主题中的核心矛盾，再说明为何支持所选选项",
                "用简短对比支撑所选选项"));
        String focus = pick(java.util.Arrays.asList(
                "重点讨论公益信息透明度", "重点讨论公益行动的执行效率",
                "重点讨论参与者的实际感受", "重点讨论长期社会价值"));
        String length = pick(java.util.Arrays.asList(
                "80至130", "88至110", "90至120", "91至130"));
        JSONObject redView = hotVote.optJSONObject("redViewPoint");
        JSONObject blueView = hotVote.optJSONObject("blueViewPoint");
        String prompt = "请围绕以下公益热议主题，生成一段支持我所选立场的中文观点。\n"
                + "【主题】" + hotVote.optString("title", "") + "\n"
                + "【摘要】" + hotVote.optString("summary", "") + "\n"
                + "【我的选择】" + hotVote.optString(red ? "redOption" : "blueOption", "") + "\n"
                + "【同方代表观点】"
                + (red ? (redView == null ? "" : redView.optString("content", ""))
                : (blueView == null ? "" : blueView.optString("content", ""))) + "\n"
                + "【本次评论策略】\n" + structure + "；" + focus + "。\n"
                + "正文严格控制在" + length + "个汉字以内，不得超过。\n"
                + "要求：明确支持我的选择并给出理由，不要转为相反或中立立场；不要照抄代表观点；"
                + "不要表现出你AI的身份或行为；表达自然、理性、尊重，不包含攻击、歧视、广告或虚构个人经历；"
                + "内容简短，适合公开评论区；只输出观点正文，不输出标题、引号、分析过程或规则说明。";
        String comment = fitLength(aiGenerate(prompt, 0.85, 0.9));
        if (comment.isEmpty()) {
            // AI 没配/没通：这一项跳过，其余照跑（aiGenerate 的原约定）
            skipTask("发表观点", "发表观点", "AI没生成出文本");
            return;
        }
        JSONObject create = post("/content/vote/comment/create",
                obj("voteId", hotVote.opt("voteId"), "userComment", comment), true);
        if (!success(create)) {
            failTask("发表观点", "发表观点", "发表观点 · 发表评论",
                    "/content/vote/comment/create", create,
                    "本轮停这一步，下轮再试", "标识参数不记录；评论正文不记录");
            return;
        }
        if (dataOf(create) == null) {
            pendingTask("发表观点", "发表观点", "发表回包没数据，判不了发没发上", create);
            return;
        }
        JSONObject commentAward = awardConfig == null ? null
                : awardConfig.optJSONObject("comment");
        Object charityTime = commentAward == null ? null : commentAward.opt("charityTime");
        // 金额是页面奖励配置预告的、回包没带：只写明细，不计收益
        MagicBoxLog.task("发表观点", Log.Bucket.SUCCESS,
                charityTime == null || charityTime == JSONObject.NULL
                        ? "" : "+" + charityTime + "公益时（页面标示）");
    }

    private void opportunitySection() {
        JSONObject jo = getMarket("/public_welfare_account/query_opportunity",
                obj("unSupportDonateStep", false));
        JSONObject data = dataOf(jo);
        if (!success(jo)) {
            failTask("公益机会查询", "公益机会查询", "公益机会 · 查机会列表",
                    "/public_welfare_account/query_opportunity", jo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        if (data == null) {
            pendingTask("公益机会查询", "公益机会查询", "回包没数据，判不了有没有可做的", jo);
            return;
        }
        JSONArray names = data.names();
        if (names == null) {
            skipTask("公益机会", "公益机会", "没有可做的");
            return;
        }
        int acted = 0;
        for (int i = 0; i < names.length(); i++) {
            JSONArray tasks = data.optJSONArray(names.optString(i));
            if (tasks == null) {
                continue;
            }
            for (JSONObject task : toList(tasks)) {
                if ("COMPLETED".equals(task.optString("taskStatus", ""))) {
                    continue;
                }
                String taskCode = task.optString("taskCode", "");
                if (num(task.opt("deliverId")) == 2316) {
                    acted++;
                    wishLike();
                } else if ("tiantianzhengnengliang".equals(taskCode)) {
                    acted++;
                    sharePage("天天正能量", 94423, "tiantianzhengnengliang");
                } else if ("e_walk_donate".equals(taskCode)) {
                    acted++;
                    donateSteps();
                }
            }
        }
        if (acted == 0) {
            // 机会列表里没有认得的未完成项（或全完成了）
            skipTask("公益机会", "公益机会", "没有可做的");
        }
    }

    private void wishLike() {
        JSONObject jo = get("/apittznl/currentWish", new JSONObject(), true);
        JSONObject data = dataOf(jo);
        if (!success(jo)) {
            failTask("心愿助力", "心愿助力", "心愿助力 · 查当前心愿",
                    "/apittznl/currentWish", jo, "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        if (data == null) {
            pendingTask("心愿助力", "心愿助力", "心愿查询回包没数据，判不了能不能助力", jo);
            return;
        }
        if (data.optBoolean("todayLiked", true)
                || data.opt("wishId") == null || data.opt("wishId") == JSONObject.NULL) {
            skipTask("心愿助力", "心愿助力", "今日已助力或无心愿");
            return;
        }
        JSONObject like = post("/apittznl/like", obj("wishId", data.opt("wishId")), true);
        JSONObject ld = dataOf(like);
        if (success(like) && ld != null) {
            reward("公益时", ld.opt("awardCharityTime"));
            MagicBoxLog.task("心愿助力", Log.Bucket.SUCCESS,
                    amountText(ld.opt("awardCharityTime"), "公益时"));
        } else if (success(like)) {
            pendingTask("心愿助力", "心愿助力", "助力回包没数据，判不了助没助上", like);
        } else {
            failTask("心愿助力", "心愿助力", "心愿助力 · 助力", "/apittznl/like",
                    like, "本轮停这一步，下轮再试", "标识参数不记录");
        }
    }

    private void donateSteps() {
        String authCode = AuthCodeHelper.getAuthCode(APP_ID);
        if (authCode == null || authCode.isEmpty()) {
            MagicBoxLog.failRaw("捐步", "捐步", "捐步 · 取登录授权", "authCode",
                    "AUTH_CODE_EMPTY", "拿不到 authCode", "",
                    "本轮停这一步，下轮再试", false, "标识参数不记录");
            return;
        }
        JSONObject jo = get("/donateStep/v2/getTodayRemainStep",
                obj("authCode", authCode, "timeZone", "Asia/Shanghai"), true);
        JSONObject data = dataOf(jo);
        if (!success(jo)) {
            failTask("捐步", "捐步", "捐步 · 查今日步数",
                    "/donateStep/v2/getTodayRemainStep", jo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        if (data == null) {
            pendingTask("捐步", "捐步", "步数查询回包没数据，判不了有没有步数可捐", jo);
            return;
        }
        if (num(data.opt("remainSteps")) <= 0 || num(data.opt("todaySteps")) <= 0) {
            skipTask("捐步", "捐步", "今日没步数可捐");
            return;
        }
        JSONObject donate = post("/donateStep/v2/donate",
                obj("todayExerciseSteps", data.opt("todaySteps"), "donateSource", "web"), true);
        if (!success(donate)) {
            failTask("捐步", "捐步", "捐步 · 捐步", "/donateStep/v2/donate",
                    donate, "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject dd = dataOf(donate);
        Object amount = dd == null ? null : dd.opt("charityTimeAmount");
        if (dd == null) {
            pendingTask("捐步", "捐步", "捐步回包没数据，判不了捐没捐上", donate);
        } else {
            reward("公益时", amount);
            MagicBoxLog.task("捐步", Log.Bucket.SUCCESS,
                    "捐了" + str(dd.opt("donatedSteps")) + "步"
                            + (amount == null || amount == JSONObject.NULL
                            ? "（回包没带金额）" : "，+" + amount + "公益时"));
        }
    }

    private int[] beanTaskSection() {
        int writeNeed = 0;
        int reviewNeed = 0;
        JSONObject jo = get("/task/get_task_list",
                obj("scene", "bean_page_task", "pageCode", "LOVE_BEAN_INDEX",
                        "userActionType", "", "subUserActionType", ""), true);
        JSONArray tasks = jo == null ? null : jo.optJSONArray("data");
        if (tasks == null) {
            if (success(jo)) {
                pendingTask("爱豆任务查询", "爱豆任务查询",
                        "回包没带任务列表，判不了有哪些任务", jo);
            } else {
                failTask("爱豆任务查询", "爱豆任务查询", "爱豆任务 · 查任务列表",
                        "/task/get_task_list", jo, "本轮停这一步，下轮再试",
                        "场景=bean_page_task；标识参数不记录");
            }
            return new int[]{0, 0};
        }
        int seen = 0;
        boolean anyConclusion = false;
        for (JSONObject task : toList(tasks)) {
            String code = task.optString("taskCode", "");
            if ("e_read".equals(code) || "e_write".equals(code)
                    || "public_review".equals(code) || "page_view_fu_li_gou".equals(code)) {
                MagicBoxLog.runtime("爱豆任务[" + code + "]状态"
                        + task.optString("taskStatus", "")
                        + "进度" + str(task.opt("processValue"))
                        + "/" + str(task.opt("targetValue")));
            }
            seen++;
            String title = task.optString("taskTitle", "");
            String display = title.isEmpty() ? "爱豆任务[" + code + "]" : title;
            if ("COMPLETED".equals(task.optString("taskStatus", ""))) {
                // 已完成不逐个报跳过（日志规范 2026-12-23）
                continue;
            }
            anyConclusion = true;
            switch (code) {
                case "e_write":
                    writeNeed = Math.max(writeNeed, remaining(task));
                    if (writeNeed <= 0) {
                        skipTask("写回复", "写回复", "进度已满");
                    }
                    break;
                case "public_review":
                    reviewNeed = Math.max(reviewNeed, remaining(task));
                    if (reviewNeed <= 0) {
                        skipTask("推荐回复", "推荐回复", "进度已满");
                    }
                    break;
                case "marketing_alipay_index":
                case "collect_app_alipay_homepage_v2": {
                    JSONObject done = post("/task/complete_task",
                            obj("taskId", task.opt("id"), "deliverId", task.opt("deliverId")),
                            true);
                    if (!success(done)) {
                        failTask("爱豆::" + code, display, display + " · 完成任务",
                                "/task/complete_task", done,
                                "本轮停这一步，下轮再试", "标识参数不记录");
                        break;
                    }
                    JSONObject dd = dataOf(done);
                    JSONObject loveBean = dd == null ? null : dd.optJSONObject("loveBean");
                    Object awardNum = loveBean == null ? null : loveBean.opt("awardNum");
                    reward("爱豆", awardNum);
                    MagicBoxLog.task("爱豆::" + code, display, Log.Bucket.SUCCESS,
                            amountText(awardNum, "爱豆"));
                    break;
                }
                case "e_read":
                    eRead(task);
                    break;
                case "page_view_fu_li_gou":
                    screenlessReading();
                    break;
                default:
                    // 不认得的爱豆任务不碰：记跳过，整表这类时这一段不再是空的
                    if (!code.isEmpty()) {
                        skipTask("爱豆::" + code, display, "不认得的任务类型，不做");
                    }
                    break;
            }
        }
        if (seen == 0) {
            skipTask("爱豆任务", "爱豆任务", "本轮列表为空");
        } else if (!anyConclusion) {
            skipTask("爱豆任务", "爱豆任务", "无可做任务");
        }
        return new int[]{writeNeed, reviewNeed};
    }

    private void writeSection(int writeNeed, int reviewNeed) {
        if (writeNeed <= 0 && reviewNeed <= 0) {
            return;
        }
        JSONObject jo = post("/e_write/index", new JSONObject(), true);
        if (!success(jo)) {
            // 两个任务共用这一步查询：各出自己的最终行，诊断只交一份不双刷
            if (writeNeed > 0) {
                failTask("写回复", "写回复", "写回复 · 查益起写页面", "/e_write/index",
                        jo, "本轮停这一步，下轮再试", "标识参数不记录");
                if (reviewNeed > 0) {
                    MagicBoxLog.task("推荐回复", Log.Bucket.FAILED,
                            "益起写页面查询没成，" + reason(jo));
                }
            } else if (reviewNeed > 0) {
                failTask("推荐回复", "推荐回复", "推荐回复 · 查益起写页面",
                        "/e_write/index", jo, "本轮停这一步，下轮再试", "标识参数不记录");
            }
            return;
        }
        JSONObject data = dataOf(jo);
        if (data == null) {
            data = new JSONObject();
        }
        JSONObject question = data.optJSONObject("questionInfo");
        JSONObject participate = data.optJSONObject("userParticipateInfo");
        Object questionId = question == null ? null : question.opt("questionId");
        if (questionId == null || questionId == JSONObject.NULL) {
            questionId = participate == null ? null : participate.opt("questionId");
        }
        if (questionId == null || questionId == JSONObject.NULL) {
            questionId = data.opt("questionId");
        }
        if (questionId == null || questionId == JSONObject.NULL) {
            if (writeNeed > 0) {
                pendingTask("写回复", "写回复", "益起写页面上取不到问题，判不了能不能写", jo);
                if (reviewNeed > 0) {
                    MagicBoxLog.task("推荐回复", Log.Bucket.PENDING,
                            "益起写页面上取不到问题，判不了能不能评");
                }
            } else if (reviewNeed > 0) {
                pendingTask("推荐回复", "推荐回复",
                        "益起写页面上取不到问题，判不了能不能评", jo);
            }
            return;
        }
        Object replyAward = participate == null ? null
                : participate.opt("replyAwardCharityTime");
        if (participate != null && replyAward != null && replyAward != JSONObject.NULL
                && (participate.opt("replyId") == null
                || participate.opt("replyId") == JSONObject.NULL)) {
            String opening = pick(java.util.Arrays.asList(
                    "先接纳孩子此刻的感受，再自然进入建议",
                    "先用一句话概括孩子的困扰，让对方感到被理解",
                    "先肯定孩子愿意说出这件事的勇气，再回应具体处境"));
            String structure = pick(java.util.Arrays.asList(
                    "优先给出一个今天就能尝试的小行动",
                    "分成当下可以做什么、之后可以怎么沟通两步",
                    "给出两个可选择的应对方式，并说明可以先从较容易的一项开始"));
            String focus = pick(java.util.Arrays.asList(
                    "重点放在温和沟通和表达感受",
                    "重点放在先让情绪慢慢稳定下来",
                    "重点放在寻求可信赖的成年人支持或保护自己的边界"));
            String length = pick(java.util.Arrays.asList(
                    "80至130", "88至110", "90至120", "91至130"));
            String avoid = pick(java.util.Arrays.asList(
                    "别担心", "加油", "相信自己", "你是最棒的", "勇敢的说出来"));
            String prompt = "请温暖、真诚、不说教地直接回复孩子的问题。\n【孩子信息】\n"
                    + "昵称：" + (question == null ? "" : question.optString("nick", "")) + "\n"
                    + "身份标签：" + (question == null ? "" : question.optString("tag", "")) + "\n"
                    + "性别：" + (question == null ? "" : question.optString("gender", "")) + "\n"
                    + "问题：" + (question == null ? "" : question.optString("content", "")) + "\n"
                    + "【本次写作策略】\n" + opening + "；" + structure + "；" + focus + "。\n"
                    + "正文严格控制在" + length + "个汉字以内，不得超过。\n"
                    + "避免套话：不要使用“" + avoid + "”这类空泛表达，要结合孩子的具体问题。\n"
                    + "【要求】\n不要表现出你AI的身份或行为。\n"
                    + "先共情接纳，再给出温和、具体、可执行的建议；结合处境，但不刻板化或过度推测。\n"
                    + "不虚构个人经历；不索取或泄露隐私，不引导私下联系；不作心理或医学诊断，不做绝对承诺。"
                    + "如有明显安全风险，建议联系可信赖的成年人或专业机构。\n"
                    + "避免违法有害、攻击歧视、广告引流等内容。正文不少于20个汉字。\n"
                    + "只输出回复正文，不输出标题、分析过程或规则说明。";
            String reply = fitLength(aiGenerate(prompt, 0.85, 0.9));
            if (reply.isEmpty()) {
                skipTask("写回复", "写回复", "AI没生成出文本");
            } else {
                JSONObject submit = post("/e_write/reply",
                        obj("questionId", question == null ? null : question.opt("questionId"),
                                "reply", reply), true);
                if (success(submit)) {
                    // 金额是页面预告的、回包没带：只写明细，不计收益
                    MagicBoxLog.task("写回复", Log.Bucket.SUCCESS,
                            "+" + replyAward + "公益时（页面标示）");
                } else {
                    failTask("写回复", "写回复", "写回复 · 提交回复", "/e_write/reply",
                            submit, "本轮停这一步，下轮再试",
                            "标识参数不记录；回复正文不记录");
                }
            }
        } else if (writeNeed > 0) {
            // 任务还差着，但页面上没有可回的问题/已经回过
            skipTask("写回复", "写回复", "没有可回的问题");
        }
        if (reviewNeed <= 0) {
            return;
        }
        int remain = reviewNeed;
        int reviewed = 0;
        JSONObject reviewFailJo = null;
        JSONObject saveFailJo = null;
        Set<String> seen = new HashSet<>();
        for (int round = 0; round < 3 && remain > 0; round++) {
            JSONObject recommend = post("/e_write/recommend_reply",
                    obj("questionId", questionId), true);
            if (!success(recommend)) {
                reviewFailJo = recommend;
                MagicBoxLog.runtime("推荐回复列表查询失败：" + reason(recommend));
                break;
            }
            JSONArray replies = recommend.optJSONArray("data");
            if (replies == null) {
                replies = new JSONArray();
            }
            int doneThisRound = 0;
            for (JSONObject reply : toList(replies)) {
                if (remain <= 0) {
                    break;
                }
                Object replyId = reply.opt("replyId");
                if (replyId == null || replyId == JSONObject.NULL
                        || seen.contains(String.valueOf(replyId))) {
                    continue;
                }
                seen.add(String.valueOf(replyId));
                JSONObject review = post("/e_write/save_review",
                        obj("questionId", questionId, "replyId", replyId,
                                "option", RANDOM.nextDouble() > 0.5 ? 0 : 2), true);
                if (!success(review)) {
                    saveFailJo = review;
                    MagicBoxLog.runtime("推荐回复提交失败：" + reason(review));
                    continue;
                }
                doneThisRound++;
                reviewed++;
                JSONObject rd = dataOf(review);
                double remind = num(rd == null ? null : rd.opt("remindAwardNum"));
                remain = Double.isFinite(remind) ? (int) remind : remain - 1;
                MagicBoxLog.runtime("推荐回复剩" + remain + "次");
            }
            if (doneThisRound <= 0) {
                break;
            }
        }
        // 整段一计数一行：评满才完成，评了一部分记待处理
        if (reviewed > 0 && remain <= 0) {
            MagicBoxLog.task("推荐回复", Log.Bucket.SUCCESS, "已评" + reviewed + "条");
        } else if (reviewed > 0) {
            MagicBoxLog.task("推荐回复", Log.Bucket.PENDING,
                    "已评" + reviewed + "条，还差" + remain + "次");
            if (saveFailJo != null) {
                MagicBoxLog.diagnose("推荐回复 · 提交推荐", "/e_write/save_review",
                        saveFailJo, "本轮停这一步，下轮再试", false, "标识参数不记录");
            } else if (reviewFailJo != null) {
                MagicBoxLog.diagnose("推荐回复 · 查推荐列表", "/e_write/recommend_reply",
                        reviewFailJo, "本轮停这一步，下轮再试", false, "标识参数不记录");
            }
        } else if (reviewFailJo != null) {
            failTask("推荐回复", "推荐回复", "推荐回复 · 查推荐列表",
                    "/e_write/recommend_reply", reviewFailJo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
        } else if (saveFailJo != null) {
            failTask("推荐回复", "推荐回复", "推荐回复 · 提交推荐",
                    "/e_write/save_review", saveFailJo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
        } else {
            MagicBoxLog.task("推荐回复", Log.Bucket.PENDING, "推荐列表里没有能评的回复");
        }
    }

    private void pokeSection() {
        if (Status.hasFlagToday("戳一戳")) {
            skipTask("戳一戳", "戳一戳", "今日已戳");
            return;
        }
        JSONObject jo = post("/love_energy/send_action_love_energy",
                obj("subActionType", "poke_love_bean"), false);
        if (success(jo)) {
            JSONObject data = dataOf(jo);
            Object num = data == null ? null : data.opt("loveBeanNum");
            reward("爱豆", num);
            MagicBoxLog.task("戳一戳", Log.Bucket.SUCCESS, amountText(num, "爱豆"));
        } else {
            failTask("戳一戳", "戳一戳", "戳一戳 · 戳一戳",
                    "/love_energy/send_action_love_energy", jo,
                    "本轮停这一步，下轮再试", "动作=poke_love_bean；标识参数不记录");
        }
        Status.flagToday("戳一戳");
    }

    private void partySection() {
        JSONObject jo = getMarket("/love_energy/community/party_base_info",
                obj("inviteToken", "timestamp", "neighborhoodCode", "",
                        "inviterId", "", "projectCode", "null"));
        if (!success(jo)) {
            failTask("派对查询", "派对查询", "派对 · 查派对信息",
                    "/love_energy/community/party_base_info", jo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject data = dataOf(jo);
        JSONObject community = data == null ? null : data.optJSONObject("communityInfo");
        Object neighborhoodCode = community == null ? null
                : community.opt("neighborhoodCode");
        Object awardCharityTime = community == null ? null
                : community.opt("awardCharityTime");
        if (awardCharityTime != null && awardCharityTime != JSONObject.NULL
                && num(awardCharityTime) != 0) {
            JSONObject donate = postMarket("/love_energy/target/party_donate",
                    obj("targetId", community.opt("targetId"), "loveEnergyNum", 10,
                            "againDonate", false));
            if (success(donate)) {
                JSONObject play = postMarket("/love_energy/community/party_play",
                        new JSONObject());
                if (!success(play)) {
                    MagicBoxLog.runtime("派对游玩上报失败：" + reason(play));
                }
                // 金额是社区信息里预告的、回包没带：只写明细，不计收益
                MagicBoxLog.task("捐赠爱能", Log.Bucket.SUCCESS,
                        "+" + awardCharityTime + "公益时（页面标示）");
            } else {
                failTask("捐赠爱能", "捐赠爱能", "捐赠爱能 · 捐赠",
                        "/love_energy/target/party_donate", donate,
                        "本轮停这一步，下轮再试", "捐赠爱能数=10；标识参数不记录");
            }
        }
        if (hasValue(neighborhoodCode) && !Status.hasFlagToday("派对收爱能")) {
            JSONObject steal = postMarket("/love_energy/community/steal_love_energy",
                    obj("neighborhoodCode", neighborhoodCode));
            JSONObject sd = dataOf(steal);
            Object value = sd == null ? null : sd.opt("loveEnergyValue");
            if (success(steal) && value != null && value != JSONObject.NULL) {
                reward("爱能", value);
                MagicBoxLog.task("派对收爱能", Log.Bucket.SUCCESS,
                        amountText(value, "爱能"));
                Status.flagToday("派对收爱能");
            } else if (success(steal)) {
                pendingTask("派对收爱能", "派对收爱能",
                        "收爱能回包没带金额，判不了收没收上", steal);
            } else {
                failTask("派对收爱能", "派对收爱能", "派对收爱能 · 收爱能",
                        "/love_energy/community/steal_love_energy", steal,
                        "本轮停这一步，下轮再试", "标识参数不记录");
            }
        }
        Set<String> seen = new HashSet<>();
        // 无社区停试标记永不绕（3小时公益 unit 是 △，强制本就不绕开关与标记）
        if (Status.hasFlagToday("加入派对无社区")) {
            skipTask("加入派对", "加入派对", "今天已查过：账号没有社区信息，今天不再打");
            return;
        }
        JSONObject join = postMarket("/love_energy/community/change_location",
                obj("location", 1));
        if (success(join)) {
            MagicBoxLog.task("加入派对", Log.Bucket.SUCCESS, "");
            JSONObject jd = dataOf(join);
            JSONArray groups = jd == null ? null : jd.optJSONArray("eventGroups");
            if (!stealFromGroups(groups, seen)) {
                partySteal(seen, 3);
            }
            // 偷爱能整段一计数一行：逐次只进运行，收益按成功回包金额合计
            if (stealOk > 0) {
                if (stealTotal > 0) {
                    reward("爱能", stealTotal);
                }
                MagicBoxLog.task("派对偷爱能", Log.Bucket.SUCCESS,
                        "偷到" + stealOk + "次"
                                + (stealTotal > 0 ? "，+" + trimNum(stealTotal) + "爱能"
                                        : "（回包没带金额）"));
                if (stealFailJo != null) {
                    MagicBoxLog.diagnose("派对偷爱能 · 偷爱能",
                            "/love_energy/energy/party_batch_steal", stealFailJo,
                            "偷到一部分，失败的本轮停手", false,
                            "尝试次数=" + stealAttempts + "；标识参数不记录");
                }
            } else if (stealAttempts > 0 && stealUnconfirmedJo != null
                    && stealFailJo == null) {
                pendingTask("派对偷爱能", "派对偷爱能",
                        "试了" + stealAttempts + "次，回包没数据，偷没偷到没确认",
                        stealUnconfirmedJo);
            } else if (stealAttempts > 0) {
                failTask("派对偷爱能", "派对偷爱能", "派对偷爱能 · 偷爱能",
                        "/love_energy/energy/party_batch_steal", stealFailJo,
                        "本轮停这一步，下轮再试",
                        "尝试次数=" + stealAttempts + "；标识参数不记录");
            } else if (stealQueryOk) {
                skipTask("派对偷爱能", "派对偷爱能", "没有可偷的爱能");
            }
        } else if (join != null && join.optInt("code", -1) == 201) {
            // 2026-12-19 审计：XR 两份实包都回 201 用户社区信息不存在（账号没进过
            // 社区/没定位），XR 静默跳过。没社区一天之内不会变，记跳过+当日标记，
            // 别再每轮固定失败1；其他错误码照旧记失败。已实证预期状态，不进异常。
            Status.flagToday("加入派对无社区");
            skipTask("加入派对", "加入派对",
                    "账号没有社区信息（" + reason(join) + "），今天不再打");
        } else {
            failTask("加入派对", "加入派对", "加入派对 · 加入派对",
                    "/love_energy/community/change_location", join,
                    "本轮停这一步，下轮再试", "标识参数不记录");
        }
    }

    private static String trimNum(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private void collectSection() {
        JSONObject jo = post("/love_energy/space/uncollected_energy_list",
                obj("channelCode", "alipay_index"), true);
        JSONArray list = jo == null ? null : jo.optJSONArray("data");
        if (list == null) {
            if (success(jo)) {
                pendingTask("收取爱能查询", "收取爱能查询",
                        "回包没带可收列表，判不了有没有可收的", jo);
            } else {
                failTask("收取爱能查询", "收取爱能查询", "收取爱能 · 查可收列表",
                        "/love_energy/space/uncollected_energy_list", jo,
                        "本轮停这一步，下轮再试", "标识参数不记录");
            }
            return;
        }
        double total = 0;
        for (JSONObject item : toList(list)) {
            if (item.optBoolean("userCanCollected", false)
                    && item.opt("id") != null && item.opt("id") != JSONObject.NULL
                    && item.opt("chainTime") != null
                    && item.opt("chainTime") != JSONObject.NULL) {
                double v = num(item.opt("loveBeanValue"));
                total += Double.isFinite(v) ? v : 0;
            }
        }
        if (total <= 0) {
            skipTask("收取爱能", "收取爱能", "没有可收的");
            return;
        }
        JSONObject collect = post("/love_energy/energy/collect_all_love_energy",
                new JSONObject(), true);
        if (!success(collect)) {
            failTask("收取爱能", "收取爱能", "收取爱能 · 收取",
                    "/love_energy/energy/collect_all_love_energy", collect,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        JSONObject data = dataOf(collect);
        if (data != null) {
            reward("爱能", data.opt("loveEnergyValue"));
            MagicBoxLog.task("收取爱能", Log.Bucket.SUCCESS,
                    amountText(data.opt("loveEnergyValue"), "爱能"));
        } else {
            pendingTask("收取爱能", "收取爱能", "收取回包没数据，判不了收没收上", collect);
        }
    }

    private void healthDonateSection() {
        if (Status.hasFlagToday("捐赠健康能量")) {
            skipTask("捐赠健康能量", "捐赠健康能量", "今日已捐");
            return;
        }
        JSONObject jo = get("/udc/donate/labelList",
                obj("openBizCode", "alipay_health_donate"), true, BASE_WWW);
        JSONArray data = jo == null ? null : jo.optJSONArray("data");
        JSONObject first = data == null || data.length() == 0 ? null : data.optJSONObject(0);
        JSONArray projects = first == null ? null : first.optJSONArray("projectList");
        if (!success(jo)) {
            failTask("捐赠健康能量查询", "捐赠健康能量查询",
                    "捐赠健康能量 · 查项目列表", "/udc/donate/labelList", jo,
                    "本轮停这一步，下轮再试", "标识参数不记录");
            return;
        }
        if (projects == null) {
            pendingTask("捐赠健康能量查询", "捐赠健康能量查询",
                    "回包没带项目列表，判不了有没有项目", jo);
            return;
        }
        if (projects.length() == 0) {
            skipTask("捐赠健康能量", "捐赠健康能量", "没有项目");
            return;
        }
        JSONObject project = projects.optJSONObject(0);
        JSONObject variables = project == null ? null : project.optJSONObject("variables");
        Object award = variables == null ? null
                : variables.opt("actionTypeAwardCharityTime");
        double remainPoints = num(project == null ? null : project.opt("remainPoints"));
        if (project == null || award == null || award == JSONObject.NULL) {
            pendingTask("捐赠健康能量查询", "捐赠健康能量查询",
                    "项目数据不全（没奖励字段），判不了能不能捐", jo);
            return;
        }
        if (!(remainPoints >= 50)) {
            skipTask("捐赠健康能量", "捐赠健康能量", "能量不够50");
            return;
        }
        int donated = 0;
        double donatedPoints = 0;
        JSONObject donateFailJo = null;
        boolean donateUnconfirmed = false;
        for (int i = 0; i < 4 && remainPoints >= 50; i++) {
            JSONObject donate = post("/donate/project/donate",
                    obj("openBizCode", "alipay_health_donate",
                            "projectId", project.opt("id"),
                            "resourceCopies", 50,
                            "features", "{\"sourceSceneCode\":\"zfb_energy_donation\"}"),
                    true, "https://ef.3hours.taobao.com");
            if (!success(donate)) {
                donateFailJo = donate;
                MagicBoxLog.runtime("捐赠健康能量失败：" + reason(donate));
                break;
            }
            JSONObject dd = dataOf(donate);
            if (dd != null) {
                donated++;
                double points = num(dd.opt("userDonatedPoints"));
                if (Double.isFinite(points) && points > 0) {
                    donatedPoints += points;
                }
                MagicBoxLog.runtime("捐赠健康能量-" + str(dd.opt("userDonatedPoints")));
            } else {
                donateUnconfirmed = true;
                MagicBoxLog.runtime("捐赠健康能量回包没数据，捐没捐上没确认");
            }
            remainPoints -= 50;
        }
        // 整段一计数一行；公益时金额是项目预告的、回包没带，只写明细不计收益
        if (donated > 0) {
            double awardNum = num(award);
            MagicBoxLog.task("捐赠健康能量", Log.Bucket.SUCCESS,
                    "捐了" + donated + "次"
                            + (donatedPoints > 0 ? "共" + trimNum(donatedPoints) + "能量" : "")
                            + (Double.isFinite(awardNum) && awardNum > 0
                            ? "，+" + trimNum(awardNum * donated) + "公益时（页面标示）" : ""));
            if (donateFailJo != null) {
                MagicBoxLog.diagnose("捐赠健康能量 · 捐赠", "/donate/project/donate",
                        donateFailJo, "本轮停这一步，下轮再试", false, "标识参数不记录");
            }
        } else if (donateFailJo != null) {
            // 被拒是失败；接口说成功却没回捐赠数据，捐没捐上没确认
            failTask("捐赠健康能量", "捐赠健康能量", "捐赠健康能量 · 捐赠",
                    "/donate/project/donate", donateFailJo,
                    "本轮停这一步，下轮再试", "每份能量=50；标识参数不记录");
        } else {
            MagicBoxLog.task("捐赠健康能量", Log.Bucket.PENDING,
                    donateUnconfirmed ? "接口说成功却没回捐赠数据，捐没捐上没确认"
                            : "没捐上，原因没确认");
        }
        Status.flagToday("捐赠健康能量");
    }

    public void run() {
        try {
            if (login()) {
                voteSection();
                opportunitySection();
                int[] needs = beanTaskSection();
                writeSection(needs[0], needs[1]);
                pokeSection();
                partySection();
                collectSection();
                checkWish();
                healthDonateSection();
            } else {
                // 登录回包带会话标识：诊断只交码与文案，原始返回不记录
                MagicBoxLog.failRaw("3小时登录", "3小时登录",
                        loginFailStage.isEmpty() ? "3小时登录" : loginFailStage,
                        loginFailApi.isEmpty() ? "/user/v2/login" : loginFailApi,
                        loginFailCode.isEmpty() ? "LOGIN_FAILED" : loginFailCode,
                        (loginFailMsg.isEmpty() ? "登录没成" : loginFailMsg)
                                + "，本轮各段都没跑",
                        "", "本轮停这一步，下轮再试", false,
                        "登录回包不记录（带会话标识）；标识参数不记录");
            }
        } catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("3小时公益", Log.Bucket.FAILED,
                        "执行异常（" + describe(t) + "），本轮结果未确认");
            }
            Log.err("ThreeHours", "run err:", t);
            MagicBox.reportCatch("3小时公益", t);
        } finally {
            sid = "";
            csrf = "";
            cookies.clear();
        }
    }
}
