@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package me.rosuh.easywatermark.perf

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.convert
import kotlinx.cinterop.interpretCPointer
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFURLRef
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCopyName
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGDataProviderCopyData
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetBitmapInfo
import platform.CoreGraphics.CGImageGetBitsPerPixel
import platform.CoreGraphics.CGImageGetBytesPerRow
import platform.CoreGraphics.CGImageGetColorSpace
import platform.CoreGraphics.CGImageGetDataProvider
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMutableData
import platform.Foundation.NSMutableDictionary
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.numberWithBool
import platform.Foundation.numberWithDouble
import platform.Foundation.numberWithInt
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationAddImageFromSource
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationCreateWithURL
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCreateImageAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithURL
import platform.ImageIO.CGImageSourceRef

/** Apple codec calls for the lower-bound stages: no Kotlin pixel loops, no watermark. */
internal object IosNativeCodecs {

    fun <T> withSource(path: String, block: (CGImageSourceRef) -> T): T {
        val url = CFBridgingRetain(NSURL.fileURLWithPath(path))!!
        @Suppress("UNCHECKED_CAST")
        val source = CGImageSourceCreateWithURL(url as CFURLRef, null) ?: error("source $path")
        CFBridgingRelease(url)
        try {
            return block(source)
        } finally {
            CFRelease(source)
        }
    }

    private fun <T> withOptions(options: Map<String, NSNumber>, block: (CFDictionaryRef) -> T): T {
        val dictionary = NSMutableDictionary()
        options.forEach { (key, value) -> dictionary.setObject(value, forKey = NSString.create(string = key)) }
        val cf = CFBridgingRetain(dictionary)!!
        try {
            @Suppress("UNCHECKED_CAST")
            return block(cf as CFDictionaryRef)
        } finally {
            CFBridgingRelease(cf)
        }
    }

    /** Full-size +1 image with pixels already decoded (`kCGImageSourceShouldCacheImmediately`). */
    fun decodeImmediately(path: String): CGImageRef = withSource(path) { source ->
        withOptions(
            mapOf(
                "kCGImageSourceShouldCache" to NSNumber.numberWithBool(true),
                "kCGImageSourceShouldCacheImmediately" to NSNumber.numberWithBool(true),
            ),
        ) { options -> CGImageSourceCreateImageAtIndex(source, 0u, options) ?: error("decode $path") }
    }

