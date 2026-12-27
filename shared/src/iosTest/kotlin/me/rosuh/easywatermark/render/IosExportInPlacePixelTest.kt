@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import kotlin.native.internal.NativePtr
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceDisplayP3
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMutableData
import platform.Foundation.NSMutableDictionary
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.numberWithInt
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.posix.RTLD_DEFAULT
import platform.posix.dlsym

/**
 * The export draws and encodes in the decoded bitmap itself. Its files must hold the pixels of the
 * old chain, which had a frame per step and is still there as [IosFinalRenderSpine.composeForExport]
 * and [IosFinalRenderSpine.encodeExplicitSrgb]. Sizes are odd and the content is noise, so that a
 * shifted, turned or converted frame cannot pass.
 */
class IosExportInPlacePixelTest {

    @Test
    fun jpeg_photos_in_every_exif_orientation() {
        val jpeg = skiaFile(EncodedImageFormat.JPEG)
        for (orientation in 1..8) {
            val photo = withExifOrientation(jpeg, orientation)
            assertEveryOutputMatches("EXIF $orientation", photo)
            assertDecodesInPlace("EXIF $orientation", photo)
        }
    }

    @Test
    fun png_photos_with_and_without_alpha() {
        val opaque = skiaFile(EncodedImageFormat.PNG)
        val translucent = skiaFile(EncodedImageFormat.PNG, translucent = true)
        assertEveryOutputMatches("opaque PNG", opaque)
        assertEveryOutputMatches("translucent PNG", translucent)
        assertDecodesInPlace("opaque PNG", opaque)
        assertDecodesInPlace("translucent PNG", translucent)
        assertTrue(IosExportFrameDecoder.decode(IosByteArrayInterop.toNSData(opaque)).opaque)
        assertTrue(!IosExportFrameDecoder.decode(IosByteArrayInterop.toNSData(translucent)).opaque)
    }

    @Test
    fun display_p3_photos() {
        val jpeg = imageIoFile("public.jpeg", p3 = true)
        assertEveryOutputMatches("P3 JPEG", jpeg)
        assertEveryOutputMatches("P3 JPEG, EXIF 6", imageIoFile("public.jpeg", p3 = true, orientation = 6))
        assertEveryOutputMatches("P3 PNG", imageIoFile("public.png", p3 = true))
        assertDecodesInPlace("P3 JPEG", jpeg)
    }

    @Test
    fun heic_photos() {
        for (p3 in listOf(false, true)) for (orientation in listOf(1, 3, 6, 8)) {
            assertEveryOutputMatches("HEIC p3=$p3 EXIF $orientation", imageIoFile("public.heic", p3, orientation))
        }
    }

    /** Skia hands these out differently from its lazy image, so they take the old decoder. */
    @Test
    fun files_the_in_place_decoder_leaves_alone() {
        val grey = greyJpeg()
        assertNull(IosExportFrameDecoder.decodeWithCodec(IosByteArrayInterop.toNSData(grey)))
        assertEveryOutputMatches("grey JPEG", grey)

        val whole = skiaFile(EncodedImageFormat.JPEG)
        assertEveryOutputMatches("truncated JPEG", whole.copyOf(whole.size * 2 / 3))
    }

    @Test
    fun exported_frame_is_released_and_the_photo_file_is_not_written() {
        val photo = IosByteArrayInterop.toNSData(skiaFile(EncodedImageFormat.PNG, translucent = true))
        val before = IosByteArrayInterop.fromNSData(photo)
        val frame = IosExportFrameDecoder.decode(photo)
        assertTrue(!frame.bitmap.isImmutable)
        frame.bitmap.erase(0)
        assertContentEquals(before, IosByteArrayInterop.fromNSData(photo))
        frame.bitmap.close()
    }

    /**
     * The next photo of a batch needs the memory of the last one, and the garbage collector does not
     * see it: nothing but the frame itself may still hold the pixels.
     */
    @Test
    fun a_closed_frame_leaves_no_owner_of_its_pixels() {
        val jpeg = skiaFile(EncodedImageFormat.JPEG)
        val photos = mapOf(
            "JPEG" to jpeg,
            "JPEG, EXIF 6" to withExifOrientation(jpeg, 6),
            "PNG" to skiaFile(EncodedImageFormat.PNG),
            "HEIC" to imageIoFile("public.heic", p3 = false),
            "grey JPEG" to greyJpeg(),
            "truncated JPEG" to jpeg.copyOf(jpeg.size * 2 / 3),
        )
        for ((label, photo) in photos) {
            val bitmap = IosExportFrameDecoder.decode(IosByteArrayInterop.toNSData(photo)).bitmap
            val pixels = assertNotNull(bitmap.peekPixels(), label).use { it.addr }
            assertTrue(isAllocated(pixels), label)
            CommonWatermarkPipeline.composeInto(
                target = bitmap.asComposeImageBitmap(),
                config = WaterMark.default.copy(text = "Closed"),
                env = IosTextRasterEnv.textRasterEnv(),
            )
            bitmap.close()
            assertFalse(isAllocated(pixels), label)
        }
    }

