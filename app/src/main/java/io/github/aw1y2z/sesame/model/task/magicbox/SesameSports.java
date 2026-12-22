package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.aw1y2z.sesame.data.task.ExecContext;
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
 * <p>一轮顺序：探测 → 只读分档 → 新手分支（内嵌无开关，弹窗轮抑制、未开通记待处理）→ 自动开城（开关，与奖品绑死）
 * → 领体力 → 前进（换城内嵌）→ 补体力最多两轮 → 刮刮乐/集卡提醒 → 帮遛 → 提现。
 * 轮末不切回开局城市：平时根本不换城，真换了说明开局城走完或到上限，切回去没意义
 * 还多一次接口，新人城市走完就消失、切回更是错的（2026-12-19 收口）。
 *
 * <p>日志走框架作用域：日常（内部码 sportsDaily，不冒充开关字段，是已定例外）、
 * 自动开启新城市、自动帮遛好友、自动提现四个配置项，关着的不登记；专项只留
 * 带面包屑的简洁结果，过程判断只进运行，原始返回只进异常诊断（成功样本走调试
 * 通道，不进异常、不降级结果词）。收益只记服务端确认的。自写调试转储已删——
 * 它里面有 friendListInfo 原始返回，本人邀请码可能在里面，删转储一并解决。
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
    private String signActivityId = "";
    private final Set<String> milestoneClaimedKeys = new HashSet<>();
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
    /**
     * 本轮已经在 miniAppIndexVisit 结算表里出现过的任务 id。visit 是全局结算：
     * 一次调用可能把早先登记、还挂在服务端的别的任务一起发了（2026-12-20 天天3
     * 签到弹窗那份就是被后面的 visit 顺带发出的），所以结算表里的每个键都要
     * 记账，这个集合就是防同一任务被三处入口或两次结算重复计数、重复记收益。
     */
    private final Set<String> visitSettledTaskIds = new HashSet<>();
    /** 回首页任务的计数键，按第一次见到它的入口定死，顺带结算和后来重试都用同一个键。 */
    private final Map<String, String> backHomeCountKeys = new HashMap<>();
    /** 见过的任务标题，顺带结算时日志能说人话而不是只甩 id。 */
    private final Map<String, String> knownTaskTitles = new HashMap<>();
    /** 见过的任务类型，跟标题配对：顺带结算的键只有 id，标签的类型靠这里补。 */
    private final Map<String, String> knownTaskTypes = new HashMap<>();
    /**
     * 本轮已经在日志里交代过的跳过（活动 id + taskId + 原因）。补体力会把任务中心
     * 再扫一遍，同一批没接类型的任务每遍都在，专项汇总和运行名单只在第一次见到时
     * 出，不然一轮三遍就刷三遍同一句话，看着像跳了三倍。活动 id 进键：新人城市
     * 切到上海后活动变了，同 id 任务是新活动下的新一份，值得再交代一次。
     */
    private final Set<String> skipLoggedKeys = new HashSet<>();

    public SesameSports(Config cfg) {
        this.cfg = cfg;
    }

    public void run() {
        // 强制执行说明行（2026-12-19 晚用户定，2026-12-22 补帮遛）：提现是真钱、
        // 开城选的是实物、帮遛是绑定关系，强制执行不绕这三个开关，其余照绕；
        // 运行日志里必须有一行写清三个开关的实际状态。
        // 说明行是过程判断，只进运行日志（带面包屑），不进专项结果。
        if (cfg.force) {
            runtime("体育乐游记: 本次强制执行：自动开启新城市开关"
                    + (cfg.autoOpenCity ? "开着照常执行" : "关着没开城")
                    + "、自动提现开关"
                    + (cfg.autoWithdraw ? "开着照常执行" : "关着没提现")
                    + "、自动帮遛开关"
                    + (cfg.autoAssist ? "开着照常执行" : "关着没帮遛")
                    + "（强制执行不绕这三个开关；新手自动开通弹窗轮抑制，未开通只记待处理）");
        }
        // 旧邀请码迁移不等帮遛开关开：开关关着时用户先进对象页加了人，
        // 旧实现会因为列表非空把旧码整批丢掉还打上已迁移标记（第三批自审抓到）
        int migratedCodes = SportsStore.migrateLegacyAssistCodes(cfg.userId, cfg.legacyAssistCodes);
        if (migratedCodes > 0) {
            runtime("体育乐游记: 旧邀请码已迁进帮遛对象（" + migratedCodes + " 个，默认启用第一个）");
        }
        // 日常是一项跑两段（开城插在中间，顺序是流程定的、动不得）：日志走分段口子，
        // 两段只出一对开始/完成，耗时只算两段自身，开城那段时间不算日常的
        itemFirstPart("日常", "sportsDaily", this::probeAndClassify);
        if (fatal) {
            Log.closeConfigItem("日常", "sportsDaily");
            logRemainingSkipped("日常探测失败，本轮停在这里", true);
            return;
        }
        try {
            if (cfg.autoOpenCity) {
                openCityItem();
            }
        } catch (RuntimeException | Error e) {
            // 开城段外抛（代际作废也算）：日常的最后一段不会再跑了，先把开始行
            // 配上完成行再原样抛，不留悬空项；执行链不变，异常照旧往上走。
            // 后面的帮遛/提现也不会跑，开着的逐项记跳过原因，不让它们无声消失。
            Log.closeConfigItem("日常", "sportsDaily");
            logRemainingSkipped("自动开启新城市异常，本轮停在这里", false);
            throw e;
        }
        itemLastPart("日常", "sportsDaily", () -> {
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
        itemWrapped(name, code, () -> Log.configItem(name, code, body));
    }

    private void itemFirstPart(String name, String code, Runnable body) {
        itemWrapped(name, code, () -> Log.configItemFirstPart(name, code, body));
    }

    private void itemLastPart(String name, String code, Runnable body) {
        itemWrapped(name, code, () -> Log.configItemLastPart(name, code, body));
    }

    private void itemWrapped(String name, String code, Runnable wrapped) {
        try {
            wrapped.run();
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

    /** fatal/异常停轮时，开着却没轮到的配置项逐项记跳过（关着的不记）。 */
    private void logRemainingSkipped(String reason, boolean includeOpenCity) {
        if (includeOpenCity && cfg.autoOpenCity) {
            Log.configItemSkipped("自动开启新城市", "sportsAutoOpenCity", reason);
        }
        if (cfg.autoAssist) {
            Log.configItemSkipped("自动帮遛好友", "sportsAutoAssist", reason);
        }
        if (cfg.autoWithdraw) {
            Log.configItemSkipped("自动提现奖励余额", "sportsAutoWithdraw", reason);
        }
    }

    /** 去掉旧手写前缀/状态表情：面包屑和结果词由框架与 taskLine 负责。 */
    private static String cleanLogText(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^体育乐游记[✅⚠️⏸️]*[:：]?\\s*", "");
        t = t.replaceFirst("^[✅⚠️⏸️]\\s*", "");
        return t;
    }

    /** 专项结果行（双写运行）：带完整面包屑，不手写入口名前缀。计数由调用方 reportTask。 */
    private static void resultLine(String text) {
        String crumb = Log.breadcrumb();
        Log.moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + cleanLogText(text));
    }

    /**
     * 内部任务一行最终结果：计数键与展示名分开（键稳定、名说人话），
     * 结果词固定中文。一个任务只报一次，后报覆盖同键。
     */
    private static void taskLine(String key, String display, Log.Bucket bucket, String detail) {
        Log.reportTask(key, bucket);
        String word = bucket == Log.Bucket.SUCCESS ? "完成"
                : bucket == Log.Bucket.FAILED ? "失败"
                : bucket == Log.Bucket.SKIPPED ? "跳过" : bucket == Log.Bucket.PARTIAL ? "部分完成" : "待处理";
        resultLine(display + " " + word
                + (StringUtil.isEmpty(detail) ? "" : "：" + cleanLogText(detail)));
    }

    private static void taskLine(String key, Log.Bucket bucket, String detail) {
        taskLine(key, key, bucket, detail);
    }

    /**
     * 诊断统一出口（长重载）：尝试次数/耗时取自 Result，关键参数/预期/实际不留空。
     * 原始返回只经这里进异常日志（框架脱敏截断），专项和运行只留人话摘要。
     */
    private static void diagnose(String stage, String api, String errorCode, String message,
                                 String rawText, String decision,
                                 SesameSportsRpcCall.Result r, String params,
                                 String expected, String actual) {
        Log.diagnosis(stage, api, errorCode, message, rawText == null ? "" : rawText, decision,
                false, r == null ? 1 : Math.max(1, r.attempt),
                r == null ? -1L : r.elapsedMs,
                StringUtil.isEmpty(params) ? "阶段=" + stage + "；接口=" + api : params,
                StringUtil.isEmpty(expected) ? "接口成功并确认结果" : expected,
                StringUtil.isEmpty(actual) ? message : actual);
    }

    /** 成功样本/实发读不到的原始回包走调试通道留档：不进异常、不标错误、不降级结果词。 */
    private static void sampleRaw(String what, String rawText) {
        Log.debug(what + " 原始返回（样本留档）：" + Log.truncateRaw(rawText == null ? "" : rawText));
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
            resultLine("体育乐游记⏸️ 活动路由=" + redirect + "（不是活动首页），本次不执行");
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
            runtime("活动状态=" + playState + "（停滞档）");
            sampleRaw("活动状态停滞档", raw(state));
            records = listRecords();
            stagnant();
            return;
        }
        boolean initialize = "INITIALIZE".equals(playState);
        if (initialize) {
            newcomerRound = true;
            // 新手自动开通是无开关开通面：弹窗轮抑制（选了体育也不代开通），
            // 未开通只记待处理；非弹窗轮照旧建档+预开上海
            if (ExecContext.isPopupRound()) {
                taskLine("新手开通", Log.Bucket.PENDING,
                        "账号还没开通体育乐游记，弹窗轮不自动开通；等定时轮自动开通，或先在支付宝手动开通");
                fatal = true;
                return;
            }
            runtime("体育乐游记: 这个账号还没开通，本轮自动开通：建档、预开上海、切回新人城市");
        }
        if (!refreshIndex("体育首页")) {
            fatal = true;
            return;
        }
        if (!"PLAYING".equals(nodeState)) {
            resultLine("体育乐游记: 节点状态=" + nodeState + "（停滞档）"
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
            if (normalRecords().isEmpty()) {
                // 已建档还没预开上海同样是新手开通面：弹窗轮抑制、记待处理，
                // 不硬走新人城市（走完断在半路），非弹窗轮照旧预开
                if (ExecContext.isPopupRound()) {
                    taskLine("新手开通", Log.Bucket.PENDING,
                            "新手城市还没预开上海，弹窗轮不自动开通；等定时轮自动开通，或先在支付宝手动开通");
                    fatal = true;
                    return;
                }
                if (!preOpenShanghai(current)) {
                    fatal = true;
                    return;
                }
            }
        }
        canPlay = true;
        runtime("体育乐游记: 当前城市=" + orQ(currentCityName)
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
            resultLine("停滞档拉不到可选城市（状态=" + playState + "/" + nodeState
                    + "），本轮不前进");
            sampleRaw("停滞档可选城市", raw(r));
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        JSONObject shanghai = cityByName(cities, "上海");
        if (normalRecords().isEmpty() && shanghai != null) {
            newcomerRound = true;
            // 停滞档预开上海也是新手开通面：弹窗轮抑制、记待处理
            if (ExecContext.isPopupRound()) {
                taskLine("新手开通", Log.Bucket.PENDING,
                        "账号还没开通普通城市，弹窗轮不自动预开上海；等定时轮自动开通，或先在支付宝手动开通");
                return;
            }
            if (openShanghai(shanghai, r) && refreshIndex("开上海后首页")) {
                records = listRecords();
                canPlay = "PLAYING".equals(nodeState);
            }
            return;
        }
        runtime("体育乐游记: 停滞档还有 " + cities.length()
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
        runtime("体育乐游记: 上海已预开好，已切回新人城市接着走");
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
                resultLine("体育乐游记⚠️ 上海" + why + "，列表里也没有现金奖品，停下不替选实物");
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
        resultLine("体育乐游记: 已开上海，终点奖品「" + picked.name + "」"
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
                fail("开新城市::" + target.cityId, "开新城市「" + target.cityName + "」", q, "可选城市没拉到，这座城本轮先不开");
                continue;
            }
            if (cities == null || cityById(cities, target.cityId) == null) {
                // 不在可选列表：多半已经开通或服务端这期没这座城，不拿缓存硬调
                resultLine("体育乐游记: " + target.cityName + " 不在服务端可选城市里，本轮不开");
                Log.reportTask("开新城市::" + target.cityId, Log.Bucket.SKIPPED);
                continue;
            }
            List<SportsStore.Award> awards = awardsFor(target.cityId, target.cityName, q);
            if (awards == null) {
                taskLine("开新城市::" + target.cityId, "开新城市「" + target.cityName + "」",
                        Log.Bucket.FAILED, "奖品列表没拉到，这座城本轮不开");
                continue;
            }
            SportsStore.Award picked = matchAward(awards, target);
            if (picked == null) {
                resultLine("体育乐游记: " + target.cityName + " 选好的「" + target.name
                        + "」已经下架（或同名分不清），这座城回退不开，其他城照常");
                Log.reportTask("开新城市::" + target.cityId, Log.Bucket.PENDING);
                notifyOnce("delisted::" + target.cityId, "体育乐游记" + target.cityName
                        + "选好的「" + target.name + "」下架了，这座城先没开。去 mod 体育设置里重新选一件");
                continue;
            }
            SesameSportsRpcCall.Result choose = SesameSportsRpcCall.chooseAwardPlay(picked.awardId);
            if (choose == null || !choose.ok) {
                fail("开新城市::" + target.cityId, "开新城市「" + target.cityName + "」", choose, target.cityName + " 开城失败，其他城照常");
                continue;
            }
            opened++;
            refreshIndex(null);
            resultLine("体育乐游记: 已开启 " + target.cityName + "，终点奖品「" + picked.name + "」");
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
            diagnose("拉城市奖品", SesameSportsRpcCall.API_QUERY_AWARD,
                    r == null ? "无响应" : r.retCode,
                    cityName + " 的奖品没拉到：带 cityKey 的回包不是这座城或接口失败（cityKey 还没实包证实）",
                    raw(r), "这座城本轮不开，其他城照常", r,
                    "cityId=" + cityId + "；cityName=" + cityName,
                    "回包奖品全是这座城的", r == null ? "无响应" : r.brief());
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
                resultLine("体育乐游记: 没有可前进的城市，本轮只做收尾");
            } else {
                // 有城但不在可前进状态（停滞档开城没开出来）：以前只报一个跳过数，
                // 日志里看不出为什么有城不走
                runtime("体育乐游记: 不在可前进状态（状态=" + orQ(playState) + "/" + orQ(nodeState)
                        + "），还有 " + records.size() + " 座城记录，本轮不前进、只做收尾");
            }
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        supplyPoints();
        if (records.isEmpty()) {
            resultLine("体育乐游记: 没有城市记录，体力攒着");
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        if (allDone()) {
            boolean anyLimit = false;
            for (Record r : records) {
                anyLimit |= r.dailyLimit;
            }
            resultLine(anyLimit ? "体育乐游记: 今日各城都到上限，体力攒着"
                    : "体育乐游记: 城市全走完、体力攒着（开新城时能用）");
            Log.reportTask("体育前进", Log.Bucket.SKIPPED);
            return;
        }
        int pointsBefore = points;
        String stop = forwardPhase();
        // 补体力循环（2026-12-19 用户定）：体力跑完再查一遍任务中心，领到接着跑，
        // 领不到去收尾。最多补两轮，体力没涨就停，防死循环。切城补任务也算在这两轮里。
        boolean supplementDry = false;
        while ("points".equals(stop) && supplements < MAX_SUPPLEMENTS && budgetLeft() > 0
                && !allDone()) {
            supplements++;
            int before = points;
            runtime("体育乐游记: 体力跑完了，补查任务中心（第 " + supplements + " 次）");
            int after = supplyByTaskCenter();
            if (after >= 0) {
                points = after;
            }
            if (points <= before) {
                runtime("体育乐游记: 任务中心没再领到体力，去收尾");
                supplementDry = true;
                break;
            }
            stop = forwardPhase();
        }
        if ("points".equals(stop) && !supplementDry && supplements >= MAX_SUPPLEMENTS
                && budgetLeft() > 0 && !allDone()) {
            runtime("体育乐游记: 体力又跑完了，但补体力本轮已用满 " + MAX_SUPPLEMENTS
                    + " 次（防死循环上限），不再查任务中心，去收尾");
        }
        // 前进是一个内部任务只计一次：走过又接口失败，最终行记失败并写明已走步数，
        // 不再拆「体育前进成功 + 体育前进接口失败」两个计数
        taskLine("体育前进", "前进",
                forwardFailed ? Log.Bucket.FAILED
                        : totalForward > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED,
                "本轮前进 " + totalForward + " 次"
                        + (forwardFailed && totalForward > 0 ? "后接口失败" : "")
                        + (cfg.maxForwardPerRun == 0 ? "（上限不限制）" : "（上限 " + cfg.maxForwardPerRun + " 次）")
                        + " | 体力 前进前 " + (pointsBefore < 0 ? "?" : pointsBefore)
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
                runtime(cfg.maxForwardPerRun == 0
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
                runtime("体育乐游记: 已切换城市 → " + rec.label());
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
        if (taskActivityId.equals(beforeActivity)) {
            return;
        }
        if (supplements >= MAX_SUPPLEMENTS || supplementedActivities.contains(taskActivityId)) {
            // 活动真变了却没补：以前跟「活动没变」一个 return，日志里分不出来
            runtime("体育乐游记: 切城后任务活动变了（" + beforeActivity + " → " + taskActivityId
                    + "），但" + (supplements >= MAX_SUPPLEMENTS
                            ? "补体力本轮已用满 " + MAX_SUPPLEMENTS + " 次"
                            : "这个活动本轮已经补过一遍")
                    + "，这次不再补任务中心");
            return;
        }
        supplements++;
        supplementedActivities.add(taskActivityId);
        runtime("体育乐游记: 切城后任务活动变了，补做一遍任务中心（第 " + supplements + " 次补体力）");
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
            resultLine("体育乐游记⚠️ " + rec.label() + " 体力余额拿不到，校准过还是没有，停这座不盲前进");
            Log.reportTask("体育前进", false);
            return "fail";
        }
        int done = 0;
        long consumed = 0;
        String stop = "done";
        int lastEstimate = unit;
        boolean localPointsStop = false;
        while (budgetLeft() > 0) {
            int estimate = rec.lastCost > 0 ? Math.min(unit, rec.lastCost) : unit;
            if (rec.remaining() > 0 && rec.remaining() < estimate) {
                estimate = (int) rec.remaining();
            }
            lastEstimate = estimate;
            if (points <= 0 || (points < estimate && rec.lastCost > 0)) {
                stop = "points";
                localPointsStop = true;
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
                    runtime(rec.label() + " 今日到上限了，只停这座");
                    sampleRaw(rec.label() + " 每日上限", raw(r));
                    stop = "limit";
                } else if (r.isPlayingClosed()) {
                    rec.closed = true;
                    runtime(rec.label() + " 服务端说这座不能走了");
                    sampleRaw(rec.label() + " 城市关闭", raw(r));
                    stop = "closed";
                } else if (r.isPointsNotEnough()) {
                    runtime("体育乐游记: " + rec.label() + " 体力不够一步，服务端拒了（"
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
                resultLine("体育乐游记: " + rec.label() + " 已走完全程，终点奖励已发");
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
            runtime(cfg.maxForwardPerRun == 0
                    ? "体育乐游记⚠️ 前进撞到内部防死循环硬上限（" + FORWARD_HARD_CAP + " 次），本轮停下"
                    : "体育乐游记: 已达单轮前进上限（" + cfg.maxForwardPerRun + " 次，跨城市总预算）");
        }
        if (done > 0) {
            runtime("体育乐游记: " + rec.label() + " 前进 " + done + " 次（实际消耗体力 "
                    + consumed + "，剩余体力 " + points + "）");
        } else if (localPointsStop) {
            // 服务端拒的那种不够有专项行，本地先判不够的以前一步没走也一声不吭
            runtime("体育乐游记: " + rec.label() + " 体力不够一步，本座一步没走（体力=" + points
                    + "，估计一步 " + lastEstimate + "，每步最多 " + unit + "，没调前进接口）");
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
                resultLine("体育乐游记: " + rec.label() + " 已走完，服务端自动切到了 "
                        + orQ(currentCityName));
                return "finished";
            }
            runtime("体育乐游记: 校准发现服务端当前城不是 " + rec.label()
                    + "，但校准前没记下当前城，分不清是不是自动切城，先不判走完");
            return null;
        }
        Record cur = currentRecord();
        if (cur != null && cur.city.unlockPoints > 0 && rec.usedPoints >= cur.city.unlockPoints) {
            rec.finished = true;
            // 终点节点和自动切城都有专项行，唯独这条本地推断的走完以前是哑的
            runtime("体育乐游记: 校准判 " + rec.label() + " 已走完（已用体力 " + rec.usedPoints
                    + " ≥ 全程 " + cur.city.unlockPoints
                    + "；没撞到终点节点、服务端也没自动切城，按进度推断的）");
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
            resultLine("体育乐游记: " + rec.label() + " 解锁站点 " + site.optString("siteName")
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
            resultLine("体育乐游记: " + rec.label() + " 终点奖励「" + award.optString("name") + "」"
                    + (StringUtil.isEmpty(benefit) ? "" : "（" + benefit + "）")
                    + "，还剩 " + award.optString("participatePlayingNum") + " 座在走");
        }
        int wish = toInt(body.optString("wishReward"), 0);
        if (wish > 0) {
            Log.addReward("体力", wish);
            resultLine("体育乐游记: 许愿奖励 +" + wish + " 体力（余额等下次校准对上）");
        }
        Set<String> cardsThisStep = new HashSet<>();
        gain += handleEvent(body.optJSONObject("eventInfo"), rec, cardsThisStep);
        JSONObject card = body.optJSONObject("cardStrategyAwardInfo");
        if (card != null) {
            logCard(card, rec, cardsThisStep, "cardStrategy");
        }
        JSONObject adjunct = body.optJSONObject("adjunctPopupInfo");
        if (adjunct != null) {
            resultLine("体育乐游记: 贴纸「" + nameOf(adjunct) + "」");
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
            case "ANSWER":
                if (info == null) {
                    runtime("体育乐游记: 前进事件 " + type + " 没带 eventAwardInfo（键名 "
                            + keysOf(event) + "），这次没法处理");
                    return 0;
                }
                return "TASK".equals(type) ? eventTask(info) : eventAnswer(event, info);
            case "CARD_COLLECT":
                if (info != null) {
                    logCard(info, rec, cardsThisStep, key);
                }
                return 0;
            case "ADJUNCT":
                resultLine("体育乐游记: 贴纸「" + (info == null ? keysOf(event) : nameOf(info)) + "」");
                Log.reportTask("前进贴纸::" + key, true);
                return 0;
            case "DUOBAO": {
                String code = info == null ? "" : info.optString("redemptionCode");
                String draw = info == null ? "" : info.optString("drawTime");
                resultLine("体育乐游记: 夺宝兑奖码 " + (StringUtil.isEmpty(code) ? "（回包里没读到，键名 "
                        + keysOf(info) + "）" : code)
                        + (StringUtil.isEmpty(draw) ? "" : "，开奖时间 " + draw));
                Log.reportTask("前进夺宝::" + key, !StringUtil.isEmpty(code));
                return 0;
            }
            case "IMAGE_TEXT":
                // 风景明信片纯展示，用户定了忽略，不记任务不刷日志
                return 0;
            default:
                resultLine("体育乐游记: 前进事件类型=" + (StringUtil.isEmpty(type) ? "（空）" : type)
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
        resultLine("体育乐游记✅ " + text);
        Log.reportTask("前进集卡::" + key + "::" + dedupe, true);
        if (total > 0 && got >= total) {
            cardsComplete = true;
            cardsCompleteText = text;
        }
    }

    /**
     * 前进事件任务，按 taskType 分发——旧代码不读类型、只调 preDone 就报成功记预期
     * 收益，2026-12-20 天天3实包证实是假成功：唯一实证过的 38182「关注回访得
     * 25000体力」是 MINI_APP_INDEX_VISIT，preDone 只登记、体力一分没涨，要紧接着
     * 的 miniAppIndexVisit 结算才发。回首页类走三处共用的 {@link #backHomeTask}；
     * 浏览/点击类事件没撞到过，按任务中心同类型的打法做、到账只认 grant 实发，
     * 第一次撞到留诊断样本；其余类型本版没接，跳过原因照 {@link #skipReason} 说。
     */
    private int eventTask(JSONObject info) {
        String taskId = info.optString("taskId");
        String title = info.optString("taskMainHead");
        String type = info.optString("taskType");
        if (StringUtil.isEmpty(taskId)) {
            resultLine("体育乐游记: 前进事件任务没带 taskId（键名 " + keysOf(info) + "），暂不处理");
            Log.reportTask("前进事件任务（无 taskId）", Log.Bucket.SKIPPED);
            return 0;
        }
        rememberTask(taskId, title, "前进事件任务::" + taskId);
        knownTaskTypes.put(taskId, type);
        switch (type) {
            case "MINI_APP_INDEX_VISIT":
                // 收益是结算表里的实发数（含顺带结算的别的任务），返回给前进循环加回余额
                return backHomeTask(taskId, title, type, SesameSportsRpcCall.CHN, "前进事件任务").pointsGain;
            case "BROWSE_PAGE":
            case "LINK_CLICK":
                return eventBrowseOrClick(info, taskId, title, type);
            default:
                resultLine("体育乐游记: 前进事件任务" + taskLabel(title, type, taskId)
                        + "本次跳过：" + skipReason(type));
                Log.reportTask("前进事件任务::" + taskId, Log.Bucket.SKIPPED);
                return 0;
        }
    }

    /**
     * 浏览/点击类前进事件：没撞到过、无实包，打法照任务中心同类型（浏览 preDone →
     * 等秒数 → done，点击只 preDone，2026-12-20 实包证实点击调 done 只会吃
     * NOT_SUPPORT_CURRENT_REQUEST）。事件任务不在任务中心列表里、没法刷新状态，
     * 到账只认紧接着的 grant 实发数，读不到就不记收益、不加余额（每 5 步校准会
     * 把真余额拉回来）。某个账号第一次撞到这个类型时，整条链的原始回包进诊断，
     * 免得下次又只能猜；样本标记落盘，不会每天重复报诊断。
     */
    private int eventBrowseOrClick(JSONObject info, String taskId, String title, String type) {
        boolean browse = "BROWSE_PAGE".equals(type);
        String key = "前进事件任务::" + taskId;
        SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(taskId);
        SesameSportsRpcCall.Result done = null;
        SesameSportsRpcCall.Result grant = null;
        String outcome;
        String step = "preDone 登记";
        int gain = 0;
        boolean success = false;
        boolean amountUnreadable = false;
        if (pre == null || !pre.ok) {
            outcome = "preDone 登记失败：" + (pre == null ? "无响应" : pre.brief());
        } else {
            if (browse) {
                JSONObject td = info.optJSONObject("taskData");
                int seconds = td == null ? 0 : toInt(td.optString("browseTime"), 0);
                TimeUtil.sleep((seconds > 0 ? seconds : 3) * 1000L + 800L);
                done = SesameSportsRpcCall.doneTask(taskId);
            }
            if (browse && (done == null || !done.ok)) {
                step = "done 上报";
                outcome = "done 上报失败：" + (done == null ? "无响应" : done.brief());
            } else {
                step = "grant 领奖";
                grant = SesameSportsRpcCall.claimTaskReward(taskId);
                if (grant != null && grant.ok) {
                    int p = SesameSportsRpcCall.claimedPoints(grant);
                    int k = SesameSportsRpcCall.claimedKabi(grant);
                    if (p > 0) {
                        gain = p;
                        Log.addReward("体力", p);
                    }
                    if (k > 0) {
                        Log.addReward("卡币", k);
                    }
                    success = true;
                    amountUnreadable = p <= 0 && k <= 0;
                    outcome = amountUnreadable
                            ? "grant 接口说成了，但回包里没读到实发数（pointNum="
                                    + (p < 0 ? "没读到" : p) + "、kabiNum="
                                    + (k < 0 ? "没读到" : k) + "），收益先不记、余额靠校准"
                            : "grant 已确认，体力+" + Math.max(0, p)
                                    + (k > 0 ? "、卡币+" + k : "") + "（服务端实发）";
                } else if (SesameSportsRpcCall.isAlreadyClaimed(grant)) {
                    success = true;
                    outcome = "服务端说这份已经领过了，余额等校准对上";
                } else {
                    outcome = "grant 没确认到账：" + (grant == null ? "无响应" : grant.brief());
                }
            }
        }
        String label = taskLabel(title, type, taskId);
        taskLine(key, "前进事件任务" + label,
                success ? Log.Bucket.SUCCESS : Log.Bucket.FAILED, outcome);
        boolean firstSample = !SportsStore.hasSeenEventTaskType(cfg.userId, type);
        String sample = "事件任务 " + info + "\npreDone " + raw(pre)
                + (done == null ? "" : "\ndone " + raw(done))
                + (grant == null ? "" : "\ngrant " + raw(grant));
        if (success) {
            // 成功样本/实发读不到只走调试通道留档：不进异常、不标错误、不降级结果词
            if (firstSample || amountUnreadable) {
                sampleRaw("前进事件任务" + label + (firstSample ? " 首次样本" : " 实发读不到"), sample);
            }
        } else {
            SesameSportsRpcCall.Result last = grant != null ? grant : done != null ? done : pre;
            diagnose("前进事件任务" + label + " · " + step,
                    last == null ? SesameSportsRpcCall.API_TASK_PRE_DONE : last.api,
                    last == null ? "无响应" : last.retCode, outcome, sample,
                    "没确认到账就不记收益，前进照常，余额靠校准", last,
                    "taskId=" + taskId + "；type=" + type,
                    "grant 确认实发到账", outcome);
        }
        if (firstSample) {
            SportsStore.markSeenEventTaskType(cfg.userId, type);
        }
        return gain;
    }

    // ═══════════════════════════ 回首页类任务（三处共用一条链） ═══════════════════════════

    /** 一次回首页结算的结果：目标任务有没有进结算表，这次结算一共实发了多少体力（含顺带的）。 */
    private static final class BackHomeResult {
        final boolean settled;
        final int pointsGain;

        BackHomeResult(boolean settled, int pointsGain) {
            this.settled = settled;
            this.pointsGain = pointsGain;
        }
    }

    /** 第一次见到就把标题和计数键记下，后面哪处入口再碰到同一 id 都沿用，不双计。 */
    private String rememberTask(String taskId, String title, String countKey) {
        if (!StringUtil.isEmpty(title)) {
            knownTaskTitles.put(taskId, title);
        }
        String existing = backHomeCountKeys.get(taskId);
        if (existing == null) {
            backHomeCountKeys.put(taskId, countKey);
            return countKey;
        }
        return existing;
    }

    /**
     * 回首页类任务唯一的一条链：preDone 登记，紧接着 miniAppIndexVisit 结算。
     *
     * <p>签到弹窗、任务中心、前进事件三处都走这里。顺序是 2026-12-20 天天3实包
     * 定的，12-16「先 visit 再 preDone」正好反了：弹窗 35001 的 6000 是靠后面为
     * 35189 调的那次 visit 顺带发出的，35189 自己 preDone 后没人再调 visit，刷新
     * 列表仍是 status 0；事件 38182 只 preDone，25000 一分没涨。preDone 的回包是
     * 空的、不带奖励，所以完成只看 visit 回包 {@code taskRewardInfo} 表里有没有
     * 该任务的键，收益记键里的实发数（grantResult.pointNum/kabiNum，现金类是
     * benefitName，12-15 实包 32838「天降现金0.01元」就是后一种），不记任务卡上
     * 的预期数。
     *
     * <p>visit 是全局结算，一次可能带出好几个键——还挂在服务端的旧登记会被这次
     * 顺带补发。所以表里的每个键都记账、都报成功，{@link #visitSettledTaskIds}
     * 防同一 id 在两次结算或三处入口之间重复计数、重复记收益。目标任务不在表里
     * 就是没到账：记失败带诊断，不拿 preDone 的 SUCCESS 糊弄；登记还在服务端，
     * 下一次结算仍可能顺带补发，那时按顺带键记账。
     *
     * <p>本方法不碰体力余额字段，实发体力总数返回给调用方：前进循环加回余额，
     * 领体力阶段后面有 refreshPoints 结算校准、只在校准失败时靠它兜底。
     */
    private BackHomeResult backHomeTask(String taskId, String title, String type, String chn,
                                        String label) {
        String key = rememberTask(taskId, title, "回首页任务::" + taskId);
        if (!StringUtil.isEmpty(type)) {
            knownTaskTypes.put(taskId, type);
        }
        // 日志里的任务标签：label 是入口（首页弹窗任务/任务/前进事件任务），
        // task 是「标题」（人话类型 TYPE，taskId=…），三处入口共用这一份拼法
        String task = taskLabel(title, type, taskId);
        if (visitSettledTaskIds.contains(taskId)) {
            runtime("体育乐游记: " + label + task
                    + "本轮早先的回首页结算已经顺带发过了，不重复调、也不重复记账");
            return new BackHomeResult(true, 0);
        }
        SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(taskId, chn);
        if (pre == null || !pre.ok) {
            fail(key, label + task + " · preDone 登记", pre,
                    "preDone 登记失败就没调 miniAppIndexVisit，别的任务照常");
            return new BackHomeResult(false, 0);
        }
        SesameSportsRpcCall.Result visit = SesameSportsRpcCall.miniAppIndexVisit();
        if (visit == null || !visit.ok) {
            fail(key, label + task + " · miniAppIndexVisit 结算", visit,
                    "登记还挂在服务端，下一次回首页结算可能顺带补发，那时按结算表记账");
            return new BackHomeResult(false, 0);
        }
        JSONObject body = visit.body();
        JSONObject table = body == null ? null : body.optJSONObject("taskRewardInfo");
        int gain = 0;
        boolean settled = false;
        if (table != null) {
            Iterator<String> it = table.keys();
            while (it.hasNext()) {
                String id = it.next();
                if (!visitSettledTaskIds.add(id)) {
                    // 服务端正常不会重发（12-15 实包第二次 visit 是空表），真重发了也不双记
                    continue;
                }
                JSONObject reward = table.optJSONObject(id);
                JSONObject grant = reward == null ? null : reward.optJSONObject("grantResult");
                int p = grant == null ? 0 : Math.max(0, toInt(grant.optString("pointNum"), 0));
                int k = grant == null ? 0 : Math.max(0, toInt(grant.optString("kabiNum"), 0));
                String benefit = reward == null ? "" : reward.optString("benefitName");
                int fen = fenOf(benefit);
                if (p > 0) {
                    gain += p;
                    Log.addReward("体力", p);
                }
                if (k > 0) {
                    Log.addReward("卡币", k);
                }
                if (fen > 0) {
                    Log.addReward("现金分", fen);
                }
                Log.reportTask(rememberTask(id, "", "回首页任务::" + id), true);
                String name = knownTaskTitles.get(id);
                String what = p > 0 ? "体力+" + p : "";
                if (k > 0) {
                    what += (what.isEmpty() ? "" : "、") + "卡币+" + k;
                }
                if (!StringUtil.isEmpty(benefit)) {
                    what += (what.isEmpty() ? "" : "、") + benefit;
                }
                boolean amountUnreadable = what.isEmpty();
                if (amountUnreadable) {
                    what = "结算表里有它，但没读到奖励数（键名 " + keysOf(reward) + "）";
                }
                // 顺带键只有 id：标题和类型靠本轮见过的任务补，没见过的类型按回首页类
                // 写（能进这张结算表的本来就只有这一类），标题空着标签里会明说没读到
                String settledLabel = id.equals(taskId) ? task
                        : taskLabel(name, knownTaskTypes.getOrDefault(id, "MINI_APP_INDEX_VISIT"), id);
                if (id.equals(taskId)) {
                    settled = true;
                    resultLine("体育乐游记✅ " + label + settledLabel + "已结算，"
                            + what + "（服务端实发）");
                } else {
                    resultLine("体育乐游记✅ 回首页结算顺带发了" + settledLabel
                            + "，" + what + "（服务端实发，早先挂着的登记）");
                }
                if (amountUnreadable) {
                    // 已结算成功只是实发读不到：样本走调试通道，不进异常降级
                    sampleRaw(settledLabel + " 结算实发读不到", raw(visit));
                }
            }
        }
        if (!settled) {
            String message = label + task + "preDone 成功，"
                    + "但 miniAppIndexVisit 的 taskRewardInfo 里没有这个键"
                    + (table == null ? "（回包里连 taskRewardInfo 都没有）" : "");
            taskLine(key, label + task, Log.Bucket.FAILED,
                    "登记了，但结算表里没有它，没到账（登记还挂在服务端，下一次结算可能顺带补发）");
            diagnose(label + task + " · miniAppIndexVisit 结算",
                    SesameSportsRpcCall.API_MINI_APP_INDEX_VISIT, visit.retCode, message,
                    raw(visit), "不记完成、不记收益；登记还挂着，后面的结算带出这个键时再记账",
                    visit, "taskId=" + taskId + "；type=" + type,
                    "结算表里有该任务键并带实发数", message);
        }
        return new BackHomeResult(settled, gain);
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
            runtime("体育乐游记: 前进答题事件没带选项（题目「" + question + "」，键名 "
                    + keysOf(info) + "），这次答不了");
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
        resultLine("体育乐游记: 前进答题「" + question + "」选「" + picked + "」"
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
        milestoneSignIfNeeded();
        int p = refreshPointsAgain("签到后");
        if (p >= 0) {
            points = p;
        }
        int after = supplyByTaskCenter();
        if (after >= 0) {
            points = after;
        }
    }

    /**
     * 每日签到加首页弹窗任务。弹窗是回首页类，走共用的 {@link #backHomeTask}
     * （preDone 登记、紧接着 visit 结算），旧的「先报首页场景」顺序 2026-12-20
     * 实包证实反了。签到收益只在首页 signFlag=SIGN（今日待领）时记，记
     * basePoints 实发——重复调 sign 服务端不重复发，SIGNED 时 todayTotalPoints
     * 还在回包里，照记就是每轮虚增 10000；sign 回包的 points 含前进加成
     * （实包 10400，refreshPoints 余额是 10000），也不能拿它记账。
     */
    private void signAndPopupTask() {
        boolean pending = "SIGN".equals(signFlag);
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.sign();
        if (r == null || !r.ok) {
            fail("体育签到", r, "签到失败不挡任务中心");
            return;
        }
        JSONObject body = r.body();
        int base = body == null ? 0 : toInt(body.optString("basePoints"), 0);
        if (pending && base > 0) {
            Log.addReward("体力", base);
            if (points >= 0) {
                points += base;
            }
        }
        resultLine("体育乐游记: 每日签到 " + (body == null ? "" : body.optString("signStatus"))
                + (pending && base > 0 ? "，体力+" + base + "（服务端实发）"
                        : pending ? "（待领，但回包没读到 basePoints，签到收益先不记）"
                        : "SIGNED".equals(signFlag) ? "（今天已经签过了）" : "")
                + " 今日签到体力=" + (body == null ? "?" : body.optString("todayTotalPoints")));
        // 今天已签过记跳过不记成功，免得每轮虚增一个成功
        Log.reportTask("体育签到", "SIGNED".equals(signFlag) && !pending
                ? Log.Bucket.SKIPPED : Log.Bucket.SUCCESS);
        JSONObject task = body == null ? null : body.optJSONObject("taskDTO");
        if (task == null) {
            // 弹窗任务是回首页链的首个检验点，没任务和没跑在日志里必须分得开
            runtime("体育乐游记: 签到回包里没有首页弹窗任务（taskDTO 缺失），这次没什么可结算的");
            return;
        }
        String taskId = task.optString("taskId");
        String type = task.optString("taskType");
        if (StringUtil.isEmpty(type)) {
            type = "MINI_APP_INDEX_VISIT"; // 弹窗走的就是回首页链，标签里按这一类写
        }
        if (!"0".equals(task.optString("status"))) {
            runtime("体育乐游记: 首页弹窗任务" + taskLabel(task.optString("taskMainHead"), type, taskId)
                    + "status=" + task.optString("status") + "（不是待做的 0），这次不调登记和结算");
            return;
        }
        rememberTask(taskId, task.optString("taskMainHead"), "首页弹窗任务::" + taskId);
        knownTaskTypes.put(taskId, type);
        // 签到弹窗那份抓包里 chn 是空的，任务中心和事件用渠道常量，别统一
        BackHomeResult back = backHomeTask(taskId, task.optString("taskMainHead"), type, "", "首页弹窗任务");
        if (points >= 0) {
            points += back.pointsGain;
        }
    }

    /**
     * 登录里程碑奖励：签到即领奖，没有独立 grant。signActivityId 从首页 extraData 读，
     * 每天只认服务端标的今日格子（isTodayPit && !signed），日期金额和服务端翻格都以
     * getUserSignPits 为准——不硬编码第几天给多少，也不拿「每日签到已签」当门禁
     * （实包里手动领时早就签过）。断签补签没有样本，这版只领服务端标出来的今日格。
     */
    private void milestoneSignIfNeeded() {
        if (StringUtil.isEmpty(signActivityId)) {
            runtime("体育乐游记: 登录里程碑没读到 signActivityId（首页 extraData），本轮跳过");
            return;
        }
        SesameSportsRpcCall.Result pits = SesameSportsRpcCall.getUserSignPits(signActivityId);
        if (pits == null || !pits.ok || pits.body() == null) {
            fail("体育登录里程碑", "读里程碑格子", pits, "读不到，本轮跳过里程碑");
            return;
        }
        JSONObject body = pits.body();
        int periodId = toInt(body.optString("periodId"), -1);
        int dateNum = toInt(body.optString("dateNum"), -1);
        int signCount = toInt(body.optString("signCount"), -1);
        JSONArray signPits = body.optJSONArray("signPits");
        JSONObject todayPit = null;
        int ordinal = -1;
        if (signPits != null) {
            for (int i = 0; i < signPits.length(); i++) {
                JSONObject pit = signPits.optJSONObject(i);
                if (pit != null && pit.optBoolean("isTodayPit") && !pit.optBoolean("signed")) {
                    todayPit = pit;
                    ordinal = i + 1;
                    break;
                }
            }
        }
        if (todayPit == null) {
            runtime("体育乐游记: 登录里程碑今日格子已领或没有待领格（signCount=" + signCount
                    + "），本轮跳过");
            return;
        }
        String key = signActivityId + "|" + periodId + "|" + dateNum + "|" + signCount;
        if (milestoneClaimedKeys.contains(key)) {
            runtime("体育乐游记: 登录里程碑 key=" + key + " 本轮已记过，跳过重复记账");
            return;
        }
        if (periodId < 0) {
            fail("体育登录里程碑", "读里程碑格子", pits,
                    "今日格未领但 periodId 读不到，不敢领，本轮跳过");
            return;
        }
        SesameSportsRpcCall.Result claim = SesameSportsRpcCall.milestoneSign(signActivityId, periodId);
        if (claim == null || !claim.ok) {
            fail("体育登录里程碑", "里程碑领取", claim, "领取失败，本轮跳过");
            return;
        }
        JSONObject claimBody = claim.body();
        String grantStatus = claimBody == null ? "" : claimBody.optString("grantStatus");
        if (!"DONE".equals(grantStatus)) {
            fail("体育登录里程碑", "里程碑领取", claim,
                    "回包 grantStatus=" + orQ(grantStatus) + " 不是 DONE，先不记账");
            return;
        }
        int gain = milestonePointsOf(claim, todayPit.optString("title"));
        boolean confirmed = milestoneConfirmed(signActivityId, signCount);
        if (!confirmed) {
            taskLine("体育登录里程碑", "登录里程碑第 " + ordinal + " 格", Log.Bucket.PENDING,
                    "领取回包说成了，但刷新后格子没翻转，收益先不记、下轮再查");
            diagnose("登录里程碑第 " + ordinal + " 格 · 领取后刷新确认",
                    SesameSportsRpcCall.API_GET_SIGN_PITS, "格子没翻转",
                    "sign 回包 grantStatus=DONE，但刷新 getUserSignPits 后今日格仍显示未领",
                    raw(claim), "收益先不记，下轮按服务端状态重查", claim,
                    "periodId=" + periodId + "；signCount=" + signCount,
                    "刷新后今日格已翻转", "今日格仍显示未领");
            return;
        }
        milestoneClaimedKeys.add(key);
        Log.addReward("体力", Math.max(gain, 0));
        resultLine("体育乐游记✅ 登录里程碑第 " + ordinal + " 格领取成功，体力+"
                + (gain > 0 ? gain : "?") + "（服务端实发，periodId=" + periodId + "）");
        Log.reportTask("体育登录里程碑", true);
    }

    /** 里程碑实发体力：先取回包 signBenefit.title，没有就用今日格 title（如 +300），读不到返回 -1。 */
    private static int milestonePointsOf(SesameSportsRpcCall.Result claim, String pitTitle) {
        JSONObject body = claim == null ? null : claim.body();
        JSONObject benefit = body == null ? null : body.optJSONObject("signBenefit");
        String title = benefit == null ? "" : benefit.optString("title");
        if (StringUtil.isEmpty(title)) {
            title = pitTitle == null ? "" : pitTitle;
        }
        if (StringUtil.isEmpty(title)) {
            return -1;
        }
        String digits = title.replaceAll("[^0-9]", "");
        return StringUtil.isEmpty(digits) ? -1 : toInt(digits, -1);
    }

    /** 领取后再读一次格子：今日格已 signed 或 signCount 增长就算翻转。 */
    private boolean milestoneConfirmed(String activityId, int beforeCount) {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.getUserSignPits(activityId);
        if (r == null || !r.ok || r.body() == null) {
            return false;
        }
        JSONObject body = r.body();
        int count = toInt(body.optString("signCount"), -1);
        if (count > beforeCount) {
            return true;
        }
        JSONArray signPits = body.optJSONArray("signPits");
        if (signPits != null) {
            for (int i = 0; i < signPits.length(); i++) {
                JSONObject pit = signPits.optJSONObject(i);
                if (pit != null && pit.optBoolean("isTodayPit") && pit.optBoolean("signed")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 一遍任务中心试过什么：试过几个（决定要不要刷新），点击类哪几个还没定论，
     * 浏览类哪几个 done 上报成功、还等领奖定论。pre/done 回包留着，刷新对不上时
     * 诊断里要有真回包，不能只剩一句「仍没完成」。
     */
    private static final class TaskAttempts {
        int attempted;
        final List<SesameSportsRpcCall.TaskItem> links = new ArrayList<>();
        /** links 里点商品类的 taskId：刷新未翻先记待处理，不直接判失败（2026-12-22） */
        final Set<String> itemClickIds = new HashSet<>();
        final Map<String, SesameSportsRpcCall.Result> linkPre = new HashMap<>();
        final List<SesameSportsRpcCall.TaskItem> browseDone = new ArrayList<>();
        final Map<String, SesameSportsRpcCall.Result> browsePre = new HashMap<>();
        final Map<String, SesameSportsRpcCall.Result> browseDoneResult = new HashMap<>();
        final List<SesameSportsRpcCall.TaskItem> externalBrowse = new ArrayList<>();
        final Map<String, SesameSportsRpcCall.Result> externalPre = new HashMap<>();
        final Map<String, SesameSportsRpcCall.Result> externalRefresh = new HashMap<>();
        final List<SesameSportsRpcCall.TaskItem> playSign = new ArrayList<>();
        final Map<String, SesameSportsRpcCall.Result> playSignResult = new HashMap<>();
    }

    /**
     * 任务中心构成行，只进运行（2026-12-20 体育审计）。以前一遍任务中心在日志里
     * 只有做成的几条和一句「跳过 N 个」，服务端下发几个、能做几个、已领几个全靠
     * 猜，「27 个只做完 8 个」这种账要用户拿界面对。分类互斥、加起来等于总数。
     */
    private void logTaskCenterComposition(List<SesameSportsRpcCall.TaskItem> tasks) {
        int browse = 0, links = 0, itemClicks = 0, backHome = 0, playSign = 0, claimable = 0, claimed = 0;
        int unhandled = 0, offline = 0, settled = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (visitSettledTaskIds.contains(task.taskId)) {
                settled++;
            } else if (task.claimed()) {
                claimed++;
            } else if (task.done()) {
                // 领奖循环不看 online，下线了但已完成的照样会领，构成按同一口径算
                claimable++;
            } else if (!task.online) {
                offline++;
            } else if (task.backHome()) {
                backHome++;
            } else if (task.itemClick()) {
                itemClicks++;
            } else if (task.linkClick()) {
                links++;
            } else if ("BROWSE_PAGE".equals(task.type) || task.browseExternal()) {
                browse++;
            } else if (task.playSign()) {
                playSign++;
            } else {
                unhandled++;
            }
        }
        runtime("体育乐游记: 任务中心构成（活动id=" + taskActivityId + "）：共 " + tasks.size()
                + " 个，能做 " + (browse + links + itemClicks + backHome + playSign) + "（浏览 " + browse
                + "、点击 " + links + "、点商品 " + itemClicks + "、回首页 " + backHome + "、玩玩法 " + playSign
                + "）、已完成待领 " + claimable + "、已领取 " + claimed + "、没接类型 "
                + unhandled + "、未上线 " + offline
                + (settled > 0 ? "、本轮已结算 " + settled : ""));
    }

    /**
     * 任务中心：能做的都做完、做完马上领、没可做的退出。返回结算后体力，取不到 -1。
     *
     * <p>刷新列表按「试过没有」判，不按成功数判（2026-12-20 查到的真 bug）：
     * 点击类只调 preDone、定论要看刷新后的状态，如果一遍只剩点击任务、成功数
     * 还是 0，旧的 {@code completed > 0} 就不刷新，领奖循环拿着旧列表什么都
     * 领不回。试过任何一个就刷新，刷新失败也明说，点击类先记待处理不冒充成功。
     */
    private int supplyByTaskCenter() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.taskModuleInfo(taskActivityId);
        if (r == null || !r.ok) {
            fail("体育任务中心", "体育任务中心（活动id=" + taskActivityId + "）· 拉任务列表", r,
                    "任务中心读不到，本轮靠现有体力");
            return -1;
        }
        List<SesameSportsRpcCall.TaskItem> tasks = SesameSportsRpcCall.parseTasks(r);
        if (tasks.isEmpty()) {
            runtime("体育乐游记: 任务中心没下发任务（活动id=" + taskActivityId
                    + "，接口成功但解析出 0 个；结构不对的话上面还有一行解析记录），靠现有体力");
            Log.reportTask("体育任务中心（暂无任务）", Log.Bucket.SKIPPED);
            return -1;
        }
        logTaskCenterComposition(tasks);
        TaskAttempts attempts = completeBrowsableTasks(tasks);
        boolean refreshedOk = false;
        SesameSportsRpcCall.Result refreshed = null;
        if (attempts.attempted > 0) {
            refreshed = SesameSportsRpcCall.taskModuleInfo(taskActivityId);
            if (refreshed != null && refreshed.ok) {
                tasks = SesameSportsRpcCall.parseTasks(refreshed);
                refreshedOk = true;
            } else if (!attempts.links.isEmpty()) {
                diagnose("体育任务中心刷新（活动id=" + taskActivityId + "）",
                        SesameSportsRpcCall.API_TASK_MODULE,
                        refreshed == null ? "无响应" : refreshed.retCode,
                        "试过任务后刷新列表失败：" + (refreshed == null ? "无响应" : refreshed.brief()),
                        raw(refreshed), "点击类没法确认状态，先记待处理；领奖按旧列表走",
                        refreshed, "taskActivityId=" + taskActivityId,
                        "刷新列表成功确认点击类状态",
                        refreshed == null ? "无响应" : refreshed.brief());
            } else {
                // 纯浏览/回首页时刷新失败以前是哑的：领奖拿着旧列表，浏览任务领不到
                // 还看不出为什么。诊断留给点击类那种没法定论的，这里运行留一行够了
                runtime("体育乐游记: 试过任务后刷新列表失败（"
                        + (refreshed == null ? "无响应" : refreshed.brief())
                        + "），领奖按旧列表走，浏览类 done 成功的这遍没法确认到可领状态");
            }
        }
        settleLinkTasks(attempts, tasks, refreshedOk);
        int gotPoints = 0;
        int claimable = 0;
        // 领奖碰过哪几个：浏览类 done 成功但没进这个集合的，循环后逐个收口，
        // 不能让它们既没成功行也没失败行、只在计数里留一个说不清的数
        Set<String> claimTouched = new HashSet<>();
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (task.claimed() || !task.done() || visitSettledTaskIds.contains(task.taskId)) {
                // 回首页结算发过的别再 grant：结算表就是它的到账凭证，再领是重复调用
                continue;
            }
            claimable++;
            claimTouched.add(task.taskId);
            String key = countKeyOf(task.taskId);
            String label = taskLabel(task);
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
                // 一条最终行：浏览/点击在前面都没出过专项成功行，成败和实发都在这里定论
                if (p <= 0 && k <= 0) {
                    resultLine("体育乐游记✅ 任务" + label
                            + "grant 接口说成了，但回包里没读到实发数（pointNum="
                            + (p < 0 ? "没读到" : p) + "、kabiNum=" + (k < 0 ? "没读到" : k)
                            + "），收益先不记、余额靠结算校准");
                    sampleRaw("任务" + label + " grant 实发读不到", raw(claim));
                } else {
                    resultLine("体育乐游记✅ 任务" + label + "完成，奖励已领："
                            + (p > 0 ? "体力+" + p : "")
                            + (k > 0 ? (p > 0 ? "、" : "") + "卡币+" + k : "")
                            + "（服务端实发）");
                }
                Log.reportTask(key, true);
                TimeUtil.sleep(1500L);
            } else if (SesameSportsRpcCall.isAlreadyClaimed(claim)) {
                // 服务端说已领过就是这条成了，记跳过同样会洗掉刚做完的成功；
                // 以前这条是哑的，计数里多一个成功、日志里找不到是谁
                resultLine("体育乐游记✅ 任务" + label + "服务端说这份已经领过了（"
                        + (claim == null ? "无响应" : claim.brief()) + "），记完成、不重复记收益");
                Log.reportTask(key, true);
            } else {
                fail(key, "任务" + label + " · grant 领奖", claim, "领奖失败，别的任务照常");
            }
        }
        settleBrowseTasks(attempts, tasks, refreshedOk, claimTouched);
        settleExternalBrowseTasks(attempts, tasks, refreshedOk, claimTouched);
        settlePlaySignTasks(attempts, tasks, refreshedOk, claimTouched);
        if (attempts.attempted == 0 && claimable == 0) {
            runtime("体育乐游记: 任务中心这遍没什么可做、也没什么可领（活动id="
                    + taskActivityId + "），不查结算余额");
            return -1;
        }
        // 回首页结算是直接入账、不进可领列表，grant 的也一样；最后以服务端余额为准
        int settled = refreshPointsAgain("任务中心后");
        if (settled >= 0) {
            return settled;
        }
        // 校准失败才兜底：points 里已经加了回首页实发，这里只补 grant 的，别双加
        return points >= 0 ? points + gotPoints : -1;
    }

    /**
     * 浏览类 done 上报成功、领奖却没碰到的收口（2026-12-20 体育审计）。
     * done 成功以前当场就打专项成功行，奖励领没领到是后面另一条线，两条对不上
     * 时假成功就这么来的；现在 done 只进运行日志，定论等领奖。领奖没碰到只有
     * 几种可能，每种都得有自己的最终行和桶：
     * <ul>
     *   <li>列表没刷新成：旧列表里它还写着未完成，领奖自然跳过。done 是服务端
     *       点过头的，记待处理不记失败，下一轮刷新到了再领；</li>
     *   <li>刷新后仍没完成：done 说成功、列表说没有，两边打架。记失败带诊断，
     *       preDone 和 done 的真回包都进诊断材料；</li>
     *   <li>刷新列表里找不到它：可能完成了被移出列表，也可能服务端换了下发，
     *       证据不够判成败，记待处理并把这话写明；</li>
     *   <li>刷新后已是已领取：这份不是本轮 grant 领的，记完成、不重复记收益。</li>
     * </ul>
     */
    private void settleBrowseTasks(TaskAttempts attempts,
                                   List<SesameSportsRpcCall.TaskItem> tasks, boolean refreshedOk,
                                   Set<String> claimTouched) {
        for (SesameSportsRpcCall.TaskItem browse : attempts.browseDone) {
            if (claimTouched.contains(browse.taskId)
                    || visitSettledTaskIds.contains(browse.taskId)) {
                continue; // 领奖或回首页结算已经给了它最终行
            }
            String key = countKeyOf(browse.taskId);
            String label = taskLabel(browse);
            if (!refreshedOk) {
                resultLine("体育乐游记: 任务" + label
                        + "done 上报成功，但列表没刷新成，没确认到可领状态、奖励还没领，下一轮再查");
                Log.reportTask(key, Log.Bucket.PENDING);
                continue;
            }
            SesameSportsRpcCall.TaskItem now = null;
            for (SesameSportsRpcCall.TaskItem t : tasks) {
                if (t.taskId.equals(browse.taskId)) {
                    now = t;
                    break;
                }
            }
            if (now == null) {
                resultLine("体育乐游记: 任务" + label
                        + "done 上报成功，但刷新列表里找不到它了（可能完成了被移出，"
                        + "也可能服务端换了下发），先记待处理、奖励没确认");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else if (now.claimed()) {
                resultLine("体育乐游记✅ 任务" + label
                        + "已完成，刷新后服务端已是已领取（这份不是本轮 grant 领的，不重复记收益）");
                Log.reportTask(key, true);
            } else if (now.done()) {
                // 完成又没被领奖碰到，只剩领奖前被别的结算带走这类边角；真撞到就留行
                resultLine("体育乐游记: 任务" + label
                        + "刷新后已完成待领，但这遍领奖没碰到它，记待处理、下一轮再领");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else {
                resultLine("体育乐游记⚠️ 任务" + label
                        + "done 上报说成功，刷新后仍没完成（status=" + now.status + "，完成 "
                        + now.finishCount + "/" + now.goalFinishCount + "），不记完成");
                Log.reportTask(key, false);
                SesameSportsRpcCall.Result done = attempts.browseDoneResult.get(browse.taskId);
                diagnose("任务" + label + " · done 上报后刷新确认",
                        SesameSportsRpcCall.API_TASK_DONE,
                        done == null ? "无响应" : done.retCode,
                        "done 回成功，但刷新后的任务中心仍是 status=" + now.status
                                + "、完成 " + now.finishCount + "/" + now.goalFinishCount,
                        "preDone " + raw(attempts.browsePre.get(browse.taskId))
                                + "\ndone " + raw(done),
                        "不记完成、不记收益，别的任务照常", done,
                        "taskId=" + browse.taskId + "；type=" + browse.type,
                        "刷新后任务已完成待领",
                        "status=" + now.status + "、完成 " + now.finishCount + "/" + now.goalFinishCount);
            }
        }
    }

    /**
     * 外部浏览的收口：带标记刷新只为触发结算，翻没翻看统一刷新后的列表。
     * 领奖碰到的交给领奖循环定论；没碰到的按刷新结果分情况记最终行，诊断里带
     * preDone 和带标记刷新的真回包，不拿 preDone 的 SUCCESS 冒充成功。
     */
    private void settleExternalBrowseTasks(TaskAttempts attempts,
                                           List<SesameSportsRpcCall.TaskItem> tasks, boolean refreshedOk,
                                           Set<String> claimTouched) {
        for (SesameSportsRpcCall.TaskItem browse : attempts.externalBrowse) {
            if (claimTouched.contains(browse.taskId)
                    || visitSettledTaskIds.contains(browse.taskId)) {
                continue; // 领奖或回首页结算已经给了它最终行
            }
            String key = countKeyOf(browse.taskId);
            String label = taskLabel(browse);
            if (!refreshedOk) {
                resultLine("体育乐游记: 任务" + label
                        + "外部浏览已登记，但列表没刷新成，没法确认翻没翻、奖励还没领，下一轮再查");
                Log.reportTask(key, Log.Bucket.PENDING);
                continue;
            }
            SesameSportsRpcCall.TaskItem now = null;
            for (SesameSportsRpcCall.TaskItem t : tasks) {
                if (t.taskId.equals(browse.taskId)) {
                    now = t;
                    break;
                }
            }
            String diag = "preDone " + raw(attempts.externalPre.get(browse.taskId))
                    + "\n带标记刷新 " + raw(attempts.externalRefresh.get(browse.taskId));
            if (now == null) {
                resultLine("体育乐游记: 任务" + label
                        + "外部浏览已登记，但刷新列表里找不到它了，先记待处理、奖励没确认");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else if (now.claimed()) {
                resultLine("体育乐游记✅ 任务" + label
                        + "已完成，刷新后服务端已是已领取（这份不是本轮 grant 领的，不重复记收益）");
                Log.reportTask(key, true);
            } else if (now.done()) {
                resultLine("体育乐游记: 任务" + label
                        + "刷新后已完成待领，但这遍领奖没碰到它，记待处理、下一轮再领");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else {
                resultLine("体育乐游记⚠️ 任务" + label
                        + "外部浏览登记后带标记刷新仍没完成（status=" + now.status
                        + "，完成 " + now.finishCount + "/" + now.goalFinishCount + "），不记完成");
                Log.reportTask(key, false);
                SesameSportsRpcCall.Result refresh = attempts.externalRefresh.get(browse.taskId);
                diagnose("任务" + label + " · 外部浏览带标记刷新后确认",
                        SesameSportsRpcCall.API_TASK_MODULE,
                        refresh == null ? "无响应" : refresh.retCode,
                        "带标记刷新后任务中心仍是 status=" + now.status
                                + "、完成 " + now.finishCount + "/" + now.goalFinishCount,
                        diag, "不记完成、不记收益，别的任务照常", refresh,
                        "taskId=" + browse.taskId + "；type=" + browse.type,
                        "带标记刷新后任务已完成待领",
                        "status=" + now.status + "、完成 " + now.finishCount + "/" + now.goalFinishCount);
            }
        }
    }

    /**
     * 挖矿/开蚌的收口：签到回 SUCCESS 不算数，翻没翻看统一刷新后的列表。
     * 领奖碰到的交给领奖循环定论；没碰到的按刷新结果分情况记最终行，诊断里带
     * 签到的真回包，不拿签到的 SUCCESS 冒充成功。
     */
    private void settlePlaySignTasks(TaskAttempts attempts,
                                     List<SesameSportsRpcCall.TaskItem> tasks, boolean refreshedOk,
                                     Set<String> claimTouched) {
        for (SesameSportsRpcCall.TaskItem play : attempts.playSign) {
            if (claimTouched.contains(play.taskId)
                    || visitSettledTaskIds.contains(play.taskId)) {
                continue; // 领奖或回首页结算已经给了它最终行
            }
            String key = countKeyOf(play.taskId);
            String label = taskLabel(play);
            if (!refreshedOk) {
                resultLine("体育乐游记: 任务" + label
                        + "玩法签到已做，但列表没刷新成，没法确认翻没翻、奖励还没领，下一轮再查");
                Log.reportTask(key, Log.Bucket.PENDING);
                continue;
            }
            SesameSportsRpcCall.TaskItem now = null;
            for (SesameSportsRpcCall.TaskItem t : tasks) {
                if (t.taskId.equals(play.taskId)) {
                    now = t;
                    break;
                }
            }
            SesameSportsRpcCall.Result sign = attempts.playSignResult.get(play.taskId);
            String api = play.miningPlay()
                    ? SesameSportsRpcCall.API_MINING_SIGN : SesameSportsRpcCall.API_CLAM_SIGN;
            if (now == null) {
                resultLine("体育乐游记: 任务" + label
                        + "玩法签到已做，但刷新列表里找不到它了，先记待处理、奖励没确认");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else if (now.claimed()) {
                resultLine("体育乐游记✅ 任务" + label
                        + "已完成，刷新后服务端已是已领取（这份不是本轮 grant 领的，不重复记收益）");
                Log.reportTask(key, true);
            } else if (now.done()) {
                resultLine("体育乐游记: 任务" + label
                        + "刷新后已完成待领，但这遍领奖没碰到它，记待处理、下一轮再领");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else {
                resultLine("体育乐游记⚠️ 任务" + label
                        + "玩法签到后刷新仍没完成（status=" + now.status
                        + "，完成 " + now.finishCount + "/" + now.goalFinishCount + "），不记完成");
                Log.reportTask(key, false);
                diagnose("任务" + label + " · 玩法签到后刷新确认",
                        api, sign == null ? "无响应" : sign.retCode,
                        "签到后任务中心仍是 status=" + now.status
                                + "、完成 " + now.finishCount + "/" + now.goalFinishCount,
                        "签到 " + raw(sign), "不记完成、不记收益，别的任务照常", sign,
                        "taskId=" + play.taskId + "；type=" + play.type,
                        "签到后任务已完成待领",
                        "status=" + now.status + "、完成 " + now.finishCount + "/" + now.goalFinishCount);
            }
        }
    }

    /**
     * 点击类的定论：preDone 的 SUCCESS 不算数，刷新后状态说了算。
     * 已完成待领取的留给领奖循环定论（grant 成败就是最终结果），已是已领取的
     * 直接记成功，刷新后还没完成的记失败带诊断；列表没刷新成就记待处理。
     */
    private void settleLinkTasks(TaskAttempts attempts,
                                 List<SesameSportsRpcCall.TaskItem> tasks, boolean refreshedOk) {
        for (SesameSportsRpcCall.TaskItem link : attempts.links) {
            String key = countKeyOf(link.taskId);
            String label = taskLabel(link);
            if (!refreshedOk) {
                resultLine("体育乐游记: 点击任务" + label
                        + "登记了，但列表没刷新成，还没确认完成");
                Log.reportTask(key, Log.Bucket.PENDING);
                continue;
            }
            SesameSportsRpcCall.TaskItem now = null;
            for (SesameSportsRpcCall.TaskItem t : tasks) {
                if (t.taskId.equals(link.taskId)) {
                    now = t;
                    break;
                }
            }
            if (now != null && now.claimed()) {
                resultLine("体育乐游记✅ 点击任务" + label + "已完成，服务端已是已领取");
                Log.reportTask(key, true);
            } else if (now != null && now.done()) {
                // 完成已确认，成败和收益等紧接着的 grant 一起定论，不先报一个成功再被领奖失败覆盖出歧义
                continue;
            } else if (attempts.itemClickIds.contains(link.taskId)) {
                // 点商品服务端异步计数：刷新未翻先记待处理，下一遍再确认，不直接判失败
                resultLine("点击任务" + label + "待处理：点完刷新仍没翻状态，下一遍再确认");
                Log.reportTask(key, Log.Bucket.PENDING);
            } else {
                SesameSportsRpcCall.Result pre = attempts.linkPre.get(link.taskId);
                resultLine("体育乐游记⚠️ 点击任务" + label + "登记后刷新仍没完成"
                        + (now == null ? "（刷新列表里找不到它了）"
                                : "（status=" + now.status + "，完成 "
                                        + now.finishCount + "/" + now.goalFinishCount + "）"));
                Log.reportTask(key, false);
                diagnose("点击任务" + label + " · preDone 登记后刷新确认",
                        SesameSportsRpcCall.API_TASK_PRE_DONE,
                        pre == null ? "无响应" : pre.retCode,
                        "点击任务" + label + "preDone="
                                + (pre == null ? "无响应" : pre.brief())
                                + "，刷新后仍未完成",
                        raw(pre), "不记完成、不记收益，别的任务照常", pre,
                        "taskId=" + link.taskId + "；type=" + link.type,
                        "登记后刷新任务已完成",
                        now == null ? "刷新列表里找不到它" : "status=" + now.status);
            }
        }
    }

    /** 计数键：回首页任务沿用第一次见到它时定下的键，其余就是任务中心键。 */
    private String countKeyOf(String taskId) {
        String key = backHomeCountKeys.get(taskId);
        return key == null ? "体育任务::" + taskId : key;
    }

    /**
     * 自动完成浏览/点击/回首页类任务，三类打法不一样（2026-12-20 天天3实包）：
     *
     * <ul>
     *   <li>回首页走共用的 {@link #backHomeTask}，完成只看结算表；</li>
     *   <li>点击类只 preDone，不调 done、不等浏览秒数——实包里六个点击任务
     *       preDone 后就已经 status 1，调 done 全回 NOT_SUPPORT_CURRENT_REQUEST，
     *       白等秒数还刷六条假诊断。定论留给刷新后的状态和 grant；</li>
     *   <li>浏览类才是 preDone → 等浏览秒数 → done。done 成功也先不打成功行，
     *       定论和点击类一样等刷新加 grant（{@link #settleBrowseTasks} 兜没被
     *       领奖碰到的），收益只记 grant 实发。</li>
     * </ul>
     */
    private TaskAttempts completeBrowsableTasks(List<SesameSportsRpcCall.TaskItem> tasks) {
        TaskAttempts attempts = new TaskAttempts();
        // 本遍新交代的跳过，按原因分组；撞上限没试的攒名单。计数照旧每遍都报，
        // 日志只出新见到的（skipLoggedKeys），补体力再扫不重复刷
        Map<String, List<SesameSportsRpcCall.TaskItem>> skippedByReason = new LinkedHashMap<>();
        List<SesameSportsRpcCall.TaskItem> capped = new ArrayList<>();
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            knownTaskTitles.put(task.taskId, task.title);
            knownTaskTypes.put(task.taskId, task.type);
        }
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (visitSettledTaskIds.contains(task.taskId)) {
                // 早先的回首页结算顺带发过它，旧列表还写着未完成；已记成功和收益，别再试
                continue;
            }
            if (!task.autoCompletable()) {
                // 只报真做不了的。已完成/已领取的不报跳过——补体力第二遍扫到它们时，
                // 同键覆盖会把第一遍的成功洗成跳过，计数就假了（第三批自审抓到）
                if (task.online && !task.done() && !task.claimed()) {
                    Log.reportTask(countKeyOf(task.taskId), Log.Bucket.SKIPPED);
                    String reason = skipReason(task.type);
                    if (skipLoggedKeys.add(taskActivityId + "|" + task.taskId + "|" + reason)) {
                        skippedByReason.computeIfAbsent(reason, r -> new ArrayList<>()).add(task);
                    }
                }
                continue;
            }
            if (attempts.attempted >= MAX_TASK_ATTEMPTS) {
                Log.reportTask(countKeyOf(task.taskId), Log.Bucket.PENDING);
                capped.add(task);
                continue;
            }
            attempts.attempted++;
            if (task.backHome()) {
                rememberTask(task.taskId, task.title, "体育任务::" + task.taskId);
                BackHomeResult back = backHomeTask(task.taskId, task.title, task.type,
                        SesameSportsRpcCall.CHN, "任务");
                if (points >= 0) {
                    points += back.pointsGain;
                }
            } else if (task.itemClick()) {
                // 点商品类：preDone 登记 → getAds 拿列表 → 逐条 report.click。
                // 全程纯 Mtop 主动调，不加载商品页、不产生用户可见页面变化（2026-12-21 实包验证）。
                // 点满后服务端自动把 finishCount/goalFinishCount 翻到完成，定论和领奖走通用刷新+grant。
                SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
                int need = task.needClickItemNum > 0 ? task.needClickItemNum : 5;
                int left = need - task.hasClickItemNum;
                if (left <= 0) {
                    left = need;
                }
                SesameSportsRpcCall.Result ads = SesameSportsRpcCall.goodsAds(1, Math.max(need, 10));
                List<SesameSportsRpcCall.ItemAd> items = SesameSportsRpcCall.parseGoodsAds(ads);
                int clicked = 0;
                for (SesameSportsRpcCall.ItemAd ad : items) {
                    if (clicked >= left) {
                        break;
                    }
                    // 服务端按 strItemId 去重计数，重复点已点过的商品不会推进 hasClickItemNum。
                    if (task.clickedItemIds.contains(ad.strItemId)) {
                        continue;
                    }
                    SesameSportsRpcCall.Result click = SesameSportsRpcCall.reportItemClick(ad, task.taskId);
                    if (click != null && click.ok) {
                        clicked++;
                    }
                    // 点击间隔 500–1200ms 随机（2026-12-22 用户定）：点太快服务端计数跟不上
                    TimeUtil.sleep(500L + java.util.concurrent.ThreadLocalRandom.current().nextInt(701));
                }
                // 点完等 1500ms 再走统一刷新：服务端异步翻状态，立刻刷新会假失败
                TimeUtil.sleep(1500L);
                attempts.links.add(task);
                attempts.itemClickIds.add(task.taskId);
                attempts.linkPre.put(task.taskId, pre);
                runtime("体育乐游记: 点商品任务" + taskLabel(task)
                        + "登记" + (pre == null ? "无响应" : pre.ok ? "成功" : "失败（" + pre.brief() + "）")
                        + "，拿列表" + items.size() + "条，点了" + clicked + "/" + left
                        + "个，等刷新列表确认后领奖定论");
            } else if (task.linkClick()) {
                SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
                attempts.links.add(task);
                attempts.linkPre.put(task.taskId, pre);
                // 这里不定论：刷新后的状态和 grant 才算数，preDone 失败也等刷新一起说清。
                // 运行日志留过程行，不然一遍里调了几个点击、登记回什么全是空白
                runtime("体育乐游记: 点击任务" + taskLabel(task) + "preDone 登记"
                        + (pre == null ? "无响应" : pre.ok ? "成功" : "失败（" + pre.brief() + "）")
                        + "，等刷新列表确认后定论");
            } else if (task.browseExternal()) {
                // 外部浏览没有 done 接口：preDone 登记、等够秒数，刷新带自己的 taskId 才翻状态。
                // 带标记刷新只为触发结算，返回的整体列表丢弃；落库持久，后面的统一刷新能读到。
                SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
                TimeUtil.sleep(task.browseExternalWaitMs());
                SesameSportsRpcCall.Result refresh = SesameSportsRpcCall.taskModuleInfo(taskActivityId, task.taskId);
                attempts.externalBrowse.add(task);
                attempts.externalPre.put(task.taskId, pre);
                attempts.externalRefresh.put(task.taskId, refresh);
                runtime("体育乐游记: 任务" + taskLabel(task)
                        + "外部浏览已登记，带标记刷新"
                        + (refresh == null ? "无响应" : refresh.ok ? "成功" : "失败（" + refresh.brief() + "）")
                        + "，等统一刷新确认后领奖定论");
            } else if (task.playSign()) {
                // 挖矿/开蚌：完成是玩法页签到在服务端回写的，preDone/done 都不翻它。
                // 只调对应签到，下一遍统一刷新读 status，领奖走通用 grant 循环。
                SesameSportsRpcCall.Result sign = task.miningPlay()
                        ? SesameSportsRpcCall.miningSign() : SesameSportsRpcCall.clamSign();
                attempts.playSign.add(task);
                attempts.playSignResult.put(task.taskId, sign);
                runtime("体育乐游记: 任务" + taskLabel(task) + "玩法签到"
                        + (sign == null ? "无响应" : sign.ok ? "成功" : "失败（" + sign.brief() + "）")
                        + "，等统一刷新确认后领奖定论");
            } else {
                // preDone 的回包不作判据（原打法就是这样），但留着：done 失败或刷新
                // 对不上时，诊断里要有两步的真回包，不能只剩 done 一句
                SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
                TimeUtil.sleep(task.browseWaitMs());
                SesameSportsRpcCall.Result done = SesameSportsRpcCall.doneTask(task.taskId);
                if (done != null && done.ok) {
                    // 不打专项成功行、不先报成功：奖励领没领到还不知道，专项只出
                    // 领奖那一条最终行（没被领奖碰到的由 settleBrowseTasks 收口）
                    attempts.browseDone.add(task);
                    attempts.browsePre.put(task.taskId, pre);
                    attempts.browseDoneResult.put(task.taskId, done);
                    runtime("体育乐游记: 任务" + taskLabel(task)
                            + "done 上报成功，等刷新列表确认后领奖定论");
                } else {
                    String label = taskLabel(task);
                    fail(countKeyOf(task.taskId), "任务" + label + " · done 上报", done,
                            "这个任务没做成，别的照常",
                            "preDone " + raw(pre) + "\ndone " + raw(done));
                }
            }
            TimeUtil.sleep(700L);
        }
        // 跳过按原因出专项汇总，名单只进运行：专项看「16 个外部浏览没接上」够了，
        // 逐个标题和 taskId 是排查时才翻的，塞进专项会把结果行淹掉
        for (Map.Entry<String, List<SesameSportsRpcCall.TaskItem>> e : skippedByReason.entrySet()) {
            resultLine("任务跳过 " + e.getValue().size() + " 个：" + e.getKey()
                    + "（名单见运行日志）");
            runtime("跳过名单（" + e.getKey() + "，共 " + e.getValue().size()
                    + " 个，活动id=" + taskActivityId + "）：" + taskLabels(e.getValue()));
        }
        if (!capped.isEmpty()) {
            resultLine("任务待处理 " + capped.size() + " 个：撞到本遍防死循环上限 "
                    + MAX_TASK_ATTEMPTS + " 个，这遍没试，下一遍再说（名单见运行日志）");
            runtime("待处理名单（撞上限，共 " + capped.size() + " 个）："
                    + taskLabels(capped));
        }
        return attempts;
    }

    /** 任务标签：「标题」（人话类型 TYPE，taskId=…）。所有任务行和诊断阶段共用这一份。 */
    private static String taskLabel(SesameSportsRpcCall.TaskItem task) {
        return taskLabel(task.title, task.type, task.taskId);
    }

    private static String taskLabel(String title, String type, String taskId) {
        return "「" + (StringUtil.isEmpty(title) ? "没读到标题" : title) + "」（"
                + taskTypeText(type) + " " + (StringUtil.isEmpty(type) ? "类型为空" : type)
                + "，taskId=" + (StringUtil.isEmpty(taskId) ? "?" : taskId) + "）";
    }

    private static String taskLabels(List<SesameSportsRpcCall.TaskItem> tasks) {
        StringBuilder sb = new StringBuilder();
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append(taskLabel(task));
        }
        return sb.toString();
    }

    private static String taskTypeText(String type) {
        switch (type == null ? "" : type) {
            case "BROWSE_PAGE":
                return "浏览类";
            case "LINK_CLICK":
                return "点击类";
            case "MINI_APP_INDEX_VISIT":
                return "回首页类";
            case "BROWSE_EXTERNAL_PAGE":
                return "外部浏览类";
            case "MINING_PLAY":
                return "挖矿类";
            case "CLAM_PLAY":
                return "开蚌类";
            case "ITEM_CLICK_TASK":
            case "ITEM_CLICK":
                return "点商品/购物车类";
            default:
                return "其他类型";
        }
    }

    /**
     * 没接类型的跳过原因（2026-12-20 查实后定的说法）。外部浏览已接上带 backwardTaskId
     * 的刷新结算，不会被跳过；保留这个分支只是万一类型放行被回退时文案不说「做不了」；
     * 点商品/购物车是打法还没验证；其余老实说没接并印原始类型，新类型一眼能认。
     */
    private static String skipReason(String type) {
        switch (type == null ? "" : type) {
            case "ITEM_CLICK_TASK":
            case "ITEM_CLICK":
                return "点商品/购物车类还没验证自动打法，本版不做";
            case "BROWSE_EXTERNAL_PAGE":
                return "外部浏览类（带 backwardTaskId 结算已接上）";
            case "MINING_PLAY":
            case "CLAM_PLAY":
                return "玩玩法类（玩法页签到回写已接上）";
            default:
                return "其他没接类型（" + (StringUtil.isEmpty(type) ? "类型为空" : type) + "）";
        }
    }

    /** 过程判断只进运行日志，带完整面包屑（日志规范第 7 条）；专项只留结果。 */
    private static void runtime(String text) {
        String crumb = Log.breadcrumb();
        Log.record((crumb.isEmpty() ? "" : crumb + " › ") + cleanLogText(text));
    }

    private int refreshPointsAgain(String why) {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.refreshPoints();
        if (r != null && r.ok) {
            int p = pointsOf(r.body());
            int u = unitOf(r.body());
            if (u > 0) {
                unit = u;
            }
            if (p >= 0) {
                runtime("体育乐游记: " + why + "结算 体力=" + p);
                return p;
            }
            runtime("体育乐游记: " + why + "结算接口成功，但回包里没读到体力余额（键名 "
                    + keysOf(r.body()) + "），调用方按本地账兜底");
            return -1;
        }
        runtime("体育乐游记: " + why + "结算没拿到体力余额（"
                + (r == null ? "无响应" : r.brief()) + "），调用方按本地账兜底");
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
        resultLine("体育乐游记: 刮刮乐资格 " + finished + "/" + total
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
        if (!canPlay) {
            // 没开通或停滞档不调帮遛接口：assistpopinfo 在未开通下回什么、会不会顺手
            // 建档都没实包，设置页那边一直挡着，任务轮次不能绕过去。对象可以先直接
            // 保存，开通后的下一轮自然认名字、自动帮遛
            Log.configItemSkipped("自动帮遛好友", "sportsAutoAssist",
                    "这个账号还没开通或不在可前进状态（状态="
                            + (StringUtil.isEmpty(playState) ? "?" : playState)
                            + (StringUtil.isEmpty(nodeState) ? "" : "/" + nodeState)
                            + "），先不调帮遛接口；对象存着，开通后下一轮自动认名字帮遛");
            return;
        }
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
            resultLine("体育乐游记: 单选启用的帮遛对象是本人邀请码，跳过");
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
            resultLine("体育乐游记: 帮遛预览「" + who + "」这次没有体力，跳过");
            Log.reportTask("帮遛::" + target.id, Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.assistFriend(target.code);
        SportsStore.AssistRuntime old = SportsStore.assistRuntime(cfg.userId, target.id);
        if (r != null && r.ok) {
            SportsStore.saveAssistRuntime(cfg.userId, target.id, new SportsStore.AssistRuntime(
                    StringUtil.isEmpty(old.firstAssistedDate) ? today() : old.firstAssistedDate,
                    today(), who, -1, ""));
            resultLine("体育乐游记: 已帮遛「" + who + "」，好友体力+" + pts + "（确认回包无数字，以预览为准）");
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
            resultLine("体育乐游记: 帮遛被服务端拒了——你正在帮「"
                    + (StringUtil.isEmpty(name) ? who : name) + "」遛狗"
                    + (days >= 0 ? "，帮遛关系还剩 " + days + " 天" : "")
                    + "。没到期切换对象服务端不认，本轮停手");
            Log.reportTask("帮遛::" + target.id, Log.Bucket.SKIPPED);
            return;
        }
        // 原始返回不进日志：帮遛回包可能回显邀请码，脱敏名单里没有 shareCode 这个键
        resultLine("体育乐游记⚠️ 帮遛失败：" + (r == null ? "无响应" : r.brief())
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
            resultLine("体育乐游记: 奖励余额是 0，没什么可提");
            Log.reportTask("提现奖励余额（余额为零）", Log.Bucket.SKIPPED);
            return;
        }
        if (cfg.withdrawMinFen > 0 && fen < cfg.withdrawMinFen) {
            resultLine("体育乐游记: 奖励余额 " + yuanText(fen) + "，没到设置的 "
                    + yuanText(cfg.withdrawMinFen) + "，攒着");
            Log.reportTask("提现奖励余额（没到设置金额）", Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.withdrawBalance(fen);
        JSONObject rb = r == null ? null : r.body();
        if (r != null && r.ok && rb != null && rb.optBoolean("result", false)) {
            Status.flagToday(FLAG_WITHDRAWN, cfg.userId);
            resultLine("体育乐游记: 已提现奖励余额 " + yuanText(fen)
                    + " 到支付宝余额（今天这一笔用掉了，一天只能提现一次）");
            // 提现不是新收益（解锁时已按现金分计过），只记任务不记收益
            Log.reportTask("提现奖励余额", true);
        } else if (r != null && (r.retText.contains("每天只能够提现")
                || r.failReason.contains("每天只能够提现") || r.retText.contains("41809")
                || r.retCode.contains("41809") || r.failReason.contains("41809"))) {
            Status.flagToday(FLAG_WITHDRAW_DAILY_LIMIT, cfg.userId);
            resultLine("体育乐游记: 服务端按每日一笔拒了（41809，今天那一笔多半手动提过），"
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
            } else {
                // 校准类调用不单独记失败（计数不该被校准弄脏），但不能哑：余额对不上时
                // 得看得出是哪次校准没拉到、后面是按本地账走的
                runtime("体育乐游记: 首页刷新没拉到（校准类调用，没单独记失败："
                        + (r == null ? "无响应" : r.brief()) + "），按本地状态接着走");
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
            JSONObject extraData = playing.optJSONObject("extraData");
            if (extraData != null) {
                String signActId = extraData.optString("signActivityId");
                if (!StringUtil.isEmpty(signActId)) {
                    signActivityId = signActId;
                }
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
        int u = unitOf(body);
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
            } else {
                runtime("体育乐游记: 城市列表" + (r == null ? "无响应"
                        : "接口成功但没有 result 数组（键名 " + keysOf(r.body()) + "）")
                        + "，先拿首页当前城兜底");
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
        fail(key, key, r, decision, null);
    }

    /**
     * 计数键和诊断阶段分开：键要稳定唯一（体育任务::12345），阶段要人认得
     * （任务「…」（浏览类 BROWSE_PAGE，taskId=12345） · done 上报）。框架拿阶段
     * 拼运行摘要、也拿它进去重键，旧法两样都用计数键，摘要里看不出哪个任务，
     * 同接口同文案的第二个任务还会被去重合并掉。
     */
    private void fail(String key, String stage, SesameSportsRpcCall.Result r, String decision) {
        fail(key, stage, r, decision, null);
    }

    /** @param rawText 非空时用它当诊断材料（多步链把 preDone 和 done 的回包一起给） */
    private void fail(String key, String stage, SesameSportsRpcCall.Result r, String decision,
                      String rawText) {
        String message = r == null ? "无响应（授权 token 不可用）" : r.brief();
        // 失败最终行进专项（双写运行）；诊断摘要另在运行、完整材料在异常，同编号对应
        taskLine(key, stage, Log.Bucket.FAILED, message + "；" + decision);
        diagnose(stage, r == null ? "体育接口" : r.api, r == null ? "无响应" : r.retCode,
                message, rawText == null ? raw(r) : rawText, decision, r,
                "任务键=" + key + "；阶段=" + stage,
                "接口成功并确认结果", message);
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

    /**
     * 体力余额，两种形态都认：index 是 userPointsInfo.points，refreshPoints 是
     * 平铺的 {"points":22000,"singleConsumePoints":2000}（2026-12-20 天天3实包，
     * 12-15 抓包其实也一直是平铺）。旧代码只认嵌套，三次结算全回 -1，起始体力
     * 和收益对账一起假，纯靠前进回包扣前余额和每 5 步校准兜着没出事。
     */
    private static int pointsOf(JSONObject body) {
        if (body == null) {
            return -1;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        int nested = info == null ? -1 : toInt(info.optString("points"), -1);
        return nested >= 0 ? nested : toInt(body.optString("points"), -1);
    }

    /** 每步最多扣多少，和 pointsOf 同样两种形态都认。读不到 0，调用方保持原值。 */
    private static int unitOf(JSONObject body) {
        if (body == null) {
            return 0;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        int nested = info == null ? 0 : toInt(info.optString("singleConsumePoints"), 0);
        return nested > 0 ? nested : toInt(body.optString("singleConsumePoints"), 0);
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
