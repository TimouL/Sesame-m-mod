package io.github.aw1y2z.sesame.model.task.callapp;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * callapp 共享桥日志出口（2026-12-22 日志合规，样板 AntGameLog）。
 * <p>callapp 不是独立分组，是被农场/庄园/芝麻信用与分组跳转、功能调试共用的
 * 跨应用跳转/完成回告层：计数与内部任务一行最终结果归调用方（调用方按自己的
 * 配置项与任务列表回读定论），本层不 reportTask、不出最终行，避免与调用方
 * 双记双计。面包屑优先用调用方作用域（分组＞入口＞配置项），无作用域
 * （分组跳转/功能调试等轮外线程）回落「callapp共享桥」。
 * <p>过程判断/跳过/调试过程只进运行；原始返回不进运行/专项——正常任务路
 * 的失败回包经中间腿长诊断进异常（框架脱敏截断，2026-12-22 起不再只进
 * 调试样本）：调用方还有回落腿/列表核对定论，故走
 * {@link Log#diagnosisDeferred} 只补诊断材料、不记 scope error、不计数，
 * 回落成功的结果词与计数不被中间腿降级；手动调试/跳转路无调用方定论，
 * 失败原始返回经长诊断进异常并降级结果词；预期业务失败（已领取/已完成/达上限/今日已做/库存或
 * 余额不足等）不进异常、不打堆栈，只在运行留一行并明说交调用方定论，
 * 不走框架 diagnosis 的预期分支（那会再出一条专项失败行，与调用方最终行双记）。
 * 永不记 token 值、完整 targetUrl、完整深链；参数只记 sceneCode 与有无。
 */
public final class CallAppLog {

    private CallAppLog() {
    }

    /** 调用方面包屑 + 共享桥标识；无作用域回落模块面包屑。 */
    private static String prefix() {
        String crumb = Log.breadcrumb();
        return crumb.isEmpty() ? "callapp共享桥 › " : crumb + " › callapp共享桥 › ";
    }

    /** 过程行：只进运行日志，带调用方面包屑。 */
    public static void runtime(String text) {
        Log.i(prefix() + clean(text));
    }

    /** 原始回包样本留档：只走调试通道（框架脱敏截断），不进运行/专项、不标错。 */
    public static void sample(String what, String rawText) {
        Log.debug(prefix() + clean(what) + " 原始返回（样本留档）："
                + Log.truncateRaw(rawText == null ? "" : rawText));
    }

    /**
     * 预期业务失败判定：只认已证实的文案口径（已领取/已完成类与上限/库存/不足类），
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
                                String params) {
        String msg = StringUtil.isEmpty(message) ? "服务端未确认成功" : clean(message);
        if (expected) {
            runtime(stage + " 失败（预期业务，交调用方定论）：" + msg);
            return;
        }
        Log.diagnosis("callapp共享桥 · " + stage, api,
                StringUtil.isEmpty(errorCode) ? "UNKNOWN" : errorCode, msg,
                rawText == null ? "" : rawText, decision, false,
                1, -1L,
                StringUtil.isEmpty(params) ? "阶段=" + stage + "；接口=" + api : params,
                "接口成功并确认结果", msg);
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
     * 正常任务路中间腿失败出口：调用方还有回落腿/列表核对定论。
     * 预期业务失败只进运行一行交调用方定论、不进异常；非预期经中间腿长诊断
     * 进异常（脱敏截断）并在运行留人话摘要，但不记 scope error、不计数——
     * 回落成功不降级结果词，回落也失败由调用方定论处如实报失败。
     */
    public static void failureDeferred(String stage, String api, String errorCode, String message,
                                       String rawText, String decision, String params) {
        String msg = StringUtil.isEmpty(message) ? "服务端未确认成功" : clean(message);
        if (expected(msg) || expected(rawText)) {
            runtime(stage + " 未确认成功（预期业务，交回落/调用方定论）：" + msg);
            return;
        }
        Log.diagnosisDeferred("callapp共享桥 · " + stage, api,
                StringUtil.isEmpty(errorCode) ? "UNKNOWN" : errorCode, msg,
                rawText == null ? "" : rawText, decision,
                1, -1L,
                StringUtil.isEmpty(params) ? "阶段=" + stage + "；接口=" + api : params,
                "接口成功并确认结果", msg);
    }

    /**
     * 非预期异常：运行一行人话摘要，完整堆栈带来源进异常，定论交调用方。
     * 代际作废（TaskCancelledException）不是故障：不记行、不打堆栈，
     * 中断定论由框架/调用方出，与 Log.err 的口径一致。
     */
    public static void exception(String stage, String api, Throwable t, String decision) {
        if (t instanceof TaskCancelledException) {
            return;
        }
        String name = t == null ? "未知异常" : t.getClass().getSimpleName();
        String detail = t == null || StringUtil.isEmpty(t.getMessage())
                ? "" : "：" + t.getMessage();
        runtime(stage + " 异常（" + name + detail + "），" + decision
                + "；详情见异常日志，定论交调用方");
        Log.err(prefix() + stage + "（接口=" + api + "）", stage + " err:", t);
    }

    /** 去掉旧手写状态表情与多余空白：面包屑由框架作用域负责。 */
    static String clean(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^[✅⚠️⏸️⏭️🎁🧾🪙🎮⏳🧊🎯❌📊🎖️📅📋🉑📝🎫🏦🌳💌⏰🔄🔍🔎↗️▶️🚨]+\\s*", "");
        return t;
    }
}
