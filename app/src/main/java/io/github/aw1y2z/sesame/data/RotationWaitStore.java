package io.github.aw1y2z.sesame.data;

import org.json.JSONObject;

import java.io.File;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 「当前账号不在轮换内，等用户点按钮」这个状态的跨进程交接（2026-12-20 用户定案）。
 *
 * 为什么单独两个文件、不塞进 account_switch_state.json：
 * 状态文件是宿主调度器的单例整份落盘，模块 App 往里写按钮请求，
 * 调度器下一次 persist 就会把请求盖掉。拆开以后各写各的，谁也盖不了谁：
 *   rotation_wait.json          调度器写、模块 App 读（通知/状态卡/保活都看它）
 *   rotation_start_request.json 模块 App 写（按钮）、调度器读完删
 *
 * 按钮先落盘再广播：广播只是催调度器快点看，丢了也不要紧——
 * 调度器每秒 tick 都会查请求文件，支付宝当时没在跑、后来起来了也认。
 * 但请求不能无限期有效：用户几天前点过一下、今天支付宝一起来就自己切号，
 * 那就不是「我点了按钮才切」了，所以请求 30 分钟过期，过期如实记日志作废。
 */
public final class RotationWaitStore {

    public static final String WAIT_FILE_NAME = "rotation_wait.json";
    public static final String REQUEST_FILE_NAME = "rotation_start_request.json";

    /** 当前号不在轮换内的原因：不在切号名单里 */
    public static final String REASON_NOT_IN_LIST = "not_in_list";
    /** 原因：在名单里，但这个号的切号开关关着 */
    public static final String REASON_SWITCH_OFF = "switch_off";
    /** 原因：在名单里、切号开关开着，但总开关关着（读不到配置也算这条） */
    public static final String REASON_MASTER_OFF = "master_off";

    /** 按钮请求的有效期：超过就作废，避免陈年请求在进程重启后突然自己切号 */
    public static final long REQUEST_TTL_MILLIS = 30 * 60_000L;

    /** 调度器发布的等待快照；waiting=false 时其余字段无意义 */
    public static final class Wait {
        public final boolean waiting;
        public final String uid;
        /** 当前账号的打码显示名（通知直接用，模块 App 不用再查名单对号） */
        public final String label;
        public final String reason;
        /** 在轮换内的账号数（通知据此说清切过去是停着还是照常轮换） */
        public final int memberCount;
        /** 点按钮会切到的账号 uid；没有合格目标时为空串 */
        public final String targetUid;
        public final String targetLabel;
        /** 进入等待的时刻（同一次等待内不变，通知据此不反复弹横幅） */
        public final long since;
        public final long updatedAt;
        /** 额外挡路的说明（如切号熔断中）；没有就是空串，通知如实带上 */
        public final String note;

        Wait(boolean waiting, String uid, String label, String reason, int memberCount,
             String targetUid, String targetLabel, long since, long updatedAt, String note) {
            this.waiting = waiting;
            this.uid = uid == null ? "" : uid;
            this.label = label == null ? "" : label;
            this.reason = reason == null ? "" : reason;
            this.memberCount = memberCount;
            this.targetUid = targetUid == null ? "" : targetUid;
            this.targetLabel = targetLabel == null ? "" : targetLabel;
            this.since = since;
            this.updatedAt = updatedAt;
            this.note = note == null ? "" : note;
        }

        /** 内容指纹：调度器靠它判断「状态真变了才落盘+广播」，通知靠它原地更新不刷屏 */
        public String fingerprint() {
            return waiting + "|" + uid + "|" + reason + "|" + memberCount
                    + "|" + targetUid + "|" + label + "|" + targetLabel + "|" + note;
        }

        public boolean hasTarget() {
            return waiting && !targetUid.isEmpty();
        }

        /** 人话原因，通知/状态卡/日志共用一份，免得三处说法对不上 */
        public String reasonText() {
            switch (reason) {
                case REASON_NOT_IN_LIST:
                    return "当前账号不在切号名单里";
                case REASON_SWITCH_OFF:
                    return "当前账号的切号开关关着";
                case REASON_MASTER_OFF:
                    return "当前账号的总开关关着";
                default:
                    return "当前账号不在轮换内";
            }
        }
    }

