package io.github.aw1y2z.sesame.model.task.magicbox;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 体育游乐记（alisports「dog」活动）自动任务。
 * <p>原样移植自 F（Sesame-F）{@code model/task/sesameSports/SesameSports.java}，
 * 任务自动完成部分取自 Lovesky 1.5.38（与 F 全量 diff 过，只差 completeBrowsableTasks、
 * APPLET_HOME 路由、INITIALIZE 提示与领奖估算回落）。字段本体在 {@link MagicBox}，
 * 本类只拿 6 个开关值跑一轮；{@code check()} 的仅收能量门由 MagicBox 统一管。
 *
 * <p>与上一轮芝麻粒游乐记（芝麻狗）的关键差异（F 注释）：
 * <ol>
 *   <li>接口前缀从 {@code mtop.alisports.play.sesamedog.*} 换成 {@code mtop.alisports.play.dog.common.*}；</li>
 *   <li>前进消耗的是**体力**（抓包：singleConsumePoints=2000，每次前进 forwardPoints=2000），
 *       体力由活动任务中心的任务发放（benefitHSFAddress=1.0.0-DOG_POINT）；</li>
 *   <li>因此本任务按用户要求先「领体力」再跑：跑前调 {@code dog.common.refreshPoints} 做一次
 *       刷新/结算（抓包里活动页点体力条就是这个接口），再只读盘点任务中心的任务与可领体力；</li>
 *   <li>新增前置判断 {@code dog.common.obtainPlayState}，只有 PLAYING 才前进。</li>
 * </ol>
 *
 * <p>线程约定：由 ModelTask 的任务线程调用，内部全是阻塞式 MTOP 调用。
 */
public class SesameSports {

    private static final String TAG = SesameSports.class.getSimpleName();

    private static final String FLAG_DEBUG_FILE = "sesame_sports_debug.log";
    /** 每前进 N 次拉一次 index，校准体力余额并判断该城市是否走完（省请求） */
    private static final int CALIBRATE_EVERY = 5;
    private static final long SWITCH_INTERVAL_MS = 800L;
    /** 前进之间的随机间隔，放慢避免风控 */
    private static final long FORWARD_INTERVAL_MIN_MS = 1200L;
    private static final long FORWARD_INTERVAL_MAX_MS = 2600L;
    private static final int MAX_RECORDS_PER_ROUND = 20;
    private static final int MAX_DEBUG_CHARS = 20000;

    /** 跑前先刷新/领取体力（先领体力再跑） */
    private final boolean autoSupplyPoints;
    /** 自动领取任务中心里已完成但未领取的任务奖励（体力/卡币，接口抓包已确认） */
    private final boolean autoClaimTaskReward;
    /** 自动完成浏览/点击类任务（Lovesky 1.5.38；下单类与多日游玩类不处理） */
    private final boolean autoDoTasks;
    /** 单轮最多自动完成几个任务，避免一次跑太久（Lovesky 1.5.38） */
    private final int maxTaskPerRun;
    /** 体力还有时自动切换到其他城市记录继续跑 */
    private final boolean autoSwitchRecord;
    /** 单轮前进次数上限保护 */
    private final int maxForwardPerRun;

    /** 自动处理前进事件（体力任务/答题，2026-12-15 抓包补） */
    private final boolean autoForwardEvent;
    private final boolean autoOpenCity;
    /** 0 现金奖励优先 1 按关键词 2 列表顺序 */
    private final int openCityStrategy;
    private final String openCityKeyword;
    private final boolean autoWithdraw;
    private final int withdrawMinFen;
    private final boolean scratchRemind;
    private final boolean autoAssist;
    private final String assistCodes;

    private String currentTaskActivityId = SesameSportsRpcCall.TASK_ACTIVITY_ID;
    private int roundEventGain;
    private int roundCashFen;
    private int roundClaimedGain;
    private int roundClaimedKabi;
    private boolean roundCityFinished;

    private StringBuilder debugDump;
    private int debugWarnCount;

    public SesameSports(boolean autoSupplyPoints, boolean autoClaimTaskReward, boolean autoDoTasks,
                        int maxTaskPerRun, boolean autoSwitchRecord, int maxForwardPerRun) {
        this(autoSupplyPoints, autoClaimTaskReward, autoDoTasks, maxTaskPerRun, autoSwitchRecord,
                maxForwardPerRun, true, false, 0, "", false, 100, true, false, "");
    }

    public SesameSports(boolean autoSupplyPoints, boolean autoClaimTaskReward, boolean autoDoTasks,
                        int maxTaskPerRun, boolean autoSwitchRecord, int maxForwardPerRun,
                        boolean autoForwardEvent, boolean autoOpenCity, int openCityStrategy,
                        String openCityKeyword, boolean autoWithdraw, int withdrawMinFen,
                        boolean scratchRemind, boolean autoAssist, String assistCodes) {
        this.autoSupplyPoints = autoSupplyPoints;
        this.autoClaimTaskReward = autoClaimTaskReward;
        this.autoDoTasks = autoDoTasks;
        this.maxTaskPerRun = maxTaskPerRun;
        this.autoSwitchRecord = autoSwitchRecord;
        this.maxForwardPerRun = maxForwardPerRun;
        this.autoForwardEvent = autoForwardEvent;
        this.autoOpenCity = autoOpenCity;
        this.openCityStrategy = openCityStrategy;
        this.openCityKeyword = openCityKeyword == null ? "" : openCityKeyword;
        this.autoWithdraw = autoWithdraw;
        this.withdrawMinFen = withdrawMinFen;
        this.scratchRemind = scratchRemind;
        this.autoAssist = autoAssist;
        this.assistCodes = assistCodes == null ? "" : assistCodes;
    }

