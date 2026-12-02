package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * 游戏任务上报工具类
 * 对应原Kotlin的GameTask枚举类
 */
public enum GameTask {

    Orchard_ncscc("农场上车车", "2060170000356601", "zfb_ncscc", "ncscc_game_kaiche_every_10", "nongchangleyuan", "1.0.2", 2),
    Farm_ddply("对对碰乐园", "2021004149679303", "zfb_ddply", "ddply_game_xiaochu_every_5", "zhuangyuan", "1.0.14", 2),
    Forest_slxcc("森林小车车", "2060170000363691", "zfb_slxcc", "slxcc_game_kaiche_every_10", "lianyun_senlin_leyuan", "1.0.1", 3),
    Forest_sljyd("森林救援队(能量雨)", "2021005113684028", "zfb_sljydx", "sljyd_game_xiaochu_every_10", "lianyun_senlin_leyuan", "1.0.1", 3);

    private final String title;
    private final String appId;
    private final String gid;
    private final String action;
    private final String channel;
    private final String version;
    private final int requestsPerEgg; // 完成1个🥚要多少次 为了防止网络崩溃 多加1次
    private volatile String cachedToken; // 缓存登录Token
    /** 上次登录成功的时刻：窗口内复用 Token，避免同一游戏每轮/每次上报都重新登录 */
    private volatile long cachedTokenAt;
    /** v3 信封的 uid（登录响应 d.uid）与服务端时间偏移（server_time - 本地 now，XR fn146/fn147 口径） */
    private volatile String cachedUid;
    private volatile long cachedServerTimeOffset;
    // 0.1871①：VERSION_APP 常量已删。v3 信封的 versionApp 只取表词条的 clientVersion
    //（无则不发），不再写死 qufang 的 "4.4.5"；取值见 MiniGameVendorReporter.versionAppOf。

    /**
     * 外网游戏服的连接/读取超时。
     * <p>{@code reportSync} 在任务线程同步执行，超时过长会把整轮任务卡死；读超时留得比连接长以容忍弱网首包。
     */
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 8_000;
    /**
     * Token 复用窗口：游戏服 Token 有效期远长于此，窗口内重复上报不必重新登录。
     * <p>窗口设短是为了在 Token 真失效时尽快自愈——上报业务失败会清空缓存，下次调用即重新登录。
     */
    private static final long TOKEN_REUSE_MS = 5 * 60 * 1000L;

    /**
     * 根据小程序 appId 匹配游戏任务（金豆乐园游戏权益上报使用）
     */
    public static GameTask matchAppId(String appId) {
        if (appId == null || appId.isEmpty()) {
            return null;
        }
        for (GameTask task : values()) {
            if (appId.equals(task.appId)) {
                return task;
            }
        }
        return null;
    }

    public String getAppId() {
        return appId;
    }

    public String getTitle() {
        return title;
    }

    /**
     * 枚举构造方法
     */
    GameTask(String title, String appId, String gid, String action, String channel, String version, int requestsPerEgg) {
        this.title = title;
        this.appId = appId;
        this.gid = gid;
        this.action = action;
        this.channel = channel;
        this.version = version;
        this.requestsPerEgg = requestsPerEgg;
    }

    /**
     * 格式：本枚举的游戏走哪套 gamesapi2 登录/上报体，由表解析（见
     * {@link MiniGameTaskTable#formatOf(String)}）。aslk2018 = "simple"（0.1868 旧简单体，
     * 14:47 与 2026-12-02 19:01 脚本测试两次证实厂商接受、v3 信封被拒）；qufang = "v3"。
     * 格式未知时返回空串，调用方按登录/上报失败处理，不默认、不回落。
     */
    private String format() {
        return MiniGameTaskTable.formatOf(appId);
    }

