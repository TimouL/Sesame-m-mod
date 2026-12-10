package io.github.aw1y2z.sesame.util;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 应用内更新安装器（0.1989，照 XR 抓取 2.0.24/2.0.26）。
 * <p>0.1990：同步 XR 抓取 2.0.28 的修法——2.0.26/2.0.27 实测“提交后没回音”
 * （会话已提交、APK 完整写进暂存，但安装结果一直没回来、确认框也没弹，
 * 横幅停在“下载完成，正在打开安装”；最可能是提交时应用已切后台，接收器
 * 去拉确认界面被后台启动限制挡住）。修法：① 安装全程改后台线程跑，不再
 * 占主线程，也不依赖 Activity 一直活着；② 每步写日志
 * （updates/update-install.log）可查；③ 提交后起 30 秒看门狗：接收器
 * 收到结果会记一笔，30 秒还没记就明说“安装没有回音”，让用户点横幅重试/
 * 手动安装，不再静默卡住。
 * <p>流程（2026-12-11 改）：有 APK 直链 → 检查“安装未知应用”授权（没给先引导去系统设置里开一次）
 * → 后台下载（gh-proxy 优先、直连兜底，302 跳转手动跟）→ 下载完成回调界面弹对话框，
 * 用户点“安装”才装（系统安装器 intent 为主路，分身/打不开时回落会话 API）。
 * 绝不静默安装：系统安装确认必须用户自己点；安装器打不开、下不下来都只报
 * 状态，不崩、不重试。用户取消安装后 APK 留在缓存，下次点“有新版”直接弹框、不重下。
 */
public final class AppUpdateInstaller {

    private AppUpdateInstaller() {
    }

    /** 进度与结果回调（onStatus/onFinished 一律发到主线程）。 */
    public interface Listener {
        void onStatus(String text);

        void onFinished(boolean ok);

        /**
         * 下载完成回调（2026-12-11：下载完不再自动装，改由界面弹对话框、用户点“安装”才装）。
         * 调用方收到后弹确认框；用户确认时调 {@link #installApk}，取消时不做任何事
         * （APK 留在缓存，下次点“有新版”可直接弹框、不重下）。
         */
        void onDownloaded(File apkFile, String version, long size);
    }

    /** 安装结果记分（接收器收到结果时写，供看门狗判断“有没有回音”）。 */
    private static final String PREFS_INSTALL = "smm_update_install";
    private static final String KEY_RESULT_PREFIX = "result_";
    /** 提交后等结果的上限：30 秒没回音就明说，不再静默卡住。 */
    private static final long WATCHDOG_MS = 30_000L;
    private static final String INSTALL_LOG_NAME = "update-install.log";

    /** 记一笔安装日志（updates/update-install.log，带时间；失败可查）。 */
    static void logInstallStep(Context context, String step) {
        try {
            File dir = new File(context.getExternalFilesDir("updates"), "");
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            if (dir == null) {
                return;
            }
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
                    .format(new Date());
            BufferedWriter w = new BufferedWriter(
                    new FileWriter(new File(dir, INSTALL_LOG_NAME), true));
            try {
                w.write(ts + " " + step);
                w.newLine();
            } finally {
                w.close();
            }
        } catch (Exception ignored) {
        }
    }

