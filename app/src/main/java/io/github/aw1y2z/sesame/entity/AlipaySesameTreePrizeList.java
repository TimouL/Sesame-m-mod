package io.github.aw1y2z.sesame.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import io.github.aw1y2z.sesame.util.idMap.SesameTreePrizeMap;

/**
 * 芝麻树自动兑换商品候选项（SelectModelField 供应商）。
 * <p>来源：任务进程每轮从首页 availablePrizeList 刷新进 SesameTreePrizeMap；
 * 映射为空时用 2026-12-01 抓包种子。排序：有库存 → 其他 → 缺货。
 * 名称后挂库存徽标（有库存/缺货/其他），与黑名单列表的“（手动）”标注同款做法。
 * <p>不做静态缓存：库存状态每轮都可能变，15 个条目重建成本可忽略。
 */
public class AlipaySesameTreePrizeList extends IdAndName {

    public AlipaySesameTreePrizeList(String i, String n) {
        id = i;
        name = n;
    }

    public static List<AlipaySesameTreePrizeList> getList() {
        Map<String, String> map = SesameTreePrizeMap.getMap();
        if (map == null || map.isEmpty()) {
            map = SesameTreePrizeMap.SEED;
        }
        List<Map.Entry<String, String>> entries = new ArrayList<>(map.entrySet());
        entries.sort(Comparator.comparingInt(e -> SesameTreePrizeMap.statusRank(SesameTreePrizeMap.statusOf(e.getValue()))));
        List<AlipaySesameTreePrizeList> list = new ArrayList<>();
        for (Map.Entry<String, String> entry : entries) {
            String prizeId = entry.getKey();
            String value = entry.getValue();
            String name = SesameTreePrizeMap.cleanName(value);
            String status = SesameTreePrizeMap.statusOf(value);
            String suffix;
            if ("AVAILABLE".equals(status)) {
                suffix = "（有库存）";
            } else if ("NO_BUDGET".equals(status)) {
                suffix = "（缺货）";
            } else {
                suffix = "（其他）";
            }
            list.add(new AlipaySesameTreePrizeList(prizeId, name + suffix));
        }
        return list;
    }
}
