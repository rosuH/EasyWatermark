package me.rosuh.easywatermark.ui.launch

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.font.FontStyleCapability
import me.rosuh.easywatermark.font.WatermarkFontAccess
import me.rosuh.easywatermark.ui.theme.EwmMotion

/** ADR-0045 / LaunchPhone "底纹" and "取景": the backdrop's geometry and the framing's placement. */
class LaunchBackdropGeometryTest {

    private val motion = EwmMotion.Default
    private val times = LaunchFramingTimes(motion.durFrameIn, motion.durFrameHold, motion.durFrameOut, motion.durDriftFar, motion.durDriftNear)

    @Test
    fun layoutFollowsTheWindowClass() {
        assertEquals(LaunchLayout.Column, launchLayoutFor(390f, 844f), "compact phone")
        assertEquals(LaunchLayout.Column, launchLayoutFor(800f, 360f), "phone landscape is short")
        assertEquals(LaunchLayout.Column, launchLayoutFor(390f, 420f), "split screen")
        assertEquals(LaunchLayout.Column, launchLayoutFor(744f, 1133f), "medium tall (iPad mini upright)")
        assertEquals(LaunchLayout.Column, launchLayoutFor(1280f, 500f), "short desktop window")
        assertEquals(LaunchLayout.DropArea, launchLayoutFor(700f, 820f), "medium (fold inner screen, narrow desktop)")
        assertEquals(LaunchLayout.DropArea, launchLayoutFor(834f, 1194f), "expanded tablet")
        assertEquals(LaunchLayout.DropArea, launchLayoutFor(1280f, 800f), "expanded desktop")
        assertEquals(LaunchLayout.DropArea, launchLayoutFor(2560f, 1440f), "wide")
        assertEquals(LaunchLayout.Column, launchLayoutFor(0f, 0f), "unknown size")
    }

    @Test
    fun textMarkFollowsTheShortSide() {
        // 390 wide phone, a ten-character line: 0.09 S.
        val m = launchTextMarkSize(390f, widthAt100 = 1000f, lines = 1)
        assertEquals(390f * 0.09f, m.fontSize, 0.01f)
        assertEquals(m.fontSize * 10f, m.w, 0.01f)
        assertEquals(m.fontSize * 1.2f, m.h, 0.01f)
        // A long line shrinks to 1.6 S, never under 0.055 S.
        val long = launchTextMarkSize(390f, widthAt100 = 2000f, lines = 2)
        assertEquals(390f * 1.6f, long.w, 0.5f)
        assertEquals(2 * long.fontSize * 1.2f, long.h, 0.01f)
        val veryLong = launchTextMarkSize(390f, widthAt100 = 10_000f, lines = 1)
        assertEquals(390f * 0.055f, veryLong.fontSize, 0.01f)
    }

    @Test
    fun stickerMarkLongEdgeIsAQuarterOfTheShortSide() {
        val m = launchStickerMarkSize(390f, imageWidth = 200, imageHeight = 100)
        assertEquals(390f * 0.26f, m.w, 0.01f)
        assertEquals(390f * 0.13f, m.h, 0.01f)
    }

    @Test
    fun pitchesAreWholeDp_andTheDriftLoopsWithoutASeam() {
        val f = phoneField()
        for (layer in listOf(f.far, f.near)) {
            assertEquals(layer.pitchU, layer.pitchU.toInt().toFloat(), "pitch along the row is whole dp")
            assertEquals(layer.pitchV, layer.pitchV.toInt().toFloat(), "row pitch is whole dp")
            assertTrue(layer.count > 0)
            // One pitch of drift lands every mark on another mark of the lattice.
            for (i in 0 until layer.count) {
                val u = layer.marks[2 * i] + layer.pitchU
                val v = layer.marks[2 * i + 1]
                val gap = launchGap(u, v, layer.pitchU, layer.pitchV, 0f, 0f, layer.originU, layer.originV)
                assertTrue(gap < 0.01f, "mark $i + one pitch is off the lattice by $gap")
            }
        }
        // Near: the large mark at 16 %; far: half its size.
        assertEquals(1f, f.near.scale)
        assertEquals(0.5f, f.far.scale)
        assertTrue(f.near.pitchU >= 390f * 0.8f - 1f, "rows never closer than 0.8 S along the angle")
    }

