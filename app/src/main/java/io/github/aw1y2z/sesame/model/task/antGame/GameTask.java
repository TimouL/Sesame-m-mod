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
    /** v3 上报的 uid（简单体登录响应 data.user_id）与服务端时间偏移（响应顶层 timestamp 秒
     * 转毫秒 − 本地 now；0.1885：简单体登录响应无 server_time，取顶层 timestamp，见 login()）。
     * 0.1925：aslk2018 上报已改回简单体，uid 与该偏移上报侧都不再用；login() 里的计算
     * 留着不动（无害）。 */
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
     * 第一步：登录获取 Token 并缓存。
     * <p>0.1885：登录只走简单体（aslk2018 适配器登录 builder fn144/fn145 造无签名普通体；
     * mod 的简单体 {@code {v, code, pf:"zfb", reqId, gid, version}} 已实证可用，
     * 0.1868 14:47 与 2026-12-02 19:01 脚本测试两次成功）。响应按
     * {@code {code, data:{user_id, token}}} 解析，成功判据为 {@code code==1} 且
     * {@code data.token} 非空。服务端时间偏移取响应顶层 {@code timestamp}（unix 秒，
     * 2026-12-03 20:21 实测与日志时间一致）；0.1925：上报已改回简单体，该偏移上报侧
     * 不再用，登录侧计算留着不动（无害）。
     */
    private String login() {
        try {
            String authCode = AuthCodeHelper.getAuthCode(appId);
            if (authCode == null || authCode.isEmpty()) {
                AntGameLog.runtime("游戏任务⏭️[" + title + "]#取不到授权码，跳过厂商上报");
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
                    HotConfig.defaults());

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


            // 解析响应 JSON：{code, data:{user_id, token}}，成功判据 code==1 且 token 非空；
            // 服务端时间取顶层 timestamp（unix 秒）→ 毫秒，供 v3 上报的 t 用。
            JSONObject resJson = new JSONObject(responseText.toString());
            JSONObject data = resJson.optJSONObject("data");
            String uid = data == null ? "" : data.optString("user_id", "");
            String token = data == null ? "" : data.optString("token");
            long serverTime = resJson.optLong("timestamp", 0) * 1000L;
            boolean loginOk = resJson.optInt("code") == 1 && !token.isEmpty();
            if (loginOk) {
                this.cachedUid = uid;
                this.cachedToken = token;
                this.cachedServerTimeOffset = serverTime > 0
                        ? serverTime - System.currentTimeMillis() : 0;
                this.cachedTokenAt = System.currentTimeMillis();
                // 登录是过程信息（每个游戏各自登录一次），进运行日志，不占「其他记录」
                AntGameLog.runtime("登录成功✅Token已获取[" + title + "]");
                return this.cachedToken;
            }
            AntGameLog.failure("厂商登录[" + title + "]", "gamesapi2 /v2/game/login",
                    "HTTP " + respCode,
                    "厂商登录[" + title + "]失败，HTTP " + respCode,
                    responseText.toString(), "本轮放弃厂商上报，定论交调用方",
                    "appId=" + appId + "；channel=" + channel);
        } catch (Exception e) {
            AntGameLog.exception("厂商登录[" + title + "]", "gamesapi2 /v2/game/login", e,
                    "本轮放弃厂商上报");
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
        new Thread(Log.wrap(() -> {
            if (!java.util.Objects.equals(reportUid, UserIdMap.getCurrentUid())) {
                AntGameLog.runtime("任务流程⚠️账号已切换，停止上报");
                return;
            }
            this.cachedToken = ensureToken();
            if (this.cachedToken == null || this.cachedToken.isEmpty()) {
                 AntGameLog.runtime("厂商上报[" + title + "]跳过：无有效 Token，放弃上报（登录失败原因见上，定论交调用方）");
                return;
            }

            AntGameLog.runtime("开始执行🚀"+gameType+"游戏任务:目标" + eggCount + "个蛋，需请求" + totalNeeded + "次");
            for (int i = 1; i <= totalNeeded; i++) {
                if (!java.util.Objects.equals(reportUid, UserIdMap.getCurrentUid())) {
                    AntGameLog.runtime("任务流程⚠️账号已切换，停止上报");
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
            AntGameLog.runtime("任务流程🏁运行结束");
        })).start();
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
            AntGameLog.runtime("厂商上报[" + title + "]跳过：无有效 Token，放弃上报（登录失败原因见上，定论交调用方）");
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
            // 0.1925：上报改回简单体（用户 2026-12-06 00:15 明确让改）。0.1885 的 v3 信封
            // 被厂商报 4007；简单体在 2026-12-05 三路脚本验证里回 code=1 且服务端记账。
            // 体见 MiniGameVendorReporter.gamesapi2SubmitBody（简单体）；头删 qy-*，加
            // authorization: token（小写键名），token 不在体内；成功判据为响应 JSON code==1。
            // 登录仍是简单体（见 login()）。
            String body = MiniGameVendorReporter.gamesapi2SubmitBody(appId, action, useChannel);

            // 建立HTTP连接
            URL url = new URL("https://gamesapi2.aslk2018.com/v2/zfb/taskReport");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            // 防止外部游戏服连接挂起导致当前线程无限阻塞（reportSync 在主任务线程同步执行）
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("authorization", cachedToken == null ? "" : cachedToken);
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

            // 解析响应：简单体成功判据为响应 JSON code==1。
            String respText = responseText.toString();
            boolean submitOk = false;
            try {
                submitOk = new JSONObject(respText).optInt("code", -1) == 1;
            } catch (Throwable ignored) {
            }
            if (submitOk) {
                if (current % this.requestsPerEgg == 0) {
                    AntGameLog.runtime("游戏进度📈"+ gameType +"[" + current + "/" + total + "](达成" + (current/this.requestsPerEgg) + "个)");
                }
                return true;
            } else {
                // Token 可能已失效：清缓存，下次调用重新登录（复用的前提是失败能自愈）
                cachedToken = null;
                cachedUid = null;
                AntGameLog.failure("厂商上报[" + title + "]第" + current + "/" + total + "次",
                        "gamesapi2 /v2/zfb/taskReport", "HTTP " + respCode,
                        "厂商上报[" + title + "]第" + current + "次业务失败，HTTP " + respCode,
                        respText, "清 Token 缓存并停发，定论交调用方",
                        "appId=" + appId + "；action=" + action + "；channel=" + useChannel);
                return false;
            }
        } catch (IOException e) {
            AntGameLog.exception("厂商上报[" + title + "]第" + current + "/" + total + "次",
                    "gamesapi2 /v2/zfb/taskReport", e, "停发，定论交调用方");
            return false;
        } catch (Exception e) {
            AntGameLog.exception("厂商上报[" + title + "]第" + current + "/" + total + "次",
                    "gamesapi2 /v2/zfb/taskReport", e, "停发，定论交调用方");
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