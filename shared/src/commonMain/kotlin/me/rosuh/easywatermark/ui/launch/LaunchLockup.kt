package me.rosuh.easywatermark.ui.launch

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.MeshGradientPainter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import me.rosuh.easywatermark.ui.LocalShellObscured
import me.rosuh.easywatermark.ui.StartupTrace
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.isLightSet
import me.rosuh.easywatermark.ui.theme.motionAllowsDecorativeLoop

/**
 * The Lockup (LaunchPhone "品牌", the same on every Launch): the logo at `logo-launch` over one line
 * in `display` ([text]: the app name on touch, the drop hint on Desktop), `space-12` apart, centred.
 * The logo is not announced; the line is, once, as a heading. The line never shrinks or truncates:
 * it wraps and stays centred. [logoModifier] and [onTextLayout] let the screen measure the parts the
 * backdrop keeps clear of.
 */
@Composable
internal fun LaunchLockup(
    text: String,
    modifier: Modifier = Modifier,
    animateLogo: Boolean = true,
    logoModifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(EwmTheme.space.space12),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LaunchLogo(logoModifier, animate = animateLogo)
        EwmText(
            text,
            textModifier.semantics { heading() },
            style = EwmTheme.type.display,
            color = EwmTheme.colors.ink,
            textAlign = TextAlign.Center,
            onTextLayout = onTextLayout,
        )
    }
}

/**
 * The EasyWatermark mark (design system `assets/Logo`, copied from the launcher foreground): the
 * colour mark (its radial gradient) on the dark set, the single-ink mark in `ink` on the light set,
 * where the colours fall under 2:1. Under Full motion the colour mark keeps today's gradient sweep
 * (lead's ruling on ADR-0045-D1); it is still under Reduced and Off, on the light set, while the
 * shell is obscured and while Launch is not resumed. Never announced.
 */
@Composable
internal fun LaunchLogo(modifier: Modifier = Modifier, animate: Boolean = true) {
    val width: Dp = EwmTheme.size.logoLaunch
    val height = width * (LaunchMarkViewportHeight / LaunchMarkViewportWidth)
    val light = EwmTheme.colors.isLightSet()
    val painter = rememberVectorPainter(LaunchMarkVector)
    val sized = modifier.width(width).height(height)
    if (light) {
        Image(painter, contentDescription = null, modifier = sized, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(EwmTheme.colors.ink))
        return
    }
    val motionOk = motionAllowsDecorativeLoop(currentMotionPolicy())
    val obscured = LocalShellObscured.current
    val resumed by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // The first paint stays plain, so a cold Launch does not set up the offscreen sweep on the
    // frame that decodes resources. Not keyed on [obscured]: the About overlay must not restart it.
    var sweepReady by remember { mutableStateOf(false) }
    LaunchedEffect(animate, motionOk) {
        if (!animate || !motionOk) {
            sweepReady = false
            StartupTrace.markOnce("mesh_skipped")
            return@LaunchedEffect
        }
        withFrameNanos { }
        withFrameNanos { }
        sweepReady = true
        StartupTrace.markOnce("mesh_ready")
    }
    val sweeping = animate && motionOk && sweepReady && !obscured && resumed.isAtLeast(Lifecycle.State.RESUMED)
    if (!sweeping) {
        Image(painter, contentDescription = null, modifier = sized, contentScale = ContentScale.Fit)
        return
    }
    val pos = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        // Ticks rather than a frame clock: the sweep is slow and an idle Launch should not draw at 60 fps.
        var elapsed = 0L
        val period = 2L * LogoSweepMs
        while (true) {
            val cycle = (elapsed % period).toFloat()
            val half = LogoSweepMs.toFloat()
            val t = if (cycle <= half) cycle / half else 2f - cycle / half
            pos.floatValue = 1f - 0.9f * t
            delay(LogoSweepTickMs)
            elapsed += LogoSweepTickMs
        }
    }
    val mesh = remember {
        MeshGradientPainter(rows = 2, columns = 2, hasBicubicColor = true) {
            val p = pos.floatValue
            val ox = (1.1f - p) * 0.9f - 0.45f
            val oy = p * 0.65f - 0.25f
            setVertex(0, 0, Offset(0f, 0f), LogoAmber)
            setVertex(0, 1, Offset((0.5f + ox * 0.55f).coerceIn(0.05f, 0.95f), (oy * 0.35f).coerceIn(0f, 0.45f)), LogoGold)
            setVertex(0, 2, Offset(1f, 0f), LogoLime)
            setVertex(1, 0, Offset((oy * 0.25f).coerceIn(0f, 0.35f), (0.5f + ox * 0.2f).coerceIn(0.15f, 0.85f)), LogoGold)
            setVertex(1, 1, Offset((0.4f + ox).coerceIn(0.1f, 0.9f), (0.45f - oy * 0.55f).coerceIn(0.1f, 0.9f)), LogoLime)
            setVertex(1, 2, Offset((1f - oy * 0.2f).coerceIn(0.65f, 1f), (0.5f + ox * 0.25f).coerceIn(0.15f, 0.85f)), LogoCyan)
            setVertex(2, 0, Offset(0f, 1f), LogoLime)
            setVertex(2, 1, Offset((0.5f - ox * 0.4f).coerceIn(0.05f, 0.95f), 1f), LogoCyan)
            setVertex(2, 2, Offset(1f, 1f), LogoCyan)
        }
    }
    Box(sized.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        Image(painter, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Box(
            Modifier
                .fillMaxSize()
                // The sweep is read in the layer, so a tick redraws without recomposing.
                .graphicsLayer {
                    blendMode = BlendMode.SrcAtop
                    translationX = pos.floatValue * 0.001f
                }
                .paint(mesh),
        )
    }
}

// The logo's own palette (assets/Logo/mark.svg stops) and its sweep: brand artwork, not UI tokens.
// Guide 12 keeps the sweep's timing ("logoSweepMs 保留"); v21 has no token for it.
private val LogoAmber = Color(0xFFFFA51F)
private val LogoGold = Color(0xFFFFD703)
private val LogoLime = Color(0xFFC0FF39)
private val LogoCyan = Color(0xFF00FFE0)
private const val LogoSweepMs = 2500
private const val LogoSweepTickMs = 80L

private const val LaunchMarkViewportWidth = 41.66f
private const val LaunchMarkViewportHeight = 33f

/** assets/Logo/mark.svg: three shapes filled with the radial gradient, viewBox (33.17, 37.5, 41.66, 33). */
private val LaunchMarkVector: ImageVector by lazy {
    val fill = Brush.radialGradient(
        0f to LogoAmber,
        0.45367f to LogoGold,
        0.765625f to LogoLime,
        1f to LogoCyan,
        center = Offset(71.25f, 34.5f),
        radius = 62.1053f,
    )
    ImageVector.Builder(
        name = "EwmMark",
        defaultWidth = Dp(LaunchMarkViewportWidth),
        defaultHeight = Dp(LaunchMarkViewportHeight),
        viewportWidth = LaunchMarkViewportWidth,
        viewportHeight = LaunchMarkViewportHeight,
    ).apply {
        group(translationX = -33.17f, translationY = -37.5f) {
            for (d in LaunchMarkPaths) {
                addPath(pathData = addPathNodes(d), fill = fill)
            }
        }
    }.build()
}

private val LaunchMarkPaths = listOf(
    "M37.5,70.5V69.242L70.5,50.189V70.5H37.5Z",
    "M73.18,41.021L33.17,64.121L34.82,66.979L74.83,43.879L73.18,41.021Z",
    "M70.5,37.5V38.758L37.5,57.811V37.5H70.5Z",
)
