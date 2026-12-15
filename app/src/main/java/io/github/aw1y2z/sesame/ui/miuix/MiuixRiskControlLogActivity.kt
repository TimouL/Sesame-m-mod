package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.data.GroupRoundCounter
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.JsonUtil
import io.github.aw1y2z.sesame.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// ============ 风控任务日志（设置页重构第 7 项）============
// 一条记录：时间 | 账号 | 分组 | 模块 | 子任务 | 步骤 | 事件类型 | 原文案/错误码 | 处理结果
// 写在固定名 riskcontrol.log 里（容量轮转保留最新，行首带完整日期；旧 riskcontrol.<日期>.log 兼容读）。
// 识别点代码里已有（1009 检测、CAPTCHA_BLOCK、弹窗/提示条文本），这里只做集中记录
// + 归属当前任务；任务逻辑本身不动。

/** 一条风控记录（行格式：HH:mm:ss.SSS RISKCONTROL: 账号 | 分组 | 模块 | 子任务 | 步骤 | 事件类型 | 原文案/错误码 | 处理结果） */
private data class RiskLogEntry(
    val date: String,
    val time: String,
    val account: String,
    val group: String,
    val module: String,
    val subTask: String,
    val step: String,
    val type: String,
    val detail: String,
    val result: String
)

/** 类型筛选 chips（常驻一行，带数量） */
private enum class RiskTypeFilter(val label: String) {
    ALL("全部"),
    CAPTCHA("验证码"),
    CODE_1009("1009"),
    BLOCKED("拦截"),
    TIP_BAR("提示条"),
    NEED_MANUAL("需手动");

    fun matches(entry: RiskLogEntry): Boolean = when (this) {
        ALL -> true
        CAPTCHA -> entry.type == "验证码弹窗" || entry.type == "CAPTCHA_BLOCK"
        CODE_1009 -> entry.type == "1009"
        BLOCKED -> entry.type == "拦截"
        TIP_BAR -> entry.type == "提示条"
        NEED_MANUAL -> entry.result == "需手动"
    }
}

class MiuixRiskControlLogActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            RiskControlLogContent(this)
        }
    }
}