    /**
     * 第一步：登录获取 Token 并缓存。格式由表解析（见 {@link #format()}）：
     * <p>{@code "simple"}：0.1868 旧简单体。响应按 {@code {code, data:{user_id, token}}}
     * 解析，成功判据为 {@code code==1} 且 {@code data.token} 非空（厂商实际回的格式，
     * 14:47 与 2026-12-02 19:01 脚本测试两次证实）。旧注释说简单体「不记进度，已废弃」
     * 是错的——0.1868 当时上报回 code=1 但农场进度未被记，那是进度记账的后续问题，
     * 不是登录/上报失败；登录与上报本身是通的。
     * <p>{@code "v3"}：v3 信封（XR GameTask.js fn144–fn146 的形状）。响应按
     * {@code {ok, d:{uid, token, server_time}}} 解析，成功判据为 {@code ok==1} 且三字段齐全。
     */
    private String login() {
        try {
            String format = format();
            if (!"simple".equals(format) && !"v3".equals(format)) {
                Log.i("游戏任务⏭️[" + title + "]#格式未声明（format=" + format + "），跳过厂商上报");
                return null;
            }
            String authCode = AuthCodeHelper.getAuthCode(appId);
            if (authCode == null || authCode.isEmpty()) {
                Log.i("游戏任务⏭️[" + title + "]#取不到授权码，跳过厂商上报");
                return null;
            }
            // 小程序标记（紧邻的 alipayMiniMark 请求头）在当前支付宝版本上必然为空：
            // 承载它的宿主类 H5HttpUtils 已不存在（AlipayMiniMarkHelper 探测两个候选类名都找不到，
            // 并会在日志里说明一次）。这里直接用空串，省掉逐游戏的反射调用；
            // 将来某版支付宝恢复该能力时，把空串换回 AlipayMiniMarkHelper.getAlipayMiniMark(appId, version) 即可。
            String mark = "";
            // 0.1874：生产一律传 HotConfig.defaults()（编译默认值），不读热配置文件。
            String body = MiniGameVendorReporter.gamesapi2LoginBody(appId,
                    MiniGameVendorReporter.versionAppOf(appId), authCode, channel,
                    HotConfig.defaults(), format);

            // 建立HTTP连接
            URL url = new URL("https://gamesapi2.aslk2018.com/v2/game/login");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            // 防止外部游戏服连接挂起导致当前线程无限阻塞（主任务线程会因此冻结，只能重启恢复）
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("alipayMiniMark", mark);
            conn.setRequestProperty("User-Agent", getDynamicUA());
            conn.setRequestProperty("x-release-type", "ONLINE");
            conn.setRequestProperty("qy-appid", appId);
            conn.setRequestProperty("qy-rid", UUID.randomUUID().toString());

            // 写入请求体
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body);
            }

