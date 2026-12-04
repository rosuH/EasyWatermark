@file:OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)

package me.rosuh.easywatermark.ui.export

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import coil3.EventListener
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.ui.image.ProductThumb
import me.rosuh.easywatermark.ui.image.ProductThumbLoadPolicy
import me.rosuh.easywatermark.ui.image.buildProductImageLoader
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.save.ExportFailureUserKind
import me.rosuh.easywatermark.ui.save.ExportRecoveryUi
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface

/**
 * export-failure-recovery: the photo could not be read when the export list first asked for its
 * thumb (the export failed on it too), then it reads again and Retry failed exports it. The row's
 * thumb must then show the photo, not stay blank on the Error its first load ended in. Runs the
 * product loader and Fetcher on a real file, damaged and then repaired in place (same ref).
 */
class ExportRowThumbRecoveryTest {

    private class Row(val ref: MediaRef) {
        var state by mutableStateOf(EwmExportItemState.Idle)
        var saving by mutableStateOf(false)
        var finished by mutableStateOf(false)

        fun panel(): EditorExportPanel {
            val ok = if (state == EwmExportItemState.Done) 1 else 0
            val failed = if (state == EwmExportItemState.Failed) 1 else 0
            return EditorExportPanel(
                recovery = ExportRecoveryUi.fromJob(saving, finished, ok, failed, ok + failed, totalCount = 1),
                items = listOf(
                    EditorExportItem(
                        key = ref.value,
                        ref = ref,
                        stem = "photo",
                        extension = ".png",
                        widthPx = THUMB_W,
                        heightPx = THUMB_H,
                        state = state,
                        failure = if (state == EwmExportItemState.Failed) ExportFailureUserKind.SourceDecode else null,
                    ),
                ),
                format = ImageFormat.JPEG,
                quality = 80,
                destination = EditorExportDestination.Album,
                onFormatChange = {},
                onQualityChange = {},
                onExport = {},
                onCancel = {},
                onRetryFailed = {},
            )
        }
    }

    @Test
    fun retriedRow_showsThumb_onceTheSourceReadsAgain() {
        val file = File.createTempFile("ewm-export-row-thumb-", ".png")
        file.writeBytes("EWM deliberate source decode failure".encodeToByteArray())
        val ref = MediaRef(file.absolutePath)
        val errors = AtomicInteger()
        val successes = AtomicInteger()
        val ours = { request: ImageRequest -> (request.data as? ProductThumb)?.ref == ref }
        val loader = buildProductImageLoader(PlatformContext.INSTANCE).newBuilder()
            .eventListener(
                object : EventListener() {
                    override fun onError(request: ImageRequest, result: ErrorResult) {
                        if (ours(request)) errors.incrementAndGet()
                    }

                    override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                        if (ours(request)) successes.incrementAndGet()
                    }
                },
            )
            .build()
        // setUnsafe as StickerPanelWitnessUiTest: another class in this JVM may have created the
        // singleton already; the product loader is what every product thumb asks.
        SingletonImageLoader.setUnsafe(loader)
        try {
            runSkikoComposeUiTest(size = Size(WIDTH.toFloat(), HEIGHT.toFloat()), density = Density(1f)) {
                // The export has failed on the source (the list opens on that result).
                val row = Row(ref).apply {
                    finished = true
                    state = EwmExportItemState.Failed
                }
                setContent {
                    KitTestHost(KitTheme.DarkTouch, DpSize(WIDTH.dp, HEIGHT.dp), MotionPolicy.Off) {
                        EditorExportSheet(
                            EditorExportBinding(open = true, running = row.saving, onDismiss = {}, onCancel = {}) {
                                row.panel()
                            },
                        )
                    }
                }
                // The list's first load and its retries all fail: the source does not decode.
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MS) { errors.get() >= 1 + ProductThumbLoadPolicy.MAX_RETRIES }
                waitForIdle()
                assertEquals(0, successes.get(), "a damaged source must not load")
                assertTrue(thumbPixels() == 0, "nothing of the photo shows while it cannot be read")

                // The photo reads again (repaired in place: the same ref) and Retry failed exports it.
                file.writeBytes(solidPng())
                row.state = EwmExportItemState.Done
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MS) { successes.get() > 0 }
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MS) { thumbPixels() > MIN_THUMB_PIXELS }
            }
        } finally {
            file.delete()
        }
    }

    /** Pixels of the photo's own colour in the export's content (the theme has no pure magenta). */
    private fun ComposeUiTest.thumbPixels(): Int {
        val map = onNodeWithTag(EditorExportTags.Content, useUnmergedTree = true).captureToImage().toPixelMap()
        var count = 0
        for (y in 0 until map.height) {
            for (x in 0 until map.width) {
                val c = map[x, y]
                if (c.red > 0.9f && c.green < 0.1f && c.blue > 0.9f) count++
            }
        }
        return count
    }

    private fun solidPng(): ByteArray {
        val surface = Surface.makeRasterN32Premul(THUMB_W, THUMB_H)
        surface.canvas.clear(0xFFFF00FF.toInt())
        val image = surface.makeImageSnapshot()
        val data = requireNotNull(image.encodeToData(EncodedImageFormat.PNG))
        val bytes = data.bytes
        image.close()
        surface.close()
        return bytes
    }

    private companion object {
        const val WIDTH = 400
        const val HEIGHT = 900
        const val THUMB_W = 96
        const val THUMB_H = 64
        const val MIN_THUMB_PIXELS = 100
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
