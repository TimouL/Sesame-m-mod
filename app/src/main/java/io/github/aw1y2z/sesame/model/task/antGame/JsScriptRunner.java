package io.github.aw1y2z.sesame.model.task.antGame;

import com.quickjs.JSArray;
import com.quickjs.JSContext;
import com.quickjs.JSObject;
import com.quickjs.QuickJS;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 0.1876：QuickJS 脚本执行器（学 XR：JS 脚本在支付宝进程内跑，调 mod 的功能）。
 * <p>每次运行建一个新的 QuickJS 运行时 + 上下文，注入 {@link JsBridge}（全局名
 * {@code Sesame}），执行脚本，返回脚本最后一行表达式的值（转成字符串），最后
 * 销毁运行时。只供功能调试页的脚本测试调用（ApplicationHook 的 debugRunScript
 * 受控通道，支付宝进程内）；生产路径绝不经过这里，不读脚本文件。
 * <p>脚本约定：最后一行写一个字符串表达式作为结果（例如 {@code r;}），执行器
 * 把它原样返回，写进结果文件并显示在调试页。最后一行是数字/布尔值时转成
 * 字符串返回；是对象/数组时用 JSON.stringify 转；无返回值时返回提示文本。
 * JS 抛异常时返回「JS 错误：…」文本，不崩、不拦。
 * <p>注意：脚本在支付宝进程内的受控通道线程上同步执行，必须自己结束，不能
 * 死循环；桥的调用（登录、Mtop、RPC、HTTP）都是同步阻塞调用，在该线程上等
 * 响应回来再继续。
 */
public class JsScriptRunner {

    /**
     * 执行一段 JS 脚本，返回结果字符串（脚本最后一行表达式的值）。
     *
     * @param scriptText 脚本原文（非空）
     * @param scriptName 脚本名（仅用于报错定位，如 example-login.js）
     * @return 结果字符串；脚本错误时返回以「JS 错误：」开头的文本
     */
    public static String runScript(String scriptText, String scriptName) {
        if (scriptText == null || scriptText.trim().isEmpty()) {
            return "错误：脚本为空";
        }
        QuickJS quickJS = null;
        JSContext context = null;
        try {
            quickJS = QuickJS.createRuntime();
            context = quickJS.createContext();
            context.addJavascriptInterface(new JsBridge(), "Sesame");
            Object result = context.executeScript(scriptText, scriptName == null ? "script.js" : scriptName);
            return stringifyResult(context, result);
        } catch (Throwable t) {
            Log.i("[JS] 执行脚本异常 (" + scriptName + "): " + t);
            return "JS 错误：" + t;
        } finally {
            try {
                if (context != null) {
                    context.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (quickJS != null) {
                    quickJS.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 把脚本返回值转成字符串：字符串原样；数字/布尔转文本；对象/数组 JSON 化。 */
    private static String stringifyResult(JSContext context, Object result) {
        if (result == null) {
            return "(脚本无返回值：最后一行请写一个字符串表达式）";
        }
        if (result instanceof String) {
            return (String) result;
        }
        if (result instanceof Number || result instanceof Boolean) {
            return String.valueOf(result);
        }
        if (result instanceof JSObject) {
            try {
                context.set("__tmp", (JSObject) result);
                String json = context.executeStringScript("JSON.stringify(__tmp)", "stringify.js");
                if (json != null && !json.isEmpty()) {
                    return json;
                }
            } catch (Throwable ignored) {
            }
            return "(脚本返回了一个对象，无法转为字符串）";
        }
        return String.valueOf(result);
    }

    /** 供调试页/受控通道读脚本文件：返回脚本文件对象（不存在时 null）。 */
    public static java.io.File getScriptFile(String name) {
        return HotConfig.getScriptFile(name);
    }
}