    /** Decode straight into one BGRA buffer Skia owns: the form a watermark could be drawn on. */
    fun decodeIntoSkiaBitmap(path: String): SkiaBitmap = withSource(path) { source ->
        val image = withOptions(mapOf("kCGImageSourceShouldCache" to NSNumber.numberWithBool(false))) {
            CGImageSourceCreateImageAtIndex(source, 0u, it) ?: error("decode $path")
        }
        val bitmap = SkiaBitmap()
        check(
            bitmap.allocPixels(
                ImageInfo.makeS32(
                    CGImageGetWidth(image).toInt(),
                    CGImageGetHeight(image).toInt(),
                    ColorAlphaType.PREMUL,
                ),
            ),
        )
        withContextOver(bitmap) { context, w, h ->
            CGContextDrawImage(context, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), image)
        }
        CFRelease(image)
        bitmap
    }

    /**
     * `CGImageSourceCreateImageAtIndex` + `kCGImageSourceSubsampleFactor`, then one scaled draw into
     * a [w]×[h] BGRA buffer. Ignores EXIF orientation; a cost probe, not a decoder.
     */
    fun decodeSubsampled(path: String, factor: Int, w: Int, h: Int): SkiaBitmap = withSource(path) { source ->
        val image = withOptions(
            mapOf(
                "kCGImageSourceShouldCache" to NSNumber.numberWithBool(false),
                "kCGImageSourceSubsampleFactor" to NSNumber.numberWithInt(factor),
            ),
        ) { CGImageSourceCreateImageAtIndex(source, 0u, it) ?: error("decode $path") }
        val bitmap = SkiaBitmap()
        check(bitmap.allocPixels(ImageInfo.makeS32(w, h, ColorAlphaType.PREMUL)))
        withContextOver(bitmap) { context, _, _ ->
            CGContextDrawImage(context, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), image)
        }
        CFRelease(image)
        bitmap
    }

    /** +1 orientation-baked thumbnail, as production asks for it, with the caching [options] swapped. */
    fun thumbnail(path: String, maxEdge: Int, options: Map<String, Boolean>): CGImageRef = withSource(path) { source ->
        withOptions(
            mapOf(
                "kCGImageSourceCreateThumbnailFromImageAlways" to NSNumber.numberWithInt(1),
                "kCGImageSourceCreateThumbnailWithTransform" to NSNumber.numberWithInt(1),
                "kCGImageSourceThumbnailMaxPixelSize" to NSNumber.numberWithInt(maxEdge),
            ) + options.mapValues { NSNumber.numberWithBool(it.value) },
        ) { CGImageSourceCreateThumbnailAtIndex(source, 0u, it) ?: error("thumbnail $path") }
    }

    fun describe(image: CGImageRef): String {
        val space = CGImageGetColorSpace(image)
        val name = CGColorSpaceCopyName(space)?.let { CFBridgingRelease(it) }
        return "${CGImageGetWidth(image)}x${CGImageGetHeight(image)} rowBytes=${CGImageGetBytesPerRow(image)} " +
            "bitsPerPixel=${CGImageGetBitsPerPixel(image)} bitmapInfo=${CGImageGetBitmapInfo(image)} space=$name"
    }

    /** Reading the pixels without a draw: what a hand-over of the decoder's own buffer would cost. */
    fun copyPixels(image: CGImageRef): Int {
        val data = CGDataProviderCopyData(CGImageGetDataProvider(image)) ?: return 0
        return CFDataGetLength(data).toInt().also { CFRelease(data) }
    }

    /** +1 CGImage from Skia pixels (CoreGraphics snapshots the context's buffer). */
    fun imageFrom(bitmap: SkiaBitmap): CGImageRef =
        withContextOver(bitmap) { context, _, _ -> CGBitmapContextCreateImage(context) ?: error("snapshot") }

    private fun <T> withContextOver(
        bitmap: SkiaBitmap,
        block: (platform.CoreGraphics.CGContextRef, Int, Int) -> T,
    ): T {
        val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)!!
        try {
            return bitmap.peekPixels()!!.use { pixels ->
                val address: CPointer<ByteVar> = interpretCPointer(pixels.addr)!!
                val context = CGBitmapContextCreate(
                    data = address,
                    width = bitmap.width.convert(),
                    height = bitmap.height.convert(),
                    bitsPerComponent = 8u,
                    bytesPerRow = pixels.rowBytes.convert(),
                    space = space,
                    bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or
                        kCGBitmapByteOrder32Little,
                )!!
                try {
                    block(context, bitmap.width, bitmap.height)
                } finally {
                    CGContextRelease(context)
                }
            }
        } finally {
            CGColorSpaceRelease(space)
        }
    }

    fun encodeJpeg(image: CGImageRef, quality: Double): Int = encode(image, "public.jpeg", quality)

    fun encodePng(image: CGImageRef): Int = encode(image, "public.png", 1.0)

    /** Encode into memory; returns the byte count. */
    private fun encode(image: CGImageRef, uti: String, quality: Double): Int {
        val data = NSMutableData()
        val cfData = CFBridgingRetain(data)!!
        val type = CFBridgingRetain(NSString.create(string = uti))!!
        @Suppress("UNCHECKED_CAST")
        val destination =
            CGImageDestinationCreateWithData(cfData as CFMutableDataRef, type as CFStringRef, 1u, null)!!
        withQuality(quality) { CGImageDestinationAddImage(destination, image, it) }
        check(CGImageDestinationFinalize(destination)) { "encode failed" }
        CFRelease(destination)
        CFBridgingRelease(type)
        CFBridgingRelease(cfData)
        return data.length.toInt()
    }

    /** File → file JPEG re-encode inside ImageIO: one decode, one encode, one write. */
    fun transcodeJpeg(fromPath: String, toPath: String, quality: Double) = withSource(fromPath) { source ->
        val url = CFBridgingRetain(NSURL.fileURLWithPath(toPath))!!
        val type = CFBridgingRetain(NSString.create(string = "public.jpeg"))!!
        @Suppress("UNCHECKED_CAST")
        val destination = CGImageDestinationCreateWithURL(url as CFURLRef, type as CFStringRef, 1u, null)!!
        withQuality(quality) { CGImageDestinationAddImageFromSource(destination, source, 0u, it) }
        check(CGImageDestinationFinalize(destination)) { "transcode failed" }
        CFRelease(destination)
        CFBridgingRelease(type)
        CFBridgingRelease(url)
        Unit
    }

    private fun withQuality(quality: Double, block: (CFDictionaryRef) -> Unit) = withOptions(
        mapOf("kCGImageDestinationLossyCompressionQuality" to NSNumber.numberWithDouble(quality)),
        block,
    )
}