    @Test
    fun restArrangementIsTheCheapestOrigin() {
        val f = phoneField()
        val parts = phoneParts()
        val c = f.cos
        val s = f.sin
        val samples = launchSamples(parts, f.width / 2f, f.height / 2f)
        val local = FloatArray(samples.size)
        for (i in 0 until samples.size / 2) {
            local[2 * i] = samples[2 * i] * c + samples[2 * i + 1] * s
            local[2 * i + 1] = -samples[2 * i] * s + samples[2 * i + 1] * c
        }
        val layer = f.near
        fun cost(pu: Float, pv: Float): Float {
            var sum = 0f
            for (k in 0 until local.size / 2) {
                sum += max(0f, LaunchFieldSpec.CLEAR - launchGap(local[2 * k], local[2 * k + 1], layer.pitchU, layer.pitchV, layer.halfW, layer.halfH, pu, pv))
            }
            return sum
        }
        val chosen = cost(layer.originU, layer.originV)
        for (pu in listOf(0f, layer.pitchU / 3f, layer.pitchU / 2f)) {
            for (pv in listOf(0f, layer.pitchV / 2f, layer.pitchV)) {
                assertTrue(chosen <= cost(pu, pv) + 1e-3f, "origin ($pu, $pv) is cheaper than the chosen one")
            }
        }
        // The fade's ellipse holds the Lockup.
        val focus = assertNotNull(f.focus)
        val u = parts.reduce { a, b -> LaunchRect(min(a.l, b.l), min(a.t, b.t), max(a.r, b.r), max(a.b, b.b)) }
        assertEquals(u.centerX, focus.cx, 0.01f)
        assertEquals(u.centerY, focus.cy, 0.01f)
        assertTrue(focus.rx > u.width / 2f && focus.ry > u.height / 2f)
    }

    @Test
    fun framingStaysClearOfTheLockupTheButtonAndTheBars() {
        val f = phoneField()
        val keep = phoneKeep(f)
        val plan = assertNotNull(planLaunchFraming(f, keep, times, minHeight = 560f, cropGap = 4f, cropArm = 12f))
        assertTrue(plan.picks.isNotEmpty() && plan.picks.size <= 3, "up to three framings per far cycle")
        assertEquals(plan.picks.sortedBy { it.s }, plan.picks)
        val hold = times.total.toFloat() / times.driftFar
        plan.picks.forEachIndexed { i, pick ->
            assertTrue(pick.s >= LaunchFramingSpec.FIRST, "never at the first frame")
            if (i > 0) assertTrue(pick.s - plan.picks[i - 1].s >= hold, "one framing at a time")
            val outerX = plan.boxX + 4f + 12f + LaunchFramingSpec.OPEN * 0.3f
            val outerY = plan.boxY + 4f + 12f + LaunchFramingSpec.OPEN * 0.3f
            val frame = LaunchRect(pick.atX - outerX, pick.atY - outerY, pick.atX + outerX, pick.atY + outerY)
            assertTrue(frame.l >= keep.area.l && frame.r <= keep.area.r && frame.t >= keep.area.t && frame.b <= keep.area.b, "frame inside the window")
            val quad = floatArrayOf(frame.l, frame.t, frame.r, frame.t, frame.r, frame.b, frame.l, frame.b)
            keep.rects.forEach { assertFalse(quadOverlaps(quad, it), "frame $frame overlaps keep-out $it") }
        }
        // Never taller than a Lockup line.
        assertTrue(2f * f.far.halfH * plan.scale <= keep.lineHeight + 0.01f)
        assertTrue(plan.scale <= LaunchFramingSpec.SCALE)
    }

    @Test
    fun noFramingInShortWindows() {
        val parts = listOf(LaunchRect(364f, 120f, 436f, 177f), LaunchRect(330f, 189f, 470f, 225f))
        val f = layoutLaunchField(800f, 360f, 315f, launchTextMarkSize(360f, 1000f, 1), sticker = false, parts = parts)
        val keep = LaunchFramingKeep(emptyList(), LaunchRect(8f, 8f, 792f, 352f), 400f, 170f, 36f, 57f)
        assertNull(planLaunchFraming(f, keep, times, minHeight = 560f, cropGap = 4f, cropArm = 12f))
    }

