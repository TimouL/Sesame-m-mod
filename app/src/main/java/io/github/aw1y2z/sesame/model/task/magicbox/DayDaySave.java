package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 理财稳当当签到：原样移植 Lovesky DayDaySave（2026-12-14）。
 * 魔盒入口总闸 dayDaySavePlay 新增；原查询间隔/每日签到两字段原样保留在二级页。
 * IsolatedRewardTask 基类语义照原：间隔到期才查、响应须明确成功、
 * 访问被拒绝暂停 24 小时、签到每日最多尝试一次。
 */
public class DayDaySave {
    private final boolean checkIn;
    private final int intervalHours;
    private long lastCallMillis;

    public DayDaySave(boolean checkIn, int intervalHours) {
        this.checkIn = checkIn;
        this.intervalHours = intervalHours;
    }

    private JSONObject call(String api, String body) {
        try {
            long wait = 1500 - (System.currentTimeMillis() - lastCallMillis);
            if (lastCallMillis != 0 && wait > 0) {
                Thread.sleep(wait);
            }
            String resp = ApplicationHook.requestString(api, body, 1, -1);
            lastCallMillis = System.currentTimeMillis();
            if (resp == null || resp.isEmpty()) {
                Log.magicBox("理财稳当当签到：无响应，停止本轮 method=" + api);
                return null;
            }
            JSONObject jo = new JSONObject(resp);
            if (jo.optInt("error", 0) == 1009 || "访问被拒绝".equals(jo.optString("errorMessage"))) {
                RuntimeInfo.getInstance().put("DayDaySave.nextQuery", System.currentTimeMillis() + 86400000L);
                Log.magicBox("理财稳当当签到：访问被拒绝，暂停24小时 method=" + api);
                return null;
            }
            if (jo.optInt("error", 0) == 0 && Boolean.TRUE.equals(jo.opt("success"))) {
                return jo;
            }
            Log.magicBox("理财稳当当签到：响应未明确成功，停止本轮 method=" + api);
            return null;
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return null;
        }
    }

    public void run() {
        if (TaskCommon.IS_ENERGY_TIME) {
            return;
        }
        long next = RuntimeInfo.getInstance().getLong("DayDaySave.nextQuery", 0L);
        if (System.currentTimeMillis() < next) {
            return;
        }
        long start = System.currentTimeMillis();
        Log.magicBox("【魔盒】理财稳当当签到 › dayDaySavePlay 开始");
        try {
            RuntimeInfo.getInstance().put("DayDaySave.nextQuery",
                    System.currentTimeMillis() + intervalHours * 3600000L);
            JSONObject index = call("com.alipay.ficcscenepromobff.needle.daydaysave.index",
                    "[{\"bizScenario\":\"huangjinpiao\"}]");
            JSONObject result = index == null ? null : index.optJSONObject("result");
            if (result == null || !(result.opt("hasSignIn") instanceof Boolean)) {
                Log.magicBox("理财稳当当签到：缺少明确签到状态，停止本轮");
            } else if (result.getBoolean("hasSignIn")) {
                Log.magicBox("理财稳当当签到：已经签到");
            } else if (!checkIn) {
                Log.magicBox("理财稳当当签到：未签到，签到开关未开启");
            } else {
                SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
                sdf.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
                String today = sdf.format(new Date());
                if (today.equals(RuntimeInfo.getInstance().getString("DayDaySave.attempt.signIn"))) {
                    Log.magicBox("理财稳当当签到：今日已尝试该动作，等待下一日");
                } else {
                    RuntimeInfo.getInstance().put("DayDaySave.attempt.signIn", today);
                    if (call("com.alipay.ficcscenepromobff.needle.daydaysave.signIn", "[null]") != null) {
                        Log.magicBox("理财稳当当签到：签到接口返回成功");
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        Log.magicBox("【魔盒】理财稳当当签到 › dayDaySavePlay 结束：完成，耗时"
                + (System.currentTimeMillis() - start) / 1000 + "s");
    }
}
