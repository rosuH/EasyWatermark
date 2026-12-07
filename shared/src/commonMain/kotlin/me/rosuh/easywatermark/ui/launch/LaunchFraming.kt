package me.rosuh.easywatermark.ui.launch

import androidx.compose.animation.core.Easing
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.PI

// 取景 (design system v21, LaunchPhone "取景"; guide 12 "Launch 的取景"; the HTML reference is
// 78-launch.js `Framer`): now and then one far mark is framed by upright crop marks, turns
// upright, comes forward, holds and is let go. Placement is computed once per field (pure, off
// the main thread); the timeline is evaluated per frame from the drift clock. Plain drawing only.

/**
 * The framing's layout numbers (78-launch.js `FRAME`, LaunchPhone "取景"). They are the page's
 * own and have no token; the clearances (24 / 48) and the margin (8) are `space-*` values and the
 * height floor is `bp-short`, passed in by the caller.
 */
internal object LaunchFramingSpec {
    /** The framed mark grows to this × its far size, capped by a Lockup line (sticker: the logo). */
    const val SCALE = 1.15f

    /** The framed mark never shrinks below this × its far size to meet the cap; past it there is no framing. */
    const val MIN_SCALE = 0.7f

    /** From the mark's box to the frame's corners, dp. */
    const val PAD = 5f

    /** The corners close in from this far out along their diagonals, dp. */
    const val OPEN = 22f

    /** On release they open to this × [OPEN]. */
    const val OPEN_OUT = 0.6f

    /** Share of `dur-frame-in` over which the crop marks appear. */
    const val FADE = 0.3f

    /** Scheduled framings per far cycle, as shares of it. */
    val STARTS = floatArrayOf(0.08f, 0.41f, 0.74f)

    /** A scheduled framing may move up to this share later to find a place. */
    const val REACH = 0.3f

    /** Never before this share (the first frame is the rest arrangement). */
    const val FIRST = 0.08f

    /** Scheduled framings keep at least this share apart (plus a framing's own length). */
    const val SPACE = 0.05f

    /** Slide along the row, × the row pitch, for a scheduled framing. */
    const val SLIDE_SCHEDULED = 0.12f

    /** Slide steps, × the row pitch. */
    const val SLIDE_STEP = 0.02f

    /** Score lost per dp slid. */
    const val COST = 2f

    /** Score lost when near marks pass behind the framed one for the whole hold. */
    const val BEHIND = 400f

    /** The frame's centre is best this far from the Lockup's centre, × the window's long side. */
    const val D0 = 0.25f

    /** Score lost per share of a cycle a scheduled framing moves from its start. */
    const val LATE = 1200f

    /** A crossing is honoured only this close after the pick (a pause does not start a late one). */
    const val CATCH = 0.01f

    /** The turning mark is checked for clearance at these shares of the turn. */
    val TURN_STEPS = floatArrayOf(0.25f, 0.5f, 0.75f)
}

/** One scheduled framing: far mark (u, v), slid [d] dp along its row, at far progress [s]; its frame's centre. */
internal data class LaunchFramingPick(val u: Float, val v: Float, val d: Float, val s: Float, val atX: Float, val atY: Float)

/** Durations of one framing, ms (`dur-frame-in`, `-hold`, `-out`) and the drifts' cycles (`dur-drift-far`, `-near`). */
internal data class LaunchFramingTimes(val frameIn: Int, val hold: Int, val out: Int, val driftFar: Int, val driftNear: Int) {
    val total: Int get() = frameIn + hold + out
}

/** What a framing must keep clear of, in window dp (78-launch.js `keep`), and where it may stand. */
internal class LaunchFramingKeep(
    val rects: List<LaunchRect>,
    /** The window inset by the margin. */
    val area: LaunchRect,
    /** The Lockup's centre. */
    val focusX: Float,
    val focusY: Float,
    /** The tallest Lockup text line, and the logo's height: the framed mark never grows past them. */
    val lineHeight: Float,
    val logoHeight: Float,
)

/**
 * The framing plan of one field: the picks per far cycle, the framed scale and the frame's half
 * box ([boxX], [boxY], the mark's box × scale + [LaunchFramingSpec.PAD]).
 */
internal class LaunchFramingPlan(
    val picks: List<LaunchFramingPick>,
    val scale: Float,
    val boxX: Float,
    val boxY: Float,
    /** The mark's angle on screen, in (−180, 180]: turning upright turns by −[screenAngle]. */
    val screenAngle: Float,
    val times: LaunchFramingTimes,
)

private class FramingGeometry(
    val field: LaunchFieldLayout,
    val keep: LaunchFramingKeep,
    val scale: Float,
    val boxX: Float,
    val boxY: Float,
    val outerX: Float,
    val outerY: Float,
    val screenAngle: Float,
    val holdShare: Float,
    val times: LaunchFramingTimes,
)

