package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.aw1y2z.sesame.model.task.antGame.GameTask;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 金豆乐园奖励处理（0.1920 P0-13：按 XR rb/wb/xb [94][95][98] 重写）。
 * <p>
 * rb：queryGameList 取 gameCenterDrawRights → quotaPerTime 的 floor 除法算
 * canDraw / remainingBoxes → remainingBoxes&gt;0 时 wb 玩游戏赚箱 → 批量抽
 * （batchDrawCount=canDraw，下一轮次数取 resp.drawRightsTimes）→
 * remainingBoxes&lt;=0 且 hour&gt;=4 时落当日标记。
 * wb/xb：预算在游戏间串联，[96] min、[97] some 提前返回，任一 xb&lt;=0 全盘
 * false 不调尾调，尾调 B.handleTask('2021004130619550', 剩余预算, 'goldenbean')。
 * 厂商上报走 mod 已有 GameTask.reportSync 映射（0.1853/0.1899），4007 挡住时
 * 如实返回失败、不伪造成功。
 */
public final class GoldenBeansGameCenter {

    /** XR rb 的抽奖循环没有护栏；mod 只留一道防死循环上限（服务端一直回 drawRightsTimes&gt;0 时停） */
    private static final int MAX_DRAW_ROUNDS = 64;

    /** wb [95] 尾调 B.handleTask 的 appId：农场泡泡龙（MiniGameTaskTable 有收录） */
    private static final String WB_TAIL_APP_ID = "2021004130619550";

    private GoldenBeansGameCenter() {
    }

