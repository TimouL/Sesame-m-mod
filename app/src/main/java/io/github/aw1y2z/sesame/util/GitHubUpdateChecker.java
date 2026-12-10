package io.github.aw1y2z.sesame.util;

import io.github.aw1y2z.sesame.data.ViewAppInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * GitHub 更新检测（0.1973，照 Sesame-F 的 GitHubUpdateChecker、Sesame-GR v2.0.3 的思路）。
 * <p>拉取本仓库（TimouL/Sesame-m-mod）的最新 Release，与当前版本号比较：
 * 有新版时回调界面，在首页横幅正中显示「有新版」，点它打开最新 Release 页面
 * （在浏览器里看更新内容、下 APK）。
 * <p>版本号是 mod 的 {@code 0.NNNN}（如 0.1972）：按数字段比较，0.1972 &gt; 0.1971。
 * 只认正式版（跳过 draft 与 prerelease），解析失败时不误报。
 * <p>只检测、不自动下载安装：点「有新版」打开浏览器，由用户自己下 APK、安装。
 * （手机直连 GitHub 慢时，可复制链接走 gh-proxy 下，和平时交付一样。）
 */
public final class GitHubUpdateChecker {

    /** 本仓库的 GitHub 地址；发版改仓库时只改这里 */
    private static final String RELEASES_API =
            "https://api.github.com/repos/TimouL/Sesame-m-mod/releases?per_page=20";

    private static final String FALLBACK_RELEASES_URL =
            "https://github.com/TimouL/Sesame-m-mod/releases/latest";

    /** 最新 Release 页面；检测成功后填充，供「有新版」打开 */
    private static volatile String latestReleaseUrl;

    /** 最新版 APK 下载地址；检测成功后填充（应用内下载安装用） */
    private static volatile String latestApkUrl;

    /** 最新版版本号（如 0.1989）；检测成功后填充，下载文件名用 */
    private static volatile String latestVersion;

    private GitHubUpdateChecker() {
    }

    public static String getLatestReleaseUrl() {
        return latestReleaseUrl;
    }

    public static String getLatestApkUrl() {
        return latestApkUrl;
    }

    public static String getLatestVersion() {
        return latestVersion;
    }

    /** 更新检查结果。 */
    public enum UpdateCheckResult {
        /** 有新版 */
        FOUND,
        /** 已是最新版 */
        UP_TO_DATE,
        /** 检测失败（网络异常、解析失败等） */
        FAILED
    }

    /** 更新检查回调：无论结果如何都回调一次（后台线程，调用方负责切到主线程）。 */
    public interface UpdateCheckCallback {
        void onResult(UpdateCheckResult result);
    }

    /**
     * 后台线程检测更新；无论结果如何都回调一次，调用方负责切到主线程刷新界面。
     * （首页下拉刷新用：没新版、检测失败时也要回调，好让转圈停下来。）
     *
     * @param callback 检测结果回调；可为空
     */
    public static void checkUpdateWithResult(final UpdateCheckCallback callback) {
        final String currentVersion = ViewAppInfo.getAppVersion();
        if (currentVersion == null || currentVersion.isEmpty()) {
            if (callback != null) {
                callback.onResult(UpdateCheckResult.FAILED);
            }
            return;
        }
        new Thread(() -> {
            UpdateCheckResult result = UpdateCheckResult.FAILED;
            try {
                String json = httpGet(RELEASES_API);
                if (json != null) {
                    JSONArray releases = new JSONArray(json);
                    JSONObject newestRelease = null;
                    String newestVersion = null;
                    for (int i = 0; i < releases.length(); i++) {
                        JSONObject candidate = releases.optJSONObject(i);
                        if (candidate == null || candidate.optBoolean("draft", false)
                                || candidate.optBoolean("prerelease", false)) {
                            continue;
                        }
                        String tag = candidate.optString("tag_name", "");
                        String version = stripV(tag);
                        if (version.isEmpty() || parseVersion(version) == null) {
                            continue;
                        }
                        // 不能依赖接口返回顺序：按版本号取最大的。
                        if (newestRelease == null || compareVersions(version, newestVersion) > 0) {
                            newestRelease = candidate;
                            newestVersion = version;
                        }
                    }
                    if (newestRelease == null) {
                        result = UpdateCheckResult.FAILED;
                    } else if (isUpdateAvailable(currentVersion, newestVersion)) {
                        String url = newestRelease.optString("html_url", "");
                        latestReleaseUrl = url.isEmpty() ? FALLBACK_RELEASES_URL : url;
                        latestApkUrl = findNormalApkUrl(newestRelease.optJSONArray("assets"));
                        latestVersion = newestVersion;
                        result = UpdateCheckResult.FOUND;
                    } else {
                        result = UpdateCheckResult.UP_TO_DATE;
                    }
                }
            } catch (Throwable t) {
                Log.error("check update failed: " + t.getMessage());
                result = UpdateCheckResult.FAILED;
            }
            if (callback != null) {
                callback.onResult(result);
            }
        }, "check-update").start();
    }

