package io.github.aw1y2z.sesame.data;

import com.fasterxml.jackson.core.type.TypeReference;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 分组轮次轻量计数：设置页目录的「今日 N 轮 / 今日未执行」。
 *
 * <p>按账号归属、分账号存、按天：文件 {@code group_round_counts.json}（配置根目录，
 * 与 config_common.json 同级），结构 {@code {uid: {yyyy-MM-dd: {分组码: 次数}}}，
 * 只保留最近 7 天，写盘是整文件重写（文件很小：账号 × 天 × 分组）。
 *
 * <p>同一轮一个分组只记一次：ModelTask 每轮开始时递增轮次号（整轮与单分组执行都算
 * 新一轮），记数时按（轮次号，账号，分组）去重。模型起跑时记（mainRunnable），
 * 抢不到执行槽、开关关着的都不记。
 */
public final class GroupRoundCounter {

    private GroupRoundCounter() {
    }

    private static final String FILE_NAME = "group_round_counts.json";
    private static final int KEEP_DAYS = 7;

    /** 内存缓存：与文件同结构。宿主进程写穿，设置页进程每次现读文件。 */
    private static Map<String, Map<String, Map<String, Integer>>> cache;
    /** 本轮已记过的（轮次号:账号:分组），轮次号一变即清空。 */
    private static final Set<String> countedThisRound = new HashSet<>();
    private static long countedRoundId = -1L;

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
    }

    private static File file() {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, FILE_NAME);
    }

    private static synchronized Map<String, Map<String, Map<String, Integer>>> loadCache() {
        if (cache != null) {
            return cache;
        }
        Map<String, Map<String, Map<String, Integer>>> loaded = null;
        try {
            String body = FileUtil.readFromFile(file());
            if (body != null && !body.isEmpty()) {
                loaded = JsonUtil.parseObject(body,
                        new TypeReference<Map<String, Map<String, Map<String, Integer>>>>() {
                        });
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        cache = loaded != null ? loaded : new HashMap<>();
        return cache;
    }

    /**
     * 记一轮：同一轮、同一账号、同一分组只记一次。
     *
     * @param uid       当前账号 uid（取不到时不记，无法归属）
     * @param groupCode 分组码（如 FOREST）
     * @param roundId   本轮轮次号（ModelTask 递增）
     */
    public static synchronized void record(String uid, String groupCode, long roundId) {
        try {
            if (uid == null || uid.isEmpty() || groupCode == null || groupCode.isEmpty()) {
                return;
            }
            if (roundId != countedRoundId) {
                countedRoundId = roundId;
                countedThisRound.clear();
            }
            String key = roundId + ":" + uid + ":" + groupCode;
            if (!countedThisRound.add(key)) {
                return;
            }
            Map<String, Map<String, Map<String, Integer>>> data = loadCache();
            String date = today();
            Map<String, Map<String, Integer>> byDate =
                    data.computeIfAbsent(uid, k -> new HashMap<>());
            Map<String, Integer> byGroup =
                    byDate.computeIfAbsent(date, k -> new HashMap<>());
            byGroup.put(groupCode, byGroup.getOrDefault(groupCode, 0) + 1);
            prune(data);
            FileUtil.write2File(JsonUtil.toJsonString(data), file());
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }

    /** 当天某分组的轮次（设置页目录读，文件坏了 / 没记过都返回 0）。 */
    public static int getCount(String uid, String date, String groupCode) {
        try {
            if (uid == null || uid.isEmpty() || date == null || date.isEmpty()
                    || groupCode == null || groupCode.isEmpty()) {
                return 0;
            }
            String body = FileUtil.readFromFile(file());
            if (body == null || body.isEmpty()) {
                return 0;
            }
            Map<String, Map<String, Map<String, Integer>>> data = JsonUtil.parseObject(body,
                    new TypeReference<Map<String, Map<String, Map<String, Integer>>>>() {
                    });
            if (data == null) {
                return 0;
            }
            Map<String, Map<String, Integer>> byDate = data.get(uid);
            if (byDate == null) {
                return 0;
            }
            Map<String, Integer> byGroup = byDate.get(date);
            if (byGroup == null) {
                return 0;
            }
            Integer count = byGroup.get(groupCode);
            return count == null ? 0 : count;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 当天各分组的轮次（一次读全，供目录页一次取完）。 */
    public static Map<String, Integer> getCountsForDay(String uid, String date) {
        Map<String, Integer> result = new HashMap<>();
        try {
            if (uid == null || uid.isEmpty() || date == null || date.isEmpty()) {
                return result;
            }
            String body = FileUtil.readFromFile(file());
            if (body == null || body.isEmpty()) {
                return result;
            }
            Map<String, Map<String, Map<String, Integer>>> data = JsonUtil.parseObject(body,
                    new TypeReference<Map<String, Map<String, Map<String, Integer>>>>() {
                    });
            if (data == null) {
                return result;
            }
            Map<String, Map<String, Integer>> byDate = data.get(uid);
            if (byDate == null) {
                return result;
            }
            Map<String, Integer> byGroup = byDate.get(date);
            if (byGroup != null) {
                result.putAll(byGroup);
            }
        } catch (Throwable ignored) {
            // 读不到就当没跑过
        }
        return result;
    }

    /** 只留最近 KEEP_DAYS 天：日期串 yyyy-MM-dd 可直接按字典序比较。 */
    private static void prune(Map<String, Map<String, Map<String, Integer>>> data) {
        try {
            String cutoff = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                    .format(new Date(System.currentTimeMillis() - (long) KEEP_DAYS * 24 * 60 * 60 * 1000));
            for (Map<String, Map<String, Integer>> byDate : data.values()) {
                byDate.keySet().removeIf(date -> date.compareTo(cutoff) < 0);
            }
            data.values().removeIf(Map::isEmpty);
        } catch (Throwable ignored) {
            // 剪枝失败不影响记数
        }
    }
}
