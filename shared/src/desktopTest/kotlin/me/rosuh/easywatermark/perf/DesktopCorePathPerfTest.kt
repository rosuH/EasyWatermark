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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.font.DesktopWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.perf.PerfBench.Variant
import me.rosuh.easywatermark.perf.PerfBench.consume
import me.rosuh.easywatermark.perf.PerfBench.sink
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.DesktopAtomicFileWrite
import me.rosuh.easywatermark.render.DesktopImageDecoder
import me.rosuh.easywatermark.render.DesktopPreviewRaster
import me.rosuh.easywatermark.render.DesktopWatermarkTextRenderer
import me.rosuh.easywatermark.render.WatermarkGeometry
import me.rosuh.easywatermark.render.toComposeDrawStyle
import me.rosuh.easywatermark.render.toComposeFontStyle
import me.rosuh.easywatermark.session.DesktopExportPipelinePort
import me.rosuh.easywatermark.session.DesktopSessionImport
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.desktopParallelExports
import me.rosuh.easywatermark.ui.OverlayCell
import me.rosuh.easywatermark.ui.drawLiveOverlayLayer
import me.rosuh.easywatermark.ui.drawOverlayTiles
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.withPreviewRepeatTile
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo as SkImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.test.Test
import kotlin.test.assertIs

/**
 * Desktop (JVM / Skiko) stage timings of the core path: pick → live preview → adjust → export.
 * Opt-in, see [PerfBench]. Production entry points are measured first, then the same calls they make.
 *
 * Full-size stages need a heap like the shipped app's (JVM default, a quarter of RAM), not Gradle's
 * 512 MB test default: run with `_JAVA_OPTIONS=-Xmx12g`. Everything drawn here is the Skia CPU
 * raster; the app window itself draws the overlay on the GPU.
 */
class DesktopCorePathPerfTest {

    private val env = DesktopWatermarkTextRenderer.textRasterEnv()
    private val base = WaterMark.default
    private val out = File("build/perf-desktop")
    private val fontAccess by lazy { DesktopWatermarkFontAccess(root = File(out, "fonts")) }

    // region A. adjust tick

    /** DesktopEditorPreview's work per slider tick whose cell is not in memory yet. */
    private fun productionTick(wm: WaterMark, icon: ImageBitmap? = null): OverlayCell = runBlocking {
        val family = if (wm.markMode == WatermarkMode.Text) {
            (fontAccess.resolve(wm.fontRef) as FontResolution.Success).family
        } else {
            null
        }
        val cell = CommonWatermarkPipeline.composeCellRaster(PREVIEW_W, wm, env, icon, family)
        overlayCellFrom(
            raster = cell,
            config = wm,
            offsetX = 0.5f,
            offsetY = 0.5f,
            builtForWidth = if (wm.markMode == WatermarkMode.Text) PREVIEW_W else cell.logicalWidth,
        ).withPreviewRepeatTile()
    }

    private fun consume(overlay: OverlayCell) = consume(overlay.previewRepeatTile?.bitmap ?: overlay.cell)

