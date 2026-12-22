package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.aw1y2z.sesame.data.TokenConfig;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 蚂蚁森林 | 绿色行动（ecoLife）。
 * <p>开通绿色任务、按选项执行行动打卡，以及光盘行动（需要先手动完成过一次打卡，
 * 之后用已保存的餐前/餐后图片自动上传）。
 */
final class AntForestEcoLife {

    private static final String TAG = AntForestEcoLife.class.getSimpleName();

    private final AntForestV2 host;

    AntForestEcoLife(AntForestV2 host) {
        this.host = host;
    }

    void ecoLife() {
        try {
            JSONObject jo = new JSONObject(EcoLifeRpcCall.queryHomePage());
            if (!ForestLog.resultCodeOk(jo)) {
                ForestLog.fail("绿色行动::主页查询", "绿色行动主页查询", "绿色行动 · 主页查询",
                        "queryHomePage", jo, "本轮跳过绿色行动",
                        ForestLog.expectedBusiness(jo), "阶段=主页查询");
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.getBoolean("openStatus")) {
                ForestLog.runtime("绿色任务☘未开通，尝试开通");
                jo = new JSONObject(EcoLifeRpcCall.openEcolife());
                if (!ForestLog.resultCodeOk(jo)
                        || !String.valueOf(true).equals(JsonUtil.getValueByPath(jo, "data.opResult"))) {
                    ForestLog.fail("绿色行动::开通", "绿色行动开通", "绿色行动 · 开通",
                            "openEcolife", jo, "本轮跳过绿色行动",
                            ForestLog.expectedBusiness(jo), "阶段=开通");
                    return;
                }
                ForestLog.task("绿色行动::开通", "绿色任务🍀开通", Log.Bucket.SUCCESS,
                        "报告大人，开通成功(～￣▽￣)～可以愉快的玩耍了");
                jo = new JSONObject(EcoLifeRpcCall.queryHomePage());
                if (!ForestLog.resultCodeOk(jo)) {
                    ForestLog.fail("绿色行动::主页查询", "绿色行动主页查询", "绿色行动 · 主页查询",
                            "queryHomePage", jo, "本轮跳过绿色行动",
                            ForestLog.expectedBusiness(jo), "阶段=开通后主页查询");
                    return;
                }
                data = jo.getJSONObject("data");
            }
            String dayPoint = data.getString("dayPoint");
            JSONArray actionListVO = data.getJSONArray("actionListVO");
            boolean dish = host.ecoLifeOptions.getValue().contains("dish");
            boolean tick = host.ecoLifeOptions.getValue().contains("tick");
            if (!dish && !tick) {
                ForestLog.task("绿色行动::选项", "绿色任务🍀", Log.Bucket.SKIPPED,
                        "绿色行动选项里光盘和打卡都没选");
                return;
            }
            if (dish) {
                photoGuangPan(dayPoint);
            }
            if (tick) {
                ecoLifeTick(actionListVO, dayPoint);
            }
        } catch (Throwable th) {
            Log.err(TAG, "ecoLife err:", th);
            // 打卡和光盘各自兜自己的异常，能落到这里的只有主页解析这一段
            ForestLog.task("绿色行动::主页查询", "绿色行动主页查询", Log.Bucket.FAILED,
                    "异常，详情见异常日志");
        }
    }

    /** 绿色行动打卡：跳过已完成项与光盘行动（后者单独处理） */
    private void ecoLifeTick(JSONArray actionListVO, String dayPoint) {
        int seen = 0;
        int done = 0;
        int failed = 0;
        int skipped = 0;
        try {
            String source = "source";
            for (int i = 0; i < actionListVO.length(); i++) {
                JSONObject actionVO = actionListVO.getJSONObject(i);
                JSONArray actionItemList = actionVO.getJSONArray("actionItemList");
                for (int j = 0; j < actionItemList.length(); j++) {
                    JSONObject actionItem = actionItemList.getJSONObject(j);
                    if (!actionItem.has("actionId")) {
                        continue;
                    }
                    String actionId = actionItem.getString("actionId");
                    if ("photoguangpan".equals(actionId)) {
                        continue;
                    }
                    seen++;
                    if (actionItem.getBoolean("actionStatus")) {
                        // 服务端说今天已打过：跳过，不冒充本轮打卡成功；逐项明细只进运行
                        skipped++;
                        ForestLog.runtime("绿色打卡🍀[" + actionItem.optString("actionName") + "]今日已打卡");
                        continue;
                    }
                    String actionName = actionItem.getString("actionName");
                    JSONObject jo = new JSONObject(EcoLifeRpcCall.tick(actionId, dayPoint, source));
                    if (ForestLog.resultCodeOk(jo)) {
                        done++;
                        ForestLog.runtime("绿色打卡🍀[" + actionName + "]打卡完成");
                    } else {
                        failed++;
                        ForestLog.diagnose("绿色打卡 · " + actionName, "tick", jo,
                                "继续其余行动项", ForestLog.expectedBusiness(jo),
                                "行动=" + actionName);
                    }
                    TimeUtil.sleep(500);
                }
            }
            if (seen == 0) {
                ForestLog.task("绿色打卡", "绿色打卡🍀", Log.Bucket.SKIPPED,
                        "服务端没下发可打卡的行动项");
            } else {
                // 逐行动项合并一个内部任务
                ForestLog.task("绿色打卡", "绿色打卡🍀",
                        done > 0 ? Log.Bucket.SUCCESS
                                : failed > 0 ? Log.Bucket.FAILED : Log.Bucket.SKIPPED,
                        "完成" + done + "项"
                                + (failed > 0 ? "，失败" + failed + "项" : "")
                                + (skipped > 0 ? "，今日已打卡" + skipped + "项" : ""));
            }
        } catch (Throwable th) {
            Log.err(TAG, "ecoLifeTick err:", th);
            ForestLog.task("绿色打卡", "绿色打卡🍀",
                    done > 0 ? Log.Bucket.SUCCESS : Log.Bucket.FAILED,
                    "异常，详情见异常日志");
        }
    }

