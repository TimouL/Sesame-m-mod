package io.github.aw1y2z.sesame.data;

import org.json.JSONObject;

import java.io.File;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 会员权益手动拉库状态：宿主进程拉库时写（running/done/failed），设置页轮询读，
 * 据此转刷新图标、弹完成提示、显示「库 N 件 · HH:mm 更新」摘要。
 * 文件按账号放在账号数据目录（与 memberBenefit.json 同目录），不串号。
 */
public class MemberBenefitRefreshState {

    public static final String RUNNING = "running";
    public static final String DONE = "done";
    public static final String FAILED = "failed";

    public final String state;
    public final long startedAt;
    public final long finishedAt;
    public final int total;
    public final int added;
    public final String message;

    public MemberBenefitRefreshState(String state, long startedAt, long finishedAt,
                                     int total, int added, String message) {
        this.state = state;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.total = total;
        this.added = added;
        this.message = message;
    }

    public boolean isRunning() {
        return RUNNING.equals(state);
    }

    public boolean isDone() {
        return DONE.equals(state);
    }

    public boolean isFailed() {
        return FAILED.equals(state);
    }

    /** 读盘快照：无文件/损坏返回 null */
    public static MemberBenefitRefreshState readFresh(String userId) {
        try {
            File file = FileUtil.getMemberBenefitRefreshStateFile(userId);
            if (!file.exists() || !file.isFile()) {
                return null;
            }
            String text = FileUtil.readFromFile(file);
            if (StringUtil.isEmpty(text)) {
                return null;
            }
            JSONObject json = new JSONObject(text);
            return new MemberBenefitRefreshState(
                    json.optString("state", ""),
                    json.optLong("startedAt", 0L),
                    json.optLong("finishedAt", 0L),
                    json.optInt("total", 0),
                    json.optInt("added", 0),
                    json.optString("message", ""));
        } catch (Throwable t) {
            return null;
        }
    }

    public static synchronized void markRunning(String userId) {
        MemberBenefitRefreshState cur = readFresh(userId);
        persist(userId, new MemberBenefitRefreshState(RUNNING, System.currentTimeMillis(), 0L,
                cur == null ? 0 : cur.total, 0, ""));
    }

    public static synchronized void markDone(String userId, int total, int added) {
        MemberBenefitRefreshState cur = readFresh(userId);
        persist(userId, new MemberBenefitRefreshState(DONE,
                cur == null ? 0L : cur.startedAt, System.currentTimeMillis(), total, added, ""));
    }

    public static synchronized void markFailed(String userId, String message) {
        MemberBenefitRefreshState cur = readFresh(userId);
        persist(userId, new MemberBenefitRefreshState(FAILED,
                cur == null ? 0L : cur.startedAt, System.currentTimeMillis(),
                cur == null ? 0 : cur.total, 0, message == null ? "" : message));
    }

    private static void persist(String userId, MemberBenefitRefreshState s) {
        try {
            JSONObject json = new JSONObject();
            json.put("state", s.state);
            json.put("startedAt", s.startedAt);
            json.put("finishedAt", s.finishedAt);
            json.put("total", s.total);
            json.put("added", s.added);
            json.put("message", s.message);
            FileUtil.write2File(json.toString(2), FileUtil.getMemberBenefitRefreshStateFile(userId));
        } catch (Throwable ignored) {
        }
    }
}