/**
 * Plans the framings of [field] (78-launch.js `Framer`): none when the window is shorter than
 * [minHeight] (`bp-short`) or no place fits. [cropGap] and [cropArm] are the crop mark's
 * `crop-mark-gap` and `crop-mark-arm`.
 */
internal fun planLaunchFraming(
    field: LaunchFieldLayout,
    keep: LaunchFramingKeep,
    times: LaunchFramingTimes,
    minHeight: Float,
    cropGap: Float,
    cropArm: Float,
): LaunchFramingPlan? {
    if (field.height < minHeight || field.far.count == 0) return null
    if (times.frameIn <= 0 || times.hold <= 0 || times.out <= 0 || times.driftFar <= 0 || times.driftNear <= 0) return null
    val far = field.far
    val hw = far.halfW
    val hh = far.halfH
    // Never taller than a Lockup line (a sticker: the logo), so it never outranks the name; on a
    // large window, where far marks are already large, it may shrink a little.
    val cap = if (field.sticker) keep.logoHeight else keep.lineHeight
    val fit = if (cap > 0f) cap / (2f * hh) else LaunchFramingSpec.SCALE
    // A mark that would have to shrink below the floor to stay under the cap is not framed at all.
    if (fit < LaunchFramingSpec.MIN_SCALE) return null
    val scale = min(LaunchFramingSpec.SCALE, fit)
    val boxX = hw * scale + LaunchFramingSpec.PAD
    val boxY = hh * scale + LaunchFramingSpec.PAD
    val outerX = boxX + cropGap + cropArm + LaunchFramingSpec.OPEN * 0.3f
    val outerY = boxY + cropGap + cropArm + LaunchFramingSpec.OPEN * 0.3f
    val deg = floorMod(field.angle, 360f)
    val screenAngle = if (deg > 180f) deg - 360f else deg
    val geo = FramingGeometry(
        field, keep, scale, boxX, boxY, outerX, outerY, screenAngle,
        holdShare = times.total.toFloat() / times.driftFar, times = times,
    )
    val picks = ArrayList<LaunchFramingPick>()
    for (target in LaunchFramingSpec.STARTS) {
        var best: Scored? = null
        var p = target
        while (p <= target + LaunchFramingSpec.REACH + 1e-6f) {
            val q = frac(p)
            if (q >= LaunchFramingSpec.FIRST && apart(q, picks, geo.holdShare)) {
                val nearStart = frac(q * times.driftFar / times.driftNear)
                val b = geo.bestAt(q, picks, LaunchFramingSpec.SLIDE_SCHEDULED, nearStart)
                if (b != null) {
                    val value = b.value - (p - target) * LaunchFramingSpec.LATE
                    if (best == null || value > best.value) best = Scored(b.pick, value)
                }
            }
            p += 0.005f
        }
        best?.let { picks += it.pick }
    }
    if (picks.isEmpty()) return null
    picks.sortBy { it.s }
    return LaunchFramingPlan(picks, scale, boxX, boxY, screenAngle, times)
}

private class Scored(val pick: LaunchFramingPick, val value: Float)

private fun apart(p: Float, picks: List<LaunchFramingPick>, holdShare: Float): Boolean =
    picks.all { abs(frac(p - it.s + 0.5f) - 0.5f) >= holdShare + LaunchFramingSpec.SPACE }

private fun FramingGeometry.bestAt(p: Float, others: List<LaunchFramingPick>, slide: Float, nearStart: Float): Scored? {
    val far = field.far
    val pitch = far.pitchU
    val d0 = LaunchFramingSpec.D0 * max(field.width, field.height)
    var best: Scored? = null
    val steps = floor(slide / LaunchFramingSpec.SLIDE_STEP + 1e-4f).toInt()
    for (m in 0 until far.count) {
        val u = far.marks[2 * m]
        val v = far.marks[2 * m + 1]
        for (step in 0..2 * steps) {
            // 0, +1, −1, +2, −2 …: no slide first.
            val n = (step + 1) / 2
            val d = (if (step % 2 == 1) n else -n) * LaunchFramingSpec.SLIDE_STEP * pitch
            if (!fits(u, v, p, d)) continue
            val cu = u + d + p * pitch
            val cx = field.screenX(cu, v)
            val cy = field.screenY(cu, v)
            var value = -abs(hypot(cx - keep.focusX, cy - keep.focusY) - d0) -
                abs(d) * LaunchFramingSpec.COST -
                LaunchFramingSpec.BEHIND * nearHits(cx, cy, nearStart)
            for (o in others) value += min(0.25f * d0 + 200f, hypot(cx - o.atX, cy - o.atY))
            if (best == null || value > best.value) best = Scored(LaunchFramingPick(u, v, d, p, cx, cy), value)
        }
    }
    return best
}

