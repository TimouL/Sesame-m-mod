package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.github.aw1y2z.sesame.ui.HostBridge
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.PowerSettingsNew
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.aw1y2z.sesame.data.ConfigPreload
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.GlobalConfigField
import io.github.aw1y2z.sesame.data.MagicBoxP2eStats
import kotlinx.coroutines.delay
import io.github.aw1y2z.sesame.data.Model
import io.github.aw1y2z.sesame.data.ModelConfig
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.data.ModelGroup
import io.github.aw1y2z.sesame.data.task.ExecUnit
import io.github.aw1y2z.sesame.data.task.ModelTask
import io.github.aw1y2z.sesame.keepalive.GuardService
import io.github.aw1y2z.sesame.keepalive.KeepAliveStatus
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.EmptyModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectOneModelField
import io.github.aw1y2z.sesame.util.Log
import io.github.aw1y2z.sesame.util.StringUtil
import io.github.aw1y2z.sesame.util.TimeUtil
import io.github.aw1y2z.sesame.util.ToastUtil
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
    }

    private var userId: String? = null
    internal var groupCode: String? = null
    private var initialQuery: String? = null
    private var subpage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        groupCode = intent.getStringExtra(EXTRA_GROUP_CODE)
        initialQuery = intent.getStringExtra(EXTRA_SEARCH_QUERY)
        subpage = intent.getStringExtra(EXTRA_SUBPAGE)
        setAppContent {
            groupCode?.let { code ->
                val group = ModelGroup.entries.find { it.name == code }
                if (group != null) {
                    GroupFieldsContent(activity = this, userId = userId, groupCode = code, group = group,
                            initialQuery = initialQuery, subpage = subpage)
                } else {
                    top.yukonga.miuix.kmp.basic.Text("分组不存在: $code", color = MiuixTheme.colorScheme.error)
                }
            } ?: run {
                top.yukonga.miuix.kmp.basic.Text("缺少参数", color = MiuixTheme.colorScheme.error)
            }
        }
    }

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

    data class Header(override val key: String, val title: String) : GroupFieldsRow

    data class Field(
        override val key: String,
        val modelCode: String,
        val field: ModelField<*>,
        val first: Boolean,
        val last: Boolean
    ) : GroupFieldsRow
}

/**
 * 魔盒二级页注册表：魔盒一个模块承载多个独立业务，一级页只留各业务一行入口，
 * 字段本体与手动执行单元都按业务下沉到各自二级页（执行弹层在一级页列全部、二级页只列本业务）。
 */
internal data class MagicBoxSubpage(
    val id: String,
    val title: String,
    val summary: String,
    val fieldCodes: Set<String>,
    val unitKeys: Set<String>
)

internal val MAGICBOX_SUBPAGES = listOf(
    MagicBoxSubpage(
        "p2e", "游戏中心赚现金", "签到 · 浏览任务 · 游戏时长 · 里程碑",
        setOf("gameCenterP2ESignIn", "gameCenterP2ETask", "gameCenterP2EGameBrowse", "gameCenterP2EMilestone", "AutoMagicBoxP2eTaskList", "MagicBoxP2eTaskList"),
        setOf("gameCenterP2ESignIn", "gameCenterP2ETask")
    ),
    MagicBoxSubpage(
        "chongya", "冲鸭攒话费", "签到",
        setOf("chongyaSignIn"),
        setOf("chongyaSignIn")
    ),
    MagicBoxSubpage(
        "wanzhuan", "玩赚支付宝", "签到 · 抽卡 · 浏览任务",
        setOf("wanzhuanSignIn", "wanzhuanTask", "AutoWanzhuanTaskList", "WanzhuanTaskList"),
        setOf("wanzhuanSignIn", "wanzhuanTask")
    )
)

internal fun magicBoxSubpage(id: String?): MagicBoxSubpage? = MAGICBOX_SUBPAGES.find { it.id == id }

/** 全部二级页字段：一级页渲染时整体排除 */
internal val MAGICBOX_ALL_FIELD_CODES: Set<String> = MAGICBOX_SUBPAGES.flatMap { it.fieldCodes }.toSet()

