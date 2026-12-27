package me.rosuh.easywatermark.session

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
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
import me.rosuh.easywatermark.render.DesktopExportIcon
import me.rosuh.easywatermark.render.DesktopWatermarkComposer
import me.rosuh.easywatermark.render.exportIconForTests

/** Several photos at once give the files a one-by-one export gives. */
class DesktopParallelExportTest {

    private val dir = File("build/parallel-export-${System.nanoTime()}").apply { mkdirs() }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun photos(count: Int) = List(count) { i ->
        val file = File(dir, "photo$i.png")
        file.writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(width = 300 + i * 10, height = 200))
        ImageInfo(MediaRef(file.absolutePath), offsetX = 0.1f * i)
    }

    private fun names(count: Int, format: ImageFormat) =
        List(count) { i -> (if (i == 0) "watermarked" else "watermarked_$i") + "." + format.fileExtension }

    @Test
    fun parallelExports_writeTheSamePixels_intoDifferentFiles() = runBlocking {
        val images = photos(6)
        for (format in ImageFormat.entries) {
            val prefs = UserPreferences(format, 80)
            fun port(name: String) = DesktopExportPipelinePort(outputDirProvider = { File(dir, "$name-$format") })
            suspend fun DesktopExportPipelinePort.export(image: ImageInfo): File =
                File(assertIs<ExportOutcome.Success>(exportOne(image.copy(), WaterMark.default, prefs)).media.ref.value)

            val alone = port("alone").let { port -> port.maxParallelExports(images); images.map { port.export(it) } }
            val together = port("together").let { port ->
                port.maxParallelExports(images)
                images.map { async(Dispatchers.IO) { port.export(it) } }.awaitAll()
            }
            assertEquals(names(6, format), alone.map { it.name })
            assertEquals(names(6, format), together.map { it.name })
            alone.zip(together).forEach { (one, other) -> assertContentEquals(one.readBytes(), other.readBytes()) }
            assertTrue(together.first().parentFile.listFiles()!!.none { "tmp" in it.name }, "no temp file is left")
        }
    }

    /** The number says which photo of the batch it is, not which one was read or finished first. */
    @Test
    fun names_followTheBatch_notTheOrderInWhichPhotosAreReady() = runBlocking {
        val large = File(dir, "large.png").apply { writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(6000, 4000)) }
        val images = listOf(ImageInfo(MediaRef(large.absolutePath))) + photos(5)
        val prefs = UserPreferences(ImageFormat.JPEG, 80)
        fun List<ExportOutcome>.names() = map { File(assertIs<ExportOutcome.Success>(it).media.ref.value).name }

        val parallel = DesktopExportPipelinePort(outputDirProvider = { File(dir, "parallel") })
        parallel.maxParallelExports(images)
        val atOnce = images.map { async(Dispatchers.IO) { parallel.exportOne(it, WaterMark.default, prefs) } }.awaitAll()
        assertEquals(names(6, ImageFormat.JPEG), atOnce.names())

        val backwards = DesktopExportPipelinePort(outputDirProvider = { File(dir, "backwards") })
        backwards.maxParallelExports(images)
        val lastFirst = images.reversed().map { backwards.exportOne(it, WaterMark.default, prefs) }.reversed()
        assertEquals(names(6, ImageFormat.JPEG), lastFirst.names())
    }

    /** [names_followTheBatch_notTheOrderInWhichPhotosAreReady] with a failure: its number waits for the retry. */
    @Test
    fun exportFailure_leavesNoFile_andItsNumberToTheRetry() = runBlocking {
        val broken = File(dir, "broken.jpg").apply { writeText("not a photo") }
        val images = photos(2).let { (first, last) -> listOf(first, ImageInfo(MediaRef(broken.absolutePath)), last) }
        val out = File(dir, "out")
        val port = DesktopExportPipelinePort(outputDirProvider = { out })
        port.maxParallelExports(images)
        val outcomes = images.map { async(Dispatchers.IO) { port.exportOne(it, WaterMark.default, UserPreferences.DEFAULT) } }.awaitAll()
        assertEquals(listOf(true, false, true), outcomes.map { it.isSuccess() })
        assertEquals(setOf("watermarked.jpg", "watermarked_2.jpg"), out.list()!!.toSet())

        broken.writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(300, 200))
        port.maxParallelExports(listOf(images[1]))
        val retried = assertIs<ExportOutcome.Success>(port.exportOne(images[1], WaterMark.default, UserPreferences.DEFAULT))
        assertEquals("watermarked_1.jpg", File(retried.media.ref.value).name)
    }

    @Test
    fun aCancelledExport_isNoFailure() = runBlocking<Unit> {
        val port = DesktopExportPipelinePort(outputDirProvider = { throw CancellationException("stopped") })
        assertFailsWith<CancellationException> { port.exportOne(photos(1).single(), WaterMark.default, UserPreferences.DEFAULT) }
    }

    @Test
    fun theIcon_isDecodedOncePerRun_andAgainWhenItsFileChanges() {
        val file = File(dir, "icon.png").apply { writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(32, 32)) }
        val icons = DesktopExportIcon()
        val decoded = CopyOnWriteArrayList<ImageBitmap>()
        exportIconForTests = { decoded += it }
        try {
            List(5) { kotlin.concurrent.thread { icons.use(file) { Thread.sleep(5) } } }.forEach { it.join() }
            assertEquals(1, decoded.size)
            assertTrue(icons.use(file) { it } === decoded.single())
            file.writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(48, 32))
            assertEquals(48, icons.use(file) { it.width })
            icons.release()
            icons.use(file) {}
            assertEquals(3, decoded.size)
            assertFailsWith<IllegalArgumentException> { icons.use(File(dir, "gone.png")) {} }
        } finally {
            exportIconForTests = null
            icons.release()
        }
    }

    @Test
    fun imageMode_drawsTheSharedIconIntoEveryPhoto() = runBlocking {
        val icon = File(dir, "icon.png").apply { writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(32, 32)) }
        val config = WaterMark.default.copy(markMode = WatermarkMode.Image, iconUri = MediaRef(icon.absolutePath))
        val images = photos(3)
        val port = DesktopExportPipelinePort(outputDirProvider = { File(dir, "icons") })
        val outcomes = images.map { async(Dispatchers.IO) { port.exportOne(it, config, UserPreferences(ImageFormat.PNG, 100)) } }.awaitAll()
        port.releaseIcon()
        outcomes.zip(images).forEach { (outcome, image) ->
            val file = File(assertIs<ExportOutcome.Success>(outcome).media.ref.value)
            assertTrue(!file.readBytes().contentEquals(File(image.uri.value).readBytes()))
        }
    }

    @Test
    fun parallelism_followsCoresAndMemory() {
        val gib = 1L shl 30
        fun photo(width: Int, height: Int) = ImageInfo(MediaRef("/p"), width = width, height = height)
        val mp12 = List(10) { photo(4000, 3000) }
        assertEquals(6, desktopParallelExports(mp12, cores = 18, maxHeapBytes = 8 * gib), "never more than six")
        assertEquals(4, desktopParallelExports(mp12, cores = 8, maxHeapBytes = 8 * gib), "half the cores")
        assertEquals(1, desktopParallelExports(mp12, cores = 1, maxHeapBytes = 8 * gib))
        assertEquals(1, desktopParallelExports(mp12, cores = 12, maxHeapBytes = 256L shl 20))
        assertEquals(6, desktopParallelExports(mp12, cores = 12, maxHeapBytes = gib), "a machine with 4 GiB")
        assertEquals(3, desktopParallelExports(listOf(photo(1000, 1000)), cores = 12, maxHeapBytes = 128L shl 20), "a cell and a sticker each")
        assertEquals(2, desktopParallelExports(mp12 + photo(12000, 9000), cores = 12, maxHeapBytes = 2 * gib + gib / 2), "the largest photo counts")
        assertEquals(1, desktopParallelExports(listOf(photo(30000, 20000)), cores = 12, maxHeapBytes = 2 * gib))
        assertEquals(4, desktopParallelExports(listOf(ImageInfo(MediaRef("/unread"))), cores = 12, maxHeapBytes = 2 * gib))
        assertEquals(1, desktopParallelExports(emptyList(), cores = 12, maxHeapBytes = 2 * gib))
    }
}
