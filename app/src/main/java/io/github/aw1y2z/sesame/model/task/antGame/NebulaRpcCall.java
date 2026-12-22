package io.github.aw1y2z.sesame.model.task.antGame;

import java.util.Arrays;
import java.util.List;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

/**
 * nebula 包管理 RPC：取游戏包地址。
 * <p>点开游戏时 nebula 先调 {@code alipay.mappconfig.queryAppInfoGroup} 拿包地址再从 CDN 下载；
 * 本类直接调同一 RPC，不用启动游戏。响应里 "packJson" 字段含 package_url/package_nick。
 * <p>diu/protocol/configUniqueKey 先不传——待验证服务端是否必需；不通过再补。
 */
public class NebulaRpcCall {


    /** 调试点 appId：3 款未在手机上启动过的游戏（表里有、DB 里没包地址），验证 RPC 对未启动游戏是否回包地址 */
    private static final List<String> TEST_APP_IDS = Arrays.asList(
            "2021003184609526", // 泡泡龙王国
            "2021003193629997", // 茶叶蛋大冒险
            "2021004115691527"  // 农场萌小院
    );

    public static String queryAppInfoGroup(List<String> appIds) {
        StringBuilder query = new StringBuilder("[");
        for (int i = 0; i < appIds.size(); i++) {
            if (i > 0) {
                query.append(",");
            }
            query.append("{\"app_id\":\"").append(appIds.get(i)).append("\",\"version\":\"\",\"isTarget\":true}");
        }
        query.append("]");
        String packInfoReq = "{\"query\":" + query
                + ",\"bundleid\":\"com.alipay.alipaywallet\""
                + ",\"platform\":\"android\",\"channel\":\"offical\",\"env\":\"production\",\"sdk\":\"1.3.0.0\"}";
        String body = "{\"packInfoReq\":" + packInfoReq + ",\"reqType\":0}";
        return ApplicationHook.requestString("alipay.mappconfig.queryAppInfoGroup", body);
    }

    /** 调试点：查 3 款未启动游戏的包地址，结果记日志（成功看有没有 package_url）。 */
    public static void testQueryPackage() {
        try {
            String resp = queryAppInfoGroup(TEST_APP_IDS);
            if (resp == null) {
                AntGameLog.failure("取包地址测试", "alipay.mappconfig.queryAppInfoGroup",
                        "EMPTY_RESPONSE", "取包地址测试响应为空", "",
                        "测试探针结束，不影响任务", "appId数=" + TEST_APP_IDS.size());
                return;
            }
            int count = 0;
            int idx = 0;
            while ((idx = resp.indexOf("package_url", idx)) >= 0) {
                count++;
                idx += 11;
            }
            // 原始响应不进运行日志（片段含包地址等整包内容），只记长度与命中数
            AntGameLog.runtime("取包地址测试#响应长度=" + resp.length() + "，含 package_url 数量=" + count);
        } catch (Throwable th) {
            AntGameLog.exception("取包地址测试", "alipay.mappconfig.queryAppInfoGroup", th,
                    "测试探针结束，不影响任务");
        }
    }
}
