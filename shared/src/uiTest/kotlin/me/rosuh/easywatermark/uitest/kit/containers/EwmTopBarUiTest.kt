package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarFile
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmTopBarUiTest {

    @Composable
    private fun Square(tag: String, size: Dp = 40.dp, onClick: () -> Unit = {}) {
        Box(Modifier.testTag(tag).clickable(onClick = onClick).size(size))
    }

    @Composable
    private fun Labelled(tag: String, text: String) {
        Box(Modifier.testTag(tag).height(40.dp)) { EwmText(text, maxLines = 1, softWrap = false) }
    }

    @Test
    fun everyVariant_renders_atItsBarHeight_inEveryTheme() {
        var backs = 0
        runKitTestInEveryTheme(content = {
            Box(Modifier.width(400.dp)) {
                EwmTopBar(
                    EwmTopBarVariant.Editor,
                    modifier = Modifier.testTag("bar"),
                    navigation = { Square("back") { backs++ } },
                    action = { Square("add") },
                    primaryAction = { Square("export") },
                )
            }
        }) { theme ->
            onNodeWithTag("back").assertClickFires { backs }
            onNodeWithTag("bar").assertHeightIsEqualTo(if (theme.density == EwmDensity.Pointer) 48.dp else 52.dp)
        }
        listOf(EwmTopBarVariant.Typing, EwmTopBarVariant.Toolbar, EwmTopBarVariant.Page).forEach { variant ->
            runKitTestInEveryTheme(content = {
                Box(Modifier.width(400.dp)) {
                    EwmTopBar(
                        variant,
                        modifier = Modifier.testTag("bar"),
                        title = "Title",
                        file = EwmTopBarFile("photo", ".jpg", 1067, 1600),
                        navigation = { Square("back") },
                        primaryAction = { Square("done") },
                    )
                }
            }) { theme ->
                val expected = if (variant == EwmTopBarVariant.Toolbar || theme.density == EwmDensity.Pointer) 48.dp else 52.dp
                onNodeWithTag("bar").assertHeightIsEqualTo(expected)
                onNodeWithTag("done").assertIsDisplayed()
            }
        }
    }

    @Test
    fun title_isAHeading() = runKitTest(content = {
        Box(Modifier.width(400.dp)) { EwmTopBar(EwmTopBarVariant.Page, title = "About", navigation = { Square("back") }) }
    }) {
        onNodeWithText("About").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun typing_centresTheTitle_andWrapsALongOne() = runKitTest(content = {
        Box(Modifier.width(320.dp)) {
            EwmTopBar(
                EwmTopBarVariant.Typing,
                modifier = Modifier.testTag("bar"),
                title = "A rather long title that cannot fit on one line here",
                navigation = { Square("cancel", 60.dp) },
                primaryAction = { Square("done", 40.dp) },
            )
        }
    }) {
        val bar = onNodeWithTag("bar").getBoundsInRoot()
        val title = onNodeWithText("A rather long title that cannot fit on one line here").getBoundsInRoot()
        val barCentre = (bar.left + bar.right) / 2
        val titleCentre = (title.left + title.right) / 2
        assertTrue((barCentre - titleCentre).value in -1f..1f, "title centred: $titleCentre vs $barCentre")
        assertTrue(bar.bottom - bar.top > 52.dp, "a wrapped title grows the bar")
    }

    @Test
    fun toolbar_givesWay_inOrder() {
        val file = EwmTopBarFile("a-long-file-name-for-the-toolbar", ".jpg", 1067, 1600)
        @Composable
        fun Toolbar(width: Dp) = Box(Modifier.width(width)) {
            EwmTopBar(
                EwmTopBarVariant.Toolbar,
                file = file,
                navigation = { Square("back", 32.dp) },
                action = { iconOnly ->
                    if (iconOnly) Square("add-icon", 32.dp) else Labelled("add-full", "Add photos and more")
                },
                primaryAction = { Square("export", 96.dp) },
            )
        }
        runKitTest(KitTheme.DarkPointer, size = DpSize(1000.dp, 200.dp), content = { Toolbar(900.dp) }) {
            onNodeWithTag("add-full").assertIsDisplayed()
            onNodeWithTag("add-icon").assertIsNotDisplayed()
            onNodeWithText("1067 × 1600").assertIsDisplayed()
        }
        runKitTest(KitTheme.DarkPointer, content = { Toolbar(360.dp) }) {
            onNodeWithTag("add-icon").assertIsDisplayed()
            onNodeWithTag("add-full").assertIsNotDisplayed()
            onNodeWithText(".jpg").assertIsDisplayed()
            onNodeWithTag("export").assertIsDisplayed()
        }
        runKitTest(KitTheme.DarkPointer, content = { Toolbar(240.dp) }) {
            onNodeWithTag("add-icon").assertIsDisplayed()
            onNodeWithText("1067 × 1600").assertIsNotDisplayed()
            onNodeWithText(".jpg").assertIsDisplayed()
        }
    }

    @Test
    fun editorCounter_dropsTheCountFirst() {
        @Composable
        fun Bar(width: Dp) = Box(Modifier.width(width)) {
            EwmTopBar(
                EwmTopBarVariant.Editor,
                navigation = { Square("back") },
                counter = { showCount -> if (showCount) Square("count-full", 136.dp) else Square("count-compact", 80.dp) },
                action = { Square("add") },
                primaryAction = { iconOnly -> if (iconOnly) Square("export-icon") else Square("export-full", 120.dp) },
            )
        }
        runKitTest(content = { Bar(480.dp) }) {
            onNodeWithTag("count-full").assertIsDisplayed()
            onNodeWithTag("export-full").assertIsDisplayed()
        }
        runKitTest(content = { Bar(380.dp) }) {
            onNodeWithTag("count-compact").assertIsDisplayed()
            onNodeWithTag("export-full").assertIsDisplayed()
        }
        runKitTest(content = { Bar(300.dp) }) {
            onNodeWithTag("count-compact").assertIsDisplayed()
            onNodeWithTag("export-icon").assertIsDisplayed()
        }
    }

    @Test
    fun rtl_mirrorsTheBar_butKeepsTheFileNameLeftToRight() = runKitTest(
        KitTheme.DarkPointer,
        layoutDirection = LayoutDirection.Rtl,
        content = {
            Box(Modifier.width(600.dp)) {
                EwmTopBar(
                    EwmTopBarVariant.Toolbar,
                    file = EwmTopBarFile("photo", ".jpg", 10, 20),
                    navigation = { Square("back", 32.dp) },
                    primaryAction = { Square("export", 64.dp) },
                )
            }
        },
    ) {
        val back = onNodeWithTag("back").getBoundsInRoot()
        val export = onNodeWithTag("export").getBoundsInRoot()
        assertTrue(back.left > export.left, "back sits at the start (right) in RTL")
        val stem = onNodeWithText("photo").getBoundsInRoot()
        val ext = onNodeWithText(".jpg").getBoundsInRoot()
        assertTrue(stem.left < ext.left, "stem stays left of the extension")
    }

    /** UI refresh 5-0: a toolbar can hold a title (AboutDesktop's merged title bar: back + 「关于」), after the back button. */
    @Test
    fun toolbar_holdsATitleAfterTheBackButton() = runKitTest(
        KitTheme.DarkPointer,
        content = {
            Box(Modifier.width(600.dp)) {
                EwmTopBar(
                    EwmTopBarVariant.Toolbar,
                    modifier = Modifier.testTag("bar"),
                    title = "About",
                    startInset = 76.dp,
                    navigation = { Square("back", 32.dp) },
                )
            }
        },
    ) {
        onNodeWithTag("bar").assertHeightIsEqualTo(48.dp)
        val back = onNodeWithTag("back").getBoundsInRoot()
        val title = onNodeWithText("About").assertIsDisplayed().getBoundsInRoot()
        assertTrue(back.left >= 76.dp, "the toolbar leaves the traffic lights' inset")
        assertTrue(title.left >= back.right, "the title follows the back button")
    }
}
