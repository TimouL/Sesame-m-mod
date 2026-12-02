package io.github.aw1y2z.sesame.model.task.router;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.model.task.callapp.HandleTaskCall;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 共享「完成上报路由器」TaskCompletionRouter（0.1870，P0 第一步）。
 * <p>各模块任务列表的统一完成入口：按任务类型分发，不按模块分。分发形状照 XR
 * （任务类型能力表 §1/§5）：特殊分支 → handleTask → handleGame →
 * finishTask（只对不在排除清单里的任务）→ 领奖。
 * <p>本版只接浏览/跳转分支（P0，农场先行）；游戏分支是 P1，悬浮球 / 广告互动 /
 * 视频 / 乐游记是 P2–P5，扩展点见 {@link #resolveType(JSONObject)} 的注释——
 * 加一个分支只需在分类器与 {@link #complete(JSONObject)} 的 switch 里各加一个 case，
 * 不改调用方。未知类型返回未处理（attempted=false），调用方走原有逻辑。
 * <p>本类只做完成上报的分发，不拉任务列表、不核对状态、不拉黑、不记任务日志
 * （🔗 行仍由调用方记，与 0.1868 一致）；永不记 token 值、完整 targetUrl、完整深链。
 */
public final class TaskCompletionRouter {

    private static final String TAG = "TaskCompletionRouter";

    private TaskCompletionRouter() {
    }

    /** 路由器已知的完成分支。本版只实现 BROWSE；其余为 P1–P5 扩展点（见 resolveType 注释）。 */
    public enum Branch {
        /** 浏览/跳转类：有 targetUrl/taskJumpUrl，走 HandleTaskCall 链（P0，本版已接） */
        BROWSE,
        /** 未知/未接类型：路由器不处理，调用方走原有逻辑 */
        UNHANDLED
    }

    /** 路由结果。 */
    public static final class Result {
        /** 本次分发的分支 */
        public Branch branch = Branch.UNHANDLED;
        /** 路由器是否实际尝试了该分支的完成上报（BROWSE 尝试后 success 才为真） */
        public boolean attempted;
        /** 完成上报是否成功（只在 attempted 时有意义） */
        public boolean success;
        /** 失败原因（HandleTaskCall.Result.reason 原样透传；成功时为空串；未尝试时为 "未处理"） */
        public String reason = "未处理";
        /** 本次评估用的 targetUrl（HandleTaskCall.extractTaskUrl 的结果，供调用方复用，如游戏分支） */
        public String targetUrl = "";
        /** 浏览分支的底层结果（sceneCode / taobaoLife，供调用方记 🔗 行；非 BROWSE 时为 null） */
        public HandleTaskCall.Result browse;
    }

    /**
     * 按任务对象判定完成分支。本版：有链接即 BROWSE，否则 UNHANDLED。
     * <p>P1 扩展：游戏任务（链接是小游戏启动链接、actionType 在 VISIT/GAME_CENTER/TRIGGER
     * 且链接里的 appId 在游戏表里）需在 BROWSE 之前判为 GAME——游戏链接也是链接，
     * 先判游戏再判浏览，否则游戏会被浏览分支抢走。P2–P5 同理，在此按类型加分支判定。
     */
    public static Branch resolveType(JSONObject task) {
        return resolveType(task, HandleTaskCall.extractTaskUrl(task));
    }

    private static Branch resolveType(JSONObject task, String targetUrl) {
        if (task == null || targetUrl == null || targetUrl.isEmpty()) {
            return Branch.UNHANDLED;
        }
        // P1：游戏判定加在这里、BROWSE 之前（游戏链接也是链接）。
        // P2–P5：悬浮球 / 广告互动 / 视频 / 乐游记判定同理按类型加在这里。
        return Branch.BROWSE;
    }

    /**
     * 统一入口：按类型分发完成上报。未知类型返回 attempted=false 的 Result，
     * 调用方走原有逻辑（不抛异常、不记日志、不触发任何 RPC）。
     */
    public static Result complete(JSONObject task) {
        Result r = new Result();
        try {
            String targetUrl = HandleTaskCall.extractTaskUrl(task);
            r.targetUrl = targetUrl;
            Branch branch = resolveType(task, targetUrl);
            r.branch = branch;
            switch (branch) {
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
