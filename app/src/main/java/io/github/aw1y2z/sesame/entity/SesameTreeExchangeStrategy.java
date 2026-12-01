package io.github.aw1y2z.sesame.entity;

import java.util.ArrayList;
import java.util.List;

/**
 * 芝麻树自动兑换缺货策略（单选，静态 3 项）。
 * <p>树满 8 级、首选商品没库存时的处理：仅通知等用户决策（默认）、自动换下一个有库存的、跳过本轮。
 */
public class SesameTreeExchangeStrategy extends IdAndName {

    public static final String NOTIFY = "notify";
    public static final String NEXT = "next";
    public static final String SKIP = "skip";

    public SesameTreeExchangeStrategy(String i, String n) {
        id = i;
        name = n;
    }

    public static List<SesameTreeExchangeStrategy> getList() {
        List<SesameTreeExchangeStrategy> list = new ArrayList<>();
        list.add(new SesameTreeExchangeStrategy(NOTIFY, "仅通知，等用户决策"));
        list.add(new SesameTreeExchangeStrategy(NEXT, "自动换下一个有库存的"));
        list.add(new SesameTreeExchangeStrategy(SKIP, "跳过本轮"));
        return list;
    }

    public static String labelOf(String value) {
        if (NEXT.equals(value)) {
            return "自动换下一个有库存的";
        }
        if (SKIP.equals(value)) {
            return "跳过本轮";
        }
        return "仅通知，等用户决策";
    }

    /** 标题栏摘要里的短版策略文案。 */
    public static String shortLabelOf(String value) {
        if (NEXT.equals(value)) {
            return "自动换下一个";
        }
        if (SKIP.equals(value)) {
            return "跳过本轮";
        }
        return "仅通知";
    }
}
