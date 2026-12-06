package me.rosuh.easywatermark.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.ewm_overlays_close
import me.rosuh.easywatermark.shared.generated.resources.gallery_done
import me.rosuh.easywatermark.shared.generated.resources.gallery_empty
import me.rosuh.easywatermark.shared.generated.resources.gallery_loading
import me.rosuh.easywatermark.shared.generated.resources.gallery_selected_count
import me.rosuh.easywatermark.shared.generated.resources.pick_via_system
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmEmptyState
import me.rosuh.easywatermark.ui.kit.containers.EwmLinearProgress
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmSheetEnter
import me.rosuh.easywatermark.ui.kit.foundation.ewmSheetExit
import me.rosuh.easywatermark.ui.kit.foundation.rememberEwmDelayedBusy
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The Android in-app gallery page (design system v21, Gallery): a Page top bar (close · title ·
 * "Use system picker"), an edge-to-edge grid of square photos ([GalleryImageGrid]) and, once
 * something is selected, the bar with the count and Done sliding in from the bottom.
 *
 * Selection is **local** ([mutableStateMapOf] by image id, plus the order the photos were chosen
 * in), matching production RecyclerView behaviour (in-place check without a list rebuild). Dismiss
 * delivers the selected [Image] list once, in selection order, after the exit animation (empty
 * list = cancel: close, system back, or "Use system picker").
 *
 * [loading]: the host's library query has not answered yet. An empty grid then shows nothing
 * for `delay-loading`, then an indeterminate Progress with "Loading photos…"; an empty answer
 * shows the empty state. [banner] sits under the top bar (Android partial photo access).
 * [colorMode]: the product passes Dark from both entries (Launch and the editor's Add images;
 * amends ADR-0042-D3); the parameter stays so the host can choose.
 */
