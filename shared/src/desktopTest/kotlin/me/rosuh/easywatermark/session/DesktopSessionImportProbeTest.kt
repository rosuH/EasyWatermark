package me.rosuh.easywatermark.session

import androidx.compose.ui.unit.IntSize
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.repo.GatedPreferencesStore
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.render.DesktopExifTestFixture
import me.rosuh.easywatermark.render.DesktopImageDecoder
import me.rosuh.easywatermark.render.DesktopWatermarkComposer

class DesktopSessionImportProbeTest {

    private val dir = File("build/import-probe-${System.nanoTime()}").apply { mkdirs() }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun png(name: String, width: Int, height: Int) =
        File(dir, name).apply { writeBytes(DesktopWatermarkComposer.sampleBackgroundPng(width, height)) }

    @Test
    fun probeImageSize_readsHeaderWithoutGuessingOneByOne() {
        assertEquals(IntSize(640, 480), DesktopSessionImport.probeImageSize(png("a.png", 640, 480)))
        assertNull(DesktopSessionImport.probeImageSize(File(dir, "text.png").apply { writeText("no image") }))
        assertNull(DesktopSessionImport.probeImageSize(File(dir, "missing.png")))
    }

    @Test
    fun probeImageSize_isTheUprightSize() {
        val (w, h) = DesktopExifTestFixture.BaseWidth to DesktopExifTestFixture.BaseHeight
        for (orientation in 1..8) {
            val file = File(dir, "o$orientation.jpg").apply { writeBytes(DesktopExifTestFixture.jpegWithOrientation(orientation)) }
            val expected = if (orientation >= 5) IntSize(h, w) else IntSize(w, h)
            assertEquals(expected, DesktopSessionImport.probeImageSize(file), "orientation $orientation")
        }
    }

    /** The editor opens with the first photo's size; the rest follow on the Session's own objects. */
    @Test
    fun commitImport_readsOnlyTheFirstHeader_readSizesTheOthers() = runBlocking {
        val session = WatermarkSessionViewModel(
            waterMarkRepo = GatedPreferencesStore().repository(),
            userConfigRepo = UserConfigRepository(createUserConfigDataStore(File(dir, "user"))),
        )
        val files = List(12) { png("p$it.png", 100 + it, 50) } + File(dir, "broken.png").apply { writeText("no image") }
        val selected = DesktopSessionImport.commitImport(session, files, emptyList(), append = false, WaterMark.default)
        fun held() = session.launchScreenUiStateFlow.value.selectedImageList
        assertEquals(100 to 50, held()[0].run { width to height })
        assertTrue(held().drop(1).all { it.width == 1 && it.height == 1 })

        assertTrue(DesktopSessionImport.readSizes(session))
        assertEquals(List(12) { 100 + it to 50 } + (1 to 1), held().map { it.width to it.height })
        held().zip(selected).forEach { (now, committed) -> assertSame(committed, now) }
        assertFalse(DesktopSessionImport.readSizes(session), "nothing new to read")
    }

    /** The export list shows this size before the export and the decoded one after it: they must agree. */
    @Test
    fun probeImageSize_matchesTheUprightDecode() {
        for (orientation in 1..8) {
            val f = File.createTempFile("ewm-import-probe-exif-", ".jpg")
            try {
                f.writeBytes(DesktopExifTestFixture.jpegWithOrientation(orientation))
                val decoded = DesktopImageDecoder.decode(f)
                assertEquals(IntSize(decoded.width, decoded.height), DesktopSessionImport.probeImageSize(f), "orientation $orientation")
            } finally {
                f.delete()
            }
        }
    }
}
