package io.github.aw1y2z.sesame.model.base;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 完成任务的另一种实现方案：完成接口被 400000040「不支持rpc调用」拒绝时，换
 * {@code com.alipay.antfarm.doFarmTask} 再试。
 *
 * <p>该接口的响应不可信（常回 102「服务器正在开小差」而任务其实已生效），所以只发不判，
 * 成败一律以任务列表为准（{@link #verify} 或下一轮列表）。
 */
public final class TaskAlternative {

    /** 庄园路径验证过的 version；服务端不校验 version，各模块可沿用自己那份。 */
    public static final String DEFAULT_VERSION = "1.8.2302070202.46";

    /**
     * 交易/履约类任务关键词：**只认 bizKey**（服务端稳定字段），这类任务只能靠真实交易完成，
     * 用 doFarmTask 伪申报会被判风险操作（服务端回 1009 风控），一律不发，交自动黑名单。
     *
     * <p>关键词逐条来自实际日志里出现过的 bizKey：
     * <pre>
     * OFFLINE_PAY / ONLINE_PAY / MYZY_pay_* / ORCHARD_NORMAL_XIANXIAZHIFU100  → 支付
     * LSHS_xiadan_202509 / SHANGOU_xiadan / HANGOU_xiadan                   → 下单（回收/闪购）
     * ORCHARD_NCLY_CHARGE1_XDDQ / ORCHARD_NORMAL_CHONGZHI9                  → 充值
     * GOLDENBEAN_GAME_CZ_XDDQ_AI / GROUP_DAILY_GAME_CZ / 2026cc_cz6ylyb_fz  → 游戏充值
     * ORCHARD_NORMAL_KUAIDI100 / ORCHARD_NORMAL_JIUYIHUISHOU_VISIT          → 寄件/回收
     * IP_chouchoule_juankuan                                                → 捐款
     * IP_chouchoule_choukuan                                                → 筹款（庄园装扮抽抽乐"伸出援手，点亮希望"等）
     * </pre>
     *
     * <p><b>不要再加 {@code taobao} 这类宽泛词、也不要匹配任务标题</b>：标题/宽泛词会把外跳类
     * 任务误伤成交易类而拒绝申报（如 {@code ORCHARD_NORMAL_TAOBAOTAOLIPAI_VISIT} 曾被 taobao
     * 误拦，随后又被自动拉黑）——外跳类本应去尝试。
     *
     * <p><b>匹配方式按词的歧义度分三档，不能一律用 {@code contains}</b>：短词/缩写（{@code pay}、
     * {@code charge}、{@code _cz}）作为自由子串会命中任意夹带该串的 bizKey——实测良民任务
     * 「逛羊舍喂小羊」等即因此被误判为交易类而永久拉黑。
     * <ul>
     *   <li>{@link #LONG_KEYWORDS}：长拼音词（&ge;6 字母），夹带概率极低，用子串匹配；</li>
     *   <li>{@link #SHORT_KEYWORDS}：英文短词（&le;5 字母），要求两侧不得紧邻字母；</li>
     *   <li>{@code cz} 特判：仅认 {@code game_cz}，或 {@code _cz} 后跟数字（充值 N 元，如
     *       {@code 2026cc_cz6ylyb_fz}）。裸 {@code _cz} 结尾 / 被字母夹带的 {@code cz} 一律不认。</li>
     * </ul>
     */
    private static final String[] LONG_KEYWORDS = {
            // 支付 / 下单 / 缴费 / 充值（拼音连写，长度足够区分）
            // 0.1888：zhifu 移出（子串会误伤 zhifubao 支付宝），见 SHORT_KEYWORDS。
            "xiadan", "goumai", "jiaofei", "huankuan", "chongzhi",
            // 履约：寄件 / 回收
            "kuaidi", "huishou",
            // 酒店
            "jiudian",
            // 捐款/筹款：需真实付款，伪申报会被判风险操作（choukuan=抽抽乐筹款类，如 庄园装扮抽抽乐"伸出援手，点亮希望"）
            "juankuan", "choukuan",
    };

    /** 英文短词：两侧不得紧邻字母（数字/下划线/连字符/首尾都算边界）。 */
    private static final String[] SHORT_KEYWORDS = {
            "pay", "charge",
            // 0.1888：zhifu 从 LONG 移来——子串匹配会误伤 zhifubao（支付宝），
            // 改词界正则：独立的 zhifu 词仍命中，zhifubao 不命中（XR 无此分类器；
            // 鱼塘 11-27/29/30 三次完成「逛玩赚支付宝赚现金」证明该浏览任务可做）。
            "zhifu",
            // 租赁 / 出行 / 机票 / 余额宝
            "zulin", "zuche", "dache", "jipiao", "yuebao",
    };

    /** {@code _cz} 后跟数字（充值 N 元）的判据，如 {@code 2026cc_cz6ylyb_fz}。 */
    private static final Pattern CZ_AMOUNT = Pattern.compile("_cz[0-9]");

    /** bizKey 命中交易/履约类关键词，即视为交易/履约类。 */
    public static boolean isTransactionTask(String bizKey) {
        if (bizKey == null || bizKey.isEmpty()) {
            return false;
        }
        String key = bizKey.toLowerCase();
        for (String keyword : LONG_KEYWORDS) {
            if (key.contains(keyword)) {
                return true;
            }
        }
        for (String keyword : SHORT_KEYWORDS) {
            // 两侧不得紧邻字母：避免 pay/charge/dache 等短词被任意编码串夹带误命中
            if (Pattern.compile("(?<![a-z])" + keyword + "(?![a-z])").matcher(key).find()) {
                return true;
            }
        }
        // 游戏内充值：game_cz 明确，或 _cz 后跟数字（裸 _cz 结尾不算，避免误伤含 cz 的普通任务）
        return key.contains("game_cz") || CZ_AMOUNT.matcher(key).find();
    }

    /** 日志出口（{@code Log.farm/forest/other/goldenBeans}）。 */
    public interface LogSink {
        void log(String message);
    }

    private TaskAlternative() {
    }

    /**
     * 过程行只进运行：带调用方面包屑（框架作用域），无作用域时从登记信息
     * （logPrefix）取，再没有回落「任务兜底申报」。最终行由 sink 出，不双记。
     */
    private static void runtime(String logPrefix, String text) {
        String crumb = Log.breadcrumb();
        String prefix = !crumb.isEmpty() ? crumb + " › 任务兜底申报 › "
                : logPrefix != null && !logPrefix.isEmpty()
                ? logPrefix + " › 任务兜底申报 › " : "任务兜底申报 › ";
        Log.i(prefix + text);
    }

    /** 该任务是否已在本日核对通过（避免后续轮次重复上报与核对）。 */
    public static boolean verifiedToday(String key) {
        return Status.hasFlagToday("TaskAlternative::verify::" + key);
    }

    /** 记下「该任务本日已做成」，后续轮次不再重复上报。 */
    public static void markVerifiedToday(String key) {
        Status.flagToday("TaskAlternative::verify::" + key);
    }

    /**
     * 0.1892：Ca 级失败 spaceCode 列表（XR Ca [67] 的 TaskRecord description，
     * expand='xlightPlugin'，逗号分隔的 spaceCode 列表）。语义是「今天 lb 返回
     * false 过的 spaceCode」，按天存（Status.flagLogList，updateDay 按自然日清）。
     * 与 lb 级 verifiedToday 是两道独立的闸：清掉 lb 级标志后，Ca 级列表仍会拦住
     * 失败过的 spaceCode（用户 2026-12-04 08:11 指出的判断条件缺失项）。
     * XR 的精确语义：description 只在 lb 返回 false 时才 push K（lb 返回 false
     * 只有入口 early return 一种情况，即 hasToday 已记或 spaceCode 为空）。
     * 0.1927：0.1892–0.1926 把「facade 217 / 无卡 / finish 失败」也记进去的
     * 有意偏离已拿掉（见 spec-0.1927 §2.2）。
     * 2026-12-18：lb 级当日门改为只在 finish 602（到头）时关，入口命中时
     * 照 XR 原语义把 spaceCode 记进本列表；0.1958 的「每轮清空列表」已删，
     * 列表只由 Status 每日重置清。
     */
    public static boolean isXlightFailed(String spaceCode) {
        return Status.hasFlagToday("TaskAlternative::xlightFailed::" + spaceCode);
    }

    /** 记下「该 spaceCode 今天已失败」，后续轮次不再调 facade。 */
    public static void markXlightFailed(String spaceCode) {
        Status.flagToday("TaskAlternative::xlightFailed::" + spaceCode);
    }

    /**
     * 兜底伪申报的默认场景码（庄园）。**其它模组必须传自己的**：农场 {@code ORCHARD}、森林 {@code ANTFOREST}…
     * 冒用别的模组的场景会被服务端判"场景不合法"。
     */
    public static final String DEFAULT_SCENE_CODE = "ANTFARM";

    /**
     * 兜底伪申报的默认来源。**各模组可传本家 RPC 的 source**：农场 {@code ANTFARM_ORCHARD}、
     * 新村 {@code AST}、神奇物种 {@code af-biodiversity}、海洋 {@code ANTFOCEAN}…
     */
    public static final String DEFAULT_SOURCE = "H5";

    /** 唯一的 doFarmTask payload，返回原始响应（场景码与来源用默认值：庄园 + H5）。 */
    public static String request(String bizKey, String taskSceneCode, String version) {
        return request(bizKey, taskSceneCode, version, DEFAULT_SCENE_CODE, DEFAULT_SOURCE);
    }

    /** 唯一的 doFarmTask payload，返回原始响应；{@code sceneCode} 需与调用方模组一致。 */
    public static String request(String bizKey, String taskSceneCode, String version, String sceneCode) {
        return request(bizKey, taskSceneCode, version, sceneCode, DEFAULT_SOURCE);
    }

    /** 完整形态：{@code sceneCode} 与 {@code source} 都按调用方模组给（混用会被判"场景不合法"）。 */
    public static String request(String bizKey, String taskSceneCode, String version, String sceneCode,
                                 String source) {
        if (isTransactionTask(bizKey)) {
            runtime(null, "跳过交易/履约类任务[bizKey=" + bizKey + "]：不自动申报");
            return "{}";
        }
        String scene = (sceneCode == null || sceneCode.isEmpty()) ? DEFAULT_SCENE_CODE : sceneCode;
        String src = (source == null || source.isEmpty()) ? DEFAULT_SOURCE : source;
        String args = "[{\"bizKey\":\"" + bizKey + "\",\"requestType\":\"RPC\",\"sceneCode\":\"" + scene + "\","
                + "\"source\":\"" + src + "\",\"taskSceneCode\":\"" + taskSceneCode + "\",\"version\":\""
                + version + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.doFarmTask", args);
    }

    public static JSONObject doFarmTask(String bizKey, String taskSceneCode, String version) throws JSONException {
        return new JSONObject(request(bizKey, taskSceneCode, version));
    }

    public static JSONObject doFarmTask(String bizKey, String taskSceneCode, String version, String sceneCode)
            throws JSONException {
        return new JSONObject(request(bizKey, taskSceneCode, version, sceneCode));
    }

    public static JSONObject doFarmTask(String bizKey, String taskSceneCode, String version, String sceneCode,
                                        String source) throws JSONException {
        return new JSONObject(request(bizKey, taskSceneCode, version, sceneCode, source));
    }

    /** 日志片段 {@code resultCode/memo}（{@code desc}、{@code resultDesc} 兜底）。 */
    public static String describe(JSONObject jo) {
        if (jo == null) {
            return "无响应";
        }
        String code = jo.optString("resultCode", jo.optString("code", ""));
        String memo = jo.optString("memo", jo.optString("desc", jo.optString("resultDesc", "")));
        if (code.isEmpty() && memo.isEmpty()) {
            return "无响应";
        }
        return code + "/" + memo;
    }

    /** 是否该换另一种实现方案：400000040 且 taskSceneCode 非空。 */
    public static boolean hit(JSONObject failJo, String taskSceneCode) {
        return taskSceneCode != null && !taskSceneCode.trim().isEmpty()
                && MessageUtil.isUnsupportedRpc(failJo);
    }

    /** version 取 {@link #DEFAULT_VERSION}。 */
    public static JSONObject trigger(Map<String, String> pending, String taskId, String taskTitle,
                                     String bizKey, String taskSceneCode, String logPrefix, LogSink sink) {
        return trigger(pending, taskId, taskTitle, bizKey, taskSceneCode, DEFAULT_VERSION, logPrefix, sink);
    }

    /**
     * 发请求 + 打日志 + 登记 {@code taskId -> taskTitle}（{@code pending} 可为 null）；不做成败判定。
     *
     * @return doFarmTask 的响应；调用异常返回 null（按未触发处理）
     */
    public static JSONObject trigger(Map<String, String> pending, String taskId, String taskTitle,
                                     String bizKey, String taskSceneCode, String version,
                                     String logPrefix, LogSink sink) {
        return trigger(pending, taskId, taskTitle, bizKey, taskSceneCode, version, DEFAULT_SCENE_CODE,
                logPrefix, sink);
    }

    /** 指定伪申报场景码（各模组不同，见 {@link #DEFAULT_SCENE_CODE}）。 */
    public static JSONObject trigger(Map<String, String> pending, String taskId, String taskTitle,
                                     String bizKey, String taskSceneCode, String version, String sceneCode,
                                     String logPrefix, LogSink sink) {
        return trigger(pending, taskId, taskTitle, bizKey, taskSceneCode, version, sceneCode, "H5",
                logPrefix, sink);
    }

    /** 指定伪申报场景码 + 来源。 */
    public static JSONObject trigger(Map<String, String> pending, String taskId, String taskTitle,
                                     String bizKey, String taskSceneCode, String version, String sceneCode,
                                     String source, String logPrefix, LogSink sink) {
        try {
            if (isTransactionTask(bizKey)) {
                runtime(logPrefix, "跳过[" + taskTitle + "]：bizKey=" + bizKey + "，交易/履约类不自动申报");
                // 跳过 = 该任务不会完成：同样登记进同轮核对，由调用方的核对机制把它拉黑。
                // 否则只跳过、不拉黑，任务每天被反复跳过（会员游戏中心/金豆夺宝走的就是这条路）。
                if (pending != null && taskId != null && !taskId.isEmpty()) {
                    pending.put(taskId, taskTitle);
                }
                return null;
            }
            JSONObject doFarmJo = doFarmTask(bizKey, taskSceneCode, version, sceneCode, source);
            if (pending != null && taskId != null && !taskId.isEmpty()) {
                pending.put(taskId, taskTitle);
            }
            String message = logPrefix + "🕓已触发[" + taskTitle + "]#响应=" + describe(doFarmJo)
                    + "，结果以任务列表为准";
            if (sink != null) {
                sink.log(message);
            } else {
                Log.other(message);
            }
            return doFarmJo;
        } catch (Throwable t) {
            Log.err("TaskAlternative", "兜底申报异常 trigger err:", t);
            return null;
        }
    }

    // ==================== 同轮核对 ====================

    /** 同轮核对配置。{@code blacklistByTitle} true=拉黑写任务标题，false=写 taskId。 */
    public static final class VerifyConfig {
        private final String moduleName;
        private final String taskListField;
        private final String listDisplay;
        private final String logPrefix;
        private final boolean blacklistByTitle;
        private final LogSink sink;

        public VerifyConfig(String moduleName, String taskListField, String listDisplay,
                            String logPrefix, boolean blacklistByTitle, LogSink sink) {
            this.moduleName = moduleName;
            this.taskListField = taskListField;
            this.listDisplay = listDisplay;
            this.logPrefix = logPrefix;
            this.blacklistByTitle = blacklistByTitle;
            this.sink = sink;
        }
    }

    /** 重拉任务列表并返回仍未完成的 id；拉取失败返回 null。 */
    public interface TaskListSnapshot {
        Set<String> stillTodo() throws Exception;
    }

    /**
     * 同轮核对：等 3 秒 → 重拉列表 → 仍未完成才拉黑，否则打当日标记（静默，不输出日志）。
     *
     * @return 是否有任务确认完成
     */
    public static boolean verify(Map<String, String> pending, VerifyConfig cfg, TaskListSnapshot snapshot) {
        return verifyDetailed(pending, cfg, snapshot).confirmed > 0;
    }

    /** 同轮核对的计数版（0.1869④汇总行用）：返回确认完成数与拉黑数。 */
    public static final class VerifyOutcome {
        public final int confirmed;
        public final int blacklisted;
        /** 核对那一刻不在列表里的（只记行，不算成功不计数；旧两路版恒 0） */
        public final int absent;
        public VerifyOutcome(int confirmed, int blacklisted) {
            this(confirmed, blacklisted, 0);
        }
        public VerifyOutcome(int confirmed, int blacklisted, int absent) {
            this.confirmed = confirmed;
            this.blacklisted = blacklisted;
            this.absent = absent;
        }
    }

    /** 重拉任务列表并返回 id -> 状态原文（TODO/FINISHED/RECEIVED…）；拉取失败返回 null。 */
    public interface TaskStatusSnapshot {
        Map<String, String> statuses() throws Exception;
    }

    /**
     * 三路核对（2026-12-18）：仍 TODO / FINISHED 或 RECEIVED / 不在列表，分开定论。
     * <p>旧 {@link #verifyDetailed} 只拿到「仍 TODO 的集合」，不在集合里就记成功——
     * 任务在清单里时有时无时（农场「逛好物」70000 五次实证，任务数 40/41 来回跳），
     * 消失那一刻被算成做成了，成功数、遍数、当日标记一起被污染，当天稍后它又以
     * TODO 出现。不在列表这一路既不算成功也不计数拉黑（计数会把偶发消失攒成
     * 熔断），只记一行，下轮清单里还在就由正常流程再做。状态原文认不出的按不在
     * 列表同等处理——没证实的状态不许当成功。
     * <p>游戏中心与金豆还走旧两路版（它们的列表状态词不同），本批只接农场。
     */
    public static VerifyOutcome verifyDetailedByStatus(Map<String, String> pending, VerifyConfig cfg,
                                                       TaskStatusSnapshot snapshot) {
        return verifyDetailedByStatus(pending, cfg, snapshot, null);
    }

    /**
     * 三路核对（带不拉黑名单，2026-12-22）：{@code noBlacklistKeys} 里的任务失败分类是
     * 缺参没发请求 / 无响应 / 本地异常 / 游戏无通道——不是服务端明确不认。仍 TODO 时
     * 只记跳过（当天熔断由调用方的熔断计数管），永不进自动拉黑；翻 FINISHED 照常确认。
     */
    public static VerifyOutcome verifyDetailedByStatus(Map<String, String> pending, VerifyConfig cfg,
                                                       TaskStatusSnapshot snapshot,
                                                       Set<String> noBlacklistKeys) {
        if (pending == null || pending.isEmpty()) {
            return new VerifyOutcome(0, 0);
        }
        Map<String, String> batch = new LinkedHashMap<>(pending);
        pending.clear();
        try {
            TimeUtil.sleep(3000);
            Map<String, String> statuses = snapshot.statuses();
            if (statuses == null) {
                return new VerifyOutcome(0, 0);
            }
            int confirmed = 0;
            int blacklisted = 0;
            int absent = 0;
            for (Map.Entry<String, String> item : batch.entrySet()) {
                String key = item.getKey();
                String title = item.getValue();
                String status = statuses.get(key);
                if ("TODO".equals(status) && noBlacklistKeys != null && noBlacklistKeys.contains(key)) {
                    // 缺参/无响应/无通道：没发成或没确认，待处理（不拉黑，当天熔断由调用方计）
                    cfg.sink.log("[" + title + "] 待处理：核对仍未完成"
                            + "（失败分类为缺参/无响应/无通道，不拉黑，当天熔断）");
                    Log.reportTask(key, Log.Bucket.PENDING);
                } else if ("TODO".equals(status)) {
                    // 服务端清单仍 TODO：失败定论，不冒充跳过；专项最终行由 sink 出
                    cfg.sink.log("[" + title + "] 失败：核对仍未完成，已交给自动拉黑机制");
                    MessageUtil.MarkTaskBlackList(cfg.moduleName, cfg.taskListField, cfg.listDisplay,
                            cfg.blacklistByTitle ? title : key);
                    blacklisted++;
                    Log.reportTask(key, Log.Bucket.FAILED);
                } else if ("FINISHED".equals(status) || "RECEIVED".equals(status)) {
                    markVerifiedToday(key);
                    confirmed++;
                    Log.reportTask(key, true);
                } else {
                    absent++;
                    Log.reportTask(key, Log.Bucket.PENDING);
                    cfg.sink.log("[" + title + "] 待处理：核对时不在任务列表里"
                            + (status == null ? "" : "（状态 " + status + "）")
                            + "，不算完成也不拉黑，下轮清单里还在再做");
                }
            }
            return new VerifyOutcome(confirmed, blacklisted, absent);
        } catch (Throwable t) {
            Log.err("TaskAlternative", "同轮核对异常 verifyDetailedByStatus err:", t);
            return new VerifyOutcome(0, 0);
        }
    }

    public static VerifyOutcome verifyDetailed(Map<String, String> pending, VerifyConfig cfg,
                                               TaskListSnapshot snapshot) {
        if (pending == null || pending.isEmpty()) {
            return new VerifyOutcome(0, 0);
        }
        Map<String, String> batch = new LinkedHashMap<>(pending);
        pending.clear();
        try {
            TimeUtil.sleep(3000);
            Set<String> stillTodo = snapshot.stillTodo();
            if (stillTodo == null) {
                return new VerifyOutcome(0, 0);
            }
            int confirmed = 0;
            int blacklisted = 0;
            for (Map.Entry<String, String> item : batch.entrySet()) {
                String key = item.getKey();
                String title = item.getValue();
                if (stillTodo.contains(key)) {
                    // 只出一条最终行：sink 专项双写运行并带调用方面包屑，不再叠 Log.i 双行
                    cfg.sink.log("[" + title + "] 失败：核对仍未完成，已交给自动拉黑机制");
                    MessageUtil.MarkTaskBlackList(cfg.moduleName, cfg.taskListField, cfg.listDisplay,
                            cfg.blacklistByTitle ? title : key);
                    blacklisted++;
                    Log.reportTask(key, Log.Bucket.SKIPPED);
                } else {
                    // 核对通过是过程、不是结果：结果由调用方的完成/领取行表达，这里再记一条只会重复
                    markVerifiedToday(key);
                    confirmed++;
                    Log.reportTask(key, true);
                }
            }
            return new VerifyOutcome(confirmed, blacklisted);
        } catch (Throwable t) {
            Log.err("TaskAlternative", "同轮核对异常 verify err:", t);
            return new VerifyOutcome(0, 0);
        }
    }
}
