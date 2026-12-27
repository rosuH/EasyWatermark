@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rosuh.easywatermark.perf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.IosByteArrayInterop
import me.rosuh.easywatermark.render.IosCgImageBridge
import me.rosuh.easywatermark.render.IosCgImageTransferProbe
import me.rosuh.easywatermark.render.IosFinalRenderSpine
import me.rosuh.easywatermark.render.IosImageDecoder
import me.rosuh.easywatermark.render.IosImageIODecoder
import me.rosuh.easywatermark.render.IosPreviewRaster
import me.rosuh.easywatermark.render.IosTextRasterEnv
import me.rosuh.easywatermark.render.IosWatermarkRenderer
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.WatermarkCellComposer
import me.rosuh.easywatermark.render.WatermarkGeometry
import me.rosuh.easywatermark.render.toComposeDrawStyle
import me.rosuh.easywatermark.render.toComposeFontStyle
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.IosExportPipelinePort
import me.rosuh.easywatermark.ui.OverlayCell
import me.rosuh.easywatermark.ui.drawLiveOverlayLayer
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.withPreviewRepeatTile
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color as SkiaColor
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Data as SkiaData
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect as SkiaRect
import org.jetbrains.skia.Surface
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Stage-level timings of the shipped core path on iOS (see [IosPerf] for how to opt in). Stage
 * names: `A` adjust tick, `B` overlay frame draw, `C` preview source decode, `D` export, `E` codec
 * lower bound. Stages suffixed `.alt` are not what production runs; they show what is available.
 */
class IosCorePathPerfTest {
    private val temporary = mutableListOf<String>()

    @AfterTest
    fun cleanup() {
        temporary.forEach { NSFileManager.defaultManager.removeItemAtPath(it, null) }
        temporary.clear()
    }

    private fun tempPath(ext: String): String =
        (NSTemporaryDirectory() + "ewm_perf_" + NSUUID().UUIDString + "." + ext).also { temporary += it }

    // ─── A. adjust tick ─────────────────────────────────────────────────────

    /** The body of `IosProductRootHost.composeIosOverlayCell` after font resolution. */
    private fun adjustTick(wm: WaterMark): OverlayCell {
        val cell = IosPreviewRaster.composeCellRaster(
            wm,
            PREVIEW_W,
            if (wm.markMode == WatermarkMode.Text) FontFamily.Default else null,
        )
        return overlayFrom(cell, wm).withPreviewRepeatTile()
    }

    private fun overlayFrom(cell: RasteredWatermarkCell, wm: WaterMark): OverlayCell = overlayCellFrom(
        raster = cell,
        config = wm,
        offsetX = 0.5f,
        offsetY = 0.5f,
        builtForWidth = if (wm.markMode == WatermarkMode.Text) PREVIEW_W else cell.logicalWidth,
    )

    private fun consume(overlay: OverlayCell) {
        IosPerf.consume(overlay.cell)
        overlay.previewRepeatTile?.let { IosPerf.consume(it.bitmap) }
    }

