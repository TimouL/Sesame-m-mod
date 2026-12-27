package io.github.aw1y2z.sesame.model.task.antForest;

import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Statistics;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 蚂蚁森林 | 道具：连续用卡（双击卡/保护罩/倍卡/隐身卡）、背包查询、道具消费与赠送。
 * <p>状态里的 {@code usingProps} 仍留在主类（收取域也要读），本类按宿主引用访问。
 */
final class AntForestProp {

    private static final String TAG = AntForestProp.class.getSimpleName();

    private final AntForestV2 host;

    /** 双击卡"查一次用一次"的互斥，避免多线程重复消耗 */
    private final Object usePropLockObj = new Object();

    AntForestProp(AntForestV2 host) {
        this.host = host;
    }

    /** 上一次「在用道具」查询是不是接口失败：-1 同时表示「在用不用续」和「没查到」，计数得把两者分开 */
    private boolean lastCardCheckQueryFailed;

    /** 上一次背包查询是不是接口失败：空背包和没查到背包不能都报跳过 */
    static boolean lastPropListQueryFailed;

    void continuousUseCardOptions() {
        // 三个开关各包一项，但请求顺序照旧（双击→倍卡→保护罩→隐身），
        // 所以连续用卡分成两段，框架按同一 code 累计。没选任何卡的段根本不记。
        boolean smart = host.smartUseRobExpandCard != null && host.smartUseRobExpandCard.isRawOn();
        // 连续兑换使用道具卡整项不列：弹窗轮任何选择都不触发
        if (ExecContext.isUnlistedAllowed()
                && (host.continuousUseCardOptions.contains("doubleClick")
                || (!smart && host.continuousUseCardOptions.contains("robExpandCard")))) {
            Log.configItem("连续用卡", "continuousUseCardOptions", () -> {
                continuousUseAndExchangeCard("doubleClick", "SK20240805004754");
                if (!smart) {
                    continuousUseAndExchangeCard("robExpandCard", "");
                }
            });
        }
        //收能量倍卡：智能使用开走路线规划，关照旧连续逻辑（原开关保留）
        if (ExecContext.isPopupRound() && ExecContext.isUnitSelected("smartUseRobExpandCard") && !smart) {
            Log.configItemSkipped("翻倍卡智能使用", "smartUseRobExpandCard", "需先开开关：翻倍卡 | 智能使用");
        }
        if (smart && ExecContext.isUnitSelected("smartUseRobExpandCard")) {
          Log.configItem("翻倍卡智能使用", "smartUseRobExpandCard", () -> {
            Map<String, Integer> limits = host.robExpandCardLimits.getValue();
            MultiplierCardPlanner.planAndUse(MultiplierCardPlanner.defaultConfig(
                    host.robExpandCardPlanMode.getValue(), host.robExpandCardMaxRouteDays.getValue(),
                    AntForestV2.robExpandCardLimit(limits, "dailyLimit", 10),
                    AntForestV2.robExpandCardLimit(limits, "rate11", 770),
                    AntForestV2.robExpandCardLimit(limits, "rate12", 390),
                    AntForestV2.robExpandCardLimit(limits, "rate13", 263),
                    AntForestV2.robExpandCardLimit(limits, "rate15", 162),
                    AntForestV2.robExpandCardLimit(limits, "doubleBefore", 45),
                    AntForestV2.robExpandCardLimit(limits, "doubleEnd", 88)));
          });
        }
        //保护罩：自动续用为独立开关，不受「连续兑换使用道具卡片」选项限制
        if (ExecContext.isUnlistedAllowed() && host.autoUseShieldCard.isRawOn()) {
            Log.configItem("自动续用保护罩", "autoUseShieldCard",
                    () -> continuousUseAndExchangeCard("shield", "CR20230516000370"));
        }
        //隐身卡
        if (ExecContext.isUnlistedAllowed() && host.continuousUseCardOptions.contains("stealthCard")) {
            Log.configItem("连续用卡", "continuousUseCardOptions",
                    () -> continuousUseAndExchangeCard("stealthCard", "SK20230521000206"));
        }
        //炸弹卡
        //continuousUseAndExchangeCard("energyBombCard", "SK20250219006517");
    }

