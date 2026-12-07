package me.rosuh.easywatermark.ui

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #350: MainActivity follows the system rotation (no manifest orientation lock) and takes
 * rotation / resize / fold as an in-process configuration change instead of being recreated.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MainActivityOrientationManifestTest {

    private fun mainActivityInfo(): ActivityInfo {
        val app = RuntimeEnvironment.getApplication()
        return app.packageManager.getActivityInfo(
            ComponentName(app, "me.rosuh.easywatermark.ui.MainActivity"),
            0,
        )
    }

    @Test
    fun mainActivity_hasNoOrientationLock() {
        assertEquals(
            "MainActivity must leave orientation to the system",
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            mainActivityInfo().screenOrientation,
        )
    }

    @Test
    fun mainActivity_handlesRotationAndResizeWithoutRecreation() {
        val required = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        assertEquals(
            "configChanges must cover orientation, screenSize, screenLayout, smallestScreenSize",
            required,
            mainActivityInfo().configChanges and required,
        )
    }
}
