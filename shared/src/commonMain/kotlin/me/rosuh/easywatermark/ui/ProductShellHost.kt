package me.rosuh.easywatermark.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.ui.kit.foundation.EwmPageMotion
import me.rosuh.easywatermark.ui.kit.foundation.PopScale
import me.rosuh.easywatermark.ui.kit.foundation.ewmPagePlacement
import me.rosuh.easywatermark.ui.kit.foundation.ewmTween
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalScreenGroundSink
import me.rosuh.easywatermark.ui.theme.ScreenGroundSink
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionAllowsTravel
import me.rosuh.easywatermark.ui.theme.motionDurationMs

/**
 * True while About is on screen **including** its enter/exit, or while
 * Launch↔Editor [AnimatedContent] is running. Decorative mesh must not run
 * Offscreen in those windows (dual-layer hitch).
 */
val LocalShellObscured = staticCompositionLocalOf { false }

/**
 * True while About is the current route and Open Source is closed. About's
 * single `aboutBack` node pops only then, so an exit-animation tap cannot
 * leave Editor for Launch.
 */
internal val LocalAboutBackArmed = staticCompositionLocalOf { true }

/**
 * Shared product-shell navigator for Launch / Editor / About.
 * Platforms keep Activity/window containers only; route transitions live here.
 *
 * Every page moves by the one page transition (ADR-0044-D1, guide 05 "页面之间", [EwmPageMotion]):
 * going forward the arriving page fades in from `space-48` on the end side while the leaving page
 * fades out moving `space-48` towards the start, both `dur-view`; back mirrors it. Launch → Editor,
 * → About and About → Open source licences are forward. Reduced: fades only; Off: instant. No
 * LaunchView springs (ADR-0023).
 *
 * About is an **overlay** on the live Launch/Editor tree (Activity-stack semantics).
 * [AnimatedContent] must not dispose the under screen or About→Launch remounts
 * the Launch logo's Offscreen mesh mid-pop. The under [graphicsLayer] is About-cover
 * only — do not wrap Launch↔Editor in a parent layer. The page under About leaves and comes back
 * by the same rule as a swapped page, without being swapped.
 *
 * @param aboutReturn Screen under About (Launch or Editor). Session
 * [LaunchScreenState.aboutReturnUiState] mapped with [ProductShellNav.routeFromLaunchUi].
 * Each page keeps its own ground (the `stage` its [me.rosuh.easywatermark.ui.theme.EwmScreenTheme]
 * reports) under it, so a move between a dark and a light page never shows a third colour (design
 * system v21, guide 01: no transition colour, the light/dark may jump). When the two pages'
 * grounds differ, the arriving page's ground is opaque from the first frame and travels with it,
 * only its content fades; the leaving page is covered at once (About leaving over a page of the
 * other set disappears at once).
 *
 * @param chromeColor Letterbox fill until the base page has reported its ground. Desktop passes
 * its window background. Null → the theme `stage`.
 * @param playProcessFirstReveal When true (iOS / Desktop), the first Launch in this process
 * fades in. Android passes false so the first frame is opaque (2.x; no splash handshake).
 * @param openSourceOpen When true, About's back is disarmed so Open Source owns the top-start back;
 * About under the licences page leaves as a page does going forward.
 */