    public void run() {
        try {
            // 任务对象跨轮复用，排障缓冲区必须每轮重置，否则第二轮起会被 MAX_DEBUG_CHARS 掐掉
            debugDump = null;
            debugWarnCount = 0;
            // 任务对象跨轮复用，本轮汇总字段每轮清零，避免上一轮事件体力/现金/走完标记串到本轮
            roundEventGain = 0;
            roundCashFen = 0;
            roundClaimedGain = 0;
            roundClaimedKabi = 0;
            roundCityFinished = false;
            Log.magicBox("体育游乐记: 开始 | " + SportsAuth.stateText());
            debug("base", SportsAuth.stateText());

            // 0) 路由探测：活动改版/下线就别跑了
            SesameSportsRpcCall.Result pageroute = SesameSportsRpcCall.pageroute();
            debug("pageroute", describeRaw(pageroute));
            if (pageroute == null) {
                Log.magicBox("体育游乐记⏸️ 活动探测失败: 无可用的授权 token");
                Log.reportTask("活动探测", false);
                flushDebug(0, 0, -1);
                return;
            }
            if (!pageroute.ok) {
                warn("pageroute", pageroute);
                Log.magicBox("体育游乐记⏸️ 活动探测失败: " + pageroute.brief() + " | " + pageroute.note);
                Log.reportTask("活动探测", false);
                flushDebug(0, 0, -1);
                return;
            }
            JSONObject routeBody = pageroute.body();
            String route = routeBody == null ? "" : routeBody.optString("routeRedirectType");
            // Lovesky：APPLET_HOME 也是正常活动页路由，与 DOG_HOME 同认
            if (!StringUtil.isEmpty(route) && !"DOG_HOME".equals(route) && !"APPLET_HOME".equals(route)) {
                Log.magicBox("体育游乐记⏸️ 活动路由=" + route + "(非 DOG_HOME/APPLET_HOME), 本次不执行");
                Log.reportTask("体育前进", Log.Bucket.SKIPPED);
                flushDebug(0, 0, -1);
                return;
            }

            // 1) 活动状态：体育游乐记特有前置，非 PLAYING 不前进
            SesameSportsRpcCall.Result stateResult = SesameSportsRpcCall.playState();
            debug("playState", describeRaw(stateResult));
            String playState = playStateOf(stateResult);
            if (StringUtil.isEmpty(playState)) {
                warn("playState", stateResult);
                Log.magicBox("体育游乐记⏸️ 活动状态读取失败: "
                        + (stateResult == null ? "无响应" : stateResult.brief() + " | " + stateResult.note));
                Log.reportTask("活动状态", false);
                flushDebug(0, 0, -1);
                return;
            }
            // INITIALIZE=还没开通：抓包证实手动进入不调 obtainPlayState、直接 index 即自动建档
            // (AUTO_ACTIVE/新人城市/PLAYING)，故不提前结束，走下面 index 自动开通；
            // index 后 nodeState 仍非 PLAYING 才提示手动打开。其它非 PLAYING 状态直接不前进。
            boolean initialize = "INITIALIZE".equals(playState);
            if (!"PLAYING".equals(playState) && !initialize) {
                Log.magicBox("体育游乐记⏸️ 活动状态=" + playState + "(非 PLAYING), 本次不前进");
                Log.reportTask("体育前进", Log.Bucket.SKIPPED);
                flushDebug(0, 0, -1);
                return;
            }
            if (initialize) {
                Log.magicBox("体育游乐记: 活动状态=INITIALIZE(未开通)，走首页 index 自动开通");
            }

            // 2) 首页：当前城市/记录/节点状态/体力
            SesameSportsRpcCall.Result index = SesameSportsRpcCall.index();
            debug("index", describeRaw(index));
            if (index == null) {
                Log.magicBox("体育游乐记⏸️ 未取到 alisports 授权 token, 本轮无法前进");
                Log.reportTask("体育首页", false);
                flushDebug(0, 0, -1);
                return;
            }
            if (!index.ok) {
                warn("index", index);
                Log.magicBox("体育游乐记⏸️ 首页返回失败: " + index.brief() + " | " + index.note);
                Log.reportTask("体育首页", false);
                flushDebug(0, 0, -1);
                return;
            }
            JSONObject indexBody = index.body();
            JSONObject playing = indexBody == null ? null : indexBody.optJSONObject("playingIndexResult");
            String nodeState = indexBody == null ? "" : indexBody.optString("nodeState");
            String playingId = playing == null ? "" : playing.optString("playingId");
            String cityName = "";
            JSONObject city = playing == null ? null : playing.optJSONObject("playingCity");
            if (city != null) {
                cityName = city.optString("cityName");
            }
            double currentProgress = playing == null ? -1 : playing.optDouble("progress", -1);
            updateTaskActivityId(indexBody);
            int points = pointsOf(indexBody);
            int unit = singleConsumeOf(indexBody);
            int pointsBefore = points;
            Log.magicBox("体育游乐记: 当前城市=" + (StringUtil.isEmpty(cityName) ? "?" : cityName)
                    + " 记录=" + playingId + " 状态=" + nodeState
                    + " 体力=" + (points < 0 ? "?" : String.valueOf(points))
                    + " 单次消耗=" + unit
                    + (currentProgress < 0 ? "" : " 城市进度=" + percent(currentProgress)));
            if (!"PLAYING".equals(nodeState)) {
                Log.magicBox("体育游乐记⏸️ 当前节点状态=" + nodeState + ", 本次不前进"
                        + (initialize ? "；自动开通未成功，请先在支付宝打开体育游乐记玩一次" : ""));
                Log.reportTask("体育前进", Log.Bucket.SKIPPED);
                flushDebug(0, 0, points);
                return;
            }

            if (initialize) {
                Log.magicBox("体育游乐记: 自动开通成功，当前城市="
                        + (StringUtil.isEmpty(cityName) ? "?" : cityName));
            }

            // 3) 先领体力：刷新结算 + 任务中心盘点（可选做任务、可选领取）
            if (autoSupplyPoints) {
                int supplied = supplyPoints(points, unit, playing == null ? "" : playing.optString("signFlag"));
                if (supplied >= 0) {
                    points = supplied;
                }
            }
            if (points >= 0 && points < unit) {
                Log.magicBox("体育游乐记⏸️ 体力不足(" + points + " < " + unit + "), 本轮不前进");
                Log.reportTask("体育前进", Log.Bucket.SKIPPED);
                if (scratchRemind) {
                    scratchStatus();
                }
                if (autoAssist) {
                    assistFriends();
                }
                if (autoWithdraw) {
                    withdrawIfNeeded();
                }
                flushDebug(0, 0, points);
                return;
            }

            // 4) 参与记录：一个记录=一个城市
            List<Record> records = listRecords(playingId, cityName);
            if (records.isEmpty()) {
                Log.magicBox("体育游乐记⏸️ 没有可用的游玩记录");
                Log.reportTask("体育前进", Log.Bucket.SKIPPED);
                flushDebug(0, 0, points);
                return;
            }
            logRecords(records);

            int ceiling = maxForwardPerRun;
            int currentIndex = indexOf(records, playingId);
            List<Record> order;
            if (autoSwitchRecord) {
                order = rotateFrom(records, currentIndex);
            } else {
                order = new ArrayList<>();
                if (currentIndex >= 0) {
                    order.add(records.get(currentIndex));
                } else {
                    order.add(records.get(0));
                }
                Log.magicBox("体育游乐记: 自动换城市已关闭, 只跑当前城市记录");
            }

            String currentId = playingId;
            int totalForward = 0;
            int switched = 0;
            int consecutiveFail = 0;
            boolean forwardFailed = false;
            for (Record rec : order) {
                if (totalForward >= ceiling) {
                    Log.magicBox("体育游乐记: 已达单轮前进保护上限(" + ceiling + " 次), 本轮结束");
                    break;
                }
                if (rec.finished) {
                    Log.magicBox("体育游乐记: 跳过 " + rec.label() + "(该城市已走完)");
                    continue;
                }
                if (!rec.playingId.equals(currentId)) {
                    SesameSportsRpcCall.Result change = SesameSportsRpcCall.changeRecord(rec.playingId);
                    debug("change:" + rec.playingId, describeRaw(change));
                    if (change == null || !change.ok) {
                        forwardFailed = true;
                        warn("change", change);
                        Log.magicBox("体育游乐记⚠️ 切换到 " + rec.label() + " 失败: "
                                + (change == null ? "无响应" : change.brief()));
                        continue;
                    }
                    currentId = rec.playingId;
                    switched++;
                    Log.magicBox("体育游乐记: 已切换城市 → " + rec.label());
                    refreshTaskActivityIdAfterSwitch();
                    TimeUtil.sleep(SWITCH_INTERVAL_MS);
                }
                DrainResult dr = drain(rec, ceiling - totalForward, unit, points);
                points = dr.balance;
                totalForward += dr.done;
                if (dr.stopByPoints) {
                    Log.magicBox("体育游乐记: 体力耗尽, 本轮结束");
                    break;
                }
                if (dr.hardFail) {
                    forwardFailed = true;
                    if (++consecutiveFail >= 2) {
                        Log.magicBox("体育游乐记⏸️ 接口连续失败, 本轮提前结束");
                        break;
                    }
                } else {
                    consecutiveFail = 0;
                }
            }

            // 4.5) 已开城市全走完且开了自动开新城：选目标开一座（默认关，实物选择不替用户乱选）
            if (autoOpenCity && allFinished(records)) {
                int opened = openNewCity();
                if (opened > 0) {
                    switched += opened;
                }
            }
            if (scratchRemind) {
                scratchStatus();
            }
            if (autoAssist) {
                assistFriends();
            }
            if (autoWithdraw) {
                withdrawIfNeeded();
            }

            // 5) 跑完切回用户原来的当前城市，免得活动页停在最后一个被刷的城市
            if (autoSwitchRecord && !roundCityFinished && !StringUtil.isEmpty(playingId) && !playingId.equals(currentId)) {
                SesameSportsRpcCall.Result back = SesameSportsRpcCall.changeRecord(playingId);
                debug("restore:" + playingId, describeRaw(back));
                if (back != null && back.ok) {
                    Log.magicBox("体育游乐记: 已切回原当前城市记录 " + playingId);
                    refreshTaskActivityIdAfterSwitch();
                }
            }

            // 6) 汇总
            // 前进按本轮整体定论（次数在汇总行里）：走了才算成功；一次没走要分清是
            // 接口/切城失败还是真没得走，以前两种都记跳过，接口挂了也像体力不足。
            // 走了一些又失败的，失败另记一键，结果词自然落到部分完成
            Log.reportTask("体育前进", totalForward > 0 ? Log.Bucket.SUCCESS
                    : forwardFailed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
            if (totalForward > 0 && forwardFailed) {
                Log.reportTask("体育前进接口", false);
            }
            if (totalForward == 0 && switched == 0) {
                Log.magicBox("体育游乐记: 没有可前进的城市记录(体力不足或城市均已走完)");
            } else {
                Log.magicBox("体育游乐记: 本轮完成 | 切换城市 " + switched + " 个 | 前进 " + totalForward
                        + " 次 | 体力 " + (pointsBefore < 0 ? "?" : String.valueOf(pointsBefore))
                        + " → " + (points < 0 ? "?" : String.valueOf(points))
                        + (roundEventGain > 0 ? " | 事件体力+" + roundEventGain : "")
                        + (roundCashFen > 0 ? " | 现金奖励+" + roundCashFen + "分" : ""));
                Log.magicBox("体育游乐记: 记录情况 " + remainText(records));
            }
            flushDebug(totalForward, switched, points);
        } catch (Throwable t) {
            Log.err(TAG, "run err:", t);
            // 前进的定论在汇总处才报，异常（尤其等待时本轮作废）发生在那之前
            // 又没领到体力时，入口会整个空着
            MagicBox.reportCatch("体育游乐记", t);
            debug("exception", String.valueOf(t));
            flushDebug(-1, -1, -1);
        } finally {
            if (roundEventGain + roundClaimedGain > 0) Log.addReward("体力", roundEventGain + roundClaimedGain);
            if (roundClaimedKabi > 0) Log.addReward("卡币", roundClaimedKabi);
            if (roundCashFen > 0) Log.addReward("现金分", roundCashFen);
        }
    }

    // ═══════════════════════════ 领体力 ═══════════════════════════

    /**
     * 从 index 响应更新任务中心活动ID：抓包实证在 playingIndexResult 层，顶层也读作兜底
     * (两层都有时以 playing 层为准)。读不到保持原值，不清空。
     */
    private void updateTaskActivityId(JSONObject indexBody) {
        if (indexBody == null) {
            return;
        }
        JSONObject playing = indexBody.optJSONObject("playingIndexResult");
        String id = playing == null ? "" : playing.optString("taskActivityId");
        if (StringUtil.isEmpty(id)) {
            id = indexBody.optString("taskActivityId");
        }
        if (!StringUtil.isEmpty(id)) {
            currentTaskActivityId = id;
        }
    }

    /** 切城(changeplayingrecord)后按抓包顺序拉 index 确认，并更新任务中心活动ID。 */
    private void refreshTaskActivityIdAfterSwitch() {
        SesameSportsRpcCall.Result index = SesameSportsRpcCall.index();
        debug("index:afterSwitch", describeRaw(index));
        if (index != null && index.ok) {
            updateTaskActivityId(index.body());
        }
    }

    /** 二次结算体力：任务自动到账/领奖后对账，返回结算后体力，取不到 -1。 */
    private int refreshPointsAgain(String why) {
        SesameSportsRpcCall.Result again = SesameSportsRpcCall.refreshPoints();
        debug("refreshPoints2", describeRaw(again));
        if (again != null && again.ok) {
            int p = pointsOf(again.body());
            if (p >= 0) {
                Log.magicBox("体育游乐记: " + why + "再结算 体力=" + p);
                return p;
            }
        }
        return -1;
    }

    /**
     * 跑前补给：①调 refreshPoints 刷新/结算体力；②只读盘点任务中心，有已完成未领取的任务时
     * 视开关尝试领取，领完再结算一次。返回结算后的体力（取不到返回 -1）。
     */
    private int supplyPoints(int points, int unit, String signFlag) {
        Log.magicBox("体育游乐记: 跑前补给体力(签到+刷新结算) | 当前体力=" + (points < 0 ? "?" : String.valueOf(points))
                + " 签到状态=" + signFlag);
        signAndPopupTask();
        int result = -1;
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.refreshPoints();
        debug("refreshPoints", describeRaw(r));
        if (r == null) {
            Log.magicBox("体育游乐记⚠️ 刷新体力无响应(授权 token 不可用)");
            Log.reportTask("刷新体力", false);
        } else if (!r.ok) {
            warn("refreshPoints", r);
            Log.magicBox("体育游乐记⚠️ 刷新体力失败: " + r.brief() + " | " + r.note);
            Log.reportTask("刷新体力", false);
        } else {
            JSONObject body = r.body();
            int p = pointsOf(body);
            int u = body == null ? unit : toInt(body.optString("singleConsumePoints"), unit);
            if (p >= 0) {
                result = p;
            }
            Log.magicBox("体育游乐记: 刷新结算后 体力=" + (p < 0 ? "?" : String.valueOf(p))
                    + " 单次消耗=" + u
                    + (points >= 0 && p >= 0 ? "(本次结算 " + (p - points) + ")" : ""));
        }
        int afterTask = supplyByTaskCenter(result >= 0 ? result : points);
        if (afterTask >= 0) {
            result = afterTask;
        }
        return result;
    }

    /**
     * 任务中心盘点 + 自动完成浏览类任务（Lovesky 1.5.38）+ 可选领取；
     * 返回领取后的体力，取不到 -1。
     */
    private int supplyByTaskCenter(int beforePoints) {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.taskModuleInfo(currentTaskActivityId);
        debug("taskModuleInfo", describeRaw(r));
        if (r == null || !r.ok) {
            warn("taskModuleInfo", r);
            Log.magicBox("体育游乐记: 任务中心读取失败("
                    + (r == null ? "无响应" : r.brief() + " | " + r.note) + "), 跳过任务体力盘点");
            Log.reportTask("体育任务中心", false);
            return -1;
        }
        List<SesameSportsRpcCall.TaskItem> tasks = SesameSportsRpcCall.parseTasks(r);
        if (tasks.isEmpty()) {
            Log.magicBox("体育游乐记: 任务中心暂无任务");
            Log.reportTask("体育任务中心（暂无任务）", Log.Bucket.SKIPPED);
            return -1;
        }
        logTaskInventory(r, tasks, "任务中心");

        // 3.1) 未完成的任务：浏览商品/广告/首页类先自动做掉，做完后再刷新任务中心
        int completed = 0;
        if (autoDoTasks) {
            completed = completeBrowsableTasks(tasks);
            if (completed > 0) {
                SesameSportsRpcCall.Result refreshed = SesameSportsRpcCall.taskModuleInfo(currentTaskActivityId);
                debug("taskModuleInfo:afterDone", describeRaw(refreshed));
                if (refreshed != null && refreshed.ok) {
                    r = refreshed;
                    tasks = SesameSportsRpcCall.parseTasks(r);
                    logTaskInventory(r, tasks, "完成任务后刷新");
                }
            }
        }

        List<SesameSportsRpcCall.TaskItem> claimable = new ArrayList<>();
        int pending = 0;
        int pendingPoints = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (!task.claimed() && task.done()) {
                pending++;
                pendingPoints += task.reward;
                claimable.add(task);
            }
        }
        if (claimable.isEmpty() && completed == 0 && !autoDoTasks) {
            // 自动做任务关着、又没可领的：任务中心这段本轮没事做，明说跳过。
            // 自动做开着时 completeBrowsableTasks 已逐个定论（做掉/失败/跳过），不重复记
            Log.reportTask("体育任务中心（没有可领的）", Log.Bucket.SKIPPED);
        }
        if (claimable.isEmpty()) {
            // 回首页类(MINI_APP_INDEX_VISIT)只 preDone 即自动到账6000、状态直接变已领取，
            // 不进 claimable，领奖后的 refreshPoints2 也走不到；不二次结算体力会停在做任务前
            // 的旧值，误判体力不足。本轮做过任务就二次 refreshPoints 对账(签到弹窗那份6000
            // 在 supplyPoints 首次结算前已做，不受影响)。
            return completed > 0 ? refreshPointsAgain("任务中心任务完成后") : -1;
        }
        if (!autoClaimTaskReward) {
            for (SesameSportsRpcCall.TaskItem task : claimable) {
                // 自动领取关着：奖还在那儿等手动领，记待处理（本轮做完的那几个
                // 同键由成功转到待处理，正是状态转移要的）
                Log.reportTask("体育任务::" + task.taskId, Log.Bucket.PENDING);
            }
            Log.magicBox("体育游乐记: 有 " + pending + " 个任务已完成但未领取(约" + pendingPoints
                    + "体力), 请在活动页/任务中心点「领取」, 领取后重跑本任务即可用掉这些体力");
            // 同上：本轮自动到账的回首页6000仍要二次结算，未领取的那份不算进来
            return completed > 0 ? refreshPointsAgain("任务中心任务完成后") : -1;
        }
        int gotPoints = 0;
        int gotKabi = 0;
        int failed = 0;
        for (SesameSportsRpcCall.TaskItem task : claimable) {
            SesameSportsRpcCall.Result claim = SesameSportsRpcCall.claimTaskReward(task.taskId);
            debug("claim:" + task.taskId, describeRaw(claim));
            if (claim != null && claim.ok) {
                int p = SesameSportsRpcCall.claimedPoints(claim);
                int k = SesameSportsRpcCall.claimedKabi(claim);
                if (p > 0) {
                    gotPoints += p; roundClaimedGain += p;
                }
                if (k > 0) {
                    gotKabi += k; roundClaimedKabi += k;
                }
                Log.magicBox("体育游乐记: 已领取任务奖励 " + (p >= 0 ? p + "体力" : "?")
                        + (k > 0 ? " + " + k + "卡币" : "") + "(" + task.title + ", 任务卡面额 "
                        + task.reward + "体力; 连续任务按档发放)");
                // 同键状态转移：本轮做完又领到的还是一个任务，领奖失败搬到失败桶
                Log.reportTask("体育任务::" + task.taskId, true);
                TimeUtil.sleep(1500L);
            } else if (SesameSportsRpcCall.isAlreadyClaimed(claim)) {
                Log.magicBox("体育游乐记: 任务已领取过, 跳过(" + task.title + ")");
                Log.reportTask("体育任务::" + task.taskId, Log.Bucket.SKIPPED);
            } else {
                failed++;
                warn("claim", claim);
                Log.magicBox("体育游乐记⚠️ 领取任务奖励失败(" + task.title + "): "
                        + (claim == null ? "无响应" : claim.brief() + " | " + claim.note));
                Log.reportTask("体育任务::" + task.taskId, false);
            }
        }
        if (claimable.size() > 1) {
            Log.magicBox("体育游乐记: 本轮领奖合计 " + gotPoints + "体力"
                    + (gotKabi > 0 ? " + " + gotKabi + "卡币" : "")
                    + (failed > 0 ? ", 失败 " + failed + " 个(详见模块日志)" : ""));
        }
        int settled = refreshPointsAgain("领取后");
        if (settled >= 0) {
            return settled;
        }
        // Lovesky：领完后结算接口未返回体力时，按“领前 + 本轮领取”估算（F 是直接回 -1）
        if (beforePoints >= 0 && gotPoints > 0) {
            int estimated = beforePoints + gotPoints;
            Log.magicBox("体育游乐记: 领取后再结算接口未返回体力, 按 领前" + beforePoints + "+领取"
                    + gotPoints + " 估算为 " + estimated);
            return estimated;
        }
        return -1;
    }

