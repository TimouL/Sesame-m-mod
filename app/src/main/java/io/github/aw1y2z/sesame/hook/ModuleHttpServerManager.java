package io.github.aw1y2z.sesame.hook;

import org.json.JSONObject;

import java.io.IOException;
import java.net.BindException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

import fi.iki.elonen.NanoHTTPD;
import io.github.aw1y2z.sesame.util.Log;

/**
 * HTTP 服务管理器（单例）：只允许宿主主进程启动，端口按 Android user 固定，
 * 局域网直达随开关热重绑（2026-12-20 确认稿）。
 * <p>端口：主应用（user 0）8080、分身（user 999）8081，其它 user 用 8081+userId，
 * 主应用和分身从此不抢同一个端口。首选端口被占就自动顺延，最多试
 * {@link #MAX_PORT_TRIES} 个；全绑不上如实报不可用，不拿旧端口假装。
 * <p>两个监听实例，同一套路由、同一个令牌：
 * <ul>
 *   <li>回环 127.0.0.1 常驻。受控通道（/status、/execute 等）本来就靠它，
 *       抓包关着也不能停——停了是把原有能力改没。抓包关时 /debugHandler
 *       照样被抓包开关挡成 403，界面也不显示端口。</li>
 *   <li>局域网只在「抓包记录」和「局域网直达」都开时才监听，任一关掉立刻
 *       停掉。IP 变了（切 Wi-Fi、路由器重分地址）由 15 秒心跳那一轮对齐，
 *       不用重启进程。</li>
 * </ul>
 * 状态变化记一条运行日志并进主进程抓包心跳，界面据心跳显示实际端口。
 */
public class ModuleHttpServerManager {

    private static final ModuleHttpServerManager INSTANCE = new ModuleHttpServerManager();

    /** 首选端口被占时最多试几个端口（含首选），如分身 8081–8090 */
    static final int MAX_PORT_TRIES = 10;
    /** 局域网全段端口绑不上后的重试间隔：不跟着 15 秒心跳反复停启回环 */
    private static final long LAN_BIND_RETRY_MS = 5 * 60_000L;

    // 状态词进心跳，界面按它选文案；改名必须同步改 MiuixMainActivity 的抓包卡
    static final String STATE_NOT_STARTED = "not_started";
    static final String STATE_RUNNING = "running";
    static final String STATE_BIND_FAILED = "bind_failed";
    static final String STATE_TOKEN_UNAVAILABLE = "token_unavailable";
    static final String LAN_OFF = "off";
    static final String LAN_CAPTURE_OFF = "capture_off";
    static final String LAN_RUNNING = "running";
    static final String LAN_NO_ADDRESS = "no_address";
    static final String LAN_BIND_FAILED = "bind_failed";

    private ModuleHttpServer loopbackServer;
    private ModuleHttpServer lanServer;
    /** 实际绑上的端口（回环与局域网同一个）；0 = 现在没绑上 */
    private int port;
    /** 局域网实际绑的地址，没绑局域网时为空串 */
    private String lanAddress = "";
    private String state = STATE_NOT_STARTED;
    private String lanState = LAN_OFF;
    /** runInit 调过 startIfNeeded 才算请求启动；心跳的对齐不抢在初始化前面起服务 */
    private boolean requested;
    private String tokenUsed = "";
    private boolean lastCaptureOn;
    private boolean lastLanOn;
    /** 上次局域网绑定失败的「地址」与时间：地址没变且没到重试时间就不重试 */
    private String lanFailedAddress = "";
    private long lanRetryAt;
    /** 上次记进运行日志的状态指纹：只在真变化时记一条，15 秒对齐不刷屏 */
    private String loggedKey = "";
    /** 非被占的绑定异常只记一次堆栈：15 秒重试不该把异常日志刷满，成功后重新允许记 */
    private boolean bindStackLogged;

    private ModuleHttpServerManager() {
    }

    public static ModuleHttpServerManager getInstance() {
        return INSTANCE;
    }

    /** Android user id：主应用 0、分身 999。保活那边的现成算法（uid / 100000） */
    static int androidUserId() {
        return android.os.Process.myUid() / 100000;
    }

