package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONObject;

import java.util.Map;

import io.github.aw1y2z.sesame.entity.KVNode;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Statistics;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 蚂蚁森林 | 好友浇水。
 * <p>按配置的好友与次数浇水，只补「配置次数 - 当日已浇」的差额，避免部分失败后被重复浇满；
 * 收取好友能量后的回赠水也走 {@link #returnFriendWater}，与主动浇水共用同一套次数记账。
 */
final class AntForestWater {

    private static final String TAG = AntForestWater.class.getSimpleName();

    private final AntForestV2 host;

    AntForestWater(AntForestV2 host) {
        this.host = host;
    }

    /** 是否浇得动水：动作非"不浇水"且选了好友 */
    boolean canWaterFriend() {
        int type = host.waterFriendType.getValue();
        if (type < 0 || type >= AntForestV2.WaterFriendType.waterEnergy.length
                || AntForestV2.WaterFriendType.waterEnergy[type] == 0) {
            return false;
        }
        Map<String, Integer> friendMap = host.waterFriendList.getValue();
        return friendMap != null && !friendMap.isEmpty();
    }

    /**
     * 按配置给好友浇水。逐好友明细只进运行，整项合并一个内部任务：
     * 真浇上算成功（服务端回 SUCCESS 才算），今日已浇满/服务端说达上限算跳过，
     * 查询失败和浇水被拒算失败。
     * 本方法有三个调用方（先浇好友、主流程浇水、活力值浇水任务的行为），
     * 上报落到调用方当前的作用域里，三个入口各记各的。
     */
    void waterFriendEnergy() {
        String taskUid = UserIdMap.getCurrentUid();
        int waterEnergy = AntForestV2.WaterFriendType.waterEnergy[host.waterFriendType.getValue()];
        if (waterEnergy == 0) {
            ForestLog.task("好友浇水", "好友浇水🚿", Log.Bucket.SKIPPED,
                    "浇水动作设为不浇水");
            return;
        }
        Map<String, Integer> friendMap = host.waterFriendList.getValue();
        int eligible = 0;
        int doneFriends = 0;
        int failedFriends = 0;
        int skippedFriends = 0;
        int totalGrams = 0;
        for (Map.Entry<String, Integer> friendEntry : friendMap.entrySet()) {
            String uid = friendEntry.getKey();
            if (host.selfId.equals(uid)) {
                continue;
            }
            Integer waterCount = friendEntry.getValue();
            if (waterCount == null || waterCount <= 0) {
                continue;
            }
            if (waterCount > 3) {
                waterCount = 3;
            }
            eligible++;
            // 只补浇「配置次数 - 当日已浇」的差额，避免部分失败后被重复浇满而超出配置
            int remainCount = waterCount - Status.getWaterFriendToday(uid);
            if (remainCount <= 0) {
                // 今日已按配置浇满：跳过不算成功，先浇好友那段的成功不会被这里覆盖
                // （两个入口是两个作用域）
                skippedFriends++;
                ForestLog.runtime("好友浇水🚿[" + UserIdMap.getMaskName(uid) + "]今日已按配置浇满");
                continue;
            }
            try {
                JSONObject jo = new JSONObject(AntForestRpcCall.queryFriendHomePage(uid));
                TimeUtil.sleep(100);
                if (!ForestLog.resultCodeOk(jo)) {
                    failedFriends++;
                    ForestLog.diagnose("好友浇水 · 查询好友主页", "queryFriendHomePage", jo,
                            "继续下一位好友", ForestLog.expectedBusiness(jo),
                            "好友=" + UserIdMap.getMaskName(uid));
                    continue;
                }
                String bizNo = jo.getString("bizNo");
                WaterResult result = waterFriend(uid, bizNo, remainCount, waterEnergy);
                if (result.wateredTimes > 0) {
                    Status.waterFriendToday(uid, result.wateredTimes, taskUid);
                }
                totalGrams += result.actualTimes * waterEnergy;
                if (result.bucket() == Log.Bucket.SUCCESS) {
                    doneFriends++;
                } else if (result.bucket() == Log.Bucket.FAILED) {
                    failedFriends++;
                } else {
                    skippedFriends++;
                }
                if (!result.isContinue) {
                    break;
                }
            } catch (Throwable t) {
                Log.err(TAG, "waterFriendEnergy err:", t);
                failedFriends++;
            }
        }
        if (eligible == 0) {
            ForestLog.task("好友浇水", "好友浇水🚿", Log.Bucket.SKIPPED,
                    "浇水好友列表里没有可浇的好友");
        } else {
            ForestLog.task("好友浇水", "好友浇水🚿",
                    doneFriends > 0 ? Log.Bucket.SUCCESS
                            : failedFriends > 0 ? Log.Bucket.FAILED : Log.Bucket.SKIPPED,
                    "浇成" + doneFriends + "位好友共" + totalGrams + "g"
                            + (failedFriends > 0 ? "，失败" + failedFriends + "位" : "")
                            + (skippedFriends > 0 ? "，跳过" + skippedFriends + "位" : ""));
        }
    }

    /**
     * 一次浇水动作的定论。{@code wateredTimes} 是记账口径（达上限时写 3，防止今天再试），
     * {@code actualTimes} 才是服务端真回 SUCCESS 的次数——计数和花费只认后者，
     * 不然「达上限」会被记成浇了 3 次、还凭空多出一笔能量花费。
     */
    private static final class WaterResult {
        int wateredTimes;
        int actualTimes;
        boolean isContinue = true;
        boolean limited;

        Log.Bucket bucket() {
            if (actualTimes > 0) {
                return Log.Bucket.SUCCESS;
            }
            return limited ? Log.Bucket.SKIPPED : Log.Bucket.FAILED;
        }
    }

    KVNode<Integer, Boolean> returnFriendWater(String userId, String bizNo, int count, int waterEnergy) {
        WaterResult result = waterFriend(userId, bizNo, count, waterEnergy);
        return new KVNode<>(result.wateredTimes, result.isContinue);
    }

    private WaterResult waterFriend(String userId, String bizNo, int count, int waterEnergy) {
        WaterResult result = new WaterResult();
        if (bizNo == null || bizNo.isEmpty()) {
            return result;
        }
        try {
            String s;
            JSONObject jo;
            int energyId = getEnergyId(waterEnergy);
            label:
            for (int waterCount = 1; waterCount <= count; waterCount++) {
                s = AntForestRpcCall.transferEnergy(userId, bizNo, energyId, host.waterFriendEnergySendChat.getValue() ? "Y" : "N");
                TimeUtil.sleep(1500);
                jo = new JSONObject(s);

                String resultCode = jo.getString("resultCode");
                switch (resultCode) {
                    case "SUCCESS":
                        //记录浇水次数
                        Status.wateringFriendToday(userId);
                        Statistics.addData(Statistics.DataType.WATERINGCOUNT, 1);
                        int currentEnergy = jo.getJSONObject("userBaseInfo").getInt("currentEnergy");
                        ForestLog.runtime("好友浇水🚿给[" + UserIdMap.getMaskName(userId) + "]浇" + waterEnergy + "g#剩余能量[" + currentEnergy + "g]");
                        Toast.show("好友浇水🚿给[" + UserIdMap.getShowName(userId) + "]浇" + waterEnergy + "g");
                        result.wateredTimes++;
                        result.actualTimes++;
                        Statistics.addData(Statistics.DataType.WATERED, waterEnergy);
                        // 花费只在服务端回 SUCCESS 时记；主动浇水和收能量后的返水都走这里，
                        // 任务成败由调用方报（返水不单独算任务，它是收取的附带动作）
                        Log.addSpending("能量g", waterEnergy);
                        break;
                    case "WATERING_TIMES_LIMIT":
                        ForestLog.runtime("好友浇水🚿今日给[" + UserIdMap.getMaskName(userId) + "]浇水已达上限");
                        result.wateredTimes = 3;
                        result.limited = true;
                        break label;
                    case "WATERING_USER_LIMIT":
                        ForestLog.runtime("好友浇水🚿给[" + UserIdMap.getMaskName(userId) + "]浇水，" + jo.getString("resultDesc"));
                        result.wateredTimes = 3;
                        result.limited = true;
                        break label;
                    default:
                        // 未知失败不再重发：响应丢失但已生效时，用同一 bizNo 重发会重复扣能量；
                        // 原始返回只进长诊断
                        ForestLog.diagnose("好友浇水 · 浇水", "transferEnergy", jo,
                                "停止给该好友浇水", ForestLog.expectedBusiness(jo),
                                "好友=" + UserIdMap.getMaskName(userId));
                        break label;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "returnFriendWater err:", t);
        }
        return result;
    }

    /** 浇水能量档位对应的能量类型 ID */
    static int getEnergyId(int waterEnergy) {
        if (waterEnergy <= 0) {
            return 0;
        }
        if (waterEnergy >= 66) {
            return 42;
        }
        if (waterEnergy >= 33) {
            return 41;
        }
        if (waterEnergy >= 18) {
            return 40;
        }
        return 39;
    }

    /** 强制检查重复：当日对配置好友都已浇满时，重置浇水次数以便下一轮重新浇 */
    void doubleWaterFriendEnergy() {
        String taskUid = UserIdMap.getCurrentUid();
        int waterEnergy = AntForestV2.WaterFriendType.waterEnergy[host.waterFriendType.getValue()];
        if (waterEnergy == 0) {
            return;
        }
        boolean reSet = true;
        Map<String, Integer> friendMap = host.waterFriendList.getValue();
        for (Map.Entry<String, Integer> friendEntry : friendMap.entrySet()) {
            String uid = friendEntry.getKey();
            if (host.selfId.equals(uid)) {
                continue;
            }
            Integer waterCount = friendEntry.getValue();
            if (waterCount == null || waterCount <= 0) {
                continue;
            }
            if (Status.canWaterFriendToday(uid, 3)) {
                reSet = false;
            }
        }
        if (reSet) {
            for (Map.Entry<String, Integer> friendEntry : friendMap.entrySet()) {
                String uid = friendEntry.getKey();
                if (host.selfId.equals(uid)) {
                    continue;
                }
                Integer waterCount = friendEntry.getValue();
                if (waterCount == null || waterCount <= 0) {
                    continue;
                }
                //重置浇水次数
                Status.resetWaterFriendToday(uid, taskUid);
            }
            Status.flagToday("Forest::doubleWaterFriendEnergy");
            // 只在真重置了才报；没浇满时这里什么都没做，定论由紧接着的浇水给
            ForestLog.task("浇水::强制检查重复", "好友浇水🚿强制检查重复",
                    Log.Bucket.SUCCESS, "今日给好友浇水状态已重置");
        }
    }
}
