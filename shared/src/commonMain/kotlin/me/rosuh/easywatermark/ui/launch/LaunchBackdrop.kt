package me.rosuh.easywatermark.ui.launch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.ui.LocalShellObscured
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.theme.EwmColors
import me.rosuh.easywatermark.ui.theme.EwmOpacity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy

/**
 * Where the Launch content sits, in the Launch root's dp, measured by [me.rosuh.easywatermark.ui.LaunchScreen]:
 * what the backdrop keeps clear of at rest and fades toward ([logo], [lineRects]), and what a
 * framing keeps clear of (also [button], [about], [drop]). Writes of equal values are ignored.
 */
@Stable
internal class LaunchAnchors {
    var logo: LaunchRect? by mutableStateOf(null)
    /** The Lockup text's lines, each its own box (the ink of the words, not the column). */
    var lineRects: List<LaunchRect> by mutableStateOf(emptyList())
    var button: LaunchRect? by mutableStateOf(null)
    var about: LaunchRect? by mutableStateOf(null)
    /** The drop area's box (its corners carry crop marks), DropArea layout only. */
    var drop: LaunchRect? by mutableStateOf(null)

    /** The logo and the line, as the rest arrangement and the fade see them. */
    fun parts(): List<LaunchRect>? {
        val l = logo ?: return null
        if (lineRects.isEmpty()) return null
        val text = lineRects.reduce { a, b -> LaunchRect(min(a.l, b.l), min(a.t, b.t), max(a.r, b.r), max(a.b, b.b)) }
        return listOf(l, text)
    }
}

/**
 * The drift clock and the framing in progress. [elapsed] is the only state the draw reads, so a
 * tick redraws and never recomposes; [frame] is computed once per tick for both draw layers.
 */
@Stable
private class LaunchClock {
    /** Milliseconds of drift since the rest arrangement. */
    var elapsed by mutableFloatStateOf(0f)
    /** Bumped when a framing is withdrawn outside a tick, so the draw drops it at once. */
    var stamp by mutableIntStateOf(0)
    var framing: ActiveFraming? = null
    var frame: LaunchFramingFrame? = null
    var lastFar = -1f

    fun stop() {
        if (framing != null || frame != null) stamp++
        framing = null
        frame = null
        lastFar = -1f
    }
}

private class ActiveFraming(
    val plan: LaunchFramingPlan,
    val pick: LaunchFramingPick,
    /** The far drift's progress (0..1) when it started. */
    val startFar: Float,
    val startElapsed: Float,
)

/** The rasterised marks of one field: the far and the near layer's, and the framed one once a plan exists. */
private class LayerArt(val far: MarkArt, val near: MarkArt)

/**
 * Whether the backdrop's drift (and the framing that follows its far layer) runs: under Full motion
 * only, once the field is drawable, while Launch is resumed and uncovered (ADR-0045-D4, guide 05:
 * Reduced and Off stand at the rest arrangement, no framing). Pure, pinned by tests.
 */
internal fun launchBackdropRuns(ready: Boolean, policy: MotionPolicy, resumed: Boolean, covered: Boolean): Boolean =
    ready && policy == MotionPolicy.Full && resumed && !covered

/**
 * The Launch backdrop (ADR-0045-D3 to D5; LaunchPhone "底纹"; guide 12 "Launch 的取景"): the
 * saved watermark [mark] as two layers drifting along its angle, faded out toward the Lockup and,
 * now and then, one far mark framed. Fills the window, under the system bars too; decoration only
 * (not focusable, not announced); drawn outside `CommonWatermarkPipeline`.
 *
 * Nothing is drawn until [mark] is resolved, the Lockup measured and the marks rasterised (off the
 * main thread); then it fades in over `dur-view` (at once under Reduced and Off), so the first
 * frame is the opaque stage alone and the default watermark is never shown in place of the saved
 * one (lead's ruling D3a). The drift and the framing run only under Full motion while Launch is
 * resumed and nothing covers it (D4): [LocalShellObscured], set by the shell for its About overlay
 * and by [me.rosuh.easywatermark.ui.LaunchScreen] for host overlays over a composed Launch (the
 * Android in-app gallery, the iOS faster-preview explanation). While covered nothing is prepared or revealed either; the field
 * stands at its rest arrangement, and a framing in progress is withdrawn at once.
 *
 * [clear] is the framing's clearance from the Lockup and the button (`space-24`, or `space-48`
 * with a drop area); [margin] keeps it inside the window and off the bars, About, the window
 * controls ([windowControls]) and the drop area's corners; [topBand] / [bottomBand] are the system
 * bars' heights (dp).
 */