    /**
     * 按 user 固定的首选端口：0→8080、999→8081，其它→8081+userId
     * （user 10 就是 8091）。userId 异常（负数或大到端口溢出）兜底 8082，
     * 真被占还有顺延接着。
     */
    static int preferredPort(int userId) {
        if (userId == 0) {
            return 8080;
        }
        if (userId == 999) {
            return 8081;
        }
        if (userId < 0 || userId > 10000) {
            return 8082;
        }
        return 8081 + userId;
    }

    /**
     * 请求启动（仅主进程），然后立刻按当前开关对齐一次。
     * 重复调用不重启已在跑的监听：切号重载会再走这里，端口不能跟着跳。
     */
    public synchronized void startIfNeeded(String secretToken, String currentProcessName,
                                           String mainProcessName,
                                           boolean captureOn, boolean lanOn) {
        if (currentProcessName == null || !currentProcessName.equals(mainProcessName)) {
            return;
        }
        requested = true;
        syncLocked(secretToken, captureOn, lanOn);
    }

    /**
     * 按当前开关和网络状态对齐监听：开关变化（reloadConfig）和 15 秒心跳都调它。
     * 没请求启动过就什么都不做，服务时机保持原样（登录初始化时才起）。
     */
    public synchronized void sync(String secretToken, boolean captureOn, boolean lanOn) {
        if (!requested) {
            return;
        }
        syncLocked(secretToken, captureOn, lanOn);
    }

    private void syncLocked(String secretToken, boolean captureOn, boolean lanOn) {
        lastCaptureOn = captureOn;
        lastLanOn = lanOn;
        String token = secretToken == null ? "" : secretToken;
        if (token.isEmpty()) {
            // 空令牌的服务只会全盘 401，还占着端口让界面误报在跑：不如实停掉报不可用
            stopBoth();
            state = STATE_TOKEN_UNAVAILABLE;
            lanState = lanOn && captureOn ? LAN_BIND_FAILED : inactiveLanState(captureOn, lanOn);
            logIfChanged();
            return;
        }
        if (!token.equals(tokenUsed)) {
            // 令牌变了必须换监听实例，旧实例里各路由还攥着旧令牌
            stopBoth();
            tokenUsed = token;
            lanFailedAddress = "";
        }

        boolean wantLan = captureOn && lanOn;
        String lanIp = wantLan ? detectLanAddress() : null;

        if (loopbackServer != null && !loopbackServer.isAlive()) {
            stopBoth();
        }
        if (lanServer != null && !lanServer.isAlive()) {
            stopLan();
            lanState = LAN_BIND_FAILED;
        }

        if (loopbackServer == null) {
            bindFromScratch(lanIp, captureOn, lanOn);
        } else if (!wantLan) {
            stopLan();
            lanState = inactiveLanState(captureOn, lanOn);
            lanFailedAddress = "";
        } else if (lanIp == null) {
            stopLan();
            lanState = LAN_NO_ADDRESS;
            lanFailedAddress = "";
        } else if (lanServer != null && lanIp.equals(lanAddress)) {
            lanState = LAN_RUNNING;
        } else if (lanIp.equals(lanFailedAddress)
                && System.currentTimeMillis() < lanRetryAt) {
            // 刚确认全段绑不上：回环照常跑，到点或地址变了再试
            stopLan();
            lanState = LAN_BIND_FAILED;
        } else {
            // 要绑局域网、或 IP 变了要换地址：先在当前端口上试
            stopLan();
            try {
                lanServer = bind(lanIp, port);
                lanAddress = lanIp;
                lanState = LAN_RUNNING;
                lanFailedAddress = "";
            } catch (BindException e) {
                // 局域网那面这个端口被别人占了：回环跟着一起顺延，两面保持同端口
                stopBoth();
                bindFromScratch(lanIp, captureOn, lanOn);
            } catch (Exception e) {
                logBindStack("局域网调试监听启动失败 " + lanIp + ":" + port, e);
                lanState = LAN_BIND_FAILED;
                lanFailedAddress = lanIp;
                lanRetryAt = System.currentTimeMillis() + LAN_BIND_RETRY_MS;
            }
        }
        logIfChanged();
    }

