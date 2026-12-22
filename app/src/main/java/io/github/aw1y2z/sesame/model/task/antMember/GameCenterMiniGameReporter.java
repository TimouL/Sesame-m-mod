package io.github.aw1y2z.sesame.model.task.antMember;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.model.task.antGame.AntGameLog;
import io.github.aw1y2z.sesame.model.task.antGame.HotConfig;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameTaskTable;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameVendorReporter;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 游戏中心「赚现金任务」里各小游戏厂商的进度上报适配。
 * <p>
 * 移植自 Sesame-AG 的同名实现：每个厂商一套 HTML 接口，拿支付宝动态授权的 authCode 换取该厂商的
 * openid / token，然后按任务要求次数循环上报「通关/消除/升级…」动作，支付宝侧再据此记账。
 */
public class GameCenterMiniGameReporter {


    /** 支付宝游戏中心赚现金统一频道。 */
    public static final String CHANNEL = "P2E_GAME_TRAN_CHANNEL";

    /**
     * 一次性渠道覆盖：同一款游戏在不同任务体系下（游戏中心 / 芝麻炼金金豆夺宝 …）要填不同的
     * channel，调用方在 report 前后设置即可，平时为 null（用 Spec 自带频道）。
     */
    private static String channelOverride = null;

    public static void setChannelOverride(String channel) {
        channelOverride = (channel == null || channel.isEmpty()) ? null : channel;
    }

    public static String channelOf(Spec spec) {
        return channelOverride != null ? channelOverride : spec.channel;
    }

    public enum Vendor {
        DIANWANSHIDAI("dianwanshidai"),
        ASLK_GAME("gamesapi2"),
        DEVOURAD("devourad"),
        RAIYANTWAY("raiyantway"),
        MMHYGAME("mmhygame"),
        FLYSHEEP("flysheep"),
        MIHUANGAME("mihuangame"),
        IGAME58("igame58"),
        CPCHX("cpchxapi"),
        HALIGAME("haligame"),
        ASKB48("askb48"),
        JINGYOU("jingyou"),
        ULTRA("ultra");

        public final String label;

        Vendor(String label) {
            this.label = label;
        }
    }

    public static final class Spec {
        public final String appId;
        public final String title;
        public final Vendor vendor;
        public final String action;
        /** 备用 action 编码：部分游戏服务端白名单里的拼音写法与任务下发的不同（如 duju/duiju）。 */
        public final String altAction;
        public final String channel;
        public final String version;
        public final String gid;
        public final String bgid;
        public final String secret;
        public final String propertyKey;
        public final String umid;
        public final int gameVersion;
        /** 厂商主机名（部分游戏与同族不同域，如赵云与阿斗走 api01.mihuangame.com）。 */
        public final String host;
        /** 自定义上报路径（相对 /api/v2/ 之下，如 sys/alipay/submit）。 */
        public final String submitPath;
        /**
         * 部分厂商（mihuangame 系列）登录体必须带 channelAppId，值随游戏/平台不同，
         * 例：躺平发育在支付宝通道是 529 、微信 536）。0 表示不发送该字段。
         */
        public final int channelAppId;
        /**
         * 厂商 SDK 的 packageType（仅 mmhygame 系列用）。取自包体 engine/game.js 的
         * GAME_INFO_DATA[CHANNEL_GAMETYPE.xxx].packageType，缺了服务端直接回 not found packageType:0。
         */
        public final int packageType;

        Spec(String appId, String title, Vendor vendor, String action) {
            this(appId, title, vendor, action, "", CHANNEL, "", "", "", "", "", "", 0);
        }

        Spec(String appId, String title, Vendor vendor, String action, String altAction,
             String channel, String version, String gid, String bgid, String secret,
             String propertyKey, String umid, int gameVersion) {
            this(appId, title, vendor, action, altAction, channel, version, gid, bgid, secret,
                    propertyKey, umid, gameVersion, "", "");
        }

        Spec(String appId, String title, Vendor vendor, String action, String altAction,
             String channel, String version, String gid, String bgid, String secret,
             String propertyKey, String umid, int gameVersion, String host, String submitPath) {
            this(appId, title, vendor, action, altAction, channel, version, gid, bgid, secret,
                    propertyKey, umid, gameVersion, host, submitPath, 0);
        }

        Spec(String appId, String title, Vendor vendor, String action, String altAction,
             String channel, String version, String gid, String bgid, String secret,
             String propertyKey, String umid, int gameVersion, String host, String submitPath,
             int channelAppId) {
            this(appId, title, vendor, action, altAction, channel, version, gid, bgid, secret,
                    propertyKey, umid, gameVersion, host, submitPath, channelAppId, 0);
        }

        Spec(String appId, String title, Vendor vendor, String action, String altAction,
             String channel, String version, String gid, String bgid, String secret,
             String propertyKey, String umid, int gameVersion, String host, String submitPath,
             int channelAppId, int packageType) {
            this.appId = appId;
            this.title = title;
            this.vendor = vendor;
            this.action = action;
            this.altAction = altAction;
            this.channel = channel;
            this.version = version;
            this.gid = gid;
            this.bgid = bgid;
            this.secret = secret;
            this.propertyKey = propertyKey;
            this.umid = umid;
            this.gameVersion = gameVersion;
            this.host = host == null ? "" : host;
            this.submitPath = submitPath == null ? "" : submitPath;
            this.channelAppId = channelAppId;
            this.packageType = packageType;
        }

        // 0.1853 移植改动：原为包内可见，共享入口 MiniGameReporter（antGame 包）要调它，改为 public。
        public Spec withAction(String action) {
            if (action == null || action.isEmpty() || action.equals(this.action)) {
                return this;
            }
            return new Spec(appId, title, vendor, action, altAction, channel, version, gid, bgid,
                    secret, propertyKey, umid, gameVersion, host, submitPath, channelAppId, packageType);
        }
    }

    private static final Map<String, Spec> SPECS = new LinkedHashMap<>();

