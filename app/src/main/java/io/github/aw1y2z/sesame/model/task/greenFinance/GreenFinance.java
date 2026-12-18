package io.github.aw1y2z.sesame.model.task.greenFinance;

import org.json.JSONArray;
import org.json.JSONObject;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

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
            Log.i("任务暂停⏸️绿色经营:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void  run() {
        String s = GreenFinanceRpcCall.greenFinanceIndex();
        try {
            JSONObject jo = new JSONObject(s);
            if (!jo.optBoolean("success")) {
                Log.i(TAG, jo.optString("resultDesc"));
                Log.reportTask("绿色经营::首页查询", false);
                return;
            }
            JSONObject result = jo.optJSONObject("result");
            if (result == null) {
                Log.i(TAG + ".index", "响应缺少 result");
                Log.reportTask("绿色经营::首页查询", false);
                return;
            }
            if (!result.optBoolean("greenFinanceSigned", false)) {
                Log.i("绿色经营📊未开通");
                Log.reportTask("绿色经营::未开通", Log.Bucket.SKIPPED);
                return;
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
                            batchSelfCollect(bsnIds);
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
                    batchSelfCollect(bsnIds);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "index err:", th);
            Log.reportTask("绿色经营::首页查询", false);
        }

        signIn("PLAY102632271");
//            signIn("PLAY102932217");
        signIn("PLAY102232206");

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
                () -> GreenFinanceRpcCall.doTask("AP13159535", TAG, "绿色经营📊"));
        TimeUtil.sleep(500);
    }

    /**
     * 批量收取
     *
     * @param bsnIds Ids
     */
    private void batchSelfCollect(final JSONArray bsnIds) {
        String s = GreenFinanceRpcCall.batchSelfCollect(bsnIds);
        try {
            JSONObject joSelfCollect = new JSONObject(s);
            if (joSelfCollect.optBoolean("success")) {
                JSONObject collectResult = joSelfCollect.optJSONObject("result");
                int totalCollectPoint = collectResult == null ? 0 : collectResult.optInt("totalCollectPoint", 0);
                Log.other("绿色经营📊[收集]#获得" + totalCollectPoint);
                // 一批叶子一个匿名任务；这段没自己的开关，计数直接落分组
                Log.reportTask(null, totalCollectPoint > 0 ? Log.Bucket.SUCCESS : Log.Bucket.SKIPPED);
                Log.addReward("绿色金币", totalCollectPoint);
            } else {
                Log.i(TAG + ".batchSelfCollect", joSelfCollect.optString("resultDesc"));
                Log.reportTask(null, false);
            }
        } catch (Throwable th) {
            Log.err(TAG, "batchSelfCollect err:", th);
            Log.reportTask(null, false);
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
        if (Status.hasFlagToday(signFlag)) {
            Log.reportTask(key, Log.Bucket.SKIPPED);
            return;
        }
        try {
            String s = GreenFinanceRpcCall.signInQuery(sceneId);
            JSONObject jo = new JSONObject(s);
            if (!jo.optBoolean("success")) {
                Log.i(TAG + ".signIn.signInQuery", jo.optString("resultDesc"));
                Log.reportTask(key, false);
                return;
            }
            JSONObject result = jo.optJSONObject("result");
            if (result != null && result.optBoolean("isTodaySignin", false)) {
                // 服务端回读确认今日已签：落当日标记，之后不再查询/提交
                Status.flagToday(signFlag);
                Log.reportTask(key, Log.Bucket.SKIPPED);
                return;
            }
            s = GreenFinanceRpcCall.signInTrigger(sceneId);
            TimeUtil.sleep(300);
            jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                Log.other("绿色经营📊签到成功");
                // 只认回读结果，不认「我发过 trigger」
                JSONObject verify = new JSONObject(GreenFinanceRpcCall.signInQuery(sceneId));
                JSONObject verifyResult = verify.optJSONObject("result");
                if (verify.optBoolean("success")
                        && verifyResult != null && verifyResult.optBoolean("isTodaySignin", false)) {
                    Status.flagToday(signFlag);
                    Log.reportTask(key, true);
                } else {
                    // 发出去了但回读没确认：下轮还会再查，记待处理不记成功
                    Log.reportTask(key, Log.Bucket.PENDING);
                }
            } else {
                Log.i(TAG + ".signIn.signInTrigger", jo.optString("resultDesc"));
                Log.reportTask(key, false);
            }
        } catch (Throwable th) {
            Log.err(TAG, "signIn err:", th);
            Log.reportTask(key, false);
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
    }

    private void tickIfEnabled(boolean enabled, String type, String name) {
        if (!enabled) {
            return;
        }
        if (Status.hasFlagToday("greenFinance::tick::" + type)) {
            Log.record("绿色经营📊[" + name + "]今日已打卡");
            Log.reportTask("绿色打卡::" + type, Log.Bucket.SKIPPED);
            return;
        }
        TimeUtil.sleep(1000);
        doTick(type);
        TimeUtil.sleep(1500);
    }

    /**
     * 打卡绿色行为
     *
     * @param type 打开类型
     */
    private void doTick(final String type) {
        String tickFlag = "greenFinance::tick::" + type;
        if (Status.hasFlagToday(tickFlag)) {
            return;
        }
        try {
            String str = GreenFinanceRpcCall.queryUserTickItem(type);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".doTick.queryUserTickItem", jsonObject.optString("resultDesc"));
                Log.reportTask("绿色打卡::" + type, false);
                return;
            }
            JSONArray jsonArray = jsonObject.getJSONArray("result");
            if (jsonArray.length() == 0) {
                Log.record("绿色经营📊打卡[" + type + "]跳过：服务端没下发打卡项");
                Log.reportTask("绿色打卡::" + type, Log.Bucket.SKIPPED);
                return;
            }
            for (int i = 0; i < jsonArray.length(); i++) {
                jsonObject = jsonArray.getJSONObject(i);
                String key = "绿色打卡::" + type + "/" + jsonObject.optString("behaviorCode", String.valueOf(i));
                if ("Y".equals(jsonObject.getString("status"))) {
                    // 服务端说这项今天已打：跳过，不冒充本轮成功
                    Log.reportTask(key, Log.Bucket.SKIPPED);
                    continue;
                }
                str = GreenFinanceRpcCall.submitTick(type, jsonObject.getString("behaviorCode"));
                TimeUtil.sleep(1500);
                JSONObject object = new JSONObject(str);
                if (!object.optBoolean("success")
                        || !String.valueOf(true).equals(JsonUtil.getValueByPath(object, "result.result"))) {
                    Log.other("绿色经营📊[" + jsonObject.getString("title") + "]打卡失败");
                    Log.reportTask(key, false);
                    break;
                }
                Log.other("绿色经营📊[" + jsonObject.getString("title") + "]打卡成功");
                Log.reportTask(key, true);
            }
            // 回读确认：服务端返回的行为项全部为 Y（今日已打卡）才落当日标记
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
                        Log.other("绿色经营📊[行为打卡:" + type + "]今日全部完成");
                    }
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "doTick err:", th);
            // 类别键和打卡项键分开，解析异常不覆盖已经打上的项
            Log.reportTask("绿色打卡::" + type, false);
        }
    }

    /**
     * 捐助
     */
    private void donation() {
        if (Status.hasFlagToday("greenFinance::donation")) {
            Log.record("绿色经营📊捐助跳过：今日已处理完快过期的金币");
            Log.reportTask("绿色捐助", Log.Bucket.SKIPPED);
            return;
        }
        try {
            String str = GreenFinanceRpcCall.queryExpireMcaPoint(1);
            TimeUtil.sleep(300);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".donation.queryExpireMcaPoint", jsonObject.optString("resultDesc"));
                Log.reportTask("绿色捐助", false);
                return;
            }
            String strAmount = JsonUtil.getValueByPath(jsonObject, "result.expirePoint.amount");
            if (strAmount.isEmpty() || !strAmount.matches("-?\\d+(\\.\\d+)?")) {
                // 回包里读不出过期金额是结构对不上，不能当成没有快过期的金币
                Log.reportTask("绿色捐助", false);
                return;
            }
            double amount = Double.parseDouble(strAmount);
            if (amount <= 0) {
                // 服务端回读：已无过期金币可捐 → 落当日标记，后续运行不再查询
                Status.flagToday("greenFinance::donation");
                Log.record("绿色经营📊捐助跳过：没有快过期的金币");
                Log.reportTask("绿色捐助", Log.Bucket.SKIPPED);
                return;
            }
            //不管是否可以捐小于非100的倍数了，，第一次捐200，最后按amount-200*n
            Log.i("绿色经营📊1天内过期的金币[" + amount + "]");
            str = GreenFinanceRpcCall.queryAllDonationProjectNew();
            TimeUtil.sleep(300);
            jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".donation.queryAllDonationProjectNew", jsonObject.optString("resultDesc"));
                Log.reportTask("绿色捐助", false);
                return;
            }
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
                Log.record("绿色经营📊捐助失败：服务端没下发捐助项目");
                Log.reportTask("绿色捐助", false);
                return;
            }
            int[] r = calculateDeductions((int) amount, dicId.size());
            if (r[0] <= 0) {
                Log.reportTask("绿色捐助", Log.Bucket.SKIPPED);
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
                    Log.i(TAG + ".donation." + id, jsonObject.optString("resultDesc"));
                    Log.reportTask("绿色捐助::" + id, false);
                    return;
                }
                Log.other("绿色经营📊成功捐助[" + name + "]" + am + "金币");
                Log.reportTask("绿色捐助::" + id, true);
                Log.addSpending("绿色金币", Long.parseLong(am));
            }
            // 回读确认：过期金币清零才认为「今日该捐的已捐完」
            JSONObject afterJo = new JSONObject(GreenFinanceRpcCall.queryExpireMcaPoint(1));
            if (afterJo.optBoolean("success")) {
                String afterAmount = JsonUtil.getValueByPath(afterJo, "result.expirePoint.amount");
                if (afterAmount.matches("-?\\d+(\\.\\d+)?")) {
                    if (Double.parseDouble(afterAmount) <= 0) {
                        Status.flagToday("greenFinance::donation");
                        Log.other("绿色经营📊今日捐助完成#过期金币已清零");
                    }
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "donation err:", th);
            Log.reportTask("绿色捐助", false);
        }
    }

    /**
     * 评级奖品
     */
    private void prizes() {
        try {
            if (!Status.canGreenFinancePrizesMap()) {
                return;
            }
            String campId = "CP14664674";
            String str = GreenFinanceRpcCall.queryPrizes(campId);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".prizes.queryPrizes", jsonObject.optString("resultDesc"));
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
                        return;
                    }
                }
            }
            str = GreenFinanceRpcCall.campTrigger(campId);
            jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".prizes.campTrigger", jsonObject.optString("resultDesc"));
                return;
            }
            JSONObject object = (JSONObject) JsonUtil.getValueByPathObject(jsonObject, "result.prizes.[0]");
            if (object == null) {
                return;
            }
            Log.other("绿色经营🍬评级奖品[" + object.getString("prizeName") + "]" + object.getString("price"));
        } catch (Throwable th) {
            Log.err(TAG, "prizes err:", th);
        }
    }

    /**
     * 收好友金币
     */
    private void batchStealFriend() {
        boolean reported = false;
        try {
            if (!Status.canGreenFinancePointFriend()) {
                Log.record("绿色经营🙋金币巡查今日已跑完");
                Log.reportTask("金币巡查", Log.Bucket.SKIPPED);
                return;
            }
            int n = 0;
            int page = 0;
            while (true) {
                // 服务端恒回 lastPage=false 且游标不前进时，这里会一直翻同一页
                if (++page > MAX_STEAL_PAGES) {
                    Log.i(TAG, "金币巡查翻页超过上限，本轮停止");
                    // 没巡完就停：已收到的照算，巡查本身记待处理
                    Log.reportTask("金币巡查", Log.Bucket.PENDING);
                    return;
                }
                try {
                    String str = GreenFinanceRpcCall.queryRankingList(n);
                    TimeUtil.sleep(1500);
                    JSONObject jsonObject = new JSONObject(str);
                    if (!jsonObject.optBoolean("success")) {
                        Log.other("绿色经营🙋[金币巡查]#失败");
                        Log.reportTask("金币巡查", false);
                        return;
                    }
                    JSONObject result = jsonObject.getJSONObject("result");
                    if (result.getBoolean("lastPage")) {
                        Log.other("绿色经营🙋[金币巡查]#完成");
                        Status.greenFinancePointFriend();
                        if (!reported) {
                            Log.record("绿色经营🙋金币巡查本轮没有可收的好友金币");
                            Log.reportTask("金币巡查", Log.Bucket.SKIPPED);
                        }
                        return;
                    }
                    // 游标不前进会永远翻同一页，这种情况直接结束本轮
                    int nextStartIndex = result.getInt("nextStartIndex");
                    if (nextStartIndex <= n) {
                        Log.i(TAG, "金币巡查翻页游标未前进(" + n + " -> " + nextStartIndex + ")，本轮停止");
                        Log.reportTask("金币巡查", Log.Bucket.PENDING);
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
                        str = GreenFinanceRpcCall.queryGuestIndexPoints(friendId);
                        TimeUtil.sleep(1000);
                        jsonObject = new JSONObject(str);
                        if (!jsonObject.optBoolean("success")) {
                            Log.i(TAG + ".batchStealFriend.queryGuestIndexPoints", jsonObject.optString("resultDesc"));
                            reported = true;
                            Log.reportTask("收金币::" + friendId, false);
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
                        reported = true;
                        if (!jsonObject.optBoolean("success")) {
                            Log.i(TAG + ".batchStealFriend.batchSteal", jsonObject.optString("resultDesc"));
                            Log.reportTask("收金币::" + friendId, false);
                            continue;
                        }
                        String collected = JsonUtil.getValueByPath(jsonObject, "result.totalCollectPoint");
                        Log.other("绿色经营🤩收[" + object.optString("nickName") + "]" + collected + "金币");
                        Log.reportTask("收金币::" + friendId, true);
                        try {
                            Log.addReward("绿色金币", Long.parseLong(collected.trim()));
                        } catch (Throwable ignored) {
                            // 回包没给可数的量，收益不猜
                        }
                    }
                } catch (Exception e) {
                    Log.printStackTrace(e);
                    Log.reportTask("金币巡查", false);
                    return;
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "batchStealFriend err:", th);
            Log.reportTask("金币巡查", false);
        }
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