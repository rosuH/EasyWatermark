package me.rosuh.easywatermark.ui.image

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.DefaultAlpha
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope.Companion.DefaultFilterQuality
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import me.rosuh.easywatermark.data.model.MediaRef

/**
 * Product UI thumb via Coil singleton + [ProductThumb] (ADR-0028).
 * Never pass bare content Uri — always [ProductThumb] / [MediaRef].
 *
 * A load that ends in Error (its retries spent) stays blank for as long as the ref is the same:
 * nothing else asks Coil again, and Coil caches no errors. [reloadKey] is the caller's word that
 * the source may read differently now (the export row: an export that just read the photo); when
 * it changes after such an Error, the thumb loads again with a fresh retry budget. A thumb that
 * loaded is left as it is.
 *
 * A real load fades the image in over whatever [modifier] draws under it ([ProductThumbFade]); a
 * memory-cache hit is drawn at once. [fadeIn] false keeps the hard cut: the editor preview's wait
 * thumb, which belongs to the main preview, not to a thumbnail surface.
 */
@Composable
fun ProductAsyncImage(
    thumb: ProductThumb,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onState: ((AsyncImagePainter.State) -> Unit)? = null,
    alpha: Float = DefaultAlpha,
    colorFilter: ColorFilter? = null,
    filterQuality: FilterQuality = DefaultFilterQuality,
    reloadKey: Any? = null,
    fadeIn: Boolean = true,
) {
    if (thumb.ref.isEmpty()) {
        Box(modifier = modifier)
        return
    }
    val context = LocalPlatformContext.current
    val fade = rememberProductThumbFade()
    var retryTick by remember(thumb.ref.value, thumb.maxEdgePx) { mutableIntStateOf(0) }
    var reloads by remember(thumb.ref.value, thumb.maxEdgePx) { mutableIntStateOf(0) }
    var failed by remember(thumb.ref.value, thumb.maxEdgePx) { mutableStateOf(false) }
    LaunchedEffect(reloadKey) {
        if (failed) {
            failed = false
            retryTick = 0
            reloads += 1
        }
    }
    val request = remember(thumb.ref.value, thumb.maxEdgePx, thumb.purpose) {
        val cacheKey = productThumbCacheKey(thumb.ref.value, thumb.maxEdgePx)
        ImageRequest.Builder(context)
            .data(thumb)
            // Explicit key + placeholder so LazyRow recycle shows the memory-cached
            // pixels on first frame instead of Empty→blank while the request restarts.
            .memoryCacheKey(cacheKey)
            .placeholderMemoryCacheKey(cacheKey)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            // Match Fetcher max-edge; FILL so downsample covers the square (Crop),
            // not FIT which collapses 长图/宽图 to a sliver. INEXACT so cache hits
            // accept the decoded thumb.
            .size(thumb.maxEdgePx)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            // The fade in is ours (ProductThumbFade): frame-clocked and under MotionPolicy.
            .crossfade(false)
            .build()
    }
    // AsyncImageModelEqualityDelegate.Default compares a subset of ImageRequest properties, and
    // the retry counter is not one of them — bumping it alone rebuilt an *equal* request, so the
    // painter never re-executed and the retry budget was never actually spent. Key the painter
    // itself so a retry is a genuinely new request. [reloads] does the same for [reloadKey].
    key(reloads, retryTick) {
        // Use onState overload (no placeholder/error Painter params — separate overloads in Coil 3).
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            // Last, so only the image fades: a ground or clip the caller set stays as it is.
            modifier = if (fadeIn) modifier.productThumbFade(fade) else modifier,
            contentScale = contentScale,
            onState = { state ->
                if (fadeIn) fade.onState(state)
                onState?.invoke(state)
                if (state is AsyncImagePainter.State.Error) {
                    if (ProductThumbLoadPolicy.shouldRetry(retryTick)) retryTick += 1 else failed = true
                }
            },
            alpha = alpha,
            colorFilter = colorFilter,
            filterQuality = filterQuality,
        )
    }
}

@Composable
fun ProductAsyncImage(
    ref: MediaRef,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    maxEdgePx: Int = ProductThumb.UI_THUMB_MAX_EDGE,
    contentScale: ContentScale = ContentScale.Crop,
    onState: ((AsyncImagePainter.State) -> Unit)? = null,
) {
    ProductAsyncImage(
        thumb = ProductThumb(ref = ref, maxEdgePx = maxEdgePx),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        onState = onState,
    )
}