    static {
        put(new Spec("2021006131625225", "玩个倒水", Vendor.DIANWANSHIDAI,
                "wgds_game_pass_every_1", "", CHANNEL, "", "", "6798", "", "", "", 0));
        put(new Spec("2021005176645204", "玩解压俄罗斯方块", Vendor.JINGYOU,
                "jyelsfk_game_pass_every_1", "", CHANNEL, "7.2.5", "", "", "", "", "", 0));
        put(new Spec("2021005197696986", "玩小鸡方块拼图", Vendor.JINGYOU,
                "xjfkpt_game_pass_every_1", "xjfkpt_game_jingdian_every_500", CHANNEL, "7.2.5", "", "", "", "", "", 0));
        put(new Spec("2021005132680209", "这关我很行", Vendor.DIANWANSHIDAI,
                "zgwhx_game_level_every_1", "", CHANNEL, "0.2.2602130949.23", "", "6560", "", "", "", 0));
        put(new Spec("2021004128666655", "玩玩梗高手", Vendor.ASLK_GAME,
                "wggs_game_pass_every_1", "", CHANNEL, "1.0.4", "zfb_wggs", "", "", "", "", 0));
        put(new Spec("2021000111632448", "玩找不停", Vendor.ASLK_GAME,
                "zbt_game_pass_every_1", "", CHANNEL, "1.0.0", "zfb_zbt", "", "", "", "", 0));
        put(new Spec("2021006105651938", "玩智商乐消消", Vendor.DEVOURAD,
                "zslxx_game_pass_every_1", "zslxx_game_xiaochu_every_10", CHANNEL, "",
                "", "", "87e3d612cefbe59822d5c6cbde82a74f", "", "", 0));
        put(new Spec("2060170000399302", "玩占城大师", Vendor.RAIYANTWAY,
                "zcds_game_duju_every_1", "zcds_game_duiju_every_1", CHANNEL, "", "", "", "", "", "", 0));
        // 简直是天才：hbgwb SDK 的 JZSTC 条目 —— packageType=2、version=1.0.0，
        // 但 serverUrl 是 lgsg.xyx.mmhygame.com/lgsg（同族的合不过我吧走 sgxc），
        // 域名与 packageType 必须成对，否则服务端回 not found packageType:0。
        put(new Spec("2021006137600649", "简直是天才", Vendor.MMHYGAME,
                "jzstc_game_pass_every_1", "jzstc_game_xiaochu_every_10", CHANNEL, "1.0.0",
                "", "", "", "", "", 0, "lgsg.xyx.mmhygame.com", "lgsg", 0, 2));
        put(new Spec("2060170000375112", "玩猪了个猪", Vendor.FLYSHEEP,
                "zlgz_game_pass_every_1", "", CHANNEL, "", "", "", "", "", "", 0));
        put(new Spec("2021004123689742", "玩躺平发育", Vendor.MIHUANGAME,
                "tpfy_game_shengji_every_1", "", CHANNEL, "", "", "", "", "shengji_every", "", 0,
                "", "", 529));
        put(new Spec("2021004134649102", "玩货柜消消消", Vendor.IGAME58,
                "hgxxx_game_game_pass_every_1", "hgqxx_game_pass_every_1", CHANNEL, "25",
                "", "", "", "", "64dca6225488fe7b3af4f865", 25));
        // 点点消不停：umid/uuid 取自 2026-11-18 22:44 真机抓包（Reqable CA + mitmproxy 反代）
        // umid 是 igame58 的硬性请求头（服务端「Missing request header 'umid'」），且绑定「设备×游戏」
        put(new Spec("2060170000365575", "点点消不停", Vendor.IGAME58,
                "ddxbt_game_pass_every_1", "ddxbt_game_xiaochu_every_5", CHANNEL, "9",
                "", "", "", "", "qgaem_60de8c4e8a102159db85d599", 9));
        // 玩玩不过我呀：2026-11-19 20:5x 透明代理抓到 aa.igame58.com 的 getOpenId/login/adRecord，
        // 请求头带 umid=qgame_64361083ba6a5259c4360029、uuid=POxoMvPCIAcIrGOXX6zIqNPSBt6t12cK、gameVersion=14
        put(new Spec("2060170000363633", "玩玩不过我呀", Vendor.IGAME58,
                "wbgwy_game_pass_every_1", "", CHANNEL, "14",
                "", "", "", "", "qgame_64361083ba6a5259c4360029", 14));
        // 茶叶蛋大冒险：ultralisk 家族。2026-11-19 21:0x 透明代理抓到
        // POST https://common.ultralisk.cn/sdkserver/userlogin {token:<authCode>,channel:"h5alipay",gameId:1200}
        //   -> {"code":1,"openId":"081VNFbO…"}
        // POST https://common.ultralisk.cn/sdkserver/h5alipayuploadgamebehaviour
        //   {gameId,openId,actionCode,actionFinishChannel} -> {"code":1,"msg":"success"}
        put(new Spec("2021003193629997", "玩茶叶蛋大冒险", Vendor.ULTRA,
                "cyddmx_game_pass_level_1", "", CHANNEL, "", "1200", "", "", "", "", 0));
        put(new Spec("2060170000357475", "疯狂来解压", Vendor.CPCHX,
                "fkljy_game_pass_every_1", "", CHANNEL, "0.2.2604020945.51",
                "", "", "", "", "", 0));
        put(new Spec("2021005139650112", "打个螺丝", Vendor.HALIGAME,
                "dgls_game_level_every_1", "dgls_game_xiaochu_every_5", CHANNEL,
                "0.2.2602281817.3", "", "", "", "", "", 0));
        put(new Spec("2021006163641057", "玩遮天：帝路争锋", Vendor.ASKB48,
                "ztdlzf_game_zhaohuan_every_10", "", CHANNEL, "0.2.2507101829.6",
                "0G18JEWF0X5V3D3FE6", "", "", "", "", 0));
        put(new Spec("2060170000399014", "挪了下车", Vendor.DIANWANSHIDAI,
                "nlxc_game_pass_every_1", "", CHANNEL, "0.2.2608251627.21",
                "", "6969", "", "", "", 0));
        put(new Spec("2021004164603638", "拿下100关", Vendor.ASLK_GAME,
                "nxybg_game_pass_every_1", "", CHANNEL, "1.0.0",
                "zfb_nx100g", "", "", "", "", 0));
        put(new Spec("2021006148677438", "欢乐拼拼豆", Vendor.ASLK_GAME,
                "klppd_game_pass_every_1", "", CHANNEL, "1.2.0",
                "zfb_klppd", "", "", "", "", 0));
        // 赵云与阿斗：mihuangame 变体，登录与上报都在 api01.mihuangame.com，路径 sys/alipay/submit
        put(new Spec("2021006159622573", "玩赵云与阿斗", Vendor.MIHUANGAME,
                "zyyad_game_duiju_every_1", "", CHANNEL, "", "", "", "", "", "", 0,
                "api01.mihuangame.com", "sys/alipay/submit", 1229));
        // 芝麻炼金金豆夺宝里的小游戏（appId 与游戏中心同一个，频道由调用方覆盖）
        put(new Spec("2021005112626489", "合不过我吧", Vendor.MMHYGAME,
                "hbgwb_game_pass_every_1", "hbgwb_game_xiaochu_every_10", CHANNEL, "1.0.0",
                "", "", "", "", "", 0, "sgxc.xyx.mmhygame.com", "sgxc", 0, 2));
    }

    private static void put(Spec spec) {
        SPECS.put(spec.appId, spec);
    }

    /**
     * authCode 取不到时使用的本机缓存凭据（key 形如 appId:字段名）。
     * 这些值来自真实抓包，有效期有限（openid 一般一年、token 几天），过期后需要重新抓包补充。
     */
    private static final Map<String, String> FALLBACK = new HashMap<>();

    /**
     * 缓存凭据的归属账号（uid）。key 与 FALLBACK 相同。
     * 只有当前登录账号与这里的 uid 一致时才会使用对应凭据，避免换账号后把进度记到别人头上。
     * 未登记的条目一律不使用（日志会提示「未登记归属账号」）。
     */
    private static final Map<String, String> FALLBACK_UID = new HashMap<>();

    private static final java.util.Set<String> FALLBACK_SKIPPED = new java.util.HashSet<>();

    // 0.1853 移植说明：byff 原版这里登记了他自己抓包的缓存凭据（openid/token，归属他的账号），
    // 移植时已全部去掉，不带入本 mod——用别人的凭据会把进度记到别人头上。
    // 本 mod 只走动态 authCode 登录；登录失败时直接跳过（日志说明），不兜底。
    // 0.1854②：这关我很行（dianwanshidai）的 code-invalid 已修——根因是 byff 把 authCode 发到了
    // 登录接口，XR 的登录包体根本不带 authCode（事件体），authCode 只在每次提交时新取一次；
    // 成功判定是 code "0"。见 reportDianwanshidai。
    static {
    }

    static {
    }

    public static Spec specOf(String appId) {
        if (appId == null) {
            return null;
        }
        return SPECS.get(appId.trim());
    }

    public static boolean supports(String appId) {
        return specOf(appId) != null;
    }

    public static String supportedTitles() {
        StringBuilder sb = new StringBuilder();
        for (Spec spec : SPECS.values()) {
            if (sb.length() > 0) {
                sb.append('、');
            }
            sb.append(spec.title);
        }
        return sb.toString();
    }

