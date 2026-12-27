package me.rosuh.easywatermark.session

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Gainmap
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The export draws into the decoded photo, and a decoded Ultra HDR photo carries its gain map: written
 * back, it would brighten the watermark by what lies under it. From API 35 on the platform's Canvas
 * drops the gain map as well; `AndroidExportInPlacePixelTest` holds the case of API 34.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class UltraHdrExportInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun ultraHdrJpeg_isExportedWithoutItsGainmap_inEveryOrientation() = runBlocking {
        val port = AndroidExportPipelinePort(appContext = context)
        for (orientation in 1..8) {
            val source = ultraHdrJpeg(orientation)
            var output: Uri? = null
            try {
                assertTrue("fixture $orientation", BitmapFactory.decodeFile(source.path).hasGainmap())
                val outcome = port.exportOne(
                    ImageInfo(MediaRef(Uri.fromFile(source).toString())),
                    WaterMark.default.copy(text = "HDR"),
                    UserPreferences(ImageFormat.JPEG, 90),
                )
                assertTrue("$orientation: $outcome", outcome.isSuccess())
                output = Uri.parse((outcome as ExportOutcome.Success).media.ref.value)
                val exported = context.contentResolver.openInputStream(output).use { BitmapFactory.decodeStream(it) }!!
                assertFalse("orientation $orientation", exported.hasGainmap())
                val upright = if (orientation >= 5) HEIGHT to WIDTH else WIDTH to HEIGHT
                assertEquals(upright, exported.width to exported.height)
            } finally {
                output?.let { context.contentResolver.delete(it, null, null) }
                source.delete()
            }
        }
    }

    private fun ultraHdrJpeg(orientation: Int): File {
        val photo = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 120, 160)) }
        val gain = Bitmap.createBitmap(WIDTH / 2, HEIGHT / 2, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        photo.gainmap = Gainmap(gain).apply {
            setRatioMax(4f, 4f, 4f)
            displayRatioForFullHdr = 4f
        }
        return File(context.cacheDir, "ultra-hdr-$orientation.jpg").apply {
            outputStream().use { assertTrue(photo.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            ExifInterface(this).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
        }
    }

    private companion object {
        const val WIDTH = 160
        const val HEIGHT = 120
    }
}
