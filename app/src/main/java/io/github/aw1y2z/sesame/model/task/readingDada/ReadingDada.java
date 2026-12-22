package io.github.aw1y2z.sesame.model.task.readingDada;

import org.json.JSONArray;
import org.json.JSONObject;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * @author Constanline
 * @since 2023/08/22
 */
public class ReadingDada {
    private static final String TAG = ReadingDada.class.getSimpleName();

    public ModelGroup getGroup() {
        return ModelGroup.STALL;
    }

    public static boolean answerQuestion(JSONObject bizInfo) {
        try {
            String taskJumpUrl = bizInfo.optString("taskJumpUrl");
            if (StringUtil.isEmpty(taskJumpUrl)) {
                taskJumpUrl = bizInfo.getString("targetUrl");
            }
            // 原先用 split(...)[1] 直接取下标：链接里没有该参数、或参数正好在末尾（split 会丢掉末尾空串）
            // 都会抛 ArrayIndexOutOfBoundsException；getSubString 取不到时返回 ""
            String activityId = StringUtil.getSubString(taskJumpUrl, "activityId%3D", "%26");
            String outBizId = StringUtil.getSubString(taskJumpUrl, "outBizId%3D", "%26");
            if (StringUtil.isEmpty(activityId)) {
                // 没发请求就定论失败（与调用方同键同桶）；跳转信息整包只进长诊断
                ReadingDadaLog.failRaw("新村答题 · 取活动参数", "taskJumpUrl/targetUrl",
                        "MISSING_ACTIVITY_ID", "跳转链接里没有 activityId，本轮没答成",
                        bizInfo.toString(), "本轮没答成，下轮再试", false,
                        "activityId=缺失；outBizId=" + (StringUtil.isEmpty(outBizId) ? "缺失" : "有"));
                return false;
            }
            String s = ReadingDadaRpcCall.getQuestion(activityId);
            JSONObject jo = new JSONObject(s);
            if ("200".equals(jo.optString("resultCode", ""))) {
                // 0.1891：XR fn [3]：已答过（answered）直接返回 true，不再提交。
                if (jo.optBoolean("answered", false)) {
                    ReadingDadaLog.task(Log.Bucket.SUCCESS, "今天已答过，服务端已确认");
                    return true;
                }
                JSONArray jsonArray = jo.optJSONArray("options");
                if (jsonArray == null || jsonArray.length() == 0) {
                    ReadingDadaLog.failRaw("新村答题 · 取题",
                            "com.alipay.reading.game.dada.openDailyAnswer.getQuestion",
                            "EMPTY_OPTIONS", "服务端没给答题选项，本轮没答成",
                            jo.toString(), "本轮没答成，下轮再试", false,
                            "activityId=有；options=空");
                    return false;
                }
                String questionId = jo.optString("questionId", "");
                if (questionId.isEmpty()) {
                    ReadingDadaLog.failRaw("新村答题 · 取题",
                            "com.alipay.reading.game.dada.openDailyAnswer.getQuestion",
                            "MISSING_QUESTION_ID", "服务端没给 questionId，本轮没答成",
                            jo.toString(), "本轮没答成，下轮再试", false,
                            "activityId=有；questionId=缺失；options=" + jsonArray.length() + "个");
                    return false;
                }
                // title 用 optString：缺该字段时不应让整条答题失败（AI 仍可凭选项作答）
                String title = jo.optString("title");
                java.util.List<String> optionList = JsonUtil.jsonArrayToList(jsonArray);
                String answer = AnswerAI.getAnswer(title, optionList, "新村答题");
                s = ReadingDadaRpcCall.submitAnswer(activityId, outBizId, questionId, answer);
                jo = new JSONObject(s);
                AnswerAI.reportResult(title, optionList, answer, AnswerAI.probeCorrect(jo, "新村答题"), "新村答题");
                if ("200".equals(jo.optString("resultCode", ""))) {
                    ReadingDadaLog.task(Log.Bucket.SUCCESS, "答案已提交，服务端已确认");
                    return true;
                } else {
                    ReadingDadaLog.fail("新村答题 · 提交",
                            "com.alipay.reading.game.dada.openDailyAnswer.submitAnswer", jo,
                            "本轮没答成，下轮再试", ReadingDadaLog.expectedBusiness(jo),
                            "activityId=有；questionId=有；outBizId="
                                    + (StringUtil.isEmpty(outBizId) ? "缺失" : "有"));
                }
            } else {
                ReadingDadaLog.fail("新村答题 · 取题",
                        "com.alipay.reading.game.dada.openDailyAnswer.getQuestion", jo,
                        "本轮没答成，下轮再试", ReadingDadaLog.expectedBusiness(jo),
                        "activityId=有；outBizId=" + (StringUtil.isEmpty(outBizId) ? "缺失" : "有"));
            }
        } catch (Throwable e) {
            Log.err(TAG, "answerQuestion err:", e);
            if (e instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
            } else {
                ReadingDadaLog.task(Log.Bucket.FAILED,
                        "异常（" + e.getClass().getSimpleName() + "），本轮结果未确认");
            }
        }
        return false;
    }
}