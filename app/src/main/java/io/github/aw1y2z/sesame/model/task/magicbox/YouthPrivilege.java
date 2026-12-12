package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 青春特权签到：原样移植 Sesame-F YouthPrivilege（2026-12-13）。
 * 需学生认证；action 可签才签，每天最多一次。日志文案照 F 原文。
 */
public class YouthPrivilege {
    private final boolean checkIn;
    private final int intervalHours;

    public YouthPrivilege(boolean checkIn, int intervalHours) {
        this.checkIn = checkIn;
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
            int nowMinutes = (int) (System.currentTimeMillis() / 60000L);
            int lastMinutes = Status.getIntFlagToday("youthPrivilegeLastQueryMinutes");
            if (lastMinutes > 0 && nowMinutes - lastMinutes < intervalHours * 60) {
                return;
            }
            Status.setIntFlagToday("youthPrivilegeLastQueryMinutes", nowMinutes);
            JSONObject info = query("alipay.membertangram.biz.rpc.student.queryCheckInModel",
                    "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"skipTaskModule\":false}]")
                    .optJSONObject("studentCheckInInfo");
            if (info == null) {
                Log.magicBox("青春特权签到：未返回签到状态，本轮结束");
                return;
            }
            String action = info.optString("action");
            if (!"CHECK_IN".equals(action)) {
                Log.magicBox("青春特权签到：当前没有可执行的签到动作");
                return;
            }
            if (!checkIn) {
                Log.magicBox("青春特权签到：可签到，领取开关未开启");
                return;
            }
            if (Status.hasFlagToday("youthPrivilegeCheckIn")) {
                return;
            }
            JSONObject r = query("alipay.membertangram.biz.rpc.student.checkIn",
                    "[{\"source\":\"ch_appcenter__chsub_9patch\"}]");
            if (r.length() > 0) {
                Status.flagToday("youthPrivilegeCheckIn");
                Log.magicBox("青春特权签到：签到接口返回成功");
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }
}