    /** Whether malloc still has the block at [address]; Kotlin/Native has no binding for `malloc_size`. */
    private fun isAllocated(address: NativePtr): Boolean {
        val mallocSize = checkNotNull(dlsym(RTLD_DEFAULT, "malloc_size"))
            .reinterpret<CFunction<(COpaquePointer?) -> ULong>>()
        return mallocSize(interpretCPointer<COpaque>(address)) > 0uL
    }

    /** One decoded icon per batch: the cell memo knows an icon by its bitmap. */
    @Test
    fun icon_is_decoded_once_for_equal_bytes() {
        val icon = skiaFile(EncodedImageFormat.PNG, translucent = true, width = 31, height = 17)
        val first = IosExportIcon.use(icon) { it.asSkiaBitmap() }
        assertTrue(first === IosExportIcon.use(icon.copyOf()) { it.asSkiaBitmap() })
        val other = IosExportIcon.use(skiaFile(EncodedImageFormat.PNG, width = 31, height = 17)) { it.asSkiaBitmap() }
        assertTrue(first !== other)
        IosExportIcon.release()
    }

    /** [a_closed_frame_leaves_no_owner_of_its_pixels] for the icon, which other photos may have drawn. */
    @Test
    fun a_released_icon_leaves_no_owner_of_its_pixels() {
        val icons = mapOf(
            "PNG" to skiaFile(EncodedImageFormat.PNG, translucent = true),
            "HEIC" to imageIoFile("public.heic", p3 = false),
        )
        for ((label, file) in icons) {
            val pixels = IosExportIcon.use(file) { icon ->
                CommonWatermarkPipeline.composeInto(
                    target = drawnBitmap(400, 300) {},
                    config = WaterMark.default.copy(markMode = WatermarkMode.Image),
                    env = IosTextRasterEnv.textRasterEnv(),
                    icon = icon,
                )
                assertNotNull(icon.asSkiaBitmap().peekPixels(), label).use { it.addr }
            }
            assertTrue(isAllocated(pixels), label)
            IosExportIcon.release()
            assertFalse(isAllocated(pixels), label)
        }
    }

    /** [IosImageDecoder.decode] draws the image itself, as Compose would. */
    @Test
    fun decoded_images_have_the_pixels_of_compose() {
        val jpeg = skiaFile(EncodedImageFormat.JPEG)
        val files = mapOf(
            "JPEG" to jpeg,
            "JPEG, EXIF 6" to withExifOrientation(jpeg, 6),
            "translucent PNG" to skiaFile(EncodedImageFormat.PNG, translucent = true),
            "P3 PNG" to imageIoFile("public.png", p3 = true),
            "grey JPEG" to greyJpeg(),
        )
        for ((label, file) in files) {
            val expected = SkiaImage.makeFromEncoded(file).toComposeImageBitmap().asSkiaBitmap()
            val actual = IosImageDecoder.decode(file).asSkiaBitmap()
            assertEquals(expected.imageInfo, actual.imageInfo, label)
            assertEquals(expected.isImmutable, actual.isImmutable, label)
            assertContentEquals(expected.readPixels(), actual.readPixels(), label)
        }
    }

    private fun assertDecodesInPlace(label: String, photo: ByteArray) {
        assertNotNull(IosExportFrameDecoder.decodeWithCodec(IosByteArrayInterop.toNSData(photo)), label)
    }

    private fun assertEveryOutputMatches(label: String, photo: ByteArray) {
        val text = WaterMark.default.copy(text = "In place", textSize = 20f, alpha = 140)
        val icon = skiaFile(EncodedImageFormat.PNG, translucent = true, width = 31, height = 17)
        val requests = listOf(
            text to null,
            text.copy(tileMode = WatermarkTileMode.CLAMP) to null,
            text.copy(markMode = WatermarkMode.Image) to icon,
        )
        for ((config, iconBytes) in requests) for (format in ImageFormat.entries) {
            val request = IosRenderRequest(config, UserPreferences(format, 83), offsetX = 0.3f, offsetY = 0.8f)
            val composed = IosFinalRenderSpine.composeForExport(photo, request, iconBytes, FontFamily.Default)
            val expected = IosFinalRenderSpine.encodeExplicitSrgb(composed, format, 83)
            val actual = IosFinalRenderSpine.renderAndEncode(photo, request, iconBytes, FontFamily.Default)
            val case = "$label, ${config.markMode}/${config.tileMode}, $format"
            assertEquals(composed.width to composed.height, actual.width to actual.height, case)
            if (format == ImageFormat.JPEG) {
                // Same encoder, same pixels, same label: the same file.
                assertContentEquals(expected, actual.bytes, case)
            } else {
                assertContentEquals(storedPixels(expected), storedPixels(actual.bytes), case)
            }
        }
    }

