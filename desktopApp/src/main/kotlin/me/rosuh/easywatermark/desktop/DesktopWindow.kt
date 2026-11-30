package me.rosuh.easywatermark.desktop

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import me.rosuh.easywatermark.ui.theme.SystemChromeController
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.awt.SwingWindow
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.ProductVersion
import me.rosuh.easywatermark.data.db.buildTemplateDatabase
import me.rosuh.easywatermark.data.db.unpackDefaultTemplateSeed
import me.rosuh.easywatermark.data.model.FuncType
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.toUiProjection
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.DesktopIconPersistence
import me.rosuh.easywatermark.data.repo.TemplateRepository
import me.rosuh.easywatermark.domain.TemplateEditor
import me.rosuh.easywatermark.domain.WatermarkConfigEditor
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.DesktopImageDecoder
import me.rosuh.easywatermark.render.DesktopPreviewRaster
import me.rosuh.easywatermark.render.DesktopRenderRequest
import me.rosuh.easywatermark.render.DesktopWatermarkTextRenderer
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.OverlayPreviewPolicy
import me.rosuh.easywatermark.render.PreviewImageRepository
import me.rosuh.easywatermark.render.PreviewKey
import me.rosuh.easywatermark.render.PreviewPurpose
import me.rosuh.easywatermark.render.PreviewSourceReuseProbe
import me.rosuh.easywatermark.render.PreviewWorkingSetBudget
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.WatermarkIconCache
import me.rosuh.easywatermark.render.neighborIndices
import me.rosuh.easywatermark.ui.DraftRenderConflator
import me.rosuh.easywatermark.ui.LiveOverlayPreview
import me.rosuh.easywatermark.ui.OverlayCell
import me.rosuh.easywatermark.ui.emptyOverlayCellFor
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.usesLargeScreenDialog
import me.rosuh.easywatermark.ui.withOffset
import me.rosuh.easywatermark.ui.withPreviewTextDraft
import me.rosuh.easywatermark.render.DesktopSaveDecision
import me.rosuh.easywatermark.render.DesktopWatermarkComposer
import me.rosuh.easywatermark.session.AppIntent
import me.rosuh.easywatermark.session.DesktopExportPipelinePort
import me.rosuh.easywatermark.session.DesktopSaveAsDestination
import me.rosuh.easywatermark.session.DesktopSessionImport
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.desktop_drop_busy
import me.rosuh.easywatermark.shared.generated.resources.desktop_drop_unsupported
import me.rosuh.easywatermark.shared.generated.resources.desktop_import_failed
import me.rosuh.easywatermark.shared.generated.resources.desktop_imported
import me.rosuh.easywatermark.shared.generated.resources.desktop_importing
import me.rosuh.easywatermark.shared.generated.resources.desktop_ready_status
import me.rosuh.easywatermark.shared.generated.resources.desktop_choose_folder
import me.rosuh.easywatermark.shared.generated.resources.desktop_choose_folder_dialog_title
import me.rosuh.easywatermark.shared.generated.resources.desktop_export
import me.rosuh.easywatermark.shared.generated.resources.desktop_save_as
import me.rosuh.easywatermark.shared.generated.resources.desktop_save_as_dialog_title
import me.rosuh.easywatermark.shared.generated.resources.desktop_save_as_failed
import me.rosuh.easywatermark.shared.generated.resources.desktop_saved_as
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cd_done
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cd_progress
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_failed
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_partial
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_success
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_progress
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_exporting
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_destination_folder
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_filename_policy_desktop
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_counts
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_success_where
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_generic
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_cancelled
import me.rosuh.easywatermark.shared.generated.resources.share
import me.rosuh.easywatermark.shared.generated.resources.tips_list_empty
import me.rosuh.easywatermark.shared.generated.resources.water_mark_mode_image
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.sharedString
import me.rosuh.easywatermark.ui.EditorBottomControls
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.shared.generated.resources.about_title_about
import me.rosuh.easywatermark.shared.generated.resources.desktop_menu_help
import me.rosuh.easywatermark.shared.generated.resources.desktop_menu_add_images
import me.rosuh.easywatermark.shared.generated.resources.desktop_menu_export
import me.rosuh.easywatermark.shared.generated.resources.desktop_menu_file
import me.rosuh.easywatermark.shared.generated.resources.desktop_window_title
import me.rosuh.easywatermark.shared.generated.resources.ewm_content_film_add
import me.rosuh.easywatermark.shared.generated.resources.sticker_import
import me.rosuh.easywatermark.shared.generated.resources.tips_pick_image
import me.rosuh.easywatermark.shared.generated.resources.ic_app_icon_window
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.about.OpenSourceOverlayHost
import me.rosuh.easywatermark.ui.EditorOptionItem
import me.rosuh.easywatermark.ui.EditorTemplateSheetHost
import me.rosuh.easywatermark.ui.label
import me.rosuh.easywatermark.ui.iconPainter
import me.rosuh.easywatermark.ui.ProductShellHost
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.desktopClampPreviewOffsetDrag

import me.rosuh.easywatermark.ui.compose.StickerPanelOnIcon
import me.rosuh.easywatermark.ui.compose.TextColorOption
import me.rosuh.easywatermark.ui.compose.TextPaintStyleLabels
import me.rosuh.easywatermark.ui.compose.TextPaintStyleOption
import me.rosuh.easywatermark.ui.compose.WatermarkModeActions
import me.rosuh.easywatermark.ui.compose.WatermarkModeActionsLabels
import me.rosuh.easywatermark.ui.compose.formatArgbHexColor
import me.rosuh.easywatermark.ui.compose.parseArgbHexColor
import me.rosuh.easywatermark.ui.save.SavedOutputActions
import me.rosuh.easywatermark.ui.save.SavedOutputActionsLabels
import me.rosuh.easywatermark.ui.save.SaveCommandActions
import me.rosuh.easywatermark.ui.save.SaveCommandActionsLabels
import me.rosuh.easywatermark.ui.save.SaveExportOptionsSection
import me.rosuh.easywatermark.ui.save.SaveExportSheetShell

import me.rosuh.easywatermark.platform.platformMotionPolicy
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmDarkColors
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import androidx.compose.foundation.layout.widthIn
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.rememberEwmToastState
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.net.URI
import java.util.prefs.Preferences

/** Best-effort Open-dialog filename filter (honored on macOS; ignored on some platforms — harmless). */
// J3: capability-true extensions (WebP only if ImageIO can decode — stock JDK usually cannot).
private val IMAGE_EXTENSIONS: Set<String> =
    me.rosuh.easywatermark.render.DesktopImageFormats.chooserExtensions()

// About's rating row opens the project page on Desktop (the other About links are AboutLinks).
private const val ABOUT_URL_RATE =
    "https://github.com/rosuH/EasyWatermark#readme"

/**
 * AboutDesktop: on macOS the page toolbar shares the title band and starts after the traffic
 * lights (the design system's 76: lights at `space-16`, three 12 discs `space-8` apart, then a
 * gap); Windows and Linux have a system title bar and keep none.
 */
private fun macTrafficLightsStartInset(): Dp = if (isMacOs()) MacTrafficLightsStartInset else 0.dp

private val MacTrafficLightsStartInset = 76.dp

/** Short label for the current output preference, e.g. "JPEG / 80". */
private fun describePref(p: UserPreferences): String = "${p.outputFormat} / ${p.compressLevel}"

/** Open a URL in the system browser (About rows). Soft-fail → status string. */
private fun openUrlInBrowser(url: String): String? {
    return try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI(url))
            null
        } else {
            "Open URL not supported on this Desktop"
        }
    } catch (t: Throwable) {
        "Open URL failed: ${t.message}"
    }
}

/**
 * / : drop-target file extraction. [hasFileList] is the cheap drag-over predicate (flavor
 * Only); [supportedImageFiles] does the real extraction on drop — reads the dropped file list and returns * ALL files whose extension is in [IMAGE_EXTENSIONS] (order preserved), via the pure, unit-tested
 * [DesktopSaveDecision.supportedImageFiles]. Both swallow AWT failures → false/empty (soft-fail, never
 * crash). The AWT file-list flavor is the desktop drag-drop interop; commonMain is untouched.
 */
@OptIn(ExperimentalComposeUiApi::class)
private fun hasFileList(event: DragAndDropEvent): Boolean = try {
    event.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
} catch (t: Throwable) {
    false
}

@OptIn(ExperimentalComposeUiApi::class)
private fun supportedImageFiles(event: DragAndDropEvent): List<File> = try {
    val transferable = event.awtTransferable
    if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        @Suppress("UNCHECKED_CAST")
        val files = (transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>).orEmpty()
        DesktopSaveDecision.supportedImageFiles(files, IMAGE_EXTENSIONS)
    } else {
        emptyList()
    }
} catch (t: Throwable) {
    emptyList()
}

/** Stable UI label for a [TextTypeface] — explicit map (no reflection / object-name dependency). */
private fun typefaceLabelOf(t: TextTypeface): String = when (t) {
    TextTypeface.Normal -> "Normal"
    TextTypeface.Italic -> "Italic"
    TextTypeface.Bold -> "Bold"
    TextTypeface.BoldItalic -> "BoldItalic"
}

/** Stable UI label for a [TextPaintStyle] — explicit map (no reflection / object-name dependency). */
private fun styleLabelOf(s: TextPaintStyle): String = when (s) {
    TextPaintStyle.Fill -> "Fill"
    TextPaintStyle.Stroke -> "Stroke"
}

/**
 * Stable per-user app-data dir for the interactive Desktop window.
 * J3: [me.rosuh.easywatermark.platform.DesktopAppPaths.resolveAppDataDir] (OS-native + legacy
 * `~/.easywatermark` copy-forward). Headless/demo witnesses (`Main.kt`) stay under repo-local `build/`.
 */
private fun resolveDesktopAppDataDir(): File {
    val home = System.getProperty("user.home")?.takeIf { it.isNotBlank() }
    if (home == null) {
        System.err.println(
            "S4d-215/J3: user.home unavailable; persisting window state under repo-local build/desktop-app-data",
        )
    }
    return me.rosuh.easywatermark.platform.DesktopAppPaths.resolveAppDataDir(
        home = home,
        fallbackWhenNoHome = File("build/desktop-app-data"),
    )
}

/**
 * User-facing output dir for Save/Export batches — `~/Pictures` when it exists, else
 * `<app-data>/output`. Must not use repo-local `build/`. Headless defaults stay build-local.
 */
private fun resolveDesktopOutputDir(): File {
    val pictures = System.getProperty("user.home")?.takeIf { it.isNotBlank() }?.let { File(it, "Pictures") }
    return (pictures?.takeIf { it.isDirectory } ?: File(resolveDesktopAppDataDir(), "output"))
        .apply { mkdirs() }
}


// Product routes + transitions: shared [ProductShellNav] / [ProductShellHost].

@Composable
private fun desktopOptionLabel(type: FuncType): String = type.label()

@Composable
private fun desktopOptionIcon(type: FuncType): Painter = type.iconPainter()

/**
 * Immutable same-item Preview/Save As input (C2 review-fix): one Session item owns path + offset.
 * File-level type so it is not a local class inside [launchDesktopWindow].
 */
private data class FrozenItemInput(
    val sourcePath: String?,
    val offsetX: Float,
    val offsetY: Float,
    val label: String,
)