/** The upright frame inside the area and clear; the mark clear while it turns upright and back. */
private fun FramingGeometry.fits(u: Float, v: Float, p: Float, d: Float): Boolean {
    val pitch = field.far.pitchU
    val cu = u + d + p * pitch
    val cx = field.screenX(cu, v)
    val cy = field.screenY(cu, v)
    val frame = LaunchRect(cx - outerX, cy - outerY, cx + outerX, cy + outerY)
    val area = keep.area
    if (frame.l < area.l || frame.t < area.t || frame.r > area.r || frame.b > area.b) return false
    val quad = FloatArray(8)
    rectQuad(frame, quad)
    if (!clear(quad)) return false
    val x0 = field.screenX(u + p * pitch, v)
    val y0 = field.screenY(u + p * pitch, v)
    val endU = u + (p + holdShare) * pitch
    val x1 = field.screenX(endU, v)
    val y1 = field.screenY(endU, v)
    for (t in LaunchFramingSpec.TURN_STEPS) {
        val k = 1f + (scale - 1f) * t
        markQuad(x0 + (cx - x0) * t, y0 + (cy - y0) * t, screenAngle * (1f - t), k, quad)
        if (!clear(quad)) return false
        markQuad(x1 + (cx - x1) * t, y1 + (cy - y1) * t, screenAngle * (1f - t), k, quad)
        if (!clear(quad)) return false
    }
    return true
}

private fun FramingGeometry.clear(quad: FloatArray): Boolean = keep.rects.none { quadOverlaps(quad, it) }

/** The far mark as a quad at centre (cx, cy), screen angle [deg], scale [k]; 2 dp of slack a side. */
private fun FramingGeometry.markQuad(cx: Float, cy: Float, deg: Float, k: Float, out: FloatArray) {
    val r = deg * PI.toFloat() / 180f
    val cr = cos(r)
    val sr = sin(r)
    val w = field.far.halfW * k + 2f
    val h = field.far.halfH * k + 2f
    val xs = floatArrayOf(-w, w, w, -w)
    val ys = floatArrayOf(-h, -h, h, h)
    for (i in 0 until 4) {
        out[2 * i] = cx + xs[i] * cr - ys[i] * sr
        out[2 * i + 1] = cy + xs[i] * sr + ys[i] * cr
    }
}

/** How much of the hold near marks spend behind the frame centred (cx, cy) (0..1). */
private fun FramingGeometry.nearHits(cx: Float, cy: Float, nearStart: Float): Float {
    val near = field.near
    if (near.count == 0) return 0f
    val c = field.cos
    val s = field.sin
    // The frame's corners in the near layer's frame (same angle, same centre).
    val quad = FloatArray(8)
    val xs = floatArrayOf(-boxX, boxX, boxX, -boxX)
    val ys = floatArrayOf(-boxY, -boxY, boxY, boxY)
    for (i in 0 until 4) {
        val x = cx - field.width / 2f + xs[i]
        val y = cy - field.height / 2f + ys[i]
        quad[2 * i] = x * c + y * s
        quad[2 * i + 1] = -x * s + y * c
    }
    var hits = 0
    for (st in 0..8) {
        val pn = frac(nearStart + st / 8f * times.total / times.driftNear)
        var hit = false
        var j = 0
        while (j < near.count && !hit) {
            for (w in -1..0) {
                val nx = near.marks[2 * j] + (pn + w) * near.pitchU
                val ny = near.marks[2 * j + 1]
                if (quadOverlaps(quad, LaunchRect(nx - near.halfW, ny - near.halfH, nx + near.halfW, ny + near.halfH))) {
                    hit = true
                    break
                }
            }
            j++
        }
        if (hit) hits++
    }
    return hits / 9f
}

private fun rectQuad(r: LaunchRect, out: FloatArray) {
    out[0] = r.l; out[1] = r.t
    out[2] = r.r; out[3] = r.t
    out[4] = r.r; out[5] = r.b
    out[6] = r.l; out[7] = r.b
}

