package io.github.aw1y2z.sesame.hook;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 局域网直达的鉴权频控（2026-12-20 确认稿）：同一来源鉴权连续失败满
 * {@link #MAX_CONSECUTIVE_FAILURES} 次，临时拒绝该来源 {@link #BLOCK_MS}，
 * 期间连正确令牌也不放行；鉴权成功即清掉该来源的失败计数。
 * <p>只管非回环来源。回环（adb forward / 本机脚本）不进频控：本机脚本拿着
 * 旧令牌轮询不该把自己锁死，正常请求量再大也不受影响——频控只数连续失败，
 * 不数请求数。确认框里对用户说的就是这一条，改阈值先对文案。
 */
final class HttpAuthGuard {

    static final int MAX_CONSECUTIVE_FAILURES = 5;
    static final long BLOCK_MS = 60_000L;
    /** 来源表上限：局域网里不该有这么多来源，超了清掉没被拒绝的，防内存被扫端口撑大 */
    private static final int MAX_TRACKED = 256;

    private static final class Entry {
        int consecutiveFailures;
        long blockedUntil;
    }

    private static final Map<String, Entry> ENTRIES = new HashMap<>();

    private HttpAuthGuard() {
    }

    /** 回环来源不进频控；取不到来源地址时也放行频控（令牌本身照样要验） */
    static boolean isLoopback(String remoteIp) {
        if (remoteIp == null || remoteIp.isEmpty()) {
            return true;
        }
        return remoteIp.startsWith("127.") || "::1".equals(remoteIp)
                || "0:0:0:0:0:0:0:1".equals(remoteIp);
    }

    /** 该来源现在是否处在临时拒绝期；过期即顺手清掉，下一次失败重新数 */
    static synchronized boolean isBlocked(String remoteIp) {
        if (isLoopback(remoteIp)) {
            return false;
        }
        Entry entry = ENTRIES.get(remoteIp);
        if (entry == null || entry.blockedUntil == 0L) {
            return false;
        }
        if (System.currentTimeMillis() >= entry.blockedUntil) {
            ENTRIES.remove(remoteIp);
            return false;
        }
        return true;
    }

    /** 记一次鉴权失败；刚满阈值被临时拒绝时记一条运行日志（拒绝期内不再记，防刷屏） */
    static synchronized void recordFailure(String remoteIp) {
        if (isLoopback(remoteIp) || isBlocked(remoteIp)) {
            return;
        }
        if (ENTRIES.size() >= MAX_TRACKED && !ENTRIES.containsKey(remoteIp)) {
            long now = System.currentTimeMillis();
            Iterator<Map.Entry<String, Entry>> it = ENTRIES.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue().blockedUntil <= now) {
                    it.remove();
                }
            }
            if (ENTRIES.size() >= MAX_TRACKED) {
                return;
            }
        }
        Entry entry = ENTRIES.get(remoteIp);
        if (entry == null) {
            entry = new Entry();
            ENTRIES.put(remoteIp, entry);
        }
        entry.consecutiveFailures++;
        if (entry.consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            entry.consecutiveFailures = 0;
            entry.blockedUntil = System.currentTimeMillis() + BLOCK_MS;
            Log.record("局域网调试：" + remoteIp + " 鉴权连续失败 "
                    + MAX_CONSECUTIVE_FAILURES + " 次，临时拒绝 " + (BLOCK_MS / 1000) + " 秒");
        }
    }

    /** 鉴权成功：连续失败清零，正常使用永远攒不到阈值 */
    static synchronized void recordSuccess(String remoteIp) {
        if (!isLoopback(remoteIp)) {
            ENTRIES.remove(remoteIp);
        }
    }
}
