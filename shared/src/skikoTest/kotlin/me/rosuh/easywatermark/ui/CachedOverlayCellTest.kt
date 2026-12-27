package me.rosuh.easywatermark.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.TextRasterEnv
import me.rosuh.easywatermark.render.withComposeTextCellLock
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The UI thread's lookup gives what the slow path gives, or nothing. */
class CachedOverlayCellTest {

    private val env = TextRasterEnv(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
    private val text = WaterMark.default.copy(text = "cached", textSize = 2f, tileMode = WatermarkTileMode.REPEAT)
    private val mark = text.copy(markMode = WatermarkMode.Image, iconUri = MediaRef("/icon"), textSize = 14f)
    private val icon = ImageBitmap(32, 32)

    @BeforeTest
    fun clear() = CommonWatermarkPipeline.clearCellMemo()

    private fun cached(wm: WaterMark, width: Int = 1000, icon: ImageBitmap? = null, family: FontFamily? = null) =
        cachedOverlayCell(wm, width, .2f, .8f, env, icon, family)

    private suspend fun rendered(wm: WaterMark, width: Int = 1000, icon: ImageBitmap? = null) =
        renderOverlayCell(wm, width, .2f, .8f, env, icon)

    @Test
    fun nothingIsRasteredForALookup() = runTest {
        assertNull(cached(text))
        assertNull(cached(text), "the first lookup must not have rastered it")
        assertNull(cached(mark, icon = icon))
        assertNull(cached(mark, icon = icon))
        assertNull(cached(mark), "an icon that is not decoded yet")
    }

    @Test
    fun afterTheRaster_theLookupReturnsTheSameOverlay() = runTest {
        val slow = rendered(text)
        assertNotNull(slow.previewRepeatTile)
        assertEquals(slow, cached(text))
        for (wm in listOf(
            text.copy(alpha = 40),
            text.copy(alpha = 0),
            text.copy(repeatOffsetX = .3f, repeatOffsetY = .7f),
            text.copy(tileMode = WatermarkTileMode.CLAMP),
        )) {
            val fast = assertNotNull(cached(wm))
            assertSame(slow.cell, fast.cell)
            assertEquals(rendered(wm), fast)
        }
    }

    @Test
    fun aCellFitsItsWidthOnly() = runTest {
        rendered(text)
        assertNull(cached(text, width = 1001))
        val slow = rendered(mark, icon = icon)
        assertEquals(slow, cached(mark, icon = icon))
        assertNull(cached(mark, width = 1001, icon = icon))
        assertNull(cached(mark, icon = ImageBitmap(32, 32)), "another icon")
    }

    @Test
    fun aFontThatWasNotDrawnLast_isAMiss() = runTest {
        rendered(text)
        assertNull(cached(text, family = FontFamily.Monospace))
        assertNull(cached(text.copy(textTypeface = TextTypeface.Bold)))
        rendered(text.copy(textTypeface = TextTypeface.Bold))
        assertNull(cached(text), "its face is no longer known without asking the resolver")
        val again = rendered(text)
        assertEquals(again, cached(text))
    }

    @Test
    fun aCellWithoutItsStitchedTile_isNotReady() = runTest {
        CommonWatermarkPipeline.composeTextCellRaster(1000, text, env)
        assertNull(cached(text), "stitching belongs off the UI thread")
        assertNotNull(cached(text.copy(tileMode = WatermarkTileMode.CLAMP)), "CLAMP needs no tile")
        rendered(text)
        assertNotNull(assertNotNull(cached(text)).previewRepeatTile)
    }

    /** Placing a Single mark near the edge reads all pixels of its cell: milliseconds for a large one. */
    @Test
    fun aLargeCellLastDrawnInRepeat_isNotReadyForSingle() = runTest {
        val large = text.copy(textSize = 100f)
        val single = large.copy(tileMode = WatermarkTileMode.CLAMP)
        rendered(large)
        assertNotNull(cached(large))
        assertNull(cached(single), "reading its pixels belongs off the UI thread")
        val slow = rendered(single)
        assertEquals(slow, cached(single))
    }

    @Test
    fun aRasterInProgress_doesNotHoldUpTheLookup() {
        runBlocking { rendered(text) }
        withComposeTextCellLock {
            runBlocking {
                withTimeout(5_000) {
                    withContext(Dispatchers.Default) {
                        assertNotNull(cached(text))
                        assertNull(cached(text.copy(text = "being rastered")))
                    }
                }
            }
        }
    }

    @Test
    fun withoutASticker_bothGiveTheEmptyOverlay() = runTest {
        for (wm in listOf(text.copy(text = " "), mark.copy(iconUri = MediaRef.Empty))) {
            val empty = emptyOverlayCellFor(wm, 1000)
            assertEquals(empty, cached(wm))
            assertEquals(empty, rendered(wm))
        }
        assertFailsWith<IllegalArgumentException> { rendered(mark) }
    }
}
