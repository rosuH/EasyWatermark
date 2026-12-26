package me.rosuh.easywatermark.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * Testmap `editor-preview-gestures` on a real Android device: the editor that a share opens, with
 * the Android host's own gesture cell raster and config writes (`AndroidEditorScreen`), not the
 * test doubles of the in-process `PreviewGestureUiTest`.
 *
 * Shares an owned photo into the editor (ACTION_SEND, as `e2e/setup/share_in.py` does), taps until
 * a watermark tile is selected (`previewWatermarkTarget`), then pinches out and twists two fingers
 * on it. The committed size and angle are read back from the persisted [WaterMarkRepository]: both
 * must have moved the way the fingers did. Maestro has no two-finger gesture, so the gate runs this
 * class as an `instrumented` entry of `e2e/journeys.json` on its own emulator.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29) // owned MediaStore insert without a storage permission
class PreviewGestureDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var automation: UiAutomation
    private var photo: Uri? = null

    @Before
    fun setUp() {
        automation = instrumentation.uiAutomation
        // Compose reports test tags as view ids (testTagsAsResourceId); the service must ask for them.
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
    }

    @After
    fun tearDown() {
        photo?.let { context.contentResolver.delete(it, null, null) }
    }

    @Test
    fun pinchAndTwistOnSelectedWatermark_persistLargerSizeAndNewAngle() {
        val repo = GlobalContext.get().get<WaterMarkRepository>()
        runBlocking {
            repo.updateText("EasyWatermark")
            repo.updateMarkMode(WatermarkMode.Text)
            repo.updateTileMode(WatermarkTileMode.REPEAT)
            repo.updateTextSize(START_SIZE)
            repo.updateDegree(START_DEGREE)
            repo.updateAlpha(255)
        }
        val before = runBlocking { repo.currentConfig() }
        photo = insertPhoto()
        context.startActivity(
            Intent(Intent.ACTION_SEND).apply {
                setClassName(context.packageName, "me.rosuh.easywatermark.ui.MainActivity")
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, photo)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            },
        )

        // The interactive preview exists only once the photo and its watermark overlay are live.
        val surface = assertNotNull(waitForTag("previewViewTarget", 30_000), "editor preview never became interactive")
        val bounds = boundsOf(surface)
        assertTrue("preview surface too small: $bounds", bounds.width() > 200 && bounds.height() > 200)

        assertTrue("no tap on the preview selected a watermark tile; on screen: ${visibleTags()}", selectWatermark(bounds))

        twoFingerGesture(bounds, scale = 2f, degrees = 30f)
        val after = waitForConfig(repo, 10_000) {
            it.textSize > before.textSize * 1.4f && angleBetween(it.degree, before.degree) > 10f
        }
        Log.i(TAG, "size ${before.textSize} -> ${after.textSize}, angle ${before.degree} -> ${after.degree}")
        assertTrue(
            "pinch-out did not grow the persisted size: ${before.textSize} -> ${after.textSize}",
            after.textSize > before.textSize * 1.4f,
        )
        assertTrue(
            "two-finger twist did not change the persisted angle: ${before.degree} -> ${after.degree}",
            angleBetween(after.degree, before.degree) > 10f,
        )
    }

    /**
     * Taps a grid of points, each well after the last (never a double tap), until a tile is
     * selected. Two passes: the first taps can land before the first frame's hit map is ready.
     */
    private fun selectWatermark(bounds: Rect): Boolean {
        repeat(2) {
            for (row in 1..7) {
                for (col in 1..7) {
                    val x = bounds.left + bounds.width() * col / 8f
                    val y = bounds.top + bounds.height() * row / 8f
                    tap(x, y)
                    if (waitForTag("previewWatermarkTarget", 1_200) != null) return true
                }
            }
        }
        return false
    }

    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        inject(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        inject(MotionEvent.obtain(down, down + 50, MotionEvent.ACTION_UP, x, y, 0))
    }

    /**
     * Two fingers on a line through the surface centre move apart by [scale] while the line turns by
     * [degrees] (clockwise on screen), in small steps like a real hand.
     */
    private fun twoFingerGesture(bounds: Rect, scale: Float, degrees: Float) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val r0 = min(bounds.width(), bounds.height()) * 0.12f
        val steps = 24
        val down = SystemClock.uptimeMillis()
        var time = down
        fun points(t: Float): Array<MotionEvent.PointerCoords> {
            val r = r0 * (1f + (scale - 1f) * t)
            val a = Math.toRadians((degrees * t).toDouble())
            val dx = (r * cos(a)).toFloat()
            val dy = (r * sin(a)).toFloat()
            return arrayOf(coords(cx - dx, cy - dy), coords(cx + dx, cy + dy))
        }
        val start = points(0f)
        inject(event(down, time, MotionEvent.ACTION_DOWN, arrayOf(start[0]), 1))
        time += 16
        inject(event(down, time, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), start, 2))
        for (i in 1..steps) {
            time += 16
            inject(event(down, time, MotionEvent.ACTION_MOVE, points(i / steps.toFloat()), 2))
        }
        val end = points(1f)
        time += 16
        inject(event(down, time, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), end, 2))
        time += 16
        inject(event(down, time, MotionEvent.ACTION_UP, arrayOf(end[0]), 1))
    }

    private fun coords(x: Float, y: Float) = MotionEvent.PointerCoords().apply {
        this.x = x; this.y = y; pressure = 1f; size = 1f
    }

    private fun event(
        down: Long,
        time: Long,
        action: Int,
        coords: Array<MotionEvent.PointerCoords>,
        count: Int,
    ): MotionEvent {
        val props = Array(count) { i ->
            MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        return MotionEvent.obtain(
            down, time, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
    }

    private fun inject(event: MotionEvent) {
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue("input event was not injected: $event", automation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }

    private fun waitForTag(tag: String, timeoutMs: Long): AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        do {
            automation.rootInActiveWindow?.let { root -> find(root, tag)?.let { return it } }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        return null
    }

    private fun find(node: AccessibilityNodeInfo, tag: String): AccessibilityNodeInfo? {
        if (node.viewIdResourceName == tag) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, tag)?.let { return it }
        }
        return null
    }

    private fun visibleTags(): List<String> {
        val tags = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo) {
            node.viewIdResourceName?.let(tags::add)
            for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
        }
        automation.rootInActiveWindow?.let(::walk)
        return tags
    }

    private fun boundsOf(node: AccessibilityNodeInfo) = Rect().also { node.getBoundsInScreen(it) }

    private fun waitForConfig(repo: WaterMarkRepository, timeoutMs: Long, done: (WaterMark) -> Boolean): WaterMark {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var config = runBlocking { repo.currentConfig() }
        while (!done(config) && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(200)
            config = runBlocking { repo.currentConfig() }
        }
        return config
    }

    /** Smallest angle between two headings, in degrees (0..180). */
    private fun angleBetween(a: Float, b: Float): Float {
        val d = abs(((a - b) % 360f + 360f) % 360f)
        return min(d, 360f - d)
    }

    /** A 1200x900 JPEG of mid-tone blocks in Pictures/EWM-Gesture, owned by the app (no permission needed). */
    private fun insertPhoto(): Uri {
        val bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        val tones = intArrayOf(0xFF7A8FA6.toInt(), 0xFF9C8A6E.toInt(), 0xFF6E9C7A.toInt(), 0xFF8E7A9C.toInt())
        for (row in 0 until 3) for (col in 0 until 4) {
            paint.color = tones[(row + col) % tones.size]
            canvas.drawRect(col * 300f, row * 300f, (col + 1) * 300f, (row + 1) * 300f, paint)
        }
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        bitmap.recycle()
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ewm-gesture-${SystemClock.uptimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/EWM-Gesture")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = assertNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values), "MediaStore insert failed")
        resolver.openOutputStream(uri)!!.use { it.write(jpeg) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    private fun <T : Any> assertNotNull(value: T?, message: String): T {
        assertNotNull(message, value)
        return value!!
    }

    private companion object {
        const val START_SIZE = 30f
        const val START_DEGREE = 0f
        const val TAG = "PreviewGestureDeviceTest"
    }
}
