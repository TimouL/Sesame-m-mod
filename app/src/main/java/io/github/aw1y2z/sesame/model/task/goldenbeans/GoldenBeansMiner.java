package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 金猫矿工：按服务端下发的可抓取次数逐次抓取金豆。
 * <p>
 * 每轮抓取后都以响应里的 taskProgress 为准推进剩余次数；一旦服务端未推进次数、
 * 或要求观看广告，就立刻停止，避免无效重复请求。
 * <p>
 * 0.1921 P0-14：返回末次 grab 响应（无 grab 时为 minerInfo）的
 * chanceExtraTasks，供农场侧 sb（金猫矿工任务）用；返回 null 表示
 * pb 未到 sb 调用点（index 失败/未启用/缺 minerInfo），调用方不调 sb
 * （XR pb [86]：`!enabled` 时直接 return、不调 sb 同形）。
 * 其余提前 return 的路径（!canGrab、缺 items、抓取失败、needAd、
 * 次数未推进）仍返回当前 lastExtra——XR 的循环 break 后仍调 sb，
 * 只是 mod 在这些路径上提前停抓（P1-11 既有行为，本版不动）。
 */
public final class GoldenBeansMiner {

    private GoldenBeansMiner() {
    }

    public static JSONArray run(int interval) {
        int grabbedTimes = 0;
        int grabbedBeans = 0;
        try {
            JSONObject indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
            if (!GoldenBeansSupport.ok(indexJo)) {
                GoldenBeansLog.fail("金猫矿工", "金猫矿工", "金猫矿工 · 首页查询",
                        "goldenbean.minerHome", indexJo, "本轮不抓，下轮再试", "");
                return null;
            }
            if (!indexJo.has("enabled")) {
                GoldenBeansLog.failRaw("金猫矿工", "金猫矿工", "金猫矿工 · 首页查询",
                        "goldenbean.minerHome", "MISSING_ENABLED",
                        "响应缺少是否启用信息", indexJo, "本轮不抓，下轮再试", "");
                return null;
            }
            if (!indexJo.optBoolean("enabled", false)) {
                GoldenBeansLog.task("金猫矿工", Log.Bucket.SKIPPED, "服务端未启用");
                return null;
            }
            JSONObject minerInfo = indexJo.optJSONObject("minerInfo");
            if (minerInfo == null) {
                GoldenBeansLog.failRaw("金猫矿工", "金猫矿工", "金猫矿工 · 首页查询",
                        "goldenbean.minerHome", "MISSING_MINER_INFO",
                        "响应缺少矿工信息", indexJo, "本轮不抓，下轮再试", "");
                return null;
            }
            // 0.1921 P0-14：末次 grab 响应（无 grab 时为 minerInfo）的 chanceExtraTasks。
            // 缺失按空数组归一化——null 只保留给“未到 sb 调用点”。
            JSONArray infoExtra = minerInfo.optJSONArray("chanceExtraTasks");
            JSONArray lastExtra = infoExtra != null ? infoExtra : new JSONArray();
            JSONObject taskProgress = minerInfo.optJSONObject("taskProgress");
            if (taskProgress == null || !taskProgress.has("canGrab") || !taskProgress.has("remainingTimes")) {
                GoldenBeansLog.failRaw("金猫矿工", "金猫矿工", "金猫矿工 · 首页查询",
                        "goldenbean.minerHome", "MISSING_TASK_PROGRESS",
                        "响应缺少可抓取状态", indexJo, "本轮不抓，下轮再试", "");
                return lastExtra;
            }
            if (!taskProgress.optBoolean("canGrab", false)) {
                GoldenBeansLog.task("金猫矿工", Log.Bucket.SKIPPED, "今日无可抓取次数");
                return lastExtra;
            }

            // 已经抓取过的格子不再重复抓取
            Set<String> grabbedItemIds = new HashSet<>();
            JSONObject progress = minerInfo.optJSONObject("progress");
            JSONArray alreadyGrabbed = progress != null ? progress.optJSONArray("grabbedItemIds") : null;
            if (alreadyGrabbed != null) {
                for (int i = 0; i < alreadyGrabbed.length(); i++) {
                    String itemId = alreadyGrabbed.optString(i, "").trim();
                    if (!itemId.isEmpty()) {
                        grabbedItemIds.add(itemId);
                    }
                }
            }

            JSONObject currentLevel = minerInfo.optJSONObject("currentLevel");
            JSONArray items = currentLevel != null ? currentLevel.optJSONArray("items") : null;
            if (items == null) {
                GoldenBeansLog.failRaw("金猫矿工", "金猫矿工", "金猫矿工 · 首页查询",
                        "goldenbean.minerHome", "MISSING_ITEMS",
                        "首页缺少可抓取格子", indexJo, "本轮不抓，下轮再试", "");
                return lastExtra;
            }
            List<String> beanItemIds = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String itemId = item.optString("itemId", "").trim();
                if ("BEAN".equals(item.optString("type", "")) && !itemId.isEmpty()
                        && !grabbedItemIds.contains(itemId)) {
                    beanItemIds.add(itemId);
                }
            }

            int candidateIndex = 0;
            int remainingTimes = taskProgress.optInt("remainingTimes", 0);
            boolean canGrab = taskProgress.optBoolean("canGrab", false);
            Log.Bucket stopBucket = null;
            String stopReason = "";
            JSONObject stopJo = null;
            String stopCode = "";
            while (canGrab && remainingTimes > 0) {
                String itemId = candidateIndex < beanItemIds.size() ? beanItemIds.get(candidateIndex) : "";
                String expectedResult = itemId.isEmpty() ? "EMPTY" : "BEAN";
                GoldenBeansSupport.pause(interval);
                JSONObject grabResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.grabBean(expectedResult, itemId));
                if (!GoldenBeansSupport.ok(grabResponse)) {
                    stopBucket = Log.Bucket.FAILED;
                    stopReason = GoldenBeansSupport.describe(grabResponse);
                    stopJo = grabResponse;
                    break;
                }
                goldenbeansRpcCall.pullBySource(goldenbeansRpcCall.MINER_PAGE_SOURCE, "JAR_INFO");
                if (grabResponse.optBoolean("needAd", false)) {
                    stopBucket = Log.Bucket.PENDING;
                    stopReason = "需观看广告，待人工处理";
                    break;
                }
                // 0.1921 P0-14：XR pb 里 c = 末次 grab 响应，sb 读它的 chanceExtraTasks。
                JSONArray grabExtra = grabResponse.optJSONArray("chanceExtraTasks");
                lastExtra = grabExtra != null ? grabExtra : new JSONArray();
                if ("BEAN".equals(expectedResult)) {
                    candidateIndex++;
                }
                JSONObject updated = grabResponse.optJSONObject("taskProgress");
                if (updated == null || !updated.has("canGrab") || !updated.has("remainingTimes")) {
                    stopBucket = Log.Bucket.FAILED;
                    stopReason = "抓取响应缺少可抓取状态";
                    stopJo = grabResponse;
                    stopCode = "MISSING_TASK_PROGRESS";
                    break;
                }
                int updatedRemaining = updated.optInt("remainingTimes", remainingTimes);
                if (updatedRemaining >= remainingTimes) {
                    stopBucket = Log.Bucket.FAILED;
                    stopReason = "抓取次数未推进（" + remainingTimes + "→" + updatedRemaining + "）";
                    stopJo = grabResponse;
                    stopCode = "REMAINING_TIMES_NOT_ADVANCED";
                    break;
                }
                remainingTimes = updatedRemaining;
                canGrab = updated.optBoolean("canGrab", false);
                grabbedTimes++;
                int award = GoldenBeansSupport.awardCount(grabResponse);
                grabbedBeans += Math.max(award, 0);
                GoldenBeansLog.runtime("金猫矿工抓取第" + grabbedTimes + "次"
                        + (award > 0 ? "，获得" + award + "豆" : "") + "（过程）");
                // 次数已推进的抓取才算到账，未推进/需广告的那次不计豆
                Log.addReward("金豆", award);
            }
            // 抓取整体定论一个计数：逐次过程只进运行，半截停下记部分完成，不拆剩余次数辅助键
            if (stopBucket == null) {
                GoldenBeansLog.task("金猫矿工",
                        grabbedTimes > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED,
                        grabbedTimes > 0
                                ? "共抓取" + grabbedTimes + "次，获得" + grabbedBeans + "豆"
                                : "今日无可抓取次数");
            } else {
                String detail = (grabbedTimes > 0
                        ? "部分完成：已抓取" + grabbedTimes + "次获得" + grabbedBeans + "豆后停下："
                        : "") + stopReason;
                boolean expected = stopBucket == Log.Bucket.FAILED
                        && GoldenBeansLog.expected(stopJo);
                if (expected) {
                    Log.reportTask("金猫矿工", Log.Bucket.FAILED);
                } else {
                    GoldenBeansLog.task("金猫矿工", stopBucket, detail);
                }
                if (stopBucket == Log.Bucket.FAILED) {
                    if (stopCode.isEmpty()) {
                        GoldenBeansLog.diagnose("金猫矿工 · 抓取", "goldenbean.grabBean",
                                stopJo, "本轮停抓，下轮再试", expected,
                                "已抓取次数=" + grabbedTimes);
                    } else {
                        GoldenBeansLog.diagnose("金猫矿工 · 抓取", "goldenbean.grabBean",
                                stopCode, detail, stopJo == null ? "" : stopJo.toString(),
                                "本轮停抓，下轮再试", false,
                                "已抓取次数=" + grabbedTimes, "", "");
                    }
                }
            }
            return lastExtra;
        } catch (Throwable th) {
            GoldenBeansLog.task("金猫矿工", Log.Bucket.FAILED,
                    (grabbedTimes > 0
                            ? "部分完成：已抓取" + grabbedTimes + "次获得" + grabbedBeans + "豆后异常（"
                            : "抓取异常（")
                            + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, "金猫矿工 err:", th);
            return null;
        }
    }
}
