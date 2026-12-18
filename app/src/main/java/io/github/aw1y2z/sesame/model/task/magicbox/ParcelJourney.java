package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 包裹游历（我的快递 → 包裹游历裹粒橙）自动化。
 * <p>
 * 2026-12-11 原样移植自 Sesame-F（{@code AntMember.ParcelJourney}，F 2026-11-17 真机抓包）：
 * 1) {@code alipay.mobile.logisticsinteraction.game.parcelMap.receiveAllRewards}
 *    —— 一键领完全部包裹奖励，body 为空对象；
 * 2) {@code alipay.promoprod.task.listQuery} + {@code alipay.promoprod.applet.trigger}
 *    —— 「攒芝麻粒」任务：报名(signup) + 发奖(send) 两段式，奖励当场到账
 *    （抓到的即时发奖标志：{@code TASK_MORPHO_DETAIL.immediateClaim=true}），
 *    实测完全不需要真的去逛。
 * <p>
 * 3) {@code alipay.mobile.logisticsinteraction.game.parcelMap.queryTaskRewards}
 *    + {@code alipay.mobile.logisticsinteraction.account.queryPointAccount}
 *    —— 查询待领裹力橙与账户余额，用于核对实得数量、补领重试。
 * <p>
 * 4) 连续向前冲（棋盘格）：{@code board.list} 发现可报名棋盘组 →
 *    {@code board.signup} 报名 → {@code board.queryLatest} 取 orderId →
 *    {@code board.roll}（一次掷 rollTimesMax 次骰子，走格拿碎片/裹力橙/道具）→
 *    进度 100% 后 {@code board.grant} 领取主奖励（0.2 元红包）。
 *    掷出的碎片与裹力橙进入 parcelMap，棋局结束后再一键领取一次。
 * <p>
 * 与 F 的差别（只改适配层，不改逻辑）：
 * - 日志改走 {@code Log.magicBox}（魔盒日志），不再写运行日志/其他日志；
 * - F 的 {@code Log.n(x)}（仅 Integer 转字符串）在 mod 里不存在，直接用 int 拼接；
 * - {@code UserIdMap.getCurrentUid()} 是 Lombok 生成、本地 javac 看不见，改用
 *   {@code ApplicationHook.getUserId()}（真实方法）。
 * 其余全部原样，包括 taskCenInfo——照 F 的值用，不换福利加那处。
 */
public class ParcelJourney {

    private static final String TAG = "ParcelJourney";

    /** 抓包得到的任务中心串（listQuery / trigger 都要求带），按用户维度固定——照 F 原样用，不换。 */
    private static final String TASK_CEN_INFO = "MZVPQ0DScvD6NjaPJzk8iE31OtnKddQY";

    private static final String RPC_RECEIVE_ALL = "alipay.mobile.logisticsinteraction.game.parcelMap.receiveAllRewards";
    private static final String RPC_QUERY_TASK_REWARDS = "alipay.mobile.logisticsinteraction.game.parcelMap.queryTaskRewards";
    private static final String RPC_QUERY_POINT_ACCOUNT = "alipay.mobile.logisticsinteraction.account.queryPointAccount";
    private static final String RPC_LIST = "alipay.promoprod.task.listQuery";
    private static final String RPC_TRIGGER = "alipay.promoprod.applet.trigger";
    private static final String RPC_BOARD_LIST = "alipay.mobile.logisticsinteraction.game.board.list";
    private static final String RPC_BOARD_QUERY_LATEST = "alipay.mobile.logisticsinteraction.game.board.queryLatest";
    private static final String RPC_BOARD_SIGNUP = "alipay.mobile.logisticsinteraction.game.board.signup";
    private static final String RPC_BOARD_ROLL = "alipay.mobile.logisticsinteraction.game.board.roll";
    private static final String RPC_BOARD_GRANT = "alipay.mobile.logisticsinteraction.game.board.grant";

    private static final String FLAG_DONE = "ParcelJourney::done";

    /** 单个任务两段式之间的等待，抓包里真实点击间隔 0.3~11 秒 */
    private static final long STAGE_INTERVAL = 900L;