    /**
     * 0.1920 P0-13：XR rb [94]。
     *
     * @return true 当且仅当 XR 的落旗条件成立（remainingBoxes&lt;=0 且 hour&gt;=4）
     *         且本轮无错——调用方（pa 尾部）据此落当日标记（run 内也落一次，幂等）；
     *         取列表失败 / 无 rights / quotaPerTime 缺失 / 抽奖失败 / 仍有剩余
     *         宝箱时返回 false（XR 同形：这些情况都不落旗，下轮重跑）。
     */
    public static boolean run(int interval) {
        int openedRounds = 0;
        StringBuilder awardSummary = new StringBuilder();
        try {
            JSONObject snapshot = GoldenBeansSupport.parse(goldenbeansRpcCall.fetchGameList());
            if (!GoldenBeansSupport.ok(snapshot)) {
                GoldenBeansLog.fail("金豆乐园开宝箱", "金豆乐园开宝箱",
                        "金豆乐园开宝箱 · 列表查询", "gameCenter.queryGameList",
                        snapshot, "本轮不抽，下轮再试", "");
                return false;
            }
            JSONObject rights = snapshot.optJSONObject("gameCenterDrawRights");
            if (rights == null) {
                GoldenBeansLog.failRaw("金豆乐园开宝箱", "金豆乐园开宝箱",
                        "金豆乐园开宝箱 · 列表查询", "gameCenter.queryGameList",
                        "MISSING_DRAW_RIGHTS", "列表缺少抽奖权益信息，本轮不抽",
                        snapshot, "本轮不抽，下轮再试", "");
                return false;
            }
            int quotaPerTime = Math.max(rights.optInt("quotaPerTime", 0), 0);
            int quotaCanUse = Math.max(rights.optInt("quotaCanUse", 0), 0);
            int usedQuota = Math.max(rights.optInt("usedQuota", 0), 0);
            int quotaLimit = Math.max(rights.optInt("quotaLimit", 0), 0);
            // 额度快照是过程判断，只进运行
            GoldenBeansLog.runtime("金豆乐园额度：每抽" + quotaPerTime + "，可用" + quotaCanUse
                    + "，已用" + usedQuota + "，上限" + quotaLimit + "（过程）");
            if (quotaPerTime <= 0) {
                // XR：quotaPerTime 缺失时 floor 除法得 NaN，全部比较为假、本轮静默不抽不玩不落旗；
                // Java 整除 0 会抛异常，改记行返回（等价的不做）。
                GoldenBeansLog.failRaw("金豆乐园开宝箱", "金豆乐园开宝箱",
                        "金豆乐园开宝箱 · 列表查询", "gameCenter.queryGameList",
                        "MISSING_QUOTA_PER_TIME", "每抽额度缺失或为0，本轮不抽不玩",
                        snapshot, "本轮不抽不玩，下轮再试", "quotaPerTime=" + quotaPerTime);
                return false;
            }
            int canDraw = quotaCanUse / quotaPerTime;
            int remainingBoxes = quotaLimit / quotaPerTime - usedQuota / quotaPerTime - canDraw;
            GoldenBeansLog.runtime("金豆乐园可开" + canDraw + "个宝箱，剩游戏" + remainingBoxes
                    + "个宝箱（过程）");
            if (remainingBoxes > 0) {
                if (playGamesForBoxes(snapshot, remainingBoxes, interval)) {
                    canDraw += remainingBoxes;
                }
            }
            int draws = 0;
            while (canDraw > 0) {
                if (draws >= MAX_DRAW_ROUNDS) {
                    String detail = (openedRounds > 0
                            ? "部分完成：已开" + openedRounds + "轮后" : "")
                            + "达到抽奖轮次上限" + MAX_DRAW_ROUNDS + "，剩" + canDraw + "次未抽";
                    GoldenBeansLog.task("金豆乐园开宝箱", Log.Bucket.PENDING, detail);
                    GoldenBeansLog.diagnose("金豆乐园开宝箱 · 抽奖", "gameCenter.drawLottery",
                            "DRAW_ROUND_LIMIT", detail, "",
                            "本轮停抽防死循环，下轮再试", false,
                            "已开轮次=" + openedRounds + "；剩余次数=" + canDraw, "", "");
                    return false;
                }
                draws++;
                GoldenBeansSupport.pause(interval);
                JSONObject drawResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.drawLottery(canDraw));
                if (!GoldenBeansSupport.ok(drawResponse)) {
                    // XR：!f 时直接 return（不落旗）；开过又失败记部分完成，不拆剩余宝箱辅助键
                    String reason = GoldenBeansSupport.describe(drawResponse);
                    String detail = (openedRounds > 0
                            ? "部分完成：已开" + openedRounds + "轮后抽奖失败："
                            : "抽奖失败：") + reason;
                    boolean expected = GoldenBeansLog.expected(drawResponse);
                    if (expected) {
                        Log.reportTask("金豆乐园开宝箱", Log.Bucket.FAILED);
                    } else {
                        GoldenBeansLog.task("金豆乐园开宝箱", Log.Bucket.FAILED, detail);
                    }
                    GoldenBeansLog.diagnose("金豆乐园开宝箱 · 抽奖", "gameCenter.drawLottery",
                            drawResponse, "本轮停抽，下轮再试", expected,
                            "已开轮次=" + openedRounds);
                    return false;
                }
                openedRounds++;
                canDraw = Math.max(drawResponse.optInt("drawRightsTimes", 0), 0);
                String awards = aggregateAwards(drawResponse.optJSONArray("gameCenterDrawAwardList"));
                if (!awards.isEmpty()) {
                    if (awardSummary.length() > 0) {
                        awardSummary.append("；");
                    }
                    awardSummary.append(awards);
                }
                GoldenBeansLog.runtime("金豆乐园开宝箱第" + openedRounds + "轮"
                        + (awards.isEmpty() ? "" : "：" + awards) + "（过程）");
            }
            // 一箱没开是今日额度已用完（游戏那边成败已逐个记），算跳过；多轮合并一行定论
            GoldenBeansLog.task("金豆乐园开宝箱",
                    openedRounds > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED,
                    openedRounds > 0
                            ? "共开" + openedRounds + "轮"
                                    + (awardSummary.length() > 0 ? "，获得" + awardSummary : "")
                            : "今日额度已用完");
            if (remainingBoxes <= 0 && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= 4) {
                Status.flagToday("drawGameCenterAward_GOLDENBEAN");
                return true;
            }
            return false;
        } catch (Throwable th) {
            GoldenBeansLog.task("金豆乐园开宝箱", openedRounds > 0 ? Log.Bucket.PARTIAL : Log.Bucket.FAILED,
                    (openedRounds > 0 ? "部分完成：已开" + openedRounds + "轮后异常（" : "开宝箱异常（")
                            + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, "金豆乐园 err:", th);
            return false;
        }
    }

    /**
     * 0.1920 P0-13：wb [95]——按 gameThemeList/gameInfoList 顺序逐游戏调 xb，
     * 预算在各游戏间串联；任一 xb 返回 &lt;=0 立即返回 false（不调尾调）；
     * 否则尾调 B.handleTask('2021004130619550', 剩余预算, 'goldenbean')，
     * mod 用 GameTask.matchAppId(农场泡泡龙).reportSync(..., 剩余预算, "goldenbean") 承接。
     * XR 的 `B.handleGame 不是函数 → false` 在 mod 无等价物（GameTask 表编译进包，
     * 无动态加载失败形态），见 spec-0.1920 §4。
     */
    private static boolean playGamesForBoxes(JSONObject snapshot, int budget, int interval) {
        JSONArray themes = snapshot.optJSONArray("gameThemeList");
        if (themes == null) {
            themes = new JSONArray();
        }
        for (int i = 0; i < themes.length(); i++) {
            JSONObject theme = themes.optJSONObject(i);
            if (theme == null) {
                continue;
            }
            JSONArray games = theme.optJSONArray("gameInfoList");
            if (games == null) {
                continue;
            }
            for (int j = 0; j < games.length(); j++) {
                JSONObject game = games.optJSONObject(j);
                if (game == null) {
                    continue;
                }
                budget = playSingleGame(game, budget, interval);
                if (budget <= 0) {
                    GoldenBeansLog.runtime("金豆乐园游戏预算已用尽，不再玩游戏（过程）");
                    return false;
                }
            }
        }
        GameTask tailTask = GameTask.matchAppId(WB_TAIL_APP_ID);
        if (tailTask == null) {
            GoldenBeansLog.task("金豆乐园游戏::农场泡泡龙", "金豆乐园游戏[农场泡泡龙]",
                    Log.Bucket.SKIPPED, "尾调游戏未收录，不加预算");
            return false;
        }
        GoldenBeansLog.runtime("金豆乐园尾调[农场泡泡龙]，剩余预算" + budget + "（过程）");
        GoldenBeansSupport.pause(interval);
        int successes = tailTask.reportSync("金豆乐园:农场泡泡龙", budget, goldenbeansRpcCall.GAME_CHANNEL);
        if (successes > 0) {
            GoldenBeansLog.task("金豆乐园游戏::农场泡泡龙", "金豆乐园游戏[农场泡泡龙]",
                    Log.Bucket.SUCCESS, "上报成功" + successes + "次");
        } else {
            GoldenBeansLog.failRaw("金豆乐园游戏::农场泡泡龙", "金豆乐园游戏[农场泡泡龙]",
                    "金豆乐园游戏[农场泡泡龙] · 厂商上报", "GameTask.reportSync",
                    "VENDOR_REPORT_FAILED", "上报未成功，预算不加", null,
                    "本轮不加预算，下轮再试", "预算=" + budget);
        }
        return successes > 0;
    }

    /**
     * 0.1920 P0-13：xb [98] + [96] + [97]。
     * deliveryBenefitList 为空返回预算；[97] 任一 [96]&lt;=0 返回预算（不玩）；
     * 否则 a = Math.max(...map([96]))（无 0 下限，见 spec-0.1920 §1.1），调
     * B.handleGame(gameUrl, awardDesc, 'goldenbean', a, true)，mod 用同游戏
     * appId 的 GameTask.reportSync(..., a, "goldenbean") 承接；成功返回 预算-a，
     * 失败返回预算。
     * [96] d(e) = min(预算, (rightTimesLimit||0)-(rightTimes||0))，字段无 s；
     * 全部 deliveryBenefitList 项都参与映射（mod 旧代码只取 IEP_REQUEST 且
     * rightTimesLimit&gt;0 的项）。
     */
    private static int playSingleGame(JSONObject game, int budget, int interval) {
        JSONArray benefits = game.optJSONArray("deliveryBenefitList");
        if (benefits == null) {
            benefits = new JSONArray();
        }
        if (benefits.length() == 0) {
            return budget;
        }
        // [96]/[97]：先算每项剩余，任一 <=0 即整游戏跳过（不调 handleGame）
        int maxRemaining = 0;
        boolean anyBenefit = false;
        for (int i = 0; i < benefits.length(); i++) {
            JSONObject benefit = benefits.optJSONObject(i);
            if (benefit == null) {
                continue;
            }
            anyBenefit = true;
            int remaining = Math.min(budget,
                    benefit.optInt("rightTimesLimit", 0) - benefit.optInt("rightTimes", 0));
            if (remaining <= 0) {
                // 这个游戏今日权益次数已满
                String appId0 = game.optString("appId", "").trim();
                Log.reportTask("金豆乐园游戏::" + (appId0.isEmpty() ? game.optString("awardDesc", "未知游戏") : appId0),
                        Log.Bucket.SKIPPED);
                return budget;
            }
            if (remaining > maxRemaining) {
                maxRemaining = remaining;
            }
        }
        if (!anyBenefit) {
            return budget;
        }
        int plays = maxRemaining;
        String appId = game.optString("appId", "").trim();
        GameTask gameTask = appId.isEmpty() ? null : GameTask.matchAppId(appId);
        String title = gameTask != null ? gameTask.getTitle() : game.optString("awardDesc", appId);
        if (gameTask == null) {
            GoldenBeansLog.task("金豆乐园游戏::" + (appId.isEmpty() ? title : appId),
                    "金豆乐园游戏[" + title + "]", Log.Bucket.SKIPPED,
                    "游戏未收录，不玩，预算" + budget);
            return budget;
        }
        GoldenBeansLog.runtime("金豆乐园游玩[" + title + "]，预算" + budget
                + "，可玩" + plays + "次（过程）");
        GoldenBeansSupport.pause(interval);
        int successes = gameTask.reportSync("金豆乐园:" + title, plays, goldenbeansRpcCall.GAME_CHANNEL);
        // 按游戏分键：每个游戏是一个内部任务，玩成三个数三个，失败不被后面的成功盖掉
        if (successes > 0) {
            GoldenBeansLog.task("金豆乐园游戏::" + appId, "金豆乐园游戏[" + title + "]",
                    Log.Bucket.SUCCESS,
                    "上报成功" + successes + "次，预算" + budget + "→" + (budget - plays));
            return budget - plays;
        }
        GoldenBeansLog.failRaw("金豆乐园游戏::" + appId, "金豆乐园游戏[" + title + "]",
                "金豆乐园游戏[" + title + "] · 厂商上报", "GameTask.reportSync",
                "VENDOR_REPORT_FAILED", "上报未成功，预算不变" + budget, null,
                "本轮不扣预算，下轮再试", "预算=" + budget + "；可玩次数=" + plays);
        return budget;
    }

    /**
     * 0.1920 P0-13：[92] 按 awardType 聚合 awardCount（GOLDEN_BEAN 记为“金豆”），
     * [93] 每项拼成“名+数”，、`连接（与 XR 的 `开宝箱[...]` 行同形）。
     */
    private static String aggregateAwards(JSONArray awardList) {
        Map<String, Integer> totals = new LinkedHashMap<>();
        if (awardList != null) {
            for (int i = 0; i < awardList.length(); i++) {
                JSONObject item = awardList.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                int count = item.optInt("awardCount", 0);
                String key = "GOLDEN_BEAN".equals(item.optString("awardType", ""))
                        ? "金豆" : item.optString("awardType", "");
                Integer prev = totals.get(key);
                totals.put(key, prev == null ? count : prev + count);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : totals.entrySet()) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append(e.getKey()).append(e.getValue());
            // 开箱回包确认的奖励，按 awardType 分币种（GOLDEN_BEAN 已归一为金豆）
            if (!e.getKey().isEmpty()) {
                Log.addReward(e.getKey(), e.getValue());
            }
        }
        return sb.toString();
    }
}
