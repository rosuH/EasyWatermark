@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import kotlin.math.abs
import kotlin.test.assertTrue

// Guide 05 / ADR-0044-D2: under Reduced (and Off) nothing travels or scales; only fades remain.
// Bounds in root include every layer translation and scale above a node, never its opacity, so a
// node whose bounds are the same on every frame of a transition has not moved or grown.

/**
 * Pauses the clock, runs [change], then for [frames] frames records the bounds in root of the first
 * node tagged with each of [tags] (unmerged tree, any root: popups and dialogs too). A tag with no
 * node on a frame records nothing for that frame. The clock runs on its own again afterwards.
 */
fun ComposeUiTest.recordBoundsDuring(
    tags: List<String>,
    frames: Int = 40,
    change: () -> Unit,
): Map<String, List<Rect>> {
    waitForIdle()
    mainClock.autoAdvance = false
    try {
        runOnUiThread(change)
        val samples = tags.associateWith { mutableListOf<Rect>() }
        repeat(frames) {
            mainClock.advanceTimeByFrame()
            tags.forEach { tag ->
                onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let {
                    samples.getValue(tag) += it.boundsInRoot
                }
            }
        }
        return samples
    } finally {
        mainClock.autoAdvance = true
    }
}

/**
 * The transition [change] starts moves and scales none of the nodes tagged [tags]: each appears in
 * the place and size it keeps (fades are allowed). Every tag must be seen on at least one frame.
 */
fun ComposeUiTest.assertNoTravel(vararg tags: String, frames: Int = 40, change: () -> Unit) {
    val samples = recordBoundsDuring(tags.toList(), frames, change)
    waitForIdle()
    tags.forEach { tag ->
        val seen = samples.getValue(tag)
        assertTrue(seen.isNotEmpty(), "$tag was never on screen during the transition")
        val settled = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        val reference = settled ?: seen.first()
        seen.forEachIndexed { frame, rect ->
            assertTrue(
                rect.near(reference),
                "$tag moved or scaled on frame ${frame + 1}: $rect, rests at $reference",
            )
        }
    }
}

/**
 * The opposite check, for the Full level: at least one frame of [change] shows [tag] away from its
 * resting place or size. Proves a [assertNoTravel] case can see travel at all.
 */
fun ComposeUiTest.assertTravels(tag: String, frames: Int = 40, change: () -> Unit) {
    val samples = recordBoundsDuring(listOf(tag), frames, change)
    waitForIdle()
    val seen = samples.getValue(tag)
    assertTrue(seen.isNotEmpty(), "$tag was never on screen during the transition")
    val reference = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        ?: seen.first()
    assertTrue(seen.any { !it.near(reference) }, "$tag never left its resting place: $reference")
}

private fun Rect.near(other: Rect, tolerance: Float = 0.5f): Boolean =
    abs(left - other.left) <= tolerance && abs(top - other.top) <= tolerance &&
        abs(right - other.right) <= tolerance && abs(bottom - other.bottom) <= tolerance
