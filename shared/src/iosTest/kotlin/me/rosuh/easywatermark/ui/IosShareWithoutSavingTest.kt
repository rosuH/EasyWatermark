@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
)

package me.rosuh.easywatermark.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.IosUserConfigBridge
import me.rosuh.easywatermark.data.repo.IosWatermarkConfigBridge
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.render.IosByteArrayInterop
import me.rosuh.easywatermark.render.IosWatermarkRenderer
import me.rosuh.easywatermark.session.ExportFailure
import me.rosuh.easywatermark.session.ExportJobState
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.ExportTarget
import me.rosuh.easywatermark.session.IosAppServices
import me.rosuh.easywatermark.session.IosPickGenerationGate
import me.rosuh.easywatermark.session.IosShareExportFiles
import me.rosuh.easywatermark.session.IosShareExportRouting
import me.rosuh.easywatermark.session.IosSourceStager
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * ADR-0050 iOS share without saving: a share run never reaches Photos, hands every rendered file to
 * one activity sheet, and its files are removed when the sheet completes (also after a part
 * failure); Save to gallery after a share run renders again for Photos.
 */
class IosShareWithoutSavingTest {

    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fm = NSFileManager.defaultManager

    @BeforeTest
    fun installMain() {
        Dispatchers.setMain(mainDispatcher)
        IosShareExportRouting.target = ExportTarget.Gallery
    }

    @AfterTest
    fun reset() {
        Dispatchers.resetMain()
        IosShareExportRouting.target = ExportTarget.Gallery
    }

    // ─── Coordinator ─────────────────────────────────────────────────────────

    private val dir = NSTemporaryDirectory().trimEnd('/') + "/ewm_share_coord_" + NSUUID().UUIDString + "/"

    @AfterTest
    fun removeDir() {
        fm.removeItemAtPath(dir, null)
    }

    private fun write(path: String) {
        assertTrue(IosByteArrayInterop.toNSData(byteArrayOf(9, 9, 9)).writeToFile(path, atomically = true))
    }

    private fun rendered(path: String) = ImageInfo(MediaRef("src-$path")).apply {
        val r = Result.success<Any?>(data = MediaRef(path))
        result = r
        jobState = JobState.Success(r)
    }

    private fun finished(ok: Int, failed: Int, total: Int) = ExportJobState(
        isSaving = false,
        isFinished = true,
        completedCount = ok,
        totalCount = total,
        successCount = ok,
        failureCount = failed,
        processedCount = ok + failed,
    )

    private class Sheet {
        val shown = mutableListOf<List<String>>()
        val completions = mutableListOf<() -> Unit>()
        fun present(paths: List<String>, onComplete: () -> Unit) {
            shown += paths
            completions += onComplete
        }
    }

    @Test
    fun share_handsEveryOutputToOneSheet_andCompletionDeletesShareFilesOnly() {
        val files = IosShareExportFiles(dir)
        val sheet = Sheet()
        val coordinator = IosShareWithoutSaving(files, setTarget = {}, present = sheet::present)
        val a = files.newPath("jpg").also(::write)
        val b = files.newPath("jpg").also(::write)
        val galleryTemp = NSTemporaryDirectory() + "ewm_out_" + NSUUID().UUIDString + ".jpg"
        write(galleryTemp)
        try {
            val images = listOf(rendered(a), ImageInfo(MediaRef("never-rendered")), rendered(b), rendered(galleryTemp))
            assertTrue(coordinator.share(images))
            assertEquals(listOf(listOf(a, b, galleryTemp)), sheet.shown, "one sheet, every output, batch order")
            assertTrue(fm.fileExistsAtPath(a), "files stay while the sheet is open")
            sheet.completions.single().invoke()
            assertFalse(fm.fileExistsAtPath(a) || fm.fileExistsAtPath(b), "share files go on completion")
            assertTrue(fm.fileExistsAtPath(galleryTemp), "a gallery export's temp is not removed")
            assertFalse(coordinator.outputsPresent(images))
            assertFalse(coordinator.share(listOf(rendered(a))), "nothing left to hand over")
        } finally {
            fm.removeItemAtPath(galleryTemp, null)
        }
    }

