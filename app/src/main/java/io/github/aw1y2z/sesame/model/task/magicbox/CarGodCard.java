package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.task.ExecContext;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 车神卡（2026-12-11 原样移植自 XR CarGodCard.js，1 个函数）。
 *
 * <p>循环：benefitQuery 查可领权益（aggregationOfferInfos），为空停；
 * benefitTrigger 整包触发领取，逐条记「获得[name-memo]price+unit」，再查下一轮，
 * 直到无可领权益或触发无结果。XR 的 isRealName 门禁在 mod 里没有对应物，
 * 未实名时服务端查不到权益自然停。
 *
 * <p>适配：XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发，
 * mod 不包，这里补上。
 *
 * <p>日志合规（2026-12-22）：只有入口总开关、无内开关，调度层用同一开关码
 * carGodCardPlay 包一层配置项「领取车主权益」登记（作用域键含层级，
 * 入口层与配置项层同码不冲突；开关语义不变，关着整段不记）。
 * 专项只留带面包屑的一行最终结果（{@link MagicBoxLog}），过程只进运行，
 * 原始返回只进诊断；未准入/无可领权益是预期状态记跳过、不进异常；
 * 无回包/服务端拒绝/触发未确认记失败并交诊断。权益经触发结果确认才逐件
 * 计收益（按权益名计件，price/unit 只进结果行明细）；同名权益计数键带
 * 本轮序号防覆盖少计，序号不进日志正文。异常出专项失败最终行加 Log.err。
 */
public class CarGodCard {

    private static final String QUERY_API =
            "com.alipay.pcreditbfweb.drpc.cargodcard.v1benefitQuery";
    private static final String TRIGGER_API =
            "com.alipay.pcreditbfweb.drpc.cargodcard.v1benefitTrigger";
    private static final String QUERY_PARAMS = "productCode=CAR_MASTER_CARD";
    private static final String TRIGGER_PARAMS =
            "offerRequest=权益查询返回的整包（内容不记录）";

    /** 未准入当日标记：admit=false 一天之内不会变，查过一次今天就不再查。 */
    private static final String NOT_ADMITTED_FLAG = "carGodNotAdmitted";

    /** XR requestString 宿主把裸 JSON 片段包成 [{...}] 再发；mod 不包，这里补上。 */
    private String requestString(String api, String bodyFragment) {
        return ApplicationHook.requestString(api, "[{" + bodyFragment + "}]");
    }

    /** 异常的人话说明，直接写进失败最终行；完整堆栈照旧走 Log.err。 */
    private static String describe(Throwable t) {
        String msg = t.getMessage();
        String text = t.getClass().getSimpleName()
                + (msg == null || msg.trim().isEmpty() ? "" : "：" + msg.trim());
        return text.length() > 140 ? text.substring(0, 140) + "…" : text;
    }

