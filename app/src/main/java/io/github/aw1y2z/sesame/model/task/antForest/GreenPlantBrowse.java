package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 绿植浏览任务（{@code GUANG_TASK}，页面上叫「浏览精选商品赚水滴」）。
 *
 * <p>三项收益一起发：**15g 森林能量** + 5 会员积分 + 200 水滴，只要 15g 能量就够本，故只做这一条。
 *
 * <p>完成动作分两步，缺一不可：
 * <ol>
 *   <li>翻商品流 {@code queryPlantFeedsItemList}（页面上要滑到列表底部，翻页即为"看过"）；</li>
 *   <li>领奖 {@code plantAward}，且 {@code awardType} 必须传**任务类型**（{@code GUANG_TASK}），
 *       传 {@code WATER} 领到的是浇水的额度、任务不会完成。</li>
 * </ol>
 */
public class GreenPlantBrowse {

    private static final String TAG = GreenPlantBrowse.class.getSimpleName();

    /** 只处理这一个任务 */
    private static final String TASK_CODE = "GUANG_TASK";

    /** 当日已完成的标记：一天只做一次，重跑不再翻页也不再领奖 */
    private static final String FLAG_DONE = "forest::marketBrowseDone";

    /**
     * 翻页区间：页面进入时**第 1 页已随初始化下发**，用户滑动才请求第 2、3 页，
     * 故从 2 开始（照官方轨迹，避免多请求一页）。
     */
    private static final int FIRST_PAGE = 2;
    private static final int LAST_PAGE = 3;

    /** 每页条数 */
    private static final int PAGE_SIZE = 20;

    /** 两页之间的停留：页面滑到底再滑下一页，官方两次请求间隔约 7 秒 */
    private static final long PAGE_INTERVAL_MS = 7000L;

    /** 看完到领奖之间的停留：页面有 30 秒倒计时，官方在此停留约 21 秒 */
    private static final long STAY_BEFORE_AWARD_MS = 21000L;

    private GreenPlantBrowse() {
    }

    /**
     * 跑一轮；调用方按开关决定是否调用。
     * <p>各提前返回都要留痕：否则「今日已做」「列表里没这个任务」「今日已领过」三种情况
     * 在日志里都是零输出，排查时分不清是没跑、跑了没找到、还是已经做过。
     */
    public static void run() {
        try {
            if (Status.hasFlagToday(FLAG_DONE)
                    && !ExecContext.forceBypassesDone("marketBrowseTask")) {
                ForestLog.task("绿植浏览", "绿植浏览", Log.Bucket.SKIPPED, "今日已做");
                return;
            }
            boolean[] queryFailed = {false};
            JSONObject task = queryGuangTask(queryFailed);
            if (task == null) {
                // 列表没查到和列表里没这个任务分开：前者是失败，后者才是跳过
                ForestLog.task("绿植浏览", "绿植浏览",
                        queryFailed[0] ? Log.Bucket.FAILED : Log.Bucket.SKIPPED,
                        queryFailed[0] ? "任务列表查询失败" : "任务列表中无此任务");
                return;
            }
            if (task.optBoolean("completed", false)) {
                // 已领过：只是没打本地标记，补上即可
                Status.flagToday(FLAG_DONE);
                ForestLog.task("绿植浏览", "绿植浏览", Log.Bucket.SKIPPED,
                        "服务端已是已完成");
                return;
            }
            browseFeeds();
            // 页面倒计时（30 秒）走完才可领奖，照官方停留节奏
            TimeUtil.sleep(STAY_BEFORE_AWARD_MS);
            if (receiveAward()) {
                Status.flagToday(FLAG_DONE);
                Log.reportTask("绿植浏览", true);
            } else {
                // 不落标记：服务端这次没收，下一轮还能再试
                ForestLog.task("绿植浏览", "绿植浏览", Log.Bucket.FAILED,
                        "领奖失败，下次重试");
            }
        } catch (Throwable t) {
            Log.err(TAG, "run err:", t);
            ForestLog.task("绿植浏览", "绿植浏览", Log.Bucket.FAILED, "异常，详情见异常日志");
        }
    }

