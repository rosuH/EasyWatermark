package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Android in-app gallery is a full page in its own Dialog window (Gallery page): the window
 * runs under both system bars, the page pads itself by the insets with its ground reaching under
 * them, and the window's bar icons follow the page's colour set (ADR-0042-D3/D4), not the
 * Activity's (device finding: transparent strips showed Launch behind the gallery).
 */
class GalleryWindowSourceTest {

    @Test
    fun galleryDialogWindow_isEdgeToEdge_withItsOwnBars() {
        val activity = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val gallery = activity.substringAfter("if (showGalleryDialog) {").substringBefore("GalleryDialog(")
        assertTrue("decorFitsSystemWindows = false" in gallery, "the gallery window covers the system bars")

        val edge = read("app/src/main/java/me/rosuh/easywatermark/ui/compose/GalleryDialog.kt")
        assertTrue("applyEwmModalBars(" in edge, "the gallery window's bars follow the page's colours")
        assertTrue("DialogWindowProvider" in edge)

        val shell = read("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/GalleryDialogShell.kt")
        val ground = shell.indexOf(".background(colors.surface)")
        val pad = shell.indexOf(".windowInsetsPadding(contentWindowInsets")
        assertTrue(ground in 0 until pad, "the page ground is drawn before the inset padding (under the status bar)")
        assertTrue(".padding(bottomInset)" in shell, "the count bar's ground reaches under the navigation bar")
    }

    private fun read(path: String): String {
        val cwd = File("").absoluteFile
        return listOf(File(path), File(cwd, path), File(cwd.parentFile, path)).first { it.isFile }.readText()
    }
}
