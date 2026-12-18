package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 冲鸭攒话费签到（小程序 appId 2021004113642010，业务走 webgw HTTP 直连，不经 mobilegw RPC）：
 * authCode → getToken → query/key → signin/query 判定 → signin/execute/v3 签到。
 * 会话层已抽到 {@link ChongYaHttp}（与浏览任务共用），本类只留签到逻辑。
 * 接口规格经真机抓包与直连实测验证。
 */
public final class ChongYaSign {

    private static final String TAG = "ChongYaSign";

    private ChongYaSign() {
    }

    public static void checkAndSignIn(boolean force) {
        // 风控归属：冲鸭签到（模块「冲鸭」、子任务「签到」），签到被拦也能归到这里
        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("冲鸭");
        io.github.aw1y2z.sesame.util.RiskControlLogger.setSubTask("签到");
        if (!force && Status.hasFlagToday("chongyaSignIn")) {
            Log.reportTask("冲鸭签到", Log.Bucket.SKIPPED);
            return;
        }
        try {
            ChongYaHttp.Session session = ChongYaHttp.newSession("魔盒🦆冲鸭签到");
            if (session == null) {
                Log.reportTask("冲鸭签到", false);
                return;
            }

            JSONObject queryJo = ChongYaHttp.post(session,
                    "/gdbizweb/task/signin/query?" + ChongYaHttp.COMMON_QUERY, new JSONObject());
            if (failed(queryJo)) {
                Log.reportTask("冲鸭签到", false);
                return;
            }
            JSONObject queryData = queryJo.optJSONObject("data");
            if (queryData == null) {
                Log.reportTask("冲鸭签到", false);
                return;
            }
            if (queryData.optBoolean("signinToday", false)) {
                Status.flagToday("chongyaSignIn");
                Log.reportTask("冲鸭签到", Log.Bucket.SKIPPED);
                return;
            }

            JSONObject signJo = ChongYaHttp.post(session,
                    "/gdbizweb/task/signin/execute/v3?" + ChongYaHttp.COMMON_QUERY, new JSONObject());
            if (failed(signJo)) {
                Log.reportTask("冲鸭签到", false);
                return;
            }
            JSONObject signData = signJo.optJSONObject("data");
            String prize = "";
            if (signData != null) {
                JSONArray list = signData.optJSONArray("signInResultVOList");
                if (list != null && list.length() > 0) {
                    prize = list.optJSONObject(0).optString("price", "");
                }
            }
            Log.magicBox("魔盒🦆冲鸭签到#获得[" + (prize.isEmpty() ? "?" : prize) + "充值金]");
            Log.reportTask("冲鸭签到", true);
            Status.flagToday("chongyaSignIn");
        }
        catch (Throwable t) {
            Log.err(TAG, "checkAndSignIn err:", t);
            MagicBox.reportCatch("冲鸭签到", t);
        }
    }

    private static boolean failed(JSONObject jo) {
        if (jo == null || !jo.optBoolean("success", false)) {
            Log.magicBox("魔盒🦆冲鸭签到⚠️接口失败：" + jo);
            return true;
        }
        return false;
    }
}
