package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 实体红包任务（问卷红包）：原样移植 Sesame-F PromoprodRewards（2026-12-12）。
 * 适配：IsolatedRewardTask 基类的启用/查询间隔由魔盒入口开关与间隔字段承担，
 * Run.query -> ApplicationHook.requestString 直调解析；日志文案照 F 原文。
 * F 原逻辑只查状态、领取参数未确认时不发送领取请求，本移植照原样不领取。
 */
public class PromoprodRewards {
    private final boolean inspect;
    private final boolean claimCompleted;
    private final int intervalHours;

    public PromoprodRewards(boolean inspect, boolean claimCompleted, int intervalHours) {
        this.inspect = inspect;
        this.claimCompleted = claimCompleted;
        this.intervalHours = intervalHours;
    }

    public void run() {
        try {
            if (!inspect && !claimCompleted) {
                Log.magicBox("实体红包任务：查询和领取开关均未开启");
                return;
            }
            int nowMinutes = (int) (System.currentTimeMillis() / 60000L);
            int lastMinutes = Status.getIntFlagToday("promoprodLastQueryMinutes");
            if (lastMinutes > 0 && nowMinutes - lastMinutes < intervalHours * 60) {
                return;
            }
            Status.setIntFlagToday("promoprodLastQueryMinutes", nowMinutes);
            String resp = ApplicationHook.requestString("alipay.promoprod.task.listQuery",
                    "[{\"consultAccessFlag\":true,\"taskCenInfo\":\"MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA\"}]");
            JSONArray taskDetailList = new JSONObject(resp == null ? "{}" : resp).optJSONArray("taskDetailList");
            if (taskDetailList == null || taskDetailList.length() > 100) {
                Log.magicBox("实体红包任务：任务列表格式不明确");
                return;
            }
            int total = 0;
            int done = 0;
            int other = 0;
            for (int i = 0; i < taskDetailList.length(); i++) {
                JSONObject item = taskDetailList.optJSONObject(i);
                if (item == null) {
                    other++;
                } else {
                    String taskType = item.optString("taskType");
                    String status = item.optString("taskProcessStatus");
                    if ("TRANSFORMER".equals(taskType)) {
                        total++;
                        if ("RECEIVE_SUCCESS".equals(status)) {
                            done++;
                        }
                    } else {
                        other++;
                    }
                }
            }
            Log.magicBox("实体红包任务：实体红包任务=" + total + "，已完成状态=" + done + "，其他任务=" + other + "，领取流程待服务端参数确认");
            if (!claimCompleted || done <= 0) {
                return;
            }
            Log.magicBox("实体红包任务：发现已完成任务，但奖励参数未确认，本轮不发送领取请求");
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }
}