    /** 接收器收到安装结果时记一笔（会话 id → 结果），看门狗靠它判断有没有回音。 */
    static void markInstallResult(Context context, int sessionId, String status) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    PREFS_INSTALL, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_RESULT_PREFIX + sessionId, status).apply();
        } catch (Exception ignored) {
        }
        logInstallStep(context, "session " + sessionId + " result: " + status);
    }

    /** 该会话收到过安装结果没有。 */
    static boolean hasInstallResult(Context context, int sessionId) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    PREFS_INSTALL, Context.MODE_PRIVATE);
            return prefs.contains(KEY_RESULT_PREFIX + sessionId);
        } catch (Exception e) {
            return false;
        }
    }

    /** 入口：activity 用来弹 Toast/开授权页/发安装 intent。 */
    public static void downloadAndInstall(final Activity activity, final String apkUrl,
                                          final String version, final Listener listener) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        if (apkUrl == null || apkUrl.isEmpty()) {
            openReleasePage(activity, null);
            if (listener != null) {
                listener.onFinished(false);
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, "请先允许“安装未知应用”，再回来点下载并安装",
                    Toast.LENGTH_LONG).show();
            try {
                Intent intent = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(activity, "无法打开授权页，请在系统设置里允许本应用安装未知应用",
                        Toast.LENGTH_LONG).show();
            }
            if (listener != null) {
                listener.onFinished(false);
            }
            return;
        }
        postStatus(activity, listener, "下载中 0%");
        final String url = apkUrl;
        new Thread(new Runnable() {
            @Override
            public void run() {
                File apkFile = null;
                String error = null;
                try {
                    apkFile = downloadApk(activity, url, version, listener);
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final File file = apkFile;
                final String err = error;
                // 0.1990：安装改后台线程跑（同 XR 2.0.28）。0.1989 是在主线程调安装，
                // 会话写 APK+fsync 全占主线程，Activity 一销毁/切后台就容易卡在
                // “下载完成，正在打开安装”没下文。2026-12-11：下载完只回下载完成，
                // 安装等用户在对话框里点“安装”再调 installApk。
                if (file == null) {
                    postStatus(activity, listener, "下载失败，请稍后再试"
                            + (err == null || err.isEmpty() ? "" : "（" + err + "）"));
                    postFinished(activity, listener, false);
                    return;
                }
                // 2026-12-11：下载完不再自动装——会话安装在 MIUI 上走不通（无确认框直接失败）。
                // 改由界面弹对话框，用户点“安装”才装；这里只回下载完成，安装等用户确认。
                logInstallStep(activity, "downloaded " + file.getName()
                        + " (" + file.length() + " bytes)");
                postStatus(activity, listener, "下载完成");
                postDownloaded(activity, listener, file, version);
            }
        }, "smm-update-download").start();
    }

    /** 该版本已下载好的 APK（在 updates 目录里、非空）；没有返回 null。供“有新版”点第二次时直接弹安装框、不重下。 */
    public static File getDownloadedApkFile(Context context, String version) {
        try {
            File dir = new File(context.getExternalFilesDir("updates"), "");
            if (dir == null) {
                return null;
            }
            String fileName = "Sesame-M-Mod-Normal-arm64-v8a-"
                    + (version == null || version.isEmpty() ? "latest" : version) + ".apk";
            File file = new File(dir, fileName);
            if (file.exists() && file.length() > 0) {
                return file;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * 用户在下载完成对话框里点“安装”后调这里。
     * <p>先走系统安装器（FileProvider content:// intent，用户在安装器里点确认；
     * 主用户上最稳）。intent 打不开时（如分身用户）回落到会话 API。
     */
    public static void installApk(final Activity activity, final File apkFile,
                                  final Listener listener) {
        if (activity == null || activity.isFinishing() || apkFile == null || !apkFile.exists()) {
            postStatus(activity, listener, "安装文件不存在，请重新下载");
            postFinished(activity, listener, false);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (installViaIntent(activity, apkFile, listener)) {
                    return;
                }
                installViaSession(activity, apkFile, listener);
            }
        }, "smm-update-install").start();
    }

    /** 下载完成回调：一律转回主线程再调 listener。 */
    private static void postDownloaded(final Activity activity, final Listener listener,
                                       final File apkFile, final String version) {
        if (activity == null || listener == null) {
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing()) {
                    return;
                }
                listener.onDownloaded(apkFile, version, apkFile.length());
            }
        });
    }

    /**
     * 下 APK：gh-proxy 优先（平时交付走的就是它）、直连兜底；
     * 302 跳转手动跟（显式代理/加速要每跳都带上，HttpURLConnection 的自动跟跳
     * 不保证用同一个地址）。
     */
    private static File downloadApk(Activity activity, String apkUrl, String version,
                                    final Listener listener) throws Exception {
        File dir = new File(activity.getExternalFilesDir("updates"), "");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("无法创建下载目录");
        }
        String fileName = "Sesame-M-Mod-Normal-arm64-v8a-"
                + (version == null || version.isEmpty() ? "latest" : version) + ".apk";
        File outFile = new File(dir, fileName);
        // 候选地址：gh-proxy 优先，直连兜底
        String[] candidates = new String[]{toGhProxyUrl(apkUrl), apkUrl};
        Exception lastError = null;
        for (String candidate : candidates) {
            try {
                downloadOne(activity, candidate, outFile, listener);
                return outFile;
            } catch (Exception e) {
                lastError = e;
                if (outFile.exists()) {
                    outFile.delete();
                }
            }
        }
        if (lastError != null) {
            throw lastError;
        }
        throw new Exception("下载失败");
    }

    /** 直链前面拼 gh-proxy（平时交付走的就是它）；已经是代理地址时原样返回 */
    private static String toGhProxyUrl(String directUrl) {
        if (directUrl == null || directUrl.isEmpty()) {
            return directUrl;
        }
        if (directUrl.startsWith("https://gh-proxy.org/")) {
            return directUrl;
        }
        return "https://gh-proxy.org/" + directUrl;
    }

    /** 从单个地址下载，手动跟 302（最多 5 跳），每 5% 回报一次进度 */
    private static void downloadOne(Activity activity, String apkUrl, File outFile,
                                    final Listener listener) throws Exception {
        String url = apkUrl;
        HttpURLConnection conn = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            for (int hop = 0; hop < 5; hop++) {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15_000);
                conn.setReadTimeout(30_000);
                conn.setRequestProperty("User-Agent", "Sesame-M-Mod");
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.isEmpty()) {
                        throw new Exception("下载跳转无地址");
                    }
                    url = loc;
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new Exception("HTTP " + code);
                }
                break;
            }
            if (conn == null) {
                throw new Exception("跳转次数过多");
            }
            long total = conn.getContentLengthLong();
            in = conn.getInputStream();
            out = new FileOutputStream(outFile);
            byte[] buf = new byte[8192];
            long done = 0;
            int lastPct = -1;
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                done += n;
                if (total > 0) {
                    int pct = (int) Math.min(100, done * 100 / total);
                    if (pct != lastPct && pct % 5 == 0) {
                        lastPct = pct;
                        final int p = pct;
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (!activity.isFinishing()) {
                                    postStatus(activity, listener, "下载中 " + p + "%");
                                }
                            }
                        });
                    }
                }
            }
            out.flush();
            if (total > 0 && done < total) {
                throw new Exception("下载不完整");
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 会话 API 安装：建会话 → 把 APK 流写进去 → 提交（系统弹确认/报结果）。成功返回 true。 */
    private static boolean installViaSession(Activity activity, File apkFile,
                                             Listener listener) {
        android.content.pm.PackageInstaller installer =
                activity.getPackageManager().getPackageInstaller();
        android.content.pm.PackageInstaller.Session session = null;
        int sessionId = -1;
        try {
            android.content.pm.PackageInstaller.SessionParams params =
                    new android.content.pm.PackageInstaller.SessionParams(
                            android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sessionId = installer.createSession(params);
            logInstallStep(activity, "session " + sessionId + " created");
            session = installer.openSession(sessionId);
            java.io.InputStream in = null;
            java.io.OutputStream out = null;
            try {
                in = new java.io.FileInputStream(apkFile);
                out = session.openWrite("package", 0, apkFile.length());
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (Exception ignored) {
                    }
                }
                if (in != null) {
                    try {
                        in.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            logInstallStep(activity, "session " + sessionId + " wrote "
                    + apkFile.length() + " bytes");
            Intent resultIntent = new Intent(InstallResultReceiver.ACTION_INSTALL_RESULT);
            resultIntent.setPackage(activity.getPackageName());
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags |= android.app.PendingIntent.FLAG_MUTABLE;
            }
            android.app.PendingIntent pending = android.app.PendingIntent.getBroadcast(
                    activity, sessionId, resultIntent, flags);
            session.commit(pending.getIntentSender());
            logInstallStep(activity, "session " + sessionId + " committed");
            postFinished(activity, listener, true);
            // 0.1990 看门狗（同 XR 2.0.28）：提交后 30 秒还没收到安装结果
            // （接收器会记一笔），就明说“安装没有回音”，让用户点横幅重试/
            // 手动安装，不再静默卡住。
            startInstallWatchdog(activity, sessionId, apkFile, listener);
            return true;
        } catch (Exception e) {
            if (session != null) {
                try {
                    session.abandon();
                } catch (Exception ignored) {
                }
            }
            logInstallStep(activity, "session " + sessionId + " failed: " + e);
            postStatus(activity, listener, "会话安装失败（"
                    + (e.getMessage() == null ? "" : e.getMessage()) + "）");
            postFinished(activity, listener, false);
            return false;
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 看门狗：提交后 WATCHDOG_MS 还没收到安装结果，就明说没回音（不再静默卡住）。 */
    private static void startInstallWatchdog(final Activity activity, final int sessionId,
                                             final File apkFile, final Listener listener) {
        final Context appContext = activity.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(WATCHDOG_MS);
                } catch (InterruptedException ignored) {
                    return;
                }
                if (hasInstallResult(appContext, sessionId)) {
                    return;
                }
                logInstallStep(appContext, "session " + sessionId
                        + " no result in " + (WATCHDOG_MS / 1000) + "s");
                postStatus(activity, listener, "安装没有回音（系统没回结果），"
                        + "请点横幅重试，或到设置里手动安装");
                postFinished(activity, listener, false);
            }
        }, "smm-update-watchdog").start();
    }

    /** 兜底：FileProvider content:// URI 交给系统安装器（主用户上能用；分身不走这路）。成功返回 true。 */
    private static boolean installViaIntent(Activity activity, File apkFile,
                                            Listener listener) {
        try {
            logInstallStep(activity, "fallback to FileProvider intent");
            Uri uri = FileProvider.getUriForFile(
                    activity, activity.getPackageName() + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            postFinished(activity, listener, true);
            return true;
        } catch (Exception e) {
            logInstallStep(activity, "FileProvider intent failed: " + e);
            postStatus(activity, listener, "无法打开安装器：" + e.getMessage());
            postFinished(activity, listener, false);
            return false;
        }
    }

    /** 打开 Release 页（没 APK 直链时的回落；releaseUrl 为空则打开 Releases 首页）。 */
    public static void openReleasePage(Activity activity, String releaseUrl) {
        String url = releaseUrl == null || releaseUrl.isEmpty()
                ? "https://github.com/TimouL/Sesame-m-mod/releases"
                : releaseUrl;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(activity, "无法打开浏览器：" + url, Toast.LENGTH_LONG).show();
        }
    }

    /** 状态回调：0.1990 起安装在后台线程跑，这里一律转回主线程再调 listener。 */
    private static void postStatus(final Activity activity, final Listener listener,
                                   final String text) {
        if (activity == null || listener == null) {
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing()) {
                    return;
                }
                listener.onStatus(text);
            }
        });
    }

    /** 完成回调：同 postStatus，一律转回主线程。 */
    private static void postFinished(final Activity activity, final Listener listener,
                                     final boolean ok) {
        if (activity == null || listener == null) {
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing()) {
                    return;
                }
                listener.onFinished(ok);
            }
        });
    }
}
