package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Desktop menu bar and shortcuts (UI refresh 5C; guide 07 "桌面", guide 11 "桌面菜单与窗口",
 * ADR-0046-D9 / D12). A source guard, as `:desktopApp` has no test source set: File holds Add
 * images… ⌘O · Export… ⌘S · Save As… ⌘⇧S with no "Open…" that replaced the batch; the labels and
 * the file-dialog and window titles are string resources; one table of accelerators feeds the
 * menu, the window's key handler and the toolbar / Launch tooltips.
 */
class DesktopFileMenuTest {
    private val window by lazy { read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt") }
    private val chrome by lazy { read("desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindowChrome.kt") }

    @Test
    fun fileMenu_addImagesExportSaveAs_noOpen() {
        val menu = window.substringAfter("MenuBar {").substringBefore("SideEffect {")
        val file = menu.substringAfter("Menu(stringResource(Res.string.desktop_menu_file)").substringBefore("if (!isMac)")
        val items = listOf("desktop_menu_add_images", "desktop_menu_export", "desktop_save_as").map { file.indexOf("Res.string.$it") }
        assertTrue(items.all { it >= 0 } && items == items.sorted(), "File: Add images… · Export… · Save As…")
        assertFalse(file.contains("Open…") || file.contains("append = false"), "no Open… replacing the batch (ADR-0046-D9)")
        assertTrue(file.contains("DesktopFileCommand.AddImages.keyShortcut(isMac)"))
        assertTrue(file.contains("DesktopFileCommand.Export.keyShortcut(isMac)"))
        assertTrue(file.contains("DesktopFileCommand.SaveAs.keyShortcut(isMac)"))
        assertTrue(file.contains("onClick = { addImagesFromMenu(window) }"), "File › Add images… always adds")
        // No hard-coded English left in the menu.
        assertFalse(Regex("""(Menu|Item)\("""").containsMatchIn(menu), "menu labels are string resources")
    }

    @Test
    fun accelerators_oneTable_platformModifier() {
        assertTrue(chrome.contains("AddImages(Key.O, 'O', shift = false)"), "⌘O / Ctrl+O adds images")
        assertTrue(chrome.contains("Export(Key.S, 'S', shift = false)"), "⌘S / Ctrl+S exports")
        assertTrue(chrome.contains("SaveAs(Key.S, 'S', shift = true)"), "⌘⇧S / Ctrl+Shift+S saves as")
        assertTrue(chrome.contains("KeyShortcut(key, meta = true, shift = shift) else KeyShortcut(key, ctrl = true, shift = shift)"))
        assertTrue(chrome.contains("mac -> \"⌘\" + (if (shift) \"⇧\" else \"\") + letter"))
        assertTrue(chrome.contains("else -> \"Ctrl+\" + (if (shift) \"Shift+\" else \"\") + letter"))
        // The window's handler reads the same table, and ⌘⇧S is no longer swallowed as ⌘S.
        val handler = window.substringAfter("onPreviewKeyEvent = preview@{").substringBefore("MenuBar {")
        assertTrue(handler.contains("DesktopFileCommand.of(event)"))
        assertTrue(handler.contains("addImagesFromMenu(it)"), "⌘O adds on every screen")
        assertTrue(handler.contains("DesktopFileCommand.SaveAs, null -> false"))
        val add = window.substringAfter("fun addImagesFromMenu(").substringBefore("\n    }\n")
        assertTrue(add.contains("selectedImageList.isNotEmpty()"), "appends whenever there is a batch")
    }

    @Test
    fun tooltipsShowTheMenusAccelerators() {
        assertTrue(window.contains("addImages = DesktopFileCommand.AddImages.label()"), "toolbar Add images tooltip (D12)")
        assertTrue(window.contains("export = DesktopFileCommand.Export.label()"), "toolbar Export tooltip (D12)")
        assertTrue(window.contains("pickShortcut = DesktopFileCommand.AddImages.label(isMac)"), "Launch pick tooltip")
        assertFalse(window.contains("\"⌘⇧O\""), "the old Add images… ⇧O is gone")
    }

    @Test
    fun windowAndDialogTitlesAreStringResources() {
        assertTrue(window.contains("title = stringResource(Res.string.desktop_window_title)"))
        listOf("\"EasyWatermark — Desktop\"", "\"Open image\"", "\"Add images\"", "\"Open icon\"", "dialogTitle = \"Save As\"").forEach {
            assertFalse(window.contains(it), "no hard-coded $it")
        }
        assertTrue(window.contains("FileDialog(owner, if (append) addImagesDialogTitle else chooseImagesDialogTitle"))
        assertTrue(window.contains("FileDialog(window, importStickerDialogTitle"))
        assertTrue(window.contains("stringResource(Res.string.desktop_save_as_dialog_title)"))
    }

    /**
     * UI refresh 5-Z item 5 (guide 07 "桌面"): ⌘0 / Ctrl+0 resets the stage's view through
     * `EditorScreen(resetViewRequest)`; Delete reaches the window through `onRemoveCurrentPhoto`,
     * which takes the Session's current photo (read when the key arrives, 5-R) out of the batch
     * (never its last one) and makes the next one current.
     */
    @Test
    fun editorKeys_resetViewAndRemovePhoto() {
        assertTrue(chrome.contains("(event.key == Key.Zero || event.key == Key.NumPad0)"), "⌘0 / Ctrl+0, main row or keypad")
        assertTrue(chrome.contains("if (mac) event.isMetaPressed && !event.isCtrlPressed else event.isCtrlPressed && !event.isMetaPressed"))
        val batch = chrome.substringAfter("internal fun <T> desktopBatchWithout(").substringBefore("\n}\n")
        assertTrue(batch.contains("batch.size < 2) return null"), "the batch's only photo stays")
        assertTrue(batch.contains("rest[minOf(index, rest.lastIndex)]"), "the next photo, else the one before, becomes current")
        val handler = window.substringAfter("onPreviewKeyEvent = preview@{").substringBefore("MenuBar {")
        assertTrue(handler.contains("productRoute == ProductShellNav.Route.Editor && isDesktopResetViewChord(event)"))
        assertTrue(handler.contains("resetViewRequest += 1"))
        assertTrue(window.contains("resetViewRequest = resetViewRequest,"))
        assertTrue(window.contains("onRemoveCurrentPhoto = { removeCurrentPhoto() }"))
        val current = window.substringAfter("fun removeCurrentPhoto(").substringBefore("\n    }\n")
        assertTrue(current.contains("session.launchScreenUiStateFlow.value.curImageInfo?.uri"), "the live selection, not a composed photo")
        val remove = window.substringAfter("fun removePhotoFromBatch(").substringBefore("\n    }\n")
        assertTrue(remove.contains("if (fileJobs > 0) return"), "nothing while an import or export runs")
        assertTrue(remove.contains("desktopBatchWithout(session.launchScreenUiStateFlow.value.selectedImageList)"))
        assertTrue(remove.contains("DesktopSessionImport.publishBatch(session, rest, repo.waterMark.first(), focus = next.uri)"), "the batch change resets export status, as on Android and iOS")
        // 7-R item 6: the filmstrip's Remove menu is offered only when removePhotoFromBatch can act.
        assertTrue(window.contains("onRemovePhoto = if (fileJobs > 0) null else { photo -> removePhotoFromBatch(photo.uri) }"))
    }

    /**
     * UI refresh 5-R item 4: import and export are counted apart from the short template writes, so a
     * template save that ends mid-import never ends the import's busy, and photo removal waits for
     * the import and export jobs only.
     */
    @Test
    fun importAndExportAreCountedApartFromTemplateWrites() {
        assertTrue(window.contains("val busy by remember { derivedStateOf { fileJobs > 0 || templateJobs > 0 } }"))
        val import = window.substringAfter("fun openImageFilesBatch(").substringBefore("\n    }\n")
        assertTrue(import.contains("fileJobs += 1") && import.contains("fileJobs -= 1"))
        val saveAs = window.substringAfter("fun saveAsExactPath(").substringBefore("\n    }\n")
        assertTrue(saveAs.contains("fileJobs += 1") && saveAs.contains("fileJobs -= 1"))
        val export = window.substringAfter("val runBatchExport: () -> Unit = {").substringBefore("val revealExportFolder")
        assertTrue(export.contains("fileJobs += 1") && export.contains("fileJobs -= 1"))
        listOf("onAddTemplate = {", "onUpdateTemplate = {", "onDeleteTemplate = {").forEach { start ->
            assertTrue(window.substringAfter(start).substringBefore("\n").contains("writeTemplate("), "$start counts as a template write")
        }
        val template = window.substringAfter("fun writeTemplate(").substringBefore("\n    }\n")
        assertTrue(template.contains("templateJobs += 1") && template.contains("templateJobs -= 1"))
        assertFalse(Regex("""\bbusy = (true|false)""").containsMatchIn(window), "no write to a shared busy flag is left")
    }

    /**
     * UI refresh 5-R item 5: while an editor layer holds the keyboard (`EditorScreen(onModalLayerChange)`),
     * the window's handler leaves every key to it (⌘O, ⌘S, ⌘0) and the File menu's items are disabled.
     */
    @Test
    fun aModalEditorLayerHoldsTheWindowsCommands() {
        assertTrue(window.contains("onModalLayerChange = { editorModalLayer = it }"))
        val handler = window.substringAfter("onPreviewKeyEvent = preview@{").substringBefore("MenuBar {")
        val gate = handler.indexOf("if (productRoute == ProductShellNav.Route.Editor && editorModalLayer) return@preview false")
        assertTrue(gate >= 0, "the layer gate")
        assertTrue(gate < handler.indexOf("isDesktopResetViewChord(event)") && gate < handler.indexOf("DesktopFileCommand.of(event)"), "before ⌘0, ⌘O and ⌘S")
        val file = window.substringAfter("MenuBar {").substringBefore("if (!isMac)")
        assertTrue(window.contains("val layerOpen = inEditor && editorModalLayer"))
        assertTrue(file.contains("enabled = !layerOpen,"), "Add images…")
        assertEquals(1, Regex("""enabled = inEditor && !layerOpen,""").findAll(file).count(), "Save As…")
        // UI refresh phase 6 (ExportDesktop): the open export page is such a layer, yet Export… (⌘S) toggles it closed.
        assertTrue(file.contains("enabled = inEditor && (!layerOpen || exportToggles),"), "Export…")
        assertTrue(window.contains("val exportToggles = inEditor && showSaveSheet\n"), "the open export")
    }

    private fun read(path: String): String {
        val cwd = File("").absoluteFile
        return listOf(File(path), File(cwd, path), File(cwd.parentFile, path)).first { it.isFile }.readText()
    }
}