    private static final Wait NOT_WAITING = new Wait(false, "", "", "", 0, "", "", 0, 0, "");

    private RotationWaitStore() {
    }

    public static Wait notWaiting() {
        return NOT_WAITING;
    }

    public static Wait waiting(String uid, String label, String reason, int memberCount,
                               String targetUid, String targetLabel, long since, String note) {
        return new Wait(true, uid, label, reason, memberCount, targetUid, targetLabel,
                since, System.currentTimeMillis(), note);
    }

    private static File waitFile() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, WAIT_FILE_NAME);
    }

    private static File requestFile() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, REQUEST_FILE_NAME);
    }

    /** 调度器发布等待状态（状态没变时调用方不会调这里） */
    public static boolean publish(Wait wait) {
        try {
            JSONObject json = new JSONObject();
            json.put("waiting", wait.waiting);
            json.put("uid", wait.uid);
            json.put("label", wait.label);
            json.put("reason", wait.reason);
            json.put("memberCount", wait.memberCount);
            json.put("targetUid", wait.targetUid);
            json.put("targetLabel", wait.targetLabel);
            json.put("since", wait.since);
            json.put("updatedAt", System.currentTimeMillis());
            json.put("note", wait.note);
            return FileUtil.write2File(json.toString(2), waitFile());
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读等待状态；文件不在/坏了都按「没在等」处理 */
    public static Wait read() {
        try {
            File file = waitFile();
            if (!file.isFile()) {
                return NOT_WAITING;
            }
            String text = FileUtil.readFromFile(file);
            if (StringUtil.isEmpty(text)) {
                return NOT_WAITING;
            }
            JSONObject json = new JSONObject(text);
            if (!json.optBoolean("waiting", false)) {
                return NOT_WAITING;
            }
            return new Wait(true,
                    json.optString("uid", ""),
                    json.optString("label", ""),
                    json.optString("reason", ""),
                    json.optInt("memberCount", 0),
                    json.optString("targetUid", ""),
                    json.optString("targetLabel", ""),
                    json.optLong("since", 0L),
                    json.optLong("updatedAt", 0L),
                    json.optString("note", ""));
        } catch (Throwable t) {
            return NOT_WAITING;
        }
    }

    /**
     * 用户点了「开始自动切号任务」：请求落盘，带上当时等的是哪个号。
     * 调度器消费时对一遍号——点完按钮用户又手动切走了，旧请求不能拿来切新号。
     */
    public static boolean requestStart(String uid) {
        try {
            JSONObject json = new JSONObject();
            json.put("uid", uid == null ? "" : uid);
            json.put("requestedAt", System.currentTimeMillis());
            return FileUtil.write2File(json.toString(2), requestFile());
        } catch (Throwable t) {
            return false;
        }
    }

    public static final class Request {
        public final String uid;
        public final long requestedAt;

        Request(String uid, long requestedAt) {
            this.uid = uid;
            this.requestedAt = requestedAt;
        }

        public boolean expired(long now) {
            return requestedAt <= 0 || now - requestedAt > REQUEST_TTL_MILLIS
                    || requestedAt - now > REQUEST_TTL_MILLIS;
        }
    }

    /** 看一眼请求（不删）；没有/坏了回 null */
    public static Request peekRequest() {
        try {
            File file = requestFile();
            if (!file.isFile()) {
                return null;
            }
            String text = FileUtil.readFromFile(file);
            if (StringUtil.isEmpty(text)) {
                return null;
            }
            JSONObject json = new JSONObject(text);
            return new Request(json.optString("uid", ""), json.optLong("requestedAt", 0L));
        } catch (Throwable t) {
            return null;
        }
    }

    /** 消费/作废请求：调度器处理完（不管切没切成）都删，不让它下个 tick 再触发一次 */
    public static void clearRequest() {
        try {
            File file = requestFile();
            if (file.exists() && !file.delete()) {
                // 删不掉就写空：peekRequest 读到空文本同样按没请求处理
                FileUtil.write2File("", file);
            }
        } catch (Throwable ignored) {
            // 清理失败靠过期兜底
        }
    }
}