/**
 * Compose Desktop product window.
 *
 * **Import-only:** Open / Add more / Drop enter or append Session selection — no output files, no export job.
 * **Write:** Save / Export (unique names under [resolveDesktopOutputDir]) and Save As (exact path).
 * **Preview:** app-private temp only; never becomes [lastSavedFile].
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)
fun launchDesktopWindow() = application {
    me.rosuh.easywatermark.ui.StartupTrace.mark("host_create_start")
    if (System.getProperty("ewm.preview.probe") == "true" ||
        System.getenv("EWM_PREVIEW_PROBE") == "1"
    ) {
        // application{} is a Composable — do not reset on every recomposition.
        if (!PreviewSourceReuseProbe.enabled) {
            PreviewSourceReuseProbe.enabled = true
            PreviewSourceReuseProbe.reset()
            println("PREVIEW_REUSE_PROBE enabled")
        }
    }
    // ADR-0028: process-wide Coil ImageLoader (path ProductThumb Fetcher).
    me.rosuh.easywatermark.ui.image.installProductImageLoaderFactory()
    // Persist window state under OS-native app-data (J3 DesktopAppPaths; legacy ~/.easywatermark
    // copy-forward when empty). Headless/demo witnesses stay under build/ (Main.kt).
    val appDataDir = remember { resolveDesktopAppDataDir() }
    // Real Save/Export batch destination (unique names). User can change via export-sheet
    // folder chooser. Save As uses the user-chosen file path exactly.
    val outputDirState = remember { mutableStateOf(resolveDesktopOutputDir()) }
    var outputDir by outputDirState
    // ONE repository + editor for the window's lifetime (DataStore forbids a second active store per file).
    val repo = remember { DesktopWatermarkFlow.buildRepository(dir = appDataDir) }
    val editor = remember { WatermarkConfigEditor(repo) }
    // the output-prefs repo the save flow reads (empty store → the shared (JPEG, 80) default).
    val userConfigRepo = remember { DesktopWatermarkFlow.buildUserConfigRepository(dir = appDataDir) }
    // Shared session + Desktop export port (unique destination). Preview uses runSaveFlow temp;
    // Save As uses DesktopSaveAsDestination.renderAndSaveExact.
    // outputDirProvider always reads the latest folder (chooser can change mid-session).
    val fontAccess = remember { me.rosuh.easywatermark.font.DesktopWatermarkFontAccess() }
    val session = remember {
        WatermarkSessionViewModel(
            waterMarkRepo = repo,
            userConfigRepo = userConfigRepo,
            exportPipeline = DesktopExportPipelinePort(
                outputDirProvider = { outputDirState.value },
                fontAccess = fontAccess,
            ),
        )
    }
    me.rosuh.easywatermark.ui.StartupTrace.markOnce("app_create_end")
    val exportJobState by session.exportJobState.collectAsState()
    // What the window composition reads of the export: whether it runs, which changes twice per
    // export. Its counts change on every photo and are read inside the export's own composables.
    val exportRunning by remember { derivedStateOf { exportJobState.isSaving } }
    // ///: the Desktop templates Room DB (commonMain Room via the desktopMain
    // BundledSQLiteDriver builder), now under the stable app-data dir and seeded from the shared desktopMain
    // seed resource on first creation (Chinese for `zh` locales, English otherwise). Room is
    // single-instance-per-file; the process exits on window close, releasing the DB.
    val templateDb = remember {
        val seedFile = File(appDataDir, "seed-ewm-db-default.db").also { unpackDefaultTemplateSeed(it) }
        buildTemplateDatabase(appDataDir, seedFile)
    }
    val templateRepo = remember { TemplateRepository(templateDb.templateDao(), Dispatchers.IO) }
    val templateEditor = remember { TemplateEditor(templateRepo) }
    // Collect the saved templates into state (remember the Flow so collection is stable across recompositions).
    val templates by remember { templateRepo.getAllTemplate() }.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val fontSession = remember(fontAccess, scope) {
        me.rosuh.easywatermark.ui.FontPanelSession(
            access = fontAccess,
            scope = scope,
            applySelection = { _, ref, styles ->
                session.applyConfig(WatermarkConfigChange.FontSelection(ref, styles))
                true
            },
        )
    }
    var filmstripSwitchJob by remember { mutableStateOf<Job?>(null) }
    // ⌘0 / Ctrl+0 bumps it: the editor restores the stage's full view (EditorScreen(resetViewRequest)).
    var resetViewRequest by remember { mutableStateOf(0) }
    // A popover, menu, dialog or the typing state of the editor holds the keyboard
    // (EditorScreen(onModalLayerChange)): the window's commands and the File menu wait meanwhile.
    var editorModalLayer by remember { mutableStateOf(false) }
    val previewImages = remember {
        PreviewImageRepository<ImageBitmap>(
            ownerScope = scope,
            approxBytes = { PreviewImageRepository.approxImageBitmapBytes(it) },
        )
    }
    val iconCache = remember { WatermarkIconCache<ImageBitmap>() }
    val stickerCatalogMutex = remember { Mutex() }
    val stickerActionGen = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    DisposableEffect(previewImages) {
        onDispose {
            previewImages.closeFromOwner()
            iconCache.invalidate()
        }
    }
    var status by remember {
        mutableStateOf(sharedString(Res.string.desktop_ready_status))
    }
    // What the user should see of import, Save As and drop goes to a toast (Toast page); `status`
    // stays a log nobody reads.
    val toasts = rememberEwmToastState()
    // Surface shared export progress when an explicit Save/Export batch is running (collected, not
    // read in composition: a progress tick must not recompose the window).
    LaunchedEffect(session) {
        session.exportJobState.collect { job ->
            if (job.isSaving && job.totalCount > 0) {
                status = "Session export ${job.completedCount}/${job.totalCount}…"
            }
        }
    }
    // Import, Save As and batch export: long, and an import appends to the batch it read when it
    // began, so photo removal waits for them. Template writes are short and never touch the batch:
    // counted apart, so one ending never ends the other's busy.
    var fileJobs by remember { mutableIntStateOf(0) }
    var templateJobs by remember { mutableIntStateOf(0) }
    val busy by remember { derivedStateOf { fileJobs > 0 || templateJobs > 0 } }
    // Last REAL save only (explicit Export / Save As). Never Preview temp, never Open/Drop import.
    var lastSavedFile by remember { mutableStateOf<File?>(null) }
    // packaged Desktop launches do not have the repository as their working directory. Keep the
    // interactive preview temp beside the existing per-user config/DB state instead of under `build/`.
    val previewFile = remember { File(appDataDir, "preview/preview.img").apply { parentFile?.mkdirs() } }
    // / C2: output prefs drive the shared SaveExportSheetShell (Android Compose export panel).
    var outputFormat by remember { mutableStateOf(ImageFormat.JPEG) }
    var outputQuality by remember { mutableStateOf(80) }
    // C2: product export chrome = shared SaveExportSheetShell; FS write/share stay platform edges.
    var showSaveSheet by remember { mutableStateOf(false) }
    // The photos the last batch export ran on: its result shows for that batch only.
    var exportRanOn by remember { mutableStateOf<List<MediaRef>?>(null) }
    // About open-source overlay (shared OpenSourceScreen; same as Android/iOS).
    var showOpenSource by remember { mutableStateOf(false) }
    // ADR-0042-D2 / ADR-0032-A3: the window background before any screen has composed (AWT
    // pre-paint, shell letterbox fallback) is Launch's `stage` for the system's light or dark,
    // the colour Launch paints first. The retired photo theme's stored "follow_photo" preference
    // is no longer read (ADR-0027-A1).
    val windowChromeColor = launchWindowFill(androidx.compose.foundation.isSystemInDarkTheme())
    // ADR-0042-D4: then the window background, root fill and mac title band follow the screen on
    // top (DesktopWindowChromeHost).
    val chromeController = remember { SystemChromeController() }
    // ADR-0028: filmstrip/export thumbs via ProductAsyncImage (Coil path Fetcher).
    // U2: watermark config is session/repo-owned — collect once; no parallel mutableStateOf mirrors.
    val waterMark by repo.waterMark.collectAsState(WaterMark.default)
    LaunchedEffect(waterMark.fontRef, waterMark.text) {
        fontSession.syncFromConfig(waterMark.fontRef, waterMark.text)
        fontSession.refreshCurrent(waterMark.fontRef)
    }
    // Live overlay layers (ADR-0033). Never a baked composeOverBackground bitmap.
    var previewPhoto by remember { mutableStateOf<ImageBitmap?>(null) }
    var overlayCell by remember { mutableStateOf<OverlayCell?>(null) }
    /** URI of the Session image that live layers currently represent. */
    var previewReadyUri by remember { mutableStateOf<String?>(null) }
    // Config / import preview refresh (no 250ms debounce; conflator + Source reuse).
    var previewGeneration by remember { mutableStateOf(0) }
    // H0.1-fix: offset-only / draft preview gen — **no** 250ms debounce, light in-memory raster.
    var offsetPreviewGeneration by remember { mutableStateOf(0) }
    // Committed long-edge bucket from Fit+source+container (px). Draft paints stay at 720.
    var committedPreviewMaxEdgePx by remember {
        mutableStateOf(DesktopPreviewRaster.PREVIEW_MAX_EDGE_PX)
    }
    // Last measured preview pane size in layout px (density-applied via onSizeChanged).
    var previewBoxSizePx by remember { mutableStateOf(IntSize.Zero) }
    // ADR-0043-D7: the phone typing state's text draft (narrow windows), painted only, never persisted.
    var previewTextDraft by remember { mutableStateOf<String?>(null) }
    // UI-only CLAMP drag draft (never Session/export). selectionId + offsets.
    // E0: Session owns product route; FileDialog stays Desktop edge.
    val launchUi by session.launchScreenUiStateFlow.collectAsState()
    val productRoute = ProductShellNav.routeFromLaunchUi(launchUi.uiState)
    // Leaving the editor by any path closes its export: the next batch opens without it.
    LaunchedEffect(productRoute) {
        if (productRoute == ProductShellNav.Route.Launch) showSaveSheet = false
    }
    val aboutReturn = ProductShellNav.routeFromLaunchUi(launchUi.aboutReturnUiState)
    val shellBase = ProductShellNav.overlayBase(productRoute, aboutReturn)
    val sessionImages = launchUi.selectedImageList
    LaunchedEffect(Unit) {
        userConfigRepo.userPreferences.first().let {
            outputFormat = it.outputFormat
            outputQuality = it.compressLevel
        }
    }

    /**
     * Resolve one Session [ImageInfo] that owns **both** source path and offset.
     * E1: Session only — curImageInfo → first selected → fixture center (no host byte mirror).
     */
    fun freezeCurrentItemInput(): FrozenItemInput {
        val launch = session.launchScreenUiStateFlow.value
        val selected = launch.selectedImageList
        val item = launch.curImageInfo ?: selected.firstOrNull()
        if (item != null) {
            val path = item.uri.value
            return FrozenItemInput(
                sourcePath = path,
                offsetX = item.offsetX,
                offsetY = item.offsetY,
                label = path,
            )
        }
        return FrozenItemInput(
            sourcePath = null,
            offsetX = 0.5f,
            offsetY = 0.5f,
            label = "<generated 640x480 fixture>",
        )
    }

    fun decodeDesktopIcon(wm: WaterMark): ImageBitmap? {
        if (wm.markMode != me.rosuh.easywatermark.data.model.WatermarkMode.Image) return null
        if (wm.iconUri.value.isBlank()) return null
        val iconFile = File(wm.iconUri.value)
        require(iconFile.isFile) { "Image-mode preview icon is missing: ${wm.iconUri.value}" }
        return iconCache.decoded(wm.iconUri, WatermarkIconCache.ICON_MAX_EDGE_PX) {
            PreviewSourceReuseProbe.recordIconDecode()
            DesktopImageDecoder.decodeThumbnail(
                iconFile.readBytes(),
                maxEdgePx = WatermarkIconCache.ICON_MAX_EDGE_PX,
            )
        }
    }

    fun clearLiveLayers() {
        previewPhoto = null
        overlayCell = null
        previewReadyUri = null
    }

    fun publishLiveLayers(
        gen: Int,
        photo: ImageBitmap,
        overlay: OverlayCell,
        path: String,
        ox: Float,
        oy: Float,
        isDraft: Boolean,
        maxEdge: Int,
        bench: me.rosuh.easywatermark.ui.ClampDragBench.PreviewScope,
        msg: String,
    ): String {
        if (gen != offsetPreviewGeneration) {
            bench.finish(mapOf("staleGen" to true, "isDraft" to isDraft, "maxEdge" to maxEdge))
            return msg
        }
        val isText = session.launchScreenUiStateFlow.value.waterMark.markMode == WatermarkMode.Text
        if (
            !OverlayPreviewPolicy.canPublishLivePhoto(
                selectedPath = path,
                photoPath = path,
                photoWidth = photo.width,
                cellReadyForWidth = overlay.builtForWidth,
                isTextMode = isText,
            )
        ) {
            bench.finish(mapOf("blockedPublish" to true, "isDraft" to isDraft, "maxEdge" to maxEdge))
            return msg
        }
        previewPhoto = photo
        overlayCell = overlay
        previewReadyUri = path
        bench.finish(
            mapOf(
                "offsetX" to ox,
                "offsetY" to oy,
                "hasPreview" to true,
                "isDraft" to isDraft,
                "debounceMs" to 0,
                "saveFlow" to false,
                "maxEdge" to maxEdge,
            ),
        )
        if (PreviewSourceReuseProbe.enabled) {
            val snap = PreviewSourceReuseProbe.snapshot()
            val line =
                """{"event":"publish","isDraft":$isDraft,"path":"$path","sourceDecodes":${snap.sourceDecodes},"composes":${snap.composes},"iconDecodes":${snap.iconDecodes},"maxEdge":$maxEdge}"""
            println("PREVIEW_REUSE_PROBE $line")
            System.getProperty("ewm.preview.probeLog")?.trim()?.takeIf { it.isNotEmpty() }?.let { logPath ->
                runCatching {
                    File(logPath).apply { parentFile?.mkdirs() }.appendText(line + "\n")
                }
            }
        }
        return msg
    }

    suspend fun composeDesktopOverlayCellRaster(
        wm: WaterMark,
        imageWidth: Int,
    ): RasteredWatermarkCell? {
        if (wm.markMode == WatermarkMode.Image && wm.iconUri.value.isBlank()) return null
        val icon = if (wm.markMode == WatermarkMode.Image) {
            decodeDesktopIcon(wm) ?: return null
        } else {
            null
        }
        PreviewSourceReuseProbe.recordCompose()
        val family = if (wm.markMode == WatermarkMode.Text) {
            when (val resolution = fontAccess.resolve(wm.fontRef)) {
                is me.rosuh.easywatermark.font.FontResolution.Success -> resolution.family
                is me.rosuh.easywatermark.font.FontResolution.Failure -> error(resolution.reason)
            }
        } else {
            null
        }
        return CommonWatermarkPipeline.composeCellRaster(
            imageWidth = imageWidth.coerceAtLeast(1),
            config = wm,
            env = DesktopWatermarkTextRenderer.textRasterEnv(),
            icon = icon,
            fontFamily = family,
        )
    }

    suspend fun composeDesktopOverlayCell(wm: WaterMark, imageWidth: Int): ImageBitmap? =
        composeDesktopOverlayCellRaster(wm, imageWidth)?.bitmap

    /**
     * In-memory editor preview: Source reuse + overlay cell. No DataStore first() on this path.
     * Draft updates overlay offset only. Never writes [PreviewPurpose.Watermarked].
     * Never paints Source without a matching overlay. [gen] drops stale publish.
     */
    suspend fun refreshPreviewLight(
        gen: Int,
        overrideOffset: Pair<Float, Float>? = null,
        isDraft: Boolean = false,
    ): String {
        val bench = me.rosuh.easywatermark.ui.ClampDragBench.previewScope(
            if (isDraft) "desktop_draft_preview" else "desktop_offset_preview",
        )
        val frozen = freezeCurrentItemInput()
        val ox = overrideOffset?.first ?: frozen.offsetX
        val oy = overrideOffset?.second ?: frozen.offsetY
        val wm = session.launchScreenUiStateFlow.value.waterMark.withPreviewTextDraft(previewTextDraft)
        val isText = wm.markMode == WatermarkMode.Text
        val maxEdge = DesktopPreviewRaster.maxEdgeForPaint(
            isDraft = isDraft,
            committedBucketPx = committedPreviewMaxEdgePx,
        )
        val path = frozen.sourcePath
        if (path.isNullOrBlank()) {
            bench.finish(mapOf("empty" to true, "isDraft" to isDraft, "maxEdge" to maxEdge))
            return "Preview empty"
        }
        if (isDraft && previewReadyUri == path && overlayCell != null && previewPhoto != null) {
            overlayCell = overlayCell?.withOffset(ox, oy)
            bench.mark("overlayOffset")
            bench.finish(
                mapOf(
                    "offsetX" to ox,
                    "offsetY" to oy,
                    "hasPreview" to true,
                    "isDraft" to true,
                    "debounceMs" to 0,
                    "saveFlow" to false,
                    "maxEdge" to maxEdge,
                ),
            )
            return "Preview overlay offset"
        }
        return try {
            val file = File(path)
            require(file.isFile) {
                "Current Session image is missing or not a regular file: $path"
            }
            val srcKey = PreviewKey(path, maxEdge, PreviewPurpose.SourcePlaceholder)
            val source = previewImages.load(srcKey) {
                withContext(Dispatchers.IO) {
                    DesktopPreviewRaster.decodeSourcePlaceholder(
                        imageBytes = file.readBytes(),
                        maxEdgePx = maxEdge,
                    )
                }
            } ?: error("Source decode returned null")
            bench.mark("source")
            if (
                (wm.markMode == WatermarkMode.Image && wm.iconUri.value.isBlank()) ||
                (wm.markMode == WatermarkMode.Text && wm.text.isBlank())
            ) {
                val emptyOverlay = emptyOverlayCellFor(wm, source.width)
                return publishLiveLayers(
                    gen = gen,
                    photo = source,
                    overlay = emptyOverlay,
                    path = path,
                    ox = ox,
                    oy = oy,
                    isDraft = isDraft,
                    maxEdge = maxEdge,
                    bench = bench,
                    msg = "Preview no sticker ${source.width}x${source.height} maxEdge=$maxEdge",
                )
            }
            val cell = withContext(Dispatchers.Default) {
                composeDesktopOverlayCellRaster(wm, source.width)
            } ?: run {
                clearLiveLayers()
                bench.finish(mapOf("noSticker" to true, "isDraft" to isDraft, "maxEdge" to maxEdge))
                return "Preview no sticker"
            }
            bench.mark("compose")
            val overlay = overlayCellFrom(
                raster = cell,
                config = wm,
                offsetX = ox,
                offsetY = oy,
                builtForWidth = if (isText) source.width else cell.logicalWidth,
            )
            if (
                !OverlayPreviewPolicy.canPublishLivePhoto(
                    selectedPath = path,
                    photoPath = path,
                    photoWidth = source.width,
                    cellReadyForWidth = overlay.builtForWidth,
                    isTextMode = isText,
                )
            ) {
                bench.finish(mapOf("blockedPublish" to true, "isDraft" to isDraft, "maxEdge" to maxEdge))
                return "Preview wait cell"
            }
            publishLiveLayers(
                gen = gen,
                photo = source,
                overlay = overlay,
                path = path,
                ox = ox,
                oy = oy,
                isDraft = isDraft,
                maxEdge = maxEdge,
                bench = bench,
                msg = "Preview live ${source.width}x${source.height} maxEdge=$maxEdge",
            )
        } catch (t: Throwable) {
            bench.mark("error")
            bench.finish(mapOf("error" to true, "isDraft" to isDraft, "maxEdge" to maxEdge))
            "Preview light failed: ${t.message}"
        }
    }

    data class DesktopPreviewPaint(
        val gen: Int,
        val isDraft: Boolean,
        val overrideOffset: Pair<Float, Float>?,
    )

    val paintHandler = remember {
        mutableStateOf<suspend (DesktopPreviewPaint) -> Unit>({ _ -> })
    }
    val paintConflator = remember {
        DraftRenderConflator<DesktopPreviewPaint>(scope) { req ->
            paintHandler.value(req)
        }
    }
    paintHandler.value = { req ->
        status = refreshPreviewLight(
            gen = req.gen,
            overrideOffset = req.overrideOffset,
            isDraft = req.isDraft,
        )
    }
    val persistHandler = remember {
        mutableStateOf<suspend (WatermarkConfigChange) -> Unit>({ _ -> })
    }
    val persistConflator = remember {
        DraftRenderConflator<WatermarkConfigChange>(scope) { change ->
            persistHandler.value(change)
        }
    }
    persistHandler.value = { change ->
        session.dispatchAndAwait(AppIntent.ApplyConfig(change))
        // Same-path style ticks keep last LiveLayers until the new cell publishes.
        offsetPreviewGeneration += 1
        paintConflator.submit(
            DesktopPreviewPaint(
                gen = offsetPreviewGeneration,
                isDraft = false,
                overrideOffset = null,
            ),
        )
    }
    DisposableEffect(paintConflator) {
        onDispose {
            paintConflator.close()
            persistConflator.close()
        }
    }

    fun submitPreviewPaint(isDraft: Boolean, overrideOffset: Pair<Float, Float>? = null) {
        offsetPreviewGeneration += 1
        paintConflator.submit(
            DesktopPreviewPaint(
                gen = offsetPreviewGeneration,
                isDraft = isDraft,
                overrideOffset = overrideOffset,
            ),
        )
    }

    // Both font selection entry points commit through the repository. Repaint only after its
    // fontRef emission so the existing conflator composes the committed font, not a stale snapshot.
    LaunchedEffect(waterMark.fontRef) {
        if (freezeCurrentItemInput().sourcePath != null) {
            submitPreviewPaint(isDraft = false)
        }
    }
    LaunchedEffect(waterMark.markMode, waterMark.iconUri, waterMark.text.isBlank()) {
        if (freezeCurrentItemInput().sourcePath != null) {
            submitPreviewPaint(isDraft = false)
        }
    }

    fun prefetchNeighborWatermarked(focusPath: String, gen: Int) {
        scope.launch(Dispatchers.Default) {
            val list = session.launchScreenUiStateFlow.value.selectedImageList
            val idx = list.indexOfFirst { it.uri.value == focusPath }
            if (idx < 0) return@launch
            val bucket = committedPreviewMaxEdgePx
            for (i in neighborIndices(idx, list.size)) {
                if (gen != offsetPreviewGeneration) return@launch
                val info = list[i]
                val path = info.uri.value
                if (path.isBlank()) continue
                val srcKey = PreviewKey(path, bucket, PreviewPurpose.SourcePlaceholder)
                if (previewImages.peekCached(srcKey) != null) continue
                val file = File(path)
                if (!file.isFile) continue
                runCatching {
                    previewImages.load(srcKey) {
                        withContext(Dispatchers.IO) {
                            DesktopPreviewRaster.decodeSourcePlaceholder(
                                imageBytes = file.readBytes(),
                                maxEdgePx = bucket,
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Recompute committed preview long-edge from the measured pane (density px).
     * Pane-stable: do not fold current source aspect into the bucket (that misses on switch).
     * Same-bucket changes are a no-op (no extra paint).
     */
    fun recomputeCommittedPreviewBucket(box: IntSize = previewBoxSizePx) {
        if (box.width <= 0 || box.height <= 0) return
        // Pane-stable bucket: per-image Fit flips 2560↔1440 on aspect change and misses
        // every filmstrip click (Desktop ImageIO then re-reads the whole file).
        val next = DesktopPreviewRaster.committedMaxEdgePx(box.width, box.height)
        if (next == committedPreviewMaxEdgePx) return
        committedPreviewMaxEdgePx = next
        previewImages.applyWorkingSetCapsFromOwner(
            PreviewWorkingSetBudget.caps(
                longEdgePx = next,
                physicalMemoryBytes = 8L shl 30,
            ),
        )
    }

    /** Measured preview-box size (layout px) → store + recompute pane-stable bucket. */
    fun onPreviewBoxSizeChanged(size: IntSize) {
        if (size.width <= 0 || size.height <= 0) return
        if (size == previewBoxSizePx) return
        previewBoxSizePx = size
        val previous = committedPreviewMaxEdgePx
        recomputeCommittedPreviewBucket(size)
        if (committedPreviewMaxEdgePx != previous && filmstripSwitchJob?.isActive != true) {
            submitPreviewPaint(isDraft = false)
        }
    }

    // Config / import / offset: conflator (one in flight + latest). No 250ms debounce.

    /**
     * Import-only batch (Launch Open, editor Add more, Drop).
     * Updates Session selection and preview via [DesktopSessionImport.commitImport];
     * **never** writes output files or starts export.
     *
     * @param append false = replace selection (Launch Open); true = append unique paths (Add more / Drop).
     */
    fun openImageFilesBatch(files: List<File>, append: Boolean = false) {
        if (files.isEmpty()) return
        scope.launch {
            fileJobs += 1
            status = sharedString(Res.string.desktop_importing, files.size)
            try {
                val prior = session.launchScreenUiStateFlow.value.selectedImageList
                val (msg, ok) = withContext(Dispatchers.IO) {
                    try {
                        val selected = DesktopSessionImport.commitImport(
                            session = session,
                            files = files,
                            existingSelection = prior,
                            append = append,
                            waterMark = repo.waterMark.first(),
                        )
                        // Session paths own source identity — no host full-resolution byte mirror.
                        sharedString(Res.string.desktop_imported, selected.size) to true
                    } catch (t: Throwable) {
                        sharedString(Res.string.desktop_import_failed, t.message ?: "") to false
                    }
                }
                // openImageFilesBatch → Session EnterEditor (productRoute / selection from Session).
                // Preview only — never touch lastSavedFile (import is not an explicit save).
                // H0.1-fix: light in-memory preview (no saveFlow); clear any CLAMP draft.
                if (ok) {
                    // Import now probes source W×H — recompute pane-stable bucket before first paint.
                    recomputeCommittedPreviewBucket()
                    offsetPreviewGeneration += 1
                    val gen = offsetPreviewGeneration
                    status = "$msg · ${refreshPreviewLight(gen = gen, isDraft = false)}"
                    freezeCurrentItemInput().sourcePath?.let { prefetchNeighborWatermarked(it, gen) }
                } else {
                    status = msg
                    toasts.show(msg, EwmToastKind.Failure)
                }
            } finally {
                fileJobs -= 1
            }
        }
    }

    // The file dialog's title: Launch's 选择图片 with no batch yet, else the editor's 添加图片 (guide 07 "桌面" ⌘O).
    val addImagesDialogTitle = stringResource(Res.string.ewm_content_film_add)
    val chooseImagesDialogTitle = stringResource(Res.string.tips_pick_image)

    fun pickOpenImages(owner: java.awt.Frame, append: Boolean = false) {
        val dialog = FileDialog(owner, if (append) addImagesDialogTitle else chooseImagesDialogTitle, FileDialog.LOAD).apply {
            isMultipleMode = true
            setFilenameFilter { _, fileName ->
                fileName.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
            }
            // D3: remember last open directory when available.
            runCatching {
                val prefs = Preferences.userRoot().node("me.rosuh.easywatermark.desktop")
                prefs.get("lastOpenDir", null)?.let { directory = it }
            }
            isVisible = true
            runCatching {
                directory?.let {
                    Preferences.userRoot().node("me.rosuh.easywatermark.desktop").put("lastOpenDir", it)
                }
            }
        }
        val files = DesktopSaveDecision.supportedImageFiles(dialog.files.toList(), IMAGE_EXTENSIONS)
        if (files.isNotEmpty()) openImageFilesBatch(files, append = append)
    }

    /**
     * ⌘O / Ctrl+O and File › Add images… (ADR-0046-D9): always adds to the batch; with no batch yet
     * (Launch) it is Launch's "Choose images" and enters the editor. Replacing the whole batch means
     * going back to Launch.
     */
    fun addImagesFromMenu(owner: java.awt.Frame) {
        pickOpenImages(owner, append = session.launchScreenUiStateFlow.value.selectedImageList.isNotEmpty())
    }

    /**
     * Delete / Backspace in the editor (guide 07 "桌面"): [ref] leaves the batch (the file stays where
     * it is) and the next photo, else the one before, becomes current, as a filmstrip switch does.
     * The batch's only photo stays (an empty batch is Back's). Nothing while an import or export runs.
     */
    fun removePhotoFromBatch(ref: MediaRef) {
        if (fileJobs > 0) return
        val (rest, next) = desktopBatchWithout(session.launchScreenUiStateFlow.value.selectedImageList) { it.uri == ref } ?: return
        filmstripSwitchJob?.cancel()
        filmstripSwitchJob = scope.launch {
            clearLiveLayers()
            // The same objects go back in: the session keeps their offsets (EnterEditor continuing).
            session.dispatchAndAwait(
                AppIntent.EnterEditor(selected = rest, gallerySnapshot = DesktopSessionImport.galleryRows(rest), waterMark = repo.waterMark.first()),
            )
            session.dispatchAndAwait(AppIntent.SelectCurrent(next.uri))
            recomputeCommittedPreviewBucket()
            previewGeneration++
            offsetPreviewGeneration += 1
            val gen = offsetPreviewGeneration
            refreshPreviewLight(gen = gen, isDraft = false)
            if (gen == offsetPreviewGeneration) prefetchNeighborWatermarked(next.uri.value, gen)
        }
    }

    /** Delete / Backspace: the photo the Session holds as current now, not the one the last composition showed. */
    fun removeCurrentPhoto() {
        val ref = session.launchScreenUiStateFlow.value.curImageInfo?.uri ?: return
        removePhotoFromBatch(ref)
    }

    fun openExportSheet() {
        // UI refresh phase 6 (ExportDesktop): on the new editors Export (toolbar, ⌘S, File › Export…)
        // toggles the export page; a running export holds it. The legacy editor keeps its old sheet.
        if (showSaveSheet && !me.rosuh.easywatermark.ui.editor.EditorShellSwitch.forceLegacyEditor) {
            if (!session.exportJobState.value.isSaving) showSaveSheet = false
            return
        }
        if (busy) return
        session.resetJobStatus()
        showSaveSheet = true
    }

    /**
     * ADR-0046-D5: the menu's About. Already on About it only closes the licences page over it;
     * the editor's export panel stays on top, so About waits until it is closed.
     */
    fun openAboutFromMenu() {
        when (launchUi.uiState) {
            me.rosuh.easywatermark.ui.LaunchScreenUiState.About -> showOpenSource = false
            me.rosuh.easywatermark.ui.LaunchScreenUiState.Editor -> if (!showSaveSheet) {
                session.openAbout(me.rosuh.easywatermark.ui.LaunchScreenUiState.Editor)
            }
            else -> session.openAbout(me.rosuh.easywatermark.ui.LaunchScreenUiState.Launch)
        }
    }

    

    // ADR-0026 E2E: optional auto-import without FileDialog.
    // -Dewm.desktop.autoOpen=/path/a.png[,/path/b.png] — colon-separated list also accepted.
    // -Dewm.desktop.forceMarkMode=text|image — pin Content segment for hard-door screenshots.
    // Production launches omit these properties.
    LaunchedEffect(Unit) {
        when (System.getProperty("ewm.desktop.forceMarkMode")?.trim()?.lowercase()) {
            "text", "0" -> session.applyConfig(
                me.rosuh.easywatermark.data.model.WatermarkConfigChange.MarkMode(
                    me.rosuh.easywatermark.data.model.WatermarkMode.Text,
                ),
            )
            "image", "icon", "1" -> session.applyConfig(
                me.rosuh.easywatermark.data.model.WatermarkConfigChange.MarkMode(
                    me.rosuh.easywatermark.data.model.WatermarkMode.Image,
                ),
            )
        }
        // E2E: multiline watermark text for H1/H2 shots (literal \n in property → real newlines).
        System.getProperty("ewm.desktop.forceText")?.trim()?.takeIf { it.isNotEmpty() }?.let { rawText ->
            val text = rawText.replace("\\n", "\n")
            session.applyConfig(
                me.rosuh.easywatermark.data.model.WatermarkConfigChange.Text(text),
            )
        }
        val raw = System.getProperty("ewm.desktop.autoOpen")?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            val files = raw.split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { File(it) }
                .filter { it.isFile }
            if (files.isNotEmpty()) {
                openImageFilesBatch(files, append = false)
            }
        }
        // Agent-only presentation flags (never set in production launches).
        when (System.getProperty("ewm.desktop.openSheet")?.trim()?.lowercase()) {
            "export", "save" -> {
                // Wait one frame so import can enter Editor before export chrome.
                kotlinx.coroutines.delay(700)
                openExportSheet()
            }
            "about" -> {
                kotlinx.coroutines.delay(400)
                session.openAbout(
                    if (productRoute == ProductShellNav.Route.Editor) {
                        me.rosuh.easywatermark.ui.LaunchScreenUiState.Editor
                    } else {
                        me.rosuh.easywatermark.ui.LaunchScreenUiState.Launch
                    },
                )
            }
        }
    }

    // Drop → same import-only batch as Open / Add more (append when editor already has images).
    val importBatchLatest = rememberUpdatedState(
        newValue = { files: List<File>, append: Boolean -> openImageFilesBatch(files, append) },
    )
    val busyLatest = rememberUpdatedState(busy)
    val dropTarget = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                if (busyLatest.value) {
                    status = sharedString(Res.string.desktop_drop_busy)
                    toasts.show(status)
                    return false
                }
                val files = supportedImageFiles(event)
                if (files.isEmpty()) {
                    // The argument only feeds translations that still name the extensions.
                    status = sharedString(
                        Res.string.desktop_drop_unsupported,
                        IMAGE_EXTENSIONS.joinToString(", "),
                    )
                    toasts.show(status, EwmToastKind.Failure)
                    return false
                }
                // Drop is import-only: same openImageFilesBatch as Open / Add more.
                val append = session.launchScreenUiStateFlow.value.selectedImageList.isNotEmpty()
                importBatchLatest.value(files, append)
                return true
            }
        }
    }

    /**
     * Save As: production exact-write via [DesktopSaveAsDestination.renderAndSaveExact]
     * (not [DesktopSaveDecision.resolveUniqueOutputFile], not preview temp).
     */
    fun saveAsExactPath(window: java.awt.Frame, dialogTitle: String) {
        if (busy) return
        val dialog = FileDialog(window, dialogTitle, FileDialog.SAVE).apply {
            val fmt = outputFormat
            file = "watermarked.${fmt.fileExtension}"
            isVisible = true
        }
        val dir = dialog.directory ?: return
        val name = dialog.file ?: return
        val userChosen = File(dir, name)
        scope.launch {
            fileJobs += 1
            try {
                // Immutable job snapshot before filesystem IO (C2 attempt 2):
                // same-item path+offset + config + prefs → DesktopRenderRequest, then IO only reads
                // bytes / render / exact write with that frozen request.
                val frozen = freezeCurrentItemInput()
                val config = repo.waterMark.first()
                val prefs = userConfigRepo.userPreferences.first()
                val request = DesktopRenderRequest(
                    config = config,
                    prefs = prefs,
                    offsetX = frozen.offsetX,
                    offsetY = frozen.offsetY,
                )
                val out = withContext(Dispatchers.IO) {
                    val imageBytes: ByteArray = when {
                        frozen.sourcePath != null -> {
                            val file = File(frozen.sourcePath)
                            require(file.isFile) {
                                "Current Session image is missing or not a regular file: ${frozen.sourcePath}"
                            }
                            file.readBytes()
                        }
                        else -> DesktopWatermarkComposer.sampleBackgroundPng(width = 640, height = 480)
                    }
                    val saved = DesktopSaveAsDestination.renderAndSaveExact(
                        imageBytes = imageBytes,
                        request = request,
                        userChosen = userChosen,
                        fontAccess = fontAccess,
                    )
                    File(saved.output.value)
                }
                // Explicit Save As branch — track as last real save for Reveal/Open folder.
                lastSavedFile = out
                status = sharedString(Res.string.desktop_saved_as, out.path)
                // Toast page: "已另存为：tower-portrait-ewm.jpg", the name only.
                toasts.show(sharedString(Res.string.desktop_saved_as, out.name), EwmToastKind.Success)
            } catch (t: Throwable) {
                status = sharedString(Res.string.desktop_save_as_failed, t.message ?: "")
                toasts.show(status, EwmToastKind.Failure)
            } finally {
                fileJobs -= 1
            }
        }
    }

    // E2 close policy: cancel in-flight export, then exit. Durable WaterMark DataStore is not wiped.
    // Presentation-only state (preview bitmap, sheets) dies with the process; Session product route
    // is not mirrored as a host owner. Editor back uses session.onBackPressed() → Launch + discard batch.
    fun closeDesktopWindow() {
        session.cancelExport()
        exitApplication()
    }

    // ADR-0026 E2E: optional initial size via -Dewm.desktop.widthDp / -Dewm.desktop.heightDp.
    val e2eW = System.getProperty("ewm.desktop.widthDp")?.toFloatOrNull()
    val e2eH = System.getProperty("ewm.desktop.heightDp")?.toFloatOrNull()
    // Form-inspector E2E: 0=Content 1=Style 2=Layout (default Content).
    val e2eInspectorTab = System.getProperty("ewm.desktop.inspectorTab")?.toIntOrNull() ?: 0
    val windowState = if (e2eW != null && e2eH != null && e2eW > 0f && e2eH > 0f) {
        rememberWindowState(width = e2eW.dp, height = e2eH.dp)
    } else {
        rememberWindowState()
    }
    var desktopFrame by remember { mutableStateOf<java.awt.Frame?>(null) }
    me.rosuh.easywatermark.ui.StartupTrace.markOnce("host_set_content")
    val startupExitMs = System.getenv("EWM_STARTUP_TRACE_EXIT_MS")?.toLongOrNull()
    if (startupExitMs != null) {
        LaunchedEffect(startupExitMs) {
            kotlinx.coroutines.delay(startupExitMs)
            closeDesktopWindow()
        }
    }
    SwingWindow(
        onCloseRequest = ::closeDesktopWindow,
        title = stringResource(Res.string.desktop_window_title),
        icon = painterResource(Res.drawable.ic_app_icon_window),
        state = windowState,
        init = { composeWindow ->
            // Client properties are ignored after the window is displayable.
            applyProductWindowChrome(composeWindow, windowChromeColor)
        },
        onPreviewKeyEvent = preview@{ event ->
            // This handler sees a key before the focused layer does: while an editor layer holds the
            // keyboard, every key is the layer's.
            if (productRoute == ProductShellNav.Route.Editor && editorModalLayer) return@preview false
            // Guide 07 "桌面": ⌘0 / Ctrl+0 restores the stage's full view in the editor (a text field
            // has no use for the chord). Delete is the editor's own, after the focused control.
            if (productRoute == ProductShellNav.Route.Editor && isDesktopResetViewChord(event)) {
                resetViewRequest += 1
                return@preview true
            }
            // H6: the window also answers ⌘O and ⌘S itself (the menu carries the same accelerators).
            // ⌘⇧S is left to the menu's Save As… accelerator: before, it was swallowed here as ⌘S.
            when (DesktopFileCommand.of(event)) {
                DesktopFileCommand.AddImages -> {
                    // Frame from content SideEffect.
                    desktopFrame?.let { addImagesFromMenu(it) }
                    true
                }
                DesktopFileCommand.Export -> {
                    if (productRoute == ProductShellNav.Route.Editor) {
                        openExportSheet()
                        true
                    } else {
                        false
                    }
                }
                DesktopFileCommand.SaveAs, null -> false
            }
        },
    ) {
        // H6: MenuBar + KeyShortcut (Cmd/Ctrl) from DesktopFileCommand. Guide 07 "桌面": File holds
        // Add images… · Export… · Save As…; About is the app menu's (macOS) or Help's (Windows, Linux).
        val isMac = isMacOs()
        val inEditor = productRoute == ProductShellNav.Route.Editor
        // An editor layer holding the keyboard disables the File menu too (its accelerators with it).
        val layerOpen = inEditor && editorModalLayer
        // The new editors' open export counts as a layer, yet File › Export… (⌘S) closes it again (ExportDesktop).
        val exportToggles = inEditor && showSaveSheet && !me.rosuh.easywatermark.ui.editor.EditorShellSwitch.forceLegacyEditor
        val saveAsDialogTitle = stringResource(Res.string.desktop_save_as_dialog_title)
        MenuBar {
            Menu(stringResource(Res.string.desktop_menu_file), mnemonic = 'F') {
                Item(
                    stringResource(Res.string.desktop_menu_add_images),
                    enabled = !layerOpen,
                    shortcut = DesktopFileCommand.AddImages.keyShortcut(isMac),
                    onClick = { addImagesFromMenu(window) },
                )
                // Export and Save As act on the editor's batch: nothing to act on elsewhere.
                Item(
                    stringResource(Res.string.desktop_menu_export),
                    enabled = inEditor && (!layerOpen || exportToggles),
                    shortcut = DesktopFileCommand.Export.keyShortcut(isMac),
                    onClick = { openExportSheet() },
                )
                Item(
                    stringResource(Res.string.desktop_save_as),
                    enabled = inEditor && !layerOpen,
                    shortcut = DesktopFileCommand.SaveAs.keyShortcut(isMac),
                    onClick = { saveAsExactPath(window, dialogTitle = saveAsDialogTitle) },
                )
            }
            // ADR-0046-D5: About lives in the application menu; macOS gets it from the about handler below.
            if (!isMac) {
                Menu(stringResource(Res.string.desktop_menu_help), mnemonic = 'H') {
                    Item(stringResource(Res.string.about_title_about), onClick = { openAboutFromMenu() })
                }
            }
        }
        // macOS: "About EasyWatermark" in the application menu (named after the packaged app; a dev
        // run shows the JVM's name). The handler is process-wide, so it goes when the window does.
        val openAboutLatest = rememberUpdatedState(::openAboutFromMenu)
        DisposableEffect(isMac) {
            val desktop = if (isMac && Desktop.isDesktopSupported()) Desktop.getDesktop() else null
            val installed = desktop != null && desktop.isSupported(Desktop.Action.APP_ABOUT) && try {
                desktop.setAboutHandler { openAboutLatest.value() }
                true
            } catch (_: Throwable) {
                false
            }
            onDispose {
                if (installed) runCatching { desktop?.setAboutHandler(null) }
            }
        }
        SideEffect {
            desktopFrame = window
        }
        LaunchedEffect(window) {
            realizeMacTitleBarAfterShown(window, chromeController.top.stage)
        }
        AppTheme(
            density = EwmDensity.Pointer,
            chromeController = chromeController,
            chromeHost = remember(window) { DesktopWindowChromeHost(window) },
        ) {
            // I3: Desktop platformMotionPolicy is Full (no OS reduce-motion API).
            // Window-root fill (the top screen's `stage`) paints edge-to-edge (including under
            // macOS traffic lights). Launch/About are full-bleed; Editor insets interactive chrome
            // below the lights.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(chromeController.top.stage) },
            ) {
            ProvideMotionPolicy(platformMotionPolicy()) {
            // ADR-0044-D10 / guide 05: Desktop has no haptics.
            me.rosuh.easywatermark.ui.haptics.ProvideEwmHaptics(me.rosuh.easywatermark.ui.haptics.EwmHaptics.None) {
            // E1: Session-only current for filmstrip (no host selectedSessionImage mirror).
            val selectedForStrip = launchUi.curImageInfo
                ?: sessionImages.firstOrNull()
            val aboutPainter = SharedProductDrawables.aboutPainter()
            val backPainter = SharedProductDrawables.backPainter()
            val addPainter = SharedProductDrawables.pickerImagePainter()
            val savePainter = SharedProductDrawables.savePainter()
            val logoToolbarPainter = SharedProductDrawables.logoToolbarPainter()
            val templateListPainter = SharedProductDrawables.templateListPainter()

            // Export, shared by the new editors' export (UI refresh phase 6: the inspector's export
            // page, the Sheet of narrow windows) and the legacy editor's old sheet further down.
            val legacyExport = me.rosuh.easywatermark.ui.editor.EditorShellSwitch.forceLegacyEditor
            val chooseFolderTitle = stringResource(Res.string.desktop_choose_folder_dialog_title)
            val exportErrorGeneric = stringResource(Res.string.dialog_save_error_generic)
            val pickExportFolder: () -> Unit = {
                DesktopExportFolderChooser.choose(
                    owner = window,
                    title = chooseFolderTitle,
                    current = outputDir,
                )?.let { picked ->
                    outputDir = picked
                    status = "Export folder: ${picked.path}"
                }
            }
            val runBatchExport: () -> Unit = {
                val exportItems = sessionImages
                exportRanOn = exportItems.map { it.uri }
                scope.launch {
                    fileJobs += 1
                    try {
                        if (exportItems.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                session.exportAndAwait(exportItems)
                            }
                            var last: File? = null
                            for (info in exportItems) {
                                val outPath = (info.result?.data as? MediaRef)?.value
                                if (outPath != null) last = File(outPath)
                            }
                            // Explicit batch Export branch — track last real save for Reveal.
                            last?.let { lastSavedFile = it }
                            val exp = session.exportJobState.value
                            // I0: counts + destination path; no raw exception text.
                            status = "Exported ${exp.successCount}/${exp.totalCount} " +
                                "(${exp.failureCount} failed) → ${outputDir.path}"
                        } else {
                            // Fixture-only path (no session selection). Not a Session batch —
                            // markExportFinished is allowed here only (D5 U4).
                            val out = withContext(Dispatchers.IO) {
                                val fmt = userConfigRepo.userPreferences.first().outputFormat
                                val target = DesktopSaveDecision.resolveUniqueOutputFile(outputDir, fmt)
                                val o = DesktopWatermarkFlow.runSaveFlow(
                                    repo, userConfigRepo, outputFile = target,
                                    offsetX = 0.5f, offsetY = 0.5f,
                                    fontAccess = fontAccess,
                                )
                                File(o.outputPath)
                            }
                            lastSavedFile = out
                            session.markExportFinished(completedCount = 1, totalCount = 1)
                            status = "Saved: ${out.path}"
                        }
                    } catch (_: Throwable) {
                        // I0: never surface raw Throwable.message in product chrome.
                        status = exportErrorGeneric
                    } finally {
                        fileJobs -= 1
                    }
                }
            }
            val revealExportFolder: () -> Unit = {
                // In the file manager: the folder of the last real save, else the export folder.
                val folder = lastSavedFile?.parentFile ?: outputDir
                if (Desktop.isDesktopSupported()) {
                    try {
                        Desktop.getDesktop().open(folder)
                    } catch (_: Throwable) {
                        status = "Open folder failed"
                    }
                }
            }
            val exportBinding = me.rosuh.easywatermark.ui.export.EditorExportBinding(
                open = showSaveSheet && !legacyExport,
                running = exportRunning,
                onDismiss = { if (!session.exportJobState.value.isSaving) showSaveSheet = false },
                onCancel = { session.cancelExport() },
            ) {
                val items = sessionImages
                val recovery = me.rosuh.easywatermark.ui.save.ExportRecoveryUi.fromJobState(exportJobState, items.size)
                me.rosuh.easywatermark.ui.export.EditorExportPanel(
                    recovery = recovery,
                    items = me.rosuh.easywatermark.ui.export.editorExportItems(
                        items,
                        running = exportJobState.isSaving,
                        finished = exportJobState.isFinished,
                    ),
                    format = outputFormat,
                    quality = outputQuality,
                    destination = me.rosuh.easywatermark.ui.export.EditorExportDestination.Folder(
                        desktopFolderDisplayPath(outputDir),
                        pickExportFolder,
                    ),
                    onFormatChange = { fmt ->
                        scope.launch {
                            userConfigRepo.updateFormat(fmt)
                            outputFormat = fmt
                        }
                    },
                    onQualityChange = { q ->
                        scope.launch {
                            userConfigRepo.updateCompressLevel(q)
                            outputQuality = q
                        }
                    },
                    onExport = runBatchExport,
                    onCancel = { session.cancelExport() },
                    onRetryFailed = runBatchExport,
                    view = me.rosuh.easywatermark.ui.export.EditorExportAction(
                        recovery.hasAnySuccess || lastSavedFile != null,
                        revealExportFolder,
                    ),
                    startEnabled = !busy,
                    ranOn = exportRanOn,
                )
            }

            // Drop is import-only on Launch and Editor (never writes output).
            val shellModifier = Modifier.fillMaxSize()
                .dragAndDropTarget(shouldStartDragAndDrop = { hasFileList(it) }, target = dropTarget)
            ProductShellHost(
                route = productRoute,
                aboutReturn = aboutReturn,
                chromeColor = windowChromeColor,
                openSourceOpen = showOpenSource,
            ) { route ->
            when (route) {
                ProductShellNav.Route.Launch -> {
                    // Full-bleed like About: Launch has no top chrome. Insetting the
                    // Surface left a dark title band (parent fill does not show through
                    // AnimatedContent). Logo / pick / About sit well below the lights.
                    // ADR-0045: the saved watermark (null until DataStore has answered) is the
                    // backdrop; fonts and stickers resolve as the editor preview resolves them.
                    val savedWatermark by remember { repo.waterMark }.collectAsState<WaterMark, WaterMark?>(null)
                    val launchMarkAccess = remember {
                        me.rosuh.easywatermark.ui.launch.LaunchMarkAccess(fontAccess) { wm ->
                            withContext(Dispatchers.IO) { decodeDesktopIcon(wm) }
                        }
                    }
                    // LaunchDesktopDrop: the whole window shows the drag; the drop itself is
                    // the window's import-only drop.
                    var launchDragOver by remember { mutableStateOf(false) }
                    val launchDrop = remember(dropTarget) {
                        object : DragAndDropTarget {
                            override fun onEntered(event: DragAndDropEvent) { launchDragOver = true }
                            override fun onExited(event: DragAndDropEvent) { launchDragOver = false }
                            override fun onEnded(event: DragAndDropEvent) { launchDragOver = false }
                            override fun onDrop(event: DragAndDropEvent): Boolean {
                                launchDragOver = false
                                return dropTarget.onDrop(event)
                            }
                        }
                    }
                    me.rosuh.easywatermark.ui.LaunchScreen(
                        onPickImage = { pickOpenImages(window, append = false) },
                        onGoAbout = {
                            session.openAbout(me.rosuh.easywatermark.ui.LaunchScreenUiState.Launch)
                        },
                        watermark = savedWatermark,
                        markAccess = launchMarkAccess,
                        dropTarget = true,
                        dragOver = launchDragOver,
                        pickShortcut = DesktopFileCommand.AddImages.label(isMac),
                        modifier = Modifier
                            .fillMaxSize()
                            .dragAndDropTarget(shouldStartDragAndDrop = { hasFileList(it) }, target = launchDrop),
                    )
                }
                ProductShellNav.Route.About -> {
                    // UI is shared AboutScreen; Desktop only wires system edges (browser / prefs).
                    AboutScreen(
                        version = ProductVersion.NAME,
                        rateUrl = ABOUT_URL_RATE,
                        showBounds = waterMark.enableBounds,
                        onToggleBounds = { enabled ->
                            scope.launch {
                                repo.toggleBounds(enabled)
                            }
                        },
                        onOpenSource = { showOpenSource = true },
                        onOpenLink = { url ->
                            openUrlInBrowser(url)?.let { status = it }
                        },
                        onBack = {
                            showOpenSource = false
                            session.onBackPressed()
                        },
                        topBarStartInset = macTrafficLightsStartInset(),
                        modifier = shellModifier,
                    )
                }
                ProductShellNav.Route.Editor -> {
                    var colorDraft by remember(waterMark.textColor) {
                        mutableStateOf(formatArgbHexColor(waterMark.textColor))
                    }
                    val stickerDir = remember(appDataDir) { File(appDataDir, "watermark_icons") }
                    var reloadStickersJob by remember { mutableStateOf<Job?>(null) }
                    var stickers by remember {
                        mutableStateOf(
                            me.rosuh.easywatermark.data.model.StickerCatalog.decode(
                                DesktopIconPersistence.readCatalogText(stickerDir),
                            ),
                        )
                    }
                    fun reloadStickers() {
                        reloadStickersJob?.cancel()
                        reloadStickersJob = scope.launch {
                            val loaded = stickerCatalogMutex.withLock {
                                withContext(Dispatchers.IO) {
                                    me.rosuh.easywatermark.data.model.StickerCatalog.decode(
                                        DesktopIconPersistence.readCatalogText(stickerDir),
                                    )
                                }
                            }
                            stickers = loaded
                        }
                    }
                    fun clearLiveSticker() {
                        val gen = stickerActionGen.incrementAndGet()
                        scope.launch {
                            stickerCatalogMutex.withLock {
                                if (gen != stickerActionGen.get()) return@withLock
                                repo.updateIcon(MediaRef.Empty)
                            }
                        }
                    }
                    // The sticker library's actions, shared by the old icon option (inspector, legacy phone
                    // editor) and the new phone shell's sticker binding (UI refresh phase 4).
                    suspend fun sanitizeSingleOffsetIfNeeded() {
                        val current = session.launchScreenUiStateFlow.value.curImageInfo ?: return
                        if (repo.waterMark.first().tileMode != WatermarkTileMode.CLAMP) return
                        val coerced = me.rosuh.easywatermark.data.model.StickerPlacement
                            .sanitizeLiveSingleOffset(current.offsetX, current.offsetY) ?: return
                        session.applyOffset(
                            current.copy(offsetX = coerced.first, offsetY = coerced.second),
                        )
                    }
                    fun deleteStickers(
                        targets: List<me.rosuh.easywatermark.data.model.Sticker>,
                    ) {
                        if (targets.isEmpty()) return
                        stickerActionGen.incrementAndGet()
                        scope.launch {
                            val ids = targets.map { it.id }.toSet()
                            try {
                                val remaining = stickerCatalogMutex.withLock {
                                    val (decoded, deletedOrphanIcons) = withContext(Dispatchers.IO) {
                                        val next = me.rosuh.easywatermark.data.model.StickerCatalog.removeAll(
                                            DesktopIconPersistence.readCatalogText(stickerDir),
                                            ids,
                                        )
                                        DesktopIconPersistence.writeCatalogText(stickerDir, next)
                                        val decoded = me.rosuh.easywatermark.data.model.StickerCatalog.decode(next)
                                        val remainingIcons = decoded.mapTo(mutableSetOf()) { it.icon.value }
                                        val ownedDir = stickerDir.canonicalFile
                                        val orphaned = targets.asSequence()
                                            .map { it.icon.value }
                                            .distinct()
                                            .filter { it !in remainingIcons }
                                            .toList()
                                        orphaned.forEach { path ->
                                            val canonical = File(path).canonicalFile
                                            val owned = canonical.parentFile == ownedDir &&
                                                canonical.name.startsWith("icon-")
                                            if (owned) canonical.delete()
                                        }
                                        decoded to orphaned.toSet()
                                    }
                                    val currentLiveIcon = repo.waterMark.first().iconUri.value
                                    if (currentLiveIcon.isNotEmpty() && currentLiveIcon in deletedOrphanIcons) {
                                        repo.updateIcon(MediaRef.Empty)
                                    }
                                    decoded
                                }
                                reloadStickersJob?.cancel()
                                stickers = remaining
                            } catch (t: Throwable) {
                                if (t is CancellationException) throw t
                                status = "Failed: ${t.message}"
                            }
                        }
                    }
                    val importStickerDialogTitle = stringResource(Res.string.sticker_import)
                    fun importSticker() {
                        val dialog = FileDialog(window, importStickerDialogTitle, FileDialog.LOAD).apply {
                            setFilenameFilter { _, fileName ->
                                fileName.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
                            }
                            isVisible = true
                        }
                        val dir = dialog.directory
                        val name = dialog.file
                        if (dir != null && name != null) {
                            val selected = File(dir, name)
                            val gen = stickerActionGen.incrementAndGet()
                            scope.launch {
                                try {
                                    val copied = withContext(Dispatchers.IO) {
                                        DesktopIconPersistence.persistLibraryIcon(
                                            selected,
                                            stickerDir,
                                            java.util.UUID.randomUUID().toString(),
                                        )
                                    }
                                    val ref = MediaRef(copied.absolutePath)
                                    val sticker = me.rosuh.easywatermark.data.model.Sticker(
                                        id = java.util.UUID.randomUUID().toString(),
                                        icon = ref,
                                    )
                                    val loaded = stickerCatalogMutex.withLock {
                                        val decoded = withContext(Dispatchers.IO) {
                                            val next = me.rosuh.easywatermark.data.model.StickerCatalog.add(
                                                DesktopIconPersistence.readCatalogText(stickerDir),
                                                sticker,
                                            )
                                            DesktopIconPersistence.writeCatalogText(stickerDir, next)
                                            me.rosuh.easywatermark.data.model.StickerCatalog.decode(next)
                                        }
                                        if (gen == stickerActionGen.get()) {
                                            session.applyConfigIf(
                                                stillValid = { gen == stickerActionGen.get() },
                                                change = WatermarkConfigChange.Icon(ref),
                                            )
                                        }
                                        decoded
                                    }
                                    reloadStickersJob?.cancel()
                                    stickers = loaded
                                } catch (t: Throwable) {
                                    if (t is CancellationException) throw t
                                    status = "Failed: ${t.message}"
                                }
                            }
                        }
                    }
                    fun applyBuiltInSticker(key: String, bitmap: ImageBitmap) {
                        val gen = stickerActionGen.incrementAndGet()
                        scope.launch {
                            try {
                                val bytes = DesktopWatermarkTextRenderer.encodePng(bitmap)
                                val file = withContext(Dispatchers.IO) {
                                    DesktopIconPersistence.persistBuiltInPng(
                                        bytes = bytes,
                                        iconsDir = stickerDir,
                                        key = key,
                                    )
                                }
                                if (gen != stickerActionGen.get()) return@launch
                                session.applyConfigIf(
                                    stillValid = { gen == stickerActionGen.get() },
                                    change = WatermarkConfigChange.Icon(MediaRef(file.absolutePath)),
                                ) ?: return@launch
                                if (gen != stickerActionGen.get()) return@launch
                                sanitizeSingleOffsetIfNeeded()
                                submitPreviewPaint(isDraft = false)
                            } catch (t: Throwable) {
                                if (t is CancellationException) throw t
                                status = "Failed: ${t.message}"
                            }
                        }
                    }
                    fun applyUserSticker(sticker: me.rosuh.easywatermark.data.model.Sticker) {
                        val gen = stickerActionGen.incrementAndGet()
                        scope.launch {
                            val applied = stickerCatalogMutex.withLock {
                                if (gen != stickerActionGen.get()) return@withLock false
                                val stillInCatalog = withContext(Dispatchers.IO) {
                                    val existing = DesktopIconPersistence.readCatalogText(stickerDir)
                                    val decoded = me.rosuh.easywatermark.data.model.StickerCatalog.decode(existing)
                                    if (decoded.none { it.id == sticker.id }) {
                                        false
                                    } else {
                                        val next = me.rosuh.easywatermark.data.model.StickerCatalog
                                            .markUsed(existing, sticker.id)
                                        if (next != existing) {
                                            DesktopIconPersistence.writeCatalogText(stickerDir, next)
                                        }
                                        true
                                    }
                                }
                                if (!stillInCatalog || gen != stickerActionGen.get()) return@withLock false
                                session.applyConfigIf(
                                    stillValid = { gen == stickerActionGen.get() },
                                    change = WatermarkConfigChange.Icon(sticker.icon),
                                ) != null
                            }
                            if (!applied || gen != stickerActionGen.get()) return@launch
                            sanitizeSingleOffsetIfNeeded()
                            submitPreviewPaint(isDraft = false)
                        }
                    }
                    // I1: window size in Dp → pure EditorLayoutClass (Expanded on typical Desktop).
                    // UI refresh 5-0: the editor takes the macOS title band itself (`titleBar`): the
                    // inspector's toolbar merges into it, the other layouts stay below it.
                    BoxWithConstraints(modifier = shellModifier) {
                    val layoutClass = remember(maxWidth, maxHeight) {
                        editorLayoutClass(maxWidth.value, maxHeight.value)
                    }
                    me.rosuh.easywatermark.ui.EditorScreen(
                        imageList = sessionImages.map {
                            it.toUiProjection()
                        },
                        waterMark = waterMark,
                        selectedImage = selectedForStrip?.toUiProjection(),
                        templates = templates,
                        icons = me.rosuh.easywatermark.ui.EditorUiIcons(
                            back = backPainter,
                            addMoreImages = addPainter,
                            save = savePainter,
                            about = aboutPainter,
                            templateList = templateListPainter,
                        ),
                        preview = { previewModifier ->
                            // ADR-0043-D7: repaint the cell for each typed draft (source stays resident).
                            val textDraft = me.rosuh.easywatermark.ui.LocalEditorPreviewTextDraft.current
                            LaunchedEffect(textDraft) {
                                if (textDraft != previewTextDraft) {
                                    previewTextDraft = textDraft
                                    submitPreviewPaint(isDraft = false)
                                }
                            }
                            val dragItem = selectedForStrip
                            val selectedPath = dragItem?.uri?.value
                            val chrome = OverlayPreviewPolicy.decide(
                                selectedPath = selectedPath,
                                photoPath = previewReadyUri,
                                photoWidth = previewPhoto?.width,
                                cellReadyForWidth = overlayCell?.builtForWidth,
                                hasThumb = !selectedPath.isNullOrBlank(),
                                isTextMode = waterMark.markMode == WatermarkMode.Text,
                            )
                            val photo = previewPhoto
                            val liveOverlay = overlayCell
                            LiveOverlayPreview(
                                onOffsetCommit = { x, y ->
                                    val live = session.launchScreenUiStateFlow.value.curImageInfo
                                        ?.takeIf { it.uri == dragItem?.uri }
                                    if (live != null && previewReadyUri == live.uri.value) {
                                        session.applyOffset(live.copy(offsetX = x, offsetY = y))
                                        overlayCell = overlayCell?.withOffset(x, y)
                                        offsetPreviewGeneration++
                                        paintConflator.submit(DesktopPreviewPaint(gen = offsetPreviewGeneration, isDraft = false, overrideOffset = null))
                                    }
                                },
                                renderGestureCell = null,
                                renderGestureCellRaster = { config ->
                                    withContext(Dispatchers.Default) {
                                        composeDesktopOverlayCellRaster(config, photo!!.width)
                                            ?: error("Image mode has no sticker cell")
                                    }
                                },
                                chrome = chrome,
                                photo = if (chrome == OverlayPreviewChrome.LiveLayers) photo else null,
                                overlay = if (chrome == OverlayPreviewChrome.LiveLayers) liveOverlay else null,
                                waitThumb = if (chrome == OverlayPreviewChrome.WaitThumb && dragItem != null) {
                                    { thumbMod ->
                                        me.rosuh.easywatermark.ui.image.ProductAsyncImage(
                                            thumb = me.rosuh.easywatermark.ui.image.ProductThumb(
                                                ref = dragItem.uri,
                                                maxEdgePx = me.rosuh.easywatermark.ui.image.ProductThumb.UI_THUMB_MAX_EDGE,
                                            ),
                                            contentDescription = "Watermark preview",
                                            contentScale = ContentScale.Fit,
                                            modifier = thumbMod,
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = previewModifier
                                    .fillMaxSize()
                                    .onSizeChanged { size -> onPreviewBoxSizeChanged(size) }
                                    .padding(12.dp),
                            )
                        },
                        thumbnail = { imageInfo, contentDescription, thumbModifier ->
                            me.rosuh.easywatermark.ui.image.ProductAsyncImage(
                                thumb = me.rosuh.easywatermark.ui.image.ProductThumb(
                                    ref = imageInfo.uri,
                                    maxEdgePx = me.rosuh.easywatermark.ui.image.ProductThumb.UI_THUMB_MAX_EDGE,
                                ),
                                contentDescription = contentDescription,
                                contentScale = ContentScale.Crop,
                                modifier = thumbModifier.background(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            )
                        },
                        optionItem = { spec, selected ->
                            val label = desktopOptionLabel(spec.type)
                            EditorOptionItem(
                                icon = desktopOptionIcon(spec.type),
                                contentDescription = label,
                                label = label,
                                selected = selected,
                            )
                        },
                        colorOption = { optionModifier, mark, onColor ->
                            TextColorOption(
                                currentColor = mark.textColor,
                                customText = colorDraft,
                                enabled = !busy,
                                modifier = optionModifier,
                                showCustomPicker = true,
                                showCustomInput = false,
                                onColorSelected = onColor,
                                onCustomTextChange = { colorDraft = it },
                            )
                        },
                        iconOption = { optionModifier, mark, _ ->
                            val sheetReq = me.rosuh.easywatermark.ui.compose.LocalStickerSheetRequest.current
                            LaunchedEffect(sheetReq) {
                                reloadStickers()
                            }
                            StickerPanelOnIcon(
                                waterMark = mark,
                                userStickers = stickers,
                                modifier = optionModifier,
                                enabled = !busy,
                                useLargeDialog = usesLargeScreenDialog(layoutClass),
                                onAdd = { importSticker() },
                                onApplyBuiltIn = { builtIn, bitmap -> applyBuiltInSticker(builtIn.key, bitmap) },
                                onApplyUser = { applyUserSticker(it) },
                                onDeleteUser = { deleteStickers(listOf(it)) },
                                onDeleteUsers = { deleteStickers(it) },
                                onClear = { clearLiveSticker() },
                            )
                        },
                        onBack = { session.onBackPressed() },
                        onAddMoreImages = { pickOpenImages(window, append = true) },
                        onShowSaveDialog = { openExportSheet() },
                        export = exportBinding,
                        // ADR-0046-D5: About is in the application menu, not the editor toolbar.
                        onGoAboutScreen = null,
                        onClearWatermark = { clearLiveSticker() },
                        // UI refresh phase 4: the new phone shell's sticker panels (narrow windows).
                        stickers = EditorStickerBinding(
                            stickers = stickers,
                            onApplyBuiltIn = { builtIn, bitmap -> applyBuiltInSticker(builtIn.storageKey, bitmap) },
                            onApplyUser = { applyUserSticker(it) },
                            onImport = { importSticker() },
                            onDelete = { deleteStickers(it) },
                            onReload = { reloadStickers() },
                        ),
                        onImageSelected = { info ->
                            filmstripSwitchJob?.cancel()
                            filmstripSwitchJob = scope.launch {
                                val path = info.uri.value
                                clearLiveLayers()
                                session.dispatchAndAwait(
                                    AppIntent.SelectCurrent(info.uri),
                                )
                                recomputeCommittedPreviewBucket()
                                previewGeneration++
                                offsetPreviewGeneration += 1
                                val gen = offsetPreviewGeneration
                                refreshPreviewLight(gen = gen, isDraft = false)
                                if (gen == offsetPreviewGeneration) {
                                    prefetchNeighborWatermarked(path, gen)
                                }
                            }
                        },
                        onConfigChange = { change ->
                            // F2: typed WatermarkConfigChange from shared controls (no from()).
                            // Do not use busy to drop slider ticks — persist+paint conflator keeps
                            // one in flight + latest.
                            if (change is WatermarkConfigChange.FontSelection) {
                                session.applyConfig(change)
                            } else if (change is WatermarkConfigChange.Text) {
                                // The typing state's Done: a commit the conflated slider queue must not
                                // replace with a later change of another kind. Same persist and paint.
                                scope.launch { persistHandler.value(change) }
                            } else {
                                persistConflator.submit(change)
                            }
                            status = "Applied ${change::class.simpleName}"
                        },
                        fontPanelState = fontSession.state,
                        onFontPanelEvent = { event ->
                            when (event) {
                                me.rosuh.easywatermark.ui.FontPanelEvent.ImportFolder -> {
                                    val frame = desktopFrame
                                    if (frame != null) {
                                    scope.launch {
                                        val chosen = withContext(Dispatchers.IO) {
                                            DesktopExportFolderChooser.choose(
                                                frame,
                                                "Import fonts",
                                                File(System.getProperty("user.home")),
                                            )
                                        } ?: return@launch
                                        val generation = fontSession.beginImport()
                                        fontSession.runImport(generation) {
                                            withContext(Dispatchers.IO) {
                                                fontAccess.importDirectory(chosen) {
                                                    !fontSession.importStillCurrent(generation)
                                                }
                                            }
                                        }
                                    }
                                    }
                                }
                                else -> fontSession.onEvent(event)
                            }
                        },
                        onUseTemplate = { template ->
                            val content = template.content
                            if (content != null) {
                                persistConflator.submit(WatermarkConfigChange.Text(content))
                                previewGeneration++
                                status = "Template applied"
                            }
                        },
                        onAddTemplate = { text ->
                            scope.launch {
                                templateJobs += 1
                                status = withContext(Dispatchers.IO) {
                                    try {
                                        templateEditor.add(text)
                                        "Saved template"
                                    } catch (t: Throwable) {
                                        "Failed: ${t.message}"
                                    }
                                }
                                templateJobs -= 1
                            }
                        },
                        onUpdateTemplate = { template ->
                            scope.launch {
                                templateJobs += 1
                                status = withContext(Dispatchers.IO) {
                                    try {
                                        templateEditor.update(template)
                                        "Updated template"
                                    } catch (t: Throwable) {
                                        "Failed: ${t.message}"
                                    }
                                }
                                templateJobs -= 1
                            }
                        },
                        onDeleteTemplate = { template ->
                            scope.launch {
                                templateJobs += 1
                                status = withContext(Dispatchers.IO) {
                                    try {
                                        templateEditor.delete(template)
                                        "Template deleted"
                                    } catch (t: Throwable) {
                                        "Failed: ${t.message}"
                                    }
                                }
                                templateJobs -= 1
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        layoutClass = layoutClass,
                        titleBar = if (isMacOs()) {
                            me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets(
                                top = MacFullWindowContentTopInset,
                                toolbarStart = macTrafficLightsStartInset(),
                            )
                        } else {
                            me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets.None
                        },
                        // ADR-0046-D12: the toolbar tooltips show the File menu's real accelerators.
                        shortcuts = me.rosuh.easywatermark.ui.editor.EditorShortcutLabels(
                            addImages = DesktopFileCommand.AddImages.label(),
                            export = DesktopFileCommand.Export.label(),
                        ),
                        resetViewRequest = resetViewRequest,
                        onRemoveCurrentPhoto = { removeCurrentPhoto() },
                        onModalLayerChange = { editorModalLayer = it },
                        initialInspectorTab = e2eInspectorTab,
                        forcedOptionIndex = if (
                            System.getProperty("ewm.desktop.forceMarkMode")
                                ?.trim()
                                ?.equals("image", ignoreCase = true) == true
                        ) {
                            1
                        } else {
                            0
                        },
                    )
                    } // BoxWithConstraints Editor
                }
            }
            } // ProductShellHost

            OpenSourceOverlayHost(
                visible = showOpenSource,
                onBack = { showOpenSource = false },
                onOpenLink = { url ->
                    openUrlInBrowser(url)?.let { status = it }
                },
                topBarStartInset = macTrafficLightsStartInset(),
            )

            // C2: shared Android Compose export panel; Desktop only implements FS write + reveal/share edges.
            if (showSaveSheet && legacyExport) {
                val exportItems = sessionImages
                // ADR-0028: export thumbs load via ProductAsyncImage; Coil memory cache handles hits.
                val exportTotalFixed = exportItems.size
                val recovery = me.rosuh.easywatermark.ui.save.ExportRecoveryUi.fromJob(
                    isSaving = exportJobState.isSaving,
                    isFinished = exportJobState.isFinished,
                    successCount = exportJobState.successCount.coerceAtLeast(exportJobState.completedCount),
                    failureCount = exportJobState.failureCount,
                    processedCount = exportJobState.processedCount
                        .coerceAtLeast(exportJobState.successCount + exportJobState.failureCount),
                    totalCount = exportJobState.totalCount.takeIf { it > 0 } ?: exportTotalFixed,
                )
                val shareFile = if (exportItems.isEmpty()) lastSavedFile else {
                    exportItems.asReversed().firstNotNullOfOrNull { info ->
                        if (info.jobState is me.rosuh.easywatermark.data.model.JobState.Success) {
                            (info.result?.data as? MediaRef)?.value?.let(::File)
                        } else null
                    }
                }
                val canShareOutputs = recovery.canShare && shareFile != null
                val primaryLabel = when {
                    recovery.isExporting -> stringResource(Res.string.dialog_save_exporting)
                    canShareOutputs -> stringResource(Res.string.share)
                    // Desktop is folder export, not phone album.
                    else -> stringResource(Res.string.desktop_export)
                }
                val resultSummaryText = when {
                    recovery.isExporting -> stringResource(
                        Res.string.dialog_save_export_progress,
                        recovery.processedCount,
                        recovery.totalCount.coerceAtLeast(1),
                    )
                    recovery.isCancelled ->
                        stringResource(Res.string.dialog_save_error_cancelled)
                    recovery.isAllSuccess ->
                        stringResource(
                            Res.string.dialog_save_export_done_success,
                            recovery.successCount,
                            recovery.totalCount.coerceAtLeast(1),
                        )
                    recovery.isFinished && recovery.successCount > 0 && recovery.failureCount > 0 ->
                        stringResource(
                            Res.string.dialog_save_export_done_partial,
                            recovery.successCount,
                            recovery.totalCount.coerceAtLeast(1),
                            recovery.failureCount,
                        )
                    recovery.isFinished && recovery.successCount == 0 ->
                        stringResource(
                            Res.string.dialog_save_export_done_failed,
                            recovery.totalCount.coerceAtLeast(1),
                        )
                    else -> "${recovery.successCount}/${recovery.totalCount.coerceAtLeast(1)}"
                }
                val statusCd = if (recovery.isExporting) {
                    stringResource(
                        Res.string.dialog_save_export_cd_progress,
                        recovery.processedCount,
                        recovery.totalCount.coerceAtLeast(1),
                        recovery.successCount,
                        recovery.failureCount,
                    )
                } else {
                    stringResource(
                        Res.string.dialog_save_export_cd_done,
                        recovery.processedCount
                            .coerceAtLeast(recovery.successCount + recovery.failureCount),
                        recovery.successCount,
                        recovery.failureCount,
                        recovery.totalCount.coerceAtLeast(1),
                    )
                }
                val destinationLine = stringResource(
                    Res.string.dialog_save_destination_folder,
                    outputDir.path,
                )
                val filenamePolicyLine = stringResource(Res.string.dialog_save_filename_policy_desktop)
                val exportCountTotal =
                    if (recovery.isExporting || recovery.isFinished) {
                        recovery.totalCount.coerceAtLeast(exportTotalFixed.coerceAtLeast(1))
                    } else {
                        0
                    }
                val exportCountSuccess =
                    if (recovery.isExporting || recovery.isFinished) recovery.successCount else 0
                val exportCountFailure =
                    if (recovery.isExporting || recovery.isFinished) recovery.failureCount else 0
                val countsLine = if (exportCountTotal > 0) {
                    stringResource(
                        Res.string.dialog_save_export_counts,
                        exportCountTotal,
                        exportCountSuccess,
                        exportCountFailure,
                    )
                } else {
                    ""
                }
                // Show cancellation or failure without destination prose.
                val outcomeDetailLine = when {
                    recovery.isCancelled ->
                        stringResource(Res.string.dialog_save_error_cancelled)
                    recovery.isAllFailed ->
                        stringResource(Res.string.dialog_save_error_generic)
                    else -> ""
                }
                val chooseFolderLabel = stringResource(Res.string.desktop_choose_folder)
                // Bottom sheet (not center dialog): matches phone export chrome; avoids
                // floating mid-window panel on Desktop (owner 2026-08-10).
                SaveExportSheetShell(
                    items = exportItems,
                    useLargeDialog = false,
                    selectedFormat = outputFormat,
                    quality = outputQuality,
                    primaryActionLabel = primaryLabel,
                    primaryActionEnabled = !exportJobState.isSaving && !busy,
                    // Open folder depends on last explicit save (Export or Save As), not batch finished.
                    showOpenGallery = lastSavedFile != null && !exportJobState.isSaving,
                    exportListSubtitle = resultSummaryText,
                    imageCount = exportTotalFixed,
                    isExporting = recovery.isExporting,
                    showCancelButton = recovery.showCancel,
                    onCancelClick = { session.cancelExport() },
                    showRetryFailedButton = recovery.showRetryFailed,
                    onRetryFailedClick = { runBatchExport() },
                    statusContentDescription = statusCd,
                    destinationLine = destinationLine,
                    filenamePolicyLine = filenamePolicyLine,
                    countsLine = countsLine,
                    outcomeDetailLine = outcomeDetailLine,
                    exportTotalCount = exportCountTotal,
                    exportSuccessCount = exportCountSuccess,
                    exportFailureCount = exportCountFailure,
                    onChooseDestination = pickExportFolder,
                    chooseDestinationLabel = chooseFolderLabel,
                    itemKey = { it.uri.value },
                    onDismiss = {
                        if (!exportJobState.isSaving) showSaveSheet = false
                    },
                    onFormatClick = { fmt ->
                        scope.launch {
                            userConfigRepo.updateFormat(fmt)
                            outputFormat = fmt
                        }
                    },
                    onQualityChange = { q ->
                        scope.launch {
                            userConfigRepo.updateCompressLevel(q)
                            outputQuality = q
                        }
                    },
                    onExportClick = {
                        if (canShareOutputs) {
                            // E09 share substitute: reveal folder of last real save (never preview).
                            val file = shareFile
                            if (file != null && Desktop.isDesktopSupported()) {
                                try {
                                    Desktop.getDesktop().open(file.parentFile ?: file)
                                } catch (_: Throwable) {
                                    status = exportErrorGeneric
                                }
                            }
                        } else {
                            runBatchExport()
                        }
                    },
                    onOpenGalleryClick = {
                        // E10 "open gallery" substitute: reveal output directory.
                        val file = lastSavedFile
                        if (file != null && Desktop.isDesktopSupported()) {
                            try {
                                Desktop.getDesktop().open(file.parentFile ?: file)
                            } catch (t: Throwable) {
                                status = "Open folder failed: ${t.message}"
                            }
                        }
                    },
                ) { info, thumbModifier ->
                    val job = remember(
                        info.uri,
                        exportJobState.processedCount,
                        exportJobState.successCount,
                        exportJobState.failureCount,
                        exportJobState.isSaving,
                        exportJobState.isFinished,
                    ) { info.jobState }
                    me.rosuh.easywatermark.ui.save.ExportProgressOverlay(
                        jobState = job,
                        modifier = thumbModifier,
                    ) {
                        me.rosuh.easywatermark.ui.image.ProductAsyncImage(
                            thumb = me.rosuh.easywatermark.ui.image.ProductThumb(
                                ref = info.uri,
                                maxEdgePx = me.rosuh.easywatermark.ui.image.ProductThumb.UI_THUMB_MAX_EDGE,
                            ),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().background(
                                MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        )
                    }
                }
            }
            // Toast page: the window's one toast host (import, Save As, drop), `space-16` above
            // the bottom edge, in the colours of the screen on top. Desktop dialogs are layers
            // on this canvas stacked in creation order, so the host is a popup layer re-created
            // after the export dialog opens (it comes later in this tree): a toast fired while
            // it is up (drop while exporting, Save As) stays visible above it. It is only as
            // wide as a toast and empty when idle, so it takes no clicks then.
            val toastLift = with(androidx.compose.ui.platform.LocalDensity.current) {
                EwmTheme.space.space16.roundToPx()
            }
            androidx.compose.runtime.key(showSaveSheet) {
                androidx.compose.ui.window.Popup(
                    alignment = Alignment.BottomCenter,
                    offset = androidx.compose.ui.unit.IntOffset(0, -toastLift),
                    properties = androidx.compose.ui.window.PopupProperties(focusable = false),
                ) {
                    me.rosuh.easywatermark.ui.EwmTopScreenColors {
                        Box(
                            Modifier.widthIn(max = EwmTheme.size.toastMax + EwmTheme.space.space16 * 2),
                            propagateMinConstraints = false,
                        ) {
                            EwmToastHost(toasts)
                        }
                    }
                }
            }
            } // ProvideEwmHaptics
            } // ProvideMotionPolicy
            } // window-root stage Box
        } // AppTheme
    } // Window
}

/**
 * The export folder as the Desktop export page shows it (ExportDesktop "~/Pictures"): the home folder
 * as `~` on macOS and Linux; the full path elsewhere.
 */
internal fun desktopFolderDisplayPath(dir: File): String {
    val path = dir.path
    val home = System.getProperty("user.home")?.takeIf { it.isNotBlank() } ?: return path
    if (File.separatorChar != '/') return path
    return if (path == home || path.startsWith("$home/")) "~" + path.removePrefix(home) else path
}
