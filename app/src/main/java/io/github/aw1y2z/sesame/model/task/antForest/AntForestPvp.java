package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Statistics;

/**
 * 1V1 能量挑战：自动开启、查询对局、领取奖励。
 * <p>只依赖 RPC 与统计，不引用配置字段与收取运行态。
 */
public final class AntForestPvp {

    private static final String TAG = AntForestV2.class.getSimpleName();

    private AntForestPvp() {
    }

    /**
     * 查询 1V1 状态，未开启则自动开启。
     *
     * @return true=当前可参与（已开启或本次开启成功）
     */
    public static boolean updateUserConfigEnergyPvp() {
        try {
            String Str = AntForestRpcCall.queryUserTag();
            JSONObject Jo = new JSONObject(Str);
            if (!ForestLog.resultCodeOk(Jo)) {
                ForestLog.fail("1V1::开启", "1V1能量挑战开启", "1V1 · 状态查询", "queryUserTag",
                        Jo, "本轮不参与1V1", ForestLog.expectedBusiness(Jo), "阶段=状态查询");
                return false;
            }
            if (Jo.has("tagMap")) {
                JSONObject tagMap = Jo.getJSONObject("tagMap");
                if (!tagMap.has("energyPvp")) {
                    ForestLog.task("1V1::开启", "1V1能量挑战开启", Log.Bucket.SKIPPED,
                            "查询无状态返回，无法参加；若出现标识立马为大人开启");
                    return false;
                }
                String energyPvp = tagMap.getString("energyPvp");
                if (energyPvp.equals("Y")) {
                    Log.reportTask("1V1::开启", Log.Bucket.SKIPPED);
                    return true;
                }
            }
            //自动开启挑战
            String updateStr = AntForestRpcCall.updateUserConfigEnergyPvp(true);
            JSONObject updateJo = new JSONObject(updateStr);
            if (!ForestLog.resultCodeOk(updateJo)) {
                ForestLog.fail("1V1::开启", "1V1能量挑战开启", "1V1 · 开启",
                        "updateUserConfigEnergyPvp", updateJo, "本轮不参与1V1",
                        ForestLog.expectedBusiness(updateJo), "阶段=开启");
            } else {
                ForestLog.task("1V1::开启", "比赛情况🆚1V1能量挑战开启", Log.Bucket.SUCCESS, "");
                return true;
            }
            return false;
        } catch (Throwable th) {
            Log.err(TAG, "updateUserConfigEnergyPvp err:", th);
            ForestLog.task("1V1::开启", "1V1能量挑战开启", Log.Bucket.FAILED,
                    "异常，详情见异常日志");
        }
        return false;
    }

    /** 一轮 1V1：开启、对局、奖励各算一个内部任务，两处领奖共用同一个键和「本轮已领」标记。 */
    public static void run() {
        if (!updateUserConfigEnergyPvp()) {
            return;
        }
        boolean[] claimed = {false};
        queryPvpHomeInfo(claimed);
        receivePvpRewards(claimed);
    }