    @Test
    fun oneFramingTurnsUprightHoldsAndLetsGo() {
        val f = phoneField()
        val plan = assertNotNull(planLaunchFraming(f, phoneKeep(f), times, 560f, 4f, 12f))
        val pick = plan.picks.first()
        val std = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        val exit = CubicBezierEasing(0.3f, 0f, 1f, 1f)
        val start = assertNotNull(launchFramingFrame(plan, f, pick, pick.s, 0f, std, exit))
        assertEquals(0f, start.forward)
        assertEquals(plan.screenAngle, start.markAngle, 0.01f)
        assertEquals(f.screenX(pick.u + pick.s * f.far.pitchU, pick.v), start.markX, 0.01f, "starts at its place in the drift")
        assertEquals(0f, start.frameAlpha)
        assertEquals(LaunchFramingSpec.OPEN, start.cornerOut, 0.01f)
        val held = assertNotNull(launchFramingFrame(plan, f, pick, pick.s, times.frameIn + times.hold / 2f, std, exit))
        assertEquals(1f, held.forward)
        assertEquals(0f, held.markAngle, 0.01f)
        assertEquals(plan.scale, held.markScale, 0.001f)
        assertEquals(held.frameX, held.markX, 0.05f, "held inside its frame")
        assertEquals(held.frameY, held.markY, 0.05f)
        assertEquals(1f, held.frameAlpha)
        assertEquals(0f, held.cornerOut, 0.01f)
        val last = assertNotNull(launchFramingFrame(plan, f, pick, pick.s, times.total - 1f, std, exit))
        assertTrue(last.forward < 0.01f)
        assertEquals(0f, last.frameAlpha)
        val back = f.screenX(pick.u + (pick.s + (times.total - 1f) / times.driftFar) * f.far.pitchU, pick.v)
        assertTrue(abs(back - last.markX) < 0.5f, "back in its place in the drift")
        assertNull(launchFramingFrame(plan, f, pick, pick.s, times.total.toFloat(), std, exit), "over")
    }

    @Test
    fun savedTextResolvesWithItsFont_orNotAtAll() = runBlocking {
        val text = WaterMark.default.copy(text = "© rosu\nNo repost", degree = 30f)
        val plain = assertIs<LaunchMark.Text>(resolveLaunchMark(text, null))
        assertNull(plain.family, "default font is the system default")
        assertEquals(listOf("© rosu", "No repost"), plain.lines)
        assertEquals(30f, plain.angle)
        assertEquals(1f, plain.color.alpha)

        val imported = text.copy(fontRef = WatermarkFontRef.Imported("abc"))
        val family = FontFamily.Serif
        val ok = assertIs<LaunchMark.Text>(resolveLaunchMark(imported, LaunchMarkAccess(FakeFonts(FontResolution.Success(family, FontStyleCapability.All, "Serif")))))
        assertEquals(family, ok.family)
        assertNull(
            resolveLaunchMark(imported, LaunchMarkAccess(FakeFonts(FontResolution.Failure("gone", imported.fontRef)))),
            "a font that does not resolve means no backdrop",
        )
        assertNull(assertIs<LaunchMark.Text>(resolveLaunchMark(imported, null)).family, "no host access: system default")
    }

    @Test
    fun blankOrOversizedText_hasNoBackdrop() = runBlocking {
        assertNull(resolveLaunchMark(WaterMark.default.copy(text = ""), null), "empty")
        assertNull(resolveLaunchMark(WaterMark.default.copy(text = "  \n\t "), null), "whitespace only")
        assertNull(resolveLaunchMark(WaterMark.default.copy(text = "x".repeat(LaunchFieldSpec.MAX_CHARS + 1)), null), "too long")
        assertNull(resolveLaunchMark(WaterMark.default.copy(text = List(LaunchFieldSpec.MAX_LINES + 1) { "a" }.joinToString("\n")), null), "too many lines")
        assertNotNull(resolveLaunchMark(WaterMark.default.copy(text = List(LaunchFieldSpec.MAX_LINES) { "a" }.joinToString("\n")), null))
        assertNotNull(resolveLaunchMark(WaterMark.default.copy(text = "x".repeat(LaunchFieldSpec.MAX_CHARS)), null))
        Unit
    }

