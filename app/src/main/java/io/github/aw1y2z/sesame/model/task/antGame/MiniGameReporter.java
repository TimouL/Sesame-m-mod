package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.task.antMember.GameCenterMiniGameReporter;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 过关类小游戏进度上报的共享入口（0.1853）。
 * <p>移植自 byff/Sesame-M 的 GameCenter（小游戏进度上报部分）与 Sesame-AG 同名实现：
 * 不是真的玩游戏，是协议层上报——拿支付宝动态 authCode 登录游戏厂商自己的服务器，
 * 把“通关”动作直接 POST 给厂商的 gameAction 接口，厂商记下进度，任务就完成。
 * <p>各模块只写自己的“胶水代码”（从本模块任务列表里抠出游戏身份与动作描述），然后调这里：
 * P2E 是 appId + gameActionDesc；芝麻树是 jumpUrl 里的 appId + subTitle（如“通2关”）；
 * 金豆乐园等后续模块按各自任务结构来。不要各自复制上报逻辑。
 * <p>上报逻辑（两条路，与 byff 的 GameCenter.reportMiniGame / reportVendorMiniGame 完全一致）：
 * <ul>
 *     <li>21 款表（GameCenterMiniGameReporter.specOf）：按动作码上报 need = ceil(target / every) 次。</li>
 *     <li>其余游戏回落到 136 款通用表（MiniGameVendorReporter）：按标题+描述匹配动作码，上报 need 次。</li>
 * </ul>
 * <p>0.1854 补充（择优修订）：
 * <ul>
 *     <li>上报前先走 XR 的完整会话：支付宝 enterGame + GAME_FIRST_FRAME（见 establishGameSession），
 *     两个 RPC 各自 try/catch，失败不阻断上报。</li>
 *     <li>reportMiniGameByJumpUrl(jumpUrl, subTitle, channel)：给 jumpUrl + 动作描述就能上报，
 *     XR handleGame 风格，appId 从 jumpUrl 抠。</li>
 *     <li>快照自动更新（maybeAutoUpdateTable）：MagicBox 开关开且 URL 非空时，每轮开始时每天最多拉一次
 *     MiniGameTaskTable.json，校验通过才替换磁盘表并重载；失败保留旧表、不阻断本轮。</li>
 * </ul>
 * <p>已知限制：
 * <ul>
 *     <li>动态 authCode 登录失败的游戏直接跳过，不兜底——byff 原版的缓存凭据是他自己账号抓的，
 *     移植时已全部去掉（见 GameCenterMiniGameReporter 的说明）。这关我很行（dianwanshidai）
 *     的 code-invalid 根因在 0.1854 修了：byff 把 authCode 发到了登录接口，XR 的登录包体
 *     根本不带 authCode（事件体），authCode 只在每次提交时新取一次（见两处 dianwanshidai 实现）。</li>
 *     <li>表是 2026-11-04 的静态快照（MiniGameTaskTable，tableRev=gametask20261126u1），
 *     游戏/动作码会随厂商更新过期；0.1854 起可用快照自动更新从用户指定地址拉新表。</li>
 *     <li>上报只表示“已向厂商提交进度”，任务是否完成一律以各模块自己的任务列表复核为准
 *     （调用方用 TaskAttemptPolicy 探针或重拉列表确认，不要只信这里的 ok）。</li>
 * </ul>
 */
public class MiniGameReporter {

    private static final String TAG = "MiniGameReporter";

    /** 上报结果：成功/失败与原因（调用方据此决定 DONE / RETRY / UNABLE）。 */
    public static final class Result {
        /** 是否按需上报完成（21 款：done >= need；通用表：report() 回 true）。 */
        public final boolean ok;
        /** ok 时为成功摘要；失败时为原因（UNABLE 的两种：无上报通道、动作码无法确定；其余为可重试的失败）。 */
        public final String reason;
        /** 游戏名（查到时，否则为空）。 */
        public final String game;
        /** 使用的动作码（查到时，否则为空）。 */
        public final String action;
        /** 实际成功上报次数（0.1854 起通用表路径也回真实次数）。 */
        public final int done;
        /** 需要上报次数。 */
        public final int need;
        /** true=无上报通道/动作码无法确定（调用方应记 UNABLE，当日不再试）；false=可重试的失败。 */
        public final boolean unsupported;

