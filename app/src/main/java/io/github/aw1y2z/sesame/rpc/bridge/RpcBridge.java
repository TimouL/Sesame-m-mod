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
            new java.util.HashSet<>(java.util.Collections.singletonList(
                    // XlightRpcCall.FACADE_OP（农场广告位 + 市集精选好物共用同一接口）
                    "com.alipay.adexchange.ad.facade.xlightPlugin")));

    /** 该接口是否已声明「响应无 success 字段，桥层免判、调用方自判」。 */
    static boolean isNoSuccessFieldMethod(String method) {
        return method != null && NO_SUCCESS_FIELD_METHODS.contains(method);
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
