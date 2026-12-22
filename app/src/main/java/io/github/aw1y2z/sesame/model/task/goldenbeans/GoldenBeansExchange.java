package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 金豆兑换处理：两个入口共用 {@code goldenbean.manureExchange}，农场入口消耗肥料、炼金入口消耗芝麻粒。
 * <p>
 * 请求参数 {@code exchangeBeanAmount} 是希望换到的金豆数（不是消耗量），实际到账以 {@code beanDelta} 为准；
 * 兑换量 = min(服务端可兑换额度, 配置的单日上限剩余)，上限 0 表示不限。
 */
public final class GoldenBeansExchange {

    /** 当日肥料换豆已获得的金豆数（与芝麻粒路径语义对齐；农场入口费:豆=1:1） */
    private static final String FLAG_MANURE_AMOUNT = "goldenBeans::manureExchangeBeanAmount";
    /** 当日芝麻粒换豆已获得的金豆数 */
    private static final String FLAG_SESAME_BEAN_AMOUNT = "goldenBeans::sesameExchangeBeanAmount";

    private GoldenBeansExchange() {
    }

    /**
     * 肥料换豆（农场入口）。
     *
     * @param dailyLimit 单日消耗肥料上限，0 表示不限
     */
    public static void exchangeManure(int interval, int dailyLimit) {
        boolean exchanged = false;
        int exchangedBeans = 0;
        try {
            JSONObject indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.home());
            if (!GoldenBeansSupport.ok(indexJo)) {
                GoldenBeansLog.fail("肥料换豆", "肥料换豆", "肥料换豆 · 资格查询",
                        "goldenbean.home", indexJo, "本轮不换，下轮再试", "");
                return;
            }
            JSONObject info = indexJo.optJSONObject("manureExchangeInfo");
            if (info == null) {
                GoldenBeansLog.failRaw("肥料换豆", "肥料换豆", "肥料换豆 · 资格查询",
                        "goldenbean.home", "MISSING_MANURE_EXCHANGE_INFO",
                        "响应缺少兑换信息", indexJo, "本轮不换，下轮再试", "");
                return;
            }
            boolean farmOpened = info.optBoolean("farmOpened", false);
            boolean pageOpened = info.optBoolean("pageOpened", false);
            boolean taobaoBinding = info.optBoolean("taobaoBinding", false);
            int currentManure = info.optInt("currentManure", 0);
            int effectiveExchangeManure = info.optInt("effectiveExchangeManure", 0);
            int minExchangeAmount = info.optInt("minExchangeAmount", 0);
            int remainQuota = info.optInt("remainQuota", 0);
            // 农场入口费:豆汇率，当前为1:1；显式乘入与芝麻粒路径保持一致
            int beanReward = info.optInt("beanReward", 1);

            if (!farmOpened || !pageOpened || !taobaoBinding) {
                GoldenBeansLog.task("肥料换豆", Log.Bucket.SKIPPED,
                        "资格未满足（农场已开通=" + farmOpened + "、页面已开通=" + pageOpened
                                + "、淘宝已绑定=" + taobaoBinding + "）");
                return;
            }
            if (minExchangeAmount <= 0) {
                GoldenBeansLog.failRaw("肥料换豆", "肥料换豆", "肥料换豆 · 资格查询",
                        "goldenbean.home", "INVALID_MIN_EXCHANGE_AMOUNT",
                        "最低兑换量无效", indexJo, "本轮不换，下轮再试",
                        "minExchangeAmount=" + minExchangeAmount);
                return;
            }

            int exchangedToday = Status.getIntFlagToday(FLAG_MANURE_AMOUNT);
            // 服务端可兑换金豆：(当前肥料 / 有效可兑换量) × beanReward / 剩余额度 三者最小值，再按用户上限收敛
            // beanReward=1(1:1)，此处显式乘入以与芝麻粒路径对齐，后续汇率变化时无需改调用方
            long serverLimitLong = Math.min((long) remainQuota,
                    Math.min((long) currentManure * beanReward, (long) effectiveExchangeManure * beanReward));
            long userRemaining = dailyLimit > 0
                    ? (long) Math.max(dailyLimit - exchangedToday, 0) : Long.MAX_VALUE;
            long availableLong = Math.max(Math.min(serverLimitLong, userRemaining), 0);
            int reserved = (int) Math.min(availableLong, Integer.MAX_VALUE);
            if (reserved <= 0) {
                GoldenBeansLog.task("肥料换豆", Log.Bucket.SKIPPED, "可兑换额度不足");
                return;
            }
            if (reserved < minExchangeAmount) {
                GoldenBeansLog.task("肥料换豆", Log.Bucket.SKIPPED,
                        "可兑换" + reserved + "豆低于服务端最低" + minExchangeAmount + "豆，本轮不换");
                return;
            }

            GoldenBeansSupport.pause(interval);
            JSONObject exchangeResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.exchangeBean(reserved));
            if (!GoldenBeansSupport.ok(exchangeResponse)) {
                GoldenBeansLog.fail("肥料换豆", "肥料换豆", "肥料换豆 · 兑换请求",
                        "goldenbean.manureExchange", exchangeResponse,
                        "本轮未换成，下轮再试", "请求豆数=" + reserved);
                return;
            }
            int beanDelta = exchangeResponse.optInt("beanDelta", 0);
            if (beanDelta <= 0) {
                GoldenBeansLog.failRaw("肥料换豆", "肥料换豆", "肥料换豆 · 兑换请求",
                        "goldenbean.manureExchange", "MISSING_BEAN_DELTA",
                        "响应缺少有效到账信息，不记录额度", exchangeResponse,
                        "到账未确认，不记收益与额度，下轮再试", "请求豆数=" + reserved);
                return;
            }
            exchanged = true;
            exchangedBeans = beanDelta;
            GoldenBeansLog.task("肥料换豆", Log.Bucket.SUCCESS,
                    "请求" + reserved + "豆，消耗" + exchangeResponse.optInt("manureCost", -1)
                            + "肥料，获得" + beanDelta + "豆");
            Log.addReward("金豆", beanDelta);
            Log.addSpending("肥料g", Math.max(exchangeResponse.optInt("manureCost", 0), 0));
            Status.setIntFlagToday(FLAG_MANURE_AMOUNT, exchangedToday + beanDelta);
            GoldenBeansSupport.pause(interval);
            goldenbeansRpcCall.pull("JAR_INFO", "EXCHANGE_MANURE", "TASK_LIST");
        } catch (Throwable th) {
            if (exchanged) {
                // 豆已到账并定论，收尾同步异常只进运行+异常，不改定论
                GoldenBeansLog.runtime("肥料换豆已获得" + exchangedBeans + "豆，收尾同步异常（"
                        + th.getClass().getSimpleName() + "）");
            } else {
                GoldenBeansLog.task("肥料换豆", Log.Bucket.FAILED,
                        "换豆异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            }
            Log.err(GoldenBeansSupport.TAG, "肥料换豆 err:", th);
        }
    }

    /**
     * 芝麻粒换豆（芝麻炼金入口）。
     *
     * @param dailyBeanLimit 单日可兑换金豆数上限，0 表示不限
     * @param reserveZml 剩余芝麻粒下限（粒），0 表示不限：只兑超出下限的部分（照 gr sesameAlchemyReserveZml，
     *                   取数位置与 gr 一致：manureExchangeInfo.currentManure 即当前剩余芝麻粒）
     */
    public static void exchangeSesame(int interval, int dailyBeanLimit, int reserveZml) {
        boolean exchanged = false;
        int exchangedBeans = 0;
        int exchangedCost = -1;
        int requestedBeans = 0;
        try {
            JSONObject indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.homeOf(
                    GoldenBeansEntry.ALCHEMY.bizType, GoldenBeansEntry.ALCHEMY.source));
            if (!GoldenBeansSupport.ok(indexJo)) {
                GoldenBeansLog.fail("芝麻粒换豆", "芝麻粒换豆", "芝麻粒换豆 · 资格查询",
                        "goldenbean.home(ZHIMA)", indexJo, "本轮不换，下轮再试", "");
                return;
            }
            JSONObject info = indexJo.optJSONObject("manureExchangeInfo");
            if (info == null) {
                GoldenBeansLog.failRaw("芝麻粒换豆", "芝麻粒换豆", "芝麻粒换豆 · 资格查询",
                        "goldenbean.home(ZHIMA)", "MISSING_MANURE_EXCHANGE_INFO",
                        "响应缺少兑换信息", indexJo, "本轮不换，下轮再试", "");
                return;
            }
            boolean pageOpened = info.optBoolean("pageOpened", false);
            int beanReward = info.optInt("beanReward", 0);
            int currentManure = info.optInt("currentManure", 0);
            int effectiveExchangeManure = info.optInt("effectiveExchangeManure", 0);
            int minExchangeAmount = info.optInt("minExchangeAmount", 0);
            int remainQuota = info.optInt("remainQuota", 0);
            int exchangedToday = Status.getIntFlagToday(FLAG_SESAME_BEAN_AMOUNT);

            // 剩余芝麻粒下限（0=不限制）：只兑超出下限的部分；剩余不到下限时本轮不换
            if (reserveZml < 0) {
                reserveZml = 0;
            }
            long reserveLimit = Long.MAX_VALUE;
            if (reserveZml > 0) {
                int maxGrain = currentManure - reserveZml;
                if (maxGrain <= 0) {
                    GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.SKIPPED,
                            "剩余芝麻粒" + currentManure + "未超下限" + reserveZml + "，本轮不换");
                    return;
                }
                reserveLimit = (long) maxGrain * beanReward;
            }

            // 服务端可兑换金豆：剩余额度 / 当前芝麻粒可换 / 有效芝麻粒可换 / 剩余下限可换 四者最小值，再按用户上限收敛
            long serverLimit = Math.min((long) remainQuota,
                    Math.min((long) currentManure * beanReward, (long) effectiveExchangeManure * beanReward));
            serverLimit = Math.min(serverLimit, reserveLimit);
            long userRemaining = dailyBeanLimit > 0
                    ? Math.max(dailyBeanLimit - exchangedToday, 0) : Long.MAX_VALUE;
            long available = Math.max(Math.min(serverLimit, userRemaining), 0);

            // 资格快照（芝麻粒/额度/单日上限等）每轮恒定，属诊断数据；不单独打，
            // 真正兑换成功时才由下方「金豆芝麻粒换豆🎖️…」报告结果
            if (!pageOpened || beanReward <= 0 || minExchangeAmount <= 0) {
                GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.SKIPPED,
                        "服务端资格未满足（页面已开通=" + pageOpened + "、每粒换豆=" + beanReward
                                + "、最低兑换=" + minExchangeAmount + "）");
                return;
            }
            if (available < minExchangeAmount) {
                GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.SKIPPED,
                        "可兑换" + available + "豆低于服务端最低" + minExchangeAmount + "豆，本轮不换");
                return;
            }

            int exchangeBeanAmount = (int) Math.min(available, Integer.MAX_VALUE);
            requestedBeans = exchangeBeanAmount;
            GoldenBeansSupport.pause(interval);
            JSONObject exchangeResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.exchangeBeanOf(
                    GoldenBeansEntry.ALCHEMY.bizType, GoldenBeansEntry.ALCHEMY.source, exchangeBeanAmount));
            if (!GoldenBeansSupport.ok(exchangeResponse)) {
                GoldenBeansLog.fail("芝麻粒换豆", "芝麻粒换豆", "芝麻粒换豆 · 兑换请求",
                        "goldenbean.manureExchange(ZHIMA)", exchangeResponse,
                        "本轮未换成，下轮再试", "请求豆数=" + exchangeBeanAmount);
                return;
            }
            int beanDelta = exchangeResponse.optInt("beanDelta", 0);
            if (beanDelta <= 0) {
                GoldenBeansLog.failRaw("芝麻粒换豆", "芝麻粒换豆", "芝麻粒换豆 · 兑换请求",
                        "goldenbean.manureExchange(ZHIMA)", "MISSING_BEAN_DELTA",
                        "响应缺少有效到账信息，不记录额度", exchangeResponse,
                        "到账未确认，不记收益与额度，下轮再试", "请求豆数=" + exchangeBeanAmount);
                return;
            }
            exchanged = true;
            exchangedBeans = beanDelta;
            exchangedCost = exchangeResponse.optInt("manureCost", -1);
            // 豆已换出：先记当日额度再回查。原先放在回查之后，回查失败即不记额度 → 会重复换豆/超单日上限
            Status.setIntFlagToday(FLAG_SESAME_BEAN_AMOUNT, exchangedToday + beanDelta);
            // 到账以 beanDelta 为准，回查失败也不影响这笔已成；定论行等回查后合并出
            Log.reportTask("芝麻粒换豆", true);
            Log.addReward("金豆", beanDelta);
            Log.addSpending("芝麻粒", Math.max(exchangeResponse.optInt("manureCost", 0), 0));

            GoldenBeansSupport.pause(interval);
            JSONObject syncResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    GoldenBeansEntry.ALCHEMY.bizType, GoldenBeansEntry.ALCHEMY.source,
                    "JAR_INFO", "EXCHANGE_MANURE", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncResponse)) {
                // 豆已到账、回查没确认：同一本体键部分完成，不拆回查辅助键
                String detail = "部分完成：已请求" + exchangeBeanAmount + "豆，消耗"
                        + exchangedCost + "芝麻粒，获得" + beanDelta + "豆；回查失败："
                        + GoldenBeansSupport.describe(syncResponse);
                if (GoldenBeansLog.expected(syncResponse)) {
                    Log.reportTask("芝麻粒换豆", Log.Bucket.FAILED);
                } else {
                    GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.FAILED, detail);
                }
                GoldenBeansLog.diagnose("芝麻粒换豆 · 回查",
                        "goldenbean.pull(ZHIMA,JAR_INFO,EXCHANGE_MANURE,TASK_LIST)",
                        syncResponse, "豆已到账记收益与额度，回查下轮再确认",
                        GoldenBeansLog.expected(syncResponse), "请求豆数=" + exchangeBeanAmount);
                return;
            }
            JSONObject afterInfo = syncResponse.optJSONObject("manureExchangeInfo");
            GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.SUCCESS,
                    "请求" + exchangeBeanAmount + "豆，消耗" + exchangedCost
                            + "芝麻粒，获得" + beanDelta + "豆，剩余芝麻粒"
                            + (afterInfo != null ? afterInfo.optInt("currentManure", -1) : -1));
        } catch (Throwable th) {
            if (exchanged) {
                GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.PARTIAL,
                        "部分完成：已请求" + requestedBeans + "豆，获得" + exchangedBeans
                                + "豆；回查异常（" + th.getClass().getSimpleName() + "）");
            } else {
                GoldenBeansLog.task("芝麻粒换豆", Log.Bucket.FAILED,
                        "换豆异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            }
            Log.err(GoldenBeansSupport.TAG, "芝麻粒换豆 err:", th);
        }
    }
}
