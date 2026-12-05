package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.theme.EwmTheme

// Inspector page, private geometry (not tokens): the scroll mark's thumb is 4 wide and never
// shorter than 24; it fades out about a second after the last scroll.
private val ScrollMarkWidth = 4.dp
private val ScrollMarkMinLength = 24.dp
private const val ScrollMarkLingerMs = 1000L

/**
 * The inspector's scroll mark (Inspector "滚动位置"): no native scroll bar; a `line-strong`,
 * fully rounded thumb `space-2` in from the end edge, as long as the share of the content in view
 * (at least 24). It exists only while the content is taller than its box and shows while
 * [hovered], while [state] scrolls and about a second after; it fades over `dur-quick`.
 * [forceVisible] shows it at rest (static previews).
 *
 * Put it on the viewport, BEFORE `verticalScroll(state)`, so it draws in viewport coordinates.
 */
@Composable
internal fun Modifier.ewmScrollMark(state: ScrollState, hovered: Boolean, forceVisible: Boolean = false): Modifier {
    val scrolling = state.isScrollInProgress
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) {
            lingering = true
        } else if (lingering) {
            delay(ScrollMarkLingerMs)
            lingering = false
        }
    }
    val show = forceVisible || hovered || scrolling || lingering
    val alpha by animateFloatAsState(if (show) 1f else 0f, ewmTween(EwmTheme.motion.durQuick))
    val color = EwmTheme.colors.lineStrong
    val inset = EwmTheme.space.space2
    return drawWithContent {
        drawContent()
        val max = state.maxValue
        if (alpha <= 0f || max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
        val viewport = size.height
        val total = viewport + max
        val length = maxOf(ScrollMarkMinLength.toPx(), viewport * viewport / total).coerceAtMost(viewport)
        val top = (viewport - length) * (state.value.toFloat() / max)
        val width = ScrollMarkWidth.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) size.width - inset.toPx() - width else inset.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(x, top),
            size = Size(width, length),
            cornerRadius = CornerRadius(width / 2f),
            alpha = alpha,
        )
    }
}
