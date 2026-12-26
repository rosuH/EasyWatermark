package me.rosuh.easywatermark.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.FileProvider
import java.io.File
import org.junit.Assert.assertTrue

/**
 * A 1200x900 JPEG of mid-tone blocks owned by the app, behind the app's own FileProvider (the
 * `compressor/` root of `res/xml/filepaths.xml`). Unlike a MediaStore insert it needs no gallery and
 * no permission, so the same test runs on the emulator and on droidsim (ADR-0049).
 */
internal class DevicePhoto(private val context: Context) {
    private val file = File(context.cacheDir, "compressor/ewm-device-${SystemClock.uptimeMillis()}.jpg")
    private val uri: Uri

    init {
        val bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        for (row in 0 until 3) for (col in 0 until 4) {
            paint.color = TONES[(row + col) % TONES.size]
            canvas.drawRect(col * 300f, row * 300f, (col + 1) * 300f, (row + 1) * 300f, paint)
        }
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue("JPEG encode failed", bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        bitmap.recycle()
        uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** ACTION_SEND into the app, as another app's share does. */
    fun shareIntoEditor() {
        context.startActivity(
            Intent(Intent.ACTION_SEND).apply {
                setClassName(context.packageName, "me.rosuh.easywatermark.ui.MainActivity")
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            },
        )
    }

    fun delete() {
        file.delete()
    }

    private companion object {
        val TONES = intArrayOf(0xFF7A8FA6.toInt(), 0xFF9C8A6E.toInt(), 0xFF6E9C7A.toInt(), 0xFF8E7A9C.toInt())
    }
}

/** The screen as [UiAutomation] sees it: nodes by Compose test tag, and injected touches. */
internal class DeviceUi(instrumentation: Instrumentation) {
    val automation: UiAutomation = instrumentation.uiAutomation

    init {
        // Compose reports test tags as view ids (testTagsAsResourceId); the service must ask for them.
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
    }

    fun waitForTag(tag: String, timeoutMs: Long): AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            // The last look starts after the deadline: on a loaded host one tree walk can outlast the limit.
            val last = SystemClock.uptimeMillis() >= deadline
            root()?.let { root -> find(root, tag)?.let { return it } }
            if (last) return null
            SystemClock.sleep(100)
        }
    }

    fun visibleTags(): List<String> {
        val tags = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo) {
            node.viewIdResourceName?.let(tags::add)
            for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
        }
        root()?.let(::walk)
        return tags
    }

    fun boundsOf(node: AccessibilityNodeInfo) = Rect().also { node.getBoundsInScreen(it) }

    fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        inject(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        inject(MotionEvent.obtain(down, down + 50, MotionEvent.ACTION_UP, x, y, 0))
    }

    fun inject(event: MotionEvent) {
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue("input event was not injected: $event", automation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }

    /**
     * The tree as it is now. UiAutomation answers from a node cache that can miss a Compose update and
     * then stays wrong: on droidsim a panel already on screen was reported missing for 5 s.
     */
    private fun root(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) automation.clearCache()
        return automation.rootInActiveWindow
    }

    private fun find(node: AccessibilityNodeInfo, tag: String): AccessibilityNodeInfo? {
        if (node.viewIdResourceName == tag) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, tag)?.let { return it }
        }
        return null
    }

    /**
     * Upper limits for waits on something that must happen. They end as soon as it does, so a pass
     * is no slower; they are long because a loaded host can take many times the usual time.
     */
    companion object {
        /** The app starts, or the editor opens with its preview live. */
        const val OPEN_MS = 90_000L

        /** The open screen answers a tap or gesture. */
        const val RESPONSE_MS = 30_000L
    }
}
