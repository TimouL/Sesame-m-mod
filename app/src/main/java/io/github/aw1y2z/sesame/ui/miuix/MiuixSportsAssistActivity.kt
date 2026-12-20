package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aw1y2z.sesame.model.task.magicbox.SportsHostActions
import io.github.aw1y2z.sesame.model.task.magicbox.SportsStore
import io.github.aw1y2z.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 帮遛对象页（2026-12-19 重构第二批）。确认稿没画这一页，内容按设计：
 * 昵称、首次帮日期、今日已帮、绑定状态、单选启用、添加只预览；
 * 形态照奖品页的卡片列表。没确认稿就更要把成品给用户看，不能拿「没画」当免检。
 *
 * 帮遛关系没到期前只能绑一个被帮者（很多人可同时帮你，但你同时只能帮一个；
 * 12 是被帮侧摇人次数，不是每天可帮 12 人）。所以邀请码存多个、单选只启用一个，
 * 确认帮遛只在任务轮次按启用的那一位发生。
 *
 * 添加有两条路（2026-12-20 用户定）：已开通可以先预览昵称再添加；没开通时宿主侧
 * 挡着预览（assistpopinfo 会不会顺手建档没实包，那道拦截不撤），所以对象得能
 * 直接保存、不预览也存得下，名字开通后补认——对象行上点补认名字，或者任务
 * 轮次真帮遛时自动认。旧写法只有预览一条路，没开通的账号连对象都存不了；
 * 已存的空昵称对象还被「已经存过了」挡掉、永远补不上名字，这次一起修。
 * 绑定期天数没有只读接口，只有撞绑定错误时才缓存到期信息——不为查天数故意帮别的码。
 */
class MiuixSportsAssistActivity : MiuixBaseActivity() {
    companion object {
        const val EXTRA_USER_ID = "userId"
    }

    private var userId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        setAppContent { SportsAssistScreen(this, userId) }
    }

    override fun currentUserId(): String? = userId
}