    @Test
    fun markRastersAreCapped() {
        assertEquals(1f, launchRasterScale(1000f, 200f))
        val wide = launchRasterScale(20_000f, 300f)
        assertTrue(20_000f * wide <= LaunchFieldSpec.MAX_RASTER_EDGE + 0.5f, "edge capped")
        val big = launchRasterScale(4000f, 4000f)
        assertTrue(4000f * big * 4000f * big <= LaunchFieldSpec.MAX_RASTER_PIXELS + 1f, "pixels capped")
        assertTrue(launchRasterScale(0f, 0f) <= 1f)
    }

    @Test
    fun framedMarkNeverTallerThanALockupLine_orNotFramed() {
        val f = phoneField()
        // A Lockup line shorter than the far mark at the 0.7 floor: no framing rather than one too tall.
        val tooShortLine = 2f * f.far.halfH * 0.69f
        val base = phoneKeep(f)
        val keep = LaunchFramingKeep(base.rects, base.area, base.focusX, base.focusY, lineHeight = tooShortLine, logoHeight = base.logoHeight)
        assertNull(planLaunchFraming(f, keep, times, 560f, 4f, 12f))
        // Just above the floor: framed, capped at the line.
        val line = 2f * f.far.halfH * 0.8f
        val capped = LaunchFramingKeep(base.rects, base.area, base.focusX, base.focusY, lineHeight = line, logoHeight = base.logoHeight)
        planLaunchFraming(f, capped, times, 560f, 4f, 12f)?.let { plan ->
            assertTrue(2f * f.far.halfH * plan.scale <= line + 0.01f, "framed mark ${2f * f.far.halfH * plan.scale} > line $line")
        }
    }

    @Test
    fun savedStickerResolvesThroughTheHost_orNotAtAll() = runBlocking {
        val sticker = WaterMark.default.copy(markMode = WatermarkMode.Image, iconUri = MediaRef("/stickers/a.png"))
        val image = ImageBitmap(20, 10)
        assertIs<LaunchMark.Sticker>(resolveLaunchMark(sticker, LaunchMarkAccess(null) { image }))
        assertNull(resolveLaunchMark(sticker, null), "no host access")
        assertNull(resolveLaunchMark(sticker, LaunchMarkAccess(null) { null }), "does not decode")
        assertNull(resolveLaunchMark(sticker, LaunchMarkAccess(null) { error("missing") }), "throws")
        assertNull(resolveLaunchMark(sticker.copy(iconUri = MediaRef.Empty), LaunchMarkAccess(null) { image }), "no file")
    }

    private class FakeFonts(private val result: FontResolution) : WatermarkFontAccess {
        override suspend fun listSystemFonts(): List<FontEntry> = emptyList()
        override suspend fun listImportedFonts(): List<FontEntry> = emptyList()
        override suspend fun resolve(ref: WatermarkFontRef): FontResolution = result
        override fun recoverOrphans() = Unit
    }

    /** LaunchPhone at 390 × 844: Lockup (logo 72 × 57, the name 28 / 36) centred over the button. */
    private fun phoneParts(): List<LaunchRect> = listOf(
        LaunchRect(159f, 343f, 231f, 400f),
        LaunchRect(141f, 412f, 249f, 448f),
    )

    private fun phoneField(): LaunchFieldLayout =
        layoutLaunchField(390f, 844f, 315f, launchTextMarkSize(390f, 1200f, 1), sticker = false, parts = phoneParts())

    private fun phoneKeep(f: LaunchFieldLayout): LaunchFramingKeep {
        val clear = 24f
        val parts = phoneParts()
        return LaunchFramingKeep(
            rects = listOf(
                parts[0].grow(clear),
                parts[1].grow(clear),
                LaunchRect(16f, 748f, 374f, 796f).grow(clear),
                LaunchRect(338f, 38f, 378f, 78f).grow(8f),
                LaunchRect(-1e4f, 0f, 1e4f, 32f),
                LaunchRect(-1e4f, f.height - 24f, 1e4f, f.height),
            ),
            area = LaunchRect(8f, 8f, f.width - 8f, f.height - 8f),
            focusX = 195f,
            focusY = 395f,
            lineHeight = 36f,
            logoHeight = 57f,
        )
    }
}
