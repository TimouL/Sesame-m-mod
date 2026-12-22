package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 游戏上报共享层日志出口（2026-12-22 日志合规，样板魔盒 MagicBoxLog /
 * 庄园 OrchardLog / 会员 MemberLog / 金豆 GoldenBeansLog）。
 * <p>antGame 不是独立分组，是被农场/庄园/魔盒/芝麻信用/金豆/会员共用的上报层：
 * 计数与内部任务一行最终结果归调用方（调用方按自己的配置项定论），本层不
 * reportTask、不出最终行，避免与调用方双记双计。面包屑优先用调用方作用域
 * （分组＞入口＞配置项），无作用域（测试按钮/轮外线程）回落「游戏上报」。
 * <p>过程判断/重试/状态变化/逐次上报成功只进运行；按任务列表路由的专项行
 * （logByTaskList 旧口径）双写运行；原始返回只经长诊断进异常（框架脱敏截断），
 * 运行/专项只留人话摘要；预期业务失败（已领取/已签到/达上限/今日已完成/
 * 库存或余额不足等）不进异常、不打堆栈，只在运行留一行并明说交调用方定论，
 * 不走框架 diagnosis 的预期分支（那会再出一条专项失败行，与调用方最终行双记）。
 * 收益只认服务端确认：本层只报上报成败与已发起次数，不记收益数。
 */
public final class AntGameLog {

    private AntGameLog() {
    }

    /** 调用方面包屑 + 游戏上报层标识；无作用域回落模块面包屑。 */
    private static String prefix() {
        String crumb = Log.breadcrumb();
        return crumb.isEmpty() ? "游戏上报 › " : crumb + " › 游戏上报 › ";
    }

    /** 过程行：只进运行日志，带调用方面包屑。 */
    public static void runtime(String text) {
        Log.i(prefix() + clean(text));
    }

    /**
     * 按任务列表来源的专项行（森林/庄园/其他文件）：带面包屑并双写运行。
     * 这是共享层唯一进专项的行，仍不计数、不冒充调用方最终行。
     */
    public static void resultByTaskList(String listTitle, String text) {
        String line = prefix() + clean(text);
        MessageUtil.logByTaskList(listTitle, line);
        Log.i(line);
    }

    /**
     * 预期业务失败判定：只认已证实的文案口径（已领取/已签到类与上限/库存/不足类），
     * 其余一律按非预期交长诊断，不拿猜的码表把真故障吞掉。
     */
    public static boolean expected(String text) {
        if (StringUtil.isEmpty(text)) {
            return false;
        }
        return text.contains("已领取") || text.contains("已经领取")
                || text.contains("无法重复领取") || text.contains("重复领取")
                || text.contains("已领完") || text.contains("已完结")
                || text.contains("重复签到") || text.contains("已签到")
                || text.contains("上限") || text.contains("次数用完")
                || text.contains("已完成") || text.contains("今日已")
                || text.contains("库存不足") || text.contains("无库存")
                || text.contains("暂无库存") || text.contains("售罄")
                || text.contains("余额不足") || text.contains("额度不足")
                || text.contains("金豆不足") || text.contains("肥料不足")
                || text.contains("芝麻粒不足");
    }

    /**
     * 诊断统一出口（长重载）：谁/哪步在面包屑+stage，接口/错误码/服务端文案/
     * 脱敏参数/脱敏截断原始返回/预期实际/处理决定齐全，原始返回只经这里进异常。
     * 预期失败只进运行交调用方定论；非预期由框架出运行摘要+异常完整材料，
     * 框架只降级结果词不计数，任务定论仍归调用方，不双计。
     */
    public static void diagnose(String stage, String api, String errorCode, String message,
                                String rawText, String decision, boolean expected,
                                int attempt, long elapsedMs, String params,
                                String expectedText, String actualText) {
        String msg = StringUtil.isEmpty(message) ? "服务端未确认成功" : clean(message);
        if (expected) {
            runtime(stage + " 失败（预期业务，交调用方定论）：" + msg);
            return;
        }
        Log.diagnosis("游戏上报 · " + stage, api,
                StringUtil.isEmpty(errorCode) ? "UNKNOWN" : errorCode, msg,
                rawText == null ? "" : rawText, decision, false,
                attempt, elapsedMs,
                StringUtil.isEmpty(params) ? "阶段=" + stage + "；接口=" + api : params,
                StringUtil.isEmpty(expectedText) ? "接口成功并确认结果" : expectedText,
                StringUtil.isEmpty(actualText) ? msg : actualText);
    }

    public static void diagnose(String stage, String api, String errorCode, String message,
                                String rawText, String decision, boolean expected,
                                String params) {
        diagnose(stage, api, errorCode, message, rawText, decision, expected,
                1, -1L, params, "", "");
    }

    /**
     * 共享层失败统一出口：预期业务失败只进运行交调用方，非预期交长诊断。
     * message 说人话（谁+哪步+结果），rawText 整包只进异常。
     */
    public static void failure(String stage, String api, String errorCode, String message,
                               String rawText, String decision, String params) {
        diagnose(stage, api, errorCode, message, rawText, decision,
                expected(message) || expected(rawText), params);
    }

    /**
     * 非预期异常：运行一行人话摘要，完整堆栈带来源进异常，定论交调用方。
     * 已被兜底不阻断的异常（会话建立失败不阻断上报等）不走这里，只 runtime。
     */
    public static void exception(String stage, String api, Throwable t, String decision) {
        String name = t == null ? "未知异常" : t.getClass().getSimpleName();
        String detail = t == null || StringUtil.isEmpty(t.getMessage())
                ? "" : "：" + t.getMessage();
        runtime(stage + " 异常（" + name + detail + "），" + decision
                + "；详情见异常日志，定论交调用方");
        Log.err(prefix() + stage + "（接口=" + api + "）", stage + " err:", t);
    }

    /** URL 去查询串（授权码/token 常拼在查询里）：路径原样，查询只留键名。 */
    public static String urlLabel(String url) {
        if (url == null) {
            return "";
        }
        int q = url.indexOf('?');
        if (q < 0) {
            return url;
        }
        StringBuilder keys = new StringBuilder();
        for (String pair : url.substring(q + 1).split("&")) {
            String key = pair.split("=", 2)[0];
            if (!key.isEmpty()) {
                keys.append(keys.length() == 0 ? "" : ",").append(key);
            }
        }
        return url.substring(0, q) + (keys.length() == 0 ? "" : "?[" + keys + "]");
    }

    /** 去掉旧手写状态表情与多余空白：面包屑由框架作用域负责。 */
    static String clean(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯❌📊🎖️📅📋🉑📝🎫🏦🌳💳💌⏰⚗️🧪🏆🔄🐶🎰⛏️🛒🌱🌾🖱️🗂️🕓🚀🏁📈🔗🔍🔎↗️▶️🚨]+\\s*", "");
        return t;
    }
}
