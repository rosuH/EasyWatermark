package me.rosuh.easywatermark.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.GatedPreferencesStore
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.font.FontStyleCapability
import me.rosuh.easywatermark.font.WatermarkFontAccess
import me.rosuh.easywatermark.render.DesktopImageDecoder
import me.rosuh.easywatermark.render.DesktopWatermarkComposer
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.PreviewImageRepository
import me.rosuh.easywatermark.render.PreviewSourceReuseProbe
import me.rosuh.easywatermark.render.PreviewWorkingSetBudget
import me.rosuh.easywatermark.render.freezeForDraw
import me.rosuh.easywatermark.session.AppIntent
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect

/**
 * The Desktop editor's live preview against a real Session: what is in memory is on screen when the
 * call returns, everything else is painted once, and nothing stale ever shows.
 */
class DesktopEditorPreviewTest {

    private val dir = File("build/editor-preview-${System.nanoTime()}").apply { mkdirs() }
    private val store = GatedPreferencesStore()
    private val session = WatermarkSessionViewModel(
        waterMarkRepo = store.repository(),
        userConfigRepo = UserConfigRepository(createUserConfigDataStore(dir)),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private data class Decode(val path: String, val maxEdgePx: Int)

    private val decodes = CopyOnWriteArrayList<Decode>()

    /** Every photo decoded so far, by path. */
    private val photos = CopyOnWriteArrayList<Pair<String, ImageBitmap>>()
    private val decodeThreads = CopyOnWriteArrayList<String>()

    /** Paths whose decode is no longer held. */
    private val released = CopyOnWriteArrayList<String>()

    /** Paths whose decode waits until the latch opens. */
    private val held = java.util.concurrent.ConcurrentHashMap<String, CountDownLatch>()
    private val broken = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** While set, a font other than the default waits for it, cancelled or not. */
    private var fontGate: CompletableDeferred<Unit>? = null

    private inner class SystemFont : WatermarkFontAccess {
        override suspend fun listSystemFonts(): List<FontEntry> = emptyList()
        override suspend fun listImportedFonts(): List<FontEntry> = emptyList()
        override suspend fun resolve(ref: WatermarkFontRef): FontResolution {
            withContext(NonCancellable) { fontGate?.await() }
            return FontResolution.Success(FontFamily.Default, FontStyleCapability(setOf(TextTypeface.Normal)), "Default")
        }
        override fun recoverOrphans() = Unit
    }

    private lateinit var preview: DesktopEditorPreview

    @BeforeTest
    fun setUp() {
        PreviewSourceReuseProbe.enabled = true
        PreviewSourceReuseProbe.reset()
    }

    @AfterTest
    fun tearDown() {
        PreviewSourceReuseProbe.enabled = false
        held.values.forEach { it.countDown() }
        store.writesOpen.value = true
        runBlocking(Dispatchers.Main) { preview.close() }
        scope.cancel()
        dir.deleteRecursively()
    }

    private suspend fun eventually(what: String, condition: () -> Boolean) {
        runCatching { withTimeout(10_000) { while (!condition()) delay(2) } }
            .onFailure { throw AssertionError("timed out: $what (layers=${preview.layers?.path}, decodes=$decodes)", it) }
    }

    /** Runs [block] on the main thread, with the editor open on photos named [paths]. */
    private fun editor(vararg paths: String, block: suspend () -> Unit) = runBlocking(Dispatchers.Main) {
        preview = DesktopEditorPreview(session, SystemFont(), scope) { path, maxEdgePx ->
            decodes += Decode(path, maxEdgePx)
            decodeThreads += Thread.currentThread().name
            held[path]?.await(10, TimeUnit.SECONDS)
            released += path
            check(path !in broken) { "unreadable" }
            // As the decoder does with the 4000 x 3000 photos below.
            DesktopImageDecoder.sizeWithin(4000, 3000, maxEdgePx).let { ImageBitmap(it.width, it.height) }.also {
                Canvas(it).drawRect(0f, 0f, it.width.toFloat(), it.height.toFloat(), Paint().apply { color = colorOf(path) })
                photos += path to it.freezeForDraw()
            }
        }
        eventually("the initial config") { session.launchScreenUiStateFlow.value.waterMark.text == "EasyWatermark" }
        enter(*paths)
        block()
    }

    private suspend fun enter(vararg paths: String) = session.dispatchAndAwait(
        AppIntent.EnterEditor(paths.map { ImageInfo(MediaRef(it), width = 4000, height = 3000) }, waterMark = config),
    )

    private suspend fun settled() {
        eventually("the first preview") { preview.layers != null }
        eventually("the neighbours") { decodes.map { it.path }.toSet().size == session.launchScreenUiStateFlow.value.selectedImageList.size.coerceAtMost(3) }
        delay(50)
    }

    private fun colorOf(path: String) = Color(0xFF000000.toInt() or (path.hashCode() * 0x9E3779B1.toInt() ushr 8))

    private fun ImageBitmap.isOpen() = !asSkiaBitmap().isClosed
    private fun openPhotos() = photos.filter { it.second.isOpen() }

    private val overlay get() = assertNotNull(preview.layers).overlay
    private val config get() = session.launchScreenUiStateFlow.value.waterMark
    private fun composes() = PreviewSourceReuseProbe.snapshot().composes

    @Test
    fun firstPhoto_isDecodedOnce_offTheMainThread_andShownWithItsOverlay() = editor("/a", "/b", "/c") {
        settled()
        val layers = assertNotNull(preview.layers)
        assertEquals("/a", layers.path)
        assertEquals(720, layers.overlay.builtForWidth)
        assertEquals(1, composes(), "one cell, for the width the photo turned out to have")
        assertEquals(config, layers.overlay.renderedConfig)
        assertEquals(listOf("/a", "/b", "/c"), decodes.map { it.path }, "the photo on screen, then its neighbours")
        assertTrue(decodeThreads.none { "AWT" in it }, "$decodeThreads")
    }

    @Test
    fun thePaneSizeKnownBeforeTheImport_savesTheSecondDecode() = editor {
        preview.setPaneSize(IntSize(1700, 1200))
        enter("/a")
        settled()
        // Laid out: a few pixels off the estimate, and again on every recomposition.
        repeat(3) { preview.setPaneSize(IntSize(1704, 1196)) }
        delay(100)
        assertEquals(1, decodes.size, "$decodes")
        assertTrue(decodes.single().maxEdgePx > 720)
    }

    @Test
    fun switchToADecodedPhoto_isOnScreenWhenTheCallReturns() = editor("/a", "/b") {
        settled()
        preview.select(MediaRef("/b"))
        assertEquals("/b", preview.layers?.path)
        preview.select(MediaRef("/a"))
        assertEquals("/a", preview.layers?.path)
        assertEquals(2, decodes.size)
    }

    @Test
    fun switchToAnUndecodedPhoto_dropsTheOldLayersAtOnce() = editor("/a", "/b", "/c", "/d", "/e") {
        held["/e"] = CountDownLatch(1)
        settled()
        preview.select(MediaRef("/e"))
        assertNull(preview.layers, "the previous photo must not stay")
        assertEquals(OverlayPreviewChrome.WaitThumb, desktopPreviewChrome(preview.layers, MediaRef("/e")))
        held.getValue("/e").countDown()
        eventually("the new photo") { preview.layers?.path == "/e" }
        assertEquals(720, overlay.builtForWidth)
        assertEquals(OverlayPreviewChrome.LiveLayers, desktopPreviewChrome(preview.layers, MediaRef("/e")))
    }

    @Test
    fun photosAddedOrRemovedBesideTheOneOnScreen_areDecodedAhead() = editor("/a") {
        settled()
        enter("/a", "/b")
        eventually("the added photo") { decodes.any { it.path == "/b" } }
        enter("/a", "/b", "/c", "/d")
        eventually("one more") { decodes.any { it.path == "/c" } }
        delay(50)
        assertTrue(decodes.none { it.path == "/d" }, "$decodes")
        enter("/a", "/c", "/d")
        eventually("the one that moved up") { decodes.any { it.path == "/d" } }
        repeat(3) { preview.refresh() }
        delay(50)
        assertEquals(listOf("/a", "/b", "/c", "/d"), decodes.map { it.path }, "each once")
        assertEquals("/a", preview.layers?.path)
    }

    @Test
    fun warmUp_decodesOnePhotoAtATime_acrossSwitches_andAClickNeverWaitsForIt() =
        editor("/a", "/b", "/c", "/d", "/e", "/f", "/g", "/h") {
            eventually("the first preview") { preview.layers != null }
            eventually("the neighbours") { decodes.map { it.path }.containsAll(listOf("/b", "/c")) }
            held["/f"] = CountDownLatch(1)
            preview.select(MediaRef("/e"))
            eventually("the photo") { preview.layers?.path == "/e" }
            eventually("its first neighbour") { decodes.any { it.path == "/f" } }
            preview.select(MediaRef("/h"))
            eventually("a photo that is clicked meanwhile") { preview.layers?.path == "/h" }
            delay(50)
            assertTrue(decodes.none { it.path == "/g" }, "a second warm-up decode beside the first: $decodes")
            preview.select(MediaRef("/g"))
            eventually("the neighbour whose turn had not come") { preview.layers?.path == "/g" }
            assertTrue("/f" !in released, "and all that while the first one runs")
            held.getValue("/f").countDown()
            delay(100)
            assertEquals(1, decodes.count { it.path == "/f" })
            assertEquals("/g", preview.layers?.path)
        }

    @Test
    fun quickSwitches_showOnlyTheLastPhoto() = editor("/a", "/b", "/c", "/d", "/e", "/f", "/g", "/h") {
        val latch = CountDownLatch(1)
        listOf("/d", "/e", "/f", "/g", "/h").forEach { held[it] = latch }
        settled()
        val seen = CopyOnWriteArrayList<String?>()
        val watcher = scope.launch {
            while (true) {
                seen += preview.layers?.path
                delay(1)
            }
        }
        listOf("/d", "/e", "/f", "/g", "/h").forEach { preview.select(MediaRef(it)); delay(5) }
        latch.countDown()
        eventually("the last photo") { preview.layers?.path == "/h" }
        delay(100)
        watcher.cancel()
        assertEquals("/h", preview.layers?.path)
        assertEquals(setOf(null, "/h"), seen.toSet())
        // Those passed over were not decoded, except for the two that had begun.
        assertTrue(decodes.count { it.path in setOf("/d", "/e", "/f", "/g") } <= 4)
    }

    @Test
    fun awayAndBack_whileTheDecodeRuns_stillShowsThePhoto() = editor("/a", "/b", "/c", "/d", "/e") {
        held["/e"] = CountDownLatch(1)
        settled()
        preview.select(MediaRef("/e"))
        delay(30)
        preview.select(MediaRef("/a"))
        preview.select(MediaRef("/e"))
        held.getValue("/e").countDown()
        eventually("the photo") { preview.layers?.path == "/e" }
        assertEquals(1, decodes.count { it.path == "/e" })
    }

    @Test
    fun drawOnlyChange_isOnScreenWhenTheCallReturns_withoutAPaint() = editor("/a") {
        settled()
        val cell = overlay.cell
        val before = composes()
        preview.applyConfig(WatermarkConfigChange.AlphaPercent(50f))
        assertEquals(config.alpha, overlay.renderedConfig?.alpha)
        assertTrue(config.alpha in 1..200)
        assertSame(cell, overlay.cell, "opacity needs no new cell")
        delay(50)
        assertEquals(before, composes())
        assertEquals(1, decodes.size, "an edit never decodes")
    }

    @Test
    fun aStyleChange_isPaintedOnce_andKeepsTheLayersMeanwhile() = editor("/a") {
        settled()
        val before = composes()
        val old = preview.layers
        preview.applyConfig(WatermarkConfigChange.TextSize(31f))
        assertSame(old, preview.layers, "the live layers stay until the new cell is ready")
        eventually("the new size") { overlay.renderedConfig?.textSize == 31f }
        // The store's echo of the same edit is no change.
        session.flushConfig()
        delay(100)
        assertEquals(before + 1, composes())
        assertEquals(1, decodes.size)
        assertSame(old?.photo, preview.layers?.photo)
    }

    @Test
    fun editsOfDifferentKinds_doNotDropEachOther_evenWhileTheDiskIsSlow() = editor("/a") {
        settled()
        store.writesOpen.value = false
        preview.applyConfig(WatermarkConfigChange.TextSize(22f))
        preview.applyConfig(WatermarkConfigChange.Degree(45f))
        preview.applyConfig(WatermarkConfigChange.HorizontalGap(33))
        preview.applyConfig(WatermarkConfigChange.AlphaPercent(40f))
        eventually("all four") {
            overlay.renderedConfig?.let { it.textSize == 22f && it.degree == 45f && it.hGap == 33 && it.alpha == config.alpha && it.alpha < 200 } == true
        }
        store.writesOpen.value = true
    }

    @Test
    fun aRunOfTicks_endsOnTheLast_andDoesNotStopTheNeighbours() = editor("/a", "/b", "/c") {
        val latch = CountDownLatch(1)
        held["/b"] = latch
        eventually("the first preview") { preview.layers != null }
        eventually("the neighbour's decode") { decodes.any { it.path == "/b" } }
        for (tick in 1..30) {
            preview.applyConfig(WatermarkConfigChange.TextSize(14f + tick))
            delay(1)
        }
        latch.countDown()
        eventually("the last tick") { overlay.renderedConfig?.textSize == 44f }
        eventually("both neighbours") { decodes.any { it.path == "/c" } }
        delay(50)
        assertEquals(listOf("/a", "/b", "/c"), decodes.map { it.path })
    }

    @Test
    fun droppedWatermark_isStoredAndStaysPut_onTheSameLayers() = editor("/a") {
        settled()
        preview.applyConfig(WatermarkConfigChange.TileMode(WatermarkTileMode.CLAMP))
        eventually("the single watermark") { overlay.tileMode == WatermarkTileMode.CLAMP }
        val photo = preview.layers?.photo
        preview.commitOffset(MediaRef("/a"), 0.2f, 0.7f)
        assertEquals(0.2f to 0.7f, overlay.offsetX to overlay.offsetY)
        assertSame(photo, preview.layers?.photo)
        assertEquals(0.2f to 0.7f, session.launchScreenUiStateFlow.value.curImageInfo?.let { it.offsetX to it.offsetY })
        // A paint that was on its way with the old place must not move it back.
        preview.applyConfig(WatermarkConfigChange.TextSize(40f))
        preview.commitOffset(MediaRef("/a"), 0.4f, 0.6f)
        assertEquals(0.4f to 0.6f, overlay.offsetX to overlay.offsetY)
        eventually("the new size") { overlay.renderedConfig?.textSize == 40f }
        assertEquals(0.4f to 0.6f, overlay.offsetX to overlay.offsetY)
        preview.commitOffset(MediaRef("/other"), 0.9f, 0.9f)
        assertEquals(0.4f to 0.6f, overlay.offsetX to overlay.offsetY, "a drop on another photo is void")
    }

    @Test
    fun typedText_isPaintedButNotStored() = editor("/a") {
        settled()
        preview.textDraft = "draft"
        eventually("the draft") { overlay.renderedConfig?.text == "draft" }
        assertEquals("EasyWatermark", config.text)
        preview.textDraft = null
        assertEquals("EasyWatermark", overlay.renderedConfig?.text, "the stored text is still in memory")
    }

    @Test
    fun aPhotoThatCannotBeRead_showsNoLayers_andIsTriedAgain() = editor("/a", "/b", "/c", "/d", "/e") {
        broken += "/e"
        settled()
        preview.select(MediaRef("/e"))
        eventually("the attempt") { decodes.any { it.path == "/e" } }
        delay(100)
        assertNull(preview.layers)
        broken.clear()
        preview.refresh()
        eventually("the photo") { preview.layers?.path == "/e" }
    }

    @Test
    fun imageMode_decodesTheStickerOnce_andAMissingOneKeepsTheLayers() = editor("/a") {
        settled()
        val file = File(dir, "sticker.png").apply { writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(64, 64)) }
        val textLayers = preview.layers
        withContext(Dispatchers.Default) {
            session.applyConfigIf({ true }, WatermarkConfigChange.Icon(MediaRef(file.absolutePath)))
        }
        eventually("the sticker") { overlay.renderedConfig?.markMode == WatermarkMode.Image }
        assertNotSame(textLayers, preview.layers)
        preview.applyConfig(WatermarkConfigChange.TextSize(33f))
        eventually("the larger sticker") { overlay.renderedConfig?.textSize == 33f }
        assertEquals(1, PreviewSourceReuseProbe.snapshot().iconDecodes)
        val kept = preview.layers
        withContext(Dispatchers.Default) {
            session.applyConfigIf({ true }, WatermarkConfigChange.Icon(MediaRef(File(dir, "gone.png").absolutePath)))
        }
        delay(150)
        assertSame(kept, preview.layers)
    }

