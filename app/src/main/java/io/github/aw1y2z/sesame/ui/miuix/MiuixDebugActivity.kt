package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.model.task.antGame.HotConfig
import io.github.aw1y2z.sesame.model.task.antGame.MiniGameVendorReporter
import io.github.aw1y2z.sesame.ui.HostBridge
import io.github.aw1y2z.sesame.util.ToastUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 功能调试页：手动执行调试功能，结果记入模块日志。
 * <p>入口：配置页「模块功能」卡里的「功能调试」行。
 */
class MiuixDebugActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            DebugPage(this)
        }
    }
}

@Composable
private fun DebugPage(activity: MiuixDebugActivity) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            LogTopBar(
                title = "功能调试",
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
            SmallTitle(text = "游戏包地址")
            CardColumn {
                ArrowPreference(
                    title = "测试取包地址",
                    summary = "调 queryAppInfoGroup 查 3 款未启动游戏的包地址，结果记入日志",
                    onClick = {
                        HostBridge.send(context, "debugQueryPackage", null, null, false)
                        ToastUtil.show(context, "已发送，稍后看日志")
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
            SmallTitle(text = "handleTask 链")
            CardColumn {
                ArrowPreference(
                    title = "测试逛一逛美团",
                    summary = "对美团任务跑 XR 的 handleTask 链（query 取 token → notify 回告完成），重拉列表核对是否 FINISHED，结果记入日志",
                    onClick = {
                        HostBridge.send(context, "debugHandleTask", null, null, "逛一逛美团领福利", false)
                        ToastUtil.show(context, "已发送，稍后看日志")
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
            SmallTitle(text = "热配置")
            // 0.1873：厂商上报（gamesapi2）热配置。文件放 mod 数据目录下的 hotconfig.json，
            // 本地推文件，不联网。
            // 0.1874 范围更正：热配置只影响下方「功能测试」里的测试按钮，绝不影响生产
            // 页面与生产轮次（生产一律用编译默认值，不读文件）。这里只读文件显示状态；
            // 点「重新读取」刷新显示；点测试按钮时再现读一次。
            var refreshTick by remember { mutableStateOf(0) }
            val hotStatus = remember(refreshTick) { HotConfig.statusText() }
            CardColumn {
                Text(
                    text = hotStatus,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
                ArrowPreference(
                    title = "重新读取热配置",
                    summary = "重新读 hotconfig.json 并刷新上方状态；热配置只影响下方测试按钮，生产轮次不受影响",
                    onClick = {
                        refreshTick++
                        ToastUtil.show(context, "已重新读取")
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
            SmallTitle(text = "功能测试")
            // 0.1874：测试厂商登录。点按钮现读热配置，按里面的参数对测试游戏跑一次
            // gamesapi2 登录（动作是 login_submit 时登录成功后再上报一次）。只测登录/
            // 上报，不跑农场、不碰黑名单、不领奖。结果显示在下方，也记进运行日志。
            // 发包不记请求体与响应体（请求体含授权码，响应含 uid/token）。
            var testResult by remember { mutableStateOf("尚未测试") }
            var testing by remember { mutableStateOf(false) }
            CardColumn {
                ArrowPreference(
                    title = "测试厂商登录",
                    summary = "按热配置对测试游戏跑一次厂商登录（login_submit 时再上报一次），结果显示在下方",
                    onClick = {
                        if (testing) return@ArrowPreference
                        testing = true
                        testResult = "测试中…"
                        Thread {
                            val hot = HotConfig.load()
                            val result = MiniGameVendorReporter.testGamesapi2Login(hot)
                            val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                .format(Date())
                            Handler(Looper.getMainLooper()).post {
                                testResult = "$stamp\n$result"
                                testing = false
                            }
                        }.start()
                    }
                )
                Text(
                    text = testResult,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
