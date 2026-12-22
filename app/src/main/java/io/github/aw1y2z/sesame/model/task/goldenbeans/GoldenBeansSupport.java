package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;

/** 金豆夺宝的通用解析与辅助方法：响应判定、失败文案、奖励数量、递归查找、间隔休眠 */
public final class GoldenBeansSupport {

    /** 模块日志标签 */
    public static final String TAG = "金豆夺宝";

    private GoldenBeansSupport() {
    }

    /** 布尔配置是否开启（null 视为关闭） */
    public static boolean enabled(BooleanModelField field) {
        return field != null && Boolean.TRUE.equals(field.getValue());
    }

    /** 最近一次解析失败的原始串：整包只经 GoldenBeansLog 长诊断进异常，不在此打行 */
    private static final ThreadLocal<String> LAST_PARSE_RAW = new ThreadLocal<>();

    public static String lastParseRaw() {
        String raw = LAST_PARSE_RAW.get();
        return raw == null ? "" : raw;
    }

    /** 解析服务端响应字符串，失败返回 null（原始串暂存，定论时交长诊断） */
    public static JSONObject parse(String response) {
        if (response == null || response.isEmpty()) {
            LAST_PARSE_RAW.set("");
            return null;
        }
        try {
            JSONObject jo = new JSONObject(response);
            LAST_PARSE_RAW.set("");
            return jo;
        } catch (Exception e) {
            LAST_PARSE_RAW.set(response);
            return null;
        }
    }

    /** 成功判定，兼容 success / resultCode / code 三种返回契约 */
    public static boolean ok(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (jo.optBoolean("success", false)) {
            return true;
        }
        String resultCode = jo.optString("resultCode", "");
        if ("100".equals(resultCode) || "SUCCESS".equals(resultCode)) {
            return true;
        }
        return "100000000".equals(jo.optString("code", ""));
    }

    /** 提取失败原因（人话）：无文案字段只回退固定说法，整包不进专项/运行，只进长诊断 */
    public static String describe(JSONObject jo) {
        if (jo == null) {
            return "无响应（网络或服务端未返回）";
        }
        for (String field : new String[]{"desc", "resultDesc", "errorMessage",
                "errorMsg", "memo", "message", "resultMsg"}) {
            String message = jo.optString(field, "").trim();
            if (!message.isEmpty()) {
                return message;
            }
        }
        return "服务端未确认成功";
    }

    /** 从响应中提取奖励数量，兼容不同接口的字段命名 */
    public static int awardCount(JSONObject response) {
        if (response == null) {
            return 0;
        }
        int count = response.optInt("awardCount", 0);
        if (count <= 0) {
            count = response.optInt("beanCount", 0);
        }
        if (count <= 0) {
            count = response.optInt("beanDelta", 0);
        }
        if (count <= 0) {
            count = response.optInt("count", 0);
        }
        return count;
    }

    /** 服务端是否已确认今日签到 */
    public static boolean todaySigned(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        JSONObject signInfo = jo.optJSONObject("signInfo");
        if (signInfo == null) {
            return false;
        }
        if (signInfo.optBoolean("todaySigned", false)) {
            return true;
        }
        JSONArray signList = signInfo.optJSONArray("signList");
        if (signList == null) {
            return false;
        }
        for (int i = 0; i < signList.length(); i++) {
            JSONObject sign = signList.optJSONObject(i);
            if (sign != null && sign.optBoolean("today", false) && sign.optBoolean("signed", false)) {
                return true;
            }
        }
        return false;
    }

    /** 在任意层级的响应结构中查找首个指定 key 的对象 */
    public static JSONObject findObject(Object source, String targetKey) {
        if (source instanceof JSONObject) {
            JSONObject obj = (JSONObject) source;
            JSONObject direct = obj.optJSONObject(targetKey);
            if (direct != null) {
                return direct;
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                JSONObject result = findObject(obj.opt(keys.next()), targetKey);
                if (result != null) {
                    return result;
                }
            }
        } else if (source instanceof JSONArray) {
            JSONArray array = (JSONArray) source;
            for (int i = 0; i < array.length(); i++) {
                JSONObject result = findObject(array.opt(i), targetKey);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    /** 从 ~ 分隔的 tracer 串中取出指定字段的值 */
    public static String tracerField(String tracer, String field) {
        if (tracer == null || tracer.isEmpty()) {
            return "";
        }
        for (String part : tracer.split("~")) {
            if (part.startsWith(field + ":")) {
                return part.substring(field.length() + 1);
            }
        }
        return "";
    }

    /** 按操作间隔休眠，下限 200ms；线程中断时恢复中断标记 */
    public static void pause(int interval) {
        try {
            Thread.sleep(Math.max(interval, 200));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
