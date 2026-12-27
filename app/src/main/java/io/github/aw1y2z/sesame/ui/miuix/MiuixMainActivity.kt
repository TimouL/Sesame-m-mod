package io.github.aw1y2z.sesame.ui.miuix

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.aw1y2z.sesame.keepalive.KeepAlive
import io.github.aw1y2z.sesame.keepalive.KeepAliveStatus
import io.github.aw1y2z.sesame.keepalive.PrivilegeLadder
import io.github.aw1y2z.sesame.ui.HostBridge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.aw1y2z.sesame.R
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.AccountSwitchState
import io.github.aw1y2z.sesame.data.Agreement
import io.github.aw1y2z.sesame.data.AppConfig
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.NextExecState
import io.github.aw1y2z.sesame.data.RunType
import io.github.aw1y2z.sesame.data.ScriptRunState
import io.github.aw1y2z.sesame.data.ViewAppInfo
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.GitHubLogUploader
import io.github.aw1y2z.sesame.util.GitHubUpdateChecker
import io.github.aw1y2z.sesame.util.LanguageUtil
import io.github.aw1y2z.sesame.util.Log
import io.github.aw1y2z.sesame.util.PermissionUtil
import io.github.aw1y2z.sesame.util.Statistics
import io.github.aw1y2z.sesame.util.Statistics.DataType
import io.github.aw1y2z.sesame.util.Statistics.TimeType
import io.github.aw1y2z.sesame.util.TimeUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import io.github.aw1y2z.sesame.util.idMap.UserIdMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import kotlin.math.roundToInt

class MiuixMainActivity : MiuixBaseActivity() {

    var runTypeText by mutableStateOf("")

    /** 可观察的激活状态：HomeTab 等页面订阅它，onServiceBind/广播更新时自动重组刷新 */
    var uiRunType by mutableStateOf<RunType>(RunType.DISABLE)
    var hasPermission by mutableStateOf(false)

    /** GitHub 检测到新版：首页顶栏显示「有新版」徽标，点它应用内下载安装 */
    var hasUpdate by mutableStateOf(false)

    /** 应用内更新进行中时顶栏徽标显示的文案（如“下载中 45%”）；null 表示未在下载 */
    var updateStatusText by mutableStateOf<String?>(null)

    /** 待安装的新版 APK（下载完成待用户在对话框里点“安装”）；null 表示没有待安装的包 */
    var pendingUpdateApk by mutableStateOf<Triple<java.io.File, String, Long>?>(null)

