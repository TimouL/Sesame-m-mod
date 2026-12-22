package io.github.aw1y2z.sesame.model.task.ancientTree;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.entity.AreaCode;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.task.protectEcology.ProtectEcology;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

import java.util.Calendar;
import java.util.Collection;
import java.util.LinkedHashSet;

public class AncientTree extends ModelTask {
    private static final String TAG = AncientTree.class.getSimpleName();

    // 日志合规聚合计数（2026-12-22）：逐城市/逐区县/逐棵明细只进运行，收尾合并一次定论，
    // 不按城市/区县/单棵三层拆计数键；首页/区县/详情查询等中间步失败并进主任务的失败明细。
    private static final class Tally {
        int ok;
        int failed;
        String firstFail;
        String energyDetail;

        void fail(String message) {
            failed++;
            if (firstFail == null) {
                firstFail = message;
            }
        }

        void report() {
            if (ok == 0 && failed == 0) {
                AncientTreeLog.task("保护古树", Log.Bucket.SKIPPED,
                        energyDetail != null ? energyDetail : "今日没有可保护的古树");
            } else if (failed == 0) {
                AncientTreeLog.task("保护古树", Log.Bucket.SUCCESS,
                        "成功保护 " + ok + " 棵"
                                + (energyDetail == null ? "" : "；" + energyDetail));
            } else {
                AncientTreeLog.task("保护古树", Log.Bucket.FAILED,
                        (ok > 0 ? "部分完成：成功保护 " + ok + " 棵，" : "")
                                + "失败 " + failed + " 处"
                                + (firstFail == null ? "" : "（" + firstFail + "）"));
            }
        }
    }

    /**
     * 中间步失败：最终行由聚合定论出，这里只交诊断材料——
     * 预期业务失败只记运行过程行，非预期原始返回经长诊断进异常。
     */
    private static String diagnoseIntermediate(String stage, String api, JSONObject jo,
                                               String decision, String params) {
        String message = AncientTreeLog.messageOf(jo);
        if (AncientTreeLog.expectedBusiness(jo)) {
            AncientTreeLog.runtime(stage + "失败：" + message + "；" + decision);
        } else {
            AncientTreeLog.diagnose(stage, api, jo, decision, false, params);
        }
        return message;
    }

    /** 中间步结构异常（响应成功但缺关键字段）：原始返回只经长诊断进异常，最终行聚合出。 */
    private static void diagnoseIntermediateRaw(String stage, String api, String errorCode,
                                                String message, String rawText,
                                                String decision, String params) {
        AncientTreeLog.diagnose(stage, api, errorCode, message, rawText, decision, false,
                params, "", "");
    }

    @Override
    public String getName() {
        return "古树";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.PROTECT;
    }

    // 与保护共用一个分组总开关：关着则古树也不跑，开着则按自己的 enable 跑。
    @Override
    protected boolean isGroupEnabled() {
        return ProtectEcology.isProtectGroupEnabled();
    }

