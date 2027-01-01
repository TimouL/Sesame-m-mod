package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.NotificationUtil;

/**
 * 游戏中心赚现金自动兑换红包（2027-01-01 用户定方案）：
 * 只抢 10 元档，库存每天 0 点刷新，独立线程蹲点，不走轮次任务。
 * 配置改了立刻生效：线程每分钟读一次开关，关了就不蹲。
 * 23:59:30 预热查金币与档位，金币不够不进；0 点后参数重新拿再提交。
 * 前 10 次只提交判结果不查库存；之后提交→判结果→查库存循环，
 * 有库存继续，无库存停；00:05 还没抢到停；风控受限立刻停。
 * 账号以当前登录为准，金币不够跳过，不切号。真钱，不能强制执行。
 */
public final class P2eExchangeSniper {

    private static final String GIT = "9e159d58cce04c13a";
    private static final String API_PAGE =
            "com.alipay.gamecenteruprod.biz.rpc.p2e.queryGoldExgPrizePage";
    private static final String API_EXCHANGE =
            "com.alipay.gamecenteruprod.biz.rpc.p2e.doGoldExchangePrize";
    private static final String API_HOME =
            "com.alipay.gamecenteruprod.biz.rpc.p2e.queryHomePage";
    private static final long NEED_GOLD = 100_000L;
    private static final int FAST_TRIES = 10;

    private static volatile Thread thread;
    private static volatile BooleanSupplier enabled;
    private static volatile IntSupplier intervalMs;

    private P2eExchangeSniper() {
    }

    /** 配置加载/变更时调用：开关开着就保证蹲点线程在跑。 */
    public static synchronized void ensureRunning(BooleanSupplier en, IntSupplier interval) {
        enabled = en;
        intervalMs = interval;
        if (thread != null && thread.isAlive()) {
            return;
        }
        thread = new Thread(P2eExchangeSniper::loop, "p2e-exchange-sniper");
        thread.setDaemon(true);
        thread.start();
    }

    private static void loop() {
        String lastFiredDay = "";
        while (true) {
            try {
                Thread.sleep(20_000L);
                if (enabled == null || !enabled.getAsBoolean()) {
                    continue;
                }
                Calendar now = Calendar.getInstance();
                int h = now.get(Calendar.HOUR_OF_DAY);
                int m = now.get(Calendar.MINUTE);
                int s = now.get(Calendar.SECOND);
                String day = now.get(Calendar.YEAR) + "-" + now.get(Calendar.DAY_OF_YEAR);
                // 23:59:30 预热，0 点开抢；同一天只抢一次
                if (h == 23 && m == 59 && s >= 30 && !day.equals(lastFiredDay)) {
                    lastFiredDay = day;
                    snipe();
                }
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                Log.printStackTrace("赚现金兑换蹲点异常", t);
            }
        }
    }

