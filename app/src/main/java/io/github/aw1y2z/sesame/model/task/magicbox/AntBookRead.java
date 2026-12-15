package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.RuntimeInfo;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 读书听书：原样移植 Lovesky AntBookRead（2026-12-14）。
 * 魔盒入口总闸 antBookReadPlay 新增，Lovesky 原开关 readBook 原样保留，两开才跑；
 * 8 点后、6 小时间隔、动作顺序照原。
 */
public class AntBookRead {
    private static final String TAG = AntBookRead.class.getSimpleName();
    private final boolean readBook;

    public AntBookRead(boolean readBook) {
        this.readBook = readBook;
    }

    public void run() {
        if (!readBook || TaskCommon.IS_ENERGY_TIME || !TaskCommon.IS_AFTER_8AM) {
            return;
        }
        long executeTime = RuntimeInfo.getInstance().getLong("antBookRead", 0);
        if (System.currentTimeMillis() - executeTime < 21600000) {
            return;
        }
        long start = System.currentTimeMillis();
        Log.magicBox("【魔盒】读书听书 › readBook 开始");
        int[] before = Log.resultCounts();
        boolean failedBefore = Log.isTaskFailed();
        try {
            RuntimeInfo.getInstance().put("antBookRead", System.currentTimeMillis());
            queryTaskCenterPage();
            queryTask();
            queryTreasureBox();
        } catch (Throwable t) {
            Log.markTaskFailed();
            Log.i(TAG, "start.run err:");
            Log.printStackTrace(TAG, t);
        }
        int[] after = Log.resultCounts();
        boolean failed = Log.isTaskFailed() && !failedBefore || after[1] > before[1];
        boolean pending = after[3] > before[3];
        String result = failed && pending ? "部分完成（有失败，且仍有待处理）"
                : failed ? (after[0] > before[0] ? "部分完成" : "失败")
                : pending ? "待处理" : "完成";
        Log.magicBox("【魔盒】读书听书 › readBook 结束：" + result + "，耗时" + (System.currentTimeMillis() - start) / 1000 + "s");
    }

