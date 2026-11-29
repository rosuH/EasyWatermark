package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

class EwmContainersLogicTest {

    @Test
    fun libraryHeight_followsTheWindow_betweenPanelAndCap() {
        // max(160, min(0.48 × h, 440))
        assertEquals(160f, ewmDockLibraryHeight(300.dp).value, 0.01f)
        assertEquals(384f, ewmDockLibraryHeight(800.dp).value, 0.01f)
        assertEquals(440f, ewmDockLibraryHeight(1200.dp).value, 0.01f)
        assertEquals(440f, ewmDockLibraryHeight(Dp.Unspecified).value, 0.01f)
    }

    @Test
    fun stepFontSize_takesTheLargestStepThatFits_elseTheFloor() {
        assertEquals(12.sp, ewmStepFontSize(12.sp, 10.sp, 1.sp) { true })
        assertEquals(11.sp, ewmStepFontSize(12.sp, 10.sp, 1.sp) { it.value <= 11f })
        assertEquals(10.sp, ewmStepFontSize(12.sp, 10.sp, 1.sp) { false })
    }

    @Test
    fun pixelSize_usesNoBreakSpaces() {
        assertEquals("1067 × 1600", ewmTopBarPixelSize(1067, 1600))
    }

    @Test
    fun toolbar_givesWay_inTheSpecOrder() {
        fun fit(available: Int) = ewmToolbarFit(
            available = available,
            fixed = 100,
            actionFull = 120,
            actionIcon = 32,
            stemNatural = 200,
            stemMin = 80,
            extension = 30,
            sizeWithGap = 90,
        )
        // Everything at its natural width: 100 + 120 + 200 + 30 + 90 = 540.
        assertEquals(EwmToolbarFit(actionIconOnly = false, showSize = true, stemWidth = 200), fit(600))
        // ① the stem shortens (down to 80).
        assertEquals(EwmToolbarFit(false, true, 160), fit(500))
        // ② the action keeps its icon; the stem takes what is left (never more than its natural width).
        assertEquals(EwmToolbarFit(true, true, 100), fit(352))
        // ③ the size goes; ④ the stem shortens to nothing, the extension stays.
        assertEquals(EwmToolbarFit(true, false, 98), fit(260))
        assertEquals(EwmToolbarFit(true, false, 0), fit(100))
    }

    @Test
    fun toolbar_withoutAFileName_onlyDropsTheActionLabelAndTheSize() {
        val fit = ewmToolbarFit(available = 200, fixed = 100, actionFull = 120, actionIcon = 32, stemNatural = 0, stemMin = 80, extension = 0, sizeWithGap = 60)
        assertEquals(EwmToolbarFit(actionIconOnly = true, showSize = true, stemWidth = 0), fit)
    }

    @Test
    fun editorBar_dropsTheCount_thenThePrimaryLabel() {
        fun fit(available: Int) = ewmEditorBarFit(available, fixed = 130, counterFull = 136, counterCompact = 80, primaryFull = 110, primaryIcon = 40)
        assertEquals(EwmEditorBarFit(showCount = true, primaryIconOnly = false), fit(400))
        assertEquals(EwmEditorBarFit(showCount = false, primaryIconOnly = false), fit(330))
        assertEquals(EwmEditorBarFit(showCount = false, primaryIconOnly = true), fit(300))
    }
}
