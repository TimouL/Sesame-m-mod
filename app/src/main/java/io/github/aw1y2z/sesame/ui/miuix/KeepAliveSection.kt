package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.keepalive.GuardService
import io.github.aw1y2z.sesame.keepalive.KeepAliveStatus
import io.github.aw1y2z.sesame.util.TimeUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

// ============ 保活分区（照 XR「服务」页的结构）============
// 2026-12-01（0.1841，第 2 项）：拆成两块——
//   状态卡放首页（运行环境之下、数据统计之上），齿轮在调用方「保活」标题文字后面进设置页；
//   三个开关 + 权限行放独立的保活设置页（MiuixKeepAliveActivity），
//   配置页原「保活」整块撤掉，只留一行「保活设置」入口。

/**
 * 保活状态卡：守护服务 / 支付宝心跳 / 当前唤醒方式（内容不变，每 3 秒刷新）。
 * <p>放在首页；齿轮已移到调用方的「保活」标题文字后面，卡片里不再放。
 * SmallTitle（「保活」）由调用方放。
 */
@Composable
internal fun KeepAliveStatusCard() {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(KeepAliveStatus.snapshot(context)) }
    var switchState by remember { mutableStateOf(AccountSwitchState.readFresh()) }
    var switchConfig by remember { mutableStateOf(AccountSwitchConfig.read()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            snapshot = KeepAliveStatus.snapshot(context)
            switchState = AccountSwitchState.readFresh()
            switchConfig = AccountSwitchConfig.read()
        }
    }
    // 当前账号：切号控制器最新发布的账号（statusUid）。控制器每 15 秒发一次心跳，
    // 90 秒内没更新视为调度器未运行（与切号状态卡同一口径；总开关关掉后控制器停跑，
    // 心跳随之变旧，正好对应「未运行」）。这一行跟着控制器的发布走，不单独定刷新秒数，
    // 卡片已有的 3 秒刷新把它读出来就行。控制器还没发布过时退回切号顺序第一个账号。
    val now = System.currentTimeMillis()
    val publishedUid = switchState.statusUid.takeIf { it.isNotBlank() }
    val displayUid = publishedUid ?: switchConfig.accountSwitchAccounts.firstOrNull()?.uid
    val isRunning = switchState.statusUpdatedAt > 0
        && now - switchState.statusUpdatedAt <= 90_000L
    val (accountValue, accountColor, accountUid) = when {
        displayUid == null -> Triple(
            "未登录", MiuixTheme.colorScheme.onSurfaceVariantSummary, null as String?
        )
        isRunning -> Triple(
            accountDisplayLabel(displayUid), MiuixTheme.colorScheme.onBackground, displayUid
        )
        else -> Triple(
            accountDisplayLabel(displayUid) + "（未运行）", MiuixTheme.colorScheme.error, displayUid
        )
    }
    CardColumn {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KeepAliveStatusRow(
                label = "当前账号",
                value = accountValue,
                valueColor = accountColor,
                onClick = accountUid?.let { uid ->
                    {
                        try {
                            context.startActivity(
                                Intent(context, MiuixSettingsActivity::class.java).apply {
                                    putExtra("userId", uid)
                                }
                            )
                        } catch (t: Throwable) {
                            ToastUtil.show(context, "无法打开账号配置")
                        }
                    }
                }
            )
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
}

/**
 * 保活设置页内容：提示语 + 三个带图标的开关 + 权限行。
 * <p>三个开关直接读写 AccountSwitchConfig（config_common.json 全局配置），不再走 ModelField；
 * 前置条件不满足时开关 visibly 灰掉并写明原因，点灰掉的行跳系统设置；
 * 总开关拨动立即启停守护服务，不等下一次心跳。
 * <p>调用方在开关值变化后收到 onGlobalChanged（用于通知注入进程重载配置）。
 */
@Composable
internal fun KeepAliveSettingsContent(onGlobalChanged: () -> Unit) {
    val context = LocalContext.current
    // 状态每 3 秒刷新一次（与赚现金行的统计刷新同款做法）
    var snapshot by remember { mutableStateOf(KeepAliveStatus.snapshot(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            snapshot = KeepAliveStatus.snapshot(context)
        }
    }
    // 三个开关直接读写全局配置（config_common.json），不走 ModelField
    var masterOn by remember { mutableStateOf(AccountSwitchConfig.isKeepAliveEnabled()) }
    var a11yOn by remember { mutableStateOf(AccountSwitchConfig.isKeepAliveWakeAccessibilityEnabled()) }
    var alarmOn by remember { mutableStateOf(AccountSwitchConfig.isKeepAliveWakeAlarmEnabled()) }

    fun applyMaster(value: Boolean) {
        AccountSwitchConfig.setKeepAliveEnabled(value)
        onGlobalChanged()
    }

    fun applyA11y(value: Boolean) {
        AccountSwitchConfig.setKeepAliveWakeAccessibilityEnabled(value)
        onGlobalChanged()
    }

    fun applyAlarm(value: Boolean) {
        AccountSwitchConfig.setKeepAliveWakeAlarmEnabled(value)
        onGlobalChanged()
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
            title = "保活服务",
            checked = masterOn,
            enabled = true,
            summary = "总开关：守护服务常驻 + 开机重建 + 支付宝被杀后唤醒。关掉后守护服务退出，不再唤醒。",
            onCheckedChange = {
                masterOn = it
                applyMaster(it)
                if (it) GuardService.startGuard(context) else GuardService.stopGuard(context)
            },
            onDisabledClick = null
        )
        val a11yEnabled = snapshot.accessibilityEnabled == true
        val a11yRowEnabled = masterOn && a11yEnabled
        KeepAliveSwitchRow(
            icon = Icons.Filled.Accessibility,
            title = "无障碍唤醒",
            checked = a11yOn,
            enabled = a11yRowEnabled,
            summary = when {
                !masterOn -> "需先开启保活服务"
                !a11yEnabled -> "未启用，去开启"
                else -> "唤醒时优先用无障碍服务拉起支付宝。需先在系统设置 → 无障碍中启用“smm 保活”，否则这档不生效，改走闹钟唤醒。"
            },
            onCheckedChange = {
                a11yOn = it
                applyA11y(it)
            },
            onDisabledClick = {
                if (!masterOn) ToastUtil.show(context, "请先开启保活服务")
                else openAccessibilitySettings()
            }
        )
        KeepAliveSwitchRow(
            icon = Icons.Filled.Alarm,
            title = "闹钟唤醒",
            checked = alarmOn,
            enabled = masterOn,
            summary = when {
                !masterOn -> "需先开启保活服务"
                snapshot.exactAlarmAllowed == false -> "精确闹钟未允许，已降级为非精确闹钟"
                else -> "无障碍不可用时的兜底：用精确闹钟拉起支付宝。精确闹钟权限被收回时会降级为非精确闹钟，仍可唤醒、时间不准。"
            },
            onCheckedChange = {
                alarmOn = it
                applyAlarm(it)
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

/** 状态卡里的一行：左标题、右状态值；onClick 非空时整行可点（当前账号行点进对应账号配置页）。 */
@Composable
private fun KeepAliveStatusRow(label: String, value: String, valueColor: Color, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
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
    title: String,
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
            title = title,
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
