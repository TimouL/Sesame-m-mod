package io.github.aw1y2z.sesame.keepalive;

import android.content.Context;
import android.content.pm.PackageManager;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 保活特权阶梯（2026-12-15 定稿）：一条阶梯自动降级，不用虚拟屏。
 * root 后台拉服务不跳界面（已实证 am startservice RuntimePowerService）；
 * Shizuku/Sui 已接入真冷启（binder+授权+shell 拉服务），不可用时降级广播/无障碍；
 * 无特权无障碍闪前台如实写不能后台冷启。
 * 硬拉主分身分开拉、分开落盘计数（见 KeepAliveStore），心跳恢复才算验收通过，
 * 满 {@link #MAX_HARD_PULL} 次停手并通知（通知由 GuardService 发）。
 * 档位带 TTL 缓存并可强制重探：root 刚授权/Shizuku 刚启动不能被旧缓存挡住。
 */
public final class PrivilegeLadder {

    /** SHIZUKU = Shizuku/Sui binder 活着且已授权，可 shell 真冷启。 */
    public enum Tier { ROOT, SHIZUKU, NONE }

    /** 一次硬拉命令的发起结果；成没成最终以该 user 心跳恢复验收 */
    public enum PullResult { INITIATED, COMMAND_FAILED, NOT_ROOT }

    public static final int MAX_HARD_PULL = 3;

    /** 档位缓存有效期：过期自动重探，避免授权/启动后一直按旧档位走 */
    private static final long TIER_CACHE_MILLIS = 60_000L;
    /** 分身是否存在（999 装了支付宝）的探测缓存有效期 */
    private static final long CLONE_CACHE_MILLIS = 10 * 60_000L;
    /** su 命令超时：授权弹窗没人点时不能把守护线程永久挂住 */
    private static final long SU_TIMEOUT_SECONDS = 5L;

    private static Tier cachedTier;
    private static long cachedTierAt;
    private static Boolean cachedCloneInstalled;
    private static long cachedCloneAt;

    private PrivilegeLadder() {
    }

    public static synchronized Tier tier(Context ctx) {
        return tier(ctx, false);
    }

    /** @param forceRefresh true 时绕过缓存立即重探（守护每轮检查/手动重启都重探） */
    public static synchronized Tier tier(Context ctx, boolean forceRefresh) {
        long now = System.currentTimeMillis();
        if (!forceRefresh && cachedTier != null && now - cachedTierAt < TIER_CACHE_MILLIS) {
            return cachedTier;
        }
        if (hasRoot()) cachedTier = Tier.ROOT;
        else if (shizukuReady()) cachedTier = Tier.SHIZUKU;
        else cachedTier = Tier.NONE;
        cachedTierAt = now;
        return cachedTier;
    }

    public static String tierLabel(Context ctx) {
        return tierLabel(ctx, false);
    }

    public static String tierLabel(Context ctx, boolean forceRefresh) {
        switch (tier(ctx, forceRefresh)) {
            case ROOT: return "root 后台拉起";
            case SHIZUKU: return "Shizuku/Sui 后台拉起";
            default: return "无特权（不能后台冷启，只能广播/无障碍闪前台）";
        }
    }

    /**
     * 要判活/拉起的 user 列表：主应用恒在；分身只在确有分身时纳入
     * （收到过分身心跳，或 root 探测到 999 装了支付宝），
     * 免得没分身的机器每轮对 999 硬拉失败、攒满 3 次误报停手。
     */
    public static synchronized List<Integer> expectedUsers(Context ctx) {
        List<Integer> users = new ArrayList<>();
        users.add(KeepAlive.USER_MAIN);
        boolean cloneSeen = KeepAliveStore.getLastAlipaySeen(ctx, KeepAlive.USER_CLONE) > 0;
        if (cloneSeen || cloneInstalled(ctx)) {
            users.add(KeepAlive.USER_CLONE);
        }
        return users;
    }

    private static boolean cloneInstalled(Context ctx) {
        long now = System.currentTimeMillis();
        if (cachedCloneInstalled != null && now - cachedCloneAt < CLONE_CACHE_MILLIS) {
            return cachedCloneInstalled;
        }
        boolean installed = false;
        if (tier(ctx) == Tier.ROOT) {
            String out = runSu("pm path --user " + KeepAlive.USER_CLONE
                    + " " + KeepAlive.HOST_PACKAGE_NAME);
            installed = out != null && out.contains("package:");
        }
        cachedCloneInstalled = installed;
        cachedCloneAt = now;
        return installed;
    }

    public static String userLabel(int userId) {
        return userId == KeepAlive.USER_CLONE ? "分身" : "主应用";
    }

    private static boolean hasRoot() {
        String out = runSu("id");
        return out != null && out.contains("uid=0");
    }

    /** Shizuku/Sui 真通道：binder 活着且已授权才算可用（Sui 走同一 API） */
    public static boolean shizukuReady() {
        try {
            if (!rikka.shizuku.Shizuku.pingBinder()) return false;
            if (rikka.shizuku.Shizuku.checkSelfPermission()
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
            rikka.shizuku.Shizuku.requestPermission(1001);
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String runShizuku(String cmd) {
        try {
            java.lang.reflect.Method m = rikka.shizuku.Shizuku.class.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Process p = (Process) m.invoke(null,
                    new String[]{"sh", "-c", cmd}, null, null);
            if (!p.waitFor(SU_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            String out = readAll(p);
            // 退出码非 0 也把输出带回去：am 失败原因在输出里，丢掉就只剩「命令失败」无从查
            return p.exitValue() == 0 || (out != null && !out.trim().isEmpty()) ? out : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean shizukuInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 跑一条 su 命令，返回合并输出；失败/超时返回 null。带超时防授权弹窗挂死线程 */
    private static String runSu(String cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            // 先等退出再读输出：先读会堵在授权弹窗上，超时永远等不到；
            // 这几条命令输出都很小，不会撑满管道
            if (!p.waitFor(SU_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                Log.other("保活#su 命令超时已终止：" + cmd);
                return null;
            }
            String out = readAll(p);
            return p.exitValue() == 0 ? out : null;
        } catch (Throwable t) {
            if (p != null) p.destroyForcibly();
            return null;
        }
    }

    /**
     * 跑 su 命令并读大输出（如 cat 分身题库）：边读边等，防管道塞满死锁。
     * 失败/超时返回 null。供守护合并主/分身题库用。
     */
    public static String runRootCommand(String cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try {
                    String out = readAll(proc);
                    synchronized (sb) { sb.append(out); }
                } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            }, "Sesame-SuReader");
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            reader.join(2000);
            return p.exitValue() == 0 ? sb.toString() : null;
        } catch (Throwable t) {
            if (p != null) p.destroyForcibly();
            return null;
        }
    }

    private static String readAll(Process p) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return sb.toString();
    }

    /**
     * 强停 mod 会被系统摘掉无障碍授权（2026-12-15 红米实证：划掉后台自动重连，
     * 强停后 enabled_accessibility_services 里被移除、重开不恢复）。
     * root 档自愈：仅当用户曾授权启用过、保活总开关与无障碍唤醒开关开着、
     * 当前不在启用列表时，把本组件**追加**回列表（绝不覆盖，列表里还有别人的服务）。
     * 从未授权过的不替用户首开。无 root 无法自恢复，只能提示手动重开。
     */
    public static void restoreAccessibilityIfDropped(Context ctx) {
        try {
            if (!AccountSwitchConfig.isKeepAliveEnabled()
                    || !AccountSwitchConfig.isKeepAliveWakeAccessibilityEnabled()
                    || !KeepAliveStore.wasAccessibilityEnabled(ctx)
                    || Boolean.TRUE.equals(KeepAliveStatus.isAccessibilityServiceEnabled(ctx))
                    || tier(ctx, true) == Tier.NONE) {
                return;
            }
            String comp = ctx.getPackageName() + "/"
                    + KeepAliveAccessibilityService.class.getName();
            boolean useRoot = tier(ctx) == Tier.ROOT;
            String cur = useRoot ? runSu("settings get secure enabled_accessibility_services")
                    : runShizuku("settings get secure enabled_accessibility_services");
            cur = cur == null ? "" : cur.trim();
            if ("null".equals(cur)) cur = "";
            if (cur.contains(comp)) return;
            String next = cur.isEmpty() ? comp : cur + ":" + comp;
            // 组件名与冒号无 shell 特殊字符，单引号包裹防解析
            String putCmd = "settings put secure enabled_accessibility_services '"
                    + next + "' && settings put secure accessibility_enabled 1 && echo OK";
            String out = useRoot ? runSu(putCmd) : runShizuku(putCmd);
            Log.other("保活#无障碍授权被摘掉，特权自愈"
                    + (out != null && out.contains("OK") ? "已恢复" : "失败，请去系统设置手动重开"));
        } catch (Throwable t) {
            Log.other("保活#无障碍 root 自愈异常：" + t);
        }
    }

    /**
     * 硬拉冷启单个 user：root 档 am startservice 该 user 的
     * RuntimePowerService + LauncherService，不跳界面。
     * 只报告命令是否发起；计数/待验收/停手由调用方按落盘状态处理，
     * 成功以该 user 心跳恢复验收，不看命令返回值。
     * 手动重启也走这里，但不占自动硬拉额度（调用方不计数）。
     */
    public static synchronized PullResult hardPullUser(Context ctx, int userId) {
        Tier t = tier(ctx, true);
        if (t == Tier.NONE) {
            return PullResult.NOT_ROOT;
        }
        boolean useRoot = t == Tier.ROOT;
        boolean initiated = false;
        for (String svc : new String[]{
                "com.alipay.dexaop.power.RuntimePowerService",
                "com.alipay.android.launcher.service.LauncherService"}) {
            String cmd = "am startservice --user " + userId
                    + " -n " + KeepAlive.HOST_PACKAGE_NAME + "/" + svc;
            String out = useRoot ? runSu(cmd) : runShizuku(cmd);
            // am 失败时退出码可能仍为 0、只在输出里报 Error，一并判掉
            if (out != null && !out.contains("Error") && !out.contains("not found")
                    && !out.contains("denied") && !out.contains("Permission")) {
                initiated = true;
            } else {
                Log.other("保活#root 拉起命令失败 user=" + userId + " svc=" + svc
                        + (out == null ? "" : " 输出=" + out.trim()));
            }
        }
        if (initiated) {
            Log.other("保活#" + (useRoot ? "root" : "Shizuku/Sui") + " 后台拉起已发起 " + userLabel(userId)
                    + "（user=" + userId + "，不跳界面），等心跳验收");
            return PullResult.INITIATED;
        }
        return PullResult.COMMAND_FAILED;
    }
}
