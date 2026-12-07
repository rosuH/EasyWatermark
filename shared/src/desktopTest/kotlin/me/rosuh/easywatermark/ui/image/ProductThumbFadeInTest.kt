@file:OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)

package me.rosuh.easywatermark.ui.image

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.compose.AsyncImagePainter
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface

/**
 * A product thumb fades in over its well when it really loads, and is drawn at once when the
 * memory cache already holds it. Runs the product loader and desktop Fetcher on a real file: a
 * white photo over a black well, so a frame's opacity is the red channel of the thumb's centre.
 */
class ProductThumbFadeInTest {

    @Test
    fun aFreshLoad_passesThroughPartialOpacity_andEndsOpaque_atFullMotion() {
        val frames = opacityFromSuccess(MotionPolicy.Full, warm = false)
        assertEquals(DataSource.DISK, frames.source, "a fresh file is read, not served from memory")
        assertTrue(frames.beforeSuccess.all { it < BLANK }, "the well shows while loading: ${frames.beforeSuccess}")
        assertTrue(frames.fromSuccess.first() < BLANK, "the fade starts transparent: ${frames.fromSuccess}")
        assertTrue(frames.fromSuccess.any { it in BLANK..OPAQUE }, "a frame is partly transparent: ${frames.fromSuccess}")
        assertTrue(frames.fromSuccess.zipWithNext().all { (a, b) -> b >= a - EPS }, "the fade only rises: ${frames.fromSuccess}")
        assertTrue(frames.fromSuccess.last() > OPAQUE, "it ends fully opaque: ${frames.fromSuccess}")
        // dur-quick (160 ms) in 16 ms frames: about ten frames, never one.
        val partial = frames.fromSuccess.count { it in BLANK..OPAQUE }
        assertTrue(partial >= 5, "the fade spans several frames ($partial): ${frames.fromSuccess}")
    }

    @Test
    fun aMemoryCacheHit_isOpaqueOnItsFirstFrame() {
        val frames = opacityFromSuccess(MotionPolicy.Full, warm = true)
        assertEquals(DataSource.MEMORY_CACHE, frames.source)
        assertTrue(frames.beforeSuccess.isEmpty(), "a memory hit resolves before the first frame: ${frames.beforeSuccess}")
        assertTrue(frames.fromSuccess.all { it > OPAQUE }, "every frame is opaque, the first included: ${frames.fromSuccess}")
    }

    @Test
    fun motionOff_isAHardCut_withNoIntermediateFrame() {
        val frames = opacityFromSuccess(MotionPolicy.Off, warm = false)
        assertEquals(DataSource.DISK, frames.source)
        assertTrue(frames.beforeSuccess.all { it < BLANK }, "the well shows while loading: ${frames.beforeSuccess}")
        assertTrue(frames.fromSuccess.all { it > OPAQUE }, "opaque from the frame it loads on: ${frames.fromSuccess}")
    }

    @Test
    fun fadeInOff_keepsTheHardCut_forTheEditorPreviewWaitThumb() {
        val frames = opacityFromSuccess(MotionPolicy.Full, warm = false, fadeIn = false)
        assertEquals(DataSource.DISK, frames.source)
        assertTrue(frames.fromSuccess.all { it > OPAQUE }, "opaque from the frame it loads on: ${frames.fromSuccess}")
    }

    @Test
    fun reducedMotion_keepsAShorterFade() {
        val full = opacityFromSuccess(MotionPolicy.Full, warm = false).fromSuccess
        val reduced = opacityFromSuccess(MotionPolicy.Reduced, warm = false).fromSuccess
        assertTrue(reduced.last() > OPAQUE, "it ends fully opaque: $reduced")
        val firstOpaqueFull = full.indexOfFirst { it > OPAQUE }
        val firstOpaqueReduced = reduced.indexOfFirst { it > OPAQUE }
        assertTrue(
            firstOpaqueReduced in 1 until firstOpaqueFull,
            "Reduced (× 0.4) reaches opaque sooner than Full: $reduced vs $full",
        )
    }