    /** 点「有新版」：应用内下载安装（0.1989，照 XR 抓取 2.0.26；2026-12-11 改下载后弹框安装）。
     * 没拿到 APK 直链时回落到打开 Release 页；该版本已下载过时直接弹安装框、不重下。 */
    fun startAppUpdate() {
        val version = GitHubUpdateChecker.getLatestVersion()
        val downloaded = io.github.aw1y2z.sesame.util.AppUpdateInstaller
            .getDownloadedApkFile(this, version)
        if (downloaded != null) {
            pendingUpdateApk = Triple(downloaded, version ?: "", downloaded.length())
            return
        }
        val apkUrl = GitHubUpdateChecker.getLatestApkUrl()
        if (apkUrl.isNullOrEmpty()) {
            val url = GitHubUpdateChecker.getLatestReleaseUrl()
            if (!url.isNullOrEmpty()) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: Exception) {
                    Log.debug("open release: " + e)
                }
            }
            return
        }
        io.github.aw1y2z.sesame.util.AppUpdateInstaller.downloadAndInstall(
            this, apkUrl, version,
            object : io.github.aw1y2z.sesame.util.AppUpdateInstaller.Listener {
                override fun onStatus(text: String) {
                    runOnUiThread { updateStatusText = text }
                }

                override fun onFinished(ok: Boolean) {
                    runOnUiThread { updateStatusText = null }
                }

                override fun onDownloaded(apkFile: java.io.File, version: String, size: Long) {
                    runOnUiThread {
                        updateStatusText = null
                        pendingUpdateApk = Triple(apkFile, version, size)
                    }
                }
            }
        )
    }

    /** 是否已同意条款：界面与 onResume 共用同一份状态，避免两处判断不一致 */
    // 2026-12-27 用户定：跳过协议门禁，Agreement 代码块保留不删
    private var agreed by mutableStateOf(true)

    /** 统计分页：首项是「全部账号合计」，其后按账号；由 refreshStatistics() 重新读取 */
    var statisticsPages by mutableStateOf<List<StatisticsPage>>(emptyList())

    /** 统计版本号：load / 广播刷新后自增,首页 StatisticsTable 订阅它来触发重组 */
    var statisticsVersion by mutableStateOf(0)

    private val handler = Handler(Looper.getMainLooper())
    private var isClick = false
    // 标记是否已通过系统设置页请求过权限，用于 onResume 中检测用户是否已授权
    var hasRequestedPermission by mutableStateOf(false)

    /** 激活探测已重试次数,上限见 MAX_RUN_TYPE_PROBE_TIMES */
    private var runTypeProbeTimes = 0

    private lateinit var titleRunner: Runnable

    init {
        /** 激活探测:仅当状态仍为 DISABLE 才显示未激活并周期性重试,避免覆盖晚到的 onServiceBind */
        titleRunner = Runnable {
            if (ViewAppInfo.getRunType() == RunType.DISABLE) {
                runTypeProbeTimes++
                updateSubTitle(RunType.DISABLE)
                if (runTypeProbeTimes < MAX_RUN_TYPE_PROBE_TIMES) {
                    sendQueryBroadcast()
                    handler.postDelayed(titleRunner, 3000)
                }
            } else {
                runTypeProbeTimes = 0
            }
        }
    }

    companion object {
        /** 最多探测次数:每次间隔 3 秒,共约 15 秒,覆盖 XposedService 冷启动绑定晚于 Activity 的情况 */
        private const val MAX_RUN_TYPE_PROBE_TIMES = 5

        /**
         * 设备显示名:优先读 ro.product.marketname。
         * 小米/红米及多数模拟器的 ro.product.model 只是内部型号,多设备会重复。
         */
        fun getDeviceDisplayName(): String {
            try {
                val clazz = Class.forName("android.os.SystemProperties")
                val get = clazz.getMethod("get", String::class.java)
                val market = get.invoke(null, "ro.product.marketname") as? String
                if (!market.isNullOrBlank()) {
                    return market
                }
            } catch (e: Throwable) {
                // 取不到市场名就退回内部型号：显示会退化（小米/红米尤其明显），异常要留痕
                Log.debug("getDeviceDisplayName: " + e)
            }
            return Build.MODEL ?: Build.DEVICE ?: ""
        }
    }

    private val broadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (action != null) {
                when (action) {
                    "io.github.aw1y2z.sesame.mod.status" -> {
                        // 回包必须带本机已配对的令牌：缺失或对不上就是别人伪造的探活，忽略
                        val token = intent.getStringExtra("token")
                        if (token == null || token != HostBridge.getToken(context)) {
                            // 令牌对不上（装新版/清数据后宿主换了令牌）：清掉旧令牌重新配对，
                            // 否则激活显示与强制执行一直被挡（2026-12-27 根因）
                            Log.i("status reply token mismatch, re-pairing")
                            HostBridge.clearToken(context)
                            HostBridge.ensurePaired(context)
                            return
                        }
                        // 模块已被 LSPosed 启用并注入支付宝，标记为已激活
                        ViewAppInfo.setRunTypeByCode(RunType.MODEL.getCode())
                        runTypeProbeTimes = 0
                        handler.removeCallbacks(titleRunner)
                        updateSubTitle(RunType.MODEL)
                        if (isClick) {
                            ToastUtil.show(context, "芝麻粒加载状态正常")
                            isClick = false
                        }
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // runType 被模块置为 MODEL（onModuleLoaded）时立即刷新界面，无需手动加载配置
        ViewAppInfo.setRunTypeListener {
            runOnUiThread {
                handler.removeCallbacks(titleRunner)
                updateSubTitle(ViewAppInfo.getRunType())
            }
        }
        ViewAppInfo.checkRunType()
        updateSubTitle(ViewAppInfo.getRunType())
        val intentFilter = IntentFilter()
        intentFilter.addAction("io.github.aw1y2z.sesame.mod.status")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(broadcastReceiver, intentFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(broadcastReceiver, intentFilter)
        }
        setAppContent {
            // 未同意协议只渲染门禁页：此阶段不碰宿主、不读统计，已同意的用户行为完全不变
            if (agreed) {
                MainScreen(this)
            } else {
                AgreementScreen(
                    onAgree = {
                        agreed = true
                        // onResume 在未同意时提前返回，这里补一次配对、激活探测与统计读取
                        HostBridge.ensurePaired(this)
                        probeRunType()
                        checkPermissionAndRefresh()
                    },
                    onExit = { finishAffinity() }
                )
            }
        }
        // GitHub 更新检测（0.1973，照 Sesame-F/GR）：发现新版时首页横幅正中显示「有新版」
        GitHubUpdateChecker.checkUpdate {
            runOnUiThread { hasUpdate = true }
        }
    }

    override fun onResume() {
        super.onResume()
        // 界面与副作用共用同一份判断：同意状态若在运行期被改变，界面随之退回门禁页
        agreed = true // 跳过协议门禁（原 Agreement.isAccepted()，代码块保留）
        // 未同意协议前不产生任何副作用：不配对宿主、不探测激活状态、不刷统计
        if (!agreed) {
            handler.removeCallbacks(titleRunner)
            return
        }
        // 回到前台补一次配对：首次启动时宿主多半没在跑，用户开完支付宝再回来就通了
        HostBridge.ensurePaired(this)
        // 强停后重开自愈：守护只在开机/拨开关时启动，重开 mod 必须把守护拉回来，
        // 否则无障碍 root 自愈与唤醒检查都不会跑（2026-12-15 秒掉放大项）
        if (io.github.aw1y2z.sesame.data.AccountSwitchConfig.isKeepAliveEnabled()) {
            io.github.aw1y2z.sesame.keepalive.GuardService.startGuard(this)
        }
        probeRunType()
        checkPermissionAndRefresh()
    }

    /** 激活状态探测独立于存储权限：先清空旧回调，避免 titleRunner 重复累积 */
    private fun probeRunType() {
        if (RunType.DISABLE != ViewAppInfo.getRunType()) return
        handler.removeCallbacks(titleRunner)
        runTypeProbeTimes = 0
        sendQueryBroadcast()
        handler.postDelayed(titleRunner, 3000)
    }

    /**
     * 检查文件权限：已授权也要重读统计，否则从配置页或后台返回首页仍是旧值。
     */
    private fun checkPermissionAndRefresh() {
        hasRequestedPermission = false
        if (PermissionUtil.checkFilePermissions(this)) {
            hasPermission = true
            refreshStatistics()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            hasPermission = granted
            if (granted) refreshStatistics()
        }
    }

    /**
     * 重新加载统计并刷新首页。
     * <p>靠可观察的 statisticsVersion 触发重组:静态单例变化不会重组,首页会一直是 0。
     */
    fun refreshStatistics() {
        if (!hasPermission) return
        try {
            // 统计按账号分文件，界面一次读全部账号：首项是合计（默认显示），其后是各账号。
            // 不再读单例：界面进程没有「当前账号」的概念，读单例只会拿到没有归属的那一份。
            val perAccount = FileUtil.listAccountStatisticsUids().map { uid ->
                StatisticsPage(uid, statisticsAccountLabel(uid), Statistics.readFrom(uid))
            }
            val total = Statistics.aggregate(perAccount.map { it.statistics })
            statisticsPages = listOf(StatisticsPage(null, "全部合计", total)) + perAccount
            statisticsVersion++
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    fun updateSubTitle(runType: RunType) {
        uiRunType = runType
        runTypeText = when (runType) {
            RunType.DISABLE -> ViewAppInfo.getAppTitle() + "【" + getString(R.string.disable) + "】"
            RunType.MODEL -> ViewAppInfo.getAppTitle() + "【" + getString(R.string.activated) + "】"
            RunType.PACKAGE -> ViewAppInfo.getAppTitle() + "【" + getString(R.string.loading) + "】"
        }
    }

    fun sendStatus() {
        isClick = true
        HostBridge.send(this, "status", null, null, false)
    }

    /** 向支付宝进程查询本模块注入状态（不弹 Toast），由 titleRunner 周期性调用 */
    fun sendQueryBroadcast() {
        HostBridge.send(this, "status", null, null, false)
    }

    /**
     * 让注入进程整体重启（重新初始化并重挂 hook），用于必须重挂的开关如「使用新接口」；
     * 只重载 AppConfig 的 broadcastReloadConfig() 不够。
     */
    fun broadcastRestart() {
        HostBridge.send(this, "restart", null, null, false)
    }

    /** 通知支付宝进程重载共享配置（日志开关等），使开关在注入进程中即时生效 */
    fun broadcastReloadConfig() {
        HostBridge.send(this, "reloadConfig", null, null, false)
    }

    fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (e: Exception) {
            ToastUtil.show(this, "无法打开链接")
        }
    }

    fun toggleLanguage() {
        val appConfig = AppConfig.INSTANCE
        appConfig.languageSimplifiedChinese = !appConfig.languageSimplifiedChinese
        if (AppConfig.save()) {
            LanguageUtil.setLocal(this)
            recreate()
        }
    }

    fun isIconHidden(): Boolean {
        val alias = ComponentName(this, "io.github.aw1y2z.sesame.ui.MainActivityAlias")
        return packageManager.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    fun toggleHideIcon() {
        val alias = ComponentName(this, "io.github.aw1y2z.sesame.ui.MainActivityAlias")
        val state = packageManager.getComponentEnabledSetting(alias)
        val newState = if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        packageManager.setComponentEnabledSetting(alias, newState, PackageManager.DONT_KILL_APP)
    }

    override fun onPause() {
        super.onPause()
        // 离开前台即停止状态轮询，避免后台无谓广播与泄漏
        handler.removeCallbacks(titleRunner)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(titleRunner)
        try {
            unregisterReceiver(broadcastReceiver)
        } catch (e: Exception) {
            // 未注册成功时注销会抛，属正常路径，留痕即可
            Log.debug("unregisterReceiver: " + e)
        }
    }
}

/** 无特权/Shizuku 不可用时如实打开支付宝前台，并按真实结果提示 */
private fun openAlipayForeground(context: android.content.Context, okText: String) {
    try {
        val launch = context.packageManager
            .getLaunchIntentForPackage(io.github.aw1y2z.sesame.keepalive.KeepAlive.HOST_PACKAGE_NAME)
        if (launch == null) {
            ToastUtil.show(context, "冷启失败：找不到支付宝启动入口，请手动打开")
            return
        }
        context.startActivity(launch)
        ToastUtil.show(context, okText)
    } catch (e: Exception) {
        ToastUtil.show(context, "冷启失败，请手动打开支付宝")
    }
}

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun MainScreen(activity: MiuixMainActivity) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    // 0.1982：首页下拉刷新——触发更新检查（GitHubUpdateChecker）。
    // 只在首页 tab 生效；检查结果无论有无新版都会回调，好让转圈停下来。
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullRefreshState(
        refreshing = isCheckingUpdate,
        onRefresh = {
            if (selectedTab != 0 || isCheckingUpdate) return@rememberPullRefreshState
            isCheckingUpdate = true
            GitHubUpdateChecker.checkUpdateWithResult { result ->
                activity.runOnUiThread {
                    when (result) {
                        GitHubUpdateChecker.UpdateCheckResult.FOUND -> {
                            activity.hasUpdate = true
                            ToastUtil.show(context, "发现新版，点横幅查看")
                        }
                        GitHubUpdateChecker.UpdateCheckResult.UP_TO_DATE -> {
                            ToastUtil.show(context, "已是最新版")
                        }
                        GitHubUpdateChecker.UpdateCheckResult.FAILED -> {
                            ToastUtil.show(context, "检查失败，请稍后再试")
                        }
                    }
                    isCheckingUpdate = false
                }
            }
        }
    )

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    // 切回首页时刷新数据统计，避免停留在旧值
                    onClick = {
                        selectedTab = 0
                        activity.refreshStatistics()
                    },
                    icon = Icons.Filled.Home,
                    label = "首页"
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = Icons.Filled.Description,
                    label = "日志"
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = Icons.Filled.Tune,
                    label = "配置"
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = Icons.Filled.Settings,
                    label = "设置"
                )
            }
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .then(if (selectedTab == 0) Modifier.pullRefresh(pullRefreshState) else Modifier)
                .padding(padding)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                when (selectedTab) {
                    0 -> HomeTab(activity)
                    1 -> LogsTab(activity)
                    2 -> ConfigTab(activity)
                    3 -> SettingsTab(activity)
                }
            }
            // 下拉刷新指示器（只在首页显示）
            if (selectedTab == 0) {
                PullRefreshIndicator(
                    refreshing = isCheckingUpdate,
                    state = pullRefreshState,
                    modifier = Modifier.align(Alignment.TopCenter),
                    backgroundColor = MiuixTheme.colorScheme.surface,
                    contentColor = Color(0xFF2E7D32)
                )
            }
            // 新版下载完成待安装：弹确认框，用户点“安装”才装；取消后 APK 留缓存，
            // 下次点“有新版”直接再弹、不重下
            activity.pendingUpdateApk?.let { (apkFile, version, size) ->
                ConfirmDialog(
                    title = "安装新版本",
                    text = "新版本 $version 已下载完成（${"%.1f".format(size / 1024f / 1024f)} MB），现在安装吗？",
                    onConfirm = {
                        activity.pendingUpdateApk = null
                        io.github.aw1y2z.sesame.util.AppUpdateInstaller.installApk(
                            activity, apkFile,
                            object : io.github.aw1y2z.sesame.util.AppUpdateInstaller.Listener {
                                override fun onStatus(text: String) {
                                    activity.runOnUiThread { activity.updateStatusText = text }
                                }

                                override fun onFinished(ok: Boolean) {
                                    activity.runOnUiThread { activity.updateStatusText = null }
                                }

                                override fun onDownloaded(apkFile: java.io.File, version: String, size: Long) {}
                            }
                        )
                    },
                    onDismiss = { activity.pendingUpdateApk = null }
                )
            }
        }
    }
}

