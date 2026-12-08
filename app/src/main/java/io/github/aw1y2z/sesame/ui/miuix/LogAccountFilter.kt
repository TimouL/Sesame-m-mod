package io.github.aw1y2z.sesame.ui.miuix

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.fasterxml.jackson.core.type.TypeReference
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.entity.UserEntity
import io.github.aw1y2z.sesame.keepalive.KeepAlive
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.JsonUtil
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 日志页账号筛选（0.1948）：下拉选项与“当前账号”默认项的数据来源、持久化与选择弹窗。
 *
 * <p>数据来源全部是 UI 进程安全的文件读取，不碰 {@code UserIdMap} / {@code AlipayUser}：
 * Log.java 明确写过，UI 进程里没有 libxposed API，而 UserIdMap 引用了 ApplicationHook
 *（继承 XposedModule），触达它可能抛 NoClassDefFoundError 把界面搞崩。
 * <ul>
 * <li>账号列表：{@code accountIndex.json}（uid -> 序号，只增不改），即日志里 [账号N] 的权威映射；
 * <li>显示名：各账号的 {@code self.json}（UserEntity.UserDto），读不到时回退为“账号N”；
 * <li>当前账号：{@code AccountSwitchState.readFresh()}（调度器发布的当前账号，阶段迁移/心跳时刷新，
 * 落盘到 account_switch_state.json）→ 最近一次切换成功的目标账号 → 最新日志行里最近出现的 [账号N]。
 * </ul>
 * <p>筛选语义（严格过滤）：选具体账号时只显示正文以该账号 [账号N] 开头的行；无标签的行
 * （启动、模块版本等全局行）只在「全部」里出现。选「全部」时行为与原来完全一致。
 * <p>选择持久化：复用模块 App 私有的 SharedPreferences（与 KeepAliveStore / ConfigChangeStore
 * 同一个文件 {@code KeepAlive.PREFS_NAME}），各日志页共用同一个选择；显式选过后不再跟随当前账号变化。
 */
data class LogAccountOption(
    /** 支付宝 uid（日志里不写 uid，只用它做内部标识与持久化键） */
    val uid: String,
    /** 日志标签，如“账号2” */
    val label: String,
    /** 下拉里显示的名字，如“天天2”，读不到时等于 label */
    val displayName: String
)

object LogAccountFilter {

    /** 行首账号标签，如 [账号2] */
    private val ACCOUNT_LABEL_REGEX = Regex("""^\[(账号\d+)\]""")

    private const val KEY_SELECTED_UID = "log_account_filter_uid"
    private const val KEY_EXPLICIT = "log_account_filter_explicit"

    /**
     * 读账号列表：accountIndex.json（uid -> 序号）按序号升序，显示名取各账号 self.json。
     * 文件缺失/解析失败时返回空列表（下拉只剩「全部」），绝不抛异常。
     */
    fun loadAccountOptions(): List<LogAccountOption> {
        val indexMap = try {
            val body = FileUtil.readFromFile(FileUtil.getAccountIndexFile())
            if (body.isNullOrEmpty()) emptyMap()
            else JsonUtil.parseObject(body, object : TypeReference<Map<String, Int>>() {})
        } catch (_: Throwable) {
            emptyMap<String, Int>()
        }
        return indexMap.entries.sortedBy { it.value }.map { (uid, index) ->
            val label = "账号$index"
            LogAccountOption(uid, label, readDisplayName(uid) ?: label)
        }
    }

    /** self.json 的显示名；读不到/为空时返回 null（调用方回退为“账号N”） */
    private fun readDisplayName(uid: String): String? {
        return try {
            val body = FileUtil.readFromFile(FileUtil.getSelfIdFile(uid))
            if (body.isNullOrEmpty()) return null
            val dto = JsonUtil.parseObject(body, object : TypeReference<UserEntity.UserDto>() {})
            dto.toEntity().showName?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 定“当前账号”的 uid（默认选中项），按以下顺序取第一个能命中的：
     * ① 切号状态里调度器发布的当前账号（statusUid，阶段迁移/心跳时刷新）；
     * ② 最近一次切换成功的目标账号（result 为 ok / scheduled_ok）；
     * ③ 已加载日志里最新一行带有的 [账号N]。
     * 都命中不了返回 null（调用方默认选「全部」）。
     * <p>注意：①② 都是“机器事实”而非实时登录状态——切号状态文件只在调度器发布时更新，
     * 支付宝被手动切换/重登后它可能滞后；这时 ③ 兜底按日志现场取最近账号。见 spec 未证实项 U-1948-1。
     */
    fun resolveCurrentAccountUid(
        options: List<LogAccountOption>,
        entries: List<LogEntry>
    ): String? {
        if (options.isEmpty()) return null
        val byUid = options.associateBy { it.uid }
        try {
            val state = AccountSwitchState.readFresh()
            val statusUid = state.statusUid
            if (!statusUid.isNullOrEmpty() && byUid.containsKey(statusUid)) return statusUid
            val lastTo = state.lastSwitchTo
            val lastResult = state.lastSwitchResult
            if (!lastTo.isNullOrEmpty() &&
                (lastResult == "ok" || lastResult == "scheduled_ok") &&
                byUid.containsKey(lastTo)
            ) return lastTo
        } catch (_: Throwable) {
            // 状态文件读不到就继续走日志兜底
        }
        val byLabel = options.associateBy { it.label }
        for (e in entries.asReversed()) {
            val label = ACCOUNT_LABEL_REGEX.find(e.body)?.groupValues?.getOrNull(1) ?: continue
            val option = byLabel[label] ?: continue
            return option.uid
        }
        return null
    }

    /** 读持久化的选择：(uid, 是否用户显式选过)。uid 为 null 表示「全部」。 */
    fun readPersistedSelection(context: Context): Pair<String?, Boolean> {
        val prefs = context.getSharedPreferences(KeepAlive.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SELECTED_UID, null) to prefs.getBoolean(KEY_EXPLICIT, false)
    }

    /** 持久化一次用户选择（uid 为 null 即「全部」），同时记下“已显式选过”。 */
    fun persistSelection(context: Context, uid: String?) {
        context.getSharedPreferences(KeepAlive.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_SELECTED_UID, uid)
            .putBoolean(KEY_EXPLICIT, true)
            .apply()
    }
}

/**
 * 账号选择弹窗：样式照 ConfirmDialog.kt（Dialog + 圆角 surface + Miuix Text）。
 * 第一行是「全部」，之后按序号列各账号（显示名 + 账号N）；选中行高亮并打 ✓。
 */
@Composable
fun AccountFilterDialog(
    options: List<LogAccountOption>,
    selectedUid: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Column {
                Text(
                    text = "选择账号",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))
                AccountFilterRow(
                    label = "全部",
                    sub = "显示所有账号的日志",
                    selected = selectedUid == null,
                    onClick = { onSelect(null) }
                )
                for (option in options) {
                    AccountFilterRow(
                        label = option.displayName,
                        sub = if (option.displayName != option.label) option.label else "仅显示该账号的日志",
                        selected = selectedUid == option.uid,
                        onClick = { onSelect(option.uid) }
                    )
                }
                if (options.isEmpty()) {
                    Text(
                        text = "暂无账号记录",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountFilterRow(
    label: String,
    sub: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = label,
                fontSize = 14.sp,
                color = if (selected) MiuixTheme.colorScheme.primary
                else MiuixTheme.colorScheme.onBackground
            )
            Text(
                text = sub,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        if (selected) {
            Text(
                text = "✓",
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.primary
            )
        }
    }
}
