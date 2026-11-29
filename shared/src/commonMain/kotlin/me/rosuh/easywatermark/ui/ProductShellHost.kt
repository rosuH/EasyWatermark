package me.rosuh.easywatermark.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalScreenGroundSink
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ScreenGroundSink
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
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
 * I3: durations honor [currentMotionPolicy] (0 = instant under Off).
 *
 * Launch↔Editor uses short horizontal slide + fade (not production LaunchView spring morph) —
 * intentional product route transition per ADR-0023.
 *
 * About is an **overlay** on the live Launch/Editor tree (Activity-stack semantics).
 * [AnimatedContent] must not dispose the under screen or About→Launch remounts
 * BrandLogo Offscreen mesh mid-pop. The under [graphicsLayer] is About-cover
 * only — do not wrap Launch↔Editor in a parent layer.
 *
 * @param aboutReturn Screen under About (Launch or Editor). Session
 * [LaunchScreenState.aboutReturnUiState] mapped with [ProductShellNav.routeFromLaunchUi].
 * Each page keeps its own ground (the `stage` its [me.rosuh.easywatermark.ui.theme.EwmScreenTheme]
 * reports) under it, and the letterbox around scaled pages is the base page's ground, so a swap
 * between a dark and a light page never shows a third colour (design system v21, guide 01: no
 * transition colour). When the two pages' grounds differ, the Launch↔Editor fade applies to each
 * page's content over its opaque ground instead of to the whole page, so the grounds meet at the
 * sliding edge instead of blending.
 *
 * @param chromeColor Letterbox fill until the base page has reported its ground. Desktop passes
 * its window background. Null → the theme `stage`.
 * @param playProcessFirstReveal When true (iOS / Desktop), the first Launch in this process
 * fades in. Android passes false so the first frame is opaque (2.x; no splash handshake).
 * @param openSourceOpen When true, About's back is disarmed so Open Source owns the top-start back.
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
    // Outer Box owns the product chrome fill. About enter/exit uses scaleIn/Out; the letterbox
    // around scaled pages must never show Compose/Desktop default white (owner recording
    // 2026-08-10). It is the base page's own ground (Launch's for the process-first fade, the
    // ground native launch fills hold, ADR-0042-D2); [chromeColor] or the root `stage` only
    // until that page has reported it.
    val chrome = chromeColor ?: EwmTheme.colors.stage
    val baseRoute = ProductShellNav.overlayBase(route, aboutReturn)
    // Page grounds, written by each page's screen theme in its apply phase and read only while
    // drawing, so a report never recomposes the shell.
    val grounds = remember { mutableStateMapOf<ProductShellNav.Route, Color>() }
    val playColdLaunch = remember { ColdLaunchReveal.observeFirstBase(baseRoute) }
    val coldMs = motionDurationMs(motionPolicy, EwmTheme.motion.shellShortMs)
    val animateCold = playProcessFirstReveal && playColdLaunch && coldMs > 0
    val coldAlpha = remember { Animatable(if (animateCold) 0f else 1f) }
    val coldScale = remember {
        Animatable(if (animateCold) EwmTheme.motion.contentEnterScale else 1f)
    }
    var coldLayerActive by remember { mutableStateOf(animateCold) }
    LaunchedEffect(Unit) {
        if (animateCold) {
            coroutineScope {
                launch {
                    coldAlpha.animateTo(
                        1f,
                        tween(durationMillis = coldMs, easing = FastOutSlowInEasing),
                    )
                }
                launch {
                    coldScale.animateTo(
                        1f,
                        tween(durationMillis = coldMs, easing = FastOutSlowInEasing),
                    )
                }
            }
            // Drop the parent layer after the one-shot — a persistent full-screen
            // graphicsLayer around Launch↔Editor hitchs the short slide (see KDoc).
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
    val openSourceCover = updateTransition(openSourceOpen, label = "openSourceOverlayArmed")
    val openSourceSlide = openSourceCover.animateFloat(
        transitionSpec = { ProductShellTransitions.shortFloatSpec(motionPolicy) },
        label = "openSourceSlide",
    ) { shown -> if (shown) 1f else 0f }
    val openSourcePresent =
        openSourceCover.currentState || openSourceCover.targetState || openSourceSlide.value > 0f
    val aboutBackArmed = showAbout && !openSourcePresent
    // One transition drives both the swap and [LocalShellObscured]. A parent
    // graphicsLayer around this tree is About-only: Launch↔Editor already has
    // its own slide layers, and a full-screen parent layer forces both pages
    // through one offscreen pass every frame (Launch→Editor hitch after the
    // About overlay landed).
    val baseTransition = updateTransition(baseRoute, label = "productShellBase")
    val baseBusy = baseTransition.currentState != baseTransition.targetState
    val underScale = aboutCover.animateFloat(
        transitionSpec = { ProductShellTransitions.mediumFloatSpec(motionPolicy) },
        label = "underScale",
    ) { covered ->
        if (covered) ProductShellTransitions.UnderCoveredScale else 1f
    }
    val underSlide = aboutCover.animateFloat(
        transitionSpec = { ProductShellTransitions.mediumFloatSpec(motionPolicy) },
        label = "underSlide",
    ) { covered ->
        if (covered) ProductShellTransitions.UnderCoveredSlideFraction else 0f
    }
    // Layout translation and layer scale keep drawing, pointer hits and a11y
    // coordinates together throughout the transition.
    val aboutLayoutSlide = aboutCover.animateFloat(
        transitionSpec = { ProductShellTransitions.mediumFloatSpec(motionPolicy) },
        label = "aboutLayoutSlide",
    ) { visible -> if (visible) 0f else 1f }
    val aboutScale = aboutCover.animateFloat(
        transitionSpec = { ProductShellTransitions.mediumFloatSpec(motionPolicy) },
        label = "aboutScale",
    ) { visible -> if (visible) 1f else 0.75f }
    val underLayer = if (aboutPresent) {
        Modifier.graphicsLayer {
            val scale = underScale.value
            scaleX = scale
            scaleY = scale
            translationX = underSlide.value * size.width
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
                    transitionSpec = {
                        // The fade is applied per page below (ground vs content).
                        ProductShellTransitions.transform(
                            initialState,
                            targetState,
                            motionPolicy,
                            fadeWholePage = false,
                        )
                    },
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) { target ->
                    val pageFade = transition.animateFloat(
                        transitionSpec = { ProductShellTransitions.shortFloatSpec(motionPolicy) },
                        label = "pageFade",
                    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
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
                                            alpha = if (groundsDiffer()) 1f else pageFade.value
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
                                            alpha = if (groundsDiffer()) pageFade.value else 1f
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
        // mid-enter taps whenever scale made the layout hit miss the button.
        var aboutOverlayWidthPx by remember { mutableIntStateOf(0) }
        aboutCover.AnimatedVisibility(
            visible = { it },
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { aboutOverlayWidthPx = it.width }
                .offset {
                    IntOffset((aboutLayoutSlide.value * aboutOverlayWidthPx).roundToInt(), 0)
                }
                .graphicsLayer {
                    scaleX = aboutScale.value
                    scaleY = aboutScale.value
                },
        ) {
            // Open source licences is the hosts' overlay above this one: About under it is covered.
            Box(Modifier.fillMaxSize().ewmCovered(openSourceOpen)) {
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
                CompositionLocalProvider(LocalShellObscured provides openSourcePresent) {
                    content(ProductShellNav.Route.About)
                }
                if (openSourceOpen) CoverInputBlocker()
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
 * Launch↔Editor still uses [transform]. Product About is a sibling overlay:
 * layout offset for the full-page slide, graphicsLayer scale 0.75 around center.
 * [aboutEnter] / [aboutExit] are fallbacks for About inside the
 * base [AnimatedContent] (tests / accidental); they are not the overlay path.
 */
object ProductShellTransitions {
    /** Covered Launch/Editor rest scale (production `activity_open_out`). */
    const val UnderCoveredScale = 0.5f

    /** Covered Launch/Editor rest x-fraction (production `activity_open_out`). */
    const val UnderCoveredSlideFraction = -0.15f

    internal fun mediumFloatSpec(policy: MotionPolicy) = tween<Float>(
        durationMillis = motionDurationMs(policy, EwmTheme.motion.shellMediumMs),
        easing = FastOutSlowInEasing,
    )

    private fun mediumOffset(policy: MotionPolicy) = tween<IntOffset>(
        durationMillis = motionDurationMs(policy, EwmTheme.motion.shellMediumMs),
        easing = FastOutSlowInEasing,
    )

    internal fun shortFloatSpec(policy: MotionPolicy) = tween<Float>(
        durationMillis = motionDurationMs(policy, EwmTheme.motion.shellShortMs),
        easing = FastOutSlowInEasing,
    )

    private fun shortFloat(policy: MotionPolicy) = shortFloatSpec(policy)

    private fun shortOffset(policy: MotionPolicy) = tween<IntOffset>(
        durationMillis = motionDurationMs(policy, EwmTheme.motion.shellShortMs),
        easing = FastOutSlowInEasing,
    )

    /** Used by [transform] if About is in the base AnimatedContent. */
    fun aboutEnter(policy: MotionPolicy = MotionPolicy.Full): EnterTransition =
        slideInHorizontally(animationSpec = mediumOffset(policy)) { full -> full } +
            scaleIn(initialScale = 0.75f, animationSpec = mediumFloatSpec(policy))

    fun aboutExit(policy: MotionPolicy = MotionPolicy.Full): ExitTransition =
        slideOutHorizontally(animationSpec = mediumOffset(policy)) { full -> full } +
            scaleOut(targetScale = 0.75f, animationSpec = mediumFloatSpec(policy))

    /**
     * About→Open Source drill-in: Launch↔Editor short family (ADR-0023), not About 0.75/0.5.
     * Enter from the trailing edge; exit reverses. About stays live underneath (no under-cover).
     */
    fun openSourceEnter(policy: MotionPolicy = MotionPolicy.Full): EnterTransition =
        fadeIn(animationSpec = shortFloat(policy))

    fun openSourceExit(policy: MotionPolicy = MotionPolicy.Full): ExitTransition =
        fadeOut(animationSpec = shortFloat(policy))

    /**
     * @param fadeWholePage False when the caller fades each page itself (the product shell does,
     * to keep page grounds opaque across a dark↔light swap); the slides stay here.
     */
    fun transform(
        initialState: ProductShellNav.Route,
        targetState: ProductShellNav.Route,
        motionPolicy: MotionPolicy = MotionPolicy.Full,
        fadeWholePage: Boolean = true,
    ): ContentTransform {
        val mediumFloat = mediumFloatSpec(motionPolicy)
        val mediumOffset = mediumOffset(motionPolicy)
        val shortFloat = shortFloat(motionPolicy)
        val shortOffset = shortOffset(motionPolicy)
        val pageFadeIn = if (fadeWholePage) fadeIn(animationSpec = shortFloat) else EnterTransition.None
        val pageFadeOut = if (fadeWholePage) fadeOut(animationSpec = shortFloat) else ExitTransition.None
        val toAbout = targetState == ProductShellNav.Route.About
        val fromAbout = initialState == ProductShellNav.Route.About
        val toEditor = targetState == ProductShellNav.Route.Editor
        val fromEditor = initialState == ProductShellNav.Route.Editor
        val toLaunch = targetState == ProductShellNav.Route.Launch
        val fromLaunch = initialState == ProductShellNav.Route.Launch
        return when {
            // Kept for tests / accidental About in the base AnimatedContent.
            toAbout -> {
                contentTransform(
                    enter = aboutEnter(motionPolicy),
                    exit = slideOutHorizontally(animationSpec = mediumOffset) { full ->
                        (full * UnderCoveredSlideFraction).toInt()
                    } + scaleOut(targetScale = UnderCoveredScale, animationSpec = mediumFloat),
                    targetZ = 1f,
                )
            }
            fromAbout -> {
                contentTransform(
                    enter = slideInHorizontally(animationSpec = mediumOffset) { full ->
                        (full * UnderCoveredSlideFraction).toInt()
                    } + scaleIn(initialScale = UnderCoveredScale, animationSpec = mediumFloat),
                    exit = aboutExit(motionPolicy),
                    targetZ = 0f,
                )
            }
            fromLaunch && toEditor -> {
                contentTransform(
                    enter = pageFadeIn +
                        slideInHorizontally(animationSpec = shortOffset) { full -> full },
                    exit = pageFadeOut +
                        slideOutHorizontally(animationSpec = shortOffset) { full ->
                            (-full * 0.12f).toInt()
                        },
                    targetZ = 0f,
                )
            }
            fromEditor && toLaunch -> {
                contentTransform(
                    enter = pageFadeIn +
                        slideInHorizontally(animationSpec = shortOffset) { full ->
                            (-full * 0.12f).toInt()
                        },
                    exit = pageFadeOut +
                        slideOutHorizontally(animationSpec = shortOffset) { full -> full },
                    targetZ = 0f,
                )
            }
            else -> {
                contentTransform(
                    enter = pageFadeIn,
                    exit = pageFadeOut,
                    targetZ = 0f,
                )
            }
        }
    }

    private fun contentTransform(
        enter: EnterTransition,
        exit: ExitTransition,
        targetZ: Float,
    ): ContentTransform =
        ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            targetContentZIndex = targetZ,
            sizeTransform = SizeTransform(clip = false),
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