    /**
     * 一类卡算一个内部任务：本轮真用上至少一张才成功，在用/充足/无卡/今日用满是跳过，
     * 在用状态或背包没查到、用卡被拒、抛异常是失败。内层所有返回路径都给出定论，
     * 这里统一上报，避免某个提前 return 忘了报、整项变成未上报。
     */
    private void continuousUseAndExchangeCard(String propGroupType, String exchangeProp) {
        Log.Bucket bucket = continuousUseCardOutcome(propGroupType, exchangeProp);
        if (bucket != null) {
            String display = "doubleClick".equals(propGroupType) ? "双击卡"
                    : "robExpandCard".equals(propGroupType) ? "翻倍卡"
                    : "shield".equals(propGroupType) ? "保护罩"
                    : "stealthCard".equals(propGroupType) ? "隐身卡" : "道具卡";
            ForestLog.task("用卡::" + propGroupType, "连续用卡🎭" + display, bucket,
                    bucket == Log.Bucket.SUCCESS ? "已使用"
                            : bucket == Log.Bucket.FAILED ? "查询或使用失败" : "无需使用");
        }
    }

    private Log.Bucket continuousUseCardOutcome(String propGroupType, String exchangeProp) {
        int usedThisRun = 0;
        boolean consumeFailed = false;
        try {
            if (propGroupType.equals("shield") || host.continuousUseCardOptions.contains(propGroupType)) {
                long continuousUseCardSecond = continuousUseCardCheak(propGroupType);
                // 未使用/已过期（==0）需新开；shield 且在用且剩余<阈值（>0）需续用延长；其余（-1 充足）不处理
                if (lastCardCheckQueryFailed) {
                    return Log.Bucket.FAILED;
                }
                if (continuousUseCardSecond == 0
                        || (propGroupType.equals("shield") && continuousUseCardSecond > 0)) {
                    // 每日使用次数上限（0 = 不限制）：达到后当天不再消耗该卡片，也不再兑换补充
                    Integer optLimit = host.continuousUseCardOptions.get(propGroupType);
                    int cardLimit = optLimit == null ? 0 : optLimit;
                    if (cardLimit > 0) {
                        int used = Status.getIntFlagToday("continuousUseCard::count::" + propGroupType);
                        if (used >= cardLimit) {
                            ForestLog.runtime("连续兑换使用道具卡片🌟今日已用满[" + used + "/" + cardLimit + "]#停止");
                            return Log.Bucket.SKIPPED;
                        }
                    }
                    TimeUtil.sleep(500);
                    JSONObject rightCard = chooseContinuousLIMITTIMECard(propGroupType);
                    if (rightCard == null) {
                        AntForestMall.ExchangeOutcome exchangeOutcome = null;
                        if (exchangeProp != null) {
                            // 倍卡那处传的是空 sku，兑换本来就是空转，不拿它的结果定性
                            exchangeOutcome = exchangeProp.isEmpty() ? null
                                    : AntForestMall.exchangeBenefitOutcome(exchangeProp);
                            if (exchangeProp.isEmpty()) {
                                AntForestMall.exchangeBenefit(exchangeProp);
                            }
                            TimeUtil.sleep(500);
                        }
                        rightCard = chooseContinuousLIMITTIMECard(propGroupType);
                        if (rightCard == null) {
                            // 背包没查到、或兑换被拒，是失败；查到了确实没卡（活力值不足等）才是跳过
                            return lastPropListQueryFailed
                                    || exchangeOutcome == AntForestMall.ExchangeOutcome.FAILED
                                    ? Log.Bucket.FAILED : Log.Bucket.SKIPPED;
                        }
                    }
                    int holdsNum = rightCard.optInt("holdsNum");
                    if (holdsNum == 0) {
                        return Log.Bucket.SKIPPED;
                    }
                    int loopCount = 0; // 循环次数计数
                    final int MAX_LOOP = 10; // 最大循环次数，避免死循环
                    cardLoop: do {
                        rightCard = chooseContinuousLIMITTIMECard(propGroupType);
                        if (rightCard == null) {
                            return usedThisRun > 0 ? Log.Bucket.SUCCESS
                                    : lastPropListQueryFailed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED;
                        }
                        holdsNum = rightCard.optInt("holdsNum");
                        if (holdsNum == 0) {
                            return usedThisRun > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED;
                        }
                        if (!rightCard.has("propIdList")) {
                            return usedThisRun > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED;
                        }
                        JSONArray propIdList = rightCard.optJSONArray("propIdList");
                        if (propIdList.length() == 0) {
                            return usedThisRun > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED;
                        }
                        // 当日使用次数上限（0 = 不限制）：达到后不再消耗该道具卡片（在真正消耗前拦截）
                        // cardLimit 取自外层 if(==0) 块（每选项独立设置），此处直接复用
                        if (cardLimit > 0) {
                            int used = Status.getIntFlagToday("continuousUseCard::count::" + propGroupType);
                            if (used >= cardLimit) {
                                ForestLog.runtime("连续兑换使用道具卡片🌟今日已用满[" + used + "/" + cardLimit + "]#停止");
                                return usedThisRun > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED;
                            }
                        }
                        String propId = propIdList.optString(0);
                        String propType = rightCard.optString("propType");
                        String propName = rightCard.getJSONObject("propConfigVO").getString("propName");
                        JSONObject joResult = null;
                        boolean consumeOk = false;
                        switch (propGroupType) {
                            case "doubleClick":
                            case "shield":
                            case "robExpandCard":
                                if (continuousUseCardSecond > 0) {
                                    joResult = new JSONObject(AntForestRpcCall.consumeProp(propGroupType, propId, propType, true));
                                } else {
                                    joResult = new JSONObject(AntForestRpcCall.consumeProp(propGroupType, propId, propType, false));
                                }
                                holdsNum--;
                                TimeUtil.sleep(500);
                                if (consumeOk = ForestLog.resultCodeOk(joResult)) {
                                    ForestLog.runtime("使用道具🎭[" + propName + "]");
                                }
                                break;

                            case "stealthCard":
                                joResult = new JSONObject(AntForestRpcCall.consumeProp(propGroupType, propId, propType));
                                holdsNum--;
                                TimeUtil.sleep(1000);
                                if (consumeOk = ForestLog.resultCodeOk(joResult)) {
                                    ForestLog.runtime("使用道具🎭[" + propName + "]");
                                }
                                break;
                        }
                        if (consumeOk) {
                            usedThisRun++;
                            // 卡是花掉的东西，单列花费，不冒充收益
                            Log.addSpending(propName + "张", 1);
                        } else {
                            consumeFailed = true;
                            if (joResult != null) {
                                ForestLog.diagnose("连续用卡 · 使用道具", "consumeProp",
                                        joResult, "本张卡使用失败",
                                        ForestLog.expectedBusiness(joResult),
                                        "道具=" + propName);
                            }
                        }
                        // 保护罩：续用到剩余保护时间≥"自动续用保护罩(小时)"阈值即停止，避免一次用光背包多张
                        if (propGroupType.equals("shield") && continuousUseCardCheak("shield") == -1) {
                            break cardLoop;
                        }
                        // 使用成功才计入当日次数（上限已在循环开头拦截，此处不会多发请求）
                        if (cardLimit > 0 && consumeOk) {
                            Status.setIntFlagToday("continuousUseCard::count::" + propGroupType,
                                    Status.getIntFlagToday("continuousUseCard::count::" + propGroupType) + 1);
                        }
                        continuousUseCardSecond = continuousUseCardCheak(propGroupType);
                        if (continuousUseCardSecond < 0) {
                            return usedThisRun > 0 ? Log.Bucket.SUCCESS
                                    : consumeFailed || lastCardCheckQueryFailed
                                    ? Log.Bucket.FAILED : Log.Bucket.SKIPPED;
                        }
                        TimeUtil.sleep(500);
                    } while (holdsNum > 0 && ++loopCount < MAX_LOOP);
                    return usedThisRun > 0 ? Log.Bucket.SUCCESS
                            : consumeFailed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED;
                }
                // 还在用、剩余充足，或这类卡当前不该新开
                return Log.Bucket.SKIPPED;
            }
        } catch (Throwable th) {
            Log.err(TAG, "continuousUseAndExchangeCard err:", th);
            return usedThisRun > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED;
        }
        return null;
    }

