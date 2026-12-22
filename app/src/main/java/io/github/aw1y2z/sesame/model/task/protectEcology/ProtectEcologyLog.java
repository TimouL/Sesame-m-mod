package io.github.aw1y2z.sesame.model.task.protectEcology;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 保护生态日志出口（2026-12-22 日志合规，样板海洋 OceanLog / 古树 AncientTreeLog /
 * 绿色金融 GreenFinanceLog）。
 * <p>层级：分组（保护）＞ 配置启用项（合种浇水/碳中和马拉松/古树医生/保护古树/保护保护区/
 * 保护区保底/保护动物/海滩保底/保护海滩）＞ 内部任务，面包屑由框架作用域给，本类只拼结果。
 * 专项（other 文件，保护组路由）只留带面包屑的一行最终结果并双写运行；逐合种/逐项目/
 * 逐活动/逐海滩明细与过程判断只进运行。原始返回只经长诊断进异常（框架脱敏截断），
 * 专项/运行只留人话摘要；预期业务失败（已领取类幂等应答/达上限/今日已做/能量数量不足等）
 * 不进异常、不打堆栈。
 * <p>失败定论与计数同键上报，一个配置项合并一次定论：同项目一轮多次兑换、查询/兑换/
 * 点亮等中间步都并进所属配置项，不用匿名键或逐项目键拆计数，部分完成在最终行写明细。
 * 开着的配置项没活只出一条跳过定论，不逐项目刷专项。后台刷新项目/海滩列表（initForest/
 * initOcean）不在配置项作用域内，失败只交诊断/运行过程，不造任务计数。
 */
public final class ProtectEcologyLog {

    private ProtectEcologyLog() {
    }

    /** 专项结果行（双写运行）：带完整面包屑，调用方不再手写生态保护前缀/状态表情。计数由调用方另报。 */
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
     * 完成/失败/跳过/待处理。同键后报覆盖先报，聚合定论只报一次。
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
     * 预期业务失败：服务端明确表示已做/达上限/今日已做/能量数量不足这类正常态，
     * 以及 MessageUtil 层已证实的静默口径（CONFIG_NOT_EXIST 未配置权益、102 服务端繁忙），不进异常。
     * 保护生态侧没有已证实的当日停手信号（1009 风控等），不拿别组的码表吞真故障，其余失败一律交长诊断。
     */
    public static boolean expectedBusiness(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (MessageUtil.isAlreadyDone(jo) || MessageUtil.isServerBusy(jo)) {
            return true;
        }
        if (codeOf(jo).equals("CONFIG_NOT_EXIST")) {
            return true;
        }
        String reason = MessageUtil.readableReason(jo);
        return reason.contains("系统繁忙") || reason.contains("上限") || reason.contains("次数用完")
                || reason.contains("已完成") || reason.contains("今日已")
                || reason.contains("余额不足") || reason.contains("能量不足")
                || reason.contains("数量不足") || reason.contains("库存不足")
                || reason.contains("无库存") || reason.contains("售罄")
                || reason.contains("CONFIG_NOT_EXIST");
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
     * 且不要再另打一条失败行；非预期失败由调用方聚合出最终行。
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

    /** 去掉旧手写状态表情与多余空白：面包屑和结果词由框架与 task 负责。 */
    static String clean(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯❌📊🎖️📅📋🉑📝🎫🏦⛪❤️👍💪🉐🎐🚶🏻‍♂️🏃🏻‍♂️🦕🎭🏕️🏖️🚿🌳🐾]+\\s*", "");
        return t;
    }
}
