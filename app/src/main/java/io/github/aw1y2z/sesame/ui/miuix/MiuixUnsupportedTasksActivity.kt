package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aw1y2z.sesame.util.UnsupportedTaskCollector
import io.github.aw1y2z.sesame.util.idMap.UserIdMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 不支持的任务清单页（0.1938）：只读，不写任何开关/黑名单。
 * <p>
 * 数据来自当前账号的 unsupported-tasks.json + 页面读时实时合并的手动黑名单
 * （见 UnsupportedTaskCollector.readForDisplay）。默认按模块折叠，点模块展开看
 * 子分类，再点子分类看具体任务；每项一行任务名 + 原因标签 + 一行小字具体情况。
 * 样式照 MiuixLogViewerActivity（Scaffold + LogTopBar + surfaceContainer 卡片）。
 */
class MiuixUnsupportedTasksActivity : MiuixBaseActivity() {

    companion object {
        /** Intent extra：要看哪个账号的清单。入口（基础分组）一定会传；不传则显示空清单。 */
        const val EXTRA_USER_ID = "userId"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 注意：这里不能用 UserIdMap.getCurrentUid() 作兜底——它是 Lombok @Getter 生成的，
        // 本工程 Lombok 只是 javac annotationProcessor，kotlinc 编译 Kotlin 时看不到它
        // （现有 .kt 文件一处都不调它）。入口（基础分组）一定会传 userId；缺省只作兜底，
        // readForDisplay(null) 返回空清单，不会崩。
        val userId = intent.getStringExtra(EXTRA_USER_ID)
        setAppContent {
            UnsupportedTasksScreen(this, userId)
        }
    }
}

private fun formatUpdatedAt(millis: Long): String {
    if (millis <= 0L) return "未更新"
    val now = Calendar.getInstance()
    val t = Calendar.getInstance().apply { timeInMillis = millis }
    val sameDay = now.get(Calendar.YEAR) == t.get(Calendar.YEAR)
            && now.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)
    val fmt = if (sameDay) SimpleDateFormat("HH:mm", Locale.getDefault())
    else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
    return (if (sameDay) "今天 " else "") + fmt.format(Date(millis))
}

private fun formatDay(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(millis))
}

/** 原因标签颜色（只用主题自带角色，深浅色都可用）。@Composable：MiuixTheme.colorScheme 是组合上下文属性。 */
@Composable
private fun reasonColors(reason: String): Pair<Color, Color> {
    val scheme = MiuixTheme.colorScheme
    return when (reason) {
        UnsupportedTaskCollector.REASON_BLACKLIST ->
            scheme.error.copy(alpha = 0.12f) to scheme.error
        UnsupportedTaskCollector.REASON_PENDING ->
            scheme.primary.copy(alpha = 0.12f) to scheme.primary
        UnsupportedTaskCollector.REASON_NOACTION ->
            scheme.primaryContainer to scheme.onPrimaryContainer
        else ->
            scheme.surfaceContainer to scheme.onSurfaceVariantSummary
    }
}

@Composable
fun UnsupportedTasksScreen(activity: MiuixUnsupportedTasksActivity, userId: String?) {
    var data by remember(userId) { mutableStateOf<UnsupportedTaskCollector.DisplayData?>(null) }
    var expandedModules by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedSubs by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 只读一次快照：页面打开时读文件 + 合并黑名单；轮末写盘后重进页面即看到新版。
    LaunchedEffect(userId) {
        data = withContext(Dispatchers.IO) { UnsupportedTaskCollector.readForDisplay(userId) }
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "不支持的任务",
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        val snapshot = data
        Column(Modifier.fillMaxSize().padding(padding)) {
            // ── 页头说明 ──────────────────────────────────────────────
            val accountLabel = userId?.let { UserIdMap.getAccountLabel(it) }?.takeIf { it.isNotEmpty() }
            Text(
                text = "仅清单，不影响任何模块运行"
                        + (accountLabel?.let { " · $it" } ?: "")
                        + (snapshot?.let { " · 共 ${it.total} 项" } ?: ""),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (snapshot == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "加载中…",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            } else if (snapshot.total == 0 && snapshot.resolved.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "暂无不支持的任务",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(snapshot.modules, key = { it.code }) { module ->
                        ModuleCard(
                            module = module,
                            expanded = expandedModules.contains(module.code),
                            expandedSubs = expandedSubs,
                            onToggleModule = {
                                expandedModules = if (expandedModules.contains(module.code)) {
                                    expandedModules - module.code
                                } else {
                                    expandedModules + module.code
                                }
                            },
                            onToggleSub = { subKey ->
                                expandedSubs = if (expandedSubs.contains(subKey)) {
                                    expandedSubs - subKey
                                } else {
                                    expandedSubs + subKey
                                }
                            }
                        )
                    }
                    // ── 最近解决 ──────────────────────────────────────
                    if (snapshot.resolved.isNotEmpty()) {
                        item(key = "resolved") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MiuixTheme.colorScheme.surfaceContainer)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "最近解决（${snapshot.resolved.size} 项）",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(6.dp))
                                snapshot.resolved.forEach { entry ->
                                    TaskRow(entry, resolvedAt = entry.lastSeen)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 一个模块一张卡：默认折叠，点开看子分类。 */
@Composable
private fun ModuleCard(
    module: UnsupportedTaskCollector.DisplayModule,
    expanded: Boolean,
    expandedSubs: Set<String>,
    onToggleModule: () -> Unit,
    onToggleSub: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(12.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onToggleModule() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = module.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "更新于 ${formatUpdatedAt(module.updatedAt)}",
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Text(
                    text = "  ${module.count} 项 ${if (expanded) "▾" else "▸"}",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        if (expanded) {
            if (module.subs.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "暂无已确认的不支持任务",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            } else {
                module.subs.forEach { sub ->
                    val subKey = module.code + "/" + sub.name
                    val subExpanded = expandedSubs.contains(subKey)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onToggleSub(subKey) },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sub.name,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary
                        )
                        Text(
                            text = "${sub.entries.size} 项 ${if (subExpanded) "▾" else "▸"}",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                    if (subExpanded) {
                        sub.entries.forEach { entry ->
                            TaskRow(entry, resolvedAt = 0L)
                        }
                    }
                }
            }
        }
    }
}

/** 一行任务：任务名 + 原因标签（+ 本轮新增徽）+ 一行小字具体情况。 */
@Composable
private fun TaskRow(entry: UnsupportedTaskCollector.DisplayEntry, resolvedAt: Long) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.title,
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            if (entry.isNew) {
                Text(
                    text = "本轮新增",
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MiuixTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            val (tagBg, tagFg) = reasonColors(entry.reason)
            Text(
                text = UnsupportedTaskCollector.reasonLabel(entry.reason),
                fontSize = 11.sp,
                color = tagFg,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(tagBg)
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        if (entry.detail.isNotBlank()) {
            Text(
                text = entry.detail,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        val seenText = when {
            resolvedAt > 0L -> "解决于 ${formatUpdatedAt(resolvedAt)}"
            entry.firstSeen > 0L -> buildString {
                append("首次 ${formatDay(entry.firstSeen)}")
                if (entry.lastSeen > entry.firstSeen) append(" · 最近 ${formatDay(entry.lastSeen)}")
            }
            else -> ""
        }
        if (seenText.isNotEmpty()) {
            Text(
                text = seenText,
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}
