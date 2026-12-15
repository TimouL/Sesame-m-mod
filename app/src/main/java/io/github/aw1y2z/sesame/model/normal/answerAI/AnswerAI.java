package io.github.aw1y2z.sesame.model.normal.answerAI;

import io.github.aw1y2z.sesame.data.Model;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.TokenConfig;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.StringModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.TextModelField.ReadOnlyTextModelField;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;

import java.util.List;
import java.util.Objects;

public class AnswerAI extends Model {

    private static final String TAG = AnswerAI.class.getSimpleName();

    /** 任务线程读取、boot 线程写入，用 volatile 保证可见性 */
    private static volatile Boolean enable = false;
    private static volatile boolean bankEnabled = true;

    /** 日志里题目与选项列表的最大字数：整题与全部选项都写进日志会显著撑大日志 */
    private static final int LOG_TITLE_MAX_LENGTH = 60;
    private static final int LOG_OPTIONS_MAX_LENGTH = 80;

    @Override
    public String getName() {
        return "AI答";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.ANSWER_AI;
    }

    /** 当前生效的自定义AI实现；未配置时为 null，表示不调用AI */
    private static volatile CustomAI customAI;

    private final StringModelField customAIUrl = new StringModelField("customAIUrl", "自定义AI | 接口地址（仅支持 OpenAI 兼容模式）", "");
    private final StringModelField customAIModel = new StringModelField("customAIModel", "自定义AI | 模型名", "");
    private final StringModelField customAIKey = new StringModelField("customAIKey", "自定义AI | 令牌", "");
    private final IntegerModelField customAIMaxTokens = new IntegerModelField("customAIMaxTokens", "自定义AI | 输出Token上限(0=不发)", 1024, 0, 8192);
    private final BooleanModelField enableAnswerBank = new BooleanModelField("enableAnswerBank", "启用本地题库", true)
            .setDescription("本地题库→种子题库→AI答→选择性随机；答对登记正确、答错登记排除");

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(customAIUrl);
        modelFields.addField(customAIModel);
        modelFields.addField(customAIKey);
        modelFields.addField(customAIMaxTokens);
        modelFields.addField(enableAnswerBank);
        return modelFields;
    }

    /** 无条件初始化：三小时公益文本生成统一走这里，不能因 AI答分组未启用而静默失效。 */
    @Override
    public void prepare() {
        bankEnabled = Boolean.TRUE.equals(enableAnswerBank.getValue());
        customAI = new CustomAI(customAIUrl.getValue(), customAIModel.getValue(), customAIKey.getValue(), customAIMaxTokens.getValue());
        if (!customAI.isConfigured()) customAI = null;
    }

    @Override
    public void boot(ClassLoader classLoader) {
        enable = getEnableField().getValue();
        prepare();
        if (customAI == null) {
            Log.record("AI🧠接口地址/模型名/令牌未填齐，答题不会调用AI，将使用题库或选择性随机");
        }
    }

    /** 日志用：压缩空白并超长截断，避免整题与全部选项把日志撑大 */
    private static String trimForLog(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return StringUtil.truncate(text.replaceAll("\\s+", " ").trim(), maxLength);
    }

    /**
     * 获取答案
     *
     * @param text       问题
     * @param answerList 答案集合
     * @return 选中的选项文本；AI 不可用或未返回有效答案时取第一个选项，选项集合为空时返回空串
     */
    public static String getAnswer(String text, List<String> answerList) {
        return getAnswer(text, answerList, null);
    }

    /**
     * 四级保障（2026-12-15 定稿）：本地题库 → 种子/预览题库 → AI答 → 选择性随机。
     * 调用方提交后须 reportResult 回传对错（未知传 null 不学习）。
     */
    public static String getAnswer(String text, List<String> answerList, String source) {
        try {
            Log.record("知识问答🧠题目[" + trimForLog(text, LOG_TITLE_MAX_LENGTH)
                    + "]#共" + answerList.size() + "项" + trimForLog(answerList.toString(), LOG_OPTIONS_MAX_LENGTH));
            if (answerList.isEmpty()) return "";
            java.util.Set<String> excluded = bankEnabled ? AnswerBank.excluded(text, answerList) : java.util.Collections.emptySet();
            // 1 本地题库
            String local = bankEnabled ? AnswerBank.lookup(text, answerList) : null;
            if (local != null && !excluded.contains(local)) {
                Log.record("本地题库命中🧠[" + local + "]");
                return local;
            }
            // 2 种子/服务端预览题库
            String seed = bankEnabled ? AnswerBank.lookupSeed(text, answerList) : null;
            if (seed == null && bankEnabled) {
                // 服务端预览同属题库层：题库开关关时不用预览直答
                String preview = TokenConfig.getAnswer(text);
                if (preview != null && answerList.contains(preview)) seed = preview;
            }
            if (seed != null && !excluded.contains(seed)) {
                Log.record("种子题库命中🧠[" + seed + "]");
                return seed;
            }
            // 3 AI答（排除选项不选）
            if (Boolean.TRUE.equals(enable) && customAI != null) {
                Integer answer = customAI.getAnswer(text, answerList, excluded, false);
                if (answer != null && answer >= 0 && answer < answerList.size()
                        && excluded.contains(answerList.get(answer))) {
                    // AI 选了已排除项：带强约束重问一次，仍选排除项才降随机
                    Log.record("AI🧠选了已排除选项，强约束重问");
                    answer = customAI.getAnswer(text, answerList, excluded, true);
                }
                if (answer != null && answer >= 0 && answer < answerList.size()
                        && !excluded.contains(answerList.get(answer))) {
                    Log.record("智能回答🧠[" + answerList.get(answer) + "]");
                    return answerList.get(answer);
                }
                Log.record("AI🧠未返回有效答案");
            }
            if (!bankEnabled) {
                // 随机兜底同属题库四级保障：题库开关关时不随机，取首项
                Log.record("题库已关闭且AI未答出，取第一个选项🤖[" + answerList.get(0) + "]");
                return answerList.get(0);
            }
            // 4 选择性随机：只在未排除选项里随机，不写死第一个
            java.util.List<String> candidates = new java.util.ArrayList<>();
            for (String o : answerList) if (!excluded.contains(o)) candidates.add(o);
            if (candidates.isEmpty()) candidates = answerList;
            String hint = AnswerBank.hint(text, answerList);
            String picked = hint != null && candidates.contains(hint) ? hint
                    : candidates.get(new java.util.Random().nextInt(candidates.size()));
            if (hint != null && hint.equals(picked)) Log.record("选项变了，旧答案只作提示选用🧠[" + picked + "]");
            Log.record("选择性随机🤖[" + picked + "]");
            return picked;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return answerList.isEmpty() ? "" : answerList.get(0);
        }
    }

    /** 服务端预览题登记（受题库开关控制） */
    public static void savePreview(String text, List<String> answerList, String answer, String source) {
        if (bankEnabled) AnswerBank.savePreview(text, answerList, answer, source);
    }

    /** 服务端已知正确答案落库记来源（芝麻分等，答法不变；受题库开关控制） */
    public static void recordKnown(String text, List<String> answerList, String answer, String source) {
        if (bankEnabled) AnswerBank.recordKnown(text, answerList, answer, source);
    }

    /** 只记题干来源不臆造答案（动物竞猜等；受题库开关控制） */
    public static void recordSourceOnly(String text, String source) {
        if (bankEnabled) AnswerBank.recordSourceOnly(text, source);
    }

    /** 提交后回传对错供题库学习；correct=null 未知不学习 */
    public static void reportResult(String text, List<String> answerList, String answer, Boolean correct, String source) {
        if (bankEnabled) AnswerBank.report(text, answerList, answer, correct, source);
    }

    /**
     * 海洋/新村 dada 回包对错字段探针：只认明确布尔 correct/isCorrect，
     * resultCode=200 只代表提交成功不等于答对；无字段返回 null 不学习，并打探针日志。
     */
    public static Boolean probeCorrect(org.json.JSONObject jo, String source) {
        try {
            StringBuilder keys = new StringBuilder();
            java.util.Iterator<String> it = jo.keys();
            while (it.hasNext()) { if (keys.length() > 0) keys.append(','); keys.append(it.next()); }
            Boolean found = null;
            for (String k : new String[]{"correct", "isCorrect", "right", "answerCorrect"}) {
                if (jo.has(k) && jo.opt(k) instanceof Boolean) { found = jo.optBoolean(k); break; }
            }
            Log.record(source + "对错探针：顶层字段[" + keys + "] correct=" + found
                    + (found == null ? "（回包无对错字段，不学习）" : ""));
            return found;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 三小时公益等文本生成统一走 AI答配置（不进题库） */
    public static String generateText(String prompt) { return generateText(prompt, null, null); }

    public static String generateText(String prompt, Double temperature, Double topP) {
        if (customAI == null) return null;
        return customAI.generateText(prompt, temperature, topP);
    }

}