    @Test
    fun perf_A_adjustTick() {
        if (!IosPerf.enabled) return
        val text = WaterMark.default
        val image = text.copy(markMode = WatermarkMode.Image, iconUri = MediaRef(writeIcon()))
        val arms = ArrayList<PerfArm>()
        for (size in SIZES) {
            // Same size every round: Skia's glyph strike is already cached.
            arms += PerfArm("A.tick.text.warmGlyphs", "size=${size.toInt()}") { consume(adjustTick(text.copy(textSize = size))) }
            // A slider sweep: a size never drawn before, so the glyphs raster again.
            arms += PerfArm("A.tick.text.newSize", "size=${size.toInt()}") { round ->
                consume(adjustTick(text.copy(textSize = size + (round + 1) * 0.013f)))
            }
            arms += PerfArm("A.tick.image", "size=${size.toInt()}") { consume(adjustTick(image.copy(textSize = size))) }
        }
        for (size in listOf(14f, 60f)) {
            val base = text.copy(textSize = size)
            val input = "size=${size.toInt()}"
            fun only(name: String, change: (Int) -> WaterMark) {
                arms += PerfArm("A.only.$name", input, before = { consume(adjustTick(base)) }) { consume(adjustTick(change(it))) }
            }
            only("nothing") { base }
            only("alpha") { base.copy(alpha = 200 - it) }
            only("tileMode") { base.copy(tileMode = WatermarkTileMode.CLAMP) }
            only("gap") { base.copy(hGap = 10 + it, vGap = 10 + it) }
            only("degree") { base.copy(degree = 300f + it * 0.37f) }
            only("color") { base.copy(textColor = (0xFF3060A0 + it * 3).toInt()) }
        }
        runInterleaved(arms, n = 11, warmup = 3)
        for (size in SIZES) {
            val cell = adjustTick(text.copy(textSize = size))
            println(
                "EWM_PERF_INFO textSize=${size.toInt()} cell=${cell.cell.width}x${cell.cell.height} " +
                    "logical=${cell.logicalWidth}x${cell.logicalHeight} " +
                    "repeatTile=${cell.previewRepeatTile?.bitmap?.let { "${it.width}x${it.height}" }}",
            )
        }
    }

    /** The three parts of `composeTextCellLocked`, called the way it calls them. */
    @Test
    fun perf_A_textCellSplit() {
        if (!IosPerf.enabled) return
        val arms = ArrayList<PerfArm>()
        for (size in SIZES) {
            val input = "size=${size.toInt()}"
            var layout: TextLayoutResult? = null
            var bitmap: ImageBitmap? = null
            val real = CommonWatermarkPipeline.composeCellRaster(
                PREVIEW_W, WaterMark.default.copy(textSize = size), IosTextRasterEnv.textRasterEnv(), null, FontFamily.Default,
            )
            arms += PerfArm("A.split.measure", input) {
                layout = measure(size, PREVIEW_W)
                IosPerf.consume(layout!!.size.width)
            }
            arms += PerfArm("A.split.allocBitmap", input) {
                bitmap = ImageBitmap(real.bitmap.width, real.bitmap.height, ImageBitmapConfig.Argb8888)
                IosPerf.consume(bitmap!!)
            }
            arms += PerfArm("A.split.paint", input) {
                paint(layout!!, bitmap!!)
                IosPerf.consume(bitmap!!)
            }
        }
        val small = overlayFrom(
            CommonWatermarkPipeline.composeCellRaster(
                PREVIEW_W, WaterMark.default.copy(textSize = 1f), IosTextRasterEnv.textRasterEnv(), null, FontFamily.Default,
            ),
            WaterMark.default.copy(textSize = 1f),
        )
        arms += PerfArm("A.split.withPreviewRepeatTile", "size=1") {
            IosPerf.consume(small.withPreviewRepeatTile().previewRepeatTile!!.bitmap)
        }
        runInterleaved(arms, n = 11, warmup = 3)
    }

