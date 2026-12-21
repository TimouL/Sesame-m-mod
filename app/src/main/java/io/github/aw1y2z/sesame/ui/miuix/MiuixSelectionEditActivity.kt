package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import io.github.aw1y2z.sesame.ui.HostBridge
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.MemberBenefitPreviewState
import io.github.aw1y2z.sesame.data.MemberBenefitRefreshState
import kotlinx.coroutines.delay
import io.github.aw1y2z.sesame.data.Model
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.data.ModelFields
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectOneModelField
import io.github.aw1y2z.sesame.entity.IdAndName
import io.github.aw1y2z.sesame.entity.SyntheticIdAndName
import io.github.aw1y2z.sesame.entity.KVNode
import io.github.aw1y2z.sesame.util.Log
import io.github.aw1y2z.sesame.util.idMap.MemberBenefitIdMap
import io.github.aw1y2z.sesame.util.MessageUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** 选填编辑页（四级）：编辑 SELECT* 类型字段，Intent 传入 userId/groupCode/fieldCode/modelCode */
class MiuixSelectionEditActivity : MiuixBaseActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
        const val EXTRA_GROUP_CODE = "groupCode"
        const val EXTRA_FIELD_CODE = "fieldCode"
        const val EXTRA_MODEL_CODE = "modelCode"
    }

    private var userId: String? = null
    private var groupCode: String? = null
    private var fieldCode: String? = null
    private var modelCode: String? = null

    /** 顶部返回与系统返回键都先调用它再退出，避免 dirty 变更因直接 finish 而丢失 */
    internal var saveHandler: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        groupCode = intent.getStringExtra(EXTRA_GROUP_CODE)
        fieldCode = intent.getStringExtra(EXTRA_FIELD_CODE)
        modelCode = intent.getStringExtra(EXTRA_MODEL_CODE)
        setAppContent {
            val modelCodeVal = modelCode
            val fieldCodeVal = fieldCode
            if (fieldCodeVal != null && modelCodeVal != null) {
                @Suppress("UNCHECKED_CAST")
                val field = (ConfigV2.INSTANCE.getModelFields(modelCodeVal) as? ModelFields)?.get(fieldCodeVal) as? ModelField<*>
                if (field != null) {
                    SelectionEditContent(
                        activity = this,
                        field = field,
                        modelCode = modelCodeVal,
                        userId = userId
                    )
                } else {
                    top.yukonga.miuix.kmp.basic.Text("字段不存在: $fieldCodeVal")
                }
            } else {
                top.yukonga.miuix.kmp.basic.Text("缺少参数")
            }
        }
    }

    override fun onBackPressed() {
        saveHandler?.invoke()
        finish()
    }

    /**
     * 0.1945 修补 #1：改完没按返回就杀掉 mod App，内存里的 dirty 改动直接没了。
     * onPause 时若有未保存改动，走与返回键同一条保存路径落盘。
     * 不会重复保存：返回键的保存先跑（dirty 已清），onPause 再来时 dirty 为 false，直接跳过。
     */
    override fun onPause() {
        saveHandler?.invoke()
        super.onPause()
    }

    /** 0.1945：实时同步用——本页对应的账号；基类 onResume 的 mtime 兜底与重载都按它找文件。 */
    override fun currentUserId(): String? = userId

    /** 顶部返回按钮与系统返回统一入口：先保存再退出。 */
    fun saveAndFinish() {
        saveHandler?.invoke()
        finish()
    }
}

