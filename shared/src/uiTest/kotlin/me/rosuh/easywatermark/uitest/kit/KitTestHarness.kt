@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.foundation.LocalEwmContentColor
import me.rosuh.easywatermark.ui.theme.EwmColors
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmLightColors
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy

/**
 * The four theme combinations every kit component must work in: colour set × input density.
 * Component tests loop over [entries] (or use [runKitTestInEveryTheme]).
 */
enum class KitTheme(val colors: EwmColors, val density: EwmDensity) {
    DarkTouch(EwmDarkColors, EwmDensity.Touch),
    DarkPointer(EwmDarkColors, EwmDensity.Pointer),
    LightTouch(EwmLightColors, EwmDensity.Touch),
    LightPointer(EwmLightColors, EwmDensity.Pointer),
}

/** The fixed box a component is tested in: room for an anchored popup or a row of variants. */
val KitTestSize = DpSize(480.dp, 480.dp)

/**
 * Runs [block] with [content] composed under [EwmTheme] in [theme], inside a [size] box on the
 * colour set's `surface`, content colour `ink`, centred. [motion] defaults to Full; pass
 * [MotionPolicy.Off] to make every transition instant.
 */
fun runKitTest(
    theme: KitTheme = KitTheme.DarkTouch,
    size: DpSize = KitTestSize,
    motion: MotionPolicy = MotionPolicy.Full,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    content: @Composable () -> Unit,
    block: ComposeUiTest.() -> Unit = {},
) = runComposeUiTest {
    setContent { KitTestHost(theme, size, motion, layoutDirection, content) }
    block()
}

/** [runKitTest] once per [KitTheme]: a fresh composition each time, [block] told which theme it runs in. */
fun runKitTestInEveryTheme(
    size: DpSize = KitTestSize,
    motion: MotionPolicy = MotionPolicy.Full,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    content: @Composable (KitTheme) -> Unit,
    block: ComposeUiTest.(KitTheme) -> Unit = {},
) {
    KitTheme.entries.forEach { theme ->
        runKitTest(theme, size, motion, layoutDirection, content = { content(theme) }) { block(theme) }
    }
}

/** The host [runKitTest] composes; usable directly inside a test's own `setContent`. */
@Composable
fun KitTestHost(
    theme: KitTheme,
    size: DpSize = KitTestSize,
    motion: MotionPolicy = MotionPolicy.Full,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    content: @Composable () -> Unit,
) {
    EwmTheme(colors = theme.colors, density = theme.density) {
        ProvideMotionPolicy(motion) {
            CompositionLocalProvider(
                LocalLayoutDirection provides layoutDirection,
                LocalEwmContentColor provides EwmTheme.colors.ink,
            ) {
                Box(
                    Modifier.size(size).background(EwmTheme.colors.surface),
                    contentAlignment = Alignment.Center,
                ) { content() }
            }
        }
    }
}

// region Assertions

/**
 * The node is at least [density]'s `target` in both dimensions (guide 10). Measured on the
 * semantics node's own bounds, not the platform's touch expansion (which adds 48 dp for touch
 * input on its own and never applies to a mouse), so it checks the control's real hit area.
 */
fun SemanticsNodeInteraction.assertMinimumTarget(density: EwmDensity): SemanticsNodeInteraction {
    val node = fetchSemanticsNode()
    val min = with(node.layoutInfo.density) { density.target.toPx() }
    // Half a pixel of rounding slack.
    assertTrue(
        node.size.width >= min - 0.5f && node.size.height >= min - 0.5f,
        "hit area ${node.size.width} x ${node.size.height} px is under the $density target ${density.target} ($min px)",
    )
    return this
}

/** The node exposes [role]. */
fun SemanticsNodeInteraction.assertRole(role: Role): SemanticsNodeInteraction =
    assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, role))

/** Enabled: a click on the node fires its callback exactly once ([count] reads the callback's counter). */
fun SemanticsNodeInteraction.assertClickFires(count: () -> Int): SemanticsNodeInteraction {
    assertIsEnabled()
    val before = count()
    performClick()
    assertEquals(before + 1, count(), "click on an enabled control must fire its callback once")
    return this
}

/** Disabled: the node reads as not enabled and a click does not fire the callback. */
fun SemanticsNodeInteraction.assertClickIgnored(count: () -> Int): SemanticsNodeInteraction {
    assertIsNotEnabled()
    val before = count()
    performClick()
    assertEquals(before, count(), "click on a disabled control must not fire its callback")
    return this
}

// endregion
