package io.github.aw1y2z.sesame.util;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelField;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 不支持的任务清单收集器（0.1938）。
 * <p>
 * 形状借 XR UnsupportedRpcTask.js「轮内记、轮末刷」，目的不同：XR 是把不支持的 RPC
 * 类型轮末上传服务端做遥测、客户端不读回；这里是轮内把不支持的任务记下来、轮末写到
 * 本地文件，供「不支持的任务」页面读盘显示，不上传服务端。
 * <p>
 * 线程：record/markDone 由各模块任务线程调，flush 由各模块轮末调；全部方法共用一把锁。
 * 存储失败绝不能把任务轮次带走——读写都包 try/catch，失败只记日志。
 * <p>
 * 文件：每个账号一个 {@code config/<userId>/unsupported-tasks.json}（见
 * {@link FileUtil#getUnsupportedTasksFile}），结构
 * {@code {"tasks":[...],"resolved":[...],"moduleUpdatedAt":{...}}}。
 * 黑名单不进这个文件：页面读时实时合并配置里的黑名单字段（见 {@link #readForDisplay}）。
 */
public class UnsupportedTaskCollector {

    private static final String TAG = UnsupportedTaskCollector.class.getSimpleName();

    /** 原因四档（页面标签与存储共用同一取值）。 */
    public static final String REASON_BLACKLIST = "blacklist"; // 已拉黑
    public static final String REASON_PENDING = "pending";     // 待定
    public static final String REASON_NOACTION = "noaction";   // 没有动作表
    public static final String REASON_OTHER = "other";         // 其他

    /** 连续这么多天没再出现，轮末清理掉（服务端可能已经不发它了）。 */
    private static final long EXPIRE_MILLIS = 7L * 24L * 60L * 60L * 1000L;

    /** 「最近解决」最多留多少条。 */
    private static final int MAX_RESOLVED = 20;

    /** 本轮新增标记：页面据此打徽。 */
    private static final String KEY_TASK_PREFIX = "task:";
    private static final String KEY_GAME_PREFIX = "game:";
    private static final String KEY_BLACKLIST_PREFIX = "bl:";

    /** 原因中文标签（页面与入口行共用）。 */
    public static String reasonLabel(String reason) {
        if (REASON_BLACKLIST.equals(reason)) {
            return "已拉黑";
        }
        if (REASON_PENDING.equals(reason)) {
            return "待定";
        }
        if (REASON_NOACTION.equals(reason)) {
            return "没有动作表";
        }
        return "其他";
    }

    /** 任务级条目的 key（任务 taskId 全局唯一）。 */
    public static String keyForTask(String taskId) {
        return KEY_TASK_PREFIX + (taskId == null ? "" : taskId);
    }

    /** 游戏级条目的 key（游戏 appId 全局唯一；同一游戏多任务共用一条）。 */
    public static String keyForGame(String appId) {
        return KEY_GAME_PREFIX + (appId == null ? "" : appId);
    }

    // ================= 文件里的一条记录 =================

    /** Jackson 用：公有字段 + 无参构造即可序列化/反序列化。 */
    public static class Entry {
        public String key = "";
        public String title = "";
        public String module = "";
        public String subModule = "";
        public String reason = REASON_OTHER;
        public String detail = "";
        public long firstSeen = 0L;
        public long lastSeen = 0L;
        /** 本轮新增：只在创建它的那次 flush 置 true，下次 flush 清掉。 */
        public boolean newThisRound = false;
        /** 进入 resolved 的时间（只 resolved 里的条目有）。 */
        public long resolvedAt = 0L;

        public Entry() {
        }
    }

    /** Jackson 用：文件根对象。 */
    public static class Store {
        public List<Entry> tasks = new ArrayList<>();
        public List<Entry> resolved = new ArrayList<>();
        /** 每模块最近一次 flush 的时间（页面每模块「更新于」）。 */
        public Map<String, Long> moduleUpdatedAt = new LinkedHashMap<>();

        public Store() {
        }
    }

    // ================= 页面展示模型 =================

    public static class DisplayEntry {
        public final String title;
        public final String reason;
        public final String detail;
        public final boolean isNew;
        public final long firstSeen;
        public final long lastSeen;

        public DisplayEntry(String title, String reason, String detail,
                            boolean isNew, long firstSeen, long lastSeen) {
            this.title = title;
            this.reason = reason;
            this.detail = detail;
            this.isNew = isNew;
            this.firstSeen = firstSeen;
            this.lastSeen = lastSeen;
        }
    }

    public static class DisplaySub {
        public final String name;
        public final List<DisplayEntry> entries = new ArrayList<>();

        public DisplaySub(String name) {
            this.name = name;
        }
    }

    public static class DisplayModule {
        public final String code;
        public final String name;
        public final long updatedAt;
        public final List<DisplaySub> subs = new ArrayList<>();
        public int count = 0;

        public DisplayModule(String code, String name, long updatedAt) {
            this.code = code;
            this.name = name;
            this.updatedAt = updatedAt;
        }
    }

    public static class DisplayData {
        public final List<DisplayModule> modules = new ArrayList<>();
        public final List<DisplayEntry> resolved = new ArrayList<>();
        public int total = 0;
    }

    // ================= 轮内内存态 =================

    private static final Object LOCK = new Object();

    /** 本轮记下的条目（module + "\n" + key → Entry），flush 时写盘后清空。 */
    private static final Map<String, Entry> pendingRecords = new LinkedHashMap<>();

    /** 本轮已完成的 key（跨模块，flush 时全局应用后清空）。 */
    private static final Set<String> doneKeys = new LinkedHashSet<>();

    /** 原因优先级：具体原因（拉黑/没有动作表/其他）胜过笼统的待定；待定不覆盖具体原因。 */
    private static boolean reasonBeats(String newReason, String oldReason) {
        return REASON_PENDING.equals(oldReason) && !REASON_PENDING.equals(newReason);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static String mapKey(String module, String key) {
        return safe(module) + "\n" + safe(key);
    }

    /**
     * 轮内记一条：只在已证实的失败/跳过/无表点调用，宁可少记，不可错记。
     * 同一 (module, key) 一轮内只留一条：后记的更新 lastSeen/title/detail；
     * 具体原因覆盖待定，待定不覆盖具体原因。
     */
    public static void record(String module, String subModule, String key,
                              String title, String reason, String detail) {
        if (module == null || module.isEmpty() || key == null || key.isEmpty()) {
            return;
        }
        String mKey = mapKey(module, key);
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            doneKeys.remove(key);
            Entry e = pendingRecords.get(mKey);
            if (e == null) {
                e = new Entry();
                e.key = key;
                e.module = module;
                e.subModule = safe(subModule);
                e.title = safe(title);
                e.reason = safe(reason).isEmpty() ? REASON_OTHER : reason;
                e.detail = safe(detail);
                e.firstSeen = now;
                e.lastSeen = now;
                e.newThisRound = true;
                pendingRecords.put(mKey, e);
            } else {
                e.lastSeen = now;
                if (title != null && !title.isEmpty()) {
                    e.title = title;
                }
                if (detail != null && !detail.isEmpty()) {
                    e.detail = detail;
                }
                if (reason != null && !reason.isEmpty() && reasonBeats(reason, e.reason)) {
                    e.reason = reason;
                }
            }
        }
    }

    /**
     * 本轮某任务已完成：flush 时把它从清单里摘掉、进「最近解决」。
     * 按 key 全局匹配（一个 taskId 只对应一个任务，不分模块）。
     * 从未记过的 key 调了也无害（flush 时没有对应条目可摘）。
     */
    public static void markDone(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            doneKeys.add(key);
            // 同一轮里先记后做成：直接撤掉，不必等到 flush。
            pendingRecords.values().removeIf(e -> key.equals(e.key));
        }
    }

    /**
     * 轮末写盘（同步写，各模块轮末调一次，只对账本模块 + 全局已完成）。
     * <ol>
     * <li>本轮已完成（doneKeys）：全模块匹配，摘掉进 resolved；</li>
     * <li>本轮记下的（pendingRecords 里本模块的）：文件里有的更新 lastSeen，
     *     没有的新增（firstSeen=这次）；</li>
     * <li>本模块其余条目：连续 7 天没再出现就清理掉（不是解决，不进 resolved）；</li>
     * <li>本轮新增标记只留给这次新增的条目，其余本模块条目清掉；</li>
     * <li>记本模块「更新于」，写回。</li>
     * </ol>
     * userId 为空时不写盘（取不到当前账号，宁可不记，不可记错账号）。
     */
    public static void flush(String userId, String module) {
        if (userId == null || userId.isEmpty() || module == null || module.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean written = false;
        synchronized (LOCK) {
            try {
                Store store = readStore(userId);
                // 1. 本轮已完成：全模块匹配，摘掉进 resolved。
                if (!doneKeys.isEmpty()) {
                    for (Entry e : new ArrayList<>(store.tasks)) {
                        if (doneKeys.contains(e.key)) {
                            store.tasks.remove(e);
                            e.resolvedAt = now;
                            e.newThisRound = false;
                            store.resolved.add(0, e);
                        }
                    }
                    while (store.resolved.size() > MAX_RESOLVED) {
                        store.resolved.remove(store.resolved.size() - 1);
                    }
                }
                // 2. 本轮记下的（只本模块）：更新或新增；记下这次新增的 key 供步骤 4 用。
                Map<String, Entry> byKey = new LinkedHashMap<>();
                for (Entry e : store.tasks) {
                    byKey.put(mapKey(e.module, e.key), e);
                }
                Set<String> newlyAdded = new LinkedHashSet<>();
                for (Entry rec : new ArrayList<>(pendingRecords.values())) {
                    if (!module.equals(rec.module)) {
                        continue;
                    }
                    Entry old = byKey.get(mapKey(rec.module, rec.key));
                    if (old == null) {
                        Entry n = new Entry();
                        n.key = rec.key;
                        n.title = rec.title;
                        n.module = rec.module;
                        n.subModule = rec.subModule;
                        n.reason = rec.reason;
                        n.detail = rec.detail;
                        n.firstSeen = rec.firstSeen;
                        n.lastSeen = rec.lastSeen;
                        n.newThisRound = true;
                        store.tasks.add(n);
                        byKey.put(mapKey(n.module, n.key), n);
                        newlyAdded.add(mapKey(n.module, n.key));
                    } else {
                        old.lastSeen = rec.lastSeen;
                        if (rec.title != null && !rec.title.isEmpty()) {
                            old.title = rec.title;
                        }
                        if (rec.detail != null && !rec.detail.isEmpty()) {
                            old.detail = rec.detail;
                        }
                        if (reasonBeats(rec.reason, old.reason)) {
                            old.reason = rec.reason;
                        }
                        old.newThisRound = false;
                    }
                }
                // 3. 本模块其余条目：连续 7 天没再出现就清理（不是解决，不进 resolved）。
                long expireBefore = now - EXPIRE_MILLIS;
                for (Entry e : new ArrayList<>(store.tasks)) {
                    if (!module.equals(e.module)) {
                        continue;
                    }
                    if (e.lastSeen > 0 && e.lastSeen < expireBefore) {
                        store.tasks.remove(e);
                    }
                }
                // 4. 本轮新增标记只留给这次新增的条目，其余本模块条目清掉。
                for (Entry e : store.tasks) {
                    if (!module.equals(e.module)) {
                        continue;
                    }
                    if (!newlyAdded.contains(mapKey(e.module, e.key))) {
                        e.newThisRound = false;
                    }
                }
                // 5. 记本模块「更新于」，写回。
                store.moduleUpdatedAt.put(module, now);
                written = writeStore(userId, store);
            } catch (Throwable t) {
                Log.printStackTrace(TAG + ".flush", t);
            } finally {
                // 写盘成功才清轮内记录；失败时留着下轮重试（任务下轮还会失败重记，
                // 但已完成标记丢了就找不回来，所以 doneKeys 也一起留着）。
                if (written) {
                    pendingRecords.values().removeIf(e -> module.equals(e.module));
                    doneKeys.clear();
                }
            }
        }
    }

    // ================= 读（页面 + 入口行） =================

    /** 读文件；不存在/损坏返回空 store（损坏只记日志，不让页面崩）。 */
    private static Store readStore(String userId) {
        try {
            File file = FileUtil.getUnsupportedTasksFile(userId);
            String json = FileUtil.readFromFile(file);
            if (json == null || json.trim().isEmpty()) {
                return new Store();
            }
            // 0.1939：不用 JsonUtil.parseObject(json, Store.class) 回读。
            // 原因：Store.tasks/resolved 是 List<Entry>，Jackson 靠字段泛型签名
            // 认元素类型；0.1938 没给 Store/Entry 加 keep 规则，R8 抹掉泛型
            // 签名后元素被当成 LinkedHashMap，flush 里强转 Entry 抛
            // ClassCastException（08:44 轮实证），第二轮写盘直接失败。
            // 这里先读通用 Map 再手动转 Entry，不依赖 Jackson 泛型解析；
            // keep 规则（proguard-rules.pro §5）同时把字段名固定成真实名，
            // 以后写盘不再是单字母键，格式跨版本稳定。
            Object root = JsonUtil.parseObject(json, Object.class);
            if (!(root instanceof Map)) {
                return new Store();
            }
            Map<?, ?> map = (Map<?, ?>) root;
            // 旧格式（0.1938 单字母键：根 a/b/c，条目 a~j）直接丢弃重记。
            // 旧文件只有 2 项、都是一轮的，且两项每轮都会失败重记；丢了只丢
            // firstSeen，下一轮 flush 即补回来。不能靠 keep 规则读它：
            // FAIL_ON_UNKNOWN_PROPERTIES=false 时 Jackson 会把单字母键静默
            // 忽略，读出一堆空字段的垃圾条目。
            if (!map.containsKey("tasks") && map.containsKey("a")) {
                Log.i(TAG, "旧格式 unsupported-tasks.json（0.1938 单字母键），丢弃重记");
                return new Store();
            }
            Store store = new Store();
            store.tasks = parseEntries(map.get("tasks"));
            store.resolved = parseEntries(map.get("resolved"));
            store.moduleUpdatedAt = parseModuleUpdatedAt(map.get("moduleUpdatedAt"));
            return store;
        } catch (Throwable t) {
            Log.printStackTrace(TAG + ".readStore", t);
            return new Store();
        }
    }

    /** 手动解析：从通用 Map 里按真实字段名读一条 Entry；字段缺失/类型不对就取默认值，不抛异常。 */
    private static Entry parseEntry(Object o) {
        Entry e = new Entry();
        if (!(o instanceof Map)) {
            return e;
        }
        Map<?, ?> m = (Map<?, ?>) o;
        e.key = asString(m.get("key"), "");
        e.title = asString(m.get("title"), "");
        e.module = asString(m.get("module"), "");
        e.subModule = asString(m.get("subModule"), "");
        e.reason = asString(m.get("reason"), REASON_OTHER);
        e.detail = asString(m.get("detail"), "");
        e.firstSeen = asLong(m.get("firstSeen"), 0L);
        e.lastSeen = asLong(m.get("lastSeen"), 0L);
        e.newThisRound = asBoolean(m.get("newThisRound"), false);
        e.resolvedAt = asLong(m.get("resolvedAt"), 0L);
        return e;
    }

    /** key 为空的条目是旧格式/损坏数据的残留，丢掉（不要让空 key 进清单）。 */
    private static List<Entry> parseEntries(Object o) {
        List<Entry> list = new ArrayList<>();
        if (o instanceof List) {
            for (Object item : (List<?>) o) {
                Entry e = parseEntry(item);
                if (e.key != null && !e.key.isEmpty()) {
                    list.add(e);
                }
            }
        }
        return list;
    }

    private static Map<String, Long> parseModuleUpdatedAt(Object o) {
        Map<String, Long> map = new LinkedHashMap<>();
        if (o instanceof Map) {
            for (Map.Entry<?, ?> kv : ((Map<?, ?>) o).entrySet()) {
                if (kv.getKey() instanceof String) {
                    map.put((String) kv.getKey(), asLong(kv.getValue(), 0L));
                }
            }
        }
        return map;
    }

    private static String asString(Object v, String def) {
        return v instanceof String ? (String) v : def;
    }

    private static long asLong(Object v, long def) {
        return v instanceof Number ? ((Number) v).longValue() : def;
    }

    private static boolean asBoolean(Object v, boolean def) {
        return v instanceof Boolean ? (Boolean) v : def;
    }

    private static boolean writeStore(String userId, Store store) {
        try {
            File file = FileUtil.getUnsupportedTasksFile(userId);
            return FileUtil.write2File(JsonUtil.toJsonString(store), file);
        } catch (Throwable t) {
            Log.printStackTrace(TAG + ".writeStore", t);
            return false;
        }
    }

    /** 读某模块手动黑名单字段的值（标题集合）；读不到返回空集。 */
    private static Set<String> readBlacklistTitles(String modelCode, String fieldCode) {
        try {
            ModelFields fields = ConfigV2.INSTANCE.getModelFields(modelCode);
            if (fields == null) {
                return Collections.emptySet();
            }
            ModelField<?> f = fields.get(fieldCode);
            if (!(f instanceof SelectModelField)) {
                return Collections.emptySet();
            }
            Set<String> v = ((SelectModelField) f).getValue();
            return v == null ? Collections.emptySet() : v;
        } catch (Throwable t) {
            Log.printStackTrace(TAG + ".readBlacklistTitles", t);
            return Collections.emptySet();
        }
    }

    /**
     * 页面读：文件里的条目 + 实时合并配置里的手动黑名单（不用等轮末）。
     * <p>
     * 合并规则：黑名单标题与文件条目标题相同时只留一条——黑名单是更强的理由，
     * 文件条目的原因就地升级为已拉黑（只改展示用的副本，不写文件）。
     * 森林没有标题级手动黑名单字段（只有狩猎/活力专项），v1 不合并森林黑名单。
     */
    public static DisplayData readForDisplay(String userId) {
        DisplayData data = new DisplayData();
        if (userId == null || userId.isEmpty()) {
            return data;
        }
        Store store;
        synchronized (LOCK) {
            store = readStore(userId);
        }
        List<Entry> merged = new ArrayList<>(store.tasks);
        Set<String> blacklistedTitles = new LinkedHashSet<>();
        // 手动黑名单：modelCode、字段、展示用的模块与子分类。
        String[][] blacklists = {
                {"AntOrchard", "AntOrchardTaskList", ModelGroup.ORCHARD.getCode(), "主清单"},
                {"goldenbeans", "GoldenBeansTaskList", ModelGroup.GOLDENBEANS.getCode(), "任务"},
                {"AntFarm", "AntFarmDoFarmTaskList", ModelGroup.FARM.getCode(), "饲料任务"},
        };
        for (String[] bl : blacklists) {
            for (String title : readBlacklistTitles(bl[0], bl[1])) {
                if (title == null || title.isEmpty()) {
                    continue;
                }
                blacklistedTitles.add(title);
                boolean exists = false;
                for (Entry e : merged) {
                    if (title.equals(e.title)) {
                        exists = true;
                        // 标题已在清单里：原因升级为已拉黑（展示副本）。
                        e.reason = REASON_BLACKLIST;
                        if (e.detail == null || e.detail.isEmpty()) {
                            e.detail = "手动黑名单";
                        }
                        break;
                    }
                }
                if (!exists) {
                    Entry b = new Entry();
                    b.key = KEY_BLACKLIST_PREFIX + title;
                    b.title = title;
                    b.module = bl[2];
                    b.subModule = bl[3];
                    b.reason = REASON_BLACKLIST;
                    b.detail = "手动黑名单";
                    b.firstSeen = 0L;
                    b.lastSeen = 0L;
                    merged.add(b);
                }
            }
        }
        // 按模块分组（固定顺序：农场、金豆、庄园、森林在前；其余有条目的模块随后）。
        String[] fixedOrder = {
                ModelGroup.ORCHARD.getCode(),
                ModelGroup.GOLDENBEANS.getCode(),
                ModelGroup.FARM.getCode(),
                ModelGroup.FOREST.getCode(),
        };
        Map<String, DisplayModule> byModule = new LinkedHashMap<>();
        for (String code : fixedOrder) {
            ModelGroup g = ModelGroup.getByCode(code);
            long updatedAt = store.moduleUpdatedAt.containsKey(code)
                    ? store.moduleUpdatedAt.get(code) : 0L;
            byModule.put(code, new DisplayModule(code, g == null ? code : g.getName(), updatedAt));
        }
        for (Entry e : merged) {
            DisplayModule dm = byModule.get(e.module);
            if (dm == null) {
                ModelGroup g = ModelGroup.getByCode(e.module);
                long updatedAt = store.moduleUpdatedAt.containsKey(e.module)
                        ? store.moduleUpdatedAt.get(e.module) : 0L;
                dm = new DisplayModule(e.module, g == null ? e.module : g.getName(), updatedAt);
                byModule.put(e.module, dm);
            }
            String subName = e.subModule == null || e.subModule.isEmpty() ? "其他" : e.subModule;
            DisplaySub sub = null;
            for (DisplaySub s : dm.subs) {
                if (s.name.equals(subName)) {
                    sub = s;
                    break;
                }
            }
            if (sub == null) {
                sub = new DisplaySub(subName);
                dm.subs.add(sub);
            }
            sub.entries.add(new DisplayEntry(
                    e.title, e.reason, e.detail, e.newThisRound, e.firstSeen, e.lastSeen));
            dm.count++;
            data.total++;
        }
        data.modules.addAll(byModule.values());
        for (Entry e : store.resolved) {
            data.resolved.add(new DisplayEntry(
                    e.title, e.reason, e.detail, false, e.firstSeen, e.resolvedAt));
        }
        return data;
    }

    /** 入口行总数：文件条目 + 实时合并的黑名单（按标题去重）。 */
    public static int count(String userId) {
        try {
            return readForDisplay(userId).total;
        } catch (Throwable t) {
            Log.printStackTrace(TAG + ".count", t);
            return 0;
        }
    }
}
