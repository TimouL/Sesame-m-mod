package io.github.aw1y2z.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 来源徽标（2026-12-12 用户定，12-14 补 Lovesky 橙）：标题整块带透明底色
 * （F 绿 / XR 蓝 / Lovesky 橙），不带圆标，对来源的小小致敬。
 * 只标移植来的配置项，mod 原有配置项不标；新移植时把字段码加进对应集合。
 */
internal val F_ORIGIN_FIELD_CODES: Set<String> = setOf(
    // 体育游乐记（F + Lovesky 任务自动完成）
    "sportsPlay", "sportsAutoSupplyPoints", "sportsAutoClaimTaskReward", "sportsAutoDoTasks",
    "sportsMaxTaskPerRun", "sportsAutoSwitchRecord", "sportsMaxForwardPerRun",
    // 种花大作战
    "plantingFlowersPlay", "plantingFlowers", "plantingFlowersShareEnable",
    "plantingFlowersManualToken", "plantingFlowersManualSecret", "plantingFlowersAssistListUrl",
    "plantingFlowersAssistPushUrl", "plantingFlowersRecordPushUrl",
    // 我的快递（福利加/裹粒橙）
    "expressPlay", "KuaiDiFuLiJia", "parcelJourney",
    // 天天赚现金
    "dailyCashPlay", "dailyCashCheckIn", "dailyCashReceiveCash",
    // 好运卡 / 实体红包 / 消费金
    "luckCardPlay", "luckCardIntervalHours", "luckCardInspect",
    "promoprodPlay", "promoprodIntervalHours", "promoprodInspect", "promoprodClaimCompleted",
    "consumeGoldPlay", "consumeGoldIntervalHours",
    "videoRewardsPlay", "videoRewardsIntervalHours", "videoRewardsMinPlaybackSeconds", "videoRewardsReserve",
    "animalGuessPlay", "animalGuessCheckIn",
    "youthPrivilegePlay", "youthPrivilegeIntervalHours", "youthPrivilegeCheckIn",
    // 健康岛红包碎片兑换（运动分组）
    "neverlandExchangeEnable", "neverlandExchangeIntervalHours", "neverlandExchangePieces",
    "neverlandExchangePrizeId", "neverlandExchangeMaxPieces",
    // 助农刮刮乐（农场分组）
    "supportAgriDraw"
)

internal val XR_ORIGIN_FIELD_CODES: Set<String> = setOf(
    // 花花卡 / 车神卡 / 余额宝 / 贴纸世界 / 3小时公益 / 网商银行（魔盒）
    "huaHuaKaPlay", "huaHuaKaTask", "huaHuaKaFlop",
    "carGodCardPlay",
    "yebPlay", "yebExpGoldPlay", "yebFishPlay",
    "stickerWorldPlay",
    "threeHoursPlay", "threeHoursTtsUrl",
    "wsyhPlay", "wsyhTaskPlay", "wsyhLotteryPlay",
    // 购买家具（庄园家庭，XR 220012）
    "buyFurniture"
)

internal val LOVESKY_ORIGIN_FIELD_CODES: Set<String> = setOf(
    // 翻倍卡路线 / 庄园编排（Lovesky）
    "smartUseRobExpandCard", "robExpandCardPlanMode", "robExpandCardMaxRouteDays", "robExpandCardLimits",
    "farmFoodFullCustomEnabled", "farmFoodFullMargin", "makeSnackReserveFood", "earliestMakeSnackTime",
    "enableLinkGameTask", "maxGameTaskSubmitPerDay", "miniGameTaskBlackList",
    // 小镇 / 读书听书 / 理财稳当当（Lovesky）
    "omegakoiTownPlay", "antBookReadPlay", "readBook",
    "dayDaySavePlay", "dayDaySaveIntervalHours", "dayDaySaveCheckIn",
    // 好家无忧卡（Lovesky）
    "haojiaWuyouPlay", "haojiaWuyou",
    // 会员积分兑换完善（Lovesky，原兑换权益/权益列表为 mod 原有不标）
    "memberPointExchangeSecKill", "memberPointExchangeSecKillTimes", "memberPointExchangeCustom"
)

internal enum class FieldOrigin { F, XR, LOVESKY }

internal fun fieldOrigin(code: String): FieldOrigin? = when (code) {
    in F_ORIGIN_FIELD_CODES -> FieldOrigin.F
    in XR_ORIGIN_FIELD_CODES -> FieldOrigin.XR
    in LOVESKY_ORIGIN_FIELD_CODES -> FieldOrigin.LOVESKY
    else -> null
}

/** 来源底色：F 透明绿 / XR 透明蓝 / Lovesky 透明橙（标题整块底色，不带圆标） */
internal fun originBlockColor(origin: FieldOrigin): Color =
    when (origin) {
        FieldOrigin.F -> Color(0xFF2E9E4F).copy(alpha = 0.16f)
        FieldOrigin.XR -> Color(0xFF2F6FDE).copy(alpha = 0.16f)
        FieldOrigin.LOVESKY -> Color(0xFFE07B24).copy(alpha = 0.16f)
    }