    /** 光盘行动 */
    private void photoGuangPan(String dayPoint) {
        boolean done = false;
        try {
            String source = "renwuGD";
            // 检查今日任务状态
            JSONObject jo = new JSONObject(EcoLifeRpcCall.queryDish(source, dayPoint));
            if (!ForestLog.resultCodeOk(jo)) {
                ForestLog.fail("光盘行动", "光盘行动", "光盘行动 · 状态查询", "queryDish", jo,
                        "本轮跳过光盘行动", ForestLog.expectedBusiness(jo), "阶段=状态查询");
                return;
            }
            // 更新光盘照片
            Map<String, String> dishImage = new HashMap<>();
            JSONObject data = jo.optJSONObject("data");
            if (data != null) {
                String beforeMealsImageUrl = data.optString("beforeMealsImageUrl");
                String afterMealsImageUrl = data.optString("afterMealsImageUrl");
                if (!StringUtil.isEmpty(beforeMealsImageUrl) && !StringUtil.isEmpty(afterMealsImageUrl)) {
                    Pattern pattern = Pattern.compile("img/(.*)/original");
                    Matcher beforeMatcher = pattern.matcher(beforeMealsImageUrl);
                    if (beforeMatcher.find()) {
                        dishImage.put("BEFORE_MEALS", beforeMatcher.group(1));
                    }
                    Matcher afterMatcher = pattern.matcher(afterMealsImageUrl);
                    if (afterMatcher.find()) {
                        dishImage.put("AFTER_MEALS", afterMatcher.group(1));
                    }
                    TokenConfig.saveDishImage(dishImage);
                }
            }
            if (Objects.equals("SUCCESS", jo.getJSONObject("data").getString("status"))) {
                ForestLog.task("光盘行动", "光盘行动💿", Log.Bucket.SKIPPED, "今日已打卡");
                return;
            }

            dishImage = TokenConfig.getRandomDishImage();
            if (dishImage == null) {
                ForestLog.task("光盘行动", "光盘行动💿", Log.Bucket.SKIPPED,
                        "请先完成一次光盘打卡");
                return;
            }
            // 上传餐前照片
            jo = new JSONObject(EcoLifeRpcCall.uploadBeforeMealsDishImage(dishImage.get("BEFORE_MEALS"), dayPoint));
            if (!ForestLog.resultCodeOk(jo)) {
                ForestLog.fail("光盘行动", "光盘行动", "光盘行动 · 上传餐前照片",
                        "uploadBeforeMealsDishImage", jo, "本轮跳过光盘行动",
                        ForestLog.expectedBusiness(jo), "阶段=上传餐前照片");
                return;
            }
            // 上传餐后照片
            jo = new JSONObject(EcoLifeRpcCall.uploadAfterMealsDishImage(dishImage.get("AFTER_MEALS"), dayPoint));
            if (!ForestLog.resultCodeOk(jo)) {
                ForestLog.fail("光盘行动", "光盘行动", "光盘行动 · 上传餐后照片",
                        "uploadAfterMealsDishImage", jo, "本轮跳过光盘行动",
                        ForestLog.expectedBusiness(jo), "阶段=上传餐后照片");
                return;
            }
            // 提交
            jo = new JSONObject(EcoLifeRpcCall.tick("photoguangpan", dayPoint, source));
            if (!ForestLog.resultCodeOk(jo)) {
                ForestLog.fail("光盘行动", "光盘行动", "光盘行动 · 提交打卡", "tick", jo,
                        "本轮跳过光盘行动", ForestLog.expectedBusiness(jo), "阶段=提交打卡");
                return;
            }
            // 回包只给 toastMsg 文案、没给可数的奖励量，收益不猜
            done = true;
            String toastMsg = jo.getJSONObject("data").getString("toastMsg");
            Toast.show("光盘行动💿打卡完成#" + toastMsg);
            ForestLog.task("光盘行动", "光盘行动💿打卡", Log.Bucket.SUCCESS, toastMsg);
        } catch (Throwable t) {
            Log.err(TAG, "photoGuangPan err:", t);
            if (!done) {
                ForestLog.task("光盘行动", "光盘行动💿", Log.Bucket.FAILED,
                        "异常，详情见异常日志");
            }
        }
    }
}
