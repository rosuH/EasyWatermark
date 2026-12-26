package me.rosuh.easywatermark.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.font.DesktopWatermarkFontAccess
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_persistence
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_add
import me.rosuh.easywatermark.shared.generated.resources.sticker_import
import me.rosuh.easywatermark.shared.generated.resources.tips_pick_image
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import org.jetbrains.compose.resources.getString

/**
 * The desktop shell's own wiring (`DesktopWindow.kt`), driven through the real
 * [DesktopProductWindow] composition, headless and offscreen, with only its OS edges
 * ([DesktopWindowEdges]) replaced: the real Session, repositories (DataStore and Room under a temp
 * folder), desktop preview paint, sticker persistence, font access and [DesktopExportPipelinePort]
 * writing real files.
 *
 * Not run here (they cannot run in-process): the native AWT `FileDialog` itself (the edges' default
 * `openImagesDialog` / `importStickerDialog` bodies, with their filename filter and remembered
 * folder), `Desktop.open` behind `openFolder` (the file manager showing the folder), and the
 * `SwingWindow` with its File menu, ⌘O / ⌘S key handler and macOS title band. The Compose test
 * injects touch pointers; a trackpad's pinch reaches the same gesture detector as pointer events.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopWindowShellTest {

    private val root: File = kotlin.io.path.createTempDirectory("ewm-desktop-shell").toFile()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** One Open dialog call: who owned it, whether it adds, the title it showed. */
    data class OpenCall(val owner: java.awt.Frame?, val append: Boolean, val title: String)

    private inner class FakeEdges : DesktopWindowEdges {
        override val osWindow: Boolean get() = false
        val appData = File(root, "app-data").apply { mkdirs() }
        val out = File(root, "exports").apply { mkdirs() }
        override fun appDataDir(): File = appData
        override fun outputDir(): File = out
        override fun fontAccess(): DesktopWatermarkFontAccess = DesktopWatermarkFontAccess(root = File(root, "fonts"))

        @Volatile var session: WatermarkSessionViewModel? = null
        override fun onSessionCreated(session: WatermarkSessionViewModel) {
            this.session = session
        }

        val openCalls = CopyOnWriteArrayList<OpenCall>()
        @Volatile var nextOpen: List<File> = emptyList()
        override fun openImagesDialog(
            owner: java.awt.Frame?,
            append: Boolean,
            addImagesDialogTitle: String,
            chooseImagesDialogTitle: String,
        ): List<File> {
            openCalls += OpenCall(owner, append, if (append) addImagesDialogTitle else chooseImagesDialogTitle)
            return nextOpen
        }

        val stickerCalls = CopyOnWriteArrayList<String>()
        @Volatile var nextSticker: File? = null
        override fun importStickerDialog(window: java.awt.Frame?, importStickerDialogTitle: String): File? {
            stickerCalls += importStickerDialogTitle
            return nextSticker
        }

        val openedFolders = CopyOnWriteArrayList<File>()
        override fun openFolder(folder: File) {
            openedFolders += folder
        }

        val launch get() = session!!.launchScreenUiStateFlow.value
        fun paths(): List<String> = launch.selectedImageList.map { it.uri.value }
        fun exports(): Set<File> = out.listFiles().orEmpty().filter { it.isFile }.toSet()
    }

    // --- fixtures and pixels ---

    private fun solidPng(name: String, w: Int, h: Int, rgb: Int): File {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, rgb)
        val f = File(root, name)
        check(ImageIO.write(img, "png", f))
        return f
    }

    private fun near(argb: Int, rgb: Int, tol: Int): Boolean =
        abs(((argb shr 16) and 0xFF) - ((rgb shr 16) and 0xFF)) <= tol &&
            abs(((argb shr 8) and 0xFF) - ((rgb shr 8) and 0xFF)) <= tol &&
            abs((argb and 0xFF) - (rgb and 0xFF)) <= tol

    private fun BufferedImage.count(rgb: Int, tol: Int): Int {
        var n = 0
        for (y in 0 until height) for (x in 0 until width) if (near(getRGB(x, y), rgb, tol)) n++
        return n
    }

    private fun PixelMap.count(rgb: Int, tol: Int): Int {
        var n = 0
        for (y in 0 until height) for (x in 0 until width) if (near(this[x, y].toArgbInt(), rgb, tol)) n++
        return n
    }

    private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int =
        ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()

    private fun meanAbsDiff(a: BufferedImage, b: BufferedImage): Double {
        assertEquals(a.width to a.height, b.width to b.height, "same photo, same size")
        var sum = 0L
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getRGB(x, y)
            val q = b.getRGB(x, y)
            sum += abs(((p shr 16) and 0xFF) - ((q shr 16) and 0xFF)) +
                abs(((p shr 8) and 0xFF) - ((q shr 8) and 0xFF)) + abs((p and 0xFF) - (q and 0xFF))
        }
        return sum.toDouble() / (a.width * a.height * 3)
    }

    // --- driving the window ---

    private fun ComposeUiTest.showWindow(edges: FakeEdges) {
        setContent {
            // The window's minimum width: the phone shell (EditorLayoutClass Compact).
            Box(Modifier.size(360.dp, 640.dp)) {
                DesktopProductWindow(exit = {}, edges = edges)
            }
        }
    }

    private fun ComposeUiTest.waitForTag(tag: String, timeoutMillis: Long = 15_000) {
        waitUntil(timeoutMillis = timeoutMillis) {
            onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun ComposeUiTest.click(tag: String) {
        waitForTag(tag)
        onNodeWithTag(tag, useUnmergedTree = true).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.openTool(tool: EditorTool) {
        click(EditorTestTags.tool(tool))
        waitForTag(EditorTestTags.panel(tool))
    }

    /** Content's text row, the typing state, [text], Done. */
    private fun ComposeUiTest.typeWatermarkText(text: String) {
        openTool(EditorTool.Content)
        click("watermarkTextContent")
        waitForTag("watermarkTextEditField")
        onNode(
            hasSetTextAction() and (hasTestTag("watermarkTextEditField") or hasAnyAncestor(hasTestTag("watermarkTextEditField"))),
            useUnmergedTree = true,
        ).performTextReplacement(text)
        click(EditorTestTags.TypingDone)
    }

    /** Launch's pick with [files] as the dialog's answer; returns once the live preview layers show. */
    private fun ComposeUiTest.pickIntoEditor(edges: FakeEdges, vararg files: File) {
        edges.nextOpen = files.toList()
        click("launchPickImageButton")
        waitUntil(timeoutMillis = 15_000) { edges.session?.launchScreenUiStateFlow?.value?.selectedImageList?.isNotEmpty() == true }
        waitForTag("sharedComposeEditorScreen")
        // Live layers (photo + overlay) are what the desktop preview paint publishes; only they carry
        // the gesture surface.
        waitForTag("previewGestureSurface")
    }

    /** Export (toolbar) → the export page's Export; returns the one new file it wrote. */
    private fun ComposeUiTest.exportOnce(edges: FakeEdges): File {
        val before = edges.exports()
        click("sharedComposeSaveButton")
        waitForTag("sharedComposeExportSheet")
        click("sharedComposeExportPrimary")
        waitUntil(timeoutMillis = 30_000) {
            val job = edges.session!!.exportJobState.value
            job.isFinished && !job.isSaving && (edges.exports() - before).isNotEmpty()
        }
        val job = edges.session!!.exportJobState.value
        assertEquals(1, job.successCount, "export succeeded")
        return (edges.exports() - before).single()
    }

    private fun ComposeUiTest.previewPixels(): PixelMap =
        onNodeWithTag("sharedComposeWatermarkPreview", useUnmergedTree = true).captureToImage().toPixelMap()

    private fun ComposeUiTest.previewImage(): BufferedImage =
        onNodeWithTag("sharedComposeWatermarkPreview", useUnmergedTree = true).captureToImage().toAwtImage()

    // --- the edges ---

    /**
     * Edge `pick-to-editor` (desktop): Launch's pick button → the shell's Open dialog edge (Launch's
     * title, replace mode) → its image filter → the Session import → the editor, with the first chosen
     * photo current and its live preview layers published by the desktop preview paint.
     */
    @Test
    fun launchPick_importsChosenImagesIntoSessionAndEditor() = runComposeUiTest {
        val edges = FakeEdges()
        val a = solidPng("a.png", 400, 300, 0x14A05A)
        val notes = File(root, "notes.txt").apply { writeText("not an image") }
        val b = solidPng("b.png", 300, 400, 0x2050C0)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, a, notes, b)
        val call = edges.openCalls.single()
        assertEquals(false, call.append, "Launch's pick replaces the batch")
        assertEquals(runBlocking { getString(Res.string.tips_pick_image) }, call.title)
        assertNull(call.owner, "no OS window in-process")
        waitUntil(timeoutMillis = 15_000) { edges.launch.selectedImageList.size == 2 }
        assertEquals(listOf(a.absolutePath, b.absolutePath), edges.paths(), "only the images, in the chosen order")
        assertEquals(a.absolutePath, edges.launch.curImageInfo?.uri?.value)
        // The live photo layer is the current photo's pixels.
        waitUntil(timeoutMillis = 15_000) { previewPixels().count(0x14A05A, 12) > 5_000 }
        assertEquals(0, previewPixels().count(0x2050C0, 12), "the second photo is not the preview")
    }

    /**
     * Edge `editor-to-add-more-picker` (desktop): the editor's Add more → the Open dialog edge in add
     * mode (the editor's title) → the batch keeps its photos first and current, gains the new one, and
     * a photo already in it is not added twice.
     */
    @Test
    fun addMore_appendsToTheBatch_keepingExistingAndCurrent() = runComposeUiTest {
        val edges = FakeEdges()
        val a = solidPng("a.png", 400, 300, 0x14A05A)
        val b = solidPng("b.png", 300, 400, 0x2050C0)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, a)
        assertEquals(listOf(a.absolutePath), edges.paths())
        edges.nextOpen = listOf(b, a)
        click("sharedComposeAddMoreButton")
        waitUntil(timeoutMillis = 15_000) { edges.launch.selectedImageList.size == 2 }
        assertEquals(2, edges.openCalls.size)
        val add = edges.openCalls[1]
        assertEquals(true, add.append, "Add more adds")
        assertEquals(runBlocking { getString(Res.string.ewm_content_film_add) }, add.title)
        assertEquals(listOf(a.absolutePath, b.absolutePath), edges.paths(), "existing first, new appended, no duplicate")
        assertEquals(a.absolutePath, edges.launch.curImageInfo?.uri?.value, "the current photo stays current")
        waitForTag("sharedComposeEditorScreen")
    }

    /**
     * Edge `editor-to-icon-picker` (desktop): Content › sticker → the import option → the shell's
     * sticker dialog edge → the chosen image is copied into the app's sticker folder, becomes the
     * watermark's icon, and the live preview paints it.
     */
    @Test
    fun iconPicker_importsStickerIntoConfigAndPreview() = runComposeUiTest {
        val edges = FakeEdges()
        val photo = solidPng("a.png", 400, 300, 0x14A05A)
        val magenta = 0xFF00FF
        val icon = solidPng("icon.png", 48, 48, magenta)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, photo)
        openTool(EditorTool.Content)
        click("${EditorTestTags.ContentModeRow}-sticker")
        waitUntil(timeoutMillis = 15_000) { edges.launch.waterMark.markMode == WatermarkMode.Image }
        assertEquals(MediaRef.Empty, edges.launch.waterMark.iconUri)
        assertEquals(0, previewPixels().count(magenta, 24), "no sticker painted before the pick")
        edges.nextSticker = icon
        click("sharedComposeIconWatermarkOption")
        waitUntil(timeoutMillis = 15_000) { edges.launch.waterMark.iconUri.value.isNotEmpty() }
        assertEquals(listOf(runBlocking { getString(Res.string.sticker_import) }), edges.stickerCalls.toList())
        val applied = File(edges.launch.waterMark.iconUri.value)
        assertEquals(File(edges.appData, "watermark_icons").canonicalFile, applied.parentFile.canonicalFile)
        assertTrue(applied.name.startsWith("icon-"), "an owned library copy, not the picked file: $applied")
        assertTrue(applied.readBytes().contentEquals(icon.readBytes()), "the copy is the picked image")
        assertEquals(WatermarkMode.Image, edges.launch.waterMark.markMode)
        // The rendered result: the live overlay now carries the sticker's pixels.
        waitUntil(timeoutMillis = 15_000) { previewPixels().count(magenta, 24) > 50 }
    }

    /**
     * Edge `export-system-share` (desktop: the folder view stands in for a share sheet): a real
     * export through the window's export page writes the file, and the page's commit button then
     * asks the file manager edge for the folder holding that file.
     */
    @Test
    fun exportThenShowInFolder_opensTheExportedFilesFolder() = runComposeUiTest {
        val edges = FakeEdges()
        val photo = solidPng("a.png", 400, 300, 0x14A05A)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, photo)
        val exported = exportOnce(edges)
        val decoded = assertNotNull(ImageIO.read(exported), "the export decodes")
        assertEquals(400 to 300, decoded.width to decoded.height)
        val result = edges.launch.selectedImageList.single().result?.data as? MediaRef
        assertEquals(exported.canonicalFile, File(assertNotNull(result).value).canonicalFile, "the Session's result is that file")
        assertTrue(edges.openedFolders.isEmpty())
        // After the export the commit slot is 在文件夹中查看 (EditorExportTags.Primary).
        click("sharedComposeExportPrimary")
        waitUntil(timeoutMillis = 5_000) { edges.openedFolders.isNotEmpty() }
        val folder = edges.openedFolders.single()
        assertEquals(exported.parentFile.canonicalFile, folder.canonicalFile)
        assertTrue(File(folder, exported.name).isFile)
        assertEquals(1, edges.exports().size, "showing the folder does not export again")
    }

    /**
     * "View in folder" belongs to the export on show: a later run that wrote nothing offers no folder,
     * not the one an earlier run wrote to.
     */
    @Test
    fun exportThatWroteNothing_offersNoFolder() = runComposeUiTest {
        val edges = FakeEdges()
        val photo = solidPng("a.png", 400, 300, 0x14A05A)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, photo)
        exportOnce(edges)
        click("sharedComposeExportClose")
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasTestTag("sharedComposeExportSheet"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        // Another watermark, so Export is offered again; a file where the folder was fails the write.
        openTool(EditorTool.Color)
        click("colorSwatch-FF000000")
        waitUntil(timeoutMillis = 15_000) { edges.launch.waterMark.textColor == 0xFF000000.toInt() }
        edges.out.deleteRecursively()
        edges.out.writeText("not a folder")
        click("sharedComposeSaveButton")
        waitForTag("sharedComposeExportSheet")
        click("sharedComposeExportPrimary")
        waitForTag("sharedComposeExportRetryFailed", timeoutMillis = 30_000)
        waitForIdle()
        assertEquals(1, edges.session!!.exportJobState.value.failureCount)
        onNodeWithTag("sharedComposeExportPrimary", useUnmergedTree = true).assertDoesNotExist()
        assertTrue(edges.openedFolders.isEmpty())
    }

    /**
     * Typed text the store refuses: the shell's persist says so in a toast and the watermark stays as
     * it was; the next Done, with the store writable again, commits.
     */
    @Test
    fun refusedTextWrite_saysSoAndKeepsTheWatermark() = runComposeUiTest {
        val edges = FakeEdges()
        val photo = solidPng("a.png", 400, 300, 0x14A05A)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, photo)
        val before = edges.launch.waterMark.text
        // DataStore writes beside its file and renames; a folder with content there refuses that write.
        val scratch = File(edges.appData, "${WaterMarkRepository.SP_NAME}.preferences_pb.tmp")
        File(scratch, "in-the-way").apply { parentFile.mkdirs() }.writeText("x")
        val refused = runBlocking { getString(Res.string.dialog_save_error_persistence) }
        typeWatermarkText("refused")
        waitUntil("the refused write is reported", timeoutMillis = 15_000) {
            onAllNodes(hasText(refused), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(before, edges.launch.waterMark.text)

        scratch.deleteRecursively()
        typeWatermarkText("accepted")
        waitUntil(timeoutMillis = 15_000) { edges.launch.waterMark.text == "accepted" }
    }

    /**
     * Edge `editor-font-system-select-export` (desktop): Font › the font row → search → a system font
     * from the desktop font access → the Session's config, the live preview repaints with it with no
     * other input, and the next real export through [DesktopExportPipelinePort] draws with it: its
     * pixels differ from the default font's export of the same photo.
     */
    @Test
    fun systemFontSelect_reachesExportedPixels() = runComposeUiTest {
        val edges = FakeEdges()
        val photo = solidPng("a.png", 640, 480, 0x14A05A)
        val systemFonts = runBlocking { DesktopWatermarkFontAccess(root = File(root, "probe-fonts")).listSystemFonts() }
        val preferred = listOf(
            "Courier New", "Courier", "Menlo", "Monaco", "DejaVu Sans Mono", "Liberation Mono",
            "Noto Sans Mono", "Times New Roman", "DejaVu Serif", "Liberation Serif",
        )
        val font = preferred.firstNotNullOfOrNull { name -> systemFonts.firstOrNull { it.displayName == name } }
            ?: error("none of $preferred among the system fonts: ${systemFonts.map { it.displayName }}")
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, photo)
        assertEquals(WatermarkFontRef.Default, edges.launch.waterMark.fontRef)
        val withDefault = exportOnce(edges)
        click("sharedComposeExportClose")
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasTestTag("sharedComposeExportSheet"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }

        openTool(EditorTool.Font)
        val previewWithDefault = previewImage()
        click("editorFontEntryRow")
        waitForTag("editorFontSearch")
        // The search is enabled once the system list has loaded.
        waitUntil(timeoutMillis = 15_000) {
            onAllNodes(hasTestTag("editorFontSearch") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag("editorFontSearch").performTextInput(font.displayName)
        click("editorFontEntry-${font.ref.fingerprint()}")
        waitUntil(timeoutMillis = 15_000) { edges.launch.waterMark.fontRef == font.ref }
        click(EditorTestTags.LibraryClose)
        // The live preview repaints with the font on the choice alone (same tool open, same size).
        waitUntil("the preview shows ${font.displayName}", timeoutMillis = 15_000) {
            meanAbsDiff(previewWithDefault, previewImage()) > 0.5
        }

        val withFont = exportOnce(edges)
        val diff = meanAbsDiff(ImageIO.read(withDefault), ImageIO.read(withFont))
        assertTrue(diff > 1.0, "the ${font.displayName} export must differ from the default font's (mean diff $diff)")
    }

    /**
     * Edge `editor-preview-gestures` (desktop): on the live preview the desktop shell renders, a tap
     * selects the single watermark, a drag commits a new offset through the shell's `onOffsetCommit`
     * into the Session, and a two-finger pinch-and-twist commits a larger size and a new angle, which
     * needs the shell's `renderGestureCellRaster` to render the final cell (a failed render commits
     * nothing). Tile › Single is the only input before that, so its own repaint must show the mark.
     */
    @Test
    fun previewGestures_dragAndPinchTwistCommitOffsetSizeAndAngle() = runComposeUiTest {
        val edges = FakeEdges()
        val photoRgb = 0x14A05A
        val photo = solidPng("a.png", 400, 300, photoRgb)
        showWindow(edges)
        waitForTag("sharedComposeLaunchScreen")
        pickIntoEditor(edges, photo)
        openTool(EditorTool.Tile)
        click(EditorTestTags.panelControl(EditorTool.Tile, "mode") + "-single")
        waitUntil(timeoutMillis = 15_000) { edges.launch.waterMark.tileMode == WatermarkTileMode.CLAMP }
        val start = edges.launch.curImageInfo!!
        val startSize = edges.launch.waterMark.textSize
        val startDegree = edges.launch.waterMark.degree

        // Find the single watermark on screen: non-photo pixels inside the photo's fitted rect, in
        // the gesture surface's own coordinates (its capture and its touch input share them).
        val surface = onNodeWithTag("previewGestureSurface", useUnmergedTree = true)
        var mark = Offset.Zero
        var photoRect = Rect.Zero
        waitUntil("the preview shows one mark, not the tiled grid", timeoutMillis = 15_000) {
            val found = locate(surface.captureToImage().toPixelMap(), photoRgb)
            if (found != null) {
                photoRect = found.first
                mark = found.second
            }
            found != null
        }
        surface.performTouchInput { click(mark) }
        waitForTag("previewWatermarkTarget")

        // Drag: one commit, through the shell's onOffsetCommit into the Session's current photo.
        val delta = Offset(photoRect.width * 0.15f, photoRect.height * 0.15f)
        surface.performTouchInput {
            down(mark)
            moveTo(mark + delta * 0.5f)
            moveTo(mark + delta)
            up()
        }
        waitUntil(timeoutMillis = 15_000) {
            val now = edges.launch.curImageInfo!!
            now.offsetX > start.offsetX + 0.08f && now.offsetY > start.offsetY + 0.08f
        }
        val moved = edges.launch.curImageInfo!!
        assertEquals(start.uri, moved.uri)
        assertEquals(startSize, edges.launch.waterMark.textSize, "a drag moves, it does not resize")

        // Pinch and twist on the selected watermark: one Transform into the repository.
        val c = mark + delta
        surface.performTouchInput {
            down(0, c)
            down(1, c - Offset(40f, 0f))
            moveTo(0, c + Offset(30f, -30f))
            moveTo(1, c - Offset(70f, -40f))
            up(0)
            up(1)
        }
        waitUntil(timeoutMillis = 15_000) {
            val wm = edges.launch.waterMark
            wm.textSize > startSize && wm.degree != startDegree
        }
        val wm = edges.launch.waterMark
        assertTrue(wm.textSize > startSize * 1.2f, "spread fingers enlarge: $startSize -> ${wm.textSize}")
        assertNotEquals(startDegree, wm.degree, "the twist turns the watermark")
        assertEquals(WatermarkTileMode.CLAMP, wm.tileMode)
    }

    /**
     * The fitted photo rect (pixels close to [photoRgb]) and the centroid of the
     * watermark pixels inside it, or null while nothing is painted yet.
     */
    private fun locate(pixels: PixelMap, photoRgb: Int): Pair<Rect, Offset>? {
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            if (near(pixels[x, y].toArgbInt(), photoRgb, 10)) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX - minX < 50 || maxY - minY < 50) return null
        var sx = 0L
        var sy = 0L
        var n = 0
        var markMinX = Int.MAX_VALUE
        var markMaxX = -1
        var markMinY = Int.MAX_VALUE
        var markMaxY = -1
        for (y in minY + 2 until maxY - 1) for (x in minX + 2 until maxX - 1) {
            if (!near(pixels[x, y].toArgbInt(), photoRgb, 60)) {
                sx += x
                sy += y
                n++
                markMinX = minOf(markMinX, x)
                markMaxX = maxOf(markMaxX, x)
                markMinY = minOf(markMinY, y)
                markMaxY = maxOf(markMaxY, y)
            }
        }
        if (n < 20) return null
        // One single watermark, not the tiled grid still showing before the Single paint lands.
        if (markMaxX - markMinX > (maxX - minX) * 0.7f || markMaxY - markMinY > (maxY - minY) * 0.7f) return null
        return Rect(minX.toFloat(), minY.toFloat(), maxX + 1f, maxY + 1f) to Offset(sx.toFloat() / n, sy.toFloat() / n)
    }
}