    @Test
    fun finishShareRun_opensTheSheetOnlyOnFullSuccess() {
        val files = IosShareExportFiles(dir)
        val sheet = Sheet()
        val coordinator = IosShareWithoutSaving(files, setTarget = {}, present = sheet::present)
        val a = files.newPath("png").also(::write)
        val images = listOf(rendered(a))
        assertFalse(coordinator.finishShareRun(images, finished(1, 0, 1), cancelled = true))
        assertFalse(coordinator.finishShareRun(images, finished(1, 1, 2), cancelled = false))
        assertFalse(coordinator.finishShareRun(images, finished(0, 1, 1), cancelled = false))
        assertTrue(sheet.shown.isEmpty())
        assertTrue(coordinator.finishShareRun(images, finished(1, 0, 1), cancelled = false))
        assertEquals(listOf(listOf(a)), sheet.shown)
    }

    @Test
    fun finishShareRun_requested_opensWithWhatRendered_unlessCancelledOrNone() {
        val files = IosShareExportFiles(dir)
        val sheet = Sheet()
        val coordinator = IosShareWithoutSaving(files, setTarget = {}, present = sheet::present)
        val a = files.newPath("jpg").also(::write)
        val b = files.newPath("jpg").also(::write)
        val failed = ImageInfo(MediaRef("src-failed")).apply {
            jobState = JobState.Failure(Result.failure<MediaRef>(code = "forced"))
        }
        val part = listOf(rendered(a), failed, rendered(b))

        assertFalse(
            coordinator.finishShareRun(part, finished(2, 1, 3), cancelled = false),
            "the automatic run still opens nothing on a part result",
        )
        assertFalse(
            coordinator.finishShareRun(part, finished(2, 0, 3), cancelled = true, requested = true),
            "a cancelled request opens nothing",
        )
        assertFalse(
            coordinator.finishShareRun(listOf(failed), finished(0, 1, 1), cancelled = false, requested = true),
            "nothing rendered, nothing to open",
        )
        assertTrue(sheet.shown.isEmpty())

        assertTrue(coordinator.finishShareRun(part, finished(2, 1, 3), cancelled = false, requested = true))
        assertEquals(listOf(listOf(a, b)), sheet.shown, "the request opens with what rendered")
    }

    @Test
    fun beginRun_routesTheTarget_resetsOnSwitch_rerendersMissingShareOutputs() {
        val files = IosShareExportFiles(dir)
        val targets = mutableListOf<ExportTarget>()
        var resets = 0
        val coordinator = IosShareWithoutSaving(files, setTarget = { targets += it }, present = { _, _ -> })
        val kept = files.newPath("jpg").also(::write)
        val gone = files.newPath("jpg") // never written: its sheet already completed
        val stray = files.newPath("jpg").also(::write)
        val images = listOf(rendered(kept), rendered(gone))

        coordinator.beginRun(ExportTarget.ShareCache, images) { resets++ }
        assertEquals(0, resets, "first run resets nothing")
        assertTrue(images[0].jobState is JobState.Success, "an output still on disk is kept")
        assertTrue(images[1].jobState is JobState.Ready, "a removed output renders again")
        assertTrue(fm.fileExistsAtPath(kept))
        assertFalse(fm.fileExistsAtPath(stray), "share files of other batches are swept")
        assertTrue(coordinator.shareRun)

        coordinator.beginRun(ExportTarget.ShareCache, images) { resets++ }
        assertEquals(0, resets, "retry of a share run keeps its renders")

        coordinator.beginRun(ExportTarget.Gallery, images) { resets++ }
        assertEquals(1, resets, "Save to gallery after a share run renders every photo again")
        assertFalse(coordinator.shareRun)
        assertEquals(listOf(ExportTarget.ShareCache, ExportTarget.ShareCache, ExportTarget.Gallery), targets)

        // A gallery retry never re-renders a photo whose temp is gone (it already reached Photos).
        val galleryDone = rendered(NSTemporaryDirectory() + "ewm_out_missing_" + NSUUID().UUIDString + ".jpg")
        coordinator.beginRun(ExportTarget.Gallery, listOf(galleryDone)) { resets++ }
        assertTrue(galleryDone.jobState is JobState.Success)
        assertEquals(1, resets)
    }