    @Test
    fun leavingTheEditor_dropsEverything() = editor("/a") {
        settled()
        session.onBackPressed()
        preview.refresh()
        assertNull(preview.layers)
        assertEquals(OverlayPreviewChrome.EditorEmpty, desktopPreviewChrome(preview.layers, null))
    }

    /** No open photo beyond the working set, and the one on screen among the open ones. */
    private suspend fun assertOnlyTheWorkingSetIsOpen(what: String) {
        eventually("$what: the preview") { preview.layers?.path == session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value }
        val edge = decodes.last().maxEdgePx
        val caps = PreviewWorkingSetBudget.caps(longEdgePx = edge, physicalMemoryBytes = 8L shl 30)
        var open = openPhotos()
        fun bytes() = open.sumOf { PreviewImageRepository.approxImageBitmapBytes(it.second) }
        // A photo that has just been decoded is open before the repository makes room for it.
        runCatching {
            withTimeout(5_000) {
                while (open.size > caps.sourceEntriesMax || bytes() > caps.sourceBytesMax) {
                    delay(5)
                    open = openPhotos()
                }
            }
        }
        assertTrue(open.size <= caps.sourceEntriesMax, "$what: ${open.size} of ${photos.size} photos open: ${open.map { it.first }}")
        assertTrue(bytes() <= caps.sourceBytesMax, "$what: ${bytes()} bytes")
        assertTrue(assertNotNull(preview.layers).photo.isOpen(), "$what: the photo on screen")
    }

