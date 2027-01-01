package io.github.aw1y2z.sesame.rpc.bridge;

import io.github.aw1y2z.sesame.entity.RpcEntity;

public interface RpcBridge {

    /**
     * 响应里本来就没有 {@code success}/{@code isSuccess} 字段、桥层声明免判的接口
     * （2026-12-18 广告位刷屏根因）。
     * <p>xlight facade 用 {@code retCode} 表达状态：retCode=217「cheating traffic」
     * 是 XR 自己也拿到的正常形态（XR 抓包 101/103 个包是 217、全部带卡），成败只能由
     * 调用方看有没有卡 + finish 的 errCode 判。桥层拿 success 缺失判失败，领满
     * 50000g 那轮也整包进异常、还顺手标任务失败。
     * <p>免判只认这里声明过的接口：原包交调用方，不报错、不标失败、不重试；
     * 没声明的接口判定一字不变。新接口要进名单，先拿实包证实它确实不用 success。
     */
    java.util.Set<String> NO_SUCCESS_FIELD_METHODS = java.util.Collections.unmodifiableSet(
            new java.util.HashSet<>(java.util.Arrays.asList(
                    // XlightRpcCall.FACADE_OP（农场广告位 + 市集精选好物共用同一接口）
                    "com.alipay.adexchange.ad.facade.xlightPlugin",
                    // 助农刮刮乐查活动：没下发时回包只有 traceId、无 success
                    // （2026-12-27~29 实轮每轮如此），调用方已按 activity 缺失记跳过；
                    // 桥层判失败会让配置项每轮记失败+进异常（2026-12-30 用户定改跳过）
                    "com.alipay.antorchard.querySupportAgriActivity")));

    /** 该接口是否已声明「响应无 success 字段，桥层免判、调用方自判」。 */
    static boolean isNoSuccessFieldMethod(String method) {
        return method != null && NO_SUCCESS_FIELD_METHODS.contains(method);
    }

    /**
     * 声明过的「成败全由调用方自判」接口族（2026-12-18 消费金恢复时加）。
     * <p>消费金正常回包有 success，不该进上面的无 success 名单；但它被网关
     * 1009 拒的时候回的是 {"error":1009,...} 裸形状，桥层拿 success 缺失判
     * 失败、整包进异常——1009 对这个模块是预期业务失败（当日熔断、一天一行），
     * 桥层再报一遍就又刷异常了。调用方（ConsumeGold）对每包都分类：1009
     * 熔断、其他失败交 Log.diagnosis 带原始返回、结构异常保留堆栈，材料
     * 比桥层裸整包还全。唯独登录超时（error=2000）不免，离线检测照常。
     * <p>只认消费金这一族前缀；别的接口判定一字不变。
     */
    static boolean isCallerJudgedMethod(String method) {
        return method != null
                && method.startsWith("alipay.mobile.ipsponsorprod.consume.gold.");
    }

    RpcVersion getVersion();

    void load() throws Exception;

    void unload();

    String requestString(RpcEntity rpcEntity, int tryCount, int retryInterval);

    default String requestString(RpcEntity rpcEntity) {
        return requestString(rpcEntity, 3, -1);
    }

    default String requestString(String method, String data) {
        return requestString(method, data, 3, -1);
    }

    default String requestString(String method, String data, String relation) {
        return requestString(method, data, relation, 3, -1);
    }

    /*default String requestString(String method, String data, String relation, Long time) {
        return requestString(method, data, relation, time, 3, -1);
    }*/

    default String requestString(String method, String data, int tryCount, int retryInterval) {
        return requestString(new RpcEntity(method, data), tryCount, retryInterval);
    }

    default String requestString(String method, String data, String relation, int tryCount, int retryInterval) {
        return requestString(new RpcEntity(method, data, relation), tryCount, retryInterval);
    }

    /*default String requestString(String method, String data, String relation, Long time, int tryCount, int retryInterval) {
        return requestString(new RpcEntity(method, data, relation, time), tryCount, retryInterval);
    }*/

    RpcEntity requestObject(RpcEntity rpcEntity, int tryCount, int retryInterval);

    default RpcEntity requestObject(RpcEntity rpcEntity) {
        return requestObject(rpcEntity, 3, -1);
    }

    default RpcEntity requestObject(String method, String data) {
        return requestObject(method, data, 3, -1);
    }

    default RpcEntity requestObject(String method, String data, String relation) {
        return requestObject(method, data, relation, 3, -1);
    }

    /*default RpcEntity requestObject(String method, String data, String relation, Long time) {
        return requestObject(method, data, relation, time, 3, -1);
    }*/

    default RpcEntity requestObject(String method, String data, int tryCount, int retryInterval) {
        return requestObject(new RpcEntity(method, data), tryCount, retryInterval);
    }

    default RpcEntity requestObject(String method, String data, String relation, int tryCount, int retryInterval) {
        return requestObject(new RpcEntity(method, data, relation), tryCount, retryInterval);
    }

    /*default RpcEntity requestObject(String method, String data, String relation, Long time, int tryCount, int retryInterval) {
        return requestObject(new RpcEntity(method, data, relation, time), tryCount, retryInterval);
    }*/

}
