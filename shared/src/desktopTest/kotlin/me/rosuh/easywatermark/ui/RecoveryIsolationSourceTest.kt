package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Recovery mode (ADR-0016, CONTEXT "Recovery mode") runs because the app keeps crashing: its branch
 * of `MainActivity` and the report it shows and mails must need only the Activity and the stored
 * stack trace, never the product ViewModel, repositories or the Koin graph that may be what fails.
 */
class RecoveryIsolationSourceTest {

    @Test
    fun recoveryBranch_touchesNoViewModelOrKoin() {
        val activity = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val start = activity.indexOf("if (MyApp.recoveryMode) {")
        val end = activity.indexOf("StartupTrace.mark(\"host_set_content\")")
        assertTrue(start in 0 until end, "recovery branch found before the product setContent")
        val branch = activity.substring(start, end)
        for (forbidden in listOf("viewModel", "ViewModel", "dynamicColorCapability", "inject(", "koin", "Koin")) {
            assertFalse(forbidden in branch, "recovery branch must not use `$forbidden`")
        }
        assertTrue("RecoveryReport.build(" in branch, "the page shows the report built without the ViewModel")
        assertTrue("RecoveryReport.sendByEmail(" in branch, "mail goes out without the ViewModel")

        val crashTrace = activity.substringAfter("private fun crashStackTrace()").substringBefore("\n\n")
        assertFalse("viewModel" in crashTrace, "the stored trace is read from SharedPreferences only")
    }

    @Test
    fun recoveryReport_dependsOnNothingFromTheProductGraph() {
        val imports = read("app/src/main/java/me/rosuh/easywatermark/ui/RecoveryReport.kt")
            .lines().filter { it.startsWith("import ") }
        assertTrue(imports.isNotEmpty())
        for (forbidden in listOf("ViewModel", "Repository", "koin", "DataStore", "room", "session")) {
            assertFalse(imports.any { forbidden in it }, "RecoveryReport imports `$forbidden`")
        }
    }

    private fun read(path: String): String {
        val cwd = File("").absoluteFile
        return listOf(File(path), File(cwd, path), File(cwd.parentFile, path)).first { it.isFile }.readText()
    }
}
