package me.rosuh.easywatermark.session

import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.font.DesktopWatermarkFontAccess
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.render.DesktopWatermarkComposer
import java.io.File
import javax.imageio.ImageIO
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A3 **code-contract** tests for production seams (not OS Finder DnD):
 * - [DesktopSessionImport.commitImport] — selection without export (Open / Add more / Drop *handler* target)
 * - [DesktopSaveAsDestination.renderAndSaveExact] — Save As exact write
 * - [WatermarkSessionViewModel.exportAndAwait] — batch order + result writeback
 * - [desktopWindow_productionWiringGuard] — static fail-closed wiring of DesktopWindow callers
 *
 * OS multi-file Drop into the Compose window is a **manual/runtime gate**, not covered here.
 * Collision unique-naming remains owned by Port/SaveDecision tests (A2).
 */
class DesktopImportExportSemanticsTest {

    private class CountingExportPort : ExportPipelinePort {
        val calls = AtomicInteger(0)
        override suspend fun exportOne(
            imageInfo: ImageInfo,
            config: WaterMark,
            prefs: UserPreferences,
        ): ExportOutcome {
            calls.incrementAndGet()
            return ExportOutcome.failure(
                ExportFailure.Render(message = "import must not export"),
            )
        }
    }

    /** Records call order (uri + offset) and writes synthetic success without real render. */
    private class RecordingExportPort : ExportPipelinePort {
        data class Call(val uri: MediaRef, val offsetX: Float, val offsetY: Float)
        val received = CopyOnWriteArrayList<Call>()
        override suspend fun exportOne(
            imageInfo: ImageInfo,
            config: WaterMark,
            prefs: UserPreferences,
        ): ExportOutcome {
            received.add(Call(imageInfo.uri, imageInfo.offsetX, imageInfo.offsetY))
            val out = MediaRef("file://export/${received.size}/${imageInfo.uri.value}")
            imageInfo.width = 10
            imageInfo.height = 10
            return ExportOutcome.success(
                me.rosuh.easywatermark.data.model.ExportedMedia(
                    ref = out,
                    width = 10,
                    height = 10,
                    format = me.rosuh.easywatermark.data.model.ImageFormat.PNG,
                    byteCount = 1L,
                ),
            )
        }
    }

    private fun tempDir(name: String): File =
        File("build/desktop-a3-semantics-$name-${System.nanoTime()}").apply {
            deleteRecursively()
            mkdirs()
        }

