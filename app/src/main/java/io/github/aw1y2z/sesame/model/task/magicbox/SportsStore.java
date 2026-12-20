package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 体育乐游记全部落盘（2026-12-19 重构第一批定形态，第二批界面读这里的文件）。
 *
 * <p>界面进程和宿主进程都要用，所以本类不许 import hook 的类，只靠 {@link FileUtil}
 * 和 org.json；当前账号是谁由调用方传 userId 进来，本类不自己猜。
 *
 * <p>五个文件：
 * <ul>
 *   <li>{@code sports-awards.json}（按账号）：奖品缓存。不同账号同一座城的奖品列表
 *       未必一样，不能拿一个号的列表给另一个号选，所以按账号隔离。设置页只读它，
 *       点刷新才由宿主更新；每座城单独记拉取时间和失败原因，cityKey 拉不到的城
 *       不能静默变空列表。</li>
 *   <li>{@code sports-choice.json}（按账号，界面写为主）：各城预选、本人邀请码缓存、
 *       帮遛对象（存多个、单选启用一个）。邀请码只存这儿，不进日志不进通知；
 *       对象对外用 {@link AssistTarget#id}（码的哈希）认人，日志和运行状态都不落明文码。</li>
 *   <li>{@code sports-runtime.json}（按账号，宿主独写）：今日已帮、首次帮日期、绑定到期。
 *       从预选文件拆出来，是免得界面改预选和宿主记绑定状态两个进程抢一个文件把预选写丢。</li>
 *   <li>{@code sports-refresh.json}（按账号）：跨进程刷新状态，照会员权益状态文件的形态，
 *       带动作名和失败原因，帮遛预览结果也写这儿给界面轮询。</li>
 *   <li>{@code sports-award-progress.json}（公共，不按账号）：本地学习的总进度参考值，
 *       跨号才有用所以不隔离；同 ID 跨账号是不是同距离还没样本对上，界面只能标参考值。</li>
 * </ul>
 *
 * <p>读不到、文件损坏、字段缺失一律返回空结构不抛异常——缓存坏了最多当没拉过，
 * 不能让设置页或者任务轮次跟着崩。写盘走 {@code FileUtil.write2File}（临时文件加原子替换），
 * 本类内部按文件串行化读改写；跨进程靠拆文件分工，不靠文件锁。
 */
public final class SportsStore {

    private SportsStore() {
    }

    private static final int VERSION = 1;

    // ═══════════════════════════ 数据结构 ═══════════════════════════

    /** 服务端奖品原样六个字段（queryAward.awardList，12-15 实包核过键名）。 */
    public static final class Award {
        public final String awardId;
        public final String awardType;
        public final String cityId;
        public final String fringeText;
        public final String image;
        public final String name;

        public Award(String awardId, String awardType, String cityId,
                     String fringeText, String image, String name) {
            this.awardId = nz(awardId);
            this.awardType = nz(awardType);
            this.cityId = nz(cityId);
            this.fringeText = nz(fringeText);
            this.image = nz(image);
            this.name = nz(name);
        }

        /** 现金按类型加名字双认（样本是 BENEFIT 的「0.5元现金」），不写死列表第一件。 */
        public boolean isCash() {
            return "BENEFIT".equals(awardType) && name.contains("现金");
        }

        public static Award fromServer(JSONObject o) {
            return o == null ? null : new Award(o.optString("awardId"), o.optString("awardType"),
                    o.optString("cityId"), o.optString("fringeText"),
                    o.optString("image"), o.optString("name"));
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            put(o, "awardId", awardId);
            put(o, "awardType", awardType);
            put(o, "cityId", cityId);
            put(o, "fringeText", fringeText);
            put(o, "image", image);
            put(o, "name", name);
            return o;
        }
    }

    /** 一座可选城市和它的奖品。error 非空表示这座城这次没拉到，界面要说清，不能装空列表。 */
    public static final class CityAwards {
        public final String cityId;
        public final String cityName;
        public final String multiPlayingFlag;
        public final List<Award> awards;
        public final long fetchedAt;
        public final String error;

        public CityAwards(String cityId, String cityName, String multiPlayingFlag,
                          List<Award> awards, long fetchedAt, String error) {
            this.cityId = nz(cityId);
            this.cityName = nz(cityName);
            this.multiPlayingFlag = nz(multiPlayingFlag);
            this.awards = awards == null ? new ArrayList<>() : awards;
            this.fetchedAt = fetchedAt;
            this.error = nz(error);
        }
    }

    /**
     * 已开城市快照（listplayingrecord 一条，按 cityId 去重后存）。
     * 设置页已开的城显示这里的实际奖品和进度，不能拿本地预选冒充。
     */
    public static final class OpenedCity {
        public final String cityId;
        public final String cityName;
        public final String playingId;
        public final String playingType;
        public final String status;
        public final String awardId;
        public final String awardName;
        public final String awardType;
        public final String awardImage;
        public final String currentSiteName;
        public final long usedPoints;
        public final long unlockPoints;
        public final double progress;
        public final boolean selectFlag;

        public OpenedCity(String cityId, String cityName, String playingId, String playingType,
                          String status, String awardId, String awardName, String awardType,
                          String awardImage, String currentSiteName, long usedPoints,
                          long unlockPoints, double progress, boolean selectFlag) {
            this.cityId = nz(cityId);
            this.cityName = nz(cityName);
            this.playingId = nz(playingId);
            this.playingType = nz(playingType);
            this.status = nz(status);
            this.awardId = nz(awardId);
            this.awardName = nz(awardName);
            this.awardType = nz(awardType);
            this.awardImage = nz(awardImage);
            this.currentSiteName = nz(currentSiteName);
            this.usedPoints = usedPoints;
            this.unlockPoints = unlockPoints;
            this.progress = progress;
            this.selectFlag = selectFlag;
        }

        /** 新人城市 playingType=ACTIVE、普通城 NORMAL（12-15 实包），名字只作兜底。 */
        public boolean isNewcomer() {
            return "ACTIVE".equals(playingType)
                    || (StringUtil.isEmpty(playingType) && "新人城市".equals(cityName));
        }

        public boolean finished() {
            return progress >= 1.0d || (unlockPoints > 0 && usedPoints >= unlockPoints);
        }

        public static OpenedCity fromServer(JSONObject o) {
            if (o == null) {
                return null;
            }
            return new OpenedCity(o.optString("cityId"), o.optString("cityName"),
                    o.optString("playingId"), o.optString("playingType"), o.optString("status"),
                    o.optString("awardId"), o.optString("awardName"), o.optString("awardType"),
                    o.optString("awardImage"), o.optString("currentSiteName"),
                    toLong(o.optString("usedPoints"), 0), toLong(o.optString("unlockPoints"), 0),
                    o.optDouble("progress", -1), o.optBoolean("selectFlag", false));
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            put(o, "cityId", cityId);
            put(o, "cityName", cityName);
            put(o, "playingId", playingId);
            put(o, "playingType", playingType);
            put(o, "status", status);
            put(o, "awardId", awardId);
            put(o, "awardName", awardName);
            put(o, "awardType", awardType);
            put(o, "awardImage", awardImage);
            put(o, "currentSiteName", currentSiteName);
            put(o, "usedPoints", usedPoints);
            put(o, "unlockPoints", unlockPoints);
            try { o.put("progress", progress); } catch (Throwable ignore) { }
            try { o.put("selectFlag", selectFlag); } catch (Throwable ignore) { }
            return o;
        }
    }

    /** 奖品缓存整份。playState 是上次刷新时的开通状态，界面文案别说得像实时。 */
    public static final class AwardsCache {
        public final long fetchedAt;
        public final String playState;
        public final String currentCityId;
        public final List<CityAwards> cities;
        public final List<OpenedCity> opened;

        public AwardsCache(long fetchedAt, String playState, String currentCityId,
                           List<CityAwards> cities, List<OpenedCity> opened) {
            this.fetchedAt = fetchedAt;
            this.playState = nz(playState);
            this.currentCityId = nz(currentCityId);
            this.cities = cities == null ? new ArrayList<>() : cities;
            this.opened = opened == null ? new ArrayList<>() : opened;
        }

        public CityAwards city(String cityId) {
            for (CityAwards c : cities) {
                if (c.cityId.equals(cityId)) {
                    return c;
                }
            }
            return null;
        }

        public OpenedCity openedCity(String cityId) {
            for (OpenedCity c : opened) {
                if (c.cityId.equals(cityId)) {
                    return c;
                }
            }
            return null;
        }
    }

    /** 一座城的预选。上海开瓶器同名两个 ID，只存名称不够，ID 和名称都存。 */
    public static final class Choice {
        public final String cityId;
        public final String cityName;
        public final String awardId;
        public final String name;
        public final long chosenAt;

        public Choice(String cityId, String cityName, String awardId, String name, long chosenAt) {
            this.cityId = nz(cityId);
            this.cityName = nz(cityName);
            this.awardId = nz(awardId);
            this.name = nz(name);
            this.chosenAt = chosenAt;
        }
    }

    /** 帮遛对象。code 只活在本类文件和调用接口那一刻，日志/计数键一律用 id 或序号。 */
    public static final class AssistTarget {
        public final String id;
        public final String code;
        public final String nickname;
        public final long addedAt;

        public AssistTarget(String code, String nickname, long addedAt) {
            this.code = nz(code).trim();
            this.id = idOf(this.code);
            this.nickname = nz(nickname);
            this.addedAt = addedAt;
        }

        /** 码的哈希前 16 位：够认人，反推不回码。 */
        public static String idOf(String code) {
            try {
                byte[] d = MessageDigest.getInstance("SHA-256")
                        .digest(nz(code).trim().getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 8; i++) {
                    sb.append(String.format("%02x", d[i] & 0xff));
                }
                return sb.toString();
            } catch (Throwable t) {
                return String.valueOf(nz(code).hashCode());
            }
        }
    }

    /** 宿主独写的帮遛运行状态（一个对象一份）。日期都是 yyyy-MM-dd。 */
    public static final class AssistRuntime {
        public final String firstAssistedDate;
        public final String lastAssistedDate;
        /** 绑定被拒时服务端说的绑定人名字，解析不出留空，不猜。 */
        public final String bindingName;
        /** 绑定还剩天数（撞错误那天记的），-1 不知道。 */
        public final int bindingDays;
        public final String bindingSeenDate;

        public AssistRuntime(String first, String last, String bindingName,
                             int bindingDays, String bindingSeenDate) {
            this.firstAssistedDate = nz(first);
            this.lastAssistedDate = nz(last);
            this.bindingName = nz(bindingName);
            this.bindingDays = bindingDays;
            this.bindingSeenDate = nz(bindingSeenDate);
        }

        public static AssistRuntime empty() {
            return new AssistRuntime("", "", "", -1, "");
        }
    }

    /** 跨进程刷新状态（第二批三个 op 共用，action 分清是哪件事）。 */
    public static final class RefreshState {
        public static final String RUNNING = "running";
        public static final String DONE = "done";
        public static final String FAILED = "failed";

        public final String action;
        public final String state;
        public final long startedAt;
        public final long finishedAt;
        public final String message;
        /** 预览类结果原样放这儿（昵称/体力等），邀请码本身不进这个文件。 */
        public final JSONObject result;

        public RefreshState(String action, String state, long startedAt, long finishedAt,
                            String message, JSONObject result) {
            this.action = nz(action);
            this.state = nz(state);
            this.startedAt = startedAt;
            this.finishedAt = finishedAt;
            this.message = nz(message);
            this.result = result;
        }

        public boolean isRunning() { return RUNNING.equals(state); }
        public boolean isDone() { return DONE.equals(state); }
        public boolean isFailed() { return FAILED.equals(state); }
    }

    /** 本地学习的总进度参考值。 */
    public static final class LearnedProgress {
        public final String awardId;
        public final String name;
        public final long totalProgress;
        public final long recordedAt;

        public LearnedProgress(String awardId, String name, long totalProgress, long recordedAt) {
            this.awardId = nz(awardId);
            this.name = nz(name);
            this.totalProgress = totalProgress;
            this.recordedAt = recordedAt;
        }
    }

    // ═══════════════════════════ 奖品缓存 ═══════════════════════════

    /** 没拉过/损坏返回 null，界面据此显示「未拉取」，不编 0/4 这种像真数据的数。 */
    public static synchronized AwardsCache readAwards(String userId) {
        JSONObject root = readJson(FileUtil.getSportsAwardsFile(userId));
        if (root == null) {
            return null;
        }
        List<CityAwards> cities = new ArrayList<>();
        JSONArray ca = root.optJSONArray("cities");
        for (int i = 0; ca != null && i < ca.length(); i++) {
            JSONObject c = ca.optJSONObject(i);
            if (c == null) {
                continue;
            }
            List<Award> awards = new ArrayList<>();
            JSONArray aa = c.optJSONArray("awards");
            for (int j = 0; aa != null && j < aa.length(); j++) {
                Award a = Award.fromServer(aa.optJSONObject(j));
                if (a != null && !StringUtil.isEmpty(a.awardId)) {
                    awards.add(a);
                }
            }
            cities.add(new CityAwards(c.optString("cityId"), c.optString("cityName"),
                    c.optString("multiPlayingFlag"), awards, c.optLong("fetchedAt"),
                    c.optString("error")));
        }
        List<OpenedCity> opened = new ArrayList<>();
        JSONArray oa = root.optJSONArray("opened");
        for (int i = 0; oa != null && i < oa.length(); i++) {
            OpenedCity o = OpenedCity.fromServer(oa.optJSONObject(i));
            if (o != null && !StringUtil.isEmpty(o.cityId)) {
                opened.add(o);
            }
        }
        return new AwardsCache(root.optLong("fetchedAt"), root.optString("playState"),
                root.optString("currentCityId"), cities, opened);
    }

    public static synchronized void writeAwards(String userId, AwardsCache cache) {
        if (cache == null) {
            return;
        }
        JSONObject root = base();
        put(root, "fetchedAt", cache.fetchedAt);
        put(root, "playState", cache.playState);
        put(root, "currentCityId", cache.currentCityId);
        JSONArray cities = new JSONArray();
        for (CityAwards c : cache.cities) {
            JSONObject o = new JSONObject();
            put(o, "cityId", c.cityId);
            put(o, "cityName", c.cityName);
            put(o, "multiPlayingFlag", c.multiPlayingFlag);
            put(o, "fetchedAt", c.fetchedAt);
            put(o, "error", c.error);
            JSONArray awards = new JSONArray();
            for (Award a : c.awards) {
                awards.put(a.toJson());
            }
            try { o.put("awards", awards); } catch (Throwable ignore) { }
            cities.put(o);
        }
        JSONArray opened = new JSONArray();
        for (OpenedCity c : cache.opened) {
            opened.put(c.toJson());
        }
        try {
            root.put("cities", cities);
            root.put("opened", opened);
        } catch (Throwable ignore) {
        }
        writeJson(FileUtil.getSportsAwardsFile(userId), root);
    }

    /**
     * 任务轮次顺手更新已开快照（不碰各城奖品缓存）：开完城、走完一座之后，
     * 设置页不用等下次点刷新才看到实际奖品。还没拉过缓存时只存快照，fetchedAt 留 0
     * 表示奖品列表没拉过，界面别把快照时间当列表拉取时间。
     */
    public static synchronized void updateOpenedSnapshot(String userId, String playState,
                                                         List<OpenedCity> opened) {
        AwardsCache cur = readAwards(userId);
        writeAwards(userId, new AwardsCache(cur == null ? 0 : cur.fetchedAt,
                StringUtil.isEmpty(playState) && cur != null ? cur.playState : playState,
                cur == null ? "" : cur.currentCityId,
                cur == null ? new ArrayList<>() : cur.cities, opened));
    }

    // ═══════════════════════════ 预选 / 邀请码 / 帮遛对象 ═══════════════════════════

    /** 全部预选，键 cityId，顺序按落盘顺序。 */
    public static synchronized Map<String, Choice> readChoices(String userId) {
        Map<String, Choice> out = new LinkedHashMap<>();
        JSONObject choices = choiceRoot(userId).optJSONObject("choices");
        if (choices == null) {
            return out;
        }
        Iterator<String> keys = choices.keys();
        while (keys.hasNext()) {
            String cityId = keys.next();
            JSONObject c = choices.optJSONObject(cityId);
            if (c != null && !StringUtil.isEmpty(c.optString("awardId"))) {
                out.put(cityId, new Choice(cityId, c.optString("cityName"),
                        c.optString("awardId"), c.optString("name"), c.optLong("chosenAt")));
            }
        }
        return out;
    }

    public static synchronized Choice choice(String userId, String cityId) {
        return readChoices(userId).get(cityId);
    }

    public static synchronized void setChoice(String userId, Choice choice) {
        if (choice == null || StringUtil.isEmpty(choice.cityId)) {
            return;
        }
        JSONObject root = choiceRoot(userId);
        JSONObject choices = root.optJSONObject("choices");
        if (choices == null) {
            choices = new JSONObject();
        }
        JSONObject c = new JSONObject();
        put(c, "cityName", choice.cityName);
        put(c, "awardId", choice.awardId);
        put(c, "name", choice.name);
        put(c, "chosenAt", choice.chosenAt > 0 ? choice.chosenAt : System.currentTimeMillis());
        try {
            choices.put(choice.cityId, c);
            root.put("choices", choices);
        } catch (Throwable ignore) {
        }
        writeJson(FileUtil.getSportsChoiceFile(userId), root);
    }

    public static synchronized void clearChoice(String userId, String cityId) {
        JSONObject root = choiceRoot(userId);
        JSONObject choices = root.optJSONObject("choices");
        if (choices != null && choices.has(cityId)) {
            choices.remove(cityId);
            writeJson(FileUtil.getSportsChoiceFile(userId), root);
        }
    }

    public static synchronized String ownInviteCode(String userId) {
        return choiceRoot(userId).optString("ownInviteCode");
    }

    public static synchronized long ownInviteCodeFetchedAt(String userId) {
        return choiceRoot(userId).optLong("ownInviteCodeFetchedAt");
    }

    public static synchronized void setOwnInviteCode(String userId, String code) {
        JSONObject root = choiceRoot(userId);
        put(root, "ownInviteCode", nz(code).trim());
        put(root, "ownInviteCodeFetchedAt", System.currentTimeMillis());
        writeJson(FileUtil.getSportsChoiceFile(userId), root);
    }

    public static synchronized List<AssistTarget> assistTargets(String userId) {
        List<AssistTarget> out = new ArrayList<>();
        JSONArray a = choiceRoot(userId).optJSONArray("assistTargets");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !StringUtil.isEmpty(o.optString("code"))) {
                out.add(new AssistTarget(o.optString("code"), o.optString("nickname"),
                        o.optLong("addedAt")));
            }
        }
        return out;
    }

    /** 单选启用的是哪个（对象 id）。没选/选的已被删返回空串。 */
    public static synchronized String enabledAssistId(String userId) {
        String id = choiceRoot(userId).optString("assistEnabledId");
        for (AssistTarget t : assistTargets(userId)) {
            if (t.id.equals(id)) {
                return id;
            }
        }
        return "";
    }

    public static synchronized AssistTarget enabledAssistTarget(String userId) {
        String id = enabledAssistId(userId);
        for (AssistTarget t : assistTargets(userId)) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** 加对象：同码去重（只补昵称），第一个对象自动单选启用。返回这个对象。 */
    public static synchronized AssistTarget addAssistTarget(String userId, String code, String nickname) {
        String clean = nz(code).trim();
        if (StringUtil.isEmpty(clean)) {
            return null;
        }
        List<AssistTarget> list = assistTargets(userId);
        String enabled = enabledAssistId(userId);
        AssistTarget found = null;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).code.equals(clean)) {
                found = StringUtil.isEmpty(nickname) ? list.get(i)
                        : new AssistTarget(clean, nickname, list.get(i).addedAt);
                list.set(i, found);
                break;
            }
        }
        if (found == null) {
            found = new AssistTarget(clean, nickname, System.currentTimeMillis());
            list.add(found);
        }
        if (StringUtil.isEmpty(enabled)) {
            enabled = found.id;
        }
        saveAssist(userId, list, enabled, null);
        return found;
    }

    public static synchronized void removeAssistTarget(String userId, String id) {
        List<AssistTarget> list = assistTargets(userId);
        list.removeIf(t -> t.id.equals(id));
        String enabled = enabledAssistId(userId);
        if (enabled.equals(id)) {
            enabled = list.isEmpty() ? "" : list.get(0).id;
        }
        saveAssist(userId, list, enabled, null);
    }

    public static synchronized void setEnabledAssist(String userId, String id) {
        List<AssistTarget> list = assistTargets(userId);
        for (AssistTarget t : list) {
            if (t.id.equals(id)) {
                saveAssist(userId, list, id, null);
                return;
            }
        }
    }

    /**
     * 旧多码字段 {@code sportsAssistCodes} 一次性迁移：全部保留、去重、默认启用第一个，
     * 打迁移标记，之后再也不读旧字段、更不回写。旧字段留注册只读，就是免得两个进程
     * 谁先保存配置都把码丢了。已经有对象也要合并（用户可能先在界面加了人），
     * 列表非空就跳过会把旧码整批丢掉还打上标记；已有的单选不抢。
     *
     * @return 本次迁进来的个数
     */
    public static synchronized int migrateLegacyAssistCodes(String userId, String raw) {
        JSONObject root = choiceRoot(userId);
        if (root.optBoolean("assistMigrated", false)) {
            return 0;
        }
        List<AssistTarget> list = assistTargets(userId);
        int added = 0;
        if (!StringUtil.isEmpty(raw)) {
            for (String part : raw.split("[\\s,;，；]+")) {
                String code = part.trim();
                boolean dup = false;
                for (AssistTarget t : list) {
                    dup |= t.code.equals(code);
                }
                if (!StringUtil.isEmpty(code) && !dup) {
                    list.add(new AssistTarget(code, "", System.currentTimeMillis()));
                    added++;
                }
            }
        }
        String enabled = enabledAssistId(userId);
        if (StringUtil.isEmpty(enabled) && !list.isEmpty()) {
            enabled = list.get(0).id;
        }
        saveAssist(userId, list, enabled, Boolean.TRUE);
        return added;
    }

    private static void saveAssist(String userId, List<AssistTarget> list,
                                   String enabledId, Boolean migrated) {
        JSONObject root = choiceRoot(userId);
        JSONArray a = new JSONArray();
        for (AssistTarget t : list) {
            JSONObject o = new JSONObject();
            put(o, "code", t.code);
            put(o, "nickname", t.nickname);
            put(o, "addedAt", t.addedAt);
            a.put(o);
        }
        try {
            root.put("assistTargets", a);
            root.put("assistEnabledId", nz(enabledId));
            if (migrated != null) {
                root.put("assistMigrated", migrated.booleanValue());
            }
        } catch (Throwable ignore) {
        }
        writeJson(FileUtil.getSportsChoiceFile(userId), root);
    }

    private static JSONObject choiceRoot(String userId) {
        JSONObject root = readJson(FileUtil.getSportsChoiceFile(userId));
        return root == null ? base() : root;
    }

    // ═══════════════════════════ 运行状态（宿主独写） ═══════════════════════════

    public static synchronized AssistRuntime assistRuntime(String userId, String targetId) {
        JSONObject all = runtimeRoot(userId).optJSONObject("assist");
        JSONObject o = all == null ? null : all.optJSONObject(nz(targetId));
        return o == null ? AssistRuntime.empty()
                : new AssistRuntime(o.optString("firstAssistedDate"),
                        o.optString("lastAssistedDate"), o.optString("bindingName"),
                        o.optInt("bindingDays", -1), o.optString("bindingSeenDate"));
    }

    public static synchronized void saveAssistRuntime(String userId, String targetId,
                                                      AssistRuntime r) {
        JSONObject root = runtimeRoot(userId);
        JSONObject all = root.optJSONObject("assist");
        if (all == null) {
            all = new JSONObject();
        }
        JSONObject o = new JSONObject();
        put(o, "firstAssistedDate", r.firstAssistedDate);
        put(o, "lastAssistedDate", r.lastAssistedDate);
        put(o, "bindingName", r.bindingName);
        put(o, "bindingDays", r.bindingDays);
        put(o, "bindingSeenDate", r.bindingSeenDate);
        try {
            all.put(nz(targetId), o);
            root.put("assist", all);
        } catch (Throwable ignore) {
        }
        writeJson(FileUtil.getSportsRuntimeFile(userId), root);
    }

    /**
     * 这个账号撞到过这个类型的前进事件任务没有。浏览/点击类事件没实包，
     * 第一次撞到要把整条链的原始回包留诊断样本；标记落盘而不是按天，
     * 免得以后每天都为同一种事件再报一条诊断、把结果词降一级。
     */
    public static synchronized boolean hasSeenEventTaskType(String userId, String type) {
        JSONObject seen = runtimeRoot(userId).optJSONObject("seenEventTaskTypes");
        return seen != null && seen.optBoolean(nz(type), false);
    }

    public static synchronized void markSeenEventTaskType(String userId, String type) {
        JSONObject root = runtimeRoot(userId);
        JSONObject seen = root.optJSONObject("seenEventTaskTypes");
        if (seen == null) {
            seen = new JSONObject();
        }
        put(seen, nz(type), true);
        try {
            root.put("seenEventTaskTypes", seen);
        } catch (Throwable ignore) {
        }
        writeJson(FileUtil.getSportsRuntimeFile(userId), root);
    }

    private static JSONObject runtimeRoot(String userId) {
        JSONObject root = readJson(FileUtil.getSportsRuntimeFile(userId));
        return root == null ? base() : root;
    }

    // ═══════════════════════════ 刷新状态 ═══════════════════════════

    public static synchronized RefreshState readRefreshState(String userId) {
        JSONObject o = readJson(FileUtil.getSportsRefreshStateFile(userId));
        return o == null ? null : new RefreshState(o.optString("action"), o.optString("state"),
                o.optLong("startedAt"), o.optLong("finishedAt"), o.optString("message"),
                o.optJSONObject("result"));
    }

    public static synchronized void markRefreshRunning(String userId, String action) {
        writeRefresh(userId, new RefreshState(action, RefreshState.RUNNING,
                System.currentTimeMillis(), 0, "", null));
    }

    /** 进行中更新一句进度（比如正在补奖品图片），startedAt 不动，界面轮询才对得上这一轮。 */
    public static synchronized void updateRefreshMessage(String userId, String action, String message) {
        RefreshState cur = readRefreshState(userId);
        if (cur == null || !cur.isRunning() || !cur.action.equals(action)) {
            return;
        }
        writeRefresh(userId, new RefreshState(action, RefreshState.RUNNING,
                cur.startedAt, 0, message, null));
    }

    /**
     * 奖品缩略图文件（宿主刷新时下载，界面只读）。awardId 来自服务端，
     * 进文件名之前只留字母数字下划线短横，免得拼出目录之外的路径；
     * 清洗完是空的返回 null，界面回落占位。
     */
    public static File awardImageFile(String userId, String awardId) {
        String safe = nz(awardId).replaceAll("[^A-Za-z0-9_-]", "");
        return safe.isEmpty() ? null
                : new File(FileUtil.getSportsAwardImageDirectory(userId), safe + ".img");
    }

    public static synchronized void markRefreshDone(String userId, String action,
                                                    String message, JSONObject result) {
        RefreshState cur = readRefreshState(userId);
        writeRefresh(userId, new RefreshState(action, RefreshState.DONE,
                cur == null ? 0 : cur.startedAt, System.currentTimeMillis(), message, result));
    }

    /** 失败必须写原因：账号对不上、接口拒、未开通都要说清，不学会员静默等超时。 */
    public static synchronized void markRefreshFailed(String userId, String action, String message) {
        RefreshState cur = readRefreshState(userId);
        writeRefresh(userId, new RefreshState(action, RefreshState.FAILED,
                cur == null ? 0 : cur.startedAt, System.currentTimeMillis(), message, null));
    }

    private static void writeRefresh(String userId, RefreshState s) {
        JSONObject o = base();
        put(o, "action", s.action);
        put(o, "state", s.state);
        put(o, "startedAt", s.startedAt);
        put(o, "finishedAt", s.finishedAt);
        put(o, "message", s.message);
        if (s.result != null) {
            try { o.put("result", s.result); } catch (Throwable ignore) { }
        }
        writeJson(FileUtil.getSportsRefreshStateFile(userId), o);
    }

    // ═══════════════════════════ 本地学习参考值（公共） ═══════════════════════════

    public static synchronized Map<String, LearnedProgress> learnedProgress() {
        Map<String, LearnedProgress> out = new LinkedHashMap<>();
        JSONObject root = readJson(FileUtil.getSportsAwardProgressFile());
        JSONObject awards = root == null ? null : root.optJSONObject("awards");
        if (awards == null) {
            return out;
        }
        Iterator<String> keys = awards.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            JSONObject o = awards.optJSONObject(id);
            if (o != null && o.optLong("totalProgress") > 0) {
                out.put(id, new LearnedProgress(id, o.optString("name"),
                        o.optLong("totalProgress"), o.optLong("recordedAt")));
            }
        }
        return out;
    }

    public static synchronized LearnedProgress learnedProgress(String awardId) {
        return learnedProgress().get(awardId);
    }

    /**
     * 哪个号开过哪件奖品，就把总进度记下来。已开快照里现成的也顺手学，
     * 不用等新开城；同值不重写，省得每轮都动公共文件。
     */
    public static synchronized void learnProgress(String awardId, String name, long totalProgress) {
        if (StringUtil.isEmpty(awardId) || totalProgress <= 0) {
            return;
        }
        LearnedProgress cur = learnedProgress(awardId);
        if (cur != null && cur.totalProgress == totalProgress) {
            return;
        }
        JSONObject root = readJson(FileUtil.getSportsAwardProgressFile());
        if (root == null) {
            root = base();
        }
        JSONObject awards = root.optJSONObject("awards");
        if (awards == null) {
            awards = new JSONObject();
        }
        JSONObject o = new JSONObject();
        put(o, "name", name);
        put(o, "totalProgress", totalProgress);
        put(o, "recordedAt", System.currentTimeMillis());
        try {
            awards.put(awardId, o);
            root.put("awards", awards);
        } catch (Throwable ignore) {
        }
        writeJson(FileUtil.getSportsAwardProgressFile(), root);
    }

    public static synchronized void learnFromOpened(List<OpenedCity> opened) {
        if (opened == null) {
            return;
        }
        for (OpenedCity c : opened) {
            if (!c.isNewcomer()) {
                learnProgress(c.awardId, c.awardName, c.unlockPoints);
            }
        }
    }

    // ═══════════════════════════ 工具 ═══════════════════════════

    private static JSONObject base() {
        JSONObject o = new JSONObject();
        put(o, "version", VERSION);
        return o;
    }

    private static JSONObject readJson(File file) {
        try {
            if (file == null || !file.isFile()) {
                return null;
            }
            String text = FileUtil.readFromFile(file);
            return StringUtil.isEmpty(text) ? null : new JSONObject(text);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void writeJson(File file, JSONObject root) {
        try {
            FileUtil.write2File(root.toString(2), file);
        } catch (Throwable ignore) {
            // 缓存写不进去不拖垮任务轮次；界面下次刷新会再写
        }
    }

    private static void put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value == null ? "" : value);
        } catch (Throwable ignore) {
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    static long toLong(String text, long def) {
        try {
            return StringUtil.isEmpty(text) ? def : Long.parseLong(text.trim());
        } catch (Throwable t) {
            try {
                return (long) Double.parseDouble(text.trim());
            } catch (Throwable ignore) {
                return def;
            }
        }
    }
}
