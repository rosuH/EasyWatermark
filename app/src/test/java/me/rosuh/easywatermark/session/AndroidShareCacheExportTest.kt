package me.rosuh.easywatermark.session

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.ui.ShareIntents
import me.rosuh.easywatermark.utils.FileUtils.Companion.outPutFolderName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ADR-0050 share without saving on the export port: same render and encode, written to the
 * app-private share cache, handed out by FileProvider, nothing in MediaStore or under Pictures,
 * no EXIF; failure leaves no file. Plus the share intent for one and several outputs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidShareCacheExportTest {

    private val app: Application = RuntimeEnvironment.getApplication()

    /** FileProvider keeps its roots in a static, but Robolectric gives each test a new cacheDir. */
    @Before
    fun clearFileProviderPathStrategyCache() {
        val cacheField = FileProvider::class.java.getDeclaredField("sCache")
        cacheField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (cacheField.get(null) as MutableMap<*, *>).clear()
    }

    private fun source(name: String): ImageInfo {
        val f = File(app.cacheDir, name)
        f.outputStream().use { out ->
            val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.rgb(20, 40, 80))
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
        }
        return ImageInfo(uri = MediaRef(Uri.fromFile(f).toString()), width = 64, height = 48)
    }

    private val config = WaterMark.default.copy(text = "share", textSize = 18f, markMode = WatermarkMode.Text)

    private fun shareStore() = ShareCacheStore.inCacheDir(app.cacheDir)

    private fun mediaRowCount(): Int {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return app.contentResolver.query(collection, arrayOf(MediaStore.Images.Media._ID), null, null, null)
            .use { it?.count ?: 0 }
    }

    private fun picturesFiles(): List<String> {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), outPutFolderName)
        return dir.listFiles()?.map { it.name }.orEmpty()
    }

    private fun port(hooks: AndroidExportPipelinePort.PersistenceHooks = AndroidExportPipelinePort.PersistenceHooks.Default) =
        AndroidExportPipelinePort(
            appContext = app,
            hooks = hooks,
            target = { ExportTarget.ShareCache },
            shareCache = shareStore(),
        )

    /** JPEG segments before the image data; APP1 (0xFFE1) would carry EXIF. */
    private fun jpegMarkers(bytes: ByteArray): List<Int> {
        val markers = mutableListOf<Int>()
        var i = 2
        while (i + 3 < bytes.size && bytes[i] == 0xFF.toByte()) {
            val marker = bytes[i + 1].toInt() and 0xFF
            markers += marker
            if (marker == 0xDA) break
            val len = ((bytes[i + 2].toInt() and 0xFF) shl 8) or (bytes[i + 3].toInt() and 0xFF)
            i += 2 + len
        }
        return markers
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun qPlus_shareCache_writesPrivateFile_noGalleryRow_noExif() = runBlocking {
        val rowsBefore = mediaRowCount()
        val result = port().exportOne(source("share-src-q.png"), config, UserPreferences(ImageFormat.JPEG, 80))
        assertTrue(result.isSuccess())
        val media = (result as ExportOutcome.Success).media
        val uri = Uri.parse(media.ref.value)
        assertEquals("content", uri.scheme)
        assertEquals("${BuildConfig.APPLICATION_ID}.fileprovider", uri.authority)
        assertTrue(uri.path!!.startsWith("/share_exports/ewm_"))
        assertEquals("no MediaStore row", rowsBefore, mediaRowCount())
        val files = shareStore().dir.listFiles()!!.filter { it.name.endsWith(".jpg") }
        assertTrue(files.any { uri.lastPathSegment == it.name })
        val bytes = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assertEquals(media.byteCount, bytes.size.toLong())
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0xD8, bytes[1].toInt() and 0xFF)
        assertFalse("no EXIF (APP1) in the shared JPEG", 0xE1 in jpegMarkers(bytes))
    }

    @Test
    @Config(sdk = [28], application = Application::class)
    fun preQ_shareCache_writesNothingUnderPictures() = runBlocking {
        val before = picturesFiles()
        val result = port().exportOne(source("share-src-28.png"), config, UserPreferences(ImageFormat.PNG, 100))
        assertTrue(result.isSuccess())
        assertEquals(before, picturesFiles())
        val uri = Uri.parse((result as ExportOutcome.Success).media.ref.value)
        assertTrue(File(shareStore().dir, uri.lastPathSegment!!).length() > 0)
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun encodeFailure_leavesNoShareFile() = runBlocking {
        val before = shareStore().dir.listFiles()?.size ?: 0
        val result = port(AndroidExportPipelinePort.PersistenceHooks(compress = { _, _, _, _ -> false }))
            .exportOne(source("share-src-fail.png"), config, UserPreferences(ImageFormat.PNG, 100))
        assertTrue(result.isFailure())
        assertTrue((result as ExportOutcome.Failure).failure is ExportFailure.Encode)
        assertEquals(before, shareStore().dir.listFiles()?.size ?: 0)
    }

    /** Photos of one share run are written at the same time: a file each, named in batch order. */
    @Test
    @Config(sdk = [34], application = Application::class)
    fun photosWrittenAtTheSameTime_getTheirOwnFile_namedInBatchOrder() = runBlocking {
        // Robolectric's native graphics can deadlock when two threads are the first to use them.
        port().exportOne(source("share-src-first.png"), config, UserPreferences(ImageFormat.PNG, 100))
        val rowsBefore = mediaRowCount()
        val default = AndroidExportPipelinePort.PersistenceHooks.Default
        val writing = CountDownLatch(3)
        val port = port(
            AndroidExportPipelinePort.PersistenceHooks(
                compress = { bitmap, format, quality, out ->
                    writing.countDown()
                    assertTrue("all three are being written", writing.await(10, TimeUnit.SECONDS))
                    default.compress(bitmap, format, quality, out)
                },
            ),
        )
        val photos = List(3) { source("share-src-parallel-$it.png") }
        port.maxParallelExports(photos)
        // The last photo starts first.
        val outcomes = photos.reversed().map { photo ->
            async(Dispatchers.Default) { port.exportOne(photo, config, UserPreferences(ImageFormat.JPEG, 80)) }
        }.awaitAll().reversed()
        val names = outcomes.map { Uri.parse((it as ExportOutcome.Success).media.ref.value).lastPathSegment!! }
        assertEquals(3, names.toSet().size)
        assertEquals(names.sorted(), names)
        outcomes.zip(names).forEach { (outcome, name) ->
            assertEquals((outcome as ExportOutcome.Success).media.byteCount, File(shareStore().dir, name).length())
        }
        assertEquals("no MediaStore row", rowsBefore, mediaRowCount())
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun cancelWhileWriting_leavesNoShareFile() = runBlocking {
        val before = shareStore().dir.listFiles()?.size ?: 0
        val writing = CompletableDeferred<Unit>()
        val port = port(
            AndroidExportPipelinePort.PersistenceHooks(
                compress = { _, _, _, out ->
                    out.write(1)
                    writing.complete(Unit)
                    awaitCancellation()
                },
            ),
        )
        var outcome: ExportOutcome? = null
        val job = launch(Dispatchers.Default) {
            outcome = port.exportOne(source("share-src-cancel.png"), config, UserPreferences(ImageFormat.PNG, 100))
        }
        writing.await()
        job.cancelAndJoin()
        assertNull("a cancelled photo has no outcome", outcome)
        assertEquals(before, shareStore().dir.listFiles()?.size ?: 0)
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun galleryTarget_isUnchanged() = runBlocking {
        val rowsBefore = mediaRowCount()
        val result = AndroidExportPipelinePort(appContext = app, shareCache = shareStore())
            .exportOne(source("share-src-gallery.png"), config, UserPreferences(ImageFormat.PNG, 100))
        assertTrue(result.isSuccess())
        assertEquals(rowsBefore + 1, mediaRowCount())
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun shareIntent_oneVsSeveral_grantsEveryUri() {
        assertNull(ShareIntents.build(emptyList()))
        val a = Uri.parse("content://${BuildConfig.APPLICATION_ID}.fileprovider/share_exports/ewm_1.jpg")
        val b = Uri.parse("content://${BuildConfig.APPLICATION_ID}.fileprovider/share_exports/ewm_2.jpg")

        val one = ShareIntents.build(listOf(a))!!
        assertEquals(Intent.ACTION_SEND, one.action)
        assertEquals(a, one.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(1, one.clipData!!.itemCount)
        assertTrue(one.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

        val two = ShareIntents.build(listOf(a, b))!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, two.action)
        assertEquals(listOf(a, b), two.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertNotNull(two.clipData)
        assertEquals(listOf(a, b), (0 until two.clipData!!.itemCount).map { two.clipData!!.getItemAt(it).uri })
        assertEquals("image/*", two.type)
        assertTrue(two.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    /** The host starts the system share sheet, not the bare send intent (no "Just once / Always"). */
    @Test
    @Config(sdk = [34], application = Application::class)
    fun shareChooser_wrapsTheSendIntent_andKeepsTheGrantForEveryUri() {
        assertNull(ShareIntents.chooser(emptyList()))
        val a = Uri.parse("content://${BuildConfig.APPLICATION_ID}.fileprovider/share_exports/ewm_1.jpg")
        val b = Uri.parse("content://${BuildConfig.APPLICATION_ID}.fileprovider/share_exports/ewm_2.jpg")
        for (uris in listOf(listOf(a), listOf(a, b))) {
            val chooser = ShareIntents.chooser(uris)!!
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
            assertEquals(uris, (0 until chooser.clipData!!.itemCount).map { chooser.clipData!!.getItemAt(it).uri })
            val target = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
            assertEquals(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE, target.action)
            assertEquals("image/*", target.type)
            assertTrue(target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, target.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
            assertEquals(uris, (0 until target.clipData!!.itemCount).map { target.clipData!!.getItemAt(it).uri })
        }
    }
}
