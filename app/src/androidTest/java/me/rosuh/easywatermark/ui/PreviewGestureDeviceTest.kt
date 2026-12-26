package me.rosuh.easywatermark.ui

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
 * class as an `instrumented` entry of `e2e/journeys.json`, on droidsim or its own emulator.
 */
@RunWith(AndroidJUnit4::class)
class PreviewGestureDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var ui: DeviceUi
    private var photo: DevicePhoto? = null

    @Before
    fun setUp() {
        ui = DeviceUi(instrumentation)
    }

    @After
    fun tearDown() {
        photo?.delete()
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
        photo = DevicePhoto(context).also { it.shareIntoEditor() }

        // The interactive preview exists only once the photo and its watermark overlay are live.
        val surface = assertNotNull(ui.waitForTag("previewViewTarget", DeviceUi.OPEN_MS), "editor preview never became interactive")
        val bounds = ui.boundsOf(surface)
        assertTrue("preview surface too small: $bounds", bounds.width() > 200 && bounds.height() > 200)

        assertTrue("no tap on the preview selected a watermark tile; on screen: ${ui.visibleTags()}", selectWatermark(bounds))

        twoFingerGesture(bounds, scale = 2f, degrees = 30f)
        val after = waitForConfig(repo, DeviceUi.RESPONSE_MS) {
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
                    ui.tap(x, y)
                    if (ui.waitForTag("previewWatermarkTarget", 1_200) != null) return true
                }
            }
        }
        return false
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
        ui.inject(event(down, time, MotionEvent.ACTION_DOWN, arrayOf(start[0]), 1))
        time += 16
        ui.inject(event(down, time, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), start, 2))
        for (i in 1..steps) {
            time += 16
            ui.inject(event(down, time, MotionEvent.ACTION_MOVE, points(i / steps.toFloat()), 2))
        }
        val end = points(1f)
        time += 16
        ui.inject(event(down, time, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), end, 2))
        time += 16
        ui.inject(event(down, time, MotionEvent.ACTION_UP, arrayOf(end[0]), 1))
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
