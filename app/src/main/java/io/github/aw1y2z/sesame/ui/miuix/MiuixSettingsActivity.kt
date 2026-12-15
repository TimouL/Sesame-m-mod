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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Agriculture
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Forest
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Waves
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.aw1y2z.sesame.data.ConfigPreload
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.GlobalConfigField
import io.github.aw1y2z.sesame.data.GroupRoundCounter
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
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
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

    /** 0.1945：实时同步用——本页对应的账号；基类 onResume 的 mtime 兜底与重载都按它找文件。 */
    override fun currentUserId(): String? = userId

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
            // 0.1945：写盘后更新 mtime 基线，否则 onResume 会把“自己刚才的保存”误判成宿主的改动
            recordConfigMtime()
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

    /**
     * 打开搜索命中：永远进完整分组页（不过滤），滚动定位到该字段并高亮闪一下。
     * 选择型字段也一样：先定位到行上，再由用户点行进编辑页，不再从搜索结果直跳编辑页——
     * 有些设置之间有关联，过滤后的页面里看不到关联项，改了也容易改错。
     * 字段属于魔盒二级页时一并带上二级页 id。
     */
    internal fun openFieldHit(hit: FieldHit) {
        startActivity(
            Intent(this, MiuixGroupFieldsActivity::class.java).apply {
                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, hit.groupCode)
                putExtra(MiuixGroupFieldsActivity.EXTRA_SCROLL_TO_FIELD, hit.field.code)
                putExtra(MiuixGroupFieldsActivity.EXTRA_SCROLL_TO_MODEL, hit.modelCode)
                MAGICBOX_SUBPAGES.find { hit.field.code in it.fieldCodes || hit.field.code == it.switchCode }?.let {
                    putExtra(MiuixGroupFieldsActivity.EXTRA_SUBPAGE, it.id)
                }
            }
        )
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
            try {
                val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
                // 必须是合法的 config_v2（顶层含 modelFieldsMap）：只验 JSON 语法挡不住误选其它 JSON
                if (text.isNullOrBlank()) throw IllegalArgumentException("empty config")
                val node = JsonUtil.toNode(text) as? com.fasterxml.jackson.databind.JsonNode
                if (node?.has("modelFieldsMap") != true) throw IllegalArgumentException("not a config_v2 json")
                // 0.1945 修补 #3：不再直接整份覆盖写盘——把导入内容读进单例再走 ConfigV2.save，
                // 让三路合并接管（宿主进程同时期的改动不会被导入整份抹掉）。
                // save() 内部自带备份（即时快照 + 每日滚动备份），不再这里单独备份。
                // 注意：导入文件里缺失的字段保持当前值（readerForUpdating 只更新已有的键）；
                // 导出的完整 config_v2 本来就含全部字段，不影响正常导入。
                JsonUtil.copyMapper().readerForUpdating(ConfigV2.INSTANCE).readValue<ConfigV2>(text)
                if (!ConfigV2.save(userId, true)) throw IllegalStateException("save config failed")
                if (!StringUtil.isEmpty(userId)) {
                    HostBridge.send(context, "restart", userId, null, false)
                }
                Model.initAllModel()
                ConfigPreload.prepare(userId)
                activity.recordConfigMtime()
                ToastUtil.show(context, "导入成功！")
            } catch (e: Exception) {
                // 读入一半失败时，单例可能已被部分改写：从磁盘重载，恢复成导入前状态
                try {
                    ConfigV2.load(userId)
                } catch (_: Exception) {
                }
                ToastUtil.show(context, "导入失败！")
            }
        }
    }

    // ============ 二级:分组目录 ============
    // 搜索框默认收起：顶栏放大镜图标（与导入/导出/删除放一块）点一下才显示；
    // 再点或点叉收起并清空。轮次计数每 3 秒刷新一次（与赚现金行同款做法）。
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var roundCounts by remember { mutableStateOf(GroupRoundCounter.getCountsForDay(userId, GroupRoundCounter.today())) }
    LaunchedEffect(userId) {
        while (true) {
            delay(3000)
            roundCounts = GroupRoundCounter.getCountsForDay(userId, GroupRoundCounter.today())
        }
    }
    Scaffold(
        topBar = {
            LogTopBar(
                title = "配置设置",
                onBack = { activity.saveAndFinish() },
                onImport = { importLauncher.launch("*/*") },
                onExport = { exportLauncher.launch("[" + (userId ?: "默认") + "]-config_v2.json") },
                onClear = { showDeleteDialog = true },
                actions = {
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
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        // 全局字段搜索：搜到任意分组下的配置项，点结果打开完整分组页并定位到该字段，
        // 免去「进分组→进三级页→再搜一次」的来回切换（如清理各模块黑名单）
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
            // 0.1945：宿主配置变更横幅（本页无 Compose 侧 dirty，合并刷新直接丢弃未保存改动并重载）
            ConfigSyncBanner(activity, onMergeRefresh = {
                activity.mergeRefreshConfig()
                activity.configSyncBanner = "已同步最新"
            })
            // 搜索框：点顶栏放大镜才显示；点叉收起并清空
            if (showSearch) {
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
                    )
                }
            }

            if (query.isNotEmpty()) {
                // ============ 搜索结果 ============
                if (hits.isEmpty()) {
                    SmallTitle(text = "无匹配字段")
                } else {
                    // 标题里已是「分组 | 字段名」，summary 再给模型名，两者合起来足以区分同名字段
                    CardColumn {
                        hits.forEach { hit ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                              Column(modifier = Modifier.fillMaxWidth()) {
                                ArrowPreference(
                                    title = hit.field.name ?: hit.field.code,
                                    summary = if (fieldOrigin(hit.field.code) != null) null else hit.modelName,
                                    onClick = { activity.openFieldHit(hit) }
                                )
                                if (fieldOrigin(hit.field.code) != null) {
                                    OriginSummaryText(hit.modelName)
                                }
                              }
                                fieldOrigin(hit.field.code)?.let { origin ->
                                    OriginTitleOverlay(
                                        origin = origin,
                                        title = hit.field.name ?: hit.field.code,
                                        hasSummary = false,
                                        endReserveDp = 16.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                // ============ 启用模块（单独一行，目录最上面）============
                // 基础行的开关容易误导（看着像基础模块的开关，其实是整个模块的总开关），
                // 单独放一行、名字就叫「启用模块」；基础行只留入口；页内「启用模块」行不动。
                val baseEnableField = Model.getGroupModelConfig(ModelGroup.BASE).values
                    .firstOrNull { it.getCode() == "BaseModel" }
                    ?.getModelField("enable") as? BooleanModelField
                if (baseEnableField != null) {
                    CardColumn {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "启用模块",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f)
                            )
                            GroupEnableSwitch(
                                modelCode = "BaseModel",
                                modelName = null,
                                showLabel = false,
                                field = baseEnableField
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // ============ 配置分组目录（两列卡片）============
                // 除启用模块行外，目录入口改两列卡片；元素布局维持当前（左侧标题、右侧跳转图标 + 开关），
                // 向右箭头去掉，点卡片进页面；跳转图标缩小到 16dp。
                // 标题 17sp、图标 22dp，同高同行；摘要在标题下面一行、从图标左边缘起、12sp，
                // 没跑过显示「今日未执行」，跑过显示「已执行x轮」；BASE（基础）不显示摘要。
                // 0.1844：所有卡片统一 58dp 高、内容垂直居中；标题行 24dp；摘要与标题行距 2dp；
                // 开关视觉缩到 28×16dp（触摸区仍是 36dp）。
                val groups = ModelGroup.values().filter { Model.getGroupModelConfig(it).isNotEmpty() }
                // 2026-12-11：魔盒分组块占整行（同「启用模块」块）：魔盒单独成行、不配对；
                // 其余分组仍两两配对，落单的补一个空位保持半宽；顺序与原来一致。
                val groupRows = ArrayList<List<ModelGroup>>()
                var pendingGroup: ModelGroup? = null
                for (g in groups) {
                    if (g == ModelGroup.MAGIC_BOX) {
                        if (pendingGroup != null) {
                            groupRows.add(listOf(pendingGroup))
                            pendingGroup = null
                        }
                        groupRows.add(listOf(g))
                    } else if (pendingGroup == null) {
                        pendingGroup = g
                    } else {
                        groupRows.add(listOf(pendingGroup, g))
                        pendingGroup = null
                    }
                }
                if (pendingGroup != null) {
                    groupRows.add(listOf(pendingGroup))
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    groupRows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { g ->
                                // 总开关搬到入口行：取组里各模块的 enable 字段（与页内最上面那行同一个字段），
                                // 拨动只改它自己的值，绝不碰其它字段；单模块组一个开关。
                                // PROTECT 例外：只放一个分组总开关（protectGroupEnable），不放两个模块开关；
                                // 分组开关只是一道门，绝不改模块自己的 enable 值。
                                // BASE 例外：开关已搬到上面单独的「启用模块」行，这里不重复放。
                                val groupSwitchField = if (g == ModelGroup.PROTECT) {
                                    (Model.getGroupModelConfig(g)["ProtectEcology"]?.getModelField("protectGroupEnable") as? BooleanModelField)
                                        ?.let { "ProtectEcology" to it }
                                } else {
                                    null
                                }
                                val enableFields = if (groupSwitchField != null || g == ModelGroup.BASE) {
                                    emptyList()
                                } else {
                                    Model.getGroupModelConfig(g).values.mapNotNull { mc ->
                                        (mc.getModelField("enable") as? BooleanModelField)
                                            ?.let { Triple(mc.getCode(), mc.name, it) }
                                    }
                                }
                                GroupDirectoryCell(
                                    group = g,
                                    context = context,
                                    userId = userId,
                                    roundCount = roundCounts[g.getCode()],
                                    jumpUrl = GROUP_JUMP_URLS[g],
                                    dynamicSceneCode = CallAppLinkResolver.SCENE_CODES_BY_GROUP[g],
                                    groupSwitchField = groupSwitchField,
                                    enableFields = enableFields,
                                    // weight 只能在 RowScope 里用：调用处在 Row 里，传进来
                                    modifier = Modifier.weight(1f),
                                    onOpenGroup = {
                                        activity.startActivity(
                                            Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
                                                putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                                putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, g.name)
                                            }
                                        )
                                    }
                                )
                            }
                            // 魔盒行是整行，不补空位；普通落单行补空位保持半宽。
                            if (row.size == 1 && row[0] != ModelGroup.MAGIC_BOX) {
                                Spacer(Modifier.weight(1f))
                            }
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

/** 可在四级页编辑的字段类型（与三级页的分派保持一致）——搜索跳转已改走定位高亮，不再直跳四级页；保留供参考 */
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
    ModelGroup.BASE to "alipays://platformapi/startapp?appId=20000067&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fs%2Fomg-mobile%2Fuid", // 基础：当前登录账号的 UID 页（XR 基础跳转同款）
    ModelGroup.FOREST to "alipays://platformapi/startapp?appId=60000002", // 蚂蚁森林
    ModelGroup.PROTECT to "alipays://platformapi/startapp?appId=60000002", // 保护地入口在蚂蚁森林内
    ModelGroup.FARM to "alipays://platformapi/startapp?appId=66666674", // 蚂蚁庄园
    ModelGroup.SPORTS to "alipays://platformapi/startapp?appId=20000869", // 支付宝运动
    ModelGroup.SESAME_CREDIT to "alipays://platformapi/startapp?appId=2021003125697844&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206742%2Findex.html%3FcaprMode%3Dsync%26panelActiveTab%3DBEHAVIOR%26chInfo%3Dch_xyshclubout__chsub_zmxysylc&startMultApp=NO", // 芝麻信用首页（XR 6005 同款）
)

/**
 * 字段编码 → 支付宝跳转链接（功能字段行内的跳转图标用）。
 * 赚现金是游戏中心里的 H5 子页：链接为服务器首页数据自带的 jumpUrl（2026-11-28 抓包实证，
 * tab=p2e 直达赚现金页，而不是游戏中心首页）。
 */
internal val FIELD_JUMP_URLS: Map<String, String> = mapOf(
    "gameCenterP2ESignIn" to "alipays://platformapi/startapp?appId=2021003125685383&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206617%2Findex.html%3FcaprMode%3Dsync%26fullPlayToEarn%3Dtrue%26tab%3Dp2e&chInfo=yxzx_mc_xiutxz04&startMultApp=NO",
    "gameCenterP2ETask" to "alipays://platformapi/startapp?appId=2021003125685383&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206617%2Findex.html%3FcaprMode%3Dsync%26fullPlayToEarn%3Dtrue%26tab%3Dp2e&chInfo=yxzx_mc_xiutxz04&startMultApp=NO",
    "collectSesame" to "alipays://platformapi/startapp?appId=2021003124661203&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206385%2Findex.html%3FcaprMode%3Dsync&adaptManufacturer=ANDROID&widgetBizScene=SMART_ZHIMA_ZML_COLLECT&widgetModelType=WIDGET_SMART_ZHIMA_ANDROID&widgetCardCode=ZML_COLLECT&sceneCode=KF_CHANGSHANG&partnerId=ch_android_widget&chInfo=ch_android_widget_smart_zhima&enableKeepAlive=NO&appInfoInBg=YES", // 芝麻粒领取（XR 6001；已去掉 XR 用户的 shareUserId 与一次性的 widgetRefreshTraceId）
    "SesameGrowthBehavior" to "alipays://platformapi/startapp?appId=2021003125697844&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206742%2Findex.html%3FcaprMode%3Dsync%26panelActiveTab%3DBEHAVIOR%26chInfo%3Dch_xyshclubout__chsub_zmxysylc&startMultApp=NO", // 攒芝麻分进度（XR 6005，芝麻信用 BEHAVIOR 页）
    "sesameTree" to "alipays://platformapi/startapp?appId=2021002135657012&page=pages%2Fscene-rent%2Findex%3Furl%3Dhttps%253A%252F%252Frender.alipay.com%252Fp%252Fyuyan%25252F180020010001269849%25252FzmTree.html%253FcaprMode%253Dsync%26chInfo%253Dch_zmzlzms__chsub_zlsy_icon", // 芝麻树（0.1851：短链换直链；https 短链在分身里走浏览器进主应用支付宝）
    "sesameTreeAutoExchange" to "alipays://platformapi/startapp?appId=2021002135657012&page=pages%2Fscene-rent%2Findex%3Furl%3Dhttps%253A%252F%252Frender.alipay.com%252Fp%252Fyuyan%25252F180020010001269849%25252FzmTree.html%253FcaprMode%253Dsync%26chInfo%253Dch_zmzlzms__chsub_zlsy_icon", // 芝麻树自动兑换（同上，芝麻树页内兑换）
    "sesameTravelogue" to "alipays://platformapi/startapp?appId=2018073060792690&page=pages%2Fsesame-dog-play-page%2Findex&ReferContainerRtStartId=", // 芝麻粒乐游记（XR 6021 同款）
    "sesameAlchemy" to "alipays://platformapi/startapp?appId=2021003124661203&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206385%2Falchemy.html%3FcaprMode%3Dsync%26activeType%3D%26templateId%3D%26chInfo%3Dch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance%26chCategory%3D%26chStrategy%3D&chInfo=ch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance&ReferContainerRtStartId=", // 芝麻炼金（XR 6008；与 goldenBeansAutoSesameExchange 同一条链接）
    "sesameAlchemySign" to "alipays://platformapi/startapp?appId=2021003124661203&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206385%2Falchemy.html%3FcaprMode%3Dsync%26activeType%3D%26templateId%3D%26chInfo%3Dch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance%26chCategory%3D%26chStrategy%3D&chInfo=ch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance&ReferContainerRtStartId=", // 炼金签到（XR 6008，同上）
    "sesameAlchemyGrainTask" to "alipays://platformapi/startapp?appId=2021003124661203&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206385%2Falchemy.html%3FcaprMode%3Dsync%26activeType%3D%26templateId%3D%26chInfo%3Dch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance%26chCategory%3D%26chStrategy%3D&chInfo=ch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance&ReferContainerRtStartId=", // 芝麻炼金任务（XR 6008，同上）
    "pointTreasureBox" to "alipays://platformapi/startapp?appId=2021003125697844&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206742%2Findex.html%3FcaprMode%3Dsync%26panelActiveTab%3DBEHAVIOR%26chInfo%3Dch_xyshclubout__chsub_zmxysylc&startMultApp=NO", // 芝麻积分宝箱（宝箱在芝麻信用页上，复用分组跳转 6005）
    "goldenBeansAutoSesameExchange" to "alipays://platformapi/startapp?appId=2021003124661203&url=https%3A%2F%2Frender.alipay.com%2Fp%2Fyuyan%2F180020010001206385%2Falchemy.html%3FcaprMode%3Dsync%26activeType%3D%26templateId%3D%26chInfo%3Dch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance%26chCategory%3D%26chStrategy%3D&chInfo=ch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance&ReferContainerRtStartId=", // 芝麻粒炼金（XR 6008；字段在金豆模块不动，只补跳转）
    // 我的快递（2026-12-11）：福利加与裹粒橙各只有一行开关，也挂跳转图标（JumpToAlipayIcon），
    // 点图标直达支付宝「我的快递」页（appId 20000754，多家公开 scheme 列表一致）；行上的开关只拨开关、不触发跳转。
    "KuaiDiFuLiJia" to "alipays://platformapi/startapp?appId=20000754",
    "parcelJourney" to "alipays://platformapi/startapp?appId=20000754",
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

/** 跳转图标按钮（分组行与字段行共用）：点击直达支付宝对应页面，不触发行本身的点击。
 * 布局只占 36×24dp（标题行随之收窄），里层可点盒子 requiredSize 顶到 36×36dp、
 * 上下各溢出 6dp，触摸区不变（与 CustomSmallSwitch 同款做法）。
 * @param iconSize 图标尺寸：字段行 19dp；目录两列卡片里 16dp（半宽格子省地方） */
@Composable
internal fun JumpToAlipayIcon(context: android.content.Context, url: String, iconSize: Dp = 19.dp) {
    Box(
        modifier = Modifier.size(width = 36.dp, height = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.requiredSize(36.dp).clickable { openAlipayApp(context, url) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.OpenInNew,
                contentDescription = "在支付宝中打开",
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * 动态跳转图标按钮（无静态链接的分组用）：点一下经受控通道（resolveJumpLink）让宿主现查现跳。
 * 设置页跑在模块 App 进程，RPC 桥只在支付宝宿主进程里，所以这里不直接调解析器；
 * 解析成功宿主直接打开链接，失败时宿主侧记日志并弹气泡「未找到跳转链接」。
 * @param iconSize 图标尺寸：字段行 19dp；目录两列卡片里 16dp（半宽格子省地方）
 */
@Composable
internal fun DynamicJumpToAlipayIcon(context: android.content.Context, userId: String?, group: ModelGroup, iconSize: Dp = 19.dp) {
    Box(
        modifier = Modifier.size(width = 36.dp, height = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.requiredSize(36.dp).clickable {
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
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * 分组目录入口行的总开关：绑模块的 enable 字段（与原来页内最上面那行同一个字段、同一个值），
 * PROTECT 例外绑的是分组总开关（protectGroupEnable）。
 * <p>点开关只开关：开关自身消费触摸，不触发行的进页点击（与 endActions 里的跳转图标同款）；
 * 拨动只调 setObjectValue() 写内存，落盘交给页面退出流程，与字段行一致。
 * <p>分组总开关只是一道门：拨动只改它自己的值，绝不改任何模块的 enable 值。
 *
 * <p>开关用单独画的 CustomSmallSwitch（视觉 28×16dp，Miuix 蓝，左右边距对称 2dp）：
 * 之前 Miuix Switch 没有尺寸参数、用 scale(0.8f) 缩小，结果开启态白圆顶到轨道边、
 * 关闭态却留边距——缩放是 bug 根源，已弃用。外层盒子 24dp 高（视觉轨道 16dp、
 * 触摸区仍是 36dp，溢出部分在开关内部），与跳转图标盒子同高，行内垂直居中。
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
        // 外层盒子 24dp 高，与跳转图标盒子同高，行内垂直居中；开关自身的触摸区仍是 36dp
        Box(
            modifier = Modifier.size(width = 44.dp, height = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            CustomSmallSwitch(
                checked = checked,
                onCheckedChange = {
                    checked = it
                    field.setObjectValue(it)
                }
            )
        }
    }
}

/**
 * 目录两列卡片里的一个分组格子（第 5 项，0.1843 微调；0.1844 统一高度）。
 * 布局：第一行是图标（22dp）+ 标题（17sp，与图标同高）+ 跳转图标（16dp）+ 入口行总开关，
 * 标题行 24dp 高（开关视觉 28×16dp、触摸区仍是 36dp，跳转图标盒子同款）；
 * 第二行是轮次摘要（12sp），起始位置和图标左边缘对齐，占整行宽度，保证完整显示，
 * 与标题的行距 2dp。
 * 所有卡片统一 58dp 高、内容垂直居中（BASE 只有标题行，也居中放，不补空白摘要行）。
 * BASE（基础）不是任务分组，不跑轮次，不显示摘要。
 * 摘要：没跑过显示「今日未执行」，跑过显示「已执行x轮」。
 * 点卡片进页面（无箭头）。
 */
@Composable
private fun GroupDirectoryCell(
    group: ModelGroup,
    context: android.content.Context,
    userId: String?,
    roundCount: Int?,
    jumpUrl: String?,
    dynamicSceneCode: String?,
    groupSwitchField: Pair<String, BooleanModelField>?,
    enableFields: List<Triple<String, String, BooleanModelField>>,
    onOpenGroup: () -> Unit,
    modifier: Modifier = Modifier
) {
    CardColumn(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clickable { onOpenGroup() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = groupIcon(group),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    // 图标 22dp，与 17sp 标题的行高一样高，放同一行
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = group.getName(),
                    fontSize = 17.sp,
                    color = MiuixTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                )
                if (jumpUrl != null) {
                    JumpToAlipayIcon(context, jumpUrl, iconSize = 16.dp)
                } else if (dynamicSceneCode != null) {
                    DynamicJumpToAlipayIcon(context, userId, group, iconSize = 16.dp)
                }
                groupSwitchField?.let { (modelCode, groupField) ->
                    GroupEnableSwitch(
                        modelCode = modelCode,
                        modelName = null,
                        showLabel = false,
                        field = groupField
                    )
                }
                enableFields.forEach { (modelCode, modelName, enableField) ->
                    GroupEnableSwitch(
                        modelCode = modelCode,
                        modelName = modelName,
                        showLabel = enableFields.size > 1,
                        field = enableField
                    )
                }
            }
            // 摘要放标题下面一行，起始位置和图标左边缘对齐，占整行宽度，字号调小；
            // BASE 不是任务分组，不跑轮次，不显示摘要。
            if (group != ModelGroup.BASE) {
                Text(
                    text = if (roundCount == null || roundCount == 0) "今日未执行" else "已执行${roundCount}轮",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/**
 * 分组图标（第 5 项）：Material 系统图标，一组一个。
 * 分组自带的 SVG 多组共用（保护/物种/海洋都是 forest.svg，经营/AI答/魔盒/其他都是 other.svg），
 * 区分度不够，不用。
 */
private fun groupIcon(group: ModelGroup): ImageVector = when (group) {
    ModelGroup.BASE -> Icons.Filled.Settings
    ModelGroup.FOREST -> Icons.Filled.Forest
    ModelGroup.PROTECT -> Icons.Filled.Shield
    ModelGroup.SPECIES -> Icons.Filled.Pets
    ModelGroup.OCEAN -> Icons.Filled.Waves
    ModelGroup.FARM -> Icons.Filled.Agriculture
    ModelGroup.STALL -> Icons.Filled.Store
    ModelGroup.ORCHARD -> Icons.Filled.Eco
    ModelGroup.GOLDENBEANS -> Icons.Filled.MonetizationOn
    ModelGroup.SPORTS -> Icons.Filled.DirectionsRun
    ModelGroup.MEMBER -> Icons.Filled.CardMembership
    ModelGroup.SESAME_CREDIT -> Icons.Filled.Verified
    ModelGroup.GREEN_FINANCE -> Icons.Filled.AccountBalance
    ModelGroup.ANSWER_AI -> Icons.Filled.Quiz
    ModelGroup.MAGIC_BOX -> Icons.Filled.CardGiftcard
    ModelGroup.OTHER -> Icons.Filled.MoreHoriz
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
/** 非BOOLEAN 字段的值摘要（徽标行移到行下渲染时用，与 FieldItemBody 各分支口径一致） */
private fun fieldValueSummary(field: ModelField<*>, summaryOverride: String?): String? {
    if (!summaryOverride.isNullOrEmpty()) return summaryOverride
    return when (field.type) {
        "INTEGER", "MULTIPLY_INTEGER" -> {
            val imf = field as? IntegerModelField
            val current = (field as? IntegerModelField.MultiplyIntegerModelField)
                ?.getConfigValue()?.toInt() ?: (field.value as? Int ?: 0)
            val lowerLimit = imf?.minLimit
            val maxLimit = imf?.maxLimit
            val limitHint = when {
                lowerLimit == null && maxLimit == null -> ""
                lowerLimit != null && lowerLimit < 0 -> "（-1 表示按最大额度）"
                lowerLimit != null && maxLimit != null -> "（${lowerLimit}~${maxLimit}）"
                maxLimit != null -> "（上限 ${maxLimit}）"
                else -> "（下限 ${lowerLimit}）"
            }
            if (limitHint.isEmpty()) current.toString() else "$current$limitHint"
        }
        "STRING", "TEXT", "READ_TEXT", "URL_TEXT", "ACCOUNT_LIST" ->
            field.configValue?.takeIf { it.isNotBlank() }
        "PASSWORD" -> if (field.configValue.isNullOrEmpty()) "未设置" else "••••••••"
        "LIST" -> (field.value as? List<*>)?.mapNotNull { it?.toString() }
            ?.joinToString(",")?.takeIf { it.isNotEmpty() }
        "CHOICE" -> (field as? ChoiceModelField)?.expandKey
            ?.getOrNull(field.value as? Int ?: 0)
        else -> null
    }
}

@Composable
fun FieldItem(
    field: ModelField<*>,
    onFieldChanged: (() -> Unit)? = null,
    onGlobalChanged: (() -> Unit)? = null,
    jumpUrl: String? = null,
    summaryOverride: String? = null,
    disabled: Boolean = false,
    disabledReason: String? = null,
    // 0.1945：宿主配置变更版本号。Boolean 开关的勾选态缓存在 remember 里，
    // 版本号变了才重读 field.value（开关拨动会立即写回 field，重置读到的是同一值，不丢改动）。
    configVersion: Int = 0
) {
    val context = LocalContext.current
    val badgeOrigin = fieldOrigin(field.code)
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().alpha(if (disabled) 0.45f else 1f)) {
            // 带徽标的行（BOOLEAN 与非BOOLEAN 一样）：摘要不进 Preference summary
            // （色块下沿会压小字），改在行下单独渲染，间隔共用入口行口径
            // （OriginSummaryText：上 2dp 下 6dp，2026-12-15 定稿）
            FieldItemBody(field, onFieldChanged, onGlobalChanged, jumpUrl,
                if (badgeOrigin != null) "" else summaryOverride, disabled, configVersion)
            val description = field.description
            if (badgeOrigin != null) {
                val belowSummary = if (field.type == "BOOLEAN") {
                    summaryOverride ?: description
                } else {
                    listOfNotNull(fieldValueSummary(field, summaryOverride),
                        description?.takeIf { it.isNotBlank() })
                        .joinToString("\n").ifEmpty { null }
                }
                if (!belowSummary.isNullOrBlank()) OriginSummaryText(belowSummary)
            } else if (field.type != "BOOLEAN" && field.code != "orchardSpreadManureCount"
                && !description.isNullOrBlank()) {
                // 无徽标非BOOLEAN 说明同样行下渲染、共用间隔；施肥次数说明由 SliderPreference 承载
                OriginSummaryText(description)
            }
            // 置灰原因单独一行（BOOLEAN 也显示，开关自身的 summary 不承载它）
            if (disabled && !disabledReason.isNullOrBlank()) {
                OriginSummaryText(disabledReason)
            }
        }
        // 来源徽标（F 绿 / XR 蓝 / Lovesky 橙）：标题整块底色，与文字纵向居中
        // （2026-12-14 修：旧版固定 26dp 高、顶偏移 6dp，色块偏上且换行对不上；
        // 现在按标题真实样式实测宽高含换行，见 OriginTitleOverlay）。
        fieldOrigin(field.code)?.let { origin ->
            // 行尾控件占宽：开关约 52dp（带跳转图标再加约 36dp），箭头约 16dp，
            // 测标题换行宽度时扣掉，避免测得比实际可用宽、色块高度算少一行。
            val endReserve = when {
                field.type == "BOOLEAN" -> if (jumpUrl != null) 88.dp else 52.dp
                else -> 16.dp
            }
            // 徽标行摘要全在行下，标题按无摘要居中对齐色块（BOOLEAN/非BOOLEAN 同口径）
            val hasSummary = false
            OriginTitleOverlay(
                origin = origin,
                title = field.name ?: "",
                hasSummary = hasSummary,
                endReserveDp = endReserve,
                modifier = Modifier.fillMaxWidth()
            )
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
    disabled: Boolean = false,
    // 0.1945：宿主配置变更版本号（见 FieldItem）。
    configVersion: Int = 0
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
            // 0.1945：键里加 configVersion——宿主改了配置后重读 field.value；
            // 开关拨动会立即写回 field，重置读到的是同一值，不丢改动。
            var checked by remember(field.code, configVersion) { mutableStateOf(field.value as? Boolean ?: false) }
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
            // 0.1977：施肥次数改滑条（Sesame-F 式 SliderPreference），其余 INTEGER 字段仍走文本框。
            // 0–199 无极步进 1；200/219 两档位（轨道小圆点 + 磁吸）。
            // stock 的 magnetThreshold 按量程比例吸会拉走 196–199，故关掉（0f），
            // 吸附由 onValueChange 里的 209.5 中点二分换算做主，201–218 永不出现。
            if (field.code == "orchardSpreadManureCount") {
                var sliderValue by remember(field.code, configVersion) {
                    mutableFloatStateOf(current.coerceIn(0, 219).toFloat())
                }
                SliderPreference(
                    title = field.name ?: "",
                    summary = field.description,
                    value = sliderValue,
                    valueRange = 0f..219f,
                    valueText = sliderValue.roundToInt().toString(),
                    showKeyPoints = true,
                    keyPoints = listOf(200f, 219f),
                    magnetThreshold = 0f,
                    steps = 0,
                    enabled = !disabled,
                    onValueChange = {
                        sliderValue = if (it < 200f) {
                            it.roundToInt().coerceIn(0, 199).toFloat()
                        } else if (it < 209.5f) {
                            200f
                        } else {
                            219f
                        }
                    },
                    onValueChangeFinished = {
                        if (disabled) return@SliderPreference
                        field.setConfigValue(sliderValue.roundToInt().toString())
                        onFieldChanged?.invoke()
                    }
                )
            } else {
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
                summary = if (summaryOverride == "") null
                    else if (limitHint.isEmpty()) current.toString() else "$current$limitHint",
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
        }

        field.type in listOf("STRING", "TEXT") -> {
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = if (summaryOverride == "") null else field.configValue,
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

        field.type == "PASSWORD" -> {
            // 0.1940：密码式字段（合种 Gitee 私人令牌）。摘要不明文，只显示是否已设置；
            // 编辑框用密码掩码 + 密码键盘。写法与 STRING 分支一致，只多掩码与键盘类型。
            // 注意：miuix TextField 的 visualTransformation / keyboardOptions 参数是本分支
            // 唯一的 Kotlin-API 假设（本地无 kotlinc 可编），CI 若报找不到该参数，删掉这两行即退回
            // 摘要掩码 + 明文编辑框，不影响保存逻辑。
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            val hasValue = !field.configValue.isNullOrEmpty()
            ArrowPreference(
                title = field.name ?: "",
                summary = if (summaryOverride == "") null else if (hasValue) "••••••••" else "未设置",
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
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
            }
        }

        field.type == "READ_TEXT" || field.type == "URL_TEXT" -> {
            ArrowPreference(title = field.name ?: "",
                summary = if (summaryOverride == "") null else field.configValue)
        }

        field.type == "ACCOUNT_LIST" -> {
            // 账号顺序有专门的编辑页（上下移动 + 保存）
            val context = LocalContext.current
            ArrowPreference(
                title = field.name ?: "",
                summary = if (summaryOverride == "") null else summaryOverride ?: field.configValue,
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
                summary = if (summaryOverride == "") null else list.joinToString(","),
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
                summary = if (summaryOverride == "") null else choiceArray.getOrNull(current),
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
