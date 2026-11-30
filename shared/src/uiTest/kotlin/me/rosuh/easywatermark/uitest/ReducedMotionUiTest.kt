package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import me.rosuh.easywatermark.ui.ColdLaunchReveal
import me.rosuh.easywatermark.ui.ProductShellHost
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.about.OpenSourceOverlayHost
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmDock
import me.rosuh.easywatermark.ui.kit.containers.EwmDockState
import me.rosuh.easywatermark.ui.kit.containers.EwmInspector
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorPage
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorSection
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.overlays.EwmPopover
import me.rosuh.easywatermark.ui.kit.overlays.EwmSheet
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertNoTravel
import me.rosuh.easywatermark.uitest.kit.assertTravels
import me.rosuh.easywatermark.uitest.kit.runKitTest

/**
 * Reduced motion (guide 05 "三档", ADR-0044-D2): every slide, rise and scale becomes a fade. Each
 * case renders the real component or shell under [MotionPolicy.Reduced], starts its transition and
 * checks with [assertNoTravel] that no frame moves or scales what comes in (or goes); the Full
 * counterparts prove the same checks see travel when it is there.
 */
@OptIn(ExperimentalTestApi::class)
class ReducedMotionUiTest {

    private val tools = listOf(
        EwmToolTab("content", "Content", EwmIcons.ContentText),
        EwmToolTab("adjust", "Adjust", EwmIcons.Adjust),
        EwmToolTab("tile", "Tile", EwmIcons.Tile),
    )
    private val sections = tools.map { EwmInspectorSection(it.value, it.label, it.icon) }

