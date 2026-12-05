package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.max
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import me.rosuh.easywatermark.ui.theme.EwmShadowLayer
import me.rosuh.easywatermark.ui.theme.EwmShadowSpec

/**
 * Draws a shadow token (`EwmTheme.shadow.shadowPopover` / `shadowSheet` / `shadowDialog`) around
 * a box of [shape], the way the CSS `box-shadow` in the token table does: every layer, the first
 * on top, offset, spread and Gaussian-blurred, painted only outside the box. Plain gradient
 * drawing, so Android (API 23+), iOS and Desktop render the same pixels; `Modifier.shadow`
 * elevation would not match the tokens.
 *
 * Put it before the ground: `Modifier.ewmShadow(EwmTheme.shadow.shadowPopover, shape).background(colors.surface, shape)`.
 * The shadow paints outside the layout bounds: a parent that clips, or a popup window that clips
 * (Android), cuts it; [EwmAnchoredPopup] pads for that.
 */
fun Modifier.ewmShadow(spec: EwmShadowSpec, shape: RoundedCornerShape): Modifier =
    this then EwmShadowElement(spec, shape)

/** How far [EwmShadowSpec] paints beyond the box on each side (the furthest layer per side). */
@Immutable
data class EwmShadowOutsets(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp)

fun EwmShadowSpec.outsets(): EwmShadowOutsets {
    var l = Dp(0f)
    var t = Dp(0f)
    var r = Dp(0f)
    var b = Dp(0f)
    layers.forEach {
        val reach = it.blur + it.spread
        l = max(l, reach - it.offsetX)
        t = max(t, reach - it.offsetY)
        r = max(r, reach + it.offsetX)
        b = max(b, reach + it.offsetY)
    }
    return EwmShadowOutsets(l, t, r, b)
}

private data class EwmShadowElement(
    val spec: EwmShadowSpec,
    val shape: RoundedCornerShape,
) : ModifierNodeElement<EwmShadowNode>() {
    override fun create() = EwmShadowNode(spec, shape)

    override fun update(node: EwmShadowNode) {
        node.spec = spec
        node.shape = shape
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "ewmShadow"
    }
}

private class EwmShadowNode(var spec: EwmShadowSpec, var shape: RoundedCornerShape) : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        if (size.width > 0f && size.height > 0f) {
            val radii = cornerRadii(shape, size, layoutDirection)
            val box = Path().apply { addRoundRect(roundRect(0f, 0f, size.width, size.height, radii, grow = 0f)) }
            // CSS box-shadow never shows under the box itself.
            clipPath(box, ClipOp.Difference) {
                for (i in spec.layers.indices.reversed()) drawLayer(spec.layers[i], radii)
            }
        }
        drawContent()
    }
}

/** Top-left, top-right, bottom-right, bottom-left radii in px for this size and direction. */
private fun DrawScope.cornerRadii(shape: RoundedCornerShape, size: Size, direction: LayoutDirection): FloatArray {
    val ltr = direction == LayoutDirection.Ltr
    return floatArrayOf(
        (if (ltr) shape.topStart else shape.topEnd).toPx(size, this),
        (if (ltr) shape.topEnd else shape.topStart).toPx(size, this),
        (if (ltr) shape.bottomEnd else shape.bottomStart).toPx(size, this),
        (if (ltr) shape.bottomStart else shape.bottomEnd).toPx(size, this),
    )
}

/** CSS rounds a spread shadow's corners by the spread too; a square corner stays square. */
private fun roundRect(l: Float, t: Float, r: Float, b: Float, radii: FloatArray, grow: Float): RoundRect {
    val max = minOf(r - l, b - t) / 2f
    fun c(i: Int) = if (radii[i] <= 0f) CornerRadius.Zero else CornerRadius((radii[i] + grow).coerceIn(0f, max))
    return RoundRect(l, t, r, b, c(0), c(1), c(2), c(3))
}

private fun DrawScope.drawLayer(layer: EwmShadowLayer, radii: FloatArray) {
    if (layer.color.alpha == 0f) return
    val dx = layer.offsetX.toPx().roundToInt()
    val dy = layer.offsetY.toPx().roundToInt()
    val spread = layer.spread.toPx().roundToInt()
    val blur = layer.blur.toPx().roundToInt()
    val left = (dx - spread).toFloat()
    val top = (dy - spread).toFloat()
    val right = size.width.roundToInt() + dx + spread.toFloat()
    val bottom = size.height.roundToInt() + dy + spread.toFloat()
    if (right <= left || bottom <= top) return
    if (blur <= 0) {
        val path = Path().apply { addRoundRect(roundRect(left, top, right, bottom, radii, spread.toFloat())) }
        drawPath(path, layer.color)
        return
    }
    drawBlurredRect(left, top, right, bottom, radii.max() + spread, blur.toFloat(), layer.color)
}

