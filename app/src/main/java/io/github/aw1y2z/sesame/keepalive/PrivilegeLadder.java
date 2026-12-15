package io.github.aw1y2z.sesame.keepalive;

import android.content.Context;
import android.content.pm.PackageManager;

import io.github.aw1y2z.sesame.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * 保活特权阶梯（2026-12-15 定稿）：一条阶梯自动降级，不用虚拟屏。
 * root 后台拉服务不跳界面（已实证 am startservice RuntimePowerService）；
 * Shizuku 全新接入、未启动明确通知不假装；无特权无障碍闪前台如实写不能后台冷启。
 * 硬拉最多 3 次不成功停手通知，记档位与失败原因。主分身分开拉（user 0 / 999）。
 */
public final class PrivilegeLadder {

    public enum Tier { ROOT, SHIZUKU, NONE }

    public static final int MAX_HARD_PULL = 3;
    private static int hardPullFails = 0;
    private static Tier cachedTier;

    private PrivilegeLadder() {
    }

    public static synchronized Tier tier(Context ctx) {
        if (cachedTier != null) return cachedTier;
        if (hasRoot()) cachedTier = Tier.ROOT;
        else if (shizukuInstalled(ctx)) cachedTier = Tier.SHIZUKU;
        else cachedTier = Tier.NONE;
        return cachedTier;
    }

    public static String tierLabel(Context ctx) {
        switch (tier(ctx)) {
            case ROOT: return "root 后台拉起";
            case SHIZUKU: return "Shizuku（未启动时不能后台冷启）";
            default: return "无特权（不能后台冷启，只能无障碍闪前台）";
        }
    }

    private static boolean hasRoot() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            String out = readAll(p);
            return p.waitFor() == 0 && out.contains("uid=0");
        } catch (Throwable t) {
            return false;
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

    private static String readAll(Process p) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    /**
     * 硬拉冷启：root 档 am startservice 主/分身 RuntimePowerService + LauncherService，不跳界面。
     * 最多 3 次不成功停手并通知（日志+返回 false），成功以心跳新鲜验收，不看命令返回值。
     */
    public static synchronized boolean hardPull(Context ctx) {
        if (hardPullFails >= MAX_HARD_PULL) {
            Log.other("保活#硬拉已达 " + MAX_HARD_PULL + " 次停手，档位=" + tierLabel(ctx) + "，请手动打开支付宝");
            return false;
        }
        Tier t = tier(ctx);
        if (t == Tier.SHIZUKU) {
            Log.other("保活#Shizuku 未启动或未授权，不能后台冷启，请先启动 Shizuku");
            hardPullFails++;
            return false;
        }
        if (t != Tier.ROOT) {
            return false; // 无特权走无障碍兜底，界面如实写
        }
        boolean ok = false;
        for (int user : new int[]{0, 999}) {
            for (String svc : new String[]{
                    "com.alipay.dexaop.power.RuntimePowerService",
                    "com.alipay.mobile.quinox.LauncherService"}) {
                try {
                    String cmd = "am startservice --user " + user
                            + " -n com.eg.android.AlipayGphone/" + svc;
                    Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                    readAll(p);
                    if (p.waitFor() == 0) ok = true;
                } catch (Throwable th) {
                    Log.other("保活#root 拉起失败 user=" + user + " " + th.getMessage());
                }
            }
        }
        if (ok) {
            Log.other("保活#root 后台拉起已发起（主+分身，不跳界面），等心跳验收");
        } else {
            hardPullFails++;
            Log.other("保活#root 硬拉失败第 " + hardPullFails + " 次");
        }
        return ok;
    }

    public static synchronized void resetHardPullFails() {
        hardPullFails = 0;
    }
}