@Composable
fun ProductShellHost(
    route: ProductShellNav.Route,
    modifier: Modifier = Modifier,
    chromeColor: Color? = null,
    aboutReturn: ProductShellNav.Route = ProductShellNav.Route.Launch,
    playProcessFirstReveal: Boolean = true,
    openSourceOpen: Boolean = false,
    content: @Composable (route: ProductShellNav.Route) -> Unit,
) {
    StartupTrace.markOnce("shell_composed")
    val motionPolicy = currentMotionPolicy()
    val placement = ewmPagePlacement()
    // Outer Box owns the product chrome fill: around and under moving pages it is the base
    // page's own ground (Launch's for the process-first fade, the ground native launch fills
    // hold, ADR-0042-D2); [chromeColor] or the root `stage` only until that page has reported it.
    val chrome = chromeColor ?: EwmTheme.colors.stage
    val baseRoute = ProductShellNav.overlayBase(route, aboutReturn)
    // Page grounds, written by each page's screen theme in its apply phase and read only while
    // drawing, so a report never recomposes the shell.
    val grounds = remember { mutableStateMapOf<ProductShellNav.Route, Color>() }
    // Cold launch (ADR-0032, guide 05): iOS and Desktop fade the first Launch in from 0.97 over
    // dur-view; the scale is travel, so Reduced keeps the fade alone (ADR-0044-D2).
    val playColdLaunch = remember { ColdLaunchReveal.observeFirstBase(baseRoute) }
    val motion = EwmTheme.motion
    val coldMs = motionDurationMs(motionPolicy, motion.durView)
    val animateCold = playProcessFirstReveal && playColdLaunch && coldMs > 0
    val coldScaleFrom = if (motionAllowsTravel(motionPolicy)) PopScale else 1f
    val coldAlpha = remember { Animatable(if (animateCold) 0f else 1f) }
    val coldScale = remember { Animatable(if (animateCold) coldScaleFrom else 1f) }
    var coldLayerActive by remember { mutableStateOf(animateCold) }
    LaunchedEffect(Unit) {
        if (animateCold) {
            val spec = ewmTween<Float>(motionPolicy, motion.durView, motion.easeStandard)
            coroutineScope {
                launch { coldAlpha.animateTo(1f, spec) }
                launch { coldScale.animateTo(1f, spec) }
            }
            // Drop the parent layer after the one-shot — a persistent full-screen
            // graphicsLayer around Launch↔Editor hitchs the swap (see KDoc).
            coldLayerActive = false
        }
        StartupTrace.onColdRevealDone()
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        StartupTrace.markOnce("first_compose_frame")
        withFrameNanos { }
        StartupTrace.markOnce("second_compose_frame")
    }
    val showAbout = route == ProductShellNav.Route.About
    val aboutCover = updateTransition(showAbout, label = "aboutOverlay")
    val aboutPresent = aboutCover.currentState || aboutCover.targetState
    // The page under it leaves towards the start side and comes back from it.
    val underPosition = aboutCover.animateFloat(
        transitionSpec = { placement.spec(arriving = !targetState) },
        label = "underPosition",
    ) { covered -> if (covered) EwmPageMotion.Behind else EwmPageMotion.InPlace }
    val openSourceCover = updateTransition(openSourceOpen, label = "openSourceOverlayArmed")
    // About under the licences page: the page under a forward move (OpenSourceOverlayHost moves
    // the licences page itself by the same rule and duration).
    val aboutUnderLicences = openSourceCover.animateFloat(
        transitionSpec = { placement.spec(arriving = !targetState) },
        label = "aboutUnderLicences",
    ) { open -> if (open) EwmPageMotion.Behind else EwmPageMotion.InPlace }
    val openSourcePresent = openSourceCover.currentState || openSourceCover.targetState
    val aboutBackArmed = showAbout && !openSourcePresent
    // About and the page under it in different colour sets (About over the editor, light system).
    val aboutGroundsDiffer = {
        val about = grounds[ProductShellNav.Route.About]
        val base = grounds[baseRoute]
        about != null && base != null && about != base
    }
    // One transition drives both the swap and [LocalShellObscured]. A parent
    // graphicsLayer around this tree is About-only: a full-screen parent layer forces both
    // swapped pages through one offscreen pass every frame (Launch→Editor hitch after the
    // About overlay landed).
    val baseTransition = updateTransition(baseRoute, label = "productShellBase")
    val baseBusy = baseTransition.currentState != baseTransition.targetState
    val underLayer = if (aboutPresent) {
        Modifier.graphicsLayer {
            // The page under About fades over its own ground (the shell fill): never a third colour.
            val p = underPosition.value
            translationX = placement.offsetPx(p)
            alpha = placement.alpha(p)
        }
    } else {
        Modifier
    }
    val coldLayer = if (coldLayerActive) {
        Modifier.graphicsLayer {
            alpha = coldAlpha.value
            scaleX = coldScale.value
            scaleY = coldScale.value
        }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawRect(grounds[baseRoute] ?: chrome) }
            .ewmTestTagsAsResourceId(),
    ) {
        CompositionLocalProvider(LocalAboutBackArmed provides aboutBackArmed) {
        CompositionLocalProvider(LocalShellObscured provides (aboutPresent || baseBusy)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(underLayer)
                    .then(coldLayer)
                    .ewmCovered(showAbout),
            ) {
                baseTransition.AnimatedContent(
                    // Each page moves itself below (ground vs content); the swap only keeps both.
                    transitionSpec = { ProductShellTransitions.transform(initialState, targetState) },
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) { target ->
                    val forward = ProductShellTransitions.isForward(
                        baseTransition.currentState,
                        baseTransition.targetState,
                    )
                    val position = transition.animateFloat(
                        transitionSpec = { placement.spec(arriving = targetState == EnterExitState.Visible) },
                        label = "pagePosition",
                    ) { state ->
                        when (state) {
                            EnterExitState.PreEnter -> EwmPageMotion.arrivesFrom(forward)
                            EnterExitState.Visible -> EwmPageMotion.InPlace
                            EnterExitState.PostExit -> EwmPageMotion.leavesTo(forward)
                        }
                    }
                    // The other page of a running swap differs in ground from this one: keep the
                    // ground opaque and fade only the content.
                    val groundsDiffer = {
                        val other = if (target == baseTransition.targetState) {
                            baseTransition.currentState
                        } else {
                            baseTransition.targetState
                        }
                        val mine = grounds[target]
                        val theirs = grounds[other]
                        other != target && mine != null && theirs != null && mine != theirs
                    }
                    val sink = remember(target) {
                        ScreenGroundSink { stage -> if (grounds[target] != stage) grounds[target] = stage }
                    }
                    // Layers and ground only while a swap runs: an idle page paints its own
                    // stage over the shell fill and keeps no extra layer.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (baseBusy) {
                                    Modifier
                                        .graphicsLayer {
                                            val p = position.value
                                            translationX = placement.offsetPx(p)
                                            alpha = if (groundsDiffer()) 1f else placement.alpha(p)
                                        }
                                        .drawBehind { grounds[target]?.let { drawRect(it) } }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (baseBusy) {
                                        Modifier.graphicsLayer {
                                            alpha = if (groundsDiffer()) placement.alpha(position.value) else 1f
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            CompositionLocalProvider(LocalScreenGroundSink provides sink) {
                                content(target)
                            }
                        }
                    }
                }
                if (showAbout) CoverInputBlocker()
            }
        }
        // Leftover Final-pass consume is a sibling behind About, not a parent
        // pointerInput on this AnimatedVisibility. A parent consume swallowed
        // mid-enter taps whenever a moving page made the layout hit miss the button.
        val aboutSink = remember {
            ScreenGroundSink { stage ->
                if (grounds[ProductShellNav.Route.About] != stage) grounds[ProductShellNav.Route.About] = stage
            }
        }
        aboutCover.AnimatedVisibility(
            visible = { it },
            // About's position below carries the motion; the visibility only keeps it composed.
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            modifier = Modifier.fillMaxSize(),
        ) {
            // About arrives from the end side (forward) and leaves towards it (back). Animated on the
            // visibility's own transition (as the licences overlay is), so About stays composed until
            // it has left: an exit with no animation of its own would drop it at the first frame and
            // the page under it would fade in from an empty frame.
            val aboutPosition = transition.animateFloat(
                transitionSpec = { placement.spec(arriving = targetState == EnterExitState.Visible) },
                label = "aboutPosition",
            ) { state -> if (state == EnterExitState.Visible) EwmPageMotion.InPlace else EwmPageMotion.Ahead }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = aboutPosition.value
                        val differ = aboutGroundsDiffer()
                        if (differ && !showAbout) {
                            // Leaving over a page of the other set: gone at once, no blend of the two.
                            alpha = 0f
                        } else {
                            translationX = placement.offsetPx(p)
                            alpha = if (differ) 1f else placement.alpha(p)
                        }
                    }
                    .drawBehind {
                        if (aboutGroundsDiffer()) grounds[ProductShellNav.Route.About]?.let { drawRect(it) }
                    },
            ) {
            // Open source licences is the hosts' overlay above this one: About under it is covered.
            Box(
                Modifier
                    .fillMaxSize()
                    .ewmCovered(openSourceOpen)
                    .graphicsLayer {
                        val under = aboutUnderLicences.value
                        val arrivingContent = if (aboutGroundsDiffer() && showAbout) {
                            placement.alpha(aboutPosition.value)
                        } else {
                            1f
                        }
                        translationX = placement.offsetPx(under)
                        alpha = arrivingContent * placement.alpha(under)
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                    event.changes.forEach { change ->
                                        if (!change.isConsumed) change.consume()
                                    }
                                }
                            }
                        },
                )
                CompositionLocalProvider(
                    LocalShellObscured provides openSourcePresent,
                    LocalScreenGroundSink provides aboutSink,
                ) {
                    content(ProductShellNav.Route.About)
                }
                if (openSourceOpen) CoverInputBlocker()
            }
            }
        }
        }
    }
}

