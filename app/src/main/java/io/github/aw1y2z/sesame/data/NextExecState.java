package io.github.aw1y2z.sesame.data;

import org.json.JSONObject;

import java.io.File;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 下次轮次执行时间（宿主写、界面读，与 ScriptRunState 同款文件模式）。
 * <p>宿主每次排期（execDelayedHandler）都发布一次；界面进程用 readFresh() 读，
 * 手动执行确认框据此显示“下次轮次在 xx 分钟后”。文件不存在或时间已过，按未知处理，
 * 不瞎算。
 */
public final class NextExecState {

    public static final String FILE_NAME = "next_exec_state.json";

    private static final String TAG = NextExecState.class.getSimpleName();

    private final long nextExecAt;
    private final long updatedAt;

    private NextExecState(long nextExecAt, long updatedAt) {
        this.nextExecAt = nextExecAt;
        this.updatedAt = updatedAt;
    }

    public static File getFile() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, FILE_NAME);
    }

    /** 宿主进程排期时调用；只在值变化超过 1 秒时写盘，避免重复排期刷盘。 */
    public static void publish(long nextExecAt) {
        try {
            NextExecState last = readFresh();
            if (Math.abs(last.nextExecAt - nextExecAt) <= 1000L) {
                return;
            }
            JSONObject json = new JSONObject();
            json.put("nextExecAt", nextExecAt);
            json.put("updatedAt", System.currentTimeMillis());
            FileUtil.write2File(json.toString(2), getFile());
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#保存 next_exec_state.json 失败", t);
        }
    }

    /** 从磁盘新鲜读取一份状态（不走缓存），供 UI 进程展示；读不到按未知处理。 */
    public static NextExecState readFresh() {
        try {
            File file = getFile();
            if (!file.exists()) {
                return new NextExecState(0, 0);
            }
            String text = FileUtil.readFromFile(file);
            if (text == null || text.isEmpty()) {
                return new NextExecState(0, 0);
            }
            JSONObject json = new JSONObject(text);
            return new NextExecState(
                    json.optLong("nextExecAt", 0),
                    json.optLong("updatedAt", 0));
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#读取 next_exec_state.json 失败，按未知处理", t);
            return new NextExecState(0, 0);
        }
    }

    /** 距下次执行的分钟数；未知（没排过/已过期）时返回 -1。 */
    public long minutesUntil() {
        if (nextExecAt <= 0) {
            return -1;
        }
        long diff = nextExecAt - System.currentTimeMillis();
        if (diff <= 0) {
            return -1;
        }
        return diff / 60_000L;
    }

    /** 下次执行时刻（毫秒）；未知时返回 0。 */
    public long getNextExecAt() {
        return nextExecAt;
    }
}
