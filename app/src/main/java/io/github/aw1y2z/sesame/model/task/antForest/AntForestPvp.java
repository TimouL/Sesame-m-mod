package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.data.RuntimeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import io.github.aw1y2z.sesame.util.Statistics;

/**
 * 1V1 能量挑战：自动开启、查询对局、领取奖励。
 * <p>只依赖 RPC 与统计，不引用配置字段与收取运行态。
 */
public final class AntForestPvp {

    private static final String TAG = AntForestV2.class.getSimpleName();

    private static final int PVP_QUIZ_BOTH = 0;
    private static final int PVP_QUIZ_RECYCLE_ONLY = 1;
    private static final int PVP_QUIZ_GOLD_ONLY = 2;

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

    private static JSONObject newJSONObject(String raw) {
        try { return raw == null || raw.isEmpty() ? null : new JSONObject(raw); }
        catch (Throwable t) { return null; }
    }

    private static boolean checkResultCode(JSONObject jo) {
        return jo != null && ForestLog.resultCodeOk(jo);
    }

    public static void pvpQuiz(int mode) {
        boolean wantRecycle = mode != PVP_QUIZ_GOLD_ONLY;
        boolean wantGold = mode != PVP_QUIZ_RECYCLE_ONLY;
        if (!wantRecycle && !wantGold) {
            return;
        }
        try {
            JSONObject homeResp = newJSONObject(AntForestRpcCall.queryPvpHomeInfo());
            if (!checkResultCode(homeResp)) {
                return;
            }
            JSONObject home = pvpUnwrap(homeResp);
            JSONObject slot = home.optJSONObject("quizAdSlotInfo");
            if (slot == null) {
                ForestLog.runtime("1V1竞猜入口未下发");
                return;
            }
            String adSlotId = slot.optString("adSlotId", "");
            if (adSlotId.isEmpty()) {
                Log.record("森林比赛🆚竞猜入口不完整#adSlotId=" + adSlotId);
                return;
            }
            JSONArray adIdList = slot.optJSONArray("adIdList");
            JSONObject displayConfig = slot.optJSONObject("displayConfig");
            String defaultAdId = slot.optString("defaultAdId", "");
            if (wantRecycle) {
                String recycleAdId = findPvpQuizAdId(adIdList, displayConfig, defaultAdId, false);
                if (recycleAdId.isEmpty()) {
                    ForestLog.runtime("1V1回收竞猜入口未下发");
                } else {
                    runPvpQuiz(home, adSlotId, recycleAdId, "回收竞猜", "forest::pvpQuiz");
                }
            }
            if (wantGold) {
                String goldAdId = findPvpQuizAdId(adIdList, displayConfig, "", true);
                if (goldAdId.isEmpty() && (home.optBoolean("hitGoldGuess", false)
                        || slot.optBoolean("hitGoldGuess", false))) {
                    goldAdId = "BANNER#PVP_GOLD_GUESS";
                }
                if (goldAdId.isEmpty()) {
                    ForestLog.runtime("1V1黄金竞猜入口未下发");
                } else {
                    runPvpGoldQuiz(home, adSlotId, goldAdId);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "pvpQuiz err:", th);
        }
    }

    private static String findPvpQuizAdId(JSONArray adIdList, JSONObject displayConfig, String fallbackAdId, boolean gold) {
        if (adIdList != null) {
            for (int i = 0; i < adIdList.length(); i++) {
                String id = adIdList.optString(i, "");
                if (id.isEmpty()) {
                    continue;
                }
                String title = "";
                JSONObject config = displayConfig == null ? null : displayConfig.optJSONObject(id);
                if (config != null) {
                    title = config.optString("title", "");
                }
                String upper = id.toUpperCase(Locale.ROOT);
                if (gold) {
                    if (upper.contains("GOLD") || title.contains("黄金")) {
                        return id;
                    }
                } else if (upper.contains("RECYCLE") || title.contains("回收")) {
                    return id;
                }
            }
        }
        if (!gold && fallbackAdId != null && !fallbackAdId.isEmpty() && !fallbackAdId.toUpperCase(Locale.ROOT).contains("GOLD")) {
            return fallbackAdId;
        }
        return "";
    }

    private static void runPvpQuiz(JSONObject home, String adSlotId, String adId, String label, String flagKey) {
        if (Status.hasFlagToday(flagKey)) {
            return;
        }
        try {
            JSONObject quizResp = newJSONObject(AntForestRpcCall.queryPvpQuizContent(adId, adSlotId));
            if (quizResp == null || (!quizResp.has("contentType") && !quizResp.has("content")
                    && !checkResultCode(quizResp))) {
                return;
            }
            JSONObject resp = pvpUnwrap(quizResp);
            String contentType = resp.optString("contentType", "");
            ForestLog.runtime("1V1" + label + " contentType=" + contentType + "#adId=" + adId);
            if (!"PVP_RECYCLE_QUIZ".equals(contentType)) {
                ForestLog.runtime("1V1" + label + "题目类型异常：" + contentType);
                return;
            }
            JSONObject content = resp.optJSONObject("content");
            if (content == null) {
                ForestLog.runtime("森林比赛🆚" + label + "题目缺失");
                return;
            }
            if (content.optBoolean("answered")) {
                Status.flagToday(flagKey);
                ForestLog.runtime("森林比赛🆚" + label + "今日已答过");
                return;
            }
            String question = content.optString("questionText", "");
            String questionId = content.optString("questionId", "");
            long waterEnergy = content.optLong("waterEnergy", -1L);
            JSONArray answerArr = content.optJSONArray("answers");
            if (question.isEmpty() || questionId.isEmpty() || waterEnergy < 0 || answerArr == null || answerArr.length() == 0) {
                ForestLog.runtime("森林比赛🆚" + label + "题目不完整");
                return;
            }
            List<JSONObject> options = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            for (int i = 0; i < answerArr.length(); i++) {
                JSONObject option = answerArr.optJSONObject(i);
                if (option == null || option.optString("answerId", "").isEmpty() || option.optString("text", "").isEmpty()) {
                    continue;
                }
                options.add(option);
                texts.add(option.optString("text"));
            }
            if (options.isEmpty()) {
                ForestLog.runtime("森林比赛🆚" + label + "选项缺失");
                return;
            }
            long userEnergy = home.optLong("userEnergy", -1L);
            if (userEnergy >= 0 && userEnergy < waterEnergy) {
                ForestLog.runtime("森林比赛🆚" + label + "需浇水" + waterEnergy + "g，当前" + userEnergy + "g 不足，跳过");
                return;
            }
            JSONObject selected = null;
            JSONObject supplied = content.optJSONObject("correctAnswer");
            String suppliedId = supplied == null ? "" : supplied.optString("answerId", "");
            for (JSONObject option : options) {
                if (!suppliedId.isEmpty() && suppliedId.equals(option.optString("answerId"))) {
                    selected = option;
                    break;
                }
            }
            if (selected == null) {
                String answer = io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.getAnswer(question, texts, "1V1回收竞猜");
                for (JSONObject option : options) {
                    if (!answer.isEmpty() && answer.equals(option.optString("text"))) {
                        selected = option;
                        break;
                    }
                }
            }
            if (selected == null) {
                selected = options.get(0);
            }
            TimeUtil.sleep(RandomUtil.nextInt(1500, 4000));
            JSONObject submitResp = newJSONObject(
                    AntForestRpcCall.submitPvpQuizAnswer(adId, questionId, selected.optString("answerId")));
            if (submitResp == null || (!submitResp.has("triggered") && !submitResp.has("correct")
                    && !checkResultCode(submitResp))) {
                return;
            }
            JSONObject submitted = pvpUnwrap(submitResp);
            Status.flagToday(flagKey);
            ForestLog.runtime("森林比赛🆚" + label + (submitted.optBoolean("correct") ? "答对" : "已提交")
                    + "#浇水" + waterEnergy + "g");
            if (!submitted.optBoolean("triggered")) {
                return;
            }
            String outBizNo = submitted.optString("outBizNo", "");
            if (outBizNo.isEmpty()) {
                ForestLog.runtime("森林比赛🆚" + label + "已触发奖品但无业务号");
                return;
            }
            TimeUtil.sleep(RandomUtil.nextInt(2000, 5000));
            JSONObject rewardRaw = newJSONObject(AntForestRpcCall.queryPvpQuizReward(outBizNo));
            if (rewardRaw == null) {
                return;
            }
            String prize = pvpQuizPrize(pvpUnwrap(rewardRaw), outBizNo);
            if (!prize.isEmpty()) {
                ForestLog.runtime("森林比赛🆚" + label + "奖品[" + prize + "]");
            } else {
                ForestLog.runtime("森林比赛🆚" + label + "奖品回查无结果#业务号" + outBizNo);
            }
        } catch (Throwable th) {
            Log.err(TAG, "runPvpQuiz(" + label + ") err:", th);
        }
    }

    /** 黄金竞猜最近一次提交/领奖时间：用于短时防重，避免服务端状态延迟时重复操作 */
    private static final String GOLD_LAST_SUBMIT_KEY = "forest::pvpGoldLastSubmitAt";
    private static final String GOLD_LAST_CLAIM_KEY = "forest::pvpGoldLastClaimAt";
    private static final long GOLD_ACTION_GUARD_MS = TimeUnit.SECONDS.toMillis(90);

    /**
     * 黄金竞猜：猜当日/次日黄金涨跌，浇能量押看涨(UP)或看跌(DOWN)。
     * pageStatus：GUESSABLE 可押注 / PENDING 已押待公布 / CLAIMABLE 可领奖 / ROUND_ENDED 本轮已截止。
     * <p>每天有多轮竞猜：不写当日已参与标记，每轮由服务端 pageStatus 决定能否参与；
     * 同一轮刚提交/领奖后仅做 90 秒短时防重，避免状态延迟时重复请求。
     */
    private static void runPvpGoldQuiz(JSONObject home, String adSlotId, String adId) {
        try {
            JSONObject content = queryPvpGoldContent(adSlotId, adId);
            if (content != null) {
                handlePvpGoldContent(home, adSlotId, adId, content, true);
            }
        } catch (Throwable th) {
            Log.err(TAG, "runPvpGoldQuiz err:", th);
        }
    }

    private static JSONObject queryPvpGoldContent(String adSlotId, String adId) {
        JSONObject quizResp = newJSONObject(AntForestRpcCall.queryPvpQuizContent(adId, adSlotId));
        if (quizResp == null || (!quizResp.has("contentType") && !quizResp.has("content")
                && !checkResultCode(quizResp))) {
            return null;
        }
        JSONObject resp = pvpUnwrap(quizResp);
        String contentType = resp.optString("contentType", "");
        ForestLog.runtime("1V1黄金竞猜 contentType=" + contentType + "#adId=" + adId);
        if (!contentType.isEmpty() && !"PVP_GOLD_GUESS".equals(contentType)) {
            ForestLog.runtime("1V1黄金竞猜类型异常：" + contentType);
            return null;
        }
        JSONObject content = resp.optJSONObject("content");
        if (content == null) {
            Log.record("森林比赛🆚黄金竞猜题目缺失");
            return null;
        }
        return content;
    }

    private static void handlePvpGoldContent(JSONObject home, String adSlotId, String adId,
                                             JSONObject content, boolean allowFollowUpAfterClaim) {
        String status = content.optString("pageStatus", "");
        String predictDirection = content.optString("predictDirection", "");
        long waterEnergy = content.optLong("waterEnergy", 10L);
        if ("GUESSABLE".equals(status)) {
            long now = System.currentTimeMillis();
            long lastSubmit = RuntimeInfo.getInstance().getLong(GOLD_LAST_SUBMIT_KEY, 0L);
            if (lastSubmit > 0 && now - lastSubmit < GOLD_ACTION_GUARD_MS) {
                ForestLog.runtime("1V1黄金竞猜刚提交过，等待服务端状态更新");
                return;
            }
            long userEnergy = home.optLong("userEnergy", -1L);
            if (userEnergy >= 0 && userEnergy < waterEnergy) {
                Log.record("森林比赛🆚黄金竞猜需浇水" + waterEnergy + "g，当前" + userEnergy + "g 不足，跳过");
                return;
            }
            String direction = RandomUtil.nextInt(0, 2) == 0 ? "UP" : "DOWN";
            TimeUtil.sleep(RandomUtil.nextInt(1500, 4000));
            JSONObject submitResp = newJSONObject(
                    AntForestRpcCall.submitPvpGoldQuizAnswer(adId, adSlotId, direction));
            if (submitResp == null || (!submitResp.has("resData") && !checkResultCode(submitResp))) {
                return;
            }
            JSONObject submitted = pvpUnwrap(submitResp);
            if (!"SUCCESS".equals(submitted.optString("resultCode", ""))
                    && !submitted.optBoolean("success", false)) {
                Log.record("森林比赛🆚黄金竞猜提交失败#" + submitted.optString("resultDesc", ""));
                return;
            }
            RuntimeInfo.getInstance().put(GOLD_LAST_SUBMIT_KEY, now);
            Log.other("森林比赛🆚黄金竞猜已提交#" + ("UP".equals(direction) ? "看涨" : "看跌")
                    + "#浇水" + waterEnergy + "g");
            String prize = pvpGoldPrize(submitted);
            if (prize.isEmpty() && submitted.optBoolean("triggered")) {
                String outBizNo = submitted.optString("outBizNo", "");
                if (!outBizNo.isEmpty()) {
                    TimeUtil.sleep(RandomUtil.nextInt(2000, 5000));
                    JSONObject rewardRaw = newJSONObject(AntForestRpcCall.queryPvpQuizReward(outBizNo));
                    if (rewardRaw != null) {
                        prize = pvpQuizPrize(pvpUnwrap(rewardRaw), outBizNo);
                    }
                }
            }
            if (!prize.isEmpty()) {
                Log.other("森林比赛🆚黄金竞猜奖品[" + prize + "]");
            }
        } else if ("CLAIMABLE".equals(status)) {
            long now = System.currentTimeMillis();
            long lastClaim = RuntimeInfo.getInstance().getLong(GOLD_LAST_CLAIM_KEY, 0L);
            if (lastClaim > 0 && now - lastClaim < GOLD_ACTION_GUARD_MS) {
                ForestLog.runtime("1V1黄金竞猜刚领过奖，等待服务端状态更新");
                return;
            }
            TimeUtil.sleep(RandomUtil.nextInt(1500, 4000));
            JSONObject claimResp = newJSONObject(
                    AntForestRpcCall.claimPvpGoldQuizReward(adId, adSlotId, predictDirection));
            if (claimResp == null) {
                return;
            }
            JSONObject claimed = pvpUnwrap(claimResp);
            if ("SUCCESS".equals(claimed.optString("resultCode", "")) || claimed.optBoolean("success", false)) {
                RuntimeInfo.getInstance().put(GOLD_LAST_CLAIM_KEY, now);
                String prize = pvpGoldPrize(claimed);
                Log.other("森林比赛🆚黄金竞猜领奖成功" + (prize.isEmpty() ? "" : "[" + prize + "]"));
                if (allowFollowUpAfterClaim) {
                    // 领奖后同一天可能马上开启下一轮：再取一次题，GUESSABLE 则顺手参与
                    TimeUtil.sleep(RandomUtil.nextInt(1000, 2500));
                    JSONObject nextContent = queryPvpGoldContent(adSlotId, adId);
                    if (nextContent != null) {
                        handlePvpGoldContent(home, adSlotId, adId, nextContent, false);
                    }
                }
            } else {
                Log.record("森林比赛🆚黄金竞猜领奖未成功#" + claimed.optString("resultDesc",
                        claimed.optString("errorMessage", "")));
            }
        } else if ("PENDING".equals(status)) {
            if (!Status.hasFlagToday("forest::pvpGoldPendingLogged")) {
                Status.flagToday("forest::pvpGoldPendingLogged");
                String dirText = "UP".equals(predictDirection) ? "看涨"
                        : ("DOWN".equals(predictDirection) ? "看跌" : "待公布");
                Log.other("森林比赛🆚黄金竞猜已参与#" + dirText + "，等待公布结果");
            }
        } else if ("ROUND_ENDED".equals(status)) {
            if (!Status.hasFlagToday("forest::pvpGoldRoundEnded")) {
                Status.flagToday("forest::pvpGoldRoundEnded");
                Log.other("森林比赛🆚黄金竞猜本轮已截止，等待新一轮");
            }
        } else {
            ForestLog.runtime("1V1黄金竞猜状态未处理：" + status);
        }
    }

    private static String pvpGoldPrize(JSONObject submitted) {
        if (submitted == null) {
            return "";
        }
        JSONObject prizeInfo = submitted.optJSONObject("prizeInfo");
        if (prizeInfo == null) {
            return "";
        }
        JSONObject showCfg = prizeInfo.optJSONObject("rightsShowDataConfig");
        JSONObject showData = showCfg == null ? null : showCfg.optJSONObject("rightsShowData");
        String name = showData == null ? "" : showData.optString("name", "");
        int num = showData == null ? 0 : showData.optInt("num", 0);
        if (name.isEmpty()) {
            name = prizeInfo.optString("prizeDesc", "").trim();
        }
        return num > 1 ? name + "×" + num : name;
    }

    private static JSONObject pvpUnwrap(JSONObject jo) {
        if (jo == null) {
            return null;
        }
        JSONObject data = jo.optJSONObject("resData");
        return data == null ? jo : data;
    }

    private static String pvpQuizPrize(JSONObject rewardResp, String outBizNo) {
        if (rewardResp == null) {
            return "";
        }
        JSONObject result = rewardResp.optJSONObject("combineHandlerVOMap");
        result = result == null ? null : result.optJSONObject("queryWelfareLotteryResult");
        JSONArray draws = result == null ? null : result.optJSONArray("drawInfoList");
        if (draws == null) {
            return "";
        }
        for (int i = 0; i < draws.length(); i++) {
            JSONObject draw = draws.optJSONObject(i);
            if (draw == null || !outBizNo.equals(draw.optString("bizId", ""))) {
                continue;
            }
            String name = draw.optString("prizeName", draw.optString("prizeId", ""));
            int num = draw.optInt("prizeNum", 0);
            JSONObject extInfo = draw.optJSONObject("extInfo");
            String extEnergy = extInfo == null ? "" : extInfo.optString("energyNum", "");
            return name + (num > 0 ? "×" + num : "") + (extEnergy.isEmpty() ? "" : "(" + extEnergy + ")");
        }
        return "";
    }


    private void dress() {
        String dressDetail = dressDetailList.getValue();
        if (dressDetail.isEmpty()) {
            setDressDetail(getDressDetail().toString());
        } else {
            checkDressDetail(dressDetail);
        }
    }

    private JSONObject getDressDetail() {
        JSONObject dressDetail = new JSONObject();
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.queryHomePage());
            JSONObject indexDressVO = jo.optJSONObject("indexDressVO");
            JSONArray ja = indexDressVO == null ? null : indexDressVO.optJSONArray("dressDetailList");
            if (ja != null) {
                for (int i = 0; i < ja.length(); i++) {
                    jo = ja.optJSONObject(i);
                    if (jo == null) {
                        continue;
                    }
                    String position = jo.optString("position", "");
                    String batchType = jo.optString("batchType", "");
                    if (!position.isEmpty()) {
                        dressDetail.put(position, batchType);
                    }
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "getDressDetail err:", th);
        }
        return dressDetail;

}