    /** 打印任务中心盘点，便于真机核对任务的类型与待领取数量。 */
    private void logTaskInventory(SesameSportsRpcCall.Result r, List<SesameSportsRpcCall.TaskItem> tasks, String prefix) {
        int pending = 0;
        int pendingPoints = 0;
        int claimed = 0;
        int todo = 0;
        int todoPoints = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (task.claimed()) {
                claimed++;
            } else if (task.done()) {
                pending++;
                pendingPoints += task.reward;
            } else {
                todo++;
                todoPoints += task.reward;
            }
        }
        Log.magicBox("体育游乐记: " + prefix + " " + tasks.size() + " 个任务(今日已完成 "
                + SesameSportsRpcCall.finishedToday(r) + " 个) | 已完成待领取 " + pending + " 个(约"
                + pendingPoints + "体力) | 已领取 " + claimed + " 个 | 未完成 " + todo + " 个(约"
                + todoPoints + "体力)");
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            Log.debug("[" + TAG + "] task " + task);
        }
    }

    /**
     * 自动完成浏览/点击/回首页类任务（Lovesky 1.5.38）。
     *
     * <p>真机任务中心的任务类型：BROWSE_PAGE（浏览商品 5/15s）、BROWSE_EXTERNAL_PAGE（外部页面 3s）、
     * LINK_CLICK（点击 3s）、MINI_APP_INDEX_VISIT（从支付宝首页回来）。这些任务都是
     * 「preDone → 停留 → done」模型；下单类和多日游玩类不碰。
     * <p>注意：只有 BROWSE_PAGE 与 LINK_CLICK 能直接调 done 做掉；BROWSE_EXTERNAL_PAGE /
     * MINI_APP_INDEX_VISIT 必须真实跳到目标页面由页面自己上报，直接调 done 会回
     * NOT_SUPPORT_CURRENT_REQUEST（见 TaskItem.autoCompletable）。
     */
    private int completeBrowsableTasks(List<SesameSportsRpcCall.TaskItem> tasks) {
        int max = maxTaskPerRun;
        int attempted = 0;
        int completed = 0;
        int failed = 0;
        int skipped = 0;
        boolean limitLogged = false;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (!task.autoCompletable()) {
                if (task.online && !task.done() && !task.claimed()) {
                    skipped++;
                }
                // 已领取/下线/需真实跳转都记跳过：已完成未领的稍后领奖同键覆盖，
                // 整表都领完时任务中心这段也不再是空的
                Log.reportTask("体育任务::" + task.taskId, Log.Bucket.SKIPPED);
                continue;
            }
            if (attempted >= max) {
                if (!limitLogged) {
                    limitLogged = true;
                    Log.magicBox("体育游乐记: 已达单轮任务保护上限(" + max + " 个), 剩余任务下次继续");
                }
                Log.reportTask("体育任务::" + task.taskId, Log.Bucket.PENDING);
                continue;
            }
            attempted++;
            Log.magicBox("体育游乐记🎯 自动完成任务: " + task.title + "(" + task.type + ", 浏览"
                    + (task.browseTime > 0 ? task.browseTime : 3) + "秒, 任务 " + task.taskId + ")");
            SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
            debug("preDone:" + task.taskId, describeRaw(pre));
            if (pre == null || !pre.ok) {
                Log.magicBox("体育游乐记⚠️ 任务开始上报失败(" + task.title + "): "
                        + (pre == null ? "无响应" : pre.brief() + " | " + pre.note));
            }
            if (task.preDoneOnly()) {
                // 回首页类只 preDone 即到账（抓包实证），不调 done；到账靠后续刷新对账
                if (pre != null && pre.ok) {
                    completed++;
                    Log.magicBox("体育游乐记✅ 任务已完成: " + task.title + "(" + task.taskId + ")");
                    Log.reportTask("体育任务::" + task.taskId, true);
                } else {
                    failed++;
                    Log.reportTask("体育任务::" + task.taskId, false);
                }
                TimeUtil.sleep(700L);
                continue;
            }
            TimeUtil.sleep(task.browseWaitMs());
            SesameSportsRpcCall.Result done = SesameSportsRpcCall.doneTask(task.taskId);
            debug("done:" + task.taskId, describeRaw(done));
            if (done != null && done.ok) {
                completed++;
                Log.magicBox("体育游乐记✅ 任务已完成: " + task.title + "(" + task.taskId + ")");
                Log.reportTask("体育任务::" + task.taskId, true);
            } else {
                failed++;
                Log.magicBox("体育游乐记⚠️ 任务未完成(" + task.title + "): "
                        + (done == null ? "无响应" : done.brief() + " | " + done.note));
                Log.reportTask("体育任务::" + task.taskId, false);
            }
            TimeUtil.sleep(700L);
        }
        if (attempted > 0) {
            Log.magicBox("体育游乐记: 本轮任务处理 " + attempted + " 个 | 完成 " + completed
                    + " 个" + (failed > 0 ? " | 失败 " + failed + " 个" : ""));
        }
        if (skipped > 0) {
            Log.magicBox("体育游乐记: 跳过 " + skipped + " 个需真实跳转外部页面/实际下单/连续多日游玩的任务");
        }
        return completed;
    }

    // ═══════════════════════════ 前进 ═══════════════════════════

    /** 把一条城市记录跑到体力不足 / 城市走完 / 打满安全上限。 */
    private DrainResult drain(Record rec, int budget, int unit, int startBalance) {
        DrainResult out = new DrainResult();
        int balance = startBalance;
        int actualConsumed = 0;
        for (int i = 0; i < budget; i++) {
            if (balance >= 0 && balance < unit) {
                out.stopByPoints = true;
                Log.magicBox("体育游乐记: 体力不足(" + balance + " < " + unit + "), 停止前进");
                break;
            }
            SesameSportsRpcCall.Result r = SesameSportsRpcCall.forward(rec.playingId);
            if (r == null) {
                out.hardFail = true;
                Log.magicBox("体育游乐记⚠️ " + rec.label() + " 前进失败: 无响应(授权 token 不可用)");
                break;
            }
            if (r.ok) {
                out.done++;
                rec.drained++;
                JSONObject body = r.body();
                JSONObject info = body == null ? null : body.optJSONObject("userPointsInfo");
                int forwardPoints = info == null ? unit : toInt(info.optString("forwardPoints"), unit);
                if (forwardPoints <= 0) {
                    forwardPoints = unit;
                }
                // 实际扣减以每步 forwardPoints 为准(抓包2000/1000交替)，日志不按次数*单次消耗估
                actualConsumed += forwardPoints;
                if (info != null) {
                    // 抓包实测：forward 返回 points 是消耗前余额，实际扣 forwardPoints（2000/1000 交替）
                    int before = toInt(info.optString("points"), -1);
                    balance = before >= 0 ? before - forwardPoints
                            : (balance >= 0 ? balance - forwardPoints : balance);
                    out.lastState = "站点进度+" + forwardPoints;
                } else if (balance >= 0) {
                    balance -= forwardPoints;
                }
                // 站点/终点现金在 forward 响应内直发进奖励余额，无单独领奖
                JSONObject award = body == null ? null : body.optJSONObject("awardInfo");
                if (award != null && award.optBoolean("awardGrantFlag", false)) {
                    JSONObject ai = award.optJSONObject("awardInfo");
                    String benefit = ai == null ? "" : ai.optString("benefitName");
                    int fen = fenOf(benefit);
                    if (fen > 0) {
                        roundCashFen += fen;
                    }
                    Log.magicBox("体育游乐记: " + rec.label() + " 解锁奖励 " + award.optString("name")
                            + (StringUtil.isEmpty(benefit) ? "" : "(" + benefit + ")"));
                }
                String forwardNode = body == null ? "" : body.optString("forwardNode");
                if ("UNLOCK_AWARD".equals(forwardNode)) {
                    rec.finished = true;
                    out.recordFinished = true;
                    roundCityFinished = true;
                    Log.magicBox("体育游乐记: " + rec.label() + " 已走完全程(终点奖励已发)");
                }
                if (autoForwardEvent && body != null) {
                    int gain = handleForwardEvent(body);
                    if (gain > 0) {
                        balance = balance >= 0 ? balance + gain : balance;
                        roundEventGain += gain;
                    }
                }
                if (out.recordFinished) {
                    debug("forward:" + rec.playingId, describeRaw(r));
                    break;
                }
                debug("forward:" + rec.playingId, describeRaw(r));
                if (out.done % CALIBRATE_EVERY == 0) {
                    // 周期性校准：体力余额以服务端为准，顺带看该城市是否走完
                    SesameSportsRpcCall.Result cal = SesameSportsRpcCall.index();
                    debug("calibrate", describeRaw(cal));
                    if (cal != null && cal.ok) {
                        int p = pointsOf(cal.body());
                        if (p >= 0) {
                            balance = p;
                            out.calibrated = true;
                        }
                        updateTaskActivityId(cal.body());
                        JSONObject calPlaying = cal.body() == null ? null
                                : cal.body().optJSONObject("playingIndexResult");
                        double progress = calPlaying == null ? -1 : calPlaying.optDouble("progress", -1);
                        String site = calPlaying == null ? "" : calPlaying.optString("currentSiteName");
                        out.lastState = "体力=" + (p < 0 ? "?" : String.valueOf(p))
                                + (StringUtil.isEmpty(site) ? "" : " 站点=" + site)
                                + (progress < 0 ? "" : " 进度=" + percent(progress));
                        String calId = calPlaying == null ? "" : calPlaying.optString("playingId");
                        if (!StringUtil.isEmpty(calId) && !calId.equals(rec.playingId)) {
                            // 城市走完服务端自动切下一已开城市
                            rec.finished = true;
                            out.recordFinished = true;
                            roundCityFinished = true;
                            Log.magicBox("体育游乐记: " + rec.label() + " 已走完，服务端已自动切到下一城市");
                            break;
                        }
                        if (progress >= 1.0d) {
                            rec.finished = true;
                            out.recordFinished = true;
                            roundCityFinished = true;
                            Log.magicBox("体育游乐记: " + rec.label() + " 已走完全程");
                            break;
                        }
                    }
                }
            } else if (r.isDailyLimit()) {
                out.reachedLimit = true;
                rec.finished = true;
                Log.magicBox("体育游乐记: " + rec.label() + " 已达服务端上限(本次前进 " + out.done + " 次)");
                debug("forward:limit:" + rec.playingId, describeRaw(r));
                break;
            } else if (r.isPointsNotEnough()) {
                out.stopByPoints = true;
                Log.magicBox("体育游乐记: " + rec.label() + " 前进被拒(体力不足): " + r.brief());
                debug("forward:points:" + rec.playingId, describeRaw(r));
                break;
            } else {
                out.hardFail = true;
                warn("forward", r);
                Log.magicBox("体育游乐记⚠️ " + rec.label() + " 前进失败: " + r.brief() + " | " + r.note);
                debug("forward:fail:" + rec.playingId, describeRaw(r));
                break;
            }
            if (i + 1 < budget) {
                TimeUtil.sleep(randomDelay());
            }
        }
        out.balance = balance;
        if (out.done > 0) {
            Log.magicBox("体育游乐记: " + rec.label() + " 前进 " + out.done + " 次(实际消耗体力 " + actualConsumed
                    + ", 剩余体力约 " + (balance < 0 ? "?" : String.valueOf(balance)) + ")"
                    + (StringUtil.isEmpty(out.lastState) ? "" : " | " + out.lastState));
        }
        if (!out.reachedLimit && !out.stopByPoints && !out.hardFail && !out.recordFinished
                && out.done >= budget && budget > 0) {
            Log.magicBox("体育游乐记⚠️ " + rec.label() + " 已达单轮保护上限(" + budget
                    + " 次)但未报上限; 需要继续请调大「单轮前进次数上限」");
        }
        return out;
    }

    // ═══════════════════════════ 记录 ═══════════════════════════

    private List<Record> listRecords(String fallbackId, String fallbackCity) {
        List<Record> list = new ArrayList<>();
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.listRecords();
        debug("listRecords", describeRaw(r));
        if (r == null || !r.ok) {
            warn("listRecords", r);
            Log.magicBox("体育游乐记⚠️ 城市记录拉取失败: "
                    + (r == null ? "无响应" : r.brief() + " | " + r.note));
            Log.reportTask("城市记录", false);
        } else {
            JSONObject body = r.body();
            JSONArray array = body == null ? null : body.optJSONArray("result");
            if (array != null) {
                for (int i = 0; i < array.length() && list.size() < MAX_RECORDS_PER_ROUND; i++) {
                    JSONObject o = array.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    String id = o.optString("playingId");
                    if (StringUtil.isEmpty(id)) {
                        continue;
                    }
                    String siteName = o.optString("currentSiteName");
                    if (StringUtil.isEmpty(siteName)) {
                        siteName = lastSiteName(o.optJSONArray("siteConfig"));
                    }
                    Record rec = new Record(id, o.optString("cityName"), siteName,
                            o.optDouble("progress", -1), toLong(o.optString("usedPoints"), -1),
                            toLong(o.optString("unlockPoints"), -1), o.optBoolean("selectFlag", false));
                    list.add(rec);
                }
            }
        }
        if (list.isEmpty() && !StringUtil.isEmpty(fallbackId)) {
            // 列表拿不到时用首页的当前城市兜底，至少还能跑当前记录
            list.add(new Record(fallbackId, fallbackCity, "", -1, -1, -1, true));
        }
        return list;
    }

    private void logRecords(List<Record> records) {
        Log.magicBox("体育游乐记: 城市记录 " + records.size() + " 条 | " + remainText(records));
        for (Record rec : records) {
            Log.debug("[" + TAG + "] record " + rec.playingId + " " + rec.cityName + "/" + rec.siteName
                    + " progress=" + rec.progress + " used=" + rec.usedPoints + " unlock=" + rec.unlockPoints
                    + " current=" + rec.selectFlag + " finished=" + rec.finished);
        }
    }

    private static String remainText(List<Record> records) {
        StringBuilder sb = new StringBuilder();
        for (Record rec : records) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(rec.label());
            if (rec.finished) {
                sb.append("(已走完)");
            } else if (rec.progress >= 0) {
                sb.append("(").append(percent(rec.progress)).append(")");
            }
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    private static String lastSiteName(JSONArray siteConfig) {
        if (siteConfig == null) {
            return "";
        }
        for (int i = siteConfig.length() - 1; i >= 0; i--) {
            JSONObject site = siteConfig.optJSONObject(i);
            if (site == null) {
                continue;
            }
            if (site.optBoolean("reachEndpoint", false)) {
                continue;
            }
            String name = site.optString("siteName");
            if (!StringUtil.isEmpty(name)) {
                return name;
            }
        }
        JSONObject first = siteConfig.optJSONObject(0);
        return first == null ? "" : first.optString("siteName");
    }

    private static int indexOf(List<Record> records, String playingId) {
        if (StringUtil.isEmpty(playingId)) {
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).selectFlag) {
                    return i;
                }
            }
            return records.isEmpty() ? -1 : 0;
        }
        for (int i = 0; i < records.size(); i++) {
            if (playingId.equals(records.get(i).playingId)) {
                return i;
            }
        }
        return records.isEmpty() ? -1 : 0;
    }

    private static List<Record> rotateFrom(List<Record> records, int start) {
        List<Record> out = new ArrayList<>();
        if (records.isEmpty()) {
            return out;
        }
        int size = records.size();
        int index = start < 0 ? 0 : start;
        for (int i = 0; i < size; i++) {
            out.add(records.get((index + i) % size));
        }
        return out;
    }

    // ═══════════════════════════ 取值工具 ═══════════════════════════

    /** 活动状态：抓包 data 直接是字符串 "PLAYING"。 */
    private static String playStateOf(SesameSportsRpcCall.Result result) {
        if (result == null || !result.ok) {
            return "";
        }
        JSONObject body = result.body();
        if (body == null) {
            return "";
        }
        Object data = body.opt("data");
        if (data instanceof String) {
            return (String) data;
        }
        String text = body.optString("data");
        if (StringUtil.isEmpty(text)) {
            text = body.optString("playState");
        }
        if (StringUtil.isEmpty(text)) {
            text = body.optString("state");
        }
        return text;
    }

    /** 体力：data.userPointsInfo.points（字符串）。 */
    private static int pointsOf(JSONObject body) {
        if (body == null) {
            return -1;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        if (info == null) {
            return -1;
        }
        return toInt(info.optString("points"), -1);
    }

    /** 单次前进消耗的体力：data.userPointsInfo.singleConsumePoints，缺省 2000（抓包实测）。 */
    private static int singleConsumeOf(JSONObject body) {
        if (body == null) {
            return 2000;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        if (info == null) {
            return 2000;
        }
        int unit = toInt(info.optString("singleConsumePoints"), 2000);
        return unit <= 0 ? 2000 : unit;
    }

    private static int toInt(String text, int def) {
        if (StringUtil.isEmpty(text)) {
            return def;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    private static long toLong(String text, long def) {
        if (StringUtil.isEmpty(text)) {
            return def;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    private static String percent(double ratio) {
        if (ratio < 0) {
            return "?";
        }
        return String.format(Locale.CHINA, "%.0f%%", ratio * 100);
    }

    /** 0~1 的随机比例，用于把前进间隔打散 */
    private static double random() {
        return Math.random();
    }

    private static long randomDelay() {
        return FORWARD_INTERVAL_MIN_MS
                + (long) (random() * (FORWARD_INTERVAL_MAX_MS - FORWARD_INTERVAL_MIN_MS));
    }


    // ═══════════════════════════ 2026-12-15 抓包完善 ═══════════════════════════

    /** 每日签到 + 首页弹窗任务（重复 sign 不重复发；弹窗任务 preDone chn 为空）。 */
    private void signAndPopupTask() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.sign();
        debug("sign", describeRaw(r));
        if (r == null || !r.ok) {
            warn("sign", r);
            Log.magicBox("体育游乐记⚠️ 每日签到领体力失败: " + (r == null ? "无响应" : r.brief()));
            Log.reportTask("体育签到", false);
            return;
        }
        Log.reportTask("体育签到", true);
        JSONObject body = r.body();
        Log.magicBox("体育游乐记: 每日签到 " + (body == null ? "" : body.optString("signStatus"))
                + " 今日签到体力=" + (body == null ? "?" : body.optString("todayTotalPoints")));
        JSONObject task = body == null ? null : body.optJSONObject("taskDTO");
        if (task != null && "0".equals(task.optString("status"))) {
            String taskId = task.optString("taskId");
            Log.magicBox("体育游乐记🎯 首页弹窗任务: " + task.optString("taskMainHead")
                    + "(" + task.optString("subAddInfo") + ", 任务 " + taskId + ")");
            SesameSportsRpcCall.Result visit = SesameSportsRpcCall.miniAppIndexVisit();
            debug("miniAppIndexVisit", describeRaw(visit));
            SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(taskId, "");
            debug("signPopupPreDone:" + taskId, describeRaw(pre));
            Log.magicBox(pre != null && pre.ok ? "体育游乐记✅ 首页弹窗任务已完成，到账以刷新对账为准"
                    : "体育游乐记⚠️ 首页弹窗任务未完成: " + (pre == null ? "无响应" : pre.brief()));
            Log.reportTask("首页弹窗任务::" + taskId, pre != null && pre.ok);
        }
    }

    /** 前进事件：TASK 只 preDone 到账；ANSWER 走 AI答四级并回传对错。返回体力增益。 */
    private int handleForwardEvent(JSONObject body) {
        JSONObject event = body.optJSONObject("eventInfo");
        if (event == null) {
            return 0;
        }
        String type = event.optString("type");
        JSONObject info = event.optJSONObject("eventAwardInfo");
        if (info == null) {
            return 0;
        }
        if ("TASK".equals(type)) {
            String taskId = info.optString("taskId");
            String title = info.optString("taskMainHead");
            int reward = 0;
            JSONObject td = info.optJSONObject("taskData");
            if (td != null) {
                String fields = td.optString("awardExtendFields");
                try {
                    JSONObject f = new JSONObject(fields);
                    JSONObject params = new JSONObject(f.optString("benefitHSFParams", "{}"));
                    reward = params.optInt("pointNum", 0);
                } catch (Throwable ignore) {
                }
            }
            Log.magicBox("体育游乐记🎯 前进事件任务: " + title + "(" + reward + "体力, 任务 " + taskId + ")");
            SesameSportsRpcCall.Result pre = SesameSportsRpcCall.preDoneTask(taskId);
            debug("eventPreDone:" + taskId, describeRaw(pre));
            if (pre != null && pre.ok) {
                Log.magicBox("体育游乐记✅ 前进事件任务已完成，体力+" + reward + "(以刷新对账为准)");
                Log.reportTask("前进事件任务::" + taskId, true);
                return reward;
            }
            Log.magicBox("体育游乐记⚠️ 前进事件任务未完成: " + (pre == null ? "无响应" : pre.brief()));
            Log.reportTask("前进事件任务::" + taskId, false);
            return 0;
        }
        if ("ANSWER".equals(type)) {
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
            String picked = AnswerAI.getAnswer(question, options, "体育游乐记前进答题");
            int idx = options.indexOf(picked);
            if (idx < 0) {
                idx = 0;
                picked = options.get(0);
            }
            SesameSportsRpcCall.Result r = SesameSportsRpcCall.eventAnswer(keys.get(idx),
                    event.optString("eventRecordKey"));
            debug("eventAnswer", describeRaw(r));
            JSONObject rb = r == null ? null : r.body();
            boolean correct = rb != null && rb.optBoolean("answerSuccess", false);
            int gain = rb == null ? 0 : toInt(rb.optString("awardPoints"), 0);
            AnswerAI.reportResult(question, options, picked, rb == null ? null : correct, "体育游乐记前进答题");
            Log.magicBox("体育游乐记: 前进答题「" + question + "」选「" + picked + "」"
                    + (correct ? "答对，体力+" + gain : "未答对"));
            // 没答对和回传没回来都是这题没拿到体力；键带事件记录，一轮多题不并成一个
            Log.reportTask("前进答题::" + event.optString("eventRecordKey"), correct);
            return correct ? gain : 0;
        }
        if ("CARD_COLLECT".equals(type)) {
            JSONObject award = event.optJSONObject("eventAwardInfo");
            String card = award == null ? "" : award.optString("name");
            int got = award == null ? 0 : award.optInt("collectedCardNum");
            int total = award == null ? 0 : award.optInt("totalCardNum");
            boolean isNew = award != null && award.optBoolean("newCard");
            Log.magicBox("体育游乐记✅ 集卡「" + card + "」" + got + "/" + total + (isNew ? "，新卡" : ""));
            Log.reportTask("前进集卡::" + event.optString("eventRecordKey"), true);
            return 0;
        }
        Log.magicBox("体育游乐记: 前进事件类型=" + type + "，暂不处理");
        Log.reportTask(null, Log.Bucket.SKIPPED);
        return 0;
    }

    private static boolean allFinished(List<Record> records) {
        if (records.isEmpty()) {
            return false;
        }
        for (Record rec : records) {
            if (!rec.finished) {
                return false;
            }
        }
        return true;
    }

    /** 自动开新城市：queryAward 按策略选一件 chooseAwardPlay，index 确认。返回 1 成功。 */
    private int openNewCity() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.queryAward();
        debug("queryAward", describeRaw(r));
        JSONObject body = r == null ? null : r.body();
        JSONArray awards = body == null ? null : body.optJSONArray("awardList");
        JSONArray cities = body == null ? null : body.optJSONArray("cityList");
        if (r == null || !r.ok) {
            Log.magicBox("体育游乐记: 可开城市查询失败");
            Log.reportTask("开新城市", false);
            return 0;
        }
        if (awards == null || awards.length() == 0
                || cities == null || cities.length() == 0) {
            Log.magicBox("体育游乐记: 没有可开启的新城市");
            Log.reportTask("开新城市（没有可开的）", Log.Bucket.SKIPPED);
            return 0;
        }
        JSONObject picked = null;
        String pickedCity = "";
        for (int i = 0; i < awards.length(); i++) {
            JSONObject a = awards.optJSONObject(i);
            if (a == null) {
                continue;
            }
            String name = a.optString("name");
            String city = cityNameOf(cities, a.optString("cityId"));
            boolean match;
            if (openCityStrategy == 1) {
                match = !StringUtil.isEmpty(openCityKeyword)
                        && (name.contains(openCityKeyword) || city.contains(openCityKeyword));
            } else if (openCityStrategy == 0) {
                match = "BENEFIT".equals(a.optString("awardType")) || name.contains("现金");
            } else {
                match = true;
            }
            if (match) {
                picked = a;
                pickedCity = city;
                break;
            }
        }
        if (picked == null) {
            Log.magicBox("体育游乐记: 可开城市里没有符合选择策略的目标，不开新城");
            Log.reportTask("开新城市（没有符合策略的）", Log.Bucket.SKIPPED);
            return 0;
        }
        Log.magicBox("体育游乐记: 自动开启新城市 " + pickedCity + "，目标奖励 " + picked.optString("name"));
        SesameSportsRpcCall.Result choose = SesameSportsRpcCall.chooseAwardPlay(picked.optString("awardId"));
        debug("chooseAwardPlay", describeRaw(choose));
        if (choose == null || !choose.ok) {
            Log.magicBox("体育游乐记⚠️ 开新城市失败: " + (choose == null ? "无响应" : choose.brief()));
            Log.reportTask("开新城市", false);
            return 0;
        }
        SesameSportsRpcCall.Result index = SesameSportsRpcCall.index();
        debug("index:afterOpenCity", describeRaw(index));
        if (index != null && index.ok) {
            updateTaskActivityId(index.body());
        }
        JSONObject playing = index == null || index.body() == null ? null
                : index.body().optJSONObject("playingIndexResult");
        JSONObject cityObj = playing == null ? null : playing.optJSONObject("playingCity");
        Log.magicBox("体育游乐记: 新城市已开启，当前城市="
                + (cityObj == null ? pickedCity : cityObj.optString("cityName")));
        Log.reportTask("开新城市", true);
        return 1;
    }

    private static String cityNameOf(JSONArray cities, String cityId) {
        for (int i = 0; i < cities.length(); i++) {
            JSONObject c = cities.optJSONObject(i);
            if (c != null && cityId.equals(c.optString("cityId"))) {
                return c.optString("cityName");
            }
        }
        return "";
    }

    /** 刮刮乐状态盘点：任务完成只是资格，周四开奖到时且 canScratch 才可刮；不猜刮奖接口。 */
    private void scratchStatus() {
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.scratchIndex();
        debug("scratchIndex", describeRaw(r));
        JSONObject body = r == null ? null : r.body();
        if (r == null || !r.ok || body == null) {
            Log.reportTask("刮刮乐状态", false);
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
            if ("FINISHED".equals(t.optString("status"))) {
                finished++;
            }
            if (t.optBoolean("canScratch", false)) {
                canScratch = true;
            }
        }
        long left = toLong(body.optString("scratchLeftTime"), -1);
        Log.magicBox("体育游乐记: 刮刮乐资格 " + finished + "/" + total
                + (canScratch ? "，现在可刮(请手动刮，自动刮等抓到刮奖接口)"
                        : "，离周四开奖还有 " + (left < 0 ? "?" : (left / 3600) + "小时" + ((left % 3600) / 60) + "分")));
        // 能刮了等手动刮是待处理；还没到周四是时间未到，记跳过
        Log.reportTask("刮刮乐", canScratch ? Log.Bucket.PENDING : Log.Bucket.SKIPPED);
    }

    /** 自动帮遛：填了对方邀请码才跑，预览有体力才确认，跳过本人码，日志掩码。 */
    private void assistFriends() {
        List<String> codes = new ArrayList<>();
        for (String part : assistCodes.split("[\\s,;，；]+")) {
            if (!StringUtil.isEmpty(part.trim())) {
                codes.add(part.trim());
            }
        }
        if (codes.isEmpty()) {
            Log.reportTask("帮遛好友（没填邀请码）", Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result info = SesameSportsRpcCall.friendListInfo();
        debug("friendListInfo", describeRaw(info));
        JSONObject body = info == null ? null : info.body();
        String own = body == null ? "" : body.optString("shareCode");
        int limit = body == null ? 12 : toInt(body.optString("assistOtherNumLimit"), 12);
        int done = 0;
        int idx = 0;
        for (String code : codes) {
            // 计数键只用序号：邀请码不进任何记录
            String key = "帮遛::" + (idx++);
            if (done >= limit) {
                Log.magicBox("体育游乐记: 今日帮遛已达上限 " + limit + " 人");
                Log.reportTask(key, Log.Bucket.PENDING);
                break;
            }
            if (code.equals(own)) {
                Log.magicBox("体育游乐记: 跳过本人邀请码");
                Log.reportTask(key, Log.Bucket.SKIPPED);
                continue;
            }
            SesameSportsRpcCall.Result pop = SesameSportsRpcCall.assistPopInfo(code);
            debug("assistPopInfo", describeRaw(pop));
            JSONObject pb = pop == null ? null : pop.body();
            int pts = pb == null ? 0 : toInt(pb.optString("points"), 0);
            if (pop == null || !pop.ok || pts <= 0) {
                Log.magicBox("体育游乐记: 帮遛预览无体力，跳过(邀请码***"
                        + code.substring(Math.max(0, code.length() - 4)) + ")");
                // 预览接口失败和预览确实没体力分开
                Log.reportTask(key, pop == null || !pop.ok ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
                continue;
            }
            SesameSportsRpcCall.Result r = SesameSportsRpcCall.assistFriend(code);
            debug("assistFriend", describeRaw(r));
            if (r != null && r.ok) {
                done++;
                Log.magicBox("体育游乐记: 已帮遛好友，好友体力+" + pts);
                Log.reportTask(key, true);
            } else {
                Log.magicBox("体育游乐记⚠️ 帮遛失败: " + (r == null ? "无响应" : r.brief()));
                Log.reportTask(key, false);
            }
            TimeUtil.sleep(800L);
        }
    }

    /** 自动提现：攒够门槛或本轮走完城市才提，每天限 1 笔，被拒记跳过不重试。 */
    private void withdrawIfNeeded() {
        SesameSportsRpcCall.Result bal = SesameSportsRpcCall.userBalance();
        debug("userBalance", describeRaw(bal));
        JSONObject body = bal == null ? null : bal.body();
        int fen = body == null ? -1 : toInt(body.optString("result"), -1);
        if (fen < 0) {
            Log.magicBox("体育游乐记: 奖励余额读取失败，跳过提现");
            Log.reportTask("提现奖励余额", false);
            return;
        }
        Log.magicBox("体育游乐记: 奖励余额 " + fen + "分");
        if (fen == 0 || (fen < withdrawMinFen && !roundCityFinished)) {
            Log.reportTask("提现奖励余额（没到门槛）", Log.Bucket.SKIPPED);
            return;
        }
        SesameSportsRpcCall.Result r = SesameSportsRpcCall.withdrawBalance(fen);
        debug("withdrawBalance", describeRaw(r));
        JSONObject rb = r == null ? null : r.body();
        if (r != null && r.ok && rb != null && rb.optBoolean("result", false)) {
            Log.magicBox("体育游乐记: 已提现奖励余额 " + fen + "分到支付宝余额");
            // 提现不是新收益（解锁时已按现金分计过），只记任务不记收益
            Log.reportTask("提现奖励余额", true);
        } else if (r != null && (r.retText.contains("每天只能够提现") || r.failReason.contains("每天只能够提现"))) {
            Log.magicBox("体育游乐记: 今日已提现过，每天限1笔，余额留到明天");
            Log.reportTask("提现奖励余额", Log.Bucket.PENDING);
        } else {
            Log.magicBox("体育游乐记⚠️ 提现失败: " + (r == null ? "无响应" : r.brief()));
            Log.reportTask("提现奖励余额", false);
        }
    }

    /** "0.03元现金" → 3 分；解析不到 0。 */
    private static int fenOf(String benefitName) {
        if (StringUtil.isEmpty(benefitName)) {
            return 0;
        }
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("([0-9]+(?:\\.[0-9]+)?)元").matcher(benefitName);
            if (m.find()) {
                return (int) Math.round(Double.parseDouble(m.group(1)) * 100);
            }
        } catch (Throwable ignore) {
        }
        return 0;
    }

    // ═══════════════════════════ 调试落盘 ═══════════════════════════

    private void debug(String label, String text) {
        if (debugDump == null) {
            debugDump = new StringBuilder();
        }
        if (debugDump.length() >= MAX_DEBUG_CHARS) {
            return;
        }
        debugDump.append("\n[").append(label).append("] ").append(truncate(text, 900));
    }

    private void warn(String label, SesameSportsRpcCall.Result result) {
        debugWarnCount++;
        debug("warn:" + label, describeRaw(result));
    }

    private static String describeRaw(SesameSportsRpcCall.Result r) {
        if (r == null) {
            return "null";
        }
        return "ok=" + r.ok + " ret=" + r.retText + " code=" + r.retCode
                + " reason=" + r.failReason + " note=" + r.note
                + " data=" + truncate(String.valueOf(r.data), 700);
    }

    /**
     * 把本轮请求参数/响应/反射落点转储到文件，便于真机定位（尤其是 wua/asac 是否被宿主自动注入、
     * 以及任务体力领取接口是否可用）。有异常时才在模块日志里提示文件位置，正常轮次静默落盘。
     */
    private void flushDebug(int totalForward, int switched, int points) {
        if (debugDump == null || debugDump.length() == 0) {
            return;
        }
        try {
            File dir = logDir();
            if (dir == null) {
                return;
            }
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            File file = new File(dir, FLAG_DEBUG_FILE);
            StringBuilder sb = new StringBuilder();
            sb.append("\n===== ")
                    .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                    .append(" 体育游乐记 | 前进=").append(totalForward).append(" 切换城市=").append(switched)
                    .append(" 剩余体力=").append(points)
                    .append(" 开关[跑前领体力=").append(autoSupplyPoints)
                    .append(", 自动领任务体力=").append(autoClaimTaskReward)
                    .append(", 自动做任务=").append(autoDoTasks)
                    .append(", 单轮任务上限=").append(maxTaskPerRun)
                    .append(", 自动换城市=").append(autoSwitchRecord)
                    .append(", 单轮上限=").append(maxForwardPerRun).append("] =====");
            sb.append(debugDump);
            FileOutputStream fos = new FileOutputStream(file, true);
            try {
                OutputStreamWriter writer = new OutputStreamWriter(fos, "UTF-8");
                writer.write(sb.toString());
                writer.flush();
            } finally {
                fos.close();
            }
            if (debugWarnCount > 0) {
                Log.magicBox("体育游乐记: 本轮有 " + debugWarnCount + " 处异常, 排障转储 → " + file.getAbsolutePath());
            }
        } catch (Throwable t) {
            Log.err(TAG, "flushDebug err:", t);
        }
    }

    /** 优先写到模块日志目录，拿不到时退化到应用私有目录。 */
    private static File logDir() {
        try {
            File dir = FileUtil.LOG_DIRECTORY_FILE;
            if (dir != null) {
                return dir;
            }
        } catch (Throwable ignore) {
        }
        Context ctx = ApplicationHook.getContext();
        if (ctx == null) {
            return null;
        }
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) {
            dir = ctx.getFilesDir();
        }
        return dir;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }

    // ═══════════════════════════ 内部模型 ═══════════════════════════

    /** 一条城市游玩记录。 */
    private static final class Record {

        final String playingId;
        final String cityName;
        final String siteName;
        /** 0~1，抓包字段 progress；<0 表示未知 */
        final double progress;
        final long usedPoints;
        final long unlockPoints;
        final boolean selectFlag;

        int drained;
        /** 已走完 / 已达服务端上限 */
        boolean finished;

        Record(String playingId, String cityName, String siteName, double progress, long usedPoints,
               long unlockPoints, boolean selectFlag) {
            this.playingId = playingId;
            this.cityName = cityName;
            this.siteName = siteName;
            this.progress = progress;
            this.usedPoints = usedPoints;
            this.unlockPoints = unlockPoints;
            this.selectFlag = selectFlag;
            this.finished = progress >= 1.0d || (unlockPoints > 0 && usedPoints >= unlockPoints);
        }

        String label() {
            String city = StringUtil.isEmpty(cityName) ? "未知城市" : cityName;
            return StringUtil.isEmpty(siteName) ? city + "(" + playingId + ")"
                    : city + "·" + siteName + "(" + playingId + ")";
        }
    }

    /** 一次 drain 的结果。 */
    private static final class DrainResult {
        int done;
        int balance = -1;
        boolean reachedLimit;
        boolean stopByPoints;
        boolean hardFail;
        boolean recordFinished;
        boolean calibrated;
        String lastState = "";
    }
}
