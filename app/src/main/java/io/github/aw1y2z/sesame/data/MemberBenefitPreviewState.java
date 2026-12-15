package io.github.aw1y2z.sesame.data;

import org.json.JSONObject;

import java.io.File;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 批量提交弹窗实时预览状态（2026-12-15 定稿）：界面打开弹窗时经受控通道
 * {@code memberBenefitPreview} 请求宿主刷新，宿主拉真实积分余额与所选商品最新
 * 价格/库存/开抢时间后回写本文件（按账号分文件），弹窗轮询读并刷新显示。
 * 拿不到的字段一律用未知值（积分/库存 -1、价格空），界面标注以服务端为准，不编造数字；
 * 库里查不到的商品 found=false，界面标注疑似下架。
 */
public class MemberBenefitPreviewState {

    public static final String RUNNING = "running";
    public static final String DONE = "done";
    public static final String FAILED = "failed";

    public final String state;
    public final long startedAt;
    public final long finishedAt;
    /** 真实积分余额；-1 表示没拿到 */
    public final int pointBalance;
    public final String message;
    /** benefitId -> {found, name, point, yuan, grab, stock}；point/stock -1 表示未知 */
    public final JSONObject items;

    public MemberBenefitPreviewState(String state, long startedAt, long finishedAt,
                                     int pointBalance, String message, JSONObject items) {
        this.state = state;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.pointBalance = pointBalance;
        this.message = message == null ? "" : message;
        this.items = items == null ? new JSONObject() : items;
    }

    public boolean isRunning() {
        return RUNNING.equals(state);
    }

    public boolean isDone() {
        return DONE.equals(state);
    }

    public boolean isFailed() {
        return FAILED.equals(state);
    }

    private JSONObject item(String benefitId) {
        return benefitId == null ? null : items.optJSONObject(benefitId);
    }

    /** 宿主刷新后库里还能查到该商品；查不到=疑似下架 */
    public boolean foundOf(String benefitId) {
        JSONObject e = item(benefitId);
        return e != null && e.optBoolean("found", false);
    }

    /** 本次刷新没拿到该商品响应（网络/接口失败）：不判下架，界面标注以服务端为准 */
    public boolean unknownOf(String benefitId) {
        JSONObject e = item(benefitId);
        return e == null || e.optBoolean("unknown", false);
    }

    /** 最新积分价；-1 未知 */
    public int pointOf(String benefitId) {
        JSONObject e = item(benefitId);
        return e == null ? -1 : e.optInt("point", -1);
    }

    /** 最新现金价（混合支付）；空表示纯积分或未知 */
    public String yuanOf(String benefitId) {
        JSONObject e = item(benefitId);
        return e == null ? "" : e.optString("yuan", "");
    }

    /** 最新开抢时间戳；0 表示非秒杀或未知 */
    public long grabOf(String benefitId) {
        JSONObject e = item(benefitId);
        return e == null ? 0L : e.optLong("grab", 0L);
    }

    /** 最新库存；-1 未知（未知库存正常尝试） */
    public int stockOf(String benefitId) {
        JSONObject e = item(benefitId);
        return e == null ? -1 : e.optInt("stock", -1);
    }

    /** 读盘快照：无文件/损坏返回 null */
    public static MemberBenefitPreviewState readFresh(String userId) {
        try {
            File file = FileUtil.getMemberBenefitPreviewStateFile(userId);
            if (!file.exists() || !file.isFile()) {
                return null;
            }
            String text = FileUtil.readFromFile(file);
            if (StringUtil.isEmpty(text)) {
                return null;
            }
            JSONObject json = new JSONObject(text);
            return new MemberBenefitPreviewState(
                    json.optString("state", ""),
                    json.optLong("startedAt", 0L),
                    json.optLong("finishedAt", 0L),
                    json.optInt("pointBalance", -1),
                    json.optString("message", ""),
                    json.optJSONObject("items"));
        } catch (Throwable t) {
            return null;
        }
    }

    public static synchronized void markRunning(String userId) {
        persist(userId, new MemberBenefitPreviewState(RUNNING, System.currentTimeMillis(), 0L,
                -1, "", new JSONObject()));
    }

    public static synchronized void markDone(String userId, int pointBalance, JSONObject items) {
        MemberBenefitPreviewState cur = readFresh(userId);
        persist(userId, new MemberBenefitPreviewState(DONE,
                cur == null ? 0L : cur.startedAt, System.currentTimeMillis(),
                pointBalance, "", items));
    }

    public static synchronized void markFailed(String userId, String message) {
        MemberBenefitPreviewState cur = readFresh(userId);
        persist(userId, new MemberBenefitPreviewState(FAILED,
                cur == null ? 0L : cur.startedAt, System.currentTimeMillis(),
                -1, message == null ? "" : message, new JSONObject()));
    }

    private static void persist(String userId, MemberBenefitPreviewState s) {
        try {
            JSONObject json = new JSONObject();
            json.put("state", s.state);
            json.put("startedAt", s.startedAt);
            json.put("finishedAt", s.finishedAt);
            json.put("pointBalance", s.pointBalance);
            json.put("message", s.message);
            json.put("items", s.items);
            FileUtil.write2File(json.toString(2), FileUtil.getMemberBenefitPreviewStateFile(userId));
        } catch (Throwable ignored) {
        }
    }
}
