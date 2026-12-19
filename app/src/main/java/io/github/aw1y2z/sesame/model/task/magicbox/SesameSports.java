package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 体育乐游记（alisports「dog」活动），2026-12-19 重构第一批：核心流程加存储。
 *
 * <p>设计见 {@code sports-redesign-2026-12-19.md}，接口和参数来源见实现地图第 4 节，
 * 参数都是 12-15/12-17/12-18 实包对过的；没实包的（queryAward 的 cityKey、当日上限、
 * 停滞档、绑定被拒的原始形态）按防御写，第一次撞到把原始返回进诊断，不拿防御代码
 * 当已验证。主干（签到、任务、前进、事件）还是 F 加 Lovesky 那套实轮跑通过的，
 * 这次是在它前面加只读分档和新手分支、把开城前移到前进前、把收尾补齐。
 *
 * <p>一轮顺序：探测 → 只读分档 → 新手分支（内嵌无开关）→ 自动开城（开关，与奖品绑死）
 * → 领体力 → 前进（换城内嵌）→ 补体力最多两轮 → 刮刮乐/集卡提醒 → 帮遛 → 提现。
 * 轮末不切回开局城市：平时根本不换城，真换了说明开局城走完或到上限，切回去没意义
 * 还多一次接口，新人城市走完就消失、切回更是错的（2026-12-19 收口）。
 *
 * <p>日志走框架作用域：日常（内部码 sportsDaily，不冒充开关字段）、自动开启新城市、
 * 自动帮遛好友、自动提现四个配置项，关着的不登记；收益只记服务端确认的，失败走
 * {@code Log.diagnosis}。自写调试转储已删——它里面有 friendListInfo 原始返回，
 * 本人邀请码可能在里面，删转储一并解决。
 */
public class SesameSports {

    private static final String TAG = SesameSports.class.getSimpleName();

    private static final int CALIBRATE_EVERY = 5;
    private static final long SWITCH_INTERVAL_MS = 800L;
    private static final long FORWARD_INTERVAL_MIN_MS = 1200L;
    private static final long FORWARD_INTERVAL_MAX_MS = 2600L;
    /** 任务防死循环上限。数的是尝试不是完成（旧开关文案写「最多做 20 个」是错的），能动手的也就 9 个上下。 */
    private static final int MAX_TASK_ATTEMPTS = 40;
    /** 拉条拉到 0（不限制）时防死循环的内部硬上限，不显示、不进设置。 */
    private static final int FORWARD_HARD_CAP = 1000;
    private static final int MAX_SUPPLEMENTS = 2;
    /** 本模块今天提现成功过。Status 按账号落 status.json、每日重置，所以多号各记各的。 */
    private static final String FLAG_WITHDRAWN = "sports::withdrawnToday";
    /** 服务端以 41809「每天只能够提现」拒过（多半手动提过）。跟成功分开记，跳过原因才说得清。 */
    private static final String FLAG_WITHDRAW_DAILY_LIMIT = "sports::withdrawDailyLimitToday";
    /** 最低提现金额拉条上限：10 元。存储仍是分。 */
    public static final int WITHDRAW_MIN_MAX_FEN = 1000;
    /** 最低提现金额拉条步进：0.1 元。 */
    public static final int WITHDRAW_MIN_STEP_FEN = 10;

    /**
     * 把最低提现金额收进拉条范围，界面和运行共用这一份，免得显示一套、判断另一套。
     *
     * <p>2026-12-19 晚用户定：0–10 元、步进 0.1，0 是不限制（有余额就提）。存量规则：
     * 超过 10 元夹到 10 元；不是 0.1 整数倍的正数<b>向上</b>对齐（1.55 元按 1.6 元算），
     * 因为向下对齐会比用户原先设的更早动真钱，更要紧的是 0.01–0.09 元不能被对齐成 0，
     * 那等于悄悄把「设了小门槛」变成「不限制」。0 本身只来自拉条拉到 0（旧字段下限是
     * 1 分，存量里没有 0）。本方法只算有效值、不回写配置；字段范围先把超过 10 元的夹住，
     * 非整角的原值还留在文件里，用户真动了拉条、松手时才落新值。
     */
    public static int normalizeWithdrawMinFen(int fen) {
        if (fen <= 0) {
            return 0;
        }
        if (fen >= WITHDRAW_MIN_MAX_FEN) {
            return WITHDRAW_MIN_MAX_FEN;
        }
        return ((fen + WITHDRAW_MIN_STEP_FEN - 1) / WITHDRAW_MIN_STEP_FEN) * WITHDRAW_MIN_STEP_FEN;
    }

    private static String yuanText(int fen) {
        return String.format(Locale.CHINA, "%.2f 元", fen / 100.0);
    }

    /** 一轮的配置。开城和提现传原始开关值，强制执行不绕；其余由 MagicBox 按强制口径算好传进来。 */
    public static final class Config {
        public final String userId;
        public final boolean force;
        /** 0 不限制，1–200 跨城市总预算。 */
        public final int maxForwardPerRun;
        public final boolean autoOpenCity;
        public final boolean autoAssist;
        public final boolean autoWithdraw;
        public final int withdrawMinFen;
        /** 旧多码字段原文，只作一次性迁移来源，迁完再也不读、更不回写。 */
        public final String legacyAssistCodes;

        public Config(String userId, boolean force, int maxForwardPerRun, boolean autoOpenCity,
                      boolean autoAssist, boolean autoWithdraw, int withdrawMinFen,
                      String legacyAssistCodes) {
            this.userId = userId == null ? "" : userId;
            this.force = force;
            this.maxForwardPerRun = maxForwardPerRun;
            this.autoOpenCity = autoOpenCity;
            this.autoAssist = autoAssist;
            this.autoWithdraw = autoWithdraw;
            this.withdrawMinFen = normalizeWithdrawMinFen(withdrawMinFen);
            this.legacyAssistCodes = legacyAssistCodes == null ? "" : legacyAssistCodes;
        }
    }

    private final Config cfg;

    // 本轮状态（任务对象每轮新建，但字段仍按一轮口径放，不跨轮留）
    private String playState = "";
    private String nodeState = "";
    private String currentPlayingId = "";
    private String currentCityId = "";
    private String currentCityName = "";
    private String signFlag = "";
    private String taskActivityId = SesameSportsRpcCall.TASK_ACTIVITY_ID;
    private int points = -1;
    private int unit = 2000;
    private List<Record> records = new ArrayList<>();
    private boolean newcomerRound;
    private boolean canPlay;
    private boolean fatal;
    private boolean forwardFailed;
    private boolean cardsComplete;
    private String cardsCompleteText = "";
    private int totalForward;
    private int supplements;
    private final Set<String> enteredCities = new HashSet<>();
    private final Set<String> supplementedActivities = new HashSet<>();

    public SesameSports(Config cfg) {
        this.cfg = cfg;
    }

    public void run() {
        // 强制执行说明行（2026-12-19 晚用户定）：提现是真钱、开城选的是实物，
        // 强制执行不绕这两个开关，其余照绕；运行日志里必须有一行写清两个开关的实际状态。
        // Log.magicBox 双写专项和运行，所以这一行运行日志里一定有。
        if (cfg.force) {
            Log.magicBox("体育乐游记: 本次强制执行：自动开启新城市开关"
                    + (cfg.autoOpenCity ? "开着照常执行" : "关着没开城")
                    + "、自动提现开关"
                    + (cfg.autoWithdraw ? "开着照常执行" : "关着没提现")
                    + "（强制执行不绕这两个开关；新手预开上海无开关，不算自动开城）");
        }
        // 旧邀请码迁移不等帮遛开关开：开关关着时用户先进对象页加了人，
        // 旧实现会因为列表非空把旧码整批丢掉还打上已迁移标记（第三批自审抓到）
        int migratedCodes = SportsStore.migrateLegacyAssistCodes(cfg.userId, cfg.legacyAssistCodes);
        if (migratedCodes > 0) {
            Log.magicBox("体育乐游记: 旧邀请码已迁进帮遛对象（" + migratedCodes + " 个，默认启用第一个）");
        }
        item("日常", "sportsDaily", this::probeAndClassify);
        if (fatal) {
            return;
        }
        if (cfg.autoOpenCity) {
            openCityItem();
        }
        item("日常", "sportsDaily", () -> {
            dailyFlow();
            scratchStatus();
            cardReminder();
        });
        if (cfg.autoAssist) {
            assistItem();
        }
        if (cfg.autoWithdraw) {
            // 一天只提一次在查余额之前就挡：成功过不查接口，被 41809 拒过同样不查。
            // 两样分开写原因——前者是我们提成的，后者是服务端说今天那一笔已经用掉了。
            if (Status.hasFlagToday(FLAG_WITHDRAWN)) {
                Log.configItemSkipped("自动提现奖励余额", "sportsAutoWithdraw",
                        "今天已经提现成功过，一天只能提现一次，今天不再提");
            } else if (Status.hasFlagToday(FLAG_WITHDRAW_DAILY_LIMIT)) {
                Log.configItemSkipped("自动提现奖励余额", "sportsAutoWithdraw",
                        "服务端今天已按每日一笔拒过（41809，多半手动提过），今天不再试");
            } else {
                item("自动提现奖励余额", "sportsAutoWithdraw", this::withdrawIfNeeded);
            }
        }
    }

