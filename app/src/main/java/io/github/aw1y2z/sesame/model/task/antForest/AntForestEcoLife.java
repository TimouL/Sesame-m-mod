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
import io.github.aw1y2z.sesame.util.MessageUtil;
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
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("绿色行动::主页查询", false);
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.getBoolean("openStatus")) {
                Log.forest("绿色任务☘未开通");
                jo = new JSONObject(EcoLifeRpcCall.openEcolife());
                if (!MessageUtil.checkResultCode(TAG, jo)
                        || !String.valueOf(true).equals(JsonUtil.getValueByPath(jo, "data.opResult"))) {
                    Log.reportTask("绿色行动::开通", false);
                    return;
                }
                Log.forest("绿色任务🍀报告大人，开通成功(～￣▽￣)～可以愉快的玩耍了");
                jo = new JSONObject(EcoLifeRpcCall.queryHomePage());
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    Log.reportTask("绿色行动::主页查询", false);
                    return;
                }
                data = jo.getJSONObject("data");
            }
            String dayPoint = data.getString("dayPoint");
            JSONArray actionListVO = data.getJSONArray("actionListVO");
            boolean dish = host.ecoLifeOptions.getValue().contains("dish");
            boolean tick = host.ecoLifeOptions.getValue().contains("tick");
            if (!dish && !tick) {
                Log.record("绿色任务🍀跳过：绿色行动选项里光盘和打卡都没选");
                Log.reportTask("绿色行动::选项", Log.Bucket.SKIPPED);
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
            Log.reportTask("绿色行动::主页查询", false);
        }
    }

    /** 绿色行动打卡：跳过已完成项与光盘行动（后者单独处理） */
    private void ecoLifeTick(JSONArray actionListVO, String dayPoint) {
        int seen = 0;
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
                        // 服务端说今天已打过：跳过，不冒充本轮打卡成功
                        Log.reportTask("绿色打卡::" + actionId, Log.Bucket.SKIPPED);
                        continue;
                    }
                    String actionName = actionItem.getString("actionName");
                    JSONObject jo = new JSONObject(EcoLifeRpcCall.tick(actionId, dayPoint, source));
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        Log.forest("绿色打卡🍀[" + actionName + "]");
                        Log.reportTask("绿色打卡::" + actionId, true);
                    } else {
                        Log.reportTask("绿色打卡::" + actionId, false);
                    }
                    TimeUtil.sleep(500);
                }
            }
            if (seen == 0) {
                Log.record("绿色打卡🍀跳过：服务端没下发可打卡的行动项");
                Log.reportTask("绿色打卡::行动项", Log.Bucket.SKIPPED);
            }
        } catch (Throwable th) {
            Log.err(TAG, "ecoLifeTick err:", th);
            Log.reportTask("绿色打卡::行动项", false);
        }
    }

    /** 光盘行动 */
    private void photoGuangPan(String dayPoint) {
        boolean done = false;
        try {
            String source = "renwuGD";
            // 检查今日任务状态
            JSONObject jo = new JSONObject(EcoLifeRpcCall.queryDish(source, dayPoint));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("光盘行动", false);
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
                Log.record("光盘行动💿今日已打卡");
                Log.reportTask("光盘行动", Log.Bucket.SKIPPED);
                return;
            }

            dishImage = TokenConfig.getRandomDishImage();
            if (dishImage == null) {
                Log.forest("光盘行动💿请先完成一次光盘打卡");
                Log.reportTask("光盘行动", Log.Bucket.SKIPPED);
                return;
            }
            // 上传餐前照片
            jo = new JSONObject(EcoLifeRpcCall.uploadBeforeMealsDishImage(dishImage.get("BEFORE_MEALS"), dayPoint));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("光盘行动", false);
                return;
            }
            // 上传餐后照片
            jo = new JSONObject(EcoLifeRpcCall.uploadAfterMealsDishImage(dishImage.get("AFTER_MEALS"), dayPoint));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("光盘行动", false);
                return;
            }
            // 提交
            jo = new JSONObject(EcoLifeRpcCall.tick("photoguangpan", dayPoint, source));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                Log.reportTask("光盘行动", false);
                return;
            }
            // 回包只给 toastMsg 文案、没给可数的奖励量，收益不猜
            done = true;
            Log.reportTask("光盘行动", true);
            String toastMsg = jo.getJSONObject("data").getString("toastMsg");
            Toast.show("光盘行动💿打卡完成#" + toastMsg);
            Log.forest("光盘行动💿打卡完成#" + toastMsg + "");
        } catch (Throwable t) {
            Log.err(TAG, "photoGuangPan err:", t);
            if (!done) {
                Log.reportTask("光盘行动", false);
            }
        }
    }
}
