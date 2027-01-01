package io.github.aw1y2z.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 来源徽标（2026-12-12 用户定，12-14 补 Lovesky 橙）：标题整块带透明底色
 * （F 绿 / XR 蓝 / Lovesky 橙），不带圆标，对来源的小小致敬。
 * 只标移植来的配置项，mod 原有配置项不标；新移植时把字段码加进对应集合。
 */
internal val F_ORIGIN_FIELD_CODES: Set<String> = setOf(
    // 体育乐游记：2026-12-19 重构后只剩前进拉条是 F 原版。总闸是我们加的本不该标，
    // 两个 Lovesky 项（自动做任务/任务上限）原先误标 F 绿，这次随开关删除一并清掉
    "sportsMaxForwardPerRun",
    "wishCamp", "wishCampInterval",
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
    "pvpQuizMode",
    "smartUseRobExpandCard", "robExpandCardPlanMode", "robExpandCardMaxRouteDays", "robExpandCardLimits",
    "farmFoodFullCustomEnabled", "farmFoodFullMargin", "makeSnackReserveFood", "earliestMakeSnackTime",
    "enableLinkGameTask", "maxGameTaskSubmitPerDay", "miniGameTaskBlackList",
    // 小镇 / 读书听书 / 理财稳当当（Lovesky）
    "omegakoiTownPlay", "antBookReadPlay", "readBook",
    "dayDaySavePlay", "dayDaySaveIntervalHours", "dayDaySaveCheckIn",
    // 好家无忧卡（Lovesky）
    "haojiaWuyouPlay", "haojiaWuyou",
    "entityRedPacketPlay", "inspect", "claimCompleted", "dailyLottery", "coinGame", "payAwardTasks", "cookGame",
    // 会员积分兑换完善（Lovesky，原兑换权益/权益列表为 mod 原有不标）
    "memberPointExchangeSecKill", "memberPointExchangeSecKillTimes", "memberPointExchangeCustom"
)

internal val GR_ORIGIN_FIELD_CODES: Set<String> = setOf(
    // 好友管理（gr，2026-12-24 移植）
    "addEnable", "avgEnable", "avgEnergy", "cleanupEnable", "clearAddInterval", "contactPrefix", "contactPrefixEnabled", "contactsClear", "contactsCommonOnly", "contactsGenerate", "contactsImport", "contactsSearchOnly", "contactsStats", "dailyLimit", "delSingleDeleted", "dryRun", "failPauseMin", "filterNoAvatar", "filterNoGender", "filterNotRealName", "filterProtected", "forceCleanup", "greetingTemplates", "groupList", "intervalMaxMin", "keepMin", "manageEnable", "maxFailPerDay", "maxPerDay", "minForestEnergy", "retryCount", "retryIntervalMin", "shieldEnable", "shieldHours", "singleDeletedList", "sourceContacts", "sourceFish", "sourceGroup", "sourceOther", "sourcePhoneSearch", "sourcePk", "sourcePvp", "startHour", "targetGender", "totalEnable", "totalEnergy", "viewPendingList", "weekEnable", "weekEnergy", "whiteList",
    // 赚工分（gr，2026-12-25 移植）
    "zhuanGongFen", "zhuanGongFenSignIn", "zhuanGongFenInterval",
    // 鲸探祈福（gr，2027-01-01 移植）
    "jingTanBlessingPlay", "jingTanBlessingTask", "jingTanBlessingPond", "jingTanBlessingVisitFriend", "jingTanBlessingMeditation", "jingTanBlessingTreasure", "jingTanBlessingIncense"
)

internal enum class FieldOrigin { F, XR, LOVESKY, GR }

internal fun fieldOrigin(code: String): FieldOrigin? = when (code) {
    in F_ORIGIN_FIELD_CODES -> FieldOrigin.F
    in XR_ORIGIN_FIELD_CODES -> FieldOrigin.XR
    in LOVESKY_ORIGIN_FIELD_CODES -> FieldOrigin.LOVESKY
    in GR_ORIGIN_FIELD_CODES -> FieldOrigin.GR
    else -> null
}