    /** 配置项隔离：这一项抛异常只记本层，入口里下一项照跑；本轮作废（代际取消）不吞。 */
    private void item(String name, String code, Runnable body) {
        try {
            Log.configItem(name, code, body);
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, name + " err:", t);
            MagicBox.reportCatch("体育乐游记", t);
            if ("sportsDaily".equals(code) && !canPlay) {
                fatal = true;
            }
        }
    }

    // ═══════════════════════════ 分档与新手 ═══════════════════════════

    private void probeAndClassify() {
        SesameSportsRpcCall.Result route = SesameSportsRpcCall.pageroute();
        if (route == null || !route.ok) {
            fail("活动探测", route, "本轮停在这里，后面的接口都不调");
            authNotifyIfToken(route);
            fatal = true;
            return;
        }
        String redirect = route.body() == null ? "" : route.body().optString("routeRedirectType");
        if (!StringUtil.isEmpty(redirect) && !"DOG_HOME".equals(redirect)
                && !"APPLET_HOME".equals(redirect)) {
            Log.magicBox("体育乐游记⏸️ 活动路由=" + redirect + "（不是活动首页），本次不执行");
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            fatal = true;
            return;
        }

        // 只读分档必须在 index 前面：没开通调 index 会建档，obtainPlayState 不会（实包两次）
        SesameSportsRpcCall.Result state = SesameSportsRpcCall.playState();
        playState = playStateOf(state);
        if (StringUtil.isEmpty(playState)) {
            fail("活动状态", state, "状态读不到就停，不猜");
            authNotifyIfToken(state);
            fatal = true;
            return;
        }
        if (!"INITIALIZE".equals(playState) && !"PLAYING".equals(playState)) {
            // 停滞档只有前端代码、无实包，不猜状态名：原始状态进日志，试着拉可选城市显形
            Log.magicBox("体育乐游记: 活动状态=" + playState + "（停滞档，原始返回 "
                    + Log.truncateRaw(raw(state)) + "）");
            records = listRecords();
            stagnant();
            return;
        }
        boolean initialize = "INITIALIZE".equals(playState);
        if (initialize) {
            newcomerRound = true;
            Log.magicBox("体育乐游记: 这个账号还没开通，本轮自动开通：建档、预开上海、切回新人城市");
        }
        if (!refreshIndex("体育首页")) {
            fatal = true;
            return;
        }
        if (!"PLAYING".equals(nodeState)) {
            Log.magicBox("体育乐游记: 节点状态=" + nodeState + "（停滞档）"
                    + (initialize ? "，自动建档没进新人城市" : ""));
            records = listRecords();
            if (initialize) {
                Log.reportTask("新手开通", false);
                notifyOnce("newcomerStuck", "体育乐游记自动开通没成功（状态 " + nodeState
                        + "），请在支付宝打开体育乐游记看一眼");
                fatal = true;
                return;
            }
            stagnant();
            return;
        }
        records = listRecords();
        Record current = currentRecord();
        // 刚建档时城市列表可能还没回来/名字缺失，兜底名单认不出新人城市也不能跳过预开上海：
        // INITIALIZE 建档后没有普通城，当前城就是新人城市
        if (current != null && (current.city.isNewcomer()
                || (initialize && normalRecords().isEmpty()))) {
            newcomerRound = true;
            if (normalRecords().isEmpty() && !preOpenShanghai(current)) {
                fatal = true;
                return;
            }
        }
        canPlay = true;
        Log.magicBox("体育乐游记: 当前城市=" + orQ(currentCityName)
                + " 体力=" + (points < 0 ? "?" : points) + " 每步最多 " + unit
                + " | 已开 " + records.size() + " 座：" + remainText());
    }

    /**
     * 停滞档防御处理：试 queryAward。没有普通城、上海还在可选列表里，就按新手例外
     * 预开上海（走完新人没选城就是这个形状）；其余情况开城交给自动开城那一项
     * （开关关着不替它开），拉不到就记原始状态跳过前进，收尾照常。
     */
    private void stagnant() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.queryAward();
        JSONObject body = r == null ? null : r.body();
        JSONArray cities = body == null ? null : body.optJSONArray("cityList");
        if (r == null || !r.ok || cities == null || cities.length() == 0) {
            Log.magicBox("体育乐游记: 停滞档拉不到可选城市（状态=" + playState + "/" + nodeState
                    + "，原始返回 " + Log.truncateRaw(raw(r)) + "），本轮不前进");
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        JSONObject shanghai = cityByName(cities, "上海");
        if (normalRecords().isEmpty() && shanghai != null) {
            newcomerRound = true;
            if (openShanghai(shanghai, r) && refreshIndex("开上海后首页")) {
                records = listRecords();
                canPlay = "PLAYING".equals(nodeState);
            }
            return;
        }
        Log.magicBox("体育乐游记: 停滞档还有 " + cities.length()
                + " 座可选城市，开城交给自动开启新城市那一项（开关关着本轮就不前进）");
        // canPlay 先留 false：自动开城开出城来会在那一项里把首页刷回来
    }

    /** 新手预开上海：选奖即开城并切换（不花体力），开完切回新人城市。顺序照 12-15 实包，只预开一座。 */
    private boolean preOpenShanghai(Record newcomer) {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.queryAward();
        JSONObject body = r == null ? null : r.body();
        JSONArray cities = body == null ? null : body.optJSONArray("cityList");
        JSONObject shanghai = cities == null ? null : cityByName(cities, "上海");
        if (r == null || !r.ok || shanghai == null) {
            fail("新手预开上海", r, "可选列表里找不到上海，停下不硬走新人城市，免得走完断在半路");
            notifyOnce("newcomerNoShanghai", "体育乐游记新手开通卡住了：可选城市里没有上海，本轮已停下");
            return false;
        }
        if (!openShanghai(shanghai, r)) {
            return false;
        }
        SesameSportsRpcCall.Result back = SesameSportsRpcCall.changeRecord(newcomer.city.playingId);
        if (back == null || !back.ok) {
            fail("切回新人城市", back, "上海已开好，切不回新人城市就停下，下一轮靠服务端状态续跑");
            return false;
        }
        if (!refreshIndex("切回新人城市后首页")) {
            return false;
        }
        records = listRecords();
        Log.magicBox("体育乐游记: 上海已预开好，已切回新人城市接着走");
        return true;
    }

    /**
     * 上海唯一例外（2026-12-19 已定）：选过按选的来；没选、或预选下架，现金兜底开上海
     * 并通知。现金按类型找，不写死第一件；列表里没现金就停下通知，不替选实物。
     * 新手不能断在半路，所以只有上海允许现金兜底，普通城没选就是不开。
     */
    private boolean openShanghai(JSONObject shanghai, SesameSportsRpcCall.Result firstQuery) {
        String cityId = shanghai.optString("cityId");
        List<SportsStore.Award> awards = awardsFor(cityId, "上海", firstQuery);
        if (awards == null) {
            notifyOnce("newcomerAwards", "体育乐游记新手开通卡住了：上海奖品列表没拉到，本轮已停下");
            return false;
        }
        SportsStore.Choice choice = choiceFor(cityId, "上海");
        SportsStore.Award picked = choice == null ? null : matchAward(awards, choice);
        String why = "";
        if (picked == null) {
            why = choice == null ? "没选上海奖品" : "选好的「" + choice.name + "」已经下架";
            for (SportsStore.Award a : awards) {
                if (a.isCash()) {
                    picked = a;
                    break;
                }
            }
            if (picked == null) {
                Log.magicBox("体育乐游记⚠️ 上海" + why + "，列表里也没有现金奖品，停下不替选实物");
                Log.reportTask("新手预开上海", Log.Bucket.PENDING);
                notifyOnce("newcomerNoCash", "体育乐游记新手开通停下了：上海" + why
                        + "，列表里也没有现金兜底。请去 mod 体育设置里选一件上海奖品");
                return false;
            }
        }
        SesameSportsRpcCall.Result choose = SesameSportsRpcCall.chooseAwardPlay(picked.awardId);
        if (choose == null || !choose.ok) {
            fail("新手预开上海", choose, "开上海失败，本轮停下，下一轮再试");
            return false;
        }
        refreshIndex(null);
        Log.magicBox("体育乐游记: 已开上海，终点奖品「" + picked.name + "」"
                + (StringUtil.isEmpty(why) ? "（按预选）" : "（" + why + "，现金兜底）"));
        Log.reportTask("新手预开上海", true);
        if (!StringUtil.isEmpty(why)) {
            notifyOnce("newcomerCash", "体育乐游记已自动开通上海：" + why
                    + "，先按现金兜底选了「" + picked.name + "」。其他城市的奖品去 mod 体育设置里选");
        }
        return true;
    }

    // ═══════════════════════════ 自动开城 ═══════════════════════════

    private void openCityItem() {
        Map<String, SportsStore.Choice> choices = SportsStore.readChoices(cfg.userId);
        List<SportsStore.Choice> targets = new ArrayList<>();
        for (SportsStore.Choice c : choices.values()) {
            if (recordByCity(c.cityId) == null && recordByCityName(c.cityName) == null) {
                targets.add(c);
            }
        }
        if (choices.isEmpty()) {
            Log.configItemSkipped("自动开启新城市", "sportsAutoOpenCity",
                    "一座城的奖品都还没选，没选的不开");
            notifyOnce("noChoice", "体育乐游记自动开启新城市开着，但一座城的奖品都还没选。"
                    + "去 mod 体育设置里选好，下一轮就自动开通");
            return;
        }
        if (targets.isEmpty()) {
            Log.configItemSkipped("自动开启新城市", "sportsAutoOpenCity", "选好奖品的城都已经开通了");
            return;
        }
        item("自动开启新城市", "sportsAutoOpenCity", () -> openCities(targets));
    }

    /**
     * 开城检查在前进前面：选好奖品没开通的城逐座开通，已开通的在外面就滤掉了。
     * 开城前必须重新拉列表核对（按 ID、对不上按名称），不拿缓存直接调；预选下架
     * 只回退这座城加通知重选，其他城照常。选奖即切换，开完切回开城前的当前城——
     * 这是开城动作的还原，跟轮末切回开局城市不是一回事，后者不做。新开的城本轮
     * 进名单，但不抢当前城。
     */
    private void openCities(List<SportsStore.Choice> targets) {
        String originalPlayingId = currentPlayingId;
        // 按服务端可选城市顺序开：开一座、列表自然变下一座是 12-15 实包走过的路，
        // 顺序对了多数城不用碰没实包的 cityKey
        SesameSportsRpcCall.Result first = SesameSportsRpcCall.queryAward();
        JSONArray order = first == null || first.body() == null ? null
                : first.body().optJSONArray("cityList");
        if (order != null) {
            List<String> ids = new ArrayList<>();
            for (int i = 0; i < order.length(); i++) {
                JSONObject c = order.optJSONObject(i);
                if (c != null) {
                    ids.add(c.optString("cityId"));
                }
            }
            targets.sort((a, b) -> {
                int x = ids.indexOf(a.cityId), y = ids.indexOf(b.cityId);
                return Integer.compare(x < 0 ? ids.size() : x, y < 0 ? ids.size() : y);
            });
        }
        int opened = 0;
        for (SportsStore.Choice target : targets) {
            SesameSportsRpcCall.Result q = SesameSportsRpcCall.queryAward();
            JSONObject body = q == null ? null : q.body();
            JSONArray cities = body == null ? null : body.optJSONArray("cityList");
            if (q == null || !q.ok) {
                fail("开新城市::" + target.cityId, q, "可选城市没拉到，这座城本轮先不开");
                continue;
            }
            if (cities == null || cityById(cities, target.cityId) == null) {
                // 不在可选列表：多半已经开通或服务端这期没这座城，不拿缓存硬调
                Log.magicBox("体育乐游记: " + target.cityName + " 不在服务端可选城市里，本轮不开");
                Log.reportTask("开新城市::" + target.cityId, Log.Bucket.SKIPPED);
                continue;
            }
            List<SportsStore.Award> awards = awardsFor(target.cityId, target.cityName, q);
            if (awards == null) {
                Log.reportTask("开新城市::" + target.cityId, false);
                continue;
            }
            SportsStore.Award picked = matchAward(awards, target);
            if (picked == null) {
                Log.magicBox("体育乐游记: " + target.cityName + " 选好的「" + target.name
                        + "」已经下架（或同名分不清），这座城回退不开，其他城照常");
                Log.reportTask("开新城市::" + target.cityId, Log.Bucket.PENDING);
                notifyOnce("delisted::" + target.cityId, "体育乐游记" + target.cityName
                        + "选好的「" + target.name + "」下架了，这座城先没开。去 mod 体育设置里重新选一件");
                continue;
            }
            SesameSportsRpcCall.Result choose = SesameSportsRpcCall.chooseAwardPlay(picked.awardId);
            if (choose == null || !choose.ok) {
                fail("开新城市::" + target.cityId, choose, target.cityName + " 开城失败，其他城照常");
                continue;
            }
            opened++;
            refreshIndex(null);
            Log.magicBox("体育乐游记: 已开启 " + target.cityName + "，终点奖品「" + picked.name + "」");
            Log.reportTask("开新城市::" + target.cityId, true);
            TimeUtil.sleep(SWITCH_INTERVAL_MS);
        }
        if (opened == 0) {
            return;
        }
        records = listRecords();
        if (!StringUtil.isEmpty(originalPlayingId) && !originalPlayingId.equals(currentPlayingId)
                && recordByPlaying(originalPlayingId) != null) {
            SesameSportsRpcCall.Result back = SesameSportsRpcCall.changeRecord(originalPlayingId);
            if (back == null || !back.ok) {
                fail("开城后还原当前城", back, "还原失败就以服务端当前城为准接着跑，不硬切");
            }
        }
        if (refreshIndex(null)) {
            records = listRecords();
            if ("PLAYING".equals(nodeState)) {
                canPlay = true;
            }
        }
    }

    /**
     * 拉某座城的奖品。queryAward 不带参数只给 currentCity 那座的奖品，是要的城就直接用
     * （新手上海、新开一座后列表自然变下一座，都走这条实包路）；不是才带 cityKey 跳着查。
     * cityKey 没实包，回包必须核对真是这座城，对不上按失败加诊断，不拿错城奖品开城。
     *
     * @return 奖品列表；拉不到/核对不过返回 null（原因已经记进日志）
     */
    private List<SportsStore.Award> awardsFor(String cityId, String cityName,
                                              SesameSportsRpcCall.Result firstQuery) {
        List<SportsStore.Award> direct = awardsOf(firstQuery, cityId);
        if (direct != null) {
            return direct;
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.queryAward(cityId);
        List<SportsStore.Award> jumped = r != null && r.ok ? awardsOf(r, cityId) : null;
        if (jumped == null) {
            Log.diagnosis("拉城市奖品", SesameSportsRpcCall.API_QUERY_AWARD,
                    r == null ? "无响应" : r.retCode,
                    cityName + " 的奖品没拉到：带 cityKey 的回包不是这座城或接口失败（cityKey 还没实包证实）",
                    raw(r), "这座城本轮不开，其他城照常", false);
            return null;
        }
        return jumped;
    }

    /** 回包奖品全是这座城的才认；空列表或混进别城都算核对不过。 */
    private static List<SportsStore.Award> awardsOf(SesameSportsRpcCall.Result r, String cityId) {
        JSONObject body = r == null ? null : r.body();
        JSONArray a = body == null ? null : body.optJSONArray("awardList");
        if (a == null || a.length() == 0) {
            return null;
        }
        List<SportsStore.Award> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            SportsStore.Award award = SportsStore.Award.fromServer(a.optJSONObject(i));
            if (award == null || StringUtil.isEmpty(award.awardId)) {
                continue;
            }
            if (!cityId.equals(award.cityId)) {
                return null;
            }
            out.add(award);
        }
        return out.isEmpty() ? null : out;
    }

    /** 先按 ID 对，对不上按名称；同名两件分不清就当核对不到，不替用户挑。 */
    private static SportsStore.Award matchAward(List<SportsStore.Award> awards,
                                                SportsStore.Choice choice) {
        for (SportsStore.Award a : awards) {
            if (a.awardId.equals(choice.awardId)) {
                return a;
            }
        }
        SportsStore.Award found = null;
        for (SportsStore.Award a : awards) {
            if (a.name.equals(choice.name)) {
                if (found != null) {
                    return null;
                }
                found = a;
            }
        }
        return found;
    }

    private SportsStore.Choice choiceFor(String cityId, String cityName) {
        Map<String, SportsStore.Choice> all = SportsStore.readChoices(cfg.userId);
        SportsStore.Choice c = all.get(cityId);
        if (c != null) {
            return c;
        }
        for (SportsStore.Choice x : all.values()) {
            if (!StringUtil.isEmpty(cityName) && cityName.equals(x.cityName)) {
                return x;
            }
        }
        return null;
    }

    // ═══════════════════════════ 日常：领体力、前进、补体力 ═══════════════════════════

    private void dailyFlow() {
        if (!canPlay) {
            if (records.isEmpty() || allDone()) {
                Log.magicBox("体育乐游记: 没有可前进的城市，本轮只做收尾");
            }
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        supplyPoints();
        if (records.isEmpty()) {
            Log.magicBox("体育乐游记: 没有城市记录，体力攒着");
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        if (allDone()) {
            boolean anyLimit = false;
            for (Record r : records) {
                anyLimit |= r.dailyLimit;
            }
            Log.magicBox(anyLimit ? "体育乐游记: 今日各城都到上限，体力攒着"
                    : "体育乐游记: 城市全走完、体力攒着（开新城时能用）");
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        int pointsBefore = points;
        String stop = forwardPhase();
        // 补体力循环（2026-12-19 用户定）：体力跑完再查一遍任务中心，领到接着跑，
        // 领不到去收尾。最多补两轮，体力没涨就停，防死循环。切城补任务也算在这两轮里。
        while ("points".equals(stop) && supplements < MAX_SUPPLEMENTS && budgetLeft() > 0
                && !allDone()) {
            supplements++;
            int before = points;
            Log.magicBox("体育乐游记: 体力跑完了，补查任务中心（第 " + supplements + " 次）");
            int after = supplyByTaskCenter();
            if (after >= 0) {
                points = after;
            }
            if (points <= before) {
                Log.magicBox("体育乐游记: 任务中心没再领到体力，去收尾");
                break;
            }
            stop = forwardPhase();
        }
        Log.reportTask("体育前进", totalForward > 0 ? Log.Bucket.SUCCESS
                : forwardFailed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
        if (totalForward > 0 && forwardFailed) {
            Log.reportTask("体育前进接口", false);
        }
        Log.magicBox("体育乐游记: 本轮前进 " + totalForward + " 次"
                + (cfg.maxForwardPerRun == 0 ? "（上限不限制）" : "（上限 " + cfg.maxForwardPerRun + " 次）")
                + " | 体力 " + (pointsBefore < 0 ? "?" : pointsBefore)
                + " → " + (points < 0 ? "?" : points)
                + " | 停在 " + orQ(currentCityName) + " | " + remainText());
        SportsStore.updateOpenedSnapshot(cfg.userId, playState, openedSnapshot());
        SportsStore.learnFromOpened(openedSnapshot());
    }

    private int budgetLeft() {
        int cap = cfg.maxForwardPerRun == 0 ? FORWARD_HARD_CAP : cfg.maxForwardPerRun;
        return cap - totalForward;
    }

    private boolean allDone() {
        for (Record r : records) {
            if (!r.finished && !r.dailyLimit && !r.closed) {
                return false;
            }
        }
        return !records.isEmpty();
    }

    /**
     * 前进一段，返回停法：points 体力不够 / budget 次数到顶 / done 没城可走 / fail 硬失败。
     *
     * <p>换城市内嵌、开关不留（2026-12-19 晚用户批，理由写在这里免得以后有人想加回来）：
     * 「体力富余时自动换城市」平时根本不触发——当前城走到体力不够就整轮停了，能触发换城
     * 的只有走完终点、当日上限、接口失败，普通城多数 340 万、每天体力大头是任务，
     * 走完一座是几个月的事；关掉它只是让剩下的体力等下一轮，没有别的收益；名字还让人
     * 以为平时在几座城之间轮转，其实平时尊重当前城、集中走一座。删的是开关不是行为：
     * 走完或到上限后接着走下一座照常发生，下一座按剩余进度最少挑。
     *
     * <p>接口硬失败不换城：接口挂了换城只会多刷一次失败，还把城市切乱，本轮停前进、
     * 收尾照常。切城接口失败同理，不试第三座。
     */
    private String forwardPhase() {
        Record rec = currentRecord();
        if (rec == null || rec.finished || rec.dailyLimit || rec.closed) {
            rec = pickNext();
        }
        while (rec != null) {
            if (budgetLeft() <= 0) {
                Log.magicBox(cfg.maxForwardPerRun == 0
                        ? "体育乐游记⚠️ 前进撞到内部防死循环硬上限（" + FORWARD_HARD_CAP + " 次），本轮停下"
                        : "体育乐游记: 已达单轮前进上限（" + cfg.maxForwardPerRun + " 次，跨城市总预算）");
                return "budget";
            }
            if (!rec.city.playingId.equals(currentPlayingId)) {
                SesameSportsRpcCall.Result change = SesameSportsRpcCall.changeRecord(rec.city.playingId);
                if (change == null || !change.ok) {
                    forwardFailed = true;
                    fail("切换城市", change, "切城失败本轮停前进，不试别的城，收尾照常");
                    return "fail";
                }
                String beforeActivity = taskActivityId;
                refreshIndex(null);
                Log.magicBox("体育乐游记: 已切换城市 → " + rec.label());
                supplementIfActivityChanged(beforeActivity);
                TimeUtil.sleep(SWITCH_INTERVAL_MS);
            }
            enteredCities.add(rec.city.cityId);
            String beforeActivity = taskActivityId;
            String stop = drain(rec);
            if ("points".equals(stop) || "budget".equals(stop) || "fail".equals(stop)) {
                return stop;
            }
            // 走完/上限/这座关了：服务端可能已经自动切了城，先看它切到哪，再按剩余最少核一遍
            if ("finished".equals(stop)) {
                refreshIndex(null);
                supplementIfActivityChanged(beforeActivity);
            }
            rec = pickNext();
        }
        return "done";
    }

    /**
     * 下一座按剩余进度最少挑（2026-12-19 用户批）：剩余读服务端 unlockPoints-usedPoints，
     * 城市长短跟奖品走，不按城市名猜；并列按服务端列表顺序。已走完、当日上限、
     * 本轮进过的都不回头，五座城最多切四次，天然有界。例外只有新手：新人城市
     * 走完默认走上海，不进普通挑城。
     */
    private Record pickNext() {
        if (newcomerRound) {
            Record newcomer = null;
            Record shanghai = null;
            for (Record r : records) {
                if (r.city.isNewcomer()) {
                    newcomer = r;
                }
                if ("上海".equals(r.city.cityName)) {
                    shanghai = r;
                }
            }
            if (newcomer != null && newcomer.finished && shanghai != null
                    && !shanghai.finished && !shanghai.dailyLimit && !shanghai.closed
                    && !enteredCities.contains(shanghai.city.cityId)) {
                return shanghai;
            }
        }
        Record best = null;
        for (Record r : records) {
            if (r.finished || r.dailyLimit || r.closed || enteredCities.contains(r.city.cityId)) {
                continue;
            }
            if (best == null || r.remaining() < best.remaining()) {
                best = r;
            }
        }
        return best;
    }

    /** 切城后任务活动 ID 变了才补任务中心（新人到上海必变，普通城之间大概率同一个）。 */
    private void supplementIfActivityChanged(String beforeActivity) {
        if (taskActivityId.equals(beforeActivity) || supplements >= MAX_SUPPLEMENTS
                || supplementedActivities.contains(taskActivityId)) {
            return;
        }
        supplements++;
        supplementedActivities.add(taskActivityId);
        Log.magicBox("体育乐游记: 切城后任务活动变了，补做一遍任务中心（第 " + supplements + " 次补体力）");
        int after = supplyByTaskCenter();
        if (after >= 0) {
            points = after;
        }
    }

    /**
     * 把一座城走到体力不够 / 走完 / 当日上限 / 硬失败。
     * 余额拿不到不盲前进：先校准一次，还拿不到就停这座报原因。够不够一步按上一步
     * 实际消耗判（每步最多 2000，临近站点和终点按剩余距离扣，剩 1500 时临近站点的
     * 1000 也是赚，不再一刀切 2000）；本城还没走过、余额又不到一整步时试一步，
     * 服务端真不够会明确拒，那是预期结果不是盲前进——余额是知道的。
     */
    private String drain(Record rec) {
        if (points < 0) {
            int p = refreshPointsAgain("前进前校准");
            if (p >= 0) {
                points = p;
            }
        }
        if (points < 0) {
            forwardFailed = true;
            Log.magicBox("体育乐游记⚠️ " + rec.label() + " 体力余额拿不到，校准过还是没有，停这座不盲前进");
            Log.reportTask("体育前进", false);
            return "fail";
        }
        int done = 0;
        long consumed = 0;
        String stop = "done";
        while (budgetLeft() > 0) {
            int estimate = rec.lastCost > 0 ? Math.min(unit, rec.lastCost) : unit;
            if (rec.remaining() > 0 && rec.remaining() < estimate) {
                estimate = (int) rec.remaining();
            }
            if (points <= 0 || (points < estimate && rec.lastCost > 0)) {
                stop = "points";
                break;
            }
            SesameSportsRpcCall.Result r = SesameSportsRpcCall.forward(rec.city.playingId);
            if (r == null) {
                forwardFailed = true;
                fail("体育前进", null, "前进无响应（授权 token 不可用），本轮停前进");
                stop = "fail";
                break;
            }
            if (!r.ok) {
                if (r.isDailyLimit()) {
                    // 只停这座，绝不标走完——旧代码标 finished 还会凑满「全走完」误触发开城
                    rec.dailyLimit = true;
                    Log.magicBox("体育乐游记: " + rec.label() + " 今日到上限了，只停这座（原始返回 "
                            + Log.truncateRaw(raw(r)) + "）");
                    stop = "limit";
                } else if (r.isPlayingClosed()) {
                    rec.closed = true;
                    Log.magicBox("体育乐游记: " + rec.label() + " 服务端说这座不能走了（原始返回 "
                            + Log.truncateRaw(raw(r)) + "）");
                    stop = "closed";
                } else if (r.isPointsNotEnough()) {
                    Log.magicBox("体育乐游记: " + rec.label() + " 体力不够一步，服务端拒了（"
                            + r.brief() + "）");
                    int p = refreshPointsAgain("体力不足后");
                    if (p >= 0) {
                        points = p;
                    }
                    stop = "points";
                } else {
                    forwardFailed = true;
                    fail("体育前进", r, "前进硬失败不换城，本轮停前进，收尾照常");
                    stop = "fail";
                }
                break;
            }
            done++;
            totalForward++;
            JSONObject body = r.body();
            JSONObject info = body == null ? null : body.optJSONObject("userPointsInfo");
            int cost = info == null ? unit : toInt(info.optString("forwardPoints"), unit);
            if (cost <= 0) {
                cost = unit;
            }
            rec.lastCost = cost;
            rec.usedPoints += cost;
            consumed += cost;
            int before = info == null ? -1 : toInt(info.optString("points"), -1);
            // 实包：forward 回的 points 是扣前余额，实际扣 forwardPoints
            points = before >= 0 ? before - cost : points - cost;
            if (body != null) {
                int gain = handleForwardBody(body, rec);
                if (gain > 0) {
                    points += gain;
                }
            }
            String node = body == null ? "" : body.optString("forwardNode");
            if ("UNLOCK_AWARD".equals(node)) {
                rec.finished = true;
                Log.magicBox("体育乐游记: " + rec.label() + " 已走完全程，终点奖励已发");
                stop = "finished";
                break;
            }
            if (done % CALIBRATE_EVERY == 0) {
                String calibrated = calibrate(rec);
                if (calibrated != null) {
                    stop = calibrated;
                    break;
                }
            }
            if (budgetLeft() > 0) {
                TimeUtil.sleep(randomDelay());
            }
        }
        if (budgetLeft() <= 0 && "done".equals(stop)) {
            stop = "budget";
            Log.magicBox(cfg.maxForwardPerRun == 0
                    ? "体育乐游记⚠️ 前进撞到内部防死循环硬上限（" + FORWARD_HARD_CAP + " 次），本轮停下"
                    : "体育乐游记: 已达单轮前进上限（" + cfg.maxForwardPerRun + " 次，跨城市总预算）");
        }
        if (done > 0) {
            Log.magicBox("体育乐游记: " + rec.label() + " 前进 " + done + " 次（实际消耗体力 "
                    + consumed + "，剩余体力 " + points + "）");
        }
        return stop;
    }

    /** 每 5 步校准：余额以服务端为准，顺带看这座是不是走完了、服务端有没有自动切城。 */
    private String calibrate(Record rec) {
        String beforeId = currentPlayingId;
        if (!refreshIndex(null)) {
            return null;
        }
        if (!currentPlayingId.equals(rec.city.playingId)) {
            if (!StringUtil.isEmpty(beforeId)) {
                rec.finished = true;
                Log.magicBox("体育乐游记: " + rec.label() + " 已走完，服务端自动切到了 "
                        + orQ(currentCityName));
                return "finished";
            }
            return null;
        }
        Record cur = currentRecord();
        if (cur != null && cur.city.unlockPoints > 0 && rec.usedPoints >= cur.city.unlockPoints) {
            rec.finished = true;
            return "finished";
        }
        return null;
    }

    // ═══════════════════════════ 前进回包：事件六类、许愿、站点、终点 ═══════════════════════════

    /**
     * 读完前进回包顺带的东西，返回要加回余额的体力（任务和答题）。
     * 站点现金在 siteInfo、终点在 awardInfo（12-15 实包 3 次 UNLOCK_SITE 只有 siteInfo，
     * 旧代码只读 awardInfo，站点现金从来没记上）。许愿体力只记收益和日志、余额等
     * 每 5 步校准——当场先加再校准可能短暂多算，代价是体力刚好不够时可能提前停一步，
     * 补体力循环会再查，接受。集卡两条路（eventInfo 和顶层 cardStrategyAwardInfo）
     * 在同一次回包里按卡名加进度去重，不双计；跨步同卡再掉是真掉，照记。
     */
    private int handleForwardBody(JSONObject body, Record rec) {
        int gain = 0;
        JSONObject site = body.optJSONObject("siteInfo");
        if (site != null && site.optBoolean("awardGrantFlag", false)) {
            JSONObject ai = site.optJSONObject("awardInfo");
            String benefit = ai == null ? "" : ai.optString("benefitName");
            int fen = fenOf(benefit);
            if (fen > 0) {
                Log.addReward("现金分", fen);
            }
            Log.magicBox("体育乐游记: " + rec.label() + " 解锁站点 " + site.optString("siteName")
                    + (StringUtil.isEmpty(benefit) ? "" : "（" + benefit + "，已直发奖励余额）"));
        }
        JSONObject award = body.optJSONObject("awardInfo");
        if (award != null && award.optBoolean("awardGrantFlag", false)) {
            JSONObject ai = award.optJSONObject("awardInfo");
            String benefit = ai == null ? "" : ai.optString("benefitName");
            int fen = fenOf(benefit);
            if (fen > 0) {
                Log.addReward("现金分", fen);
            }
            Log.magicBox("体育乐游记: " + rec.label() + " 终点奖励「" + award.optString("name") + "」"
                    + (StringUtil.isEmpty(benefit) ? "" : "（" + benefit + "）")
                    + "，还剩 " + award.optString("participatePlayingNum") + " 座在走");
        }
        int wish = toInt(body.optString("wishReward"), 0);
        if (wish > 0) {
            Log.addReward("体力", wish);
            Log.magicBox("体育乐游记: 许愿奖励 +" + wish + " 体力（余额等下次校准对上）");
        }
        Set<String> cardsThisStep = new HashSet<>();
        gain += handleEvent(body.optJSONObject("eventInfo"), rec, cardsThisStep);
        JSONObject card = body.optJSONObject("cardStrategyAwardInfo");
        if (card != null) {
            logCard(card, rec, cardsThisStep, "cardStrategy");
        }
        JSONObject adjunct = body.optJSONObject("adjunctPopupInfo");
        if (adjunct != null) {
            Log.magicBox("体育乐游记: 贴纸「" + nameOf(adjunct) + "」");
        }
        return gain;
    }

    private int handleEvent(JSONObject event, Record rec, Set<String> cardsThisStep) {
        if (event == null) {
            return 0;
        }
        String type = event.optString("type");
        JSONObject info = event.optJSONObject("eventAwardInfo");
        String key = event.optString("eventRecordKey");
        switch (type) {
            case "TASK":
                return info == null ? 0 : eventTask(info);
            case "ANSWER":
                return info == null ? 0 : eventAnswer(event, info);
            case "CARD_COLLECT":
                if (info != null) {
                    logCard(info, rec, cardsThisStep, key);
                }
                return 0;
            case "ADJUNCT":
                Log.magicBox("体育乐游记: 贴纸「" + (info == null ? keysOf(event) : nameOf(info)) + "」");
                Log.reportTask("前进贴纸::" + key, true);
                return 0;
            case "DUOBAO": {
                String code = info == null ? "" : info.optString("redemptionCode");
                String draw = info == null ? "" : info.optString("drawTime");
                Log.magicBox("体育乐游记: 夺宝兑奖码 " + (StringUtil.isEmpty(code) ? "（回包里没读到，键名 "
                        + keysOf(info) + "）" : code)
                        + (StringUtil.isEmpty(draw) ? "" : "，开奖时间 " + draw));
                Log.reportTask("前进夺宝::" + key, !StringUtil.isEmpty(code));
                return 0;
            }
            case "IMAGE_TEXT":
                // 风景明信片纯展示，用户定了忽略，不记任务不刷日志
                return 0;
            default:
                Log.magicBox("体育乐游记: 前进事件类型=" + (StringUtil.isEmpty(type) ? "（空）" : type)
                        + "，键名 " + keysOf(event) + "，暂不处理");
                Log.reportTask("前进事件::" + type + "::" + key, Log.Bucket.SKIPPED);
                return 0;
        }
    }

    private void logCard(JSONObject card, Record rec, Set<String> seen, String key) {
        String name = nameOf(card);
        int got = firstInt(card, "collectedCardNum", "collectedNum", "cardNum");
        int total = firstInt(card, "totalCardNum", "totalNum", "total");
        String dedupe = name + "|" + got + "|" + total;
        if (!seen.add(dedupe)) {
            return;
        }
        String cardCity = card.optString("cityId");
        boolean otherCity = !StringUtil.isEmpty(cardCity) && !cardCity.equals(rec.city.cityId);
        String text = "集卡「" + name + "」" + (total > 0 ? " " + got + "/" + total : "")
                + (card.optBoolean("newCard", false) ? "，新卡" : "")
                + (otherCity ? "（别城的卡）" : "");
        Log.magicBox("体育乐游记✅ " + text);
        Log.reportTask("前进集卡::" + key + "::" + dedupe, true);
        if (total > 0 && got >= total) {
            cardsComplete = true;
            cardsCompleteText = text;
        }
    }

    private int eventTask(JSONObject info) {
        String taskId = info.optString("taskId");
        String title = info.optString("taskMainHead");
        int reward = 0;
        JSONObject td = info.optJSONObject("taskData");
        if (td != null) {
            try {
                JSONObject f = new JSONObject(td.optString("awardExtendFields"));
                reward = new JSONObject(f.optString("benefitHSFParams", "{}")).optInt("pointNum", 0);
            } catch (Throwable ignore) {
                // 奖励数读不到不挡做任务，到账以校准为准
            }
        }
        SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(taskId);
        if (pre != null && pre.ok) {
            Log.magicBox("体育乐游记✅ 前进事件任务「" + title + "」已完成，体力+" + reward
                    + "（以校准对账为准）");
            Log.reportTask("前进事件任务::" + taskId, true);
            if (reward > 0) {
                Log.addReward("体力", reward);
            }
            return reward;
        }
        fail("前进事件任务::" + taskId, pre, "事件任务没做成，前进照常");
        return 0;
    }

    private int eventAnswer(JSONObject event, JSONObject info) {
        String question = info.optString("question");
        List<String> options = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (String[] pair : new String[][]{{"answerOne", "answerOneKey"}, {"answerTwo", "answerTwoKey"}}) {
            if (!StringUtil.isEmpty(info.optString(pair[0]))) {
                options.add(info.optString(pair[0]));
                keys.add(info.optString(pair[1]));
            }
        }
        if (options.isEmpty()) {
            return 0;
        }
        String picked = AnswerAI.getAnswer(question, options, "体育乐游记前进答题");
        int idx = options.indexOf(picked);
        if (idx < 0) {
            idx = 0;
            picked = options.get(0);
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.eventAnswer(keys.get(idx),
                event.optString("eventRecordKey"));
        if (r == null || !r.ok) {
            // 接口失败和答错是两回事：失败进诊断，答错只记结果
            fail("前进答题::" + event.optString("eventRecordKey"), r, "答题提交失败，前进照常");
            return 0;
        }
        JSONObject rb = r.body();
        boolean correct = rb != null && rb.optBoolean("answerSuccess", false);
        int gain = rb == null ? 0 : toInt(rb.optString("awardPoints"), 0);
        AnswerAI.reportResult(question, options, picked, rb == null ? null : correct, "体育乐游记前进答题");
        Log.magicBox("体育乐游记: 前进答题「" + question + "」选「" + picked + "」"
                + (correct ? "答对，体力+" + gain : "未答对"));
        Log.reportTask("前进答题::" + event.optString("eventRecordKey"), correct);
        if (correct && gain > 0) {
            Log.addReward("体力", gain);
        }
        return correct ? gain : 0;
    }

    // ═══════════════════════════ 领体力（内嵌，无开关） ═══════════════════════════

    /**
     * 跑前补给：签到加首页弹窗、刷新结算、任务中心能做的都做、做完马上领。
     * 旧的四个开关（跑前领体力/自动领奖励/自动做任务/任务上限 20）2026-12-19 已批删内嵌，
     * 这些都是必经流程，关掉任何一个都只是让体力白放着。
     */
    private void supplyPoints() {
        signAndPopupTask();
        int p = refreshPointsAgain("签到后");
        if (p >= 0) {
            points = p;
        }
        int after = supplyByTaskCenter();
        if (after >= 0) {
            points = after;
        }
    }

    /** 每日签到加首页弹窗 6000（先报首页场景，12-16 实测不报场景 preDone 不到账）。 */
    private void signAndPopupTask() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.sign();
        if (r == null || !r.ok) {
            fail("体育签到", r, "签到失败不挡任务中心");
            return;
        }
        Log.reportTask("体育签到", true);
        JSONObject body = r.body();
        Log.magicBox("体育乐游记: 每日签到 " + (body == null ? "" : body.optString("signStatus"))
                + " 今日签到体力=" + (body == null ? "?" : body.optString("todayTotalPoints")));
        JSONObject task = body == null ? null : body.optJSONObject("taskDTO");
        if (task != null && "0".equals(task.optString("status"))) {
            String taskId = task.optString("taskId");
            SesameSportsRpcCall.miniAppIndexVisit();
            SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(taskId, "");
            Log.magicBox(pre != null && pre.ok
                    ? "体育乐游记✅ 首页弹窗任务「" + task.optString("taskMainHead") + "」已完成，到账以刷新对账为准"
                    : "体育乐游记⚠️ 首页弹窗任务没做成：" + (pre == null ? "无响应" : pre.brief()));
            Log.reportTask("首页弹窗任务::" + taskId, pre != null && pre.ok);
        }
    }

    /** 任务中心：能做的都做完、做完马上领、没可做的退出。返回结算后体力，取不到 -1。 */
    private int supplyByTaskCenter() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.taskModuleInfo(taskActivityId);
        if (r == null || !r.ok) {
            fail("体育任务中心", r, "任务中心读不到，本轮靠现有体力");
            return -1;
        }
        List<SesameSportsRpcCall.TaskItem> tasks = SesameSportsRpcCall.parseTasks(r);
        if (tasks.isEmpty()) {
            Log.reportTask("体育任务中心（暂无任务）", Log.Bucket.SKIPPED);
            return -1;
        }
        int completed = completeBrowsableTasks(tasks);
        if (completed > 0) {
            SesameSportsRpcCall.Result refreshed = SesameSportsRpcCall.taskModuleInfo(taskActivityId);
            if (refreshed != null && refreshed.ok) {
                tasks = SesameSportsRpcCall.parseTasks(refreshed);
            }
        }
        int gotPoints = 0;
        int claimable = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (task.claimed() || !task.done()) {
                continue;
            }
            claimable++;
            SesameSportsRpcCall.Result claim = SesameSportsRpcCall.claimTaskReward(task.taskId);
            if (claim != null && claim.ok) {
                int p = SesameSportsRpcCall.claimedPoints(claim);
                int k = SesameSportsRpcCall.claimedKabi(claim);
                if (p > 0) {
                    gotPoints += p;
                    Log.addReward("体力", p);
                }
                if (k > 0) {
                    Log.addReward("卡币", k);
                }
                Log.magicBox("体育乐游记: 已领任务奖励 " + (p >= 0 ? p + " 体力" : "?")
                        + (k > 0 ? " + " + k + " 卡币" : "") + "（" + task.title + "）");
                Log.reportTask("体育任务::" + task.taskId, true);
                TimeUtil.sleep(1500L);
            } else if (SesameSportsRpcCall.isAlreadyClaimed(claim)) {
                // 服务端说已领过就是这条成了，记跳过同样会洗掉刚做完的成功
                Log.reportTask("体育任务::" + task.taskId, true);
            } else {
                fail("体育任务::" + task.taskId, claim, "领奖失败，别的任务照常");
            }
        }
        if (completed == 0 && claimable == 0) {
            return -1;
        }
        // 回首页类只 preDone 即到账、不进可领列表，不二次结算会误判体力不足
        int settled = refreshPointsAgain("任务中心后");
        if (settled >= 0) {
            return settled;
        }
        return points >= 0 && gotPoints > 0 ? points + gotPoints : -1;
    }

    /**
     * 自动完成浏览/点击/回首页类任务。任务中心同名的回首页任务也先报首页场景再 preDone：
     * 弹窗那份 12-16 实测必须先报，任务中心这份是嫌疑修法、无实包，但修法一样、无副作用。
     */
    private int completeBrowsableTasks(List<SesameSportsRpcCall.TaskItem> tasks) {
        int attempted = 0;
        int completed = 0;
        int skipped = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (!task.autoCompletable()) {
                // 只报真做不了的。已完成/已领取的不报跳过——补体力第二遍扫到它们时，
                // 同键覆盖会把第一遍的成功洗成跳过，计数就假了（第三批自审抓到）
                if (task.online && !task.done() && !task.claimed()) {
                    skipped++;
                    Log.reportTask("体育任务::" + task.taskId, Log.Bucket.SKIPPED);
                }
                continue;
            }
            if (attempted >= MAX_TASK_ATTEMPTS) {
                Log.reportTask("体育任务::" + task.taskId, Log.Bucket.PENDING);
                continue;
            }
            attempted++;
            if (task.preDoneOnly()) {
                SesameSportsRpcCall.miniAppIndexVisit();
            }
            SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
            if (task.preDoneOnly()) {
                boolean ok = pre != null && pre.ok;
                if (ok) {
                    completed++;
                }
                Log.magicBox("体育乐游记" + (ok ? "✅" : "⚠️") + " 任务「" + task.title + "」"
                        + (ok ? "已完成" : "没做成：" + (pre == null ? "无响应" : pre.brief())));
                Log.reportTask("体育任务::" + task.taskId, ok);
                TimeUtil.sleep(700L);
                continue;
            }
            TimeUtil.sleep(task.browseWaitMs());
            SesameSportsRpcCall.Result done = SesameSportsRpcCall.doneTask(task.taskId);
            boolean ok = done != null && done.ok;
            if (ok) {
                completed++;
                Log.magicBox("体育乐游记✅ 任务「" + task.title + "」已完成");
                Log.reportTask("体育任务::" + task.taskId, true);
            } else {
                fail("体育任务::" + task.taskId, done, "这个任务没做成，别的照常");
            }
            TimeUtil.sleep(700L);
        }
        if (skipped > 0) {
            Log.magicBox("体育乐游记: 跳过 " + skipped + " 个要真实跳转/下单/连续多日的任务");
        }
        return completed;
    }

    private int refreshPointsAgain(String why) {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.refreshPoints();
        if (r != null && r.ok) {
            int p = pointsOf(r.body());
            if (p >= 0) {
                Log.magicBox("体育乐游记: " + why + "结算 体力=" + p);
                return p;
            }
        }
        return -1;
    }

    // ═══════════════════════════ 收尾 ═══════════════════════════

    /** 刮刮乐内嵌提醒：任务完成只是资格，周四开奖且 canScratch 才推通知，一天一次。自动刮选哪项领待拍板，不猜。 */
    private void scratchStatus() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.scratchIndex();
        JSONObject body = r == null ? null : r.body();
        if (r == null || !r.ok || body == null) {
            fail("刮刮乐状态", r, "刮刮乐状态读不到，收尾照常");
            return;
        }
        JSONArray tasks = body.optJSONArray("taskList");
        int finished = 0;
        int total = tasks == null ? 0 : tasks.length();
        boolean canScratch = body.optBoolean("canReceiveReward", false);
        for (int i = 0; i < total; i++) {
            JSONObject t = tasks.optJSONObject(i);
            if (t == null) {
                continue;
            }
            // SCRATCHED 是 12-17 实包里刮过的状态，也算达标，不然刮完资格数反而变少
            if ("FINISHED".equals(t.optString("status")) || "SCRATCHED".equals(t.optString("status"))
                    || t.optBoolean("canScratch", false)) {
                finished++;
            }
            canScratch |= t.optBoolean("canScratch", false);
        }
        long left = SportsStore.toLong(body.optString("scratchLeftTime"), -1);
        Log.magicBox("体育乐游记: 刮刮乐资格 " + finished + "/" + total
                + (canScratch ? "，现在可刮（达标的奖只能选一个领，请手动刮）"
                        : "，离周四开奖还有 " + (left < 0 ? "?" : (left / 3600) + " 小时 " + ((left % 3600) / 60) + " 分")));
        Log.reportTask("刮刮乐", canScratch ? Log.Bucket.PENDING : Log.Bucket.SKIPPED);
        if (canScratch) {
            notifyOnce("scratch", "体育乐游记刮刮乐可以刮了：资格 " + finished + "/" + total
                    + "，达标的奖只能选一个领，去支付宝手动刮");
        }
    }

    private void cardReminder() {
        if (!cardsComplete) {
            return;
        }
        Log.reportTask("集卡集齐", Log.Bucket.PENDING);
        notifyOnce("cards", "体育乐游记集卡集齐了（" + cardsCompleteText
                + "），抽奖选池还没定，去支付宝手动抽");
    }

    private void assistItem() {
        SportsStore.AssistTarget target = SportsStore.enabledAssistTarget(cfg.userId);
        if (target == null) {
            Log.configItemSkipped("自动帮遛好友", "sportsAutoAssist", "还没存帮遛对象");
            return;
        }
        SportsStore.AssistRuntime runtime = SportsStore.assistRuntime(cfg.userId, target.id);
        if (today().equals(runtime.lastAssistedDate)) {
            Log.configItemSkipped("自动帮遛好友", "sportsAutoAssist", "今天已经帮过这位了");
            return;
        }
        // 撞过绑定错误就别每轮再撞：服务端给了天数就等到到期，没给至少今天停手
        if (!StringUtil.isEmpty(runtime.bindingSeenDate)) {
            long elapsed = daysBetween(runtime.bindingSeenDate, today());
            if ((runtime.bindingDays >= 0 && elapsed < runtime.bindingDays)
                    || (runtime.bindingDays < 0 && elapsed == 0)) {
                Log.configItemSkipped("自动帮遛好友", "sportsAutoAssist",
                        "正在帮「" + (StringUtil.isEmpty(runtime.bindingName) ? "好友" : runtime.bindingName)
                                + "」，关系没到期切换对象服务端不认"
                                + (runtime.bindingDays >= 0
                                        ? "，还剩约 " + (runtime.bindingDays - elapsed) + " 天" : "，今天先停手"));
                return;
            }
        }
        item("自动帮遛好友", "sportsAutoAssist", () -> assist(target));
    }

    /**
     * 只帮单选启用的那一位。关系没到期前只能绑一个被帮者（2026-12-19 更正：12 是被帮侧
     * 摇人次数，不是每天可帮 12 人，assistOtherNumLimit 前端从没用过），旧代码多码逐个
     * 预览确认是错的，第二个码每轮被拒记失败。撞绑定错误就记下正在帮谁、还剩几天，
     * 整轮停手不试别的码；服务端原始错误没撞过、用户定了不用实测撞，解析不出名字天数
     * 就把文案原样记日志，不猜。邀请码不进日志、计数键用对象 id。
     */
    private void assist(SportsStore.AssistTarget target) {
        SesameSportsRpcCall.Result info = SesameSportsRpcCall.friendListInfo();
        JSONObject body = info == null ? null : info.body();
        String own = body == null ? "" : body.optString("shareCode");
        if (!StringUtil.isEmpty(own)) {
            SportsStore.setOwnInviteCode(cfg.userId, own);
        }
        if (target.code.equals(own)) {
            Log.magicBox("体育乐游记: 单选启用的帮遛对象是本人邀请码，跳过");
            Log.reportTask("帮遛::" + target.id, Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result pop = SesameSportsRpcCall.assistPopInfo(target.code);
        JSONObject pb = pop == null ? null : pop.body();
        if (pop == null || !pop.ok || pb == null) {
            fail("帮遛::" + target.id, pop, "帮遛预览失败，本轮停手");
            return;
        }
        String nickname = firstText(pb, "nickname", "nickName", "name", "userName");
        if (!StringUtil.isEmpty(nickname) && !nickname.equals(target.nickname)) {
            SportsStore.addAssistTarget(cfg.userId, target.code, nickname);
        }
        String who = StringUtil.isEmpty(nickname) ? "好友" : nickname;
        int pts = toInt(pb.optString("points"), 0);
        if (pts <= 0) {
            Log.magicBox("体育乐游记: 帮遛预览「" + who + "」这次没有体力，跳过");
            Log.reportTask("帮遛::" + target.id, Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.assistFriend(target.code);
        SportsStore.AssistRuntime old = SportsStore.assistRuntime(cfg.userId, target.id);
        if (r != null && r.ok) {
            SportsStore.saveAssistRuntime(cfg.userId, target.id, new SportsStore.AssistRuntime(
                    StringUtil.isEmpty(old.firstAssistedDate) ? today() : old.firstAssistedDate,
                    today(), who, -1, ""));
            Log.magicBox("体育乐游记: 已帮遛「" + who + "」，好友体力+" + pts + "（确认回包无数字，以预览为准）");
            Log.reportTask("帮遛::" + target.id, true);
            return;
        }
        JSONObject failed = findObject(r == null ? null : r.data, "helpFailedInfo");
        String name = failed == null ? "" : firstText(failed, "name", "nickname", "nickName");
        int days = failed == null ? -1 : firstInt(failed, "day", "days", "leftDay");
        if (failed != null) {
            SportsStore.saveAssistRuntime(cfg.userId, target.id, new SportsStore.AssistRuntime(
                    old.firstAssistedDate, old.lastAssistedDate,
                    StringUtil.isEmpty(name) ? who : name, days, today()));
            Log.magicBox("体育乐游记: 帮遛被服务端拒了——你正在帮「"
                    + (StringUtil.isEmpty(name) ? who : name) + "」遛狗"
                    + (days >= 0 ? "，帮遛关系还剩 " + days + " 天" : "")
                    + "。没到期切换对象服务端不认，本轮停手");
            Log.reportTask("帮遛::" + target.id, Log.Bucket.SKIPPED);
            return;
        }
        // 原始返回不进日志：帮遛回包可能回显邀请码，脱敏名单里没有 shareCode 这个键
        Log.magicBox("体育乐游记⚠️ 帮遛失败：" + (r == null ? "无响应" : r.brief())
                    + "，本轮停手不试别的码");
        Log.reportTask("帮遛::" + target.id, false);
    }

    /**
     * 自动提现：严格按用户设置的金额，余额大于等于设置值才提，一天只提一次。
     *
     * <p>2026-12-19 晚用户定，旧的「本轮走完城市、没到门槛也可以提」例外已删——
     * 走完一座不是动真钱的理由，设置值就是唯一门槛。设置 0 是不限制：有余额就全额提，
     * 余额是 0 时没什么可提、记跳过不调提现接口。一天一次有两道：成功当场按账号落盘
     * {@link #FLAG_WITHDRAWN}，服务端 41809（多半用户手动提过）落
     * {@link #FLAG_WITHDRAW_DAILY_LIMIT}，两个标记都在查余额之前挡，所以当天后面几轮
     * 连余额接口都不查。网络抖、余额读不到这类临时失败不落当日标记，下一轮还能再试——
     * 把一次超时算成「今天提过了」，等于白等一天。
     */
    private void withdrawIfNeeded() {
        SesameSportsRpcCall.Result bal = SesameSportsRpcCall.userBalance();
        JSONObject body = bal == null ? null : bal.body();
        int fen = body == null ? -1 : toInt(body.optString("result"), -1);
        if (fen < 0) {
            fail("提现奖励余额", bal, "余额读不到，本轮不提现");
            return;
        }
        if (fen == 0) {
            Log.magicBox("体育乐游记: 奖励余额是 0，没什么可提");
            Log.reportTask("提现奖励余额（余额为零）", Log.Bucket.SKIPPED);
            return;
        }
        if (cfg.withdrawMinFen > 0 && fen < cfg.withdrawMinFen) {
            Log.magicBox("体育乐游记: 奖励余额 " + yuanText(fen) + "，没到设置的 "
                    + yuanText(cfg.withdrawMinFen) + "，攒着");
            Log.reportTask("提现奖励余额（没到设置金额）", Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.withdrawBalance(fen);
        JSONObject rb = r == null ? null : r.body();
        if (r != null && r.ok && rb != null && rb.optBoolean("result", false)) {
            Status.flagToday(FLAG_WITHDRAWN, cfg.userId);
            Log.magicBox("体育乐游记: 已提现奖励余额 " + yuanText(fen)
                    + " 到支付宝余额（今天这一笔用掉了，一天只能提现一次）");
            // 提现不是新收益（解锁时已按现金分计过），只记任务不记收益
            Log.reportTask("提现奖励余额", true);
        } else if (r != null && (r.retText.contains("每天只能够提现")
                || r.failReason.contains("每天只能够提现") || r.retText.contains("41809")
                || r.retCode.contains("41809") || r.failReason.contains("41809"))) {
            Status.flagToday(FLAG_WITHDRAW_DAILY_LIMIT, cfg.userId);
            Log.magicBox("体育乐游记: 服务端按每日一笔拒了（41809，今天那一笔多半手动提过），"
                    + "余额 " + yuanText(fen) + " 留到明天，今天不再试");
            Log.reportTask("提现奖励余额", Log.Bucket.PENDING);
        } else {
            fail("提现奖励余额", r, "提现没成功，本轮不重试；没落当日标记，下一轮还能再试");
        }
    }

    // ═══════════════════════════ 首页、记录、工具 ═══════════════════════════

    /**
     * 拉首页并更新当前城、节点状态、体力、任务活动 ID。
     * 活动 ID 从 playingIndexResult 动态读（新人 13326、普通 13278 只是样本，写死值只作兜底）。
     *
     * @param failKey 非空时失败记这个内部任务加诊断；校准类调用传 null，失败不单独记
     */
    private boolean refreshIndex(String failKey) {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.index();
        if (r == null || !r.ok || r.body() == null) {
            if (failKey != null) {
                fail(failKey, r, "首页读不到，本轮停在这里");
                authNotifyIfToken(r);
            }
            return false;
        }
        JSONObject body = r.body();
        nodeState = body.optString("nodeState");
        JSONObject playing = body.optJSONObject("playingIndexResult");
        if (playing != null) {
            currentPlayingId = playing.optString("playingId");
            signFlag = playing.optString("signFlag");
            JSONObject city = playing.optJSONObject("playingCity");
            if (city != null) {
                currentCityId = city.optString("cityId");
                currentCityName = city.optString("cityName");
            }
            String id = playing.optString("taskActivityId");
            if (!StringUtil.isEmpty(id)) {
                taskActivityId = id;
            }
            Record cur = recordByPlaying(currentPlayingId);
            long used = SportsStore.toLong(playing.optString("usedPoints"), -1);
            if (cur != null && used >= 0) {
                cur.usedPoints = used;
            }
        }
        int p = pointsOf(body);
        if (p >= 0) {
            points = p;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        int u = info == null ? 0 : toInt(info.optString("singleConsumePoints"), 0);
        if (u > 0) {
            unit = u;
        }
        return true;
    }


    /**
     * 已开城市，按 cityId 去重——主号北京出现两次、内容一模一样，6 条其实是 5 座城，
     * 不去重会把重复条目当两座城轮转。重复时优先留 selectFlag 的那条。
     * 列表拿不到时用首页当前城兜底，至少还能跑当前城；开城那边靠服务端可选列表核对，
     * 不会因为本地名单不全就重复开城。
     */
    private List<Record> listRecords() {
        List<Record> list = new ArrayList<>();
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.listRecords();
        JSONArray a = r == null || !r.ok || r.body() == null ? null : r.body().optJSONArray("result");
        if (a == null) {
            if (r != null && !r.ok) {
                fail("城市记录", r, "城市列表读不到，先跑首页当前城");
            }
        } else {
            for (int i = 0; i < a.length(); i++) {
                SportsStore.OpenedCity city = SportsStore.OpenedCity.fromServer(a.optJSONObject(i));
                if (city == null || StringUtil.isEmpty(city.playingId) || StringUtil.isEmpty(city.cityId)) {
                    continue;
                }
                int dup = -1;
                for (int j = 0; j < list.size(); j++) {
                    if (list.get(j).city.cityId.equals(city.cityId)) {
                        dup = j;
                        break;
                    }
                }
                if (dup < 0) {
                    list.add(new Record(city));
                } else if (city.selectFlag && !list.get(dup).city.selectFlag) {
                    list.set(dup, new Record(city));
                }
            }
        }
        if (list.isEmpty() && !StringUtil.isEmpty(currentPlayingId)) {
            list.add(new Record(new SportsStore.OpenedCity(currentCityId, currentCityName,
                    currentPlayingId, "", "", "", "", "", "", "", 0, 0, -1, true)));
        }
        // 本轮已知的停法（走完/上限）别被刷新名单洗掉
        for (Record fresh : list) {
            Record old = recordByCityIn(records, fresh.city.cityId);
            if (old != null) {
                fresh.dailyLimit = old.dailyLimit;
                fresh.closed = old.closed;
                fresh.lastCost = old.lastCost;
                fresh.finished |= old.finished;
            }
        }
        if (a != null) {
            // 列表真拉到了才更新快照，兜底名单不能把上次的好快照洗掉
            SportsStore.updateOpenedSnapshot(cfg.userId, playState, snapshotOf(list));
            SportsStore.learnFromOpened(snapshotOf(list));
        }
        return list;
    }

    private List<SportsStore.OpenedCity> openedSnapshot() {
        return snapshotOf(records);
    }

    private static List<SportsStore.OpenedCity> snapshotOf(List<Record> list) {
        List<SportsStore.OpenedCity> out = new ArrayList<>();
        for (Record r : list) {
            SportsStore.OpenedCity c = r.city;
            out.add(new SportsStore.OpenedCity(c.cityId, c.cityName, c.playingId, c.playingType,
                    c.status, c.awardId, c.awardName, c.awardType, c.awardImage, c.currentSiteName,
                    r.usedPoints, c.unlockPoints,
                    c.unlockPoints > 0 ? (double) r.usedPoints / c.unlockPoints : c.progress,
                    c.selectFlag));
        }
        return out;
    }

    private Record currentRecord() {
        Record r = recordByPlaying(currentPlayingId);
        if (r != null) {
            return r;
        }
        for (Record x : records) {
            if (x.city.selectFlag) {
                return x;
            }
        }
        return records.isEmpty() ? null : records.get(0);
    }

    private List<Record> normalRecords() {
        List<Record> out = new ArrayList<>();
        for (Record r : records) {
            if (!r.city.isNewcomer()) {
                out.add(r);
            }
        }
        return out;
    }

    private Record recordByPlaying(String playingId) {
        for (Record r : records) {
            if (r.city.playingId.equals(playingId)) {
                return r;
            }
        }
        return null;
    }

    private Record recordByCity(String cityId) {
        return recordByCityIn(records, cityId);
    }

    private static Record recordByCityIn(List<Record> list, String cityId) {
        for (Record r : list) {
            if (r.city.cityId.equals(cityId)) {
                return r;
            }
        }
        return null;
    }

    private Record recordByCityName(String cityName) {
        for (Record r : records) {
            if (!StringUtil.isEmpty(cityName) && cityName.equals(r.city.cityName)) {
                return r;
            }
        }
        return null;
    }

    private String remainText() {
        StringBuilder sb = new StringBuilder();
        for (Record r : records) {
            if (sb.length() > 0) {
                sb.append("，");
            }
            sb.append(r.label());
            if (r.finished) {
                sb.append("（已走完）");
            } else if (r.dailyLimit) {
                sb.append("（今日到上限）");
            } else if (r.city.unlockPoints > 0) {
                sb.append("（").append(String.format(Locale.CHINA, "%.0f%%",
                        100.0d * r.usedPoints / r.city.unlockPoints)).append("）");
            }
        }
        return sb.length() == 0 ? "没有城市" : sb.toString();
    }

    /** 非预期失败统一走这里：内部任务记失败，原始返回交框架脱敏截断进异常日志。 */
    private void fail(String key, SesameSportsRpcCall.Result r, String decision) {
        Log.reportTask(key, false);
        Log.diagnosis(key, r == null ? "体育接口" : r.api, r == null ? "无响应" : r.retCode,
                r == null ? "无响应（授权 token 不可用）" : r.brief(), raw(r), decision, false);
    }

    private static String raw(SesameSportsRpcCall.Result r) {
        return r == null ? "" : String.valueOf(r.data);
    }

    /** 授权单次失败就推通知（2026-12-19 用户定，不等连续多轮），同日同账号只推一次。 */
    private void authNotifyIfToken(SesameSportsRpcCall.Result r) {
        if (r == null || r.isAuthExpired() || r.retText.contains("1009")) {
            notifyOnce("auth", "体育乐游记授权失败了（token 拿不到或被风控），本轮没跑成。"
                    + "在支付宝打开一次体育乐游记通常就能恢复");
        }
    }

    /**
     * 通知按账号加日期去重：Status 本身按账号，当日标记天然就是账号加日期。
     * 通知点不开 mod 设置页（notifyReward 只能跳支付宝小程序），所以文案都写清去哪选。
     */
    private void notifyOnce(String reason, String text) {
        String flag = "sports::notify::" + reason;
        if (Status.hasFlagToday(flag)) {
            return;
        }
        Status.flagToday(flag, cfg.userId);
        NotificationUtil.notifyReward(text, SportsAuth.APP_ID);
    }

    private static JSONObject cityByName(JSONArray cities, String name) {
        for (int i = 0; cities != null && i < cities.length(); i++) {
            JSONObject c = cities.optJSONObject(i);
            if (c != null && name.equals(c.optString("cityName"))) {
                return c;
            }
        }
        return null;
    }

    private static JSONObject cityById(JSONArray cities, String cityId) {
        for (int i = 0; cities != null && i < cities.length(); i++) {
            JSONObject c = cities.optJSONObject(i);
            if (c != null && cityId.equals(c.optString("cityId"))) {
                return c;
            }
        }
        return null;
    }

    private static String playStateOf(SesameSportsRpcCall.Result r) {
        if (r == null || !r.ok || r.body() == null) {
            return "";
        }
        JSONObject body = r.body();
        Object data = body.opt("data");
        if (data instanceof String) {
            return (String) data;
        }
        String s = body.optString("data");
        if (StringUtil.isEmpty(s)) {
            s = body.optString("playState");
        }
        return StringUtil.isEmpty(s) ? body.optString("state") : s;
    }

    private static int pointsOf(JSONObject body) {
        JSONObject info = body == null ? null : body.optJSONObject("userPointsInfo");
        return info == null ? -1 : toInt(info.optString("points"), -1);
    }

    /** "0.03元现金" → 3 分；解析不到 0，实物不记现金。 */
    private static int fenOf(String benefitName) {
        if (StringUtil.isEmpty(benefitName)) {
            return 0;
        }
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("([0-9]+(?:\\.[0-9]+)?)元").matcher(benefitName);
            return m.find() ? (int) Math.round(Double.parseDouble(m.group(1)) * 100) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String nameOf(JSONObject o) {
        String s = firstText(o, "name", "cardName", "title", "adjunctName", "rewardName");
        return StringUtil.isEmpty(s) ? "（回包里没读到名字，键名 " + keysOf(o) + "）" : s;
    }

    private static String firstText(JSONObject o, String... keys) {
        for (String k : keys) {
            if (o != null && !StringUtil.isEmpty(o.optString(k))) {
                return o.optString(k);
            }
        }
        return "";
    }

    private static int firstInt(JSONObject o, String... keys) {
        for (String k : keys) {
            if (o != null && o.has(k)) {
                int v = toInt(o.optString(k), -1);
                if (v >= 0) {
                    return v;
                }
            }
        }
        return -1;
    }

    private static String keysOf(JSONObject o) {
        if (o == null) {
            return "无";
        }
        StringBuilder sb = new StringBuilder();
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            if (sb.length() > 0) {
                sb.append(",");
            }
            sb.append(it.next());
        }
        return sb.toString();
    }

    private static JSONObject findObject(JSONObject o, String key) {
        if (o == null) {
            return null;
        }
        JSONObject direct = o.optJSONObject(key);
        if (direct != null) {
            return direct;
        }
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            JSONObject child = o.optJSONObject(it.next());
            JSONObject found = child == null ? null : findObject(child, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static int toInt(String text, int def) {
        long v = SportsStore.toLong(text, Long.MIN_VALUE);
        return v == Long.MIN_VALUE ? def : (int) v;
    }

    private static String orQ(String s) {
        return StringUtil.isEmpty(s) ? "?" : s;
    }

    private static long daysBetween(String from, String to) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
            return (f.parse(to).getTime() - f.parse(from).getTime()) / 86_400_000L;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    private static long randomDelay() {
        return FORWARD_INTERVAL_MIN_MS
                + (long) (Math.random() * (FORWARD_INTERVAL_MAX_MS - FORWARD_INTERVAL_MIN_MS));
    }

    /** 一座已开城市加本轮状态。finished 和 dailyLimit 分开，混一起就是旧代码误触发开城的根源。 */
    private static final class Record {
        final SportsStore.OpenedCity city;
        long usedPoints;
        boolean finished;
        boolean dailyLimit;
        boolean closed;
        int lastCost;

        Record(SportsStore.OpenedCity city) {
            this.city = city;
            this.usedPoints = city.usedPoints;
            this.finished = city.finished();
        }

        long remaining() {
            return city.unlockPoints > 0 ? Math.max(0, city.unlockPoints - usedPoints)
                    : Long.MAX_VALUE;
        }

        String label() {
            // playingId 不进日志（旧日志里有，内部标识没必要给人看）
            String name = StringUtil.isEmpty(city.cityName) ? "未知城市" : city.cityName;
            return StringUtil.isEmpty(city.currentSiteName) ? name
                    : name + "·" + city.currentSiteName;
        }
    }
}
