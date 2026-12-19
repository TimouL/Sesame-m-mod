package io.github.aw1y2z.sesame.ui.miuix

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.model.task.magicbox.SportsHostActions
import io.github.aw1y2z.sesame.model.task.magicbox.SportsStore
import io.github.aw1y2z.sesame.ui.HostBridge
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlinx.coroutines.delay
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 体育乐游记专用二级页（2026-12-19 重构第二批），逐行对冻结确认稿
 * previews-sports-2026-12-19/sports-settings-preview.html。
 *
 * 通用字段页每一行必须是注册字段，确认稿里的状态说明、奖品选择、邀请码刷新、
 * 帮遛对象都不是字段，硬塞会长得不像预览，所以单独写。页面标题自己给，
 * 不读带「体育游乐记 | 」前缀的字段名（搜索还靠字段名命中，所以字段名没改）。
 * 页尾图例是给看预览的人的说明，不是产品界面，故意不做。
 */

// ═══════════════════════════ 跨进程动作轮询（三个页面共用） ═══════════════════════════

/**
 * 一次受控通道动作的界面侧状态。广播发出去不等于宿主执行了，所以这里
 * 每秒轮询 sports-refresh.json：宿主写了 running 才算接上了，15 秒还没
 * 动静就明说支付宝可能没在跑（或刚刷过被频控挡了），不让转圈一直转；
 * 接上之后最多等 3 分钟（刷新奖品要逐城拉加补图片，慢的时候十几秒以上）。
 */
internal class SportsAction(val userId: String?, val action: String) {
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    var failed by mutableStateOf(false)
    var clickAt by mutableLongStateOf(0L)
    var result by mutableStateOf<JSONObject?>(null)
    var finishedVersion by mutableIntStateOf(0)

    fun start(context: Context, busyText: String, data: String? = null) {
        if (busy) return
        if (userId.isNullOrEmpty()) {
            failed = true
            message = "没拿到这个页面的账号，先退回去重新进"
            return
        }
        result = null
        failed = false
        message = busyText
        clickAt = System.currentTimeMillis()
        busy = true
        val sent = HostBridge.send(context, action, userId, null, data, false)
        if (!sent) {
            busy = false
            clickAt = 0L
            failed = true
            message = "还没和支付宝配对上，先打开一次支付宝再回来刷新"
        }
    }
}

@Composable
internal fun rememberSportsAction(
    userId: String?,
    action: String,
    onFinished: (done: Boolean, message: String, result: JSONObject?) -> Unit = { _, _, _ -> }
): SportsAction {
    val state = remember(userId, action) { SportsAction(userId, action) }
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(state.clickAt) {
        val clickAt = state.clickAt
        if (clickAt == 0L || userId.isNullOrEmpty()) return@LaunchedEffect
        var seenRunning = false
        while (true) {
            delay(1000)
            val fresh = SportsStore.readRefreshState(userId)
            if (fresh != null && fresh.action == action) {
                if (fresh.isRunning && fresh.startedAt >= clickAt - 2000) {
                    seenRunning = true
                    if (fresh.message.isNotEmpty()) state.message = fresh.message
                } else if (!fresh.isRunning && fresh.finishedAt >= clickAt) {
                    state.busy = false
                    state.clickAt = 0L
                    state.failed = fresh.isFailed
                    state.message = fresh.message
                    state.result = fresh.result
                    state.finishedVersion++
                    finished(fresh.isDone, fresh.message, fresh.result)
                    break
                }
            }
            val waited = System.currentTimeMillis() - clickAt
            if (!seenRunning && waited > 15_000L) {
                state.busy = false
                state.clickAt = 0L
                state.failed = true
                state.message = "没等到支付宝响应：它可能没在跑，或刚刷过、十秒内不接第二次。稍后再点"
                break
            }
            if (waited > 180_000L) {
                state.busy = false
                state.clickAt = 0L
                state.failed = true
                state.message = "等了三分钟还没结果，支付宝可能中途被杀了。重新打开支付宝再刷"
                break
            }
        }
    }
    return state
}

