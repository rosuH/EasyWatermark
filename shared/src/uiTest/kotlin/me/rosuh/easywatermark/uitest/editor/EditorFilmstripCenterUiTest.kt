@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.editor.EditorPhoneFilmstripScaffold
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * Very fast taps leave the selected thumbnail in the middle of the strip. The selection comes back
 * a few frames after a tap, while the strip still moves: a thumbnail that was only passing the
 * middle then counted as centred, and the strip came to rest somewhere else.
 */
class EditorFilmstripCenterUiTest {
    @Test
    fun threeFastTaps_selectionOneFrameLate() = assertCentred(taps = listOf(.9f, .65f, .2f), gapFrames = 1, lateFrames = 1)

    @Test
    fun threeFastTapsTheOtherWay_selectionOneFrameLate() = assertCentred(taps = listOf(.65f, .35f, .8f), gapFrames = 1, lateFrames = 1)

    @Test
    fun twoFastTaps_selectionThreeFramesLate() = assertCentred(taps = listOf(.65f, .9f), gapFrames = 0, lateFrames = 3)

    /** One-frame [taps] (fractions of the strip's width), [gapFrames] apart; each pick is answered [lateFrames] later. */
    private fun assertCentred(taps: List<Float>, gapFrames: Int, lateFrames: Int) = runComposeUiTest {
        var selected by mutableStateOf("p8")
        val answers = mutableListOf<Pair<Int, String>>()
        var frame = 0
        fun step() {
            mainClock.advanceTimeByFrame()
            frame++
            runOnUiThread {
                while (answers.isNotEmpty() && answers.first().first <= frame) selected = answers.removeAt(0).second
            }
        }
        setContent {
            KitTestHost(KitTheme.DarkTouch, DpSize(390.dp, 200.dp)) {
                EditorPhoneFilmstripScaffold(
                    items = (0..19).map { "p$it" },
                    keyOf = { it },
                    selectedKey = selected,
                    canSelect = { true },
                    onItemSelected = { answers += frame + lateFrames to it },
                    testTag = "strip",
                ) { item, _, _, onClick ->
                    // As wide as a real cell: the strip's end padding is worked out from it.
                    Box(Modifier.size(EwmTheme.size.thumbTouch + EwmTheme.space.space4 * 2).testTag("cell-$item").clickable(onClick = onClick))
                }
            }
        }
        waitForIdle()
        assertEquals(0f, offCentre("p8"), 1.5f, "before the taps")
        mainClock.autoAdvance = false
        taps.forEach { x ->
            onNodeWithTag("strip").performTouchInput { down(Offset(width * x, height / 2f)) }
            step()
            onNodeWithTag("strip").performTouchInput { up() }
            repeat(gapFrames) { step() }
        }
        repeat(180) { step() }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(0f, offCentre(selected), 1.5f, "$selected after the taps")
    }

    private fun ComposeUiTest.offCentre(key: String): Float =
        onNodeWithTag("cell-$key").fetchSemanticsNode().boundsInRoot.center.x -
            onNodeWithTag("strip").fetchSemanticsNode().boundsInRoot.center.x
}
