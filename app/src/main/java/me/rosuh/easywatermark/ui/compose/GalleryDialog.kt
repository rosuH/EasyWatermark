package me.rosuh.easywatermark.ui.compose

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.WindowManager
import androidx.compose.runtime.SideEffect
import me.rosuh.easywatermark.ui.kit.overlays.applyEwmModalBars
import me.rosuh.easywatermark.ui.theme.LocalEwmSystemIsDark
import me.rosuh.easywatermark.ui.theme.LocalEwmWallpaperSeed
import me.rosuh.easywatermark.ui.theme.ScreenChrome
import me.rosuh.easywatermark.ui.theme.resolveEwmColors
import androidx.compose.ui.tooling.preview.Preview
import coil3.compose.AsyncImagePainter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.action_pick
import me.rosuh.easywatermark.shared.generated.resources.tips_gallery_partial_access
import me.rosuh.easywatermark.shared.generated.resources.tips_gallery_partial_access_settings
import me.rosuh.easywatermark.ui.GalleryDialogShell
import me.rosuh.easywatermark.ui.Image as GalleryImage
import me.rosuh.easywatermark.ui.image.ProductAsyncImage
import me.rosuh.easywatermark.ui.image.ProductThumb
import me.rosuh.easywatermark.ui.image.ProductThumbLoadPolicy
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmHint
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.utils.ktx.hasPartialMediaAccessOnly
import org.jetbrains.compose.resources.stringResource

@Preview
@Composable
private fun GalleryDialogPreview() {
    GalleryDialog(emptyList(), {}, {})
}

/**
 * Android edge of the in-app gallery ([GalleryDialogShell]): MediaStore thumbnails, the
 * Android 14+ partial-access hint with its Settings button, and re-querying after a return
 * from Settings. [loading] while the host's MediaStore query has not answered.
 */
@Composable
fun GalleryDialog(
    images: List<GalleryImage>,
    onLoadImages: () -> Unit,
    onDismiss: (selectedImages: List<GalleryImage>) -> Unit = {},
    onPickImageViaSystem: () -> Unit = {},
    loading: Boolean = false,
    /** Screen colour mode, see [GalleryDialogShell]. */
    colorMode: EwmColorMode = EwmColorMode.Dark,
) {
    // Cell is ~1/4 screen; ADR-0028 ProductThumb → MediaStore Fetcher (shared UI edge).
    val density = LocalDensity.current
    val cellMin = EwmTheme.size.galleryCellMin
    val thumbPx = remember(density.density, cellMin) {
        // Decode at about the largest cell the adaptive grid makes (under twice its minimum).
        with(density) { (cellMin * 1.2f).roundToPx() }.coerceIn(
            ProductThumb.UI_THUMB_MAX_EDGE,
            256,
        )
    }
    val context = LocalContext.current

    // The page is its own window (the host's Dialog, edge to edge): its bars follow the page's colour
    // set, as the kit's modal windows do; EwmScreenTheme styles only the Activity window.
    val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
    val pageIsDark = ScreenChrome.of(
        colorMode,
        resolveEwmColors(colorMode, LocalEwmSystemIsDark.current, LocalEwmWallpaperSeed.current),
    ).isDark
    SideEffect {
        dialogWindow?.let {
            it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            applyEwmModalBars(it, light = !pageIsDark)
        }
    }

    val loadImages = rememberUpdatedState(onLoadImages)
    var partialOnly by remember { mutableStateOf(context.hasPartialMediaAccessOnly()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // Registering against an already-RESUMED owner replays ON_RESUME immediately, which
        // used to fire a second full-library MediaStore query on top of the shell's first-
        // composition load. Only re-query on a genuine return (e.g. from Settings).
        var initialResumeConsumed = false
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                if (!initialResumeConsumed) {
                    initialResumeConsumed = true
                    return@LifecycleEventObserver
                }
                partialOnly = context.hasPartialMediaAccessOnly()
                loadImages.value()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // MediaStore hands out rows whose bytes are gone or undecodable (interrupted downloads,
    // files deleted behind the scanner). SIZE/MIME filtering catches most of them at query
    // time; the rest only surface as a load failure, so drop those cells once we know.
    val unavailableIds = remember { mutableStateMapOf<Int, Unit>() }
    val onThumbnailUnavailable: (GalleryImage) -> Unit = remember {
        { image -> unavailableIds[image.id] = Unit }
    }
    val offeredImages = remember(images, unavailableIds.size) {
        if (unavailableIds.isEmpty()) images else images.filterNot { it.id in unavailableIds }
    }

    val thumbnail: @Composable (GalleryImage, String, Modifier) -> Unit =
        remember(thumbPx) {
            { image, contentDescription, modifier ->
                GalleryThumbnail(
                    image = image,
                    contentDescription = contentDescription,
                    modifier = modifier,
                    thumbPx = thumbPx,
                    onUnavailable = onThumbnailUnavailable,
                )
            }
        }

    GalleryDialogShell(
        images = offeredImages,
        title = stringResource(Res.string.action_pick),
        loading = loading,
        backHandler = { onBack -> BackHandler(onBack = onBack) },
        onLoadImages = onLoadImages,
        onDismiss = onDismiss,
        onPickImageViaSystem = onPickImageViaSystem,
        colorMode = colorMode,
        banner = if (!partialOnly) null else {
            {
                // Gallery page "只授权了部分照片": a Hint line above the grid with a text Settings button.
                val space = EwmTheme.space
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = space.space16, end = space.space8, bottom = space.space4),
                    horizontalArrangement = Arrangement.spacedBy(space.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EwmHint(stringResource(Res.string.tips_gallery_partial_access), Modifier.weight(1f))
                    EwmButton(
                        stringResource(Res.string.tips_gallery_partial_access_settings),
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        },
                        variant = EwmButtonVariant.Text,
                        size = EwmButtonSize.Sm,
                    )
                }
            }
        },
        thumbnail = thumbnail,
    )
}

@Composable
private fun GalleryThumbnail(
    image: GalleryImage,
    contentDescription: String,
    modifier: Modifier,
    thumbPx: Int,
    onUnavailable: (GalleryImage) -> Unit,
) {
    // The cell's `field` ground shows until the thumbnail arrives (Gallery page); no glyph.
    // ProductAsyncImage retries transient errors internally; one Error past that budget means
    // the row cannot be rendered at all.
    val errorCount = remember(image.uri.value) { intArrayOf(0) }
    ProductAsyncImage(
        thumb = ProductThumb(ref = image.uri, maxEdgePx = thumbPx),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        onState = { state ->
            if (state is AsyncImagePainter.State.Error) {
                errorCount[0]++
                if (errorCount[0] > ProductThumbLoadPolicy.MAX_RETRIES) {
                    onUnavailable(image)
                }
            }
        },
    )
}