@Composable
fun HomeTab(activity: MiuixMainActivity) {
    val context = LocalContext.current
    // 订阅 Compose state：onServiceBind / 状态广播到达时会自动重组刷新首页状态
    val activated = activity.uiRunType == RunType.MODEL
    val version = ViewAppInfo.getAppVersion()
    var showRestartDialog by remember { mutableStateOf(false) }
    // 支付宝图标：取已装支付宝的应用图标裁圆，与激活徽标同高；没装支付宝就不显示
    val alipayIconBitmap = remember {
        try {
            val drawable = context.packageManager.getApplicationIcon(KeepAlive.HOST_PACKAGE_NAME)
            val w = drawable.intrinsicWidth.coerceAtLeast(1)
            val h = drawable.intrinsicHeight.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap
        } catch (e: Exception) {
            null
        }
    }

    // ---- 顶栏：SMM + 有新版徽标 + 支付宝图标 + 激活状态 pill，底对齐 ----
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = "SMM",
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onBackground
        )
        // 有新版：橙色徽标，点它应用内下载安装；下载中显示进度
        if (activity.hasUpdate) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = activity.updateStatusText ?: "有新版",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .background(Color(0xFFF57C00), RoundedCornerShape(percent = 50))
                    .clickable { activity.startAppUpdate() }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Spacer(Modifier.weight(1f))
        // 支付宝图标：点它弹重启对话框，重启走后台重启（控制广播）
        if (alipayIconBitmap != null) {
            Image(
                bitmap = alipayIconBitmap.asImageBitmap(),
                contentDescription = "重启支付宝",
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable { showRestartDialog = true }
            )
            Spacer(Modifier.width(8.dp))
        }
        // 激活状态 pill：只做状态显示，不跳转；固定 28dp 高，与支付宝图标同高
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(Color(0xFFE8F5E9), RoundedCornerShape(percent = 50))
                .height(28.dp)
                .padding(horizontal = 10.dp)
        ) {
            Box(
                Modifier.size(7.dp).background(
                    if (activated) Color(0xFF2E7D32)
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    CircleShape
                )
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (activated) "已激活" else "已关闭",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF2E7D32)
            )
        }
    }
    if (showRestartDialog) {
        var tierLabel by remember { mutableStateOf("检测档位中…") }
        LaunchedEffect(Unit) {
            tierLabel = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                PrivilegeLadder.tierLabel(context, true)
            }
        }
        ConfirmDialog(
            title = "重启支付宝",
            text = "当前档位：$tierLabel。支付宝活着发重启广播，死了按档位冷启；正在执行的轮次会中断。确认吗？",
            onConfirm = {
                showRestartDialog = false
                // 本 user 即时判活认 host.lock 文件锁（心跳 5 分钟一发、判死 20 分钟，
                // 退出后会假活很久）；其他 user 的锁和心跳都看不见，root/Shizuku 探
                // 进程分清「主活分身死」——以前本 user 活着就只发重启广播，分身死了
                // 永远走不到冷启（2026-12-18 手动救援补的两块之一，另一块是
                // Shizuku 档也探分身）。手动不占自动硬拉 3 次额度（不计数）。
                Thread {
                    val tier = PrivilegeLadder.tier(context, true)
                    val own = KeepAlive.ownUserId()
                    val ownAlive = io.github.aw1y2z.sesame.util.FileUtil.isHostRunning()
                    val running = PrivilegeLadder.hostRunningUsers(context)
                    val users = PrivilegeLadder.manualColdStartUsers(context)
                    val dead = (if (running != null) {
                        users.filter { it !in running }
                    } else if (ownAlive) {
                        emptyList()
                    } else {
                        listOf(own)
                    }).toMutableSet()
                    // 本 user 以文件锁为准：锁在就不冷启；锁没了就算进程还在也拉一次
                    // 服务（am startservice 对活进程无害，插件没加载时正需要它）
                    if (ownAlive) dead.remove(own) else if (own in users) dead.add(own)
                    val restartSent = if (ownAlive) {
                        HostBridge.send(context, "restart", null, null, false)
                    } else null
                    val results = dead.sorted().map { user ->
                        user to PrivilegeLadder.hardPullUser(context, user)
                    }
                    activity.runOnUiThread {
                        val initiated = results.filter {
                            it.second == PrivilegeLadder.PullResult.INITIATED
                        }.map { PrivilegeLadder.userLabel(it.first) }
                        val failed = results.filter {
                            it.second != PrivilegeLadder.PullResult.INITIATED
                        }.map { PrivilegeLadder.userLabel(it.first) }
                        val parts = mutableListOf<String>()
                        if (restartSent == true) {
                            parts += "${PrivilegeLadder.userLabel(own)}活着，重启广播已发出"
                        } else if (restartSent == false) {
                            parts += "重启广播未发出：未与支付宝配对，先打开支付宝再试"
                        }
                        if (initiated.isNotEmpty()) {
                            parts += "冷启已发起：${initiated.joinToString("、")}，等心跳验收"
                        }
                        if (failed.isNotEmpty() && tier != PrivilegeLadder.Tier.NONE) {
                            parts += "冷启失败：${failed.joinToString("、")}，请看日志"
                        }
                        when {
                            // 本 user 死了又冷启不成：如实降级打开前台，别只弹一句话
                            !ownAlive && own in dead && initiated.isEmpty() ->
                                openAlipayForeground(context, if (tier == PrivilegeLadder.Tier.NONE) {
                                    "无特权不能后台冷启，已打开支付宝前台"
                                } else {
                                    "冷启失败，已打开支付宝前台（另一边需手动打开）"
                                })
                            parts.isEmpty() -> ToastUtil.show(context, "支付宝都在跑（$tierLabel）")
                            else -> ToastUtil.show(context, parts.joinToString("；") + "（$tierLabel）")
                        }
                    }
                }.start()
            },
            onDismiss = { showRestartDialog = false }
        )
    }

    // ---- 绿色卡片：版本 + 运行环境（无大字状态、无对勾图标）----
    Box(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFFE8F5E9), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column {
            Text(
                text = "$version (${io.github.aw1y2z.sesame.BuildConfig.VERSION_CODE}) · API 102",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF2E7D32)
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(1.dp)
                    .background(Color(0xFFC8E6C9))
            )
            Spacer(Modifier.height(2.dp))
            // 运行环境三行：卡片自带 16dp 内边距，行内只补上下，不再左右补
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "SDK API", fontSize = 14.sp, color = Color(0xFF1B5E20))
                Text(
                    text = Build.VERSION.SDK_INT.toString(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF2E7D32)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "设备", fontSize = 14.sp, color = Color(0xFF1B5E20))
                Text(
                    text = MiuixMainActivity.getDeviceDisplayName(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF2E7D32)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "系统架构", fontSize = 14.sp, color = Color(0xFF1B5E20))
                Text(
                    text = Build.SUPPORTED_ABIS?.firstOrNull() ?: "",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF2E7D32)
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    // ---- 数据统计（提到保活前面）----
    SmallTitle(text = "数据统计")
    CardColumn {
        StatisticsTable(activity)
    }
    Spacer(Modifier.height(16.dp))

    // ---- 保活：标题不带齿轮（齿轮在卡片信息栏里），卡片在下面 ----
    SmallTitle(text = "保活")
    KeepAliveStatusCard(activated)
    Spacer(Modifier.height(16.dp))
}

/** 首页「数据统计」的一块：标签 + 该账号的数据；列表首项是全部账号合计 */
data class StatisticsPage(val userId: String?, val label: String, val statistics: Statistics)

@Composable
fun StatisticsTable(activity: MiuixMainActivity) {
    // 订阅 statisticsVersion：load / 广播刷新后自增,触发本表重组读取最新数据
    activity.statisticsVersion
    val pages = activity.statisticsPages
    if (pages.isEmpty()) {
        return
    }
    // 三段切换（0.1989）：点选代替左右滑动，默认选中首项（全部账号合计）。
    var selected by remember { mutableIntStateOf(0) }
    // 账号列表变了就回到首项
    LaunchedEffect(pages.size) {
        selected = 0
    }
    val current = selected.coerceIn(0, pages.size - 1)
    // 账号多时（4 个账号就是 5 段，含合计）切换条改横向滚动，每段保底宽度不挤字；
    // 账号少时平分整宽。阈值 4 段：3 账号 + 合计 = 4 段时每段仍有约 1/4 宽，够放。
    val useScroll = pages.size > 4
    Column(
        Modifier
            .fillMaxWidth()
            // 左右补 16dp：卡片( CardColumn )自带的 16dp 之外，再补上行内边距，
            // 让表格文字与「模块状态」那些行的标签左边界对齐（都是 48dp），否则整块会贴着卡片边缘更靠左
            // 上下补 16dp：卡片本身不带内边距（各部分自备留白），不补的话表头会贴住卡片上边缘
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        // 三段切换条：选中绿底白字，未选中透明
        if (useScroll) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .background(
                        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.12f),
                        RoundedCornerShape(percent = 50)
                    )
                    .padding(3.dp)
            ) {
                pages.forEachIndexed { index, page ->
                    StatisticsSegmentButton(
                        label = page.label,
                        isSelected = index == current,
                        modifier = Modifier.defaultMinSize(minWidth = 84.dp)
                    ) { selected = index }
                }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.12f),
                        RoundedCornerShape(percent = 50)
                    )
                    .padding(3.dp)
            ) {
                pages.forEachIndexed { index, page ->
                    StatisticsSegmentButton(
                        label = page.label,
                        isSelected = index == current,
                        modifier = Modifier.weight(1f)
                    ) { selected = index }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        StatisticsGrid(pages[current].statistics)
    }
}