/** 来源底色：F 透明绿 / XR 透明蓝 / Lovesky 透明橙（标题整块底色，不带圆标） */
internal fun originBlockColor(origin: FieldOrigin): Color =
    when (origin) {
        FieldOrigin.F -> Color(0xFF2E9E4F).copy(alpha = 0.16f)
        FieldOrigin.XR -> Color(0xFF2F6FDE).copy(alpha = 0.16f)
        FieldOrigin.LOVESKY -> Color(0xFFE07B24).copy(alpha = 0.16f)
        FieldOrigin.GR -> Color(0xFF7B4FD0).copy(alpha = 0.16f)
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
 * 标题块与小字的间隔：小字与标题在同一列里（标题块下 2dp），不许再把小字
 * 移出行外单独成行——那样右侧开关/箭头只对着标题行，整列看着是散的
 * （2026-12-15 用户纠正）。魔盒入口行、字段行、SELECT 行、搜索行共用
 * [OriginPreferenceRow] 这一套，不许各写各的 padding。
 */
internal val ORIGIN_SUMMARY_TOP_PADDING: Dp = 2.dp

/** 行文字左缩进：标题字形与小字都从 16dp 起，与无徽标行对齐（色块向左溢出到 6dp）。 */
private val ORIGIN_ROW_TEXT_START: Dp = 16.dp
private val ORIGIN_ROW_MIN_HEIGHT: Dp = 56.dp

/**
 * 标题本身：有来源时色块真实包住文字（不是在 Preference 上叠一块猜位置的色块），
 * 上下等距内边距保证文字在色块内纵向居中；无来源时补同样的上下内边距，
 * 使有/无徽标两类行的标题高、小字位置、整列高度一致。
 * 裁掉字体首尾额外行距（includeFontPadding=false + LineHeightStyle Trim.Both），
 * 否则行盒比字形高且偏下，单行看着不居中、换行后首尾两行更明显。
 * 长标题在列宽内换行，色块高度随行数长，仍上下等距。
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
        Text(
            text = text,
            style = titleStyle,
            color = color,
            modifier = modifier.padding(vertical = ORIGIN_TITLE_VERTICAL_PADDING)
        )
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
 * 标题 + 小字 + 右侧控件的共用行（魔盒入口行 / 配置字段行 / SELECT 行 / 搜索行）。
 *
 * 布局由真实排版保证，不再叠色块猜 Preference 内部位置：
 * - 左列（weight 占满剩余宽）：标题（有来源时色块包住）+ 小字，同一列上下排，
 *   小字左缘与标题字形对齐（都从 16dp 起，色块向左溢出到 6dp）；
 * - 右侧控件（开关/箭头/跳转图标）与左列整列纵向居中对齐——小字再多行、
 *   标题再换行，控件都对着整列的中间，不只对着标题行；
 * - 左列与控件之间固定留 8dp，长标题/长小字只在左列内换行，
 *   不会钻到控件底下，也不会被色块下沿压住（色块是标题自身的背景，
 *   小字排在色块下方 2dp，结构上不重叠）。
 *
 * @param summary 小字（值摘要/说明/置灰原因合并后的文本，可多行）；为空不占行。
 * @param summaryFontSize 入口行小字 13sp 时传，其余用 body2 原字号。
 * @param onClick 整行点击；为空时整行不可点（右侧控件自身仍可点）。
 * @param endContent 右侧控件，自身消费触摸（开关只拨开关、跳转图标只跳转）。
 */
@Composable
internal fun OriginPreferenceRow(
    title: String,
    origin: FieldOrigin?,
    summary: String?,
    modifier: Modifier = Modifier,
    summaryFontSize: TextUnit? = null,
    onClick: (() -> Unit)? = null,
    endContent: @Composable () -> Unit = {}
) {
    var rowModifier = modifier.fillMaxWidth().heightIn(min = ORIGIN_ROW_MIN_HEIGHT)
    if (onClick != null) {
        rowModifier = rowModifier.clickable { onClick() }
    }
    Row(
        modifier = rowModifier.padding(
            // 有色块时列左缘是色块左缘（6dp），字形/小字仍从 16dp 起；
            // 无色块时列左缘就是字形左缘（16dp）。两类行文字左缘一致。
            start = if (origin != null) ORIGIN_ROW_TEXT_START - ORIGIN_TITLE_HORIZONTAL_PADDING
                    else ORIGIN_ROW_TEXT_START,
            end = ORIGIN_ROW_TEXT_START,
            top = 12.dp,
            bottom = 12.dp
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            OriginTitleText(
                text = title,
                origin = origin,
                color = MiuixTheme.colorScheme.onBackground
            )
            if (!summary.isNullOrBlank()) {
                val summaryStyle = MiuixTheme.textStyles.body2
                Text(
                    text = summary,
                    style = if (summaryFontSize == null) summaryStyle
                            else summaryStyle.copy(fontSize = summaryFontSize),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(
                        start = if (origin != null) ORIGIN_TITLE_HORIZONTAL_PADDING else 0.dp,
                        top = ORIGIN_SUMMARY_TOP_PADDING
                    )
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        endContent()
    }
}

/** 行尾右箭头（与 ArrowPreference / 魔盒入口行同款：Material KeyboardArrowRight，16dp）。 */
@Composable
internal fun OriginRowArrow() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.size(16.dp)
    )
}