        private Result(boolean ok, String reason, String game, String action, int done, int need, boolean unsupported) {
            this.ok = ok;
            this.reason = reason;
            this.game = game;
            this.action = action;
            this.done = done;
            this.need = need;
            this.unsupported = unsupported;
        }

        public static Result ok(String game, String action, int done, int need) {
            return new Result(true, "厂商进度已上报 " + done + "/" + need, game, action, done, need, false);
        }

        public static Result fail(String reason, String game, String action, int done, int need, boolean unsupported) {
            return new Result(false, reason, game, action, done, need, unsupported);
        }
    }

    /** 该游戏是否有已知上报通道（21 款表或通用表）。无通道的不要调上报，直接记 UNABLE。 */
    public static boolean supports(String appId) {
        if (appId == null || appId.isEmpty()) {
            return false;
        }
        return GameCenterMiniGameReporter.supports(appId) || MiniGameVendorReporter.supports(appId);
    }

    /** 21 款表里该游戏的标题（查不到返回空串）。 */
    public static String gameTitle(String appId) {
        GameCenterMiniGameReporter.Spec spec = GameCenterMiniGameReporter.specOf(appId);
        return spec == null ? "" : spec.title;
    }

    /**
     * 上报一次过关进度（默认频道：游戏中心赚现金频道）。
     *
     * @param appId      小游戏的支付宝小程序 appId（游戏身份）
     * @param actionDesc 动作描述，如“通过2关”“通3关”“完成5次对局”（次数从这里取）
     * @param title      任务标题（日志用；通用表路径还会用它匹配动作码）
     */
    public static Result reportMiniGame(String appId, String actionDesc, String title) {
        return reportMiniGame(appId, actionDesc, title, null, null);
    }

