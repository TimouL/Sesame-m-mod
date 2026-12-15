package io.github.aw1y2z.sesame.model.task.antMember;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 积分兑换许愿池（2026-12-15 定稿）：选商品即目标，能兑现在兑，不能兑进池每天处理一次。
 * 顺序即优先级；每件默认仅一次可切每天一次；整池总开关、单件暂停/移除；
 * 两层策略：优先秒杀/按池顺序，积分不足严格等/够哪个兑哪个。
 * 账号隔离靠主分身各自存储目录；手动/自动互斥由 synchronized 保证。
 */
public final class WishPool {

    private static JSONObject cache;
    private static long cacheMtime = -1L;

    private WishPool() {
    }

    private static File file() {
        return new File(FileUtil.MAIN_DIRECTORY_FILE, "wish_pool.json");
    }

    public static synchronized JSONObject load() {
        try {
            File f = file();
            if (f.isFile()) {
                long mtime = f.lastModified();
                if (cache != null && mtime == cacheMtime) return cache;
                cache = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                cacheMtime = mtime;
                return cache;
            }
            if (cache != null) return cache;
        } catch (Throwable t) {
            Log.record("许愿池文件损坏，已自愈重建");
        }
        cache = new JSONObject();
        try {
            cache.put("enabled", true);
            cache.put("preferSecKill", true);
            cache.put("strictOrder", true);
            cache.put("checkTime", "09:00");
            cache.put("items", new JSONArray());
        } catch (Throwable ignored) {
        }
        return cache;
    }

    public static synchronized void save() {
        try {
            File f = file();
            File tmp = new File(f.getParentFile(), "wish_pool.json.tmp");
            Files.write(tmp.toPath(), load().toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(f)) {
                Files.write(f.toPath(), load().toString().getBytes(StandardCharsets.UTF_8));
                tmp.delete();
            }
            cacheMtime = f.lastModified();
        } catch (Throwable t) {
            Log.record("许愿池保存失败");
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

    /** 入池（已在池只更新）；mode: once/daily */
    public static synchronized void add(String benefitId, String name, String mode) {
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
            ja.put(e);
            load().put("items", ja);
            save();
        } catch (Throwable t) {
            Log.record("许愿池入池失败");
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
        } catch (Throwable ignored) {
        }
    }

    public static synchronized String checkTime() { return load().optString("checkTime", "09:00"); }
    public static synchronized void setEnabled(boolean v) { try { load().put("enabled", v); save(); } catch (Throwable ignored) {} }
    public static synchronized void setPreferSecKill(boolean v) { try { load().put("preferSecKill", v); save(); } catch (Throwable ignored) {} }
    public static synchronized void setStrictOrder(boolean v) { try { load().put("strictOrder", v); save(); } catch (Throwable ignored) {} }
    public static synchronized void setCheckTime(String v) { try { load().put("checkTime", v); save(); } catch (Throwable ignored) {} }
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
        } catch (Throwable ignored) {}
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
        } catch (Throwable ignored) {
        }
    }
}