@Composable
private fun SportsAssistScreen(activity: MiuixSportsAssistActivity, userId: String?) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var codeInput by remember { mutableStateOf("") }
    var pendingCode by remember { mutableStateOf("") }
    var pendingNickname by remember { mutableStateOf("") }
    var pendingPoints by remember { mutableIntStateOf(0) }
    var removeTarget by remember { mutableStateOf<SportsStore.AssistTarget?>(null) }
    val preview = rememberSportsAction(userId, SportsHostActions.ACTION_PREVIEW) { done, _, result ->
        if (done && result != null) {
            val nickname = result.optString("nickname")
            // 预览的是已存的空昵称对象就当场把名字补上，不再让用户去下面点一次「添加」
            val existing = userId?.let {
                SportsStore.assistTargets(it).firstOrNull { t -> t.code == pendingCode }
            }
            if (existing != null && userId != null && nickname.isNotEmpty()) {
                SportsStore.addAssistTarget(userId, pendingCode, nickname)
                ToastUtil.show(activity, "认出来了：这位是「$nickname」，名字已经补上了")
                pendingCode = ""
                pendingNickname = ""
                codeInput = ""
            } else {
                pendingNickname = nickname
                pendingPoints = result.optInt("points")
            }
        } else {
            pendingCode = ""
            pendingNickname = ""
        }
        tick++
    }
    val targets = remember(userId, tick) {
        userId?.let { SportsStore.assistTargets(it) } ?: emptyList()
    }
    val enabledId = remember(userId, tick) { userId?.let { SportsStore.enabledAssistId(it) } ?: "" }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date()) }

    removeTarget?.let { target ->
        ConfirmDialog(
            title = "移除帮遛对象",
            text = "把「${target.nickname.ifEmpty { sportsMaskedCode(target.code) }}」从对象列表里移除？" +
                "已经绑定的帮遛关系不会因为移除就解除，要等它自己到期。",
            onConfirm = {
                if (userId != null) SportsStore.removeAssistTarget(userId, target.id)
                removeTarget = null
                tick++
            },
            onDismiss = { removeTarget = null }
        )
    }

    Scaffold(
        topBar = {
            LogTopBar(
                title = "帮遛对象" + (userId?.let { " · ${statisticsAccountLabel(it)}" } ?: ""),
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SportsNote(
                    "关系没到期前只能绑一位，切换了启用的对象服务端也不认，要等到期。" +
                        "添加对象不绑定，真正帮遛在任务轮次里按启用的那一位发生。" +
                        "这个账号还没开通也能先直接保存邀请码，开通后再补认名字。"
                )
            }
            item { SmallTitle(text = "已存的对象") }
            item {
                if (targets.isEmpty()) {
                    Text(
                        text = "还没存帮遛对象。把好友的邀请码粘到下面，已开通可以先预览认人，没开通就直接保存、开通后再补认名字。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                } else {
                    CardColumn {
                        targets.forEachIndexed { index, target ->
                            if (index > 0) {
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            }
                            val runtime = userId?.let { SportsStore.assistRuntime(it, target.id) }
                            SportsAssistRow(
                                target = target,
                                enabled = target.id == enabledId,
                                runtime = runtime,
                                today = today,
                                onEnable = {
                                    if (userId != null && target.id != enabledId) {
                                        SportsStore.setEnabledAssist(userId, target.id)
                                        ToastUtil.show(
                                            activity,
                                            "已单选启用「${target.nickname.ifEmpty { "这位好友" }}」；" +
                                                "旧关系没到期前服务端不认切换"
                                        )
                                        tick++
                                    }
                                },
                                onRemove = { removeTarget = target },
                                onPreview = {
                                    if (preview.busy) {
                                        ToastUtil.show(activity, "正在预览，稍等")
                                    } else {
                                        pendingCode = target.code
                                        pendingNickname = ""
                                        preview.start(
                                            context,
                                            "正在只读预览这位好友，不绑定…",
                                            data = target.code
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
            item { SmallTitle(text = "添加对象") }
            item {
                CardColumn {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        TextField(
                            value = codeInput,
                            onValueChange = {
                                codeInput = it.trim()
                                pendingCode = ""
                                pendingNickname = ""
                            },
                            label = "好友邀请码",
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "粘贴好友的 32 位邀请码。预览只看昵称和这次的体力，不绑定、不帮遛；" +
                                "这个账号还没开通时预览调不了（怕顺手建档），直接保存就行，" +
                                "开通后在对象行上补认名字，或者任务轮次帮遛时自动认。",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        SportsActionMessage(preview)
                        if (pendingNickname.isNotEmpty() && pendingCode.isNotEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                    .padding(12.dp)
                            ) {
                                Column {
                                    Text(
                                        text = "「$pendingNickname」",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = if (pendingPoints > 0) {
                                            "这次预览帮遛好友体力+$pendingPoints。添加只是存下来，还没绑定。"
                                        } else {
                                            "这次预览没有体力（可能今天已被帮满）。添加只是存下来，还没绑定。"
                                        },
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (pendingNickname.isNotEmpty() && pendingCode.isNotEmpty()) {
                                TextButton(text = "添加这位", onClick = {
                                    if (userId != null) {
                                        val added = SportsStore.addAssistTarget(
                                            userId, pendingCode, pendingNickname
                                        )
                                        ToastUtil.show(
                                            activity,
                                            if (added != null && targets.isEmpty()) {
                                                "已添加「$pendingNickname」，第一个对象自动启用"
                                            } else {
                                                "已添加「$pendingNickname」，启用的还是原来那一位"
                                            }
                                        )
                                        codeInput = ""
                                        pendingCode = ""
                                        pendingNickname = ""
                                        tick++
                                    }
                                })
                            } else {
                                // 直接保存不调任何接口：没开通的账号预览被宿主挡着，
                                // 对象先存下来，名字开通后补认（对象行补认，或帮遛时自动认）
                                TextButton(text = "直接保存", onClick = {
                                    val existing = targets.firstOrNull { it.code == codeInput }
                                    val uid = userId
                                    when {
                                        codeInput.isEmpty() ->
                                            ToastUtil.show(activity, "先粘贴好友邀请码")
                                        uid == null -> Unit
                                        codeInput == SportsStore.ownInviteCode(uid) ->
                                            ToastUtil.show(activity, "这是你自己的邀请码，不能帮遛自己")
                                        existing != null -> ToastUtil.show(
                                            activity,
                                            if (existing.nickname.isEmpty()) {
                                                "这个邀请码已经存过了，还没认出名字；开通后在对象行上点补认名字"
                                            } else {
                                                "这个邀请码已经存过了，是「${existing.nickname}」"
                                            }
                                        )
                                        else -> {
                                            SportsStore.addAssistTarget(uid, codeInput, "")
                                            ToastUtil.show(
                                                activity,
                                                if (targets.isEmpty()) {
                                                    "已直接保存，第一个对象自动启用；开通后补认名字"
                                                } else {
                                                    "已直接保存，启用的还是原来那一位；开通后补认名字"
                                                }
                                            )
                                            codeInput = ""
                                            tick++
                                        }
                                    }
                                })
                                Spacer(Modifier.size(8.dp))
                                TextButton(
                                    text = if (preview.busy) "预览中…" else "预览昵称",
                                    onClick = {
                                        val existing = targets.firstOrNull { it.code == codeInput }
                                        when {
                                            preview.busy -> ToastUtil.show(activity, "正在预览，稍等")
                                            codeInput.isEmpty() ->
                                                ToastUtil.show(activity, "先粘贴好友邀请码")
                                            // 已存但还没认出名字的允许补预览：旧写法按「存过」一律挡掉，
                                            // 直接保存的对象永远补不上名字
                                            existing != null && existing.nickname.isNotEmpty() ->
                                                ToastUtil.show(
                                                    activity,
                                                    "这个邀请码已经存过了，是「${existing.nickname}」"
                                                )
                                            else -> {
                                                pendingCode = codeInput
                                                pendingNickname = ""
                                                preview.start(
                                                    context,
                                                    "正在只读预览这位好友，不绑定…",
                                                    data = codeInput
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SportsAssistRow(
    target: SportsStore.AssistTarget,
    enabled: Boolean,
    runtime: SportsStore.AssistRuntime?,
    today: String,
    onEnable: () -> Unit,
    onRemove: () -> Unit,
    onPreview: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onEnable() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = target.nickname.ifEmpty { "还没认出昵称的好友" },
                fontSize = 15.sp,
                color = MiuixTheme.colorScheme.onBackground
            )
            Text(
                text = sportsAssistSummary(target, enabled, runtime, today),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (target.nickname.isEmpty()) {
            // 直接保存的对象没名字，开通后从这里补认，不用再去找那串邀请码重粘一遍
            Text(
                text = "补认名字",
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.clickable { onPreview() }.padding(8.dp)
            )
        }
        Text(
            text = "移除",
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.clickable { onRemove() }.padding(8.dp)
        )
        Box(
            modifier = Modifier.size(24.dp).clip(CircleShape)
                .background(if (enabled) MiuixTheme.colorScheme.primary else Color.Transparent)
                .border(
                    2.dp,
                    if (enabled) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.4f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (enabled) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "单选启用",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/**
 * 对象行小字：掩码邀请码、首次帮日期、今日已帮、绑定状态。
 * 绑定天数只有撞绑定错误时缓存过才有（没有只读接口），没缓存就如实不写，
 * 不为查天数故意帮别的码。缓存的天数按看到那天往后倒计时，过期就不再显示。
 */
private fun sportsAssistSummary(
    target: SportsStore.AssistTarget,
    enabled: Boolean,
    runtime: SportsStore.AssistRuntime?,
    today: String
): String {
    val parts = ArrayList<String>()
    parts.add(if (enabled) "单选启用中" else "点这一行启用")
    parts.add("邀请码 ${sportsMaskedCode(target.code)}")
    if (runtime == null || runtime.firstAssistedDate.isEmpty()) {
        parts.add("还没帮过")
    } else {
        parts.add("首次帮 ${runtime.firstAssistedDate}")
        if (runtime.lastAssistedDate == today) parts.add("今日已帮")
        else if (runtime.lastAssistedDate.isNotEmpty()) parts.add("上次帮 ${runtime.lastAssistedDate}")
    }
    if (runtime != null && runtime.bindingDays >= 0 && runtime.bindingSeenDate.isNotEmpty()) {
        val left = runtime.bindingDays - daysBetween(runtime.bindingSeenDate, today)
        if (left > 0) {
            parts.add(
                "绑定状态：正在帮「${runtime.bindingName.ifEmpty { "好友" }}」，" +
                    "关系还剩约 $left 天（${runtime.bindingSeenDate} 服务端说的）"
            )
        }
    }
    return parts.joinToString(" · ")
}

private fun daysBetween(from: String, to: String): Int {
    return try {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val a = Calendar.getInstance().apply { time = format.parse(from) ?: return 0 }
        val b = Calendar.getInstance().apply { time = format.parse(to) ?: return 0 }
        ((b.timeInMillis - a.timeInMillis) / 86_400_000L).toInt()
    } catch (t: Throwable) {
        0
    }
}
