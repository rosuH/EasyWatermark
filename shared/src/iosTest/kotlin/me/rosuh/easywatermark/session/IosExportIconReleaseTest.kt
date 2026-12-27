@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package me.rosuh.easywatermark.session

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModelStore
import kotlin.concurrent.AtomicInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.IosIconPersistence
import me.rosuh.easywatermark.data.repo.IosUserConfigBridge
import me.rosuh.easywatermark.data.repo.IosWatermarkConfigBridge
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.IosByteArrayInterop
import me.rosuh.easywatermark.render.IosExportIcon
import me.rosuh.easywatermark.render.IosWatermarkRenderer
import me.rosuh.easywatermark.render.drawnBitmap
import me.rosuh.easywatermark.render.drawnBitmapForTests
import me.rosuh.easywatermark.render.exportIconForTests
import me.rosuh.easywatermark.render.isReleased
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

/** The full-size sticker of an Image-mode export is freed with its run, and never under a photo. */
class IosExportIconReleaseTest {

    private val id = NSUUID().UUIDString()
    private val stickers = mutableListOf<ImageBitmap>()
    private val files = mutableListOf<String>()

    /** The Session publishes on Main, which the test process does not have ([IosSourceStagingIdentityTest]). */
    private val mainDispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun watch() {
        Dispatchers.setMain(mainDispatcher)
        CommonWatermarkPipeline.clearCellMemo()
        exportIconForTests = { stickers += it }
    }

    @AfterTest
    fun cleanUp() {
        Dispatchers.resetMain()
        exportIconForTests = null
        drawnBitmapForTests = null
        CommonWatermarkPipeline.clearCellMemo()
        files.forEach { IosSourceStager.deleteQuietly(it) }
    }

    private fun picture(width: Int, height: Int, color: Color): ByteArray = IosWatermarkRenderer.encodePng(
        drawnBitmap(width, height) {
            drawRect(color)
            drawRect(Color.White, Offset(width / 3f, 0f), Size(width / 4f, height / 2f))
        },
    )

    private fun photos(count: Int) = List(count) { i ->
        val path = NSTemporaryDirectory() + "icon-release-$id-$i.png"
        check(IosByteArrayInterop.writeAtomically(picture(900 + i * 10, 600, Color.DarkGray), path))
        files += path
        ImageInfo(MediaRef(path))
    }

    private fun outputs(images: List<ImageInfo>) = images.map {
        val path = (it.result?.data as MediaRef).value
        files += path
        IosIconPersistence.readIconBytes(MediaRef(path))
    }

    private fun assertAllReleased(count: Int) {
        assertEquals(count, stickers.size, "stickers decoded")
        assertEquals(0, stickers.count { !it.isReleased() }, "stickers left behind")
    }

    @Test
    fun aRun_cancelledOrNot_freesItsSticker_andTheNextRunExportsTheSamePixels() = runTest(mainDispatcher.scheduler) {
        val water = WaterMarkRepository(
            dataStore = createWaterMarkDataStore(name = "icon_release_wm_$id"),
            defaultTextProvider = { "EasyWatermark" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val user = UserConfigRepository(createUserConfigDataStore(name = "icon_release_uc_$id"))
        val session = WatermarkSessionViewModel(water, user, IosExportPipelinePort())
        val store = ViewModelStore().apply { put("icon-release-$id", session) }
        val services = IosAppServices(water, user, IosWatermarkConfigBridge(water), IosUserConfigBridge(user), session)
        val icon = IosIconPersistence.writeIconBytes(picture(700, 500, Color.Red))
        try {
            user.updateFormat(ImageFormat.PNG)
            water.updateIcon(MediaRef(icon))
            suspend fun select(): List<ImageInfo> {
                session.dispatchAndAwait(AppIntent.EnterEditor(photos(6)))
                return session.launchScreenUiStateFlow.value.selectedImageList
            }

            val whole = select()
            services.exportAndAwait(whole)
            assertAllReleased(1)
            val expected = outputs(whole)

            val images = select()
            val calls = AtomicInt(0)
            var releasedUnderThePhoto = false
            drawnBitmapForTests = {
                if (calls.incrementAndGet() == 1) {
                    session.cancelExport()
                    // The host may stop waiting for the run while this photo is still being drawn.
                    IosExportIcon.release()
                    releasedUnderThePhoto = stickers[1].isReleased()
                    // Skia would end the process instead of the test.
                    check(!releasedUnderThePhoto)
                }
            }
            services.exportAndAwait(images)
            assertFalse(releasedUnderThePhoto)
            assertTrue(images.any { it.jobState !is JobState.Success }, "the cancel came before the last photo")
            assertAllReleased(stickers.size)

            val before = stickers.size
            services.exportAndAwait(images)
            assertAllReleased(before + 1)
            expected.zip(outputs(images)).forEach { (one, other) -> assertContentEquals(one, other) }
        } finally {
            store.clear()
            IosIconPersistence.deleteIfOwned(icon)
        }
    }
}
