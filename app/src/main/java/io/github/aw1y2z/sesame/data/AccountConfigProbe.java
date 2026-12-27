package io.github.aw1y2z.sesame.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.aw1y2z.sesame.util.FileUtil;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 只读探查任意账号的 config_v2.json：切号资格要看目标号的总开关，
 * 名单提示要看分组是不是全关，而 {@link ConfigV2} 单例里只有当前加载的那一个号，
 * 不能为了看别人就把单例换掉（那正是串号的温床）。
 *
 * 口径（2026-12-20 切号定案）：
 *   - 读不到配置文件（新号还没生成、文件坏了、没权限）一律按总开关关处理。
 *     新号真切过去生成的默认配置总开关本来就是关的，按关算和事实一致；
 *   - 总开关 = modelFieldsMap.BaseModel.enable.value，缺字段同样按关；
 *   - 分组全关 = 所有任务模型的 enable 都不是 true。保护/古树还要看
 *     protectGroupEnable（默认 true），分组开关关着时那两个开着也不跑。
 *     分组全关不算不合格（轮次照开、任务表空、约一分钟切走），只供界面提示。
 *
 * 调度器每秒 tick 都可能问一遍，所以按文件 mtime+大小缓存；
 * 界面改了配置落盘后 mtime 变了，下一 tick 就读到新值。
 * 本类只依赖 Jackson 与文件工具，模块 App 进程和宿主进程都能用。
 */
public final class AccountConfigProbe {

    /**
     * 任务模型代码，与 ModelOrder 注册表对齐（BaseModel 是基础、AnswerAI 不是任务，
     * 两者都不算分组）。这里写死代码而不是反射 ModelOrder：模块 App 进程里
     * 模型类会拖进宿主侧依赖，探针只需要代码字符串。
     * 新增任务模型时记得同步这里，漏了只会让「分组全关」提示偏保守，不影响切号资格。
     */
    private static final String[] TASK_MODEL_CODES = {
            "AntForestV2", "AntFarm", "AntStall", "AntOrchard", "ProtectEcology",
            "AncientTree", "AntDodo", "AntOcean", "AntSports", "AntMember",
            "AntSesameCredit", "GreenFinance", "goldenbeans", "MagicBox", "FriendModel"
    };

    public static final class Result {
        /** 配置文件存在且解析成功 */
        public final boolean configReadable;
        /** 总开关（启用模块）；读不到配置时恒 false */
        public final boolean masterEnabled;
        /** 任务分组一个都没开；读不到配置时恒 true（界面先报总开关关，不会走到这条） */
        public final boolean allGroupsOff;

        Result(boolean configReadable, boolean masterEnabled, boolean allGroupsOff) {
            this.configReadable = configReadable;
            this.masterEnabled = masterEnabled;
            this.allGroupsOff = allGroupsOff;
        }
    }

    private static final Result UNREADABLE = new Result(false, false, true);

    private static final class Cached {
        final long modified;
        final long length;
        final Result result;

        Cached(long modified, long length, Result result) {
            this.modified = modified;
            this.length = length;
            this.result = result;
        }
    }

    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AccountConfigProbe() {
    }

    /** 探查一个账号；任何失败都回「读不到」，绝不抛异常挡住调度 */
    public static Result probe(String uid) {
        if (StringUtil.isEmpty(uid)) {
            return UNREADABLE;
        }
        try {
            File file = FileUtil.getConfigV2File(uid);
            if (file == null || !file.isFile()) {
                CACHE.remove(uid);
                return UNREADABLE;
            }
            long modified = file.lastModified();
            long length = file.length();
            Cached cached = CACHE.get(uid);
            if (cached != null && cached.modified == modified && cached.length == length) {
                return cached.result;
            }
            Result result = parse(FileUtil.readFromFile(file));
            CACHE.put(uid, new Cached(modified, length, result));
            return result;
        } catch (Throwable t) {
            return UNREADABLE;
        }
    }

    /** 总开关快捷问法：读不到配置按关 */
    public static boolean isMasterEnabled(String uid) {
        return probe(uid).masterEnabled;
    }

    /** 解析配置文本（纯函数，边界自测直接测它）；空/坏 JSON 回「读不到」 */
    static Result parse(String text) {
        if (StringUtil.isEmpty(text)) {
            return UNREADABLE;
        }
        try {
            JsonNode models = MAPPER.readTree(text).path("modelFieldsMap");
            if (!models.isObject()) {
                return UNREADABLE;
            }
            boolean master = boolField(models, "BaseModel", "enable", false);
            boolean protectGroup = boolField(models, "ProtectEcology", "protectGroupEnable", true);
            boolean anyGroupOn = false;
            for (String code : TASK_MODEL_CODES) {
                if (!boolField(models, code, "enable", false)) {
                    continue;
                }
                if (("ProtectEcology".equals(code) || "AncientTree".equals(code)) && !protectGroup) {
                    continue;
                }
                anyGroupOn = true;
                break;
            }
            return new Result(true, master, !anyGroupOn);
        } catch (Throwable t) {
            return UNREADABLE;
        }
    }

    /** 读 modelFieldsMap.<model>.<field>.value 的布尔值；缺字段/类型不对回默认值 */
    private static boolean boolField(JsonNode models, String model, String field, boolean fallback) {
        JsonNode value = models.path(model).path(field).path("value");
        return value.isBoolean() ? value.booleanValue() : fallback;
    }
}