    // ─── Host: Session export → share folder → one sheet, never Photos ──────

    /** Writes like the production port: share runs into the routed share folder. */
    private class RoutingExportPort(private val failIndices: Set<Int> = emptySet()) : ExportPipelinePort {
        val targets = mutableListOf<ExportTarget>()
        var calls = 0
        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome {
            val index = calls++
            val target = IosShareExportRouting.target
            targets += target
            if (index in failIndices) return ExportOutcome.failure(ExportFailure.Render(message = "forced"))
            val path = if (target == ExportTarget.ShareCache) {
                IosShareExportRouting.files.newPath("jpg")
            } else {
                NSTemporaryDirectory() + "ewm_out_" + NSUUID().UUIDString + ".jpg"
            }
            IosByteArrayInterop.toNSData(byteArrayOf(1, 2, 3, 4)).writeToFile(path, atomically = true)
            return ExportOutcome.success(
                ExportedMedia(ref = MediaRef(path), width = 4, height = 4, format = ImageFormat.JPEG, byteCount = 4L),
            )
        }
    }

    /** The whole batch at once, and the photos finish last to first. Each file holds its batch index. */
    private class ParallelExportPort(count: Int) : ExportPipelinePort {
        lateinit var batch: List<MediaRef>
        private val written = List(count) { CompletableDeferred<Unit>() }
        override fun maxParallelExports(images: List<ImageInfo>): Int = images.size
        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome {
            val index = batch.indexOf(imageInfo.uri)
            written.getOrNull(index + 1)?.await()
            val path = IosShareExportRouting.files.newPath("jpg")
            IosByteArrayInterop.toNSData(byteArrayOf(index.toByte())).writeToFile(path, atomically = true)
            written[index].complete(Unit)
            return ExportOutcome.success(
                ExportedMedia(ref = MediaRef(path), width = 4, height = 4, format = ImageFormat.JPEG, byteCount = 1L),
            )
        }
    }

    private class Graph<P : ExportPipelinePort>(val services: IosAppServices, val port: P, val store: ViewModelStore)