            // 处理响应（包含错误流）
            int respCode = conn.getResponseCode();
            StringBuilder responseText = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    respCode >= 200 && respCode <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8
            ))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    responseText.append(line);
                }
            } finally {
                // HttpURLConnection 没有 close()，异常路径也必须 disconnect 才能释放连接
                conn.disconnect();
            }


            // 解析响应 JSON：格式按表解析（见 format()）——
            // simple：{code, data:{user_id, token}}，成功判据 code==1 且 token 非空；
            // v3：{ok, d:{uid, token, server_time}}，成功判据 ok==1 且三字段齐全。
            JSONObject resJson = new JSONObject(responseText.toString());
            String uid = "";
            String token = "";
            long serverTime = 0;
            boolean loginOk;
            if ("simple".equals(format)) {
                JSONObject data = resJson.optJSONObject("data");
                uid = data == null ? "" : data.optString("user_id", "");
                token = data == null ? "" : data.optString("token");
                loginOk = resJson.optInt("code") == 1 && !token.isEmpty();
            } else {
                JSONObject data = resJson.optJSONObject("d");
                if (data != null) {
                    uid = data.optString("uid");
                    token = data.optString("token");
                    serverTime = data.optLong("server_time", 0);
                }
                loginOk = resJson.optInt("ok") == 1 && !uid.isEmpty() && !token.isEmpty()
                        && serverTime > 0;
            }
            if (loginOk) {
                this.cachedUid = uid;
                this.cachedToken = token;
                this.cachedServerTimeOffset = serverTime - System.currentTimeMillis();
                this.cachedTokenAt = System.currentTimeMillis();
                // 登录是过程信息（每个游戏各自登录一次），进运行日志，不占「其他记录」
                Log.record("登录成功✅Token已获取[" + title + "]");
                return this.cachedToken;
            }
            Log.error("登录接口⚠️报错(Code" + respCode + "):" + responseText);
        } catch (Exception e) {
            Log.error("登录过程🚨抛出异常:" + e.getMessage());
        }
        return null;
    }

    /**
     * 取 Token：窗口内复用，缓存为空或已过窗口才重新登录。
     * <p>同一游戏一轮内可能上报多次（金豆乐园会连续多次 {@code reportSync}），原先每次都 login，
     * 表现为「其他记录」里反复出现"Token已获取"。
     */
    private String ensureToken() {
        if (cachedToken != null && !cachedToken.isEmpty()
                && System.currentTimeMillis() - cachedTokenAt < TOKEN_REUSE_MS) {
            return cachedToken;
        }
        cachedToken = login();
        cachedTokenAt = System.currentTimeMillis();
        return cachedToken;
    }

    /**
     * 外部调用：执行上报任务
     * @param eggCount 目标蛋数量
     */
    public void report(String gameType,int eggCount) {
        int totalNeeded = eggCount * (this.requestsPerEgg + 1); // 多1次确保网络请求不会错误
        final String reportUid = UserIdMap.getCurrentUid();
        new Thread(() -> {
            if (!java.util.Objects.equals(reportUid, UserIdMap.getCurrentUid())) {
                Log.record("任务流程⚠️账号已切换，停止上报");
                return;
            }
            this.cachedToken = ensureToken();
            if (this.cachedToken == null || this.cachedToken.isEmpty()) {
                 Log.error("无法获取⚠️有效的Token，放弃上报任务");
                return;
            }

            Log.record("开始执行🚀"+gameType+"游戏任务:目标" + eggCount + "个蛋，需请求" + totalNeeded + "次");
            for (int i = 1; i <= totalNeeded; i++) {
                if (!java.util.Objects.equals(reportUid, UserIdMap.getCurrentUid())) {
                    Log.record("任务流程⚠️账号已切换，停止上报");
                    break;
                }
                if (!executeSingleReport(gameType,i, totalNeeded)) {
                    // 具体的错误原因已在 executeSingleReport 中详细输出
                    break;
                }
                if (i < totalNeeded) {
                    try {
                        Thread.sleep(new Random().nextInt(2001) + 1000); // 1000-3000ms随机休眠
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            Log.record("任务流程🏁运行结束");
        }).start();
    }

    /**
     * 同步执行上报任务，返回成功上报次数。
     * 用于需要等待结果并回查服务端状态的场景（如金豆乐园游戏权益）。
     *
     * @param gameType 日志展示用的场景名
     * @param eggCount 目标蛋数量
     * @return 成功上报的次数，失败返回已成功的次数
     */
    public int reportSync(String gameType, int eggCount) {
        return reportSync(gameType, eggCount, null);
    }

    /**
     * 同步执行上报任务，可覆盖上报渠道。
     * <p>金豆乐园场景必须传 {@code "goldenbean"}，
     * 否则游戏服接受上报但支付宝侧权益不推进。
     *
     * @param channelOverride 非空时覆盖 action_finish_channel；为空用枚举默认渠道
     */
    public int reportSync(String gameType, int eggCount, String channelOverride) {
        return reportSync(gameType, eggCount, channelOverride, null);
    }

    /**
     * 同步执行上报任务，每成功一次就询问 {@code reached} 是否已达目标。
     *
     * <p>服务端达成所需次数由接口内部决定、协议未给出，故不能把固定次数当准绳：
     * 以真实状态推进为准，{@link #requestsPerEgg} 仅作上限兜底。已达目标即停发，
     * 可免掉多余的外网直连（这类请求绕过支付宝网关，是风控最敏感的部分）。
     *
     * @param channelOverride 非空时覆盖 action_finish_channel；为空用枚举默认渠道
     * @param reached         每次上报成功后回调，返回 {@code true} 表示目标已达成、不再续发；为 null 则发满次
     * @return 成功上报的次数
     */
    public int reportSync(String gameType, int eggCount, String channelOverride, BooleanSupplier reached) {
        if (eggCount <= 0) {
            return 0;
        }
        int maxReports = eggCount * this.requestsPerEgg;
        this.cachedToken = ensureToken();
        if (this.cachedToken == null || this.cachedToken.isEmpty()) {
            Log.error("无法获取⚠️有效的Token，放弃上报任务");
            return 0;
        }

        int successfulReports = 0;
        for (int i = 1; i <= maxReports; i++) {
            if (!executeSingleReport(gameType, i, maxReports, channelOverride)) {
                break;
            }
            successfulReports++;
            // 已达成就不必再发：真实状态比固定的 requestsPerEgg 可靠
            if (reached != null && reached.getAsBoolean()) {
                break;
            }
            if (i < maxReports) {
                try {
                    Thread.sleep(new Random().nextInt(2001) + 1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return successfulReports;
    }

    /**
     * 执行单次上报请求
     * @param current 当前请求次数
     * @param total 总请求次数
     * @return 是否上报成功
     */
    private boolean executeSingleReport(String gameType, int current, int total) {
        return executeSingleReport(gameType, current, total, null);
    }

    private boolean executeSingleReport(String gameType, int current, int total, String channelOverride) {
        try {
            // 同 login()：当前宿主没有 H5HttpUtils，标记必然为空，直接用空串（header 值不变）
            String mark = "";
            String useChannel = channelOverride != null && !channelOverride.isEmpty() ? channelOverride : channel;
            // 格式由表解析（见 format()）：simple 用 0.1868 旧简单体（token 放 authorization 头，
            // 不发 qy-uid，成功判据 code==1）；v3 用 v3 信封（XR GameTask.js fn147/fn148 原样：
            // t = now + serverTimeOffset；头 qy-appid / qy-rid / qy-uid，不带 authorization，
            // token 在体内；成功判据含 "ok":1）。格式未知时不上报。
            String format = format();
            if (!"simple".equals(format) && !"v3".equals(format)) {
                Log.error("⚠️ 第 " + current + " 次上报格式未声明（format=" + format + "），跳过");
                return false;
            }
            long reportTs = System.currentTimeMillis() + cachedServerTimeOffset;
            // 0.1874：生产一律传 HotConfig.defaults()（编译默认值），不读热配置文件。
            String body = MiniGameVendorReporter.gamesapi2SubmitBody(appId,
                    MiniGameVendorReporter.versionAppOf(appId),
                    cachedUid == null ? "" : cachedUid,
                    cachedToken == null ? "" : cachedToken,
                    reportTs, action, useChannel, HotConfig.defaults(), format);

            // 建立HTTP连接
            URL url = new URL("https://gamesapi2.aslk2018.com/v2/zfb/taskReport");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            // 防止外部游戏服连接挂起导致当前线程无限阻塞（reportSync 在主任务线程同步执行）
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("qy-appid", appId);
            conn.setRequestProperty("qy-rid", UUID.randomUUID().toString());
            if ("simple".equals(format)) {
                conn.setRequestProperty("authorization", cachedToken == null ? "" : cachedToken);
            } else {
                conn.setRequestProperty("qy-uid", cachedUid == null ? "" : cachedUid);
            }
            conn.setRequestProperty("alipayMiniMark", mark);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", getDynamicUA());
            conn.setRequestProperty("x-release-type", "ONLINE");
            conn.setRequestProperty("referer", "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "/" + version + "/index.html");

            // 写入请求体
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body);
            }

            // 处理响应
            int respCode = conn.getResponseCode();
            StringBuilder responseText = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    respCode >= 200 && respCode <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8
            ))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    responseText.append(line);
                }
            } finally {
                // HttpURLConnection 没有 close()，异常路径也必须 disconnect 才能释放连接
                conn.disconnect();
            }

            // 解析响应：simple 协议成功判据为 code==1（JSON 字段解析，不用子串匹配，
            // 否则 "code":10000 会被误判为成功）；v3 协议成功判据为含 "ok":1。
            String respText = responseText.toString();
            boolean submitOk;
            if ("simple".equals(format)) {
                int code = -1;
                try {
                    code = new JSONObject(respText).optInt("code", -1);
                } catch (Throwable ignored) {
                }
                submitOk = code == 1;
            } else {
                submitOk = respText.contains("\"ok\":1");
            }
            if (submitOk) {
                if (current % this.requestsPerEgg == 0) {
                    Log.i("游戏进度📈"+ gameType +"[" + current + "/" + total + "](达成" + (current/this.requestsPerEgg) + "个)");
                }
                return true;
            } else {
                // Token 可能已失效：清缓存，下次调用重新登录（复用的前提是失败能自愈）
                cachedToken = null;
                cachedUid = null;
                Log.error("⚠️ 第 " + current + " 次上报业务失败 (HTTP " + respCode + "): " + respText);
                return false;
            }
        } catch (IOException e) {
            Log.error("🚨 第 " + current + " 次请求发生网络崩溃:"+ e);
            return false;
        } catch (Exception e) {
            Log.error("🚨 第 " + current + " 次请求发生异常:"+ e);
            return false;
        }
    }

    /**
     * 获取动态User-Agent
     * @return 拼接后的UA字符串
     */
    private String getDynamicUA() {
        String systemUa = System.getProperty("http.agent");
        if (systemUa == null || systemUa.isEmpty()) {
            systemUa = "Mozilla/5.0 (Linux; Android 11)";
        }
        String alipayVer = String.valueOf(ApplicationHook.getAlipayVersion());
        return systemUa + " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + alipayVer + ") AlipayClient/" + alipayVer;
    }
}