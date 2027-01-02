package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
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
 * - 日志走 {@link MagicBoxLog}（2026-12-22 合规）：专项只留带面包屑的一行最终
 *   结果，过程只进运行，原始返回只进诊断/样本，异常进异常日志；裹力橙收益
 *   只认余额差，任务预计数不计；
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
    /** 棋盘段最近一次失败的诊断材料：定论时统一交 diagnose，不在过程里刷专项 */
    private String boardFailStage = "";
    private String boardFailApi = "";
    private String boardFailCode = "";
    private String boardFailMessage = "";
    private String boardFailRaw = "";
    private String boardFailParams = "";
    /** 攒芝麻粒 trigger 最近一次失败的诊断材料（signup/send 定论时用） */
    private String lastTriggerStageCode = "";
    private JSONObject lastTriggerResponse;
    /** 主奖励同一 orderId 本轮已报过失败：循环重试只进运行，不刷专项失败行 */
    private final Set<String> grantFailLogged = new HashSet<>();

    /** 魔盒「我的快递」入口调用。 */
    public void run() {
        runInternal();
    }

    private void runInternal() {
        try {
            // 今日已处理标记：✓我的快递强制选中时绕过、照查服务端状态
            if (Status.hasFlagToday(FLAG_DONE)
                    && !ExecContext.forceBypassesDone("expressPlay")) {
                String info = RuntimeInfo.getInstance().getString(INFO_KEY);
                if (!info.isEmpty()) {
                    MagicBoxLog.runtime(info);
                }
                MagicBoxLog.task("包裹游历", Log.Bucket.SKIPPED, "今日已处理");
                return;
            }
            MagicBoxLog.runtime("包裹游历开始");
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
                MagicBoxLog.result("裹力橙到账：实得" + actualGain
                        + "裹力橙，当前余额" + balanceAfter);
                // 余额差是服务端确认的实得，进收益；任务预计数不进
                Log.addReward("裹力橙", actualGain);
            }
            if (remainingPending > 0) {
                MagicBoxLog.task("待领裹力橙", Log.Bucket.PENDING,
                        "仍有" + remainingPending + "个待领，下轮补领");
            }
            // 仅当任务查询成功、一键领取成功且无残余待领裹力橙时打当日标记；否则允许下轮自动补领
            if (listQueryOk && receive && remainingPending <= 0) {
                Status.flagToday(FLAG_DONE);
            }
            MagicBoxLog.runtime("包裹游历结束" + (receive || promo ? "" : "（本轮无可领取）")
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
            MagicBoxLog.runtime(info);
        } catch (Throwable t) {
            // 专项一行失败定论 + 异常日志完整堆栈；同键 reportCatch 覆盖不双计，
            // 异常发生在第一笔上报之前（如等待时本轮作废）配置项也不会未上报
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("包裹游历", Log.Bucket.FAILED,
                        "执行异常，详情见异常日志");
            }
            Log.err(TAG, "runInternal err:", t);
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
                MagicBoxLog.runtime("待领任务裹力橙" + pending + "个，开始一键领取");
            }
        }
        boolean ok = doReceiveAll(1);
        for (int retry = 2; retry <= 3; retry++) {
            TimeUtil.sleep(completedTasks ? 1000L : 500L);
            int pendingAfter = queryPendingTaskRewardAmount();
            if (pendingAfter <= 0) {
                break;
            }
            MagicBoxLog.runtime("待领任务裹力橙仍有" + pendingAfter
                    + "个未领，执行第" + retry + "次补领");
            ok |= doReceiveAll(retry);
        }
        return ok;
    }

    private boolean doReceiveAll(int round) {
        JSONObject response = rpc(RPC_RECEIVE_ALL, json());
        if (response == null) {
            MagicBoxLog.failRaw("一键领包裹奖励", "一键领包裹奖励",
                    "包裹游历 · 一键领取", RPC_RECEIVE_ALL, "EMPTY_RESPONSE",
                    "一键领取无返回", "", "下轮补领", false, "round=" + round);
            return false;
        }
        boolean success = response.optBoolean("success");
        String errorCode = response.optString("errorCode");
        if (success || "S200".equals(errorCode)) {
            // 多轮补领同一键覆盖，只算一次；实得裹力橙以余额差为准，这里不计收益
            MagicBoxLog.task("一键领包裹奖励", Log.Bucket.SUCCESS,
                    round > 1 ? "第" + round + "次补领成功" : "");
            return true;
        }
        MagicBoxLog.fail("一键领包裹奖励", "一键领包裹奖励",
                "包裹游历 · 一键领取", RPC_RECEIVE_ALL, response,
                "下轮补领", false, "round=" + round);
        return false;
    }

    /** 查询 parcelMap 待领取的任务裹力橙数量，查询失败返回 -1。 */
    private int queryPendingTaskRewardAmount() {
        try {
            JSONObject response = rpc(RPC_QUERY_TASK_REWARDS, json());
            if (response == null || (!response.optBoolean("success") && !"S200".equals(response.optString("errorCode")))) {
                // 查询是过程：失败只进运行 + 样本留档，定论由领取/待领行负责
                MagicBoxLog.runtime("查待领裹力橙失败："
                        + (response == null ? "无返回" : MagicBoxLog.messageOf(response)));
                if (response != null) {
                    MagicBoxLog.sample("查待领裹力橙失败", response.toString());
                }
                return -1;
            }
            JSONObject data = response.optJSONObject("data");
            return data == null ? 0 : data.optInt("rewardAmount", 0);
        } catch (Throwable t) {
            MagicBoxLog.runtime("查待领裹力橙异常：" + t);
            return -1;
        }
    }

    /** 查询裹力橙账户当前余额，查询失败返回 -1。 */
    private int queryPointBalance() {
        try {
            JSONObject response = rpc(RPC_QUERY_POINT_ACCOUNT, json());
            if (response == null || (!response.optBoolean("success") && !"S200".equals(response.optString("errorCode")))) {
                MagicBoxLog.runtime("查裹力橙余额失败："
                        + (response == null ? "无返回" : MagicBoxLog.messageOf(response)));
                if (response != null) {
                    MagicBoxLog.sample("查裹力橙余额失败", response.toString());
                }
                return -1;
            }
            JSONObject data = response.optJSONObject("data");
            if (data == null) {
                MagicBoxLog.runtime("查裹力橙余额失败：响应缺 data");
                MagicBoxLog.sample("查裹力橙余额缺data", response.toString());
                return -1;
            }
            String bal = data.optString("balance", "");
            return bal.isEmpty() ? -1 : Integer.parseInt(bal.trim());
        } catch (Throwable t) {
            MagicBoxLog.runtime("查裹力橙余额异常：" + t);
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
        // 报名账号异常当天熔断：3 次后当日跳过（2027-01-02 双账号服务端拒报名）
        if (io.github.aw1y2z.sesame.util.Status.hasFlagToday("boardSignupFuse")) {
            MagicBoxLog.runtime("连续向前冲：报名账号异常已熔断，当日跳过");
            return true;
        }
        Set<String> grantedOrderIds = new HashSet<>();
        Set<String> handledTaskIds = new HashSet<>();
        int signed = 0;
        int rolls = 0;
        int rollsOk = 0;
        boardFailed = false;
        boardFailStage = "";
        grantFailLogged.clear();
        for (int round = 0; round < 20; round++) {
            JSONObject latest = rpc(RPC_BOARD_QUERY_LATEST, json());
            if (latest == null) {
                boardFail("连续向前冲 · 查当前棋盘", RPC_BOARD_QUERY_LATEST, null,
                        "查当前棋盘无返回", "round=" + round);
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
                boardFail("连续向前冲 · 查当前棋盘", RPC_BOARD_QUERY_LATEST, latest,
                        "当前棋盘响应缺 orderId", "round=" + round);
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
            // 进度未满：掷骰子走格。掷前先看棋盘状态，不是 RUNNING 不掷
            // （2026-12-25 完善，F 原版不查状态/余额、失败连掷 20 次）
            JSONObject consumerRule = data.optJSONObject("consumerRule");
            int rollTimes = consumerRule == null ? 10 : consumerRule.optInt("rollTimesMax", 10);
            if (rollTimes <= 0) {
                rollTimes = 1;
            }
            String boardStatus = data.optString("status", "");
            String diagParams = "orderId=" + orderId + "；rollTimes=" + rollTimes
                    + "；status=" + boardStatus + "；progress=" + progress
                    + "；consumerRule=" + (consumerRule == null ? "null" : consumerRule.toString());
            if (!boardStatus.isEmpty() && !"RUNNING".equals(boardStatus)) {
                boardFail("连续向前冲 · 掷骰", RPC_BOARD_QUERY_LATEST, latest,
                        "棋盘状态不是 RUNNING（" + boardStatus + "），不掷", diagParams + "；balance=" + queryPointBalance());
                break;
            }
            JSONObject rollResp = rpc(RPC_BOARD_ROLL, json("orderId", orderId, "rollTimes", rollTimes));
            rolls++;
            if (rollResp == null) {
                boardFail("连续向前冲 · 掷骰", RPC_BOARD_ROLL, null,
                        "掷骰无返回", diagParams + "；balance=" + queryPointBalance());
                break;
            }
            // 掷骰响应要看：success/S200 才算掷成一轮；失败立即停，不连掷
            if (rollResp.optBoolean("success")
                    || "S200".equals(rollResp.optString("errorCode"))) {
                rollsOk++;
            } else {
                boardFail("连续向前冲 · 掷骰", RPC_BOARD_ROLL, rollResp, "", diagParams + "；balance=" + queryPointBalance());
                break;
            }
            TimeUtil.sleep(800L);
        }
        if (signed > 0 || rolls > 0) {
            if (signed > 0 || rollsOk > 0) {
                MagicBoxLog.task("连续向前冲", Log.Bucket.SUCCESS,
                        "报名" + signed + "组，掷骰成功" + rollsOk + "/" + rolls + "轮");
                if (boardFailed) {
                    // 部分完成：成功行之外，失败材料照进异常（诊断不另计任务数）
                    MagicBoxLog.diagnose(boardFailStage, boardFailApi, boardFailCode,
                            boardFailMessage, boardFailRaw,
                            "本轮已部分完成，下轮继续", false, boardFailParams, "", "");
                }
            } else {
                // 报名/掷骰一次都没确认成功：失败定论 + 诊断
                MagicBoxLog.failRaw("连续向前冲", "连续向前冲", boardFailStage,
                        boardFailApi, boardFailCode, boardFailMessage, boardFailRaw,
                        "下轮再试", false, boardFailParams);
            }
            return true;
        }
        // 查询/报名失败和「真没有可掷棋盘」分开：以前两种都记跳过
        if (boardFailed) {
            MagicBoxLog.failRaw("连续向前冲", "连续向前冲", boardFailStage,
                    boardFailApi, boardFailCode, boardFailMessage, boardFailRaw,
                    "下轮再试", false, boardFailParams);
        } else {
            MagicBoxLog.task("连续向前冲", Log.Bucket.SKIPPED, "无可掷棋盘");
        }
        return false;
    }

    // 记下棋盘段最近一次失败材料，定论时统一诊断（过程里不刷专项行）
    private void boardFail(String stage, String api, JSONObject response,
                           String message, String params) {
        boardFailed = true;
        boardFailStage = stage;
        boardFailApi = api;
        boardFailCode = MagicBoxLog.codeOf(response);
        boardFailMessage = message == null || message.isEmpty()
                ? MagicBoxLog.messageOf(response) : message;
        boardFailRaw = response == null ? "" : response.toString();
        boardFailParams = params;
        MagicBoxLog.runtime(stage + "失败：" + boardFailMessage);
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
            boardFail("连续向前冲 · 查棋盘组", RPC_BOARD_LIST, response,
                    response == null ? "查棋盘组无返回" : "", "");
            return false;
        }
        JSONArray groups = response.optJSONArray("data");
        if (groups == null || groups.length() == 0) {
            MagicBoxLog.runtime("连续向前冲：当前没有棋盘组");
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
            MagicBoxLog.runtime("连续向前冲：没有可报名的红包棋盘组");
            return false;
        }
        JSONObject signup = rpc(RPC_BOARD_SIGNUP, json("taskId", bestTaskId));
        if (signup == null || !(signup.optBoolean("success") || "S200".equals(signup.optString("errorCode")))) {
            boardFail("连续向前冲 · 报名棋盘组", RPC_BOARD_SIGNUP, signup,
                    signup == null ? "报名棋盘组无返回" : "",
                    "taskId=" + bestTaskId + "；红包=" + bestTitle);
            // 账号异常当天 3 次熔断
            if (signup != null && "PROMO_SEND_EXPECTED_FAIL".equals(signup.optString("errorCode"))) {
                io.github.aw1y2z.sesame.util.Status.incrCountToday("boardSignupFail");
                int n = io.github.aw1y2z.sesame.util.Status.getCountToday("boardSignupFail");
                if (n >= 3) {
                    io.github.aw1y2z.sesame.util.Status.flagToday("boardSignupFuse");
                }
            }
            return false;
        }
        handledTaskIds.add(bestTaskId);
        MagicBoxLog.runtime("连续向前冲选定最大红包[" + bestTitle + "]("
                + bestValue + "元)，报名成功");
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
            if (grantFailLogged.add(orderId)) {
                MagicBoxLog.failRaw("棋盘主奖励::" + orderId, "棋盘主奖励",
                        "连续向前冲 · 领主奖励", RPC_BOARD_GRANT, "EMPTY_RESPONSE",
                        "领主奖励无返回", "", "下轮再领", false, "orderId=" + orderId);
            } else {
                MagicBoxLog.runtime("棋盘主奖励重试仍无返回");
            }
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
            MagicBoxLog.task("棋盘主奖励::" + orderId, "棋盘主奖励",
                    Log.Bucket.SUCCESS,
                    title.isEmpty() ? "领取成功（奖品未确认，不计收益）"
                            : "领取[" + title + "]");
            // 红包面额由服务端奖品标题确认（如「0.78元红包」）才计现金分；
            // 标题读不出金额不猜、不计
            int yuanIdx = title.indexOf('元');
            if (yuanIdx > 0 && title.contains("红包")) {
                try {
                    double yuan = Double.parseDouble(title.substring(0, yuanIdx).trim());
                    if (yuan > 0) {
                        Log.addReward("现金分", Math.round(yuan * 100));
                    }
                } catch (Throwable ignored) { /* 标题非金额开头，不计收益 */ }
            }
            if (title.isEmpty()) {
                MagicBoxLog.sample("棋盘主奖励奖品未确认", response.toString());
            }
            return true;
        }
        if (grantFailLogged.add(orderId)) {
            MagicBoxLog.fail("棋盘主奖励::" + orderId, "棋盘主奖励",
                    "连续向前冲 · 领主奖励", RPC_BOARD_GRANT, response,
                    "下轮再领", false, "orderId=" + orderId);
        } else {
            MagicBoxLog.runtime("棋盘主奖励重试仍未成功："
                    + MagicBoxLog.messageOf(response));
        }
        return false;
    }

    // ------------------------------------------------------------ 攒芝麻粒任务

    private boolean doPromoTasks() {
        JSONObject response = rpc(RPC_LIST, json("consultAccessFlag", true, "taskCenInfo", TASK_CEN_INFO));
        if (response == null || !response.optBoolean("success")) {
            if (response == null) {
                MagicBoxLog.failRaw("攒芝麻粒任务查询", "攒芝麻粒任务查询",
                        "攒芝麻粒 · 查列表", RPC_LIST, "EMPTY_RESPONSE",
                        "任务列表无返回", "", "本轮不做攒芝麻粒，下轮再查", false,
                        "consultAccessFlag=true（taskCenInfo 不记录）");
            } else {
                MagicBoxLog.fail("攒芝麻粒任务查询", "攒芝麻粒任务查询",
                        "攒芝麻粒 · 查列表", RPC_LIST, response,
                        "本轮不做攒芝麻粒，下轮再查", false,
                        "consultAccessFlag=true（taskCenInfo 不记录）");
            }
            return false;
        }
        listQueryOk = true;
        JSONArray list = response.optJSONArray("taskDetailList");
        if (list == null || list.length() == 0) {
            MagicBoxLog.task("攒芝麻粒任务", Log.Bucket.SKIPPED, "没有任务");
            return false;
        }
        // 裹力橙领取提醒（2026-12-27 照 Lovesky 1.6.9）：未完成时先订阅我的快递消息
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.optJSONObject(i);
            if (t == null) continue;
            int cur = t.optInt("periodCurrentCompleteNum");
            int tot = t.optInt("periodTotalCompleteNum");
            if (tot > 0 && cur >= tot) continue;
            JSONObject d = taskDetail(t);
            if (d != null && "SUBSCRIBE_WELFARE_MSG_PUSH".equals(d.optString("taskCode", ""))) {
                ensureWelfareSubscribed();
                break;
            }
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
            if (title.isEmpty()) {
                title = "攒芝麻粒任务";
            }
            boolean canAccess = task.optBoolean("canAccess");
            int current = task.optInt("periodCurrentCompleteNum");
            int total = task.optInt("periodTotalCompleteNum");
            if (canAccess) {
                infoCanAccess++;
            }
            if (task.optBoolean("needSignUp")) {
                infoNeedSignUp++;
            }
            // 计数键：缺 id 的条目用序号分开，不让几条任务并成一个键少计
            String key = "芝麻粒::" + (appletId.isEmpty() ? "缺taskId" + i : appletId);
            if (total > 0 && current >= total) {
                infoFinished++;
                MagicBoxLog.task(key, title, Log.Bucket.SKIPPED,
                        "已完成 " + current + "/" + total);
                continue;
            }
            if (appletId.isEmpty()) {
                MagicBoxLog.failRaw(key, title, "攒芝麻粒 · 解析任务", RPC_LIST,
                        "MISSING_TASK_ID", "任务条目缺 taskId/appletId",
                        task.toString(), "跳过该条，下轮再查", false,
                        "index=" + i + "；标题=" + title);
                continue;
            }
            // 只做「直塞」任务：immediateClaim=true 且 sendCampTriggerType=USER_TRIGGER。
            // 其余（EVENT_TRIGGER / immediateClaim=false）要真实浏览或行为，send 会被服务端拒：
            // [10000005]参数错误, promoprod不允许完成事件规则任务
            if (!"USER_TRIGGER".equals(task.optString("sendCampTriggerType")) || !isImmediateClaim(task)) {
                // 裹力橙领取提醒/鲸探祈福走 applet.trigger 补一次（照 Lovesky 1.6.9）
                JSONObject detail = taskDetail(task);
                String taskCode = detail == null ? "" : detail.optString("taskCode", "");
                JSONObject tBase = task.optJSONObject("taskBaseInfo");
                String taskAppletId = tBase == null ? "" : tBase.optString("appletId", "");
                if (!taskAppletId.isEmpty()
                        && ("SUBSCRIBE_WELFARE_MSG_PUSH".equals(taskCode)
                        || "qujingtanqifuweiyuzanhaoyun".equals(taskCode))) {
                    if (trigger(taskAppletId, "signup", true)) {
                        TimeUtil.sleep(700L);
                    }
                    if (trigger(taskAppletId, "send", true)) {
                        done++;
                        infoBeans += rewardOf(task);
                        MagicBoxLog.task(key, title, Log.Bucket.SUCCESS,
                                "应用触发成功，预计" + rewardOf(task) + "裹力橙（待一键领取确认）");
                        continue;
                    }
                }
                MagicBoxLog.task(key, title, Log.Bucket.SKIPPED,
                        "需真实浏览/行为（事件规则任务）");
                continue;
            }
            infoDirect++;
            attempted++;
            // 先直接发奖（可能之前已报名），发不出去再走 报名 + 发奖
            if (trigger(appletId, "send", true)) {
                done++;
                infoBeans += rewardOf(task);
                // 预计裹力橙只写明预计：实得以一键领取后余额差为准，不在这里计收益
                MagicBoxLog.task(key, title, Log.Bucket.SUCCESS,
                        "补发成功，预计" + rewardOf(task) + "裹力橙（待一键领取确认）");
                continue;
            }
            if (!canAccess) {
                MagicBoxLog.task(key, title, Log.Bucket.SKIPPED,
                        "今日报名次数已用完");
                continue;
            }
            if (trigger(appletId, "signup")) {
                TimeUtil.sleep(STAGE_INTERVAL);
                if (trigger(appletId, "send")) {
                    done++;
                    infoBeans += rewardOf(task);
                    MagicBoxLog.task(key, title, Log.Bucket.SUCCESS,
                            "预计" + rewardOf(task) + "裹力橙（待一键领取确认）");
                    continue;
                }
            }
            // signup/send 哪段没成，诊断就交哪段的原始返回（trigger 已存下）
            if (lastTriggerResponse == null) {
                MagicBoxLog.failRaw(key, title,
                        "攒芝麻粒[" + title + "] · " + lastTriggerStageCode,
                        RPC_TRIGGER, "EMPTY_RESPONSE", "trigger 无返回", "",
                        "下轮再试", false,
                        "appletId=" + appletId + "；stageCode=" + lastTriggerStageCode
                                + "（taskCenInfo 不记录）");
            } else {
                MagicBoxLog.fail(key, title,
                        "攒芝麻粒[" + title + "] · " + lastTriggerStageCode,
                        RPC_TRIGGER, lastTriggerResponse,
                        "下轮再试", false,
                        "appletId=" + appletId + "；stageCode=" + lastTriggerStageCode
                                + "（taskCenInfo 不记录）");
            }
        }
        if (scanned == 0) {
            MagicBoxLog.task("攒芝麻粒任务", Log.Bucket.SKIPPED,
                    "列表条目均不可解析");
        }
        infoScanned = scanned;
        infoAttempted = attempted;
        infoDone = done;
        MagicBoxLog.runtime("攒芝麻粒本轮扫描 " + scanned + " 个任务，可做 "
                + attempted + " 个，成功 " + done + " 个");
        return done > 0;
    }

    private boolean trigger(String appletId, String stageCode) {
        return trigger(appletId, stageCode, false);
    }

    private boolean trigger(String appletId, String stageCode, boolean quiet) {
        JSONObject payload = json("appletId", appletId, "retryFlag", "true", "stageCode", stageCode, "taskCenInfo", TASK_CEN_INFO);
        JSONObject response = rpc(RPC_TRIGGER, payload);
        lastTriggerStageCode = stageCode;
        lastTriggerResponse = response;
        if (response == null) {
            MagicBoxLog.runtime("攒芝麻粒 " + stageCode + " 无返回（appletId="
                    + appletId + "）");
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
        // 尝试失败是过程：只进运行（错误信息里的 userId 抹掉）；完整原始返回
        // 由调用方定论时交诊断（框架脱敏），不在这里整包打
        String safeMsg = subMsg.replaceAll("userId=[0-9]+", "userId=***");
        MagicBoxLog.runtime("攒芝麻粒 " + stageCode + " 未成功（appletId=" + appletId
                + "）：" + response.optString("errorCode") + " " + status + safeMsg
                + (quiet ? "，转报名再发" : ""));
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


    private static JSONObject taskDetail(JSONObject task) {
        if (task == null) return null;
        JSONObject ext = task.optJSONObject("taskExtProps");
        String detail = ext == null ? "" : ext.optString("TASK_MORPHO_DETAIL", "");
        if (!detail.isEmpty()) {
            try { return new JSONObject(detail); } catch (JSONException ignored) { }
        }
        return task.optJSONObject("taskMaterial");
    }

    private static final String LIFEMSG_OWNER_ID = "2021001102660294";
    private static final String[] WELFARE_ENTITY_IDS = new String[]{
            "3f27deb7b8dc4fbb8542a39e619df9ff",
            "656566863ad547d6b4d76f54ffb560dc",
            "57bd4254b91344fbb10e40518bf509bb"
    };

    private boolean welfareRelationsPresent() {
        try {
            JSONArray ids = new JSONArray();
            for (String id : WELFARE_ENTITY_IDS) ids.put(id);
            JSONObject req = new JSONObject();
            req.put("entityIds", ids);
            req.put("ownerId", LIFEMSG_OWNER_ID);
            JSONObject resp = rpc("alipay.lifemsgprod.message.querySubscribeRelation", req);
            JSONArray relations = resp == null ? null : resp.optJSONArray("relationList");
            return resp != null && resp.optBoolean("success", true)
                    && relations != null && relations.length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 裹力橙领取提醒：自动订阅我的快递消息（照 Lovesky 1.6.9，日志走 MagicBoxLog） */
    private void ensureWelfareSubscribed() {
        try {
            if (welfareRelationsPresent()) {
                MagicBoxLog.runtime("裹力橙领取提醒：消息订阅关系已存在");
                return;
            }
            JSONArray ids = new JSONArray();
            for (String id : WELFARE_ENTITY_IDS) ids.put(id);
            boolean ok = false;
            JSONObject p1 = new JSONObject();
            p1.put("ownerId", LIFEMSG_OWNER_ID);
            p1.put("entityIds", ids);
            p1.put("subscribeState", "0");
            p1.put("entitySubscribeType", "longterm");
            p1.put("always", true);
            p1.put("keepState", "0");
            ok = tryWelfareSubscribe("modifySubscribeState", p1);
            if (!ok) {
                JSONArray relationList = new JSONArray();
                for (String id : WELFARE_ENTITY_IDS) {
                    JSONObject item = new JSONObject();
                    item.put("entityId", id);
                    item.put("ownerId", LIFEMSG_OWNER_ID);
                    item.put("subscribeState", "0");
                    item.put("entitySubscribeType", "longterm");
                    item.put("always", true);
                    item.put("keepState", "0");
                    item.put("show", false);
                    relationList.put(item);
                }
                JSONObject p2 = new JSONObject();
                p2.put("ownerId", LIFEMSG_OWNER_ID);
                p2.put("relationList", relationList);
                ok = tryWelfareSubscribe("modifySubscribeState", p2);
            }
            if (!ok) {
                JSONObject p3 = new JSONObject();
                p3.put("ownerId", LIFEMSG_OWNER_ID);
                p3.put("entityIds", ids);
                p3.put("entitySubscribeType", "longterm");
                p3.put("always", true);
                ok = tryWelfareSubscribe("subscribe", p3);
            }
            if (!ok) {
                for (String id : WELFARE_ENTITY_IDS) {
                    JSONObject p4 = new JSONObject();
                    p4.put("entityId", id);
                    p4.put("ownerId", LIFEMSG_OWNER_ID);
                    p4.put("subscribeState", "0");
                    p4.put("entitySubscribeType", "longterm");
                    p4.put("always", true);
                    if (tryWelfareSubscribe("modifySubscribeState", p4)) {
                        ok = true;
                        break;
                    }
                }
            }
            MagicBoxLog.runtime("裹力橙领取提醒：" + (ok ? "消息订阅成功" : "自动订阅未成功，将直接尝试发奖"));
        } catch (Throwable t) {
            MagicBoxLog.runtime("裹力橙领取提醒：订阅异常 " + t.getClass().getSimpleName());
        }
    }

    private boolean tryWelfareSubscribe(String action, JSONObject payload) {
        try {
            rpc("alipay.lifemsgprod.message." + action, payload);
            TimeUtil.sleep(600L);
            return welfareRelationsPresent();
        } catch (Throwable t) {
            return false;
        }
    }

    private JSONObject rpc(String method, JSONObject requestData) {
        try {
            String raw = ApplicationHook.requestString(method, new JSONArray().put(requestData).toString());
            return parseRpc(raw);
        } catch (Throwable t) {
            // RPC 异常进异常日志（完整堆栈）；调用方按 success=false 定论并交诊断
            Log.err(TAG, "RPC异常 " + method + ":", t);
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
