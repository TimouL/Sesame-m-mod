package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.data.task.ModelTask.ChildModelTask;
import io.github.aw1y2z.sesame.entity.CollectEnergyEntity;
import io.github.aw1y2z.sesame.entity.FriendWatch;
import io.github.aw1y2z.sesame.entity.RpcEntity;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.normal.base.BaseModel;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.Statistics;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 蚂蚁森林 | 能量收取。
 * <p>承载首页/好友页查询、能量球收取（批量、双击、炸弹卡判定）、蹲点收取、
 * 礼盒与复活回赠、倍卡额外能量，以及医疗健康能量产出与收割。
 * <p>配置项与运行态由宿主 {@link AntForestV2} 持有（同包直读），本类只做流程编排。
 */
final class AntForestEnergy {

    private static final String TAG = AntForestEnergy.class.getSimpleName();

    private final AntForestV2 host;

    AntForestEnergy(AntForestV2 host) {
        this.host = host;
    }

    /**
     * 本线程报过几次计数。收取是「遍历一圈、可能一颗球都没有」的形状，
     * 配置项收尾时要知道这圈到底报过没有，才能决定补不补一条跳过。
     * 按线程自己记、不用作用域空不空来判，是因为收取本身在子任务里异步跑，
     * 那些迟到的定论不该算进主线程这圈的账（不然 PK 一颗没派发也会被上一段的重试救成「报过了」）。
     */
    private final ThreadLocal<int[]> localReports = ThreadLocal.withInitial(() -> new int[1]);

    int localReportMark() {
        return localReports.get()[0];
    }

    boolean reportedSince(int mark) {
        return localReports.get()[0] != mark;
    }

    private void rep(String key, Log.Bucket bucket) {
        localReports.get()[0]++;
        Log.reportTask(key, bucket);
    }

    private void rep(String key, boolean success) {
        rep(key, success ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
    }

    /** ForestLog.task 的计数版：本线程报过数也要记，宿主靠它判断这圈报过没有。 */
    private void taskCounted(String key, String display, Log.Bucket bucket, String detail) {
        localReports.get()[0]++;
        ForestLog.task(key, display, bucket, detail);
    }

    /**
     * 查询/动作失败的统一出口：预期业务失败只进运行，非预期交长诊断
     * （原始返回只进异常，运行只留摘要）。计数由调用方定论，这里不报任务。
     */
    private void failQuery(String stage, String api, JSONObject jo, String decision, String params) {
        if (ForestLog.expectedBusiness(jo)) {
            ForestLog.runtime(stage + "失败：" + ForestLog.messageOf(jo));
        } else {
            ForestLog.diagnose(stage, api, jo, decision, false, params);
        }
    }

    // ===== 收取批次（2026-12-22 日志口径）=====
    // 一次扫好友列表派发出的收取队列算一批，队列收完（重试/双击都定论）才出批汇总；
    // 蹲点到点触发单独一批。专项只留批汇总一行，逐人逐球/重试/双击只进运行。
    // 宿主一圈是「自己→好友分页→自己」几次调用，中间没有批次括号可挂：
    // 同标签未收完的批会被后续扫描段续上，队列在段间恰好收完就会先出汇总、
    // 后一段另起一批（边界以队列是否收完为准，见回报说明）。
    private static final AtomicLong BATCH_SEQ = new AtomicLong();

    private static final class CollectBatch {
        final String label;
        final long seq = BATCH_SEQ.incrementAndGet();
        final String key;
        int scanDepth;
        int pendingUnits;
        int units;
        int grams;
        boolean emitted;
        final Set<String> successPersons = new HashSet<>();
        final Set<String> failedPersons = new HashSet<>();
        final Set<String> skippedPersons = new HashSet<>();
        // 礼盒/复活在扫描里同步完成，按扫描段合并计数，段末出合并行
        int giftGrams;
        int giftOk;
        int giftFail;
        int protectGrams;
        int protectVitality;
        int protectOk;
        int protectFail;
        int segmentSeq;

        CollectBatch(String label) {
            this.label = label;
            this.key = "收取批次::" + seq;
        }
    }

    /** 一次派发的收取单元：重试/双击是同一单元的延续，定论只算一次。 */
    private static final class CollectUnit {
        final CollectBatch batch;
        final String userId;
        int grams;
        boolean settled;

        CollectUnit(CollectBatch batch, String userId) {
            this.batch = batch;
            this.userId = userId;
        }
    }

    private final ThreadLocal<CollectBatch> scanBatch = new ThreadLocal<>();
    private CollectBatch openCollectBatch;
    private CollectBatch openPkBatch;

    /** 开一段扫描：嵌套扫描并入当前批；同标签上一批队列还没收完就续上。 */
    private CollectBatch openScan(String label) {
        CollectBatch batch = scanBatch.get();
        if (batch == null) {
            synchronized (this) {
                batch = "PK收取".equals(label) ? openPkBatch : openCollectBatch;
                if (batch == null || batch.emitted) {
                    batch = new CollectBatch(label);
                    if ("PK收取".equals(label)) {
                        openPkBatch = batch;
                    } else {
                        openCollectBatch = batch;
                    }
                }
            }
            scanBatch.set(batch);
        }
        synchronized (batch) {
            batch.scanDepth++;
        }
        return batch;
    }

    /** 关一段扫描：最外层关时出礼盒/复活合并行，并尝试出批汇总。 */
    private void closeScan(CollectBatch batch) {
        boolean outermost;
        synchronized (batch) {
            outermost = --batch.scanDepth <= 0;
        }
        if (!outermost) {
            return;
        }
        if (scanBatch.get() == batch) {
            scanBatch.remove();
        }
        emitGiftProtect(batch);
        boolean discard;
        synchronized (batch) {
            discard = batch.units == 0 && batch.failedPersons.isEmpty() && batch.pendingUnits == 0;
            if (discard) {
                // 这段什么都没派发也没失败：批作废，不留给下一段续（无可收由宿主/PK 定论）
                batch.emitted = true;
            }
        }
        if (discard) {
            clearOpenBatch(batch);
            return;
        }
        tryEmitBatch(batch);
    }

    private void clearOpenBatch(CollectBatch batch) {
        synchronized (this) {
            if (openCollectBatch == batch) {
                openCollectBatch = null;
            }
            if (openPkBatch == batch) {
                openPkBatch = null;
            }
        }
    }

    /**
     * 批有动静就报待处理（同键覆盖，不双计）：配置项段先结束，完成行才不会说未上报；
     * 续上上一段未收完的批时，本段宿主也要能看出这圈报过。
     */
    private void batchPending(CollectBatch batch) {
        rep(batch.key, Log.Bucket.PENDING);
    }

    private CollectUnit batchBeginUnit(CollectBatch batch, String userId, String logName) {
        synchronized (batch) {
            batch.units++;
            batch.pendingUnits++;
        }
        batchPending(batch);
        return new CollectUnit(batch, userId);
    }

    /** 服务端确认收到的克数入批（未确认不计）；人数按人去重，标识只在内存里去重不进日志。 */
    private void batchCollected(CollectUnit unit, int grams) {
        if (grams <= 0) {
            return;
        }
        synchronized (unit.batch) {
            unit.grams += grams;
            unit.batch.grams += grams;
            unit.batch.successPersons.add(unit.userId);
        }
    }

    private void batchSettle(CollectUnit unit, Log.Bucket bucket) {
        CollectBatch batch = unit.batch;
        synchronized (batch) {
            if (unit.settled) {
                return;
            }
            unit.settled = true;
            batch.pendingUnits--;
            if (bucket == Log.Bucket.FAILED) {
                batch.failedPersons.add(unit.userId);
            } else if (bucket == Log.Bucket.SKIPPED && unit.grams == 0) {
                batch.skippedPersons.add(unit.userId);
            }
        }
        tryEmitBatch(batch);
    }

    /** 主页查询失败也算这一批的失败人数（球还没派发就没了，不能当无可收）。 */
    private void batchHomeFail(CollectBatch batch, String userId) {
        if (batch == null) {
            return;
        }
        synchronized (batch) {
            batch.failedPersons.add(userId);
        }
        batchPending(batch);
        tryEmitBatch(batch);
    }

    /** 队列收完且扫描已关才出批汇总：专项唯一一行，计数整批一个内部任务。 */
    private void tryEmitBatch(CollectBatch batch) {
        String summary;
        Log.Bucket bucket;
        synchronized (batch) {
            if (batch.emitted || batch.scanDepth > 0 || batch.pendingUnits > 0
                    || (batch.units == 0 && batch.failedPersons.isEmpty())) {
                return;
            }
            batch.emitted = true;
            boolean ok = batch.grams > 0;
            boolean fail = !batch.failedPersons.isEmpty();
            bucket = ok && fail ? Log.Bucket.PARTIAL : ok ? Log.Bucket.SUCCESS : fail ? Log.Bucket.FAILED : Log.Bucket.SKIPPED;
            String word = ok && fail ? "部分完成" : ok ? "完成" : fail ? "失败" : "跳过";
            summary = batch.label + word + "：收" + batch.grams + "g，"
                    + batch.successPersons.size() + "人；失败" + batch.failedPersons.size() + "人"
                    + (batch.skippedPersons.isEmpty() ? ""
                    : "；跳过" + batch.skippedPersons.size() + "人");
        }
        clearOpenBatch(batch);
        rep(batch.key, bucket);
        ForestLog.result(summary);
    }

    /** 礼盒/复活合并行：扫描段末出，逐个明细已在运行日志里。 */
    private void emitGiftProtect(CollectBatch batch) {
        int giftGrams;
        int giftOk;
        int giftFail;
        int protectGrams;
        int protectVitality;
        int protectOk;
        int protectFail;
        int segment;
        synchronized (batch) {
            giftGrams = batch.giftGrams;
            giftOk = batch.giftOk;
            giftFail = batch.giftFail;
            protectGrams = batch.protectGrams;
            protectVitality = batch.protectVitality;
            protectOk = batch.protectOk;
            protectFail = batch.protectFail;
            batch.giftGrams = 0;
            batch.giftOk = 0;
            batch.giftFail = 0;
            batch.protectGrams = 0;
            batch.protectVitality = 0;
            batch.protectOk = 0;
            batch.protectFail = 0;
            segment = ++batch.segmentSeq;
        }
        if (giftOk + giftFail > 0) {
            taskCounted("礼盒批次::" + batch.seq + "::" + segment, "礼盒能量",
                    giftOk > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                    "收" + giftGrams + "g，" + giftOk + "个；失败" + giftFail + "个");
        }
        if (protectOk + protectFail > 0) {
            taskCounted("复活批次::" + batch.seq + "::" + segment, "复活能量",
                    protectOk > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                    "复活" + protectGrams + "g，" + protectOk + "人，活力值+" + protectVitality
                            + "；失败" + protectFail + "人");
        }
    }

    /** 能量总览：数量、活力值、榜单与今日得失 */
    void forestEnergyInfo() {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.queryHomePage());
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("森林榜单 · 自己主页", "alipay.antforest.forest.h5.queryHomePage",
                        jo, "本轮不打榜单总览", "阶段=榜单总览");
                return;
            }
            JSONArray bubbles = jo.getJSONArray("bubbles");
            int bubblesNumber = bubbles.length();

