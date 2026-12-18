package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.model.task.antMember.AntMemberRpcCall;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 我的快递福利加（从会员组 AntMember 原样搬来，2026-12-11）。
 * <p>
 * mod 的 RecommendTask / OrdinaryTask 本就是 F 的逐字移植（与 F AntMember 2386 行起
 * 一字不差），这次只搬位置、不改逻辑：
 * - 日志改走 {@code Log.magicBox}（魔盒日志），不再写运行日志/其他日志；
 * - 其余接口、判断、间隔、每日标记全部原样。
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
                Log.reportTask("推荐任务查询", false);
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
                    Log.reportTask("推荐::" + (code.isEmpty() ? "不可达" + i : code), Log.Bucket.SKIPPED);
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
                    if (Status.hasFlagToday(welfareFlag)) {
                        Log.reportTask(taskCode, Log.Bucket.SKIPPED);
                        continue;
                    }
                    if ("WELFARE_PLUS_ANT_FOREST".equals(taskCode)) {
                        //String forestHomePageResponse = AntMemberRpcCall.queryforestHomePage();
                        String forestTaskResponse = AntMemberRpcCall.forestTask();
                        TimeUtil.sleep(500);
                        String forestreceiveTaskAward = AntMemberRpcCall.forestreceiveTaskAward();
                    }
                    else if ("WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                        //String oceanHomePageResponse = AntMemberRpcCall.queryoceanHomePage();
                        String oceanTaskResponse = AntMemberRpcCall.oceanTask();
                        TimeUtil.sleep(500);
                        String oceanreceiveTaskAward = AntMemberRpcCall.oceanreceiveTaskAward();
                    }
                    Status.flagToday(welfareFlag);
                    // 触发和领奖的响应 F 原版就没看：记待处理，不跟着日志假报完成
                    Log.reportTask(taskCode, Log.Bucket.PENDING);
                    if (taskBaseInfo != null) {
                        String appletName = taskBaseInfo.optString("appletName", "Unknown Applet");
                        Log.magicBox("我的快递💌完成[" + appletName + "]");
                    }
                }
                if (taskMaterial == null || !taskMaterial.has("taskId")) {
                    // 如果 taskMaterial 为 null 或者不包含 taskId，跳过。
                    // 森林/海洋那两条上面已经定论过，这里只给没定论的补跳过，
                    // 同键会把上面的待处理覆盖掉，所以键要分开
                    if (!"WELFARE_PLUS_ANT_FOREST".equals(taskCode) && !"WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                        Log.reportTask("推荐::" + (taskCode.isEmpty() ? "缺taskId" + i : taskCode), Log.Bucket.SKIPPED);
                    }
                    continue;
                }
                // 获取 taskId
                String taskId = taskMaterial.getString("taskId");
                // 调用 trigger 方法
                String triggerResponse = AntMemberRpcCall.trigger(taskId);
                JSONObject triggerResult = new JSONObject(triggerResponse);
                // 检查 success 字段
                boolean success = triggerResult.getBoolean("success");
                if (success) {
                    // 从 triggerResponse 中获取 prizeSendInfo 数组
                    JSONArray prizeSendInfo = triggerResult.getJSONArray("prizeSendInfo");
                    if (prizeSendInfo.length() > 0) {
                        JSONObject prizeInfo = prizeSendInfo.getJSONObject(0);
                        JSONObject extInfo = prizeInfo.getJSONObject("extInfo");
                        // 获取 promoCampName
                        String promoCampName = extInfo.optString("promoCampName", "Unknown Promo Campaign");
                        // 输出日志信息
                        Log.magicBox("我的快递💌完成[" + promoCampName + "]");
                        Log.reportTask("推荐::" + taskId, true);
                    } else {
                        Log.reportTask("推荐::" + taskId, Log.Bucket.PENDING);
                    }
                } else {
                    Log.reportTask("推荐::" + taskId, false);
                }
            }
            if (reported == 0) {
                Log.reportTask("推荐任务（本轮列表为空）", Log.Bucket.SKIPPED);
            }
        }
        catch (Throwable th) {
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
                Log.reportTask("普通任务查询", false);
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
                    if ("RECEIVE_SUCCESS".equals(taskProcessStatus) || "EVENT_TRIGGER".equals(sendCampTriggerType)) {
                        // 已领完/事件规则任务不做：记跳过，整表这类时这一段不再是空的
                        Log.reportTask("普通::" + taskId, Log.Bucket.SKIPPED);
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
                            // 获取 prizeName
                            String prizeName = prizeSendInfo.getJSONObject(0).getString("prizeName");
                            Log.magicBox("我的快递💌完成[" + prizeName + "]");
                            Log.reportTask("普通::" + taskId, true);
                        }
                        else {
                            Log.magicBox("我的快递💌普通任务 sendtrigger 失败 taskId=" + taskId);
                            Log.reportTask("普通::" + taskId, false);
                        }
                        TimeUtil.sleep(1000);
                    }
                }
                if (reported == 0) {
                    Log.reportTask("普通任务（本轮列表为空）", Log.Bucket.SKIPPED);
                }
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "OrdinaryTask err:", th);
            MagicBox.reportCatch("福利加普通任务", th);
        }
    }
}
