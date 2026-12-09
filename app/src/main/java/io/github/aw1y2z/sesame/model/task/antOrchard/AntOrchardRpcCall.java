package io.github.aw1y2z.sesame.model.task.antOrchard;

import android.util.Base64;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.entity.RpcEntity;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

public class AntOrchardRpcCall {

    /* 0.1904 P0-4：VERSION 只留给无 XR 证据 / 另有 P0 归属的方法
     *（mowGrassInfo、batchHireAnimal*、orchardSyncIndex、orchardSign、
     * noticeGame、queryOptionalPlay=P0-8、doFarmTask 共用方法）；其余 F() 调用点已统一用 F_FIELDS
     *（20261022.01 / commonapp）。 */
    private static final String VERSION = "20250812.01";

    /* 0.1904 P0-4：ib [55] / Ja [15] 形——inHomepage "true" + F() 缺省
     *（反汇编 + 02:00 活体包 00:26:46 逐字段证实）。 */
    public static String orchardIndex() {
        return ApplicationHook.requestString("com.alipay.antfarm.orchardIndex", "[{\"inHomepage\":\"true\"," + F_FIELDS + "}]");
    }

    public static String mowGrassInfo() {
        return ApplicationHook.requestString("com.alipay.antorchard.mowGrassInfo", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"showRanking\":true,\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String batchHireAnimalRecommend(String orchardUserId) {
        return ApplicationHook.requestString("com.alipay.antorchard.batchHireAnimalRecommend", "[{\"orchardUserId\":\"" + orchardUserId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"sceneType\":\"weed\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String batchHireAnimal(List<String> recommendGroupList) {
        return ApplicationHook.requestString("com.alipay.antorchard.batchHireAnimal", "[{\"recommendGroupList\":[" + String.join(",", recommendGroupList) + "],\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"sceneType\":\"weed\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    /* 0.1904 P0-4：ya [58]——'"from":"entry",' + F('FUGUO')。 */
    public static String extraInfoGet() {
        return ApplicationHook.requestString("com.alipay.antorchard.extraInfoGet", "[{\"from\":\"entry\",\"requestType\":\"NORMAL\",\"sceneCode\":\"FUGUO\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]");
    }

    /* 0.1904 P0-4：ya [58]——bizCode/bizParam + F() 缺省。 */
    public static String extraInfoSet() {
        return ApplicationHook.requestString("com.alipay.antorchard.extraInfoSet", "[{\"bizCode\":\"fertilizerPacket\",\"bizParam\":{\"action\":\"queryCollectFertilizerPacket\"}," + F_FIELDS + "}]");
    }

    /* 0.1901 P0-1：Ba [65] 查询报文——activityType 补为 XR 的 7 项（原 5 项缺
     * LIMITED_TIME_CHALLENGE 与 LOTTERY_PLUS）；treeLevel 参数由调用方传当前树等级
     * （首轮 1，U-3）。
     * 0.1904 P0-4：source/version 统一为 F() 缺省（反汇编 + 02:00 活体包
     * 00:25:01 逐字段证实；字段序按活体包）。 */
    public static String querySubplotsActivity(String treeLevel) {
        return ApplicationHook.requestString("com.alipay.antorchard.querySubplotsActivity", "[{\"activityType\":[\"WISH\",\"BATTLE\",\"HELP_FARMER\",\"DEFOLIATION\",\"CAMP_TAKEOVER\",\"LIMITED_TIME_CHALLENGE\",\"LOTTERY_PLUS\"],\"inHomepage\":false,\"treeLevel\":\"" + treeLevel + "\"," + F_FIELDS + "}]");
    }

    /* 0.1901 P0-1：Ba [65] DEFOLIATION 分支——activityId 写死 "antorchard_defoliation"，
     * 无 optionKey 字段，source "senlinluoye"（XR 的 F(undefined, "senlinluoye")；
     * 这是该分支的逐调用值，不是全局 F 缺省的改动）。
     * 0.1904 P0-4：version 统一为 F() 的 20261022.01。 */
    public static String triggerSubplotsActivityDefoliation() {
        return ApplicationHook.requestString("com.alipay.antorchard.triggerSubplotsActivity", "[{\"activityId\":\"antorchard_defoliation\",\"activityType\":\"DEFOLIATION\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"senlinluoye\",\"version\":\"20261022.01\"}]");
    }

    /* 0.1904 P0-4：Ba [65] WISH 分支——activityId + activityType + optionKey
     * + F() 缺省（XR 串里的换行+空格是源码换行，JSON 空白，不复现）。 */
    public static String triggerSubplotsActivity(String activityId, String activityType, String optionKey) {
        return ApplicationHook.requestString("com.alipay.antorchard.triggerSubplotsActivity", "[{\"activityId\":\"" + activityId + "\",\"activityType\":\"" + activityType + "\",\"optionKey\":\"" + optionKey + "\"," + F_FIELDS + "}]");
    }

    /* 0.1904 P0-4：wa [66]——体只有 activityId + F()，XR 无 activityType 字段
     *（反汇编 L5857–5901；mod 旧体多此字段且 source/version 是页面值）。 */
    public static String receiveOrchardRights(String activityId) {
        return ApplicationHook.requestString("com.alipay.antorchard.receiveOrchardRights", "[{\"activityId\":\"" + activityId + "\"," + F_FIELDS + "}]");
    }

    /* 七日礼包
     * 0.1904 P0-4：Ba LOTTERY_PLUS 分支——F(undefined, 'ch_appcenter__chsub_9patch')：
     * source 保持 9patch，version 统一为 20261022.01。 */
    public static String drawLottery() {
        return ApplicationHook.requestString("com.alipay.antorchard.drawLottery", "[{\"lotteryScene\":\"receiveLotteryPlus\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"20261022.01\"}]");
    }

    public static String orchardSyncIndex() {
        return ApplicationHook.requestString("com.alipay.antorchard.orchardSyncIndex", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"syncIndexTypes\":\"QUERY_MAIN_ACCOUNT_INFO\",\"version\":\"" + VERSION + "\"}]");
    }

    /**
     * 施肥。{@code plantScene} 必须是当前已切换到的场景（{@code main}/{@code yeb}）：
     * 报文里声明成别的场景，服务端会回 P03「平行场景信息异常」，余额宝(摇钱树)场景就施肥失败。
     * <p>0.1888：照 XR ap [16]——单次时省略 {@code useBatchSpread} 字段（只批量时发 true）。
     * <p>0.1904 P0-4：source/version 统一为 F() 缺省；补 G() 后缀（XR ap [16] /
     * va 内联 + 02:00 活体包 00:26:48）：有真实 wua 时
     * {@code "useWua":true,"wua":"<实值>"}，无 wua 时回落
     * {@code "useWua":false,"wua":"null"}。字段序按活体包
     *（F 字段、useWua、wua、plantScene、useBatchSpread）。
     */
    public static String orchardSpreadManure(String plantScene, Boolean useBatchSpread, String wua) {
        String scene = (plantScene == null || plantScene.isEmpty()) ? "main" : plantScene;
        String batchField = Boolean.TRUE.equals(useBatchSpread) ? ",\"useBatchSpread\":true" : "";
        String gFields = (wua != null && !wua.isEmpty())
                ? ",\"useWua\":true,\"wua\":\"" + wua + "\""
                : ",\"useWua\":false,\"wua\":\"null\"";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSpreadManure", "[{" + F_FIELDS + gFields + ",\"plantScene\":\"" + scene + "\"" + batchField + "}]");
    }

    /**
     * 0.1888：XR Ca [67] 的 refinedOperation（取服务端广告清单，xlight 主路）。
     * 体：actionId + appMode normal + diversionSource 空 + F() 默认字段。
     * 响应 contentList[].bizExtInfo：有 taskInfo 的是任务型广告；无 taskInfo 的
     * jumpUrl 里取 spaceCodeFeeds（xlight 广告）。
     */
    public static String refinedOperation(String actionId) {
        return ApplicationHook.requestString("com.alipay.antorchard.refinedOperation",
                "[{\"actionId\":\"" + actionId + "\",\"appMode\":\"normal\",\"diversionSource\":\"\","
                        + F_FIELDS + "}]");
    }

    /**
     * 0.1888：XR Ra [102] 的 mtop 浇水（施肥 tb 接口，与 ap 的 orchardSpreadManure 并列）。
     * 参数照 Ra 原样：sceneCode FUGUO、asac 写死、from tmall_farm_shouye；
     * waterTimes 为本次次数（无 itemId 时只传 count；有 itemId 走
     * {@link #wateringMtopWithItem}，waterTimes 恒 20）。
     * 响应无抓包实证：调用方用 {@link #parseMtopData} 解包后自行判定；失败返回 null。
     */
    public static String wateringMtop(int waterTimes) {
        try {
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            data.put("asac", "2A19C16IJIE4Y2W1JV7FR3");
            data.put("from", "tmall_farm_shouye");
            data.put("bizType", "");
            data.put("bizToken", "");
            data.put("extraParams", "");
            data.put("waterTimes", waterTimes);
            JSONObject headers = new JSONObject();
            headers.put("Referer", PLANT_TREE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.tmall.farm.orchard.plant.watering", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 0.1912 P0-6：XR Ra [102] 有 itemId 形态——waterTimes 恒 20。
     * 体照 Ra 原样：sceneCode FUGUO、asac 写死、from tmall_farm_shouye、
     * extraParams '{"itemId":"&lt;id&gt;"}'。响应无抓包实证，调用方用
     * {@link #parseMtopData} 解包后自行判定；失败返回 null。
     */
    public static String wateringMtopWithItem(String itemId) {
        try {
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            data.put("asac", "2A19C16IJIE4Y2W1JV7FR3");
            data.put("from", "tmall_farm_shouye");
            data.put("bizType", "");
            data.put("bizToken", "");
            data.put("extraParams", "{\"itemId\":\"" + itemId + "\"}");
            data.put("waterTimes", 20);
            JSONObject headers = new JSONObject();
            headers.put("Referer", PLANT_TREE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.tmall.farm.orchard.plant.watering", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 0.1912 P0-6：XR Qa [101] 第 1 步——查背包。
     * extra.set，{sceneCode FUGUO, bizCode farmItem,
     * bizParam '{"action":"queryBagInfo","resetTip":false}'}。
     * Referer 取 wateringMtop 同款（Qa 的 Referer 反汇编无定义）。
     * 响应取 itemList / shopItemList / shopStrategyCode，调用方用
     * {@link #parseMtopData} 解包；失败返回 null。
     */
    public static String queryBagInfo() {
        try {
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            data.put("bizCode", "farmItem");
            data.put("bizParam", "{\"action\":\"queryBagInfo\",\"resetTip\":false}");
            JSONObject headers = new JSONObject();
            headers.put("Referer", PLANT_TREE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.tmall.farm.orchard.extra.set", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 0.1912 P0-6：XR Qa [101] 第 3 步——兑换 20 次道具。
     * mtop.latour2.strategy.issue，{sceneCode FUGUO, strategyCode,
     * channel lafite_babafarm_beibao, asac '', selectedBenefitCode,
     * extraData '{"reason":"exchange_farm_item"}'}。
     * strategyCode 取 queryBagInfo 响应顶层的 shopStrategyCode（不是找到的 item）。
     * selectedBenefitCode 为 null 时不发该字段（XR 是 undefined，桥上等价于省略）。
     * 响应取 data.outerInstanceId，调用方用 {@link #parseMtopData} 解包；失败返回 null。
     */
    public static String issueFarmItem(String strategyCode, String selectedBenefitCode) {
        try {
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            if (strategyCode != null) {
                data.put("strategyCode", strategyCode);
            }
            data.put("channel", "lafite_babafarm_beibao");
            data.put("asac", "");
            if (selectedBenefitCode != null) {
                data.put("selectedBenefitCode", selectedBenefitCode);
            }
            data.put("extraData", "{\"reason\":\"exchange_farm_item\"}");
            JSONObject headers = new JSONObject();
            headers.put("Referer", PLANT_TREE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.latour2.strategy.issue", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 0.1912 P0-6：XR Qa [101] 第 4 步——按 id 查道具。
     * extra.set，{sceneCode FUGUO, bizCode farmItem,
     * bizParam '{"action":"queryItem","itemCode":"watering_times_20","itemId":"&lt;id&gt;"}'}。
     * 调用方用 {@link #parseMtopData} 解包，data 为 null 即失败；失败返回 null。
     */
    public static String queryFarmItem(String itemId) {
        try {
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            data.put("bizCode", "farmItem");
            data.put("bizParam", "{\"action\":\"queryItem\",\"itemCode\":\"watering_times_20\",\"itemId\":\"" + itemId + "\"}");
            JSONObject headers = new JSONObject();
            headers.put("Referer", PLANT_TREE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.tmall.farm.orchard.extra.set", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /* 0.1904 P0-4：Ja [15]——'"ignoreLimit":false,"taskType":"…",' + F(sceneCode)；
     * 字段序按 Ja（ignoreLimit、taskType，再接 F 字段）。 */
    public static String receiveTaskAward(String sceneCode, String taskType) {
        return ApplicationHook.requestString("com.alipay.antiep.receiveTaskAward", "[{\"ignoreLimit\":false,\"taskType\":\"" + taskType + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]");
    }

    public static String orchardListTask() {
        // 0.1882 P2-1：照 XR za [60] + 午夜抓包补齐四字段；version 改 F() 的 20261022.01；
        // source 不再写死 9patch——照 za 的 p 表轮换（见 nextListSource）。
        String args = "[{\"enableSwitchSceneList\":[\"main\",\"yeb\"],\"enableTeamType\":[\"help\",\"team\"],\"addWidget\":false,\"hasYebActivityEntrance\":true,\"plantHiddenMMC\":\"false\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"" + nextListSource() + "\",\"version\":\"" + LIST_TASK_VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardListTask", args);
    }

    /** orchardListTask 的 version：XR 侧 F() 的统一版本（finishTask/triggerTbTask 同款）。 */
    private static final String LIST_TASK_VERSION = "20261022.01";

    /**
     * orchardListTask 的 source 轮换（XR za [60] / _eval_ 行 467–495）：
     * p = [zhifujianglizhitiao1000, wodekuaidi, senlinluoye, gonggexiguan, xianyu]，
     * 每拉一次取一个当日未用过的，用完则随机（照 za：r 用完取随机）。
     * sceneCode 恒为 ORCHARD（F 默认值），轮换的是 source——报告初版“sceneCode 轮换”是错的。
     */
    private static final String[] LIST_SOURCES = {
            "zhifujianglizhitiao1000", "wodekuaidi", "senlinluoye", "gonggexiguan", "xianyu"
    };
    private static String listSourceDate = "";
    private static final Set<String> listSourcesUsedToday = new HashSet<>();

    private static synchronized String nextListSource() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (!today.equals(listSourceDate)) {
            listSourceDate = today;
            listSourcesUsedToday.clear();
        }
        for (String s : LIST_SOURCES) {
            if (!listSourcesUsedToday.contains(s)) {
                listSourcesUsedToday.add(s);
                return s;
            }
        }
        String s = LIST_SOURCES[(int) (Math.random() * LIST_SOURCES.length)];
        listSourcesUsedToday.add(s);
        return s;
    }

    public static String orchardSign() {
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSign", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"signScene\":\"ANTFARM_ORCHARD_SIGN_V2\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    /** finishTask 完成上报专用 source/version（0.1868，照 XR 成功请求）：
     * 共用 VERSION 不改——那是全模块其它 RPC 的版本，只改 finishTask 这两个字段。 */
    private static final String FINISH_TASK_SOURCE = "ch_appcenter__chsub_commonapp";
    private static final String FINISH_TASK_VERSION = "20261022.01";

    public static String finishTask(String sceneCode, String taskType) {
        String userId = UserIdMap.getCurrentUid();
        String args = "[{\"outBizNo\":\"" + userId + System.currentTimeMillis() + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + FINISH_TASK_SOURCE + "\",\"taskType\":\"" + taskType + "\",\"userId\":\"" + userId + "\",\"version\":\"" + FINISH_TASK_VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.finishTask", args);
    }

    /**
     * 按 bizKey 完成任务（{@code com.alipay.antfarm.doFarmTask}）。
     * <p>乐园游戏类任务（taskId 形如 {@code ORCHARD_NCLY_*}、groupId {@code ORCHARD_NCLY_GAME_IAA} 等）
     * 服务端拒绝 {@code com.alipay.antiep.finishTask}（400000040 不支持rpc调用），与庄园抽抽乐同型；
     * 庄园的正解就是这条接口（2026-09-22 实测 cclyx / ipccl 前缀的游戏任务走它全部成功）。
     */
    public static String doFarmTask(String bizKey, String taskSceneCode) {
        // 另一种实现方案 payload 只剩一份实现，见 TaskAlternative.request（version 沿用本模块的 VERSION）。
        // 场景码必须传本模组的 ORCHARD：兜底默认是庄园的 ANTFARM，会被判"场景不合法"
        return TaskAlternative.request(bizKey, taskSceneCode, VERSION, "ORCHARD");
    }

    public static String triggerTbTask(String taskId, String taskPlantType) {
        // 0.1882 P2-3：照 XR U 的 triggerTbTask（F() 默认）：source 改 commonapp、
        // version 改 20261022.01（mod 原 9patch/20250812.01 已验证可领奖，低优先级对齐）。
        return ApplicationHook.requestString("com.alipay.antfarm.triggerTbTask", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"" + FINISH_TASK_SOURCE + "\",\"taskId\":\"" + taskId + "\",\"taskPlantType\":\"" + taskPlantType + "\",\"version\":\"" + FINISH_TASK_VERSION + "\"}]");
    }

    public static String orchardSeedList() {
        // 0.1884：体对齐 XR Ya [37] 老路（F() 默认：version 20261022.01、source commonapp），
        // 旧体（20250812.01/my-recentlyUsed）无调用方、未证实，以 XR 实证为准。
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSeedList", "[{\"from\":\"SEED_LIST\",\"page\":0,\"pvuuid\":\"" + System.currentTimeMillis() + "\"," + F_FIELDS + "}]");
    }

    public static String orchardSelectSeed(String seedCode) {
        // 0.1884：体对齐 XR Ya [37] 老路：补 "supplyUpgrade":false，F() 默认。
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSelectSeed", "[{\"supplyUpgrade\":false,\"seedCode\":\"" + seedCode + "\"," + F_FIELDS + "}]");
    }

    /* 砸金蛋 */
    public static String queryGameCenter() {
        // 0.1898：体对齐 XR Da [73] 行 44–69 的 queryGameCenter 调用（真包
        // rpc_com.alipay.antorchard.queryGameCenter_20261203-025835-051_250.js params）：
        // 须带 "queryGameCenterTheme":true（取 gameThemeList），source 是
        // ch_appcenter__chsub_commonapp（不是 9patch），version 20261022.01
        //（不是 VERSION 的 20250812.01）。旧体三处不符。
        return ApplicationHook.requestString("com.alipay.antorchard.queryGameCenter", "[{\"queryGameCenterTheme\":true,\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]");
    }

    public static String noticeGame(String appId) {
        return ApplicationHook.requestString("com.alipay.antorchard.noticeGame", "[{\"appId\":\"" + appId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_9patch\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String submitUserAction(String gameId) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.submitUserAction", "[{\"actionCode\":\"enterGame\",\"gameId\":\"" + gameId + "\",\"paladinxVersion\":\"2.0.13\",\"source\":\"gameFramework\"}]");
    }

    public static String submitUserPlayDurationAction(String gameAppId, String source) {
        return ApplicationHook.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.submitUserPlayDurationAction", "[{\"gameAppId\":\"" + gameAppId + "\",\"playTime\":32,\"source\":\"" + source + "\",\"statisticTag\":\"\"}]");
    }

    /**
     * 砸金蛋（XR Da [73] 原样：一次批量砸 batchSmashCount 个蛋）。
     * <p>0.1897：旧体无 batchSmashCount、"seneCode" 拼错（少个 c）、source 9patch、
     * version 20250812.01，四处与 XR Da [73] 行 153–184 + F [7] 默认体不符。
     * 体照 XR 原样：{@code "batchSmashCount": c,"requestType":"NORMAL",
     * "sceneCode":"ORCHARD","source":"ch_appcenter__chsub_commonapp",
     * "version":"20261022.01"}。
     */
    public static String smashedGoldenEgg(int batchSmashCount) {
        return ApplicationHook.requestString("com.alipay.antorchard.smashedGoldenEgg", "[{\"batchSmashCount\":" + batchSmashCount + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]");
    }

    /* 0.1905 P0-5：P2P 互助框架——XR AntOrchard.js [0] extract + [1] invoke + [5] fetchCode。
     * [0]：code = 已有 shareId，否则 Base64(userId + RandomUtil.getRandomString(5)
     * + 'ANTFARM_ORCHARD_SHARE_P2P')（无分隔符；mod 的同名 getRandomString 是 [a-z0-9] 5 位，
     * 旧实现用的 getRandom 纯数字 + "-" 是错的）。
     * [1]：requestStringAll('com.alipay.antiep.achieveBeShareP2P',
     * '"requestType":"RPC","sceneCode":"ANTFARM_ORCHARD_SHARE_P2P","shareId":"<code>",
     * "source":"ANTFARM_ORCHARD","systemType":"android","version":"0.1.2407011521.59"',
     * executeIntervalInt*2)。第三参未传：值已证实（executeIntervalInt=2000，
     * 02:00 拉数 pacing 分析，见 spec-0.1906 §1），语义仍未证实（延迟/超时/重试
     * 间隔三者之一）；mod 的 requestString 重载是 (tryCount, retryInterval) 两参、
     * 无单 interval 参可对，按现有 mod 用法走 2 参调用；项间 4000ms pacing 由
     * P2P_ITEM_SLEEP_MS 复现（同 spec-0.1906 §1）。
     * [5]：shareP2P 体就是 F('ANTFARM_ORCHARD_SHARE_P2P')（NORMAL + 该 sceneCode +
     * commonapp + 20261022.01），无业务字段、无第三参。 */
    public static String p2pShareCode(String userId, String existingShareId) {
        if (existingShareId != null && !existingShareId.isEmpty()) {
            return existingShareId;
        }
        return Base64.encodeToString((userId + RandomUtil.getRandomString(5) + "ANTFARM_ORCHARD_SHARE_P2P").getBytes(), Base64.NO_WRAP);
    }

    public static String achieveBeShareP2P(String shareId) {
        String args = "[{\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM_ORCHARD_SHARE_P2P\",\"shareId\":\"" + shareId + "\",\"source\":\"ANTFARM_ORCHARD\",\"systemType\":\"android\",\"version\":\"0.1.2407011521.59\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.achieveBeShareP2P", args);
    }

    public static String shareP2P() {
        return ApplicationHook.requestString("com.alipay.antiep.shareP2P", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM_ORCHARD_SHARE_P2P\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]");
    }

    /* 0.1904 P0-4：W [81]——'"plantScene": "' + scene + '",' + F() 缺省
     *（冒号后空格照 XR 原样）。0.1922 P0-15：NOT_PLANTED 分支见下 openPlantScene。 */
    public static String switchPlantScene(String sceneName) {
        return ApplicationHook.requestString("com.alipay.antorchard.switchPlantScene", "[{\"plantScene\": \"" + StringUtil.escapeJson(sceneName) + "\"," + F_FIELDS + "}]");
    }

    /* 0.1922 P0-15：W [81] 的 NOT_PLANTED 分支——开场景（体与 switchPlantScene 同形）。 */
    public static String openPlantScene(String sceneName) {
        return ApplicationHook.requestString("com.alipay.antorchard.openPlantScene", "[{\"plantScene\": \"" + StringUtil.escapeJson(sceneName) + "\"," + F_FIELDS + "}]");
    }

    /* 0.1922 P0-15：XR Ia [80] 余额宝单次施肥——'' + F() + t(G)
     * + ',"useBatchSpread":false,"plantScene":"yeb"'。与 orchardSpreadManure()
     * 的区别：useBatchSpread:false 显式发（ap [16] 单次省略该字段，Ia 显式发
     * false），只走 ap、不走 Va/Wa/Xa。 */
    public static String orchardSpreadManureYeb(String wua) {
        String gFields = (wua != null && !wua.isEmpty())
                ? ",\"useWua\":true,\"wua\":\"" + wua + "\""
                : ",\"useWua\":false,\"wua\":\"null\"";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardSpreadManure",
                "[{" + F_FIELDS + gFields + ",\"useBatchSpread\":false,\"plantScene\":\"yeb\"}]");
    }

    public static String choosePrize(String orderId) {
        return ApplicationHook.requestString("com.alipay.antfarmlite.choosePrize", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"sendOrderId\":\"" + orderId + "\",\"source\":\"ANTFARM_ORCHARD\"}]");
    }

    /* 0.1922 P0-15：XR Ia [80] trigger 体（偏移 310–330）：
     * extInfo{awardMethod:"YEB", tryTrigger:"true"} + type:"modify"。
     * 旧体 type:"trigger" 无 extInfo（与 XR 不符）；Ia 直接触发，不查 revenuePage。 */
    public static String triggerYebMoneyTree() {
        return ApplicationHook.requestString("com.alipay.yebbffweb.needle.yebHome.moneyTree.trigger", "[{\"extInfo\":{\"awardMethod\":\"YEB\",\"tryTrigger\":\"true\"},\"sceneType\":\"default\",\"type\":\"modify\"}]");
    }

    /**
     * 0.1916 P0-9：回访奖励第 1 次调用（XR jb [64] off 23–39 字面量）。
     * diversionSource tmall、source upgrade_tmall_exchange_task、version v2；
     * 无 F()，不用 VERSION（20250812.01）。
     */
    public static String receiveOrchardVisitAwardTmall() {
        return ApplicationHook.requestString("com.alipay.antorchard.receiveOrchardVisitAward", "[{\"diversionSource\":\"tmall\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"upgrade_tmall_exchange_task\",\"version\":\"v2\"}]");
    }

    /**
     * 0.1916 P0-9：回访奖励第 2 次调用（XR jb [64] off 61–97）。
     * 体 = "diversionSource":"widget" + F('ORCHARD','widget_indiegift_android')
     * 展开："requestType":"NORMAL","sceneCode":"ORCHARD",
     * "source":"widget_indiegift_android","version":"20261022.01"。
     */
    public static String receiveOrchardVisitAwardWidget() {
        return ApplicationHook.requestString("com.alipay.antorchard.receiveOrchardVisitAward", "[{\"diversionSource\":\"widget\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"widget_indiegift_android\",\"version\":\"20261022.01\"}]");
    }


    public static String queryOptionalPlay() {
        // 0.1915 P0-8：照 XR Ea [78] off 56–71 字面量。requestType RPC、
        // source goldenbean_closed_page、version 12.12.1；commonDegradeFilterRequest
        // 含 h5Version 20260721.01、无 platform；无 recentAppRecordList；不带 F()。
        String args1 = "[{\"requestType\":\"RPC\",\"sceneCode\":\"ORCHARD\",\"source\":\"goldenbean_closed_page\",\"bizType\":\"ANTORCHARD\",\"version\":\"12.12.1\",\"commonDegradeFilterRequest\":{\"h5Version\":\"20260721.01\",\"unityDeviceLevel\":\"high\",\"appMode\":\"normal\",\"deviceLevel\":\"high\",\"initialized\":true},\"playTypeList\":[\"TASK_TRIGGER\",\"TOP_UP_COUPON\"]}]";
        return ApplicationHook.requestString("com.alipay.charitygamecenter.queryOptionalPlay", args1);
    }

    /**
     * 0.1915 P0-8：乐园领奖（XR Ea [78] off 259–322）。体 = ignoreLimit:true +
     * requestType RPC + source ch_appcenter__chsub_9patch + 任务对象全部字段原样展开
     * （JSON.stringify(d).slice(1,-1)，含 bizInfo 嵌套对象）；无 awardCountForReceive。
     * 旧 receiveTaskAwardantorchard(int, String, String) 只有乐园在用，随本版删掉。
     */
    public static String receiveOptionalPlayAward(JSONObject task) {
        String json = task == null ? "{}" : task.toString();
        String inner = json.length() >= 2 ? json.substring(1, json.length() - 1) : "";
        String args1 = "[{\"ignoreLimit\":true,\"requestType\":\"RPC\",\"source\":\"ch_appcenter__chsub_9patch\"," + inner + "}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantorchard", args1);
    }

    /* ============ 农场抽抽乐（阿肥寻宝记 / 农场抽抽乐普通版） ============ */

    /**
     * 农场抽抽乐-进入/查询活动
     */
    public static String enterDrawActivityantorchard(String activityId, String sceneCode, String source) {
        String args = "[{\"activityId\":\"" + activityId + "\",\"context\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + source + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiepdrawprod.enterDrawActivityantorchard", args);
    }

    /**
     * 0.1971：助农活动期常量（Sesame-F 移植，照抄其 SUPPORT_AGRI_PERIOD_ID）。
     * 当前是昭通苹果；换活动只改这里。
     */
    public static final String SUPPORT_AGRI_PERIOD_ID = "ZHAOTONG_APPLE";

    /**
     * 0.1888：助农刮刮乐专线（XR qa [108]）。
     * 查助农活动：体 periodId ZHAOTONG_APPLE + F() 默认字段（requestType NORMAL /
     * sceneCode ORCHARD / source ch_appcenter__chsub_commonapp / version 20261022.01）。
     * 响应 personal.stages[]，每 stage 有 claimable / stageId / badge / rewardManureAmount。
     */
    public static String querySupportAgriActivity() {
        return ApplicationHook.requestString("com.alipay.antorchard.querySupportAgriActivity",
                "[{" + F_FIELDS + ",\"periodId\":\"" + SUPPORT_AGRI_PERIOD_ID + "\"}]");
    }

    /**
     * 0.1888：助农刮刮乐领阶段奖励（XR qa [108]）：query 体 + stageId。
     */
    public static String claimSupportAgriReward(String stageId) {
        return ApplicationHook.requestString("com.alipay.antorchard.claimSupportAgriReward",
                "[{" + F_FIELDS + ",\"periodId\":\"" + SUPPORT_AGRI_PERIOD_ID + "\",\"stageId\":\"" + stageId + "\"}]");
    }

    /**
     * 农场抽抽乐-请求任务列表
     */
    public static String listTaskantorchard(String sceneCode, String source) {
        String args = "[{\"extend\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"" + source + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.listTaskantorchard", args);
    }

    /**
     * 农场抽抽乐-领取任务奖励（与 {@link #receiveTaskAwardantorchard} 区分：抽抽乐场景无 awardCountForReceive 字段）
     * <p>0.1903 P0-3：体补 {@code extend.appMode}（抓包：XR 第二清单领奖包体含此字段）；
     * taskType 先做引号转义（XR Bb [110] 的 replace(/"/g, '\\"')，本方法拼字符串体）。
     */
    public static String receiveDrawTaskAwardantorchard(String sceneCode, String taskType) {
        String escapedTaskType = taskType == null ? "" : taskType.replace("\"", "\\\"");
        String args = "[{\"extend\":{\"appMode\":\"normal\"},\"ignoreLimit\":true,\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + escapedTaskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantorchard", args);
    }

    /**
     * 0.1918 P0-11：XR Ab [112] 的 drawSync——体 = Z(sceneCode) + activityId。
     * Z 片段（Z [107]）：extend.appMode normal + requestType RPC +
     * sceneCode（调用方传入的 group sceneCode，含 ORCHARD_GOODS_DRAW 的可能）+
     * source antorchard；无 context 字段。旧体写死的 ANTORCHARD_DRAW_TIMES 与
     * context.appMode INT 一并去掉。source 参数随之去掉（Z 里写死 antorchard）。
     */
    public static String drawSyncantorchard(String activityId, String sceneCode) {
        String args = "[{\"extend\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"activityId\": \"" + activityId + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiepdrawprod.drawSyncantorchard", args);
    }

    /**
     * 0.1918 P0-11：XR Ab [112] 的批量抽奖（0.1936 修正：体带 activityId）。
     * 体 = Z(sceneCode) + ,"activityId": "<id>" + ,"times":N + ,"userId":"<uid>"；
     * XR Ab 先把 arg0 重赋为 Z + activityId（反汇编 off 0–23），批量抽奖体
     * 是该 arg0 再拼 times/userId（off 128），所以带 activityId；0.1918 的
     * “不带 activityId”是误读，服务端拒收无 activityId 的体（0.1936 实包验证）。
     * 每批 N = min(10, blance)，由调用方算好传进来。
     */
    public static String batchDrawantorchard(String sceneCode, String activityId, int times, String userId) {
        String args = "[{\"extend\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"activityId\": \"" + activityId + "\",\"times\":" + times + ",\"userId\":\"" + userId + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiepdrawprod.batchDrawantorchard", args);
    }

    /**
     * 农场抽抽乐-完成任务（小游戏/广告等 TODO 任务，尝试自动完成，失败由调用方拉黑）
     * 与 listTaskantorchard 同 facade(antieptask)。
     * <p>0.1882 P1-3：体对齐 XR Bb [110] + 午夜抓包实证（2 条 XR 真实包均 success:true）：
     * 去掉 requestType，outBizNo 改 taskType+时间戳+8 位随机串、无 {@code _} 分隔。
     * mod 旧体（requestType RPC + {@code _} 分隔）的成功率无法证实——farm.log 3 条完成行
     * 两条腿记同一行、runtime log 无记录，无法归因；以 XR 实证为准对齐。
     */
    public static String finishTaskantorchard(String taskType, String sceneCode) {
        // 0.1903 P0-3：XR Bb [110] 先对 taskType 做引号转义（replace(/"/g, '\\"')），
        // 再拼进字符串体（outBizNo 与 taskType 两处都用转义后的值）。
        String escapedTaskType = taskType == null ? "" : taskType.replace("\"", "\\\"");
        String taskTypeRandom = escapedTaskType + System.currentTimeMillis() + RandomUtil.getRandomString(8);
        String requestData = "[{\"outBizNo\":\"" + taskTypeRandom + "\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + escapedTaskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.finishTaskantorchard", requestData);
    }

    /**
     * tb 形 finishTaskantorchard（金豆/矿工/财运签执行器 tb [90] 行 436–508）：
     * body = finishBusinessInfo.bizType + outBizNo(userId+时间戳) + X(bizType)。
     * bizType 只取 'MASTER' / 'ZHIMA'（pa 循环变量；'babafarm' 只是 X 的 source 默认值，
     * 从未作为 tb 的 arg1 出现）。
     */
    public static String finishTaskantorchardTb(String taskType, String sceneCode, String bizType) {
        String userId = UserIdMap.getCurrentUid();
        String requestData = "[{\"finishBusinessInfo\":{\"bizType\":\"" + bizType + "\"},\"outBizNo\":\"" + userId + System.currentTimeMillis() + "\",\"sceneCode\":\"" + sceneCode + "\",\"taskType\":\"" + taskType + "\",\"bizType\":\"" + bizType + "\",\"source\":\"babafarm\",\"version\":\"20260901.01\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.finishTaskantorchard", requestData);
    }

    /* ============ 金豆 tb 驱动 ob/ub/vb（XR AntOrchard.js [88][89][91]，0.1894） ============ */

    /**
     * ob [88] 的同步调用：com.alipay.goldenbean.sync。
     * 体照 XR 原样：X(bizType, 'ch_appcenter__chsub_commonapp') + syncTypeList 6 项。
     * 注意 version 是 X() 的 20260901.01，不是金豆模块的 20260803.01。
     * syncTypeList 顺序照 XR：MARKETING_POPUP, TASK_LIST, FORTUNE_DRAW,
     * GAME_CENTER_FOR_INDEX, DRAINAGE, SPROUT_INFO。
     */
    public static String goldenbeanSync(String bizType) {
        String requestData = "[{\"bizType\":\"" + bizType + "\",\"source\":\"ch_appcenter__chsub_commonapp\",\"syncTypeList\":[\"MARKETING_POPUP\",\"TASK_LIST\",\"FORTUNE_DRAW\",\"GAME_CENTER_FOR_INDEX\",\"DRAINAGE\",\"SPROUT_INFO\"],\"version\":\"20260901.01\"}]";
        return ApplicationHook.requestString("com.alipay.goldenbean.sync", requestData);
    }

    /**
     * 0.1919 P0-12：XR pa [83] 的 goldenbean.index——体 = X(bizType, source) +
     * darwinSceneList 5 项；X 的 version 是 20260901.01（不是金豆模块的 20260803.01）。
     * source 由调用方按 pa 定：ZHIMA 固定 'lianjin'，MASTER 从
     * ['ch_appcenter__chsub_commonapp','babafarm'] 随机取。
     * XR 用 requestStringAll；mod 只有 requestString 桥（见 spec-0.1919 §4）。
     */
    public static String goldenbeanIndexPa(String bizType, String source) {
        String requestData = "[{\"bizType\":\"" + bizType + "\",\"source\":\"" + source + "\",\"version\":\"20260901.01\",\"darwinSceneList\":[\"indexLayoutTwo\",\"indexLoadingOptimization\",\"indexPreRequestCacheAB\",\"taskFlowHandGuideInf\",\"barrageExperiment\"]}]";
        return ApplicationHook.requestString("com.alipay.goldenbean.index", requestData);
    }

    /**
     * 0.1919 P0-12：XR pa [83] 的 goldenbean.sign——体 = X(bizType) +
     * signKey；X 单参 → source 恒 'babafarm'（MASTER/ZHIMA 一样），version 20260901.01。
     */
    public static String goldenbeanSignPa(String bizType, String signKey) {
        String requestData = "[{\"bizType\":\"" + bizType + "\",\"source\":\"babafarm\",\"version\":\"20260901.01\",\"signKey\":\"" + signKey + "\"}]";
        return ApplicationHook.requestString("com.alipay.goldenbean.sign", requestData);
    }

    /**
     * 0.1919 P0-12：XR pa [83] 的 goldenbean.manureExchange——体 = X(bizType) +
     * exchangeBeanAmount；X 单参 → source 恒 'babafarm'，version 20260901.01。
     * 只由 pa 的 MASTER 轮调用（ZHIMA 轮不调，见 spec-0.1919 §4）。
     */
    public static String goldenbeanManureExchangePa(String bizType, int exchangeBeanAmount) {
        String requestData = "[{\"bizType\":\"" + bizType + "\",\"source\":\"babafarm\",\"version\":\"20260901.01\",\"exchangeBeanAmount\":" + exchangeBeanAmount + "}]";
        return ApplicationHook.requestString("com.alipay.goldenbean.manureExchange", requestData);
    }

    /**
     * ub [89] 的领奖调用：com.alipay.antieptask.receiveTaskAwardantorchard。
     * 体照 XR 原样：bizInfo.bizType + ignoreLimit + sceneCode + taskType + X(bizType)。
     * X(bizType) 单参 → source 恒为 'babafarm'（MASTER/ZHIMA 都一样）。
     * 与 {@link #receiveTaskAwardantorchard} 区分：那个是农场领奖体
     * （awardCountForReceive + requestType RPC + source antorchard），不是 ub 的体；
     * 也与 goldenbeansRpcCall.claimAwardOf 区分：那个 version 是 20260803.01，不对。
     */
    public static String receiveTaskAwardUb(String bizType, String sceneCode, String taskType) {
        String requestData = "[{\"bizInfo\":{\"bizType\":\"" + bizType + "\"},\"ignoreLimit\":true,\"sceneCode\":\"" + sceneCode + "\",\"taskType\":\"" + taskType + "\",\"bizType\":\"" + bizType + "\",\"source\":\"babafarm\",\"version\":\"20260901.01\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantorchard", requestData);
    }

    /**
     * vb [91] 的财运签调用：com.alipay.goldenbean.fortuneDraw。
     * 体照 XR 原样：X(bizType) + taskId；X 单参 → source 'babafarm'、version 20260901.01。
     * 响应顶层字段 beanDelta（得豆数）、fortuneDrawBatchTask（批量子任务，走 tb）。
     */
    public static String goldenbeanFortuneDraw(String bizType, String taskId) {
        String requestData = "[{\"bizType\":\"" + bizType + "\",\"source\":\"babafarm\",\"version\":\"20260901.01\",\"taskId\":\"" + taskId + "\"}]";
        return ApplicationHook.requestString("com.alipay.goldenbean.fortuneDraw", requestData);
    }

    /**
     * TAB3 prize.trigger（XR U [61] 行 261–306）：除 contentId=taskId 外全写死。
     */
    public static String prizeTrigger(String taskId) {
        String args = "[{\"activityType\":\"antorchard\",\"seriesId\":\"\",\"contentId\":\"" + taskId + "\"}]";
        return ApplicationHook.requestString("alipay.content.cntactivitymodule.activity.prize.trigger", args);
    }

    /**
     * adtask task.finish（xa [69] 与 tb-spmExtend [90] 行 125–204 共用）：
     * bizId 取广告活动 id，extendInfo 由调用方按 XR 传——xa 传
     * {@code {"multiStageRewardCount":"1"}}，tb-spmExtend 传 {@code {}}。
     */
    public static String adtaskTaskFinish(String bizId, String extendInfoJson) {
        String args = "[{\"bizId\":\"" + bizId + "\",\"extendInfo\":" + extendInfoJson + "}]";
        return ApplicationHook.requestString("com.alipay.adtask.biz.mobilegw.service.task.finish", args);
    }

    /**
     * Ga：orchardIndexDelivery（XR [79] + 午夜抓包实证：inTeam/teamType 等全写死，F() 默认）。
     */
    public static String orchardIndexDelivery() {
        String args = "[{\"commonDegradeResult\":{\"deviceLevel\":\"high\",\"resultReason\":0,\"resultType\":0},\"enableTeamType\":[\"team\"],\"inTeam\":true,\"teamPositionSwitch\":true,\"teamType\":\"team\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"}]";
        return ApplicationHook.requestString("com.alipay.antorchard.orchardIndexDelivery", args);
    }

    /**
     * Ha：indexFeeds（XR [113] + 午夜抓包实证：pageNum 运行时，resultType=0，F() 默认）。
     */
    public static String indexFeeds(int pageNum) {
        String args = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\",\"pageNum\":" + pageNum + ",\"resultType\":0}]";
        return ApplicationHook.requestString("com.alipay.antorchard.indexFeeds", args);
    }

    /**
     * Fa：orchardLazyIndex（XR [114] + 午夜抓包实证：appMode/currentPlantScene/diversionSource/
     * hasWaitExchange 全写死，F() 默认）。
     */
    public static String orchardLazyIndex() {
        String args = "[{\"appMode\":\"normal\",\"canAddHome\":true,\"currentPlantScene\":\"main\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\",\"diversionSource\":\"DEFAULT\",\"hasWaitExchange\":true}]";
        return ApplicationHook.requestString("com.alipay.antorchard.orchardLazyIndex", args);
    }

    /**
     * 悬浮球 consult（GameTask.js ib [416]）：body = {"passThrough": &lt;解码后的 JSON 对象&gt;,
     * "source": chInfo}。passThrough 由调用方把 URL 里的 channelTaskPassThrough 解码后原样传入。
     */
    public static String floatingBallConsult(String passThroughJson, String chInfo) {
        try {
            JSONObject args = new JSONObject();
            args.put("passThrough", new JSONObject(passThroughJson));
            args.put("source", chInfo == null ? "" : chInfo);
            return ApplicationHook.requestString(
                    "com.alipay.gamecenteruprod.biz.rpc.channeltask.floatingball.consult",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 悬浮球 complete（GameTask.js ib [416]）：与 consult 同体；仅当 consult 响应里有
     * data.floatingBallVO 时才调。
     */
    public static String floatingBallComplete(String passThroughJson, String chInfo) {
        try {
            JSONObject args = new JSONObject();
            args.put("passThrough", new JSONObject(passThroughJson));
            args.put("source", chInfo == null ? "" : chInfo);
            return ApplicationHook.requestString(
                    "com.alipay.gamecenteruprod.biz.rpc.channeltask.floatingball.complete",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 悬浮球 driver 直报（GameTask.js ub [417]）：体是字符串拼接，非 JSON 对象；
     * gameId 写死 "xwdsh"（= 向往的生活，U-31 已证实）；gameModuleId 与 trafficDriverId
     * 均取 driverId；source 取 chInfo，缺失时即字面量 "undefined"（照 XR 原样拼串）。
     * 发 requestData=[{体}] + "params":[{体}]（XR requestString 第 5 参 jv3.c 槽位），
     * 经 RpcEntity.requestRawExtra 由 NewRpcBridge 拼进信封。返回响应原文，调用方判 success。
     */
    public static String floatingBallDriverComplete(String driverId, String chInfo) {
        try {
            String body = "\"floatingBallTypeList\": [\"CHANNEL_FLOATING_BALL\"],\"gameId\": \"xwdsh\",\n \"gameModuleId\": \"" + driverId + "\",\"source\": \"" + (chInfo == null ? "undefined" : chInfo) + "\",\"trafficDriverId\": \"" + driverId + "\"";
            // 体是无大括号的片段（XR [417] 原样）；宿主拼成 '[{'+体+'}]' 作 requestData，
            // 第 5 参是 '"params":[{' + 体 + '}]'——两处都要补 '{' '}'，不能只包 '[' ']'。
            String data = "[{" + body + "}]";
            String rawExtra = "\"params\":[{" + body + "}]";
            return ApplicationHook.requestString(new RpcEntity(
                    "com.alipay.gamecenteruprod.biz.rpc.floatingball.complete",
                    data, null, rawExtra));
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 农场抽抽乐-完成任务（互备腿：基于抓包证据，果园任务完成走 com.alipay.antiep.finishTask，NORMAL+userId+version 格式）
     */
    public static String finishTaskantorchardV2(String taskType, String sceneCode, String userId) {
        String outBizNo = userId + System.currentTimeMillis();
        String requestData = "[{\"outBizNo\":\"" + outBizNo + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antorchard\",\"taskType\":\"" + taskType + "\",\"userId\":\"" + userId + "\",\"version\":\"20250812.01\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.finishTask", requestData);
    }


    /**
     * 带参数的 orchardSyncIndex（适配第二个文件中的调用）
     * 注意：这里参数被忽略，调用无参版本
     */
    public static String orchardSyncIndex(String param) {
        return orchardSyncIndex();
    }

    /* ============ 种子生命周期 + 自动合种（0.1884，照 XR AntOrchard.js） ============ */

    /**
     * XR F() 的标准字段（20261022.01 / commonapp）：CreateTeam/JoinTeam/StartInvite/
     * 老路种下共用。F(sceneCode, source) 的默认值就是这两个（dis 行 192–220）。
     */
    private static final String F_FIELDS = "\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"ch_appcenter__chsub_commonapp\",\"version\":\"20261022.01\"";

    /**
     * XR G() 在 Bridge.getSecurityBodyWua 不可用时的回落（dis 行 220–256）：
     * useWua=false，wua="null"。mod 没有 Bridge，走该回落字面量。
     */
    private static final String G_FALLBACK = ",\"useWua\":false,\"wua\":\"null\"";

    /** plantTree.* 的 Mtop Referer（XR Y [104] 写死）。 */
    private static final String PLANT_TREE_REFERER = "https://pages-fast.m.taobao.com/wow/z/hdwk/farm-ssr/tmfarm";
    /** 收获查地址的 Mtop Referer（XR sa [35] 写死，兑换页）。 */
    private static final String EXCHANGE_REFERER = "https://pages-fast.m.taobao.com/wow/z/hdwk/farm-ssr/tmfarm-convert-shop";

    /**
     * plantTree.* 调用（XR M [103] + Y [104]）：走 Mtop {@code mtop.tmall.farm.commonapi.get}，
     * data {@code {"sceneCode":"FUGUO","bizType":op,"bizParam":"{...}"}}（bizParam 是
     * {@code {sceneCode:"FUGUO", ...body}} 拼成的 JSON 串），Referer 为天猫农场页，GET。
     * 返回原始响应字符串（Mtop 信封），调用方用 {@link #parseMtopData} 解包。
     */
    public static String plantTree(String bizType, JSONObject bizParamBody) {
        try {
            JSONObject param = new JSONObject();
            param.put("sceneCode", "FUGUO");
            if (bizParamBody != null) {
                java.util.Iterator<String> keys = bizParamBody.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    param.put(key, bizParamBody.get(key));
                }
            }
            JSONObject data = new JSONObject();
            data.put("sceneCode", "FUGUO");
            data.put("bizType", bizType);
            data.put("bizParam", param.toString());
            JSONObject headers = new JSONObject();
            headers.put("referer", PLANT_TREE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.tmall.farm.commonapi.get", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Mtop 信封解包：取 {@code data}（对象或 JSON 串）→ 业务对象；失败返回 null。
     * <p>XR 的 Mtop.requestData 直接返回解析后的业务对象（sa/yb 读 {@code succeed}/{@code model}），
     * mod 的 MtopCaller 返回的是信封原文，故这里解一层。
     */
    public static JSONObject parseMtopData(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            JSONObject envelope = new JSONObject(resp);
            Object data = envelope.opt("data");
            if (data instanceof JSONObject) {
                return (JSONObject) data;
            }
            if (data instanceof String) {
                String text = (String) data;
                if (!text.isEmpty()) {
                    return new JSONObject(text);
                }
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 收获-查地址（XR sa [35]）：Mtop {@code mtop.tmall.farm.orchard.extra.set}，
     * bizCode=additionalInfo，bizParam={"action":"exchangePageExtraInfo","petId":""}，
     * Referer 为兑换页，GET。调用方用 {@link #parseMtopData} 解包后取
     * {@code addressInfo.areaId}。
     */
    public static String exchangePageExtraInfo() {
        try {
            JSONObject data = new JSONObject();
            data.put("bizCode", "additionalInfo");
            data.put("bizParam", "{\"action\":\"exchangePageExtraInfo\",\"petId\":\"\"}");
            JSONObject headers = new JSONObject();
            headers.put("Referer", EXCHANGE_REFERER);
            return MtopCaller.call(ApplicationHook.getClassLoader(),
                    "mtop.tmall.farm.orchard.extra.set", data.toString(),
                    headers.toString(), false, false, 15000);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 收获-初始化兑换页（XR sa [35]）：{@code plantTree.exchangePageInit}，
     * 体 {petId:"", bizCode:"tmallfarm"}。判 {@code succeed}，取
     * {@code model.tabList} 里第一个 {@code goodsStatus=='OK'} 的项的 petId。
     */
    public static String exchangePageInit() {
        try {
            JSONObject body = new JSONObject();
            body.put("petId", "");
            body.put("bizCode", "tmallfarm");
            return plantTree("plantTree.exchangePageInit", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 收获-兑换提交（XR sa [35]）：{@code plantTree.exchangePart}，
     * 体 {bizCode:"tmallfarm", subCode:"bidExchangeOnline", code:"exchange",
     * areaId, bizId:petId}。判 {@code succeed}。
     * <p>兑换是否真的执行/发货未证实（全量抓包 0 条 exchange 记录）——只按代码实现，
     * 不作断言；收获开关默认关、首轮只记日志。
     */
    public static String exchangePart(String areaId, String petId) {
        try {
            JSONObject body = new JSONObject();
            body.put("bizCode", "tmallfarm");
            body.put("subCode", "bidExchangeOnline");
            body.put("code", "exchange");
            body.put("areaId", areaId == null ? "" : areaId);
            body.put("bizId", petId == null ? "" : petId);
            return plantTree("plantTree.exchangePart", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 种下-新路查表（XR Ya [37]）：{@code plantTree.seedListV2}，
     * 体 {page:0, tabCode:"TAB_TWENTY_SELECT", filterTag:"default",
     * activityId:"606204540179", priceRange:"TWENTY_VALUE",
     * pvuuid: Date.now()+"_TAB_TWENTY_SELECT_default", from:"tmall_farm_shouye"}。
     * 取 {@code model.seedList} 里第一个 {@code goodsStatus=='OK'} 的种子。
     */
    public static String seedListV2() {
        try {
            JSONObject body = new JSONObject();
            body.put("page", 0);
            body.put("tabCode", "TAB_TWENTY_SELECT");
            body.put("filterTag", "default");
            body.put("activityId", "606204540179");
            body.put("priceRange", "TWENTY_VALUE");
            body.put("pvuuid", System.currentTimeMillis() + "_TAB_TWENTY_SELECT_default");
            body.put("from", "tmall_farm_shouye");
            return plantTree("plantTree.seedListV2", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 种下-新路种（XR Ya [37]）：{@code plantTree.plant}，
     * 体 {plantType:"ITEM", seedCode, hdFrom:"tmall_farm_shouye"}。判 {@code succeed}。
     */
    public static String plantTreePlant(String seedCode) {
        try {
            JSONObject body = new JSONObject();
            body.put("plantType", "ITEM");
            body.put("seedCode", seedCode == null ? "" : seedCode);
            body.put("hdFrom", "tmall_farm_shouye");
            return plantTree("plantTree.plant", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 换种-查表（XR yb [106]）：{@code plantTree.changeSeedList}，
     * 体 {pvuuid: Date.now(), deliveryCode, page:0}。
     * deliveryCode 原值照传（'farmPlant20' / 'farmPlant10'），档位以实测为准，不猜。
     */
    public static String changeSeedList(String deliveryCode) {
        try {
            JSONObject body = new JSONObject();
            body.put("pvuuid", System.currentTimeMillis());
            body.put("deliveryCode", deliveryCode == null ? "" : deliveryCode);
            body.put("page", 0);
            return plantTree("plantTree.changeSeedList", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 换种-弹窗（XR yb [106]）：{@code plantTree.changeSeedPop}，
     * 体 {plantId:"SP_2025", hdFrom:"tmall_farm_shouye", seedCode, plantType:"ITEM"}。
     * 取 {@code model.newTreeInfo} / {@code model.preTreeInfo}。
     */
    public static String changeSeedPop(String seedCode) {
        try {
            JSONObject body = new JSONObject();
            body.put("plantId", "SP_2025");
            body.put("hdFrom", "tmall_farm_shouye");
            body.put("seedCode", seedCode == null ? "" : seedCode);
            body.put("plantType", "ITEM");
            return plantTree("plantTree.changeSeedPop", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 换种-换种（XR yb [106]）：{@code plantTree.changeSeed}，与 changeSeedPop 同体。
     * 判 {@code succeed}。
     */
    public static String changeSeed(String seedCode) {
        try {
            JSONObject body = new JSONObject();
            body.put("plantId", "SP_2025");
            body.put("hdFrom", "tmall_farm_shouye");
            body.put("seedCode", seedCode == null ? "" : seedCode);
            body.put("plantType", "ITEM");
            return plantTree("plantTree.changeSeed", body);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 组队-建队（XR ta [57]）：{@code com.alipay.antfarm.orchardCreateTeam}，
     * 体 {"teamName":设置, "teamType":设置} + F() + G()。
     * XR 写死 "同心协力好朋友"/"friend"；mod 用设置（默认家人队 family，11-30 实测证实可用）。
     */
    public static String orchardCreateTeam(String teamName, String teamType) {
        String name = teamName == null ? "" : StringUtil.escapeJson(teamName);
        String type = teamType == null || teamType.isEmpty() ? "family" : teamType;
        String args = "[{\"teamName\":\"" + name + "\",\"teamType\":\"" + type + "\"" + G_FALLBACK + "," + F_FIELDS + "}]";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardCreateTeam", args);
    }

    /**
     * 组队-邀请（XR hb [54]）：{@code com.alipay.antfarm.orchardStartInvite}，
     * 体只有 F() + G()，无好友参数。取返回 {@code taobaoData.inviteCode}。
     * 每次 StartInvite 产生一个新码。
     */
    public static String orchardStartInvite() {
        String args = "[{" + F_FIELDS + G_FALLBACK + "}]";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardStartInvite", args);
    }

    /**
     * 组队-加入（XR ta [57]）：{@code com.alipay.antfarm.orchardJoinTeam}，
     * 体 {"inviteCode": JSON.stringify(String(inviteCode))} + G() + F()。
     */
    public static String orchardJoinTeam(String inviteCode) {
        String code = inviteCode == null ? "" : inviteCode;
        String args = "[{\"inviteCode\":\"" + StringUtil.escapeJson(code) + "\"" + G_FALLBACK + "," + F_FIELDS + "}]";
        return ApplicationHook.requestString("com.alipay.antfarm.orchardJoinTeam", args);
    }

}