    private fun measure(textSize: Float, imageWidth: Int): TextLayoutResult {
        val env = IosTextRasterEnv.textRasterEnv()
        val wm = WaterMark.default
        val (weight, fontStyle) = wm.textTypeface.toComposeFontStyle()
        return TextMeasurer(env.fontFamilyResolver, env.density, env.layoutDirection).measure(
            text = AnnotatedString(wm.text),
            style = TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = weight,
                fontStyle = fontStyle,
                fontSize = WatermarkGeometry.fontPx(textSize, imageWidth).coerceAtLeast(0.5f).sp,
                drawStyle = wm.textStyle.toComposeDrawStyle(),
            ),
        )
    }

    private fun paint(layout: TextLayoutResult, bitmap: ImageBitmap) {
        val w = bitmap.width
        val h = bitmap.height
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
            rotate(WaterMark.default.degree, Offset(w / 2f, h / 2f)) {
                translate((w - layout.size.width) / 2f, (h - layout.size.height) / 2f) {
                    drawIntoCanvas { layout.multiParagraph.paint(it, Color(WaterMark.default.textColor)) }
                }
            }
        }
    }

    // ─── B. overlay frame draw ──────────────────────────────────────────────

    @Test
    fun perf_B_overlayFrame() {
        if (!IosPerf.enabled) return
        val target = ImageBitmap(PREVIEW_W, PREVIEW_H, ImageBitmapConfig.Argb8888)
        val arms = ArrayList<PerfArm>()
        for (size in listOf(1f, 14f, 60f)) {
            val wm = WaterMark.default.copy(textSize = size)
            val overlay = adjustTick(wm)
            val input = "size=${size.toInt()}"
            arms += PerfArm("B.frame.softwareRaster", input, before = { target.asSkiaBitmap().erase(0) }) {
                drawFrame(Canvas(target), overlay)
                IosPerf.consume(target)
            }
            arms += PerfArm("B.frame.record", input, note = "ui_thread_ops_no_raster") { recordFrame(overlay) }
            val drawn = overlay.previewRepeatTile?.bitmap ?: overlay.cell
            println("EWM_PERF_INFO B size=${size.toInt()} drawnBitmap=${drawn.width}x${drawn.height} immutable=${drawn.asSkiaBitmap().isImmutable}")
            // Compose wraps the bitmap in a new Skia Image for every draw; Skia copies the pixels
            // each time unless the bitmap is marked immutable.
            val frozen = adjustTick(wm).also {
                it.cell.asSkiaBitmap().setImmutable()
                it.previewRepeatTile?.bitmap?.asSkiaBitmap()?.setImmutable()
            }
            arms += PerfArm("B.alt.record.immutableBitmap", input) { recordFrame(frozen) }
            arms += PerfArm("B.alt.softwareRaster.immutableBitmap", input, before = { target.asSkiaBitmap().erase(0) }) {
                drawFrame(Canvas(target), frozen)
                IosPerf.consume(target)
            }
            if (overlay.previewRepeatTile != null) {
                val loop = overlay.copy(previewRepeatTile = null)
                arms += PerfArm("B.frame.softwareRaster.noRepeatTile", input, before = { target.asSkiaBitmap().erase(0) }) {
                    drawFrame(Canvas(target), loop)
                    IosPerf.consume(target)
                }
                arms += PerfArm("B.frame.record.noRepeatTile", input) { recordFrame(loop) }
            }
        }
        runInterleaved(arms, n = 9, warmup = 2)
    }

    private fun drawFrame(canvas: Canvas, overlay: OverlayCell) {
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, canvas, Size(PREVIEW_W.toFloat(), PREVIEW_H.toFloat()),
        ) { drawLiveOverlayLayer(PREVIEW_W, PREVIEW_H, overlay) }
    }

    private fun recordFrame(overlay: OverlayCell) {
        val recorder = PictureRecorder()
        val canvas = recorder.beginRecording(SkiaRect.makeWH(PREVIEW_W.toFloat(), PREVIEW_H.toFloat()))
        drawFrame(canvas.asComposeCanvas(), overlay)
        val picture = recorder.finishRecordingAsPicture()
        IosPerf.consume(picture.uniqueId)
        picture.close()
    }

    // ─── C. preview source decode ───────────────────────────────────────────

    @Test
    fun perf_C_previewDecode() {
        if (!IosPerf.enabled) return
        val arms = ArrayList<PerfArm>()
        val cgDraw = LinkedHashMap<String, MutableList<Double>>()
        for (name in listOf("photo_12mp.jpg", "photo_12mp_portrait.jpg", "photo_12mp_exif6.jpg", "photo_48mp.jpg", "photo_12mp.heic", "photo_3mp.png")) {
            val path = IosPerf.fixture(name) ?: continue
            val meta = IosImageIODecoder.metadata(path)
            // 1206×2622 px: the editor container the host measures on a 402 pt wide phone at 3x.
            val bucket = PreviewResolutionPolicy.committedMaxEdgePxForFit(
                meta.width, meta.height, 1206, 2622, PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX,
            )
            for (edge in listOf(bucket, PreviewResolutionPolicy.BUCKET_1920).distinct()) {
                val input = "$name@$edge" + if (edge == bucket) "(phoneBucket)" else ""
                arms += PerfArm("C.decodeSourcePlaceholder", input) {
                    IosPerf.consume(IosPreviewRaster.decodeSourcePlaceholder(path, edge) ?: error("decode $name"))
                    IosCgImageTransferProbe.lastOrNull()?.let { cgDraw.getOrPut(input) { ArrayList() } += it.drawNs / 1e6 }
                }
                arms += PerfArm("C.alt.subsampledThumbnail", input) {
                    IosPerf.consume(IosImageIODecoder.decodeThumbnail(path, edge, allowSubsample = true))
                }
                val factor = IosImageIODecoder.subsampleFactorFor(maxOf(meta.width, meta.height), edge)
                if (factor > 1) {
                    val scale = edge.toDouble() / maxOf(meta.width, meta.height)
                    val w = (meta.width * scale).toInt()
                    val h = (meta.height * scale).toInt()
                    arms += PerfArm("C.alt.imageAtIndexSubsampled", input, note = "factor$factor") {
                        IosPerf.consume(IosNativeCodecs.decodeSubsampled(path, factor, w, h).getColor(9, 9))
                    }
                }
            }
        }
        runInterleaved(arms, n = 7, warmup = 1, gcEverySample = true)
        // Part of C.decodeSourcePlaceholder: drawing the CGImage into Skia's buffer.
        cgDraw.forEach { (input, samples) -> IosPerf.report("C.inner.cgDrawIntoSkia", input, samples.drop(1)) }
    }

    /** Where a preview decode spends its time, and whether a caching option moves or saves any of it. */
    @Test
    fun perf_C_thumbnailOptions() {
        if (!IosPerf.enabled) return
        val variants = mapOf(
            "today" to mapOf("kCGImageSourceShouldCache" to false),
            "immediately" to mapOf("kCGImageSourceShouldCache" to false, "kCGImageSourceShouldCacheImmediately" to true),
            "cacheImmediately" to mapOf("kCGImageSourceShouldCache" to true, "kCGImageSourceShouldCacheImmediately" to true),
        )
        val arms = ArrayList<PerfArm>()
        for (name in listOf("photo_12mp.heic", "photo_12mp.jpg", "photo_12mp_exif6.jpg")) {
            val path = IosPerf.fixture(name) ?: continue
            for (edge in listOf(1440, 1920)) for ((label, options) in variants) {
                val input = "$name@$edge"
                var image: CGImageRef? = null
                arms += PerfArm("C.alt.thumb.$label.create", input) { image = IosNativeCodecs.thumbnail(path, edge, options) }
                arms += PerfArm("C.alt.thumb.$label.draw", input) {
                    val bitmap = IosCgImageBridge.toSkiaBitmapOwned(image!!)
                    IosPerf.consume(bitmap.getColor(9, 9))
                    bitmap.close()
                }
                arms += PerfArm("C.alt.thumb.$label.secondDraw", input) {
                    val bitmap = IosCgImageBridge.toSkiaBitmapOwned(image!!)
                    IosPerf.consume(bitmap.getColor(9, 9))
                    bitmap.close()
                    CGImageRelease(image)
                }
                arms += PerfArm(
                    "C.alt.thumb.$label.copyPixels", input,
                    before = { image = IosNativeCodecs.thumbnail(path, edge, options) },
                ) {
                    IosPerf.consume(IosNativeCodecs.copyPixels(image!!))
                    CGImageRelease(image)
                }
                val sample = IosNativeCodecs.thumbnail(path, edge, options)
                println("EWM_PERF_INFO C $input $label ${IosNativeCodecs.describe(sample)}")
                CGImageRelease(sample)
            }
        }
        runInterleaved(arms, n = 7, warmup = 1)
    }

    // ─── D. export ──────────────────────────────────────────────────────────

    private val jpeg80 = UserPreferences(ImageFormat.JPEG, 80)

    private fun exportOnce(port: IosExportPipelinePort, path: String, wm: WaterMark, prefs: UserPreferences) {
        val outcome = runBlocking { port.exportOne(ImageInfo(MediaRef(path)), wm, prefs) }
        val media = (outcome as? ExportOutcome.Success)?.media ?: error("export failed: $outcome")
        IosPerf.consume(media.byteCount.toInt())
        NSFileManager.defaultManager.removeItemAtPath(media.ref.value, null)
    }

    @Test
    fun perf_D_exportTotal() {
        if (!IosPerf.enabled) return
        val port = IosExportPipelinePort()
        val png = UserPreferences(ImageFormat.PNG, 100)
        fun arm(name: String, size: Float, prefs: UserPreferences, label: String): PerfArm? {
            val path = IosPerf.fixture(name) ?: return null
            return PerfArm("D.port.total.$label", "$name,size=${size.toInt()}") {
                exportOnce(port, path, WaterMark.default.copy(textSize = size), prefs)
            }
        }
        runInterleaved(
            listOfNotNull(
                arm("photo_12mp.jpg", 14f, jpeg80, "jpeg80"),
                arm("photo_12mp.jpg", 1f, jpeg80, "jpeg80"),
                arm("photo_12mp.jpg", 60f, jpeg80, "jpeg80"),
                arm("photo_12mp.heic", 14f, jpeg80, "jpeg80"),
                arm("photo_3mp.png", 14f, png, "png"),
            ),
            n = 5, warmup = 1, gcEverySample = true,
        )
        runInterleaved(listOfNotNull(arm("photo_48mp.jpg", 14f, jpeg80, "jpeg80")), n = 3, warmup = 1, gcEverySample = true)
    }

    @Test
    fun perf_D_exportBatch() {
        if (!IosPerf.enabled) return
        val path = IosPerf.fixture("photo_12mp.jpg") ?: return
        val port = IosExportPipelinePort()
        exportOnce(port, path, WaterMark.default, jpeg80)
        runInterleaved(
            listOf(
                PerfArm("D.port.batch10.jpeg80", "photo_12mp.jpg", note = "serial_no_forced_gc_inside") {
                    repeat(10) { exportOnce(port, path, WaterMark.default, jpeg80) }
                },
            ),
            n = 3, warmup = 0,
        )
        val photos = List(10) { ImageInfo(MediaRef(path)) }
        val slots = port.maxParallelExports(photos)
        runInterleaved(
            listOf(
                PerfArm("D.port.batch10.parallel.jpeg80", "photo_12mp.jpg", note = "${slots}_at_once") {
                    runBlocking(Dispatchers.Default) {
                        val gate = Semaphore(slots)
                        photos.forEach { photo ->
                            launch {
                                gate.withPermit {
                                    val outcome = port.exportOne(photo, WaterMark.default, jpeg80)
                                    val media = (outcome as? ExportOutcome.Success)?.media ?: error("export failed: $outcome")
                                    NSFileManager.defaultManager.removeItemAtPath(media.ref.value, null)
                                }
                            }
                        }
                    }
                },
            ),
            n = 3, warmup = 0,
        )
    }

    @Test
    fun perf_D_exportStages() {
        if (!IosPerf.enabled) return
        exportStages("photo_12mp.jpg", n = 7)
        exportStages("photo_48mp.jpg", n = 5)
    }

    /**
     * One export spelled out step by step, each step timed inside the same run, interleaved with the
     * real port. The steps add up to `D.chain.sum`, which should match the port.
     */
    @Test
    fun perf_D_exportChain() {
        if (!IosPerf.enabled) return
        exportChain("photo_12mp.jpg", ImageFormat.JPEG, n = 9)
        exportChain("photo_12mp.heic", ImageFormat.JPEG, n = 7)
        exportChain("photo_3mp.png", ImageFormat.PNG, n = 5)
        exportChain("photo_48mp.jpg", ImageFormat.JPEG, n = 7)
    }

    private fun exportChain(name: String, format: ImageFormat, n: Int) {
        val path = IosPerf.fixture(name) ?: return
        val outPath = tempPath(format.fileExtension)
        val port = IosExportPipelinePort()
        val prefs = UserPreferences(format, 80)
        val steps = LinkedHashMap<String, MutableList<Double>>()
        fun <T> step(label: String, round: Int, block: () -> T): T {
            var result: T? = null
            val ms = IosPerf.timeMs { result = block() }
            if (round > 0) steps.getOrPut(label) { ArrayList() } += ms
            @Suppress("UNCHECKED_CAST")
            return result as T
        }
        val chain = PerfArm("D.chain.sum", "$name,size=14") { round ->
            val env = IosTextRasterEnv.textRasterEnv()
            val bytes = step("1.read", round) { IosByteArrayInterop.fromNSData(NSData.dataWithContentsOfFile(path)!!) }
            val background = step("2.decode+toImageBitmap", round) { IosImageDecoder.decode(bytes) }
            val cell = step("3.cellRaster", round) {
                CommonWatermarkPipeline.composeCellRaster(background.width, WaterMark.default, env, null, FontFamily.Default)
            }
            val composed = step("4.composeOverBackground", round) { over(background, cell) }
            val encoded = step("5.flatten+encode+bytes", round) {
                IosFinalRenderSpine.encodeExplicitSrgb(composed, format, 80)
            }
            step("6.write", round) { check(IosByteArrayInterop.toNSData(encoded).writeToFile(outPath, atomically = true)) }
        }
        val total = PerfArm("D.chain.portTotal", "$name,size=14") { exportOnce(port, path, WaterMark.default, prefs) }
        runInterleaved(listOf(total, chain), n = n, warmup = 1, gcEverySample = true)
        steps.forEach { (label, samples) -> IosPerf.report("D.chain.$label", "$name,size=14", samples) }
    }

    private fun exportStages(name: String, n: Int) {
        val path = IosPerf.fixture(name) ?: return
        val bytes = IosByteArrayInterop.fromNSData(NSData.dataWithContentsOfFile(path)!!)
        val background = IosImageDecoder.decode(bytes)
        val w = background.width
        val h = background.height
        val env = IosTextRasterEnv.textRasterEnv()
        val composed = compose(background, 14f)
        val encoded = IosFinalRenderSpine.encodeExplicitSrgb(composed, ImageFormat.JPEG, 80)
        val outPath = tempPath("jpg")
        println("EWM_PERF_INFO input=$name decodedImmutable=${background.asSkiaBitmap().isImmutable} composedImmutable=${composed.asSkiaBitmap().isImmutable}")
        val frozenComposed = compose(background, 14f).also { it.asSkiaBitmap().setImmutable() }
        println("EWM_PERF_INFO input=$name dims=${w}x$h sourceBytes=${bytes.size} encodedBytes=${encoded.size}")

        // Reused across rounds so the inner arms time work, not each other's allocation.
        val decodeTarget = SkiaBitmap().apply { allocPixels(IosFinalRenderSpine.explicitSrgbImageInfo(w, h, ColorAlphaType.PREMUL)) }
        var flattened: SkiaImage? = null
        val arms = ArrayList<PerfArm>()
        arms += PerfArm("D.stage.read", name) {
            IosPerf.consume(IosByteArrayInterop.fromNSData(NSData.dataWithContentsOfFile(path)!!).size)
        }
        arms += PerfArm("D.stage.decode+toImageBitmap", name, note = "IosImageDecoder.decode") {
            IosPerf.consume(IosImageDecoder.decode(bytes))
        }
        arms += PerfArm("D.inner.skiaCodecDecodeOnly", name, note = "into_reused_buffer") {
            val codec = Codec.makeFromData(SkiaData.makeFromBytes(bytes))
            codec.readPixels(decodeTarget)
            codec.close()
            IosPerf.consume(decodeTarget.getColor(w / 2, h / 2))
        }
        for (size in listOf(1f, 14f, 60f)) {
            val wm = WaterMark.default.copy(textSize = size)
            val cell = CommonWatermarkPipeline.composeCellRaster(w, wm, env, null, FontFamily.Default)
            println("EWM_PERF_INFO input=$name textSize=${size.toInt()} exportCell=${cell.bitmap.width}x${cell.bitmap.height} logical=${cell.logicalWidth}x${cell.logicalHeight}")
            arms += PerfArm("D.stage.cellRaster", "$name,size=${size.toInt()}") {
                IosPerf.consume(CommonWatermarkPipeline.composeCellRaster(w, wm, env, null, FontFamily.Default).bitmap)
            }
            arms += PerfArm("D.stage.composeOverBackground", "$name,size=${size.toInt()}") {
                IosPerf.consume(over(background, cell))
            }
        }
        arms += PerfArm("D.stage.flatten+encode+bytes", name, note = "encodeExplicitSrgb_jpeg80") {
            IosPerf.consume(IosFinalRenderSpine.encodeExplicitSrgb(composed, ImageFormat.JPEG, 80).size)
        }
        arms += PerfArm("D.inner.flatten", name, note = "surface+makeFromBitmap+draw+snapshot") {
            flattened?.close()
            val surface = Surface.makeRaster(IosFinalRenderSpine.explicitSrgbImageInfo(w, h, ColorAlphaType.OPAQUE))
            surface.canvas.clear(SkiaColor.WHITE)
            surface.canvas.drawImage(SkiaImage.makeFromBitmap(composed.asSkiaBitmap()), 0f, 0f)
            flattened = surface.makeImageSnapshot()
            IosPerf.consume(flattened!!.width)
        }
        arms += PerfArm("D.alt.encodeWithoutFlatten", name, note = "immutable_composed_direct_encode_jpeg80") {
            val data = SkiaImage.makeFromBitmap(frozenComposed.asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, 80)!!
            IosPerf.consume(data.size)
            data.close()
        }
        arms += PerfArm("D.inner.skiaEncodeJpeg80", name) {
            val data = flattened!!.encodeToData(EncodedImageFormat.JPEG, 80)!!
            IosPerf.consume(data.size)
            data.close()
        }
        arms += PerfArm("D.stage.write", name, note = "toNSData+atomic") {
            check(IosByteArrayInterop.toNSData(encoded).writeToFile(outPath, atomically = true))
        }
        runInterleaved(arms, n = n, warmup = 1, gcEverySample = true)
    }

    private fun compose(background: ImageBitmap, size: Float): ImageBitmap = CommonWatermarkPipeline.compose(
        background = background,
        config = WaterMark.default.copy(textSize = size),
        env = IosTextRasterEnv.textRasterEnv(),
        fontFamily = FontFamily.Default,
    )

    private fun over(background: ImageBitmap, cell: RasteredWatermarkCell): ImageBitmap =
        WatermarkCellComposer.composeOverBackground(
            background = background,
            cell = cell.bitmap,
            tileMode = WatermarkTileMode.REPEAT,
            tileWidth = cell.logicalWidth,
            tileHeight = cell.logicalHeight,
            drawWidth = cell.drawWidth,
            drawHeight = cell.drawHeight,
        )

    // ─── E. codec lower bound ───────────────────────────────────────────────

    @Test
    fun perf_E_codecLowerBound() {
        if (!IosPerf.enabled) return
        lowerBound("photo_12mp.jpg", n = 7)
        lowerBound("photo_48mp.jpg", n = 5)
        IosPerf.fixture("photo_12mp.heic")?.let { heic ->
            runInterleaved(
                listOf(
                    PerfArm("E.imageIO.decode", "photo_12mp.heic", note = "ShouldCacheImmediately") {
                        val decoded = IosNativeCodecs.decodeImmediately(heic)
                        IosPerf.consume(CGImageGetWidth(decoded).toInt())
                        CGImageRelease(decoded)
                    },
                    PerfArm("E.imageIO.decodeIntoSkiaBGRA", "photo_12mp.heic", note = "drawable_buffer") {
                        IosPerf.consume(IosNativeCodecs.decodeIntoSkiaBitmap(heic).getColor(9, 9))
                    },
                ),
                n = 7, warmup = 1, gcEverySample = true,
            )
        }
        val png = IosPerf.fixture("photo_3mp.png") ?: return
        val pixels = IosNativeCodecs.decodeIntoSkiaBitmap(png)
        val image = IosNativeCodecs.imageFrom(pixels)
        val skiaImage = SkiaImage.makeFromBitmap(pixels.apply { setImmutable() })
        println("EWM_PERF_INFO input=photo_3mp.png applePngBytes=${IosNativeCodecs.encodePng(image)} skiaPngBytes=${skiaImage.encodeToData(EncodedImageFormat.PNG, 100)!!.size}")
        runInterleaved(
            listOf(
                PerfArm("E.imageIO.decode", "photo_3mp.png") {
                    val decoded = IosNativeCodecs.decodeImmediately(png)
                    IosPerf.consume(CGImageGetWidth(decoded).toInt())
                    CGImageRelease(decoded)
                },
                PerfArm("E.imageIO.encodePng", "photo_3mp.png") { IosPerf.consume(IosNativeCodecs.encodePng(image)) },
                PerfArm("E.skia.encodePng", "photo_3mp.png") {
                    IosPerf.consume(skiaImage.encodeToData(EncodedImageFormat.PNG, 100)!!.size)
                },
            ),
            n = 5, warmup = 1, gcEverySample = true,
        )
        CGImageRelease(image)
    }

    private fun lowerBound(name: String, n: Int) {
        val path = IosPerf.fixture(name) ?: return
        val outPath = tempPath("jpg")
        val pixels = IosNativeCodecs.decodeIntoSkiaBitmap(path)
        val image = IosNativeCodecs.imageFrom(pixels)
        val skiaImage = SkiaImage.makeFromBitmap(pixels.apply { setImmutable() })
        println("EWM_PERF_INFO input=$name appleJpegBytes@0.8=${IosNativeCodecs.encodeJpeg(image, 0.8)} @0.3=${IosNativeCodecs.encodeJpeg(image, 0.3)}")
        runInterleaved(
            listOf(
                PerfArm("E.imageIO.decode", name, note = "ShouldCacheImmediately") {
                    val decoded = IosNativeCodecs.decodeImmediately(path)
                    IosPerf.consume(CGImageGetWidth(decoded).toInt())
                    CGImageRelease(decoded)
                },
                PerfArm("E.imageIO.decodeIntoSkiaBGRA", name, note = "drawable_buffer") {
                    IosPerf.consume(IosNativeCodecs.decodeIntoSkiaBitmap(path).getColor(9, 9))
                },
                PerfArm("E.imageIO.encodeJpeg80", name, note = "from_BGRA_memory") {
                    IosPerf.consume(IosNativeCodecs.encodeJpeg(image, 0.8))
                },
                PerfArm("E.skia.encodeJpeg80", name, note = "from_BGRA_memory") {
                    val data = skiaImage.encodeToData(EncodedImageFormat.JPEG, 80)!!
                    IosPerf.consume(data.size)
                    data.close()
                },
                PerfArm("E.imageIO.fileToFile", name, note = "one_decode+one_encode+write") {
                    IosNativeCodecs.transcodeJpeg(path, outPath, 0.8)
                },
            ),
            n = n, warmup = 1, gcEverySample = true,
        )
        CGImageRelease(image)
    }

    private fun writeIcon(): String {
        val icon = ImageBitmap(512, 512, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(icon), Size(512f, 512f)) {
            drawCircle(Color(0xFFCC3344))
            drawRect(Color(0xFF2244CC), Offset(160f, 160f), Size(192f, 192f))
        }
        val path = tempPath("png")
        assertTrue(IosByteArrayInterop.toNSData(IosWatermarkRenderer.encodePng(icon)).writeToFile(path, atomically = true))
        return path
    }

    private companion object {
        const val PREVIEW_W = 1440
        const val PREVIEW_H = 1920
        val SIZES = listOf(1f, 14f, 60f, 100f)
    }
}
