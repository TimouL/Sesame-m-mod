package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.ui.HostBridge
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 保活设置页（设置页重构第 2 项）：原三个开关（保活服务 / 无障碍唤醒 / 闹钟唤醒）
 * + 权限申请行，从配置页搬到这里。
 * <p>入口有两处：首页保活状态卡右下角的齿轮、配置页「模块功能」卡里的「保活设置」行。
 */
class MiuixKeepAliveActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            KeepAliveSettingsPage(this)
        }
    }
}

@Composable
private fun KeepAliveSettingsPage(activity: MiuixKeepAliveActivity) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            LogTopBar(
                title = "保活设置",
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
            KeepAliveSettingsContent(onGlobalChanged = {
                HostBridge.send(context, "reloadConfig", null, null, false)
            })
        }
    }
}
