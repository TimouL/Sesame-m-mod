package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import io.github.aw1y2z.sesame.ui.HostBridge
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.aw1y2z.sesame.data.ConfigPreload
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.GlobalConfigField
import io.github.aw1y2z.sesame.data.Model
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.data.ModelGroup
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.EmptyModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectOneModelField
import io.github.aw1y2z.sesame.entity.IdAndName
import io.github.aw1y2z.sesame.entity.KVNode
import io.github.aw1y2z.sesame.model.task.callapp.CallAppLinkResolver
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.JsonUtil
import io.github.aw1y2z.sesame.util.Log
import io.github.aw1y2z.sesame.util.StringUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixSettingsActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
    }

    private var userId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        Model.initAllModel()
        ConfigPreload.prepare(userId)
        setAppContent {
            SettingsContent(this, userId)
        }
    }

    override fun onBackPressed() {
        save()
        super.onBackPressed()
    }

    /** 顶部返回按钮与系统返回统一入口：先保存再退出（与三级/四级保持一致）。 */
    fun saveAndFinish() {
        save()
        finish()
    }

    /**
     * 统一落盘入口（二级/三级/四级同款）：无改动直接短路，有改动走 force=true，
     * 免掉 save() 内部的全量序列化比较。
     * <p>写盘失败必须出声，否则改动无声消失。
     */
    fun save() {
        if (!ConfigV2.hasFieldChanges()) return
        if (ConfigV2.save(userId, true)) {
            ToastUtil.show(this, "保存成功！")
            sendRestartIfNeeded()
        } else {
            ToastUtil.show(this, "保存失败，改动未落盘")
        }
    }

    private fun sendRestartIfNeeded() {
        if (!StringUtil.isEmpty(userId)) {
            HostBridge.send(this, "restart", userId, null, false)
        }
    }

    /** 打开搜索命中：选择型进四级编辑页，其余进三级页并把字段名当搜索词带过去 */
    internal fun openFieldHit(hit: FieldHit) {
        if (hit.field.type in SELECTION_FIELD_TYPES) {
            startActivity(
                Intent(this, MiuixSelectionEditActivity::class.java).apply {
                    putExtra(MiuixSelectionEditActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixSelectionEditActivity.EXTRA_GROUP_CODE, hit.groupCode)
                    putExtra(MiuixSelectionEditActivity.EXTRA_FIELD_CODE, hit.field.code)
                    putExtra(MiuixSelectionEditActivity.EXTRA_MODEL_CODE, hit.modelCode)
                }
            )
        } else {
            startActivity(
                Intent(this, MiuixGroupFieldsActivity::class.java).apply {
                    putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, hit.groupCode)
                    putExtra(MiuixGroupFieldsActivity.EXTRA_SEARCH_QUERY, hit.field.name ?: hit.field.code)
                }
            )
        }
    }
}

