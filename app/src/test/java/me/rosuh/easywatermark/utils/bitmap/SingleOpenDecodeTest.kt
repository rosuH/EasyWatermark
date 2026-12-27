package me.rosuh.easywatermark.utils.bitmap

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.app.Application
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.Quadrant
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.brightestQuadrant
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.jpegWithOrientation
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** EXIF, bounds and pixels come from one open where the provider hands out a seekable file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SingleOpenDecodeTest {

    /**
     * `content://AUTHORITY/file/…` is a whole file; `/inside/…` starts [PADDING] bytes into a larger one,
     * which, like a pipe, cannot be rewound to the start of the image.
     */
    class CountingProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
            opens.incrementAndGet()
            val padding = if (uri.pathSegments[0] == "inside") PADDING else 0
            val file = File(context!!.cacheDir, "provider-${uri.lastPathSegment}-$padding").apply {
                if (!exists()) writeBytes(ByteArray(padding) + image)
            }
            return AssetFileDescriptor(
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
                padding.toLong(),
                image.size.toLong(),
            )
        }

        override fun getType(uri: Uri): String = "image/jpeg"
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0
    }

    private val app: Application = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Robolectric.buildContentProvider(CountingProvider::class.java)
            .create(ProviderInfo().apply { authority = AUTHORITY })
        opens.set(0)
        image = jpegWithOrientation(orientation = 6, width = 512, height = 128)
        BitmapCache.evictAll()
    }

    @Test
    fun seekableFile_isOpenedOnce() = runBlocking {
        val uri = Uri.parse("content://$AUTHORITY/file/a.jpg")

        val sampled = decodeSampledBitmapFromResourceSync(app.contentResolver, uri, 20, 80).data!!
        assertEquals(1, opens.get())
        assertEquals(4, sampled.inSample)
        assertUpright(32, 128, sampled.bitmap)

        opens.set(0)
        val full = decodeBitmapFromUri(app.contentResolver, uri).data!!
        assertEquals(1, opens.get())
        assertUpright(128, 512, full.bitmap)
        assertTrue("the export draws into it", full.bitmap.isMutable)
    }

    @Test
    fun descriptorThatCannotBeRewound_isReadAgain() = runBlocking {
        val uri = Uri.parse("content://$AUTHORITY/inside/b.jpg")

        val sampled = decodeSampledBitmapFromResourceSync(app.contentResolver, uri, 20, 80).data!!
        assertEquals("EXIF, bounds, pixels", 3, opens.get())
        assertEquals(4, sampled.inSample)
        assertUpright(32, 128, sampled.bitmap)

        opens.set(0)
        assertUpright(128, 512, decodeBitmapFromUri(app.contentResolver, uri).data!!.bitmap)
        assertEquals("EXIF, pixels", 2, opens.get())
    }

    @Test
    fun batchIcon_isDecodedOncePerSampleSize() = runBlocking {
        val uri = Uri.parse("content://$AUTHORITY/file/icon.jpg")
        suspend fun icon(width: Int, height: Int) =
            decodeSampledBitmapFromResource(app.contentResolver, uri, width, height).data!!.bitmap

        // Photos of different sizes at once, all larger than the icon.
        val shared = List(6) { i -> async(Dispatchers.Default) { icon(4000 + i, 3000 + i) } }.awaitAll()
        assertEquals(1, opens.get())
        shared.forEach { assertSame(shared.first(), it) }

        val sampled = icon(20, 80)
        assertNotSame("a small photo still gets the sampled icon", shared.first(), sampled)
        assertUpright(32, 128, sampled)
        assertSame(shared.first(), icon(2000, 2000))
        assertEquals(2, opens.get())
    }

    private fun assertUpright(width: Int, height: Int, bitmap: Bitmap) {
        assertEquals(width to height, bitmap.width to bitmap.height)
        assertEquals(Quadrant.TopRight, brightestQuadrant(bitmap))
    }

    private companion object {
        const val AUTHORITY = "me.rosuh.easywatermark.test.counting"
        const val PADDING = 64
        val opens = AtomicInteger()
        var image = ByteArray(0)
    }
}