    private fun pngFile(dir: File, name: String, w: Int = 32, h: Int = 24): File {
        val f = File(dir, name)
        f.writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(width = w, height = h))
        return f
    }

    private fun newSession(
        dir: File,
        port: ExportPipelinePort = CountingExportPort(),
    ): Pair<WatermarkSessionViewModel, ExportPipelinePort> {
        val waterRepo = WaterMarkRepository(
            dataStore = createWaterMarkDataStore(File(dir, "wm-store")),
            defaultTextProvider = { "EasyWatermark" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val userRepo = UserConfigRepository(createUserConfigDataStore(File(dir, "user-store")))
        val session = WatermarkSessionViewModel(
            waterMarkRepo = waterRepo,
            userConfigRepo = userRepo,
            exportPipeline = port,
        )
        return session to port
    }

    @Test
    fun commitImport_updatesSessionSelection_withoutCallingExportPort() = runBlocking {
        val dir = tempDir("import-no-export")
        val (session, port) = newSession(dir)
        val a = pngFile(dir, "a.png")
        val b = pngFile(dir, "b.png")
        val selected = DesktopSessionImport.commitImport(
            session = session,
            files = listOf(a, b),
            existingSelection = emptyList(),
            append = false,
            waterMark = WaterMark.default,
        )
        assertEquals(2, selected.size)
        val launch = session.launchScreenUiStateFlow.value
        assertEquals(2, launch.selectedImageList.size)
        assertEquals(a.absolutePath, launch.selectedImageList[0].uri.value)
        assertEquals(b.absolutePath, launch.selectedImageList[1].uri.value)
        assertEquals(a.absolutePath, launch.curImageInfo?.uri?.value)
        assertEquals(0, (port as CountingExportPort).calls.get())
        assertFalse(session.exportJobState.value.isSaving)
        assertEquals(0, session.exportJobState.value.totalCount)
        // Import must not create stable export filenames under the workspace dir.
        assertTrue(dir.walkTopDown().none { it.isFile && it.name.startsWith("watermarked") })
    }

    @Test
    fun commitImport_append_mergesWithoutExport() = runBlocking {
        val dir = tempDir("import-append")
        val (session, port) = newSession(dir)
        val a = pngFile(dir, "a.png")
        val b = pngFile(dir, "b.png")
        val c = pngFile(dir, "c.png")
        DesktopSessionImport.commitImport(
            session, listOf(a, b), emptyList(), append = false, WaterMark.default,
        )
        val prior = session.launchScreenUiStateFlow.value.selectedImageList
        DesktopSessionImport.commitImport(
            session, listOf(b, c), prior, append = true, WaterMark.default,
        )
        val paths = session.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value }
        assertEquals(listOf(a.absolutePath, b.absolutePath, c.absolutePath), paths)
        assertEquals(0, (port as CountingExportPort).calls.get())
        assertFalse(session.exportJobState.value.isSaving)
        assertEquals(0, session.exportJobState.value.totalCount)
        assertTrue(dir.walkTopDown().none { it.isFile && it.name.startsWith("watermarked") })
    }

    @Test
    fun saveAs_missingSelectedFont_failsBeforeExactWrite() = runBlocking {
        val dir = tempDir("save-as-missing-font")
        val chosen = File(dir, "chosen.png")
        val config = WaterMark.default.copy(
            text = "CUSTOM FONT",
            fontRef = WatermarkFontRef.Imported(sha256 = "0".repeat(64)),
        )
        val failure = assertFailsWith<IllegalArgumentException> {
            DesktopSaveAsDestination.renderAndSaveExact(
                imageBytes = DesktopWatermarkComposer.sampleBackgroundPng(40, 30),
                request = me.rosuh.easywatermark.render.DesktopRenderRequest(
                    config = config,
                    prefs = UserPreferences.DEFAULT,
                    offsetX = 0.5f,
                    offsetY = 0.5f,
                ),
                userChosen = chosen,
                fontAccess = DesktopWatermarkFontAccess(root = File(dir, "fonts")),
            )
        }
        assertTrue(failure.message?.contains("Imported font is missing") == true, failure.message)
        assertFalse(chosen.exists(), "Save As must not publish a default-font image")
        val existing = File(dir, "existing.png")
        val prior = byteArrayOf(0x11, 0x22, 0x33)
        existing.writeBytes(prior)
        assertFailsWith<IllegalArgumentException> {
            DesktopSaveAsDestination.renderAndSaveExact(
                imageBytes = DesktopWatermarkComposer.sampleBackgroundPng(40, 30),
                request = me.rosuh.easywatermark.render.DesktopRenderRequest(
                    config = config, prefs = UserPreferences.DEFAULT, offsetX = 0.5f, offsetY = 0.5f,
                ),
                userChosen = existing,
                fontAccess = DesktopWatermarkFontAccess(root = File(dir, "fonts")),
            )
        }
        assertContentEquals(prior, existing.readBytes(), "Missing font must not overwrite a chosen file")
    }

    @Test
    fun saveAs_selectedSystemFont_matchesBatchPixels_andDiffersFromDefault() = runBlocking {
        val dir = tempDir("save-as-selected-font")
        val access = DesktopWatermarkFontAccess(root = File(dir, "fonts"))
        val candidate = access.listSystemFonts().firstOrNull {
            val name = it.displayName.lowercase()
            listOf("times", "courier", "serif", "georgia", "menlo", "monaco").any(name::contains)
        } ?: error("No distinct system-font candidate available for Desktop render test")
        val sourceBytes = DesktopWatermarkComposer.sampleBackgroundPng(640, 480)
        val source = File(dir, "source.png").apply { writeBytes(sourceBytes) }
        val prefs = UserPreferences.DEFAULT.copy(outputFormat = ImageFormat.PNG)
        val defaultConfig = WaterMark.default.copy(text = "MWmW 012345 font", fontRef = WatermarkFontRef.Default)
        val selectedConfig = defaultConfig.copy(fontRef = candidate.ref)
        fun request(config: WaterMark) = me.rosuh.easywatermark.render.DesktopRenderRequest(
            config = config,
            prefs = prefs,
            offsetX = 0.5f,
            offsetY = 0.5f,
        )
        val defaultOutput = File(dir, "default.png")
        val selectedOutput = File(dir, "selected.png")
        DesktopSaveAsDestination.renderAndSaveExact(sourceBytes, request(defaultConfig), defaultOutput, access)
        DesktopSaveAsDestination.renderAndSaveExact(sourceBytes, request(selectedConfig), selectedOutput, access)
        val batch = DesktopExportPipelinePort(outputDirProvider = { File(dir, "batch") }, fontAccess = access)
        val batchSuccess = assertIs<ExportOutcome.Success>(
            batch.exportOne(ImageInfo(MediaRef(source.absolutePath)), selectedConfig, prefs),
        )
        fun decodedPixels(file: File): IntArray {
            val image = ImageIO.read(file) ?: error("Could not decode ${file.path}")
            return image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
        }
        val defaultPixels = decodedPixels(defaultOutput)
        val selectedPixels = decodedPixels(selectedOutput)
        val batchPixels = decodedPixels(File(batchSuccess.media.ref.value))
        assertFalse(defaultPixels.contentEquals(selectedPixels), "Selected font must change actual Save As pixels")
        assertContentEquals(selectedPixels, batchPixels, "Save As and Session batch must render the same selected font")
    }

    @Test
    fun saveAs_productionSeam_writesExactUserPath_notUniqueSibling() = runBlocking {
        val dir = tempDir("save-as-exact")
        File(dir, "watermarked.jpg").writeBytes(byteArrayOf(0x11, 0x22, 0x33))
        val chosen = File(dir, "user-chosen-name.jpg")
        val saved = DesktopSaveAsDestination.renderAndSaveExact(
            imageBytes = DesktopWatermarkComposer.sampleBackgroundPng(40, 30),
            request = me.rosuh.easywatermark.render.DesktopRenderRequest(
                config = WaterMark.default.copy(text = "SAVEAS"),
                prefs = UserPreferences.DEFAULT,
                offsetX = 0.5f,
                offsetY = 0.5f,
            ),
            userChosen = chosen,
        )
        assertEquals(chosen.absolutePath, saved.output.value)
        assertTrue(chosen.isFile && chosen.length() > 3)
        assertFalse(File(dir, "watermarked_1.jpg").exists(), "Save As must not unique-rename")
        assertContentEquals(byteArrayOf(0x11, 0x22, 0x33), File(dir, "watermarked.jpg").readBytes())
    }

    /**
     * Fail-closed **source wiring guard** (not an OS-window E2E): Preview/Save As must freeze
     * **same-item** path+offset via [freezeCurrentItemInput], and must not pair `lastImage.bytes`
     * with a separately resolved Session offset when a Session item exists.
     */
    @Test
    fun desktopWindow_productionWiringGuard_freezesSameItemSourceAndOffset() {
        val relative = "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt"
        val cwd = File(System.getProperty("user.dir")!!)
        val candidates = listOf(
            File(cwd, relative),
            File(cwd.parentFile, relative),
            File(cwd, "../$relative"),
        )
        val window = candidates.firstOrNull { it.isFile }
            ?: error("DesktopWindow.kt not found from user.dir=$cwd")
        val text = window.readText()

        assertTrue(
            "fun freezeCurrentItemInput" in text || "freezeCurrentItemInput():" in text,
            "must define freezeCurrentItemInput for same-item path+offset",
        )
        assertTrue(
            "FrozenItemInput" in text && "sourcePath" in text,
            "must freeze sourcePath with offsets together",
        )
        assertTrue("sourcePath" in text, "FrozenItemInput must carry sourcePath")

        // Save As body
        val saveStart = text.indexOf("fun saveAsExactPath")
        assertTrue(saveStart >= 0)
        // DesktopWindow uses multi-line `Window(\n onCloseRequest = …)`; do not require
        // a single-line `Window(onCloseRequest` match (that ballooned saveBody and false-failed).
        val saveEndCandidates = listOf(
            text.indexOf("\n    fun closeDesktopWindow", saveStart),
            text.indexOf("Window(\n", saveStart),
            text.indexOf("Window(onCloseRequest", saveStart),
        ).filter { it > saveStart }
        val saveEnd = saveEndCandidates.minOrNull() ?: -1
        val saveBody = text.substring(saveStart, if (saveEnd > saveStart) saveEnd else text.length)
        assertTrue("DesktopSaveAsDestination.renderAndSaveExact" in saveBody)
        assertTrue("DesktopRenderRequest" in saveBody)
        assertTrue("freezeCurrentItemInput" in saveBody, "Save As must freeze same-item input before IO")
        assertTrue("frozen.sourcePath" in saveBody, "Save As must read frozen path, not re-resolve curImageInfo")
        assertTrue("frozen.offsetX" in saveBody && "frozen.offsetY" in saveBody)
        // Fail-closed ordering: full DesktopRenderRequest (config+prefs+offset) before withContext(IO).
        val reqIdx = saveBody.indexOf("DesktopRenderRequest(")
        val ioIdx = saveBody.indexOf("withContext(Dispatchers.IO)")
        assertTrue(reqIdx >= 0, "Save As must construct DesktopRenderRequest")
        assertTrue(ioIdx >= 0, "Save As must use withContext(Dispatchers.IO) for file work")
        assertTrue(
            reqIdx < ioIdx,
            "Save As must build DesktopRenderRequest before withContext(Dispatchers.IO) " +
                "(reqIdx=$reqIdx ioIdx=$ioIdx) — config/prefs/offset are a pre-IO snapshot",
        )
        val wmFirstIdx = saveBody.indexOf("waterMark.first()")
        val prefsFirstIdx = saveBody.indexOf("userPreferences.first()")
        assertTrue(wmFirstIdx >= 0 && wmFirstIdx < ioIdx, "config first() must be before IO")
        assertTrue(prefsFirstIdx >= 0 && prefsFirstIdx < ioIdx, "prefs first() must be before IO")
        // Host must not retain a full-resolution LastImage.bytes mirror.
        assertFalse("LastImage" in text, "host LastImage byte mirror must be removed")
        assertFalse("lastImage" in text, "host lastImage state must be removed")
        assertFalse(
            Regex("""lastImage\?\.bytes[\s\S]{0,400}curImageInfo""").containsMatchIn(saveBody),
            "Save As must not pair lastImage.bytes with a re-resolved curImageInfo",
        )
        assertFalse("resolveUniqueOutputFile" in saveBody)
        assertFalse("runSaveFlow" in saveBody)
        // Save As reads frozen Session path (or fixture), never a host byte mirror.
        assertTrue(
            "frozen.sourcePath" in saveBody && "file.readBytes()" in saveBody,
            "Save As must read bytes from frozen Session source path",
        )

        // Light preview freezes same-item path+offset via refreshPreviewLight + DesktopPreviewRaster
        // (H0.1); must not route preview through full runSaveFlow.
        val previewStart = text.indexOf("suspend fun refreshPreviewLight")
        assertTrue(previewStart >= 0, "preview must use refreshPreviewLight (not full runSaveFlow)")
        val previewEndMarker = text.indexOf("\n    // Config / import", previewStart)
        val previewEnd = if (previewEndMarker > previewStart) {
            previewEndMarker
        } else {
            text.indexOf("LaunchedEffect(previewGeneration)", previewStart)
        }
        val previewBody = text.substring(previewStart, if (previewEnd > previewStart) previewEnd else text.length)
        assertTrue("freezeCurrentItemInput" in previewBody)
        assertTrue("frozen.sourcePath" in previewBody)
        assertTrue("frozen.offsetX" in previewBody)
        assertTrue(
            "DesktopPreviewRaster" in previewBody,
            "light preview must paint via DesktopPreviewRaster",
        )
        assertFalse(
            "runSaveFlow" in previewBody,
            "preview must not call runSaveFlow (full save spine is export/Save As only)",
        )
        // Filmstrip selection must await Session SelectCurrent before preview generation bump.
        val selectStart = text.indexOf("onImageSelected = { info ->")
        assertTrue(selectStart >= 0, "must define onImageSelected")
        val selectEnd = text.indexOf("onConfigChange", selectStart)
        val selectBody = text.substring(selectStart, if (selectEnd > selectStart) selectEnd else text.length)
        assertTrue(
            "dispatchAndAwait" in selectBody && "SelectCurrent" in selectBody,
            "onImageSelected must await AppIntent.SelectCurrent before preview freeze",
        )
        val awaitIdx = selectBody.indexOf("dispatchAndAwait")
        val previewBumpIdx = selectBody.indexOf("previewGeneration++")
        assertTrue(awaitIdx >= 0 && previewBumpIdx > awaitIdx,
            "SelectCurrent must complete before previewGeneration++ (awaitIdx=$awaitIdx bump=$previewBumpIdx)")
        assertFalse(
            Regex("""current\.bytes[\s\S]{0,300}currentItemOffsetSnapshot""").containsMatchIn(previewBody),
            "Preview must not use lastImage bytes with a separate offset snapshot helper",
        )
        assertFalse("currentItemOffsetSnapshot" in text, "offset-only helper must be removed")

        // onDrop body — import-only
        val dropStart = text.indexOf("override fun onDrop")
        assertTrue(dropStart >= 0)
        val dropEnd = text.indexOf("fun saveAsExactPath", dropStart)
        val dropBody = text.substring(dropStart, if (dropEnd > dropStart) dropEnd else text.length)
        assertTrue("importBatchLatest" in dropBody || "openImageFilesBatch" in dropBody)
        assertFalse("exportAndAwait" in dropBody)

        assertTrue("DesktopSessionImport.commitImport" in text)
        val reveal = text.substringAfter("val revealExportFolder: () -> Unit = {").substringBefore("val exportBinding")
        assertTrue("exportedFile?.parentFile" in reveal, "reveal opens the folder of the run on show, not of an earlier export or Save As")
        val export = text.substringAfter("val runBatchExport: () -> Unit = {").substringBefore("val revealExportFolder")
        assertTrue(export.indexOf("exportedFile = null") in 0 until export.indexOf("scope.launch"), "a new run forgets the last output")
        assertTrue("exportedFile = lastExportedFile(exportItems)" in export)
        assertTrue(Regex("""EditorExportAction\(\s*exportedFile != null,""").containsMatchIn(text), "offered only for an output of the run")
        assertTrue("desktop_ready_status" in text)
        assertTrue("desktop_drop_busy" in text)
        assertTrue("desktop_importing" in text)
        assertTrue(
            text.contains("offsetX = 0.5f") && text.contains("offsetY = 0.5f"),
            "no-session fixture path must pass explicit center offsets",
        )
    }

    @Test
    fun exportAndAwait_preservesOrder_andWritesResultsOnSessionItems() = runBlocking {
        val dir = tempDir("session-batch")
        val port = RecordingExportPort()
        val (session, _) = newSession(dir, port)
        val i1 = ImageInfo(MediaRef("/virtual/a.png"))
        val i2 = ImageInfo(MediaRef("/virtual/b.png"))
        val batch = listOf(i1, i2)
        session.dispatchAndAwait(AppIntent.EnterEditor(selected = batch))
        val selected = session.launchScreenUiStateFlow.value.selectedImageList
        assertEquals(2, selected.size)
        session.exportAndAwait(selected)
        assertEquals(
            listOf(selected[0].uri, selected[1].uri),
            port.received.map { it.uri },
            "export port must see Session batch order",
        )
        assertTrue(selected[0].jobState is JobState.Success)
        assertTrue(selected[1].jobState is JobState.Success)
        assertEquals(
            "file://export/1/${selected[0].uri.value}",
            (selected[0].result?.data as MediaRef).value,
        )
        assertEquals(
            "file://export/2/${selected[1].uri.value}",
            (selected[1].result?.data as MediaRef).value,
        )
        val job = session.exportJobState.value
        assertTrue(job.isFinished)
        assertFalse(job.isSaving)
        assertEquals(2, job.totalCount)
        assertEquals(2, job.completedCount)
    }

    /**
     * 7-R item 1: export two photos, then remove one (the Desktop filmstrip's Remove / Delete path)
     * or add one. The changed batch starts with no export status, as on Android and iOS, so the next
     * export writes the kept photo again instead of skipping it as already done.
     */
    @Test
    fun publishBatch_afterFinishedExport_resetsStatus_soTheNextExportWritesAgain() = runBlocking {
        val dir = tempDir("batch-change-after-export")
        val port = RecordingExportPort()
        val (session, _) = newSession(dir, port)
        val a = ImageInfo(MediaRef("/virtual/a.png"))
        val b = ImageInfo(MediaRef("/virtual/b.png"))
        DesktopSessionImport.publishBatch(session, listOf(a, b), WaterMark.default)
        session.exportAndAwait(session.launchScreenUiStateFlow.value.selectedImageList)
        assertEquals(2, port.received.size)
        assertTrue(session.exportJobState.value.isFinished)

        // Remove a: the same object b goes back in, b becomes current.
        DesktopSessionImport.publishBatch(session, listOf(b), WaterMark.default, focus = b.uri)
        val rest = session.launchScreenUiStateFlow.value.selectedImageList
        assertEquals(listOf(b.uri), rest.map { it.uri })
        assertEquals(b.uri, session.launchScreenUiStateFlow.value.curImageInfo?.uri)
        assertIs<JobState.Ready>(rest.single().jobState)
        assertFalse(session.exportJobState.value.isFinished)
        session.exportAndAwait(rest)
        assertEquals(3, port.received.size, "the kept photo is written again")
        assertEquals(b.uri, port.received.last().uri)

        // Add more after that export: the kept photo is not skipped either.
        val c = pngFile(dir, "c.png")
        DesktopSessionImport.commitImport(
            session, listOf(c), session.launchScreenUiStateFlow.value.selectedImageList, append = true, WaterMark.default,
        )
        val grown = session.launchScreenUiStateFlow.value.selectedImageList
        assertTrue(grown.all { it.jobState is JobState.Ready })
        session.exportAndAwait(grown)
        assertEquals(5, port.received.size)
    }

    /**
     * Batch export must deliver each item's own offset in order — one item cannot leak its offset
     * to the next. Does not re-own the Spine paint matrix (still Port adapter-level).
     */
    @Test
    fun exportAndAwait_isolatesPerItemOffset_inCallOrder() = runBlocking {
        val dir = tempDir("session-batch-offset")
        val port = RecordingExportPort()
        val (session, _) = newSession(dir, port)
        val i1 = ImageInfo(MediaRef("/virtual/a.png"), offsetX = 0.17f, offsetY = 0.83f)
        val i2 = ImageInfo(MediaRef("/virtual/b.png"), offsetX = 0.83f, offsetY = 0.17f)
        session.dispatchAndAwait(AppIntent.EnterEditor(selected = listOf(i1, i2)))
        val selected = session.launchScreenUiStateFlow.value.selectedImageList
        assertEquals(2, selected.size)
        session.exportAndAwait(selected)
        assertEquals(2, port.received.size)
        assertEquals(selected[0].uri, port.received[0].uri)
        assertEquals(0.17f, port.received[0].offsetX)
        assertEquals(0.83f, port.received[0].offsetY)
        assertEquals(selected[1].uri, port.received[1].uri)
        assertEquals(0.83f, port.received[1].offsetX)
        assertEquals(0.17f, port.received[1].offsetY)
    }
}
