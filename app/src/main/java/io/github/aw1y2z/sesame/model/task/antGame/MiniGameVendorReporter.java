package io.github.aw1y2z.sesame.model.task.antGame;

import android.os.Build;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import io.github.aw1y2z.sesame.hook.AlipayMiniMarkHelper;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 小程序游戏的「厂商侧登录 + 行为上报」适配器。
 *
 * <p>游戏中心的 {@code submitUserAction(enterGame)} / {@code submitEvent(GAME_FIRST_FRAME)}
 * 只能向支付宝上报「已进入游戏、已出首帧」，不会产生游戏内进度；服务端校验的
 * {@code action_code}（通关/消除/升级/道具…）必须由厂商服务器接收。
 * 本类按已验证协议的适配器表，对相应 SDK 族补上「登录 → 行为上报」。
 * 0.1854 起，enterGame + 首帧由 {@code MiniGameReporter} 在调本类之前先走
 * （见 MiniGameReporter.establishGameSession），本类只负责厂商侧登录 + 行为上报。
 * <p>0.1854③：一次登录、多次提交——{@link #report} 只登录一次，会话（{@code Session}）复用；
 * 提交失败清会话、下次循环重登；失败不立即 break，循环结束按成功次数返回。
 * 每次登录现取一个新 authCode（一次性，不复用、不缓存）；dianli100 例外，每次提交都重登。
 *
 * <p>各厂商协议实现：
 * <ul>
 *     <li>haligame：{@code get_openid.php} 换 {@code open_id} → {@code user_action_submit.php}</li>
 *     <li>dianwanshidai（你是真厉害等 12 款）：{@code user/login} 换 {@code openid} → {@code ZfbSop/behavior}；
 *         登录包体为事件体（不带 authCode），提交时每次新取 authCode（0.1854②，按 XR）</li>
 *     <li>yyxxgame：无需登录，直接带支付宝 UID 上报；上报体只有 5 字段，无 sign、无 time（XR [341]）</li>
 *     <li>nebula737（一步两步）：{@code account/user/detail} 登录 → {@code behavior/report}，
 *         两者都要求 {@code md5(按 key 排序的 urlencode 参数串 + "&" + appKey)}</li>
 *     <li>cpchxapi（全民打螺丝等 4 款）：{@code auth/login-ali} 换 JWT → {@code analytics/ali-report}，
 *         上报头 {@code authorization: Bearer <token>}</li>
 *     <li>hnycgames（我的花园世界）：{@code Channel/login/yxtGame/...} 换 {@code yxtChannelUserId}
 *         → {@code channel/index/yxtMethod/reportaction/...}</li>
 *     <li>dianli100（农场对对碰等 3 款）：{@code farm/openid} 登录 → {@code farm/action/report}，
 *         每次动作都重新取 {@code authCode}</li>
 *     <li>d3games（森林环游记）：{@code api/login} 换 {@code uid+token} →
 *         {@code ali/incrementgameaction/submit}，签名 {@code md5(按 key 排序拼接 k=v（无分隔符，
 *         排除 ver/sign/空值/0 值）+ appKey)}</li>
 *     <li>tomato（时尚百货城）：{@code initDevices} → {@code merge/v3/login/inland/zfbMiniGame}
 *         换 {@code channelUserId} → {@code init/platform/event/push}，签名
 *         {@code md5(全部字段按 key 排序 k=v 用 & 连接 + secret)}</li>
 *     <li>aslk2018/gamesapi2（农场上车车等 33 款）：{@code /v2/game/login} 换 token →
 *         {@code /v2/zfb/taskReport}，与森林乐园每日鸡蛋任务同源，gid 取自静态适配表</li>
 *     <li>raiyantway（占城大师，MiniGameServer 框架）：{@code minigame/login.do} 换 openId →
 *         {@code alipay/reportGameAction}，上报体 ENCODE_DATA 为 XOR+base64 加密</li>
 * </ul>
 *
 * <p>已实现协议的 SDK 族：haligame、dianwanshidai、cpchxapi、yyxxgame、nebula737、hnycgames、
 * dianli100、d3games、flysheeep、tomato、aslk2018、raiyantway、flourish、devourad、microfun、qufang、
 * qmhd87、lumosfun、mmhygame、trueplay、igame58、soulgame、qxygame、aidalan、beautifulgarden、
 * cdwaterbear、jingyou、landintheair、manyoukeji2024、modyoo、moxigame、moyangmoyang、
 * nhyhtaobao、oneMoxigame、server8haligame、tgpax、ultralisk、yigomob、yoqu、zuiqiangyingyu、
 * cygame666、honghuangxianyun、maoyumeng、sheep、vip888888、youyantech；
 * 族内差异参数（{@code bgid / gcid / oid / appKey}）从 {@link MiniGameTaskTable} 取；
 * d3games 其余游戏的密钥虽有静态表但算法只验证过森林环游记，暂不启用；
 * qmhd87 请求体按 GameTask.js 使用 eData 整包加密，请求头按 {@code Sa/W} 补 accept/lang/plat。
 */
public final class MiniGameVendorReporter {

    /** 游戏任务频道（“玩游戏得/去玩”类任务的回传频道）。 */
    private static final String GAME_TASK_CHANNEL = "zmxyzms_game_task";

    /** 森林乐园频道（青云南/一步两步）。 */
    private static final String FOREST_CHANNEL = "lianyun_senlin_leyuan";

    /** 庄园频道（农场对对碰等 dianli100 游戏）。 */
    private static final String ZHUANGYUAN_CHANNEL = "zhuangyuan";

    /** 农场乐园频道（占城大师等 raiyantway 游戏，actionFinishChannel=nongchangleyuan）。 */
    private static final String FARM_CHANNEL = "nongchangleyuan";

    /** xwz 族频道（守护世界等 Xwz_Sdk 游戏，任务卡 jumpLink 里的 channel）。 */
    private static final String XWZ_CHANNEL = "P2E_GAME_TRAN_CHANNEL";

    /** xwz 族签名密钥（按 keycpruse 版本，取自守护世界包体内置 Init 配置）。 */
    private static final Map<String, String> XWZ_KEYS = new HashMap<>();

    private static final Random RANDOM = new Random();

    /**
     * 厂商适配器注册表（0.1885，文档型注册表，不参与运行时分发——分发就是各厂商
     * 自己的 loginXxx/submitXxx 方法，即适配器本身）。
     * <p>每个厂商的 login/submit builder 引用都可追溯到 XR GameTask.js（快照
     * GameTask.js_5fcf3bb7，2026-11-29）模块顶层函数 [418] _eval_ 里的适配器表：
     * 每个适配器对象含 login{url,method,buildData,buildHeader,extractor,…} 与
     * submit{…}，builder 是 fclosure 引用的函数编号。编号来源见 spec-0.1885 §1.2
     * 的完整 53 厂商表；下面只列 mod 已实现协议的厂商。
     * <p>新快照来了必须重核对：GameTask.js 更新后 builder 引用可能变。核对方法：
     * 在 _eval_ 里按 `define_field '&lt;厂商&gt;'` 前的 fclosure 归属重解析
     * （define_field 'login'/'submit' 出现在该子对象各 builder 之后，错一位会
     * 把上报 builder 算到登录头上），编号变化的厂商要重新核对该 builder 的体再改代码。
     * <p>关键两家：
     * <ul>
     *     <li>aslk2018（GAMESAPI2）：登录 fn144（buildData，请求头 qy-appid/qy-rid）+
     *         fn145（extractor，无签名普通体）；上报 fn146（buildData，登录响应取
     *         uid/token/serverTimeOffset）+ fn147（buildHeader，v3 签名信封体）+
     *         fn148（extractor，请求头 qy-uid）。mod 登录用已实证的简单体（不照抄
     *         fn145 的富设备信息体，0.1870 试过被拒），上报 0.1885 曾照 fn147 用 v3 信封、
     *         被厂商报 4007，0.1925 改回简单体（体见 gamesapi2SubmitBody，头 authorization）。</li>
     *     <li>qufang（QUFANG）：登录 fn126（buildHeader）+ fn127（buildData）+
     *         fn128（extractor），v3；上报 fn129（buildData）+ fn130（buildHeader）+
     *         fn131（extractor），v3。mod 的 loginQufang/submitQufang 已是 v3 实现，行为不变。</li>
     * </ul>
     * <p>其余已实现厂商（GameTask.js 适配器 key → mod Vendor → login/submit builder 编号）：
     * <ul>
     *     <li>tomato → TOMATO：登录 119/120/121/122，上报 123/124/125</li>
     *     <li>jingyou → JINGYOU：登录 [150] init 体 + [151] 取 device_id + [152] 登录体 +
     *         [153] 严格判定 + [154] 会话组装，上报 [155] 体 + [156] Bearer 头 + [157] code===0。
     *         旧注释写的 138/139/140、141/142/143 是 cpool 下标不是打印号，且漏了 init 的
     *         cpool 136/137（→ [150]/[151]）；函数号以 map_fclosure.py 对 .bin 算映射为准。</li>
     *     <li>soulgame → SOULGAME：登录 150/149/151，上报 152/153</li>
     *     <li>h5i13yx →（21 款表）：登录 154/155/156，上报 157/158</li>
     *     <li>nebula737 → NEBULA：登录 [173] 体 + [174] 取标识（status===0），上报 [175] 体 + [176] status===0</li>
     *     <li>igame58 / aaIgame58 → IGAME58：登录 166/165/167（aaIgame58：172/173/174），上报 168/169/170（aaIgame58：175/176/177）</li>
     *     <li>microfun → MICROFUN：登录 178/179，上报 180/181/182</li>
     *     <li>qxygame → QXYGAME：登录 184，上报 186</li>
     *     <li>cdwaterbear → CDWATERBEAR：登录 [199]/[200]，上报 [201]/[202]（上报无 extractor，
     *         useRawBody=true，收到非空响应即成功）</li>
     *     <li>ultralisk → ULTRALISK：登录 [203]/[204]，上报 [205]/[206]/[207]（上报头 [206] 为
     *         表单 content-type、体仍为 JSON 文本；成功判定 code===1）</li>
     *     <li>lumosfun → LUMOSFUN：登录 198/199，上报 200/201</li>
     *     <li>raiyantway → RAYIANTWAY：登录 204/205，上报 206/207/208</li>
     *     <li>dianwanshidai → DIANWANSHIDAI：登录 [218]/[219]，上报 [220]/[221]，请求头 [217]</li>
     *     <li>cpchxapi → CPCHX：登录 214/215，上报 216/217/218</li>
     *     <li>hnycgames → HNYC：登录 304/303/305，上报 306/307</li>
     *     <li>flourish → FLOURISH：登录 310/308/311/309，上报 312/313</li>
     *     <li>devourad → DEVOURAD：登录 317/315/318/316，上报 320/321/319</li>
     *     <li>d3games → D3GAMES：登录 331/329/332/330，上报 334/335/333</li>
     *     <li>yyxxgame → YYXX：登录 338，上报 340/341/339</li>
     *     <li>haligame → HALIGAME：登录 274/275，上报 276/277/278</li>
     *     <li>dianli100 → DIANLI100：登录 256/257/255，上报 259/260/258</li>
     *     <li>mmhygame → MMHYGAME：登录 298/296/299/297，上报 301/302/300</li>
     *     <li>trueplay → TRUEPLAY：登录 98/93/100/99/97，上报 102/103/101</li>
     *     <li>mihuangame → MIHUANGAME：登录 238/239，上报 240/241/242</li>
     *     <li>shryou → SHRYOU：登录 execute [368]，上报 execute [369]</li>
     *     <li>flysheeep → FLYSHEEP：登录 247/248，上报 249/250</li>
     *     <li>wanzhushipin → XWZ：登录 execute 394，上报 execute 395</li>
     *     <li>qmhd87 → QMHD87：登录 381/383/382/384/380，上报 385/387/386/388</li>
     *     <li>aidalan → AIDALAN：登录 execute [112]，上报 execute [113]
     *         （签名 ra [30]、上报体 U [31]、上报 sa [33]；注册表 cpool 90/91）</li>
     *     <li>beautifulgarden → BEAUTIFULGARDEN：登录 [236]/[237]，上报 [238]/[239]</li>
     *     <li>landintheair → LANDINTHEAIR：登录 [232]/[233]，上报 [234]/[235]（登录 GET，
     *         取标识 errCode===0 → data.openId；上报体 actionChannel；成功判定 data.code==="10000"）</li>
     *     <li>manyoukeji2024 → MANYOUKEJI2024：登录 buildData/extractor [372]/[373]、
     *         [374]/[375]，上报 buildHeader/buildData/extractor [376]/[377]/[378]，
     *         签名器 createSign [370]，请求头 [371]（注册表 cpool 367–375）</li>
     *     <li>modyoo（动物叠高高）：{@code game/user/login} POST 换 {@code openId + token} →
     *         {@code game/user/report} POST 上报，头 {@code kz-platform: ALIPAY_MINI_GAME} 与
     *         {@code kz-token}，成功判定为响应体非空</li>
     *     <li>moxigame → MOXIGAME：登录 [259]/[260]，上报 [261]/[262]；
     *         登录体含自增 reqIdx 与 targetServer='onlineB'</li>
     *     <li>moyangmoyang（森林改造计划）：无服务端登录，直接带支付宝用户 id →
     *         {@code alipay/reportData.php} POST 上报，成功判定为响应体非空</li>
     *     <li>nhyhtaobao（女孩与海）：{@code /login} GET 换 {@code openid} →
     *         {@code gameactionsubmit.php} GET 上报，无动作码，上报体只有
     *         {@code alipay_user_id + action_finish_channel}，成功判定为响应体非空</li>
     *     <li>oneMoxigame → ONEMOXIGAME：登录 [240]/[241]/[242]/[243]，
     *         上报 [244]/[245]；两步登录，第二步 URL 不在表里（见适配器注释）</li>
     *     <li>server8haligame → SERVER8HALIGAME：登录 [287]/[288]，上报 [289]/[290]</li>
     *     <li>tgpax → TGPAX：登录 [227]/[228]，上报 [229]/[230]/[231]（登录体 appid/code/version，
     *         取标识 status==="ok" → token；上报头 Authorization: &lt;token&gt;，成功判定 status==="ok"）</li>
     *     <li>yigomob → YIGOMOB：请求头 [299]，登录 [300]/[301]，上报 [302]/[303]</li>
     *     <li>yoqu → YOQU：厂商级请求头 [273]；登录 [274]/[275]/[276]/[277]/[278]，
     *         上报 [279]/[280]/[281]；两步登录，第二步 useContext 复用第一步 openid；
     *         第二步 URL 不在表里（见适配器注释）</li>
     *     <li>zuiqiangyingyu → ZUIQIANGYINGYU：登录 [251]/[252]，上报 [253]/[254]；
     *         登录、上报均为 GET</li>
     *     <li>cygame666 → CYGAME666：能力探测 [392]，登录 [393]（getServerInfo → Login →
     *         LoginGame 三步），上报 [394]；签名 [79]（H1 FNV-1a + H2 链式 + 终混，16 位 hex），
     *         规范 JSON [77]，OpenSSL 加解密（AES/CBC/PKCS5Padding + MD5 EVP_BytesToKey，
     *         8 字节盐，Base64("Salted__"+盐+密文)）</li>
     *     <li>honghuangxianyun → HONGHUANGXIANYUN：登录 [128]（网关 init → 网关 login →
     *         login_verify → 角色列表 [40]），上报 [129]（直接拼接 MD5，GET 发往 wc10）；
     *         键排序签名器 [36] 是死代码（注册表密钥为 null），不要实现</li>
     *     <li>maoyumeng → MAOYUMENG：登录 [356]/[357]/[358]（GET getIdKey），上报 [359]/[360]/[361]；
     *         共用签名器 Ca [55]（signPrefix + 拼接值 + signKey + 毫秒时间戳 → MD5）</li>
     *     <li>sheep → SHEEP：登录 [352]/[353]，上报 [354]/[355]（protobuf 累计次数 varint +
     *         channel 再 Base64；成功判定 err_code===0 且嵌套 code==='10000'）；
     *         “匹配”不发服务端，注册表只有中文名、无动作码</li>
     *     <li>vip888888 → VIP888888：登录 [344]/[345]/[346]/[347]，上报 [348]/[349]/[350]/[351]；
     *         请求体 [343]（复制体 + 毫秒 time → JSON → Base64），登录签 md5(Base64体+loginKey)，
     *         上报签 md5(Base64体+session token)</li>
     *     <li>youyantech → YOUYANTECH：登录 [130]（无服务端登录，直接取支付宝用户 id），
     *         上报 [131]/[132]（直接拼接 MD5，GET 发往 wc08；成功判定 code==='10000'）</li>
     * </ul>
     * <p>无 GameTask.js 适配器的 mod 厂商（disassembly 全文无定义，不编造编号）：
     * bkxgame（仅放行，不实现协议）、tuyoo（只有游戏自身 biLog，无平台上报）、
     * yxmys（仅 quickAppEnter 登录，无通关上报）。
     */
    private enum Vendor {
        HALIGAME, DIANWANSHIDAI, YYXX, NEBULA, CPCHX, HNYC, DIANLI100, D3GAMES, TOMATO, GAMESAPI2,
        RAYIANTWAY, FLOURISH, DEVOURAD, MICROFUN, QUFANG, QMHD87, LUMOSFUN, MMHYGAME,
        TRUEPLAY, IGAME58, SOULGAME, QXYGAME, BKGAME, TUYOO, YXMNYS, MIHUANGAME, SHRYOU, FLYSHEEP,
        XWZ, AIDALAN, BEAUTIFULGARDEN, CDWATERBEAR, JINGYOU, LANDINTHEAIR, MANYOUKEJI2024,
        MODYOO, MOXIGAME, MOYANGMOYANG, NHYHTAOBAO, ONEMOXIGAME, SERVER8HALIGAME, TGPAX,
        ULTRALISK, YIGOMOB, YOQU, ZUIQIANGYINGYU, CYGAME666, HONGHUANGXIANYUN, MAOYUMENG, ZHANGWAN,
        SHEEP, VIP888888, YOUYANTECH, VIGAME, ASKB48, MG, CKPPX, EWAN, NEBULAMY, AWSDK, HUANYOU7, TANWAN
    }

    /** d3games 仅在同时具备 appKey 与 gameId 的游戏上启用。 */
    private static boolean d3gamesEnabled(String appId) {
        return !MiniGameTaskTable.param(appId, "appKey").isEmpty()
                && !MiniGameTaskTable.param(appId, "gameId").isEmpty();
    }

    /** 单个游戏的厂商适配信息。 */
    private static final class Meta {
        final String name;
        /** 版本号统一取自静态适配表 */
        final String version;
        final Vendor vendor;
        /** 非 final：以 RPC 任务列表下发的 channel 为准，metaOf 只给族级默认 */
        String channel;
        /** {关键词, actionCode}；关键词为空表示默认项。 */
        final List<String[]> actions;
        final String oid;
        final String gcid;
        final String appKey;
        final String nebulaAppId;
        final String companyId;
        final String channelId;

        Meta(String name, String version, Vendor vendor, String channel, List<String[]> actions,
             String oid, String gcid, String appKey, String nebulaAppId, String companyId, String channelId) {
            this.name = name;
            this.version = version;
            this.vendor = vendor;
            this.channel = channel;
            this.actions = actions;
            this.oid = oid;
            this.gcid = gcid;
            this.appKey = appKey;
            this.nebulaAppId = nebulaAppId;
            this.companyId = companyId;
            this.channelId = channelId;
        }
    }

    /**
     * SDK 族 → 已实现协议的厂商。只有验证过协议的族才会补上报；
     * 其余 SDK 族虽然也在 {@link MiniGameTaskTable} 里，但 {@link #supports} 返回 false。
     */
    private static final Map<String, Vendor> SDK_VENDORS = new HashMap<>();

    /** 标题关键词覆盖表由静态表 {@code alias} 参数提供，见 {@link MiniGameTaskTable#aliases}。 */

    static {
        // dianwanshidai 族：12 款共用 platformv2 协议，仅 bgid 不同
        SDK_VENDORS.put("haligame", Vendor.HALIGAME);
        SDK_VENDORS.put("dianwanshidai", Vendor.DIANWANSHIDAI);
        // yyxxgame 族：2 款共用 fumodasapi 协议，gcid/oid 不同
        SDK_VENDORS.put("yyxxgame", Vendor.YYXX);
        // nebula737 族：gate-nebula 登录 + feiyu 上报
        SDK_VENDORS.put("nebula737", Vendor.NEBULA);
        // cpchxapi 族：4 款共用 auth/login-ali + analytics/ali-report
        SDK_VENDORS.put("cpchxapi", Vendor.CPCHX);
        // hnycgames 族：Channel/login/yxtGame 登录 + reportaction
        SDK_VENDORS.put("hnycgames", Vendor.HNYC);
        // dianli100 族：farm/openid 登录 + farm/action/report，每次动作重新取 authCode
        SDK_VENDORS.put("dianli100", Vendor.DIANLI100);
        // d3games 族：api/login + 行为提交（需同时具备 appKey 与 gameId）
        SDK_VENDORS.put("d3games", Vendor.D3GAMES);
        // flysheeep 族：get_ali_token 换 token/openid → ali_submit_v3
        SDK_VENDORS.put("flysheeep", Vendor.FLYSHEEP);
        // tomato 族：initDevices + zfbMiniGame 登录 + event/push
        SDK_VENDORS.put("tomato", Vendor.TOMATO);
        // aslk2018（gamesapi2 联运平台）：/v2/game/login 换 token → /v2/zfb/taskReport，
        // 与森林乐园每日鸡蛋任务同源，仅启用表里带 gid 的游戏
        SDK_VENDORS.put("aslk2018", Vendor.GAMESAPI2);
        // raiyantway 族（MiniGameServer 框架）：login.do 换 openId → reportGameAction（ENCODE_DATA 加密）
        SDK_VENDORS.put("raiyantway", Vendor.RAYIANTWAY);
        // xwz 族（守护世界 wanzhushipin，Xwz_Sdk 框架）：Login（openid=支付宝 UID）换 uid →
        // AliCall/AlipayIncrementSubmit 直报；密钥取自包体内置 Init 配置
        SDK_VENDORS.put("xwz", Vendor.XWZ);
        // flourish（斗破苍穹）：QuickGame/login 换 token → callMethod(incrementGameAction)
        SDK_VENDORS.put("flourish", Vendor.FLOURISH);
        // devourad：alipay/gameLogin → gameReport（MD5 直拼签名）
        SDK_VENDORS.put("devourad", Vendor.DEVOURAD);
        // microfun（浪漫餐厅）：getDeviceInfo → uploadActionNew（无签名）
        SDK_VENDORS.put("microfun", Vendor.MICROFUN);
        // qufang（农场纸牌塔等）：account/login → increment/basic（v3_ + SHA1）
        SDK_VENDORS.put("qufang", Vendor.QUFANG);
        // qmhd87（四季物语）：openid → login → report（eData 整包加密）
        SDK_VENDORS.put("qmhd87", Vendor.QMHD87);
        // mmhygame（这关我很行等）：login 换 openid → api/reqZfbGameEvent
        SDK_VENDORS.put("mmhygame", Vendor.MMHYGAME);
        // tanwan（龙迹之城，2027-01-01 自 gr v2.1.6.2）：ali/authorized 登录 → 行为日志上报
        SDK_VENDORS.put("tanwan", Vendor.TANWAN);
        // trueplay（无尽探险队）：biu-ccb → mGame/login → userAction
        SDK_VENDORS.put("trueplay", Vendor.TRUEPLAY);
        // igame58（货柜消消消等 7 款）：getOpenId → ali/action/submit
        SDK_VENDORS.put("igame58", Vendor.IGAME58);
        SDK_VENDORS.put("aaIgame58", Vendor.IGAME58);
        // soulgame（超元火柴人）：ThreeLogin → alipay_qg_report_game_action
        SDK_VENDORS.put("soulgame", Vendor.SOULGAME);
        // qxygame（疯狂旋转模拟器/萌萌闯关达人）：/<gameId>GetUserId.php → /<gameId>UpTask.php
        SDK_VENDORS.put("qxygame", Vendor.QXYGAME);
        // lumosfun/gusspro（弓箭手对决）：MiniGameServer 登录 → event/submit
        SDK_VENDORS.put("lumosfun", Vendor.LUMOSFUN);
        // bkxgame（拳皇98）：厂商 SDK 自带 alipay/login + data_report，但不对接平台阶梯；
        // 仅为 supports() 放行，不实现协议，completeByLink 走完组件链路后平台靠前端自动完成
        SDK_VENDORS.put("bkxgame", Vendor.BKGAME);
        // tuyoo（三国冰河时代/次神：光之觉醒）：只有游戏自身 biLog，无平台行为上报接口，
        // 仅做厂商登录（LoginBySnsIdNoVerify），不提交任何行为
        SDK_VENDORS.put("tuyoo", Vendor.TUYOO);
        // yxmys（英雄没有闪）：gzyxnetwork SDK，仅做 quickAppEnter 登录，无通关上报接口
        SDK_VENDORS.put("yxmys", Vendor.YXMNYS);
        // mihuangame（赵云与阿斗）：user/login 取 authentication → alipay/submit 上报 action_code
        SDK_VENDORS.put("mihuangame", Vendor.MIHUANGAME);
        // shryou（城主别慌）：三段登录链（UserReg → Auth → token，lwEncrypt 加密，见 LwCrypto）
        // → docking/lewan/aliReport 补报 action_code（XR [367]/[368]/[369]）
        SDK_VENDORS.put("shryou", Vendor.SHRYOU);
        // cygame666（指尖幻影）：规范 JSON + 双哈希签名 + OpenSSL 加解密，三步登录（XR [392]–[394]）
        SDK_VENDORS.put("cygame666", Vendor.CYGAME666);
        // honghuangxianyun（洪荒仙韵）：网关四步登录 + 角色列表 + 直接拼接 MD5 上报（XR [128]/[129]）
        SDK_VENDORS.put("honghuangxianyun", Vendor.HONGHUANGXIANYUN);
        // maoyumeng（密室出逃）：共用签名器 Ca（signPrefix + 拼接值 + signKey + 毫秒时间戳 → MD5，XR [55]）
        SDK_VENDORS.put("maoyumeng", Vendor.MAOYUMENG);
        // sheep（羊了个羊农场版）：protobuf 累计次数上报（XR [352]–[355]）
        SDK_VENDORS.put("sheep", Vendor.SHEEP);
        // vip888888（农场叠叠叠）：Base64 请求体 + MD5 签名（XR [343]–[351]）
        SDK_VENDORS.put("vip888888", Vendor.VIP888888);
        // youyantech（九梦仙域）：无登录，直接拼接 MD5 上报（XR [130]/[131]）
        SDK_VENDORS.put("youyantech", Vendor.YOUYANTECH);
        // aidalan（爱打蓝，西游除妖）：虚拟码 → thirdOpenAuthorize 取 open_id → gameAction 上报
        SDK_VENDORS.put("aidalan", Vendor.AIDALAN);
        // beautifulgarden（农场萌小院）：POST JSON 登录换 {gameId, token} → POST JSON 上报（XR [236]–[239]）
        SDK_VENDORS.put("beautifulgarden", Vendor.BEAUTIFULGARDEN);
        // cdwaterbear（成语状元/躺平植物战僵尸/超凡打螺丝）：createaccount 换 jwt → alipayIncrementGameAction 上报（XR [199]–[202]）
        SDK_VENDORS.put("cdwaterbear", Vendor.CDWATERBEAR);
        // jingyou（悠悠：小鸡方块拼图、解压俄罗斯方块）：init→platform/login 两步 + action_report（XR [150]–[157]）
        SDK_VENDORS.put("jingyou", Vendor.JINGYOU);
        // landintheair（疯狂爱消除/会员爱解压）：GET openid/zfb 换 openId → alipay/gameaction 上报（XR [232]–[235]）
        SDK_VENDORS.put("landintheair", Vendor.LANDINTHEAIR);
        // manyoukeji2024（营救小鸡）：两段登录 + Bearer 上报，表单编码（XR [370]–[378]）
        SDK_VENDORS.put("manyoukeji2024", Vendor.MANYOUKEJI2024);
        // modyoo（动物叠高高）：game/user/login 换 openId + token → game/user/report 上报（XR [291]–[295]）
        SDK_VENDORS.put("modyoo", Vendor.MODYOO);
        // moxigame（小鸡料理王）：role/login 登录 → alipay/redirect 上报（XR [259]–[262]）
        SDK_VENDORS.put("moxigame", Vendor.MOXIGAME);
        // moyangmoyang（森林改造计划）：无服务端登录，直接带支付宝用户 id 上报（XR [296]–[298]）
        SDK_VENDORS.put("moyangmoyang", Vendor.MOYANGMOYANG);
        // nhyhtaobao（女孩与海）：GET 登录换 openid → GET 上报，无动作码（XR [269]–[272]）
        SDK_VENDORS.put("nhyhtaobao", Vendor.NHYHTAOBAO);
        // oneMoxigame（会员小庭院）：两步登录（平台登录 → 角色登录）→ redirectAlipay 上报（XR [240]–[245]）
        SDK_VENDORS.put("oneMoxigame", Vendor.ONEMOXIGAME);
        // server8haligame（果园消螺丝）：zfb_getopenid 登录 → zfb/sendevent 上报（XR [287]–[290]）
        SDK_VENDORS.put("server8haligame", Vendor.SERVER8HALIGAME);
        // tgpax（农场水滴排序）：token/alipay 登录 → increment_game_action 上报（XR [227]–[231]）
        SDK_VENDORS.put("tgpax", Vendor.TGPAX);
        // ultralisk（茶叶蛋大解密/大冒险/废物幸存者）：userlogin 登录 → h5alipayuploadgamebehaviour 上报（XR [203]–[207]）
        SDK_VENDORS.put("ultralisk", Vendor.ULTRALISK);
        // yigomob（消消小能手）：aliLogin 登录 → event 上报，均为 POST_FORM（XR [299]–[303]）
        SDK_VENDORS.put("yigomob", Vendor.YIGOMOB);
        // yoqu（我要下西洋三款）：两步登录 + useContext 复用 → ali_action_callback 上报（XR [273]–[281]）
        SDK_VENDORS.put("yoqu", Vendor.YOQU);
        // zuiqiangyingyu（农场火柴人）：登录、上报均为 GET（XR [251]–[254]）
        SDK_VENDORS.put("zuiqiangyingyu", Vendor.ZUIQIANGYINGYU);
        // vigame / dnsdk v6.0.5（工匠小能手，2026-12-22 自 gr v2.1.4 移植）：
        // 表单 value=Base64(签名JSON) 换 openid → GZIP(Base64(AES-CBC(事件JSON))) 上报
        SDK_VENDORS.put("vigame", Vendor.VIGAME);
        // askb48（遮天/仙逆/传奇霸主，2026-12-25 自上游 aw1y2z 移植）：get_ali_openid 换 open_id → ali_submit 上报
        SDK_VENDORS.put("askb48", Vendor.ASKB48);
        // 2026-12-25 自上游 aw1y2z 移植：mg/ckppx/ewan/nebulamy/awsdk/huanyou7
        SDK_VENDORS.put("mg", Vendor.MG);
        SDK_VENDORS.put("ckppx", Vendor.CKPPX);
        SDK_VENDORS.put("ewan", Vendor.EWAN);
        SDK_VENDORS.put("nebulamy", Vendor.NEBULAMY);
        SDK_VENDORS.put("awsdk", Vendor.AWSDK);
        SDK_VENDORS.put("huanyou7", Vendor.HUANYOU7);
        SDK_VENDORS.put("zhangwan", Vendor.ZHANGWAN);

        XWZ_KEYS.put("1.0.7", "hh44aZm5vRC8gcbF78qcHxdQbzxSW/CFj0e");
    }

    private MiniGameVendorReporter() {
    }

    /** 是否为已知可补厂商上报的游戏（所属 SDK 族有协议实现）。 */
    public static boolean supports(String appId) {
        Vendor vendor = SDK_VENDORS.get(MiniGameTaskTable.sdk(appId));
        if (vendor == null) {
            return false;
        }
        if (vendor == Vendor.D3GAMES) {
            return d3gamesEnabled(appId);
        }
        // gamesapi2 的 gid 无法从 action 前缀推导，仅启用表里带 gid 的游戏
        if (vendor == Vendor.GAMESAPI2) {
            return !MiniGameTaskTable.param(appId, "gid").isEmpty();
        }
        // mmhygame 每款游戏独立域名，缺 URL 时不启用
        if (vendor == Vendor.MMHYGAME) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // trueplay 需要 siteKey 才能生成 sign，缺参数时保持关闭
        if (vendor == Vendor.TRUEPLAY) {
            return !MiniGameTaskTable.param(appId, "siteKey").isEmpty()
                    && !MiniGameTaskTable.param(appId, "site").isEmpty();
        }
        if (vendor == Vendor.IGAME58 || vendor == Vendor.SOULGAME) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        if (vendor == Vendor.QXYGAME) {
            return !MiniGameTaskTable.param(appId, "gameId").isEmpty()
                    && !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // mihuangame 各游戏上报路径不同，仅启用表里带 channelAppId 的游戏
        if (vendor == Vendor.MIHUANGAME) {
            return !MiniGameTaskTable.param(appId, "channelAppId").isEmpty()
                    && !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // aidalan 每款游戏登录/上报 URL 都不同，缺 URL 时不启用
        if (vendor == Vendor.AIDALAN) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // vigame：gameId/appKey/aesKey 与双 URL 齐全才启用
        if (vendor == Vendor.VIGAME) {
            return !MiniGameTaskTable.param(appId, "gameId").isEmpty()
                    && !MiniGameTaskTable.param(appId, "appKey").isEmpty()
                    && !MiniGameTaskTable.param(appId, "aesKey").isEmpty()
                    && !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // beautifulgarden：登录/上报 URL + clientVersion 齐全才启用（表漏补时挡在门外，不发残缺体）
        if (vendor == Vendor.BEAUTIFULGARDEN) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "clientVersion").isEmpty();
        }
        // cdwaterbear：登录/上报体都要 gameID，缺 gameID 时拒绝
        if (vendor == Vendor.CDWATERBEAR) {
            return !MiniGameTaskTable.param(appId, "gameID").isEmpty()
                    && !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // landintheair：登录/上报体除 URL 外无表参数依赖，只需双 URL 齐全
        if (vendor == Vendor.LANDINTHEAIR) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // manyoukeji2024：双 URL 齐全才启用
        if (vendor == Vendor.MANYOUKEJI2024) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // modyoo：双 URL 齐全才启用
        if (vendor == Vendor.MODYOO) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // moxigame：双 URL 齐全才启用
        if (vendor == Vendor.MOXIGAME) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // moyangmoyang：无登录，只查 submitUrl（查 loginUrl 会把厂商永久关掉）
        if (vendor == Vendor.MOYANGMOYANG) {
            return !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // nhyhtaobao：双 URL 齐全才启用
        if (vendor == Vendor.NHYHTAOBAO) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // oneMoxigame：双 URL 齐全才启用
        if (vendor == Vendor.ONEMOXIGAME) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // server8haligame：登录体含 gameName，缺 gameName 时拒绝
        if (vendor == Vendor.SERVER8HALIGAME) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "gameName").isEmpty();
        }
        // tgpax：双 URL 齐全才启用
        if (vendor == Vendor.TGPAX) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // ultralisk：登录/上报体都要数字 gameId，缺 gameId 时拒绝
        if (vendor == Vendor.ULTRALISK) {
            return !MiniGameTaskTable.param(appId, "gameId").isEmpty()
                    && !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        // yigomob：登录体含 appkey，缺 appKey 时拒绝
        if (vendor == Vendor.YIGOMOB) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "appKey").isEmpty();
        }
        // yoqu：上报头 X-LEYO-APP-ID 取表 xAppId，缺 xAppId 时拒绝
        if (vendor == Vendor.YOQU) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "xAppId").isEmpty();
        }
        // zuiqiangyingyu：双 URL 齐全才启用
        if (vendor == Vendor.ZUIQIANGYINGYU) {
            return !MiniGameTaskTable.param(appId, "loginUrl").isEmpty()
                    && !MiniGameTaskTable.param(appId, "submitUrl").isEmpty();
        }
        return true;
    }

    /** 该游戏登记的 SDK 族名（日志用：说明无适配原因）。 */
    public static String sdkName(String appId) {
        return MiniGameTaskTable.sdk(appId);
    }

    /** 该游戏适配的厂商枚举名（日志用，未适配返回空串）。 */
    public static String vendorName(String appId) {
        Vendor vendor = SDK_VENDORS.get(MiniGameTaskTable.sdk(appId));
        return vendor == null ? "" : vendor.name();
    }

    /** 仅登录、无行为上报接口的 SDK 族（TUYOO/YXMNYS）：登录成功也赚不到机会，蛋路径跳过。 */
    public static boolean isLoginOnlyVendor(String appId) {
        Vendor vendor = SDK_VENDORS.get(MiniGameTaskTable.sdk(appId));
        return vendor == Vendor.TUYOO || vendor == Vendor.YXMNYS;
    }

    /** 从静态适配表 + 手工补充构建游戏适配信息；未支持返回 null。 */
    private static Meta metaOf(String appId) {
        MiniGameTaskTable.Game game = MiniGameTaskTable.get(appId);
        if (game == null) {
            return null;
        }
        Vendor vendor = SDK_VENDORS.get(game.sdk);
        if (vendor == null) {
            return null;
        }
        if (vendor == Vendor.D3GAMES && !d3gamesEnabled(appId)) {
            return null;
        }
        if (vendor == Vendor.GAMESAPI2 && MiniGameTaskTable.param(appId, "gid").isEmpty()) {
            return null;
        }
        if (vendor == Vendor.MIHUANGAME && MiniGameTaskTable.param(appId, "channelAppId").isEmpty()) {
            return null;
        }
        String channel;
        switch (vendor) {
            case YYXX:
            case NEBULA:
            case CPCHX:
            case HNYC:
            case D3GAMES:
            case TOMATO:
            case FLOURISH:
            case QUFANG:
            case LUMOSFUN:
                channel = FOREST_CHANNEL;
                break;
            case DIANLI100:
            case DEVOURAD:
            case QMHD87:
                channel = ZHUANGYUAN_CHANNEL;
                break;
            case RAYIANTWAY:
            case MICROFUN:
                channel = FARM_CHANNEL;
                break;
            case XWZ:
                channel = XWZ_CHANNEL;
                break;
            default:
                channel = GAME_TASK_CHANNEL;
                break;
        }
        // dianwanshidai 用 bgid 标识游戏组，nebula 用 company_id，两者语义同一位
        String groupId = MiniGameTaskTable.param(appId, "bgid");
        if (groupId.isEmpty()) {
            groupId = MiniGameTaskTable.param(appId, "companyId");
        }
        return new Meta(game.name, game.version, vendor, channel, MiniGameTaskTable.aliases(appId),
                MiniGameTaskTable.param(appId, "oid"),
                MiniGameTaskTable.param(appId, "gcid"),
                firstParam(appId, "nbAppKey", "appKey", "secret"),
                MiniGameTaskTable.param(appId, "nebulaAppId"),
                groupId,
                MiniGameTaskTable.param(appId, "channelId"));
    }

    /** 按顺序取第一个非空的厂商参数（不同厂商的密钥字段名不同）。 */
    private static String firstParam(String appId, String... keys) {
        for (String key : keys) {
            String value = MiniGameTaskTable.param(appId, key);
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    /**
     * 该游戏的版本号（用作 referer / alipayMiniMark / 事件里的 GAME_VERSION）。
     * 统一取静态适配表。
     */
    public static String appVersion(String appId) {
        return MiniGameTaskTable.version(appId);
    }

    /** 静态表登录/提交 URL（多步以分号分隔）；缺失时回退适配器默认值。 */
    private static String tableUrl(String appId, String phase, int step, String fallback) {
        String raw = MiniGameTaskTable.param(appId, phase + "Url");
        if (raw.isEmpty()) {
            return fallback;
        }
        String[] parts = raw.split(";");
        return step < parts.length && !parts[step].isEmpty() ? parts[step] : fallback;
    }

    private static final String[][] LEARN_ENDPOINTS = {
            // {族名, 登录URL模板, 上报URL模板}；{appId} 会被替换
            {"haligame", "https://{appId}.hybrid.alipay-eco.com/get_openid.php", ""},
            {"dianwanshidai", "https://platformv2.dianwanshidai.com/user/login", "https://platformv2.dianwanshidai.com/ZfbSop/behavior"},
            {"yyxxgame", "", "https://fumodasapi.yyxxgame.com/alipay/alipay_game_report"},
            {"nebula737", "https://gate-nebula737.com/account/user/detail", "https://feiyu.nebula737.com/behavior/report"},
            {"cpchxapi", "https://api.cpchxapi.com/auth/login-ali", "https://api.cpchxapi.com/analytics/ali-report"},
            {"hnycgames", "https://h5sdk.hnycgames.cn/Channel/login/yxtGame/{name}/yxtChannel/myxyx/yxtSubChannel/myxyx", ""},
            {"dianli100", "https://farm.dianli100.com/farm/openid", "https://farm.dianli100.com/farm/action/report"},
            {"d3games", "https://api.d3games.com/api/login", "https://api.d3games.com/ali/incrementgameaction/submit"},
            {"tomato", "https://merge-game.37.com.cn/init/v2/sdk/initDevices", "https://merge-game.37.com.cn/merge/v3/login/inland/zfbMiniGame"},
            {"gamesapi2", "https://gamesapi2.aslk2018.com/v2/game/login", "https://gamesapi2.aslk2018.com/v2/zfb/taskReport"},
            {"raiyantway", "https://cbqta.rayiantway.com:8525/MiniGameServer/minigame/login.do", "https://cbqta.rayiantway.com:8525/MiniGameServer/alipay/reportGameAction"},
    };

    private static void learnMode(String appId, String title, String channel, String action) {
        try {
            String authCode = AuthCodeHelper.getAuthCode(appId);
            if (authCode == null || authCode.isEmpty()) {
                AntGameLog.runtime("游戏任务🔍学习模式[" + title + "]#取不到授权码，跳过探测");
                return;
            }
            // 版本号统一取静态适配表
            String version = MiniGameTaskTable.version(appId);
            // 学习模式没有 Meta，直接拼 headers（与 baseHeaders 同结构）
            Map<String, String> headers = new LinkedHashMap<>();
            String minimark = AlipayMiniMarkHelper.getAlipayMiniMark(appId, version);
            headers.put("alipayminimark", minimark);
            headers.put("x-release-type", "ONLINE");
            headers.put("referer", "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "/"
                    + version + "/index.html");
            headers.put("user-agent", dynamicUa());
            AntGameLog.runtime("游戏任务🔍学习模式[" + title + "]#appId=" + appId + "，version=" + version
                    + "，channel=" + channel + "，action=" + action + "，开始探测已知族端点");
            for (String[] endpoint : LEARN_ENDPOINTS) {
                String vendor = endpoint[0];
                String loginUrl = endpoint[1].replace("{appId}", appId).replace("{name}", title);
                String reportUrl = endpoint[2].replace("{appId}", appId).replace("{name}", title);
                if (!loginUrl.isEmpty()) {
                    probe(vendor, loginUrl, authCode, headers);
                }
                if (!reportUrl.isEmpty()) {
                    probe(vendor, reportUrl, authCode, headers);
                }
            }
            // GameTask.js 静态表已知的登录/提交 URL，覆盖未收录的厂商
            for (String phase : new String[]{"login", "submit"}) {
                String urls = MiniGameTaskTable.param(appId, phase + "Url");
                if (urls.isEmpty()) {
                    continue;
                }
                int step = 0;
                for (String url : urls.split(";")) {
                    if (!url.isEmpty()) {
                        probe("table-" + phase + step, url, authCode, headers);
                    }
                    step++;
                }
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务🔍学习模式异常[" + title + "]: " + t);
        }
    }

    /** 单端点探测：GET 带 authCode 参数，把 URL/响应码/响应体截断打到 debug。 */
    private static void probe(String vendor, String url, String authCode, Map<String, String> headers) {
        try {
            String sep = url.contains("?") ? "&" : "?";
            String probeUrl = url + sep + "authCode=" + authCode;
            long probeStart = System.currentTimeMillis();
            HttpURLConnection conn = (HttpURLConnection) new URL(probeUrl).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestMethod("GET");
            for (Map.Entry<String, String> e : headers.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
            int code = conn.getResponseCode();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    code >= 400 ? conn.getErrorStream() : conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null && sb.length() < 500) {
                    sb.append(line);
                }
            }
            conn.disconnect();
            String body = sb.length() > 500 ? sb.substring(0, 500) + "..." : sb.toString();
            recordVendorExchange("GET", probeUrl, null, headers, code,
                    System.currentTimeMillis() - probeStart, body);
            if (code >= 400) {
                vendorFailure("游戏任务🔍探测[" + vendor + "] HTTP " + code, body);
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务🔍探测[" + vendor + "]失败: " + t.getMessage());
        }
    }

    /**
     * 按任务标题+描述解析所有匹配的动作码（去重保序）。
     * 显式关键词与静态表标签可同时命中多个动作，全部返回，避免只报一项导致遗漏；
     * 只有都没有命中时才走默认项 → 动作语义兜底 → 单一动作兜底。
     * <p>0.1900：只返回本游戏表内的动作码——跨游戏的码（未来快照/磁盘覆盖写坏
     * alias 时可能出现）一律丢弃并记日志，宁可跳过不错报。
     */
    public static List<String> resolveActions(String appId, String text) {
        List<String> codes = resolveActionsInner(appId, text);
        List<String> own = new ArrayList<>();
        for (String code : codes) {
            if (isOwnAction(appId, code)) {
                own.add(code);
            } else {
                AntGameLog.runtime("游戏任务 动作码[" + appId + "]丢弃外来码（不在本游戏表内）: " + code);
            }
        }
        return own;
    }

    /** 动作码是否属于该游戏自己的表内动作（MiniGameTaskTable by appId）。 */
    private static boolean isOwnAction(String appId, String code) {
        if (code == null || code.isEmpty()) {
            return false;
        }
        for (MiniGameTaskTable.Action action : MiniGameTaskTable.actions(appId)) {
            if (code.equals(action.code)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> resolveActionsInner(String appId, String text) {
        List<String> codes = matchActions(appId, text);
        Meta meta = metaOf(appId);
        if (meta == null) {
            return codes;
        }
        if (!codes.isEmpty()) {
            return codes;
        }
        String content = text == null ? "" : text;
        String extraDefault = "";
        if (meta.actions != null) {
            for (String[] action : meta.actions) {
                if (action[0].isEmpty() && extraDefault.isEmpty()) {
                    extraDefault = action[1];
                }
            }
        }
        if (!extraDefault.isEmpty()) {
            addAction(codes, extraDefault);
            return codes;
        }
        String byBehavior = matchByBehavior(appId, content);
        if (!byBehavior.isEmpty()) {
            addAction(codes, byBehavior);
            return codes;
        }
        // 只有唯一动作可以安全兜底；多动作无法确认时宁可跳过，也不能错报首项。
        List<MiniGameTaskTable.Action> tableActions = MiniGameTaskTable.actions(appId);
        if (tableActions.size() == 1) {
            addAction(codes, tableActions.get(0).code);
        }
        return codes;
    }

    /**
     * 兼容旧调用方（返回单个动作码）：取 resolveActions 的首个元素，无匹配返回空串。
     * 供 gr_shouhu 移植代码（GoldenBean/SesameAlchemy）直接复用，避免逐处改签名。
     */
    public static String resolveAction(String appId, String text) {
        List<String> actions = resolveActions(appId, text);
        return actions.isEmpty() ? "" : actions.get(0);
    }

    /**
     * 仅按关键词解析动作码（显式关键词 + 静态表中文动作名），命中不了就返回空列表，
     * 不做默认项/动作语义兜底。用于区分「描述里明确写了游戏内行为」与「只能拿标题猜」。
     */
    public static List<String> matchActions(String appId, String text) {
        List<String> codes = new ArrayList<>();
        Meta meta = metaOf(appId);
        if (meta == null) {
            return codes;
        }
        String content = text == null ? "" : text;
        if (meta.actions != null) {
            for (String[] action : meta.actions) {
                if (!action[0].isEmpty() && content.contains(action[0])) {
                    addAction(codes, action[1]);
                }
            }
        }
        for (MiniGameTaskTable.Action action : MiniGameTaskTable.actions(appId)) {
            if (action.matches(content)) {
                addAction(codes, action.code);
            }
        }
        return codes;
    }

    private static void addAction(List<String> codes, String code) {
        if (code != null && !code.isEmpty() && !codes.contains(code)) {
            codes.add(code);
        }
    }

    /**
     * 厂商会话（0.1854③）：一次登录的产物，供多次提交复用。
     * openId/userId/token/accountId/accessToken 是各厂商登录后返回的身份；
     * data 放厂商特有的会话对象（如 XWZ 的 XwzSession）；extra 放其余会话字段
     * （如 tomato 的 uuid/gid、qmhd87 的 installId/noise）；params 放整包提交参数
     * （如 flourish 的 loginParams）。
     */
    private static final class Session {
        String openId = "";
        String userId = "";
        String token = "";
        String accountId = "";
        String accessToken = "";
        /** 服务端时间偏移（server_time - 本地 now，XR fn146/fn147 口径）。
         * 0.1925：aslk2018 上报已改回简单体，不再用该偏移；登录侧计算留着不动（无害）。 */
        long serverTimeOffset = 0;
        Object data;
        final Map<String, String> extra = new HashMap<>();
        final Map<String, String> params = new HashMap<>();

        String extra(String key) {
            String v = extra.get(key);
            return v == null ? "" : v;
        }
    }

    /** 该厂商是否每次提交都要重新登录（每次动作重新取 authCode 的厂商）。 */
    private static boolean loginPerAction(Vendor vendor) {
        // dianli100：每次动作都重新取 authCode（submit 里现取 reportCode），会话不复用
        return vendor == Vendor.DIANLI100;
    }

    /**
     * 登录一次，返回会话；失败返回 null（调用方 break，不再尝试）。
     * 需要 authCode 的厂商在各自 loginXxx 里现取一个新码（一次性，不复用、不缓存）。
     * <p>0.1885：厂商适配器——每个厂商的 login/submit 各自是独立的 builder 实现
     * （见本文件顶部「厂商适配器注册表」注释与 spec-0.1885 §1.2，builder 函数编号引自
     * GameTask.js）；登录与上报的格式可以不同（如 aslk2018 登录与上报都是简单体），
     * 差异写在各厂商的 loginXxx/submitXxx 里，不再用一个 {@code format} 参数统管。
     */
    private static Session login(Vendor vendor, Meta meta, String appId, String action,
                                 Map<String, String> headers) {
        try {
            switch (vendor) {
                case HALIGAME:
                    return loginHaligame(meta, appId, action, headers);
                case DIANWANSHIDAI:
                    return loginDianwanshidai(meta, appId, action, headers);
                case YYXX:
                    return loginYyxx(meta, appId, action, headers);
                case NEBULA:
                    return loginNebula(meta, appId, action, headers);
                case CPCHX:
                    return loginCpchx(meta, appId, action, headers);
                case HNYC:
                    return loginHnyc(meta, appId, action, headers);
                case DIANLI100:
                    return loginDianli100(meta, appId, action, headers);
                case D3GAMES:
                    return loginD3games(meta, appId, action, headers);
                case FLYSHEEP:
                    return loginFlysheep(meta, appId, action, headers);
                case GAMESAPI2:
                    return loginGamesapi2(meta, appId, action, headers);
                case TOMATO:
                    return loginTomato(meta, appId, action, headers);
                case RAYIANTWAY:
                    return loginRaiyantway(meta, appId, action, headers);
                case FLOURISH:
                    return loginFlourish(meta, appId, action, headers);
                case DEVOURAD:
                    return loginDevourad(meta, appId, action, headers);
                case MICROFUN:
                    return loginMicrofun(meta, appId, action, headers);
                case QUFANG:
                    return loginQufang(meta, appId, action, headers);
                case QMHD87:
                    return loginQmhd87(meta, appId, action, headers);
                case LUMOSFUN:
                    return loginLumosfun(meta, appId, action, headers);
                case MMHYGAME:
                    return loginMmhygame(meta, appId, action, headers);
                case TANWAN:
                    return loginTanwan(meta, appId, action, headers);
                case TRUEPLAY:
                    return loginTrueplay(meta, appId, action, headers);
                case IGAME58:
                    return loginIgame58(meta, appId, action, headers);
                case SOULGAME:
                    return loginSoulgame(meta, appId, action, headers);
                case QXYGAME:
                    return loginQxygame(meta, appId, action, headers);
                case MIHUANGAME:
                    return loginMihuangame(meta, appId, action, headers);
                case SHRYOU:
                    return loginShryou(meta, appId, action, headers);
                case XWZ:
                    return loginXwz(meta, appId, action, headers);
                case AIDALAN:
                    return loginAidalan(meta, appId, action, headers);
                case BEAUTIFULGARDEN:
                    return loginBeautifulgarden(meta, appId, action, headers);
                case CDWATERBEAR:
                    return loginCdwaterbear(meta, appId, action, headers);
                case JINGYOU:
                    return loginJingyou(meta, appId, action, headers);
                case LANDINTHEAIR:
                    return loginLandintheair(meta, appId, action, headers);
                case MANYOUKEJI2024:
                    return loginManyoukeji2024(meta, appId, action, headers);
                case MODYOO:
                    return loginModyoo(meta, appId, action, headers);
                case MOXIGAME:
                    return loginMoxigame(meta, appId, action, headers);
                case MOYANGMOYANG:
                    return loginMoyangmoyang(meta, appId, action, headers);
                case NHYHTAOBAO:
                    return loginNhyhtaobao(meta, appId, action, headers);
                case ONEMOXIGAME:
                    return loginOneMoxigame(meta, appId, action, headers);
                case SERVER8HALIGAME:
                    return loginServer8haligame(meta, appId, action, headers);
                case TGPAX:
                    return loginTgpax(meta, appId, action, headers);
                case ULTRALISK:
                    return loginUltralisk(meta, appId, action, headers);
                case YIGOMOB:
                    return loginYigomob(meta, appId, action, headers);
                case YOQU:
                    return loginYoqu(meta, appId, action, headers);
                case ZUIQIANGYINGYU:
                    return loginZuiqiangyingyu(meta, appId, action, headers);
                case CYGAME666:
                    return loginCygame666(meta, appId, action, headers);
                case HONGHUANGXIANYUN:
                    return loginHonghuangxianyun(meta, appId, action, headers);
                case MAOYUMENG:
                    return loginMaoyumeng(meta, appId, action, headers);
                case SHEEP:
                    return loginSheep(meta, appId, action, headers);
                case VIP888888:
                    return loginVip888888(meta, appId, action, headers);
                case YOUYANTECH:
                    return loginYouyantech(meta, appId, action, headers);
                case VIGAME:
                    return loginVigame(meta, appId, action, headers);
                case ASKB48:
                    return loginAskb48(meta, appId, action, headers);
                case MG:
                    return loginMg(meta, appId, action, headers);
                case CKPPX:
                    return loginCkppx(meta, appId, action, headers);
                case EWAN:
                    return loginEwan(meta, appId, action, headers);
                case NEBULAMY:
                    return loginNebulaMy(meta, appId, action, headers);
                case AWSDK:
                    return loginAwSdk(meta, appId, action, headers);
                case HUANYOU7:
                    return loginHuanyou7(meta, appId, action, headers);
                case ZHANGWAN:
                    return loginZhw(meta, appId, action, headers);
                default:
                    return null;
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务 厂商登录异常[" + meta.name + "]: " + t);
            return null;
        }
    }

    /**
     * 用已登录的会话提交一次行为；成功返回 true。
     * 失败时调用方清会话、下次循环重登（0.1854⑤），不要在这里 break。
     * <p>0.1885：厂商适配器（见本文件顶部「厂商适配器注册表」注释）：各厂商的 submitXxx
     * 各自实现自己的上报体；aslk2018 上报已改回简单体（0.1925，4007），qufang 上报只走 v3，
     * 其余厂商按各自原有实现。不再用 {@code format} 参数。
     */
    private static boolean submit(Session session, Vendor vendor, Meta meta, String appId, String action,
                                  Map<String, String> headers) {
        try {
            switch (vendor) {
                case HALIGAME:
                    return submitHaligame(session, meta, appId, action, headers);
                case DIANWANSHIDAI:
                    return submitDianwanshidai(session, meta, appId, action, headers);
                case YYXX:
                    return submitYyxx(session, meta, appId, action, headers);
                case NEBULA:
                    return submitNebula(session, meta, appId, action, headers);
                case CPCHX:
                    return submitCpchx(session, meta, appId, action, headers);
                case HNYC:
                    return submitHnyc(session, meta, appId, action, headers);
                case DIANLI100:
                    return submitDianli100(session, meta, appId, action, headers);
                case D3GAMES:
                    return submitD3games(session, meta, appId, action, headers);
                case FLYSHEEP:
                    return submitFlysheep(session, meta, appId, action, headers);
                case GAMESAPI2:
                    return submitGamesapi2(session, meta, appId, action, headers);
                case TOMATO:
                    return submitTomato(session, meta, appId, action, headers);
                case RAYIANTWAY:
                    return submitRaiyantway(session, meta, appId, action, headers);
                case FLOURISH:
                    return submitFlourish(session, meta, appId, action, headers);
                case DEVOURAD:
                    return submitDevourad(session, meta, appId, action, headers);
                case MICROFUN:
                    return submitMicrofun(session, meta, appId, action, headers);
                case QUFANG:
                    return submitQufang(session, meta, appId, action, headers);
                case QMHD87:
                    return submitQmhd87(session, meta, appId, action, headers);
                case LUMOSFUN:
                    return submitLumosfun(session, meta, appId, action, headers);
                case MMHYGAME:
                    return submitMmhygame(session, meta, appId, action, headers);
                case TANWAN:
                    return submitTanwan(session, meta, appId, action, headers);
                case TRUEPLAY:
                    return submitTrueplay(session, meta, appId, action, headers);
                case IGAME58:
                    return submitIgame58(session, meta, appId, action, headers);
                case SOULGAME:
                    return submitSoulgame(session, meta, appId, action, headers);
                case QXYGAME:
                    return submitQxygame(session, meta, appId, action, headers);
                case MIHUANGAME:
                    return submitMihuangame(session, meta, appId, action, headers);
                case SHRYOU:
                    return submitShryou(session, meta, appId, action, headers);
                case XWZ:
                    return submitXwz(session, meta, appId, action, headers);
                case AIDALAN:
                    return submitAidalan(session, meta, appId, action, headers);
                case BEAUTIFULGARDEN:
                    return submitBeautifulgarden(session, meta, appId, action, headers);
                case CDWATERBEAR:
                    return submitCdwaterbear(session, meta, appId, action, headers);
                case JINGYOU:
                    return submitJingyou(session, meta, appId, action, headers);
                case LANDINTHEAIR:
                    return submitLandintheair(session, meta, appId, action, headers);
                case MANYOUKEJI2024:
                    return submitManyoukeji2024(session, meta, appId, action, headers);
                case MODYOO:
                    return submitModyoo(session, meta, appId, action, headers);
                case MOXIGAME:
                    return submitMoxigame(session, meta, appId, action, headers);
                case MOYANGMOYANG:
                    return submitMoyangmoyang(session, meta, appId, action, headers);
                case NHYHTAOBAO:
                    return submitNhyhtaobao(session, meta, appId, action, headers);
                case ONEMOXIGAME:
                    return submitOneMoxigame(session, meta, appId, action, headers);
                case SERVER8HALIGAME:
                    return submitServer8haligame(session, meta, appId, action, headers);
                case TGPAX:
                    return submitTgpax(session, meta, appId, action, headers);
                case ULTRALISK:
                    return submitUltralisk(session, meta, appId, action, headers);
                case YIGOMOB:
                    return submitYigomob(session, meta, appId, action, headers);
                case YOQU:
                    return submitYoqu(session, meta, appId, action, headers);
                case ZUIQIANGYINGYU:
                    return submitZuiqiangyingyu(session, meta, appId, action, headers);
                case CYGAME666:
                    return submitCygame666(session, meta, appId, action, headers);
                case HONGHUANGXIANYUN:
                    return submitHonghuangxianyun(session, meta, appId, action, headers);
                case MAOYUMENG:
                    return submitMaoyumeng(session, meta, appId, action, headers);
                case SHEEP:
                    return submitSheep(session, meta, appId, action, headers);
                case VIP888888:
                    return submitVip888888(session, meta, appId, action, headers);
                case YOUYANTECH:
                    return submitYouyantech(session, meta, appId, action, headers);
                case VIGAME:
                    return submitVigame(session, meta, appId, action, headers);
                case ASKB48:
                    return submitAskb48(session, meta, appId, action, headers);
                case MG:
                    return submitMg(session, meta, appId, action, headers);
                case CKPPX:
                    return submitCkppx(session, meta, appId, action, headers);
                case EWAN:
                    return submitEwan(session, meta, appId, action, headers);
                case NEBULAMY:
                    return submitNebulaMy(session, meta, appId, action, headers);
                case AWSDK:
                    return submitAwSdk(session, meta, appId, action, headers);
                case HUANYOU7:
                    return submitHuanyou7(session, meta, appId, action, headers);
                case ZHANGWAN:
                    return reportZhw(meta, appId, action,
                            session == null ? "" : session.extra("authCode"), headers);
                default:
                    return false;
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务 厂商上报异常[" + meta.name + "]: " + t);
            return false;
        }
    }

    /**
     * 登录厂商服务器并上报行为；action 优先用阶梯任务下发的动作码，times 为还需上报次数
     * （阶梯进度差，一次上报推进 1 个进度）。返回实际成功上报次数（0.1854③⑤）。
     * <p>0.1885：厂商适配器（见本文件顶部「厂商适配器注册表」注释）：登录与上报的格式
     * 由各厂商的 loginXxx/submitXxx 各自决定，不再传 {@code format}。
     * <p>0.1885：会话与登录都在循环内（照 XR GameTask.js db [110]）：每轮先看会话，
     * 无会话时先建会话（enterGame + 首帧）再登录；提交失败清会话，下一轮重建会话再登录；
     * 提交成功复用会话与登录。首轮会话也在这里建（调用方 MiniGameReporter 不再预建）。
     * <p>0.1854③：一次登录、多次提交——登录只做一次，会话复用；提交失败清会话、下次循环重登；
     * 0.1854④：提交间隔 1200ms；0.1854⑤：失败不立即 break，计次后继续循环，循环结束按 done 数返回，
     * 调用方按现有 DONE/RETRY/UNABLE 映射。
     */
    public static int report(String appId, String title, String channel, String action, int times,
                             String listTitle) {
        return report(appId, title, channel, action, times, listTitle, false);
    }

    /**
     * 登录厂商服务器并上报行为；action 优先用阶梯任务下发的动作码，times 为还需上报次数
     * （阶梯进度差，一次上报推进 1 个进度）。返回实际成功上报次数（0.1854③⑤）。
     * <p>0.1934 F-2：{@code dedup} 为真时走当日去重门控（XR db [110]）：执行前查
     * {@code Status.hasFlagToday(key)}，已记则整单返回 0（不上报、不登录、不建会话）；
     * 整单循环结束、且成功数 &gt; 0、且提交失败数 &lt; 2 时写盘 {@code Status.flagToday(key)}。
     * 去重键的后缀默认用动作码（lb [405] 的动作码路，如组件任务的 !isTask 分支）。
     * <p>核心循环 db [110] 对齐点：循环条件含失败上限（表无 maxErr 时默认 2，失败达 2 次停轮）；
     * 登录失败即返回 0（XR 直接返回 false，已成功数也丢掉——原样照抄，错也是 XR 的错）；
     * 写盘在成功数 > 0 且失败数 < 2 时做，不看去重标志（查才看去重标志）；
     * 提交间隔 XR 用运行期全局 {@code executeIntervalInt}，反汇编里无取值，
     * mod 固定 1200ms 未动（未证实，待运行复核）。
     *
     * @param dedup 是否走当日去重门控（XR nb [410] 的 rb）
     */
    public static int report(String appId, String title, String channel, String action, int times,
                             String listTitle, boolean dedup) {
        return report(appId, title, channel, action, times, listTitle, dedup, false);
    }

    /**
     * 带去重键后缀选择的 report() 完整实现（包内可见，供 MiniGameReporter 的任务名上报路调用）。
     * <p>XR 的 gb [401]（任务名路）置 {@code m = '-' + taskName}、lb [405]（动作码路）置
     * {@code m = '-' + actionCode}；mod 的 report() 入口同时收到任务名（title）与动作码
     * （action），须由调用方指明键后缀取哪一个：{@code dedupByTitle} 为真时用任务名
     * （reportMiniGame 的 isTask 分支），为假时用动作码（runGameComponentTasks 的
     * !isTask 分支直接调用）。
     */
    static int report(String appId, String title, String channel, String action, int times,
                      String listTitle, boolean dedup, boolean dedupByTitle) {
        Meta meta = metaOf(appId);
        if (meta == null) {
            // 未适配游戏进入学习模式：探活已知族端点，日志用于补充适配
            learnMode(appId, title, channel, action);
            return 0;
        }
        if (channel != null && !channel.isEmpty()) {
            meta.channel = channel;
        }
        // 版本号统一取静态适配表（baseHeaders 里的 referer / alipayMiniMark 都用它）
        if (action == null || action.isEmpty()) {
            action = pickAction(meta, appId, title);
        }
        if (action.isEmpty()) {
            AntGameLog.runtime("游戏任务 厂商上报[" + meta.name + "] 跳过：任务标题无法确定动作码，title=" + title);
            return 0;
        }
        // XR db [110]：去重键恒定（gb [401] 取任务名、lb [405] 取动作码），查当日记录只在
        // w（调用方传的去重标志，即本方法的 dedup）为真时做，写盘则不看 w——成功就写。
        // 所以键总是算出来，查只在 dedup 时查，写在成功时写（见循环后）。
        String dedupKey = "gameTask::" + appId + "::" + meta.channel + "-"
                + (dedupByTitle ? title : action);
        if (dedup && Status.hasFlagToday(dedupKey)) {
            AntGameLog.runtime("游戏任务 厂商上报[" + meta.name + "]当日已上报，跳过：key=" + dedupKey);
            return 0;
        }
        lastSkipReason = "";
        AntGameLog.runtime("游戏任务 厂商上报[" + meta.name + "]#vendor=" + meta.vendor
                + "，channel=" + meta.channel + "，action=" + action + "，times=" + times
                + "（登录与上报的完整链接/请求体/响应见下方 厂商请求/厂商响应）");
        try {
            Map<String, String> headers = baseHeaders(meta, appId);
            // 厂商一次上报就推进 1 个阶梯进度；动作码里的 every_N 表示这 1 个进度等价于 N 次游戏行为
            // （如 qyj_game_pass_level_every_3：1 次上报=3 关），因此提交次数就是进度差，不能再乘 N。
            int every = MiniGameTaskTable.everyOf(appId, action);
            int n = Math.max(1, times);
            // 仅有登录、没有行为上报接口的 SDK 族：只登录一次，不进入 times 循环
            if (meta.vendor == Vendor.TUYOO || meta.vendor == Vendor.YXMNYS) {
                String authCode = AuthCodeHelper.getAuthCode(appId);
                if (authCode == null || authCode.isEmpty()) {
                    AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
                    return 0;
                }
                // 0.1885：会话与登录配对（照 db [110] 首轮）：先建会话再登录。
                MiniGameReporter.establishGameSession(appId, meta.channel);
                boolean ok = meta.vendor == Vendor.TUYOO
                        ? loginTuyoo(meta, appId, authCode, headers)
                        : loginYxmys(meta, appId, authCode, headers);
                // 只登录即上报的族，登录成功即整单成功；XR db [110] 写盘不看去重标志，成功就写。
                if (ok) {
                    Status.flagToday(dedupKey);
                }
                return ok ? n : 0;
            }
            AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]任务列表["
                    + MessageUtil.getTaskListName(listTitle) + "]，厂商=" + meta.vendor + "，次数=" + n
                    + (every > 1 ? "（每次上报=" + every + "次游戏行为）" : "") + "，开始登录并提交");
            int done = 0;
            // XR db [110] maxErr：提交失败计数，达 2 次停轮（见循环条件），也是写盘条件。
            int submitFailed = 0;
            // XR db [110] 里登录失败直接返回 false、不写盘；循环中途登录失败同样不写。
            boolean loginFailed = false;
            Session session = null;
            // XR db [110] 循环条件：轮次未满 且 失败数 < maxErr（表无 maxErr 时默认 2）。
            // 失败达 2 次即停轮，不再把剩余次数跑完；写盘条件（成功>0 且失败<2）与此一致。
            for (int i = 0; i < n && submitFailed < 2; i++) {
                // 会话与登录配对、都在循环内（0.1885，照 XR db [110]）：无会话时先建会话
                // （enterGame + 首帧）再登录；登录失败直接结束本轮。提交失败清会话，
                // 下一轮重建会话再登录；提交成功复用会话与登录。
                if (session == null || loginPerAction(meta.vendor)) {
                    if (session == null) {
                        MiniGameReporter.establishGameSession(appId, meta.channel);
                    }
                    session = login(meta.vendor, meta, appId, action, headers);
                    if (session == null) {
                        AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]登录失败，本轮不再尝试");
                        loginFailed = true;
                        break;
                    }
                }
                boolean once = submit(session, meta.vendor, meta, appId, action, headers);
                if (!once && !lastSkipReason.isEmpty()) {
                    // 预期状态（材料不足等）：记跳过停轮，不计提交失败、不重试同体
                    AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]跳过：" + lastSkipReason);
                    break;
                }
                if (once) {
                    done++;
                } else {
                    // 提交失败清会话，下次循环重登；失败达 2 次停轮（XR db [110] maxErr），
                    // 不再把剩余次数跑完。
                    submitFailed++;
                    session = null;
                    if (submitFailed >= 2) {
                        AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]提交失败达 2 次，停轮");
                    }
                }
                String progressMessage = "游戏任务🎮厂商上报[" + meta.name + "]"
                        + (n > 1 ? " 第" + (i + 1) + "/" + n + "次" : "")
                        + (once ? " 成功" : " 失败");
                if (once) {
                    AntGameLog.resultByTaskList(listTitle, progressMessage);
                } else {
                    AntGameLog.runtime(progressMessage);
                }
                if (i + 1 < n) {
                    Thread.sleep(1200);
                }
            }
            // XR db [110] 写盘：成功数 > 0 且失败数 < maxErr(2) 时写当日记录，不看去重标志；
            // 登录失败直接返回 false（见下），走不到写盘。全失败或失败数达上限不写。
            if (done > 0 && submitFailed < 2 && !loginFailed) {
                Status.flagToday(dedupKey);
            }
            // 上游：一批上报完补发一次上线（登录），触发厂商回传进度；不在每次上报后补发
            if (done > 0 && meta.vendor == Vendor.GAMESAPI2) {
                try {
                    loginGamesapi2(meta, appId, action, headers);
                } catch (Throwable ignored) {
                }
            }
            // XR db [110]：循环中登录失败直接返回 false，已成功数也丢掉——原样照抄，
            // 错也是 XR 的错，不由移植走形背锅。
            return loginFailed ? 0 : done;
        } catch (Throwable t) {
            AntGameLog.exception("厂商上报[" + meta.name + "]", "厂商接口", t,
                    "本轮按未上报返回，定论交调用方");
            return 0;
        }
    }

    // 逐次上报结果只记一份：成功由 report 主循环进度行（专项双写运行）记，
    // 失败由各 submit 的 vendorFailure 长诊断 + 主循环进度行记，不再另打结果行。

    /** 按标题选 actionCode：显式关键词 → 静态表中文动作名 → 显式默认项
     *  → 动作码语义兜底 → 单一动作唯一兜底；多动作未匹配返回空串。 */
    private static String pickAction(Meta meta, String appId, String title) {
        String text = title == null ? "" : title;
        // 0.1934 B-20 SHEEP 特例：羊了个羊表行无动作码，上报体根本不含动作码（只用累计次数），
        // 故标题直接作标签（只进日志）；标题为空仍走现有逻辑返回 ""，report() 按现有逻辑跳过。
        if (meta.vendor == Vendor.SHEEP && !text.isEmpty()) {
            return text;
        }
        // 显式关键词优先于表内标签：表里的泛化标签（如「任务/挑战」）会抢走更具体的
        // 「首领/BOSS」等动作；空关键词项只作为默认值，稍后再用。
        String extraDefault = "";
        if (meta.actions != null) {
            for (String[] action : meta.actions) {
                if (action[0].isEmpty()) {
                    if (extraDefault.isEmpty()) {
                        extraDefault = action[1];
                    }
                } else if (text.contains(action[0])) {
                    // 0.1900：alias 命中也须是本游戏表内的码，外来码跳过不返回。
                    if (isOwnAction(appId, action[1])) {
                        return action[1];
                    }
                    AntGameLog.runtime("游戏任务 动作码[" + appId + "]丢弃外来 alias 码: " + action[1]);
                }
            }
        }
        List<MiniGameTaskTable.Action> tableActions = MiniGameTaskTable.actions(appId);
        for (MiniGameTaskTable.Action action : tableActions) {
            if (action.matches(text)) {
                return action.code;
            }
        }
        if (!extraDefault.isEmpty() && isOwnAction(appId, extraDefault)) {
            return extraDefault;
        }
        String byBehavior = matchByBehavior(appId, text);
        if (!byBehavior.isEmpty()) {
            return byBehavior;
        }
        // 无阶梯、无关键词的通用「玩一玩」类任务：按表内默认动作兜底
        // （表里 alias 的空关键词项已在上面的 extraDefault 使用），
        // 仍取不到时用表内首个动作，至少提交一次行为，避免直接跳过。
        if (isGenericPlayTask(text) && !tableActions.isEmpty()) {
            String fallback = tableActions.get(0).code;
            AntGameLog.runtime("游戏任务 无动作关键词，按表内默认动作兜底: " + appId + " → " + fallback);
            return fallback;
        }
        // 只有唯一动作可以安全兜底；多动作无法确认时宁可跳过，也不能错报首项。
        return tableActions.size() == 1 ? tableActions.get(0).code : "";
    }

    /** 通用「玩一玩」类任务：只要求进入游戏玩一段时间，标题/描述里没有具体动作关键词。 */
    private static boolean isGenericPlayTask(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return text.contains("玩一玩") || text.contains("任意一款游戏") || text.contains("任意游戏")
                || text.contains("玩30s") || text.contains("玩30秒")
                || text.contains("玩60s") || text.contains("玩60秒")
                || text.contains("体验游戏") || text.contains("试玩");
    }

    /** 标题 → 动作语义兜底：任务内容里的行为词映射到 actionCode 的行为段。 */
    private static String matchByBehavior(String appId, String text) {
        String[][] rules = {
                {"闯关|通关|通过|过关|胜利|获胜|击败|挑战", "_pass|_level|_win|_mission|_boss|_tianguan"},
                {"消除|消消", "_xiaochu"},
                {"合成|合并", "_hecheng|_synthetise|_merge"},
                {"订单|居民|顾客", "_dingdan|_order|_gukedan"},
                {"开车|车辆|辆车", "_kaiche"},
                {"对局|对战|比赛", "_duiju|_match"},
                {"宝箱|开箱", "_baoxiang"},
                {"道具", "_daoju"},
                {"技能", "_jineng"},
                {"建造|建筑", "_jianzhu|_jianzao"},
                {"升级|升到", "_shengji"},
                {"体力", "_tili"},
                {"箭头", "_jiantou"},
                {"配对|匹配", "_pipei"},
                {"家具", "_jiaju"},
                {"主线", "_zhuxian"},
                {"日常", "_richang"},
                {"招募", "_zhaomu"},
                {"游历", "_take"},
                {"研发", "_gcyf"},
                {"伙伴", "_hbts"},
                {"任务", "_rw|_renwu"},
        };
        for (String[] rule : rules) {
            if (!containsAny(text, rule[0])) {
                continue;
            }
            // 先按规则里的片段顺序（_pass 在 _mission 前）再按动作匹配，
            // 避免表内 mission 排在 pass 前面时把「胜利/闯关」误判成任务码。
            for (String segment : rule[1].split("\\|")) {
                for (MiniGameTaskTable.Action action : MiniGameTaskTable.actions(appId)) {
                    if (action.code.contains(segment)) {
                        return action.code;
                    }
                }
            }
        }
        return "";
    }

    private static boolean containsAny(String text, String keywords) {
        for (String keyword : keywords.split("\\|")) {
            if (!keyword.isEmpty() && text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * gamesapi2（aslk2018 联运平台）：{@code /v2/game/login}（authCode 换 token）
     * → {@code /v2/zfb/taskReport}（authorization 头带 token）。
     * 与森林乐园每日鸡蛋任务同源（见 {@code GameTask} 枚举），全族 33 款的 gid
     * 均取自静态适配表（6 款另有独立协议版本 v），每次上报都重新登录。
     */
    // ==================== xwz 族（守护世界 wanzhushipin / Xwz_Sdk） ====================
    // 协议来源：XR GameTask.js [72] Na / [73] Oa / [395] Login / [396] AliCall（本次亲自核对）。
    // 流程：Login(1.0.7, openid=支付宝账号 UID, 客户端生成 login_key→uid)
    //       → AliCall(1.0.7, callname=AlipayIncrementSubmit, action_code+channel)。
    //       XR 没有 AlipayAccount 步（旧实现多一步，call_id_num 因此错位）；登录不用授权码。
    // 签名：参数键全小写按字典序拼 k=v&，body 尾追加 key=md5(串+"key="+密钥+f_c)；
    //       f_c 为 8 位随机串且必须同时出现在 body 参数里（缺了服务端回「非法调用a6」）。
    // 服务端不校验 alipayminimark / referer / UA；Login 响应可能带 _val_ 包装（11字符块前后半交换
    // 再 base64 解码）。

    /** xwz 会话缓存：appId+当前账号UID → 登录态（10 分钟内复用，免每次上报都登录）。
     *  key 必须带账号：同进程切账号时绝不能复用上一账号的 uid/openid（串号会把进度记到别人头上）。 */
    private static final Map<String, XwzSession> XWZ_SESSIONS = new HashMap<>();
    private static final long XWZ_SESSION_TTL = 10 * 60 * 1000L;

    private static final class XwzSession {
        final String openid;
        final String uid;
        final String loginKey;
        final long createdAt;
        int callId = 1;
        int saveCallId = 1;

        XwzSession(String openid, String uid, String loginKey) {
            this.openid = openid;
            this.uid = uid;
            this.loginKey = loginKey;
            this.createdAt = System.currentTimeMillis();
        }
    }

    private static String xwzBase(String appId) {
        String host = MiniGameTaskTable.param(appId, "loginHost");
        if (!host.isEmpty()) {
            return host;
        }
        return "https://shsj.wanzhushipin.cn/xiaoddd_zfb/";
    }

    private static String xwzVer(String appId) {
        String ver = MiniGameTaskTable.param(appId, "ver");
        return ver.isEmpty() ? "1229" : ver;
    }

    /** XR [72] Na：{@code RandomUtil.getRandomString(n)}，字符集为小写字母+数字 36 个
     *（jadx sk3.b：{@code h25.F(-87226488891654L)} 解码为 {@code "abcdefghijklmnopqrstuvwxyz0123456789"}，
     * 本次以 h25_decode.py 实解核对）。f_c 与 loginKey 随机串都用它。 */
    private static String xwzRandStr(int n) {
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /** xwz 签名：params 里必须已含 f_c；返回 "k=v&...&key=<md5>"。 */
    private static String xwzSign(Map<String, String> params, String keyVer, String fC) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder body = new StringBuilder();
        for (String k : keys) {
            body.append(k).append('=').append(params.get(k)).append('&');
        }
        String sign = md5(body + "key=" + XWZ_KEYS.get(keyVer) + fC);
        return body.append("key=").append(sign).toString();
    }

    /** xwz 登录（带 10 分钟会话缓存，按 appId+账号隔离）：XR [395] 只有一步 Login，
     * openid 直接取支付宝账号 UID（{@code baseHook.userId}），不调 AlipayAccount 换码；
     * Login 是首个 Na 调用，call_id_num/save_call_id 均为 1（XR [72] nextCallId 从 1 自增）。
     * launch 里 query 带 channel（XR [395]，旧实现缺 channel）。 */
    private static XwzSession xwzSession(String appId, Meta meta) {
        String sessKey = appId + "|" + UserIdMap.getCurrentUid();
        XwzSession sess = XWZ_SESSIONS.get(sessKey);
        if (sess != null && System.currentTimeMillis() - sess.createdAt < XWZ_SESSION_TTL) {
            return sess;
        }
        try {
            String base = xwzBase(appId);
            String ver = xwzVer(appId);
            // XR [395]：openid = baseHook.userId。mod 等价取法见 qxygame：
            // ApplicationHook.getUserId()，取不到回落 UserIdMap.getCurrentUid()。
            String openid = ApplicationHook.getUserId();
            if (openid == null || openid.isEmpty()) {
                openid = UserIdMap.getCurrentUid();
            }
            if (openid == null || openid.isEmpty()) {
                AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#xwz 未取到支付宝账号 UID，跳过");
                return null;
            }
            String launch = Base64.encodeToString(
                    ("{\"query\":{\"channel\":\"" + meta.channel + "\"},\"referrerInfo\":{}}")
                            .getBytes(StandardCharsets.UTF_8),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/x-www-form-urlencoded");

            // Login：客户端生成 login_key（毫秒时间戳+16位随机）换 uid（XR [395]）
            String loginKey = System.currentTimeMillis() + xwzRandStr(16);
            String fC2 = xwzRandStr(8);
            Map<String, String> p2 = new LinkedHashMap<>();
            p2.put("openid", openid);
            p2.put("version", ver);
            p2.put("sid", "-1");
            p2.put("login_key", loginKey);
            p2.put("scene", "0");
            p2.put("launch", launch);
            p2.put("from_pfm", "Android");
            p2.put("ver", ver);
            p2.put("platform", "301");
            p2.put("from_mobile", "1");
            p2.put("ios", "0");
            p2.put("save_call_id", "1");
            p2.put("sdkver", "129");
            p2.put("keycpruse", "1.0.7");
            p2.put("call_id_num", "1");
            p2.put("tick", String.valueOf(System.currentTimeMillis() / 1000));
            p2.put("tick_one_key", System.currentTimeMillis() + "__" + (1 + RANDOM.nextInt(9999999)));
            p2.put("f_c", fC2);
            String resp2 = post(base + "1.0.7/xiaoddd/Login", xwzSign(p2, "1.0.7", fC2), headers);
            JSONObject j2 = xwzUnwrap(resp2);
            long uid = j2.optLong("uid", 0);
            if (j2.optInt("code") != 0 || uid == 0) {
                vendorFailure("游戏任务⏭️[" + meta.name + "]#xwz 登录失败(Login)", resp2);
                return null;
            }
            sess = new XwzSession(openid, String.valueOf(uid), loginKey);
            XWZ_SESSIONS.put(sessKey, sess);
            AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#xwz 成功");
            return sess;
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#xwz 登录异常: " + t);
            return null;
        }
    }

    /** xwz 响应解包：响应可能带 _val_（11字符块前后半交换→base64→JSON）。 */
    private static JSONObject xwzUnwrap(String resp) throws Exception {
        JSONObject json = new JSONObject(resp);
        if (!json.has("_val_")) {
            return json;
        }
        String x = json.getString("_val_");
        StringBuilder m = new StringBuilder();
        StringBuilder iBuf = new StringBuilder("aa");
        int i = 0;
        while (i < x.length() - 11) {
            String a6 = x.substring(i, i + 6);
            if (a6.length() == x.length()) {
                a6 += "wxxswllk334ffe";
            }
            if (iBuf.length() == x.length()) {
                m.setLength(0);
            }
            String f5 = x.substring(i + 6, i + 11);
            if (f5.length() == x.length()) {
                f5 += "w334ffxxswllke";
            }
            iBuf.append(a6).append(f5);
            m.append(f5).append(a6);
            i += 11;
        }
        if (i < x.length()) {
            m.append(x.substring(i));
        }
        // 服务端可能发 URL-SAFE base64（含 - 和 _，新用户大响应实测出现），真机客户端的
        // Base64.decode 原文也有同样的归一化：replace(/[-_]/g) 后再解码
        String b64 = m.toString().replace('-', '+').replace('_', '/').replaceAll("\\s", "");
        String inner = new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
        return new JSONObject(inner);
    }

    /** xwz 上报：AlipayIncrementSubmit 一次推进 1 个进度。 */
    private static Session loginXwz(Meta meta, String appId, String action,
                                  Map<String, String> headers) {
        // XR [395] 登录不用授权码（openid 直接取支付宝账号 UID）；不取码。
        XwzSession sess = xwzSession(appId, meta);
        if (sess == null) {
            return null;
        }
        Session session = new Session();
        session.data = sess;
        return session;
    }

    private static boolean submitXwz(Session session, Meta meta, String appId, String action,
                                     Map<String, String> headers) {
        try {
            XwzSession sess = (XwzSession) session.data;
            if (sess == null) {
                return false;
            }
            sess.callId++;
            sess.saveCallId++;
            String fC = xwzRandStr(8);
            Map<String, String> p = new LinkedHashMap<>();
            p.put("uid", sess.uid);
            p.put("callname", "AlipayIncrementSubmit");
            p.put("user_id", sess.openid);
            p.put("action_code", action);
            p.put("channel", meta.channel);
            p.put("from_pfm", "Android");
            p.put("ver", xwzVer(appId));
            p.put("platform", "301");
            p.put("from_mobile", "1");
            p.put("ios", "0");
            p.put("save_call_id", String.valueOf(sess.saveCallId));
            p.put("login_key", sess.loginKey);
            p.put("sdkver", "129");
            p.put("keycpruse", "1.0.7");
            p.put("call_id_num", String.valueOf(sess.callId));
            p.put("tick", String.valueOf(System.currentTimeMillis() / 1000));
            p.put("tick_one_key", System.currentTimeMillis() + "__" + (1 + RANDOM.nextInt(9999999)));
            p.put("f_c", fC);
            Map<String, String> submitHeaders = new LinkedHashMap<>();
            submitHeaders.put("Content-Type", "application/x-www-form-urlencoded");
            String resp = post(xwzBase(appId) + "1.0.7/alipay/AliCall", xwzSign(p, "1.0.7", fC), submitHeaders);
            JSONObject json = new JSONObject(resp);
            if (json.optInt("code") == 0) {
                AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]#" + action
                        + " channel=" + meta.channel + " 结果=成功");
                return true;
            }
            vendorFailure("游戏任务 厂商上报[" + meta.name + "] xwz 拒绝", resp);
        } catch (Throwable t) {
            AntGameLog.exception("厂商上报[" + meta.name + "] xwz", "xwz AliCall", t,
                    "本次上报按失败返回");
        }
        return false;
    }

    // ==================== xwz 族结束 ====================

    /**
     * 0.1871①：v3 信封的 versionApp 取表词条的 clientVersion（XR GameTask.js fn145/fn147：
     * versionApp = a.clientVersion，a 即表词条）。词条没有 clientVersion 时返回 ""，
     * 表示该厂商不发 versionApp——绝不用别家厂商的默认值（如 qufang 的 "4.4.5"）套。
     * 兼容表里已用 versionApp 键的行（如 qufang 三款）。
     */
    public static String versionAppOf(String appId) {
        String v = MiniGameTaskTable.param(appId, "clientVersion");
        if (v.isEmpty()) {
            v = MiniGameTaskTable.param(appId, "versionApp");
        }
        return v;
    }

    /**
     * 0.1871①：hostName.event 取表词条的 eventHost（XR fn145：event = a.eventHost）。
     * 词条没有 eventHost 时返回 ""，表示不发该字段（mod 表目前没有任何 eventHost 参数）。
     */
    public static String eventHostOf(String appId) {
        return MiniGameTaskTable.param(appId, "eventHost");
    }

    /**
     * 0.1872：gid 取表词条的 gid（XR GameTask.js fn158/fn134/fn160：上报体里
     * get_field 'gid' → define_field 'gid'，与 reqId/scene/appId 并列；mod 表
     * aslk2018 词条都有 gid=zfb_xxx）。词条没有 gid 时返回 ""，表示不发该字段，
     * 绝不编造。厂商在 16:10（0.1870，versionApp="4.4.5"）与 17:32（0.1871，
     * versionApp 已省略）两次登录都回 "The Gid field is required"，而 14:47
     * 旧无签名简单体（含 gid）登录成功（code=1）——厂商登录要 gid，省略
     * versionApp  alone 不解决问题。
     */
    public static String gidOf(String appId) {
        return MiniGameTaskTable.param(appId, "gid");
    }

    /**
     * gamesapi2（aslk2018）登录。
     * <p>0.1885：登录只走简单体——aslk2018 适配器登录 builder fn144（请求头
     * qy-appid/qy-rid）+ fn145（无签名普通体）；mod 的简单体
     * {@code {v, code, pf:"zfb", reqId, gid, version}} 已实证可用（0.1868 14:47 与
     * 2026-12-02 19:01 脚本测试两次成功），fn145 形的富设备信息体曾被厂商以
     * "Gid field is required" 拒（0.1870），故登录不照抄 fn145，用已实证的简单体。
     * 成功判据为响应 {@code code==1} 且 {@code data.token} 非空；会话存 token 与
     * gid/v（上报用），userId 取 {@code data.user_id}，服务端时间偏移取响应顶层
     * {@code timestamp}（unix 秒，2026-12-03 20:21 实测与日志时间一致）；0.1925：
     * 上报已改回简单体，该偏移上报侧不再用，登录侧计算留着不动（无害）。
     */
    private static Session loginGamesapi2(Meta meta, String appId, String action,
                                        Map<String, String> headers) {
        try {
            String gid = MiniGameTaskTable.param(appId, "gid");
            if (gid.isEmpty()) {
                AntGameLog.runtime("游戏任务 厂商上报 缺 gid[" + meta.name + "]，无法走 gamesapi2");
                return null;
            }
            String authCode = AuthCodeHelper.getAuthCode(appId);
            if (authCode == null || authCode.isEmpty()) {
                AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
                return null;
            }
            // 0.1871①：versionApp 只取表词条的 clientVersion（无则不发）；不再默认 "4.4.5"
            //（那是 qufang 的值）。0.1872：gid 由 gamesapi2LoginBody 从表取（见 gidOf），
            //厂商登录明确要求 gid（16:10 与 17:32 两次 "Gid field is required"；17:32
            //已证实只省略 versionApp 不解决问题）。
            String versionApp = versionAppOf(appId);
            Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
            loginHeaders.put("content-type", "application/json; charset=utf-8");
            loginHeaders.put("qy-appid", appId);
            loginHeaders.put("qy-rid", UUID.randomUUID().toString());
            // 0.1874：生产一律传 HotConfig.defaults()（编译默认值），不读热配置文件。
            String loginResp = post(tableUrl(appId, "login", 0,
                            "https://gamesapi2.aslk2018.com/v2/game/login"),
                    gamesapi2LoginBody(appId, versionApp, authCode, meta.channel,
                            HotConfig.defaults()), loginHeaders);
            JSONObject loginJson = new JSONObject(loginResp);
            JSONObject data = loginJson.optJSONObject("data");
            String token = data == null ? "" : data.optString("token");
            if (loginJson.optInt("code") != 1 || token.isEmpty()) {
                vendorFailure("游戏任务 gamesapi2 登录失败[" + meta.name + "]", loginResp);
                return null;
            }
            Session session = new Session();
            session.token = token;
            session.userId = data == null ? "" : data.optString("user_id", "");
            // 服务端时间偏移（0.1925：aslk2018 上报已改回简单体，不再用；登录侧计算留着）：
            // 简单体登录响应顶层 timestamp 是 unix 秒；取不到时按 0（本地时钟与服务端基本同步）。
            long serverTime = loginJson.optLong("timestamp", 0) * 1000L;
            session.serverTimeOffset = serverTime > 0
                    ? serverTime - System.currentTimeMillis() : 0;
            String v = MiniGameTaskTable.param(appId, "v");
            if (v.isEmpty()) {
                v = meta.version;
            }
            session.extra.put("gid", gid);
            session.extra.put("v", v);
            return session;
        } catch (Throwable t) {
            AntGameLog.exception("厂商登录[" + meta.name + "] gamesapi2",
                    "gamesapi2 /v2/game/login", t, "本轮放弃厂商上报");
        }
        return null;
    }

    /**
     * gamesapi2（aslk2018）提交。
     * <p>0.1925：上报改回简单体（用户 2026-12-06 00:15 明确让改）。0.1885 的 v3 信封
     * 被厂商报 4007；简单体在 2026-12-05 三路脚本验证里回 code=1 且服务端记账。
     * 体见 gamesapi2SubmitBody（简单体）；头删 qy-appid / qy-rid / qy-uid，加
     * {@code authorization: <登录回的 token>}（小写键名，验证脚本同形），token 不在体内；
     * 成功判据为响应 JSON {@code code==1}。
     */
    private static boolean submitGamesapi2(Session session, Meta meta, String appId, String action,
                                           Map<String, String> headers) {
        try {
            Map<String, String> reportHeaders = new LinkedHashMap<>(headers);
            reportHeaders.put("content-type", "application/json; charset=utf-8");
            reportHeaders.put("authorization", session.token);
            String resp = post(tableUrl(appId, "submit", 0,
                        "https://gamesapi2.aslk2018.com/v2/zfb/taskReport"),
                    gamesapi2SubmitBody(appId, action, meta.channel), reportHeaders);
            boolean ok = false;
            if (resp != null) {
                try {
                    ok = new JSONObject(resp).optInt("code", -1) == 1;
                } catch (Throwable ignored) {
                }
            }
            if (ok) {
                AntGameLog.runtime("游戏任务 厂商上报[" + meta.name + "]成功");
                return true;
            }
            vendorFailure("游戏任务 厂商上报[" + meta.name + "] gamesapi2 拒绝", resp);
        } catch (Throwable t) {
            AntGameLog.exception("厂商上报[" + meta.name + "] gamesapi2",
                    "gamesapi2 /v2/zfb/taskReport", t, "本次上报按失败返回");
        }
        return false;
    }

    /**
     * 0.1874：功能调试页「测试厂商登录」按钮专用。只供调试页调用，生产路径不走这里。
     * <p>0.1875：调用方是支付宝进程内的 debugTestLogin 受控通道处理（ApplicationHook），
     * 不是调试页 UI 本身——UI 进程里 AuthCodeHelper.classLoader 为 null，取不到授权码；
     * 处理里先 HotConfig.load() 现读文件，把结果传进来。hot 为 null 时按编译默认。
     * 按 hot 里的 testAppId / testAction，对该游戏跑一次 gamesapi2 登录；action 是
     * "login_submit" 且登录成功时，再按热配置的上报参数提交一次。
     * 组装请求体走与生产同一套 gamesapi2LoginBody / gamesapi2SubmitBody（只差
     * hot 参数），测的就是生产代码；channel 固定用农场挪了个箭那轮的
     * "P2E_GAME_TRAN_CHANNEL"，与 17:32 生产登录一致。
     * <p>0.1925：登录只走简单体（成功判据 code==1 + data.token），上报改回简单体
     * （头 authorization、成功判据 code==1），与生产路由一致。热配置的 login.* /
     * submit.* 改写自此对 aslk2018 上报体不再生效（简单体里不用这些参数）。
     * <p>发包不走生产用的 post()/request()，而走 postForTest（只记 URL 与结果）；
     * 生产那条路 2026-12-18 起也只记一行结果了，但测试按钮没必要进厂商交换记录。返回给调试页显示的
     * 结果只写成败与厂商报错，不写授权码、uid、token 等敏感值。登录成功只记
     * "已收到 uid/token/server_time"，不记值。
     * <p>注意：本方法只测登录/上报，不触发农场轮次、不碰黑名单、不领奖。
     */
    public static String testGamesapi2Login(HotConfig.Effective hot) {
        try {
            if (hot == null) {
                hot = HotConfig.defaults();
            }
            String testAppId = hot.testAppId == null || hot.testAppId.isEmpty()
                    ? "2021006113622705" : hot.testAppId;
            String testAction = hot.testAction == null ? "login" : hot.testAction;
            Meta meta = metaOf(testAppId);
            if (meta == null) {
                String r = "不支持：表里没有该游戏，或词条缺 gid";
                AntGameLog.runtime("测试厂商登录 appId=" + testAppId + " " + r);
                return r;
            }
            String channel = "P2E_GAME_TRAN_CHANNEL";
            String authCode = AuthCodeHelper.getAuthCode(testAppId);
            if (authCode == null || authCode.isEmpty()) {
                String r = "取不到授权码，跳过";
                AntGameLog.runtime("测试厂商登录 appId=" + testAppId + " " + r);
                return r;
            }
            String versionApp = versionAppOf(testAppId);
            Map<String, String> loginHeaders = new LinkedHashMap<>(baseHeaders(meta, testAppId));
            loginHeaders.put("content-type", "application/json; charset=utf-8");
            loginHeaders.put("qy-appid", testAppId);
            loginHeaders.put("qy-rid", UUID.randomUUID().toString());
            String loginResp = postForTest(tableUrl(testAppId, "login", 0,
                            "https://gamesapi2.aslk2018.com/v2/game/login"),
                    gamesapi2LoginBody(testAppId, versionApp, authCode, channel, hot),
                    loginHeaders);
            JSONObject loginJson = new JSONObject(loginResp == null ? "" : loginResp);
            JSONObject data = loginJson.optJSONObject("data");
            String token = data == null ? "" : data.optString("token");
            boolean loginOk = loginJson.optInt("code") == 1 && !token.isEmpty();
            if (!loginOk) {
                String msg = loginJson.optString("msg", "");
                String r = msg.isEmpty() ? "登录失败：厂商未返回成功标记" : "登录失败：" + msg;
                AntGameLog.runtime("测试厂商登录 appId=" + testAppId + " " + r);
                return r;
            }
            AntGameLog.runtime("测试厂商登录 appId=" + testAppId + " 登录成功：已收到 uid/token（简单体登录）");
            StringBuilder result = new StringBuilder("登录成功：已收到 uid/token（简单体登录）");
            if ("login_submit".equals(testAction)) {
                String action = pickAction(meta, testAppId, "");
                if (action == null || action.isEmpty()) {
                    result.append("\n上报跳过：取不到动作码");
                    return result.toString();
                }
                Map<String, String> reportHeaders = new LinkedHashMap<>(baseHeaders(meta, testAppId));
                reportHeaders.put("content-type", "application/json; charset=utf-8");
                reportHeaders.put("authorization", token);
                String submitResp = postForTest(tableUrl(testAppId, "submit", 0,
                                "https://gamesapi2.aslk2018.com/v2/zfb/taskReport"),
                        gamesapi2SubmitBody(testAppId, action, channel), reportHeaders);
                boolean submitOk = false;
                String submitMsg = "";
                try {
                    JSONObject sj = new JSONObject(submitResp == null ? "" : submitResp);
                    submitOk = sj.optInt("code", -1) == 1;
                    submitMsg = sj.optString("msg", "");
                } catch (Throwable ignored) {
                }
                if (submitOk) {
                    result.append("\n上报成功（动作 ").append(action).append("，简单体）");
                    AntGameLog.runtime("测试厂商登录 appId=" + testAppId + " 上报成功（动作 " + action + "，简单体）");
                } else {
                    String fail = submitMsg.isEmpty()
                            ? "上报失败：厂商未返回成功标记" : "上报失败：" + submitMsg;
                    result.append("\n").append(fail);
                    AntGameLog.runtime("测试厂商登录 appId=" + testAppId + " " + fail);
                }
            }
            return result.toString();
        } catch (Throwable t) {
            AntGameLog.exception("测试厂商登录", "gamesapi2", t, "测试结束，不影响任务");
            return "测试异常：" + t;
        }
    }

    /**
     * 0.1874：测试按钮专用的 POST。只记 URL，不记请求体、不记响应体——请求体含
     * 授权码，响应含 uid/token。超时与生产一致。
     */
    private static String postForTest(String url, String body, Map<String, String> headers) throws Exception {
        AntGameLog.runtime("测试厂商登录 请求 POST " + AntGameLog.urlLabel(url));
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        if (body != null && !body.isEmpty()) {
            conn.setDoOutput(true);
        }
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                conn.setRequestProperty(entry.getKey(), entry.getValue());
            }
        }
        if (body != null && !body.isEmpty()) {
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body);
            }
        }
        int code = conn.getResponseCode();
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                code >= 200 && code <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        reader.close();
        conn.disconnect();
        AntGameLog.runtime("测试厂商登录 响应 POST " + AntGameLog.urlLabel(url) + " HTTP " + code);
        return sb.toString();
    }

    private static Map<String, String> baseHeaders(Meta meta, String appId) {
        Map<String, String> headers = new LinkedHashMap<>();
        String minimark = AlipayMiniMarkHelper.getAlipayMiniMark(appId, meta.version);
        headers.put("alipayminimark", minimark);
        AntGameLog.runtime("游戏任务 厂商上报 alipayminimark appId=" + appId
                + " version=" + meta.version + " len=" + minimark.length());
        headers.put("x-release-type", "ONLINE");
        headers.put("referer", "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "/"
                + meta.version + "/index.html");
        headers.put("user-agent", dynamicUa());
        return headers;
    }

    private static String dynamicUa() {
        String systemUa = System.getProperty("http.agent");
        if (systemUa == null || systemUa.isEmpty()) {
            systemUa = "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + ")";
        }
        String alipayVer;
        try {
            alipayVer = ApplicationHook.getAlipayVersion().getVersionString();
        } catch (Throwable t) {
            alipayVer = "";
        }
        return systemUa + " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + alipayVer
                + ") AlipayClient/" + alipayVer;
    }

    /** haligame：get_openid → user_action_submit，URL 以静态表为准。 */
    private static Session loginHaligame(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginUrl = tableUrl(appId, "login", 0, "https://zf.haligame.com/ajax/get_openid.php");
        // 登录 XR [282]：GET，auth_code 随查询串（照 microfun GET 范式）
        String sep = loginUrl.contains("?") ? "&" : "?";
        String openIdResp = request("GET", loginUrl + sep + "auth_code="
                + URLEncoder.encode(authCode, "UTF-8"), null, headers);
        String openId = findString(openIdResp, "open_id", "openid", "openId");
        // XR [283]：code === 0 严格数字判定（push_0 + strict_eq），字符串 "0" 不算。
        // 不要用 isCodeZero（它认字符串 "0"）；复用 jingyouCodeZero 的严格判定。
        boolean codeZero = false;
        try {
            codeZero = jingyouCodeZero(new JSONObject(openIdResp));
        } catch (Throwable t) {
            codeZero = false;
        }
        if (openId.isEmpty() || !codeZero) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#haligame 未取到 open_id", openIdResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        return session;
    }

    private static boolean submitHaligame(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String submitUrl = tableUrl(appId, "submit", 0, "https://zf.haligame.com/ajax/user_action_submit.php");
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        // XR [285]：上报头是表单编码，体也按表单序列化（mod 曾发 JSON 体却配表单头）。
        String resp = post(submitUrl, haligameSubmitBody(action, meta.channel, session.openId, true), formHeaders);
        // 成功格式 {"code":"10000","msg":"Success"}（code 是字符串）
        boolean ok = resp.contains("\"code\":\"10000\"");
        if (ok) {
            // 上游 1a6b350a：动作只是记账，补调上线/回流接口触发厂商回传进度
            try {
                String uid = URLEncoder.encode(session.openId, "UTF-8");
                request("GET", "https://server8.haligame.com:39110/get_user_data?uid=" + uid, null, headers);
                request("GET", "https://zfbu2.haligame.com:39003/player_return?uid=" + uid, null, headers);
            } catch (Throwable ignored) {
            }
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** dianwanshidai：user/login → ZfbSop/behavior（0.1932 P-1，按 XR [218]/[219] 打印号）。 */
    // ---- 0.1933 GameTask 第 2 批：aidalan ----
/**
 * 爱打蓝 aidalan —— 西游除妖（appId 2021004135635323）厂商适配器。
 *
 * <p>代码片段：粘贴进 {@code MiniGameVendorReporter.java}（与其它 loginXxx/submitXxx 并列）。
 * 不含 import：本文件已 import {@code org.json.JSONObject}、{@code java.util.*} 等；
 * {@code aidalanClientTimeZone} 里用了全限定名 {@code java.util.TimeZone}，无需补 import。
 *
 * <p>XR 证据（GameTask.js_5fcf3bb7.dis.txt，打印号，均经 map_fclosure.py 核对，
 * 注册表 cpool 90/91 = 打印号 [112]/[113]）：
 * <ul>
 *   <li>签名 ra [30]（反汇编行 1163–1186，计数闭包 [29] 行 1130–1162）：
 *       {@code MD5(字符频次串 + 'abcc5ca15e4a138a39cf65c59ab09c71')}，
 *       频次串 = 对 JSON 序列化后的上报体（不含 sign），按
 *       {@code A–Z a–z 0–9} 顺序数每个字符出现次数、十进制直连（无分隔符）。
 *       已用 QuickJS 2024-01-13 源码实证：{@code get_arg0} 读 {@code arg_buf}、
 *       {@code put_loc0} 写 {@code var_buf}，参数与局部变量分槽，计数闭包读到的
 *       {@code b} 就是 JSON 串局部变量，频次算法成立（见 spec §1.4）。</li>
 *   <li>上报体构造 U [31]（行 1187–1338）：game + device（含 extra）+ other +
 *       channel_platform 五段，字段与常量全在函数体内。</li>
 *   <li>上报 sa [33]（行 1344–1377）：体加 {@code sign=ra(体）}，POST JSON
 *      （{@code content-type: application/json}），经 S 解析（无效 JSON → null）。</li>
 *   <li>登录 execute [112]（行 5783–5900）：取授权码 → U 体 + verify{aaa:'aaa'} →
 *       POST {@code member.aidalan.com/v2/oauth/virtualCode} 取 virtual_code
 *      （须 ret==1 且非空）→ U 体（含 virtual_code）+ verify{third_open_id:'', flag:41,
 *       code:授权码} → POST {@code member.aidalan.com/v2/oauth/thirdOpenAuthorize}
 *       取 open_id（须 ret==1 且非空）→ 会话 {openId, virtualCode}。</li>
 *   <li>上报 execute [113]（行 5901–5953）：U 体（含会话 virtualCode）+
 *       verify{action_code, action_finish_channel, open_id, type:41} →
 *       POST {@code game.aidalan.com/v1/miniGame/gameAction}；
 *       成功判据见 {@link #aidalanContentOk} 的 javadoc（字节码字面是
 *       {@code content === true}，审计读作“content 非空”，实现取两者并集并在 spec §4 留残留）。</li>
 * </ul>
 *
 * <p>表依赖：mappingGameId 取表 param（见 aidalan-table.txt 补
 * {@code mappingGameId=200006646}，XR 注册表常量），缺失时回落同值；
 * gameVersion / sdkVersion 取表 param（行内已有），缺失回落 1.0 / 1.9.7。
 * loginUrl 两步 URL 表内已有（但表解析丢弃无 {@code =} 的分号段，见 spec §2，
 * 故第二步 URL 以 tableUrl fallback 形式写死，与 trueplay/qufang 的既有做法一致）。
 */

    /** 爱打蓝签名常量：ra [30] 行 55（XR 注册表外常量，直接写在签名函数体内）。 */
    private static final String AIDALAN_SIGN_KEY = "abcc5ca15e4a138a39cf65c59ab09c71";

    /** ra [30] 的字母表：频次统计顺序 A–Z a–z 0–9。 */
    private static final String AIDALAN_SIGN_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    /**
     * ra [30]：爱打蓝签名。
     * 对 {@code body}（不含 sign 字段）做 {@code JSON.stringify}，按字母表顺序数每个字符
     * 在该串里出现次数、十进制直连（无分隔符），再 {@code MD5(频次串 + 签名常量)}。
     * 频次统计与键顺序无关（只数字符个数），故 mod 的 {@code JSONObject}（不保序）可直接用；
     * 但序列化形态须与 JS 一致：{@code JSONObject.toString()} 与
     * {@code JSON.stringify} 在本体的值域内一致（ASCII + 原样输出的中文游戏名，
     * 均不转义非 ASCII，只转义 {@code "}、{@code \} 与控制字符）。
     */
    private static String aidalanSign(JSONObject body) throws Exception {
        String json = body.toString();
        int[] count = new int[AIDALAN_SIGN_ALPHABET.length()];
        for (int i = 0; i < json.length(); i++) {
            int idx = AIDALAN_SIGN_ALPHABET.indexOf(json.charAt(i));
            if (idx >= 0) {
                count[idx]++;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int c : count) {
            sb.append(c);
        }
        return md5(sb.toString() + AIDALAN_SIGN_KEY);
    }

    /**
     * U [31]：爱打蓝五段上报体。
     * {@code channel} = 本轮渠道（meta.channel）；{@code virtualCode} = 登录第一步
     * 换到的虚拟码，第一步传 {@code ""}（XR [112] 调 U 时第三参缺省）。
     * device 段内常量（屏 2400x1080、device_id 'h5'、device_name 'Android'、
     * os_ver/brand 字面 'undefined'、model 'Xiaomi 2210132C'、os_type '16'、
     * net_type '0'、screen_brightness 0、其余空串）全部照抄，不取真机值。
     */
    private static JSONObject aidalanInfoBody(Meta meta, String appId, String channel,
                                              String virtualCode) throws Exception {
        String mappingGameId = MiniGameTaskTable.param(appId, "mappingGameId");
        if (mappingGameId.isEmpty()) {
            mappingGameId = "200006646";
        }
        String gameVersion = MiniGameTaskTable.param(appId, "gameVersion");
        if (gameVersion.isEmpty()) {
            gameVersion = "1.0";
        }
        String sdkVersion = MiniGameTaskTable.param(appId, "sdkVersion");
        if (sdkVersion.isEmpty()) {
            sdkVersion = "1.9.7";
        }

        JSONObject game = new JSONObject();
        game.put("game_id", mappingGameId);
        game.put("game_name", meta.name);
        game.put("game_ver", gameVersion);

        JSONObject minigame = new JSONObject();
        minigame.put("channel", channel);
        JSONObject extra = new JSONObject();
        extra.put("minigame", minigame);
        extra.put("minigame_scene", "");

        JSONObject device = new JSONObject();
        device.put("screen_height", 2400);
        device.put("screen_width", 1080);
        device.put("device_id", "h5");
        device.put("ios_idfa", "");
        device.put("android_imei", "");
        device.put("android_adv_id", "");
        device.put("android_id", "");
        device.put("device_name", "Android");
        device.put("os_ver", "undefined");
        device.put("sdk_ver", sdkVersion);
        device.put("package_name", meta.name);
        device.put("os_type", "16");
        device.put("net_type", "0");
        device.put("user_agent", "");
        device.put("imsi", "");
        device.put("wifi_name", "");
        device.put("mac", "");
        device.put("brand", "undefined");
        device.put("model", "Xiaomi 2210132C");
        device.put("battery_level", "");
        device.put("screen_brightness", 0);
        device.put("virtual_code", virtualCode);
        device.put("extra", extra.toString());

        long now = System.currentTimeMillis();
        JSONObject other = new JSONObject();
        other.put("client_time_zone", aidalanClientTimeZone(now));
        other.put("client_ts", (now + 500) / 1000);

        JSONObject channelPlatform = new JSONObject();
        channelPlatform.put("ad_id", "minigames");
        channelPlatform.put("ios_channel_ad_id", "");
        channelPlatform.put("clue_token", "");

        JSONObject body = new JSONObject();
        body.put("game", game);
        body.put("device", device);
        body.put("other", other);
        body.put("channel_platform", channelPlatform);
        return body;
    }

    /**
     * U [31] 的 other.client_time_zone：{@code new Date().getTimezoneOffset()/60}。
     * JS 口径：偏移量 = 本地时间加多少分钟得 UTC（东八区为 -480）；符号与常规相反，
     * 偏移为负取 {@code "+ "}、否则取 {@code "- "}（符号后带一个空格），绝对值小于 10
     * 补一位 0，再拼 {@code ":00"}。如东八区得 {@code "+ 08:00"}。
     */
    private static String aidalanClientTimeZone(long now) {
        double offsetHours = -java.util.TimeZone.getDefault().getOffset(now) / 3600000.0;
        String sign = offsetHours < 0 ? "+ " : "- ";
        double abs = Math.abs(offsetHours);
        String absStr = abs == Math.floor(abs) ? Long.toString((long) abs) : Double.toString(abs);
        if (abs < 10) {
            absStr = "0" + absStr;
        }
        return sign + absStr + ":00";
    }

    /**
     * sa [33]：爱打蓝上报。
     * 体加 {@code sign=ra(体）}（签名算在加 sign 之前），POST JSON 到入参地址，
     * {@code content-type: application/json}；响应经 S 解析：空响应或无效 JSON
     * 记“请求失败[游戏名-地址]”返回 null（mod 各厂商点同款容忍处理；S 第 4 参的
     * 准确含义见 spec §4，未证实但不影响结果——login() 外层 try/catch 本来就返回 null）。
     * 注意：mod 的 request() 还会带上 baseHeaders（alipayminimark/referer/UA），
     * XR 的 sa 只发 content-type；与其它已实现厂商同款处理，不单独剥离。
     */
    private static JSONObject aidalanPost(Meta meta, String appId, String url, JSONObject body,
                                          Map<String, String> headers) throws Exception {
        body.put("sign", aidalanSign(body));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        String resp = post(url, body.toString(), jsonHeaders);
        if (resp == null || resp.isEmpty()) {
            AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#aidalan 请求失败[" + meta.name + "-" + AntGameLog.urlLabel(url) + "]：响应为空");
            return null;
        }
        try {
            return new JSONObject(resp);
        } catch (Throwable ignored) {
            AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#aidalan 请求失败[" + meta.name + "-" + AntGameLog.urlLabel(url) + "]：响应不是 JSON");
            return null;
        }
    }

    /** 爱打蓝登录 execute [112]：虚拟码 → thirdOpenAuthorize 取 open_id。 */
    private static Session loginAidalan(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        // 第一步：U 体 + verify{aaa:'aaa'} → virtualCode 取虚拟码
        JSONObject body1 = aidalanInfoBody(meta, appId, meta.channel, "");
        JSONObject verify1 = new JSONObject();
        verify1.put("aaa", "aaa");
        body1.put("verify", verify1);
        JSONObject resp1 = aidalanPost(meta, appId,
                tableUrl(appId, "login", 0, "https://member.aidalan.com/v2/oauth/virtualCode"),
                body1, headers);
        String virtualCode = "";
        if (resp1 != null) {
            JSONObject content = resp1.optJSONObject("content");
            if (content != null) {
                virtualCode = content.optString("virtual_code", "");
            }
        }
        if (resp1 == null || resp1.optInt("ret", 0) != 1 || virtualCode.isEmpty()) {
            vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#aidalan 未取到 virtual_code", resp1);
            return null;
        }
        // 第二步：U 体（含 virtual_code）+ verify{third_open_id:'', flag:41, code:授权码}
        // → thirdOpenAuthorize 取 open_id
        JSONObject body2 = aidalanInfoBody(meta, appId, meta.channel, virtualCode);
        JSONObject verify2 = new JSONObject();
        verify2.put("third_open_id", "");
        verify2.put("flag", 41);
        verify2.put("code", authCode);
        body2.put("verify", verify2);
        JSONObject resp2 = aidalanPost(meta, appId,
                tableUrl(appId, "login", 1, "https://member.aidalan.com/v2/oauth/thirdOpenAuthorize"),
                body2, headers);
        String openId = "";
        if (resp2 != null) {
            JSONObject content = resp2.optJSONObject("content");
            if (content != null) {
                openId = content.optString("open_id", "");
            }
        }
        if (resp2 == null || resp2.optInt("ret", 0) != 1 || openId.isEmpty()) {
            vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#aidalan 未取到 open_id", resp2);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.extra.put("virtualCode", virtualCode);
        return session;
    }

    /** 爱打蓝上报 execute [113]：gameAction，type 41。 */
    private static boolean submitAidalan(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://game.aidalan.com/v1/miniGame/gameAction");
        JSONObject body = aidalanInfoBody(meta, appId, meta.channel, session.extra("virtualCode"));
        JSONObject verify = new JSONObject();
        verify.put("action_code", action);
        verify.put("action_finish_channel", meta.channel);
        verify.put("open_id", session.openId);
        verify.put("type", 41);
        body.put("verify", verify);
        JSONObject resp = aidalanPost(meta, appId, submitUrl, body, headers);
        boolean ok = resp != null && resp.optInt("ret", 0) == 1 && aidalanContentOk(resp);
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * 上报成功判据 [113] 的 content 一半：字节码字面是 {@code content === true}
     *（行 90–97：取 content 后 {@code push_0 + lnot + strict_eq}，即与布尔 true 全等），
     * 审计 chunk-C 读作“content 非空”。两者在服务端回 {@code content:true} 时一致；
     * 若服务端回对象/字符串，字面读法会使 XR 永远判失败——与“XR 能做”矛盾。
     * 实现取并集：ret==1 且 content 存在且为真值（布尔取本身、字符串非空、
     * 对象/数组非空、数字非 0），覆盖两种读法；真凭实据待一次真实 gameAction
     * 响应确认 content 形态（见 spec-aidalan.md §4 U-A1）。
     */
    private static boolean aidalanContentOk(JSONObject resp) {
        if (!resp.has("content") || resp.isNull("content")) {
            return false;
        }
        Object content = resp.opt("content");
        if (content instanceof Boolean) {
            return (Boolean) content;
        }
        if (content instanceof String) {
            return !((String) content).isEmpty();
        }
        if (content instanceof JSONObject) {
            return ((JSONObject) content).length() > 0;
        }
        if (content instanceof org.json.JSONArray) {
            return ((org.json.JSONArray) content).length() > 0;
        }
        if (content instanceof Number) {
            return ((Number) content).doubleValue() != 0;
        }
        return true;
    }

    // ---- 0.1933 GameTask 第 2 批：beautifulgarden ----
/**
 * beautifulgarden（农场萌小院）厂商适配器 —— 待合入 MiniGameVendorReporter.java 的方法片段。
 *
 * <p>XR 依据：GameTask.js 打印号 [236] 登录体 / [237] 登录取标识 / [238] 上报体 /
 * [239] 上报成功判定；注册表 dis L18030–L18095。函数号已用 map_fclosure.py
 * 对 .bin 核对：cpool 228→[236]、229→[237]、230→[238]、231→[239]。
 * 审计：gametask-full-parity-2026-12-06.md B-9 行（函数 236–239）；移植表
 * gametask-porting-items-2026-12-07.md B-9 行（缺口属实，原“已定不做”是双重阻塞；
 * 本次核实：阻塞①已不存在——见 beautifulgarden-table.txt；只剩注册 + 适配器）。
 * 表行：MiniGameTaskTable.java L152（appId 2021004115691527，动作码
 * ncmxy_game_dingdan_every_1^1 / ncmxy_game_synthetise_num_10^10，双 URL 与
 * loginMethod=POST/submitMethod=POST 已与 XR 一致；clientVersion=v1.109.0 需补表，
 * 见 beautifulgarden-table.txt）。
 *
 * <p>要点：
 * <ul>
 *   <li>登录 POST JSON [236] {authCode: 授权码, channel: 频道, reqIdx: 自增序号,
 *       targetServer: 'onlineA', clientVersion: 'v1.109.0'}，字段顺序照 XR；
 *       clientVersion 取 XR 注册表 app 词条（dis L18045），mod 经表 param
 *       clientVersion 取（先例：L1308 取 clientVersion 作 versionApp）。</li>
 *   <li>reqIdx 是 XR 模块级共享计数器 x：初值 1（[418] 初始化 dis L15596–L15599，
 *       bc 437–438 push_1 → put_var_ref2 2:x），登录 [236] 与上报 [238] 各调一次
 *       post_inc（先取值、再加 1），且与 oneMoxigame [242]/[244]、moxigame [259]/[261]
 *       共用同一个 x（[418] 闭包表里只有一个 x，dis L15434）。mod 用静态字段
 *       moxigameReqIdx 复现（初值 1，登录/上报共用；以后接 oneMoxigame/moxigame
 *       时必须复用本字段，不许各建各的）。</li>
 *   <li>取标识 [237]：响应 code 严格等于数字 200 且 data 非空时，返回
 *       {gameId: data.gameId, token: data.token}，否则 null；gameId 与 token
 *       缺一不可（上报 [238] 两字段都要）。mod：token 进 session.token，
 *       gameId 进 session.extra("gameId")。</li>
 *   <li>上报 POST JSON [238] {actionCode: 动作码, finishChannel: 频道, reqIdx: 自增序号,
 *       gameId: 会话.gameId, token: 会话.token, targetServer: 'onlineA',
 *       clientVersion: 'v1.109.0'}——注意上报字段名是 finishChannel（不是
 *       action_finish_channel / event_finish_channel），不要按别家习惯改名。</li>
 *   <li>成功判定 [239]：响应 code 严格等于数字 200。</li>
 *   <li>登录/上报均无厂商级 buildHeader、无 useRawBody（注册表 login/submit 对象只有
 *       url/method/buildData/extractor，dis L18066–L18089）；mod 按文件惯例用
 *       baseHeaders + 显式 application/json 头。</li>
 * </ul>
 */

/**
 * moxigame 系共享自增序号：复现 XR 模块级计数器 x（初值 1，[418] dis L15596–L15599）。
 * beautifulgarden 登录 [236] / 上报 [238] 各取一次（post_inc：先取值、再加 1）；
 * XR 里 oneMoxigame [242]/[244]、moxigame [259]/[261] 共用同一个 x——以后接那两家时
 * 必须复用本字段，不许各建各的。调用路径与文件内其余静态状态（如 DEVICE_UUID）一样是
 * 单线程假设，不另加锁。
 * 放置：类静态字段区（如 DEVICE_UUID 附近）。
 */
private static int moxigameReqIdx = 1;

/**
 * beautifulgarden（农场萌小院）：POST 登录换 {gameId, token}。XR [236]–[237]。
 * 登录 POST https://partition-zfb.moxigame.cn/api/role/login。
 */
private static Session loginBeautifulgarden(Meta meta, String appId, String action,
                                            Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // XR 注册表 clientVersion='v1.109.0'（dis L18045），mod 经表 param 取（先例 L1308）
    String clientVersion = MiniGameTaskTable.param(appId, "clientVersion");
    if (clientVersion.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#beautifulgarden 缺 clientVersion（表 param），跳过厂商上报");
        return null;
    }
    // XR [236]：{authCode:<授权码>, channel:<频道>, reqIdx:<自增序号>,
    // targetServer:'onlineA', clientVersion:<版本>}（字段顺序照 XR）
    JSONObject login = new JSONObject();
    login.put("authCode", authCode);
    login.put("channel", meta.channel);
    login.put("reqIdx", moxigameReqIdx++);
    login.put("targetServer", "onlineA");
    login.put("clientVersion", clientVersion);
    Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
    loginHeaders.put("content-type", "application/json; charset=utf-8");
    String loginResp = post(tableUrl(appId, "login", 0,
                    "https://partition-zfb.moxigame.cn/api/role/login"),
            login.toString(), loginHeaders);
    // XR [237]：code===200（数字）且 data 非空时取 {gameId: data.gameId, token: data.token}，
    // 否则 null；两字段缺一不可。显式按 data 路径解析，不用 findString（它会递归全树，
    // 响应里若别处另有 gameId/token 必须不取）。
    if (!isCode200(loginResp)) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#beautifulgarden 登录失败", loginResp);
        return null;
    }
    String gameId = "";
    String token = "";
    try {
        JSONObject data = new JSONObject(loginResp).optJSONObject("data");
        if (data != null) {
            gameId = data.optString("gameId");
            token = data.optString("token");
        }
    } catch (Throwable ignored) {
        // 非 JSON 响应：gameId/token 留空，走下方失败分支
    }
    if (gameId.isEmpty() || token.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#beautifulgarden 未取到 gameId/token", loginResp);
        return null;
    }
    Session session = new Session();
    session.token = token;
    session.extra.put("gameId", gameId);
    return session;
}

/**
 * beautifulgarden（农场萌小院）：POST 上报。XR [238]–[239]。
 * 上报 POST https://two-zfb.moxigame.cn/beautifulgarden-zfb-ncxy/api/api/redirectAlipay。
 */
private static boolean submitBeautifulgarden(Session session, Meta meta, String appId, String action,
                                             Map<String, String> headers) throws Exception {
    String clientVersion = MiniGameTaskTable.param(appId, "clientVersion");
    String gameId = session.extra("gameId");
    if (clientVersion.isEmpty() || gameId.isEmpty()
            || session.token == null || session.token.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#beautifulgarden 缺 clientVersion/gameId/token，跳过厂商上报");
        return false;
    }
    // XR [238]：{actionCode:<动作码>, finishChannel:<频道>, reqIdx:<自增序号>,
    // gameId:<会话.gameId>, token:<会话.token>, targetServer:'onlineA',
    // clientVersion:<版本>}（字段顺序照 XR；finishChannel 不要改名成 action_finish_channel）
    JSONObject body = new JSONObject();
    body.put("actionCode", action);
    body.put("finishChannel", meta.channel);
    body.put("reqIdx", moxigameReqIdx++);
    body.put("gameId", gameId);
    body.put("token", session.token);
    body.put("targetServer", "onlineA");
    body.put("clientVersion", clientVersion);
    Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
    submitHeaders.put("content-type", "application/json; charset=utf-8");
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://two-zfb.moxigame.cn/beautifulgarden-zfb-ncxy/api/api/redirectAlipay"),
            body.toString(), submitHeaders);
    // XR [239]：响应 code 严格等于数字 200
    boolean ok = isCode200(resp);
    if (!ok) {
        vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：cdwaterbear ----
// B-5 cdwaterbear（成语水熊）适配器 —— MiniGameVendorReporter.java 新增方法
// XR 来源：GameTask.js_5fcf3bb7 快照，顶层函数 [418] _eval_ 注册表词条 'cdwaterbear'
// （反汇编行 17369–17440；cpool 187→[199]、188→[200]、189→[201]、190→[202]，
// 以 ~/workspace/sesame-merge/map_fclosure.py 对照，cpool 下标 ≠ 打印号）。
// 服务游戏：成语状元（2021004182639175）、躺平植物战僵尸（2021004157672803）、
// 超凡打螺丝（2021004159660680）。表行 MiniGameTaskTable.java L125–127。
// 前置表改动：三行须补 gameID 参数（见 cdwaterbear-table.txt），否则 login/submit
// 取不到 gameID 而直接跳过。
/**
 * cdwaterbear 登录（XR [199] buildData + [200] extractor）。
 * 登录：POST https://idauth.cdwaterbear.cn/createaccount（注册表反汇编行 17413–17424，
 * method 'POST'，无 buildHeader → Q 默认头 content-type: application/json; charset=utf-8，
 * 无 useRawBody → 走 S 解析 + extractor）。
 * 登录体 [199]（反汇编行 8916–8947，入参 a=游戏词条）：
 * <pre>
 * {platform: "alipay", jwt: "", gameID: a.gameID,
 *  third: {code: &lt;授权码&gt;, anonymous_code: &lt;授权码&gt;, openid: ""},
 *  strict: 1, inviteId: "", chatType: 1}
 * </pre>
 * 授权码取法：Debug.getAuthCode(a.appId) → mod 侧 AuthCodeHelper.getAuthCode(appId)。
 * 注意：请求体里的 jwt 是空串；会话 jwt 从响应里取。
 * 取标识 [200]（反汇编行 8948–8957）：响应根级 {@code jwt}，为空则 null（登录失败）。
 */
private static Session loginCdwaterbear(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    String gameID = MiniGameTaskTable.param(appId, "gameID");
    if (gameID.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cdwaterbear 缺 gameID（表 param），跳过");
        return null;
    }
    JSONObject third = new JSONObject();
    third.put("code", authCode);
    third.put("anonymous_code", authCode);
    third.put("openid", "");
    JSONObject login = new JSONObject();
    login.put("platform", "alipay");
    login.put("jwt", "");
    login.put("gameID", gameID);
    login.put("third", third);
    login.put("strict", 1);
    login.put("inviteId", "");
    login.put("chatType", 1);
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String loginResp = post(tableUrl(appId, "login", 0,
            "https://idauth.cdwaterbear.cn/createaccount"), login.toString(), jsonHeaders);
    String jwt = "";
    try {
        jwt = new JSONObject(loginResp).optString("jwt");
    } catch (Throwable ignored) {
    }
    if (jwt.isEmpty()) {
        vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#cdwaterbear 登录未取到 jwt", loginResp);
        return null;
    }
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#cdwaterbear 成功");
    Session session = new Session();
    session.token = jwt;
    return session;
}

/**
 * cdwaterbear 上报（XR [201] buildData + [202] buildHeader；无 extractor）。
 * 上报：POST https://idauth.cdwaterbear.cn/alipayIncrementGameAction（注册表反汇编行
 * 17425–17440，method 'POST'，useRawBody=true——反汇编行 17438–17439：
 * {@code push_0; lnot} → true）。
 * 上报体 [201]（反汇编行 8958–8975，入参 a=词条、b=登录标识（本厂商未用）、c=频道）：
 * <pre>
 * {platform: "alipay", gameID: a.gameID, channel: c,
 *  userid: baseHook.userId, actionCode: a.actionCode}
 * </pre>
 * 注意：登录标识 jwt 不进体，只进请求头；userid 取支付宝用户 id（baseHook.userId →
 * mod 侧 ApplicationHook.getUserId()，取不到回落 UserIdMap.getCurrentUid()，
 * 与 submitQxygame 的写法一致）。
 * 上报头 [202]（反汇编行 8976–8982，入参 b=登录标识 jwt）：
 * {@code {authorization: b}}——键小写、jwt 原值，不加 Bearer 前缀；其余头沿用 Q 默认
 * （content-type: application/json; charset=utf-8 等，由 baseHeaders 提供）。
 * 成功判定：submit 无 extractor 且 useRawBody=true，$a [95] 直接返回原始响应
 * （反汇编行 5079–5096：useRawBody 为真时响应非空即返回、为空返回 null），
 * 即收到任何非空响应即算成功，无结构化 code 校验——照抄此口径。
 */
private static boolean submitCdwaterbear(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
    String gameID = MiniGameTaskTable.param(appId, "gameID");
    if (gameID.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cdwaterbear 缺 gameID（表 param），跳过");
        return false;
    }
    String alipayUserId = ApplicationHook.getUserId();
    if (alipayUserId == null || alipayUserId.isEmpty()) {
        alipayUserId = UserIdMap.getCurrentUid();
    }
    JSONObject body = new JSONObject();
    body.put("platform", "alipay");
    body.put("gameID", gameID);
    body.put("channel", meta.channel);
    body.put("userid", alipayUserId == null ? "" : alipayUserId);
    body.put("actionCode", action);
    Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
    submitHeaders.put("content-type", "application/json; charset=utf-8");
    submitHeaders.put("authorization", session.token);
    String resp = post(tableUrl(appId, "submit", 0,
            "https://idauth.cdwaterbear.cn/alipayIncrementGameAction"), body.toString(), submitHeaders);
    boolean ok = resp != null && !resp.isEmpty();
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：jingyou ----
// jingyou-adapter.java — B-4 jingyou（悠悠）农场流适配器代码片段
// ============================================================
// 用途：只挖证据、写代码片段。不要直接粘进 mod 文件、不提交、不构建。
// 目标文件：~/workspace/sesame-merge/mod/app/src/main/java/io/github/aw1y2z/sesame/model/task/antGame/MiniGameVendorReporter.java
// 放置位置：loginSoulgame/submitSoulgame 附近（与其它 loginXxx/submitXxx 并列）；
//           常量与签名器放在 soulgameSig 附近；Vendor 枚举、注册、分发见 jingyou-register.txt。
// 依赖的既有成员（均已在该文件内，无需新增 import）：AuthCodeHelper、Log、Meta、Session、
//   tableUrl(appId, phase, step, fallback)、post(url, body, headers)、md5()（L4104–L4116，小写 hex）、
//   randomHex(n)（L4117）、isCodeZero()（未用，见 jingyouCodeZero 说明）、alipayVersion()（L3626）、
//   vendorFailure(message, resp)、JSONObject / LinkedHashMap / ArrayList / Collections / List / Map /
//   Iterator（Iterator 需核对 import，不在文件里时补 import java.util.Iterator;）。
//
// 证据（先读透再写码，铁律：每个参数追到来源）：
// - 抠清报告 ~/workspace/sesame-merge/gametask-fix-clarity-2026-12-07.md「补挖：B-4 jingyou」节。
// - 反汇编 ~/workspace/xr-capture/captures/XRScriptCapture/GameTask.js_5fcf3bb7.dis.txt，
//   函数号已用 ~/workspace/sesame-merge/map_fclosure.py 对 .bin 算映射（本次实测）：
//   cpool 136→[150]、137→[151]、138→[152]、139→[153]、140→[154]、141→[155]、142→[156]、143→[157]；
//   cpool 132='1760063194'（小鸡 sdkAppId）、134='1750390480'（解压 sdkAppId）。报告统一用打印号 === [N]。
// - 审计 ~/workspace/sesame-merge/gametask-full-parity-2026-12-06.md：总表 L53、V-16（L238）、U-14（L282）、
//   U-39（L305）、§6 逐函数行 L486–L493；移植表 gametask-porting-items-2026-12-07.md B-4 行（L37）。
// - 7 个影响问题（spec-jingyou.md §4）是 rung-② 残留，本次不阻塞写码：实现照抄 XR 链，不用自己的判断替代。

    // ---------------------------------------------------------------- jingyou（悠悠）
    // XR 适配器 [418]：两款游戏共用同一套 init→login→report 链，仅 sdkAppId 与动作码不同。
    // 小鸡方块拼图：支付宝 appId 2021005197696986，sdkAppId 1760063194，动作
    //   xjfkpt_game_jingdian_every_500（count 500）、xjfkpt_game_pass_every_1（count 1）；
    // 解压俄罗斯方块：支付宝 appId 2021005176645204，sdkAppId 1750390480，动作
    //   jyelsfk_game_pass_every_1（count 1）。channelId/clientVer/sdkVer/appKey 两款相同。

    /** jingyou SDK 根地址。表行 loginUrl/submitUrl 已是同值，此处只作回退。 */
    private static final String JY_BASE = "https://pt-sdk-api.jingyougz.com";
    private static final String JY_INIT_PATH = "/api/v1/app/init";
    private static final String JY_LOGIN_PATH = "/api/v1/platform/login";
    private static final String JY_REPORT_PATH = "/api/v1/platform/action_report";
    /** XR 适配器 [418] 两款游戏共用的固定值：channelId/clientVer/sdkVer（dis L16232–L16273 一带）。 */
    private static final String JY_CHANNEL_ID = "1036";
    private static final String JY_CLIENT_VER = "7.2.5";
    private static final String JY_SDK_VER = "1.4.16";
    /** appKey 回退值：表行已有 appKey 时以 meta.appKey 为准（metaOf 经 firstParam 取表值）。 */
    private static final String JY_APP_KEY_FALLBACK = "ofHCFJVjdl7Wr169G5uSOmXjKaMEIniT";
    /** XR 签名白名单 Ha（[418] 内构造，字符串见抠清报告注 dis L15686–L15693；12 键，与 GameCenter JY_SIGN_KEYS 相同）。 */
    private static final String[] JY_SIGN_KEYS = {"app_id", "channel_id", "aid", "ad_group", "sdk_ver",
            "sdk_type", "client_ver", "t", "trace_id", "device_id", "os", "os_ver"};

    /**
     * XR [418]：app_id 取各游戏的 sdkAppId，不是支付宝 appId。
     * 小鸡方块拼图 1760063194（dis cpool 132；[418] L16232），解压俄罗斯方块 1750390480（cpool 134；L16265）。
     * 表行没有 sdkAppId 参数，故此处按支付宝 appId 硬编码映射；未知 appId 回空串、调用方拒绝登录。
     */
    private static String jingyouSdkAppId(String appId) {
        if ("2021005197696986".equals(appId)) {
            return "1760063194";
        }
        if ("2021005176645204".equals(appId)) {
            return "1750390480";
        }
        return "";
    }

    /**
     * XR [150] init 请求体（登录第 1 步请求体构造器；dis L7772–L7897）。
     * 逐字照抄：t 为秒（Math.floor(Date.now()/1000)）；device_id 留空串（等服务端下发）；
     * device_info/model/brand/os_ver/system 全部写死 XR 值；query 带 oriChInfo；
     * trace_id/device_uuid 为“秒 + 随机串”（RandomUtil.getRandomString(32)/(22)）。
     * 返回未签名体；调用方用 {@link #jingyouSignJa} 签名后发送，并把未签名体存进会话 baseData
     * （XR [150] 尾部 b.baseData = 体，[152]/[155] 复制它再签名；Ja 内部复制、不改原体）。
     * 两处与 XR 无法逐字对齐、已在 spec-jingyou.md §4 挂残留：
     * device_info.version 取值（Q5：XR hostVersionName 真实值未抠到，此处用既有 alipayVersion()
     * 近似，等价性未证实）；随机串字符集（Q6：XR RandomUtil.getRandomString 字符集是运行时解密的
     * 混淆常量，静态抠不到，此处用既有 randomHex(n) 的 hex 字符集）。
     */
    private static JSONObject jingyouBaseData(String sdkAppId, String channel) throws Exception {
        long sec = System.currentTimeMillis() / 1000;
        String hostVersion = alipayVersion();
        // device_info：XR [150] dis L7790–L7830 逐字；其中 version 取宿主全局 hostVersionName（Q5）。
        // device_info 本身不在签名白名单内，内部键顺序不影响签名；此处仍按 XR 字段顺序拼串。
        String deviceInfo = "{\"screenWidth\":1080,\"screenHeight\":2400,\"windowWidth\":411,"
                + "\"windowHeight\":914,\"pixelRatio\":2.625,\"model\":\"Xiaomi 2210132C\",\"system\":\"16\","
                + "\"platform\":\"Android\",\"version\":" + JSONObject.quote(hostVersion)
                + ",\"language\":\"zh-Hans\",\"isIphoneXSeries\":false}";
        String query = "{\"channel\":" + JSONObject.quote(channel)
                + ",\"oriChInfo\":\"ch_appcenter__chsub_commonapp\"}";
        JSONObject body = new JSONObject();
        body.put("action_finish_channel", channel);
        body.put("ad_group", 0);
        body.put("aid", 0);
        body.put("app_id", sdkAppId);
        body.put("brand", "");
        body.put("channel_id", JY_CHANNEL_ID);
        body.put("client_ver", JY_CLIENT_VER);
        body.put("device_id", "");
        body.put("device_info", deviceInfo);
        body.put("device_uuid", sec + randomHex(22));
        body.put("from_share_ad_group", 0);
        body.put("from_share_aid", 0);
        body.put("from_share_id", "");
        body.put("from_share_image_id", 0);
        body.put("from_share_user", "");
        body.put("model", "Xiaomi 2210132C");
        body.put("open_id", "");
        body.put("os", "android");
        body.put("os_ver", "16");
        body.put("pf_openid", "");
        body.put("query", query);
        body.put("referrer", "{}");
        body.put("scene", "unknown");
        body.put("sdk_type", "minigame");
        body.put("sdk_ver", JY_SDK_VER);
        body.put("t", sec);
        body.put("trace_id", sec + randomHex(32));
        body.put("user_id", "");
        return body;
    }

    /**
     * XR [66] Ia（dis L2885–L2911）：白名单过滤（Ha.has）→ key 排序 → k=v 以 &amp; 连接 →
     * + appKey → MD5 小写。
     * 关键：XR 不跳过空值——init 体 device_id='' 时签成 device_id=。GameCenter 的 jySign
     * 会跳空值（L1546–L1548），此处绝不能复用它。
     * 数值按 JS 拼接形态转字符串（0 → "0"，t → 秒十进制）；sign 键本身不在白名单内，无影响。
     */
    private static String jingyouSignIa(Map<String, String> params, String appKey) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            boolean allowed = false;
            for (String allow : JY_SIGN_KEYS) {
                if (allow.equals(key)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) {
                continue;
            }
            String value = params.get(key);
            if (value == null) {
                value = "";
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=').append(value);
        }
        // md5()（L4104–L4116）返回小写 hex，对应 XR md5Encode(...).toLowerCase()。
        return md5(sb.toString() + appKey);
    }

    /**
     * XR [67] Ja（dis L2912–L2970）：复制体 → t 刷新为当前秒 → sign = Ia(体, 配置.appKey) → 返回带 sign 的体。
     * 入参 JSONObject 不会被修改（与 XR 的 copy_data_properties 对应）。
     */
    private static JSONObject jingyouSignJa(JSONObject body, String appKey) throws Exception {
        JSONObject signed = new JSONObject(body.toString());
        signed.put("t", System.currentTimeMillis() / 1000);
        signed.put("sign", jingyouSignIa(jingyouStringMap(signed), appKey));
        return signed;
    }

    /** JSONObject → String 值映射（数值按原值 toString，供签名用；NULL 按空串）。 */
    private static Map<String, String> jingyouStringMap(JSONObject body) {
        Map<String, String> map = new LinkedHashMap<>();
        Iterator<String> keys = body.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = body.opt(key);
            map.put(key, value == null || JSONObject.NULL.equals(value) ? "" : String.valueOf(value));
        }
        return map;
    }

    /**
     * XR 的 code===0 严格判定（[151]/[153]/[157] 均为 strict_eq 0）：code 必须是数字 0，
     * 字符串 "0" 不算。不要复用 isCodeZero()（它用 findString/optString，字符串 "0" 也认）。
     */
    private static boolean jingyouCodeZero(JSONObject resp) {
        if (resp == null) {
            return false;
        }
        Object code = resp.opt("code");
        return code instanceof Number && ((Number) code).intValue() == 0;
    }

    /** JSONObject 取值：NULL/缺失按空串；数字按原值转字符串（user_id 数字/字符串两态都认）。 */
    private static String jingyouOptString(JSONObject jo, String key) {
        if (jo == null) {
            return "";
        }
        Object v = jo.opt(key);
        if (v == null || JSONObject.NULL.equals(v)) {
            return "";
        }
        return String.valueOf(v);
    }

    /**
     * jingyou（悠悠）农场流登录：init → platform/login 两步（XR login.steps，[150]–[154]）。
     * 第 1 步 init：POST 表 loginUrl（即 init 地址，[150] 体 + [151] 取 data.device_id）；
     * 第 2 步 login：POST platform/login（[152] 体 = baseData 复制 + 服务端 device_id +
     * pf_session=授权码，[153] 严格判定）。
     * 会话：token/userId/openId + extra pf_openid、device_id、baseData（未签名 init 体 JSON，
     * [154] 的原样组装：{...[153] 结果, baseData, deviceId}）。
     * 失败返回 null（调用方 break，不再尝试）。channel 取 meta.channel：report() 已按调用方传入的
     * 任务 channel 覆盖它，未传时为 metaOf 的族默认 GAME_TASK_CHANNEL（见 jingyou-register.txt）。
     * 请求头：沿用调用方传入的 headers + content-type，与其它 loginXxx 一致；XR 的 Q 基础头
     * （alipayminimark/referer/UA/x-release-type）依赖 baseHeaders，此处不另拼（spec §4 Q1/Q3 关联）。
     */
    private static Session loginJingyou(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String sdkAppId = jingyouSdkAppId(appId);
        if (sdkAppId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#jingyou 未知游戏，无 sdkAppId 映射，appId=" + appId);
            return null;
        }
        String appKey = meta.appKey == null || meta.appKey.isEmpty() ? JY_APP_KEY_FALLBACK : meta.appKey;
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#jingyou 取不到授权码，跳过厂商上报");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        // --- 第 1 步 init（XR login.steps[0]，[150]/[151]）---
        JSONObject base = jingyouBaseData(sdkAppId, meta.channel);
        String baseJson = base.toString(); // 未签名体：XR [150] 存进上下文 baseData 的就是它
        String initUrl = tableUrl(appId, "login", 0, JY_BASE + JY_INIT_PATH);
        String initResp = post(initUrl, jingyouSignJa(base, appKey).toString(), jsonHeaders);
        String deviceId = "";
        try {
            JSONObject jo = new JSONObject(initResp);
            if (jingyouCodeZero(jo)) {
                JSONObject data = jo.optJSONObject("data");
                if (data != null) {
                    deviceId = jingyouOptString(data, "device_id");
                }
            }
        } catch (Throwable ignored) {
        }
        if (deviceId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#jingyou init 未取到 device_id", initResp);
            return null;
        }
        // --- 第 2 步 platform/login（XR login.steps[1]，[152]/[153]）---
        // 表 loginUrl 只有一段（init 地址），第 2 步用 step 1 槽位、无值时回退常量地址（见 jingyou-table.txt）。
        String loginUrl = tableUrl(appId, "login", 1, JY_BASE + JY_LOGIN_PATH);
        JSONObject loginBody = new JSONObject(baseJson);
        loginBody.put("device_id", deviceId);
        loginBody.put("pf_session", authCode);
        String loginResp = post(loginUrl, jingyouSignJa(loginBody, appKey).toString(), jsonHeaders);
        Session session = null;
        try {
            JSONObject jo = new JSONObject(loginResp);
            JSONObject data = jo.optJSONObject("data");
            JSONObject user = data == null ? null : data.optJSONObject("user");
            // XR [153]（dis L7941–L8012）：code===0 且 token、user.user_id、user.open_id、
            // user.pf_openid 四者全非空。user_id 为数字 0 时 JS 侧判 falsy，此处同样按缺失处理。
            String token = jingyouOptString(data, "token");
            String userId = jingyouOptString(user, "user_id");
            if ("0".equals(userId)) {
                userId = "";
            }
            String openId = jingyouOptString(user, "open_id");
            String pfOpenId = jingyouOptString(user, "pf_openid");
            if (jingyouCodeZero(jo) && !token.isEmpty() && !userId.isEmpty()
                    && !openId.isEmpty() && !pfOpenId.isEmpty()) {
                session = new Session();
                session.token = token;
                session.userId = userId;
                session.openId = openId;
                session.extra.put("pf_openid", pfOpenId);
                session.extra.put("device_id", deviceId);
                session.extra.put("baseData", baseJson);
            }
        } catch (Throwable ignored) {
        }
        if (session == null) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#jingyou platform/login 未通过 [153] 判定", loginResp);
            return null;
        }
        AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#jingyou 登录成功");
        return session;
    }

    /**
     * jingyou 上报（XR submit，[155]/[156]/[157]）：体 = 会话 baseData 复制 + 动作码/渠道/
     * device_id/open_id/pf_openid/user_id，经 Ja 签名；头 Authorization: Bearer &lt;token&gt;；
     * 成功判定 code===0。
     * 注意：体里不含 token（token 只走请求头）；user_id 按登录响应原值形态发（数字则数字，见下）。
     */
    private static boolean submitJingyou(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String baseJson = session.extra("baseData");
        String deviceId = session.extra("device_id");
        String pfOpenId = session.extra("pf_openid");
        if (baseJson.isEmpty() || deviceId.isEmpty() || session.token.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#jingyou 会话缺 baseData/device_id/token，跳过上报");
            return false;
        }
        String appKey = meta.appKey == null || meta.appKey.isEmpty() ? JY_APP_KEY_FALLBACK : meta.appKey;
        JSONObject body = new JSONObject(baseJson);
        body.put("action_code", action);
        body.put("action_finish_channel", meta.channel);
        body.put("device_id", deviceId);
        body.put("open_id", session.openId);
        body.put("pf_openid", pfOpenId);
        jingyouPutUserId(body, session.userId);
        Map<String, String> reportHeaders = new LinkedHashMap<>(headers);
        reportHeaders.put("content-type", "application/json; charset=utf-8");
        reportHeaders.put("Authorization", "Bearer " + session.token);
        String submitUrl = tableUrl(appId, "submit", 0, JY_BASE + JY_REPORT_PATH);
        String resp = post(submitUrl, jingyouSignJa(body, appKey).toString(), reportHeaders);
        boolean ok = false;
        try {
            ok = jingyouCodeZero(new JSONObject(resp));
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#jingyou action=" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * user_id 形态：XR [155] 原样透传登录响应值（服务端给什么类型就是什么类型）。
     * mod 会话里 userId 存的是字符串，此处能解析为整数时按数字发，否则按字符串发。
     */
    private static void jingyouPutUserId(JSONObject body, String userId) throws Exception {
        if (userId != null && userId.matches("-?\\d+")) {
            try {
                body.put("user_id", Long.parseLong(userId));
                return;
            } catch (Throwable ignored) {
            }
        }
        body.put("user_id", userId == null ? "" : userId);
    }

    // ---- 0.1933 GameTask 第 2 批：landintheair ----
// B-8 landintheair（疯狂爱消除 / 会员爱解压）适配器 —— MiniGameVendorReporter.java 新增方法
// XR 来源：GameTask.js_5fcf3bb7 快照，顶层函数 [418] _eval_ 注册表词条 'landintheair'
// （反汇编行 17987–18036；cpool 224→[232]、225→[233]、226→[234]、227→[235]，
// 以 ~/workspace/sesame-merge/map_fclosure.py 对照，cpool 下标 ≠ 打印号）。
// 服务游戏：疯狂爱消除（2060170000366791，动作 fkaxc_game_hecheng_every_10，count 10）、
// 会员爱解压（2060170000358569，动作 hyajy_game_pass_every_1，count 1）。
// 表行 MiniGameTaskTable.java L150–151，登录/上报 URL 与方法（GET/POST）已与 XR 一致，
// 无需改表。

/**
 * landintheair 登录（XR [232] buildData + [233] extractor）。
 * 登录：GET https://service.landintheair.com/game/api/openid/zfb（注册表反汇编行
 * 18012–18023，method 'GET'，无 buildHeader → Q 默认头，无 useRawBody → 走 S 解析
 * + extractor；GET 时体随查询串发送，见 $a [95] → R [7] → [6] 的 Http.get 分支）。
 * 登录体 [232]（反汇编行 9421–9434，入参 a=游戏词条）：
 * <pre>
 * {appId: a.appId, code: &lt;授权码&gt;}
 * </pre>
 * 两个字段都拼进查询串（照 loginHaligame/loginLumosfun 的 GET 范式，
 * request("GET", url + "?appId=…&code=…", null, headers)）。
 * 授权码取法：Debug.getAuthCode(a.appId) → mod 侧 AuthCodeHelper.getAuthCode(appId)。
 * 取标识 [233]（反汇编行 9435–9454）：响应 errCode 严格等于数字 0 时取
 * {@code data.openId}（data 为空时取不到 → undefined → 登录失败），否则 null。
 * 注意 errCode 是数字 0，字符串 "0" 在 XR 里不算（strict_eq）。
 */
private static Session loginLandintheair(Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    String loginUrl = tableUrl(appId, "login", 0,
            "https://service.landintheair.com/game/api/openid/zfb");
    String sep = loginUrl.contains("?") ? "&" : "?";
    String loginResp = request("GET", loginUrl + sep + "appId="
            + URLEncoder.encode(appId, "UTF-8") + "&code=" + URLEncoder.encode(authCode, "UTF-8"),
            null, headers);
    String openId = "";
    try {
        JSONObject jo = new JSONObject(loginResp);
        Object errCode = jo.opt("errCode");
        if (errCode instanceof Number && ((Number) errCode).intValue() == 0) {
            JSONObject data = jo.optJSONObject("data");
            if (data != null) {
                openId = data.optString("openId");
            }
        }
    } catch (Throwable ignored) {
    }
    if (openId.isEmpty()) {
        vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#landintheair 登录未取到 openId", loginResp);
        return null;
    }
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#landintheair 成功");
    Session session = new Session();
    session.openId = openId;
    return session;
}

/**
 * landintheair 上报（XR [234] buildData + [235] extractor；无 buildHeader）。
 * 上报：POST https://service.landintheair.com/game/api/alipay/gameaction
 * （注册表反汇编行 18024–18036，method 'POST'，无 buildHeader → Q 默认头
 * content-type: application/json; charset=utf-8，无 useRawBody → 走 S 解析 + extractor）。
 * 上报体 [234]（反汇编行 9455–9469，入参 a=词条、b=登录标识 openId、c=频道）：
 * <pre>
 * {actionCode: a.actionCode, actionChannel: c, appId: a.appId, openId: b}
 * </pre>
 * 注意频道键名是 actionChannel（不是 actionCode 族常见的 action_finish_channel，
 * 也不是 ultralisk 的 actionFinishChannel）。
 * 成功判定 [235]（反汇编行 9470–9484）：{@code (data?.code)==="10000"}——
 * code 在 data 内、是字符串 "10000"；data 为空时不成功。
 */
private static boolean submitLandintheair(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
    JSONObject body = new JSONObject();
    body.put("actionCode", action);
    body.put("actionChannel", meta.channel);
    body.put("appId", appId);
    body.put("openId", session.openId);
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String resp = post(tableUrl(appId, "submit", 0,
            "https://service.landintheair.com/game/api/alipay/gameaction"),
            body.toString(), jsonHeaders);
    boolean ok = false;
    try {
        JSONObject data = new JSONObject(resp).optJSONObject("data");
        ok = data != null && "10000".equals(data.optString("code"));
    } catch (Throwable ignored) {
    }
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：manyoukeji2024 ----
/**
 * 漫游科技 manyoukeji2024 —— 营救小鸡（appId 2021004138694188）厂商适配器。
 *
 * <p>代码片段：粘贴进 {@code MiniGameVendorReporter.java}（与其它 loginXxx/submitXxx 并列）。
 *
 * <p>XR 证据（GameTask.js_5fcf3bb7.dis.txt，打印号，均经 map_fclosure.py 核对，
 * 注册表 cpool 367–375 = 打印号 [370]–[378]）：
 * <ul>
 *   <li>签名器 createSign [370]（反汇编行 12430–12478）：参数按 key 排序拼
 *       {@code k=v&}（跳过 sign 本身），{@code MD5(串 + 'url=' + 接口路径 +
 *       '&key=wR98pbzVzdgF3p5AHMpZwaNU3WTuFVCn')}。注意 {@code url=} 接的是
 *       路径（如 {@code /auth/platformLogin}），不是完整 URL。</li>
 *   <li>请求头 buildHeader [371]（行 12479–12484）：
 *       {@code content-type: application/x-www-form-urlencoded}（登录两步与上报共用；
 *       上报再叠加 [376] 的 Bearer 头，段级与步骤级头合并、步骤级优先）。</li>
 *   <li>平台登录 buildData [372]（行 12485–12509）：
 *       {@code {thirdCode: 授权码, thirdPlatformType: 2, time: 当前毫秒}} + sign，
 *       POST_FORM {@code https://jump.manyoukeji2024.com/auth/platformLogin}。</li>
 *   <li>平台登录 extractor [373]（行 12510–12529）：{@code code==0} →
 *       {@code data.thirdAccount}（第三方账号名）；否则 null。
 *       注册表里本步 {@code extractKey: 'openId'} 只是通用执行器的槽位名，
 *       不是真的 openid，mod 里不进 {@code session.openId}，只放 extra 备查。</li>
 *   <li>账号登录 buildData [374]（行 12530–12554）：
 *       {@code {accountName: thirdAccount, password: '', thirdCode: '',
 *       thirdPlatformType: 2, time: 当前毫秒}} + sign，
 *       POST_FORM {@code https://s1jump.manyoukeji2024.com/auth/login}。</li>
 *   <li>账号登录 extractor [375]（行 12555–12577）：{@code code==0} 且 data 非空 →
 *       {@code {accessToken, accountId}}；否则 null。</li>
 *   <li>上报 buildHeader [376]（行 12578–12587）：
 *       {@code authorization: 'Bearer ' + accessToken}。</li>
 *   <li>上报 buildData [377]（行 12588–12612）：
 *       {@code {account_id: accountId, actionCode: 动作码,
 *       actionFinishChannel: 渠道, time: 当前毫秒}} + sign，
 *       POST_FORM {@code https://s1jump.manyoukeji2024.com/alipay-report/report}。</li>
 *   <li>上报 extractor [378]（行 12613–12620）：{@code code==0} → 成功。</li>
 * </ul>
 *
 * <p>表依赖：loginUrl 第 0 步（platformLogin）与 submitUrl 表内已有；
 * 账号登录 URL（s1jump…/auth/login）表内没有——表解析丢弃无 {@code =} 的分号段，
 * 故以 tableUrl fallback 形式写死，与 trueplay/qufang 的既有做法一致
 * （见 manyoukeji2024-table.txt）。loginMethod/submitMethod 表内已是 POST_FORM。
 */

    /** 漫游科技签名密钥：createSign [370] 行 90（写在签名函数体内的字符串常量）。 */
    private static final String MANYOUKEJI2024_SIGN_KEY = "wR98pbzVzdgF3p5AHMpZwaNU3WTuFVCn";

    /**
     * createSign [370]：漫游科技签名。
     * 参数按 key 排序（JS 默认排序 = UTF-16 码元序，Java {@code String.compareTo}
     * 同款），跳过 sign 本身，拼 {@code k=v&}（每项尾带 {@code &}），再
     * {@code MD5(串 + 'url=' + 接口路径 + '&key=' + 签名密钥）}。
     * {@code params} 里的值在签名时取原值（time 是毫秒数字的字符串形态，
     * JS {@code String(毫秒数)} 与 Java {@code String.valueOf(long)} 一致）；
     * 签名算完再把 sign 放进 map，表单编码由 {@link #postForm} 在传输时做。
     */
    private static String manyoukeji2024CreateSign(String path, Map<String, String> params)
            throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("sign".equals(key)) {
                continue;
            }
            sb.append(key).append('=').append(params.get(key)).append('&');
        }
        sb.append("url=").append(path).append("&key=").append(MANYOUKEJI2024_SIGN_KEY);
        return md5(sb.toString());
    }

    /**
     * 漫游科技登录：平台登录 [372]/[373] → 账号登录 [374]/[375]，两步均为 POST_FORM。
     * 授权码只在第一步用（第二步的 thirdCode 是空串，不是新取的码）。
     * 每步的 time 各取一次当前毫秒（XR 的 buildData 每次调用现取 Date.now()）。
     */
    private static Session loginManyoukeji2024(Meta meta, String appId, String action,
                                               Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        // 第一步：平台登录，换 thirdAccount（第三方账号名）
        Map<String, String> platformLogin = new LinkedHashMap<>();
        platformLogin.put("thirdCode", authCode);
        platformLogin.put("thirdPlatformType", "2");
        platformLogin.put("time", String.valueOf(System.currentTimeMillis()));
        platformLogin.put("sign", manyoukeji2024CreateSign("/auth/platformLogin", platformLogin));
        String platformResp = postForm(tableUrl(appId, "login", 0,
                        "https://jump.manyoukeji2024.com/auth/platformLogin"),
                platformLogin, headers);
        String thirdAccount = "";
        if (isCodeZero(platformResp)) {
            try {
                JSONObject data = new JSONObject(platformResp).optJSONObject("data");
                if (data != null) {
                    thirdAccount = data.optString("thirdAccount", "");
                }
            } catch (Throwable ignored) {
            }
        }
        if (thirdAccount.isEmpty()) {
            vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#manyoukeji2024 未取到 thirdAccount", platformResp);
            return null;
        }
        // 第二步：账号登录，换 accessToken + accountId
        Map<String, String> accountLogin = new LinkedHashMap<>();
        accountLogin.put("accountName", thirdAccount);
        accountLogin.put("password", "");
        accountLogin.put("thirdCode", "");
        accountLogin.put("thirdPlatformType", "2");
        accountLogin.put("time", String.valueOf(System.currentTimeMillis()));
        accountLogin.put("sign", manyoukeji2024CreateSign("/auth/login", accountLogin));
        String loginResp = postForm(tableUrl(appId, "login", 1,
                        "https://s1jump.manyoukeji2024.com/auth/login"),
                accountLogin, headers);
        String accessToken = "";
        String accountId = "";
        if (isCodeZero(loginResp)) {
            try {
                JSONObject data = new JSONObject(loginResp).optJSONObject("data");
                if (data != null) {
                    accessToken = data.optString("accessToken", "");
                    accountId = data.optString("accountId", "");
                }
            } catch (Throwable ignored) {
            }
        }
        if (accessToken.isEmpty() || accountId.isEmpty()) {
            vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#manyoukeji2024 未取到 accessToken/accountId", loginResp);
            return null;
        }
        Session session = new Session();
        session.accessToken = accessToken;
        session.accountId = accountId;
        session.extra.put("thirdAccount", thirdAccount);
        return session;
    }

    /**
     * 漫游科技上报 [376]/[377]/[378]：POST_FORM + Bearer 头。
     * 请求头 = 段级 buildHeader [371]（content-type 表单，postForm 自带）+
     * 步骤级 buildHeader [376]（authorization Bearer）；成功判据 code==0。
     */
    private static boolean submitManyoukeji2024(Session session, Meta meta, String appId, String action,
                                                Map<String, String> headers) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("account_id", session.accountId);
        body.put("actionCode", action);
        body.put("actionFinishChannel", meta.channel);
        body.put("time", String.valueOf(System.currentTimeMillis()));
        body.put("sign", manyoukeji2024CreateSign("/alipay-report/report", body));
        Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
        submitHeaders.put("Authorization", "Bearer " + session.accessToken);
        String resp = postForm(tableUrl(appId, "submit", 0,
                        "https://s1jump.manyoukeji2024.com/alipay-report/report"),
                body, submitHeaders);
        boolean ok = isCodeZero(resp);
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    // ---- 0.1933 GameTask 第 2 批：modyoo ----
/**
 * modyoo（动物叠高高）厂商适配器 —— 待合入 MiniGameVendorReporter.java 的方法片段。
 *
 * <p>XR 依据：GameTask.js 打印号 [291] 厂商级头 / [292] 登录体 / [293] 登录取标识 /
 * [294] 上报体 / [295] 上报头；注册表 dis L18691–L18735。函数号已用 map_fclosure.py
 * 对 .bin 核对：cpool 283→[291]、284→[292]、285→[293]、286→[294]、287→[295]。
 * 抠清报告：gametask-fix-clarity-2026-12-07.md §A3（B-16，已明确）。
 * 表行：MiniGameTaskTable.java L169（appId 2021005112624997，动作码
 * dwdgg_game_hecheng_every_1^1，双 URL 与 loginMethod=POST/submitMethod=POST 已与 XR 一致，
 * 无需改表）。
 *
 * <p>要点：
 * <ul>
 *   <li>[291] 是厂商级 buildHeader {kz-platform:'ALIPAY_MINI_GAME'}，登录/上报两步都叠加。</li>
 *   <li>登录 POST JSON [292]，取标识 [293]：code===0 时取 {openId: data.gameUser.openId,
 *       token: data.token}，否则 null。</li>
 *   <li>上报 POST JSON [294] {openId, actionCode, channel}，头 [295] {'kz-token': 会话.token}
 *       再叠加 [291] 的 kz-platform。</li>
 *   <li>成功判定 = useRawBody（XR $a [95]，dis L5001–L5021；submit 配置 dis L18733）：
 *       响应体非空字符串即成功，不解析 JSON、不看任何字段。照抄，不要自加字段校验。</li>
 * </ul>
 */

/**
 * modyoo（动物叠高高）：POST 登录换 {openId, token}。XR [291]–[293]。
 * 登录 POST https://ddl.topnod.modyoo.com/game/user/login。
 */
private static Session loginModyoo(Meta meta, String appId, String action,
                                   Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // XR [292]：{code:<授权码>, state: Math.random().toString(), type:'zfb',
    // platform:'Android', game:'k1042'}
    JSONObject login = new JSONObject();
    login.put("code", authCode);
    login.put("state", String.valueOf(Math.random()));
    login.put("type", "zfb");
    login.put("platform", "Android");
    login.put("game", "k1042");
    // XR [291] 厂商级头 {kz-platform:'ALIPAY_MINI_GAME'}，登录/上报两步都叠加
    Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
    loginHeaders.put("content-type", "application/json; charset=utf-8");
    loginHeaders.put("kz-platform", "ALIPAY_MINI_GAME");
    String loginResp = post(tableUrl(appId, "login", 0,
                    "https://ddl.topnod.modyoo.com/game/user/login"),
            login.toString(), loginHeaders);
    // XR [293]：code===0 时取 {openId: data.gameUser.openId, token: data.token}，否则 null
    if (!isCodeZero(loginResp)) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#modyoo 登录失败", loginResp);
        return null;
    }
    String openId = findString(loginResp, "openId");
    String token = findString(loginResp, "token");
    if (openId.isEmpty() || token.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#modyoo 未取到 openId/token", loginResp);
        return null;
    }
    Session session = new Session();
    session.openId = openId;
    session.token = token;
    return session;
}

/**
 * modyoo（动物叠高高）：POST 上报。XR [294]–[295] + useRawBody。
 * 上报 POST https://ddl.topnod.modyoo.com/game/user/report。
 */
private static boolean submitModyoo(Session session, Meta meta, String appId, String action,
                                    Map<String, String> headers) throws Exception {
    // XR [294]：{openId: 会话.openId, actionCode: 动作.actionCode, channel}
    JSONObject body = new JSONObject();
    body.put("openId", session.openId);
    body.put("actionCode", action);
    body.put("channel", meta.channel);
    // XR [295] 上报头 {'kz-token': 会话.token} + [291] 厂商级头 kz-platform
    Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
    submitHeaders.put("content-type", "application/json; charset=utf-8");
    submitHeaders.put("kz-platform", "ALIPAY_MINI_GAME");
    submitHeaders.put("kz-token", session.token);
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://ddl.topnod.modyoo.com/game/user/report"),
            body.toString(), submitHeaders);
    // 成功判定 = useRawBody（XR $a [95]）：响应体非空字符串即成功，不解析 JSON、不看任何字段
    boolean ok = resp != null && !resp.isEmpty();
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#modyoo action=" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：moxigame ----
/**
 * moxigame（小鸡料理王）适配器片段——贴入 MiniGameVendorReporter.java。
 *
 * <p>XR 依据：GameTask.js_5fcf3bb7，反汇编打印号（map_fclosure.py：cpool 251→[259]、
 * 252→[260]、253→[261]、254→[262]）。适配器定义见顶层函数 [418] _eval_
 * （disassembly 行 18333–18356）：apps=[小鸡料理王 appId 2021004157677654、version
 * 0.2.2608071935.8、clientVersion 'v1.3.44'、targetServer 'onlineB']，
 * login={url https://txy-xj.moxigame.cn/cookking-b/api/role/login, POST,
 * buildData [259], extractor [260]}，
 * submit={url https://txy-xj.moxigame.cn/cookking-b/api/alipay/redirect, POST,
 * buildData [261], extractor [262]}。无厂商级 buildHeader（只用 baseHeaders +
 * JSON content-type）。
 *
 * <p>登录 [259] 体：{authCode: 授权码, entranceTags: 频道（执行器第 3 入参 c）,
 * isMiniApp: false（字面量 push_1 再 lnot）, reqIdx: 自增序号,
 * targetServer: 'onlineB'（注册表 a.targetServer）, clientVersion: 'v1.3.44'
 * （注册表 a.clientVersion）}。取标识 [260]：响应 success 为真、且
 * data.code 严格等于数字 200，才取 {token: data.data.token,
 * gameId: data.data.gameId}（双层 data：外层 data.code，内层 data.token/gameId）。
 * 上报 [261] 体：{actionCode, finishChannel: 频道, reqIdx, token: 登录取回的 token,
 * gameId: 登录取回的 gameId, targetServer: 'onlineB', clientVersion: 'v1.3.44'}。
 * 成功判定 [262]：响应 data.code 严格等于数字 200（注意不是顶层 code）。
 *
 * <p>reqIdx：与 oneMoxigame、beautifulgarden 共用同一静态字段
 * {@code moxigameReqIdx}（XR [418] 模块级共享计数器 x，初值 1，post_inc；
 * 字段定义见 beautifulgarden-adapter.java，调用处写 {@code moxigameReqIdx++}，
 * 本文件不另定义计数器）。
 * 序号起点 1、步进 1 已证实（[418] 初始化 push_1，disassembly 行 15598）；
 * 目标服字段取值来源是 XR 注册表里该厂商的 targetServer 字段（'onlineB'），
 * 不是运行时算出来的（见 spec §1）。
 */
// XR moxigame：登录 [259]/[260]，上报 [261]/[262]。
// reqIdx 复用 beautifulgarden 已定义的静态字段 moxigameReqIdx（初值 1，post_inc），
// 与 oneMoxigame 共用同一字段；本文件不另定义计数器。
/** moxigame（小鸡料理王）：role/login 换 token + gameId → redirect 上报。 */
private static Session loginMoxigame(Meta meta, String appId, String action,
                                     Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // 登录体 XR [259]：isMiniApp 恒 false；targetServer/clientVersion 取注册表值。
    JSONObject login = new JSONObject();
    login.put("authCode", authCode);
    login.put("entranceTags", meta.channel);
    login.put("isMiniApp", false);
    login.put("reqIdx", moxigameReqIdx++);
    login.put("targetServer", "onlineB");
    login.put("clientVersion", "v1.3.44");
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String loginResp = post(tableUrl(appId, "login", 0,
                    "https://txy-xj.moxigame.cn/cookking-b/api/role/login"),
            login.toString(), jsonHeaders);
    // [260]：success 为真且 data.code 严格等于数字 200，才取 data.data.{token, gameId}。
    JSONObject loginJson = new JSONObject(loginResp);
    if (!loginJson.optBoolean("success", false)) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#moxigame 登录失败", loginResp);
        return null;
    }
    JSONObject data = loginJson.optJSONObject("data");
    if (data == null) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#moxigame 登录无 data", loginResp);
        return null;
    }
    Object dataCode = data.opt("code");
    if (!(dataCode instanceof Number) || ((Number) dataCode).intValue() != 200) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#moxigame 登录 data.code 非 200", loginResp);
        return null;
    }
    JSONObject inner = data.optJSONObject("data");
    String token = inner == null ? "" : inner.optString("token");
    String gameId = inner == null ? "" : inner.optString("gameId");
    if (token.isEmpty() || gameId.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#moxigame 未取到 token/gameId", loginResp);
        return null;
    }
    Session session = new Session();
    session.token = token;
    session.extra.put("gameId", gameId);
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#moxigame 成功，gameId=" + gameId);
    return session;
}

private static boolean submitMoxigame(Session session, Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
    // 上报体 XR [261]：token/gameId 取登录第二步返回；targetServer/clientVersion 同登录。
    JSONObject body = new JSONObject();
    body.put("actionCode", action);
    body.put("finishChannel", meta.channel);
    body.put("reqIdx", moxigameReqIdx++);
    body.put("token", session.token);
    body.put("gameId", session.extra("gameId"));
    body.put("targetServer", "onlineB");
    body.put("clientVersion", "v1.3.44");
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://txy-xj.moxigame.cn/cookking-b/api/alipay/redirect"),
            body.toString(), jsonHeaders);
    // 成功判定 XR [262]：响应 data.code 严格等于数字 200。
    JSONObject respJson = new JSONObject(resp);
    JSONObject respData = respJson.optJSONObject("data");
    Object code = respData == null ? null : respData.opt("code");
    boolean ok = code instanceof Number && ((Number) code).intValue() == 200;
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：moyangmoyang ----
/**
 * moyangmoyang（森林改造计划）厂商适配器 —— 待合入 MiniGameVendorReporter.java 的方法片段。
 *
 * <p>XR 依据：GameTask.js 打印号 [296] 登录执行 / [297] 上报体 / [298] 上报头；
 * 注册表 dis L18738–L18770。函数号已用 map_fclosure.py 对 .bin 核对：
 * cpool 288→[296]、289→[297]、290→[298]。
 * 抠清报告：gametask-fix-clarity-2026-12-07.md §A4（B-17，已明确）。
 * 表行：MiniGameTaskTable.java L170（appId 2021005113663065，动作码
 * slgzjh_game_hecheng_every_10^10，只有 submitUrl + submitMethod=POST，无 loginUrl——
 * 与 XR 的“login 段无 URL、只有 execute”一致，无需改表）。
 *
 * <p>要点：
 * <ul>
 *   <li>无服务端登录：[296] 函数体只有一行 return baseHook.userId。mod 等价取法现成：
 *       ApplicationHook.getUserId()（hook/ApplicationHook.java:2013），取不到回落
 *       UserIdMap.getCurrentUid()——与 submitYyxx L1722–1726、L2836–2840 同款写法。
 *       不要用游戏侧 openid 或授权码去填 open_id。</li>
 *   <li>会话本身就是支付宝用户 id 字符串（XR 分发 [97]：login.execute 存在即直接调用，
 *       返回值就是会话；db [110] 以其真值判断登录成功）。loginMoyangmoyang 取不到 uid
 *       时返回 null，对应 XR 的 falsy 会话 = 登录失败。</li>
 *   <li>上报 POST [297] {open_id: 会话, action_code: 动作.actionCode,
 *       action_finish_channel: channel}，头 [298] {content-type:
 *       application/x-www-form-urlencoded}。</li>
 *   <li>成功判定 = useRawBody（XR $a [95]，dis L5001–L5021；submit 配置 dis L18768）：
 *       响应体非空字符串即成功，不解析 JSON。</li>
 *   <li>体编码：XR 方法是 POST（非 POST_FORM）且无 buildRequestBody，[6] 发的是
 *       JSON.stringify(体)，content-type 却是 form-urlencoded——照抄即 post(JSON 体, 该头)。
 *       若服务端实为 PHP $_POST 形态（只认 k=v 表单），改一行 postForm 即可，见 spec §4。</li>
 * </ul>
 */

/**
 * moyangmoyang（森林改造计划）：无服务端登录，直接取支付宝用户 id 作会话。XR [296]。
 * （无登录 URL——表 L170 无 loginUrl 与 XR 一致，不要补。）
 */
private static Session loginMoyangmoyang(Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
    // XR [296]：return baseHook.userId。mod 等价取法：ApplicationHook.getUserId()，
    // 取不到回落 UserIdMap.getCurrentUid()（与 submitYyxx L1722–1726 同款）
    String userId = ApplicationHook.getUserId();
    if (userId == null || userId.isEmpty()) {
        userId = UserIdMap.getCurrentUid();
    }
    if (userId == null || userId.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#moyangmoyang 未取到支付宝用户 id，跳过厂商上报");
        return null;
    }
    Session session = new Session();
    session.userId = userId;
    session.openId = userId;
    return session;
}

/**
 * moyangmoyang（森林改造计划）：POST 上报。XR [297]–[298] + useRawBody。
 * 上报 POST https://slgz-ali.moyangmoyang.com/alipay/reportData.php。
 */
private static boolean submitMoyangmoyang(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
    // XR [297]：{open_id: 会话(支付宝用户 id), action_code: 动作.actionCode,
    // action_finish_channel: channel}
    JSONObject body = new JSONObject();
    body.put("open_id", session.userId);
    body.put("action_code", action);
    body.put("action_finish_channel", meta.channel);
    // XR [298]：{content-type: application/x-www-form-urlencoded}
    Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
    submitHeaders.put("content-type", "application/x-www-form-urlencoded");
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://slgz-ali.moyangmoyang.com/alipay/reportData.php"),
            body.toString(), submitHeaders);
    // 成功判定 = useRawBody（XR $a [95]）：响应体非空字符串即成功，不解析 JSON
    boolean ok = resp != null && !resp.isEmpty();
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#moyangmoyang action=" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：nhyhtaobao ----
/**
 * nhyhtaobao（女孩与海）厂商适配器 —— 待合入 MiniGameVendorReporter.java 的方法片段。
 *
 * <p>XR 依据：GameTask.js 打印号 [269] buildHeader / [270] buildData / [271] extractor /
 * [272] 上报体；注册表 dis L18440–L18480。函数号已用 map_fclosure.py 对 .bin 核对：
 * cpool 261→[269]、262→[270]、263→[271]、264→[272]。
 * 抠清报告：gametask-fix-clarity-2026-12-07.md §A1（B-13，已明确）。
 * 表行：MiniGameTaskTable.java L163（appId 2021004171692313，loginUrl/submitUrl 与
 * loginMethod=GET/submitMethod=GET 已与 XR 一致，动作码为空是忠实反映，无需改表）。
 *
 * <p>要点：
 * <ul>
 *   <li>动作码在 XR 里不存在——注册表 app 对象只有 {appId, appName, version, count:10}，
 *       无 actions 字段；count:10 是 app 级字段，不是动作次数。不要填、不要编。</li>
 *   <li>登录/上报均为 GET，参数拼查询串（XR Http.get 经 eq1.s 拼 query；mod 范式见
 *       loginMicrofun L3026：request("GET", url + sep + 编码后参数, null, headers)）。</li>
 *   <li>上报体只有 {alipay_user_id, action_finish_channel}，[272] 的动作对象入参 a
 *       完全未被使用；submitNhyhtaobao 的 action 入参按 XR 忽略。</li>
 *   <li>成功判定 = useRawBody（XR $a [95]，dis L5001–L5021）：响应体非空字符串即成功，
 *       不解析 JSON、不看任何字段。submit 配置无 extractor、无 buildHeader（dis L18477）。</li>
 * </ul>
 */

/**
 * nhyhtaobao（女孩与海）：GET 登录换 openid。XR [269]–[271]。
 * 登录 GET https://nhyhalipay-login.gameserver.iplay11g.com:8001/login。
 */
private static Session loginNhyhtaobao(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // XR [270]：{uid:'小游戏无需输入', ch:'9', group:'alipay', token:<授权码>}，GET 走查询串
    String loginUrl = tableUrl(appId, "login", 0,
            "https://nhyhalipay-login.gameserver.iplay11g.com:8001/login");
    String sep = loginUrl.contains("?") ? "&" : "?";
    String query = "uid=" + URLEncoder.encode("小游戏无需输入", "UTF-8")
            + "&ch=9"
            + "&group=alipay"
            + "&token=" + URLEncoder.encode(authCode, "UTF-8");
    // XR [269]：请求头只有 content-type: application/x-www-form-urlencoded（GET 无请求体，仅带头）
    Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
    loginHeaders.put("content-type", "application/x-www-form-urlencoded");
    String loginResp = request("GET", loginUrl + sep + query, null, loginHeaders);
    // XR [271]：ret===0 时取 data.openid，否则 null（mod 用 findString 的 "0" 口径，
    // 与 isCodeZero 同款宽松判定：数字 0 与字符串 "0" 都认，见 spec §4）
    if (!"0".equals(findString(loginResp, "ret"))) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#nhyhtaobao 登录失败", loginResp);
        return null;
    }
    String openId = findString(loginResp, "openid", "open_id");
    if (openId.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#nhyhtaobao 未取到 openid", loginResp);
        return null;
    }
    Session session = new Session();
    session.openId = openId;
    return session;
}

/**
 * nhyhtaobao（女孩与海）：GET 上报。XR [272] + useRawBody。
 * 上报 GET https://nhyhtaobao-gm.gameserver.iplay11g.com/gmsys/alipay/gameactionsubmit.php。
 */
private static boolean submitNhyhtaobao(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
    // XR [272]：体只有 {alipay_user_id: 会话 openid, action_finish_channel: channel}；
    // 动作对象入参 a 完全未被使用——上报体里没有任何动作字段。action 入参按 XR 忽略，
    // 但 report() 入口仍要求 action 非空（表无动作码时 pickAction 取不到码会直接跳过），
    // 见 spec-nhyhtaobao.md §4 R2。
    String submitUrl = tableUrl(appId, "submit", 0,
            "https://nhyhtaobao-gm.gameserver.iplay11g.com/gmsys/alipay/gameactionsubmit.php");
    String sep = submitUrl.contains("?") ? "&" : "?";
    String query = "alipay_user_id=" + URLEncoder.encode(session.openId, "UTF-8")
            + "&action_finish_channel=" + URLEncoder.encode(meta.channel, "UTF-8");
    // submit 配置无 buildHeader：只用 baseHeaders，不叠加 content-type
    String resp = request("GET", submitUrl + sep + query, null, headers);
    // 成功判定 = useRawBody（XR $a [95]）：响应体非空字符串即成功，不解析 JSON
    boolean ok = resp != null && !resp.isEmpty();
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#nhyhtaobao action=" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：onemoxigame ----
/**
 * oneMoxigame（会员小庭院）适配器片段——贴入 MiniGameVendorReporter.java。
 *
 * <p>XR 依据：GameTask.js_5fcf3bb7，反汇编打印号（map_fclosure.py：cpool 232→[240]、
 * 233→[241]、234→[242]、235→[243]、236→[244]、237→[245]）。适配器定义见顶层函数
 * [418] _eval_（disassembly 行 18069–18159）：apps=[会员小庭院 appId
 * 2021004143669557、version 0.2.2607301647.41、clientVersion v2.41.0]，
 * login.steps=[{url https://pay.moxigame.cn/auth/login, POST, buildData [240],
 * extractor [241], extractKey 'openId'},
 * {url https://one-zfb-hy.moxigame.cn/hy-banhao-gameproxy/api/role/login, POST,
 * buildData [242], extractor [243]}]，
 * submit={url https://one-zfb-hy.moxigame.cn/xmty-hy-banhao-a/api/api/redirectAlipay,
 * POST, buildData [244], extractor [245]}。无厂商级 buildHeader（登录/上报只用
 * baseHeaders + JSON content-type）。
 *
 * <p>两步登录（通用多步执行器 [97] + 单步执行器 [95] 的语义）：
 * 第一步 [240] 体 {code: 授权码, appid: appId}（注意 appid 全小写）；[241] 要求响应
 * code 严格等于数字 0 才取 data（整个 data 对象，不是 data.openId 字符串），执行器
 * 按 extractKey='openId' 把它存进上下文 k.openId。第二步 [242] 体
 * {authCode, channel, middleLoginData=k.openId（即第一步的整个 data 对象）,
 * reqIdx, targetServer='onlineA'（写死）, clientVersion='v2.41.0'（注册表）,
 * gameId=baseHook.userId（支付宝账号 id，不是游戏内 id）}；[243] 要求 code 严格等于
 * 数字 200 且 data 非空，取 {gameId: data.gameId, token: data.token}（这里的 gameId
 * 是服务端角色 id，与第二步请求体里的 gameId 含义不同，不要混淆）。上报 [244] 体
 * {actionCode, finishChannel, reqIdx, targetServer='onlineA',
 * clientVersion='v2.41.0', gameId=登录第二步返回的 gameId, token}；[245] 成功判定
 * 为响应 code 严格等于数字 200。
 *
 * <p>reqIdx：XR 模块级共享计数器 x（[418] 初始化 push_1，disassembly 行 15598，
 * 即 x 初值 1；各 builder 用 post_inc 先取值再加一），beautifulgarden /
 * oneMoxigame / moxigame 三家共用同一计数器。mod 侧直接复用 beautifulgarden
 * 适配器已定义的静态字段 {@code moxigameReqIdx}（初值 1，定义见
 * beautifulgarden-adapter.java，调用处写 {@code moxigameReqIdx++}，与 XR 的
 * post_inc 语义一致：首次取值为 1）；本适配器不另定义计数器。
 * 注意：三家在 mod 侧共用同一字段（以 beautifulgarden 的定义为准）；与 XR 的
 * 绝对值是否对得上，取决于 XR 进程内该计数器此前的消耗——服务端是否校验 reqIdx
 * 的绝对值/连续性未证实（见 spec §4）。
 */
// XR oneMoxigame：登录 [240]/[241]/[242]/[243]，上报 [244]/[245]。
// reqIdx 复用 beautifulgarden 已定义的静态字段 moxigameReqIdx（初值 1，post_inc），
// 本文件不另定义计数器。

/** oneMoxigame（会员小庭院）：两步登录换 token + 角色 gameId。 */
private static Session loginOneMoxigame(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    // 第一步 XR [240]：{code: 授权码, appid: appId}，POST auth/login。
    JSONObject step1 = new JSONObject();
    step1.put("code", authCode);
    step1.put("appid", appId);
    String step1Resp = post(tableUrl(appId, "login", 0,
                    "https://pay.moxigame.cn/auth/login"),
            step1.toString(), jsonHeaders);
    // [241]：响应 code 严格等于数字 0 才取 data（整个 data 对象）。
    JSONObject step1Json = new JSONObject(step1Resp);
    Object step1Code = step1Json.opt("code");
    if (!(step1Code instanceof Number) || ((Number) step1Code).intValue() != 0) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#oneMoxigame 第一步登录失败", step1Resp);
        return null;
    }
    Object middleLoginData = step1Json.opt("data");
    if (middleLoginData == null || JSONObject.NULL.equals(middleLoginData)) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#oneMoxigame 第一步登录无 data", step1Resp);
        return null;
    }
    // 第二步 XR [242]：gameId 取支付宝账号 id（baseHook.userId）。
    String alipayUserId = ApplicationHook.getUserId();
    if (alipayUserId == null || alipayUserId.isEmpty()) {
        alipayUserId = UserIdMap.getCurrentUid();
    }
    if (alipayUserId == null || alipayUserId.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#oneMoxigame 未取到支付宝 UID，跳过");
        return null;
    }
    JSONObject step2 = new JSONObject();
    step2.put("authCode", authCode);
    step2.put("channel", meta.channel);
    step2.put("middleLoginData", middleLoginData);
    step2.put("reqIdx", moxigameReqIdx++);
    step2.put("targetServer", "onlineA");
    step2.put("clientVersion", "v2.41.0");
    step2.put("gameId", alipayUserId);
    // 第二步 URL 不在表里：表 extras 按 ";" 切分，loginUrl 写不成 "url1;url2"
    //（见 MiniGameTaskTable.parseRow），故按 trueplay 第二步 URL 的先例写死在代码里。
    String step2Resp = post("https://one-zfb-hy.moxigame.cn/hy-banhao-gameproxy/api/role/login",
            step2.toString(), jsonHeaders);
    // [243]：响应 code 严格等于数字 200 且 data 非空，取 {gameId, token}。
    JSONObject step2Json = new JSONObject(step2Resp);
    Object step2Code = step2Json.opt("code");
    JSONObject step2Data = step2Json.optJSONObject("data");
    if (!(step2Code instanceof Number) || ((Number) step2Code).intValue() != 200
            || step2Data == null) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#oneMoxigame 第二步登录失败", step2Resp);
        return null;
    }
    String gameId = step2Data.optString("gameId");
    String token = step2Data.optString("token");
    if (gameId.isEmpty() || token.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#oneMoxigame 第二步登录未取到 gameId/token",
                step2Resp);
        return null;
    }
    Session session = new Session();
    session.token = token;
    session.extra.put("gameId", gameId);
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#oneMoxigame 成功，gameId=" + gameId);
    return session;
}

private static boolean submitOneMoxigame(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
    // 上报体 XR [244]：{actionCode, finishChannel, reqIdx, targetServer, clientVersion,
    // gameId（登录第二步返回的服务端角色 id）, token}。
    JSONObject body = new JSONObject();
    body.put("actionCode", action);
    body.put("finishChannel", meta.channel);
    body.put("reqIdx", moxigameReqIdx++);
    body.put("targetServer", "onlineA");
    body.put("clientVersion", "v2.41.0");
    body.put("gameId", session.extra("gameId"));
    body.put("token", session.token);
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://one-zfb-hy.moxigame.cn/xmty-hy-banhao-a/api/api/redirectAlipay"),
            body.toString(), jsonHeaders);
    // 成功判定 XR [245]：响应 code 严格等于数字 200。
    JSONObject respJson = new JSONObject(resp);
    Object code = respJson.opt("code");
    boolean ok = code instanceof Number && ((Number) code).intValue() == 200;
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：server8haligame ----
/**
 * server8haligame（果园消螺丝）厂商适配器 —— 待合入 MiniGameVendorReporter.java 的方法片段。
 *
 * <p>XR 依据：GameTask.js 打印号 [287] 登录体 / [288] 登录取标识 / [289] 上报体 /
 * [290] 上报成功判定；注册表 dis L18640–L18700。函数号已用 map_fclosure.py
 * 对 .bin 核对：cpool 279→[287]、280→[288]、281→[289]、282→[290]。
 * 审计：gametask-full-parity-2026-12-06.md B-15 行（函数 287–290）；移植表
 * gametask-porting-items-2026-12-07.md B-15 行（缺口属实，修法已明）。
 * 表行：MiniGameTaskTable.java L168（appId 2021006118661999，动作码
 * gyxls_game_xiaochu_every_5^5，双 URL 与 loginMethod=POST/submitMethod=POST 已与 XR
 * 一致；gameName=gyxls 需补表，见 server8haligame-table.txt）。
 *
 * <p>要点：
 * <ul>
 *   <li>与同族 haligame（打个螺丝，[282]–[286]）是两个独立适配器：登录方法不同
 *       （server8 是 POST JSON，haligame 是 GET 查询串）、登录体不同、取标识路径不同、
 *       上报端口不同。不要复用 loginHaligame / submitHaligame。</li>
 *   <li>登录 POST JSON [287] {code: 授权码, game_name: 'gyxls'}，game_name 取 XR
 *       注册表 app 词条的 gameName 字段（dis L18660），不是游戏中文名。</li>
 *   <li>取标识 [288]：读登录响应 JSON 的嵌套字段
 *       {@code alipay_system_oauth_token_response.open_id}——即 server8 的
 *       zfb_getopenid 端点在服务端换码后，把支付宝换码响应原样包在该字段里返回；
 *       该字段缺失/为 null 时返回 null。注意 [288] 没有 code 门控：不校验任何
 *       code，只看嵌套字段在不在。</li>
 *   <li>上报 POST JSON [289] {open_id, event_id: 动作码, event_finish_channel: 频道,
 *       game_name}，URL 端口 39101 与登录端口 39100 不同（表 submitUrl 已是 39101）。</li>
 *   <li>成功判定 [290]：响应 code 严格等于字符串 '10000'。</li>
 *   <li>登录/上报均无厂商级 buildHeader（注册表 login/submit 对象只有 url/method/
 *       buildData/extractor，dis L18665–L18699）；mod 按文件惯例用 baseHeaders +
 *       显式 application/json 头。</li>
 * </ul>
 */

/**
 * server8haligame（果园消螺丝）：POST 登录换 open_id。XR [287]–[288]。
 * 登录 POST https://server8.haligame.com:39100/zfb_getopenid。
 */
private static Session loginServer8haligame(Meta meta, String appId, String action,
                                            Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // XR 注册表 app 词条 gameName='gyxls'（dis L18660）；表 param gameName 缺失时不猜、不发
    String gameName = MiniGameTaskTable.param(appId, "gameName");
    if (gameName.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#server8haligame 缺 gameName（表 param），跳过厂商上报");
        return null;
    }
    // XR [287]：{code:<授权码>, game_name:<游戏名>}
    JSONObject login = new JSONObject();
    login.put("code", authCode);
    login.put("game_name", gameName);
    Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
    loginHeaders.put("content-type", "application/json; charset=utf-8");
    String loginResp = post(tableUrl(appId, "login", 0,
                    "https://server8.haligame.com:39100/zfb_getopenid"),
            login.toString(), loginHeaders);
    // XR [288]：取 alipay_system_oauth_token_response.open_id，缺失/为 null 时返回 null；
    // 不校验 code（[288] 无 code 门控）。不用 findString：它会递归全树找 open_id，
    // 而 XR 只认这一条嵌套路径，响应里若别处另有 open_id 必须不取。
    String openId = "";
    try {
        JSONObject respJson = new JSONObject(loginResp);
        JSONObject tokenResp = respJson.optJSONObject("alipay_system_oauth_token_response");
        if (tokenResp != null) {
            openId = tokenResp.optString("open_id");
        }
    } catch (Throwable ignored) {
        // 非 JSON 响应：openId 留空，走下方失败分支
    }
    if (openId.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#server8haligame 未取到 open_id", loginResp);
        return null;
    }
    Session session = new Session();
    session.openId = openId;
    return session;
}

/**
 * server8haligame（果园消螺丝）：POST 上报。XR [289]–[290]。
 * 上报 POST https://server8.haligame.com:39101/zfb/sendevent（端口 39101，与登录 39100 不同）。
 */
private static boolean submitServer8haligame(Session session, Meta meta, String appId, String action,
                                             Map<String, String> headers) throws Exception {
    String gameName = MiniGameTaskTable.param(appId, "gameName");
    if (gameName.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#server8haligame 缺 gameName（表 param），跳过厂商上报");
        return false;
    }
    // XR [289]：{open_id: 会话.openId, event_id: 动作.actionCode,
    // event_finish_channel: 频道, game_name: 游戏名}（字段顺序照 XR）
    JSONObject body = new JSONObject();
    body.put("open_id", session.openId);
    body.put("event_id", action);
    body.put("event_finish_channel", meta.channel);
    body.put("game_name", gameName);
    Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
    submitHeaders.put("content-type", "application/json; charset=utf-8");
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://server8.haligame.com:39101/zfb/sendevent"),
            body.toString(), submitHeaders);
    // XR [290]：响应 code 严格等于字符串 '10000'
    boolean ok = false;
    try {
        ok = "10000".equals(new JSONObject(resp).optString("code"));
    } catch (Throwable ignored) {
        // 非 JSON 响应：ok 留 false
    }
    if (!ok) {
        vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：tgpax ----
// B-7 tgpax（农场水滴排序）适配器 —— MiniGameVendorReporter.java 新增方法
// XR 来源：GameTask.js_5fcf3bb7 快照，顶层函数 [418] _eval_ 注册表词条 'tgpax'
// （反汇编行 17945–17986；cpool 219→[227]、220→[228]、221→[229]、222→[230]、223→[231]，
// 以 ~/workspace/sesame-merge/map_fclosure.py 对照，cpool 下标 ≠ 打印号）。
// 服务游戏：农场水滴排序（2021004167642405）。表行 MiniGameTaskTable.java L149，
// 登录/上报 URL 与方法（POST/POST）已与 XR 一致，无需改表。

/**
 * tgpax 登录（XR [227] buildData + [228] extractor）。
 * 登录：POST https://zfbvip.tgpax.cn/game/v3/token_api/token/alipay（注册表反汇编行
 * 17959–17970，method 'POST'，无 buildHeader → Q 默认头 content-type:
 * application/json; charset=utf-8，无 useRawBody → 走 S 解析 + extractor）。
 * 登录体 [227]（反汇编行 9366–9382，入参 a=游戏词条）：
 * <pre>
 * {appid: a.appId, code: &lt;授权码&gt;, version: a.version}
 * </pre>
 * 注意键是小写 appid（不是 appId）；version 取词条 version（mod 侧 meta.version，
 * 即表里的 0.2.2507111655.8，与 XR 注册表一致）。
 * 授权码取法：Debug.getAuthCode(a.appId) → mod 侧 AuthCodeHelper.getAuthCode(appId)。
 * 取标识 [228]（反汇编行 9383–9395）：响应 status 严格等于字符串 "ok" 时取根级
 * {@code token}，否则 null（登录失败）。
 */
private static Session loginTgpax(Meta meta, String appId, String action,
                                  Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    JSONObject login = new JSONObject();
    login.put("appid", appId);
    login.put("code", authCode);
    login.put("version", meta.version);
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String loginResp = post(tableUrl(appId, "login", 0,
            "https://zfbvip.tgpax.cn/game/v3/token_api/token/alipay"), login.toString(), jsonHeaders);
    String token = "";
    try {
        JSONObject jo = new JSONObject(loginResp);
        if ("ok".equals(jo.optString("status"))) {
            token = jo.optString("token");
        }
    } catch (Throwable ignored) {
    }
    if (token.isEmpty()) {
        vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#tgpax 登录未取到 token", loginResp);
        return null;
    }
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#tgpax 成功");
    Session session = new Session();
    session.token = token;
    return session;
}

/**
 * tgpax 上报（XR [229] buildData + [230] buildHeader + [231] extractor）。
 * 上报：POST https://zfbvip.tgpax.cn/game/v3/alipay_api/increment_game_action
 * （注册表反汇编行 17971–17986，method 'POST'，无 useRawBody → 走 S 解析 + extractor）。
 * 上报体 [229]（反汇编行 9396–9405，入参 a=词条、b=登录标识（本厂商未用）、c=频道）：
 * <pre>
 * {action_code: a.actionCode, action_finish_channel: c}
 * </pre>
 * 注意：登录标识 token 不进体，只进请求头；体里只有两个字段。
 * 上报头 [230]（反汇编行 9406–9412，入参 b=登录标识 token）：
 * {@code {Authorization: b}}——键首字母大写、token 原值，不加 Bearer 前缀；
 * 其余头沿用 Q 默认（content-type: application/json; charset=utf-8 等，
 * 由 baseHeaders 提供）。厂商日志只记请求头键名，值不进日志（见 recordVendorExchange）。
 * 成功判定 [231]（反汇编行 9413–9420）：响应 status 严格等于字符串 "ok"。
 */
private static boolean submitTgpax(Session session, Meta meta, String appId, String action,
                                   Map<String, String> headers) throws Exception {
    JSONObject body = new JSONObject();
    body.put("action_code", action);
    body.put("action_finish_channel", meta.channel);
    Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
    submitHeaders.put("content-type", "application/json; charset=utf-8");
    submitHeaders.put("Authorization", session.token);
    String resp = post(tableUrl(appId, "submit", 0,
            "https://zfbvip.tgpax.cn/game/v3/alipay_api/increment_game_action"),
            body.toString(), submitHeaders);
    boolean ok = false;
    try {
        ok = "ok".equals(new JSONObject(resp).optString("status"));
    } catch (Throwable ignored) {
    }
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：ultralisk ----
// B-6 ultralisk（超立斯克）适配器 —— MiniGameVendorReporter.java 新增方法
// XR 来源：GameTask.js_5fcf3bb7 快照，顶层函数 [418] _eval_ 注册表词条 'ultralisk'
// （反汇编行 17441–17513；cpool 191→[203]、192→[204]、193→[205]、194→[206]、195→[207]，
// 以 ~/workspace/sesame-merge/map_fclosure.py 对照，cpool 下标 ≠ 打印号）。
// 服务游戏：茶叶蛋大解密（2021005107607717，gameId 1314）、茶叶蛋大冒险
// （2021003193629997，gameId 1200）、废物幸存者（2021005130646326，gameId 1631）。
// 表行 MiniGameTaskTable.java L128–130。
// 前置表改动：三行须补 gameId 参数（见 ultralisk-table.txt），否则 login/submit
// 取不到 gameId 而直接跳过。
// 入口分裂：茶叶蛋大冒险的游戏中心入口已有实现（GameCenterMiniGameReporter.reportUltra，
// L1628–1670），本次只补农场流（MiniGameVendorReporter 侧）；三款农场流此前全缺。

/**
 * ultralisk 登录（XR [203] buildData + [204] extractor）。
 * 登录：POST https://common.ultralisk.cn/sdkserver/userlogin（注册表反汇编行
 * 17486–17497，method 'POST'，无 buildHeader → Q 默认头 content-type:
 * application/json; charset=utf-8，无 useRawBody → 走 S 解析 + extractor）。
 * 登录体 [203]（反汇编行 8983–8998，入参 a=游戏词条）：
 * <pre>
 * {token: &lt;授权码&gt;, channel: "h5alipay", gameId: a.gameId}
 * </pre>
 * gameId 是数字（注册表 push_i16：大解密 1314、大冒险 1200、幸存者 1631；
 * 反汇编行 17454、17467、17480），体里必须发 JSON number，不能发字符串。
 * 授权码取法：Debug.getAuthCode(a.appId) → mod 侧 AuthCodeHelper.getAuthCode(appId)。
 * 取标识 [204]（反汇编行 8999–9011）：响应 code 严格等于数字 1 时取根级
 * {@code openId}，否则 null（登录失败）。注意是根级 openId，不是 data.openId。
 */
private static Session loginUltralisk(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    int gameId = 0;
    try {
        gameId = Integer.parseInt(MiniGameTaskTable.param(appId, "gameId"));
    } catch (Throwable ignored) {
    }
    if (gameId <= 0) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#ultralisk 缺 gameId（表 param），跳过");
        return null;
    }
    JSONObject login = new JSONObject();
    login.put("token", authCode);
    login.put("channel", "h5alipay");
    login.put("gameId", gameId);
    Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    String loginResp = post(tableUrl(appId, "login", 0,
            "https://common.ultralisk.cn/sdkserver/userlogin"), login.toString(), jsonHeaders);
    String openId = "";
    try {
        JSONObject jo = new JSONObject(loginResp);
        Object code = jo.opt("code");
        if (code instanceof Number && ((Number) code).intValue() == 1) {
            openId = jo.optString("openId");
        }
    } catch (Throwable ignored) {
    }
    if (openId.isEmpty()) {
        vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#ultralisk 登录未取到 openId", loginResp);
        return null;
    }
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#ultralisk 成功");
    Session session = new Session();
    session.openId = openId;
    return session;
}

/**
 * ultralisk 上报（XR [205] buildData + [206] buildHeader + [207] extractor）。
 * 上报：POST https://common.ultralisk.cn/sdkserver/h5alipayuploadgamebehaviour
 * （注册表反汇编行 17498–17513，method 'POST'，无 useRawBody → 走 S 解析 + extractor）。
 * 上报体 [205]（反汇编行 9012–9026，入参 a=词条、b=登录标识 openId、c=频道）：
 * <pre>
 * {gameId: a.gameId, openId: b, actionCode: a.actionCode, actionFinishChannel: c}
 * </pre>
 * 上报头 [206]（反汇编行 9027–9032，入参 0 个）：
 * {@code {content-type: "application/x-www-form-urlencoded"}}。
 * 注意：方法仍是 POST、体仍是 JSON 文本（XR $a [95] → R [7] → [6]：k =
 * JSON.stringify(c)，头由 Q 默认 JSON 被 buildHeader 覆盖为表单；
 * 见 gametask-fix-clarity-2026-12-07.md L108 的 R/Q 链路说明）。
 * mod 侧与 submitHaligame 的“JSON 体 + 表单头”写法一致（post + formHeaders），
 * 不要改成 postForm（那会把体按表单序列化，字节形态与 XR 不同）。
 * 与游戏中心侧的区别：GameCenterMiniGameReporter.reportUltra（L1641–1645、
 * L1662–1670）上报用 Content-Type: application/json，与 XR [206] 的表单头不符；
 * 农场流照 XR [206] 发表单头。
 * 成功判定 [207]（反汇编行 9033–9040）：响应 code 严格等于数字 1。
 */
private static boolean submitUltralisk(Session session, Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
    int gameId = 0;
    try {
        gameId = Integer.parseInt(MiniGameTaskTable.param(appId, "gameId"));
    } catch (Throwable ignored) {
    }
    if (gameId <= 0) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#ultralisk 缺 gameId（表 param），跳过");
        return false;
    }
    JSONObject body = new JSONObject();
    body.put("gameId", gameId);
    body.put("openId", session.openId);
    body.put("actionCode", action);
    body.put("actionFinishChannel", meta.channel);
    Map<String, String> formHeaders = new LinkedHashMap<>(headers);
    formHeaders.put("content-type", "application/x-www-form-urlencoded");
    String resp = post(tableUrl(appId, "submit", 0,
            "https://common.ultralisk.cn/sdkserver/h5alipayuploadgamebehaviour"),
            body.toString(), formHeaders);
    boolean ok = isCodeOne(resp);
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

/**
 * 响应 code 是否严格等于数字 1（XR [207] 打印号：code===1，字符串 "1" 不算；
 * 与 isCodeZero/isCode200 同款位置，放在 isCode200 之后）。
 * 注意：findString 会把字符串 "1" 也读成 "1"，故此处不用 findString，
 * 直接用 JSONObject.opt("code") 做 instanceof Number 判断。
 */
private static boolean isCodeOne(String resp) {
    if (resp == null || resp.isEmpty()) {
        return false;
    }
    try {
        Object code = new JSONObject(resp).opt("code");
        return code instanceof Number && ((Number) code).intValue() == 1;
    } catch (Throwable ignored) {
        return false;
    }
}

    // ---- 0.1933 GameTask 第 2 批：yigomob ----
/**
 * yigomob（消消小能手）厂商适配器 —— 待合入 MiniGameVendorReporter.java 的方法片段。
 *
 * <p>XR 依据：GameTask.js 打印号 [299] 厂商级头 / [300] 登录体 / [301] 登录取标识 /
 * [302] 上报体 / [303] 上报成功判定；注册表 dis L18765–L18820。函数号已用
 * map_fclosure.py 对 .bin 核对：cpool 291→[299]、292→[300]、293→[301]、294→[302]、
 * 295→[303]。
 * 审计：gametask-full-parity-2026-12-06.md B-18 行（函数 299–303）；移植表
 * gametask-porting-items-2026-12-07.md B-18 行（缺口属实，修法已明）。
 * 表行：MiniGameTaskTable.java L171（appId 2021005100698187，动作码
 * xxxns_game_pass_every_1^1，双 URL 与 loginMethod=POST_FORM/submitMethod=POST_FORM
 * 已与 XR 一致；appKey 需补表，见 yigomob-table.txt）。
 *
 * <p>要点：
 * <ul>
 *   <li>登录、上报均为 POST_FORM（表单编码），不是 JSON。登录 [300] / 上报 [302]
 *       的体都按表单序列化发；mod 用现成 postForm()（L4056），它逐字段 urlencode
 *       并置 content-type 为 application/x-www-form-urlencoded，与 XR [299]
 *       的厂商级头等价。</li>
 *   <li>登录体 [300] {appid, code: 授权码, appkey}，三字段顺序照 XR；appkey 取 XR
 *       注册表 app 词条（dis L18783，'40059bd68d2311f0ba46525400c7192f'），mod 经
 *       meta.appKey 取（表 param appKey，需补表）。</li>
 *   <li>取标识 [301]：响应 code 严格等于数字 200 时取 data.open_id，否则 null。</li>
 *   <li>上报体 [302]：18 个字段全是写死常量或取自登录/调用方，逐项见方法内注释；
 *       其中 event_id 是固定值 'incrementgameaction'（不是动作码），动作码只进
 *       event_param 里手拼的 JSON 串；event_param 必须按 XR 的字符串拼接原样构造
 *       （{"appid":"…","action_code":"…","action_finish_channel":"…"}），不要换
 *       JSONObject 拼（键顺序与转义须与 XR 一致）。</li>
 *   <li>成功判定 [303]：响应 code 严格等于数字 200。</li>
 *   <li>登录/上报对象均无 useRawBody 字段（注册表 dis L18791–L18814 只有 url/method/
 *       buildData/extractor），即默认表单序列化；不要发 JSON 文本配表单头
 *       （haligame P-2/U-27 的教训）。</li>
 * </ul>
 */

/**
 * yigomob（消消小能手）：POST_FORM 登录换 open_id。XR [299]–[301]。
 * 登录 POST_FORM https://bi-api.yigomob.com/api/v1/dygame/aliLogin。
 */
private static Session loginYigomob(Meta meta, String appId, String action,
                                    Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // XR 注册表 appkey（dis L18783），mod 经 meta.appKey 取（表 param appKey，见表改动）
    if (meta.appKey == null || meta.appKey.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#yigomob 缺 appKey（表 param），跳过厂商上报");
        return null;
    }
    // XR [300]：{appid, code:<授权码>, appkey}（字段顺序照 XR，表单编码）
    Map<String, String> params = new LinkedHashMap<>();
    params.put("appid", appId);
    params.put("code", authCode);
    params.put("appkey", meta.appKey);
    // XR [299] 厂商级头 {content-type: application/x-www-form-urlencoded, ...调用方头}：
    // postForm() 已置该 content-type，baseHeaders 的其余头原样带上
    String loginResp = postForm(tableUrl(appId, "login", 0,
                    "https://bi-api.yigomob.com/api/v1/dygame/aliLogin"),
            params, headers);
    // XR [301]：code===200（数字）时取 data.open_id，否则 null
    if (!isCode200(loginResp)) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#yigomob 登录失败", loginResp);
        return null;
    }
    String openId = "";
    try {
        JSONObject data = new JSONObject(loginResp).optJSONObject("data");
        if (data != null) {
            openId = data.optString("open_id");
        }
    } catch (Throwable ignored) {
        // 非 JSON 响应：openId 留空，走下方失败分支
    }
    if (openId.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#yigomob 未取到 open_id", loginResp);
        return null;
    }
    Session session = new Session();
    session.openId = openId;
    return session;
}

/**
 * yigomob（消消小能手）：POST_FORM 上报。XR [302]–[303]。
 * 上报 POST_FORM https://bi-api.yigomob.com/api/v1/dygame/event。
 */
private static boolean submitYigomob(Session session, Meta meta, String appId, String action,
                                     Map<String, String> headers) throws Exception {
    if (meta.appKey == null || meta.appKey.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#yigomob 缺 appKey（表 param），跳过厂商上报");
        return false;
    }
    // XR [302] 逐项（字段顺序照 XR，全部表单编码）：
    // app_channel='alipay'、app_init_channel='alipay'（写死常量）；
    // app_version / sdk_version = hostVersionName（支付宝宿主版本号，mod 用 alipayVersion()，L3626）；
    // appkey = 注册表 appkey（meta.appKey）；clickid=''、projectid=''、promotionid=''（写死空串）；
    // device_model='Xiaomi 2220432C'（XR 写死的常量，不是运行机型号，见 spec §4 R5）；
    // uuid = uuid()（每次上报现取一个，mod 用 UUID.randomUUID；带不带横杠未证实，见 spec §4 R4）；
    // event_id='incrementgameaction'（固定值，不是动作码）；
    // network_type='5G'、os_type='Android'、os_version='16'（写死常量，见 spec §4 R5）；
    // openid = 登录取回的 open_id；event_time / install_time = DateUtil.formatDate()
    // （0 参 = 当前时间 "yyyy-MM-dd HH:mm:ss"，见 spec §1-12；XR 调两次，mod 照抄调两次）。
    Map<String, String> params = new LinkedHashMap<>();
    params.put("app_channel", "alipay");
    params.put("app_init_channel", "alipay");
    params.put("app_version", alipayVersion());
    params.put("appkey", meta.appKey);
    params.put("clickid", "");
    params.put("device_model", "Xiaomi 2220432C");
    params.put("uuid", UUID.randomUUID().toString());
    params.put("event_id", "incrementgameaction");
    params.put("network_type", "5G");
    params.put("openid", session.openId);
    params.put("projectid", "");
    // event_param：XR [302] 手拼字符串 {"appid":"…","action_code":"…","action_finish_channel":"…"}，
    // 不要换 JSONObject 拼（键顺序与转义须与 XR 一致）
    params.put("event_param", "{\"appid\":\"" + appId + "\",\"action_code\":\"" + action
            + "\",\"action_finish_channel\":\"" + meta.channel + "\"}");
    params.put("event_time", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            .format(new Date()));
    params.put("install_time", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            .format(new Date()));
    params.put("os_type", "Android");
    params.put("os_version", "16");
    params.put("promotionid", "");
    params.put("sdk_version", alipayVersion());
    String resp = postForm(tableUrl(appId, "submit", 0,
                    "https://bi-api.yigomob.com/api/v1/dygame/event"),
            params, headers);
    // XR [303]：响应 code 严格等于数字 200
    boolean ok = isCode200(resp);
    if (!ok) {
        vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：yoqu ----
/**
 * yoqu（我要下西洋农场版/会员版/普通版）适配器片段——贴入 MiniGameVendorReporter.java。
 *
 * <p>XR 依据：GameTask.js_5fcf3bb7，反汇编打印号（map_fclosure.py：cpool 265→[273]、
 * 266→[274]、267→[275]、268→[276]、269→[277]、270→[278]、271→[279]、272→[280]、
 * 273→[281]）。适配器定义见顶层函数 [418] _eval_（disassembly 行 18540–18584）：
 * apps=[农场版 appId 2060170000359949、xAppId 'c3070c73bd'；
 * 会员版 appId 2060170000359968、xAppId '252dc4f3c1'；
 * 普通版 appId 2060170000357463、xAppId '8e302400c7'；三款 xVersion 均为 '3.1.9']，
 * buildHeader [273]（厂商级），
 * login.steps=[{url https://data.3yoqu.com/api/v1.index/get_openid, POST,
 * buildData [274], extractor [275], extractKey 'openId'},
 * {url https://data.3yoqu.com/api/v1.index/login, POST, buildData [276],
 * extractor [277], useContext [278]}]，
 * submit={url https://data.3yoqu.com/api/v1.Game/ali_action_callback, POST,
 * buildData [279], buildHeader [280], extractor [281]}。
 *
 * <p>两步登录（通用多步执行器 [97] + 单步执行器 [95] 的语义）：
 * 第一步 [274] 体 {code: 授权码}；[275] 要求响应 status 严格等于数字 200，
 * 取 data.openid（字符串）；执行器按 extractKey='openId' 存进上下文 k.openId。
 * 第二步 [276] 体 {uid: k.openId（即第一步取回的 openid 字符串）,
 * invite_uid: ''（空串写死）, project_id: '81'（字符串写死）}；[277] 要求
 * status 严格等于数字 200 且 data.token 非空，取 {token}。第二步挂的 useContext
 * [278]（即“登录上下文复用标记”）在第二步成功后执行：result.openId = k.openId，
 * 把第一步的 openid 抄进第二步的结果对象，最终登录结果 = {token, openId}。
 * （[97] 偏移 172–196：有 useContext 时调 step.useContext(结果, 步号, 上下文)；
 * [278] 本体：a.openId = c.openId，其中 a=第二步结果、c=上下文。）
 *
 * <p>请求头：厂商级 buildHeader [273] = {X-LEYO-APP-ID:  merged.xAppId,
 * X-LEYO-VERSION: merged.xVersion, ...<第二入参>}。单步执行器 [95] 偏移 90–112
 * 把厂商级 buildHeader(merged) 的结果并进请求头（无厂商级 buildHeader 的厂商
 * 该步跳过）；偏移 114–145 再并入 step/submit 自身的 buildHeader。登录两步无
 * step 级 buildHeader，故两步都只带 X-LEYO-APP-ID + X-LEYO-VERSION；
 * 上报另有 submit 级 buildHeader [280] = {X-LEYO-TOKEN: 登录结果.token}，
 * 故上报头 = baseHeaders + X-LEYO-APP-ID + X-LEYO-VERSION + X-LEYO-TOKEN。
 * （[273] 的第二入参在 [95] 里只传一个实参，调用时为 undefined，copy 不到任何
 * 字段；xAppId/xVersion 取自 merged 配置——xAppId 每款不同，走表 param，
 * xVersion 三款同为 '3.1.9'，写死在代码里。）
 *
 * <p>上报 [279] 体：{uid: 登录结果.openId, action_code: 动作码, channel: 频道}。
 * 成功判定 [281]：响应 status 严格等于数字 200。
 */
 // XR yoqu：厂商级请求头 [273]；登录 [274]/[275]/[276]/[277]/[278]；
 // 上报 [279]/[280]/[281]。
 /** yoqu 请求头：baseHeaders + X-LEYO-APP-ID/X-LEYO-VERSION（+ 上报时 X-LEYO-TOKEN）。 */
private static Map<String, String> yoquHeaders(Meta meta, String appId,
                                               Map<String, String> headers, String token) {
    String xAppId = MiniGameTaskTable.param(appId, "xAppId");
    Map<String, String> yoqu = new LinkedHashMap<>(headers);
    yoqu.put("X-LEYO-APP-ID", xAppId);
    yoqu.put("X-LEYO-VERSION", "3.1.9");
    if (token != null && !token.isEmpty()) {
        yoqu.put("X-LEYO-TOKEN", token);
    }
    return yoqu;
}

/** yoqu（我要下西洋）：两步登录换 token（第二步复用第一步 openid）→ 上报。 */
private static Session loginYoqu(Meta meta, String appId, String action,
                                 Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    if (MiniGameTaskTable.param(appId, "xAppId").isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#yoqu 静态表缺少 xAppId");
        return null;
    }
    Map<String, String> jsonHeaders = new LinkedHashMap<>(yoquHeaders(meta, appId, headers, null));
    jsonHeaders.put("content-type", "application/json; charset=utf-8");
    // 第一步 XR [274]：{code: 授权码}，POST get_openid。
    JSONObject step1 = new JSONObject();
    step1.put("code", authCode);
    String step1Resp = post(tableUrl(appId, "login", 0,
                    "https://data.3yoqu.com/api/v1.index/get_openid"),
            step1.toString(), jsonHeaders);
    // [275]：响应 status 严格等于数字 200，取 data.openid。
    JSONObject step1Json = new JSONObject(step1Resp);
    Object step1Status = step1Json.opt("status");
    JSONObject step1Data = step1Json.optJSONObject("data");
    String openId = step1Data == null ? "" : step1Data.optString("openid");
    if (!(step1Status instanceof Number) || ((Number) step1Status).intValue() != 200
            || openId.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#yoqu 第一步登录失败", step1Resp);
        return null;
    }
    // 第二步 XR [276]：{uid: 第一步 openid, invite_uid: '', project_id: '81'}。
    JSONObject step2 = new JSONObject();
    step2.put("uid", openId);
    step2.put("invite_uid", "");
    step2.put("project_id", "81");
    // 第二步 URL 不在表里：表 extras 按 ";" 切分，loginUrl 写不成 "url1;url2"
    //（见 MiniGameTaskTable.parseRow），故按 trueplay 第二步 URL 的先例写死在代码里。
    String step2Resp = post("https://data.3yoqu.com/api/v1.index/login",
            step2.toString(), jsonHeaders);
    // [277]：响应 status 严格等于数字 200 且 data.token 非空，取 {token}；
    // [278] useContext：结果.openId = 上下文.openId（第一步的 openid）。
    JSONObject step2Json = new JSONObject(step2Resp);
    Object step2Status = step2Json.opt("status");
    JSONObject step2Data = step2Json.optJSONObject("data");
    String token = step2Data == null ? "" : step2Data.optString("token");
    if (!(step2Status instanceof Number) || ((Number) step2Status).intValue() != 200
            || token.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#yoqu 第二步登录失败", step2Resp);
        return null;
    }
    Session session = new Session();
    session.openId = openId;
    session.token = token;
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#yoqu 成功");
    return session;
}

private static boolean submitYoqu(Session session, Meta meta, String appId, String action,
                                  Map<String, String> headers) throws Exception {
    // 上报体 XR [279]：{uid: 登录结果.openId, action_code, channel}；
    // 上报头 XR [280]：X-LEYO-TOKEN 取登录结果.token（另带厂商级 X-LEYO-APP-ID/VERSION）。
    JSONObject body = new JSONObject();
    body.put("uid", session.openId);
    body.put("action_code", action);
    body.put("channel", meta.channel);
    Map<String, String> yoquHeaders = new LinkedHashMap<>(
            yoquHeaders(meta, appId, headers, session.token));
    yoquHeaders.put("content-type", "application/json; charset=utf-8");
    String resp = post(tableUrl(appId, "submit", 0,
                    "https://data.3yoqu.com/api/v1.Game/ali_action_callback"),
            body.toString(), yoquHeaders);
    // 成功判定 XR [281]：响应 status 严格等于数字 200。
    JSONObject respJson = new JSONObject(resp);
    Object status = respJson.opt("status");
    boolean ok = status instanceof Number && ((Number) status).intValue() == 200;
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    // ---- 0.1933 GameTask 第 2 批：zuiqiangyingyu ----
/**
 * zuiqiangyingyu（最强英语，农场火柴人）适配器片段——贴入 MiniGameVendorReporter.java。
 *
 * <p>XR 依据：GameTask.js_5fcf3bb7，反汇编打印号（map_fclosure.py：cpool 243→[251]、
 * 244→[252]、245→[253]、246→[254]）。适配器定义见顶层函数 [418] _eval_
 * （disassembly 行 18238–18261）：apps=[农场火柴人 appId 2021004184670590、version
 * 0.2.2504281703.57、app_name 'nchcrzfb']，
 * login={url https://game.zuiqiangyingyu.net/common/alipay/login, GET,
 * buildData [251], extractor [252]}，
 * submit={url https://game.zuiqiangyingyu.net/common/alipay/gameActionSubmit, GET,
 * buildData [253], extractor [254]}。无厂商级 buildHeader（只用 baseHeaders）。
 * 登录、上报均为 GET：请求体对象由宿主 Http.get 拼成查询串（序列化细节在宿主 Http
 * 实现里，反汇编 .bin 看不到；见 spec §4）。
 *
 * <p>登录 [251] 查询串：{app_name: 'nchcrzfb'（注册表）, authorization_code: 授权码,
 * scope: 'auth_base'}。取标识 [252]：响应 code 转字符串后等于 '0' 才取
 * data.alipay_system_oauth_token_response.user_id（注意是支付宝换码响应的嵌套字段，
 * 不是顶层 openid）。上报 [253] 查询串：{app_name: 'nchcrzfb',
 * alipay_user_id: 登录取回的 user_id 字符串, action_code: 动作码,
 * channel: 频道, timestamp: Date.now()/1000（JS 浮点秒，如 1765123456.789）}。
 * 成功判定 [254]：响应 code 严格等于数字 0。
 */
// XR zuiqiangyingyu：登录 [251]/[252]，上报 [253]/[254]，均为 GET。
 /** zuiqiangyingyu（农场火柴人）：GET 登录换 alipay user_id → GET 上报。 */
private static Session loginZuiqiangyingyu(Meta meta, String appId, String action,
                                           Map<String, String> headers) throws Exception {
    String authCode = AuthCodeHelper.getAuthCode(appId);
    if (authCode == null || authCode.isEmpty()) {
        AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
        return null;
    }
    // 登录查询串 XR [251]：app_name 取注册表 'nchcrzfb'，scope 固定 'auth_base'。
    String loginUrl = tableUrl(appId, "login", 0,
            "https://game.zuiqiangyingyu.net/common/alipay/login");
    String query = "?app_name=" + URLEncoder.encode("nchcrzfb", "UTF-8")
            + "&authorization_code=" + URLEncoder.encode(authCode, "UTF-8")
            + "&scope=" + URLEncoder.encode("auth_base", "UTF-8");
    String loginResp = request("GET", loginUrl + query, null, headers);
    // [252]：响应 code 转字符串后为 '0' 才取 data.alipay_system_oauth_token_response.user_id。
    if (!isCodeZero(loginResp)) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#zuiqiangyingyu 登录失败", loginResp);
        return null;
    }
    JSONObject data = new JSONObject(loginResp).optJSONObject("data");
    String userId = "";
    if (data != null) {
        JSONObject oauth = data.optJSONObject("alipay_system_oauth_token_response");
        if (oauth != null) {
            userId = oauth.optString("user_id");
        }
    }
    if (userId.isEmpty()) {
        vendorFailure("游戏任务⏭️[" + meta.name + "]#zuiqiangyingyu 未取到 user_id", loginResp);
        return null;
    }
    Session session = new Session();
    session.openId = userId;
    AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#zuiqiangyingyu 成功");
    return session;
}

private static boolean submitZuiqiangyingyu(Session session, Meta meta, String appId, String action,
                                            Map<String, String> headers) throws Exception {
    // 上报查询串 XR [253]：alipay_user_id 是登录取回的 user_id 字符串；
    // timestamp 是 Date.now()/1000 的 JS 浮点秒，这里按 %.3f 拼成同一形态，避免
    // Double.toString() 写成科学计数法（如 1.765123456789E9）。
    String timestamp = String.format(Locale.ROOT, "%.3f",
            System.currentTimeMillis() / 1000.0);
    String submitUrl = tableUrl(appId, "submit", 0,
            "https://game.zuiqiangyingyu.net/common/alipay/gameActionSubmit");
    String query = "?app_name=" + URLEncoder.encode("nchcrzfb", "UTF-8")
            + "&alipay_user_id=" + URLEncoder.encode(session.openId, "UTF-8")
            + "&action_code=" + URLEncoder.encode(action, "UTF-8")
            + "&channel=" + URLEncoder.encode(meta.channel, "UTF-8")
            + "&timestamp=" + URLEncoder.encode(timestamp, "UTF-8");
    String resp = request("GET", submitUrl + query, null, headers);
    // 成功判定 XR [254]：响应 code 严格等于数字 0。
    JSONObject respJson = new JSONObject(resp);
    Object code = respJson.opt("code");
    boolean ok = code instanceof Number && ((Number) code).intValue() == 0;
    if (!ok) {
        vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
    }
    return ok;
}

    private static Session loginDianwanshidai(Meta meta, String appId, String action,
                                              Map<String, String> headers) throws Exception {
        // 2026-12-12 探针：这关我很行 auth_base 码被厂商判 code-invalid（同厂商
        // 农场织织乐正常、XR 主号正常），auth_base 登录失败时换 auth_user 码重试一次，
        // 日志标明哪种范围通，验证后按结果收敛。
        String[] scopes = {"auth_base", "auth_user"};
        for (int i = 0; i < scopes.length; i++) {
            String authCode = AuthCodeHelper.getAuthCode(appId, scopes[i]);
            if (authCode == null || authCode.isEmpty()) {
                AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码(scope=" + scopes[i] + ")，跳过厂商上报");
                continue;
            }
            // 登录体 XR [218]：{openid:"", code:<授权码>, query:{channel:""}}
            JSONObject login = new JSONObject();
            login.put("openid", "");
            login.put("code", authCode);
            JSONObject query = new JSONObject();
            query.put("channel", "");
            login.put("query", query);
            Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
            loginHeaders.put("content-type", "application/json; charset=utf-8");
            loginHeaders.put("appid", appId);
            // XR [217]：app-id 取 bgid（不是应用编号）；bgid 即 meta.companyId。
            loginHeaders.put("app-id", meta.companyId);
            loginHeaders.put("bgid", meta.companyId);
            String loginResp = post(tableUrl(appId, "login", 0,
                            "https://platformv2.dianwanshidai.com/api_v2/v1/user/login"),
                    login.toString(), loginHeaders);
            String openId = findString(loginResp, "openid", "open_id", "openId");
            // 成功判定 XR [219]：响应 code 为 200 才取 data.openid
            if (!openId.isEmpty() && isCode200(loginResp)) {
                if (i > 0) {
                    AntGameLog.runtime("游戏任务🎮[" + meta.name + "]#dianwanshidai 登录成功(scope=" + scopes[i] + " 探针命中)");
                }
                Session session = new Session();
                session.openId = openId;
                return session;
            }
            vendorFailure("游戏任务⏭️[" + meta.name + "]#dianwanshidai 未取到 openid(scope=" + scopes[i] + ")", loginResp);
        }
        return null;
    }

    private static boolean submitDianwanshidai(Session session, Meta meta, String appId, String action,
                                               Map<String, String> headers) throws Exception {
        // 上报体 XR [220]：{openid, action_code, channel}
        JSONObject body = new JSONObject();
        body.put("openid", session.openId);
        body.put("action_code", action);
        body.put("channel", meta.channel);
        Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
        submitHeaders.put("content-type", "application/json; charset=utf-8");
        submitHeaders.put("appid", appId);
        // XR [217]：app-id 取 bgid（不是应用编号）；bgid 即 meta.companyId。
        submitHeaders.put("app-id", meta.companyId);
        submitHeaders.put("bgid", meta.companyId);
        String resp = post(tableUrl(appId, "submit", 0,
                        "https://platformv2.dianwanshidai.com/api_v2/v1/ZfbSop/behavior"),
                body.toString(), submitHeaders);
        // 成功判定 XR [221]：响应 code 为 200 才算成功
        boolean ok = isCode200(resp);
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    // ---- 0.1934 GameTask 第 3 批：youyantech / honghuangxianyun / vip888888 / sheep / maoyumeng ----

    /** GET 参数拼 query（值 URL 编码；XR Http.get 的参数 Map 拼串形态，haligame 登录同款范式）。 */
    private static String appendQuery(String url, Map<String, String> params) throws Exception {
        StringBuilder sb = new StringBuilder(url);
        boolean first = !url.contains("?");
        for (Map.Entry<String, String> entry : params.entrySet()) {
            sb.append(first ? "?" : "&");
            first = false;
            sb.append(URLEncoder.encode(entry.getKey(), "UTF-8"));
            sb.append("=");
            sb.append(URLEncoder.encode(entry.getValue() == null ? "" : entry.getValue(), "UTF-8"));
        }
        return sb.toString();
    }

    /** XR DateUtil.formatDate() 无参形态："yyyy-MM-dd HH:mm:ss"（系统默认时区）。 */
    private static String nowDateTime() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
    }

    /** 九梦仙域 youyantech：登录 [130]——无服务端登录，直接取支付宝用户 id 作会话。 */
    private static Session loginYouyantech(Meta meta, String appId, String action,
                                          Map<String, String> headers) {
        String userId = ApplicationHook.getUserId();
        if (userId == null || userId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#youyantech 未取到支付宝用户 id，跳过厂商上报");
            return null;
        }
        Session session = new Session();
        session.userId = userId;
        return session;
    }

    /** 九梦仙域 youyantech：上报 [131]——秒级 time、直接拼接 MD5，GET 发往表内 wc08 地址。 */
    private static boolean submitYouyantech(Session session, Meta meta, String appId, String action,
                                            Map<String, String> headers) throws Exception {
        String userId = session.userId;
        if (userId == null || userId.isEmpty()) {
            userId = ApplicationHook.getUserId();
        }
        if (userId == null || userId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#youyantech 未取到支付宝用户 id，跳过厂商上报");
            return false;
        }
        String time = String.valueOf(System.currentTimeMillis() / 1000);
        String outBizNo = userId + time;
        String finishDate = nowDateTime();
        // 直接拼接签名 [131]：md5(alipay_user_id + action_code + out_biz_no + time + signKey)，
        // signKey 与洪荒仙韵共用同一值（XR [129]/[131]）；ta() 键排序签名器是死代码，不实现。
        String sign = md5(userId + action + outBizNo + time + "bd1364ebcf705e12d247ec9b8a80ed57");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("action_code", action);
        params.put("action_finish_date", finishDate);
        params.put("action_finish_channel", meta.channel);
        params.put("out_biz_no", outBizNo);
        params.put("alipay_user_id", userId);
        params.put("time", time);
        params.put("sign", sign);
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://cl1-wc08.youyantech.com/hcz/incrementgameaction.php");
        String resp = request("GET", appendQuery(submitUrl, params), null, headers);
        // 成功判定 [132]：响应 code === '10000'（字符串严格比较）
        boolean ok = false;
        try {
            ok = "10000".equals(new JSONObject(resp).opt("code"));
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** 洪荒仙韵 honghuangxianyun：登录 [128] 四步——网关 init → 网关 login → login_verify → 角色列表 [40]。 */
    private static Session loginHonghuangxianyun(Meta meta, String appId, String action,
                                                Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        // ② 网关 init：ta() 的密钥为 null，无 sign 字段；GET 取 data.openid
        Map<String, String> initParams = new LinkedHashMap<>();
        initParams.put("os", "Android");
        initParams.put("device", "0000");
        initParams.put("channel", "2410100001");
        initParams.put("app_id", "24101");
        initParams.put("sdkVer", "1.0.0");
        initParams.put("authCode", authCode);
        initParams.put("time", String.valueOf(System.currentTimeMillis() / 1000));
        String initResp = request("GET", appendQuery(
                "https://gw1-tf.gzyxtech.com/third_mini/zhifubao/init", initParams), null, headers);
        JSONObject initJson = new JSONObject(initResp);
        JSONObject initData = initJson.optJSONObject("data");
        String openid = initData == null ? "" : initData.optString("openid");
        if (openid.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun 网关 init 未取到 openid");
            return null;
        }
        // ③ 网关 login：同款基础字段 + openid/time；要求 data.userId 与 data.token 齐全
        Map<String, String> loginParams = new LinkedHashMap<>(initParams);
        loginParams.put("openid", openid);
        loginParams.put("time", String.valueOf(System.currentTimeMillis() / 1000));
        String loginResp = request("GET", appendQuery(
                "https://gw1-tf.gzyxtech.com/third_mini/zhifubao/login", loginParams), null, headers);
        JSONObject loginJson = new JSONObject(loginResp);
        JSONObject loginData = loginJson.optJSONObject("data");
        String gatewayUserId = loginData == null ? "" : loginData.optString("userId");
        String gatewayToken = loginData == null ? "" : loginData.optString("token");
        if (gatewayUserId.isEmpty() || gatewayToken.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun 网关 login 未取到 userId/token");
            return null;
        }
        String gatewayAlipayOpenId = loginData.optString("alipay_open_id");
        if (gatewayAlipayOpenId.isEmpty()) {
            gatewayAlipayOpenId = openid;
        }
        // ④ login_verify：会话 JSON → Base64，GET 取 user；门禁 ret==0 且 uid/alipay_open_id 齐全
        JSONObject sessionJson = new JSONObject();
        sessionJson.put("userId", gatewayUserId);
        sessionJson.put("alipay_open_id", gatewayAlipayOpenId);
        sessionJson.put("token", gatewayToken);
        String sessionB64 = Base64.encodeToString(
                sessionJson.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        Map<String, String> verifyParams = new LinkedHashMap<>();
        verifyParams.put("channelId", "hy1");
        verifyParams.put("agentId", "ay0");
        verifyParams.put("data", sessionB64);
        verifyParams.put("device", UUID.randomUUID().toString());
        verifyParams.put("isSimulator", "0");
        String verifyResp = request("GET", appendQuery(
                "https://cl2-wc10-zfb.youyantech.com/hy1/login_verify.php", verifyParams), null, headers);
        JSONObject verifyJson = new JSONObject(verifyResp);
        if (verifyJson.optInt("ret", -1) != 0) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun login_verify 未通过");
            return null;
        }
        JSONObject verifyData = verifyJson.optJSONObject("data");
        JSONObject user = verifyJson.optJSONObject("user");
        if (user == null && verifyData != null) {
            user = verifyData.optJSONObject("user");
        }
        if (user == null) {
            user = verifyData;
        }
        String uid = "";
        String alipayOpenId = "";
        if (user != null) {
            uid = user.optString("uid");
            if (uid.isEmpty()) {
                String account = user.optString("account");
                if (account.startsWith("^hy1_")) {
                    account = account.substring("^hy1_".length());
                }
                uid = account;
            }
            alipayOpenId = user.optString("alipay_open_id");
        }
        if (uid.isEmpty()) {
            uid = gatewayUserId;
        }
        if (alipayOpenId.isEmpty()) {
            alipayOpenId = gatewayAlipayOpenId;
        }
        if (uid.isEmpty() || alipayOpenId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun login_verify 未取到 uid/openid");
            return null;
        }
        // ⑤ 角色列表：time 是毫秒对 10000 取余（不是秒）；[40] ua 取首个有 role_id 的角色
        Map<String, String> roleParams = new LinkedHashMap<>();
        roleParams.put("spid", "hy1");
        roleParams.put("user", "hy1_" + uid);
        roleParams.put("time", String.valueOf(System.currentTimeMillis() % 10000));
        roleParams.put("usews", "1");
        String roleResp = request("GET", appendQuery(
                "https://cl1-wc10-zfb.youyantech.com/api/c2s/fetch_role_list.php", roleParams), null, headers);
        JSONObject roleJson = new JSONObject(roleResp);
        JSONObject roleData = roleJson.optJSONObject("data");
        JSONObject role = null;
        if (roleData != null) {
            Iterator<String> keys = roleData.keys();
            while (role == null && keys.hasNext()) {
                Object group = roleData.opt(keys.next());
                if (group instanceof JSONArray) {
                    JSONArray arr = (JSONArray) group;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject candidate = arr.optJSONObject(i);
                        if (candidate == null) {
                            continue;
                        }
                        String roleId = candidate.optString("role_id");
                        if (roleId.isEmpty()) {
                            roleId = candidate.optString("roleId");
                        }
                        if (!roleId.isEmpty()) {
                            role = candidate;
                            break;
                        }
                    }
                }
            }
        }
        if (role == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun 角色列表未取到角色");
            return null;
        }
        String roleId = role.optString("role_id");
        if (roleId.isEmpty()) {
            roleId = role.optString("roleId");
        }
        double levelValue = role.optDouble("level", role.optDouble("role_level", 0));
        int level = (Double.isFinite(levelValue) && levelValue > 0) ? (int) levelValue : 0;
        String serverId = role.optString("server_id");
        if (serverId.isEmpty()) {
            serverId = role.optString("serverId");
        }
        if (serverId.isEmpty()) {
            serverId = role.optString("last_server");
        }
        Session session = new Session();
        session.userId = uid;
        session.openId = alipayOpenId;
        session.token = gatewayToken;
        session.extra.put("honghuangRoleId", roleId);
        session.extra.put("honghuangLevel", String.valueOf(level));
        session.extra.put("honghuangServerId", serverId);
        return session;
    }

    /** 洪荒仙韵 honghuangxianyun：上报 [129]——秒级 time、直接拼接 MD5，GET 发往 wc10 的 hy1 地址。 */
    private static boolean submitHonghuangxianyun(Session session, Meta meta, String appId, String action,
                                                  Map<String, String> headers) throws Exception {
        String roleId = session.extra("honghuangRoleId");
        if (roleId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun 会话无角色 id，跳过厂商上报");
            return false;
        }
        int level = 0;
        try {
            level = Integer.parseInt(session.extra("honghuangLevel"));
        } catch (NumberFormatException ignored) {
        }
        String openId = session.openId;
        if (openId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#honghuangxianyun 会话无 openid，跳过厂商上报");
            return false;
        }
        String time = String.valueOf(System.currentTimeMillis() / 1000);
        String outBizNo = "" + roleId + time + level;
        String finishDate = nowDateTime();
        // 直接拼接签名 [129]：md5(alipay_user_id + action_code + out_biz_no + time + signKey)，
        // signKey 与九梦仙域共用同一值（XR [129]/[131]）；ta() 键排序签名器是死代码，不实现。
        String sign = md5(openId + action + outBizNo + time + "bd1364ebcf705e12d247ec9b8a80ed57");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("action_code", action);
        params.put("action_finish_date", finishDate);
        params.put("action_finish_channel", meta.channel);
        params.put("out_biz_no", outBizNo);
        params.put("alipay_user_id", openId);
        params.put("time", time);
        params.put("sign", sign);
        String resp = request("GET", appendQuery(
                "https://cl1-wc10-zfb.youyantech.com/hy1/incrementgameaction.php", params), null, headers);
        // 成功判定 [129]：ret==0 或 code=='10000' 或 code==10000，三者任一
        boolean ok = false;
        try {
            JSONObject jo = new JSONObject(resp);
            Object code = jo.opt("code");
            ok = jo.optInt("ret", -1) == 0
                    || "10000".equals(code)
                    || Integer.valueOf(10000).equals(code);
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** 农场叠叠叠 vip888888：[343]——复制体对象 + 毫秒 time → JSON → Base64（NO_WRAP）。 */
    private static String vip888888Base64Body(JSONObject body) throws Exception {
        JSONObject copy = new JSONObject(body.toString());
        copy.put("time", System.currentTimeMillis());
        return Base64.encodeToString(copy.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    /** 农场叠叠叠 vip888888：登录 [344]–[347]——Base64 体 + md5(体 + loginKey) 签名，门禁 status===200。 */
    private static Session loginVip888888(Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String platformId = MiniGameTaskTable.param(appId, "platformId");
        if (platformId.isEmpty()) {
            platformId = "13";
        }
        String sdkAppId = MiniGameTaskTable.param(appId, "sdkAppId");
        if (sdkAppId.isEmpty()) {
            sdkAppId = "7428";
        }
        String loginKey = MiniGameTaskTable.param(appId, "loginKey");
        if (loginKey.isEmpty()) {
            loginKey = "KsrPfSdfQsld56WaPnYj8nfIVEaa7LDk";
        }
        String gameVersion = MiniGameTaskTable.param(appId, "gameVersion");
        if (gameVersion.isEmpty()) {
            gameVersion = "20250331V1.0.0";
        }
        String sdkVersion = MiniGameTaskTable.param(appId, "sdkVersion");
        if (sdkVersion.isEmpty()) {
            sdkVersion = "v1.0.1";
        }
        String wxVersion = alipayVersion();
        if (wxVersion.isEmpty()) {
            wxVersion = "12.12.1.8000";
        }
        JSONObject body = new JSONObject();
        body.put("platform_id", platformId);
        body.put("app_id", sdkAppId);
        body.put("param1", authCode);
        body.put("param2", JSONObject.NULL);
        body.put("param3", JSONObject.NULL);
        body.put("channel_id", "");
        body.put("jump_id", -1);
        body.put("scene_id", 0);
        body.put("share_id", 0);
        body.put("version", gameVersion);
        body.put("wx_version", wxVersion);
        body.put("language", "zh-Hans");
        body.put("sdk_version", sdkVersion);
        JSONObject wxQuery = new JSONObject();
        wxQuery.put("channel", meta.channel);
        body.put("wx_query", wxQuery);
        String base64Body = vip888888Base64Body(body);
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("sign", md5(base64Body + loginKey));
        loginHeaders.put("content-type", "application/json; charset=utf-8");
        String loginUrl = tableUrl(appId, "login", 0, "https://api.vip888888.top/v1/login");
        String resp = post(loginUrl, base64Body, loginHeaders);
        // 门禁 [347]：status===200（数字严格比较）且 data.id/data.token 齐全
        JSONObject jo = new JSONObject(resp);
        JSONObject data = jo.optJSONObject("data");
        String id = data == null ? "" : data.optString("id");
        String token = data == null ? "" : data.optString("token");
        if (!Integer.valueOf(200).equals(jo.opt("status")) || id.isEmpty() || token.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#vip888888 登录未取到 id/token");
            return null;
        }
        Session session = new Session();
        session.accountId = id;
        session.token = token;
        return session;
    }

    /** 农场叠叠叠 vip888888：上报 [348]–[351]——Base64 体 + md5(体 + session token) 签名，门禁 status===200。 */
    private static boolean submitVip888888(Session session, Meta meta, String appId, String action,
                                           Map<String, String> headers) throws Exception {
        String sdkAppId = MiniGameTaskTable.param(appId, "sdkAppId");
        if (sdkAppId.isEmpty()) {
            sdkAppId = "7428";
        }
        JSONObject body = new JSONObject();
        body.put("action_code", action);
        body.put("action_finish_channel", meta.channel);
        String base64Body = vip888888Base64Body(body);
        Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
        submitHeaders.put("appid", sdkAppId);
        submitHeaders.put("id", session.accountId);
        submitHeaders.put("sign", md5(base64Body + session.token));
        submitHeaders.put("content-type", "application/json; charset=utf-8");
        String submitUrl = tableUrl(appId, "submit", 0, "https://api.vip888888.top/v1/alipayIncReport");
        String resp = post(submitUrl, base64Body, submitHeaders);
        // 门禁 [351]：status===200（数字严格比较）且 data 非空
        boolean ok = false;
        try {
            JSONObject jo = new JSONObject(resp);
            Object data = jo.opt("data");
            ok = Integer.valueOf(200).equals(jo.opt("status"))
                    && data != null && data != JSONObject.NULL;
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** 羊了个羊 sheep：[43] xa——protobuf 风格字节流再 Base64（字段 1 累计总数 varint，字段 2 channel）。 */
    private static String sheepUploadInfo(int total, String channel) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x08);
        sheepWriteLeb128(out, total);
        out.write(0x12);
        byte[] channelBytes = channel == null ? new byte[0]
                : channel.getBytes(StandardCharsets.UTF_8);
        sheepWriteLeb128(out, channelBytes.length);
        out.write(channelBytes);
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    /** LEB128（[42] wa）：n%128，高位置 1 续接。 */
    private static void sheepWriteLeb128(ByteArrayOutputStream out, int value) {
        int n = value;
        while (true) {
            int b = n % 128;
            n /= 128;
            if (n > 0) {
                out.write(b | 0x80);
            } else {
                out.write(b);
                break;
            }
        }
    }

    /** 羊了个羊 sheep：请求头模板 [44] ya——b 固定 '1150'，oaid 固定空串。 */
    private static Map<String, String> sheepHeaders(String token) {
        Map<String, String> yaHeaders = new LinkedHashMap<>();
        yaHeaders.put("b", "1150");
        yaHeaders.put("content-type", "application/json");
        yaHeaders.put("oaid", "");
        yaHeaders.put("t", token == null ? "" : token);
        return yaHeaders;
    }

    /** 羊了个羊 sheep：登录 [352]/[353]——POST 取 data.token，会话含 token + 已传次数 0。 */
    private static Session loginSheep(Meta meta, String appId, String action,
                                     Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        JSONObject body = new JSONObject();
        body.put("auth_code", authCode);
        body.put("rwd_ver", "1.0.0");
        body.put("osType", 1);
        String loginUrl = tableUrl(appId, "login", 0,
                "https://cat-match.easygame2021.com/sheep/v1/user/login_ali_farm?query_scene=");
        String resp = post(loginUrl, body.toString(), sheepHeaders(""));
        // 门禁 [352]：Number(err_code)===0 时取 data；[353] 再取 data.token
        JSONObject jo = new JSONObject(resp);
        JSONObject data = jo.optJSONObject("data");
        String token = data == null ? "" : data.optString("token");
        if (jo.optInt("err_code", -1) != 0 || token.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#sheep 登录未取到 token");
            return null;
        }
        Session session = new Session();
        session.token = token;
        session.extra.put("sheepUploadCount", "0");
        return session;
    }

    /** 羊了个羊 sheep：上报 [354]/[355]——每调一次累计 +1（mod 一次 submit = 一个阶梯进度）。 */
    private static boolean submitSheep(Session session, Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        int uploaded = 0;
        try {
            uploaded = Integer.parseInt(session.extra("sheepUploadCount"));
        } catch (NumberFormatException ignored) {
        }
        int total = uploaded + 1;
        String channel = meta.channel == null ? "" : meta.channel;
        JSONObject body = new JSONObject();
        body.put("info", sheepUploadInfo(total, channel));
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://cat-match.easygame2021.com/sheep/v1/game/ali_farm/upload_count");
        String resp = post(submitUrl, body.toString(), sheepHeaders(session.token));
        // 成功判定 [354]：Number(err_code)===0 且嵌套 code==='10000'（字符串严格比较）
        boolean ok = false;
        try {
            JSONObject jo = new JSONObject(resp);
            JSONObject data = jo.optJSONObject("data");
            JSONObject nested = data == null ? null
                    : data.optJSONObject("alipay_user_gamecenter_incrementgameaction_submit_response");
            Object code = nested == null ? null : nested.opt("code");
            ok = jo.optInt("err_code", -1) == 0 && "10000".equals(code);
        } catch (Throwable ignored) {
        }
        if (ok) {
            session.extra.put("sheepUploadCount", String.valueOf(total));
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** 密室出逃 maoyumeng：共用签名器 [55] Ca——signPrefix + 值逐项转字符串拼接 + signKey + 毫秒时间戳 → MD5。 */
    private static String[] maoyumengCa(String signPrefix, String signKey, String... values) throws Exception {
        String timestamp = String.valueOf(System.currentTimeMillis());
        StringBuilder sb = new StringBuilder(signPrefix == null ? "" : signPrefix);
        for (String value : values) {
            sb.append(String.valueOf(value));
        }
        sb.append(signKey == null ? "" : signKey);
        sb.append(timestamp);
        return new String[]{timestamp, md5(sb.toString())};
    }

    /** 密室出逃 maoyumeng：登录 [356]–[358]——GET getIdKey 取 openid，头加 Ca 签名。 */
    private static Session loginMaoyumeng(Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String signPrefix = MiniGameTaskTable.param(appId, "signPrefix");
        String signKey = MiniGameTaskTable.param(appId, "signKey");
        String[] ca = maoyumengCa(signPrefix, signKey, appId, authCode);
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("timestamp", ca[0]);
        loginHeaders.put("sign", ca[1]);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", appId);
        params.put("code", authCode);
        String loginUrl = tableUrl(appId, "login", 0,
                "https://www.maoyumeng.club/api/interface/open/getIdKey");
        String resp = request("GET", appendQuery(loginUrl, params), null, loginHeaders);
        // 门禁 [358]：code==200（数字）→ data.alipay_system_oauth_token_response.open_id
        JSONObject jo = new JSONObject(resp);
        Object dataObj = jo.opt("data");
        JSONObject data = null;
        if (dataObj instanceof JSONObject) {
            data = (JSONObject) dataObj;
        } else if (dataObj instanceof String && !((String) dataObj).isEmpty()) {
            data = new JSONObject((String) dataObj);
        }
        JSONObject tokenResp = data == null ? null
                : data.optJSONObject("alipay_system_oauth_token_response");
        String openId = tokenResp == null ? "" : tokenResp.optString("open_id");
        if (jo.optInt("code", -1) != 200 || openId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#maoyumeng 登录未取到 openid");
            return null;
        }
        Session session = new Session();
        session.userId = openId;
        return session;
    }

    /** 密室出逃 maoyumeng：上报 [359]–[361]——POST JSON，头加 Ca 签名，成功判定嵌套 code==='10000'。 */
    private static boolean submitMaoyumeng(Session session, Meta meta, String appId, String action,
                                           Map<String, String> headers) throws Exception {
        String openId = session.userId;
        if (openId == null || openId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#maoyumeng 会话无 openid，跳过厂商上报");
            return false;
        }
        String signPrefix = MiniGameTaskTable.param(appId, "signPrefix");
        String signKey = MiniGameTaskTable.param(appId, "signKey");
        String channel = meta.channel == null ? "" : meta.channel;
        String[] ca = maoyumengCa(signPrefix, signKey, action, channel, openId);
        Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
        submitHeaders.put("timestamp", ca[0]);
        submitHeaders.put("sign", ca[1]);
        submitHeaders.put("content-type", "application/json; charset=utf-8");
        JSONObject body = new JSONObject();
        body.put("actionCode", action);
        body.put("actionFinishChannel", channel);
        body.put("openId", openId);
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://www.maoyumeng.club/api/interface/alipay/incrementGameAction");
        String resp = post(submitUrl, body.toString(), submitHeaders);
        // 成功判定 [361]：..._response.code === '10000'（字符串严格比较）
        boolean ok = false;
        try {
            JSONObject jo = new JSONObject(resp);
            JSONObject nested = jo.optJSONObject(
                    "alipay_user_gamecenter_incrementgameaction_submit_response");
            ok = nested != null && "10000".equals(nested.opt("code"));
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** 响应 code 是否为 "0"（字符串 "0" 或数字 0 都认，findString 的 optString 会统一转成 "0"）。 */
    private static boolean isCodeZero(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        return "0".equals(findString(resp, "code"));
    }

    /** 响应 code 是否为 "200"（字符串 "200" 或数字 200 都认，XR [219]/[221] 打印号）。 */
    private static boolean isCode200(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        return "200".equals(findString(resp, "code"));
    }

    /** yyxxgame：无登录，直接带支付宝 UID 上报（XR [341]，5 字段，无 sign、无 time）。域名按表 param[reportHost] 取
     *  （源星战域实测走 yxdasapi.yxzygame.com，与 yyxxgame 同模板仅换域名），缺省回落 fumodasapi。 */
    private static Session loginYyxx(Meta meta, String appId, String action,
                                    Map<String, String> headers) {
        // 无需登录：上报时直接带支付宝 UID，返回空会话（非 null，表示登录成功）
        return new Session();
    }

    private static boolean submitYyxx(Session session, Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        // JSONObject.put(key, null) 会移除该键，服务端随即报 field "user_id" is not set，
        // 故先取 hook 的 UID，取不到再回落到模块缓存的当前 UID。
        String userId = ApplicationHook.getUserId();
        if (userId == null || userId.isEmpty()) {
            userId = UserIdMap.getCurrentUid();
        }
        if (userId == null || userId.isEmpty()) {
            AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]#" + action + "，跳过：未取到支付宝 UID");
            return false;
        }
        AntGameLog.runtime("游戏任务🎮厂商上报[" + meta.name + "]#oid=" + meta.oid + " gcid=" + meta.gcid
                + " channel=" + meta.channel);
        // XR [341] 反汇编只有 5 字段无 sign，但服务端现回 400 field "sign" is not set
        // （2026-12-28 实轮，oid/gcid/channel 均真发）。恢复 11-12 实测成功过的自加
        // sign/time（历史提交 a402c4c6 删除前原样）：sign=md5(参数串+"undefined")。
        // 服务端只按表单字段解析：发 JSON 会 400 field "user_id" is not set
        // （见 11-12 19:37 实测，JSON 提交两条全部失败，form 表单全部成功）
        long time = System.currentTimeMillis();
        String signSrc = "action_code=" + action
                + "&action_finish_channel=" + meta.channel
                + "&gcid=" + meta.gcid
                + "&oid=" + meta.oid
                + "&user_id=" + userId
                + "&time=" + time
                + "undefined";
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("user_id", userId);
        fields.put("action_code", action);
        fields.put("action_finish_channel", meta.channel);
        fields.put("oid", meta.oid);
        fields.put("gcid", meta.gcid);
        fields.put("sign", md5(signSrc));
        fields.put("time", String.valueOf(time));
        // 同族换域名（yxzygame 与 yyxxgame 同模板），差异走表 param，不硬编码
        String host = MiniGameTaskTable.param(appId, "reportHost");
        if (host.isEmpty()) {
            host = "fumodasapi.yyxxgame.com";
        }
        String reportUrl = "https://" + host + "/alipay/alipay_game_report";
        String resp = postForm(reportUrl, fields, headers);
        // 成功格式 {"msg":"success","code":1}
        boolean ok = resp.contains("\"code\":1");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** nebula737（一步两步）：account/user/detail 登录 → behavior/report。 */
    private static Session loginNebula(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", meta.nebulaAppId);
        params.put("channel_id", meta.channelId);
        params.put("code", authCode);
        params.put("company_id", meta.companyId);
        params.put("data_version", "1");
        // XR [173]：device_id/startup_id = md5Encode(uuid())；device_type/os_version 写死指纹
        params.put("device_id", md5(UUID.randomUUID().toString()));
        params.put("device_type", "Xiaomi 2210132C");
        params.put("extend", "");
        String gameVersion = MiniGameTaskTable.param(appId, "gameVersion");
        params.put("game_version", gameVersion.isEmpty() ? "1.6.13" : gameVersion);
        params.put("is_debug", "0");
        params.put("network_mode", "0");
        params.put("open_id", "");
        params.put("os", "1");
        params.put("os_version", "16");
        params.put("passport_code", "alipayminigame");
        params.put("payment_code", "alipayminigame");
        String sdkVersion = MiniGameTaskTable.param(appId, "sdkVersion");
        params.put("sdk_version", sdkVersion.isEmpty() ? "3.4.35" : sdkVersion);
        params.put("sign_nonce", randomHexUpper(8));
        params.put("sign_type", "md5");
        params.put("sign_version", "1.0");
        params.put("startup_id", md5(UUID.randomUUID().toString()));
        params.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        params.put("union_id", "");
        params.put("user_id", "0");
        JSONObject login = new JSONObject();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            login.put(entry.getKey(), entry.getValue());
        }
        // XR [173]：os/is_debug 是数字（签名串里仍是 "1"/"0"，与 params 一致）
        login.put("os", 1);
        login.put("is_debug", 0);
        login.put("sign", nebulaSign(params, meta.appKey));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginUrl = tableUrl(appId, "login", 0, "https://gate-nebula.737.com/account/user/detail");
        String loginResp = post(loginUrl, login.toString(), jsonHeaders);
        // XR [174]：status 严格等于数字 0，且 data.user.user_id（或 u_id）与 data.open_id 都有值
        String openId = "";
        String userId = "";
        try {
            JSONObject resp = new JSONObject(loginResp);
            JSONObject data = resp.optJSONObject("data");
            JSONObject user = data == null ? null : data.optJSONObject("user");
            Object uid = user == null ? null : user.opt("user_id");
            if (!truthy(uid) && user != null) {
                uid = user.opt("u_id");
            }
            Object oid = data == null ? null : data.opt("open_id");
            Object status = resp.opt("status");
            if (status instanceof Number && ((Number) status).doubleValue() == 0
                    && truthy(uid) && truthy(oid)) {
                userId = String.valueOf(uid);
                openId = String.valueOf(oid);
            }
        } catch (Exception ignored) {
        }
        if (openId.isEmpty() || userId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#nebula 登录未取到 open_id/user_id", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.userId = userId;
        return session;
    }

    private static boolean submitNebula(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://api-combine.feiyu.com/v1/alipayMiniGame/behavior/report");
        Map<String, String> report = new LinkedHashMap<>();
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        report.put("action_finish_date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        report.put("app_id", meta.nebulaAppId);
        report.put("channel_id", meta.channelId);
        report.put("open_id", session.openId);
        // XR [175]：out_biz_no = md5Encode(uuid())
        report.put("out_biz_no", md5(UUID.randomUUID().toString()));
        report.put("user_id", session.userId);
        JSONObject body = new JSONObject();
        for (Map.Entry<String, String> entry : report.entrySet()) {
            body.put(entry.getKey(), entry.getValue());
            if ("channel_id".equals(entry.getKey())) {
                body.put(entry.getKey(), Integer.parseInt(entry.getValue()));
            }
        }
        body.put("sign", nebulaSign(report, meta.appKey));
        String resp = post(submitUrl, body.toString(), jsonHeaders);
        // XR [176]：resp?.status 严格等于数字 0
        boolean ok = false;
        try {
            Object status = new JSONObject(resp).opt("status");
            ok = status instanceof Number && ((Number) status).doubleValue() == 0;
        } catch (Exception ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** cpchxapi：auth/login-ali 换 JWT → analytics/ali-report（Bearer 鉴权）。 */
    private static Session loginCpchx(Meta meta, String appId, String action,
                                     Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post(tableUrl(appId, "login", 0,
                        "https://cpchxapi.dianwanshidai.com/app-api/game/auth/login-ali"),
                cpchxLoginBody(appId, authCode), jsonHeaders);
        String token = findString(loginResp, "token");
        // XR [223]：String(code) === '0' 才取 token（isCodeZero 认数字 0 与字符串 "0"）。
        if (token.isEmpty() || !isCodeZero(loginResp)) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#cpchx 未取到 token", loginResp);
            return null;
        }
        Session session = new Session();
        session.token = token;
        return session;
    }

    private static boolean submitCpchx(Session session, Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        Map<String, String> reportHeaders = new LinkedHashMap<>(jsonHeaders);
        reportHeaders.put("authorization", "Bearer " + session.token);
        String resp = post(tableUrl(appId, "submit", 0,
                        "https://cpchxapi.dianwanshidai.com/app-api/game/analytics/ali-report"),
                cpchxSubmitBody(action, meta.channel), reportHeaders);
        // 成功格式 {"code":0,"msg":"","data":null}
        boolean ok = resp.contains("\"code\":0");
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * hnycgames（我的花园世界）：最简模板——Channel/login 换 yxtChannelUserId → reportaction。
     * 本协议：全程无 sign、无时间戳、无设备指纹、无 clientSendBI（clientSendBI 由
     * 游戏自身 JS 生成，不属于本类提报链路）。登录只换 authCode，上报只换 yxtChannelUserId。
     */
    private static Session loginHnyc(Meta meta, String appId, String action,
                                    Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        // action 形如 wdhysj_game_dingdan_every_2，前缀即 yxtGame 目录名
        int index = action.indexOf("_game_");
        String game = index > 0 ? action.substring(0, index) : "wdhysj";
        String segments = "yxtGame/" + game + "/yxtChannel/myxyx/yxtSubChannel/myxyx";
        String hnycBase = "https://h5sdk.hnycgames.cn";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");

        // 1. 渠道登录：body 只有 scene + authCode 两个字段
        String loginBody = "authCode=" + URLEncoder.encode(authCode, "UTF-8")
                + "&scene=" + URLEncoder.encode(meta.channel, "UTF-8");
        String loginUrl = tableUrl(appId, "login", 0, hnycBase + "/Channel/login/" + segments);
        String loginResp = post(loginUrl, loginBody, formHeaders);
        // 上报唯一要用的字段是 yxtChannelUserId（即支付宝 openId）
        String yxtChannelUserId = findString(loginResp, "yxtChannelUserId");
        if (yxtChannelUserId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#hnyc 未取到 yxtChannelUserId", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = yxtChannelUserId;
        return session;
    }

    private static boolean submitHnyc(Session session, Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        int index = action.indexOf("_game_");
        String game = index > 0 ? action.substring(0, index) : "wdhysj";
        String segments = "yxtGame/" + game + "/yxtChannel/myxyx/yxtSubChannel/myxyx";
        String hnycBase = "https://h5sdk.hnycgames.cn";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");

        // 2. 行为上报：body 只有 action_code + channel + yxtChannelUserId 三个字段
        String reportBody = "action_code=" + URLEncoder.encode(action, "UTF-8")
                + "&channel=" + URLEncoder.encode(meta.channel, "UTF-8")
                + "&yxtChannelUserId=" + URLEncoder.encode(session.openId, "UTF-8");
        String submitUrl = tableUrl(appId, "submit", 0,
                hnycBase + "/channel/index/yxtMethod/reportaction/" + segments);
        String resp = post(submitUrl, reportBody, formHeaders);
        // 成功格式 {"errorCode":0,"errorMessage":"成功"}
        boolean ok = resp.contains("\"errorCode\":0");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * mmhygame（这关我很行等）：login 换 token → api/reqZfbGameEvent。
     * GameTask.js：登录体 {@code {type:7, code:authCode, version, packageType:2}}；
     * 上报体 {@code {eventId:action, eventChannel:channel}}。
     */
    private static Session loginMmhygame(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String gameName = MiniGameTaskTable.param(appId, "gameName");
        String loginUrl = gameName.isEmpty() ? tableUrl(appId, "login", 0, "")
                : "https://" + gameName + ".xyx.mmhygame.com/" + gameName + "/login";
        if (loginUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#mmhygame 静态表缺少登录 URL");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        // 2027-01-01 自 gr v2.1.6.2：packageType 按表行（马甲壳靠它区分），登录/上报带 mmhyLink 签名
        int pkgType = 2;
        try {
            String pkgParam = MiniGameTaskTable.param(appId, "packageType");
            if (!pkgParam.isEmpty()) {
                pkgType = Integer.parseInt(pkgParam);
            }
        } catch (Throwable ignored) {
        }
        String loginBody = mmhygameLoginBody(authCode, "1.0.0", pkgType);
        String loginResp = post(mmhyLink(loginUrl, loginBody, jsonHeaders), loginBody, jsonHeaders);
        String token = findString(loginResp, "token");
        if (token.isEmpty() || !isCodeZero(loginResp)) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#mmhygame 未取到 token", loginResp);
            return null;
        }
        Session session = new Session();
        session.token = token;
        return session;
    }

    private static boolean submitMmhygame(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String gameName = MiniGameTaskTable.param(appId, "gameName");
        String submitUrl = gameName.isEmpty() ? tableUrl(appId, "submit", 0, "")
                : "https://" + gameName + ".xyx.mmhygame.com/" + gameName + "/api/reqZfbGameEvent";
        if (submitUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#mmhygame 静态表缺少提交 URL");
            return false;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        jsonHeaders.put("Authorization", "Bearer " + session.token);
        String payload = mmhygameSubmitBody(action, meta.channel);
        String resp = post(mmhyLink(submitUrl, payload, jsonHeaders), payload, jsonHeaders);
        boolean ok = isMmhySuccess(resp);
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
            return false;
        }
        // gr：成功后补发启动会话三连触发服务端落账
        String baseUrl = submitUrl.endsWith("/api/reqZfbGameEvent")
                ? submitUrl.substring(0, submitUrl.length() - "/api/reqZfbGameEvent".length()) : "";
        if (!baseUrl.isEmpty()) {
            String[] enterPaths = {"/api/reqUpdateData", "/api/reqActivity2Info",
                    "/api/reqZfbGamingCommunityAward"};
            for (String path : enterPaths) {
                try {
                    Map<String, String> enterHeaders = new LinkedHashMap<>(headers);
                    enterHeaders.put("content-type", "application/json; charset=utf-8");
                    enterHeaders.put("Authorization", "Bearer " + session.token);
                    post(mmhyLink(baseUrl + path, "{}", enterHeaders), "{}", enterHeaders);
                    Thread.sleep(300);
                } catch (Throwable ignored) {
                }
            }
        }
        return true;
    }

    /** mmhygame 请求签名（gr）：?nonce=<8位base36>&timestamp=<ms> + x-signature=Base64(MD5(...))。 */
    private static String mmhyLink(String base, String body, Map<String, String> headers) {
        try {
            String nonce = Long.toString(Math.abs(RANDOM.nextLong()), 36);
            if (nonce.length() > 8) {
                nonce = nonce.substring(0, 8);
            }
            String ts = String.valueOf(System.currentTimeMillis());
            String plain = "nonce=" + nonce + "&timestamp=" + ts + body + "35301dd88a274e269";
            byte[] digest = MessageDigest.getInstance("MD5").digest(plain.getBytes(StandardCharsets.UTF_8));
            headers.put("x-signature", Base64.encodeToString(digest, Base64.NO_WRAP));
            return base + "?nonce=" + nonce + "&timestamp=" + ts;
        } catch (Throwable t) {
            return base;
        }
    }

    private static boolean isMmhySuccess(String resp) {
        if (resp == null) {
            return false;
        }
        String text = resp.trim();
        if (text.isEmpty() || text.startsWith("HTTP_ERROR")) {
            return false;
        }
        if (text.startsWith("{")) {
            try {
                JSONObject jo = new JSONObject(text);
                if (jo.length() == 0) {
                    return true;
                }
                if (jo.has("code")) {
                    int code = jo.optInt("code", -1);
                    return code == 0 || code == 200;
                }
                if (jo.has("errno")) {
                    return jo.optInt("errno", -1) == 0;
                }
                return jo.optBoolean("success", false);
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    /** tanwan（龙迹之城，gr）：ali/authorized 登录换 token/uid，sign = md5("Basic_" + APPID + AUTH_KEY + time秒)。 */
    private static Session loginTanwan(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String tanwanAppId = "18426";
        long time = System.currentTimeMillis() / 1000L;
        String sign = md5("Basic_" + tanwanAppId + "87cff45a979e4bece3d8cf55961cf696" + time);
        String form = "agent_id=605386&appid=" + tanwanAppId + "&site_id=40852549"
                + "&time=" + time + "&sign=" + sign
                + "&mini_type=ali&mtype=52302&sdk_version_code=3"
                + "&trace_id=" + java.util.UUID.randomUUID().toString().replace("-", "")
                + "&request_id=" + java.util.UUID.randomUUID().toString().replace("-", "")
                + "&query_data=" + URLEncoder.encode("{}", "UTF-8")
                + "&code=" + URLEncoder.encode(authCode, "UTF-8");
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        String resp = post("https://xyxapi.tanwan.com/ali/authorized", form, formHeaders);
        JSONObject jo = new JSONObject(resp);
        JSONObject data = jo.optJSONObject("data");
        JSONObject authInfo = data == null ? null : data.optJSONObject("authInfo");
        String token = authInfo == null ? "" : authInfo.optString("access_token");
        if (token.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#tanwan 登录未取到 token", resp);
            return null;
        }
        Session session = new Session();
        session.token = token;
        session.userId = authInfo.optString("uid", data == null ? "" : data.optString("uid"));
        return session;
    }

    private static boolean submitTanwan(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        // 行为日志（v2022/user_game_log）：服务端不校验签名，只认参数（gr 原样）
        long now = System.currentTimeMillis() / 1000L;
        String uid = session.userId == null ? "" : session.userId;
        String logBody = "additional_parameters=&agent_id=605386&app_version=12.12.66.8000"
                + "&app_version_code=0&appid=18426"
                + "&data_type=1&event_type=&is_internal=0&mtype=52302&os=android"
                + "&placeid=40852549&role_id=0&role_level=0&sdk_version=2.0.0"
                + "&sdk_version_code=0&server_id=0&site_id=40852549&system_version=17"
                + "&time=" + now + "&user_id=" + URLEncoder.encode(uid, "UTF-8")
                + "&user_name=" + URLEncoder.encode(uid, "UTF-8") + "&vip_level=0";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        String resp = post("https://sdklogapi.tanwan.com/v2022/user_game_log", logBody, formHeaders);
        boolean ok = false;
        try {
            ok = new JSONObject(resp).optInt("error_code", -1) == 0;
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * trueplay（无尽探险队）：biu-ccb 换 token → mGame/login 换 uid → userAction(GET)。
     * 签名 na[24]：去 sign、排序 k=v&amp;，{@code md5(site + 串 + siteKey)} 小写。
     */
    private static Session loginTrueplay(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String site = MiniGameTaskTable.param(appId, "site");
        String siteKey = MiniGameTaskTable.param(appId, "siteKey");
        String aid = MiniGameTaskTable.param(appId, "aid");
        String sdkAppId = MiniGameTaskTable.param(appId, "sdkAppId");
        if (site.isEmpty() || siteKey.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#trueplay 静态表缺少 site/siteKey");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("accept-charset", "UTF-8");
        jsonHeaders.put("content-type", "application/json");

        String channelId = MiniGameTaskTable.param(appId, "channelId");
        String biuTarget = sdkAppId.isEmpty()
                ? tableUrl(appId, "login", 0, "https://minigame-cli.youwongames.com/biu-ccb/")
                + "alipay/login?biuopen=%7C%7C%7C%7C%7C"
                : "https://minigame-cli.youwongames.com/biu-ccb/" + sdkAppId
                + "/alipay/login?biuopen=%7C%7C%7C%7C%7C";
        JSONObject biu = new JSONObject();
        biu.put("auth_code", authCode);
        String biuResp = post(biuTarget, biu.toString(), jsonHeaders);
        // XR [117]：code===0 且 data.token、data.biu_uid 均为非空字符串才算成功。
        String token = findString(biuResp, "token", "biuToken");
        String biuUid = findString(biuResp, "biu_uid", "biuUid");
        if (!isCodeZero(biuResp) || token.isEmpty() || biuUid.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#trueplay biu-ccb 未取到 token/biu_uid", biuResp);
            return null;
        }

        Map<String, String> login = new LinkedHashMap<>();
        login.put("site", site);
        login.put("appid", sdkAppId);
        login.put("js_code", token);
        login.put("aid", aid);
        login.put("code", "");
        // XR [119]：无顶层 channel 字段；channel_parame 取传入渠道，空则 'other'。
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        login.put("channel_parame", new JSONObject().put("channel", channel).toString());
        long seconds = System.currentTimeMillis() / 1000;
        login.put("time", String.valueOf(seconds));
        login.put("sign", trueplaySign(login, site, siteKey));
        String loginUrl2 = channelId.isEmpty()
                ? tableUrl(appId, "login", 1, "https://center.trueplay.cn/mGame/login/")
                : "https://center.trueplay.cn/mGame/login/" + channelId;
        String loginResp = post(loginUrl2, new JSONObject(login).toString(), jsonHeaders);
        String uid = findString(loginResp, "uid", "userId", "user_id");
        // XR [120]：result===0 且 data.uid 非空才算成功。
        if (!"0".equals(findString(loginResp, "result")) || uid.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#trueplay 未取到 uid", loginResp);
            return null;
        }
        Session session = new Session();
        session.userId = uid;
        session.extra.put("site", site);
        session.extra.put("siteKey", siteKey);
        session.extra.put("aid", aid);
        session.extra.put("channelId", channelId);
        session.extra.put("biuUid", biuUid);
        return session;
    }

    private static boolean submitTrueplay(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String site = session.extra("site");
        String siteKey = session.extra("siteKey");
        String aid = session.extra("aid");
        String channelId = session.extra("channelId");
        Map<String, String> query = new LinkedHashMap<>();
        query.put("site", site);
        query.put("aid", aid);
        query.put("uid", session.userId);
        // XR [121]：device 取步骤 1 返回的 biu_uid，不是随机 UUID。
        String device = session.extra("biuUid");
        if (device.isEmpty()) {
            device = java.util.UUID.randomUUID().toString().replace("-", "");
        }
        query.put("device", device);
        query.put("action_code", action);
        // XR [123]：action_finish_channel 取传入渠道，空则 'other'。
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        query.put("action_finish_channel", channel);
        query.put("time", String.valueOf(System.currentTimeMillis() / 1000));
        query.put("sign", trueplaySign(query, site, siteKey));
        StringBuilder qs = new StringBuilder();
        for (Map.Entry<String, String> entry : query.entrySet()) {
            if (qs.length() > 0) {
                qs.append('&');
            }
            qs.append(URLEncoder.encode(entry.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        String submitUrl = channelId.isEmpty()
                ? tableUrl(appId, "submit", 0, "https://center.trueplay.cn/mGame/userAction/")
                : "https://center.trueplay.cn/mGame/userAction/" + channelId;
        // XR 注册表 submit method='GET'（mod 曾用 POST 发查询串）；[114] 段头 accept-charset。
        Map<String, String> getHeaders = new LinkedHashMap<>(headers);
        getHeaders.put("accept-charset", "UTF-8");
        String resp = request("GET", submitUrl + "?" + qs, null, getHeaders);
        // XR [124]：result===0 且 data.result===0 且 data.data.code==='10000' 才算成功。
        boolean ok = isTrueplaySubmitOk(resp);
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** XR [124]：顶层 result、data.result 均为数字 0，且 data.data.code 为字符串 '10000'。 */
    private static boolean isTrueplaySubmitOk(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        try {
            JSONObject r = new JSONObject(resp);
            if (r.optInt("result", -1) != 0) {
                return false;
            }
            JSONObject d = r.optJSONObject("data");
            if (d == null || d.optInt("result", -1) != 0) {
                return false;
            }
            JSONObject dd = d.optJSONObject("data");
            return dd != null && "10000".equals(dd.optString("code", ""));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** trueplay 签名：排序 k=v&amp; 拼接，md5(site + 串 + siteKey) 小写。 */
    private static String trueplaySign(Map<String, String> body, String site, String siteKey) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String key : new java.util.TreeSet<>(body.keySet())) {
            if ("sign".equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            String value = body.get(key);
            sb.append(key).append('=').append(value == null ? "" : value);
        }
        return md5(site + sb + siteKey).toLowerCase();
    }

    /** igame58（货柜消消消等）：GET getOpenId 换 openid → POST ali/action/submit。 */
    private static Session loginIgame58(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginUrl = tableUrl(appId, "login", 0, "");
        if (loginUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#igame58 静态表缺少登录 URL");
            return null;
        }
        String umid = MiniGameTaskTable.param(appId, "umid");
        // XR [177]：channel/platform/umid 是请求头（channel 固定 zhifubao、platform 固定字符串 '1'、
        // umid 取登录时表里的值），不是 URL 查询串；查询串只有 code。
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("channel", "zhifubao");
        loginHeaders.put("platform", "1");
        if (!umid.isEmpty()) {
            loginHeaders.put("umid", umid);
        }
        String query = "?code=" + URLEncoder.encode(authCode, "UTF-8");
        // XR 注册表 login method='GET'（mod 曾用 POST 发查询串）。
        String loginResp = request("GET", loginUrl + query, null, loginHeaders);
        // XR [179]：code===200（数字）才取 data.open_id。
        String openId = findString(loginResp, "open_id", "openid", "openId");
        if (!isCode200(loginResp) || openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#igame58 未取到 openid", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.extra.put("umid", umid);
        return session;
    }

    private static boolean submitIgame58(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String submitUrl = tableUrl(appId, "submit", 0, "");
        if (submitUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#igame58 静态表缺少提交 URL");
            return false;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        // XR [181]：device 为空对象（发 "{}"）、openid 取登录标识、usertag 空串、uuid 为标准带连字符
        // UUID、versioncode 固定字符串 '20'。
        // XR 厂商级 buildHeader [177]（channel/platform/umid）登录与上报都带，
        // 上报头 [181] 是在此基础上叠加；mod 此前只给登录带，上报缺 platform 被服务端拒
        // （消消来解压 2026-12-12 实测 Missing request header 'platform'）。
        jsonHeaders.put("channel", "zhifubao");
        jsonHeaders.put("platform", "1");
        String umid = session.extra("umid");
        if (umid != null && !umid.isEmpty()) {
            jsonHeaders.put("umid", umid);
        }
        jsonHeaders.put("device", "{}");
        jsonHeaders.put("openid", session.openId);
        jsonHeaders.put("usertag", "");
        jsonHeaders.put("uuid", java.util.UUID.randomUUID().toString());
        jsonHeaders.put("versioncode", "20");
        // XR [180]：上报体只有 actionCode 与 actionFinishChannel（与游戏中心同口径，false）。
        String resp = post(submitUrl, igame58SubmitBody(action, meta.channel, false, session.extra("umid")), jsonHeaders);
        // XR [182]：code===200（数字）才算成功。
        boolean ok = isCode200(resp);
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * soulgame（超元火柴人）：ThreeLogin 换 userId → alipay_qg_report_game_action。
     * 签名 oa[26]：{@code md5("S1G20A4I" + 排序后各值拼接).toUpperCase()}，排除 sig/ext。
     */
    private static Session loginSoulgame(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginUrl = tableUrl(appId, "login", 0, "");
        if (loginUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#soulgame 静态表缺少登录 URL");
            return null;
        }
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        String deviceId = md5(java.util.UUID.randomUUID().toString().replace("-", ""));
        Map<String, String> login = new LinkedHashMap<>();
        login.put("appkey", meta.appKey);
        login.put("channel", "zhifubao");
        login.put("device_id", deviceId);
        login.put("distinct_id", deviceId);
        login.put("logintype", "qg_alipay");
        login.put("openid", "");
        login.put("token", authCode);
        login.put("ext", "");
        login.put("client_ver", "1.0.0");
        login.put("client_type", "4");
        login.put("sdkLogin", "1");
        login.put("sig", soulgameSig(login));
        String loginResp = postForm(loginUrl, login, formHeaders);
        // XR [165]：code==2000 时取 data.cid（响应无 userId/user_id/uid 键）
        String userId = "";
        try {
            JSONObject jo = new JSONObject(loginResp);
            if (jo.optInt("code", -1) == 2000) {
                JSONObject data = jo.optJSONObject("data");
                if (data != null) {
                    userId = data.optString("cid", "");
                }
            }
        } catch (Throwable ignored) {
        }
        if (userId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#soulgame 未取到 userId", loginResp);
            return null;
        }
        Session session = new Session();
        session.userId = userId;
        return session;
    }

    private static boolean submitSoulgame(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String submitUrl = tableUrl(appId, "submit", 0, "");
        if (submitUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#soulgame 静态表缺少提交 URL");
            return false;
        }
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        Map<String, String> report = new LinkedHashMap<>();
        report.put("userId", session.userId);
        report.put("openId", "");
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        report.put("action_finish_date", new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                java.util.Locale.CHINA).format(new java.util.Date()));
        report.put("out_biz_no", "");
        report.put("sig", soulgameSig(report));
        String resp = postForm(submitUrl, report, formHeaders);
        // XR [167]：只看 code，code==2000 即成功（响应无 success 字段）
        boolean ok = false;
        try {
            ok = new JSONObject(resp).optInt("code", -1) == 2000;
        } catch (Throwable ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** soulgame 签名：常量前缀 + 排序后各值（排除 sig/ext），md5 后转大写。 */
    private static String soulgameSig(Map<String, String> body) throws Exception {
        StringBuilder sb = new StringBuilder("S1G20A4I");
        for (String key : new java.util.TreeSet<>(body.keySet())) {
            if ("sig".equals(key) || "ext".equals(key)) {
                continue;
            }
            String value = body.get(key);
            sb.append(value == null ? "" : value);
        }
        return md5(sb.toString()).toUpperCase();
    }

    /**
     * qxygame（疯狂旋转模拟器/萌萌闯关达人）：URL 由 GameTask.js 的拼接公式复现，
     * {@code <base><gameId>GetUserId.php} 换 userId → {@code <base><gameId>UpTask.php}。
     * 基础域名（loginUrl/submitUrl）与 gameId 均取自静态表（表值兜底）。
     */
    private static Session loginQxygame(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String base = tableUrl(appId, "login", 0, "https://qxygame.zhangle.fun/");
        if (gameId.isEmpty() || base.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#qxygame 静态表缺少 gameId/登录域名");
            return null;
        }
        if (!base.endsWith("/")) {
            base += "/";
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        JSONObject login = new JSONObject();
        login.put("code", authCode);
        String loginResp = post(base + gameId + "GetUserId.php", login.toString(), jsonHeaders);
        String userId = findString(loginResp, "userId", "uid", "user_id", "uuid", "openid", "open_id", "data");
        if (userId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#qxygame 未取到 userId", loginResp);
            return null;
        }
        Session session = new Session();
        session.userId = userId;
        session.extra.put("gameId", gameId);
        return session;
    }

    private static boolean submitQxygame(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String gameId = session.extra("gameId");
        String submitBase = tableUrl(appId, "submit", 0, "https://qxygame.zhangle.fun/");
        if (submitBase.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#qxygame 静态表缺少提交域名");
            return false;
        }
        if (!submitBase.endsWith("/")) {
            submitBase += "/";
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String alipayUserId = ApplicationHook.getUserId();
        if (alipayUserId == null || alipayUserId.isEmpty()) {
            alipayUserId = UserIdMap.getCurrentUid();
        }
        JSONObject report = new JSONObject();
        report.put("action_finish_date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                Locale.CHINA).format(new Date()));
        // XR [198]：uuid 每次新随机（uuid()），不是登录取回的 userId。
        report.put("uuid", java.util.UUID.randomUUID().toString());
        report.put("alipay_user_id", alipayUserId == null ? "" : alipayUserId);
        report.put("action_code", action);
        report.put("channel", meta.channel);
        String resp = post(submitBase + gameId + "UpTask.php", report.toString(), jsonHeaders);
        boolean ok = resp.contains("\"code\":0") || resp.contains("\"success\":true");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * mihuangame（赵云与阿斗）：user/login 取 authentication →
     * alipay/submit 上报 action_code（token 放请求头 authentication）。
     */
    private static Session loginMihuangame(Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginUrl = MiniGameTaskTable.param(appId, "loginUrl");
        String channelAppId = MiniGameTaskTable.param(appId, "channelAppId");
        if (loginUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#mihuangame 静态表缺少 loginUrl");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post(loginUrl, mihuangameLoginBody(authCode, channelAppId), jsonHeaders);
        String token = findString(loginResp, "authentication");
        if (token.isEmpty() || !isCodeZero(loginResp)) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#mihuangame 未取到 authentication", loginResp);
            return null;
        }
        Session session = new Session();
        session.token = token;
        return session;
    }

    private static boolean submitMihuangame(Session session, Meta meta, String appId, String action,
                                            Map<String, String> headers) throws Exception {
        String submitUrl = MiniGameTaskTable.param(appId, "submitUrl");
        if (submitUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#mihuangame 静态表缺少 submitUrl");
            return false;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        Map<String, String> submitHeaders = new LinkedHashMap<>(jsonHeaders);
        submitHeaders.put("authentication", session.token);
        String resp;
        boolean ok;
        if (submitUrl.contains("/alipay/point")) {
            // point 端点（躺平发育/猛鬼宿舍）：XR [248] event 体，成功判定 code 0（XR [250]）
            resp = post(submitUrl, mihuangamePointBody(action, meta.channel), submitHeaders);
            ok = isCodeZero(resp);
        } else {
            resp = post(submitUrl, mihuangameSubmitBody(action, meta.channel,
                    System.currentTimeMillis()), submitHeaders);
            String trimmed = resp == null ? "" : resp.trim();
            ok = trimmed.isEmpty() || trimmed.equals("{}") || trimmed.contains("\"code\":0");
        }
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * tuyoo（三国冰河时代/次神：光之觉醒）：只做厂商登录，不做行为上报。
     * 该 SDK 无「厂商→平台」的行为上报接口，进度只在游戏自身 biLog/WebSocket 内。
     */
    private static boolean loginTuyoo(Meta meta, String appId, String authCode,
                                      Map<String, String> headers) throws Exception {
        String loginUrl = MiniGameTaskTable.param(appId, "loginUrl");
        String sdkAppId = MiniGameTaskTable.param(appId, "sdkAppId");
        if (loginUrl.isEmpty() || sdkAppId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#tuyoo 静态表缺少 loginUrl/sdkAppId");
            return false;
        }
        String clientId = MiniGameTaskTable.param(appId, "clientId");
        if (clientId.isEmpty()) {
            clientId = "H5_5.0_tyGuest,tyAccount.alipay.0-hall" + sdkAppId + ".aliminigame";
        }
        String deviceId = randomHex(32).toUpperCase(Locale.ROOT);
        JSONObject sceneParam = new JSONObject();
        sceneParam.put("channel", meta.channel);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ali_appId", appId);
        params.put("ali_authcode", authCode);
        params.put("appId", sdkAppId);
        params.put("gameId", sdkAppId);
        params.put("clientId", clientId);
        params.put("snsId", "ali.cn.minigame:" + authCode);
        params.put("uuid", deviceId);
        params.put("original_deviceid", deviceId);
        params.put("osName", "Android");
        params.put("os_version", Build.VERSION.RELEASE);
        params.put("phone_model", Build.MODEL);
        params.put("k1", "v1");
        params.put("sdk_device_brand", Build.BRAND);
        params.put("sdk_origin_device_level_info", "high");
        params.put("sdk_session_id", randomHex(32).toUpperCase(Locale.ROOT));
        params.put("sdk_login_track_id", randomHex(32).toUpperCase(Locale.ROOT));
        params.put("scene_param", Base64.encodeToString(
                sceneParam.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        String resp = postForm(loginUrl, params, headers);
        boolean ok = resp.contains("\"code\":0") || resp.contains("authorCode");
        if (ok) {
            AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#tuyoo 结果=" + "成功");
        } else {
            vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#tuyoo 结果=" + "失败", resp);
        }
        return ok;
    }

    /**
     * yxmys（英雄没有闪）：gzyxnetwork SDK 的 quickAppEnter 登录（js_code 为支付宝授权码）。
     * 进游/登录上报走 ca=game_login_report，无通关类上报接口。
     */
    private static boolean loginYxmys(Meta meta, String appId, String authCode,
                                      Map<String, String> headers) throws Exception {
        String loginUrl = MiniGameTaskTable.param(appId, "loginUrl");
        String cgameId = MiniGameTaskTable.param(appId, "cgame_id");
        if (loginUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#yxmys 静态表缺少 loginUrl");
            return false;
        }
        JSONObject wxParam = new JSONObject();
        wxParam.put("channel", meta.channel);
        Map<String, String> params = new LinkedHashMap<>();
        if (!cgameId.isEmpty()) {
            params.put("c_game_id", cgameId);
        }
        params.put("guid", UUID.randomUUID().toString());
        params.put("js_code", authCode);
        params.put("wx_param", wxParam.toString());
        String resp = postForm(loginUrl, params, headers);
        boolean ok = resp.contains("\"code\":1") || resp.contains("app_ext");
        if (ok) {
            AntGameLog.runtime("游戏任务🎮厂商登录[" + meta.name + "]#yxmys 结果=" + "成功");
        } else {
            vendorFailure("游戏任务🎮厂商登录[" + meta.name + "]#yxmys 结果=" + "失败", resp);
        }
        return ok;
    }

    /** dianli100（农场对对碰）：farm/openid 登录 → farm/action/report，上报重新取 authCode。 */
    private static Session loginDianli100(Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String base = tableUrl(appId, "login", 0, "https://alifunc.dianli100.com/majiang/alipay/")
                + (gameId.isEmpty() ? "farm" : gameId);
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        JSONObject login = new JSONObject();
        login.put("authCode", authCode);
        String loginResp = post(base + "/openid", login.toString(), jsonHeaders);
        // XR [265]：status === 1 才取 data，否则返回 null。
        String openId = findString(loginResp, "data");
        if (!"1".equals(findString(loginResp, "status")) || openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#dianli100 未取到 openid", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.extra.put("gameId", gameId);
        return session;
    }

    private static boolean submitDianli100(Session session, Meta meta, String appId, String action,
                                           Map<String, String> headers) throws Exception {
        // 每个动作上报都带一个刚生成的新 authCode，与登录时不同
        String reportCode = AuthCodeHelper.getAuthCode(appId);
        if (reportCode == null || reportCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#dianli100 上报取不到授权码");
            return false;
        }
        String gameId = session.extra("gameId");
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        JSONObject report = new JSONObject();
        report.put("authCode", reportCode);
        report.put("channel", meta.channel);
        report.put("actionCode", action);
        String submitBase = tableUrl(appId, "submit", 0, "https://alifunc.dianli100.com/majiang/alipay/")
                + (gameId.isEmpty() ? "farm" : gameId);
        String resp = post(submitBase + "/action/report", report.toString(), jsonHeaders);
        // 成功格式 {"code":200,"msg":"success","data":...}
        boolean ok = resp.contains("\"code\":200");
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "] dianli100 拒绝", resp);
        }
        return ok;
    }

    /**
     * d3games（森林环游记）：api/login 换 uid+token → ali/incrementgameaction/submit。
     * 签名 md5(按 key 排序拼接 k=v（无分隔符，排除 ver/sign/空值/"0" 值）+ appKey)，
     * 密钥即静态表 appKey（森林环游记=465d2fe840abb7bfdc2d69cf1f39be28）。
     */
    private static Session loginD3games(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String host = MiniGameTaskTable.param(appId, "reportHost");
        if (host.isEmpty()) {
            host = "api-slhyj.d3games.com";
        }
        String base = "https://" + host + "/api";
        String loginUrl = tableUrl(appId, "login", 0, base + "/login");
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        // 登录：body 是 JSON 字符串，但 content-type 为 form-urlencoded
        // XR [71] 底座 Ma：ver 取词条 protocolVersion（无则沿用旧值 2.0.1，如表外游戏农场趣找茺）；
        // appid 仅当 includeAppId 为真才发（美食奇遇记、森林环游记）。
        Map<String, String> loginParams = new LinkedHashMap<>();
        String ver = MiniGameTaskTable.param(appId, "protocolVersion");
        loginParams.put("ver", ver.isEmpty() ? "2.0.1" : ver);
        loginParams.put("gameid", gameId);
        if ("true".equalsIgnoreCase(MiniGameTaskTable.param(appId, "includeAppId"))) {
            loginParams.put("appid", appId);
        }
        loginParams.put("sign_type", "md5");
        loginParams.put("time_stamp", String.valueOf(System.currentTimeMillis() / 1000));
        loginParams.put("channel", meta.channel);
        // XR [334]：model/system 写死指纹，version 取宿主版本
        loginParams.put("model", "Xiaomi 2210132C");
        loginParams.put("version", alipayVersion());
        loginParams.put("system", "16");
        loginParams.put("platform", "Android");
        // XR [334]：shareuid 取词条 loginShareuid（无则数字 0；农场挪对对为 null），
        // scene 取词条 loginScene（无则 '0'；农场挪对对为字符串 'undefined'）。
        // null 不进签名参数（XR 的 ma 过滤掉 null；d3Sign 对 null 也跳过）。
        String shareuidParam = MiniGameTaskTable.param(appId, "loginShareuid");
        boolean shareuidNull = "null".equals(shareuidParam);
        if (!shareuidNull) {
            loginParams.put("shareuid", shareuidParam.isEmpty() ? "0" : shareuidParam);
        }
        String scene = MiniGameTaskTable.param(appId, "loginScene");
        loginParams.put("scene", scene.isEmpty() ? "0" : scene);
        loginParams.put("sharekey", "");
        loginParams.put("shareid", "0");
        loginParams.put("clue_token", "");
        loginParams.put("creative_id", "");
        loginParams.put("advertister_id", "");
        loginParams.put("request_id", "");
        loginParams.put("code", authCode);
        // XR [334]：launch_data/sdkversion/ip 按词条开关加。
        // launch_data 用定序字符串拼（org.json 不保证键序，签名依赖串内容）。
        if ("true".equalsIgnoreCase(MiniGameTaskTable.param(appId, "includeLaunchData"))) {
            loginParams.put("launch_data", "{\"query\":{\"channel\":"
                    + JSONObject.quote(meta.channel) + "},\"referrerInfo\":{}}");
        }
        if ("true".equalsIgnoreCase(MiniGameTaskTable.param(appId, "includeSdkVersion"))) {
            loginParams.put("sdkversion", alipayVersion());
        }
        if ("true".equalsIgnoreCase(MiniGameTaskTable.param(appId, "includeIp"))) {
            loginParams.put("ip", "1");
        }
        JSONObject login = new JSONObject();
        for (Map.Entry<String, String> entry : loginParams.entrySet()) {
            if ("shareuid".equals(entry.getKey())) {
                login.put(entry.getKey(), 0);
            } else {
                login.put(entry.getKey(), entry.getValue());
            }
        }
        if (shareuidNull) {
            login.put("shareuid", JSONObject.NULL);
        }
        login.put("sign", d3Sign(loginParams, meta.appKey));
        String loginResp = post(loginUrl, login.toString(), formHeaders);
        // XR [335]：code 严格等于字符串 '0' 才取整个 data。
        if (!isCodeZero(loginResp)) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#d3games 登录 code 非 0", loginResp);
            return null;
        }
        String uid = findString(loginResp, "uid");
        String openId = findString(loginResp, "openid");
        String token = findString(loginResp, "token");
        if (uid.isEmpty() || token.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#d3games 登录未取到 uid/token", loginResp);
            return null;
        }
        Session session = new Session();
        session.userId = uid;
        session.openId = openId;
        session.token = token;
        session.extra.put("host", host);
        session.extra.put("gameId", gameId);
        return session;
    }

    private static boolean submitD3games(Session session, Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String host = session.extra("host");
        String gameId = session.extra("gameId");
        String base = "https://" + host + "/api";
        String submitUrl = tableUrl(appId, "submit", 0, base + "/ali/incrementgameaction/submit");
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        // 上报：uid 是数字，openid 是支付宝 UID，time_stamp 单位秒
        // XR [71]/[337]：ver 与登录同取词条 protocolVersion；appid 仅当 includeAppId 为真才发。
        Map<String, String> reportParams = new LinkedHashMap<>();
        String ver = MiniGameTaskTable.param(appId, "protocolVersion");
        reportParams.put("ver", ver.isEmpty() ? "2.0.1" : ver);
        reportParams.put("gameid", gameId);
        if ("true".equalsIgnoreCase(MiniGameTaskTable.param(appId, "includeAppId"))) {
            reportParams.put("appid", appId);
        }
        reportParams.put("sign_type", "md5");
        reportParams.put("time_stamp", String.valueOf(System.currentTimeMillis() / 1000));
        reportParams.put("action_code", action);
        reportParams.put("action_finish_channel", meta.channel);
        reportParams.put("uid", session.userId);
        reportParams.put("openid", session.openId);
        reportParams.put("token", session.token);
        JSONObject report = new JSONObject();
        for (Map.Entry<String, String> entry : reportParams.entrySet()) {
            if ("uid".equals(entry.getKey())) {
                report.put(entry.getKey(), Long.parseLong(entry.getValue()));
            } else {
                report.put(entry.getKey(), entry.getValue());
            }
        }
        report.put("sign", d3Sign(reportParams, meta.appKey));
        String resp = post(submitUrl, report.toString(), formHeaders);
        // 成功格式 {"code":"0","msg":"成功","servertime":...}（code 是字符串）
        boolean ok = resp.contains("\"code\":\"0\"");
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** flysheeep：get_ali_token 换 token/openid → ali_submit_v3。 */
    private static Session loginFlysheep(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        JSONObject login = new JSONObject();
        login.put("appid", appId);
        login.put("token_type", 1);
        login.put("code", authCode);
        String loginResp = post(tableUrl(appId, "login", 0,
                "https://api.flysheeep.com/api/tapaway/get_ali_token"), login.toString(), jsonHeaders);
        // XR [256]：String(code) === '200' 才取 data.open_id；XR 不取 token/user_id。
        // isCode200 认数字 200 与字符串 "200"。
        String openId = findString(loginResp, "open_id", "openId");
        if (!isCode200(loginResp) || openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#flysheeep 登录未取到 openid", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        return session;
    }

    private static boolean submitFlysheep(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        JSONObject report = new JSONObject();
        report.put("appid", appId);
        report.put("openid", session.openId);
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        // XR [257]：上报体只有 appid/openid/action_code/action_finish_channel/biz_no，
        // 无 token、无 user_id。biz_no = openid_动作码_当前毫秒。
        report.put("biz_no", session.openId + "_" + action + "_" + System.currentTimeMillis());
        String resp = post(tableUrl(appId, "submit", 0,
                "https://api.flysheeep.com/api/ali/ali_submit_v3"), report.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optInt("code", -1) == 200;
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * tomato（时尚百货城）：initDevices → merge/v3/login/inland/zfbMiniGame 换 channelUserId
     * → init/platform/event/push。
     * 签名 md5(全部字段（除 sign）按 key 排序 k=v 用 & 连接（含空值，值不编码）+ secret)。
     */
    private static Session loginTomato(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String base = "https://ssbhc-minigame-sdk.tomatogames.com";
        String initUrl = tableUrl(appId, "login", 0, base + "/init/v2/sdk/initDevices");
        String secret = MiniGameTaskTable.param(appId, "secret");
        String uuid = deviceUuid();
        String gid = String.format(Locale.ROOT, "%010d-%d",
                (RANDOM.nextLong() & Long.MAX_VALUE) % 10000000000L, System.currentTimeMillis());
        // 设备/渠道基础字段（initDevices / login / push 共用）
        Map<String, String> base2 = tomatoBase2(appId, uuid, gid);
        // XR [133] 段头：{accept-charset: UTF-8, version: v3}，登录与上报两路都带。
        Map<String, String> tomatoHeaders = new LinkedHashMap<>(headers);
        tomatoHeaders.put("accept-charset", "UTF-8");
        tomatoHeaders.put("version", "v3");
        // 1) initDevices
        Map<String, String> initParams = new LinkedHashMap<>(base2);
        initParams.put("afContent", "");
        initParams.put("channelType", "1");
        initParams.put("extension", new JSONObject()
                .put("miniprogram", new JSONObject().put("zfb_uid", uuid)).toString());
        initParams.put("sign", tomatoSign(initParams, secret));
        String initResp = postForm(initUrl, initParams, tomatoHeaders);
        if (!initResp.contains("\"code\":\"1\"")) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#tomato initDevices 失败", initResp);
            return null;
        }
        // 2) zfbMiniGame 登录（extension 里塞 authCode）
        Map<String, String> loginParams = new LinkedHashMap<>(base2);
        loginParams.put("channelType", "1");
        loginParams.put("extSdkData", new JSONObject().put("source", new JSONObject()
                .put("platform", "my").put("ext", new JSONObject())).toString());
        loginParams.put("extension", new JSONObject().put("loginMode", "99")
                .put("extension", new JSONObject()
                        .put("miniprogram", new JSONObject().put("zfb_uid", uuid)))
                .put("code", authCode).toString());
        loginParams.put("method", "");
        loginParams.put("sign", tomatoSign(loginParams, secret));
        String loginResp = postForm(base + "/merge/v3/login/inland/zfbMiniGame", loginParams, tomatoHeaders);
        String channelUserId = findString(loginResp, "channelUserId");
        if (channelUserId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#tomato 登录未取到 channelUserId", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = channelUserId;
        session.extra.put("uuid", uuid);
        session.extra.put("gid", gid);
        return session;
    }

    private static boolean submitTomato(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String base = "https://ssbhc-minigame-sdk.tomatogames.com";
        String pushUrl = tableUrl(appId, "submit", 0, base + "/init/platform/event/push");
        String secret = MiniGameTaskTable.param(appId, "secret");
        String platformKey = MiniGameTaskTable.param(appId, "platformKey");
        // 登录时生成的 uuid/gid 要和 initDevices/login 用同一套，push 才能认
        Map<String, String> base2 = tomatoBase2(appId, session.extra("uuid"), session.extra("gid"));
        // 3) event/push（JSON 请求体；pushParams 是 JSON 字符串，openId=channelUserId）
        // XR [141]：isCustom=false（mod 曾写 true；反汇编 63: push_0 + 64: lnot）。
        String pushParams = new JSONObject()
                .put("eventId", action)
                .put("eventFinishChannel", meta.channel)
                .put("isCustom", false)
                .put("eventFinishDate", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                        .format(new Date()))
                .put("openId", session.openId)
                .toString();
        Map<String, String> pushSign = new LinkedHashMap<>(base2);
        pushSign.put("platformKey", platformKey);
        pushSign.put("platformType", "ali");
        pushSign.put("pushParams", pushParams);
        JSONObject push = new JSONObject();
        for (Map.Entry<String, String> entry : pushSign.entrySet()) {
            push.put(entry.getKey(), entry.getValue());
        }
        push.put("sign", tomatoSign(pushSign, secret));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        // XR [133] 段头：accept-charset + version=v3。
        jsonHeaders.put("accept-charset", "UTF-8");
        jsonHeaders.put("version", "v3");
        String resp = post(pushUrl, push.toString(), jsonHeaders);
        // 成功格式 {"code":"1","msg":"成功","data":null}（code 是字符串）
        boolean ok = resp.contains("\"code\":\"1\"");
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** tomato 设备/渠道基础字段（initDevices / login / push 共用；uuid/gid 登录时生成、会话里携带）。 */
    private static Map<String, String> tomatoBase2(String appId, String uuid, String gid) {
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String sdkChannel = MiniGameTaskTable.param(appId, "sdkChannel");
        String cid = MiniGameTaskTable.param(appId, "cid");
        Map<String, String> base2 = new LinkedHashMap<>();
        base2.put("advertisingId", uuid);
        base2.put("androidId", uuid);
        base2.put("channel", sdkChannel);
        base2.put("cid", cid);
        base2.put("device_no", uuid);
        base2.put("gameId", gameId);
        base2.put("gid", gid);
        base2.put("idfa", uuid);
        base2.put("idfv", uuid);
        base2.put("imei", uuid);
        base2.put("ip", "");
        base2.put("mac", "");
        // XR [134]：model 写死指纹
        base2.put("model", "Xiaomi 2210132C");
        base2.put("network_type", "4g");
        base2.put("oaid", uuid);
        base2.put("sdk_version", "1.0.0");
        base2.put("type", "0");
        base2.put("udid", alipayVersion());
        base2.put("version", "1.0.171");
        return base2;
    }

    /**
     * flourish（斗破苍穹）：QuickGame/login 换 openid/token → callMethod(incrementGameAction)。
     * 签名为变体 A：排除嵌套字段后按 key 排序，k=v 用 & 连接，末尾直拼 appKey 再 MD5。
     */
    private static Session loginFlourish(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginUrl = tableUrl(appId, "login", 0, "https://sdk.flourish-fs.com/QuickGame/login");
        String appKey = MiniGameTaskTable.param(appId, "appKey");
        if (appKey.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#flourish 缺 appKey（表 param），跳过");
            return null;
        }
        String userId = ApplicationHook.getUserId();
        if (userId == null || userId.isEmpty()) {
            userId = UserIdMap.getCurrentUid();
        }
        if (userId == null || userId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#flourish 未取到支付宝 UID，跳过");
            return null;
        }
        String launchOptions = new JSONObject().put("channel", meta.channel).toString();
        Map<String, String> loginParams = new LinkedHashMap<>();
        loginParams.put("c_id", "1");
        loginParams.put("game_id", "192");
        loginParams.put("game_version", "1.0.0");
        loginParams.put("sdk_version", "1.1.2");
        loginParams.put("agent_id", "1001");
        loginParams.put("site_id", "10001");
        loginParams.put("sdk_channel", "qg_alipay");
        loginParams.put("brand", "");
        // XR [319]：model 写死 'Xiaomi 2220232C'（注意与其它厂商的 2210132C 不同）
        loginParams.put("model", "Xiaomi 2220232C");
        loginParams.put("os_type", "android");
        loginParams.put("is_quick_game", "1");
        loginParams.put("device", "qg_" + md5(userId));
        loginParams.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        loginParams.put("timezone", "Asia/Shanghai");
        loginParams.put("utctime", "UTC+8");
        loginParams.put("launch_options", launchOptions);
        loginParams.put("channel_params", new JSONObject().put("code", authCode).toString());
        loginParams.put("sign", flourishSign(loginParams, appKey));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post(loginUrl, flourishJson(loginParams).toString(), jsonHeaders);
        String openId = findString(loginResp, "openid");
        String accessToken = findString(loginResp, "access_token");
        String refreshToken = findString(loginResp, "refresh_token");
        String uid = findString(loginResp, "uid");
        String uname = findString(loginResp, "uname");
        if (!loginResp.contains("\"code\":0") || openId.isEmpty() || accessToken.isEmpty() || uid.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#flourish 登录未取到 openid/token", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.accessToken = accessToken;
        session.userId = uid;
        session.extra.put("refreshToken", refreshToken);
        session.extra.put("uname", uname);
        // 上报复用登录参数（去掉 sign/launch_options 后补 token 再签名）
        session.params.putAll(loginParams);
        return session;
    }

    private static boolean submitFlourish(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String submitUrl = tableUrl(appId, "submit", 0, "https://sdk.flourish-fs.com/QuickGame/callMethod");
        String appKey = MiniGameTaskTable.param(appId, "appKey");
        JSONObject event = new JSONObject();
        event.put("launch_options", new JSONObject().put("channel", meta.channel));
        event.put("event", "alipay_game_action");
        event.put("role_id", "21045803606873136");
        event.put("role_name", "铁匠铺霜归墟");
        event.put("power", "1669");
        event.put("action_code", action);
        event.put("level", 1);
        event.put("server_id", "4900108");
        event.put("server_name", "冰爽一区70服");
        event.put("role_level", 1);
        event.put("combat_power", "1669");

        Map<String, String> reportParams = new LinkedHashMap<>(session.params);
        reportParams.remove("sign");
        reportParams.remove("launch_options");
        reportParams.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        reportParams.put("access_token", session.accessToken);
        reportParams.put("refresh_token", session.extra("refreshToken"));
        reportParams.put("openid", session.openId);
        reportParams.put("uid", session.userId);
        reportParams.put("uname", session.extra("uname"));
        reportParams.put("method", "incrementGameAction");
        reportParams.put("channel_params", event.toString());
        reportParams.put("sign", flourishSign(reportParams, appKey));
        Map<String, String> reportHeaders = baseHeaders(meta, appId);
        reportHeaders.put("content-type", "application/json; charset=utf-8");
        String resp = post(submitUrl, flourishJson(reportParams).toString(), reportHeaders);
        boolean ok = resp.contains("\"code\":0");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * devourad 协议登录（任务列表与游戏中心共用）：MD5(appid + secret + code) 换 open_id。
     * secretField=true 时登录体额外携带 secret（游戏中心口径），否则不带（任务列表口径）。
     * 返回登录响应原文，由调用方判定成功与取字段。
     */
    public static String devouradLogin(String appId, String secret, String authCode,
                                       Map<String, String> headers, boolean secretField) throws Exception {
        String loginUrl = tableUrl(appId, "login", 0, "https://api.devourad.com/alipay/gameLogin");
        JSONObject login = new JSONObject();
        login.put("appid", appId);
        if (secretField) {
            login.put("secret", secret);
        }
        login.put("code", authCode);
        login.put("sign", md5(appId + secret + authCode));
        // XR [326]：方法取应用词条的 requestMethod（智商乐消消 POST、倒水杯 GET）。
        if ("GET".equalsIgnoreCase(MiniGameTaskTable.param(appId, "requestMethod"))) {
            return request("GET", loginUrl + "?" + jsonToQuery(login), null, headers);
        }
        return post(loginUrl, login.toString(), headers);
    }

    /** JSONObject 各字段 URL 编码后拼成查询串（GET 提交用）。 */
    private static String jsonToQuery(JSONObject obj) throws Exception {
        StringBuilder qs = new StringBuilder();
        java.util.Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (qs.length() > 0) {
                qs.append('&');
            }
            qs.append(URLEncoder.encode(k, "UTF-8")).append('=')
                    .append(URLEncoder.encode(String.valueOf(obj.get(k)), "UTF-8"));
        }
        return qs.toString();
    }

    /**
     * devourad 协议单次行为上报（任务列表与游戏中心共用）：
     * 签名 MD5(appid + secret + action + channel + outBizNo + openId)。
     * 返回上报响应原文，由调用方判定成功。
     */
    public static String devouradSubmit(String appId, String secret, String channel, String action,
                                        String openId, Map<String, String> headers) throws Exception {
        String submitUrl = tableUrl(appId, "submit", 0, "https://api.devourad.com/alipay/gameReport");
        // XR [324]/[325]：智商乐消消流水号 = md5(新随机 UUID)；倒水杯 = open_id + 当前毫秒（不 MD5）。
        String outBizNo;
        if ("openIdTime".equals(MiniGameTaskTable.param(appId, "outBizNoMode"))) {
            outBizNo = openId + System.currentTimeMillis();
        } else {
            outBizNo = md5(UUID.randomUUID().toString());
        }
        JSONObject report = new JSONObject();
        report.put("appid", appId);
        report.put("action_code", action);
        report.put("action_finish_channel", channel);
        report.put("open_id", openId);
        report.put("out_biz_no", outBizNo);
        report.put("sign", md5(appId + secret + action + channel + outBizNo + openId));
        // XR [329]：方法取应用词条的 requestMethod（智商乐消消 POST、倒水杯 GET）。
        if ("GET".equalsIgnoreCase(MiniGameTaskTable.param(appId, "requestMethod"))) {
            return request("GET", submitUrl + "?" + jsonToQuery(report), null, headers);
        }
        return post(submitUrl, report.toString(), headers);
    }

    /** devourad：alipay/gameLogin → gameReport，MD5(appid + appSecret + 参数直拼)。 */
    private static Session loginDevourad(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String secret = MiniGameTaskTable.param(appId, "appKey");
        if (secret.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#devourad 缺 appKey（表 param），跳过");
            return null;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = devouradLogin(appId, secret, authCode, jsonHeaders, false);
        String openId = findString(loginResp, "open_id", "openid");
        if (openId.isEmpty() || !loginResp.contains("\"code\":1")) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#devourad 登录失败", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        return session;
    }

    private static boolean submitDevourad(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String secret = MiniGameTaskTable.param(appId, "appKey");
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String resp = devouradSubmit(appId, secret, meta.channel, action, session.openId, jsonHeaders);
        boolean ok = resp.contains("\"code\":1");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** microfun（浪漫餐厅）：getDeviceInfo 换 openid → uploadActionNew，无签名。
     *  XR [190]：登录只有授权码，方法 GET（code 随查询串），无 POST 回退。 */
    private static Session loginMicrofun(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String path = MiniGameTaskTable.param(appId, "path");
        if (path.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#microfun 缺 path（表 param），跳过");
            return null;
        }
        String loginUrl = tableUrl(appId, "login", 0,
                "https://xyx-txeo.cliapi.microfun.cn/zhifubao/getDeviceInfo/" + path);
        // XR [190]：登录只有授权码，方法 GET（code 随查询串），无 POST 回退。
        String loginResp = "";
        String openId = "";
        if ("GET".equalsIgnoreCase(MiniGameTaskTable.param(appId, "loginMethod"))) {
            String sep = loginUrl.contains("?") ? "&" : "?";
            try {
                loginResp = request("GET", loginUrl + sep + "code="
                        + URLEncoder.encode(authCode, "UTF-8"), null, headers);
                openId = findString(loginResp, "openid", "open_id");
            } catch (Throwable t) {
                AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#microfun GET 登录异常: " + t);
            }
        }
        if (openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#microfun 登录未取到 openid", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.extra.put("path", path);
        return session;
    }

    private static boolean submitMicrofun(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String path = session.extra("path");
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://xyx-txeo.cliapi.microfun.cn/zhifubao/uploadActionNew/" + path);
        Map<String, String> report = new LinkedHashMap<>();
        report.put("action_finish_date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        report.put("open_id", session.openId);
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        String resp = postForm(submitUrl, report, headers);
        boolean ok = resp.contains("\"code\":\"10000\"");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /**
     * v3 登录信封（XR GameTask.js fn145 原样）：{version:3, versionApp, platformType:'alipay',
     * appid, gid, t, message:{version:3, versionApp, type:'alipay', code, gid, idx:0,
     * launchOptions, systemInfo, stored_part, hostName, res:{code}}}。qufang 与 aslk2018
     * （gamesapi2）共用同一套登录信封，区别只在 hostName 里的 login/game_factory host 与登录 URL。
     * 0.1871①：versionApp / eventHost 为空时不发该字段（XR 里它们读表词条的 clientVersion /
     * eventHost，词条没有时该字段就是 undefined，JSON 序列化时丢掉）；调用方负责按表取值，
     * 这里不补任何默认值。
     * 0.1872：gid 为空时不发该字段；非空时外层（与 appid 并列）与 message 内（与 code/idx
     * 并列）两处都发——厂商登录明确要求 gid（16:10 与 17:32 两次 "Gid field is required"，
     * 14:47 含 gid 的旧简单体登录成功），登录无签名，加字段无签名风险。qufang 调用方传 ""，
     * 体一字不变。
     * 0.1873：gid 拆成外层 gidOuter 与 message 内 gidMessage 两个参数（热配置
     * gamesapi2.login.gid 可指定只发一处：top/message/both/omit；编译默认 both，
     * 与 0.1872 一字相同）。qufang 调用方两个都传 ""。
     */
    private static JSONObject buildV3LoginEnvelope(String appId, String versionApp, String authCode,
                                                   String channel, String loginHost, String reportHost,
                                                   String eventHost, String gidOuter, String gidMessage) throws Exception {
        JSONObject systemInfo = new JSONObject();
        systemInfo.put("screenWidth", 1080);
        systemInfo.put("screenHeight", 2400);
        systemInfo.put("windowWidth", 411);
        systemInfo.put("windowHeight", 914);
        systemInfo.put("pixelRatio", 2.625);
        // XR [145]：model 与 system 是写死值（XR 全脚本 7 处同款指纹），不是真机取值。
        // mod 原来用 Build.MODEL / Build.VERSION.RELEASE，是移植走形；原样照抄 XR。
        systemInfo.put("model", "Xiaomi 2210132C");
        systemInfo.put("system", "16");
        // XR [145]：systemInfo 有 platform:'Android'（mod 曾缺这一项）。
        systemInfo.put("platform", "Android");
        systemInfo.put("version", alipayVersion());
        systemInfo.put("language", "zh-Hans");
        systemInfo.put("isIphoneXSeries", false);
        JSONObject launchOptions = new JSONObject();
        launchOptions.put("path", "");
        launchOptions.put("query", new JSONObject().put("channel", channel));
        launchOptions.put("referrerInfo", new JSONObject());
        JSONObject hostName = new JSONObject();
        hostName.put("login", loginHost);
        hostName.put("game_factory", reportHost);
        if (eventHost != null && !eventHost.isEmpty()) {
            hostName.put("event", eventHost);
        }
        hostName.put("more_game", "moregame.qufang.top");
        hostName.put("static_resources_public", "static-resources-public.qufang.top");
        JSONObject message = new JSONObject();
        message.put("version", 3);
        if (versionApp != null && !versionApp.isEmpty()) {
            message.put("versionApp", versionApp);
        }
        message.put("type", "alipay");
        message.put("code", authCode);
        message.put("idx", 0);
        if (gidMessage != null && !gidMessage.isEmpty()) {
            message.put("gid", gidMessage);
        }
        message.put("launchOptions", launchOptions);
        message.put("systemInfo", systemInfo);
        message.put("stored_part", new JSONObject().put("part", new JSONObject().put("syncVersion", 0)));
        message.put("hostName", hostName);
        message.put("res", new JSONObject().put("code", authCode));
        JSONObject login = new JSONObject();
        login.put("version", 3);
        if (versionApp != null && !versionApp.isEmpty()) {
            login.put("versionApp", versionApp);
        }
        login.put("platformType", "alipay");
        login.put("appid", appId);
        if (gidOuter != null && !gidOuter.isEmpty()) {
            login.put("gid", gidOuter);
        }
        login.put("t", System.currentTimeMillis());
        login.put("message", message);
        return login;
    }

    /**
     * qufang（农场纸牌塔等）：account/login 换 uid/token → increment/basic。
     * signature = "v3_" + SHA1("qyqf-cocos" + "3" + appid + versionApp + uid + token + t + message)。
     */
    private static Session loginQufang(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginHost = MiniGameTaskTable.param(appId, "loginHost");
        if (loginHost.isEmpty()) {
            loginHost = "login-01.qufang.top";
        }
        String reportHost = MiniGameTaskTable.param(appId, "reportHost");
        if (reportHost.isEmpty()) {
            reportHost = "game-factory-jail-001.qufang.top";
        }
        String versionApp = MiniGameTaskTable.param(appId, "versionApp");
        if (versionApp.isEmpty()) {
            versionApp = "4.4.5";
        }
        // 0.1871①：eventHost 按表取值；mod 表目前没有 eventHost 参数，qufang 沿用
        // 一直在发的写死值（行为不变），aslk2018 不走这条路。
        String eventHost = MiniGameTaskTable.param(appId, "eventHost");
        if (eventHost.isEmpty()) {
            eventHost = "event-jail-001.qufang.top";
        }
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("content-type", "application/json; charset=utf-8");
        loginHeaders.put("qy-appid", appId);
        loginHeaders.put("qy-rid", UUID.randomUUID().toString());
        // 0.1872：qufang 登录不发 gid（传 ""），体与 0.1871 一字相同；gid 只给 gamesapi2。
        // 0.1873：外层与 message 内各传一个 ""，热配置不影响 qufang。
        JSONObject login = buildV3LoginEnvelope(appId, versionApp, authCode, meta.channel,
                loginHost, reportHost, eventHost, "", "");
        String loginUrl = tableUrl(appId, "login", 0, "https://" + loginHost + "/account/login");
        String loginResp = post(loginUrl, login.toString(), loginHeaders);
        String uid = findString(loginResp, "uid");
        String token = findString(loginResp, "token");
        if (!loginResp.contains("\"ok\":1") || uid.isEmpty() || token.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#qufang 登录未取到 uid/token", loginResp);
            return null;
        }
        Session session = new Session();
        session.userId = uid;
        session.token = token;
        // XR [146]：serverTimeOffset = 响应 d.server_time − 本地时间（毫秒）；上报 t 与
        // action_finish_time 都用现在 + 偏移（[147]）。无 server_time 时偏移为 0。
        long serverTime = 0;
        try {
            JSONObject lr = new JSONObject(loginResp);
            JSONObject d = lr.optJSONObject("d");
            if (d != null) {
                serverTime = d.optLong("server_time", 0);
            }
            if (serverTime == 0) {
                serverTime = lr.optLong("server_time", 0);
            }
        } catch (Throwable ignored) {
        }
        session.serverTimeOffset = serverTime > 0 ? serverTime - System.currentTimeMillis() : 0;
        session.extra.put("reportHost", reportHost);
        session.extra.put("versionApp", versionApp);
        return session;
    }

    private static boolean submitQufang(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String reportHost = session.extra("reportHost");
        String versionApp = session.extra("versionApp");
        String uid = session.userId;
        String token = session.token;
        // XR [147]：t 与 action_finish_time 都用现在 + serverTimeOffset（登录时算好）。
        long reportTs = System.currentTimeMillis() + session.serverTimeOffset;
        JSONObject actionMessage = new JSONObject();
        actionMessage.put("action_code", action);
        actionMessage.put("action_finish_channel", meta.channel);
        actionMessage.put("action_finish_time", reportTs);
        String signature = "v3_" + sha1("qyqf-cocos" + "3" + appId + versionApp
                + uid + token + reportTs + qufangMessage(actionMessage));
        JSONObject report = new JSONObject();
        report.put("version", 3);
        report.put("versionApp", versionApp);
        report.put("platformType", "alipay");
        report.put("appid", appId);
        report.put("uid", uid);
        report.put("token", token);
        report.put("t", reportTs);
        report.put("message", actionMessage);
        report.put("signature", signature);
        Map<String, String> reportHeaders = new LinkedHashMap<>(headers);
        reportHeaders.put("content-type", "application/json; charset=utf-8");
        reportHeaders.put("qy-appid", appId);
        reportHeaders.put("qy-rid", UUID.randomUUID().toString());
        reportHeaders.put("qy-uid", uid);
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://" + reportHost + "/platform_service/increment/basic");
        String resp = post(submitUrl, report.toString(), reportHeaders);
        boolean ok = resp.contains("\"ok\":1");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    /** qufang 的 message 签名串：key 字典序、过滤空值、值 URL 编码后用 & 连接。 */
    private static String qufangMessage(JSONObject message) throws Exception {
        JSONArray names = message.names();
        List<String> keys = new ArrayList<>();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                keys.add(names.optString(i));
            }
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            String value = message.optString(key);
            if (value.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=')
                    .append(URLEncoder.encode(value, "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    /**
     * qmhd87（四季物语）：openid → login → report，body 只有 eData。
     * eData = Base64(DES-ECB("cTawb7/c", PKCS#7(Base64(gzip(JSON)))))。
     */
    private static Session loginQmhd87(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String host = MiniGameTaskTable.param(appId, "reportHost");
        if (host.isEmpty()) {
            host = "game2-sjwy.qmhd87.com";
        }
        String channelCode = MiniGameTaskTable.param(appId, "channelCode");
        if (channelCode.isEmpty()) {
            channelCode = "PA0306";
        }
        String packageName = MiniGameTaskTable.param(appId, "packageName");
        if (packageName.isEmpty()) {
            packageName = "projectA";
        }
        String sdkVersion = MiniGameTaskTable.param(appId, "sdkVersion");
        if (sdkVersion.isEmpty()) {
            sdkVersion = "6.9.7";
        }
        String base = "https://" + host;
        long installId = System.currentTimeMillis();
        String did = "rc" + installId;
        String noise = String.valueOf(100000000 + RANDOM.nextInt(900000000));
        Map<String, String> openidHeaders = qmhdHeaders(headers, did, installId, noise,
                channelCode, packageName, sdkVersion);
        JSONObject openidBody = new JSONObject();
        openidBody.put("eData", qmhdEncrypt(new JSONObject().put("code", authCode).toString()));
        String openidResp = post(tableUrl(appId, "login", 0, base + "/api/v1/ap/openid/"),
                openidBody.toString(), openidHeaders);
        JSONObject openidJson = qmhdJson(openidResp);
        String openId = openidJson == null ? "" : findString(openidJson, "openid", "open_id");
        String token = openidJson == null ? ""
                : findString(openidJson, "token", "authorization", "accessToken", "access_token");
        if (openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#qmhd87 未取到 openid", openidResp);
            return null;
        }
        Map<String, String> loginHeaders = qmhdHeaders(headers, openId, installId, noise,
                channelCode, packageName, sdkVersion);
        if (!token.isEmpty()) {
            loginHeaders.put("authorization", "Bearer " + token);
        }
        JSONObject loginPlain = new JSONObject();
        loginPlain.put("type", 6);
        loginPlain.put("account", openId);
        loginPlain.put("extData", new JSONObject());
        JSONObject loginBody = new JSONObject();
        loginBody.put("eData", qmhdEncrypt(loginPlain.toString()));
        String loginResp = post(tableUrl(appId, "login", 1, base + "/api/v1/login/"),
                loginBody.toString(), loginHeaders);
        JSONObject loginJson = qmhdJson(loginResp);
        String loginToken = loginJson == null ? ""
                : findString(loginJson, "token", "authorization", "accessToken", "access_token");
        Session session = new Session();
        session.openId = openId;
        session.token = token;
        // 上报时请求头要和登录用同一套 installId/noise（签名里有），did 用 openId
        session.extra.put("loginToken", loginToken);
        session.extra.put("installId", String.valueOf(installId));
        session.extra.put("noise", noise);
        session.extra.put("host", host);
        session.extra.put("channelCode", channelCode);
        session.extra.put("packageName", packageName);
        session.extra.put("sdkVersion", sdkVersion);
        return session;
    }

    private static boolean submitQmhd87(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String host = session.extra("host");
        String channelCode = session.extra("channelCode");
        String packageName = session.extra("packageName");
        String sdkVersion = session.extra("sdkVersion");
        long installId = Long.parseLong(session.extra("installId"));
        String noise = session.extra("noise");
        String openId = session.openId;
        Map<String, String> reportHeaders = qmhdHeaders(headers, openId, installId, noise,
                channelCode, packageName, sdkVersion);
        String bearer = session.extra("loginToken").isEmpty() ? session.token : session.extra("loginToken");
        if (!bearer.isEmpty()) {
            reportHeaders.put("authorization", "Bearer " + bearer);
        }
        JSONObject reportPlain = new JSONObject();
        reportPlain.put("actionCode", action);
        reportPlain.put("actionFinishAt", System.currentTimeMillis() / 1000);
        reportPlain.put("actionFinishChannel", meta.channel);
        JSONObject reportBody = new JSONObject();
        reportBody.put("eData", qmhdEncrypt(reportPlain.toString()));
        String resp = post(tableUrl(appId, "submit", 0, "https://" + host + "/api/v1/ap/report/"),
                reportBody.toString(), reportHeaders);
        JSONObject json = qmhdJson(resp);
        boolean ok = json != null && json.optInt("code", -1) == 0;
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    private static Map<String, String> qmhdHeaders(Map<String, String> base, String did, long installId,
                                                   String noise, String channelCode, String packageName,
                                                   String sdkVersion) throws Exception {
        long timestamp = System.currentTimeMillis() / 1000;
        Map<String, String> headers = new LinkedHashMap<>(base);
        headers.put("accept-charset", "UTF-8");
        headers.put("accept", "*/*");
        headers.put("content-type", "application/json; charset=utf-8");
        headers.put("channel", channelCode);
        headers.put("did", did);
        headers.put("install-id", String.valueOf(installId));
        headers.put("lang", "");
        headers.put("noise", noise);
        headers.put("package-name", packageName);
        headers.put("plat", "android");
        headers.put("run-id", String.valueOf(installId));
        headers.put("timestamp", String.valueOf(timestamp));
        headers.put("version", sdkVersion);
        headers.put("sign", md5(channelCode + did + installId + noise + packageName
                + installId + timestamp + sdkVersion + "6KscZatA"));
        return headers;
    }

    /** qmhd87 响应解析：可能是明文 JSON，也可能是 {@code eData} 密文。 */
    private static JSONObject qmhdJson(String response) {
        if (response == null || response.isEmpty()) {
            return null;
        }
        try {
            JSONObject jo = new JSONObject(response);
            String encrypted = jo.optString("eData");
            return encrypted.isEmpty() ? jo : new JSONObject(qmhdDecrypt(encrypted));
        } catch (Throwable ignored) {
        }
        try {
            return new JSONObject(qmhdDecrypt(response));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final byte[] QMHD_DES_KEY = "cTawb7/c".getBytes(StandardCharsets.UTF_8);

    private static String qmhdEncrypt(String plain) throws Exception {
        String gzipBase64 = Base64.encodeToString(gzip(plain.getBytes(StandardCharsets.UTF_8)),
                Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("DES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(QMHD_DES_KEY, "DES"));
        return Base64.encodeToString(cipher.doFinal(gzipBase64.getBytes(StandardCharsets.UTF_8)),
                Base64.NO_WRAP);
    }

    private static String qmhdDecrypt(String data) throws Exception {
        Cipher cipher = Cipher.getInstance("DES/ECB/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(QMHD_DES_KEY, "DES"));
        byte[] inner = cipher.doFinal(Base64.decode(data, Base64.DEFAULT));
        String gzipBase64 = new String(inner, StandardCharsets.UTF_8).trim();
        return gunzip(Base64.decode(gzipBase64, Base64.DEFAULT));
    }

    // ---- 0.1934 GameTask 第 3 批：cygame666（指尖幻影） ----
    /**
     * cygame666 —— 指尖幻影（appId 2021000100675812）厂商适配器。
     *
     * <p>XR 证据（GameTask.js_5fcf3bb7.dis.txt，打印号，均经 map_fclosure.py 核对）：
     * 能力探测 [392]、登录 [393]（getServerInfo → Login → LoginGame）、上报 [394]、
     * 规范 JSON [77] Pa、签名+加密+收发 [79] Ra、POST 传输器 [78] Qa、请求头 [5] Q。
     * 注册表词条在 [418] 内：serverUrl https://zjhywx-server.cygame666.cn/bpd-tb/、
     * clientVersion '2.55.10'、actionCode 'zjhy_game_boci_every_3'、count 3。
     *
     * <p>失败日志脱敏：XR 的 Ra 失败日志会打出解密后完整响应与请求体原文（含 __token /
     * apiToken），本厂商的失败日志只记路径与失败原因，不记 token、不记请求体原文。
     * （request() 本身记密文请求体与密文响应，是全厂商共用的既有行为，不在本批动。）
     */
    private static final String CYGAME_SERVER_URL = "https://zjhywx-server.cygame666.cn/bpd-tb/";
    private static final String CYGAME_CLIENT_VERSION = "2.55.10";
    /** 第 1 步静态密钥，硬编码在 [393] 里，不在注册表。 */
    private static final String CYGAME_STATIC_KEY = "arx7yv1c5x";
    /** 表行动作码；report() 传空时才用此值回落（上报体动作码取自表行，不写死）。 */
    private static final String CYGAME_DEFAULT_ACTION = "zjhy_game_boci_every_3";
    private static final byte[] CYGAME_SALTED_MAGIC = "Salted__".getBytes(StandardCharsets.US_ASCII);

    /** cygame666 请求头：baseHeaders 全套 + Qa 覆盖 content-type 为 application/json（XR [78]）。 */
    private static Map<String, String> cygameHeaders(Map<String, String> headers) {
        Map<String, String> h = new LinkedHashMap<>(headers);
        h.put("content-type", "application/json");
        return h;
    }

    /** JS 真值判定（供 isSucc / encrypt 门禁）：null、false、0、空串为假，其余为真。 */
    private static boolean cygameTruthy(Object v) {
        if (v == null || JSONObject.NULL.equals(v)) {
            return false;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue() != 0;
        }
        if (v instanceof String) {
            return !((String) v).isEmpty();
        }
        return true;
    }

    /**
     * 规范 JSON（XR [77] Pa）：键默认排序（UTF-16 码元字典序）、滤掉值为 undefined 的键、递归；
     * undefined 入参 → 'null'，null 值保留。Java 侧：null 引用键跳过，JSONObject.NULL 保留。
     */
    private static String cygameCanonicalJson(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof JSONObject) {
            JSONObject jo = (JSONObject) value;
            List<String> keys = new ArrayList<>();
            Iterator<String> it = jo.keys();
            while (it.hasNext()) {
                keys.add(it.next());
            }
            Collections.sort(keys);
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (String key : keys) {
                Object v = jo.opt(key);
                if (v == null) {
                    continue;
                }
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(JSONObject.quote(key)).append(':').append(cygameCanonicalJson(v));
            }
            sb.append('}');
            return sb.toString();
        }
        if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < arr.length(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(cygameCanonicalJson(arr.opt(i)));
            }
            sb.append(']');
            return sb.toString();
        }
        // org.json.JSONObject.valueToString 在 android-34 的 org.json 里不存在
        //（f345 工人 javap 核实），叶子值按其语义手写：字符串 quote，其余 toString。
        if (value == JSONObject.NULL) {
            return "null";
        }
        if (value instanceof String) {
            return JSONObject.quote((String) value);
        }
        return String.valueOf(value);
    }

    /** 32 位无符号数转 8 位小写 hex（不足补前导 0）。 */
    private static String cygameHex8(int x) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[8];
        for (int i = 7; i >= 0; i--) {
            out[i] = digits[x & 0xF];
            x >>>= 4;
        }
        return new String(out);
    }

    /**
     * 双哈希签名（XR [79] Ra）：H1 是标准 FNV-1a（初值 0x811C9DC5，素数 0x01000193）；
     * H2 初值 0x9E3779B9，每字节用刚更新过的 H1 的低 8 位喂入，乘数 0x85EBCA6B；
     * 终混 0x7FEB352D / 0x846CA68B；签名 = hex8((h1 ^ (h1 >>> 15))) + hex8((h2 ^ (h2 >>> 16)))，
     * 16 位小写 hex——注意 H1 用 >>> 15，H2 用 >>> 16。Java int 乘法本身就是 32 位回绕，
     * 与 Math.imul 一致；逐码元喂入（String.charAt 与 JS charCodeAt 同为 UTF-16 码元，
     * 含非 ASCII 时不要先转 UTF-8 字节）。
     */
    private static String cygameSign(String signInput) {
        int h1 = 0x811C9DC5;
        int h2 = 0x9E3779B9;
        for (int i = 0; i < signInput.length(); i++) {
            int b = signInput.charAt(i);
            h1 = (h1 ^ b) * 0x01000193;
            h2 = (h2 ^ (b + (h1 & 0xFF))) * 0x85EBCA6B;
        }
        h1 = (h1 ^ (h1 >>> 16)) * 0x7FEB352D;
        h2 = (h2 ^ (h2 >>> 16)) * 0x846CA68B;
        return cygameHex8(h1 ^ (h1 >>> 15)) + cygameHex8(h2 ^ (h2 >>> 16));
    }

    /**
     * MD5 版 EVP_BytesToKey（宿主 hi3 case 22/23 的 KDF）：D1=MD5(密码UTF-8+盐)，
     * Di=MD5(D_{i-1}+密码UTF-8+盐)，拼至 48 字节；key 前 32 字节、IV 后 16 字节。
     */
    private static byte[][] cygameEvpBytesToKey(String password, byte[] salt) throws Exception {
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        byte[] pw = password.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[48];
        byte[] prev = new byte[0];
        int filled = 0;
        while (filled < 48) {
            md5.reset();
            md5.update(prev);
            md5.update(pw);
            md5.update(salt);
            prev = md5.digest();
            int n = Math.min(prev.length, 48 - filled);
            System.arraycopy(prev, 0, out, filled, n);
            filled += n;
        }
        byte[] key = new byte[32];
        byte[] iv = new byte[16];
        System.arraycopy(out, 0, key, 0, 32);
        System.arraycopy(out, 32, iv, 0, 16);
        return new byte[][]{key, iv};
    }

    /**
     * OpenSSL 兼容加密（宿主 hi3 case 22）：AES/CBC/PKCS5Padding + MD5 EVP_BytesToKey，
     * 8 字节随机盐，线格式 Base64("Salted__"+盐+密文)（标准 Base64，带 padding）。
     * 失败返回 null（宿主同样返回 null）。
     */
    private static String cygameOpenSslEncrypt(String plain, String password) {
        if (plain == null || plain.isEmpty() || password == null || password.isEmpty()) {
            return null;
        }
        try {
            byte[] salt = new byte[8];
            new java.security.SecureRandom().nextBytes(salt);
            byte[][] kv = cygameEvpBytesToKey(password, salt);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(kv[0], "AES"),
                    new javax.crypto.spec.IvParameterSpec(kv[1]));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[8 + 8 + ct.length];
            System.arraycopy(CYGAME_SALTED_MAGIC, 0, out, 0, 8);
            System.arraycopy(salt, 0, out, 8, 8);
            System.arraycopy(ct, 0, out, 16, ct.length);
            return Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * OpenSSL 兼容解密（宿主 hi3 case 23）：只认 Salted__ 头，前 8 字节不符返回 null；
     * 解密失败同样返回 null。
     */
    private static String cygameOpenSslDecrypt(String base64, String password) {
        if (base64 == null || base64.isEmpty() || password == null || password.isEmpty()) {
            return null;
        }
        try {
            byte[] raw = Base64.decode(base64, Base64.DEFAULT);
            if (raw.length <= 16) {
                return null;
            }
            for (int i = 0; i < 8; i++) {
                if (raw[i] != CYGAME_SALTED_MAGIC[i]) {
                    return null;
                }
            }
            byte[] salt = new byte[8];
            byte[] ct = new byte[raw.length - 16];
            System.arraycopy(raw, 8, salt, 0, 8);
            System.arraycopy(raw, 16, ct, 0, ct.length);
            byte[][] kv = cygameEvpBytesToKey(password, salt);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(kv[0], "AES"),
                    new javax.crypto.spec.IvParameterSpec(kv[1]));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Ra 形态共用调用器（XR [79]）：体补 __appVer/__resVer 后算 __sign（签名字符串 =
     * (body.__token || apiCallSignKey) + '|' + Pa(body)，__sign 写入前算签名），再 OpenSSL
     * 加密整 JSON.stringify(body)，体是裸密文字符串（不是 JSON 包裹）；POST，
     * content-type: application/json，头用调用方传来的 baseHeaders；解密验真：
     * parsed.isSucc 真 → 返回 parsed.res（JSONObject 或 null），否则返回 null。
     * 加密密钥恒为 apiCallSignKey；签名密钥：体有 __token 时用它，否则用 apiCallSignKey。
     */
    private static JSONObject cygameRa(Session session, Meta meta, String appId, String path,
                                       JSONObject bodyObj, Map<String, String> headers) throws Exception {
        String apiCallSignKey = session.extra("cygameApiCallSignKey");
        String serverUrl = session.extra("cygameServerUrl");
        if (apiCallSignKey.isEmpty() || serverUrl.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Ra 缺会话字段，path=" + path);
            return null;
        }
        JSONObject body = new JSONObject();
        Iterator<String> it = bodyObj.keys();
        while (it.hasNext()) {
            String key = it.next();
            body.put(key, bodyObj.opt(key));
        }
        body.put("__appVer", session.extra("cygameAppVer"));
        body.put("__resVer", session.extra("cygameResVer"));
        String token = body.optString("__token", "");
        String signKey = token.isEmpty() ? apiCallSignKey : token;
        body.put("__sign", cygameSign(signKey + "|" + cygameCanonicalJson(body)));
        String cipherText = cygameOpenSslEncrypt(body.toString(), apiCallSignKey);
        if (cipherText == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Ra 加密失败，path=" + path);
            return null;
        }
        String resp = post(serverUrl + path, cipherText, cygameHeaders(headers));
        if (resp == null || resp.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Ra 无响应，path=" + path);
            return null;
        }
        String plain = cygameOpenSslDecrypt(resp.trim(), apiCallSignKey);
        if (plain == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Ra 解密失败，path=" + path);
            return null;
        }
        JSONObject parsed;
        try {
            parsed = new JSONObject(plain);
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Ra 响应不是 JSON，path=" + path);
            return null;
        }
        if (!cygameTruthy(parsed.opt("isSucc"))) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Ra 失败，path=" + path);
            return null;
        }
        Object res = parsed.opt("res");
        return res instanceof JSONObject ? (JSONObject) res : null;
    }

    /**
     * cygame666 登录（XR [393]，三步，任一步失败返回 null）：
     * ① POST {serverUrl}user/user/getServerInfo，体 {"data": openSslEncrypt(
     * JSON({"appVer":"2.55.10","platType":"ALiPay_QK"}), 'arx7yv1c5x')}；回包 outer.data
     * 解密后须 inner.encrypt 真且 inner.apiCallSignKey 真；取 apiCallSignKey / appVer
     * （缺省回落 clientVersion '2.55.10'）/ resVer（同上）/ url（缺省回落原 serverUrl，
     * 末尾斜杠归一化）。
     * ② AuthCodeHelper.getAuthCode(appId) 取授权码 → Ra 调 user/Login，体 {platUid: 码,
     * platType: 'ALiPay_QK', sign: '', token: 码, countryCode: ''}，须 res.sid 且 res.token。
     * ③ Ra 调 user/LoginGame，体 {sid, token, scene: 'no_from', vCode: '#N!zA2kD'}，
     * 取 res.__token 作 apiToken。
     */
    private static Session loginCygame666(Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        JSONObject plainObj = new JSONObject();
        plainObj.put("appVer", CYGAME_CLIENT_VERSION);
        plainObj.put("platType", "ALiPay_QK");
        String enc = cygameOpenSslEncrypt(plainObj.toString(), CYGAME_STATIC_KEY);
        if (enc == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 加密失败");
            return null;
        }
        JSONObject dataBody = new JSONObject();
        dataBody.put("data", enc);
        String resp = post(CYGAME_SERVER_URL + "user/user/getServerInfo",
                dataBody.toString(), cygameHeaders(headers));
        if (resp == null || resp.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 无响应");
            return null;
        }
        JSONObject outer;
        try {
            outer = new JSONObject(resp);
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 响应不是 JSON");
            return null;
        }
        String outerData = outer.optString("data", "");
        if (outerData.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 回包无 data");
            return null;
        }
        String innerStr = cygameOpenSslDecrypt(outerData, CYGAME_STATIC_KEY);
        if (innerStr == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 解密失败");
            return null;
        }
        JSONObject inner;
        try {
            inner = new JSONObject(innerStr);
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 内层不是 JSON");
            return null;
        }
        if (!cygameTruthy(inner.opt("encrypt"))) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 内层 encrypt 不真");
            return null;
        }
        String apiCallSignKey = inner.optString("apiCallSignKey", "");
        if (apiCallSignKey.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 getServerInfo 未下发 apiCallSignKey");
            return null;
        }
        String appVer = inner.optString("appVer", "");
        if (appVer.isEmpty()) {
            appVer = CYGAME_CLIENT_VERSION;
        }
        String resVer = inner.optString("resVer", "");
        if (resVer.isEmpty()) {
            resVer = CYGAME_CLIENT_VERSION;
        }
        String serverUrl = inner.optString("url", "");
        if (serverUrl.isEmpty()) {
            serverUrl = CYGAME_SERVER_URL;
        }
        serverUrl = serverUrl.replaceAll("/?$", "/");
        Session session = new Session();
        session.extra.put("cygameApiCallSignKey", apiCallSignKey);
        session.extra.put("cygameAppVer", appVer);
        session.extra.put("cygameResVer", resVer);
        session.extra.put("cygameServerUrl", serverUrl);

        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        JSONObject loginBody = new JSONObject();
        loginBody.put("platUid", authCode);
        loginBody.put("platType", "ALiPay_QK");
        loginBody.put("sign", "");
        loginBody.put("token", authCode);
        loginBody.put("countryCode", "");
        JSONObject loginRes = cygameRa(session, meta, appId, "user/Login", loginBody, headers);
        if (loginRes == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Login 失败");
            return null;
        }
        String sid = loginRes.optString("sid", "");
        String loginToken = loginRes.optString("token", "");
        if (sid.isEmpty() || loginToken.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 Login 未取到 sid/token");
            return null;
        }
        JSONObject gameBody = new JSONObject();
        gameBody.put("sid", sid);
        gameBody.put("token", loginToken);
        gameBody.put("scene", "no_from");
        gameBody.put("vCode", "#N!zA2kD");
        JSONObject gameRes = cygameRa(session, meta, appId, "user/LoginGame", gameBody, headers);
        if (gameRes == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 LoginGame 失败");
            return null;
        }
        String apiToken = gameRes.optString("__token", "");
        if (apiToken.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 LoginGame 未取到 __token");
            return null;
        }
        session.extra.put("cygameApiToken", apiToken);
        return session;
    }

    /**
     * cygame666 上报（XR [394]）：Ra 调 {serverUrl}alipay/SubmitGameAction，体
     * {__token: session.apiToken, actionCode, actionFinishChannel: channel}；
     * 成功判定在 Ra 内（解密后 isSucc 真且 res 非 null）。
     */
    private static boolean submitCygame666(Session session, Meta meta, String appId, String action,
                                           Map<String, String> headers) throws Exception {
        String actionCode = action;
        if (actionCode == null || actionCode.isEmpty()) {
            actionCode = CYGAME_DEFAULT_ACTION;
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#cygame666 动作码为空，用表内默认值回落");
        }
        JSONObject body = new JSONObject();
        body.put("__token", session.extra("cygameApiToken"));
        body.put("actionCode", actionCode);
        body.put("actionFinishChannel", meta.channel == null ? JSONObject.NULL : meta.channel);
        JSONObject res = cygameRa(session, meta, appId, "alipay/SubmitGameAction", body, headers);
        boolean ok = res != null;
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#" + actionCode + " 结果=失败", res == null ? "" : res.toString());
        }
        return ok;
    }

    /** lumosfun/gusspro（弓箭手对决）：MiniGameServer 登录 → mini-alipay event/submit。 */
    private static Session loginLumosfun(Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String loginHost = MiniGameTaskTable.param(appId, "loginHost");
        if (loginHost.isEmpty()) {
            loginHost = "azory.lumosfun.com:8525";
        }
        String loginBase = tableUrl(appId, "login", 0,
                "https://" + loginHost + "/MiniGameServer/minigame/login.do");
        String loginUrl = loginBase + (loginBase.contains("?") ? "&" : "?")
                + "userType=31&appId=" + URLEncoder.encode(appId, "UTF-8")
                + "&code=" + URLEncoder.encode(authCode, "UTF-8");
        String loginResp = request("GET", loginUrl, "", headers);
        String openId = findString(loginResp, "openId", "openid", "open_id");
        if (!loginResp.contains("\"code\":\"0\"") || openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#lumosfun 登录未取到 openId", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        return session;
    }

    private static boolean submitLumosfun(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String reportHost = MiniGameTaskTable.param(appId, "reportHost");
        if (reportHost.isEmpty()) {
            reportHost = "gjdz-zfb-def.gusspro.com:15087";
        }
        JSONObject report = new JSONObject();
        report.put("openId", session.openId);
        report.put("eventId", action);
        report.put("EventFinishChannel", meta.channel);
        report.put("AlipayUserId", "");
        report.put("EventFinishDate", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        report.put("OutBizNo", "SB_" + (System.currentTimeMillis() / 1000));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://" + reportHost + "/mini-alipay/event/submit");
        String resp = post(submitUrl, report.toString(), jsonHeaders);
        boolean ok = resp.contains("\"code\":\"0\"");
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败", resp);
        }
        return ok;
    }

    private static byte[] gzip(byte[] data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(data);
        }
        return out.toByteArray();
    }

    private static String gunzip(byte[] data) throws Exception {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int len;
            while ((len = in.read(buffer)) > 0) {
                out.write(buffer, 0, len);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String sha1(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        return hex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    /** flourish 请求体：数字字段保持 JSON number，其余保持字符串。 */
    private static JSONObject flourishJson(Map<String, String> params) throws Exception {
        JSONObject json = new JSONObject();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if ("c_id".equals(key) || "game_id".equals(key) || "agent_id".equals(key)
                    || "site_id".equals(key) || "is_quick_game".equals(key)) {
                json.put(key, Integer.parseInt(value));
            } else if ("timestamp".equals(key) || "uid".equals(key)) {
                json.put(key, Long.parseLong(value));
            } else {
                json.put(key, value);
            }
        }
        return json;
    }

    /** flourish 变体 A：嵌套 JSON 字符串整体不参与签名，空值字段仍保留。 */
    private static String flourishSign(Map<String, String> params, String appKey) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("sign".equals(key) || "channel_params".equals(key) || "launch_options".equals(key)
                    || "role_name".equals(key) || "server_name".equals(key) || "goods_name".equals(key)
                    || "extension".equals(key) || "event_params".equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=').append(params.get(key));
        }
        sb.append(appKey);
        return md5(sb.toString());
    }

    /**
     * raiyantway（占城大师，MiniGameServer 框架）：login.do 换 openId → reportGameAction。
     * 上报体为 ENCODE_DATA 加密：明文 {appId,openId,actionCode,actionFinishChannel,outBizNo,
     * actionFinishDate}（算法来自 GameTask.js 的 Ya 函数）。
     * 域名/端口与 userType 走 {@link MiniGameTaskTable} param（loginHost/userType），不硬编码。
     */
    private static Session loginRaiyantway(Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String host = MiniGameTaskTable.param(appId, "loginHost");
        if (host.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#raiyantway 缺 loginHost（表 param），跳过");
            return null;
        }
        String userType = MiniGameTaskTable.param(appId, "userType");
        if (userType.isEmpty()) {
            userType = "31";
        }
        String base = "https://" + host + "/MiniGameServer";
        // XR [208]/[212]：登录方法 GET，体 {userType:'31', appId, code}，JSON 串发在 GET 体里。
        // HttpURLConnection 不支持 GET 带体，改用 OkHttp（mod 已有依赖，见 ReadForestRpcCall），
        // 方法、字段、取值、体形态全部原样照 XR，不再走查询串近似。
        String loginUrl = tableUrl(appId, "login", 0, base + "/minigame/login.do");
        JSONObject body = new JSONObject();
        body.put("userType", userType);
        body.put("appId", appId);
        body.put("code", authCode);
        String loginResp = requestGetWithBody(loginUrl, body.toString(), headers);
        // XR [209]：String(code)==='0' 才取 openId，否则 null。
        String openId = "";
        try {
            JSONObject jo = new JSONObject(loginResp);
            if ("0".equals(String.valueOf(jo.opt("code")))) {
                openId = jo.optString("openId");
            }
        } catch (Throwable t) {
            // 非 JSON 响应：openId 留空，下方统一判失败。
        }
        if (openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#raiyantway 登录未取到 openId", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        session.extra.put("host", host);
        return session;
    }

    private static boolean submitRaiyantway(Session session, Meta meta, String appId, String action,
                                            Map<String, String> headers) throws Exception {
        String host = session.extra("host");
        String base = "https://" + host + "/MiniGameServer";
        String submitUrl = tableUrl(appId, "submit", 0, base + "/alipay/reportGameAction");
        String plain = raiyantwayPlainBody(appId, session.openId, action, meta.channel,
                UUID.randomUUID().toString());
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("ENCODE_DATA", raiyantwayEncode(plain));
        String resp = postForm(submitUrl, fields, headers);
        // 成功格式 {"code":"0","msg":"success","data":null}（code 是字符串）
        boolean ok = resp.contains("\"code\":\"0\"");
        if (!ok) {
            // 明文请求与原始响应只经长诊断进异常（框架脱敏截断），不进运行日志
            AntGameLog.failure("厂商上报[" + meta.name + "] raiyantway",
                    "POST " + AntGameLog.urlLabel(submitUrl), "VENDOR_REJECTED",
                    "厂商上报[" + meta.name + "]#" + action + " raiyantway 拒绝",
                    resp, "按调用方原流程跳过/重试，定论交调用方",
                    "明文请求=" + plain);
        }
        return ok;
    }

    /**
     * raiyantway ENCODE_DATA 加密（GameTask.js Ya 函数）：
     * UTF-8 字节 → 补零至 4 的倍数 → 逐字节 XOR 随机 4 字节 key → 密文拼接 key → base64。
     */
    public static String raiyantwayEncode(String plainJson) {
        byte[] data = plainJson.getBytes(StandardCharsets.UTF_8);
        int pad = (4 - data.length % 4) % 4;
        byte[] key = new byte[4];
        RANDOM.nextBytes(key);
        byte[] out = new byte[data.length + pad + 4];
        for (int i = 0; i < data.length + pad; i++) {
            // 补零段 0 ^ key = key，与显式补零后统一 XOR 等价
            byte b = i < data.length ? data[i] : 0;
            out[i] = (byte) (b ^ key[i % 4]);
        }
        System.arraycopy(key, 0, out, data.length + pad, 4);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    /** tomato 设备标识：androidId/idfa/oaid 等字段同值，进程内生成一次复用。 */
    private static String deviceUuid() {
        if (DEVICE_UUID == null) {
            DEVICE_UUID = java.util.UUID.randomUUID().toString();
        }
        return DEVICE_UUID;
    }

    private static volatile String DEVICE_UUID;

    private static String alipayVersion() {
        try {
            return ApplicationHook.getAlipayVersion().getVersionString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** d3games 签名：按 key 排序拼接 k=v（无分隔符，排除 ver/sign/空值/"0" 值），末尾追加密钥。 */
    private static String d3Sign(Map<String, String> params, String secret) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("ver".equals(key) || "sign".equals(key)) {
                continue;
            }
            String value = params.get(key);
            if (value == null || value.isEmpty() || "0".equals(value)) {
                continue;
            }
            sb.append(key).append('=').append(value);
        }
        sb.append(secret);
        return md5(sb.toString());
    }

    /** tomato 签名：全部字段（除 sign）按 key 排序 k=v 用 & 连接（含空值），末尾追加密钥。 */
    private static String tomatoSign(Map<String, String> params, String secret) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("sign".equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=').append(params.get(key));
        }
        sb.append(secret);
        return md5(sb.toString());
    }

    /**
     * shryou（城主别慌）签名器 [11] {@code fa}：键按 JS 默认字典序排（Java
     * {@code String.compareTo} 是 UTF-16 码元序，与 JS 默认排序一致），{@code 'sign'} 键排除，
     * {@code k=v} 用 {@code &} 连接，末尾直接拼接 {@code apiSecret}（无 {@code &} 分隔），再 MD5。
     * 值是 JS 拼接的十进制/字符串形态（数字用十进制原样拼）。
     */
    private static String shryouFa(JSONObject body, String apiSecret) throws Exception {
        List<String> keys = new ArrayList<>(body.length());
        Iterator<String> it = body.keys();
        while (it.hasNext()) {
            keys.add(it.next());
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("sign".equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            Object v = body.opt(key);
            String vs;
            if (v instanceof Number) {
                // 体里只有整数（ts 是毫秒 long）；JS 拼的是十进制形态
                vs = Long.toString(((Number) v).longValue());
            } else if (v == null || v == JSONObject.NULL) {
                vs = "null";
            } else {
                vs = String.valueOf(v);
            }
            sb.append(key).append('=').append(vs);
        }
        sb.append(apiSecret == null ? "" : apiSecret);
        return md5(sb.toString());
    }

    /**
     * shryou（城主别慌）加密请求器 [12] {@code ha(url, body, config)}：补毫秒 {@code ts} +
     * {@code api_v='v5'} + {@code sign}，整包 {@code lwEncrypt} 后 POST（体就是加密串原样，
     * {@code content-type: application/x-www-form-urlencoded}）；响应 {@code .data} 非空 →
     * {@code lwDecrypt} → {@code Number(code)===1} 才返回 {@code d}，否则 null。
     */
    private static JSONObject shryouHa(String url, JSONObject body, String lwPassword,
                                       String apiSecret, Map<String, String> headers) throws Exception {
        body.put("ts", System.currentTimeMillis());
        body.put("api_v", "v5");
        body.put("sign", shryouFa(body, apiSecret));
        String enc = LwCrypto.lwEncrypt(body.toString(), lwPassword);
        if (enc == null || enc.isEmpty()) {
            return null;
        }
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        String resp = post(url, enc, formHeaders);
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        JSONObject outer;
        try {
            outer = new JSONObject(resp);
        } catch (Throwable ignored) {
            return null;
        }
        String data = outer.optString("data", "");
        if (data.isEmpty()) {
            return null;
        }
        String plain = LwCrypto.lwDecrypt(data, lwPassword);
        if (plain == null || plain.isEmpty()) {
            return null;
        }
        JSONObject inner;
        try {
            inner = new JSONObject(plain);
        } catch (Throwable ignored) {
            return null;
        }
        // Number(code)===1：code 可能是数字 1 也可能是字符串 "1"，统一按字符串比
        if (!"1".equals(inner.optString("code", ""))) {
            return null;
        }
        return inner.optJSONObject("d");
    }

    /**
     * shryou（城主别慌）：三段登录链 [368]（UserReg → Auth → token）。
     * <p>第一段注册与第二段鉴权走 {@code ha()}（lwEncrypt 加密）；第三段换 token 是明文 JSON。
     * 会话 uid → {@code Session.userId}（{@code auth_token_info.uid}），
     * token → {@code Session.token}。
     */
    private static Session loginShryou(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String game = MiniGameTaskTable.param(appId, "game");
        String lwPassword = MiniGameTaskTable.param(appId, "lwPassword");
        String apiSecret = MiniGameTaskTable.param(appId, "apiSecret");
        String channel = meta.channel == null ? "" : meta.channel;

        // 第一段 注册 POST https://graph.llewan.com/v5/AliGame/UserReg
        JSONObject reg = new JSONObject();
        reg.put("referee_id", "");
        reg.put("source_id", 0);
        reg.put("share_id", "");
        reg.put("gdt_vid", "");
        reg.put("weixinadinfo", "");
        reg.put("platform", "android");
        reg.put("uniq_id", 0);
        reg.put("origin_uid", "");
        reg.put("origin_game", "");
        reg.put("ad_id", "");
        reg.put("clue_token", "");
        reg.put("clue_id", "");
        reg.put("creative_id", "");
        reg.put("from_switch", 0);
        reg.put("code", authCode);
        reg.put("channel", channel);
        reg.put("track_id", "");
        reg.put("ua", "");
        reg.put("enter_scene", 0);
        JSONObject queryData = new JSONObject();
        if (!channel.isEmpty()) {
            queryData.put("channel", channel);
        }
        reg.put("query_data", queryData.toString());
        reg.put("game", game);
        reg.put("version", "1.0.0");
        reg.put("dev_platform", "ali_mini");
        reg.put("llewan_sdk_version", "7.260126.1");
        JSONObject d1 = shryouHa(tableUrl(appId, "login", 0,
                "https://graph.llewan.com/v5/AliGame/UserReg"), reg, lwPassword, apiSecret, headers);
        if (d1 == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 注册失败，跳过厂商上报");
            return null;
        }
        String cpUid = d1.optString("uid", "");
        String cpToken = d1.optString("token", "");
        if (cpUid.isEmpty() || cpToken.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 注册返回缺 uid/token，跳过厂商上报");
            return null;
        }

        // 第二段 鉴权 POST https://exc.llewan.com/v5/GameUser/Auth
        // uuid: 与 idfv: 是两次独立的 uuid() 调用，不是同一个值
        JSONObject auth = new JSONObject();
        auth.put("uuid", LwCrypto.md5Encode("uuid:" + UUID.randomUUID().toString()));
        auth.put("idfv", LwCrypto.md5Encode("idfv:" + UUID.randomUUID().toString()));
        auth.put("package_id", "25");
        auth.put("game_id", "251");
        auth.put("channel_id", "1");
        auth.put("channel_label", "lewan");
        auth.put("client_type", "ali_mini");
        JSONObject userInfo = new JSONObject();
        userInfo.put("cp_uid", cpUid);
        userInfo.put("cp_token", cpToken);
        auth.put("user_info", userInfo.toString());
        auth.put("game", game);
        auth.put("game_version", "1.0.0");
        auth.put("sdk_version", "7.260126.1");
        auth.put("platform", "android");
        JSONObject d2 = shryouHa(tableUrl(appId, "login", 1,
                "https://exc.llewan.com/v5/GameUser/Auth"), auth, lwPassword, apiSecret, headers);
        if (d2 == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 鉴权失败，跳过厂商上报");
            return null;
        }
        String sdkToken = d2.optString("sdk_token", "");
        if (sdkToken.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 鉴权返回缺 sdk_token，跳过厂商上报");
            return null;
        }

        // 第三段 换 token POST https://tf-api.shryou.com/auth/token（不走 ha()，明文 JSON）
        JSONObject tokenBody = new JSONObject();
        tokenBody.put("token", sdkToken);
        tokenBody.put("game", game);
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String resp = post(tableUrl(appId, "login", 2,
                "https://tf-api.shryou.com/auth/token"), tokenBody.toString(), jsonHeaders);
        if (resp == null || resp.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 换 token 无响应，跳过厂商上报");
            return null;
        }
        JSONObject info;
        try {
            info = new JSONObject(resp).optJSONObject("data");
            if (info != null) {
                info = info.optJSONObject("auth_token_info");
            }
        } catch (Throwable ignored) {
            return null;
        }
        if (info == null) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 换 token 返回缺 auth_token_info，跳过厂商上报");
            return null;
        }
        String uid = info.optString("uid", "");
        String token = info.optString("token", "");
        if (uid.isEmpty() || token.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#shryou 换 token 返回缺 uid/token，跳过厂商上报");
            return null;
        }
        Session session = new Session();
        session.userId = uid;
        session.token = token;
        return session;
    }

    private static boolean submitShryou(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String game = MiniGameTaskTable.param(appId, "game");
        String uid = session == null ? "" : session.userId;
        if (uid.isEmpty()) {
            AntGameLog.runtime("游戏任务 厂商上报[" + meta.name + "] 跳过：登录会话无 shryou uid，game=" + game);
            return false;
        }
        String submitUrl = tableUrl(appId, "submit", 0,
                "https://tf-api.shryou.com/docking/lewan/aliReport");
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
        JSONObject body = new JSONObject();
        body.put("game", game);
        body.put("uid", uid);
        body.put("action_code", action);
        body.put("action_finish_date", now);
        body.put("action_finish_channel", meta.channel);
        // XR [369]：out_biz_no = '36465283853_' + actionCode + '_' + 日期（原样照抄）
        body.put("out_biz_no", "36465283853_" + action + "_" + now);
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        String resp = post(submitUrl, body.toString(), jsonHeaders);
        // XR [369]：Number(JSON.parse(resp)?.code) === 0，解析失败为 false
        boolean ok = false;
        try {
            JSONObject respJson = new JSONObject(resp);
            if (respJson.has("code")) {
                ok = respJson.isNull("code")
                        || Double.parseDouble(String.valueOf(respJson.opt("code"))) == 0;
            }
        } catch (Exception ignored) {
        }
        if (!ok) {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#shryou action=" + action + " 结果=失败", resp);
        }
        return ok;
    }

    // ---------------------------------------------------------------- 跨模块共用协议原语
    // 游戏中心（antMember/GameCenterMiniGameReporter）与游戏任务（本类）对同一 SDK 族的
    // 请求体 / wire format 完全一致，统一在此定义；传输、重试循环与日志仍由两侧各自保留。
    //
    // 0.1854②：dianwanshidai 的旧提交体 {openid, action_code, channel} 已删——
    // XR 的提交体是 {userType:"31", appId, code}（code 为每次新取的 authCode），
    // 旧体发给 /ZfbSop/behavior 会被判 code-invalid；新体见 GameCenterMiniGameReporter
    // 的 dianwanshidaiSubmitBody（Spec 路）与本类的 submitDianwanshidai（通用路）。

    /** cpchxapi 登录体：{appId, code, anonymousCode:null, channel:3, inviteId:""}。 */
    public static String cpchxLoginBody(String appId, String authCode) {
        JSONObject body = new JSONObject();
        try {
            body.put("appId", appId);
            body.put("code", authCode);
            body.put("anonymousCode", JSONObject.NULL);
            body.put("channel", 3);
            body.put("inviteId", "");
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** cpchxapi 行为上报体：{eventName, channel}。 */
    public static String cpchxSubmitBody(String action, String channel) {
        JSONObject body = new JSONObject();
        try {
            body.put("eventName", action);
            body.put("channel", channel);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** haligame 登录体：{auth_code}。 */
    public static String haligameLoginBody(String authCode) {
        JSONObject body = new JSONObject();
        try {
            body.put("auth_code", authCode);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /**
     * haligame 行为上报体。form=true 为游戏中心的表单口径（与线上一致，不做 urlencode），
     * 否则为任务列表的 JSON 口径。
     */
    public static String haligameSubmitBody(String action, String channel, String openId, boolean form) {
        if (form) {
            return "action_code=" + action + "&action_finish_channel=" + channel + "&open_id=" + openId;
        }
        JSONObject body = new JSONObject();
        try {
            body.put("action_code", action);
            body.put("action_finish_channel", channel);
            body.put("open_id", openId);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /**
     * gamesapi2 登录体：只造简单体。
     * <p>0.1885：登录只走简单体（aslk2018 适配器登录 builder fn144/fn145 造无签名普通体；
     * mod 的简单体 {@code {v, code, pf:"zfb", reqId, gid, version}} 已实证可用，0.1868
     * 14:47 与 2026-12-02 19:01 脚本测试两次成功）。{@code v} 取表参数 {@code v}、
     * 无则用游戏 version；{@code reqId} 为 {@code <毫秒>_<1-350随机>}。
     * 0.1872：gid 取表词条（见 gidOf），厂商登录明确要求 gid（16:10、17:32 两次
     * "Gid field is required"）。0.1870 试过的 fn145 形 v3 登录体已被厂商拒，
     * 本方法不再造 v3 登录体（buildV3LoginEnvelope 仍由 qufang 登录共用，不删）。
     * 0.1874：热配置不再由本体内部现读——hot 是显式参数，生产一律传 HotConfig.defaults()；
     * 简单体里不用 hot 参数。
     */
    public static String gamesapi2LoginBody(String appId, String versionApp, String authCode,
                                            String channel, HotConfig.Effective hot) {
        try {
            String gid = gidOf(appId);
            String v = MiniGameTaskTable.param(appId, "v");
            if (v.isEmpty()) {
                v = MiniGameTaskTable.version(appId);
            }
            JSONObject body = new JSONObject();
            body.put("v", v);
            body.put("code", authCode);
            body.put("pf", "zfb");
            body.put("reqId", System.currentTimeMillis() + "_" + (RANDOM.nextInt(350) + 1));
            body.put("gid", gid);
            body.put("version", MiniGameTaskTable.version(appId));
            return body.toString();
        } catch (Throwable ignored) {
        }
        return "{}";
    }

    /**
     * 0.1873：热配置改写审计。只在本次调用确有与编译默认值不同的改写时记一行，
     * 列出被改写的参数（前缀过滤：登录体只记 login.*，上报体只记 submit.*）。
     * 只写参数名与值，不写令牌、授权码等敏感值。
     */
    private static void logHotOverrides(HotConfig.Effective hot, String prefix) {
        try {
            if (hot == null || !hot.filePresent || hot.overridden == null
                    || hot.overridden.isEmpty()) {
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String o : hot.overridden) {
                if (o != null && o.startsWith(prefix)) {
                    if (sb.length() > 0) {
                        sb.append("、");
                    }
                    sb.append(o);
                }
            }
            if (sb.length() > 0) {
                AntGameLog.runtime("热配置生效（厂商上报）：" + sb);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * gamesapi2 行为上报体：只造简单体。
     * <p>0.1925：上报改回简单体（用户 2026-12-06 00:15 明确让改）。0.1885 照 XR fn147
     * 造的 v3 信封被厂商报 4007；改之前简单体是通的，2026-12-05 三路脚本验证
     *（verify-sljyd-101 / verify-ncdcm-101 / verify-ncscc-101）证实简单体上报回
     * code=1 且服务端记账。体 {@code {v, version, reqId, gid, action_code,
     * action_finish_channel}}，token 不在体内、放请求头 authorization（见
     * submitGamesapi2）。{@code v} 取表参数 {@code v}、无则用游戏 version（与登录体
     * gamesapi2LoginBody 同规则）；{@code reqId} 为 {@code <毫秒>_<100-999三位随机>}
     *（验证脚本的形；登录体仍是 1-350，不动）。{@code gid} 取表词条。
     * <p>0.1885 的 v3 信封（signature = "v3_" + SHA1(...)，message 串化复用
     * qufangMessage）已删；qufangMessage / sha1 本身是 qufang 共用的，不删。
     * 热配置的 submit.* 覆盖自此对 aslk2018 上报不再生效（HotConfig schema 不动）。
     */
    public static String gamesapi2SubmitBody(String appId, String action, String channel) {
        try {
            String gid = gidOf(appId);
            String v = MiniGameTaskTable.param(appId, "v");
            if (v.isEmpty()) {
                v = MiniGameTaskTable.version(appId);
            }
            JSONObject body = new JSONObject();
            body.put("v", v);
            body.put("version", MiniGameTaskTable.version(appId));
            body.put("reqId", System.currentTimeMillis() + "_" + (RANDOM.nextInt(900) + 100));
            body.put("gid", gid);
            body.put("action_code", action);
            body.put("action_finish_channel", channel);
            return body.toString();
        } catch (Throwable ignored) {
        }
        return "{}";
    }

    /** mmhygame 登录体（包体 zfb.login 分支）：{packageType, code, version, type:7}。 */
    public static String mmhygameLoginBody(String authCode, String version, int packageType) {
        JSONObject body = new JSONObject();
        try {
            body.put("packageType", packageType);
            body.put("code", authCode);
            body.put("version", version);
            body.put("type", 7);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** mmhygame 事件上报体：{eventId, eventChannel}。 */
    public static String mmhygameSubmitBody(String action, String channel) {
        JSONObject body = new JSONObject();
        try {
            body.put("eventId", action);
            body.put("eventChannel", channel);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** mihuangame 登录体；channelAppId 为空时不发送该字段，非数字时按字符串发送。 */
    public static String mihuangameLoginBody(String authCode, String channelAppId) {
        JSONObject body = new JSONObject();
        try {
            if (channelAppId != null && !channelAppId.isEmpty()) {
                try {
                    body.put("channelAppId", Integer.parseInt(channelAppId));
                } catch (NumberFormatException e) {
                    body.put("channelAppId", channelAppId);
                }
            }
            body.put("code", authCode);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** mihuangame 行为上报体（action_code 口径，赵云与阿斗等自定义 submitPath 变体）。 */
    public static String mihuangameSubmitBody(String action, String channel, long finishDate) {
        JSONObject body = new JSONObject();
        try {
            body.put("action_code", action);
            body.put("action_finish_date", finishDate);
            body.put("action_finish_channel", channel);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** mihuangame point 端点上报体（XR [248]：eventId + eventFinishChannel + propertyMap，躺平发育/猛鬼宿舍）。 */
    public static String mihuangamePointBody(String action, String channel) {
        JSONObject body = new JSONObject();
        try {
            body.put("eventId", action);
            body.put("eventFinishChannel", channel);
            JSONArray propertyMap = new JSONArray();
            JSONObject prop = new JSONObject();
            prop.put("value", "1");
            prop.put("key", "shengji_every");
            propertyMap.put(prop);
            body.put("propertyMap", propertyMap);
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /**
     * igame58 行为上报体。withChannelFields=true 为任务列表口径（附带 channel/platform/umid），
     * 否则为游戏中心口径（只有 actionCode/actionFinishChannel）。
     */
    public static String igame58SubmitBody(String action, String channel, boolean withChannelFields,
                                           String umid) {
        JSONObject body = new JSONObject();
        try {
            body.put("actionCode", action);
            body.put("actionFinishChannel", channel);
            if (withChannelFields) {
                body.put("channel", "zhifubao");
                body.put("platform", 0);
                if (umid != null && !umid.isEmpty()) {
                    body.put("umid", umid);
                }
            }
        } catch (Throwable ignored) {
        }
        return body.toString();
    }

    /** raiyantway 登录 query（游戏中心的 GET 口径，只有 code 做 urlencode）。 */
    public static String raiyantwayLoginQuery(String appId, String userType, String authCode) {
        String code;
        try {
            code = URLEncoder.encode(authCode, "UTF-8");
        } catch (Throwable t) {
            code = authCode;
        }
        return "appId=" + appId + "&userType=" + userType + "&code=" + code;
    }

    /**
     * raiyantway 上报明文：{appId, openId, actionCode, actionFinishChannel, outBizNo, actionFinishDate}。
     * outBizNo 由调用方生成（任务列表带连字符、游戏中心去连字符），加密统一走 {@link #raiyantwayEncode}。
     */
    public static String raiyantwayPlainBody(String appId, String openId, String action, String channel,
                                             String outBizNo) {
        JSONObject plain = new JSONObject();
        try {
            plain.put("appId", appId);
            plain.put("openId", openId);
            plain.put("actionCode", action);
            plain.put("actionFinishChannel", channel);
            plain.put("outBizNo", outBizNo);
            plain.put("actionFinishDate", System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        return plain.toString();
    }


    // ---- vigame / dnsdk v6.0.5（工匠小能手，2026-12-22 自 gr v2.1.4 移植）----
    // 登录：POST 表单 value=Base64(签名JSON)，sign=UPPER(MD5(排序k=v&...&key=appKey))，
    // 一次性消费 authCode 换 openid。上报：POST GZIP('"' + Base64(AES-128-CBC(事件JSON,
    // key=iv=aesKey)) + '"')，type="zfb"、data.action_code，解密响应 res==1 确认。
    // 日志按 mod 口径：过程只进运行、原始返回只进 vendorFailure 长诊断，不整包打日志。

    /** askb48 登录（照上游 reportAskb48 前半）：get_ali_openid_1.php 换 open_id。 */
    private static Session loginAskb48(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        if (gameId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#askb48 缺 gameId（表 param），跳过");
            return null;
        }
        String api = MiniGameTaskTable.param(appId, "api");
        if (api.isEmpty()) {
            api = "https://sdk.askb48.com/game/";
        }
        if (!api.endsWith("/")) {
            api = api + "/";
        }
        String openResp = request("GET", api + "pc/get_ali_openid_1.php?code="
                + java.net.URLEncoder.encode(authCode, "UTF-8") + "&pf=zfb&gameid="
                + java.net.URLEncoder.encode(gameId, "UTF-8"), "", new LinkedHashMap<>());
        String openId = findString(openResp, "open_id");
        if (openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#askb48 未取到 open_id", openResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        return session;
    }

    /** askb48 上报（照上游 reportAskb48 后半）：ali_submit_1.php，code=10000 为成功。 */
    private static boolean submitAskb48(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String api = MiniGameTaskTable.param(appId, "api");
        if (api.isEmpty()) {
            api = "https://sdk.askb48.com/game/";
        }
        if (!api.endsWith("/")) {
            api = api + "/";
        }
        if (gameId.isEmpty() || session.openId == null || session.openId.isEmpty()) {
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String resp = request("GET", api + "pc/ali_submit_1.php?app_id="
                + java.net.URLEncoder.encode(appId, "UTF-8") + "&open_id="
                + java.net.URLEncoder.encode(session.openId, "UTF-8") + "&action_code="
                + java.net.URLEncoder.encode(action, "UTF-8") + "&action_finish_date="
                + System.currentTimeMillis() + "&action_finish_channel="
                + java.net.URLEncoder.encode(channel, "UTF-8") + "&gameid="
                + java.net.URLEncoder.encode(gameId, "UTF-8"), "", new LinkedHashMap<>());
        JSONObject json = new JSONObject(resp);
        JSONObject result = json.optJSONObject("alipay_user_gamecenter_incrementgameaction_submit_response");
        boolean ok = result != null && "10000".equals(result.optString("code"));
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "] askb48 拒绝", resp);
        }
        return ok;
    }

    // ===== 2026-12-25 自上游 aw1y2z 移植的真游戏厂商（mg/ckppx/ewan/nebulamy/awsdk/huanyou7）=====
    // 上游为单函数 login+report；mod 拆 login/submit，会话字段存 Session，协议参数照上游原样。

    private static String paramOr(String appId, String key, String fallback) {
        String v = MiniGameTaskTable.param(appId, key);
        return v.isEmpty() ? fallback : v;
    }

    private static String authOrNull(Meta meta, String appId) {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        return authCode;
    }

    // ---- mg（我叫MT：崛起）----
    private static Session loginMg(Meta meta, String appId, String action,
                                   Map<String, String> headers) throws Exception {
        String authCode = authOrNull(meta, appId);
        if (authCode == null) return null;
        String channel = meta.channel == null || meta.channel.isEmpty() ? "lianyun_senlin_leyuan" : meta.channel;
        String gameId = paramOr(appId, "gameid", "60");
        String pkgId = paramOr(appId, "pkgid", "1600");
        String pkgBnd = paramOr(appId, "pkgbnd", "com.wjmtjq.aliminigame");
        String mgId = paramOr(appId, "mgid", "104");
        String sdkHost = paramOr(appId, "host", "https://inland-sdk.lzgame.top");
        String appVer = alipayVersion();
        String model = Build.MODEL == null ? "" : Build.MODEL;
        Map<String, String> formHeaders = new LinkedHashMap<>();
        formHeaders.put("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
        String launch = "{\"query\":{\"channel\":" + JSONObject.quote(channel) + "},\"referrerInfo\":{}}";
        JSONObject sys = new JSONObject();
        sys.put("screenWidth", 1080); sys.put("screenHeight", 2400);
        sys.put("windowWidth", 392); sys.put("windowHeight", 872);
        sys.put("pixelRatio", 2.75); sys.put("model", model);
        sys.put("system", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        sys.put("platform", "Android"); sys.put("version", appVer);
        sys.put("language", "zh-Hans"); sys.put("isIphoneXSeries", false);
        sys.put("_os", 0); sys.put("appName", "Alipay");
        StringBuilder login = new StringBuilder();
        mgAppend(login, "devid", ""); mgAppend(login, "gameid", gameId);
        mgAppend(login, "pkgid", pkgId); mgAppend(login, "pkgbnd", pkgBnd);
        mgAppend(login, "adid", ""); mgAppend(login, "promotion_id", "");
        mgAppend(login, "oaid", ""); mgAppend(login, "imei", "");
        mgAppend(login, "androidid", ""); mgAppend(login, "osver", "17");
        mgAppend(login, "exmodel", model); mgAppend(login, "versioncode", "1");
        mgAppend(login, "os", "0"); mgAppend(login, "lang", "zh");
        mgAppend(login, "sdkver", "1.4.6"); mgAppend(login, "appver", appVer);
        mgAppend(login, "apiver", "1");
        mgAppend(login, "reqid", System.currentTimeMillis() + Long.toString(RANDOM.nextInt(0x100000), 36));
        mgAppend(login, "mgquery[channel]", channel); mgAppend(login, "channel", channel);
        mgAppend(login, "mg_param[auth_code]", authCode); mgAppend(login, "mg_param[isadu]", "0");
        mgAppend(login, "type", "zfb"); mgAppend(login, "mgid", mgId);
        mgAppend(login, "actived", "0"); mgAppend(login, "scene", "");
        mgAppend(login, "launch_option", launch); mgAppend(login, "system_info", sys.toString());
        String loginResp = post(sdkHost + "/users/mgLogin/zfb", login.toString(), formHeaders);
        JSONObject lj = new JSONObject(loginResp);
        JSONObject ldata = lj.optJSONObject("result");
        if (lj.optInt("code", -1) != 200 || ldata == null) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#mg 登录失败", loginResp);
            return null;
        }
        String uid = ldata.optString("uid", "");
        String token = ldata.optString("token", "");
        if (uid.isEmpty() || token.isEmpty()) return null;
        Session session = new Session();
        session.userId = uid; session.token = token;
        session.extra.put("channel", channel);
        return session;
    }

    private static boolean submitMg(Session session, Meta meta, String appId, String action,
                                    Map<String, String> headers) throws Exception {
        String channel = session.extra("channel");
        String gameId = paramOr(appId, "gameid", "60");
        String pkgId = paramOr(appId, "pkgid", "1600");
        String pkgBnd = paramOr(appId, "pkgbnd", "com.wjmtjq.aliminigame");
        String mgId = paramOr(appId, "mgid", "104");
        String devId = paramOr(appId, "devid", "f75f436ce62577e5c44325c0a0d7f472");
        String logHost = paramOr(appId, "logHost", "https://inland-log.lzgame.top");
        String appVer = alipayVersion();
        String model = Build.MODEL == null ? "" : Build.MODEL;
        StringBuilder report = new StringBuilder();
        mgAppend(report, "devid", devId); mgAppend(report, "gameid", gameId);
        mgAppend(report, "pkgid", pkgId); mgAppend(report, "pkgbnd", pkgBnd);
        mgAppend(report, "adid", ""); mgAppend(report, "promotion_id", "");
        mgAppend(report, "oaid", ""); mgAppend(report, "imei", "");
        mgAppend(report, "androidid", ""); mgAppend(report, "osver", "17");
        mgAppend(report, "exmodel", model); mgAppend(report, "versioncode", "1");
        mgAppend(report, "os", "0"); mgAppend(report, "lang", "zh");
        mgAppend(report, "sdkver", "1.4.6"); mgAppend(report, "appver", appVer);
        mgAppend(report, "apiver", "1");
        mgAppend(report, "reqid", System.currentTimeMillis() + Long.toString(RANDOM.nextInt(0x100000), 36));
        mgAppend(report, "uid", session.userId); mgAppend(report, "mgid", mgId);
        mgAppend(report, "action_code", action); mgAppend(report, "action_finish_channel", channel);
        Map<String, String> reportHeaders = new LinkedHashMap<>();
        reportHeaders.put("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
        reportHeaders.put("Token", session.token);
        String resp = post(logHost + "/miniGame/zfbGameAction", report.toString(), reportHeaders);
        boolean ok = new JSONObject(resp).optInt("code", -1) == 200;
        if (!ok) vendorFailure("游戏任务 厂商上报[" + meta.name + "] mg 拒绝", resp);
        return ok;
    }

    private static void mgAppend(StringBuilder sb, String key, String value) throws Exception {
        if (sb.length() > 0) sb.append('&');
        sb.append(URLEncoder.encode(key, "UTF-8")).append('=')
                .append(URLEncoder.encode(value == null ? "" : value, "UTF-8"));
    }

    // ---- ckppx（彩块砰砰消，WebSocket）----
    private static Session loginCkppx(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String authCode = authOrNull(meta, appId);
        if (authCode == null) return null;
        WsConn conn = WsConn.connect("gz.alipaygames.com", 8090);
        if (conn == null) return null;
        ByteArrayOutputStream login = new ByteArrayOutputStream();
        pbString(login, 3, authCode);
        pbVarintField(login, 2, 3);
        pbVarintField(login, 4, 1);
        conn.send(ckppxMsg(1001, login.toByteArray()));
        long deadline = System.currentTimeMillis() + 8000L;
        byte[] ticket = null;
        while (System.currentTimeMillis() < deadline) {
            byte[] msg = conn.readMessage();
            if (msg == null || msg.length < 4) { conn.close(); return null; }
            int type = ((msg[0] & 0xFF) << 24) | ((msg[1] & 0xFF) << 16)
                    | ((msg[2] & 0xFF) << 8) | (msg[3] & 0xFF);
            if (type == 1002) {
                Map<Integer, Object> fields = pbParse(msg, 4);
                Object code = fields.get(1);
                long codeVal = code instanceof Number ? ((Number) code).longValue() : -1;
                Object t = fields.get(4);
                ticket = t instanceof byte[] ? (byte[]) t : null;
                if (codeVal != 0 || ticket == null) {
                    AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#ckppx 登录失败 code=" + codeVal);
                    conn.close();
                    return null;
                }
                break;
            }
        }
        if (ticket == null) { conn.close(); return null; }
        Session session = new Session();
        session.data = conn;
        return session;
    }

    private static boolean submitCkppx(Session session, Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        WsConn conn = (WsConn) session.data;
        if (conn == null) return false;
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String outBizNo = "ckppx-" + System.currentTimeMillis() + "-" + randomHex(8);
        ByteArrayOutputStream report = new ByteArrayOutputStream();
        pbString(report, 1, action);
        pbString(report, 2, channel);
        pbString(report, 3, date);
        pbString(report, 4, outBizNo);
        conn.send(ckppxMsg(30012, report.toByteArray()));
        boolean ok = false;
        long deadline = System.currentTimeMillis() + 8000L;
        while (System.currentTimeMillis() < deadline) {
            byte[] msg = conn.readMessage();
            if (msg == null || msg.length < 4) break;
            int type = ((msg[0] & 0xFF) << 24) | ((msg[1] & 0xFF) << 16)
                    | ((msg[2] & 0xFF) << 8) | (msg[3] & 0xFF);
            if (type == 30013) {
                Map<Integer, Object> fields = pbParse(msg, 4);
                Object status = fields.get(1);
                ok = status instanceof Number && ((Number) status).longValue() == 0L;
                break;
            }
        }
        if (!ok) {
            conn.close();
            session.data = null;
        }
        return ok;
    }

    // ---- ewan（疯狂水世界）----
    private static volatile String EWAN_DEVICE_CODE;

    private static Session loginEwan(Meta meta, String appId, String action,
                                     Map<String, String> headers) throws Exception {
        String authCode = authOrNull(meta, appId);
        if (authCode == null) return null;
        String ewanAppId = paramOr(appId, "appid", "26028759");
        String aid = paramOr(appId, "aid", "14021588");
        String packetId = paramOr(appId, "packetid", "70000410");
        String cid = paramOr(appId, "cid", "1711");
        String gameVersion = paramOr(appId, "gameversion", "1.0.0");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String deviceCode;
        synchronized (MiniGameVendorReporter.class) {
            if (EWAN_DEVICE_CODE == null || EWAN_DEVICE_CODE.isEmpty()) {
                EWAN_DEVICE_CODE = randomHexUpper(32);
            }
            deviceCode = EWAN_DEVICE_CODE;
        }
        String adInfo = Base64.encodeToString(nebulaEncodeUriComponent(
                new JSONObject().put("channel", channel).toString())
                .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        JSONObject safeArea = new JSONObject();
        safeArea.put("bottom", 872); safeArea.put("height", 828);
        safeArea.put("left", 0); safeArea.put("right", 392);
        safeArea.put("top", 44); safeArea.put("width", 392);
        JSONObject login = new JSONObject();
        login.put("pixelRatio", 2.75); login.put("screenWidth", 1080);
        login.put("screenHeight", 2400); login.put("windowWidth", 392);
        login.put("windowHeight", 872); login.put("language", "zh_CN");
        login.put("version", "12.12.66.8000"); login.put("platform", "Android");
        login.put("phoneModel", Build.MODEL == null ? "" : Build.MODEL);
        login.put("safeArea", safeArea); login.put("screenTop", 0);
        login.put("screenType", "COMPACT"); login.put("statusBarHeight", 44);
        login.put("SDKVersion", "2.2.19");
        login.put("model", Build.MODEL == null ? "" : Build.MODEL);
        login.put("system", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        login.put("isIphoneXSeries", false); login.put("isPC", false);
        login.put("ttvisitback", 0); login.put("shareposition", 0);
        login.put("shareserverid", ""); login.put("shareroleid", "");
        login.put("traceId", adInfo); login.put("startupArgs", adInfo);
        login.put("appid", ewanAppId); login.put("aid", aid);
        login.put("packetid", packetId); login.put("linkid", packetId);
        login.put("cid", cid); login.put("channelid", cid);
        login.put("gameversion", gameVersion); login.put("devicecode", deviceCode);
        login.put("placingpopup", "1"); login.put("userActiveFlagSwitch", 0);
        login.put("enableCouponPay", 0); login.put("isauthoriza", 0);
        login.put("openid", ""); login.put("protocol", "300003");
        login.put("code", authCode); login.put("adinfo", adInfo);
        login.put("channelType", "1");
        JSONObject lr = ewanPost(login);
        if (lr == null || lr.optInt("status", -1) != 200) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#ewan 登录失败", lr == null ? "null" : lr.toString());
            return null;
        }
        String mOpenId = lr.optString("mopenid", "");
        if (mOpenId.isEmpty()) return null;
        Session session = new Session();
        session.openId = mOpenId;
        session.extra.put("channel", channel);
        return session;
    }

    private static boolean submitEwan(Session session, Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String ewanAppId = paramOr(appId, "appid", "26028759");
        String aid = paramOr(appId, "aid", "14021588");
        JSONObject report = new JSONObject();
        report.put("protocol", "300026");
        report.put("appid", ewanAppId);
        report.put("openid", session.openId);
        report.put("actioncode", action);
        report.put("actionfinishchannel", session.extra("channel"));
        report.put("giftnum", aid + "|" + session.openId + "|" + System.currentTimeMillis());
        report.put("platform", "android");
        JSONObject rr = ewanPost(report);
        boolean ok = rr != null && rr.optInt("status", -1) == 200;
        if (!ok) vendorFailure("游戏任务 厂商上报[" + meta.name + "] ewan 拒绝", rr == null ? "null" : rr.toString());
        return ok;
    }

    private static JSONObject ewanPost(JSONObject payload) {
        try {
            String encoded = nebulaEncodeUriComponent(payload.toString());
            String body = Base64.encodeToString(encoded.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "text/plain");
            String resp = post("https://minigame.ewan.cn/minigame", body, headers);
            if (resp == null) return null;
            String trimmed = resp.replaceAll("\\s+", "");
            if (trimmed.startsWith("{")) return new JSONObject(trimmed);
            String decoded = new String(Base64.decode(trimmed, Base64.DEFAULT), StandardCharsets.UTF_8);
            decoded = java.net.URLDecoder.decode(decoded, "UTF-8");
            return new JSONObject(decoded);
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务⏭️ewan 请求异常: " + t.getMessage());
            return null;
        }
    }

    // ---- nebulamy（下方了）----
    private static volatile String NEBULA_DEVICE_ID;

    private static Map<String, Object> nebulaScope(Meta meta, String appId, String deviceId) {
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("company_id", meta.companyId);
        scope.put("app_id", meta.nebulaAppId);
        scope.put("channel_id", parseNebulaChannelId(meta.channelId));
        scope.put("union_id", "");
        scope.put("open_id", "");
        scope.put("device_id", deviceId);
        scope.put("startup_id", deviceId);
        scope.put("payment_code", paramOr(appId, "paymentCode", "alipayminigame"));
        scope.put("passport_code", paramOr(appId, "passportCode", "alipayminigame"));
        scope.put("os", 1);
        scope.put("network_mode", 1);
        scope.put("device_type", Build.MODEL == null ? "" : Build.MODEL);
        scope.put("os_version", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        scope.put("sdk_version", paramOr(appId, "sdkVersion", "3.4.55"));
        scope.put("timestamp", System.currentTimeMillis() / 1000L);
        scope.put("is_debug", 0);
        return scope;
    }

    private static Session loginNebulaMy(Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        if (meta.appKey.isEmpty() || meta.nebulaAppId.isEmpty()) return null;
        String authCode = authOrNull(meta, appId);
        if (authCode == null) return null;
        String deviceId;
        synchronized (MiniGameVendorReporter.class) {
            if (NEBULA_DEVICE_ID == null || NEBULA_DEVICE_ID.isEmpty()) {
                NEBULA_DEVICE_ID = randomHex(32);
            }
            deviceId = NEBULA_DEVICE_ID;
        }
        Map<String, Object> loginArgs = nebulaScope(meta, appId, deviceId);
        loginArgs.put("game_version", meta.version == null || meta.version.isEmpty() ? "1.0.0" : meta.version);
        loginArgs.put("user_id", "0");
        loginArgs.put("code", authCode);
        JSONObject loginBody = nebulaMySign(loginArgs, meta.appKey);
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post("https://gate-nebula.737.com/account/user/detail",
                loginBody.toString(), jsonHeaders);
        JSONObject lr = new JSONObject(loginResp);
        JSONObject data = lr.optJSONObject("data");
        JSONObject user = data == null ? null : data.optJSONObject("user");
        String userId = user == null ? "" : user.optString("user_id", "");
        String openId = data == null ? "" : data.optString("open_id", "");
        String unionId = data == null ? "" : data.optString("union_id", "");
        if (lr.optInt("status", -1) != 0 || userId.isEmpty() || openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#nebulamy 登录失败", loginResp);
            return null;
        }
        Session session = new Session();
        session.userId = userId; session.openId = openId;
        session.extra.put("unionId", unionId);
        session.extra.put("deviceId", deviceId);
        return session;
    }

    private static boolean submitNebulaMy(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String baseJson = "{\"action_code\":" + JSONObject.quote(action)
                + ",\"action_finish_date\":" + JSONObject.quote(date)
                + ",\"action_finish_channel\":" + JSONObject.quote(channel)
                + ",\"open_id\":" + JSONObject.quote(session.openId)
                + ",\"user_id\":" + JSONObject.quote(session.userId) + "}";
        Map<String, Object> reportArgs = nebulaScope(meta, appId, session.extra("deviceId"));
        reportArgs.put("union_id", session.extra("unionId"));
        reportArgs.put("open_id", session.openId);
        reportArgs.put("action_code", action);
        reportArgs.put("action_finish_date", date);
        reportArgs.put("action_finish_channel", channel);
        reportArgs.put("user_id", session.userId);
        reportArgs.put("out_biz_no", md5(baseJson));
        reportArgs.put("timestamp", System.currentTimeMillis() / 1000L);
        JSONObject reportBody = nebulaMySign(reportArgs, meta.appKey);
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String resp = post("https://api-combine.feiyu.com/v1/alipayMiniGame/behavior/report",
                reportBody.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optInt("status", -1) == 0;
        if (!ok) vendorFailure("游戏任务 厂商上报[" + meta.name + "] nebulamy 拒绝", resp);
        return ok;
    }

    private static Object parseNebulaChannelId(String channelId) {
        try {
            return Long.parseLong(channelId);
        } catch (Throwable ignored) {
            return channelId == null ? "" : channelId;
        }
    }

    private static JSONObject nebulaMySign(Map<String, Object> args, String key) throws Exception {
        Map<String, Object> t = new LinkedHashMap<>(args);
        t.put("sign_type", "md5");
        t.put("sign_nonce", randomNebulaNonce());
        t.put("sign_version", "1.0");
        List<String> keys = new ArrayList<>(t.keySet());
        Collections.sort(keys);
        StringBuilder raw = new StringBuilder();
        for (String k : keys) {
            Object v = t.get(k);
            if (v == null) continue;
            if (raw.length() > 0) raw.append('&');
            raw.append(k).append('=').append(String.valueOf(v));
        }
        String sign = md5(nebulaEncodeUriComponent(raw.toString()) + "&" + key);
        JSONObject jo = new JSONObject();
        for (String k : keys) {
            Object v = t.get(k);
            if (v != null) jo.put(k, v);
        }
        jo.put("sign", sign);
        return jo;
    }

    private static String nebulaEncodeUriComponent(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            char ch = (char) c;
            boolean keep = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.' || ch == '~';
            if (keep) {
                sb.append(ch);
            } else {
                sb.append('%').append(String.format("%02X", c));
            }
        }
        return sb.toString();
    }

    private static String randomNebulaNonce() {
        String chars = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678";
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    // ---- awsdk（欢乐战三国）----
    private static Session loginAwSdk(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        String authCode = authOrNull(meta, appId);
        if (authCode == null) return null;
        String awAppId = paramOr(appId, "awAppId", "hiis7zq603r8f60x");
        String channelId = paramOr(appId, "channelId", "sdk3000092000");
        String pkg = paramOr(appId, "packageName", "com.awsdk.hlzsg.zfb");
        String base = "https://power-sdk.jjmkj.cn/power-sdk/h5";
        String uuid = "awsdk-" + UUID.randomUUID().toString();
        long time = System.currentTimeMillis() / 1000L;
        String common = "client=h5&app_id=" + awAppId + "&channel_id=" + channelId
                + "&app_version=2.4.8&sdk_version=2.4.24&package_name=" + pkg
                + "&os=android&system=" + URLEncoder.encode(Build.VERSION.RELEASE, "UTF-8")
                + "&manufacturer=" + URLEncoder.encode(Build.MANUFACTURER, "UTF-8")
                + "&model=" + URLEncoder.encode(Build.MODEL, "UTF-8")
                + "&network_type=wifi&carrier=&uuid=" + uuid + "&time=" + time + "&scene=none";
        String launch = new JSONObject()
                .put("query", new JSONObject().put("channel", meta.channel))
                .put("path", "").put("referrerInfo", new JSONObject()).toString();
        String loginUrl = base + "/user/login?" + common
                + "&login_type=LOGIN_ALIPAY&session_id=" + URLEncoder.encode(authCode, "UTF-8")
                + "&ext=" + URLEncoder.encode(launch, "UTF-8");
        String loginResp = request("GET", loginUrl, "", headers);
        JSONObject loginJson = new JSONObject(loginResp);
        String token = findString(loginJson, "token");
        if (loginJson.optInt("code", -1) != 200 || token.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#awsdk 登录失败", loginResp);
            return null;
        }
        Session session = new Session();
        session.token = token;
        session.extra.put("common", common);
        session.extra.put("uuid", uuid);
        session.extra.put("time", String.valueOf(time));
        session.extra.put("awAppId", awAppId);
        return session;
    }

    private static boolean submitAwSdk(Session session, Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String base = "https://power-sdk.jjmkj.cn/power-sdk/h5";
        long time = Long.parseLong(session.extra("time"));
        String sign = md5(session.extra("awAppId") + time + session.extra("uuid"));
        String reportUrl = base + "/data/access?" + session.extra("common")
                + "&token=" + URLEncoder.encode(session.token, "UTF-8") + "&sign=" + sign;
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        JSONObject playBody = new JSONObject();
        playBody.put("event_id", "alipay_biz_game_play");
        playBody.put("properties", new JSONObject());
        post(reportUrl, playBody.toString(), jsonHeaders);
        Thread.sleep(300L);
        JSONObject body = new JSONObject();
        body.put("event_id", action);
        body.put("properties", new JSONObject());
        String resp = post(reportUrl, body.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optInt("code", -1) == 200;
        if (!ok) vendorFailure("游戏任务 厂商上报[" + meta.name + "] awsdk 拒绝", resp);
        return ok;
    }

    // ---- huanyou7（不良人破局）----
    private static Session loginHuanyou7(Meta meta, String appId, String action,
                                         Map<String, String> headers) throws Exception {
        String authCode = authOrNull(meta, appId);
        if (authCode == null) return null;
        String gameId = paramOr(appId, "appId", "23");
        String channelId = paramOr(appId, "channelId", "23031");
        String appKey = paramOr(appId, "appKey", "WVJoPlne1LFJDKVIIPC2YLoPWr");
        String base = "https://gw.huanyou7.com";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        formHeaders.put("X-Client-Game-Id", gameId);
        String deviceUuid = UUID.randomUUID().toString();
        JSONObject device = new JSONObject();
        device.put("deviceId", deviceUuid);
        JSONObject deviceJson = huanyou7Post(base + "/ufo/api/" + gameId + "/user/device",
                device, gameId, channelId, meta, appKey, formHeaders);
        if (deviceJson.optInt("code", -1) != 1) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#huanyou7 设备注册失败，" + deviceJson);
        }
        JSONObject advert = new JSONObject();
        advert.put("preType", 1);
        advert.put("deviceId", deviceUuid);
        advert.put("preData", new JSONObject().put("code", authCode).toString());
        JSONObject advertJson = huanyou7Post(base + "/ufo/api/" + gameId + "/user/advert",
                advert, gameId, channelId, meta, appKey, formHeaders);
        JSONObject advertData = advertJson.optJSONObject("data");
        String uniDeviceId = advertData == null ? "" : advertData.optString("uniDeviceId", "");
        String advertOpenId = advertData == null ? "" : advertData.optString("openId", "");
        if (uniDeviceId.isEmpty()) {
            uniDeviceId = deviceUuid;
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#huanyou7 预登录无数据，回退授权码登录，" + advertJson);
        }
        JSONObject loginParams = new JSONObject();
        loginParams.put("data", new JSONObject().put("code", authCode).toString());
        JSONObject loginJson = huanyou7Post(base + "/ufo/api/" + gameId + "/user/token",
                loginParams, gameId, channelId, meta, appKey, formHeaders);
        String userId = findString(loginJson, "userId");
        if (loginJson.optInt("code", -1) != 1 || userId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#huanyou7 登录失败", loginJson.toString());
            return null;
        }
        String openId = findString(loginJson, "channelUserId");
        if (openId.isEmpty()) openId = advertOpenId;
        if (openId.isEmpty()) openId = userId;
        Session session = new Session();
        session.userId = userId; session.openId = openId;
        session.extra.put("uniDeviceId", uniDeviceId);
        return session;
    }

    private static boolean submitHuanyou7(Session session, Meta meta, String appId, String action,
                                          Map<String, String> headers) throws Exception {
        String gameId = paramOr(appId, "appId", "23");
        String channelId = paramOr(appId, "channelId", "23031");
        String appKey = paramOr(appId, "appKey", "WVJoPlne1LFJDKVIIPC2YLoPWr");
        String base = "https://gw.huanyou7.com";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        formHeaders.put("X-Client-Game-Id", gameId);
        String uniDeviceId = session.extra("uniDeviceId");
        long now = System.currentTimeMillis();
        JSONObject extra = new JSONObject();
        extra.put("sdkType", 3);
        extra.put("model", Build.MODEL);
        extra.put("timeZone", "-" + (java.util.TimeZone.getDefault().getOffset(now) / 3600000));
        extra.put("osType", 2);
        extra.put("osVersion", Build.VERSION.RELEASE);
        extra.put("uniDeviceId", uniDeviceId);
        extra.put("networkType", "wifi");
        extra.put("resolution", "1080x2400");
        extra.put("appVersion", "1.0.0");
        extra.put("openId", session.openId);
        extra.put("language", "zh-CN");
        extra.put("adExtra", new JSONObject().put("channel", meta.channel).toString());
        JSONObject eventData = new JSONObject();
        eventData.put("action_code", action);
        eventData.put("action_finish_date",
                new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.CHINA).format(new Date(now)));
        eventData.put("action_finish_channel", meta.channel);
        eventData.put("out_biz_no", UUID.randomUUID().toString());
        eventData.put("open_id", session.openId);
        JSONObject eventProps = new JSONObject();
        eventProps.put("serverId", "1");
        eventProps.put("serverName", "");
        eventProps.put("roleId", session.userId);
        eventProps.put("roleName", "");
        eventProps.put("roleLevel", "1");
        eventProps.put("roleEventType", 1);
        eventProps.put("roleEventKey", action);
        eventProps.put("roleEventData", eventData);
        JSONObject stat = new JSONObject();
        stat.put("appId", gameId);
        stat.put("channelId", channelId);
        stat.put("ts", now);
        stat.put("distinctId", uniDeviceId);
        stat.put("eventName", "role_data");
        stat.put("eventTime", now);
        stat.put("extraProperties", extra.toString());
        stat.put("eventProperties", eventProps.toString());
        stat.put("sign", huanyou7Sign(stat, appKey));
        stat.put("userId", session.userId);
        JSONObject resp = new JSONObject(post(base + "/gdr/api/" + gameId + "/stat/event",
                huanyou7Form(stat), formHeaders));
        boolean ok = resp.optInt("code", -1) == 1;
        if (!ok) vendorFailure("游戏任务 厂商上报[" + meta.name + "] huanyou7 拒绝", resp.toString());
        return ok;
    }

    private static JSONObject huanyou7Post(String url, JSONObject params, String gameId,
                                           String channelId, Meta meta, String appKey,
                                           Map<String, String> headers) throws Exception {
        params.put("appId", gameId);
        params.put("channelId", channelId);
        params.put("ts", System.currentTimeMillis() / 1000L);
        params.put("version", "1.0");
        params.put("apiVersion", "1.0");
        params.put("model", Build.MODEL);
        params.put("resolution", "1080x2400");
        params.put("net", "wifi");
        params.put("os", "android");
        params.put("osv", Build.VERSION.RELEASE);
        params.put("adExtra", new JSONObject().put("channel", meta.channel).toString());
        params.put("sign", huanyou7Sign(params, appKey));
        return new JSONObject(post(url, huanyou7Form(params), headers));
    }

    private static String huanyou7Sign(JSONObject params, String appKey) throws Exception {
        List<String> keys = new ArrayList<>();
        for (Iterator<String> it = params.keys(); it.hasNext(); ) {
            keys.add(it.next());
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            String v = params.optString(k, "");
            if (!v.isEmpty() && !"0".equals(v)) {
                if (sb.length() > 0) sb.append('#');
                sb.append(v);
            }
        }
        if (sb.length() > 0) sb.append('#');
        sb.append(appKey);
        return md5(sb.toString());
    }

    private static String huanyou7Form(JSONObject params) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Iterator<String> it = params.keys(); it.hasNext(); ) {
            String k = it.next();
            if (sb.length() > 0) sb.append('&');
            sb.append(k).append('=').append(URLEncoder.encode(params.getString(k), "UTF-8"));
        }
        return sb.toString();
    }

    private static byte[] ckppxMsg(int type, byte[] pb) {
        byte[] out = new byte[pb.length + 4];
        out[0] = (byte) (type >>> 24);
        out[1] = (byte) (type >>> 16);
        out[2] = (byte) (type >>> 8);
        out[3] = (byte) type;
        System.arraycopy(pb, 0, out, 4, pb.length);
        return out;
    }

    private static void pbVarint(ByteArrayOutputStream out, long v) {
        while ((v & ~0x7FL) != 0) {
            out.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        out.write((int) v);
    }

    private static void pbVarintField(ByteArrayOutputStream out, int field, long v) {
        pbVarint(out, field << 3);
        pbVarint(out, v);
    }

    private static void pbString(ByteArrayOutputStream out, int field, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        pbVarint(out, (field << 3) | 2);
        pbVarint(out, b.length);
        out.write(b, 0, b.length);
    }

    private static Map<Integer, Object> pbParse(byte[] buf, int off) {
        Map<Integer, Object> map = new HashMap<>();
        int pos = off;
        while (pos < buf.length) {
            long tag = 0;
            int shift = 0;
            while (pos < buf.length) {
                int b = buf[pos++] & 0xFF;
                tag |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    break;
                }
                shift += 7;
            }
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (wire == 0) {
                long val = 0;
                shift = 0;
                while (pos < buf.length) {
                    int b = buf[pos++] & 0xFF;
                    val |= (long) (b & 0x7F) << shift;
                    if ((b & 0x80) == 0) {
                        break;
                    }
                    shift += 7;
                }
                map.put(field, val);
            } else if (wire == 2) {
                long len = 0;
                shift = 0;
                while (pos < buf.length) {
                    int b = buf[pos++] & 0xFF;
                    len |= (long) (b & 0x7F) << shift;
                    if ((b & 0x80) == 0) {
                        break;
                    }
                    shift += 7;
                }
                int l = (int) len;
                if (l < 0 || pos + l > buf.length) {
                    break;
                }
                byte[] data = new byte[l];
                System.arraycopy(buf, pos, data, 0, l);
                pos += l;
                map.put(field, data);
            } else if (wire == 1) {
                pos += 8;
            } else if (wire == 5) {
                pos += 4;
            } else {
                break;
            }
        }
        return map;
    }

    private static final class WsConn {
        final javax.net.ssl.SSLSocket socket;
        final InputStream in;
        final OutputStream out;

        WsConn(javax.net.ssl.SSLSocket socket) throws IOException {
            this.socket = socket;
            this.in = new BufferedInputStream(socket.getInputStream());
            this.out = socket.getOutputStream();
        }

        static WsConn connect(String host, int port) throws Exception {
            javax.net.ssl.SSLSocket sock = (javax.net.ssl.SSLSocket)
                    javax.net.ssl.SSLSocketFactory.getDefault().createSocket(host, port);
            sock.setSoTimeout(8000);
            sock.startHandshake();
            String key = Base64.encodeToString(randomHex(16).getBytes(StandardCharsets.UTF_8),
                    Base64.NO_WRAP);
            String req = "GET / HTTP/1.1\r\nHost: " + host + ":" + port
                    + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + key
                    + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
            OutputStream os = sock.getOutputStream();
            os.write(req.getBytes(StandardCharsets.UTF_8));
            os.flush();
            InputStream is = new BufferedInputStream(sock.getInputStream());
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b;
            while ((b = is.read()) >= 0) {
                head.write(b);
                byte[] arr = head.toByteArray();
                if (arr.length >= 4 && arr[arr.length - 4] == '\r' && arr[arr.length - 3] == '\n'
                        && arr[arr.length - 2] == '\r' && arr[arr.length - 1] == '\n') {
                    break;
                }
                if (arr.length > 4096) {
                    break;
                }
            }
            String resp = new String(head.toByteArray(), StandardCharsets.UTF_8);
            if (!resp.contains(" 101")) {
                sock.close();
                return null;
            }
            return new WsConn(sock);
        }

        void send(byte[] payload) throws IOException {
            out.write(0x82);
            int len = payload.length;
            if (len < 126) {
                out.write(0x80 | len);
            } else if (len < 65536) {
                out.write(0x80 | 126);
                out.write((len >>> 8) & 0xFF);
                out.write(len & 0xFF);
            } else {
                out.write(0x80 | 127);
                for (int i = 7; i >= 0; i--) {
                    out.write((int) ((long) len >>> (8 * i)) & 0xFF);
                }
            }
            byte[] mask = new byte[4];
            RANDOM.nextBytes(mask);
            out.write(mask);
            byte[] masked = new byte[len];
            for (int i = 0; i < len; i++) {
                masked[i] = (byte) (payload[i] ^ mask[i & 3]);
            }
            out.write(masked);
            out.flush();
        }

        private void readFully(byte[] buf) throws IOException {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) {
                    throw new IOException("ws closed");
                }
                off += n;
            }
        }

        byte[] readMessage() throws IOException {
            ByteArrayOutputStream full = null;
            while (true) {
                int b0 = in.read();
                if (b0 < 0) {
                    return null;
                }
                int b1 = in.read();
                if (b1 < 0) {
                    return null;
                }
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) {
                    int hi = in.read() & 0xFF;
                    int lo = in.read() & 0xFF;
                    len = (hi << 8) | lo;
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | (in.read() & 0xFF);
                    }
                }
                byte[] mask = null;
                if ((b1 & 0x80) != 0) {
                    mask = new byte[4];
                    readFully(mask);
                }
                byte[] data = new byte[(int) len];
                readFully(data);
                if (mask != null) {
                    for (int i = 0; i < data.length; i++) {
                        data[i] ^= mask[i & 3];
                    }
                }
                if (op == 0x9) {
                    sendControl(0x8A, data);
                    continue;
                }
                if (op == 0x8) {
                    return null;
                }
                if (op == 0xA) {
                    continue;
                }
                if (full == null) {
                    full = new ByteArrayOutputStream();
                }
                full.write(data);
                if (fin) {
                    return full.toByteArray();
                }
            }
        }

        private void sendControl(int firstByte, byte[] payload) throws IOException {
            out.write(firstByte);
            out.write(0x80 | payload.length);
            byte[] mask = new byte[4];
            RANDOM.nextBytes(mask);
            out.write(mask);
            for (int i = 0; i < payload.length; i++) {
                out.write(payload[i] ^ mask[i & 3]);
            }
            out.flush();
        }

        void close() {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }


    private static Session loginVigame(Meta meta, String appId, String action,
                                       Map<String, String> headers) throws Exception {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#取不到授权码，跳过厂商上报");
            return null;
        }
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String appKey = MiniGameTaskTable.param(appId, "appKey");
        if (gameId.isEmpty() || appKey.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#vigame 缺 gameId/appKey（表 param），跳过");
            return null;
        }
        long loginTs = System.currentTimeMillis();
        Map<String, String> signMap = new LinkedHashMap<>();
        signMap.put("js_code", authCode);
        signMap.put("appid", gameId);
        signMap.put("pid", gameId);
        signMap.put("channel", "zfb");
        signMap.put("platform", "Android");
        signMap.put("timestamp", String.valueOf(loginTs));
        JSONObject loginPayload = new JSONObject();
        loginPayload.put("js_code", authCode);
        loginPayload.put("appid", gameId);
        loginPayload.put("pid", gameId);
        loginPayload.put("channel", "zfb");
        loginPayload.put("platform", "Android");
        loginPayload.put("timestamp", loginTs);
        loginPayload.put("sign", vigameGenSign(signMap, appKey));
        Map<String, String> loginForm = new LinkedHashMap<>();
        loginForm.put("value", Base64.encodeToString(
                loginPayload.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        String loginResp = postForm(tableUrl(appId, "login", 0,
                "https://p.vigame.cn/ali/code/v1/one"), loginForm, headers);
        String openId = findString(loginResp, "openid", "openId");
        if (openId.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#vigame 登录未取到 openid", loginResp);
            return null;
        }
        Session session = new Session();
        session.openId = openId;
        return session;
    }

    private static boolean submitVigame(Session session, Meta meta, String appId, String action,
                                        Map<String, String> headers) throws Exception {
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String aesKey = MiniGameTaskTable.param(appId, "aesKey");
        String gameVersion = MiniGameTaskTable.param(appId, "gameVersion");
        if (gameVersion.isEmpty()) {
            gameVersion = meta.version;
        }
        if (gameId.isEmpty() || aesKey.isEmpty()
                || session.openId == null || session.openId.isEmpty()) {
            AntGameLog.runtime("游戏任务⏭️[" + meta.name + "]#vigame 缺 gameId/aesKey/openid，跳过");
            return false;
        }
        String uid = UserIdMap.getCurrentUid();
        String lsn = md5("vigame|" + (uid == null || uid.isEmpty() ? session.openId : uid));
        String openCode = String.valueOf(10000000 + Math.abs(lsn.hashCode() % 89999999));
        JSONObject dataObj = new JSONObject();
        dataObj.put("action_code", action);
        dataObj.put("extraData", new JSONObject());
        dataObj.put("lsn", lsn);
        dataObj.put("source_type", "yinli");
        JSONObject eventObj = new JSONObject();
        eventObj.put("type", "zfb");
        eventObj.put("eventid", action);
        eventObj.put("openid", session.openId);
        eventObj.put("appid", gameId);
        eventObj.put("pid", gameId);
        eventObj.put("channel", meta.channel);
        eventObj.put("data", dataObj);
        eventObj.put("unionid", "");
        eventObj.put("version", gameVersion);
        eventObj.put("platform", "Android");
        eventObj.put("provider", "zfb");
        eventObj.put("openCode", openCode);
        eventObj.put("usercode", "0");
        eventObj.put("loginid", "");
        eventObj.put("ts_ms", System.currentTimeMillis());
        eventObj.put("dnsdkVersion", "v6.0.5");
        eventObj.put("ip", "");
        eventObj.put("source_type", "yinli");
        eventObj.put("query", new JSONObject()
                .put("channel", meta.channel)
                .put("oriChInfo", "ch_appcenter__chsub_9patch").toString());
        Map<String, String> streamHeaders = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && !"content-type".equalsIgnoreCase(entry.getKey())) {
                streamHeaders.put(entry.getKey(), entry.getValue());
            }
        }
        streamHeaders.put("content-type", "application/octet-stream");
        streamHeaders.put("appid", gameId);
        streamHeaders.put("channel", "zfb");
        streamHeaders.put("openid", session.openId);
        streamHeaders.put("game_version", gameVersion);
        String plainJson = eventObj.toString();
        BinaryResult result = postBinary(tableUrl(appId, "submit", 0,
                        "https://x.vigame.cn/v2/postLittleGameData"),
                vigameEncryptStream(plainJson, aesKey), streamHeaders, plainJson, aesKey);
        boolean ok = false;
        if (result.code >= 200 && result.code <= 207
                && !result.decResp.startsWith("DECRYPT_ERR")) {
            if (result.decResp.isEmpty()) {
                ok = false;
            } else {
                try {
                    JSONObject rj = new JSONObject(result.decResp);
                    int res = rj.optInt("res", Integer.MIN_VALUE);
                    int code = rj.optInt("code", Integer.MIN_VALUE);
                    int errCode = rj.optInt("errCode", Integer.MIN_VALUE);
                    ok = res == 1 || code == 200 || code == 0 || errCode == 200 || errCode == 0;
                } catch (Throwable ignored) {
                    ok = false;
                }
            }
        }
        if (!ok) {
            vendorFailure("游戏任务 厂商上报[" + meta.name + "]#vigame action=" + action
                    + " HTTP=" + result.code + " 结果=失败", result.decResp);
        }
        return ok;
    }

    /** vigame dnsdk.tools.genSign：按 key 升序过滤空值拼接 k=v&...&key=<appKey>，MD5 转大写。 */
    private static String vigameGenSign(Map<String, String> params, String appKey) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            String v = params.get(k);
            if (v != null && !v.isEmpty()) {
                sb.append(k).append('=').append(v).append('&');
            }
        }
        sb.append("key=").append(appKey);
        return md5(sb.toString()).toUpperCase(Locale.ROOT);
    }

    /** vigame httpStreamRequest 编码：UTF8 → AES-CBC(key=iv) → Base64 → JSON 引号包裹 → GZIP。 */
    private static byte[] vigameEncryptStream(String plainJson, String aesKey) throws Exception {
        byte[] keyBytes = aesKey.getBytes(StandardCharsets.UTF_8);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                new IvParameterSpec(keyBytes));
        byte[] encrypted = cipher.doFinal(plainJson.getBytes(StandardCharsets.UTF_8));
        String b64 = Base64.encodeToString(encrypted, Base64.NO_WRAP);
        byte[] quoted = ("\"" + b64 + "\"").getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos)) {
            gzos.write(quoted);
        }
        return baos.toByteArray();
    }

    /** vigame httpStreamRequest 解码：GZIP 解压 → 去首尾引号 → Base64 解码 → AES-CBC(key=iv) 解密。 */
    private static String vigameDecryptStream(byte[] respBytes, String aesKey) {
        if (respBytes == null || respBytes.length == 0) {
            return "";
        }
        try {
            byte[] unzipped = respBytes;
            if (respBytes.length >= 2 && (respBytes[0] & 0xFF) == 0x1F
                    && (respBytes[1] & 0xFF) == 0x8B) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (GZIPInputStream gzis = new GZIPInputStream(new ByteArrayInputStream(respBytes))) {
                    byte[] buf = new byte[1024];
                    int len;
                    while ((len = gzis.read(buf)) != -1) {
                        out.write(buf, 0, len);
                    }
                }
                unzipped = out.toByteArray();
            }
            String text = new String(unzipped, StandardCharsets.UTF_8).trim();
            if (text.startsWith("{") && text.endsWith("}")) {
                return text;
            }
            if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
                text = text.substring(1, text.length() - 1);
            }
            byte[] cipherBytes = Base64.decode(text, Base64.DEFAULT);
            byte[] keyBytes = aesKey.getBytes(StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                    new IvParameterSpec(keyBytes));
            return new String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "DECRYPT_ERR:" + t.getMessage();
        }
    }

    private static final class BinaryResult {
        final int code;
        final String decResp;

        BinaryResult(int code, String decResp) {
            this.code = code;
            this.decResp = decResp == null ? "" : decResp;
        }
    }

    /** 二进制 POST（vigame 上报）：响应按 aesKey 解密后记交换，日志口径同 request。 */
    private static BinaryResult postBinary(String url, byte[] body, Map<String, String> headers,
                                           String plainForLog, String aesKey) throws Exception {
        long startAt = System.currentTimeMillis();
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            conn.getOutputStream().write(body);
            int code = conn.getResponseCode();
            java.io.InputStream in = code >= 200 && code <= 299
                    ? conn.getInputStream() : conn.getErrorStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[4096];
                int len;
                while ((len = in.read(buf)) != -1) {
                    baos.write(buf, 0, len);
                }
                in.close();
            }
            conn.disconnect();
            String decResp = vigameDecryptStream(baos.toByteArray(), aesKey);
            recordVendorExchange("POST", url, plainForLog, headers, code,
                    System.currentTimeMillis() - startAt, decResp);
            return new BinaryResult(code, decResp);
        } catch (Exception e) {
            recordVendorExchange("POST", url, plainForLog, headers, -1,
                    System.currentTimeMillis() - startAt, "异常：" + e);
            throw e;
        }
    }

    /** 以 application/x-www-form-urlencoded 提交表单字段（值逐个 urlencode）。 */
    private static String postForm(String url, Map<String, String> params,
                                   Map<String, String> headers) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(entry.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(entry.getValue() == null ? "" : entry.getValue(), "UTF-8"));
        }
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        return post(url, sb.toString(), formHeaders);
    }

    /** JS 真值判断（XR 提取器里 if (value) 的等价物）：null/空串/0/false 为假。 */
    private static boolean truthy(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return false;
        }
        String s = String.valueOf(value);
        return !s.isEmpty() && !"0".equals(s) && !"false".equals(s);
    }

    /**
     * nebula737（一步两步）签名，对齐原版 QuickJS 闭包 Ea[59]：
     * <pre>
     *   c = {...a}; delete c.sign
     *   s = Object.keys(c).sort().map(k => k + "=" + String(c[k])).join("&amp;")
     *   s = encodeURIComponent(s).replace(/[!'()*]/g, d => "%" + d.charCodeAt(0).toString(16).toUpperCase())
     *   return md5(s + "&amp;" + appKey).toLowerCase()
     * </pre>
     * 核心：先拼原始 k=v&amp; 整串，再对整串做 URL 编码（=、&amp; 也会被编码为 %3D、%26）。
     */
    private static String nebulaSign(Map<String, String> params, String appKey) throws Exception {
        // 1. 复制并移除 sign
        Map<String, String> c = new LinkedHashMap<>(params);
        c.remove("sign");
        // 2. 按 key 排序，拼接原始 k=v&k=v
        List<String> keys = new ArrayList<>(c.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) sb.append('&');
            sb.append(k).append('=').append(c.get(k));
        }
        // 3. 对整串做 encodeURIComponent 等价编码
        //    URLEncoder 会把空格变 +、* 不编码，需修正；= & 会被编码为 %3D %26（正是目标）
        String s = URLEncoder.encode(sb.toString(), "UTF-8")
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
        // 4. ! ' ( )  URLEncoder 已编码为大写 %21 %27 %28 %29，与原版 replace 结果一致
        // 5. 拼接 appKey，md5（Java md5 已小写，对应原版 .toLowerCase()）
        return md5(s + "&" + appKey);
    }

    private static String md5(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        return hex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String randomHex(int length) {
        String hex = "0123456789abcdef";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(hex.charAt(RANDOM.nextInt(hex.length())));
        }
        return sb.toString();
    }

    private static String randomHexUpper(int length) {
        return randomHex(length).toUpperCase(Locale.ROOT);
    }

    /** 在 JSON 里递归找第一个命中 key 的非空字符串（兼容 data/result 包装）。 */
    private static String findString(String json, String... keys) {
        if (json == null || json.isEmpty()) {
            return "";
        }
        try {
            return findString(new JSONObject(json), keys);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String findString(Object node, String... keys) {
        if (node instanceof JSONObject) {
            JSONObject jo = (JSONObject) node;
            for (String key : keys) {
                String value = jo.optString(key);
                if (!value.isEmpty()) {
                    return value;
                }
            }
            JSONArray names = jo.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String found = findString(jo.opt(names.optString(i)), keys);
                    if (!found.isEmpty()) {
                        return found;
                    }
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = findString(array.opt(i), keys);
                if (!found.isEmpty()) {
                    return found;
                }
            }
        }
        return "";
    }


    private static Session loginZhw(Meta meta, String appId, String action,
                                    Map<String, String> headers) {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null || authCode.isEmpty()) {
            return null;
        }
        Session session = new Session();
        session.extra.put("authCode", authCode);
        return session;
    }

    /** 奇幻果园（掌玩）会话与农场状态：地块、库存、居民订单都来自登录/命令响应的增量。 */
    /** 预期状态跳过原因（材料不足等）：report() 读后停轮、不计失败，调用方据此不拉黑。 */
    private static volatile String lastSkipReason = "";

    public static String consumeSkipReason() {
        String r = lastSkipReason;
        lastSkipReason = "";
        return r;
    }

    /** zhangwan 材料不足当日熔断：appId -> 日期，同日不再重复登录种地重试。 */
    private static final Map<String, String> ZHANGWAN_SHORTAGE_DAY = new HashMap<>();

    private static final Map<String, ZhwFarm> ZHANGWAN_FARMS = new HashMap<>();

    /** completeResident 居民位轮换：真人按 1/2 两个位交替下单，这里同样交替。 */
    private static int zhangwanResidentSlot = 1;

    /** 每个居民位最近一次下单成功的时刻（毫秒）；同一位在冷却内再下单必然返回
     * {@code Fun_4Model_complete_time_error}（实测 20s 内必失败、22s 后可用）。 */
    private static final long[] ZHANGWAN_SLOT_DONE_AT = new long[3];

    /** 居民订单冷却等待：同一居民位两单之间的最小间隔。 */
    private static final long ZHANGWAN_RESIDENT_COOLDOWN_MS = 22000L;

    /** 单次上报里农场循环的时间上限：超时如实失败，交给下一轮任务，避免长期占用线程。 */
    private static final long ZHANGWAN_FARM_BUDGET_MS = 240000L;

    /** 奇幻果园（掌玩）单账号状态。 */
    private static final class ZhwFarm {
        String uid;
        String token;
        /** 服务器时间 - 本地时间（秒）。 */
        long offset;
        /** landId -> {flowerId, water, gather, next, lv}；flowerId=0 表示空地。 */
        final Map<Integer, int[]> plots = new LinkedHashMap<>();
        /** iid -> 绝对数量。 */
        final Map<Integer, Integer> items = new HashMap<>();
        /** 居民位(1/2) -> 所需物品 {iid, num}。 */
        final Map<Integer, List<int[]>> orders = new LinkedHashMap<>();
        /** 已解锁的花（flower.info.flowerList 的 id）。 */
        final List<Integer> flowers = new ArrayList<>();
        /** 账号所在服（hisList 定服，2027-01-02）。 */
        String sid;
        /** 主线进度 user.mainTask。 */
        int mainTaskId;
        int mainTaskNum;
        /** 已解锁土地 flower.land.open。 */
        final List<Integer> landOpen = new ArrayList<>();
        /** 花架 flower.arrange.flowerStand：pos -> arrangeId。 */
        final Map<Integer, Integer> arrangeStand = new LinkedHashMap<>();
        /** 培育中 flower.info.foster.seedId。 */
        int fosterSeedId;
        boolean loaded;
    }

    /**
     * 奇幻果园（appId 2021006190692125，掌玩渠道 fruitzhangwanzfb）：联调实测于 2026-12-21。
     *
     * <p>三级链路 + 农场循环，全部按真机抓包复现并逐段验证：
     * <ol>
     *     <li>掌玩 {@code ali_mini_sdk/auth/login}：{@code code}=authCode 换
     *         {@code player_id}（= 游戏 opId）、{@code user_token}、{@code open_id}；</li>
     *     <li>游戏 {@code cmd/japi.php} 的 {@code system_login}：把 {@code player_id/user_token/open_id}
     *         换成游戏自己的会话 {@code uid + token}，响应里带
     *         {@code flower.produce}（地块）、{@code flower.resident.orderList}（居民订单）、
     *         {@code item.list}（库存）；</li>
     *     <li>材料不够时先跑 {@code flower/sown}（空地播种）→ {@code flower/gather}（成熟收获）：
     *         播种后立即可收（实测不浇水也能收），收完 52s 再收一次后地块变空，需要重新播种；</li>
     *     <li>材料够了发 {@code flower/completeResident}：{@code {"id":1|2,"num":1}} 完成一单居民订单。</li>
     * </ol>
     *
     * <p>签名：{@code sn = md5(base64Body + uid + token + time + serverKey)}，
     * 登录前 {@code uid} 参数按 URL 里的字面量 {@code "0"} 参与拼接（实测只认这个写法）。
     * {@code base64Body} 必须与真正发出去的 body 完全一致（明文 JSON 会返回 {@code PARAMS_ERROR sn}）。
     * 注意 japi 的错误响应也可能带 {@code s:1} 且把原因放在 {@code a.window.system.err.msg}，
     * 所以成功判定要同时看 {@code s} 和 {@code err}。
     */
    private static boolean reportZhw(Meta meta, String appId, String action, String authCode,
                                     Map<String, String> headers) throws Exception {
        String pf = MiniGameTaskTable.param(appId, "pf");
        String serverKey = firstParam(appId, "serverKey", "appKey", "secret");
        String sid = MiniGameTaskTable.param(appId, "sid");
        if (pf.isEmpty() || serverKey.isEmpty() || sid.isEmpty()) {
            Log.i("游戏任务⏭️[" + meta.name + "]#zhangwan 静态表缺少 pf/serverKey/sid");
            return false;
        }
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT)
                .format(new java.util.Date());
        if (today.equals(ZHANGWAN_SHORTAGE_DAY.get(appId))) {
            lastSkipReason = "材料不足（今日已确认，本轮跳过）";
            Log.i("游戏任务⏭️[" + meta.name + "]#材料不足今日已确认，跳过");
            return false;
        }
        ZhwFarm farm = ZHANGWAN_FARMS.get(appId);
        if (farm == null || !farm.loaded) {
            farm = new ZhwFarm();
            if (!zhangwanLogin(meta, appId, farm, sid, pf, serverKey, authCode)) {
                return false;
            }
            ZHANGWAN_FARMS.put(appId, farm);
        }
        if (farm.sid != null && !farm.sid.isEmpty()) {
            sid = farm.sid;
        }
        long deadline = System.currentTimeMillis() + ZHANGWAN_FARM_BUDGET_MS;
        zhangwanMainline(meta, appId, farm, sid, pf, serverKey, deadline);
        int slot = zhangwanPickSlot(farm);
        if (!zhangwanReady(farm, slot)) {
            zhangwanFarm(meta, appId, farm, sid, pf, serverKey, slot, deadline);
        }
        boolean ok = false;
        boolean materialShortage = false;
        String resp = "";
        for (int attempt = 0; attempt < 3; attempt++) {
            if (!zhangwanReady(farm, slot) && zhangwanOrdersKnown(farm, slot)) {
                materialShortage = true;
                Log.i("游戏任务⏭️[" + meta.name + "]#居民位" + slot + " 材料不足（"
                        + zhangwanStockText(farm, slot) + "），本轮停止");
                break;
            }
            zhangwanWaitCooldown(meta, slot);
            JSONObject p = new JSONObject();
            p.put("id", slot);
            p.put("num", 1);
            resp = zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "completeResident", p);
            String err = japiError(resp);
            ok = japiSuccess(resp) && err.isEmpty();
            if (ok) {
                ZHANGWAN_SLOT_DONE_AT[slot] = System.currentTimeMillis();
                break;
            }
            Log.i("游戏任务🎮[" + meta.name + "]#居民位" + slot + " 下单失败（第" + (attempt + 1)
                    + "次）：" + clipText(err.isEmpty() ? resp : err, 120));
            if (err.contains("time_error")) {
                // 服务端冷却比本地记录晚结束：按当前时间重算，下一轮再等 22s
                ZHANGWAN_SLOT_DONE_AT[slot] = System.currentTimeMillis();
                continue;
            }
            if (err.contains("不足")) {
                zhangwanFarm(meta, appId, farm, sid, pf, serverKey, slot, deadline);
                continue;
            }
            if (zhangwanNeedRelogin(err)) {
                if (!zhangwanRelogin(meta, appId, farm, sid, pf, serverKey)) {
                    break;
                }
                continue;
            }
            break;
        }
        if (ok) {
            Log.i("游戏任务🎮厂商上报[" + meta.name + "]#" + action + "（居民位" + slot + "） 结果=成功");
        } else if (materialShortage) {
            // 材料不足是预期状态，不是上报失败：记跳过、不进异常、不拉黑，当日熔断
            ZHANGWAN_SHORTAGE_DAY.put(appId, today);
            lastSkipReason = "材料不足（" + zhangwanStockText(farm, slot) + "）";
            Log.i("游戏任务🎮厂商上报[" + meta.name + "]#" + action + "（居民位" + slot + "） 结果=跳过：材料不足");
        } else {
            vendorFailure("游戏任务🎮厂商上报[" + meta.name + "]#" + action + "（居民位" + slot + "） 结果=失败", resp);
        }
        Log.record("游戏任务🎮厂商上报[" + meta.name + "]#"
                + (ok ? "成功" : materialShortage ? "跳过" : "失败"));
        return ok;
    }

    /** 掌玩 auth/login + 游戏 system_login，拿游戏会话并灌入地块/订单/库存状态。 */
    private static boolean zhangwanLogin(Meta meta, String appId, ZhwFarm farm, String sid,
                                         String pf, String serverKey, String authCode) throws Exception {
        String loginUrl = tableUrl(appId, "login", 0,
                "https://zyouapi.wozhangwan.com/ali_mini_sdk/auth/login");
        String gameId = MiniGameTaskTable.param(appId, "gameId");
        String channel = MiniGameTaskTable.param(appId, "loginChannel");
        if (channel.isEmpty()) {
            channel = meta.channel;
        }
        JSONObject query = new JSONObject();
        query.put("channel", channel);
        JSONObject login = new JSONObject();
        login.put("state", "");
        login.put("query", query);
        login.put("app_id", appId);
        if (!gameId.isEmpty()) {
            login.put("game_id", gameId);
        }
        login.put("os", "android");
        login.put("device_number", Build.MODEL);
        login.put("device_brand", Build.MODEL);
        login.put("showLoading", false);
        login.put("loadingParams", new JSONObject());
        login.put("showToast", false);
        login.put("toastParams", new JSONObject());
        login.put("code", authCode);
        Map<String, String> wzHeaders = new LinkedHashMap<>();
        wzHeaders.put("content-type", "application/json");
        wzHeaders.put("Sdk-Version", "1.0.0");
        wzHeaders.put("User-Token", "");
        wzHeaders.put("user-agent", dynamicUa());
        String resp = post(loginUrl, login.toString(), wzHeaders);
        String playerId = findString(resp, "player_id");
        String userToken = findString(resp, "user_token");
        String openId = findString(resp, "open_id");
        if (playerId.isEmpty() || userToken.isEmpty()) {
            vendorFailure("游戏任务⏭️[" + meta.name + "]#掌玩登录失败", resp);
            return false;
        }
        JSONObject params = new JSONObject();
        params.put("zfb_openid", openId);
        JSONObject p = new JSONObject();
        p.put("pf", pf);
        p.put("opId", playerId);
        p.put("token", userToken);
        p.put("time", 0);
        p.put("time2", "0");
        p.put("sType", 0);
        p.put("params", params);
        // 定服：sid=1 登录回 serInfo，hisList[0].id 即账号所在服；新号 hisList 空用最新服
        String useSid = sid;
        try {
            JSONObject serP = new JSONObject();
            serP.put("opId", p.optString("opId", ""));
            serP.put("pf", pf);
            String probe = zhangwanCommand(appId, "1", "0", "", "system", "getSerList", serP, pf, serverKey);
            JSONObject ser = new JSONObject(probe.trim()).optJSONObject("a");
            ser = ser == null ? null : ser.optJSONObject("system");
            ser = ser == null ? null : ser.optJSONObject("serInfo");
            JSONArray his = ser == null ? null : ser.optJSONArray("hisList");
            JSONArray list = ser == null ? null : ser.optJSONArray("list");
            if (his != null && his.length() > 0 && his.optJSONObject(0) != null) {
                useSid = String.valueOf(his.optJSONObject(0).optInt("id", 0));
            } else if (list != null && list.length() > 0
                    && list.optJSONObject(list.length() - 1) != null) {
                useSid = String.valueOf(list.optJSONObject(list.length() - 1).optInt("id", 0));
            }
            if (useSid == null || useSid.isEmpty() || "0".equals(useSid)) {
                useSid = sid;
            }
        } catch (Throwable ignored) {
        }
        farm.sid = useSid;
        String loginResp = zhangwanCommand(appId, useSid, "0", "", "system", "login", p, pf, serverKey);
        farm.plots.clear();
        farm.items.clear();
        farm.orders.clear();
        farm.flowers.clear();
        farm.loaded = false;
        zhangwanApply(farm, loginResp);
        try {
            JSONObject root = new JSONObject(loginResp);
            JSONObject a = root.optJSONObject("a");
            JSONObject system = a == null ? null : a.optJSONObject("system");
            JSONObject info = system == null ? null : system.optJSONObject("login");
            if (info != null) {
                String uid = info.optString("uid", "");
                String token = info.optString("token", "");
                if (!uid.isEmpty() && !token.isEmpty()) {
                    farm.uid = uid;
                    farm.token = token;
                    farm.loaded = true;
                    Log.i("游戏任务🎮[" + meta.name + "]#system_login 成功 uid=" + uid
                            + "，地块" + farm.plots.size() + "块，居民订单" + farm.orders.size() + "个");
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        vendorFailure("游戏任务⏭️[" + meta.name + "]#system_login 失败", loginResp);
        return false;
    }

    /** 换一张新的 authCode 重新登录：会话被游戏自己顶掉时用。 */
    private static boolean zhangwanRelogin(Meta meta, String appId, ZhwFarm farm, String sid,
                                           String pf, String serverKey) throws Exception {
        String code = AuthCodeHelper.getAuthCode(appId);
        if (code == null || code.isEmpty()) {
            Log.i("游戏任务⏭️[" + meta.name + "]#重新登录取不到授权码");
            return false;
        }
        return zhangwanLogin(meta, appId, farm, sid, pf, serverKey, code);
    }

    /** 发一条 japi.php 命令，并把响应里的地块/库存/订单增量并入状态。 */
    private static String zhangwanCall(ZhwFarm farm, String appId, String sid, String pf,
                                       String serverKey, String module, String command, JSONObject p)
            throws Exception {
        String resp = zhangwanCommand(appId, sid, farm.uid == null ? "0" : farm.uid,
                farm.token == null ? "" : farm.token, module, command, p, pf, serverKey);
        zhangwanApply(farm, resp);
        return resp;
    }

    /** 居民位选择：优先选材料已够的位，否则按 1/2 交替。 */
    private static int zhangwanPickSlot(ZhwFarm farm) {
        int first = zhangwanResidentSlot;
        int other = first == 1 ? 2 : 1;
        int slot = zhangwanReady(farm, first) || !zhangwanReady(farm, other) ? first : other;
        zhangwanResidentSlot = slot == 1 ? 2 : 1;
        return slot;
    }

    /** 居民位当前订单所需的材料是否都已备齐；没有订单信息时按「未知」处理。 */
    private static boolean zhangwanReady(ZhwFarm farm, int slot) {
        List<int[]> need = farm.orders.get(slot);
        if (need == null) {
            return false;
        }
        for (int[] item : need) {
            int stock = farm.items.containsKey(item[0]) ? farm.items.get(item[0]) : 0;
            if (stock < item[1]) {
                return false;
            }
        }
        return true;
    }

    private static boolean zhangwanOrdersKnown(ZhwFarm farm, int slot) {
        return farm.orders.containsKey(slot);
    }

    private static String zhangwanStockText(ZhwFarm farm, int slot) {
        List<int[]> need = farm.orders.get(slot);
        if (need == null) {
            return "未知";
        }
        StringBuilder sb = new StringBuilder();
        for (int[] item : need) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            int stock = farm.items.containsKey(item[0]) ? farm.items.get(item[0]) : 0;
            sb.append(item[0]).append(':').append(stock).append('/').append(item[1]);
        }
        return sb.toString();
    }

    /** 按居民位冷却等待；同一居民位两单之间至少 22s。 */
    private static void zhangwanWaitCooldown(Meta meta, int slot) throws InterruptedException {
        long waitMs = ZHANGWAN_SLOT_DONE_AT[slot] + ZHANGWAN_RESIDENT_COOLDOWN_MS
                - System.currentTimeMillis();
        if (waitMs > 0) {
            Log.i("游戏任务🎮[" + meta.name + "]#居民位" + slot + " 冷却中，等待 " + waitMs + "ms");
            Thread.sleep(waitMs);
        }
    }

    /** 主线表 1-24（拆游戏包 main_task 表，2027-01-02）：{type, param, num}。 */
    private static final int[][] ZHANGWAN_MAINLINE = {
            {20050, 50001, 4}, {10048, 50002, 1}, {10009, 0, 2}, {10048, 50003, 1},
            {10016, 0, 8}, {20023, 0, 8}, {20022, 0, 1}, {10019, 0, 1},
            {20050, 50003, 8}, {20007, 0, 1}, {20023, 0, 8}, {10015, 0, 1},
            {20023, 0, 8}, {20009, 0, 3}, {20023, 0, 8}, {20021, 0, 1},
            {20009, 0, 3}, {10048, 50004, 1}, {10013, 0, 4}, {10015, 0, 3},
            {10016, 0, 12}, {20050, 50004, 12}, {20009, 0, 4}, {20022, 0, 3}};

    /** 主线自动推进：按 type 分发命令，做满领奖，循环到 24 级或无进展。 */
    private static void zhangwanMainline(Meta meta, String appId, ZhwFarm farm, String sid,
                                         String pf, String serverKey, long deadline) throws Exception {
        for (int step = 0; step < 80 && System.currentTimeMillis() < deadline; step++) {
            int id = farm.mainTaskId;
            if (id < 1 || id > ZHANGWAN_MAINLINE.length) {
                return;
            }
            int type = ZHANGWAN_MAINLINE[id - 1][0];
            int param = ZHANGWAN_MAINLINE[id - 1][1];
            int need = ZHANGWAN_MAINLINE[id - 1][2];
            if (farm.mainTaskNum >= need) {
                String resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "user", "getMainTaskRwd", new JSONObject());
                Log.i("游戏任务🎮[" + meta.name + "]#主线" + id + " 领奖 结果="
                        + (japiSuccess(resp) && japiError(resp).isEmpty() ? "成功" : "失败"));
                if (!japiSuccess(resp)) {
                    return;
                }
                continue;
            }
            boolean acted = zhangwanMainlineAction(meta, appId, farm, sid, pf, serverKey,
                    type, param, deadline);
            if (!acted) {
                Log.i("游戏任务⏭️[" + meta.name + "]#主线" + id + " type=" + type
                        + " 进度" + farm.mainTaskNum + "/" + need + " 无进展，本轮停");
                return;
            }
        }
    }

    private static boolean zhangwanMainlineAction(Meta meta, String appId, ZhwFarm farm, String sid,
                                                  String pf, String serverKey, int type, int param,
                                                  long deadline) throws Exception {
        JSONObject p = new JSONObject();
        String resp;
        switch (type) {
            case 20050:
            case 20023: {
                int flower = type == 20050 ? param
                        : (farm.flowers.isEmpty() ? 50001 : farm.flowers.get(0));
                if (!farm.flowers.contains(flower)) {
                    JSONObject fp = new JSONObject();
                    fp.put("id", flower - 20000);
                    String fr = zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "foster", fp);
                    if (!japiSuccess(fr) || !japiError(fr).isEmpty()) {
                        return false;
                    }
                    Thread.sleep(5000);
                    fr = zhangwanCall(farm, appId, sid, pf, serverKey,
                            "flower", "fosterOver", new JSONObject());
                    return japiSuccess(fr) && japiError(fr).isEmpty();
                }
                if (farm.plots.isEmpty()) {
                    for (Integer land : farm.landOpen) {
                        farm.plots.put(land, new int[]{0, 0, 0, 0, 0});
                    }
                }
                long now = zhangwanNow(farm);
                StringBuilder gather = new StringBuilder();
                StringBuilder sow = new StringBuilder();
                for (Map.Entry<Integer, int[]> e : farm.plots.entrySet()) {
                    if (e.getValue()[0] == 0) {
                        if (sow.length() > 0) sow.append('|');
                        sow.append(e.getKey()).append('=').append(flower);
                    } else if (e.getValue()[3] <= now) {
                        if (gather.length() > 0) gather.append('|');
                        gather.append(e.getKey());
                    }
                }
                boolean acted = false;
                if (gather.length() > 0) {
                    p.put("str", gather.toString());
                    zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "gather", p);
                    acted = true;
                }
                if (sow.length() > 0) {
                    p = new JSONObject();
                    p.put("str", sow.toString());
                    p.put("num", 1);
                    zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "sown", p);
                    acted = true;
                }
                if (!acted) {
                    long wait = zhangwanNextWaitMs(farm, now);
                    if (wait <= 0 || System.currentTimeMillis() + wait > deadline) {
                        return false;
                    }
                    Thread.sleep(Math.min(wait + 2000, 60000));
                    return true;
                }
                return true;
            }
            case 10048: {
                if (farm.fosterSeedId == 0) {
                    p.put("id", param - 20000);
                    resp = zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "foster", p);
                    if (!japiSuccess(resp) || !japiError(resp).isEmpty()) {
                        return false;
                    }
                }
                Thread.sleep(param == 50004 ? 92000 : 5000);
                resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "fosterOver", new JSONObject());
                return japiSuccess(resp) && japiError(resp).isEmpty();
            }
            case 10009:
            case 20009: {
                int slot = zhangwanPickSlot(farm);
                if (!zhangwanReady(farm, slot)) {
                    zhangwanFarm(meta, appId, farm, sid, pf, serverKey, slot, deadline);
                }
                if (!zhangwanReady(farm, slot)) {
                    return false;
                }
                zhangwanWaitCooldown(meta, slot);
                p.put("id", slot);
                p.put("num", 1);
                resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "completeResident", p);
                if (japiSuccess(resp) && japiError(resp).isEmpty()) {
                    ZHANGWAN_SLOT_DONE_AT[slot] = System.currentTimeMillis();
                    return true;
                }
                return false;
            }
            case 10016: {
                int next = 1001;
                for (Integer land : farm.landOpen) {
                    next = Math.max(next, land + 1);
                }
                p.put("id", next);
                resp = zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "openLand", p);
                return japiSuccess(resp) && japiError(resp).isEmpty();
            }
            case 20022: {
                for (Map.Entry<Integer, Integer> e : farm.arrangeStand.entrySet()) {
                    if (e.getValue() != 0) {
                        p.put("str", String.valueOf(e.getKey()));
                        zhangwanCall(farm, appId, sid, pf, serverKey,
                                "flower", "arrangeSellOver", p);
                        break;
                    }
                }
                p = new JSONObject();
                p.put("id", 500101);
                p.put("num", 1);
                resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "createArrangeFlowers", p);
                if (japiSuccess(resp) && japiError(resp).isEmpty()) {
                    return true;
                }
                // 材料不足先种一轮配方花（50001/50002/50003 各需）再重试
                for (int mat : new int[]{50001, 50002, 50003}) {
                    if (!farm.flowers.contains(mat)) {
                        continue;
                    }
                    StringBuilder sowStr = new StringBuilder();
                    StringBuilder gatherStr = new StringBuilder();
                    for (Integer land : farm.landOpen) {
                        if (sowStr.length() > 0) {
                            sowStr.append('|');
                            gatherStr.append('|');
                        }
                        sowStr.append(land).append('=').append(mat);
                        gatherStr.append(land);
                    }
                    if (sowStr.length() == 0) {
                        break;
                    }
                    JSONObject sp = new JSONObject();
                    sp.put("str", sowStr.toString());
                    sp.put("num", 1);
                    zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "sown", sp);
                    JSONObject gp = new JSONObject();
                    gp.put("str", gatherStr.toString());
                    zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "gather", gp);
                }
                resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "createArrangeFlowers", p);
                return japiSuccess(resp) && japiError(resp).isEmpty();
            }
            case 10019: {
                p.put("id", 500101);
                p.put("pos", 1);
                p.put("num", 1);
                resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "arrangeSell", p);
                if (japiSuccess(resp) && japiError(resp).isEmpty()) {
                    return true;
                }
                for (Map.Entry<Integer, Integer> e : farm.arrangeStand.entrySet()) {
                    if (e.getValue() != 0) {
                        JSONObject op = new JSONObject();
                        op.put("str", String.valueOf(e.getKey()));
                        resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                                "flower", "arrangeSellOver", op);
                        return japiSuccess(resp) && japiError(resp).isEmpty();
                    }
                }
                return zhangwanMainlineAction(meta, appId, farm, sid, pf, serverKey,
                        20022, 0, deadline);
            }
            case 20007: {
                zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "createGkOrder", new JSONObject());
                for (int cid = 1; cid <= 3; cid++) {
                    p = new JSONObject();
                    p.put("id", cid);
                    resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                            "flower", "dealCustomerOrder1", p);
                    if (japiSuccess(resp) && japiError(resp).isEmpty()) {
                        return true;
                    }
                }
                return false;
            }
            case 10015: {
                if (farm.flowers.isEmpty()) {
                    return false;
                }
                p.put("id", farm.flowers.get(0));
                resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                        "flower", "upgradeFlower", p);
                return japiSuccess(resp) && japiError(resp).isEmpty();
            }
            case 20021: {
                for (int pos = 1; pos <= 4; pos++) {
                    p = new JSONObject();
                    p.put("pos", pos);
                    p.put("look_ad", 0);
                    resp = zhangwanCall(farm, appId, sid, pf, serverKey,
                            "flower", "fetchWater", p);
                    if (japiSuccess(resp) && japiError(resp).isEmpty()) {
                        return true;
                    }
                }
                return false;
            }
            default:
                return false;
        }
    }

    /**
     * 补产物循环：空地播种、成熟收获，直到目标居民位的材料备齐、超时或没有可做的动作。
     * 实测播种后立即可收（不浇水也行），收完约 52s 再收一次后地块变空，需要重新播种。
     */
    private static void zhangwanFarm(Meta meta, String appId, ZhwFarm farm, String sid, String pf,
                                     String serverKey, int slot, long deadline) throws Exception {
        if (farm.plots.isEmpty() && !farm.landOpen.isEmpty()) {
            for (Integer land : farm.landOpen) {
                farm.plots.put(land, new int[]{0, 0, 0, 0, 0});
            }
        }
        if (farm.plots.isEmpty()) {
            Log.i("游戏任务⏭️[" + meta.name + "]#没有地块状态，跳过补产物");
            return;
        }
        if (farm.orders.isEmpty()) {
            Log.i("游戏任务⏭️[" + meta.name + "]#没有居民订单信息，跳过补产物");
            return;
        }
        for (int round = 0; round < 12; round++) {
            if (zhangwanReady(farm, slot) || System.currentTimeMillis() > deadline) {
                break;
            }
            Map<Integer, Integer> remaining = zhangwanDeficit(farm);
            if (remaining.isEmpty()) {
                break;
            }
            int missingTotal = 0;
            for (Integer value : remaining.values()) {
                missingTotal += value;
            }
            // 每株首收 2 个，多留 1 株冗余
            int plantLimit = Math.max(1, (missingTotal + 1) / 2);
            long now = zhangwanNow(farm);
            List<Integer> gather = new ArrayList<>();
            Map<Integer, Integer> sow = new LinkedHashMap<>();
            for (Map.Entry<Integer, int[]> entry : farm.plots.entrySet()) {
                int[] plot = entry.getValue();
                if (plot[0] == 0) {
                    if (sow.size() < plantLimit) {
                        int flower = zhangwanPickFlower(farm, remaining);
                        if (flower > 0) {
                            sow.put(entry.getKey(), flower);
                            remaining.put(flower,
                                    (remaining.containsKey(flower) ? remaining.get(flower) : 0) - 2);
                        }
                    }
                } else if (plot[3] <= now) {
                    gather.add(entry.getKey());
                }
            }
            boolean acted = false;
            if (!gather.isEmpty()) {
                StringBuilder str = new StringBuilder();
                for (Integer land : gather) {
                    if (str.length() > 0) {
                        str.append('|');
                    }
                    str.append(land);
                }
                JSONObject p = new JSONObject();
                p.put("str", str.toString());
                String resp = zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "gather", p);
                acted = true;
                Log.i("游戏任务🎮[" + meta.name + "]#收获" + str + " 结果="
                        + (japiSuccess(resp) && japiError(resp).isEmpty()
                        ? "成功" : "失败：" + clipText(japiError(resp), 80)));
            }
            if (!sow.isEmpty()) {
                StringBuilder str = new StringBuilder();
                for (Map.Entry<Integer, Integer> entry : sow.entrySet()) {
                    if (str.length() > 0) {
                        str.append('|');
                    }
                    str.append(entry.getKey()).append('=').append(entry.getValue());
                }
                JSONObject p = new JSONObject();
                p.put("str", str.toString());
                p.put("num", 1);
                String resp = zhangwanCall(farm, appId, sid, pf, serverKey, "flower", "sown", p);
                acted = true;
                Log.i("游戏任务🎮[" + meta.name + "]#播种" + str + " 结果="
                        + (japiSuccess(resp) && japiError(resp).isEmpty()
                        ? "成功" : "失败：" + clipText(japiError(resp), 80)));
            }
            if (!acted) {
                long wait = zhangwanNextWaitMs(farm, now);
                if (wait <= 0) {
                    break;
                }
                Thread.sleep(Math.min(wait + 2000, 60000));
            }
        }
    }

    /** 居民位 1/2 当前订单还缺什么：flowerId -> 缺少数量。 */
    private static Map<Integer, Integer> zhangwanDeficit(ZhwFarm farm) {
        Map<Integer, Integer> need = new LinkedHashMap<>();
        for (int slot = 1; slot <= 2; slot++) {
            List<int[]> list = farm.orders.get(slot);
            if (list == null) {
                continue;
            }
            for (int[] item : list) {
                int stock = farm.items.containsKey(item[0]) ? farm.items.get(item[0]) : 0;
                int missing = item[1] - stock;
                if (missing > 0) {
                    int old = need.containsKey(item[0]) ? need.get(item[0]) : 0;
                    if (missing > old) {
                        need.put(item[0], missing);
                    }
                }
            }
        }
        return need;
    }

    /** 选还缺得最多的花来播；都不缺时退回第一个已解锁的花。 */
    private static int zhangwanPickFlower(ZhwFarm farm, Map<Integer, Integer> remaining) {
        int best = 0;
        int bestMissing = 0;
        for (Integer flower : farm.flowers) {
            int missing = remaining.containsKey(flower) ? remaining.get(flower) : 0;
            if (missing > bestMissing) {
                bestMissing = missing;
                best = flower;
            }
        }
        if (best > 0) {
            return best;
        }
        return farm.flowers.isEmpty() ? 50001 : farm.flowers.get(0);
    }

    private static long zhangwanNow(ZhwFarm farm) {
        return System.currentTimeMillis() / 1000L + farm.offset;
    }

    /** 还有多久有地可收（毫秒）；没有在长的地块返回 0。 */
    private static long zhangwanNextWaitMs(ZhwFarm farm, long now) {
        long min = Long.MAX_VALUE;
        for (int[] plot : farm.plots.values()) {
            if (plot[0] != 0 && plot[3] > now) {
                min = Math.min(min, plot[3]);
            }
        }
        return min == Long.MAX_VALUE ? 0 : (min - now) * 1000L;
    }

    /** 把登录/命令响应里的地块、库存、居民订单、服务器时间并入状态。 */
    private static void zhangwanApply(ZhwFarm farm, String resp) {
        if (resp == null || resp.isEmpty()) {
            return;
        }
        JSONObject root;
        try {
            root = new JSONObject(resp.trim());
        } catch (Throwable ignored) {
            return;
        }
        JSONObject a = root.optJSONObject("a");
        JSONObject u = root.optJSONObject("u");
        JSONObject system = a == null ? null : a.optJSONObject("system");
        if (system != null && system.has("t")) {
            farm.offset = system.optLong("t", 0) - System.currentTimeMillis() / 1000L;
        }
        zhangwanApplyItems(farm, a == null ? null : a.optJSONObject("item"));
        zhangwanApplyItems(farm, u == null ? null : u.optJSONObject("item"));
        zhangwanApplyFlower(farm, a == null ? null : a.optJSONObject("flower"));
        zhangwanApplyFlower(farm, u == null ? null : u.optJSONObject("flower"));
        JSONObject user = a == null ? null : a.optJSONObject("user");
        JSONObject mainTask = user == null ? null : user.optJSONObject("mainTask");
        if (mainTask != null) {
            farm.mainTaskId = mainTask.optInt("id", farm.mainTaskId);
            farm.mainTaskNum = mainTask.optInt("num", farm.mainTaskNum);
        }
    }

    private static void zhangwanApplyItems(ZhwFarm farm, JSONObject item) {
        JSONArray list = item == null ? null : item.optJSONArray("list");
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject entry = list.optJSONObject(i);
            if (entry == null) {
                continue;
            }
            int iid = entry.optInt("iid", 0);
            if (iid > 0) {
                farm.items.put(iid, entry.optInt("num", 0));
            }
        }
    }

    private static void zhangwanApplyFlower(ZhwFarm farm, JSONObject flower) {
        if (flower == null) {
            return;
        }
        JSONObject info = flower.optJSONObject("info");
        JSONArray flowers = info == null ? null : info.optJSONArray("flowerList");
        if (flowers != null) {
            for (int i = 0; i < flowers.length(); i++) {
                JSONObject entry = flowers.optJSONObject(i);
                int id = entry == null ? 0 : entry.optInt("id", 0);
                if (id > 0 && !farm.flowers.contains(id)) {
                    farm.flowers.add(id);
                }
            }
        }
        JSONArray produce = flower.optJSONArray("produce");
        if (produce != null) {
            for (int i = 0; i < produce.length(); i++) {
                JSONObject plot = produce.optJSONObject(i);
                if (plot == null) {
                    continue;
                }
                int land = plot.optInt("id", 0);
                if (land <= 0) {
                    continue;
                }
                farm.plots.put(land, new int[]{plot.optInt("flowerId", 0), plot.optInt("water", 0),
                        plot.optInt("gather", 0), plot.optInt("next", 0), plot.optInt("lv", 0)});
            }
        }
        JSONObject land = flower.optJSONObject("land");
        String open = land == null ? "" : land.optString("open", "");
        if (!open.isEmpty()) {
            farm.landOpen.clear();
            for (String part : open.split("\\|")) {
                try {
                    farm.landOpen.add(Integer.parseInt(part.trim()));
                } catch (Throwable ignored) {
                }
            }
        }
        JSONObject arrange = flower.optJSONObject("arrange");
        JSONArray stand = arrange == null ? null : arrange.optJSONArray("flowerStand");
        if (stand != null) {
            for (int i = 0; i < stand.length(); i++) {
                JSONObject entry = stand.optJSONObject(i);
                if (entry != null) {
                    farm.arrangeStand.put(entry.optInt("pos", 0), entry.optInt("arrangeId", 0));
                }
            }
        }
        JSONObject foster = info == null ? null : info.optJSONObject("foster");
        if (foster != null) {
            farm.fosterSeedId = foster.optInt("seedId", 0);
        }
        JSONObject resident = flower.optJSONObject("resident");
        JSONArray orders = resident == null ? null : resident.optJSONArray("orderList");
        if (orders != null) {
            for (int i = 0; i < orders.length(); i++) {
                JSONObject order = orders.optJSONObject(i);
                if (order == null) {
                    continue;
                }
                int slot = order.optInt("id", 0);
                // 只关心 1/2 两个可完成的居民位；3~8 是固定展示位
                if (slot < 1 || slot > 2) {
                    continue;
                }
                List<int[]> need = new ArrayList<>();
                try {
                    JSONArray items = new JSONArray(order.optString("list", "[]"));
                    for (int j = 0; j < items.length(); j++) {
                        JSONObject entry = items.optJSONObject(j);
                        if (entry == null) {
                            continue;
                        }
                        need.add(new int[]{entry.optInt("id", 0), entry.optInt("num", 0)});
                    }
                } catch (Throwable ignored) {
                }
                farm.orders.put(slot, need);
            }
        }
    }

    /** 会话失效类错误：需要换新 authCode 重新登录。 */
    private static boolean zhangwanNeedRelogin(String err) {
        return err.contains("登录") || err.contains("token") || err.contains("TOKEN")
                || err.contains("失效") || err.contains("session") || err.contains("SESSION");
    }

    /** 发一条 japi.php 命令：body=base64(JSON)，node 值同样取 base64 串签名。 */
    private static String zhangwanCommand(String appId, String sid, String uid, String token,
                                          String module, String command, JSONObject p, String pf,
                                          String serverKey) throws Exception {
        JSONObject body = new JSONObject();
        body.put("m", module);
        body.put("c", command);
        body.put("p", p);
        String b64 = Base64.encodeToString(body.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String time = String.valueOf(System.currentTimeMillis() / 1000);
        String safeUid = uid == null ? "" : uid;
        String safeToken = token == null ? "" : token;
        String sn = md5(b64 + safeUid + safeToken + time + serverKey);
        String base = tableUrl(appId, "submit", 0,
                "https://fruitzfb.jinzewenhua.com/cmd/japi.php");
        String url = base + "?sid=" + sid + "&uid=" + safeUid + "&token=" + safeToken
                + "&pf=" + pf + "&lang=zh_cn&time=" + time + "&sn=" + sn;
        Map<String, String> cmdHeaders = new LinkedHashMap<>();
        cmdHeaders.put("content-type", "application/x-www-form-urlencoded");
        cmdHeaders.put("user-agent", dynamicUa());
        return post(url, b64, cmdHeaders);
    }

    /** japi.php 顶层 {@code s:1} 视为成功。 */
    private static boolean japiSuccess(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        try {
            return new JSONObject(resp.trim()).optInt("s", 0) == 1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 取 japi.php 的业务错误：成功响应不带 err，但「成熟时间还没到」这类失败
     * 仍会返回 {@code s:1}，原因在 {@code a.window.system.err.msg}。
     */
    private static String japiError(String resp) {
        if (resp == null || resp.isEmpty()) {
            return "空响应";
        }
        try {
            JSONObject root = new JSONObject(resp.trim());
            JSONObject a = root.optJSONObject("a");
            JSONObject window = a == null ? null : a.optJSONObject("window");
            JSONObject system = window == null ? null : window.optJSONObject("system");
            JSONObject err = system == null ? null : system.optJSONObject("err");
            if (err != null) {
                return err.optString("msg", "错误");
            }
            return root.optString("msg", "");
        } catch (Throwable ignored) {
            return "响应不是 JSON";
        }
    }

    private static String clipText(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "...";
    }

    private static String post(String url, String body, Map<String, String> headers) throws Exception {
        return request("POST", url, body, headers);
    }

    // ============ 厂商日志砍量（2026-12-18）：正常一行，失败首包交诊断 ============
    // 以前每次交换整包请求+整包响应进运行日志，本地一份窄名单脱敏根本兜不住
    // （冰河的 jwttoken/userPwd/ip 全明文，12-17 复审 145 次）。现在请求层只记
    // 一行结果并把这次交换存在本线程，成败由调用方判——判失败才调 vendorFailure，
    // 原始返回经 AntGameLog 长诊断去重、脱敏截约 4KB 进异常日志（首包留全，后续同类只计数）。
    // 脱敏规则全仓只有 Log.desensitize 一份，这里不再写第二份名单。
    // 游戏中心（GameCenterMiniGameReporter）共用这两个入口。

    private static final class VendorExchange {
        final String method;
        final String url;
        final String requestBody;
        final String headerKeys;
        final int httpCode;
        final long elapsedMs;
        final String responseBody;

        VendorExchange(String method, String url, String requestBody, String headerKeys,
                       int httpCode, long elapsedMs, String responseBody) {
            this.method = method;
            this.url = url;
            this.requestBody = requestBody;
            this.headerKeys = headerKeys;
            this.httpCode = httpCode;
            this.elapsedMs = elapsedMs;
            this.responseBody = responseBody;
        }
    }

    private static final ThreadLocal<VendorExchange> LAST_VENDOR_EXCHANGE = new ThreadLocal<>();

    private static final java.util.regex.Pattern VENDOR_CODE = java.util.regex.Pattern.compile(
            "\"(?:code|retCode|resultCode|errCode|errorCode)\"\\s*:\\s*\"?(-?\\d+)");
    private static final java.util.regex.Pattern VENDOR_STATUS = java.util.regex.Pattern.compile(
            "\"(?:status|success)\"\\s*:\\s*\"?([A-Za-z0-9_-]+)");
    private static final java.util.regex.Pattern VENDOR_MSG = java.util.regex.Pattern.compile(
            "\"(?:msg|message|errMsg|errorMsg|desc)\"\\s*:\\s*\"([^\"]{1,80})\"");
    private static final java.util.regex.Pattern VENDOR_ACTION = java.util.regex.Pattern.compile(
            "action_code\"?\\s*[:=]\\s*\"?([A-Za-z0-9_-]{1,60})");
    private static final java.util.regex.Pattern VENDOR_APP_ID = java.util.regex.Pattern.compile(
            "(?:appId|app_id|appid)\"?\\s*[:=]\\s*\"?(\\d{5,16})");

    private static String vendorField(java.util.regex.Pattern pattern, String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** URL 去查询串（授权码常拼在查询里）：路径原样，查询只留键名 */
    private static String vendorUrlLabel(String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        if (q < 0) return url;
        StringBuilder keys = new StringBuilder();
        for (String pair : url.substring(q + 1).split("&")) {
            String key = pair.split("=", 2)[0];
            if (!key.isEmpty()) keys.append(keys.length() == 0 ? "" : ",").append(key);
        }
        return url.substring(0, q) + (keys.length() == 0 ? "" : "?[" + keys + "]");
    }

    /**
     * 记一次厂商交换：一行结果进运行日志（接口/HTTP/业务码/状态/文案/action/appId/
     * 耗时/包大小，排查要的都在；没业务码的厂商回退 status/msg），
     * 整包只存在本线程等调用方判成败，不落盘。
     */
    public static void recordVendorExchange(String method, String url, String requestBody,
                                            Map<String, String> headers, int httpCode,
                                            long elapsedMs, String responseBody) {
        String headerKeys = headers == null ? "" : String.join(",", headers.keySet());
        LAST_VENDOR_EXCHANGE.set(new VendorExchange(method, url, requestBody, headerKeys,
                httpCode, elapsedMs, responseBody == null ? "" : responseBody));
        String code = vendorField(VENDOR_CODE, responseBody);
        String status = vendorField(VENDOR_STATUS, responseBody);
        String msg = vendorField(VENDOR_MSG, responseBody);
        String action = vendorField(VENDOR_ACTION, requestBody);
        String appId = vendorField(VENDOR_APP_ID, (url == null ? "" : url) + " "
                + (requestBody == null ? "" : requestBody));
        StringBuilder line = new StringBuilder("厂商 ").append(method).append(' ')
                .append(vendorUrlLabel(url))
                .append(" HTTP=").append(httpCode < 0 ? "异常" : String.valueOf(httpCode));
        if (code != null) line.append(" code=").append(code);
        if (status != null) line.append(" status=").append(status);
        if (action != null) line.append(" action=").append(action);
        if (appId != null) line.append(" appId=").append(appId);
        line.append(" 耗时=").append(elapsedMs).append("ms")
                .append(" 请求=").append(requestBody == null ? 0
                        : requestBody.getBytes(StandardCharsets.UTF_8).length).append('B')
                .append(" 响应=").append(responseBody == null ? 0
                        : responseBody.getBytes(StandardCharsets.UTF_8).length).append('B');
        if (msg != null) line.append(" msg=").append(msg.replace('\n', ' '));
        if (httpCode < 0 && responseBody != null) {
            line.append(' ').append(responseBody.replace('\n', ' '));
        }
        AntGameLog.runtime(line.toString());
    }

    /**
     * 调用方判失败的统一出口：原始返回交 AntGameLog 长诊断（去重只留首包、框架脱敏截约 4KB、
     * 运行日志一行摘要带诊断编号），不再整包进运行日志。接口/耗时/关键参数取本线程
     * 最近一次交换；失败包跟最近交换对不上时明说，不拿别人的参数冒充。
     * 请求头只记键名——值里是 authorization 一类凭据，脱敏也未必兜得住短 token。
     */
    public static void vendorFailure(String message, Object rawResponse) {
        String raw = rawResponse == null ? "" : String.valueOf(rawResponse);
        VendorExchange exchange = LAST_VENDOR_EXCHANGE.get();
        boolean matches = exchange != null && !exchange.responseBody.isEmpty()
                && (raw.startsWith(exchange.responseBody.substring(
                                0, Math.min(120, exchange.responseBody.length())))
                        || exchange.responseBody.startsWith(
                                raw.substring(0, Math.min(120, raw.length()))));
        String code = vendorField(VENDOR_CODE, raw);
        String serverMsg = vendorField(VENDOR_MSG, raw);
        String msg = AntGameLog.clean(message)
                + (serverMsg == null || message.contains(serverMsg)
                        ? "" : "（服务端文案：" + serverMsg + "）");
        if (!matches) {
            AntGameLog.diagnose("厂商调用", "厂商接口（最近交换与失败包对不上）",
                    code == null ? "UNKNOWN" : code, msg, raw,
                    "按调用方原流程跳过/重试，定论交调用方",
                    AntGameLog.expected(msg) || AntGameLog.expected(raw),
                    1, -1L,
                    "最近交换与失败包对不上，不冒用其参数；失败包长度=" + raw.length(),
                    "厂商接口成功并确认结果", msg);
            return;
        }
        AntGameLog.diagnose("厂商调用",
                exchange.method + " " + vendorUrlLabel(exchange.url),
                code != null ? code : "HTTP " + exchange.httpCode,
                msg, raw, "按调用方原流程跳过/重试，定论交调用方",
                AntGameLog.expected(msg) || AntGameLog.expected(raw),
                1, exchange.elapsedMs,
                "URL=" + exchange.url + "\n请求头键=" + exchange.headerKeys
                        + "\n请求体=" + (exchange.requestBody == null ? "" : exchange.requestBody),
                "厂商接口成功并确认结果", msg);
    }

    private static String request(String method, String url, String body,
                                  Map<String, String> headers) throws Exception {
        long startAt = System.currentTimeMillis();
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod(method);
            if (body != null && !body.isEmpty()) {
                conn.setDoOutput(true);
            }
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            if (body != null && !body.isEmpty()) {
                try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                    writer.write(body);
                }
            }
            int code = conn.getResponseCode();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    code >= 200 && code <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            conn.disconnect();
            recordVendorExchange(method, url, body, headers, code,
                    System.currentTimeMillis() - startAt, sb.toString());
            return sb.toString();
        } catch (Exception e) {
            recordVendorExchange(method, url, body, headers, -1,
                    System.currentTimeMillis() - startAt, "异常：" + e);
            throw e;
        }
    }

    private static final OkHttpClient OK_HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build();
    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");

    /**
     * GET 带 JSON 体（XR 的 Http.get(url, JSON.stringify(body), headers) 原样形态）。
     * HttpURLConnection 做不到 GET 带体，所以 raiyantway 登录走 OkHttp；
     * 日志口径与 {@link #request(String, String, String, Map)} 一致。
     */
    private static String requestGetWithBody(String url, String jsonBody,
                                             Map<String, String> headers) throws Exception {
        long startAt = System.currentTimeMillis();
        try {
            Request.Builder builder = new Request.Builder().url(url);
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                    builder.addHeader(entry.getKey(), entry.getValue());
                }
            }
            builder.method("GET", RequestBody.create(jsonBody, JSON_MEDIA));
            String respBody;
            int httpCode;
            try (Response response = OK_HTTP.newCall(builder.build()).execute()) {
                httpCode = response.code();
                respBody = response.body() == null ? "" : response.body().string();
            }
            recordVendorExchange("GET", url, jsonBody, headers, httpCode,
                    System.currentTimeMillis() - startAt, respBody);
            return respBody;
        } catch (Exception e) {
            recordVendorExchange("GET", url, jsonBody, headers, -1,
                    System.currentTimeMillis() - startAt, "异常：" + e);
            throw e;
        }
    }
}
