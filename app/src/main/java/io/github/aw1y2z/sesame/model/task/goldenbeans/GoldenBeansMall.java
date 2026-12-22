package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

import io.github.aw1y2z.sesame.entity.AlipayGoldenBeansMallItem;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.idMap.GoldenBeansMallItemMap;

/**
 * 金豆商城（芭芭农场金豆罐兑换页）的权益兑换。
 * <p>
 * 纯金豆判据：多数商品带 {@code moneyPrice}（0.01 元附加费），纯金豆商品没有该字段。
 * 所需罐数 = {@code price.cent} / 100，余额取主页 {@code jarInfo.jarCount}。
 * 兑换按 {@code itemInfoVOList[].skuModelList[]} 的 spuId + skuId 提交。
 */
public final class GoldenBeansMall {

    /** 候选同步的当日标记：可兑状态每天变化，无需每轮重扫 */
    private static final String FLAG_CATALOGUE = "goldenBeans::mallCatalogue";
    /** 每日兑换次数标记前缀（按商品名） */
    private static final String FLAG_EXCHANGE_PREFIX = "goldenBeans::mallExchange::";
    /** 单轮兑换次数封顶，防止勾选过多时连续下单 */
    private static final int MAX_EXCHANGE_PER_RUN = 5;
    private static final int PAGE_SIZE = 20;

    private GoldenBeansMall() {
    }

    /** 同步候选并兑换已勾选的商品；列表无条件同步，兑换受开关控制 */
    public static boolean run(int interval, Map<String, Integer> selected, boolean exchangeEnabled) {
        if (!exchangeEnabled) {
            // 目录同步只是给配置页备候选，不算配置项任务
            return runInternal(interval, selected, false);
        }
        boolean[] result = {false};
        Log.configItem("金豆商城兑换", "goldenBeansMallExchange",
                () -> result[0] = runInternal(interval, selected, true));
        return result[0];
    }

    private static boolean runInternal(int interval, Map<String, Integer> selected, boolean exchangeEnabled) {
        int exchanged = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        try {
            JSONArray items = fetchItems(interval, exchangeEnabled);
            if (items == null) {
                // 查询失败定论已在 fetchItems 按本体键出（开关关时不记行）；不拆查询辅助键
                return false;
            }
            int added = syncCatalogue(items, exchangeEnabled);
            if (!exchangeEnabled) {
                return true;
            }
            if (selected == null || selected.isEmpty()) {
                GoldenBeansLog.task("金豆商城兑换", Log.Bucket.SKIPPED, "未勾选可兑商品");
                return true;
            }
            for (int i = 0; i < items.length() && exchanged < MAX_EXCHANGE_PER_RUN; i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String name = item.optString("spuName", "");
                if (name.isEmpty() || !selected.containsKey(name)) {
                    continue;
                }
                seen.add(name);
                if (exchange(interval, item, selected.get(name))) {
                    exchanged++;
                }
            }
            for (String name : selected.keySet()) {
                if (!seen.contains(name)) {
                    // 勾了但本轮目录里没有（或单轮封顶没轮到）
                    Log.reportTask("金豆商城::" + name, Log.Bucket.SKIPPED);
                }
            }
            GoldenBeansLog.runtime("金豆商城本轮兑换" + exchanged + "项（过程汇总，逐项定论见上）");
            return true;
        } catch (Throwable th) {
            if (exchangeEnabled && seen.isEmpty()) {
                GoldenBeansLog.task("金豆商城兑换", Log.Bucket.FAILED,
                        "商城兑换异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            } else if (exchangeEnabled) {
                GoldenBeansLog.result("金豆商城兑换 失败：已处理" + seen.size()
                        + "项后异常（" + th.getClass().getSimpleName() + "），逐项定论见上");
            }
            Log.err(GoldenBeansSupport.TAG, "金豆商城 err:", th);
            return false;
        }
    }

    /** 拉取商城商品并摊平为兑换视图（每个 spu 只取第一个规格） */
    private static JSONArray fetchItems(int interval, boolean exchangeEnabled) throws Exception {
        GoldenBeansSupport.pause(interval);
        JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.mallItems(0, PAGE_SIZE));
        if (!GoldenBeansSupport.ok(jo)) {
            // 兑换开关关时目录同步查询照跑供配置页，但关着不记行、不计数
            if (exchangeEnabled) {
                GoldenBeansLog.fail("金豆商城兑换", "金豆商城兑换",
                        "金豆商城兑换 · 商品列表查询", "goldenbean.mallItems",
                        jo, "本轮不兑，下轮再试", "");
            }
            return null;
        }
        JSONArray itemList = jo.optJSONArray("itemInfoVOList");
        if (itemList == null) {
            if (exchangeEnabled) {
                GoldenBeansLog.failRaw("金豆商城兑换", "金豆商城兑换",
                        "金豆商城兑换 · 商品列表查询", "goldenbean.mallItems",
                        "MISSING_ITEM_LIST", "商品列表结构异常", jo,
                        "本轮不兑，下轮再试", "");
            }
            return null;
        }
        JSONArray result = new JSONArray();
        for (int i = 0; i < itemList.length(); i++) {
            JSONObject spu = itemList.optJSONObject(i);
            if (spu == null) {
                continue;
            }
            JSONArray skuList = spu.optJSONArray("skuModelList");
            if (skuList == null || skuList.length() == 0) {
                continue;
            }
            JSONObject sku = skuList.optJSONObject(0);
            if (sku == null) {
                continue;
            }
            JSONObject price = sku.optJSONObject("price");
            JSONObject moneyPrice = sku.optJSONObject("moneyPrice");
            JSONObject view = new JSONObject();
            view.put("spuName", spu.optString("spuName", ""));
            view.put("spuId", spu.optString("spuId", ""));
            view.put("skuId", sku.optString("skuId", ""));
            view.put("skuName", sku.optString("skuName", ""));
            view.put("cost", price != null ? price.optInt("cent", -1) / 100 : -1);
            view.put("needMoney", moneyPrice != null && moneyPrice.optInt("cent", 0) > 0);
            view.put("dayLeft", sku.optInt("userDayLeftAmount", -1));
            result.put(view);
        }
        return result;
    }

