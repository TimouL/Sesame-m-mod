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
        try {
            JSONObject indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
            if (!GoldenBeansSupport.ok(indexJo)) {
                Log.goldenBeans("金猫矿工⚠️首页查询失败[" + GoldenBeansSupport.describe(indexJo) + "]");
                Log.reportTask("金猫矿工查询", false);
                return null;
            }
            if (!indexJo.has("enabled")) {
                Log.goldenBeans("金猫矿工⚠️响应缺少enabled");
                Log.reportTask("金猫矿工查询", false);
                return null;
            }
            if (!indexJo.optBoolean("enabled", false)) {
                Log.goldenBeans("金猫矿工⏸️服务端未启用");
                Log.reportTask("金猫矿工", Log.Bucket.SKIPPED);
                return null;
            }
            JSONObject minerInfo = indexJo.optJSONObject("minerInfo");
            if (minerInfo == null) {
                Log.goldenBeans("金猫矿工⚠️响应缺少矿工信息");
                Log.reportTask("金猫矿工查询", false);
                return null;
            }
            // 0.1921 P0-14：末次 grab 响应（无 grab 时为 minerInfo）的 chanceExtraTasks。
            // 缺失按空数组归一化——null 只保留给“未到 sb 调用点”。
            JSONArray infoExtra = minerInfo.optJSONArray("chanceExtraTasks");
            JSONArray lastExtra = infoExtra != null ? infoExtra : new JSONArray();
            JSONObject taskProgress = minerInfo.optJSONObject("taskProgress");
            if (taskProgress == null || !taskProgress.has("canGrab") || !taskProgress.has("remainingTimes")) {
                Log.goldenBeans("金猫矿工⚠️响应缺少可抓取状态");
                Log.reportTask("金猫矿工查询", false);
                return lastExtra;
            }
            if (!taskProgress.optBoolean("canGrab", false)) {
                Log.i("金猫矿工⏸️今日无可抓取次数");
                Log.reportTask("金猫矿工", Log.Bucket.SKIPPED);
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
                Log.goldenBeans("金猫矿工⚠️首页缺少items");
                Log.reportTask("金猫矿工查询", false);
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
            int grabbedTimes = 0;
            Log.Bucket stopBucket = null;
            while (canGrab && remainingTimes > 0) {
                String itemId = candidateIndex < beanItemIds.size() ? beanItemIds.get(candidateIndex) : "";
                String expectedResult = itemId.isEmpty() ? "EMPTY" : "BEAN";
                GoldenBeansSupport.pause(interval);
                JSONObject grabResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.grabBean(expectedResult, itemId));
                if (!GoldenBeansSupport.ok(grabResponse)) {
                    Log.goldenBeans("金猫矿工⚠️抓取失败[" + GoldenBeansSupport.describe(grabResponse) + "]");
                    stopBucket = Log.Bucket.FAILED;
                    break;
                }
                goldenbeansRpcCall.pullBySource(goldenbeansRpcCall.MINER_PAGE_SOURCE, "JAR_INFO");
                if (grabResponse.optBoolean("needAd", false)) {
                    Log.i("金猫矿工⚠️需观看广告#待人工处理");
                    stopBucket = Log.Bucket.PENDING;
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
                    Log.goldenBeans("金猫矿工⚠️响应缺少可抓取状态");
                    stopBucket = Log.Bucket.FAILED;
                    break;
                }
                int updatedRemaining = updated.optInt("remainingTimes", remainingTimes);
                if (updatedRemaining >= remainingTimes) {
                    Log.goldenBeans("金猫矿工⚠️次数未推进[" + remainingTimes + "→" + updatedRemaining + "]");
                    stopBucket = Log.Bucket.FAILED;
                    break;
                }
                remainingTimes = updatedRemaining;
                canGrab = updated.optBoolean("canGrab", false);
                grabbedTimes++;
                Log.goldenBeans("金猫矿工⛏️抓取[第" + grabbedTimes + "次]"
                        + GoldenBeansSupport.awardText(grabResponse));
                // 次数已推进的抓取才算到账，未推进/需广告的那次不计豆
                Log.addReward("金豆", GoldenBeansSupport.awardCount(grabResponse));
            }
            // 抓取整体定论：抓过算成功，半截停下的原因另记一条；一次没抓成按停因定性
            if (grabbedTimes > 0) {
                Log.reportTask("金猫矿工", true);
                if (stopBucket != null) {
                    Log.reportTask("金猫矿工剩余次数", stopBucket);
                }
            } else if (stopBucket != null) {
                Log.reportTask("金猫矿工", stopBucket);
            } else {
                Log.reportTask("金猫矿工", Log.Bucket.SKIPPED);
            }
            Log.goldenBeans("金猫矿工⛏️完成#共抓取[" + grabbedTimes + "]次");
            return lastExtra;
        } catch (Throwable th) {
            Log.i(GoldenBeansSupport.TAG, "runMiner err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
            return null;
        }
    }
}
