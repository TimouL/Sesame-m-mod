package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aw1y2z.sesame.model.task.antMember.WishPool
import io.github.aw1y2z.sesame.util.idMap.MemberBenefitIdMap
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixWishPoolActivity : MiuixBaseActivity() {
    companion object {
        const val EXTRA_USER_ID = "userId"
    }

    private var userId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        // 许愿池按账号分文件：界面进程绑页面账号，与宿主进程读写同一账号文件
        WishPool.bindUser(userId)
        setAppContent { WishPoolScreen(this) }
    }

    override fun currentUserId(): String? = userId
}

@Composable
fun WishPoolScreen(activity: MiuixWishPoolActivity) {
    var refresh by remember { mutableIntStateOf(0) }
    var enabled by remember { mutableStateOf(WishPool.enabled()) }
    var preferSecKill by remember { mutableStateOf(WishPool.preferSecKill()) }
    var strictOrder by remember { mutableStateOf(WishPool.strictOrder()) }
    var checkTime by remember { mutableStateOf(WishPool.checkTime()) }
    var strategyOpen by remember { mutableStateOf(false) }
    val items = remember(refresh) {
        val arr = WishPool.items()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }
    Scaffold(
        topBar = { LogTopBar(title = "积分兑换许愿池（${items.size}）", onBack = { activity.finish() }) },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)) {
                    SwitchPreference(
                        title = "许愿池总开关",
                        summary = if (enabled) "每天处理一次，秒杀按开抢时间自动排" else "整池暂停，目标保留",
                        checked = enabled,
                        onCheckedChange = { enabled = it; WishPool.setEnabled(it) }
                    )
                }
            }
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer).padding(16.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { strategyOpen = !strategyOpen },
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("兑换策略", fontSize = 16.sp, color = MiuixTheme.colorScheme.onBackground)
                            Text(
                                (if (preferSecKill) "优先秒杀" else "按许愿池顺序") + " · " +
                                    (if (strictOrder) "积分不足严格等" else "够哪个兑哪个") + " · 每日 $checkTime 检查",
                                fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                        Text(if (strategyOpen) "收起" else "展开", color = MiuixTheme.colorScheme.primary)
                    }
                    if (strategyOpen) {
                        SwitchPreference(title = "优先秒杀", summary = "关则按许愿池顺序",
                            checked = preferSecKill,
                            onCheckedChange = { preferSecKill = it; WishPool.setPreferSecKill(it) })
                        SwitchPreference(title = "积分不足严格等", summary = "关则够哪个兑哪个",
                            checked = strictOrder,
                            onCheckedChange = { strictOrder = it; WishPool.setStrictOrder(it) })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("每日检查时间", Modifier.weight(1f), color = MiuixTheme.colorScheme.onBackground)
                            TextField(value = checkTime, onValueChange = {
                                checkTime = it; WishPool.setCheckTime(it)
                            }, label = "HH:mm", modifier = Modifier.width(110.dp))
                        }
                        Text("每天领分后另查一次；立即跑请用会员分组强制执行。",
                            fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }
            if (items.isEmpty()) {
                item { Text("许愿池为空，去权益列表选商品。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
            }
            itemsIndexed(items, key = { _, e -> e.optString("benefitId") }) { index, e ->
                val id = e.optString("benefitId")
                var paused by remember(id, refresh) { mutableStateOf(e.optBoolean("paused")) }
                var mode by remember(id, refresh) { mutableStateOf(e.optString("mode", "once")) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer).padding(14.dp)) {
                    Text("${index + 1}. ${e.optString("name", id)}", fontSize = 15.sp,
                        color = MiuixTheme.colorScheme.onBackground)
                    Text((if (e.optInt("entryPoint") > 0) e.optInt("entryPoint").toString() + " 积分" else "积分未知") +
                        (if (e.optString("entryYuan").isNotEmpty() && e.optString("entryYuan") != "0") " + ¥" + e.optString("entryYuan") + " 混合支付" else " · 纯积分") +
                        " · " + e.optString("state", "等待处理"), fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Row {
                        TextButton(text = if (paused) "恢复" else "暂停", onClick = {
                            paused = !paused; WishPool.setPaused(id, paused); refresh++
                        })
                        TextButton(text = if (mode == "daily") "模式：每天一次" else "模式：仅一次", onClick = {
                            mode = if (mode == "daily") "once" else "daily"; WishPool.setMode(id, mode); refresh++
                        })
                        TextButton(text = "移除", onClick = { WishPool.remove(id); refresh++ })
                        if (e.optString("state").contains("疑似下架")) {
                            TextButton(text = "换同名新品", onClick = {
                                val name = e.optString("name", id)
                                val other = MemberBenefitIdMap.getMap().keys
                                    .firstOrNull { it != id && MemberBenefitIdMap.getRealName(it) == name }
                                if (other != null) {
                                    WishPool.remove(id); WishPool.add(other, name, mode)
                                }
                                refresh++
                            })
                        }
                    }
                }
            }
            item {
                TextButton(text = "会员兑换日志", onClick = {
                    activity.startActivity(Intent(activity, MiuixLogViewerActivity::class.java)
                        .putExtra(LogType.EXTRA_LOG_TYPE, LogType.MEMBEREXCHANGE.name))
                })
            }
        }
    }
}
