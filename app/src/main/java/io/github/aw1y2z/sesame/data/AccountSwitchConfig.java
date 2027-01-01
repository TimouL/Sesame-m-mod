package io.github.aw1y2z.sesame.data;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 自动切换登录账号的全局配置，统一保存在 config/config_common.json。
 *
 * 该文件不区分账号，模块 App 与支付宝注入进程共用同一份：
 * accountSwitchEnabled              是否开启自动切换登录账号
 * accountSwitchIntervalMinutes      切号等待间隔(分钟，0=当前账号任务跑完立即切)
 * accountSwitchRoundIntervalMinutes 切号轮次间隔(分钟，0=不等待)
 * accountSwitchAccounts             账号列表，顺序即切号顺序，循环执行
 * accountSwitchFinalAccountUid      常态保持账号(一轮走完后切入该账号，再等轮次间隔)
 * accountSwitchScheduleTimes        切换账号定时执行时间点，如 ["0800","2000"]
 * accountSwitchDailyRoundLimit      全天切号轮次上限(轮/天，0=不限)；到上限后停在轮收尾账号上等到午夜
 * 账号列表里每个账号还有一个 switchEnabled 开关（默认开）：关掉的账号不参与轮换，
 * 不切过去，一轮里也不算它；常态账号关掉时走「保持账号不可用」的兜底。
 * autoSlideCaptchaEnabled           自动处理滑动/拼图验证
 * unlockAccountLimitEnabled         解除登录账号数量限制
 * keepAliveEnabled                  保活服务（守护服务 + 开机重建 + 唤醒）
 * keepAliveWakeAccessibilityEnabled 无障碍唤醒（唤醒时优先用无障碍拉起）
 * keepAliveWakeAlarmEnabled         闹钟唤醒（无障碍不可用时的兜底）
 * giteeTeamRepo                     合种中转 Gitee 私有库（owner/repo）
 * giteeTeamPath                     合种中转 JSON 文件路径（默认 team.json）
 * giteeTeamToken                    合种中转 Gitee Token（队长写、队员读共用；绝不记日志）
 * githubLogToken                    日志上传 GitHub PAT（细粒度，只给 xr-reverse 的 contents:write + issues:write；绝不记日志）
 * githubLogLastUpload               日志上传上次成功摘要（如 2026-12-10 21:50 · issue #12）
 * githubLogLastIssueUrl             日志上传上次成功的 issue 链接
 *
 * 任意一项保存时都会把全部配置一起写回，避免多个字段分别落盘互相覆盖。
 */
public final class AccountSwitchConfig {

    public static final String FILE_NAME = "config_common.json";

    private static final String TAG = AccountSwitchConfig.class.getSimpleName();
    private static final int MAX_INTERVAL_MINUTES = 24 * 60;
    /** 切号轮次间隔默认值（分钟）：0.1949 起默认 120，避免轮次间隔为 0 时快速频繁切号 */
    public static final int DEFAULT_ROUND_INTERVAL_MINUTES = 120;
    /** 切号轮次间隔最低值（分钟）：0.1949 起最低 60；切号间隔不受此限，仍可为 0 */
    public static final int MIN_ROUND_INTERVAL_MINUTES = 60;
    /** 全天切号轮次上限的最大值（0 = 不限）；一轮最快也要几分钟，1000 远超实际可达值 */
    public static final int MAX_DAILY_ROUND_LIMIT = 1000;
    /** 读缓存有效期：任务与界面都会高频读取，过期后重新读盘 */
    private static final long CACHE_TTL_MILLIS = 1000L;

    private static final Object LOCK = new Object();

    private static volatile Snapshot cache;
    private static volatile long cacheModified = Long.MIN_VALUE;
    private static volatile long cacheTime;

    private AccountSwitchConfig() {
    }