/**
 * A rounded rectangle blurred by a Gaussian of sigma = blur / 2 (the CSS definition), drawn as
 * nine gradient pieces: a solid centre, four edge bands with a linear falloff and four corners
 * with a radial one. Corners use one radius k = max(corner radius, blur) for the whole box, close
 * to the true blurred corner at token sizes. Pieces share whole-pixel borders and are drawn
 * without anti-aliasing, so they tile exactly (no seam) even inside a scaled or moving layer.
 */
private fun DrawScope.drawBlurredRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float,
    blur: Float,
    color: Color,
) {
    // Floor: two corners must never overlap on an odd size.
    val k = floor(maxOf(radius, blur).coerceAtMost(minOf(right - left, bottom - top) / 2f))
    val reach = k + blur
    val (colors, positions) = falloffStops(k, blur, color)
    val inL = left + k
    val inT = top + k
    val inR = right - k
    val inB = bottom - k
    val canvas = drawContext.canvas
    val paint = Paint().apply { isAntiAlias = false }
    fun piece(l: Float, t: Float, r: Float, b: Float, shader: Shader?) {
        if (r <= l || b <= t) return
        paint.shader = shader
        canvas.drawRect(Rect(l, t, r, b), paint)
    }
    fun linear(from: Offset, to: Offset) = LinearGradientShader(from, to, colors, positions)
    fun radial(center: Offset) = RadialGradientShader(center, reach, colors, positions)

    paint.color = color.copy(alpha = color.alpha * falloff(-k, blur))
    piece(inL, inT, inR, inB, null)
    paint.color = Color.Black
    // Edge bands, from the inner line (stop 0) outwards (stop 1).
    piece(inL, top - blur, inR, inT, linear(Offset(0f, inT), Offset(0f, inT - reach)))
    piece(inL, inB, inR, bottom + blur, linear(Offset(0f, inB), Offset(0f, inB + reach)))
    piece(left - blur, inT, inL, inB, linear(Offset(inL, 0f), Offset(inL - reach, 0f)))
    piece(inR, inT, right + blur, inB, linear(Offset(inR, 0f), Offset(inR + reach, 0f)))
    // Corners: radial falloff around each inner corner point.
    piece(left - blur, top - blur, inL, inT, radial(Offset(inL, inT)))
    piece(inR, top - blur, right + blur, inT, radial(Offset(inR, inT)))
    piece(inR, inB, right + blur, bottom + blur, radial(Offset(inR, inB)))
    piece(left - blur, inB, inL, bottom + blur, radial(Offset(inL, inB)))
}

private const val FalloffSamples = 24

/**
 * Gradient stops over the distance d from an inner line, 0..k + blur, where the shape's edge is
 * at d = k: the opacity of a Gaussian-blurred edge at signed distance t = d - k outside it.
 */
private fun falloffStops(k: Float, blur: Float, color: Color): Pair<List<Color>, List<Float>> {
    val reach = k + blur
    val from = (k - blur).coerceAtLeast(0f)
    val colors = ArrayList<Color>(FalloffSamples + 2)
    val positions = ArrayList<Float>(FalloffSamples + 2)
    if (from > 0f) {
        colors += color
        positions += 0f
    }
    for (i in 0..FalloffSamples) {
        val d = from + (reach - from) * i / FalloffSamples
        colors += color.copy(alpha = color.alpha * falloff(d - k, blur))
        positions += d / reach
    }
    return colors to positions
}

/**
 * Opacity of an edge blurred with sigma = blur / 2 at signed distance [t] outside it, rescaled so
 * it is exactly 1 at t = -blur and 0 at t = +blur (two sigma each side) and the pieces meet.
 */
internal fun falloff(t: Float, blur: Float): Float {
    if (blur <= 0f) return if (t <= 0f) 1f else 0f
    val sigma = blur / 2f
    fun tail(x: Float) = 0.5f * erfc(x / (sigma * sqrt(2f)))
    val hi = tail(-blur)
    val lo = tail(blur)
    return ((tail(t.coerceIn(-blur, blur)) - lo) / (hi - lo)).coerceIn(0f, 1f)
}

/** Complementary error function, Abramowitz & Stegun 7.1.26 (error below 1.5e-7). */
private fun erfc(x: Float): Float {
    val z = abs(x)
    val t = 1f / (1f + 0.3275911f * z)
    val poly = t * (0.254829592f + t * (-0.284496736f + t * (1.421413741f + t * (-1.453152027f + t * 1.061405429f))))
    val e = poly * exp(-z * z)
    return if (x >= 0f) e else 2f - e
}
