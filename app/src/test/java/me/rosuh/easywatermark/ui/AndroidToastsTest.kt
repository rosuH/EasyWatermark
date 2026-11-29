package me.rosuh.easywatermark.ui

import android.app.Application
import androidx.activity.ComponentActivity
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Toast page on Android: messages go to the window's kit toast host while the Activity window is
 * on top; when a dialog or sheet window covers it (it loses window focus) or no host is composed,
 * they go to the platform toast, which draws above every window.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AndroidToastsTest {
    private val state = EwmToastState()

    @After
    fun tearDown() {
        AndroidToasts.detach(state)
    }

    private fun activity(focused: Boolean): ComponentActivity =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().windowFocusChanged(focused).get()

    @Test
    fun activityOnTop_goesToTheKitHost() {
        val a = activity(focused = true)
        AndroidToasts.attach(state)
        AndroidToasts.show(a, "Copy success", EwmToastKind.Success)
        assertEquals("Copy success", state.current?.message)
        assertEquals(EwmToastKind.Success, state.current?.kind)
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun coveredByAModalWindow_goesToThePlatformToast() {
        val a = activity(focused = false)
        AndroidToasts.attach(state)
        AndroidToasts.show(a, "No app found to view the image.", EwmToastKind.Failure)
        assertNull("the covered host gets nothing", state.current)
        assertEquals("No app found to view the image.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun noHost_goesToThePlatformToast() {
        val a = activity(focused = true)
        AndroidToasts.show(a, "It's closed, please try again")
        assertEquals("It's closed, please try again", ShadowToast.getTextOfLatestToast())
    }
}
