package me.rosuh.easywatermark.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * The Android app's own screens on a real Android runtime (ADR-0049): the launch screen, a shared
 * photo that opens the editor with its watermark painted, the five editor tools, and Tile > Single.
 * Everything stays in the app's process, so the gate runs it on droidsim as an `instrumented` entry
 * of `e2e/journeys.json`; it passes on the emulator too.
 *
 * The watermark is asserted on screen pixels: its text is [MARK_COLOR], a colour that neither the
 * photo nor the editor uses.
 */
@RunWith(AndroidJUnit4::class)
class EditorSmokeDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val repo get() = GlobalContext.get().get<WaterMarkRepository>()
    private lateinit var ui: DeviceUi
    private var photo: DevicePhoto? = null

    @Before
    fun setUp() {
        ui = DeviceUi(instrumentation)
        runBlocking {
            repo.updateText("EasyWatermark")
            repo.updateMarkMode(WatermarkMode.Text)
            repo.updateTileMode(WatermarkTileMode.REPEAT)
            repo.updateColor(MARK_COLOR)
            repo.updateTextSize(30f)
            repo.updateDegree(0f)
            repo.updateAlpha(255)
        }
    }

    @After
    fun tearDown() {
        photo?.delete()
    }

    @Test
    fun launch_showsThePickButton() {
        context.startActivity(
            Intent(Intent.ACTION_MAIN).apply {
                setClassName(context.packageName, "me.rosuh.easywatermark.ui.MainActivity")
                addCategory(Intent.CATEGORY_LAUNCHER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            },
        )
        val button = require("launchPickImageButton", DeviceUi.OPEN_MS)
        assertTrue("the pick button is not enabled", button.isEnabled)
        assertTrue("the pick button has no size: ${ui.boundsOf(button)}", !ui.boundsOf(button).isEmpty)
    }

    @Test
    fun sharedPhoto_opensTheEditorWithTheWatermarkTiledOverIt() {
        val preview = openEditor()
        val mark = waitForMark(preview) { it.quadrants.min() >= MIN_QUADRANT_PIXELS }
        assertTrue("the watermark is not painted over the whole photo: $mark", mark.quadrants.min() >= MIN_QUADRANT_PIXELS)
    }

    @Test
    fun everyEditorTool_opensItsOwnPanel() {
        openEditor()
        // Starts and ends on Content, so each panel is opened by a tap, the initial one too.
        for (tool in listOf("font", "color", "adjust", "tile", "content")) {
            tap("editorTool-$tool")
            require("editorPanel-$tool", DeviceUi.RESPONSE_MS)
            val others = TOOLS.filter { it != tool }.map { "editorPanel-$it" }
            assertTrue("panels still open beside editorPanel-$tool: ${ui.visibleTags()}", waitUntil(DeviceUi.RESPONSE_MS) { ui.visibleTags().none(others::contains) })
        }
    }

    @Test
    fun tileSingle_leavesOneWatermarkInThePreview() {
        val preview = openEditor()
        val tiled = waitForMark(preview) { it.quadrants.min() >= MIN_QUADRANT_PIXELS }
        assertTrue("the watermark is not tiled to begin with: $tiled", tiled.quadrants.min() >= MIN_QUADRANT_PIXELS)

        tap("editorTool-tile")
        require("editorPanel-tile", DeviceUi.RESPONSE_MS)
        tap("editorPanel-tile-mode-single")

        fun one(mark: Mark) = mark.pixels >= MIN_QUADRANT_PIXELS && mark.pixels < tiled.pixels / 2 &&
            mark.box.height() < tiled.box.height() / 2
        val single = waitForMark(preview, ::one)
        Log.i(TAG, "tiled $tiled -> single $single")
        assertTrue("Tile > Single did not leave one watermark: $tiled -> $single", one(single))
        assertEquals(WatermarkTileMode.CLAMP, runBlocking { repo.currentConfig() }.tileMode)
    }

    /** Shares the photo into the editor; the interactive preview exists only once photo and overlay are live. */
    private fun openEditor(): Rect {
        photo = DevicePhoto(context).also { it.shareIntoEditor() }
        val bounds = ui.boundsOf(require("previewViewTarget", DeviceUi.OPEN_MS))
        assertTrue("preview surface too small: $bounds", bounds.width() > 200 && bounds.height() > 200)
        return bounds
    }

    private fun require(tag: String, timeoutMs: Long): AccessibilityNodeInfo =
        ui.waitForTag(tag, timeoutMs) ?: throw AssertionError("$tag never appeared; on screen: ${ui.visibleTags()}")

    private fun tap(tag: String) {
        val bounds = ui.boundsOf(require(tag, DeviceUi.RESPONSE_MS))
        ui.tap(bounds.exactCenterX(), bounds.exactCenterY())
    }

    private fun waitUntil(timeoutMs: Long, done: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!done()) {
            if (SystemClock.uptimeMillis() > deadline) return false
            SystemClock.sleep(100)
        }
        return true
    }

    /** The [MARK_COLOR] pixels of an area: how many, their bounding box, and how many in each quadrant. */
    private data class Mark(val pixels: Int, val box: Rect, val quadrants: List<Int>)

    private fun waitForMark(area: Rect, done: (Mark) -> Boolean): Mark {
        var mark = markIn(area)
        waitUntil(DeviceUi.RESPONSE_MS) { done(mark) || run { mark = markIn(area); done(mark) } }
        return mark
    }

    private fun markIn(area: Rect): Mark {
        val shot = ui.automation.takeScreenshot() ?: throw AssertionError("no screenshot")
        val bitmap = shot.copy(Bitmap.Config.ARGB_8888, false)
        shot.recycle()
        val w = area.width()
        val px = IntArray(w * area.height())
        bitmap.getPixels(px, 0, w, area.left, area.top, w, area.height())
        bitmap.recycle()
        val box = Rect()
        val quadrants = IntArray(4)
        px.forEachIndexed { i, c ->
            if (Color.red(c) > 200 && Color.green(c) < 80 && Color.blue(c) > 200) {
                val x = i % w
                val y = i / w
                box.union(x, y, x + 1, y + 1)
                quadrants[(if (x < w / 2) 0 else 1) + (if (y < area.height() / 2) 0 else 2)]++
            }
        }
        return Mark(quadrants.sum(), box, quadrants.toList())
    }

    private companion object {
        const val TAG = "EditorSmokeDeviceTest"
        const val MARK_COLOR = 0xFFFF00FF.toInt()
        const val MIN_QUADRANT_PIXELS = 100
        val TOOLS = listOf("content", "font", "color", "adjust", "tile")
    }
}
