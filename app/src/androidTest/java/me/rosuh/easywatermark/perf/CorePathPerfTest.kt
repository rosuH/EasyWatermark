package me.rosuh.easywatermark.perf

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RenderNode
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.font.AndroidWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.render.AndroidCommonRaster
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.WatermarkCellComposer
import me.rosuh.easywatermark.render.WatermarkGeometry
import me.rosuh.easywatermark.render.WatermarkIconCache
import me.rosuh.easywatermark.render.toComposeDrawStyle
import me.rosuh.easywatermark.render.toComposeFontStyle
import me.rosuh.easywatermark.session.AndroidExportPipelinePort
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.ui.OverlayCell
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.renderOverlayCell
import me.rosuh.easywatermark.ui.withPreviewRepeatTile
import me.rosuh.easywatermark.utils.FileUtils.Companion.outPutFolderName
import me.rosuh.easywatermark.utils.bitmap.decodeBitmapFromUri
import me.rosuh.easywatermark.utils.bitmap.decodePreviewSourceBypassingCache
import me.rosuh.easywatermark.utils.bitmap.decodeSampledBitmapFromResourceSync
import me.rosuh.easywatermark.utils.ktx.toMediaStoreMimeType
import org.junit.After
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Core-path stage timings (preview tick, overlay draw, preview decode, export). Local harness only,
 * **not** a CI gate and it never asserts a duration.
 *
 * Opt-in: without `-e ewmPerf 1` every method returns at once. Arguments:
 * - `ewmPerfFixtures` device directory holding the `photo_*` fixtures (readable by the app);
 * - `ewmPerfStages` optional comma list of `A,B,C,D,E,BATCH,48` (default: all).
 *
 * Each result is one line, streamed through the instrumentation status and logcat:
 * `EWM_PERF platform=android stage=<s> input=<i> minMs=<x> medMs=<y> n=<n>`.
 *
 * The pipeline keeps finished cells. Stages that time a raster drop them first ([dropCells]);
 * `tick.only.*` and `overlay.*` keep them, as a user's edit finds them.
 *
 * Methods run in name order and the 48 MP ones come last: a low-memory kill there keeps every
 * earlier line. Sources are inserted into MediaStore and removed in [cleanUp], like all outputs.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CorePathPerfTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args: Bundle = InstrumentationRegistry.getArguments()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val ownedRows = ArrayList<Uri>()

    private val fontAccess by lazy { AndroidWatermarkFontAccess(context.applicationContext) }
    private val port by lazy { AndroidExportPipelinePort(appContext = context.applicationContext) }

    @After
    fun cleanUp() {
        ownedRows.forEach { uri -> runCatching { resolver.delete(uri, null, null) } }
        ownedRows.clear()
        iconFile().delete()
    }

    // region A. adjust tick

    @Test
    fun a1_adjustTick_text() {
        if (!enabled("A")) return
        val base = WaterMark.default
        val variants = ArrayList<Variant>()
        for (size in listOf(1f, 14f, 60f, 100f)) {
            val wm = base.copy(textSize = size)
            val input = "text_s${size.toInt()}_w$PREVIEW_WIDTH"
            val sample = previewTick(wm, PREVIEW_WIDTH, null)
            info(
                "cell $input logical=${sample.logicalWidth}x${sample.logicalHeight} " +
                    "bitmap=${sample.cell.width}x${sample.cell.height} " +
                    "tile=${sample.previewRepeatTile?.bitmap?.let { "${it.width}x${it.height}" } ?: "none"}",
            )
            variants += Variant("tick.total", input, before = dropCells) { previewTick(wm, PREVIEW_WIDTH, null) }
            variants += Variant("tick.cellRaster", input, before = dropCells) { cellRaster(wm, PREVIEW_WIDTH) }
        }
        // Size slider as the user drives it: every tick is a size not seen before.
        variants += Variant("tick.sweep.textSize", "text_s14plus_w$PREVIEW_WIDTH") { i ->
            previewTick(base.copy(textSize = 14f + i * 0.13f), PREVIEW_WIDTH, null)
        }
        // decodePreviewSourceBypassingCache keeps 2016 px of a 4032 px wide photo in this pane.
        variants += Variant("tick.total", "text_s14_w2016", before = dropCells) { previewTick(base, 2016, null) }
        run(variants)
    }

    @Test
    fun a2_adjustTick_onlyOneFieldChanged() {
        if (!enabled("A")) return
        for (size in listOf(14f, 60f)) {
            val base = WaterMark.default.copy(textSize = size)
            val input = "text_s${size.toInt()}_w$PREVIEW_WIDTH"
            // `before` replays the unchanged config, so the timed tick differs from the previous one
            // in exactly the named field, with a value no earlier tick used where the field allows it.
            fun only(field: String, change: (Int) -> WaterMark) = Variant(
                stage = "tick.only.$field",
                input = input,
                before = { previewTick(base, PREVIEW_WIDTH, null) },
            ) { i -> previewTick(change(i), PREVIEW_WIDTH, null) }
            run(
                listOf(
                    only("nothing") { base },
                    only("alpha") { i -> base.copy(alpha = 250 - i % 200) },
                    only("tileMode") { base.copy(tileMode = WatermarkTileMode.CLAMP) },
                    only("gap") { i -> base.copy(hGap = 1 + i % 60, vGap = 1 + i % 60) },
                    only("degree") { i -> base.copy(degree = 300f - i % 200) },
                    only("color") { i -> base.copy(textColor = Color.rgb(255, 20 + i % 200, 40)) },
                ),
            )
        }
    }

    @Test
    fun a3_adjustTick_image() {
        if (!enabled("A")) return
        val iconUri = Uri.fromFile(writeIcon())
        val icon = decodeIcon(iconUri)
        val variants = ArrayList<Variant>()
        variants += Variant("icon.decode", "png_512") { decodeIcon(iconUri) }
        for (size in listOf(1f, 14f, 60f, 100f)) {
            val wm = imageConfig(iconUri).copy(textSize = size)
            variants += Variant("tick.total", "image_s${size.toInt()}_w$PREVIEW_WIDTH", before = dropCells) {
                previewTick(wm, PREVIEW_WIDTH, icon)
            }
        }
        val base = imageConfig(iconUri)
        variants += Variant(
            stage = "tick.only.alpha",
            input = "image_s14_w$PREVIEW_WIDTH",
            before = { previewTick(base, PREVIEW_WIDTH, icon) },
        ) { i -> previewTick(base.copy(alpha = 250 - i % 200), PREVIEW_WIDTH, icon) }
        run(variants)
        icon.recycle()
    }

    /** Text measure vs raster vs repeat-tile stitch, each called as the composer calls it. */
    @Test
    fun a4_adjustTick_split() {
        if (!enabled("A")) return
        val variants = ArrayList<Variant>()
        for (size in listOf(1f, 14f, 60f, 100f)) {
            val wm = WaterMark.default.copy(textSize = size)
            val input = "text_s${size.toInt()}_w$PREVIEW_WIDTH"
            val raster = cellRaster(wm, PREVIEW_WIDTH)
            val layout = measureText(wm, PREVIEW_WIDTH)
            val overlay = overlayOf(raster, wm, PREVIEW_WIDTH)
            variants += Variant("tick.text.measure", input) { measureText(wm, PREVIEW_WIDTH) }
            variants += Variant("tick.text.raster", input) { paintText(layout, raster, wm) }
            if (overlay.withPreviewRepeatTile().previewRepeatTile != null) {
                variants += Variant("tick.repeatTile", input, before = dropCells) { overlay.withPreviewRepeatTile() }
            }
        }
        run(variants)
    }

    // endregion

    // region B. overlay frame draw

    /**
     * `sw`: CPU raster into a bitmap, not what the GPU does on screen. `record`: the UI-thread cost
     * of recording the same draw into a RenderNode, which is what a Compose frame pays.
     */
    @Test
    fun b_overlayFrameDraw() {
        if (!enabled("B")) return
        val target = Bitmap.createBitmap(PANE_WIDTH, PANE_HEIGHT, Bitmap.Config.ARGB_8888)
        val targetCanvas = Canvas(target.asImageBitmap())
        val node = if (Build.VERSION.SDK_INT >= 29) {
            RenderNode("ewm-perf").apply { setPosition(0, 0, PANE_WIDTH, PANE_HEIGHT) }
        } else {
            null
        }
        val variants = ArrayList<Variant>()
        fun add(input: String, overlay: OverlayCell) {
            val layer: DrawScope.() -> Unit = {
                PerfOverlayShim.drawLiveOverlayLayer(this, PANE_WIDTH, PANE_HEIGHT, overlay)
            }
            variants += Variant("overlay.layer.sw", input, after = {}) {
                draw(targetCanvas, layer)
                target
            }
            variants += Variant("overlay.tiles.sw", input, after = {}) {
                draw(targetCanvas) {
                    PerfOverlayShim.drawOverlayTiles(this, overlay, PANE_WIDTH.toFloat(), PANE_HEIGHT.toFloat())
                }
                target
            }
            if (node != null && Build.VERSION.SDK_INT >= 29) {
                variants += Variant("overlay.layer.record", input, after = {}) {
                    val canvas = node.beginRecording()
                    try {
                        draw(Canvas(canvas), layer)
                    } finally {
                        node.endRecording()
                    }
                    null
                }
            }
        }
        for (size in listOf(1f, 14f, 60f)) {
            val overlay = previewTick(WaterMark.default.copy(textSize = size), PANE_WIDTH, null)
            add("text_s${size.toInt()}_${PANE_WIDTH}x$PANE_HEIGHT", overlay)
            // The per-cell loop a gesture draft falls back to when it swaps the cell.
            if (overlay.previewRepeatTile != null) {
                add("text_s${size.toInt()}_noTile_${PANE_WIDTH}x$PANE_HEIGHT", overlay.copy(previewRepeatTile = null))
            }
        }
        run(variants)
        target.recycle()
    }

    // endregion

    // region C. preview source decode

    @Test
    fun c1_previewSource() {
        if (!enabled("C")) return
        val variants = ArrayList<Variant>()
        for (name in listOf(JPEG_12, JPEG_48, "photo_12mp_portrait.jpg", "photo_12mp_exif6.jpg", "photo_3mp.png", "photo_12mp.heic")) {
            val uri = insertFixture(name) ?: continue
            val input = inputName(name)
            val optional = name.endsWith(".heic")
            variants += Variant("preview.sourceDecode", input, optional = optional) { decodePreview(uri) }
            variants += Variant("preview.exifRead", input, optional = optional) { readExif(uri) }
            variants += Variant("preview.bounds", input, optional = optional) {
                check(readBounds(uri).outWidth > 0) { "bounds failed" }
            }
        }
        run(variants)
    }

    /** Decode plus first cell: the work between a pick and the first live preview, without UI. */
    @Test
    fun c2_firstLivePreview() {
        if (!enabled("C")) return
        val variants = listOf(JPEG_12, JPEG_48).mapNotNull { name ->
            val uri = insertFixture(name) ?: return@mapNotNull null
            Variant("preview.firstLive", inputName(name), before = dropCells) {
                val photo = decodePreview(uri)
                previewTick(WaterMark.default, photo.width, null)
                photo
            }
        }
        run(variants)
    }

    // endregion

    // region D. export

    @Test
    fun d1_export_12mp() {
        if (!enabled("D")) return
        exportTotals(JPEG_12, listOf(1f, 14f, 60f), optional = false)
        exportStages(JPEG_12)
    }

    @Test
    fun d2_export_png() {
        if (!enabled("D")) return
        val uri = insertFixture("photo_3mp.png") ?: return
        run(listOf(exportVariant("export.total", "png_3mp_to_png", uri, WaterMark.default, PNG)))
        val bitmap = decodeExport(uri)
        run(listOf(Variant("export.encode.png", "png_3mp") { compress(bitmap, Bitmap.CompressFormat.PNG, 80) }))
        bitmap.recycle()
    }

    @Test
    fun d3_export_batch10() {
        if (!enabled("BATCH")) return
        val uris = (1..BATCH_SIZE).map { insertFixture(JPEG_12) ?: return }
        // One export warms the code paths; the batch then runs one photo after the other, as startExport does.
        deleteRow(exportOne(uris.first(), WaterMark.default, JPEG))
        val samples = LongArray(3) {
            CommonWatermarkPipeline.clearCellMemo()
            val outputs = ArrayList<Uri>()
            val start = System.nanoTime()
            uris.forEach { outputs += exportOne(it, WaterMark.default, JPEG) }
            val elapsed = System.nanoTime() - start
            outputs.forEach(::deleteRow)
            elapsed
        }
        emit("export.batch$BATCH_SIZE", "jpeg_12mp_s14", samples)
    }

    /** The same batch as the save button runs it: the Session decides what goes on at once. */
    @Test
    fun d4_export_batch10_session() {
        if (!enabled("BATCH")) return
        val uris = (1..BATCH_SIZE).map { insertFixture(JPEG_12) ?: return }
        val stores = File(context.cacheDir, "ewm_perf_stores_${System.nanoTime()}")
        fun store(name: String) = PreferenceDataStoreFactory.create { File(stores, "$name.preferences_pb") }
        val preferences = UserConfigRepository(store("user"))
        runBlocking {
            preferences.updateFormat(JPEG.outputFormat)
            preferences.updateCompressLevel(JPEG.compressLevel)
        }
        val session = WatermarkSessionViewModel(
            WaterMarkRepository(store("watermark"), { WaterMark.default.text }, { WatermarkTileMode.fromStorageId(it) }),
            preferences,
            port,
        )
        fun exportAll(photos: List<Uri>): Long {
            CommonWatermarkPipeline.clearCellMemo()
            val images = photos.map { ImageInfo(uri = MediaRef(it.toString())) }
            val start = System.nanoTime()
            runBlocking { session.exportAndAwait(images) }
            val elapsed = System.nanoTime() - start
            val outputs = images.map { info ->
                val state = info.jobState
                check(state is JobState.Success) { "session export failed: $state" }
                (state.result.data as MediaRef).value.toUri()
            }
            outputs.forEach(::deleteRow)
            return elapsed
        }
        exportAll(uris.take(1))
        emit("export.batch$BATCH_SIZE.session", "jpeg_12mp_s14", LongArray(3) { exportAll(uris) })
        session.viewModelScope.cancel()
        stores.deleteRecursively()
    }

    @Test
    fun z1_export_48mp() {
        if (!enabled("48")) return
        exportTotals(JPEG_48, listOf(14f), optional = true)
        exportStages(JPEG_48)
    }

    private fun exportTotals(name: String, sizes: List<Float>, optional: Boolean) {
        val uri = insertFixture(name) ?: return
        val input = inputName(name)
        run(
            sizes.map { size ->
                exportVariant(
                    stage = "export.total",
                    input = "${input}_s${size.toInt()}",
                    uri = uri,
                    config = WaterMark.default.copy(textSize = size),
                    prefs = JPEG,
                    optional = optional,
                )
            },
        )
    }

    /**
     * The steps of an export that needs new frames, in order. The port skips `allocAndBlit` and `flatten`
     * for a photo it can draw into. Bitmaps are dropped so that the peak stays at two full-size buffers.
     */
    private fun exportStages(name: String) {
        val uri = insertFixture(name) ?: return
        val input = inputName(name)
        run(
            listOf(
                Variant("export.readBytes", input) { readBytes(uri) },
                Variant("export.exifRead", input) { readExif(uri) },
                Variant("export.bounds", input) { readBounds(uri) },
                Variant("export.decode", input) { decodeExport(uri) },
                Variant("export.decode.factoryImmutable", input) { decodeStream(uri, mutable = false) },
                Variant("export.decode.factoryMutable", input) { decodeStream(uri, mutable = true) },
            ),
        )

        val source = decodeExport(uri)
        val stages = ArrayList<Variant>()
        stages += Variant("export.asImageBitmap", input, after = {}) { source.asImageBitmap() }
        // Part of composeOver: the output allocation and photo copy a mutable decode would not need.
        stages += Variant("export.allocAndBlit", input) { copyOnto(source, white = false) }
        for (size in listOf(1f, 14f, 60f)) {
            val wm = WaterMark.default.copy(textSize = size)
            val sized = "${input}_s${size.toInt()}"
            val cell = cellRaster(wm, source.width)
            info("cell $sized logical=${cell.logicalWidth}x${cell.logicalHeight} bitmap=${cell.bitmap.width}x${cell.bitmap.height}")
            stages += Variant("export.cellRaster", sized, before = dropCells) { cellRaster(wm, source.width) }
            stages += Variant("export.composeOver", sized) { composeOver(source, cell, wm) }
            stages += Variant("export.composeToBitmap", sized, before = dropCells) { composeToBitmap(source, wm) }
        }
        run(stages)

        val composed = composeToBitmap(source, WaterMark.default)
        source.recycle()
        run(listOf(Variant("export.flatten", input) { copyOnto(composed, white = true) }))
        val flat = copyOnto(composed, white = true)
        composed.recycle()
        run(listOf(Variant("export.encode.jpegQ80", input) { compress(flat, Bitmap.CompressFormat.JPEG, 80) }))
        persistStages(input, flat)
        flat.recycle()
    }

    /** MediaStore half of the port (`persistQPlus`), split at its own calls. */
    private fun persistStages(input: String, flat: Bitmap) {
        val encoded = ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        info("encoded $input bytes=${encoded.size}")
        val rounds = 7
        val insert = LongArray(rounds)
        val open = LongArray(rounds)
        val write = LongArray(rounds)
        val publish = LongArray(rounds)
        val compressToFd = LongArray(rounds)
        for (round in -1 until rounds) { // round -1 warms up
            for (compressing in listOf(false, true)) {
                val t0 = System.nanoTime()
                val uri = insertPending("ewm_perf_out_${System.nanoTime()}.jpg", "image/jpeg", "Pictures/$outPutFolderName/")
                val t1 = System.nanoTime()
                val pfd = checkNotNull(resolver.openFileDescriptor(uri, "w", null))
                val t2 = System.nanoTime()
                pfd.use {
                    val out = FileOutputStream(it.fileDescriptor)
                    if (compressing) check(flat.compress(Bitmap.CompressFormat.JPEG, 80, out)) else out.write(encoded)
                }
                val t3 = System.nanoTime()
                publish(uri)
                val t4 = System.nanoTime()
                deleteRow(uri)
                if (round < 0) continue
                if (compressing) {
                    compressToFd[round] = t3 - t2
                } else {
                    insert[round] = t1 - t0
                    open[round] = t2 - t1
                    write[round] = t3 - t2
                    publish[round] = t4 - t3
                }
            }
        }
        emit("export.persist.insertRow", input, insert)
        emit("export.persist.openFd", input, open)
        emit("export.persist.writeEncoded", input, write)
        emit("export.persist.compressToFd", input, compressToFd)
        emit("export.persist.publish", input, publish)
    }

    // endregion

    // region E. lower bound: platform codec only, no watermark, no MediaStore

    @Test
    fun e_lowerBound_12mp() {
        if (!enabled("E")) return
        lowerBound(JPEG_12, optional = false)
    }

    @Test
    fun z2_lowerBound_48mp() {
        if (!enabled("48")) return
        lowerBound(JPEG_48, optional = true)
    }

    private fun lowerBound(name: String, optional: Boolean) {
        val file = fixture(name) ?: return
        val input = inputName(name)
        val bytes = file.readBytes()
        val sample = if (name == JPEG_48) 4 else 2 // what calculateInSampleSize picks for this pane
        val variants = ArrayList<Variant>()
        fun factory(sampleSize: Int) = checkNotNull(
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inMutable = true; inSampleSize = sampleSize },
            ),
        )
        variants += Variant("lb.decode.byteArray", input, optional) { factory(1) }
        variants += Variant("lb.decode.fd", input, optional) {
            FileInputStream(file).use { checkNotNull(BitmapFactory.decodeFileDescriptor(it.fd)) }
        }
        variants += Variant("lb.previewDecode.byteArray", "${input}_div$sample", optional) { factory(sample) }
        if (Build.VERSION.SDK_INT >= 28) {
            fun imageDecoder(sampleSize: Int) = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sampleSize)
            }
            variants += Variant("lb.decode.imageDecoder", input, optional) { imageDecoder(1) }
            variants += Variant("lb.previewDecode.imageDecoder", "${input}_div$sample", optional) { imageDecoder(sample) }
        }
        variants += Variant("lb.decodePlusEncode", input, optional) {
            factory(1).also { compress(it, Bitmap.CompressFormat.JPEG, 80) }
        }
        run(variants)
        val decoded = factory(1)
        run(listOf(Variant("lb.encode.jpegQ80", input, optional) { compress(decoded, Bitmap.CompressFormat.JPEG, 80) }))
        decoded.recycle()
    }

    // endregion

    // region production calls

    /** The paint handler of `WaterMarkCanvas` after its Source cache hit: same calls, same hops. */
    private fun previewTick(wm: WaterMark, width: Int, icon: Bitmap?): OverlayCell = runBlocking {
        val family = withContext(Dispatchers.Default) { family(wm) }
        renderOverlayCell(wm, width, 0.5f, 0.5f, AndroidCommonRaster.textRasterEnv(context), icon?.asImageBitmap(), family)
    }

    private suspend fun family(wm: WaterMark): FontFamily? =
        if (wm.markMode == WatermarkMode.Text) {
            (fontAccess.resolve(wm.fontRef) as FontResolution.Success).family
        } else {
            null
        }

    private fun overlayOf(raster: RasteredWatermarkCell, wm: WaterMark, width: Int): OverlayCell = overlayCellFrom(
        raster = raster,
        config = wm,
        offsetX = 0.5f,
        offsetY = 0.5f,
        builtForWidth = if (wm.markMode == WatermarkMode.Text) width else raster.logicalWidth,
    )

    private fun cellRaster(wm: WaterMark, width: Int): RasteredWatermarkCell =
        AndroidCommonRaster.composeCellRaster(context, wm, width, null, FontFamily.Default)

    private fun decodePreview(uri: Uri): Bitmap {
        val result = decodePreviewSourceBypassingCache(resolver, uri, PANE_WIDTH, PANE_HEIGHT)
        return checkNotNull(result.data?.bitmap) { "preview decode failed: ${result.message}" }
    }

    private fun decodeExport(uri: Uri): Bitmap = runBlocking {
        val result = decodeBitmapFromUri(resolver, uri)
        checkNotNull(result.data?.bitmap) { "export decode failed: ${result.message}" }
    }

    private fun decodeIcon(uri: Uri): Bitmap = checkNotNull(
        decodeSampledBitmapFromResourceSync(
            resolver,
            uri,
            WatermarkIconCache.ICON_MAX_EDGE_PX,
            WatermarkIconCache.ICON_MAX_EDGE_PX,
        ).data?.bitmap,
    )

    private fun composeToBitmap(source: Bitmap, wm: WaterMark): Bitmap = AndroidCommonRaster.composeToBitmap(
        context = context,
        background = source,
        config = wm,
        imageInfo = ImageInfo(uri = MediaRef.Empty, width = source.width, height = source.height),
        fontFamily = FontFamily.Default,
    )

    private fun composeOver(source: Bitmap, cell: RasteredWatermarkCell, wm: WaterMark): ImageBitmap =
        WatermarkCellComposer.composeOverBackground(
            background = source.asImageBitmap(),
            cell = cell.bitmap,
            tileMode = WatermarkTileMode.REPEAT,
            offsetX = wm.repeatOffsetX,
            offsetY = wm.repeatOffsetY,
            alpha = wm.alpha / 255f,
            tileWidth = cell.logicalWidth,
            tileHeight = cell.logicalHeight,
            drawWidth = cell.drawWidth,
            drawHeight = cell.drawHeight,
        )

    private fun exportOne(uri: Uri, config: WaterMark, prefs: UserPreferences): Uri {
        val outcome = runBlocking { port.exportOne(ImageInfo(uri = MediaRef(uri.toString())), config, prefs) }
        check(outcome is ExportOutcome.Success) {
            "exportOne failed: ${(outcome as? ExportOutcome.Failure)?.failure?.message}"
        }
        return Uri.parse(outcome.media.ref.value).also { ownedRows += it }
    }

    private fun exportVariant(
        stage: String,
        input: String,
        uri: Uri,
        config: WaterMark,
        prefs: UserPreferences,
        optional: Boolean = false,
    ) = Variant(stage, input, optional, before = dropCells, after = { deleteRow(it as Uri) }) { exportOne(uri, config, prefs) }

    // endregion

    // region copies of private production steps

    /** The orientation read of `readExifTransform`. */
    private fun readExif(uri: Uri): Int = checkNotNull(resolver.openInputStream(uri)).use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
    }

    /** The encoded bounds alone; [readExif] is the other half of the app's size probe. */
    private fun readBounds(uri: Uri): BitmapFactory.Options =
        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { options ->
            checkNotNull(resolver.openInputStream(uri)).use { BitmapFactory.decodeStream(it, null, options) }
        }

    private fun decodeStream(uri: Uri, mutable: Boolean): Bitmap = checkNotNull(resolver.openInputStream(uri)).use {
        checkNotNull(
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = mutable }),
        )
    }

    /** `bitmapForEncode` for JPEG when [white]; else only its allocation and copy. */
    private fun copyOnto(source: Bitmap, white: Boolean): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        if (white) canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, 0f, 0f, null)
        return out
    }

    /** The measure step of `composeTextCellLocked` (single line: measured once). */
    private fun measureText(wm: WaterMark, width: Int): TextLayoutResult {
        val env = AndroidCommonRaster.textRasterEnv(context)
        val (weight, fontStyle) = wm.textTypeface.toComposeFontStyle()
        return TextMeasurer(env.fontFamilyResolver, env.density, env.layoutDirection).measure(
            text = AnnotatedString(wm.text),
            style = TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = weight,
                fontStyle = fontStyle,
                fontSize = WatermarkGeometry.fontPx(wm.textSize, width).coerceAtLeast(0.5f).sp,
                drawStyle = wm.textStyle.toComposeDrawStyle(),
            ),
        )
    }

    /** The raster step of `composeTextCellLocked`, into a bitmap shaped like [like]. */
    private fun paintText(layout: TextLayoutResult, like: RasteredWatermarkCell, wm: WaterMark): ImageBitmap {
        val out = ImageBitmap(like.bitmap.width, like.bitmap.height, ImageBitmapConfig.Argb8888)
        val drawW = like.drawWidth.toFloat()
        val drawH = like.drawHeight.toFloat()
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(out),
            Size(out.width.toFloat(), out.height.toFloat()),
        ) {
            scale(out.width / drawW, out.height / drawH, pivot = Offset.Zero) {
                rotate(wm.degree, pivot = Offset(drawW / 2f, drawH / 2f)) {
                    translate((drawW - like.contentWidth) / 2f, (drawH - like.contentHeight) / 2f) {
                        drawIntoCanvas {
                            layout.multiParagraph.paint(
                                canvas = it,
                                color = androidx.compose.ui.graphics.Color(wm.textColor),
                                drawStyle = wm.textStyle.toComposeDrawStyle(),
                            )
                        }
                    }
                }
            }
        }
        return out
    }

    // endregion

    // region harness

    /**
     * One timed call. [before] and [after] are outside the timing; [body] gets a counter that never
     * repeats. An [optional] variant that throws is reported and dropped instead of failing the test.
     */
    private inner class Variant(
        val stage: String,
        val input: String,
        val optional: Boolean = false,
        val before: (Int) -> Unit = {},
        val after: (Any?) -> Unit = { release(it) },
        val body: (Int) -> Any?,
    ) {
        private var calls = 0
        val samples = ArrayList<Long>()

        fun time(): Long {
            val i = calls++
            before(i)
            val start = System.nanoTime()
            val out = body(i)
            touch(out)
            val elapsed = System.nanoTime() - start
            after(out)
            return elapsed
        }
    }

    /** Warm up, then one call of every variant per round, so machine noise hits all of them alike. */
    private fun run(variants: List<Variant>) {
        val live = variants.toMutableList()
        fun attempt(variant: Variant): Long? = try {
            variant.time()
        } catch (t: Throwable) {
            if (!variant.optional) throw t
            info("skip stage=${variant.stage} input=${variant.input} reason=${t.javaClass.simpleName}:${t.message}")
            live -= variant
            null
        }

        val estimates = HashMap<Variant, Long>()
        for (round in 0 until WARM_UP_ROUNDS) {
            for (variant in live.toList()) {
                val known = estimates[variant]
                if (known != null && known > SLOW_NANOS) continue // one warm-up call is enough
                val elapsed = attempt(variant) ?: continue
                estimates[variant] = minOf(known ?: Long.MAX_VALUE, elapsed)
            }
        }
        val rounds = live.associateWith { variant ->
            val ms = checkNotNull(estimates[variant]) / 1e6
            if (ms < 5) 31 else if (ms < 100) 11 else if (ms < 500) 5 else 3
        }
        for (round in 0 until (rounds.values.maxOrNull() ?: 0)) {
            for (variant in live.toList()) {
                if (round < rounds.getValue(variant)) attempt(variant)?.let { variant.samples += it }
            }
        }
        live.forEach { emit(it.stage, it.input, it.samples.toLongArray()) }
    }

    private fun emit(stage: String, input: String, nanos: LongArray) {
        if (nanos.isEmpty()) return
        val sorted = nanos.sortedArray()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
        line(
            String.format(
                Locale.US,
                "EWM_PERF platform=android stage=%s input=%s minMs=%.4f medMs=%.4f n=%d",
                stage, input, sorted.first() / 1e6, median / 1e6, sorted.size,
            ),
        )
    }

    private fun info(message: String) = line("EWM_PERF_INFO $message")

    private fun line(text: String) {
        Log.i("EWM_PERF", text)
        instrumentation.sendStatus(2, Bundle().apply { putString("stream", "\n$text") })
    }

    private fun enabled(stage: String): Boolean {
        if (args.getString("ewmPerf") != "1") return false
        val wanted = args.getString("ewmPerfStages")?.split(',')?.map { it.trim() }
        if (wanted != null && stage !in wanted) return false
        if (Build.VERSION.SDK_INT < 29) {
            info("skip stage=$stage reason=needs-api-29-for-scoped-MediaStore-rows")
            return false
        }
        if (!envPrinted) {
            envPrinted = true
            info(
                "env sdk=${Build.VERSION.SDK_INT} model=${Build.MODEL.replace(' ', '_')} abi=${Build.SUPPORTED_ABIS.first()} " +
                    "cores=${Runtime.getRuntime().availableProcessors()} heapMb=${Runtime.getRuntime().maxMemory() shr 20} " +
                    "buildType=${BuildConfig.BUILD_TYPE} version=${BuildConfig.VERSION_NAME}",
            )
        }
        return true
    }

    /** Reads one pixel, so no lazy decode or draw can escape the timing. */
    private fun touch(out: Any?) {
        when (out) {
            is Bitmap -> sink = sink xor out.getPixel(out.width / 2, out.height / 2)
            is ImageBitmap -> touch(out.asAndroidBitmap())
            is RasteredWatermarkCell -> touch(out.bitmap)
            is OverlayCell -> {
                touch(out.cell)
                out.previewRepeatTile?.let { touch(it.bitmap) }
            }
            is ByteArray -> sink = sink xor out.size
            is Int -> sink = sink xor out
        }
    }

    /** Frees a full frame. Cells and their tiles belong to the pipeline, which may hand them out again. */
    private fun release(out: Any?) {
        when (out) {
            is Bitmap -> out.recycle()
            is ImageBitmap -> out.asAndroidBitmap().recycle()
        }
    }

    private val dropCells: (Int) -> Unit = { CommonWatermarkPipeline.clearCellMemo() }

    private fun draw(canvas: Canvas, block: DrawScope.() -> Unit) = CanvasDrawScope().draw(
        Density(1f),
        LayoutDirection.Ltr,
        canvas,
        Size(PANE_WIDTH.toFloat(), PANE_HEIGHT.toFloat()),
        block,
    )

    private fun compress(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int): Int {
        val out = CountingSink()
        check(bitmap.compress(format, quality, out))
        return out.count
    }

    private class CountingSink : OutputStream() {
        var count = 0
        override fun write(b: Int) {
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            count += len
        }
    }

    // endregion

    // region fixtures and MediaStore rows

    private fun fixture(name: String): File? {
        val dir = args.getString("ewmPerfFixtures")
        val file = dir?.let { File(it, name) }
        if (file == null || !file.canRead()) {
            info("skip fixture=$name reason=not-readable-in-ewmPerfFixtures=$dir")
            return null
        }
        return file
    }

    private fun insertFixture(name: String): Uri? {
        val file = fixture(name) ?: return null
        val mime = when (file.extension) {
            "png" -> ImageFormat.PNG.toMediaStoreMimeType()
            "heic" -> "image/heic"
            else -> ImageFormat.JPEG.toMediaStoreMimeType()
        }
        val uri = insertPending("ewm_perf_src_${System.nanoTime()}_$name", mime, "Pictures/EWMPerf/")
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        publish(uri)
        return uri
    }

    private fun insertPending(displayName: String, mime: String, relativePath: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return checkNotNull(resolver.insert(collection, values)).also { ownedRows += it }
    }

    private fun publish(uri: Uri) {
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    }

    private fun deleteRow(uri: Uri) {
        resolver.delete(uri, null, null)
        ownedRows -= uri
    }

    private fun readBytes(uri: Uri): ByteArray = checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }

    private fun inputName(fixture: String): String {
        val file = File(fixture)
        val kind = if (file.extension == "jpg") "jpeg" else file.extension
        return "${kind}_${file.nameWithoutExtension.removePrefix("photo_")}"
    }

    private fun iconFile() = File(context.cacheDir, "ewm_perf_icon.png")

    /** A 512 px sticker-like PNG with transparency; the icon decode halves it to 256. */
    private fun writeIcon(): File {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xFF, 0xB8, 0x00) }
        android.graphics.Canvas(bitmap).drawCircle(256f, 256f, 220f, paint)
        return iconFile().also { file ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    private fun imageConfig(icon: Uri) =
        WaterMark.default.copy(markMode = WatermarkMode.Image, iconUri = MediaRef(icon.toString()))

    // endregion

    private companion object {
        const val PREVIEW_WIDTH = 1440
        const val PANE_WIDTH = 1440
        const val PANE_HEIGHT = 1920
        const val BATCH_SIZE = 10
        const val WARM_UP_ROUNDS = 10
        const val SLOW_NANOS = 50_000_000L
        const val JPEG_12 = "photo_12mp.jpg"
        const val JPEG_48 = "photo_48mp.jpg"

        val JPEG = UserPreferences(ImageFormat.JPEG, 80)
        val PNG = UserPreferences(ImageFormat.PNG, 80)

        @Volatile
        var sink = 0
        var envPrinted = false
    }
}