/** Whether the convex quad [q] ((x, y) × 4, in order) and the rect [k] overlap (separating axes). */
internal fun quadOverlaps(q: FloatArray, k: LaunchRect): Boolean {
    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (i in 0 until 4) {
        minX = min(minX, q[2 * i]); maxX = max(maxX, q[2 * i])
        minY = min(minY, q[2 * i + 1]); maxY = max(maxY, q[2 * i + 1])
    }
    if (maxX <= k.l || minX >= k.r || maxY <= k.t || minY >= k.b) return false
    val rx = floatArrayOf(k.l, k.r, k.r, k.l)
    val ry = floatArrayOf(k.t, k.t, k.b, k.b)
    for (e in 0 until 2) {
        val nx = -(q[2 * (e + 1) + 1] - q[2 * e + 1])
        val ny = q[2 * (e + 1)] - q[2 * e]
        var a0 = Float.POSITIVE_INFINITY
        var a1 = Float.NEGATIVE_INFINITY
        var b0 = Float.POSITIVE_INFINITY
        var b1 = Float.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val da = q[2 * i] * nx + q[2 * i + 1] * ny
            a0 = min(a0, da); a1 = max(a1, da)
            val db = rx[i] * nx + ry[i] * ny
            b0 = min(b0, db); b1 = max(b1, db)
        }
        if (a1 <= b0 || b1 <= a0) return false
    }
    return true
}

/**
 * One framing at [elapsedMs] since it started: what to draw (guide 12 "一次取景"). [startFar] is
 * the far drift's unwrapped progress when it started. Null once it has ended.
 */
internal class LaunchFramingFrame(
    /** Forwardness 0..1: the turn, the growth, the strength and the field's recession. */
    val forward: Float,
    /** The framed mark's centre, window dp. */
    val markX: Float,
    val markY: Float,
    /** Its screen angle (degrees) and scale (× the far mark). */
    val markAngle: Float,
    val markScale: Float,
    /** The crop marks: their frame's centre, opacity, and how far each corner sits out along its diagonal (dp). */
    val frameX: Float,
    val frameY: Float,
    val frameAlpha: Float,
    val cornerOut: Float,
    /** The field mark left empty meanwhile: its u (the one that holds the place after the far strip wraps). */
    val hiddenU: Float,
    val hiddenV: Float,
)

internal fun launchFramingFrame(
    plan: LaunchFramingPlan,
    field: LaunchFieldLayout,
    pick: LaunchFramingPick,
    startFar: Float,
    elapsedMs: Float,
    easeStandard: Easing,
    easeExit: Easing,
): LaunchFramingFrame? {
    val t = plan.times
    val total = t.total.toFloat()
    if (elapsedMs < 0f || elapsedMs >= total) return null
    val tin = t.frameIn.toFloat()
    val tr = tin + t.hold
    val tc = tr + t.out / 2f
    val tout = t.out.toFloat()
    val pitch = field.far.pitchU
    // dp per ms of the far drift.
    val speed = pitch / t.driftFar
    val forward = when {
        elapsedMs < tin -> easeStandard.transform(elapsedMs / tin)
        elapsedMs <= tr -> 1f
        else -> 1f - easeStandard.transform(((elapsedMs - tr) / tout).coerceIn(0f, 1f))
    }
    // Along its row: rides the drift, slides d into the frame and stops, then glides back into the drift.
    val along = when {
        elapsedMs < tin -> lerp(0f, pick.d - speed * tin, easeStandard.transform(elapsedMs / tin))
        elapsedMs <= tr -> pick.d - speed * elapsedMs
        else -> lerp(pick.d - speed * tr, 0f, easeStandard.transform(((elapsedMs - tr) / tout).coerceIn(0f, 1f)))
    }
    val farNow = startFar + elapsedMs / t.driftFar
    val markU = pick.u + farNow * pitch + along
    val frameU = pick.u + startFar * pitch + pick.d
    val fadeIn = tin * LaunchFramingSpec.FADE
    val frameAlpha = when {
        elapsedMs < fadeIn -> elapsedMs / fadeIn
        elapsedMs <= tr -> 1f
        elapsedMs <= tc -> 1f - (elapsedMs - tr) / (tc - tr)
        else -> 0f
    }
    val cornerOut = when {
        elapsedMs < tin -> LaunchFramingSpec.OPEN * (1f - easeStandard.transform(elapsedMs / tin))
        elapsedMs <= tr -> 0f
        elapsedMs <= tc -> LaunchFramingSpec.OPEN * LaunchFramingSpec.OPEN_OUT * easeExit.transform((elapsedMs - tr) / (tc - tr))
        else -> LaunchFramingSpec.OPEN * LaunchFramingSpec.OPEN_OUT
    }
    return LaunchFramingFrame(
        forward = forward,
        markX = field.screenX(markU, pick.v),
        markY = field.screenY(markU, pick.v),
        markAngle = plan.screenAngle * (1f - forward),
        markScale = 1f + (plan.scale - 1f) * forward,
        frameX = field.screenX(frameU, pick.v),
        frameY = field.screenY(frameU, pick.v),
        frameAlpha = frameAlpha.coerceIn(0f, 1f),
        cornerOut = cornerOut,
        hiddenU = pick.u + floor(farNow) * pitch,
        hiddenV = pick.v,
    )
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
