@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rosuh.easywatermark.session

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.render.IosByteArrayInterop
import org.jetbrains.skia.EncodedImageFormat
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.jetbrains.skia.Image as SkiaImage

/**
 * ADR-0050 iOS share without saving, session side: the share folder ([IosShareExportFiles]) and the
 * export port's routing of a share run into it (no `ewm_out_*` gallery temp, no EXIF, nothing left
 * by a failed write).
 */
class IosShareExportTest {

    private val dir = NSTemporaryDirectory().trimEnd('/') + "/ewm_share_test_" + NSUUID().UUIDString + "/"
    private val files = IosShareExportFiles(dir)
    private val fm = NSFileManager.defaultManager

    @AfterTest
    fun cleanUp() {
        fm.removeItemAtPath(dir, null)
    }

    private fun touch(path: String) {
        assertTrue(IosByteArrayInterop.toNSData(byteArrayOf(1, 2, 3)).writeToFile(path, atomically = true))
    }

    private fun listDir(): List<String> =
        fm.contentsOfDirectoryAtPath(dir, null)?.filterIsInstance<String>().orEmpty()

    @Test
    fun newPath_isInTheShareFolder_andUnique() {
        val a = files.newPath("jpg")
        val b = files.newPath("jpg")
        assertTrue(a.startsWith(dir + IosShareExportFiles.FILE_PREFIX) && a.endsWith(".jpg"), a)
        assertTrue(a != b)
        assertTrue(files.owns(a))
        assertTrue(fm.fileExistsAtPath(dir), "newPath creates the folder")
    }

    @Test
    fun delete_removesOnlyShareFiles() {
        val share = files.newPath("png").also(::touch)
        val galleryTemp = NSTemporaryDirectory() + "ewm_out_" + NSUUID().UUIDString + ".png"
        touch(galleryTemp)
        try {
            assertFalse(files.owns(galleryTemp))
            assertFalse(files.owns(dir + "nested/x.png"))
            assertEquals(1, files.delete(listOf(share, galleryTemp)))
            assertFalse(fm.fileExistsAtPath(share))
            assertTrue(fm.fileExistsAtPath(galleryTemp), "a gallery export temp is never removed here")
        } finally {
            fm.removeItemAtPath(galleryTemp, null)
        }
    }

    @Test
    fun sweep_removesLeftovers_keepsTheBatchOutputs() {
        val keep = files.newPath("jpg").also(::touch)
        val left1 = files.newPath("jpg").also(::touch)
        val left2 = files.newPath("png").also(::touch)
        assertEquals(2, files.sweep(keep = setOf(keep)))
        assertEquals(listOf(keep.removePrefix(dir)), listDir())
        assertEquals(1, files.sweep())
        assertTrue(listDir().isEmpty())
        assertFalse(fm.fileExistsAtPath(left1) || fm.fileExistsAtPath(left2))
        assertEquals(0, IosShareExportFiles(dir + "missing/").sweep(), "a missing folder is empty")
    }

    // ─── Port routing ────────────────────────────────────────────────────────