    private class Frames(val source: DataSource?, val beforeSuccess: List<Float>, val fromSuccess: List<Float>)

    /**
     * Composes one [ProductAsyncImage] under [policy] with the clock paused, steps frames until its
     * load succeeds, then records [AFTER_FRAMES] more. [warm] first puts the thumb in the memory
     * cache under the product key, as a thumb shown before (LazyRow recycle, scrolling back).
     */
    private fun opacityFromSuccess(policy: MotionPolicy, warm: Boolean, fadeIn: Boolean = true): Frames {
        val file = writeWhitePng()
        val thumb = ProductThumb(ref = MediaRef(file.absolutePath), maxEdgePx = ProductThumb.UI_THUMB_MAX_EDGE)
        val context = PlatformContext.INSTANCE
        // A fresh loader per run: an empty memory cache unless this run warms it. setUnsafe as
        // ExportRowThumbRecoveryTest: the singleton may already exist in this JVM.
        val loader = buildProductImageLoader(context)
        SingletonImageLoader.setUnsafe(loader)
        if (warm) {
            val warmed = runBlocking {
                loader.execute(
                    ImageRequest.Builder(context)
                        .data(thumb)
                        .memoryCacheKey(productThumbCacheKey(thumb.ref.value, thumb.maxEdgePx))
                        .size(thumb.maxEdgePx)
                        .scale(Scale.FILL)
                        .precision(Precision.INEXACT)
                        .build(),
                )
            }
            assertIs<SuccessResult>(warmed)
        }
        val states = CopyOnWriteArrayList<AsyncImagePainter.State>()
        val before = mutableListOf<Float>()
        val after = mutableListOf<Float>()
        try {
            runSkikoComposeUiTest(size = Size(SIZE.toFloat(), SIZE.toFloat()), density = Density(1f)) {
                mainClock.autoAdvance = false
                setContent {
                    ProvideMotionPolicy(policy) {
                        Box(Modifier.size(SIZE.dp).background(Color.Black)) {
                            ProductAsyncImage(
                                thumb = thumb,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize().testTag(TAG),
                                onState = { states += it },
                                fadeIn = fadeIn,
                            )
                        }
                    }
                }
                val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
                while (states.none { it is AsyncImagePainter.State.Success }) {
                    check(System.currentTimeMillis() < deadline) { "the thumb never loaded: $states" }
                    check(states.none { it is AsyncImagePainter.State.Error }) { "the thumb failed: $states" }
                    before += opacity()
                    Thread.sleep(POLL_MS)
                    mainClock.advanceTimeByFrame()
                }
                after += opacity()
                repeat(AFTER_FRAMES) {
                    mainClock.advanceTimeByFrame()
                    after += opacity()
                }
            }
        } finally {
            file.delete()
        }
        val success = states.filterIsInstance<AsyncImagePainter.State.Success>().first()
        return Frames(success.result.dataSource, before, after)
    }

    /** The thumb centre's red channel: 0 is the black well, 1 the white photo fully opaque. */
    private fun ComposeUiTest.opacity(): Float {
        val map = onNodeWithTag(TAG).captureToImage().toPixelMap()
        return map[map.width / 2, map.height / 2].red
    }

    private fun writeWhitePng(): File {
        val surface = Surface.makeRasterN32Premul(PHOTO_EDGE, PHOTO_EDGE)
        surface.canvas.clear(0xFFFFFFFF.toInt())
        val image = surface.makeImageSnapshot()
        val data = requireNotNull(image.encodeToData(EncodedImageFormat.PNG))
        val file = File.createTempFile("ewm-thumb-fade-", ".png")
        file.writeBytes(data.bytes)
        image.close()
        surface.close()
        return file
    }

    private companion object {
        const val TAG = "thumbFade"
        const val SIZE = 64
        const val PHOTO_EDGE = 96
        const val BLANK = 0.05f
        const val OPAQUE = 0.95f
        const val EPS = 0.01f
        const val AFTER_FRAMES = 20
        const val POLL_MS = 5L
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