@Composable
internal fun LaunchBackdrop(
    mark: LaunchMark?,
    anchors: LaunchAnchors,
    clear: Float,
    margin: Float,
    topBand: Float,
    bottomBand: Float,
    windowControls: LaunchRect?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val policy = currentMotionPolicy()
    val motion = EwmTheme.motion
    val colors = EwmTheme.colors
    val opacity = EwmTheme.opacity
    val sizes = EwmTheme.size
    val minHeight = EwmTheme.breakpoint.bpShort.value
    val covered = LocalShellObscured.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()

    var sizeDp by remember { mutableStateOf(Size.Zero) }
    val parts = anchors.parts()

    // Layout, then the rasters, each off the main thread with its own measurer (a TextMeasurer is
    // not thread-safe; the font resolver is). Nothing is prepared while Launch is covered.
    val field by produceState<LaunchFieldLayout?>(null, mark, sizeDp, parts, fonts, covered) {
        if (covered) return@produceState
        val m = mark ?: return@produceState
        val p = parts ?: return@produceState
        val w = sizeDp.width
        val h = sizeDp.height
        if (w <= 0f || h <= 0f) return@produceState
        value = withContext(Dispatchers.Default) {
            val shortSide = min(w, h)
            val markSize = when (m) {
                is LaunchMark.Text -> {
                    val probe = backgroundMeasurer(fonts).measure(
                        AnnotatedString(m.text),
                        style = m.textStyle(px = 100f),
                        softWrap = false,
                        density = UnitDensity,
                        layoutDirection = LayoutDirection.Ltr,
                    )
                    launchTextMarkSize(shortSide, probe.size.width.toFloat(), m.lines.size)
                }
                is LaunchMark.Sticker -> launchStickerMarkSize(shortSide, m.image.width, m.image.height)
            }
            layoutLaunchField(w, h, m.angle, markSize, sticker = m is LaunchMark.Sticker, parts = p)
        }
    }
    val px = density.density
    val hairPx = with(density) { EwmHairlineWidth.toPx() }
    val layerArt by produceState<LayerArt?>(null, mark, field, px, fonts) {
        value = null
        val m = mark ?: return@produceState
        val f = field ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val measurer = backgroundMeasurer(fonts)
            LayerArt(
                far = markArt(m, f, f.far.scale, px, hairPx, measurer),
                near = markArt(m, f, f.near.scale, px, hairPx, measurer),
            )
        }
    }

    val times = LaunchFramingTimes(motion.durFrameIn, motion.durFrameHold, motion.durFrameOut, motion.durDriftFar, motion.durDriftNear)
    val keep = remember(anchors.logo, anchors.lineRects, anchors.button, anchors.about, anchors.drop, sizeDp, clear, margin, topBand, bottomBand, windowControls) {
        framingKeep(anchors, sizeDp, clear, margin, topBand, bottomBand, windowControls, sizes.cropMarkGap.value, sizes.cropMarkArm.value)
    }
    val plan by produceState<LaunchFramingPlan?>(null, field, keep, times) {
        value = null
        val f = field ?: return@produceState
        val k = keep ?: return@produceState
        value = withContext(Dispatchers.Default) {
            planLaunchFraming(f, k, times, minHeight, sizes.cropMarkGap.value, sizes.cropMarkArm.value)
        }
    }
    val framedArt by produceState<MarkArt?>(null, mark, field, plan?.scale, px, fonts) {
        value = null
        val m = mark ?: return@produceState
        val f = field ?: return@produceState
        val s = plan?.scale ?: return@produceState
        value = withContext(Dispatchers.Default) { markArt(m, f, f.far.scale * s, px, hairPx, backgroundMeasurer(fonts)) }
    }

    // Appears once the field is drawable and uncovered: over dur-view under Full, at once otherwise (D3a).
    val appear = remember { Animatable(0f) }
    val ready = field != null && layerArt != null
    LaunchedEffect(ready, covered) {
        if (!ready || covered) return@LaunchedEffect
        if (policy == MotionPolicy.Full) {
            appear.animateTo(1f, tween(motion.durView, easing = motion.easeStandard))
        } else {
            appear.snapTo(1f)
        }
    }

    // D4: the drift runs under Full only, while resumed and uncovered.
    val running = launchBackdropRuns(ready, policy, lifecycleState.isAtLeast(Lifecycle.State.RESUMED), covered)
    val clock = remember { LaunchClock() }
    val currentPlan by rememberUpdatedState(plan)
    val currentField by rememberUpdatedState(field)
    LaunchedEffect(policy) {
        if (policy != MotionPolicy.Full) {
            // Reduced and Off stand at the rest arrangement.
            clock.stop()
            clock.elapsed = 0f
        }
    }
    LaunchedEffect(running) {
        if (!running) {
            clock.stop()
            return@LaunchedEffect
        }
        var last = -1L
        try {
            while (true) {
                withInfiniteAnimationFrameNanos { now ->
                    val dt = if (last >= 0L) (now - last) / 1_000_000f else 0f
                    last = now
                    clock.tick(dt, currentPlan, currentField, times, motion.easeStandard, motion.easeExit)
                }
            }
        } finally {
            clock.stop()
        }
    }

    Box(modifier.clearAndSetSemantics {}.onSizeChanged { size: IntSize ->
        with(density) { sizeDp = Size(size.width.toDp().value, size.height.toDp().value) }
    }) {
        // The field: both layers in one offscreen layer, masked toward the Lockup.
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val f = field
                    val art = layerArt
                    if (f == null || art == null) return@drawWithCache onDrawBehind { }
                    val mask = f.focus?.let { focusMask(it, sizes.logoLaunch.toPx(), this.size, density) }
                    val nearOp = opacity.opacityLaunchPattern
                    val farOp = opacity.opacityLaunchPatternFar
                    val recede = opacity.opacityLaunchRecede
                    onDrawBehind {
                        val alpha = appear.value
                        val e = clock.elapsed
                        clock.stamp // read: a withdrawn framing redraws
                        if (alpha <= 0f) return@onDrawBehind
                        val frame = clock.frame
                        val forward = frame?.forward ?: 0f
                        val farAlpha = alpha * lerp(farOp, recede * farOp / nearOp, forward)
                        val nearAlpha = alpha * lerp(nearOp, recede, forward)
                        drawLayer(f, f.far, art.far, frac(e / times.driftFar), farAlpha, frame)
                        drawLayer(f, f.near, art.near, frac(e / times.driftNear), nearAlpha, null)
                        mask?.let { drawFocusMask(it) }
                    }
                },
        )
        // 取景: above the whole field (not masked), under the Lockup.
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val art = framedArt ?: return@drawWithCache onDrawBehind { }
                    val bounds = art.bounds()
                    val layerPaint = Paint()
                    val gap = sizes.cropMarkGap.toPx()
                    val arm = sizes.cropMarkArm.toPx()
                    val hair = EwmHairlineWidth.toPx()
                    onDrawBehind {
                        val alpha = appear.value
                        clock.elapsed // read: redraw on every tick
                        clock.stamp
                        val framing = clock.framing ?: return@onDrawBehind
                        val frame = clock.frame ?: return@onDrawBehind
                        drawFramedMark(frame, art, bounds, layerPaint, framing.plan.scale, alpha, opacity, colors)
                        drawFrameCorners(frame, framing.plan, alpha, colors, gap, arm, hair)
                    }
                },
        )
    }
}

