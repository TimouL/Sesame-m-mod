package io.github.aw1y2z.sesame.hook;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

/**
 * 真容器离屏探针：主进程写隐形标记，容器 Activity resume 时按 A/B 档改窗口属性；
 * lite 进程只读标记并按标记里的档位执行，标记过期后容器自行关闭。
 * A 档 = x 移出屏幕 + alpha=1f；B 档 = x=0 + alpha=0f；
 * S 档 = x=0 + lp.alpha=1f + SurfaceControl 层 alpha=0。
 */
public final class StealthProbe {

    private static final String MARKER = "sesame_stealth_until";
    private static volatile String processName = "?";
    private static volatile PowerManager.WakeLock probeWakeLock;
    private static volatile String lastSurfaceError = "";

    private StealthProbe() {
    }

    public static void install(ClassLoader classLoader, String proc) {
        processName = proc == null ? "?" : proc;
        try {
            XHelpers.findAndHookMethod("android.app.Instrumentation", classLoader,
                    "callActivityOnResume", Activity.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Activity activity = (Activity) param.args[0];
                                if (activity == null || !isContainer(activity)) {
                                    return;
                                }
                                long until = markerUntil(activity);
                                if (until <= System.currentTimeMillis()) {
                                    return;
                                }
                                Log.record("离屏探针[" + processName + "] 命中容器 "
                                        + activity.getClass().getSimpleName()
                                        + " 档位=" + markerMode(activity)
                                        + " 标记到期=" + until);
                                if (!"V".equals(markerMode(activity))) {
                                    hide(activity);
                                    postHide(activity, 80L);
                                    postHide(activity, 260L);
                                    postHide(activity, 700L);
                                    postHide(activity, 1500L);
                                }
                                watch(activity);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            installWindowFocusHook(classLoader);
            Log.record("离屏探针[" + processName + "] 已安装");
        } catch (Throwable ignored) {
        }
    }

    private static void installWindowFocusHook(ClassLoader classLoader) {
        try {
            XHelpers.findAndHookMethod("android.view.View", classLoader, "hasWindowFocus", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        View view = (View) param.thisObject;
                        if (view == null || !view.getClass().getName().contains("WebView")) {
                            return;
                        }
                        Context context = view.getContext();
                        if (context == null) {
                            return;
                        }
                        File marker = new File(context.getFilesDir(), MARKER);
                        if (!marker.exists()) {
                            return;
                        }
                        String text = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim();
                        int sep = text.indexOf('|');
                        long until = Long.parseLong(sep > 0 ? text.substring(0, sep) : text);
                        if (until > System.currentTimeMillis()) {
                            param.setResult(true);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            Log.record("离屏探针[" + processName + "] hasWindowFocus hook 已安装");
        } catch (Throwable t) {
            Log.record("离屏探针[" + processName + "] hasWindowFocus hook 安装失败 "
                    + t.getClass().getSimpleName());
        }
    }

    /** V 档专用虚拟屏：窗口留在该 display 上，不占主屏、不需 x 偏移。 */
    private static VirtualDisplay stealthDisplay;
    private static Surface stealthSurface;

    private static int ensureVirtualDisplay(Context context) {
        if (stealthDisplay != null && stealthDisplay.getDisplay() != null) {
            return stealthDisplay.getDisplay().getDisplayId();
        }
        DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) {
            return Display.DEFAULT_DISPLAY;
        }
        int w = context.getResources().getDisplayMetrics().widthPixels;
        int h = context.getResources().getDisplayMetrics().heightPixels;
        int dpi = context.getResources().getDisplayMetrics().densityDpi;
        try {
            // 用一张黑图占位的 ImageReader 作 surface，避免黑屏依赖主屏
            android.media.ImageReader reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 2);
            stealthSurface = reader.getSurface();
        } catch (Throwable ignored) {
            return Display.DEFAULT_DISPLAY;
        }
        // TRUSTED / ALWAYS_UNLOCKED 需要 ADD_TRUSTED_DISPLAY / ADD_ALWAYS_UNLOCKED_DISPLAY 系统权限，
        // 支付宝进程内会被 SecurityException 拒绝（实测），只能用 OWN_CONTENT_ONLY|PUBLIC。
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;
        try {
            stealthDisplay = dm.createVirtualDisplay("sesame_stealth", w, h, dpi, stealthSurface, flags);
        } catch (Throwable t) {
            Log.record("离屏探针 虚拟屏创建失败 " + t.getClass().getSimpleName() + " " + String.valueOf(t.getMessage()));
            return Display.DEFAULT_DISPLAY;
        }
        Display d = stealthDisplay.getDisplay();
        Log.record("离屏探针 虚拟屏已创建 id=" + (d == null ? -1 : d.getDisplayId()) + " " + w + "x" + h);
        return d == null ? Display.DEFAULT_DISPLAY : d.getDisplayId();
    }

    /** 开隐形并打开目标链接，lifetimeMs 后标记过期容器自关；mode 为 A/B/S/V。 */
    public static boolean openStealth(Context context, String url, long lifetimeMs, String mode) {
        try {
            String chosen = "S".equals(mode) || "B".equals(mode) || "V".equals(mode) ? mode : "A";
            long deadline = System.currentTimeMillis() + lifetimeMs;
            File file = new File(context.getFilesDir(), MARKER);
            Files.write(file.toPath(),
                    (deadline + "|" + chosen).getBytes(StandardCharsets.UTF_8));
            acquireWakeLock(context);
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if ("V".equals(chosen)) {
                int displayId = ensureVirtualDisplay(context);
                ActivityOptions opts = ActivityOptions.makeBasic();
                opts.setLaunchDisplayId(displayId);
                context.startActivity(intent, opts.toBundle());
            } else {
                context.startActivity(intent);
            }
            Log.record("离屏探针[" + processName + "] 已开隐形并打开链接，档位="
                    + chosen + "，窗口期 " + (lifetimeMs / 1000L) + " 秒");
            return true;
        } catch (Throwable t) {
            Log.record("离屏探针[" + processName + "] 打开失败 " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** 等页内签到按钮就绪并点击，让页内发带风控令牌的原版签到包；不主动 arm，交给页面级被动扫描。 */
    public static void triggerWanzhuanSignIn() {
        new Thread(() -> {
            try {
                boolean needSign = true;
                String signResp = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.signStatusQuery();
                if (signResp != null && !signResp.isEmpty()) {
                    JSONObject signInfo = new JSONObject(signResp).optJSONObject("signInfo");
                    if (signInfo != null) {
                        needSign = !signInfo.optBoolean("todaySignedFlag")
                                && "DO_SIGN".equals(signInfo.optString("buttonActionEnum", "DO_SIGN"));
                    }
                }
                String list = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.queryTaskList();
                java.util.List<JSONObject> browse = new java.util.ArrayList<>();
                org.json.JSONArray names = new org.json.JSONArray();
                java.util.Set<String> seenNames = new java.util.HashSet<>();
                if (list != null && !list.isEmpty()) {
                    org.json.JSONArray groups = new JSONObject(list).optJSONArray("taskGroupList");
                    if (groups != null) {
                        for (int g = 0; g < groups.length(); g++) {
                            org.json.JSONArray tasks = groups.optJSONObject(g).optJSONArray("taskList");
                            if (tasks == null) {
                                continue;
                            }
                            for (int i = 0; i < tasks.length(); i++) {
                                JSONObject t = tasks.optJSONObject(i);
                                if (t == null || !"VIEW_TASK".equals(t.optString("taskType"))
                                        || !"SIGNUP".equals(t.optString("taskAction"))) {
                                    continue;
                                }
                                browse.add(t);
                                for (String key : new String[]{"taskName", "taskDesc", "flowDescText"}) {
                                    String nm = t.optString(key);
                                    if (!nm.isEmpty() && seenNames.add(nm)) {
                                        names.put(nm);
                                    }
                                }
                            }
                        }
                    }
                }
                final boolean finalNeedSign = needSign;
                Log.record("离屏探针[" + processName + "] 前置决策 needSign=" + needSign
                        + " browse=" + browse.size() + " names=" + names.length());
                long deadline = System.currentTimeMillis() + 25_000L;
                boolean clicked = false;
                while (System.currentTimeMillis() < deadline) {
                    Activity activity = SimplePageManager.getTopActivity();
                    if (activity != null && !activity.isFinishing() && activity.getWindow() != null
                            && markerUntil(activity) > System.currentTimeMillis()) {
                        CountDownLatch latch = new CountDownLatch(1);
                        final boolean[] result = {false};
                        activity.runOnUiThread(() -> {
                            try {
                                View decor = activity.getWindow().getDecorView();
                                View web = findWebView(decor);
                                if (finalNeedSign) {
                                    View button = findSignInButton(decor);
                                    if (button != null) {
                                        button.performClick();
                                        result[0] = true;
                                        Log.record("离屏探针[" + processName + "] 已点击原生签到按钮");
                                        latch.countDown();
                                    } else if (web != null) {
                                        injectSignInClick(web, result, latch);
                                    } else {
                                        latch.countDown();
                                    }
                                } else if (web != null) {
                                    result[0] = true;
                                    injectBrowseClick(web, names, 3);
                                    latch.countDown();
                                } else {
                                    latch.countDown();
                                }
                            } catch (Throwable t) {
                                latch.countDown();
                            }
                        });
                        latch.await(2L, TimeUnit.SECONDS);
                        if (result[0]) {
                            clicked = true;
                            break;
                        }
                    }
                    Thread.sleep(500L);
                }
                if (!clicked) {
                    Log.record("离屏探针[" + processName + "] 签到入口未命中，回退浏览任务点击");
                    Activity activity = SimplePageManager.getTopActivity();
                    if (activity != null && activity.getWindow() != null) {
                        activity.runOnUiThread(() -> {
                            View web = findWebView(activity.getWindow().getDecorView());
                            if (web != null) {
                                injectBrowseClick(web, names, 3);
                            }
                        });
                    }
                }
                for (int i = 0; i < 15; i++) {
                    Thread.sleep(2000L);
                    String sr = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.signStatusQuery();
                    if (sr == null || sr.isEmpty()) {
                        continue;
                    }
                    JSONObject si = new JSONObject(sr).optJSONObject("signInfo");
                    if (si != null && (si.optBoolean("todaySignedFlag")
                            || !"DO_SIGN".equals(si.optString("buttonActionEnum", "DO_SIGN")))) {
                        Log.record("离屏探针[" + processName + "] 签到状态已翻转，等待窗口期稳定");
                        Thread.sleep(10000L);
                        break;
                    }
                }
                Log.record("离屏探针[" + processName + "] 前置任务后 sawPuzzle="
                        + PuzzleCaptchaSolver.sawPuzzle());
                if (browse.isEmpty()) {
                    Log.record("离屏探针[" + processName + "] 窗口期RPC未找到 VIEW_TASK");
                    return;
                }
                JSONObject task = browse.size() > 1 ? browse.get(1) : browse.get(0);
                String code = task.optString("taskCode");
                String up = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.taskSignUp(task);
                Log.record("离屏探针[" + processName + "] 窗口期RPC报名 " + code + " resp="
                        + (up == null ? "null" : up.length() + "B"));
                if (up != null && new JSONObject(up).optBoolean("success")) {
                    Thread.sleep(15000L);
                    String done = io.github.aw1y2z.sesame.model.task.magicbox.WanZhuanRpcCall.taskComplete(task);
                    Log.record("离屏探针[" + processName + "] 窗口期RPC完成 " + code + " resp="
                            + (done == null ? "null" : done.length() + "B"));
                }
            } catch (Throwable t) {
                Log.record("离屏探针[" + processName + "] 混合窗口验证异常 "
                        + t.getClass().getSimpleName());
            }
        }, "Sesame-StealthSignProbe").start();
    }

    private static View findWebView(View view) {
        if (view == null) {
            return null;
        }
        if (view.getClass().getName().contains("WebView")) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findWebView(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void injectSignInClick(View web, boolean[] result, CountDownLatch latch) {
        try {
            String hook = "(function(){if(!window.__sesameCapHooked&&window.APCaptcha"
                    + "&&typeof window.APCaptcha.createCaptcha==='function'){window.__sesameCapHooked=1;"
                    + "var orig=window.APCaptcha.createCaptcha.bind(window.APCaptcha);"
                    + "window.APCaptcha.createCaptcha=function(opt,cb){window.__sesameCapCreated=1;"
                    + "var o2=Object.assign({},opt,{onError:function(e){window.__sesameCapError="
                    + "String((e&&e.code)||e||'unknown');if(opt&&opt.onError)opt.onError(e);}});"
                    + "return orig(o2,function(inst){window.__sesameCapCb=1;"
                    + "if(inst&&typeof inst.appendTo==='function'){var ap=inst.appendTo.bind(inst);"
                    + "inst.appendTo=function(s){window.__sesameAppend=String(s);return ap(s);};}"
                    + "if(inst&&typeof inst.onReady==='function'){var rd=inst.onReady.bind(inst);"
                    + "inst.onReady=function(fn){return rd(function(c){window.__sesameCapReady=1;if(fn)fn(c);});};}"
                    + "if(inst&&typeof inst.showCaptcha==='function'){var sh=inst.showCaptcha.bind(inst);"
                    + "inst.showCaptcha=function(){window.__sesameShown=1;return sh();};}"
                    + "if(cb)cb(inst);});};}})();";
            String script = hook + "(function(){if(!window.__sesamePauseHooked){window.__sesamePauseHooked=1;"
                    + "window.__sesamePauseCount=0;document.addEventListener('pause',function(){window.__sesamePauseCount++;});}"
                    + "var n=document.querySelectorAll('*'),e=null;"
                    + "for(var i=0;i<n.length;i++){var c=n[i],t=c.tagName;"
                    + "if(t==='SCRIPT'||t==='STYLE'||t==='NOSCRIPT'||t==='META'||t==='TITLE'||c.children.length)continue;"
                    + "if(((c.innerText||'')+(c.textContent||'')).indexOf('立即签到')>=0){var r=c.getBoundingClientRect();"
                    + "if(r.width>0&&r.height>0){e=c;break;}}}"
                    + "if(!e){return {found:false,v:document.visibilityState,"
                    + "f:document.hasFocus(),pause:window.__sesamePauseCount};}"
                    + "var target=e,chain=[];"
                    + "for(var k=0;k<6&&target;k++){var st=window.getComputedStyle(target);"
                    + "var r=target.getBoundingClientRect();"
                    + "chain.push(target.tagName+':'+(st.cursor||'')+':'+Math.round(r.width)+'x'+Math.round(r.height));"
                    + "if((target.tagName==='BUTTON'||target.tagName==='A'||target.getAttribute('role')==='button'"
                    + "||st.cursor==='pointer'||typeof target.onclick==='function')&&r.width>0&&r.height>0)break;"
                    + "target=target.parentElement;}"
                    + "if(!target||target.getBoundingClientRect().width<=0)target=e;"
                    + "var rr=target.getBoundingClientRect(),fired=false,cur=target;"
                    + "for(var j=0;j<6&&cur&&!fired;j++){for(var k in cur)"
                    + "{if(k.indexOf('__reactProps')===0||k.indexOf('__reactEventHandlers')===0)"
                    + "{var pr=cur[k];if(pr&&typeof pr.onClick==='function')"
                    + "{pr.onClick(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));fired=true;break;}}}"
                    + "cur=cur.parentElement;}"
                    + "return {found:true,reactFire:fired,"
                    + "v:document.visibilityState,f:document.hasFocus(),h:document.hidden,"
                    + "tag:target.tagName,cls:String(target.className||''),dis:!!target.disabled,"
                    + "x:rr.left+rr.width/2,y:rr.top+rr.height/2,w:rr.width,h:rr.height,"
                    + "pause:window.__sesamePauseCount,chain:chain.join('|')};})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1].isInterface()) {
                    Object callback = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (proxy, method, args) -> {
                                try {
                                    if ("onReceiveValue".equals(method.getName()) && args != null
                                            && args.length > 0) {
                                        String raw = String.valueOf(args[0]).trim();
                                        if (raw.startsWith("\"") && raw.endsWith("\"")) {
                                            raw = new JSONObject("{\"v\":" + raw + "}").getString("v");
                                        }
                                        JSONObject info = new JSONObject(raw);
                                        Log.record("离屏探针[" + processName + "] H5诊断 "
                                                + info.toString().substring(0,
                                                        Math.min(500, info.toString().length())));
                                        if (info.optBoolean("found")
                                                && info.optDouble("w") > 0 && info.optDouble("h") > 0
                                                && !info.optBoolean("dis")) {
                                            if (info.optBoolean("reactFire")) {
                                                result[0] = true;
                                                Log.record("离屏探针[" + processName + "] 已直调 React onClick");
                                            } else {
                                                float density = web.getResources().getDisplayMetrics().density;
                                                float x = (float) (info.optDouble("x") * density);
                                                float y = (float) (info.optDouble("y") * density);
                                                tapWebView(web, x, y);
                                                result[0] = true;
                                                Log.record("离屏探针[" + processName + "] 已注入原生触摸签到点击"
                                                        + "(" + (int) x + "," + (int) y + ")");
                                            }
                                            web.postDelayed(() -> readCaptchaDiag(web), 2500L);
                                            web.postDelayed(() -> readJshieldDump(web, false), 6000L);
                                            web.postDelayed(() -> readJshieldDump(web, false), 16000L);
                                        }
                                    }
                                } finally {
                                    latch.countDown();
                                }
                                return null;
                            });
                    m.invoke(web, script, callback);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
        latch.countDown();
    }

    public static void readJshieldDumpOnTop() {
        Log.record("离屏探针[" + processName + "] jshield dump 开始读取");
        Toast.show("开始读取 jshield dump", true);
        try {
            Activity activity = SimplePageManager.getTopActivity();
            if (activity == null || activity.isFinishing() || activity.getWindow() == null) {
                Log.record("离屏探针[" + processName + "] jshield dump 未找到页面");
                Toast.show("jshield dump 未找到页面", true);
                return;
            }
            activity.runOnUiThread(() -> {
                View web = findWebView(activity.getWindow().getDecorView());
                if (web == null) {
                    for (java.lang.ref.WeakReference<android.app.Dialog> ref
                            : new java.util.ArrayList<>(SimplePageManager.getDialogs())) {
                        android.app.Dialog dialog = ref.get();
                        if (dialog != null && dialog.isShowing() && dialog.getWindow() != null) {
                            web = findWebView(dialog.getWindow().getDecorView());
                            if (web != null) {
                                break;
                            }
                        }
                    }
                }
                if (web == null) {
                    Log.record("离屏探针[" + processName + "] jshield dump 未找到 WebView");
                    Toast.show("jshield dump 未找到 WebView", true);
                    return;
                }
                readJshieldDump(web, true);
            });
        } catch (Throwable t) {
            Log.record("离屏探针[" + processName + "] jshield dump 读取异常 "
                    + t.getClass().getSimpleName());
            Toast.show("jshield dump 读取异常", true);
        }
    }

    private static void readJshieldDump(View web, boolean notify) {
        try {
            String script = "(function(){var a=window.__jshieldDump||[];"
                    + "if(a.length<=120){window.__jshieldDump=[];return a;}"
                    + "return a.slice(0,120);})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1].isInterface()) {
                    Object callback = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (proxy, method, args) -> {
                                if ("onReceiveValue".equals(method.getName()) && args != null && args.length > 0) {
                                    String raw = String.valueOf(args[0]).trim();
                                    if (raw.startsWith("\"") && raw.endsWith("\"")) {
                                        raw = new JSONObject("{\"v\":" + raw + "}").getString("v");
                                    }
                                    if (!"[]".equals(raw) && !"null".equals(raw) && !raw.isEmpty()) {
                                        Log.record("离屏探针[" + processName + "] jshieldDump "
                                                + raw.substring(0, Math.min(20000, raw.length())));
                                        if (notify) {
                                            int count = 0;
                                            try {
                                                count = new org.json.JSONArray(raw).length();
                                            } catch (Throwable ignored) {
                                            }
                                            Log.record("离屏探针[" + processName + "] jshield dump 已取回 "
                                                    + count + " 条");
                                            Toast.show("jshield dump 已取回 " + count + " 条", true);
                                        }
                                    } else if (notify) {
                                        Log.record("离屏探针[" + processName + "] jshield dump 为空");
                                        Toast.show("jshield dump 为空", true);
                                    }
                                }
                                return null;
                            });
                    m.invoke(web, script, callback);
                    return;
                }
            }
            if (notify) {
                Log.record("离屏探针[" + processName + "] jshield dump 无 evaluateJavascript 入口");
                Toast.show("jshield dump 无 evaluateJavascript 入口", true);
            }
        } catch (Throwable t) {
            if (notify) {
                Log.record("离屏探针[" + processName + "] jshield dump 读取异常 "
                        + t.getClass().getSimpleName());
                Toast.show("jshield dump 读取异常", true);
            }
        }
    }

    private static void readCaptchaDiag(View web) {
        try {
            String script = "(function(){var q=document.querySelectorAll('iframe,[class*=captcha],[id*=captcha]');"
                    + "return {sdk:!!window.APSecuritySdk,cap:!!window.APCaptcha,"
                    + "created:!!window.__sesameCapCreated,cb:!!window.__sesameCapCb,"
                    + "ready:!!window.__sesameCapReady,shown:!!window.__sesameShown,"
                    + "append:window.__sesameAppend||'',err:window.__sesameCapError||'',"
                    + "dom:q.length,v:document.visibilityState};})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1].isInterface()) {
                    Object callback = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (proxy, method, args) -> {
                                if ("onReceiveValue".equals(method.getName()) && args != null && args.length > 0) {
                                    Log.record("离屏探针[" + processName + "] H5风控诊断 " + args[0]);
                                }
                                return null;
                            });
                    m.invoke(web, script, callback);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void injectBrowseClick(View web, org.json.JSONArray names, int retry) {
        try {
            web.postDelayed(() -> readJshieldDump(web, false), 6000L);
            web.postDelayed(() -> readJshieldDump(web, false), 16000L);
            String namesLit = names == null ? "[]" : names.toString();
            String script = "(function(){var n=document.querySelectorAll('*'),e=null,matched='',texts=[],seen={};"
                    + "var nm=" + namesLit + ";"
                    + "for(var i=0;i<n.length;i++){var c=n[i],t=c.tagName;"
                    + "if(t==='SCRIPT'||t==='STYLE'||t==='NOSCRIPT'||t==='META'||t==='TITLE'||c.children.length)continue;"
                    + "var r=c.getBoundingClientRect();if(r.width<=0||r.height<=0)continue;"
                    + "var s=((c.innerText||'')+(c.textContent||'')).trim();"
                    + "if(s&&s.length<=40&&!seen[s]&&/逛|浏览|任务|完成|去/.test(s)&&texts.length<30){seen[s]=1;texts.push(s);}"
                    + "if(!e){for(var j=0;j<nm.length;j++){if(nm[j]&&s.indexOf(nm[j])>=0){e=c;matched=nm[j];break;}}}"
                    + "if(!e&&/逛15秒|浏览商品得奖励|去答题|去逛逛|去完成/.test(s)){e=c;matched=s;}}"
                    + "if(!e)return {found:false,texts:texts,v:document.visibilityState,"
                    + "pause:window.__sesamePauseCount||0};"
                    + "var fired=false,cur=e,ev=new MouseEvent('click',{bubbles:true,cancelable:true,view:window});"
                    + "for(var j=0;j<12&&cur&&!fired;j++){for(var k in cur)"
                    + "{if(k.indexOf('__reactProps')===0||k.indexOf('__reactEventHandlers')===0)"
                    + "{var pr=cur[k];if(pr&&(typeof pr.onClick==='function'||typeof pr.onClickCapture==='function'))"
                    + "{(typeof pr.onClick==='function'?pr.onClick:pr.onClickCapture)(ev);fired=true;break;}}}"
                    + "cur=cur.parentElement;}"
                    + "if(!fired){e.click();fired=true;}"
                    + "var rr=e.getBoundingClientRect();"
                    + "return {found:true,reactFire:fired,matched:matched,"
                    + "cls:String(e.className||''),x:rr.left+rr.width/2,y:rr.top+rr.height/2,"
                    + "texts:texts,v:document.visibilityState,f:document.hasFocus(),"
                    + "pause:window.__sesamePauseCount||0};})()";
            for (java.lang.reflect.Method m : web.getClass().getMethods()) {
                if ("evaluateJavascript".equals(m.getName()) && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1].isInterface()) {
                    Object callback = java.lang.reflect.Proxy.newProxyInstance(
                            m.getParameterTypes()[1].getClassLoader(),
                            new Class<?>[]{m.getParameterTypes()[1]},
                            (proxy, method, args) -> {
                                if ("onReceiveValue".equals(method.getName()) && args != null && args.length > 0) {
                                    String raw = String.valueOf(args[0]);
                                    Log.record("离屏探针[" + processName + "] H5浏览任务诊断 " + raw);
                                    if (raw.contains("\"found\":false") && retry > 0) {
                                        web.postDelayed(() -> injectBrowseClick(web, names, retry - 1), 2500L);
                                    }
                                }
                                return null;
                            });
                    m.invoke(web, script, callback);
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void tapWebView(View web, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        boolean consumed = web.dispatchTouchEvent(down);
        down.recycle();
        MotionEvent up = MotionEvent.obtain(now, now + 20L, MotionEvent.ACTION_UP, x, y, 0);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(up);
        up.recycle();
        Log.record("离屏探针[" + processName + "] 触摸按下消费=" + consumed);
    }

    private static View findSignInButton(View view) {
        if (view == null) {
            return null;
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null && text.toString().contains("立即签到")) {
                return view;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findSignInButton(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    public static void endStealth(Context context) {
        try {
            Files.deleteIfExists(new File(context.getFilesDir(), MARKER).toPath());
            releaseWakeLock();
            Log.record("离屏探针[" + processName + "] 隐形标记已清除");
        } catch (Throwable ignored) {
        }
    }

    private static void acquireWakeLock(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return;
            }
            if (probeWakeLock == null) {
                probeWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SesameStealthProbe:stealth");
            }
            if (!probeWakeLock.isHeld()) {
                probeWakeLock.acquire();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void releaseWakeLock() {
        try {
            if (probeWakeLock != null && probeWakeLock.isHeld()) {
                probeWakeLock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isContainer(Activity activity) {
        String name = activity.getClass().getName();
        return name.contains("XRiverActivity") || name.contains("H5Activity")
                || name.contains("Nebula") || name.contains("nebulax");
    }

    private static String[] markerParts(Activity activity) {
        try {
            File file = new File(activity.getFilesDir(), MARKER);
            if (!file.exists()) {
                return null;
            }
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            return text.split("\\|", 2);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static long markerUntil(Activity activity) {
        String[] parts = markerParts(activity);
        if (parts == null || parts.length == 0) {
            return 0L;
        }
        try {
            return Long.parseLong(parts[0].trim());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static String markerMode(Activity activity) {
        String[] parts = markerParts(activity);
        if (parts != null && parts.length > 1) {
            String mode = parts[1].trim();
            if ("A".equals(mode) || "B".equals(mode) || "S".equals(mode) || "V".equals(mode)) {
                return mode;
            }
        }
        return "A";
    }

    private static void hide(final Activity activity) {
        activity.runOnUiThread(() -> applyHidden(activity));
    }

    private static void postHide(final Activity activity, long delayMs) {
        new Handler(activity.getMainLooper()).postDelayed(() -> applyHidden(activity), delayMs);
    }

    private static void applyHidden(Activity activity) {
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            String mode = markerMode(activity);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.y = 0;
            lp.dimAmount = 0f;
            if ("S".equals(mode)) {
                lp.x = 0;
                lp.alpha = 1f;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            } else if ("B".equals(mode)) {
                lp.x = 0;
                lp.alpha = 0f;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            } else if ("V".equals(mode)) {
                // 页面已在虚拟 display 上，窗口保持原位即可，不做 x 偏移（避免主屏整黑）
                lp.x = 0;
                lp.alpha = 1f;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            } else {
                lp.x = activity.getResources().getDisplayMetrics().widthPixels;
                lp.alpha = 1f;
                lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            }
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            window.setAttributes(lp);
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setAlpha("B".equals(mode) ? 0f : 1f);
            }
            if ("S".equals(mode)) {
                applySurfaceAlpha(activity, 0f);
            }
            Log.record("离屏探针[" + processName + "] " + activity.getClass().getSimpleName()
                    + " 档位=" + mode + " x=" + lp.x + " alpha=" + lp.alpha
                    + " flags=0x" + Integer.toHexString(lp.flags));
            if ("V".equals(mode)) {
                Toast.show("已进入玩赚隐形页");
            }
        } catch (Throwable ignored) {
        }
    }

    private static void applySurfaceAlpha(Activity activity, float alpha) {
        if (Build.VERSION.SDK_INT < 29) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            View decor = window.getDecorView();
            Method getViewRootImpl = View.class.getDeclaredMethod("getViewRootImpl");
            getViewRootImpl.setAccessible(true);
            Object vri = getViewRootImpl.invoke(decor);
            if (vri == null) {
                return;
            }
            Object sc = null;
            try {
                Method getSc = vri.getClass().getDeclaredMethod("getSurfaceControl");
                getSc.setAccessible(true);
                sc = getSc.invoke(vri);
            } catch (Throwable ignored) {
                Field field = vri.getClass().getDeclaredField("mSurfaceControl");
                field.setAccessible(true);
                sc = field.get(vri);
            }
            if (sc == null) {
                return;
            }
            Method isValid = sc.getClass().getMethod("isValid");
            if (!Boolean.TRUE.equals(isValid.invoke(sc))) {
                return;
            }
            Class<?> txClass = Class.forName("android.view.SurfaceControl$Transaction");
            Object tx = txClass.newInstance();
            txClass.getMethod("setAlpha", Class.forName("android.view.SurfaceControl"), float.class)
                    .invoke(tx, sc, alpha);
            txClass.getMethod("apply").invoke(tx);
        } catch (Throwable t) {
            String name = t.getClass().getSimpleName();
            if (!name.equals(lastSurfaceError)) {
                lastSurfaceError = name;
                Log.record("离屏探针[" + processName + "] SurfaceControl alpha 设置异常 " + name);
            }
        }
    }

    private static void watch(final Activity activity) {
        Handler handler = new Handler(activity.getMainLooper());
        Runnable runnable = new Runnable() {
            @Override
            public void run() {
                try {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        return;
                    }
                    if (markerUntil(activity) <= System.currentTimeMillis()) {
                        Log.record("离屏探针[" + processName + "] 标记过期，关闭容器");
                        releaseWakeLock();
                        activity.finish();
                        return;
                    }
                    applyHidden(activity);
                    handler.postDelayed(this, 1500L);
                } catch (Throwable ignored) {
                }
            }
        };
        handler.postDelayed(runnable, 1200L);
    }
}
