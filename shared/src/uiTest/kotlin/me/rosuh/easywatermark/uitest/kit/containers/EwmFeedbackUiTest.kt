package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmBusyMark
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.containers.EwmLinearProgress
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

/** EmptyState and Progress. */
@OptIn(ExperimentalTestApi::class)
class EwmFeedbackUiTest {

    @Test
    fun emptyState_showsItsSentence_andItsOneAction_inEveryTheme() {
        var adds = 0
        runKitTestInEveryTheme(content = {
            EwmEmptyState("No templates yet", icon = EwmIcons.TemplateList) {
                Box(Modifier.testTag("add").size(80.dp, 32.dp).clickable { adds++ })
            }
        }) {
            onNodeWithText("No templates yet").assertIsDisplayed()
            onNodeWithTag("add").assertClickFires { adds }
        }
    }

    @Test
    fun emptyState_announcesPolitely_whenAsked() = runKitTest(content = {
        EwmEmptyState("No matching fonts", icon = EwmIcons.Search, announce = true)
    }) {
        onNodeWithText("No matching fonts").assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    /** A list that failed to load tints its glyph `danger`; every other empty state keeps `ink-2`. */
    @Test
    fun emptyState_iconTakesTheGivenTint() {
        listOf(EwmDarkColors.danger to true, Color.Unspecified to false).forEach { (tint, red) ->
            runKitTest(motion = MotionPolicy.Off, content = {
                // 3 px per dp: glyph strokes wide enough to show the full colour.
                CompositionLocalProvider(LocalDensity provides Density(3f)) {
                    EwmEmptyState("x", Modifier.testTag("empty"), icon = EwmIcons.Failure, iconTint = tint)
                }
            }) {
                waitForIdle()
                val map = onNodeWithTag("empty").captureToImage().toPixelMap()
                val found = (0 until map.height).any { y -> (0 until map.width).any { x -> map[x, y] == EwmDarkColors.danger } }
                assertEquals(red, found, "danger pixels with tint $tint")
            }
        }
    }

    @Test
    fun determinate_exposesItsValue_andState_inEveryTheme() {
        runKitTestInEveryTheme(motion = MotionPolicy.Off, content = {
            Box(Modifier.width(320.dp)) {
                EwmLinearProgress({ 2 / 3f }, Modifier.testTag("bar"), valueText = "2 / 3", contentDescription = "Export progress")
            }
        }) {
            onNodeWithTag("bar")
                .assertRangeInfoEquals(ProgressBarRangeInfo(2 / 3f, 0f..1f))
                .assertContentDescriptionEquals("Export progress")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 / 3"))
        }
    }

    @Test
    fun indeterminate_andBusyMark_areIndeterminate_withTheirSentence() {
        listOf(MotionPolicy.Off, MotionPolicy.Reduced).forEach { motion ->
            runKitTestInEveryTheme(motion = motion, content = {
                Box(Modifier.width(320.dp)) {
                    androidx.compose.foundation.layout.Column {
                        EwmLinearProgress(null, Modifier.testTag("bar"), contentDescription = "Loading system fonts…")
                        EwmBusyMark("Importing fonts…", Modifier.testTag("busy"))
                        EwmBusyMark("Loading font…", Modifier.testTag("mark"), showLabel = false)
                    }
                }
            }) {
                onNodeWithTag("bar").assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
                onNodeWithTag("busy")
                    .assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
                    .assertContentDescriptionEquals("Importing fonts…")
                onNodeWithTag("mark").assertContentDescriptionEquals("Loading font…")
            }
        }
    }
}
