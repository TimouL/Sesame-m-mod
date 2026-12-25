package io.github.aw1y2z.sesame.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.entity.UserEntity;
import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.aw1y2z.sesame.entity.KVNode;

@Data
public class ConfigV2 {

    private static final String TAG = ConfigV2.class.getSimpleName();

    public static final ConfigV2 INSTANCE = new ConfigV2();

    @JsonIgnore
    private boolean init;

    private final Map<String, ModelFields> modelFieldsMap = new ConcurrentHashMap<>();

    /**
     * 最近一次与磁盘同步（load 或 save）后的配置文本。
     * 模块 App 与注入进程各持一份 ConfigV2 快照、都会整份落盘，靠它识别"文件被别的进程改过"。
     */
    @JsonIgnore
    private static String lastSyncedText;

    /** 上次同步时各字段的值快照（key = modelCode|fieldCode），用于挑出本进程真正改过的字段 */
    @JsonIgnore
    private static final Map<String, String> valueBaseline = new ConcurrentHashMap<>();

    /**
     * 0.1889：上次同步时集合型字段的 Set 快照（与 valueBaseline 同步更新），用于三路合并时
     * 算“本进程相对基线删掉的条目”（baselineSet − newValue）。字符串基线解析不靠谱
     * （条目本身可能含 ", "），直接存 Set 最可靠；没快照的字段回落到 0.1888 的纯并集。
     */
    @JsonIgnore
    private static final Map<String, Set<?>> valueBaselineSets = new ConcurrentHashMap<>();

    public void setModelFieldsMap(Map<String, ModelFields> newModels) {
        modelFieldsMap.clear();
        Map<String, ModelConfig> modelConfigMap = ModelTask.getModelConfigMap();
        if (newModels == null) {
            newModels = new HashMap<>();
        }
        for (ModelConfig modelConfig : modelConfigMap.values()) {
            String modelCode = modelConfig.getCode();
            ModelFields newModelFields = new ModelFields();
            ModelFields configModelFields = modelConfig.getFields();
            ModelFields modelFields = newModels.get(modelCode);
            if (modelFields != null) {
                for (ModelField<?> configModelField : configModelFields.values()) {
                    // 全局字段（切号等）存在公共配置文件里，不进账号配置，也不从账号配置回填
                    if (configModelField instanceof GlobalConfigField) {
                        continue;
                    }
                    ModelField<?> modelField = modelFields.get(configModelField.getCode());
                    try {
                        if (modelField != null) {
                            Object value = modelField.getValue();
                            if (value != null) {
                                configModelField.setObjectValue(value);
                            }
                        }
                    } catch (Exception e) {
                        Log.printStackTrace(e);
                    }
                    newModelFields.addField(configModelField);
                }
            } else {
                for (ModelField<?> configModelField : configModelFields.values()) {
                    if (configModelField instanceof GlobalConfigField) {
                        continue;
                    }
                    newModelFields.addField(configModelField);
                }
            }
            modelFieldsMap.put(modelCode, newModelFields);
        }
    }

    /**
     * 代码里认识的配置键路径（组级 + 字段级，含 {@code modelFieldsMap} 本身），
     * 供「格式化回写」判定区分"数据丢失"与"清掉代码里已删除的废弃键"。
     * 依据是 {@link #setModelFieldsMap} 只保留 ModelConfig 注册过的组与字段。
     */
    @JsonIgnore
    public Set<String> collectKnownFieldPaths() {
        Set<String> paths = new LinkedHashSet<>();
        paths.add("modelFieldsMap");
        for (Map.Entry<String, ModelFields> entry : modelFieldsMap.entrySet()) {
            String groupPath = "modelFieldsMap." + entry.getKey();
            paths.add(groupPath);
            ModelFields modelFields = entry.getValue();
            if (modelFields != null) {
                for (String fieldCode : modelFields.keySet()) {
                    paths.add(groupPath + "." + fieldCode);
                }
            }
        }
        return paths;
    }

    public Boolean hasModelFields(String modelCode) {
        return modelFieldsMap.containsKey(modelCode);
    }