    private static void queryTaskCenterPage() {
        try {
            String s = AntBookReadRpcCall.queryTaskCenterPage();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject data = jo.optJSONObject("data");
                if (data == null) {
                    return;
                }
                String todayPlayDurationText = data.optJSONObject("benefitAggBlock") == null ? ""
                        : data.optJSONObject("benefitAggBlock").optString("todayPlayDurationText", "");
                if (todayPlayDurationText.isEmpty()) {
                    return;
                }
                int PlayDuration = Integer.parseInt(StringUtil.getSubString(todayPlayDurationText, "今日听读时长", "分钟"));
                if (PlayDuration < 450) {
                    jo = new JSONObject(AntBookReadRpcCall.queryHomePage());
                    if (jo.optBoolean("success")) {
                        JSONObject homeData = jo.optJSONObject("data");
                        JSONArray cards = homeData == null ? null : homeData.optJSONArray("dynamicCardList");
                        if (cards == null || cards.length() == 0) {
                            return;
                        }
                        JSONObject cardData = cards.optJSONObject(0) == null ? null
                                : cards.optJSONObject(0).optJSONObject("data");
                        JSONArray bookList = cardData == null ? null : cardData.optJSONArray("bookList");
                        if (bookList == null || bookList.length() == 0) {
                            return;
                        }
                        int bookListLength = bookList.length();
                        int postion = RandomUtil.nextInt(0, bookListLength - 1);
                        JSONObject book = bookList.getJSONObject(postion);
                        String bookId = book.getString("bookId");
                        jo = new JSONObject(AntBookReadRpcCall.queryReaderContent(bookId));
                        if (jo.optBoolean("success")) {
                            JSONObject readerData = jo.optJSONObject("data");
                            if (readerData == null) {
                                return;
                            }
                            String nextChapterId = readerData.optString("nextChapterId", "");
                            JSONObject readerHome = readerData.optJSONObject("readerHomePageVO");
                            String name = readerHome == null ? bookId : readerHome.optString("name", bookId);
                            if (nextChapterId.isEmpty()) {
                                return;
                            }
                            for (int i = 0; i < 17; i++) {
                                int energy = 0;
                                jo = new JSONObject(AntBookReadRpcCall.syncUserReadInfo(bookId, nextChapterId));
                                if (jo.optBoolean("success")) {
                                    jo = new JSONObject(AntBookReadRpcCall.queryReaderForestEnergyInfo(bookId));
                                    if (jo.optBoolean("success")) {
                                        JSONObject energyData = jo.optJSONObject("data");
                                        String tips = energyData == null ? "" : energyData.optString("tips", "");
                                        if (tips.contains("已得")) {
                                            energy = Integer.parseInt(StringUtil.getSubString(tips, "已得", "g"));
                                        }
                                        Log.magicBox("阅读书籍📚[" + name + "]#累计能量" + energy + "g");
                                    }
                                }
                                if (energy >= 150) {
                                    break;
                                }
                                Thread.sleep(1500L);
                            }
                        }
                    }
                }
            } else {
                Log.taskResult("读书任务中心", false, jo.optString("resultDesc", "任务中心返回失败"));
            }
        } catch (Throwable t) {
            Log.i(TAG, "queryTaskCenterPage err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static void queryTask() {
        boolean doubleCheck = false;
        try {
            String s = AntBookReadRpcCall.queryTaskCenterPage();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject data = jo.optJSONObject("data");
                JSONObject module = data == null ? null : data.optJSONObject("userTaskListModuleVO");
                JSONArray userTaskGroupList = module == null ? null : module.optJSONArray("userTaskGroupList");
                if (userTaskGroupList == null) {
                    return;
                }
                for (int i = 0; i < userTaskGroupList.length(); i++) {
                    jo = userTaskGroupList.optJSONObject(i);
                    if (jo == null) {
                        continue;
                    }
                    JSONArray userTaskList = jo.optJSONArray("userTaskList");
                    if (userTaskList == null) {
                        continue;
                    }
                    for (int j = 0; j < userTaskList.length(); j++) {
                        JSONObject taskInfo = userTaskList.optJSONObject(j);
                        if (taskInfo == null) {
                            continue;
                        }
                        String taskStatus = taskInfo.optString("taskStatus", "");
                        String taskType = taskInfo.optString("taskType", "");
                        String title = taskInfo.optString("title", "");
                        if ("TO_RECEIVE".equals(taskStatus)) {
                            if ("READ_MULTISTAGE".equals(taskType)) {
                                JSONArray multiSubTaskList = taskInfo.optJSONArray("multiSubTaskList");
                                for (int k = 0; multiSubTaskList != null && k < multiSubTaskList.length(); k++) {
                                    JSONObject subTask = multiSubTaskList.optJSONObject(k);
                                    if (subTask != null && "TO_RECEIVE".equals(subTask.optString("taskStatus", ""))) {
                                        collectTaskPrize(subTask.optString("taskId", ""), taskType, title);
                                    }
                                }
                            } else {
                                collectTaskPrize(taskInfo.optString("taskId", ""), taskType, title);
                            }
                        } else if ("NOT_DONE".equals(taskStatus)) {
                            if ("AD_VIDEO_TASK".equals(taskType)) {
                                String taskId = taskInfo.optString("taskId", "");
                                for (int m = 0; m < 5; m++) {
                                    taskFinish(taskId, taskType);
                                    Thread.sleep(1500L);
                                    collectTaskPrize(taskId, taskType, title);
                                    Thread.sleep(1500L);
                                }
                            } else if ("FOLLOW_UP".equals(taskType) || "JUMP".equals(taskType)) {
                                String taskId = taskInfo.optString("taskId", "");
                                taskFinish(taskId, taskType);
                                doubleCheck = true;
                            }
                        }
                    }
                }
                if (doubleCheck)
                    queryTask();
            } else {
                Log.taskResult("读书任务列表", false, jo.optString("resultDesc", "返回失败"));
                Log.i(s);
            }
        } catch (Throwable t) {
            Log.i(TAG, "queryTask err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static void collectTaskPrize(String taskId, String taskType, String name) {
        try {
            String s = AntBookReadRpcCall.collectTaskPrize(taskId, taskType);
            JSONObject jo = new JSONObject(s);
            if (!jo.optBoolean("success")) {
                Log.taskResult("阅读任务[" + name + "]领奖", false, jo.optString("resultDesc", "服务端未确认"));
            } else {
                JSONObject data = jo.optJSONObject("data");
                if (data != null) {
                    int coinNum = data.optInt("coinNum", 0);
                    Log.taskResult("阅读任务[" + name + "]", true, "+" + coinNum);
                    if (coinNum != 0) Log.addReward("阅读币", coinNum);
                }
            }
        } catch (Throwable t) {
            Log.i(TAG, "collectTaskPrize err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static void taskFinish(String taskId, String taskType) {
        try {
            String s = AntBookReadRpcCall.taskFinish(taskId, taskType);
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {

            }
        } catch (Throwable t) {
            Log.i(TAG, "taskFinish err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static void queryTreasureBox() {
        try {
            String s = AntBookReadRpcCall.queryTreasureBox();
            JSONObject jo = new JSONObject(s);
            if (jo.optBoolean("success")) {
                JSONObject data = jo.optJSONObject("data");
                JSONObject treasureBoxVo = data == null ? null : data.optJSONObject("treasureBoxVo");
                if (treasureBoxVo == null) {
                    return;
                }
                if (treasureBoxVo.has("countdown"))
                    return;
                String status = treasureBoxVo.optString("status", "");
                if ("CAN_OPEN".equals(status)) {
                    jo = new JSONObject(AntBookReadRpcCall.openTreasureBox());
                    if (jo.optBoolean("success")) {
                        JSONObject openData = jo.optJSONObject("data");
                        if (openData != null) {
                            int coinNum = openData.optInt("coinNum", 0);
                            Log.taskResult("阅读任务[打开宝箱]", true, "+" + coinNum);
                            if (coinNum != 0) Log.addReward("阅读币", coinNum);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.i(TAG, "queryTreasureBox err:");
            Log.printStackTrace(TAG, t);
        }
    }
}