    /**
     * 从首选端口开始找能用的：回环必须绑上，要局域网时同端口的局域网也必须绑上，
     * 任一面被占就顺延下一个。带局域网全段都失败时退回只绑回环——
     * 局域网不可用不能连累本机，确认稿那句「本机仍可用」就是这条。
     */
    private void bindFromScratch(String lanIp, boolean captureOn, boolean lanOn) {
        int preferred = preferredPort(androidUserId());
        if (lanIp != null && tryBindRange(preferred, lanIp)) {
            state = STATE_RUNNING;
            bindStackLogged = false;
            lanState = LAN_RUNNING;
            lanFailedAddress = "";
            return;
        }
        boolean lanBindFailed = lanIp != null;
        if (tryBindRange(preferred, null)) {
            state = STATE_RUNNING;
            bindStackLogged = false;
            if (lanBindFailed) {
                lanState = LAN_BIND_FAILED;
                lanFailedAddress = lanIp;
                lanRetryAt = System.currentTimeMillis() + LAN_BIND_RETRY_MS;
            } else if (captureOn && lanOn) {
                lanState = LAN_NO_ADDRESS;
            } else {
                lanState = inactiveLanState(captureOn, lanOn);
            }
            return;
        }
        port = 0;
        state = STATE_BIND_FAILED;
        lanState = captureOn && lanOn ? LAN_BIND_FAILED : inactiveLanState(captureOn, lanOn);
    }

    /** 试 preferred 起的 {@link #MAX_PORT_TRIES} 个端口；lanIp 非空时两面都要绑上才算成 */
    private boolean tryBindRange(int preferred, String lanIp) {
        for (int i = 0; i < MAX_PORT_TRIES; i++) {
            int candidate = preferred + i;
            ModuleHttpServer loopback;
            try {
                loopback = bind("127.0.0.1", candidate);
            } catch (BindException e) {
                continue;
            } catch (Exception e) {
                logBindStack("HTTP 服务启动失败 127.0.0.1:" + candidate, e);
                return false;
            }
            if (lanIp == null) {
                loopbackServer = loopback;
                port = candidate;
                return true;
            }
            try {
                lanServer = bind(lanIp, candidate);
                loopbackServer = loopback;
                lanAddress = lanIp;
                port = candidate;
                return true;
            } catch (BindException e) {
                loopback.stop();
            } catch (Exception e) {
                // 不是被占（权限/系统限制之类）：换端口也没用，留给上层退回只绑回环
                logBindStack("局域网调试监听启动失败 " + lanIp + ":" + candidate, e);
                loopback.stop();
                return false;
            }
        }
        return false;
    }

    /** 局域网没在监听的真实原因：开关本身关着，还是开着被抓包关着压住 */
    private static String inactiveLanState(boolean captureOn, boolean lanOn) {
        if (!lanOn) {
            return LAN_OFF;
        }
        return captureOn ? LAN_OFF : LAN_CAPTURE_OFF;
    }

    private void logBindStack(String what, Exception e) {
        if (!bindStackLogged) {
            bindStackLogged = true;
            Log.printStackTrace(what, e);
        }
    }

    private ModuleHttpServer bind(String host, int bindPort) throws IOException {
        ModuleHttpServer server = new ModuleHttpServer(host, bindPort, tokenUsed);
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
        return server;
    }

    private void stopLan() {
        if (lanServer != null) {
            try {
                lanServer.stop();
            } catch (Throwable ignored) {
            }
            lanServer = null;
        }
        lanAddress = "";
    }

    private void stopBoth() {
        stopLan();
        if (loopbackServer != null) {
            try {
                loopbackServer.stop();
            } catch (Throwable ignored) {
            }
            loopbackServer = null;
        }
        port = 0;
    }

    /**
     * 当前状态进主进程抓包心跳。带上宿主当时读到的两个开关，界面拿它和
     * 本地开关对：对不上说明开关还没同步到主进程，显示同步中，不拿旧地址假装。
     */
    public synchronized JSONObject snapshot() {
        JSONObject json = new JSONObject();
        try {
            int userId = androidUserId();
            json.put("state", state);
            json.put("userId", userId);
            json.put("preferredPort", preferredPort(userId));
            json.put("port", port);
            json.put("rolled", port != 0 && port != preferredPort(userId));
            json.put("loopback", loopbackServer != null ? "127.0.0.1" : "");
            json.put("lanState", lanState);
            json.put("lanAddress", lanAddress);
            json.put("captureOn", lastCaptureOn);
            json.put("lanOn", lastLanOn);
        } catch (Throwable ignored) {
            // 心跳少几个字段只影响界面显示（会如实显示端口未知）
        }
        return json;
    }

