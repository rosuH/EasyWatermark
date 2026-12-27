package me.rosuh.easywatermark.session

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.repo.GatedPreferencesStore
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.DesktopRenderRequest
import me.rosuh.easywatermark.render.DesktopWatermarkComposer
import me.rosuh.easywatermark.render.drawnBitmapForTests
import me.rosuh.easywatermark.render.exportIconForTests
import me.rosuh.easywatermark.render.isReleased

/** The full-size sticker of an Image-mode export is freed with its run, and never under a photo. */
class DesktopExportIconReleaseTest {

    private val dir = File("build/export-icon-${System.nanoTime()}").apply { mkdirs() }
    private val stickers = CopyOnWriteArrayList<ImageBitmap>()
    private val png = UserPreferences(ImageFormat.PNG, 100)

    /** The cell of the first is memoised, that of the second is not. */
    private val small = sticker("small", 120, 90)
    private val large = sticker("large", 700, 500)

    @BeforeTest
    fun watch() {
        CommonWatermarkPipeline.clearCellMemo()
        exportIconForTests = { stickers += it }
    }

    @AfterTest
    fun cleanUp() {
        exportIconForTests = null
        drawnBitmapForTests = null
        CommonWatermarkPipeline.clearCellMemo()
        dir.deleteRecursively()
    }

    private fun sticker(name: String, width: Int, height: Int) =
        File(dir, "$name.png").apply { writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(width, height)) }

    private fun photos(count: Int) = List(count) { i ->
        val file = File(dir, "photo$i.png")
        file.writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(width = 900 + i * 10, height = 600))
        ImageInfo(MediaRef(file.absolutePath))
    }

    private fun mark(sticker: File) = WaterMark.default.copy(
        markMode = WatermarkMode.Image,
        iconUri = MediaRef(sticker.absolutePath),
        textSize = 7f,
        degree = 0f,
    )

    private fun port(name: String) = DesktopExportPipelinePort(outputDirProvider = { File(dir, name) })

    private fun ExportOutcome.bytes() = File(assertIs<ExportOutcome.Success>(this).media.ref.value).readBytes()

    private suspend fun DesktopExportPipelinePort.run(images: List<ImageInfo>, config: WaterMark): List<ByteArray> =
        coroutineScope {
            images.map { async(Dispatchers.IO) { exportOne(it.copy(), config, png) } }.awaitAll().map { it.bytes() }
        }

    private fun assertSameFiles(expected: List<ByteArray>, actual: List<ByteArray>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (one, other) -> assertContentEquals(one, other) }
    }

    /** Calls [action] once, while a photo is being drawn and still needs its sticker. */
    private fun whileAPhotoIsDrawn(action: () -> Unit) {
        val first = AtomicBoolean(true)
        drawnBitmapForTests = { if (first.getAndSet(false)) action() }
    }

    private fun assertAllReleased(count: Int) {
        assertEquals(count, stickers.size, "stickers decoded")
        assertEquals(0, stickers.count { !it.isReleased() }, "stickers left behind")
    }

    @Test
    fun aFinishedRun_freesItsSticker_andTheNextRunExportsTheSamePixels() = runBlocking {
        val images = photos(4)
        for (sticker in listOf(small, large)) {
            stickers.clear()
            val port = port(sticker.nameWithoutExtension)
            val first = port.run(images, mark(sticker))
            assertEquals(1, stickers.size, "one decode for the run")
            assertFalse(stickers.single().isReleased(), "the run is not over")
            port.releaseIcon()
            assertAllReleased(1)

            assertSameFiles(first, port.run(images, mark(sticker)))
            port.releaseIcon()
            assertAllReleased(2)
            first.zip(images).forEach { (file, photo) -> assertFalse(file.contentEquals(File(photo.uri.value).readBytes())) }
        }
    }

    /** A second run with the same sticker starts and ends while a photo of the first is being drawn. */
    @Test
    fun aRunThatEndsEarly_leavesTheStickerToThePhotoInFlight() = runBlocking {
        val images = photos(2)
        val expected = port("expected").run { run(images, mark(large)).also { releaseIcon() } }
        stickers.clear()

        val port = port("overlap")
        var second = emptyList<ByteArray>()
        whileAPhotoIsDrawn {
            port.releaseIcon()
            assertFalse(stickers.single().isReleased(), "still being drawn")
            second = runBlocking { port.run(images, mark(large)) }
            port.releaseIcon()
            assertEquals(listOf(false, true), stickers.map { it.isReleased() })
        }
        val first = port.exportOne(images[0], mark(large), png).bytes()
        assertAllReleased(2)
        assertContentEquals(expected[0], first)
        assertSameFiles(expected, second)
    }

    /** As the window runs it: the sticker is released when the wait for the run has ended. */
    @Test
    fun aCancelledBatch_freesItsSticker_andTheRetryExportsEveryPhoto() = runBlocking {
        val port = port("session")
        val repo = GatedPreferencesStore().repository()
        repo.updateIcon(MediaRef(large.absolutePath))
        val user = UserConfigRepository(createUserConfigDataStore(File(dir, "user")))
        user.updateFormat(ImageFormat.PNG)
        val session = WatermarkSessionViewModel(repo, user, port)
        session.dispatchAndAwait(AppIntent.EnterEditor(photos(8)))
        val images = session.launchScreenUiStateFlow.value.selectedImageList
        suspend fun runBatch() = try {
            session.exportAndAwait(images)
        } finally {
            port.releaseIcon()
        }

        var releasedUnderThePhoto = false
        whileAPhotoIsDrawn {
            session.cancelExport()
            // The window may stop waiting for the run while its last photos are still being drawn.
            port.releaseIcon()
            releasedUnderThePhoto = stickers[0].isReleased()
            // Skia would end the process instead of the test.
            check(!releasedUnderThePhoto)
        }
        runBatch()
        assertFalse(releasedUnderThePhoto)
        assertTrue(images.any { it.jobState !is JobState.Success }, "the cancel came before the last photo")
        assertAllReleased(stickers.size)

        val before = stickers.size
        runBatch()
        assertAllReleased(before + 1)
        val config = repo.currentConfig()
        assertEquals(WatermarkMode.Image, config.markMode)
        val expected = port("alone").run(images, config)
        assertSameFiles(expected, images.map { File((it.result?.data as MediaRef).value).readBytes() })
    }

    @Test
    fun saveAs_freesItsSticker_alsoWhenItFails() = runBlocking {
        val photo = photos(1).single()
        val request = DesktopRenderRequest(mark(large), png, offsetX = 0.5f, offsetY = 0.5f)
        val chosen = File(dir, "chosen.png")
        DesktopSaveAsDestination.renderAndSaveExact(File(photo.uri.value).readBytes(), request, chosen)
        assertAllReleased(1)
        assertFails { DesktopSaveAsDestination.renderAndSaveExact(byteArrayOf(1, 2, 3), request, chosen) }
        assertAllReleased(2)
        assertContentEquals(port("batch").run(listOf(photo), mark(large)).single(), chosen.readBytes())
    }
}
