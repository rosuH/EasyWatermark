package me.rosuh.easywatermark.session

import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.font.DesktopWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.render.DesktopExportIcon
import me.rosuh.easywatermark.render.DesktopOutputNames
import me.rosuh.easywatermark.render.DesktopRenderRequest
import me.rosuh.easywatermark.render.DesktopRenderSaveSpine
import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * Desktop [ExportPipelinePort]: validates a source file, chooses a **unique** output under
 * [outputDirProvider], and delegates render/write to [DesktopRenderSaveSpine].
 *
 * Freezes path, config, prefs, and [ImageInfo.offsetX]/[ImageInfo.offsetY] into
 * [DesktopRenderRequest] **before** source/destination IO (C2 review-fix). Unique naming is an
 * export destination policy (not the spine): [DesktopOutputNames] hands each photo its own name, in
 * batch order.
 * Returns typed [ExportOutcome] (D1); may still mutate width/height for legacy UI.
 *
 * [exportOne] may run for several photos at once ([maxParallelExports]). They share one decoded
 * icon, which the host frees with [releaseIcon] when the run is over.
 */
class DesktopExportPipelinePort(
    private val outputDirProvider: () -> File,
    private val fontAccess: DesktopWatermarkFontAccess = DesktopWatermarkFontAccess(),
) : ExportPipelinePort {

    private val icon = DesktopExportIcon()

    @Volatile
    private var names = DesktopOutputNames.Run()

    /** Whether the run in progress, or else the last one, takes several photos at once. */
    @Volatile
    var isParallel = false
        private set

    override fun maxParallelExports(images: List<ImageInfo>): Int {
        names.end()
        names = DesktopOutputNames.Run(images.map { it.uri })
        return desktopParallelExports(images).also { isParallel = it > 1 }
    }

    /** Frees the icon the last run decoded, after the last photo that still draws it. */
    fun releaseIcon() = icon.release()

    override suspend fun exportOne(
        imageInfo: ImageInfo,
        config: WaterMark,
        prefs: UserPreferences,
    ): ExportOutcome {
        return try {
            // Snapshot all request identity before any filesystem IO (C2 review-fix).
            val photo = imageInfo.uri
            val path = photo.value
            val names = this.names
            val request = DesktopRenderRequest(
                config = config,
                prefs = prefs,
                offsetX = imageInfo.offsetX,
                offsetY = imageInfo.offsetY,
            )
            if (path.isBlank()) {
                return ExportOutcome.failure(
                    ExportFailure.SourceDecode(message = "Empty image path"),
                )
            }
            val source = File(path)
            if (!source.isFile) {
                return ExportOutcome.failure(
                    ExportFailure.SourceDecode(message = "Source not a file: $path"),
                )
            }
            val bytes = source.readBytes()
            val outDir = outputDirProvider()
            outDir.mkdirs()
            val fontFamily = if (config.markMode == WatermarkMode.Text) {
                when (val resolution = fontAccess.resolve(config.fontRef)) {
                    is FontResolution.Success -> resolution.family
                    is FontResolution.Failure -> {
                        return ExportOutcome.failure(
                            ExportFailure.Render(message = resolution.reason),
                        )
                    }
                }
            } else {
                null
            }
            val saved = names.withName(photo, outDir, prefs.outputFormat) { target ->
                DesktopRenderSaveSpine.renderAndSave(
                    imageBytes = bytes,
                    request = request,
                    target = target,
                    fontFamily = fontFamily,
                    icons = icon,
                )
            }
            // Legacy UI dims; success identity is ExportedMedia.
            imageInfo.width = saved.width
            imageInfo.height = saved.height
            ExportOutcome.success(
                ExportedMedia(
                    ref = saved.output,
                    width = saved.width,
                    height = saved.height,
                    format = saved.format,
                    byteCount = saved.outputByteCount.toLong(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            // Empty icon plan / missing icon file from spine require() — render-path failure.
            ExportOutcome.failure(
                ExportFailure.Render(message = e.message ?: "Desktop render failed"),
            )
        } catch (e: Exception) {
            ExportOutcome.failure(
                ExportFailure.Io(message = e.message ?: "Desktop export failed"),
            )
        }
    }
}

/**
 * How many of [images] to export at once.
 *
 * A photo keeps one core busy from decode to encode, so half the cores leave room for the UI, up to
 * [MAX_PARALLEL_EXPORTS]. Memory is the other limit: a photo's pixels are native memory, 4 bytes
 * each and twice that while an EXIF-turned one is copied; [DECODED_BYTES_PER_PIXEL] adds the source
 * and the encoded file, [FIXED_BYTES] what the watermark takes for a photo of any size. The budget is
 * as large as [maxHeapBytes], by default a quarter of the machine's memory, although most of it is spent
 * outside the heap.
 */
internal fun desktopParallelExports(
    images: List<ImageInfo>,
    cores: Int = Runtime.getRuntime().availableProcessors(),
    maxHeapBytes: Long = Runtime.getRuntime().maxMemory(),
): Int {
    val largest = images.maxOfOrNull { info ->
        val pixels = info.width.toLong() * info.height
        if (pixels > 1) pixels else UNKNOWN_SIZE_PIXELS
    } ?: return 1
    val byMemory = maxHeapBytes / (largest * DECODED_BYTES_PER_PIXEL + FIXED_BYTES)
    return minOf(byMemory, (cores / 2).toLong(), MAX_PARALLEL_EXPORTS.toLong()).coerceAtLeast(1).toInt()
}

/** Measured with ten 12 MP photos on 18 cores: 4 at once take 0.34 s, 6 take 0.24 s, 8 no less. */
private const val MAX_PARALLEL_EXPORTS = 6
private const val DECODED_BYTES_PER_PIXEL = 10L

/**
 * The watermark cell and, while an image cell is drawn, the scaled sticker: 16 MiB each at most
 * ([me.rosuh.easywatermark.render.WatermarkCellComposer.MAX_CELL_RASTER_EDGE_PX]).
 */
private const val FIXED_BYTES = 2L * 16 * 1024 * 1024

/** A photo whose header could not be read counts as one from a 48 MP camera. */
private const val UNKNOWN_SIZE_PIXELS = 48_000_000L