@Composable
private fun RiskControlLogContent(activity: MiuixRiskControlLogActivity) {
    val context = LocalContext.current
    val today = GroupRoundCounter.today()
    var startDate by remember { mutableStateOf(today) }
    var endDate by remember { mutableStateOf(today) }
    // 默认：今天 + 当前账号 + 全部类型。当前账号 = 切号状态里的当前登录账号；
    // 读不到时回退到全部（不让用户以为没记录）。
    var accountFilter by remember { mutableStateOf(resolveCurrentAccountLabel() ?: "全部") }
    var groupFilter by remember { mutableStateOf("全部") }
    var resultFilter by remember { mutableStateOf("全部") }
    var keyword by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf(RiskTypeFilter.ALL) }
    var showMoreFilter by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<RiskLogEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(startDate, endDate) {
        loading = true
        entries = withContext(Dispatchers.IO) { loadRiskEntries(startDate, endDate) }
        loading = false
    }

    // 先过「其他筛选」（时间/账号/分组/处理结果/关键词），再按类型 chip 分组计数；
    // 列表再过类型 chip。计数口径与列表一致。
    val afterOtherFilters = remember(entries, accountFilter, groupFilter, resultFilter, keyword) {
        entries.filter { e ->
            (accountFilter == "全部" || e.account == accountFilter) &&
                (groupFilter == "全部" || e.group == groupFilter) &&
                (resultFilter == "全部" || e.result == resultFilter) &&
                (keyword.isBlank() ||
                    e.detail.contains(keyword, ignoreCase = true) ||
                    e.subTask.contains(keyword, ignoreCase = true) ||
                    e.module.contains(keyword, ignoreCase = true))
        }
    }
    val shown = remember(afterOtherFilters, typeFilter) {
        afterOtherFilters.filter { typeFilter.matches(it) }
    }
    val counts = remember(afterOtherFilters) {
        RiskTypeFilter.entries.associateWith { f -> afterOtherFilters.count { f.matches(it) } }
    }
    // 更多筛选里的选项只取已加载条目里实际出现的值
    val accountOptions = remember(entries) { listOf("全部") + entries.map { it.account }.distinct().sorted() }
    val groupOptions = remember(entries) { listOf("全部") + entries.map { it.group }.distinct().sorted() }
    val resultOptions = remember(entries) { listOf("全部") + entries.map { it.result }.distinct().sorted() }
    val isTodayRange = startDate == today && endDate == today

    Scaffold(
        topBar = {
            LogTopBar(
                title = "风控任务日志",
                onBack = { activity.finish() },
                actions = {
                    IconButton(onClick = { showMoreFilter = true }) {
                        Icon(
                            imageVector = Icons.Filled.FilterList,
                            contentDescription = "更多筛选",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 类型筛选 chips：常驻一行，横向滚动
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RiskTypeFilter.entries.forEach { f ->
                    RiskTypeChip(
                        label = f.label,
                        count = counts[f] ?: 0,
                        selected = typeFilter == f,
                        onClick = { typeFilter = f }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "共 ${shown.size} 条",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Spacer(Modifier.height(8.dp))
            when {
                loading -> {
                    Text(
                        text = "加载中…",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 24.dp)
                    )
                }
                shown.isEmpty() -> {
                    Text(
                        text = if (isTodayRange) "今天暂无风控记录" else "该时间段暂无风控记录",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 24.dp)
                    )
                }
                else -> {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(shown, key = { "${it.date} ${it.time} ${it.detail.hashCode()}" }) { entry ->
                            RiskLogEntryCard(entry, isTodayRange)
                        }
                    }
                }
            }
        }
    }

    if (showMoreFilter) {
        RiskMoreFilterDialog(
            startDate = startDate,
            endDate = endDate,
            accountFilter = accountFilter,
            groupFilter = groupFilter,
            resultFilter = resultFilter,
            keyword = keyword,
            accountOptions = accountOptions,
            groupOptions = groupOptions,
            resultOptions = resultOptions,
            onDismiss = { showMoreFilter = false },
            onApply = { s, e, a, g, r, k ->
                startDate = s
                endDate = e
                accountFilter = a
                groupFilter = g
                resultFilter = r
                keyword = k
                showMoreFilter = false
            }
        )
    }
}

/** 单条记录卡片：时间 + 类型 + 账号；分组/模块/子任务/步骤；原文案；处理结果 */
@Composable
private fun RiskLogEntryCard(entry: RiskLogEntry, isTodayRange: Boolean) {
    CardColumn {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isTodayRange) entry.time.substringBefore(".")
                    else "${entry.date} ${entry.time.substringBefore(".")}",
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onBackground
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = entry.type,
                    fontWeight = FontWeight.Bold,
                    color = when (entry.type) {
                        "疑似风控" -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                        else -> MiuixTheme.colorScheme.error
                    }
                )
                if (entry.account.isNotBlank()) {
                    Text(
                        text = "  ${entry.account}",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            val path = listOf(entry.group, entry.module, entry.subTask, entry.step)
                .filter { it.isNotBlank() }
                .joinToString(" / ")
            if (path.isNotBlank()) {
                Text(
                    text = path,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackground
                )
            }
            if (entry.detail.isNotBlank()) {
                Text(
                    text = entry.detail,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            Text(
                text = "处理结果：${entry.result}",
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onBackground
            )
        }
    }
}

/** 类型筛选 chip（带数量），样式与日志页 TagChip 同款；showCount=false 时只显示文字 */
@Composable
private fun RiskTypeChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit, showCount: Boolean = true) {
    val bg = if (selected) MiuixTheme.colorScheme.primaryContainer
    else MiuixTheme.colorScheme.surfaceContainer
    val fg = if (selected) MiuixTheme.colorScheme.onPrimaryContainer
    else MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = fg)
        if (showCount) {
            Text(text = count.toString(), fontSize = 11.sp, color = fg.copy(alpha = 0.7f))
        }
    }
}