    @Test
    fun browsing_keepsOnlyTheWorkingSetOpen() {
        val paths = Array(40) { "/$it" }
        editor(*paths) {
            val shownWhileClosed = CopyOnWriteArrayList<String>()
            val watcher = scope.launch {
                while (true) {
                    preview.layers?.let { if (!it.photo.isOpen()) shownWhileClosed += it.path }
                    delay(1)
                }
            }
            settled()
            for (path in paths) {
                preview.select(MediaRef(path))
                assertOnlyTheWorkingSetIsOpen(path)
            }
            assertTrue(photos.size >= 40)
            for (path in paths) {
                preview.select(MediaRef(path))
                delay(3)
            }
            assertOnlyTheWorkingSetIsOpen("quick switches")
            // The photo on screen outlives its place in the working set, which now holds another size.
            preview.setPaneSize(IntSize(1700, 1200))
            assertOnlyTheWorkingSetIsOpen("another size")
            for (path in paths.takeLast(12).reversed()) {
                preview.applyConfig(WatermarkConfigChange.TextSize(20f + path.length))
                preview.select(MediaRef(path))
                preview.applyConfig(WatermarkConfigChange.Degree(path.length * 7f))
                delay(20)
            }
            assertOnlyTheWorkingSetIsOpen("edits between the switches")
            val gone = assertNotNull(preview.layers).path
            enter(*paths.filter { it != gone }.toTypedArray())
            preview.refresh()
            assertOnlyTheWorkingSetIsOpen("removal of the photo on screen")
            watcher.cancel()
            assertEquals(emptyList(), shownWhileClosed.toList())
            preview.close()
            eventually("every photo closed: ${openPhotos().map { it.first }}") { openPhotos().isEmpty() }
        }
    }