/*
 * 色块与文字纵向居中（2026-12-14 用户指出：以往色块固定 26dp 高、顶偏移写死 6dp，
 * 而 Miuix 行标题实际在 insideMargin 16dp 之下，色块整体偏上约 7dp，换行时更对不上）。
 * 统一口径：色块上下各留 4dp、左右各留 10dp 包住文字本身，文字在色块内居中；
 * 换行时色块高度随行数长，仍上下等距。
 */
internal val ORIGIN_TITLE_HORIZONTAL_PADDING: Dp = 10.dp
internal val ORIGIN_TITLE_VERTICAL_PADDING: Dp = 4.dp

/**
 * 色块行摘要共用间隔（入口行口径）：摘要一律在行下，距标题块 2dp、下留 6dp。
 * 魔盒入口行、BOOLEAN/非BOOLEAN 字段行、SELECT 行、搜索结果行共用这一套，
 * 不许各写各的 padding。
 */
internal val ORIGIN_SUMMARY_TOP_PADDING: Dp = 2.dp
internal val ORIGIN_SUMMARY_BOTTOM_PADDING: Dp = 6.dp

/** 行下摘要小字（字段行/SELECT/搜索共用；入口行在自带横向 padding 内只借上下间隔） */
@Composable
internal fun OriginSummaryText(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.fillMaxWidth().padding(
            start = 16.dp, end = 16.dp,
            top = ORIGIN_SUMMARY_TOP_PADDING, bottom = ORIGIN_SUMMARY_BOTTOM_PADDING
        )
    )
}


/** Miuix BasicComponent 默认 insideMargin 四边 16dp、行最小高 56dp（库默认值）。 */
private val PREFERENCE_INSIDE_MARGIN: Dp = 16.dp
private val PREFERENCE_MIN_HEIGHT: Dp = 56.dp

/**
 * 自己渲染标题时用（魔盒入口行）：文字带底色，上下等距内边距保证纵向居中。
 * 裁掉字体首尾额外行距（includeFontPadding=false + LineHeightStyle Trim.Both），
 * 否则行盒比字形高且偏下，单行看着不居中、换行后首尾两行更明显。
 */
@Composable
internal fun OriginTitleText(
    text: String,
    origin: FieldOrigin?,
    color: Color,
    modifier: Modifier = Modifier
) {
    val titleStyle = MiuixTheme.textStyles.headline1.copy(
        fontWeight = FontWeight.Medium,
        lineHeight = 20.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both
        )
    )
    if (origin == null) {
        Text(text = text, style = titleStyle, color = color, modifier = modifier)
        return
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(originBlockColor(origin)),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            style = titleStyle,
            color = color,
            modifier = Modifier.padding(
                horizontal = ORIGIN_TITLE_HORIZONTAL_PADDING,
                vertical = ORIGIN_TITLE_VERTICAL_PADDING
            )
        )
    }
}

/**
 * 字段行用：Miuix Preference 只收标题字符串，没法给标题文字本身上底色，
 * 只能在行上叠一块色块对准标题。按标题真实样式（headline1 17sp 中粗）
 * 在可用宽度内实测（含换行行数与最长行宽），色块宽高 = 文字宽高 + 上下左右内边距，
 * 顶边对齐「标题顶 - 4dp」，文字恰好落在色块正中；换行时色块随行数变高。
 *
 * @param hasSummary 行带摘要时标题顶就是 insideMargin 16dp；无摘要时行高被最小高
 *   56dp 撑起、内容纵向居中，标题顶按 (56 - 标题高) / 2 算（不小于 16dp）。
 * @param endReserveDp 行尾控件占宽（开关/箭头等），测换行宽度时扣掉，避免测得比实际宽。
 */
@Composable
internal fun OriginTitleOverlay(
    origin: FieldOrigin,
    title: String,
    hasSummary: Boolean,
    endReserveDp: Dp,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val titleStyle: TextStyle = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.Medium)
    BoxWithConstraints(modifier = modifier) {
        // 标题可用宽 = 行宽 - 左 insideMargin - 右 insideMargin - 行尾控件 - 标题与控件间距 8dp
        val titleMaxWidth = (maxWidth - PREFERENCE_INSIDE_MARGIN * 2 - endReserveDp - 8.dp)
            .coerceAtLeast(0.dp)
        val layout = textMeasurer.measure(
            text = title,
            style = titleStyle,
            constraints = Constraints(maxWidth = with(density) { titleMaxWidth.roundToPx() })
        )
        val textWidth = with(density) { layout.size.width.toDp() }
        val textHeight = with(density) { layout.size.height.toDp() }
        val titleTop = if (hasSummary) {
            PREFERENCE_INSIDE_MARGIN
        } else {
            maxOf(PREFERENCE_INSIDE_MARGIN, (PREFERENCE_MIN_HEIGHT - textHeight) / 2)
        }
        Box(
            modifier = Modifier
                .offset(
                    x = PREFERENCE_INSIDE_MARGIN - ORIGIN_TITLE_HORIZONTAL_PADDING,
                    y = titleTop - ORIGIN_TITLE_VERTICAL_PADDING
                )
                .size(
                    width = textWidth + ORIGIN_TITLE_HORIZONTAL_PADDING * 2,
                    height = textHeight + ORIGIN_TITLE_VERTICAL_PADDING * 2
                )
                .clip(RoundedCornerShape(8.dp))
                .background(originBlockColor(origin))
        )
    }
}
