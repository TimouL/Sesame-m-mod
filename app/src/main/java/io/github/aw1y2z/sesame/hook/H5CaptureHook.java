package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.data.AppConfig;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
* 临时诊断代码：只读记录 H5/WebView 层请求的 URL + HTTP 方法。
*
* <p>背景：0.1834 的:lite 探针只能看到小程序 my.httpRequest 流量；冲鸭「点击3个商品」
* 任务页是 H5 外链（u.alipay.cn，linkType=OPEN_URL），页面里的商品加载走 WebView XHR，
* 不经过 MINI hook，所以任务页内一次请求都看不到。诊断完成后本文件与 ApplicationHook
* 里的安装调用整体移除，不留常驻代码。
*
* <p>Hook 点实测依据（真机支付宝 base.apk，classes10.dex，androguard 核对）：
* <ul>
* <li>{@code com.alipay.mobile.nebula.webview.APWebView} 不继承
* {@code android.webkit.WebView}（父类就是 {@code Object}），它有自己的
* {@code loadUrl(String)} / {@code loadUrl(String, Map)} /
* {@code setWebViewClient(APWebViewClient)}；</li>
* <li>{@code com.alipay.mobile.nebula.webview.APWebViewClient} 不继承
* {@code android.webkit.WebViewClient}（父类就是 {@code Object}），它声明了
* {@code shouldInterceptRequest(APWebView, APWebResourceRequest)} 与
* {@code shouldInterceptRequest(APWebView, String)} 两个重载；</li>
* <li>{@code APWebResourceRequest} 有 {@code getUrl()}（返回 {@code android.net.Uri}）、
* {@code getMethod()}，与系统 {@code WebResourceRequest} 同名。</li>
* </ul>
* 所以只 hook 系统 WebView 类会漏掉 Nebula 路径：Layer 1/2 都要把 APWebView /
* APWebViewClient 也挂上。{@code com.alipay.mywebview.sdk.WebView} 不在 base.apk 里，
* 按名探测、缺失跳过（PuzzleCaptchaHook 的做法）。
*
* <p>只读：before-hook 只记 URL/方法，不读响应体、不改返回值、不阻塞请求。
* {@code shouldInterceptRequest} 跑在 IO 线程，日志必须轻。开关复用日志页「抓包记录」
* （{@code AppConfig.enableDebugLog}），不新增设置项。过滤复用
* {@code MiniProgramHook.isGameApi}（埋点/监控/CDN 与静态资源不记），防止刷屏。
* 注意：请求头不记（可能含 Cookie 等敏感信息），第一版只要 URL 就够诊断。
*/
public final class H5CaptureHook {

private H5CaptureHook() {
}

/** 可能承载 H5 页的 WebView 类：系统 + 支付宝自带 + Nebula，逐个尝试，缺失跳过。 */
private static final String[] WEBVIEW_CLASSES = {
"android.webkit.WebView",
"com.alipay.mywebview.sdk.WebView",
"com.alipay.mobile.nebula.webview.APWebView"
};

/** Nebula 的 WebViewClient 类：setWebViewClient 之前就已设置时，直接按类名兜底挂一次。 */
private static final String NEBULA_WEBVIEW_CLIENT_CLASS =
"com.alipay.mobile.nebula.webview.APWebViewClient";

/** 单条日志最大长度，与 MiniProgramHook 一致。 */
private static final int MAX_LOG_LEN = 20000;

/** 已挂 loadUrl / setWebViewClient 的 WebView 类名去重；已挂 shouldInterceptRequest 的 client 类名去重。 */
private static final Set<String> hookedLoadUrlClasses =
Collections.synchronizedSet(new HashSet<String>());
private static final Set<String> hookedSetClientClasses =
Collections.synchronizedSet(new HashSet<String>());
private static final Set<String> hookedClientClasses =
Collections.synchronizedSet(new HashSet<String>());

/** loadClass 延迟监听是否已装（每进程只装一次）。 */
private static volatile boolean deferredHookInstalled = false;

private static volatile ClassLoader sClassLoader = null;
private static volatile String sProcessName = "";

/** 已安装的 unhook 句柄，便于「抓包记录」关闭时卸载。 */
private static final List<XC_MethodHook.Unhook> sUnhooks =
Collections.synchronizedList(new ArrayList<XC_MethodHook.Unhook>());

/**
* 安装 H5 抓包 hook。开关沿用日志页「抓包记录」，未开启时直接返回。
* WebView 类在 attach 时未必已加载，缺失的交给 loadClass 监听补装。
*/
public static synchronized void install(ClassLoader classLoader, String processName) {
sClassLoader = classLoader;
sProcessName = processName == null? "": processName;
// 常驻钩子（2026-12-15）：开关决定记不记，开启立即生效
tryHookAll();
installDeferredHook();
Log.debug("H5抓包已安装，抓包开关=" + h5DebugEnabled() + " 进程=" + sProcessName);
}

/** 常驻钩子是否真装上：延迟监听或任一 WebView 钩子装上才算，供心跳如实上报 */
public static boolean isInstalled() {
return deferredHookInstalled || !sUnhooks.isEmpty();
}

/** 卸载已安装的 hook；「抓包记录」关闭时调用。 */
public static synchronized void uninstall() {
synchronized (sUnhooks) {
for (XC_MethodHook.Unhook unhook: sUnhooks) {
try {
unhook.unhook();
} catch (Throwable ignored) {
}
}
sUnhooks.clear();
}
hookedLoadUrlClasses.clear();
hookedSetClientClasses.clear();
hookedClientClasses.clear();
deferredHookInstalled = false;
}

/** 对已加载的 WebView 类挂 Layer 1 + Layer 2 入口；缺失的类交给 loadClass 监听补装。 */
private static void tryHookAll() {
for (String className: WEBVIEW_CLASSES) {
try {
Class<?> clazz = XHelpers.findClassIfExists(className, sClassLoader);
if (clazz!= null) {
hookWebViewClass(clazz);
}
} catch (Throwable ignored) {
}
}
// 兜底：client 可能在 setWebViewClient 挂钩前就已设置，直接按类名挂一次
try {
Class<?> clientClazz = XHelpers.findClassIfExists(NEBULA_WEBVIEW_CLIENT_CLASS, sClassLoader);
if (clientClazz!= null) {
hookClientClass(clientClazz);
}
} catch (Throwable ignored) {
}
}

private static void hookWebViewClass(Class<?> clazz) {
hookLoadUrl(clazz);
hookSetWebViewClient(clazz);
}

/**
* Layer 1 — WebView.loadUrl（页面导航兜底）：只记 URL，拿到 u.alipay.cn 短链的
* 跳转目标与最终页面 URL。照抄 PuzzleCaptchaHook.hookH5RiskUrl 的挂法。
*/
private static void hookLoadUrl(Class<?> clazz) {
if (!hookedLoadUrlClasses.add(clazz.getName())) {
return;
}
XC_MethodHook hook = new XC_MethodHook() {
@Override
protected void beforeHookedMethod(MethodHookParam p) {
try {
if (p.args == null || p.args.length == 0
||!(p.args[0] instanceof String)) {
return;
}
String url = (String) p.args[0];
// client 在钩子装上前就已设置时 setWebViewClient 等不到，loadUrl 时补挂已设 client 类
try {
Object client = XHelpers.callMethod(p.thisObject, "getWebViewClient");
if (client != null) hookClientClass(client.getClass());
} catch (Throwable ignored) {
}
if (!h5DebugEnabled() || !MiniProgramHook.isGameApi(url)) {
return;
}
logH5("loadUrl", url);
} catch (Throwable ignored) {
}
}
};
hookAllMethodsByName(clazz, "loadUrl", hook);
if (h5DebugEnabled()) {
Log.debug("WebView.loadUrl 已安装: " + clazz.getName() + " 进程=" + sProcessName);
}
}

/**
* Layer 2 入口 — WebView.setWebViewClient：拿到实际下发的 client 实例后，
* 对它的真实类挂 shouldInterceptRequest。不能直接 hook 基类 WebViewClient，
* 支付宝实际用的是子类（Nebula 是 APWebViewClient），基类方法被重写后 hook 不生效。
*/
private static void hookSetWebViewClient(Class<?> clazz) {
if (!hookedSetClientClasses.add(clazz.getName())) {
return;
}
XC_MethodHook hook = new XC_MethodHook() {
@Override
protected void afterHookedMethod(MethodHookParam p) {
try {
if (p.args == null || p.args.length == 0 || p.args[0] == null) {
return;
}
hookClientClass(p.args[0].getClass());
} catch (Throwable ignored) {
}
}
};
hookAllMethodsByName(clazz, "setWebViewClient", hook);
if (h5DebugEnabled()) {
Log.debug("WebView.setWebViewClient 已安装: " + clazz.getName() + " 进程=" + sProcessName);
}
}

/**
* Layer 2 主力 — 对实际 client 类沿继承链挂 shouldInterceptRequest（两个重载都按名挂，
* 不拼参数类型，Nebula 的是 (APWebView, APWebResourceRequest) / (APWebView, String)，
* 系统的是 (WebView, WebResourceRequest) / (WebView, String)）。
* before-hook 只读：记请求 URL 与方法，不读响应体、不改返回值。
*/
private static void hookClientClass(Class<?> clazz) {
Class<?> current = clazz;
while (current!= null && current!= Object.class) {
if (hookedClientClasses.add(current.getName())) {
hookAllMethodsByName(current, "shouldInterceptRequest", interceptHook);
}
current = current.getSuperclass();
}
}

private static final XC_MethodHook interceptHook = new XC_MethodHook() {
@Override
protected void beforeHookedMethod(MethodHookParam p) {
try {
if (!h5DebugEnabled() || p.args == null || p.args.length < 2) {
return;
}
String url = null;
String method = "?";
Object req = p.args[1];
if (req instanceof String) {
// 旧重载 (WebView, String)：只有 URL，没有方法信息
url = (String) req;
} else if (req!= null) {
// 新重载 (WebView, WebResourceRequest)：反射取 URL 与方法
url = reflectRequestUrl(req);
method = reflectRequestMethod(req);
}
if (url == null ||!MiniProgramHook.isGameApi(url)) {
return;
}
logH5(method, url);
} catch (Throwable ignored) {
}
}
};

/** 反射取请求 URL：APWebResourceRequest / WebResourceRequest 都有 getUrl()（返回 Uri）。 */
private static String reflectRequestUrl(Object req) {
try {
Object u = XHelpers.callMethod(req, "getUrl");
if (u instanceof String) {
return (String) u;
}
if (u!= null) {
return u.toString();
}
} catch (Throwable ignored) {
}
return null;
}

/** 反射取请求方法：APWebResourceRequest / WebResourceRequest 都有 getMethod()。 */
private static String reflectRequestMethod(Object req) {
try {
Object m = XHelpers.callMethod(req, "getMethod");
if (m instanceof String && ((String) m).length() > 0) {
return (String) m;
}
} catch (Throwable ignored) {
}
return "?";
}

/** 与 MINI 同一输出格式（时间/方法/参数/数据），方法行前缀改为 H5，以便与 MINI 行区分 grep。 */
private static void logH5(String method, String url) {
String line = "记录\n时间: " + System.currentTimeMillis()
+ "\n方法: H5 " + method + " " + clip(url)
+ "\n参数: \n数据: \n";
Log.capture("H5页面", line);
}

private static String clip(String s) {
if (s!= null && s.length() > MAX_LOG_LEN) {
return s.substring(0, MAX_LOG_LEN) + "...(truncated)";
}
return s;
}

/**
* 监听 ClassLoader.loadClass：WebView 类在 attach 时未必已加载，加载时动态补装 hook。
* 只对刚加载的类做名字比对，不做 findClass，避免 loadClass 递归。
*/
private static void installDeferredHook() {
if (deferredHookInstalled) {
return;
}
XC_MethodHook loadClassHook = new XC_MethodHook() {
@Override
protected void afterHookedMethod(MethodHookParam p) {
try {
Object result = p.getResult();
if (result instanceof Class) {
Class<?> clazz = (Class<?>) result;
if (isWebViewClass(clazz.getName())) {
hookWebViewClass(clazz);
}
}
} catch (Throwable ignored) {
}
}
};
try {
XC_MethodHook.Unhook u = XHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class, loadClassHook);
if (u != null) { addUnhook(u); deferredHookInstalled = true; }
} catch (Throwable ignored) {
}
try {
Class<?> baseDexClassLoader = XHelpers.findClassIfExists("dalvik.system.BaseDexClassLoader", null);
if (baseDexClassLoader!= null) {
XC_MethodHook.Unhook u = XHelpers.findAndHookMethod(baseDexClassLoader, "loadClass", String.class, loadClassHook);
if (u != null) { addUnhook(u); deferredHookInstalled = true; }
}
} catch (Throwable ignored) {
}
}

private static boolean isWebViewClass(String name) {
for (String webViewClass: WEBVIEW_CLASSES) {
if (webViewClass.equals(name)) {
return true;
}
}
return false;
}

/** 等价于 XposedBridge.hookAllMethods：遍历本类声明的同名方法逐个挂载。 */
private static int hookAllMethodsByName(Class<?> clazz, String methodName, XC_MethodHook callback) {
int count = 0;
for (Method m: clazz.getDeclaredMethods()) {
if (!m.getName().equals(methodName)) {
continue;
}
try {
m.setAccessible(true);
addUnhook(XHelpers.hookMember(m, callback));
count++;
} catch (Throwable ignored) {
}
}
return count;
}

/** 是否记录 H5 抓包：沿用日志页「抓包记录」开关，与 RPC/MINI 抓包一致。 */
private static boolean h5DebugEnabled() {
try {
return AppConfig.INSTANCE.getEnableDebugLog();
} catch (Throwable ignored) {
return false;
}
}

private static void addUnhook(XC_MethodHook.Unhook unhook) {
if (unhook!= null) {
sUnhooks.add(unhook);
}
}
}
