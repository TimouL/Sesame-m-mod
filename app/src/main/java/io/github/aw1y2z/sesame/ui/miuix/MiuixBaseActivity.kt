package io.github.aw1y2z.sesame.ui.miuix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import io.github.aw1y2z.sesame.data.AppConfig
import io.github.aw1y2z.sesame.data.ConfigPreload
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.ViewAppInfo
import io.github.aw1y2z.sesame.keepalive.ConfigChangeStore
import io.github.aw1y2z.sesame.keepalive.KeepAlive
import io.github.aw1y2z.sesame.util.LanguageUtil
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

open class MiuixBaseActivity: AppCompatActivity() {

    /**
    * 0.1945：宿主进程改了配置后的版本号。收到 CONFIG_CHANGED 广播或 onResume 发现磁盘变了就 +1，
    * 各页订阅它触发重组（照 MiuixMainActivity.statisticsVersion 的模式：
    * 静态单例变化不会重组，必须靠可观察的版本号）。
    */
    var configVersion by mutableStateOf(0)

    /** 0.1945：顶部同步横幅文案；null = 不显示。宿主变更已同步到本页时设置。 */
    var configSyncBanner by mutableStateOf<String?>(null)

    /**
    * 0.1945：本页有未保存改动时收到的外部变更摘要；非 null 时横幅显示它并附 [合并刷新]，
    * 而不是直接重载（直接重载会丢掉用户正在编的改动）。
    */
    var pendingConfigSync by mutableStateOf<String?>(null)

    /**
    * 0.1945：外部配置变更的处理入口。各页可在组合里用 SideEffect 覆盖（同款 saveHandler 的做法），
    * 比如编辑页要先看自己的 dirty 再决定是直接重载还是只挂起提示；不覆盖时走默认处理。
    */
    internal var configChangedHandler: ((String?) -> Unit)? = null

    /** 本页对应的账号；默认 null（主界面等不编辑配置的页不需要重载）。 */
    protected open fun currentUserId(): String? = null

    private var configChangedReceiver: BroadcastReceiver? = null
    private var entryConfigMtime: Long = -1L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LanguageUtil.setLocal(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ViewAppInfo.init(applicationContext)
        setupSystemBars()
        // 0.1945：静默消费进程死掉期间攒下的旧标记。onCreate 之后各页会重新读最新配置，
        // 不需要再为这条旧标记弹横幅；没消费的话 onResume 还会再处理一次。
        ConfigChangeStore.consumePendingMarker(this)
    }

    override fun onResume() {
        super.onResume()
        registerConfigChangedReceiver()
        checkConfigChangedOnResume()
    }

    override fun onPause() {
        unregisterConfigChangedReceiver()
        super.onPause()
    }

