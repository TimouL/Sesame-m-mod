package io.github.aw1y2z.sesame.model.task.greenFinance;

import org.json.JSONArray;
import org.json.JSONObject;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.common.rpcCall.BasePromoTaskRpcCall;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TreeMap;

/**
 * @author Constanline
 * @since 2023/09/08
 */
public class GreenFinance extends ModelTask {
    private static final String TAG = GreenFinance.class.getSimpleName();

    /** 金币巡查翻页上限：防服务端恒回 lastPage=false 且游标不前进时死循环 */
    private static final int MAX_STEAL_PAGES = 50;

    // 诊断用接口名，与 GreenFinanceRpcCall 实际请求逐一对应
    private static final String API_INDEX =
            "com.alipay.mcaplatformunit.common.mobile.newservice.GreenFinancePageQueryService.indexV2";
    private static final String API_BATCH_SELF_COLLECT =
            "com.alipay.mcaplatformunit.common.mobile.service.GreenFinancePointCollectService.batchSelfCollect";
    private static final String API_SIGN_IN_QUERY = "com.alipay.loanpromoweb.promo.signin.query";
    private static final String API_SIGN_IN_TRIGGER = "com.alipay.loanpromoweb.promo.signin.trigger";
    private static final String API_QUERY_TICK =
            "com.alipay.mcaplatformunit.common.mobile.newservice.GreenFinanceTickService.queryUserTickItem";
    private static final String API_SUBMIT_TICK =
            "com.alipay.mcaplatformunit.common.mobile.newservice.GreenFinanceTickService.submitTick";
    private static final String API_QUERY_EXPIRE =
            "com.alipay.mcaplatformunit.common.mobile.newservice.GreenFinancePageQueryService.queryExpireMcaPoint";
    private static final String API_QUERY_DONATION_PROJECT =
            "com.alipay.mcaplatformunit.common.mobile.newservice.GreenFinanceDonationService.queryAllDonationProjectNew";
    private static final String API_DONATION =
            "com.alipay.mcaplatformunit.common.mobile.newservice.GreenFinanceDonationService.donation";
    private static final String API_QUERY_PRIZES = "com.alipay.loanpromoweb.promo.camp.queryPrizes";
    private static final String API_CAMP_TRIGGER = "com.alipay.loanpromoweb.promo.camp.trigger";
    private static final String API_QUERY_RANKING =
            "com.alipay.mcaplatformunit.common.mobile.service.GreenFinanceUserInteractionQueryService.queryRankingList";
    private static final String API_QUERY_GUEST_POINTS =
            "com.alipay.mcaplatformunit.common.mobile.service.GreenFinanceUserInteractionQueryService.queryGuestIndexPoints";
    private static final String API_BATCH_STEAL =
            "com.alipay.mcaplatformunit.common.mobile.service.GreenFinancePointCollectService.batchSteal";

    /**
     * 推广任务（共享层 doTask）的绿色经营日志口径：面包屑结果行、失败带诊断、
     * 触发成功未领奖记待处理。只换日志出口，不改共享层任务逻辑。
     */
    private static final BasePromoTaskRpcCall.TaskLogReporter PROMO_LOG =
            new BasePromoTaskRpcCall.TaskLogReporter() {
                @Override
                public boolean isSuccess(JSONObject jo) {
                    return jo.optBoolean("success");
                }

                @Override
                public void fail(String key, String display, String stage, String api,
                                 JSONObject jo, String oldDetail, String decision, String params) {
                    GreenFinanceLog.fail(key, display, stage, api, jo, decision,
                            GreenFinanceLog.expectedBusiness(jo), params);
                }

                @Override
                public void failRaw(String key, String display, String stage, String api,
                                    String errorCode, String message, String rawText,
                                    String oldDetail, String decision, String params) {
                    GreenFinanceLog.failRaw(key, display, stage, api, errorCode, message,
                            rawText, decision, false, params);
                }

                @Override
                public void skipped(String key, String display, String detail) {
                    GreenFinanceLog.task(key, display, Log.Bucket.SKIPPED, detail);
                }

                @Override
                public void completed(String key, String display, String oldLine,
                                      boolean rewardConfirmed) {
                    if (rewardConfirmed) {
                        GreenFinanceLog.task(key, display, Log.Bucket.SUCCESS,
                                "领奖已确认（金额未确认，不计收益）");
                    } else {
                        GreenFinanceLog.task(key, display, Log.Bucket.PENDING,
                                "完成触发已确认，待领奖确认，下轮再查，不算完成不计收益");
                    }
                }
            };

