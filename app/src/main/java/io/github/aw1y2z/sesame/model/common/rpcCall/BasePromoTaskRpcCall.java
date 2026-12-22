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
     * doTask 的日志出口：任务逻辑共用一份，日志口径由调用方选。
     * 现行调用方（绿色经营、魔盒网商银行）都传自己的严格口径（面包屑
     * 结果行、失败带诊断、触发成功未领奖记待处理）；默认口径
     * （{@link #DEFAULT_LOG}）无现行调用方，只保留给不传回调的旧接法。
     * oldDetail/oldLine 是默认口径的原文，严格口径忽略。
     */
    public interface TaskLogReporter {
        boolean isSuccess(JSONObject jo);

        void fail(String key, String display, String stage, String api,
                  JSONObject jo, String oldDetail, String decision, String params);

        void failRaw(String key, String display, String stage, String api,
                     String errorCode, String message, String rawText,
                     String oldDetail, String decision, String params);

        void skipped(String key, String display, String detail);

        /** rewardConfirmed=true 才是领奖回包确认；报名/完成触发成功只是待领奖。 */
        void completed(String key, String display, String oldLine, boolean rewardConfirmed);
    }

    /** 默认日志口径：结果行带面包屑双写运行、跳过出跳过行；计数语义保留旧口径（触发成功即完成），严格定论由调用方回调负责。 */
    private static final TaskLogReporter DEFAULT_LOG = new TaskLogReporter() {
        @Override
        public boolean isSuccess(JSONObject jo) {
            return jo.optBoolean("success");
        }

        @Override
        public void fail(String key, String display, String stage, String api,
                         JSONObject jo, String oldDetail, String decision, String params) {
            Log.taskResult(key, false, oldDetail);
        }

        @Override
        public void failRaw(String key, String display, String stage, String api,
                            String errorCode, String message, String rawText,
                            String oldDetail, String decision, String params) {
            Log.taskResult(key, false, oldDetail);
        }

        @Override
        public void skipped(String key, String display, String detail) {
            Log.reportTask(key, Log.Bucket.SKIPPED);
            String crumb = Log.breadcrumb();
            Log.moduleSummary((crumb.isEmpty() ? "" : crumb + " › ")
                    + display + " 跳过：" + detail);
        }

        @Override
        public void completed(String key, String display, String oldLine,
                              boolean rewardConfirmed) {
            String crumb = Log.breadcrumb();
            Log.moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + oldLine);
            Log.reportTask(key, true);
        }
    };

    public static void doTask(String appletId, String tag, String name) {
        doTask(appletId, tag, name, DEFAULT_LOG);
    }

    /**
     * 公共做任务
     * 使用taskQuery查询任务，taskTrigger触发任务（根据taskProcessStatus状态，报名signup->完成send->领奖receive）
     *
     * @param appletId appletId
     * @param tag 类名
     * @param name 中文说明
     * @param log 日志出口（见 {@link TaskLogReporter}；只换日志口径，不改任务逻辑）
     * <p>计数在这里一次收口，调用方只管先包好配置项（网商银行在 wsyhTaskPlay 里、
     * 绿色经营单独一项），上报落进当前作用域：查询失败记失败、空列表记跳过、
     * 逐任务按 {@code name::taskId} 个体键定论——做成/触发失败/不处理（跳过）三选一，
     * 整表都已领完或都是事件任务时这一段不再是空的。name 进键，同配置项里连着跑
     * 福利日和福利金两个活动也不会串键。
     */
    public static void doTask(String appletId, String tag, String name, TaskLogReporter log) {
        String queryApi = "com.alipay.loanpromoweb.promo.task.taskQuery";
        String triggerApi = "com.alipay.loanpromoweb.promo.task.taskTrigger";
        // 最近一次原始回包：结构对不上时交日志出口做诊断（默认口径不用）
        String lastRaw = "";
        try {
            String s = taskQuery(appletId);
            lastRaw = s == null ? "" : s;
            JSONObject jo = new JSONObject(s);
            if (!log.isSuccess(jo)) {
                log.fail(name + "任务查询", name + "任务查询", name + " · 查任务列表",
                        queryApi, jo,
                        "任务查询被拒：" + jo.optString("resultDesc", "服务端没带文案"),
                        "本轮不做该活动任务，下轮再查", "活动=" + name);
                return;
            }
            JSONObject result = jo.getJSONObject("result");
            JSONArray taskDetailList = result.getJSONArray("taskDetailList");
            if (taskDetailList.length() == 0) {
                log.skipped(name + "（本轮列表为空）", name, "本轮任务列表为空");
                return;
            }
            for (int i = 0; i < taskDetailList.length(); i++) {
                JSONObject taskDetail = taskDetailList.getJSONObject(i);
                // 不处理的任务也要有个体键；缺 taskId 的按位置，免得几条挤成一个键
                String listedId = taskDetail.optString("taskId", "");
                String listedKey = name + "::" + (listedId.isEmpty() ? "第" + (i + 1) + "条" : listedId);
                String titleRaw = JsonUtil.getValueByPath(taskDetail,
                        "taskExtProps.TASK_MORPHO_DETAIL.title");
                String title = "null".equals(titleRaw) ? "" : titleRaw;
                String display = title.isEmpty() ? name + "任务" : name + "[" + title + "]";
                //EVENT_TRIGGER、USER_TRIGGER
                String type = taskDetail.getString("sendCampTriggerType");
                if (!"USER_TRIGGER".equals(type) && !"EVENT_TRIGGER".equals(type)) {
                    // 认不得的触发类型不碰它，记跳过（和福利加那边同口径）
                    log.skipped(listedKey, display, "触发类型不在自动处理范围");
                    continue;
                }

                String status = taskDetail.getString("taskProcessStatus");
                // 事件规则任务服务端不允许手动完成（send 回 [10000005]参数错误），
                // XR 的 doTask 只处理 USER_TRIGGER 的报名/完成；EVENT_TRIGGER 只在待领奖时领奖。
                // 还没到待领奖的记跳过不记待处理：事件做没做服务端说了算，
                // 记待处理会让每一轮都挂着「仍有待完成」，把真待领的淹了
                if ("EVENT_TRIGGER".equals(type) && !"TO_RECEIVE".equals(status)) {
                    log.skipped(listedKey, display, "事件任务未到待领奖");
                    continue;
                }
                String taskId = taskDetail.getString("taskId");
                String key = name + "::" + taskId;
                boolean rewardConfirmed = false;
                if ("TO_RECEIVE".equals(status)) {
                    //领取奖品，任务待领奖
                    s = taskTrigger(taskId, "receive", appletId);
                    lastRaw = s == null ? "" : s;
                    jo = new JSONObject(s);
                    if (!log.isSuccess(jo)) {
                        log.fail(key, display, name + " · 领奖", triggerApi, jo,
                                "领奖被拒：" + jo.optString("resultDesc", "服务端没带文案"),
                                "本轮不重试，下轮再查",
                                "活动=" + name + "；stageCode=receive");
                        continue;
                    }
                    rewardConfirmed = true;
                } else if ("NONE_SIGNUP".equals(status)) {
                    //没有报名的，先报名，再完成
                    s = taskTrigger(taskId, "signup", appletId);
                    lastRaw = s == null ? "" : s;
                    jo = new JSONObject(s);
                    if (!log.isSuccess(jo)) {
                        log.fail(key, display, name + " · 报名", triggerApi, jo,
                                "报名被拒：" + jo.optString("resultDesc", "服务端没带文案"),
                                "本轮不做该任务，下轮再查",
                                "活动=" + name + "；stageCode=signup");
                        continue;
                    }
                }
                if ("SIGNUP_COMPLETE".equals(status) || "NONE_SIGNUP".equals(status)) {
                    //已报名，待完成，去完成
                    s = taskTrigger(taskId, "send", appletId);
                    lastRaw = s == null ? "" : s;
                    jo = new JSONObject(s);
                    if (!log.isSuccess(jo)) {
                        log.fail(key, display, name + " · 完成触发", triggerApi, jo,
                                "完成触发被拒：" + jo.optString("resultDesc", "服务端没带文案"),
                                "本轮不领奖，下轮再查",
                                "活动=" + name + "；stageCode=send");
                        continue;
                    }
                } else if (!"TO_RECEIVE".equals(status)) {
                    // RECEIVE_SUCCESS（已领完）和没见过的状态都落这里：本轮不处理，记跳过。
                    // 已领完不冒充本轮成功；没见过的状态也不猜它是不是待做
                    log.skipped(key, display, "RECEIVE_SUCCESS".equals(status)
                            ? "今日已领完" : "任务状态不在自动处理范围");
                    continue;
                }
                log.completed(key, display, name + "[" + titleRaw + "]任务完成",
                        rewardConfirmed);
            }
        } catch (Throwable th) {
            // 查询回包结构对不上、或中途某条解析抛了把后面的都断了：
            // 异常键和任务键分开，已经定论的任务不被覆盖。
            // 堆栈带来源进异常（Log.err 自带面包屑与诊断编号、运行只留一行摘要），
            // 任务定论与原始回包诊断交日志出口 failRaw，本层不另出最终行、不双计；
            // 代际作废不是故障，不打堆栈，只标中断。
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                Log.err(tag, name + " · doTask 异常（定论交日志出口）：", th);
                String msg = th.getMessage();
                String detail = "回包结构对不上（"
                        + th.getClass().getSimpleName()
                        + (msg == null || msg.isEmpty() ? "" : "：" + (msg.length() > 80 ? msg.substring(0, 80) + "…" : msg))
                        + "），这一段后面的任务没跑";
                log.failRaw(name + "任务异常", name + "任务", name + " · 做任务",
                        queryApi + " / " + triggerApi,
                        th.getClass().getSimpleName(), detail, lastRaw, detail,
                        "本轮停止该活动任务，下轮再查", "活动=" + name);
            }
        }
    }

}
