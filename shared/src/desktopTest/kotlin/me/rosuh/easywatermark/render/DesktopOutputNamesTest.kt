package me.rosuh.easywatermark.render

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.MediaRef

/** Exports that run side by side never get the same file, and names follow the batch, not the clock. */
class DesktopOutputNamesTest {

    private val dir = File("build/output-names-${System.nanoTime()}").apply { mkdirs() }
    private val photos = List(8) { MediaRef("/photo$it") }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun DesktopOutputNames.Run.write(photo: Int, format: ImageFormat = ImageFormat.JPEG): String =
        withName(photos[photo], dir, format) { it.writeText("x"); it.name }

    @Test
    fun names_followTheBatch_whoeverComesFirst_andSkipWhatIsThere() {
        File(dir, "watermarked_1.jpg").writeText("old")
        val run = DesktopOutputNames.Run(photos.take(3))
        assertEquals("watermarked_3.jpg", run.write(2))
        assertEquals("watermarked.jpg", run.write(0))
        assertEquals("watermarked_2.jpg", run.write(1))
        assertEquals("old", File(dir, "watermarked_1.jpg").readText())
        assertEquals("watermarked.png", DesktopOutputNames.Run(photos).write(0, ImageFormat.PNG))
    }

    @Test
    fun atTheSameTime_everyExportHasItsOwnFile_alsoWithoutAPlaceInTheRun() {
        val started = CountDownLatch(8)
        val names = java.util.concurrent.ConcurrentHashMap<Int, String>()
        val run = DesktopOutputNames.Run(photos.take(4))
        List(8) { photo ->
            thread {
                run.withName(photos[photo], dir, ImageFormat.JPEG) { target ->
                    // All eight hold a name before the first file exists.
                    started.countDown()
                    assertTrue(started.await(10, TimeUnit.SECONDS))
                    assertTrue(target.createNewFile())
                    names[photo] = target.name
                }
            }
        }.forEach { it.join() }
        val expected = List(8) { DesktopSaveDecision.outputFile(dir, ImageFormat.JPEG, it).name }
        assertEquals(expected.take(4), List(4) { names[it] })
        assertEquals(expected.toSet(), names.values.toSet())
    }

    @Test
    fun aFailedPhoto_leavesItsNumberFree_andItsRetryGetsIt() {
        val run = DesktopOutputNames.Run(photos.take(3))
        run.write(0)
        assertFailsWith<IllegalStateException> { run.withName(photos[1], dir, ImageFormat.JPEG) { error("disk full") } }
        assertEquals("watermarked_2.jpg", run.write(2))
        run.end()
        val retry = DesktopOutputNames.Run(listOf(photos[1]))
        assertEquals("watermarked_1.jpg", retry.write(1))
    }

    @Test
    fun aRunThatWasStopped_andTheOneAfterIt_neverShareAFile() {
        val stopped = DesktopOutputNames.Run(photos.take(3))
        val next = DesktopOutputNames.Run(photos.take(3))
        stopped.withName(photos[0], dir, ImageFormat.JPEG) { stillWriting ->
            stopped.end()
            assertEquals("watermarked.jpg", stillWriting.name)
            // The names nobody used are free again, the one in use is not.
            assertEquals("watermarked_2.jpg", next.write(1))
            // One of the stopped run that comes this late must not take a name of the new run.
            assertEquals("watermarked_4.jpg", stopped.write(1))
            assertEquals("watermarked_1.jpg", next.write(0))
            assertEquals("watermarked_3.jpg", next.write(2))
            stillWriting.writeText("x")
        }
        assertEquals(5, dir.listFiles()!!.size)
    }

    @Test
    fun aFileThatAppearsDuringTheRun_isNotOverwritten() {
        val run = DesktopOutputNames.Run(photos.take(3))
        run.write(0)
        File(dir, "watermarked_1.jpg").writeText("somebody else's")
        assertEquals("watermarked_3.jpg", run.write(1))
        assertEquals("watermarked_2.jpg", run.write(2))
        assertEquals("somebody else's", File(dir, "watermarked_1.jpg").readText())
    }
}
