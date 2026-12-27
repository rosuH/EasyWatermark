package me.rosuh.easywatermark.utils.bitmap

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderNode
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.BaseHeight
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.BaseWidth
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.Quadrant
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.brightestQuadrant
import me.rosuh.easywatermark.utils.bitmap.AndroidExifTestFixture.jpegWithOrientation

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BitmapUtilsTest {

    @Test
    fun fullResolutionDecode_usesCallerResolver_andTreatsMissingOrInvalidExifAsNormal() = runBlocking {
        val app: Application = RuntimeEnvironment.getApplication()
        val source = File(app.cacheDir, "b3-plain-source.png").apply {
            outputStream().use { output ->
                Bitmap.createBitmap(9, 7, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.BLUE)
                }.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
        }

        val result = decodeBitmapFromUri(app.contentResolver, Uri.fromFile(source))

        assertTrue(result.isSuccess())
        val decoded = result.data?.bitmap
        assertNotNull(decoded)
        assertEquals(9, decoded!!.width)
        assertEquals(7, decoded.height)

        val invalidExifSource = File(app.cacheDir, "b3-invalid-orientation.jpg").apply {
            writeBytes(jpegWithOrientation(orientation = 9))
        }
        val invalidExifResult = decodeBitmapFromUri(
            app.contentResolver,
            Uri.fromFile(invalidExifSource),
        )
        val invalidExifBitmap = invalidExifResult.data?.bitmap

        assertTrue(invalidExifResult.isSuccess())
        assertNotNull(invalidExifBitmap)
        assertEquals(BaseWidth, invalidExifBitmap!!.width)
        assertEquals(BaseHeight, invalidExifBitmap.height)
        assertEquals(Quadrant.TopLeft, brightestQuadrant(invalidExifBitmap))
    }

    @Test
    @Config(sdk = [23], application = Application::class)
    fun api23_exifInterfaceInputStream_readsOrientationTags1Through8() {
        assertExifFixtureTagsReadable()
    }

    @Test
    @Config(sdk = [24], application = Application::class)
    fun api24_exifInterfaceInputStream_readsOrientationTags1Through8() {
        assertExifFixtureTagsReadable()
    }

    @Test
    @Config(sdk = [28], application = Application::class)
    fun api28_fullResolutionDecode_bakesExifOrientations1Through8() = runBlocking {
        assertFullResolutionOrientations(1..8)
    }

    @Test
    @Config(sdk = [29], application = Application::class)
    fun api29_fullResolutionDecode_bakesExifOrientations1Through8() = runBlocking {
        assertFullResolutionOrientations(1..8)
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun api34_fullResolutionDecode_bakesExifOrientations1Through8() = runBlocking {
        assertFullResolutionOrientations(1..8)
    }

    @Test
    fun sampledDecode_swapsBoundsOnlyForOrientations5Through8() {
        val app: Application = RuntimeEnvironment.getApplication()
        val expectedUnswappedQuadrants = mapOf(
            1 to Quadrant.TopLeft,
            2 to Quadrant.TopRight,
            3 to Quadrant.BottomRight,
            4 to Quadrant.BottomLeft,
        )
        expectedUnswappedQuadrants.forEach { (orientation, expectedQuadrant) ->
            val source = File(app.cacheDir, "b3-sampled-orientation-$orientation.jpg").apply {
                writeBytes(jpegWithOrientation(orientation, width = 512, height = 128))
            }
            val notSwapped = decodeSampledBitmapFromResourceSync(
                resolver = app.contentResolver,
                uri = Uri.fromFile(source),
                reqWidth = 20,
                reqHeight = 80,
            ).data!!

            assertEquals(
                "orientation $orientation must not swap sampling bounds",
                16,
                notSwapped.inSample,
            )
            assertEquals("orientation $orientation width", 32, notSwapped.bitmap.width)
            assertEquals("orientation $orientation height", 8, notSwapped.bitmap.height)
            assertEquals(
                "orientation $orientation sampled quadrant",
                expectedQuadrant,
                brightestQuadrant(notSwapped.bitmap),
            )
        }
        val expectedQuadrants = mapOf(
            5 to Quadrant.TopLeft,
            6 to Quadrant.TopRight,
            7 to Quadrant.BottomRight,
            8 to Quadrant.BottomLeft,
        )
        expectedQuadrants.forEach { (orientation, expectedQuadrant) ->
            val source = File(app.cacheDir, "b3-sampled-orientation-$orientation.jpg").apply {
                writeBytes(
                    jpegWithOrientation(
                        orientation = orientation,
                        width = 512,
                        height = 128,
                    ),
                )
            }
            val swapped = decodeSampledBitmapFromResourceSync(
                resolver = app.contentResolver,
                uri = Uri.fromFile(source),
                reqWidth = 20,
                reqHeight = 80,
            ).data!!

            assertEquals("orientation $orientation must swap sampling bounds", 4, swapped.inSample)
            assertEquals("orientation $orientation width", 32, swapped.bitmap.width)
            assertEquals("orientation $orientation height", 128, swapped.bitmap.height)
            assertEquals(
                "orientation $orientation sampled quadrant",
                expectedQuadrant,
                brightestQuadrant(swapped.bitmap),
            )
        }
    }

    private fun assertExifFixtureTagsReadable() {
        for (orientation in 1..8) {
            val parsedOrientation = ExifInterface(
                ByteArrayInputStream(jpegWithOrientation(orientation)),
            ).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
            assertEquals("orientation $orientation fixture tag", orientation, parsedOrientation)
        }
    }

    private suspend fun assertFullResolutionOrientations(orientations: Iterable<Int>) {
        val expected = mapOf(
            1 to Triple(BaseWidth, BaseHeight, Quadrant.TopLeft),
            2 to Triple(BaseWidth, BaseHeight, Quadrant.TopRight),
            3 to Triple(BaseWidth, BaseHeight, Quadrant.BottomRight),
            4 to Triple(BaseWidth, BaseHeight, Quadrant.BottomLeft),
            5 to Triple(BaseHeight, BaseWidth, Quadrant.TopLeft),
            6 to Triple(BaseHeight, BaseWidth, Quadrant.TopRight),
            7 to Triple(BaseHeight, BaseWidth, Quadrant.BottomRight),
            8 to Triple(BaseHeight, BaseWidth, Quadrant.BottomLeft),
        )
        val app: Application = RuntimeEnvironment.getApplication()

        orientations.forEach { orientation ->
            val contract = checkNotNull(expected[orientation])
            val fixture = jpegWithOrientation(orientation)
            val source = File(app.cacheDir, "b3-orientation-$orientation.jpg").apply {
                writeBytes(fixture)
            }

            val result = decodeBitmapFromUri(app.contentResolver, Uri.fromFile(source))
            val decoded = result.data?.bitmap

            assertTrue("orientation $orientation must decode", result.isSuccess())
            assertNotNull("orientation $orientation must return pixels", decoded)
            assertEquals("orientation $orientation width", contract.first, decoded!!.width)
            assertEquals("orientation $orientation height", contract.second, decoded.height)
            assertEquals(
                "orientation $orientation bright quadrant",
                contract.third,
                brightestQuadrant(decoded),
            )
        }
    }

    @Test
    fun probeUprightSize_readsPngBoundsWithoutFullDecode() {
        val app: Application = RuntimeEnvironment.getApplication()
        val source = File(app.cacheDir, "probe-bounds.png").apply {
            outputStream().use { output ->
                Bitmap.createBitmap(9, 7, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.BLUE)
                }.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
        }

        val (width, height) = probeUprightSize(app.contentResolver, Uri.fromFile(source))

        assertEquals(9, width)
        assertEquals(7, height)
    }

    /** The export list shows this size before the export and the decoded one after it: they must agree. */
    @Test
    fun probeUprightSize_matchesTheDecodeForExifOrientations1Through8() = runBlocking {
        val app: Application = RuntimeEnvironment.getApplication()
        for (orientation in 1..8) {
            val source = File(app.cacheDir, "probe-orientation-$orientation.jpg").apply {
                writeBytes(jpegWithOrientation(orientation))
            }

            val probed = probeUprightSize(app.contentResolver, Uri.fromFile(source))

            val upright = if (orientation in 5..8) BaseHeight to BaseWidth else BaseWidth to BaseHeight
            assertEquals("orientation $orientation", upright, probed)
            val decoded = decodeBitmapFromUri(app.contentResolver, Uri.fromFile(source)).data!!.bitmap
            assertEquals("orientation $orientation decode", decoded.width to decoded.height, probed)
        }
    }

    @Test
    fun previewSampleSize_fitsPaneWithoutKeepingUnusedShortEdgePixels() {
        assertEquals(2, calculateInSampleSize(1080, 3500, 1012, 1330))
        // Source already smaller than the pane must not force a subsample.
        assertEquals(1, calculateInSampleSize(800, 600, 1012, 1330))
    }

    @Test
    fun previewSampleSize_stillPowerOfTwoWhenBothHalvesExceedPane() {
        assertEquals(2, calculateInSampleSize(4000, 3000, 1012, 1330))
    }

    @Test
    fun previewSampleSize_boundsPanoramasAndHandlesIntegerLimit() {
        assertEquals(32, calculateInSampleSize(49861, 1350, 1012, 1330))
        assertEquals(32, calculateInSampleSize(1350, 49861, 1330, 1012))
        assertEquals(1, calculateInSampleSize(2023, 2659, 1012, 1330))
        assertEquals(2, calculateInSampleSize(2024, 2660, 1012, 1330))
        assertEquals(1 shl 30, calculateInSampleSize(Int.MAX_VALUE, 1, 1, 1))
        assertEquals(1 shl 30, calculateInSampleSize(1, Int.MAX_VALUE, 1, 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun previewSampleSize_rejectsZeroPaneWidth() {
        calculateInSampleSize(49861, 1350, 0, 1330)
    }

    @Test(expected = IllegalArgumentException::class)
    fun previewSampleSize_rejectsNegativePaneHeight() {
        calculateInSampleSize(49861, 1350, 1012, -1)
    }

    @Test
    fun previewSampleSize_capsExceedingCanvasSafeBounds() {
        assertEquals(2, calculateInSampleSize(6000, 6000, 3500, 3500))
        assertEquals(1, calculateInSampleSize(4096, 4096, 4096, 4096))
        assertEquals(2, calculateInSampleSize(4097, 4097, 4097, 4097))
        assertEquals(64, calculateInSampleSize(1080, 200_000, 1080, 100_000))
    }

    /** The warm-up asks with the probed size: 512 x 128 is stored, orientation 6 is decoded as 128 x 512. */
    @Test
    fun maxSampledFrameBytes_isNeverLessThanTheDecodedFrame() {
        val app: Application = RuntimeEnvironment.getApplication()
        for (orientation in listOf(1, 6)) {
            val source = File(app.cacheDir, "frame-bytes-$orientation.jpg").apply {
                writeBytes(jpegWithOrientation(orientation, width = 512, height = 128))
            }
            val decoded = decodePreviewSourceBypassingCache(app.contentResolver, Uri.fromFile(source), 20, 80).data!!.bitmap
            val (width, height) = probeUprightSize(app.contentResolver, Uri.fromFile(source))
            val estimate = maxSampledFrameBytes(width, height, 20, 80)
            assertTrue("$orientation: ${decoded.allocationByteCount} > $estimate", decoded.allocationByteCount <= estimate)
            if (orientation == 6) assertEquals(decoded.allocationByteCount.toLong(), estimate)
        }
        // The size bucket of this pane (1440) would say 1085 x 1440.
        assertEquals(1536L * 2040 * 4, maxSampledFrameBytes(3072, 4080, 950, 1400))
        // Not known yet: no photo of any size gets a larger frame.
        val unknown = maxSampledFrameBytes(0, 0, 950, 1400)
        for (width in 100..9000 step 89) for (height in 100..9000 step 97) {
            assertTrue("$width x $height", maxSampledFrameBytes(width, height, 950, 1400) <= unknown)
        }
    }

    @Test
    fun clampBitmapForCanvas_clampsRgbaF16AndOversizedBitmapForRecordingCanvas() {
        val small = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        assertSame(small, clampBitmapForCanvas(small))
        small.recycle()

        val wideGamutOversized = Bitmap.createBitmap(4000, 4000, Bitmap.Config.RGBA_F16)
        assertTrue(wideGamutOversized.allocationByteCount.toLong() > MAX_CANVAS_SAFE_BITMAP_BYTES)
        val clampedWide = clampBitmapForCanvas(wideGamutOversized)
        assertTrue(wideGamutOversized.isRecycled)
        assertEquals(Bitmap.Config.ARGB_8888, clampedWide.config)
        assertTrue(clampedWide.width <= MAX_CANVAS_SAFE_EDGE_PX)
        assertTrue(clampedWide.height <= MAX_CANVAS_SAFE_EDGE_PX)
        assertTrue(clampedWide.allocationByteCount.toLong() <= MAX_CANVAS_SAFE_BITMAP_BYTES)
        assertDrawableOnRecordingCanvas("test-f16", clampedWide)
        clampedWide.recycle()

        val oversized = Bitmap.createBitmap(4500, 6000, Bitmap.Config.ARGB_8888)
        val clampedOversized = clampBitmapForCanvas(oversized)
        assertTrue(oversized.isRecycled)
        assertTrue(clampedOversized.width <= MAX_CANVAS_SAFE_EDGE_PX)
        assertTrue(clampedOversized.height <= MAX_CANVAS_SAFE_EDGE_PX)
        assertTrue(clampedOversized.allocationByteCount.toLong() <= MAX_CANVAS_SAFE_BITMAP_BYTES)
        assertDrawableOnRecordingCanvas("test-oversized", clampedOversized)
        clampedOversized.recycle()
    }

    private fun assertDrawableOnRecordingCanvas(name: String, bitmap: Bitmap) {
        val node = RenderNode(name)
        val canvas = node.beginRecording(1080, 1920)
        try {
            canvas.drawBitmap(bitmap, 0f, 0f, null)
        } finally {
            node.endRecording()
            node.discardDisplayList()
        }
    }

    @Test
    fun sampledDecodeFailureReturnsFailureInsteadOfCachingNull() = runBlocking {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val result = decodeSampledBitmapFromResource(
            resolver,
            Uri.parse("content://me.rosuh.easywatermark.test/missing-image.jpg"),
            reqWidth = 320,
            reqHeight = 240,
        )

        assertTrue(result.isFailure())
    }

}
