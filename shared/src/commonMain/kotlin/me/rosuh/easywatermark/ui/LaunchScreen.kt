package me.rosuh.easywatermark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.app_name
import me.rosuh.easywatermark.shared.generated.resources.launch_drop_hint
import me.rosuh.easywatermark.shared.generated.resources.tips_pick_image
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.content.ewmCropMarks
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.launch.LaunchAnchors
import me.rosuh.easywatermark.ui.launch.LaunchBackdrop
import me.rosuh.easywatermark.ui.launch.LaunchLayout
import me.rosuh.easywatermark.ui.launch.LaunchLockup
import me.rosuh.easywatermark.ui.launch.LaunchMark
import me.rosuh.easywatermark.ui.launch.LaunchMarkAccess
import me.rosuh.easywatermark.ui.launch.LaunchRect
import me.rosuh.easywatermark.ui.launch.launchLayoutFor
import me.rosuh.easywatermark.ui.launch.resolveLaunchMark
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import org.jetbrains.compose.resources.stringResource

/**
 * Launch (design system v21: LaunchPhone, LaunchTablet, LaunchDesktop, LaunchDesktopDrop;
 * ADR-0045). The Lockup (logo over the app name, or the drop hint on Desktop), one primary
 * 选择图片 button and About at the end of the top bar row, on the `stage` ground, with the saved
 * watermark drifting behind as the backdrop. Always the dark set, whatever the system setting.
 *
 * The layout follows the window ([launchLayoutFor]): phones, short and medium-tall windows get the
 * column (the button in the thumb zone); larger windows a crop-marked drop area in the middle.
 *
 * - [watermark]: the last saved watermark, null until the host has read it; the backdrop appears
 *   only once it (and its font or sticker, through [markAccess]) is resolved, so the first frame
 *   is the plain stage and the default watermark never stands in for the saved one.
 * - [dropTarget]: the window accepts dropped images (Desktop): the drop area says so. Touch
 *   windows keep the app name; nothing here handles a drop.
 * - [dragOver]: files are being dragged over the window: `hover` ground and the `focus` ring
 *   inside the window's edge, at once (LaunchDesktopDrop).
 * - [pickShortcut]: display text of the pick shortcut (`⌘O`, `Ctrl+O`) for the Pointer tooltip.
 * - [startLogoAnimation]: false stops the logo's sweep (the host is opening a picker).
 * - [obscured]: a host overlay covers this composed Launch; nothing animates or is prepared behind it.
 * - [topBarTopInset]: room above the top bar, where the host's window controls stand lower than the
 *   bar's own middle (macOS): About lines up with them.
 *
 * Tags: `sharedComposeLaunchScreen` (root), `launchPickImageButton`, `launchAboutButton`.
 */
@Composable
fun LaunchScreen(
    onPickImage: () -> Unit,
    onGoAbout: () -> Unit,
    modifier: Modifier = Modifier,
    watermark: WaterMark? = null,
    markAccess: LaunchMarkAccess? = null,
    dropTarget: Boolean = false,
    dragOver: Boolean = false,
    pickShortcut: String? = null,
    startLogoAnimation: Boolean = true,
    obscured: Boolean = false,
    topBarTopInset: Dp = 0.dp,
) {
    // A host overlay over this composed Launch (the Android in-app gallery, the iOS faster-preview
    // explanation) covers it like the shell's About overlay: the backdrop and the logo stop drawing.
    val covered = LocalShellObscured.current || obscured
    CompositionLocalProvider(LocalShellObscured provides covered) {
        LaunchScreenContent(onPickImage, onGoAbout, modifier, watermark, markAccess, dropTarget, dragOver, pickShortcut, startLogoAnimation, topBarTopInset)
    }
}