    /**
     * 后台线程检测更新；发现新版时回调，调用方负责切到主线程刷新界面。
     * （onCreate 用；检测失败或已是最新时不回调。）
     *
     * @param onUpdated 检测到新版后的回调；检测失败不回调
     */
    public static void checkUpdate(final Runnable onUpdated) {
        checkUpdateWithResult(result -> {
            if (result == UpdateCheckResult.FOUND && onUpdated != null) {
                onUpdated.run();
            }
        });
    }

    /**
     * 从 Release 的 Assets 里挑 APK：优先 Normal 签名包（mod 发版的
     * Sesame-M-Mod-Normal-arm64-v8a-*.apk），没有就退回任意 apk；一个都没有返回 null。
     */
    private static String findNormalApkUrl(JSONArray assets) {
        if (assets == null) {
            return null;
        }
        String fallback = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "");
            String downloadUrl = asset.optString("browser_download_url", "");
            if (downloadUrl.isEmpty() || !name.endsWith(".apk")) {
                continue;
            }
            if (name.contains("Normal")) {
                return downloadUrl;
            }
            if (fallback == null) {
                fallback = downloadUrl;
            }
        }
        return fallback;
    }

    /** 当前版本是否落后于最新 Release */
    private static boolean isUpdateAvailable(String currentVersion, String latestVersion) {
        return compareVersions(latestVersion, currentVersion) > 0;
    }

    /** 返回 left 与 right 的版本大小关系；无法解析时返回 0，避免误报更新。 */
    private static int compareVersions(String leftVersion, String rightVersion) {
        String left = stripV(leftVersion == null ? "" : leftVersion);
        String right = stripV(rightVersion == null ? "" : rightVersion);
        List<Integer> leftParts = parseVersion(left);
        List<Integer> rightParts = parseVersion(right);
        if (leftParts == null || rightParts == null) {
            return 0;
        }
        int length = Math.max(leftParts.size(), rightParts.size());
        for (int i = 0; i < length; i++) {
            int leftValue = i < leftParts.size() ? leftParts.get(i) : 0;
            int rightValue = i < rightParts.size() ? rightParts.get(i) : 0;
            if (leftValue != rightValue) {
                return Integer.compare(leftValue, rightValue);
            }
        }
        return 0;
    }

    private static String stripV(String version) {
        String result = version.trim();
        while (result.startsWith("v") || result.startsWith("V")) {
            result = result.substring(1);
        }
        return result;
    }

    /**
     * 把版本号拆成可比较的整数序列：{@code 0.1972} → {@code [0, 1972]}。
     * 非数字段返回 null（视为检测不到更新，不误报）。
     * 2026-12-11：先去掉 {@code -dev} 这类后缀再拆——dev 包的 versionName 是
     * {@code 0.1992-dev}，旧写法整个 token 不全是数字就返回 null，装了 dev 包
     * 的手机永远比不出新版、更新检测直接当成已是最新。
     */
    private static List<Integer> parseVersion(String version) {
        String stripped = version;
        int dash = stripped.indexOf('-');
        if (dash >= 0) {
            stripped = stripped.substring(0, dash);
        }
        List<Integer> parts = new ArrayList<>();
        String[] tokens = stripped.split("\\.");
        for (String token : tokens) {
            String trimmed = token.trim();
            if (trimmed.isEmpty() || !trimmed.matches("\\d+")) {
                return null;
            }
            parts.add(Integer.parseInt(trimmed));
        }
        return parts;
    }

    private static String httpGet(String urlString) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(15_000);
            InputStream inputStream = connection.getInputStream();
            try {
                StringBuilder builder = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(inputStream))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        builder.append(line);
                    }
                }
                return builder.toString();
            } finally {
                inputStream.close();
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