    public ModelFields getModelFields(String modelCode) {
        return modelFieldsMap.get(modelCode);
    }

    public void removeModelFields(String modelCode) {
        modelFieldsMap.remove(modelCode);
    }

    /*public void addModelFields(String modelCode, ModelFields modelFields) {
        modelFieldsMap.put(modelCode, modelFields);
    }*/

    public Boolean hasModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = modelFieldsMap.get(modelCode);
        if (modelFields == null) {
            return false;
        }
        return modelFields.containsKey(fieldCode);
    }

    /*public ModelField getModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = modelFieldsMap.get(modelCode);
        if (modelFields == null) {
            return null;
        }
        return modelFields.get(fieldCode);
    }*/

    /*public void removeModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = getModelFields(modelCode);
        if (modelFields == null) {
            return;
        }
        modelFields.remove(fieldCode);
    }*/

    /*public Boolean addModelField(String modelCode, ModelField modelField) {
        ModelFields modelFields = getModelFields(modelCode);
        if (modelFields == null) {
            return false;
        }
        modelFields.put(modelCode, modelField);
        return true;
    }*/

    /*@SuppressWarnings("unchecked")
    public <T extends ModelField> T getModelFieldExt(String modelCode, String fieldCode) {
        return (T) getModelField(modelCode, fieldCode);
    }*/

    public static synchronized Boolean isModify(String userId) {
        String json = null;
        File configV2File;
        if (StringUtil.isEmpty(userId)) {
            configV2File = FileUtil.getDefaultConfigV2File();
        } else {
            configV2File = FileUtil.getConfigV2File(userId);
        }
        if (configV2File.exists()) {
            json = FileUtil.readFromFile(configV2File);
        }
        if (json != null) {
            String formatted = INSTANCE.toSaveStr();
            return formatted == null || !formatted.equals(json);
        }
        return true;
    }

    /** 本进程是否有相对上次同步的字段级改动（供 UI 判断是否需要落盘/提示，不受磁盘未知键影响） */
    public static synchronized boolean hasFieldChanges() {
        return !valueBaseline.isEmpty() && !collectChangedFields().isEmpty();
    }

    /** load 时磁盘原文快照：三小时旧字段已删注册，迁移只能从原文读旧值 */
    @JsonIgnore
    private static String rawConfigForMigration;

    /**
     * 三小时旧 AI 配置迁移+清理（2026-12-15）：旧三字段已从界面/注册删除，
     * 从磁盘原文读旧值，AI答对应项为空时逐项搬入（不覆盖已配的），
     * 无论迁没迁都把旧键从磁盘清掉，防 Key 明文残留在废弃键里。日志不打 Key 值。
     */
    private static void migrateThreeHoursAiConfig(String userId) {
        try {
            String raw = rawConfigForMigration;
            rawConfigForMigration = null;
            if (raw == null || !raw.contains("threeHoursAi")) return;
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            com.fasterxml.jackson.databind.JsonNode root = mapper.readTree(raw);
            com.fasterxml.jackson.databind.JsonNode magic = root.path("modelFieldsMap").path("MagicBox");
            java.util.function.Function<String, String> get = code -> {
                com.fasterxml.jackson.databind.JsonNode v = magic.path(code).path("value");
                return v.isMissingNode() || v.isNull() ? "" : v.asText("").trim();
            };
            ModelFields ai = INSTANCE.getModelFields("AnswerAI");
            boolean changed = false;
            if (ai != null) {
                String[][] pairs = {
                        {"customAIUrl", get.apply("threeHoursAiBaseUrl")},
                        {"customAIModel", get.apply("threeHoursAiModel")},
                        {"customAIKey", get.apply("threeHoursAiApiKey")}};
                for (String[] pair : pairs) {
                    ModelField<?> f = ai.get(pair[0]);
                    String current = f == null || f.getValue() == null ? "" : f.getValue().toString().trim();
                    if (f != null && current.isEmpty() && !pair[1].isEmpty()) {
                        f.setObjectValue(pair[1]);
                        changed = true;
                    }
                }
            }
            if (changed) {
                Log.record("三小时AI旧配置已迁移到AI答统一配置（旧字段已清理）");
                save(userId, true);
            }
            clearThreeHoursOldKeys(userId);
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /** 把三小时旧三键从磁盘配置里删掉（只删这三键，其余原文结构保留） */
    private static void clearThreeHoursOldKeys(String userId) {
        try {
            File f = StringUtil.isEmpty(userId) ? FileUtil.getDefaultConfigV2File()
                    : FileUtil.getConfigV2File(userId);
            if (!f.exists()) return;
            String disk = FileUtil.readFromFile(f);
            if (disk == null || !disk.contains("threeHoursAi")) return;
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            com.fasterxml.jackson.databind.JsonNode root = mapper.readTree(disk);
            com.fasterxml.jackson.databind.JsonNode magic = root.path("modelFieldsMap").path("MagicBox");
            if (magic instanceof com.fasterxml.jackson.databind.node.ObjectNode) {
                com.fasterxml.jackson.databind.node.ObjectNode node =
                        (com.fasterxml.jackson.databind.node.ObjectNode) magic;
                node.remove("threeHoursAiBaseUrl");
                node.remove("threeHoursAiModel");
                node.remove("threeHoursAiApiKey");
                String cleaned = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root);
                FileUtil.backupConfigV2BeforeWrite(userId);
                if (FileUtil.write2File(cleaned, f)) {
                    lastSyncedText = cleaned;
                    captureBaseline();
                    Log.record("三小时AI旧字段已从配置清理");
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    public static synchronized Boolean save(String userId, Boolean force) {
        // 本进程没有任何字段级改动时直接返回：写盘只会把磁盘上本进程不认识的键整份覆盖丢失
        if (!valueBaseline.isEmpty() && collectChangedFields().isEmpty()) {
            return true;
        }
        if (!force && !isModify(userId)) {
            return true;
        }
        // 磁盘在本进程上次同步之后被别的进程改过时，先把磁盘内容合并进来再落盘
        if (mergeDiskChanges(userId)) {
            // 本进程没有可写内容、磁盘上的是更新版本：跳过写入，别把别人的改动覆盖掉
            return true;
        }
        String json = INSTANCE.toSaveStr();
        // 写盘前固定留一份上一版（覆盖式即时快照），与「每日一次」的滚动备份解耦
        FileUtil.backupConfigV2BeforeWrite(userId);
        FileUtil.backupConfigV2WithRolling(StringUtil.isEmpty(userId) ? "默认" : userId);
        boolean success;
        if (StringUtil.isEmpty(userId)) {
            userId = "默认";
            success = FileUtil.setDefaultConfigV2File(json);
        } else {
            success = FileUtil.setConfigV2File(userId, json);
        }
        
        if (success) {
            lastSyncedText = json;
            captureBaseline();
        }
        
        Log.record("保存配置: " + userId);
        return success;
    }
    
    public static synchronized ConfigV2 load(String userId) {
        String userName = "";
        File configV2File = null;
        try {
            if (StringUtil.isEmpty(userId)) {
                configV2File = FileUtil.getDefaultConfigV2File();
                userName = "默认";
            } else {
                configV2File = FileUtil.getConfigV2File(userId);
                UserEntity userEntity = UserIdMap.get(userId);
                if (userEntity == null) {
                    userName = userId;
                } else {
                    userName = userEntity.getShowName();
                }
            }
            Log.record("加载配置: " + userName);
            if (configV2File.exists()) {
                String json = FileUtil.readFromFile(configV2File);
                rawConfigForMigration = json;
                JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                String formatted = INSTANCE.toSaveStr();
                if (formatted != null && !formatted.equals(json)) {
                    // 只允许改格式，不允许任何键消失（照 F v3.9.1，2026-12-25）：
                    // 旧逻辑把「当前进程不认识的键」当废弃键清掉回写，
                    // 新版才有的开关会被旧进程加载一次就删掉、复位成关闭。
                    if (!JsonUtil.isRewriteLossless(json, formatted, null)) {
                        Log.record("配置加载结果与磁盘数据不一致，已跳过格式化回写以免覆盖丢失: " + userName
                                + "（" + JsonUtil.describeRewriteDiff(json, formatted, null) + "）");
                        List<String> keptKeys = JsonUtil.removedKeys(json, formatted);
                        if (!keptKeys.isEmpty()) {
                            Log.record("以下键当前代码未识别，已原样保留不清理: " + userName + " " + keptKeys);
                        }
                    } else {
                        Log.i(TAG, "格式化配置: " + userName);
                        FileUtil.backupConfigV2WithRolling(userId);
                        FileUtil.write2File(formatted, configV2File);
                    }
                }
            } else {
                File defaultConfigV2File = FileUtil.getDefaultConfigV2File();
                if (defaultConfigV2File.exists()) {
                    String json = FileUtil.readFromFile(defaultConfigV2File);
                    rawConfigForMigration = json;
                    JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                    Log.i(TAG, "复制新配置: " + userName);
                    FileUtil.write2File(json, configV2File);
                } else {
                    INSTANCE.setModelFieldsMap(null);
                    unload();
                    Log.i(TAG, "初始新配置: " + userName);
                    FileUtil.write2File(INSTANCE.toSaveStr(), configV2File);
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            // 解析失败先用滚动备份兜底恢复，恢复不了才重置为默认（原来直接重置，整份配置就没了）
            if (!restoreFromBackup(configV2File, userId)) {
                Log.i(TAG, "重置配置: " + userName);
                INSTANCE.setModelFieldsMap(null);
                unload();
                if (configV2File != null) {
                    FileUtil.write2File(INSTANCE.toSaveStr(), configV2File);
                }
            }
        }
        clampAllFields();
        INSTANCE.setInit(true);
        captureBaseline();
        migrateThreeHoursAiConfig(userId);
        // 记下本次同步到的文本，供 save() 判断磁盘是否被别的进程改过
        lastSyncedText = configV2File != null && configV2File.exists() ? FileUtil.readFromFile(configV2File) : null;
        return INSTANCE;
    }

    public static synchronized void unload() {
        for (ModelFields modelFields : INSTANCE.modelFieldsMap.values()) {
            for (ModelField<?> modelField : modelFields.values()) {
                if (modelField != null) {
                    modelField.reset();
                }
            }
        }
    }

    /**
     * 按各字段自身的刻度语义夹一遍越界值。Jackson 只认 value 属性、直接写字段，
     * 因此校验不能放在 setValue 里（带单位换算的子类会被按错误刻度截断）。
     */
    private static void clampAllFields() {
        for (ModelFields modelFields : INSTANCE.modelFieldsMap.values()) {
            for (ModelField<?> modelField : modelFields.values()) {
                if (modelField != null) {
                    modelField.clampValue();
                }
            }
        }
    }

    /**
     * 主配置文件解析失败时用最近一份滚动备份恢复；恢复失败返回 false，由调用方重置为默认。
     * 备份里存的就是完整的 config_v2 内容，所以恢复后可以直接写回主配置文件。
     */
    private static boolean restoreFromBackup(File configV2File, String userId) {
        try {
            // save() 落盘时把空 userId 归一成"默认"，备份文件名跟着用这个，这里保持一致
            File backupFile = FileUtil.findLatestBackupFile(StringUtil.isEmpty(userId) ? "默认" : userId);
            if (backupFile == null || !backupFile.exists()) {
                return false;
            }
            String json = FileUtil.readFromFile(backupFile);
            if (StringUtil.isEmpty(json)) {
                return false;
            }
            // 先重建为代码里的默认值再套备份，避免主文件"半解析"后的残留值混进来
            INSTANCE.setModelFieldsMap(null);
            unload();
            JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
            if (configV2File != null) {
                FileUtil.write2File(INSTANCE.toSaveStr(), configV2File);
            }
            Log.record("配置解析失败，已从备份恢复: " + backupFile.getName());
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    /**
     * 值的稳定文本形式：集合/映射先排序再拼接，避免顺序抖动把「没改」误判成「本进程改过」，
     * 进而把旧值压回、覆盖对方进程的新值。
     */
    private static String stableValueText(Object value) {
        if (value instanceof List) {
            // List 的顺序就是值本身，不能排序
            return String.valueOf(value);
        }
        if (value instanceof java.util.Collection) {
            java.util.List<String> parts = new java.util.ArrayList<>();
            for (Object item : (java.util.Collection<?>) value) {
                parts.add(String.valueOf(item));
            }
            java.util.Collections.sort(parts);
            return parts.toString();
        }
        if (value instanceof Map) {
            java.util.List<String> parts = new java.util.ArrayList<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                parts.add(entry.getKey() + "=" + entry.getValue());
            }
            java.util.Collections.sort(parts);
            return parts.toString();
        }
        return String.valueOf(value);
    }

    /** 记录当前各字段的值快照，用于之后判断"本进程改过哪些字段" */
    private static void captureBaseline() {
        Map<String, String> baseline = new HashMap<>();
        Map<String, Set<?>> baselineSets = new HashMap<>();
        for (Map.Entry<String, ModelFields> modelEntry : INSTANCE.modelFieldsMap.entrySet()) {
            for (ModelField<?> field : modelEntry.getValue().values()) {
                if (field != null && field.getCode() != null) {
                    String key = fieldKey(modelEntry.getKey(), field.getCode());
                    baseline.put(key, stableValueText(field.getValue()));
                    // 0.1889：集合字段额外存一份 Set 快照（复制一份，防之后原地改动污染基线），
                    // 三路合并时用它算本进程删掉的条目。
                    if (field.getValue() instanceof Set) {
                        baselineSets.put(key, new LinkedHashSet<>((Set<?>) field.getValue()));
                    }
                }
            }
        }
        valueBaseline.clear();
        valueBaseline.putAll(baseline);
        valueBaselineSets.clear();
        valueBaselineSets.putAll(baselineSets);
    }

    /**
     * 收集本进程相对上次同步改过的字段（key = {@code modelCode|fieldCode}，值是值的浅拷贝，
     * 便于重载磁盘内容后原样压回）。没有基线的字段一律不算本进程改动——宁可少合并，也不拿旧值覆盖新值。
     */
    private static Map<String, Object> collectChangedFields() {
        Map<String, Object> changed = new LinkedHashMap<>();
        for (Map.Entry<String, ModelFields> modelEntry : INSTANCE.modelFieldsMap.entrySet()) {
            for (ModelField<?> field : modelEntry.getValue().values()) {
                if (field == null || field.getCode() == null) {
                    continue;
                }
                String key = fieldKey(modelEntry.getKey(), field.getCode());
                String baseline = valueBaseline.get(key);
                if (baseline == null || baseline.equals(stableValueText(field.getValue()))) {
                    continue;
                }
                changed.put(key, copyFieldValue(field.getValue()));
            }
        }
        return changed;
    }

    /**
     * 落盘前把「磁盘上更新的内容」和「本进程自己的改动」合到一起：
     * 磁盘被别的进程改过时先重载，再把本进程改过的字段压回去，
     * 这样两边都不会丢（原来是谁最后写谁覆盖）。
     *
     * @return true 表示本进程没有可写内容（已采纳磁盘上的更新），调用方应跳过本次写入
     */
    private static boolean mergeDiskChanges(String userId) {
        try {
            File configV2File = StringUtil.isEmpty(userId) ? FileUtil.getDefaultConfigV2File() : FileUtil.getConfigV2File(userId);
            if (!configV2File.exists() || lastSyncedText == null) {
                return false;
            }
            String disk = FileUtil.readFromFile(configV2File);
            if (disk == null || disk.equals(lastSyncedText)) {
                return false;
            }
            Map<String, Object> changed = collectChangedFields();
            // 先重载，让本进程也看到别的进程刚写入的内容
            JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(disk);
            clampAllFields();
            if (changed.isEmpty()) {
                // 本进程没有改动：磁盘上的才是最新状态，直接采纳，
                // 不能拿本进程的旧快照写回去（页面的 save() 只按 isModify 判断，
                // 这种情况会走到这里：文件被别的进程改过，但本进程没动过任何字段）
                lastSyncedText = disk;
                captureBaseline();
                Log.record("配置已被其他进程更新，本进程无改动，已重载并跳过写入");
                return true;
            }
            for (Map.Entry<String, Object> entry : changed.entrySet()) {
                int separator = entry.getKey().indexOf('|');
                ModelFields modelFields = INSTANCE.modelFieldsMap.get(entry.getKey().substring(0, separator));
                ModelField<?> field = modelFields == null ? null : modelFields.get(entry.getKey().substring(separator + 1));
                if (field != null) {
                    Object newValue = entry.getValue();
                    // 0.1889：集合型字段（黑名单 SelectModelField）做三路合并。
                    // readerForUpdating 刚把磁盘值（另一进程的增量）读进 field，
                    // 直接 setObjectValue 会用本进程的旧集合把它整个盖掉——
                    // 21:11 hook 进程 52 条 → 21:16 UI 进程写回 17 条的根因。
                    // 0.1888 的纯并集修了增量丢失，但把本进程有意删掉的条目又“复活”了
                    // （23:05 用户在 UI 里清黑名单，23:18 挪了个箭还在）。
                    // 三路合并：结果 = (disk ∪ new) − (baseline − new)，
                    // 即并集之后减掉本进程相对基线删掉的条目。另一进程新加的条目
                    // （不在 baseline 里）不受影响，仍保留；本进程删掉的（在 baseline
                    // 里、不在 new 里）不再复活。没基线快照时回落到纯并集。
                    // 0.1891：removed 再并上 (baseline − disk)——基线里有、磁盘里没了的，
                    // 是别的进程删掉的（UI 在另一进程删 X 存盘后，本进程拿着含 X 的旧内存
                    // 值来保存时，baseline − new 是空集，X 会被 disk ∪ new 复活；
                    // 12-04 07:13 UI 存空集、07:14 hook 又加回 15 条就是此例）。
                    // 新加的条目不受影响：新加的不在 baseline 里，不会进 removed。
                    if (newValue instanceof Set) {
                        Object diskValue = field.getValue();
                        if (diskValue instanceof Set) {
                            Set<Object> merged = new LinkedHashSet<>((Set<?>) diskValue);
                            merged.addAll((Set<?>) newValue);
                            Set<?> baselineSet = valueBaselineSets.get(entry.getKey());
                            if (baselineSet != null) {
                                Set<Object> removed = new LinkedHashSet<>(baselineSet);
                                removed.removeAll((Set<?>) newValue);
                                // 别的进程删掉的：基线里有、磁盘里没了
                                Set<Object> removedByOthers = new LinkedHashSet<>(baselineSet);
                                removedByOthers.removeAll((Set<?>) diskValue);
                                removed.addAll(removedByOthers);
                                if (!removed.isEmpty()) {
                                    Log.record("三路合并删条目: " + entry.getKey() + " " + removed);
                                }
                                merged.removeAll(removed);
                            }
                            newValue = merged;
                        }
                    }
                    field.setObjectValue(newValue);
                }
            }
            Log.record("配置已被其他进程更新，已合并本进程改动后再保存");
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return false;
    }

    private static String fieldKey(String modelCode, String fieldCode) {
        return modelCode + "|" + fieldCode;
    }

    /** 字段值的浅拷贝：集合/Map/KVNode 复制一份，避免重载时被就地改掉；其余按不可变类型处理 */
    private static Object copyFieldValue(Object value) {
        if (value instanceof Set) {
            return new LinkedHashSet<>((Set<?>) value);
        }
        if (value instanceof Map) {
            return new LinkedHashMap<>((Map<?, ?>) value);
        }
        if (value instanceof List) {
            return new ArrayList<>((List<?>) value);
        }
        if (value instanceof KVNode) {
            KVNode<?, ?> node = (KVNode<?, ?>) value;
            return new KVNode<>(node.getKey(), node.getValue());
        }
        return value;
    }

    public String toSaveStr() {
        return JsonUtil.toFormatJsonString(this);
    }

}