@Composable
fun SettingsContent(activity: MiuixSettingsActivity, userId: String?) {
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) {
            val file = ConfigPreload.getConfigFile(userId)
            try {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    file.inputStream().use { it.copyTo(os) }
                }
                ToastUtil.show(context, "导出成功！")
            } catch (e: Exception) {
                ToastUtil.show(context, "导出失败！")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val file = ConfigPreload.getConfigFile(userId)
            try {
                val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
                // 必须是合法的 config_v2（顶层含 modelFieldsMap）：只验 JSON 语法挡不住误选其它 JSON
                if (text.isNullOrBlank()) throw IllegalArgumentException("empty config")
                val node = JsonUtil.toNode(text) as? com.fasterxml.jackson.databind.JsonNode
                if (node?.has("modelFieldsMap") != true) throw IllegalArgumentException("not a config_v2 json")
                // 覆盖前先备份现有配置：即时快照与每日滚动备份各自独立
                FileUtil.backupConfigV2BeforeWrite(userId ?: "")
                FileUtil.backupConfigV2WithRolling(if (StringUtil.isEmpty(userId)) "默认" else userId!!)
                if (!FileUtil.write2File(text, file)) throw IllegalStateException("write config failed")
                if (!StringUtil.isEmpty(userId)) {
                    HostBridge.send(context, "restart", userId, null, false)
                }
                Model.initAllModel()
                ConfigPreload.prepare(userId)
                ToastUtil.show(context, "导入成功！")
            } catch (e: Exception) {
                ToastUtil.show(context, "导入失败！")
            }
        }
    }

    // ============ 二级:分组目录 ============
    Scaffold(
        topBar = {
            LogTopBar(
                title = "配置设置",
                onBack = { activity.saveAndFinish() },
                onImport = { importLauncher.launch("*/*") },
                onExport = { exportLauncher.launch("[" + (userId ?: "默认") + "]-config_v2.json") },
                onClear = { showDeleteDialog = true }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        // 全局字段搜索：搜到任意分组下的配置项，直接跳到可编辑处，
        // 免去「进分组→进三级页→再搜一次」的来回切换（如清理各模块黑名单）
        var searchQuery by remember { mutableStateOf("") }
        val query = searchQuery.trim()
        // 命中项连同归属一起攒好，用于结果行显示与跳转
        val hits = remember(query) {
            if (query.isEmpty()) emptyList() else buildFieldHits(query)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 搜索框：与三级/四级页同款
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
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

            if (query.isNotEmpty()) {
                // ============ 搜索结果 ============
                if (hits.isEmpty()) {
                    SmallTitle(text = "无匹配字段")
                } else {
                    // 标题里已是「分组 | 字段名」，summary 再给模型名，两者合起来足以区分同名字段
                    CardColumn {
                        hits.forEach { hit ->
                            ArrowPreference(
                                title = hit.field.name ?: hit.field.code,
                                summary = hit.modelName,
                                onClick = { activity.openFieldHit(hit) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                // ============ 配置分组目录 ============
                CardColumn {
                    ModelGroup.values().forEach { g ->
                        if (Model.getGroupModelConfig(g).isNotEmpty()) {
                            val jumpUrl = GROUP_JUMP_URLS[g]
                            val dynamicSceneCode = CallAppLinkResolver.SCENE_CODES_BY_GROUP[g]
                            // 总开关搬到入口行：取组里各模块的 enable 字段（与页内最上面那行同一个字段），
                            // 拨动只改它自己的值，绝不碰其它字段；单模块组一个开关。
                            // PROTECT 例外：只放一个分组总开关（protectGroupEnable），不放两个模块开关；
                            // 分组开关只是一道门，绝不改模块自己的 enable 值。
                            val groupSwitchField = if (g == ModelGroup.PROTECT) {
                                (Model.getGroupModelConfig(g)["ProtectEcology"]?.getModelField("protectGroupEnable") as? BooleanModelField)
                                    ?.let { "ProtectEcology" to it }
                            } else {
                                null
                            }
                            val enableFields = if (groupSwitchField != null) {
                                emptyList()
                            } else {
                                Model.getGroupModelConfig(g).values.mapNotNull { mc ->
                                    (mc.getModelField("enable") as? BooleanModelField)?.let { mc to it }
                                }
                            }
                            ArrowPreference(
                                title = g.getName(),
                                endActions = {
                                    if (jumpUrl != null) {
                                        JumpToAlipayIcon(context, jumpUrl)
                                    } else if (dynamicSceneCode != null) {
                                        DynamicJumpToAlipayIcon(context, userId, g)
                                    }
                                    groupSwitchField?.let { (modelCode, groupField) ->
                                        GroupEnableSwitch(
                                            modelCode = modelCode,
                                            modelName = null,
                                            showLabel = false,
                                            field = groupField
                                        )
                                    }
                                    enableFields.forEach { (mc, enableField) ->
                                        GroupEnableSwitch(
                                            modelCode = mc.getCode(),
                                            modelName = mc.name,
                                            showLabel = enableFields.size > 1,
                                            field = enableField
                                        )
                                    }
                                },
                                onClick = {
                                    activity.startActivity(
                                        Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
                                            putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                            putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, g.name)
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (showDeleteDialog) {
                ConfirmDialog(
                    title = "警告",
                    text = "确认删除该配置？",
                    onConfirm = {
                        showDeleteDialog = false
                        if (ConfigPreload.getConfigFile(userId).let { io.github.aw1y2z.sesame.util.FileUtil.deleteFile(it) }) {
                            ToastUtil.show(context, "配置删除成功")
                        }
                        activity.finish()
                    },
                    onDismiss = { showDeleteDialog = false }
                )
            }
        }
    }

}

/** 可在四级页编辑的字段类型（与三级页的分派保持一致） */
private val SELECTION_FIELD_TYPES = setOf("SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE")

/**
 * 分组 → 支付宝跳转链接（分组目录行内的跳转图标用，值为完整的 alipays scheme）。
 * 森林/庄园/运动来自公开的支付宝 scheme 列表；
 * 没有明确对应页面、或链接未核实的分组不登记，行内不显示跳转图标。
 * 无静态链接但有 sceneCode 的分组走动态解析（见 CallAppLinkResolver.SCENE_CODES_BY_GROUP），
 * 点图标时经受控通道让宿主现查现跳。
 * 综合型分组（如魔盒）不在分组行挂跳转——它里面装着多个具体功能，
 * 跳转挂到功能字段行上（见 FIELD_JUMP_URLS）。
 */
private val GROUP_JUMP_URLS: Map<ModelGroup, String> = mapOf(
    ModelGroup.FOREST to "alipays://platformapi/startapp?appId=60000002", // 蚂蚁森林
    ModelGroup.PROTECT to "alipays://platformapi/startapp?appId=60000002", // 保护地入口在蚂蚁森林内
    ModelGroup.FARM to "alipays://platformapi/startapp?appId=66666674", // 蚂蚁庄园
    ModelGroup.SPORTS to "alipays://platformapi/startapp?appId=20000869", // 支付宝运动
)

/**
 * 字段编码 → 支付宝跳转链接（功能字段行内的跳转图标用）。
 * 赚现金是游戏中心里的 H5 子页：链接为服务器首页数据自带的 jumpUrl（2026-11-28 抓包实证，
 * tab=p2e 直达赚现金页，而不是游戏中心首页）。
 */
internal val FIELD_JUMP_URLS: Map<String, String> = mapOf(
    "gameCenterP2ESignIn" to "alipays://platformapi/startapp?appId=2021003125685383&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206617%2Findex.html%3FcaprMode%3Dsync%26fullPlayToEarn%3Dtrue%26tab%3Dp2e&chInfo=yxzx_mc_xiutxz04&startMultApp=NO",
    "gameCenterP2ETask" to "alipays://platformapi/startapp?appId=2021003125685383&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206617%2Findex.html%3FcaprMode%3Dsync%26fullPlayToEarn%3Dtrue%26tab%3Dp2e&chInfo=yxzx_mc_xiutxz04&startMultApp=NO",
)

/** 用 scheme 打开支付宝内的页面（模块 App 进程直接发 Intent，支付宝未装/被拦时提示） */
internal fun openAlipayApp(context: android.content.Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (t: Throwable) {
        ToastUtil.show(context, "无法打开支付宝")
    }
}

/** 跳转图标按钮（分组行与字段行共用）：点击直达支付宝对应页面，不触发行本身的点击 */
@Composable
internal fun JumpToAlipayIcon(context: android.content.Context, url: String) {
    Box(
        modifier = Modifier.size(36.dp).clickable { openAlipayApp(context, url) },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.OpenInNew,
            contentDescription = "在支付宝中打开",
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.size(19.dp)
        )
    }
}

/**
 * 动态跳转图标按钮（无静态链接的分组用）：点一下经受控通道（resolveJumpLink）让宿主现查现跳。
 * 设置页跑在模块 App 进程，RPC 桥只在支付宝宿主进程里，所以这里不直接调解析器；
 * 解析成功宿主直接打开链接，失败时宿主侧记日志并弹气泡「未找到跳转链接」。
 */
@Composable
internal fun DynamicJumpToAlipayIcon(context: android.content.Context, userId: String?, group: ModelGroup) {
    Box(
        modifier = Modifier.size(36.dp).clickable {
            if (userId.isNullOrEmpty()) {
                ToastUtil.show(context, "请先选择账号")
            } else {
                HostBridge.send(context, "resolveJumpLink", userId, group.name, false)
            }
        },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.OpenInNew,
            contentDescription = "在支付宝中打开",
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.size(19.dp)
        )
    }
}

/**
 * 分组目录入口行的总开关：绑模块的 enable 字段（与原来页内最上面那行同一个字段、同一个值），
 * PROTECT 例外绑的是分组总开关（protectGroupEnable）。
 * <p>点开关只开关：开关自身消费触摸，不触发行的进页点击（与 endActions 里的跳转图标同款）；
 * 拨动只调 setObjectValue() 写内存，落盘交给页面退出流程，与字段行一致。
 * <p>分组总开关只是一道门：拨动只改它自己的值，绝不改任何模块的 enable 值。
 *
 * <p>开关改小一号：Miuix Switch 没有尺寸参数，用 scale 缩小视觉尺寸；外层 Box 把布局占位
 * 收成缩放后的大小（44×28dp）并居中对齐，视觉与占位一致，行高不再被默认尺寸的开关撑大，
 * 开关视觉上也不再顶着行顶或行底。缩放只影响绘制，触摸仍落在开关自身的布局范围内。
 *
 * @param showLabel 多模块组才显示模块名小标签，单模块组行标题已是模块名，不重复标
 */
@Composable
private fun GroupEnableSwitch(
    modelCode: String,
    modelName: String?,
    showLabel: Boolean,
    field: BooleanModelField
) {
    // 以模块编码为 key：同组两个模块的 enable 字段编码都是 "enable"，只用字段编码区分会撞车
    var checked by remember(modelCode) { mutableStateOf(field.value as? Boolean ?: false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp)
    ) {
        if (showLabel) {
            Text(
                text = modelName ?: "",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(end = 2.dp)
            )
        }
        // 开关改小一号：Miuix Switch 没有尺寸参数，用 scale(0.8f) 缩小视觉尺寸；
        // 外层 Box 把布局占位收成缩放后的大小并居中，行高不再被开关撑大，视觉上居中且不顶行顶/行底
        Box(
            modifier = Modifier.size(width = 44.dp, height = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Switch(
                checked = checked,
                onCheckedChange = {
                    checked = it
                    field.setObjectValue(it)
                },
                modifier = Modifier.scale(0.8f)
            )
        }
    }
}

/** 一条搜索命中：字段本身 + 它所属的分组与模型（跳转与展示都需要） */
internal data class FieldHit(
    val groupCode: String,
    val modelCode: String,
    val modelName: String,
    val field: ModelField<*>
)

/**
 * 在全部模块的可见字段里搜关键字。
 * <p>可见性沿用三级页判据（父字段未激活则不可见），保证搜到的字段点进去能看到。
 */
private fun buildFieldHits(query: String): List<FieldHit> {
    val result = ArrayList<FieldHit>()
    ModelGroup.values().forEach { group ->
        Model.getGroupModelConfig(group).values.forEach { modelConfig ->
            // 总开关已搬到分组目录入口行：搜索里排除 code == "enable"，否则搜到的命中点进去页里没有那一行；
            // PROTECT 例外：它俩的 enable 行已恢复显示在页里，所以可搜；
            // 分组总开关（protectGroupEnable）只在入口行渲染，搜索里一律排除。
            val visible = modelConfig.fields.values.filter {
                it.code != "protectGroupEnable" && (group == ModelGroup.PROTECT || it.code != "enable") && it.isVisible(modelConfig)
            }
            visible.forEach { field ->
                if (fieldMatchesSearch(query, field)) {
                    result.add(
                        FieldHit(
                            groupCode = group.name,
                            modelCode = modelConfig.getCode(),
                            modelName = modelConfig.name ?: "",
                            field = field
                        )
                    )
                }
            }
        }
    }
    return result
}

/**
 * 配置字段编辑项（原地展开编辑）。变更只调 setObjectValue() 写内存，落盘交给页面退出流程，
 * 否则每次拨开关、每次提交输入都要做一次全量序列化 + 写盘 + 备份检查。
 *
 * @param onGlobalChanged 全局字段（切号等）改动时的回调：这类字段的值已经即时写进公共配置文件，
 *   不走账号配置的落盘流程，页面需要单独提示"已保存"。
 * @param disabled 互斥父开关开着：整行置灰、不可操作，值保留不重置；点灰掉的行 Toast 提示原因。
 * @param disabledReason 置灰时显示的原因文案。
 */
@Composable
fun FieldItem(
    field: ModelField<*>,
    onFieldChanged: (() -> Unit)? = null,
    onGlobalChanged: (() -> Unit)? = null,
    jumpUrl: String? = null,
    summaryOverride: String? = null,
    disabled: Boolean = false,
    disabledReason: String? = null
) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().alpha(if (disabled) 0.45f else 1f)) {
            FieldItemBody(field, onFieldChanged, onGlobalChanged, jumpUrl, summaryOverride, disabled)
            // 字段说明统一在这里渲染；BOOLEAN 的说明由 SwitchPreference(summary) 承载，不重复
            val description = field.description
            if (field.type != "BOOLEAN" && !description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                )
            }
            // 置灰原因单独一行（BOOLEAN 也显示，开关自身的 summary 不承载它）
            if (disabled && !disabledReason.isNullOrBlank()) {
                Text(
                    text = disabledReason,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                )
            }
        }
        if (disabled) {
            // 盖一层透明遮罩吞掉点击，置灰行不响应任何操作；点一下 Toast 说清原因
            // （与 KeepAliveSection 的 KeepAliveSwitchRow 同款做法）
            Box(
                Modifier.matchParentSize().clickable {
                    if (!disabledReason.isNullOrBlank()) ToastUtil.show(context, disabledReason)
                }
            )
        }
    }
}

@Composable
private fun FieldItemBody(
    field: ModelField<*>,
    onFieldChanged: (() -> Unit)? = null,
    onGlobalChanged: (() -> Unit)? = null,
    jumpUrl: String? = null,
    summaryOverride: String? = null,
    // 置灰时：开关本身 enabled=false；展开类行不展开（开着的编辑器也收起），
    // 各 onClick/onCheckedChange 再守一道，防外层遮罩被将来重构拿掉后误写值。
    disabled: Boolean = false
) {
    // 用字段名唯一标识展开状态，避免 LazyColumn 复用导致错位
    val fieldKey = "${field.type}:${field.name}"
    var expanded by remember { mutableStateOf(false) }
    var expandedFieldKey by remember { mutableStateOf<String?>(null) }
    // 全局字段（切号等）值存在公共配置文件里：改动即时落盘，不进账号配置
    val globalField = field as? GlobalConfigField
    // 全局字段改动：写公共文件 + 通知页面（账号配置的落盘流程看不到这类改动）
    fun applyGlobal(value: Any?) {
        globalField?.applyGlobalValue(value)
        onGlobalChanged?.invoke()
        onFieldChanged?.invoke()
    }
    when {
        field.type == "BOOLEAN" -> {
            // 以字段编码为 key：行被复用/重排时不要沿用上一个字段的勾选状态
            var checked by remember(field.code) { mutableStateOf(field.value as? Boolean ?: false) }
            val jumpContext = LocalContext.current
            SwitchPreference(
                title = field.name ?: "",
                summary = summaryOverride ?: field.description,
                checked = checked,
                enabled = !disabled,
                endActions = {
                    if (jumpUrl != null) {
                        JumpToAlipayIcon(jumpContext, jumpUrl)
                    }
                },
                onCheckedChange = {
                    if (disabled) return@SwitchPreference
                    checked = it
                    if (globalField != null) applyGlobal(it) else field.setObjectValue(it)
                    onFieldChanged?.invoke()
                }
            )
        }

        field.type in listOf("INTEGER", "MULTIPLY_INTEGER") -> {
            val context = LocalContext.current
            val imf = field as? IntegerModelField
            val maxLimit = imf?.maxLimit
            val lowerLimit = imf?.minLimit
            val current = (field as? IntegerModelField.MultiplyIntegerModelField)?.getConfigValue()?.toInt() ?: (field.value as? Int ?: 0)
            val limitHint = when {
                lowerLimit == null && maxLimit == null -> ""
                lowerLimit != null && lowerLimit < 0 -> "（-1 表示按最大额度）"
                lowerLimit != null && maxLimit != null -> "（${lowerLimit}~${maxLimit}）"
                maxLimit != null -> "（上限 ${maxLimit}）"
                else -> "（下限 ${lowerLimit}）"
            }
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = if (limitHint.isEmpty()) current.toString() else "$current$limitHint",
                onClick = {
                    if (disabled) return@ArrowPreference
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded && !disabled) {
                var text by remember { mutableStateOf(current.toString()) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = { input ->
                            val filtered = input.filterIndexed { index, c -> c.isDigit() || (c == '-' && index == 0) }
                            text = filtered
                            val parsed = filtered.toIntOrNull()
                            val belowMin = lowerLimit != null && (parsed == null || parsed < lowerLimit)
                            val aboveMax = maxLimit != null && (parsed == null || parsed > maxLimit)
                            if (!belowMin && !aboveMax) {
                                if (globalField != null) {
                                    applyGlobal(parsed.toString())
                                } else {
                                    field.setConfigValue(parsed.toString())
                                }
                                onFieldChanged?.invoke()
                            }
                        },
                        label = "",
                    )
                }
            }
        }

        field.type in listOf("STRING", "TEXT") -> {
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = field.configValue,
                onClick = {
                    if (disabled) return@ArrowPreference
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded && !disabled) {
                var text by remember { mutableStateOf(field.configValue ?: "") }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = {
                            text = it
                            if (globalField != null) {
                                applyGlobal(it)
                            } else {
                                field.setObjectValue(it)
                            }
                            onFieldChanged?.invoke()
                        },
                        label = "",
                    )
                }
            }
        }

        field.type == "READ_TEXT" || field.type == "URL_TEXT" -> {
            ArrowPreference(title = field.name ?: "", summary = field.configValue)
        }

        field.type == "ACCOUNT_LIST" -> {
            // 账号顺序有专门的编辑页（上下移动 + 保存）
            val context = LocalContext.current
            ArrowPreference(
                title = field.name ?: "",
                summary = field.configValue,
                onClick = {
                    if (disabled) return@ArrowPreference
                    context.startActivity(Intent(context, MiuixAccountOrderActivity::class.java))
                }
            )
        }

        field.type in listOf("SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE") -> {} // 由 GroupFieldsPage 处理
        field.type == "EMPTY" -> {
            val emf = field as? EmptyModelField
            ArrowPreference(title = field.name ?: "", onClick = { if (!disabled) emf?.clickRunner?.run() })
        }

        field.type == "LIST" -> {
            val list = (field.value as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = list.joinToString(","),
                onClick = {
                    if (disabled) return@ArrowPreference
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded && !disabled) {
                var text by remember { mutableStateOf(list.joinToString("\n")) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = { input ->
                            text = input
                            val lines = input.lines().map { it.trim() }.filter { it.isNotEmpty() }
                            if (globalField != null) {
                                applyGlobal(lines)
                            } else {
                                field.setObjectValue(lines)
                            }
                            onFieldChanged?.invoke()
                        },
                        label = "",
                        singleLine = false,
                        maxLines = 8,
                    )
                }
            }
        }

        field.type == "CHOICE" -> {
            val cmf = field as? ChoiceModelField
            val choiceArray = cmf?.expandKey ?: emptyArray()
            val current = field.value as? Int ?: 0
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = choiceArray.getOrNull(current),
                onClick = {
                    if (disabled) return@ArrowPreference
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded && !disabled) {
                var sel by remember { mutableStateOf(current) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    choiceArray.forEachIndexed { index, opt ->
                        // 点选即生效（不再需要保存按钮）
                        RadioButtonPreference(
                            title = opt,
                            selected = sel == index,
                            onClick = {
                                if (disabled) return@RadioButtonPreference
                                sel = index
                                if (globalField != null) {
                                    applyGlobal(index)
                                } else {
                                    field.setObjectValue(index)
                                }
                                onFieldChanged?.invoke()
                            }
                        )
                    }
                }
            }
        }

        else -> {
            Text(text = field.name ?: "", color = MiuixTheme.colorScheme.onBackground)
        }
    }
}
