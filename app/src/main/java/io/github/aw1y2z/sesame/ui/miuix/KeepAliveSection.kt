package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.unit.sp
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.data.ScriptRunState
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
 * 保活状态卡（0.1989 首页重新设计）：白卡块包起来，顶部是浅绿底的账号栏，
 * 下面是两行保活小结 + 齿轮。
 * <p>账号栏（约 40dp）：头像 + 大字账号名 + “当前账号” + 脚本状态徽标 + 箭头，
 * 点整条进对应账号的设置页。徽标是脚本执行状态（执行中/待机中/未登录/已关闭），
 * 只做状态显示，不跳转；不是保活服务状态——保活状态在下面两行里。
 * 执行中是瞬时的（任务在跑的那几秒到几分钟），平时大多是待机中（正常态）。
 * <p>信息栏（约 58dp，约为账号栏的 3/2）：第一行守护服务 + 唤醒方式，
 * 第二行支付宝心跳；右边齿轮进保活设置页。
 * <p>内容每 3 秒刷新。
 */
@Composable
internal fun KeepAliveStatusCard(activated: Boolean) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(KeepAliveStatus.snapshot(context)) }
    var switchState by remember { mutableStateOf(AccountSwitchState.readFresh()) }
    var switchConfig by remember { mutableStateOf(AccountSwitchConfig.read()) }
    var scriptState by remember { mutableStateOf(ScriptRunState.readFresh()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            snapshot = KeepAliveStatus.snapshot(context)
            switchState = AccountSwitchState.readFresh()
            switchConfig = AccountSwitchConfig.read()
            scriptState = ScriptRunState.readFresh()
        }
    }
    // 当前账号：切号控制器最新发布的账号（statusUid）。控制器每 15 秒发一次心跳，
    // 90 秒内没更新视为调度器未运行；控制器还没发布过时退回切号顺序第一个账号。
    val publishedUid = switchState.statusUid.takeIf { it.isNotBlank() }
    val displayUid = publishedUid ?: switchConfig.accountSwitchAccounts.firstOrNull()?.uid
    val accountName = displayUid?.let { keepAliveAccountLabel(it) } ?: "未登录"
    // 脚本状态徽标：执行中（绿）与非执行中（灰）颜色区分，文字区分具体状态。
    val (scriptBadge, scriptBadgeBg, scriptBadgeText) = when {
        !activated -> Triple(
            "已关闭", Color(0xFFE0E0E0), MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        displayUid == null -> Triple(
            "未登录", Color(0xFFE0E0E0), MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        scriptState.isRunning() -> Triple("执行中", Color(0xFF2E7D32), Color.White)
        else -> Triple(
            "待机中", Color(0xFFE0E0E0), MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
    // 保活小结第一行：守护服务 + 唤醒方式
    val guardText = when {
        !snapshot.masterOn -> "已关闭"
        snapshot.guardAlive -> "运行中"
        else -> "未运行"
    }
    // 只显示本 user：另一边的守护有它自己的状态，这边收不到它的心跳（2026-12-18）
    val summaryLine1 = when {
        snapshot.rotationWait.waiting && snapshot.moduleMasterOn == false ->
            "保活未运行 · 原因：当前账号不在轮换内，等待开始自动切号"
        snapshot.moduleMasterOn == false -> "保活未运行 · 原因：总开关已关闭"
        snapshot.moduleMasterOn == null -> "保活未运行 · 原因：总开关状态未知"
        else -> "保活$guardText · ${KeepAliveStatus.wakeMethodLabel(snapshot)}"
    }
    // 保活小结第二行：本 user 支付宝心跳
    val summaryLine2 = if (snapshot.rotationWait.waiting) {
        // 等待期间心跳必然旧，写心跳只会让人以为死了；如实说在等什么
        snapshot.rotationWait.reasonText() + "，不会自己切走 · 点通知里的「开始自动切号任务」才切"
    } else if (snapshot.lastAlipaySeen > 0) {
        "心跳 " + (if (snapshot.ownUserId == 999) "分身" else "主应用") +
            keepAliveHeartbeatText(snapshot.lastAlipaySeen)
    } else {
        "尚未收到心跳"
    }
    val openAccountSettings: () -> Unit = {
        val uid = displayUid
        if (uid == null) {
            ToastUtil.show(context, "未登录")
        } else {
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
    val openKeepAliveSettings: () -> Unit = {
        try {
            context.startActivity(Intent(context, MiuixKeepAliveActivity::class.java))
        } catch (t: Throwable) {
            ToastUtil.show(context, "无法打开保活设置")
        }
    }
    CardColumn {
        Column(Modifier.fillMaxWidth()) {
            // ---- 账号栏：浅绿底（与顶部绿色卡片同色），约 40dp ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE8F5E9))
                    .clickable { openAccountSettings() }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 头像：账号名首字
                Box(
                    Modifier
                        .size(28.dp)
                        .background(Color(0xFF2E7D32), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = accountName.firstOrNull()?.toString() ?: "?",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = accountName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1B5E20)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "当前账号",
                    fontSize = 11.sp,
                    color = Color(0xFF2E7D32)
                )
                Spacer(Modifier.weight(1f))
                // 脚本状态徽标（只做状态显示，不跳转）
                Text(
                    text = scriptBadge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = scriptBadgeText,
                    modifier = Modifier
                        .background(scriptBadgeBg, RoundedCornerShape(percent = 50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "›",
                    fontSize = 15.sp,
                    color = Color(0xFF2E7D32)
                )
            }
            // ---- 信息栏：两行小结 + 齿轮，约 58dp ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = summaryLine1,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = summaryLine2,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                Box(
                    Modifier
                        .size(36.dp)
                        .clickable { openKeepAliveSettings() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "保活设置",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "›",
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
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

/** 状态卡里的心跳行：绝对时间 + 距今多久 */
private fun keepAliveHeartbeatText(lastSeen: Long): String {
    if (lastSeen <= 0) return "无"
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
