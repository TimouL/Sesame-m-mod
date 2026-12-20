package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 体育设置页三个受控通道动作的宿主侧实现（2026-12-19 重构第二批）。
 *
 * <p>界面进程没有宿主类加载器，MTOP 一律在支付宝进程跑；这里只做只读的三件事：
 * 刷新奖品列表、刷新本人邀请码、预览帮遛对象。绝不调 index（没开通调它会建档，
 * 拉列表不建档是这条路的命门），不绑定、不开城、不前进、不切城。
 *
 * <p>失败一律把原因写进 {@code sports-refresh.json}，不学会员拉库静默等超时：
 * 账号对不上在分发处就写好，这里写接口失败、未开通、某座城没拉到。邀请码不进
 * 日志、不进状态文件的结果段，预览对象对外只用哈希 id。
 */
public final class SportsHostActions {

    public static final String ACTION_AWARDS = "sportsAwardRefresh";
    public static final String ACTION_INVITE = "sportsInviteCode";
    public static final String ACTION_PREVIEW = "sportsAssistPreview";

    private SportsHostActions() {
    }

    // ═══════════════════════════ 刷新奖品列表 ═══════════════════════════

    /**
     * 只读：obtainPlayState → queryAward（不带参数那座直接用，其余逐城带 cityKey）
     * → 已开通才 listplayingrecord。结果整份写进奖品缓存，设置页平时只读缓存。
     *
     * <p>cityKey 到现在还没实包证实能拉到未开通城的奖品：2026-12-19 晚在主号上只读
     * 验过，主号五城全开，queryAward 不带参数回 {@code {cityList:[]}}，带已开城的
     * cityKey 也是 SUCCESS 加空 cityList——只证明参数被接受、已开城不在可选列表里，
     * 证明不了未开通城能跳着拉。所以这里的失败路径是正路不是兜底：回包奖品不全是
     * 要的那座城就按这座没拉到处理，原始返回进诊断，界面明说这座没拉到，上次拉到过
     * 的旧列表留着不洗掉。下一次真刷新未开通号时，这件事自然显形。
     */
    public static void refreshAwards(String userId) {
        SportsStore.markRefreshRunning(userId, ACTION_AWARDS);
        try {
            SesameSportsRpcCall.Result stateResult = SesameSportsRpcCall.playState();
            String playState = playStateOf(stateResult);
            if (StringUtil.isEmpty(playState)) {
                Log.diagnosis("体育刷新奖品", SesameSportsRpcCall.API_PLAY_STATE,
                        stateResult == null ? "无响应" : stateResult.retCode,
                        "开通状态没读到：" + brief(stateResult), raw(stateResult),
                        "这次不拉奖品，缓存保持上次的", false);
                SportsStore.markRefreshFailed(userId, ACTION_AWARDS,
                        "开通状态没读到（" + brief(stateResult) + "），这次没拉奖品，列表还是上次的");
                return;
            }
            boolean initialize = "INITIALIZE".equals(playState);
            SesameSportsRpcCall.Result first = SesameSportsRpcCall.queryAward();
            JSONObject body = first == null ? null : first.body();
            if (first == null || !first.ok || body == null) {
                Log.diagnosis("体育刷新奖品", SesameSportsRpcCall.API_QUERY_AWARD,
                        first == null ? "无响应" : first.retCode,
                        "可选城市没拉到：" + brief(first), raw(first),
                        "缓存保持上次的", false);
                SportsStore.markRefreshFailed(userId, ACTION_AWARDS,
                        "奖品列表没拉到（" + brief(first) + "），列表还是上次的");
                return;
            }
            SportsStore.AwardsCache old = SportsStore.readAwards(userId);
            JSONArray cityList = body.optJSONArray("cityList");
            JSONObject current = body.optJSONObject("currentCity");
            String currentCityId = current == null ? "" : current.optString("cityId");
            List<SportsStore.CityAwards> cities = new ArrayList<>();
            int failedCities = 0;
            long now = System.currentTimeMillis();
            for (int i = 0; cityList != null && i < cityList.length(); i++) {
                JSONObject c = cityList.optJSONObject(i);
                if (c == null || StringUtil.isEmpty(c.optString("cityId"))) {
                    continue;
                }
                String cityId = c.optString("cityId");
                String cityName = c.optString("cityName");
                List<SportsStore.Award> awards = awardsOf(first, cityId);
                String error = "";
                if (awards == null) {
                    SesameSportsRpcCall.Result jumped = SesameSportsRpcCall.queryAward(cityId);
                    awards = jumped != null && jumped.ok ? awardsOf(jumped, cityId) : null;
                    if (awards == null) {
                        failedCities++;
                        Log.diagnosis("体育刷新奖品", SesameSportsRpcCall.API_QUERY_AWARD,
                                jumped == null ? "无响应" : jumped.retCode,
                                cityName + " 的奖品没拉到：带 cityKey 的回包不是这座城或接口失败"
                                        + "（cityKey 还没实包证实）",
                                raw(jumped), "这座城在界面上明说没拉到，其他城照常", false);
                        SportsStore.CityAwards oldCity = old == null ? null : old.city(cityId);
                        if (oldCity != null && !oldCity.awards.isEmpty()) {
                            // 上次拉到过就留着旧列表，小字说清这次没拉到，别装成新数据
                            cities.add(new SportsStore.CityAwards(cityId, cityName,
                                    c.optString("multiPlayingFlag"), oldCity.awards,
                                    oldCity.fetchedAt, "这次没拉到，下面还是上次的列表"));
                            continue;
                        }
                        error = "这座城的奖品没拉到（服务端没按城市返回），点刷新再试";
                        awards = new ArrayList<>();
                    }
                }
                cities.add(new SportsStore.CityAwards(cityId, cityName,
                        c.optString("multiPlayingFlag"), awards,
                        StringUtil.isEmpty(error) ? now : 0, error));
            }
            // 已开通才查已开城市；未开通不查，免得把没实包的接口形态带进新手样本
            List<SportsStore.OpenedCity> opened = new ArrayList<>();
            String openedNote = "";
            if (!initialize) {
                SesameSportsRpcCall.Result records = SesameSportsRpcCall.listRecords();
                JSONArray a = records == null || !records.ok || records.body() == null
                        ? null : records.body().optJSONArray("result");
                if (a == null) {
                    opened = old == null ? opened : old.opened;
                    openedNote = "已开城市这次没读到，进度还是上次的";
                    Log.diagnosis("体育刷新奖品", SesameSportsRpcCall.API_LIST_RECORD,
                            records == null ? "无响应" : records.retCode,
                            "已开城市没读到：" + brief(records), raw(records),
                            "奖品列表照常更新，已开快照保持上次的", false);
                } else {
                    opened = dedupeOpened(a);
                }
            }
            if (initialize && cities.isEmpty()) {
                SportsStore.markRefreshFailed(userId, ACTION_AWARDS,
                        "服务端没给可选城市（账号还没开通），这次没拉到奖品");
                Log.diagnosis("体育刷新奖品", SesameSportsRpcCall.API_QUERY_AWARD, "",
                        "未开通账号 queryAward 回了空 cityList", raw(first),
                        "缓存保持上次的", false);
                return;
            }
            SportsStore.AwardsCache cache = new SportsStore.AwardsCache(now, playState,
                    currentCityId, cities, opened);
            SportsStore.writeAwards(userId, cache);
            SportsStore.learnFromOpened(opened);
            downloadThumbnails(userId, cache);
            int awardCount = 0;
            for (SportsStore.CityAwards c : cities) {
                awardCount += c.awards.size();
            }
            StringBuilder message = new StringBuilder();
            if (initialize) {
                message.append("奖品已更新：").append(cities.size()).append(" 座可选城市、")
                        .append(awardCount).append(" 件。拉列表不会开通账号");
            } else if (cities.isEmpty()) {
                message.append("城市都开通了，已更新 ").append(opened.size()).append(" 座的实际奖品和进度");
            } else {
                message.append("奖品已更新：可选 ").append(cities.size()).append(" 座、")
                        .append(awardCount).append(" 件，已开 ").append(opened.size()).append(" 座");
            }
            if (failedCities > 0) {
                message.append("；有 ").append(failedCities).append(" 座没拉到，进城里看说明");
            }
            if (!StringUtil.isEmpty(openedNote)) {
                message.append("；").append(openedNote);
            }
            SportsStore.markRefreshDone(userId, ACTION_AWARDS, message.toString(), null);
            Log.magicBox("体育乐游记: 设置页刷新奖品——" + message);
        } catch (Throwable t) {
            SportsStore.markRefreshFailed(userId, ACTION_AWARDS,
                    "刷新奖品时出错了（" + t.getClass().getSimpleName() + "），列表还是上次的");
            Log.diagnosis("体育刷新奖品", "本地动作", t.getClass().getSimpleName(),
                    String.valueOf(t.getMessage()), "", "缓存保持上次的", false);
        }
    }

