package io.github.aw1y2z.sesame.model.normal.base;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.UnsupportedTasksModelField;
import io.github.aw1y2z.sesame.entity.AlipayAntMemberAdTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntMemberTaskList;
import io.github.aw1y2z.sesame.entity.AlipayrpcRequest;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.CaptchaHook;
import lombok.Getter;

import io.github.aw1y2z.sesame.data.AccountSwitchConfig;
import io.github.aw1y2z.sesame.data.Model;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchBooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchDailyRoundLimitModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchDryRunModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchFinalAccountModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchIntervalModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchListModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.AccountSwitchTimesModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.FeatureFlagBooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ListModelField;
import io.github.aw1y2z.sesame.model.task.protectEcology.ProtectEcology;
import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.*;

import java.util.ArrayList;

/**
 * 基础配置模块
 */
public class BaseModel extends Model {
     @Getter
    private static final BooleanModelField stayAwake = new BooleanModelField("stayAwake", "保持唤醒", true);
    @Getter
    private static final IntegerModelField.MultiplyIntegerModelField checkInterval = new IntegerModelField.MultiplyIntegerModelField("checkInterval", "执行间隔(分钟)", 50, 1, 12 * 60, 60_000);
    @Getter
    private static final ListModelField.ListJoinCommaToStringModelField execAtTimeList = new ListModelField.ListJoinCommaToStringModelField("execAtTimeList", "定时执行(关闭:-1)", ListUtil.newArrayList("065530", "2359", "24"));
    @Getter
    private static final ListModelField.ListJoinCommaToStringModelField wakenAtTimeList = new ListModelField.ListJoinCommaToStringModelField("wakenAtTimeList", "定时唤醒(关闭:-1)", ListUtil.newArrayList("0650", "2350"));
    @Getter
    private static final ListModelField.ListJoinCommaToStringModelField energyTime = new ListModelField.ListJoinCommaToStringModelField("energyTime", "只收能量时间(范围)", ListUtil.newArrayList("0700-0731"));
    @Getter
    private static final ChoiceModelField timedTaskModel = new ChoiceModelField("timedTaskModel", "定时任务模式", TimedTaskModel.SYSTEM, TimedTaskModel.nickNames);
    @Getter
    private static final BooleanModelField timeoutRestart = new BooleanModelField("timeoutRestart", "超时重启", true);
    @Getter
    private static final IntegerModelField.MultiplyIntegerModelField waitWhenException = new IntegerModelField.MultiplyIntegerModelField("waitWhenException", "异常等待时间(分钟)", 60, 0, 24 * 60, 60_000);
    @Getter
    public static final IntegerModelField backupConfigDays = new IntegerModelField("backupConfigDays", "按天和修改备份配置保存数(滚动覆盖)", 5);
    @Getter
    private static final IntegerModelField maxGameTaskSubmitPerDay = new IntegerModelField("maxGameTaskSubmitPerDay", "游戏/跳转任务每日执行次数", 1).setDescription("每个游戏/跳转任务每天最多执行次数");
    @Getter
    private static final SelectModelField miniGameTaskBlackList = new SelectModelField("miniGameTaskBlackList", "游戏/跳转任务不执行黑名单", new LinkedHashSet<>(), MiniGameTaskListMap::getOptions, "选择不执行的游戏/跳转任务").setDescription("勾选的游戏/跳转任务不执行");
    /**
     * 0.1938：不支持的任务清单入口（只读页，不存值）。总数由分组字段页实时读文件算，
     * 渲染见 MiuixGroupFieldsActivity.GroupFieldRow 的 UNSUPPORTED_TASKS 分支。
     */
    @Getter
    private static final UnsupportedTasksModelField unsupportedTasks =
            new UnsupportedTasksModelField("unsupportedTasks", "不支持的任务");
    @Getter
    private static final SelectAndCountModelField rpcRequestList = new SelectAndCountModelField("rpcRequestList", "RPC请求列表及每日执行数(慎用)", new LinkedHashMap<>(), AlipayrpcRequest::getList, "请填写每日执行次数", 1, 100);
    @Getter
    private static final SelectModelField rpcRequestTaskList= new SelectModelField("rpcRequestTaskList", "RPC可选任务列表(长按列表中的项仅移除用，内容需打开rpcResquest.json文件配置)", new LinkedHashSet<>(), AlipayrpcRequest::getList,"长按删除RPC列表项用");
    // ===== 自动切换登录账号（全局配置，值存在 config/config_common.json，不随账号走）=====
    @Getter
    private static final AccountSwitchBooleanModelField accountSwitchEnabled =
            new AccountSwitchBooleanModelField("accountSwitchEnabled", "自动切换登录账号", false)
                    .setDescription("开启后按下面的顺序，在切号开关和总开关都开着的账号之间循环切换；当前账号不在轮换里时会挂一条通知等你点开始，不会自己切走。关掉就停在当前账号上");
    @Getter
    private static final AccountSwitchDryRunModelField accountSwitchDryRun =
            new AccountSwitchDryRunModelField("accountSwitchDryRun", "切号演练模式(只记计划不真切)", false)
                    .setDescription("开启后调度器照常规划，只在切号日志里记录计划切换的时间与目标，不真正切换账号、不停任务；用来核对轮换顺序与时间线，确认无误后关掉即真实执行");
    @Getter
    private static final AccountSwitchIntervalModelField accountSwitchIntervalMinutes =
            new AccountSwitchIntervalModelField("accountSwitchIntervalMinutes",
                    "切号等待间隔(分钟,0任务完成立即切)", 0, 0, 24 * 60,
                    AccountSwitchIntervalModelField.KIND_SWITCH)
                    .setDescription("上一个账号任务跑完后，等多久再切下一个账号，0 就是跑完马上切");
    @Getter
    private static final AccountSwitchIntervalModelField accountSwitchRoundIntervalMinutes =
            new AccountSwitchIntervalModelField("accountSwitchRoundIntervalMinutes",
                    "切号轮次间隔(分钟,最低60)", 120, 60, 24 * 60,
                    AccountSwitchIntervalModelField.KIND_ROUND)
                    .setDescription("一轮跑完后，等多久再开始下一轮，最低 60 分钟、默认 120 分钟；没选常态账号也照样等，等待期间停着的账号照常跑自己的任务");
    @Getter
    private static final AccountSwitchDailyRoundLimitModelField accountSwitchDailyRoundLimit =
            new AccountSwitchDailyRoundLimitModelField("accountSwitchDailyRoundLimit",
                    "全天切号轮次上限(轮/天,0不限)", 0, 0, AccountSwitchConfig.MAX_DAILY_ROUND_LIMIT)
                    .setDescription("一天最多切几轮，0 就是不限；到了上限就停在这一轮最后的账号上等到午夜恢复，定时切号照常执行、定时那一轮也算进上限");
    @Getter
    private static final AccountSwitchListModelField accountSwitchAccounts =
            new AccountSwitchListModelField("accountSwitchAccounts", "账号切换顺序列表", new ArrayList<>())
                    .setDescription("点进去排切号顺序，从上往下一个一个切、切完一圈再从头开始；行末的开关可以单独停掉某个账号");
    @Getter
    private static final AccountSwitchFinalAccountModelField accountSwitchFinalAccountUid =
            new AccountSwitchFinalAccountModelField("accountSwitchFinalAccountUid", "常态保持账号(轮完切入)")
                    .setDescription("一轮切完后回到这个账号，等「切号轮次间隔」再开始下一轮，不选就回到列表第一个能切的账号收尾、照样等间隔；这个账号总开关关着时轮换会跳过它，定时点也跳过、不挑别的账号顶上");
    @Getter
    private static final AccountSwitchTimesModelField accountSwitchScheduleTimes =
            new AccountSwitchTimesModelField("accountSwitchScheduleTimes", "切换账号定时执行(如0800,2000)", new ArrayList<>())
                    .setDescription("每天到固定时间就停掉当前账号的任务，20 秒后切回常态账号跑一轮，就算全天轮次上限到了也照常执行；常态账号总开关关着、或者当前账号不在轮换里正等你点开始时，这次定时跳过；时间写 0800、2000 这样，多个用逗号隔开");
    // Kotlin 看不到 Lombok 生成的静态 getter（Kotlin 编译器读的是未经 Lombok 处理的源码），
    // 专页（MiuixAccountSwitchActivity）要拿这 7 个字段对象，显式手写一遍；
    // Lombok 见到已存在同名方法会跳过生成，不会重复。
    public static AccountSwitchDryRunModelField getAccountSwitchDryRun() {
        return accountSwitchDryRun;
    }