/**
 * Advances the drift by [dt] ms, starts a scheduled framing when the far drift crosses its pick,
 * ends the one that is over, and computes this tick's framing frame. Elapsed is written last, so
 * the draw it triggers sees the frame of the same tick.
 */
private fun LaunchClock.tick(
    dt: Float,
    plan: LaunchFramingPlan?,
    field: LaunchFieldLayout?,
    times: LaunchFramingTimes,
    easeStandard: Easing,
    easeExit: Easing,
) {
    val now = elapsed + dt
    val pFar = frac(now / times.driftFar)
    framing?.let { active ->
        if (active.plan !== plan || now - active.startElapsed >= times.total) framing = null
    }
    if (framing == null && plan != null && lastFar >= 0f) {
        for (pick in plan.picks) {
            val s = pick.s
            val crossed = if (pFar >= lastFar) s > lastFar && s <= pFar else s > lastFar || s <= pFar
            if (crossed && frac(pFar - s) < LaunchFramingSpec.CATCH) {
                framing = ActiveFraming(plan, pick, pFar, now)
                break
            }
        }
    }
    lastFar = pFar
    val active = framing
    frame = if (active != null && field != null) {
        launchFramingFrame(active.plan, field, active.pick, active.startFar, now - active.startElapsed, easeStandard, easeExit)
    } else {
        null
    }
    if (frame == null) framing = null
    elapsed = now
}