    /** 在任务列表里找 {@code GUANG_TASK}；找不到（今日已下线）返回 null */
    private static JSONObject queryGuangTask(boolean[] queryFailed) {
        JSONObject jo = parse(rpc("com.alipay.ugshopping.biz.service.rpc.plant.PlantFacade.queryPlantTaskList",
                "[{\"bizType\":\"forestMemberCorp\",\"chInfo\":\"forestWater\"}]"));
        JSONArray list = jo == null ? null : jo.optJSONArray("taskList");
        // 没回包、或回包里连任务列表都没有：查询失败，不是「今日没下发」
        queryFailed[0] = list == null;
        if (list == null) {
            if (jo != null) {
                ForestLog.diagnose("绿植浏览 · 任务列表查询", "queryPlantTaskList", jo,
                        "本轮跳过绿植浏览", ForestLog.expectedBusiness(jo), "阶段=任务列表查询");
            } else {
                ForestLog.diagnose("绿植浏览 · 任务列表查询", "queryPlantTaskList",
                        "EMPTY_RESPONSE", "任务列表无回包或解析失败", "",
                        "本轮跳过绿植浏览", false, "阶段=任务列表查询",
                        "返回任务列表", "无可用回包");
            }
        }
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject task = list.optJSONObject(i);
            if (task != null && TASK_CODE.equals(task.optString("taskCode"))) {
                return task;
            }
        }
        return null;
    }

    /**
     * 按官方轨迹浏览：翻第 2、3 页（第 1 页已随页面初始化下发），页间停留，
     * 翻完再停留到倒计时结束。
     * <p>{@code blackItemIds} 是页面用于去重的已展示商品，不带也能取到列表，故传空数组。
     */
    private static void browseFeeds() {
        for (int page = FIRST_PAGE; page <= LAST_PAGE; page++) {
            JSONObject jo = parse(rpc("com.alipay.ugshopping.biz.service.rpc.plant.PlantFacade.queryPlantFeedsItemList",
                    "[{\"bizType\":\"forestMemberCorp\",\"blackItemIds\":[],\"chInfo\":\"forestWater\","
                            + "\"pageNum\":" + page + ",\"pageSize\":" + PAGE_SIZE + ","
                            + "\"sessionId\":\"forestWater\",\"version\":\"forest_oasis_v2\"}]"));
            JSONArray items = jo == null ? null : jo.optJSONArray("itemDTOList");
            if (items == null || items.length() == 0) {
                break;
            }
            TimeUtil.sleep(PAGE_INTERVAL_MS);
        }
    }

    /** 领奖：{@code awardType} 传任务类型，响应里的 {@code awardResult} 即本次奖励数 */
    private static boolean receiveAward() {
        JSONObject jo = parse(rpc("com.alipay.ugshopping.biz.service.rpc.plant.PlantFacade.plantAward",
                "[{\"awardType\":\"" + TASK_CODE + "\",\"source\":\"forestWater\"}]"));
        if (jo != null && (jo.optBoolean("success") || "SUCCESS".equals(jo.optString("resultCode")))) {
            // 回包只确认了 awardResult（水滴数）；能量与积分回包没确认，不写进结果也不进收益
            ForestLog.result("绿植浏览🛒完成#水滴[" + jo.optString("awardResult", "?")
                    + "]（能量与积分以服务端到账为准）");
            try {
                Log.addReward("水滴", Long.parseLong(jo.optString("awardResult", "").trim()));
            } catch (Throwable ignored) {
                // awardResult 不是纯数字时不猜
            }
            return true;
        }
        if (jo != null) {
            ForestLog.diagnose("绿植浏览 · 领奖", "plantAward", jo,
                    "下次重试", ForestLog.expectedBusiness(jo), "阶段=领奖");
        } else {
            ForestLog.diagnose("绿植浏览 · 领奖", "plantAward", "EMPTY_RESPONSE",
                    "领奖无回包或解析失败", "", "下次重试", false, "阶段=领奖",
                    "领奖成功", "无可用回包");
        }
        return false;
    }

    private static String rpc(String operationType, String requestData) {
        return ApplicationHook.requestString(operationType, requestData);
    }

    /** 这族接口回 {@code resultCode:SUCCESS} 且不带 desc，故按 resultCode 判定；解析失败返回 null */
    private static JSONObject parse(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            // 原始返回只进调试样本（框架脱敏截断），异常日志只留堆栈
            ForestLog.sample("绿植浏览响应解析失败", raw);
            Log.err(TAG, "响应解析失败", t);
            return null;
        }
    }
}