    public static AccountSwitchIntervalModelField getAccountSwitchIntervalMinutes() {
        return accountSwitchIntervalMinutes;
    }

    public static AccountSwitchIntervalModelField getAccountSwitchRoundIntervalMinutes() {
        return accountSwitchRoundIntervalMinutes;
    }

    public static AccountSwitchDailyRoundLimitModelField getAccountSwitchDailyRoundLimit() {
        return accountSwitchDailyRoundLimit;
    }

    public static AccountSwitchListModelField getAccountSwitchAccounts() {
        return accountSwitchAccounts;
    }

    public static AccountSwitchFinalAccountModelField getAccountSwitchFinalAccountUid() {
        return accountSwitchFinalAccountUid;
    }

    public static AccountSwitchTimesModelField getAccountSwitchScheduleTimes() {
        return accountSwitchScheduleTimes;
    }
    // ===== 验证与账号限制（全局配置，值存在 config/config_common.json，不随账号走）=====
    @Getter
    private static final FeatureFlagBooleanModelField autoSlideCaptchaEnabled =
            new FeatureFlagBooleanModelField("autoSlideCaptchaEnabled", "自动处理滑动/拼图验证", true,
                    FeatureFlagBooleanModelField.Flag.AUTO_SLIDE_CAPTCHA)
                    .setDescription("开启后自动识别并完成滑动与拼图验证，低版本走滑动手势，新版本走拼图截图识别");
    @Getter
    private static final FeatureFlagBooleanModelField unlockAccountLimitEnabled =
            new FeatureFlagBooleanModelField("unlockAccountLimitEnabled", "解除登录账号数量限制", true,
                    FeatureFlagBooleanModelField.Flag.UNLOCK_ACCOUNT_LIMIT)
                    .setDescription("开启后保留本机全部登录账号记录，不再被账号管理页清理到 5 个；不解除服务端风控限制");
    