private fun framingKeep(
    anchors: LaunchAnchors,
    window: Size,
    clear: Float,
    margin: Float,
    topBand: Float,
    bottomBand: Float,
    windowControls: LaunchRect?,
    cropGap: Float,
    cropArm: Float,
): LaunchFramingKeep? {
    val logo = anchors.logo ?: return null
    val lines = anchors.lineRects
    if (lines.isEmpty() || window.width <= 0f) return null
    val rects = ArrayList<LaunchRect>()
    rects += logo.grow(clear)
    lines.forEach { rects += it.grow(clear) }
    anchors.button?.let { rects += it.grow(clear) }
    anchors.about?.let { rects += it.grow(margin) }
    windowControls?.let { rects += it.grow(margin) }
    // The system bars: whole-width bands.
    if (topBand > 0f) rects += LaunchRect(-1e4f, 0f, 1e4f, topBand)
    if (bottomBand > 0f) rects += LaunchRect(-1e4f, window.height - bottomBand, 1e4f, window.height)
    anchors.drop?.let { d ->
        val o = cropGap + cropArm + margin
        listOf(d.l to d.t, d.r to d.t, d.r to d.b, d.l to d.b).forEach { (x, y) -> rects += LaunchRect(x - o, y - o, x + o, y + o) }
    }
    val all = anchors.parts() ?: return null
    val focus = all.reduce { a, b -> LaunchRect(min(a.l, b.l), min(a.t, b.t), max(a.r, b.r), max(a.b, b.b)) }
    return LaunchFramingKeep(
        rects = rects,
        area = LaunchRect(margin, margin, window.width - margin, window.height - margin),
        focusX = focus.centerX,
        focusY = focus.centerY,
        lineHeight = lines.maxOf { it.height },
        logoHeight = logo.height,
    )
}

/**
 * One mark at a scale, ready to place: a raster of the text (possibly at a lower resolution than
 * it is drawn, [rasterScale] < 1, when the text is too large to raster at full size), or the sticker.
 */
private class MarkArt(
    val image: ImageBitmap,
    /** Its box on screen, px. */
    val width: Float,
    val height: Float,
    /** The raster's own margin around that box, px on screen. */
    val pad: Float,
    /** Raster px per screen px. */
    val rasterScale: Float,
) {
    fun bounds(): Rect = Rect(-width / 2f - pad, -height / 2f - pad, width / 2f + pad, height / 2f + pad)
}

private val UnitDensity = Density(1f, 1f)

/** A measurer of its own for one background job (a TextMeasurer is not thread-safe). */
private fun backgroundMeasurer(fonts: FontFamily.Resolver): TextMeasurer =
    TextMeasurer(fonts, UnitDensity, LayoutDirection.Ltr, cacheSize = 0)

private fun LaunchMark.Text.textStyle(px: Float): TextStyle = TextStyle(
    color = color,
    fontFamily = family,
    fontWeight = weight,
    fontStyle = fontStyle,
    fontSize = px.sp,
    lineHeight = (px * LaunchFieldSpec.LINE_HEIGHT).sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    textAlign = TextAlign.Center,
)

