package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_credit_designer
import me.rosuh.easywatermark.shared.generated.resources.about_credit_developer
import me.rosuh.easywatermark.shared.generated.resources.about_show_bounds
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.about_title_credits
import me.rosuh.easywatermark.shared.generated.resources.about_title_feed_back
import me.rosuh.easywatermark.shared.generated.resources.about_title_info
import me.rosuh.easywatermark.shared.generated.resources.about_title_open_source
import me.rosuh.easywatermark.shared.generated.resources.about_title_privacy
import me.rosuh.easywatermark.shared.generated.resources.about_title_rating
import me.rosuh.easywatermark.shared.generated.resources.about_title_settings
import me.rosuh.easywatermark.shared.generated.resources.about_title_update_log
import me.rosuh.easywatermark.shared.generated.resources.about_title_version
import me.rosuh.easywatermark.shared.generated.resources.cd_back
import me.rosuh.easywatermark.ui.LocalAboutBackArmed
import me.rosuh.easywatermark.ui.about.AboutLinks
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.about.EwmOpenSourceLibraries
import me.rosuh.easywatermark.ui.about.OpenSourceScreen
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * About and Open source licences on the kit (design system v21 About / AboutDesktop / Licenses;
 * ADR-0046-D1, D2, D3, D5 Desktop rows): the four groups, where each row goes, which switches show
 * per platform, the one privacy row, the display-only version, and the licence list.
 */
@OptIn(ExperimentalTestApi::class)
class AboutPageUiTest {

    private class Calls {
        var links = mutableListOf<String>()
        var openSource = 0
        var back = 0
    }

    @Composable
    private fun Page(
        calls: Calls,
        density: EwmDensity = EwmDensity.Touch,
        widthDp: Int = 390,
        followWallpaper: Boolean? = false,
        preferInAppGallery: Boolean? = false,
        showBounds: Boolean = false,
        onToggleBounds: (Boolean) -> Unit = {},
    ) {
        ProvideMotionPolicy(MotionPolicy.Off) {
            AppTheme(density = density, systemIsDark = false) {
                Box(Modifier.size(widthDp.dp, 1400.dp)) {
                    AboutScreen(
                        version = "3.1.0",
                        rateUrl = "test://rate",
                        showBounds = showBounds,
                        onToggleBounds = onToggleBounds,
                        onOpenSource = { calls.openSource++ },
                        onOpenLink = { calls.links += it },
                        onBack = { calls.back++ },
                        followWallpaper = followWallpaper,
                        preferInAppGallery = preferInAppGallery,
                    )
                }
            }
        }
    }