    public void run() {
        // 开始/完成行由框架出（入口层 + 配置项层），模块不自己再打一份
        int claimed = 0;
        boolean noBenefit = false;
        boolean triggerUnconfirmed = false;
        // 触发回空的原始返回先留着：要等再查一轮仍无权益才定论失败，
        // 定论时原始返回只经诊断进异常，不进专项/运行正文
        String emptyTriggerResp = "";
        try {
            if (!ExecContext.isForce() && Status.hasFlagToday(NOT_ADMITTED_FLAG)) {
                MagicBoxLog.task("车主权益", Log.Bucket.SKIPPED,
                        "今天已查过：账号没被准入/没开通车神卡，今天不再查");
                return;
            }
            while (true) {
                String resp = requestString(QUERY_API,
                        "\"args\":{\"productCode\":\"CAR_MASTER_CARD\"}");
                JSONObject jo = resp == null || resp.isEmpty() ? null : new JSONObject(resp);
                JSONObject data = jo == null ? null : jo.optJSONObject("data");
                JSONObject result = data == null ? null : data.optJSONObject("result");
                JSONArray infos = result == null ? null
                        : result.optJSONArray("aggregationOfferInfos");
                if (infos == null || infos.length() == 0) {
                    if (result != null) {
                        noBenefit = claimed == 0;
                        if (claimed > 0) {
                            MagicBoxLog.runtime("已领 " + claimed
                                    + " 件权益，再查无可领权益，本轮结束");
                        }
                    } else if (claimed > 0) {
                        // 领过之后再查没 result：本轮领到的已经逐条记了，不再添一笔
                        MagicBoxLog.runtime("已领 " + claimed
                                + " 件权益，再查服务端没给权益列表，本轮结束");
                    } else if (jo == null) {
                        MagicBoxLog.failRaw("权益查询", "权益查询",
                                "领取车主权益 · 查可领权益", QUERY_API,
                                "EMPTY_RESPONSE", "权益查询无响应（网络或服务端未返回）",
                                "", "本轮停查，下轮再查", false, QUERY_PARAMS);
                    } else if (jo.optBoolean("success", false)) {
                        // 2026-12-19 分身实包：success:true，data 只有 admit/signed/frozen 等
                        // 准入字段、没有 result——账号没被准入/没开通车神卡时服务端就不给
                        // 权益列表，这是正常无权益不是拒绝（XR 20 次也没领到过）。
                        // 只打 admit/signed 两个关键字段，不打整包。
                        boolean admit = data != null && data.optBoolean("admit", false);
                        boolean signed = data != null && data.optBoolean("signed", false);
                        if (data != null && data.has("admit") && !admit) {
                            Status.flagToday(NOT_ADMITTED_FLAG);
                            MagicBoxLog.task("车主权益", Log.Bucket.SKIPPED,
                                    "账号没被准入/没开通车神卡（admit=false、signed="
                                            + signed + "），服务端没给权益列表，今天不再查");
                        } else {
                            MagicBoxLog.task("车主权益", Log.Bucket.SKIPPED,
                                    "查询成功但服务端没给权益列表（admit=" + admit
                                            + "、signed=" + signed + "），本轮无可领权益");
                        }
                    } else {
                        // 分支判定照原样只认 success 字段；success() 在这里只为
                        // 记风控信号，原始返回经 fail 的诊断进异常
                        MagicBoxLog.success(jo);
                        MagicBoxLog.fail("权益查询", "权益查询",
                                "领取车主权益 · 查可领权益", QUERY_API, jo,
                                "本轮停查，下轮再查", false, QUERY_PARAMS);
                    }
                    break;
                }
                MagicBoxLog.runtime("查到 " + infos.length() + " 项可领权益，触发领取");
                String triggerResp = requestString(TRIGGER_API,
                        "\"args\":{\"offerRequest\":" + infos + "}");
                JSONObject triggerJo = triggerResp == null || triggerResp.isEmpty()
                        ? null : new JSONObject(triggerResp);
                JSONObject triggerData = triggerJo == null ? null
                        : triggerJo.optJSONObject("data");
                JSONArray triggerResult = triggerData == null ? null
                        : triggerData.optJSONArray("result");
                if (triggerResult == null) {
                    if (triggerJo == null) {
                        MagicBoxLog.failRaw("权益领取", "权益领取",
                                "领取车主权益 · 触发领取", TRIGGER_API,
                                "EMPTY_RESPONSE", "触发领取无响应，服务端未确认",
                                "", "本轮停查，下轮再查", false,
                                TRIGGER_PARAMS + "；可领权益=" + infos.length() + "项");
                    } else {
                        MagicBoxLog.success(triggerJo);
                        MagicBoxLog.failRaw("权益领取", "权益领取",
                                "领取车主权益 · 触发领取", TRIGGER_API,
                                MagicBoxLog.codeOf(triggerJo),
                                "触发无结果，服务端未确认（"
                                        + MagicBoxLog.messageOf(triggerJo) + "）",
                                triggerResp, "本轮停查，下轮再查", false,
                                TRIGGER_PARAMS + "；可领权益=" + infos.length() + "项");
                    }
                    break;
                }
                for (int i = 0; i < triggerResult.length(); i++) {
                    JSONObject item = triggerResult.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    String name = item.optString("name", "").trim();
                    if (name.isEmpty()) {
                        name = "未命名权益";
                    }
                    String line = "获得[" + name;
                    String memo = item.optString("memo", "");
                    if (!memo.isEmpty()) {
                        line += "-" + memo;
                    }
                    line += "]" + item.optString("price", "") + item.optString("unit", "");
                    claimed++;
                    // 计数键带本轮序号：同名权益逐件计数不互相覆盖，
                    // 键只作计数、不进日志正文；触发结果确认了才计 1 件收益
                    MagicBoxLog.task("权益::" + claimed, "权益领取",
                            Log.Bucket.SUCCESS, line);
                    Log.addReward(name, 1);
                }
                if (claimed == 0) {
                    // 触发回了空结果/全是空条目：下一轮查不到权益时不能记成跳过
                    triggerUnconfirmed = true;
                    emptyTriggerResp = triggerResp;
                    MagicBoxLog.runtime("触发回空、还没确认领到，再查一轮确认");
                }
            }
        } catch (Throwable t) {
            if (!(t instanceof TaskCancelledException)) {
                MagicBoxLog.task("车主权益", Log.Bucket.FAILED,
                        "执行异常（" + describe(t) + "），本轮结果未确认");
            }
            Log.err("CarGodCard", "run err:", t);
            MagicBox.reportCatch("车主权益", t);
        }
        if (noBenefit) {
            if (triggerUnconfirmed) {
                MagicBoxLog.failRaw("车主权益", "车主权益",
                        "领取车主权益 · 触发领取", TRIGGER_API,
                        "EMPTY_TRIGGER_RESULT",
                        "触发回空、再查又无权益，服务端未确认领取",
                        emptyTriggerResp, "本轮停查，下轮再查", false, TRIGGER_PARAMS);
            } else {
                MagicBoxLog.task("车主权益", Log.Bucket.SKIPPED, "无可领权益");
            }
        }
    }
}
