package me.rosuh.easywatermark.ui

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.session.ExportFailure
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** The host's export, without Compose: the Session's run inside [renderAndPersistToPhotos]. */
class IosExportCancelTest {

    /** A port that is still reading the photo headers when Cancel is tapped. */
    private class SlowHeaders : ExportPipelinePort {
        val cancelled = CompletableDeferred<Unit>()
        var exports = 0

        override fun maxParallelExports(images: List<ImageInfo>): Int {
            runBlocking { cancelled.await() }
            return 1
        }

        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome {
            exports += 1
            return ExportOutcome.failure(ExportFailure.Render(message = "not used"))
        }
    }

    @Test
    fun cancelRightAfterTheStart_rendersAndSavesNothing() = runBlocking {
        val id = NSUUID().UUIDString()
        val port = SlowHeaders()
        val session = WatermarkSessionViewModel(
            waterMarkRepo = WaterMarkRepository(
                dataStore = createWaterMarkDataStore(name = "cancel_wm_$id"),
                defaultTextProvider = { "EasyWatermark" },
                tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
            ),
            userConfigRepo = UserConfigRepository(createUserConfigDataStore(name = "cancel_uc_$id")),
            exportPipeline = port,
        )
        val store = ViewModelStore().apply { put("cancel-$id", session) }
        try {
            val images = List(3) { ImageInfo(MediaRef("/tmp/cancel-headers-$it.png")) }
            var cancelRequested = false
            // As in the host: the start and the Cancel tap follow each other on one thread.
            val batch = async(start = CoroutineStart.UNDISPATCHED) {
                renderAndPersistToPhotos(
                    images = images,
                    photosSave = IosPhotosSaveEdge { _, _, _ -> error("nothing to save") },
                    renderTicks = session.exportJobState,
                    shouldStop = { cancelRequested },
                ) { session.exportAndAwait(images) }
            }
            cancelRequested = true
            session.cancelExport()
            port.cancelled.complete(Unit)

            assertEquals(0, batch.await().persistedCount)
            assertEquals(0, port.exports, "the cancelled run must not render")
        } finally {
            store.clear()
        }
    }
}