    /** 查询 1V1 主页信息，有奖励顺手领取。 */
    private static void queryPvpHomeInfo(boolean[] claimed) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.queryPvpHomeInfo());
            if (!ForestLog.resultCodeOk(jo)) {
                ForestLog.fail("1V1::对局", "1V1对局查询", "1V1 · 对局查询", "queryPvpHomeInfo",
                        jo, "本轮跳过对局查询", ForestLog.expectedBusiness(jo), "阶段=对局查询");
                return;
            }
            if (!jo.has("currentEnergyPvpBattleRecord")) {
                Log.reportTask("1V1::对局", Log.Bucket.SKIPPED);
            }
            if (jo.has("currentEnergyPvpBattleRecord")) {
                JSONObject currentEnergyPvpBattleRecord = jo.getJSONObject("currentEnergyPvpBattleRecord");
                //获取1v1比赛情况
                String attackerDisplayName = currentEnergyPvpBattleRecord.optString("attackerDisplayName");
                int attackerEnergy = currentEnergyPvpBattleRecord.optInt("attackerEnergy");
                int attackerWinCount = currentEnergyPvpBattleRecord.optInt("attackerWinCount");
                String battleType = currentEnergyPvpBattleRecord.optString("battleType");
                String defenderDisplayName = currentEnergyPvpBattleRecord.optString("defenderDisplayName");
                int defenderEnergy = currentEnergyPvpBattleRecord.optInt("defenderEnergy");
                int defenderWinCount = currentEnergyPvpBattleRecord.optInt("defenderWinCount");
                String battleStatus = currentEnergyPvpBattleRecord.optString("battleStatus");
                ForestLog.runtime("比赛情况🆚" + battleType + "赛" + battleStatus + "[" + attackerDisplayName + "]" + attackerWinCount + "胜(" + attackerEnergy + "g)VS[" + defenderDisplayName + "]" + defenderWinCount + "胜(" + defenderEnergy + "g)");
                //领取奖励
                if (currentEnergyPvpBattleRecord.optBoolean("hasReward")) {
                    jo = new JSONObject(AntForestRpcCall.receivePvpRewards());
                    if (!ForestLog.resultCodeOk(jo)) {
                        ForestLog.fail("1V1::奖励", "1V1奖励领取", "1V1 · 奖励领取",
                                "receivePvpRewards", jo, "本轮未领到奖励",
                                ForestLog.expectedBusiness(jo), "阶段=奖励领取");
                        return;
                    }
                    claimed[0] = receiveRewards(jo) > 0;
                    if (claimed[0]) {
                        Log.reportTask("1V1::奖励", Log.Bucket.SUCCESS);
                    } else {
                        ForestLog.task("1V1::奖励", "1V1奖励领取", Log.Bucket.PENDING,
                                "服务端未下发奖励明细");
                    }
                } else {
                    // 有对局、还没奖励可领
                    Log.reportTask("1V1::对局", Log.Bucket.PENDING);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "queryPvpHomeInfo err:", th);
            ForestLog.task("1V1::对局::异常", "1V1对局查询", Log.Bucket.FAILED,
                    "异常，详情见异常日志");
        }

    }

    /** 检查并领取 1V1 待领奖励。 */
    private static void receivePvpRewards(boolean[] claimed) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.checkRewardqueryMiscInfo());
            if (!ForestLog.resultCodeOk(jo)) {
                if (!claimed[0]) {
                    ForestLog.fail("1V1::奖励", "1V1奖励查询", "1V1 · 奖励查询",
                            "checkRewardqueryMiscInfo", jo, "本轮未领到奖励",
                            ForestLog.expectedBusiness(jo), "阶段=奖励查询");
                } else {
                    // 本轮已领到，不拿补查失败覆盖成功，只留诊断材料
                    ForestLog.diagnose("1V1 · 奖励补查", "checkRewardqueryMiscInfo", jo,
                            "本轮已领到奖励，不再补领", ForestLog.expectedBusiness(jo),
                            "阶段=奖励补查");
                }
                return;
            }
            if (jo.has("combineHandlerVOMap")) {
                JSONObject combineHandlerVOMap = jo.getJSONObject("combineHandlerVOMap");
                if (combineHandlerVOMap.has("energyPvpInfo")) {
                    JSONObject energyPvpInfo = combineHandlerVOMap.getJSONObject("energyPvpInfo");
                    //领取奖励
                    if (energyPvpInfo.optBoolean("hasReward")) {
                        jo = new JSONObject(AntForestRpcCall.receivePvpRewards());
                        if (!ForestLog.resultCodeOk(jo)) {
                            ForestLog.fail(claimed[0] ? "1V1::奖励::补领" : "1V1::奖励",
                                    "1V1奖励领取", "1V1 · 奖励领取", "receivePvpRewards", jo,
                                    "本轮未领到奖励", ForestLog.expectedBusiness(jo),
                                    "阶段=奖励领取");
                            return;
                        }
                        if (receiveRewards(jo) > 0) {
                            claimed[0] = true;
                            Log.reportTask("1V1::奖励", true);
                        } else if (!claimed[0]) {
                            ForestLog.task("1V1::奖励", "1V1奖励领取", Log.Bucket.PENDING,
                                    "服务端未下发奖励明细");
                        }
                        return;
                    }
                }
            }
            // 查到了、没有待领奖励；本轮刚在主页那处领过就不把成功覆盖成跳过
            if (!claimed[0]) {
                Log.reportTask("1V1::奖励", Log.Bucket.SKIPPED);
            }
        } catch (Throwable th) {
            Log.err(TAG, "receivePvpRewards err:", th);
            ForestLog.task("1V1::奖励::异常", "1V1奖励领取", Log.Bucket.FAILED,
                    "异常，详情见异常日志");
        }
    }

    /** 两处领奖返回结构一致，抽出一份避免重复。调用点都在 try 块内，异常直接上抛。 */
    private static int receiveRewards(JSONObject jo) throws JSONException {
        if (!jo.has("receivedRewards")) {
            return 0;
        }
        JSONArray receivedRewards = jo.getJSONArray("receivedRewards");
        int totalEnergy = 0;
        for (int i = 0; i < receivedRewards.length(); i++) {
            JSONObject reward = receivedRewards.getJSONObject(i);
            String rewardName = reward.getString("rewardName");
            String rewardType = reward.getString("rewardType");
            // 逐个奖励明细只进运行，最后合并一行专项汇总
            ForestLog.runtime("领取奖励🎖️1V1[" + rewardName + "]");
            if ("energy".equals(rewardType)) {
                int energy = reward.getInt("energy");
                totalEnergy += energy;
                Statistics.addData(Statistics.DataType.COLLECTED, energy);
                Log.addReward("能量g", energy);
            }
            // 非能量奖励回包没给数量，只记任务成功，收益不编
        }
        if (receivedRewards.length() > 0) {
            ForestLog.result("领取奖励🎖️1V1共" + receivedRewards.length() + "项"
                    + (totalEnergy > 0 ? "#能量[" + totalEnergy + "g]" : ""));
        }
        return receivedRewards.length();
    }
}
