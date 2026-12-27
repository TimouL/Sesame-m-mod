/*
 * 好家缴费金（原好家无忧卡）移植背景与详情（2026-12-27）
 *
 * 背景：mod 原有好家无忧卡入口 2026-12-15 随八个砍掉任务一并移除（提交 de623a1），
 * 字段码 haojiaWuyouPlay / haojiaWuyou 只剩 OriginBadge 登记，功能代码已删。
 * Lovesky v1.6.9（2026-12-26）把好家无忧卡改成新活动组件协议：生活缴费活动入口
 * 发起 imasp 组件请求（components + operationParamIdentify + source=jiaofei），
 * 签到与任务各一个组件前缀。2026-12-27 主账号实测新协议有效：签到查询回
 * CY25 好家缴费金签到模板（每月周期阶梯奖励），任务查询回 21 个任务。
 * 用户决定恢复入口并改名「好家缴费金」，跳转图标跳好家缴费金深链
 * （2026-12-27 从主支付宝当前页抓取，appId 2021001164644764，
 * chInfo=ch_haojiajiaofeijin，登记在 MiuixSettingsActivity 跳转表）。
 *
 * 移植详情：本文件照 Lovesky HaoJiaRpcCall.java 原样搬入，只改包名与
 * ApplicationHook import；组件 ID、source、请求结构一字未动。
 * 执行层 HaoJiaTask.java 照 Lovesky OtherTask 的 runHaoJiaSignIn /
 * runHaoJiaTasks 原样搬，日志文案「好家无忧卡」改「好家缴费金」，
 * 日志出口按 mod 框架（Log.entry / item 面包屑）接，判定逻辑未动。
 * 入口开关 haojiaWuyouPlay 为新增总闸，内开关 haojiaWuyou 沿用原字段码，
 * 显示名改「好家缴费金」，默认关；强制执行标 execBypass（签到/领奖类）。
 */
package io.github.aw1y2z.sesame.model.task.magicbox;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import org.json.JSONException;
import org.json.JSONObject;

public final class HaoJiaRpcCall {

    /** 好家缴费金活动页（好家无忧卡）当前使用的组件程序 ID */
    private static final String OPERATION_PARAM_ID = "independent_component_program2026062903615094";
    private static final String SIGN_COMPONENT_PREFIX = "independent_component_sign_in_03386004";
    private static final String TASK_COMPONENT_PREFIX = "independent_component_task_reward_v2_03385041";

    private HaoJiaRpcCall() {
    }

    public static String querySignIn() throws JSONException {
        return request(SIGN_COMPONENT_PREFIX + "_independent_component_sign_in_recall", null);
    }

    public static String doSignIn(String code) throws JSONException {
        JSONObject body = new JSONObject();
        body.put("code", code);
        return request(SIGN_COMPONENT_PREFIX + "_independent_component_sign_in", body);
    }

    public static String queryTaskList() throws JSONException {
        return request(TASK_COMPONENT_PREFIX + "_independent_component_task_reward_query", null);
    }

    public static String applyTask(String code) throws JSONException {
        JSONObject body = new JSONObject();
        body.put("code", code);
        return request(TASK_COMPONENT_PREFIX + "_independent_component_task_reward_apply", body);
    }

    public static String processTask(String code, String recordNo) throws JSONException {
        JSONObject body = new JSONObject();
        body.put("code", code);
        body.put("recordNo", recordNo);
        return request(TASK_COMPONENT_PREFIX + "_independent_component_task_reward_process", body);
    }

    private static String request(String component, JSONObject componentBody) throws JSONException {
        JSONObject components = new JSONObject();
        components.put(component, componentBody == null ? new JSONObject() : componentBody);
        JSONObject request = new JSONObject();
        request.put("components", components);
        request.put("operationParamIdentify", OPERATION_PARAM_ID);
        request.put("source", "jiaofei");
        return ApplicationHook.requestString("alipay.imasp.program.programInvoke", "[" + request + "]");
    }
}