    /** 异常定论：轮次被打断记中断，其余出一条带面包屑的失败最终行（堆栈由 Log.err 进异常）。 */
    private static void reportException(String key, String display, Throwable t) {
        if (t instanceof TaskCancelledException) {
            Log.markScopeInterrupted();
        } else {
            GreenFinanceLog.task(key, display, Log.Bucket.FAILED,
                    "异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
        }
    }

    /** 内部任务失败定论：专项一行最终结果 + 长诊断；预期业务失败不进异常。 */
    private static void fail(String key, String display, String stage, String api,
                             JSONObject jo, String decision, String params) {
        GreenFinanceLog.fail(key, display, stage, api, jo, decision,
                GreenFinanceLog.expectedBusiness(jo), params);
    }

    private static void failRaw(String key, String display, String stage, String api,
                                String errorCode, String message, String rawText,
                                String decision, String params) {
        GreenFinanceLog.failRaw(key, display, stage, api, errorCode, message, rawText,
                decision, false, params);
    }

    /**
     * 中间步失败：最终行由调用方聚合后出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = GreenFinanceLog.messageOf(jo);
        if (GreenFinanceLog.expectedBusiness(jo)) {
            GreenFinanceLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            GreenFinanceLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
    }

    private static String diagnoseIntermediateRaw(String stage, String api, String errorCode,
                                                  String message, String rawText,
                                                  String decision, String params) {
        GreenFinanceLog.diagnose(stage, api, errorCode, message, rawText, decision, false,
                params, "", "");
        return message;
    }

    /**
     * 首页收集金币聚合计数（2026-12-22 日志合规）：逐批明细只进运行，收尾合并一次定论，
     * 不再逐批匿名计数；收益逐批服务端确认后才计。
     */
    private static final class CollectTally {
        int batches;
        int ok;
        int failed;
        int totalPoint;
        String firstFail;
        boolean reported;
        /** 正在收取的一批：RPC 本身抛异常时由首页 catch 补记这一批失败 */
        boolean inFlight;

        void fail(String message) {
            failed++;
            if (firstFail == null) {
                firstFail = message;
            }
        }

        void report() {
            if (reported) {
                return;
            }
            reported = true;
            if (batches == 0) {
                GreenFinanceLog.task("收集金币", Log.Bucket.SKIPPED, "没有可收集的金币叶子");
            } else if (failed > 0) {
                GreenFinanceLog.task("收集金币", Log.Bucket.FAILED,
                        (ok > 0 ? "部分完成：已收集" + totalPoint + "绿色金币，" : "")
                                + "失败" + failed + "批"
                                + (firstFail == null ? "" : "（" + firstFail + "）"));
            } else if (totalPoint > 0) {
                GreenFinanceLog.task("收集金币", Log.Bucket.SUCCESS,
                        "获得" + totalPoint + "绿色金币（" + batches + "批）");
            } else {
                GreenFinanceLog.task("收集金币", Log.Bucket.SKIPPED,
                        "服务端确认0绿色金币（" + batches + "批）");
            }
        }
    }

    private BooleanModelField greenFinanceLsxd;
    private BooleanModelField greenFinanceLsbg;
    private BooleanModelField greenFinanceLscg;
    private BooleanModelField greenFinanceLswl;
    private BooleanModelField greenFinanceWdxd;
    private BooleanModelField greenFinanceDonation;
    /**
     * 是否收取好友金币
     */
    private BooleanModelField greenFinancePointFriend;

    @Override
    public String getName() {
        return "经营";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.GREEN_FINANCE;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(greenFinanceLsxd = new BooleanModelField("greenFinanceLsxd", "打卡 | 绿色行动", false));
        modelFields.addField(greenFinanceLscg = new BooleanModelField("greenFinanceLscg", "打卡 | 绿色采购", false));
        modelFields.addField(greenFinanceLsbg = new BooleanModelField("greenFinanceLsbg", "打卡 | 绿色办公", false));
        modelFields.addField(greenFinanceWdxd = new BooleanModelField("greenFinanceWdxd", "打卡 | 绿色销售", false));
        modelFields.addField(greenFinanceLswl = new BooleanModelField("greenFinanceLswl", "打卡 | 绿色物流", false));
        modelFields.addField(greenFinancePointFriend = new BooleanModelField("greenFinancePointFriend", "收取 | 好友金币", false));
        modelFields.addField(greenFinanceDonation = new BooleanModelField("greenFinanceDonation", "捐助 | 快过期金币", false));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            GreenFinanceLog.runtime("绿色经营暂停：当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void  run() {
        // 首页收集没开关、每轮都跑：按配置项归属，查询失败/未开通仍整轮到此结束
        boolean[] proceed = {true};
        Log.configItem("绿色经营首页", "greenFinanceIndex",
                () -> proceed[0] = indexAndCollect());
        if (!proceed[0]) {
            return;
        }

        // 签到没开关：今日两个场景都已签时没活，只记运行过程，不进配置项刷开始/完成
        String scene1 = "PLAY102632271";
//            signIn("PLAY102932217");
        String scene2 = "PLAY102232206";
        if (Status.hasFlagToday("greenFinance::signIn::" + scene1)
                && Status.hasFlagToday("greenFinance::signIn::" + scene2)) {
            GreenFinanceLog.runtime("绿色签到今日都已签到，本轮不再查");
        } else {
            Log.configItem("绿色签到", "greenFinanceSignIn", () -> {
                signIn(scene1);
                signIn(scene2);
            });
        }

        // 开关判断放在入口：以前三项无条件进配置项、开关在里面才看，
        // 关着的也记开始/完成，然后必然未上报
        boolean anyTick = greenFinanceLsxd.getValue() || greenFinanceLscg.getValue()
                || greenFinanceLswl.getValue() || greenFinanceLsbg.getValue()
                || greenFinanceWdxd.getValue();
        if(TimeUtil.isNowAfterOrCompareTimeStr("0836")) {
            if (anyTick) {
                Log.configItem("绿色打卡", "behaviorTick", this::behaviorTick);
            }
            if (greenFinancePointFriend.getValue()) {
                Log.configItem("收好友金币", "batchStealFriend", this::batchStealFriend);
            }
        } else {
            if (anyTick) {
                Log.configItemSkipped("绿色打卡", "behaviorTick", "还没到08:36，到点再打卡");
            }
            if (greenFinancePointFriend.getValue()) {
                Log.configItemSkipped("收好友金币", "batchStealFriend", "还没到08:36，到点再巡查");
            }
        }
        //捐助
        if (greenFinanceDonation.getValue()) {
            Log.configItem("绿色捐助", "greenFinanceDonation", this::donation);
        }
        //评级奖品（CP14664674 已结束，暂时注释）
        // 推广任务没自己的开关、每轮都跑：给它单独一项归属，
        // 不然计数直接落分组，汇总里看不出这段跑没跑（空列表/全已领完由 doTask 记跳过）
        Log.configItem("绿色经营推广任务", "greenFinancePromoTask",
                () -> GreenFinanceRpcCall.doTask("AP13159535", TAG, "绿色经营", PROMO_LOG));
        TimeUtil.sleep(500);
    }

    /**
     * 首页查询与收集金币叶子。返回 false 表示本轮绿色经营到此结束
     * （查询失败/响应缺 result/未开通），与改造前直接 return 的去向一致；
     * 解析异常只记失败、后面签到打卡照跑，也与改造前一致。
     */
    private boolean indexAndCollect() {
        String s = GreenFinanceRpcCall.greenFinanceIndex();
        CollectTally tally = new CollectTally();
        try {
            JSONObject jo = new JSONObject(s);
            if (!jo.optBoolean("success")) {
                fail("绿色经营::首页查询", "首页查询", "绿色经营首页 · 查询", API_INDEX, jo,
                        "本轮绿色经营到此结束，下轮再查", "custType=MERCHANT");
                return false;
            }
            JSONObject result = jo.optJSONObject("result");
            if (result == null) {
                failRaw("绿色经营::首页查询", "首页查询", "绿色经营首页 · 查询", API_INDEX,
                        "MISSING_RESULT", "首页响应缺少 result", s,
                        "本轮绿色经营到此结束，下轮再查", "custType=MERCHANT");
                return false;
            }
            if (!result.optBoolean("greenFinanceSigned", false)) {
                GreenFinanceLog.task("绿色经营::未开通", "绿色经营", Log.Bucket.SKIPPED,
                        "未开通，本轮到此结束");
                return false;
            }
            // 缺字段只跳过收集:这里抛出去会把下面的签到/打卡/捐助一起跳过
            JSONObject mcaGreenLeafResult = result.optJSONObject("mcaGreenLeafResult");
            JSONArray greenLeafList = mcaGreenLeafResult == null ? null : mcaGreenLeafResult.optJSONArray("greenLeafList");
            if (greenLeafList != null) {
                // 同 code 的叶子合并成一批收取;code 变化时先提交上一批,再开始新的一批
                JSONArray bsnIds = new JSONArray();
                String currentCode = null;
                for (int i = 0; i < greenLeafList.length(); i++) {
                    JSONObject greenLeaf = greenLeafList.optJSONObject(i);
                    if (greenLeaf == null) {
                        continue;
                    }
                    String code = greenLeaf.optString("code", "");
                    if (!code.equals(currentCode)) {
                        if (bsnIds.length() > 0) {
                            batchSelfCollect(bsnIds, tally);
                        }
                        bsnIds = new JSONArray();
                        currentCode = code;
                    }
                    String bsnId = greenLeaf.optString("bsnId", "");
                    if (!bsnId.isEmpty()) {
                        bsnIds.put(bsnId);
                    }
                }
                if (bsnIds.length() > 0) {
                    batchSelfCollect(bsnIds, tally);
                }
            }
            tally.report();
        } catch (Throwable th) {
            Log.err(TAG, "index err:", th);
            if (tally.inFlight) {
                tally.inFlight = false;
                tally.fail("异常（" + th.getClass().getSimpleName() + "），这一批结果未确认");
            }
            if (tally.batches > 0) {
                tally.report();
            }
            reportException("绿色经营::首页查询", "首页查询", th);
        }
        return true;
    }

    /**
     * 批量收取
     *
     * @param bsnIds Ids
     * @param tally  本轮收集聚合计数，逐批明细只进运行
     */
    private void batchSelfCollect(final JSONArray bsnIds, CollectTally tally) {
        tally.batches++;
        tally.inFlight = true;
        String s = GreenFinanceRpcCall.batchSelfCollect(bsnIds);
        tally.inFlight = false;
        try {
            JSONObject joSelfCollect = new JSONObject(s);
            if (joSelfCollect.optBoolean("success")) {
                JSONObject collectResult = joSelfCollect.optJSONObject("result");
                int totalCollectPoint = collectResult == null ? 0 : collectResult.optInt("totalCollectPoint", 0);
                tally.ok++;
                tally.totalPoint += totalCollectPoint;
                GreenFinanceLog.runtime("收集一批金币叶子：获得" + totalCollectPoint + "绿色金币");
                Log.addReward("绿色金币", totalCollectPoint);
            } else {
                tally.fail(diagnoseIntermediate("收集金币 · 批量收取", API_BATCH_SELF_COLLECT,
                        joSelfCollect, "这一批本轮没收成，下轮再看",
                        "叶子数=" + bsnIds.length()));
            }
        } catch (Throwable th) {
            Log.err(TAG, "batchSelfCollect err:", th);
            tally.fail("异常（" + th.getClass().getSimpleName() + "），这一批结果未确认");
        }
    }

    /**
     * 签到
     *
     * @param sceneId sceneId
     */
    private void signIn(final String sceneId) {
        String signFlag = "greenFinance::signIn::" + sceneId;
        String key = "绿色签到::" + sceneId;
        String display = "绿色签到[" + sceneId + "]";
        if (Status.hasFlagToday(signFlag)) {
            // 今日已签是没活：只记运行过程，不占专项计数
            GreenFinanceLog.runtime(display + "今日已签到");
            return;
        }
        try {
            String s = GreenFinanceRpcCall.signInQuery(sceneId);
            JSONObject jo = new JSONObject(s);
            if (!jo.optBoolean("success")) {
                fail(key, display, "绿色签到 · 查询", API_SIGN_IN_QUERY, jo,
                        "本轮不签到，下轮再查", "sceneId=" + sceneId);
                return;
            }
            JSONObject result = jo.optJSONObject("result");
            if (result != null && result.optBoolean("isTodaySignin", false)) {
                // 服务端回读确认今日已签：落当日标记，之后不再查询/提交
                Status.flagToday(signFlag);
                GreenFinanceLog.task(key, display, Log.Bucket.SKIPPED, "今日已签到");
                return;
            }
            s = GreenFinanceRpcCall.signInTrigger(sceneId);
            TimeUtil.sleep(300);
            jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                GreenFinanceLog.runtime(display + "触发已确认，回读确认中");
                // 只认回读结果，不认「我发过 trigger」
                JSONObject verify = new JSONObject(GreenFinanceRpcCall.signInQuery(sceneId));
                JSONObject verifyResult = verify.optJSONObject("result");
                if (verify.optBoolean("success")
                        && verifyResult != null && verifyResult.optBoolean("isTodaySignin", false)) {
                    Status.flagToday(signFlag);
                    GreenFinanceLog.task(key, display, Log.Bucket.SUCCESS, "签到已确认");
                } else {
                    if (!verify.optBoolean("success")) {
                        diagnoseIntermediate("绿色签到 · 回读确认", API_SIGN_IN_QUERY, verify,
                                "本轮记待处理，下轮再查", "sceneId=" + sceneId);
                    }
                    // 发出去了但回读没确认：下轮还会再查，记待处理不记成功
                    GreenFinanceLog.task(key, display, Log.Bucket.PENDING,
                            "触发已确认但回读未确认今日已签到，下轮再查");
                }
            } else {
                fail(key, display, "绿色签到 · 触发", API_SIGN_IN_TRIGGER, jo,
                        "本轮不重试，下轮再查", "sceneId=" + sceneId);
            }
        } catch (Throwable th) {
            Log.err(TAG, "signIn err:", th);
            reportException(key, display, th);
        }
    }

    /**
     * 打卡
     */
    private void behaviorTick() {
        tickIfEnabled(greenFinanceLsxd.getValue(), "lsxd", "绿色行动");
        tickIfEnabled(greenFinanceLscg.getValue(), "lscg", "绿色采购");
        tickIfEnabled(greenFinanceLswl.getValue(), "lswl", "绿色物流");
        tickIfEnabled(greenFinanceLsbg.getValue(), "lsbg", "绿色办公");
        tickIfEnabled(greenFinanceWdxd.getValue(), "wdxd", "绿色销售");
        if (Log.currentScopeEmpty()) {
            // 开着的打卡今日都已打卡：整项没活只出一条跳过定论，不逐类刷专项
            GreenFinanceLog.task("绿色打卡", Log.Bucket.SKIPPED, "开启的打卡今日都已打卡");
        }
    }

    private void tickIfEnabled(boolean enabled, String type, String name) {
        if (!enabled) {
            return;
        }
        if (Status.hasFlagToday("greenFinance::tick::" + type)) {
            // 今日已打卡是没活：只记运行过程，不占专项计数（整项没活由 behaviorTick 兜底）
            GreenFinanceLog.runtime("绿色打卡[" + name + "]今日已打卡");
            return;
        }
        TimeUtil.sleep(1000);
        doTick(type, name);
        TimeUtil.sleep(1500);
    }

    /**
     * 打卡绿色行为
     *
     * @param type 打开类型
     * @param name 打卡类别名（展示用）
     */
    private void doTick(final String type, final String name) {
        String tickFlag = "greenFinance::tick::" + type;
        String key = "绿色打卡::" + type;
        String display = "绿色打卡[" + name + "]";
        if (Status.hasFlagToday(tickFlag)) {
            GreenFinanceLog.runtime(display + "今日已打卡");
            return;
        }
        // 逐打卡项明细只进运行，本类别合并一次定论，不按打卡项拆计数
        int ok = 0;
        int already = 0;
        int failed = 0;
        String firstFail = null;
        try {
            String str = GreenFinanceRpcCall.queryUserTickItem(type);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                fail(key, display, "绿色打卡 · 查询打卡项", API_QUERY_TICK, jsonObject,
                        "本类别本轮不打卡，下轮再查", "firstBehaviorType=" + type);
                return;
            }
            JSONArray jsonArray = jsonObject.getJSONArray("result");
            if (jsonArray.length() == 0) {
                GreenFinanceLog.task(key, display, Log.Bucket.SKIPPED, "服务端没下发打卡项");
                return;
            }
            for (int i = 0; i < jsonArray.length(); i++) {
                jsonObject = jsonArray.getJSONObject(i);
                String title = jsonObject.optString("title", "");
                if ("Y".equals(jsonObject.getString("status"))) {
                    // 服务端说这项今天已打：跳过，不冒充本轮成功
                    already++;
                    GreenFinanceLog.runtime(display + "[" + title + "]今日已打卡");
                    continue;
                }
                str = GreenFinanceRpcCall.submitTick(type, jsonObject.getString("behaviorCode"));
                TimeUtil.sleep(1500);
                JSONObject object = new JSONObject(str);
                if (!object.optBoolean("success")
                        || !String.valueOf(true).equals(JsonUtil.getValueByPath(object, "result.result"))) {
                    failed++;
                    String message;
                    if (!object.optBoolean("success")) {
                        message = diagnoseIntermediate("绿色打卡 · 提交打卡", API_SUBMIT_TICK,
                                object, "本类别本轮停止打卡，下轮再查",
                                "firstBehaviorType=" + type
                                        + "；behaviorCode=" + jsonObject.optString("behaviorCode", ""));
                    } else {
                        message = diagnoseIntermediateRaw("绿色打卡 · 提交打卡", API_SUBMIT_TICK,
                                GreenFinanceLog.codeOf(object),
                                "服务端未确认打卡成功（" + GreenFinanceLog.messageOf(object) + "）",
                                str, "本类别本轮停止打卡，下轮再查",
                                "firstBehaviorType=" + type
                                        + "；behaviorCode=" + jsonObject.optString("behaviorCode", ""));
                    }
                    if (firstFail == null) {
                        firstFail = message;
                    }
                    GreenFinanceLog.runtime(display + "[" + title + "]打卡失败：" + message);
                    break;
                }
                ok++;
                GreenFinanceLog.runtime(display + "[" + title + "]打卡成功");
            }
            // 回读确认：服务端返回的行为项全部为 Y（今日已打卡）才落当日标记
            boolean verifiedAll = false;
            JSONObject verified = new JSONObject(GreenFinanceRpcCall.queryUserTickItem(type));
            if (verified.optBoolean("success")) {
                JSONArray verifiedArray = verified.optJSONArray("result");
                if (verifiedArray != null && verifiedArray.length() > 0) {
                    boolean allTicked = true;
                    for (int i = 0; i < verifiedArray.length(); i++) {
                        JSONObject item = verifiedArray.optJSONObject(i);
                        if (item == null || !"Y".equals(item.optString("status"))) {
                            allTicked = false;
                            break;
                        }
                    }
                    if (allTicked) {
                        Status.flagToday(tickFlag);
                        verifiedAll = true;
                    }
                }
            } else {
                diagnoseIntermediate("绿色打卡 · 回读确认", API_QUERY_TICK, verified,
                        "回读没确认，本类别下轮再查", "firstBehaviorType=" + type);
            }
            if (failed > 0) {
                GreenFinanceLog.task(key, display, Log.Bucket.FAILED,
                        (ok > 0 ? "部分完成：成功" + ok + "项，" : "")
                                + "失败" + failed + "项"
                                + (firstFail == null ? "" : "（" + firstFail + "）")
                                + (already > 0 ? "；今日已打" + already + "项" : ""));
            } else if (ok > 0) {
                GreenFinanceLog.task(key, display, Log.Bucket.SUCCESS,
                        "成功" + ok + "项"
                                + (already > 0 ? "，今日已打" + already + "项" : "")
                                + (verifiedAll ? "；今日全部完成" : "；回读未确认全部完成，下轮再查"));
            } else {
                GreenFinanceLog.task(key, display, Log.Bucket.SKIPPED,
                        "今日已打卡（" + already + "项）");
            }
        } catch (Throwable th) {
            Log.err(TAG, "doTick err:", th);
            if (ok == 0 && already == 0 && failed == 0) {
                reportException(key, display, th);
            } else {
                GreenFinanceLog.task(key, display, Log.Bucket.FAILED,
                        (ok > 0 ? "部分完成：成功" + ok + "项，" : "")
                                + "异常（" + th.getClass().getSimpleName() + "），本类别结果未确认"
                                + (already > 0 ? "；今日已打" + already + "项" : ""));
            }
        }
    }

