package io.github.aw1y2z.sesame.util;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.task.antMember.AntMember;
import io.github.aw1y2z.sesame.util.idMap.AutoBlackListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

public class MessageUtil {
    private static final String TAG = MessageUtil.class.getSimpleName();
    private static final String UNKNOWN_TAG = "Unknown TAG";

    /** 自动拉黑：模糊错误需连续命中的确认次数 */
    private static final int BLACKLIST_CONFIRM_HITS = 3;
    /** 自动拉黑：命中计数的有效期（天），超过该窗口未再命中则重新计数 */
    private static final int BLACKLIST_CONFIRM_WINDOW_DAYS = 3;
    /** 自动拉黑：满该天数后自动解禁并重试一次 */
    private static final int BLACKLIST_RETRY_DAYS = 3;
    /** 自动拉黑：解禁重试的最大次数，超过后永久拉黑、不再自动解禁 */
    private static final int BLACKLIST_MAX_RETRY = 3;

    public static JSONObject newJSONObject(String str) {
        try {
            return new JSONObject(str);
        } catch (Throwable t) {
            Log.err(TAG, "newJSONObject err:", t);
        }
        return null;
    }

    /**
     * 服务端繁忙（102）日志降噪：同一模块（tag）累计打印满该次数后，后续 102 不再打印。
     * <p>这里**只降噪、不拦截**：请求照发——不做跳过、不做退避 sleep、也不写"当日停试"标记。
     */
    private static final int SERVER_BUSY_LOG_LIMIT = 3;
    /** tag → 已打印过的 102 次数（只增不减，进程重启即清零） */
    private static final Map<String, int[]> SERVER_BUSY_LOG_COUNT = new ConcurrentHashMap<>();

    /**
     * 是否服务端繁忙：`resultCode=102` 或文案为"服务器正在开小差"。
     * <p>这类错误是临时性的，既不该拉黑，也不该几秒内连续重试。
     * <p>对调用方的用途：命中后可在"本轮"内放弃后续同类调用（见 {@code AntFarm.listFarmTask} 的领奖）。
     */
    public static boolean isServerBusy(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if ("102".equals(jo.optString("resultCode", "").trim())) {
            return true;
        }
        return jo.optString("memo", "").contains("服务器正在开小差");
    }

    /**
     * 幂等类「此前已生效」应答：服务端明确表示该动作已经做过（已领取 / 已完结 / 无法重复领取）。
     * <p>这类应答是重复调用撞上既有结果的正常态，不是故障：既不写异常日志，也不落模块分类文件，
     * 否则每轮补做都会刷一条 {@code xxx error:任务已领取} 到「其他记录」。
     */
    public static boolean isAlreadyDone(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        for (String field : FAIL_TEXT_FIELDS) {
            String text = jo.optString(field, "");
            if (text.isEmpty()) {
                continue;
            }
            if (text.contains("已领取") || text.contains("已完结")
                    || text.contains("无法重复领取") || text.contains("重复领取")
                    || text.contains("已经领取") || text.contains("已领完")
                    || text.contains("重复签到") || text.contains("已签到")) {
                return true;
            }
        }
        return false;
    }

