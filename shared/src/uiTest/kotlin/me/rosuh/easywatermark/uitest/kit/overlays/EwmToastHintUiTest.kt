package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.kit.overlays.EwmHintVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmToast
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastState
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle

@OptIn(ExperimentalTestApi::class)
class EwmToastHintUiTest {

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test
    fun toast_everyKind_politeLiveRegion_controlHeight_inEveryTheme() = runKitTestInEveryTheme(
        motion = MotionPolicy.Off,
        content = {
            Column {
                EwmToast("Copied", Modifier.testTag("neutral"))
                EwmToast("Saved as a.jpg", Modifier.testTag("success"), kind = EwmToastKind.Success)
                EwmToast("Could not open this image. Try another.", Modifier.testTag("failure"), kind = EwmToastKind.Failure)
            }
        },
    ) { theme ->
        val min = if (theme.density == EwmDensity.Pointer) EwmTheme.size.controlPointer else EwmTheme.size.controlTouch
        listOf("neutral", "success", "failure").forEach { onNodeWithTag(it).assert(polite).assertHeightIsAtLeast(min) }
    }

    @Test
    fun toastHost_showsForDurToast_andANewOneReplacesIt() {
        val state = EwmToastState()
        runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = { EwmToastHost(state) }) {
            mainClock.autoAdvance = false
            runOnIdle { state.show("Copied") }
            mainClock.advanceTimeByFrame()
            onNodeWithText("Copied").assertIsDisplayed()
            mainClock.advanceTimeBy(2000)
            runOnIdle { state.show("Saved", EwmToastKind.Success) }
            mainClock.advanceTimeBy(100)
            onAllNodes(hasText("Copied")).assertCountEquals(0)
            onNodeWithText("Saved").assertIsDisplayed()
            // A fresh dur-toast for the new one: still there after the first one's time is up.
            mainClock.advanceTimeBy(EwmTheme.motion.durToast - 1000L)
            onNodeWithText("Saved").assertIsDisplayed()
            mainClock.advanceTimeBy(1200)
            onAllNodes(hasText("Saved")).assertCountEquals(0)
        }
    }

    @Test
    fun hint_dismiss_isALabelledButtonWithTheFullTarget_inEveryTheme() {
        var dismissed = 0
        runKitTestInEveryTheme(
            motion = MotionPolicy.Off,
            content = {
                Column {
                    EwmHint("Only the basic system families are listed.", icon = EwmIcons.Note, onDismissRequest = { dismissed++ })
                    EwmHint("Low-resolution source · 640 × 480", Modifier.testTag("stage"), variant = EwmHintVariant.Stage, icon = EwmIcons.Warning)
                }
            },
        ) { theme ->
            onNodeWithText("Only the basic system families are listed.").assertIsDisplayed()
            onNodeWithContentDescription("Close")
                .assertRole(Role.Button)
                .assertMinimumTarget(theme.density)
                .assertClickFires { dismissed }
            onNodeWithText("Low-resolution source · 640 × 480").assertIsDisplayed()
        }
    }

    /**
     * The icon's ink is centred on the glyphs drawn on the first line, for one line and for wrapped text.
     * Chinese is measured where the system has a font for it (it falls back from the interface face).
     * Skiko scales fonts linearly: Android's non-linear scale, where half the line height misses, is not covered here.
     */
    @Test
    fun hint_icon_staysCentredOnTheFirstLine_atALargeFontScale() {
        val chinese = FontMgr.default.matchFamilyStyleCharacter(null, FontStyle.NORMAL, arrayOf("zh"), '目'.code) != null
        val off = mutableListOf<String>()
        listOf(1f, 2f, 3f).forEach { fontScale ->
            runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    Column {
                        // `close` is as high above its middle as below it.
                        EwmHint("Photos", Modifier.testTag("one"), icon = EwmIcons.Close)
                        EwmHint("Destination: Photos on this device", Modifier.testTag("wrapped").width(120.dp), icon = EwmIcons.Close)
                        if (chinese) EwmHint("目标：相册", Modifier.testTag("chinese"), icon = EwmIcons.Close)
                    }
                }
            }) {
                val line = 16f * fontScale
                listOfNotNull("one", "wrapped", "chinese".takeIf { chinese }).forEach { tag ->
                    val map = onNodeWithTag(tag).captureToImage().toPixelMap()
                    if (tag == "one") assertEquals(line, map.height.toFloat(), 1f, "one line at $fontScale")
                    if (tag == "wrapped") assertTrue(map.height >= 2 * line - 1f, "wraps at $fontScale")
                    // The middle of the first run of rows with ink between two columns.
                    fun inkMiddle(columns: IntRange): Float {
                        val inked = (0 until map.height).map { y -> columns.any { x -> map[x, y] != KitTheme.DarkTouch.colors.surface } }
                        val top = inked.indexOf(true)
                        val bottom = (top until map.height).firstOrNull { !inked[it] } ?: map.height
                        return (top + bottom) / 2f
                    }
                    val icon = inkMiddle(0 until 16)
                    val glyphs = inkMiddle(20 until map.width)
                    if (abs(glyphs - icon) > 1f) off += "$tag at $fontScale: icon $icon, glyphs $glyphs"
                }
            }
        }
        assertEquals(emptyList(), off, "the icon's middle is the glyphs' middle")
    }

    @Test
    fun hint_hidden_takesNoSpaceAndLeaves() {
        var visible by mutableStateOf(true)
        runKitTest(
            KitTheme.LightPointer,
            motion = MotionPolicy.Off,
            content = { EwmHint("Target: Photos", visible = visible) },
        ) {
            onNodeWithText("Target: Photos").assertIsDisplayed()
            runOnIdle { visible = false }
            onAllNodes(hasText("Target: Photos")).assertCountEquals(0)
        }
    }
}
