package io.github.aw1y2z.sesame.model.task.callapp;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

/**
 * 跨应用跳转解析 RPC（alipay.antmember.callApp.queryCallAppSchema）。
 * <p>协议来自 XR（XRadiant）AlipayThirdJumpTask.js 的反汇编实证：参数只有 sceneCode，
 * 响应成功时取 channelLandingUrlLink，缺省再遍历 schemaConfigList[] 的 channelDeepLink /
 * channelMarketLink。XR 拿链接是为了抠 userToken 再伪造完成回调——这里只要链接本身。
 * <p>注意：本类只在支付宝宿主进程内可用（RPC 桥只在宿主进程初始化）；设置页跑在模块 App
 * 进程，点图标时走受控通道 {@code resolveJumpLink} 让宿主现查现跳，不要在 UI 进程直接调。
 * <p>日志走 {@link CallAppLog}：本层只报查询异常，成败定论与计数归调用方，不双记。
 */
public class CallAppRpcCall {

    static final String OP = "alipay.antmember.callApp.queryCallAppSchema";

    /** 按 sceneCode 问服务器要 deep link：响应原始字符串，失败返回 null */
    public static String queryCallAppSchema(String sceneCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("sceneCode", sceneCode);
            return ApplicationHook.requestString(
                    OP, new JSONArray().put(args).toString());
        } catch (Exception e) {
            CallAppLog.exception("queryCallAppSchema 查询", OP, e, "返回无响应");
            return null;
        }
    }
}
