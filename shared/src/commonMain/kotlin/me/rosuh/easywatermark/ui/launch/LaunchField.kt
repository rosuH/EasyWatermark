package me.rosuh.easywatermark.ui.launch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Launch backdrop geometry (design system v21, LaunchPhone "底纹"; the HTML reference is
// 78-launch.js `launch-backdrop`). Pure arithmetic in window dp, so it is computed off the main
// thread and tested without a UI. Drawing lives in LaunchBackdrop.kt.

/** A rectangle in the window's dp: left, top, right, bottom. */
internal data class LaunchRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val width: Float get() = r - l
    val height: Float get() = b - t
    val centerX: Float get() = (l + r) / 2f
    val centerY: Float get() = (t + b) / 2f

    fun grow(pad: Float): LaunchRect = LaunchRect(l - pad, t - pad, r + pad, b + pad)
}

/**
 * The layout numbers of the backdrop. They are LaunchPhone's own ("底纹": 0.09 S, 1.6 S, 0.055 S,
 * 0.26 S, the pitches, 0.8 S, "每 6 dp 试一次", "近于 40") and have no token: they scale with the
 * window, not with the component system.
 */
internal object LaunchFieldSpec {
    /** Near text size × the short side. */
    const val EM = 0.09f

    /** Longest near text × the short side; a longer text gets smaller. */
    const val LEN = 1.6f

    /** Smallest near text size × the short side; a still longer text runs off the window. */
    const val FLOOR = 0.055f

    /** Near sticker's long edge × the short side. */
    const val STICKER = 0.26f

    /** Rows are never closer than this × the short side along the angle. */
    const val AIR = 0.8f

    /** Line height × the text size (the field's own leading). */
    const val LINE_HEIGHT = 1.2f

    /** The rest origin is tried every this many dp of a pitch. */
    const val PHASE_STEP = 6f

    /** Lockup points closer than this to a mark cost the difference. */
    const val CLEAR = 40f

    /** The lockup is sampled every this many dp. */
    const val SAMPLE = 8f

    /**
     * A saved text longer than this (characters) or with more lines than [MAX_LINES] has no
     * backdrop: at the 0.055 S floor a line already runs off the window past about 30 em, and a
     * mark taller than a few lines is no longer a watermark line. Bounds the work before measuring.
     */
    const val MAX_CHARS = 200

    /** See [MAX_CHARS]. */
    const val MAX_LINES = 8

    /** A mark's raster is at most this many px a side; a larger mark is rastered smaller and drawn scaled. */
    const val MAX_RASTER_EDGE = 4096f

    /** …and at most this many px in all (16 MB at 4 bytes a pixel). */
    const val MAX_RASTER_PIXELS = 4_194_304f
}

/** One layer's scale and pitches: along the row × the mark's length, between rows × its height. */
internal class LaunchLayerSpec(
    val scale: Float,
    val textAlong: Float,
    val textAcross: Float,
    val stickerAlong: Float,
    val stickerAcross: Float,
)

internal val LaunchFarLayer = LaunchLayerSpec(scale = 0.5f, textAlong = 1.8f, textAcross = 5.0f, stickerAlong = 3.2f, stickerAcross = 3.2f)
internal val LaunchNearLayer = LaunchLayerSpec(scale = 1f, textAlong = 1.5f, textAcross = 3.2f, stickerAlong = 2.6f, stickerAcross = 2.4f)

/** The near mark's unrotated box in dp, and for text its font size in dp. */
internal data class LaunchMarkSize(val w: Float, val h: Float, val fontSize: Float = 0f)

/**
 * The near text mark for a window of short side [shortSide]: [widthAt100] is the widest line set at
 * 100 dp, [lines] the line count. 0.09 S, never longer than 1.6 S, never smaller than 0.055 S.
 */
internal fun launchTextMarkSize(shortSide: Float, widthAt100: Float, lines: Int): LaunchMarkSize {
    val w100 = if (widthAt100 > 0f) widthAt100 else 100f
    val px = max(shortSide * LaunchFieldSpec.FLOOR, min(shortSide * LaunchFieldSpec.EM, shortSide * LaunchFieldSpec.LEN * 100f / w100))
    return LaunchMarkSize(w = w100 * px / 100f, h = lines.coerceAtLeast(1) * px * LaunchFieldSpec.LINE_HEIGHT, fontSize = px)
}

/** The near sticker mark: long edge 0.26 S, the image's own aspect. */
internal fun launchStickerMarkSize(shortSide: Float, imageWidth: Int, imageHeight: Int): LaunchMarkSize {
    val iw = imageWidth.coerceAtLeast(1).toFloat()
    val ih = imageHeight.coerceAtLeast(1).toFloat()
    val long = max(iw, ih)
    val e = shortSide * LaunchFieldSpec.STICKER
    return LaunchMarkSize(w = e * iw / long, h = e * ih / long)
}