    @Override
    public String getName() {
        return "基础";
    }
    
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.BASE;
    }
    
    @Override
    public String getEnableFieldName() {
        return "启用模块";
    }
    
    public void boot(ClassLoader classLoader) {
        try {
            // 开关已迁到全局配置 AppConfig（模块级，不分账号）
            CaptchaHook.updateHooks(io.github.aw1y2z.sesame.data.AppConfig.INSTANCE.getCloseCaptchaDialog());
            Log.record("✅ 验证码Hook配置已同步");
        } catch (Throwable t) {
            Log.printStackTrace("⚠️ 验证码Hook配置同步失败", t);
        }
    }
    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(stayAwake);
        modelFields.addField(checkInterval);
        modelFields.addField(execAtTimeList);
        modelFields.addField(wakenAtTimeList);
        modelFields.addField(energyTime);
        modelFields.addField(timedTaskModel);
        modelFields.addField(timeoutRestart);
        // 字段早已声明并被 AntForestV2 / OldRpcBridge 读取，但漏了注册，导致界面无法修改、恒为默认 60 分钟
        modelFields.addField(waitWhenException);
        modelFields.addField(backupConfigDays);
        modelFields.addField(maxGameTaskSubmitPerDay);
        modelFields.addField(miniGameTaskBlackList);
        // 0.1938：不支持的任务清单入口（只读页；不存值，不参与配置回写）。
        modelFields.addField(unsupportedTasks);
        modelFields.addField(rpcRequestList);
        modelFields.addField(rpcRequestTaskList);
        // 自动切换登录账号：全部是全局配置，值存在公共配置文件里。
        // 2026-12-01（0.1841）：已搬到「自动切号」专页（MiuixAccountSwitchActivity），
        // 不再出现在基础设置页；字段声明保留，专页直接取这些静态字段渲染。
        // 自动滑块/拼图验证、解除账号数量限制：同样是全局配置，2026-12-01（0.1844）
        // 搬到配置页「模块功能」卡片（MiuixMainActivity），基础里去掉（移动不复制）；
        // 字段声明保留，运行时走 FeatureFlagStore → AccountSwitchConfig 读值，不依赖这里注册。
        return modelFields;
    }
    
    public static IntegerModelField getMaxGameTaskSubmitPerDay() { return maxGameTaskSubmitPerDay; }

    public static boolean isMiniGameTaskDisallowed(String taskTitle, String desc, String listTitle) {
        java.util.Set<String> value = miniGameTaskBlackList.getValue();
        if (value == null) return false;
        return value.contains(MiniGameTaskListMap.key(MiniGameTaskListMap.name(taskTitle, desc), listTitle))
                || value.contains(MiniGameTaskListMap.key(taskTitle, listTitle));
    }

    public static void initData() {
        String uidSnapshot = io.github.aw1y2z.sesame.util.idMap.UserIdMap.getCurrentUid();
        new Thread(() -> {
            try {
                TimeUtil.sleep(5000);
                if (uidSnapshot != null && !uidSnapshot.equals(
                        io.github.aw1y2z.sesame.util.idMap.UserIdMap.getCurrentUid())) {
                    return;
                }
                ProtectEcology.initForest();
                ProtectEcology.initOcean();
            }
            catch (Exception e) {
                Log.printStackTrace(e);
            }
        }).start();
    }
    
    public static void destroyData() {
        try {
            TreeIdMap.clear();
            ReserveIdMap.clear();
            AnimalIdMap.clear();
            MarathonIdMap.clear();
            NewAncientTreeIdMap.clear();
            BeachIdMap.clear();
            PlantSceneIdMap.clear();
            ForestHuntIdMap.clear();
            MemberCreditSesameTaskListMap.clear();
            AntForestVitalityTaskListMap.clear();
            AntForestHuntTaskListMap.clear();
            AntFarmDoFarmTaskListMap.clear();
            AntFarmDrawMachineTaskListMap.clear();
            AntKitchenTaskListMap.clear();
            AntDodoTaskListMap.clear();
            AntOceanAntiepTaskListMap.clear();
            AntOceanFishBlackListMap.clear();
            AntOrchardTaskListMap.clear();
            OrchardChouChouLeTaskListMap.clear();
            WelfareFundTaskListMap.clear();
            AntStallTaskListMap.clear();
            AntSportsTaskListMap.clear();
            AntMemberTaskListMap.clear();
            AlipayAntMemberTaskList.clear();
            AntMemberAdTaskListMap.clear();
            AlipayAntMemberAdTaskList.clear();
            // 这两个列表原先漏了 clear，切换账号后候选项会残留上一个账号的任务
            MonopolyTaskListMap.clear();
            GoldenBeansTaskListMap.clear();
            GoldenBeansMallItemMap.clear();
            PathThemeMapListMap.clear();
        }
        catch (Exception e) {
            Log.printStackTrace(e);
        }
    }
    
    public interface TimedTaskModel {
        
        int SYSTEM = 0;
        
        int PROGRAM = 1;
        
        String[] nickNames = {"系统计时", "程序计时"};
        
    }
    
    public static void initRpcRequest() {
        rpcRequestMap.load();
        rpcRequestMap.add("{\"methodName\":\"alipay.antforest.forest.h5.queryMiscInfo\",\"requestData\":[{\"queryBizType\":\"usingProp\",\"source\":\"SELF_HOME\",\"version\":\"20240201\"}]}", "查询森林使用道具(示例)");
        rpcRequestMap.add("{\"methodName\":\"alipay.antforest.forest.h5.updateUserConfig\",\"requestData\":[{\"configMap\":{\"inTeam\":\"Y\"},\"source\":\"chInfo_ch_appcenter__chsub_9patch\"}]}", "切换到组队浇水(示例)");
        rpcRequestMap.add("{\"methodName\":\"alipay.antforest.forest.h5.updateUserConfig\",\"requestData\":[{\"configMap\":{\"inTeam\":\"N\"},\"source\":\"chInfo_ch_appcenter__chsub_9patch\"}]}", "切换到个人主页(示例)");
        
        rpcRequestMap.save();
        
    }
    public static void taskRpcRequest() {
        
        // 1. 获取Map集合，增加空判断避免NPE
        Map<String, Integer> taskRpcList = rpcRequestList.getValue();
        if (taskRpcList == null || taskRpcList.isEmpty()) {
            // 集合为空时直接返回，避免无效遍历
            return;
        }
        // 2. 遍历Map的键值对
        rpcRequestMap.load();
        for (Map.Entry<String, Integer> taskRpc : taskRpcList.entrySet()) {
            // 获取键（待解析的JSON字符串）和值（计数）
            String taskRpcRequestMethodAndData = taskRpc.getKey();
            Integer taskRpcCount = taskRpc.getValue();
            String taskRpcName = rpcRequestMap.get(taskRpcRequestMethodAndData);
            int taskRpcNameTodayCount = Status.getrpcRequestListToday(taskRpcName);
            if (taskRpcNameTodayCount >= taskRpcCount) {
                continue;
            }
            // 3. 解析JSON字符串，处理异常避免崩溃
            JSONObject taskRpcJo = null;
            try {
                //保守执行，不管是否异常均认为执行
                Status.rpcRequestListToday(taskRpcName, taskRpcNameTodayCount+1);
                // 先判空，再解析JSON
                if (taskRpcRequestMethodAndData == null || taskRpcRequestMethodAndData.isEmpty()) {
                    continue; // 跳过空字符串，继续下一次遍历
                }
                taskRpcJo = new JSONObject(taskRpcRequestMethodAndData);
                // 【可选】这里添加解析后的业务逻辑，比如获取JSON中的字段
                String methodName = taskRpcJo.getString("methodName"); // 假设JSON中有method字段
                String requestData = taskRpcJo.getString("requestData");     // 假设JSON中有data字段
                Log.debug("自主调用🈸RPC["+taskRpcName+"]第" + (taskRpcNameTodayCount+1)+"["+taskRpcCount+"]次\n方法：" + methodName + "\n参数：" + StringUtil.truncate(requestData, 200));
                //调用接口执行请求
                String taskRpcResult = ApplicationHook.requestString(methodName, requestData);
                Log.debug("自主调用🈸RPC["+taskRpcName+"]返回\n数据：" + StringUtil.truncate(taskRpcResult, 200));
            }
            catch (JSONException e) {
                // 捕获JSON解析异常，打印日志而不是崩溃
                e.printStackTrace();
                // 可选：记录错误日志，或跳过当前无效的JSON字符串
                Log.debug("JSON解析失败，字符串内容：" + StringUtil.truncate(taskRpcRequestMethodAndData, 200));
            }
        }
    }
}