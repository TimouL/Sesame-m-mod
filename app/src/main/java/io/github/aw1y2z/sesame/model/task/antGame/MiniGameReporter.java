package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.model.task.antMember.GameCenterMiniGameReporter;
import io.github.aw1y2z.sesame.util.Log;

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
 * <p>已知限制：
 * <ul>
 *     <li>动态 authCode 登录失败的游戏直接跳过，不兜底——byff 原版的缓存凭据是他自己账号抓的，
 *     移植时已全部去掉（见 GameCenterMiniGameReporter 的说明）。这关我很行（dianwanshidai）
 *     的动态登录在 byff 那边目前被判 code-invalid，去掉缓存后它暂时报不了，等服务端恢复。</li>
 *     <li>表是 2026-11-04 的静态快照（MiniGameTaskTable，tableRev=gametask20261126u1），
 *     游戏/动作码会随厂商更新过期，需跟进。</li>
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
        /** 实际成功上报次数（通用表路径只回布尔，成功时记为 need）。 */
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
     */
    public static Result reportMiniGame(String appId, String actionDesc, String title, String channel, String listTitle) {
        if (appId == null || appId.isEmpty()) {
            return Result.fail("缺 appId，无法上报", "", "", 0, 0, true);
        }
        String desc = actionDesc == null ? "" : actionDesc;
        String name = title == null ? "" : title;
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
                done = GameCenterMiniGameReporter.report(spec.withAction(action), need);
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
            int need = GameCenterMiniGameReporter.requiredTimes(desc);
            String action = MiniGameVendorReporter.resolveAction(appId, name + " " + desc);
            Log.i(TAG, "游戏中心🎮[" + name + "]厂商上报开始(通用表)："
                    + MiniGameVendorReporter.vendorName(appId)
                    + " action=" + action + " 次数=" + need + " 描述=" + desc);
            boolean ok = false;
            try {
                ok = MiniGameVendorReporter.report(appId, name,
                        (channel == null || channel.isEmpty()) ? GameCenterMiniGameReporter.CHANNEL : channel,
                        action, need, listTitle == null ? "" : listTitle);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
            if (ok) {
                Log.i(TAG, "游戏中心🎮[" + name + "]#厂商进度已上报");
                return Result.ok(MiniGameTaskTable.name(appId), action, need, need);
            }
            return Result.fail("厂商上报失败(通用表)", MiniGameTaskTable.name(appId), action, 0, need, false);
        }
        return Result.fail("无已知厂商上报通道", MiniGameTaskTable.name(appId), "", 0, 0, true);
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