@Composable
fun GroupFieldsContent(activity: MiuixGroupFieldsActivity, userId: String?, groupCode: String, group: ModelGroup,
                       initialQuery: String? = null, subpage: String? = null) {
    // 魔盒二级页（按业务拆分）；非魔盒分组或一级页为 null
    val activeSubpage = magicBoxSubpage(subpage)
    // 父字段开关/选项变化后，依赖其显示的子字段需重新计算可见性，
    // 用 depVersion 作为 remember 键触发扁平行列表重建。
    var depVersion by remember { mutableStateOf(0) }
    // 固定一份实例：每次重组都换新 lambda 会让子项无法跳过重组
    val bumpDependency: () -> Unit = remember { { depVersion++ } }
    // 只有「被其他字段依赖」的父字段变动才可能改变可见性。其余字段（如普通文本框）
    // 每次输入都重建整份扁平行，77 字段的组里就表现为「输入框打一个字就消失」。
    val dependencyCodes = remember(group) {
        Model.getGroupModelConfig(group).values
            .flatMap { it.fields.values }
            .mapNotNull { it.dependsOn?.takeIf { code -> code.isNotEmpty() } }
            .toSet()
    }
    // 字段对象由 ConfigV2 单例持有，引用稳定；仅当分组或依赖版本变化时才重建。
    val rows = remember(group, depVersion) {
        val list = ArrayList<GroupFieldsRow>()
        val modelConfigs = Model.getGroupModelConfig(group).values.filter { it.fields.isNotEmpty() }
        // 分组独立后单模型组的小节标题与顶栏组名重复；多模型组才需要标题区分
        val showHeader = modelConfigs.size > 1
        modelConfigs.forEach { mc ->
            val fields = mc.fields.values.toList()
            if (showHeader) {
                list.add(GroupFieldsRow.Header(key = "header:${mc.getCode()}", title = mc.name ?: ""))
            }
            // 过滤：依赖父字段但父未激活的子字段
            // 魔盒字段分流：二级页只留本业务字段；魔盒一级页隐藏全部业务字段（只留各业务入口行）
            // 保活字段分流：全部由保活分区自定义渲染（状态卡 + 开关 + 权限行），通用行里不留
            val visibleFields = fields.filter { f ->
                f.isVisible(mc)
            }.filter { f ->
                when {
                    activeSubpage != null -> f.code in activeSubpage.fieldCodes
                    group == ModelGroup.MAGIC_BOX -> f.code !in MAGICBOX_ALL_FIELD_CODES
                    group == ModelGroup.KEEP_ALIVE -> false
                    else -> true
                }
            }
            visibleFields.forEachIndexed { index, field ->
                list.add(
                    GroupFieldsRow.Field(
                        key = "field:${mc.getCode()}:${field.code}",
                        modelCode = mc.getCode(),
                        field = field,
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
     * BASE 分组由注入侧解释为"执行全部任务"。
     */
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

    Scaffold(
        topBar = {
            LogTopBar(
                title = activeSubpage?.title ?: group.getName(),
                onBack = { activity.saveAndFinish() },
                onExecute = onExecute
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        // 搜索框：与四级页一致，按字段名/编码/描述过滤，并隐藏无匹配的分区
        // 带 initialQuery 进来时（二级页搜索结果跳转）直接以它为初始值，进页面即过滤
        var searchQuery by remember { mutableStateOf(initialQuery ?: "") }
        // 按分区（Header）归组：一个分组 = 一张 CardColumn（四角 16dp 圆角、行无缝），
        // 与一级页「一张卡里排多行」完全一致；行作为 Card 的子项，背景/裁剪/按压观感都由它负责。
        // 注意：必须在这里算（@Composable 上下文），不能放进 LazyColumn 的 content lambda
        val sections = remember(rows, searchQuery) {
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
                            if (query.isBlank() || fieldMatchesSearch(query, row.field)) {
                                fields.add(row)
                            }
                        }
                    }
                }
                if (fields.isNotEmpty()) list.add(title to fields)
            list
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
                            || allFields.any { f -> f.code in sp.fieldCodes && fieldMatchesSearch(query, f) }
                    }
                }
            }
        }
        // 保活分区可见性：无搜索词全展示；有搜索词时命中保活相关词、或任一保活字段才展示
        val keepAliveVisible = remember(group, searchQuery) {
            if (group != ModelGroup.KEEP_ALIVE) {
                false
            } else {
                val query = searchQuery.trim()
                if (query.isBlank()) {
                    true
                } else {
                    val keywords = listOf("保活", "唤醒", "无障碍", "电池", "自启动", "闹钟", "守护", "心跳", "权限")
                    keywords.any { query.contains(it, ignoreCase = true) }
                        || Model.getGroupModelConfig(group).values
                            .flatMap { it.fields.values }
                            .any { fieldMatchesSearch(query, it) }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 搜索框（与四级页 MiuixSelectionEditActivity 一致）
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
                    modifier = Modifier.weight(1f),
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
                                modifier = Modifier.padding(end = 12.dp).clickable { searchQuery = "" }
                            )
                        }
                    }
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (searchQuery.isNotBlank() && sections.isEmpty() && visibleSubpages.isEmpty() && !keepAliveVisible) {
                    item {
                        SmallTitle(text = "无匹配字段")
                    }
                }
                // 保活分区（照 XR「服务」页的结构）：状态卡 + 三个开关 + 权限行
                if (group == ModelGroup.KEEP_ALIVE && keepAliveVisible) {
                    item(key = "keepalive-section") {
                        KeepAliveSection(activity = activity)
                        Spacer(Modifier.height(12.dp))
                    }
                }
                items(sections.size) { index ->
                    val (title, fields) = sections[index]
                    title?.let { SmallTitle(text = it) }
                    CardColumn {
                        fields.forEach { fieldRow ->
                            key(fieldRow.key) {
                                GroupFieldRow(
                                    activity = activity,
                                    userId = userId,
                                    groupCode = groupCode,
                                    row = fieldRow,
                                    onDependencyChanged =
                                        if (dependencyCodes.contains(fieldRow.field.code)) bumpDependency else null
                                )
                            }
                        }
                    }
                }
                // 魔盒一级页末尾：各业务入口（一张卡多行），点开是各自的二级页（装该业务的全部字段）
                if (subpage == null && group == ModelGroup.MAGIC_BOX && visibleSubpages.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        CardColumn {
                            visibleSubpages.forEach { sp ->
                                ArrowPreference(
                                    title = sp.title,
                                    summary = sp.summary,
                                    onClick = {
                                        activity.startActivity(Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
                                            putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                            putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, groupCode)
                                            putExtra(MiuixGroupFieldsActivity.EXTRA_SUBPAGE, sp.id)
                                        })
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============ 保活分区（照 XR「服务」页的结构）============

/**
 * 保活分区：顶部状态卡 + 三个带图标的开关 + 权限行。
 * <p>只在 KEEP_ALIVE 分组页渲染。三个开关的字段本体仍是 ModelField（值走全局配置），
 * 这里只换渲染方式：前置条件不满足时开关 visibly 灰掉并写明原因，点灰掉的行跳系统设置；
 * 总开关拨动立即启停守护服务，不等下一次心跳。
 */
@Composable
private fun KeepAliveSection(activity: MiuixGroupFieldsActivity) {
    val context = LocalContext.current
    // 状态每 3 秒刷新一次（与赚现金行的统计刷新同款做法）
    var snapshot by remember { mutableStateOf(KeepAliveStatus.snapshot(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            snapshot = KeepAliveStatus.snapshot(context)
        }
    }
    val fields = remember {
        Model.getGroupModelConfig(ModelGroup.KEEP_ALIVE).values.firstOrNull()?.fields
    }
    val masterField = fields?.get("keepAlive")
    val a11yField = fields?.get("keepAliveWakeAccessibility")
    val alarmField = fields?.get("keepAliveWakeAlarm")

    var masterOn by remember { mutableStateOf(masterField?.value as? Boolean ?: true) }
    var a11yOn by remember { mutableStateOf(a11yField?.value as? Boolean ?: true) }
    var alarmOn by remember { mutableStateOf(alarmField?.value as? Boolean ?: true) }

    fun applyGlobal(field: ModelField<*>?, value: Boolean) {
        (field as? GlobalConfigField)?.applyGlobalValue(value)
        activity.globalChanged = true
    }

    fun openAccessibilitySettings() {
        try {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (t: Throwable) {
            ToastUtil.show(context, "无法打开无障碍设置")
        }
    }

    fun openExactAlarmSettings() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:" + context.packageName)
            }
            context.startActivity(intent)
        } catch (t: Throwable) {
            ToastUtil.show(context, "无法打开精确闹钟设置")
        }
    }

    fun openBatterySettings() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:" + context.packageName)
            }
            context.startActivity(intent)
        } catch (t: Throwable) {
            ToastUtil.show(context, "无法打开电池优化设置")
        }
    }

    // ---- 顶部状态卡 ----
    SmallTitle(text = "保活状态")
    CardColumn {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KeepAliveStatusRow(
                label = "守护服务",
                value = when {
                    !snapshot.masterOn -> "已关闭"
                    snapshot.guardAlive -> "运行中"
                    else -> "未运行"
                },
                valueColor = when {
                    !snapshot.masterOn -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                    snapshot.guardAlive -> MiuixTheme.colorScheme.primary
                    else -> MiuixTheme.colorScheme.error
                }
            )
            KeepAliveStatusRow(
                label = "支付宝心跳",
                value = keepAliveHeartbeatText(snapshot),
                valueColor = if (snapshot.lastAlipaySeen > 0) MiuixTheme.colorScheme.onBackground
                else MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            KeepAliveStatusRow(
                label = "当前唤醒方式",
                value = KeepAliveStatus.wakeMethodLabel(snapshot),
                valueColor = when (snapshot.effectiveWake) {
                    KeepAliveStatus.WakeMethod.ACCESSIBILITY -> MiuixTheme.colorScheme.primary
                    KeepAliveStatus.WakeMethod.ALARM -> MiuixTheme.colorScheme.onBackground
                    else -> MiuixTheme.colorScheme.error
                }
            )
        }
    }
    Text(
        text = "保活服务，请打开 smm 的自启动、电池优化无限制",
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp)
    )
    Spacer(Modifier.height(12.dp))

    // ---- 三个开关 ----
    SmallTitle(text = "唤醒方式")
    CardColumn {
        KeepAliveSwitchRow(
            icon = Icons.Filled.Refresh,
            field = masterField,
            checked = masterOn,
            enabled = true,
            summary = masterField?.description,
            onCheckedChange = {
                masterOn = it
                applyGlobal(masterField, it)
                if (it) GuardService.startGuard(context) else GuardService.stopGuard(context)
            },
            onDisabledClick = null
        )
        val a11yEnabled = snapshot.accessibilityEnabled == true
        val a11yRowEnabled = masterOn && a11yEnabled
        KeepAliveSwitchRow(
            icon = Icons.Filled.Accessibility,
            field = a11yField,
            checked = a11yOn,
            enabled = a11yRowEnabled,
            summary = when {
                !masterOn -> "需先开启保活服务"
                !a11yEnabled -> "未启用，去开启"
                else -> a11yField?.description
            },
            onCheckedChange = {
                a11yOn = it
                applyGlobal(a11yField, it)
            },
            onDisabledClick = {
                if (!masterOn) ToastUtil.show(context, "请先开启保活服务")
                else openAccessibilitySettings()
            }
        )
        KeepAliveSwitchRow(
            icon = Icons.Filled.Alarm,
            field = alarmField,
            checked = alarmOn,
            enabled = masterOn,
            summary = when {
                !masterOn -> "需先开启保活服务"
                snapshot.exactAlarmAllowed == false -> "精确闹钟未允许，已降级为非精确闹钟"
                else -> alarmField?.description
            },
            onCheckedChange = {
                alarmOn = it
                applyGlobal(alarmField, it)
            },
            onDisabledClick = {
                ToastUtil.show(context, "请先开启保活服务")
            }
        )
    }
    Spacer(Modifier.height(12.dp))

    // ---- 权限行 ----
    SmallTitle(text = "权限")
    CardColumn {
        ArrowPreference(
            title = "无障碍服务",
            summary = when (snapshot.accessibilityEnabled) {
                true -> "已启用，唤醒可走无障碍"
                false -> "未启用，去开启"
                null -> "未知，去系统设置查看"
            },
            startAction = {
                Icon(
                    imageVector = Icons.Filled.Accessibility,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp)
                )
            },
            onClick = { openAccessibilitySettings() }
        )
        ArrowPreference(
            title = "电池优化",
            summary = when (snapshot.batteryExempt) {
                true -> "已豁免"
                false -> "未豁免，去申请"
                null -> "未知，去系统设置查看"
            },
            startAction = {
                Icon(
                    imageVector = Icons.Filled.BatteryFull,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp)
                )
            },
            onClick = { openBatterySettings() }
        )
        ArrowPreference(
            title = "自启动",
            summary = "未知，需手动确认：设置 → 应用管理 → smm → 自启动",
            startAction = {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp)
                )
            },
            onClick = { ToastUtil.show(context, "设置 → 应用管理 → smm → 自启动") }
        )
        ArrowPreference(
            title = "精确闹钟",
            summary = when (snapshot.exactAlarmAllowed) {
                true -> "已允许"
                false -> "未允许，去申请"
                null -> "未知，去系统设置查看"
            },
            startAction = {
                Icon(
                    imageVector = Icons.Filled.AlarmOn,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp)
                )
            },
            onClick = { openExactAlarmSettings() }
        )
    }
}