    @Test
    fun a1_adjustTick_productionBySize() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        printEnvironment()
        val icon = previewIcon(fixtures)
        val iconMark = base.copy(markMode = WatermarkMode.Image, iconUri = MediaRef("icon"))
        val variants = SIZES.flatMap { size ->
            val text = base.copy(textSize = size)
            val image = iconMark.copy(textSize = size)
            val overlay = productionTick(text)
            val imageOverlay = productionTick(image, icon)
            PerfBench.note("cell text${size.toInt()} ${dims(overlay)} | image${size.toInt()} ${dims(imageOverlay)}")
            listOf(
                Variant("A.tick.total", "text${size.toInt()}-sameConfig") { consume(productionTick(text)) },
                // A moving Size slider: every tick is a font size Skia has not laid out yet.
                Variant("A.tick.total", "text${size.toInt()}-sizeMoves") { i ->
                    consume(productionTick(text.copy(textSize = size + 0.013f * (i + 1))))
                },
                Variant("A.tick.total", "image${size.toInt()}-sameConfig") { consume(productionTick(image, icon)) },
            )
        }
        PerfBench.interleaved(n = 25, warmup = 15, variants = variants)
    }

    @Test
    fun a2_adjustTick_onlyOnePropertyChanged() {
        PerfBench.fixturesOrNull() ?: return
        for (size in listOf(1f, 14f, 60f, 100f)) {
            val previous = base.copy(textSize = size)
            fun changed(name: String, next: (Int) -> WaterMark) = Variant(
                stage = "A.tick.only-$name",
                input = "text${size.toInt()}",
                before = { consume(productionTick(previous)) },
                run = { i -> consume(productionTick(next(i))) },
            )
            PerfBench.interleaved(
                n = 15,
                warmup = 5,
                variants = listOf(
                    changed("nothing") { previous },
                    changed("alpha") { previous.copy(alpha = 250 - it) },
                    changed("tileMode") { previous.copy(tileMode = WatermarkTileMode.CLAMP) },
                    changed("hGap") { previous.copy(hGap = 10 + it) },
                    changed("vGap") { previous.copy(vGap = 10 + it) },
                    changed("degree") { previous.copy(degree = 314f - it) },
                    changed("color") { previous.copy(textColor = 0xFF102030.toInt() + it * 0x030507) },
                ),
            )
        }
    }

    @Test
    fun a3_adjustTick_measureVersusRaster() {
        PerfBench.fixturesOrNull() ?: return
        val variants = SIZES.flatMap { size ->
            val input = "text${size.toInt()}"
            val wm = base.copy(textSize = size)
            val cell = CommonWatermarkPipeline.composeCellRaster(PREVIEW_W, wm, env, null, FontFamily.Default)
            val overlay = overlayCellFrom(cell, wm, 0.5f, 0.5f, PREVIEW_W)
            val layout = measure(wm)
            val style = style(wm)
            listOf(
                Variant("A.sub.fontResolve", input) {
                    runBlocking { assertIs<FontResolution.Success>(fontAccess.resolve(wm.fontRef)) }
                },
                Variant("A.sub.cellRaster", input) {
                    consume(
                        CommonWatermarkPipeline.composeCellRaster(PREVIEW_W, wm, env, null, FontFamily.Default).bitmap,
                    )
                },
                Variant("A.sub.textMeasure-sameConfig", input) { sink += measure(wm).size.width },
                Variant("A.sub.textMeasure-sizeMoves", input) { i ->
                    sink += measure(wm.copy(textSize = size + 0.017f * (i + 1))).size.width
                },
                Variant("A.sub.cellAlloc", input) { consume(ImageBitmap(cell.bitmap.width, cell.bitmap.height)) },
                Variant("A.sub.textPaint", input) {
                    val target = ImageBitmap(cell.bitmap.width, cell.bitmap.height, ImageBitmapConfig.Argb8888)
                    draw(target) {
                        rotate(wm.degree, Offset(cell.drawWidth / 2f, cell.drawHeight / 2f)) {
                            translate(
                                (cell.drawWidth - layout.size.width) / 2f,
                                (cell.drawHeight - layout.size.height) / 2f,
                            ) {
                                drawIntoCanvas {
                                    layout.multiParagraph.paint(it, Color(wm.textColor), drawStyle = style.drawStyle)
                                }
                            }
                        }
                    }
                    consume(target)
                },
                Variant("A.sub.withPreviewRepeatTile", input) { consume(overlay.withPreviewRepeatTile()) },
            )
        }
        PerfBench.interleaved(n = 25, warmup = 15, variants = variants)
    }

    private fun style(wm: WaterMark): TextStyle {
        val (weight, fontStyle) = wm.textTypeface.toComposeFontStyle()
        return TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = weight,
            fontStyle = fontStyle,
            fontSize = WatermarkGeometry.fontPx(wm.textSize, PREVIEW_W).coerceAtLeast(0.5f).sp,
            drawStyle = wm.textStyle.toComposeDrawStyle(),
        )
    }

    /** composeTextCellLocked's measure: a new TextMeasurer per cell. */
    private fun measure(wm: WaterMark): TextLayoutResult =
        TextMeasurer(env.fontFamilyResolver, env.density, env.layoutDirection)
            .measure(text = AnnotatedString(wm.text), style = style(wm))

    // endregion

    // region B. overlay frame

    @Test
    fun b_overlayFrame_softwareRaster() {
        PerfBench.fixturesOrNull() ?: return
        val photo = ImageBitmap(PREVIEW_W, PREVIEW_H)
        val target = ImageBitmap(PREVIEW_W, PREVIEW_H)
        val variants = listOf(1f, 14f, 60f).flatMap { size ->
            val wm = base.copy(textSize = size)
            val shipped = productionTick(wm)
            val perCell = shipped.copy(previewRepeatTile = null)
            val input = "text${size.toInt()}@1440x1920"
            listOf(
                Variant("B.drawLiveOverlayLayer.softwareRaster", input) {
                    draw(target) { drawLiveOverlayLayer(PREVIEW_W, PREVIEW_H, shipped) }
                    consume(target)
                },
                Variant("B.drawOverlayTiles.softwareRaster", input) {
                    draw(target) { drawOverlayTiles(shipped, PREVIEW_W.toFloat(), PREVIEW_H.toFloat()) }
                    consume(target)
                },
                Variant("B.drawOverlayTiles.perCell.softwareRaster", input) {
                    draw(target) { drawOverlayTiles(perCell, PREVIEW_W.toFloat(), PREVIEW_H.toFloat()) }
                    consume(target)
                },
                // What the UI thread pays before the GPU sees the frame.
                Variant("B.drawLiveOverlayLayer.recordOnly", input) {
                    val recorder = PictureRecorder()
                    val canvas = recorder.beginRecording(Rect.makeWH(PREVIEW_W.toFloat(), PREVIEW_H.toFloat()))
                    drawInto(canvas.asComposeCanvas(), PREVIEW_W, PREVIEW_H) {
                        drawLiveOverlayLayer(PREVIEW_W, PREVIEW_H, shipped)
                    }
                    recorder.finishRecordingAsPicture().close()
                },
            )
        }
        PerfBench.interleaved(
            n = 15,
            warmup = 5,
            variants = variants + Variant("B.photoLayer.drawImage.softwareRaster", "1440x1920") {
                draw(target) { drawImage(photo) }
                consume(target)
            },
        )
    }

    // endregion

    // region C. preview source decode

    @Test
    fun c_previewSourceDecode() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        val jpeg12 = File(fixtures, "photo_12mp.jpg")
        val jobs = listOf(
            jpeg12 to 1440,
            jpeg12 to 2560,
            File(fixtures, "photo_12mp_exif6.jpg") to 1440,
            File(fixtures, "photo_12mp_portrait.jpg") to 1440,
            File(fixtures, "photo_3mp.png") to 1440,
            File(fixtures, "photo_48mp.jpg") to 1440,
            File(fixtures, "photo_48mp.jpg") to 2560,
            File(fixtures, "photo_12mp.heic") to 1440,
        )
        for ((file, edge) in jobs) {
            val input = "${file.nameWithoutExtension}.${file.extension}@$edge"
            val failure = runCatching { DesktopPreviewRaster.decodeSourcePlaceholder(file.readBytes(), edge) }
                .exceptionOrNull()
            if (failure != null) {
                println("EWM_PERF_SKIP platform=${PerfBench.PLATFORM} stage=C.preview.total input=$input reason=${failure.message}")
                continue
            }
            val n = if (file.name.contains("48mp")) 5 else 7
            PerfBench.laps(input, n = n, warmup = 2) { laps ->
                laps.lap("C.preview.total") {
                    consume(DesktopPreviewRaster.decodeSourcePlaceholder(file.readBytes(), edge))
                }
                previewDecodeStages(laps, file, edge)
                previewLowerBounds(laps, file, edge)
            }
        }
        val picked = List(10) { jpeg12 }
        PerfBench.interleaved(
            n = 15,
            warmup = 5,
            variants = listOf(
                Variant("C.pick.imageInfosFromFiles", "10x12mp") {
                    // What the first preview waits for: the list, and the size of the photo it opens on.
                    sink += DesktopSessionImport.imageInfosFromFiles(picked).size
                    sink += DesktopSessionImport.probeImageSize(picked.first())!!.width
                },
                Variant("C.pick.allHeaders", "10x12mp") {
                    for (file in picked) sink += DesktopSessionImport.probeImageSize(file)!!.width
                },
            ),
        )
    }

    /** The steps decodeThumbnail took with ImageIO, kept to compare against. */
    private fun previewDecodeStages(laps: PerfBench.Laps, file: File, edge: Int) {
        val bytes = laps.lap("C.sub.read") { file.readBytes() }
        val decoded = laps.lap("C.sub.imageIORead") { ByteArrayInputStream(bytes).use { ImageIO.read(it) } }
        val upright = laps.lap("C.sub.exif") {
            upright(decoded, DesktopImageDecoder.parseExifOrientation(bytes))
        }
        val scaled = laps.lap("C.sub.scaleBilinear") {
            val scale = edge.toFloat() / maxOf(upright.width, upright.height)
            if (scale >= 1f) {
                upright
            } else {
                val w = (upright.width * scale).toInt()
                val h = (upright.height * scale).toInt()
                BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also {
                    val g = it.createGraphics()
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g.drawImage(upright, 0, 0, w, h, null)
                    g.dispose()
                }
            }
        }
        laps.lap("C.sub.toComposeImageBitmap") { consume(scaled.toComposeImageBitmap()) }
    }

    /** The former full-size EXIF turn on an AWT bitmap; the fixtures need nothing but 1 and 6. */
    private fun upright(image: BufferedImage, orientation: Int): BufferedImage {
        if (orientation == 1) return image
        check(orientation == 6) { "no fixture has orientation $orientation" }
        return BufferedImage(image.height, image.width, BufferedImage.TYPE_INT_ARGB).also {
            val g = it.createGraphics()
            g.drawImage(image, AffineTransform(0.0, 1.0, -1.0, 0.0, image.height.toDouble(), 0.0), null)
            g.dispose()
        }
    }

    /** Not production: what the codecs on this platform need for the same pixels (no EXIF turn). */
    private fun previewLowerBounds(laps: PerfBench.Laps, file: File, edge: Int) {
        val bytes = file.readBytes()
        laps.lap("E.preview.skiaFullDecode+scale") {
            Image.makeFromEncoded(bytes).use { image ->
                val (w, h) = fit(image.width, image.height, edge)
                val target = n32(w, h)
                image.scalePixels(target.peekPixels()!!, FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), false)
                consume(target)
            }
        }
        // libjpeg-turbo decodes straight to n/8 of the size; take the smallest that still covers edge.
        if (file.extension == "jpg") {
            Data.makeFromBytes(bytes).use { data ->
                Codec.makeFromData(data).use { codec ->
                    val eighths = (1..8).first { maxOf(codec.width, codec.height) * it / 8 >= edge }
                    if (eighths == 8) return
                    val scaled = n32((codec.width * eighths + 7) / 8, (codec.height * eighths + 7) / 8)
                    laps.lap("E.preview.skiaScaledDecode-$eighths/8") {
                        codec.readPixels(scaled)
                        consume(scaled)
                    }
                    laps.lap("E.preview.skiaScaledDecode-thenScale") {
                        val (w, h) = fit(codec.width, codec.height, edge)
                        val target = n32(w, h)
                        scaled.setImmutable()
                        Image.makeFromBitmap(scaled).use {
                            it.scalePixels(target.peekPixels()!!, FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), false)
                        }
                        consume(target)
                    }
                }
            }
        }
    }

    // endregion

    // region D. export

    @Test
    fun d1_export12mpJpeg() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        exportStages(File(fixtures, "photo_12mp.jpg"), ImageFormat.JPEG, n = 7, warmup = 2)
        exportTotals(File(fixtures, "photo_12mp.jpg"), ImageFormat.JPEG, n = 5, sizes = listOf(1f, 60f))
    }

    @Test
    fun d2_export48mpJpeg() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        val heapMiB = Runtime.getRuntime().maxMemory() shr 20
        if (heapMiB < 2048) {
            println("EWM_PERF_SKIP platform=${PerfBench.PLATFORM} stage=D.48mp reason=heap $heapMiB MiB is below 2048")
            return
        }
        exportStages(File(fixtures, "photo_48mp.jpg"), ImageFormat.JPEG, n = 3, warmup = 1)
    }

    @Test
    fun d3_exportPng() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        exportStages(File(fixtures, "photo_3mp.png"), ImageFormat.PNG, n = 5, warmup = 1)
    }

    @Test
    fun d4_exportBatchOf10() {
        val fixtures = PerfBench.fixturesOrNull() ?: return
        val source = File(fixtures, "photo_12mp.jpg")
        exportBatch(source, count = 10, parallel = 1)
        val input = "photo_12mp.jpg-text14-JPEGq80"
        val images = List(10) { ImageInfo(MediaRef(source.absolutePath), width = 4000, height = 3000) }
        // As the session runs it (WatermarkSessionViewModel), then with other limits.
        val chosen = desktopParallelExports(images)
        PerfBench.note("batch10 runs $chosen photos at once here")
        PerfBench.interleaved(
            n = 3,
            warmup = 0,
            variants = listOf(Variant("D.port.batch10", input) { exportBatch(source, count = 10, chosen) }) +
                listOf(1, 2, 3, 4, 6, 8).map { parallel ->
                    Variant("D.port.batch10-parallel$parallel", input) { exportBatch(source, count = 10, parallel) }
                },
        )
    }

    private fun exportBatch(source: File, count: Int, parallel: Int): Unit = runBlocking {
        val dir = File(out, "export")
        val port = DesktopExportPipelinePort(outputDirProvider = { dir }, fontAccess = fontAccess)
        port.maxParallelExports(emptyList())
        val slots = Dispatchers.IO.limitedParallelism(parallel)
        List(count) {
            async(slots) { port.exportOne(ImageInfo(MediaRef(source.absolutePath)), base, prefs(ImageFormat.JPEG)) }
        }.awaitAll().forEach { File(assertIs<ExportOutcome.Success>(it).media.ref.value).delete() }
    }

    private fun export(source: File, wm: WaterMark, format: ImageFormat): Unit = runBlocking {
        val dir = File(out, "export")
        val port = DesktopExportPipelinePort(outputDirProvider = { dir }, fontAccess = fontAccess)
        val outcome = port.exportOne(ImageInfo(MediaRef(source.absolutePath)), wm, prefs(format))
        val media = assertIs<ExportOutcome.Success>(outcome, "$outcome").media
        sink += media.byteCount
        File(media.ref.value).delete()
    }

    private fun exportTotals(source: File, format: ImageFormat, n: Int, sizes: List<Float>) {
        PerfBench.interleaved(
            n = n,
            warmup = 1,
            gcEachRound = true,
            variants = sizes.map { size ->
                Variant("D.port.total", "${source.name}-text${size.toInt()}-$format") {
                    export(source, base.copy(textSize = size), format)
                }
            },
        )
    }

    /**
     * The port, then every step the port takes, then the codecs alone — all in the same round. The
     * stages keep the names they had with ImageIO, so that old and new results line up; `D.sub.decode`
     * is what was imageIORead, exif and toComposeImageBitmap.
     */
    private fun exportStages(source: File, format: ImageFormat, n: Int, warmup: Int) {
        val target = File(out, "stage.${format.name.lowercase()}").apply { parentFile.mkdirs() }
        PerfBench.laps("${source.name}-$format", n, warmup) { laps ->
            laps.lap("D.port.total-text14") { export(source, base, format) }

            val bytes = laps.lap("D.sub.read") { source.readBytes() }
            var composed = laps.lap("D.sub.decode") { DesktopImageDecoder.decode(bytes).also(::consume) }
            for (size in listOf(1f, 60f, 14f)) {
                val wm = base.copy(textSize = size)
                laps.lap("D.sub.cellRaster-text${size.toInt()}") {
                    consume(CommonWatermarkPipeline.composeCellRaster(composed.width, wm, env, null, FontFamily.Default).bitmap)
                }
                composed.asSkiaBitmap().close()
                composed = DesktopImageDecoder.decode(bytes)
                laps.lap("D.sub.composeOverBackground-text${size.toInt()}") {
                    CommonWatermarkPipeline.composeInto(composed, wm, env, null, 0.5f, 0.5f, FontFamily.Default)
                    consume(composed)
                }
            }
            val encoded = laps.lap("D.encode.production(toAwt+flatten+write)") {
                DesktopWatermarkTextRenderer.encode(composed, format, 80)
            }
            laps.lap("D.sub.atomicWrite") { DesktopAtomicFileWrite.publish(target, encoded) }

            exportLowerBounds(laps, bytes, composed, format == ImageFormat.JPEG, encoded.size)
            composed.asSkiaBitmap().close()
            target.delete()
        }
    }

    /** E. Not production: one decode and one encode of the same picture, no watermark. */
    private fun exportLowerBounds(
        laps: PerfBench.Laps,
        bytes: ByteArray,
        composed: ImageBitmap,
        jpeg: Boolean,
        productionSize: Int,
    ) {
        val awt = laps.lap("E.imageIO.decode") { ByteArrayInputStream(bytes).use { ImageIO.read(it) } }
        val awtBytes = laps.lap("E.imageIO.encode") {
            if (jpeg) writeJpeg(awt) else ByteArrayOutputStream().also { ImageIO.write(awt, "png", it) }.toByteArray()
        }
        val pixels = laps.lap("E.skia.decode") {
            Image.makeFromEncoded(bytes).use { image ->
                n32(image.width, image.height).also {
                    check(image.readPixels(it))
                    consume(it)
                }
            }
        }
        pixels.setImmutable()
        laps.lap("D.diag.makeFromBitmap-immutableShare") { Image.makeFromBitmap(pixels).use { sink += it.width } }
        val skiaFormat = if (jpeg) EncodedImageFormat.JPEG else EncodedImageFormat.PNG
        fun encode(bitmap: Bitmap): Int =
            Image.makeFromBitmap(bitmap).use { it.encodeToData(skiaFormat, 80)!!.use { data -> data.bytes.size } }
        val plainSize = laps.lap("E.skia.encode") { encode(pixels) }
        val markedSize = laps.lap("E.skia.encode-watermarked") { encode(composed.asSkiaBitmap()) }
        PerfBench.note(
            "encodedBytes jpeg=$jpeg production=$productionSize skiaWatermarked=$markedSize " +
                "imageIOPlain=${awtBytes.size} skiaPlain=$plainSize",
        )
    }

    /** The JDK's JPEG encoder at quality 80, which wrote the exports before Skia did. */
    private fun writeJpeg(rgb: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val bytes = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(bytes).use { ios ->
            writer.output = ios
            val param = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = 0.8f
            }
            writer.write(null, IIOImage(rgb, null, null), param)
            writer.dispose()
        }
        return bytes.toByteArray()
    }

    // endregion

    private fun prefs(format: ImageFormat) = UserPreferences(outputFormat = format, compressLevel = 80)

    /** The editor's icon: decoded once at 256 px and cached (WatermarkIconCache). */
    private fun previewIcon(fixtures: File): ImageBitmap =
        DesktopImageDecoder.decodeThumbnail(File(fixtures, "photo_3mp.png"), maxEdgePx = 256)

    private fun n32(width: Int, height: Int) =
        Bitmap().apply { check(allocPixels(SkImageInfo.makeN32(width, height, ColorAlphaType.PREMUL))) }

    private fun consume(bitmap: Bitmap) {
        sink += bitmap.getColor(bitmap.width / 2, bitmap.height / 2)
    }

    private fun fit(width: Int, height: Int, edge: Int): Pair<Int, Int> {
        val scale = (edge.toFloat() / maxOf(width, height)).coerceAtMost(1f)
        return (width * scale).toInt() to (height * scale).toInt()
    }

    private fun draw(target: ImageBitmap, block: DrawScope.() -> Unit) =
        drawInto(Canvas(target), target.width, target.height, block)

    private fun drawInto(
        canvas: androidx.compose.ui.graphics.Canvas,
        width: Int,
        height: Int,
        block: DrawScope.() -> Unit,
    ) = CanvasDrawScope().draw(
        Density(1f),
        LayoutDirection.Ltr,
        canvas,
        Size(width.toFloat(), height.toFloat()),
        block,
    )

    private fun dims(overlay: OverlayCell) =
        "logical=${overlay.logicalWidth}x${overlay.logicalHeight} bitmap=${overlay.cell.width}x${overlay.cell.height} " +
            "repeatTile=${overlay.previewRepeatTile?.bitmap?.let { "${it.width}x${it.height}" }}"

    private fun printEnvironment() = PerfBench.note(
        "env java=${System.getProperty("java.version")} os=${System.getProperty("os.name")} " +
            "${System.getProperty("os.version")} ${System.getProperty("os.arch")} cpus=${Runtime.getRuntime().availableProcessors()} " +
            "maxHeapMiB=${Runtime.getRuntime().maxMemory() shr 20} rasterizer=skia-cpu",
    )

    private companion object {
        const val PREVIEW_W = 1440
        const val PREVIEW_H = 1920
        val SIZES = listOf(1f, 14f, 60f, 100f)
    }
}
