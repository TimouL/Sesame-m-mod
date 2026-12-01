package io.github.aw1y2z.sesame.util.idMap;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.aw1y2z.sesame.util.FileUtil;

/**
 * 芝麻树可兑换商品映射：prizeId → "displayName|prizeStatus|campId"。
 * <p>库存状态由任务进程每轮从芝麻树首页 availablePrizeList 刷新
 * （见 AntSesameCredit.runSesameTree），设置页的选择列表与标题摘要据此读库存徽标与商品名。
 * <p>种子是 2026-12-01 分身抓包的首页快照（15 个），首轮跑起来之前列表就有内容；
 * 首页刷新后以服务端最新数据为准（整表替换）。displayName 不含 '|'（15 个实测名均无）。
 */
public class SesameTreePrizeMap {

    private static final StringMapStore STORE = new StringMapStore(ignoredUserId -> FileUtil.getSesameTreePrizeMapFile());

    /** 种子：2026-12-01 分身首页 availablePrizeList（displayName|prizeStatus|campId）。 */
    public static final Map<String, String> SEED = new LinkedHashMap<>();

    static {
        SEED.put("PZ1942853211", "洁丽雅压缩毛巾*20粒|AVAILABLE|CP1011296861");
        SEED.put("PZ1342808429", "牙博士牙膏|AVAILABLE|CP1811262503");
        SEED.put("PZ1749758547", "8元芝麻树红包奖品|OTHER|CP1016087956");
        SEED.put("PZ1244166794", "清风手帕纸*10包|OTHER|CP1611296858");
        SEED.put("PZ1342852827", "立白洗衣液3袋|OTHER|CP1411296604");
        SEED.put("PZ1942618803", "4元芝麻树满减券|OTHER|CP1211077419");
        SEED.put("PZ1636544188", "清风抽纸*4包|OTHER|CP182833680");
        SEED.put("PZ1536544198", "立白洗衣液100g*3袋|OTHER|CP172833850");
        SEED.put("PZ1136574347", "鸭掌木|OTHER|CP142843695");
        SEED.put("PZ1936574471", "芝麻租赁定制编制袋|OTHER|CP182843349");
        SEED.put("PZ1941665131", "4元芝麻树满减券|OTHER|CP139790869");
        SEED.put("PZ1337177690", "多功能收纳挂袋赠香片|OTHER|CP194036576");
        SEED.put("PZ1937181830", "折叠收纳包赠香片|OTHER|CP174033970");
        SEED.put("PZ1350310501", "定制编制袋|NO_BUDGET|CP1116334560");
        SEED.put("PZ1650409690", "鸭掌木|NO_BUDGET|CP1816334953");
    }

    public static Map<String, String> getMap() {
        return STORE.getMap();
    }

    public static String get(String key) {
        return STORE.get(key);
    }

    public static void add(String key, String value) {
        STORE.add(key, value);
    }

    public static void remove(String key) {
        STORE.remove(key);
    }

    public static void load() {
        STORE.load(null);
    }

    public static boolean save() {
        return STORE.save(null);
    }

    public static void clear() {
        STORE.clear();
    }

    /** 排序权重：有库存最前，其他居中，缺货最后。 */
    public static int statusRank(String status) {
        if ("AVAILABLE".equals(status)) {
            return 0;
        }
        if ("NO_BUDGET".equals(status)) {
            return 2;
        }
        return 1;
    }

    public static String cleanName(String value) {
        if (value == null) {
            return "";
        }
        int i = value.indexOf('|');
        return i < 0 ? value : value.substring(0, i);
    }

    public static String statusOf(String value) {
        if (value == null) {
            return "OTHER";
        }
        int first = value.indexOf('|');
        if (first < 0) {
            return "OTHER";
        }
        int second = value.indexOf('|', first + 1);
        return second < 0 ? value.substring(first + 1) : value.substring(first + 1, second);
    }

    public static String campIdOf(String value) {
        if (value == null) {
            return "";
        }
        int first = value.indexOf('|');
        if (first < 0) {
            return "";
        }
        int second = value.indexOf('|', first + 1);
        return second < 0 ? "" : value.substring(second + 1);
    }

    /** campId：先读磁盘映射，没有再读种子，都没有返回空串。 */
    public static String campId(String prizeId) {
        String v = get(prizeId);
        if (v == null || v.isEmpty()) {
            v = SEED.get(prizeId);
        }
        if (v == null || v.isEmpty()) {
            return "";
        }
        return campIdOf(v);
    }

    /** 商品名：先读磁盘映射，没有再读种子，都没有返回 prizeId 本身。 */
    public static String displayName(String prizeId) {
        String v = get(prizeId);
        if (v == null || v.isEmpty()) {
            v = SEED.get(prizeId);
        }
        if (v == null || v.isEmpty()) {
            return prizeId;
        }
        return cleanName(v);
    }

    /** 库存状态：先读磁盘映射，没有再读种子，都没有按 OTHER。 */
    public static String prizeStatus(String prizeId) {
        String v = get(prizeId);
        if (v == null || v.isEmpty()) {
            v = SEED.get(prizeId);
        }
        if (v == null || v.isEmpty()) {
            return "OTHER";
        }
        return statusOf(v);
    }

    /** campId → prizeId（任务条目只带 campId 时的精确匹配用；映射与种子都查）。 */
    public static String prizeIdForCampId(String campId) {
        if (campId == null || campId.isEmpty()) {
            return "";
        }
        Map<String, String> map = getMap();
        if (map != null) {
            for (Map.Entry<String, String> e : map.entrySet()) {
                if (campId.equals(campIdOf(e.getValue()))) {
                    return e.getKey();
                }
            }
        }
        for (Map.Entry<String, String> e : SEED.entrySet()) {
            if (campId.equals(campIdOf(e.getValue()))) {
                return e.getKey();
            }
        }
        return "";
    }
}
