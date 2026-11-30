package io.github.aw1y2z.sesame.ui.miuix

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 自定义小开关（设置页重构第 3 项）：单独画，不用 Miuix Switch 的 0.8f 缩放。
 *
 * <p>0.8f 缩放是已证实的 bug 根源：Miuix 开关开启时白圆本来就不贴边，缩放后
 * 绘制与占位错开，开启态白圆顶到轨道边、关闭态却留边距。单独画就按真实尺寸画，
 * 两边边距严格对称。
 *
 * <p>尺寸（0.1844）：视觉轨道 28×16dp（与跳转图标 glyph 同高），圆角 8dp；
 * 白圆直径 12dp、上下左右各留 2dp；开启态轨道用 Miuix 蓝（主题 primary），
 * 关闭态用灰；白圆位置随动画在左右两个 2dp 边距之间滑动。
 * <p>视觉尺寸和触摸尺寸分开：外层盒子布局只占 44×24dp（标题行随之收窄），
 * 里层可点盒子用 requiredSize 顶到 44×36dp、上下各溢出 6dp——Compose 的
 * 命中测试按节点实际边界走、不裁剪到父级，所以溢出部分照样能点到；
 * 溢出只发生在卡片内部（卡片上下各有 8dp 内边距），不会碰到别的卡片。
 * 只用在分组目录入口行开关（和新的切号入口开关、启用模块行）；页内开关仍用 Miuix 的。
 *
 * @param onDisabledClick 置灰时点开关的回调（如单账号时点切号开关弹 Toast）；为空则置灰时不响应
 */
@Composable
fun CustomSmallSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDisabledClick: (() -> Unit)? = null
) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        label = "customSmallSwitch"
    )
    val trackOn = MiuixTheme.colorScheme.primary
    val trackOff = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f)
    val trackColor = lerp(trackOff, trackOn, progress)
    // 布局 44×24dp；里层可点盒子 requiredSize 顶到 44×36dp（上下各溢出 6dp），触摸区不变
    Box(modifier = modifier.size(width = 44.dp, height = 24.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .requiredSize(width = 44.dp, height = 36.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .toggleable(
                    value = checked,
                    onValueChange = onCheckedChange,
                    role = Role.Switch,
                    enabled = enabled
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(width = 28.dp, height = 16.dp)) {
                val w = size.width
                val h = size.height
                val radius = h / 2f
                drawRoundRect(
                    color = trackColor,
                    cornerRadius = CornerRadius(radius, radius)
                )
                // 白圆：左右边距严格对称 2dp，开启/关闭都不贴边
                val marginPx = 2.dp.toPx()
                val thumbR = (h - marginPx * 2f) / 2f
                val cx = marginPx + thumbR + progress * (w - marginPx * 2f - thumbR * 2f)
                drawCircle(
                    color = Color.White,
                    radius = thumbR,
                    center = Offset(cx, h / 2f)
                )
            }
        }
        if (!enabled && onDisabledClick != null) {
            // 置灰时盖一层透明可点区域：点一下走 onDisabledClick（如弹 Toast 说清原因），
            // 覆盖范围与可点盒子一致（44×36dp）
            Box(
                Modifier
                    .requiredSize(width = 44.dp, height = 36.dp)
                    .clickable { onDisabledClick() }
            )
        }
    }
}
