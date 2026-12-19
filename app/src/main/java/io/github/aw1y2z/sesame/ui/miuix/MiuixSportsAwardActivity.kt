package io.github.aw1y2z.sesame.ui.miuix

import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 体育奖品选择页（2026-12-19 重构第二批），一个 Activity 三种模式：
 * 上海奖品页、其他城市页、单城奖品列表。逐行对冻结确认稿。
 *
 * 照会员权益那套：点刷新才拉（宿主只读拉、落盘缓存），选择页平时读缓存，
 * 不进页自动拉。未开通也能拉且不建档，所以没开通的号能先把上海奖品选好。
 * 预选按账号存城市 + awardId + 名称——上海开瓶器同名两个 ID，只存名称不够。
 *
 * 已开城市确认稿没画（画的是未开通天天3），按设计补：显示服务端实际奖品和
 * 进度，不给选，本地预选不能冒充实际奖品。
 */
class MiuixSportsAwardActivity : MiuixBaseActivity() {
    companion object {
        const val EXTRA_USER_ID = "userId"
        const val EXTRA_MODE = "mode"
        const val MODE_SHANGHAI = "shanghai"
        const val MODE_OTHERS = "others"
    }

    private var userId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_OTHERS
        setAppContent { SportsAwardScreen(this, userId, mode) }
    }

    override fun currentUserId(): String? = userId
}

