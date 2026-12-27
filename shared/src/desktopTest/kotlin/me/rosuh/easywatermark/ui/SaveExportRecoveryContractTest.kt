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
        // The rest of the batch branch, up to the fixture-only one, must not call markExportFinished.
        val afterBatch = desktop.substring(batchIdx, desktop.indexOf("// Fixture-only path", batchIdx))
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
        // ADR-0050: a share-without-saving run retries as a share run, a gallery run as an export.
        assertTrue(android.contains("onRetryFailed = if (shareRun) startShareWithoutSaving else startExport"))
        assertTrue(desktop.contains("onRetryFailed = runBatchExport"))
        assertTrue(ios.contains("onRetryFailed = { if (shareRun) runIosShareBatch() else runIosExportBatch(true) }"))
    }

    /** ADR-0050: Export and Share sit side by side, so a second tap in one frame must not change the running run's target. */
    @Test
    fun hostsStartNoSecondRunWhileOneIsSaving() {
        val android = androidViewModel.substringAfter("private fun startExportRun(", "").substringBefore("\n    }\n")
        assertGuardBefore("if (exportJobState.value.isSaving) return", "exportTarget = target", android, "Android")
        val iosExport = iosHost.substringAfter("val runIosExportBatch: (Boolean) -> Unit = start@{", "")
            .substringBefore("val runIosShareBatch:")
        assertGuardBefore("if (isSaving) return@launch", "shareWithoutSaving.beginRun(", iosExport, "iOS Export")
        val iosShare = iosHost.substringAfter("internal suspend fun runShareWithoutSaving(", "").substringBefore("\n    }\n")
        assertGuardBefore("if (disposed || isSaving ||", "shareWithoutSaving.beginRun(", iosShare, "iOS Share")
    }

    private fun assertGuardBefore(guard: String, start: String, source: String, host: String) {
        val at = source.indexOf(guard)
        assertTrue(at >= 0, "$host: no check for a running export")
        assertTrue(source.indexOf(start) > at, "$host: the run starts after the check")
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

    private val androidHost by lazy { read("app/src/main/java/me/rosuh/easywatermark/ui/MainActivity.kt") }
    private val androidEditor by lazy { read("app/src/main/java/me/rosuh/easywatermark/ui/AndroidEditorScreen.kt") }
    private val androidViewModel by lazy { read("app/src/main/java/me/rosuh/easywatermark/ui/MainViewModel.kt") }
    private val desktopHost by lazy { read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt") }
    private val iosHost by lazy { read("shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/IosProductRootHost.kt") }

    /** The [length] characters of this source from the first [start]. */
    private fun String.after(start: String, length: Int): String {
        val at = indexOf(start)
        assertTrue(at >= 0, "missing: $start")
        return substring(at, (at + length).coerceAtMost(this.length))
    }

    /** A finished result belongs to the visit that ran it: opening the export starts from Export again. */
    @Test
    fun hostsForgetTheResultWhenTheExportOpens() {
        assertTrue("viewModel.resetJobStatus()" in androidHost.after("onShowSaveDialog = {", 600), "Android")
        assertTrue("session.resetJobStatus()" in desktopHost.after("fun openExportSheet(", 600), "Desktop")
        assertTrue("onShowSaveDialog = { openExportSheet() }" in desktopHost)
        assertTrue("resetExportResult()" in iosHost.after("onShowSaveDialog = {", 700), "iOS")
        val reset = iosHost.substringAfter("private fun resetExportResult() {").substringBefore("\n    }\n")
        listOf("services.session.resetJobStatus()", "sheetExportFinished = false", "sheetPhotosResult = null").forEach {
            assertTrue(it in reset, "iOS resets $it")
        }
    }

    /** New settings (and Desktop's new folder) make a finished result stale on every host. */
    @Test
    fun hostsForgetTheResultWhenItsSettingsChange() {
        listOf("onFormatChange = { fmt ->", "onQualityChange = { q ->").forEach { start ->
            assertTrue("session.resetJobStatus()" in desktopHost.after(start, 120), "Desktop $start")
            assertTrue("resetExportResult()" in iosHost.after(start, 120), "iOS $start")
        }
        listOf("fun updateOutputFormat(", "fun updateOutputQuality(").forEach { start ->
            assertTrue("resetJobStatus()" in androidViewModel.substringAfter(start).substringBefore("\n    }\n"), "Android $start")
        }
        assertTrue("if (picked != outputDir) session.resetJobStatus()" in desktopHost)
    }

    /** One batch goes to one folder: a folder that comes back during an export changes nothing. */
    @Test
    fun desktopIgnoresAFolderChosenDuringAnExport() {
        val pick = desktopHost.substringAfter("val pickExportFolder: () -> Unit = {").substringBefore("val runBatchExport:")
        val guard = pick.indexOf("if (session.exportJobState.value.isSaving) return@let")
        assertTrue(guard >= 0, "no check for a running export")
        listOf("session.resetJobStatus()", "outputDir = picked", "status = ").forEach {
            assertTrue(pick.indexOf(it) > guard, "$it comes after the check")
        }
    }

    /** The job writes to the Session's entries: a host reads its results from those, not from its last composition's. */
    @Test
    fun hostsExportTheLiveBatch() {
        val live = "session.launchScreenUiStateFlow.value.selectedImageList"
        assertTrue("val batch = viewModel.launchScreenUiStateFlow.value.selectedImageList" in androidHost.after("val doExport: () -> Unit = {", 300))
        assertTrue("val exportItems = $live" in desktopHost.after("val runBatchExport: () -> Unit = {", 300))
        assertTrue("val exportItems = services.$live" in iosHost.after("val runIosExportBatch: (Boolean) -> Unit = start@{", 600))
    }

    /** Every host tells the export whether the watermark has something to draw. */
    @Test
    fun hostsPassWhetherThereIsAMark() {
        assertTrue("hasMark = editorWaterMark.hasExportableMark()" in androidHost)
        assertTrue("hasMark = waterMark.hasExportableMark()" in desktopHost)
        assertTrue("hasMark = waterMark.hasExportableMark()" in iosHost)
    }

    /** A template or text the store refused is said in a toast, not only in a status nobody reads. */
    @Test
    fun hostsSayWhenASaveFails() {
        val desktopWrite = desktopHost.substringAfter("fun writeTemplate(").substringBefore("\n    }\n")
        assertTrue("toasts.show(sharedString(Res.string.dialog_save_error_persistence), EwmToastKind.Failure)" in desktopWrite)
        assertTrue("throw cancelled" in desktopWrite, "a closed window is not a failed save")

        val iosSave = iosHost.substringAfter("fun <T : Any> saveOrToast(").substringBefore("\n    }\n")
        assertTrue("toasts.show(failed, EwmToastKind.Failure)" in iosSave)
        assertTrue("throw cancelled" in iosSave)
        assertTrue("val saveFailed = stringResource(Res.string.dialog_save_error_persistence)" in iosHost)
        assertTrue("EwmToastHost(toasts)" in iosHost, "iOS shows its toasts")
        listOf("add(text)", "update(template)", "delete(template)").forEach {
            assertTrue("saveOrToast(saveFailed) { templateEditor.$it }" in iosHost, "iOS template $it")
        }
    }

    /** Desktop: a refused watermark text (typing Done, a template) is said; slider and style ticks stay silent. */
    @Test
    fun desktopSaysWhenAWatermarkTextIsNotSaved() {
        val commit = desktopHost.substringAfter("fun commitText(change: WatermarkConfigChange.Text,", "").substringBefore("\n    }\n")
        assertTrue("throw cancelled" in commit, "a closed window is not a failed save")
        val refused = commit.substringAfter("catch (t: Throwable) {", "")
        assertTrue("toasts.show(sharedString(Res.string.dialog_save_error_persistence), EwmToastKind.Failure)" in refused)
        val panelEdit = desktopHost.substringAfter("if (change is WatermarkConfigChange.Text) {", "").substringBefore("status = done")
        val textOnly = panelEdit.substringBefore("} else {")
        assertTrue("commitText(change, done)" in textOnly, "typing Done")
        val styleTick = panelEdit.substringAfter("} else {", "")
        assertTrue("editorPreview.applyConfig(change)" in styleTick, "a slider tick is stored behind the preview")
        assertFalse("toasts" in styleTick, "a slider tick stays silent")
        assertTrue("commitText(WatermarkConfigChange.Text(content), \"Template applied\")" in desktopHost, "a template")
    }

    /** Every host shows a finished result only while the batch is what the Session's job drew. */
    @Test
    fun hostsCompareTheResultWithWhatTheJobDrew() {
        assertTrue("resultApplies = editorExportResultApplies(exportRun, launchState.waterMark, images)" in androidHost)
        assertTrue("editorExportResultApplies(exportRun, waterMark, items)" in desktopHost)
        assertTrue("editorExportResultApplies(exportRun, waterMark, sessionImages)" in iosHost)
        // The photos come from a collected state: moving the mark beside the open page redraws it.
        assertTrue("val launchState by viewModel.launchScreenUiStateFlow.collectAsStateWithLifecycle()" in androidHost)
    }

    /** The stage's name for screen readers is a translated string on every host. */
    @Test
    fun hostsNameTheStageFromResources() {
        listOf(androidEditor, desktopHost, iosHost).forEach { host ->
            assertFalse("\"Watermark preview\"" in host)
            assertTrue("contentDescription = stringResource(Res.string.editor_stage_preview)" in host)
        }
    }
}
