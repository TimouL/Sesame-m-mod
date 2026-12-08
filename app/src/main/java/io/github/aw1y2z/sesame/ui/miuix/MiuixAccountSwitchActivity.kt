package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.model.normal.base.BaseModel
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 自动切号配置页（设置页重构第 1 项）。
 * <p>原来放在基础设置页里的 7 个切号字段搬到这里；总开关不重复放（只在配置页
 * 「模块功能」卡里的「自动切号」入口行上）。本页放：演练模式、两个间隔、
 * 全天轮次上限、常态账号、定时 +「账号切换顺序」行（进现有顺序页）。
 * <p>字段全是全局配置（值在 config_common.json），改动即时写盘，不走账号配置
 * 的落盘流程；退出时只提示一句「全局配置已保存」（与三级页同款）。
 */
class MiuixAccountSwitchActivity : MiuixBaseActivity() {

    /** 本页是否改过全局字段（值已即时写进公共配置文件） */
    internal var globalChanged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            AccountSwitchContent(this)
        }
    }

    override fun onBackPressed() {
        save()
        super.onBackPressed()
    }

    /** 顶部返回按钮与系统返回统一入口：先提示保存再退出。 */
    fun saveAndFinish() {
        save()
        finish()
    }

    fun save() {
        if (globalChanged) {
            globalChanged = false
            ToastUtil.show(this, "全局配置已保存")
        }
    }
}

@Composable
private fun AccountSwitchContent(activity: MiuixAccountSwitchActivity) {
    val context = LocalContext.current
    // 配置每 3 秒刷新一次（与切号状态卡同款做法）：顺序页改完账号回来能立即看到，
    // 账号减到 1 个时下面的自动关闭也能及时触发。
    var config by remember { mutableStateOf(AccountSwitchConfig.read()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            config = AccountSwitchConfig.read()
        }
    }
    // 开着时账号减到 1 个 → 开关自动关掉写回配置（入口行也做同一道检查，双保险）。
    val enabled = config.isAccountSwitchEnabled
    val accountCount = config.accountSwitchAccounts.size
    LaunchedEffect(enabled, accountCount) {
        if (enabled && accountCount < 2) {
            AccountSwitchConfig.setAccountSwitchEnabled(false)
            config = AccountSwitchConfig.read()
            ToastUtil.show(context, "账号不足 2 个，已自动关闭自动切号")
        }
    }
    // 账号列表一变就重建字段行：常态账号的选项与账号顺序行的摘要都依赖这份列表，
    // 顺序页改完回来不重建会显示旧列表。
    val accountsKey = config.accountSwitchAccounts.joinToString(",") { it.uid }
    // 账号顺序行摘要：账号数 + 前两个账号名（不用字段默认的 uid JSON，不好看）
    val accountsSummary = run {
        val accounts = config.accountSwitchAccounts
        if (accounts.isEmpty()) "暂无账号"
        else {
            val head = accounts.take(2).joinToString("、") { it.displayName }
            if (accounts.size > 2) "$head 等 ${accounts.size} 个账号" else head
        }
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "自动切号",
                onBack = { activity.saveAndFinish() }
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
            key(accountsKey) {
                CardColumn {
                    // 演练模式
                    FieldItem(
                        field = BaseModel.getAccountSwitchDryRun(),
                        onGlobalChanged = { activity.globalChanged = true }
                    )
                    // 切号等待间隔
                    FieldItem(
                        field = BaseModel.getAccountSwitchIntervalMinutes(),
                        onGlobalChanged = { activity.globalChanged = true }
                    )
                    // 切号轮次间隔
                    FieldItem(
                        field = BaseModel.getAccountSwitchRoundIntervalMinutes(),
                        onGlobalChanged = { activity.globalChanged = true }
                    )
                    // 全天切号轮次上限
                    FieldItem(
                        field = BaseModel.getAccountSwitchDailyRoundLimit(),
                        onGlobalChanged = { activity.globalChanged = true }
                    )
                    // 常态保持账号
                    FieldItem(
                        field = BaseModel.getAccountSwitchFinalAccountUid(),
                        onGlobalChanged = { activity.globalChanged = true }
                    )
                    // 定时
                    FieldItem(
                        field = BaseModel.getAccountSwitchScheduleTimes(),
                        onGlobalChanged = { activity.globalChanged = true }
                    )
                    // 账号切换顺序：点行进现有顺序页
                    FieldItem(
                        field = BaseModel.getAccountSwitchAccounts(),
                        onGlobalChanged = { activity.globalChanged = true },
                        summaryOverride = accountsSummary
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