    /**
     * 捐助
     */
    private void donation() {
        String key = "绿色捐助";
        if (Status.hasFlagToday("greenFinance::donation")) {
            GreenFinanceLog.task(key, Log.Bucket.SKIPPED, "今日已处理完快过期的金币");
            return;
        }
        // 逐项目明细只进运行，整笔捐助合并一次定论，不按项目拆计数
        int ok = 0;
        long totalDonated = 0;
        try {
            String str = GreenFinanceRpcCall.queryExpireMcaPoint(1);
            TimeUtil.sleep(300);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                fail(key, key, "绿色捐助 · 查询快过期金币", API_QUERY_EXPIRE, jsonObject,
                        "本轮不捐助，下轮再查", "day=1");
                return;
            }
            String strAmount = JsonUtil.getValueByPath(jsonObject, "result.expirePoint.amount");
            if (strAmount.isEmpty() || !strAmount.matches("-?\\d+(\\.\\d+)?")) {
                // 回包里读不出过期金额是结构对不上，不能当成没有快过期的金币
                failRaw(key, key, "绿色捐助 · 查询快过期金币", API_QUERY_EXPIRE,
                        "MISSING_EXPIRE_AMOUNT", "回包里读不出快过期金币金额", str,
                        "本轮不捐助，下轮再查", "day=1");
                return;
            }
            double amount = Double.parseDouble(strAmount);
            if (amount <= 0) {
                // 服务端回读：已无过期金币可捐 → 落当日标记，后续运行不再查询
                Status.flagToday("greenFinance::donation");
                GreenFinanceLog.task(key, Log.Bucket.SKIPPED, "没有快过期的金币");
                return;
            }
            //不管是否可以捐小于非100的倍数了，，第一次捐200，最后按amount-200*n
            GreenFinanceLog.runtime("1天内过期的金币[" + amount + "]");
            str = GreenFinanceRpcCall.queryAllDonationProjectNew();
            TimeUtil.sleep(300);
            jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                fail(key, key, "绿色捐助 · 查询捐助项目", API_QUERY_DONATION_PROJECT, jsonObject,
                        "本轮不捐助，下轮再查", "subjectType=ALL_DONATION");
                return;
            }
            String projectsRaw = str;
            JSONArray result = jsonObject.getJSONArray("result");
            TreeMap<String, String> dicId = new TreeMap<>();
            for (int i = 0; i < result.length(); i++) {
                jsonObject = (JSONObject) JsonUtil.getValueByPathObject(result.getJSONObject(i),
                        "mcaDonationProjectResult.[0]");
                if (jsonObject == null) {
                    continue;
                }
                String pId = jsonObject.optString("projectId");
                if (pId.isEmpty()) {
                    continue;
                }
                dicId.put(pId, jsonObject.optString("projectName"));
            }
            if (dicId.isEmpty()) {
                // 有快过期的金币却没项目可捐；以前这里会直接下标越界
                failRaw(key, key, "绿色捐助 · 查询捐助项目", API_QUERY_DONATION_PROJECT,
                        "NO_DONATION_PROJECT", "服务端没下发捐助项目", projectsRaw,
                        "本轮不捐助，下轮再查", "subjectType=ALL_DONATION");
                return;
            }
            int[] r = calculateDeductions((int) amount, dicId.size());
            if (r[0] <= 0) {
                GreenFinanceLog.task(key, Log.Bucket.SKIPPED, "捐助次数计算结果为0，本轮不捐");
                return;
            }
            String am = "200";
            for (int i = 0; i < r[0]; i++) {
                String id = new ArrayList<>(dicId.keySet()).get(i);
                String name = dicId.get(id);
                if (i == r[0] - 1) {
                    am = String.valueOf(r[1]);
                }
                str = GreenFinanceRpcCall.donation(id, am);
                TimeUtil.sleep(1000);
                jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    String message = diagnoseIntermediate("绿色捐助 · 捐助", API_DONATION,
                            jsonObject, "本轮停止捐助，下轮再查",
                            "项目=" + name + "；金额=" + am);
                    GreenFinanceLog.task(key, Log.Bucket.FAILED,
                            (ok > 0 ? "部分完成：已捐助" + ok + "个项目共" + totalDonated + "金币，" : "")
                                    + "捐助[" + name + "]失败（" + message + "）");
                    return;
                }
                ok++;
                totalDonated += Long.parseLong(am);
                GreenFinanceLog.runtime("成功捐助[" + name + "]" + am + "金币");
                Log.addSpending("绿色金币", Long.parseLong(am));
            }
            // 回读确认：过期金币清零才认为「今日该捐的已捐完」
            boolean cleared = false;
            String verifyNote = "回读未确认过期金币清零，下轮再查";
            JSONObject afterJo = new JSONObject(GreenFinanceRpcCall.queryExpireMcaPoint(1));
            if (afterJo.optBoolean("success")) {
                String afterAmount = JsonUtil.getValueByPath(afterJo, "result.expirePoint.amount");
                if (afterAmount.matches("-?\\d+(\\.\\d+)?")) {
                    if (Double.parseDouble(afterAmount) <= 0) {
                        Status.flagToday("greenFinance::donation");
                        cleared = true;
                    } else {
                        verifyNote = "过期金币回读未清零（还剩" + afterAmount + "），下轮再查";
                    }
                }
            } else {
                diagnoseIntermediate("绿色捐助 · 回读确认", API_QUERY_EXPIRE, afterJo,
                        "回读没确认，本轮捐助结果以下轮查询为准", "day=1");
            }
            GreenFinanceLog.task(key, Log.Bucket.SUCCESS,
                    "成功捐助" + ok + "个项目共" + totalDonated + "金币；"
                            + (cleared ? "过期金币已清零，今日捐助完成" : verifyNote));
        } catch (Throwable th) {
            Log.err(TAG, "donation err:", th);
            if (ok == 0) {
                reportException(key, key, th);
            } else {
                GreenFinanceLog.task(key, Log.Bucket.FAILED,
                        "部分完成：已捐助" + ok + "个项目共" + totalDonated + "金币，"
                                + "异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
            }
        }
    }

    /**
     * 评级奖品
     */
    private void prizes() {
        String key = "评级奖品";
        try {
            if (!Status.canGreenFinancePrizesMap()) {
                GreenFinanceLog.runtime("评级奖品本轮不查");
                return;
            }
            String campId = "CP14664674";
            String str = GreenFinanceRpcCall.queryPrizes(campId);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                fail(key, key, "评级奖品 · 查询", API_QUERY_PRIZES, jsonObject,
                        "本轮不领评级奖品，下轮再查", "campId=" + campId);
                return;
            }
            JSONArray prizes = (JSONArray) JsonUtil.getValueByPathObject(jsonObject, "result.prizes");
            if (prizes != null) {
                for (int i = 0; i < prizes.length(); i++) {
                    jsonObject = prizes.getJSONObject(i);
                    String bizTime = jsonObject.getString("bizTime");
                    // 使用 SimpleDateFormat 解析字符串
                    SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH);
                    Date dateTime = formatter.parse(bizTime);
                    if (TimeUtil.getWeekNumber(dateTime) == TimeUtil.getWeekNumber(new Date())) {
                        //本周已完成
                        Status.greenFinancePrizesMap();
                        GreenFinanceLog.runtime("评级奖品本周已完成");
                        return;
                    }
                }
            }
            str = GreenFinanceRpcCall.campTrigger(campId);
            jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                fail(key, key, "评级奖品 · 领取", API_CAMP_TRIGGER, jsonObject,
                        "本轮不重试，下轮再查", "campId=" + campId);
                return;
            }
            JSONObject object = (JSONObject) JsonUtil.getValueByPathObject(jsonObject, "result.prizes.[0]");
            if (object == null) {
                GreenFinanceLog.runtime("评级奖品：服务端没给奖品");
                return;
            }
            GreenFinanceLog.task(key, Log.Bucket.SUCCESS,
                    "评级奖品[" + object.getString("prizeName") + "]" + object.getString("price")
                            + "（金额未确认，不计收益）");
        } catch (Throwable th) {
            Log.err(TAG, "prizes err:", th);
            reportException(key, key, th);
        }
    }

    /**
     * 收好友金币
     */
    private void batchStealFriend() {
        String key = "金币巡查";
        // 逐好友明细只进运行（好友只记脱敏名），整轮巡查合并一次定论，不按好友拆计数
        int ok = 0;
        int failed = 0;
        int unknownAmount = 0;
        long totalCollected = 0;
        String firstFail = null;
        try {
            if (!Status.canGreenFinancePointFriend()) {
                GreenFinanceLog.task(key, Log.Bucket.SKIPPED, "金币巡查今日已跑完");
                return;
            }
            int n = 0;
            int page = 0;
            while (true) {
                // 服务端恒回 lastPage=false 且游标不前进时，这里会一直翻同一页
                if (++page > MAX_STEAL_PAGES) {
                    GreenFinanceLog.runtime("金币巡查翻页超过上限，本轮停止");
                    // 没巡完就停：已收到的照算，巡查本身记待处理
                    GreenFinanceLog.task(key, Log.Bucket.PENDING,
                            "翻页超过上限（" + MAX_STEAL_PAGES + "页），本轮停止巡查"
                                    + stealDetail(ok, failed, totalCollected, unknownAmount, firstFail));
                    return;
                }
                try {
                    String str = GreenFinanceRpcCall.queryRankingList(n);
                    TimeUtil.sleep(1500);
                    JSONObject jsonObject = new JSONObject(str);
                    if (!jsonObject.optBoolean("success")) {
                        String message = diagnoseIntermediate("金币巡查 · 查询好友列表",
                                API_QUERY_RANKING, jsonObject, "本轮停止巡查，下轮再查",
                                "startIndex=" + n);
                        GreenFinanceLog.task(key, Log.Bucket.FAILED,
                                "查询好友列表失败（" + message + "）"
                                        + stealDetail(ok, failed, totalCollected, unknownAmount, firstFail));
                        return;
                    }
                    JSONObject result = jsonObject.getJSONObject("result");
                    if (result.getBoolean("lastPage")) {
                        Status.greenFinancePointFriend();
                        if (ok == 0 && failed == 0) {
                            GreenFinanceLog.task(key, Log.Bucket.SKIPPED,
                                    "本轮没有可收的好友金币");
                        } else if (failed > 0) {
                            GreenFinanceLog.task(key, Log.Bucket.FAILED,
                                    "巡查完成，失败" + failed + "位"
                                            + (firstFail == null ? "" : "（" + firstFail + "）")
                                            + stealDetail(ok, 0, totalCollected, unknownAmount, null));
                        } else {
                            GreenFinanceLog.task(key, Log.Bucket.SUCCESS,
                                    "巡查完成" + stealDetail(ok, 0, totalCollected, unknownAmount, null));
                        }
                        return;
                    }
                    // 游标不前进会永远翻同一页，这种情况直接结束本轮
                    int nextStartIndex = result.getInt("nextStartIndex");
                    if (nextStartIndex <= n) {
                        GreenFinanceLog.runtime("金币巡查翻页游标未前进(" + n + " -> " + nextStartIndex + ")，本轮停止");
                        GreenFinanceLog.task(key, Log.Bucket.PENDING,
                                "翻页游标未前进，本轮停止巡查"
                                        + stealDetail(ok, failed, totalCollected, unknownAmount, firstFail));
                        return;
                    }
                    n = nextStartIndex;
                    JSONArray list = result.getJSONArray("rankingList");
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject object = list.getJSONObject(i);
                        if (!object.getBoolean("collectFlag")) {
                            continue;
                        }
                        String friendId = object.optString("uid");
                        if (friendId.isEmpty()) {
                            continue;
                        }
                        String maskName = UserIdMap.getMaskName(friendId);
                        str = GreenFinanceRpcCall.queryGuestIndexPoints(friendId);
                        TimeUtil.sleep(1000);
                        jsonObject = new JSONObject(str);
                        if (!jsonObject.optBoolean("success")) {
                            failed++;
                            String message = diagnoseIntermediate("金币巡查 · 查询好友金币",
                                    API_QUERY_GUEST_POINTS, jsonObject,
                                    "这位好友本轮跳过，继续巡查", "好友=" + maskName);
                            if (firstFail == null) {
                                firstFail = message;
                            }
                            continue;
                        }
                        JSONArray points = (JSONArray) JsonUtil.getValueByPathObject(jsonObject, "result.pointDetailList");
                        if (points == null) {
                            continue;
                        }
                        JSONArray jsonArray = new JSONArray();
                        for (int j = 0; j < points.length(); j++) {
                            jsonObject = points.getJSONObject(j);
                            if (!jsonObject.getBoolean("collectFlag")) {
                                jsonArray.put(jsonObject.getString("bsnId"));
                            }
                        }
                        if (jsonArray.length() == 0) {
                            continue;
                        }
                        str = GreenFinanceRpcCall.batchSteal(jsonArray, friendId);
                        TimeUtil.sleep(1000);
                        jsonObject = new JSONObject(str);
                        if (!jsonObject.optBoolean("success")) {
                            failed++;
                            String message = diagnoseIntermediate("金币巡查 · 收取好友金币",
                                    API_BATCH_STEAL, jsonObject,
                                    "这位好友本轮跳过，继续巡查",
                                    "好友=" + maskName + "；叶子数=" + jsonArray.length());
                            if (firstFail == null) {
                                firstFail = message;
                            }
                            continue;
                        }
                        String collected = JsonUtil.getValueByPath(jsonObject, "result.totalCollectPoint");
                        ok++;
                        GreenFinanceLog.runtime("收[" + maskName + "]" + collected + "金币");
                        try {
                            long collectedPoint = Long.parseLong(collected.trim());
                            totalCollected += collectedPoint;
                            Log.addReward("绿色金币", collectedPoint);
                        } catch (Throwable ignored) {
                            // 回包没给可数的量，收益不猜
                            unknownAmount++;
                        }
                    }
                } catch (Exception e) {
                    Log.printStackTrace(e);
                    if (e instanceof TaskCancelledException) {
                        Log.markScopeInterrupted();
                        if (ok > 0 || failed > 0) {
                            GreenFinanceLog.task(key,
                                    failed > 0 ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                                    "巡查中断" + stealDetail(ok, failed, totalCollected,
                                            unknownAmount, firstFail));
                        }
                    } else {
                        GreenFinanceLog.task(key, Log.Bucket.FAILED,
                                "异常（" + e.getClass().getSimpleName() + "），本轮巡查结果未确认"
                                        + stealDetail(ok, failed, totalCollected, unknownAmount, firstFail));
                    }
                    return;
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "batchStealFriend err:", th);
            if (th instanceof TaskCancelledException) {
                Log.markScopeInterrupted();
                if (ok > 0 || failed > 0) {
                    GreenFinanceLog.task(key,
                            failed > 0 ? Log.Bucket.FAILED : Log.Bucket.SUCCESS,
                            "巡查中断" + stealDetail(ok, failed, totalCollected,
                                    unknownAmount, firstFail));
                }
            } else {
                GreenFinanceLog.task(key, Log.Bucket.FAILED,
                        "异常（" + th.getClass().getSimpleName() + "），本轮巡查结果未确认"
                                + stealDetail(ok, failed, totalCollected, unknownAmount, firstFail));
            }
        }
    }

    /** 金币巡查聚合明细：成功/失败/金额未确认拼进最终行，计数本身只报一次。 */
    private static String stealDetail(int ok, int failed, long totalCollected,
                                      int unknownAmount, String firstFail) {
        StringBuilder sb = new StringBuilder();
        if (ok > 0) {
            sb.append("；已收").append(ok).append("位好友共")
                    .append(totalCollected).append("绿色金币");
            if (unknownAmount > 0) {
                sb.append("，其中").append(unknownAmount).append("位金额未确认不计收益");
            }
        }
        if (failed > 0) {
            sb.append("；失败").append(failed).append("位");
            if (firstFail != null) {
                sb.append("（").append(firstFail).append("）");
            }
        }
        return sb.toString();
    }

    /**
     * 计算次数和金额
     *
     * @param amount        最小金额
     * @param maxDeductions 最大次数
     * @return [次数，最后一次的金额]
     */
    private int[] calculateDeductions(int amount, int maxDeductions) {
        if (amount < 200) {
            // 小于 200 时特殊处理
            return new int[]{1, 200};
        }
        // 实际扣款次数，不能超过最大次数
        int actualDeductions = Math.min(maxDeductions, (int) Math.ceil((double) (amount) / 200));
        // 剩余金额
        int remainingAmount = amount - actualDeductions * 200;
        // 调整剩余金额为 100 的倍数，且不小于 200
        if (remainingAmount % 100 != 0) {
            // 向上取整到最近的 100 倍数
            remainingAmount = ((remainingAmount + 99) / 100) * 100;
        }
        if (remainingAmount < 200) {
            remainingAmount = 200;
        }
        // 如果调整后的剩余金额需要扣除更多次数，则调整实际扣款次数
        if (remainingAmount < amount - actualDeductions * 200) {
            actualDeductions = (amount - remainingAmount) / 200;
        }
        return new int[]{actualDeductions, remainingAmount};
    }
}
