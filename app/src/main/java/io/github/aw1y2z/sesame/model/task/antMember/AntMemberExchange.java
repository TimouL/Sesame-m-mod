package io.github.aw1y2z.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.MemberBenefitPreviewState;
import io.github.aw1y2z.sesame.data.Model;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.MemberBenefitIdMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AntMemberExchange {

    private static final String TAG = AntMemberExchange.class.getSimpleName();

    /**
     * 兑换开关是否开着（仅决定秒杀排程/预热等过程行记不记：关着不记过程行；
     * 秒杀触发逻辑本身不在日志改造范围内，真实兑换的最终行照记不隐藏）。
     */
    private static boolean exchangeSwitchOnForLog() {
        try {
            AntMember member = Model.getModel(AntMember.class);
            return member != null && member.getMemberPointExchangeBenefit() != null
                    && member.getMemberPointExchangeBenefit().getValue();
        } catch (Throwable t) {
            return true;
        }
    }

    private static final int LOWER_POINT = 0;
    private static final int UPPER_POINT = 99999999;

    /* ==================== 动态全量拉库 ==================== */

    /** 天天兑宝贝专区（硬编码 deliveryId） */
    private static final String[] TTZ_DELIVERY_IDS = {
            "94000SR2025092914966006", "94000SR2025091714812006", "94000SR2025103015307004",
            "94000SR2025120515776001", "94000SR2025120515776002", "94000SR2025120515775004"
    };
    /** 热门商品硬编码 entityId（补全 queryShandieEntityList） */
    private static final String[] HOT_ENTITY_IDS = {
            "202510110476374689", "202411271113950678", "202503282068512481", "202506300100792704",
            "202509221475253538", "202511031493192643", "202504011766076720", "202511280684183793",
            "202504011912099770", "202504011027283348", "202511201305001884", "202511250514181097",
            "202509090310811271", "202510111659672001", "202511250394607737", "202503280143371402",
            "202512151094741302", "202511272065690214", "202511240789338173", "202512011252766616",
            "202402040038601137", "AMS2025010930059205", "AMS2024102534952789", "202412101362244986",
            "202508191632628208", "202508191118960837", "202508190493666634", "202508190199255438",
            "202508191995966892", "202508191969981774", "202510101997752285", "202510100708029984",
            "202510101512061411", "202510240428358329", "202509291033091128", "202407020171144796",
            "202509080777177741", "202510151693220726", "202503170091439407", "202509011173580856"
    };
    /** 详情补全硬编码 benefitId（querySingleBenefitDetail） */
    private static final String[] HOT_BENEFIT_IDS = {
            "202605131525470415", "202603091925734720", "202411271113950678", "202602040346754807",
            "202506300100792704", "202608190575855482", "202605190253221474", "202605140483303782"
    };
    /** 搜索频道补充关键词（searchMemberBenefit） */
    private static final String[] SEARCH_KEYWORDS = {
            "马克杯", "保温杯", "抽纸", "洗衣液", "洗洁精", "沐浴露",
            "洗发水", "数据线", "充电宝", "耳机", "雨伞", "咖啡", "零食", "视频会员"
    };

    /**
     * 动态全量拉取权益库并收录（幂等）。
     * 流程：导航分类 → 各专区/闪蝶 → 积分区间流 → 全积分兜底流 →
     * 天天兑宝贝专区 → 热门商品 → 详情补全 → 搜索频道补充。
     */
    /** @return true=拉库跑完且权益库已落盘；false=顶层异常（单个专区/搜索失败内部跳过不算失败） */
    public static boolean fetchDynamicBenefits() {
        try {
            String userId = UserIdMap.getCurrentUid();
            // 先载入已有库：新增数才算得准，落盘也不会把旧权益冲掉
            MemberBenefitIdMap.load(userId);
            Set<String> crawled = new LinkedHashSet<>();

            // 1) 导航分类：逐个爬取专区与闪蝶（deliveryIdList 是数组，非单值）
            JSONObject naviJo = new JSONObject(AntMemberRpcCall.queryNavigationWithFilter());
            JSONArray naviInfoList = naviJo.optJSONObject("data") != null
                    ? naviJo.getJSONObject("data").optJSONArray("naviInfoList")
                    : naviJo.optJSONArray("naviInfoList");
            if (naviInfoList != null && naviInfoList.length() > 0) {
                for (int i = 0; i < naviInfoList.length(); i++) {
                    JSONObject navi = naviInfoList.getJSONObject(i);
                    if (navi == null) {
                        continue;
                    }
                    String naviCode = navi.optString("naviCode", "");
                    JSONArray deliveryIdList = navi.optJSONArray("deliveryIdList");
                    JSONArray customFilters = navi.optJSONObject("filterConfig") != null
                            ? navi.getJSONObject("filterConfig").optJSONArray("customFilters") : null;

                    // 1.1 专区 + 闪蝶
                    if (deliveryIdList != null) {
                        for (int d = 0; d < deliveryIdList.length(); d++) {
                            String deliveryId = deliveryIdList.optString(d);
                            if (deliveryId.isEmpty() || !crawled.add(deliveryId)) {
                                continue;
                            }
                            int zoneAdded = 0;
                            try {
                                JSONObject zoneJo = new JSONObject(AntMemberRpcCall.queryDeliveryZoneDetail(deliveryId));
                                JSONArray briefs = zoneJo.optJSONArray("briefConfigInfos");
                                if (briefs != null) {
                                    int before = MemberBenefitIdMap.getMap().size();
                                    for (int b = 0; b < briefs.length(); b++) {
                                        parseAndAddBenefitObject(briefs.getJSONObject(b));
                                    }
                                    zoneAdded = MemberBenefitIdMap.getMap().size() - before;
                                }
                            } catch (Throwable t) {
                                Log.err(TAG, "权益拉库专区详情 err:", t);
                            }
                            int shandieAdded = crawlShandieZoneByDeliveryId(deliveryId, 5);
                            MemberLog.runtime("权益拉库专区收录" + (zoneAdded + shandieAdded) + "件");
                            TimeUtil.sleep(150L);
                        }
                    }

                    // 1.2 积分区间流（customFilters）
                    if (customFilters != null) {
                        for (int c = 0; c < customFilters.length(); c++) {
                            JSONObject filter = customFilters.optJSONObject(c);
                            if (filter == null) {
                                continue;
                            }
                            int pointMin = filter.optInt("pointMin", 0);
                            int pointMax = filter.optInt("pointMax", 0);
                            if (pointMax <= 0) {
                                pointMax = 99999999;
                            }
                            try {
                                JSONObject jo = new JSONObject(AntMemberRpcCall.queryIndexNaviBenefitFlowV2(
                                        naviCode, true, pointMin, pointMax, 1, 30));
                                JSONArray list = jo.optJSONArray("entityInfoList");
                                if (list != null) {
                                    for (int e = 0; e < list.length(); e++) {
                                        JSONObject entity = list.optJSONObject(e);
                                        if (entity != null) {
                                            parseAndAddBenefitObject(entity);
                                        }
                                    }
                                }
                            } catch (Throwable t) {
                                Log.err(TAG, "权益拉库积分区间流 err:", t);
                            }
                            TimeUtil.sleep(150L);
                        }
                    }

                    // 1.3 各分类全积分流（前 2 页）
                    for (int page = 1; page <= 2; page++) {
                        try {
                            JSONObject jo = new JSONObject(AntMemberRpcCall.queryIndexNaviBenefitFlowV2(
                                    naviCode, false, 0, 99999999, page, 30));
                            JSONArray list = jo.optJSONArray("entityInfoList");
                            if (list != null) {
                                for (int e = 0; e < list.length(); e++) {
                                    JSONObject entity = list.optJSONObject(e);
                                    if (entity != null) {
                                        parseAndAddBenefitObject(entity);
                                    }
                                }
                            }
                            if (jo.optInt("nextPageNum", 0) == 0) {
                                break;
                            }
                        } catch (Throwable t) {
                            Log.err(TAG, "权益拉库分类流 err:", t);
                        }
                        TimeUtil.sleep(150L);
                    }
                }
            } else {
                // 1') 兜底流（无导航时，翻页至无下一页，上限 5 页）
                int pageNum = 1;
                while (pageNum > 0 && pageNum <= 5) {
                    JSONObject jo = new JSONObject(AntMemberRpcCall.queryIndexNaviBenefitFlowV2(pageNum, 30));
                    if (!MemberLog.resultCodeOk(jo)) {
                        MemberLog.runtime("权益拉库兜底流第" + pageNum + "页失败："
                                + MemberLog.messageOf(jo));
                        MemberLog.diagnose("权益拉库兜底流", "queryIndexNaviBenefitFlowV2", jo,
                                "停止兜底流翻页", MemberLog.expectedBusiness(jo),
                                "page=" + pageNum);
                        break;
                    }
                    parseAndAddBenefit(jo.toString());
                    int next = jo.optInt("nextPageNum", 0);
                    int adNext = jo.optInt("nextAdPageNum", 0);
                    if (next > pageNum) {
                        pageNum = next;
                    } else if (adNext > pageNum) {
                        pageNum = adNext;
                    } else {
                        break;
                    }
                }
            }

            // 2) 天天兑宝贝专区（硬编码 deliveryId）
            for (String deliveryId : TTZ_DELIVERY_IDS) {
                try {
                    int added = crawlShandieZoneByDeliveryId(deliveryId, 5);
                    if (added > 0) {
                        MemberLog.runtime("权益拉库天天兑宝贝专区收录" + added + "件");
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "权益拉库天天兑专区 err:", t);
                }
                TimeUtil.sleep(120L);
            }

            // 3) 热门商品（硬编码 entityId）
            try {
                List<String> entityIds = new ArrayList<>(HOT_ENTITY_IDS.length);
                Collections.addAll(entityIds, HOT_ENTITY_IDS);
                JSONObject jo = new JSONObject(AntMemberRpcCall.queryShandieEntityList(null, entityIds, null, 1, 50));
                if (jo.optBoolean("success", false)) {
                    JSONArray benefits = jo.optJSONArray("benefits");
                    if (benefits != null) {
                        for (int i = 0; i < benefits.length(); i++) {
                            parseAndAddBenefitObject(benefits.getJSONObject(i));
                        }
                    }
                }
            } catch (Throwable t) {
                Log.err(TAG, "权益拉库热门商品 err:", t);
            }

            // 4) 详情补全（硬编码 benefitId）
            for (String benefitId : HOT_BENEFIT_IDS) {
                try {
                    JSONObject jo = new JSONObject(AntMemberRpcCall.querySingleBenefitDetail(benefitId));
                    if (jo.optBoolean("success", false)) {
                        JSONObject detail = jo.optJSONObject("benefitDetail");
                        if (detail != null) {
                            parseAndAddBenefitObject(detail);
                        }
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "权益拉库详情补全 err:", t);
                }
                TimeUtil.sleep(100L);
            }

            // 5) 详情补全：仅补 detail 缺失的权益（避免重复请求）
            int patched = 0;
            for (String benefitId : MemberBenefitIdMap.getMap().keySet()) {
                if (!MemberBenefitIdMap.getItemId(benefitId).isEmpty()) {
                    continue;
                }
                parseAndAddBenefit(AntMemberRpcCall.querySingleBenefitDetail(benefitId));
                patched++;
                if (patched > 50) {
                    break;
                }
            }

            // 6) 搜索频道补充（硬编码关键词）
            int searchAdded = 0;
            for (String keyword : SEARCH_KEYWORDS) {
                try {
                    JSONObject jo = new JSONObject(AntMemberRpcCall.searchMemberBenefit(keyword, 1, 20));
                    JSONArray list = jo.optJSONArray("entityInfoList");
                    if (list != null) {
                        for (int i = 0; i < list.length(); i++) {
                            JSONObject entity = list.optJSONObject(i);
                            if (entity != null) {
                                JSONObject benefitInfo = entity.optJSONObject("benefitInfo");
                                if (benefitInfo != null) {
                                    int before = MemberBenefitIdMap.getMap().size();
                                    parseAndAddBenefitObject(benefitInfo);
                                    searchAdded += MemberBenefitIdMap.getMap().size() - before;
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "权益拉库搜索补充 err:", t);
                }
                TimeUtil.sleep(120L);
            }
            if (searchAdded > 0) {
                MemberLog.runtime("权益拉库搜索频道补充收录" + searchAdded + "件");
            }

            boolean saved = MemberBenefitIdMap.save(userId);
            MemberLog.runtime("权益拉库完成，累计权益" + MemberBenefitIdMap.getMap().size() + "件");
            return saved;
        } catch (Throwable t) {
            Log.err(TAG, "权益拉库 err:", t);
            return false;
        }
    }

    /**
     * 爬取单个专区/闪蝶分类：queryShandieEntityList 翻页拉取（每页 50 条），不足一页即止。
     *
     * @return 新增收录数量
     */
    public static int crawlShandieZoneByDeliveryId(String deliveryId, int pages) {
        int added = 0;
        try {
            for (int page = 1; page <= pages; page++) {
                JSONObject jo = new JSONObject(AntMemberRpcCall.queryShandieEntityList(
                        Collections.singletonList(deliveryId), null, null, page, 50));
                if (!jo.optBoolean("success", false)) {
                    break;
                }
                JSONArray benefits = jo.optJSONArray("benefits");
                if (benefits == null || benefits.length() == 0) {
                    break;
                }
                int before = MemberBenefitIdMap.getMap().size();
                for (int i = 0; i < benefits.length(); i++) {
                    parseAndAddBenefitObject(benefits.getJSONObject(i));
                }
                added += MemberBenefitIdMap.getMap().size() - before;
                if (benefits.length() < 50) {
                    break;
                }
                TimeUtil.sleep(120L);
            }
        } catch (Throwable t) {
            Log.err(TAG, "权益拉库专区爬取 err:", t);
        }
        return added;
    }

    /**
     * 解析权益列表 JSON 并收录（递归收集 benefitInfo 节点）。
     * 名称 + 详情（itemId/strategyType/point/yuan/grabHour/pic）双表收录。
     */
    public static void parseAndAddBenefit(String raw) {
        try {
            if (raw == null || raw.isEmpty()) {
                return;
            }
            JSONObject root = new JSONObject(raw);
            if (!MemberLog.resultCodeOk(root)) {
                MemberLog.runtime("权益解析跳过：接口未确认成功（" + MemberLog.messageOf(root) + "）");
                return;
            }
            JSONObject data = root.optJSONObject("data");
            if (data != null) {
                collectBenefitFromObject(data);
            }
            collectBenefitFromObject(root);
        } catch (Throwable t) {
            Log.err(TAG, "权益解析 err:", t);
        }
    }

    /**
     * 收录单个权益对象（briefConfigInfos / benefits / benefitInfo / benefitDetail 等数组或节点元素）。
     * 单条对象通常无 resultCode，不能走 parseAndAddBenefit 的校验入口。
     */
    public static void parseAndAddBenefitObject(JSONObject obj) {
        try {
            if (obj == null) {
                return;
            }
            collectBenefitFromObject(obj);
        } catch (Throwable t) {
            Log.err(TAG, "权益对象解析 err:", t);
        }
    }

    private static void collectBenefitFromObject(JSONObject obj) {
        if (obj == null) {
            return;
        }
        // 对象本身就是单条权益（briefConfigInfos / benefits 数组元素）时直接收录
        if (obj.has("benefitId") && obj.has("name")) {
            addBenefitFromInfo(obj);
        }
        JSONArray entityInfoList = obj.optJSONArray("entityInfoList");
        if (entityInfoList != null) {
            for (int i = 0; i < entityInfoList.length(); i++) {
                JSONObject entity = entityInfoList.optJSONObject(i);
                if (entity == null) {
                    continue;
                }
                JSONObject benefitInfo = entity.optJSONObject("benefitInfo");
                if (benefitInfo == null) {
                    benefitInfo = entity;
                }
                addBenefitFromInfo(benefitInfo);
            }
        }
        // 其它可能承载列表的字段（导航/闪蝶/搜索结果）
        JSONArray benefitList = obj.optJSONArray("benefitList");
        if (benefitList != null) {
            for (int i = 0; i < benefitList.length(); i++) {
                JSONObject info = benefitList.optJSONObject(i);
                if (info != null) {
                    addBenefitFromInfo(info);
                }
            }
        }
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object v = obj.opt(key);
            if (v instanceof JSONArray && !"topIds".equals(key) && !"deliveryIdList".equals(key) && !"entityIdList".equals(key)) {
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) {
                    Object item = arr.opt(i);
                    if (item instanceof JSONObject) {
                        JSONObject inner = (JSONObject) item;
                        if (inner.has("benefitInfo") || (inner.has("benefitId") && inner.has("name"))) {
                            collectBenefitFromObject(inner);
                        }
                    }
                }
            } else if (v instanceof JSONObject) {
                JSONObject inner = (JSONObject) v;
                if (inner.has("benefitInfo") || (inner.has("benefitId") && inner.has("name"))) {
                    collectBenefitFromObject(inner);
                }
            }
        }
    }

    private static void addBenefitFromInfo(JSONObject benefitInfo) {
        try {
            String benefitId = benefitInfo.optString("benefitId");
            if (benefitId.isEmpty()) {
                return;
            }
            String name = benefitInfo.optString("name");
            if (name.isEmpty()) {
                name = benefitInfo.optString("displayName");
            }
            String itemId = benefitInfo.optString("itemId");
            JSONObject price = benefitInfo.optJSONObject("pricePresentation");
            String strategyType = "";
            String point = "";
            String yuan = "";
            String grabHour = "-1";
            if (price != null) {
                strategyType = price.optString("strategyType");
                point = String.valueOf(price.optInt("point", 0));
                yuan = price.optString("yuan", "");
                if (price.has("grabHour")) {
                    grabHour = String.valueOf(price.optInt("grabHour", -1));
                }
            }
            // 价格兜底：pointPriceForDisplay / purePointForDisplay / 顶层 point/yuan
            if (point.isEmpty() || "0".equals(point)) {
                JSONObject pfd = benefitInfo.optJSONObject("pointPriceForDisplay");
                if (pfd != null) {
                    point = String.valueOf(pfd.optInt("minPoint", 0));
                    if (yuan.isEmpty()) {
                        yuan = pfd.optString("minAmount", "");
                    }
                }
            }
            if (point.isEmpty() || "0".equals(point)) {
                JSONObject ppd = benefitInfo.optJSONObject("purePointForDisplay");
                if (ppd != null) {
                    JSONObject primary = ppd.optJSONObject("primary");
                    if (primary != null) {
                        point = String.valueOf(primary.optInt("minPoint", 0));
                    }
                }
            }
            if (point.isEmpty() || "0".equals(point)) {
                point = String.valueOf(benefitInfo.optInt("point", 0));
            }
            if (yuan.isEmpty()) {
                yuan = benefitInfo.optString("yuan", benefitInfo.optString("cash", benefitInfo.optString("price", "")));
            }
            // 开抢时间读商品顶层 nextExchangeStartTime 完整时间戳，不读 pricePresentation.grabHour（408件全-1）
            String nextExchangeStartTime = String.valueOf(benefitInfo.optLong("nextExchangeStartTime", 0));
            // 库存真实字段 reserve（2026-12-15 实包：reserve=0 即无库存），供分类 grid「只看有货」
            String reserve = benefitInfo.has("reserve")
                    ? String.valueOf(benefitInfo.optInt("reserve", 0)) : "";
            MemberBenefitIdMap.addBenefitDetail(benefitId, name, itemId, strategyType, point, yuan, grabHour, extractPicUrl(benefitInfo), nextExchangeStartTime, reserve);
        } catch (Throwable t) {
            Log.err(TAG, "权益收录 err:", t);
        }
    }

    /** 兼容解析商品图片 URL：多个候选字段，取第一个非空。 */
    private static String extractPicUrl(JSONObject obj) {
        if (obj == null) {
            return "";
        }
        // 真实 RPC 响应图片字段：picUrls.coverUrlList[0] / picUrls.iconUrl（已由抓包明文确认）
        JSONObject picUrls = obj.optJSONObject("picUrls");
        if (picUrls != null) {
            JSONArray coverList = picUrls.optJSONArray("coverUrlList");
            if (coverList != null && coverList.length() > 0) {
                String v = coverList.optString(0, "");
                if (!v.isEmpty()) {
                    return normalizePicUrl(v);
                }
            }
            String icon = picUrls.optString("iconUrl", "");
            if (!icon.isEmpty() && !"null".equalsIgnoreCase(icon)) {
                return normalizePicUrl(icon);
            }
        }
        String[] candidates = {"picUrl", "imageUrl", "iconUrl", "logoUrl", "imgUrl", "mainPic", "cover", "headPic", "bannerUrl", "pictureUrl", "img", "thumb"};
        for (String c : candidates) {
            String v = obj.optString(c, "");
            if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) {
                return normalizePicUrl(v);
            }
        }
        // 嵌套对象内再找一轮
        String[] subKeys = {"imageInfo", "picInfo", "icon", "logo", "cover", "imgInfo"};
        for (String sk : subKeys) {
            JSONObject sub = obj.optJSONObject(sk);
            if (sub != null) {
                String v = extractPicUrl(sub);
                if (!v.isEmpty()) {
                    return v;
                }
            }
        }
        return "";
    }

    /** 补齐相对协议：//xxx -> https://xxx */
    private static String normalizePicUrl(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        if (url.startsWith("//")) {
            return "https:" + url;
        }
        return url;
    }

    /* ==================== 批量弹窗实时预览 ==================== */

    /**
     * 批量提交弹窗打开时宿主刷新（2026-12-15 定稿）：真实积分余额 + 所选商品逐件
     * querySingleBenefitDetail 最新价格/库存/开抢时间，回写预览状态文件供弹窗轮询。
     * 响应里查不到该商品记 found=false（疑似下架）；响应本身拿不到记 unknown，
     * 不误判下架。库存字段服务端未证实固定名，只认响应里真实出现的库存类字段，
     * 没有就记 -1 未知（未知库存正常尝试），不编造数字。
     */
    public static void refreshBatchPreview(List<String> benefitIds) {
        String userId = UserIdMap.getCurrentUid();
        if (userId == null || benefitIds == null || benefitIds.isEmpty()) {
            return;
        }
        MemberBenefitPreviewState.markRunning(userId);
        try {
            MemberBenefitIdMap.load(userId);
            reconcilePendingOrders(true);
            int pointBalance = queryPointBalance();
            JSONObject items = new JSONObject();
            for (String benefitId : benefitIds) {
                if (benefitId == null || benefitId.isEmpty() || items.has(benefitId)) {
                    continue;
                }
                JSONObject entry = new JSONObject();
                entry.put("found", false);
                entry.put("unknown", true);
                entry.put("point", -1);
                entry.put("yuan", "");
                entry.put("grab", 0L);
                entry.put("stock", -1);
                try {
                    String raw = AntMemberRpcCall.querySingleBenefitDetail(benefitId);
                    if (raw != null && !raw.trim().isEmpty()) {
                        JSONObject root = new JSONObject(raw);
                        JSONObject node = findBenefitNode(root, benefitId);
                        if (node != null) {
                            // 最新详情同步进权益库，弹窗与后续兑换读同一份
                            parseAndAddBenefitObject(node);
                            entry.put("found", true);
                            entry.put("unknown", false);
                            entry.put("name", MemberBenefitIdMap.getRealName(benefitId));
                            int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
                            entry.put("point", point > 0 ? point : -1);
                            entry.put("yuan", MemberBenefitIdMap.getYuan(benefitId));
                            entry.put("grab", grabTime(benefitId));
                            entry.put("stock", extractStock(node));
                        } else if (root.optBoolean("success", false)
                                || MemberLog.resultCodeOk(root)) {
                            // 接口正常返回却没有这件商品：疑似下架
                            entry.put("found", false);
                            entry.put("unknown", false);
                        }
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "批量预览单件刷新 err:", t);
                }
                items.put(benefitId, entry);
                TimeUtil.sleep(120L);
            }
            MemberBenefitIdMap.save(userId);
            MemberBenefitPreviewState.markDone(userId, pointBalance, items);
            MemberLog.runtime("批量预览刷新完成，余额=" + pointBalance + "，商品=" + items.length() + "件");
        } catch (Throwable t) {
            Log.err(TAG, "批量预览刷新 err:", t);
            MemberBenefitPreviewState.markFailed(userId, "刷新失败，以服务端为准");
        }
    }

    /** 在详情响应里递归找 benefitId 命中的商品节点；找不到返回 null */
    private static JSONObject findBenefitNode(JSONObject obj, String benefitId) {
        if (obj == null) {
            return null;
        }
        if (benefitId.equals(obj.optString("benefitId")) && obj.has("name")) {
            return obj;
        }
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            Object v = obj.opt(keys.next());
            if (v instanceof JSONObject) {
                JSONObject hit = findBenefitNode((JSONObject) v, benefitId);
                if (hit != null) return hit;
            } else if (v instanceof JSONArray) {
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject inner = arr.optJSONObject(i);
                    if (inner != null) {
                        JSONObject hit = findBenefitNode(inner, benefitId);
                        if (hit != null) return hit;
                    }
                }
            }
        }
        return null;
    }

    /** 库存只认响应里真实出现的库存类数值字段；都没有返回 -1 未知 */
    private static int extractStock(JSONObject obj) {
        if (obj == null) {
            return -1;
        }
        String[] stockKeys = {"reserve", "stock", "stockNum", "stockCount", "inventory", "remainStock",
                "remainingStock", "availableStock", "leftStock", "remainNum", "leftNum"};
        for (String key : stockKeys) {
            if (obj.has(key)) {
                int v = obj.optInt(key, -1);
                if (v >= 0) return v;
            }
        }
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            Object v = obj.opt(keys.next());
            if (v instanceof JSONObject) {
                int hit = extractStock((JSONObject) v);
                if (hit >= 0) return hit;
            }
        }
        return -1;
    }

    /* ==================== 兑换主流程 ==================== */

    /**
     * 查询当前可用积分；失败返回 -1。
     */
    public static int queryPointBalance() {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.queryMemberInfo());
            if (!MemberLog.resultCodeOk(jo)) {
                MemberLog.runtime("积分余额查询失败：" + MemberLog.messageOf(jo));
                MemberLog.diagnose("积分余额查询", "queryMemberInfo", jo,
                        "余额记未知，兑换待处理不硬兑", MemberLog.expectedBusiness(jo), "");
                return -1;
            }
            // 兼容两种响应结构：优先 data 子对象，其次顶层（SJ 版为顶层 pointBalance）
            JSONObject data = jo.optJSONObject("data");
            if (data != null && data.has("pointBalance")) {
                return data.optInt("pointBalance", -1);
            }
            return jo.optInt("pointBalance", -1);
        } catch (Throwable t) {
            Log.err(TAG, "积分余额查询 err:", t);
            return -1;
        }
    }


    /* ==================== 兑换订单节点（2026-12-15 实包闭环） ==================== */

    /** 订单列表一行：混合待付只认 benefitId + outBizNo/lmOrderId + payStatus。 */
    private static final class OrderNode {
        String benefitId = "";
        String benefitName = "";
        String bizType = "";
        String payStatus = "";
        String status = "";
        String outBizNo = "";
        String lmOrderId = "";
        int point;
        boolean needCash;
        long orderAt;
    }

    private static final Object ORDER_LOCK = new Object();
    private static List<OrderNode> cachedOrders;
    private static long cachedOrdersAt;
    private static String cachedOrdersUid;
    /** 拉收银台后订单最长等待建单窗口：官方付款超时 15 分钟，留 5 分钟余量。 */
    private static final long PENDING_ORDER_WINDOW_MS = 20L * 60L * 1000L;

    private static String maskOrderId(String id) {
        if (id == null || id.length() <= 4) return id == null ? "" : id;
        return "***" + id.substring(id.length() - 4);
    }

    private static long parseOrderTime(JSONObject o) {
        String[] keys = {"gmtBizDt", "gmtCreate", "createTime", "orderTime", "gmtModified"};
        for (String key : keys) {
            Object v = o.opt(key);
            if (v instanceof Number) {
                long n = ((Number) v).longValue();
                if (n > 0) return n < 100000000000L ? n * 1000L : n;
            } else if (v != null) {
                String s = String.valueOf(v).trim();
                if (s.matches("\\d{10,13}")) {
                    long n = Long.parseLong(s);
                    return n < 100000000000L ? n * 1000L : n;
                }
                String[] patterns = {"yyyy-MM-dd HH:mm:ss", "yyyy/MM/dd HH:mm:ss",
                        "yyyy-MM-dd HH:mm", "yyyy/MM/dd HH:mm"};
                for (String pattern : patterns) {
                    try {
                        return new java.text.SimpleDateFormat(pattern, java.util.Locale.CHINA)
                                .parse(s).getTime();
                    } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
                }
            }
        }
        return 0L;
    }

    private static void collectOrderNodes(Object node, List<OrderNode> out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONArray list = o.optJSONArray("orderList");
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    OrderNode n = new OrderNode();
                    n.benefitId = item.optString("benefitId", "");
                    n.benefitName = item.optString("benefitName", "");
                    n.bizType = item.optString("bizType", "");
                    n.payStatus = item.optString("payStatus", "");
                    n.status = item.optString("status", "");
                    n.outBizNo = item.optString("outBizNo", "");
                    n.lmOrderId = item.optString("lmOrderId", "");
                    JSONObject ext = item.optJSONObject("extInfo");
                    if (n.outBizNo.isEmpty() && ext != null) {
                        n.outBizNo = ext.optString("aliyunOutBizNo", ext.optString("outBizNo", ""));
                    }
                    if (n.lmOrderId.isEmpty() && ext != null) {
                        n.lmOrderId = ext.optString("aliyunLmOrderId", ext.optString("lmOrderId", ""));
                    }
                    n.point = Math.abs(item.optInt("point", 0));
                    n.needCash = item.optBoolean("needCash", false);
                    n.orderAt = parseOrderTime(item);
                    out.add(n);
                }
            }
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) collectOrderNodes(o.opt(keys.next()), out);
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) collectOrderNodes(arr.opt(i), out);
        }
    }

    /** 拉订单列表；失败返回 null（未知），绝不把查询失败当成没有待付订单。 */
    private static List<OrderNode> fetchOrderNodes(boolean force) {
        String uid = UserIdMap.getCurrentUid();
        synchronized (ORDER_LOCK) {
            long now = System.currentTimeMillis();
            if (!force && cachedOrders != null && uid != null && uid.equals(cachedOrdersUid)
                    && now - cachedOrdersAt < 20000L) {
                return cachedOrders;
            }
            try {
                String raw = AntMemberRpcCall.listItemOrder(50);
                if (raw == null || raw.trim().isEmpty()) return null;
                JSONObject root = new JSONObject(raw);
                List<OrderNode> out = new ArrayList<>();
                collectOrderNodes(root, out);
                boolean ok = root.optBoolean("success", false)
                        || "100".equals(root.optString("resultCode", ""))
                        || "200".equals(root.optString("resultCode", ""))
                        || "SUCCESS".equalsIgnoreCase(root.optString("resultCode", ""))
                        || raw.contains("\"orderList\"");
                if (!ok) {
                    MemberLog.runtime("兑换订单列表查询未成功，待付状态保持未知不重拉："
                            + MemberLog.messageOf(root));
                    MemberLog.diagnose("兑换订单列表查询", "listItemOrder", root,
                            "待付状态保持未知，不重拉收银台",
                            MemberLog.expectedBusiness(root), "");
                    return null;
                }
                cachedOrders = out;
                cachedOrdersAt = now;
                cachedOrdersUid = uid;
                return out;
            } catch (Throwable t) {
                Log.err(TAG, "兑换订单列表查询 err:", t);
                return null;
            }
        }
    }

    private static OrderNode matchPendingOrder(List<OrderNode> orders, String benefitId,
                                               long pendingSince) {
        String storedOut = WishPool.pendingOrderId(benefitId);
        String storedLm = WishPool.pendingLmOrderId(benefitId);
        OrderNode best = null;
        for (OrderNode n : orders) {
            boolean idMatch = (!storedOut.isEmpty() && storedOut.equals(n.outBizNo))
                    || (!storedLm.isEmpty() && storedLm.equals(n.lmOrderId));
            if (idMatch) return n;
            if (!benefitId.equals(n.benefitId) || !n.needCash) continue;
            // 未绑定订单号时，只认拉收银台时间附近新建的单，防拿历史单顶替
            if (pendingSince > 0 && n.orderAt > 0
                    && n.orderAt < pendingSince - 5L * 60L * 1000L) continue;
            if (best == null || "WAIT_PAY".equals(n.payStatus)
                    || n.orderAt > best.orderAt) {
                best = n;
            }
        }
        return best;
    }

    private static String findStringRecursive(Object node, String... keys) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            for (String key : keys) {
                String v = o.optString(key, "");
                if (!v.isEmpty()) return v;
            }
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String v = findStringRecursive(o.opt(it.next()), keys);
                if (!v.isEmpty()) return v;
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String v = findStringRecursive(arr.opt(i), keys);
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    /** 单订单详情状态；查不到返回空（未知），不猜付款/关闭。 */
    private static String queryOrderDetailStatus(String benefitId, String bizType, String outBizNo) {
        if (outBizNo == null || outBizNo.isEmpty()) return "";
        try {
            String raw = AntMemberRpcCall.querySingleExchangeOrderDetail(benefitId, bizType, outBizNo);
            if (raw == null || raw.trim().isEmpty()) return "";
            JSONObject root = new JSONObject(raw);
            String status = findStringRecursive(root, "orderStatus", "payStatus", "status");
            MemberLog.runtime("兑换订单详情订单" + maskOrderId(outBizNo)
                    + "状态" + (status == null || status.isEmpty() ? "未知" : status));
            return status == null ? "" : status;
        } catch (Throwable t) {
            Log.err(TAG, "兑换订单详情查询 err:", t);
            return "";
        }
    }

    private static final class PointRecordScan {
        boolean known;
        boolean refund;
        boolean expenditure;
    }

    private static void collectPointRecords(Object node, String benefitId, String outBizNo,
                                            int point, long since, PointRecordScan scan) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            if (o.has("point") && (o.has("outBizNo") || o.has("benefitId"))) {
                int signed = 0;
                try {
                    signed = Integer.parseInt(o.optString("point", "0").trim());
                } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
                String recOut = o.optString("outBizNo", "");
                String recBenefit = o.optString("benefitId", "");
                long at = parseOrderTime(o);
                boolean timeOk = since <= 0 || at == 0 || at >= since - 10L * 60L * 1000L;
                boolean exactOrder = !outBizNo.isEmpty() && outBizNo.equals(recOut);
                boolean sameBenefit = benefitId.equals(recBenefit)
                        && (point <= 0 || Math.abs(signed) == point);
                if (timeOk && signed > 0 && (exactOrder || (outBizNo.isEmpty() && sameBenefit))) {
                    scan.refund = true;
                }
                if (timeOk && signed < 0 && (exactOrder || sameBenefit)) {
                    scan.expenditure = true;
                }
            }
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                collectPointRecords(o.opt(keys.next()), benefitId, outBizNo, point, since, scan);
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                collectPointRecords(arr.opt(i), benefitId, outBizNo, point, since, scan);
            }
        }
    }

    private static PointRecordScan scanPointRecords(String benefitId, String outBizNo,
                                                    int point, long since) {
        PointRecordScan scan = new PointRecordScan();
        try {
            String raw = AntMemberRpcCall.queryPointRecordV2(50);
            if (raw == null || raw.trim().isEmpty()) return scan;
            JSONObject root = new JSONObject(raw);
            scan.known = root.optBoolean("success", false)
                    || "100".equals(root.optString("resultCode", ""))
                    || "200".equals(root.optString("resultCode", ""))
                    || raw.contains("\"details\"") || raw.contains("\"summaries\"");
            if (scan.known) collectPointRecords(root, benefitId, outBizNo, point, since, scan);
        } catch (Throwable t) {
            Log.err(TAG, "积分流水扫描 err:", t);
        }
        return scan;
    }

    private static void finishPaidPending(String benefitId, String name, OrderNode order) {
        Status.memberPointExchangeBenefitToday(benefitId);
        WishPool.clearPending(benefitId);
        String mode = "once";
        JSONArray items = WishPool.items();
        for (int i = 0; i < items.length(); i++) {
            JSONObject e = items.optJSONObject(i);
            if (e != null && benefitId.equals(e.optString("benefitId"))) {
                mode = e.optString("mode", "once");
                break;
            }
        }
        if ("once".equals(mode)) {
            WishPool.remove(benefitId);
        } else {
            WishPool.setState(benefitId, "今日已完成（混合支付已付款）");
        }
        String text = "会员兑换[" + name + "] 完成：混合支付已付款，订单"
                + maskOrderId(order == null ? "" : order.outBizNo);
        MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                Log.Bucket.SUCCESS, "混合支付已付款，订单"
                        + maskOrderId(order == null ? "" : order.outBizNo));
        NotificationUtil.notifyReward(text, "");
    }

    private static void finishClosedPending(String benefitId, String name, boolean refunded) {
        WishPool.clearPending(benefitId);
        String state = refunded ? "待付订单已关闭，积分已退回，可重试"
                : "待付订单已关闭，可重试";
        WishPool.setState(benefitId, state);
        MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                Log.Bucket.PENDING, state);
    }

    /**
     * 混合待付对账节点：每轮兑换前先拉订单列表。
     * WAIT_PAY=等付款/超时不重拉；已付款=完成；退回流水=关闭可重试；
     * 查询失败或状态含糊=保持待付，绝不隔天盲目重拉收银台。
     */
    static java.util.Set<String> reconcilePendingOrders(boolean force) {
        java.util.Set<String> completed = new java.util.HashSet<>();
        JSONArray items = WishPool.items();
        boolean hasPending = false;
        for (int i = 0; i < items.length(); i++) {
            JSONObject e = items.optJSONObject(i);
            if (e != null && e.optLong("pendingSince", 0L) > 0) hasPending = true;
        }
        if (!hasPending) return completed;
        List<OrderNode> orders = fetchOrderNodes(force);
        if (orders == null) return completed;
        // 对账中可能移除已付款件，先快照池条目
        List<JSONObject> snapshot = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject e = items.optJSONObject(i);
            if (e != null && e.optLong("pendingSince", 0L) > 0) snapshot.add(e);
        }
        for (JSONObject e : snapshot) {
            String benefitId = e.optString("benefitId");
            String name = e.optString("name", benefitId);
            long pendingSince = WishPool.pendingSince(benefitId);
            if (pendingSince <= 0) continue;
            int point = WishPool.pendingPoint(benefitId);
            OrderNode order = matchPendingOrder(orders, benefitId, pendingSince);
            if (order != null && "WAIT_PAY".equals(order.payStatus)) {
                WishPool.bindPendingOrder(benefitId, order.outBizNo, order.lmOrderId,
                        order.payStatus, order.orderAt, order.point);
                WishPool.setState(benefitId, "待付款（订单" + maskOrderId(order.outBizNo)
                        + "，等付款或超时，不重拉）");
                MemberLog.runtime("会员兑换[" + name + "]待付款订单"
                        + maskOrderId(order.outBizNo) + "，不重拉收银台");
                continue;
            }
            String outBizNo = order != null && !order.outBizNo.isEmpty()
                    ? order.outBizNo : WishPool.pendingOrderId(benefitId);
            if (order != null) {
                WishPool.bindPendingOrder(benefitId, order.outBizNo, order.lmOrderId,
                        order.payStatus, order.orderAt, order.point);
            }
            PointRecordScan scan = scanPointRecords(benefitId, outBizNo,
                    point > 0 ? point : (order == null ? 0 : order.point), pendingSince);
            if (scan.refund) {
                finishClosedPending(benefitId, name, true);
                continue;
            }
            String detailStatus = queryOrderDetailStatus(benefitId,
                    order == null ? "ALIYUN" : order.bizType, outBizNo);
            String upper = detailStatus.toUpperCase(java.util.Locale.ROOT);
            String payUpper = order == null ? "" : order.payStatus.toUpperCase(java.util.Locale.ROOT);
            if ("SUCCESS".equals(upper) || "PAID".equals(upper) || "PAY_SUCCESS".equals(upper)
                    || "PAID".equals(payUpper) || "PAY_SUCCESS".equals(payUpper)
                    || "SUCCESS".equals(payUpper)) {
                finishPaidPending(benefitId, name, order);
                completed.add(benefitId);
                continue;
            }
            if (upper.contains("CLOSE") || upper.contains("CANCEL") || upper.contains("FAIL")
                    || upper.contains("EXPIRE") || upper.contains("TIMEOUT")
                    || payUpper.contains("CLOSE") || payUpper.contains("CANCEL")
                    || payUpper.contains("FAIL") || payUpper.contains("EXPIRE")) {
                finishClosedPending(benefitId, name, false);
                continue;
            }
            if (order != null && order.payStatus.isEmpty() && "S".equals(order.status)
                    && scan.known && System.currentTimeMillis() - pendingSince > PENDING_ORDER_WINDOW_MS) {
                // 历史已完成单同形态（payStatus 空、status=S），且无退回流水：按已付款完成
                finishPaidPending(benefitId, name, order);
                completed.add(benefitId);
                continue;
            }
            if (order == null && outBizNo.isEmpty()
                    && System.currentTimeMillis() - pendingSince > PENDING_ORDER_WINDOW_MS
                    && scan.known && !scan.expenditure) {
                // 超过建单/付款窗口仍无订单、无扣分流水：用户未确认下单，清意图可重试
                finishClosedPending(benefitId, name, false);
                continue;
            }
            WishPool.setState(benefitId, "待付状态确认中（订单"
                    + maskOrderId(outBizNo) + "，不重拉）");
            MemberLog.runtime("会员兑换[" + name + "]待付状态未确认，保留待付不重拉");
        }
        return completed;
    }

    /** 兑换前查同商品已有待付款单（手动下单也认），有则绑定节点不重复下单。 */
    private static OrderNode findWaitPayOrder(String benefitId, boolean force) {
        List<OrderNode> orders = fetchOrderNodes(force);
        if (orders == null) return null;
        OrderNode best = null;
        for (OrderNode n : orders) {
            if (benefitId.equals(n.benefitId) && n.needCash && "WAIT_PAY".equals(n.payStatus)) {
                if (best == null || n.orderAt > best.orderAt) best = n;
            }
        }
        return best;
    }

    private static ExchangeResult pendingResult(String benefitId, String name, int point,
                                                String message) {
        boolean orderBound = !WishPool.pendingOrderId(benefitId).isEmpty()
                || !WishPool.pendingLmOrderId(benefitId).isEmpty();
        int reserve = WishPool.pendingPoint(benefitId);
        if (reserve <= 0) reserve = point;
        // 已建单时积分已扣，余额已反映，不再预留重复扣；未建单意图才预留
        return new ExchangeResult(ExchangeKind.MIXED_PENDING, orderBound ? 0 : -reserve,
                benefitId, name, point, message);
    }

    /* ==================== 兑换结果与失败分类（2026-12-15 会员P0） ==================== */

    /** 单件兑换结果分类：决定停全池/今日完成/跳过/保留/重试，调用方不得只看消耗积分猜。 */
    public enum ExchangeKind {
        SUCCESS, MIXED_PENDING, INSUFFICIENT, PRICE_UNKNOWN,
        /** 风控：停全池，本轮不再碰任何一件，今日不再自动试（强制执行除外） */
        RISK,
        /** 达上限/今日已兑换：记今日完成，留在池里明天再看 */
        LIMIT_TODAY,
        /** 无库存：跳过本件，继续后面的 */
        NO_STOCK,
        /** 疑似下架：保留在池里提示，绝不自动移除，继续后面的 */
        DELISTED,
        /** 拥堵/繁忙：有限重试后仍失败，留池下轮 */
        CONGESTED,
        OTHER
    }

    public static final class ExchangeResult {
        public final ExchangeKind kind;
        /** 成功为正数消耗；混合待付为负数预留（调用方必须扣减可用积分）；未兑换为 0 */
        public final int consumed;
        public final String benefitId;
        public final String name;
        public final int point;
        public final String message;

        ExchangeResult(ExchangeKind kind, int consumed, String benefitId, String name, int point, String message) {
            this.kind = kind;
            this.consumed = consumed;
            this.benefitId = benefitId == null ? "" : benefitId;
            this.name = name == null ? "" : name;
            this.point = point;
            this.message = message == null ? "" : message;
        }

        static ExchangeResult of(ExchangeKind kind, String benefitId, String name, int point, String message) {
            return new ExchangeResult(kind, 0, benefitId, name, point, message);
        }

        /** 本轮可用积分扣减：成功扣消耗、混合待付扣预留（负数），两者都让可用变少 */
        public int applyToBalance(int balance) {
            return balance - Math.abs(consumed);
        }
    }

    /** 风控停池当日标记：命中后自动处理整池停手，强制执行（用户明确点）才可再试 */
    static final String FLAG_RISK_STOP = "MemberTask::wishPoolRiskStop";

    /** 一轮只拉一件收银台：轮次上下文（许愿池/批量/秒杀各自一轮，嵌套只算最外层） */
    private static final ThreadLocal<Integer> ROUND_DEPTH = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> CASHIER_LAUNCHED = new ThreadLocal<>();

    static void beginExchangeRound() {
        Integer d = ROUND_DEPTH.get();
        int depth = d == null ? 1 : d + 1;
        ROUND_DEPTH.set(depth);
        if (depth == 1) {
            CASHIER_LAUNCHED.set(false);
        }
    }

    static void endExchangeRound() {
        Integer d = ROUND_DEPTH.get();
        int depth = d == null ? 0 : d - 1;
        if (depth <= 0) {
            ROUND_DEPTH.remove();
            CASHIER_LAUNCHED.remove();
        } else {
            ROUND_DEPTH.set(depth);
        }
    }

    private static boolean cashierAlreadyLaunchedThisRound() {
        return Boolean.TRUE.equals(CASHIER_LAUNCHED.get());
    }

    private static void markCashierLaunchedThisRound() {
        if (ROUND_DEPTH.get() != null) {
            CASHIER_LAUNCHED.set(true);
        }
    }

    static boolean isSameDay(long millis) {
        if (millis <= 0) return false;
        Calendar a = Calendar.getInstance();
        a.setTimeInMillis(millis);
        Calendar b = Calendar.getInstance();
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    /**
     * 失败分类只认服务端真实码与文案：1009/CAPTCHA_BLOCK 与既有风控口径一致；
     * 其余按文案关键词分。认不出的归 OTHER 留池，不编造原因、不自动移除。
     */
    static ExchangeKind classifyFailure(String code, String text) {
        String c = code == null ? "" : code.trim();
        String t = text == null ? "" : text;
        if ("1009".equals(c) || "CAPTCHA_BLOCK".equals(c)
                || t.contains("风控") || t.contains("安全验证") || t.contains("验证码")
                || t.contains("风险") || t.contains("账号异常") || t.contains("操作频繁")
                || t.contains("请求频繁") || t.contains("人气太旺")) {
            return ExchangeKind.RISK;
        }
        if (t.contains("积分不足") || t.contains("积分不够") || t.contains("余额不足")) {
            return ExchangeKind.INSUFFICIENT;
        }
        if (t.contains("达到上限") || t.contains("已达上限") || t.contains("兑换上限")
                || t.contains("每日上限") || t.contains("限购") || t.contains("今日已兑换")
                || t.contains("今天已兑换") || t.contains("已兑换过") || t.contains("次数已用完")
                || t.contains("今日已领取") || t.contains("已领取过")) {
            return ExchangeKind.LIMIT_TODAY;
        }
        if (t.contains("库存不足") || t.contains("无库存") || t.contains("已售罄")
                || t.contains("售罄") || t.contains("已抢光") || t.contains("抢光")
                || t.contains("没货") || t.contains("无货") || t.contains("库存为0")) {
            return ExchangeKind.NO_STOCK;
        }
        if (t.contains("下架") || t.contains("不存在") || t.contains("已结束")
                || t.contains("活动结束") || t.contains("已失效") || t.contains("已过期")) {
            return ExchangeKind.DELISTED;
        }
        if ("102".equals(c) || t.contains("繁忙") || t.contains("拥堵")
                || t.contains("稍后再试") || t.contains("系统异常") || t.contains("服务异常")
                || t.contains("网络异常") || t.contains("太火爆")) {
            return ExchangeKind.CONGESTED;
        }
        return ExchangeKind.OTHER;
    }

    /** 失败文案汇总：各接口字段不统一，全扫一遍再分类 */
    private static String failureText(JSONObject jo) {
        StringBuilder sb = new StringBuilder();
        for (String f : new String[]{"desc", "resultDesc", "resultView", "memo",
                "errorMsg", "errorMessage", "resultMsg", "sub_msg"}) {
            String v = jo.optString(f, "").trim();
            if (!v.isEmpty()) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(v);
            }
        }
        return sb.toString();
    }

    private static String resultCodeOf(JSONObject jo) {
        for (String f : new String[]{"resultCode", "code", "errorCode", "sub_code"}) {
            if (jo.has(f) && !jo.isNull(f)) {
                String v = String.valueOf(jo.opt(f)).trim();
                if (!v.isEmpty() && !"null".equals(v)) return v;
            }
        }
        return "";
    }

    /**
     * 兑换用户在列表中勾选的权益（按 benefitId）。
     *
     * @param selectedIds     勾选集合
     * @param executeInterval 每次兑换间隔（毫秒）
     */
    public static void exchangeSelected(Set<String> selectedIds, int executeInterval) {
        try {
            if (selectedIds == null || selectedIds.isEmpty()) {
                MemberLog.runtime("已选兑换列表为空，跳过");
                return;
            }
            java.util.Set<String> paidCompleted = reconcilePendingOrders(false);
            int pointBalance = queryPointBalance();
            if (pointBalance < 0) {
                MemberLog.exchangeNotice("已选兑换待处理：积分余额未知");
                return;
            }
            int reserved = reservedPoints(null, true);
            if (reserved > 0) {
                MemberLog.runtime("已选兑换预留积分" + reserved + "分（秒杀/待付），可用"
                        + Math.max(0, pointBalance - reserved) + "分");
                pointBalance = Math.max(0, pointBalance - reserved);
            }
            beginExchangeRound();
            try {
            for (String benefitId : selectedIds) {
                if (benefitId == null || benefitId.isEmpty() || paidCompleted.contains(benefitId)) {
                    continue;
                }
                // 强制执行跳过当日已兑换记录（服务端限购仍由回包判定）；定时/普通执行照旧防重复
                if (!io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                        && !Status.canMemberPointExchangeBenefitToday(benefitId)) {
                    continue;
                }
                String name = MemberBenefitIdMap.getRealName(benefitId);
                if (name == null || name.isEmpty()) {
                    name = benefitId;
                }
                if (WishPool.pendingSince(benefitId) > 0) {
                    WishPool.setState(benefitId, "待付款（订单状态未结束，不重拉）");
                    continue;
                }
                if (grabTime(benefitId) > System.currentTimeMillis()) {
                    WishPool.setState(benefitId, "等开抢 " + new java.text.SimpleDateFormat(
                            "MM-dd HH:mm", java.util.Locale.CHINA)
                            .format(new java.util.Date(grabTime(benefitId))));
                    continue;
                }
                ExchangeResult r = exchangeByBenefitId(benefitId, name, pointBalance, executeInterval, true);
                pointBalance = r.applyToBalance(pointBalance);
                if (r.kind == ExchangeKind.RISK) {
                    MemberLog.runtime("已选兑换遇风控，停全池，今日不再自动试");
                    break;
                }
            }
            } finally {
                endExchangeRound();
            }
        } catch (Throwable t) {
            Log.err(TAG, "已选兑换 err:", t);
        }
    }

    /**
     * 单品兑换。返回分类结果：成功消耗为正、混合待付预留为负、未兑换为 0，
     * 失败按 {@link ExchangeKind} 分类（风控停全池/达上限今日完成/无库存跳过/
     * 下架保留/拥堵有限重试），调用方据 kind 决定停池还是继续。
     */
    /**
     * 按名称兑换（仅精确名，绝不模糊匹配）：名称对不上就跳过，
     * 不许拿名字相近的另一件商品顶替。许愿池/已选/秒杀一律走 benefitId 版。
     */
    public static ExchangeResult exchangeSingleTarget(String name, int pointBalance, int executeInterval) {
        String benefitId = MemberBenefitIdMap.getBenefitId(name);
        if (benefitId == null) {
            MemberLog.runtime("未找到权益[" + name + "]，尝试搜索补全（只认精确名）");
            parseAndAddBenefit(AntMemberRpcCall.searchMemberBenefit(name, 1, 20));
            benefitId = MemberBenefitIdMap.getBenefitId(name);
        }
        if (benefitId == null) {
            MemberLog.exchange("会员兑换::" + name, "会员兑换[" + name + "]",
                    Log.Bucket.PENDING, "搜索后仍未收录，跳过");
            return ExchangeResult.of(ExchangeKind.OTHER, "", name, 0, "未收录");
        }
        return exchangeByBenefitId(benefitId, name, pointBalance, executeInterval, true);
    }

    /**
     * 按 benefitId 单品兑换：池内名称只作展示，兑哪件只认 benefitId，
     * 同名/近名商品不会串兑。
     *
     * @param refreshDetail 兑换前刷一遍本件详情拿现价（涨价比较/下架判定用）；
     *                      秒杀到点传 false，预热阶段已刷过，到点不耽误抢
     */
    public static ExchangeResult exchangeByBenefitId(String benefitId, String displayName,
                                                     int pointBalance, int executeInterval,
                                                     boolean refreshDetail) {
        int point = 0;
        String name = displayName;
        try {
            if (benefitId == null || benefitId.isEmpty()) {
                MemberLog.exchange("会员兑换::" + name, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "benefitId 为空，无法兑换");
                return ExchangeResult.of(ExchangeKind.OTHER, "", name, 0, "benefitId为空");
            }
            String realName = MemberBenefitIdMap.getRealName(benefitId);
            if (realName != null && !realName.isEmpty()) {
                name = realName;
            }
            if (name == null || name.isEmpty()) {
                name = benefitId;
            }

            // 兑换前刷本件详情拿现价；接口正常返回却查不到本件 = 疑似下架，保留提示不移除。
            // 刷新拿不到响应时用缓存价继续，不因一次查询失败误判下架或挡兑换。
            if (refreshDetail || MemberBenefitIdMap.getItemId(benefitId).isEmpty()
                    || MemberBenefitIdMap.getStrategyType(benefitId).isEmpty()) {
                if (refreshBenefitDetail(benefitId) == ExchangeKind.DELISTED) {
                    WishPool.setState(benefitId, "疑似下架，保留");
                    String sameName = "";
                    for (String otherId : MemberBenefitIdMap.getMap().keySet()) {
                        if (!otherId.equals(benefitId) && name.equals(MemberBenefitIdMap.getRealName(otherId))) {
                            sameName = otherId; break;
                        }
                    }
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "疑似下架，保留在许愿池"
                                    + (sameName.isEmpty() ? ""
                                            : "，发现同名新品，是否替换请在许愿池确认"));
                    return ExchangeResult.of(ExchangeKind.DELISTED, benefitId, name, 0, "疑似下架");
                }
            }

            String itemId = MemberBenefitIdMap.getItemId(benefitId);
            String strategyType = MemberBenefitIdMap.getStrategyType(benefitId);
            if (itemId.isEmpty() || strategyType.isEmpty()) {
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "详情不足（itemId/strategyType 缺失），跳过");
                return ExchangeResult.of(ExchangeKind.OTHER, benefitId, name, 0, "详情不足");
            }

            point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
            String yuan = MemberBenefitIdMap.getYuan(benefitId);
            // 积分不足无条件拦截（含余额为 0）：不发兑换、不拉收银台；
            // 价格未知（point<=0）/余额未知一律待处理，绝不按 0 分硬兑或拉收银台
            if (pointBalance < 0) {
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "积分余额未知");
                WishPool.setState(benefitId, "待处理：积分余额未知");
                return ExchangeResult.of(ExchangeKind.PRICE_UNKNOWN, benefitId, name, point, "积分余额未知");
            }
            if (point <= 0) {
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "价格未知");
                WishPool.setState(benefitId, "待处理：价格未知");
                return ExchangeResult.of(ExchangeKind.PRICE_UNKNOWN, benefitId, name, point, "价格未知");
            }
            if (point > pointBalance) {
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "积分不足，差" + (point - pointBalance) + "分");
                WishPool.setState(benefitId, "积分不足，差" + (point - pointBalance) + "分");
                return ExchangeResult.of(ExchangeKind.INSUFFICIENT, benefitId, name, point, "积分不足，差" + (point - pointBalance) + "分");
            }
            boolean mixed = "POINT_CASH_PAY".equalsIgnoreCase(strategyType) || isPositiveAmount(yuan);
            if (mixed) {
                // 订单列表为节点：先对账已有待付，WAIT_PAY/状态未确认一律不重拉，不按日期清
                if (reconcilePendingOrders(false).contains(benefitId)) {
                    return ExchangeResult.of(ExchangeKind.SUCCESS, benefitId, name, point,
                            "混合支付已付款");
                }
                if (WishPool.pendingSince(benefitId) > 0) {
                    String orderId = WishPool.pendingOrderId(benefitId);
                    WishPool.setState(benefitId, "待付款（订单" + maskOrderId(orderId) + "，不重拉）");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING,
                            "待付款订单" + maskOrderId(orderId) + "，不重拉");
                    return pendingResult(benefitId, name, point, "待付款，不重拉");
                }
                OrderNode waitPay = findWaitPayOrder(benefitId, false);
                if (waitPay != null) {
                    WishPool.markPending(benefitId, waitPay.point > 0 ? waitPay.point : point, yuan);
                    WishPool.bindPendingOrder(benefitId, waitPay.outBizNo, waitPay.lmOrderId,
                            waitPay.payStatus, waitPay.orderAt, waitPay.point);
                    WishPool.setState(benefitId, "待付款（订单" + maskOrderId(waitPay.outBizNo) + "，不重拉）");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "已有待付款订单"
                                    + maskOrderId(waitPay.outBizNo) + "，不重复下单");
                    return pendingResult(benefitId, name, point, "已有待付款订单");
                }
            }
            checkPriceRise(benefitId, name, point, yuan);
            if (mixed) {
                // 混合支付：需现金（yuan>0）或 POINT_CASH_PAY 策略，走官方 LinkMall 收银台调起
                return startMixedPayment(name, benefitId, itemId, point, pointBalance);
            }

            // 拥堵/繁忙有限重试（最多 3 次尝试，间隔递增）；其它分类一次定性不重试，
            // 风控更不许重试撞窗口。不静默纯积分转混合（2026-12-15 定稿）。
            long exchangeStartAt = System.currentTimeMillis();
            JSONObject jo = null;
            String resultCode = "";
            String failText = "";
            ExchangeKind kind = ExchangeKind.OTHER;
            int attempts = 0;
            for (int attempt = 1; attempt <= 3; attempt++) {
                attempts = attempt;
                jo = new JSONObject(AntMemberRpcCall.exchangeMemberBenefit(benefitId, itemId, strategyType));
                if (MemberLog.resultCodeOk(jo)) {
                    String orderId = findStringRecursive(jo, "outBizNo", "orderId", "bizOrderId", "tradeNo");
                    if (!orderId.isEmpty()) {
                        String detailStatus = queryOrderDetailStatus(benefitId, "PROMO", orderId);
                        MemberLog.runtime("会员兑换[" + name + "]订单" + maskOrderId(orderId)
                                + "状态" + (detailStatus.isEmpty() ? "未知" : detailStatus));
                    } else {
                        List<OrderNode> orders = fetchOrderNodes(true);
                        if (orders != null) {
                            for (OrderNode n : orders) {
                                if (benefitId.equals(n.benefitId)) {
                                    MemberLog.runtime("会员兑换[" + name + "]订单"
                                            + maskOrderId(n.outBizNo) + "状态"
                                            + (n.payStatus.isEmpty() ? n.status : n.payStatus));
                                    break;
                                }
                            }
                        }
                    }
                    Status.memberPointExchangeBenefitToday(benefitId);
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.SUCCESS, "花费" + point + "积分"
                                    + (attempt > 1 ? "（第" + attempt + "次尝试）" : ""));
                    if (point != 0) Log.addSpending("积分", point);
                    WishPool.clearPending(benefitId);
                    WishPool.updateEntryPriceAfterExchange(benefitId, point, yuan);
                    return new ExchangeResult(ExchangeKind.SUCCESS, point, benefitId, name, point, "成功");
                }
                resultCode = resultCodeOf(jo);
                failText = failureText(jo);
                kind = classifyFailure(resultCode, failText);
                if (kind != ExchangeKind.CONGESTED || attempt == 3) {
                    break;
                }
                MemberLog.runtime("会员兑换[" + name + "]拥堵/繁忙，第" + attempt + "次失败，有限重试");
                TimeUtil.sleep(800L * attempt);
            }

            String reason = (resultCode.isEmpty() ? "" : resultCode + " ") + failText;
            String state;
            String handling;
            switch (kind) {
                case RISK:
                    state = "风控暂停，今日不再自动试";
                    handling = "停全池，今日不再自动试";
                    Status.flagToday(FLAG_RISK_STOP);
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.FAILED, "遇风控停全池：" + reason);
                    break;
                case LIMIT_TODAY:
                    state = "今日已完成（达上限）";
                    handling = "记今日完成，留池明天再看";
                    Status.memberPointExchangeBenefitToday(benefitId);
                    WishPool.clearPending(benefitId);
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.SKIPPED, "达上限，今日完成：" + reason);
                    break;
                case NO_STOCK:
                    state = "无库存，等补货";
                    handling = "跳过本件，留池等补货";
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "无库存，等补货：" + reason);
                    break;
                case DELISTED:
                    state = "疑似下架，保留";
                    handling = "保留在许愿池，不自动移除";
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "疑似下架，保留：" + reason);
                    break;
                case INSUFFICIENT:
                    state = "积分不足";
                    handling = "留许愿池，积分够了再兑";
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "积分不足：" + reason);
                    break;
                case CONGESTED:
                    state = "拥堵重试后仍失败，下轮再试";
                    handling = "有限重试已用完，留池下轮再试";
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.FAILED,
                            "拥堵，" + attempts + "次尝试仍失败：" + reason);
                    break;
                default:
                    state = "兑换失败，下轮再试";
                    handling = "记失败，留许愿池下轮再试";
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.FAILED, reason);
                    break;
            }
            WishPool.setState(benefitId, state);
            // 预期业务失败（达上限/无库存/下架/积分不足）不进异常诊断；风控/拥堵/未知才记完整诊断
            if (kind == ExchangeKind.RISK || kind == ExchangeKind.CONGESTED || kind == ExchangeKind.OTHER) {
                Log.diagnosis("会员兑换[" + name + "] · 兑换", "exchangeMemberBenefit", resultCode, failText,
                        jo == null ? "" : jo.toString(), handling, false,
                        attempts, System.currentTimeMillis() - exchangeStartAt,
                        "benefitId=" + benefitId + ",itemId=" + itemId + ",strategyType=" + strategyType + ",point=" + point,
                        "服务端确认兑换成功", "resultCode=" + resultCode + " " + failText);
            }
            MemberLog.runtime("会员兑换[" + name + "]未成，分类=" + kind + "，" + reason);
            return ExchangeResult.of(kind, benefitId, name, point, reason);
        } catch (Throwable t) {
            MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                    Log.Bucket.FAILED,
                    "兑换异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "会员兑换 err:", t);
        }
        return ExchangeResult.of(ExchangeKind.OTHER, benefitId, name, point, "异常");
    }

    /**
     * 刷单件详情并同步权益库。返回 DELISTED 表示接口正常返回却查不到本件（疑似下架）；
     * 响应拿不到/解析失败返回 null，调用方用缓存继续，不误判。
     */
    static ExchangeKind refreshBenefitDetail(String benefitId) {
        try {
            String raw = AntMemberRpcCall.querySingleBenefitDetail(benefitId);
            if (raw == null || raw.trim().isEmpty()) {
                return null;
            }
            JSONObject root = new JSONObject(raw);
            JSONObject node = findBenefitNode(root, benefitId);
            if (node != null) {
                parseAndAddBenefitObject(node);
                String notSupport = findStringRecursive(root, "notSupportExchangeReason");
                if ("HAVE_NOT_PAY_ORDER".equals(notSupport) && WishPool.contains(benefitId)) {
                    String outBizNo = findStringRecursive(root, "aliyunOutBizNo", "outBizNo");
                    String lmOrderId = findStringRecursive(root, "aliyunLmOrderId", "lmOrderId");
                    if (WishPool.pendingSince(benefitId) <= 0) {
                        WishPool.markPending(benefitId,
                                parsePositive(MemberBenefitIdMap.getPoint(benefitId)),
                                MemberBenefitIdMap.getYuan(benefitId));
                    }
                    WishPool.bindPendingOrder(benefitId, outBizNo, lmOrderId,
                            "WAIT_PAY", 0L, parsePositive(MemberBenefitIdMap.getPoint(benefitId)));
                    WishPool.setState(benefitId, "待付款（订单" + maskOrderId(outBizNo) + "，不重拉）");
                }
                return null;
            }
            if (root.optBoolean("success", false) || MemberLog.resultCodeOk(root)) {
                return ExchangeKind.DELISTED;
            }
            MemberLog.runtime("权益详情刷新未确认成功：" + MemberLog.messageOf(root));
        } catch (Throwable t) {
            Log.err(TAG, "权益详情刷新 err:", t);
        }
        return null;
    }

    /**
     * 涨价照兑（定稿）：现价高于入池价时记兑换日志并通知栏提醒，仍继续兑换。
     * 入池价未记录（0）不比较、不编造；同件同现价当天只通知一次。
     */
    private static void checkPriceRise(String benefitId, String name, int point, String yuan) {
        try {
            int entryPoint = WishPool.entryPoint(benefitId);
            String entryYuan = WishPool.entryYuan(benefitId);
            boolean pointRise = entryPoint > 0 && point > entryPoint;
            boolean yuanRise = entryPoint > 0
                    && parseAmount(yuan) > parseAmount(entryYuan) + 0.0001;
            if (!pointRise && !yuanRise) {
                return;
            }
            String text = "会员积分[" + name + "]涨价照兑：入池价 " + entryPoint + "分"
                    + (isPositiveAmount(entryYuan) ? " + ¥" + entryYuan : "")
                    + "，现价 " + point + "分"
                    + (isPositiveAmount(yuan) ? " + ¥" + yuan : "");
            MemberLog.exchangeNotice(text);
            if (WishPool.priceNoticeDue(benefitId, point, yuan)) {
                NotificationUtil.notifyReward(text, "");
                WishPool.markPriceNoticed(benefitId, point, yuan);
            }
        } catch (Throwable t) {
            Log.err(TAG, "会员兑换涨价检查 err:", t);
        }
    }

    private static double parseAmount(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        try {
            return Double.parseDouble(s.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    /* ==================== 混合支付（LinkMall 收银台调起） ==================== */

    /** 判断现金金额是否非 0（null/空/0/0.0/0.00 视为纯积分）。 */
    private static boolean isPositiveAmount(String yuan) {
        return yuan != null && !yuan.isEmpty()
                && !"0".equals(yuan) && !"0.0".equals(yuan) && !"0.00".equals(yuan);
    }

    /**
     * 混合支付实物商品：通过官方 LinkMall 通道发起下单并拉起支付宝收银台。
     * POINT_CASH_PAY 分支：
     * 取 skuInfoList 中可售 skuId（无则回退 benefitDetail.skuList[0]），
     * 构造 alipays:// 链接后以 NEW_TASK 拉起；返回消耗积分，失败返回 0。
     */
    private static ExchangeResult startMixedPayment(String name, String benefitId, String itemId, int point, int pointBalance) {
        try {
            String yuan = MemberBenefitIdMap.getYuan(benefitId);
            MemberLog.runtime("会员兑换[" + name + "]为混合支付实物商品（需" + point
                    + "积分 + " + yuan + "元），通过官方 LinkMall 通道发起下单");
            if (pointBalance < 0 || point <= 0) {
                String why = pointBalance < 0 ? "积分余额未知" : "价格未知";
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, why);
                WishPool.setState(benefitId, "待处理：" + why);
                return ExchangeResult.of(ExchangeKind.PRICE_UNKNOWN, benefitId, name, point, why);
            }
            if (point > pointBalance) {
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "积分不足，差" + (point - pointBalance) + "分");
                WishPool.setState(benefitId, "积分不足，差" + (point - pointBalance) + "分");
                return ExchangeResult.of(ExchangeKind.INSUFFICIENT, benefitId, name, point, "积分不足，差" + (point - pointBalance) + "分");
            }

            if (cashierAlreadyLaunchedThisRound()) {
                // 一轮只拉一件收银台（秒杀同理只第一件混合）：其余排队下轮，不丢弃
                WishPool.setState(benefitId, "待拉收银台（本轮已拉一件）");
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "待拉收银台：本轮已拉一件，下轮再拉");
                return ExchangeResult.of(ExchangeKind.MIXED_PENDING, benefitId, name, point, "本轮已拉一件收银台");
            }
            JSONObject jo = new JSONObject(AntMemberRpcCall.querySingleBenefitDetail(benefitId));
            if ("HAVE_NOT_PAY_ORDER".equals(findStringRecursive(jo, "notSupportExchangeReason"))) {
                String outBizNo = findStringRecursive(jo, "aliyunOutBizNo", "outBizNo");
                String lmOrderId = findStringRecursive(jo, "aliyunLmOrderId", "lmOrderId");
                WishPool.markPending(benefitId, point, yuan);
                WishPool.bindPendingOrder(benefitId, outBizNo, lmOrderId, "WAIT_PAY", 0L, point);
                WishPool.setState(benefitId, "待付款（订单" + maskOrderId(outBizNo) + "，不重拉）");
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING,
                        "已有待付款订单" + maskOrderId(outBizNo) + "，不重复下单");
                return pendingResult(benefitId, name, point, "已有待付款订单");
            }
            String skuId = pickSkuId(jo);
            if (skuId.isEmpty()) {
                // 详情原始返回只走调试样本通道，不拼进运行/专项
                MemberLog.sample("会员兑换[" + name + "]混合支付未取到 skuId 的详情", jo.toString());
                WishPool.setState(benefitId, "待处理：混合支付未取到规格");
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.PENDING, "混合支付未取到规格");
                return ExchangeResult.of(ExchangeKind.OTHER, benefitId, name, point, "未取到skuId");
            }
            // 先落 pendingSince 再拉收银台：拉起后进程死了下一轮也不会重拉
            WishPool.markPending(benefitId, point, yuan);
            if (!launchScheme(createAliyunLink(itemId, skuId, point))) {
                WishPool.clearPending(benefitId);
                MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                        Log.Bucket.FAILED, "混合支付收银台调起失败");
                MemberLog.diagnose("会员兑换[" + name + "] · 拉收银台", "launchScheme",
                        "LAUNCH_FAILED", "混合支付收银台调起失败", "",
                        "清待付意图，下轮再试", false,
                        "积分=" + point, "收银台成功拉起", "调起返回失败");
                return ExchangeResult.of(ExchangeKind.OTHER, benefitId, name, point, "收银台调起失败");
            }
            markCashierLaunchedThisRound();
            // 兑换动作后立即拉订单列表绑节点；用户尚未确认下单时可能暂无订单，
            // 保留 pendingSince 意图，下一轮继续以订单列表对账，绝不隔天盲目重拉
            OrderNode waitPay = findWaitPayOrder(benefitId, true);
            if (waitPay != null) {
                WishPool.bindPendingOrder(benefitId, waitPay.outBizNo, waitPay.lmOrderId,
                        waitPay.payStatus, waitPay.orderAt, waitPay.point);
            }
            // 混合支付付完才算完成：只记待付，不记今日完成，取消/超时留许愿池
            MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                    Log.Bucket.PENDING, "待付现：" + point + "积分"
                            + (yuan != null && !yuan.isEmpty() ? " + " + yuan + "元" : "")
                            + "，请手动完成支付");
            WishPool.setState(benefitId, "待付现");
            WishPool.updateEntryPriceAfterExchange(benefitId, point, yuan);
            return pendingResult(benefitId, name, point, "待付现");
        } catch (Throwable t) {
            MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                    Log.Bucket.FAILED,
                    "混合支付异常（" + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "会员兑换混合支付 err:", t);
        }
        return ExchangeResult.of(ExchangeKind.OTHER, benefitId, name, point, "异常");
    }

    /** 从详情响应中选取可售 skuId；无 skuInfoList 时回退 benefitDetail.skuList[0]。 */
    private static String pickSkuId(JSONObject jo) {
        try {
            JSONObject itemInfo = jo.optJSONObject("itemInfo");
            if (itemInfo != null) {
                JSONArray skus = itemInfo.optJSONArray("skuInfoList");
                if (skus != null && skus.length() > 0) {
                    for (int i = 0; i < skus.length(); i++) {
                        JSONObject sku = skus.optJSONObject(i);
                        if (sku == null) {
                            continue;
                        }
                        if (sku.optBoolean("canSell", true)) {
                            String sid = sku.optString("skuId", "");
                            if (!sid.isEmpty() && !"0".equals(sid)) {
                                return sid;
                            }
                        }
                    }
                }
            }
            JSONObject bd = jo.optJSONObject("benefitDetail");
            if (bd != null) {
                JSONArray skuList = bd.optJSONArray("skuList");
                if (skuList != null && skuList.length() > 0) {
                    JSONObject first = skuList.optJSONObject(0);
                    if (first != null) {
                        return first.optString("skuId", "");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "会员兑换规格选取 err:", t);
        }
        return "";
    }

    /** 构造官方 LinkMall 混合支付链接。 */
    private static String createAliyunLink(String itemId, String skuId, int point) {
        try {
            String orderItems = URLEncoder.encode("[{\"itemId\":\"" + itemId.trim() + "\",\"skuId\":\"" + skuId.trim() + "\",\"number\":1}]", "UTF-8");
            String lmPages = "https://pages.tmall.com/wow/wt/act/lm-pages?" + ("wh_page=buy&orderItems=" + orderItems + "&verifyPoint=" + point + "&env=");
            String goToUrl = "https://pages.tmall.com/wow/z/wt/act/alipay-login?goToUrl=" + URLEncoder.encode(lmPages, "UTF-8");
            return "alipays://platformapi/startapp?appId=20000067&backBehavior=back&showOptionMenu=NO&url=" + URLEncoder.encode(goToUrl, "UTF-8");
        } catch (Throwable t) {
            Log.err(TAG, "会员兑换收银台链接 err:", t);
            return "";
        }
    }

    /** 以 NEW_TASK 拉起外部链接。 */
    private static boolean launchScheme(String url) {
        try {
            Context context = ApplicationHook.getContext();
            if (context == null || url == null || url.isEmpty()) {
                return false;
            }
            Intent intent = new Intent("android.intent.action.VIEW", Uri.parse(url));
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "会员兑换收银台调起 err:", t);
            return false;
        }
    }

    /**
     * 许愿池处理：顺序即优先级，积分不足严格顺序挡后面/够哪个兑哪个，秒杀优先预留。
     *
     * @return true=本轮确实处理过（或风控停池今日已定性），调用方可置每日标记；
     *         false=整池暂停/池空/无启用件/余额拿不到，绝不置每日标记，开关打开后当天还能补跑
     */
    public static synchronized boolean processWishPool(int executeInterval) {
        return processWishPool(executeInterval, false);
    }

    public static synchronized boolean processWishPool(int executeInterval, boolean ignorePause) {
        beginExchangeRound();
        try {
            if (!WishPool.enabled() && !ignorePause) {
                // 整池暂停（关着）：不进专项/兑换日志，只留运行过程行
                MemberLog.runtime("许愿池已暂停，整池不处理");
                return false;
            }
            if (!io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                    && Status.hasFlagToday(FLAG_RISK_STOP)) {
                MemberLog.exchangeNotice("许愿池跳过：今日遇风控已停池，不再自动试");
                return true;
            }
            org.json.JSONArray items = WishPool.items();
            if (items.length() == 0) return false;
            java.util.List<org.json.JSONObject> list = new java.util.ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                org.json.JSONObject e = items.optJSONObject(i);
                if (e != null && !e.optBoolean("paused")) list.add(e);
            }
            if (list.isEmpty()) return false;
            java.util.Set<String> paidCompleted = reconcilePendingOrders(false);
            int pointBalance = queryPointBalance();
            if (pointBalance < 0) return false;
            try {
                String exp = AntMemberRpcCall.batchQueryExpirePointGuideInfo();
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"expirePoint\"\s*:\s*\"?(\\d+)").matcher(exp == null ? "" : exp);
                if (m.find() && Integer.parseInt(m.group(1)) > 0) {
                    java.util.regex.Matcher dm = java.util.regex.Pattern
                            .compile("\"expireDate\"\s*:\s*\"([^\"]+)").matcher(exp);
                    String expText = "临期积分 " + m.group(1) + " 分"
                            + (dm.find() ? "，" + dm.group(1) + " 过期" : "");
                    MemberLog.exchangeNotice(expText);
                    if (!Status.hasFlagToday("MemberTask::expirePointNotify")) {
                        Status.flagToday("MemberTask::expirePointNotify");
                        NotificationUtil.notifyReward(expText + "，点开去会员积分页兑换", "20000160");
                    }
                }
            } catch (Throwable ignored) { /* 预期失败，不影响主流程 */ }
            // 预留积分先扣：未来秒杀场次 + 混合待付的积分，普通件不许提前花
            int reserved = reservedPoints(null, true);
            if (reserved > 0) {
                MemberLog.runtime("许愿池预留积分" + reserved + "分（秒杀/待付），本轮可用"
                        + Math.max(0, pointBalance - reserved) + "分");
                pointBalance = Math.max(0, pointBalance - reserved);
            }
            if (WishPool.preferSecKill()) {
                list.sort((a, b) -> Long.compare(grabTime(a.optString("benefitId")) > 0 ? 0 : 1,
                        grabTime(b.optString("benefitId")) > 0 ? 0 : 1));
            }
            for (org.json.JSONObject e : list) {
                String benefitId = e.optString("benefitId");
                String name = e.optString("name", benefitId);
                if (paidCompleted.contains(benefitId)) continue;
                if (!io.github.aw1y2z.sesame.data.task.ExecContext.isForce()
                        && !Status.canMemberPointExchangeBenefitToday(benefitId)) {
                    WishPool.setState(benefitId, "今日已完成");
                    continue;
                }
                if (WishPool.pendingSince(benefitId) > 0) {
                    // 订单节点未结束：WAIT_PAY/状态确认中都不重拉；已建单积分已扣不重复预留
                    WishPool.setState(benefitId, "待付款（订单状态未结束，不重拉）");
                    continue;
                }
                int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
                long grab = grabTime(benefitId);
                if (grab > System.currentTimeMillis()) {
                    WishPool.setState(benefitId, "等开抢 " + new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(new java.util.Date(grab)));
                    continue;
                }
                if (point <= 0) {
                    // 价格未知待处理：不发兑换；严格顺序下同样挡后面（价不明不许先花后面的）
                    WishPool.setState(benefitId, "待处理：价格未知");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "价格未知");
                    if (WishPool.strictOrder()) break;
                    continue;
                }
                if (point > pointBalance) {
                    // 余额为 0 也在这里拦住，不进单品兑换；pointBalance 已扣预留
                    String lack = "积分不足，差" + (point - pointBalance) + "分"
                            + (reserved > 0 ? "（含预留" + reserved + "分）" : "");
                    WishPool.setState(benefitId, lack);
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, lack);
                    if (WishPool.strictOrder()) break;
                    continue;
                }
                ExchangeResult r = exchangeByBenefitId(benefitId, name, pointBalance, executeInterval, true);
                if (r.kind == ExchangeKind.RISK) {
                    // 风控停全池：后面一件都不碰，今日不再自动试（单件最终行已记）
                    MemberLog.runtime("许愿池遇风控停全池，今日不再自动试");
                    break;
                }
                // 成功扣消耗；混合待付负数预留同样扣可用积分，防本轮超支
                pointBalance = r.applyToBalance(pointBalance);
                if (r.kind == ExchangeKind.MIXED_PENDING) {
                    // 待付/不重拉/待拉收银台状态已由单品兑换落池，不覆盖成笼统待付现
                } else if (r.kind == ExchangeKind.SUCCESS) {
                    if ("once".equals(e.optString("mode", "once"))) {
                        WishPool.remove(benefitId);
                    } else {
                        WishPool.setState(benefitId, "今日已完成");
                    }
                }
                // LIMIT_TODAY/NO_STOCK/DELISTED/INSUFFICIENT/CONGESTED/OTHER：
                // 状态已由单品兑换落池，保留在池里，继续后面（积分不足的严格顺序在上面预检挡）
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "许愿池处理 err:", t);
            return false;
        } finally {
            endExchangeRound();
        }
    }

    /**
     * 预留积分：混合待付未建单意图的积分 + 优先秒杀时未来场次秒杀件的积分。
     * 其它兑换（许愿池普通件/批量立即件/已选兑换）只能花余额减预留，
     * 不许把秒杀和待付的积分提前花掉。价格未知的秒杀件预留算不出（记 0），
     * 预热刷价后下一轮起才预留得准。今日已完成的秒杀件不预留（下一场是明天）。
     */
    static int reservedPoints(java.util.Set<String> excludeIds, boolean includeFutureSecKill) {
        int reserved = 0;
        long now = System.currentTimeMillis();
        org.json.JSONArray items = WishPool.items();
        for (int i = 0; i < items.length(); i++) {
            org.json.JSONObject e = items.optJSONObject(i);
            if (e == null || e.optBoolean("paused")) continue;
            String benefitId = e.optString("benefitId");
            if (excludeIds != null && excludeIds.contains(benefitId)) continue;
            if (WishPool.pendingSince(benefitId) > 0
                    && WishPool.pendingOrderId(benefitId).isEmpty()
                    && WishPool.pendingLmOrderId(benefitId).isEmpty()) {
                // 未建单意图才预留；已建单 WAIT_PAY 积分已扣，余额已反映，禁止重复扣
                int pending = WishPool.pendingPoint(benefitId);
                reserved += pending > 0 ? pending
                        : parsePositive(MemberBenefitIdMap.getPoint(benefitId));
            } else if (includeFutureSecKill && WishPool.preferSecKill()
                    && grabTime(benefitId) > now
                    && Status.canMemberPointExchangeBenefitToday(benefitId)) {
                reserved += parsePositive(MemberBenefitIdMap.getPoint(benefitId));
            }
        }
        return reserved;
    }

    /* ==================== 每日检查：checkTime + 领分后（2026-12-15 会员P0） ==================== */

    static final String FLAG_CHECK_TIME_DONE = "MemberTask::wishPoolCheckTimeDone";
    static final String FLAG_AFTER_POINTS_DONE = "MemberTask::wishPoolAfterPointsDone";

    /** 今天 checkTime 的毫秒时间戳；配置无效回落 09:00 */
    static long checkTimeMillisToday() {
        String t = WishPool.checkTime();
        try {
            String[] hp = t.split(":");
            int h = Integer.parseInt(hp[0].trim());
            int m = Integer.parseInt(hp[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) throw new IllegalArgumentException(t);
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, h);
            c.set(Calendar.MINUTE, m);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            return c.getTimeInMillis();
        } catch (Throwable ignored) {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, 9);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            return c.getTimeInMillis();
        }
    }

    /**
     * 每日许愿池检查入口（AntMember 每轮 + checkTime 定时线程都走这里）：
     * 到 checkTime 查一次、每天领分后（会员签到/积分凭证领取阶段完成）另查一次。
     * 兑换开关关或整池暂停时不拉库、不处理、<b>不置任何每日标记</b>，
     * 当天把开关打开后下轮/定时线程还能补跑。强制执行立即处理且不消费每日标记。
     */
    public static void dailyWishPoolCheck(boolean force) {
        try {
            AntMember member = Model.getModel(AntMember.class);
            boolean switchOn = member != null && member.getMemberPointExchangeBenefit().getValue();
            if (!switchOn && !force) {
                // 开关关着不记行（不处理、不置每日标记，打开后当天还能补跑）
                return;
            }
            if (!WishPool.enabled() && !force) {
                return;
            }
            // 选中即入池（顺序即优先级）：没到检查时间也先入池，秒杀排程才看得到；
            // 只读本地权益库取名，不拉库。用户移除过的不会被自动加回（addIfAbsent 认 removedIds）。
            if (member != null) {
                MemberBenefitIdMap.load(UserIdMap.getCurrentUid());
                for (String id : member.getMemberPointExchangeBenefitList().getValue()) {
                    String nm = MemberBenefitIdMap.getRealName(id);
                    WishPool.addIfAbsent(id, nm == null ? id : nm);
                }
            }
            boolean checkDue = System.currentTimeMillis() >= checkTimeMillisToday()
                    && !Status.hasFlagToday(FLAG_CHECK_TIME_DONE);
            boolean pointsPhaseDone = Status.hasFlagToday("member::sign")
                    || Status.hasFlagToday("MemberTask::queryPointCertDone");
            boolean pointsDue = pointsPhaseDone && !Status.hasFlagToday(FLAG_AFTER_POINTS_DONE);
            if (!force && !checkDue && !pointsDue) {
                return;
            }
            fetchDynamicBenefits();
            boolean processed = processWishPool(300, force);
            if (processed && !force) {
                if (checkDue) Status.flagToday(FLAG_CHECK_TIME_DONE);
                if (pointsDue) Status.flagToday(FLAG_AFTER_POINTS_DONE);
            }
            scheduleWishPoolSecKill();
        } catch (Throwable t) {
            Log.err(TAG, "许愿池每日检查 err:", t);
        }
    }

    /** checkTime 定时线程单例状态：重排只递增代次，旧线程醒来发现代次变了就退出 */
    private static final Object DAILY_LOCK = new Object();
    private static long dailyScheduledAt = 0L;
    private static String dailyScheduledUid;
    private static int dailyGeneration = 0;

    /**
     * 排下一次 checkTime 检查（今天还没到排今天，到了但没处理成排 30 分钟后补，
     * 今天已处理排明天）。账号绑定：切号后旧线程不处理新账号的池。
     * 开关关时到点也不置标记（dailyWishPoolCheck 内部判定），之后打开靠每轮检查补跑。
     */
    public static void scheduleWishPoolDailyCheck() {
        final String uid = UserIdMap.getCurrentUid();
        if (uid == null || uid.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        long todayAt = checkTimeMillisToday();
        long at;
        if (now < todayAt) {
            at = todayAt;
        } else if (!Status.hasFlagToday(FLAG_CHECK_TIME_DONE)) {
            at = now + 30L * 60L * 1000L;
        } else {
            at = todayAt + 24L * 60L * 60L * 1000L;
        }
        final int generation;
        synchronized (DAILY_LOCK) {
            if (at == dailyScheduledAt && uid.equals(dailyScheduledUid)) {
                return;
            }
            dailyScheduledAt = at;
            dailyScheduledUid = uid;
            generation = ++dailyGeneration;
        }
        new Thread(Log.wrap(() -> {
            try {
                while (true) {
                    synchronized (DAILY_LOCK) {
                        if (generation != dailyGeneration) return;
                    }
                    long wait = at - System.currentTimeMillis();
                    if (wait <= 0) break;
                    Thread.sleep(Math.min(wait, 30000L));
                }
                synchronized (DAILY_LOCK) {
                    if (generation != dailyGeneration) return;
                    dailyScheduledAt = 0L;
                    dailyScheduledUid = null;
                }
                if (!uid.equals(UserIdMap.getCurrentUid())) {
                    MemberLog.runtime("许愿池每日检查跳过：已切号");
                    return;
                }
                dailyWishPoolCheck(false);
                scheduleWishPoolDailyCheck();
            } catch (Throwable t) {
                Log.err(TAG, "许愿池每日检查线程 err:", t);
            }
        }), "Sesame-WishPoolDaily").start();
        if (exchangeSwitchOnForLog()) {
            MemberLog.runtime("许愿池每日检查已排程 " + new java.util.Date(at));
        }
    }

    /**
     * 批量提交宿主处理（用户确认即明确指令，不受每日标记/兑换开关/整池暂停挡）：
     * 按提交顺序逐件，能兑现在兑、未到开抢留池等秒杀、积分不足/价格未知留池、
     * 风控停全批。池外商品不碰。处理完由调用方重排秒杀与每日检查。
     */
    public static synchronized void processBatch(List<String> benefitIds) {
        if (benefitIds == null || benefitIds.isEmpty()) {
            return;
        }
        beginExchangeRound();
        try {
            MemberBenefitIdMap.load(UserIdMap.getCurrentUid());
            java.util.Set<String> paidCompleted = reconcilePendingOrders(false);
            int pointBalance = queryPointBalance();
            if (pointBalance < 0) {
                MemberLog.exchangeNotice("批量提交待处理：积分余额未知，已入许愿池");
                return;
            }
            if (Status.hasFlagToday(FLAG_RISK_STOP)) {
                // 批量确认是用户明确手动指令，不算自动试：放行本批，
                // 本批再遇风控仍立即停全批（下面 RISK 分支）
                MemberLog.runtime("批量提交为手动确认，今日风控停池下仍试本批");
            }
            // 预留积分先扣：本批未来秒杀件与池里待付/秒杀件的积分，立即件不许提前花
            int reserved = reservedPoints(null, true);
            if (reserved > 0) {
                MemberLog.runtime("批量提交预留积分" + reserved + "分（秒杀/待付），本批可用"
                        + Math.max(0, pointBalance - reserved) + "分");
                pointBalance = Math.max(0, pointBalance - reserved);
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (String benefitId : benefitIds) {
                if (benefitId == null || benefitId.isEmpty() || paidCompleted.contains(benefitId)
                        || !seen.add(benefitId)) {
                    continue;
                }
                String name = MemberBenefitIdMap.getRealName(benefitId);
                if (name == null || name.isEmpty()) name = benefitId;
                if (!Status.canMemberPointExchangeBenefitToday(benefitId)) {
                    WishPool.setState(benefitId, "今日已完成");
                    continue;
                }
                if (WishPool.pendingSince(benefitId) > 0) {
                    WishPool.setState(benefitId, "待付款（订单状态未结束，不重拉）");
                    continue;
                }
                long grab = grabTime(benefitId);
                if (grab > System.currentTimeMillis()) {
                    WishPool.setState(benefitId, "等开抢 " + new java.text.SimpleDateFormat(
                            "MM-dd HH:mm", java.util.Locale.CHINA).format(new java.util.Date(grab)));
                    continue;
                }
                int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
                if (point <= 0) {
                    WishPool.setState(benefitId, "待处理：价格未知");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "价格未知，已入许愿池");
                    if (WishPool.strictOrder()) break;
                    continue;
                }
                if (point > pointBalance) {
                    WishPool.setState(benefitId, "积分不足，差" + (point - pointBalance) + "分");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING,
                            "积分不足，差" + (point - pointBalance) + "分，已入许愿池");
                    if (WishPool.strictOrder()) break;
                    continue;
                }
                ExchangeResult r = exchangeByBenefitId(benefitId, name, pointBalance, 300, true);
                pointBalance = r.applyToBalance(pointBalance);
                if (r.kind == ExchangeKind.RISK) {
                    MemberLog.runtime("批量提交遇风控停全池，今日不再自动试");
                    break;
                }
                if (r.kind == ExchangeKind.SUCCESS) {
                    // 模式以池内记录为准；不在池（异常）按仅一次处理不留尾巴
                    org.json.JSONArray items = WishPool.items();
                    String mode = "once";
                    for (int i = 0; i < items.length(); i++) {
                        org.json.JSONObject e = items.optJSONObject(i);
                        if (e != null && benefitId.equals(e.optString("benefitId"))) {
                            mode = e.optString("mode", "once");
                            break;
                        }
                    }
                    if ("once".equals(mode)) {
                        WishPool.remove(benefitId);
                    } else {
                        WishPool.setState(benefitId, "今日已完成");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "批量提交兑换 err:", t);
        } finally {
            endExchangeRound();
        }
    }

    private static long grabTime(String benefitId) {
        try {
            return Long.parseLong(MemberBenefitIdMap.getNextExchangeStartTime(benefitId));
        } catch (Throwable t) {
            return 0;
        }
    }

    /* ==================== 许愿池秒杀：单例调度（2026-12-15 会员P0） ==================== */

    /** 过期宽限：开抢后 2 分钟内醒来仍算本场；超过则刷详情拿下一场，不迟到硬抢 */
    private static final long SECKILL_GRACE_MS = 120000L;
    private static final Object SECKILL_LOCK = new Object();
    private static long scheduledSecKillAt = 0L;
    private static String scheduledSecKillUid;
    private static int secKillGeneration = 0;
    /** 过期目标刷下一场的节流：同一件 10 分钟内只刷一次，防每轮排程都打详情接口 */
    private static final java.util.Map<String, Long> expiredRefreshAt =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 池里最近一场未开抢（或宽限内刚开抢）的开抢时间；没有返回 0 */
    private static long nextSecKillAt(long now) {
        long best = 0L;
        org.json.JSONArray items = WishPool.items();
        for (int i = 0; i < items.length(); i++) {
            org.json.JSONObject e = items.optJSONObject(i);
            if (e == null || e.optBoolean("paused")) continue;
            long grab = grabTime(e.optString("benefitId"));
            if (grab > now - SECKILL_GRACE_MS && (best == 0L || grab < best)) {
                best = grab;
            }
        }
        return best;
    }

    /**
     * 秒杀单例调度：按商品 nextExchangeStartTime 自动排，无开关无时间配置，不堵主排程。
     * 重排只递增代次作废旧线程，任何时刻只有一个秒杀线程在等；
     * 预热只刷本场目标详情（不拉全库），到点只抢本场，纯积分并发、混合只第一件；
     * 账号校验通过前不发任何 RPC（预热/到点各校验一次）。
     */
    public static void scheduleWishPoolSecKill() {
        try {
            final String scheduleUid = UserIdMap.getCurrentUid();
            if (scheduleUid == null || scheduleUid.isEmpty()) {
                return;
            }
            // 过期场次刷下一场：开抢时间已过宽限的目标，刷本件详情拿新的
            // nextExchangeStartTime 再排；账号就是当前账号才刷（校验在拉库前）
            long now = System.currentTimeMillis();
            org.json.JSONArray items = WishPool.items();
            for (int i = 0; i < items.length(); i++) {
                org.json.JSONObject e = items.optJSONObject(i);
                if (e == null || e.optBoolean("paused")) continue;
                String benefitId = e.optString("benefitId");
                long grab = grabTime(benefitId);
                if (grab > 0 && grab <= now - SECKILL_GRACE_MS
                        && Status.canMemberPointExchangeBenefitToday(benefitId)) {
                    Long last = expiredRefreshAt.get(benefitId);
                    if (last == null || now - last > 10L * 60L * 1000L) {
                        expiredRefreshAt.put(benefitId, now);
                        if (scheduleUid.equals(UserIdMap.getCurrentUid())) {
                            if (refreshBenefitDetail(benefitId) == ExchangeKind.DELISTED) {
                                WishPool.setState(benefitId, "疑似下架，保留");
                            } else if (grabTime(benefitId) > System.currentTimeMillis()) {
                                WishPool.setState(benefitId, "等开抢 " + new java.text.SimpleDateFormat(
                                        "MM-dd HH:mm", java.util.Locale.CHINA)
                                        .format(new java.util.Date(grabTime(benefitId))));
                            }
                        }
                    }
                }
            }
            long best = nextSecKillAt(System.currentTimeMillis());
            final int generation;
            synchronized (SECKILL_LOCK) {
                if (best == 0L) {
                    // 池里没有待抢场次：作废旧线程，不留僵尸排程
                    scheduledSecKillAt = 0L;
                    scheduledSecKillUid = null;
                    secKillGeneration++;
                    return;
                }
                if (best == scheduledSecKillAt && scheduleUid.equals(scheduledSecKillUid)) {
                    return;
                }
                scheduledSecKillAt = best;
                scheduledSecKillUid = scheduleUid;
                generation = ++secKillGeneration;
            }
            final long at = best;
            new Thread(Log.wrap(() -> runSecKillSchedule(scheduleUid, at, generation)),
                    "Sesame-WishPoolSecKill").start();
            // 兑换开关关着不记排程过程行（触发逻辑不在日志改造范围，见 exchangeSwitchOnForLog）
            if (exchangeSwitchOnForLog()) {
                MemberLog.runtime("许愿池秒杀已排程 " + new java.util.Date(at));
            }
        } catch (Throwable t) {
            Log.err(TAG, "许愿池秒杀排程 err:", t);
        }
    }

    private static boolean secKillGenerationAlive(int generation) {
        synchronized (SECKILL_LOCK) {
            return generation == secKillGeneration;
        }
    }

    private static void runSecKillSchedule(String scheduleUid, long at, int generation) {
        try {
            boolean preheated = false;
            while (true) {
                if (!secKillGenerationAlive(generation)) return;
                long now = System.currentTimeMillis();
                // 池子变了（移除/暂停/新增更早场次）：重排，自己退出
                long best = nextSecKillAt(now);
                if (best != at) {
                    scheduleWishPoolSecKill();
                    return;
                }
                if (!preheated && now >= at - 30000L) {
                    // 预热前先校验账号：对不上不拉库、不刷详情，直接停
                    if (!scheduleUid.equals(UserIdMap.getCurrentUid())) {
                        if (exchangeSwitchOnForLog()) {
                            MemberLog.runtime("许愿池秒杀预热跳过：已切号，账号校验未过不拉库");
                        }
                        return;
                    }
                    preheatSecKillTargets(at);
                    preheated = true;
                    continue;
                }
                if (now >= at) {
                    break;
                }
                long wait = (preheated ? at : at - 30000L) - now;
                Thread.sleep(Math.max(50L, Math.min(wait, 5000L)));
            }
            if (!secKillGenerationAlive(generation)) return;
            // 到点再校验账号：校验通过前不发任何 RPC
            if (!scheduleUid.equals(UserIdMap.getCurrentUid())) {
                if (exchangeSwitchOnForLog()) {
                    MemberLog.runtime("许愿池秒杀跳过：已切号，账号校验未过不拉库");
                }
                return;
            }
            synchronized (SECKILL_LOCK) {
                if (generation == secKillGeneration) {
                    scheduledSecKillAt = 0L;
                    scheduledSecKillUid = null;
                }
            }
            processSecKillBurst(at);
            scheduleWishPoolSecKill();
        } catch (Throwable t) {
            Log.err(TAG, "许愿池秒杀 err:", t);
        }
    }

    /** 预热只刷本场目标的详情 + 探一次余额热通道，绝不拉全库 */
    private static void preheatSecKillTargets(long at) {
        org.json.JSONArray items = WishPool.items();
        for (int i = 0; i < items.length(); i++) {
            org.json.JSONObject e = items.optJSONObject(i);
            if (e == null || e.optBoolean("paused")) continue;
            String benefitId = e.optString("benefitId");
            if (grabTime(benefitId) != at) continue;
            if (refreshBenefitDetail(benefitId) == ExchangeKind.DELISTED) {
                WishPool.setState(benefitId, "疑似下架，保留");
            }
        }
        queryPointBalance();
        if (exchangeSwitchOnForLog()) {
            MemberLog.runtime("许愿池秒杀预热完成（只刷本场目标）" + new java.util.Date(at));
        }
    }

    /**
     * 到点只抢本场（grab == at）：先按池顺序串行分配积分防超支，
     * 纯积分并发兑换，混合只拉第一件收银台，其余排队；风控一出不再提交新件。
     * 池里其它商品（普通件/其它场次）本轮一概不碰。
     */
    public static synchronized void processSecKillBurst(long at) {
        beginExchangeRound();
        try {
            if (Status.hasFlagToday(FLAG_RISK_STOP)) {
                MemberLog.exchangeNotice("许愿池秒杀跳过：今日风控停池，不抢");
                return;
            }
            java.util.List<org.json.JSONObject> targets = new java.util.ArrayList<>();
            org.json.JSONArray items = WishPool.items();
            for (int i = 0; i < items.length(); i++) {
                org.json.JSONObject e = items.optJSONObject(i);
                if (e != null && !e.optBoolean("paused")
                        && grabTime(e.optString("benefitId")) == at) {
                    targets.add(e);
                }
            }
            if (targets.isEmpty()) return;
            java.util.Set<String> paidCompleted = reconcilePendingOrders(false);
            int pointBalance = queryPointBalance();
            if (pointBalance < 0) {
                MemberLog.exchangeNotice("许愿池秒杀待处理：积分余额未知");
                return;
            }
            // 串行分配：池里其它待付件的预留先扣（未来场次不预留，先到先抢），
            // 价格未知/积分不足不分配，混合只分配第一件
            java.util.Set<String> targetIds = new java.util.HashSet<>();
            for (org.json.JSONObject e : targets) targetIds.add(e.optString("benefitId"));
            int available = Math.max(0, pointBalance - reservedPoints(targetIds, false));
            java.util.List<org.json.JSONObject> pureAllocated = new java.util.ArrayList<>();
            org.json.JSONObject mixedFirst = null;
            for (org.json.JSONObject e : targets) {
                String benefitId = e.optString("benefitId");
                String name = e.optString("name", benefitId);
                if (paidCompleted.contains(benefitId)) continue;
                if (!Status.canMemberPointExchangeBenefitToday(benefitId)) {
                    WishPool.setState(benefitId, "今日已完成");
                    continue;
                }
                if (WishPool.pendingSince(benefitId) > 0) {
                    if (WishPool.pendingOrderId(benefitId).isEmpty()
                            && WishPool.pendingLmOrderId(benefitId).isEmpty()) {
                        int reserve = WishPool.pendingPoint(benefitId);
                        if (reserve > 0) available -= reserve;
                    }
                    WishPool.setState(benefitId, "待付款（订单状态未结束，不重拉）");
                    continue;
                }
                int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
                if (point <= 0) {
                    WishPool.setState(benefitId, "待处理：价格未知");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "秒杀价格未知");
                    if (WishPool.strictOrder()) break;
                    continue;
                }
                String strategyType = MemberBenefitIdMap.getStrategyType(benefitId);
                boolean mixed = "POINT_CASH_PAY".equalsIgnoreCase(strategyType)
                        || isPositiveAmount(MemberBenefitIdMap.getYuan(benefitId));
                if (mixed && mixedFirst != null) {
                    WishPool.setState(benefitId, "待拉收银台（秒杀只第一件混合）");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "秒杀排队：只拉第一件混合收银台");
                    continue;
                }
                if (point > available) {
                    WishPool.setState(benefitId, "积分不足，差" + (point - available) + "分");
                    MemberLog.exchange("会员兑换::" + benefitId, "会员兑换[" + name + "]",
                            Log.Bucket.PENDING, "秒杀积分不足，差" + (point - available) + "分");
                    if (WishPool.strictOrder()) break;
                    continue;
                }
                available -= point;
                if (mixed) {
                    mixedFirst = e;
                } else {
                    pureAllocated.add(e);
                }
            }
            final java.util.concurrent.atomic.AtomicBoolean riskStop =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            int done = 0;
            // 混合第一件先拉收银台（抢库存），再并发纯积分
            if (mixedFirst != null) {
                String benefitId = mixedFirst.optString("benefitId");
                int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
                ExchangeResult r = exchangeByBenefitId(benefitId,
                        mixedFirst.optString("name", benefitId), point, 100, false);
                if (r.kind == ExchangeKind.RISK) riskStop.set(true);
                if (r.kind == ExchangeKind.SUCCESS) done++;
                finishSecKillItem(mixedFirst, r);
            }
            if (!pureAllocated.isEmpty() && !riskStop.get()) {
                java.util.concurrent.ExecutorService exec =
                        java.util.concurrent.Executors.newFixedThreadPool(
                                Math.min(4, pureAllocated.size()));
                try {
                    java.util.List<java.util.concurrent.Future<ExchangeResult>> futures =
                            new java.util.ArrayList<>();
                    for (org.json.JSONObject e : pureAllocated) {
                        final String benefitId = e.optString("benefitId");
                        final String name = e.optString("name", benefitId);
                        final int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
                        futures.add(exec.submit(Log.wrapCallable(() -> {
                            if (riskStop.get()) {
                                return ExchangeResult.of(ExchangeKind.RISK, benefitId, name, point,
                                        "风控停池未提交");
                            }
                            ExchangeResult r = exchangeByBenefitId(benefitId, name, point, 100, false);
                            if (r.kind == ExchangeKind.RISK) riskStop.set(true);
                            return r;
                        })));
                    }
                    for (int i = 0; i < futures.size(); i++) {
                        ExchangeResult r = futures.get(i).get();
                        if (r.kind == ExchangeKind.SUCCESS) done++;
                        finishSecKillItem(pureAllocated.get(i), r);
                    }
                } finally {
                    exec.shutdown();
                }
            }
            MemberLog.exchangeNotice("许愿池秒杀[" + new java.text.SimpleDateFormat("MM-dd HH:mm",
                    java.util.Locale.CHINA).format(new java.util.Date(at)) + "] "
                    + (riskStop.get() ? "失败：风控停池" : "完成") + "，成功" + done + "个");
        } catch (Throwable t) {
            MemberLog.exchangeNotice("许愿池秒杀失败：处理异常（"
                    + t.getClass().getSimpleName() + "），本轮结果未确认");
            Log.err(TAG, "许愿池秒杀处理 err:", t);
        } finally {
            endExchangeRound();
        }
    }

    private static void finishSecKillItem(org.json.JSONObject e, ExchangeResult r) {
        if (r.kind == ExchangeKind.SUCCESS) {
            if ("once".equals(e.optString("mode", "once"))) {
                WishPool.remove(r.benefitId);
            } else {
                WishPool.setState(r.benefitId, "今日已完成");
            }
        }
        // 其余分类状态已由单品兑换落池；混合待付保留 pendingSince
    }

    /* ==================== 工具方法 ==================== */

    /** 计算今天下一个 HH:mm 的毫秒时间戳；已过则返回 0。 */
    private static long nextMillisOfHourMinute(String hhmm) {
        try {
            String[] hp = hhmm.split(":");
            if (hp.length < 2) {
                return 0;
            }
            int h = Integer.parseInt(hp[0].trim());
            int m = Integer.parseInt(hp[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) {
                return 0;
            }
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, h);
            c.set(Calendar.MINUTE, m);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long t = c.getTimeInMillis();
            if (t <= System.currentTimeMillis()) {
                return 0;
            }
            return t;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int parsePositive(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(s.trim()));
        } catch (Throwable t) {
            return 0;
        }
    }
}