    /**
     * 该道具类型"当前没在使用（接口没出现 / 已过期）"时是否应再启用一张新的。
     * <p>只有保护罩需要：过期后必须再动一张，否则等于没保护。其余道具维持原行为
     * （隐身卡不用；双击卡/倍率卡按阈值接续，改动会额外消耗道具）。
     */
    private static boolean canStartWhenNotInUse(String propGroupType) {
        return "shield".equals(propGroupType);
    }

    //判断是否可以使用道具卡片
    //返回值-1为不可用，0为可用，大于0为剩余时间
    private long continuousUseCardCheak(String propGroupType) {
        lastCardCheckQueryFailed = false;
        try {
            JSONObject joMiscHomes = new JSONObject(AntForestRpcCall.queryMiscInfo());
            if (!ForestLog.resultCodeOk(joMiscHomes)) {
                ForestLog.diagnose("连续用卡 · 在用状态查询", "queryMiscInfo", joMiscHomes,
                        "本轮不使用该卡", ForestLog.expectedBusiness(joMiscHomes),
                        "阶段=在用状态查询");
                lastCardCheckQueryFailed = true;
                return -1;
            }
            if (!joMiscHomes.has("combineHandlerVOMap")) {
                ForestLog.sample("连续用卡在用状态缺少字段", joMiscHomes.toString());
                lastCardCheckQueryFailed = true;
                return -1;
            }
            long now = System.currentTimeMillis();
            JSONObject combineHandlerVOMap = joMiscHomes.optJSONObject("combineHandlerVOMap");
            if (!combineHandlerVOMap.has("usingProp")) {
                // 当前没有任何道具在使用：保护罩要能从头用一张，其余道具保持原行为（不可用）
                return canStartWhenNotInUse(propGroupType) ? shieldFallback(now) : -1;
            }
            JSONObject usingProp = combineHandlerVOMap.optJSONObject("usingProp");
            if (!usingProp.has("userPropVOS")) {
                return canStartWhenNotInUse(propGroupType) ? shieldFallback(now) : -1;
            }
            JSONArray userPropVOS = usingProp.getJSONArray("userPropVOS");
            for (int i = 0; i < userPropVOS.length(); i++) {
                JSONObject userPropVO = userPropVOS.getJSONObject(i);
                String propGroup = userPropVO.optString("propGroup");
                if (propGroup.equals(propGroupType)) {
                    long endTime = userPropVO.optLong("endTime");
                    long duringTime = endTime - now;
                    if (duringTime < 0) {
                        // 用过的道具已过期（接口里仍留着这条记录）：保护罩应重新启用一张
                        return canStartWhenNotInUse(propGroupType) ? 0 : -1;
                    }
                    switch (propGroupType) {
                        case "doubleClick":
                            if (duringTime / (1000 * 60) < 60 * 24 * 31) {
                                return duringTime;
                            } else {
                                return -1;
                            }
                        case "robExpandCard":
                            if (duringTime / (1000 * 60) < 60 * 24 * 30) {
                                return duringTime;
                            } else {
                                return -1;
                            }
                        case "stealthCard":
                            return -1;
                        case "shield":
                            // 在保护中且剩余<阈值：返回 >0 表示"需续用延长"；充足则返回 -1 不处理
                            return duringTime / (1000 * 60) < 60 * host.continuousUseShieldHour.getValue()
                                    ? duringTime : -1;

                    }
                }
            }
            // usingProp 列表不含该道具（保护罩不在其中），改按主页真实到期时间判断
            return canStartWhenNotInUse(propGroupType) ? shieldFallback(now) : 0;
        } catch (Throwable th) {
            Log.err(TAG, "useDoubleCard err:", th);
            lastCardCheckQueryFailed = true;
        }
        return -1;
    }