/** 状态卡里的一行：左标题、右状态值 */
@Composable
private fun KeepAliveStatusRow(label: String, value: String, valueColor: Color) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = MiuixTheme.colorScheme.onBackground
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

/** 状态卡里的心跳行：绝对时间 + 距今多久 */
private fun keepAliveHeartbeatText(snapshot: KeepAliveStatus.Snapshot): String {
    val lastSeen = snapshot.lastAlipaySeen
    if (lastSeen <= 0) return "尚未收到"
    val minutes = ((System.currentTimeMillis() - lastSeen) / 60_000L).coerceAtLeast(0)
    val ago = if (minutes == 0L) "刚刚" else "$minutes 分钟前"
    return "${TimeUtil.getTimeStr(lastSeen)} · $ago"
}

/**
 * 保活开关行：带图标的 SwitchPreference。
 * <p>enabled=false 时库里开关本身灰掉且不响应；外面再盖一层透明可点击遮罩，
 * 点灰掉的行按 onDisabledClick 走（跳系统设置或提示），而不是静默无反应。
 */
@Composable
private fun KeepAliveSwitchRow(
    icon: ImageVector,
    field: ModelField<*>?,
    checked: Boolean,
    enabled: Boolean,
    summary: String?,
    onCheckedChange: (Boolean) -> Unit,
    onDisabledClick: (() -> Unit)?
) {
    Box(Modifier.fillMaxWidth()) {
        SwitchPreference(
            checked = checked,
            onCheckedChange = onCheckedChange,
            title = field?.name ?: "",
            summary = summary,
            startAction = {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp)
                )
            },
            enabled = enabled
        )
        if (!enabled && onDisabledClick != null) {
            Box(Modifier.matchParentSize().clickable { onDisabledClick() })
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
    onDependencyChanged: (() -> Unit)?
) {
    // 不再自己画背景：行的容器由外层 CardColumn（= 库的 Card）统一负责，
    // 与一级页一样是「一张卡里排多行」，行的左右缩进交给行自身的 insideMargin
    Column(
        modifier = Modifier.fillMaxWidth()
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
                ArrowPreference(
                    title = field.name ?: "",
                    summary = field.description,
                    onClick = {
                        activity.startActivity(
                            Intent(activity, MiuixSelectionEditActivity::class.java).apply {
                                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, groupCode)
                                putExtra(MiuixSelectionEditActivity.EXTRA_FIELD_CODE, field.code)
                                putExtra(MiuixSelectionEditActivity.EXTRA_MODEL_CODE, row.modelCode)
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
                // 只写内存，落盘统一在 saveAndFinish() / onBackPressed() 完成
                FieldItem(
                    field = field,
                    onFieldChanged = onDependencyChanged,
                    onGlobalChanged = { activity.globalChanged = true },
                    jumpUrl = FIELD_JUMP_URLS[field.code],
                    summaryOverride = statsSummary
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
        try {
            // 经 HostBridge 受控通道发送（带配对令牌），units/force 由宿主侧写入 ExecContext
            HostBridge.sendExecuteSelection(context, group.getCode(), selected.joinToString(","), force)
            ToastUtil.show(context, "已发送执行请求：${group.getName()}（${selected.size} 项）")
            onDismiss()
        } catch (th: Throwable) {
            Log.printStackTrace(th)
            ToastUtil.show(context, "执行失败: ${th.message}")
        }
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
