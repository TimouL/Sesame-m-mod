package io.github.aw1y2z.sesame.model.task.antMember;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 会员组日志出口（2026-12-22 日志合规，样板体育 ce14d8d / 魔盒 MagicBoxLog / 农场 OrchardLog）。
 * <p>层级：分组（会员）＞ 配置启用项 ＞ 内部任务，面包屑由框架作用域给，本类只拼结果。
 * 专项（other 文件）只留带面包屑的一行最终结果并双写运行；过程判断/重试/状态变化
 * 只进运行；会员兑换独立日志保留，结果同时进运行——兑换最终行只走 {@link #exchange}
 * 一条，不再与 taskResult/taskPending/taskSkipped 成对双记。
 * 原始返回只经长诊断进异常（框架脱敏截断），专项/运行只留人话摘要；
 * 预期业务失败（已领取/达上限/无库存/积分不足等）不进异常、不打堆栈。
 * <p>失败定论与计数同键上报，一个内部任务只算一次；循环合并计数由调用方汇总后报。
 */
public final class MemberLog {

    private MemberLog() {
    }

    /** 专项结果行（双写运行）：带完整面包屑，调用方不再手写会员前缀/状态表情。计数由调用方另报。 */
    public static void result(String text) {
        String crumb = Log.breadcrumb();
        Log.moduleSummary((crumb.isEmpty() ? "" : crumb + " › ") + clean(text));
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
        result(display + " " + word(bucket)
                + (StringUtil.isEmpty(detail) ? "" : "：" + clean(detail)));
    }

    public static void task(String key, Log.Bucket bucket, String detail) {
        task(key, key, bucket, detail);
    }

    /**
     * 会员兑换内部任务一行最终结果：计数同键上报，最终行只进会员兑换独立日志
     * （memberExchange 自带双写运行），不再另出专项行，避免双最终行。
     */
    public static void exchange(String key, String display, Log.Bucket bucket, String detail) {
        Log.reportTask(key, bucket);
        String crumb = Log.breadcrumb();
        Log.memberExchange((crumb.isEmpty() ? "" : crumb + " › ") + clean(display)
                + " " + word(bucket)
                + (StringUtil.isEmpty(detail) ? "" : "：" + clean(detail)));
    }

    /** 会员兑换池级结果通知（停池/汇总/涨价照兑等，非单个内部任务，不计数）：独立日志+运行，带面包屑。 */
    public static void exchangeNotice(String text) {
        String crumb = Log.breadcrumb();
        Log.memberExchange((crumb.isEmpty() ? "" : crumb + " › ") + clean(text));
    }

    private static String word(Log.Bucket bucket) {
        return bucket == Log.Bucket.SUCCESS ? "完成"
                : bucket == Log.Bucket.FAILED ? "失败"
                : bucket == Log.Bucket.SKIPPED ? "跳过" : bucket == Log.Bucket.PARTIAL ? "部分完成" : "待处理";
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
     * 黄金票/福利金系静默判定：success/isSuccess 为准再回退 resultCodeOk，
     * 与原 goldTicketOk/WelfareFund.ok 返回值等价（原回退 checkResultCode 只多打整包日志）。
     */
    public static boolean silentOk(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (jo.optBoolean("success") || jo.optBoolean("isSuccess")) {
            return true;
        }
        return resultCodeOk(jo);
    }

    /** 广告任务静默判定：与原 isAdTaskOk 等价（success 或 resultCode=SUCCESS），不放宽。 */
    public static boolean adOk(JSONObject jo) {
        return jo != null && (jo.optBoolean("success")
                || "SUCCESS".equals(jo.optString("resultCode")));
    }

    /**
     * 预期业务失败：服务端明确表示已领取/已签到/达上限/无库存/积分不足这类正常态，
     * 不进异常。只认已证实的文案口径（isAlreadyDone 词表 + 上限/库存/积分不足类），
     * 其余失败一律按非预期交长诊断，不拿猜的码表把真故障吞掉。
     */
    public static boolean expectedBusiness(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (MessageUtil.isAlreadyDone(jo)) {
            return true;
        }
        String reason = MessageUtil.readableReason(jo);
        return reason.contains("上限") || reason.contains("次数用完")
                || reason.contains("已完成") || reason.contains("今日已")
                || reason.contains("库存不足") || reason.contains("无库存")
                || reason.contains("售罄") || reason.contains("积分不足")
                || reason.contains("余额不足") || reason.contains("CONFIG_NOT_EXIST");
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
     * 内部任务失败定论：专项一行最终结果 + 诊断材料。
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
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯❌📊🎖️📅📋🉑📝🎫🏦]+\\s*", "");
        return t;
    }
}
