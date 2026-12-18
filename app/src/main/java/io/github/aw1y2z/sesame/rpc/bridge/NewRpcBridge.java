package io.github.aw1y2z.sesame.rpc.bridge;

import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.entity.RpcEntity;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.normal.base.BaseModel;
import io.github.aw1y2z.sesame.rpc.intervallimit.RpcIntervalLimit;
import io.github.aw1y2z.sesame.util.ClassUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.NotificationUtil;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.RunGeneration;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;

/** 新版 RPC 接口与抓包记录，最低支持支付宝 v10.3.96.8100 */
public class NewRpcBridge implements RpcBridge {

    private static final String TAG = NewRpcBridge.class.getSimpleName();

    private ClassLoader loader;

    private Object newRpcInstance;

    private Method parseObjectMethod;

    private Class<?>[] bridgeCallbackClazzArray;

    private Method newRpcCallMethod;

    /**
     * 桥层对一次响应的判定：0=原包交调用方，1=标失败并整包报错，2=只标失败不报错。
     * <p>声明过的无 success 字段接口（{@link RpcBridge#NO_SUCCESS_FIELD_METHODS}）
     * 一律免判业务成败——retCode=217 带卡是正常形态；唯独登录超时（error=2000）
     * 不能一起免掉，否则离线检测会被广告位绕开，故它只标失败、走调用方已有的
     * 2000 处理，但不整包进异常。没声明的接口判定一字不变。
     */
    private static int bridgeJudgement(String method, Object obj) {
        if (RpcBridge.isNoSuccessFieldMethod(method) || RpcBridge.isCallerJudgedMethod(method)) {
            Object error = XHelpers.callMethod(obj, "getString", "error");
            return "2000".equals(error) ? 2 : 0;
        }
        boolean noSuccess = !(Boolean) XHelpers.callMethod(obj, "containsKey", "success")
                && !(Boolean) XHelpers.callMethod(obj, "containsKey", "isSuccess");
        return noSuccess ? 1 : 0;
    }

    @Override
    public RpcVersion getVersion() {
        return RpcVersion.NEW;
    }

    @Override
    public void load() throws Exception {
        loader = ApplicationHook.getClassLoader();
        try {
            Object service = XHelpers.callStaticMethod(XHelpers.findClass("com.alipay.mobile.nebulacore.Nebula", loader), "getService");
            Object extensionManager = XHelpers.callMethod(service, "getExtensionManager");
            Method getExtensionByName = extensionManager.getClass().getDeclaredMethod("createExtensionInstance", Class.class);
            getExtensionByName.setAccessible(true);
            newRpcInstance = getExtensionByName.invoke(null, loader.loadClass("com.alibaba.ariver.commonability.network.rpc.RpcBridgeExtension"));
            if (newRpcInstance == null) {
                Object nodeExtensionMap = XHelpers.callMethod(extensionManager, "getNodeExtensionMap");
                if (nodeExtensionMap != null) {
                    @SuppressWarnings("unchecked")
                    Map<Object, Map<String, Object>> map = (Map<Object, Map<String, Object>>) nodeExtensionMap;
                    for (Map.Entry<Object, Map<String, Object>> entry : map.entrySet()) {
                        Map<String, Object> map1 = entry.getValue();
                        for (Map.Entry<String, Object> entry1 : map1.entrySet()) {
                            if ("com.alibaba.ariver.commonability.network.rpc.RpcBridgeExtension".equals(entry1.getKey())) {
                                newRpcInstance = entry1.getValue();
                                break;
                            }
                        }
                    }
                }
                if (newRpcInstance == null) {
                    Log.i(TAG, "get newRpcInstance null");
                    throw new RuntimeException("get newRpcInstance is null");
                }
            }
            parseObjectMethod = loader.loadClass("com.alibaba.fastjson.JSON").getMethod("parseObject", String.class);
            Class<?> bridgeCallbackClazz = loader.loadClass("com.alibaba.ariver.engine.api.bridge.extension.BridgeCallback");
            bridgeCallbackClazzArray = new Class[]{bridgeCallbackClazz};
            newRpcCallMethod = newRpcInstance.getClass().getMethod("rpc"
                    , String.class
                    , boolean.class
                    , boolean.class
                    , String.class
                    , loader.loadClass(ClassUtil.JSON_OBJECT_NAME)
                    , String.class
                    , loader.loadClass(ClassUtil.JSON_OBJECT_NAME)
                    , boolean.class
                    , boolean.class
                    , int.class
                    , boolean.class
                    , String.class
                    , loader.loadClass("com.alibaba.ariver.app.api.App")
                    , loader.loadClass("com.alibaba.ariver.app.api.Page")
                    , loader.loadClass("com.alibaba.ariver.engine.api.bridge.model.ApiContext")
                    , bridgeCallbackClazz
            );
        } catch (Exception e) {
            Log.i(TAG, "get newRpcCallMethod err:");
            throw e;
        }
    }

