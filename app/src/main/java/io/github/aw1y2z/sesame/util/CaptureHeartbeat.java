package io.github.aw1y2z.sesame.util;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 抓包生效心跳（2026-12-15 定稿）：主进程与小程序（:lite）进程各自周期写
 * capture_heartbeat_main/lite.json，界面抓包行小字据此如实显示两进程是否已生效，
 * 不拿静态文案假装。心跳含开关当时状态：开关开了但心跳里是关，说明该进程还没同步到，
 * 显示「未生效」；心跳过期（进程没跑/被杀）同样显示未生效。
 */
public final class CaptureHeartbeat {

    public static final String ROLE_MAIN = "main";
    public static final String ROLE_LITE = "lite";
    /** 心跳周期 15 秒，超过 45 秒没更新视为进程未运行/未生效 */
    public static final long FRESH_MS = 45_000L;

    private CaptureHeartbeat() {
    }

    /** 宿主侧写心跳：enabled 为该进程当时读到的抓包开关，installed 为抓包钩子已安装 */
    public static void write(String role, boolean enabled, boolean installed, String processName) {
        write(role, enabled, installed, processName, "");
    }

    public static void write(String role, boolean enabled, boolean installed, String processName, String detail) {
        try {
            JSONObject json = new JSONObject();
            json.put("role", role);
            json.put("enabled", enabled);
            json.put("installed", installed);
            json.put("process", processName == null ? "" : processName);
            json.put("detail", detail == null ? "" : detail);
            json.put("ts", System.currentTimeMillis());
            File f = FileUtil.getCaptureHeartbeatFile(role);
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            Files.write(tmp.toPath(), json.toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(f)) {
                Files.write(f.toPath(), json.toString().getBytes(StandardCharsets.UTF_8));
                tmp.delete();
            }
        } catch (Throwable ignored) {
            // 心跳写失败只影响界面显示（会如实显示未生效），不影响抓包本身
        }
    }

    /** 界面侧读心跳：无文件/损坏返回 null */
    public static JSONObject read(String role) {
        try {
            File f = FileUtil.getCaptureHeartbeatFile(role);
            if (!f.isFile()) return null;
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (text.trim().isEmpty()) return null;
            return new JSONObject(text);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 单进程生效状态人话：开关开时看心跳是否新鲜+开关已同步+钩子已装；
     * 开关关时看心跳是否已同步到关闭（已停记），没心跳就如实说未知。
     */
    public static String statusText(String role, boolean switchOn) {
        JSONObject hb = read(role);
        long now = System.currentTimeMillis();
        boolean fresh = hb != null && now - hb.optLong("ts", 0L) <= FRESH_MS;
        if (!fresh) {
            return switchOn ? "未生效（进程未运行或心跳过期）" : "状态未知（进程未运行）";
        }
        boolean hbEnabled = hb.optBoolean("enabled", false);
        boolean installed = hb.optBoolean("installed", false);
        if (switchOn) {
            if (!hbEnabled) return "未生效（开关未同步）";
            if (!installed) {
                String detail = hb.optString("detail", "");
                return "未生效（钩子未安装" + (detail.isEmpty() ? "" : "：" + detail) + "）";
            }
            return "已生效";
        }
        return hbEnabled ? "停记未同步" : "已停记";
    }

    /** 抓包行小字整句：启用后立即生效 + 主/小程序两进程真实状态 */
    public static String summary(boolean switchOn) {
        return "启用后立即生效 · 主进程" + statusText(ROLE_MAIN, switchOn)
                + " · 小程序进程" + statusText(ROLE_LITE, switchOn)
                + " · 同时允许 PC 调试";
    }
}