@Composable
private fun LaunchScreenContent(
    onPickImage: () -> Unit,
    onGoAbout: () -> Unit,
    modifier: Modifier,
    watermark: WaterMark?,
    markAccess: LaunchMarkAccess?,
    dropTarget: Boolean,
    dragOver: Boolean,
    pickShortcut: String?,
    startLogoAnimation: Boolean,
    topBarTopInset: Dp,
) {
    // Always dark, whatever the system setting (owner's decision, amends ADR-0042-D3): the native
    // launch fills are the dark `stage` in both system modes.
    EwmScreenTheme(EwmColorMode.Dark) {
        StartupTrace.markOnce("launch_composed")
        val colors = EwmTheme.colors
        val space = EwmTheme.space
        val sizes = EwmTheme.size
        val pointer = LocalEwmDensity.current == EwmDensity.Pointer
        val density = LocalDensity.current
        val mark by produceState<LaunchMark?>(null, watermark, markAccess) {
            value = null
            val saved = watermark ?: return@produceState
            value = withContext(Dispatchers.Default) { resolveLaunchMark(saved, markAccess) }
        }
        val anchors = remember { LaunchAnchors() }
        val measure = remember(anchors) { LaunchMeasure(anchors) }
        measure.density = density.density

        BoxWithConstraints(
            modifier
                .fillMaxSize()
                .testTag("sharedComposeLaunchScreen")
                .background(if (dragOver) colors.hover else colors.stage)
                .onPlaced { measure.root = it }
                .onGloballyPositioned { StartupTrace.onFirstScreen() }
                .drawWithContent {
                    drawContent()
                    if (dragOver) {
                        // LaunchDesktopDrop: the focus ring inside the window's edge, over everything.
                        val w = sizes.focusWidth.toPx()
                        drawRect(
                            colors.focus,
                            topLeft = Offset(w / 2f, w / 2f),
                            size = Size(size.width - w, size.height - w),
                            style = Stroke(width = w),
                        )
                    }
                },
        ) {
            val layout = launchLayoutFor(maxWidth.value, maxHeight.value)
            val insets = WindowInsets.safeDrawing
            val safeTop = with(density) { insets.getTop(this).toDp() }
            val safeBottom = with(density) { insets.getBottom(this).toDp() }
            val bar = if (pointer) sizes.barPointer else sizes.barTouch
            val drop = layout == LaunchLayout.DropArea

            // The backdrop fills the window, under the system bars too; the content keeps the safe area.
            LaunchBackdrop(
                mark = mark,
                anchors = anchors,
                clear = (if (drop) space.space48 else space.space24).value,
                margin = space.space8.value,
                topBand = safeTop.value,
                bottomBand = safeBottom.value,
                // Pointer windows keep the whole bar row (macOS window controls, About) clear.
                windowControls = if (pointer) LaunchRect(-1e4f, 0f, 1e4f, (topBarTopInset + bar).value) else null,
                modifier = Modifier.fillMaxSize(),
            )
            Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                EwmTopBar(
                    modifier = Modifier.padding(top = topBarTopInset),
                    variant = EwmTopBarVariant.Editor,
                    action = {
                        Row(measure.anchor { anchors.about = it }) {
                            BrowseImageFilesButton(append = false)
                            EwmIconButton(
                                EwmIcons.About,
                                stringResource(Res.string.about_title_about),
                                onGoAbout,
                                Modifier.testTag("launchAboutButton"),
                            )
                        }
                    },
                )
                val pickLabel = stringResource(Res.string.tips_pick_image)
                if (drop) {
                    LaunchDropArea(
                        text = stringResource(if (dropTarget) Res.string.launch_drop_hint else Res.string.app_name),
                        pickLabel = pickLabel,
                        onPickImage = onPickImage,
                        pickShortcut = pickShortcut,
                        animateLogo = startLogoAnimation,
                        bottomBand = space.space48 + topBarTopInset + bar + safeTop - safeBottom,
                        measure = measure,
                    )
                } else {
                    LaunchColumn(
                        text = stringResource(Res.string.app_name),
                        pickLabel = pickLabel,
                        onPickImage = onPickImage,
                        pickShortcut = pickShortcut,
                        animateLogo = startLogoAnimation,
                        measure = measure,
                    )
                }
            }
        }
    }
}