    /**
     * 保护罩在道具接口里查不到时的兜底：按个人主页的到期时间判断是否续用
     * （返回值同 {@link #continuousUseCardCheak}：-1 不可用 / 0 无保护可用 / >0 剩余毫秒）。
     */
    private long shieldFallback(long now) {
        long duringTime = queryShieldEndTime() - now;
        if (duringTime <= 0) {
            return 0;
        }
        return duringTime / (1000 * 60) < 60 * host.continuousUseShieldHour.getValue() ? duringTime : -1;
    }

    /**
     * 保护罩的真实到期时间（毫秒），未在保护中返回 0。
     * <p>{@code queryMiscInfo} 的 usingProp 不含 shield，只能从个人主页的 usingUserPropsNew 取。
     */
    private long queryShieldEndTime() {
        try {
            JSONObject joHomePage = new JSONObject(AntForestRpcCall.queryHomePage());
            if (!ForestLog.resultCodeOk(joHomePage)) {
                return 0;
            }
            JSONArray ja = joHomePage.optJSONArray("loginUserUsingPropNew");
            if (ja == null || ja.length() == 0) {
                ja = joHomePage.optJSONArray("usingUserPropsNew");
            }
            if (ja == null) {
                return 0;
            }
            long endTime = 0;
            for (int i = 0; i < ja.length(); i++) {
                JSONObject prop = ja.getJSONObject(i);
                if ("shield".equals(prop.optString("propGroup"))) {
                    endTime = Math.max(endTime, prop.optLong("endTime"));
                }
            }
            return endTime;
        } catch (Throwable th) {
            Log.err(TAG, "queryShieldEndTime err:", th);
        }
        return 0;
    }