/**
 * One layer: a brick lattice in the watermark's own frame (u along the angle, v across it, from the
 * window's centre), rows [pitchV] apart, marks [pitchU] apart along a row, odd rows offset by half a
 * pitch. A mark's centre at drift progress p is (u + p × pitchU, v). [marks] holds (u, v) pairs of
 * every mark that can show in the window at some point of its drift.
 */
internal class LaunchLayer(
    val scale: Float,
    val pitchU: Float,
    val pitchV: Float,
    val halfW: Float,
    val halfH: Float,
    val originU: Float,
    val originV: Float,
    val marks: FloatArray,
) {
    val count: Int get() = marks.size / 2
}

/** The fade: transparent inside the ellipse ([rx], [ry]) about ([cx], [cy]), opaque one `logo-launch` further out. */
internal data class LaunchFocus(val cx: Float, val cy: Float, val rx: Float, val ry: Float)

/** The whole field for one window and one mark. */
internal class LaunchFieldLayout(
    val width: Float,
    val height: Float,
    val angle: Float,
    val mark: LaunchMarkSize,
    val sticker: Boolean,
    val far: LaunchLayer,
    val near: LaunchLayer,
    val focus: LaunchFocus?,
) {
    private val rad = angle * PI.toFloat() / 180f
    val cos: Float = cos(rad)
    val sin: Float = sin(rad)

    /** Screen x of the layer point (u, v). */
    fun screenX(u: Float, v: Float): Float = width / 2f + u * cos - v * sin

    /** Screen y of the layer point (u, v). */
    fun screenY(u: Float, v: Float): Float = height / 2f + u * sin + v * cos
}

/**
 * Lays out the field (78-launch.js `draw`): each layer's pitches from the mark and the short side,
 * its rest origin chosen so the lockup [parts] (the logo and the line, window dp) fall in a gap,
 * the marks that can show, and the fade ellipse around the parts. Far first, then near.
 */
internal fun layoutLaunchField(
    width: Float,
    height: Float,
    angle: Float,
    mark: LaunchMarkSize,
    sticker: Boolean,
    parts: List<LaunchRect>,
): LaunchFieldLayout {
    val shortSide = min(width, height)
    val rad = angle * PI.toFloat() / 180f
    val c = cos(rad)
    val s = sin(rad)
    val samples = launchSamples(parts, width / 2f, height / 2f)
    // The lockup in the layers' frame (both layers turn by the same angle about the same centre).
    val local = FloatArray(samples.size)
    for (i in 0 until samples.size / 2) {
        val x = samples[2 * i]
        val y = samples[2 * i + 1]
        local[2 * i] = x * c + y * s
        local[2 * i + 1] = -x * s + y * c
    }
    val diag = ceil(sqrt(width * width + height * height))
    val specs = listOf(LaunchFarLayer, LaunchNearLayer)
    val layers = specs.mapIndexed { n, spec ->
        val k = spec.scale
        val along = if (sticker) spec.stickerAlong else spec.textAlong
        val across = if (sticker) spec.stickerAcross else spec.textAcross
        val pitchU = (k * max(mark.w * along, shortSide * LaunchFieldSpec.AIR)).roundToInt().coerceAtLeast(1).toFloat()
        val pitchV = (mark.h * k * across).roundToInt().coerceAtLeast(1).toFloat()
        val halfW = mark.w * k / 2f
        val halfH = mark.h * k / 2f
        val (pu, pv) = launchPhase(pitchU, pitchV, halfW, halfH, local, bias = n / specs.size.toFloat() * 0.5f)
        val marks = launchMarks(width, height, c, s, diag, pitchU, pitchV, halfW, halfH, pu, pv)
        LaunchLayer(k, pitchU, pitchV, halfW, halfH, pu, pv, marks)
    }
    val focus = if (parts.isEmpty()) {
        null
    } else {
        val u = parts.reduce { a, b -> LaunchRect(min(a.l, b.l), min(a.t, b.t), max(a.r, b.r), max(a.b, b.b)) }
        val root2 = sqrt(2f)
        LaunchFocus(u.centerX, u.centerY, u.width / 2f * root2, u.height / 2f * root2)
    }
    return LaunchFieldLayout(width, height, angle, mark, sticker, layers[0], layers[1], focus)
}

/** Points every [LaunchFieldSpec.SAMPLE] dp over [rects], relative to ([cx], [cy]); (x, y) pairs. */
internal fun launchSamples(rects: List<LaunchRect>, cx: Float, cy: Float): FloatArray {
    val out = ArrayList<Float>()
    for (b in rects) {
        var y = b.t
        while (y <= b.b) {
            var x = b.l
            while (x <= b.r) {
                out += x - cx
                out += y - cy
                x += LaunchFieldSpec.SAMPLE
            }
            y += LaunchFieldSpec.SAMPLE
        }
    }
    return out.toFloatArray()
}

