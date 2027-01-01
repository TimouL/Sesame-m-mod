package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import io.github.aw1y2z.sesame.ui.HostBridge
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.aw1y2z.sesame.data.ConfigPreload
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.ActivityFertilizerDailyStats
import io.github.aw1y2z.sesame.data.MagicBoxP2eStats
import io.github.aw1y2z.sesame.data.MemberBenefitRefreshState
import io.github.aw1y2z.sesame.data.RunType
import io.github.aw1y2z.sesame.data.ViewAppInfo
import io.github.aw1y2z.sesame.data.SesameTreeStats
import io.github.aw1y2z.sesame.entity.SesameTreeExchangeStrategy
import kotlinx.coroutines.delay
import io.github.aw1y2z.sesame.data.Model
import io.github.aw1y2z.sesame.data.ModelConfig
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.data.ModelGroup
import io.github.aw1y2z.sesame.entity.KVNode
import io.github.aw1y2z.sesame.data.task.ExecUnit
import io.github.aw1y2z.sesame.data.task.ModelTask
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.EmptyModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectOneModelField
import io.github.aw1y2z.sesame.util.Log
import io.github.aw1y2z.sesame.util.StringUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import io.github.aw1y2z.sesame.util.UnsupportedTaskCollector
import io.github.aw1y2z.sesame.util.idMap.SesameTreePrizeMap
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** 配置字段页（三级）：某分组下的全部配置字段，Intent 传入 userId 与 groupCode */
class MiuixGroupFieldsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
        const val EXTRA_GROUP_CODE = "groupCode"

        /** 预填搜索词：从二级页搜索结果跳进来时带上，进入即过滤到该字段 */
        const val EXTRA_SEARCH_QUERY = "searchQuery"

        /** 二级页标识：同 Activity 复用字段渲染，只展示某个子功能的字段集（如玩赚） */
        const val EXTRA_SUBPAGE = "subpage"

        /** 从二级页搜索结果跳进来时定位到该字段：字段编码（与 EXTRA_SCROLL_TO_MODEL 一起用） */
        const val EXTRA_SCROLL_TO_FIELD = "scrollToField"

        /** 从二级页搜索结果跳进来时定位到该字段：所属模块编码 */
        const val EXTRA_SCROLL_TO_MODEL = "scrollToModel"
    }

    private var userId: String? = null
    internal var groupCode: String? = null
    private var initialQuery: String? = null
    private var subpage: String? = null
    private var scrollToField: String? = null
    private var scrollToModel: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        groupCode = intent.getStringExtra(EXTRA_GROUP_CODE)
        initialQuery = intent.getStringExtra(EXTRA_SEARCH_QUERY)
        subpage = intent.getStringExtra(EXTRA_SUBPAGE)
        scrollToField = intent.getStringExtra(EXTRA_SCROLL_TO_FIELD)
        scrollToModel = intent.getStringExtra(EXTRA_SCROLL_TO_MODEL)
        setAppContent {
            groupCode?.let { code ->
                val group = ModelGroup.entries.find { it.name == code }
                if (group != null) {
                    GroupFieldsContent(activity = this, userId = userId, groupCode = code, group = group,
                            initialQuery = initialQuery, subpage = subpage,
                            scrollToField = scrollToField, scrollToModel = scrollToModel)
                } else {
                    top.yukonga.miuix.kmp.basic.Text("分组不存在: $code", color = MiuixTheme.colorScheme.error)
                }
            } ?: run {
                top.yukonga.miuix.kmp.basic.Text("缺少参数", color = MiuixTheme.colorScheme.error)
            }
        }
    }

    /** 0.1945：实时同步用——本页对应的账号；基类 onResume 的 mtime 兜底与重载都按它找文件。 */
    override fun currentUserId(): String? = userId

    override fun onBackPressed() {
        save()
        super.onBackPressed()
    }

    /** 顶部返回按钮与系统返回统一入口：先保存再退出。 */
    fun saveAndFinish() {
        save()
        finish()
    }

    /**
     * 统一落盘入口：本页字段变更只写内存，退出时写一次盘；有改动走 force=true，
     * 免掉 save() 内部的全量序列化比较。
     * <p>没有账号或写盘失败必须出声，否则改动无声消失。
     */
    fun save() {
        val changed = ConfigV2.hasFieldChanges()
        // 全局字段（切号等）即时写进了公共配置文件，不走这条账号配置的落盘路径
        if (globalChanged) {
            globalChanged = false
            ToastUtil.show(this, "全局配置已保存")
        }
        if (userId == null) {
            if (changed) {
                ToastUtil.show(this, "未获取到账号，改动未保存")
            }
            return
        }
        if (!changed) return
        if (ConfigV2.save(userId, true)) {
            ToastUtil.show(this, "保存成功！")
            // 0.1945：写盘后更新 mtime 基线，否则 onResume 会把“自己刚才的保存”误判成宿主的改动
            recordConfigMtime()
            sendRestartIfNeeded()
        } else {
            ToastUtil.show(this, "保存失败，改动未落盘")
        }
    }

    /** 本页是否改过全局字段（值已即时写进公共配置文件） */
    internal var globalChanged = false
        set(value) {
            field = value
        }

    private fun sendRestartIfNeeded() {
        if (!StringUtil.isEmpty(userId)) {
            HostBridge.send(this, "restart", userId, null, false)
        }
    }
}

/**
 * 扁平化列表行：模型标题与字段都是 LazyColumn 的独立 item，虚拟化下沉到字段级。
 * <p>否则一个 ModelConfig 就是一个 item，Forest 组（77 字段）进视口要一次性组合、measure、layout。
 */
private sealed interface GroupFieldsRow {
    val key: String

    data class Header(override val key: String, val title: String?) : GroupFieldsRow

    data class Field(
        override val key: String,
        val modelCode: String,
        val field: ModelField<*>,
        /** 互斥父开关开着，本行置灰禁用（值保留） */
        val disabled: Boolean,
        val disabledReason: String?,
        val first: Boolean,
        val last: Boolean
    ) : GroupFieldsRow
}

/**
 * 芝麻信用分组的分块：字段编码 → 块标题（C2，照 XR 按相关性分块，只做芝麻分组）。
 * 分组页按此表在块首插一个 Header 行，同一块的字段进同一张卡；未列出的字段不分块。
 */
private val SESAME_CREDIT_BLOCKS: Map<String, String> = mapOf(
    "collectSesame" to "芝麻粒",
    "AutoMemberCreditSesameTaskList" to "芝麻粒",
    "MemberCreditSesameTaskList" to "芝麻粒",
    "sesameTravelogue" to "芝麻粒",
    "sesameTree" to "芝麻树",
    "sesameTreeAutoExchange" to "芝麻树",
    "sesameTreePrizeList" to "芝麻树",
    "sesameTreeExchangeStrategy" to "芝麻树",
    "SesameGrowthBehavior" to "芝麻分",
    "sesameAlchemy" to "芝麻炼金",
    "sesameAlchemySign" to "芝麻炼金",
    "sesameAlchemyGrainTask" to "芝麻炼金",
    "pointTreasureBox" to "芝麻积分"
)

// 农场分块（0.1971 建、0.1972 按 XR 样式收敛、0.1974 按用户 2026-12-09 14:44 要求重排）：
// 字段编码→块名。第一卡不带标题（农场任务行 + 施肥行）：块表里不写这些字段，
// 它们自然落进开头的无标题分区——但分块按字段顺序归组，不在表里的字段跟进
// 当前分区，所以施肥行必须在 getFields 里排在农场任务行之后、种树行之前
// （0.1976 挪过顺序；排错会落进种树卡）。种树相关（自动种树/自动换种/
// 余额宝种树）+ 合种设置同归一卡“种树”；抽抽乐 + 助农刮刮乐 + 分享助力
// 同归一卡“其他”。块表只覆盖有标题的字段。金豆夺宝已删：上游 aw1y2z 农场
// 代码里没有金豆，金豆跑在金豆分组（见 spec-0.1972）。合种 7 字段在二级页，
// 不进表（二级页本身已带“合种设置”标题）。
// 运动分块（2026-12-12 用户定）：同步步数/行走捐 4 项一张卡，健康岛全部配置一张卡
private val SPORTS_BLOCKS: Map<String, String> = mapOf(
    "syncStepCount" to "同步步数与行走捐",
    "earliestSyncStepTime" to "同步步数与行走捐",
    "latestExchangeTime" to "同步步数与行走捐",
    "minExchangeCount" to "同步步数与行走捐",
    "neverLand" to "悦动健康岛",
    "QUERY_SIGN" to "悦动健康岛",
    "QUERY_TASK_CENTER" to "悦动健康岛",
    "QUERY_BUBBLE_TASK" to "悦动健康岛",
    "WALK_GRID" to "悦动健康岛",
    "WALK_GRID_MAX" to "悦动健康岛",
    "WALK_GRID_LIMIT" to "悦动健康岛",
    "MapListSwitch" to "悦动健康岛",
    "awardspecialActivityReceive" to "悦动健康岛",
    "neverlandExchangeEnable" to "悦动健康岛",
    "neverlandExchangeIntervalHours" to "悦动健康岛",
    "neverlandExchangePieces" to "悦动健康岛",
    "neverlandExchangePrizeId" to "悦动健康岛",
    "neverlandExchangeMaxPieces" to "悦动健康岛"
)

