package io.github.aw1y2z.sesame.data;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 脚本执行状态（0.1989，首页账号徽标的信号源）。
 * <p>支付宝进程里的任务执行器（ModelTask）在任务开始/全部结束时发布，
 * 界面进程（首页保活卡）每 3 秒读一次，驱动账号后的脚本状态徽标：
 * 执行中 / 待机中。
 * <p>只记一个布尔 + 时间戳，文件 {@code script_run_state.json} 与
 * {@code account_switch_state.json} 同级（FileUtil.MAIN_DIRECTORY_FILE），
 * 写入走 FileUtil.write2File 的临时文件替换，进程被杀不会写坏。
 * <p>只在值变化时才写盘：多任务并发起跑时，只有第一次起跑（待机→执行）和
 * 最后一次收尾（执行→待机）落盘，中间的起跑/收尾不重复写。
 * <p>陈旧保护：执行中超过 {@link #STALE_MS} 没刷新，读端按待机处理。
 * 单轮任务一般几分钟内跑完，10 分钟是兜底（防宿主进程被杀后没来得及收尾，
 * 状态卡死在执行中），不是任务时长上限。
 */
public final class ScriptRunState {

    public static final String FILE_NAME = "script_run_state.json";

    /** 执行中超过这么久没刷新，读端按待机处理（防宿主被杀后状态卡死） */
    public static final long STALE_MS = 10 * 60 * 1000L;

    private static final String TAG = ScriptRunState.class.getSimpleName();

    /** 最后一次落盘的值；只在变化时写盘 */
    private static final AtomicBoolean lastPublished = new AtomicBoolean(false);

    private final boolean running;
    private final long updatedAt;

    private ScriptRunState(boolean running, long updatedAt) {
        this.running = running;
        this.updatedAt = updatedAt;
    }

    public static File getFile() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, FILE_NAME);
    }

    /**
     * 发布执行状态；只在值变化时写盘，失败只记日志，不抛异常。
     * （宿主进程任务执行器调用；界面进程不调。）
     */
    public static void publish(boolean running) {
        if (!lastPublished.compareAndSet(!running, running)) {
            return;
        }
        try {
            JSONObject json = new JSONObject();
            json.put("running", running);
            json.put("updatedAt", System.currentTimeMillis());
            FileUtil.write2File(json.toString(2), getFile());
        } catch (Throwable t) {
            // 写盘失败就把值还回去，下次再试；状态展示不因此崩
            lastPublished.set(!running);
            Log.printStackTrace(TAG + "#保存 script_run_state.json 失败", t);
        }
    }

    /** 从磁盘新鲜读取一份状态（不走缓存），供 UI 进程展示；读不到按待机处理 */
    public static ScriptRunState readFresh() {
        try {
            File file = getFile();
            if (!file.exists()) {
                return new ScriptRunState(false, 0);
            }
            String text = FileUtil.readFromFile(file);
            if (text == null || text.isEmpty()) {
                return new ScriptRunState(false, 0);
            }
            JSONObject json = new JSONObject(text);
            return new ScriptRunState(
                    json.optBoolean("running", false),
                    json.optLong("updatedAt", 0));
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#读取 script_run_state.json 失败，按待机处理", t);
            return new ScriptRunState(false, 0);
        }
    }

    /**
     * 是否正在执行：文件说执行中，且刷新时间在 {@link #STALE_MS} 内。
     * 宿主被杀后没收尾时，文件会一直说执行中，靠时间戳兜底回待机。
     */
    public boolean isRunning() {
        if (!running) {
            return false;
        }
        if (updatedAt <= 0) {
            return false;
        }
        return System.currentTimeMillis() - updatedAt <= STALE_MS;
    }
}