/**
 * Rasterises a text mark at [scale] × the near size (crisp at its own size; turning it is
 * bilinear), or wraps the sticker. Runs off the main thread. The raster is capped at
 * [LaunchFieldSpec.MAX_RASTER_EDGE] a side and [LaunchFieldSpec.MAX_RASTER_PIXELS] in all: a
 * larger mark is rastered smaller and drawn scaled up (at 16 % or 8 % it reads the same).
 */
private fun markArt(mark: LaunchMark, field: LaunchFieldLayout, scale: Float, density: Float, hairPx: Float, measurer: TextMeasurer): MarkArt {
    if (mark is LaunchMark.Sticker) {
        return MarkArt(mark.image, field.mark.w * scale * density, field.mark.h * scale * density, 0f, 1f)
    }
    mark as LaunchMark.Text
    val fullPx = field.mark.fontSize * scale * density
    // The box at full resolution, from the mark's own geometry (no measuring needed to cap it).
    val fullW = field.mark.w * scale * density
    val fullH = field.mark.h * scale * density
    val fullPad = ceil(fullPx * 0.15f) + 2f
    val bw0 = fullW + 2 * fullPad
    val bh0 = fullH + 2 * fullPad
    val k = launchRasterScale(bw0, bh0)
    val px = fullPx * k
    val style = mark.textStyle(px).let { s -> if (mark.stroke) s.copy(drawStyle = Stroke(width = hairPx * k)) else s }
    val layout = measurer.measure(AnnotatedString(mark.text), style = style, softWrap = false, density = UnitDensity, layoutDirection = LayoutDirection.Ltr)
    val pad = ceil(px * 0.15f) + 2f
    val bw = (layout.size.width + 2 * pad).roundToInt().coerceIn(1, LaunchFieldSpec.MAX_RASTER_EDGE.toInt())
    val bh = (layout.size.height + 2 * pad).roundToInt().coerceIn(1, LaunchFieldSpec.MAX_RASTER_EDGE.toInt())
    val bitmap = ImageBitmap(bw, bh)
    CanvasDrawScope().draw(UnitDensity, LayoutDirection.Ltr, Canvas(bitmap), Size(bw.toFloat(), bh.toFloat())) {
        drawText(layout, topLeft = Offset(pad, pad))
    }
    return MarkArt(bitmap, layout.size.width / k, layout.size.height / k, pad / k, k)
}

private fun DrawScope.drawMarkArt(art: MarkArt, cx: Float, cy: Float, alpha: Float) {
    if (art.rasterScale == 1f && art.pad > 0f) {
        drawImage(art.image, topLeft = Offset(cx - art.width / 2f - art.pad, cy - art.height / 2f - art.pad), alpha = alpha)
        return
    }
    // Scaled: the sticker to its box, or a text raster made smaller than it is drawn.
    val w = art.width + 2 * art.pad
    val h = art.height + 2 * art.pad
    drawImage(
        art.image,
        dstOffset = IntOffset((cx - w / 2f).roundToInt(), (cy - h / 2f).roundToInt()),
        dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
        alpha = alpha,
    )
}

/** One layer, turned by the angle about the window's centre, moved along it by its drift. */
private fun DrawScope.drawLayer(
    field: LaunchFieldLayout,
    layer: LaunchLayer,
    art: MarkArt,
    progress: Float,
    alpha: Float,
    frame: LaunchFramingFrame?,
) {
    if (alpha <= 0f) return
    val d = density
    withTransform({
        translate(size.width / 2f, size.height / 2f)
        rotate(field.angle, pivot = Offset.Zero)
        translate(progress * layer.pitchU * d, 0f)
    }) {
        val marks = layer.marks
        for (i in 0 until layer.count) {
            val u = marks[2 * i]
            val v = marks[2 * i + 1]
            // The framed mark's own place stays empty while it is out.
            if (frame != null && abs(u - frame.hiddenU) < 0.5f && abs(v - frame.hiddenV) < 0.5f) continue
            drawMarkArt(art, u * d, v * d, alpha)
        }
    }
}

/** The fade, built once per size, density and focus: an elliptical radial ramp drawn with DstIn. */
private class FocusMask(val brush: Brush, val pivot: Offset, val ratio: Float, val top: Float, val area: Size)