// AI答分块（2026-12-15）：自定义AI 与本地题库两张独立卡，各带 SmallTitle；
// 四个 customAI 字段在卡内合并渲染（见 AiSettingsCard），题库开关在题库卡顶部。
private val ANSWER_AI_BLOCKS: Map<String, String> = mapOf(
    "customAIUrl" to "自定义AI",
    "customAIModel" to "自定义AI",
    "customAIKey" to "自定义AI",
    "customAIMaxTokens" to "自定义AI",
    "enableAnswerBank" to "本地题库"
)

private val ORCHARD_BLOCKS: Map<String, String> = mapOf(
    "orchardAutoPlant" to "种树",
    "orchardAutoChangeSeed" to "种树",
    "orchardYebTree" to "种树",
    "orchardTeamEntry" to "种树",
    "drawGameCenterAward" to "农场乐园",
    "receiveOrchardGameStay" to "农场乐园",
    "orchardChouChouLe" to "其他",
    "AutoOrchardChouChouLeTaskList" to "其他",
    "OrchardChouChouLeTaskList" to "其他",
    "supportAgriDraw" to "其他",
    "orchardLimitedTimeChallenge" to "其他",
    "orchardRabbitGain" to "其他",
    "assistFriend" to "其他",
    "assistFriendList" to "其他"
)

/**
 * 合种设置入口行的动态摘要（0.1940，0.1947 改取值+订阅）：当前自动合种模式（关/队长/队员）。
 * 取值与业务代码同源：模式读字段自身的 getValue()，标签取字段自身的 Choice 选项
 * （ChoiceModelField.getExpandKey()，即 AntOrchard.TEAM_MODE_NAMES{"关","队长","队员"}），
 * 下标与模式值一致（0 关、1 队长、2 队员）；读不到时默认关。
 * 注意：这里只返回值，不订阅状态——订阅在 ORCHARD_TEAM 分支里读 activity.configVersion 完成。
 */
private fun orchardTeamModeSummary(): String? {
    return try {
        val fields = ConfigV2.INSTANCE.getModelFields("AntOrchard") ?: return "关"
        val field = fields.get("orchardTeamMode") as? ChoiceModelField ?: return "关"
        val mode = field.getValue() ?: 0
        val names = field.expandKey
        if (names != null && mode in names.indices) names[mode] else "关"
    } catch (e: Exception) {
        "关"
    }
}

/**
 * 0.1956：活动肥料当日得肥摘要（500/1000 合并为一个开关后，合计显示）。
 * 500 和 1000 的次数/克数加在一起；无收集时「今天暂无」。
 */
/** 积分许愿行小字：当前奖品+剩余次数，读许愿查询时按账号存的缓存；无缓存不显示，剩余只认今天的。 */
@Composable
private fun FriendSinglePanel(activity: MiuixGroupFieldsActivity, userId: String?) {
    var entries by remember(userId) { mutableStateOf(readFriendSingleCache(userId)) }
    var selected by remember(userId) { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(userId) {
        while (true) {
            kotlinx.coroutines.delay(3000)
            val fresh = readFriendSingleCache(userId)
            if (fresh != entries) entries = fresh
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SmallTitle("单向好友") }
            TextButton(text = "刷新", onClick = {
                HostBridge.send(activity, "friendSingleRefresh", userId, null, false)
            })
        }
        Text("手动刷新后勾选删除；后台逐个删，间隔 5–8 秒，遇风控停，结束后自动刷新名单。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Row {
            TextButton(text = "全选", onClick = { selected = entries.map { it.first }.toSet() })
            Spacer(Modifier.width(8.dp))
            TextButton(text = "清空", onClick = { selected = emptySet() })
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surface)) {
            if (entries.isEmpty()) item {
                Text("暂无名单，点刷新检测", modifier = Modifier.padding(16.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            items(entries) { (id, name) ->
                Row(Modifier.fillMaxWidth().clickable {
                    selected = if (id in selected) selected - id else selected + id
                }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (id in selected) "☑" else "☐",
                        color = if (id in selected) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.width(12.dp))
                    Text(name.ifBlank { id })
                }
                HorizontalDivider()
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("已选 ${selected.size} 人", modifier = Modifier.weight(1f))
            TextButton(text = "停止任务", onClick = {
                HostBridge.send(activity, "friendSingleStop", userId, null, false)
            })
            Spacer(Modifier.width(8.dp))
            TextButton(text = "删除", onClick = { if (selected.isNotEmpty()) confirm = true })
        }
    }
    if (confirm) {
        ConfirmDialog(
            title = "确认删除",
            text = "删除已选 ${selected.size} 人？后台逐个删，间隔 5–8 秒。\n" + entries.filter { it.first in selected }.joinToString("、") { it.second.ifBlank { it.first } },
            onConfirm = {
                confirm = false
                HostBridge.send(activity, "friendSingleDelete", userId, null,
                    selected.joinToString(","), false)
                selected = emptySet()
            },
            onDismiss = { confirm = false }
        )
    }
}

private fun readFriendSingleCache(userId: String?): List<Pair<String, String>> = try {
    if (userId.isNullOrBlank()) emptyList() else {
        val f = java.io.File(
            io.github.aw1y2z.sesame.util.FileUtil.CONFIG_DIRECTORY_FILE,
            "friend-single-$userId.txt")
        if (!f.isFile) emptyList() else f.readLines().mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.isEmpty() || parts[0].isBlank()) null
            else parts[0] to (parts.getOrNull(1) ?: "")
        }
    }
} catch (_: Exception) { emptyList() }

private fun wishCampPrizeSummary(userId: String?): String? = try {
    if (userId.isNullOrBlank()) null else {
        val f = java.io.File(
            io.github.aw1y2z.sesame.util.FileUtil.CONFIG_DIRECTORY_FILE,
            "wish-camp-cache-$userId.txt"
        )
        if (!f.isFile) null else {
            val parts = f.readText().trim().split("\t")
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(java.util.Date())
            if (parts.isEmpty() || parts[0].isBlank()) null
            else "当前奖品：" + parts[0] +
                (if (parts.getOrNull(2) == today)
                    parts.getOrNull(1)?.toIntOrNull()?.let { " · 剩余 $it 次" } ?: ""
                else "")
        }
    }
} catch (_: Exception) { null }

private fun fertilizerStatsSummary(userId: String?, fieldCode: String): String {
    val count500 = ActivityFertilizerDailyStats.getCountToday(userId, 500)
    val count1000 = ActivityFertilizerDailyStats.getCountToday(userId, 1000)
    val totalCount = count500 + count1000
    val totalGrams = count500 * 500 + count1000 * 1000
    return if (totalCount > 0) "今天已得 ${totalCount} 次，共 ${totalGrams}g（500g×${count500}，1000g×${count1000}）" else "今天暂无"
}

/**
 * 芝麻树自动兑换行的动态摘要（0.1851⑤）：只在自动兑换开关开时显示，关时返回 null（显示默认说明）。
 * 格式：树 X 级 Y% ｜ 已选 N 个：商品1、商品2 ｜ 缺货时…
 * 树进度取任务进程写的最近一次首页快照；没跑过第一轮时不显示树进度部分。
 */