    private String useRobExpandCardFactor() {
        try {
            JSONObject joMiscHomes = new JSONObject(AntForestRpcCall.queryMiscInfo());
            if (!ForestLog.resultCodeOk(joMiscHomes)) {
                return null;
            }
            if (!joMiscHomes.has("combineHandlerVOMap")) {
                return null;
            }
            long now = System.currentTimeMillis();
            JSONObject combineHandlerVOMap = joMiscHomes.optJSONObject("combineHandlerVOMap");
            if (!combineHandlerVOMap.has("usingProp")) {
                return null;
            }
            JSONObject usingProp = combineHandlerVOMap.optJSONObject("usingProp");
            if (!usingProp.has("userPropVOS")) {
                return null;
            }
            JSONArray userPropVOS = usingProp.getJSONArray("userPropVOS");
            for (int i = 0; i < userPropVOS.length(); i++) {
                JSONObject userPropVO = userPropVOS.getJSONObject(i);
                String propGroup = userPropVO.optString("propGroup");
                if (propGroup.equals("robExpandCard")) {
                    if (!userPropVO.has("detail")) {
                        return null;
                    }
                    return userPropVO.optJSONObject("detail").optString("factor");
                }
            }
            return null;
        } catch (Throwable th) {
            Log.err(TAG, "UserobExpandCardFactor err:", th);
        }
        return null;
    }


    //选出可以使用的限时道具卡片
    private JSONObject chooseContinuousLIMITTIMECard(String propGroupType) {
        try {
            JSONArray forestPropVOList = getForestPropVOList();
            JSONObject rightCard = null;
            String useFactor = useRobExpandCardFactor();
            for (int i = 0; i < forestPropVOList.length(); i++) {
                JSONObject forestBagProp = forestPropVOList.getJSONObject(i);
                String propGroup = forestBagProp.optString("propGroup");
                if (forestBagProp.has("recentExpireTime") && propGroup.equals(propGroupType)) {
                    switch (propGroup) {
                        case "stealthCard":
                        case "shield":
                        case "doubleClick":
                            if (rightCard != null) {
                                long recentExpireTimerightCard = rightCard.optLong("recentExpireTime");
                                long recentExpireTimeforestBagProp = forestBagProp.optLong("recentExpireTime");
                                if (recentExpireTimerightCard > recentExpireTimeforestBagProp) {
                                    rightCard = forestBagProp;
                                }
                            } else {
                                rightCard = forestBagProp;
                            }
                            break;
                        case "robExpandCard":
                            //有在用倍卡，选择同倍率快到期卡
                            if (useFactor != null) {
                                String factorforestBagProp = forestBagProp.optJSONObject("propConfigVO").optJSONObject("detail").optString("factor");
                                if (factorforestBagProp.equals(useFactor)) {
                                    if (rightCard != null) {
                                        String factorrightCard = rightCard.optJSONObject("propConfigVO").optJSONObject("detail").optString("factor");
                                        long recentExpireTimerightCard = rightCard.optLong("recentExpireTime");
                                        long recentExpireTimeforestBagProp = forestBagProp.optLong("recentExpireTime");
                                        if (Float.parseFloat(factorrightCard) == Float.parseFloat(factorforestBagProp)) {
                                            if (recentExpireTimerightCard > recentExpireTimeforestBagProp) {
                                                rightCard = forestBagProp;
                                            }
                                        }
                                    } else {
                                        rightCard = forestBagProp;
                                    }
                                }
                            }
                            //没有在用倍卡，选择最高倍率卡
                            else {
                                if (rightCard != null) {
                                    String factorrightCard = rightCard.optJSONObject("propConfigVO").optJSONObject("detail").optString("factor");
                                    String factorforestBagProp = forestBagProp.optJSONObject("propConfigVO").optJSONObject("detail").optString("factor");
                                    if (Float.parseFloat(factorrightCard) < Float.parseFloat(factorforestBagProp)) {
                                        rightCard = forestBagProp;
                                    }
                                } else {
                                    rightCard = forestBagProp;
                                }
                            }
                    }
                }
            }
            // 保护罩的永久卡（ENERGY_SHIELD）服务端不下发 recentExpireTime，会被上面按到期时间的筛选排除，
            // 导致背包里有罩也一张都用不了，故补一次兜底；限时保护罩仍优先于它
            if (rightCard == null && "shield".equals(propGroupType)) {
                for (int i = 0; i < forestPropVOList.length(); i++) {
                    JSONObject forestBagProp = forestPropVOList.getJSONObject(i);
                    if ("shield".equals(forestBagProp.optString("propGroup")) && !forestBagProp.has("recentExpireTime")) {
                        rightCard = forestBagProp;
                        break;
                    }
                }
            }
            return rightCard;
        } catch (Throwable th) {
            Log.err(TAG, "useDoubleCard err:", th);
        }
        return null;
    }