/** Transparent inside an ellipse around the Lockup, opaque one `logo-launch` ([rampPx]) further out. */
private fun focusMask(focus: LaunchFocus, rampPx: Float, area: Size, density: Density): FocusMask {
    val d = density.density
    val cx = focus.cx * d
    val cy = focus.cy * d
    val rx = focus.rx * d
    val ry = focus.ry * d
    val outerX = rx + rampPx
    val outerY = ry + rampPx
    val ratio = outerY / outerX
    val brush = Brush.radialGradient(
        0f to Color.Transparent,
        (rx / outerX) to Color.Transparent,
        1f to Color.Black,
        center = Offset(cx, cy),
        radius = outerX,
    )
    // Cover the whole window in the space scaled by [ratio] about the centre.
    val top = cy - cy / ratio
    val bottom = cy + (area.height - cy) / ratio
    return FocusMask(brush, Offset(cx, cy), ratio, top, Size(area.width, bottom - top))
}

private fun DrawScope.drawFocusMask(mask: FocusMask) {
    scale(scaleX = 1f, scaleY = mask.ratio, pivot = mask.pivot) {
        drawRect(mask.brush, topLeft = Offset(0f, mask.top), size = mask.area, blendMode = BlendMode.DstIn)
    }
}

/**
 * The framed mark: turned toward upright and grown, at its strength, with `launch-framed-shade`
 * over its own shape (clear on dark grounds; light grounds get it so the amber reads at 60 %).
 * [bounds] and [layerPaint] come from the draw cache.
 */
private fun DrawScope.drawFramedMark(
    frame: LaunchFramingFrame,
    art: MarkArt,
    bounds: Rect,
    layerPaint: Paint,
    planScale: Float,
    appear: Float,
    opacity: EwmOpacity,
    colors: EwmColors,
) {
    val d = density
    val strength = appear * lerp(opacity.opacityLaunchPatternFar, opacity.opacityLaunchFramed, frame.forward)
    if (strength <= 0f) return
    val k = frame.markScale / planScale
    withTransform({
        translate(frame.markX * d, frame.markY * d)
        rotate(frame.markAngle, pivot = Offset.Zero)
        scale(k, k, pivot = Offset.Zero)
    }) {
        val canvas = drawContext.canvas
        layerPaint.alpha = strength
        canvas.saveLayer(bounds, layerPaint)
        drawMarkArt(art, 0f, 0f, 1f)
        val shade = colors.launchFramedShade
        if (shade.alpha > 0f && frame.forward > 0f) {
            drawRect(
                shade.copy(alpha = shade.alpha * frame.forward),
                topLeft = bounds.topLeft,
                size = bounds.size,
                blendMode = BlendMode.SrcAtop,
            )
        }
        canvas.restore()
    }
}

/** The system's crop marks around the frame, upright: two 1 dp arms per corner on the extension of its edges. */
private fun DrawScope.drawFrameCorners(
    frame: LaunchFramingFrame,
    plan: LaunchFramingPlan,
    appear: Float,
    colors: EwmColors,
    gap: Float,
    arm: Float,
    hair: Float,
) {
    val a = appear * frame.frameAlpha
    if (a <= 0f) return
    val d = density
    val color = colors.cropMark.copy(alpha = colors.cropMark.alpha * a)
    val cx = frame.frameX * d
    val cy = frame.frameY * d
    val bx = plan.boxX * d
    val by = plan.boxY * d
    val out = frame.cornerOut * d
    for (corner in 0 until 4) {
        val sx = if (corner and 1 == 0) -1 else 1
        val sy = if (corner < 2) -1 else 1
        val x = cx + sx * (bx + out)
        val y = cy + sy * (by + out)
        // Horizontal arm beyond the corner, on the top or bottom edge line.
        val hx = if (sx > 0) x + gap else x - gap - arm
        val hy = if (sy < 0) y else y - hair
        drawRect(color, Offset(hx, hy), Size(arm, hair))
        // Vertical arm beyond the corner, on the left or right edge line.
        val vx = if (sx < 0) x else x - hair
        val vy = if (sy > 0) y + gap else y - gap - arm
        drawRect(color, Offset(vx, vy), Size(hair, arm))
    }
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
