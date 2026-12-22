package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 魔盒各入口共用日志出口（2026-12-22 日志合规，样板体育乐游记 ce14d8d）。
 * <p>专项只留带面包屑的一行最终结果（双写运行）；过程判断/重试/状态变化只进运行；
 * 原始返回只经长诊断进异常（框架脱敏截断），成功样本走调试通道；
 * 失败定论与计数同键上报，一个内部任务只算一次。
 */
public final class MagicBoxLog {

    private MagicBoxLog() {
    }

    /** 专项结果行（双写运行）：带完整面包屑，调用方不再手写入口名前缀。计数由调用方另报。 */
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
     * 内部任务一行最终结果：计数键与展示名分开（键稳定、名说人话），结果词固定中文。
     * 同键后报覆盖先报，尝试后补领奖仍是一个任务。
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

    /**
     * 静默成功判定：只认 success/isSuccess，不打原始返回（旧 checkSuccess 会把整包
     * 打进异常/其他/运行）。失败时风控信号照记，原始返回由调用方交 diagnose。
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
     * 诊断统一出口（长重载）：关键参数/预期/实际不留空，原始返回只经这里进异常。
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
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯]+\\s*", "");
        return t;
    }
}
