package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.AccountConfigProbe
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.data.RotationWaitStore
import io.github.aw1y2z.sesame.ui.HostBridge
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 账号切换顺序编辑页：上下移动调整顺序，保存后写回公共配置文件 config/config_common.json。
 *
 * 账号列表由支付宝侧读取并合并进配置文件（模块启动时自动同步），这里只负责调整顺序。
 */
class MiuixAccountOrderActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            AccountOrderScreen(this)
        }
    }
}

@Composable
fun AccountOrderScreen(activity: MiuixAccountOrderActivity) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // 进入页面时的账号快照；顺序调整在本地做，确定后一次性写回
    var accounts by remember {
        mutableStateOf(
            AccountSwitchConfig.getAccountSwitchAccounts().map { it.copy() }
        )
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "账号切换顺序",
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            AccountSwitchStatusCard()
            Spacer(Modifier.height(12.dp))
            if (accounts.isEmpty()) {
                SmallTitle(text = "暂无账号")
                Text(
                    text = "启动模块后会自动读取支付宝已登录账号；也可先在支付宝登录多个账号再回到本页。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))
            } else {
                SmallTitle(text = "切号顺序（第 1 个先执行，循环执行）")
                Text(
                    text = "行末开关决定这个账号参不参与切号：关掉的账号不切过去，一轮里也不算它；开关中途改了，下一次切号时生效",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                )
                CardColumn {
                    accounts.forEachIndexed { index, account ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${index + 1}. ${account.displayName}",
                                    style = MiuixTheme.textStyles.headline1,
                                    color = MiuixTheme.colorScheme.onBackground
                                )
                                // 轮换资格一目了然（2026-12-20）：总开关关的轮换跳过；
                                // 分组全关不算不合格，只是切过去没活干，提示一句
                                val probe = AccountConfigProbe.probe(account.uid)
                                val hint = when {
                                    !probe.configReadable -> "还没有配置（总开关按关算）· 轮换跳过"
                                    !probe.masterEnabled -> "总开关关 · 轮换跳过"
                                    !account.isSwitchEnabled() -> "切号开关关 · 轮换跳过"
                                    probe.allGroupsOff -> "分组全关 · 切过去没活干"
                                    else -> null
                                }
                                if (hint != null) {
                                    Text(
                                        text = hint,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                            // 单账号切号开关：只改本地快照，点「保存」才整体写回
                            CustomSmallSwitch(
                                checked = account.isSwitchEnabled(),
                                onCheckedChange = { checked ->
                                    val updated = account.copy()
                                    updated.setSwitchEnabled(checked)
                                    accounts = accounts.toMutableList().also { it[index] = updated }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            TextButton(text = "↑", onClick = {
                                if (index <= 0) return@TextButton
                                val tmp = accounts[index - 1]
                                accounts = accounts.toMutableList().also {
                                    it[index - 1] = accounts[index]
                                    it[index] = tmp
                                }
                            })
                            Spacer(Modifier.width(4.dp))
                            TextButton(text = "↓", onClick = {
                                if (index >= accounts.size - 1) return@TextButton
                                val tmp = accounts[index + 1]
                                accounts = accounts.toMutableList().also {
                                    it[index + 1] = accounts[index]
                                    it[index] = tmp
                                }
                            })
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(text = "保存", onClick = {
                        val saved = AccountSwitchConfig.setAccountSwitchAccounts(accounts)
                        if (saved) {
                            ToastUtil.show(context, "保存成功！")
                            activity.finish()
                        } else {
                            ToastUtil.show(context, "保存失败，请检查存储权限")
                        }
                    })
                }
            }
        }
    }
}

private fun formatClockTime(millis: Long): String =
    if (millis <= 0) "—" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

@Composable
private fun SwitchStatusRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(76.dp)
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 切号状态卡片：读调度器落盘的运行状态（account_switch_state.json），每 3 秒刷新一次。
 * 宿主进程不在时状态时间戳会停住，卡片据此提示「调度器可能未运行」，不会假装实时。
 */
@Composable
fun AccountSwitchStatusCard() {
    var config by remember { mutableStateOf(AccountSwitchConfig.read()) }
    var state by remember { mutableStateOf(AccountSwitchState.readFresh()) }
    var wait by remember { mutableStateOf(RotationWaitStore.read()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            delay(3_000)
            config = AccountSwitchConfig.read()
            state = AccountSwitchState.readFresh()
            wait = RotationWaitStore.read()
        }
    }
    val now = System.currentTimeMillis()
    val accountsByUid = config.accountSwitchAccounts.associateBy { it.uid }
    fun display(uid: String?): String {
        if (uid.isNullOrEmpty()) return "—"
        return accountsByUid[uid]?.displayName ?: uid
    }

    SmallTitle(text = "切号状态")
    CardColumn {
        if (!config.isAccountSwitchEnabled) {
            SwitchStatusRow("状态", "自动切换登录账号未开启，在设置中开启后这里显示调度状态")
        } else {
            if (config.isAccountSwitchDryRun) {
                SwitchStatusRow("模式", "演练模式（只记计划，不真正切换）")
                if (state.dryRunVirtualUid.isNotEmpty()) {
                    SwitchStatusRow("演练进度", "计划已推进到 ${display(state.dryRunVirtualUid)}")
                }
            }
            val phaseText = when (state.statusPhase) {
                "RUNNING" -> "运行中"
                "SWITCHING" -> "切换中"
                "CONFIRMING" -> "等待切换落地（对账中）"
                "ROUND_WAIT" -> "轮次等待中"
                "CAP_WAIT" -> "今日轮次已达上限，等午夜恢复"
                "WAITING_USER" -> "当前账号不在轮换内，等你点开始"
                else -> "未知"
            }
            val ageSec = if (state.statusUpdatedAt > 0) (now - state.statusUpdatedAt) / 1000 else -1L
            val ageText = when {
                ageSec < 0 -> ""
                ageSec < 10 -> "（刚刚更新）"
                ageSec <= 90 -> "（${ageSec} 秒前更新）"
                else -> "（已 ${ageSec / 60} 分钟未更新，调度器可能未运行）"
            }
            SwitchStatusRow("调度状态", phaseText + ageText)
            SwitchStatusRow("当前账号", display(state.statusUid))
            if (wait.waiting) {
                // 通知权限没开时这里就是唯一的按钮，所以状态卡也带一份
                SwitchStatusRow(
                    "等待你确认",
                    wait.reasonText() + "，不会自己切走" +
                        if (wait.hasTarget()) "；点了会切到 ${wait.targetLabel}"
                        else "；名单里现在没有能切过去的账号"
                )
                if (wait.note.isNotEmpty()) {
                    SwitchStatusRow("另外", wait.note)
                }
                if (wait.hasTarget()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(text = "开始自动切号任务", onClick = {
                            if (RotationWaitStore.requestStart(wait.uid)) {
                                HostBridge.send(context, "startRotation", null, null, false)
                                ToastUtil.show(context, "好，正在切到 ${wait.targetLabel}")
                            } else {
                                ToastUtil.show(context, "请求没存下来，请检查存储权限")
                            }
                        })
                    }
                }
            }
            if (state.statusNextUid.isNotEmpty()) {
                SwitchStatusRow("下一目标", display(state.statusNextUid))
            }
            val roundInterval = config.accountSwitchRoundIntervalMinutes
            if (state.holdEnteredAt > 0 && roundInterval > 0
                && (state.statusUid == state.roundEndUid
                    || (state.roundEndUid.isEmpty()
                        && state.statusUid == config.accountSwitchFinalAccountUid))
            ) {
                val remain = state.holdEnteredAt + roundInterval * 60_000L - now
                if (remain > 0) {
                    SwitchStatusRow("轮次等待", "轮收尾账号等待中，还剩约 ${(remain + 59_999) / 60_000} 分钟")
                }
            }
            // 全天轮次计数（应用全局一个数，按天归属）：上限 0 表示不限
            val dailyLimit = config.accountSwitchDailyRoundLimit
            val roundsToday = state.getRoundsToday(AccountSwitchState.todayKey(now))
            SwitchStatusRow(
                "今日轮次",
                if (dailyLimit > 0) "已完成 $roundsToday/$dailyLimit 轮"
                else "已完成 $roundsToday 轮（不限）"
            )
            if (state.switchDisabledUntil > now) {
                SwitchStatusRow("切号熔断", "连续失败熔断中，${formatClockTime(state.switchDisabledUntil)} 后恢复")
            }
            config.accountSwitchAccounts
                .filter { state.isQuarantined(it.uid, now) }
                .forEach { account ->
                    val reasonText =
                        if (state.getQuarantineReason(account.uid) == AccountSwitchState.REASON_MANUAL_LOGIN) {
                            "需在支付宝手动登录一次，登录后自动解除"
                        } else {
                            "连续切换失败，${formatClockTime(state.getQuarantinedUntil(account.uid))} 后解除"
                        }
                    SwitchStatusRow("已隔离", "${account.displayName}（$reasonText）")
                }
            // 关掉了切号开关的账号：不参与轮换
            val switchOffAccounts = config.accountSwitchAccounts.filter { !it.isSwitchEnabled() }
            if (switchOffAccounts.isNotEmpty()) {
                SwitchStatusRow(
                    "不参与切号",
                    switchOffAccounts.joinToString("、") { it.displayName }
                )
            }
            if (state.lastSwitchAt > 0) {
                val resultText = when {
                    state.lastSwitchResult == "ok" -> "成功"
                    state.lastSwitchResult == "scheduled_ok" -> "定时切换成功"
                    state.lastSwitchResult == "need_manual_login" -> "需手动登录"
                    state.lastSwitchResult == "method_missing" -> "切换方法缺失"
                    state.lastSwitchResult.startsWith("failed") -> "失败"
                    else -> state.lastSwitchResult
                }
                SwitchStatusRow(
                    "最近切换",
                    "${formatClockTime(state.lastSwitchAt)} " +
                        "${display(state.lastSwitchFrom)} → ${display(state.lastSwitchTo)}（$resultText）"
                )
            }
            if (state.statusEvent.isNotEmpty()) {
                SwitchStatusRow("最近事件", state.statusEvent)
            }
        }
    }
}