    /** 在多个文案字段里找关键字（各接口字段不统一，不能只扫 desc） */
    private static boolean anyFieldContains(JSONObject jo, String keyword) {
        for (String field : FAIL_TEXT_FIELDS) {
            if (jo.optString(field, "").contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 结果型日志（2026-12-08 设计）：失败的可读原因。
     * 先取服务端原文（resultDesc/desc/errorMsg/errorMessage/memo/resultView），
     * 没有原文查已证实码表，都拿不到只显码，不编造。
     */
    public static String readableReason(JSONObject jo) {
        if (jo == null) {
            return "无响应（网络或服务端未返回）";
        }
        String[] fields = {"resultDesc", "desc", "errorMsg", "errorMessage", "memo", "resultView", "resultMsg"};
        for (String f : fields) {
            String v = jo.optString(f, "").trim();
            if (!v.isEmpty()) {
                return v;
            }
        }
        // 网关层形状（消费金 1009：{"error":1009,"errorMessage":"访问被拒绝"}）
        // 码在 error/errorTip 里，文案在的时候走文案，只有码的时候也得认得出来
        String code = "";
        for (String f : new String[]{"resultCode", "errorCode", "error", "errorTip"}) {
            code = jo.optString(f, "").trim();
            if (!code.isEmpty()) {
                break;
            }
        }
        switch (code) {
            case "4007":
                return "服务端拒绝记账";
            case "1009":
                return "触发风控，今日不再试";
            case "102":
                return "服务端繁忙";
            case "400000040":
                return "该调用不受支持，已转其他方式";
            case "CAPTCHA_BLOCK":
                return "遇到验证码，当日跳过";
            default:
                return code.isEmpty() ? "响应解析失败" : "[" + code + "]";
        }
    }

    /**
     * 共享判定层失败日志统一出口（2026-12-22 日志规范）：整包不再进异常/运行。
     * <ul>
     *   <li>已领取/已完结幂等应答：静默（不是故障）；</li>
     *   <li>预期业务失败（102 繁忙限次、400000040 转兜底、达上限/库存或余额不足/
     *       已完成/今日已做等）：不进异常、不打堆栈，专项/运行留人话摘要
     *       （102/400000040 是中间腿，只进运行交调用方回落定论）；</li>
     *   <li>非预期：专项/运行人话摘要 + 中间腿长诊断进异常（框架脱敏截断、
     *       诊断编号对应），不记 scope error、不计数——判定层不抢定论，
     *       调用方回落成功不降级结果词，定论失败由调用方报失败桶。</li>
     * </ul>
     * 面包屑用调用方作用域（分组＞入口＞配置项），无作用域从登记信息（tag）取。
     * 这里只管日志：不拦截、不退避、不跳过，判定返回值与拉黑逻辑一字不变。
     */
    public static void printErrorMessage(String tag, JSONObject jo, String errorMessageField) {
        printFailure(tag, jo, errorMessageField);
    }

    private static void printFailure(String tag, JSONObject jo) {
        printFailure(tag, jo, null);
    }

    private static void printFailure(String tag, JSONObject jo, String preferredField) {
        try {
            if (jo == null) {
                runtimeLine(tag, "失败：无响应（网络或服务端未返回），交调用方定论");
                return;
            }
            // 已领取/已完结这类幂等应答不是故障：不打印、不落分类文件
            if (isAlreadyDone(jo)) {
                return;
            }
            if (isUnsupportedRpc(jo)) {
                // 400000040 不代表任务做不了，调用方会转另一种实现方案：
                // 中间腿只进运行，不进异常、不降级回落成功的结果词
                runtimeLine(tag, "未确认成功（预期业务，该调用不受支持，已转其他方式），交调用方定论");
                return;
            }
            if (isServerBusy(jo)) {
                if (shouldLogServerBusy(tag)) {
                    runtimeLine(tag, "未确认成功（预期业务，服务端繁忙），交调用方定论");
                }
                return;
            }
            String memo = preferredField == null ? "" : jo.optString(preferredField, "").trim();
            if (memo.isEmpty()) {
                memo = readableReason(jo);
            }
            String code = errorCode(jo);
            // 专项/运行人话摘要：memo 前缀结果码（如 [4007]），失败原因可按码归类
            recordFailure(tag, code.isEmpty() ? memo : "[" + code + "]" + memo);
            if (!isExpectedBusinessFailure(jo)) {
                Log.diagnosisDeferred(
                        (StringUtil.isEmpty(tag) ? UNKNOWN_TAG : tag) + " · 共享判定",
                        "共享判定（调用方接口未登记）",
                        code.isEmpty() ? "UNKNOWN" : code, memo, jo.toString(),
                        "交调用方定论/回落，本层不计数不降级",
                        1, -1L, "判定标签=" + tag, "接口成功并确认结果", memo);
            }
        } catch (Throwable t) {
            Log.err(TAG, "printFailure err:", t);
        }
    }

    /**
     * 预期业务失败：已领取/达上限/库存或余额不足这类正常态，不进异常。
     * 只认已证实文案口径（与各模块 XLog.expectedBusiness / CallAppLog.expected 同表），
     * 其余按非预期交长诊断，不吞真故障。102/400000040 在 printFailure 里先行分流。
     */
    public static boolean isExpectedBusinessFailure(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (isAlreadyDone(jo) || isServerBusy(jo) || isUnsupportedRpc(jo)
                || "CONFIG_NOT_EXIST".equals(errorCode(jo))) {
            return true;
        }
        String reason = readableReason(jo);
        return reason.contains("上限") || reason.contains("次数用完")
                || reason.contains("已完成") || reason.contains("今日已")
                || reason.contains("库存不足") || reason.contains("无库存")
                || reason.contains("暂无库存") || reason.contains("售罄")
                || reason.contains("余额不足") || reason.contains("额度不足")
                || reason.contains("金豆不足") || reason.contains("肥料不足")
                || reason.contains("饲料不足") || reason.contains("芝麻粒不足");
    }

    /** 过程/摘要行只进运行：带调用方面包屑，无作用域从登记信息（tag）取。 */
    private static void runtimeLine(String tag, String text) {
        String crumb = Log.breadcrumb();
        String prefix = !crumb.isEmpty() ? crumb + " › "
                : (StringUtil.isEmpty(tag) ? UNKNOWN_TAG : tag) + " › ";
        Log.i(prefix + text);
    }

    /**
     * 拉黑记账行（运行）：带调用方面包屑；无作用域时正文已带登记的列表中文名，
     * 不再叠一层前缀。判定/拉黑逻辑不变，只补面包屑。
     */
    private static void recordLine(String text) {
        String crumb = Log.breadcrumb();
        Log.record(crumb.isEmpty() ? text : crumb + " › " + text);
    }

    /** 0.1944：tag → 本轮已打过 error 行的 memo 集合（进程内内存，每轮由农场 resetFailureDedup 清）。 */
    private static final Map<String, Set<String>> FAILURE_LOGGED_MEMOS = new ConcurrentHashMap<>();
    /** 0.1944：tag → 本轮被静默的重复 error 行数（轮末汇总用）。 */
    private static final Map<String, int[]> FAILURE_REPEAT_COUNT = new ConcurrentHashMap<>();

    /**
     * 失败应答属「结果」，按模块 tag 落到对应分类文件（与 {@code Log.forest/farm/...} 一样会同时写一份运行日志）。
     * <p>未登记的 tag 落到「其他记录」：宁可走兜底分类，也不要让结果停在没有模块归属的运行日志里。
     * <p>0.1944：只对 AntOrchard 做本轮去重——同一码+同一文案的 error 行一轮只记一次，
     * 重复的静默只计数（轮末汇总用）；其他模块不动。memo 已带 [结果码] 前缀（见 printErrorMessage）。
     */
    private static void recordFailure(String tag, String memo) {
        String key = StringUtil.isEmpty(tag) ? UNKNOWN_TAG : tag;
        if ("AntOrchard".equals(key)) {
            Set<String> logged = FAILURE_LOGGED_MEMOS.computeIfAbsent(key, k -> new HashSet<>());
            synchronized (logged) {
                if (!logged.add(memo)) {
                    int[] n = FAILURE_REPEAT_COUNT.computeIfAbsent(key, k -> new int[]{0});
                    n[0]++;
                    return; // 重复行静默，只计数
                }
            }
        }
        String crumb = Log.breadcrumb();
        String s = (crumb.isEmpty() ? "" : crumb + " › ") + key + " 失败：" + memo;
        switch (key) {
            case "AntForestV2":
            case "AntDodo":
            case "ProtectEcology":
            case "WhackMole":
                Log.forest(s);
                break;
            case "AntFarm":
            case "AntStall":
            case "AntOrchard":
                Log.farm(s);
                break;
            case "金豆夺宝":
                Log.goldenBeans(s);
                break;
            default:
                Log.other(s);
        }
    }

    /** 0.1944：重置某 tag 的 error 去重（农场每轮开头调，见 AntOrchard.resetRoundCounters）。 */
    public static void resetFailureDedup(String tag) {
        String key = StringUtil.isEmpty(tag) ? UNKNOWN_TAG : tag;
        FAILURE_LOGGED_MEMOS.remove(key);
        FAILURE_REPEAT_COUNT.remove(key);
    }

    /** 0.1944：取某 tag 本轮被静默的重复 error 行数（轮末汇总用，不清零）。 */
    public static int getFailureRepeatCount(String tag) {
        String key = StringUtil.isEmpty(tag) ? UNKNOWN_TAG : tag;
        int[] n = FAILURE_REPEAT_COUNT.get(key);
        return n == null ? 0 : n[0];
    }

    /**
     * 服务端繁忙（102）是否还应该打印日志：同一 tag 前 {@link #SERVER_BUSY_LOG_LIMIT} 次打印，
     * 之后静默（并在最后一次打印时提示"已开始静默"，免得看日志的人以为 102 消失了）。
     */
    private static boolean shouldLogServerBusy(String tag) {
        String key = StringUtil.isEmpty(tag) ? UNKNOWN_TAG : tag;
        int printed;
        synchronized (MessageUtil.class) {
            int[] state = SERVER_BUSY_LOG_COUNT.computeIfAbsent(key, k -> new int[]{0});
            if (state[0] >= SERVER_BUSY_LOG_LIMIT) {
                return false;
            }
            state[0]++;
            printed = state[0];
        }
        if (printed == SERVER_BUSY_LOG_LIMIT) {
            runtimeLine(key, "服务端繁忙：本模块 102 已累计" + printed + "次，后续 102 不再打印日志（请求照常发送）");
        }
        return true;
    }

    /**
     * 任务列表（listTitle）的中文名称，用于日志与设置界面显示；未登记的返回原值。
     * <p>与 {@link #checkResultCodeAndMarkTaskBlackList} 里各 case 的备注保持一致。
     * <p>0.1853：随 MiniGameVendorReporter 从 byff/Sesame-M 移植（该类用它做日志）。
     */
    public static String getTaskListName(String listTitle) {
        if (listTitle == null || listTitle.isEmpty()) {
            return "";
        }
        switch (listTitle) {
            case "AntForestVitalityTaskList":
                return "活力值";
            case "AntForestHuntTaskList":
                return "森林抽抽乐";
            case "MonopolyTaskList":
                return "保护地";
            case "AntFarmDoFarmTaskList":
                return "饲料";
            case "AntFarmDrawMachineTaskList":
                return "装扮抽抽乐";
            case "AntKitchenTaskList":
            case "AntFarmChickenChefTaskList":
                return "小鸡大厨";
            case "AntDodoTaskList":
                return "神奇物种";
            case "AntOceanAntiepTaskList":
                return "海洋普通任务";
            case "AntOceanFishBlackList":
                return "海洋去摸鱼";
            case "AntOrchardTaskList":
                return "肥料";
            case "OrchardChouChouLeTaskList":
            case "AntOrchardDrawTaskList":
                return "农场抽抽乐";
            case "GoldenBeansTaskList":
                return "金豆";
            case "AntStallTaskList":
                return "新村";
            case "AntSportsTaskList":
                return "运动";
            case "AntMemberTaskList":
                return "会员";
            case "MemberCreditSesameTaskList":
                return "芝麻信用芝麻粒";
            default:
                return listTitle;
        }
    }

    /**
     * 按任务列表来源输出日志：森林类写森林日志，庄园/农场类写庄园日志，其余写其他日志。
     * <p>0.1853：随 MiniGameVendorReporter 从 byff/Sesame-M 移植（该类用它做进度日志）。
     */
    public static void logByTaskList(String listTitle, String message) {
        switch (listTitle == null ? "" : listTitle) {
            case "AntForestVitalityTaskList":
            case "AntForestHuntTaskList":
            case "MonopolyTaskList":
            case "AntDodoTaskList":
            case "AntOceanAntiepTaskList":
            case "AntOceanFishBlackList":
                Log.forest(message);
                break;
            case "AntFarmDoFarmTaskList":
            case "AntFarmDrawMachineTaskList":
            case "AntKitchenTaskList":
            case "AntFarmChickenChefTaskList":
            case "AntOrchardTaskList":
            case "OrchardChouChouLeTaskList":
            case "AntOrchardDrawTaskList":
            case "GoldenBeansTaskList":
                Log.farm(message);
                break;
            default:
                Log.other(message);
        }
    }

    public static Boolean checkMemo(JSONObject jo) {
        return checkMemo(UNKNOWN_TAG, jo);
    }

    public static Boolean checkMemo(String tag, JSONObject jo) {
        try {
            if (!"SUCCESS".equals(jo.optString("memo"))) {
                printFailure(tag, jo, jo.has("memo") ? "memo" : null);
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "checkMemo err:", t);
        }
        return false;
    }

    public static boolean isSecurityVerify(JSONObject jo) {
        if (jo == null) return false;
        String text = jo.toString();
        return text.contains("风险") || text.contains("验证后继续") || text.contains("操作存在风险")
                || text.contains("账号存在风险") || text.contains("访问被拒绝")
                || text.contains("被限制") || text.contains("封禁");
    }

    public static Boolean checkResultCode(JSONObject jo) {
        return checkResultCode(UNKNOWN_TAG, jo);
    }

    public static Boolean checkResultCode(String tag, JSONObject jo) {
        try {
            /// 添加空值检查
            if (jo == null) {
                runtimeLine(tag, "失败：无响应（网络或服务端未返回），交调用方定论");
                return false;
            }

            if (jo.optBoolean("success") && jo.optString("desc").equals("处理成功")) {
                return true;
            }

            Object resultCode = jo.opt("resultCode");
            if (resultCode == null) {
                printFailure(tag, jo);
                return false;
            }
            if (resultCode instanceof Integer) {
                return checkResultCodeInteger(tag, jo);
            } else if (resultCode instanceof String) {
                return checkResultCodeString(tag, jo);
            }
            printFailure(tag, jo);
            return false;
        } catch (Throwable t) {
            Log.err(TAG, "checkResultCode err:", t);
        }
        return false;
    }

    public static Boolean checkResultCodeString(String tag, JSONObject jo) {
        try {
            String resultCode = jo.optString("resultCode");
            if (!resultCode.equalsIgnoreCase("SUCCESS") && !resultCode.equals("100")) {
                // CONFIG_NOT_EXIST 是正常响应（用户未配置权益），不打印错误日志
                if ("CONFIG_NOT_EXIST".equals(resultCode)) {
                    return false;
                }
                printFailure(tag, jo, jo.has("resultDesc") ? "resultDesc"
                        : jo.has("resultView") ? "resultView" : null);
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "checkResultCodeString err:", t);
        }
        return false;
    }

    public static Boolean checkResultCodeInteger(String tag, JSONObject jo) {
        try {
            int resultCode = jo.optInt("resultCode");
            if (resultCode != 200) {
                printFailure(tag, jo, jo.has("resultMsg") ? "resultMsg" : null);
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "checkResultCodeInteger err:", t);
        }
        return false;
    }

    public static Boolean checkSuccess(JSONObject jo) {
        return checkSuccess(UNKNOWN_TAG, jo);
    }

    public static Boolean checkSuccess(String tag, JSONObject jo) {
        try {
            if (!jo.optBoolean("success") && !jo.optBoolean("isSuccess")) {
                if (jo.has("errorMsg")) {
                    printErrorMessage(tag, jo, "errorMsg");
                } else if (jo.has("errorMessage")) {
                    printErrorMessage(tag, jo, "errorMessage");
                } else if (jo.has("desc")) {
                    printErrorMessage(tag, jo, "desc");
                } else if (jo.has("resultDesc")) {
                    printErrorMessage(tag, jo, "resultDesc");
                } else if (jo.has("resultView")) {
                    printErrorMessage(tag, jo, "resultView");
                } else {
                    printFailure(tag, jo);
                }
                // 风控信号集中记录（只记，不改变返回值）：
                // CAPTCHA_BLOCK / 1009 的处理在各处都是一致的「当日跳过」，这里直接记这个结果；
                // 1006 代码里没有、含义未证实，按未分类记下来再看样本。
                // 其它失败码（如冲鸭报名的 90910/90909 参数错）不是风控，不记，避免刷屏。
                recordRiskSignal(jo);
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "checkSuccess err:", t);
        }
        return false;
    }

    /**
     * 从一次失败响应里识别风控信号并记到风控日志。
     * <p>两种响应形态都认：RPC 形态（resultCode / code / error）与小程序 HTTP 形态
     * （gdbizweb 的 code / sub_code）。只认三个信号，其余失败码不记。
     * <p>公开给不走 checkSuccess 的自判调用方（它们要带接口名交 Log.diagnosis，
     * 不能因为绕开整包报错就把风控信号一起丢了）。
     */
    public static void recordRiskSignal(JSONObject jo) {
        if (jo == null) {
            return;
        }
        try {
            String message = firstNonEmpty(
                    jo.optString("errorMsg", ""),
                    jo.optString("errorMessage", ""),
                    jo.optString("desc", ""),
                    jo.optString("resultDesc", ""),
                    jo.optString("sub_msg", ""));
            String resultCode = jo.optString("resultCode", "");
            String code = jo.optString("code", "");
            String subCode = jo.optString("sub_code", "");
            if ("CAPTCHA_BLOCK".equals(resultCode) || "CAPTCHA_BLOCK".equals(subCode)) {
                RiskControlLogger.log(RiskControlLogger.Type.CAPTCHA_BLOCK,
                        "resultCode=CAPTCHA_BLOCK" + (message.isEmpty() ? "" : "：" + message),
                        "当日跳过");
                return;
            }
            // 文案只在这里（风控日志记录）兜底：isRiskCode 本身只认码，
            // 拿它当熔断判据的调用方不会被「人气太旺」文案误关一整天
            if (isRiskCode(jo, "1009")
                    || jo.optString("errorMessage", "").contains("人气太旺")) {
                RiskControlLogger.log(RiskControlLogger.Type.RATE_LIMIT_1009,
                        "code=1009" + (message.isEmpty() ? "" : "：" + message),
                        "当日跳过");
                return;
            }
            if ("1006".equals(resultCode) || "1006".equals(code) || "1006".equals(subCode)) {
                RiskControlLogger.log(RiskControlLogger.Type.UNKNOWN_CODE,
                        "code=1006" + (message.isEmpty() ? "" : "：" + message),
                        "已记录");
            }
        } catch (Throwable ignored) {
            // 识别失败也不影响原调用
        }
    }

    /**
     * 几个常见字段里有没有这个码（BaseAntMember.isRiskControl 的同款字段表）。
     * <p>**只认码、不混文案**（2026-12-18 附三验证后公开）：原先末尾还兜一句
     * 「人气太旺」，记风控日志无妨，拿来当当日熔断判据就会把会员那种临时
     * 人气太旺也关一整天。文案兜底挪回了唯一的记录处 recordRiskSignal，
     * 那里的行为一字不变；熔断类调用方（消费金 1009）用这个方法只认码。
     */
    public static boolean isRiskCode(JSONObject jo, String code) {
        if (jo == null) {
            return false;
        }
        String[] fields = {"error", "errorTip", "code", "resultCode", "sub_code"};
        for (String field : fields) {
            if (code.equals(jo.optString(field, "").trim())) {
                return true;
            }
        }
        return false;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return "";
    }

    /**
     * 是否为"可重试错误"（限流、远端异常、网络抖动等）。
     * <p>这类错误只是临时故障，一律不拉黑，避免把任务永久跳过。
     */
    public static boolean isRetryable(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        String code = jo.optString("code", "").trim();
        if (code.isEmpty()) {
            code = jo.optString("resultCode", "").trim();
        }
        if (code.isEmpty()) {
            code = jo.optString("errorCode", "").trim();
        }
        return jo.optBoolean("retryable", false)
                || jo.optBoolean("retriable", false)
                || "3000".equals(code)
                || "REMOTE_INVOKE_EXCEPTION".equals(code);
    }

    /**
     * 拉黑判定要扫的文案字段：各接口字段不统一（desc / resultDesc / resultView / memo / errorMsg …），
     * 原先只扫 desc，会把文案放在其它字段的失败漏掉（表现为"该拉黑却没拉黑、每天白试一次"）。
     */
    private static final String[] FAIL_TEXT_FIELDS = {
            "desc", "resultDesc", "resultView", "memo", "errorMsg", "errorMessage", "resultMsg"
    };

    /**
     * 拉黑目标表：listTitle → {ModelFieldsType, 列表中文名}。
     * <p>决定"拉黑写进哪个模块的哪个字段、日志里怎么称呼这个列表"。
     * <p>**新增任务列表只需在这里加一行**：判据绝大多数走默认
     * （desc 字段命中"不支持rpc调用"＝立即拉黑，其它字段命中＝连续确认），
     * 只有少数列表有额外错误码/文案判据时才需要在 {@link #checkResultCodeAndMarkTaskBlackList} 里加分支。
     */
    private static final Map<String, String[]> BLACKLIST_LIST_TARGETS = new LinkedHashMap<>();

    static {
        BLACKLIST_LIST_TARGETS.put("AntForestVitalityTaskList", new String[]{"AntForestV2", "蚂蚁森林活力值任务"});
        BLACKLIST_LIST_TARGETS.put("AntForestHuntTaskList", new String[]{"AntForestV2", "蚂蚁森林抽抽乐任务"});
        BLACKLIST_LIST_TARGETS.put("MonopolyTaskList", new String[]{"AntForestV2", "新版保护地任务"});
        BLACKLIST_LIST_TARGETS.put("AntFarmDoFarmTaskList", new String[]{"AntFarm", "庄园饲料任务"});
        BLACKLIST_LIST_TARGETS.put("AntFarmDrawMachineTaskList", new String[]{"AntFarm", "庄园装扮抽抽乐任务"});
        BLACKLIST_LIST_TARGETS.put("AntKitchenTaskList", new String[]{"AntFarm", "小鸡大厨任务"});
        BLACKLIST_LIST_TARGETS.put("AntDodoTaskList", new String[]{"AntDodo", "神奇物种任务"});
        BLACKLIST_LIST_TARGETS.put("AntOceanAntiepTaskList", new String[]{"AntOcean", "神奇海洋普通任务"});
        BLACKLIST_LIST_TARGETS.put("AntOceanFishBlackList", new String[]{"AntOcean", "神奇海洋去摸鱼任务"});
        BLACKLIST_LIST_TARGETS.put("AntOrchardTaskList", new String[]{"AntOrchard", "农场肥料任务"});
        BLACKLIST_LIST_TARGETS.put("OrchardChouChouLeTaskList", new String[]{"AntOrchard", "农场抽抽乐任务"});
        BLACKLIST_LIST_TARGETS.put("WelfareFundTaskList", new String[]{"AntMember", "福利金任务"});
        BLACKLIST_LIST_TARGETS.put("GoldTicketTaskList", new String[]{"AntMember", "黄金票任务"});
        BLACKLIST_LIST_TARGETS.put("GoldenBeansTaskList", new String[]{"goldenbeans", "金豆夺宝任务"});
        BLACKLIST_LIST_TARGETS.put("AntStallTaskList", new String[]{"AntStall", "新村任务"});
        BLACKLIST_LIST_TARGETS.put("AntSportsTaskList", new String[]{"AntSports", "运动任务"});
        BLACKLIST_LIST_TARGETS.put("AntMemberTaskList", new String[]{"AntMember", "会员任务"});
        BLACKLIST_LIST_TARGETS.put("AntMemberAdTaskList", new String[]{"AntMember", "会员广告任务"});
        BLACKLIST_LIST_TARGETS.put("MemberCreditSesameTaskList", new String[]{"AntSesameCredit", "芝麻信用任务芝麻粒"});
        BLACKLIST_LIST_TARGETS.put("MagicBoxP2eTaskList", new String[]{"MagicBox", "魔盒赚现金任务"});
        BLACKLIST_LIST_TARGETS.put("WanzhuanTaskList", new String[]{"MagicBox", "魔盒玩赚任务"});
        BLACKLIST_LIST_TARGETS.put("ChongyaTaskList", new String[]{"MagicBox", "魔盒冲鸭任务"});
    }

    /**
     * 各模块的**预置黑名单登记表**（键 {@code module|listTitle}）：这是"默认项"的**单一真相**——
     * 模块 init 不再自带一份，而是取 {@link #presetBlackList} 后交给 {@link #syncTaskBlackList}。
     * <p>为什么必须登记在这里：配置页在**独立进程**里跑，只能读到落盘/代码里的东西；
     * 预置项若留在各模块 init 的局部变量里，配置页就无法把它标成"默认"。
     */
    private static final Map<String, Set<String>> PRESET_BLACKLIST = new LinkedHashMap<>();

    static {
        PRESET_BLACKLIST.put("AntFarm|AntFarmDoFarmTaskList", setOf(
                "线上支付", "用花呗完成一笔支付"));
        PRESET_BLACKLIST.put("AntFarm|AntFarmDrawMachineTaskList", setOf(
                "伸出援手 点亮希望", "消耗饲料换机会"));
        PRESET_BLACKLIST.put("AntOrchard|AntOrchardTaskList", setOf(
                "完成1笔旧衣回收", "完成1单手机数码回收"));
        // 芝麻粒：仍预置拉黑的只剩真实交易/履约类（下单/租赁/订酒店/回收/雇佣/付钱/查车）
        PRESET_BLACKLIST.put("AntSesameCredit|MemberCreditSesameTaskList", setOf(
                "用额度免押金下单", "去租赁下单", "芝麻租赁下单得芝麻粒", "去飞猪订酒店",
                "0.1元起租会员攒粒", "9.9元抢租3天大疆", "1分起囤神券茶咖美食", "完成旧衣回收得现金",
                "去雇佣芝麻大表鸽", "送你10.6元支付红包", "一键查询爱车估值"));
        PRESET_BLACKLIST.put("goldenbeans|GoldenBeansTaskList", setOf(
                "GOLDEN_BEAN_TASK_XIANSHANGZHIFU", "GOLDEN_BEAN_TASK_YUEBAO", "TEST_PUSH_SUBSCRIBE"));
        // 跳外部 App 的"真行为"任务：模块无法完成，且提交时服务端直接回 1009 风控
        // （1009 会连累全部模块，只读查询也被拦），故直接预置拉黑
        PRESET_BLACKLIST.put("AntMember|GoldTicketTaskList", setOf(
                "为自己攒笔钱", "去体验余额宝自动攒", "设置股票快捷入口"));
    }

    private static Set<String> setOf(String... items) {
        return new LinkedHashSet<>(Arrays.asList(items));
    }

    /**
     * 取该列表的预置黑名单（**可变副本**）：模块 init 可在此基础上追加自己的项，再交给
     * {@link #syncTaskBlackList}。未登记的列表返回空集。
     */
    public static Set<String> presetBlackList(String module, String listTitle) {
        Set<String> preset = PRESET_BLACKLIST.get(module + "|" + listTitle);
        return preset == null ? new LinkedHashSet<>() : new LinkedHashSet<>(preset);
    }

    /** 该条目是否来自模块预置黑名单（配置页据此标注"默认"）。 */
    public static boolean isPresetBlackListItem(String module, String listTitle, String taskTitle) {
        Set<String> preset = PRESET_BLACKLIST.get(module + "|" + listTitle);
        return preset != null && preset.contains(taskTitle);
    }

    /**
     * 按列表字段名反查拉黑目标 {模块名, 列表中文名}；未登记的列表返回 null。
     * <p>供模块外的通用逻辑（如 {@code TaskAttemptPolicy}）在判定"该任务做不了"时按规则记账。
     */
    public static String[] autoBlackListTarget(String listField) {
        return BLACKLIST_LIST_TARGETS.get(listField);
    }

    /**
     * 各任务列表的白名单：键为 listTitle（字段名，与 {@link #BLACKLIST_LIST_TARGETS} 一致），
     * 值为不应被「自动拉黑」机制添加的任务标题集合。
     * <p>只用于拦截自动拉黑入口（{@link #MarkTaskBlackList}），<b>绝不删除用户手动加入黑名单的条目</b>。
     * 由各模块的 {@link #syncTaskBlackList} 在初始化时登记。
     */
    private static final Map<String, Set<String>> TASK_WHITE_LIST = new HashMap<>();

    /** 400000040「不支持rpc调用」；它不等于任务做不了，见另一种实现方案。 */
    public static final String CODE_UNSUPPORTED_RPC = "400000040";

    /**
     * 失败响应的错误码原文（code/errorCode/resultCode/error 依次取，取不到为 ""）。
     * 各接口字段不统一，诊断材料要带码时统一从这里取，别各处抄一份字段表。
     */
    public static String errorCode(JSONObject jo) {
        if (jo == null) {
            return "";
        }
        for (String field : new String[]{"code", "errorCode", "resultCode", "error"}) {
            String v = jo.optString(field, "").trim();
            if (!v.isEmpty()) {
                return v;
            }
        }
        return "";
    }

    /** 失败响应是否命中"接口不支持调用"（按错误码，不按文案）。 */
    public static boolean isUnsupportedRpc(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        return CODE_UNSUPPORTED_RPC.equals(jo.optString("code", "").trim())
                || CODE_UNSUPPORTED_RPC.equals(jo.optString("errorCode", "").trim());
    }

    /**
     * 延迟拉黑缓冲：非 null 时，本线程的自动拉黑先入缓冲，由调用方在**任务列表核对之后**决定落盘/丢弃
     * （列表确认已完成则不该拉黑）。供 {@link io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy} 使用。
     */
    private static final ThreadLocal<List<Runnable>> DEFER_BLACKLIST = new ThreadLocal<>();

    /** 开始捕获本线程的自动拉黑（缓冲已存在时不覆盖，避免嵌套时丢失外层）。 */
    public static void beginDeferBlackList() {
        if (DEFER_BLACKLIST.get() == null) {
            DEFER_BLACKLIST.set(new ArrayList<>());
        }
    }

    /** 结束捕获：{@code commit=true} 落盘缓冲中的拉黑，否则丢弃；无论如何都清空本线程缓冲。 */
    public static void endDeferBlackList(boolean commit) {
        List<Runnable> pending = DEFER_BLACKLIST.get();
        DEFER_BLACKLIST.remove();
        if (pending == null || !commit) {
            return;
        }
        for (Runnable action : pending) {
            try {
                action.run();
            } catch (Throwable t) {
                Log.err(TAG, "endDeferBlackList err:", t);
            }
        }
    }

    /** 处于延迟模式则把动作入缓冲并返回 true；否则返回 false（调用方应立即执行）。 */
    private static boolean deferBlackList(Runnable action) {
        List<Runnable> pending = DEFER_BLACKLIST.get();
        if (pending == null) {
            return false;
        }
        pending.add(action);
        return true;
    }

    public static void checkResultCodeAndMarkTaskBlackList(String listTitle, String taskTitle, JSONObject jo) {
        // 开启延迟拉黑时先入缓冲：只有任务列表未确认完成时才真正落盘
        if (deferBlackList(() -> doCheckResultCodeAndMarkTaskBlackList(listTitle, taskTitle, jo))) {
            return;
        }
        doCheckResultCodeAndMarkTaskBlackList(listTitle, taskTitle, jo);
    }

    private static void doCheckResultCodeAndMarkTaskBlackList(String listTitle, String taskTitle, JSONObject jo) {
        try {
            if (jo == null) {
                // 面包屑用调用方作用域，无作用域从登记信息（列表名+任务名）取
                runtimeLine(getTaskListName(listTitle),
                        "[" + taskTitle + "] 待处理：无响应，未做拉黑判定");
                return;
            }
            // 可重试错误（限流、远端异常、网络抖动）与服务端繁忙（102 / "服务器正在开小差"）一律不拉黑，
            // 对全部任务列生效。注意：isRetryable 不含 102，而 102 属临时故障（见 isServerBusy），
            // 若只判 isRetryable 会让 102 漏过守卫被误拉黑，故此处与调用方一致用 isRetryable || isServerBusy
            if (isRetryable(jo) || isServerBusy(jo)) {
                return;
            }
            // 关键字判定：desc 命中沿用原有"立即拉黑"语义；其它字段命中走"连续确认"（字段不统一，
            // 放宽判定范围必须更保守，避免一次误判就把任务停掉 3 天）
            boolean strongHit = false;
            boolean weakHit = false;
            for (String field : FAIL_TEXT_FIELDS) {
                String text = jo.optString(field, "");
                if (text.isEmpty() || !(text.contains("不支持rpc调用") || text.contains("不支持RPC调用"))) {
                    continue;
                }
                if ("desc".equals(field)) {
                    strongHit = true;
                } else {
                    weakHit = true;
                }
            }

            String[] target = BLACKLIST_LIST_TARGETS.get(listTitle);
            if (target == null) {
                // 未登记的列表不做拉黑（原先 switch 无匹配分支时也是什么都不做）
                runtimeLine(listTitle, "[" + taskTitle + "] 跳过：未登记拉黑目标，未拉黑");
                return;
            }

            // 判据：desc 命中"不支持rpc调用"＝立即拉黑；其它字段命中＝只作为"连续命中确认"的依据
            // （字段不统一，放宽判定范围必须更保守，避免一次误判就把任务停掉 3 天）
            // 例外：400000040（同一文案的规范化错误码）**不等于任务做不了**——另一种实现方案（doFarmTask）
            // 能做成，且响应可能撒谎（回 102 但已生效）。
            // 据它立即拉黑会把能做的任务永久拉黑 ⇒ 降级为"连续确认"，给另一种实现方案与列表核对留出机会
            boolean unsupportedRpc = isUnsupportedRpc(jo);
            boolean canAddBlackList = strongHit && !unsupportedRpc;
            boolean needConfirm = (weakHit && !strongHit) || unsupportedRpc;
            // 少数列表有自己的额外判据（服务端错误码、特有文案），其余列表走上面的默认判据
            switch (listTitle) {
                // 运动任务：错误码/文案指明任务 id 非法时可直接拉黑
                case "AntSportsTaskList":
                    if (jo.has("errorCode") && jo.optString("errorCode").contains("TASK_ID_INVALID")) {
                        // {"ariverRpcTraceId":"...","errorCode":"TASK_ID_INVALID","errorMsg":"海豚任务id非法","retryable":false,"success":false}
                        canAddBlackList = true;
                    }
                    if (jo.has("errorMsg") && jo.optString("errorMsg").contains("海豚活动触发不可重试错误")) {
                        canAddBlackList = true;
                    }
                    needConfirm = weakHit;
                    break;

                // 农场肥料任务：文案模糊（可能只是活动当天未配置）也算待确认
                case "AntOrchardTaskList":
                    needConfirm = weakHit || anyFieldContains(jo, "任务全局配置不存在");
                    break;

                // 会员芝麻信用任务：另有三种模糊文案同样走连续确认
                case "MemberCreditSesameTaskList":
                    needConfirm = weakHit
                            || anyFieldContains(jo, "不是有效的入参")
                            || anyFieldContains(jo, "存在进行中的生活记录")
                            || anyFieldContains(jo, "生活记录模板不存在");
                    break;

                // 会员广告任务：失败响应无统一文案，也无另一种实现方案可重放，一律按连续确认记账
                case "AntMemberAdTaskList":
                    needConfirm = true;
                    break;

                // 福利金任务：事件规则任务被 10000005「不允许完成事件规则任务」拒绝，文案里没有
                // 「不支持rpc调用」关键字，须按错误码单独接入连续确认，不能靠 strongHit
                case "WelfareFundTaskList":
                    needConfirm = weakHit
                            || "10000005".equals(jo.optString("errorCode", "").trim())
                            || anyFieldContains(jo, "不允许完成事件规则任务");
                    break;

                // 金豆夺宝任务：错误码/文案（code 或 resultCode 或 errorCode + desc/resultDesc/memo）
                // 明确不可恢复时可直接拉黑（可重试错误已在入口统一拦截）
                case "GoldenBeansTaskList": {
                    String code = jo.optString("code", "").trim();
                    if (code.isEmpty()) {
                        code = jo.optString("resultCode", "").trim();
                    }
                    if (code.isEmpty()) {
                        code = jo.optString("errorCode", "").trim();
                    }
                    String message = jo.optString("desc", "");
                    if (message.isEmpty()) {
                        message = jo.optString("resultDesc", "");
                    }
                    if (message.isEmpty()) {
                        message = jo.optString("memo", "");
                    }
                    // 任务Id非法、入参非法等不可恢复错误码可直接拉黑；400000040「不支持rpc调用」不在此列
                    // （金豆已有另一种实现方案 doFarmTask + 列表核对，见 GoldenBeansTasks），降级为连续确认
                    boolean invalid = code.contains("20020012")
                            || code.contains("TASK_ID_INVALID")
                            || code.contains("ILLEGAL_ARGUMENT");
                    if (invalid) {
                        canAddBlackList = true;
                    }
                    needConfirm = needConfirm || message.contains("任务全局配置不存在");
                    break;
                }

                default:
                    // 其余列表（森林活力值/抽抽乐、庄园饲料/装扮抽抽乐、物种、海洋普通/摸鱼、新村、会员）
                    // 都只用默认判据，无需分支
                    break;
            }

            if (canAddBlackList) {
                MarkTaskBlackList(target[0], listTitle, target[1], taskTitle);
            } else if (needConfirm) {
                MarkTaskBlackListConfirm(target[0], listTitle, target[1], taskTitle);
            }
        } catch (Throwable t) {
            Log.err(TAG, "拉黑判定异常 checkResultCodeAndMarkTaskBlackList err:", t);
        }
    }

    public static void MarkTaskBlackList(String ModelFieldsType, String listTitle, String TaskListName, String taskTitle) {
        MarkTaskBlackList(ModelFieldsType, listTitle, TaskListName, taskTitle, null, null);
    }

    /** 0.1888：带 taskId/groupId 的重载，dump 日志里能核对来源与条数。 */
    public static void MarkTaskBlackList(String ModelFieldsType, String listTitle, String TaskListName,
                                         String taskTitle, String taskId, String groupId) {
        // 延迟拉黑：处于捕获模式时先入缓冲，由调用方在列表核对后决定落盘/丢弃
        if (deferBlackList(() -> doMarkTaskBlackList(ModelFieldsType, listTitle, TaskListName, taskTitle, false, taskId, groupId))) {
            return;
        }
        doMarkTaskBlackList(ModelFieldsType, listTitle, TaskListName, taskTitle, false, taskId, groupId);
    }

    /**
     * 【底线】交易/支付类任务：**立即永久拉黑、永不自动解禁**。
     *
     * <p>这类任务只能靠真实交易完成，伪申报会被服务端判风险操作（1009 风控），必须一次拦死：
     * 不能写 {@code blackDay=今天}——那会进入"满 {@link #BLACKLIST_RETRY_DAYS} 天自动解禁重试"的
     * 生命周期（要循环 {@link #BLACKLIST_MAX_RETRY} 次、约 9 天才变永久），期间任务会反复回到待办；
     * 这里直接写 {@link #AutoBlackRecord#PERMANENT}，{@link #sweepExpiredBlackList} 永不解禁。
     *
     * <p>**不走延迟拉黑缓冲**：缓冲的用途是"等任务列表核对后再决定是否拉黑"，
     * 而交易/支付类没有可核对的成功路径（绝不允许被伪申报做成）。
     */
    public static void MarkTaskBlackListPermanent(String ModelFieldsType, String listTitle, String TaskListName,
                                                  String taskTitle) {
        doMarkTaskBlackList(ModelFieldsType, listTitle, TaskListName, taskTitle, true, null, null);
    }

    /** 0.1888：带 taskId/groupId 的重载，dump 日志里能核对来源与条数。 */
    public static void MarkTaskBlackListPermanent(String ModelFieldsType, String listTitle, String TaskListName,
                                                  String taskTitle, String taskId, String groupId) {
        doMarkTaskBlackList(ModelFieldsType, listTitle, TaskListName, taskTitle, true, taskId, groupId);
    }

    private static void doMarkTaskBlackList(String ModelFieldsType, String listTitle, String TaskListName,
                                            String taskTitle, boolean permanent, String taskId, String groupId) {
        ConfigV2 config = ConfigV2.INSTANCE;
        ModelFields TaskModelFields = config.getModelFieldsMap().get(ModelFieldsType);
        if (TaskModelFields == null) {
            // BLACKLIST_LIST_TARGETS 的第一项必须是模型类名，写错时这里要能看到原因而不是 NPE
            recordLine("添加" + TaskListName + "黑名单失败：" + taskTitle + "#未找到模块[" + ModelFieldsType + "]");
            return;
        }
        SelectModelField TaskSelectModelField = (SelectModelField) TaskModelFields.get(listTitle);
        if (TaskSelectModelField == null) {
            recordLine("添加" + TaskListName + "黑名单失败：" + taskTitle);
            return;
        }
        // 白名单拦截：白名单任务只由"用户手动"决定是否拉黑，自动拉黑机制不插手
        Set<String> white = TASK_WHITE_LIST.get(listTitle);
        if (white != null && white.contains(taskTitle)) {
            recordLine("[" + TaskListName + "]任务[" + taskTitle + "]在白名单中，跳过自动拉黑");
            return;
        }
        // 0.1945：只有确实新加了一项才发配置变更通知；已在名单里的重复拉黑不发，避免 UI 空刷新
        boolean added = false;
        if (!TaskSelectModelField.contains(taskTitle)) {
            TaskSelectModelField.add(taskTitle, 0); // 数组类型忽略count，传0
            added = true;
        }
        // 0.1945：uid 只取一次复用——UserIdMap.getCurrentUid() 是 Lombok 生成方法，
        // 本地 stub 编译（-proc:none）下不可见，每多调一次多一个假错；本处复用不新增调用点。
        String currentUid = UserIdMap.getCurrentUid();
        if (ConfigV2.save(currentUid, false)) {
            // 0.1888：dump 行带 taskId/groupId——手动清黑名单前先核对来源与条数
            //（21:11 52 条 dump 与 21:16 17 条文件对不上，就是缺了这俩标识）。
            String idTag = (taskId != null && !taskId.isEmpty() ? "#taskId=" + taskId : "")
                    + (groupId != null && !groupId.isEmpty() ? "#groupId=" + groupId : "");
            recordLine((permanent ? "自动拉黑🔒永久" : "自动拉黑🏴") + "在[" + TaskListName + "]中添加[" + taskTitle
                    + "]黑名单:" + TaskSelectModelField.getValue() + idTag
                    + (permanent ? "#交易/支付类，永不自动解禁" : ""));
            // 记录拉黑日期，供"超期自动解禁重试"使用（只记自动项，用户手动加的不会被解禁）
            if (permanent) {
                // 交易/支付类：一次即永久，绝不进入"解禁重试"生命周期
                recordAutoBlackPermanent(ModelFieldsType, listTitle, taskTitle);
            } else {
                recordAutoBlack(ModelFieldsType, listTitle, taskTitle);
            }
            // 0.1945：落盘成功且确实新加了一项，通知 UI 实时刷新（2 秒防抖合并，见 ApplicationHook）
            if (added) {
                ApplicationHook.notifyConfigChanged(currentUid, listTitle, true, taskTitle);
            }
        } else {
            recordLine("添加" + TaskListName + "黑名单失败：" + taskTitle);
        }
    }

    /**
     * 自动拉黑（需连续命中确认）：用于错误文案模糊、可能只是临时状态的任务。
     * <p>连续命中 {@link #BLACKLIST_CONFIRM_HITS} 次才真正拉黑；未达标时只记录命中并打日志，
     * 避免一次性的临时故障（活动当天未配置等）被永久跳过。
     */
    public static void MarkTaskBlackListConfirm(String ModelFieldsType, String listTitle, String TaskListName, String taskTitle) {
        try {
            String key = autoBlackKey(ModelFieldsType, listTitle, taskTitle);
            // 必须先确保已从磁盘载入：AutoBlackListMap 是懒加载的，新进程里不调 ensureLoaded
            // 会读不到历史记录，命中次数永远从 0 起算（表现为始终"第1/3次命中"，永远拉不上）
            AutoBlackListMap.ensureLoaded();
            AutoBlackRecord record = AutoBlackRecord.parse(AutoBlackListMap.get(key));
            long today = todayIndex();
            if (record == null || today - record.lastDay > BLACKLIST_CONFIRM_WINDOW_DAYS) {
                record = new AutoBlackRecord();
            }
            if (record.hits + 1 < BLACKLIST_CONFIRM_HITS) {
                record.hits = record.hits + 1;
                record.lastDay = today;
                record.blackDay = 0L;
                // 0.1945：put+save 包进同一个临界区，防 sweep 的 load() 在两者之间插进来清空刚记的命中
                synchronized (AutoBlackListMap.class) {
                    AutoBlackListMap.put(key, record.format());
                    AutoBlackListMap.save();
                }
                recordLine("自动拉黑🕵️[" + TaskListName + "][" + taskTitle + "]可疑错误第"
                        + record.hits + "/" + BLACKLIST_CONFIRM_HITS + "次命中，暂不拉黑");
                return;
            }
            MarkTaskBlackList(ModelFieldsType, listTitle, TaskListName, taskTitle);
        } catch (Throwable t) {
            Log.err(TAG, "MarkTaskBlackListConfirm err:", t);
        }
    }

    /**
     * 解禁超期的"自动拉黑"任务：自动拉黑满 {@link #BLACKLIST_RETRY_DAYS} 天后移出黑名单、重新尝试一次；
     * 若再次失败会重新拉黑并重新计时。
     * <p>只处理模块自动加入的项，用户手动加入的黑名单不受影响。
     */
    public static void sweepExpiredBlackList() {
        try {
            boolean changed = false;
            // 解禁移出的条目：临界区外再发通知（广播发送不占 map 锁）
            List<String[]> unblacklisted = new ArrayList<>();
            // 0.1945：load+改+save 包进同一个临界区。之前 load() 先 clear() 再整份读入，
            // 若恰好在某 put 之后、save 之前插进来，那条 put 会丢（窗口在两次 synchronized 调用之间）。
            synchronized (AutoBlackListMap.class) {
                AutoBlackListMap.load();
                if (AutoBlackListMap.getMap().isEmpty()) {
                    return;
                }
                long today = todayIndex();
                for (String key : new ArrayList<>(AutoBlackListMap.keys())) {
                    AutoBlackRecord record = AutoBlackRecord.parse(AutoBlackListMap.get(key));
                    if (record == null) {
                        AutoBlackListMap.remove(key);
                        changed = true;
                        continue;
                    }
                    if (record.blackDay == AutoBlackRecord.PERMANENT) {
                        // 已永久拉黑（解禁重试次数用尽），不再自动解禁
                        continue;
                    }
                    if (record.blackDay == 0L) {
                        // 未拉黑：仅"观察期"记录会在窗口过期后丢弃（解禁后的记录保留重试次数）
                        if (record.retry == 0 && today - record.lastDay > BLACKLIST_CONFIRM_WINDOW_DAYS) {
                            AutoBlackListMap.remove(key);
                            changed = true;
                        }
                        continue;
                    }
                    if (today - record.blackDay < BLACKLIST_RETRY_DAYS) {
                        continue;
                    }
                    String[] parts = key.split("\\|", 3);
                    if (parts.length < 3) {
                        AutoBlackListMap.remove(key);
                        changed = true;
                        continue;
                    }
                    String taskTitle = parts[2];
                    SelectModelField field = findTaskListField(parts[0], parts[1]);
                    if (field != null) {
                        field.remove(taskTitle);
                        unblacklisted.add(new String[]{parts[1], taskTitle});
                        record.hits = 0;
                        record.lastDay = today;
                        record.blackDay = 0L;
                        record.retry = record.retry + 1;
                        // 保留重试次数，供"再失败满 BLACKLIST_MAX_RETRY 次则永久拉黑"判断
                        AutoBlackListMap.put(key, record.format());
                        Log.record("自动解禁🕊️[" + taskTitle + "]自动拉黑已满" + BLACKLIST_RETRY_DAYS + "天，移出黑名单重试(第"
                                + record.retry + "/" + BLACKLIST_MAX_RETRY + "次)");
                    } else {
                        AutoBlackListMap.remove(key);
                    }
                    changed = true;
                }
                AutoBlackListMap.save();
            }
            if (changed) {
                // 0.1945：uid 只取一次复用（Lombok 生成方法，stub 编译下不可见，不新增调用点）
                String currentUid = UserIdMap.getCurrentUid();
                ConfigV2.save(currentUid, false);
                // 0.1945：解禁移出也要通知 UI（2 秒防抖合并）
                for (String[] item : unblacklisted) {
                    ApplicationHook.notifyConfigChanged(currentUid, item[0], false, item[1]);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "sweepExpiredBlackList err:", t);
        }
    }

    /**
     * 原先被"预置拉黑"的技术性不可自动化项：不再由各模块每日 init 预置，
     * 改由自动拉黑机制自行判定（首跑尝试 → 失败即拉黑 → 满 N 天解禁复核 → 重试满 N 次永久拉黑）。
     * <p>键为 {@code module|listTitle}，值为需要释放的条目（与写入黑名单时的键一致）。
     * <p>注意：这些条目同时必须从各模块 init 的默认黑名单里删除，否则会被每日补回。
     */
    private static final Map<String, String[]> RELEASED_DEFAULTS = new LinkedHashMap<>();

    static {
        RELEASED_DEFAULTS.put("AntOcean|AntOceanAntiepTaskList", new String[]{
                "随机任务：玩一玩得拼图"});
        RELEASED_DEFAULTS.put("AntOcean|AntOceanFishBlackList", new String[]{
                "玩一玩向僵尸开炮"});
        RELEASED_DEFAULTS.put("AntForestV2|AntForestVitalityTaskList", new String[]{
                "三国大冒险过1关征战", "到店支付得50g能量"});
        RELEASED_DEFAULTS.put("AntForestV2|AntForestHuntTaskList", new String[]{
                "【限时】玩游戏得2次机会", "去乐园开宝箱得机会"});
        RELEASED_DEFAULTS.put("AntFarm|AntFarmDrawMachineTaskList", new String[]{
                "【限时】玩游戏得新机会", "【限时】玩游戏得3次机会", "限时玩游戏得新机会",
                "【限时】开宝箱得2次机会", "【限时】开宝箱得3次机会"});
        RELEASED_DEFAULTS.put("AntOrchard|AntOrchardTaskList", new String[]{
                "逛助农好货得肥料", "钓鱼1次", "逛一逛闪购外卖", "逛好物最高得1500肥料"});
        // 芝麻粒游戏/浏览/签到类（D-1：taskFeedback 已删，芝麻组走 join→push）：
        // 这类任务 join 后直接 push 即可完成，不再预置拉黑，交给任务循环自动完成；
        // 保留预置的只剩真实交易/履约类（下单/租赁/订酒店/回收/雇佣/付钱/查车）
        RELEASED_DEFAULTS.put("AntSesameCredit|MemberCreditSesameTaskList", new String[]{
                "去玩小游戏", "去玩这城有良田", "去玩三国冰河时代", "去玩青云诀之伏魔", "去玩龙迹之城",
                "去玩智商乐消消", "去玩挪了个箭", "去玩斗破苍穹", "去玩灵画师", "去玩浪漫餐厅",
                "去玩烈焰觉醒", "去玩时光杂货店", "玩小游戏30秒", "玩任意游戏30秒", "玩30秒三国冰河时代",
                "玩任意1个游戏", "添加桌面小组件", "坚持签到领奖励", "坚持逛裹酱领福利", "坚持看直播领福利",
                "坚持种水果", "每日施肥领水果", "逛淘宝签到", "头条刷热点领现金", "618去淘金币赢20亿",
                "去点淘逛一逛", "去淘金币逛一逛", "逛逛淘金币", "来淘金币赢20亿", "去逛一逛消消乐"});
        RELEASED_DEFAULTS.put("AntFarm|AntFarmDoFarmTaskList", new String[]{
                "到店付款"});
        RELEASED_DEFAULTS.put("AntSports|AntSportsTaskList", new String[]{
                "下载登录AI健康管家"});
        RELEASED_DEFAULTS.put("goldenbeans|GoldenBeansTaskList", new String[]{
                "GOLDEN_BEAN_TASK_XIANXIAZHIFU"});
    }

    /**
     * 释放原先预置拉黑的技术性不可自动化项（幂等，可重复执行）。
     * <p>只移除**尚未被自动拉黑接管**的条目；一旦已被接管，就交给"解禁 / 永久拉黑"生命周期，不再干预。
     */
    public static void sweepReleasedDefaults() {
        try {
            boolean changed = false;
            // 释放的条目：循环结束后再发通知（2 秒防抖合并）
            List<String[]> released = new ArrayList<>();
            for (Map.Entry<String, String[]> entry : RELEASED_DEFAULTS.entrySet()) {
                String[] keys = entry.getKey().split("\\|", 2);
                if (keys.length < 2) {
                    continue;
                }
                SelectModelField field = findTaskListField(keys[0], keys[1]);
                if (field == null || field.getValue() == null) {
                    continue;
                }
                for (String task : entry.getValue()) {
                    if (field.getValue().contains(task) && !isAutoBlackTracked(keys[0], keys[1], task)) {
                        field.remove(task);
                        changed = true;
                        released.add(new String[]{keys[1], task});
                        Log.record("黑名单治理🧹[" + task + "]不再预置拉黑，改由自动拉黑机制判定");
                    }
                }
            }
            if (changed) {
                // 0.1945：uid 只取一次复用（Lombok 生成方法，stub 编译下不可见，不新增调用点）
                String currentUid = UserIdMap.getCurrentUid();
                ConfigV2.save(currentUid, false);
                // 0.1945：预置释放也要通知 UI
                for (String[] item : released) {
                    ApplicationHook.notifyConfigChanged(currentUid, item[0], false, item[1]);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "sweepReleasedDefaults err:", t);
        }
    }

    /**
     * 清掉一条自动拉黑记录（2026-12-22）：UI 手动解禁（取消勾选）时必须连自动记录一起清，
     * 否则记录里的 retry/blackDay 还在，下一次失败会按旧账直接永久拉黑。
     * 只清记录、不动黑名单本身（名单由 UI 保存路径改）。
     */
    public static void clearAutoBlackRecord(String module, String listTitle, String taskTitle) {
        try {
            synchronized (AutoBlackListMap.class) {
                AutoBlackListMap.load();
                if (AutoBlackListMap.get(autoBlackKey(module, listTitle, taskTitle)) != null) {
                    AutoBlackListMap.remove(autoBlackKey(module, listTitle, taskTitle));
                    AutoBlackListMap.save();
                    Log.record("自动拉黑记录已清[" + taskTitle + "]#手动解禁");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "clearAutoBlackRecord err:", t);
        }
    }

    /**
     * 2026-12-22 一次性解禁：缺参没发请求被误判永久拉黑的农场五项
     * （12-20 两项 + 12-21 三项，见 log-review-log）。按账号清：当前账号的
     * AntOrchardTaskList 里移出这五项、自动记录一并删；每个账号只清一次
     * （标记键带 uid 存 AutoBlackListMap），清过之后用户再手动拉黑同名任务不会被反复解禁。
     * 自动记录表本身不分账号，故标记必须带 uid，否则先跑的账号清掉记录后，
     * 后跑账号名单里还留着、却被当手动项永远解不掉。
     */
    private static final String[] MISBLACKLISTED_ORCHARD_TITLES = {
            "逛一逛农场限时福利活动", "奇幻果园完成4个居民订单",
            "镇邪人招募1次镇邪人", "向末日开炮涨2万历史最高战力", "向末日开炮升级建筑3次",
            "无尽火线升级建筑3次", "烈焰觉醒击败100次小怪", "去支付大促抽10亿红包"};

    /** 2026-12-30：奇幻果园材料不足误拉黑解禁（分类已修，单独标记不重跑整表）。 */
    public static void sweepQhgyMisblacklistedOnce() {
        try {
            String uid = UserIdMap.getCurrentUid();
            if (uid == null || uid.isEmpty()) {
                return;
            }
            String marker = "misblacklist-unban-qhgy-20261230|" + uid + "|done";
            synchronized (AutoBlackListMap.class) {
                AutoBlackListMap.load();
                if (AutoBlackListMap.get(marker) != null) {
                    return;
                }
                SelectModelField field = findTaskListField("AntOrchard", "AntOrchardTaskList");
                if (field == null) {
                    return;
                }
                String title = "奇幻果园完成4个居民订单";
                boolean removed = field.getValue() != null && field.getValue().contains(title);
                if (removed) {
                    field.remove(title);
                }
                AutoBlackListMap.remove(autoBlackKey("AntOrchard", "AntOrchardTaskList", title));
                AutoBlackListMap.put(marker, "0;0;" + AutoBlackRecord.PERMANENT + ";0");
                AutoBlackListMap.save();
                if (removed) {
                    ConfigV2.save(uid, false);
                    Log.record("误拉黑解禁🕊️[" + title + "]#材料不足误伤解禁，自动记录已清");
                    ApplicationHook.notifyConfigChanged(uid, "AntOrchardTaskList", false, title);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "sweepQhgyMisblacklistedOnce err:", t);
        }
    }

    public static void sweepMisblacklistedOrchardOnce() {
        try {
            String uid = UserIdMap.getCurrentUid();
            if (uid == null || uid.isEmpty()) {
                return;
            }
            String marker = "misblacklist-unban-20261223|" + uid + "|done";
            synchronized (AutoBlackListMap.class) {
                AutoBlackListMap.load();
                if (AutoBlackListMap.get(marker) != null) {
                    return;
                }
                SelectModelField field = findTaskListField("AntOrchard", "AntOrchardTaskList");
                if (field == null) {
                    return;
                }
                List<String> removed = new ArrayList<>();
                for (String title : MISBLACKLISTED_ORCHARD_TITLES) {
                    if (field.getValue() != null && field.getValue().contains(title)) {
                        field.remove(title);
                        removed.add(title);
                    }
                    AutoBlackListMap.remove(autoBlackKey("AntOrchard", "AntOrchardTaskList", title));
                }
                // 标记值写成合法的永久记录形态，否则 sweepExpiredBlackList 解析失败会把标记删掉
                AutoBlackListMap.put(marker, "0;0;" + AutoBlackRecord.PERMANENT + ";0");
                AutoBlackListMap.save();
                if (!removed.isEmpty()) {
                    ConfigV2.save(uid, false);
                    for (String title : removed) {
                        Log.record("误拉黑解禁🕊️[" + title + "]#缺参误伤一次性解禁，自动记录已清");
                        ApplicationHook.notifyConfigChanged(uid, "AntOrchardTaskList", false, title);
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "sweepMisblacklistedOrchardOnce err:", t);
        }
    }

    /**
     * 该任务是否已在自动拉黑记录中（观察期 / 已拉黑 / 已解禁待重试 / 永久拉黑）。
     * <p>供各模块把"技术性不可自动化"的默认项作为**一次性种子**写入：
     * 只在该任务从未进入过自动拉黑生命周期时写一次，之后完全交给
     * "满 N 天自动解禁 / 重试满 N 次永久拉黑" 接管，不再由每日 init 反复补回。
     */
    public static boolean isAutoBlackTracked(String module, String listTitle, String taskTitle) {
        try {
            AutoBlackListMap.ensureLoaded();
            return AutoBlackListMap.get(autoBlackKey(module, listTitle, taskTitle)) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@link #autoBlackState} 取值：未被自动拉黑追踪（用户手动加的，或当前不在黑名单里） */
    public static final int AUTO_BLACK_NONE = 0;
    /** {@link #autoBlackState} 取值：自动拉黑中（会随"满 N 天解禁重试"变化） */
    public static final int AUTO_BLACK_TRACKED = 1;
    /** {@link #autoBlackState} 取值：自动拉黑且永不自动解禁（交易/支付类） */
    public static final int AUTO_BLACK_PERMANENT = 2;

    /**
     * 黑名单条目的来源：用户手动加的返回 {@link #AUTO_BLACK_NONE}；只有自动机制登记过**且当前仍在黑名单里**
     * 才算"自动"（曾记录但已解禁待重试的不算）。
     * <p>供配置页给候选项加"（自动）"标注，让用户能分辨自己加的还是系统加的。
     */
    public static int autoBlackState(String module, String listTitle, String taskTitle) {
        try {
            AutoBlackListMap.ensureLoaded();
            AutoBlackRecord record = AutoBlackRecord.parse(
                    AutoBlackListMap.get(autoBlackKey(module, listTitle, taskTitle)));
            if (record == null) {
                return AUTO_BLACK_NONE;
            }
            if (record.blackDay == AutoBlackRecord.PERMANENT) {
                return AUTO_BLACK_PERMANENT;
            }
            // blackDay==0：观察期 / 已解禁待重试，当前并不在黑名单里，不标注
            return record.blackDay != 0L ? AUTO_BLACK_TRACKED : AUTO_BLACK_NONE;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return AUTO_BLACK_NONE;
        }
    }

    /** {@link #blackListOrigin} 取值：用户手动加的（配置页不标注） */
    public static final int ORIGIN_MANUAL = 0;
    /** {@link #blackListOrigin} 取值：模块预置（默认）项 */
    public static final int ORIGIN_PRESET = 1;
    /** {@link #blackListOrigin} 取值：自动拉黑（会随"满 N 天解禁重试"变化） */
    public static final int ORIGIN_AUTO = 2;
    /** {@link #blackListOrigin} 取值：自动拉黑且永不自动解禁（交易/支付类） */
    public static final int ORIGIN_AUTO_PERMANENT = 3;

    /**
     * 黑名单条目的来源（供配置页标注）：自动·永久 > 自动 > 预置（默认）> 用户手动。
     * <p>"默认"读的是 {@link #PRESET_BLACKLIST} 登记表，所以**配置页在独立进程里也能判**。
     */
    public static int blackListOrigin(String module, String listTitle, String taskTitle) {
        switch (autoBlackState(module, listTitle, taskTitle)) {
            case AUTO_BLACK_PERMANENT:
                return ORIGIN_AUTO_PERMANENT;
            case AUTO_BLACK_TRACKED:
                return ORIGIN_AUTO;
            default:
                return isPresetBlackListItem(module, listTitle, taskTitle) ? ORIGIN_PRESET : ORIGIN_MANUAL;
        }
    }

    private static SelectModelField findTaskListField(String module, String listTitle) {
        try {
            ModelFields modelFields = ConfigV2.INSTANCE.getModelFieldsMap().get(module);
            return modelFields == null ? null : (SelectModelField) modelFields.get(listTitle);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 各模块"黑白名单初始化"的收尾：把预置黑名单补进列表、登记预置白名单，并保存配置。
     * <p>原先 9 个模块 × 13 个任务列表块各自抄了一遍「遍历 blackList → add(已存在则跳过) ／
     * 遍历 whiteList → remove ／ ConfigV2.save ＋ 成功/失败日志」，逻辑完全相同、只有中文名不同。
     * <p>日志文案由 displayName 拼出，与原先逐字一致：成功 `黑白名单🈲<名>自动设置: <列表>`，
     * 失败 `<名>黑白名单设置失败`。
     *
     * <p><b>白名单语义变更</b>：白名单只用于「阻止自动拉黑机制去添加该任务」，
     * 不再从列表中移除任何条目——用户手动加入黑名单的任务会被保留，不会被白名单悄悄删掉。
     *
     * @param displayName 列表中文名（如 "森林活力值任务"），仅用于日志
     * @param listTitle   列表字段名（如 "AntForestHuntTaskList"），用于登记白名单、与自动拉黑入口对应
     * @param blackList   预置拉黑项（键＝任务标题）
     * @param whiteList   预置白名单项（仅阻止自动拉黑添加，不删除用户条目）
     * @param field       目标 SelectModelField（可用性由调用方先判空；为 null 时直接返回）
     */
    public static void syncTaskBlackList(String displayName, String listTitle, Set<String> blackList,
                                         Set<String> whiteList, SelectModelField field) {
        if (field == null) {
            return;
        }
        // 登记白名单：仅用于阻止自动拉黑添加，绝不删除用户手动加入黑名单的条目
        if (listTitle != null && whiteList != null && !whiteList.isEmpty()) {
            TASK_WHITE_LIST.put(listTitle, new HashSet<>(whiteList));
        }
        Set<String> currentValues = field.getValue();
        boolean added = false;
        if (currentValues != null) {
            for (String task : blackList) {
                // 白名单优先：若预置黑名单与白名单冲突，以白名单为准，不自动添加
                if (whiteList != null && whiteList.contains(task)) {
                    continue;
                }
                if (!currentValues.contains(task)) {
                    field.add(task, 0);
                    added = true;
                }
            }
            // 注意：不再遍历 whiteList 调用 remove。白名单只挡"自动拉黑去加它"，
            // 用户手动加入黑名单的条目（无论是否为白名单任务）一律保留。
        }
        if (!added) {
            // 预置项均已在列表中：不重复落盘、不重复刷日志（每轮会被多次调用）
            return;
        }
        if (ConfigV2.save(UserIdMap.getCurrentUid(), false)) {
            Log.record("黑白名单🈲" + displayName + "自动设置: " + field.getValue());
        } else {
            Log.record(displayName + "黑白名单设置失败");
        }
    }

    private static String autoBlackKey(String module, String listTitle, String taskTitle) {
        return module + "|" + listTitle + "|" + taskTitle;
    }

    /** 当前天序号，用于按天比较 */
    private static long todayIndex() {
        return System.currentTimeMillis() / 86400000L;
    }

    private static void recordAutoBlack(String module, String listTitle, String taskTitle) {
        try {
            String key = autoBlackKey(module, listTitle, taskTitle);
            // 同上：先确保载入，否则读不到旧的 retry，会把"解禁重试次数"反复重置为 0
            AutoBlackListMap.ensureLoaded();
            AutoBlackRecord old = AutoBlackRecord.parse(AutoBlackListMap.get(key));
            AutoBlackRecord record = new AutoBlackRecord();
            record.hits = 0;
            record.lastDay = todayIndex();
            record.retry = old == null ? 0 : old.retry;
            if (record.retry >= BLACKLIST_MAX_RETRY) {
                // 解禁重试满 BLACKLIST_MAX_RETRY 次仍失败：永久拉黑，不再自动解禁
                record.blackDay = AutoBlackRecord.PERMANENT;
                Log.record("自动拉黑🔒[" + taskTitle + "]解禁重试" + record.retry + "次仍失败，永久拉黑");
            } else {
                record.blackDay = todayIndex();
            }
            // 0.1945：put+save 包进同一个临界区，防 sweep 的 load() 在两者之间插进来清空刚记的记录
            synchronized (AutoBlackListMap.class) {
                AutoBlackListMap.put(key, record.format());
                AutoBlackListMap.save();
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /**
     * 交易/支付类专用：直接记 {@link AutoBlackRecord#PERMANENT}，永不自动解禁。
     * <p>{@code retry} 一并置为 {@link #BLACKLIST_MAX_RETRY}，即使日后被别的路径按常规拉黑也不会被解禁。
     */
    private static void recordAutoBlackPermanent(String module, String listTitle, String taskTitle) {
        try {
            String key = autoBlackKey(module, listTitle, taskTitle);
            AutoBlackListMap.ensureLoaded();
            AutoBlackRecord record = new AutoBlackRecord();
            record.hits = 0;
            record.lastDay = todayIndex();
            record.retry = BLACKLIST_MAX_RETRY;
            record.blackDay = AutoBlackRecord.PERMANENT;
            // 0.1945：put+save 包进同一个临界区，防 sweep 的 load() 在两者之间插进来清空刚记的记录
            synchronized (AutoBlackListMap.class) {
                AutoBlackListMap.put(key, record.format());
                AutoBlackListMap.save();
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /**
     * 自动拉黑记录：命中次数 / 最后命中天 / 拉黑天 / 解禁重试次数。
     * <p>{@code blackDay}：{@code >0} 已拉黑；{@code 0} 未拉黑（观察中或已解禁待重试）；{@link #PERMANENT} 永久拉黑。
     */
    private static final class AutoBlackRecord {
        private static final long PERMANENT = -1L;
        private int hits;
        private long lastDay;
        private long blackDay;
        private int retry;

        private static AutoBlackRecord parse(String str) {
            if (str == null || str.isEmpty()) {
                return null;
            }
            String[] parts = str.split(";");
            if (parts.length < 3) {
                return null;
            }
            try {
                AutoBlackRecord record = new AutoBlackRecord();
                record.hits = Integer.parseInt(parts[0].trim());
                record.lastDay = Long.parseLong(parts[1].trim());
                record.blackDay = Long.parseLong(parts[2].trim());
                record.retry = parts.length > 3 ? Integer.parseInt(parts[3].trim()) : 0;
                return record;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        private String format() {
            return hits + ";" + lastDay + ";" + blackDay + ";" + retry;
        }
    }

}