    private void usePropBeforeCollectEnergy(String userId) {
        if (Objects.equals(host.selfId, userId)) {
            return;
        }
        if (needDoubleClick()) {
            synchronized (usePropLockObj) {
                if (needDoubleClick()) {
                    useDoubleCard(getForestPropVOList());
                }
            }
        }
    }

    private Boolean needDoubleClick() {
        // 双击卡配置已停用（addField 被注释）→ 字段为 null，按"关闭"处理，避免 NPE
        if (host.doubleClickType == null || host.doubleClickType.getValue() == AntForestV2.UsePropType.CLOSE) {
            return false;
        }
        Long doubleClickEndTime = host.usingProps.get(AntForestV2.PropGroup.doubleClick.name());
        if (doubleClickEndTime == null) {
            return true;
        }
        return doubleClickEndTime < System.currentTimeMillis();
    }

    private void useDoubleCard(JSONArray forestPropVOList) {
        try {
            if (hasDoubleCardTime() && Status.canDoubleToday()) {
                // 背包查找 能量双击卡
                JSONObject jo = null;
                List<JSONObject> list = getPropGroup(forestPropVOList, AntForestV2.PropGroup.doubleClick.name());
                if (!list.isEmpty()) {
                    jo = list.get(0);
                }
                if (jo == null || !jo.has("recentExpireTime")) {
                    // 配置已停用则字段为 null，按"关闭"处理
                    if (host.doubleCardConstant != null && host.doubleCardConstant.getValue()) {
                        // 商店兑换 限时能量双击卡
                        if (AntForestMall.exchangeBenefit("SK20240805004754")) {
                            jo = getForestPropVO(getForestPropVOList(), "ENERGY_DOUBLE_CLICK_31DAYS");
                        } else if (AntForestMall.exchangeBenefit("CR20230516000363")) {
                            jo = getForestPropVO(getForestPropVOList(), "LIMIT_TIME_ENERGY_DOUBLE_CLICK");
                        }
                    }
                }
                if (jo == null) {
                    return;
                }
                if (!jo.has("recentExpireTime")
                        && (host.doubleClickType == null || host.doubleClickType.getValue() == AntForestV2.UsePropType.ONLY_LIMIT_TIME)) {
                    return;
                }
                // 使用能量双击卡
                if (consumeProp(jo)) {
                    Long endTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(jo.getJSONObject("propConfigVO").getLong("durationTime"));
                    host.usingProps.put(AntForestV2.PropGroup.doubleClick.name(), endTime);
                    Status.DoubleToday();
                } else {
                    host.energy.updateUsingPropsEndTime();
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "useDoubleCard err:", th);
        }
    }

    private boolean hasDoubleCardTime() {
        // 配置已停用（addField 被注释）→ 字段为 null，视为"不在使用时间范围"
        if (host.doubleCardTime == null) {
            return false;
        }
        long currentTimeMillis = System.currentTimeMillis();
        return TimeUtil.checkInTimeRange(currentTimeMillis, host.doubleCardTime.getValue());
    }

    /* 赠送道具 */
    void giveProp() {
        // 赠送道具整项不列：弹窗轮任何选择都不触发
        if (!ExecContext.isUnlistedAllowed()) {
            return;
        }
        Set<String> set = host.whoYouWantToGiveTo.getValue();
        // 没选好友等于关着，不记；选了才包配置项
        if (set.isEmpty()) {
            return;
        }
        Log.configItem("赠送道具", "whoYouWantToGiveTo", () -> {
            for (String userId : set) {
                if (UserIdMap.getCurrentUid() == null || Objects.equals(UserIdMap.getCurrentUid(), userId)) {
                    continue;
                }
                giveProp(userId);
                return;
            }
            Log.reportTask("赠送::好友", Log.Bucket.SKIPPED);
        });
    }

    private void giveProp(String targetUserId) {
        int given = 0;
        int loopCount = 0;
        int failed = 0;
        try {
            do {
                if (++loopCount > 50) {
                    ForestLog.task("赠送::上限", "赠送道具", Log.Bucket.PENDING,
                            "已达本轮上限50次，停轮");
                    break;
                }
                try {
                    JSONObject jo = new JSONObject(AntForestRpcCall.queryPropList(true));
                    if (!ForestLog.resultCodeOk(jo)) {
                        ForestLog.fail("赠送::可送道具查询", "赠送道具查询",
                                "赠送道具 · 可送道具查询", "queryPropList", jo,
                                "本轮不赠送道具", ForestLog.expectedBusiness(jo),
                                "好友=" + UserIdMap.getMaskName(targetUserId));
                        return;
                    }
                    JSONArray forestPropVOList = jo.optJSONArray("forestPropVOList");
                    if (forestPropVOList != null && forestPropVOList.length() > 0) {
                        jo = forestPropVOList.getJSONObject(0);
                        String giveConfigId = jo.getJSONObject("giveConfigVO").getString("giveConfigId");
                        int holdsNum = jo.optInt("holdsNum", 0);
                        String propName = jo.getJSONObject("propConfigVO").getString("propName");
                        String propId = jo.getJSONArray("propIdList").getString(0);
                        jo = new JSONObject(AntForestRpcCall.giveProp(giveConfigId, propId, targetUserId));
                        if (ForestLog.resultCodeOk(jo)) {
                            given++;
                            ForestLog.runtime("赠送道具🎭[" + UserIdMap.getMaskName(targetUserId) + "]#" + propName);
                            Log.addSpending(propName + "个", 1);
                            if (holdsNum > 1 || forestPropVOList.length() > 1) {
                                continue;
                            }
                        } else {
                            failed++;
                            ForestLog.diagnose("赠送道具 · 赠送", "giveProp", jo,
                                    "本件道具赠送失败", ForestLog.expectedBusiness(jo),
                                    "好友=" + UserIdMap.getMaskName(targetUserId)
                                            + "；道具=" + propName);
                        }
                    } else if (Log.currentScopeEmpty()) {
                        // 查到了、确实没有可送的道具
                        Log.reportTask("赠送::无可送道具", Log.Bucket.SKIPPED);
                    }
                } finally {
                    TimeUtil.sleep(1500);
                }
                break;
            } while (true);
            if (given + failed > 0) {
                // 逐件赠送明细只进运行，整项合并一个内部任务
                ForestLog.task("赠送道具", "赠送道具🎭给[" + UserIdMap.getMaskName(targetUserId) + "]",
                        given > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                        "赠出" + given + "件" + (failed > 0 ? "，失败" + failed + "件" : ""));
            }
        } catch (Throwable th) {
            Log.err(TAG, "giveProp err:", th);
            if (given + failed > 0) {
                ForestLog.task("赠送道具", "赠送道具🎭给["
                                + UserIdMap.getMaskName(targetUserId) + "]",
                        given > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                        "赠出" + given + "件" + (failed > 0 ? "，失败" + failed + "件" : ""));
            }
            ForestLog.task("赠送::异常", "赠送道具", Log.Bucket.FAILED,
                    "异常，详情见异常日志");
        }
    }

    /**
     * 绿色行动
     */
    int forFriendCollectEnergy(String targetUserId, long bubbleId) {
        int helped = 0;
        try {
            String s = AntForestRpcCall.forFriendCollectEnergy(targetUserId, bubbleId);
            JSONObject jo = new JSONObject(s);
            if ("SUCCESS".equals(jo.getString("resultCode"))) {
                JSONArray jaBubbles = jo.getJSONArray("bubbles");
                for (int i = 0; i < jaBubbles.length(); i++) {
                    jo = jaBubbles.getJSONObject(i);
                    helped += jo.getInt("collectedEnergy");
                }
                if (helped > 0) {
                    ForestLog.runtime("帮收能量🧺[" + UserIdMap.getMaskName(targetUserId) + "]#" + helped + "g");
                    host.totalHelpCollected += helped;
                    Statistics.addData(Statistics.DataType.HELPED, helped);
                } else {
                    ForestLog.runtime("帮[" + UserIdMap.getMaskName(targetUserId) + "]收取失败（服务端未确认到账量）");
                }
            } else {
                ForestLog.diagnose("帮收能量 · 收取", "forFriendCollectEnergy", jo,
                        "本次帮收失败", ForestLog.expectedBusiness(jo),
                        "好友=" + UserIdMap.getMaskName(targetUserId));
            }
        } catch (Throwable t) {
            Log.err(TAG, "forFriendCollectEnergy err:", t);
        }
        return helped;
    }

    static JSONArray getForestPropVOList() {
        lastPropListQueryFailed = false;
        JSONArray forestPropVOList = new JSONArray();
        try {
            String nextCursor = "";
            for (int page = 0; page < 10; page++) {
                JSONObject jo = new JSONObject(AntForestRpcCall.queryPropList(false, nextCursor));
                if (!ForestLog.resultCodeOk(jo)) {
                    ForestLog.diagnose("背包查询", "queryPropList", jo,
                            "背包按未查到处理", ForestLog.expectedBusiness(jo),
                            "阶段=背包查询");
                    lastPropListQueryFailed = true;
                    break;
                }
                JSONArray propList = jo.optJSONArray("forestPropVOList");
                if (propList == null || propList.length() == 0) break;
                for (int i = 0; i < propList.length(); i++) forestPropVOList.put(propList.get(i));
                if (!jo.optBoolean("hasMore", false)) break;
                String cursor = jo.optString("nextCursor", "");
                if (cursor.isEmpty() || cursor.equals(nextCursor)) break;
                nextCursor = cursor;
                TimeUtil.sleep(300);
            }
        } catch (Throwable th) {
            Log.err(TAG, "getForestPropVOList err:", th);
            lastPropListQueryFailed = true;
        }
        return forestPropVOList;
    }

    // 获取道具组全部道具
    static List<JSONObject> getPropGroup(JSONArray forestPropVOList, String propGroup) {
        List<JSONObject> list = new ArrayList<>();
        try {
            for (int i = 0; i < forestPropVOList.length(); i++) {
                JSONObject forestPropVO = forestPropVOList.getJSONObject(i);
                if (forestPropVO.getString("propGroup").equals(propGroup)) {
                    list.add(forestPropVO);
                }
            }
            Collections.sort(list, new Comparator<JSONObject>() {
                @Override
                public int compare(JSONObject jsonObject1, JSONObject jsonObject2) {
                    try {
                        int durationTime1 = jsonObject1.getJSONObject("propConfigVO").getInt("durationTime");
                        int durationTime2 = jsonObject2.getJSONObject("propConfigVO").getInt("durationTime");
                        boolean hasExpireTime1 = jsonObject1.has("recentExpireTime");
                        boolean hasExpireTime2 = jsonObject2.has("recentExpireTime");
                        if (hasExpireTime1 && hasExpireTime2) {
                            long endTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(durationTime1);
                            long recentExpireTime = jsonObject2.getLong("recentExpireTime");
                            if (endTime < recentExpireTime) {
                                return -1;
                            } else {
                                return durationTime2 - durationTime1;
                            }
                        } else if (!hasExpireTime1 && !hasExpireTime2) {
                            return durationTime1 - durationTime2;
                        } else {
                            return hasExpireTime1 ? -1 : 1;
                        }
                    } catch (JSONException e) {
                        throw new RuntimeException(e);
                    }
                }
            });
        } catch (Throwable th) {
            Log.err(TAG, "getPropGroup err:", th);
        }
        return list;
    }

    /** 背包道具字段：propGroup/propType/holdsNum/propIdList[]/propConfigVO[propName] */
    private static JSONObject getForestPropVO(JSONArray forestPropVOList, String propType) {
        try {
            for (int i = 0; i < forestPropVOList.length(); i++) {
                JSONObject forestPropVO = forestPropVOList.getJSONObject(i);
                if (forestPropVO.getString("propType").equals(propType)) {
                    return forestPropVO;
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "getForestPropVO err:", th);
        }
        return null;
    }

    /** 使用背包道具（字段同 {@link #getForestPropVO}） */
    static Boolean consumeProp(JSONObject prop) {
        try {
            // 使用道具
            String propId = prop.getJSONArray("propIdList").getString(0);
            String propType = prop.getString("propType");
            String propGroup = prop.getString("propGroup");
            String propName = prop.getJSONObject("propConfigVO").getString("propName");
            return consumeProp(propGroup, propId, propType, propName);
        } catch (Throwable th) {
            Log.err(TAG, "consumeProp err:", th);
        }
        return false;
    }

    private static Boolean consumeProp(String propGroup, String propId, String propType, String propName) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.consumeProp(propGroup, propId, propType));
            if (ForestLog.resultCodeOk(jo)) {
                ForestLog.result("使用道具🎭[" + propName + "]");
                return true;
            }
            ForestLog.diagnose("使用道具", "consumeProp", jo,
                    "本张卡使用失败", ForestLog.expectedBusiness(jo), "道具=" + propName);
        } catch (Throwable th) {
            Log.err(TAG, "consumeProp err:", th);
        }
        return false;
    }
}