/** Distance from (u, v) to the nearest mark of the lattice (pitch U × V, half-size hw × hh, origin pu pv). */
internal fun launchGap(u: Float, v: Float, pitchU: Float, pitchV: Float, hw: Float, hh: Float, pu: Float, pv: Float): Float {
    var d = Float.POSITIVE_INFINITY
    val j0 = ((v - pv) / pitchV).roundToInt()
    for (j in j0 - 1..j0 + 1) {
        val cu = pu + if (j and 1 != 0) pitchU / 2f else 0f
        val cv = pv + j * pitchV
        val du = floorMod(u - cu + pitchU / 2f, pitchU) - pitchU / 2f
        val a = max(0f, abs(du) - hw)
        val b = max(0f, abs(v - cv) - hh)
        d = min(d, sqrt(a * a + b * b))
    }
    return d
}

/**
 * The rest origin (pu, pv) that keeps the lattice clearest of the points [local] (layer frame,
 * (u, v) pairs): every [LaunchFieldSpec.PHASE_STEP] of a pitch is tried, each costs the amount by
 * which points come closer than [LaunchFieldSpec.CLEAR], the cheapest wins. [bias] offsets where
 * the search starts so the two layers do not land on the same origin.
 */
internal fun launchPhase(
    pitchU: Float,
    pitchV: Float,
    hw: Float,
    hh: Float,
    local: FloatArray,
    bias: Float,
): Pair<Float, Float> {
    val rowsSpan = 2f * pitchV
    if (local.isEmpty()) return (bias * pitchU) to (bias * rowsSpan)
    var bestCost = Float.POSITIVE_INFINITY
    var bestU = 0f
    var bestV = 0f
    val n = local.size / 2
    var y = 0f
    while (y < rowsSpan) {
        var x = 0f
        while (x < pitchU) {
            val pu = floorMod(x + bias * pitchU, pitchU)
            val pv = floorMod(y + bias * rowsSpan, rowsSpan)
            var cost = 0f
            var k = 0
            while (k < n && cost < bestCost) {
                cost += max(0f, LaunchFieldSpec.CLEAR - launchGap(local[2 * k], local[2 * k + 1], pitchU, pitchV, hw, hh, pu, pv))
                k++
            }
            if (cost < bestCost - 1e-6f) {
                bestCost = cost
                bestU = pu
                bestV = pv
            }
            x += LaunchFieldSpec.PHASE_STEP
        }
        y += LaunchFieldSpec.PHASE_STEP
    }
    return bestU to bestV
}

/**
 * Every mark that can show in the window at some point of its drift: the box of its path (from
 * (u, v) to (u + U, v)), grown by the mark's radius, meets the window. The layer is a square of
 * the window's diagonal plus a row, centred on the window.
 */
internal fun launchMarks(
    width: Float,
    height: Float,
    cos: Float,
    sin: Float,
    diag: Float,
    pitchU: Float,
    pitchV: Float,
    hw: Float,
    hh: Float,
    pu: Float,
    pv: Float,
): FloatArray {
    val half = (diag + 2f * pitchV) / 2f
    val radius = sqrt(hw * hw + hh * hh)
    val j0 = floor((-half - pv) / pitchV).toInt() - 1
    val j1 = ceil((half - pv) / pitchV).toInt() + 1
    val out = ArrayList<Float>()
    for (j in j0..j1) {
        val cv = pv + j * pitchV
        val off = pu + if (j and 1 != 0) pitchU / 2f else 0f
        val i0 = floor((-half - pitchU - hw - off) / pitchU).toInt()
        val i1 = ceil((half + hw - off) / pitchU).toInt()
        for (i in i0..i1) {
            val u = off + i * pitchU
            val x0 = u * cos - cv * sin
            val y0 = u * sin + cv * cos
            val x1 = x0 + pitchU * cos
            val y1 = y0 + pitchU * sin
            if (min(x0, x1) - radius > width / 2f || max(x0, x1) + radius < -width / 2f ||
                min(y0, y1) - radius > height / 2f || max(y0, y1) + radius < -height / 2f
            ) {
                continue
            }
            out += u
            out += cv
        }
    }
    return out.toFloatArray()
}

/**
 * The resolution a mark raster of [width] × [height] px is made at (≤ 1): within
 * [LaunchFieldSpec.MAX_RASTER_EDGE] a side and [LaunchFieldSpec.MAX_RASTER_PIXELS] in all.
 */
internal fun launchRasterScale(width: Float, height: Float): Float {
    val w = max(width, 1f)
    val h = max(height, 1f)
    return min(
        1f,
        min(min(LaunchFieldSpec.MAX_RASTER_EDGE / w, LaunchFieldSpec.MAX_RASTER_EDGE / h), sqrt(LaunchFieldSpec.MAX_RASTER_PIXELS / (w * h))),
    )
}

internal fun floorMod(x: Float, m: Float): Float {
    val r = x - floor(x / m) * m
    return if (r >= m) r - m else r
}

internal fun frac(x: Float): Float = x - floor(x)