    @Test
    fun aPhotoOnScreen_staysOpenAfterItLeftTheWorkingSet() = editor {
        preview.setPaneSize(IntSize(2500, 1800))
        enter("/a", "/b", "/c")
        settled()
        held["/a"] = CountDownLatch(1)
        preview.setPaneSize(IntSize(1200, 800))
        // The working set of this size has no room for a photo as large as the one on screen.
        preview.setPaneSize(IntSize(300, 200))
        delay(50)
        assertEquals(listOf("/a"), openPhotos().map { it.first })
        val old = assertNotNull(preview.layers).photo
        assertTrue(old.isOpen())
        held.getValue("/a").countDown()
        eventually("the smaller photo") { preview.layers?.photo !== old }
        assertTrue(assertNotNull(preview.layers).photo.isOpen())
        assertFalse(old.isOpen())
    }

    @Test
    fun aPhotoInARunningPaint_staysOpenUntilThePaintEnds() = editor("/a") {
        settled()
        val gate = CompletableDeferred<Unit>().also { fontGate = it }
        preview.applyConfig(WatermarkConfigChange.FontSelection(WatermarkFontRef.System("test", "serif"), setOf(TextTypeface.Normal)))
        // The paint has the photo from memory by now, and waits for the font.
        delay(100)
        preview.close()
        delay(50)
        assertEquals(listOf("/a"), openPhotos().map { it.first })
        gate.complete(Unit)
        eventually("the end of the paint") { openPhotos().isEmpty() }
    }