    private fun registerConfigChangedReceiver() {
        if (configChangedReceiver!= null) return
        val receiver = object: BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action!= KeepAlive.ACTION_CONFIG_CHANGED) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val from = getSentFromPackage()
                    if (from!= null && from!= KeepAlive.HOST_PACKAGE_NAME) return
                }
                val at = intent.getLongExtra("at", System.currentTimeMillis())
                // 先占位去重：onResume 的标记检查看到 handledAt 就跳过，避免同一条广播处理两次
                if (at <= ConfigChangeStore.getHandledAt(this@MiuixBaseActivity)) return
                ConfigChangeStore.setHandledAt(this@MiuixBaseActivity, at)
                val added = intent.getStringArrayExtra("added")?: emptyArray()
                val removed = intent.getStringArrayExtra("removed")?: emptyArray()
                onConfigChangedEvent(ConfigChangeStore.formatSummary(added, removed))
            }
        }
        configChangedReceiver = receiver
        val filter = IntentFilter(KeepAlive.ACTION_CONFIG_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    private fun unregisterConfigChangedReceiver() {
        configChangedReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: IllegalArgumentException) {
                // 重复反注册时系统抛异常，忽略
            }
            configChangedReceiver = null
        }
    }

    /**
    * 0.1945：onResume 兜底（覆盖广播丢了、页面在后台时收到广播、宿主改了配置但没发广播的场景）。
    * 先看 SharedPreferences 里的变更标记，再比对 config_v2.json 的 mtime。
    */
    private fun checkConfigChangedOnResume() {
        val uid = currentUserId()?: return
        // ① 标记：manifest receiver 在后台替我们记下了广播
        val changedAt = ConfigChangeStore.getChangedAt(this)
        if (changedAt > 0 && changedAt > ConfigChangeStore.getHandledAt(this)) {
            ConfigChangeStore.setHandledAt(this, changedAt)
            onConfigChangedEvent(ConfigChangeStore.getSummary(this))
            return
        }
        // ② mtime：磁盘变了但没收到广播（宿主其它写路径 / 格式化回写）→ 静默重载，不弹横幅
        val mtime = ConfigPreload.getConfigFile(uid).lastModified()
        if (entryConfigMtime < 0) {
            entryConfigMtime = mtime
        } else if (mtime!= entryConfigMtime) {
            if (!ConfigV2.hasFieldChanges()) {
                ConfigV2.load(uid)
                recordConfigMtime()
                configVersion++
            }
            // 有未保存改动时不重载：等用户退出保存，三路合并会把宿主的改动并进来；
            // 也不更新 entryConfigMtime，下次 onResume 还会再看到变化（仍静默，不弹横幅）。
        }
    }

    /** 0.1945：宿主配置变更事件的统一入口，动态 receiver 与 onResume 标记都走这里。 */
    protected fun onConfigChangedEvent(summary: String?) {
        configChangedHandler?.invoke(summary)?: defaultOnConfigChanged(summary)
    }

    /**
    * 0.1945：默认处理。本页无未保存改动时重载 + 版本号 +1 + 横幅；
    * 有改动时只挂起提示，不重载（重载会把内存里未保存的改动盖掉）。
    * 编辑页不要走这里：它的 dirty 在 Compose 状态里（hasFieldChanges 看不到），
    * 须在组合里设 configChangedHandler 自己判断（见 MiuixSelectionEditActivity）。
    */
    protected open fun defaultOnConfigChanged(summary: String?) {
        val uid = currentUserId()?: return
        if (ConfigV2.hasFieldChanges()) {
            pendingConfigSync = summary?: "配置已更新"
            return
        }
        ConfigV2.load(uid)
        recordConfigMtime()
        configVersion++
        configSyncBanner = summary?: "配置已同步最新"
    }

    /**
    * 0.1945：把 entryConfigMtime 更新为当前磁盘 mtime。每次 load / 本页保存后都要调，
    * 否则 onResume 会把“自己刚才的写盘/重载”误判成宿主的改动而重复重载。
    */
    fun recordConfigMtime() {
        val uid = currentUserId()?: return
        entryConfigMtime = ConfigPreload.getConfigFile(uid).lastModified()
    }

    /**
    * 0.1945：[合并刷新]。丢弃本页未保存的改动，从磁盘重载并刷新（明确的用户主动操作）。
    * 调用方先清自己的编辑态（如编辑页的 dirty），再调这里。
    */
    fun mergeRefreshConfig() {
        val uid = currentUserId()?: return
        pendingConfigSync = null
        configSyncBanner = null
        ConfigV2.load(uid)
        recordConfigMtime()
        configVersion++
    }

    /**
    * 所有 miuix 页面统一用此方法设置内容,保证深色模式跟随 AppConfig。
    */
    protected fun setAppContent(content: @Composable () -> Unit) {
        setContent {
            val colorSchemeMode = when {
                AppConfig.INSTANCE.followSystem!= false -> ColorSchemeMode.System
                AppConfig.INSTANCE.darkMode == true -> ColorSchemeMode.Dark
                else -> ColorSchemeMode.Light
            }
            val controller = remember {
                ThemeController(colorSchemeMode = colorSchemeMode)
            }
            MiuixTheme(controller) {
                content()
            }
        }
    }

    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val isDark = if (AppConfig.INSTANCE.followSystem!= false) {
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        } else {
            AppConfig.INSTANCE.darkMode == true
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars =!isDark
            isAppearanceLightNavigationBars =!isDark
        }
    }
}

/**
* 0.1945：宿主配置变更的顶部横幅（三页共用）。
* - configSyncBanner：已同步的提示（如“支付宝进程新增黑名单 2 项：A、B”），只带 × 关闭。
* - pendingConfigSync：本页有未保存改动时挂起的提示，带 [合并刷新]（点后丢弃本次编辑并显示最新）
* 与 × 关闭（关闭后本次不再提示；直接返回保存时三路合并仍会把宿主的改动并进来）。
*/
@Composable
fun ConfigSyncBanner(activity: MiuixBaseActivity, onMergeRefresh: (() -> Unit)? = null) {
val pending = activity.pendingConfigSync
val info = activity.configSyncBanner
val text = pending?: info?: return
val isPending = pending!= null
Column(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 16.dp, vertical = 8.dp)
.clip(RoundedCornerShape(16.dp))
.background(MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
.padding(horizontal = 16.dp, vertical = 6.dp)
) {
Row(
modifier = Modifier.fillMaxWidth(),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = text,
style = MiuixTheme.textStyles.body2,
color = MiuixTheme.colorScheme.onSurface,
modifier = Modifier.weight(1f)
)
if (isPending && onMergeRefresh!= null) {
TextButton(onClick = onMergeRefresh) {
Text("合并刷新")
}
}
TextButton(onClick = {
if (isPending) activity.pendingConfigSync = null else activity.configSyncBanner = null
}) {
Text("×")
}
}
if (isPending) {
Text(
text = "本页有未保存的改动，直接返回保存时会自动合并；点[合并刷新]将丢弃本次编辑并显示最新。",
style = MiuixTheme.textStyles.body2,
color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
modifier = Modifier.fillMaxWidth()
)
}
}
}
