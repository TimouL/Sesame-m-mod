package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.Log;
import java.util.HashMap;
import java.util.Collections;

/**
 * OAuth2 授权码服务助手类
 * 用于调用目标应用的 OpenAuthExtension.getAuthCode 方法
 */
public class AuthCodeHelper {
    private static final String TAG = "Oauth2AuthCodeHelper";
    private static ClassLoader classLoader;

    /**
     * 上一次失败的完整描述。宿主侧取授权码失败往往是**确定性**的（例如 facade 为 null），
     * 每次请求都打完整堆栈会把运行日志淹没；只在失败描述变化时打堆栈，其余只记一行。
     */
    private static volatile String lastFailDesc;
    
    /**
     * 初始化 Oauth2AuthCodeHelper
     * @param loader 应用类加载器
     */
    public static void init(ClassLoader loader) {
        classLoader = loader;
    }
    
    /**
     * 主动调用获取授权码
     * 通过反射调用 Oauth2AuthCodeService.getAuthSkipResult 方法获取授权码
     *
     * @param appId 应用ID
     * @return code，失败返回null
     */
    public static String getAuthCode(String appId) {
        return getAuthCode(appId, "auth_base");
    }

    /** 按指定 scope 取授权码（0.1963：d3games 找茺游戏侧用 auth_user，见 spec-0.1963）。 */
    public static String getAuthCode(String appId, String scope) {
        return getAuthCodeInternal(appId, scope, "mobilegw_android", null, "tinyapp", false);
    }

    /**
     * JS 验证用（0.1964）：按指定参数取码，只返回码尾 4 位与长度，不返回码本身。
     * 用于找 WX69 型码是哪个请求参数决定的（fromSystem / pageUrl / channel / scope）。
     */
    public static String getAuthCodeTail(String appId, String scope, String fromSystem,
                                         String pageUrl, String channel) {
        String code = getAuthCodeInternal(appId, scope, fromSystem, pageUrl, channel, false);
        if (code == null || code.isEmpty()) {
            return "";
        }
        return code.length() + ":" + code.substring(Math.max(0, code.length() - 4));
    }

    /** JS 验证用（0.1965）：按指定参数取完整码。 */
    public static String getAuthCodeFull(String appId, String scope, String fromSystem,
                                         String pageUrl, String channel) {
        return getAuthCodeInternal(appId, scope, fromSystem, pageUrl, channel, false);
    }

    /**
     * 0.1966：带 App 的取码。反编译证实 `getAuthSkipResult` 里
     * `tinyAppId = app == null ? "" : app.getAppId()`，mod 传 null 导致 tinyAppId 为空，
     * 服务端发的码是通用码，d3games 不认。传一个 getAppId() 返回目标 appId 的代理 App，
     * 服务端按小游戏发码。JS 验证有效后才按游戏接入。
     */
    public static String getAuthCodeWithApp(String appId, String scope) {
        return getAuthCodeInternal(appId, scope, "mobilegw_android", null, "tinyapp", true);
    }

    /**
     * 造一个只实现 getAppId() 的 App 代理：getAppId() 返回目标 appId，其余方法返回缺省值。
     * getAuthSkipResult 只读 app.getAppId()（见反编译），其余方法不会被调到。
     */
    private static volatile String lastAppProxyStatus = "not_called";

    /** JS 诊断用（0.1967）：上次 makeAppProxy 的结果，ok / fail:<原因> / not_called。 */
    public static String getAppProxyStatus() {
        return lastAppProxyStatus;
    }