    @Test
    fun dockExpand_jumps_andTheLibraryOnlyFades() {
        var state by mutableStateOf<EwmDockState>(EwmDockState.Rest)
        runKitTest(size = DpSize(480.dp, 900.dp), motion = MotionPolicy.Reduced, content = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                EwmDock(
                    tools,
                    "content",
                    {},
                    panel = { EwmText("panel") },
                    modifier = Modifier.width(390.dp).testTag("dock"),
                    state = state,
                    windowHeight = 800.dp,
                    libraryTitle = "Stickers",
                    library = { Box(Modifier.testTag("library").fillMaxSize()) },
                )
            }
        }) {
            assertNoTravel("dock", "library") { state = EwmDockState.Expanded }
            assertNoTravel("dock") { state = EwmDockState.Rest }
        }
    }

    @Test
    fun dockExpand_travelsUnderFull() {
        var state by mutableStateOf<EwmDockState>(EwmDockState.Rest)
        runKitTest(size = DpSize(480.dp, 900.dp), motion = MotionPolicy.Full, content = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                EwmDock(
                    tools,
                    "content",
                    {},
                    panel = { EwmText("panel") },
                    modifier = Modifier.width(390.dp).testTag("dock"),
                    state = state,
                    windowHeight = 800.dp,
                    libraryTitle = "Stickers",
                    library = { Box(Modifier.fillMaxSize()) },
                )
            }
        }) {
            assertTravels("dock") { state = EwmDockState.Expanded }
        }
    }

    @Test
    fun inspectorDrillIn_andBack_onlyFade() {
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
            var page by mutableStateOf<String?>(null)
            runKitTest(
                KitTheme.DarkPointer,
                size = DpSize(400.dp, 600.dp),
                motion = MotionPolicy.Reduced,
                layoutDirection = direction,
                content = {
                    EwmInspector(sections, pageKey = page, page = {
                        EwmInspectorPage("Export", Modifier.testTag("page")) { EwmText("export list") }
                    }) { key -> EwmText("rows of $key", Modifier.testTag("rows-$key")) }
                },
            ) {
                assertNoTravel("page") { page = "export" }
                assertNoTravel("rows-adjust") { page = null }
            }
        }
    }

    @Test
    fun sheet_fadesInPlace() {
        var open by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Reduced, content = { SheetUnderTest(open) { open = false } }) {
            assertNoTravel("sheet-body") { open = true }
            assertNoTravel("sheet-body") { open = false }
        }
    }

    @Test
    fun sheet_slidesUnderFull() {
        var open by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Full, content = { SheetUnderTest(open) { open = false } }) {
            assertTravels("sheet-body") { open = true }
        }
    }

    @Test
    fun popover_fadesWithoutGrowing() {
        var open by mutableStateOf(false)
        runKitTest(KitTheme.DarkPointer, motion = MotionPolicy.Reduced, content = {
            Box {
                Box(Modifier.width(300.dp).testTag("trigger")) { EwmText("Font") }
                EwmPopover(expanded = open, onDismissRequest = { open = false }, contentDescription = "Fonts") {
                    EwmText("Inter", Modifier.testTag("popover-body"))
                }
            }
        }) {
            assertNoTravel("popover-body") { open = true }
        }
    }

    @Test
    fun routeChange_andAboutOverlay_onlyFade() {
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
            var route by mutableStateOf(ProductShellNav.Route.Launch)
            var aboutReturn by mutableStateOf(ProductShellNav.Route.Launch)
            var licences by mutableStateOf(false)
            runKitTest(
                motion = MotionPolicy.Reduced,
                layoutDirection = direction,
                content = { ShellUnderTest(route, aboutReturn, licences) },
            ) {
                assertNoTravel("page-Launch", "page-Editor") { route = ProductShellNav.Route.Editor }
                // A covered page leaves the semantics tree at once, so only the arriving page is seen.
                assertNoTravel("page-About") {
                    aboutReturn = ProductShellNav.Route.Editor
                    route = ProductShellNav.Route.About
                }
                assertNoTravel("openSourceContentMaxWidth") { licences = true }
                assertNoTravel("page-About", "openSourceContentMaxWidth") { licences = false }
                assertNoTravel("page-Editor", "page-About") { route = ProductShellNav.Route.Editor }
                assertNoTravel("page-Editor", "page-Launch") { route = ProductShellNav.Route.Launch }
            }
        }
    }

    @Test
    fun routeChange_travelsUnderFull() {
        var route by mutableStateOf(ProductShellNav.Route.Launch)
        runKitTest(motion = MotionPolicy.Full, content = { ShellUnderTest(route, ProductShellNav.Route.Launch, false) }) {
            assertTravels("page-Editor") { route = ProductShellNav.Route.Editor }
            assertTravels("page-About") { route = ProductShellNav.Route.About }
        }
    }

    @Test
    fun coldLaunchReveal_isAFadeAlone() {
        var shown by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Reduced, content = {
            if (shown) ShellUnderTest(ProductShellNav.Route.Launch, ProductShellNav.Route.Launch, false, reveal = true)
        }) {
            ColdLaunchReveal.resetForTests()
            assertNoTravel("page-Launch") { shown = true }
        }
    }

    @Test
    fun coldLaunchReveal_growsUnderFull() {
        var shown by mutableStateOf(false)
        runKitTest(motion = MotionPolicy.Full, content = {
            if (shown) ShellUnderTest(ProductShellNav.Route.Launch, ProductShellNav.Route.Launch, false, reveal = true)
        }) {
            ColdLaunchReveal.resetForTests()
            assertTravels("page-Launch") { shown = true }
        }
    }

    @Composable
    private fun SheetUnderTest(open: Boolean, onDismiss: () -> Unit) {
        EwmSheet(visible = open, onDismissRequest = onDismiss, title = "Export") {
            EwmText("Format", Modifier.testTag("sheet-body"))
        }
    }

    @Composable
    private fun ShellUnderTest(
        route: ProductShellNav.Route,
        aboutReturn: ProductShellNav.Route,
        licences: Boolean,
        reveal: Boolean = false,
    ) {
        Box(Modifier.fillMaxSize()) {
            ProductShellHost(
                route = route,
                aboutReturn = aboutReturn,
                playProcessFirstReveal = reveal,
                openSourceOpen = licences,
            ) { page ->
                Box(Modifier.fillMaxSize().testTag("page-${page.name}"))
            }
            OpenSourceOverlayHost(visible = licences, onBack = {}, onOpenLink = {})
        }
    }
}
