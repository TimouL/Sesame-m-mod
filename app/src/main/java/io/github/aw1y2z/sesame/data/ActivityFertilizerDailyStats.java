package io.github.aw1y2z.sesame.data;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 0.1944：活动肥料（500/1000）当日得肥统计——收集器成功时按面额记次数，
 * 500/1000 两个开关的小字各显示各档的「今天已得 N 次，共 Xg」。
 * 文件 activity_fertilizer_daily.json 在 config/ 下，按账号+日期+面额记
 * （{uid:{yyyy-MM-dd:{面额:次数}}}），只显示、不改收集逻辑；
 * 跨日自动归零（日期变了读不到当日数据），旧日期只留 7 天。
 * org.json 手工读写（与 MagicBoxP2eStats 同款），不走 Jackson，无需 proguard keep。
 */
public class ActivityFertilizerDailyStats {

    private static final String FILE_NAME = "activity_fertilizer_daily.json";
    private static final int KEEP_DAYS = 7;

    private static File getFile() {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, FILE_NAME);
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    /** 记一次收集成功：denomCount 为面额→次数（如 {500=2, 1000=1}），累加到当日。 */
    public static synchronized void record(String uid, Map<Integer, Integer> denomCount) {
        if (uid == null || uid.isEmpty() || denomCount == null || denomCount.isEmpty()) {
            return;
        }
        try {
            JSONObject root = readRoot();
            String date = today();
            JSONObject byUid = root.optJSONObject(uid);
            if (byUid == null) {
                byUid = new JSONObject();
                root.put(uid, byUid);
            }
            JSONObject byDate = byUid.optJSONObject(date);
            if (byDate == null) {
                byDate = new JSONObject();
                byUid.put(date, byDate);
            }
            for (Map.Entry<Integer, Integer> e : denomCount.entrySet()) {
                int denom = e.getKey();
                int add = e.getValue() == null ? 0 : e.getValue();
                if (denom <= 0 || add <= 0) {
                    continue;
                }
                String key = String.valueOf(denom);
                byDate.put(key, byDate.optInt(key, 0) + add);
            }
            pruneOldDates(root);
            FileUtil.write2File(root.toString(2), getFile());
        } catch (Throwable ignored) {
        }
    }

    /** 当日某面额已得次数（无数据/非当日返回 0）。 */
    public static int getCountToday(String uid, int denom) {
        if (uid == null || uid.isEmpty() || denom <= 0) {
            return 0;
        }
        try {
            JSONObject root = readRoot();
            JSONObject byUid = root.optJSONObject(uid);
            if (byUid == null) {
                return 0;
            }
            JSONObject byDate = byUid.optJSONObject(today());
            if (byDate == null) {
                return 0;
            }
            return byDate.optInt(String.valueOf(denom), 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static JSONObject readRoot() {
        try {
            File file = getFile();
            if (!file.exists() || !file.isFile()) {
                return new JSONObject();
            }
            String text = FileUtil.readFromFile(file);
            if (StringUtil.isEmpty(text)) {
                return new JSONObject();
            }
            return new JSONObject(text);
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    /** 只留最近 KEEP_DAYS 天（日期串 yyyy-MM-dd 可直接比大小；先收集再删，避免边遍历边改）。 */
    private static void pruneOldDates(JSONObject root) {
        try {
            Calendar cal = Calendar.getInstance(Locale.CHINA);
            cal.add(Calendar.DAY_OF_YEAR, -(KEEP_DAYS - 1));
            String minDate = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cal.getTime());
            List<String> emptyUids = new ArrayList<>();
            Iterator<String> uidIt = root.keys();
            while (uidIt.hasNext()) {
                String uid = uidIt.next();
                JSONObject byUid = root.optJSONObject(uid);
                if (byUid == null) {
                    continue;
                }
                List<String> oldDates = new ArrayList<>();
                Iterator<String> dateIt = byUid.keys();
                while (dateIt.hasNext()) {
                    String d = dateIt.next();
                    if (d.compareTo(minDate) < 0) {
                        oldDates.add(d);
                    }
                }
                for (String d : oldDates) {
                    byUid.remove(d);
                }
                if (byUid.length() == 0) {
                    emptyUids.add(uid);
                }
            }
            for (String uid : emptyUids) {
                root.remove(uid);
            }
        } catch (Throwable ignored) {
        }
    }
}
