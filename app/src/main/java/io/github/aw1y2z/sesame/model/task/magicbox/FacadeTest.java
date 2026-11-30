package io.github.aw1y2z.sesame.model.task.magicbox;

import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 临时测试代码（0.1845）：手动调一次 facade，看回不回 playingBizId。
 * <p>0.1846 加自动触发：定时整轮在天天2上自动跑一次（手动执行广播到不了宿主，
 * 见 FACADE_AUTO_TEST_01846_SPEC.md）。只回答“mod 自己的 RPC 桥能不能调通
 * {@code com.alipay.adexchange.ad.facade.xlightPlugin}”这一个问题；
 * 绝对不调 {@code interaction.finish}。验证完就删。
 * <p>触发：① 魔盒执行任务面板里只勾“测试 facade（一次）”；② 定时整轮在天天2上自动跑一次。
 */
public final class FacadeTest {

    private static final String TAG = "FacadeTest";
    private static final String OP = "com.alipay.adexchange.ad.facade.xlightPlugin";

    /** 自动触发的持久化一次性标记（Status 当日 flag，按账号、按天）。 */
    public static final String AUTO_DONE_FLAG = "facadeAutoTestDone";

    /** 响应是约 200KB 的 JSON 字符串，全解析太重，正则找 playingBizId 更稳。 */
    private static final Pattern PLAYING_BIZ_ID = Pattern.compile("\"playingBizId\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ERR_CODE = Pattern.compile("\"errCode\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ERR_MSG = Pattern.compile("\"errMsg\"\\s*:\\s*\"([^\"]+)\"");

    /**
     * 只在“收到响应并记了结论”后置 true；响应为空或抛异常不置，允许重试。
     * 进程内一次：重启支付宝后会重置，但这本来就是一次性测试。
     */
    private static volatile boolean done = false;

    private FacadeTest() {
    }

    /**
     * 调一次 facade 并记结论。
     *
     * @return true = 已收到响应并记了结论（PASS 或 FAIL 无 playingBizId），
     * 此时进程内一次性保护与持久化标记都可置位；false = 响应为空或抛异常，未置位，允许重试
     */
    public static boolean runOnce() {
        if (done) {
            Log.i(TAG, "FacadeTest 已执行过一次，不再重复");
            return true;
        }
        String session = buildSession();
        String params = buildParams(session);
        String account = maskedAccount();
        String resp;
        try {
            resp = ApplicationHook.requestString(OP, params);
        } catch (Throwable t) {
            // 不置 done，允许重试
            Log.i(TAG, "FacadeTest FAIL 账号=" + account + " session=" + session + " 原因=调用抛异常:" + t);
            return false;
        }
        if (resp == null || resp.isEmpty()) {
            // 不置 done，允许重试
            Log.i(TAG, "FacadeTest FAIL 账号=" + account + " session=" + session + " 原因=响应为空");
            return false;
        }
        done = true;
        Matcher m = PLAYING_BIZ_ID.matcher(resp);
        if (m.find()) {
            Log.i(TAG, "FacadeTest PASS playingBizId=" + m.group(1)
                    + " 账号=" + account + " session=" + session + " 响应长度=" + resp.length());
        } else {
            String head = resp.length() > 500 ? resp.substring(0, 500) : resp;
            Log.i(TAG, "FacadeTest FAIL 账号=" + account + " session=" + session
                    + " 原因=响应里无playingBizId " + extractCode(resp)
                    + " 响应长度=" + resp.length() + " 响应前500字符=" + head);
        }
        return true;
    }

    /** 自动触发跑过了没有（持久化标记，按账号、按天）。 */
    public static boolean autoDone() {
        return Status.hasFlagToday(AUTO_DONE_FLAG);
    }

    /** 自动触发跑完且拿到响应后置位。 */
    public static void markAutoDone() {
        Status.flagToday(AUTO_DONE_FLAG);
    }

    /** session 现拼：u_ + 5 个随机小写字母数字 + _ + 毫秒时间戳的 16 进制（抓到的例子：u_vns48_1a22f9c8322）。 */
    private static String buildSession() {
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        Random r = new Random();
        StringBuilder sb = new StringBuilder("u_");
        for (int i = 0; i < 5; i++) {
            sb.append(chars.charAt(r.nextInt(chars.length())));
        }
        sb.append('_').append(Long.toHexString(System.currentTimeMillis()));
        return sb.toString();
    }

    /**
     * 参数照抄 2026-12-01 11:18 分身轮次抓到的真实 facade 请求，只换 session。
     * spaceCode BABA_FARM_TASK_task_70000 / unionAppId / 版本号 / pageUrl 原样。
     */
    private static String buildParams(String session) {
        return "[{\"positionRequest\":{\"extMap\":{},\"referInfo\":{},\"searchInfo\":{},"
                + "\"spaceCode\":\"BABA_FARM_TASK_task_70000\"},"
                + "\"sdkPageInfo\":{\"adComponentType\":\"FEEDS\",\"adComponentVersion\":\"4.28.66\","
                + "\"enableFusion\":true,\"networkType\":\"WIFI\","
                + "\"pageFrom\":\"ch_url-https://render.alipay.com/p/yuyan/180020010001263018/game.html\","
                + "\"pageNo\":1,"
                + "\"pageUrl\":\"https://render.alipay.com/p/yuyan/180020010001256918/multi-stage-task.html?caprMode=sync&spaceCodeFeeds=BABA_FARM_TASK_task_70000&usePlayLink=true\","
                + "\"session\":\"" + session + "\","
                + "\"unionAppId\":\"2060090000304921\",\"usePlayLink\":\"true\","
                + "\"xlightRuntimeSDKversion\":\"4.28.66\",\"xlightSDKType\":\"h5\",\"xlightSDKVersion\":\"4.28.66\"}}]";
    }

    /** 只记后 4 位，不记完整 uid。 */
    private static String maskedAccount() {
        try {
            String uid = UserIdMap.getCurrentUid();
            if (uid == null || uid.length() < 4) {
                return "未知";
            }
            return "****" + uid.substring(uid.length() - 4);
        } catch (Throwable t) {
            return "未知";
        }
    }

    private static String extractCode(String resp) {
        Matcher c = ERR_CODE.matcher(resp);
        Matcher m = ERR_MSG.matcher(resp);
        String code = c.find() ? c.group(1) : "?";
        String msg = m.find() ? m.group(1) : "?";
        return "errCode=" + code + " errMsg=" + msg;
    }
}