    /** 做完任务后等待服务端将「非直塞」裹力橙异步落入 parcelMap 待领池的间隔 */
    private static final long REWARD_SETTLE_WAIT = 1500L;

    /** 信息记录（info 日志）快照：每轮只输出一行，实例字段避免并发串写。 */
    private static final String INFO_KEY = "ParcelJourney::info";
    private int infoScanned;
    private int infoFinished;
    private int infoCanAccess;
    private int infoNeedSignUp;
    private int infoDirect;
    private int infoAttempted;
    private int infoDone;
    private int infoBeans;
    private boolean listQueryOk;
    /** 棋盘段有没有真失败（查棋盘/报名/掷骰没回来）：没掷成时分清是失败还是真没棋盘 */
    private boolean boardFailed;

    /** 魔盒「我的快递」入口调用。 */
    public void run() {
        runInternal();
    }

    private void runInternal() {
        try {
            if (Status.hasFlagToday(FLAG_DONE)) {
                Log.magicBox("包裹游历📦[今日已处理，跳过]");
                String info = RuntimeInfo.getInstance().getString(INFO_KEY);
                Log.magicBox(info.isEmpty()
                        ? "包裹游历📦[" + UserIdMap.getShowName(ApplicationHook.getUserId()) + "]今日已处理;"
                        : info);
                Log.reportTask("包裹游历", Log.Bucket.SKIPPED);
                return;
            }
            Log.magicBox("包裹游历📦执行开始");
            infoScanned = 0;
            infoFinished = 0;
            infoCanAccess = 0;
            infoNeedSignUp = 0;
            infoDirect = 0;
            infoAttempted = 0;
            infoDone = 0;
            infoBeans = 0;
            listQueryOk = false;
            int balanceBefore = queryPointBalance();
            // 先完成任务（奖品为「非直塞-裹力橙，needClaim=是」，完成后进入 parcelMap 待领池），
            // 再统一调 receiveAllRewards 一次性把包裹奖励与本次新产出的裹力橙全部领走。
            boolean promo = doPromoTasks();
            boolean receive = claimAllRewardsAfterTasks(promo);
            // 连续向前冲（棋盘格）：报名棋盘组 → 掷骰子走格 → 进度 100% 后领主奖励；
            // 掷出的碎片/裹力橙落在 parcelMap，棋局结束后再一键领取一次。
            boolean boardRolled = doBoardGame();
            if (boardRolled) {
                claimAllRewardsAfterTasks(false);
            }
            int remainingPending = queryPendingTaskRewardAmount();
            int balanceAfter = queryPointBalance();
            int actualGain = (balanceBefore >= 0 && balanceAfter >= balanceBefore)
                    ? (balanceAfter - balanceBefore) : -1;
            if (actualGain > 0) {
                Log.magicBox("包裹游历📦[裹力橙到账]#实得[" + actualGain + "裹力橙] 当前余额[" + balanceAfter + "]");
                // 余额差是服务端确认的实得，进收益；任务预计数不进
                Log.addReward("裹力橙", actualGain);
            }
            if (remainingPending > 0) {
                Log.reportTask("待领裹力橙", Log.Bucket.PENDING);
            }
            // 仅当任务查询成功、一键领取成功且无残余待领裹力橙时打当日标记；否则允许下轮自动补领
            if (listQueryOk && receive && remainingPending <= 0) {
                Status.flagToday(FLAG_DONE);
            }
            Log.magicBox("包裹游历📦执行结束" + (receive || promo ? "" : "（本轮无可领取）")
                    + (actualGain > 0 ? " 实收裹力橙+" + actualGain : "")
                    + (balanceAfter >= 0 ? " 余额=" + balanceAfter : "")
                    + (remainingPending > 0 ? " 仍有待领=" + remainingPending : ""));
            // 信息记录跟随「包裹游历」开关：本方法只在开关开启时由魔盒调用
            String info = "包裹游历📦[" + UserIdMap.getShowName(ApplicationHook.getUserId()) + "]一键领取:"
                    + (receive ? "成功" : "未成功")
                    + (actualGain > 0 ? "(+" + actualGain + ")" : "")
                    + (balanceAfter >= 0 ? ";余额:" + balanceAfter + "裹力橙" : "")
                    + ";任务:共" + infoScanned + "个/已完成" + infoFinished
                    + "个/可报名" + infoCanAccess + "个/需报名" + infoNeedSignUp
                    + "个/直塞" + infoDirect + "个/可做" + infoAttempted + "个"
                    + ";攒芝麻粒:成功" + infoDone + "个/预计" + infoBeans + "个裹力橙;";
            RuntimeInfo.getInstance().put(INFO_KEY, info);
            Log.magicBox(info);
        } catch (Throwable t) {
            Log.magicBox(TAG + " 包裹游历执行异常:" + t);
            // 这处 catch 只打魔盒日志、框架的错误都没记：异常发生在第一笔上报之前
            // （如等待时本轮作废）配置项会整个未上报
            MagicBox.reportCatch("包裹游历", t);
        }
    }

