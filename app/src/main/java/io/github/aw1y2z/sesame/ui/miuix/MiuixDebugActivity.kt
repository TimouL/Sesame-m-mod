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
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.model.task.antGame.HotConfig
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
            // 0.1873：厂商上报（gamesapi2）热配置。文件放 mod 数据目录下 config/ 子目录
            // 的 hotconfig.json，本地推文件，不联网。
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
            // 0.1874：测试厂商登录。点按钮按热配置对测试游戏跑一次 gamesapi2 登录
            // （动作是 login_submit 时登录成功后再上报一次）。只测登录/上报，不跑农场、
            // 不碰黑名单、不领奖。结果显示在下方，也记进运行日志。发包不记请求体与
            // 响应体（请求体含授权码，响应含 uid/token）。
            // 0.1875：授权码只能在支付宝进程内取，按钮改走受控通道发 debugTestLogin，
            // 支付宝进程内现读热配置并跑测试，结果写回结果文件，这里轮询读取显示。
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
                        // 0.1875：UI 进程里 AuthCodeHelper.classLoader 为 null，直接调
                        // testGamesapi2Login 永远报「取不到授权码，跳过」；改走受控通道，
                        // 让支付宝进程内跑。先记下结果文件现有的修改时间，只认比它新
                        // 的文件，避免把上一次测试的结果当成这一次的。
                        val resultFile = HotConfig.getTestResultFile()
                        val lastModBefore = if (resultFile.exists()) resultFile.lastModified() else 0L
                        HostBridge.send(context, "debugTestLogin", null, null, false)
                        Thread {
                            val deadline = System.currentTimeMillis() + 30_000L
                            var shown: String? = null
                            while (System.currentTimeMillis() < deadline) {
                                try {
                                    if (resultFile.exists() && resultFile.lastModified() > lastModBefore) {
                                        shown = resultFile.readText(Charsets.UTF_8)
                                        break
                                    }
                                } catch (e: Exception) {
                                    // 文件正被写入时读到一半就忽略，等下一次轮询
                                }
                                try {
                                    Thread.sleep(1000L)
                                } catch (e: InterruptedException) {
                                    break
                                }
                            }
                            val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                .format(Date())
                            Handler(Looper.getMainLooper()).post {
                                testResult = shown ?: "$stamp\n测试超时，请查看运行日志"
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
            SmallTitle(text = "切号")
            // 0.1950：手动执行切号任务。点一下立刻跑一轮切号，不计入当天轮次、
            // 不受轮次上限与间隔限制；按钮在该轮跑完前一直不可用，跑完自动恢复。
            // 走受控通道发 manualSwitch，支付宝进程内跑；这里轮询
            // AccountSwitchState 的 manualRoundActive 标志判断轮次何时结束。
            // 先等标志变 true（确认轮次已启动），再等它变 false（本轮跑完）。
            var manualSwitching by remember { mutableStateOf(false) }
            var manualSwitchResult by remember { mutableStateOf("") }
            CardColumn {
                ArrowPreference(
                    title = "手动执行切号任务",
                    summary = if (manualSwitching) "手动切号进行中，本轮跑完前不可用" else "立刻跑一轮切号（不计数、不受轮次上限与间隔限制），本轮跑完前按钮不可用",
                    onClick = {
                        if (manualSwitching) return@ArrowPreference
                        manualSwitching = true
                        manualSwitchResult = "手动切号进行中…"
                        HostBridge.send(context, "manualSwitch", null, null, false)
                        Thread {
                            var started = false
                            val startDeadline = System.currentTimeMillis() + 15_000L
                            while (System.currentTimeMillis() < startDeadline) {
                                try {
                                    if (AccountSwitchState.readFresh().isManualRoundActive()) {
                                        started = true
                                        break
                                    }
                                } catch (e: Exception) {
                                }
                                try {
                                    Thread.sleep(1000L)
                                } catch (e: InterruptedException) {
                                    break
                                }
                            }
                            var done = false
                            var timedOut = false
                            if (started) {
                                val doneDeadline = System.currentTimeMillis() + 2 * 60 * 60 * 1000L
                                while (System.currentTimeMillis() < doneDeadline) {
                                    try {
                                        if (!AccountSwitchState.readFresh().isManualRoundActive()) {
                                            done = true
                                            break
                                        }
                                    } catch (e: Exception) {
                                    }
                                    try {
                                        Thread.sleep(2000L)
                                    } catch (e: InterruptedException) {
                                        break
                                    }
                                }
                                if (!done) {
                                    timedOut = true
                                }
                            }
                            val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                .format(Date())
                            Handler(Looper.getMainLooper()).post {
                                manualSwitchResult = when {
                                    !started -> "$stamp\n未启动（可能切号未开启或支付宝进程未响应），请查看运行日志"
                                    timedOut -> "$stamp\n等待超时（超过 2 小时），请查看运行日志确认轮次状态"
                                    else -> "$stamp\n手动切号本轮完成（未计数）"
                                }
                                manualSwitching = false
                            }
                        }.start()
                    }
                )
                Text(
                    text = manualSwitchResult,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            SmallTitle(text = "脚本测试")
            // 0.1876：学 XR 的脚本测试。hotconfig.json 里的 testButtons 数组定义
            // 按钮（每项 {"label":"按钮文本","script":"xxx.js"}），脚本放 mod 数据
            // 目录下 config/scripts/ 文件夹（本地推文件，不联网）。点按钮发受控通道
            // debugRunScript，支付宝进程内用 QuickJS 跑脚本（桥 Sesame 可调
            // 登录/Mtop/RPC/Xlight/HTTP），结果写回结果文件，这里轮询显示。
            // 只在点按钮时跑脚本，生产轮次绝不读脚本、不跑脚本。
            val scriptButtons = remember(refreshTick) { HotConfig.load().testButtons }
            var scriptResult by remember { mutableStateOf("尚未测试") }
            var scriptTesting by remember { mutableStateOf(false) }
            CardColumn {
                if (scriptButtons.isEmpty()) {
                    Text(
                        text = "暂无脚本按钮：在 hotconfig.json 里加 testButtons 定义，例如 {\"label\":\"测试厂商登录\",\"script\":\"example-login.js\"}，再把脚本文件推到 mod 数据目录下 config/scripts/ 文件夹，点上方「重新读取热配置」刷新。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
                for (btn in scriptButtons) {
                    ArrowPreference(
                        title = btn.label,
                        summary = "运行脚本：scripts/" + btn.script,
                        onClick = {
                            if (scriptTesting) return@ArrowPreference
                            scriptTesting = true
                            scriptResult = "测试中…"
                            val resultFile = HotConfig.getScriptResultFile()
                            val lastModBefore = if (resultFile.exists()) resultFile.lastModified() else 0L
                            HostBridge.send(context, "debugRunScript", null, null, btn.script, false)
                            Thread {
                                val deadline = System.currentTimeMillis() + 60_000L
                                var shown: String? = null
                                while (System.currentTimeMillis() < deadline) {
                                    try {
                                        if (resultFile.exists() && resultFile.lastModified() > lastModBefore) {
                                            shown = resultFile.readText(Charsets.UTF_8)
                                            break
                                        }
                                    } catch (e: Exception) {
                                        // 文件正被写入时读到一半就忽略，等下一次轮询
                                    }
                                    try {
                                        Thread.sleep(1000L)
                                    } catch (e: InterruptedException) {
                                        break
                                    }
                                }
                                val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                    .format(Date())
                                Handler(Looper.getMainLooper()).post {
                                    scriptResult = shown ?: "$stamp\n测试超时，请查看运行日志"
                                    scriptTesting = false
                                }
                            }.start()
                        }
                    )
                }
                Text(
                    text = scriptResult,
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