    public static File getFile() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, FILE_NAME);
    }

    /** 读取配置（1 秒内复用缓存） */
    public static Snapshot read() {
        File file = getFile();
        long modified = file.exists() ? file.lastModified() : -1;
        long now = System.currentTimeMillis();
        Snapshot value = cache;
        if (value != null && modified == cacheModified && now - cacheTime < CACHE_TTL_MILLIS) {
            return value.copy();
        }
        synchronized (LOCK) {
            value = cache;
            if (value != null && modified == cacheModified
                    && System.currentTimeMillis() - cacheTime < CACHE_TTL_MILLIS) {
                return value.copy();
            }
            Snapshot loaded = load(file);
            cache = loaded;
            cacheModified = file.exists() ? file.lastModified() : -1;
            cacheTime = System.currentTimeMillis();
            return loaded.copy();
        }
    }

    /** 绕过缓存读取磁盘最新内容，用于写盘前合并其它进程的改动 */
    public static Snapshot readFresh() {
        synchronized (LOCK) {
            File file = getFile();
            Snapshot loaded = load(file);
            cache = loaded;
            cacheModified = file.exists() ? file.lastModified() : -1;
            cacheTime = System.currentTimeMillis();
            return loaded.copy();
        }
    }

    public static boolean isAccountSwitchEnabled() {
        try {
            return read().isAccountSwitchEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否开启切号演练模式（只记录计划，不真正切换），默认关闭 */
    public static boolean isAccountSwitchDryRun() {
        try {
            return read().isAccountSwitchDryRun();
        } catch (Throwable t) {
            return false;
        }
    }

    public static synchronized boolean setAccountSwitchDryRun(boolean dryRun) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchDryRun(dryRun);
        return write(snapshot);
    }

    public static int getAccountSwitchIntervalMinutes() {
        try {
            return read().getAccountSwitchIntervalMinutes();
        } catch (Throwable t) {
            return 0;
        }
    }

    public static int getAccountSwitchRoundIntervalMinutes() {
        try {
            return read().getAccountSwitchRoundIntervalMinutes();
        } catch (Throwable t) {
            return DEFAULT_ROUND_INTERVAL_MINUTES;
        }
    }

    /** 全天切号轮次上限（轮/天，0 = 不限） */
    public static int getAccountSwitchDailyRoundLimit() {
        try {
            return read().getAccountSwitchDailyRoundLimit();
        } catch (Throwable t) {
            return 0;
        }
    }

    public static List<Account> getAccountSwitchAccounts() {
        try {
            return read().getAccountSwitchAccounts();
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    public static String getAccountSwitchFinalAccountUid() {
        try {
            return read().getAccountSwitchFinalAccountUid();
        } catch (Throwable t) {
            return "";
        }
    }

    public static List<String> getAccountSwitchScheduleTimes() {
        try {
            return read().getAccountSwitchScheduleTimes();
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    public static synchronized boolean setAccountSwitchEnabled(boolean enabled) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchEnabled(enabled);
        return write(snapshot);
    }

    public static synchronized boolean setAccountSwitchIntervalMinutes(int minutes) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchIntervalMinutes(clampMinutes(minutes));
        return write(snapshot);
    }

    public static synchronized boolean setAccountSwitchRoundIntervalMinutes(int minutes) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchRoundIntervalMinutes(clampRoundIntervalMinutes(minutes));
        return write(snapshot);
    }

    public static synchronized boolean setAccountSwitchDailyRoundLimit(int limit) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchDailyRoundLimit(clampDailyRoundLimit(limit));
        return write(snapshot);
    }

    /** 按传入顺序整体替换账号列表（界面上下移动后保存） */
    public static synchronized boolean setAccountSwitchAccounts(List<Account> accounts) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchAccounts(normalize(accounts));
        return write(snapshot);
    }

    public static synchronized boolean setAccountSwitchFinalAccountUid(String uid) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchFinalAccountUid(uid);
        return write(snapshot);
    }

    public static synchronized boolean setAccountSwitchScheduleTimes(List<String> times) {
        Snapshot snapshot = readFresh();
        snapshot.setAccountSwitchScheduleTimes(normalizeScheduleTimes(times));
        return write(snapshot);
    }

    /** 是否自动处理滑动/拼图验证（默认开启） */
    public static boolean isAutoSlideCaptchaEnabled() {
        try {
            return read().isAutoSlideCaptchaEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 是否解除登录账号数量限制（默认开启） */
    public static boolean isUnlockAccountLimitEnabled() {
        try {
            return read().isUnlockAccountLimitEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 是否开启保活服务（默认开启）：守护服务常驻 + 开机重建 + 支付宝被杀后唤醒 */
    public static boolean isKeepAliveEnabled() {
        try {
            return read().isKeepAliveEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * 是否需要保护本地账号登录记录。
     * 解除账号数量限制或自动切号任一开启时都必须保护，
     * 否则账号超过 5 个会被账号管理页清理，导致切号列表失效。
     */
    public static boolean isAccountListProtected() {
        return isUnlockAccountLimitEnabled() || isAccountSwitchEnabled();
    }

    public static synchronized boolean setAutoSlideCaptchaEnabled(boolean enabled) {
        Snapshot snapshot = readFresh();
        snapshot.setAutoSlideCaptchaEnabled(enabled);
        return write(snapshot);
    }

    public static synchronized boolean setUnlockAccountLimitEnabled(boolean enabled) {
        Snapshot snapshot = readFresh();
        snapshot.setUnlockAccountLimitEnabled(enabled);
        return write(snapshot);
    }

    public static synchronized boolean setKeepAliveEnabled(boolean enabled) {
        Snapshot snapshot = readFresh();
        snapshot.setKeepAliveEnabled(enabled);
        return write(snapshot);
    }

    /** 无障碍唤醒是否开启（默认开启）：唤醒时优先用无障碍服务拉起支付宝 */
    public static boolean isKeepAliveWakeAccessibilityEnabled() {
        try {
            return read().isKeepAliveWakeAccessibilityEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    public static synchronized boolean setKeepAliveWakeAccessibilityEnabled(boolean enabled) {
        Snapshot snapshot = readFresh();
        snapshot.setKeepAliveWakeAccessibilityEnabled(enabled);
        return write(snapshot);
    }

    /** 闹钟唤醒是否开启（默认开启）：无障碍不可用时用精确闹钟拉起支付宝 */
    public static boolean isKeepAliveWakeAlarmEnabled() {
        try {
            return read().isKeepAliveWakeAlarmEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    public static synchronized boolean setKeepAliveWakeAlarmEnabled(boolean enabled) {
        Snapshot snapshot = readFresh();
        snapshot.setKeepAliveWakeAlarmEnabled(enabled);
        return write(snapshot);
    }

    /** 合种中转 Gitee 私有库（owner/repo），默认空。 */
    public static String getGiteeTeamRepo() {
        try {
            return read().getGiteeTeamRepo();
        } catch (Throwable t) {
            return "";
        }
    }

    public static synchronized boolean setGiteeTeamRepo(String repo) {
        Snapshot snapshot = readFresh();
        snapshot.setGiteeTeamRepo(repo);
        return write(snapshot);
    }

    /** 合种中转 JSON 文件路径，默认 team.json。 */
    public static String getGiteeTeamPath() {
        try {
            return read().getGiteeTeamPath();
        } catch (Throwable t) {
            return "team.json";
        }
    }

    public static synchronized boolean setGiteeTeamPath(String path) {
        Snapshot snapshot = readFresh();
        snapshot.setGiteeTeamPath(path);
        return write(snapshot);
    }

    /** 合种中转 Gitee Token（队长写、队员读共用），默认空；绝不记日志。 */
    public static String getGiteeTeamToken() {
        try {
            return read().getGiteeTeamToken();
        } catch (Throwable t) {
            return "";
        }
    }

    public static synchronized boolean setGiteeTeamToken(String token) {
        Snapshot snapshot = readFresh();
        snapshot.setGiteeTeamToken(token);
        return write(snapshot);
    }

    /** 日志上传 GitHub PAT，默认空；绝不记日志。 */
    public static String getGithubLogToken() {
        try {
            return read().getGithubLogToken();
        } catch (Throwable t) {
            return "";
        }
    }

    public static synchronized boolean setGithubLogToken(String token) {
        Snapshot snapshot = readFresh();
        snapshot.setGithubLogToken(token);
        return write(snapshot);
    }

    /** 日志上传上次成功摘要，默认空。 */
    public static String getGithubLogLastUpload() {
        try {
            return read().getGithubLogLastUpload();
        } catch (Throwable t) {
            return "";
        }
    }

    public static synchronized boolean setGithubLogLastUpload(String text) {
        Snapshot snapshot = readFresh();
        snapshot.setGithubLogLastUpload(text);
        return write(snapshot);
    }

    /** 日志上传上次成功的 issue 链接，默认空。 */
    public static String getGithubLogLastIssueUrl() {
        try {
            return read().getGithubLogLastIssueUrl();
        } catch (Throwable t) {
            return "";
        }
    }

    public static synchronized boolean setGithubLogLastIssueUrl(String url) {
        Snapshot snapshot = readFresh();
        snapshot.setGithubLogLastIssueUrl(url);
        return write(snapshot);
    }

    /**
     * 模块启动时把支付宝已登录账号合并进配置：已有账号保持原位置，新账号追加到末尾。
     */
    public static synchronized boolean mergeHostAccounts(List<Account> hostAccounts) {
        if (hostAccounts == null || hostAccounts.isEmpty()) {
            return false;
        }
        Snapshot snapshot = readFresh();
        LinkedHashMap<String, Account> merged = new LinkedHashMap<>();
        for (Account account : snapshot.getAccountSwitchAccounts()) {
            if (account != null && isValidUid(account.getUid())) {
                merged.put(account.getUid(), account);
            }
        }
        boolean changed = false;
        for (Account host : hostAccounts) {
            if (host == null || !isValidUid(host.getUid())) {
                continue;
            }
            Account existing = merged.get(host.getUid());
            if (existing == null) {
                merged.put(host.getUid(), new Account(host.getUid(), host.getLoginId(), host.getName()));
                changed = true;
                continue;
            }
            if (!StringUtil.isEmpty(host.getLoginId())
                    && !host.getLoginId().equals(existing.getLoginId())) {
                existing.setLoginId(host.getLoginId());
                changed = true;
            }
            if (!StringUtil.isEmpty(host.getName()) && !host.getName().equals(existing.getName())) {
                existing.setName(host.getName());
                changed = true;
            }
        }
        if (!changed) {
            return true;
        }
        snapshot.setAccountSwitchAccounts(new ArrayList<>(merged.values()));
        return write(snapshot);
    }

    private static Snapshot load(File file) {
        Snapshot snapshot = new Snapshot();
        if (file == null || !file.exists() || !file.isFile()) {
            // 文件不存在：账号列表由调度器在后台线程补全，避免在主线程反射调用支付宝服务导致宿主卡死
            return snapshot;
        }
        String text = FileUtil.readFromFile(file);
        if (StringUtil.isEmpty(text)) {
            return snapshot;
        }
        try {
            JSONObject json = new JSONObject(text);
            snapshot.setAccountSwitchEnabled(json.optBoolean("accountSwitchEnabled", false));
            snapshot.setAccountSwitchDryRun(json.optBoolean("accountSwitchDryRun", false));
            snapshot.setAccountSwitchIntervalMinutes(
                    clampMinutes(json.optInt("accountSwitchIntervalMinutes", 0)));
            snapshot.setAccountSwitchOvertimeLimitMinutes(
                    clampMinutes(json.optInt("accountSwitchOvertimeLimitMinutes", 5)));
            snapshot.setAccountSwitchRoundIntervalMinutes(
                    clampRoundIntervalMinutes(json.optInt("accountSwitchRoundIntervalMinutes",
                            DEFAULT_ROUND_INTERVAL_MINUTES)));
            snapshot.setAccountSwitchDailyRoundLimit(
                    clampDailyRoundLimit(json.optInt("accountSwitchDailyRoundLimit", 0)));
            snapshot.setAccountSwitchFinalAccountUid(
                    json.optString("accountSwitchFinalAccountUid", ""));
            List<String> scheduleTimes = new ArrayList<>();
            JSONArray scheduleArray = json.optJSONArray("accountSwitchScheduleTimes");
            if (scheduleArray != null) {
                for (int i = 0; i < scheduleArray.length(); i++) {
                    Object item = scheduleArray.opt(i);
                    if (item != null) {
                        scheduleTimes.add(String.valueOf(item));
                    }
                }
            }
            snapshot.setAccountSwitchScheduleTimes(scheduleTimes);
            snapshot.setAutoSlideCaptchaEnabled(json.optBoolean("autoSlideCaptchaEnabled", true));
            snapshot.setUnlockAccountLimitEnabled(json.optBoolean("unlockAccountLimitEnabled", true));
            snapshot.setKeepAliveEnabled(json.optBoolean("keepAliveEnabled", true));
            snapshot.setKeepAliveWakeAccessibilityEnabled(json.optBoolean("keepAliveWakeAccessibilityEnabled", true));
            snapshot.setKeepAliveWakeAlarmEnabled(json.optBoolean("keepAliveWakeAlarmEnabled", true));
            snapshot.setGiteeTeamRepo(json.optString("giteeTeamRepo", ""));
            snapshot.setGiteeTeamPath(json.optString("giteeTeamPath", "team.json"));
            snapshot.setGiteeTeamToken(json.optString("giteeTeamToken", ""));
            snapshot.setGithubLogToken(json.optString("githubLogToken", ""));
            snapshot.setGithubLogLastUpload(json.optString("githubLogLastUpload", ""));
            snapshot.setGithubLogLastIssueUrl(json.optString("githubLogLastIssueUrl", ""));
            JSONArray array = json.optJSONArray("accountSwitchAccounts");
            List<Account> accounts = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    Object item = array.opt(i);
                    if (item instanceof JSONObject) {
                        JSONObject object = (JSONObject) item;
                        // 老数据没有 switchEnabled 字段时默认 true（参与切号），不静默排除已有账号
                        accounts.add(new Account(
                                object.optString("uid", null),
                                object.optString("loginId", null),
                                object.optString("name", null),
                                object.optBoolean("switchEnabled", true)));
                    } else if (item != null) {
                        accounts.add(new Account(String.valueOf(item), null, null));
                    }
                }
            }
            snapshot.setAccountSwitchAccounts(normalize(accounts));
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#解析 config_common.json 失败", t);
            snapshot.setAccountSwitchAccounts(new ArrayList<>());
        }
        return snapshot;
    }

    private static boolean write(Snapshot snapshot) {
        try {
            JSONObject json = new JSONObject();
            json.put("accountSwitchEnabled", snapshot.isAccountSwitchEnabled());
            json.put("accountSwitchDryRun", snapshot.isAccountSwitchDryRun());
            json.put("accountSwitchIntervalMinutes",
                    clampMinutes(snapshot.getAccountSwitchIntervalMinutes()));
            json.put("accountSwitchOvertimeLimitMinutes",
                    clampMinutes(snapshot.getAccountSwitchOvertimeLimitMinutes()));
            json.put("accountSwitchRoundIntervalMinutes",
                    clampRoundIntervalMinutes(snapshot.getAccountSwitchRoundIntervalMinutes()));
            json.put("accountSwitchDailyRoundLimit",
                    clampDailyRoundLimit(snapshot.getAccountSwitchDailyRoundLimit()));
            json.put("accountSwitchFinalAccountUid",
                    snapshot.getAccountSwitchFinalAccountUid());
            JSONArray scheduleArray = new JSONArray();
            for (String time : snapshot.getAccountSwitchScheduleTimes()) {
                scheduleArray.put(time);
            }
            json.put("accountSwitchScheduleTimes", scheduleArray);
            json.put("autoSlideCaptchaEnabled", snapshot.isAutoSlideCaptchaEnabled());
            json.put("unlockAccountLimitEnabled", snapshot.isUnlockAccountLimitEnabled());
            json.put("keepAliveEnabled", snapshot.isKeepAliveEnabled());
            json.put("keepAliveWakeAccessibilityEnabled", snapshot.isKeepAliveWakeAccessibilityEnabled());
            json.put("keepAliveWakeAlarmEnabled", snapshot.isKeepAliveWakeAlarmEnabled());
            json.put("giteeTeamRepo", snapshot.getGiteeTeamRepo());
            json.put("giteeTeamPath", snapshot.getGiteeTeamPath());
            json.put("giteeTeamToken", snapshot.getGiteeTeamToken());
            json.put("githubLogToken", snapshot.getGithubLogToken());
            json.put("githubLogLastUpload", snapshot.getGithubLogLastUpload());
            json.put("githubLogLastIssueUrl", snapshot.getGithubLogLastIssueUrl());
            JSONArray array = new JSONArray();
            for (Account account : snapshot.getAccountSwitchAccounts()) {
                JSONObject object = new JSONObject();
                object.put("uid", account.getUid());
                if (!StringUtil.isEmpty(account.getLoginId())) {
                    object.put("loginId", account.getLoginId());
                }
                if (!StringUtil.isEmpty(account.getName())) {
                    object.put("name", account.getName());
                }
                object.put("switchEnabled", account.isSwitchEnabled());
                array.put(object);
            }
            json.put("accountSwitchAccounts", array);
            File file = getFile();
            boolean success = FileUtil.write2File(json.toString(2), file);
            if (success) {
                cache = snapshot.copy();
                cacheModified = file.exists() ? file.lastModified() : -1;
                cacheTime = System.currentTimeMillis();
            }
            return success;
        } catch (Throwable t) {
            Log.printStackTrace(TAG + "#保存 config_common.json 失败", t);
            return false;
        }
    }

    /** 过滤非法时间点并去重，保留用户输入顺序。支持 2/4/6 位：HH、HHmm、HHmmss */
    private static List<String> normalizeScheduleTimes(List<String> source) {
        List<String> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (String item : source) {
            if (item == null) {
                continue;
            }
            String time = item.trim();
            if (!isValidTimeStr(time) || result.contains(time)) {
                continue;
            }
            result.add(time);
        }
        return result;
    }

    private static boolean isValidTimeStr(String time) {
        int length = time.length();
        if (length != 2 && length != 4 && length != 6) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (!Character.isDigit(time.charAt(i))) {
                return false;
            }
        }
        try {
            int hour = Integer.parseInt(time.substring(0, 2));
            int minute = length >= 4 ? Integer.parseInt(time.substring(2, 4)) : 0;
            int second = length == 6 ? Integer.parseInt(time.substring(4, 6)) : 0;
            return hour >= 0 && hour <= 23
                    && minute >= 0 && minute <= 59
                    && second >= 0 && second <= 59;
        } catch (Exception e) {
            return false;
        }
    }

    private static List<Account> normalize(List<Account> source) {
        LinkedHashMap<String, Account> unique = new LinkedHashMap<>();
        if (source != null) {
            for (Account account : source) {
                if (account == null) {
                    continue;
                }
                String uid = account.getUid() == null ? null : account.getUid().trim();
                if (!isValidUid(uid) || unique.containsKey(uid)) {
                    continue;
                }
                String loginId = StringUtil.isEmpty(account.getLoginId())
                        ? null : account.getLoginId().trim();
                String name = StringUtil.isEmpty(account.getName())
                        ? null : account.getName().trim();
                unique.put(uid, new Account(uid, loginId, name, account.isSwitchEnabled()));
            }
        }
        return new ArrayList<>(unique.values());
    }

    private static boolean isValidUid(String uid) {
        if (StringUtil.isEmpty(uid) || uid.length() > 128) {
            return false;
        }
        for (int i = 0; i < uid.length(); i++) {
            char c = uid.charAt(i);
            boolean valid = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || c == '_' || c == '@' || c == '.' || c == '+' || c == ':' || c == '-';
            if (!valid) {
                return false;
            }
        }
        return true;
    }

    private static int clampMinutes(int minutes) {
        if (minutes < 0) {
            return 0;
        }
        return Math.min(minutes, MAX_INTERVAL_MINUTES);
    }

    /** 轮次间隔专用夹取：最低 60 分钟（0.1949），上限与切号间隔相同。 */
    private static int clampRoundIntervalMinutes(int minutes) {
        return Math.min(Math.max(minutes, MIN_ROUND_INTERVAL_MINUTES), MAX_INTERVAL_MINUTES);
    }

    private static int clampDailyRoundLimit(int limit) {
        if (limit < 0) {
            return 0;
        }
        return Math.min(limit, MAX_DAILY_ROUND_LIMIT);
    }

    /**
     * 一个支付宝登录账号：uid 为账号唯一标识，loginId 为登录名（界面显示用），
     * switchEnabled 为是否参与自动切号（默认开；关掉的账号不切过去，一轮里也不算它）。
     */
    public static final class Account {

        private String uid;
        private String loginId;
        private String name;
        // 用户给账号起的短名（如“天天2”）：首页数据统计的分段标签只用它
        // （0.1990：分段标签太长，用户要求用短名）；没起时统计标签退回“账号N”。
        private String nickname;
        private boolean switchEnabled = true;

        public Account() {
        }

        public Account(String uid, String loginId, String name) {
            this(uid, loginId, name, true);
        }

        public Account(String uid, String loginId, String name, boolean switchEnabled) {
            this.uid = uid;
            this.loginId = loginId;
            this.name = name;
            this.switchEnabled = switchEnabled;
        }

        public String getUid() {
            return uid;
        }

        public void setUid(String uid) {
            this.uid = uid;
        }

        public String getLoginId() {
            return loginId;
        }

        public void setLoginId(String loginId) {
            this.loginId = loginId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getNickname() {
            return nickname;
        }

        public void setNickname(String nickname) {
            this.nickname = nickname;
        }

        public boolean isSwitchEnabled() {
            return switchEnabled;
        }

        public void setSwitchEnabled(boolean switchEnabled) {
            this.switchEnabled = switchEnabled;
        }

        /** 界面统一显示登录名，其次显示昵称，最后退回 uid */
        public String getDisplayName() {
            if (!StringUtil.isEmpty(loginId)) {
                return loginId;
            }
            if (!StringUtil.isEmpty(name)) {
                return name;
            }
            return StringUtil.isEmpty(uid) ? "未知" : uid;
        }

        public Account copy() {
            Account copy = new Account(uid, loginId, name, switchEnabled);
            copy.setNickname(nickname);
            return copy;
        }
    }

    /** 一份配置快照：读取时返回副本，避免调用方就地改到缓存 */
    public static final class Snapshot {

        private boolean accountSwitchEnabled;
        /** 演练模式：只记录计划切换，不真正切换账号，默认关闭 */
        private boolean accountSwitchDryRun;
        private int accountSwitchIntervalMinutes;
        /** 到点延迟上限(分钟，默认5，gr切号防卡)：间隔不为0时任务超过上限未结束强制切号 */
        private int accountSwitchOvertimeLimitMinutes = 5;
        private int accountSwitchRoundIntervalMinutes;
        /** 全天切号轮次上限（轮/天，0 = 不限） */
        private int accountSwitchDailyRoundLimit;
        private String accountSwitchFinalAccountUid = "";
        private List<String> accountSwitchScheduleTimes = new ArrayList<>();
        private List<Account> accountSwitchAccounts = new ArrayList<>();
        /** 自动处理滑动/拼图验证，默认开启 */
        private boolean autoSlideCaptchaEnabled = true;
        /** 解除登录账号数量限制，默认开启 */
        private boolean unlockAccountLimitEnabled = true;
        /** 保活服务，默认开启 */
        private boolean keepAliveEnabled = true;
        /** 无障碍唤醒（唤醒时优先用无障碍拉起），默认开启 */
        private boolean keepAliveWakeAccessibilityEnabled = true;
        /** 闹钟唤醒（无障碍不可用时的兜底），默认开启 */
        private boolean keepAliveWakeAlarmEnabled = true;
        /** 合种中转 Gitee 私有库（owner/repo，如 TimouL/xxx-private），默认空 */
        private String giteeTeamRepo = "";
        /** 合种中转 JSON 文件路径，默认 team.json */
        private String giteeTeamPath = "team.json";
        /** 合种中转 Gitee Token（队长写、队员读共用），默认空；绝不记日志、不进仓库 */
        private String giteeTeamToken = "";

        private String githubLogToken = "";
        private String githubLogLastUpload = "";
        private String githubLogLastIssueUrl = "";

        public boolean isKeepAliveEnabled() {
            return keepAliveEnabled;
        }

        public void setKeepAliveEnabled(boolean keepAliveEnabled) {
            this.keepAliveEnabled = keepAliveEnabled;
        }

        public boolean isKeepAliveWakeAccessibilityEnabled() {
            return keepAliveWakeAccessibilityEnabled;
        }

        public void setKeepAliveWakeAccessibilityEnabled(boolean keepAliveWakeAccessibilityEnabled) {
            this.keepAliveWakeAccessibilityEnabled = keepAliveWakeAccessibilityEnabled;
        }

        public boolean isKeepAliveWakeAlarmEnabled() {
            return keepAliveWakeAlarmEnabled;
        }

        public void setKeepAliveWakeAlarmEnabled(boolean keepAliveWakeAlarmEnabled) {
            this.keepAliveWakeAlarmEnabled = keepAliveWakeAlarmEnabled;
        }

        public String getGiteeTeamRepo() {
            return giteeTeamRepo == null ? "" : giteeTeamRepo;
        }

        public void setGiteeTeamRepo(String giteeTeamRepo) {
            this.giteeTeamRepo = giteeTeamRepo == null ? "" : giteeTeamRepo;
        }

        public String getGiteeTeamPath() {
            return giteeTeamPath == null || giteeTeamPath.isEmpty() ? "team.json" : giteeTeamPath;
        }

        public void setGiteeTeamPath(String giteeTeamPath) {
            this.giteeTeamPath = giteeTeamPath == null ? "" : giteeTeamPath;
        }

        public String getGiteeTeamToken() {
            return giteeTeamToken == null ? "" : giteeTeamToken;
        }

        public void setGiteeTeamToken(String giteeTeamToken) {
            this.giteeTeamToken = giteeTeamToken == null ? "" : giteeTeamToken;
        }

        public String getGithubLogToken() {
            return githubLogToken == null ? "" : githubLogToken;
        }

        public void setGithubLogToken(String githubLogToken) {
            this.githubLogToken = githubLogToken == null ? "" : githubLogToken;
        }

        public String getGithubLogLastUpload() {
            return githubLogLastUpload == null ? "" : githubLogLastUpload;
        }

        public void setGithubLogLastUpload(String githubLogLastUpload) {
            this.githubLogLastUpload = githubLogLastUpload == null ? "" : githubLogLastUpload;
        }

        public String getGithubLogLastIssueUrl() {
            return githubLogLastIssueUrl == null ? "" : githubLogLastIssueUrl;
        }

        public void setGithubLogLastIssueUrl(String githubLogLastIssueUrl) {
            this.githubLogLastIssueUrl = githubLogLastIssueUrl == null ? "" : githubLogLastIssueUrl;
        }

        public boolean isAutoSlideCaptchaEnabled() {
            return autoSlideCaptchaEnabled;
        }

        public void setAutoSlideCaptchaEnabled(boolean autoSlideCaptchaEnabled) {
            this.autoSlideCaptchaEnabled = autoSlideCaptchaEnabled;
        }

        public boolean isUnlockAccountLimitEnabled() {
            return unlockAccountLimitEnabled;
        }

        public void setUnlockAccountLimitEnabled(boolean unlockAccountLimitEnabled) {
            this.unlockAccountLimitEnabled = unlockAccountLimitEnabled;
        }

        public boolean isAccountSwitchEnabled() {
            return accountSwitchEnabled;
        }

        public void setAccountSwitchEnabled(boolean accountSwitchEnabled) {
            this.accountSwitchEnabled = accountSwitchEnabled;
        }

        public boolean isAccountSwitchDryRun() {
            return accountSwitchDryRun;
        }

        public void setAccountSwitchDryRun(boolean accountSwitchDryRun) {
            this.accountSwitchDryRun = accountSwitchDryRun;
        }

        public int getAccountSwitchIntervalMinutes() {
            return accountSwitchIntervalMinutes;
        }

        public void setAccountSwitchIntervalMinutes(int accountSwitchIntervalMinutes) {
            this.accountSwitchIntervalMinutes = clampMinutes(accountSwitchIntervalMinutes);
        }

        public int getAccountSwitchOvertimeLimitMinutes() {
            return accountSwitchOvertimeLimitMinutes;
        }

        public void setAccountSwitchOvertimeLimitMinutes(int minutes) {
            this.accountSwitchOvertimeLimitMinutes = clampMinutes(minutes);
        }

        public int getAccountSwitchRoundIntervalMinutes() {
            return accountSwitchRoundIntervalMinutes;
        }

        public void setAccountSwitchRoundIntervalMinutes(int accountSwitchRoundIntervalMinutes) {
            this.accountSwitchRoundIntervalMinutes = clampRoundIntervalMinutes(accountSwitchRoundIntervalMinutes);
        }

        public int getAccountSwitchDailyRoundLimit() {
            return accountSwitchDailyRoundLimit;
        }

        public void setAccountSwitchDailyRoundLimit(int accountSwitchDailyRoundLimit) {
            this.accountSwitchDailyRoundLimit = clampDailyRoundLimit(accountSwitchDailyRoundLimit);
        }

        public List<Account> getAccountSwitchAccounts() {
            return accountSwitchAccounts;
        }

        public void setAccountSwitchAccounts(List<Account> accountSwitchAccounts) {
            this.accountSwitchAccounts =
                    accountSwitchAccounts == null ? new ArrayList<>() : accountSwitchAccounts;
        }

        public String getAccountSwitchFinalAccountUid() {
            return accountSwitchFinalAccountUid;
        }

        public void setAccountSwitchFinalAccountUid(String accountSwitchFinalAccountUid) {
            this.accountSwitchFinalAccountUid =
                    accountSwitchFinalAccountUid == null ? "" : accountSwitchFinalAccountUid;
        }

        public List<String> getAccountSwitchScheduleTimes() {
            return accountSwitchScheduleTimes;
        }

        public void setAccountSwitchScheduleTimes(List<String> accountSwitchScheduleTimes) {
            this.accountSwitchScheduleTimes = accountSwitchScheduleTimes == null
                    ? new ArrayList<>() : accountSwitchScheduleTimes;
        }

        public Snapshot copy() {
            Snapshot copy = new Snapshot();
            copy.accountSwitchEnabled = accountSwitchEnabled;
            copy.accountSwitchDryRun = accountSwitchDryRun;
            copy.accountSwitchIntervalMinutes = accountSwitchIntervalMinutes;
            copy.accountSwitchOvertimeLimitMinutes = accountSwitchOvertimeLimitMinutes;
            copy.accountSwitchRoundIntervalMinutes = accountSwitchRoundIntervalMinutes;
            copy.accountSwitchDailyRoundLimit = accountSwitchDailyRoundLimit;
            copy.accountSwitchFinalAccountUid = accountSwitchFinalAccountUid;
            copy.accountSwitchScheduleTimes = new ArrayList<>(accountSwitchScheduleTimes);
            List<Account> list = new ArrayList<>();
            for (Account account : accountSwitchAccounts) {
                if (account != null) {
                    list.add(account.copy());
                }
            }
            copy.accountSwitchAccounts = list;
            copy.autoSlideCaptchaEnabled = autoSlideCaptchaEnabled;
            copy.unlockAccountLimitEnabled = unlockAccountLimitEnabled;
            // 0.1942：之前漏拷这 6 个字段，read() 读到的永远是默认值
            //（保活开关永远开、Gitee 库/路径/令牌永远空）；load()/write() 本身都齐全。
            copy.keepAliveEnabled = keepAliveEnabled;
            copy.keepAliveWakeAccessibilityEnabled = keepAliveWakeAccessibilityEnabled;
            copy.keepAliveWakeAlarmEnabled = keepAliveWakeAlarmEnabled;
            copy.giteeTeamRepo = giteeTeamRepo;
            copy.giteeTeamPath = giteeTeamPath;
            copy.giteeTeamToken = giteeTeamToken;
            // 2026-12-10：日志上传三字段——漏拷会在 read() 里读回默认值，
            // token 明明已存盘，上传却总提示没设置（0.1942 同款 bug）。
            copy.githubLogToken = githubLogToken;
            copy.githubLogLastUpload = githubLogLastUpload;
            copy.githubLogLastIssueUrl = githubLogLastIssueUrl;
            return copy;
        }
    }
}
