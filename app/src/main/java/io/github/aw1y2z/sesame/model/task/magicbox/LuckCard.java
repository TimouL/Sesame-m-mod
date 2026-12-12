package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 好运卡任务状态：原样移植 Sesame-F LuckCardStatus（2026-12-12）。
 * 适配：IsolatedRewardTask 基类的启用/查询间隔由魔盒入口开关与间隔字段承担，
 * Run.query -> ApplicationHook.requestString 直调解析；日志文案照 F 原文。
 * F 原逻辑只查状态不做任务，本移植不加做任务动作。
 */
public class LuckCard {
    private final boolean inspect;
    private final int intervalHours;

    public LuckCard(boolean inspect, int intervalHours) {
        this.inspect = inspect;
        this.intervalHours = intervalHours;
    }

    private JSONObject query(String api, String body) {
        try {
            String resp = ApplicationHook.requestString(api, body);
            return resp == null || resp.isEmpty() ? new JSONObject() : new JSONObject(resp);
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return new JSONObject();
        }
    }

    public void run() {
        try {
            if (!inspect) {
                Log.magicBox("好运卡任务状态：查询开关未开启");
                return;
            }
            int nowMinutes = (int) (System.currentTimeMillis() / 60000L);
            int lastMinutes = Status.getIntFlagToday("luckCardLastQueryMinutes");
            if (lastMinutes > 0 && nowMinutes - lastMinutes < intervalHours * 60) {
                return;
            }
            Status.setIntFlagToday("luckCardLastQueryMinutes", nowMinutes);
            JSONObject result = query("com.alipay.pcreditcardweb.activity.LuckCard.consult", "[]").optJSONObject("result");
            JSONObject taskInfo = result == null ? null : result.optJSONObject("taskInfo");
            if ((taskInfo != null ? taskInfo.optString("taskCenterId", "") : "").isEmpty()) {
                Log.magicBox("好运卡任务状态：当前没有任务中心");
                return;
            }
            JSONArray taskList = query("com.alipay.pcreditcardweb.activity.LuckCard.queryTaskList", "[]").optJSONArray("result");
            if (taskList == null || taskList.length() > 100) {
                Log.magicBox("好运卡任务状态：任务列表格式不明确");
                return;
            }
            int total = 0;
            int done = 0;
            int pending = 0;
            int other = 0;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject item = taskList.optJSONObject(i);
                if (item == null) {
                    other++;
                } else {
                    total++;
                    String status = item.optString("taskProcessStatus");
                    if ("RECEIVE_SUCCESS".equals(status)) {
                        done++;
                    } else if ("NONE_SIGNUP".equals(status) || "SIGNUP_COMPLETE".equals(status)) {
                        pending++;
                    } else {
                        other++;
                    }
                }
            }
            Log.magicBox("好运卡任务状态：任务=" + total + "，已完成=" + done + "，待处理=" + pending + "，其他=" + other);
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }
}