/** 更多筛选弹窗：开始/结束日期、账号、分组、处理结果、关键词（日期范围最多 31 天） */
@Composable
private fun RiskMoreFilterDialog(
    startDate: String,
    endDate: String,
    accountFilter: String,
    groupFilter: String,
    resultFilter: String,
    keyword: String,
    accountOptions: List<String>,
    groupOptions: List<String>,
    resultOptions: List<String>,
    onDismiss: () -> Unit,
    onApply: (String, String, String, String, String, String) -> Unit
) {
    var s by remember { mutableStateOf(startDate) }
    var e by remember { mutableStateOf(endDate) }
    var a by remember { mutableStateOf(accountFilter) }
    var g by remember { mutableStateOf(groupFilter) }
    var r by remember { mutableStateOf(resultFilter) }
    var k by remember { mutableStateOf(keyword) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "更多筛选",
                color = MiuixTheme.colorScheme.onBackground,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = s,
                    onValueChange = { s = it },
                    label = "开始日期",
                    modifier = Modifier.weight(1f)
                )
                TextField(
                    value = e,
                    onValueChange = { e = it },
                    label = "结束日期",
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "日期格式 YYYY-MM-DD，范围最多 31 天",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            SmallTitle(text = "账号")
            RiskOptionChips(options = accountOptions, selected = a, onSelect = { a = it })
            SmallTitle(text = "分组")
            RiskOptionChips(options = groupOptions, selected = g, onSelect = { g = it })
            SmallTitle(text = "处理结果")
            RiskOptionChips(options = resultOptions, selected = r, onSelect = { r = it })
            TextField(
                value = k,
                onValueChange = { k = it },
                label = "关键词（原文案 / 子任务 / 模块）",
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 重置：回到默认（今天 + 当前账号 + 全部）
                TextButton(
                    text = "重置",
                    onClick = {
                        val today = GroupRoundCounter.today()
                        s = today
                        e = today
                        a = resolveCurrentAccountLabel() ?: "全部"
                        g = "全部"
                        r = "全部"
                        k = ""
                    },
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    text = "确定",
                    onClick = {
                        // 日期范围最多 31 天：超了就把结束日期截到开始日期 +30 天
                        val (cs, ce) = clampDateRange(s, e)
                        onApply(cs, ce, a, g, r, k)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** 一组单选 chips（横向滚动） */
@Composable
private fun RiskOptionChips(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { opt ->
            RiskTypeChip(label = opt, count = 0, selected = selected == opt, onClick = { onSelect(opt) }, showCount = false)
        }
    }
}

/** 读固定名 riskcontrol.log（按行首日期过滤范围）+ 旧按天文件兼容，新到旧返回 */
private fun loadRiskEntries(startDate: String, endDate: String): List<RiskLogEntry> {
    val out = mutableListOf<RiskLogEntry>()
    val (s, e) = clampDateRange(startDate, endDate)
    // 固定名文件：行首 yyyy-MM-dd HH:mm:ss.SSS，倒序读、按日期范围过滤
    try {
        val fixed = FileUtil.getRiskControlLogFile()
        if (fixed.exists()) {
            val lines = fixed.readLines()
            for (i in lines.indices.reversed()) {
                val entry = parseRiskLine("", lines[i]) ?: continue
                if (entry.date in s..e) out.add(entry)
            }
        }
    } catch (th: Throwable) {
        Log.printStackTrace(th)
    }
    // 旧按天文件兼容（固定名切换前的历史）
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val cal = Calendar.getInstance()
    var cur: String
    try {
        cal.time = fmt.parse(e) ?: return out
    } catch (th: Throwable) {
        Log.printStackTrace(th)
        return out
    }
    while (true) {
        cur = fmt.format(cal.time)
        if (cur < s) break
        val file = FileUtil.getRiskControlLogFile(cur)
        if (file.exists()) {
            try {
                val lines = file.readLines()
                for (i in lines.indices.reversed()) {
                    parseRiskLine(cur, lines[i])?.let { out.add(it) }
                }
            } catch (th: Throwable) {
                Log.printStackTrace(th)
            }
        }
        cal.add(Calendar.DAY_OF_MONTH, -1)
    }
    return out
}

/** 解析一行：[yyyy-MM-dd ]HH:mm:ss.SSS RISKCONTROL: 账号 | 分组 | 模块 | 子任务 | 步骤 | 事件类型 | 原文案/错误码 [诊断 X] | 处理结果 */
private fun parseRiskLine(date: String, line: String): RiskLogEntry? {
    val idx = line.indexOf("RISKCONTROL: ")
    if (idx < 0) return null
    val stamp = line.substring(0, idx).trim()
    val entryDate: String
    val time: String
    if (stamp.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}"))) {
        entryDate = stamp.substring(0, 10)
        time = stamp.substring(11)
    } else if (stamp.matches(Regex("\\d{2}:\\d{2}:\\d{2}\\.\\d{3}"))) {
        entryDate = date
        time = stamp
    } else {
        return null
    }
    val parts = line.substring(idx + "RISKCONTROL: ".length).split(" | ")
    if (parts.size != 8) return null
    return RiskLogEntry(
        date = entryDate,
        time = time,
        account = parts[0].trim(),
        group = parts[1].trim(),
        module = parts[2].trim(),
        subTask = parts[3].trim(),
        step = parts[4].trim(),
        type = parts[5].trim(),
        detail = parts[6].trim(),
        result = parts[7].trim()
    )
}

/** 当前账号标签（「账号N」）：切号状态里的当前登录账号 → accountIndex.json 查序号；读不到回 null */
private fun resolveCurrentAccountLabel(): String? {
    return try {
        val uid = AccountSwitchState.readFresh().statusUid
        if (uid.isNullOrBlank()) return null
        val indexFile: File = FileUtil.getAccountIndexFile()
        if (!indexFile.exists()) return null
        val raw = JsonUtil.parseObject(FileUtil.readFromFile(indexFile), HashMap::class.java)
        @Suppress("UNCHECKED_CAST")
        val map = raw as? Map<String, Any> ?: return null
        val idx = map[uid]?.toString()?.toDoubleOrNull()?.toInt() ?: return null
        "账号$idx"
    } catch (th: Throwable) {
        Log.printStackTrace(th)
        null
    }
}

/** 日期范围规整：格式不对回今天；结束早于开始则取开始；范围超 31 天则截到开始 +30 天 */
private fun clampDateRange(startDate: String, endDate: String): Pair<String, String> {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val today = GroupRoundCounter.today()
    return try {
        val s = fmt.parse(startDate) ?: fmt.parse(today)!!
        var e = fmt.parse(endDate) ?: s
        if (e.before(s)) e = s
        val cal = Calendar.getInstance()
        cal.time = s
        cal.add(Calendar.DAY_OF_MONTH, 30)
        if (e.after(cal.time)) e = cal.time
        fmt.format(s) to fmt.format(e)
    } catch (th: Throwable) {
        Log.printStackTrace(th)
        today to today
    }
}