    private fun sourceJpegWithExif(): String {
        val bmp = ImageBitmap(48, 32, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(48f, 32f)) {
            drawRect(Color(0xFF203040))
            drawRect(Color.White, topLeft = Offset.Zero, size = Size(24f, 16f))
        }
        val base = SkiaImage.makeFromBitmap(bmp.asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG)!!.bytes
        // An EXIF APP1 (orientation 1) the export must not carry over.
        val tiff = byteArrayOf(
            0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
            0x00, 0x01, 0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01,
            0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        val payload = EXIF_ID + tiff
        val len = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len ushr 8).toByte(), (len and 0xFF).toByte()) + payload
        val jpeg = byteArrayOf(base[0], base[1]) + app1 + base.copyOfRange(2, base.size)
        val path = NSTemporaryDirectory() + "ewm_share_src_" + NSUUID().UUIDString + ".jpg"
        assertTrue(IosByteArrayInterop.toNSData(jpeg).writeToFile(path, atomically = true))
        return path
    }

    /** Typed so the test seam's `() -> FontFamily?` constructor is the one picked. */
    private val monospace: () -> FontFamily? = { FontFamily.Monospace }

    private fun textConfig() = WaterMark.default.copy(text = "share", markMode = WatermarkMode.Text, textSize = 12f)

    private fun containsExif(bytes: ByteArray): Boolean =
        (0..bytes.size - EXIF_ID.size).any { i -> EXIF_ID.indices.all { bytes[i + it] == EXIF_ID[it] } }

    @Test
    fun port_shareTarget_writesIntoTheShareFolder_withoutExif() = runBlocking {
        val src = sourceJpegWithExif()
        try {
            val port = IosExportPipelinePort(
                textFontFamilyProvider = monospace,
                target = { ExportTarget.ShareCache },
                shareFiles = files,
            )
            val result = port.exportOne(ImageInfo(MediaRef(src)), textConfig(), UserPreferences(ImageFormat.JPEG, 80))
            assertIs<ExportOutcome.Success>(result, "share export must succeed: $result")
            val out = result.media.ref.value
            assertTrue(files.owns(out), "share output must be in the share folder: $out")
            assertFalse(out.contains("ewm_out_"), "a share run writes no gallery temp")
            val bytes = IosByteArrayInterop.fromNSData(NSData.dataWithContentsOfFile(out)!!)
            assertTrue(bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte(), "JPEG output")
            assertTrue(containsExif(IosByteArrayInterop.fromNSData(NSData.dataWithContentsOfFile(src)!!)), "fixture has EXIF")
            assertFalse(containsExif(bytes), "share output carries no EXIF")
        } finally {
            fm.removeItemAtPath(src, null)
        }
    }

    @Test
    fun port_targetIsTheOneAtTheStartOfThePhoto() = runBlocking {
        val src = sourceJpegWithExif()
        try {
            var target = ExportTarget.ShareCache
            // The font is asked for after the photo has started and before its file is written.
            val switching: () -> FontFamily? = {
                target = ExportTarget.Gallery
                FontFamily.Monospace
            }
            val port = IosExportPipelinePort(
                textFontFamilyProvider = switching,
                target = { target },
                shareFiles = files,
            )
            val result = port.exportOne(ImageInfo(MediaRef(src)), textConfig(), UserPreferences(ImageFormat.JPEG, 80))
            assertIs<ExportOutcome.Success>(result)
            assertEquals(ExportTarget.Gallery, target)
            assertTrue(files.owns(result.media.ref.value), "a share photo stays out of the gallery temps")
        } finally {
            fm.removeItemAtPath(src, null)
        }
    }

    @Test
    fun port_galleryTarget_keepsTheGalleryTemp() = runBlocking {
        val src = sourceJpegWithExif()
        var out: String? = null
        try {
            val port = IosExportPipelinePort(
                textFontFamilyProvider = monospace,
                target = { ExportTarget.Gallery },
                shareFiles = files,
            )
            val result = port.exportOne(ImageInfo(MediaRef(src)), textConfig(), UserPreferences(ImageFormat.PNG, 80))
            assertIs<ExportOutcome.Success>(result)
            out = result.media.ref.value
            assertTrue(out.startsWith(NSTemporaryDirectory() + "ewm_out_"), out)
            assertTrue(listDir().isEmpty(), "a gallery run writes nothing into the share folder")
        } finally {
            fm.removeItemAtPath(src, null)
            out?.let { fm.removeItemAtPath(it, null) }
        }
    }

    @Test
    fun port_shareTarget_failedWrite_leavesNoFile() = runBlocking {
        val src = sourceJpegWithExif()
        try {
            val port = IosExportPipelinePort(
                textFontFamilyProvider = monospace,
                target = { ExportTarget.ShareCache },
                shareFiles = files,
            )
            // A writer that leaves a part file and then reports failure.
            port.atomicWriteOverrideForTests = { bytes, path ->
                IosByteArrayInterop.toNSData(bytes.copyOf(8)).writeToFile(path, atomically = false)
                false
            }
            val result = port.exportOne(ImageInfo(MediaRef(src)), textConfig(), UserPreferences(ImageFormat.JPEG, 80))
            assertIs<ExportOutcome.Failure>(result)
            assertIs<ExportFailure.Persistence>(result.failure)
            assertTrue(listDir().isEmpty(), "failed share write leaves nothing: ${listDir()}")
        } finally {
            fm.removeItemAtPath(src, null)
        }
    }

    private companion object {
        val EXIF_ID = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)
    }
}