    /**
     * 上报一次过关进度。
     *
     * @param appId      小游戏的支付宝小程序 appId（游戏身份）
     * @param actionDesc 动作描述，如“通过2关”“通3关”“完成5次对局”（次数从这里取）
     * @param title      任务标题（日志用；通用表路径还会用它匹配动作码）
     * @param channel    上报频道：null 用游戏中心默认频道；金豆乐园等场景传自己的频道
     *                   （如 "goldenbean"，否则游戏服接受上报但支付宝侧权益不推进）
     * @param listTitle  任务列表来源（仅日志分流用，如 "MagicBoxP2eTaskList"；可为 null）
     * @param format     厂商登录/上报格式（见 {@link MiniGameTaskTable#formatOf(String)}），
     *                   只对 gamesapi2（aslk2018）生效；调用方（路由器）按表解析后传入，
     *                   本方法只透传，不决定格式；格式未知时 gamesapi2 路径直接返回失败
     *                   （见 MiniGameVendorReporter.report），不回落
     */
    public static Result reportMiniGame(String appId, String actionDesc, String title, String channel, String listTitle, String format) {
        if (appId == null || appId.isEmpty()) {
            return Result.fail("缺 appId，无法上报", "", "", 0, 0, true);
        }
        String desc = actionDesc == null ? "" : actionDesc;
        String name = title == null ? "" : title;
        // 0.1854①：上报前先走 XR 的完整会话（enterGame + 首帧），有通道的游戏才做
        if (supports(appId)) {
            establishGameSession(appId, channel);
        }
        // 21 款表优先（与 byff GameCenter.reportMiniGame 一致）
        GameCenterMiniGameReporter.Spec spec = GameCenterMiniGameReporter.specOf(appId);
        if (spec != null) {
            String action = miniGameAction(spec, desc);
            if (action.isEmpty()) {
                Log.i(TAG, "游戏中心🎮[" + spec.title + "]#消除任务未配置 xiaochu 动作码，跳过");
                return Result.fail("消除任务未配置 xiaochu 动作码", spec.title, "", 0, 0, true);
            }
            int target = GameCenterMiniGameReporter.requiredTimes(desc);
            int every = MiniGameTaskTable.everyOf(appId, action);
            int need = Math.max(1, (target + every - 1) / every);
            Log.i(TAG, "游戏中心🎮[" + spec.title + "]厂商上报开始：action=" + action
                    + " 次数=" + need + " 目标=" + target + " every=" + every + " 描述=" + desc);
            int done = 0;
            try {
                if (channel != null && !channel.isEmpty()) {
                    GameCenterMiniGameReporter.setChannelOverride(channel);
                }
                done = GameCenterMiniGameReporter.report(spec.withAction(action), need, format);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            } finally {
                GameCenterMiniGameReporter.setChannelOverride(null);
            }
            if (done >= need) {
                Log.i(TAG, "游戏中心🎮[" + spec.title + "]#厂商进度已上报 " + done + "/" + need);
                return Result.ok(spec.title, action, done, need);
            }
            if (done == 0) {
                return Result.fail("厂商上报未完成(0/" + need + ")", spec.title, action, 0, need, false);
            }
            return Result.fail("厂商上报未完成(" + done + "/" + need + ")", spec.title, action, done, need, false);
        }
        // 通用表兜底（与 byff GameCenter.reportVendorMiniGame 一致）
        if (MiniGameVendorReporter.supports(appId)) {
            String action = MiniGameVendorReporter.resolveAction(appId, name + " " + desc);
            int target = GameCenterMiniGameReporter.requiredTimes(desc);
            int every = MiniGameTaskTable.everyOf(appId, action);
            int need = Math.max(1, (target + every - 1) / every);
            Log.i(TAG, "游戏中心🎮[" + name + "]厂商上报开始(通用表)："
                    + MiniGameVendorReporter.vendorName(appId)
                    + " action=" + action + " 次数=" + need + " 目标=" + target + " every=" + every
                    + " 描述=" + desc);
            int done = 0;
            try {
                done = MiniGameVendorReporter.report(appId, name,
                        (channel == null || channel.isEmpty()) ? GameCenterMiniGameReporter.CHANNEL : channel,
                        action, need, listTitle == null ? "" : listTitle, format);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
            if (done >= need) {
                Log.i(TAG, "游戏中心🎮[" + name + "]#厂商进度已上报 " + done + "/" + need);
                return Result.ok(MiniGameTaskTable.name(appId), action, done, need);
            }
            if (done == 0) {
                return Result.fail("厂商上报失败(通用表)", MiniGameTaskTable.name(appId), action, 0, need, false);
            }
            Log.i(TAG, "游戏中心🎮[" + name + "]#厂商进度部分上报 " + done + "/" + need);
            return Result.fail("厂商上报部分完成(" + done + "/" + need + ")",
                    MiniGameTaskTable.name(appId), action, done, need, false);
        }
        return Result.fail("无已知厂商上报通道", MiniGameTaskTable.name(appId), "", 0, 0, true);
    }

    /**
     * 上报一次过关进度（未传格式时按表解析，见 {@link MiniGameTaskTable#formatOf(String)}；
     * 路由器调用方应传已解析的格式，用上面六参版）。
     */
    public static Result reportMiniGame(String appId, String actionDesc, String title, String channel, String listTitle) {
        String format = appId == null ? "" : MiniGameTaskTable.formatOf(appId);
        return reportMiniGame(appId, actionDesc, title, channel, listTitle, format);
    }

    /**
     * 共享入口重载（0.1854⑥，低优）：给 jumpUrl + 动作描述就能上报，XR handleGame 风格。
     * 从 jumpUrl 抠 appId；动作描述同时当标题用（动作匹配靠表里的游戏名 + 描述里的中文关键词）。
     * jumpUrl 里没有 appId 时返回失败，不抛异常。本版先加入口，现有两个调用方（P2E、芝麻树）不动。
     * <p>格式由调用方从表解析后传入（见 {@link MiniGameTaskTable#formatOf(String)}），
     * 只对 gamesapi2（aslk2018）生效；格式未知时 gamesapi2 路径直接返回失败，不回落。
     */
    public static Result reportMiniGameByJumpUrl(String jumpUrl, String subTitle, String channel, String format) {
        String appId = "";
        if (jumpUrl != null && !jumpUrl.isEmpty()) {
            Matcher m = Pattern.compile("appId=(\\d+)").matcher(jumpUrl);
            if (m.find()) {
                appId = m.group(1);
            }
        }
        if (appId.isEmpty()) {
            return Result.fail("jumpUrl 里没有 appId，无法上报", "", "", 0, 0, true);
        }
        String desc = subTitle == null ? "" : subTitle;
        return reportMiniGame(appId, desc, desc, channel, null, format);
    }

    /** 未传格式时按表解析（见 {@link MiniGameTaskTable#formatOf(String)}）。 */
    public static Result reportMiniGameByJumpUrl(String jumpUrl, String subTitle, String channel) {
        String appId = "";
        if (jumpUrl != null && !jumpUrl.isEmpty()) {
            Matcher m = Pattern.compile("appId=(\\d+)").matcher(jumpUrl);
            if (m.find()) {
                appId = m.group(1);
            }
        }
        String format = appId.isEmpty() ? "" : MiniGameTaskTable.formatOf(appId);
        return reportMiniGameByJumpUrl(jumpUrl, subTitle, channel, format);
    }

    /**
     * 会话建立（0.1854①，高优）：上报前先走 XR 的完整会话——支付宝 enterGame + GAME_FIRST_FRAME。
     * 参数取自 GameTask.js 反编译函数 [110] db（~5600–5620 行），与 AntOrchardGameStayTask 里
     * 的同名 RPC 是一回事，只是这里用 XR 的参数值（paladinxVersion 2.2.13、CH_INFO zfbhy_mc_wkenoz66）。
     * 两个 RPC 各自 try/catch，失败只记日志、不阻断上报（XR 同款容错）。
     * 0.1879：请求体包一层数组（XR 真包与 mod 内其他调用方都是 [{...}] 形式；裸对象时
     * NewRpcBridge 回 errorNo 3“当前网络不可用”，会话六次全败而厂商上报照常 code=1，
     * 农场从此不记账）。判响应 success:true 并记一行会话结果，失败可见。
     * 0.1880：改为 public，供芝麻信用等其他模块在上报前为游戏任务建会话（与农场同款）。
     */
    public static void establishGameSession(String appId, String channel) {
        String scene = channel == null || channel.isEmpty() ? GameCenterMiniGameReporter.CHANNEL : channel;
        String gameVersion = MiniGameTaskTable.version(appId);
        boolean enterOk = false;
        boolean frameOk = false;
        String enterErr = "";
        String frameErr = "";
        try {
            JSONObject enter = new JSONObject();
            enter.put("actionCode", "enterGame");
            enter.put("gameId", appId);
            enter.put("paladinxVersion", "2.2.13");
            enter.put("source", "gameFramework");
            String enterResp = ApplicationHook.requestString(
                    "com.alipay.gamecenteruprod.biz.rpc.v3.submitUserAction", "[" + enter.toString() + "]");
            enterOk = isRpcSuccess(enterResp);
            if (!enterOk) {
                enterErr = shortErr(enterResp);
            }
        } catch (Throwable t) {
            enterErr = String.valueOf(t.getMessage());
            Log.i(TAG, "游戏任务🎮会话建立 enterGame 异常（不阻断上报）：" + t.getMessage());
        }
        try {
            JSONObject firstFrame = new JSONObject();
            firstFrame.put("appId", appId);
            firstFrame.put("eventId", "GAME_FIRST_FRAME");
            firstFrame.put("source", "paladinx_auto");
            firstFrame.put("idempotentNo", "platform_" + System.currentTimeMillis() + "_"
                    + (long) (Math.random() * 1e17) + "_0");
            JSONObject attr = new JSONObject();
            attr.put("ALIVE_ENTER", "0");
            attr.put("CH_INFO", "zfbhy_mc_wkenoz66");
            attr.put("CPS_ID", "unknown");
            attr.put("GAME_VERSION", gameVersion == null ? "" : gameVersion);
            attr.put("PALADINX_VERSION", "2.2.13");
            attr.put("PLAY_SCENE", "NORMAL");
            attr.put("SCENE_ID", scene);
            firstFrame.put("eventAttrMap", attr);
            String frameResp = ApplicationHook.requestString(
                    "com.alipay.gameevent.biz.rpc.submitEvent", "[" + firstFrame.toString() + "]");
            frameOk = isRpcSuccess(frameResp);
            if (!frameOk) {
                frameErr = shortErr(frameResp);
            }
        } catch (Throwable t) {
            frameErr = String.valueOf(t.getMessage());
            Log.i(TAG, "游戏任务🎮会话建立 GAME_FIRST_FRAME 异常（不阻断上报）：" + t.getMessage());
        }
        Log.i(TAG, "游戏任务🎮会话建立[" + MiniGameTaskTable.name(appId) + "]#enterGame="
                + (enterOk ? "成功" : "失败" + enterErr) + "，首帧="
                + (frameOk ? "成功" : "失败" + frameErr) + "（失败不阻断厂商上报，结果以任务列表为准）");
    }

    /** RPC 响应是否成功（桥返回的 JSON 含 "success":true）。 */
    private static boolean isRpcSuccess(String resp) {
        return resp != null && resp.contains("\"success\":true");
    }

    /** 失败响应截断（前 200 字，只含错误码与消息，不含任何 token/UID/授权码值）。 */
    private static String shortErr(String resp) {
        if (resp == null || resp.isEmpty()) {
            return "（无响应）";
        }
        String s = resp.length() > 200 ? resp.substring(0, 200) + "..." : resp;
        return "（" + s + "）";
    }

    /** 快照更新的每日尝试记录文件（与表同目录，内容 {"lastCheckDate":"yyyy-MM-dd"}）。 */
    private static final String TABLE_UPDATE_STATE_FILE = "MiniGameTableUpdate.json";

    /**
     * 本地快照自动更新（0.1854⑦，高优）：开关开且 URL 非空时，每天最多拉一次。
     * 校验通过（能解析、tableRev 比当前新、游戏数 &gt; 0、前几条结构抽查有 appId + 动作）
     * 才替换磁盘 JSON 并重载表；失败保留旧表、只记日志，绝不阻断本轮。
     * 由 MagicBox 在 P2E 轮次开始时调用（开关与 URL 字段在 MagicBox，表是全模块共享的）。
     * 不在手机上跑 QuickJS、不把解析脚本塞进 APK；JSON 由解析脚本（~/workspace/tools/gametask-parse.py）
     * 离线生成后放到用户指定的地址。
     */
    public static void maybeAutoUpdateTable(boolean enabled, String url) {
        if (!enabled || url == null || url.trim().isEmpty()) {
            return;
        }
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
        try {
            File stateFile = tableUpdateStateFile();
            if (stateFile != null && stateFile.exists()) {
                String state = FileUtil.readFromFile(stateFile).trim();
                if (state.contains("\"" + today + "\"") || state.equals(today)) {
                    return; // 今天已尝试过
                }
            }
        } catch (Throwable ignored) {
        }
        // 先记今天已尝试（成功失败都只算一次），再拉取
        markTableUpdateAttempted(today);
        try {
            String body = httpGet(url.trim(), 15000);
            if (body == null || body.trim().isEmpty()) {
                Log.i(TAG, "游戏任务🎮快照更新：地址返回为空，保留旧表（"
                        + MiniGameTaskTable.currentTableRevision() + "）");
                return;
            }
            java.util.List<MiniGameTaskTable.Game> games = MiniGameTaskTable.parseTableJson(body);
            if (games == null || games.isEmpty()) {
                Log.i(TAG, "游戏任务🎮快照更新：JSON 无法解析，保留旧表");
                return;
            }
            String newRev = "";
            for (MiniGameTaskTable.Game g : games) {
                String rev = g.params.get("tableRev");
                if (rev != null && !rev.isEmpty() && rev.compareTo(newRev) > 0) {
                    newRev = rev;
                }
            }
            // 结构抽查：前 5 条必须有 appId + 动作（个别游戏本身无动作，如女孩与海，不全量校验）
            int sample = Math.min(5, games.size());
            for (int i = 0; i < sample; i++) {
                MiniGameTaskTable.Game g = games.get(i);
                if (g.appId == null || g.appId.isEmpty() || g.actions == null || g.actions.isEmpty()) {
                    Log.i(TAG, "游戏任务🎮快照更新：抽查第 " + (i + 1) + " 条缺 appId 或动作，保留旧表");
                    return;
                }
            }
            String currentRev = MiniGameTaskTable.currentTableRevision();
            if (newRev.isEmpty() || newRev.compareTo(currentRev) <= 0) {
                Log.i(TAG, "游戏任务🎮快照更新：新表版本 " + (newRev.isEmpty() ? "未知" : newRev)
                        + " 不比当前新（" + currentRev + "），保留旧表");
                return;
            }
            if (MiniGameTaskTable.replaceTableFromJson(body)) {
                Log.i(TAG, "游戏任务🎮快照更新成功：表 " + currentRev + " → " + newRev
                        + "，共 " + games.size() + " 款游戏");
            } else {
                Log.i(TAG, "游戏任务🎮快照更新：替换失败，保留旧表（" + currentRev + "）");
            }
        } catch (Throwable t) {
            Log.i(TAG, "游戏任务🎮快照更新异常，保留旧表：" + t.getMessage());
        }
    }

    private static File tableUpdateStateFile() {
        try {
            File tableFile = FileUtil.getMiniGameTaskTableFile();
            if (tableFile == null || tableFile.getParentFile() == null) {
                return null;
            }
            return new File(tableFile.getParentFile(), TABLE_UPDATE_STATE_FILE);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void markTableUpdateAttempted(String today) {
        try {
            File stateFile = tableUpdateStateFile();
            if (stateFile != null) {
                FileUtil.write2File("{\"lastCheckDate\":\"" + today + "\"}", stateFile);
            }
        } catch (Throwable ignored) {
        }
    }

    /** GET 一个 URL（15 秒超时），返回响应体；失败返回 null。 */
    private static String httpGet(String url, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.i(TAG, "游戏任务🎮快照更新：HTTP " + code + "，保留旧表");
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } catch (Throwable t) {
            Log.i(TAG, "游戏任务🎮快照更新：请求失败，保留旧表：" + t.getMessage());
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * 21 款表里的动作选择（与 byff GameCenter.miniGameAction 一致）：
     * 非消除任务直接用表里的 action；消除类（描述含“消除/消消”）优先解析出 xiaochu 动作码，
     * 解析不到则用表的备用 action（altAction），都没有就返回空串（调用方记 UNABLE）。
     */
    private static String miniGameAction(GameCenterMiniGameReporter.Spec spec, String actionDesc) {
        if (!actionDesc.contains("消除") && !actionDesc.contains("消消")) {
            return spec.action;
        }
        String resolved = MiniGameVendorReporter.resolveAction(spec.appId, actionDesc);
        if (resolved.contains("_xiaochu")) {
            return resolved;
        }
        if (spec.altAction != null && spec.altAction.contains("_xiaochu")) {
            return spec.altAction;
        }
        return "";
    }
}