/** 动作状态小字（进行中/成功/失败都说人话），空消息不占行。 */
@Composable
internal fun SportsActionMessage(state: SportsAction) {
    if (state.message.isEmpty()) return
    Text(
        text = state.message,
        fontSize = 12.sp,
        color = if (state.failed) MiuixTheme.colorScheme.error
        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

/** 蓝色状态说明卡（确认稿的 note）。颜色用主题色派生，深色模式才不瞎。 */
@Composable
internal fun SportsNote(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text = text, fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
    }
}

// ═══════════════════════════ 城市视图与格式化（三个页面共用） ═══════════════════════════

/**
 * 一座城在界面上的合影：可选列表里的奖品 + 已开快照，二选一为主。
 * 已开的城不在可选列表里（2026-12-19 主号实包：五城全开，cityList 是空的），
 * 所以城市名单必须是两边合并，只读 cityList 的话开完的号页面上什么都没有。
 * 新人城市不进设置页（走完就消失，也没有可选项）。
 */
internal data class SportsCityView(
    val cityId: String,
    val cityName: String,
    val awards: SportsStore.CityAwards?,
    val opened: SportsStore.OpenedCity?
)

internal fun sportsCityViews(cache: SportsStore.AwardsCache?): List<SportsCityView> {
    if (cache == null) return emptyList()
    val views = ArrayList<SportsCityView>()
    cache.cities.forEach { city ->
        views.add(SportsCityView(city.cityId, city.cityName, city, cache.openedCity(city.cityId)))
    }
    cache.opened.filter { !it.isNewcomer() }.forEach { opened ->
        if (views.none { it.cityId == opened.cityId }) {
            views.add(SportsCityView(opened.cityId, opened.cityName, null, opened))
        }
    }
    return views
}

internal fun sportsShanghai(views: List<SportsCityView>): SportsCityView? =
    views.firstOrNull { it.cityName == "上海" }

/** 预选按 cityId 找，找不到按城市名兜底（服务端换 cityId 时不丢预选，与核心流程同一口径）。 */
internal fun sportsChoiceFor(
    choices: Map<String, SportsStore.Choice>,
    cityId: String,
    cityName: String
): SportsStore.Choice? =
    choices[cityId] ?: choices.values.firstOrNull { it.cityName == cityName && cityName.isNotEmpty() }

/** 3400000 → 340 万，598500 → 59.85 万，小数直接给原数。 */
internal fun sportsProgressText(points: Long): String {
    if (points < 10_000) return points.toString()
    val wan = String.format(Locale.CHINA, "%.2f", points / 10_000.0)
        .trimEnd('0').trimEnd('.')
    return "$wan 万"
}

internal fun sportsTimeText(at: Long): String =
    if (at <= 0) "" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(at))

/** 已开城市的进度小字：实际奖品以服务端为准，进度给百分比和原数。 */
internal fun sportsOpenedSummary(opened: SportsStore.OpenedCity): String {
    val percent = if (opened.unlockPoints > 0) {
        (100.0 * opened.usedPoints / opened.unlockPoints).roundToInt()
    } else if (opened.progress >= 0) {
        (100.0 * opened.progress).roundToInt()
    } else {
        -1
    }
    val progress = if (opened.unlockPoints > 0) {
        "${sportsProgressText(opened.usedPoints)}/${sportsProgressText(opened.unlockPoints)}"
    } else {
        ""
    }
    return when {
        opened.finished() -> "已经走完了" + if (progress.isEmpty()) "" else " · $progress"
        percent >= 0 && progress.isNotEmpty() -> "进度 $percent% · $progress"
        progress.isNotEmpty() -> "进度 $progress"
        else -> "已开通，进度还没读到"
    }
}

/** 邀请码掩码：前 4 后 4。确认稿只画了刷新/复制、没画码本身，这是补的，复制的是全文。 */
internal fun sportsMaskedCode(code: String): String =
    if (code.length <= 8) code else code.take(4) + "…" + code.takeLast(4)

internal fun sportsCopy(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
        as? android.content.ClipboardManager
    cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}

/**
 * 打开入口总闸时要不要提醒选上海奖品：上海已经开通就不用选，选过也不用。
 * 还没拉过缓存时不知道开没开通，照样提醒，文案里说清开通过的不用选。
 */
internal fun sportsNeedsShanghaiReminder(userId: String?): Boolean {
    if (userId.isNullOrEmpty()) return false
    val views = sportsCityViews(SportsStore.readAwards(userId))
    if (sportsShanghai(views)?.opened != null) return false
    return SportsStore.readChoices(userId).values.none { it.cityName == "上海" }
}

// ═══════════════════════════ 二级页本体 ═══════════════════════════