    private static Object makeAppProxy(final String appId) {
        try {
            Class<?> appClass = XHelpers.findClass(
                    "com.alibaba.ariver.app.api.App", classLoader);
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                    classLoader,
                    new Class<?>[]{appClass},
                    new java.lang.reflect.InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, java.lang.reflect.Method method,
                                             Object[] args) {
                            String name = method.getName();
                            if ("getAppId".equals(name)) {
                                return appId;
                            }
                            Class<?> ret = method.getReturnType();
                            if (!ret.isPrimitive()) {
                                return null;
                            }
                            if (ret == boolean.class) {
                                return false;
                            }
                            if (ret == int.class) {
                                return 0;
                            }
                            if (ret == long.class) {
                                return 0L;
                            }
                            if (ret == float.class) {
                                return 0f;
                            }
                            if (ret == double.class) {
                                return 0d;
                            }
                            if (ret == byte.class) {
                                return (byte) 0;
                            }
                            if (ret == short.class) {
                                return (short) 0;
                            }
                            if (ret == char.class) {
                                return (char) 0;
                            }
                            return null;
                        }
                    });
            lastAppProxyStatus = "ok";
            return proxy;
        } catch (Throwable t) {
            lastAppProxyStatus = "fail:" + String.valueOf(t).substring(0, Math.min(120, String.valueOf(t).length()));
            Log.error(TAG + " 造 App 代理失败: " + t);
            return null;
        }
    }

    private static String getAuthCodeInternal(String appId, String scope, String fromSystem,
                                              String pageUrl, String channel, boolean withApp) {
        try {
            if (classLoader == null) {
                Log.error("Oauth2AuthCodeHelper 未初始化，请先调用 init 方法");
                return null;
            }
            // 1. 获取并实例化 Oauth2AuthCodeServiceImpl 类
            Class<?> oauth2AuthCodeServiceImplClass = XHelpers.findClass(
                    "com.alibaba.ariver.rpc.biz.proxy.Oauth2AuthCodeServiceImpl",
                    classLoader
            );
            Object oauth2AuthCodeServiceImpl = XHelpers.newInstance(oauth2AuthCodeServiceImplClass);
            
            // 2. 获取并实例化 AuthSkipRequestModel 类
            Class<?> authSkipRequestModelClass = XHelpers.findClass(
                    "com.alibaba.ariver.permission.openauth.model.request.AuthSkipRequestModel",
                    classLoader
            );
            Object authSkipRequestModel = XHelpers.newInstance(authSkipRequestModelClass);
            
            // 3. 设置 AuthSkipRequestModel 的参数
            XHelpers.callMethod(authSkipRequestModel, "setAppId", appId);
            XHelpers.callMethod(
                    authSkipRequestModel,
                    "setCurrentPageUrl",
                    pageUrl == null || pageUrl.isEmpty()
                            ? "https://" + appId + ".hybrid.alipay-eco.com/index.html" : pageUrl
            );
            XHelpers.callMethod(authSkipRequestModel, "setFromSystem",
                    fromSystem == null || fromSystem.isEmpty() ? "mobilegw_android" : fromSystem);
            // Java 中 List.of 是不可变列表，对应 Kotlin 的 listOf
            XHelpers.callMethod(authSkipRequestModel, "setScopeNicks",
                    Collections.singletonList(scope == null || scope.isEmpty() ? "auth_base" : scope));
            // state 必须是这个写死常量：0.1837 改成每次随机 UUID 后上机直接拿不到码
            //（getAuthCode 干净返回 null、无异常，说明 OAuth 服务认这个固定 state 值）；
            // 随机 state 这条路已证伪，不要再试
            XHelpers.callMethod(
                    authSkipRequestModel,
                    "setState",
                    "QnJpbmcgc21hbGwgYW5kIGJlYXV0aWZ1bCBjaGFuZ2VzIHRvIHRoZSB3b3JsZA=="
            );
            XHelpers.callMethod(authSkipRequestModel, "setIsvAppId", "");
            XHelpers.callMethod(authSkipRequestModel, "setExtInfo", new HashMap<String, String>());
            
            // 构建并设置 appExtInfo 参数
            HashMap<String, String> appExtInfo = new HashMap<>();
            appExtInfo.put("channel", channel == null || channel.isEmpty() ? "tinyapp" : channel);
            appExtInfo.put("clientAppId", appId);
            XHelpers.callMethod(authSkipRequestModel, "setAppExtInfo", appExtInfo);
            // 4. 调用 getAuthSkipResult 方法获取授权结果
            // 0.1966：withApp 时传 App 代理（getAppId() 返回目标 appId），使服务端按小游戏发码；
            // 否则沿用 null（原行为，tinyAppId 为空）。
            Object appArg = withApp ? makeAppProxy(appId) : null;
            Object authSkipResult = XHelpers.callMethod(
                    oauth2AuthCodeServiceImpl,
                    "getAuthSkipResult",
                    "AP",
                    appArg,
                    authSkipRequestModel
            );
            
            // 5. 解析返回结果中的授权码
            if (authSkipResult != null) {
                Object authExecuteResult = XHelpers.callMethod(authSkipResult, "getAuthExecuteResult");
                if (authExecuteResult != null) {
                    Object authCodeObj = XHelpers.callMethod(authExecuteResult, "getAuthCode");
                    return authCodeObj instanceof String ? (String) authCodeObj : null;
                }
            }
            
            return null;
        } catch (Throwable e) {
            // 返回 null 与「确实没有授权码」无法区分，必须留痕（原先被注释掉，等于失败无迹可查）；
            // 但同一失败会随每次请求重复出现，故只在失败描述变化时打完整堆栈
            String failDesc = String.valueOf(e);
            if (!failDesc.equals(lastFailDesc)) {
                lastFailDesc = failDesc;
                Log.printStackTrace(TAG + " 主动调用获取授权码失败", e);
            } else {
                Log.error(TAG + " 主动调用获取授权码失败: " + failDesc);
            }
            return null;
        }
    }
    
    /**
     * 私有化构造方法，避免类被实例化（对应 Kotlin 的 object 单例）
     */
    private AuthCodeHelper() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }
}