package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.data.task.ExecUnitType;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.idMap.GoldenBeansTaskListMap;

/**
 * 金豆夺宝的入口日常与任务列表处理。
 * <p>
 * 任务列表只处理 sceneCode 与本入口一致的任务；需真实付款、换豆承接类任务直接跳过；
 * 其余 TODO 任务走服务端完成契约，失败且命中不可重试错误时自动加入黑名单。
 */
public final class GoldenBeansTasks {

    /** 任务状态：已完成待领取 */
    private static final String STATUS_FINISHED = "FINISHED";
    /** 任务状态：已完成待领取（服务端另一套命名） */
    private static final String STATUS_TO_RECEIVE = "TO_RECEIVE";
    /** 任务状态：已领取 */
    private static final String STATUS_RECEIVED = "RECEIVED";
    /** 任务状态：已结束 */
    private static final String STATUS_DONE = "DONE";
    /** 任务状态：待完成 */
    private static final String STATUS_TODO = "TODO";

    private final SelectModelField blacklist;
    private final boolean autoBlacklist;

    /**
     * `doFarmTask` 已发出、但响应不足以判定成败的任务：{@code taskId -> 展示名}。
     * <p>由 {@link #verifyPendingTasks} 在本入口列表处理完后按任务列表状态核对。
     */
    private final Map<String, String> pendingVerifyTasks = new LinkedHashMap<>();

    /**
     * @param blacklist     黑名单配置字段，可为 null
     * @param autoBlacklist 是否自动维护默认黑白名单
     */
    public GoldenBeansTasks(SelectModelField blacklist, boolean autoBlacklist) {
        this.blacklist = blacklist;
        this.autoBlacklist = autoBlacklist;
    }

    /** 本次签到是否失败（失败时本入口计为未完成） */
    private boolean signFailed;

