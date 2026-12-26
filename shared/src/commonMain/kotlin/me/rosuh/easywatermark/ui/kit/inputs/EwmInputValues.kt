package me.rosuh.easywatermark.ui.kit.inputs

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// Pure value rules of the Slider and the ValueField (their pages: "改正", "数值"). No Compose here,
// so commonTest covers them directly.

/**
 * The text a slider or value field shows for [value]: whole numbers when [step] is whole (every
 * real use: size, opacity, angle, gaps, quality), otherwise one decimal. No unit; callers append it.
 */
fun ewmFormatValue(value: Float, step: Float?): String {
    val whole = step == null || step <= 0f || abs(step - step.roundToInt()) < 1e-4f
    if (whole) return value.roundToInt().toString()
    val tenths = (value * 10f).roundToLong()
    val sign = if (tenths < 0) "-" else ""
    val a = abs(tenths)
    return "$sign${a / 10}.${a % 10}"
}

/**
 * ValueField "改正": [text] as a number in [range] snapped to [step] (420° → 360, quality 70 → 80).
 * A unit typed with the number (`315°`, `80%`) and surrounding spaces are ignored; anything that
 * is not a number gives [current] back, so the field restores its committed value.
 */
fun ewmCorrectValueInput(
    text: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float?,
): Float {
    val cleaned = text.trim().trimEnd('°', '%').trim().replace(',', '.')
    val parsed = cleaned.toFloatOrNull()?.takeIf { it.isFinite() } ?: return current
    return ewmSnapValue(parsed, range, step)
}

/**
 * The one snapping rule of the Slider and the ValueField (drag, keys, wheel, accessibility,
 * typed entry). The legal values are `start + k × step` inside [range] **and both ends**, even
 * when the last interval is shorter than [step] (0..100 by 30: 0, 30, 60, 90, 100). [raw] goes to
 * the nearest legal value. A null or non-positive [step] means whole numbers.
 */
fun ewmSnapValue(raw: Float, range: ClosedFloatingPointRange<Float>, step: Float?): Float {
    val grid = ValueGrid(range, step)
    return grid.valueAt(grid.nearestIndex(raw))
}

/**
 * [current] moved by [units] legal values (see [ewmSnapValue]), clamped to the ends: from 90 in
 * 0..100 by 30 one step up is 100, and one step down from 100 is 90.
 */
fun ewmStepValue(current: Float, range: ClosedFloatingPointRange<Float>, step: Float?, units: Int): Float {
    val grid = ValueGrid(range, step)
    val index = grid.nearestIndex(current)
    return grid.valueAt((index + units).coerceIn(0, grid.lastIndex))
}

/**
 * The `steps` a slider reports to a screen reader, which moves by the range over that number (over
 * one more on Android). A long range reports a coarser grid, about 5 values a swipe from 50 values
 * up and about 10 from 200 up: one value at a time, 315° to 0° took 315 swipes. The size of a
 * swipe rounds to the same whole number of values on both platforms. A short range (quality) keeps
 * one value a swipe.
 */
internal fun ewmAccessibilitySteps(range: ClosedFloatingPointRange<Float>, step: Float?): Int {
    val values = sliderStepCount(range, step)
    return ((values / valuesPerSwipe(values)).roundToInt() - 1).coerceAtLeast(0)
}

/** Whether a screen-reader swipe ([ewmAccessibilitySteps]) moves more than one value, so single values need their own actions. */
internal fun ewmAccessibilitySwipeIsCoarse(range: ClosedFloatingPointRange<Float>, step: Float?): Boolean =
    valuesPerSwipe(sliderStepCount(range, step)) > 1f

private fun sliderStepCount(range: ClosedFloatingPointRange<Float>, step: Float?): Float =
    abs(range.endInclusive - range.start) / (if (step != null && step > 0f) step else 1f)

private fun valuesPerSwipe(values: Float): Float = when {
    values >= 200f -> 10f
    values >= 50f -> 5f
    else -> 1f
}

/**
 * Slider "吸附" (owner, 2026-12-05): the key position a drag at [raw] is caught by, or null. The
 * nearest of [snapPoints] inside [range] wins when it is no further than [radius] from [raw]; the
 * slider turns its fixed track distance into this value distance, so the pull feels the same on
 * every range. A zero or negative [radius] catches nothing.
 */
internal fun ewmSnapPointNear(
    raw: Float,
    range: ClosedFloatingPointRange<Float>,
    snapPoints: List<Float>,
    radius: Float,
): Float? {
    if (!(radius > 0f) || snapPoints.isEmpty()) return null
    val start = minOf(range.start, range.endInclusive)
    val end = maxOf(range.start, range.endInclusive)
    val x = raw.coerceIn(start, end)
    var best: Float? = null
    var bestDistance = Float.POSITIVE_INFINITY
    for (point in snapPoints) {
        if (!point.isFinite() || point < start || point > end) continue
        val distance = abs(point - x)
        if (distance <= radius && distance < bestDistance) {
            best = point
            bestDistance = distance
        }
    }
    return best
}

/**
 * A slider tap's value at [raw]: the point [ewmSnapPointNear] catches, else [raw], then
 * [ewmSnapValue] so the result is still a legal value of [range] and [step]. Drags use
 * [EwmSliderDragSnap].
 */
