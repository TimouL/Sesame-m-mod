package io.github.aw1y2z.sesame.model.task.magicbox;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.util.RandomUtil;

/** 读书听书 RPC：参数照 Lovesky AntBookReadRpcCall 原样，只搬实际调用的。 */
public class AntBookReadRpcCall {
    private static final String VERSION = "1.0.1397";

    /* 读书 */
    public static String queryTaskCenterPage() {
        return ApplicationHook.requestString("com.alipay.antbookpromo.taskcenter.queryTaskCenterPage",
                "[{\"bannerId\":\"\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"hasAddHome\":false,\"miniClientVersion\":\"1.0.0\",\"supportFeatures\":[\"prize_task_20230831\"],\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String syncUserReadInfo(String bookId, String chapterId) {
        int readCount = RandomUtil.nextInt(40, 200);
        int readTime = RandomUtil.nextInt(160, 170) * 10000;
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.syncUserReadInfo",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"chapterId\":\""
                        + chapterId
                        + "\",\"miniClientVersion\":\"1.0.0\",\"readCount\":" + readCount
                        + ",\"readTime\":" + readTime
                        + ",\"timeStamp\":" + System.currentTimeMillis()
                        + ",\"volumeId\":\"\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryReaderForestEnergyInfo(String bookId) {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryReaderForestEnergyInfo",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryHomePage() {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryHomePage",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryReaderContent(String bookId) {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryReaderContent",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"isInit\":true,\"miniClientVersion\":\"1.0.0\",\"queryRecommend\":false,\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    /* 读书 */
    public static String queryTaskCenterPage() {
        return ApplicationHook.requestString("com.alipay.antbookpromo.taskcenter.queryTaskCenterPage",
                "[{\"bannerId\":\"\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"hasAddHome\":false,\"miniClientVersion\":\"1.0.0\",\"supportFeatures\":[\"prize_task_20230831\"],\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryMiniTaskCenterInfo() {
        return ApplicationHook.requestString("com.alipay.antbookpromo.minitaskcenter.queryMiniTaskCenterInfo",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"hasAddHome\":false,\"isFromSync\":false,\"miniClientVersion\":\"1.0.0\",\"needInfos\":\"\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String syncUserReadInfo(String bookId, String chapterId) {
        int readCount = RandomUtil.nextInt(40, 200);
        int readTime = RandomUtil.nextInt(160, 170) * 10000;
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.syncUserReadInfo",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"chapterId\":\""
                        + chapterId
                        + "\",\"miniClientVersion\":\"1.0.0\",\"readCount\":" + readCount
                        + ",\"readTime\":" + readTime
                        + ",\"timeStamp\":" + System.currentTimeMillis()
                        + ",\"volumeId\":\"\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryReaderForestEnergyInfo(String bookId) {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryReaderForestEnergyInfo",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryHomePage() {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryHomePage",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryBookCatalogueInfo(String bookId) {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryBookCatalogueInfo",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"isInit\":true,\"miniClientVersion\":\"1.0.0\",\"order\":1,\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    public static String queryReaderContent(String bookId) {
        return ApplicationHook.requestString("com.alipay.antbookread.biz.mgw.queryReaderContent",
                "[{\"bookId\":\"" + bookId
                        + "\",\"chInfo\":\"ch_appcenter__chsub_9patch\",\"isInit\":true,\"miniClientVersion\":\"1.0.0\",\"queryRecommend\":false,\"yuyanVersion\":\""
                        + VERSION + "\"}]");
    }

    /* 任务 */
    public static String queryTreasureBox() {
        return ApplicationHook.requestString("com.alipay.antbookpromo.taskcenter.queryTreasureBox",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"yuyanVersion\":\"1.0.1397\"}]");
    }

    public static String taskFinish(String taskId, String taskType) {
        return ApplicationHook.requestString("com.alipay.antbookpromo.taskcenter.taskFinish",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"taskId\":\""
                        + taskId
                        + "\",\"taskType\":\"" + taskType
                        + "\",\"yuyanVersion\":\"1.0.1397\"}]");
    }

    public static String collectTaskPrize(String taskId, String taskType) {
        return ApplicationHook.requestString("com.alipay.antbookpromo.taskcenter.collectTaskPrize",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"taskId\":\""
                        + taskId
                        + "\",\"taskType\":\"" + taskType
                        + "\",\"yuyanVersion\":\"1.0.1397\"}]");
    }

    public static String openTreasureBox() {
        return ApplicationHook.requestString("com.alipay.antbookpromo.taskcenter.openTreasureBox",
                "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"miniClientVersion\":\"1.0.0\",\"yuyanVersion\":\"1.0.1397\"}]");
    }
}