    @Test
    fun fourGroups_inOrder_underThePageTitle() = runComposeUiTest {
        setContent { Page(Calls()) }
        val titles = listOf(
            Res.string.about_title_info,
            Res.string.about_title_settings,
            Res.string.about_title_about,
            Res.string.about_title_credits,
        ).map(::text)
        val tops = titles.map { title ->
            // "About" is both the page title and the third group: take the lower one.
            onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().maxOf { it.boundsInRoot.top }
        }
        assertEquals(tops.sorted(), tops, "groups in the order information, settings, about, credits")
        onAllNodesWithText(text(Res.string.about_title_about), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun versionRow_onlyShowsTheNumber() = runComposeUiTest {
        setContent { Page(Calls()) }
        onNodeWithText("3.1.0", useUnmergedTree = true).assertExists()
        onAllNodes(hasText(text(Res.string.about_title_version)) and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun everyRow_goesWhereThePageSays() = runComposeUiTest {
        val calls = Calls()
        setContent { Page(calls) }
        fun tap(resource: StringResource) {
            onNodeWithText(text(resource), useUnmergedTree = true).performScrollTo().performClick()
        }
        tap(Res.string.about_title_rating)
        tap(Res.string.about_title_feed_back)
        tap(Res.string.about_title_update_log)
        tap(Res.string.about_title_privacy)
        tap(Res.string.about_credit_developer)
        tap(Res.string.about_credit_designer)
        waitForIdle()
        assertEquals(
            listOf(
                "test://rate",
                AboutLinks.ISSUES,
                AboutLinks.RELEASES,
                AboutLinks.privacyPolicy(Locale.current.language),
                AboutLinks.DEVELOPER,
                AboutLinks.DESIGNER,
            ),
            calls.links,
        )
        onNodeWithTag("aboutOpenSourceRow", useUnmergedTree = true).performScrollTo().performClick()
        onNodeWithTag("aboutBack", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(1, calls.openSource)
        assertEquals(1, calls.back)
        // Names are values, not translated: one row each, title and name.
        onNodeWithText("rosu", useUnmergedTree = true).assertExists()
        onNodeWithText("tovi", useUnmergedTree = true).assertExists()
    }

    @Test
    fun onePrivacyRow_inTheUiLanguage() = runComposeUiTest {
        setContent { Page(Calls()) }
        onAllNodesWithText(text(Res.string.about_title_privacy), useUnmergedTree = true).assertCountEquals(1)
        onAllNodesWithText("Privacy Statement", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(AboutLinks.PRIVACY_ZH, AboutLinks.privacyPolicy("zh"))
        assertEquals(AboutLinks.PRIVACY_EN, AboutLinks.privacyPolicy("en"))
        assertEquals(AboutLinks.PRIVACY_EN, AboutLinks.privacyPolicy("de"))
    }

    @Test
    fun switchRows_showPerPlatform_andToggleAsOneSwitch() = runComposeUiTest {
        var platform by mutableStateOf(true)
        var bounds by mutableStateOf(false)
        setContent {
            Page(
                Calls(),
                followWallpaper = if (platform) false else null,
                preferInAppGallery = if (platform) false else null,
                showBounds = bounds,
                onToggleBounds = { bounds = it },
            )
        }
        onAllNodesWithTag("aboutSwitchRow", useUnmergedTree = true).assertCountEquals(3)
        platform = false // iOS / Desktop: show bounds only
        waitForIdle()
        onAllNodesWithTag("aboutSwitchRow", useUnmergedTree = true).assertCountEquals(1)
        val row = onNodeWithTag("aboutSwitchRow", useUnmergedTree = true)
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        row.assertIsOff()
        onNodeWithText(text(Res.string.about_show_bounds), useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue(bounds)
        row.assertIsOn()
    }

    @Test
    fun disarmedBack_doesNothing() = runComposeUiTest {
        val calls = Calls()
        setContent {
            CompositionLocalProvider(LocalAboutBackArmed provides false) { Page(calls) }
        }
        // Inert and out of the accessibility tree: no name, no click action, a tap does nothing.
        onAllNodesWithContentDescription(text(Res.string.cd_back)).assertCountEquals(0)
        onNodeWithTag("aboutBack", useUnmergedTree = true).performTouchInput { click() }
        waitForIdle()
        assertEquals(0, calls.back)
    }

    @Test
    fun pointer_pageIsCappedAndCentred() = runComposeUiTest {
        setContent { Page(Calls(), density = EwmDensity.Pointer, widthDp = 1000) }
        val column = onNodeWithTag("aboutLargeLayout", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(EwmTheme.size.pageMax.value, column.width / density.density, 0.5f)
        assertEquals(1000f / 2f, (column.left + column.right) / 2f / density.density, 0.5f)
        onNodeWithTag("aboutBack", useUnmergedTree = true).assertExists()
    }

    @Test
    fun compact_columnFillsTheWidth() = runComposeUiTest {
        setContent { Page(Calls()) }
        onNodeWithTag("aboutCompactLayout", useUnmergedTree = true).assertExists()
    }

    @Test
    fun licences_sortedNamesAndLicences_rowsOpenTheirPage() = runComposeUiTest {
        val links = mutableListOf<String>()
        setContent {
            ProvideMotionPolicy(MotionPolicy.Off) {
                AppTheme(systemIsDark = true) {
                    Box(Modifier.size(320.dp, 640.dp)) {
                        OpenSourceScreen(onBack = {}, onOpenLink = { links += it })
                    }
                }
            }
        }
        val names = EwmOpenSourceLibraries.map { it.name }
        assertEquals(names.sortedBy { it.lowercase() }, names)
        assertTrue("Geist Mono" in names, "Geist Mono (SIL OFL) is listed")
        assertFalse("Phosphor Icons" in names, "no Phosphor art ships (the icon set is the design system's own)")
        val tops = names.map { onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)
        onNodeWithText("SIL OFL 1.1", useUnmergedTree = true).assertExists()
        onNodeWithText(text(Res.string.about_title_open_source), useUnmergedTree = true).assertExists()
        onNodeWithText("Geist Mono", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(listOf("https://github.com/vercel/geist-font"), links)
        onNodeWithTag("openSourceBack", useUnmergedTree = true).assertExists()
        onNodeWithTag("openSourceContentMaxWidth", useUnmergedTree = true).assertExists()
    }

    @Test
    fun touch_topBarIsBarTouchHigh_pointerBarPointer() = runComposeUiTest {
        var pointer by mutableStateOf(false)
        setContent { Page(Calls(), density = if (pointer) EwmDensity.Pointer else EwmDensity.Touch) }
        // The back button sits centred in the bar (no top inset here), so twice its centre is the bar's height.
        fun barHeight(): Float {
            val back = onNodeWithTag("aboutBack", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            return (back.top + back.bottom) / density.density
        }
        assertEquals(EwmTheme.size.barTouch.value, barHeight(), 1f)
        pointer = true
        waitForIdle()
        assertEquals(EwmTheme.size.barPointer.value, barHeight(), 1f)
    }

    private fun text(resource: StringResource): String = runBlocking { getString(resource) }
}