internal fun ewmDragValue(
    raw: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float?,
    snapPoints: List<Float>,
    radius: Float,
): Float = ewmSnapValue(ewmSnapPointNear(raw, range, snapPoints, radius) ?: raw, range, step)

/**
 * One slider drag's "吸附", made less sticky after the owner's iPhone run (2026-12-06: "seekbar
 * 在拖动过程中很卡"): every key position used to be a dead band the width of two radii, and the
 * value the drag started from was one of them, so each drag began held.
 *
 * Now a point catches only once it is armed: the drag's raw value has been more than `arm` from it
 * during this drag, `arm` being wider than the radius and than the touch slop. The points are
 * [keys] (the caller's) and [origin], the value the drag started from. So a drag never starts held
 * by the value it starts from or by a key it starts on, including the correction right after a
 * touch claims the drag a slop away (a slider often rests on its default, a key); a point the drag
 * comes to from further away catches as before. A caught point lets go as soon as the raw value is
 * outside the radius.
 *
 * Feed it every raw value of the drag, the press first ([moveTo] then catches nothing). It builds no
 * list and boxes nothing per move (only [ewmSnapValue]'s own grid, as before).
 */
internal class EwmSliderDragSnap(private val keys: List<Float>, private val origin: Float) {
    // One slot per key, then the origin.
    private val armed = BooleanArray(keys.size + 1)
    private var caught = Float.NaN

    /** Whether the last [moveTo] entered a point it was not caught by before (one Snap haptic). */
    var entered = false
        private set

    /**
     * The drag's legal value at [raw]: the nearest armed point within [radius], else [raw], then
     * [ewmSnapValue]. [radius] and [arm] are value distances on [range] (the slider converts its
     * track ones); an [arm] below [radius] counts as [radius].
     */
    fun moveTo(
        raw: Float,
        range: ClosedFloatingPointRange<Float>,
        step: Float?,
        radius: Float,
        arm: Float,
    ): Float {
        val start = minOf(range.start, range.endInclusive)
        val end = maxOf(range.start, range.endInclusive)
        val x = raw.coerceIn(start, end)
        val reach = if (radius > 0f) radius else 0f
        val armAt = maxOf(reach, arm)
        var best = Float.NaN
        var bestDistance = Float.POSITIVE_INFINITY
        for (i in 0..keys.size) {
            val point = if (i < keys.size) keys[i] else origin
            if (!point.isFinite() || point < start || point > end) continue
            val distance = abs(point - x)
            if (distance > armAt) armed[i] = true
            if (armed[i] && reach > 0f && distance <= reach && distance < bestDistance) {
                best = point
                bestDistance = distance
            }
        }
        val holding = !best.isNaN()
        entered = holding && best != caught
        caught = best
        return ewmSnapValue(if (holding) best else raw, range, step)
    }
}

/** Legal values `start + k × unit` for k in 0..[gridSteps], plus the end when it is off the grid. */
private class ValueGrid(range: ClosedFloatingPointRange<Float>, step: Float?) {
    val start = minOf(range.start, range.endInclusive)
    val end = maxOf(range.start, range.endInclusive)
    val unit = if (step != null && step > 0f) step else 1f
    // A little slack so 0..100 by 0.1 does not lose its end to float error.
    val gridSteps = floor((end - start) / unit + 1e-4f).toInt().coerceAtLeast(0)
    private val endOffGrid = end - (start + gridSteps * unit) > unit * 1e-4f
    val lastIndex = if (endOffGrid) gridSteps + 1 else gridSteps

    fun valueAt(index: Int): Float = if (index > gridSteps) end else (start + index * unit).coerceIn(start, end)

    fun nearestIndex(raw: Float): Int {
        val x = raw.coerceIn(start, end)
        val k = ((x - start) / unit).roundToInt().coerceIn(0, gridSteps)
        if (!endOffGrid) return k
        // Past the last grid value: the end wins when it is nearer (a tie stays on the grid).
        val lastGrid = valueAt(gridSteps)
        return if (x > lastGrid && end - x < x - lastGrid) lastIndex else k
    }
}

/**
 * ValueField `--hex` "改正": strips `#`, `0x` and spaces, expands three digits to six
 * (3a7 → 33AA77) and returns the opaque RGB as `0xRRGGBB`, or null when the rest is not three or
 * six hex digits (8-digit ARGB is no longer accepted: the picker has no alpha channel).
 */
fun ewmParseHexInput(text: String): Int? {
    var raw = text.filterNot { it.isWhitespace() }
    raw = raw.removePrefix("#")
    if (raw.startsWith("0x") || raw.startsWith("0X")) raw = raw.substring(2)
    // Unlike the old `normalizeArgbHexInput`, a stray character is not dropped: "FFB80G0" is not a colour.
    if (raw.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    raw = raw.uppercase()
    val six = when (raw.length) {
        3 -> buildString(6) { raw.forEach { append(it).append(it) } }
        6 -> raw
        else -> return null
    }
    return six.toIntOrNull(16)
}

/** `RRGGBB`, upper case, no `#`: the text an [EwmHexField] shows for an opaque RGB value. */
fun ewmFormatHex(rgb: Int): String = (rgb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
