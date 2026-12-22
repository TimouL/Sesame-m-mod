package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.model.task.antMember.AntMemberRpcCall;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 我的快递福利加（从会员组 AntMember 原样搬来，2026-12-11）。
 * <p>
 * mod 的 RecommendTask / OrdinaryTask 本就是 F 的逐字移植（与 F AntMember 2386 行起
 * 一字不差），这次只搬位置、不改逻辑：
 * - 日志走 {@link MagicBoxLog}（2026-12-22 合规）：专项只留带面包屑的一行最终
 *   结果，原始返回只进诊断/样本，异常进异常日志；
 * - 其余接口、判断、间隔、每日标记全部原样。森林/海洋两条触发与领奖响应
 *   原版就没看：日志只记待处理、不报完成不计收益，置每日标记是原逻辑不动。
 */
public class ExpressFuLiJia {

    private static final String TAG = "ExpressFuLiJia";

    /** 魔盒「我的快递」入口调用：先推荐任务，再普通任务。 */
    public void run() {
        recommendTask();
        ordinaryTask();
    }

    private void recommendTask() {
        try {
            // 调用 AntMemberRpcCall.queryRecommendTask() 获取 JSON 数据
            String response = AntMemberRpcCall.queryRecommendTask();
            JSONObject jsonResponse = new JSONObject(response);
            // 获取 taskDetailList 数组
            JSONArray taskDetailList = jsonResponse.optJSONArray("taskDetailList");
            if (taskDetailList == null) {
                MagicBoxLog.fail("推荐任务查询", "推荐任务查询", "福利加推荐任务 · 查列表",
                        "alipay.promoprod.task.listQuery", jsonResponse,
                        "本轮不做推荐任务，下轮再查", false,
                        "consultAccessFlag=true（taskCenInfo 不记录）");
                return;
            }
            int reported = 0;
            // 遍历 taskDetailList
            for (int i = 0; i < taskDetailList.length(); i++) {
                JSONObject taskDetail = taskDetailList.optJSONObject(i);
                if (taskDetail == null) {
                    continue;
                }
                reported++;
                // 检查 "canAccess" 的值是否为 true
                boolean canAccess = taskDetail.optBoolean("canAccess", false);
                if (!canAccess) {
                    // 如果 "canAccess" 不为 true，跳过；计数里记一笔，整表都不可达时
                    // 这一段才不是空的（标识取不到就用序号，别把几个任务并成一个键）
                    JSONObject mat = taskDetail.optJSONObject("taskMaterial");
                    String code = mat == null ? "" : mat.optString("taskCode", "");
                    MagicBoxLog.task("推荐::" + (code.isEmpty() ? "不可达" + i : code),
                            "推荐任务" + (code.isEmpty() ? "" : "[" + code + "]"),
                            Log.Bucket.SKIPPED, "不可达");
                    continue;
                }
                // 获取 taskMaterial 对象
                JSONObject taskMaterial = taskDetail.optJSONObject("taskMaterial");
                // 获取 taskBaseInfo 对象
                JSONObject taskBaseInfo = taskDetail.optJSONObject("taskBaseInfo");
                // 获取 taskCode
                String taskCode = taskMaterial.optString("taskCode", "");
                // 根据 taskCode 执行不同的操作
                if ("WELFARE_PLUS_ANT_FOREST".equals(taskCode) || "WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                    // 福利加任务每日只做一次：服务端在完成后仍把该条目留在列表里（状态不翻），
                    // 不做标记会每轮重复调用触发与领奖接口
                    String welfareFlag = "AntMember::welfarePlus::" + taskCode;
                    String welfareName = taskBaseInfo == null ? ""
                            : taskBaseInfo.optString("appletName", "");
                    if (welfareName.isEmpty()) {
                        welfareName = "WELFARE_PLUS_ANT_FOREST".equals(taskCode)
                                ? "森林活力" : "海洋碎片";
                    }
                    // 今日已处理标记：✓我的快递强制选中时绕过、照查服务端状态
                    if (Status.hasFlagToday(welfareFlag)
                            && !ExecContext.forceBypassesDone("expressPlay")) {
                        MagicBoxLog.task(taskCode, welfareName, Log.Bucket.SKIPPED,
                                "今日已处理");
                        continue;
                    }
                    if ("WELFARE_PLUS_ANT_FOREST".equals(taskCode)) {
                        //String forestHomePageResponse = AntMemberRpcCall.queryforestHomePage();
                        String forestTaskResponse = AntMemberRpcCall.forestTask();
                        TimeUtil.sleep(500);
                        String forestreceiveTaskAward = AntMemberRpcCall.forestreceiveTaskAward();
                        // 响应原版没看：只留样本供核对，不据此报完成/计收益
                        MagicBoxLog.sample("福利加森林活力领奖未核对", forestreceiveTaskAward);
                    }
                    else if ("WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                        //String oceanHomePageResponse = AntMemberRpcCall.queryoceanHomePage();
                        String oceanTaskResponse = AntMemberRpcCall.oceanTask();
                        TimeUtil.sleep(500);
                        String oceanreceiveTaskAward = AntMemberRpcCall.oceanreceiveTaskAward();
                        MagicBoxLog.sample("福利加海洋碎片领奖未核对", oceanreceiveTaskAward);
                    }
                    // 置标记是原逻辑行为（防每轮重复调用），日志口径不跟着假报完成：
                    // 未看响应只记待处理、不计收益
                    Status.flagToday(welfareFlag);
                    if (taskMaterial == null || !taskMaterial.has("taskId")) {
                        // 后面没有 trigger 定论：这一行就是最终结果，记待处理
                        MagicBoxLog.task(taskCode, welfareName, Log.Bucket.PENDING,
                                "已触发并调用领奖，响应未核对，不确认完成与收益");
                    } else {
                        // 后面 trigger 用同一键定论，只留一行最终结果；这里是过程
                        MagicBoxLog.runtime(welfareName
                                + "已触发并调用领奖，响应未核对，不确认完成与收益");
                    }
                }
                if (taskMaterial == null || !taskMaterial.has("taskId")) {
                    // 如果 taskMaterial 为 null 或者不包含 taskId，跳过。
                    // 森林/海洋那两条上面已经定论过，这里只给没定论的补跳过，
                    // 同键会把上面的待处理覆盖掉，所以键要分开
                    if (!"WELFARE_PLUS_ANT_FOREST".equals(taskCode) && !"WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                        MagicBoxLog.task("推荐::" + (taskCode.isEmpty() ? "缺taskId" + i : taskCode),
                                "推荐任务" + (taskCode.isEmpty() ? "" : "[" + taskCode + "]"),
                                Log.Bucket.SKIPPED, "缺 taskId");
                    }
                    continue;
                }
                // 获取 taskId
                String taskId = taskMaterial.getString("taskId");
                // 调用 trigger 方法
                String triggerResponse = AntMemberRpcCall.trigger(taskId);
                JSONObject triggerResult = new JSONObject(triggerResponse);
                // 森林/海洋条目上面已按 taskCode 记过待处理：trigger 定论用同一键
                // 覆盖，不把同一条任务数两次
                boolean welfare = "WELFARE_PLUS_ANT_FOREST".equals(taskCode)
                        || "WELFARE_PLUS_ANT_OCEAN".equals(taskCode);
                String key = welfare ? taskCode : "推荐::" + taskId;
                String display = taskBaseInfo == null ? ""
                        : taskBaseInfo.optString("appletName", "");
                if (display.isEmpty()) {
                    display = "推荐任务" + (taskCode.isEmpty() ? "" : "[" + taskCode + "]");
                }
                // 检查 success 字段
                boolean success = triggerResult.getBoolean("success");
                if (success) {
                    // 从 triggerResponse 中获取 prizeSendInfo 数组
                    JSONArray prizeSendInfo = triggerResult.getJSONArray("prizeSendInfo");
                    if (prizeSendInfo.length() > 0) {
                        JSONObject prizeInfo = prizeSendInfo.getJSONObject(0);
                        JSONObject extInfo = prizeInfo.getJSONObject("extInfo");
                        // 获取 promoCampName（活动名不是奖品数量，不据此计收益）
                        String promoCampName = extInfo.optString("promoCampName", "Unknown Promo Campaign");
                        MagicBoxLog.task(key, display, Log.Bucket.SUCCESS,
                                "奖品已发放[" + promoCampName + "]");
                    } else {
                        MagicBoxLog.task(key, display, Log.Bucket.PENDING,
                                "服务端确认成功但无奖品信息，待处理");
                        MagicBoxLog.sample("福利加推荐任务无奖品信息", triggerResponse);
                    }
                } else {
                    MagicBoxLog.fail(key, display, "福利加推荐任务 · 发奖",
                            "alipay.promoprod.applet.trigger", triggerResult,
                            "本轮不确认，下轮再试", false,
                            "taskId=" + taskId + "；stageCode=send（taskCenInfo 不记录）");
                }
            }
            if (reported == 0) {
                MagicBoxLog.task("推荐任务（本轮列表为空）", Log.Bucket.SKIPPED,
                        "本轮列表为空");
            }
        }
        catch (Throwable th) {
            if (!(th instanceof TaskCancelledException)) {
                MagicBoxLog.task("福利加推荐任务", Log.Bucket.FAILED,
                        "执行异常，详情见异常日志");
            }
            Log.err(TAG, "RecommendTask err:", th);
            MagicBox.reportCatch("福利加推荐任务", th);
        }
    }

    private void ordinaryTask() {
        try {
            // 调用 AntMemberRpcCall.queryOrdinaryTask() 获取 JSON 数据
            String response = AntMemberRpcCall.queryOrdinaryTask();
            JSONObject jsonResponse = new JSONObject(response);
            // 检查是否请求成功
            if (!jsonResponse.getBoolean("success")) {
                // 查询被拒是失败：以前整段静默，推荐任务也空着时配置项直接未上报
                MagicBoxLog.fail("普通任务查询", "普通任务查询", "福利加普通任务 · 查列表",
                        "alipay.promoprod.task.listQuery", jsonResponse,
                        "本轮不做普通任务，下轮再查", false,
                        "consultAccessFlag=true（taskCenInfo 不记录）");
                return;
            }
            {
                int reported = 0;
                // 获取任务详细列表
                JSONArray taskDetailList = jsonResponse.getJSONArray("taskDetailList");
                // 遍历任务详细列表
                for (int i = 0; i < taskDetailList.length(); i++) {
                    // 获取当前任务对象
                    JSONObject task = taskDetailList.getJSONObject(i);
                    // 提取任务 ID、处理状态和触发类型
                    String taskId = task.optString("taskId");
                    String taskProcessStatus = task.optString("taskProcessStatus");
                    String sendCampTriggerType = task.optString("sendCampTriggerType");
                    reported++;
                    String key = "普通::" + (taskId.isEmpty() ? "缺taskId" + i : taskId);
                    if ("RECEIVE_SUCCESS".equals(taskProcessStatus) || "EVENT_TRIGGER".equals(sendCampTriggerType)) {
                        // 已领完/事件规则任务不做：记跳过，整表这类时这一段不再是空的
                        MagicBoxLog.task(key, "普通任务", Log.Bucket.SKIPPED,
                                "RECEIVE_SUCCESS".equals(taskProcessStatus)
                                        ? "已领取" : "事件规则任务");
                        continue;
                    }
                    // 检查任务状态和触发类型，执行触发操作
                    if (!"RECEIVE_SUCCESS".equals(taskProcessStatus) && !"EVENT_TRIGGER".equals(sendCampTriggerType)) {
                        // 调用 signuptrigger 方法
                        String signuptriggerResponse = AntMemberRpcCall.signuptrigger(taskId);
                        // 调用 sendtrigger 方法
                        String sendtriggerResponse = AntMemberRpcCall.sendtrigger(taskId);
                        // 解析 sendtriggerResponse
                        JSONObject sendTriggerJson = new JSONObject(sendtriggerResponse);
                        // 判断任务是否成功
                        if (sendTriggerJson.getBoolean("success")) {
                            // 从 sendtriggerResponse 中获取 prizeSendInfo 数组
                            JSONArray prizeSendInfo = sendTriggerJson.getJSONArray("prizeSendInfo");
                            // 获取 prizeName（只有奖品名、无数量字段核对，不计收益）
                            String prizeName = prizeSendInfo.getJSONObject(0).getString("prizeName");
                            MagicBoxLog.task(key, "普通任务", Log.Bucket.SUCCESS,
                                    "奖品已发放[" + prizeName + "]");
                        }
                        else {
                            MagicBoxLog.fail(key, "普通任务", "福利加普通任务 · 发奖",
                                    "alipay.promoprod.applet.trigger", sendTriggerJson,
                                    "本轮不确认，下轮再试", false,
                                    "taskId=" + taskId + "；stageCode=send"
                                            + "（signup 响应未核对；taskCenInfo 不记录）");
                        }
                        TimeUtil.sleep(1000);
                    }
                }
                if (reported == 0) {
                    MagicBoxLog.task("普通任务（本轮列表为空）", Log.Bucket.SKIPPED,
                            "本轮列表为空");
                }
            }
        }
        catch (Throwable th) {
            if (!(th instanceof TaskCancelledException)) {
                MagicBoxLog.task("福利加普通任务", Log.Bucket.FAILED,
                        "执行异常，详情见异常日志");
            }
            Log.err(TAG, "OrdinaryTask err:", th);
            MagicBox.reportCatch("福利加普通任务", th);
        }
    }
}
