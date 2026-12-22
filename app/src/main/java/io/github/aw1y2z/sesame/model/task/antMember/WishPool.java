package io.github.aw1y2z.sesame.model.task.antMember;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.idMap.MemberBenefitIdMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 积分兑换许愿池（2026-12-15 定稿）：选商品即目标，能兑现在兑，不能兑进池每天处理一次。
 * 顺序即优先级；每件默认仅一次可切每天一次；整池总开关、单件暂停/移除；
 * 两层策略：优先秒杀/按池顺序，积分不足严格等/够哪个兑哪个。
 * 账号隔离（2026-12-15 补）：按 userId 分文件落账号目录，同一宿主切多个账号不串池；
 * 界面进程用 {@link #bindUser(String)} 绑定页面账号，宿主进程按当前登录账号动态解析；
 * 账号未知时只读空池、不落盘，绝不写进别的账号或旧单文件。旧单文件首次按账号访问时
 * 一次性迁移（改名留底，不被第二个账号重复领取）。手动/自动互斥由 synchronized 保证。
 */
public final class WishPool {

    private static JSONObject cache;
    private static long cacheMtime = -1L;
    private static String cachePath;
    /** 界面进程绑定的页面账号；宿主进程不绑定，走当前登录账号 */
    private static volatile String boundUserId;

    private WishPool() {
    }

    /** 界面进程进入许愿池相关页面时绑定页面账号；切页面账号时缓存随之失效 */
    public static synchronized void bindUser(String userId) {
        if (userId == null ? boundUserId != null : !userId.equals(boundUserId)) {
            boundUserId = userId;
            cache = null;
            cacheMtime = -1L;
            cachePath = null;
        }
    }

    /** 当前应读写的账号；界面绑定优先，其次宿主当前登录账号；都拿不到返回 null（账号未知） */
    private static String effectiveUserId() {
        if (FileUtil.isValidUserId(boundUserId)) return boundUserId;
        String current = null;
        try {
            current = UserIdMap.getCurrentUid();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return FileUtil.isValidUserId(current) ? current : null;
    }

    private static JSONObject defaultPool() {
        JSONObject pool = new JSONObject();
        try {
            pool.put("enabled", true);
            pool.put("preferSecKill", true);
            pool.put("strictOrder", true);
            pool.put("checkTime", "09:00");
            pool.put("items", new JSONArray());
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        return pool;
    }

    public static synchronized JSONObject load() {
        String userId = effectiveUserId();
        if (userId == null) {
            // 账号未知：不读任何账号的池，也不把内存里的旧账号缓存串出来
            return defaultPool();
        }
        try {
            File f = FileUtil.getWishPoolFile(userId);
            if (!f.isFile()) {
                FileUtil.migrateLegacyAccountFile(FileUtil.getLegacyWishPoolFile(), f);
            }
            if (f.isFile()) {
                long mtime = f.lastModified();
                if (cache != null && mtime == cacheMtime && f.getAbsolutePath().equals(cachePath)) {
                    return cache;
                }
                cache = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                cacheMtime = mtime;
                cachePath = f.getAbsolutePath();
                return cache;
            }
            if (cache != null && f.getAbsolutePath().equals(cachePath)) return cache;
            cache = defaultPool();
            cacheMtime = -1L;
            cachePath = f.getAbsolutePath();
            return cache;
        } catch (Throwable t) {
            MemberLog.runtime("许愿池文件损坏，已自愈重建");
        }
        cache = defaultPool();
        cacheMtime = -1L;
        cachePath = null;
        return cache;
    }

    public static synchronized void save() {
        String userId = effectiveUserId();
        if (userId == null) {
            MemberLog.runtime("许愿池账号未知，未保存（防串号）");
            return;
        }
        try {
            File f = FileUtil.getWishPoolFile(userId);
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            File tmp = new File(parent, "wish_pool.json.tmp");
            Files.write(tmp.toPath(), load().toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(f)) {
                Files.write(f.toPath(), load().toString().getBytes(StandardCharsets.UTF_8));
                tmp.delete();
            }
            cacheMtime = f.lastModified();
            cachePath = f.getAbsolutePath();
        } catch (Throwable t) {
            MemberLog.runtime("许愿池保存失败");
        }
    }

    public static synchronized JSONArray items() {
        JSONArray ja = load().optJSONArray("items");
        return ja == null ? new JSONArray() : ja;
    }

    public static synchronized int size() {
        return items().length();
    }

    public static synchronized boolean enabled() {
        return load().optBoolean("enabled", true);
    }

    public static synchronized boolean preferSecKill() {
        return load().optBoolean("preferSecKill", true);
    }

    public static synchronized boolean strictOrder() {
        return load().optBoolean("strictOrder", true);
    }

    /** 入池（已在池只更新）；mode: once/daily。入池价取当前权益库价格落盘，涨价比较以此为准 */
    public static synchronized void add(String benefitId, String name, String mode) {
        int entryPoint = 0;
        String entryYuan = "";
        try {
            entryPoint = Integer.parseInt(MemberBenefitIdMap.getPoint(benefitId).trim());
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        try {
            entryYuan = MemberBenefitIdMap.getYuan(benefitId);
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        add(benefitId, name, mode, entryPoint, entryYuan);
    }

    /** 入池并指定入池价（批量弹窗拿到宿主刷新价时用刷新价，不用本地旧库价） */
    public static synchronized void add(String benefitId, String name, String mode,
                                        int entryPoint, String entryYuan) {
        try {
            JSONArray removed = load().optJSONArray("removedIds");
            if (removed != null) {
                JSONArray keptRemoved = new JSONArray();
                for (int i = 0; i < removed.length(); i++) {
                    if (!benefitId.equals(removed.optString(i))) keptRemoved.put(removed.optString(i));
                }
                load().put("removedIds", keptRemoved);
            }
            JSONArray ja = items();
            for (int i = 0; i < ja.length(); i++) {
                JSONObject e = ja.optJSONObject(i);
                if (e != null && benefitId.equals(e.optString("benefitId"))) {
                    e.put("name", name);
                    if (mode != null) e.put("mode", mode);
                    // 已有入池价绝不覆盖（那是涨价比较的基准）；缺失才补
                    if (e.optInt("entryPoint", 0) <= 0 && entryPoint > 0) {
                        e.put("entryPoint", entryPoint);
                        e.put("entryYuan", entryYuan == null ? "" : entryYuan);
                        e.put("entryAt", System.currentTimeMillis());
                    }
                    save();
                    return;
                }
            }
            JSONObject e = new JSONObject();
            e.put("benefitId", benefitId);
            e.put("name", name);
            e.put("mode", mode == null ? "once" : mode);
            e.put("paused", false);
            e.put("state", "等待处理");
            e.put("entryPoint", entryPoint);
            e.put("entryYuan", entryYuan == null ? "" : entryYuan);
            e.put("entryAt", System.currentTimeMillis());
            ja.put(e);
            load().put("items", ja);
            save();
        } catch (Throwable t) {
            MemberLog.runtime("许愿池入池失败");
        }
    }

    /** 旧选中列表迁移入池：已在池不改模式，用户移除过的不自动加回 */
    public static synchronized void addIfAbsent(String benefitId, String name) {
        JSONArray removed = load().optJSONArray("removedIds");
        if (removed != null) {
            for (int i = 0; i < removed.length(); i++) {
                if (benefitId.equals(removed.optString(i))) return;
            }
        }
        JSONArray ja = items();
        for (int i = 0; i < ja.length(); i++) {
            JSONObject e = ja.optJSONObject(i);
            if (e != null && benefitId.equals(e.optString("benefitId"))) return;
        }
        add(benefitId, name, "once");
    }

    public static synchronized void remove(String benefitId) {
        try {
            JSONArray ja = items();
            JSONArray kept = new JSONArray();
            for (int i = 0; i < ja.length(); i++) {
                JSONObject e = ja.optJSONObject(i);
                if (e != null && !benefitId.equals(e.optString("benefitId"))) kept.put(e);
            }
            load().put("items", kept);
            JSONArray removed = load().optJSONArray("removedIds");
            if (removed == null) removed = new JSONArray();
            boolean exists = false;
            for (int i = 0; i < removed.length(); i++) {
                if (benefitId.equals(removed.optString(i))) exists = true;
            }
            if (!exists) removed.put(benefitId);
            load().put("removedIds", removed);
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    public static synchronized String checkTime() { return load().optString("checkTime", "09:00"); }
    public static synchronized void setEnabled(boolean v) { try { load().put("enabled", v); save(); } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ } }
    public static synchronized void setPreferSecKill(boolean v) { try { load().put("preferSecKill", v); save(); } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ } }
    public static synchronized void setStrictOrder(boolean v) { try { load().put("strictOrder", v); save(); } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ } }
    public static synchronized void setCheckTime(String v) { try { load().put("checkTime", v); save(); } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ } }
    public static synchronized void setPaused(String benefitId, boolean v) { putItem(benefitId, "paused", v); }
    public static synchronized void setMode(String benefitId, String v) { putItem(benefitId, "mode", v); }
    private static void putItem(String benefitId, String key, Object v) {
        try {
            JSONArray ja = items();
            for (int i = 0; i < ja.length(); i++) {
                JSONObject e = ja.optJSONObject(i);
                if (e != null && benefitId.equals(e.optString("benefitId"))) { e.put(key, v); break; }
            }
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    private static JSONObject findItem(String benefitId) {
        JSONArray ja = items();
        for (int i = 0; i < ja.length(); i++) {
            JSONObject e = ja.optJSONObject(i);
            if (e != null && benefitId.equals(e.optString("benefitId"))) return e;
        }
        return null;
    }

    public static synchronized boolean contains(String benefitId) {
        return findItem(benefitId) != null;
    }

    /** 入池积分价；未记录/不在池返回 0（不拿 0 当基准比涨价） */
    public static synchronized int entryPoint(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? 0 : e.optInt("entryPoint", 0);
    }

    public static synchronized String entryYuan(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? "" : e.optString("entryYuan", "");
    }

    /** 同一件同一种现价当天只通知一次涨价，防每轮刷通知栏 */
    public static synchronized boolean priceNoticeDue(String benefitId, int point, String yuan) {
        JSONObject e = findItem(benefitId);
        if (e == null) return false;
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date());
        return !(today.equals(e.optString("priceNoticedDay", ""))
                && e.optInt("priceNoticedPoint", -1) == point
                && (yuan == null ? "" : yuan).equals(e.optString("priceNoticedYuan", "")));
    }

    public static synchronized void markPriceNoticed(String benefitId, int point, String yuan) {
        try {
            JSONObject e = findItem(benefitId);
            if (e == null) return;
            e.put("priceNoticedDay", new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .format(new java.util.Date()));
            e.put("priceNoticedPoint", point);
            e.put("priceNoticedYuan", yuan == null ? "" : yuan);
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    /**
     * 兑换/拉收银台后把入池价基准更新为本次价格：每天一次的商品明天再涨才再报，
     * 不会天天拿入池那天的旧价重复报涨价。仅一次的商品兑完即移除，不更新。
     */
    public static synchronized void updateEntryPriceAfterExchange(String benefitId, int point, String yuan) {
        try {
            JSONObject e = findItem(benefitId);
            if (e == null || !"daily".equals(e.optString("mode", "once"))) return;
            if (point > 0) e.put("entryPoint", point);
            e.put("entryYuan", yuan == null ? "" : yuan);
            e.put("entryAt", System.currentTimeMillis());
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    /** 混合支付待付起始时间（pendingSince）；未待付返回 0 */
    public static synchronized long pendingSince(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? 0L : e.optLong("pendingSince", 0L);
    }

    public static synchronized int pendingPoint(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? 0 : e.optInt("pendingPoint", 0);
    }

    /** 拉收银台前落 pendingSince：进程中途死了也不会下一轮重复拉一件 */
    public static synchronized void markPending(String benefitId, int point, String yuan) {
        try {
            JSONObject e = findItem(benefitId);
            if (e == null) return;
            e.put("pendingSince", System.currentTimeMillis());
            e.remove("pendingOrderId");
            e.remove("pendingLmOrderId");
            e.remove("pendingPayStatus");
            e.remove("pendingOrderAt");
            e.put("pendingPoint", point);
            e.put("pendingYuan", yuan == null ? "" : yuan);
            e.put("state", "待付现");
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    public static synchronized void clearPending(String benefitId) {
        try {
            JSONObject e = findItem(benefitId);
            if (e == null || e.optLong("pendingSince", 0L) == 0L) return;
            e.remove("pendingSince");
            e.remove("pendingPoint");
            e.remove("pendingYuan");
            e.remove("pendingOrderId");
            e.remove("pendingLmOrderId");
            e.remove("pendingPayStatus");
            e.remove("pendingOrderAt");
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    /** 已绑定服务端订单号（outBizNo）；未建单/未对账返回空 */
    public static synchronized String pendingOrderId(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? "" : e.optString("pendingOrderId", "");
    }

    public static synchronized String pendingLmOrderId(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? "" : e.optString("pendingLmOrderId", "");
    }

    public static synchronized String pendingPayStatus(String benefitId) {
        JSONObject e = findItem(benefitId);
        return e == null ? "" : e.optString("pendingPayStatus", "");
    }

    /** 订单列表对账后绑定订单节点：后续只认订单号+payStatus，不按日期猜待付。 */
    public static synchronized void bindPendingOrder(String benefitId, String outBizNo,
                                                     String lmOrderId, String payStatus,
                                                     long orderAt, int point) {
        try {
            JSONObject e = findItem(benefitId);
            if (e == null) return;
            if (e.optLong("pendingSince", 0L) == 0L) {
                e.put("pendingSince", orderAt > 0 ? orderAt : System.currentTimeMillis());
            }
            if (outBizNo != null && !outBizNo.isEmpty()) e.put("pendingOrderId", outBizNo);
            if (lmOrderId != null && !lmOrderId.isEmpty()) e.put("pendingLmOrderId", lmOrderId);
            e.put("pendingPayStatus", payStatus == null ? "" : payStatus);
            if (orderAt > 0) e.put("pendingOrderAt", orderAt);
            if (point > 0) e.put("pendingPoint", point);
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }

    public static synchronized void setState(String benefitId, String state) {
        try {
            JSONArray ja = items();
            for (int i = 0; i < ja.length(); i++) {
                JSONObject e = ja.optJSONObject(i);
                if (e != null && benefitId.equals(e.optString("benefitId"))) {
                    e.put("state", state);
                    break;
                }
            }
            save();
        } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
    }
}
