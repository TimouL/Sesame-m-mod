package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

/**
 * 玩赚支付宝（会员新任务中心 membertangram，activityId=SIGN_TASK_CENTER）RPC 封装。
 * <p>2026-11-29 真机抓包实证：签到 doSign、签到抽卡 drawCard、任务列表 queryTaskList、
 * 浏览任务报名 taskSignUp 与完成 taskComplete（带列表里的 signature，完成即到账、无单独领取）。
 * <p>注意：页内流程里 doSign/taskSignUp 还带 antcaptcha 的 bizNo/token——那是页内 SDK 用加密
 * 载荷生成的风控令牌，模块无法伪造；这里一律空值裸调，服务端偶发要求验证时调用会被拒，
 * 由调用方按「今日跳过」处理（见 MagicBox.wanzhuanCheckAndSignIn）。
 * <p>日志（2026-12-22 合规）：本类不打专项、不打原始返回，signature/token/bizNo
 * 不进任何日志；调用异常只在运行日志记接口名与异常类型，失败定论与长诊断归调用方。
 */
public class WanZhuanRpcCall {

    private static final String ACTIVITY_ID = "SIGN_TASK_CENTER";
    private static final String SOURCE = "indexCard";

    /** 签到状态：signInfo.calendarItemList 里 signDate=今日 的 signStatus 判定今日是否已签 */
    public static String signStatusQuery() {
        try {
            JSONObject args = new JSONObject();
            args.put("activityId", ACTIVITY_ID);
            args.put("source", SOURCE);
            return ApplicationHook.requestString(
                    "alipay.membertangram.biz.rpc.newtaskcenter.signStatusQuery",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            MagicBoxLog.runtime("玩赚 RPC signStatusQuery 调用异常（"
                    + e.getClass().getSimpleName() + "），交调用方定论");
            return null;
        }
    }

    /** 签到（裸调：bizNo/token 空值；响应带 signAmount/signAmountUnit） */
    public static String doSign() {
        try {
            JSONObject args = new JSONObject();
            args.put("activityId", ACTIVITY_ID);
            args.put("bizNo", "");
            args.put("signSceneCode", "");
            args.put("source", SOURCE);
            args.put("token", "");
            return ApplicationHook.requestString(
                    "alipay.membertangram.biz.rpc.newtaskcenter.doSign",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            MagicBoxLog.runtime("玩赚 RPC doSign 调用异常（"
                    + e.getClass().getSimpleName() + "），交调用方定论");
            return null;
        }
    }

    /** 签到抽卡：响应 prizeInfo.benefitDesc 为奖品文案（如「+1元话费券」） */
    public static String drawCard() {
        try {
            JSONObject args = new JSONObject();
            args.put("activityId", ACTIVITY_ID);
            args.put("source", SOURCE);
            return ApplicationHook.requestString(
                    "alipay.membertangram.biz.rpc.newtaskcenter.drawCard",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            MagicBoxLog.runtime("玩赚 RPC drawCard 调用异常（"
                    + e.getClass().getSimpleName() + "），交调用方定论");
            return null;
        }
    }

    /** 任务列表：taskGroupList[0].taskList，每项带 taskCode/taskType/taskAction/signature/prizeAmount */
    public static String queryTaskList() {
        try {
            JSONObject args = new JSONObject();
            args.put("activityId", ACTIVITY_ID);
            args.put("source", SOURCE);
            args.put("topTaskCodeList", new JSONArray());
            args.put("xlightTaskDegrade", false);
            return ApplicationHook.requestString(
                    "alipay.membertangram.biz.rpc.newtaskcenter.queryTaskList",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            MagicBoxLog.runtime("玩赚 RPC queryTaskList 调用异常（"
                    + e.getClass().getSimpleName() + "），交调用方定论");
            return null;
        }
    }

    /** 浏览任务报名（裸调：bizNo/token 空值，抓包里页内调用带令牌，服务端偶发拦截） */
    public static String taskSignUp(JSONObject task) {
        try {
            JSONObject args = new JSONObject();
            args.put("activityId", ACTIVITY_ID);
            args.put("bizNo", "");
            args.put("prizeAmount", task.optString("prizeAmount", ""));
            args.put("signature", task.optString("signature", ""));
            args.put("source", SOURCE);
            args.put("taskCode", task.optString("taskCode", ""));
            args.put("taskType", task.optString("taskType", ""));
            args.put("token", "");
            return ApplicationHook.requestString(
                    "alipay.membertangram.biz.rpc.newtaskcenter.taskSignUp",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            MagicBoxLog.runtime("玩赚 RPC taskSignUp 调用异常（"
                    + e.getClass().getSimpleName() + "），交调用方定论");
            return null;
        }
    }

    /** 浏览任务完成回传（抓包实证不带验证码令牌；signature 取自任务列表项） */
    public static String taskComplete(JSONObject task) {
        try {
            JSONObject args = new JSONObject();
            args.put("activityId", ACTIVITY_ID);
            args.put("prizeAmount", task.optString("prizeAmount", ""));
            args.put("signature", task.optString("signature", ""));
            args.put("source", SOURCE);
            args.put("taskCode", task.optString("taskCode", ""));
            args.put("taskType", task.optString("taskType", ""));
            return ApplicationHook.requestString(
                    "alipay.membertangram.biz.rpc.newtaskcenter.taskComplete",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            MagicBoxLog.runtime("玩赚 RPC taskComplete 调用异常（"
                    + e.getClass().getSimpleName() + "），交调用方定论");
            return null;
        }
    }
}
