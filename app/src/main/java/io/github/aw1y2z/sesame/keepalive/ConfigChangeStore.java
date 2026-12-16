package io.github.aw1y2z.sesame.keepalive;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 0.1945：宿主进程配置变更通知的状态存取（黑名单实时同步）。
 * <p>只用模块 App 进程私有的 SharedPreferences（与 KeepAliveStore 同一个文件）。
 * <p>分工：manifest 注册的 {@link ConfigChangedReceiver} 收到广播后只写这里
 * （进程死了也能记）；前台页面用动态 receiver 直接处理，同时把 handledAt 写到这里去重；
 * onResume 读这里，发现未处理的标记就重载 + 横幅；onCreate 静默消费旧标记
 * （onCreate 之后各页会重新读最新配置，不需要再为这条旧标记弹横幅）。
 */
public final class ConfigChangeStore {

    private ConfigChangeStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(KeepAlive.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** 记下一次宿主配置变更（只记最新一条；防抖已保证一轮最多一条广播） */
    public static void markChanged(Context context, long at, String userId,
                                   String[] added, String[] removed, String[] fieldCodes) {
        try {
            prefs(context).edit()
                    .putLong(KeepAlive.KEY_CONFIG_CHANGED_AT, at)
                    .putString(KeepAlive.KEY_CONFIG_CHANGED_USER_ID, userId == null ? "" : userId)
                    .putString(KeepAlive.KEY_CONFIG_CHANGED_ADDED, join(added, "\n"))
                    .putString(KeepAlive.KEY_CONFIG_CHANGED_REMOVED, join(removed, "\n"))
                    .putString(KeepAlive.KEY_CONFIG_CHANGED_FIELDS, join(fieldCodes, ","))
                    .apply();
        } catch (Throwable ignored) {
            // 记不下来只影响一次横幅提示，不值得抛到调用方
        }
    }

    /** 上次收到 CONFIG_CHANGED 广播的时间（毫秒）；从未收到返回 0 */
    public static long getChangedAt(Context context) {
        try {
            return prefs(context).getLong(KeepAlive.KEY_CONFIG_CHANGED_AT, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** 已处理到的 CONFIG_CHANGED 广播时间戳（毫秒）；从未处理返回 0 */
    public static long getHandledAt(Context context) {
        try {
            return prefs(context).getLong(KeepAlive.KEY_CONFIG_CHANGED_HANDLED_AT, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static void setHandledAt(Context context, long at) {
        try {
            prefs(context).edit().putLong(KeepAlive.KEY_CONFIG_CHANGED_HANDLED_AT, at).apply();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    /** 静默消费进程死掉期间攒下的旧标记：onCreate 时调，之后各页本来就会读最新配置 */
    public static void consumePendingMarker(Context context) {
        try {
            long at = getChangedAt(context);
            if (at > getHandledAt(context)) {
                setHandledAt(context, at);
            }
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    /** 存下的那次变更的横幅文案（供 onResume 兜底时显示） */
    public static String getSummary(Context context) {
        try {
            SharedPreferences p = prefs(context);
            return formatSummary(
                    split(p.getString(KeepAlive.KEY_CONFIG_CHANGED_ADDED, ""), "\n"),
                    split(p.getString(KeepAlive.KEY_CONFIG_CHANGED_REMOVED, ""), "\n"));
        } catch (Throwable t) {
            return "配置已更新";
        }
    }

    /**
     * 横幅文案：例如“支付宝进程新增黑名单 2 项：A、B；移出黑名单 1 项：C”。
     * 标题最多列 3 个，多了只给数量，避免横幅过长。
     */
    public static String formatSummary(String[] added, String[] removed) {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, "新增黑名单", added);
        appendPart(sb, "移出黑名单", removed);
        if (sb.length() == 0) {
            return "配置已更新";
        }
        return "支付宝进程" + sb.toString();
    }

    private static void appendPart(StringBuilder sb, String label, String[] titles) {
        if (titles == null || titles.length == 0) {
            return;
        }
        if (sb.length() > 0) {
            sb.append("；");
        }
        sb.append(label).append(" ").append(titles.length).append(" 项：");
        int show = Math.min(titles.length, 3);
        for (int i = 0; i < show; i++) {
            if (i > 0) {
                sb.append("、");
            }
            sb.append(titles[i]);
        }
        if (titles.length > show) {
            sb.append("等");
        }
    }

    private static String join(String[] parts, String sep) {
        if (parts == null || parts.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String s : parts) {
            if (s == null || s.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(sep);
            }
            sb.append(s);
        }
        return sb.toString();
    }

    private static String[] split(String text, String sep) {
        if (text == null || text.isEmpty()) {
            return new String[0];
        }
        String[] parts = text.split(sep, -1);
        int count = 0;
        for (String s : parts) {
            if (!s.isEmpty()) {
                count++;
            }
        }
        String[] out = new String[count];
        int i = 0;
        for (String s : parts) {
            if (!s.isEmpty()) {
                out[i++] = s;
            }
        }
        return out;
    }
}
