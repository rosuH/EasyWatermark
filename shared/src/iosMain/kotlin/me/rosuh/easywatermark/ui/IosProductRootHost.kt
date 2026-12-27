package me.rosuh.easywatermark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.ComposeUIViewController
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.ProductVersion
import me.rosuh.easywatermark.data.db.buildTemplateDatabase
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.data.model.toUiProjection
import me.rosuh.easywatermark.data.repo.IosIconPersistence
import me.rosuh.easywatermark.data.repo.TemplateRepository
import me.rosuh.easywatermark.domain.TemplateEditor
import me.rosuh.easywatermark.platform.platformMotionPolicy
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.IosExportIcon
import me.rosuh.easywatermark.render.IosImageDecoder
import me.rosuh.easywatermark.render.IosPhotoKitImageSource
import me.rosuh.easywatermark.render.IosPhotoKitNeighborCache
import me.rosuh.easywatermark.render.IosPreviewBench
import me.rosuh.easywatermark.render.IosPreviewImageRepository
import me.rosuh.easywatermark.render.IosPreviewKey
import me.rosuh.easywatermark.render.IosPreviewPurpose
import me.rosuh.easywatermark.render.IosPreviewRaster
import me.rosuh.easywatermark.render.IosTextRasterEnv
import me.rosuh.easywatermark.render.IosWatermarkIconCache
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.OverlayPreviewPolicy
import me.rosuh.easywatermark.render.PhotosDaemonNeighborCache
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.render.PreviewWorkingSetBudget
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.neighborIndices
import me.rosuh.easywatermark.session.AppIntent
import me.rosuh.easywatermark.session.ExportTarget
import me.rosuh.easywatermark.session.IosAppServices
import me.rosuh.easywatermark.session.IosAssetIdentityRegistry
import me.rosuh.easywatermark.session.IosPhotoLibraryAccess
import me.rosuh.easywatermark.session.IosPickGenerationGate
import me.rosuh.easywatermark.session.IosShareExportRouting
import me.rosuh.easywatermark.session.IosSourceStager
import me.rosuh.easywatermark.session.defaultIosAppServices
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_generic
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_persistence
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_exporting
import me.rosuh.easywatermark.shared.generated.resources.editor_stage_preview
import me.rosuh.easywatermark.shared.generated.resources.share
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_allow_all_photos
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_continue
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_denied
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_limited
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_settings
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_title
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.about.OpenSourceOverlayHost
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.export.hasExportableMark
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastState
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import org.jetbrains.compose.resources.stringResource
import platform.Foundation.NSFileManager
import platform.Foundation.NSLock
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSProcessInfo
import platform.darwin.NSObjectProtocol
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPhone
import platform.UIKit.UIViewController

/**
 * iOS product root — production UI is shared [LaunchScreen] / [EditorScreen] / [AboutScreen]; the
 * editor draws the export (phone Sheet, iPad inspector page).
 * Swift only: PHPicker / Share / Save-to-Photos / open URL system edges.
 */
internal enum class LibraryReadBannerKind {
    Limited,
    Denied,
    Restricted,
}