    /** 登记可兑商品为配置候选；用 spuName 作键，避免每日次数变化导致勾选失效 */
    private static int syncCatalogue(JSONArray items, boolean exchangeEnabled) {
        GoldenBeansMallItemMap.load();
        int added = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String name = item.optString("spuName", "");
            if (name.isEmpty() || GoldenBeansMallItemMap.get(name) != null) {
                continue;
            }
            GoldenBeansMallItemMap.add(name, name);
            added++;
        }
        if (added > 0 && GoldenBeansMallItemMap.save()) {
            AlipayGoldenBeansMallItem.clear();
            Status.flagToday(FLAG_CATALOGUE);
            if (exchangeEnabled) {
                GoldenBeansLog.runtime("金豆商城可兑列表同步新增" + added + "项（过程）");
            }
        }
        return added;
    }

    /**
     * 兑换单个商品：纯金豆与当日次数过滤 → 每日限次 → 罐余额预检 → canBuy → 订单回查。
     *
     * @param dailyLimit 该商品每日兑换次数，0 表示不限
     */
    private static boolean exchange(int interval, JSONObject item, int dailyLimit) throws Exception {
        String name = item.optString("spuName", "");
        String spuId = item.optString("spuId", "");
        String skuId = item.optString("skuId", "");
        int cost = item.optInt("cost", -1);
        int dayLeft = item.optInt("dayLeft", -1);
        String taskKey = "金豆商城::" + name;
        String display = "金豆商城[" + name + "]";
        if (spuId.isEmpty() || skuId.isEmpty()) {
            GoldenBeansLog.failRaw(taskKey, display, display + " · 兑换",
                    "goldenbean.mallExchange", "MISSING_SPU_OR_SKU",
                    "商品缺少兑换标识", item, "本轮不兑，下轮再试", "");
            return false;
        }
        if (item.optBoolean("needMoney", false)) {
            GoldenBeansLog.task(taskKey, display, Log.Bucket.SKIPPED, "需附加人民币，不兑");
            return false;
        }
        if (dayLeft == 0) {
            GoldenBeansLog.task(taskKey, display, Log.Bucket.SKIPPED, "今日已兑完");
            return false;
        }
        if (dailyLimit > 0) {
            int done = Status.getIntFlagToday(FLAG_EXCHANGE_PREFIX + name);
            if (done >= dailyLimit) {
                GoldenBeansLog.task(taskKey, display, Log.Bucket.SKIPPED,
                        "已达每日兑换次数" + done + "/" + dailyLimit);
                return false;
            }
        }
        if (cost > 0) {
            int jars = jarCount(interval);
            if (jars >= 0 && jars < cost) {
                GoldenBeansLog.task(taskKey, display, Log.Bucket.SKIPPED,
                        "金豆罐不足，需" + cost + "罐，余" + jars + "罐");
                return false;
            }
        }
        try {
            int before = orderCount(interval);
            GoldenBeansSupport.pause(interval);
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.mallExchange(spuId, skuId));
            if (!GoldenBeansSupport.ok(jo)) {
                GoldenBeansLog.fail(taskKey, display, display + " · 兑换请求",
                        "goldenbean.mallExchange", jo, "本轮未兑成，下轮再试",
                        "花费罐数=" + cost);
                return false;
            }
            // 成功体可能整体包在 data 下（本项目其它接口多为该形态），canBuy / orderNo 同层取值
            JSONObject data = jo.optJSONObject("data");
            boolean hasCanBuyAtRoot = jo.has("canBuy");
            boolean hasCanBuyInData = data != null && data.has("canBuy");
            boolean canBuy = hasCanBuyAtRoot ? jo.optBoolean("canBuy", false)
                    : (hasCanBuyInData && data.optBoolean("canBuy", false));
            if (!canBuy) {
                // 明确 canBuy=false 是条件不满足（跳过）；连字段都没给是响应结构问题（失败+诊断）
                if (hasCanBuyAtRoot || hasCanBuyInData) {
                    GoldenBeansLog.task(taskKey, display, Log.Bucket.SKIPPED,
                            "服务端判定不可兑");
                } else {
                    GoldenBeansLog.failRaw(taskKey, display, display + " · 兑换请求",
                            "goldenbean.mallExchange", "MISSING_CAN_BUY",
                            "响应未返回是否可兑字段", jo, "本轮不兑，下轮再试",
                            "花费罐数=" + cost);
                }
                return false;
            }
            // 订单列表只取首页 20 条：满页之后新订单不会让条数增加，原判定会把成功当失败，
            // 命中一次就再也不敢记次数。优先用响应里的订单号确认落单，没有才回退到前后条数对比
            String orderNo = jo.optString("orderNo", "");
            if (orderNo.isEmpty() && data != null) {
                orderNo = data.optString("orderNo", "");
            }
            if (orderNo.isEmpty()) {
                int after = orderCount(interval);
                if (after <= before) {
                    GoldenBeansLog.failRaw(taskKey, display, display + " · 订单回查",
                            "goldenbean.mallOrders", "ORDER_NOT_CONFIRMED",
                            "兑换未落单，订单数未增加（" + before + "→" + after + "）", jo,
                            "不记次数与花费，下轮再试", "花费罐数=" + cost);
                    return false;
                }
            }
            GoldenBeansLog.task(taskKey, display, Log.Bucket.SUCCESS,
                    "花费" + cost + "罐，订单已确认");
            // 罐数记花费；权益本身没有结构化面额，不猜收益
            Log.addSpending("金豆罐", Math.max(cost, 0));
            Status.setIntFlagToday(FLAG_EXCHANGE_PREFIX + name, Status.getIntFlagToday(FLAG_EXCHANGE_PREFIX + name) + 1);
            return true;
        } catch (Throwable th) {
            GoldenBeansLog.task(taskKey, display, Log.Bucket.FAILED,
                    "兑换异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, "金豆商城兑换 err:", th);
            return false;
        }
    }

    /** 商城订单条数；失败按 0 计，仅作兑换前后对比 */
    private static int orderCount(int interval) throws Exception {
        GoldenBeansSupport.pause(interval);
        JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.mallOrders(1, 20));
        if (!GoldenBeansSupport.ok(jo)) {
            return 0;
        }
        JSONArray orders = jo.optJSONArray("orderInfos");
        if (orders == null) {
            // 与兑换接口一致：订单列表也可能包在 data 下
            JSONObject data = jo.optJSONObject("data");
            orders = data != null ? data.optJSONArray("orderInfos") : null;
        }
        return orders != null ? orders.length() : 0;
    }

    /** 当前持有的金豆罐数；查询失败返回 -1 表示未知，此时不拦兑换 */
    private static int jarCount(int interval) throws Exception {
        GoldenBeansSupport.pause(interval);
        JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.home());
        if (!GoldenBeansSupport.ok(jo)) {
            return -1;
        }
        JSONObject jarInfo = GoldenBeansSupport.findObject(jo, "jarInfo");
        return jarInfo != null ? jarInfo.optInt("jarCount", -1) : -1;
    }
}