    // ------------------------------------------------------------ 一键领包裹奖励

    /**
     * 任务完成后等待异步落账并一键领取包裹与任务裹力橙；
     * 若首轮领取后 queryTaskRewards 仍有待领余额（偶发异步延迟），最多再补领 2 次。
     */
    private boolean claimAllRewardsAfterTasks(boolean completedTasks) {
        if (completedTasks) {
            TimeUtil.sleep(REWARD_SETTLE_WAIT);
            int pending = queryPendingTaskRewardAmount();
            // 刚做完任务但待领池还没落账时，多等一次再领，避免抢在异步事件前空领
            if (pending == 0 && infoBeans > 0) {
                TimeUtil.sleep(REWARD_SETTLE_WAIT);
                pending = queryPendingTaskRewardAmount();
            }
            if (pending > 0) {
                Log.magicBox("包裹游历📦[待领任务裹力橙]#" + pending + "个，开始一键领取");
            }
        }
        boolean ok = doReceiveAll(1);
        for (int retry = 2; retry <= 3; retry++) {
            TimeUtil.sleep(completedTasks ? 1000L : 500L);
            int pendingAfter = queryPendingTaskRewardAmount();
            if (pendingAfter <= 0) {
                break;
            }
            Log.magicBox("包裹游历📦[待领任务裹力橙]仍有" + pendingAfter + "个未领，执行第" + retry + "次补领");
            ok |= doReceiveAll(retry);
        }
        return ok;
    }

    private boolean doReceiveAll(int round) {
        JSONObject response = rpc(RPC_RECEIVE_ALL, json());
        if (response == null) {
            Log.reportTask("一键领包裹奖励", false);
            return false;
        }
        boolean success = response.optBoolean("success");
        String errorCode = response.optString("errorCode");
        if (success || "S200".equals(errorCode)) {
            Log.magicBox("包裹游历📦[一键领包裹奖励]" + (round > 1 ? "(第" + round + "次补领)" : "") + "#成功");
            Log.reportTask("一键领包裹奖励", true);
            return true;
        }
        Log.magicBox("包裹游历📦[一键领包裹奖励]#未成功:" + response.optString("errorCode") + response.optString("msg"));
        Log.reportTask("一键领包裹奖励", false);
        return false;
    }