@OptIn(ExperimentalObjCName::class, ExperimentalMaterial3Api::class)
@ObjCName(name = "IosProductRootHost", exact = true)
class IosProductRootHost(
    private val onPickPhoto: () -> Unit,
    private val onPickIcon: () -> Unit,
    private val onPickFontFolder: () -> Unit = {},
    /**
     * Share edge for Swift: one `UIActivityViewController` with every file in [filePaths]; Swift
     * calls `onComplete` once the sheet is done (completed, cancelled or failed) or could not show.
     * ADR-0050: share-only files are deleted then.
     */
    private val onShare: (filePaths: List<String>, onComplete: () -> Unit) -> Unit,
    /**
     * D4: Photos persistence edge for Swift.
     * Signature: `(filePath, checkAccess) { success, message -> … }` — must call the completion
     * after `PHPhotoLibrary.performChanges` finishes (not fire-and-forget). `checkAccess` is true
     * for the first photo of a batch: ask for add-only access before writing it.
     * Kotlin awaits each item before counting a persisted success.
     */
    private val onSaveToPhotos: (
        filePath: String,
        checkAccess: Boolean,
        onComplete: (Boolean, String?) -> Unit,
    ) -> Unit,
    private val onOpenUrl: (url: String) -> Unit = {},
    private val services: IosAppServices = defaultIosAppServices(),
) {
    private val photosSaveEdge: IosPhotosSaveEdge =
        IosPhotosSaveEdge { path, checkAccess, onComplete -> onSaveToPhotos(path, checkAccess, onComplete) }
    /** ADR-0050: export target routing, the share sheet's files and their removal. */
    private val shareWithoutSaving = IosShareWithoutSaving(
        files = IosShareExportRouting.files,
        setTarget = { IosShareExportRouting.target = it },
        present = { paths, onComplete -> onShare(paths, onComplete) },
    )
    private val templateRepo by lazy {
        TemplateRepository(
            buildTemplateDatabase().templateDao(),
            Dispatchers.Default,
        )
    }
    private val templateEditor by lazy { TemplateEditor(templateRepo) }
    /**
     * Host-owned scope for background stage/preview work (not GlobalScope).
     * SupervisorJob alone does **not** swallow child failures: without a
     * [CoroutineExceptionHandler], uncaught throws become K/N process abort
     * (`terminateWithUnhandledException` / SIGABRT on iOS). Log + surface
     * instead of killing the app.
     */
    private val hostScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Main +
            CoroutineExceptionHandler { _, t ->
                statusLine = "Background work failed: ${t.message ?: t::class.simpleName}"
                println(
                    "IosProductRootHost uncaught: ${t.message}\n${t.stackTraceToString()}",
                )
            },
    )
    /**
     * App-owned staged source paths (`ewm_src_*`) for this host generation (E2 dispose).
     * Mutated under [lifecycleLock] together with [disposed] so publish→ownership transfer
     * is atomic w.r.t. [dispose].
     */
    private val ownedStagedPaths = linkedSetOf<String>()
    private var disposed = false
    /** Serializes dispose vs post-publish ownership adoption (Main / delivery continuations). */
    private val lifecycleLock = NSLock()
    private val fontAccess = me.rosuh.easywatermark.font.IosWatermarkFontAccess()
    private val fontSession = FontPanelSession(
        access = fontAccess,
        scope = hostScope,
        applySelection = { _, ref, styles ->
            previewGen += 1
            val gen = previewGen
            val committed = services.session.applyConfigIf(
                stillValid = { !disposed },
                change = WatermarkConfigChange.FontSelection(ref, styles),
            )
            if (committed != null && gen == previewGen) {
                renderPreviewForCurrentSelection(gen = gen, forceWaterMark = committed)
            }
            committed != null
        },
    )

    /** Progressive path-first import (NotificationCenter control plane; zero public API growth). */
    private val progressiveImport = IosProgressiveImportController(
        session = services.session,
        // Session launch already mirrors repo waterMark (SyncWaterMark). Avoid DataStore
        // cold-read on every filmstrip focus — that was a major switch latency tax.
        waterMarkProvider = {
            services.session.launchScreenUiStateFlow.value.waterMark
        },
        hostScope = hostScope,
        hostAlive = { !disposed },
        onSlotsChanged = slotsChanged@{ state ->
            // Keep dispose/leave-editor ownership set aligned with progressive Ready paths.
            // Never take lifecycleLock here: progressive may still hold mutationMutex and
            // releaseEditorMediaResources/dispose take lifecycleLock first — avoid deadlock.
            if (disposed) return@slotsChanged
            val readyOwned = state.slots
                .mapNotNull { (it as? EditorMediaSlot.Ready)?.image?.uri?.value }
                .filter { IosSourceStager.isOwnedSourcePath(it) }
            hostScope.launch {
                if (disposed) return@launch
                lifecycleLock.lock()
                try {
                    if (disposed) return@launch
                    val sessionHeld = services.session.launchScreenUiStateFlow.value
                        .selectedImageList
                        .map { it.uri.value }
                        .toSet()
                    val progressiveGone = ownedStagedPaths.filter { prior ->
                        IosSourceStager.isOwnedSourcePath(prior) &&
                            prior !in readyOwned &&
                            prior !in sessionHeld
                    }
                    ownedStagedPaths.removeAll(progressiveGone.toSet())
                    readyOwned.forEach { ownedStagedPaths.add(it) }
                } finally {
                    lifecycleLock.unlock()
                }
                // A photo that became Ready beside the one on screen; the focus itself comes first.
                val focusPath = currentFocusPath()
                if (focusPath != null && hasLiveLayers() && previewSourcePath == focusPath) {
                    prefetchNeighborWatermarkedPreviews(focusPath)
                }
            }
        },
        onImportChromeChanged = { inProgress ->
            if (inProgress) {
                markedFirstFilmstripPixels = false
                markedFirstWatermarkedPreview = false
            }
        },
        // Import focus Ready only, awaited before its ACK. User settle/tap uses
        // [onUserFocusPreview] instead.
        onFocusReadyForPreview = { focusPath ->
            if (!disposed) {
                bindProgressiveFocus(focusPath, ProgressiveFocusBindMode.ImportPriority)
            }
        },
        // User filmstrip settle / tap / remove: Session already selected; light cancelable bind.
        onUserFocusPreview = { focusPath ->
            if (!disposed) {
                bindProgressiveFocus(focusPath, ProgressiveFocusBindMode.UserScroll)
            }
        },
        onOptimisticFocusPaint = { focusPath ->
            if (!disposed && previewSourcePath != focusPath) {
                clearLiveLayers()
                startSourceLoad(focusPath)
            }
        },
    )

    /**
     * How [bindProgressiveFocus] prioritizes work.
     * - [ImportPriority]: await the focus preview before return (its ACK follows).
     * - [UserScroll]: cancel via [previewGen]; cache-first paint; never full-strip prefetch.
     */
    private enum class ProgressiveFocusBindMode {
        ImportPriority,
        UserScroll,
    }


    /**
     * G4 file-first: host no longer permanently owns multi-item full-res source bytes.
     * Preview / export re-read staged `ewm_src_*` paths. Field retained only for dispose clear.
     */
    private var sourceBytes by mutableStateOf<ByteArray?>(null)
    /** Live photo layer (Source or Library). Never assigned without a matching [overlayCell]. */
    private var previewBitmap by mutableStateOf<ImageBitmap?>(null)
    /** Overlay cell tiled at display time. */
    private var overlayCell by mutableStateOf<OverlayCell?>(null)
    /** Source path that the current LiveLayers were published for. */
    private var previewSourcePath by mutableStateOf<String?>(null)
    private var outputPath by mutableStateOf<String?>(null)
    /** A log nobody reads; what the user should see goes to [toasts]. */
    private var statusLine by mutableStateOf("")
    private val toasts = EwmToastState()
    private var isBusy by mutableStateOf(false)
    private var stickers by mutableStateOf(IosIconPersistence.loadStickers())
    private val stickerCatalogMutex = Mutex()
    private var stickerActionGen: Int = 0
    private var stickerReloadJob: Job? = null
    private var stickerPrewarmJob: Job? = null
    private var stickerSwitchJob: Job? = null
    /**
     * One lifecycle-owned cache/in-flight state machine for source/watermarked/export thumbs.
     * Byte caps follow [PreviewWorkingSetBudget] for the current preview long-edge.
     * Filmstrip UI chrome is Coil-only (R3) — repository Filmstrip purpose is
     * retained for tests/legacy only, not warmed on the product path.
     */
    private val previewImages = IosPreviewImageRepository(hostScope).also { repo ->
        repo.applyWorkingSetCapsFromOwner(
            PreviewWorkingSetBudget.caps(
                longEdgePx = PreviewResolutionPolicy.BUCKET_720,
                physicalMemoryBytes = iosPhysicalMemoryBytes(),
            ),
        )
    }
    /** Current visible bitmap is not a second cache; identity marks whether it is watermarked. */
    private var watermarkedPreviewSourcePath by mutableStateOf<String?>(null)
    /** Unwatermarked Library derivative underlay. Not a cache identity. */
    private var libraryDerivativeBitmap by mutableStateOf<ImageBitmap?>(null)
    private var libraryDerivativePath by mutableStateOf<String?>(null)
    private var previewGen: Int = 0
    /** Numbers the filmstrip switches: only the newest one paints. */
    private var switchTurn: Int = 0
    private var neighborWarmJob: Job? = null
    /** The font the last text cell was rastered with; [cachedIosOverlayCell] needs the same one. */
    private var overlayFont: Pair<WatermarkFontRef, FontFamily>? = null
    private var backgroundObserver: NSObjectProtocol? = null
    /** ADR-0043-D7: the phone typing state's text draft, painted only, never persisted. */
    private var previewTextDraft: String? = null
    private val photoKitResolveFailedIds = linkedSetOf<String>()
    private var photoKitFastPathForTests: (suspend (assetId: String, targetPx: Int) -> ImageBitmap?)? =
        null
    private var photoKitNeighborCache: IosPhotoKitNeighborCache = PhotosDaemonNeighborCache()
    private var lastPhotoKitNeighborIds: Set<String> = emptySet()
    private var lastPhotoKitNeighborTargetPx: Int = 0
    /** Once-per-generation timeline marks for first visible pixels / completed preview. */
    private var markedFirstFilmstripPixels = false
    private var markedFirstWatermarkedPreview = false
    /**
     * Repaints for slider and style ticks whose cell is not in memory: one overlay paint in flight
     * plus the newest. The edit itself is published by [applyLiveConfigEdit] and never waits for a
     * paint, so a long Size / Angle sweep repaints as fast as its cells raster (owner, 2026-12-06:
     * "掉帧"); the slider's thumb follows its own drag (EwmSliderHold), not this echo.
     */
    private val configChangeRenders = IosDraftRenderConflator<Unit>(
        scope = hostScope,
    ) {
        if (disposed) return@IosDraftRenderConflator
        // Same-path style ticks keep last LiveLayers until the new cell publishes.
        // Dropping the photo here paints Coil WaitThumb and the background jumps.
        // The generation is taken here, not at the edit: an edit landing mid-paint must not make
        // the paint in flight stale, or a continuous sweep would never publish.
        previewGen += 1
        val gen = previewGen
        runCatching {
            // The newest published config, not the one current when this paint was queued: a text
            // committed since must not be painted over.
            val committed = services.session.launchScreenUiStateFlow.value.waterMark
            renderPreviewForCurrentSelection(gen = gen, forceWaterMark = committed)
        }.onFailure { t ->
            statusLine = "Failed: ${t.message}"
        }
    }
    /**
     * ADR-0043-D7 typing preview: one draft render in flight plus the latest pending, cell-only
     * against the photo already shown (no source load: every keystroke is a cell, not a decode).
     * Started raster work finishes, but a burst of keystrokes no longer queues one render each.
     */
    private val textDraftRenders = IosDraftRenderConflator<Int>(
        scope = hostScope,
    ) { gen ->
        if (disposed || gen != previewGen) return@IosDraftRenderConflator
        runCatching { renderTextDraftCell(gen) }.onFailure { t -> statusLine = "Failed: ${t.message}" }
    }
    private var isSaving by mutableStateOf(false)
    /**
     * Presentation-only optimistic editor shell while picker IO runs (Session still Launch).
     * E0: Session is product-route owner; this flag only bridges shell until EnterEditor lands.
     */
    private var showEditor by mutableStateOf(false)
    /**
     * Owner 2026-08-15: ask at pick time with a dialog. Never a chrome strip
     * (Launch About icon and Editor top bar stay clear).
     */
    private var libraryReadLaunchVisitActive = false
    private var libraryReadBannerDismissedThisVisit by mutableStateOf(false)
    private var lastLibraryReadCtaUrlForTests: String? = null
    private var showLibraryReadPickDialog by mutableStateOf(false)
    private var libraryReadPickDialogKind by mutableStateOf<LibraryReadBannerKind?>(null)
    private var pendingPickAfterDialog = false
    /** The editor's export (phone Sheet, iPad inspector page); Photos/Share stay Swift callbacks. */
    private var showSaveSheet by mutableStateOf(false)
    /** Store-capture: force phone editor tab / option / template sheet. */
    private var storeCaptureTab by mutableStateOf(0)
    private var storeCaptureOption by mutableStateOf(0)
    private var storeCaptureOpenTemplates by mutableStateOf(0)
    private var outputFormat by mutableStateOf(ImageFormat.JPEG)
    private var outputQuality by mutableStateOf(80)
    /** After a successful sheet export, primary CTA flips to Share (Android parity). */
    private var sheetExportFinished by mutableStateOf(false)
    private var sheetExportCancelRequested by mutableStateOf(false)
    private var sheetPhotosResult by mutableStateOf<PhotosPersistBatchResult?>(null)
    /**
     * The outputs that Photos has, as far as a photo may still have them. Kept across a retry, an edit,
     * a cancel and a new export: a photo that keeps its output is not saved again, one rendered again
     * has a new path.
     */
    private var exportPersistedPaths: Set<String> = emptySet()
    /** Open-source licenses overlay (Android showOpenSource parity). */
    private var showOpenSource by mutableStateOf(false)
    /** Committed decode bucket of the editor pane ([iosPreviewBucket]): the same for every photo. */
    private var committedPreviewBucket by mutableStateOf(PreviewResolutionPolicy.BUCKET_720)
    /**
     * Actual progressive filmstrip cell long-edge pixels from layout measurement.
     * Starts at 0 until the first onSizeChanged; decode falls back to the 128 policy bucket.
     */
    private var measuredFilmstripCellPx by mutableStateOf(0)

    private fun sourcePreviewKey(path: String, bucket: Int = committedPreviewBucket) =
        IosPreviewKey(path, bucket, IosPreviewPurpose.SourcePlaceholder)

    private fun watermarkedPreviewKey(path: String, bucket: Int = committedPreviewBucket) =
        IosPreviewKey(path, bucket, IosPreviewPurpose.Watermarked)

    private fun openAboutFromLaunch() {
        services.session.openAbout(LaunchScreenUiState.Launch)
    }

    private fun openAboutFromEditor() {
        services.session.openAbout(LaunchScreenUiState.Editor)
    }

    private fun closeAbout() {
        showOpenSource = false
        services.session.onBackPressed()
    }

    /** Swift edge: whether the product root is currently showing the editor. */
    /**
     * Simulator store-capture hook. Named scenes match `-storeSeedScene` / `store-seed-*`.
     * Production device builds never call this (Swift caller is simulator-only).
     */
    fun applyStoreCaptureScene(scene: String) {
        // The tab / option / template hooks map onto the new phone editor's dock (EditorScreen).
        when (scene) {
            "photo", "style", "color", "layout" -> {
                val second = services.session.launchScreenUiStateFlow.value.selectedImageList
                    .getOrNull(1)
                if (second != null) {
                    hostScope.launch {
                        switchImageAndAwaitForTests(second.uri.value)
                    }
                }
                when (scene) {
                    "style" -> {
                        storeCaptureTab = 1
                        storeCaptureOption = 2
                    }
                    "color" -> {
                        storeCaptureTab = 1
                        storeCaptureOption = 3
                    }
                    "layout" -> {
                        storeCaptureTab = 2
                        storeCaptureOption = 0
                    }
                }
            }
            "idcard" -> {
                val first = services.session.launchScreenUiStateFlow.value.selectedImageList
                    .getOrNull(0)
                if (first != null) {
                    hostScope.launch {
                        switchImageAndAwaitForTests(first.uri.value)
                    }
                }
                storeCaptureTab = 1
                storeCaptureOption = 2
            }
            "templates" -> storeCaptureOpenTemplates += 1
            "export" -> {
                if (progressiveImport.importInProgress) return
                resetExportResult()
                showSaveSheet = true
            }
        }
    }

    /** Back to the before-export moment: on opening the export, and when its settings make a result stale. */
    private fun resetExportResult() {
        services.session.resetJobStatus()
        sheetExportFinished = false
        sheetExportCancelRequested = false
        sheetPhotosResult = null
    }

    /** Runs one [save] the user asked for; when the store refuses it, null and a toast that says [failed]. */
    private suspend fun <T : Any> saveOrToast(failed: String, save: suspend () -> T?): T? = try {
        save()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (t: Throwable) {
        statusLine = "Failed: ${t.message}"
        toasts.show(failed, EwmToastKind.Failure)
        null
    }

    fun isInEditor(): Boolean {
        val ui = services.session.launchScreenUiStateFlow.value.uiState
        return ui == LaunchScreenUiState.Editor || showEditor
    }

    /**
     * Issue 26 / C4.4R.S1 **test seam only** — observe preview-path identity after
     * [deliverPickedPhotosBatch]. Not a second product source of truth.
     */
    internal data class PreviewIdentitySnapshot(
        val previewSourcePath: String?,
        val wmCachePaths: Set<String>,
        val placeholderCachePaths: Set<String>,
        val libraryDerivativePath: String? = null,
        val libraryDerivativeSize: Pair<Int, Int>? = null,
        val overlayPresent: Boolean = false,
        val overlayAlpha: Float? = null,
    )

    internal fun installPhotoKitFastPathForTests(
        producer: (suspend (assetId: String, targetPx: Int) -> ImageBitmap?)?,
    ) {
        photoKitFastPathForTests = producer
    }

    internal fun installNeighborCacheForTests(cache: IosPhotoKitNeighborCache?) {
        stopPhotoKitNeighborWindow()
        photoKitNeighborCache = cache ?: PhotosDaemonNeighborCache()
    }

    internal data class LibraryReadBannerSnapshot(
        val visible: Boolean,
        val kind: LibraryReadBannerKind?,
        val dismissedThisVisit: Boolean,
        val lastCtaUrl: String?,
        val pickDialogVisible: Boolean = false,
    )

    internal fun libraryReadBannerForTests(): LibraryReadBannerSnapshot =
        LibraryReadBannerSnapshot(
            visible = showLibraryReadPickDialog,
            kind = libraryReadPickDialogKind,
            dismissedThisVisit = libraryReadBannerDismissedThisVisit,
            lastCtaUrl = lastLibraryReadCtaUrlForTests,
            pickDialogVisible = showLibraryReadPickDialog,
        )

    internal fun dismissLibraryReadBannerForTests() = dismissLibraryReadBanner()

    internal fun openLibraryReadBannerCtaForTests() {
        showLibraryReadPickDialog = false
        openLibraryReadBannerSettings()
    }

    internal fun leaveEditorForTests() {
        showEditor = false
        showLibraryReadPickDialog = false
        pendingPickAfterDialog = false
        beginLibraryReadLaunchVisit()
    }

    internal fun refreshLibraryReadBannerForTests() = refreshLibraryReadBanner()

    internal fun simulateAppBecameActiveForTests() = refreshLibraryReadBanner()

    internal suspend fun requestPickPhotosForTests() = requestPickPhotosSuspend()

    internal fun continueLibraryReadPickDialogForTests() = continuePickAfterLibraryReadDialog()

    /** Test-only read of host preview identity (wm/placeholder path caches). */
    internal fun previewIdentityForTests(): PreviewIdentitySnapshot {
        val snapshot = previewImages.snapshotForTestsImmediate()
        return PreviewIdentitySnapshot(
            previewSourcePath = previewSourcePath,
            wmCachePaths = snapshot.cachedKeys
                .filter { it.purpose == IosPreviewPurpose.Watermarked }
                .mapTo(linkedSetOf()) { it.ownedPath },
            placeholderCachePaths = snapshot.cachedKeys
                .filter { it.purpose == IosPreviewPurpose.SourcePlaceholder }
                .mapTo(linkedSetOf()) { it.ownedPath },
            libraryDerivativePath = libraryDerivativePath,
            libraryDerivativeSize = libraryDerivativeBitmap?.let { it.width to it.height },
            overlayPresent = overlayCell != null && previewBitmap != null,
            overlayAlpha = overlayCell?.alpha,
        )
    }

    /** Test-only: the text size of the config the shown overlay was made for. */
    internal fun renderedTextSizeForTests(): Float? = overlayCell?.renderedConfig?.textSize

    internal fun watermarkedCachedSizeForTests(path: String): Pair<Int, Int>? {
        val bmp = previewImages.peekCached(watermarkedPreviewKey(path, committedPreviewBucket))
        return bmp?.let { it.width to it.height }
    }

    /** Test-only: whether [dispose] has completed at least once. */
    internal fun isDisposedForTests(): Boolean = disposed

    /** Test-only: paths still tracked as host-owned staged sources. */
    internal fun ownedStagedPathsForTests(): Set<String> = ownedStagedPaths.toSet()

    /** Test-only: register an app-owned staged path without a full picker deliver. */
    internal fun trackOwnedStagedPathForTests(path: String) {
        if (path.isNotBlank()) ownedStagedPaths.add(path)
    }

    /** Test-only: entry counts + approximate byte totals for budgeted host image caches. */
    internal data class CacheBudgetSnapshot(
        val wmPreview: Int,
        val placeholder: Int,
        val filmstrip: Int,
        val exportThumb: Int,
        val holdsSourceBytes: Boolean,
        val wmPreviewBytes: Long = 0,
        val placeholderBytes: Long = 0,
        val filmstripBytes: Long = 0,
        val exportThumbBytes: Long = 0,
    )

    internal fun cacheBudgetForTests(): CacheBudgetSnapshot {
        val snapshot = previewImages.snapshotForTestsImmediate()
        return CacheBudgetSnapshot(
            wmPreview = snapshot.watermarkedEntries,
            placeholder = snapshot.sourcePlaceholderEntries,
            filmstrip = snapshot.filmstripEntries,
            exportThumb = snapshot.exportThumbnailEntries,
            holdsSourceBytes = sourceBytes != null,
            wmPreviewBytes = snapshot.watermarkedBytes,
            placeholderBytes = snapshot.sourcePlaceholderBytes,
            filmstripBytes = snapshot.filmstripBytes,
            exportThumbBytes = snapshot.exportThumbnailBytes,
        )
    }

    /** Test-only: insert a placeholder cache entry and enforce budgets (no Session change). */
    internal fun putPlaceholderForTests(path: String, bitmap: ImageBitmap) {
        previewImages.putForTestsImmediate(
            IosPreviewKey(path, 720, IosPreviewPurpose.SourcePlaceholder),
            bitmap,
        )
    }

    /** Test-only: insert a wm preview cache entry and enforce budgets. */
    internal fun putWmPreviewForTests(path: String, bitmap: ImageBitmap) {
        previewImages.putForTestsImmediate(
            IosPreviewKey(path, 720, IosPreviewPurpose.Watermarked),
            bitmap,
        )
    }

    /** Test-only: insert a filmstrip-purpose entry (budget math / dispose tests; not product UI). */
    internal fun putFilmstripThumbForTests(path: String, bitmap: ImageBitmap) {
        previewImages.putForTestsImmediate(
            IosPreviewKey(path, 96, IosPreviewPurpose.Filmstrip),
            bitmap,
        )
    }

    /**
     * Test seam: the product's [switchImage] without Compose, then the neighbor Source prefetch.
     */
    internal suspend fun switchImageAndAwaitForTests(
        path: String,
        awaitNeighbors: Boolean = true,
    ): SwitchImageTiming {
        require(path.isNotBlank()) { "switchImageAndAwaitForTests: blank path" }
        val start = kotlin.time.TimeSource.Monotonic.markNow()
        IosPreviewBench.Attribution.begin()
        var dispatchMs = 0L
        val hit = switchImage(MediaRef(path), onSelected = { dispatchMs = start.elapsedNow().inWholeMilliseconds })
        val timing = switchTiming(start, dispatchMs, hit)
        if (awaitNeighbors) warmNeighborWatermarkedPreviews(path)
        return timing
    }

    /**
     * Close the [IosPreviewBench.Attribution] window and split the switch wall clock into the
     * raster stages that ran inside it. `otherMs` is the deliberately-named remainder: Session
     * state propagation, repository mutex/cache work, Skia→Compose repack, and dispatch hops.
     */
    private fun switchTiming(
        start: kotlin.time.TimeSource.Monotonic.ValueTimeMark,
        dispatchMs: Long,
        hit: String,
    ): SwitchImageTiming {
        val totalMs = start.elapsedNow().inWholeMilliseconds
        val stages = IosPreviewBench.Attribution.end()
        val decodeMs = IosPreviewBench.Attribution.decodeMs(stages)
        val composeMs = IosPreviewBench.Attribution.composeMs(stages)
        val iconMs = IosPreviewBench.Attribution.iconMs(stages)
        return SwitchImageTiming(
            totalMs = totalMs,
            hit = hit,
            dispatchMs = dispatchMs,
            decodeMs = decodeMs,
            composeMs = composeMs,
            iconMs = iconMs,
            otherMs = (totalMs - dispatchMs - decodeMs - composeMs - iconMs).coerceAtLeast(0L),
        )
    }

    /** Timing result for [switchImageAndAwaitForTests]. */
    internal data class SwitchImageTiming(
        val totalMs: Long,
        val hit: String,
        val dispatchMs: Long = 0L,
        val decodeMs: Long = 0L,
        val composeMs: Long = 0L,
        val iconMs: Long = 0L,
        val otherMs: Long = 0L,
    )

    /**
     * The filmstrip switch, a hard cut: the live layers go, the Source load starts, the Session
     * selects. A photo whose Source and overlay are both in memory is painted without suspending.
     * @return "source" when the Source was in memory, else "miss".
     */
    private suspend fun switchImage(ref: MediaRef, onSelected: () -> Unit = {}): String {
        val path = ref.value
        val turn = ++switchTurn
        clearLiveLayers()
        val hit = if (previewImages.peekCached(sourcePreviewKey(path)) != null) "source" else "miss"
        startSourceLoad(path)
        services.session.dispatchAndAwait(AppIntent.SelectCurrent(ref))
        onSelected()
        // A later switch owns the preview.
        if (!disposed && turn == switchTurn) paintSelectedPhoto(path)
        return hit
    }

    /** Test seam: the bind of the first Ready photo of an import. */
    internal suspend fun bindImportFocusForTests(path: String) =
        bindProgressiveFocus(path, ProgressiveFocusBindMode.ImportPriority)

    internal fun pinPreviewBucketForBench(edgePx: Int) {
        committedPreviewBucket = edgePx
        applyPreviewWorkingSetCaps(edgePx)
    }

    /**
     * Clear watermarked frames and recompose the current path from the cached source.
     * Bench/test seam: source ImageIO count must stay flat when the long-edge matches.
     */
    internal suspend fun recomposeWatermarkFromCachedSourceForTests(): String {
        val path = previewSourcePath
            ?: services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value
            ?: return "no_path"
        previewImages.clearPurpose(IosPreviewPurpose.Watermarked)
        watermarkedPreviewSourcePath = null
        previewGen += 1
        val gen = previewGen
        val sourcesBefore = me.rosuh.easywatermark.render.IosImageIOOwnershipProbe
            .snapshotForTests().sourcesCreated
        val placeholderBefore = me.rosuh.easywatermark.render.IosDecodePurposeProbe
            .snapshotForTests().sourcePlaceholder
        renderPreviewForCurrentSelection(gen = gen, forcePath = path)
        val sourcesAfter = me.rosuh.easywatermark.render.IosImageIOOwnershipProbe
            .snapshotForTests().sourcesCreated
        val placeholderAfter = me.rosuh.easywatermark.render.IosDecodePurposeProbe
            .snapshotForTests().sourcePlaceholder
        return if (sourcesAfter == sourcesBefore && placeholderAfter == placeholderBefore) {
            "source_reuse"
        } else {
            "decoded"
        }
    }

    /** The pane has a size (or a new one). A resident photo is decoded again only in a new bucket. */
    internal fun commitPreviewBucket(bucket: Int) {
        if (disposed || committedPreviewBucket == bucket) return
        committedPreviewBucket = bucket
        applyPreviewWorkingSetCaps(bucket)
        val path = currentFocusPath()?.takeIf { it.isNotBlank() } ?: return
        previewGen += 1
        val gen = previewGen
        hostScope.launch {
            runCatching { renderPreviewForCurrentSelection(gen) }
            if (currentFocusPath() == path) prefetchNeighborWatermarkedPreviews(path)
        }
    }

    private fun applyPreviewWorkingSetCaps(longEdgePx: Int) {
        previewImages.applyWorkingSetCapsFromOwner(
            PreviewWorkingSetBudget.caps(
                longEdgePx = longEdgePx,
                physicalMemoryBytes = iosPhysicalMemoryBytes(),
            ),
        )
    }

    internal fun previewBucketForBench(): Int = committedPreviewBucket

    internal fun sessionSourcePathsForBench(): List<String> =
        services.session.launchScreenUiStateFlow.value.selectedImageList
            .map { it.uri.value }
            .filter { it.isNotBlank() }

    /**
     * G4 memory-pressure seam: clear the host image caches without wiping Session product
     * selection / route / owned staged path tracking.
     * Swift should call from `UIApplication.didReceiveMemoryWarningNotification`.
     *
     * The photo on screen and its overlay stay, as on Android: dropping them saves nothing, they
     * would have to be decoded and painted again at once, and nothing else asks for that paint.
     * For the same reason a paint already running for that photo goes on.
     *
     * Distinct from [dispose] (full teardown + temp delete + export cancel).
     */
    fun trimCaches() {
        if (disposed) return
        sourceBytes = null
        val focusPath = currentFocusPath()
        if (previewSourcePath != focusPath) clearLiveLayers()
        // Clearing drops only the decode in flight; the warm-up would go on to the next neighbor.
        neighborWarmJob?.cancel()
        for (purpose in IosPreviewPurpose.entries) {
            // The Source of that photo is the bitmap on screen, or the one its paint waits for.
            val keep = focusPath.takeIf { purpose == IosPreviewPurpose.SourcePlaceholder }
            previewImages.evictPurposeExceptFromOwner(purpose, setOfNotNull(keep))
        }
        IosWatermarkIconCache.invalidate()
        CommonWatermarkPipeline.clearCellMemo()
        IosExportIcon.release()
    }

    /** Alias for Swift / ObjC memory-warning bridge. */
    fun onMemoryWarning() = trimCaches()

    /**
     * Leave-editor media lifecycle: drop presentation bitmaps, bounded preview caches, and
     * app-owned staged source files that Session no longer holds.
     *
     * Call after Session [AppIntent.NavigateBack] (or any path that empties selection while the
     * host stays alive). Idempotent. Does not cancel export (caller owns that) and does not
     * [dispose] the host.
     */
    fun releaseEditorMediaResources() {
        if (disposed) return
        lifecycleLock.lock()
        try {
            if (disposed) return
            sourceBytes = null
            stickerReloadJob?.cancel()
            stickerReloadJob = null
            stickerPrewarmJob?.cancel()
            stickerPrewarmJob = null
            stickerSwitchJob?.cancel()
            stickerSwitchJob = null
            clearLiveLayers()
            clearLibraryDerivative()
            photoKitResolveFailedIds.clear()
            outputPath = null
            previewGen += 1
            previewImages.clearFromOwner()
            progressiveImport.releaseUnheldSourcesAfterLeaveEditor()
            val sessionHeld = services.session.launchScreenUiStateFlow.value.selectedImageList
                .map { it.uri.value }
                .filter { it.isNotBlank() }
                .toSet()
            val toDelete = ownedStagedPaths.filter {
                IosSourceStager.isOwnedSourcePath(it) && it !in sessionHeld
            }
            ownedStagedPaths.removeAll(toDelete.toSet())
            toDelete.forEach(IosSourceStager::deleteQuietly)
            stopPhotoKitNeighborWindow()
            IosAssetIdentityRegistry.clear()
        } finally {
            lifecycleLock.unlock()
        }
    }

    /**
     * E2 host close/dispose (single-scene B1):
     * - cancel Session export
     * - invalidate preview generation
     * - clear bounded wm/placeholder/filmstrip/export caches
     * - remove app-owned staged temp paths from this host generation
     * - cancel host-scoped background work
     *
     * Idempotent: a second call is a no-op after the first full teardown.
     */
    fun dispose() {
        lifecycleLock.lock()
        try {
            if (disposed) return
            disposed = true
            // Tear down NC observers first so process-wide NotificationCenter cannot deliver into
            // a dead host (suite isolation + single-scene rebuild safety).
            progressiveImport.close()
            configChangeRenders.close()
            textDraftRenders.close()
            services.session.cancelExport()
            previewGen += 1
            // Synchronously mark the preview repository closed when uncontended *before*
            // cancelling host children — otherwise a contended close coroutine can be aborted
            // before writing closed=true.
            previewImages.closeFromOwner()
            stopPhotoKitNeighborWindow()
            stickerReloadJob?.cancel()
            stickerReloadJob = null
            stickerPrewarmJob?.cancel()
            stickerPrewarmJob = null
            stickerSwitchJob?.cancel()
            stickerSwitchJob = null
            backgroundObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
            backgroundObserver = null
            hostScope.coroutineContext.cancelChildren()
            // Clear presentation + caches (Main-thread host; lock serializes vs ownership adopt).
            sourceBytes = null
            clearLiveLayers()
            clearLibraryDerivative()
            photoKitResolveFailedIds.clear()
            outputPath = null
            statusLine = ""
            isBusy = false
            isSaving = false
            showEditor = false
            hideLibraryReadUpsell()
            showSaveSheet = false
            sheetExportFinished = false
            sheetExportCancelRequested = false
            sheetPhotosResult = null
            showOpenSource = false
            watermarkedPreviewSourcePath = null
            // Process-wide Session may still reference these ewm_src paths after Host rebuild.
            // Only delete host-tracked temps that Session no longer holds.
            val sessionHeld = services.session.launchScreenUiStateFlow.value.selectedImageList
                .map { it.uri.value }
                .filter { it.isNotBlank() }
                .toSet()
            val toDelete = ownedStagedPaths.toList()
            ownedStagedPaths.clear()
            toDelete.forEach { path ->
                if (path.contains("ewm_src_") && path !in sessionHeld) {
                    IosSourceStager.deleteQuietly(path)
                }
            }
            IosAssetIdentityRegistry.clear()
        } finally {
            lifecycleLock.unlock()
        }
    }

    init {
        progressiveImport.installObservers()
        // Config edits reach the store a moment after the screen; the process may be suspended first.
        backgroundObserver = NSNotificationCenter.defaultCenter.addObserverForName(
            UIApplicationDidEnterBackgroundNotification,
            null,
            null,
        ) { _ ->
            IosBackgroundTask.run(hostScope, name = "ewm.config") { services.session.flushConfig() }
        }
    }

    companion object {
        /**
         * G4/H2 host mirrors of [IosPreviewImageRepository] production caps (R1 2026-08-12).
         * Keep in lockstep with repository companion — tests assert host constants.
         */
        const val PHOTO_KIT_FIRST_PAINT_DEADLINE_MS: Long = 120L
        const val LIBRARY_DERIVATIVE_CROSSFADE_MS: Int = 200

        const val WM_PREVIEW_CACHE_MAX: Int =
            IosPreviewImageRepository.DEFAULT_WATERMARKED_ENTRIES_MAX
        /** G4: source-only placeholder cache entry cap. */
        const val PLACEHOLDER_CACHE_MAX: Int =
            IosPreviewImageRepository.DEFAULT_SOURCE_PLACEHOLDER_ENTRIES_MAX
        /** G4: filmstrip-purpose entry cap (repo only; Coil owns product UI thumbs). */
        const val FILMSTRIP_THUMB_CACHE_MAX: Int =
            IosPreviewImageRepository.DEFAULT_FILMSTRIP_ENTRIES_MAX
        /** G4: export-sheet thumb cache entry cap. */
        const val EXPORT_THUMB_CACHE_MAX: Int =
            IosPreviewImageRepository.DEFAULT_EXPORT_THUMBNAIL_ENTRIES_MAX

        /**
         * Constructor-default floors (lockstep with [IosPreviewImageRepository] defaults).
         * Live Host instance applies [PreviewWorkingSetBudget] at the current preview long-edge.
         */
        const val WM_PREVIEW_BYTES_MAX: Long =
            IosPreviewImageRepository.DEFAULT_WATERMARKED_BYTES_MAX
        const val PLACEHOLDER_BYTES_MAX: Long =
            IosPreviewImageRepository.DEFAULT_SOURCE_PLACEHOLDER_BYTES_MAX
        const val FILMSTRIP_THUMB_BYTES_MAX: Long =
            IosPreviewImageRepository.FILMSTRIP_BYTES_MAX
        const val EXPORT_THUMB_BYTES_MAX: Long =
            IosPreviewImageRepository.DEFAULT_EXPORT_THUMBNAIL_BYTES_MAX
    }

    fun viewController(): UIViewController {
        StartupTrace.markOnce("host_create_start")
        return ComposeUIViewController {
        StartupTrace.markOnce("host_set_content")
        // Process-wide Coil ImageLoader (path ProductThumb Fetcher).
        me.rosuh.easywatermark.ui.image.installProductImageLoaderFactory()
        // ADR-0042-D4: the window appearance follows the screen on top (IosSystemChrome.kt).
        AppTheme(
            density = EwmDensity.Touch,
            systemIsDark = rememberIosSystemIsDark(),
            chromeHost = rememberIosWindowChromeHost(),
        ) {
            // I3: UIAccessibility reduce motion → MotionPolicy.Reduced when enabled; read again when
            // the setting changes, and on return in case it changed while the app was suspended.
            var motionPolicy by remember { mutableStateOf(platformMotionPolicy()) }
            DisposableEffect(Unit) {
                val center = NSNotificationCenter.defaultCenter
                val tokens = listOf(
                    UIAccessibilityReduceMotionStatusDidChangeNotification,
                    UIApplicationDidBecomeActiveNotification,
                ).map { name ->
                    center.addObserverForName(name, null, null) { _ -> motionPolicy = platformMotionPolicy() }
                }
                onDispose { tokens.forEach { center.removeObserver(it) } }
            }
            ProvideMotionPolicy(motionPolicy) {
            // ADR-0044-D10: the window's haptics (guide 05 table) straight from UIKit.
            me.rosuh.easywatermark.ui.haptics.ProvideEwmHaptics(remember { me.rosuh.easywatermark.ui.haptics.IosEwmHaptics() }) {
            val waterMark by services.waterMarkRepo.waterMark.collectAsState(WaterMark.default)
            val launchUi by services.session.launchScreenUiStateFlow.collectAsState()
            // exportJobState is collected only while the save sheet is open (see showSaveSheet
            // block) so export ticks do not recompose the entire Editor / filmstrip tree.
            val sessionImages = launchUi.selectedImageList
            // E0: Session owns route; optimistic showEditor only while Session not yet Editor.
            val productRoute = when {
                launchUi.uiState == LaunchScreenUiState.About -> ProductShellNav.Route.About
                launchUi.uiState == LaunchScreenUiState.Editor || showEditor ->
                    ProductShellNav.Route.Editor
                else -> ProductShellNav.Route.Launch
            }
            val aboutReturn = ProductShellNav.routeFromLaunchUi(launchUi.aboutReturnUiState)
            val shellBase = ProductShellNav.overlayBase(productRoute, aboutReturn)
            val scope = rememberCoroutineScope()
            // Known on Launch already, so the first photo is decoded once, at its final size.
            val windowPx = LocalWindowInfo.current.containerSize
            val windowDensity = LocalDensity.current.density
            val inspectorDp = EwmTheme.size.inspectorS.value
            LaunchedEffect(windowPx, windowDensity) {
                iosPreviewBucket(windowPx.width, windowPx.height, windowDensity, inspectorDp, iosPreviewMaxLongEdgePx())
                    ?.let(::commitPreviewBucket)
            }
            // Leaving the editor by any path closes its export: the next batch opens without it.
            LaunchedEffect(productRoute) {
                if (productRoute == ProductShellNav.Route.Launch) showSaveSheet = false
            }

            // Export: the phone Sheet, the iPad inspector's export page.
            val exportErrorGeneric = stringResource(Res.string.dialog_save_error_generic)
            val exportingLabel = stringResource(Res.string.dialog_save_exporting)
            val saveFailed = stringResource(Res.string.dialog_save_error_persistence)
            val runIosExportBatch: (Boolean) -> Unit = start@{ _ ->
                // As when opening the export: Pending photos are not in the Session yet, so an
                // export now would run on the Ready ones alone. Checked when Export or Retry starts.
                if (progressiveImport.importInProgress) return@start
                // The live batch, not the last composition's: the job writes its results to these objects.
                val exportItems = services.session.launchScreenUiStateFlow.value.selectedImageList
                // Retry and Export run the same: the Session keeps the outputs that are still right.
                scope.launch {
                    // Export and Share sit side by side: a second tap must not turn a running run to the other target.
                    if (isSaving) return@launch
                    // ADR-0050: back to the gallery target; after a share run the batch renders
                    // again (Save to gallery), so the share-only results do not stand in for it.
                    shareWithoutSaving.beginRun(ExportTarget.Gallery, exportItems) {
                        services.session.resetJobStatus()
                    }
                    isSaving = true
                    sheetExportFinished = false
                    sheetExportCancelRequested = false
                    sheetPhotosResult = null
                    statusLine = exportingLabel
                    try {
                        val images = exportItems.ifEmpty {
                            error("Nothing to export")
                        }
                        // Batch pipeline: per-item JobState.Ing → Success + exportJob ticks; each
                        // finished photo goes to Photos while the next ones render.
                        // D4: await Photos per render success before counting persisted.
                        val photosResult = renderAndPersistToPhotos(
                            images = images,
                            photosSave = photosSaveEdge,
                            renderTicks = services.session.exportJobState,
                            shouldStop = { sheetExportCancelRequested },
                            alreadyPersistedPaths = exportPersistedPaths,
                            onPersisted = { exportPersistedPaths = it },
                        ) {
                            // Started on this thread, where Cancel is tapped too: the Session has
                            // the run to cancel before the next tap. The run itself is off it.
                            services.exportAndAwait(images)
                        }
                        val lastPath = images
                            .asReversed()
                            .firstOrNull {
                                it.jobState is JobState.Success &&
                                    (it.result?.data as? MediaRef)?.value != null
                            }
                            ?.let { (it.result?.data as? MediaRef)?.value }
                        sheetPhotosResult = photosResult
                        outputPath = lastPath
                        sheetExportFinished = true
                        isSaving = false
                        statusLine = photosPersistStatusLine(
                            batchSize = images.size,
                            result = photosResult,
                        )
                        // Restore editor main preview if joint cache pressure blanked it mid-export.
                        ensureEditorPreviewAfterExport()
                    } catch (_: Throwable) {
                        // I0: never surface raw Throwable.message in product chrome.
                        statusLine = exportErrorGeneric
                        isSaving = false
                        sheetExportFinished = true
                        ensureEditorPreviewAfterExport()
                    }
                }
            }
            val runIosShareBatch: () -> Unit = {
                scope.launch { runShareWithoutSaving(exportingLabel, exportErrorGeneric) }
            }
            // The result's Share after its files went: render again and share what rendered.
            val reshareIosBatch: () -> Unit = {
                scope.launch { runShareWithoutSaving(exportingLabel, exportErrorGeneric, requested = true) }
            }
            val exportBinding = me.rosuh.easywatermark.ui.export.EditorExportBinding(
                open = showSaveSheet,
                running = isSaving,
                onDismiss = {
                    if (!isSaving && !services.session.exportJobState.value.isSaving) {
                        showSaveSheet = false
                        rebindEditorPreviewIfBlank(scope)
                    }
                },
                onCancel = {
                    sheetExportCancelRequested = true
                    services.session.cancelExport()
                },
            ) {
                // Collected here only: export ticks recompose the export, not the editor.
                val exportJob by services.session.exportJobState.collectAsState()
                val exportRun by services.session.exportRun.collectAsState()
                val finished = sheetExportFinished || (exportJob.isFinished && !isSaving)
                val exporting = isSaving || exportJob.isSaving
                val images = sessionImages.ifEmpty {
                    if (previewBitmap != null) listOf(ImageInfo(MediaRef("preview"))) else emptyList()
                }
                val recovery = me.rosuh.easywatermark.ui.save.ExportRecoveryUi.fromJob(
                    isSaving = exporting,
                    isFinished = finished,
                    successCount = sheetPhotosResult?.persistedCount
                        ?: exportJob.successCount.coerceAtLeast(exportJob.completedCount),
                    failureCount = exportJob.failureCount +
                        (sheetPhotosResult?.photosFailureMessages?.size ?: 0),
                    processedCount = exportJob.processedCount
                        .coerceAtLeast(exportJob.successCount + exportJob.failureCount),
                    totalCount = exportJob.totalCount.takeIf { it > 0 } ?: images.size,
                )
                val hasRendered = sessionImages.any { info ->
                    info.jobState is JobState.Success && (info.result?.data as? MediaRef)?.value != null
                }
                // ADR-0050: the last run was share without saving (its outputs are for sharing only).
                val shareRun = shareWithoutSaving.shareRun
                val persistedResult = sheetPhotosResult
                val persistedPaths = persistedResult?.persistedPaths
                me.rosuh.easywatermark.ui.export.EditorExportPanel(
                    recovery = recovery,
                    items = me.rosuh.easywatermark.ui.export.editorExportItems(images, running = exporting, finished = finished, parallel = services.exportPort?.isParallel == true) { info ->
                        val raw = info.jobState
                        // A render reaches Photos after the Session's success: only a photo that
                        // reached Photos is done; one Photos refused failed (the permission reason
                        // only when the edge said access was not granted, else the storage one);
                        // after a cancel the rest has no mark.
                        if (!shareRun && raw is JobState.Success && finished && (persistedPaths != null || sheetExportCancelRequested)) {
                            val outPath = (raw.result.data as? MediaRef)?.value ?: (info.result?.data as? MediaRef)?.value
                            when {
                                outPath != null && persistedPaths?.contains(outPath) == true -> raw
                                sheetExportCancelRequested || persistedPaths == null -> JobState.Ready
                                else -> JobState.Failure(
                                    me.rosuh.easywatermark.data.model.Result.failure<MediaRef>(
                                        code = photosPersistFailureCode(outPath, persistedResult),
                                    ),
                                )
                            }
                        } else {
                            raw
                        }
                    },
                    format = outputFormat,
                    quality = outputQuality,
                    destination = me.rosuh.easywatermark.ui.export.EditorExportDestination.Photos,
                    // New settings make a finished result stale: back to Export (as on Android and Desktop).
                    onFormatChange = { fmt ->
                        resetExportResult()
                        scope.launch {
                            services.userConfigRepo.updateFormat(fmt)
                            outputFormat = fmt
                        }
                    },
                    onQualityChange = { q ->
                        resetExportResult()
                        scope.launch {
                            services.userConfigRepo.updateCompressLevel(q)
                            outputQuality = q
                        }
                    },
                    onExport = { runIosExportBatch(false) },
                    onCancel = {
                        sheetExportCancelRequested = true
                        services.session.cancelExport()
                    },
                    onRetryFailed = { if (shareRun) runIosShareBatch() else runIosExportBatch(true) },
                    // Every exported file of the batch in one sheet. A share run whose files went
                    // with an earlier sheet renders them again, then opens the sheet with what rendered.
                    share = me.rosuh.easywatermark.ui.export.EditorExportAction(
                        recovery.canShare && hasRendered && (shareRun || !sheetExportCancelRequested),
                    ) {
                        if (shareRun && !shareWithoutSaving.outputsPresent(sessionImages)) {
                            reshareIosBatch()
                        } else {
                            shareWithoutSaving.share(sessionImages)
                        }
                    },
                    startEnabled = !isBusy && !progressiveImport.importInProgress,
                    // The Session drops its job when the batch changes, but the Photos result is kept
                    // here: without that job it no longer applies. The fixture's "preview" row has none.
                    resultApplies = sessionImages.isEmpty() || (
                        exportJob.isFinished &&
                            me.rosuh.easywatermark.ui.export.editorExportResultApplies(exportRun, waterMark, sessionImages)
                        ),
                    hasMark = waterMark.hasExportableMark(),
                    shareWithoutSaving = me.rosuh.easywatermark.ui.export.EditorExportAction(true, runIosShareBatch),
                    shareOnly = shareRun,
                    saveCopy = me.rosuh.easywatermark.ui.export.EditorExportAction(finished && !exporting && hasRendered) {
                        runIosExportBatch(false)
                    },
                )
            }

            var templates by remember { mutableStateOf(emptyList<Template>()) }
            // About overlay keeps Editor composed — collect while the under screen is Editor.
            LaunchedEffect(shellBase) {
                if (shellBase == ProductShellNav.Route.Editor) {
                    templateRepo.getAllTemplate().collect { templates = it }
                } else {
                    templates = emptyList()
                }
            }
            LaunchedEffect(Unit) {
                if (IosDevicePerfBench.requested()) {
                    IosDevicePerfBench.run(this@IosProductRootHost)
                }
                if (IosDevicePerfBench.photoKitRequested()) {
                    IosDevicePerfBench.runPhotoKit(this@IosProductRootHost)
                }
                if (IosCgImageTransferDeviceBench.requested()) {
                    withContext(Dispatchers.Default) {
                        IosCgImageTransferDeviceBench.run()
                    }
                }
            }
            // Leave-editor lifecycle closed loop: Session emptied (back, last-image remove, etc.)
            // while Host stays alive — free preview caches + app-owned ewm_src temps.
            LaunchedEffect(launchUi.uiState, sessionImages.size) {
                if (
                    launchUi.uiState == LaunchScreenUiState.Launch &&
                    sessionImages.isEmpty() &&
                    !disposed
                ) {
                    showEditor = false
                    beginLibraryReadLaunchVisit()
                    releaseEditorMediaResources()
                }
            }
            LaunchedEffect(shellBase) {
                when (shellBase) {
                    ProductShellNav.Route.Launch -> beginLibraryReadLaunchVisit()
                    ProductShellNav.Route.Editor -> hideLibraryReadUpsell()
                    else -> Unit
                }
            }
            DisposableEffect(Unit) {
                val center = NSNotificationCenter.defaultCenter
                val token = center.addObserverForName(
                    UIApplicationDidBecomeActiveNotification,
                    null,
                    null,
                ) { _ ->
                    refreshLibraryReadBanner()
                }
                onDispose { center.removeObserver(token) }
            }
            LaunchedEffect(Unit) {
                try {
                    services.userConfigRepo.userPreferences.first().let {
                        outputFormat = it.outputFormat
                        outputQuality = it.compressLevel
                    }
                } catch (t: Throwable) {
                    statusLine = "Prefs load failed: ${t.message}"
                }
            }

            // Shared product-shell: Launch ↔ Editor swap; About overlays the live base.
            ProductShellHost(
                route = productRoute,
                aboutReturn = aboutReturn,
                modifier = Modifier.fillMaxSize(),
                openSourceOpen = showOpenSource,
            ) { route ->
                when (route) {
                ProductShellNav.Route.Launch -> {
                    // ADR-0045: the saved watermark (null until DataStore has answered) is the
                    // backdrop; fonts and stickers resolve as the editor preview resolves them.
                    val savedWatermark by remember { services.waterMarkRepo.waterMark }
                        .collectAsState<WaterMark, WaterMark?>(null)
                    val launchMarkAccess = remember {
                        me.rosuh.easywatermark.ui.launch.LaunchMarkAccess(fontAccess) { wm ->
                            IosWatermarkIconCache.decoded(wm.iconUri, IosPreviewRaster.ICON_MAX_EDGE_PX)
                        }
                    }
                    LaunchScreen(
                        onPickImage = { requestPickPhotos() },
                        onGoAbout = { openAboutFromLaunch() },
                        watermark = savedWatermark,
                        markAccess = launchMarkAccess,
                        // The faster-preview explanation covers this composed Launch.
                        obscured = showLibraryReadPickDialog,
                    )
                }

                ProductShellNav.Route.About -> {
                    AboutScreen(
                        version = ProductVersion.NAME,
                        rateUrl = ABOUT_URL_RATE_IOS,
                        // Live watermark config (enableBounds for the show-bounds switch).
                        showBounds = waterMark.enableBounds,
                        onToggleBounds = { enabled ->
                            scope.launch {
                                services.waterMarkRepo.toggleBounds(enabled)
                                // Bounds flag is persisted; clear WM preview cache so editor
                                // re-rasters on return (Android draws debug rects from config).
                                previewImages.clearPurposeFromOwner(IosPreviewPurpose.Watermarked)
                                watermarkedPreviewSourcePath = null
                            }
                        },
                        onOpenSource = { showOpenSource = true },
                        onOpenLink = onOpenUrl,
                        onBack = { closeAbout() },
                    )
                }

                ProductShellNav.Route.Editor -> {
                    LaunchedEffect(Unit) {
                        prewarmStickers()
                    }
                    // I1: container constraints in Dp → pure EditorLayoutClass (no UIKit types in domain).
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                    val layoutClass = remember(maxWidth, maxHeight) {
                        editorLayoutClass(maxWidth.value, maxHeight.value)
                    }
                    // Pending/Failed are Host-only presentation cells. Supplying them through an
                    // internal CompositionLocal keeps the public EditorScreen/Shared.framework
                    // surface unchanged while the shared chrome can render the fixed strip.
                    val progressiveSlots = progressiveImport.slots
                    val progressivePresentation = progressiveSlots
                        .takeIf { it.slots.isNotEmpty() }
                        ?.let { slotState ->
                            EditorProgressiveSlotPresentation(
                                state = slotState,
                                importInProgress = progressiveImport.importInProgress,
                                // A running export owns the batch: a Ready pick republishes the
                                // Session's selection and a retry adds a photo, so both wait.
                                onSelectReady = { if (!isSaving) progressiveImport.requestFocusReady(it) },
                                onRetry = { if (!isSaving) progressiveImport.requestRetry(it) },
                                onRemove = progressiveImport::requestRemove,
                                onPrioritize = progressiveImport::requestPrioritize,
                                measuredCellPx = measuredFilmstripCellPx,
                                onCellPxMeasured = { px ->
                                    if (px > 0 && px != measuredFilmstripCellPx) {
                                        // Coil ProductAsyncImage uses fixed UI_THUMB_MAX_EDGE —
                                        // measured cell only feeds progressive chrome layout.
                                        measuredFilmstripCellPx = px
                                    }
                                },
                                nowMs = { progressiveImport.nowMonoMsForTests() },
                            )
                        }
                    CompositionLocalProvider(
                        LocalEditorProgressiveSlotPresentation provides progressivePresentation,
                    ) {
                    LaunchedEffect(waterMark.fontRef, waterMark.text) {
                        fontSession.syncFromConfig(waterMark.fontRef, waterMark.text)
                        fontSession.refreshCurrent(waterMark.fontRef)
                    }
                    EditorScreen(
                        forcedBottomTab = storeCaptureTab,
                        forcedOptionIndex = storeCaptureOption,
                        openTemplateSheetRequest = storeCaptureOpenTemplates,
                        fontPanelState = fontSession.state,
                        onFontPanelEvent = { event ->
                            when (event) {
                                FontPanelEvent.ImportFolder -> onPickFontFolder()
                                else -> fontSession.onEvent(event)
                            }
                        },
                        // A slider tick publishes the same list: map the photos again only for another one.
                        imageList = remember(sessionImages) { sessionImages.map { it.toUiProjection() } },
                        waterMark = waterMark,
                        selectedImage = (launchUi.curImageInfo ?: sessionImages.firstOrNull())
                            ?.toUiProjection(),
                        templates = templates,
                        preview = { previewModifier ->
                            // ADR-0043-D7: repaint the cell for each typed draft (source stays resident).
                            val textDraft = LocalEditorPreviewTextDraft.current
                            LaunchedEffect(textDraft) {
                                if (textDraft != previewTextDraft) {
                                    previewTextDraft = textDraft
                                    previewGen++
                                    textDraftRenders.submit(previewGen)
                                }
                            }
                            val dragItem = launchUi.curImageInfo ?: sessionImages.firstOrNull()
                            val dragPath = dragItem?.uri?.value.orEmpty()
                            val chrome = OverlayPreviewPolicy.decide(
                                selectedPath = dragPath.takeIf { it.isNotBlank() },
                                photoPath = previewSourcePath,
                                photoWidth = previewBitmap?.width,
                                cellReadyForWidth = overlayCell?.builtForWidth,
                                hasThumb = dragPath.isNotBlank(),
                            )
                            val livePhoto =
                                if (chrome == OverlayPreviewChrome.LiveLayers) previewBitmap else null
                            val liveOverlay =
                                if (chrome == OverlayPreviewChrome.LiveLayers) overlayCell else null
                            val identityLive = chrome == OverlayPreviewChrome.LiveLayers &&
                                previewSourcePath == dragPath &&
                                livePhoto != null &&
                                liveOverlay != null
                            LiveOverlayPreview(
                                onOffsetCommit = { x, y ->
                                    val live = services.session.launchScreenUiStateFlow.value.curImageInfo
                                        ?.takeIf { it.uri.value == dragPath }
                                    if (live != null && previewSourcePath == dragPath) {
                                        services.session.applyOffset(live.copy(offsetX = x, offsetY = y))
                                        overlayCell = overlayCell?.withOffset(x, y)
                                        previewGen++
                                        val gen = previewGen
                                        hostScope.launch { renderPreviewForCurrentSelection(gen = gen) }
                                    }
                                },
                                renderGestureCell = null,
                                renderGestureCellRaster = { config -> composeGestureCell(config, livePhoto!!.width) },
                                chrome = chrome,
                                photo = livePhoto,
                                overlay = liveOverlay,
                                waitThumb = if (chrome == OverlayPreviewChrome.WaitThumb &&
                                    dragItem != null
                                ) {
                                    { thumbMod ->
                                        me.rosuh.easywatermark.ui.image.ProductAsyncImage(
                                            thumb = me.rosuh.easywatermark.ui.image.ProductThumb(
                                                ref = dragItem.uri,
                                                maxEdgePx = me.rosuh.easywatermark.ui.image.ProductThumb.UI_THUMB_MAX_EDGE,
                                            ),
                                            contentDescription = stringResource(Res.string.editor_stage_preview),
                                            contentScale = ContentScale.Fit,
                                            modifier = thumbMod,
                                            // Main preview, not a thumbnail surface: stays a hard cut.
                                            fadeIn = false,
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = previewModifier
                                    .fillMaxSize()
                                    .testTag("sharedComposeWatermarkPreview")
                                    ,
                            )
                        },
                        // One function for every host pass: a new one would run all visible slots again.
                        thumbnail = remember { { image, description, thumbModifier -> FilmstripThumbnail(image, description, thumbModifier) } },
                        onBack = {
                            // Session NavigateBack owns Launch; clear optimistic shell flag
                            // and release staged sources + preview bitmaps (leave-editor lifecycle).
                            showEditor = false
                            beginLibraryReadLaunchVisit()
                            services.session.onBackPressed()
                            releaseEditorMediaResources()
                        },
                        onAddMoreImages = { requestPickPhotos() },
                        onShowSaveDialog = {
                            // Block export while progressive import still has Pending/in-flight work
                            // (fresh pick no longer clears Session until first Ready publishes).
                            if (progressiveImport.importInProgress) return@EditorScreen
                            // Opens the editor's export (not an immediate Photos write).
                            resetExportResult()
                            showSaveSheet = true
                        },
                        export = exportBinding,
                        onGoAboutScreen = { openAboutFromEditor() },
                        onClearWatermark = { clearLiveSticker() },
                        stickers = EditorStickerBinding(
                            stickers = stickers,
                            onApplyBuiltIn = { builtIn, bitmap -> applyBuiltInSticker(builtIn.storageKey, bitmap) },
                            onApplyUser = { applySticker(it) },
                            onImport = onPickIcon,
                            onDelete = { deleteStickers(it) },
                            onReload = { reloadStickers() },
                        ),
                        onImageSelected = { info ->
                            // In place: a photo in memory is on screen in the next frame.
                            hostScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                val path = info.uri.value
                                val switchBench = IosPreviewBench.scope("switch_image")
                                try {
                                    val hit = switchImage(info.uri, onSelected = { switchBench.mark("select") })
                                    if (currentFocusPath() == path) prefetchNeighborWatermarkedPreviews(path)
                                    switchBench.finish(mapOf("hit" to hit, "path" to path.substringAfterLast('/')))
                                } catch (t: Throwable) {
                                    switchBench.finish(mapOf("error" to (t.message ?: "fail")))
                                    statusLine = "Failed: ${t.message}"
                                }
                            }
                        },
                        onConfigChange = { change ->
                            // F2: typed WatermarkConfigChange from shared controls (no from()).
                            if (change is WatermarkConfigChange.Icon) {
                                onPickIcon()
                                return@EditorScreen
                            }
                            if (change is WatermarkConfigChange.Text) {
                                // The typing state's Done is a commit of its own: it is painted as the
                                // text the store has, not through the conflated repaints below.
                                scope.launch {
                                    previewGen += 1
                                    val gen = previewGen
                                    runCatching {
                                        val committed = saveOrToast(saveFailed) {
                                            services.session.applyConfigIf({ !disposed }, change)
                                        }
                                        if (committed != null && gen == previewGen) {
                                            renderPreviewForCurrentSelection(gen = gen, forceWaterMark = committed)
                                        }
                                    }.onFailure { t -> statusLine = "Failed: ${t.message}" }
                                }
                                return@EditorScreen
                            }
                            // Do not drop slider ticks on isBusy.
                            applyLiveConfigEdit(change)
                        },
                        onUseTemplate = { template ->
                            val content = template.content ?: return@EditorScreen
                            // Same invalidate path as onConfigChange: watermarkedPreviewKey is
                            // path+bucket only, so a cache hit would keep the old text raster.
                            scope.launch {
                                isBusy = true
                                try {
                                    previewGen += 1
                                    val gen = previewGen
                                    val committed = saveOrToast(saveFailed) {
                                        services.session.applyConfigIf(
                                            { !disposed }, WatermarkConfigChange.Text(content),
                                        )
                                    }
                                    if (committed != null && gen == previewGen) {
                                        renderPreviewForCurrentSelection(gen = gen, forceWaterMark = committed)
                                    }
                                } catch (t: Throwable) {
                                    statusLine = "Failed: ${t.message}"
                                }
                                isBusy = false
                            }
                        },
                        onAddTemplate = { text ->
                            scope.launch { saveOrToast(saveFailed) { templateEditor.add(text) } }
                        },
                        onUpdateTemplate = { template ->
                            scope.launch { saveOrToast(saveFailed) { templateEditor.update(template) } }
                        },
                        onDeleteTemplate = { template ->
                            scope.launch { saveOrToast(saveFailed) { templateEditor.delete(template) } }
                        },
                        layoutClass = layoutClass,
                    )
                    } // CompositionLocalProvider
                    } // BoxWithConstraints Editor
                }
                } // when (route)
            } // ProductShellHost

            // PermissionDialog page: the faster-preview explanation is dark like every product
            // screen (ADR-0042-D3 as amended); composed through its exit so its theme never lingers
            // over another screen.
            if (rememberEwmLayerComposed(showLibraryReadPickDialog)) {
                val dialogKind = libraryReadPickDialogKind
                    ?: LibraryReadBannerKind.Denied
                val dialogBody = when (dialogKind) {
                    LibraryReadBannerKind.Limited ->
                        stringResource(Res.string.tips_ios_library_read_upsell_limited)
                    LibraryReadBannerKind.Denied,
                    LibraryReadBannerKind.Restricted,
                    -> stringResource(Res.string.tips_ios_library_read_upsell_denied)
                }
                val confirmLabel = when (dialogKind) {
                    LibraryReadBannerKind.Limited ->
                        stringResource(Res.string.tips_ios_library_read_upsell_allow_all_photos)
                    LibraryReadBannerKind.Denied,
                    LibraryReadBannerKind.Restricted,
                    -> stringResource(Res.string.tips_ios_library_read_upsell_settings)
                }
                EwmScreenTheme(EwmColorMode.Dark) {
                EwmDialog(
                    visible = showLibraryReadPickDialog,
                    onDismissRequest = { continuePickAfterLibraryReadDialog() },
                    title = stringResource(Res.string.tips_ios_library_read_upsell_title),
                    text = dialogBody,
                    icon = EwmIcons.Lock,
                    // Built as the kit's convenience overload builds them, to carry the UI-test tags.
                    confirmButton = {
                        EwmButton(
                            confirmLabel,
                            onClick = {
                                showLibraryReadPickDialog = false
                                openLibraryReadBannerSettings()
                            },
                            modifier = Modifier.testTag("iosLibraryReadUpsellConfirm"),
                            variant = EwmButtonVariant.Primary,
                            size = EwmButtonSize.Lg,
                            fill = true,
                        )
                    },
                    dismissButton = {
                        EwmButton(
                            stringResource(Res.string.tips_ios_library_read_upsell_continue),
                            onClick = { continuePickAfterLibraryReadDialog() },
                            modifier = Modifier.testTag("iosLibraryReadUpsellContinue"),
                            variant = EwmButtonVariant.Secondary,
                            size = EwmButtonSize.Lg,
                            fill = true,
                        )
                    },
                )
                } // EwmScreenTheme
            }

            OpenSourceOverlayHost(
                visible = showOpenSource,
                onBack = { showOpenSource = false },
                onOpenLink = onOpenUrl,
            )

            // Toast page: one host per window, `space-16` above the safe area, in the colours of the
            // screen on top (as the Android root places it).
            EwmTopScreenColors {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(bottom = EwmTheme.space.space16),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    EwmToastHost(toasts)
                }
            }
            } // ProvideEwmHaptics
            } // ProvideMotionPolicy
        } // AppTheme
        } // ComposeUIViewController
    }

    /**
     * Focus-first bind for progressive import and user filmstrip focus.
     *
     * The Library frame and the Source run side by side; whichever has its overlay first is painted
     * ([paintSelectedPhoto]). Filmstrip UI is Coil-only (R3) — no repository Filmstrip warm here.
     *
     * **[ProgressiveFocusBindMode.ImportPriority]** (import focus Ready only): awaited, its ACK follows.
     *
     * **[ProgressiveFocusBindMode.UserScroll]** (settle / tap / remove):
     * Session select already completed; this path is cancelable via [previewGen].
     */
    private suspend fun bindProgressiveFocus(
        focusPath: String,
        mode: ProgressiveFocusBindMode,
    ) {
        if (disposed || focusPath.isBlank()) return
        // User scroll: already showing LiveLayers for this path — neighbor Source only.
        if (
            mode == ProgressiveFocusBindMode.UserScroll &&
            hasLiveLayers() &&
            previewSourcePath == focusPath
        ) {
            prefetchNeighborWatermarkedPreviews(focusPath)
            return
        }

        if (previewSourcePath != focusPath) clearLiveLayers()
        try {
            paintSelectedPhoto(focusPath)
            if (mode == ProgressiveFocusBindMode.ImportPriority) markFirstWatermarkedPreview()
        } catch (t: Throwable) {
            println(
                "IosProductRootHost: bindProgressiveFocus preview failed for '${focusPath.substringAfterLast('/')}': ${t.message ?: t::class.simpleName}",
            )
        }
        if (disposed || currentFocusPath() != focusPath) return
        // Neighbor WM prefetch (R1) — filmstrip UI is Coil-only (R3), no FilmstripRepo warm.
        prefetchNeighborWatermarkedPreviews(focusPath)
    }

    /**
     * Paints [path], which the Session has just selected. In memory: at once. Otherwise the Library
     * frame races the Source: the first one with its overlay shows, a Library frame that comes after
     * the Source is dropped ([shouldDropLibraryDerivative]).
     */
    private suspend fun paintSelectedPhoto(path: String) {
        previewGen += 1
        val gen = previewGen
        showEditor = true
        if (previewImages.peekCached(sourcePreviewKey(path)) == null) {
            hostScope.launch { tryPaintLibraryDerivative(path) }
        }
        val info = services.session.launchScreenUiStateFlow.value.selectedImageList
            .firstOrNull { it.uri.value == path }
        renderPreviewForCurrentSelection(
            gen = gen,
            forcePath = path,
            forceOffsetX = info?.offsetX,
            forceOffsetY = info?.offsetY,
        )
    }

    /**
     * Coil ProductThumb. JPEG/PNG = Skia; HEIC = IosHeifImageDecoder.
     * Shared max-edge with theme seed for memory-cache hits.
     */
    @Composable
    private fun FilmstripThumbnail(image: ImageInfoUi, contentDescription: String?, modifier: Modifier) {
        val path = image.uri.value
        if (path.isNotBlank() && path != "preview" && !markedFirstFilmstripPixels) {
            SideEffect { markFirstFilmstripPixels() }
        }
        me.rosuh.easywatermark.ui.image.ProductAsyncImage(
            thumb = me.rosuh.easywatermark.ui.image.ProductThumb(
                ref = image.uri,
                maxEdgePx = me.rosuh.easywatermark.ui.image.ProductThumb.UI_THUMB_MAX_EDGE,
            ),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }

    private fun markFirstFilmstripPixels() {
        if (markedFirstFilmstripPixels) return
        markedFirstFilmstripPixels = true
        me.rosuh.easywatermark.session.ImportTimelineProbe.mark(
            "first_filmstrip_pixels",
            me.rosuh.easywatermark.session.IosPickGenerationGate.currentPhotoGeneration(),
            "cell",
        )
    }

    private fun markFirstWatermarkedPreview() {
        if (markedFirstWatermarkedPreview || !hasLiveLayers()) return
        markedFirstWatermarkedPreview = true
        me.rosuh.easywatermark.session.ImportTimelineProbe.mark(
            "first_watermarked_preview",
            IosPickGenerationGate.currentPhotoGeneration(),
            "preview",
        )
    }

    /**
     * Legacy optimistic shell only — does **not** stage or retain multi full-res owners.
     * Production path is progressive NotificationCenter import; batch byte delivery remains for fixtures.
     */
    fun deliverPickedPhoto(bytes: ByteArray) {
        // G4: do not pin full-res bytes on the host; Session path is the durable owner.
        sourceBytes = null
        showEditor = true
    }

    /**
     * Import fonts from a security-scoped directory path. Caller must keep the scope alive
     * until [onComplete] runs.
     */
    fun importFontsFromDirectory(path: String, onComplete: () -> Unit) {
        val generation = fontSession.beginImport()
        hostScope.launch {
            try {
                fontSession.runImport(generation) {
                    fontAccess.importDirectory(path) {
                        !fontSession.importStillCurrent(generation)
                    }
                }
            } finally {
                onComplete()
            }
        }
    }

    /**
 * Deliver one picked source photo into the session.
 *
 * **Latency:** always stages + EnterEditor first (filmstrip updates immediately). Watermark
 * Export for the big preview runs only when [renderPreview] is true (use false for multi-pick * non-final items so N photos do not mean N full exports).
 *
 * @param append true to append to the current multi-image selection (add-more / multi-select tail).
 * @param renderPreview when true, run export pipeline for the focused (first) image after staging.
     */
    @Throws(Exception::class)
    suspend fun deliverPickedPhotoAndAwait(
        bytes: ByteArray,
        append: Boolean = false,
        renderPreview: Boolean = true,
        pickGeneration: Long,
    ) {
        deliverPickedPhotosBatch(
            images = listOf(bytes),
            append = append,
            renderPreview = renderPreview,
            pickGeneration = pickGeneration,
        )
    }

    /**
 * Navigate to the editor shell **immediately** (before any photo bytes are ready).
 * Call from Swift as soon as the picker dismisses so the user is not blocked on
 * `loadTransferable` / decode / stage. No "Loading…" chrome.
     */
    fun showEditorShellImmediately() {
        // Presentation-only optimistic shell; Session EnterEditor lands when stage succeeds.
        showEditor = true
        hideLibraryReadUpsell()
        // Leave preview blank (silent) until stage + placeholder / raster fill it.
        statusLine = ""
    }

    /**
 * Stage all [images] in **one** EnterEditor (filmstrip fills at once), prefetch filmstrip
 * Thumbs so fling is cold-miss free, then optionally raster the focused preview. *
 * Prefer [showEditorShellImmediately] first so UI is not gated on photo IO.
 * Swift should load **all** picker payloads then call this once (not per-item append).
     */
    /**
     * Stage + bind preview for a picker batch.
     *
     * @param pickGeneration token from [me.rosuh.easywatermark.session.IosPickGenerationGate.nextPhotoGeneration].
     * Session publication is generation-guarded (F12) inside [IosAppServices.stagePickedImagesBytes].
     */
    @Throws(Exception::class)
    suspend fun deliverPickedPhotosBatch(
        images: List<ByteArray>,
        append: Boolean = false,
        renderPreview: Boolean = true,
        pickGeneration: Long,
    ) {
        require(images.isNotEmpty()) { "deliverPickedPhotosBatch: empty" }
        // Disposed host must not stage or publish (lifecycle validity joins generation gate).
        if (disposed) return
        // Snapshot prior Session selection + host-owned temps for transactional ownership / revert.
        val previousLaunch = services.session.launchScreenUiStateFlow.value
        val previousSelection = previousLaunch.selectedImageList.toList()
        val previousWaterMark = previousLaunch.waterMark
        val previousOwned = ownedStagedPaths.toList()
        // F11/F16: stage+publish on Default; hostAlive re-checked at guarded publish boundary.
        // Public ObjC API is the 3-arg stagePickedImagesBytes; host uses internal lifecycle gate.
        val published = withContext(Dispatchers.Default) {
            services.stagePickedImagesBytesInternal(
                imageBytesList = images,
                append = append,
                pickGeneration = pickGeneration,
                hostAlive = { !disposed },
            )
        }
        // Test seam: force dispose in the post-publication / pre-ownership-registration window.
        me.rosuh.easywatermark.session.IosHostOwnershipProbe.awaitBeforeAdopt()
        // Identity-scoped adopt: cleanup/revert only when Session still holds this delivery.
        val adopt = adoptPublishedOwnership(
            previousOwned = previousOwned,
            previousSelection = previousSelection,
            previousWaterMark = previousWaterMark,
            append = append,
            deliveryStagedPaths = published.stagedPaths.toSet(),
            pickGeneration = pickGeneration,
            publishedSelectionUris = published.publishedSelectionUris,
        )
        if (!adopt.alive) {
            return
        }
        // G4 file-first: drop any host full-res source pin; staged paths + Session own identity.
        sourceBytes = null
        showEditor = true
        hideLibraryReadUpsell()
        statusLine = ""
        // Abort host UI bind if generation flipped after Session publish returned.
        if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isPhotoCurrent(pickGeneration)) {
            return
        }
        val launch = services.session.launchScreenUiStateFlow.value
        val paths = launch.selectedImageList.map { it.uri.value }.filter { it.isNotBlank() }
        val focusPath = (launch.curImageInfo ?: launch.selectedImageList.firstOrNull())?.uri?.value
        if (renderPreview && focusPath != null) {
            loadSource(focusPath, committedPreviewBucket)
            // F16: re-validate after decode suspension before any host cache/preview write.
            me.rosuh.easywatermark.session.IosPickPublishProbe
                .awaitBeforeHostPreviewBind(pickGeneration)
            if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isPhotoCurrent(pickGeneration)) {
                return
            }
        }

        if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isPhotoCurrent(pickGeneration)) {
            return
        }
        // R3: filmstrip UI is Coil ProductAsyncImage — do not warm FilmstripRepo on import.

        if (!renderPreview) {
            return
        }
        if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isPhotoCurrent(pickGeneration)) {
            return
        }
        previewGen += 1
        val gen = previewGen
        // Await first LiveLayers. deliver is already suspend; fire-and-forget
        // hostScope.launch raced CI's 2s identity poll (k1 A→B bind).
        try {
            if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isPhotoCurrent(pickGeneration)) {
                return
            }
            renderPreviewForCurrentSelection(gen = gen)
        } catch (t: Throwable) {
            statusLine = "Preview failed: ${t.message}"
        }
        if (focusPath != null) prefetchNeighborWatermarkedPreviews(focusPath)
    }

    private data class OwnershipAdoptResult(val alive: Boolean)

    private enum class LateDisposeSessionAction {
        /** Host alive — ownership adopted. */
        Alive,

        /** Host disposed; Session still this delivery; previous paths readable → restore. */
        RevertPrevious,

        /** Host disposed; Session still this delivery; previous dead/empty → leave editor empty. */
        NavigateBack,

        /** Host disposed; a newer generation already owns Session — do not touch Session. */
        LeaveSession,
    }

    /**
     * Atomically w.r.t. [dispose]: adopt Session-published `ewm_src_*` into [ownedStagedPaths],
     * or perform **identity-scoped** late-dispose cleanup for [deliveryStagedPaths] only.
     *
     * Late-dispose rules (attempt 5):
     * - Cleanup deletes only paths staged by **this** delivery (never enumerate process-wide Session
     *   as ownership, and never delete a newer generation's paths).
     * - Session is mutated only when generation is still current **and** Session selection still
     *   equals [publishedSelectionUris] (this delivery still owns Session).
     * - Never restore [previousSelection] when those paths were already deleted by [dispose].
     *
     * Session intents use [dispatchAndAwait] **outside** [lifecycleLock] so dispose cannot
     * deadlock against a suspended Main intent.
     */
    private suspend fun adoptPublishedOwnership(
        previousOwned: List<String>,
        previousSelection: List<me.rosuh.easywatermark.data.model.ImageInfo>,
        previousWaterMark: me.rosuh.easywatermark.data.model.WaterMark,
        append: Boolean,
        deliveryStagedPaths: Set<String>,
        pickGeneration: Long,
        publishedSelectionUris: List<String>,
    ): OwnershipAdoptResult {
        var action = LateDisposeSessionAction.Alive
        lifecycleLock.lock()
        try {
            val launch = services.session.launchScreenUiStateFlow.value
            val sessionUris = launch.selectedImageList.map { it.uri.value }
            val sessionSet = sessionUris.toSet()
            val sessionOwned = sessionUris.filter { it.contains("ewm_src_") }.toSet()
            val genCurrent =
                me.rosuh.easywatermark.session.IosPickGenerationGate.isPhotoCurrent(pickGeneration)
            // Exact selection identity: this delivery still owns the process-wide Session.
            val sessionStillOurs = genCurrent && sessionUris == publishedSelectionUris

            if (disposed) {
                // Identity-scoped temp cleanup: only this delivery's staged paths.
                // If a newer generation already owns Session, keep any of our paths that it still
                // references (unusual but safe); delete the rest.
                val toDelete = if (sessionStillOurs) {
                    deliveryStagedPaths
                } else {
                    deliveryStagedPaths.filter { it !in sessionSet }
                }
                toDelete.forEach { IosSourceStager.deleteQuietly(it) }

                action = if (!sessionStillOurs) {
                    LateDisposeSessionAction.LeaveSession
                } else if (previousSelection.isNotEmpty() && previousSelectionReadable(previousSelection)) {
                    LateDisposeSessionAction.RevertPrevious
                } else {
                    // Dispose may have deleted previous host-owned ewm_src paths — never restore
                    // Session to dead files.
                    LateDisposeSessionAction.NavigateBack
                }
            } else if (!append) {
                previousOwned.filter { it !in sessionOwned }.forEach { IosSourceStager.deleteQuietly(it) }
                ownedStagedPaths.clear()
                previewImages.clearFromOwner()
                clearLiveLayers()
                // Track current Session ewm_src paths (replace publishes full selection).
                sessionOwned.forEach { ownedStagedPaths.add(it) }
            } else {
                // Append: own exactly the paths this delivery staged (not process-wide diff).
                deliveryStagedPaths.forEach { ownedStagedPaths.add(it) }
            }
        } finally {
            lifecycleLock.unlock()
        }
        when (action) {
            LateDisposeSessionAction.Alive,
            LateDisposeSessionAction.LeaveSession,
            -> Unit
            LateDisposeSessionAction.RevertPrevious -> {
                services.session.dispatchAndAwait(
                    me.rosuh.easywatermark.session.AppIntent.EnterEditor(
                        selected = previousSelection,
                        waterMark = previousWaterMark,
                    ),
                )
            }
            LateDisposeSessionAction.NavigateBack -> {
                services.session.dispatchAndAwait(
                    me.rosuh.easywatermark.session.AppIntent.NavigateBack,
                )
            }
        }
        return OwnershipAdoptResult(alive = action == LateDisposeSessionAction.Alive)
    }

    /** True when every previous selection path still exists (non-ewm paths assumed durable). */
    private fun previousSelectionReadable(
        previousSelection: List<me.rosuh.easywatermark.data.model.ImageInfo>,
    ): Boolean {
        val fm = NSFileManager.defaultManager
        return previousSelection.all { info ->
            val path = info.uri.value
            if (path.isBlank()) return@all false
            if (!path.contains("ewm_src_")) return@all true
            fm.fileExistsAtPath(path)
        }
    }

    private fun prewarmStickers(list: List<me.rosuh.easywatermark.data.model.Sticker> = stickers) {
        if (disposed || list.isEmpty()) return
        stickerPrewarmJob?.cancel()
        stickerPrewarmJob = hostScope.launch(Dispatchers.Default) {
            for (sticker in list.take(8)) {
                if (disposed) break
                runCatching {
                    IosWatermarkIconCache.decoded(
                        sticker.icon,
                        IosPreviewRaster.ICON_MAX_EDGE_PX,
                    )
                }
            }
        }
    }

    private fun reloadStickers() {
        stickerReloadJob?.cancel()
        stickerReloadJob = hostScope.launch {
            val loaded = stickerCatalogMutex.withLock {
                withContext(Dispatchers.Default) {
                    if (disposed) emptyList() else IosIconPersistence.loadStickers()
                }
            }
            if (disposed) return@launch
            stickers = loaded
            if (isInEditor()) {
                prewarmStickers(loaded)
            }
        }
    }

    internal fun clearLiveStickerForTests() = clearLiveSticker()

    private fun clearLiveSticker() {
        val gen = ++stickerActionGen
        stickerSwitchJob?.cancel()
        stickerSwitchJob = hostScope.launch {
            val latest = stickerCatalogMutex.withLock {
                if (disposed || gen != stickerActionGen) return@withLock null
                services.waterMarkRepo.updateIcon(MediaRef.Empty)
                services.waterMarkRepo.currentConfig()
            } ?: return@launch
            if (disposed || gen != stickerActionGen) return@launch
            previewGen += 1
            renderPreviewForCurrentSelection(gen = previewGen, forceWaterMark = latest)
        }
    }

    private suspend fun sanitizeCurrentSingleOffsetIfNeeded(markNow: WaterMark? = null) {
        val current = services.session.launchScreenUiStateFlow.value.curImageInfo ?: return
        val resolvedMark = markNow ?: services.waterMarkRepo.waterMark.first()
        if (resolvedMark.tileMode != WatermarkTileMode.CLAMP) return
        val coerced = me.rosuh.easywatermark.data.model.StickerPlacement
            .sanitizeLiveSingleOffset(current.offsetX, current.offsetY) ?: return
        services.session.applyOffset(current.copy(offsetX = coerced.first, offsetY = coerced.second))
    }

    private fun appendSticker(icon: MediaRef) {
        if (icon.value.isBlank()) return
        hostScope.launch {
            val loaded = stickerCatalogMutex.withLock {
                withContext(Dispatchers.Default) {
                    if (disposed) return@withContext emptyList()
                    val sticker = me.rosuh.easywatermark.data.model.Sticker(
                        id = platform.Foundation.NSUUID().UUIDString(),
                        icon = icon,
                    )
                    val next = me.rosuh.easywatermark.data.model.StickerCatalog.add(
                        IosIconPersistence.readCatalogText(),
                        sticker,
                    )
                    IosIconPersistence.writeCatalogText(next)
                    IosIconPersistence.loadStickers()
                }
            }
            if (disposed) return@launch
            stickerReloadJob?.cancel()
            stickers = loaded
            if (isInEditor()) {
                prewarmStickers(loaded)
            }
        }
    }

    /**
     * [key] names the deterministic file (`icon_builtin_<key>.png`). Every pick rewrites it, as
     * Android and Desktop do: a readable cached file may hold art an older build wrote under the
     * same key (ADR-0041-A9, lead's ruling), so it is never reused.
     */
    private fun applyBuiltInSticker(
        key: String,
        bitmap: ImageBitmap,
    ) {
        val gen = ++stickerActionGen
        stickerSwitchJob?.cancel()
        stickerSwitchJob = hostScope.launch {
            val path = withContext(Dispatchers.Default) {
                val bytes = me.rosuh.easywatermark.render.IosWatermarkRenderer.encodePng(bitmap)
                IosIconPersistence.writeBuiltInIconBytes(key, bytes)
            }
            if (disposed || gen != stickerActionGen) return@launch
            val committed = services.session.applyConfigIf(
                stillValid = { !disposed && gen == stickerActionGen },
                change = WatermarkConfigChange.Icon(MediaRef(path)),
            ) ?: return@launch
            sanitizeCurrentSingleOffsetIfNeeded(committed)
            if (disposed || gen != stickerActionGen) return@launch
            previewGen += 1
            renderPreviewForCurrentSelection(gen = previewGen, forceWaterMark = committed)
        }
    }

    private fun applySticker(sticker: me.rosuh.easywatermark.data.model.Sticker) {
        val gen = ++stickerActionGen
        stickerSwitchJob?.cancel()
        stickerSwitchJob = hostScope.launch {
            val committed = stickerCatalogMutex.withLock {
                if (disposed || gen != stickerActionGen) return@withLock null
                val stillInCatalog = withContext(Dispatchers.Default) {
                    if (disposed) return@withContext false
                    val existing = IosIconPersistence.readCatalogText()
                    val decoded = me.rosuh.easywatermark.data.model.StickerCatalog.decode(existing)
                    if (decoded.none { it.id == sticker.id }) {
                        false
                    } else {
                        val next = me.rosuh.easywatermark.data.model.StickerCatalog.markUsed(
                            existing,
                            sticker.id,
                        )
                        if (next != existing) {
                            IosIconPersistence.writeCatalogText(next)
                        }
                        true
                    }
                }
                if (!stillInCatalog || disposed || gen != stickerActionGen) return@withLock null
                services.session.applyConfigIf(
                    stillValid = { !disposed && gen == stickerActionGen },
                    change = WatermarkConfigChange.Icon(sticker.icon),
                )
            } ?: return@launch
            sanitizeCurrentSingleOffsetIfNeeded(committed)
            if (disposed || gen != stickerActionGen) return@launch
            previewGen += 1
            renderPreviewForCurrentSelection(gen = previewGen, forceWaterMark = committed)
        }
    }

    private fun deleteStickers(
        targets: List<me.rosuh.easywatermark.data.model.Sticker>,
    ) {
        if (targets.isEmpty()) return
        stickerActionGen += 1
        hostScope.launch {
            val ids = targets.map { it.id }.toSet()
            var clearedWm: WaterMark? = null
            val loaded = stickerCatalogMutex.withLock {
                val (loadedList, deletedOrphanPaths) = withContext(Dispatchers.Default) {
                    if (disposed) {
                        return@withContext emptyList<me.rosuh.easywatermark.data.model.Sticker>() to emptySet<String>()
                    }
                    val next = me.rosuh.easywatermark.data.model.StickerCatalog.removeAll(
                        IosIconPersistence.readCatalogText(),
                        ids,
                    )
                    IosIconPersistence.writeCatalogText(next)
                    val remainingPaths = me.rosuh.easywatermark.data.model.StickerCatalog.decode(next)
                        .mapTo(mutableSetOf()) {
                            IosIconPersistence.resolveOwnedPath(it.icon.value) ?: it.icon.value
                        }
                    val orphanedPaths = linkedSetOf<String>()
                    targets.asSequence()
                        .distinctBy { IosIconPersistence.resolveOwnedPath(it.icon.value) ?: it.icon.value }
                        .filter {
                            val resolved = IosIconPersistence.resolveOwnedPath(it.icon.value) ?: it.icon.value
                            resolved !in remainingPaths
                        }
                        .forEach { target ->
                            val resolved = IosIconPersistence.resolveOwnedPath(target.icon.value) ?: target.icon.value
                            orphanedPaths.add(resolved)
                            IosIconPersistence.deleteIfOwned(target.icon.value)
                        }
                    IosIconPersistence.loadStickers() to orphanedPaths
                }
                if (disposed) return@withLock emptyList()
                val currentLive = services.waterMarkRepo.currentConfig().iconUri.value
                val normalizedLive = IosIconPersistence.resolveOwnedPath(currentLive) ?: currentLive
                if (normalizedLive.isNotEmpty() && normalizedLive in deletedOrphanPaths) {
                    services.waterMarkRepo.updateIcon(MediaRef.Empty)
                    clearedWm = services.waterMarkRepo.currentConfig()
                }
                loadedList
            }
            if (disposed) return@launch
            stickerReloadJob?.cancel()
            stickers = loaded
            previewGen += 1
            renderPreviewForCurrentSelection(gen = previewGen, forceWaterMark = clearedWm)
        }
    }

    private fun normalizeCustomIconBytes(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) return bytes
        val isHeif = IosImageDecoder.isHeif(bytes)
        val meta = runCatching {
            me.rosuh.easywatermark.render.IosImageIODecoder.metadataFromBytes(bytes)
        }.getOrNull()
        val longest = meta?.let { maxOf(it.width, it.height) } ?: 0
        if (!isHeif && longest <= CUSTOM_STICKER_MAX_EDGE_PX) {
            return bytes
        }
        val targetEdge = if (longest in 1 until CUSTOM_STICKER_MAX_EDGE_PX) {
            longest
        } else {
            CUSTOM_STICKER_MAX_EDGE_PX
        }
        return runCatching {
            val bitmap = if (isHeif) {
                me.rosuh.easywatermark.render.IosImageIODecoder
                    .decodeThumbnailBitmapFromBytes(bytes, maxEdgePx = targetEdge)
                    .asComposeImageBitmap()
            } else {
                IosImageDecoder.decodeThumbnail(bytes, maxEdgePx = targetEdge)
            }
            me.rosuh.easywatermark.render.IosWatermarkRenderer.encodePng(bitmap)
        }.getOrElse { bytes }
    }

    /**
     * @param pickGeneration icon generation from [me.rosuh.easywatermark.session.IosPickGenerationGate.nextIconGeneration]
     * (F15/F16 — Kotlin publication boundary for icon config via [WatermarkSessionViewModel.applyConfigIf]).
     */
    @Throws(Exception::class)
    suspend fun deliverIconBytesAndAwait(bytes: ByteArray, pickGeneration: Long) {
        isBusy = true
        try {
            if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isIconCurrent(pickGeneration)) {
                throw me.rosuh.easywatermark.session.StalePickGenerationException(pickGeneration)
            }
            val path = withContext(Dispatchers.Default) {
                IosIconPersistence.writeIconBytes(normalizeCustomIconBytes(bytes))
            }
            // Re-check after IO before config publication (F15/F16).
            me.rosuh.easywatermark.session.IosPickPublishProbe.awaitBeforeIconConfig(pickGeneration)
            if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isIconCurrent(pickGeneration)) {
                me.rosuh.easywatermark.data.repo.IosIconPersistence.deleteIfOwned(path)
                throw me.rosuh.easywatermark.session.StalePickGenerationException(pickGeneration)
            }
            val applied = services.session.applyConfigIf(
                stillValid = {
                    me.rosuh.easywatermark.session.IosPickGenerationGate.isIconCurrent(pickGeneration)
                },
                change = WatermarkConfigChange.Icon(MediaRef(path)),
            )
            if (applied == null) {
                me.rosuh.easywatermark.data.repo.IosIconPersistence.deleteIfOwned(path)
                throw me.rosuh.easywatermark.session.StalePickGenerationException(pickGeneration)
            }
            // Host-side bind only when generation is still current after config write.
            if (!me.rosuh.easywatermark.session.IosPickGenerationGate.isIconCurrent(pickGeneration)) {
                return
            }
            stickerActionGen += 1
            appendSticker(MediaRef(path))
            previewGen += 1
            renderPreviewForCurrentSelection(gen = previewGen)
        } finally {
            isBusy = false
        }
    }

    /**
     * Legacy secondary status hook (single-item fire-and-forget paths).
     * Production batch export awaits Photos via [onSaveToPhotos] and does not rely on this
     * for batch counts (D4).
     */
    fun markSavedToPhotos(success: Boolean, message: String? = null) {
        isSaving = false
        if (success) {
            sheetExportFinished = true
            statusLine = "Saved to Photos"
        } else {
            statusLine = message ?: "Save failed"
        }
    }

    /**
     * Editor main preview: decode Source, compose overlay cell, publish atomically.
     * Never paints [IosPreviewRaster.renderWatermarked]. Draft updates overlay offset only.
     * [gen] drops stale ImageIO results on rapid filmstrip taps.
     */
    private suspend fun renderPreviewForCurrentSelection(
        gen: Int,
        draftOffset: Pair<Float, Float>? = null,
        forcePath: String? = null,
        forceOffsetX: Float? = null,
        forceOffsetY: Float? = null,
        forceWaterMark: WaterMark? = null,
    ) {
        val isDraft = draftOffset != null
        val hostBench = ClampDragBench.previewScope(
            if (isDraft) "ios_draft_preview" else "ios_preview_refresh",
        )
        val launch = services.session.launchScreenUiStateFlow.value
        val cur = when {
            forcePath != null -> launch.selectedImageList.firstOrNull { it.uri.value == forcePath }
                ?: launch.curImageInfo?.takeIf { it.uri.value == forcePath }
            else -> launch.curImageInfo ?: launch.selectedImageList.firstOrNull()
        }
        val sourcePath = forcePath ?: cur?.uri?.value.orEmpty()
        if (sourcePath.isBlank()) return
        val wm = (forceWaterMark ?: launch.waterMark).withPreviewTextDraft(previewTextDraft)
        val previewBucket = committedPreviewBucket
        val ox = draftOffset?.first ?: forceOffsetX ?: cur?.offsetX ?: 0.5f
        val oy = draftOffset?.second ?: forceOffsetY ?: cur?.offsetY ?: 0.5f
        hostBench.mark("sessionRead")

        if (isDraft && hasLiveLayers() && previewSourcePath == sourcePath) {
            overlayCell = overlayCell?.withOffset(ox, oy)
            hostBench.mark("overlayOffset")
            hostBench.finish(mapOf("isDraft" to true, "offsetX" to ox, "offsetY" to oy))
            return
        }

        previewImages.setFocusFromOwner(sourcePreviewKey(sourcePath, previewBucket))
        val source = previewImages.peekCached(sourcePreviewKey(sourcePath, previewBucket))
            ?: loadSource(sourcePath, previewBucket)
            ?: return
        hostBench.mark("source")
        if (disposed || gen != previewGen) {
            hostBench.finish(mapOf("staleGen" to true, "isDraft" to isDraft))
            return
        }
        cachedIosOverlayCell(wm, source.width, ox, oy)?.let { overlay ->
            publishSourceLayers(sourcePath, source, overlay)
            hostBench.finish(
                mapOf(
                    "cellReuse" to true,
                    "isDraft" to isDraft,
                    "path" to sourcePath.substringAfterLast('/'),
                    "w" to source.width,
                    "h" to source.height,
                ),
            )
            return
        }
        val effectiveWm = resolveRenderableWaterMark(wm)
        if (disposed || gen != previewGen) {
            hostBench.finish(mapOf("staleGen" to true, "isDraft" to isDraft))
            return
        }
        val (renderWm, overlay) = composeOverlayWithIconFallback(
            wm = effectiveWm,
            canRecover = { !disposed && gen == previewGen },
            compose = { activeWm -> composeIosOverlayCell(activeWm, source.width, ox, oy) },
        )
        hostBench.mark("compose")
        if (gen != previewGen) {
            hostBench.finish(mapOf("staleGen" to true, "isDraft" to isDraft))
            return
        }
        if (
            !OverlayPreviewPolicy.canPublishLivePhoto(
                selectedPath = sourcePath,
                photoPath = sourcePath,
                photoWidth = source.width,
                cellReadyForWidth = overlay.builtForWidth,
            )
        ) {
            hostBench.finish(mapOf("blockedPublish" to true))
            return
        }
        publishSourceLayers(sourcePath, source, overlay)
        hostBench.finish(
            mapOf(
                "isDraft" to isDraft,
                "path" to sourcePath.substringAfterLast('/'),
                "w" to source.width,
                "h" to source.height,
                "offsetX" to ox,
                "offsetY" to oy,
            ),
        )
    }

    /**
     * The typing draft on the photo as currently shown (ADR-0043-D7, AGENTS.md Preview): only the
     * text cell is composed again, against the live photo layer; nothing loads or decodes the source.
     * Without the Source of the current photo on screen it falls back to the full paint.
     */
    private suspend fun renderTextDraftCell(gen: Int) {
        val launch = services.session.launchScreenUiStateFlow.value
        val cur = launch.curImageInfo ?: launch.selectedImageList.firstOrNull()
        val path = cur?.uri?.value.orEmpty()
        val photo = previewBitmap
        val wm = launch.waterMark.withPreviewTextDraft(previewTextDraft)
        if (cur == null || photo == null || !showsSourceOf(path) || wm.markMode != WatermarkMode.Text) {
            renderPreviewForCurrentSelection(gen = gen)
            return
        }
        val overlay = cachedIosOverlayCell(wm, photo.width, cur.offsetX, cur.offsetY)
            ?: composeIosOverlayCell(wm, photo.width, cur.offsetX, cur.offsetY)
        if (disposed || gen != previewGen) return
        publishLiveLayers(path, photo, overlay)
    }

    /**
     * A slider or style edit: published from memory, then painted. In this frame when nothing has to
     * be rastered for it (opacity, tile mode, a size seen before), else by [configChangeRenders].
     */
    internal fun applyLiveConfigEdit(change: WatermarkConfigChange) {
        hostScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                services.session.applyConfigIf({ !disposed }, change) ?: return@launch
                if (!paintConfigFromMemory()) configChangeRenders.submit(Unit)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                statusLine = "Failed: ${t.message}"
            }
        }
    }

    /** @return false when the cell of the current config is not in memory, or no Source is showing. */
    private fun paintConfigFromMemory(): Boolean {
        val launch = services.session.launchScreenUiStateFlow.value
        val cur = launch.curImageInfo ?: launch.selectedImageList.firstOrNull() ?: return false
        val photo = previewBitmap?.takeIf { showsSourceOf(cur.uri.value) } ?: return false
        val wm = launch.waterMark.withPreviewTextDraft(previewTextDraft)
        val overlay = cachedIosOverlayCell(wm, photo.width, cur.offsetX, cur.offsetY) ?: return false
        // Drops the paint in flight for an older config.
        previewGen += 1
        publishLiveLayers(cur.uri.value, photo, overlay)
        return true
    }

    private fun startSourceLoad(path: String) {
        val bucket = committedPreviewBucket
        previewImages.setFocusFromOwner(sourcePreviewKey(path, bucket))
        hostScope.launch(start = CoroutineStart.UNDISPATCHED) { loadSource(path, bucket) }
    }

    /** Joins a load of the same photo already running. */
    private suspend fun loadSource(path: String, bucket: Int): ImageBitmap? =
        previewImages.load(sourcePreviewKey(path, bucket)) {
            withContext(Dispatchers.Default) {
                IosPreviewRaster.decodeSourcePlaceholder(path, maxEdgePx = bucket)
            }
        }

    private fun hasLiveLayers(): Boolean =
        previewBitmap != null && overlayCell != null && !previewSourcePath.isNullOrBlank()

    /** Whether [path] is on screen with its Source: a Library frame or an old bucket still waits for it. */
    private fun showsSourceOf(path: String): Boolean = hasLiveLayers() && previewSourcePath == path &&
        previewBitmap === previewImages.peekCached(sourcePreviewKey(path))

    private fun clearLiveLayers() {
        clearLibraryDerivative()
        previewBitmap = null
        overlayCell = null
        previewSourcePath = null
        watermarkedPreviewSourcePath = null
    }

    private fun publishSourceLayers(path: String, source: ImageBitmap, overlay: OverlayCell) {
        publishLiveLayers(path, source, overlay)
        if (previewBitmap === source) clearLibraryDerivative()
    }

    private fun publishLiveLayers(path: String, photo: ImageBitmap, overlay: OverlayCell) {
        if (
            !OverlayPreviewPolicy.canPublishLivePhoto(
                selectedPath = path,
                photoPath = path,
                photoWidth = photo.width,
                cellReadyForWidth = overlay.builtForWidth,
            )
        ) {
            return
        }
        previewBitmap = photo
        overlayCell = overlay
        previewSourcePath = path
        watermarkedPreviewSourcePath = path
    }

    private suspend fun composeIosOverlayCell(
        wm: WaterMark,
        imageWidth: Int,
        ox: Float,
        oy: Float,
    ): OverlayCell {
        val family = overlayFontFamily(wm)
        // Icon, cell and stitched REPEAT tile are all made off the main thread.
        return withContext(Dispatchers.Default) {
            renderOverlayCell(
                config = wm,
                imageWidth = imageWidth,
                offsetX = ox,
                offsetY = oy,
                env = IosTextRasterEnv.textRasterEnv(),
                icon = wm.takeIf { it.markMode == WatermarkMode.Image && it.iconUri.value.isNotBlank() }
                    ?.let { IosWatermarkIconCache.decoded(it.iconUri, IosPreviewRaster.ICON_MAX_EDGE_PX) },
                fontFamily = family,
            )
        }
    }

    /** What [composeIosOverlayCell] would return, from memory only; an empty overlay needs nothing. */
    private fun cachedIosOverlayCell(wm: WaterMark, imageWidth: Int, ox: Float, oy: Float): OverlayCell? {
        val isText = wm.markMode == WatermarkMode.Text
        val family = overlayFont?.takeIf { isText && it.first == wm.fontRef }?.second
        val icon = if (isText) null else IosWatermarkIconCache.cached(wm.iconUri, IosPreviewRaster.ICON_MAX_EDGE_PX)
        val needsNothing = if (isText) wm.text.isBlank() else wm.iconUri.value.isBlank()
        if (!needsNothing && family == null && icon == null) return null
        return cachedOverlayCell(wm, imageWidth, ox, oy, IosTextRasterEnv.textRasterEnv(), icon, family)
    }

    private suspend fun overlayFontFamily(wm: WaterMark): FontFamily? {
        if (wm.markMode != WatermarkMode.Text || wm.text.isBlank()) return null
        return when (val resolution = fontAccess.resolve(wm.fontRef)) {
            is me.rosuh.easywatermark.font.FontResolution.Success -> {
                fontSession.bindResolved(wm.fontRef, resolution.family)
                overlayFont = wm.fontRef to resolution.family
                resolution.family
            }
            is me.rosuh.easywatermark.font.FontResolution.Failure ->
                error(resolution.reason)
        }
    }

    private suspend fun composeGestureCell(config: WaterMark, imageWidth: Int): RasteredWatermarkCell {
        val family = overlayFontFamily(config)
        return withContext(Dispatchers.Default) {
            IosPreviewRaster.composeCellRaster(config, imageWidth, family)
        }
    }

    /**
     * Relocate persisted iOS icon paths across sandbox container rotations while in Image mode, or
     * reset cleanly to Text mode when the persisted icon is missing/unreadable so preview never
     * traps on a 128px WaitThumb. Uses [WatermarkSessionViewModel.applyConfigIf] under sessionMutex
     * so repo and Session stay synchronized without flipping concurrent Text edits.
     */
    private suspend fun resolveRenderableWaterMark(wm: WaterMark): WaterMark {
        if (wm.markMode != WatermarkMode.Image) return wm
        val iconRef = wm.iconUri
        if (iconRef.value.isNotBlank() && IosIconPersistence.canReadIcon(iconRef)) {
            val relocated = IosIconPersistence.resolveOwnedPath(iconRef.value)
            if (relocated != null && relocated != iconRef.value) {
                val healed = services.session.applyConfigIf(
                    stillValid = {
                        val current = services.session.launchScreenUiStateFlow.value.waterMark
                        !disposed &&
                            current.markMode == WatermarkMode.Image &&
                            current.iconUri == iconRef
                    },
                    change = WatermarkConfigChange.Icon(MediaRef(relocated)),
                )
                return healed ?: services.session.launchScreenUiStateFlow.value.waterMark
            }
            return wm
        }
        return recoverMissingOrCorruptedIconToText(iconRef)
    }

    private suspend fun recoverMissingOrCorruptedIconToText(failedIconUri: MediaRef): WaterMark {
        println(
            "IosProductRootHost: missing or unreadable icon '${failedIconUri.value}'; resetting mode to Text",
        )
        val recovered = services.session.applyConfigIf(
            stillValid = {
                val current = services.session.launchScreenUiStateFlow.value.waterMark
                !disposed &&
                    current.markMode == WatermarkMode.Image &&
                    current.iconUri == failedIconUri
            },
            change = WatermarkConfigChange.MarkMode(WatermarkMode.Text),
        )
        return recovered ?: services.session.launchScreenUiStateFlow.value.waterMark
    }

    private suspend fun composeOverlayWithIconFallback(
        wm: WaterMark,
        canRecover: () -> Boolean,
        compose: suspend (WaterMark) -> OverlayCell,
    ): Pair<WaterMark, OverlayCell> {
        return try {
            wm to compose(wm)
        } catch (t: Throwable) {
            if (wm.markMode == WatermarkMode.Image && canRecover()) {
                println(
                    "IosProductRootHost: icon overlay compose failed for '${wm.iconUri.value}' (${t.message ?: t::class.simpleName}); resetting mode to Text",
                )
                val recovered = recoverMissingOrCorruptedIconToText(wm.iconUri)
                if (
                    !canRecover() ||
                    (recovered.markMode == WatermarkMode.Image && recovered.iconUri == wm.iconUri)
                ) {
                    throw t
                }
                recovered to compose(recovered)
            } else {
                throw t
            }
        }
    }

    private fun clearLibraryDerivative() {
        libraryDerivativeBitmap = null
        libraryDerivativePath = null
    }

    private fun beginLibraryReadLaunchVisit() {
        if (!libraryReadLaunchVisitActive) {
            libraryReadLaunchVisitActive = true
            libraryReadBannerDismissedThisVisit = false
        }
        refreshLibraryReadBanner()
    }

    private fun hideLibraryReadUpsell() {
        libraryReadLaunchVisitActive = false
        showLibraryReadPickDialog = false
        pendingPickAfterDialog = false
    }

    private fun dismissLibraryReadBanner() {
        libraryReadBannerDismissedThisVisit = true
        showLibraryReadPickDialog = false
        pendingPickAfterDialog = false
    }

    private fun openLibraryReadBannerSettings() {
        val url = UIApplicationOpenSettingsURLString
        lastLibraryReadCtaUrlForTests = url
        onOpenUrl(url)
    }

    private fun requestPickPhotos() {
        hostScope.launch {
            requestPickPhotosSuspend()
        }
    }

    private suspend fun requestPickPhotosSuspend() {
        if (disposed) return
        IosPhotoLibraryAccess.requestOnceIfNeeded()
        if (disposed) return
        val kind = libraryReadKindFor(IosPhotoLibraryAccess.status())
        if (kind != null && !libraryReadBannerDismissedThisVisit) {
            libraryReadPickDialogKind = kind
            showLibraryReadPickDialog = true
            pendingPickAfterDialog = true
            return
        }
        onPickPhoto()
    }

    private fun continuePickAfterLibraryReadDialog() {
        showLibraryReadPickDialog = false
        libraryReadBannerDismissedThisVisit = true
        val pending = pendingPickAfterDialog
        pendingPickAfterDialog = false
        if (pending && !disposed) onPickPhoto()
    }

    private fun libraryReadKindFor(
        status: IosPhotoLibraryAccess.Status,
    ): LibraryReadBannerKind? = when (status) {
        IosPhotoLibraryAccess.Status.Limited -> LibraryReadBannerKind.Limited
        IosPhotoLibraryAccess.Status.Denied -> LibraryReadBannerKind.Denied
        IosPhotoLibraryAccess.Status.Restricted -> LibraryReadBannerKind.Restricted
        IosPhotoLibraryAccess.Status.Authorized,
        IosPhotoLibraryAccess.Status.NotDetermined,
        -> null
    }

    /**
     * No persistent strip. If Settings flipped to Allow All, drop a showing
     * dialog and resume the pick the user already started.
     */
    private fun refreshLibraryReadBanner() {
        if (disposed) return
        val status = IosPhotoLibraryAccess.status()
        if (libraryReadKindFor(status) == null) {
            val pending = pendingPickAfterDialog
            showLibraryReadPickDialog = false
            pendingPickAfterDialog = false
            libraryReadPickDialogKind = null
            if (
                pending &&
                status == IosPhotoLibraryAccess.Status.Authorized &&
                !disposed
            ) {
                onPickPhoto()
            }
        } else if (!showLibraryReadPickDialog) {
            // Returned from Settings without Allow All — don't surprise-open later.
            pendingPickAfterDialog = false
        }
    }

    private fun sourceFastPathKey(path: String, bucket: Int = committedPreviewBucket) =
        IosPreviewKey(path, bucket, IosPreviewPurpose.SourceFastPath)

    /**
     * Session / preview focus for Library-derivative freshness.
     * Same-switch ImageIO [previewGen] bump is not stale; a different selected path is.
     */
    private fun currentFocusPath(): String? {
        val launch = services.session.launchScreenUiStateFlow.value
        return launch.curImageInfo?.uri?.value
            ?: launch.selectedImageList.firstOrNull()?.uri?.value
    }

    /**
     * Drop a PhotoKit frame only if the host is gone, focus moved, or LiveLayers
     * are already showing this path. Do not use [previewGen] — cold switch increments
     * it immediately for the same-path ImageIO raster.
     */
    private fun shouldDropLibraryDerivative(path: String): Boolean {
        if (disposed) return true
        val focus = currentFocusPath()
        if (focus != null && focus != path) return true
        return hasLiveLayers() && previewSourcePath == path
    }

    /**
     * Library is the photo layer only. Never paints without a
     * matching overlay cell for the Library bitmap width. Does not bump [previewGen].
     * Does not write SourcePlaceholder or Watermarked caches.
     * Does not call [IosPreviewRaster.renderWatermarked].
     */
    private suspend fun tryPaintLibraryDerivative(path: String): Boolean {
        if (disposed || path.isBlank()) return false
        if (shouldDropLibraryDerivative(path)) return false
        if (previewImages.peekCached(sourcePreviewKey(path, committedPreviewBucket)) != null) {
            return false
        }
        val assetId = IosAssetIdentityRegistry.get(path) ?: return false
        if (assetId in photoKitResolveFailedIds) return false
        val bitmap = photoKitFastPathForTests?.let { inject ->
            inject(assetId, committedPreviewBucket)
        } ?: run {
            val status = IosPhotoLibraryAccess.requestOnceIfNeeded()
            refreshLibraryReadBanner()
            if (
                status == IosPhotoLibraryAccess.Status.Denied ||
                status == IosPhotoLibraryAccess.Status.Restricted
            ) {
                return false
            }
            val asset = withContext(Dispatchers.Default) { IosPhotoKitImageSource.resolveAsset(assetId) }
            if (asset == null) {
                photoKitResolveFailedIds.add(assetId)
                return false
            }
            IosPhotoKitImageSource.requestBitmap(
                asset = asset,
                targetPx = committedPreviewBucket,
                deadlineMs = PHOTO_KIT_FIRST_PAINT_DEADLINE_MS,
                isWanted = { !shouldDropLibraryDerivative(path) },
            )?.asComposeImageBitmap()
        } ?: return false
        if (shouldDropLibraryDerivative(path)) return false
        val launch = services.session.launchScreenUiStateFlow.value
        val wm0 = launch.waterMark
        val info = launch.selectedImageList.firstOrNull { it.uri.value == path }
            ?: launch.curImageInfo?.takeIf { it.uri.value == path }
        val ox = info?.offsetX ?: 0.5f
        val oy = info?.offsetY ?: 0.5f
        val inMemory = cachedIosOverlayCell(wm0, bitmap.width, ox, oy)
        val (renderWm, overlay) = if (inMemory != null) {
            wm0 to inMemory
        } else {
            val wm = resolveRenderableWaterMark(wm0)
            if (shouldDropLibraryDerivative(path)) return false
            composeOverlayWithIconFallback(
                wm = wm,
                canRecover = { !shouldDropLibraryDerivative(path) },
                compose = { activeWm -> composeIosOverlayCell(activeWm, bitmap.width, ox, oy) },
            )
        }
        if (
            !OverlayPreviewPolicy.canPublishLivePhoto(
                selectedPath = path,
                photoPath = path,
                photoWidth = bitmap.width,
                cellReadyForWidth = overlay.builtForWidth,
            )
        ) {
            return false
        }
        if (shouldDropLibraryDerivative(path)) return false
        libraryDerivativeBitmap = bitmap
        libraryDerivativePath = path
        publishLiveLayers(path, bitmap, overlay)
        if (progressiveImport.importInProgress) markFirstWatermarkedPreview()
        showEditor = true
        previewImages.load(sourceFastPathKey(path)) { bitmap }
        return true
    }

    /**
     * Neighbor WM prefetch: the Sources of the ±2 neighbors of [focusPath], so the next filmstrip
     * fling hits memory. One at a time and never full-strip; a new focus, bucket or photo list
     * replaces it, a slider tick does not. Working-set budgets follow the preview long-edge, so
     * focus+±2 stay resident.
     */
    private fun prefetchNeighborWatermarkedPreviews(focusPath: String) {
        if (disposed || focusPath.isBlank()) return
        neighborWarmJob?.cancel()
        neighborWarmJob = hostScope.launch { warmNeighborWatermarkedPreviews(focusPath) }
    }

    private suspend fun warmNeighborWatermarkedPreviews(focusPath: String) {
        val list = services.session.launchScreenUiStateFlow.value.selectedImageList
        val bucket = committedPreviewBucket
        syncPhotoKitNeighborWindow(focusPath, list, bucket)
        previewImages.warmNeighbors(
            focus = sourcePreviewKey(focusPath, bucket),
            photos = list.map { it.toUiProjection() },
            isStillFocus = {
                !disposed && committedPreviewBucket == bucket && currentFocusPath() == focusPath
            },
        ) { photo ->
            withContext(Dispatchers.Default) {
                IosPreviewRaster.decodeSourcePlaceholder(photo.uri.value, maxEdgePx = bucket)
            }
        }
    }

    /**
     * Daemon-side PhotoKit window for the same focus±2 paths as WM prefetch.
     * Does not [IosPhotoLibraryAccess.requestOnceIfNeeded]. Does not write
     * [previewImages]. Skips NotDetermined / Denied / Restricted.
     */
    private fun syncPhotoKitNeighborWindow(
        focusPath: String,
        list: List<ImageInfo>,
        targetPx: Int,
    ) {
        if (disposed || focusPath.isBlank() || targetPx <= 0) {
            stopPhotoKitNeighborWindow()
            return
        }
        val status = IosPhotoLibraryAccess.status()
        val allowed = status == IosPhotoLibraryAccess.Status.Authorized ||
            status == IosPhotoLibraryAccess.Status.Limited
        val next = if (!allowed) {
            emptySet()
        } else {
            val idx = list.indexOfFirst { it.uri.value == focusPath }
            if (idx < 0) {
                emptySet()
            } else {
                buildSet {
                    for (i in neighborIndices(idx, list.size)) {
                        val id = IosAssetIdentityRegistry.get(list[i].uri.value)
                        if (!id.isNullOrBlank()) add(id)
                    }
                }
            }
        }
        applyPhotoKitNeighborWindow(next, targetPx)
    }

    private fun applyPhotoKitNeighborWindow(next: Set<String>, targetPx: Int) {
        if (next == lastPhotoKitNeighborIds && targetPx == lastPhotoKitNeighborTargetPx) return
        if (targetPx != lastPhotoKitNeighborTargetPx && lastPhotoKitNeighborIds.isNotEmpty()) {
            photoKitNeighborCache.stop(lastPhotoKitNeighborIds, lastPhotoKitNeighborTargetPx)
            lastPhotoKitNeighborIds = emptySet()
        }
        val toStop = lastPhotoKitNeighborIds - next
        val toStart = next - lastPhotoKitNeighborIds
        if (toStop.isNotEmpty()) {
            val stopPx = lastPhotoKitNeighborTargetPx.takeIf { it > 0 } ?: targetPx
            photoKitNeighborCache.stop(toStop, stopPx)
        }
        if (toStart.isNotEmpty()) {
            photoKitNeighborCache.start(toStart, targetPx)
        }
        lastPhotoKitNeighborIds = next
        lastPhotoKitNeighborTargetPx = targetPx
    }

    private fun stopPhotoKitNeighborWindow() {
        photoKitNeighborCache.stopAll()
        lastPhotoKitNeighborIds = emptySet()
        lastPhotoKitNeighborTargetPx = 0
    }

    private suspend fun reexportCurrent() {
        renderPreviewForCurrentSelection(gen = previewGen)
    }

    /**
     * ADR-0050 share without saving: render the batch through the Session's export into the share
     * folder ([IosShareExportRouting]), never Photos, and open one activity sheet with every file
     * when all rendered (a cancel or a failure stays on the export). Also the retry of a share run:
     * the Session redoes the failed and never-done photos only. [requested]: the result's Share
     * started it, so the sheet opens with what rendered even after a part result.
     */
    internal suspend fun runShareWithoutSaving(
        exportingLabel: String,
        errorLabel: String,
        requested: Boolean = false,
    ) {
        if (disposed || isSaving || progressiveImport.importInProgress) return
        val images = services.session.launchScreenUiStateFlow.value.selectedImageList
        if (images.isEmpty()) return
        shareWithoutSaving.beginRun(ExportTarget.ShareCache, images) {
            services.session.resetJobStatus()
        }
        isSaving = true
        sheetExportFinished = false
        sheetExportCancelRequested = false
        sheetPhotosResult = null
        statusLine = exportingLabel
        try {
            // Started on this thread, as an export is: the Session has the run to cancel before the next tap.
            services.exportAndAwait(images)
            sheetExportFinished = true
            isSaving = false
            statusLine = ""
            ensureEditorPreviewAfterExport()
            shareWithoutSaving.finishShareRun(
                images = images,
                state = services.session.exportJobState.value,
                cancelled = sheetExportCancelRequested,
                requested = requested,
            )
        } catch (_: Throwable) {
            // I0: never surface raw Throwable.message in product chrome.
            statusLine = errorLabel
            isSaving = false
            sheetExportFinished = true
            ensureEditorPreviewAfterExport()
        }
    }

    /** The share run's target state, for tests. */
    internal fun shareRunForTests(): Boolean = shareWithoutSaving.shareRun

    /**
     * After export sheet work: if the main canvas lost its watermarked bitmap (joint budget
     * eviction or gen race), re-raster the current selection so the editor is not blank.
     */
    private suspend fun ensureEditorPreviewAfterExport() {
        if (disposed) return
        val needsRebind = !hasLiveLayers()
        if (!needsRebind) return
        previewGen += 1
        val gen = previewGen
        runCatching { renderPreviewForCurrentSelection(gen = gen) }
    }

    /** Fire-and-forget rebind from sheet dismiss (Main scope). */
    private fun rebindEditorPreviewIfBlank(scope: CoroutineScope) {
        if (disposed) return
        if (hasLiveLayers()) return
        scope.launch {
            ensureEditorPreviewAfterExport()
        }
    }

}

