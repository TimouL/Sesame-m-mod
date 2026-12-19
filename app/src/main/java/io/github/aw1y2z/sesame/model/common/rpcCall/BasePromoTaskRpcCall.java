package io.github.aw1y2z.sesame.model.common.rpcCall;

import org.json.JSONArray;
import org.json.JSONObject;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * **推广类**任务的公共基类：以 {@code appletId} 定位任务，查询任务、触发动作（报名/完成/领奖）、签到。
 * <p>接口域为 {@code com.alipay.loanpromoweb.promo.*}，即支付宝推广平台的那套任务协议
 * （{@code appletId + stageCode + taskCenId}，状态 {@code NONE_SIGNUP / SIGNUP_COMPLETE / TO_RECEIVE}）。
 * 接入同一套协议的模块直接继承即可，不必各写一份；当前由绿色经营任务使用。
 * <p>注意：这里只是**推广类**任务的基类，不是所有任务 RPC 的基类（森林/庄园/海洋等各有自己的接口域）。
 *
 * @author xiong
 */
public class BasePromoTaskRpcCall {

    /**
     * 查询任务
     *
     * @param appletId appletId
     * @return 结果
     */
    public static String taskQuery(String appletId) {
        return ApplicationHook.requestString("com.alipay.loanpromoweb.promo.task.taskQuery",
                "[{\"appletId\":\"" + appletId + "\",\"completedBottom\":true}]");
    }

    /**
     * 触发任务
     *
     * @param appletId  appletId
     * @param stageCode stageCode
     * @param taskCenId 任务ID
     * @return 结果
     */
    public static String taskTrigger(String appletId, String stageCode, String taskCenId) {
        return ApplicationHook.requestString("com.alipay.loanpromoweb.promo.task.taskTrigger",
                "[{\"appletId\":\"" + appletId + "\",\"stageCode\":\"" + stageCode + "\",\"taskCenId\":\"" + taskCenId
                        + "\"}]");
    }


    public static String signInTrigger(String sceneId) {
        return ApplicationHook.requestString("com.alipay.loanpromoweb.promo.signin.trigger",
                "[{\"extInfo\":{},\"sceneId\":\"" + sceneId + "\"}]");
    }

    /**
     * 公共做任务
     * 使用taskQuery查询任务，taskTrigger触发任务（根据taskProcessStatus状态，报名signup->完成send->领奖receive）
     *
     * @param appletId appletId
     * @param tag 类名
     * @param name 中文说明
     * <p>计数在这里一次收口，调用方只管先包好配置项（网商银行在 wsyhTaskPlay 里、
     * 绿色经营单独一项），上报落进当前作用域：查询失败记失败、空列表记跳过、
     * 逐任务按 {@code name::taskId} 个体键定论——做成/触发失败/不处理（跳过）三选一，
     * 整表都已领完或都是事件任务时这一段不再是空的。name 进键，同配置项里连着跑
     * 福利日和福利金两个活动也不会串键。
     */
    public static void doTask(String appletId, String tag, String name) {
        try {
            String s = taskQuery(appletId);
            JSONObject jo = new JSONObject(s);
            if (!jo.optBoolean("success")) {
                Log.taskResult(name + "任务查询", false, "任务查询被拒："
                        + jo.optString("resultDesc", "服务端没带文案"));
                return;
            }
            JSONObject result = jo.getJSONObject("result");
            JSONArray taskDetailList = result.getJSONArray("taskDetailList");
            if (taskDetailList.length() == 0) {
                Log.reportTask(name + "（本轮列表为空）", Log.Bucket.SKIPPED);
                return;
            }
            for (int i = 0; i < taskDetailList.length(); i++) {
                JSONObject taskDetail = taskDetailList.getJSONObject(i);
                // 不处理的任务也要有个体键；缺 taskId 的按位置，免得几条挤成一个键
                String listedId = taskDetail.optString("taskId", "");
                String listedKey = name + "::" + (listedId.isEmpty() ? "第" + (i + 1) + "条" : listedId);
                //EVENT_TRIGGER、USER_TRIGGER
                String type = taskDetail.getString("sendCampTriggerType");
                if (!"USER_TRIGGER".equals(type) && !"EVENT_TRIGGER".equals(type)) {
                    // 认不得的触发类型不碰它，记跳过（和福利加那边同口径）
                    Log.reportTask(listedKey, Log.Bucket.SKIPPED);
                    continue;
                }

                String status = taskDetail.getString("taskProcessStatus");
                // 事件规则任务服务端不允许手动完成（send 回 [10000005]参数错误），
                // XR 的 doTask 只处理 USER_TRIGGER 的报名/完成；EVENT_TRIGGER 只在待领奖时领奖。
                // 还没到待领奖的记跳过不记待处理：事件做没做服务端说了算，
                // 记待处理会让每一轮都挂着「仍有待完成」，把真待领的淹了
                if ("EVENT_TRIGGER".equals(type) && !"TO_RECEIVE".equals(status)) {
                    Log.reportTask(listedKey, Log.Bucket.SKIPPED);
                    continue;
                }
                String taskId = taskDetail.getString("taskId");
                if ("TO_RECEIVE".equals(status)) {
                    //领取奖品，任务待领奖
                    s = taskTrigger(taskId, "receive", appletId);
                    jo = new JSONObject(s);
                    if (!jo.optBoolean("success")) {
                        Log.taskResult(name + "::" + taskId, false, "领奖被拒："
                                + jo.optString("resultDesc", "服务端没带文案"));
                        continue;
                    }
                } else if ("NONE_SIGNUP".equals(status)) {
                    //没有报名的，先报名，再完成
                    s = taskTrigger(taskId, "signup", appletId);
                    jo = new JSONObject(s);
                    if (!jo.optBoolean("success")) {
                        Log.taskResult(name + "::" + taskId, false, "报名被拒："
                                + jo.optString("resultDesc", "服务端没带文案"));
                        continue;
                    }
                }
                if ("SIGNUP_COMPLETE".equals(status) || "NONE_SIGNUP".equals(status)) {
                    //已报名，待完成，去完成
                    s = taskTrigger(taskId, "send", appletId);
                    jo = new JSONObject(s);
                    if (!jo.optBoolean("success")) {
                        Log.taskResult(name + "::" + taskId, false, "完成触发被拒："
                                + jo.optString("resultDesc", "服务端没带文案"));
                        continue;
                    }
                } else if (!"TO_RECEIVE".equals(status)) {
                    // RECEIVE_SUCCESS（已领完）和没见过的状态都落这里：本轮不处理，记跳过。
                    // 已领完不冒充本轮成功；没见过的状态也不猜它是不是待做
                    Log.reportTask(name + "::" + taskId, Log.Bucket.SKIPPED);
                    continue;
                }
                Log.other(name + "[" + JsonUtil.getValueByPath(taskDetail, "taskExtProps.TASK_MORPHO_DETAIL.title") + "]任务完成");
                Log.reportTask(name + "::" + taskId, true);
            }
        } catch (Throwable th) {
            Log.i(tag, "doTask err:");
            Log.printStackTrace(tag, th);
            // 查询回包结构对不上、或中途某条解析抛了把后面的都断了：
            // 异常键和任务键分开，已经定论的任务不被覆盖
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                String msg = th.getMessage();
                Log.taskResult(name + "任务异常", false, "回包结构对不上（"
                        + th.getClass().getSimpleName()
                        + (msg == null || msg.isEmpty() ? "" : "：" + (msg.length() > 80 ? msg.substring(0, 80) + "…" : msg))
                        + "），这一段后面的任务没跑");
            }
        }
    }

}
