package io.github.aw1y2z.sesame.data;

import org.json.JSONObject;

import java.io.File;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 芝麻树最近一次首页快照：等级/进度/是否满级。
 * <p>任务进程每轮拉首页后写（见 AntSesameCredit.runSesameTree），
 * 设置页的自动兑换行用 readFresh 读来显示标题栏摘要；
 * 与 MagicBoxP2eStats 同为「文件共享」模式。
 */
public class SesameTreeStats {

    private static final String FILE_NAME = "sesame_tree_stats.json";

    /** 官方规则：树共 8 个阶段，全部净化完成才能选奖品。 */
    public static final int TOP_LEVEL = 8;

    public final int treeLevel;
    public final int topLevel;
    public final double progress;
    public final boolean treeComplete;

    public SesameTreeStats(int treeLevel, int topLevel, double progress, boolean treeComplete) {
        this.treeLevel = treeLevel;
        this.topLevel = topLevel;
        this.progress = progress;
        this.treeComplete = treeComplete;
    }

    private static File getFile() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, FILE_NAME);
    }

    /** 读盘快照：无文件/损坏返回 null（UI 据此不显示树进度部分）。 */
    public static SesameTreeStats readFresh() {
        try {
            File file = getFile();
            if (!file.exists() || !file.isFile()) {
                return null;
            }
            String text = FileUtil.readFromFile(file);
            if (StringUtil.isEmpty(text)) {
                return null;
            }
            JSONObject json = new JSONObject(text);
            int level = json.optInt("treeLevel", 0);
            int top = json.optInt("topLevel", TOP_LEVEL);
            if (top <= 0) {
                top = TOP_LEVEL;
            }
            double prog = json.optDouble("progress", 0);
            return new SesameTreeStats(level, top, prog, json.optBoolean("treeComplete", level > 0 && level >= top));
        } catch (Throwable t) {
            return null;
        }
    }

    public static synchronized void record(int treeLevel, int topLevel, double progress) {
        try {
            if (topLevel <= 0) {
                topLevel = TOP_LEVEL;
            }
            JSONObject json = new JSONObject();
            json.put("treeLevel", treeLevel);
            json.put("topLevel", topLevel);
            json.put("progress", progress);
            json.put("treeComplete", treeLevel > 0 && treeLevel >= topLevel);
            FileUtil.write2File(json.toString(2), getFile());
        } catch (Throwable ignored) {
        }
    }
}
