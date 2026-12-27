package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** When the sticker of an export run is freed: never under a photo that draws it, and never later. */
class ExportIconSlotTest {

    private val slot = ExportIconSlot<String>()

    private fun decode() = ImageBitmap(4, 4, ImageBitmapConfig.Argb8888)

    private fun use(key: String, draw: (ImageBitmap) -> Unit = {}): ImageBitmap = slot.use(key, ::decode) {
        draw(it)
        assertFalse(it.isReleased(), "released while a photo draws it")
        it
    }

    @Test
    fun betweenPhotos_theStickerStays_andTheEndOfTheRunFreesIt() {
        val first = use("a")
        assertFalse(first.isReleased())
        assertSame(first, use("a"))
        slot.release()
        assertTrue(first.isReleased())
        slot.release()
        assertNotSame(first, use("a"))
    }

    @Test
    fun aStickerInUse_isFreedByItsLastPhoto() {
        val icon = use("a") { outer ->
            assertSame(outer, use("a") { slot.release() })
            assertFalse(outer.isReleased(), "one of two photos is done")
        }
        assertTrue(icon.isReleased())
    }

    /** The end of a cancelled run arrives after the next run has started. */
    @Test
    fun aLateRelease_costsTheNextRunADecode_andNothingElse() {
        var second: ImageBitmap? = null
        val first = use("a") { inFlight ->
            slot.release()
            second = use("a")
            assertNotSame(inFlight, second)
        }
        assertTrue(first.isReleased())
        assertFalse(second!!.isReleased())
        assertSame(second, use("a"))
        slot.release()
        assertTrue(second.isReleased())
    }

    @Test
    fun anotherSticker_replacesTheFirst() {
        val old = use("a")
        val new = use("b")
        assertTrue(old.isReleased())
        assertFalse(new.isReleased())
        val drawn = use("b") { use("c") }
        assertSame(new, drawn)
        assertTrue(new.isReleased())
    }

    @Test
    fun failures_leaveNothingBehind() {
        class Broken : RuntimeException()
        assertFailsWith<Broken> { slot.use("a", { throw Broken() }) {} }
        val icon = use("a")
        assertFailsWith<Broken> { slot.use("a", ::decode) { throw Broken() } }
        assertFalse(icon.isReleased())
        slot.release()
        assertTrue(icon.isReleased())
        assertEquals(4, use("a").width)
    }
}
