package io.github.aw1y2z.sesame.model.task.magicbox;

import java.util.UUID;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

/** 小镇 RPC：参数照 Lovesky OmegakoiTownRpcCall 原样，只搬实际调用的。 */
public class OmegakoiTownRpcCall {
    public static String houseProduct() {
        return ApplicationHook.requestString("com.alipay.omegakoi.town.v2.house.product",
                "[{\"outBizNo\":\"" + UUID.randomUUID().toString() + "\",\"shouldScoreReward\":true}]");
    }

    public static String getUserTasks() {
        return ApplicationHook.requestString("com.alipay.omegakoi.town.v2.task.getUserTasks",
                "[{\"outBizNo\":\"" + UUID.randomUUID().toString() + "\"}]");
    }

    public static String triggerTaskReward(String taskId) {
        return ApplicationHook.requestString("com.alipay.omegakoi.town.v2.task.triggerTaskReward",
                "[{\"outBizNo\":\"" + UUID.randomUUID().toString() + "\",\"taskId\":\"" + taskId + "\"}]");
    }

    public static String getSignInStatus() {
        return ApplicationHook.requestString("com.alipay.omegakoi.town.v2.signIn.getSignInStatus",
                "[{\"outBizNo\":\"" + UUID.randomUUID().toString() + "\"}]");
    }

    public static String signIn() {
        return ApplicationHook.requestString("com.alipay.omegakoi.town.v2.signIn.signIn",
                "[{\"outBizNo\":\"" + UUID.randomUUID().toString() + "\"}]");
    }

    public static String collect(String houseId, long id) {
        return ApplicationHook.requestString("com.alipay.omegakoi.town.v2.house.collect",
                "[{\"houseId\":\"" + houseId + "\",\"id\":" + id
                        + ",\"outBizNo\":\"" + UUID.randomUUID().toString() + "\"}]");
    }
}
