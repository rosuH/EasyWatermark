package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * D5 U1/U4 structural contracts for production host wiring (source-level, no device).
 */
class SaveExportRecoveryContractTest {

    private fun resolveRepoFile(relative: String): File {
        val cwd = File(System.getProperty("user.dir")!!)
        val candidates = listOf(
            File(cwd, relative),
            File(cwd.parentFile, relative),
            File(cwd, "../$relative"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from user.dir=$cwd")
    }

    private fun read(path: String): String = resolveRepoFile(path).readText()

    /** U1 — three hosts wire Cancel to session.cancelExport (or viewModel cancelExport). */
    @Test
    fun u1_hostsWireCancelToSessionCancelExport() {
        val android = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val desktop = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        val ios = read("shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt")
        val panel = read("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/export/EditorExportViews.kt")

        assertTrue(panel.contains("sharedComposeExportCancel"), "the export panel must expose Cancel testTag")
        assertTrue(
            android.contains("onCancel = { viewModel.cancelExport() }"),
            "Android must wire onCancel → cancelExport",
        )
        assertTrue(
            desktop.contains("onCancel = { session.cancelExport() }"),
            "Desktop must wire onCancel → cancelExport",
        )
        assertTrue(
            Regex("""onCancel = \{[^}]*services\.session\.cancelExport\(\)""").containsMatchIn(ios),
            "iOS must wire onCancel → cancelExport",
        )
    }

    /**
     * U4 — batch exportAndAwait path must not invent success via markExportFinished.
     * Fixture-only (empty selection) path may still call markExportFinished.
     */
    @Test
    fun u4_desktopBatchPathDoesNotCallMarkExportFinishedAfterExportAndAwait() {
        val desktop = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        // Locate the batch export block: exportAndAwait then status from Session counts.
        assertTrue(desktop.contains("session.exportAndAwait(exportItems)"))
        val batchIdx = desktop.indexOf("session.exportAndAwait(exportItems)")
        assertTrue(batchIdx >= 0)
        // Within a short window after exportAndAwait, must not call markExportFinished.
        val afterBatch = desktop.substring(batchIdx, (batchIdx + 800).coerceAtMost(desktop.length))
        assertFalse(
            afterBatch.contains("markExportFinished"),
            "batch path must not call markExportFinished immediately after exportAndAwait",
        )
        // Fixture path may still use markExportFinished with D5 comment.
        assertTrue(
            desktop.contains("markExportFinished") && desktop.contains("Fixture-only"),
            "fixture-only markExportFinished should remain documented",
        )
    }

    /** U2 structural — Retry failed wired on three hosts. */
    @Test
    fun u2_hostsWireRetryFailed() {
        val android = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val desktop = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        val ios = read("shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt")
        val panel = read("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/export/EditorExportViews.kt")
        assertTrue(panel.contains("sharedComposeExportRetryFailed"))
        // ADR-0048: a share-without-saving run retries as a share run, a gallery run as an export.
        assertTrue(android.contains("onRetryFailed = if (shareRun) startShareWithoutSaving else startExport"))
        assertTrue(desktop.contains("onRetryFailed = runBatchExport"))
        assertTrue(ios.contains("onRetryFailed = { if (shareRun) runIosShareBatch() else runIosExportBatch(true) }"))
    }

    /** I0 — the export panel exposes destination / counts / outcome detail. */
    @Test
    fun i0_panelExposesDestinationCountsOutcome() {
        val panel = read("shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/export/EditorExportViews.kt")
        assertTrue(panel.contains("sharedComposeExportDestination"))
        assertTrue(panel.contains("sharedComposeExportCounts"))
        assertTrue(panel.contains("sharedComposeExportOutcomeDetail"))
    }

    /** I0 — three hosts pass their destination into the export panel. */
    @Test
    fun i0_hostsWireDestination() {
        val android = read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt")
        val desktop = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        val ios = read("shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt")
        assertTrue(android.contains("destination = EditorExportDestination.Album"))
        assertTrue(desktop.contains("EditorExportDestination.Folder("))
        assertTrue(ios.contains("EditorExportDestination.Photos"))
    }

    /** I0 — export batch catch must not interpolate t.message into product status. */
    @Test
    fun i0_exportCatchBlocksDoNotSurfaceThrowableMessage() {
        val desktop = read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt")
        val ios = read("shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt")
        // After I0: export failure status uses dialog_save_error_generic, not t.message.
        val dBatch = desktop.indexOf("exportAndAwait(exportItems)")
        assertTrue(dBatch >= 0)
        val dWin = desktop.substring(dBatch, (dBatch + 2500).coerceAtMost(desktop.length))
        assertFalse(
            "Export failed: \${t.message}" in dWin ||
                Regex("""Export failed:\s*\$\{t\.message\}""").containsMatchIn(dWin),
            "Desktop batch catch must not use t.message",
        )
        assertTrue(
            "exportErrorGeneric" in dWin || "dialog_save_error_generic" in desktop,
            "Desktop export sheet should use localized generic export error",
        )
        val iBatch = ios.indexOf("exportAndAwait(images)")
        assertTrue(iBatch >= 0)
        val iWin = ios.substring(iBatch, (iBatch + 2500).coerceAtMost(ios.length))
        assertFalse(
            "Export failed: \${t.message}" in iWin,
            "iOS batch catch must not use t.message",
        )
        assertTrue(
            "exportErrorGeneric" in iWin || "dialog_save_error_generic" in ios,
        )
    }
}
