package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 金豆夺宝组日志出口（2026-12-22 日志合规，样板体育 / 魔盒 MagicBoxLog /
 * 农场 OrchardLog / 会员 MemberLog / 芝麻信用 SesameCreditLog）。
 * <p>层级：分组（金豆夺宝）＞ 配置启用项 ＞ 内部任务，面包屑由框架作用域给，本类只拼结果。
 * 专项（goldenBeans 文件）只留带面包屑的一行最终结果并双写运行；过程判断/重试/状态变化
 * 只进运行；原始返回只经长诊断进异常（框架脱敏截断），专项/运行只留人话摘要；
 * 预期业务失败（已领取/已签到/达上限/无库存/金豆不足等）不进异常、不打堆栈。
 * <p>失败定论与计数同键上报，一个内部任务只算一次：主页/列表/资格查询、回查、剩余次数
 * 等辅助步骤失败归本体键（stage 写清哪一步），不另拆辅助键；循环合并计数由调用方汇总后报。
 */
public final class GoldenBeansLog {

    private GoldenBeansLog() {
    }

    /** 专项结果行（双写运行）：带完整面包屑，调用方不再手写金豆前缀/状态表情。计数由调用方另报。 */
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
     * 完成/失败/跳过/待处理。同键后报覆盖先报，查询/回查定论仍是一个任务。
     */
    public static void task(String key, String display, Log.Bucket bucket, String detail) {
        Log.reportTask(key, bucket);
        result(display + " " + word(bucket)
                + (StringUtil.isEmpty(detail) ? "" : "：" + clean(detail)));
    }

    public static void task(String key, Log.Bucket bucket, String detail) {
        task(key, key, bucket, detail);
    }

    private static String word(Log.Bucket bucket) {
        return bucket == Log.Bucket.SUCCESS ? "完成"
                : bucket == Log.Bucket.FAILED ? "失败"
                : bucket == Log.Bucket.SKIPPED ? "跳过" : bucket == Log.Bucket.PARTIAL ? "部分完成" : "待处理";
    }

    /**
     * 预期业务失败：服务端明确表示已领取/已签到/达上限/无库存/余额不足这类正常态，
     * 不进异常。只认已证实的文案口径（isAlreadyDone 词表 + 上限/库存/不足类），
     * 其余失败一律按非预期交长诊断，不拿猜的码表把真故障吞掉。
     */
    public static boolean expected(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (MessageUtil.isAlreadyDone(jo)) {
            return true;
        }
        String reason = GoldenBeansSupport.describe(jo);
        return reason.contains("上限") || reason.contains("次数用完")
                || reason.contains("已完成") || reason.contains("今日已")
                || reason.contains("库存不足") || reason.contains("无库存")
                || reason.contains("暂无库存") || reason.contains("售罄")
                || reason.contains("金豆不足") || reason.contains("肥料不足")
                || reason.contains("芝麻粒不足") || reason.contains("余额不足")
                || reason.contains("额度不足") || reason.contains("CONFIG_NOT_EXIST");
    }

    public static String codeOf(JSONObject jo) {
        if (jo == null) {
            return GoldenBeansSupport.lastParseRaw().isEmpty()
                    ? "EMPTY_RESPONSE" : "NON_JSON_RESPONSE";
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
        return GoldenBeansSupport.describe(jo);
    }

    private static String rawOf(JSONObject jo) {
        // 解析失败时 jo 为 null，原始串由 Support 暂存，整包只经这里进长诊断
        return jo == null ? GoldenBeansSupport.lastParseRaw() : jo.toString();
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
        diagnose(stage, api, codeOf(jo), messageOf(jo), rawOf(jo),
                decision, expected, params, "", "");
    }

    /**
     * 只在非预期时交诊断：定论行已由共享层（尝试策略等）出过时用，
     * 预期失败不再叠一条框架失败行，非预期才把原始返回送进异常。
     */
    public static void diagnoseIfUnexpected(String stage, String api, JSONObject jo,
                                            String decision, String params) {
        if (!expected(jo)) {
            diagnose(stage, api, jo, decision, false, params);
        }
    }

    /**
     * 内部任务失败定论：专项一行最终结果 + 诊断材料。
     * 预期失败的专项行由框架诊断出（带阶段，stage 须含展示名），这里只报计数，避免双行；
     * 非预期先出 task 失败行，再交诊断进异常。
     */
    public static void fail(String key, String display, String stage, String api,
                            JSONObject jo, String decision, String params) {
        fail(key, display, stage, api, jo, decision, expected(jo), params);
    }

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

    /** 结构异常/本地判定失败定论：message 说人话，原始返回（可为 null）只进长诊断。 */
    public static void failRaw(String key, String display, String stage, String api,
                               String errorCode, String message, JSONObject jo,
                               String decision, String params) {
        task(key, display, Log.Bucket.FAILED, message);
        diagnose(stage, api, errorCode, message, jo == null ? "" : jo.toString(),
                decision, false, params, "", "");
    }

    /** 去掉旧手写状态表情与多余空白：面包屑和结果词由框架与 task 负责。 */
    static String clean(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯❌📊🎖️📅📋🉑📝🎫🏦🌳💳💌⏰⚗️🧪🏆🔄🐶🎰⛏️🛒🌱🌾🖱️🗂️🕓]+\\s*", "");
        return t;
    }
}