@Composable
internal fun SportsSettingsContent(
    activity: MiuixGroupFieldsActivity,
    userId: String?,
    fields: Map<String, ModelField<*>>
) {
    val context = LocalContext.current
    // 奖品/预选/邀请码都在文件里，不在 ConfigV2：从奖品页选完回来 configVersion
    // 不会变，所以两秒重读一次小文件，省得回来还是旧值
    var tick by remember { mutableIntStateOf(0) }
    // 进设置页先迁旧邀请码：任务轮次也迁，但帮遛开关关着、又没跑过新版时，
    // 用户直接进对象页应该看见旧码，而不是空列表
    LaunchedEffect(userId) {
        val uid = userId ?: return@LaunchedEffect
        val legacy = fields["sportsAssistCodes"]?.value as? String ?: ""
        if (SportsStore.migrateLegacyAssistCodes(uid, legacy) > 0) tick++
    }
    LaunchedEffect(userId) {
        while (true) {
            delay(2000)
            tick++
        }
    }
    val cache = remember(userId, tick) { userId?.let { SportsStore.readAwards(it) } }
    val choices = remember(userId, tick) {
        userId?.let { SportsStore.readChoices(it) } ?: emptyMap()
    }
    val ownCode = remember(userId, tick) { userId?.let { SportsStore.ownInviteCode(it) } ?: "" }
    val views = sportsCityViews(cache)
    val shanghai = sportsShanghai(views)
    val others = views.filter { it.cityName != "上海" }
    val invite = rememberSportsAction(userId, SportsHostActions.ACTION_INVITE) { done, message, _ ->
        if (done) ToastUtil.show(activity, message)
    }
    var showOpenCityReminder by remember { mutableStateOf(false) }
    var showWithdrawEdit by remember { mutableStateOf(false) }

    fun openAwards(mode: String) {
        activity.startActivity(Intent(activity, MiuixSportsAwardActivity::class.java).apply {
            putExtra(MiuixSportsAwardActivity.EXTRA_USER_ID, userId)
            putExtra(MiuixSportsAwardActivity.EXTRA_MODE, mode)
        })
    }

    if (showOpenCityReminder) {
        ConfirmDialog(
            title = "还没选奖品",
            text = "自动开启新城市已经打开了，但一座城的奖品都还没选，没选的城不会开通。" +
                "现在去各选一件，下一轮任务就自动开通。",
            onConfirm = {
                showOpenCityReminder = false
                openAwards(MiuixSportsAwardActivity.MODE_OTHERS)
            },
            onDismiss = { showOpenCityReminder = false }
        )
    }
    val withdrawMinField = fields["sportsWithdrawMinFen"]
    if (showWithdrawEdit && withdrawMinField != null) {
        SportsWithdrawEditDialog(
            fen = withdrawMinField.value as? Int ?: 100,
            onDismiss = { showWithdrawEdit = false },
            onSave = { fen ->
                withdrawMinField.setConfigValue(fen.toString())
                showWithdrawEdit = false
                tick++
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        SportsNote("没开通过的账号会自动开通：走完新人城市，并按下面选好的奖品开好上海，不用另外开开关。")

        SmallTitle(text = "日常")
        CardColumn {
            fields["sportsMaxForwardPerRun"]?.let { field ->
                SportsForwardSlider(activity, field)
            }
        }

        SmallTitle(text = "城市与奖品")
        CardColumn {
            val shanghaiChoice = shanghai?.let { sportsChoiceFor(choices, it.cityId, it.cityName) }
                ?: choices.values.firstOrNull { it.cityName == "上海" }
            val shanghaiOpened = shanghai?.opened
            OriginPreferenceRow(
                title = "上海终点奖品",
                origin = null,
                // 已开形态确认稿没画（画的是未开通天天3），按设计补：显示服务端实际奖品和进度，
                // 不能拿本地预选冒充
                summary = if (shanghaiOpened != null) {
                    "已开通，实际奖品以服务端为准 · ${sportsOpenedSummary(shanghaiOpened)}"
                } else {
                    "新手自动开上海时选这个；打开总闸会提醒选，跳过就现金兜底并通知"
                },
                onClick = { openAwards(MiuixSportsAwardActivity.MODE_SHANGHAI) },
                endContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val picked = shanghaiOpened?.awardName?.takeIf { it.isNotEmpty() }
                            ?: shanghaiChoice?.name
                        Text(
                            text = picked ?: if (cache == null) "未拉取" else "未选",
                            fontSize = 13.sp,
                            color = if (picked != null) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 130.dp)
                        )
                        OriginRowArrow()
                    }
                }
            )
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
            fields["sportsAutoOpenCity"]?.let { field ->
                SportsSwitchRow(
                    activity = activity,
                    field = field,
                    title = "自动开启新城市",
                    summary = "只开选好奖品的城，没选的不开；默认关",
                    onTurnedOn = {
                        // 打开时一座都没预选（选过的都开通了也算），当场提醒去选；
                        // 任务轮次那条通知只是兜底
                        val pending = choices.values.any { choice ->
                            views.none { it.cityId == choice.cityId && it.opened != null } &&
                                views.none { it.cityName == choice.cityName && it.opened != null }
                        }
                        if (!pending && others.any { it.opened == null }) showOpenCityReminder = true
                        if (cache == null) showOpenCityReminder = true
                    }
                )
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
            val unopened = others.filter { it.opened == null }
            val chosenCount = unopened.count { sportsChoiceFor(choices, it.cityId, it.cityName) != null }
            OriginPreferenceRow(
                title = "其他城市奖品",
                origin = null,
                // 城市名单以服务端缓存为准；还没拉过时照确认稿写，右侧显示「未拉取」
                // 而不是 0/4，免得像真数据
                summary = if (others.isEmpty()) {
                    "成都、北京、哈尔滨、杭州各选一件，没选的城不自动开通"
                } else {
                    others.joinToString("、") { it.cityName } + "各选一件，没选的城不自动开通"
                },
                onClick = { openAwards(MiuixSportsAwardActivity.MODE_OTHERS) },
                endContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                cache == null -> "未拉取"
                                others.isEmpty() -> "未拉取"
                                unopened.isEmpty() -> "已开 ${others.size} 座"
                                // 分母是还没开通的城数，服务端加城/开掉一座都会自己变，
                                // 不写死 4；计数只算没开的城的预选
                                else -> "已选 $chosenCount/${unopened.size}"
                            },
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        OriginRowArrow()
                    }
                }
            )
        }

        SmallTitle(text = "摇人和帮遛")
        CardColumn {
            OriginPreferenceRow(
                title = "我的邀请码",
                origin = null,
                summary = "点刷新只读拉取本人码；未开通的账号开通后才有码",
                endContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (ownCode.isNotEmpty()) {
                            Text(
                                text = sportsMaskedCode(ownCode),
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                        IconButton(
                            onClick = {
                                if (invite.busy) ToastUtil.show(activity, "正在拉，稍等")
                                else invite.start(context, "正在只读拉取本人邀请码…")
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "刷新邀请码",
                                tint = if (invite.busy) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = "刷新",
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.clickable {
                                if (!invite.busy) invite.start(context, "正在只读拉取本人邀请码…")
                            }.padding(vertical = 8.dp)
                        )
                        if (ownCode.isNotEmpty()) {
                            Text(
                                text = " · 复制",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    sportsCopy(context, "sports_invite_code", ownCode)
                                    ToastUtil.show(activity, "邀请码已复制（全文）")
                                }.padding(vertical = 8.dp)
                            )
                        }
                    }
                }
            )
            SportsActionMessage(invite)
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
            fields["sportsAutoAssist"]?.let { field ->
                SportsSwitchRow(
                    activity = activity,
                    field = field,
                    title = "自动帮遛好友",
                    summary = "只帮下面单选启用的那一位；关系没到期前只能绑一位，切换了服务端也不认，要等到期"
                )
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
            OriginPreferenceRow(
                title = "帮遛对象",
                origin = null,
                // 小字简略，不显示已存几个（确认稿和设计都定了）
                summary = "存多个邀请码，单选启用一个",
                onClick = {
                    activity.startActivity(Intent(activity, MiuixSportsAssistActivity::class.java).apply {
                        putExtra(MiuixSportsAssistActivity.EXTRA_USER_ID, userId)
                    })
                },
                endContent = { OriginRowArrow() }
            )
        }

        SmallTitle(text = "奖励")
        CardColumn {
            fields["sportsAutoWithdraw"]?.let { field ->
                SportsSwitchRow(
                    activity = activity,
                    field = field,
                    title = "自动提现奖励余额",
                    summary = "每天只能提 1 笔，真钱，默认关"
                )
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
            val fen = withdrawMinField?.value as? Int ?: 100
            OriginPreferenceRow(
                title = "最低提现金额",
                origin = null,
                summary = "余额达到这个数才提现",
                onClick = { showWithdrawEdit = true },
                endContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = String.format(Locale.CHINA, "%.2f 元", fen / 100.0),
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        OriginRowArrow()
                    }
                }
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 前进上限拉条，自己排色块标题加拉条。
 *
 * Miuix 的 SliderPreference 标题是纯字符串，带不了 F 绿来源色块，所以不能直接用；
 * 基础 Slider 本仓没用过，第二批开头从 miuix 0.9.4 的 sources jar 验过签名
 * （value/onValueChange/valueRange/steps/onValueChangeFinished 都在），这才用它，
 * 没退到 Compose 基础滑条。步进 1、值实时显示，0 显示「不限制」，松手才写字段
 * （照施肥滑条的 onValueChangeFinished）。确认稿没有「点数值输入」，没自己加。
 */
@Composable
private fun SportsForwardSlider(activity: MiuixGroupFieldsActivity, field: ModelField<*>) {
    var value by remember(field.code, activity.configVersion) {
        mutableFloatStateOf((field.value as? Int ?: 200).coerceIn(0, 200).toFloat())
    }
    val shown = value.roundToInt().coerceIn(0, 200)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                // 色块向左溢出 10dp 与共用行同一口径，字形仍从 16dp 起
                OriginTitleText(
                    text = "单轮前进次数上限",
                    origin = fieldOrigin(field.code),
                    color = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier.offset(x = (-ORIGIN_TITLE_HORIZONTAL_PADDING))
                )
                Text(
                    text = "跨城市总预算，拉到 0 不限制、跑到体力没有为止；每步最多 2000，临近站点和终点按剩余距离扣",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = ORIGIN_SUMMARY_TOP_PADDING)
                )
            }
            Text(
                text = if (shown == 0) "不限制" else "$shown 次",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp, start = 8.dp)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            Text("0", fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Slider(
                value = value,
                onValueChange = { value = it.roundToInt().coerceIn(0, 200).toFloat() },
                valueRange = 0f..200f,
                steps = 0,
                onValueChangeFinished = {
                    field.setConfigValue(value.roundToInt().coerceIn(0, 200).toString())
                },
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
            )
            Text("200", fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun SportsSwitchRow(
    activity: MiuixGroupFieldsActivity,
    field: ModelField<*>,
    title: String,
    summary: String,
    onTurnedOn: () -> Unit = {}
) {
    var checked by remember(field.code, activity.configVersion) {
        mutableStateOf(field.value as? Boolean ?: false)
    }
    OriginPreferenceRow(
        title = title,
        origin = fieldOrigin(field.code),
        summary = summary,
        endContent = {
            Switch(
                checked = checked,
                onCheckedChange = {
                    checked = it
                    field.setObjectValue(it)
                    if (it) onTurnedOn()
                }
            )
        }
    )
}

/** 最低提现金额按元编辑、存分。只认最多两位小数的正数，0.001 元这种进不来。 */
@Composable
private fun SportsWithdrawEditDialog(fen: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf(String.format(Locale.CHINA, "%.2f", fen / 100.0)) }
    var error by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(16.dp)
        ) {
            Column {
                Text("最低提现金额", color = MiuixTheme.colorScheme.onBackground)
                Spacer(Modifier.height(4.dp))
                Text(
                    "余额达到这个数才提现。按元填，最多两位小数。",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = text,
                        onValueChange = { text = it; error = "" },
                        label = "金额",
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        " 元",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                if (error.isNotEmpty()) {
                    Text(
                        error,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(text = "取消", onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    TextButton(text = "保存", onClick = {
                        val clean = text.trim()
                        if (!clean.matches(Regex("""\d+(\.\d{1,2})?"""))) {
                            error = "填一个最多两位小数的数，比如 1.00"
                            return@TextButton
                        }
                        val yuan = clean.toDoubleOrNull() ?: 0.0
                        val newFen = (yuan * 100).roundToInt()
                        if (newFen !in 1..100_000) {
                            error = "金额要在 0.01 元到 1000 元之间"
                            return@TextButton
                        }
                        onSave(newFen)
                    })
                }
            }
        }
    }
}