/**
 * A page covered by another (Launch or the editor under About, About under Open source licences)
 * stays composed and drawn, but leaves the accessibility tree and keyboard focus traversal while
 * [covered]; it comes back the moment the cover starts to leave. Toggling only changes this
 * node's modifiers, so the page underneath is never remounted (docs/CONTEXT.md "Product shell
 * About overlay"). Pair it with [CoverInputBlocker] for pointers.
 */
private fun Modifier.ewmCovered(covered: Boolean): Modifier =
    if (covered) {
        clearAndSetSemantics {}
            .focusProperties { onEnter = { cancelFocusChange() } }
            .focusGroup()
    } else {
        this
    }

/**
 * Last child over a covered page: takes every pointer (touch, mouse, hover) that reaches the page,
 * also where a scaled or sliding cover leaves part of it showing. No semantics of its own.
 */
@Composable
private fun CoverInputBlocker() {
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
    )
}

/**
 * Pure helpers of the shell's page transition. Pages are not moved by an [EnterTransition] /
 * [ExitTransition] pair: [ProductShellHost] animates each page's [EwmPageMotion] position itself,
 * so a page's ground and its content can move differently (guide 01) and a page that stays
 * composed under an overlay moves by the same rule as a swapped one.
 */
object ProductShellTransitions {
    /**
     * Whether moving from [from] to [to] goes forward (Launch → Editor → About; licences over About
     * are forward too). Back mirrors the page transition.
     */
    fun isForward(from: ProductShellNav.Route, to: ProductShellNav.Route): Boolean =
        to.ordinal > from.ordinal

    /** The swap keeps both pages composed while their positions animate; nothing else moves them. */
    @Suppress("UNUSED_PARAMETER")
    fun transform(
        initialState: ProductShellNav.Route,
        targetState: ProductShellNav.Route,
    ): ContentTransform = ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = ExitTransition.None,
        targetContentZIndex = 0f,
        sizeTransform = null,
    )

    fun kind(
        initialState: ProductShellNav.Route,
        targetState: ProductShellNav.Route,
    ): TransitionKind = when {
        targetState == ProductShellNav.Route.About -> TransitionKind.ToAbout
        initialState == ProductShellNav.Route.About -> TransitionKind.FromAbout
        initialState == ProductShellNav.Route.Launch &&
            targetState == ProductShellNav.Route.Editor -> TransitionKind.ToEditor
        initialState == ProductShellNav.Route.Editor &&
            targetState == ProductShellNav.Route.Launch -> TransitionKind.ToLaunch
        else -> TransitionKind.CrossFade
    }

    enum class TransitionKind {
        ToAbout,
        FromAbout,
        ToEditor,
        ToLaunch,
        CrossFade,
    }
}