    /** 查询 parcelMap 待领取的任务裹力橙数量，查询失败返回 -1。 */
    private int queryPendingTaskRewardAmount() {
        try {
            JSONObject response = rpc(RPC_QUERY_TASK_REWARDS, json());
            if (response == null || (!response.optBoolean("success") && !"S200".equals(response.optString("errorCode")))) {
                return -1;
            }
            JSONObject data = response.optJSONObject("data");
            return data == null ? 0 : data.optInt("rewardAmount", 0);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 查询裹力橙账户当前余额，查询失败返回 -1。 */
    private int queryPointBalance() {
        try {
            JSONObject response = rpc(RPC_QUERY_POINT_ACCOUNT, json());
            if (response == null || (!response.optBoolean("success") && !"S200".equals(response.optString("errorCode")))) {
                return -1;
            }
            JSONObject data = response.optJSONObject("data");
            if (data == null) {
                return -1;
            }
            String bal = data.optString("balance", "");
            return bal.isEmpty() ? -1 : Integer.parseInt(bal.trim());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    // ------------------------------------------------------------ 连续向前冲（棋盘格）

    /**
     * 连续向前冲：报名可报的棋盘组 → 反复掷骰子走格直到进度 100% → grant 领主奖励。
     * <p>每轮先 queryLatest 看当前棋盘状态：
     * <ul>
     *   <li>没有棋盘（响应无 data）→ 从 board.list 里挑<b>金额最大的红包</b>报名；</li>
     *   <li>进度已满（progress&gt;=100）→ grant 领奖，领完再挑下一个最大红包；</li>
     *   <li>进度未满 → 掷骰子（一次 rollTimesMax 次），继续下一轮。</li>
     * </ul>
     * 同一时间只能跑一个棋盘（switchAction 控制换组），所以换组必须靠 signup 切换，
     * 不能一次把 board.list 里所有 allowSignUp 的组全报名，否则当前棋盘会乱。
     */
    private boolean doBoardGame() {
        Set<String> grantedOrderIds = new HashSet<>();
        Set<String> handledTaskIds = new HashSet<>();
        int signed = 0;
        int rolls = 0;
        int rollsOk = 0;
        boardFailed = false;
        for (int round = 0; round < 20; round++) {
            JSONObject latest = rpc(RPC_BOARD_QUERY_LATEST, json());
            if (latest == null) {
                boardFailed = true;
            }
            JSONObject data = latest == null ? null : latest.optJSONObject("data");
            if (data == null) {
                // 当前没有棋盘在跑：挑金额最大的红包报名
                if (signupBestRedPacket(handledTaskIds)) {
                    signed++;
                } else {
                    break;
                }
                continue;
            }
            String orderId = data.optString("orderId", "");
            String taskId = data.optString("taskId", "");
            if (orderId.isEmpty()) {
                boardFailed = true;
                break;
            }
            handledTaskIds.add(taskId);
            double progress = data.optDouble("progress", 0);
            if (progress >= 100) {
                // 进度达标：领主奖励（同一 orderId 只领一次）
                if (grantedOrderIds.contains(orderId)) {
                    // 这盘已经领过了 → 换下一组（挑金额最大的红包）
                    if (signupBestRedPacket(handledTaskIds)) {
                        signed++;
                    } else {
                        break;
                    }
                    continue;
                }
                if (grantBoardReward(orderId)) {
                    grantedOrderIds.add(orderId);
                }
                continue;
            }
            // 进度未满：掷骰子走格
            JSONObject consumerRule = data.optJSONObject("consumerRule");
            int rollTimes = consumerRule == null ? 10 : consumerRule.optInt("rollTimesMax", 10);
            if (rollTimes <= 0) {
                rollTimes = 1;
            }
            JSONObject rollResp = rpc(RPC_BOARD_ROLL, json("orderId", orderId, "rollTimes", rollTimes));
            rolls++;
            if (rollResp == null) {
                boardFailed = true;
                break;
            }
            rollsOk++;
            TimeUtil.sleep(800L);
        }
        if (signed > 0 || rolls > 0) {
            Log.magicBox("包裹游历📦[连续向前冲]报名" + signed + "组/掷骰" + rolls + "轮");
            // rolls 在掷骰返回前就加了：一次掷骰都没回来时不能跟着报成功
            Log.reportTask("连续向前冲", signed > 0 || rollsOk > 0
                    ? Log.Bucket.SUCCESS : Log.Bucket.FAILED);
            return true;
        }
        // 查询/报名失败和「真没有可掷棋盘」分开：以前两种都记跳过
        Log.reportTask("连续向前冲", boardFailed ? Log.Bucket.FAILED : Log.Bucket.SKIPPED);
        Log.magicBox("包裹游历📦[连续向前冲]无可掷棋盘");
        return false;
    }

    /**
     * 从 board.list 里挑出<b>金额最大的红包</b>并报名。
     * <p>红包判定用奖励标题含「红包」；金额取 material.rewardsValue（面值），
     * 取不到时从标题「0.78元红包」里解析。
     * <p>handledTaskIds 是已报名/已跑完的棋盘组，全部排除，避免反复选同一组。
     *
     * @return 报名成功返回 true
     */
    private boolean signupBestRedPacket(Set<String> handledTaskIds) {
        JSONObject response = rpc(RPC_BOARD_LIST, json());
        if (response == null || !response.optBoolean("success")) {
            boardFailed = true;
            return false;
        }
        JSONArray groups = response.optJSONArray("data");
        if (groups == null || groups.length() == 0) {
            return false;
        }
        String bestTaskId = "";
        String bestTitle = "";
        double bestValue = -1;
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            if (group == null) {
                continue;
            }
            JSONObject rule = group.optJSONObject("rule");
            if (rule == null || !rule.optBoolean("allowSignUp")) {
                continue;
            }
            String taskId = group.optString("taskId", "");
            if (taskId.isEmpty() || handledTaskIds.contains(taskId)) {
                continue;
            }
            JSONObject reward = group.optJSONObject("reward");
            String itemTitle = reward == null ? "" : reward.optString("itemTitle", "");
            if (!itemTitle.contains("红包")) {
                continue;
            }
            double value = rewardValue(group, reward);
            if (value <= bestValue) {
                continue;
            }
            bestValue = value;
            bestTaskId = taskId;
            bestTitle = itemTitle;
        }
        if (bestTaskId.isEmpty()) {
            return false;
        }
        JSONObject signup = rpc(RPC_BOARD_SIGNUP, json("taskId", bestTaskId));
        if (signup == null || !(signup.optBoolean("success") || "S200".equals(signup.optString("errorCode")))) {
            Log.magicBox("包裹游历📦[连续向前冲]报名棋盘组#" + bestTaskId + "未成功");
            boardFailed = true;
            return false;
        }
        handledTaskIds.add(bestTaskId);
        Log.magicBox("包裹游历📦[连续向前冲]选定最大红包#" + bestTitle + "(" + bestValue + "元) 报名棋盘组#" + bestTaskId);
        return true;
    }

    /** 奖励面值：优先 material.rewardsValue，其次从「0.78元红包」标题里解析 */
    private static double rewardValue(JSONObject group, JSONObject reward) {
        JSONObject material = group.optJSONObject("material");
        String raw = material == null ? "" : material.optString("rewardsValue", "");
        if (!raw.isEmpty()) {
            try {
                return Double.parseDouble(raw.trim());
            } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        }
        String title = reward == null ? "" : reward.optString("itemTitle", "");
        int idx = title.indexOf('元');
        if (idx > 0) {
            try {
                return Double.parseDouble(title.substring(0, idx).trim());
            } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
        }
        return 0;
    }

    /** 进度 100% 后领取棋盘主奖励（如 0.78 元红包），返回是否领成功 */
    private boolean grantBoardReward(String orderId) {
        JSONObject response = rpc(RPC_BOARD_GRANT, json("orderId", orderId));
        if (response == null) {
            Log.reportTask("棋盘主奖励::" + orderId, false);
            return false;
        }
        boolean ok = response.optBoolean("success") || "S200".equals(response.optString("errorCode"));
        JSONObject data = response.optJSONObject("data");
        String title = "";
        if (data != null) {
            JSONObject instance = data.optJSONObject("rewardInstance");
            if (instance != null) {
                title = instance.optString("itemTitle", "");
            }
        }
        if (ok) {
            Log.magicBox("包裹游历📦[连续向前冲]主奖励领取#" + (title.isEmpty() ? "成功" : title));
            Log.reportTask("棋盘主奖励::" + orderId, true);
            return true;
        }
        Log.magicBox("包裹游历📦[连续向前冲]主奖励领取#未成功:" + response.optString("errorCode") + response.optString("msg"));
        Log.reportTask("棋盘主奖励::" + orderId, false);
        return false;
    }

    // ------------------------------------------------------------ 攒芝麻粒任务

    private boolean doPromoTasks() {
        JSONObject response = rpc(RPC_LIST, json("consultAccessFlag", true, "taskCenInfo", TASK_CEN_INFO));
        if (response == null || !response.optBoolean("success")) {
            Log.magicBox("包裹游历📦[攒芝麻粒]任务列表查询失败");
            Log.reportTask("攒芝麻粒任务查询", false);
            return false;
        }
        listQueryOk = true;
        JSONArray list = response.optJSONArray("taskDetailList");
        if (list == null || list.length() == 0) {
            Log.magicBox("包裹游历📦[攒芝麻粒]没有任务");
            Log.reportTask("攒芝麻粒任务", Log.Bucket.SKIPPED);
            return false;
        }
        int scanned = 0;
        int attempted = 0;
        int done = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONObject task = list.optJSONObject(i);
            if (task == null) {
                continue;
            }
            scanned++;
            String appletId = task.optString("taskId");
            if (appletId.isEmpty()) {
                appletId = task.optString("appletId");
            }
            String title = taskTitle(task);
            boolean canAccess = task.optBoolean("canAccess");
            int current = task.optInt("periodCurrentCompleteNum");
            int total = task.optInt("periodTotalCompleteNum");
            if (canAccess) {
                infoCanAccess++;
            }
            if (task.optBoolean("needSignUp")) {
                infoNeedSignUp++;
            }
            if (total > 0 && current >= total) {
                infoFinished++;
                Log.magicBox("包裹游历📦[攒芝麻粒]跳过[" + title + "] 已完成 " + current + "/" + total);
                Log.reportTask("芝麻粒::" + appletId, Log.Bucket.SKIPPED);
                continue;
            }
            if (appletId.isEmpty()) {
                Log.reportTask("芝麻粒::缺taskId" + i, false);
                continue;
            }
            // 只做「直塞」任务：immediateClaim=true 且 sendCampTriggerType=USER_TRIGGER。
            // 其余（EVENT_TRIGGER / immediateClaim=false）要真实浏览或行为，send 会被服务端拒：
            // [10000005]参数错误, promoprod不允许完成事件规则任务
            if (!"USER_TRIGGER".equals(task.optString("sendCampTriggerType")) || !isImmediateClaim(task)) {
                Log.magicBox("包裹游历📦[攒芝麻粒]跳过[" + title + "] 需真实浏览/行为（事件规则任务）");
                Log.reportTask("芝麻粒::" + appletId, Log.Bucket.SKIPPED);
                continue;
            }
            infoDirect++;
            attempted++;
            // 先直接发奖（可能之前已报名），发不出去再走 报名 + 发奖
            if (trigger(appletId, "send", true)) {
                done++;
                infoBeans += rewardOf(task);
                Log.magicBox("包裹游历📦[攒芝麻粒][" + title + "]#成功(补发)");
                Log.reportTask("芝麻粒::" + appletId, true);
                continue;
            }
            if (!canAccess) {
                Log.magicBox("包裹游历📦[攒芝麻粒][" + title + "]今日报名次数已用完#未成功");
                Log.reportTask("芝麻粒::" + appletId, Log.Bucket.SKIPPED);
                continue;
            }
            if (trigger(appletId, "signup")) {
                TimeUtil.sleep(STAGE_INTERVAL);
                if (trigger(appletId, "send")) {
                    done++;
                    infoBeans += rewardOf(task);
                    Log.magicBox("包裹游历📦[攒芝麻粒][" + title + "]#成功");
                    Log.reportTask("芝麻粒::" + appletId, true);
                    continue;
                }
            }
            Log.magicBox("包裹游历📦[攒芝麻粒][" + title + "]#未成功");
            Log.reportTask("芝麻粒::" + appletId, false);
        }
        if (scanned == 0) {
            Log.reportTask("攒芝麻粒任务", Log.Bucket.SKIPPED);
        }
        infoScanned = scanned;
        infoAttempted = attempted;
        infoDone = done;
        Log.magicBox("包裹游历📦[攒芝麻粒]本轮扫描 " + scanned + " 个任务，可做 " + attempted + " 个，成功 " + done + " 个");
        return done > 0;
    }

    private boolean trigger(String appletId, String stageCode) {
        return trigger(appletId, stageCode, false);
    }

    private boolean trigger(String appletId, String stageCode, boolean quiet) {
        JSONObject payload = json("appletId", appletId, "retryFlag", "true", "stageCode", stageCode, "taskCenInfo", TASK_CEN_INFO);
        JSONObject response = rpc(RPC_TRIGGER, payload);
        if (response == null) {
            return false;
        }
        JSONObject campTriggerInfo = response.optJSONObject("campTriggerInfo");
        String status = campTriggerInfo == null ? "" : campTriggerInfo.optString("status");
        if (response.optBoolean("success") && "SUCCESS".equals(status)) {
            return true;
        }
        String subMsg = response.optString("sub_msg");
        if (subMsg.isEmpty()) {
            subMsg = response.optString("msg");
        }
        if (!quiet) {
            // 不打完整响应（里面带 userId）；错误信息里的 userId 也抹掉
            String safeMsg = subMsg.replaceAll("userId=[0-9]+", "userId=***");
            Log.magicBox("包裹游历📦[攒芝麻粒]" + appletId + " " + stageCode + " 失败:"
                    + response.optString("errorCode") + " " + status + safeMsg);
        }
        return false;
    }

    private boolean isImmediateClaim(JSONObject task) {
        JSONObject ext = task.optJSONObject("taskExtProps");
        if (ext == null) {
            return false;
        }
        String detail = ext.optString("TASK_MORPHO_DETAIL");
        if (detail.isEmpty()) {
            return false;
        }
        try {
            return new JSONObject(detail).optBoolean("immediateClaim");
        } catch (JSONException ignored) {
            return false;
        }
    }

    /** 任务奖励数量（裹力橙），用于 info 日志统计。 */
    private static int rewardOf(JSONObject task) {
        JSONObject material = task.optJSONObject("taskMaterial");
        String rewards = material == null ? "" : material.optString("rewards", "");
        try {
            return rewards.isEmpty() ? 0 : Integer.parseInt(rewards.trim());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private String taskTitle(JSONObject task) {
        String name = task.optString("taskName");
        if (!name.isEmpty()) {
            return name;
        }
        JSONObject material = task.optJSONObject("taskMaterial");
        if (material != null) {
            String mainTitle = material.optString("taskMainTitle");
            if (!mainTitle.isEmpty()) {
                return mainTitle;
            }
            String subTitle = material.optString("subTitle");
            if (!subTitle.isEmpty()) {
                return subTitle;
            }
        }
        JSONArray prizes = task.optJSONArray("prizeDetailDTOList");
        if (prizes != null && prizes.length() > 0) {
            JSONObject prize = prizes.optJSONObject(0);
            if (prize != null) {
                JSONObject base = prize.optJSONObject("prizeBaseInfoDTO");
                if (base != null) {
                    String prizeName = base.optString("prizeName");
                    if (!prizeName.isEmpty()) {
                        return prizeName;
                    }
                }
            }
        }
        return task.optString("taskId");
    }

    // ------------------------------------------------------------ 工具

    private JSONObject json(Object... pairs) {
        JSONObject object = new JSONObject();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            try {
                object.put(String.valueOf(pairs[i]), pairs[i + 1]);
            } catch (JSONException ignored) { /* 预期失败，不影响主流程 */ }
        }
        return object;
    }

    private JSONObject rpc(String method, JSONObject requestData) {
        try {
            String raw = ApplicationHook.requestString(method, new JSONArray().put(requestData).toString());
            return parseRpc(raw);
        } catch (Throwable t) {
            Log.magicBox(TAG + " RPC异常 " + method + ":" + t);
            try {
                return new JSONObject("{\"success\":false}");
            } catch (JSONException ignored) {
                return new JSONObject();
            }
        }
    }

    /** 把 RPC 返回的字符串解析成 JSONObject；解析失败返回 null。 */
    private static JSONObject parseRpc(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
