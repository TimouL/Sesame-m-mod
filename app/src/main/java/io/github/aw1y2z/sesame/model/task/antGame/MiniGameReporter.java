package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.task.antMember.GameCenterMiniGameReporter;
import io.github.aw1y2z.sesame.model.task.antOrchard.AntOrchardRpcCall;
import io.github.aw1y2z.sesame.model.task.callapp.HandleTaskCall;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.MessageUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
        /** true=预期状态跳过（材料不足等）：不算失败、不进自动拉黑。 */
        public final boolean skipped;

        private Result(boolean ok, String reason, String game, String action, int done, int need, boolean unsupported) {
            this(ok, reason, game, action, done, need, unsupported, false);
        }

        private Result(boolean ok, String reason, String game, String action, int done, int need,
                       boolean unsupported, boolean skipped) {
            this.ok = ok;
            this.reason = reason;
            this.game = game;
            this.action = action;
            this.done = done;
            this.need = need;
            this.unsupported = unsupported;
            this.skipped = skipped;
        }

        public static Result ok(String game, String action, int done, int need) {
            return new Result(true, "厂商进度已上报 " + done + "/" + need, game, action, done, need, false);
        }

        public static Result fail(String reason, String game, String action, int done, int need, boolean unsupported) {
            return new Result(false, reason, game, action, done, need, unsupported);
        }

        public static Result skipped(String reason, String game, String action, int done, int need) {
            return new Result(false, reason, game, action, done, need, false, true);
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
     * <p>0.1885：厂商适配器（见 MiniGameVendorReporter 顶部注册表与 spec-0.1885 §1）：
     * 登录与上报的格式由各厂商的 loginXxx/submitXxx 各自决定，不再传 {@code format}。
     * 会话建立（enterGame + 首帧）：21 款表路径在这里建一次；通用表路径在
     * MiniGameVendorReporter.report() 循环内建（照 XR db [110]，会话与登录配对）。
     */
    public static Result reportMiniGame(String appId, String actionDesc, String title, String channel, String listTitle) {
        return reportMiniGame(appId, actionDesc, title, channel, listTitle, false);
    }

    /**
     * 上报一次过关进度（带 F-2 当日去重门控）。
     *
     * @param dedup 是否走当日去重门控（XR nb [410] 的 rb）：true 时任务名上报路
     *              （21 款表走 GameCenterMiniGameReporter、通用表走 MiniGameVendorReporter）
     *              在执行器入口查当日标记，已记则整单跳过、成功后写盘；false 时不查不写。
     */
    public static Result reportMiniGame(String appId, String actionDesc, String title, String channel, String listTitle,
                                        boolean dedup) {
        if (appId == null || appId.isEmpty()) {
            return Result.fail("缺 appId，无法上报", "", "", 0, 0, true);
        }
        String desc = actionDesc == null ? "" : actionDesc;
        String name = title == null ? "" : title;
        // 21 款表优先（与 byff GameCenter.reportMiniGame 一致）
        GameCenterMiniGameReporter.Spec spec = GameCenterMiniGameReporter.specOf(appId);
        if (spec != null) {
            // 0.1885：21 款表路径的会话在这里建一次（GameCenterMiniGameReporter 内部不建会话；
            // 照 XR db [110] 首轮会话+登录配对，登录在 report() 内做）。通用表路径的会话
            // 在 MiniGameVendorReporter.report() 循环内建（见该方法），这里不预建。
            if (supports(appId)) {
                establishGameSession(appId, channel);
            }
            String action = miniGameAction(spec, desc);
            if (action.isEmpty()) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]#消除任务未配置 xiaochu 动作码，跳过");
                return Result.fail("消除任务未配置 xiaochu 动作码", spec.title, "", 0, 0, true);
            }
            int target = GameCenterMiniGameReporter.requiredTimes(desc);
            int every = MiniGameTaskTable.everyOf(appId, action);
            int need = Math.max(1, (target + every - 1) / every);
            AntGameLog.runtime("游戏中心🎮[" + spec.title + "]厂商上报开始：action=" + action
                    + " 次数=" + need + " 目标=" + target + " every=" + every + " 描述=" + desc);
            int done = 0;
            try {
                if (channel != null && !channel.isEmpty()) {
                    GameCenterMiniGameReporter.setChannelOverride(channel);
                }
                done = GameCenterMiniGameReporter.report(spec.withAction(action), need, dedup);
            } catch (Throwable t) {
                AntGameLog.exception("游戏中心[" + spec.title + "]厂商上报", "厂商接口", t,
                        "按已上报次数定论");
            } finally {
                GameCenterMiniGameReporter.setChannelOverride(null);
            }
            if (done >= need) {
                AntGameLog.runtime("游戏中心🎮[" + spec.title + "]#厂商进度已上报 " + done + "/" + need);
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
            AntGameLog.runtime("游戏中心🎮[" + name + "]厂商上报开始(通用表)："
                    + MiniGameVendorReporter.vendorName(appId)
                    + " action=" + action + " 次数=" + need + " 目标=" + target + " every=" + every
                    + " 描述=" + desc);
            int done = 0;
            try {
                // 任务名路（gb [401]）：去重键用任务名，见 MiniGameVendorReporter.report
                // 的 dedupByTitle 重载。
                done = MiniGameVendorReporter.report(appId, name,
                        (channel == null || channel.isEmpty()) ? GameCenterMiniGameReporter.CHANNEL : channel,
                        action, need, listTitle == null ? "" : listTitle, dedup, true);
            } catch (Throwable t) {
                AntGameLog.exception("游戏中心[" + name + "]厂商上报(通用表)", "厂商接口", t,
                        "按已上报次数定论");
            }
            if (done >= need) {
                AntGameLog.runtime("游戏中心🎮[" + name + "]#厂商进度已上报 " + done + "/" + need);
                return Result.ok(MiniGameTaskTable.name(appId), action, done, need);
            }
            if (done == 0) {
                String skip = MiniGameVendorReporter.consumeSkipReason();
                if (!skip.isEmpty()) {
                    return Result.skipped(skip, MiniGameTaskTable.name(appId), action, 0, need);
                }
                return Result.fail("厂商上报失败(通用表)", MiniGameTaskTable.name(appId), action, 0, need, false);
            }
            AntGameLog.runtime("游戏中心🎮[" + name + "]#厂商进度部分上报 " + done + "/" + need);
            return Result.fail("厂商上报部分完成(" + done + "/" + need + ")",
                    MiniGameTaskTable.name(appId), action, done, need, false);
        }
        return Result.fail("无已知厂商上报通道", MiniGameTaskTable.name(appId), "", 0, 0, true);
    }

    /**
     * 共享入口重载（0.1854⑥，低优）：给 jumpUrl + 动作描述就能上报，XR handleGame 风格。
     * 从 jumpUrl 抠 appId；动作描述同时当标题用（动作匹配靠表里的游戏名 + 描述里的中文关键词）。
     * jumpUrl 里没有 appId 时返回失败，不抛异常。本版先加入口，现有两个调用方（P2E、芝麻树）不动。
     * <p>0.1885：不再传 {@code format}（见 reportMiniGame）。
     */
    public static Result reportMiniGameByJumpUrl(String jumpUrl, String subTitle, String channel) {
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
        return reportMiniGame(appId, desc, desc, channel, null);
    }

    /**
     * 会话建立（0.1854①，高优）：上报前先走 XR 的完整会话——支付宝 enterGame + GAME_FIRST_FRAME。
     * 参数取自 GameTask.js 反编译函数 [110] db（~5600–5620 行），与 AntOrchardGameStayTask 里
     * 的同名 RPC 是一回事，只是这里用 XR 的参数值（paladinxVersion 2.2.13、CH_INFO zfbhy_mc_wkenoz66）。
     * 两个 RPC 各自 try/catch，失败只记日志、不阻断上报（XR 同款容错）。
     * 0.1879：请求体包一层数组（XR 真包与 mod 内其他调用方都是 [{...}] 形式；裸对象时
     * NewRpcBridge 回 errorNo 3“当前网络不可用”，会话六次全败而厂商上报照常 code=1，
     * 农场从此不记账）。判响应 success:true 并记一行会话结果，失败可见。
     * 0.1898：返回 boolean（enterGame 与首帧是否都成功），供农场 Da/mb/nb
     * （AntOrchard.earnGoldenEggChancesAndSmash）扣减剩余机会数用；
     * 旧调用方（MiniGameVendorReporter、AntSesameCredit）忽略返回值，源码兼容。
     */
    public static boolean establishGameSession(String appId, String channel) {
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
            AntGameLog.runtime("游戏任务🎮会话建立 enterGame 异常（不阻断上报）：" + t.getMessage());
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
            AntGameLog.runtime("游戏任务🎮会话建立 GAME_FIRST_FRAME 异常（不阻断上报）：" + t.getMessage());
        }
        AntGameLog.runtime("游戏任务🎮会话建立[" + MiniGameTaskTable.name(appId) + "]#enterGame="
                + (enterOk ? "成功" : "失败" + enterErr) + "，首帧="
                + (frameOk ? "成功" : "失败" + frameErr) + "（失败不阻断厂商上报，结果以任务列表为准）");
        return enterOk && frameOk;
    }

    // ================= 芝麻乐游记游戏组件任务（0.1883） =================

    /** 游戏组件查询 RPC。 */
    private static final String QUERY_GAME_COMPONENT_OP = "com.alipay.gamecenteruprod.biz.rpc.queryGameComponent";
    /** 阶梯任务领奖 RPC（jb 场景 LADDER_TASK）。 */
    private static final String RECEIVE_LADDER_PRIZE_OP = "com.alipay.gamecenteruprod.biz.rpc.receiveLadderTaskPrize";
    /** 走格子任务领奖 RPC（jb 场景 _WALK_GRID）。 */
    private static final String RECEIVE_WALKGRID_PRIZE_OP = "com.alipay.gamecenteruprod.biz.rpc.walkgrid.receiveZlTaskPrize";
    /** queryGameComponent 体的 chInfo（jb 写死，与 establishGameSession 的 CH_INFO 同值）。 */
    private static final String GAME_COMPONENT_CH_INFO = "zfbhy_mc_wkenoz66";

    /** 芝麻游戏任务频道（SesameSeeds.js Q [17] 传给 handleGameFloatingBall 的第三参）。 */
    private static final String SESAME_GAME_CHANNEL = "zmyxzx_XCJNCE";

    /** 组件任务解析结果（jb 的 pb [411]：动作码 + 剩余次数 + 是否走任务名上报）。 */
    private static final class ComponentAction {
        final String actionCode;
        final int count;
        final boolean isTask;

        ComponentAction(String actionCode, int count, boolean isTask) {
            this.actionCode = actionCode;
            this.count = count;
            this.isTask = isTask;
        }
    }

    /** 组件任务领奖结果（jb 的 ob [409]：证书数 + 是否领到奖）。 */
    private static final class PrizeOutcome {
        final int certCount;
        final boolean hasReceived;

        PrizeOutcome(int certCount, boolean hasReceived) {
            this.certCount = certCount;
            this.hasReceived = hasReceived;
        }
    }

    /**
     * 芝麻乐游记游戏组件任务（XR GameTask.js jb [408]，0.1883）。
     * <p>照 jb 原样：从 targetUrl 抠 appId / channel（Z）/ originalMap（JSON：taskId、scene、
     * subScene）→ 调 {@code com.alipay.gamecenteruprod.biz.rpc.queryGameComponent} → 按 scene
     * 分发到组件任务列表 → nb 循环逐个做任务（厂商上报 + 领奖）→ 返回计数。
     * <p>门禁与 jb 一致：表里没有该游戏、channel 为空、originalMap 为空，三者缺一即返回 0。
     * scene 缺失也返回 0。任务列表为空返回 0。不支持的场景记一行返回 0（TTMSCJ_XESUET 静默返回 0）。
     *
     * @param targetUrl 任务 targetUrl（alipays://…?appId=…&amp;query=…&amp;originalMap=&lt;JSON&gt;）
     * @return XR 语义的计数：hasReceived=false 时为证书数/完成数，hasReceived=true 时为已领奖数；
     *         0 表示无任务、无进展或不支持（调用方按 0 落到下一段回落）
     */
    public static int queryGameComponentTask(String targetUrl) {
        return queryGameComponentTask(targetUrl, false, null);
    }

    /**
     * 同上，三参版（jb 原型 queryGameComponentTask(targetUrl, hasReceived, taskTypeCode)）。
     * <p>V [62] / tb [90] 都只传 1 个参数（taskTypeCode 不传 → channelTaskPassThrough 省略）。
     *
     * @param taskTypeCode 透传任务码（可为 null；传时拼 channelTaskPassThrough，双层 stringify，
     *                     sceneId 写死 "CY26_SEP"）
     */
    public static int queryGameComponentTask(String targetUrl, boolean hasReceived, String taskTypeCode) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return 0;
        }
        String appId = appIdFromGameUrl(targetUrl);
        String channel = channelFromGameUrl(targetUrl);
        String originalMap = HandleTaskCall.urlParam(targetUrl, "originalMap");
        // desc 来源（jb [408] 原样）：农场链接的 originalMap 参数；芝麻的 actionUrl
        // 本身就是 JSON 串（taskId/scene/subScene/appId/channel 都在里面），originalMap
        // 为空时直接解析它。两路只取其一，农场行为不变。
        JSONObject desc = null;
        if (originalMap != null && !originalMap.isEmpty()) {
            try {
                desc = new JSONObject(originalMap);
            } catch (Throwable t) {
                // originalMap 若是双重编码，一次解码后仍不是 JSON；再解一次解析（只做本地解析，不发包）
                try {
                    desc = new JSONObject(URLDecoder.decode(originalMap, "UTF-8"));
                    AntGameLog.runtime("游戏组件任务🎮originalMap 二次解码后解析成功");
                } catch (Throwable t2) {
                    AntGameLog.runtime("游戏组件任务🎮跳过#originalMap 解析失败");
                    return 0;
                }
            }
        } else {
            try {
                desc = new JSONObject(targetUrl);
            } catch (Throwable ignored) {
                // 不是 JSON 串：desc 保持 null，门禁拦下
            }
        }
        if (desc != null) {
            if (appId == null || appId.isEmpty()) {
                appId = desc.optString("appId", "");
            }
            if (channel == null || channel.isEmpty()) {
                channel = desc.optString("channel", "");
            }
        }
        MiniGameTaskTable.Game game = (appId == null || appId.isEmpty()) ? null : MiniGameTaskTable.get(appId);
        if (game == null || channel == null || channel.isEmpty() || desc == null) {
            AntGameLog.runtime("游戏组件任务🎮跳过#门禁未过（appId=" + (appId == null ? "" : appId)
                    + "，表里" + (game == null ? "无" : "有") + "，channel=" + (channel == null ? "空" : channel)
                    + "，desc=" + (desc == null ? "空" : "有") + "）");
            return 0;
        }
        String taskId = desc.optString("taskId", "");
        String scene = desc.optString("scene", "");
        if (scene == null || scene.isEmpty()) {
            AntGameLog.runtime("游戏组件任务🎮跳过#无 scene");
            return 0;
        }
        String subScene = desc.optString("subScene", "");
        // queryGameComponent：体按 jb 行 235–419 原样拼（字段顺序不影响服务端解析）
        JSONObject body = new JSONObject();
        try {
            body.put("appId", appId);
            body.put("chInfo", GAME_COMPONENT_CH_INFO);
            if (taskTypeCode != null && !taskTypeCode.isEmpty()) {
                // jb 行 264–325：channelTaskPassThrough = stringify(stringify({sceneId, taskId}))。
                // 把内层 JSON 串当字符串值放进体里，JSONObject 会再包一层引号，正好是双层 stringify 形态。
                JSONObject inner = new JSONObject();
                inner.put("sceneId", "CY26_SEP");
                inner.put("taskId", taskTypeCode);
                body.put("channelTaskPassThrough", inner.toString());
            }
            body.put("channel", channel);
            body.put("closeAd", false);
            body.put("closeCntMap", new JSONObject());
            body.put("dayAdViewCnt", 0);
            body.put("deviceLevel", "high");
            body.put("monthAdViewCnt", 0);
            body.put("notUnityDeviceLevel", "high");
            JSONObject panel = new JSONObject();
            panel.put("SET_HEAD_TASK", true);
            panel.put("SUBSCRIBE_TASK", true);
            panel.put("THIRD_PARTY_GAME_ADD_DESKTOP", true);
            body.put("panelLaunchableCheckMap", panel);
            body.put("reqType", "START_APP_FIRST_REQ");
            body.put("scene", scene);
            body.put("virtualActivity", false);
            body.put("setHead", false);
            body.put("sourceTab", "buoy");
            if (subScene != null && !subScene.isEmpty()) {
                body.put("subScene", subScene);
            }
            if (taskId != null && !taskId.isEmpty()) {
                body.put("taskId", taskId);
            }
            body.put("unityDeviceLevel", "high");
        } catch (Throwable t) {
            AntGameLog.runtime("游戏组件任务🎮跳过#拼 queryGameComponent 体失败：" + t.getMessage());
            return 0;
        }
        String resp = null;
        try {
            resp = ApplicationHook.requestString(QUERY_GAME_COMPONENT_OP, "[" + body.toString() + "]");
        } catch (Throwable t) {
            AntGameLog.exception("游戏组件查询", QUERY_GAME_COMPONENT_OP, t,
                    "按无响应处理，本轮不推进");
        }
        JSONObject data = null;
        try {
            if (resp != null && !resp.isEmpty()) {
                data = new JSONObject(resp).optJSONObject("data");
            }
        } catch (Throwable ignored) {
        }
        if (data == null) {
            AntGameLog.runtime("游戏组件任务🎮无响应[scene=" + scene + "]#queryGameComponent 未返回 data");
            return 0;
        }
        // 场景分发（jb 行 446–882：scene.toUpperCase() 后按 includes 顺序匹配）
        String sceneUp = scene.toUpperCase(Locale.ROOT);
        JSONArray taskList = null;
        int taskType = 0;
        String receiveRpc = null;
        String mainActivityId = "";
        if (sceneUp.contains("EXTERNAL_GAME_CENTER_TASK")) {
            JSONObject vo = data.optJSONObject("externalGameCenterTaskComponentVO");
            taskList = vo == null ? null : vo.optJSONArray("mainTaskList");
            taskType = 0;
        } else if (sceneUp.contains("LADDER_TASK")) {
            JSONObject vo = data.optJSONObject("ladderTaskComponentVO");
            taskList = vo == null ? null : vo.optJSONArray("mainTaskList");
            mainActivityId = vo == null ? "" : vo.optString("mainActivityId", "");
            taskType = 1;
            receiveRpc = RECEIVE_LADDER_PRIZE_OP;
        } else if (sceneUp.contains("OUTER_")) {
            JSONObject vo = data.optJSONObject("outerTaskComponentVO");
            JSONObject mod = vo == null ? null : vo.optJSONObject("gameTaskModule");
            taskList = mod == null ? null : mod.optJSONArray("gameTasks");
            taskType = 2;
        } else if (sceneUp.contains("_WALK_GRID")) {
            JSONObject vo = data.optJSONObject("activityTaskComponentVO");
            taskList = vo == null ? null : vo.optJSONArray("zlTaskList");
            taskType = 3;
            receiveRpc = RECEIVE_WALKGRID_PRIZE_OP;
        } else if (sceneUp.contains("P2E")) {
            JSONObject vo = data.optJSONObject("gameP2eComponentVO");
            taskList = vo == null ? null : vo.optJSONArray("taskList");
            taskType = 4;
        } else {
            if ("TTMSCJ_XESUET".equals(sceneUp)) {
                return 0;
            }
            AntGameLog.runtime("游戏组件任务🎮跳过#不支持的场景：" + sceneUp + " " + AntGameLog.urlLabel(targetUrl));
            return 0;
        }
        if (taskList == null || taskList.length() == 0) {
            AntGameLog.runtime("游戏组件任务🎮空列表[scene=" + scene + "]#queryGameComponent 未返回任务");
            return 0;
        }
        return runGameComponentTasks(taskList, appId, channel, taskType, receiveRpc,
                game.name, mainActivityId, hasReceived);
    }

    /**
     * 浮动球成功判据（success/isSuccess，与 MessageUtil.checkSuccess 同口径）：
     * 不走 checkSuccess 的整包运行日志，失败原始返回交长诊断，风控信号照记。
     */
    private static boolean floatingBallOk(String resp, String stage) {
        if (resp == null || resp.isEmpty()) {
            AntGameLog.failure(stage, "浮动球 RPC", "EMPTY_RESPONSE",
                    stage + "无响应", "", "本次按未完成返回，定论交调用方", "");
            return false;
        }
        try {
            JSONObject jo = new JSONObject(resp);
            if (jo.optBoolean("success") || jo.optBoolean("isSuccess")) {
                return true;
            }
            MessageUtil.recordRiskSignal(jo);
            String msg = jo.optString("errorMsg", jo.optString("errorMessage",
                    jo.optString("desc", jo.optString("resultDesc", ""))));
            AntGameLog.failure(stage, "浮动球 RPC",
                    jo.optString("errorCode", jo.optString("resultCode", "SUCCESS_FALSE")),
                    stage + "失败" + (msg.isEmpty() ? "" : "：" + msg),
                    resp, "本次按未完成返回，定论交调用方", "");
            return false;
        } catch (Throwable t) {
            AntGameLog.failure(stage, "浮动球 RPC", "NON_JSON_RESPONSE",
                    stage + "响应无法解析", resp,
                    "本次按未完成返回，定论交调用方", "");
            return false;
        }
    }

    /**
     * 浮球上报（GameTask.js ib [416] handleGameFloatingBall 原样，芝麻与芝麻树共用入口）。
     * <p>actionUrl 先当 JSON 解析取参（芝麻的 actionUrl 是 JSON 串），取不到再用
     * {@link HandleTaskCall#urlParam}（只认 {@code ?k=v}）；taskId 与 channel 都在时
     * 拼 {@code channelTaskPassThrough={"sceneId":channel,"taskId":taskId}}；无 driverId
     * 且无 passThrough 返回 false。循环剩余次数：有 driverId 走 ub [417] 直报
     * （{@link AntOrchardRpcCall#floatingBallDriverComplete}，F-6 已有），否则 consult
     * 有 floatingBallVO 才 complete；任一步失败立即返回 false，全成返回 true。
     * 成功判据照农场私有版 {@code AntOrchard.floatingBall}：driver/complete 认
     * success/isSuccess（见 floatingBallOk），consult 认 {@code data.floatingBallVO}。
     * 农场版不传 channel、不拼 passThrough；本方法供芝麻 Q [17] 与芝麻树 B() 调用。
     */
    public static boolean handleGameFloatingBall(String actionUrl, int remaining, String channel) {
        if (actionUrl == null || actionUrl.isEmpty() || remaining <= 0) {
            return false;
        }
        try {
            JSONObject urlJson = null;
            try {
                urlJson = new JSONObject(actionUrl);
            } catch (Throwable ignored) {
            }
            String passThrough = floatingBallParam(urlJson, actionUrl, "channelTaskPassThrough");
            String chInfo = floatingBallParam(urlJson, actionUrl, "chInfo");
            String driverId = floatingBallParam(urlJson, actionUrl, "trafficDriverId");
            String taskId = floatingBallParam(urlJson, actionUrl, "taskId");
            if (taskId != null && !taskId.isEmpty() && channel != null && !channel.isEmpty()) {
                // ib 行 137–174：taskId 与 channel 都在时，channelTaskPassThrough 由此拼出
                JSONObject pt = new JSONObject();
                pt.put("sceneId", channel);
                pt.put("taskId", taskId);
                passThrough = pt.toString();
            }
            if ((driverId == null || driverId.isEmpty())
                    && (passThrough == null || passThrough.isEmpty())) {
                return false;
            }
            // ib 行 180–200 与 203–332：无 driverId 且无 passThrough 已在上边拦下；
            // 循环剩余次数，任一步失败立即返回 false
            for (int i = 0; i < remaining; i++) {
                if (driverId != null && !driverId.isEmpty()) {
                    // ib 行 208–221 → ub [417]：driver 直报
                    String driverResp = AntOrchardRpcCall.floatingBallDriverComplete(driverId, chInfo);
                    boolean driverOk = floatingBallOk(driverResp, "频道浮动球 driver 直报");
                    if (!driverOk) {
                        return false;
                    }
                    continue;
                }
                // ib 行 223–320：consult 有 floatingBallVO 才 complete；chInfo 缺失时
                // XR 拼串结果是字面量 "undefined"，照原样传
                String source = chInfo == null ? "undefined" : chInfo;
                String consultResp = AntOrchardRpcCall.floatingBallConsult(passThrough, source);
                boolean hasBall = false;
                try {
                    JSONObject consultJo = new JSONObject(consultResp);
                    JSONObject data = consultJo.optJSONObject("data");
                    hasBall = data != null && data.optJSONObject("floatingBallVO") != null;
                } catch (Throwable ignored) {
                }
                if (!hasBall) {
                    return false;
                }
                String completeResp = AntOrchardRpcCall.floatingBallComplete(passThrough, source);
                boolean completeOk = floatingBallOk(completeResp, "频道浮动球 complete");
                if (!completeOk) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            AntGameLog.exception("频道浮动球", "浮动球 RPC", t, "本次按未完成返回");
            return false;
        }
    }

    /** ib [416] 取参：actionUrl 的 JSON 字段优先，取不到再按 URL 参数取。 */
    private static String floatingBallParam(JSONObject urlJson, String actionUrl, String key) {
        if (urlJson != null && urlJson.has(key)) {
            String v = urlJson.optString(key, "");
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return HandleTaskCall.urlParam(actionUrl, key);
    }

    /**
     * 芝麻游戏任务引擎（SesameSeeds.js Q [17] 原样）。
     * <p>有 gameAppId 时先调 {@link #queryGameComponentTask(String)}，返回证书数 > 0
     * 即完成；否则调 {@link #handleGameFloatingBall(String, int, String)}（频道
     * {@code zmyxzx_XCJNCE}），成功即完成；都不成返回 false，调用方落到 push。
     */
    public static boolean handleSesameGameTask(String actionUrl, String label, String gameAppId, int remaining) {
        try {
            // 只记 actionUrl 形态（JSON 串/普通链接）与去查询串的路径，不记原样参数
            AntGameLog.runtime("芝麻游戏任务🎮[" + label + "]#actionUrl形态="
                    + (actionUrl != null && actionUrl.trim().startsWith("{")
                            ? "JSON" : AntGameLog.urlLabel(actionUrl))
                    + "#gameAppId=" + gameAppId + "#remaining=" + remaining);
            if (gameAppId != null && !gameAppId.isEmpty()) {
                int count = queryGameComponentTask(actionUrl);
                if (count > 0) {
                    AntGameLog.runtime("芝麻游戏任务🎮完成[" + label + "]#组件任务=" + count);
                    return true;
                }
            }
            if (handleGameFloatingBall(actionUrl, remaining, SESAME_GAME_CHANNEL)) {
                AntGameLog.runtime("芝麻游戏任务🎮完成[" + label + "]#浮球上报");
                return true;
            }
            return false;
        } catch (Throwable t) {
            AntGameLog.exception("芝麻游戏任务[" + label + "]", "游戏组件/浮动球 RPC", t,
                    "本次按未完成返回");
            return false;
        }
    }

    /**
     * 组件任务列表循环（jb 的 nb [410]）。
     * <p>COMPLETED → ob(true) 计证书/领奖；IN_PROGRESS / NOT_DONE / IN_COMPLETE → pb 解析
     * 动作与剩余次数 → gb（任务名上报）或 lb（动作码上报），成功后计入 counter 再 ob(false)
     * 重拉奖品；其余状态跳过。返回 hasReceived ? 已领奖数 : 证书总数。
     */
    private static int runGameComponentTasks(JSONArray taskList, String appId, String channel,
            int taskType, String receiveRpc, String appName, String mainActivityId, boolean hasReceived) {
        int certTotal = 0;
        int receivedTotal = 0;
        Map<String, Integer> counter = new HashMap<>();
        for (int i = 0; i < taskList.length(); i++) {
            JSONObject task = taskList.optJSONObject(i);
            if (task == null) {
                continue;
            }
            String taskName = task.optString("taskName", "");
            String status = task.optString("taskStatus", "");
            if ("IN_PROGRESS".equals(status) || "NOT_DONE".equals(status) || "IN_COMPLETE".equals(status)) {
                ComponentAction pa = parseComponentTask(task, counter, taskType);
                if (pa == null || pa.actionCode == null || pa.actionCode.isEmpty() || pa.count <= 0) {
                    continue;
                }
                // F-2（0.1934）：OUTER_ 任务当日去重门控。rb 只在 taskType==2 时、
                // 该动作码本轮尚未成功上报过时为真；须在成功后 counter.put 累加之前算
                //（与 XR nb [410] bc 303–316 一致）。
                boolean rb = taskType == 2
                        && (!counter.containsKey(pa.actionCode)
                        || counter.getOrDefault(pa.actionCode, 0) == 0);
                boolean ok;
                if (pa.isTask) {
                    // gb [401]：任务名上报。desc 首位放剩余次数，requiredTimes 取首个数作目标，
                    // need = ceil(count / every)，与 pb 的剩余次数对应。
                    Result r = reportMiniGame(appId, pa.count + "次" + taskName, taskName, channel, null, rb);
                    ok = r != null && r.ok;
                } else {
                    // lb [405]：动作码已定，直接按码上报。会话与登录在 report() 循环内做
                    //（0.1885，照 XR db [110]），这里不再预建会话、不再传格式。
                    int done = 0;
                    try {
                        done = MiniGameVendorReporter.report(appId, taskName, channel,
                                pa.actionCode, pa.count, "", rb);
                    } catch (Throwable t) {
                        AntGameLog.exception("游戏组件[" + appName + "]厂商上报", "厂商接口", t,
                                "按已上报次数定论");
                    }
                    ok = done >= pa.count;
                }
                if (!ok) {
                    continue;
                }
                counter.put(pa.actionCode, counter.getOrDefault(pa.actionCode, 0) + pa.count);
                PrizeOutcome pr = claimComponentPrizes(false, appId, mainActivityId, receiveRpc, appName, task);
                certTotal += pr.certCount > 0 ? pr.certCount : pa.count;
                if (pr.hasReceived) {
                    receivedTotal++;
                }
            } else if ("COMPLETED".equals(status)) {
                PrizeOutcome pr = claimComponentPrizes(true, appId, mainActivityId, receiveRpc, appName, task);
                certTotal += pr.certCount;
                if (pr.hasReceived) {
                    receivedTotal++;
                }
            }
            // 其余状态跳过
        }
        AntGameLog.runtime("游戏组件任务🎮完成[app=" + appName + "]#证书=" + certTotal
                + " 已领=" + receivedTotal + "（hasReceived=" + hasReceived + "）");
        return hasReceived ? receivedTotal : certTotal;
    }

    /**
     * 组件任务解析（jb 的 pb [411]）：从任务对象抠动作码与剩余次数。
     * <ul>
     *     <li>无 taskId：动作码 = taskName 去掉 totalProgress，次数 = total - current - 已做，isTask=true。</li>
     *     <li>taskType=2（OUTER_）：动作码 = taskId 按 "__" 切的第 2 段，次数 = complete - curr - 已做。</li>
     *     <li>taskType=4（P2E）：taskId 按 "#" 切不足 2 段时动作码 = taskTitle 去掉 targetProgress
     *     （isTask=true），否则动作码 = 第 2 段；次数 = target - current - 已做。</li>
     *     <li>其余（0/1/3）：taskId 按 "#" 切不足 2 段返回 null；动作码 = 第 1 段，
     *     次数 = taskProgressVO.total - current - 已做。</li>
     * </ul>
     * <p>与 XR 一处差异：taskProgressVO 缺失时 XR 会抛异常中断整轮，mod 按次数 ≤ 0 跳过该任务、
     * 不中断其余任务（单条脏数据不应拖垮整表）。
     */
    private static ComponentAction parseComponentTask(JSONObject task, Map<String, Integer> counter, int taskType) {
        String taskId = task.optString("taskId", "");
        if (taskId == null || taskId.isEmpty()) {
            JSONObject vo = task.optJSONObject("taskProgressVO");
            int total = vo == null ? 0 : vo.optInt("totalProgress", 0);
            int current = vo == null ? 0 : vo.optInt("currentProgress", 0);
            String taskName = task.optString("taskName", "");
            String actionCode = taskName.replaceFirst(String.valueOf(total), "");
            int done = counter.getOrDefault(actionCode, 0);
            return new ComponentAction(actionCode, (total - current) - done, true);
        }
        if (taskType == 2) {
            String[] parts = taskId.split("__", -1);
            if (parts.length < 2) {
                return null;
            }
            String c = parts[1];
            int done = counter.getOrDefault(c, 0);
            int count = (task.optInt("completeTaskActionCnt", 0) - task.optInt("currTaskActionCnt", 0)) - done;
            return new ComponentAction(c, count, false);
        }
        if (taskType == 4) {
            String[] parts = taskId.split("#", -1);
            int current = task.optInt("currentProgress", 0);
            int target = task.optInt("targetProgress", 0);
            if (parts.length < 2) {
                String taskTitle = task.optString("taskTitle", "");
                String actionCode = taskTitle.replaceFirst(String.valueOf(target), "");
                int done = counter.getOrDefault(actionCode, 0);
                return new ComponentAction(actionCode, (target - current) - done, true);
            }
            String c = parts[1];
            int done = counter.getOrDefault(c, 0);
            return new ComponentAction(c, (target - current) - done, false);
        }
        String[] parts = taskId.split("#", -1);
        if (parts.length < 2) {
            return null;
        }
        String c = parts[0];
        JSONObject vo = task.optJSONObject("taskProgressVO");
        int total = vo == null ? 0 : vo.optInt("totalProgress", 0);
        int current = vo == null ? 0 : vo.optInt("currentProgress", 0);
        int done = counter.getOrDefault(c, 0);
        return new ComponentAction(c, (total - current) - done, false);
    }

    /**
     * 组件任务领奖（jb 的 ob [409]）：按 fixedPrizeList 计证书、领未领的奖。
     * <ul>
     *     <li>证书：prizeProviderType 为 GAME_CERTIFICATE_ASSET、且不是（receive=true 且已领）
     *     的，证书数 += prizeAmount 去非数字后的数值。</li>
     *     <li>领奖：未领、已解锁、receiveRpc 非空的，调领奖 RPC（体按 ob 原样）；响应非空即记
     *     hasReceived=true（与 XR 的 if (resp) 真值判断一致）。</li>
     * </ul>
     * 证书数 &gt; 0 或领到奖时记一行完成日志。
     */
    private static PrizeOutcome claimComponentPrizes(boolean receive, String appId, String mainActivityId,
            String receiveRpc, String appName, JSONObject task) {
        JSONArray prizes = task == null ? null : task.optJSONArray("fixedPrizeList");
        if (prizes == null || prizes.length() == 0) {
            return new PrizeOutcome(0, false);
        }
        int certCount = 0;
        boolean hasReceived = false;
        List<String> names = new ArrayList<>();
        String taskModuleType = task.optString("taskModuleType", "");
        int taskIndex = task.optInt("taskIndex", 0);
        String activityId = task.optString("activityId", "");
        String taskName = task.optString("taskName", "");
        for (int i = 0; i < prizes.length(); i++) {
            JSONObject r = prizes.optJSONObject(i);
            if (r == null) {
                continue;
            }
            Object prizeAmountObj = r.opt("prizeAmount");
            String amount;
            if (prizeAmountObj instanceof Number) {
                // XR 的 String(100.0) 是 "100"；Java 的 String.valueOf(100.0) 是 "100.0"，
                // 直接去非数字会把 100 算成 1000——整数值先按 long 取整。
                double d = ((Number) prizeAmountObj).doubleValue();
                amount = (d == Math.floor(d) && !Double.isInfinite(d))
                        ? String.valueOf((long) d) : String.valueOf(prizeAmountObj);
            } else {
                amount = prizeAmountObj == null ? "" : String.valueOf(prizeAmountObj);
            }
            String provider = r.optString("prizeProviderType", "");
            String rewardType = r.optString("rewardType", "");
            int prizeIndex = r.optInt("prizeIndex", 0);
            boolean receivedPrize = r.optBoolean("receivedPrize", false);
            if ("GAME_CERTIFICATE_ASSET".equals(provider) && !(receive && receivedPrize)) {
                String digits = amount.replaceAll("\\D", "");
                if (!digits.isEmpty()) {
                    try {
                        certCount += Integer.parseInt(digits);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (!receivedPrize && r.optBoolean("rewardUnLocked", false)
                    && receiveRpc != null && !receiveRpc.isEmpty()) {
                JSONObject frag = new JSONObject();
                try {
                    frag.put("activityId", activityId);
                    frag.put("appId", appId);
                    frag.put("mainActivityId", mainActivityId);
                    frag.put("prizeIndex", prizeIndex);
                    frag.put("prizeProviderType", provider);
                    frag.put("rewardType", rewardType);
                    frag.put("prizeId", r.optString("prizeId", ""));
                    frag.put("taskIndex", taskIndex);
                    frag.put("taskModuleType", taskModuleType);
                } catch (Throwable ignored) {
                }
                String claimResp = null;
                try {
                    claimResp = ApplicationHook.requestString(receiveRpc, "[" + frag.toString() + "]");
                } catch (Throwable t) {
                    AntGameLog.exception("游戏组件[" + appName + "]领奖", receiveRpc, t,
                            "该份奖励按未领取处理");
                }
                if (claimResp != null && !claimResp.isEmpty()) {
                    hasReceived = true;
                }
            }
            names.add(amount + r.optString("prizeName", ""));
        }
        if (certCount > 0 || hasReceived) {
            AntGameLog.runtime("游戏组件任务🎮完成[" + appName + "-" + taskName + "]" + String.join(" ", names));
        }
        return new PrizeOutcome(certCount, hasReceived);
    }

    /** 从游戏链接抠 appId（先按 URL 参数，再按 appId=数字正则，与 reportMiniGameByJumpUrl 同款）。 */
    private static String appIdFromGameUrl(String url) {
        String appId = HandleTaskCall.urlParam(url, "appId");
        if (appId != null && !appId.isEmpty()) {
            return appId;
        }
        Matcher m = Pattern.compile("appId=(\\d+)").matcher(url);
        return m.find() ? m.group(1) : "";
    }

    /** Z [399]：channel = getUrlParam('https://a?' + decodeURIComponent(getUrlParam(url, 'query')), 'channel')。 */
    private static String channelFromGameUrl(String url) {
        String q = HandleTaskCall.urlParam(url, "query");
        if (q == null || q.isEmpty()) {
            return null;
        }
        String decoded = q;
        try {
            decoded = URLDecoder.decode(q, "UTF-8");
        } catch (Throwable ignored) {
        }
        return HandleTaskCall.urlParam("https://a?" + decoded, "channel");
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
                AntGameLog.runtime("游戏任务🎮快照更新：地址返回为空，保留旧表（"
                        + MiniGameTaskTable.currentTableRevision() + "）");
                return;
            }
            java.util.List<MiniGameTaskTable.Game> games = MiniGameTaskTable.parseTableJson(body);
            if (games == null || games.isEmpty()) {
                AntGameLog.runtime("游戏任务🎮快照更新：JSON 无法解析，保留旧表");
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
                    AntGameLog.runtime("游戏任务🎮快照更新：抽查第 " + (i + 1) + " 条缺 appId 或动作，保留旧表");
                    return;
                }
            }
            String currentRev = MiniGameTaskTable.currentTableRevision();
            if (newRev.isEmpty() || newRev.compareTo(currentRev) <= 0) {
                AntGameLog.runtime("游戏任务🎮快照更新：新表版本 " + (newRev.isEmpty() ? "未知" : newRev)
                        + " 不比当前新（" + currentRev + "），保留旧表");
                return;
            }
            if (MiniGameTaskTable.replaceTableFromJson(body)) {
                AntGameLog.runtime("游戏任务🎮快照更新成功：表 " + currentRev + " → " + newRev
                        + "，共 " + games.size() + " 款游戏");
            } else {
                AntGameLog.runtime("游戏任务🎮快照更新：替换失败，保留旧表（" + currentRev + "）");
            }
        } catch (Throwable t) {
            AntGameLog.runtime("游戏任务🎮快照更新异常，保留旧表：" + t.getMessage());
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
                AntGameLog.runtime("游戏任务🎮快照更新：HTTP " + code + "，保留旧表");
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
            AntGameLog.runtime("游戏任务🎮快照更新：请求失败，保留旧表：" + t.getMessage());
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