// About's rating row opens the App Store (the other About links are AboutLinks).
private const val ABOUT_URL_RATE_IOS = "https://apps.apple.com/app/id6806811093"

/**
 * One decode bucket for the editor pane of a [widthPx] × [heightPx] window, whatever photo it shows:
 * a switch between portrait and landscape decodes nothing again. The pane is the window without the
 * inspector ([inspectorDp], its narrowest width) where the layout has one. Null before the window
 * has a size.
 */
internal fun iosPreviewBucket(
    widthPx: Int,
    heightPx: Int,
    density: Float,
    inspectorDp: Float,
    maxLongEdgePx: Int,
): Int? {
    if (widthPx <= 0 || heightPx <= 0 || density <= 0f) return null
    val inspectorPx = if (editorLayoutClass(widthPx / density, heightPx / density).usesInspector) {
        (inspectorDp * density).toInt()
    } else {
        0
    }
    return PreviewResolutionPolicy.committedMaxEdgePx(widthPx - inspectorPx, heightPx, maxLongEdgePx)
}

/** Phone idle preview long-edge cap (1920). iPad / export stay uncapped here. */
private fun iosPreviewMaxLongEdgePx(): Int =
    if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPhone) {
        PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX
    } else {
        PreviewResolutionPolicy.BUCKET_3840
    }

private const val CUSTOM_STICKER_MAX_EDGE_PX: Int = 1024

private fun iosPhysicalMemoryBytes(): Long =
    NSProcessInfo.processInfo.physicalMemory.toLong()

