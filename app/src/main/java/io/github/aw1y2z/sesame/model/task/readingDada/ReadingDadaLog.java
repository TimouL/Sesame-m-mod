package io.github.aw1y2z.sesame.model.task.readingDada;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 阅读答答日志出口（2026-12-22 日志合规，样板海洋 OceanLog / 绿色金融 GreenFinanceLog）。
 * <p>本模块没有自己的开关与配置项，是共用答题实现：归属由调用方作用域给
 * （现行实调只有新村「新村任务 / taskList」配置项，callapp 只是转发入口），
 * 面包屑随调用方走，关着时调用方根本不会调进来，不另记行。
 * <p>计数键固定「新村答题」，与新村调用方同键：本类按每条返回路出一条带面包屑的
 * 最终行并定论计数（返回 true 记完成、false 记失败，与调用方
 * {@code reportTask(key, answered)} 同键同桶），调用方只同键计数、不重复出最终行，
 * 领奖再按同键转移，一个任务只算一次。
 * <p>专项只留一行最终结果并双写运行；过程判断只进运行。原始返回只经长诊断进异常
 * （框架脱敏截断），专项/运行只留人话摘要；预期业务失败（已做/达上限/今日已做/
 * 服务端繁忙类）不进异常、不打堆栈。本模块不记收益，奖励由调用方领奖确认后记。
 * 成功判定仍是调用方原样的 resultCode=200，不换通用判定。
 */
public final class ReadingDadaLog {

    /** 与新村调用方对齐的计数键/展示名。 */
    public static final String KEY = "新村答题";

    private ReadingDadaLog() {
    }

    /** 专项结果行（双写运行）：带完整面包屑，调用方不再手写前缀/状态表情。计数由 task 另报。 */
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
     * 内部任务一行最终结果：结果词固定中文完成/失败/跳过/待处理。
     * 同键后报覆盖先报，调用方同键计数不双计。
     */
    public static void task(Log.Bucket bucket, String detail) {
        Log.reportTask(KEY, bucket);
        result(KEY + " " + word(bucket)
                + (StringUtil.isEmpty(detail) ? "" : "：" + clean(detail)));
    }

    private static String word(Log.Bucket bucket) {
        return bucket == Log.Bucket.SUCCESS ? "完成"
                : bucket == Log.Bucket.FAILED ? "失败"
                : bucket == Log.Bucket.SKIPPED ? "跳过" : bucket == Log.Bucket.PARTIAL ? "部分完成" : "待处理";
    }

    /**
     * 预期业务失败：服务端明确表示已做/达上限/今日已做这类正常态，
     * 以及 MessageUtil 层已证实的服务端繁忙口径，不进异常。
     * 答答侧没有已证实的专属码表，不借别组的码吞真故障，其余失败一律交长诊断。
     */
    public static boolean expectedBusiness(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (MessageUtil.isAlreadyDone(jo) || MessageUtil.isServerBusy(jo)) {
            return true;
        }
        String reason = MessageUtil.readableReason(jo);
        return reason.contains("系统繁忙") || reason.contains("上限")
                || reason.contains("次数用完") || reason.contains("已完成")
                || reason.contains("今日已");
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
     * 预期业务失败不进异常（框架只出专项失败行），调用方须已定论计数，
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
    public static void fail(String stage, String api, JSONObject jo,
                            String decision, boolean expected, String params) {
        String message = messageOf(jo);
        if (expected) {
            Log.reportTask(KEY, Log.Bucket.FAILED);
        } else {
            task(Log.Bucket.FAILED, message);
        }
        diagnose(stage, api, jo, decision, expected, params);
    }

    public static void failRaw(String stage, String api, String errorCode, String message,
                               String rawText, String decision, boolean expected,
                               String params) {
        if (expected) {
            Log.reportTask(KEY, Log.Bucket.FAILED);
        } else {
            task(Log.Bucket.FAILED, message);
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