    /** 回包奖品全是这座城的才认；空列表或混进别城都算核对不过（与核心流程同一口径）。 */
    private static List<SportsStore.Award> awardsOf(SesameSportsRpcCall.Result r, String cityId) {
        JSONObject body = r == null ? null : r.body();
        JSONArray a = body == null ? null : body.optJSONArray("awardList");
        if (a == null || a.length() == 0) {
            return null;
        }
        List<SportsStore.Award> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            SportsStore.Award award = SportsStore.Award.fromServer(a.optJSONObject(i));
            if (award == null || StringUtil.isEmpty(award.awardId)) {
                continue;
            }
            if (!cityId.equals(award.cityId)) {
                return null;
            }
            out.add(award);
        }
        return out.isEmpty() ? null : out;
    }

    /** 已开城市按 cityId 去重（主号北京重复两条是实况），重复时优先留 selectFlag 的那条。 */
    private static List<SportsStore.OpenedCity> dedupeOpened(JSONArray a) {
        List<SportsStore.OpenedCity> list = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            SportsStore.OpenedCity city = SportsStore.OpenedCity.fromServer(a.optJSONObject(i));
            if (city == null || StringUtil.isEmpty(city.cityId)) {
                continue;
            }
            int dup = -1;
            for (int j = 0; j < list.size(); j++) {
                if (list.get(j).cityId.equals(city.cityId)) {
                    dup = j;
                    break;
                }
            }
            if (dup < 0) {
                list.add(city);
            } else if (city.selectFlag && !list.get(dup).selectFlag) {
                list.set(dup, city);
            }
        }
        return list;
    }

    // ═══════════════════════════ 奖品缩略图 ═══════════════════════════

    /**
     * 宿主刷新时顺手下奖品缩略图进账号目录，界面只读本地文件。
     *
     * <p>为什么不在界面下：本仓没图片加载库，界面进程的网络权限注释写明只给在线更新。
     * 同名两件「按图片认」又不能只放占位色块，所以宿主下、失败回落占位。
     * 代价是刷新变慢：只下本地没有的（第二次刷新基本不花时间），4 路并发，
     * 每张 5 秒超时、超过 512KB 丢弃，整批最多等 45 秒——下不完的下次刷新再补，
     * 界面先显示占位，绝不因为图片把奖品列表拖住。
     */
    private static void downloadThumbnails(String userId, SportsStore.AwardsCache cache) {
        Map<String, String> wanted = new LinkedHashMap<>();
        for (SportsStore.CityAwards c : cache.cities) {
            for (SportsStore.Award a : c.awards) {
                if (!StringUtil.isEmpty(a.image)) {
                    wanted.put(a.awardId, a.image);
                }
            }
        }
        for (SportsStore.OpenedCity c : cache.opened) {
            if (!StringUtil.isEmpty(c.awardId) && !StringUtil.isEmpty(c.awardImage)) {
                wanted.put(c.awardId, c.awardImage);
            }
        }
        List<Map.Entry<String, String>> missing = new ArrayList<>();
        for (Map.Entry<String, String> e : wanted.entrySet()) {
            File f = SportsStore.awardImageFile(userId, e.getKey());
            if (f != null && !f.isFile()) {
                missing.add(e);
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        SportsStore.updateRefreshMessage(userId, ACTION_AWARDS,
                "奖品拉到了，正在补 " + missing.size() + " 张奖品图片…");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Map.Entry<String, String> e : missing) {
                final String awardId = e.getKey();
                final String url = e.getValue();
                futures.add(pool.submit(() -> downloadOne(userId, awardId, url)));
            }
            long deadline = System.currentTimeMillis() + 45_000L;
            for (Future<?> f : futures) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    break;
                }
                try {
                    f.get(left, TimeUnit.MILLISECONDS);
                } catch (Throwable ignore) {
                    // 单张失败/超时都容忍，界面回落占位
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static void downloadOne(String userId, String awardId, String url) {
        HttpURLConnection conn = null;
        File tmp = null;
        try {
            File target = SportsStore.awardImageFile(userId, awardId);
            if (target == null || target.isFile()) {
                return;
            }
            // 图片地址来自服务端奖品字段，只认 http/https，不碰本地路径
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                return;
            }
            File dir = target.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                return;
            }
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            if (conn.getResponseCode() != 200) {
                return;
            }
            tmp = new File(dir, target.getName() + ".tmp" + Thread.currentThread().getId());
            long total = 0;
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 512 * 1024) {
                        return;
                    }
                    out.write(buf, 0, n);
                }
            }
            if (total > 0 && !tmp.renameTo(target)) {
                tmp.delete();
            }
        } catch (Throwable ignore) {
            if (tmp != null) {
                tmp.delete();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    // ═══════════════════════════ 本人邀请码 ═══════════════════════════

    /**
     * 只读拉本人邀请码。先分档：没开通过就如实写开通后才有码，不调好友接口——
     * friendlistinfo 在 INITIALIZE 下回什么、会不会顺手建档都没有实包，
     * 纯新手样本不能拿它试手。码只进 sports-choice.json，不进日志和状态结果。
     */
    public static void refreshInviteCode(String userId) {
        SportsStore.markRefreshRunning(userId, ACTION_INVITE);
        try {
            SesameSportsRpcCall.Result stateResult = SesameSportsRpcCall.playState();
            String playState = playStateOf(stateResult);
            if ("INITIALIZE".equals(playState)) {
                SportsStore.markRefreshFailed(userId, ACTION_INVITE,
                        "这个账号还没开通体育乐游记，开通后才有邀请码");
                return;
            }
            if (StringUtil.isEmpty(playState)) {
                SportsStore.markRefreshFailed(userId, ACTION_INVITE,
                        "开通状态没读到（" + brief(stateResult) + "），这次没拉邀请码");
                return;
            }
            SesameSportsRpcCall.Result info = SesameSportsRpcCall.friendListInfo();
            JSONObject body = info == null ? null : info.body();
            String code = body == null ? "" : body.optString("shareCode");
            if (info == null || !info.ok || StringUtil.isEmpty(code)) {
                // 诊断里不带原始返回：friendlistinfo 回包里有本人邀请码，脱敏也别冒险
                Log.diagnosis("体育刷新邀请码", SesameSportsRpcCall.API_FRIEND_LIST,
                        info == null ? "无响应" : info.retCode,
                        "邀请码没拉到：" + brief(info), "",
                        "界面保持上次的码（没有就显示还没拉过）", false);
                SportsStore.markRefreshFailed(userId, ACTION_INVITE,
                        "邀请码没拉到（" + brief(info) + "），稍后再试");
                return;
            }
            SportsStore.setOwnInviteCode(userId, code);
            SportsStore.markRefreshDone(userId, ACTION_INVITE, "邀请码已更新", null);
        } catch (Throwable t) {
            SportsStore.markRefreshFailed(userId, ACTION_INVITE,
                    "拉邀请码时出错了（" + t.getClass().getSimpleName() + "）");
        }
    }

    // ═══════════════════════════ 帮遛对象预览 ═══════════════════════════

    /**
     * 添加帮遛对象前只预览（assistpopinfo 看昵称和这次的体力），不绑定。
     * 真正确认帮遛只在任务轮次按单选启用的那一位发生。data 里的邀请码
     * 只在调接口那一刻用，不进日志、不进状态文件（结果段只放昵称/体力/哈希 id）。
     */
    public static void previewAssist(String userId, String code) {
        SportsStore.markRefreshRunning(userId, ACTION_PREVIEW);
        try {
            String clean = code == null ? "" : code.trim();
            if (StringUtil.isEmpty(clean)) {
                SportsStore.markRefreshFailed(userId, ACTION_PREVIEW, "邀请码是空的");
                return;
            }
            String playState = playStateOf(SesameSportsRpcCall.playState());
            if ("INITIALIZE".equals(playState)) {
                // assistpopinfo 在未开通下回什么、会不会顺手建档没实包，这道拦截不撤；
                // 对象本身不用等开通，界面可以直接保存，名字开通后补认
                SportsStore.markRefreshFailed(userId, ACTION_PREVIEW,
                        "这个账号还没开通体育乐游记，预览先不调（怕接口顺手建档）。"
                                + "可以先直接保存邀请码，开通后点补认名字，或者任务轮次帮遛时自动认");
                return;
            }
            if (clean.equals(SportsStore.ownInviteCode(userId))) {
                SportsStore.markRefreshFailed(userId, ACTION_PREVIEW,
                        "这是你自己的邀请码，不能帮遛自己");
                return;
            }
            SesameSportsRpcCall.Result pop = SesameSportsRpcCall.assistPopInfo(clean);
            JSONObject body = pop == null ? null : pop.body();
            if (pop == null || !pop.ok || body == null) {
                Log.diagnosis("体育帮遛预览", SesameSportsRpcCall.API_ASSIST_POP,
                        pop == null ? "无响应" : pop.retCode,
                        "帮遛预览失败：" + brief(pop), "" /*回包可能回显邀请码，不进诊断*/,
                        "不添加这个对象，界面说清原因", false);
                SportsStore.markRefreshFailed(userId, ACTION_PREVIEW,
                        "没认出这个邀请码（" + brief(pop) + "），核对一下再试");
                return;
            }
            String nickname = firstText(body, "nickname", "nickName", "name", "userName");
            int points = (int) SportsStore.toLong(body.optString("points"), 0);
            if (StringUtil.isEmpty(nickname)) {
                Log.diagnosis("体育帮遛预览", SesameSportsRpcCall.API_ASSIST_POP, pop.retCode,
                        "预览回包里没读到昵称", "" /*回包可能回显邀请码，不进诊断*/, "预览没认出，用户仍可直接保存、之后补认", false);
                SportsStore.markRefreshFailed(userId, ACTION_PREVIEW,
                        "服务端回了，但没读到昵称。可以先直接保存，之后再补认名字");
                return;
            }
            JSONObject result = new JSONObject();
            result.put("nickname", nickname);
            result.put("points", points);
            result.put("targetId", SportsStore.AssistTarget.idOf(clean));
            SportsStore.markRefreshDone(userId, ACTION_PREVIEW,
                    "认出来了：「" + nickname + "」"
                            + (points > 0 ? "，这次帮遛好友体力+" + points : "，这次预览没有体力"),
                    result);
        } catch (Throwable t) {
            SportsStore.markRefreshFailed(userId, ACTION_PREVIEW,
                    "预览时出错了（" + t.getClass().getSimpleName() + "）");
        }
    }

    // ═══════════════════════════ 工具 ═══════════════════════════

    /** obtainPlayState 的 data 直接是状态字符串（实包），其余形态兜底读。与核心流程同一口径。 */
    private static String playStateOf(SesameSportsRpcCall.Result r) {
        if (r == null || !r.ok || r.body() == null) {
            return "";
        }
        JSONObject body = r.body();
        Object data = body.opt("data");
        if (data instanceof String) {
            return (String) data;
        }
        String s = body.optString("data");
        if (StringUtil.isEmpty(s)) {
            s = body.optString("playState");
        }
        return StringUtil.isEmpty(s) ? body.optString("state") : s;
    }

    private static String firstText(JSONObject o, String... keys) {
        for (String k : keys) {
            if (o != null && !StringUtil.isEmpty(o.optString(k))) {
                return o.optString(k);
            }
        }
        return "";
    }

    private static String brief(SesameSportsRpcCall.Result r) {
        return r == null ? "无响应，授权 token 可能不可用" : r.brief();
    }

    private static String raw(SesameSportsRpcCall.Result r) {
        return r == null ? "" : String.valueOf(r.data);
    }
}