    /** 状态真变化才记一条运行日志：启动、顺延、局域网开/关/换地址、绑不上都算 */
    private void logIfChanged() {
        String key = state + "|" + port + "|" + lanState + "|" + lanAddress;
        if (key.equals(loggedKey)) {
            return;
        }
        loggedKey = key;
        int userId = androidUserId();
        int preferred = preferredPort(userId);
        String who = userId == 0 ? "主应用" : (userId == 999 ? "分身" : "user " + userId);
        if (STATE_TOKEN_UNAVAILABLE.equals(state)) {
            Log.record("HTTP 服务未启动：鉴权令牌不可用（" + who + "），PC 调试不可用");
            return;
        }
        if (STATE_BIND_FAILED.equals(state)) {
            Log.record("HTTP 服务启动失败：端口 " + preferred + "–" + (preferred + MAX_PORT_TRIES - 1)
                    + " 都绑不上（" + who + "），PC 调试不可用，15 秒后自动再试");
            return;
        }
        if (!STATE_RUNNING.equals(state)) {
            return;
        }
        StringBuilder line = new StringBuilder("HTTP 服务监听 127.0.0.1:").append(port)
                .append("（").append(who);
        if (port != preferred) {
            line.append("，").append(preferred).append(" 被占顺延");
        }
        line.append("）");
        if (LAN_RUNNING.equals(lanState)) {
            line.append("，局域网调试已开 ").append(lanAddress).append(":").append(port);
        } else if (LAN_NO_ADDRESS.equals(lanState)) {
            line.append("，局域网调试不可用（没拿到局域网地址），本机仍可用");
        } else if (LAN_BIND_FAILED.equals(lanState)) {
            line.append("，局域网调试不可用（局域网地址绑不上），本机仍可用");
        } else if (LAN_CAPTURE_OFF.equals(lanState)) {
            line.append("，局域网直达开着但抓包关着，局域网未监听");
        } else {
            line.append("，局域网调试关");
        }
        Log.record(line.toString());
    }

    /**
     * 挑局域网 IPv4：只要内网地址（10/172.16–31/192.168），Tailscale 的
     * 100.x 和代理 TUN 的 198.18.x 天然不在里面；蜂窝接口（rmnet 等）
     * 拿的也是内网地址，必须按名字排掉，否则没 Wi-Fi 时会把运营商
     * 内网地址当局域网报出去。Wi-Fi 优先，其次有线、热点，其余兜底。
     * 没合适的返回 null，界面如实报没拿到局域网地址。
     */
    static String detectLanAddress() {
        String best = null;
        int bestRank = Integer.MAX_VALUE;
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                String name = iface.getName() == null ? "" : iface.getName().toLowerCase();
                int rank = interfaceRank(name);
                if (rank < 0 || !iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!(address instanceof Inet4Address) || !address.isSiteLocalAddress()) {
                        continue;
                    }
                    if (rank < bestRank) {
                        bestRank = rank;
                        best = address.getHostAddress();
                    }
                }
            }
        } catch (Throwable t) {
            Log.i("局域网地址探测失败: " + t);
        }
        return best;
    }

    /** 接口优先级，-1 = 不用（蜂窝/隧道/VPN/虚拟）。名字按 Android 常见命名 */
    private static int interfaceRank(String name) {
        if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("pdp")
                || name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("vpn")
                || name.startsWith("dummy") || name.startsWith("clat") || name.startsWith("ipsec")
                || name.startsWith("tailscale") || name.startsWith("wg")) {
            return -1;
        }
        if (name.startsWith("wlan") || name.startsWith("swlan")) {
            return 0;
        }
        if (name.startsWith("eth")) {
            return 1;
        }
        if (name.startsWith("ap")) {
            return 2;
        }
        return 3;
    }
}