private fun sesameTreeAutoExchangeSummary(): String? {
    return try {
        val fields = ConfigV2.INSTANCE.getModelFields("AntSesameCredit") ?: return null
        val enabled = (fields.get("sesameTreeAutoExchange")?.value as? Boolean) ?: false
        if (!enabled) return null
        val selectedId = when (val v = fields.get("sesameTreePrizeList")?.value) {
            is String -> v.takeIf { it.isNotEmpty() }
            // 兼容旧版多选存的数组：取首个
            is Set<*> -> v.mapNotNull { it?.toString() }.firstOrNull()
            else -> null
        }
        val strategy = (fields.get("sesameTreeExchangeStrategy")?.value as? String)?.takeIf { it.isNotEmpty() }
            ?: SesameTreeExchangeStrategy.NOTIFY
        val stats = SesameTreeStats.readFresh()
        val treePart = if (stats != null && stats.treeLevel > 0) "树 ${stats.treeLevel} 级 ${Math.round(stats.progress)}%" else null
        val selectedPart = if (selectedId == null) {
            "未选商品"
        } else {
            "已选：" + SesameTreePrizeMap.displayName(selectedId)
        }
        val parts = listOfNotNull(treePart, selectedPart, "缺货时${SesameTreeExchangeStrategy.shortLabelOf(strategy)}")
        parts.joinToString(" ｜ ")
    } catch (e: Exception) {
        null
    }
}

/**
 * 魔盒二级页注册表：魔盒一个模块承载多个独立业务，一级页只留各业务一行入口，
 * 字段本体与手动执行单元都按业务下沉到各自二级页（执行弹层在一级页列全部、二级页只列本业务）。
 * switchCode：该入口的总开关字段编码（2026-12-11）：开关放在一级页的入口行上，
 * 只作该入口任务是否执行的逻辑开关；二级页内各配置项的显示不与它挂钩。
 */
internal data class MagicBoxSubpage(
    val id: String,
    val title: String,
    val summary: String,
    val fieldCodes: Set<String>,
    val unitKeys: Set<String>,
    val switchCode: String? = null,
    // 二级页内分卡：字段编码 → 卡片标题（字段注册顺序决定卡片顺序）；空 = 整页一张卡
    val fieldCards: Map<String, String> = emptyMap()
)

internal val MAGICBOX_SUBPAGES = listOf(
    MagicBoxSubpage(
        "p2e", "游戏中心赚现金", "签到 · 浏览任务 · 游戏时长 · 里程碑",
        setOf("gameCenterP2ESignIn", "gameCenterP2ETask", "gameCenterP2EGameBrowse", "gameCenterP2EMiniGame", "miniGameTableAutoUpdate", "miniGameTableUpdateUrl", "gameCenterP2EMilestone", "gameCenterP2EExchange", "gameCenterP2EExchangeInterval", "AutoMagicBoxP2eTaskList", "MagicBoxP2eTaskList"),
        setOf("gameCenterP2ESignIn", "gameCenterP2ETask"),
        switchCode = "gameCenterP2EPlay"
    ),
    MagicBoxSubpage(
        "chongya", "冲鸭攒话费", "签到 · 浏览任务",
        setOf("chongyaSignIn", "chongyaTask", "AutoChongyaTaskList", "ChongyaTaskList"),
        setOf("chongyaSignIn", "chongyaTask"),
        switchCode = "chongyaPlay"
    ),
    MagicBoxSubpage(
        "wanzhuan", "玩赚支付宝", "签到 · 抽卡 · 浏览任务",
        setOf("wanzhuanSignIn", "wanzhuanTask", "AutoWanzhuanTaskList", "WanzhuanTaskList"),
        setOf("wanzhuanSignIn", "wanzhuanTask"),
        switchCode = "wanzhuanPlay"
    ),
    MagicBoxSubpage(
        "sports", "体育游乐记", "前进 · 做任务领体力 · 换城市",
        // 2026-12-19 重构第一批凑合页：删掉的 9 个字段已拿掉，第二批换专用页面对确认稿
        setOf("sportsMaxForwardPerRun", "sportsAutoOpenCity", "sportsAutoAssist", "sportsAutoWithdraw", "sportsWithdrawMinFen"),
        setOf("sportsPlay"),
        switchCode = "sportsPlay"
    ),
    MagicBoxSubpage(
        "planting", "种花大作战", "签到 · 做任务 · 浇水 · 收花豆",
        setOf("plantingFlowers", "plantingFlowersShareEnable", "plantingFlowersManualToken", "plantingFlowersManualSecret", "plantingFlowersAssistListUrl", "plantingFlowersAssistPushUrl", "plantingFlowersRecordPushUrl"),
        setOf("plantingFlowersPlay"),
        switchCode = "plantingFlowersPlay"
    ),
    MagicBoxSubpage(
        "express", "我的快递", "福利加 · 包裹游历裹粒橙",
        setOf("KuaiDiFuLiJia", "parcelJourney"),
        setOf("expressPlay"),
        switchCode = "expressPlay"
    ),
    MagicBoxSubpage(
        "huahuaka", "花花卡", "做任务 · 翻卡集碎片 · 合卡领奖",
        setOf("huaHuaKaTask", "huaHuaKaFlop"),
        setOf("huaHuaKaPlay"),
        switchCode = "huaHuaKaPlay"
    ),
    MagicBoxSubpage(
        "cargodcard", "车神卡", "查可领车主权益 · 自动领取",
        setOf(),
        setOf("carGodCardPlay"),
        switchCode = "carGodCardPlay"
    ),
    MagicBoxSubpage(
        "yeb", "余额宝", "体验金 · 养鱼喂鱼领金泡泡",
        setOf("yebExpGoldPlay", "yebFishPlay"),
        setOf("yebPlay"),
        switchCode = "yebPlay"
    ),
    MagicBoxSubpage(
        "stickerworld", "贴纸世界", "领贴纸 · 积木合成 · 章节奖励 · 贴纸升级",
        setOf(),
        setOf("stickerWorldPlay"),
        switchCode = "stickerWorldPlay"
    ),
    MagicBoxSubpage(
        "threehours", "3小时公益", "投票 · 捐步 · 益起读 · 写回复 · 派对爱能",
        setOf("threeHoursTtsUrl"),
        setOf("threeHoursPlay"),
        switchCode = "threeHoursPlay",
        fieldCards = mapOf(
            "threeHoursTtsUrl" to "TTS 配置"
        )
    ),
    MagicBoxSubpage(
        "wsyh", "网商银行", "福利日 · 福利金 · 数币签到任务",
        setOf("wsyhTaskPlay", "wsyhLotteryPlay"),
        setOf("wsyhPlay"),
        switchCode = "wsyhPlay"
    ),
    MagicBoxSubpage(
        "dailycash", "天天赚现金", "每日签到 · 满5元领取",
        setOf("dailyCashCheckIn", "dailyCashReceiveCash"),
        setOf("dailyCashPlay"),
        switchCode = "dailyCashPlay"
    ),
    MagicBoxSubpage(
        "consumegold", "消费金", "签到开箱 · 做任务 · 投币抽奖",
        setOf("consumeGoldIntervalHours"),
        setOf("consumeGoldPlay"),
        switchCode = "consumeGoldPlay"
    ),
    MagicBoxSubpage(
        "haojia", "好家缴费金", "签到 · 做任务领缴费金",
        setOf("haojiaWuyou"),
        setOf("haojiaWuyouPlay"),
        switchCode = "haojiaWuyouPlay"
    ),
    MagicBoxSubpage(
        "entityred", "支付有礼", "支付有礼 · 抽好礼 · 金币夺宝",
        setOf("inspect", "claimCompleted", "dailyLottery", "coinGame", "payAwardTasks", "cookGame", "entityRedPacketIntervalHours"),
        setOf("entityRedPacketPlay"),
        switchCode = "entityRedPacketPlay"
    ),
    MagicBoxSubpage(
        "jingtan", "鲸探祈福", "祈福任务 · 喂鱼 · 拜访 · 静心室 · 藏宝阁 · 烧香",
        setOf("jingTanBlessingTask", "jingTanBlessingPond", "jingTanBlessingVisitFriend", "jingTanBlessingMeditation", "jingTanBlessingTreasure", "jingTanBlessingIncense"),
        setOf("jingTanBlessingPlay"),
        switchCode = "jingTanBlessingPlay"
    )
)

internal fun magicBoxSubpage(id: String?): MagicBoxSubpage? = MAGICBOX_SUBPAGES.find { it.id == id }

/** 全部二级页字段：一级页渲染时整体排除 */
internal val MAGICBOX_ALL_FIELD_CODES: Set<String> = MAGICBOX_SUBPAGES.flatMap { it.fieldCodes }.toSet()

/** 全部入口总开关：一级页渲染时同样排除（只在入口行上拨，不在页里另起一行） */
internal val MAGICBOX_ENTRY_SWITCH_CODES: Set<String> = MAGICBOX_SUBPAGES.mapNotNull { it.switchCode }.toSet()

/** 留注册但不许露面的旧字段：体育旧邀请码只作一次性迁移来源，不进二级页，一级页也要显式排除，
 *  不然字段不在任何二级页集合里会漏到一级页上。 */