    private static void snipe() {
        // 预热：查金币，够才进
        JSONObject page = queryPage();
        long gold = goldOf(page);
        if (gold < NEED_GOLD) {
            Log.record("游戏中心🎮[自动兑换]金币不足[" + gold + "<" + NEED_GOLD + "]，今晚不抢");
            return;
        }
        if (riskHit()) {
            Log.record("游戏中心🎮[自动兑换]服务端业务受限，今晚不抢");
            return;
        }
        Log.record("游戏中心🎮[自动兑换]预热完成，金币" + gold + "，等0点抢10元档");
        // 等到 0 点整
        Calendar target = Calendar.getInstance();
        target.add(Calendar.DAY_OF_YEAR, 1);
        target.set(Calendar.HOUR_OF_DAY, 0);
        target.set(Calendar.MINUTE, 0);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);
        long wait = target.getTimeInMillis() - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
        }
        long deadline = target.getTimeInMillis() + 5 * 60_000L;
        int tries = 0;
        JSONObject prize = null;
        while (System.currentTimeMillis() < deadline) {
            if (enabled == null || !enabled.getAsBoolean()) {
                Log.record("游戏中心🎮[自动兑换]开关已关，停止抢");
                return;
            }
            // 0 点后参数重新拿：首轮和查库存时都重查档位页
            if (prize == null || tries >= FAST_TRIES) {
                page = queryPage();
                prize = tenYuanPrize(page);
                if (prize == null) {
                    Log.record("游戏中心🎮[自动兑换]未返回10元档，停止");
                    return;
                }
                if (tries >= FAST_TRIES
                        && !"CAN_EXG".equalsIgnoreCase(prize.optString("prizeStatus"))) {
                    Log.record("游戏中心🎮[自动兑换]10元档无库存，停止等明天");
                    NotificationUtil.notifyReward("赚现金自动兑换失败：10元档无库存，明天再抢", null);
                    return;
                }
            }
            tries++;
            if (exchange(prize)) {
                Log.record("游戏中心🎮[自动兑换]10元兑换成功，第" + tries + "次提交");
                NotificationUtil.notifyReward("赚现金自动兑换成功：10元红包已兑换", null);
                return;
            }
            sleepInterval();
        }
        Log.record("游戏中心🎮[自动兑换]00:05仍未抢到，停止等明天，共提交" + tries + "次");
        NotificationUtil.notifyReward("赚现金自动兑换失败：00:05仍未抢到，明天再抢", null);
    }

    private static void sleepInterval() {
        int base = intervalMs == null ? 500 : intervalMs.getAsInt();
        int jitter = ThreadLocalRandom.current().nextInt(-100, 101);
        try {
            Thread.sleep(Math.max(50, base + jitter));
        } catch (InterruptedException ignored) {
        }
    }

    private static JSONObject queryPage() {
        return rpc(API_PAGE, new JSONObject());
    }

    private static boolean riskHit() {
        JSONObject home = rpc(API_HOME, new JSONObject());
        JSONObject data = home == null ? null : home.optJSONObject("data");
        return data != null && (data.optBoolean("hitRiskControl")
                || data.optBoolean("hitFourControlLimit"));
    }

    private static long goldOf(JSONObject page) {
        JSONObject data = page == null ? null : page.optJSONObject("data");
        JSONObject asset = data == null ? null : data.optJSONObject("assetModuleVO");
        if (asset == null) {
            return -1;
        }
        try {
            return Long.parseLong(asset.optString("goldAmount", "-1"));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static JSONObject tenYuanPrize(JSONObject page) {
        JSONObject data = page == null ? null : page.optJSONObject("data");
        JSONObject module = data == null ? null : data.optJSONObject("cashExchangeModule");
        JSONArray prizes = module == null ? null : module.optJSONArray("prizes");
        if (prizes == null) {
            return null;
        }
        for (int i = 0; i < prizes.length(); i++) {
            JSONObject prize = prizes.optJSONObject(i);
            if (prize != null && "10".equals(prize.optString("prizeAmount"))) {
                return prize;
            }
        }
        return null;
    }

    private static boolean exchange(JSONObject prize) {
        JSONObject args = new JSONObject();
        try {
            args.put("outBizNo", prize.optString("outBizNo", ""));
            args.put("prizeConfigId", prize.optString("prizeConfigId", ""));
            args.put("sendSign", prize.optString("sendSign", ""));
            args.put("sendSignNew", prize.optString("sendSignNew", ""));
            args.put("withdrawalTierType", prize.optString("withdrawalTierType", ""));
        } catch (Throwable ignored) {
        }
        JSONObject resp = rpc(API_EXCHANGE, args);
        JSONObject data = resp == null ? null : resp.optJSONObject("data");
        return resp != null && resp.optBoolean("success") && data != null
                && "SUCCESS".equalsIgnoreCase(data.optString("exgStatus"));
    }

    private static JSONObject rpc(String api, JSONObject args) {
        try {
            args.put("__git", GIT);
            String resp = ApplicationHook.requestString(api, "[" + args + "]");
            return resp == null ? null : new JSONObject(resp);
        } catch (Throwable t) {
            Log.printStackTrace("赚现金兑换请求异常", t);
            return null;
        }
    }
}