@Composable
private fun SportsAwardScreen(activity: MiuixSportsAwardActivity, userId: String?, mode: String) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var openCityId by remember { mutableStateOf<String?>(null) }
    val refresh = rememberSportsAction(userId, SportsHostActions.ACTION_AWARDS) { _, _, _ -> tick++ }
    val cache = remember(userId, tick) { userId?.let { SportsStore.readAwards(it) } }
    val choices = remember(userId, tick) {
        userId?.let { SportsStore.readChoices(it) } ?: emptyMap()
    }
    val learned = remember(tick) { SportsStore.learnedProgress() }
    val views = sportsCityViews(cache)
    val accountName = userId?.let { statisticsAccountLabel(it) } ?: ""
    val city = when {
        mode == MiuixSportsAwardActivity.MODE_SHANGHAI -> sportsShanghai(views)
        openCityId != null -> views.firstOrNull { it.cityId == openCityId }
        else -> null
    }
    val title = when {
        city != null && mode == MiuixSportsAwardActivity.MODE_SHANGHAI -> "上海终点奖品"
        city != null -> "${city.cityName}终点奖品"
        mode == MiuixSportsAwardActivity.MODE_SHANGHAI -> "上海终点奖品"
        else -> "其他城市奖品"
    }

    Scaffold(
        topBar = {
            LogTopBar(
                // 顶栏带账号名（确认稿右上角小字）；LogTopBar 没小字位，
                // 账号名跟在标题后面，见对照表
                title = if (accountName.isEmpty()) title else "$title · $accountName",
                onBack = {
                    if (openCityId != null) openCityId = null else activity.finish()
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                val left = when {
                    cache == null -> "还没拉过，点刷新列表"
                    city != null && city.awards != null && city.awards.awards.isNotEmpty() ->
                        "${city.cityName} ${city.awards.awards.size} 件" +
                            (if (city.awards.fetchedAt > 0) " · ${sportsTimeText(city.awards.fetchedAt)} 拉取" else "")
                    city != null && city.opened != null ->
                        "${city.cityName}已开通" +
                            (if (cache.fetchedAt > 0) " · ${sportsTimeText(cache.fetchedAt)} 更新" else "")
                    mode != MiuixSportsAwardActivity.MODE_SHANGHAI && openCityId == null ->
                        "点一座城看该城奖品，可提前各选一件"
                    cache.fetchedAt > 0 -> "${sportsTimeText(cache.fetchedAt)} 拉取"
                    else -> "还没拉过奖品列表"
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = left,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            if (refresh.busy) ToastUtil.show(activity, "正在刷新，稍等")
                            else refresh.start(context, "正在只读拉奖品列表，逐城拉要几秒…")
                        }.padding(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "刷新列表",
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (refresh.busy) " 刷新中…" else " 刷新列表",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary
                        )
                    }
                }
                SportsActionMessage(refresh)
            }
            if (cache?.playState == "INITIALIZE") {
                item {
                    // 状态是上次刷新时的，文案不说得像实时
                    SportsNote(
                        "上次刷新时这个账号还没开通体育乐游记，奖品可以先选好，拉列表不会开通账号。"
                    )
                }
            }
            if (cache == null) {
                item {
                    SportsNote(
                        "还没拉过奖品列表。点上面的刷新列表，支付宝会只读拉一次可选城市和奖品，" +
                            "不会开通账号、不会开城。支付宝当前要是别的账号，这里会直接说清。"
                    )
                }
            } else if (city == null && mode == MiuixSportsAwardActivity.MODE_SHANGHAI) {
                item {
                    SportsNote(
                        "上次刷新里没有上海（可选列表和已开列表里都没有）。点刷新列表再拉一次；" +
                            "还这样的话看异常日志里的原始返回。"
                    )
                }
            } else if (city != null) {
                val opened = city.opened
                if (opened != null) {
                    item { SportsOpenedCityCard(userId, city.cityName, opened) }
                } else {
                    val cityAwards = city.awards
                    if (cityAwards == null || cityAwards.awards.isEmpty()) {
                        item {
                            SportsNote(
                                cityAwards?.error?.takeIf { it.isNotEmpty() }
                                    ?: "这座城的奖品还没拉到，点刷新列表再试。"
                            )
                        }
                    } else {
                        if (cityAwards.error.isNotEmpty()) {
                            item { SportsNote(cityAwards.error) }
                        }
                        val choice = sportsChoiceFor(choices, city.cityId, city.cityName)
                        val sameNames = cityAwards.awards.groupingBy { it.name }.eachCount()
                        item {
                            CardColumn {
                                cityAwards.awards.forEachIndexed { index, award ->
                                    if (index > 0) {
                                        HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                                    }
                                    SportsAwardRow(
                                        userId = userId,
                                        award = award,
                                        selected = choice?.awardId == award.awardId,
                                        sameName = (sameNames[award.name] ?: 0) > 1,
                                        learned = learned[award.awardId],
                                        isShanghai = city.cityName == "上海",
                                        onPick = {
                                            if (userId != null) {
                                                if (choice?.awardId == award.awardId) {
                                                    SportsStore.clearChoice(userId, city.cityId)
                                                } else {
                                                    SportsStore.setChoice(
                                                        userId,
                                                        SportsStore.Choice(
                                                            city.cityId, city.cityName,
                                                            award.awardId, award.name,
                                                            System.currentTimeMillis()
                                                        )
                                                    )
                                                }
                                                tick++
                                            }
                                        }
                                    )
                                }
                            }
                            Text(
                                text = "蓝色角标是官方原样标的，没角标不代表长。城市长短跟奖品走：" +
                                    "本机开过的显示参考值，开城后以服务端为准。再点一次已选的那件可以取消预选。",
                                fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            } else {
                val others = views.filter { it.cityName != "上海" }
                if (others.isEmpty()) {
                    item { SportsNote("上次刷新里没有其他城市，点刷新列表再拉一次。") }
                } else {
                    item {
                        CardColumn {
                            others.forEachIndexed { index, view ->
                                if (index > 0) {
                                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                                }
                                val choice = sportsChoiceFor(choices, view.cityId, view.cityName)
                                val opened = view.opened
                                OriginPreferenceRow(
                                    title = view.cityName,
                                    origin = null,
                                    summary = when {
                                        // 已开的城行改显示实际奖品加进度（确认稿没画，按设计补）
                                        opened != null ->
                                            "实际奖品「${opened.awardName}」 · ${sportsOpenedSummary(opened)}"
                                        view.awards != null && view.awards.error.isNotEmpty() && view.awards.awards.isEmpty() ->
                                            view.awards.error
                                        choice != null && view.cityName == "杭州" ->
                                            "长短跟奖品走，不按城市算；选奖页看角标和参考值"
                                        choice != null -> "选好的奖品开城前下架，这座城会回退并通知你重选"
                                        else -> "没选奖品，这座城不自动开通"
                                    },
                                    onClick = { openCityId = view.cityId },
                                    endContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = when {
                                                    opened != null -> "已开通"
                                                    choice != null -> "已选 1 件"
                                                    else -> "未选"
                                                },
                                                fontSize = 13.sp,
                                                color = if (choice != null || opened != null) {
                                                    MiuixTheme.colorScheme.primary
                                                } else {
                                                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                }
                                            )
                                            OriginRowArrow()
                                        }
                                    }
                                )
                            }
                        }
                        Text(
                            text = "没选奖品的城不自动开通。带「最快7天得」角标的，进城选奖时原样显示。" +
                                "选好的奖品开城前下架，这座城回退并通知你重选，其他城照常。",
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** 已开城市卡（确认稿没画，按设计补）：服务端实际奖品 + 进度，不给选。 */
@Composable
private fun SportsOpenedCityCard(userId: String?, cityName: String, opened: SportsStore.OpenedCity) {
    CardColumn {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SportsAwardImage(userId, opened.awardId, opened.awardType, opened.awardName)
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = opened.awardName.ifEmpty { "（服务端没给奖品名）" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground
                )
                Text(
                    text = "${cityName}已开通，这是服务端实际的终点奖品 · ${sportsOpenedSummary(opened)}" +
                        (if (opened.currentSiteName.isNotEmpty()) " · 当前站点 ${opened.currentSiteName}" else ""),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    text = "开城选奖那一刻服务端就保证这件能拿到，后来下架也不影响这座城，所以这里不用再选。",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SportsAwardRow(
    userId: String?,
    award: SportsStore.Award,
    selected: Boolean,
    sameName: Boolean,
    learned: SportsStore.LearnedProgress?,
    isShanghai: Boolean,
    onPick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onPick() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SportsAwardImage(userId, award.awardId, award.awardType, award.name)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = award.name,
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.onBackground
                )
                if (award.isCash()) {
                    SportsTag("现金", Color(0xFF2E7D32))
                } else {
                    SportsTag("实物", Color(0xFFE65100))
                }
                if (award.fringeText.isNotEmpty()) {
                    // 官方角标原样显示：前端截 7 个字，我们不截，太长就换行
                    SportsTag(award.fringeText, MiuixTheme.colorScheme.primary, bold = true)
                }
            }
            Text(
                text = sportsAwardSummary(award, sameName, learned, isShanghai),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Box(
            modifier = Modifier.size(24.dp).clip(CircleShape)
                .background(
                    if (selected) MiuixTheme.colorScheme.primary else Color.Transparent
                )
                .border(
                    2.dp,
                    if (selected) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.4f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已选",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/**
 * 奖品行小字只说到证据为止：奖品对象只有六个字段，没有价格和总进度。
 * 有本地学习值就给实数标参考值；没有就照确认稿如实写距离开城后才知道，
 * 多数样本 340 万。没角标不等于长，小字不能暗示没角标的就是慢的。
 */
private fun sportsAwardSummary(
    award: SportsStore.Award,
    sameName: Boolean,
    learned: SportsStore.LearnedProgress?,
    isShanghai: Boolean
): String {
    val parts = ArrayList<String>()
    if (award.isCash()) {
        parts.add("现金样本里明显短")
        if (learned != null) parts.add("总进度 ${sportsProgressText(learned.totalProgress)}（参考值）")
        if (isShanghai) parts.add("没选时的默认")
    } else if (learned != null) {
        parts.add("总进度 ${sportsProgressText(learned.totalProgress)}（参考值，本机开过）")
        parts.add("走完去兑换页填地址")
    } else if (award.fringeText.isNotEmpty()) {
        parts.add("官方角标")
        parts.add("距离开城后才知道")
    } else {
        parts.add("距离开城后才知道，多数样本 340 万")
        parts.add("走完要去兑换页填地址")
    }
    if (sameName) parts.add("同名有两件，按图片认，存的是奖品 ID")
    return parts.joinToString(" · ")
}

@Composable
private fun SportsTag(text: String, color: Color, bold: Boolean = false) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = color
        )
    }
}

/**
 * 奖品缩略图：读宿主刷新时下到账号目录的文件，下不到/还没下就回落占位色块
 * 加现金/实物字（确认稿的图本身就是渐变占位）。界面进程不联网拉图。
 */
@Composable
internal fun SportsAwardImage(userId: String?, awardId: String, awardType: String, name: String) {
    val bitmap = remember(userId, awardId) {
        try {
            val file = userId?.let { SportsStore.awardImageFile(it, awardId) }
            if (file != null && file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
        } catch (t: Throwable) {
            null
        }
    }
    Box(
        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = if (awardType == "BENEFIT" && name.contains("现金")) "现金" else "实物",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.primary
            )
        }
    }
}
