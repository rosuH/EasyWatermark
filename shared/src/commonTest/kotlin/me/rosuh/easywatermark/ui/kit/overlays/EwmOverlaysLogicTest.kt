package me.rosuh.easywatermark.ui.kit.overlays

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EwmOverlaysLogicTest {

    private val labels = listOf("Edit", "Export", "Delete", "duplicate", "移除")

    @Test
    fun typeAhead_oneLetter_startsAfterCurrent_andCycles() {
        assertEquals(1, ewmMenuTypeAheadTarget(labels, current = 0, query = "e"))
        assertEquals(0, ewmMenuTypeAheadTarget(labels, current = 1, query = "e"))
        assertEquals(2, ewmMenuTypeAheadTarget(labels, current = -1, query = "D"))
        assertEquals(3, ewmMenuTypeAheadTarget(labels, current = 2, query = "d"))
    }

    @Test
    fun typeAhead_word_keepsCurrentWhileItMatches() {
        assertEquals(1, ewmMenuTypeAheadTarget(labels, current = 1, query = "ex"))
        assertEquals(3, ewmMenuTypeAheadTarget(labels, current = 2, query = "du"))
    }

    @Test
    fun typeAhead_noMatch_orEmpty_isNull() {
        assertNull(ewmMenuTypeAheadTarget(labels, current = 0, query = "z"))
        assertNull(ewmMenuTypeAheadTarget(labels, current = 0, query = ""))
        assertNull(ewmMenuTypeAheadTarget(emptyList(), current = -1, query = "a"))
    }

    @Test
    fun dialogActions_sideBySide_onlyWhenBothFitHalf() {
        // 300 wide, 8 gap: each half is 146.
        assertTrue(ewmDialogActionsSideBySide(dismissWidth = 80, confirmWidth = 146, available = 300, gap = 8))
        assertFalse(ewmDialogActionsSideBySide(dismissWidth = 80, confirmWidth = 147, available = 300, gap = 8))
        assertFalse(ewmDialogActionsSideBySide(dismissWidth = 200, confirmWidth = 60, available = 300, gap = 8))
    }

    @Test
    fun sheetDrag_dismissesPastThirtyPercent() {
        assertFalse(ewmSheetDragDismisses(dragged = 30f, panelHeight = 100))
        assertTrue(ewmSheetDragDismisses(dragged = 31f, panelHeight = 100))
        assertFalse(ewmSheetDragDismisses(dragged = 500f, panelHeight = 0))
    }
}
