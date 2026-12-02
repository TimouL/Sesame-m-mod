package io.github.aw1y2z.sesame.model.task.router;

import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.aw1y2z.sesame.model.task.antGame.MiniGameReporter;
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameTaskTable;
import io.github.aw1y2z.sesame.model.task.callapp.HandleTaskCall;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 共享「完成上报路由器」TaskCompletionRouter（0.1870，P0 第一步；0.1877 接入 P1 游戏分支）。
 * <p>各模块任务列表的统一完成入口：按任务类型分发，不按模块分。分发形状照 XR
 * （任务类型能力表 §1/§5）：特殊分支 → handleTask → handleGame →
 * finishTask（只对不在排除清单里的任务）→ 领奖。
 * <p>本版接浏览/跳转分支（P0，农场先行）与游戏分支（P1）；悬浮球 / 广告互动 /
 * 视频 / 乐游记是 P2–P5，扩展点见 {@link #resolveType(JSONObject)} 的注释——
 * 加一个分支只需在分类器与 {@link #complete(JSONObject)} 的 switch 里各加一个 case，
 * 不改调用方。未知类型返回未处理（attempted=false），调用方走原有逻辑。
 * <p>0.1877：游戏分支的格式分发也归路由器管——格式是表里的数据，不是代码里
 * 写死的分支。complete() 的 GAME 分支先按表解析该游戏的格式（见
 * {@link MiniGameTaskTable#formatOf(String)}），再按（类型，格式）对分发到
 * MiniGameReporter；格式未知时记一条日志后跳过，不默认、不回落。MiniGameReporter
 * 与 MiniGameVendorReporter 只实现各格式的体与解析，不决定格式。
 * <p>本类只做完成上报的分发，不拉任务列表、不核对状态、不拉黑、不记任务日志
 * （🔗 / 🎮 行仍由调用方记，与 0.1868 一致）；永不记 token 值、完整 targetUrl、完整深链。
 */
public final class TaskCompletionRouter {

    private static final String TAG = "TaskCompletionRouter";

    private static final Pattern APP_ID_PATTERN = Pattern.compile("appId=(\\d+)");

    private TaskCompletionRouter() {
    }

    /** 路由器已知的完成分支。本版实现 BROWSE 与 GAME；其余为 P2–P5 扩展点（见 resolveType 注释）。 */
    public enum Branch {
        /** 浏览/跳转类：有 targetUrl/taskJumpUrl，走 HandleTaskCall 链（P0，本版已接） */
        BROWSE,
        /** 游戏类：链接是小游戏启动链接，走厂商上报（P1，本版已接） */
        GAME,
        /** 未知/未接类型：路由器不处理，调用方走原有逻辑 */
        UNHANDLED
    }

    /** 路由结果。 */
    public static final class Result {
        /** 本次分发的分支 */
        public Branch branch = Branch.UNHANDLED;
        /** 路由器是否实际尝试了该分支的完成上报（BROWSE/GAME 尝试后 success 才为真） */
        public boolean attempted;
        /** 完成上报是否成功（只在 attempted 时有意义） */
        public boolean success;
        /** 失败原因（HandleTaskCall.Result.reason / MiniGameReporter.Result.reason 原样透传；成功时为空串；未尝试时为 "未处理"） */
        public String reason = "未处理";
        /** 本次评估用的 targetUrl（HandleTaskCall.extractTaskUrl 的结果，供调用方复用，如游戏分支） */
        public String targetUrl = "";
        /** 浏览分支的底层结果（sceneCode / taobaoLife，供调用方记 🔗 行；非 BROWSE/GAME 时为 null；GAME 分支先试浏览时也会填） */
        public HandleTaskCall.Result browse;
        /** 游戏分支的底层结果（MiniGameReporter.Result，供调用方记 🎮 行；非 GAME 时为 null） */
        public MiniGameReporter.Result game;
    }

    /**
     * 按任务对象判定完成分支。本版：游戏任务 → GAME，有链接 → BROWSE，否则 UNHANDLED。
     * <p>游戏判定在 BROWSE 之前（游戏链接也是链接，先判游戏再判浏览，否则游戏会被
     * 浏览分支抢走）。游戏判定照 0.1868⑤ 的 inline 块：actionType 在 VISIT /
     * GAME_CENTER / TRIGGER（MULTI_STAGE 浮球任务按 XR 做法走 finishTask，不进上报器），
     * 且链接里的 appId 在游戏表里（MiniGameReporter.supports），且不是容器 appId 20002133。
     * <p>P2–P5：悬浮球 / 广告互动 / 视频 / 乐游记判定同理按类型加在这里。
     */
    public static Branch resolveType(JSONObject task) {
        return resolveType(task, HandleTaskCall.extractTaskUrl(task));
    }

    private static Branch resolveType(JSONObject task, String targetUrl) {
        if (task == null || targetUrl == null || targetUrl.isEmpty()) {
            return Branch.UNHANDLED;
        }
        // P1：游戏判定加在这里、BROWSE 之前（游戏链接也是链接）。
        String actionType = task.optString("actionType");
        if ("VISIT".equals(actionType) || "GAME_CENTER".equals(actionType)
                || "TRIGGER".equals(actionType)) {
            String appId = appIdFromUrl(targetUrl);
            if (appId != null && !appId.isEmpty() && !"20002133".equals(appId)
                    && MiniGameReporter.supports(appId)) {
                return Branch.GAME;
            }
        }
        // P2–P5：悬浮球 / 广告互动 / 视频 / 乐游记判定同理按类型加在这里。
        return Branch.BROWSE;
    }

    /** 从链接里抠 appId（与 MiniGameReporter.reportMiniGameByJumpUrl 同款正则）。 */
    private static String appIdFromUrl(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        Matcher m = APP_ID_PATTERN.matcher(url);
        return m.find() ? m.group(1) : "";
    }

    /** 任务标题（taskDisplayConfig.title；取不到为空串）。 */
    private static String titleOf(JSONObject task) {
        if (task == null) {
            return "";
        }
        JSONObject tdc = task.optJSONObject("taskDisplayConfig");
        return tdc == null ? "" : tdc.optString("title", "");
    }

    /**
     * 统一入口：按类型分发完成上报。未知类型返回 attempted=false 的 Result，
     * 调用方走原有逻辑（不抛异常、不记日志、不触发任何 RPC）。
     * <p>GAME 分支照 XR 顺序 handleTask → handleGame：先试浏览分支（HandleTaskCall），
     * 成功即回；失败再走游戏分支。游戏分支的格式由表解析（见
     * {@link MiniGameTaskTable#formatOf(String)}），格式未知时记一条日志后跳过
     * （game 填一个失败结果供调用方记 🎮 行），不默认、不回落。
     */
    public static Result complete(JSONObject task) {
        Result r = new Result();
        try {
            String targetUrl = HandleTaskCall.extractTaskUrl(task);
            r.targetUrl = targetUrl;
            Branch branch = resolveType(task, targetUrl);
            r.branch = branch;
            switch (branch) {
                case GAME: {
                    r.attempted = true;
                    // XR 顺序 handleTask → handleGame：先试浏览，成功即回。
                    r.browse = HandleTaskCall.completeBrowseTask(task);
                    if (r.browse.success) {
                        r.success = true;
                        r.reason = "";
                        return r;
                    }
                    // 浏览失败 → 游戏分支。格式由表解析，路由器只按（类型，格式）分发。
                    String appId = appIdFromUrl(targetUrl);
                    String format = MiniGameTaskTable.formatOf(appId);
                    String title = titleOf(task);
                    if (!"simple".equals(format) && !"v3".equals(format)) {
                        Log.i(TAG, "游戏任务[" + title + "]#格式未声明（format=" + format
                                + "），跳过游戏上报");
                        r.game = MiniGameReporter.Result.fail(
                                "格式未声明（format=" + format + "）", title, "", 0, 0, false);
                        r.success = false;
                        r.reason = r.game.reason;
                        return r;
                    }
                    r.game = MiniGameReporter.reportMiniGameByJumpUrl(targetUrl, title, null, format);
                    r.success = r.game.ok;
                    r.reason = r.game.ok ? "" : r.game.reason;
                    return r;
                }
                case BROWSE:
                    r.attempted = true;
                    r.browse = HandleTaskCall.completeBrowseTask(task);
                    r.success = r.browse.success;
                    r.reason = r.browse.success ? "" : r.browse.reason;
                    return r;
                case UNHANDLED:
                default:
                    r.attempted = false;
                    r.success = false;
                    r.reason = "未处理";
                    return r;
            }
        } catch (Throwable t) {
            // 路由器自身绝不因异常炸掉调用方：按未处理回，调用方走原有逻辑。
            Log.err(TAG, "complete err:", t);
            r.attempted = false;
            r.success = false;
            r.reason = "异常";
            return r;
        }
    }
}
