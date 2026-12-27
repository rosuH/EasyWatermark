package me.rosuh.easywatermark.ui.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode

class EditorExportModelTest {
    private fun shorten(path: String, room: Int) = editorShortenPath(path) { it.length <= room }

    @Test
    fun path_thatFitsIsWhole() {
        assertEquals("~/Pictures/", shorten("~/Pictures/", 11))
    }

    @Test
    fun path_isCutInTheMiddleAndKeepsItsLastSegment() {
        assertEquals("/Users/me\u2026/Final", shorten("/Users/me/Pictures/Client/Final", 16))
        assertEquals("\u2026/Final", shorten("/Users/me/Pictures/Client/Final/", 7))
    }

    @Test
    fun path_withBackslashes() {
        assertEquals("C:\\Us\u2026\\Final", shorten("C:\\Users\\me\\Pictures\\Final", 12))
    }

    @Test
    fun lastSegment_tooLongAloneIsCutAtItsEnd() {
        assertEquals("Winter\u2026", shorten("/Users/me/Winter campaign", 7))
    }

    /** The emoji is two chars: a cut between them would draw a broken character. */
    @Test
    fun path_neverSplitsASurrogatePair() {
        assertEquals("/a\u2026/Final", shorten("/a\uD83D\uDCF7bcdefgh/Final", 10))
        assertEquals("/a\uD83D\uDCF7\u2026/Final", shorten("/a\uD83D\uDCF7bcdefgh/Final", 11))
    }

    @Test
    fun onlyStickerModeWithoutAStickerHasNoMark() {
        val sticker = WaterMark.default.copy(markMode = WatermarkMode.Image, iconUri = MediaRef("/icons/a.png"))
        assertTrue(sticker.hasExportableMark())
        assertFalse(sticker.copy(iconUri = MediaRef("")).hasExportableMark())
        assertTrue(sticker.copy(markMode = WatermarkMode.Text, iconUri = MediaRef("")).hasExportableMark())
    }
}