internal val MAGICBOX_HIDDEN_FIELD_CODES: Set<String> = setOf("sportsAssistCodes")

/**
 * 魔盒一级页的业务入口行（2026-12-11）：标题 + 摘要 + 跳转图标 + 入口开关。
 * 整行点击进二级页；跳转图标复用 ArrowPreference 同款右箭头（Material KeyboardArrowRight，16dp），
 * 本身也可点（与行点击同去向）；入口开关复用 CustomSmallSwitch（与分组目录入口行总开关同款），
 * 点击只在开关本身生效、不触发进页（开关自身消费触摸，与分组目录卡片同款做法）。
 * 开关绑该入口的总开关字段，只作该入口任务是否执行的逻辑开关，
 * 改动只写内存，落盘走页面退出流程（与字段行一致）。
 */
@Composable
private fun MagicBoxSubpageEntryRow(
    activity: MiuixGroupFieldsActivity,
    userId: String?,
    groupCode: String,
    subpage: MagicBoxSubpage,
    switchField: BooleanModelField?
) {
    fun openSubpage() {
        activity.startActivity(Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
            putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
            putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, groupCode)
            putExtra(MiuixGroupFieldsActivity.EXTRA_SUBPAGE, subpage.id)
        })
    }
    var showSportsShanghaiReminder by remember { mutableStateOf(false) }
    if (showSportsShanghaiReminder) {
        // 体育总闸打开时没选上海奖品就当场提醒（2026-12-19 定）：新手不能断在半路，
        // 跳过没选会现金兜底开上海并通知，但先选好才不会替用户定实物还是现金
        ConfirmDialog(
            title = "先选上海终点奖品？",
            text = "体育乐游记已经打开了，但这个账号还没选上海奖品。没开通过的账号会自动开通，" +
                "走完新人城市就按选好的奖品开上海；没选的话会现金兜底并通知你。" +
                "已经开通过上海的账号不用选，点取消就行。",
            onConfirm = {
                showSportsShanghaiReminder = false
                activity.startActivity(Intent(activity, MiuixSportsAwardActivity::class.java).apply {
                    putExtra(MiuixSportsAwardActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixSportsAwardActivity.EXTRA_MODE, MiuixSportsAwardActivity.MODE_SHANGHAI)
                })
            },
            onDismiss = { showSportsShanghaiReminder = false }
        )
    }
    OriginPreferenceRow(
        title = subpage.title,
        // 来源块底色：入口开关字段的来源（F 绿 / XR 蓝 / Lovesky 橙）
        origin = subpage.switchCode?.let { fieldOrigin(it) },
        summary = subpage.summary,
        summaryFontSize = 13.sp,
        onClick = { openSubpage() },
        endContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 跳转图标：36×24dp 盒子、36×36dp 可点区，本身也可点进二级页（与行点击同去向）
                Box(
                    modifier = Modifier.size(width = 36.dp, height = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.requiredSize(36.dp).clickable { openSubpage() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "打开${subpage.title}",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (switchField != null) {
                    var checked by remember(subpage.id, activity.configVersion) {
                        mutableStateOf(switchField.value as? Boolean ?: false)
                    }
                    Box(
                        modifier = Modifier.size(width = 44.dp, height = 24.dp).padding(start = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CustomSmallSwitch(
                            checked = checked,
                            onCheckedChange = {
                                checked = it
                                switchField.setObjectValue(it)
                                if (it && subpage.id == "sports" &&
                                    sportsNeedsShanghaiReminder(userId)) {
                                    showSportsShanghaiReminder = true
                                }
                            }
                        )
                    }
                }
            }
        }
    )
}

/**
 * 合种设置二级页（0.1940）：农场组里原来平铺的 5 个合种字段 + 3 个 Gitee 字段下沉到这里；
 * 农场一级页只留一行「合种设置」入口（OrchardTeamModelField）。
 * 与魔盒二级页同款做法：复用同一 Activity 的字段渲染（EXTRA_SUBPAGE="orchardTeam"），
 * 字段本体仍注册在 AntOrchard（队长/队员分支读的就是同一批字段对象），只是主页面过滤掉它们。
 */
internal const val ORCHARD_TEAM_SUBPAGE_ID = "orchardTeam"
internal const val ORCHARD_TEAM_TITLE = "合种设置"
internal val ORCHARD_TEAM_FIELD_CODES: Set<String> = setOf(
    "orchardTeamMode", "orchardTeamInviteList", "orchardTeamAcceptList",
    "orchardTeamName", "orchardTeamType", "giteeTeamToken", "giteeTeamRepo", "giteeTeamPath"
)

@Composable
fun GroupFieldsContent(activity: MiuixGroupFieldsActivity, userId: String?, groupCode: String, group: ModelGroup,
                       initialQuery: String? = null, subpage: String? = null,
                       scrollToField: String? = null, scrollToModel: String? = null) {
    // 魔盒二级页（按业务拆分）；非魔盒分组或一级页为 null
    val activeSubpage = magicBoxSubpage(subpage)
    // 合种设置二级页（0.1940）：只在农场组生效
    val isOrchardTeamSubpage = subpage == ORCHARD_TEAM_SUBPAGE_ID && group == ModelGroup.ORCHARD
    // 父字段开关/选项变化后，依赖其显示的子字段需重新计算可见性，
    // 用 depVersion 作为 remember 键触发扁平行列表重建。
    var depVersion by remember { mutableStateOf(0) }
    // 固定一份实例：每次重组都换新 lambda 会让子项无法跳过重组
    val bumpDependency: () -> Unit = remember { { depVersion++ } }
    // 只有「被其他字段依赖」的父字段变动才可能改变可见性。其余字段（如普通文本框）
    // 每次输入都重建整份扁平行，77 字段的组里就表现为「输入框打一个字就消失」。
    // 互斥（disabledWhen）的父字段同样算依赖：它一变，被禁用的行要立即置灰/恢复。
    val dependencyCodes = remember(group) {
        Model.getGroupModelConfig(group).values
            .flatMap { it.fields.values }
            .flatMap {
                listOfNotNull(
                    it.dependsOn?.takeIf { code -> code.isNotEmpty() },
                    it.disabledWhen?.takeIf { code -> code.isNotEmpty() }
                )
            }
            .toSet()
    }
    // 字段对象由 ConfigV2 单例持有，引用稳定；仅当分组或依赖版本变化时才重建。
    // 0.1945：键里加 activity.configVersion——宿主改了配置并广播后版本号 +1，
    // 这里重建，下游 GroupFieldRow 重读 field.value 的实时值（如黑名单「N 条」）。
    val rows = remember(group, depVersion, activity.configVersion) {
        val list = ArrayList<GroupFieldsRow>()
        val modelConfigs = Model.getGroupModelConfig(group).values.filter { it.fields.isNotEmpty() }
        // 分组独立后单模型组的小节标题与顶栏组名重复；多模型组才需要标题区分
        val showHeader = modelConfigs.size > 1
        // 芝麻信用分块的当前块（C2）：按可见字段的块归属插 Header，过滤掉的字段不产生空块
        var currentBlock: String? = null
        // 魔盒二级页分卡的当前卡（2026-12-11）：如 3小时公益 AI 配置 / TTS 配置两张卡
        var currentCard: String? = null
        modelConfigs.forEach { mc ->
            val fields = mc.fields.values.toList()
            if (showHeader) {
                list.add(GroupFieldsRow.Header(key = "header:${mc.getCode()}", title = mc.name ?: ""))
            }
            // 过滤：依赖父字段但父未激活的子字段
            // 总开关已搬到二级页的分组目录入口行：页里不再渲染 code == "enable" 的行
            // （字段本身仍在配置里，只是换了个地方拨）；PROTECT 例外：它俩的 enable 行恢复显示在页里。
            // 分组总开关（protectGroupEnable）只在入口行渲染，页里不显示。
            // 魔盒字段分流：二级页只留本业务字段；魔盒一级页隐藏全部业务字段（只留各业务入口行）
            // 合种字段分流（0.1940）：二级页只留 7 个合种字段；农场一级页隐藏这 7 个（只留入口行）
            val visibleFields = fields.filter { f ->
                f.code != "protectGroupEnable" && (group == ModelGroup.PROTECT || f.code != "enable") && f.isVisible(mc)
            }.filter { f ->
                when {
                    isOrchardTeamSubpage -> f.code in ORCHARD_TEAM_FIELD_CODES
                    activeSubpage != null -> f.code in activeSubpage.fieldCodes
                    group == ModelGroup.MAGIC_BOX -> f.code !in MAGICBOX_ALL_FIELD_CODES && f.code !in MAGICBOX_ENTRY_SWITCH_CODES && f.code !in MAGICBOX_HIDDEN_FIELD_CODES
                    group == ModelGroup.ORCHARD -> f.code !in ORCHARD_TEAM_FIELD_CODES
                    else -> true
                }
            }
            visibleFields.forEachIndexed { index, field ->
                // 分块（芝麻信用 C2 + 农场 0.1971）：块变了就插一个块标题行；子项（dependsOn 的）仍跟在父项下面。
                // 块表按分组取：芝麻用 SESAME_CREDIT_BLOCKS，农场用 ORCHARD_BLOCKS。
                // 不在块表里的字段（如农场第一卡的农场任务行 + 施肥行）不插标题，落进开头
                // 的无标题分区、与上一分区同属一张卡；块一变才开新卡。
                // （0.1974：ORCHARD_CARD_BREAKS 已删——无标题断卡会与上一卡贴在一起
                // “挤一起”，新布局不再用断卡，合种/助农/分享都并进有标题的卡。）
                val blocksForGroup = when (group) {
                    ModelGroup.SESAME_CREDIT -> SESAME_CREDIT_BLOCKS
                    ModelGroup.ORCHARD -> ORCHARD_BLOCKS
                    ModelGroup.SPORTS -> SPORTS_BLOCKS
                    ModelGroup.ANSWER_AI -> ANSWER_AI_BLOCKS
                    else -> null
                }
                if (blocksForGroup != null) {
                    val block = blocksForGroup[field.code]
                    if (block != null && block != currentBlock) {
                        list.add(GroupFieldsRow.Header(key = "header:block:$block", title = block))
                        currentBlock = block
                    }
                }
                val card = activeSubpage?.fieldCards?.get(field.code)
                if (card != null && card != currentCard) {
                    list.add(GroupFieldsRow.Header(key = "header:card:$card", title = card))
                    currentCard = card
                }
                val disabled = field.isDisabled(mc)
                list.add(
                    GroupFieldsRow.Field(
                        key = "field:${mc.getCode()}:${field.code}",
                        modelCode = mc.getCode(),
                        field = field,
                        disabled = disabled,
                        disabledReason = if (disabled) field.getDisabledReasonText(mc) else null,
                        first = index == 0,
                        last = index == visibleFields.lastIndex
                    )
                )
            }
        }
        list
    }

    /**
     * 弹出「执行任务」选择面板：列出分组内各模块的可执行功能单元，
     * 勾选后按选择执行；强制执行跳过当日状态标记。
     * 本进程是模块 App 的 UI 进程，没有 libxposed 类（ApplicationHook/hook.Toast/NotificationUtil 一碰
     * 就 NoClassDefFoundError），任务循环也不能压在主线程上，所以只发广播让注入进程去跑。
     * 基础与 AI答没有可执行任务单元，不显示执行图标（2026-12-22 用户定）。
     */
    val showExecIcon = group != ModelGroup.BASE && group != ModelGroup.ANSWER_AI
    var showExecSheet by remember { mutableStateOf(false) }
    val onExecute = remember {
        {
            showExecSheet = true
            Unit
        }
    }

    if (showExecSheet) {
        ExecSheetDialog(
            group = group,
            // 二级页里只列本业务的执行单元；一级页列全部分组单元
            unitKeys = activeSubpage?.unitKeys,
            onDismiss = { showExecSheet = false }
        )
    }

    // 搜索框默认收起：顶栏放大镜图标点一下才显示；再点或点叉收起并清空（C4，照目录页模式）。
    // 从二级页搜索结果跳进来时（initialQuery 非空）默认展开，进页面即过滤。
    var showSearch by remember { mutableStateOf(!initialQuery.isNullOrBlank()) }
    var searchQuery by remember { mutableStateOf(initialQuery ?: "") }

    Scaffold(
        topBar = {
            LogTopBar(
                title = when {
                    isOrchardTeamSubpage -> ORCHARD_TEAM_TITLE
                    // 确认稿顶栏是「体育乐游记 · 魔盒」；入口行仍叫体育游乐记（mod 一直的叫法）
                    activeSubpage?.id == "sports" -> "体育乐游记 · 魔盒"
                    activeSubpage != null -> activeSubpage.title
                    else -> group.getName()
                },
                onBack = { activity.saveAndFinish() },
                onExecute = if (showExecIcon) onExecute else null,
                actions = {
                    // 体育专用页面搜索没意义，藏搜索、留执行（已知差异，见第二批对照表）
                    if (activeSubpage?.id != "sports") {
                        IconButton(onClick = {
                            showSearch = !showSearch
                            if (!showSearch) searchQuery = ""
                        }) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "搜索",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        // 按分区（Header）归组：一个分组 = 一张 CardColumn（四角 16dp 圆角、行无缝），
        // 与一级页「一张卡里排多行」完全一致；行作为 Card 的子项，背景/裁剪/按压观感都由它负责。
        // 注意：必须在这里算（@Composable 上下文），不能放进 LazyColumn 的 content lambda
        var friendTab by remember { mutableStateOf(0) }
        val friendTabCodes = listOf(
            setOf("addEnable","sourceGroup","groupList","sourceFish","sourcePvp","sourcePk","sourceOther","greetingTemplates","startHour","intervalMaxMin","dailyLimit","failPauseMin","maxFailPerDay","filterNoAvatar","filterNotRealName","filterProtected","filterNoGender","targetGender","minForestEnergy","sourcePhoneSearch","sourceContacts","contactsStats","contactsSearchOnly","contactsCommonOnly","contactPrefixEnabled","contactPrefix","contactsImport","contactsGenerate","contactsClear","clearAddInterval"),
            setOf("cleanupEnable","dryRun","shieldEnable","shieldHours","weekEnable","weekEnergy","avgEnable","avgEnergy","totalEnable","totalEnergy","maxPerDay","keepMin","retryIntervalMin","retryCount","forceCleanup","whiteList","viewPendingList"),
            emptySet()
        )
        val sections = remember(rows, searchQuery, friendTab) {
                val query = searchQuery.trim()
                val list = ArrayList<Pair<String?, MutableList<GroupFieldsRow.Field>>>()
                var title: String? = null
                var fields = ArrayList<GroupFieldsRow.Field>()
                rows.forEach { row ->
                    when (row) {
                        is GroupFieldsRow.Header -> {
                            if (fields.isNotEmpty()) list.add(title to fields)
                            title = row.title
                            fields = ArrayList()
                        }
                        is GroupFieldsRow.Field -> {
                            if ((group != ModelGroup.FRIEND || row.field.code in friendTabCodes[friendTab] || row.field.code == "enable") && (query.isBlank() || fieldMatchesSearch(query, row.field))) {
                                fields.add(row)
                            }
                        }
                    }
                }
                if (fields.isNotEmpty()) list.add(title to fields)
            list
        }
        // 从二级页搜索结果跳进来：定位到目标字段并高亮闪一下（完整页不过滤，关联设置都在）。
        // 目标行的 key 由（模块编码，字段编码）确定；字段被依赖隐藏或不在本二级页时找不到，
        // 不滚动不闪，只打开完整页（兜底）。
        val targetKey = remember(rows, scrollToField, scrollToModel) {
            if (scrollToField == null) null
            else rows.filterIsInstance<GroupFieldsRow.Field>().firstOrNull {
                it.field.code == scrollToField && (scrollToModel == null || it.modelCode == scrollToModel)
            }?.key
        }
        var highlightKey by remember { mutableStateOf(targetKey) }
        val listState = rememberLazyListState()
        // LazyColumn 的分区是一个整体 item，只能滚动到目标所在的分区（不能精确到行内偏移）；
        // 目标行进入视口后由它自己的 bringIntoViewRequester 精确定位并闪一下。
        // 分区很小时（常见情况）这一步就直接把目标行带进视口；分区很大（如森林 77 行）时
        // 目标行可能仍在屏外，高亮保持待命，用户往下翻到它时再闪（见 GroupFieldRow）。
        LaunchedEffect(targetKey) {
            if (targetKey != null) {
                val sectionIndex = sections.indexOfFirst { (_, fields) -> fields.any { it.key == targetKey } }
                if (sectionIndex >= 0) {
                    listState.scrollToItem(sectionIndex)
                }
            }
        }
        // 魔盒入口总开关查找：code → 字段（入口行上的开关用）
        val magicBoxFieldByCode = remember(group) {
            if (group != ModelGroup.MAGIC_BOX) emptyMap()
            else Model.getGroupModelConfig(group).values.flatMap { it.fields.values }.associateBy { it.code }
        }
        // 魔盒一级页的业务入口可见性：无搜索词全展示；有搜索词时标题命中、
        // 或该业务任一字段命中都展示（字段本体在一级页不渲染，靠入口兜底可达）
        val visibleSubpages = remember(group, searchQuery) {
            if (subpage != null || group != ModelGroup.MAGIC_BOX) {
                emptyList()
            } else {
                val query = searchQuery.trim()
                if (query.isBlank()) {
                    MAGICBOX_SUBPAGES
                } else {
                    val allFields = Model.getGroupModelConfig(group).values.flatMap { it.fields.values }
                    MAGICBOX_SUBPAGES.filter { sp ->
                        sp.title.contains(query, ignoreCase = true)
                            || allFields.any { f -> (f.code in sp.fieldCodes || f.code == sp.switchCode) && fieldMatchesSearch(query, f) }
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 0.1945：宿主配置变更横幅（本页改动只写内存，合并刷新直接丢弃未保存改动并重载）
            ConfigSyncBanner(activity, onMergeRefresh = {
                activity.mergeRefreshConfig()
                activity.configSyncBanner = "已同步最新"
            })
            if (activeSubpage?.id == "sports") {
                // 体育专用二级页（2026-12-19 重构第二批）：状态说明、奖品选择、邀请码、
                // 帮遛对象都不是注册字段，通用字段行凑不出来，单独排。保存和执行弹层沿用本页的，
                // 字段对象仍是 MagicBox 注册的那几个，改动只写内存、退出时落盘。
                SportsSettingsContent(activity, userId, magicBoxFieldByCode)
            } else {
            // 搜索框（C4：点顶栏放大镜才显示；点叉收起并清空。与四级页 MiuixSelectionEditActivity 一致）
            if (showSearch) {
                val searchFocusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) { searchFocusRequester.requestFocus() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = "",
                        modifier = Modifier.weight(1f).focusRequester(searchFocusRequester),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "搜索",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                Text(
                                    "×",
                                    fontSize = 16.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(end = 12.dp).clickable {
                                        searchQuery = ""
                                        showSearch = false
                                    }
                                )
                            }
                        }
                    )
                }
            }
            if (group == ModelGroup.FRIEND) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    listOf("自动加好友", "清理好友", "单向好友").forEachIndexed { i, label ->
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (friendTab == i) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceVariant)
                                .clickable { friendTab = i }.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = if (friendTab == i) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface)
                        }
                        if (i < 2) Spacer(Modifier.width(8.dp))
                    }
                }
            }
            if (group == ModelGroup.FRIEND && friendTab == 2) {
                FriendSinglePanel(activity, userId)
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                state = listState,
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (searchQuery.isNotBlank() && sections.isEmpty() && visibleSubpages.isEmpty()) {
                    item {
                        SmallTitle(text = "无匹配字段")
                    }
                }
                items(sections.size) { index ->
                    val (title, fields) = sections[index]
                    title?.let { SmallTitle(text = it) }
                    // 0.1974：无标题分区（如农场第一卡）前面没 SmallTitle 隔开，上一张
                    // 卡会直接贴上来、“挤一起”（用户 2026-12-09 14:44 照片实证）。
                    // 非首个无标题分区前补 12dp 间距；有标题的分区靠 SmallTitle 本身隔开。
                    if (title == null && index > 0) {
                        Spacer(Modifier.height(12.dp))
                    }
                    CardColumn {
                        // 自定义AI卡锚点：本卡第一个 customAI 字段行渲染整卡，其余三行不重复渲染；
                        // 搜索只命中模型名/令牌/输出上限时卡也不会丢（旧写法只认 customAIUrl 行）
                        val aiCardAnchorKey = fields.firstOrNull {
                            it.field.code in setOf("customAIUrl", "customAIModel", "customAIKey", "customAIMaxTokens")
                        }?.key
                        fields.forEachIndexed { fieldIndex, fieldRow ->
                            // 分块内各行之间加分隔线（芝麻信用 C2 + 农场 0.1971，照 XR 的做法）。
                            // Miuix 的 Card/行本身不画分隔线，这里用 HorizontalDivider，左端对齐行标题起始（16.dp）。
                            if (fieldIndex > 0 && (group == ModelGroup.SESAME_CREDIT || group == ModelGroup.ORCHARD)) {
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            }
                            key(fieldRow.key) {
                                GroupFieldRow(
                                    activity = activity,
                                    userId = userId,
                                    groupCode = groupCode,
                                    row = fieldRow,
                                    highlight = highlightKey == fieldRow.key,
                                    onHighlightConsumed = { highlightKey = null },
                                    onDependencyChanged =
                                        if (dependencyCodes.contains(fieldRow.field.code)) bumpDependency else null,
                                    renderAiCard = fieldRow.key == aiCardAnchorKey
                                )
                            }
                        }
                    }
                }
                // 魔盒一级页末尾：各业务入口（一张卡多行）。入口行 = 标题 + 摘要 + 跳转图标 + 入口开关；
                // 整行点进二级页（装该业务的全部字段），开关只拨开关、不触发进页
                if (subpage == null && group == ModelGroup.MAGIC_BOX && visibleSubpages.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        CardColumn {
                            visibleSubpages.forEachIndexed { index, sp ->
                                if (index > 0) {
                                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                                }
                                MagicBoxSubpageEntryRow(
                                    activity = activity,
                                    userId = userId,
                                    groupCode = groupCode,
                                    subpage = sp,
                                    switchField = sp.switchCode?.let { magicBoxFieldByCode[it] as? BooleanModelField }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/** 三级页搜索：字段名/编码/描述含关键字（忽略大小写），与四级页按 name/id 过滤的语义一致 */
internal fun fieldMatchesSearch(query: String, field: ModelField<*>): Boolean {
    return field.name?.contains(query, ignoreCase = true) == true
        || field.code.contains(query, ignoreCase = true)
        || field.description?.contains(query, ignoreCase = true) == true
}

/** 账号顺序行的摘要：显示账号个数与前两个账号名 */
private fun accountOrderSummary(): String {
    val accounts = AccountSwitchConfig.getAccountSwitchAccounts()
    if (accounts.isEmpty()) {
        return "暂无账号"
    }
    val names = accounts.take(2).map { it.displayName }
    val head = names.joinToString("、")
    return if (accounts.size > 2) "$head 等 ${accounts.size} 个账号" else head
}

/** 单个字段行：圆角只在一组首尾外露，视觉上仍是一张连续卡片，但每行可被独立复用/回收 */
@Composable
private fun GroupFieldRow(
    activity: MiuixGroupFieldsActivity,
    userId: String?,
    groupCode: String,
    row: GroupFieldsRow.Field,
    highlight: Boolean = false,
    onHighlightConsumed: (() -> Unit)? = null,
    onDependencyChanged: (() -> Unit)?,
    // 本行是否为自定义AI卡的锚点行（整卡只渲染一次，见调用处）
    renderAiCard: Boolean = false
) {
    // 搜索跳进来的高亮：行进入视口后精确定位（bringIntoView），背景带闪一下（先亮后淡）。
    // 行在屏外时本 effect 尚未运行，高亮保持待命；用户翻到它时再闪，不会丢。
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(highlight) {
        if (highlight) {
            bringIntoViewRequester.bringIntoView()
            pulse.animateTo(0.28f, tween(300))
            pulse.animateTo(0f, tween(1200))
            onHighlightConsumed?.invoke()
        }
    }
    // 不再自己画背景：行的容器由外层 CardColumn（= 库的 Card）统一负责，
    // 与一级页一样是「一张卡里排多行」，行的左右缩进交给行自身的 insideMargin；
    // 高亮时才在这层盖一层淡蓝底（平时 alpha 为 0，不影响外观）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
            .background(
                color = MiuixTheme.colorScheme.primary.copy(alpha = pulse.value),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        val field = row.field
        when (field.type) {
            "ACCOUNT_LIST" -> {
                // 账号顺序有专门的编辑页（上下移动 + 保存），不在通用字段渲染里处理
                ArrowPreference(
                    title = field.name ?: "",
                    summary = accountOrderSummary(),
                    onClick = {
                        activity.startActivity(Intent(activity, MiuixAccountOrderActivity::class.java))
                    }
                )
            }
            "SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE" -> {
                // 0.1891：标题下灰色小字显示当前已选条数（如黑名单「10 条」），删/加后即时变。
                // 取实时值（field.value），不在 remember 里缓存。
                val selectedCount: Int = when (field.type) {
                    "SELECT" -> (field.value as? Set<*>)?.size ?: 0
                    "SELECT_ONE" -> if ((field.value as? String).isNullOrEmpty()) 0 else 1
                    "SELECT_AND_COUNT" -> (field.value as? Map<*, *>)?.size ?: 0
                    else -> if ((field.value as? KVNode<*, *>)?.key == null) 0 else 1
                }
                val countSuffix = "（${selectedCount} 条）"
                // 权益列表行：摘要带拉库状态（库条数/更新时间/拉库中），每秒轮询状态文件；
                // 点刷新后等状态文件 done/failed 再弹完成提示，不再只发气泡没下文
                val isBenefitList = field.code == "memberPointExchangeBenefitList"
                var benefitState by remember(field.code, userId) {
                    mutableStateOf(if (isBenefitList) MemberBenefitRefreshState.readFresh(userId) else null)
                }
                var benefitClickAt by remember(field.code, userId) { mutableStateOf(0L) }
                if (isBenefitList) {
                    LaunchedEffect(field.code, userId) {
                        while (true) {
                            delay(1000)
                            val fresh = MemberBenefitRefreshState.readFresh(userId)
                            val prev = benefitState
                            benefitState = fresh
                            if (benefitClickAt > 0L && fresh != null && !fresh.isRunning
                                    && fresh.finishedAt >= benefitClickAt) {
                                benefitClickAt = 0L
                                if (fresh.isDone) {
                                    ToastUtil.show(activity, "拉库完成，共 ${fresh.total} 件，新增 ${fresh.added} 件")
                                } else if (fresh.isFailed) {
                                    ToastUtil.show(activity, "拉库失败，看日志")
                                }
                            } else if (benefitClickAt > 0L
                                    && System.currentTimeMillis() - benefitClickAt > 180_000L) {
                                benefitClickAt = 0L
                                ToastUtil.show(activity, "拉库超时，看日志（支付宝没在跑时拉不了）")
                            }
                            @Suppress("UNUSED_VARIABLE") val unusedPrev = prev
                        }
                    }
                }
                val benefitRefreshing = isBenefitList && (benefitClickAt > 0L || benefitState?.isRunning == true)
                val selectSummary = if (isBenefitList) {
                    val st = benefitState
                    when {
                        benefitRefreshing -> "已选 ${selectedCount} 条 · 拉库中…"
                        st != null && st.isDone && st.finishedAt > 0L ->
                            "已选 ${selectedCount} 条 · 库 ${st.total} 件 · " +
                                java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                                    .format(java.util.Date(st.finishedAt)) + " 更新"
                        st != null && st.isFailed -> "已选 ${selectedCount} 条 · 上次拉库失败，点刷新重试"
                        else -> "已选 ${selectedCount} 条 · 点标题后刷新图标拉库"
                    }
                } else if (field.description.isNullOrBlank()) countSuffix
                else "${field.description}$countSuffix"
                // SELECT 类不走 FieldItem：标题色块+小字同列、箭头整列居中（与字段行同一套口径）
                Box(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                OriginPreferenceRow(
                    title = field.name ?: "",
                    origin = fieldOrigin(field.code),
                    summary = selectSummary,
                    onClick = {
                        activity.startActivity(
                            Intent(activity, MiuixSelectionEditActivity::class.java).apply {
                                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, groupCode)
                                putExtra(MiuixSelectionEditActivity.EXTRA_FIELD_CODE, field.code)
                                putExtra(MiuixSelectionEditActivity.EXTRA_MODEL_CODE, row.modelCode)
                            }
                        )
                    },
                    endContent = { OriginRowArrow() }
                )
                if (isBenefitList) {
                    // 许愿池按账号分文件：读数量前绑本页账号，进页也把账号带过去
                    io.github.aw1y2z.sesame.model.task.antMember.WishPool.bindUser(userId)
                    ArrowPreference(
                        title = "积分兑换许愿池",
                        summary = "已选目标 ${io.github.aw1y2z.sesame.model.task.antMember.WishPool.size()} 件 · 每天处理一次",
                        onClick = {
                            activity.startActivity(Intent(activity, MiuixWishPoolActivity::class.java)
                                .putExtra(MiuixWishPoolActivity.EXTRA_USER_ID, userId))
                        }
                    )
                    ArrowPreference(
                        title = "会员兑换日志",
                        summary = "兑换结果与可读异常，不跨天清除",
                        onClick = {
                            activity.startActivity(Intent(activity, MiuixLogViewerActivity::class.java)
                                .putExtra(LogType.EXTRA_LOG_TYPE, LogType.MEMBEREXCHANGE.name))
                        }
                    )
                }
                }
                // 权益列表标题后刷新图标：手动拉库（只拉库不兑换），点图标不进选择页。
                // 标题字形从 16dp 起（共用行口径，有无色块一致），图标紧跟标题字宽；
                // 行顶 padding 12dp + 标题块高 28dp，36dp 图标盒顶偏移 8dp 时与标题块同中心。
                if (field.code == "memberPointExchangeBenefitList") {
                    val density = LocalDensity.current
                    val textMeasurer = rememberTextMeasurer()
                    val titleStyle = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.Medium)
                    val titleWidth = with(density) {
                        textMeasurer.measure(field.name ?: "", titleStyle).size.width.toDp()
                    }
                    IconButton(
                        onClick = {
                            if (benefitRefreshing) {
                                ToastUtil.show(activity, "拉库中，稍等")
                            } else {
                                benefitClickAt = System.currentTimeMillis()
                                // 独立 op：不被 execute 60 秒频控挤掉；宿主写状态文件回执
                                HostBridge.send(activity, "memberBenefitRefresh", userId, null, false)
                                ToastUtil.show(activity, "开始拉库，完成后提示")
                            }
                        },
                        modifier = Modifier
                            .offset(x = 16.dp + titleWidth + 6.dp, y = 8.dp)
                            .size(36.dp)
                    ) {
                        if (benefitRefreshing) {
                            SpinningRefreshIcon()
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "刷新权益列表",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                }
            }
            "UNSUPPORTED_TASKS" -> {
                // 0.1938：不支持的任务清单入口（只读页）。总数实时读文件 + 黑名单算，
                // 不在 remember 里缓存（文件很小；与上面黑名单「N 条」同款做法）。
                // 点开新页，带当前账号 userId（页面读该账号的文件）。
                ArrowPreference(
                    title = field.name ?: "",
                    summary = "共 ${UnsupportedTaskCollector.count(userId)} 项",
                    onClick = {
                        activity.startActivity(
                            Intent(activity, MiuixUnsupportedTasksActivity::class.java).apply {
                                putExtra(MiuixUnsupportedTasksActivity.EXTRA_USER_ID, userId)
                            }
                        )
                    }
                )
            }
            "ORCHARD_TEAM" -> {
                // 0.1940：合种设置入口（农场组）。摘要是当前模式（关/队长/队员），实时读，
                // 不在 remember 里缓存；点开同一 Activity 的合种设置二级页（EXTRA_SUBPAGE）。
                // 0.1947：先读一下 activity.configVersion 完成订阅——子页面改完模式回来，
                // 版本号已变，入口行重算小字；否则小字只读 ConfigV2 单例（非 Compose State），
                // 不触发重组，停在旧值。
                @Suppress("UNUSED_VARIABLE")
                val configVersionSnapshot = activity.configVersion
                ArrowPreference(
                    title = field.name ?: "",
                    summary = orchardTeamModeSummary(),
                    onClick = {
                        activity.startActivity(
                            Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
                                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, ModelGroup.ORCHARD.name)
                                putExtra(MiuixGroupFieldsActivity.EXTRA_SUBPAGE, ORCHARD_TEAM_SUBPAGE_ID)
                            }
                        )
                    }
                )
            }
            else -> {
                // 赚现金两行带当日状态摘要（签到状态/各类金币）：读宿主进程维护的统计文件，每 3 秒刷新
                val isP2eStatsRow = field.code == "gameCenterP2ESignIn" || field.code == "gameCenterP2ETask"
                var p2eStats by remember(field.code) {
                    mutableStateOf(if (isP2eStatsRow) MagicBoxP2eStats.readFresh() else null)
                }
                if (isP2eStatsRow) {
                    LaunchedEffect(field.code) {
                        while (true) {
                            delay(3000)
                            p2eStats = MagicBoxP2eStats.readFresh()
                        }
                    }
                }
                val statsSummary = p2eStats?.takeIf { it.isToday }?.let { stats ->
                    when (field.code) {
                        "gameCenterP2ESignIn" ->
                            if (stats.signInDone) "今日已签到 · 获得 ${stats.signInCoins} 金币" else "今日未签到"
                        "gameCenterP2ETask" ->
                            "今日任务领奖 ${stats.taskCoins} 金币 · 游戏领奖 ${stats.gameCoins} 金币"
                        else -> null
                    }
                }
                // 芝麻树自动兑换行带动态摘要（开关开时才显示）：树进度 + 已选商品 + 缺货策略，读统计文件，每 3 秒刷新
                val isSesameTreeAutoExchangeRow = field.code == "sesameTreeAutoExchange"
                var treeSummary by remember(field.code) {
                    mutableStateOf(if (isSesameTreeAutoExchangeRow) sesameTreeAutoExchangeSummary() else null)
                }
                if (isSesameTreeAutoExchangeRow) {
                    LaunchedEffect(field.code) {
                        while (true) {
                            delay(3000)
                            treeSummary = sesameTreeAutoExchangeSummary()
                        }
                    }
                }
                // 0.1956：活动肥料开关带当日得肥摘要（500/1000 已合并为一个开关，合计显示），读统计文件，每 3 秒刷新
                val isFertilizerStatsRow = field.code == "activityFertilizer"
                var fertilizerSummary by remember(field.code) {
                    mutableStateOf(if (isFertilizerStatsRow) fertilizerStatsSummary(userId, field.code) else null)
                }
                if (isFertilizerStatsRow) {
                    LaunchedEffect(field.code) {
                        while (true) {
                            delay(3000)
                            fertilizerSummary = fertilizerStatsSummary(userId, field.code)
                        }
                    }
                }
                if (renderAiCard) {
                    AiCustomCard(userId)
                } else if (field.code in setOf("customAIUrl", "customAIModel", "customAIKey", "customAIMaxTokens")) {
                    // 已并入自定义AI卡，不重复渲染
                } else if (field.code == "enableAnswerBank") {
                    AnswerBankCard()
                } else
                // 只写内存，落盘统一在 saveAndFinish() / onBackPressed() 完成
                FieldItem(
                    field = field,
                    onFieldChanged = onDependencyChanged,
                    onGlobalChanged = { activity.globalChanged = true },
                    jumpUrl = FIELD_JUMP_URLS[field.code],
                    summaryOverride = statsSummary ?: treeSummary ?: fertilizerSummary
                        ?: if (field.code == "wishCamp") wishCampPrizeSummary(userId) else null,
                    disabled = row.disabled,
                    disabledReason = row.disabledReason,
                    // 0.1945：宿主配置变更版本号（Boolean 开关缓存跟它走）
                    configVersion = activity.configVersion
                )
            }
        }
    }
}



/**
 * 「执行任务」选择面板：底部圆角弹窗，列出分组内各模块的可执行功能单元。
 * 勾选后「确定」按选择执行；「强制执行」跳过当日状态标记；两者均经广播交注入进程执行。
 */
@Composable
private fun ExecSheetDialog(group: ModelGroup, unitKeys: Set<String>? = null, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current

    // 分组内所有模块的功能单元（模块未覆盖 getExecUnits 时为整模块一行）
    // 注：getModelArray 是 Lombok 生成的，Kotlin 看不见，改走手写的 getModelList
    // unitKeys 非空时只保留这些单元（魔盒二级页只执行本业务）
    val units = remember(group, unitKeys) {
        Model.getModelList().filterIsInstance<ModelTask>()
            .filter { it.getType() == io.github.aw1y2z.sesame.data.ModelType.TASK && it.getGroup() == group }
            .flatMap { it.getExecUnits() }
            .filter { unitKeys == null || it.key in unitKeys }
    }
    var selected by remember(group) { mutableStateOf(setOf<String>()) }
    var showJumpDialog by remember(group) { mutableStateOf(false) }
    var query by remember(group) { mutableStateOf("") }

    val filtered = remember(selected, query) {
        if (query.isBlank()) units else units.filter {
            it.title.contains(query, true) || it.desc.contains(query, true)
        }
    }
    val allSelected = selected.size == units.size && units.isNotEmpty()
    val hasSelection = selected.isNotEmpty()

    fun sendBroadcast(force: Boolean) {
        if (!hasSelection) return
        // 只插件未激活时提示不发请求；强制执行忽略总开关（2026-12-15 定稿），普通执行仍受总开关约束
        if (ViewAppInfo.getRunType() != RunType.MODEL) {
            ToastUtil.show(context, "插件未激活，先在 LSPosed 启用并打开支付宝")
            return
        }
        val masterOn = (Model.getGroupModelConfig(ModelGroup.BASE)["BaseModel"]
            ?.getModelField("enable") as? BooleanModelField)?.value
        if (!force && masterOn != true) {
            ToastUtil.show(context, "总开关已关闭，先打开启用模块")
            return
        }
        try {
            // 经 HostBridge 受控通道发送（带配对令牌），units/force 由宿主侧写入 ExecContext
            val sent = HostBridge.sendExecuteSelection(
                context, group.getCode(), selected.joinToString(","), force)
            if (sent) {
                ToastUtil.show(context,
                    "${if (force) "强制执行" else "执行"}请求已发出：${group.getName()}（${selected.size} 项）")
                if (force) showJumpDialog = true else onDismiss()
            } else {
                ToastUtil.show(context, "未发出：未与支付宝配对，先打开支付宝再试")
            }
        } catch (th: Throwable) {
            Log.printStackTrace(th)
            ToastUtil.show(context, "执行失败: ${th.message}")
        }
    }

    if (showJumpDialog) {
        val logType = when (group.getCode()) {
            "FOREST" -> LogType.FOREST
            "FARM" -> LogType.FARM
            "GOLDENBEANS" -> LogType.GOLDENBEANS
            "MAGIC_BOX" -> LogType.MAGICBOX
            "MEMBER" -> LogType.MEMBEREXCHANGE
            else -> LogType.RUNTIME
        }
        Dialog(onDismissRequest = { showJumpDialog = false; onDismiss() }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(24.dp))
                    .padding(20.dp)
            ) {
                Text("强制执行已发出", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                Text("是否跳转到${logType.displayName}页查看？",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth()) {
                    TextButton(text = "留在当前页", modifier = Modifier.weight(1f),
                        onClick = { showJumpDialog = false; onDismiss() })
                    Spacer(Modifier.width(10.dp))
                    TextButton(text = "跳转日志", modifier = Modifier.weight(1f),
                        onClick = {
                            showJumpDialog = false
                            context.startActivity(Intent(context, MiuixLogViewerActivity::class.java)
                                .putExtra(LogType.EXTRA_LOG_TYPE, logType.name))
                            onDismiss()
                        })
                }
            }
        }
        return
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .padding(20.dp)
        ) {
            Text(
                "执行任务",
                color = MiuixTheme.colorScheme.onBackground,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "",
                    modifier = Modifier.weight(1f),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "搜索",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "${selected.size}/${units.size}",
                    color = MiuixTheme.colorScheme.onBackground,
                    fontSize = 15.sp
                )
                Spacer(Modifier.width(10.dp))
                // 全选/全不选切换圆点
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (allSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        .border(2.dp, MiuixTheme.colorScheme.primary, CircleShape)
                        .clickable {
                            selected = if (allSelected) setOf() else units.map { it.key }.toSet()
                        }
                )
            }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                filtered.forEach { unit ->
                    val checked = selected.contains(unit.key)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (checked) selected - unit.key else selected + unit.key
                            }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(unit.title, color = MiuixTheme.colorScheme.onBackground, fontSize = 16.sp)
                            if (unit.desc.isNotEmpty()) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    unit.desc,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (checked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                .border(2.dp, MiuixTheme.colorScheme.primary, CircleShape)
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        "无可执行任务",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                TextButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                TextButton(
                    text = "强制执行",
                    onClick = {
                        if (hasSelection) sendBroadcast(force = true)
                        else ToastUtil.show(context, "请先选择要执行的任务")
                    },
                    modifier = Modifier.weight(1f).alpha(if (hasSelection) 1f else 0.4f)
                )
                Spacer(Modifier.width(10.dp))
                TextButton(
                    text = "确定",
                    onClick = {
                        if (hasSelection) sendBroadcast(force = false)
                        else ToastUtil.show(context, "请先选择要执行的任务")
                    },
                    modifier = Modifier.weight(1f).alpha(if (hasSelection) 1f else 0.4f)
                )
            }
        }
    }
}


/** 拉库中旋转的刷新图标 */
@Composable
private fun SpinningRefreshIcon() {
    val transition = rememberInfiniteTransition(label = "benefitRefreshSpin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "benefitRefreshAngle"
    )
    Icon(
        imageVector = Icons.Filled.Refresh,
        contentDescription = "拉库中",
        tint = MiuixTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp).rotate(angle)
    )
}
