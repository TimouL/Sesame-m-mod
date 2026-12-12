package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 视频红包：原样移植 Sesame-F VideoRewards（2026-12-13）。
 * F 原逻辑：查钱包红包列表 + 可选预约视频任务；ObservedVideoState/
 * VideoPlaybackEligibility 在 F 里未被 run() 调用（真实播放校验未接），
 * 本移植同样只保留字段与查询/预约逻辑。1009 暂停 24 小时照 F。
 */
public class VideoRewards {
    private final int intervalHours;
    private final boolean reserve;

    public VideoRewards(int intervalHours, boolean reserve) {
        this.intervalHours = intervalHours;
        this.reserve = reserve;
    }

    public void run() {
        try {
            int nowMinutes = (int) (System.currentTimeMillis() / 60000L);
            int lastMinutes = Status.getIntFlagToday("videoRewardsLastQueryMinutes");
            if (lastMinutes > 0 && nowMinutes - lastMinutes < intervalHours * 60) {
                return;
            }
            Status.setIntFlagToday("videoRewardsLastQueryMinutes", nowMinutes);
            String resp = ApplicationHook.requestString("alipay.content.interact.task.wallet.v2",
                    "[{\"pageIndex\":1,\"pageSize\":10,\"walletTab\":\"available\"}]", 1, -1);
            if (resp == null || resp.isEmpty()) {
                Log.magicBox("视频红包钱包查询：无响应，本轮结束");
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (jo.optInt("error", 0) == 1009) {
                Status.setIntFlagToday("videoRewardsLastQueryMinutes", nowMinutes + 1440);
                Log.magicBox("视频红包钱包查询：访问被拒绝，暂停该功能24小时");
                return;
            }
            if (jo.optInt("error", 0) != 0 || !jo.optBoolean("success", false)) {
                Log.magicBox("视频红包钱包查询：接口未返回成功，本轮结束");
                return;
            }
            JSONArray detailList = jo.optJSONArray("envelopeDetailList");
            if (detailList == null) {
                Log.magicBox("视频红包钱包查询：响应缺少红包列表，停止解析");
                return;
            }
            boolean hasMore = false;
            int total = 0;
            int progressing = 0;
            int other = 0;
            for (int i = 0; i < detailList.length(); i++) {
                JSONObject detail = detailList.optJSONObject(i);
                if (detail == null) {
                    other++;
                    continue;
                }
                hasMore |= detail.optBoolean("hasMore", false);
                JSONArray voList = detail.optJSONArray("envelopeVOList");
                if (voList != null) {
                    for (int j = 0; j < voList.length(); j++) {
                        total++;
                        JSONObject vo = voList.optJSONObject(j);
                        if (vo == null || !"progressing".equals(vo.optString("status"))) {
                            other++;
                        } else {
                            progressing++;
                        }
                    }
                }
            }
            Log.magicBox("视频红包钱包查询：首屏红包=" + total + "，进行中=" + progressing
                    + "，其他或未知状态=" + other + "，还有分页=" + hasMore);
            if (reserve) {
                String r = ApplicationHook.requestString("alipay.content.interact.task.reserve",
                        "[{\"sourcePage\":\"\",\"taskType\":\"reserve\"}]", 1, -1);
                if (r != null && r.contains("\"success\":true")) {
                    Log.magicBox("视频红包：预约接口返回成功");
                } else {
                    Log.magicBox("视频红包：预约接口未明确成功，本轮不重试");
                }
            }
        } catch (Throwable t) {
            Log.magicBox("视频红包钱包查询异常：" + t.getClass().getSimpleName());
        }
    }
}