    /**
     * 从任务描述里取需要完成的次数，如「通过5关」→ 5、「升级30次建筑」→ 30、「完成5次对局」→ 5。
     */
    public static int requiredTimes(String actionDesc) {
        if (actionDesc == null) {
            return 1;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("[0-9]+").matcher(actionDesc);
        while (matcher.find()) {
            try {
                int value = Integer.parseInt(matcher.group());
                if (value >= 1 && value <= 500) {
                    return value;
                }
            } catch (NumberFormatException ignored) { /* 预期失败，不影响主流程 */ }
        }
        return 1;
    }

    /**
     * 上报入口：循环上报进度。
     * <p>0.1885：厂商适配器（见 MiniGameVendorReporter 顶部注册表与 spec-0.1885 §1）：
     * 各厂商的 reportXxx 各自实现自己的登录/上报体，不再传 {@code format}。
     * aslk2018（ASLK_GAME）登录与上报都只走简单体（见 reportGamesapi2；0.1925 改回，
     * 0.1885 的 v3 信封被厂商报 4007）。
     *
     * @return 成功上报的次数
     */
    public static int report(Spec spec, int times) {
        return report(spec, times, false);
    }

    /**
     * 上报入口：循环上报进度（带 F-2 当日去重门控）。
     * <p>0.1934 F-2：{@code dedup} 为真时走当日去重门控（XR db [110]）：执行前查
     * {@code Status.hasFlagToday(key)}，已记则整单返回 0（不上报、不登录、不建会话）；
     * 整单结束、且成功数 &gt; 0、且失败数 &lt; 2 时写盘 {@code Status.flagToday(key)}。
     * 去重键的后缀用动作码（Spec.action；XR 的 lb [405] 路。Spec 里任务名与动作码
     * 两者都有时动作码优先——任务名路只在 reportMiniGame 的 isTask 分支走
     * MiniGameVendorReporter，不走这里）。
     * <p>失败数的口径：各厂商方法只返回成功次数、不回传逐次失败数，这里以未完成次数
     * （{@code times - done}）作失败数的近似——多数厂商方法首败即停，真实失败数
     * ≤ 该值，故该口径只会少写盘（下一轮重报），不会把未完成的任务误标为已做。
     *
     * @param dedup 是否走当日去重门控（XR nb [410] 的 rb）
     * @return 成功上报的次数
     */
    public static int report(Spec spec, int times, boolean dedup) {
        if (spec == null || times <= 0) {
            return 0;
        }
        // F-2 当日去重门控：门控在登录与会话建立之前，已记则整单跳过。
        String dedupKey = null;
        if (dedup) {
            dedupKey = "gameTask::" + spec.appId + "::" + channelOf(spec) + "-" + spec.action;
            if (Status.hasFlagToday(dedupKey)) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]当日已上报，跳过：key=" + dedupKey);
                return 0;
            }
        }
        int done = 0;
        try {
            switch (spec.vendor) {
                case DIANWANSHIDAI:
                    done = reportDianwanshidai(spec, times);
                    break;
                case ASLK_GAME:
                    done = reportGamesapi2(spec, times);
                    break;
                case DEVOURAD:
                    done = reportDevourad(spec, times);
                    break;
                case RAIYANTWAY:
                    done = reportRaiyantway(spec, times);
                    break;
                case MMHYGAME:
                    done = reportMmhygame(spec, times);
                    break;
                case FLYSHEEP:
                    done = reportFlysheep(spec, times);
                    break;
                case MIHUANGAME:
                    done = reportMihuangame(spec, times);
                    break;
                case IGAME58:
                    done = reportIgame58(spec, times);
                    break;
                case CPCHX:
                    done = reportCpchx(spec, times);
                    break;
                case HALIGAME:
                    done = reportHaligame(spec, times);
                    break;
                case ASKB48:
                    done = reportAskb48(spec, times);
                    break;
                case JINGYOU:
                    done = reportJingyou(spec, times);
                    break;
                case ULTRA:
                    done = reportUltra(spec, times);
                    break;
                default:
                    done = 0;
                    break;
            }
        } catch (Throwable t) {
            AntGameLog.exception("游戏中心[" + spec.title + "]厂商上报", "厂商接口", t,
                    "本轮上报按未完成返回");
            return 0;
        }
        // F-2：整单结束、成功数 > 0 且失败数（以未完成次数计）< 2 时写当日标记。
        if (dedup && dedupKey != null && done > 0 && Math.max(0, times - done) < 2) {
            Status.flagToday(dedupKey);
        }
        return done;
    }

    // ---------------------------------------------------------------- 各厂商实现

    private static int reportDianwanshidai(Spec spec, int times) {
        // 2026-12-12 修正：0.1854② 把 XR dianwanshidai 的登录/提交包体读反了（闭包序号
        // 与打印函数号差 2，按语义对齐：登录 buildData={userType:"31",appId,code:授权码}、
        // 登录 extractor=code "0" 取顶层 openId、提交 buildData=事件体{openId,eventId,
        // EventFinishChannel,AlipayUserId:"",EventFinishDate,OutBizNo:"SB_"+秒}、
        // 提交 extractor=code "0"）。旧实现登录发事件体（无 code）被服务端判 code-invalid，
        // 这关我很行分身连败 33 次、XR 主号同日正常。
        String base = "https://platformv2.dianwanshidai.com";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("appid", spec.appId);
        headers.put("app-id", spec.appId);
        headers.put("bgid", spec.bgid);
        headers.put("x-release-type", "ONLINE");
        headers.put("referer", referer(spec.appId, spec.version));
        headers.put("User-Agent", userAgent());

        // 登录一次：{userType:"31",appId,code:授权码}；成功 = code "0"，取顶层 openId
        String loginCode = authCode(spec.appId);
        if (loginCode.isEmpty()) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到authCode，跳过");
            return 0;
        }
        String loginBody = dianwanshidaiLoginBody(spec.appId, loginCode);
        String loginResp = http(base + "/api_v2/v1/user/login", headers, loginBody, "POST");
        // 实证（2026-12-12 分身）：登录成功回 code 200、openid 在 data.openid；
        // XR extractor 的 code "0" 判定与现行服务端不符，0/200 都认。
        String openId = "";
        if (isCodeZero(loginResp) || isCode200(loginResp)) {
            openId = valueByPath(loginResp, "data", "openid");
            if (openId.isEmpty()) {
                openId = valueByPath(loginResp, "openId");
            }
            if (openId.isEmpty()) {
                openId = valueByPath(loginResp, "data", "openId");
            }
        }
        if (openId.isEmpty()) {
            MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到凭据", loginResp);
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，跳过(bgid=" + spec.bgid + ",action=" + spec.action + ")");
            return 0;
        }
        logLoginIdentity(spec, "openid", openId);
        int done = 0;
        for (int i = 0; i < times; i++) {
            // 提交：事件体发给 /ZfbSop/behavior；成功 = code "0"
            String body = dianwanshidaiSubmitBody(spec, openId);
            String resp = http(base + "/api_v2/v1/ZfbSop/behavior", headers, body, "POST");
            if (isCodeZero(resp) || isCode200(resp)) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    /** dianwanshidai 登录包体（XR 登录 buildData）：{userType:"31",appId,code:授权码}。 */
    private static String dianwanshidaiLoginBody(String appId, String code) {
        return "{\"userType\":\"31\",\"appId\":\"" + appId + "\",\"code\":\"" + code + "\"}";
    }

    /**
     * dianwanshidai 提交包体：{openid,action_code,channel}。
     * 事件体{openId,eventId,...}实证被服务端回「参数不全」（2026-12-12 分身这关我很行）；
     * 本形态同日农场织织乐经 MiniGameVendorReporter 上报成功 8 次，服务端认。
     */
    private static String dianwanshidaiSubmitBody(Spec spec, String openId) {
        return "{\"openid\":\"" + openId + "\",\"action_code\":\"" + spec.action
                + "\",\"channel\":\"" + channelOf(spec) + "\"}";
    }

    /** 响应 code 是否为 "0"（字符串 "0" 或数字 0 都认，valueByPath 的 optString 会统一转成 "0"）。 */
    private static boolean isCodeZero(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        return "0".equals(valueByPath(resp, "code"));
    }

    private static boolean isCode200(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        return "200".equals(valueByPath(resp, "code"));
    }

    /**
     * ASLK_GAME（gamesapi2）上报。
     * <p>0.1925：登录只走简单体（成功判据为响应 {@code code==1} 且 {@code data.token} 非空）；
     * 上报改回简单体（头带 {@code authorization: token}，token 不在体内，成功判据为
     * 响应 JSON {@code code==1}）。0.1885 的 v3 信封被厂商报 4007；简单体在 2026-12-05
     * 三路脚本验证里回 code=1 且服务端记账。
     */
    private static int reportGamesapi2(Spec spec, int times) {
        String code = authCode(spec.appId);
        if (code.isEmpty()) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到authCode，跳过");
            return 0;
        }
        // 0.1871①：versionApp 只取表词条的 clientVersion（无则不发）；不再默认 "4.4.5"。
        String versionApp = MiniGameVendorReporter.versionAppOf(spec.appId);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("x-release-type", "ONLINE");
        headers.put("User-Agent", userAgent());
        headers.put("qy-appid", spec.appId);
        headers.put("qy-rid", UUID.randomUUID().toString());
        String loginResp = http("https://gamesapi2.aslk2018.com/v2/game/login", headers,
                MiniGameVendorReporter.gamesapi2LoginBody(spec.appId, versionApp, code,
                        channelOf(spec), HotConfig.defaults()), "POST");
        String token = valueByPath(loginResp, "data", "token");
        boolean loginOk = "1".equals(valueByPath(loginResp, "code")) && !token.isEmpty();
        if (!loginOk) {
            MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录失败", loginResp);
            return 0;
        }

        headers.remove("qy-appid");
        headers.remove("qy-rid");
        headers.put("authorization", token);
        headers.put("referer", referer(spec.appId, spec.version));
        int done = 0;
        for (int i = 0; i < times; i++) {
            String body = MiniGameVendorReporter.gamesapi2SubmitBody(spec.appId,
                    spec.action, channelOf(spec));
            String resp = http("https://gamesapi2.aslk2018.com/v2/zfb/taskReport", headers, body, "POST");
            // 简单体成功判据为响应 JSON code==1。
            boolean once = resp != null && "1".equals(valueByPath(resp, "code"));
            if (once) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    private static int reportDevourad(Spec spec, int times) {
        String code = authCode(spec.appId);
        String secret = spec.secret;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("User-Agent", userAgent());

        // 协议实现与任务列表共用，见 MiniGameVendorReporter.devouradLogin / devouradSubmit
        String openId = "";
        if (!code.isEmpty()) {
            try {
                String resp = MiniGameVendorReporter.devouradLogin(spec.appId, secret, code, headers, true);
                openId = valueByPath(resp, "data", "open_id");
                if (openId.isEmpty()) {
                    openId = valueByPath(resp, "data", "openId");
                }
            } catch (Throwable t) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]devourad 登录异常: " + t);
            }
        }
        if (openId.isEmpty()) {
            openId = fallback(spec.appId, "openid");
            if (openId.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，跳过");
                return 0;
            }
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，使用本机缓存凭据");
        }

        int done = 0;
        for (int i = 0; i < times; i++) {
            String resp;
            try {
                resp = MiniGameVendorReporter.devouradSubmit(spec.appId, secret, channelOf(spec),
                        spec.action, openId, headers);
            } catch (Throwable t) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]上报异常: " + t);
                break;
            }
            if (resp != null && resp.contains("\"code\":1")) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    private static int reportRaiyantway(Spec spec, int times) {
        String code = authCode(spec.appId);
        String openId = "";
        if (!code.isEmpty()) {
            String url = "https://cbqta.rayiantway.com:8525/MiniGameServer/minigame/login.do?"
                    + MiniGameVendorReporter.raiyantwayLoginQuery(spec.appId, "31", code);
            String resp = http(url, null, null, "GET");
            openId = valueByPath(resp, "openId");
            if (openId.isEmpty()) {
                openId = valueByPath(resp, "data", "openId");
            }
        }
        if (openId.isEmpty()) {
            openId = fallback(spec.appId, "openid");
            if (openId.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，跳过");
                return 0;
            }
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，使用本机缓存凭据");
        }

        String action = spec.action;
        boolean switched = false;
        int done = 0;
        int guard = 0;
        while (done < times && guard++ < times * 2 + 5) {
            String encoded = MiniGameVendorReporter.raiyantwayEncode(
                    MiniGameVendorReporter.raiyantwayPlainBody(spec.appId, openId, action,
                            channelOf(spec), UUID.randomUUID().toString().replace("-", "")));
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/x-www-form-urlencoded");
            headers.put("User-Agent", userAgent());
            String body = "ENCODE_DATA=" + urlEncode(encoded);
            String resp = http("https://cbqta.rayiantway.com:8525/MiniGameServer/alipay/reportGameAction",
                    headers, body, "POST");
            if (resp != null && resp.contains("\"code\":\"0\"")) {
                done++;
                progress(spec, done, times);
                TimeUtil.sleep(1200);
                continue;
            }
            if (resp != null && resp.contains("白名单") && !switched && !spec.altAction.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]行动编码未在白名单，改用备用编码 " + spec.altAction);
                action = spec.altAction;
                switched = true;
                continue;
            }
            MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
            break;
        }
        return done;
    }

    private static int reportMmhygame(Spec spec, int times) {
        String code = authCode(spec.appId);
        String token = "";
        String lastLogin = "";
        // hbgwb SDK：serverUrl 取自包体 GAME_INFO_DATA[CHANNEL_GAMETYPE.xxx].serverUrl，
        // 这一族并不统一 —— 简直是天才（JZSTC）在 lgsg，合不过我吧（HBGWB）在 sgxc。
        // packageType 同理（两个都是 2），域名与 packageType 错配时服务端回 not found packageType:0。
        String host = spec.host == null || spec.host.isEmpty() ? "sgxc.xyx.mmhygame.com" : spec.host;
        String basePath = spec.submitPath == null || spec.submitPath.isEmpty() ? "sgxc" : spec.submitPath;
        String base = "https://" + host + "/" + basePath;
        int pkgType = spec.packageType;
        String ver = spec.version == null || spec.version.isEmpty() ? "1.0.0" : spec.version;
        if (!code.isEmpty()) {
            String[] bodies = new String[]{
                    // 包体原文（engine/game.js 的 zfb.login 分支）：
                    // h = {packageType:l, code:authCode, version:App.VERSION, type:ELoginType.ZFBLogin=7}
                    MiniGameVendorReporter.mmhygameLoginBody(code, ver, pkgType),
                    "{\"packageType\":" + pkgType + ",\"code\":\"" + code + "\",\"version\":\"" + ver + "\",\"type\":7,\"serverId\":0}",
                    "{\"code\":\"" + code + "\",\"appId\":\"" + spec.appId + "\"}",
                    "{\"code\":\"" + code + "\"}"
            };
            Map<String, String> formHeaders = new LinkedHashMap<>();
            Map<String, String> jsonHeaders = new LinkedHashMap<>();
            jsonHeaders.put("Content-Type", "application/json");
            for (String body : bodies) {
                // 真机抓包（09:50:08）确认：简直是天才自己登录打的就是
                // https://lgsg.xyx.mmhygame.com/lgsg/login，响应根级 token + player.openId="2:<uid>"。
                // JSON 编码可被解析；表单编码会落到 openId is empty 分支，所以先试 JSON。
                String resp = http(base + "/login", jsonHeaders, body, "POST");
                lastLogin = (lastLogin.isEmpty() ? "" : lastLogin + " | ") + "json:" + resp;
                token = valueByPath(resp, "token");
                if (!token.isEmpty()) {
                    break;
                }
                resp = http(base + "/login", formHeaders, body, "POST");
                lastLogin = lastLogin + " | form:" + resp;
                token = valueByPath(resp, "token");
                if (!token.isEmpty()) {
                    break;
                }
            }
        }
        if (token.isEmpty()) {
            token = fallback(spec.appId, "token");
            if (token.isEmpty()) {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到凭据", lastLogin);
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到token，跳过(action=" + spec.action + ")");
                return 0;
            }
            MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到凭据", lastLogin);
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到token，使用本机缓存凭据");
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Authorization", "Bearer " + token);
        headers.put("User-Agent", userAgent());
        int done = 0;
        logLoginIdentity(spec, "token", token);
        for (int i = 0; i < times; i++) {
            String payload = MiniGameVendorReporter.mmhygameSubmitBody(spec.action, channelOf(spec));
            String url = mmhyLink(base + "/api/reqZfbGameEvent", payload, headers);
            String resp = http(url, headers, payload, "POST");
            if (isMmhySuccess(resp)) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        // 2026-11-22 实测（炼金金豆 ZHIMA 任务）：厂商事件上报后支付宝不落账，
        // 真机抓包确认游戏本体启动会再打 reqUpdateData / reqActivity2Info /
        // reqZfbGamingCommunityAward（支付宝社区奖励查询），这组「进游戏」会话
        // 才触发厂商向支付宝补报。这里按同一顺序补发。
        if (done > 0) {
            mmhyEnterCalls(spec, base, headers);
        }
        return done;
    }

    /** mmhygame 启动会话：游戏启动时的三个 api 调用（mmhyLink 签名 + Bearer token）。 */
    private static void mmhyEnterCalls(Spec spec, String base, Map<String, String> headers) {
        try {
            String[] enterPaths = {
                    "/api/reqUpdateData",
                    "/api/reqActivity2Info",
                    "/api/reqZfbGamingCommunityAward"
            };
            for (String path : enterPaths) {
                String url = mmhyLink(base + path, "{}", headers);
                String resp = http(url, headers, "{}", "POST");
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]mmhygame 启动会话 " + path);
                TimeUtil.sleep(400);
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]mmhygame 启动会话异常: " + t);
        }
    }

    private static Map<String, String> getHeaders(Spec spec) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", userAgent());
        headers.put("x-release-type", "ONLINE");
        headers.put("referer", referer(spec.appId, spec.version));
        return headers;
    }

    /**
     * askb48（爱思客 SDKS：sdk.askb48.com）：get_ali_openid_1.php 用 auth_code 换 open_id →
     * ali_action_finish_channel.php 绑定频道 → ali_submit_1.php 上报行为。
     * 该 SDK 的 action 形如 <短名>_game_<动作>_every_N，每次提交代表 N 次行为，所以提交次数 = ceil(需要的次数 / N)。
     */
    private static int reportAskb48(Spec spec, int times) {
        String openId = "";
        String code = authCode(spec.appId);
        String gameid = spec.gid;
        if (!code.isEmpty() && !gameid.isEmpty()) {
            String url = "https://sdk.askb48.com/game/pc/get_ali_openid_1.php?code=" + code
                    + "&pf=zfb&gameid=" + gameid;
            String resp = http(url, getHeaders(spec), null, "GET");
            openId = valueByPath(resp, "alipay_system_oauth_token_response", "open_id");
            if (openId.isEmpty()) {
                openId = valueByPath(resp, "open_id");
            }
            if (openId.isEmpty()) {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到凭据", resp);
            } else {
                http("https://sdk.askb48.com/game/pc/ali_action_finish_channel.php?action_finish_channel="
                        + channelOf(spec) + "&gameid=" + gameid + "&open_id=" + openId,
                        getHeaders(spec), null, "GET");
            }
        }
        if (openId.isEmpty()) {
            openId = fallback(spec.appId, "open_id");
            if (openId.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，跳过");
                return 0;
            }
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，使用本机缓存凭据");
        }

        int every = 1;
        java.util.regex.Matcher em = java.util.regex.Pattern.compile("_every_(\\d+)$").matcher(spec.action);
        if (em.find()) {
            try {
                every = Math.max(1, Integer.parseInt(em.group(1)));
            } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        }
        int submits = Math.max(1, (times + every - 1) / every);

        int done = 0;
        for (int i = 0; i < submits; i++) {
            String url = "https://sdk.askb48.com/game/pc/ali_submit_1.php?app_id=" + spec.appId
                    + "&open_id=" + openId
                    + "&action_code=" + spec.action
                    + "&action_finish_date=" + System.currentTimeMillis()
                    + "&action_finish_channel=" + channelOf(spec)
                    + "&gameid=" + gameid;
            String resp = http(url, getHeaders(spec), null, "GET");
            if (resp != null && resp.contains("\"code\":\"10000\"")) {
                done++;
                progress(spec, done, submits);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
                // 一次提交代表 every 次行为，调用方拿返回值与「需要的行为次数」比，所以换算回行为数
        return Math.min(times, done * every);
    }

    /** haligame：get_openid.php 用 auth_code 换 open_id → user_action_submit.php（表单）上报。 */
    private static int reportHaligame(Spec spec, int times) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        headers.put("User-Agent", userAgent());
        headers.put("referer", referer(spec.appId, spec.version));

        String openId = "";
        String code = authCode(spec.appId);
        if (!code.isEmpty()) {
            // 包体原文：my.request({url: curDomain + "ajax/get_openid.php", data: {auth_code: resCode}})
            // my.request 默认 GET，参数走 query，所以这里必须先 GET（POST 一律回「缺少参数」）
            String getUrl = "https://zf.haligame.com/ajax/get_openid.php?auth_code=" + urlEncode(code);
            String getResp = http(getUrl, headers, null, "GET");
            openId = valueByPath(getResp, "data", "open_id");
            if (openId.isEmpty()) {
                openId = valueByPath(getResp, "open_id");
            }
            if (openId.isEmpty()) {
                try {
                    JSONObject node = new JSONObject(getResp).optJSONObject("data");
                    if (node != null) {
                        openId = node.optString("open_id", node.optString("openId", ""));
                    }
                } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            }
            String resp = getResp;
            if (openId.isEmpty()) {
                Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
                jsonHeaders.put("Content-Type", "application/json; charset=utf-8");
                String plain = http("https://zf.haligame.com/ajax/get_openid.php", jsonHeaders,
                        MiniGameVendorReporter.haligameLoginBody(code), "POST");
                openId = valueByPath(plain, "data", "open_id");
                if (openId.isEmpty()) {
                    openId = valueByPath(plain, "open_id");
                }
                if (openId.isEmpty()) {
                    MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到openid", resp + "\n第二路：" + plain);
                }
            }
        }
        if (openId.isEmpty()) {
            openId = fallback(spec.appId, "open_id");
            if (openId.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，跳过");
                return 0;
            }
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，使用本机缓存凭据");
        }

        int done = 0;
        logLoginIdentity(spec, "open_id", openId);
        for (int i = 0; i < times; i++) {
            String body = MiniGameVendorReporter.haligameSubmitBody(spec.action, channelOf(spec),
                    openId, true);
            String resp = http("https://zf.haligame.com/ajax/user_action_submit.php",
                    headers, body, "POST");
            if (resp != null && resp.contains("\"code\":\"10000\"")) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        // 2026-11-22 实测（炼金金豆 ZHIMA 任务）：只做 action_submit 时厂商收下动作但支付宝不落账
        // （页面一直「去完成」），玩家用手机点「去完成」拉起游戏本体后立刻 FINISHED。
        // 抓包显示游戏启动会发三个无签名 GET（玩家数据/玩家回流/支付宝礼包查询），
        // 正是这组「进游戏」事件让厂商服务端向支付宝补报进度。这里按同一顺序补发。
        if (done > 0) {
            haligameEnterCalls(spec, openId, headers);
        }
        return done;
    }

    /** haligame 启动会话：真实游戏启动时的三个 GET（uid 即 open_id），触发厂商向支付宝补报。 */
    private static void haligameEnterCalls(Spec spec, String openId, Map<String, String> headers) {
        try {
            String uid = urlEncode(openId);
            String[] enterUrls = {
                    "https://server8.haligame.com:39110/get_user_data?uid=" + uid,
                    "https://zfbu2.haligame.com:39003/player_return?uid=" + uid,
                    "https://zfbgift.haligame.com:39667/get_alipay_gift_data?uid=" + uid
            };
            for (String url : enterUrls) {
                String resp = http(url, headers, null, "GET");
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]haligame 启动会话 "
                        + AntGameLog.urlLabel(url));
                TimeUtil.sleep(400);
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]haligame 启动会话异常: " + t);
        }
    }

    /** cpchxapi：auth/login-ali 用 authCode 换 JWT → analytics/ali-report（Bearer 鉴权）。 */
    private static int reportCpchx(Spec spec, int times) {
        String base = "https://cpchxapi.dianwanshidai.com/app-api/game";
        Map<String, String> loginHeaders = new LinkedHashMap<>();
        loginHeaders.put("Content-Type", "application/json; charset=utf-8");
        loginHeaders.put("User-Agent", userAgent());
        loginHeaders.put("referer", referer(spec.appId, spec.version));

        String token = "";
        String code = authCode(spec.appId);
        if (!code.isEmpty()) {
            String body = MiniGameVendorReporter.cpchxLoginBody(spec.appId, code);
            String resp = http(base + "/auth/login-ali", loginHeaders, body, "POST");
            token = valueByPath(resp, "data", "token");
            if (token.isEmpty()) {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到凭据", resp);
            }
        }
        if (token.isEmpty()) {
            token = fallback(spec.appId, "token");
            if (token.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到token，跳过");
                return 0;
            }
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到token，使用本机缓存凭据");
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("Authorization", "Bearer " + token);
        headers.put("User-Agent", userAgent());
        int done = 0;
        for (int i = 0; i < times; i++) {
            String body = MiniGameVendorReporter.cpchxSubmitBody(spec.action, channelOf(spec));
            String resp = http(base + "/analytics/ali-report", headers, body, "POST");
            if (resp != null && resp.contains("\"code\":0")) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    private static boolean isMmhySuccess(String resp) {
        if (resp == null) {
            return false;
        }
        String text = resp.trim();
        if (text.startsWith("HTTP_ERROR")) {
            return false;
        }
        if (text.startsWith("{")) {
            try {
                JSONObject json = new JSONObject(text);
                if (json.length() == 0) {
                    return true;
                }
                if (json.has("code")) {
                    return json.optInt("code", -1) == 0;
                }
                if (json.has("errno")) {
                    return json.optInt("errno", -1) == 0;
                }
                return false;
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    private static int reportFlysheep(Spec spec, int times) {
        String code = authCode(spec.appId);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("User-Agent", userAgent());

        String token = "";
        String openId = "";
        String userId = "";
        if (!code.isEmpty()) {
            JSONObject body = new JSONObject();
            try {
                body.put("appid", spec.appId);
                body.put("token_type", 1);
                body.put("code", code);
            } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            String resp = http("https://api.flysheeep.com/api/tapaway/get_ali_token",
                    headers, body.toString(), "POST");
            token = firstValue(resp, "data", "access_token", "token");
            openId = firstValue(resp, "data", "open_id", "openId");
            userId = firstValue(resp, "data", "user_id", "userId");
        }
        if (token.isEmpty() || openId.isEmpty()) {
            String cachedToken = fallback(spec.appId, "token");
            String cachedOpenId = fallback(spec.appId, "openid");
            if (cachedToken.isEmpty() || cachedOpenId.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到凭据，跳过");
                return 0;
            }
            token = cachedToken;
            openId = cachedOpenId;
            userId = fallback(spec.appId, "user_id");
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到凭据，使用本机缓存凭据");
        }

        int done = 0;
        for (int i = 0; i < times; i++) {
            JSONObject body = new JSONObject();
            try {
                body.put("appid", spec.appId);
                body.put("openid", openId);
                body.put("action_code", spec.action);
                body.put("action_finish_channel", channelOf(spec));
                if (!userId.isEmpty()) {
                    body.put("user_id", userId);
                }
                body.put("token", token);
                body.put("biz_no", openId + "_" + spec.action + "_" + System.currentTimeMillis());
            } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            String resp = http("https://api.flysheeep.com/api/ali/ali_submit_v3",
                    headers, body.toString(), "POST");
            if (resp != null && resp.contains("\"code\":200")) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    private static int reportMihuangame(Spec spec, int times) {
        String code = authCode(spec.appId);
        // AG 的 http() 在此处传空 header（默认表单编码），先码 appId 变体再裸 code
        Map<String, String> loginHeaders = new LinkedHashMap<>();
        loginHeaders.put("Content-Type", "application/json");
        String loginBase = "https://" + (spec.host.isEmpty() ? "tttp01.mihuangame.com" : spec.host);

        String authentication = "";
        String lastLogin = "";
        if (!code.isEmpty()) {
            String[] bodies = new String[]{
                    MiniGameVendorReporter.mihuangameLoginBody(code,
                            spec.channelAppId > 0 ? String.valueOf(spec.channelAppId) : ""),
                    "{\"channelAppId\":" + Math.max(spec.channelAppId, 0) + ",\"code\":\"" + code
                            + "\",\"appId\":\"" + spec.appId + "\"}",
                    "{\"code\":\"" + code + "\"}",
                    "{\"authCode\":\"" + code + "\"}"
            };
            for (String body : bodies) {
                String resp = http(loginBase + "/api/v2/sys/user/login", loginHeaders, body, "POST");
                lastLogin = resp;
                authentication = valueByPath(resp, "data", "authentication");
                if (!authentication.isEmpty()) {
                    break;
                }
            }
        }
        if (authentication.isEmpty()) {
            authentication = fallback(spec.appId, "authentication");
            if (authentication.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到authentication，跳过");
                return 0;
            }
            MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]登录未取到凭据", lastLogin);
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到authentication，使用本机缓存凭据");
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("authentication", authentication);
        headers.put("User-Agent", userAgent());

        // 赵云与阿斗这类变体没有 tpfy 会话，直接打 sys/alipay/submit
        boolean custom = !spec.submitPath.isEmpty();
        if (!custom) {
            http(loginBase + "/api/v2/tpfy/game/start", headers, "{}", "POST");
        }

        int done = 0;
        for (int i = 0; i < times; i++) {
            String body;
            if (custom) {
                body = MiniGameVendorReporter.mihuangameSubmitBody(spec.action, channelOf(spec),
                        System.currentTimeMillis());
            } else if (spec.propertyKey.isEmpty()) {
                body = "{\"eventId\":\"" + spec.action + "\",\"eventFinishChannel\":\"" + channelOf(spec) + "\"}";
            } else {
                body = "{\"eventId\":\"" + spec.action + "\",\"eventFinishChannel\":\"" + channelOf(spec)
                        + "\",\"propertyMap\":[{\"key\":\"" + spec.propertyKey + "\",\"value\":\"1\"}]}";
            }
            String resp = http(loginBase + "/api/v2/" + (custom ? spec.submitPath : "sys/alipay/point"),
                    headers, body, "POST");
            if (resp != null && (resp.contains("\"code\":0") || resp.trim().equals("{}"))) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    private static int reportIgame58(Spec spec, int times) {
        String code = authCode(spec.appId);
        String openId = "";
        String uuid = "";
        String umid = spec.umid;
        // 2026-11-18 22:42 抓包结论：getOpenId / login 都必须带 platform/channel/umid 头，
        // 否则服务端直接 500「Missing request header 'platform'」，以前一直是走缓存凭据的。
        Map<String, String> baseHeaders = new LinkedHashMap<>();
        baseHeaders.put("Content-Type", "application/json; charset=utf-8");
        baseHeaders.put("channel", "zhifubao");
        baseHeaders.put("platform", "1");
        baseHeaders.put("umid", umid);
        baseHeaders.put("x-release-type", "ONLINE");
        baseHeaders.put("User-Agent", userAgent());
        String uuidCache = fallback(spec.appId, "uuid");
        if (!uuidCache.isEmpty()) {
            baseHeaders.put("uuid", uuidCache);
        }
        if (!code.isEmpty()) {
            String resp = http("https://aa.igame58.com/mini/three/getOpenId?code=" + urlEncode(code),
                    baseHeaders, null, "GET");
            openId = valueByPath(resp, "data", "open_id");
            if (openId.isEmpty()) {
                openId = valueByPath(resp, "data", "openId");
            }
            if (openId.isEmpty()) {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]getOpenId 未取到openid", resp);
            }
        }
        if (openId.isEmpty()) {
            openId = fallback(spec.appId, "openid");
            uuid = fallback(spec.appId, "uuid");
            if (openId.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，跳过");
                return 0;
            }
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]登录未取到openid，使用本机缓存凭据");
        }

        int gameVersion = spec.gameVersion > 0 ? spec.gameVersion : 25;
        Map<String, String> loginHeaders = new LinkedHashMap<>(baseHeaders);
        if (!openId.isEmpty()) {
            loginHeaders.put("openId", openId);
            logLoginIdentity(spec, "openid", openId);
        }
        String loginUrl = "https://aa.igame58.com/mini/login/login?dataVersion=0&gameVersion=" + gameVersion
                + "&newArchiveVersion=1&time=" + System.currentTimeMillis();
        if (uuid.isEmpty() || !code.isEmpty()) {
            for (int attempt = 0; attempt < 2 && uuid.isEmpty(); attempt++) {
                if (attempt == 1) {
                    // 2026-11-18 23:15 分身实测：login 自身就要求 uuid 请求头（缺则 500
                    // "Missing request header 'uuid'"）。本账号从没登录过时没有历史 uuid，
                    // 这里生成一个 32 位随机串当「安装标识」，服务端会回真正的 uuid。
                    String gen = randomUuid();
                    loginHeaders.put("uuid", gen);
                    AntGameLog.runtime("游戏中心🎮[" + spec.title + "]login 缺 uuid，用随机安装标识重试");
                }
                String resp = http(loginUrl, loginHeaders, null, "GET");
                String freshUuid = valueByPath(resp, "data", "uuid");
                if (freshUuid.isEmpty()) {
                    freshUuid = valueByPath(resp, "uuid");
                }
                if (freshUuid.isEmpty()) {
                    MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]login 未取到uuid", resp);
                }
                if (!freshUuid.isEmpty()) {
                    uuid = freshUuid;
                }
            }
        }
        if (uuid.isEmpty()) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]未取到uuid，跳过");
            return 0;
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("Cache-Control", "no-cache");
        headers.put("appid", spec.appId);
        headers.put("openId", openId);
        headers.put("channel", "zhifubao");
        headers.put("platform", "1");
        headers.put("umid", umid);
        headers.put("uuid", uuid);
        headers.put("versionCode", String.valueOf(gameVersion));
        headers.put("h5Support", "1");
        headers.put("language", "zh-Hans");
        headers.put("device", deviceJson());
        headers.put("trackChannel", spec.channel);
        headers.put("adid", "ch_appcenter__chsub_9patch");
        headers.put("User-Agent", userAgent());

        int done = 0;
        for (int i = 0; i < times; i++) {
            String body = MiniGameVendorReporter.igame58SubmitBody(spec.action, channelOf(spec),
                    false, "");
            String resp = http("https://aa.igame58.com/mini/three/ali/action/submit",
                    headers, body, "POST");
            if (resp != null && resp.contains("\"10000\"")) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", resp);
                break;
            }
            TimeUtil.sleep(1200);
        }
        return done;
    }

    // ---------------------------------------------------------------- 工具方法

    /** 生成 32 位随机字母数字串，用作 igame58 首次登录时的 uuid「安装标识」 */
    private static String randomUuid() {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        java.util.Random r = new java.util.Random();
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) {
            sb.append(chars.charAt(r.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static void progress(Spec spec, int done, int times) {
        AntGameLog.runtime("游戏中心🎮[" + spec.title + "]进度 " + done + "/" + times);
    }

    private static String authCode(String appId) {
        try {
            String code = AuthCodeHelper.getAuthCode(appId);
            if (code == null) {
                AntGameLog.runtime("游戏中心🎮authCode 为空(appId=" + appId + ")，该小程序在本账号下可能还没授权过");
                return "";
            }
            if (code.trim().isEmpty()) {
                AntGameLog.runtime("游戏中心🎮authCode 为空(appId=" + appId + ")，该小程序在本账号下可能还没授权过");
            }
            return code.trim();
        } catch (Throwable t) {
            AntGameLog.runtime("getAuthCode " + appId + " err: " + t);
            return "";
        }
    }

    /** 登录凭据只记取到了没和长度：值前缀、uid 都不进日志（2026-12-18） */
    private static void logLoginIdentity(Spec spec, String field, String value) {
        AntGameLog.runtime("游戏中心🎮[" + spec.title + "]" + field + " 已取到（长度"
                + (value == null ? 0 : value.length()) + "）");
    }

    private static String fallback(String appId, String key) {
        String value = FALLBACK.get(appId + ":" + key);
        if (value == null || value.isEmpty()) {
            return "";
        }
        String owner = FALLBACK_UID.get(appId + ":" + key);
        String current = "";
        try {
            current = UserIdMap.getCurrentUid();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        if (owner == null || owner.isEmpty()) {
            if (FALLBACK_SKIPPED.add(appId + ":unregistered")) {
                AntGameLog.runtime("游戏中心🎮[" + appId + "]缓存凭据未登记归属账号，已跳过（避免记到别的账号）");
            }
            return "";
        }
        if (!owner.equals(current)) {
            if (FALLBACK_SKIPPED.add(appId + ":" + current)) {
                AntGameLog.runtime("游戏中心🎮[" + appId + "]缓存凭据属于其他账号，已跳过（避免把进度记到别的账号）");
            }
            return "";
        }
        return value;
    }

    private static String referer(String appId, String version) {
        String ver = version == null || version.isEmpty() ? "" : version + "/";
        return "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "/" + ver + "index.html";
    }

    private static String userAgent() {
        String ua = "Mozilla/5.0 (Linux; U; Android 15; zh-CN; PLR110 Build/AP3A.240905.015) AppleWebKit/537.36"
                + " (KHTML, like Gecko) Version/4.0 Chrome/114.0.5735.196 UCBrowser/14.9.0.1 Mobile Safari/537.36";
        String version = "12.12.1.8000";
        try {
            String hookVersion = ApplicationHook.getAlipayVersion().getVersionString();
            if (hookVersion != null && !hookVersion.isEmpty()) {
                version = hookVersion;
            }
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return ua + " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + version + ") AlipayClient/" + version;
    }

    private static String deviceJson() {
        JSONObject device = new JSONObject();
        try {
            device.put("sdkVersion", android.os.Build.VERSION.SDK_INT);
            device.put("platformVersion", android.os.Build.VERSION.RELEASE);
            device.put("androidVersion", android.os.Build.VERSION.RELEASE);
            device.put("model", android.os.Build.MODEL);
            device.put("networkType", "wifi");
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return device.toString();
    }

    /**
     * mmhygame（hbgwb SDK，engine/game.js 原文）的请求签名：
     * nonce = Math.random().toString(36).substring(2,10)（8 位）、timestamp = Date.now()（毫秒），
     * sign = md5Base64("nonce=<nonce>&timestamp=<ts>" + body + "35301dd88a274e269")，
     * URL 追加 ?nonce=&timestamp=，header 带 x-signature。
     */
    private static String mmhyLink(String base, String body, Map<String, String> headers) {
        try {
            String nonce = Long.toString(Math.abs(new java.util.Random().nextLong()), 36);
            if (nonce.length() > 8) {
                nonce = nonce.substring(0, 8);
            }
            String ts = String.valueOf(System.currentTimeMillis());
            String plain = "nonce=" + nonce + "&timestamp=" + ts + body + "35301dd88a274e269";
            byte[] digest = MessageDigest.getInstance("MD5").digest(plain.getBytes(StandardCharsets.UTF_8));
            headers.put("x-signature", android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP));
            return base + "?nonce=" + nonce + "&timestamp=" + ts;
        } catch (Throwable t) {
            return base;
        }
    }

    private static String md5(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                String hex = Integer.toHexString(b & 0xFF);
                if (hex.length() == 1) {
                    sb.append('0');
                }
                sb.append(hex);
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String urlEncode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8");
        } catch (Throwable t) {
            return text;
        }
    }

    // ---------------------------------------------------------------- JINGYOU（pt-sdk-api.jingyougz.com）
    // 「解压俄罗斯方块 jyelsfk」等悠悠(jingyou)系小游戏：客户端调用 JYSDK.submitEvent("action_report",
    // {action_code})，落到 https://pt-sdk-api.jingyougz.com/api/v1/platform/action_report。
    // 签名 = md5(白名单字段按 key 排序拼 k=v& … + app_key)，已用真机抓到的请求逐字节验证通过。

    private static final String JY_BASE = "https://pt-sdk-api.jingyougz.com";
    /**
     * XR [418]：app_id 取各游戏的 sdkAppId，不是支付宝 appId。
     * 小鸡方块拼图 1760063194（dis cpool 132；[418] L16232），解压俄罗斯方块 1750390480（cpool 134；L16265）。
     */
    private static String jySdkAppId(Spec spec) {
        if ("2021005197696986".equals(spec.appId)) {
            return "1760063194";
        }
        return "1750390480";
    }
    private static final String JY_APP_KEY = "ofHCFJVjdl7Wr169G5uSOmXjKaMEIniT";
    private static final String JY_CHANNEL_ID = "1036";
    private static final String JY_SDK_TYPE = "minigame";
    private static final String JY_SDK_VER = "1.4.16";
    private static final String JY_CLIENT_VER = "7.2.5";
    private static final String JY_PREF = "sesame_jingyou_sdk";
    private static final String[] JY_SIGN_KEYS = {"app_id", "channel_id", "aid", "ad_group", "sdk_ver",
            "sdk_type", "client_ver", "t", "trace_id", "device_id", "os", "os_ver"};
    private static final String JY_NUMBER_KEYS = ",t,aid,ad_group,user_id,from_share_ad_group,from_share_aid,from_share_image_id,";

    private static int reportJingyou(Spec spec, int times) {
        String uid = UserIdMap.getCurrentUid();
        if (uid == null) {
            uid = "";
        }
        String channel = channelOf(spec);
        String openId = jyLoad(uid, "open_id");
        String userId = jyLoad(uid, "user_id");
        String token = "";
        // 本轮登录拿到的服务端值（仅本轮有效，不持久化；XR [154] 会话也是按轮缓存的）：
        String deviceId = "";   // init 下发的 device_id（XR [151]）
        String pfOpenId = "";   // 登录响应 data.user.pf_openid（XR [153]）
        if (openId.isEmpty()) {
            String authCode = AuthCodeHelper.getAuthCode(spec.appId);
            if (authCode == null || authCode.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]未取到支付宝授权码，跳过(action=" + spec.action + ")");
                return 0;
            }
            // --- 第 1 步 init（XR [150]/[151]，新增）：取服务端下发的 device_id ---
            // 同一份 base 体复用于 init 与 login（XR [150] 把体存进上下文 baseData，[152] 复制它）；
            // jyPost 不改传入的 params（内部复制后签名），复用是安全的。
            Map<String, String> params = jyBaseParams(spec, uid, "", channel);
            params.put("action_finish_channel", channel);
            String initResp = jyPost(JY_BASE + "/api/v1/app/init", params, "");
            JSONObject initJo = jyJson(initResp);
            if (initJo != null && jyCodeZero(initJo)) {
                JSONObject initData = initJo.optJSONObject("data");
                if (initData != null) {
                    deviceId = initData.optString("device_id", "");
                }
            }
            if (deviceId.isEmpty()) {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]JY app/init 未取到 device_id，跳过", initResp);
                return 0;
            }
            // --- 第 2 步 platform/login（XR [152]/[153]）：init 体原样复用 + 服务端 device_id + 授权码 ---
            params.put("device_id", deviceId);
            params.put("pf_session", authCode);
            String resp = jyPost(JY_BASE + "/api/v1/platform/login", params, "");
            JSONObject jo = jyJson(resp);
            JSONObject data = jo == null ? null : jo.optJSONObject("data");
            JSONObject user = data == null ? null : data.optJSONObject("user");
            if (data != null) {
                token = data.optString("token", "");
            }
            if (user != null) {
                openId = user.optString("open_id", "");
                int id = user.optInt("user_id", 0);
                if (id > 0) {
                    userId = String.valueOf(id);
                }
                pfOpenId = user.optString("pf_openid", "");
            }
            // XR [153] 收紧判定（dis L7941–L8012）：code===0 且 token、user.user_id、user.open_id、
            // user.pf_openid 四者全非空。旧判定只看 openId 非空，不校验 code 与其余三项。
            if (!jyCodeZero(jo) || token.isEmpty() || userId.isEmpty() || openId.isEmpty() || pfOpenId.isEmpty()) {
                MiniGameVendorReporter.vendorFailure(
                        "游戏中心🎮[" + spec.title + "]JY 登录未通过 [153] 判定，跳过", resp);
                return 0;
            }
            jySave(uid, "open_id", openId);
            if (!userId.isEmpty()) {
                jySave(uid, "user_id", userId);
            }
        }
        if (token.isEmpty()) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("app_id", jySdkAppId(spec));
            params.put("channel_id", JY_CHANNEL_ID);
            params.put("client_ver", JY_CLIENT_VER);
            params.put("sdk_type", JY_SDK_TYPE);
            params.put("sdk_ver", JY_SDK_VER);
            params.put("t", String.valueOf(System.currentTimeMillis() / 1000));
            params.put("trace_id", jyTraceId());
            params.put("open_id", openId);
            params.put("pf_openid", uid);
            String resp = jyPost(JY_BASE + "/univ/api/v1/users/login", params, "");
            JSONObject jo = jyJson(resp);
            JSONObject data = jo == null ? null : jo.optJSONObject("data");
            if (data != null) {
                token = data.optString("token", "");
                JSONObject user = data.optJSONObject("user");
                if (user != null && user.optInt("user_id", 0) > 0 && userId.isEmpty()) {
                    userId = String.valueOf(user.optInt("user_id"));
                    jySave(uid, "user_id", userId);
                }
            }
            if (token.isEmpty()) {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]JY 登录失败", resp);
                return 0;
            }
        }
        // 上报体基底：本轮 init 的 base 体复用（XR [155] 复制会话 baseData）；device_id 用本轮 init 下发的，
        // openId 已缓存、本轮未走 init 时无服务端 device_id，沿用自造值（Q1 残留）；
        // pf_openid 用本轮登录响应的，否则沿用 uid（Q4 残留）。
        String reportDeviceId = deviceId.isEmpty() ? jyDeviceId(uid) : deviceId;
        String reportPfOpenId = pfOpenId.isEmpty() ? uid : pfOpenId;
        Map<String, String> reportBase = jyBaseParams(spec, uid, reportDeviceId, channel);
        reportBase.put("action_finish_channel", channel);
        reportBase.put("open_id", openId);
        reportBase.put("pf_openid", reportPfOpenId);
        if (!userId.isEmpty()) {
            reportBase.put("user_id", userId);
        }
        int done = 0;
        for (int i = 0; i < times; i++) {
            Map<String, String> params = new LinkedHashMap<>(reportBase);
            params.put("action_code", spec.action);
            String resp = jyPost(JY_BASE + "/api/v1/platform/action_report", params, token);
            JSONObject jo = jyJson(resp);
            boolean ok = jyCodeZero(jo);
            if (ok) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]JY 上报第" + (i + 1) + "/" + times + "次 成功");
            } else {
                MiniGameVendorReporter.vendorFailure(
                        "游戏中心🎮[" + spec.title + "]JY 上报第" + (i + 1) + "/" + times + "次 失败", resp);
            }
            if (ok) {
                done++;
            } else if (i == 0) {
                break;
            }
            TimeUtil.sleep(700);
        }
        return done;
    }

    /**
     * XR [150] init 体（登录第 1 步的设备基础体），登录/上报复用同一份（XR 里它叫 baseData，
     * [152]/[155] 都是复制它；本方法每次调用生成一份，调用方在 init→login→上报的同一轮里复用同一份，
     * 见 reportJingyou）。deviceId 由调用方传入：init 调用传 ""（XR [150] device_id=''），login/上报传
     * init 下发的服务端值；openId 已缓存、本轮未走 init 时调用方传自造值（Q1 残留，见 spec §4）。
     */
    private static Map<String, String> jyBaseParams(Spec spec, String uid, String deviceId, String channel) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", jySdkAppId(spec));
        params.put("channel_id", JY_CHANNEL_ID);
        params.put("client_ver", JY_CLIENT_VER);
        params.put("sdk_type", JY_SDK_TYPE);
        params.put("sdk_ver", JY_SDK_VER);
        params.put("t", String.valueOf(System.currentTimeMillis() / 1000));
        params.put("trace_id", jyTraceId());
        params.put("aid", "0");
        params.put("ad_group", "0");
        params.put("device_id", deviceId);
        params.put("device_uuid", jyDeviceUuid());
        params.put("os", "android");
        params.put("os_ver", "16");
        params.put("model", "Xiaomi 2210132C");
        params.put("brand", "");
        params.put("scene", "unknown");
        params.put("referrer", "{}");
        params.put("query", "{\"channel\":\"" + channel + "\",\"oriChInfo\":\"ch_appcenter__chsub_commonapp\"}");
        params.put("device_info", jyDeviceInfo());
        params.put("from_share_ad_group", "0");
        params.put("from_share_aid", "0");
        params.put("from_share_id", "");
        params.put("from_share_image_id", "0");
        params.put("from_share_user", "");
        return params;
    }

    private static String jyPost(String url, Map<String, String> params, String token) {
        Map<String, String> signed = new LinkedHashMap<>(params);
        signed.remove("sign");
        signed.put("sign", jySign(signed));
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "*/*");
        headers.put("x-release-type", "ONLINE");
        if (token != null && !token.isEmpty()) {
            headers.put("Authorization", "Bearer " + token);
        }
        return http(url, headers, jyBody(signed), "POST");
    }

    private static String jyBody(Map<String, String> params) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            String key = entry.getKey();
            String value = entry.getValue();
            sb.append(JSONObject.quote(key)).append(':');
            if (value != null && JY_NUMBER_KEYS.contains("," + key + ",") && value.matches("-?\\d+")) {
                sb.append(value);
            } else {
                sb.append(JSONObject.quote(value == null ? "" : value));
            }
        }
        return sb.append('}').toString();
    }

    private static String jySign(Map<String, String> params) {
        java.util.List<String> keys = new java.util.ArrayList<>(params.keySet());
        java.util.Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            boolean signed = false;
            for (String allow : JY_SIGN_KEYS) {
                if (allow.equals(key)) {
                    signed = true;
                    break;
                }
            }
            if (!signed) {
                continue;
            }
            String value = params.get(key);
            if (value == null) {
                value = "";
            }
            sb.append(key).append('=').append(value).append('&');
        }
        if (sb.length() > 0) {
            sb.setLength(sb.length() - 1);
        }
        return md5(sb.toString() + JY_APP_KEY);
    }

    // XR [150] trace_id = <秒> + 32 位随机串；UUID 去横线恰为 32 位 hex，字符集与 XR 的
    // RandomUtil.getRandomString 是否相同未证实（Q6）。旧实现用毫秒前缀，现改秒前缀。
    private static String jyTraceId() {
        return System.currentTimeMillis() / 1000 + UUID.randomUUID().toString().replace("-", "");
    }

    // 自造 device_id：仅在 openId 已缓存、本轮未走 init 的上报里作回退（XR 没有自造逻辑；Q1）。
    // 新登录分支一律用 init 下发的服务端值，不再调它。
    private static String jyDeviceId(String uid) {
        String seed = "jingyou|" + (uid == null ? "" : uid);
        return "1795" + md5(seed).substring(0, 28);
    }

    /** XR [150] device_uuid = <秒> + 22 位随机串；此处取 UUID hex 前 22 位，字符集未证实（Q6）。 */
    private static String jyDeviceUuid() {
        return System.currentTimeMillis() / 1000 + UUID.randomUUID().toString().replace("-", "").substring(0, 22);
    }

    /**
     * XR [150] device_info（dis L7790–L7830）：除 version 外全部写死；version 取宿主全局
     * hostVersionName——mod 无同名量，此处用 ApplicationHook.getAlipayVersion() 近似，
     * 等价性未证实（spec §4 Q5）。ApplicationHook 已是本文件 import（L20）。
     */
    private static String jyDeviceInfo() {
        String hostVersion = "";
        try {
            hostVersion = ApplicationHook.getAlipayVersion().getVersionString();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        if (hostVersion == null) {
            hostVersion = "";
        }
        return "{\"screenWidth\":1080,\"screenHeight\":2400,\"windowWidth\":411,"
                + "\"windowHeight\":914,\"pixelRatio\":2.625,\"model\":\"Xiaomi 2210132C\",\"system\":\"16\","
                + "\"platform\":\"Android\",\"version\":" + JSONObject.quote(hostVersion)
                + ",\"language\":\"zh-Hans\",\"isIphoneXSeries\":false}";
    }

    /**
     * XR 的 code===0 严格判定（[151]/[153]/[157] 均为 strict_eq 0）：code 必须是数字 0，
     * 字符串 "0" 不算。不要用 optInt("code", -1) == 0（字符串 "0" 也认）。
     */
    private static boolean jyCodeZero(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        Object code = jo.opt("code");
        return code instanceof Number && ((Number) code).intValue() == 0;
    }

    private static JSONObject jyJson(String text) {
        if (text == null || text.isEmpty() || text.startsWith("HTTP_ERROR")) {
            return null;
        }
        try {
            return new JSONObject(text);
        } catch (Throwable t) {
            return null;
        }
    }


    private static String jyScope(String uid) {
        if (uid == null || uid.isEmpty()) {
            return "default";
        }
        return uid.replaceAll("[^0-9A-Za-z_-]", "_");
    }

    private static android.content.Context jyContext() {
        try {
            Object application = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            return (android.content.Context) application;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String jyLoad(String uid, String key) {
        try {
            android.content.Context ctx = jyContext();
            if (ctx == null) {
                return "";
            }
            String value = ctx.getSharedPreferences(JY_PREF, 0).getString(key + "_" + jyScope(uid), "");
            return value == null ? "" : value;
        } catch (Throwable t) {
            return "";
        }
    }

    private static void jySave(String uid, String key, String value) {
        try {
            android.content.Context ctx = jyContext();
            if (ctx == null) {
                return;
            }
            ctx.getSharedPreferences(JY_PREF, 0).edit().putString(key + "_" + jyScope(uid), value).apply();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    // ---------------------------------------------------------------- ULTRALISK（common.ultralisk.cn）

    private static int reportUltra(Spec spec, int times) {
        int gameId = 0;
        try {
            gameId = Integer.parseInt(spec.gid);
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        if (gameId <= 0) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]缺少 gameId，跳过(action=" + spec.action + ")");
            return 0;
        }
        String code = authCode(spec.appId);
        if (code.isEmpty()) {
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]未取到支付宝授权码，跳过");
            return 0;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept-Encoding", "identity");
        headers.put("x-release-type", "ONLINE");
        headers.put("User-Agent", userAgent());
        String loginBody = "{\"token\":\"" + code + "\",\"channel\":\"h5alipay\",\"gameId\":" + gameId + "}";
        String resp = http("https://common.ultralisk.cn/sdkserver/userlogin", headers, loginBody, "POST");
        String openId = valueByPath(resp, "openId");
        if (openId.isEmpty()) {
            MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]userlogin 未取到openid", resp);
            return 0;
        }
        logLoginIdentity(spec, "openid", openId);
        int done = 0;
        for (int i = 0; i < times; i++) {
            String body = "{\"gameId\":" + gameId + ",\"openId\":\"" + openId
                    + "\",\"actionCode\":\"" + spec.action + "\",\"actionFinishChannel\":\""
                    + channelOf(spec) + "\"}";
            String r = http("https://common.ultralisk.cn/sdkserver/h5alipayuploadgamebehaviour",
                    headers, body, "POST");
            if (r != null && r.contains("\"code\":1")) {
                done++;
                progress(spec, done, times);
            } else {
                MiniGameVendorReporter.vendorFailure("游戏中心🎮[" + spec.title + "]上报失败", r);
                break;
            }
            TimeUtil.sleep(900);
        }
        return done;
    }

    private static String http(String url, Map<String, String> headers, String body, String method) {
        long startAt = System.currentTimeMillis();
        String effectiveMethod = method == null ? "GET" : method;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod(effectiveMethod);
            connection.setRequestProperty("Accept-Encoding", "identity");
            // 默认 JSON：mihuangame/mmhygame 这类服务端用表单编码解析会直接回 9999 System Error
            // 注意：这里不再给所有请求强行加 Content-Type: application/json。
            // 实测 haligame / dianwanshidai / mmhygame 的登录接口只认表单编码（AG 传空 header 就是这个原因），
            // 强行 JSON 会回「缺少参数」「登录未取到openid」。需要 JSON 的接口各自在 header 里显式声明。
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        connection.setRequestProperty(entry.getKey(), entry.getValue());
                    }
                }
            }
            if (body != null) {
                connection.setDoOutput(true);
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                OutputStream out = connection.getOutputStream();
                out.write(bytes);
                out.flush();
                out.close();
            }
            int code = connection.getResponseCode();
            InputStream in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = readAll(in);
            String result = code >= 400 ? "HTTP_ERROR:" + code + " " + text : text;
            // 一行结果+最近交换共用游戏任务那套；失败包由调用方判完交 vendorFailure
            MiniGameVendorReporter.recordVendorExchange(effectiveMethod, url, body, headers,
                    code, System.currentTimeMillis() - startAt, result);
            return result;
        } catch (Throwable t) {
            String result = "HTTP_ERROR:" + t;
            MiniGameVendorReporter.recordVendorExchange(effectiveMethod, url, body, headers,
                    -1, System.currentTimeMillis() - startAt, result);
            return result;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream in) {
        if (in == null) {
            return "";
        }
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            in.close();
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String valueByPath(String text, String... path) {
        JSONObject json = toJson(text);
        if (json == null) {
            return "";
        }
        JSONObject current = json;
        for (int i = 0; i < path.length - 1; i++) {
            JSONObject next = current.optJSONObject(path[i]);
            if (next == null) {
                return "";
            }
            current = next;
        }
        String value = current.optString(path[path.length - 1], "");
        return "null".equals(value) ? "" : value;
    }

    private static String firstValue(String text, String parent, String... keys) {
        JSONObject json = toJson(text);
        if (json == null) {
            return "";
        }
        JSONObject node = json.optJSONObject(parent);
        if (node == null) {
            node = json;
        }
        for (String key : keys) {
            String value = node.optString(key, "");
            if (!value.isEmpty() && !"null".equals(value)) {
                return value;
            }
        }
        return "";
    }

    private static JSONObject toJson(String text) {
        if (text == null || text.isEmpty() || text.startsWith("HTTP_ERROR")) {
            return null;
        }
        try {
            return new JSONObject(text);
        } catch (Throwable t) {
            return null;
        }
    }


}