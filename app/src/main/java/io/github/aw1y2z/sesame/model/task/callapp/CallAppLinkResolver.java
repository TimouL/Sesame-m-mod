package io.github.aw1y2z.sesame.model.task.callapp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

import io.github.aw1y2z.sesame.data.ModelGroup;

/**
 * 分组跳转动态解析：按 sceneCode 调 queryCallAppSchema，现查现跳。
 * <p>分组 → sceneCode 注册表（UI 与宿主共用同一张表；宿主侧按表校验，不接受广播里
 * 传来的任意 sceneCode）：
 * <ul>
 *   <li>ORCHARD（农场）→ "ORCHARD"：AntOrchard 的 doFarmTask 场景码，mod 代码里多处出现；</li>
 *   <li>OCEAN（海洋）→ "ANTOCEAN_TASK"：AntOcean 任务列表的场景码。</li>
 * </ul>
 * <p>XR 的场景列表里还出现过 ANTFOREST_VITALITY_TASK / ANTFOREST_NORMAL_DRAW_TASK
 * （森林活力值/抽奖相关），未接分组映射，待真机验证解析结果后再决定。
 * STALL（新村）、MEMBER（会员）、GOLDENBEANS（金豆）、SPECIES（物种）暂无可用
 * sceneCode，不编造、不接。0.1844 复查：GREEN_FINANCE（绿色金融）、ANSWER_AI
 * 同样无可用 sceneCode/链接（查过 XR 的 AlipayThirdJumpTask.js 场景码列表、
 * 全部已抓脚本的 queryCallAppSchema 调用点、以及 mod 里的 appId/链接常量，
 * 均无）；BASE、OTHER 不设分组跳转，MAGIC_BOX 是综合型、跳转挂在子功能行上。
 * <p>解析优先级（XR 实证）：响应 success 为 true → channelLandingUrlLink → 遍历
 * schemaConfigList[]，每项先取 channelDeepLink 再取 channelMarketLink，第一个非空的用。
 * 响应可能包在 data 里，也可能直接在顶层，两层都查。完整 URL 永不记日志（可能带 token）。
 * <p>日志走 {@link CallAppLog}：过程只进运行（无作用域回落共享桥面包屑），失败原始
 * 回包只经长诊断进异常、预期业务失败只进运行；本层不计数、不出最终行，提示归调用方。
 */
public class CallAppLinkResolver {

    /** 分组 → sceneCode（只登记代码里真实出现过的，不编造） */
    public static final Map<ModelGroup, String> SCENE_CODES_BY_GROUP;
    static {
        Map<ModelGroup, String> map = new EnumMap<>(ModelGroup.class);
        map.put(ModelGroup.ORCHARD, "ORCHARD");
        map.put(ModelGroup.OCEAN, "ANTOCEAN_TASK");
        SCENE_CODES_BY_GROUP = Collections.unmodifiableMap(map);
    }

    /** 解析分组的跳转链接：成功返回链接，失败返回 null（原因已记运行/异常日志） */
    public static String resolve(ModelGroup group) {
        if (group == null) {
            return null;
        }
        String sceneCode = SCENE_CODES_BY_GROUP.get(group);
        if (sceneCode == null) {
            CallAppLog.runtime("动态跳转[" + group.getName()
                    + "]跳过：未登记 sceneCode，未发查询，定论交调用方");
            return null;
        }
        try {
            String resp = CallAppRpcCall.queryCallAppSchema(sceneCode);
            if (resp == null || resp.isEmpty()) {
                CallAppLog.failure("动态跳转[" + group.getName() + "]查询",
                        CallAppRpcCall.OP, "EMPTY_RESPONSE",
                        "动态跳转[" + sceneCode + "]查询无响应", resp,
                        "不打开链接，交调用方提示未找到跳转链接",
                        "分组=" + group.getName() + "；sceneCode=" + sceneCode);
                return null;
            }
            JSONObject root = new JSONObject(resp);
            JSONObject obj = root.optJSONObject("data");
            if (obj == null) {
                obj = root;
            }
            if (!obj.optBoolean("success", false)) {
                CallAppLog.failure("动态跳转[" + group.getName() + "]查询",
                        CallAppRpcCall.OP, "SUCCESS_FALSE",
                        "动态跳转[" + sceneCode + "]服务端未成功", resp,
                        "不打开链接，交调用方提示未找到跳转链接",
                        "分组=" + group.getName() + "；sceneCode=" + sceneCode);
                return null;
            }
            String url = optNonEmpty(obj, "channelLandingUrlLink");
            String source = "channelLandingUrlLink";
            if (url == null) {
                JSONArray list = obj.optJSONArray("schemaConfigList");
                if (list != null) {
                    for (int i = 0; i < list.length() && url == null; i++) {
                        JSONObject item = list.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        url = optNonEmpty(item, "channelDeepLink");
                        if (url != null) {
                            source = "schemaConfigList.channelDeepLink";
                        } else {
                            url = optNonEmpty(item, "channelMarketLink");
                            if (url != null) {
                                source = "schemaConfigList.channelMarketLink";
                            }
                        }
                    }
                }
            }
            if (url == null) {
                CallAppLog.failure("动态跳转[" + group.getName() + "]解析",
                        CallAppRpcCall.OP, "NO_LINK",
                        "动态跳转[" + sceneCode + "]无可用链接", resp,
                        "不打开链接，交调用方提示未找到跳转链接",
                        "分组=" + group.getName() + "；sceneCode=" + sceneCode);
                return null;
            }
            CallAppLog.runtime("动态跳转[" + group.getName() + "/" + sceneCode
                    + "]已解析[" + source + "]（过程）");
            return url;
        } catch (Throwable t) {
            CallAppLog.exception("动态跳转[" + group.getName() + "]解析",
                    CallAppRpcCall.OP, t, "返回无链接");
            return null;
        }
    }

    private static String optNonEmpty(JSONObject jo, String key) {
        String v = jo.optString(key, null);
        return (v == null || v.isEmpty()) ? null : v;
    }

}