@Composable
fun GalleryDialogShell(
    images: List<Image>,
    title: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    contentWindowInsets: WindowInsets = WindowInsets.safeDrawing,
    backHandler: @Composable (onBack: () -> Unit) -> Unit = {},
    onLoadImages: () -> Unit,
    onDismiss: (selectedImages: List<Image>) -> Unit = {},
    onImageSelected: (image: Image, index: Int, isSelected: Boolean) -> Unit = { _, _, _ -> },
    onPickImageViaSystem: () -> Unit = {},
    banner: (@Composable () -> Unit)? = null,
    colorMode: EwmColorMode = EwmColorMode.Dark,
    thumbnail: @Composable (image: Image, contentDescription: String, modifier: Modifier) -> Unit,
) {
    EwmScreenTheme(colorMode) {
    // id → selected. Local only — never copy the full gallery list on each tap.
    val selectedIds = remember { mutableStateMapOf<Int, Boolean>() }
    // Selection order for Done (Gallery page: "按选中顺序"). Plain: nothing draws from it.
    val selectionOrder = remember { LinkedHashSet<Int>() }
    var selectedCount by remember { mutableIntStateOf(0) }
    // Captured at dismiss start; delivered once after exit animation.
    var pendingDismissSelection by remember { mutableStateOf<List<Image>>(emptyList()) }

    val onLoadImagesState = rememberUpdatedState(onLoadImages)
    val onPickImageViaSystemState = rememberUpdatedState(onPickImageViaSystem)
    val onImageSelectedState = rememberUpdatedState(onImageSelected)
    val onDismissState = rememberUpdatedState(onDismiss)
    val imagesState = rememberUpdatedState(images)

    val isSelected: (Image) -> Boolean = remember {
        { image -> selectedIds[image.id] == true }
    }
    // Idempotent set — used by tap toggle and long-press drag range paint.
    val onSetSelected: (Image, Int, Boolean) -> Unit = remember {
        { image, index, selected ->
            val was = selectedIds[image.id] == true
            if (was != selected) {
                if (selected) {
                    selectedIds[image.id] = true
                    selectionOrder.add(image.id)
                    selectedCount++
                } else {
                    selectedIds.remove(image.id)
                    selectionOrder.remove(image.id)
                    selectedCount = (selectedCount - 1).coerceAtLeast(0)
                }
                onImageSelectedState.value(image, index, selected)
            }
        }
    }

    fun snapshotSelected(): List<Image> {
        if (selectedIds.isEmpty()) return emptyList()
        val byId = imagesState.value.associateBy { it.id }
        return selectionOrder.mapNotNull { id -> byId[id]?.takeIf { selectedIds[id] == true } }
    }

    AnimatedTransitionHost(
        onDismissRequest = {
            onDismissState.value(pendingDismissSelection)
        },
        backHandler = backHandler,
    ) { dialogHelper ->
        // Load once when the dialog appears — do NOT key on images.size (that re-queried
        // MediaStore after the first load finished and spiked composition again).
        LaunchedEffect(Unit) {
            onLoadImagesState.value()
        }
        // A host may drop rows it discovers are undecodable. Keep the count honest by
        // releasing selections that are no longer offered.
        LaunchedEffect(images) {
            if (selectedIds.isEmpty()) return@LaunchedEffect
            val offered = images.mapTo(HashSet(images.size)) { it.id }
            val gone = selectedIds.keys.filterNot { it in offered }
            if (gone.isEmpty()) return@LaunchedEffect
            gone.forEach {
                selectedIds.remove(it)
                selectionOrder.remove(it)
            }
            selectedCount = selectedIds.size
        }
        val colors = EwmTheme.colors
        val space = EwmTheme.space
        val barShown = selectedCount > 0
        val bottomInset = contentWindowInsets.only(WindowInsetsSides.Bottom).asPaddingValues()
        Column(
            modifier
                .fillMaxSize()
                .background(colors.surface)
                .ewmTestTagsAsResourceId()
                .testTag("sharedComposeGalleryDialog")
                .windowInsetsPadding(contentWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        ) {
            EwmTopBar(
                EwmTopBarVariant.Page,
                title = title,
                navigation = {
                    EwmIconButton(
                        EwmIcons.Close,
                        stringResource(Res.string.ewm_overlays_close),
                        onClick = {
                            pendingDismissSelection = emptyList()
                            dialogHelper.triggerDismiss()
                        },
                        variant = EwmIconButtonVariant.Strong,
                    )
                },
                action = {
                    EwmButton(
                        stringResource(Res.string.pick_via_system),
                        onClick = {
                            // System picker replaces in-app multi-select; this page's choice is dropped.
                            pendingDismissSelection = emptyList()
                            onPickImageViaSystemState.value()
                            dialogHelper.triggerDismiss()
                        },
                        variant = EwmButtonVariant.Text,
                        size = EwmButtonSize.Md,
                        singleLine = true,
                    )
                },
            )
            banner?.invoke()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    images.isNotEmpty() -> GalleryImageGrid(
                        images = images,
                        isSelected = isSelected,
                        onSetSelected = onSetSelected,
                        // Without the bar the last row scrolls clear of the gesture bar.
                        contentPadding = if (barShown) PaddingValues() else bottomInset,
                        thumbnail = thumbnail,
                    )
                    loading -> GalleryLoading(Modifier.align(Alignment.Center))
                    else -> EwmEmptyState(stringResource(Res.string.gallery_empty), Modifier.align(Alignment.Center))
                }
            }
            AnimatedVisibility(visible = barShown, enter = ewmSheetEnter(), exit = ewmSheetExit()) {
                // The bar keeps the last count while it slides away.
                val shownCount = remember { intArrayOf(0) }
                if (selectedCount > 0) shownCount[0] = selectedCount
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(bottomInset),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .widthIn(max = EwmTheme.size.pageMax)
                            .fillMaxWidth()
                            .padding(horizontal = space.space16, vertical = space.space8),
                        horizontalArrangement = Arrangement.spacedBy(space.space16),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EwmText(
                            stringResource(Res.string.gallery_selected_count, shownCount[0]),
                            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            style = EwmTheme.type.body,
                            color = colors.ink,
                        )
                        EwmButton(
                            stringResource(Res.string.gallery_done),
                            onClick = {
                                pendingDismissSelection = snapshotSelected()
                                // A choice hands over to the editor: the page leaves going forward.
                                dialogHelper.triggerDismiss(forward = pendingDismissSelection.isNotEmpty())
                            },
                            modifier = Modifier.testTag("sharedComposeGalleryConfirm"),
                            variant = EwmButtonVariant.Primary,
                            size = EwmButtonSize.Lg,
                        )
                    }
                }
            }
        }
    }
    } // EwmScreenTheme
}

/** Gallery page "加载中": after `delay-loading`, an indeterminate Progress with its sentence. */
@Composable
private fun GalleryLoading(modifier: Modifier) {
    if (!rememberEwmDelayedBusy(true)) return
    val space = EwmTheme.space
    val text = stringResource(Res.string.gallery_loading)
    Column(
        modifier
            .widthIn(max = EwmTheme.size.proseMax)
            .fillMaxWidth()
            .padding(horizontal = space.space24),
        verticalArrangement = Arrangement.spacedBy(space.space12),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EwmLinearProgress(progress = null, contentDescription = text)
        EwmText(text, style = EwmTheme.type.body, color = EwmTheme.colors.ink2, textAlign = TextAlign.Center)
    }
}