@Composable
fun SelectionEditContent(
    activity: MiuixSelectionEditActivity,
    field: ModelField<*>,
    modelCode: String,
    userId: String?
) {
    // 始终以 ConfigV2.INSTANCE 中的实时字段读取当前值，
    // 避免传入引用与单例不一致时读不到已保存的勾选。
    val liveField = ConfigV2.INSTANCE.getModelFields(modelCode)?.get(field.code) ?: field
    val single = liveField.type == "SELECT_ONE" || liveField.type == "SELECT_AND_COUNT_ONE"
    // 所有 SELECT_AND_COUNT 类型字段都带"数量/次数"语义，统一显示次数编辑（滑块），
    // 例如小鸡乐园兑奖、帮喂小鸡、送麦子等"请填写X次数(每日)"字段。
    val withCount = liveField.type == "SELECT_AND_COUNT"
    // withCount 字段的新勾选项默认值取字段数值下限（合种浇水=0、浇水好友=1）；非 withCount 维持 1 不变，避免影响其它列表
    val defaultCount = if (withCount) ((liveField as? SelectAndCountModelField)?.valueRangeMin?.toInt() ?: 1) else 1
    // 合种浇水两列表用数值输入框而非滑块
    val useInputBox = liveField.code == "cooperateWaterList" || liveField.code == "cooperateWaterTotalLimitList"

    @Suppress("UNCHECKED_CAST")
    val smf = when {
        liveField.type == "SELECT" -> liveField as? SelectModelField
        liveField.type == "SELECT_ONE" -> liveField as? SelectOneModelField
        liveField.type == "SELECT_AND_COUNT" -> liveField as? SelectAndCountModelField
        liveField.type == "SELECT_AND_COUNT_ONE" -> liveField as? SelectAndCountOneModelField
        else -> null
    }

    // 选项列表与初始勾选只在进入页面时解析一次（remember 键为不变量）：
    // getExpandValue() 走 AlipayUser::getList 时是「遍历全部好友 + 逐个 new 对象」的 O(n) 分配，
    // 若每次重组都执行，还会让下游 filteredOptions 的 remember(options, ...) 缓存永久失效。
    // 0.1945：键里加 activity.configVersion——宿主进程改了配置并广播后版本号 +1，
    // 这里重算一次，从重载后的 ConfigV2 里读最新值；sel 本身不跟这个键走（见下面 LaunchedEffect），
    // dirty 时不重算、不覆盖用户正在编的勾选。
    val configVersion = activity.configVersion
    // 权益列表：拉库在本页打开期间完成时，候选列表随新库刷新（轮询状态文件 finishedAt 变化）
    var benefitLibraryVersion by remember(field.code, userId) { mutableStateOf(0L) }
    if (field.code == "memberPointExchangeBenefitList") {
        LaunchedEffect(field.code, userId) {
            var lastFinished = MemberBenefitRefreshState.readFresh(userId)?.finishedAt ?: 0L
            while (true) {
                delay(1000)
                val finished = MemberBenefitRefreshState.readFresh(userId)
                    ?.takeIf { it.isDone }?.finishedAt ?: 0L
                if (finished > lastFinished) {
                    lastFinished = finished
                    benefitLibraryVersion = finished
                }
            }
        }
    }
    val initialState = remember(modelCode, field.code, configVersion, benefitLibraryVersion) {
        // 权益列表手动拉库后宿主写磁盘、UI 内存 map 是旧的：进选择页先重读再取候选
        if (field.code == "memberPointExchangeBenefitList" && userId != null) {
            MemberBenefitIdMap.load(userId)
        }
        @Suppress("UNCHECKED_CAST")
        val options: List<IdAndName> = (smf?.expandValue ?: emptyList<Any>()) as List<IdAndName>
        val v = liveField.value
        val ids: Set<String> = when {
            liveField.type == "SELECT" -> (v as? Set<*>)?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
            liveField.type == "SELECT_ONE" -> {
                val sv = v as? String
                if (sv != null && sv.isNotEmpty()) setOf(sv) else emptySet()
            }
            liveField.type == "SELECT_AND_COUNT_ONE" -> {
                // value 是 KVNode<String, Integer>，取 key
                val key = (v as? KVNode<*, *>)?.key?.toString()
                if (key != null && key.isNotEmpty()) setOf(key) else emptySet()
            }
            else -> {
                // SELECT_AND_COUNT：value 是 Map<String, Integer>，取 key 集合
                (v as? Map<*, *>)?.keys?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
            }
        }
        val initialCounts: Map<String, Int> = when {
            withCount -> (v as? Map<*, *>)
                ?.mapValues { (_, value) -> (value as? Int) ?: defaultCount }
                ?.mapKeys { (k, _) -> k as? String ?: "" }
                ?.filterKeys { it in ids } ?: emptyMap()
            liveField.type == "SELECT_AND_COUNT_ONE" -> {
                val kv = v as? KVNode<*, *>
                val key = kv?.key?.toString()
                val count = (kv?.value as? Int) ?: 1
                if (key != null && key.isNotEmpty()) mapOf(key to count) else emptyMap()
            }
            else -> emptyMap()
        }
        // 0.1871②：候选项 = 已知任务 ∪ 当前已选值。已选值里若有不在已知任务里的
        // （如黑名单里有、但 AntOrchardTask.json 里没有的任务），必须也显示出来，
        // 否则界面上搜不到、取消不了勾选——界面看到的必须是真实数据，界面上的
        // 改动必须改真实数据。占位项用 id 本身作显示名（黑名单存的就是任务标题）。
        val knownIds = options.map { it.id }.toSet()
        val mergedOptions: List<IdAndName> =
            if (ids.all { it in knownIds }) options
            else options + ids.filter { it !in knownIds }.map { SyntheticIdAndName(it) }
        Triple(mergedOptions, ids, initialCounts)
    }
    val options = initialState.first
    val selectedIds = initialState.second
    val initialCounts = initialState.third

    // 黑名单来源标注（id -> "（手动）"/"（默认）"/"（自动）"/"（自动·永久）"）：进入页面时算一次，
    // 避免在列表渲染循环里逐项查表。非黑名单字段反查不到目标，标注为空。
    // 注意：候选项里含"从未拉黑"的任务，所以"手动"只标注**确实在黑名单里**的（进入页面时的选中集），
    // 否则会把未拉黑的候选项全标成手动。
    val blackListMarks: Map<String, String> = remember(modelCode, field.code, selectedIds) {
        val target = MessageUtil.autoBlackListTarget(field.code) ?: return@remember emptyMap()
        options.mapNotNull { opt ->
            when (MessageUtil.blackListOrigin(target[0], field.code, opt.id)) {
                MessageUtil.ORIGIN_AUTO_PERMANENT -> opt.id to "（自动·永久）"
                MessageUtil.ORIGIN_AUTO -> opt.id to "（自动）"
                MessageUtil.ORIGIN_PRESET -> opt.id to "（默认）"
                else -> if (opt.id in selectedIds) opt.id to "（手动）" else null
            }
        }.toMap()
    }

    // 诊断日志只写一次：放在 Composable 主体会导致每次重组都做 O(n) 的 value.toString() 并入队写盘。
    LaunchedEffect(Unit) {
        Log.i("SelectionEdit", "Entry: field=${liveField.code}, type=${liveField.type}, value=${liveField.value}, selectedIds=$selectedIds")
    }

    var sel by remember { mutableStateOf(selectedIds) }
    var counts by remember {
        mutableStateOf(selectedIds.associateWith { initialCounts[it] ?: defaultCount })
    }
    var searchQuery by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    val isBenefit = field.code == "memberPointExchangeBenefitList"
    // 兑换模式/池内状态以许愿池落盘为准初始化：重进本页不再把「每天一次」丢回默认「仅一次」
    val poolSnapshot = remember(field.code, userId, benefitLibraryVersion) {
        if (!isBenefit) emptyMap<String, Pair<String, String>>() else {
            io.github.aw1y2z.sesame.model.task.antMember.WishPool.bindUser(userId)
            val arr = io.github.aw1y2z.sesame.model.task.antMember.WishPool.items()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .associate { it.optString("benefitId") to
                    (it.optString("mode", "once") to it.optString("state", "")) }
        }
    }
    var benefitModes by remember(poolSnapshot) {
        mutableStateOf(poolSnapshot.mapValues { it.value.first })
    }
    var poolStates by remember(poolSnapshot) {
        mutableStateOf(poolSnapshot.mapValues { it.value.second })
    }
    var batchRemoved by remember { mutableStateOf(setOf<String>()) }
    var showBenefitInfo by remember { mutableStateOf(false) }
    var showBatch by remember { mutableStateOf(false) }
    var batchOrder by remember { mutableStateOf(listOf<String>()) }
    // 批量弹窗实时预览：打开时请求宿主刷新真实余额/价格/库存/开抢，轮询状态文件
    var batchPreview by remember { mutableStateOf<MemberBenefitPreviewState?>(null) }
    var batchOpenedAt by remember { mutableStateOf(0L) }
    LaunchedEffect(showBatch, batchOpenedAt) {
        if (!showBatch) return@LaunchedEffect
        // 最多等约 30 秒；超时/失败就保留本地数据并标注以服务端为准，不编造
        repeat(30) {
            val fresh = MemberBenefitPreviewState.readFresh(userId)
            if (fresh != null && fresh.startedAt >= batchOpenedAt - 2000) {
                batchPreview = fresh
                if (fresh.isDone || fresh.isFailed) return@LaunchedEffect
            }
            delay(1000)
        }
    }

    // 0.1945：宿主变更重载后同步勾选。initialState 重算后 selectedIds 已是最新值，
    // 未 dirty 时把 sel/counts 同步过去，列表立刻显示新数据；dirty 时不动 sel，
    // 只由 configChangedHandler 挂起提示（见下面 SideEffect）。
    // configVersion == 0 是首次组合，不处理。
    LaunchedEffect(configVersion) {
        if (configVersion == 0) return@LaunchedEffect
        if (!dirty) {
            sel = selectedIds
            counts = selectedIds.associateWith { initialCounts[it] ?: defaultCount }
        }
    }

    // 分类 grid（预览定稿漏项补回）：全部/0元纯积分/含现金/只看有货/10点开抢/20点开抢，
    // 带计数、单选互斥、与搜索叠加。开抢按 nextExchangeStartTime 小时判，不用 grabHour（全-1）；
    // 有货按拉库落盘 reserve>0 判，未知库存不算有货。
    var benefitCategory by remember(field.code) { mutableStateOf(0) }
    fun benefitInCategory(id: String, cat: Int): Boolean {
        if (cat == 0) return true
        val yuan = MemberBenefitIdMap.getYuan(id)
        val cash = yuan.isNotEmpty() && yuan != "0"
        return when (cat) {
            1, 2 -> {
                var grab = MemberBenefitIdMap.getNextExchangeStartTime(id).toLongOrNull() ?: 0L
                if (grab in 1..9999999999L) grab *= 1000L
                grab > 0 && java.util.Calendar.getInstance().apply { timeInMillis = grab }
                    .get(java.util.Calendar.HOUR_OF_DAY) == if (cat == 1) 10 else 20
            }
            3 -> !cash
            4 -> (MemberBenefitIdMap.getReserve(id).toIntOrNull() ?: 0) > 0
            5 -> cash
            else -> true
        }
    }
    val benefitCategoryCounts = remember(options, benefitLibraryVersion) {
        if (!isBenefit) emptyList()
        else (0..5).map { cat -> options.count { benefitInCategory(it.id, cat) } }
    }
    val filteredOptions = remember(options, searchQuery, benefitCategory, isBenefit) {
        val byCategory = if (!isBenefit || benefitCategory == 0) options
            else options.filter { benefitInCategory(it.id, benefitCategory) }
        if (searchQuery.isBlank()) byCategory
        else byCategory.filter { it.name.contains(searchQuery, ignoreCase = true) || it.id.contains(searchQuery) }
    }

    // 选中项自动置顶；权益列表已选按勾选顺序（即优先级）排，序号自上而下 1..n，
    // 不能按权益库顺序排，否则序号在列表里跳着走、看不出优先级
    val sortedOptions = remember(filteredOptions, sel, isBenefit) {
        if (!isBenefit) filteredOptions.sortedByDescending { it.id in sel }
        else {
            val byId = filteredOptions.associateBy { it.id }
            sel.mapNotNull { byId[it] } + filteredOptions.filter { it.id !in sel }
        }
    }

    val lazyListState = androidx.compose.foundation.lazy.rememberLazyListState()

    fun applyAndSave() {
        // 始终以 ConfigV2.INSTANCE 中的字段为准，避免传入引用与单例不一致导致写入丢失。
        val configField = ConfigV2.INSTANCE.getModelFields(modelCode)?.get(field.code) ?: field
        // 0.1945：保存前快照本次选的集合；保存后与 field.value 比对——
        // 三路合并可能把宿主进程同时期的改动并进来，field.value 在 save() 返回时已是合并后的值。
        val beforeIds = sel.toSet()
        when (configField.type) {
            "SELECT" -> configField.setObjectValue(sel)
            "SELECT_ONE" -> configField.setObjectValue(sel.firstOrNull())
            "SELECT_AND_COUNT" -> {
                val csmf = configField as? SelectAndCountModelField
                csmf?.clear()
                sel.forEach { id -> csmf?.add(id, counts[id] ?: 1) }
            }
            "SELECT_AND_COUNT_ONE" -> {
                val csmf = configField as? SelectAndCountOneModelField
                csmf?.clear()
                csmf?.add(sel.firstOrNull() ?: "", counts[sel.firstOrNull()] ?: 1)
            }
        }
        val saved = if (userId != null) ConfigV2.save(userId, true) else false
        Log.i("SelectionEdit", "applyAndSave: field=${field.code}, saved=$saved, value=${configField.value}")
        if (saved) {
            // 2026-12-22：手动解禁连自动拉黑记录一起清，否则旧 retry 账还在，
            // 下一次失败会按旧账直接永久拉黑。只对黑名单字段、只清本次取消勾选的。
            val blacklistTarget = MessageUtil.autoBlackListTarget(field.code)
            if (blacklistTarget != null) {
                (selectedIds - sel).forEach { removedId ->
                    MessageUtil.clearAutoBlackRecord(blacklistTarget[0], field.code, removedId)
                }
            }
            // 本页的保存是"退出时隐式落盘"，成功不弹气泡（失败才提示）
            dirty = false
            // 0.1945：保存后 diff。宿主同时期的改动已由三路合并并进 field.value，
            // 与本次选的集合比对，横幅告诉用户合并了什么；没合并到东西时清掉挂起的提示。
            val afterIds = selectedIdsOf(configField)
            val mergedIn = afterIds - beforeIds
            val mergedOut = beforeIds - afterIds
            activity.pendingConfigSync = null
            if (mergedIn.isNotEmpty() || mergedOut.isNotEmpty()) {
                activity.configSyncBanner = "已合并宿主改动" + formatMergedDiff(mergedIn, mergedOut)
            }
            activity.recordConfigMtime()
            if (userId != null) {
                HostBridge.send(activity, "restart", userId, null, false)
            }
        } else {
            ToastUtil.show(activity, "保存失败")
        }
    }

    // 退出前统一先保存：顶部返回按钮与系统返回键（手势/物理键）共用同一逻辑。
    androidx.compose.runtime.SideEffect {
        activity.saveHandler = { if (dirty) applyAndSave() }
        // 0.1945：宿主配置变更的处理入口（基类 onConfigChangedEvent 调这里）。
        // dirty 时不重载、不覆盖 sel，只挂起提示，等用户点 [合并刷新] 或返回保存时再合并；
        // 未 dirty 时先重载再 bump 版本号，initialState 重算 + 上面 LaunchedEffect 同步 sel。
        activity.configChangedHandler = { summary ->
            if (dirty) {
                activity.pendingConfigSync = summary ?: "配置已更新"
            } else {
                if (userId != null) ConfigV2.load(userId)
                activity.recordConfigMtime()
                activity.configVersion++
                activity.configSyncBanner = summary ?: "配置已同步最新"
            }
        }
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = field.name ?: "",
                // 无改动时静默退出，不再提示"没有未保存的更改"
                onBack = { activity.saveAndFinish() },
                actions = {
                    if (isBenefit) {
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                            HostBridge.send(activity, "memberBenefitRefresh", userId, null, false)
                            ToastUtil.show(activity, "正在拉取权益库")
                        }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "拉取权益库",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = { showBenefitInfo = true }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = "使用说明",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                    }
                    if (!single && !isBenefit) {
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                            val added = filteredOptions.map { it.id }.filter { it !in sel }
                            sel = sel + added
                            var nc = counts
                            added.forEach { id -> if (id !in nc) nc = nc + (id to (initialCounts[id] ?: defaultCount)) }
                            counts = nc
                            dirty = true
                        }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.SelectAll,
                                contentDescription = "全选",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                            var ns = sel
                            var nc = counts
                            filteredOptions.forEach { opt ->
                                if (opt.id in ns) {
                                    ns = ns - opt.id
                                } else {
                                    ns = ns + opt.id
                                    if (opt.id !in nc) nc = nc + (opt.id to (initialCounts[opt.id] ?: defaultCount))
                                }
                            }
                            sel = ns
                            counts = nc
                            dirty = true
                        }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.FlipToBack,
                                contentDescription = "反选",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                    }
                    if (!single) {
                        top.yukonga.miuix.kmp.basic.IconButton(onClick = {
                            // 取消本次操作：恢复进入时的勾选快照，不写盘并退出
                            sel = selectedIds
                            counts = selectedIds.associateWith { initialCounts[it] ?: defaultCount }
                            dirty = false
                            activity.saveAndFinish()
                        }) {
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "取消",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 权益专区不整页滚动：列表自己滚、一键兑换底栏固定，不用滑过几百件才找到按钮
                .then(if (isBenefit) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 0.1945：宿主配置变更横幅。dirty 时挂起提示带 [合并刷新]（点后丢弃本次编辑并显示最新）；
            // 未 dirty 时显示已同步的提示。
            ConfigSyncBanner(activity, onMergeRefresh = {
                dirty = false
                activity.mergeRefreshConfig()
                activity.configSyncBanner = "已同步最新"
            })
            if (!single) {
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
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = androidx.compose.material.icons.Icons.Filled.Search,
                                contentDescription = "搜索",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                top.yukonga.miuix.kmp.basic.Text(
                                    "×",
                                    fontSize = 16.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(end = 12.dp).clickable { searchQuery = "" }
                                )
                            }
                        }
                    )
                }
            }
            if (isBenefit) {
                // 分类标签：单行横向滑动不换行，宽度按内容自适应
                val categoryLabels = listOf("全部", "10点开抢", "20点开抢", "纯积分", "有库存", "含现金")
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categoryLabels.forEachIndexed { cat, label ->
                        val selectedCat = benefitCategory == cat
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(10.dp))
                                .background(if (selectedCat) MiuixTheme.colorScheme.primaryContainer
                                    else MiuixTheme.colorScheme.surfaceContainer)
                                .clickable { benefitCategory = cat }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$label (${benefitCategoryCounts.getOrElse(cat) { 0 }})",
                                fontSize = 12.sp, maxLines = 1,
                                color = if (selectedCat) MiuixTheme.colorScheme.onPrimaryContainer
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }
                Text(
                    "已选 ${sel.size} 件 · 勾选顺序即优先级（序号越小越先兑）· 能兑现在兑，不能兑进许愿池",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = isBenefit)
                    // 先裁到圆角再画底；并且**不在这里加左右内边距**：
                    // 行的文字缩进由行自身的 insideMargin 提供，行顶满卡片宽度后
                    // 条目的按压效果才是通栏色带，否则会露出方框
                    .clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            ) {
                LazyColumn(
                    state = lazyListState,
                    modifier = if (isBenefit) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(count = sortedOptions.size, key = { idx -> sortedOptions[idx].id }) { idx ->
                        val opt = sortedOptions[idx]
                        val isChecked = sel.contains(opt.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (single) {
                                RadioButtonPreference(
                                    title = opt.name + (blackListMarks[opt.id] ?: ""),
                                    selected = isChecked,
                                    onClick = {
                                        sel = setOf(opt.id)
                                        dirty = true
                                    }
                                )
                            } else if (isBenefit) {
                                // 权益专区紧凑两行商品行：第一行序号徽标+商品名+兑换模式，
                                // 第二行积分/支付/秒杀/池内状态小字；整行点击勾选，模式片单独点击切换
                                val orderNo = if (isChecked) sel.toList().indexOf(opt.id) + 1 else 0
                                val pt = MemberBenefitIdMap.getPoint(opt.id)
                                val yuan = MemberBenefitIdMap.getYuan(opt.id)
                                val grab = MemberBenefitIdMap.getNextExchangeStartTime(opt.id).toLongOrNull() ?: 0L
                                val mode = benefitModes[opt.id] ?: "once"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            sel = if (isChecked) sel - opt.id else sel + opt.id
                                            dirty = true
                                        }
                                        .padding(horizontal = 16.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.size(24.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(
                                                if (isChecked) MiuixTheme.colorScheme.primary
                                                else MiuixTheme.colorScheme.surfaceVariant
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            if (isChecked) orderNo.toString() else "",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            opt.name,
                                            fontSize = 15.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MiuixTheme.colorScheme.onBackground
                                        )
                                        Text(
                                            (if (pt.isEmpty()) "积分未知" else pt + " 积分") +
                                                (if (yuan.isNotEmpty() && yuan != "0") " + ¥$yuan 混合支付" else " · 纯积分") +
                                                (if (grab > System.currentTimeMillis()) " · 秒杀 " +
                                                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                                                        .format(java.util.Date(grab)) + " 开抢" else "") +
                                                (poolStates[opt.id]?.takeIf { it.isNotEmpty() }
                                                    ?.let { " · 许愿池：$it" } ?: ""),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                    if (isChecked) {
                                        Spacer(Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MiuixTheme.colorScheme.primaryContainer)
                                                .clickable {
                                                    val next = if (mode == "daily") "once" else "daily"
                                                    benefitModes = benefitModes + (opt.id to next)
                                                    dirty = true
                                                    // 已在池的立即落盘模式，不等退出保存
                                                    if (opt.id in poolStates) {
                                                        io.github.aw1y2z.sesame.model.task.antMember.WishPool.bindUser(userId)
                                                        io.github.aw1y2z.sesame.model.task.antMember.WishPool.setMode(opt.id, next)
                                                    }
                                                }
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                if (mode == "daily") "每天一次" else "仅一次",
                                                fontSize = 12.sp,
                                                color = MiuixTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                            } else {
                                CheckboxPreference(
                                    title = opt.name + (blackListMarks[opt.id] ?: ""),
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            sel = sel + opt.id
                                            if (!counts.containsKey(opt.id)) {
                                                counts = counts + (opt.id to (initialCounts[opt.id] ?: defaultCount))
                                            }
                                        } else {
                                            sel = sel - opt.id
                                        }
                                        dirty = true
                                    }
                                )
                            }
                        }
                        if (withCount && isChecked) {
                            key(opt.id) {
                                if (useInputBox) {
                                    var text by remember(opt.id) { mutableStateOf((counts[opt.id] ?: defaultCount).toString()) }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            "数量(克)",
                                            fontSize = 14.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                        TextField(
                                            value = text,
                                            onValueChange = { input ->
                                                val filtered = input.filter { it.isDigit() }
                                                text = filtered
                                                counts = counts + (opt.id to (filtered.toIntOrNull() ?: 0))
                                                dirty = true
                                            },
                                            label = "",
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                } else {
                                    var sliderValue by remember(opt.id) { mutableFloatStateOf((counts[opt.id] ?: defaultCount).toFloat()) }
                                    SliderPreference(
                                        title = "数量",
                                        value = sliderValue,
                                        valueRange = run {
                                            val f = liveField as? SelectAndCountModelField
                                            (f?.valueRangeMin ?: 0f)..(f?.valueRangeMax ?: 100f)
                                        },
                                        valueText = sliderValue.roundToInt().toString(),
                                        onValueChange = { sliderValue = it },
                                        onValueChangeFinished = {
                                            counts = counts + (opt.id to sliderValue.roundToInt())
                                            dirty = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (sortedOptions.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            if (isBenefit) {
                // 专区底栏固定：许愿池/兑换日志平级入口 + 一键兑换已选（批量弹窗）
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        text = "许愿池（${poolStates.size}）",
                        onClick = {
                            activity.startActivity(Intent(activity, MiuixWishPoolActivity::class.java)
                                .putExtra(MiuixWishPoolActivity.EXTRA_USER_ID, userId))
                        }
                    )
                    TextButton(
                        text = "兑换日志",
                        onClick = {
                            activity.startActivity(Intent(activity, MiuixLogViewerActivity::class.java)
                                .putExtra(LogType.EXTRA_LOG_TYPE, LogType.MEMBEREXCHANGE.name))
                        }
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            if (sel.isEmpty()) ToastUtil.show(activity, "先选商品")
                            else {
                                batchOrder = sel.toList()
                                batchRemoved = emptySet()
                                batchPreview = null; batchOpenedAt = System.currentTimeMillis()
                                showBatch = true
                                // 请求宿主刷新真实积分/价格/库存/开抢时间（只查不兑）
                                HostBridge.send(activity, "memberBenefitPreview", userId, null,
                                    batchOrder.joinToString(","), false)
                            }
                        },
                        modifier = Modifier.height(44.dp),
                        colors = ButtonDefaults.buttonColorsPrimary()
                    ) {
                        Text(
                            "一键兑换已选（${sel.size}）",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
    if (showBenefitInfo) {
        Dialog(onDismissRequest = { showBenefitInfo = false }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(MiuixTheme.colorScheme.surface).padding(16.dp)) {
                Text("使用说明", fontSize = 18.sp, color = MiuixTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                Text("选商品即目标：能兑现在兑，不能兑进许愿池每天处理一次。顺序即优先级，默认仅一次可切每天一次。秒杀按开抢时间自动排，混合支付拉收银台由你付现，涨价照兑并记日志通知。",
                    color = MiuixTheme.colorScheme.onBackground)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(text = "知道了", onClick = { showBenefitInfo = false })
                }
            }
        }
    }
    if (showBatch) {
        val now = System.currentTimeMillis()
        val preview = batchPreview?.takeIf { it.isDone }
        val balance = preview?.pointBalance ?: -1
        // 积分分配按顺序逐行扣：疑似下架/无库存/价格未知不占当前分配，秒杀预留；
        // 待付未建单意图的积分先预留；已建单 WAIT_PAY 积分已扣，不重复扣
        io.github.aw1y2z.sesame.model.task.antMember.WishPool.bindUser(userId)
        val pendingReserve = batchOrder.sumOf { id ->
            if (io.github.aw1y2z.sesame.model.task.antMember.WishPool.pendingSince(id) > 0
                && io.github.aw1y2z.sesame.model.task.antMember.WishPool.pendingOrderId(id).isEmpty()
                && io.github.aw1y2z.sesame.model.task.antMember.WishPool.pendingLmOrderId(id).isEmpty())
                io.github.aw1y2z.sesame.model.task.antMember.WishPool.pendingPoint(id) else 0
        }
        var remaining = if (balance >= 0) balance - pendingReserve else balance
        var cumulative = 0
        // 严格顺序策略下积分不足挡后面（与宿主处理口径一致）
        io.github.aw1y2z.sesame.model.task.antMember.WishPool.bindUser(userId)
        val strictOrder = io.github.aw1y2z.sesame.model.task.antMember.WishPool.strictOrder()
        var strictBlocked = false
        var immediate = 0; var timed = 0; var pool = 0
        val rows = batchOrder.map { id ->
            val name = options.firstOrNull { it.id == id }?.name ?: id
            // 宿主刷新查到该商品就全信刷新值（含开抢已过/纯积分）；没查到才用本地库
            val previewFound = preview?.foundOf(id) == true
            val point = if (previewFound) preview!!.pointOf(id).coerceAtLeast(0)
                else MemberBenefitIdMap.getPoint(id).toIntOrNull() ?: 0
            val yuan = if (previewFound) preview!!.yuanOf(id)
                else MemberBenefitIdMap.getYuan(id)
            val grab = if (previewFound) preview!!.grabOf(id)
                else MemberBenefitIdMap.getNextExchangeStartTime(id).toLongOrNull() ?: 0L
            val stock = preview?.stockOf(id) ?: -1
            val delisted = preview != null && !preview.unknownOf(id) && !preview.foundOf(id)
            val pendingSince = io.github.aw1y2z.sesame.model.task.antMember.WishPool.pendingSince(id)
            val pendingToday = pendingSince > 0
            val kind = when {
                pendingToday -> "待付款（订单未结束，不重拉）"
                delisted -> "入池（疑似下架）"
                grab > now -> "定时秒杀"
                stock == 0 -> "入池（等补货）"
                strictBlocked -> "入池（严格顺序）"
                point <= 0 -> "入池（价格未知）"
                balance >= 0 && point > remaining -> "入池（积分不足）"
                balance < 0 -> "立即兑换（宿主确认余额）"
                else -> "立即兑换"
            }
            if (strictOrder && (kind == "入池（积分不足）" || kind == "入池（价格未知）")) strictBlocked = true
            when (kind) { "定时秒杀" -> timed++; "立即兑换", "立即兑换（宿主确认余额）" -> immediate++; else -> pool++ }
            val allocText = if (kind.startsWith("立即兑换") || kind == "定时秒杀") {
                cumulative += point
                if (balance >= 0) {
                    remaining -= point
                    " · 分配后剩余 $remaining 分"
                } else " · 累计需 $cumulative 分"
            } else " · 不占当前分配"
            Triple(id, name, "$kind · " +
                (if (benefitModes[id] == "daily") "每天一次" else "仅一次") +
                " · ${if (point > 0) point.toString() + "分" else "积分未知"}" +
                (if (yuan.isNotEmpty() && yuan != "0") " + ¥$yuan 混合支付" else " 纯积分") +
                (if (grab > now) " · 开抢 " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(grab)) else "") +
                (when {
                    delisted -> " · 疑似下架，保留入池"
                    stock > 9999 -> " · 有库存"
                    stock >= 0 -> " · 库存 $stock"
                    preview != null -> " · 库存未知，正常尝试"
                    else -> ""
                }) + allocText)
        }
        val previewSummary = when {
            preview != null && balance >= 0 -> "真实积分余额 $balance 分（宿主刚刷新）" +
                (if (pendingReserve > 0) "，待付预留 $pendingReserve 分" else "")
            preview != null -> "积分余额没拿到，以服务端为准；价格/库存为宿主刚刷新"
            batchPreview?.isFailed == true -> "宿主刷新失败，下面是本地权益库数据，以服务端为准"
            else -> "正在向宿主刷新真实积分/价格/库存/开抢时间…下面暂为本地数据，以服务端为准"
        }
        // 提交本批：sendHost=true 立即发宿主处理；false 仅入许愿池等每日检查/秒杀排程。
        // 复用现有宿主 memberBenefitBatch 提交逻辑，不改兑换核心。
        fun submitBatch(sendHost: Boolean) {
            sel = batchOrder.toSet()
            dirty = true
            io.github.aw1y2z.sesame.model.task.antMember.WishPool.bindUser(userId)
            // 弹窗里移除的彻底拿掉：取消勾选 + 出许愿池
            batchRemoved.forEach { id ->
                io.github.aw1y2z.sesame.model.task.antMember.WishPool.remove(id)
            }
            poolStates = poolStates - batchRemoved
            batchOrder.forEach { id ->
                val name = options.firstOrNull { it.id == id }?.name ?: id
                val previewFound = preview?.foundOf(id) == true
                val entryPoint = if (previewFound) preview!!.pointOf(id).coerceAtLeast(0)
                    else MemberBenefitIdMap.getPoint(id).toIntOrNull() ?: 0
                val entryYuan = if (previewFound) preview!!.yuanOf(id)
                    else MemberBenefitIdMap.getYuan(id)
                io.github.aw1y2z.sesame.model.task.antMember.WishPool.add(
                    id, name, benefitModes[id] ?: "once", entryPoint, entryYuan)
            }
            applyAndSave()
            showBatch = false
            if (sendHost) {
                // 发宿主立即处理本批（顺序即优先级）并重排秒杀/每日检查；
                // 宿主没配对时如实提示已入池待处理
                val paired = HostBridge.isPaired(activity)
                HostBridge.send(activity, "memberBenefitBatch", userId, null,
                    batchOrder.joinToString(","), false)
                ToastUtil.show(activity,
                    if (paired) "已提交宿主处理" else "已入许愿池，宿主未运行，下次打开支付宝后处理")
            } else {
                ToastUtil.show(activity, "已入许愿池，每天检查一次，秒杀按开抢时间自动排")
            }
        }
        Dialog(onDismissRequest = { showBatch = false }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(MiuixTheme.colorScheme.surface).padding(16.dp)) {
                Text("一键兑换已选", color = MiuixTheme.colorScheme.onBackground)
                Text(previewSummary,
                    fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())) {
                rows.forEachIndexed { idx, (id, name, desc) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("${idx + 1}. $name", color = MiuixTheme.colorScheme.onBackground)
                        Text(desc, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        if (rows.size > 1) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(text = "上移", onClick = {
                                    if (idx > 0) batchOrder = batchOrder.toMutableList().also { java.util.Collections.swap(it, idx, idx - 1) }
                                })
                                TextButton(text = "下移", onClick = {
                                    if (idx < batchOrder.lastIndex) batchOrder = batchOrder.toMutableList().also { java.util.Collections.swap(it, idx, idx + 1) }
                                })
                                TextButton(text = "移除", onClick = {
                                    batchOrder = batchOrder - id
                                    batchRemoved = batchRemoved + id
                                })
                            }
                        }
                    }
                }
                }
                Text("立即 $immediate · 秒杀 $timed · 入池 $pool", color = MiuixTheme.colorScheme.onBackground)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(text = "取消", onClick = { showBatch = false })
                    TextButton(text = "仅入许愿池", onClick = { submitBatch(false) })
                    Button(onClick = { submitBatch(true) }, colors = ButtonDefaults.buttonColorsPrimary()) {
                        Text("确认兑换", color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp))
                    }
                }
            }
        }
    }
}

/** 0.1945：按字段类型从字段值里取 id 集合（与 SelectionEditContent 里 initialState 的取法一致，供保存后 diff 用）。 */
private fun selectedIdsOf(field: ModelField<*>): Set<String> {
    val v = field.value
    return when (field.type) {
        "SELECT" -> (v as? Set<*>)?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
        "SELECT_ONE" -> {
            val sv = v as? String
            if (sv != null && sv.isNotEmpty()) setOf(sv) else emptySet()
        }
        "SELECT_AND_COUNT_ONE" -> {
            val key = (v as? KVNode<*, *>)?.key?.toString()
            if (key != null && key.isNotEmpty()) setOf(key) else emptySet()
        }
        else -> (v as? Map<*, *>)?.keys?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
    }
}

/** 0.1945：保存后 diff 的横幅后缀，如“（新增 2 项：A、B；移出 1 项：C）”，标题最多列 3 个。 */
private fun formatMergedDiff(added: Set<String>, removed: Set<String>): String {
    val parts = ArrayList<String>()
    if (added.isNotEmpty()) {
        parts.add("新增 ${added.size} 项" + added.take(3).joinToString("、", prefix = "：") + if (added.size > 3) "等" else "")
    }
    if (removed.isNotEmpty()) {
        parts.add("移出 ${removed.size} 项" + removed.take(3).joinToString("、", prefix = "：") + if (removed.size > 3) "等" else "")
    }
    return if (parts.isEmpty()) "" else "（" + parts.joinToString("；") + "）"
}