    /**
     * 处理单个入口。
     *
     * @return 该入口是否已无待推进任务
     */
    public boolean processEntry(GoldenBeansEntry entry, int interval,
                                boolean signEnabled, boolean popupEnabled, boolean taskEnabled) {
        try {
            JSONObject indexJo;
            try {
                indexJo = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.homeOf(entry.bizType, entry.source));
            } catch (Throwable th) {
                // 主页查询抛异常与查询失败同定论：开着的几项逐项记失败，不留未上报
                indexJo = null;
                Log.err(GoldenBeansSupport.TAG, "金豆[" + entry.alias + "]主页查询 err:", th);
            }
            if (!GoldenBeansSupport.ok(indexJo)) {
                // 主页没查到，开着的几项本轮都跑不了：失败归各本体键，不拆主页查询辅助键；
                // 诊断只交一份（预期失败不进异常，定论行已逐项出）
                String reason = GoldenBeansSupport.describe(indexJo);
                if (signEnabled) {
                    Log.configItem("金豆签到", "goldenBeansSign",
                            () -> GoldenBeansLog.task("金豆签到::" + entry.alias,
                                    "金豆[" + entry.alias + "]签到", Log.Bucket.FAILED,
                                    "主页查询失败：" + reason));
                }
                if (popupEnabled) {
                    Log.configItem("金豆营销弹窗", "goldenBeansVisitGarden",
                            () -> GoldenBeansLog.task("金豆弹窗::" + entry.alias,
                                    "金豆[" + entry.alias + "]弹窗", Log.Bucket.FAILED,
                                    "主页查询失败：" + reason));
                }
                if (taskEnabled) {
                    Log.configItem("金豆任务", "goldenBeansAutoTask",
                            () -> GoldenBeansLog.task("金豆任务::" + entry.alias,
                                    "金豆[" + entry.alias + "]任务", Log.Bucket.FAILED,
                                    "主页查询失败：" + reason));
                }
                GoldenBeansLog.diagnoseIfUnexpected(
                        "金豆[" + entry.alias + "]主页 · 查询",
                        "goldenbean.home(" + entry.bizType + ")", indexJo,
                        "本入口开着的项本轮不跑，下轮再试", "入口=" + entry.alias);
                return false;
            }

            // 签到/弹窗属于该入口的"待推进项"：失败时本入口即为未完成，否则当天不会再重试
            // 三个开关交错在两个入口里跑：同 code 多段累计，框架会把农场/炼金两段合到同一配置项
            boolean[] resolved = {true};
            JSONObject[] home = {indexJo};

            if (signEnabled) {
                Log.configItem("金豆签到", "goldenBeansSign", () -> {
                    JSONObject signedSync = doSign(home[0], entry, interval);
                    if (signedSync != null) {
                        home[0] = signedSync;
                    }
                    if (signFailed) {
                        resolved[0] = false;
                    }
                });
            }

            if (popupEnabled) {
                Log.configItem("金豆营销弹窗", "goldenBeansVisitGarden", () -> {
                    if (!clickPopup(home[0], entry, interval)) {
                        resolved[0] = false;
                    }
                });
            }

            if (taskEnabled) {
                boolean[] taskResolved = {false};
                Log.configItem("金豆任务", "goldenBeansAutoTask",
                        () -> taskResolved[0] = runTaskList(entry, interval));
                return taskResolved[0] && resolved[0];
            }
            return resolved[0];
        } catch (Throwable th) {
            GoldenBeansLog.result("金豆[" + entry.alias + "]入口 失败：处理异常（"
                    + th.getClass().getSimpleName() + "），逐项定论见上");
            Log.err(GoldenBeansSupport.TAG, "金豆[" + entry.alias + "]入口 err:", th);
            return false;
        }
    }

    /**
     * 每日签到：从主页 signInfo 中找出今日未签到的 signKey 并提交。
     *
     * @return 签到后的同步响应，供后续弹窗与任务使用
     */
    /** 金豆签到当日完成标记：按入口区分（农场 / 炼金各自的签到列表互不相通） */
    private static String signFlag(GoldenBeansEntry entry) {
        return "goldenBeans::sign::" + entry.bizType;
    }

    private JSONObject doSign(JSONObject indexJo, GoldenBeansEntry entry, int interval) {
        signFailed = false;
        String taskKey = "金豆签到::" + entry.alias;
        String display = "金豆[" + entry.alias + "]签到";
        // 签到当日已完成标记：✓自动签到强制选中时绕过、照查主页
        // （signList 今日项 signed=true 服务端兜底，不重复提交）
        if (Status.hasFlagToday(signFlag(entry))
                && !ExecContext.forceBypasses("goldenBeansSign", ExecUnitType.FORCE_BYPASS)) {
            Log.reportTask(taskKey, Log.Bucket.SKIPPED);
            return null;
        }
        try {
            JSONObject signInfo = indexJo.optJSONObject("signInfo");
            if (signInfo == null) {
                GoldenBeansLog.failRaw(taskKey, display, display + " · 主页解析",
                        "goldenbean.home(" + entry.bizType + ")", "MISSING_SIGN_INFO",
                        "未返回签到信息", indexJo, "本轮不签，下轮再试", "入口=" + entry.alias);
                return null;
            }
            JSONArray signList = signInfo.optJSONArray("signList");
            if (signList == null) {
                GoldenBeansLog.failRaw(taskKey, display, display + " · 主页解析",
                        "goldenbean.home(" + entry.bizType + ")", "MISSING_SIGN_LIST",
                        "签到列表为空", indexJo, "本轮不签，下轮再试", "入口=" + entry.alias);
                return null;
            }
            for (int i = 0; i < signList.length(); i++) {
                JSONObject sign = signList.optJSONObject(i);
                if (sign == null || !sign.optBoolean("today", false) || sign.optBoolean("signed", false)) {
                    continue;
                }
                String signKey = sign.optString("signKey", "").trim();
                if (signKey.isEmpty()) {
                    signFailed = true;
                    GoldenBeansLog.failRaw(taskKey, display, display + " · 主页解析",
                            "goldenbean.home(" + entry.bizType + ")", "MISSING_SIGN_KEY",
                            "缺少服务端签到密钥", sign, "本轮不签，下轮再试",
                            "入口=" + entry.alias);
                    return null;
                }
                JSONObject signResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.checkInOf(entry.bizType, entry.source, signKey));
                if (!GoldenBeansSupport.ok(signResponse)) {
                    signFailed = true;
                    GoldenBeansLog.fail(taskKey, display, display + " · 签到请求",
                            "goldenbean.checkIn(" + entry.bizType + ")", signResponse,
                            "本轮未签成，下轮再试", "入口=" + entry.alias);
                    return null;
                }
                GoldenBeansSupport.pause(interval);
                JSONObject syncResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.pullOf(entry.bizType, entry.source,
                                "JAR_INFO", "SIGN", "MARKETING_POPUP", "TASK_LIST"));
                if (GoldenBeansSupport.todaySigned(syncResponse)) {
                    // 收益只认签到回包确认的豆数；签到列表里的面额是预告，未确认不计
                    int awardCount = GoldenBeansSupport.awardCount(signResponse);
                    int continuousDays = sign.optInt("currentContinuousCount",
                            sign.optInt("continuousCount", 0));
                    String dayInfo = continuousDays > 0 ? "第" + continuousDays + "天" : "";
                    String awardText = awardCount > 0 ? "获得" + awardCount + "豆" : "";
                    // 服务端回读已确认今日签到：落当日标记，后续运行不再查询/提交该入口签到
                    Status.flagToday(signFlag(entry));
                    GoldenBeansLog.task(taskKey, display, Log.Bucket.SUCCESS,
                            (dayInfo + (dayInfo.isEmpty() || awardText.isEmpty() ? "" : "，")
                                    + awardText));
                    Log.addReward("金豆", awardCount);
                } else {
                    // 已提交签到但服务端未确认：视为未完成，下轮重试（重试只会得到"已签到"，无副作用）
                    signFailed = true;
                    GoldenBeansLog.task(taskKey, display, Log.Bucket.PENDING,
                            "已提交但未通过服务端状态确认，下轮再确认");
                    GoldenBeansLog.diagnoseIfUnexpected(display + " · 状态回查",
                            "goldenbean.pull(" + entry.bizType + ",SIGN)", syncResponse,
                            "签到未确认不记收益，下轮再确认", "入口=" + entry.alias);
                }
                return syncResponse;
            }
            for (int i = 0; i < signList.length(); i++) {
                JSONObject sign = signList.optJSONObject(i);
                if (sign != null && sign.optBoolean("today", false) && sign.optBoolean("signed", false)) {
                    // 本轮主页 signInfo 里今日项已 signed=true：服务端回读确认，落当日标记
                    Status.flagToday(signFlag(entry));
                    break;
                }
            }
            GoldenBeansLog.task(taskKey, display, Log.Bucket.SKIPPED, "今日已签到");
        } catch (Throwable th) {
            signFailed = true;
            GoldenBeansLog.task(taskKey, display, Log.Bucket.FAILED,
                    "签到异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, display + " err:", th);
        }
        return null;
    }

    /** 营销弹窗触发（浏览类动作）
     *
     * @return 触发是否成功；失败时该入口不计入"已完成"，下轮还会重试
     */
    private boolean clickPopup(JSONObject indexJo, GoldenBeansEntry entry, int interval) {
        String taskKey = "金豆弹窗::" + entry.alias;
        String display = "金豆[" + entry.alias + "]弹窗";
        try {
            JSONObject marketingTask = indexJo.optJSONObject("marketingPopupTask");
            if (marketingTask == null) {
                Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                return true;
            }
            String taskId = marketingTask.optString("taskId", "").trim();
            String triggerType = marketingTask.optString("triggerType", "").trim();
            if (triggerType.isEmpty()) {
                triggerType = goldenbeansRpcCall.TRIGGER_MARKETING_POPUP;
            }
            if (taskId.isEmpty()) {
                GoldenBeansLog.failRaw(taskKey, display, display + " · 主页解析",
                        "goldenbean.home(" + entry.bizType + ")", "MISSING_TASK_ID",
                        "缺少服务端任务标识", marketingTask, "本轮不触发，下轮再试",
                        "入口=" + entry.alias);
                return true;
            }
            JSONObject triggerResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.fireOf(
                    entry.bizType, entry.source, taskId, triggerType));
            if (!GoldenBeansSupport.ok(triggerResponse)) {
                GoldenBeansLog.fail(taskKey, display, display + " · 触发请求",
                        "goldenbean.fire(" + entry.bizType + ")", triggerResponse,
                        "本轮未触发，下轮再试", "入口=" + entry.alias);
                return false;
            }
            GoldenBeansSupport.pause(interval);
            JSONObject syncResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "MARKETING_POPUP"));
            if (GoldenBeansSupport.ok(syncResponse)) {
                GoldenBeansLog.task(taskKey, display, Log.Bucket.SUCCESS, "已点击触发");
            } else {
                // 触发请求已发出，仅回查失败：不再重试，避免重复触发
                GoldenBeansLog.task(taskKey, display, Log.Bucket.PENDING,
                        "已触发但回查失败，不重复触发");
                GoldenBeansLog.diagnoseIfUnexpected(display + " · 回查",
                        "goldenbean.pull(" + entry.bizType + ",MARKETING_POPUP)",
                        syncResponse, "已触发不重试，回查结果待下轮主页确认",
                        "入口=" + entry.alias);
            }
            return true;
        } catch (Throwable th) {
            GoldenBeansLog.task(taskKey, display, Log.Bucket.FAILED,
                    "弹窗异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, display + " err:", th);
            return false;
        }
    }

    /**
     * 任务列表处理：领取已完成任务奖励、完成服务端允许直接完成的任务。
     *
     * @return 该入口是否已无待推进任务
     */
    private boolean runTaskList(GoldenBeansEntry entry, int interval) {
        boolean unresolved = false;
        try {
            JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                GoldenBeansLog.fail("金豆任务::" + entry.alias,
                        "金豆[" + entry.alias + "]任务",
                        "金豆[" + entry.alias + "]任务 · 列表查询",
                        "goldenbean.pull(" + entry.bizType + ",TASK_LIST)", syncJo,
                        "本轮不做任务，下轮再试", "入口=" + entry.alias);
                return false;
            }
            JSONArray taskList = syncJo.optJSONArray("taskList");
            if (taskList == null) {
                GoldenBeansLog.failRaw("金豆任务::" + entry.alias,
                        "金豆[" + entry.alias + "]任务",
                        "金豆[" + entry.alias + "]任务 · 列表查询",
                        "goldenbean.pull(" + entry.bizType + ",TASK_LIST)",
                        "MISSING_TASK_LIST", "未返回任务列表", syncJo,
                        "本轮不做任务，下轮再试", "入口=" + entry.alias);
                return true;
            }

            int total = 0;
            int handled = 0;
            boolean changed = false;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                // 两个入口的任务场景不同，只处理属于当前入口的任务
                if (!entry.taskSceneCode.equals(task.optString("sceneCode", "").trim())) {
                    continue;
                }
                total++;
                String taskId = task.optString("taskId", "").trim();
                String taskStatus = task.optString("taskStatus", "").trim().toUpperCase();
                String actionType = task.optString("actionType", "").trim();
                String blacklistKey = blacklistKey(task);
                String taskName = displayName(task);

                String taskKey = "goldenbeans::" + entry.alias + "/" + (taskId.isEmpty() ? blacklistKey : taskId);
                // 黑名单任务跳过；已完成待领取的仍执行领奖，兼容以标题为键的旧黑名单项
                if (isBlacklisted(blacklistKey, taskName)) {
                    if (STATUS_FINISHED.equals(taskStatus) || STATUS_TO_RECEIVE.equals(taskStatus)) {
                        GoldenBeansSupport.pause(interval);
                        // 领奖失败要计入未完成，下轮还会重试（与下面非黑名单分支保持一致）
                        if (claimAward(entry, taskId, taskName)) {
                            changed = true;
                        } else {
                            unresolved = true;
                        }
                    } else {
                        // 黑名单跳过静默：条目由用户在配置页维护，内容恒定，不打日志（计数里记跳过）
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    }
                    continue;
                }

                if (STATUS_RECEIVED.equals(taskStatus) || STATUS_DONE.equals(taskStatus)) {
                    handled++;
                    Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                    continue;
                }

                if (STATUS_FINISHED.equals(taskStatus) || STATUS_TO_RECEIVE.equals(taskStatus)) {
                    GoldenBeansSupport.pause(interval);
                    if (claimAward(entry, taskId, taskName)) {
                        handled++;
                        changed = true;
                    } else {
                        unresolved = true;
                    }
                    continue;
                }

                if (STATUS_TODO.equals(taskStatus)) {
                    // 底线：付款类/交易类一律不申报、一次即**永久**拉黑
                    // （原先只"跳过"：不写黑名单，解禁周期外还会反复回到待办）
                    if (isPayTask(taskId) || TaskAlternative.isTransactionTask(taskId)) {
                        MessageUtil.MarkTaskBlackListPermanent("goldenbeans", "GoldenBeansTaskList",
                                "金豆夺宝任务", taskName);
                        GoldenBeansLog.task(taskKey,
                                "金豆[" + entry.alias + "]任务[" + taskName + "]",
                                Log.Bucket.SKIPPED, "交易/支付类不申报，已永久拉黑");
                        continue;
                    }
                    if (goldenbeansRpcCall.TASK_TYPE_EXCHANGE.equals(taskId)) {
                        GoldenBeansLog.runtime("金豆[" + entry.alias + "]任务[" + taskName + "]由"
                                + (entry == GoldenBeansEntry.ALCHEMY ? "芝麻粒换豆" : "肥料换豆")
                                + "配置项处理（过程）");
                        // 换豆有自己的配置项计数，这里只记跳过不重复算
                        Log.reportTask(taskKey, Log.Bucket.SKIPPED);
                        continue;
                    }
                    GoldenBeansSupport.pause(interval);
                    // 多次任务（rightsTimesLimit>1）一次补齐：逐档取不同的策略键，否则第一档落下
                    // 当日标记后后续档位全被挡下、任务停在第一档
                    int rightsTimes = task.optInt("rightsTimes", 0);
                    int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
                    int remain = rightsTimesLimit > rightsTimes ? rightsTimesLimit - rightsTimes : 1;
                    boolean anyDone = false;
                    int doneStages = 0;
                    int triggeredStages = 0;
                    for (int cnt = 0; cnt < remain; cnt++) {
                        // 最后一档才走列表复核：中间档是"里程碑"语义（列表要打满才变完成），
                        // 按响应推进即可，否则中间档会被判"未完成"、break 掉后续档位
                        Outcome stageOutcome = finishTask(entry, taskId, taskName,
                                rightsTimes + cnt, cnt == remain - 1);
                        if (stageOutcome != Outcome.DONE && stageOutcome != Outcome.TRIGGERED) {
                            break; // 做不了就收手，不再空转剩余次数
                        }
                        anyDone = true;
                        doneStages++;
                        if (stageOutcome == Outcome.TRIGGERED) {
                            triggeredStages++;
                        }
                        GoldenBeansSupport.pause(interval);
                    }
                    if (anyDone) {
                        handled++;
                        changed = true;
                        // 多档合并一行定论（逐档过程只进运行，计数键带档位是尝试策略当日标记所需）；
                        // 伪申报档位未核对前只报待处理，不提前报完成
                        String word = doneStages < remain ? "部分完成"
                                : triggeredStages > 0 ? "待处理" : "完成";
                        GoldenBeansLog.result("金豆[" + entry.alias + "]任务[" + taskName + "] "
                                + word + "：本轮推进" + doneStages + "/" + remain + "档"
                                + (triggeredStages > 0
                                        ? "，其中" + triggeredStages + "档已触发待任务列表核对" : ""));
                    } else {
                        GoldenBeansLog.runtime("金豆[" + entry.alias + "]任务[" + taskName
                                + "]本轮未推进，动作类型"
                                + (actionType.isEmpty() ? "未知" : actionType) + "（过程）");
                        unresolved = true;
                    }
                    continue;
                }

                GoldenBeansLog.task(taskKey, "金豆[" + entry.alias + "]任务[" + taskName + "]",
                        Log.Bucket.PENDING, "未知任务状态" + taskStatus + "，待下轮确认");
                GoldenBeansLog.diagnose("金豆[" + entry.alias + "]任务[" + taskName + "] · 状态判定",
                        "goldenbean.pull(" + entry.bizType + ",TASK_LIST)",
                        "UNKNOWN_TASK_STATUS", "未知任务状态" + taskStatus,
                        task.toString(), "本轮不做该任务，下轮再确认", false,
                        "入口=" + entry.alias, "", "");
                unresolved = true;
            }
            if (total == 0) {
                Log.reportTask("金豆任务::" + entry.alias, Log.Bucket.SKIPPED);
            }

            // 核对本轮 doFarmTask 的结果（响应不可信，以任务列表为准）
            if (verifyPendingTasks(entry)) {
                changed = true;
            }

            // 仅在**本轮有新动作**时打统计并重拉列表：total/handled 是列表快照（已领数跨轮恒定），
            // 每轮照打等于重复播报同一组数字；本轮无动作时静默
            if (changed) {
                GoldenBeansLog.runtime("金豆[" + entry.alias + "]任务共" + total
                        + "个，本轮处理" + handled + "个（过程汇总，逐项定论见上）");
                GoldenBeansSupport.pause(interval);
                goldenbeansRpcCall.pullOf(entry.bizType, entry.source, "FARM_TASK", "TASK_LIST");
            }
        } catch (Throwable th) {
            GoldenBeansLog.result("金豆[" + entry.alias + "]任务 失败：任务列表处理异常（"
                    + th.getClass().getSimpleName() + "），逐项定论见上");
            Log.err(GoldenBeansSupport.TAG, "金豆[" + entry.alias + "]任务 err:", th);
            return false;
        }
        return !unresolved;
    }

    private boolean isBlacklisted(String blacklistKey, String taskName) {
        if (blacklist == null || blacklist.getValue() == null) {
            return false;
        }
        return blacklist.getValue().contains(blacklistKey) || blacklist.getValue().contains(taskName);
    }

    /**
     * 黑名单键：使用服务端稳定标识 taskId（缺失回退 groupId），
     * 避免展示标题变化导致黑名单匹配失效。
     */
    private String blacklistKey(JSONObject task) {
        String taskId = task.optString("taskId", "").trim();
        if (!taskId.isEmpty()) {
            return taskId;
        }
        String groupId = task.optString("groupId", "").trim();
        if (!groupId.isEmpty()) {
            return groupId;
        }
        return displayName(task);
    }

    /** 任务展示名：优先服务端标题（含 taskDisplayConfig.title） */
    private String displayName(JSONObject task) {
        String title = task.optString("title", "").trim();
        if (title.isEmpty()) {
            JSONObject displayConfig = task.optJSONObject("taskDisplayConfig");
            if (displayConfig != null) {
                title = displayConfig.optString("title", "").trim();
            }
        }
        if (title.isEmpty()) {
            title = task.optString("taskId", "").trim();
        }
        return title;
    }

    /** 支付类任务需要用户真实付款，无法自动完成 */
    private boolean isPayTask(String taskId) {
        if (taskId == null || taskId.isEmpty()) {
            return false;
        }
        String upper = taskId.toUpperCase();
        return upper.contains("ZHIFU") || upper.contains("_PAY");
    }

    private Outcome finishTask(GoldenBeansEntry entry, String taskId, String taskName, int stage,
                               boolean lastStage) {
        if (taskId == null || taskId.isEmpty()) {
            GoldenBeansLog.failRaw("goldenbeans::" + entry.alias + "/" + taskName,
                    "金豆[" + entry.alias + "]任务[" + taskName + "]",
                    "金豆[" + entry.alias + "]任务[" + taskName + "] · 完成请求",
                    "goldenbean.submitTask(" + entry.bizType + ")", "MISSING_TASK_ID",
                    "缺少服务端任务标识", null, "本轮不做该任务，下轮再试",
                    "入口=" + entry.alias);
            return Outcome.UNABLE;
        }
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        // 完成与否一律以任务列表为准（探针 probeGoldenBeansStatus 复核），响应不可信；
        // 兜底后的核对仍交给本模块的 verifyPendingTasks，故 listField 传 null（黑名单由 verify 管）
        // key 带档位：多次任务每推进一档都是新的尝试，否则后续档位会被当日标记挡下
        TaskAttemptPolicy.Site site = new TaskAttemptPolicy.Site(
                null, "金豆[" + entry.alias + "]任务", null, entry.taskSceneCode,
                (k) -> probeGoldenBeansStatus(entry, taskId));
        if (!lastStage) {
            // 多档里程碑的中间档：列表要打满才变完成，列表复核在这里永远判"未完成"，
            // 会把成功的提交改判成做不了、break 掉后续档位（与森林兑换同形态）
            site = site.withTrustResponse();
        }
        Outcome outcome = TaskAttemptPolicy.handle(
                "goldenbeans::" + entry.alias + "/" + taskId + "#" + stage, taskName, null,
                () -> attemptFinishTask(entry, taskId, taskName),
                msg -> GoldenBeansLog.result(msg), site);
        return outcome;
    }

    /** 任务提交：做不了的不拉黑、交给兜底方案；其它错误码才算真做不了（仍计入自动拉黑） */
    private Outcome attemptFinishTask(GoldenBeansEntry entry, String taskId, String taskName) {
        try {
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.submitTaskOf(
                    entry.bizType, entry.source, entry.taskSceneCode, taskId));
            if (GoldenBeansSupport.ok(jo)) {
                GoldenBeansLog.runtime("金豆[" + entry.alias + "]任务[" + taskName
                        + "]已提交，待列表确认（过程）");
                return Outcome.DONE;
            }
            String failMessage = GoldenBeansSupport.describe(jo);
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 另一种实现方案（见 TaskAlternative）；乐园游戏类任务会被 finishTaskantorchard 以 400000040 拒绝。
            // 本模块自行伪申报并登记同轮核对（verifyPendingTasks），故返回 FORGED 而不是交给通用类。
            // 场景码/来源用本入口自己的（各入口不同），不能用兜底默认的庄园
            if (TaskAlternative.hit(jo, entry.taskSceneCode)) {
                TaskAlternative.trigger(pendingVerifyTasks, taskId, taskName, taskId, entry.taskSceneCode,
                        goldenbeansRpcCall.VERSION, entry.taskSceneCode, entry.source,
                        "金豆[" + entry.alias + "]任务", msg -> GoldenBeansLog.runtime(msg));
                return Outcome.FORGED;
            }
            // 其它错误码（支付/配置类）= 真做不了，仍计入自动拉黑；定论行由尝试策略出，
            // 这里只把非预期原始返回交长诊断，预期失败不进异常
            MessageUtil.checkResultCodeAndMarkTaskBlackList("GoldenBeansTaskList", taskId, jo);
            GoldenBeansLog.runtime("金豆[" + entry.alias + "]任务[" + taskName
                    + "]提交未成功：" + failMessage + "（过程）");
            GoldenBeansLog.diagnoseIfUnexpected(
                    "金豆[" + entry.alias + "]任务[" + taskName + "] · 完成请求",
                    "goldenbean.submitTask(" + entry.bizType + ")", jo,
                    "交自动拉黑机制，本轮不再试", "入口=" + entry.alias);
            return Outcome.UNABLE;
        } catch (Throwable th) {
            Log.err(GoldenBeansSupport.TAG,
                    "金豆[" + entry.alias + "]任务[" + taskName + "] err:", th);
        }
        return Outcome.RETRY;
    }

    /**
     * 核对「已触发但响应不可信」的任务：等几秒后重拉本入口任务列表，**仍未完成**的才计入自动拉黑。
     * 以列表为准的原因：{@code doFarmTask} 会回 102 但任务其实已生效，服务端异步推进状态。
     *
     * @return 是否有任务确认完成（用于决定是否再同步一次列表）
     */
    private boolean verifyPendingTasks(GoldenBeansEntry entry) {
        // 日志前缀含入口别名，故每入口现构一份
        TaskAlternative.VerifyConfig cfg = new TaskAlternative.VerifyConfig(
                "goldenbeans", "GoldenBeansTaskList", "金豆夺宝任务",
                "金豆[" + entry.alias + "]任务", false, msg -> GoldenBeansLog.result(msg));
        return TaskAlternative.verify(pendingVerifyTasks, cfg, () -> {
            JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                return null;
            }
            JSONArray taskList = syncJo.optJSONArray("taskList");
            if (taskList == null) {
                return null;
            }
            Set<String> stillTodo = new LinkedHashSet<>();
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null
                        || !STATUS_TODO.equals(task.optString("taskStatus", "").trim().toUpperCase())) {
                    continue;
                }
                String taskId = task.optString("taskId", "").trim();
                if (!taskId.isEmpty()) {
                    stillTodo.add(taskId);
                }
            }
            return stillTodo;
        });
    }

    /** 列表状态探针：重拉本入口任务列表，按 taskId 匹配；仅待办视为未完成（消失即已完成）。 */
    private TaskAttemptPolicy.ProbeResult probeGoldenBeansStatus(GoldenBeansEntry entry, String taskId) {
        try {
            JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray taskList = syncJo.optJSONArray("taskList");
            if (taskList == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null || !taskId.equals(task.optString("taskId", "").trim())) {
                    continue;
                }
                String status = task.optString("taskStatus", "").trim().toUpperCase();
                if (STATUS_TODO.equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.TODO;
                }
                // DONE 与 RECEIVED 同义（本文件状态分派处：两者都算"已领取"），FINISHED / TO_RECEIVE 才是"待领"
                if (STATUS_RECEIVED.equals(status) || STATUS_DONE.equals(status) || "HAS_RECEIVED".equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.RECEIVED;
                }
                return TaskAttemptPolicy.ProbeResult.FINISHED;
            }
            // 任务已从列表消失：视为已完成且已领
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable th) {
            Log.err(GoldenBeansSupport.TAG, "金豆[" + entry.alias + "]任务状态探针 err:", th);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    private boolean claimAward(GoldenBeansEntry entry, String taskId, String taskName) {
        String display = "金豆[" + entry.alias + "]任务[" + taskName + "]";
        if (taskId == null || taskId.isEmpty()) {
            GoldenBeansLog.failRaw("goldenbeans::" + entry.alias + "/" + taskName,
                    display, display + " · 领奖请求",
                    "goldenbean.claimAward(" + entry.bizType + ")", "MISSING_TASK_ID",
                    "缺少服务端任务标识，无法领奖", null, "本轮不领，下轮再试",
                    "入口=" + entry.alias);
            return false;
        }
        // 领奖与完成同一本体键，不拆 #claim 辅助键
        String claimKey = "goldenbeans::" + entry.alias + "/" + taskId;
        try {
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.claimAwardOf(
                    entry.bizType, entry.source, entry.taskSceneCode, taskId));
            if (GoldenBeansSupport.ok(jo)) {
                int award = GoldenBeansSupport.awardCount(jo);
                GoldenBeansLog.task(claimKey, display, Log.Bucket.SUCCESS,
                        "领取成功" + (award > 0 ? "，获得" + award + "豆" : ""));
                Log.addReward("金豆", award);
                return true;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            if (TaskAward.confirmReceivedOrBlackList("金豆[" + entry.alias + "]任务领取",
                    k -> probeGoldenBeansStatus(entry, taskId), taskId, taskName,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("GoldenBeansTaskList", taskId, jo),
                    msg -> GoldenBeansLog.runtime(msg))) {
                // 列表确认已领到，但失败回包里没有可信豆数：只记任务不猜收益
                GoldenBeansLog.task(claimKey, display, Log.Bucket.SUCCESS,
                        "已按任务列表确认领取，豆数未确认不计收益");
                return true;
            }
            GoldenBeansLog.fail(claimKey, display, display + " · 领奖请求",
                    "goldenbean.claimAward(" + entry.bizType + ")", jo,
                    "交自动拉黑机制，本轮不再试", "入口=" + entry.alias);
        } catch (Throwable th) {
            GoldenBeansLog.task(claimKey, display, Log.Bucket.FAILED,
                    "领奖异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(GoldenBeansSupport.TAG, display + "领奖 err:", th);
        }
        return false;
    }

    /**
     * 把两个入口的任务列表同步到本地 idMap（供配置界面选择），并写入默认黑名单。
     *
     * @param logEnabled 签到/弹窗/任务任一开关开着才记行；三开关全关时查询照跑供配置页，关着不记
     */
    public void initTaskListMap(boolean logEnabled) {
        try {
            GoldenBeansTaskListMap.load();
            // 默认黑名单：重试也不会有不同结果的任务（键=服务端taskId，值=展示名）
            // 1) 需要真实付款 / 真实业务动作
            // 2) 需要用户亲自确认
            // 3) 芝麻炼金游戏任务：暂时从黑名单移除，让 finishTask() 尝试完成
            Map<String, String> defaultBlackList = new LinkedHashMap<>();
            defaultBlackList.put("GOLDEN_BEAN_TASK_XIANSHANGZHIFU", "线上支付");
            defaultBlackList.put("GOLDEN_BEAN_TASK_YUEBAO", "余额宝真实业务动作");
            defaultBlackList.put("TEST_PUSH_SUBSCRIBE", "订阅消息需真实确认");
            // 芝麻炼金游戏任务已移除黑名单，将通过 finishTask() API 尝试自动完成
            // 预置黑名单以 MessageUtil 登记为准（单一真相，配置页据此标注"默认"）；
            // 上面的 defaultBlackList 仅剩"展示名"用途（下面灌本地 idMap 用）
            Set<String> defaultKeys = MessageUtil.presetBlackList("goldenbeans", "GoldenBeansTaskList");

            for (Map.Entry<String, String> item : defaultBlackList.entrySet()) {
                GoldenBeansTaskListMap.add(item.getKey(), item.getValue());
            }

            // 两个入口的任务场景不同，需要分别同步各自的列表
            for (GoldenBeansEntry entry : GoldenBeansEntry.ALL) {
                JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                        entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
                if (!GoldenBeansSupport.ok(syncJo)) {
                    if (logEnabled) {
                        GoldenBeansLog.runtime("金豆[" + entry.alias + "]任务列表同步查询失败："
                                + GoldenBeansSupport.describe(syncJo) + "（过程）");
                    }
                    continue;
                }
                JSONArray taskList = syncJo.optJSONArray("taskList");
                if (taskList == null) {
                    continue;
                }
                for (int i = 0; i < taskList.length(); i++) {
                    JSONObject task = taskList.optJSONObject(i);
                    if (task == null || !entry.taskSceneCode.equals(task.optString("sceneCode", "").trim())) {
                        continue;
                    }
                    String key = blacklistKey(task);
                    if (!key.isEmpty()) {
                        GoldenBeansTaskListMap.add(key, displayName(task));
                    }
                }
            }
            GoldenBeansTaskListMap.save();
            if (logEnabled) {
                GoldenBeansLog.runtime("金豆夺宝任务列表已同步到本地（过程）");
            }

            if (!autoBlacklist) {
                return;
            }
            ConfigV2 config = ConfigV2.INSTANCE;
            ModelFields modelFields = config.getModelFieldsMap().get("goldenbeans");
            if (modelFields == null) {
                return;
            }
            SelectModelField taskListField = (SelectModelField) modelFields.get("GoldenBeansTaskList");
            if (taskListField == null) {
                return;
            }

            // 2~4. 批量写回黑/白名单并保存（与其它模块统一走同一执行器；本模块没有预置白名单）
            Set<String> whiteList = new LinkedHashSet<>();
            MessageUtil.syncTaskBlackList("金豆夺宝任务", "GoldenBeansTaskList", defaultKeys, whiteList, taskListField);
        } catch (Throwable th) {
            Log.err(GoldenBeansSupport.TAG, "金豆任务列表同步 err:", th);
        }
    }
}
