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
        write(role, enabled, installed, processName, detail, null);
    }

    /**
     * 主进程专用：多带一份 HTTP 服务状态（实际端口/监听地址/顺延/局域网状态，
     * ModuleHttpServerManager.snapshot）。界面抓包卡的端口小字只认它，
     * 心跳一过期整份作废，进程没跑不会留旧地址。
     */
    public static void write(String role, boolean enabled, boolean installed, String processName,
                             String detail, JSONObject http) {
        try {
            JSONObject json = new JSONObject();
            json.put("role", role);
            json.put("enabled", enabled);
            json.put("installed", installed);
            json.put("process", processName == null ? "" : processName);
            json.put("detail", detail == null ? "" : detail);
            if (http != null) {
                json.put("http", http);
            }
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

    /**
     * 抓包行小字整句（2026-12-20 确认稿文案）：开着报两进程生效状态，
     * 关着报停记状态并说清历史包保留。PC 调试地址归局域网直达那一行，这里不再提。
     */
    public static String summary(boolean switchOn) {
        if (switchOn) {
            return "启用后立即生效 · 主进程" + statusText(ROLE_MAIN, true)
                    + " · 小程序进程" + statusText(ROLE_LITE, true);
        }
        return "主进程" + statusText(ROLE_MAIN, false)
                + " · 小程序进程" + statusText(ROLE_LITE, false)
                + " · 历史包保留";
    }

    /** 主进程心跳里的 HTTP 服务状态，界面抓包卡据此显示实际端口/地址 */
    public static final class HttpInfo {
        /** 心跳新鲜才有值；过期/没文件整份返回 null，旧端口不许留在界面上 */
        public boolean present;
        /** not_started / running / bind_failed / token_unavailable；旧版本宿主没上报时 present=false */
        public String state = "";
        public int userId;
        public int preferredPort;
        /** 实际绑上的端口，0 = 没绑上 */
        public int port;
        public boolean rolled;
        /** off / capture_off / running / no_address / bind_failed */
        public String lanState = "";
        public String lanAddress = "";
        /** 宿主上次对齐时读到的两个开关：和界面开关对不上 = 还没同步到主进程 */
        public boolean hostCaptureOn;
        public boolean hostLanOn;
    }

    /**
     * 读主进程 HTTP 状态。心跳过期或没文件返回 null（进程未运行）；
     * 心跳新鲜但没 http 字段返回 present=false（支付宝里还是旧版本）。
     */
    public static HttpInfo httpInfo() {
        JSONObject hb = read(ROLE_MAIN);
        if (hb == null || System.currentTimeMillis() - hb.optLong("ts", 0L) > FRESH_MS) {
            return null;
        }
        HttpInfo info = new HttpInfo();
        JSONObject http = hb.optJSONObject("http");
        if (http == null) {
            return info;
        }
        info.present = true;
        info.state = http.optString("state", "");
        info.userId = http.optInt("userId", 0);
        info.preferredPort = http.optInt("preferredPort", 0);
        info.port = http.optInt("port", 0);
        info.rolled = http.optBoolean("rolled", false);
        info.lanState = http.optString("lanState", "");
        info.lanAddress = http.optString("lanAddress", "");
        info.hostCaptureOn = http.optBoolean("captureOn", false);
        info.hostLanOn = http.optBoolean("lanOn", false);
        return info;
    }
}
