@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rosuh.easywatermark.session

import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.font.IosWatermarkFontAccess
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.repo.IosIconPersistence
import me.rosuh.easywatermark.render.IosByteArrayInterop
import me.rosuh.easywatermark.render.IosFinalRenderSpine
import me.rosuh.easywatermark.render.IosRenderRequest
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile

/**
 * iOS [ExportPipelinePort] (C3): full-resolution Final Export through [IosFinalRenderSpine] →
 * [CommonWatermarkPipeline], honoring [UserPreferences] format/quality and per-item offset.
 *
 * Snapshots path/config/prefs/offset **before** source/temp IO. Does not apply a preview max-edge
 * cap. [MediaRef.value] is a readable filesystem path; returns temp path under [NSTemporaryDirectory].
 *
 * Issue 22 §2.5: atomic write of encoded bytes precedes [ImageInfo] width/height mutation.
 * D1: returns typed [ExportOutcome] with [ExportedMedia] (ref/dims/format/bytes).
 *
 * Optional internal [textFontFamilyProvider] construction seam for Text-mode only (tests).
 * Production defaults to [FontFamily.Default] (ADR-0025). Image mode never invokes the provider.
 */
/** J5: Session export port — not called from Swift. */
internal class IosExportPipelinePort internal constructor(
    private val textFontFamilyProvider: (WatermarkFontRef) -> FontFamily?,
    private val fontAccess: IosWatermarkFontAccess? = null,
    /** ADR-0048: read per photo; [ExportTarget.ShareCache] writes into [shareFiles]. */
    private val target: () -> ExportTarget = { IosShareExportRouting.target },
    private val shareFiles: IosShareExportFiles = IosShareExportRouting.files,
) : ExportPipelinePort {

    /** Production entry: resolve the request config's font identity. */
    constructor() : this(
        textFontFamilyProvider = { _ -> FontFamily.Default },
        fontAccess = IosWatermarkFontAccess(),
    )

    /** Test seam: ignore stored identity and return an injected family. */
    internal constructor(
        textFontFamilyProvider: () -> FontFamily?,
        target: () -> ExportTarget = { ExportTarget.Gallery },
        shareFiles: IosShareExportFiles = IosShareExportRouting.files,
    ) : this(
        textFontFamilyProvider = { _ -> textFontFamilyProvider() },
        fontAccess = null,
        target = target,
        shareFiles = shareFiles,
    )

    /**
     * Test-only atomic-write override so a failed write can be forced without message parsing
     * or real filesystem failure. Production leaves this null and uses Foundation `writeToFile`.
     */
    internal var atomicWriteOverrideForTests: ((bytes: ByteArray, path: String) -> Boolean)? = null

    override suspend fun exportOne(
        imageInfo: ImageInfo,
        config: WaterMark,
        prefs: UserPreferences,
    ): ExportOutcome {
        return try {
            // Freeze identity before any filesystem IO (C3).
            val path = imageInfo.uri.value
            val request = IosRenderRequest(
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
            val data: NSData = NSData.dataWithContentsOfFile(path)
                ?: return ExportOutcome.failure(
                    ExportFailure.SourceDecode(message = "Source not readable: $path"),
                )
            // H2: sequential scopes — drop source/icon byte arrays after encode before write
            // so peak is not source+icon+encoded+file simultaneously longer than needed.
            val encoded = run {
                val imageBytes = IosByteArrayInterop.fromNSData(data)
                val iconBytes: ByteArray? = if (config.markMode == WatermarkMode.Image) {
                    IosIconPersistence.readIconBytes(config.iconUri)
                } else {
                    null
                }
                // Text only: never call the provider in Image mode (C4.3 seam).
                val fontFamily = if (config.markMode == WatermarkMode.Text) {
                    val access = fontAccess
                    if (access != null) {
                        when (val resolution = access.resolve(config.fontRef)) {
                            is FontResolution.Success -> resolution.family
                            is FontResolution.Failure -> {
                                return ExportOutcome.failure(
                                    ExportFailure.Render(message = resolution.reason),
                                )
                            }
                        }
                    } else {
                        textFontFamilyProvider(config.fontRef)
                    }
                } else {
                    null
                }
                try {
                    IosFinalRenderSpine.renderAndEncode(
                        imageBytes = imageBytes,
                        request = request,
                        iconBytes = iconBytes,
                        fontFamily = fontFamily,
                    )
                } catch (e: Exception) {
                    return ExportOutcome.failure(
                        ExportFailure.Render(message = e.message ?: "iOS render failed"),
                    )
                }
                // imageBytes / iconBytes fall out of scope; only encoded retained for write.
            }
            val ext = encoded.format.fileExtension
            // ADR-0048: a share run writes into the share folder (never Photos); else the gallery
            // export's temp file, which the host then saves to Photos.
            val outPath = if (target() == ExportTarget.ShareCache) {
                shareFiles.newPath(ext)
            } else {
                NSTemporaryDirectory() + "ewm_out_" + NSUUID().UUIDString + "." + ext
            }
            // Issue 22 §2.5 steps 7–8: write first; mutate dimensions only after success.
            val ok = writeEncodedBytes(encoded.bytes, outPath)
            if (!ok) {
                // A failed write leaves nothing behind (an atomic write keeps no part file; this
                // also covers a writer that does).
                NSFileManager.defaultManager.removeItemAtPath(outPath, null)
                return ExportOutcome.failure(
                    ExportFailure.Persistence(message = "Failed to write $outPath"),
                )
            }
            imageInfo.width = encoded.width
            imageInfo.height = encoded.height
            ExportOutcome.success(
                ExportedMedia(
                    ref = MediaRef(outPath),
                    width = encoded.width,
                    height = encoded.height,
                    format = encoded.format,
                    byteCount = encoded.bytes.size.toLong(),
                ),
            )
        } catch (e: Exception) {
            ExportOutcome.failure(
                ExportFailure.Io(message = e.message ?: "iOS export failed"),
            )
        }
    }

    private fun writeEncodedBytes(bytes: ByteArray, path: String): Boolean {
        val override = atomicWriteOverrideForTests
        return if (override != null) {
            override(bytes, path)
        } else {
            IosByteArrayInterop.toNSData(bytes).writeToFile(path, atomically = true)
        }
    }
}