    private BooleanModelField ancientTreeOnlyWeek;
    private SelectModelField ancientTreeCityCodeList;

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(ancientTreeOnlyWeek = new BooleanModelField("ancientTreeOnlyWeek", "仅星期一、三、五运行保护古树",
                false));
        modelFields.addField(ancientTreeCityCodeList = new SelectModelField("ancientTreeCityCodeList", "古树区划代码列表",
                new LinkedHashSet<>(), AreaCode::getList));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (!TaskCommon.IS_ENERGY_TIME && TaskCommon.IS_AFTER_8AM) {
            if (!ancientTreeOnlyWeek.getValue()) {
                return true;
            }
            // 星期用系统常量判定：原先按 "星期一" 这类本地化文本比较，非中文系统下永远匹配不上，
            // 勾选后功能等于永久关闭
            int dayOfWeek = Calendar.getInstance().get(Calendar.DAY_OF_WEEK);
            return dayOfWeek == Calendar.MONDAY
                    || dayOfWeek == Calendar.WEDNESDAY
                    || dayOfWeek == Calendar.FRIDAY;
        } return false;
    }

    @Override
    public void run() {
        try {
            Collection<String> cityCodeList = ancientTreeCityCodeList.getValue();
            if (cityCodeList == null || cityCodeList.isEmpty()) {
                // 没选城市是没活：古树无开关，只记运行过程，不每轮刷专项跳过
                AncientTreeLog.runtime("保护古树跳过：古树区划代码列表是空的");
                return;
            }
            boolean anyPending = false;
            for (String cityCode : cityCodeList) {
                if (Status.canAncientTreeToday(cityCode)) {
                    anyPending = true;
                    break;
                }
            }
            if (!anyPending) {
                // 所选城市今日都已跑过：没活只记运行过程，不进配置项刷开始/完成
                AncientTreeLog.runtime("保护古树：所选城市今日都已跑过，本轮不再查");
                return;
            }
            Log.configItem("古树保护", "ancientTree", () -> ancientTree(cityCodeList));
        } catch (Throwable t) {
            Log.err(TAG, "start.run err:", t);
        }
    }

    private static void ancientTree(Collection<String> ancientTreeCityCodeList) {
        Tally tally = new Tally();
        try {
            for (String cityCode : ancientTreeCityCodeList) {
                if (!Status.canAncientTreeToday(cityCode)) {
                    AncientTreeLog.runtime("城市[" + cityCode + "]今日已跑过");
                    continue;
                } ancientTreeProtect(cityCode, tally); Thread.sleep(1000L);
            }
        } catch (Throwable th) {
            Log.err(TAG, "ancientTree err:", th);
            tally.fail("异常（" + th.getClass().getSimpleName() + "），本轮结果未确认");
        }
        tally.report();
    }

    private static void ancientTreeProtect(String cityCode, Tally tally) {
        try {
            JSONObject jo = new JSONObject(AncientTreeRpcCall.homePage(cityCode));
            if (!AncientTreeLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("城市[" + cityCode + "]古树首页查询",
                        "alipay.greenmatrix.rpc.h5.ancienttree.homePage", jo,
                        "该城市本轮不保护，下轮再试", "cityCode=" + cityCode);
                tally.fail("城市[" + cityCode + "]首页查询失败：" + message);
                return;
            } JSONObject data = jo.optJSONObject("data"); JSONArray districtBriefInfoList = data == null ? null : data.optJSONArray("districtBriefInfoList"); if (districtBriefInfoList == null) {
                // 回包成功却没有区县数据：结构对不上，不当成「这座城市没古树」
                diagnoseIntermediateRaw("城市[" + cityCode + "]古树首页查询",
                        "alipay.greenmatrix.rpc.h5.ancienttree.homePage",
                        "MISSING_DISTRICT_LIST", "首页回包成功但缺区县列表",
                        jo.toString(), "该城市本轮不保护，下轮再试", "cityCode=" + cityCode);
                tally.fail("城市[" + cityCode + "]首页回包缺区县列表");
                return;
            }
            int districts = 0;
            for (int i = 0; i < districtBriefInfoList.length(); i++) {
                JSONObject districtBriefInfo = districtBriefInfoList.optJSONObject(i);
                if (districtBriefInfo == null)
                    continue;
                int userCanProtectTreeNum = districtBriefInfo.optInt("userCanProtectTreeNum", 0);
                if (userCanProtectTreeNum < 1)
                    continue; JSONObject districtInfo = districtBriefInfo.optJSONObject("districtInfo");
                if (districtInfo == null)
                    continue;
                String districtCode = districtInfo.optString("districtCode", ""); if (districtCode.isEmpty())
                    continue;
                districts++;
                districtDetail(districtCode, tally);
                TimeUtil.sleep(1000L);
            } Status.ancientTreeToday(cityCode);
            if (districts == 0) {
                AncientTreeLog.runtime("城市[" + cityCode + "]今日没有可保护的区县");
            }
        } catch (Throwable th) {
            Log.err(TAG, "ancientTreeProtect err:", th);
            tally.fail("城市[" + cityCode + "]异常（" + th.getClass().getSimpleName() + "）");
        }
    }

    private static void districtDetail(String districtCode, Tally tally) {
        boolean attempted = false;
        try {
            JSONObject jo = new JSONObject(AncientTreeRpcCall.districtDetail(districtCode));
            if (!AncientTreeLog.resultCodeOk(jo)) {
                String message = diagnoseIntermediate("区县[" + districtCode + "]古树列表查询",
                        "alipay.greenmatrix.rpc.h5.ancienttree.districtDetail", jo,
                        "该区县本轮不保护，下轮再试", "districtCode=" + districtCode);
                tally.fail("区县[" + districtCode + "]列表查询失败：" + message);
                return;
            } JSONObject data = jo.optJSONObject("data"); JSONArray ancientTreeList = data == null ? null : data.optJSONArray("ancientTreeList"); if (ancientTreeList == null) {
                diagnoseIntermediateRaw("区县[" + districtCode + "]古树列表查询",
                        "alipay.greenmatrix.rpc.h5.ancienttree.districtDetail",
                        "MISSING_TREE_LIST", "区县回包成功但缺古树列表",
                        jo.toString(), "该区县本轮不保护，下轮再试",
                        "districtCode=" + districtCode);
                tally.fail("区县[" + districtCode + "]回包缺古树列表");
                return;
            } JSONObject districtInfo = data.optJSONObject("districtInfo");
            if (districtInfo == null) {
                diagnoseIntermediateRaw("区县[" + districtCode + "]古树列表查询",
                        "alipay.greenmatrix.rpc.h5.ancienttree.districtDetail",
                        "MISSING_DISTRICT_INFO", "区县回包成功但缺区县信息",
                        jo.toString(), "该区县本轮不保护，下轮再试",
                        "districtCode=" + districtCode);
                tally.fail("区县[" + districtCode + "]回包缺区县信息");
                return;
            }
            String cityCode = districtInfo.optString("cityCode", ""); String cityName = districtInfo.optString("cityName", "");
            String districtName = districtInfo.optString("districtName", "");
            for (int i = 0; i < ancientTreeList.length(); i++) {
                JSONObject ancientTreeItem = ancientTreeList.optJSONObject(i);
                if (ancientTreeItem == null)
                    continue;
                if (ancientTreeItem.optBoolean("hasProtected", false))
                    continue;
                JSONObject ancientTreeControlInfo = ancientTreeItem.optJSONObject("ancientTreeControlInfo");
                if (ancientTreeControlInfo == null)
                    continue;
                int quota = ancientTreeControlInfo.optInt("quota", 0);
                int useQuota = ancientTreeControlInfo.optInt("useQuota", 0); if (quota <= useQuota)
                    continue; String itemId = ancientTreeItem.optString("projectId", ""); if (itemId.isEmpty())
                    continue;
                JSONObject ancientTreeDetail = new JSONObject(AncientTreeRpcCall.projectDetail(itemId, cityCode));
                if (!AncientTreeLog.resultCodeOk(ancientTreeDetail)) {
                    attempted = true;
                    String message = diagnoseIntermediate("古树详情查询",
                            "alipay.greenmatrix.rpc.h5.ancienttree.projectDetail",
                            ancientTreeDetail, "该棵本轮不保护，继续下一棵",
                            "projectId=" + itemId + "；cityCode=" + cityCode);
                    tally.fail("古树详情查询失败：" + message);
                    continue;
                } data = ancientTreeDetail.optJSONObject("data"); if (data != null && data.optBoolean("canProtect", false)) {
                    int currentEnergy = data.optInt("currentEnergy", 0);
                    JSONObject ancientTree = data.optJSONObject("ancientTree");
                    if (ancientTree == null)
                        continue;
                    String activityId = ancientTree.optString("activityId", "");
                    String projectId = ancientTree.optString("projectId", "");
                    JSONObject ancientTreeInfo = ancientTree.optJSONObject("ancientTreeInfo");
                    if (ancientTreeInfo == null)
                        continue;
                    String name = ancientTreeInfo.optString("name", ""); int age = ancientTreeInfo.optInt("age", 0);
                    int protectExpense = ancientTreeInfo.optInt("protectExpense", 0);
                    cityCode = ancientTreeInfo.optString("cityCode", cityCode); if (currentEnergy < protectExpense) {
                        attempted = true;
                        AncientTreeLog.runtime("[" + districtName + "]能量不足，需" + protectExpense + "g，当前" + currentEnergy + "g");
                        if (tally.energyDetail == null) {
                            tally.energyDetail = "[" + districtName + "]能量不足，需"
                                    + protectExpense + "g，当前" + currentEnergy + "g";
                        }
                        break;
                    } TimeUtil.sleep(200);
                    jo = new JSONObject(AncientTreeRpcCall.protect(activityId, projectId, cityCode));
                    attempted = true;
                    if (AncientTreeLog.resultCodeOk(jo)) {
                        AncientTreeLog.runtime("[" + cityName + "-" + districtName + "]#" + age + "年" + name + "保护完成，消耗能量" + protectExpense + "g");
                        tally.ok++;
                        Log.addSpending("能量g", protectExpense);
                    } else {
                        String message = diagnoseIntermediate(
                                "保护古树[" + cityName + "-" + districtName + "#" + age + "年" + name + "]",
                                "alipay.greenmatrix.rpc.h5.ancienttree.protect", jo,
                                "该棵本轮未保护，继续下一棵",
                                "projectId=" + projectId + "；cityCode=" + cityCode);
                        tally.fail("保护[" + name + "]失败：" + message);
                    }
                } TimeUtil.sleep(500L);
            }
            if (!attempted) {
                // 区县说有可保护数，进来却一棵都轮不上：都保护过了、名额满了，或者详情说不能保护
                AncientTreeLog.runtime("[" + districtName + "]本轮没有可保护的古树");
            }
        } catch (Throwable th) {
            Log.err(TAG, "districtDetail err:", th);
            tally.fail("区县[" + districtCode + "]异常（" + th.getClass().getSimpleName() + "）");
        }
    }
}
