package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 冲鸭攒话费签到（小程序 appId 2021004113642010，业务走 webgw HTTP 直连，不经 mobilegw RPC）：
 * authCode → getToken → query/key → signin/query 判定 → signin/execute/v3 签到。
 * 会话层已抽到 {@link ChongYaHttp}（与浏览任务共用），本类只留签到逻辑。
 * 接口规格经真机抓包与直连实测验证。
 * <p>日志（2026-12-22 合规）：专项只留带面包屑的一行最终结果，原始返回只进长诊断；
 * 奖品金额服务端确认才报获得并计收益，金额读不到只如实记签到成功、不计收益。
 */
public final class ChongYaSign {

    private static final String TAG = "ChongYaSign";
    private static final String KEY = "冲鸭签到";

    private ChongYaSign() {
    }

    public static void checkAndSignIn(boolean force) {
        // 风控归属：冲鸭签到（模块「冲鸭」、子任务「签到」），签到被拦也能归到这里
        io.github.aw1y2z.sesame.util.RiskControlLogger.setModule("冲鸭");
        io.github.aw1y2z.sesame.util.RiskControlLogger.setSubTask("签到");
        if (!force && Status.hasFlagToday("chongyaSignIn")) {
            MagicBoxLog.task(KEY, Log.Bucket.SKIPPED, "今日已签到");
            return;
        }
        try {
            ChongYaHttp.Session session = ChongYaHttp.newSession();
            if (session == null) {
                // 建会话失败的诊断材料已由 ChongYaHttp 出（不含 token/key），这里只定论计数
                MagicBoxLog.task(KEY, Log.Bucket.FAILED, "登录会话未建立，详情见异常日志");
                return;
            }

            JSONObject queryJo = ChongYaHttp.post(session,
                    "/gdbizweb/task/signin/query?" + ChongYaHttp.COMMON_QUERY, new JSONObject());
            if (!MagicBoxLog.success(queryJo)) {
                MagicBoxLog.failRaw(KEY, KEY, "冲鸭签到 · 查签到状态",
                        "/gdbizweb/task/signin/query", MagicBoxLog.codeOf(queryJo),
                        ChongYaHttp.reasonOf(queryJo), queryJo.toString(),
                        "本轮不签到，下轮再查", false, "接口=signin/query");
                return;
            }
            JSONObject queryData = queryJo.optJSONObject("data");
            if (queryData == null) {
                MagicBoxLog.failRaw(KEY, KEY, "冲鸭签到 · 查签到状态",
                        "/gdbizweb/task/signin/query", "MISSING_DATA", "查签到状态响应缺 data",
                        queryJo.toString(), "本轮不签到，下轮再查", false, "接口=signin/query");
                return;
            }
            if (queryData.optBoolean("signinToday", false)) {
                Status.flagToday("chongyaSignIn");
                MagicBoxLog.task(KEY, Log.Bucket.SKIPPED, "今日已签到");
                return;
            }

            JSONObject signJo = ChongYaHttp.post(session,
                    "/gdbizweb/task/signin/execute/v3?" + ChongYaHttp.COMMON_QUERY, new JSONObject());
            if (!MagicBoxLog.success(signJo)) {
                MagicBoxLog.failRaw(KEY, KEY, "冲鸭签到 · 提交签到",
                        "/gdbizweb/task/signin/execute/v3", MagicBoxLog.codeOf(signJo),
                        ChongYaHttp.reasonOf(signJo), signJo.toString(),
                        "本轮不确认，下轮再查", false, "接口=signin/execute/v3");
                return;
            }
            JSONObject signData = signJo.optJSONObject("data");
            String prize = "";
            if (signData != null) {
                JSONArray list = signData.optJSONArray("signInResultVOList");
                if (list != null && list.length() > 0 && list.optJSONObject(0) != null) {
                    prize = list.optJSONObject(0).optString("price", "").trim();
                }
            }
            long amount = parsePrize(prize);
            if (amount > 0) {
                // 服务端 execute 成功且奖品金额明确：报获得并计收益
                MagicBoxLog.task(KEY, Log.Bucket.SUCCESS, "获得[" + prize + "充值金]");
                Log.addReward("充值金", amount);
            } else {
                // 签到已由服务端确认，但奖品金额读不到/为零：不报获得、不计收益，
                // 原始回包走调试样本留档供核对字段
                MagicBoxLog.task(KEY, Log.Bucket.SUCCESS,
                        "签到成功（奖品金额未确认，不计收益）");
                MagicBoxLog.sample("冲鸭签到奖品未确认", signJo.toString());
            }
            Status.flagToday("chongyaSignIn");
        }
        catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task(KEY, Log.Bucket.FAILED, "执行异常，详情见异常日志");
            }
            Log.err(TAG, "checkAndSignIn err:", t);
            MagicBox.reportCatch(KEY, t);
        }
    }

    /** 奖品金额：服务端 price 为数值字符串（如 "5"）；读不到/非整数/非正数返回 0（不计收益） */
    private static long parsePrize(String prize) {
        if (prize == null || prize.isEmpty()) {
            return 0;
        }
        try {
            double v = Double.parseDouble(prize);
            return v > 0 && v == Math.floor(v) ? (long) v : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