    @Test
    fun photosDecodedForNobody_areClosed() = editor("/a", "/b", "/c", "/d", "/e") {
        settled()
        held["/e"] = CountDownLatch(1)
        preview.select(MediaRef("/e"))
        eventually("the decode") { decodes.any { it.path == "/e" } }
        preview.close()
        assertEquals(emptyList(), openPhotos().map { it.first }, "closed with the preview")
        held.getValue("/e").countDown()
        eventually("the late one") { photos.any { it.first == "/e" } && openPhotos().isEmpty() }
    }

    @Test
    fun aPhotoWhoseWindowEndsDuringTheDecode_isClosed() = editor("/a", "/b", "/c", "/d", "/e") {
        settled()
        held["/e"] = CountDownLatch(1)
        preview.select(MediaRef("/e"))
        eventually("the decode") { decodes.any { it.path == "/e" } }
        preview.close()
        scope.cancel()
        held.getValue("/e").countDown()
        eventually("the late one") { photos.any { it.first == "/e" } && openPhotos().isEmpty() }
    }

    /** The composition of the editor's stage, one frame per [ImageComposeScene.render]. */
    @OptIn(ExperimentalComposeUiApi::class)
    private suspend fun onScreen(block: suspend (ImageComposeScene) -> Unit) {
        val scene = ImageComposeScene(400, 400, coroutineContext = Dispatchers.Main) {
            val layers = preview.layersOnScreen()
            CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction(layers?.path.orEmpty(), config, {}, {})) {
                LiveOverlayPreview(
                    chrome = if (layers == null) OverlayPreviewChrome.WaitEmpty else OverlayPreviewChrome.LiveLayers,
                    photo = layers?.photo,
                    overlay = layers?.overlay,
                    waitThumb = null,
                    modifier = Modifier.fillMaxSize(),
                    onOffsetCommit = { _, _ -> },
                    renderGestureCellRaster = { preview.gestureCell(it) },
                )
            }
        }
        try {
            block(scene)
        } finally {
            scene.close()
        }
    }

    private var frame = 0L

    private fun ImageComposeScene.colors(): Set<Int> {
        frame += 16_000_000
        val image = render(frame)
        val bitmap = Bitmap.makeFromImage(image)
        return buildSet { for (y in 0 until 400 step 3) for (x in 0 until 400 step 3) add(bitmap.getColor(x, y)) }
    }

    private suspend fun ImageComposeScene.assertShows(path: String) {
        var seen = emptySet<Int>()
        eventually("$path on screen") { colors().also { seen = it }.contains(colorOf(path).toArgb()) }
        assertEquals(emptyList(), decodes.map { it.path }.distinct().filter { it != path && colorOf(it).toArgb() in seen })
    }

    @Test
    fun thePhotoOfTheLastFrame_staysOpenUntilTheNextOne() = editor(*Array(20) { "/$it" }) {
        settled()
        onScreen { scene ->
            scene.assertShows("/0")
            val first = photos.first { it.first == "/0" }.second
            // No frame is drawn meanwhile: the composition still holds the first photo.
            for (i in 1..12) {
                preview.select(MediaRef("/$i"))
                eventually("/$i") { preview.layers?.path == "/$i" }
            }
            eventually("the photos in between") { openPhotos().size <= 7 }
            assertFalse("/3" in openPhotos().map { it.first }, "the first photo would have left as well")
            assertTrue(first.isOpen())
            scene.assertShows("/12")
            assertFalse(first.isOpen())
        }
    }

    /** The preview's wheel handler keeps the photo that it was started with. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun drawingAndZooming_neverTouchAClosedPhoto() = editor(*Array(20) { "/$it" }) {
        settled()
        onScreen { scene ->
            scene.assertShows("/0")
            for (i in listOf(1, 2, 3, 4, 5, 9, 10, 14, 15, 16, 19, 18, 0, 1)) {
                preview.select(MediaRef("/$i"))
                scene.colors()
                scene.assertShows("/$i")
                scene.sendPointerEvent(PointerEventType.Move, Offset(200f, 220f))
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(200f, 220f), scrollDelta = Offset(0f, if (i % 2 == 0) -2f else 1f))
                scene.assertShows("/$i")
                assertTrue(assertNotNull(preview.layers).photo.isOpen())
            }
            assertFalse(photos.first().second.isOpen())
            preview.close()
            assertTrue(photos.last { it.first == "/1" }.second.isOpen(), "what the last frame shows")
            scene.colors()
            eventually("no photo") { openPhotos().isEmpty() }
        }
    }

    /** What closing relies on in Skiko: a recorded frame keeps the pixels, and the size stays known. */
    @Test
    fun aRecordedFrame_outlivesItsPhoto() = editor("/a") {
        settled()
        val photo = photos.single().second
        val picture = PictureRecorder().run {
            beginRecording(Rect.makeWH(20f, 20f)).asComposeCanvas().drawImage(photo, Offset.Zero, Paint())
            finishRecordingAsPicture()
        }
        preview.close()
        assertFalse(photo.isOpen())
        // Would take the freed block if the frame did not keep it.
        repeat(8) { ImageBitmap(photo.width, photo.height) }
        val drawn = Bitmap().apply { allocN32Pixels(20, 20) }
        org.jetbrains.skia.Canvas(drawn).drawPicture(picture)
        assertEquals(colorOf("/a").toArgb(), drawn.getColor(10, 10))
        assertEquals(720 to 540, photo.width to photo.height)
    }
}