/** LaunchPhone: the Lockup centred between the bar and the thumb zone; 选择图片 full width (at most `dock-max`). */
@Composable
private fun ColumnScope.LaunchColumn(
    text: String,
    pickLabel: String,
    onPickImage: () -> Unit,
    pickShortcut: String?,
    animateLogo: Boolean,
    measure: LaunchMeasure,
) {
    val space = EwmTheme.space
    Box(
        Modifier.weight(1f).fillMaxWidth().padding(horizontal = space.space16),
        contentAlignment = Alignment.Center,
    ) {
        LaunchLockup(
            text = text,
            animateLogo = animateLogo,
            logoModifier = measure.anchor { measure.anchors.logo = it },
            textModifier = measure.anchor { measure.textBox(it) },
            onTextLayout = measure::textLayout,
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = space.space16, end = space.space16, top = space.space16, bottom = space.space24),
        contentAlignment = Alignment.TopCenter,
    ) {
        EwmButton(
            pickLabel,
            onPickImage,
            Modifier
                .testTag("launchPickImageButton")
                .widthIn(max = EwmTheme.size.dockMax)
                .then(measure.anchor { measure.anchors.button = it }),
            variant = EwmButtonVariant.Primary,
            size = EwmButtonSize.Lg,
            fill = true,
            icon = EwmIcons.AddPhotos,
            shortcut = pickShortcut,
        )
    }
}

/**
 * LaunchTablet / LaunchDesktop: the drop area `space-48` in from the bar and the window's sides,
 * with a band under it as tall as the one above ([bottomBand]: `space-48` + the bar + the status
 * bar − the home indicator), so it and its content sit in the window's middle; crop marks at its
 * corners; the Lockup over 选择图片, `space-24` apart.
 */
@Composable
private fun ColumnScope.LaunchDropArea(
    text: String,
    pickLabel: String,
    onPickImage: () -> Unit,
    pickShortcut: String?,
    animateLogo: Boolean,
    bottomBand: Dp,
    measure: LaunchMeasure,
) {
    val space = EwmTheme.space
    Box(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(start = space.space48, end = space.space48, top = space.space48, bottom = bottomBand.coerceAtLeastZero()),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .ewmCropMarks()
                .then(measure.anchor { measure.anchors.drop = it }),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(space.space16 + space.space8),
            ) {
                LaunchLockup(
                    text = text,
                    animateLogo = animateLogo,
                    logoModifier = measure.anchor { measure.anchors.logo = it },
                    textModifier = measure.anchor { measure.textBox(it) },
                    onTextLayout = measure::textLayout,
                )
                EwmButton(
                    pickLabel,
                    onPickImage,
                    Modifier
                        .testTag("launchPickImageButton")
                        .then(measure.anchor { measure.anchors.button = it }),
                    variant = EwmButtonVariant.Primary,
                    size = EwmButtonSize.Lg,
                    icon = EwmIcons.AddPhotos,
                    shortcut = pickShortcut,
                )
            }
        }
    }
}

private fun Dp.coerceAtLeastZero(): Dp = if (value < 0f) Dp(0f) else this

/**
 * Measures the Launch content in the Launch root's dp for the backdrop ([LaunchAnchors]). The root
 * is recorded when placed, before any child reports, and outside the page transition's layers, so
 * the numbers do not move while the page slides or scales in.
 */
private class LaunchMeasure(val anchors: LaunchAnchors) {
    var root: LayoutCoordinates? = null
    var density: Float = 1f
    private var textRect: LaunchRect? = null
    private var text: TextLayoutResult? = null

    fun anchor(set: (LaunchRect) -> Unit): Modifier = Modifier.onGloballyPositioned { c ->
        val r = root?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        if (!c.isAttached) return@onGloballyPositioned
        val b = r.localBoundingBoxOf(c, clipBounds = false)
        val d = density
        set(LaunchRect(b.left / d, b.top / d, b.right / d, b.bottom / d).rounded())
    }

    fun textBox(rect: LaunchRect) {
        textRect = rect
        publishLines()
    }

    fun textLayout(result: TextLayoutResult) {
        text = result
        publishLines()
    }

    /** Each line's own box, from the text's layout placed at the text's box. */
    private fun publishLines() {
        val box = textRect ?: return
        val layout = text ?: return
        val d = layout.layoutInput.density.density
        anchors.lineRects = (0 until layout.lineCount).map { i ->
            LaunchRect(
                box.l + layout.getLineLeft(i) / d,
                box.t + layout.getLineTop(i) / d,
                box.l + layout.getLineRight(i) / d,
                box.t + layout.getLineBottom(i) / d,
            ).rounded()
        }
    }
}

/** Whole dp: the backdrop is laid out again only when something really moved. */
private fun LaunchRect.rounded(): LaunchRect =
    LaunchRect(kotlin.math.round(l), kotlin.math.round(t), kotlin.math.round(r), kotlin.math.round(b))
