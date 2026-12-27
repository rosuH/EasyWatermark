package me.rosuh.easywatermark.session

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.Matrix
import android.net.Uri
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.AndroidCommonRaster
import me.rosuh.easywatermark.utils.bitmap.decodeBitmapFromUri
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The export draws the watermark into the decoded photo. Its files must hold the pixels of the path it
 * replaced ([bakeWithNewFrames]): a new frame for the watermark, another one to put white behind it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidExportInPlacePixelTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val port = AndroidExportPipelinePort(appContext = app)

    private val config = WaterMark.default.copy(text = "in place", alpha = 180)

    @Test
    fun opaqueJpeg_everySizeGapAndMode() {
        val source = write("opaque.jpg", photo(translucent = false).jpeg())
        for (config in layouts()) {
            for (format in ImageFormat.entries) assertSameFile(source, config, format)
        }
    }

    @Test
    fun translucentPng_everySizeGapAndMode() {
        val source = write("translucent.png", photo(translucent = true).png())
        for (config in layouts()) {
            for (format in ImageFormat.entries) assertSameFile(source, config, format)
        }
    }

    @Test
    fun imageMode() {
        val source = write("icon-mode.png", photo(translucent = true).png())
        val icon = write("icon.png", photo(translucent = true, width = 60, height = 40).png())
        val config = config.copy(
            markMode = WatermarkMode.Image,
            iconUri = MediaRef(Uri.fromFile(icon).toString()),
        )
        val iconBitmap = BitmapFactory.decodeFile(icon.path)
        for (format in ImageFormat.entries) assertSameFile(source, config, format, icon = iconBitmap)
    }

    @Test
    fun exifOrientations1To8() {
        val jpeg = photo(translucent = false).jpeg()
        for (orientation in 1..8) {
            val source = write("exif-$orientation.jpg", withOrientation(jpeg, orientation))
            for (format in ImageFormat.entries) {
                assertSameFile(source, config, format, orientation)
                assertSameFile(source, config.copy(tileMode = WatermarkTileMode.CLAMP), format, orientation)
            }
        }
    }

    @Test
    fun displayP3_isConvertedIntoANewFrame() = runBlocking {
        val p3 = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
        Canvas(p3).drawBitmap(photo(translucent = false), 0f, 0f, null)
        val source = write("p3.jpg", p3.jpeg())
        val decoded = decode(source)
        assertFalse("the fixture must decode as wide gamut", decoded.colorSpace!!.isSrgb)
        assertNotSame(
            decoded,
            AndroidCommonRaster.composeForExport(app, decoded, config, infoOf(source)),
        )
        for (format in ImageFormat.entries) assertSameFile(source, config, format)
    }

    @Test
    fun srgbPhoto_takesNoSecondFrame() = runBlocking {
        for (orientation in listOf(1, 6)) {
            val source = write("frames-$orientation.jpg", withOrientation(photo(translucent = false).jpeg(), orientation))
            val decoded = decode(source)
            assertSame(decoded, AndroidCommonRaster.composeForExport(app, decoded, config, infoOf(source)))
        }
    }

    /** API 34: drawing leaves the gain map of an Ultra HDR photo in place, and JPEG would write it. */
    @Test
    fun gainmap_doesNotReachTheExport() = runBlocking {
        val source = write("ultra-hdr.jpg", photo(translucent = false).jpeg())
        val decoded = decode(source)
        decoded.gainmap = Gainmap(Bitmap.createBitmap(WIDTH / 2, HEIGHT / 2, Bitmap.Config.ARGB_8888))
        assertTrue(decoded.hasGainmap())
        val composed = AndroidCommonRaster.composeForExport(app, decoded, config, infoOf(source))
        assertSame(decoded, composed)
        assertFalse(composed.hasGainmap())
    }

    @Test
    fun opaquePhoto_becomesRgbPng_translucentOneKeepsAlpha() {
        val opaque = export(write("rgb.jpg", photo(translucent = false).jpeg()), config, ImageFormat.PNG)
        val translucent = export(write("rgba.png", photo(translucent = true).png()), config, ImageFormat.PNG)
        assertEquals(PNG_COLOR_RGB, opaque[PNG_COLOR_TYPE_AT])
        assertEquals(PNG_COLOR_RGBA, translucent[PNG_COLOR_TYPE_AT])
    }

    private fun layouts(): List<WaterMark> = buildList {
        for (size in listOf(1f, 14f, 60f)) {
            for ((hGap, vGap) in listOf(0 to 0, 40 to 150)) {
                add(config.copy(textSize = size, hGap = hGap, vGap = vGap))
            }
        }
        add(config.copy(tileMode = WatermarkTileMode.CLAMP, textSize = 60f, degree = 30f))
        add(config.copy(repeatOffsetX = 0.3f, repeatOffsetY = 0.6f, degree = 0f))
        add(config.copy(alpha = 0))
    }

    private fun assertSameFile(
        source: File,
        config: WaterMark,
        format: ImageFormat,
        orientation: Int = 1,
        icon: Bitmap? = null,
    ) {
        val name = "${source.name} $format size=${config.textSize} gaps=${config.hGap}/${config.vGap} ${config.tileMode}"
        val expected = bakeWithNewFrames(source, config, format, orientation, icon)
        val actual = export(source, config, format)
        if (format == ImageFormat.JPEG) {
            assertArrayEquals(name, expected, actual)
        } else {
            assertSamePixels(name, expected, actual)
        }
    }

    private fun assertSamePixels(name: String, expected: ByteArray, actual: ByteArray) {
        val old = BitmapFactory.decodeByteArray(expected, 0, expected.size)
        val new = BitmapFactory.decodeByteArray(actual, 0, actual.size)
        assertEquals(name, old.width to old.height, new.width to new.height)
        assertArrayEquals(name, old.pixels(), new.pixels())
    }

    private fun export(source: File, config: WaterMark, format: ImageFormat): ByteArray = runBlocking {
        val outcome = port.exportOne(infoOf(source), config, UserPreferences(format, QUALITY))
        assertTrue("$outcome", outcome is ExportOutcome.Success)
        val media = (outcome as ExportOutcome.Success).media
        val bytes = app.contentResolver.openInputStream(Uri.parse(media.ref.value))!!.use { it.readBytes() }
        assertEquals("reported size", bytes.size.toLong(), media.byteCount)
        bytes
    }

    /** What the export did before it composed in place, step by step. */
    private fun bakeWithNewFrames(
        source: File,
        config: WaterMark,
        format: ImageFormat,
        orientation: Int,
        icon: Bitmap?,
    ): ByteArray {
        val encoded = BitmapFactory.decodeFile(source.path)
        val matrix = uprightMatrix(orientation)
        val upright = if (matrix == null) {
            encoded
        } else {
            Bitmap.createBitmap(encoded, 0, 0, encoded.width, encoded.height, matrix, false)
        }
        val composed = AndroidCommonRaster.composeToBitmap(app, upright, config, infoOf(source), icon)
        if (format == ImageFormat.PNG) return composed.png()
        val flat = Bitmap.createBitmap(composed.width, composed.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(composed, 0f, 0f, null)
        }
        return flat.jpeg()
    }

    private fun uprightMatrix(orientation: Int): Matrix? = Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f, 1f)
            3 -> setRotate(180f)
            4 -> { setRotate(180f); postScale(-1f, 1f) }
            5 -> { setRotate(90f); postScale(-1f, 1f) }
            6 -> setRotate(90f)
            7 -> { setRotate(-90f); postScale(-1f, 1f) }
            8 -> setRotate(-90f)
            else -> return null
        }
    }

    private suspend fun decode(source: File): Bitmap =
        decodeBitmapFromUri(app.contentResolver, Uri.fromFile(source)).data!!.bitmap

    private fun infoOf(source: File) = ImageInfo(
        uri = MediaRef(Uri.fromFile(source).toString()),
        offsetX = 0.2f,
        offsetY = 0.7f,
    )

    /** Every pixel differs from its neighbours, so that a shift or a wrong blend cannot hide. */
    private fun photo(translucent: Boolean, width: Int = WIDTH, height: Int = HEIGHT): Bitmap {
        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val alpha = if (translucent) (x * 255 / (width - 1)) else 255
            Color.argb(alpha, (x * 7 + y) and 0xFF, (y * 5 + x * 3) and 0xFF, (x xor y) * 11 and 0xFF)
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun write(name: String, bytes: ByteArray) = File(app.cacheDir, "in-place-$name").apply { writeBytes(bytes) }

    private fun Bitmap.jpeg() = encoded(Bitmap.CompressFormat.JPEG)

    private fun Bitmap.png() = encoded(Bitmap.CompressFormat.PNG)

    private fun Bitmap.encoded(format: Bitmap.CompressFormat): ByteArray =
        ByteArrayOutputStream().also { compress(format, QUALITY, it) }.toByteArray()

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    /** An APP1 segment with the orientation tag alone, right after SOI. */
    private fun withOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        val exif = "Exif".toByteArray() + ByteArray(2) + byteArrayOf(
            0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8,
            0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0,
            0, 0, 0, 0,
        )
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (exif.size + 2).toByte()) + exif
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    private companion object {
        const val WIDTH = 240
        const val HEIGHT = 170
        const val QUALITY = 90
        const val PNG_COLOR_TYPE_AT = 25
        const val PNG_COLOR_RGB: Byte = 2
        const val PNG_COLOR_RGBA: Byte = 6
    }
}
