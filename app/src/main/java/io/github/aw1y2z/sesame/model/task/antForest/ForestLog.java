package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 森林（蚂蚁森林）日志出口（2026-12-22 日志合规，样板庄园 FarmLog / 魔盒 MagicBoxLog）。
 * <p>层级：分组（森林）＞ 配置启用项 ＞ 内部任务，面包屑由框架作用域给，本类只拼结果。
 * 专项（forest 文件）只留带面包屑的一行最终结果并双写运行；过程判断/重试/状态变化
 * 只进运行；原始返回只经长诊断进异常（框架脱敏截断），专项/运行只留人话摘要；
 * 预期业务失败（已领取/达上限/活力值不足等）不进异常、不打堆栈。
 * <p>失败定论与计数同键上报，一个内部任务只算一次；循环合并计数由调用方汇总后报。
 * <p>与 FarmLog 的一处差异：专项行显式走 {@link Log#forest} 而不走 moduleSummary 路由——
 * 森林专项文件就是 forest 一个，显式走可保证异步线程/check() 等 MODULE_TAG 未绑定的
 * 场合也不落到「其他记录」；双写运行的行为与 moduleSummary 相同（writeModuleLog）。
 */
public final class ForestLog {

    private ForestLog() {
    }

    /** 专项结果行（双写运行）：带完整面包屑，调用方不再手写森林前缀/状态表情。计数由调用方另报。 */
    public static void result(String text) {
        String crumb = Log.breadcrumb();
        Log.forest((crumb.isEmpty() ? "" : crumb + " › ") + clean(text));
    }

    /** 过程行：只进运行日志，带完整面包屑。 */
    public static void runtime(String text) {
        String crumb = Log.breadcrumb();
        Log.i((crumb.isEmpty() ? "" : crumb + " › ") + clean(text));
    }

    /**
     * 内部任务一行最终结果：计数键与展示名分开（键稳定、名说人话），结果词固定中文
     * 完成/失败/跳过/待处理。同键后报覆盖先报，尝试后补领奖仍是一个任务。
     */
    public static void task(String key, String display, Log.Bucket bucket, String detail) {
        Log.reportTask(key, bucket);
        String word = bucket == Log.Bucket.SUCCESS ? "完成"
                : bucket == Log.Bucket.FAILED ? "失败"
                : bucket == Log.Bucket.SKIPPED ? "跳过" : bucket == Log.Bucket.PARTIAL ? "部分完成" : "待处理";
        result(display + " " + word
                + (StringUtil.isEmpty(detail) ? "" : "：" + clean(detail)));
    }

    public static void task(String key, Log.Bucket bucket, String detail) {
        task(key, key, bucket, detail);
    }

    /** 内部任务完成一行（计数 SUCCESS）：detail 写服务端确认的奖励/到账量，未确认不写。 */
    public static void done(String key, String display, String detail) {
        task(key, display, Log.Bucket.SUCCESS, detail);
    }

    /** 内部任务跳过一行（计数 SKIPPED）：开着但今日已完成/条件不满足/服务端没下发时用，关着不调。 */
    public static void skip(String key, String display, String reason) {
        task(key, display, Log.Bucket.SKIPPED, reason);
    }

    public static void skip(String key, String reason) {
        skip(key, key, reason);
    }

    /** 内部任务待处理一行（计数 PENDING）：未完成/待领取/行为已发待列表确认时用。 */
    public static void pending(String key, String display, String reason) {
        task(key, display, Log.Bucket.PENDING, reason);
    }

    public static void pending(String key, String reason) {
        pending(key, key, reason);
    }

    /** 服务端确认过的收益才进这里（未确认不计），币种带单位如「能量g」「活力值」。 */
    public static void reward(String currency, long amount) {
        Log.addReward(currency, amount);
    }

    /**
     * 静默成功判定（success/isSuccess）：与 MessageUtil.checkSuccess 返回值等价，
     * 但不把整包打进运行/异常。失败时风控信号照记，原始返回由调用方交 diagnose。
     */
    public static boolean success(JSONObject jo) {
        if (jo != null && (jo.optBoolean("success") || jo.optBoolean("isSuccess"))) {
            return true;
        }
        if (jo != null) {
            MessageUtil.recordRiskSignal(jo);
        }
        return false;
    }

    /**
     * 静默结果码判定：与 MessageUtil.checkResultCode 返回值逐分支等价
     * （success+处理成功 / resultCode=SUCCESS|100|200），不打整包。
     * 原 checkResultCode 不记风控信号，这里也不加，避免改变既有记录行为。
     */
    public static boolean resultCodeOk(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (jo.optBoolean("success") && "处理成功".equals(jo.optString("desc"))) {
            return true;
        }
        Object resultCode = jo.opt("resultCode");
        if (resultCode instanceof Integer) {
            return ((Integer) resultCode) == 200;
        }
        if (resultCode instanceof String) {
            String code = (String) resultCode;
            return code.equalsIgnoreCase("SUCCESS") || code.equals("100");
        }
        return false;
    }

    /**
     * 静默字符串结果码判定：与 MessageUtil.checkResultCodeString 返回值等价
     * （只认 resultCode=SUCCESS|100，不认 success+处理成功那一支），不打整包。
     * 原调用点用的是 String 版就必须用这个，换 resultCodeOk 会把判定放宽。
     */
    public static boolean resultCodeStringOk(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        String resultCode = jo.optString("resultCode");
        return resultCode.equalsIgnoreCase("SUCCESS") || resultCode.equals("100");
    }

    /**
     * 静默整数结果码判定：与 MessageUtil.checkResultCodeInteger 返回值等价
     * （只认 resultCode=200），不打整包。
     */
    public static boolean resultCodeIntegerOk(JSONObject jo) {
        return jo != null && jo.optInt("resultCode") == 200;
    }

    /**
     * 静默 memo 判定：与 MessageUtil.checkMemo 返回值等价（memo=SUCCESS），
     * 不把整包打进运行/异常。失败原始返回由调用方交 diagnose。
     */
    public static boolean memoOk(JSONObject jo) {
        return jo != null && "SUCCESS".equals(jo.optString("memo"));
    }

    /**
     * 预期业务失败：已领取/达上限/活力值不足这类正常态，不进异常。
     * 只认已证实文案口径，其余按非预期交长诊断，不吞真故障。
     */
    public static boolean expectedBusiness(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (MessageUtil.isAlreadyDone(jo) || MessageUtil.isServerBusy(jo)) {
            return true;
        }
        String reason = MessageUtil.readableReason(jo);
        return reason.contains("上限") || reason.contains("次数用完")
                || reason.contains("已完成") || reason.contains("今日已")
                || reason.contains("活力值不足") || reason.contains("能量不足")
                || reason.contains("库存不足") || reason.contains("余额不足")
                || reason.contains("CONFIG_NOT_EXIST");
    }

    /** 成功样本/待复核原始回包走调试通道留档：不进异常、不标错误、不降级结果词。 */
    public static void sample(String what, String rawText) {
        Log.debug(what + " 原始返回（样本留档）："
                + Log.truncateRaw(rawText == null ? "" : rawText));
    }

    public static String codeOf(JSONObject jo) {
        if (jo == null) {
            return "EMPTY_RESPONSE";
        }
        for (String f : new String[]{"resultCode", "errorCode", "code", "sub_code",
                "error", "errorTip", "retCode"}) {
            String v = jo.optString(f, "").trim();
            if (!v.isEmpty()) {
                return v;
            }
        }
        return "SUCCESS_FALSE";
    }

    public static String messageOf(JSONObject jo) {
        return MessageUtil.readableReason(jo);
    }

    /**
     * 诊断统一出口（长重载）：谁/哪步在面包屑+stage，接口/错误码/服务端文案/
     * 脱敏参数/脱敏截断原始返回/预期实际/处理决定齐全，原始返回只经这里进异常。
     * 预期业务失败不进异常（框架只出专项失败行），调用方须已用 reportTask 定论计数，
     * 且不要再另打一条失败行；非预期失败由调用方先打 task 失败行再调这里。
     */
    public static void diagnose(String stage, String api, String errorCode, String message,
                                String rawText, String decision, boolean expected,
                                String params, String expectedText, String actualText) {
        Log.diagnosis(stage, api, StringUtil.isEmpty(errorCode) ? "UNKNOWN" : errorCode,
                StringUtil.isEmpty(message) ? "服务端未确认成功" : message,
                rawText == null ? "" : rawText, decision, expected,
                1, -1L,
                StringUtil.isEmpty(params) ? "阶段=" + stage + "；接口=" + api : params,
                StringUtil.isEmpty(expectedText) ? "接口成功并确认结果" : expectedText,
                StringUtil.isEmpty(actualText) ? message : actualText);
    }

    public static void diagnose(String stage, String api, JSONObject jo, String decision,
                                boolean expected, String params) {
        diagnose(stage, api, codeOf(jo), messageOf(jo),
                jo == null ? "" : jo.toString(), decision, expected, params, "", "");
    }

    /**
     * 内部任务失败定论：专项一行最终结果 + 诊断材料，计数与最终行同键。
     * 预期失败的专项行由框架诊断出（带阶段），这里只报计数，避免双行；
     * 非预期先出 task 失败行，再交诊断进异常。
     */
    public static void fail(String key, String display, String stage, String api,
                            JSONObject jo, String decision, boolean expected, String params) {
        String message = messageOf(jo);
        if (expected) {
            Log.reportTask(key, Log.Bucket.SKIPPED);
        } else {
            task(key, display, Log.Bucket.FAILED, message);
        }
        diagnose(stage, api, jo, decision, expected, params);
    }

    public static void failRaw(String key, String display, String stage, String api,
                               String errorCode, String message, String rawText,
                               String decision, boolean expected, String params) {
        if (expected) {
            Log.reportTask(key, Log.Bucket.SKIPPED);
        } else {
            task(key, display, Log.Bucket.FAILED, message);
        }
        diagnose(stage, api, errorCode, message, rawText, decision, expected, params, "", "");
    }

    /** 去掉旧手写状态表情与多余空白：面包屑和结果词由框架与 task 负责。 */
    static String clean(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯❌📊🌳🎖️🎲🎰️📅✨💩🌱🎈🔗🉑💰🪂🍯🎭🦩💊🧭⚡️]+\\s*", "");
        return t;
    }
}
