package io.github.aw1y2z.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text

/**
 * 来源徽标（2026-12-12 用户定）：从 Sesame-F 移植的配置项后面加绿色实心圆白字 F，
 * 从 XR 移植的加蓝色实心圆白字 X，对来源的小小致敬。只标移植来的配置项，
 * mod 原有配置项不标；新移植时把字段码加进对应集合。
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
    "threeHoursPlay", "threeHoursAiBaseUrl", "threeHoursAiModel", "threeHoursAiApiKey", "threeHoursTtsUrl",
    "wsyhPlay", "wsyhTaskPlay", "wsyhLotteryPlay"
)

internal val LOVESKY_ORIGIN_FIELD_CODES: Set<String> = setOf(
    // 翻倍卡路线 / 庄园编排（Lovesky）
    "smartUseRobExpandCard", "robExpandCardPlanMode", "robExpandCardMaxRouteDays", "robExpandCardLimits",
    "farmFoodFullCustomEnabled", "farmFoodFullMargin", "makeSnackReserveFood", "earliestMakeSnackTime",
    "enableLinkGameTask", "maxGameTaskSubmitPerDay", "miniGameTaskBlackList"
)

internal enum class FieldOrigin { F, XR, LOVESKY }

internal fun fieldOrigin(code: String): FieldOrigin? = when (code) {
    in F_ORIGIN_FIELD_CODES -> FieldOrigin.F
    in XR_ORIGIN_FIELD_CODES -> FieldOrigin.XR
    in LOVESKY_ORIGIN_FIELD_CODES -> FieldOrigin.LOVESKY
    else -> null
}

/** 来源底色：F 透明绿 / XR 透明蓝（2026-12-12 用户定：标题整块底色，不带圆标） */
internal fun originBlockColor(origin: FieldOrigin): Color =
    when (origin) {
        FieldOrigin.F -> Color(0xFF2E9E4F).copy(alpha = 0.16f)
        FieldOrigin.XR -> Color(0xFF2F6FDE).copy(alpha = 0.16f)
        FieldOrigin.LOVESKY -> Color(0xFFE07B24).copy(alpha = 0.16f)
    }

/** 标题块底色（垫在标题文字后面，宽度由调用方按标题实测传入） */
@Composable
internal fun OriginTitleBlock(origin: FieldOrigin, width: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(width = width, height = 26.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .background(originBlockColor(origin))
    )
}