    private fun storedPixels(file: ByteArray): ByteArray {
        val image = SkiaImage.makeFromEncoded(file)
        val out = SkiaBitmap()
        check(out.allocPixels(ImageInfo.makeS32(image.width, image.height, ColorAlphaType.PREMUL)))
        check(image.readPixels(out))
        return out.readPixels()!!
    }

    // ─── photos ─────────────────────────────────────────────────────────────

    private fun noise(width: Int, height: Int, translucent: Boolean): ByteArray {
        val pixels = ByteArray(width * height * 4)
        for (y in 0 until height) for (x in 0 until width) {
            val at = (y * width + x) * 4
            val alpha = if (translucent) (x * 255 / width) else 255
            fun channel(seed: Int) = ((x * seed + y * (seed + 4) + (x xor y) * 7) and 255) * alpha / 255
            pixels[at] = channel(3).toByte()
            pixels[at + 1] = channel(5).toByte()
            pixels[at + 2] = channel(11).toByte()
            pixels[at + 3] = alpha.toByte()
        }
        return pixels
    }

    private fun skiaFile(
        format: EncodedImageFormat,
        translucent: Boolean = false,
        width: Int = WIDTH,
        height: Int = HEIGHT,
    ): ByteArray = SkiaImage.makeRaster(
        ImageInfo(width, height, ColorType.BGRA_8888, if (translucent) ColorAlphaType.PREMUL else ColorAlphaType.OPAQUE, ColorSpace.sRGB),
        noise(width, height, translucent),
        width * 4,
    ).encodeToData(format, 90)!!.bytes

    private fun greyJpeg(): ByteArray = SkiaImage.makeRaster(
        ImageInfo(WIDTH, HEIGHT, ColorType.GRAY_8, ColorAlphaType.OPAQUE),
        ByteArray(WIDTH * HEIGHT) { (it * 7).toByte() },
        WIDTH,
    ).encodeToData(EncodedImageFormat.JPEG, 90)!!.bytes

    private fun withExifOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        val tiff = byteArrayOf(
            0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
            0x00, 0x01, 0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01,
            0x00, orientation.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        val payload = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
        val length = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length ushr 8).toByte(), length.toByte()) + payload
        return jpeg.copyOf(2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun imageIoFile(uti: String, p3: Boolean, orientation: Int = 1): ByteArray {
        val pixels = noise(WIDTH, HEIGHT, translucent = false)
        val space = CGColorSpaceCreateWithName(if (p3) kCGColorSpaceDisplayP3 else kCGColorSpaceSRGB)
        val image = pixels.usePinned { pinned ->
            val context = CGBitmapContextCreate(
                pinned.addressOf(0), WIDTH.convert(), HEIGHT.convert(), 8u, (WIDTH * 4).convert(), space,
                CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst.value or kCGBitmapByteOrder32Little,
            )
            // The image shares no memory with the context once that one is gone.
            CGBitmapContextCreateImage(context).also { CGContextRelease(context) }
        }
        CGColorSpaceRelease(space)
        val data = NSMutableData()
        val cfData = CFBridgingRetain(data)
        val type: CFStringRef? = CFStringCreateWithCString(null, uti, kCFStringEncodingUTF8)
        val properties = NSMutableDictionary().apply {
            setObject(NSNumber.numberWithInt(orientation), forKey = NSString.create(string = "Orientation"))
        }
        val cfProperties = CFBridgingRetain(properties)
        @Suppress("UNCHECKED_CAST")
        val destination = CGImageDestinationCreateWithData(cfData as CFMutableDataRef, type, 1u, null)
            ?: error("no $uti encoder")
        @Suppress("UNCHECKED_CAST")
        CGImageDestinationAddImage(destination, image, cfProperties as CFDictionaryRef)
        check(CGImageDestinationFinalize(destination)) { "$uti encode" }
        CFRelease(destination)
        CFBridgingRelease(cfProperties)
        CFRelease(type)
        CFBridgingRelease(cfData)
        CGImageRelease(image)
        return IosByteArrayInterop.fromNSData(data)
    }

    private companion object {
        const val WIDTH = 211
        const val HEIGHT = 137
    }
}