    private fun <P : ExportPipelinePort> graph(port: P): Graph<P> {
        val id = NSUUID().UUIDString()
        val waterMarkRepo = WaterMarkRepository(
            dataStore = createWaterMarkDataStore(name = "share280_wm_$id"),
            defaultTextProvider = { "EasyWatermark" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val userConfigRepo = UserConfigRepository(createUserConfigDataStore(name = "share280_uc_$id"))
        val session = WatermarkSessionViewModel(
            waterMarkRepo = waterMarkRepo,
            userConfigRepo = userConfigRepo,
            exportPipeline = port,
        )
        val store = ViewModelStore()
        store.put("share280-session-$id", session)
        return Graph(
            IosAppServices(
                waterMarkRepo = waterMarkRepo,
                userConfigRepo = userConfigRepo,
                configBridge = IosWatermarkConfigBridge(waterMarkRepo),
                userConfigBridge = IosUserConfigBridge(userConfigRepo),
                session = session,
            ),
            port,
            store,
        )
    }

    private fun solidPng(color: Color): ByteArray {
        val bmp = ImageBitmap(32, 24, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(32f, 24f)) { drawRect(color) }
        return IosWatermarkRenderer.encodePng(bmp)
    }

    private class HostEdges {
        var photosSaves = 0
        val sheet = Sheet()
    }

    private suspend fun hostWithBatch(g: Graph<*>, edges: HostEdges, count: Int): IosProductRootHost {
        val host = IosProductRootHost(
            onPickPhoto = {},
            onPickIcon = {},
            onShare = { paths, onComplete -> edges.sheet.present(paths, onComplete) },
            onSaveToPhotos = { _, _, onComplete ->
                edges.photosSaves++
                onComplete(true, null)
            },
            services = g.services,
        )
        IosPickGenerationGate.resetForTests()
        host.deliverPickedPhotosBatch(
            images = List(count) { solidPng(Color(0xFF203040 + it * 0x101010)) },
            append = false,
            renderPreview = false,
            pickGeneration = IosPickGenerationGate.nextPhotoGeneration(),
        )
        assertEquals(count, g.services.session.launchScreenUiStateFlow.value.selectedImageList.size)
        return host
    }

    private fun cleanUp(g: Graph<*>, host: IosProductRootHost) {
        val images = g.services.session.launchScreenUiStateFlow.value.selectedImageList
        val sources = images.map { it.uri.value }
        val outputs = images.mapNotNull { (it.result?.data as? MediaRef)?.value }
        host.dispose()
        g.store.clear()
        sources.forEach(IosSourceStager::deleteQuietly)
        outputs.forEach { fm.removeItemAtPath(it, null) }
    }

    @Test
    fun host_shareRun_neverSavesToPhotos_handsAllFiles_removesThemOnCompletion() = runTest(mainDispatcher) {
        val g = graph(RoutingExportPort())
        val edges = HostEdges()
        val host = hostWithBatch(g, edges, count = 3)
        try {
            host.runShareWithoutSaving("exporting", "error")

            assertEquals(0, edges.photosSaves, "a share run never calls the Photos edge")
            assertEquals(List(3) { ExportTarget.ShareCache }, g.port.targets)
            assertTrue(host.shareRunForTests())
            val paths = edges.sheet.shown.single()
            assertEquals(3, paths.size, "one sheet with every photo: $paths")
            assertTrue(paths.all { IosShareExportRouting.files.owns(it) && fm.fileExistsAtPath(it) })

            edges.sheet.completions.single().invoke()
            assertTrue(paths.none { fm.fileExistsAtPath(it) }, "files go when the sheet completes")

            // Sharing again renders the removed files anew and opens the sheet again.
            host.runShareWithoutSaving("exporting", "error")
            assertEquals(6, g.port.calls)
            assertEquals(2, edges.sheet.shown.size)
            assertEquals(3, edges.sheet.shown.last().size)
            assertEquals(0, edges.photosSaves)
            edges.sheet.completions.last().invoke()
            assertTrue(edges.sheet.shown.last().none { fm.fileExistsAtPath(it) })
        } finally {
            cleanUp(g, host)
        }
    }

    @Test
    fun host_shareRun_parallelPhotos_keepTheOrderOfTheSelection() = runTest(mainDispatcher) {
        val g = graph(ParallelExportPort(count = 3))
        val edges = HostEdges()
        val host = hostWithBatch(g, edges, count = 3)
        try {
            g.port.batch = g.services.session.launchScreenUiStateFlow.value.selectedImageList.map { it.uri }
            host.runShareWithoutSaving("exporting", "error")

            val paths = edges.sheet.shown.single()
            assertEquals(3, paths.toSet().size, "every photo has its own file: $paths")
            assertEquals(
                listOf<Byte>(0, 1, 2),
                paths.map { IosByteArrayInterop.fromNSData(NSData.dataWithContentsOfFile(it)!!).single() },
                "the sheet has the order of the selection, not the order the photos finished in",
            )
            assertEquals(0, edges.photosSaves)
            edges.sheet.completions.single().invoke()
            assertTrue(paths.none { fm.fileExistsAtPath(it) })
        } finally {
            cleanUp(g, host)
        }
    }

    @Test
    fun host_shareRun_partFailure_staysOnTheExport_thenSharesWhatRendered() = runTest(mainDispatcher) {
        val g = graph(RoutingExportPort(failIndices = setOf(1)))
        val edges = HostEdges()
        val host = hostWithBatch(g, edges, count = 3)
        try {
            host.runShareWithoutSaving("exporting", "error")

            assertTrue(edges.sheet.shown.isEmpty(), "a part result does not open the sheet by itself")
            assertEquals(0, edges.photosSaves)
            val state = g.services.session.exportJobState.value
            assertEquals(2, state.successCount)
            assertEquals(1, state.failureCount)
            val shareDirFiles = NSFileManager.defaultManager
                .contentsOfDirectoryAtPath(IosShareExportRouting.files.dirPath, null)
                ?.filterIsInstance<String>().orEmpty()
            assertEquals(2, shareDirFiles.size, "the failed photo left no file: $shareDirFiles")

            // The result's Share hands over what rendered; completion removes it.
            val images = g.services.session.launchScreenUiStateFlow.value.selectedImageList
            val shared = IosShareWithoutSaving(
                IosShareExportRouting.files,
                setTarget = {},
                present = edges.sheet::present,
            ).share(images)
            assertTrue(shared)
            val paths = edges.sheet.shown.single()
            assertEquals(2, paths.size)
            edges.sheet.completions.single().invoke()
            assertTrue(paths.none { fm.fileExistsAtPath(it) })
        } finally {
            cleanUp(g, host)
        }
    }

    @Test
    fun host_requestedShare_afterPartRun_rendersAgain_andOpensWithWhatRendered() = runTest(mainDispatcher) {
        // The second photo fails in both runs (calls 1 and 4).
        val g = graph(RoutingExportPort(failIndices = setOf(1, 4)))
        val edges = HostEdges()
        val host = hostWithBatch(g, edges, count = 3)
        try {
            host.runShareWithoutSaving("exporting", "error")
            assertTrue(edges.sheet.shown.isEmpty(), "a part result does not open the sheet by itself")

            // The result's Share: two files go with that sheet.
            val images = g.services.session.launchScreenUiStateFlow.value.selectedImageList
            IosShareWithoutSaving(IosShareExportRouting.files, setTarget = {}, present = edges.sheet::present)
                .share(images)
            edges.sheet.completions.single().invoke()

            // Share again: the removed files and the failed photo render again; the failure stays,
            // and the sheet still opens with what rendered.
            host.runShareWithoutSaving("exporting", "error", requested = true)
            assertEquals(6, g.port.calls, "the removed outputs and the failed photo render again")
            assertEquals(1, g.services.session.exportJobState.value.failureCount)
            assertEquals(2, edges.sheet.shown.size)
            val paths = edges.sheet.shown.last()
            assertEquals(2, paths.size)
            assertTrue(paths.all { IosShareExportRouting.files.owns(it) && fm.fileExistsAtPath(it) })
            assertEquals(0, edges.photosSaves)
            edges.sheet.completions.last().invoke()
            assertTrue(paths.none { fm.fileExistsAtPath(it) })
        } finally {
            cleanUp(g, host)
        }
    }

    @Test
    fun host_shareRun_emptyBatch_doesNothing() = runTest(mainDispatcher) {
        val g = graph(RoutingExportPort())
        val edges = HostEdges()
        val host = IosProductRootHost(
            onPickPhoto = {},
            onPickIcon = {},
            onShare = { paths, onComplete -> edges.sheet.present(paths, onComplete) },
            onSaveToPhotos = { _, _, onComplete -> edges.photosSaves++; onComplete(true, null) },
            services = g.services,
        )
        try {
            host.runShareWithoutSaving("exporting", "error")
            assertEquals(0, g.port.calls)
            assertTrue(edges.sheet.shown.isEmpty())
            assertNotNull(host)
        } finally {
            host.dispose()
            g.store.clear()
        }
    }
}