    @Override
    public void unload() {
        newRpcCallMethod = null;
        bridgeCallbackClazzArray = null;
        parseObjectMethod = null;
        newRpcInstance = null;
        loader = null;
    }

    public String requestString(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        RpcEntity resRpcEntity = requestObject(rpcEntity, tryCount, retryInterval);
        if (resRpcEntity != null) {
            return resRpcEntity.getResponseString();
        }
        return null;
    }

    @Override
    public RpcEntity requestObject(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        // 本代已作废就不再发请求，避免旧代继续消耗资产
        if (RunGeneration.isStale()) {
            throw new TaskCancelledException();
        }
        if (ApplicationHook.isOffline()) {
            return null;
        }
        int id = rpcEntity.hashCode();
        String method = rpcEntity.getRequestMethod();
        String data = rpcEntity.getRequestData();
        String relation = rpcEntity.getRequestRelation();
        String rawExtra = rpcEntity.getRequestRawExtra();
        try {
            int count = 0;
            do {
                count++;
                try {
                    RpcIntervalLimit.enterIntervalLimit(method);
                    newRpcCallMethod.invoke(
                            newRpcInstance, method, false, false, "json", parseObjectMethod.invoke(null, "{\"__apiCallStartTime\":" + System.currentTimeMillis() + ",\"apiCallLink\":\"XRiverNotFound\",\"execEngine\":\"XRiver\",\"operationType\":\"" + method + "\",\"requestData\":" + data + (relation == null ? "" : ",\"relationLocal\":" + relation) + (rawExtra == null ? "" : "," + rawExtra) + "}"), "", null, true, false, 0, false, "", null, null, null, Proxy.newProxyInstance(loader, bridgeCallbackClazzArray, new InvocationHandler() {
                                @Override
                                public Object invoke(Object proxy, Method innerMethod, Object[] args) {
                                    if (args.length == 1 && "sendJSONResponse".equals(innerMethod.getName())) {
                                        try {
                                            Object obj = args[0];
                                            rpcEntity.setResponseObject(obj, (String) XHelpers.callMethod(obj, "toJSONString"));
                                            int judgement = bridgeJudgement(method, obj);
                                            if (judgement != 0) {
                                                rpcEntity.setError();
                                                if (judgement == 1) {
                                                    Log.error("new rpc response | id: " + rpcEntity.hashCode() + " | method: " + rpcEntity.getRequestMethod() + " args: " + rpcEntity.getRequestData() + " | data: " + rpcEntity.getResponseString());
                                                }
                                            }
                                        } catch (Exception e) {
                                            rpcEntity.setError();
                                            Log.error("new rpc response | id: " + id + " | method: " + method + " err:");
                                            Log.printStackTrace(e);
                                        }
                                    }
                                    return null;
                                }
                            })
                    );
                    if (!rpcEntity.getHasResult()) {
                        return null;
                    }
                    if (!rpcEntity.getHasError()) {
                        return rpcEntity;
                    }
                    try {
                        String errorCode = (String) XHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                        if ("2000".equals(errorCode)) {
                            if (!ApplicationHook.isOffline()) {
                                ApplicationHook.setOffline(true);
                                NotificationUtil.updateStatusText("登录超时");
                                if (BaseModel.getTimeoutRestart().getValue()) {
                                    Log.record("尝试重新登录");
                                    ApplicationHook.reLogin();
                                }
                            }
                            return null;
                        }
                        return rpcEntity;
                    } catch (Exception e) {
                        Log.error("new rpc response | id: " + id + " | method: " + method + " get err:");
                        Log.printStackTrace(e);
                    }
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                } catch (Throwable t) {
                    Log.error("new rpc request | id: " + id + " | method: " + method + " err:");
                    Log.printStackTrace(t);
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            } while (count < tryCount);
            return null;
        } finally {
            Log.capture("RPC", "New RPC\n方法: " + method + "\n参数: " + data + "\n数据: " + rpcEntity.getResponseString() + "\n");
        }
    }

    public RpcEntity newAsyncRequest(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        if (ApplicationHook.isOffline()) {
            return null;
        }
        int id = rpcEntity.hashCode();
        String method = rpcEntity.getRequestMethod();
        String args = rpcEntity.getRequestData();
        try {
            int count = 0;
            do {
                count++;
                try {
                    synchronized (rpcEntity) {
                        newRpcCallMethod.invoke(
                                newRpcInstance, method, false, false, "json", parseObjectMethod.invoke(null, "{\"__apiCallStartTime\":" + System.currentTimeMillis() + ",\"apiCallLink\":\"XRiverNotFound\",\"execEngine\":\"XRiver\",\"operationType\":\"" + method + "\",\"requestData\":" + args + "}"), "", null, true, false, 0, false, "", null, null, null, Proxy.newProxyInstance(loader, bridgeCallbackClazzArray, new InvocationHandler() {
                                    @Override
                                    public Object invoke(Object proxy, Method innerMethod, Object[] innerArgs) {
                                        if (innerArgs.length == 1 && "sendJSONResponse".equals(innerMethod.getName())) {
                                            try {
                                                synchronized (rpcEntity) {
                                                    Object obj = innerArgs[0];
                                                    String result = (String) XHelpers.callMethod(obj, "toJSONString");
                                                    rpcEntity.setResponseObject(obj, result);
                                                    int judgement = bridgeJudgement(method, obj);
                                                    if (judgement != 0) {
                                                        rpcEntity.setError();
                                                        if (judgement == 1) {
                                                            Log.error("new rpc response | id: " + rpcEntity.hashCode() + " | method: " + rpcEntity.getRequestMethod() + " args: " + rpcEntity.getRequestData() + " | data: " + rpcEntity.getResponseString());
                                                        }
                                                    }
                                                    Thread thread = rpcEntity.getRequestThread();
                                                    if (thread != null) {
                                                        rpcEntity.notifyAll();
                                                    }
                                                }
                                            } catch (Exception e) {
                                                rpcEntity.setError();
                                                Log.error("new rpc response | id: " + id + " | method: " + method + " err:");
                                                Log.printStackTrace(e);
                                                synchronized (rpcEntity) {
                                                    Thread thread = rpcEntity.getRequestThread();
                                                    if (thread != null) {
                                                        rpcEntity.notifyAll();
                                                    }
                                                }
                                            }
                                        }
                                        return null;
                                    }
                                })
                        );
                        rpcEntity.wait(30_000);
                    }
                    if (!rpcEntity.getHasResult()) {
                        return null;
                    }
                    if (!rpcEntity.getHasError()) {
                        return rpcEntity;
                    }
                    try {
                        String errorCode = (String) XHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                        if ("2000".equals(errorCode)) {
                            if (!ApplicationHook.isOffline()) {
                                ApplicationHook.setOffline(true);
                                NotificationUtil.updateStatusText("登录超时");
                                if (BaseModel.getTimeoutRestart().getValue()) {
                                    Log.record("尝试重新登录");
                                    ApplicationHook.reLogin();
                                }
                            }
                            return null;
                        }
                        return rpcEntity;
                    } catch (Exception e) {
                        Log.error("new rpc response | id: " + id + " | method: " + method + " get err:");
                        Log.printStackTrace(e);
                    }
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                } catch (Throwable t) {
                    Log.error("new rpc request | id: " + id + " | method: " + method + " err:");
                    Log.printStackTrace(t);
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            } while (count < tryCount);
            return null;
        } finally {
            Log.capture("RPC", "New RPC\n方法: " + method + "\n参数: " + args + "\n数据: " + rpcEntity.getResponseString() + "\n");
        }
    }

}
