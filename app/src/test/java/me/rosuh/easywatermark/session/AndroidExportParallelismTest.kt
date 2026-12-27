package me.rosuh.easywatermark.session

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.utils.bitmap.loadDescriptorNatives
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** ADR-0051-D3: how many photos of a batch run at once, and that they never share a name. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], application = Application::class)
class AndroidExportParallelismTest {

    private fun photosAtOnce(
        sdkInt: Int = 34,
        cores: Int = 8,
        freeMb: Long = 3000,
        megapixels: Long = 12,
    ) = AndroidExportParallelism.photosAtOnce(sdkInt, cores, freeMb * 1024 * 1024, megapixels * 1_000_000)

    @Test
    fun photoSizeBoundsTheNumber() {
        assertEquals(4, photosAtOnce(megapixels = 12))
        assertEquals(2, photosAtOnce(megapixels = 24))
        assertEquals(1, photosAtOnce(megapixels = 50))
        assertEquals(1, photosAtOnce(megapixels = 200))
    }

    @Test
    fun coresBoundTheNumber() {
        assertEquals(2, photosAtOnce(cores = 4))
        assertEquals(1, photosAtOnce(cores = 1))
        assertEquals(4, photosAtOnce(cores = 16, megapixels = 2))
    }

    @Test
    fun shortMemoryIsSerial() {
        assertEquals(1, photosAtOnce(freeMb = 0))
        assertEquals(1, photosAtOnce(freeMb = -100))
        assertEquals(1, photosAtOnce(freeMb = 300))
        assertEquals(2, photosAtOnce(freeMb = 500))
        assertEquals("small photos need room for a cell and a sticker each", 2, photosAtOnce(freeMb = 200, megapixels = 1))
    }

    @Test
    fun javaHeapBitmapsAreSerial() {
        assertEquals(1, photosAtOnce(sdkInt = Build.VERSION_CODES.N_MR1, megapixels = 1))
        assertEquals(4, photosAtOnce(sdkInt = Build.VERSION_CODES.O, megapixels = 1))
    }

    @Test
    fun namesFollowTheBatchOrder_whicheverPhotoEndsFirst() = runBlocking {
        val app: Application = RuntimeEnvironment.getApplication()
        loadDescriptorNatives(app.cacheDir)
        val port = AndroidExportPipelinePort(appContext = app)
        val batch = List(8) { index ->
            val file = File(app.cacheDir, "name-order-$index.png")
            // The first photo is the largest: it would take the last name if names went by finish order.
            Bitmap.createBitmap(40 + (8 - index) * 60, 40, Bitmap.Config.ARGB_8888).run {
                file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            ImageInfo(MediaRef(Uri.fromFile(file).toString()))
        }
        port.maxParallelExports(batch)
        val outcomes = batch.reversed().map { info ->
            async(Dispatchers.Default) {
                info to port.exportOne(info, WaterMark.default, UserPreferences(ImageFormat.JPEG, 90))
            }
        }.awaitAll().toMap()
        val names = batch.map { info ->
            Uri.parse((outcomes.getValue(info) as ExportOutcome.Success).media.ref.value).lastPathSegment!!
        }
        assertEquals("no two photos share a file", batch.size, names.toSet().size)
        assertEquals(names.sorted(), names)
    }
}