            if (!jo.has("userBaseInfo")) {
                return;
            }
            JSONObject userBaseInfo = jo.getJSONObject("userBaseInfo");
            int currentEnergy = userBaseInfo.optInt("currentEnergy", 0);
            int totalCertCount = userBaseInfo.optInt("totalCertCount", 0);
            if (!jo.has("userVitalityInfo")) {
                return;
            }
            JSONObject userVitalityInfo = jo.getJSONObject("userVitalityInfo");
            int totalVitalityAmount = userVitalityInfo.optInt("totalVitalityAmount", 0);

            jo = new JSONObject(AntForestRpcCall.queryDynamicsIndex());
            if (!ForestLog.success(jo)) {
                failQuery("森林榜单 · 今日得失", "alipay.antforest.forest.h5.queryDynamicsIndex",
                        jo, "本轮不打榜单总览", "阶段=榜单总览");
                return;
            }
            if (!jo.has("todayEnergySummary")) {
                return;
            }
            JSONObject todayEnergySummary = jo.getJSONObject("todayEnergySummary");
            int obtainTotal = todayEnergySummary.optInt("obtainTotal", 0);
            int robbedTotal = todayEnergySummary.optInt("robbedTotal", 0);

            //获取能量日榜top
            jo = queryRankingWithRetry("energyRank", "day");
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("森林榜单 · 日榜", "alipay.antmember.forest.h5.queryTopEnergyRanking",
                        jo, "本轮不打榜单总览", "榜单=energyRank/day");
                return;
            }
            if (!jo.has("myself")) {
                return;
            }
            JSONObject myself = jo.getJSONObject("myself");
            int dayenergySummation = myself.optInt("energySummation", 0);
            int dayrank = myself.optInt("rank", 0);

            //获取能量周榜top
            jo = queryRankingWithRetry("energyRank", "week");
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("森林榜单 · 周榜", "alipay.antmember.forest.h5.queryTopEnergyRanking",
                        jo, "本轮不打榜单总览", "榜单=energyRank/week");
                return;
            }
            if (!jo.has("myself")) {
                return;
            }
            myself = jo.getJSONObject("myself");
            int weekenergySummation = myself.optInt("energySummation", 0);
            int weekrank = myself.optInt("rank", 0);

            //获取能量总榜top
            jo = queryRankingWithRetry("energyRank", "total");
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("森林榜单 · 总榜", "alipay.antmember.forest.h5.queryTopEnergyRanking",
                        jo, "本轮不打榜单总览", "榜单=energyRank/total");
                return;
            }
            if (!jo.has("myself")) {
                return;
            }
            FriendWatch.updateEnergySummation(jo);
            myself = jo.getJSONObject("myself");
            int totalenergySummation = myself.optInt("energySummation", 0);
            int totalrank = myself.optInt("rank", 0);

            //获取偷我日榜top
            String dayenergySummationtop3 = "偷我日榜top3:";
            String userId;
            int energySummation;
            jo = queryRankingWithRetry("robRank", "day");
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("森林榜单 · 偷我日榜", "alipay.antmember.forest.h5.queryTopEnergyRanking",
                        jo, "本轮不打榜单总览", "榜单=robRank/day");
                return;
            }
            if (!jo.has("friendRanking")) {
                return;
            }
            JSONArray friendRankings = jo.getJSONArray("friendRanking");
            for (int i = 0; i < (Math.max(friendRankings.length(), 3)); i++) {
                JSONObject friendRanking = friendRankings.getJSONObject(i);
                energySummation = friendRanking.optInt("energySummation", 0);
                if (energySummation == 0) {
                    break;
                }
                userId = friendRanking.optString("userId", null);
                dayenergySummationtop3 = dayenergySummationtop3 + "[" + UserIdMap.getMaskName(userId) + "]" + energySummation + "g;";
            }

            //获取偷我周榜top
            String weekenergySummationtop3 = "偷我周榜top3:";
            jo = new JSONObject(AntForestRpcCall.queryTopEnergyRanking("robRank", "week"));
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("森林榜单 · 偷我周榜", "alipay.antmember.forest.h5.queryTopEnergyRanking",
                        jo, "本轮不打榜单总览", "榜单=robRank/week");
                return;
            }
            if (!jo.has("friendRanking")) {
                return;
            }
            friendRankings = jo.getJSONArray("friendRanking");
            for (int i = 0; i < (Math.max(friendRankings.length(), 3)); i++) {
                JSONObject friendRanking = friendRankings.getJSONObject(i);
                energySummation = friendRanking.optInt("energySummation", 0);
                if (energySummation == 0) {
                    break;
                }
                userId = friendRanking.optString("userId", null);
                weekenergySummationtop3 = weekenergySummationtop3 + "[" + UserIdMap.getMaskName(userId) + "]" + energySummation + "g;";
            }
            String ForestInfo = "森林榜单🌳收取" + obtainTotal + "g;被收" + robbedTotal + "g;能量球" + bubblesNumber + "个;活力值" + totalVitalityAmount + ";当前能量" + currentEnergy + "g;证书" + totalCertCount + ";😡" + dayenergySummationtop3 + weekenergySummationtop3 + "😁日榜第" + dayrank + "名:" + dayenergySummation + "g;周榜第" + weekrank + "名:" + weekenergySummation + "g;总榜第" + totalrank + "名:" + totalenergySummation + "g;";
            ForestLog.runtime(ForestInfo);

        } catch (Throwable th) {
            Log.err(TAG, "forestEnergyInfo err:", th);
        }
    }

    /** 1V1 能量挑战收取：整段扫描（首屏+分页）是一批，队列收完出批汇总 */
    void collectPkEnergy() {
        int mark = localReportMark();
        CollectBatch batch = openScan("PK收取");
        try {
            JSONObject pkObject = new JSONObject(AntForestRpcCall.queryTopEnergyChallengeRanking());
            if (!ForestLog.resultCodeOk(pkObject)) {
                failQuery("PK榜收取 · 排行榜查询",
                        "alipay.antforest.forest.h5.queryTopEnergyChallengeRanking",
                        pkObject, "本轮不收PK能量", "阶段=排行榜查询");
                rep("PK::排行榜查询", false);
            } else {
                if (!pkObject.getString("rankMemberStatus").equals("JOIN")) {
                    taskCounted("PK::未加入排行榜", "PK榜收取", Log.Bucket.SKIPPED, "未加入PK排行榜");
                    return;
                }
                collectFriendsEnergy(pkObject, "PK");
                //继续处理靠后的PK好友
                JSONArray totalData = pkObject.optJSONArray("totalData");
                if (totalData == null || totalData.length() == 0) {
                    if (!reportedSince(mark)) {
                        taskCounted("PK::无可收", "PK榜收取", Log.Bucket.SKIPPED, "PK好友排行榜为空");
                    }
                    return;
                }
                List<String> pkIdList = new ArrayList<>();
                for (int pos = 20; pos < totalData.length(); pos++) {
                    JSONObject pkFriend = totalData.getJSONObject(pos);
                    String userId = pkFriend.getString("userId");
                    if (Objects.equals(userId, host.selfId)) {
                        continue; //如果是自己则跳过
                    }
                    pkIdList.add(userId);
                    if (pkIdList.size() == 20) {
                        collectFriendsEnergy(pkIdList, "PK");
                        pkIdList.clear();
                    }
                }
                if (!pkIdList.isEmpty()) {
                    collectFriendsEnergy(pkIdList, "PK");
                }
                // 收取是异步派发的，这里只能说遍历完了；成败由批汇总说，
                // 不再像旧写法那样先记一条假的成功（那会把全军覆没的一轮也报成部分完成）
                if (!reportedSince(mark)) {
                    taskCounted("PK::无可收", "PK榜收取", Log.Bucket.SKIPPED, "本轮没有可收的能量");
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(TAG, e);
            rep("PK::排行榜查询", false);
        } finally {
            closeScan(batch);
        }
    }

    /** 异步收取子任务结束回调：计数归零后唤醒宿主 run() 的等待 */
    void notifyMain() {
        if (host.taskCount.decrementAndGet() < 1) {
            synchronized (host) {
                host.notifyAll();
            }
        }
    }

    JSONObject querySelfHome() {
        JSONObject userHomeObject = null;
        try {
            long start = System.currentTimeMillis();
            userHomeObject = new JSONObject(AntForestRpcCall.queryHomePage());
            long end = System.currentTimeMillis();
            long serverTime = userHomeObject.getLong("now");
            // 对时偏差只反映本机时钟，喂给 offsetTimeMath 即可，不写日志
            AntForestV2.offsetTimeMath.nextInteger((int) ((start + end) / 2 - serverTime));
            //兼容组队模式
            if (AntForestTeam.isTeam(userHomeObject)) {
                JSONObject teamHomeResult = userHomeObject.optJSONObject("teamHomeResult");
                JSONObject mainMember = teamHomeResult != null ? teamHomeResult.optJSONObject("mainMember") : null;
                //取出组队模式下的selfHomeObject
                if (mainMember != null) {
                    Iterator<String> keyIterator = mainMember.keys();
                    while (keyIterator.hasNext()) {
                        String key = keyIterator.next();
                        Object value = mainMember.get(key);
                        //将道具卡详情存为一般森林主页格式，以便统一解析
                        if (key.equals("usingUserProps")) {
                            key = "usingUserPropsNew";
                        }
                        userHomeObject.put(key, value);
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        return userHomeObject;
    }

    JSONObject queryFriendHome(String userId) {
        JSONObject userHomeObject = null;
        try {
            long start = System.currentTimeMillis();
            userHomeObject = new JSONObject(AntForestRpcCall.queryFriendHomePage(userId));
            long end = System.currentTimeMillis();
            long serverTime = userHomeObject.getLong("now");
            AntForestV2.offsetTimeMath.nextInteger((int) ((start + end) / 2 - serverTime));
            // 对时偏差喂给 offsetTimeMath 即可，不写日志
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        return userHomeObject;
    }

    JSONObject collectSelfEnergy() {
        CollectBatch batch = openScan("收取能量");
        try {
            JSONObject selfHomeObject = querySelfHome();
            if (selfHomeObject != null) {
                if (AntForestGame.isWhackMoleClosed()) {
                    JSONObject propertiesObject = selfHomeObject.optJSONObject("properties");
                    if (propertiesObject != null) {
                        if (Objects.equals("Y", propertiesObject.optString("whackMole"))) {
                            if (WhackMole.closeWhackMole()) {
                                ForestLog.result("6秒拼手速关闭成功");
                            } else {
                                ForestLog.result("6秒拼手速关闭失败");
                            }
                        }
                    }
                }
                String nextAction = selfHomeObject.optString("nextAction");
                if ("WhackMole".equalsIgnoreCase(nextAction)) {
                    ForestLog.runtime("检测到6秒拼手速强制弹窗，先执行拼手速");
                    AntForestGame.checkAndHandleWhackMole();
                }
                return collectUserEnergy(UserIdMap.getCurrentUid(), selfHomeObject, "ordinary", batch);
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        } finally {
            closeScan(batch);
        }
        return null;
    }

    JSONObject collectFriendEnergy(String userId, String getType, CollectBatch batch) {
        if (AntForestV2.hasErrorWait) {
            return null;
        }
        try {
            JSONObject userHomeObject = queryFriendHome(userId);
            if (userHomeObject != null) {
                return collectUserEnergy(userId, userHomeObject, getType, batch);
            }
            // 主页没查到（请求/解析异常，堆栈已进异常日志）：算这一批的失败人数，
            // 不再像旧写法那样静默当没这个人
            ForestLog.runtime("好友主页查询失败[" + UserIdMap.getMaskName(userId) + "]，本批记失败1人");
            batchHomeFail(batch, userId);
        } catch (Throwable t) {
            Log.printStackTrace(t);
            batchHomeFail(batch, userId);
        }
        return null;
    }

    JSONObject collectUserEnergy(String userId, JSONObject userHomeObject, String getType,
                                 CollectBatch batch) {
        try {
            if (!ForestLog.resultCodeOk(userHomeObject)) {
                failQuery("收取能量 · 主页查询",
                        Objects.equals(userId, host.selfId)
                                ? "alipay.antforest.forest.h5.queryHomePage"
                                : "alipay.antforest.forest.h5.queryFriendHomePage",
                        userHomeObject, "跳过该好友本批收取",
                        "好友=" + UserIdMap.getMaskName(userId));
                batchHomeFail(batch, userId);
                return userHomeObject;
            }

            long serverTime = userHomeObject.getLong("now");
            boolean isSelf = Objects.equals(userId, host.selfId);
            String userName;
            String logName;
            boolean isCollectEnergy;
            //默认收炸弹能量
            boolean isBombCollectenergy = true;
            if (getType.equals("PK")) {
                JSONObject userBaseInfo = userHomeObject.getJSONObject("userBaseInfo");
                userName = userBaseInfo.optString("displayName") + "(PK森友)";
                logName = UserIdMap.getMaskName(userId) + "(PK森友)";
                isCollectEnergy = ExecContext.isUnitSelected("pkEnergy");
            } else {
                userName = UserIdMap.getMaskName(userId);
                logName = userName;
                isCollectEnergy = ExecContext.isUnitSelected("collectEnergy")
                        && ExecContext.switchOn(host.collectEnergy, "collectEnergy")
                        && !host.dontCollectMap.contains(userId);
            }

            if (isSelf) {
                ForestLog.runtime("进入[" + logName + "]的蚂蚁森林");
                updateUsingPropsEndTime(userHomeObject);
            } else {
                if (isCollectEnergy) {
                    JSONArray jaProps = userHomeObject.getJSONArray("usingUserPropsNew");
                    for (int i = 0; i < jaProps.length(); i++) {
                        JSONObject joProp = jaProps.getJSONObject(i);
                        if (Objects.equals("shield", joProp.getString("propGroup"))) {
                            if (joProp.getLong("endTime") > serverTime) {
                                ForestLog.runtime("[" + logName + "]能量罩保护到[" + TimeUtil.getCommonDateS(joProp.getLong("endTime")) + "]");
                                isCollectEnergy = false;
                                JSONArray jaBubbles = userHomeObject.getJSONArray("bubbles");
                                for (int ii = 0; ii < jaBubbles.length(); ii++) {
                                    JSONObject canbubble = jaBubbles.getJSONObject(ii);
                                    long bubbleId = canbubble.getLong("id");
                                    switch (AntForestV2.CollectStatus.valueOf(canbubble.getString("collectStatus"))) {
                                        case AVAILABLE:
                                            break;
                                        case WAITING:
                                            long produceTime = canbubble.getLong("produceTime");
                                            //如果保护罩不能覆盖能量成熟时间
                                            if (produceTime < joProp.getLong("endTime")) {
                                                break;
                                            }
                                            if (host.checkIntervalInt + host.checkIntervalInt / 2 > produceTime - serverTime) {
                                                if (host.hasChildTask(getBubbleTimerTid(userId, bubbleId))) {
                                                    break;
                                                }
                                                host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName, logName, getType));
                                                ForestLog.runtime("[" + logName + "]能量保护罩时间[" + TimeUtil.getCommonDate(joProp.getLong("endTime")) + "]未覆盖能量球成熟时间[" + TimeUtil.getCommonDate(produceTime) + "]");
                                                ForestLog.runtime("添加蹲点收取[" + logName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                            } else {
                                                ForestLog.runtime("用户[" + logName + "]能量成熟时间: " + TimeUtil.getCommonDate(produceTime));
                                            }
                                            break;
                                    }
                                }
                                break;
                            }
                        }
                        if (Objects.equals("energyBombCard", joProp.getString("propGroup"))) {
                            if (joProp.getLong("endTime") > serverTime) {
                                ForestLog.runtime("[" + logName + "]使用了炸弹卡");
                                if (userHomeObject.has("bubbles")) {
                                    JSONArray jaBubbles = userHomeObject.getJSONArray("bubbles");
                                    for (int ii = 0; ii < jaBubbles.length(); ii++) {
                                        JSONObject Bombubble = jaBubbles.getJSONObject(ii);
                                        int remainEnergy = Bombubble.optInt("remainEnergy");
                                        //存在小于预设值
                                        if (remainEnergy < host.CollectBombEnergyLimit.getValue()) {
                                            isBombCollectenergy = false;
                                        } else {
                                            ForestLog.runtime("[" + logName + "]炸弹能量[" + remainEnergy + "g]>设定值[" + host.CollectBombEnergyLimit.getValue() + "g]");
                                            isBombCollectenergy = true;
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!isBombCollectenergy) {
                isCollectEnergy = false;
            }

            if (isCollectEnergy) {
                JSONArray jaBubbles = userHomeObject.getJSONArray("bubbles");
                List<Long> bubbleIdList = new ArrayList<>();
                int skippedSelfBubbles = 0;
                for (int i = 0; i < jaBubbles.length(); i++) {
                    JSONObject bubble = jaBubbles.getJSONObject(i);
                    // 小号模式：只收被复活能量——跳过自己主页的普通能量球，留待过期后由大号复活；
                    // 复活球不在 bubbles 里，走 wateringBubbles（bizType=fuhuo）→ collectRebornEnergy 独立通道，不受影响。
                    // 队列（AVAILABLE）与蹲点添加（WAITING）都在本循环里，一处拦截即覆盖两处。
                    if (isSelf && host.onlyCollectRevivedSelfEnergy.getValue()) {
                        skippedSelfBubbles++;
                        continue;
                    }
                    int remainEnergy = bubble.optInt("remainEnergy");
                    long bubbleId = bubble.getLong("id");
                    switch (AntForestV2.CollectStatus.valueOf(bubble.getString("collectStatus"))) {
                        case AVAILABLE:
                            //用阈值判断单个能量球需收取情况
                            if (host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.ALL) {
                                bubbleIdList.add(bubbleId);
                            } else if ((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.OVER_THRESHOLD) && (remainEnergy >= host.CollectSelfEnergyThreshold.getValue())) {
                                bubbleIdList.add(bubbleId);
                            } else if (((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.BELOW_THRESHOLD) && (remainEnergy <= host.CollectSelfEnergyThreshold.getValue()))) {
                                bubbleIdList.add(bubbleId);
                            }
                            break;
                        case WAITING:
                            long produceTime = bubble.getLong("produceTime");
                            if (host.checkIntervalInt + host.checkIntervalInt / 2 > produceTime - serverTime) {
                                if (host.hasChildTask(getBubbleTimerTid(userId, bubbleId))) {
                                    break;
                                }
                                if (host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.ALL) {
                                    host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName, logName, getType));
                                    ForestLog.runtime("添加蹲点收取[" + logName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                } else if ((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.OVER_THRESHOLD) && (remainEnergy >= host.CollectSelfEnergyThreshold.getValue())) {
                                    host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName, logName, getType));
                                    ForestLog.runtime("添加蹲点收取[" + logName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                } else if (((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.BELOW_THRESHOLD) && (remainEnergy <= host.CollectSelfEnergyThreshold.getValue()))) {
                                    host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName, logName, getType));
                                    ForestLog.runtime("添加蹲点收取[" + logName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                }
                            } else {
                                ForestLog.runtime("用户[" + logName + "]能量成熟时间: " + TimeUtil.getCommonDate(produceTime));
                            }
                            break;
                    }
                }
                if (isSelf && host.onlyCollectRevivedSelfEnergy.getValue() && skippedSelfBubbles > 0) {
                    ForestLog.runtime("小号模式：跳过自己能量球[" + skippedSelfBubbles + "]个，只收被复活能量");
                }
                // 组队模式下走逐个收取，避免批量收取在合种场景下异常；
                // 直接复用已查询的 userHomeObject 判定组队状态，不再额外请求首页。
                if (host.batchRobEnergy.getValue() && (host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.ALL) && !AntForestTeam.isTeam(userHomeObject)) {
                    Iterator<Long> iterator = bubbleIdList.iterator();
                    List<Long> batchBubbleIdList = new ArrayList<>();
                    while (iterator.hasNext()) {
                        batchBubbleIdList.add(iterator.next());
                        if (batchBubbleIdList.size() >= 6) {
                            collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectBatchEnergyRpcEntity(userId, batchBubbleIdList)), userName, logName, batch);
                            batchBubbleIdList = new ArrayList<>();
                        }
                    }
                    int size = batchBubbleIdList.size();
                    if (size > 0) {
                        if (size == 1) {
                            collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectEnergyRpcEntity(null, userId, batchBubbleIdList.get(0))), userName, logName, batch);
                        } else {
                            collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectBatchEnergyRpcEntity(userId, batchBubbleIdList)), userName, logName, batch);
                        }
                    }
                } else {
                    for (Long bubbleId : bubbleIdList) {
                        collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectEnergyRpcEntity(null, userId, bubbleId)), userName, logName, batch);
                    }
                }
            }

            return userHomeObject;
        } catch (Throwable t) {
            Log.err(TAG, "collectUserEnergy err:", t);
            batchHomeFail(batch, userId);
        }
        return null;
    }

    void collectFriendsEnergy(List<String> idList, String getType) {
        CollectBatch batch = openScan("PK".equals(getType) ? "PK收取" : "收取能量");
        try {
            if (AntForestV2.hasErrorWait) {
                return;
            }
            collectFriendsEnergy(new JSONObject(AntForestRpcCall.fillUserRobFlag(new JSONArray(idList).toString())), getType);
        } catch (Exception e) {
            Log.printStackTrace(e);
            rep("查询::好友能量标记", false);
        } finally {
            closeScan(batch);
        }
    }

    void collectFriendsEnergy(JSONObject friendsObject, String getType) {
        CollectBatch batch = openScan("PK".equals(getType) ? "PK收取" : "收取能量");
        try {
            if (AntForestV2.hasErrorWait) {
                return;
            }
            JSONArray jaFriendRanking = friendsObject.optJSONArray("friendRanking");
            if (jaFriendRanking == null) {
                // 回包里没有好友列表是查询没成，不等于好友都没能量
                failQuery("收取能量 · 好友能量标记",
                        "alipay.antforest.forest.h5.fillUserRobFlag",
                        friendsObject, "本批不扫好友", "阶段=好友列表查询");
                rep("查询::好友能量标记", false);
                return;
            }
            for (int i = 0, len = jaFriendRanking.length(); i < len; i++) {
                try {
                    JSONObject friendObject = jaFriendRanking.getJSONObject(i);
                    String userId = friendObject.getString("userId");
                    if (Objects.equals(userId, host.selfId)) {
                        continue;
                    }
                    JSONObject userHomeObject = null;
                    if (getType.equals("PK")) {
                        boolean collectEnergy = true;
                        if (!friendObject.optBoolean("canCollectEnergy")) {
                            long canCollectLaterTime = friendObject.getLong("canCollectLaterTime");
                            if (canCollectLaterTime <= 0 || (canCollectLaterTime - System.currentTimeMillis() > host.checkIntervalInt)) {
                                collectEnergy = false;
                            }
                        }
                        if (collectEnergy) {
                            userHomeObject = collectFriendEnergy(userId, getType, batch);
                        }
                    } else {
                        if (ExecContext.isUnitSelected("collectEnergy")
                                && ExecContext.switchOn(host.collectEnergy, "collectEnergy")
                                && !host.dontCollectMap.contains(userId)) {
                            boolean collectEnergy = true;
                            if (!friendObject.optBoolean("canCollectEnergy")) {
                                long canCollectLaterTime = friendObject.getLong("canCollectLaterTime");
                                if (canCollectLaterTime <= 0 || (canCollectLaterTime - System.currentTimeMillis() > host.checkIntervalInt)) {
                                    collectEnergy = false;
                                }
                            }
                            if (collectEnergy) {
                                userHomeObject = collectFriendEnergy(userId, getType, batch);
                            }
                        }

                        // 复活是消耗型：弹窗轮只认勾选，动作配置不绕；protectBubble 是次数用尽标记，永不绕
                        if (ExecContext.isUnitSelected("helpFriendCollectType")
                                && host.helpFriendCollectType.getValue() != AntForestV2.HelpFriendCollectType.NONE && friendObject.optBoolean("canProtectBubble") && !Status.hasFlagToday("forest::protectBubble")) {
                            boolean isHelpCollect = host.helpFriendCollectList.getValue().contains(userId);
                            if (host.helpFriendCollectType.getValue() != AntForestV2.HelpFriendCollectType.HELP) {
                                isHelpCollect = !isHelpCollect;
                            }
                            if (isHelpCollect) {
                                if (userHomeObject == null) {
                                    userHomeObject = queryFriendHome(userId);
                                }
                                if (userHomeObject != null) {
                                    protectFriendEnergy(userHomeObject, batch);
                                }
                            }
                        }
                        if (ExecContext.isUnitSelected("collectGiftBox")
                                && ExecContext.switchOn(host.collectGiftBox, "collectGiftBox")
                                && friendObject.getBoolean("canCollectGiftBox")) {
                            if (userHomeObject == null) {
                                userHomeObject = queryFriendHome(userId);
                            }
                            if (userHomeObject != null) {
                                collectGiftBox(userHomeObject, batch);
                            }
                        }
                    }
                } catch (Exception t) {
                    Log.err(TAG, "collectFriendEnergy err:", t);
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        } finally {
            closeScan(batch);
        }
    }

    void collectGiftBox(JSONObject userHomeObject, CollectBatch batch) {
        try {
            JSONObject giftBoxInfo = userHomeObject.optJSONObject("giftBoxInfo");
            JSONObject userEnergy = userHomeObject.optJSONObject("userEnergy");
            String userId = userEnergy == null ? UserIdMap.getCurrentUid() : userEnergy.optString("userId");
            if (giftBoxInfo != null) {
                JSONArray giftBoxList = giftBoxInfo.optJSONArray("giftBoxList");
                if (giftBoxList != null && giftBoxList.length() > 0) {
                    for (int ii = 0; ii < giftBoxList.length(); ii++) {
                        try {
                            JSONObject giftBox = giftBoxList.getJSONObject(ii);
                            String giftBoxId = giftBox.getString("giftBoxId");
                            String title = giftBox.getString("title");
                            JSONObject giftBoxResult = new JSONObject(AntForestRpcCall.collectFriendGiftBox(giftBoxId, userId));
                            if (!ForestLog.resultCodeOk(giftBoxResult)) {
                                failQuery("礼盒能量 · 领取",
                                        "alipay.antforest.forest.h5.collectFriendGiftBox",
                                        giftBoxResult, "跳过该礼盒",
                                        "好友=" + UserIdMap.getMaskName(userId) + "；礼盒=" + title);
                                synchronized (batch) {
                                    batch.giftFail++;
                                }
                                continue;
                            }
                            int energy = giftBoxResult.optInt("energy", 0);
                            ForestLog.runtime("礼盒能量[" + UserIdMap.getMaskName(userId) + "-" + title + "]#" + energy + "g");
                            Statistics.addData(Statistics.DataType.COLLECTED, energy);
                            synchronized (batch) {
                                batch.giftOk++;
                                batch.giftGrams += energy;
                            }
                            Log.addReward("能量g", energy);
                        } catch (Throwable t) {
                            Log.printStackTrace(t);
                            synchronized (batch) {
                                batch.giftFail++;
                            }
                            break;
                        } finally {
                            TimeUtil.sleep(500);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    void protectFriendEnergy(JSONObject userHomeObject, CollectBatch batch) {
        try {
            JSONArray wateringBubbles = userHomeObject.optJSONArray("wateringBubbles");
            JSONObject userEnergy = userHomeObject.optJSONObject("userEnergy");
            String userId = userEnergy == null ? UserIdMap.getCurrentUid() : userEnergy.optString("userId");
            if (wateringBubbles != null && wateringBubbles.length() > 0) {
                for (int j = 0; j < wateringBubbles.length(); j++) {
                    try {
                        JSONObject wateringBubble = wateringBubbles.getJSONObject(j);
                        if (!Objects.equals("fuhuo", wateringBubble.getString("bizType"))) {
                            continue;
                        }
                        if (wateringBubble.getJSONObject("extInfo").optInt("restTimes", 0) == 0) {
                            Status.flagToday("forest::protectBubble");
                        }
                        if (!wateringBubble.getBoolean("canProtect")) {
                            continue;
                        }
                        int fullEnergy = wateringBubble.optInt("fullEnergy", 0);
                        if (fullEnergy < host.helpFriendCollectListLimit.getValue()) {
                            continue;
                        }
                        JSONObject joProtect = new JSONObject(AntForestRpcCall.protectBubble(userId));
                        if (!ForestLog.resultCodeOk(joProtect)) {
                            failQuery("复活能量 · 复活",
                                    "alipay.antforest.forest.h5.protectBubble",
                                    joProtect, "跳过该好友",
                                    "好友=" + UserIdMap.getMaskName(userId));
                            synchronized (batch) {
                                batch.protectFail++;
                            }
                            continue;
                        }
                        int vitalityAmount = joProtect.optInt("vitalityAmount", 0);

                        ForestLog.runtime("复活能量[" + UserIdMap.getMaskName(userId) + "-" + fullEnergy + "g]"
                                + (vitalityAmount > 0 ? "#活力值+" + vitalityAmount : ""));
                        AntForestV2.totalHelpCollected += fullEnergy;
                        Statistics.addData(Statistics.DataType.HELPED, fullEnergy);
                        synchronized (batch) {
                            batch.protectOk++;
                            batch.protectGrams += fullEnergy;
                            batch.protectVitality += vitalityAmount;
                        }
                        // fullEnergy 是好友被复活的能量、不是自己的收益，自己拿到的只有活力值
                        Log.addReward("活力值", vitalityAmount);

                        break;
                    } catch (Throwable t) {
                        Log.printStackTrace(t);
                        synchronized (batch) {
                            batch.protectFail++;
                        }
                        break;
                    } finally {
                        TimeUtil.sleep(500);
                    }
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    void collectEnergy(CollectEnergyEntity collectEnergyEntity, String username,
                       String logName, CollectBatch batch) {
        collectEnergy(collectEnergyEntity, false, username, logName,
                ExecContext.snapshot(), batchBeginUnit(batch, collectEnergyEntity.getUserId(), logName));
    }

    void collectEnergy(CollectEnergyEntity collectEnergyEntity, Boolean joinThread, String username,
                       String logName, ExecContext.Snapshot execSnapshot, CollectUnit unit) {
        // 一个派发单元（一颗球/一批球）一个批次名额：重试复用同一实体同一单元，
        // 双击也是同一单元的延续，定论只算一次；批汇总在队列全部定论时出。
        // 派发时批先报待处理——收取在子任务里异步跑，配置项那段先结束，
        // 记了待处理完成行才不会说未上报，轮末宿主补一段出累计。
        // 蹲点收取到点时原轮多半已封口，定论转轮外汇总，批汇总照出。
        if (AntForestV2.hasErrorWait) {
            ForestLog.runtime("收取跳过[" + logName + "]：异常等待中");
            batchSettle(unit, Log.Bucket.SKIPPED);
            return;
        }
        Runnable runnable = () -> {
            try {
                String userId = collectEnergyEntity.getUserId();
                RpcEntity rpcEntity = collectEnergyEntity.getRpcEntity();
                boolean needDouble = collectEnergyEntity.getNeedDouble();
                boolean needRetry = collectEnergyEntity.getNeedRetry();
                int tryCount = collectEnergyEntity.addTryCount();
                int collected = 0;
                long startTime;
                synchronized (host.collectEnergyLockLimit) {
                    long sleep;
                    if (needDouble) {
                        collectEnergyEntity.unsetNeedDouble();
                        sleep = host.doubleCollectIntervalEntity.getInterval() - System.currentTimeMillis() + host.collectEnergyLockLimit.get();
                    } else if (needRetry) {
                        collectEnergyEntity.unsetNeedRetry();
                        sleep = host.retryIntervalInt - System.currentTimeMillis() + host.collectEnergyLockLimit.get();
                    } else {
                        sleep = host.collectIntervalEntity.getInterval() - System.currentTimeMillis() + host.collectEnergyLockLimit.get();
                    }
                    if (sleep > 0) {
                        TimeUtil.sleep(sleep);
                    }
                    startTime = System.currentTimeMillis();
                    host.collectEnergyLockLimit.setForce(startTime);
                }
                if (Status.hasFlagToday(AntForestV2.FLAG_FOREST_PUNISHED)) {
                    ForestLog.runtime("收取跳过[" + logName + "]：蚂蚁森林今日被封控静默");
                    batchSettle(unit, Log.Bucket.SKIPPED);
                    return;
                }
                ApplicationHook.requestObject(rpcEntity, 0, 0);
                long spendTime = System.currentTimeMillis() - startTime;
                if (host.balanceNetworkDelay.getValue()) {
                    host.delayTimeMath.nextInteger((int) (spendTime / 3));
                }
                if (rpcEntity.getHasError()) {
                    String errorCode = (String) XHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                    if (Objects.equals("1004", errorCode)) {
                        if (BaseModel.getWaitWhenException().getValue() > 0) {
                            long waitTime = System.currentTimeMillis() + BaseModel.getWaitWhenException().getValue();
                            RuntimeInfo.getInstance().put(RuntimeInfo.RuntimeInfoKey.ForestPauseTime, waitTime);
                            NotificationUtil.updateStatusText("异常");
                            ForestLog.runtime("触发异常,等待至" + TimeUtil.getCommonDate(waitTime));
                            AntForestV2.hasErrorWait = true;
                            batchSettle(unit, Log.Bucket.PENDING);
                            return;
                        }
                        TimeUtil.sleep(600 + RandomUtil.delay());
                    }
                    if (tryCount < host.tryCountInt) {
                        ForestLog.runtime("收取失败[" + logName + "]：请求异常"
                                + (errorCode == null ? "" : "[" + errorCode + "]")
                                + "，第" + tryCount + "次尝试后重试");
                        collectEnergyEntity.setNeedRetry();
                        collectEnergy(collectEnergyEntity, false, username, logName, execSnapshot, unit);
                    } else {
                        ForestLog.diagnose("收取能量 · 收取", "alipay.antmember.forest.h5.collectEnergy",
                                errorCode == null ? "RPC_ERROR" : errorCode,
                                "收取请求异常，重试" + tryCount + "次仍失败",
                                String.valueOf(rpcEntity.getResponseString()),
                                "本批记失败1人", false,
                                "好友=" + logName + "；尝试=" + tryCount + "次", "", "");
                        batchSettle(unit, Log.Bucket.FAILED);
                    }
                    return;
                }
                JSONObject jo = new JSONObject(rpcEntity.getResponseString());
                String resultCode = jo.getString("resultCode");
                if (!"SUCCESS".equalsIgnoreCase(resultCode)) {
                    if ("PARAM_ILLEGAL2".equals(resultCode)) {
                        ForestLog.runtime("[" + logName + "]能量已被收取,取消重试 错误:"
                                + jo.optString("resultDesc", ""));
                        // 球被别人抢先收走了，不是我们收失败
                        batchSettle(unit, Log.Bucket.SKIPPED);
                        return;
                    }
                    if ("USER_HAS_BEEN_PUNISHED".equals(resultCode)) {
                        // XR 天级封控静默：当天森林能量组停跑，次日自动恢复
                        Status.flagToday(AntForestV2.FLAG_FOREST_PUNISHED, UserIdMap.getCurrentUid());
                        ForestLog.runtime("蚂蚁森林被封控，今日静默跳过能量任务");
                        batchSettle(unit, Log.Bucket.SKIPPED);
                        return;
                    }
                    String resultDesc = jo.optString("resultDesc", "");
                    if (resultDesc.contains("手速") || resultDesc.contains("太频繁") || resultDesc.contains("稍后再试")) {
                        boolean peak = TimeUtil.isEnergyPeakTime();
                        long coolDown = peak ? 4500L + RandomUtil.nextInt(0, 3000) : 2500L + RandomUtil.nextInt(0, 2000);
                        ForestLog.runtime("[" + logName + "]限流提示[" + resultDesc + "]冷却"
                                + (coolDown / 1000) + "秒后重试");
                        TimeUtil.sleep(coolDown);
                    }
                    if (tryCount < host.tryCountInt) {
                        ForestLog.runtime("收取失败[" + logName + "]：" + resultDesc
                                + "，第" + tryCount + "次尝试后重试");
                        collectEnergyEntity.setNeedRetry();
                        collectEnergy(collectEnergyEntity, false, username, logName, execSnapshot, unit);
                    } else {
                        // 最终失败才进长诊断（原始返回只进异常）；预期业务失败只进运行
                        failQuery("收取能量 · 收取", "alipay.antmember.forest.h5.collectEnergy",
                                jo, "重试" + tryCount + "次仍失败，本批记失败1人",
                                "好友=" + logName + "；尝试=" + tryCount + "次");
                        batchSettle(unit, Log.Bucket.FAILED);
                    }
                    return;
                }

                JSONArray jaBubbles = jo.getJSONArray("bubbles");

                int jaBubbleLength = jaBubbles.length();
                if (jaBubbleLength > 1) {
                    List<Long> newBubbleIdList = new ArrayList<>();
                    for (int i = 0; i < jaBubbleLength; i++) {
                        JSONObject bubble = jaBubbles.getJSONObject(i);
                        if (bubble.getBoolean("canBeRobbedAgain")) {
                            newBubbleIdList.add(bubble.getLong("id"));
                        }
                        collected += bubble.getInt("collectedEnergy");
                    }
                    if (collected > 0) {
                        FriendWatch.friendWatch(userId, collected);
                        String bombSuffix = "";
                        if (jo.has("bombCardEffect")) {
                            JSONObject bombCardEffect = jo.getJSONObject("bombCardEffect");
                            bombSuffix = "被炸" + bombCardEffect.optInt("explodeEnergy", 0) + "g";
                        }
                        String str = "一键收取🪂[" + username + "]#" + collected + "g" + bombSuffix;
                        String logStr = "一键收取[" + logName + "]#" + collected + "g" + bombSuffix;
                        if (needDouble) {
                            ForestLog.runtime(logStr + "[双击]，收取耗时" + spendTime + "ms");
                            Toast.show(str + "[双击]");
                        } else {
                            ForestLog.runtime(logStr + "，收取耗时" + spendTime + "ms");
                            Toast.show(str);
                        }
                        AntForestV2.totalCollected += collected;
                        Statistics.addData(Statistics.DataType.COLLECTED, collected);
                        batchCollected(unit, collected);
                        Log.addReward("能量g", collected);
                    } else {
                        ForestLog.runtime("一键收取[" + logName + "]没有收到能量（服务端确认0g）");
                    }
                    if (!newBubbleIdList.isEmpty()) {
                        collectEnergyEntity.setRpcEntity(AntForestRpcCall.getCollectBatchEnergyRpcEntity(userId, newBubbleIdList));
                        collectEnergyEntity.setNeedDouble();
                        collectEnergyEntity.resetTryCount();
                        collectEnergy(collectEnergyEntity, false, username, logName, execSnapshot, unit);
                    } else {
                        batchSettle(unit, collected > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED);
                    }
                } else if (jaBubbleLength == 1) {
                    JSONObject bubble = jaBubbles.getJSONObject(0);
                    collected += bubble.getInt("collectedEnergy");
                    FriendWatch.friendWatch(userId, collected);
                    if (collected > 0) {
                        String bombSuffix = "";
                        if (jo.has("bombCardEffect")) {
                            JSONObject bombCardEffect = jo.getJSONObject("bombCardEffect");
                            bombSuffix = "被炸" + bombCardEffect.optInt("explodeEnergy", 0) + "g";
                        }
                        String str = "收取能量🪂[" + username + "]#" + collected + "g" + bombSuffix;
                        String logStr = "收取能量[" + logName + "]#" + collected + "g" + bombSuffix;
                        if (needDouble) {
                            ForestLog.runtime(logStr + "[双击]，收取耗时" + spendTime + "ms");
                            Toast.show(str + "[双击]");
                        } else {
                            ForestLog.runtime(logStr + "，收取耗时" + spendTime + "ms");
                            Toast.show(str);
                        }
                        AntForestV2.totalCollected += collected;
                        Statistics.addData(Statistics.DataType.COLLECTED, collected);
                        batchCollected(unit, collected);
                        Log.addReward("能量g", collected);
                    } else {
                        // 服务端回 SUCCESS 却给了 0g：这颗球到手时已经没能量了，记跳过不记失败
                        ForestLog.runtime("收取[" + logName + "]没有收到能量（服务端确认0g）");
                    }
                    if (bubble.getBoolean("canBeRobbedAgain")) {
                        collectEnergyEntity.setNeedDouble();
                        collectEnergyEntity.resetTryCount();
                        collectEnergy(collectEnergyEntity, false, username, logName, execSnapshot, unit);
                        return;
                    }
                    batchSettle(unit, collected > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED);
                    JSONObject userHome = collectEnergyEntity.getUserHome();
                    if (userHome == null) {
                        return;
                    }
                    String bizNo = userHome.optString("bizNo");
                    if (bizNo.isEmpty()) {
                        return;
                    }
                    if (execSnapshot.isUnitSelected("returnWater") && host.returnWater.isRawOn()) {
                        int returnCount = 0;
                        if (collected >= host.returnWater33.getValue()) {
                            returnCount = 33;
                        } else if (collected >= host.returnWater18.getValue()) {
                            returnCount = 18;
                        } else if (collected >= host.returnWater10.getValue()) {
                            returnCount = 10;
                        }
                        if (returnCount > 0) {
                            host.water.returnFriendWater(userId, bizNo, 1, returnCount);
                        }
                    }
                } else {
                    // 回包一颗球都没有：同样是到手时已没得收
                    ForestLog.runtime("收取[" + logName + "]回包没有能量球，记跳过");
                    batchSettle(unit, Log.Bucket.SKIPPED);
                }
            } catch (Exception e) {
                Log.err(TAG, "collectEnergy err:", e);
                batchSettle(unit, Log.Bucket.FAILED);
            } finally {
                Statistics.save();
                notifyMain();
            }
        };
        host.taskCount.incrementAndGet();
        if (joinThread) {
            runnable.run();
        } else {
            host.addChildTask(new ChildModelTask("CE|" + unit.batch.seq + "|" + runnable.hashCode(), "CE", runnable));
        }
    }

    void updateUsingPropsEndTime() throws JSONException {
        JSONObject joHomePage = new JSONObject(AntForestRpcCall.queryHomePage());
        TimeUtil.sleep(100);
        updateUsingPropsEndTime(joHomePage);
    }

    void updateUsingPropsEndTime(JSONObject joHomePage) {
        try {
            JSONArray ja = joHomePage.getJSONArray("loginUserUsingPropNew");
            if (ja.length() == 0) {
                ja = joHomePage.getJSONArray("usingUserPropsNew");
            }
            for (int i = 0; i < ja.length(); i++) {
                JSONObject jo = ja.getJSONObject(i);
                AntForestV2.usingProps.put(jo.getString("propGroup"), jo.getLong("endTime"));
            }
            host.forestExtensions();
        } catch (Throwable th) {
            Log.err(TAG, "updateUsingPropsEndTime err:", th);
        }
    }

    /**
     * 收取倍卡额外能量（本轮收尾调用）。倍卡额度是本轮收取行为累积出来的，
     * 先收只能收到上一轮攒下的部分，本轮领到的要等到下一轮；且好友能量是异步收取，
     * 必须等子任务跑完再查，否则查到的仍是未累积的旧值。
     */
    void collectRobExpandEnergy() {
        if (!ExecContext.isUnitSelected("collectRobExpandEnergyEnable")
                || !ExecContext.switchOn(host.collectRobExpandEnergyEnable, "collectRobExpandEnergyEnable")) {
            return;
        }
        int mark = localReportMark();
        try {
            // 复用 querySelfHome：组队版个人数据在 teamHomeResult.mainMember 下，直读根对象取不到道具
            JSONObject joHomePage = querySelfHome();
            if (joHomePage == null) {
                ForestLog.runtime("倍卡额外能量失败：自己主页没查到（堆栈见异常日志）");
                rep("倍卡::主页查询", false);
                return;
            }
            collectRobExpandEnergy(joHomePage);
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
            rep("倍卡::主页查询", false);
        }
        if (!reportedSince(mark)) {
            // 在用道具里没有翻倍卡（或卡的 extInfo 是空的）：本轮没得收
            taskCounted("倍卡::无在用卡", "倍卡额外能量", Log.Bucket.SKIPPED, "当前没有在用的翻倍卡");
        }
    }

    /** 从首页响应里取出在用的倍卡并收取 */
    void collectRobExpandEnergy(JSONObject joHomePage) {
        try {
            // 组队版首页把在用道具放在 usingUserProps（个人版在 loginUserUsingPropNew），三个字段都取
            JSONArray ja = joHomePage.optJSONArray("loginUserUsingPropNew");
            if (ja == null || ja.length() == 0) {
                ja = joHomePage.optJSONArray("usingUserPropsNew");
            }
            if (ja == null || ja.length() == 0) {
                ja = joHomePage.optJSONArray("usingUserProps");
            }
            if (ja == null) {
                taskCounted("倍卡::无在用卡", "倍卡额外能量", Log.Bucket.SKIPPED, "未在使用倍卡");
                return;
            }
            for (int i = 0; i < ja.length(); i++) {
                // 单个道具结构异常不能中断整轮扫描：逐项兜住，取不到字段按跳过处理
                try {
                    JSONObject jo = ja.optJSONObject(i);
                    if (jo == null || !AntForestV2.PropGroup.robExpandCard.name().equals(jo.optString("propGroup"))) {
                        continue;
                    }
                    collectRobExpandEnergy(jo.optString("extInfo"), jo.optString("propId"), jo.optString("propType"));
                } catch (Throwable th) {
                    Log.err(TAG, "collectRobExpandEnergy item err:", th);
                    rep("倍卡::道具解析", false);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
            rep("倍卡::道具解析", false);
        }
    }

    void collectRobExpandEnergy(String extInfo, String propId, String propType) {
        if (extInfo.isEmpty()) {
            return;
        }
        // 关闭"倍卡额外能量"开关：不收取额外能量
        if (!ExecContext.switchOn(host.collectRobExpandEnergyEnable, "collectRobExpandEnergyEnable")) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(extInfo);
            double leftEnergy = jo.optDouble("leftEnergy", 0);
            int threshold = host.collectRobExpandEnergy.getValue();
            // 开关开启：受数值限制，只有大于"倍卡额外能量"阈值才收取
            if (leftEnergy > threshold) {
                collectRobExpandEnergy(propId, propType);
            } else {
                // 被阈值拦下不是服务端行为，结果行写明便于区分"没进分支"与"服务端拒绝"
                taskCounted("倍卡::" + propId.hashCode(), "倍卡额外能量", Log.Bucket.SKIPPED,
                        "剩余" + leftEnergy + "g没超过阈值" + threshold + "g，先攒着");
            }
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
            rep("倍卡::" + propId.hashCode(), false);
        }
    }

    void collectRobExpandEnergy(String propId, String propType) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.collectRobExpandEnergy(propId, propType));
            if ("SUCCESS".equalsIgnoreCase(jo.optString("resultCode"))) {
                int collectEnergy = jo.optInt("collectEnergy");
                AntForestV2.totalCollected += collectEnergy;
                Statistics.addData(Statistics.DataType.COLLECTED, collectEnergy);
                taskCounted("倍卡::" + propId.hashCode(), "倍卡额外能量",
                        collectEnergy > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED,
                        "收取" + collectEnergy + "g");
                Log.addReward("能量g", collectEnergy);
                return;
            }
            // 额外能量不足整数部分是服务端正常提示：预期失败只进运行，结果行记跳过；
            // 非预期才交长诊断，原始返回只进异常
            failQuery("倍卡额外能量 · 收取", "alipay.antforest.forest.h5.collectRobExpandEnergy",
                    jo, "本轮不收额外能量", "阶段=倍卡收取");
            taskCounted("倍卡::" + propId.hashCode(), "倍卡额外能量", Log.Bucket.SKIPPED,
                    jo.optString("resultDesc"));
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
            rep("倍卡::" + propId.hashCode(), false);
        }
    }

    /** 医疗健康 / 电子小票：产出并收割绿色能量 */
    void queryForestEnergy(String scene) {
        String title = scene.equals("FEEDS") ? "绿色医疗" : "电子小票";
        int total = 0;
        boolean failed = false;
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.queryForestEnergy(scene));
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("医疗健康 · " + title + "查询", "alipay.iblib.channel.data",
                        jo, "本轮不收" + title, "场景=" + scene);
                taskCounted("医疗健康::" + scene, "医疗健康[" + title + "]",
                        Log.Bucket.FAILED, ForestLog.messageOf(jo));
                return;
            }
            jo = jo.getJSONObject("data").getJSONObject("response");
            JSONArray ja = jo.getJSONArray("energyGeneratedList");
            if (ja.length() > 0) {
                int harvested = harvestForestEnergy(scene, ja);
                if (harvested < 0) {
                    failed = true;
                } else {
                    total += harvested;
                }
            }
            int remainBubble = jo.optInt("remainBubble");
            for (int i = 0; i < remainBubble; i++) {
                ja = produceForestEnergy(scene);
                if (ja == null) {
                    failed = true;
                    break;
                }
                if (ja.length() == 0) {
                    break;
                }
                int harvested = harvestForestEnergy(scene, ja);
                if (harvested <= 0) {
                    // 原行为是收不到就收手；负数才是真失败，0 是这一茬没能量
                    failed = failed || harvested < 0;
                    break;
                }
                total += harvested;
                TimeUtil.sleep(1000);
            }
        } catch (Throwable th) {
            Log.err(TAG, "queryForestEnergy err:", th);
            failed = true;
        }
        if (total > 0) {
            taskCounted("医疗健康::" + scene, "医疗健康[" + title + "]",
                    Log.Bucket.SUCCESS, "收取" + total + "g");
            Log.addReward("能量g", total);
        } else if (failed) {
            taskCounted("医疗健康::" + scene, "医疗健康[" + title + "]",
                    Log.Bucket.FAILED, "产出或收割失败，详情见运行/异常日志");
        } else {
            taskCounted("医疗健康::" + scene, "医疗健康[" + title + "]",
                    Log.Bucket.SKIPPED, "本轮没有可收的能量");
        }
    }

    JSONArray produceForestEnergy(String scene) {
        JSONArray energyGeneratedList = new JSONArray();
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.produceForestEnergy(scene));
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("医疗健康 · 产出", "alipay.iblib.channel.data",
                        jo, "这一茬不产出", "场景=" + scene);
                return null;
            } else {
                JSONObject response = jo.optJSONObject("data") == null
                        ? null : jo.getJSONObject("data").optJSONObject("response");
                if (response != null) {
                    energyGeneratedList = response.optJSONArray("energyGeneratedList");
                    if (energyGeneratedList == null) {
                        energyGeneratedList = new JSONArray();
                    }
                    if (energyGeneratedList.length() > 0) {
                        String title = scene.equals("FEEDS") ? "绿色医疗" : "电子小票";
                        int cumulativeEnergy = response.optInt("cumulativeEnergy", 0);
                        ForestLog.runtime("医疗健康[" + title + "]产生" + cumulativeEnergy + "g能量");
                    }
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "produceForestEnergy err:", th);
            return null;
        }
        return energyGeneratedList;
    }

    /** @return 服务端确认收到的克数；0 表示这一茬没能量，-1 表示请求或解析真失败了 */
    int harvestForestEnergy(String scene, JSONArray bubbles) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.harvestForestEnergy(scene, bubbles));
            if (!ForestLog.resultCodeOk(jo)) {
                failQuery("医疗健康 · 收割", "alipay.iblib.channel.data",
                        jo, "这一茬没收成", "场景=" + scene);
                return -1;
            }
            jo = jo.getJSONObject("data").getJSONObject("response");
            int collectedEnergy = jo.getInt("collectedEnergy");
            if (collectedEnergy > 0) {
                String title = scene.equals("FEEDS") ? "绿色医疗" : "电子小票";
                ForestLog.runtime("医疗健康[" + title + "]收取" + collectedEnergy + "g能量");
                AntForestV2.totalCollected += collectedEnergy;
                Statistics.addData(Statistics.DataType.COLLECTED, collectedEnergy);
                return collectedEnergy;
            }
            return 0;
        } catch (Throwable th) {
            Log.err(TAG, "harvestForestEnergy err:", th);
        }
        return -1;
    }

    /** 能量球成熟前的蹲点收取任务：按服务端成熟时间提前 {@code advanceTimeInt} 触发 */
    class BubbleTimerTask extends ChildModelTask {

        private final String userId;

        private final long bubbleId;

        private final long produceTime;
        private final String userName;
        private final String logName;
        private final String getType;
        /** 创建蹲点时那一轮的选择快照：到点触发时原轮选择多半已清，不能现读 */
        private final ExecContext.Snapshot execSnapshot = ExecContext.snapshot();

        BubbleTimerTask(String ui, long bi, long pt, String un, String ln, String gt) {
            super(getBubbleTimerTid(ui, bi), pt - host.advanceTimeInt);
            userId = ui;
            bubbleId = bi;
            produceTime = pt;
            userName = un;
            logName = ln;
            getType = gt;
        }

        @Override
        public Runnable setRunnable() {
            return () -> {
                // 小号模式：开开关前已排好的蹲点任务，到时间也不再收自己的球
                // （蹲点触发时直接调收取接口，不经过收球循环，循环里的拦截拦不住它）。
                if (Objects.equals(userId, host.selfId) && host.onlyCollectRevivedSelfEnergy.getValue()) {
                    ForestLog.runtime("小号模式：跳过蹲点收取[" + logName + "]，只收被复活能量");
                    return;
                }
                if (execSnapshot.isPopupRound() && !execSnapshot.isUnitSelected("collectEnergy")
                        && !execSnapshot.isUnitSelected("pkEnergy")) {
                    ForestLog.runtime("跳过蹲点收取[" + logName + "]：创建那轮没选收集能量/PK榜");
                    return;
                }
                int averageInteger = AntForestV2.offsetTimeMath.getAverageInteger();
                long readyTime = produceTime - host.advanceTimeInt + averageInteger - host.delayTimeMath.getAverageInteger() - System.currentTimeMillis() + 70;
                if (readyTime > 0) {
                    try {
                        Thread.sleep(readyTime);
                    } catch (InterruptedException e) {
                        ForestLog.runtime("终止[" + logName + "]蹲点收取任务");
                        return;
                    }
                }
                ForestLog.runtime("执行蹲点收取[" + logName + "]时差[" + averageInteger + "]ms提前[" + host.advanceTimeInt + "]ms");
                // 蹲点单独一批：自己包配置项段（原轮多半已封口，定论转轮外汇总），
                // 队列（重试/双击）收完出蹲点批汇总，不并入扫描批
                CollectBatch batch = new CollectBatch("蹲点收取");
                synchronized (batch) {
                    batch.scanDepth = 1;
                }
                boolean pk = "PK".equals(getType);
                Log.configItem(pk ? "PK榜收取" : "收集能量", pk ? "pkEnergy" : "collectEnergy",
                        () -> {
                            collectEnergy(new CollectEnergyEntity(userId, null,
                                            AntForestRpcCall.getCollectEnergyRpcEntity(null, userId, bubbleId)),
                                    false, userName, logName, execSnapshot,
                                    batchBeginUnit(batch, userId, logName));
                            closeScan(batch);
                        });
            };
        }
    }

    static String getBubbleTimerTid(String ui, long bi) {
        return "BT|" + ui + "|" + bi;
    }

    private JSONObject queryRankingWithRetry(String rankType, String period) throws Exception {
        String raw = AntForestRpcCall.queryTopEnergyRanking(rankType, period);
        JSONObject jo = raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        if (!jo.has("myself")) {
            TimeUtil.sleep(1000L);
            raw = AntForestRpcCall.queryTopEnergyRanking(rankType, period);
            jo = raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        }
        return jo;
    }
}