/** 数据统计切换条里的一段：选中绿底白字，未选中透明；长名字单行截断 */
@Composable
private fun StatisticsSegmentButton(
    label: String,
    isSelected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .background(
                if (isSelected) Color(0xFF2E7D32) else Color.Transparent,
                RoundedCornerShape(percent = 50)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) Color.White
            else MiuixTheme.colorScheme.onBackground
        )
    }
}

/** 单个账号（或合计）的统计表：行=项目、列=今日/本月/今年 */
@Composable
private fun StatisticsGrid(statistics: Statistics) {
    val rows = listOf(
        "收" to listOf(DataType.COLLECTED),
        "帮" to listOf(DataType.HELPED),
        "浇" to listOf(DataType.WATERED),
        "被水" to listOf(DataType.WATEREDCOUNT),
        "浇水" to listOf(DataType.WATERINGCOUNT)
    )
    val columns = listOf(TimeType.DAY, TimeType.MONTH, TimeType.YEAR)
    val headers = listOf("今日", "本月", "今年")

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            // 首列表头“项目”（原预览就有；0.1990 之前这里是空盒子）。
            Box(Modifier.weight(1f)) {
                Text(
                    text = "项目",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontWeight = FontWeight.Medium
                )
            }
            headers.forEach { header ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    // 列标题：0.1990 由主题色 primary（显蓝）改成次要文字色——
                    // 用户反馈表头蓝色与预览不符，预览的表头是灰色次要文字。
                    Text(
                        text = header,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        rows.forEach { (label, types) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    // 行标签用 headline1：与「模块状态」等 preference 行的标题同级
                    Text(text = label, style = MiuixTheme.textStyles.headline1, color = MiuixTheme.colorScheme.onBackground)
                }
                columns.forEach { timeType ->
                    val value = types.sumOf { statistics.dataOf(timeType, it) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        // 数值按原预览：今日列黑色加粗，本月/今年列灰色常规；
                        // 数字带千分位（如 1,888）。
                        Text(
                            text = formatCount(value),
                            style = MiuixTheme.textStyles.body2,
                            color = if (timeType == TimeType.DAY)
                                MiuixTheme.colorScheme.onBackground
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontWeight = if (timeType == TimeType.DAY)
                                FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

/** 数字带千分位（如 1,888），与原预览一致。 */
private fun formatCount(value: Int): String {
    return java.text.NumberFormat.getInstance().format(value)
}

@Composable
fun LogsTab(activity: MiuixMainActivity) {
    // 上传 issue（2026-12-11）：日志首页标题后加云图标；只有 token 有值才显示，
    // 点即走关于页同款上传全部日志。token 每次重组现读，避免存完 token 后图标不出现。
    val logUploadTokenSet = AccountSwitchConfig.getGithubLogToken().isNotEmpty()
    var uploadingIssue by remember { mutableStateOf(false) }
    var showLogSettings by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "日志",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (logUploadTokenSet) {
            IconButton(
                onClick = {
                    if (uploadingIssue) return@IconButton
                    uploadingIssue = true
                    ToastUtil.show(activity, "开始上传日志…")
                    GitHubLogUploader.uploadAllLogs { _, message, _ ->
                        activity.runOnUiThread {
                            uploadingIssue = false
                            ToastUtil.show(activity, message)
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudUpload,
                    contentDescription = "上传日志到 issue",
                    tint = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        // 日志首页右上角最右侧齿轮：对话窗弹日志 2 设置项，与设置页共用同一数据
        IconButton(onClick = { showLogSettings = true }) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "日志设置",
                tint = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier.size(28.dp)
            )
        }
    }
    if (showLogSettings) {
        Dialog(onDismissRequest = { showLogSettings = false }) {
            Box(
                Modifier.fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Text("日志设置", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(8.dp))
                    LogSettingsControls()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(text = "关闭", onClick = { showLogSettings = false })
                    }
                }
            }
        }
    }

    SmallTitle(text = "分类记录")
    CardColumn {
        var forest by remember { mutableStateOf(AppConfig.INSTANCE.enableForestLog ?: true) }
        LogSwitchRow("森林记录", forest, onClick = { openLog(activity, LogType.FOREST) }) {
            forest = it
            AppConfig.INSTANCE.enableForestLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        var farm by remember { mutableStateOf(AppConfig.INSTANCE.enableFarmLog ?: true) }
        LogSwitchRow("庄园记录", farm, onClick = { openLog(activity, LogType.FARM) }) {
            farm = it
            AppConfig.INSTANCE.enableFarmLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        var goldenBeans by remember { mutableStateOf(AppConfig.INSTANCE.enableGoldenBeansLog ?: true) }
        LogSwitchRow("金豆记录", goldenBeans, onClick = { openLog(activity, LogType.GOLDENBEANS) }) {
            goldenBeans = it
            AppConfig.INSTANCE.enableGoldenBeansLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        var magicBox by remember { mutableStateOf(AppConfig.INSTANCE.enableMagicBoxLog ?: true) }
        LogSwitchRow("魔盒记录", magicBox, onClick = { openLog(activity, LogType.MAGICBOX) }) {
            magicBox = it
            AppConfig.INSTANCE.enableMagicBoxLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        var other by remember { mutableStateOf(AppConfig.INSTANCE.enableOtherLog ?: true) }
        LogSwitchRow("其他记录", other, onClick = { openLog(activity, LogType.OTHER) }) {
            other = it
            AppConfig.INSTANCE.enableOtherLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        var accountSwitch by remember { mutableStateOf(AppConfig.INSTANCE.enableAccountSwitchLog ?: true) }
        LogSwitchRow("切号记录", accountSwitch, onClick = { openLog(activity, LogType.ACCOUNTSWITCH) }) {
            accountSwitch = it
            AppConfig.INSTANCE.enableAccountSwitchLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        ArrowPreference(
            title = "会员兑换日志",
            summary = "兑换结果与可读异常，不跨天清除",
            onClick = { openLog(activity, LogType.MEMBEREXCHANGE) }
        )
        // 风控任务日志：独立文件 + 查看页，不设开关（一直记，只看不关）
        ArrowPreference(
            title = "风控任务日志",
            summary = "验证码 / 1009 / 拦截 / 提示条",
            onClick = { activity.startActivity(Intent(activity, MiuixRiskControlLogActivity::class.java)) }
        )
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "抓包与调试")
    CaptureDebugCard(activity)
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "系统记录")
    CardColumn {
        var error by remember { mutableStateOf(AppConfig.INSTANCE.enableViewErrorLog ?: true) }
        LogSwitchRow("查看异常日志", error, onClick = { openLog(activity, LogType.ERROR) }) {
            error = it
            AppConfig.INSTANCE.enableViewErrorLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
        var runtime by remember { mutableStateOf(AppConfig.INSTANCE.enableViewRuntimeLog ?: true) }
        LogSwitchRow("查看运行日志", runtime, onClick = { openLog(activity, LogType.RUNTIME) }) {
            runtime = it
            AppConfig.INSTANCE.enableViewRuntimeLog = it
            AppConfig.save()
            activity.broadcastReloadConfig() // 关开关只停记录不清历史（2026-12-15 定稿）
        }
    }
    Spacer(Modifier.height(16.dp))
}

/**
 * 抓包与调试卡（2026-12-20 确认稿）：抓包从系统记录拆出来，开关在上、
 * 日志入口在下，不再把开关和入口挤同一行。开关行只有开关本身能点，
 * 「查看抓包日志」整行进日志。端口小字只认主进程心跳里的实际监听状态，
 * 3 秒刷一次；进程没跑心跳就过期，旧地址不会留在界面上。
 */
@Composable
fun CaptureDebugCard(activity: MiuixMainActivity) {
    var debug by remember { mutableStateOf(AppConfig.INSTANCE.enableDebugLog ?: false) }
    var lan by remember { mutableStateOf(AppConfig.INSTANCE.enableLanDebug ?: false) }
    var confirmLan by remember { mutableStateOf(false) }
    var captureSummary by remember {
        mutableStateOf(io.github.aw1y2z.sesame.util.CaptureHeartbeat.summary(debug))
    }
    var httpInfo by remember {
        mutableStateOf(io.github.aw1y2z.sesame.util.CaptureHeartbeat.httpInfo())
    }
    LaunchedEffect(debug, lan) {
        while (true) {
            captureSummary = io.github.aw1y2z.sesame.util.CaptureHeartbeat.summary(debug)
            httpInfo = io.github.aw1y2z.sesame.util.CaptureHeartbeat.httpInfo()
            delay(3000)
        }
    }

    fun applyLan(value: Boolean) {
        lan = value
        AppConfig.INSTANCE.enableLanDebug = value
        AppConfig.save()
        // 宿主收到就热重绑并立刻写心跳；广播丢了也有 15 秒心跳那一轮对齐，不用重启支付宝
        activity.broadcastReloadConfig()
    }

    CardColumn {
        // 同时是 /debugHandler 的门禁：开了等于允许 PC 端打任意 RPC
        CaptureSwitchRow(
            title = "抓包记录",
            summary = AnnotatedString(captureSummary),
            checked = debug,
            onColor = MiuixTheme.colorScheme.primary
        ) {
            debug = it
            AppConfig.INSTANCE.enableDebugLog = it
            AppConfig.save()
            if (it) {
                // 副本由宿主写入，未配对时只能等它下次加载
                if (!HostBridge.isPaired(activity)) {
                    ToastUtil.show(activity, "已开启，打开支付宝后生效")
                }
            } else {
                // 关闭即撤销副本：宿主那条 reloadConfig 在未配对、宿主未运行或频控命中时都不生效
                HostBridge.revokeMirrorToken(activity)
            }
            activity.broadcastReloadConfig()
            // 关闭时**不清空** debug 日志：抓到的包是排查证据，要清空请到日志页点「删除」
        }
        CaptureSwitchRow(
            title = "局域网直达",
            summary = lanDebugSummary(debug, lan, httpInfo, MiuixTheme.colorScheme.primary),
            checked = lan,
            onColor = CaptureOrange
        ) {
            // 能打任意 RPC 的服务，不该一次误触就开到局域网：点开先确认，关掉直接关
            if (it) confirmLan = true else applyLan(false)
        }
        // 开关区和日志入口之间的分隔带（确认稿的 6px 背景色间隔）
        Box(
            Modifier.fillMaxWidth().height(6.dp)
                .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.10f))
        )
        ArrowPreference(
            title = "查看抓包日志",
            summary = "RPC / MTOP / 小程序HTTP / H5 / 原生HTTP / WebSocket",
            onClick = { openLog(activity, LogType.DEBUG) }
        )
    }

    if (confirmLan) {
        Dialog(onDismissRequest = { confirmLan = false }) {
            Box(
                Modifier.fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                    .padding(20.dp)
            ) {
                Column {
                    Text(
                        "打开局域网直达？", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "PC 调试能调用任意 RPC。打开后同网段设备都能摸到这个端口，只靠令牌拦着，令牌走明文 HTTP。",
                        fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "鉴权连续失败会自动临时拒绝。建议只在家里的网络开，用完关掉。",
                        fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.12f))
                                .clickable { confirmLan = false }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("取消", fontSize = 14.sp, color = MiuixTheme.colorScheme.onBackground)
                        }
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(CaptureOrange)
                                .clickable {
                                    confirmLan = false
                                    applyLan(true)
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("打开", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

/** 确认稿配色：局域网开着是橙色，不可用是红字；本机端口用主题蓝 */
private val CaptureOrange = Color(0xFFE07B00)
private val CaptureRed = Color(0xFFD92D20)

/**
 * 局域网直达行小字：六个稳态照确认稿文案，地址只来自新鲜心跳的实际监听。
 * 开关刚拨、宿主还没同步到时如实说同步中，不拿旧地址假装已经生效/已经关掉。
 */
private fun lanDebugSummary(
    debug: Boolean,
    lan: Boolean,
    info: io.github.aw1y2z.sesame.util.CaptureHeartbeat.HttpInfo?,
    blue: Color
): AnnotatedString {
    fun portStyle(color: Color) = SpanStyle(
        color = color, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace
    )
    if (info != null && info.present && info.state != "not_started"
        && (info.hostCaptureOn != debug || info.hostLanOn != lan)
    ) {
        return AnnotatedString("开关同步中…（最迟 15 秒，支付宝主进程还没同步到）")
    }
    if (!debug) {
        // 调试未开就写未开，不显示端口：回环控制通道虽然常驻，/debugHandler 被抓包开关挡着
        return AnnotatedString(
            if (lan) "已开，但抓包关着不生效 · 打开抓包后才监听"
            else "默认关 · PC调试未开（抓包关着）"
        )
    }
    if (info == null) {
        return buildAnnotatedString {
            if (lan) {
                withStyle(SpanStyle(color = CaptureRed, fontWeight = FontWeight.SemiBold)) {
                    append("局域网调试不可用（支付宝主进程未运行）")
                }
            } else {
                append("默认关 · 支付宝主进程未运行，PC调试没启动")
            }
        }
    }
    if (!info.present) {
        return AnnotatedString("PC调试端口未知（支付宝里还是旧版本，重启支付宝后显示）")
    }
    val subject = if (lan) "局域网调试" else "PC调试"
    when (info.state) {
        "not_started" -> return AnnotatedString(
            if (lan) "已开，支付宝登录初始化后才监听"
            else "默认关 · PC调试还没启动（支付宝登录初始化后监听）"
        )
        "token_unavailable" -> return buildAnnotatedString {
            withStyle(SpanStyle(color = CaptureRed, fontWeight = FontWeight.SemiBold)) {
                append(subject + "不可用（鉴权令牌不可用）")
            }
        }
        "bind_failed" -> return buildAnnotatedString {
            withStyle(SpanStyle(color = CaptureRed, fontWeight = FontWeight.SemiBold)) {
                append(
                    subject + "不可用（端口 " + info.preferredPort + "–" +
                        (info.preferredPort + 9) + " 都绑不上，15 秒后自动再试）"
                )
            }
        }
    }
    val rolledNote = if (info.rolled) "（" + info.preferredPort + " 被占顺延）" else ""
    if (!lan) {
        return buildAnnotatedString {
            append("默认关 · PC调试 ")
            withStyle(portStyle(blue)) { append("127.0.0.1:" + info.port) }
            append(rolledNote)
        }
    }
    return buildAnnotatedString {
        when (info.lanState) {
            "running" -> {
                withStyle(SpanStyle(color = CaptureOrange, fontWeight = FontWeight.SemiBold)) {
                    append("局域网调试已开")
                }
                append(" ")
                withStyle(portStyle(CaptureOrange)) { append(info.lanAddress + ":" + info.port) }
                // 确认稿：正常时提醒用完关，顺延时那句换成说清为什么不是首选端口
                append(if (info.rolled) rolledNote else " · 用完记得关")
            }
            "no_address" -> {
                withStyle(SpanStyle(color = CaptureRed, fontWeight = FontWeight.SemiBold)) {
                    append("局域网调试不可用（没拿到局域网地址）")
                }
                append(" · 本机仍可用")
            }
            "bind_failed" -> {
                withStyle(SpanStyle(color = CaptureRed, fontWeight = FontWeight.SemiBold)) {
                    append("局域网调试不可用（局域网地址绑不上）")
                }
                append(" · 本机仍可用")
            }
            else -> append("已开，正在监听局域网…")
        }
    }
}

/**
 * 抓包卡的开关行：只有开关本身能点，整行不进任何页面。
 * 自己画行是因为库的 SwitchPreference 小字只能纯文本、开关也换不了橙色；
 * 排版照 OriginPreferenceRow（标题 headline1、小字 body2、16dp 边距），
 * 开关照确认稿 46×27。
 */
@Composable
private fun CaptureSwitchRow(
    title: String,
    summary: AnnotatedString,
    checked: Boolean,
    onColor: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            OriginTitleText(
                text = title,
                origin = null,
                color = MiuixTheme.colorScheme.onBackground
            )
            Text(
                text = summary,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        CaptureSwitch(checked, onColor, onCheckedChange)
    }
}

@Composable
private fun CaptureSwitch(checked: Boolean, onColor: Color, onCheckedChange: (Boolean) -> Unit) {
    val track by androidx.compose.animation.animateColorAsState(
        targetValue = if (checked) onColor
        else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
        label = "captureSwitchTrack"
    )
    val thumbX by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (checked) 21.dp else 2.dp,
        label = "captureSwitchThumb"
    )
    Box(
        Modifier.size(width = 46.dp, height = 27.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(track)
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch)
    ) {
        Box(
            Modifier.offset(x = thumbX, y = 2.dp).size(23.dp)
                .clip(CircleShape).background(Color.White)
        )
    }
}

/**
 * 日志条目行：点按整行进详情，右侧开关控制是否记录；用库的 SwitchPreference 保证字体与设置页一致。
 * <p>insideMargin 覆写为 8dp（库默认 16dp）贴合原行距；它没有 onClick，外层再套一层可点区域。
 */
@Composable
fun LogSwitchRow(
    title: String,
    checked: Boolean,
    onClick: () -> Unit,
    summary: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = onCheckedChange,
            // 覆写库默认的 16dp 上下内边距，尽量贴近日志页原来的行距（左右仍是 16dp，与设置页一致）
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        // 库的 preference 行自带 clickable/ripple，会把触摸吞掉（实测套在外层的 clickable 收不到事件），
        // 所以压在它**上层**盖一层透明可点区域：只盖标题侧，右侧给开关留出 72dp，
        // 这样"点标题进日志、点开关只切开关"
        Box(
            Modifier
                .matchParentSize()
                .padding(end = 72.dp)
                .clickable(onClick = onClick)
                // 这层盖在库的 SwitchPreference 之上，miuix 0.9.4 的 semantics 合并会把下层的行标题吞掉
                // （无障碍树里读不到「森林记录」等标题），这里把标题补回语义
                .semantics { contentDescription = title }
        )
    }
}

/** 打开日志查看器(显示指定日志类型的全部条目) */
fun openLog(activity: MiuixMainActivity, logType: LogType) {
    try {
        activity.startActivity(
            Intent(activity, MiuixLogViewerActivity::class.java)
                .putExtra(LogType.EXTRA_LOG_TYPE, logType.name)
        )
    } catch (t: Throwable) {
        Log.printStackTrace(t)
    }
}

/**
 * 可左滑露出「删除」的账号行。
 * <p>miuix 0.9.4 没有滑动组件，这里用 Animatable + detectHorizontalDragGestures 自绘：
 * 内容整体左移、露出底层的删除区；同一时间只允许一行展开（由外部 revealedKey 控制）。
 * <p>行里的 ArrowPreference 自带 clickable，只消费点按、不消费移动，所以父级仍能拿到拖动事件。
 */
@Composable
private fun SwipeRevealRow(
    rowKey: String,
    revealedKey: String?,
    onRevealChange: (String?) -> Unit,
    onDelete: () -> Unit,
    content: @Composable () -> Unit
) {
    val actionWidth = 88.dp
    val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val revealed = revealedKey == rowKey

    LaunchedEffect(revealed) {
        offsetX.animateTo(if (revealed) -actionWidthPx else 0f, tween(180))
    }

    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
    ) {
        // 底层：删除操作区。只有开始左滑后才组合出来——miuix 的 preference 行本身不画背景，
        // 常驻的话会从卡片底色里透出来，看起来像「没滑动就展开」
        if (offsetX.value < -0.5f) {
            Row(
                Modifier.matchParentSize(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(actionWidth)
                        .background(Color(0xFFD93A3A))
                        .clickable {
                            onRevealChange(null)
                            onDelete()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("删除", color = Color.White)
                }
            }
        }
        // 上层：行内容，跟着手指平移
        Box(
            Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(rowKey) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-actionWidthPx, 0f))
                            }
                        },
                        onDragEnd = {
                            val shouldReveal = offsetX.value <= -actionWidthPx / 2f
                            onRevealChange(if (shouldReveal) rowKey else null)
                            scope.launch {
                                offsetX.animateTo(if (shouldReveal) -actionWidthPx else 0f, tween(180))
                            }
                        },
                        onDragCancel = {
                            val shouldReveal = offsetX.value <= -actionWidthPx / 2f
                            onRevealChange(if (shouldReveal) rowKey else null)
                            scope.launch {
                                offsetX.animateTo(if (shouldReveal) -actionWidthPx else 0f, tween(180))
                            }
                        }
                    )
                }
        ) {
            content()
        }
    }
}

/** 账号显示标签：「账号N 昵称」（昵称取 AccountSwitchConfig 里的账号名，与切号页同一来源）；昵称没有时只显示「账号N」。数据统计页与保活卡片的当前账号行共用。 */
internal fun accountDisplayLabel(uid: String): String {
    val label = UserIdMap.getAccountLabel(uid) ?: uid
    val nickname = try {
        AccountSwitchConfig.read().accountSwitchAccounts
            .firstOrNull { it.uid == uid }?.name?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }
    return if (nickname != null) "$label $nickname" else label
}

/** 数据统计分段标签（0.1990）：只用账号短名（如“天天2”），不要“账号N +
 * 昵称”那么长。来源：优先取配置里的 nickname；没起时用这两个账号用户自己
 * 的叫法兜底（天天2/天天3）；再没有退回“账号N”。 */
internal fun statisticsAccountLabel(uid: String): String {
    val nickname = try {
        AccountSwitchConfig.read().accountSwitchAccounts
            .firstOrNull { it.uid == uid }?.nickname?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }
    if (nickname != null) return nickname
    // 配置里没起短名时的兜底：用户自己定的叫法（天天2=185****1960，
    // 天天3=151****.com）。配置里起了短名就以配置为准。
    when (uid) {
        "2088022752780214" -> return "天天2"
        "2088552060320896" -> return "天天3"
    }
    return UserIdMap.getAccountLabel(uid) ?: uid
}

/** 手动执行确认框里的账号昵称：短名只掩首字（如“天天2”→“*天2”）；
 * 没短名时只显示「账号N」，不露原始登录名/uid。 */
internal fun maskedNickname(uid: String): String {
    val shortName = statisticsAccountLabel(uid)
    if (shortName.startsWith("账号")) return shortName
    if (shortName.isEmpty()) return UserIdMap.getAccountLabel(uid) ?: "账号"
    if (shortName.length > 6 && shortName.all { it.isDigit() }) {
        return UserIdMap.getAccountLabel(uid) ?: "账号"
    }
    return "*" + shortName.substring(1)
}

/** 保活卡片当前账号（0.1990）：只显示掩码登录名，即账号名括号前的那段
 * （如 name 是“151***@qq.com(151****.com)”就只显示“151***@qq.com”，
 * 中间掩码不变；不要“账号N”前缀、不要括号里的后缀）。没名字时退回“账号N”。 */
internal fun keepAliveAccountLabel(uid: String): String {
    val name = try {
        AccountSwitchConfig.read().accountSwitchAccounts
            .firstOrNull { it.uid == uid }?.name?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }
    if (name != null) {
        val beforeParen = name.substringBefore("(").trim()
        if (beforeParen.isNotEmpty()) return beforeParen
    }
    return UserIdMap.getAccountLabel(uid) ?: uid
}

/** 自动切号入口行副标题：N 个账号 · 已启用 · 当前：X · 下次 HH:MM 切 Y
 * （没定时写「下个：Y」不带时间，关了不显示下次）。
 * 下个目标：常态保持账号优先，否则用调度器已算好的下个目标（statusNextUid）。 */
private fun accountSwitchSubtitle(config: AccountSwitchConfig.Snapshot, state: AccountSwitchState): String {
    val accounts = config.accountSwitchAccounts
    val n = accounts.size
    if (!config.isAccountSwitchEnabled) return "$n 个账号 · 未启用"
    val currentName = accounts.find { it.uid == state.statusUid }?.displayName
        ?: UserIdMap.getAccountLabel(state.statusUid)
        ?: "—"
    val nextUid = config.accountSwitchFinalAccountUid.takeIf { it.isNotBlank() }
        ?: state.statusNextUid.takeIf { it.isNotBlank() }
    val nextName = nextUid?.let { uid ->
        accounts.find { it.uid == uid }?.displayName
            ?: UserIdMap.getAccountLabel(uid)
    } ?: "—"
    val nextTime = nextScheduleTimeToday(config.accountSwitchScheduleTimes)
    return if (nextTime != null) {
        "$n 个账号 · 已启用 · 当前：$currentName · 下次 $nextTime 切 $nextName"
    } else {
        "$n 个账号 · 已启用 · 当前：$currentName · 下个：$nextName"
    }
}

/** 下一个定时点（今天还没到的最近一个）：HH:mm；没有返回 null。
 * 时间格式与调度器一致（HH / HHmm / HHmmss），用同一个 TimeUtil 解析。 */
private fun nextScheduleTimeToday(times: List<String>): String? {
    val now = System.currentTimeMillis()
    var best: Long? = null
    for (time in times) {
        val cal = TimeUtil.getCalendarByTimeStr(now, time) ?: continue
        val at = cal.timeInMillis
        if (at > now && (best == null || at < best)) best = at
    }
    if (best == null) return null
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = best
    val hh = cal.get(java.util.Calendar.HOUR_OF_DAY)
    val mm = cal.get(java.util.Calendar.MINUTE)
    return "%02d:%02d".format(hh, mm)
}

/** 保活设置入口行副标题：已关闭 / 已启用 · 无障碍唤醒 / 已启用 · 闹钟唤醒 / 已启用 · 无障碍+闹钟唤醒
 * （总开关开着但两种唤醒都关了，写「已启用」）。 */
private fun keepAliveSummary(config: AccountSwitchConfig.Snapshot): String {
    if (!config.isKeepAliveEnabled) return "已关闭"
    val methods = listOfNotNull(
        if (config.isKeepAliveWakeAccessibilityEnabled) "无障碍唤醒" else null,
        if (config.isKeepAliveWakeAlarmEnabled) "闹钟唤醒" else null
    )
    return if (methods.isEmpty()) "已启用" else "已启用 · " + methods.joinToString("+")
}

@Composable
fun ConfigTab(activity: MiuixMainActivity) {
    val context = LocalContext.current
    // 当前登录账号与切号配置：切号控制器最新发布的状态账号（与保活卡片同款来源），每 3 秒刷新；
    // 账号列表用它标出当前登录行，下面的切号入口行也共用这份刷新
    var switchConfig by remember { mutableStateOf(AccountSwitchConfig.read()) }
    var switchState by remember { mutableStateOf(AccountSwitchState.readFresh()) }
    // 轮次运行状态与下次执行时间：与首页「执行中」徽标同款文件来源，每 3 秒刷新；
    // 必须放在 LaunchedEffect 前面声明，lambda 里用到的局部变量不能先引用后声明
    var scriptState by remember { mutableStateOf(ScriptRunState.readFresh()) }
    var nextExecState by remember { mutableStateOf(NextExecState.readFresh()) }
    var showExecuteDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            switchConfig = AccountSwitchConfig.read()
            switchState = AccountSwitchState.readFresh()
            scriptState = ScriptRunState.readFresh()
            nextExecState = NextExecState.readFresh()
        }
    }
    val currentUid = switchState.statusUid.takeIf { it.isNotBlank() }
    // 手动执行上次发送时间：宿主侧 execute 频控 60 秒，60 秒内连点直接提示，不发无效请求
    var lastExecuteAt by remember { mutableLongStateOf(0L) }
    // 删除账号后自增，触发重新扫描账号目录
    var refreshKey by remember { mutableIntStateOf(0) }
    val items = remember(refreshKey) {
        // (userId, 标题, 副标题)：标题固定为「账号N」保证单行不换行，昵称/账号放副标题
        val list = ArrayList<Triple<String?, String, String?>>()
        list.add(Triple(null, "默认", null))
        try {
            val dir = FileUtil.CONFIG_DIRECTORY_FILE
            dir.listFiles()?.forEach { configDir ->
                if (configDir.isDirectory) {
                    val userId = configDir.name
                    UserIdMap.loadSelf(userId)
                    val userEntity = UserIdMap.get(userId)
                    val label = UserIdMap.getAccountLabel(userId) ?: userId
                    // 副标题优先显示「昵称:账号」；新用户尚未被模块钩子同步资料（self.json 不存在）时
                    // 回退显示 userId 本身，避免空白且仍能区分账号
                    // 副标题优先显示「昵称:账号」；昵称缺失时只显示账号，不再出现字面 "null"
                    val summary = userEntity?.let { ue ->
                        ue.showName?.let { name -> "$name: ${ue.account}" } ?: (ue.account ?: userId)
                    } ?: userId
                    list.add(Triple(userId, label, summary))
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
        list
    }

    // 删除确认：只有点了左滑露出的「删除」才弹，避免误触不可恢复操作
    var pendingDelete by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    // 同一时间只允许展开一行
    var revealedUid by remember { mutableStateOf<String?>(null) }

    // 标题行：标题 + 手动执行一轮任务按钮（发 execute 控制广播，整轮、无分组限制）
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "配置",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onBackground
        )
        Spacer(Modifier.weight(1f))
        // 执行一轮：轮次运行中时变灰不可用（文字变“执行中…”）；点它先过 60 秒频控、
        // 支付宝在运行、当前有登录账号三关，都过才弹确认框
        val isRunning = scriptState.isRunning()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .background(
                    if (isRunning) Color(0xFFE0E0E0) else Color(0xFF2E7D32),
                    RoundedCornerShape(percent = 50)
                )
                .clickable {
                    if (isRunning) {
                        ToastUtil.show(context, "正在执行轮次任务，请稍候")
                        return@clickable
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastExecuteAt < 60_000) {
                        ToastUtil.show(context, "执行请求刚发过，60 秒后再试")
                        return@clickable
                    }
                    if (!FileUtil.isHostRunning()) {
                        ToastUtil.show(context, "支付宝未运行，请先打开支付宝")
                        return@clickable
                    }
                    if (currentUid.isNullOrBlank()) {
                        ToastUtil.show(context, "当前没有登录的账号")
                        return@clickable
                    }
                    showExecuteDialog = true
                }
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "手动执行一轮任务",
                tint = if (isRunning) MiuixTheme.colorScheme.onSurfaceVariantSummary else Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (isRunning) "执行中…" else "执行一轮",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isRunning) MiuixTheme.colorScheme.onSurfaceVariantSummary else Color.White
            )
        }
    }
    if (showExecuteDialog && currentUid != null) {
        val minutes = nextExecState.minutesUntil()
        val nextText = when {
            minutes > 0 -> "下次轮次任务定时计划在约 $minutes 分钟后。"
            minutes == 0L -> "下次轮次任务不到 1 分钟后就到。"
            else -> "下次轮次时间未知。"
        }
        ConfirmDialog(
            title = "手动执行一轮任务",
            text = nextText + "确认现在手动执行「${maskedNickname(currentUid)}」轮次任务吗？",
            onConfirm = {
                showExecuteDialog = false
                lastExecuteAt = System.currentTimeMillis()
                HostBridge.send(context, "execute", null, null, false)
                ToastUtil.show(context, "已发送执行请求")
            },
            onDismiss = { showExecuteDialog = false }
        )
    }

    SmallTitle(text = "配置管理")
    CardColumn {
        items.forEach { (userId, title, summary) ->
            val openSettings = {
                val intent = Intent(context, MiuixSettingsActivity::class.java)
                if (userId != null) intent.putExtra("userId", userId)
                context.startActivity(intent)
            }
            if (userId == null) {
                // 「默认」不是账号，只提供进入配置
                ArrowPreference(title = title, summary = summary, onClick = openSettings)
            } else {
                SwipeRevealRow(
                    rowKey = userId,
                    revealedKey = revealedUid,
                    onRevealChange = { revealedUid = it },
                    onDelete = {
                        revealedUid = null
                        // 宿主运行中它的注入进程会持续写账号目录，删完立刻被重建，所以直接拒绝
                        if (FileUtil.isHostRunning()) {
                            ToastUtil.show(context, "支付宝正在运行，请先在系统里强制停止支付宝，再删除账号")
                        } else {
                            pendingDelete = Triple(userId, title, summary)
                        }
                    }
                ) {
                    if (userId == currentUid) {
                        // 当前登录的账号：标题加粗 + 绿色「当前登录」徽标，点整行进配置
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { openSettings() }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MiuixTheme.colorScheme.onBackground
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "当前登录",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier
                                            .background(Color(0xFF2E7D32), RoundedCornerShape(percent = 50))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                if (!summary.isNullOrBlank()) {
                                    Text(
                                        text = summary,
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "打开",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else {
                        ArrowPreference(title = title, summary = summary, onClick = openSettings)
                    }
                }
            }
        }
    }
    pendingDelete?.let { target ->
        val display = if (target.third.isNullOrBlank()) target.second else "${target.second}（${target.third}）"
        ConfirmDialog(
            title = "删除账号",
            text = "将删除 $display 的配置、状态与备份，无法恢复。该账号下次登录时会重新出现，并从默认配置开始。",
            onConfirm = {
                pendingDelete = null
                revealedUid = null
                val deleted = FileUtil.deleteAccount(target.first)
                // 模块 App 若正持有该账号配置，卸载掉，避免继续往已删除的目录写
                ConfigV2.unload()
                refreshKey++
                ToastUtil.show(context, if (deleted) "已删除账号 ${target.second}" else "删除失败，请检查存储权限")
            },
            onDismiss = { pendingDelete = null }
        )
    }
    Spacer(Modifier.height(16.dp))

    // 模块功能：全局配置（不分账号），与上面的「按账号配置」并列放在配置页更合理
    // 自动切号入口行与保活设置入口行的副标题：用页顶每 3 秒刷新的 switchConfig/switchState
    SmallTitle(text = "模块功能")
    CardColumn {
        // 这几项原先是「按账号」存在账号配置里，现改为全局配置 AppConfig（模块级，不分账号）
        var newRpc by remember { mutableStateOf(AppConfig.INSTANCE.newRpc ?: true) }
        BooleanSwitch("使用新接口", newRpc, summary = "最低支持 v10.3.96.8100") {
            AppConfig.INSTANCE.newRpc = it
            AppConfig.save()
            newRpc = it
            // 换接口要重挂 RPC bridge，必须让注入进程整体重启（只重载配置不够）
            activity.broadcastRestart()
        }
        var showToast by remember { mutableStateOf(AppConfig.INSTANCE.showToast ?: true) }
        BooleanSwitch("气泡提示", showToast) {
            AppConfig.INSTANCE.showToast = it
            AppConfig.save()
            showToast = it
            activity.broadcastReloadConfig()
        }
        // 气泡纵向偏移：一级界面没有整数控件，用 ArrowPreference 展开输入框，输入即保存
        var toastOffsetY by remember { mutableStateOf((AppConfig.INSTANCE.toastOffsetY ?: 0).toString()) }
        var offsetExpanded by remember { mutableStateOf(false) }
        ArrowPreference(
            title = "气泡纵向偏移",
            summary = if (toastOffsetY.isEmpty()) "0 px（正数向下）" else "$toastOffsetY px（正数向下）",
            onClick = { offsetExpanded = !offsetExpanded }
        )
        if (offsetExpanded) {
            top.yukonga.miuix.kmp.basic.TextField(
                value = toastOffsetY,
                onValueChange = { text ->
                    // 只接受整数（允许开头一个负号），改完立刻写回并让注入进程重载
                    val filtered = text.filterIndexed { index, c -> c.isDigit() || (c == '-' && index == 0) }
                    toastOffsetY = filtered
                    filtered.toIntOrNull()?.let { value ->
                        AppConfig.INSTANCE.toastOffsetY = value
                        AppConfig.save()
                        activity.broadcastReloadConfig()
                    }
                },
                // 不要 label：它会作为浮动小标题显示在输入框内部（与上方行标题重复）；单位说明放到上面的 summary 里
                label = "",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        // 气泡消息前缀：多开同类模块时给气泡加个标记区分来源，输入即保存
        var toastPrefix by remember { mutableStateOf(AppConfig.INSTANCE.toastPrefix ?: "") }
        var prefixExpanded by remember { mutableStateOf(false) }
        ArrowPreference(
            title = "气泡消息前缀",
            summary = if (toastPrefix.isEmpty()) "未设置" else "当前前缀：$toastPrefix",
            onClick = { prefixExpanded = !prefixExpanded }
        )
        if (prefixExpanded) {
            top.yukonga.miuix.kmp.basic.TextField(
                value = toastPrefix,
                onValueChange = { text ->
                    toastPrefix = text
                    AppConfig.INSTANCE.toastPrefix = text
                    AppConfig.save()
                    activity.broadcastReloadConfig()
                },
                label = "",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        var enableOnGoing by remember { mutableStateOf(AppConfig.INSTANCE.enableOnGoing ?: false) }
        BooleanSwitch("开启状态栏禁删", enableOnGoing) {
            AppConfig.INSTANCE.enableOnGoing = it
            AppConfig.save()
            enableOnGoing = it
            activity.broadcastReloadConfig()
        }
        var closeCaptchaDialog by remember { mutableStateOf(AppConfig.INSTANCE.closeCaptchaDialog ?: true) }
        BooleanSwitch("屏蔽部分弹窗", closeCaptchaDialog) {
            AppConfig.INSTANCE.closeCaptchaDialog = it
            AppConfig.save()
            closeCaptchaDialog = it
            activity.broadcastReloadConfig()
        }
        // 「自动处理滑动/拼图验证」「解除登录账号数量限制」原先是基础设置页里的字段；
        // 它俩都是全局配置（值在 config_common.json，不跟账号），0.1844 搬到这里，
        // 基础里去掉（移动不复制）。行样式与自动切号入口行一致：标题 + 副标题 + 右边小开关。
        // 读写走 AccountSwitchConfig（与自动切号行同款），上面每 3 秒刷新的 switchConfig 会带回来。
        BooleanSwitch(
            "自动处理滑动/拼图验证",
            switchConfig.isAutoSlideCaptchaEnabled,
            summary = "开启后自动识别并完成滑动与拼图验证，低版本走滑动手势，新版本走拼图截图识别"
        ) {
            AccountSwitchConfig.setAutoSlideCaptchaEnabled(it)
            switchConfig = AccountSwitchConfig.read()
        }
        BooleanSwitch(
            "解除登录账号数量限制",
            switchConfig.isUnlockAccountLimitEnabled,
            summary = "开启后保留本机全部登录账号记录，不再被账号管理页清理到 5 个；不解除服务端风控限制"
        ) {
            AccountSwitchConfig.setUnlockAccountLimitEnabled(it)
            switchConfig = AccountSwitchConfig.read()
        }
        // 自动切号入口：标题 + 副标题（账号数/启用状态/当前账号/下次切换）+ 同行总开关；
        // 点开关只开关，点行进切号配置页。只有一个账号时开关置灰不可开（点之提示），
        // 但仍能进配置页；开着时账号减到 1 个则开关自动关掉写回配置。
        val switchAccounts = switchConfig.accountSwitchAccounts
        val switchEnabled = switchConfig.isAccountSwitchEnabled
        LaunchedEffect(switchEnabled, switchAccounts.size) {
            if (switchEnabled && switchAccounts.size < 2) {
                AccountSwitchConfig.setAccountSwitchEnabled(false)
                switchConfig = AccountSwitchConfig.read()
                ToastUtil.show(context, "账号不足 2 个，已自动关闭自动切号")
            }
        }
        ArrowPreference(
            title = "自动切号",
            summary = accountSwitchSubtitle(switchConfig, switchState),
            endActions = {
                Box(
                    modifier = Modifier.size(width = 44.dp, height = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Switch(
                        checked = switchEnabled,
                        onCheckedChange = {
                            AccountSwitchConfig.setAccountSwitchEnabled(it)
                            switchConfig = AccountSwitchConfig.read()
                            activity.broadcastReloadConfig()
                        },
                        enabled = switchAccounts.size >= 2
                    )
                    if (switchAccounts.size < 2) {
                        // 置灰时盖一层透明可点区域：点一下提示需要至少 2 个账号
                        Box(
                            Modifier.matchParentSize().clickable {
                                ToastUtil.show(context, "需要至少 2 个账号才能开启自动切号")
                            }
                        )
                    }
                }
            },
            onClick = { context.startActivity(Intent(context, MiuixAccountSwitchActivity::class.java)) }
        )
        // 保活设置入口：不放开关，副标题写设置摘要；点进去是原三个开关 + 权限申请行
        ArrowPreference(
            title = "保活设置",
            summary = keepAliveSummary(switchConfig),
            onClick = { context.startActivity(Intent(context, MiuixKeepAliveActivity::class.java)) }
        )
        // 功能调试入口：手动执行调试功能（目前只有取包地址测试），结果记入模块日志
        ArrowPreference(
            title = "功能调试",
            summary = "手动执行调试功能",
            onClick = { context.startActivity(Intent(context, MiuixDebugActivity::class.java)) }
        )
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
fun SettingsTab(activity: MiuixMainActivity) {
    val context = LocalContext.current

    Text(
        text = "设置",
        fontSize = 32.sp,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
    )

    SmallTitle(text = "功能设置")
    CardColumn {
        ArrowPreference(
            title = "好友统计",
            onClick = { context.startActivity(Intent(context, MiuixFriendStatsActivity::class.java)) }
        )
        ArrowPreference(
            title = "扩展功能",
            onClick = { context.startActivity(Intent(context, MiuixExtensionsActivity::class.java)) }
        )
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "系统设置")
    CardColumn {
        // 文件权限申请引导
        val hasFilePerm = activity.hasPermission
        if (!hasFilePerm) {
            ArrowPreference(
                title = "申请文件权限",
                summary = "模块需要文件权限才能正常运行",
                onClick = {
                    try {
                        PermissionUtil.checkOrRequestFilePermissions(activity)
                        activity.hasRequestedPermission = true
                    } catch (e: Exception) {
                        ToastUtil.show(context, "申请权限失败")
                    }
                }
            )
        }
        var iconHidden by remember { mutableStateOf(activity.isIconHidden()) }
        BooleanSwitch("隐藏图标", iconHidden) {
            activity.toggleHideIcon()
            iconHidden = activity.isIconHidden()
        }
        LogSettingsControls()
        var darkMode by remember { mutableStateOf(AppConfig.INSTANCE.darkMode ?: false) }
        BooleanSwitch("深色模式", darkMode) {
            AppConfig.INSTANCE.darkMode = it
            AppConfig.save()
            darkMode = it
            activity.recreate()
        }
        var followSystem by remember { mutableStateOf(AppConfig.INSTANCE.followSystem ?: true) }
        BooleanSwitch("跟随系统设置", followSystem) {
            AppConfig.INSTANCE.followSystem = it
            AppConfig.save()
            followSystem = it
            activity.recreate()
        }
        var batteryPerm by remember { mutableStateOf(AppConfig.INSTANCE.batteryPerm ?: true) }
        BooleanSwitch("为支付宝申请后台运行权限", batteryPerm) {
            AppConfig.INSTANCE.batteryPerm = it
            AppConfig.save()
            batteryPerm = it
        }
        if (batteryPerm) {
            val hasPerm = try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                pm?.isIgnoringBatteryOptimizations("com.eg.android.AlipayGphone") == true
            } catch (e: Exception) {
                false
            }
            if (!hasPerm) {
                ArrowPreference(
                    title = "立即申请权限",
                    onClick = {
                        try {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                data = Uri.parse("package:" + "com.eg.android.AlipayGphone")
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            ToastUtil.show(context, "申请权限失败")
                        }
                    }
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    SmallTitle(text = "关于")
    CardColumn {
        ArrowPreference(
            title = "关于应用",
            onClick = { context.startActivity(Intent(context, MiuixAboutActivity::class.java)) }
        )
        ArrowPreference(
            title = "更新日志",
            onClick = { context.startActivity(Intent(context, MiuixChangelogActivity::class.java)) }
        )
    }
    Spacer(Modifier.height(16.dp))

}

/** 日志 2 设置项共用控件：设置页与日志首页齿轮对话窗共用同一 AppConfig，状态一致。 */
@Composable
fun LogSettingsControls() {
    var logViewLines by remember { mutableFloatStateOf((AppConfig.INSTANCE.logViewLines ?: 500).coerceIn(100, 5000).toFloat()) }
    // 快速定位点 + 磁吸（与 AI 输出上限、施肥次数同款库机制）：轨道小圆点标
    // 500（默认）/1000/2000/5000，拖近即吸住。magnetThreshold 按量程比例算：
    // 量程 4900 的 1% ≈ 49，约半个步进（100），吸得住定位点又不拉走相邻档
    // （400/600 等照样选得到）；库默认约 2% ≈ 98 会把相邻档一起吸走，故写死 0.01f。
    SliderPreference(
        title = "日志窗口显示条数",
        summary = "日志页一次最多显示多少行（500 / 1000 / 2000 / 5000 为定位点）",
        value = logViewLines,
        valueRange = 100f..5000f,
        valueText = logViewLines.roundToInt().toString(),
        showKeyPoints = true,
        keyPoints = listOf(500f, 1000f, 2000f, 5000f),
        magnetThreshold = 0.01f,
        steps = 48,
        onValueChange = {
            logViewLines = ((it / 100f).roundToInt() * 100).coerceIn(100, 5000).toFloat()
        },
        onValueChangeFinished = {
            AppConfig.INSTANCE.logViewLines = logViewLines.roundToInt()
            AppConfig.save()
        }
    )
    var logViewByRun by remember { mutableStateOf(AppConfig.INSTANCE.logViewByRun ?: false) }
    BooleanSwitch("日志查看方式切换", logViewByRun) {
        AppConfig.INSTANCE.logViewByRun = it
        AppConfig.save()
        logViewByRun = it
    }
}

@Composable
fun BooleanSwitch(title: String, checked: Boolean, summary: String? = null, onCheckedChange: (Boolean) -> Unit) {
    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

@Composable
fun CardColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    // Card 只传 modifier：preference 行直接作为子项，行的左右缩进交给行自身的 insideMargin。
    // 之前给 Card 传 insideMargin 会把所有行整体往里缩，行自带的方形按压高亮就成了"悬在卡片里的方框"；
    // 让行顶满卡片宽度后，高亮是一条通栏色带，圆角由卡片自身裁剪处理。
    Card(modifier = modifier.fillMaxWidth()) {
        content()
    }
}
