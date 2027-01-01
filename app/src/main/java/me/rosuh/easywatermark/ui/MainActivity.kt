package me.rosuh.easywatermark.ui

import me.rosuh.easywatermark.platform.DynamicColorCapability
import org.koin.android.ext.android.inject
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.copy_failed
import me.rosuh.easywatermark.shared.generated.resources.copy_success
import me.rosuh.easywatermark.shared.generated.resources.dialog_cancel_exist_confirm
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import me.rosuh.easywatermark.shared.generated.resources.dialog_exit_body
import me.rosuh.easywatermark.shared.generated.resources.dialog_exit_confirm
import me.rosuh.easywatermark.shared.generated.resources.dialog_exit_title
import me.rosuh.easywatermark.shared.generated.resources.toast_open_image_failed
import me.rosuh.easywatermark.shared.generated.resources.toast_share_failed
import me.rosuh.easywatermark.shared.generated.resources.toast_view_failed
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastKind
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_success_where
import me.rosuh.easywatermark.shared.generated.resources.recovery_mode_closed
import me.rosuh.easywatermark.shared.generated.resources.share
import me.rosuh.easywatermark.shared.generated.resources.store_not_found
import org.jetbrains.compose.resources.stringResource as cmpStringResource
import androidx.core.os.BuildCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import me.rosuh.easywatermark.session.ExportTarget
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.MyApp
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.model.toEditorSelectionUi
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.about.AboutViewModel
import me.rosuh.easywatermark.ui.about.OpenSourceOverlayHost
import me.rosuh.easywatermark.utils.ktx.openLink
import me.rosuh.easywatermark.utils.ktx.toUri
import me.rosuh.easywatermark.utils.ktx.uriFromExportResultData
import me.rosuh.easywatermark.ui.compose.GalleryDialog
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.export.EditorExportAction
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportDestination
import me.rosuh.easywatermark.ui.export.EditorExportPanel
import me.rosuh.easywatermark.ui.export.editorExportItems
import me.rosuh.easywatermark.ui.export.editorExportResultApplies
import me.rosuh.easywatermark.ui.export.hasExportableMark
import org.koin.androidx.viewmodel.ext.android.viewModel

@BuildCompat.PrereleaseSdkCheck

class MainActivity : ComponentActivity() {

    companion object {
        const val TAG = "MainActivity"
    }

    private val viewModel: MainViewModel by viewModel()

    private val aboutViewModel: AboutViewModel by viewModel()

    // Live dynamic-color reads route through the platform capability (Android
    // delegates to the :cmonet module). Replaces the prior direct isDynamicColorAvailable() calls.
    private val dynamicColorCapability: DynamicColorCapability by inject()

    // ACTION_SEND share-in bridge: set from intent, observed in setContent → navigate.
    private var pendingShareUris by mutableStateOf<List<Uri>?>(null)

    private var productContentSet = false

    /** Emulator store-capture: `--es storeSeedScene photo`. Null in production launches. */
    private var storeSeedScene by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
        handleStoreSeedIntent(intent)
    }

    private fun handleStoreSeedIntent(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        val scene = intent?.getStringExtra(StoreCaptureSeed.EXTRA_SCENE) ?: return
        storeSeedScene = scene
        val uris = StoreCaptureSeed.querySeedUris(this)
        if (uris.isNotEmpty()) {
            pendingShareUris = uris
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                listOfNotNull(stream ?: intent.data)
            }
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: emptyList()
            else -> emptyList()
        }
        // Asking the providers what they are is IO: the ViewModel drops the non-images.
        if (uris.isNotEmpty()) {
            pendingShareUris = uris
        }
    }

    // A stable launch resets the crash counter. Ported from the View-era onResume,
    // which became dead once the Compose launcher took over.
    //
    // Delay is intentionally long: the previous 1s window wiped the crash streak as soon as
    // the launch screen appeared, so mid-session crashes (e.g. pick → editor) never reached
    // recoveryMode (needs CRASH_COUNT=2 without a successful stable window in between).
    override fun onResume() {
        super.onResume()
        if (MyApp.recoveryMode) return
        lifecycleScope.launch {
            delay(30_000)
            if (!isFinishing) (application as? MyApp)?.launchSuccess()
        }
    }

    override fun onStop() {
        super.onStop()
        // Not in recovery: it runs without the product's state, also while it closes.
        if (productContentSet) viewModel.flushConfigInBackground()
    }

    override fun onDestroy() {
        StartupTrace.fullyDrawnListener = null
        super.onDestroy()
    }

    private fun crashStackTrace(): String =
        getSharedPreferences(MyApp.SP_NAME, MODE_PRIVATE).getString(MyApp.KEY_STACK_TRACE, "").orEmpty()

    private fun copyCrashInfo(text: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(text, text))
            AndroidToasts.show(this, sharedString(Res.string.copy_success), EwmToastKind.Success)
        } catch (e: Exception) {
            AndroidToasts.show(this, sharedString(Res.string.copy_failed), EwmToastKind.Failure)
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StartupTrace.mark("host_create_start")
        StartupTrace.fullyDrawnListener = { reportFullyDrawn() }
        if (intent?.getBooleanExtra("ewm_preview_probe", false) == true ||
            System.getProperty("ewm.preview.probe") == "true"
        ) {
            me.rosuh.easywatermark.render.PreviewSourceReuseProbe.enabled = true
            me.rosuh.easywatermark.render.PreviewSourceReuseProbe.reset()
            android.util.Log.i("PreviewSourceReuse", "probe enabled")
        }
        handleShareIntent(intent)
        handleStoreSeedIntent(intent)

        // Crash-recovery self-heal: MyApp.recoveryMode is computed in MyApp.onCreate.
        // Port of the legacy MainActivity activity_recovery branch.
        if (MyApp.recoveryMode) {
            setContent {
                // ADR-0042-D4: bars follow the recovery screen like every other screen.
                AppTheme(chromeHost = remember { ActivitySystemBars(this@MainActivity) }) {
                    // The page paints its own `surface` edge to edge and hosts its toasts. Recovery
                    // needs only this Activity and the stored trace, nothing of the product's state
                    // or dependency graph: that may be what crashes (RecoveryIsolationSourceTest).
                    val report = remember { RecoveryReport.build(crashStackTrace()) }
                    RecoveryScreen(
                        crashInfo = report,
                        onCopy = { copyCrashInfo(report) },
                        onSendEmail = {
                            RecoveryReport.sendByEmail(this@MainActivity, report)
                        },
                        onTelegram = { this@MainActivity.openLink("https://t.me/rosuh") },
                        onStore = {
                            this@MainActivity.openLink(
                                Uri.parse("market://details?id=me.rosuh.easywatermark")
                            ) {
                                AndroidToasts.show(
                                    this@MainActivity,
                                    sharedString(Res.string.store_not_found),
                                    EwmToastKind.Failure,
                                )
                            }
                        },
                        onCloseRecovery = {
                            (application as MyApp).launchSuccess()
                            // recreate() tears this content down at once: the note goes to the
                            // platform toast, which outlives the activity.
                            AndroidToasts.detachAll()
                            AndroidToasts.show(
                                this@MainActivity,
                                sharedString(Res.string.recovery_mode_closed),
                            )
                            recreate()
                        },
                        toasts = rememberAndroidToastHost(),
                    )
                }
            }
            return
        }

        StartupTrace.mark("host_set_content")
        productContentSet = true
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            // I3: feed MotionPolicy from OS animator scale / reduce-motion flags; read again on every
            // return, since the setting is changed outside the app.
            var motionPolicy by remember {
                mutableStateOf(me.rosuh.easywatermark.platform.platformMotionPolicy())
            }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                motionPolicy = me.rosuh.easywatermark.platform.platformMotionPolicy()
            }

            var appendPickedImages by rememberSaveable { mutableStateOf(false) }
            val imageFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                viewModel.updateImageList(uris, append = appendPickedImages)
                appendPickedImages = false
            }
            CompositionLocalProvider(
                LocalBrowseImageFiles provides { append: Boolean ->
                    appendPickedImages = append
                    if (!append) viewModel.warmPreviewText()
                    imageFiles.launch(arrayOf("image/*"))
                },
                compositionLocalOf<WindowSizeClass> { error("SizeClass not present") } provides calculateWindowSizeClass(
                    this
                ),
                // ADR-0044-D10: the window's haptics (guide 05 table), read by kit and editor.
                me.rosuh.easywatermark.ui.haptics.LocalEwmHaptics provides androidx.compose.ui.platform.LocalView.current.let { view ->
                    remember(view) { me.rosuh.easywatermark.platform.AndroidEwmHaptics(view) }
                },
            ) {
                // Wallpaper accent = system available ∧ follow-wallpaper pref (reactive).
                var wallpaperDynamicOn by remember {
                    mutableStateOf(dynamicColorCapability.isAvailable())
                }
                // ADR-0042-D4: transparent edge-to-edge bars whose icons follow the screen on
                // top (each screen reports through EwmScreenTheme), not the root theme.
                AppTheme(
                    dynamicColor = wallpaperDynamicOn,
                    chromeHost = remember { ActivitySystemBars(this@MainActivity) },
                ) {
                    me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy(motionPolicy) {
                    // Shared Launch/Editor/About apply [Modifier.safeDrawingPadding] themselves
                    // (CMP-safe immersive). Scaffold must not double-apply safeDrawing insets.
                    Scaffold(
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    ) { _ ->
                        Surface(
                            modifier = Modifier
                                .fillMaxSize()
                        ) {
                            // E0: Session owns product route (Launch/Editor/About). Activity only
                            // owns presentation/system edges (picker, gallery dialog, export, links).
                            var showGalleryDialog by remember { mutableStateOf(false) }
                            var showOpenSource by remember { mutableStateOf(false) }
                            var showSaveSheet by remember { mutableStateOf(false) }
                            var storeOpenTemplates by remember { mutableIntStateOf(0) }
                            val storeChrome = storeSeedScene?.let { StoreCaptureSeed.chromeFor(it) }

                            // Same-session share-in: enter Editor with grant URIs directly (no staging).
                            LaunchedEffect(pendingShareUris) {
                                pendingShareUris?.let { uris ->
                                    viewModel.enterEditorFromShareUris(uris)
                                    pendingShareUris = null
                                }
                            }
                            LaunchedEffect(storeSeedScene) {
                                val scene = storeSeedScene ?: return@LaunchedEffect
                                if (pendingShareUris != null) return@LaunchedEffect
                                repeat(20) {
                                    val uris = StoreCaptureSeed.querySeedUris(this@MainActivity)
                                    if (uris.isNotEmpty()) {
                                        pendingShareUris = uris
                                        return@LaunchedEffect
                                    }
                                    delay(300)
                                }
                                Log.w(TAG, "store-seed $scene: no ewm_store_* images in MediaStore")
                            }
                            val userPreferences by viewModel.userPreferences.collectAsStateWithLifecycle()
                            // P1: do not drive the whole product shell off a single fat Session collect.
                            // Route / editor display / gallery list / export progress are separate collectors.
                            // Remembered: a new flow per recomposition would restart its collector.
                            val productRoute by remember(viewModel) {
                                viewModel.launchScreenUiStateFlow
                                    .map { ProductShellNav.routeFromLaunchUi(it.uiState) }
                            }
                                .collectAsStateWithLifecycle(
                                    initialValue = ProductShellNav.routeFromLaunchUi(
                                        viewModel.launchScreenUiStateFlow.value.uiState,
                                    ),
                                )
                            // Leaving the editor by any path closes its export: the next batch opens without it.
                            LaunchedEffect(productRoute) {
                                if (productRoute == ProductShellNav.Route.Launch) showSaveSheet = false
                            }
                            val aboutReturn by remember(viewModel) {
                                viewModel.launchScreenUiStateFlow
                                    .map { ProductShellNav.routeFromLaunchUi(it.aboutReturnUiState) }
                            }
                                .collectAsStateWithLifecycle(
                                    initialValue = ProductShellNav.routeFromLaunchUi(
                                        viewModel.launchScreenUiStateFlow.value.aboutReturnUiState,
                                    ),
                                )
                            val editorWaterMark by remember(viewModel) {
                                viewModel.launchScreenUiStateFlow.map { it.waterMark }
                            }
                                .collectAsStateWithLifecycle(
                                    initialValue = viewModel.launchScreenUiStateFlow.value.waterMark,
                                )
                            val stickers by viewModel.stickers.collectAsStateWithLifecycle()
                            // P0: immutable projection for filmstrip/preview (drops jobState/result vars).
                            val editorSelection by remember(viewModel) {
                                viewModel.launchScreenUiStateFlow
                                    // A slider tick changes neither list nor focus.
                                    .distinctUntilChanged { old, new ->
                                        old.selectedImageList === new.selectedImageList &&
                                            old.curImageInfo === new.curImageInfo
                                    }
                                    .map { it.selectedImageList.toEditorSelectionUi(it.curImageInfo) }
                            }
                                .collectAsStateWithLifecycle(
                                    initialValue = viewModel.launchScreenUiStateFlow.value
                                        .let { it.selectedImageList.toEditorSelectionUi(it.curImageInfo) },
                                )
                            LaunchedEffect(storeSeedScene, editorSelection.images.size) {
                                val scene = storeSeedScene ?: return@LaunchedEffect
                                val images = editorSelection.images
                                if (images.size < 2) return@LaunchedEffect
                                val idx = StoreCaptureSeed.imageIndexFor(scene).coerceIn(images.indices)
                                viewModel.selectImage(images[idx].uri)
                                if (scene == "export") {
                                    delay(500)
                                    showSaveSheet = true
                                }
                                if (scene == "templates") {
                                    delay(400)
                                    storeOpenTemplates += 1
                                }
                            }
                            val context = LocalContext.current
                            // Toast page: the window's one toast host (see EwmToastHost below).
                            val toasts = rememberAndroidToastHost()
                            // P2: templates collected only while the template sheet is open.
                            var templateSheetOpen by remember { mutableStateOf(false) }
                            val templates by produceState(
                                initialValue = emptyList(),
                                templateSheetOpen,
                                viewModel,
                            ) {
                                if (!templateSheetOpen) {
                                    value = emptyList()
                                } else {
                                    viewModel.templateListFlow.collect { value = it }
                                }
                            }

                            val doExport: () -> Unit = {
                                // Export always reads live Session list (mutable jobState/result).
                                val batch = viewModel.launchScreenUiStateFlow.value.selectedImageList
                                viewModel.saveImage(context.contentResolver, batch)
                            }

                            // Export port returns MediaRef; convert at the Android Intent edge.
                            fun currentOutputUris(): List<Uri> =
                                viewModel.launchScreenUiStateFlow.value.selectedImageList.mapNotNull { image ->
                                    if (image.jobState is me.rosuh.easywatermark.data.model.JobState.Success) {
                                        uriFromExportResultData(image.result?.data)
                                    } else null
                                }
                            // Gallery outputs after an export, or the share cache's after share
                            // without saving (ADR-0050): the batch's results either way.
                            val shareExports: () -> Unit = {
                                // The system share sheet, not the "Just once / Always" resolver.
                                val intent = ShareIntents.chooser(currentOutputUris())
                                if (intent != null) {
                                    try {
                                        context.startActivity(intent)
                                    } catch (e: ActivityNotFoundException) {
                                        Log.w(TAG, "no app to share to", e)
                                        AndroidToasts.show(
                                            context,
                                            sharedString(Res.string.toast_share_failed),
                                            EwmToastKind.Failure,
                                        )
                                    } catch (e: SecurityException) {
                                        Log.w(TAG, "share failed", e)
                                        AndroidToasts.show(
                                            context,
                                            sharedString(Res.string.toast_share_failed),
                                            EwmToastKind.Failure,
                                        )
                                    }
                                }
                            }
                            val openFirstExport: () -> Unit = {
                                currentOutputUris().firstOrNull()?.let { outputUri ->
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(outputUri, "image/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    try {
                                        context.startActivity(intent)
                                    } catch (e: ActivityNotFoundException) {
                                        Log.w(TAG, "no viewer for the export", e)
                                        AndroidToasts.show(
                                            context,
                                            sharedString(Res.string.toast_view_failed),
                                            EwmToastKind.Failure,
                                        )
                                    }
                                }
                            }

                            val currentDoExport by rememberUpdatedState(doExport)
                            val permissionLauncher = rememberLauncherForActivityResult(
                                ActivityResultContracts.RequestPermission()
                            ) { permissions ->
                                if (permissions) {
                                    currentDoExport()
                                }
                            }
                            // The editor draws the export itself (phone Sheet, inspector page) from this.
                            // Changes twice per export: the editor does not recompose on every photo.
                            val exportRunning by remember(viewModel) {
                                viewModel.saveExportUiState.map { it.isSaving }.distinctUntilChanged()
                            }.collectAsStateWithLifecycle(viewModel.saveExportUiState.value.isSaving)
                            // Photos still being added: an export now would miss them.
                            val pickerImporting by viewModel.pickerImporting.collectAsStateWithLifecycle()
                            val startExport: () -> Unit = {
                                if (!viewModel.pickerImporting.value &&
                                    viewModel.launchScreenUiStateFlow.value.selectedImageList.isNotEmpty()
                                ) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        doExport()
                                    } else {
                                        permissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    }
                                }
                            }
                            // ADR-0050 share without saving: same render into app-private cache; no
                            // storage permission on any API level.
                            val startShareWithoutSaving: () -> Unit = {
                                if (!viewModel.pickerImporting.value) {
                                    val batch = viewModel.launchScreenUiStateFlow.value.selectedImageList
                                    if (batch.isNotEmpty()) {
                                        viewModel.shareWithoutSaving(batch)
                                    }
                                }
                            }
                            // A share run that rendered every photo opens the share sheet itself, once,
                            // and only while the app is in front (else on return).
                            val currentShareExports by rememberUpdatedState(shareExports)
                            val lifecycleOwner = LocalLifecycleOwner.current
                            LaunchedEffect(viewModel, lifecycleOwner) {
                                lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                                    viewModel.saveExportUiState.collect { state ->
                                        if (viewModel.takeShareSheetOpen(state)) currentShareExports()
                                    }
                                }
                            }
                            val exportBinding = EditorExportBinding(
                                open = showSaveSheet,
                                running = exportRunning,
                                onDismiss = {
                                    if (!viewModel.saveExportUiState.value.isSaving) showSaveSheet = false
                                },
                                onCancel = { viewModel.cancelExport() },
                            ) {
                                // P1: export job ticks recompose the export alone, not the editor.
                                val job by viewModel.saveExportUiState.collectAsStateWithLifecycle()
                                val exportRun by viewModel.exportRun.collectAsStateWithLifecycle()
                                // Collected: beside an open export page the stage still moves the mark.
                                val launchState by viewModel.launchScreenUiStateFlow.collectAsStateWithLifecycle()
                                val images = launchState.selectedImageList
                                val recovery = me.rosuh.easywatermark.ui.save.ExportRecoveryUi.fromJobState(job, images.size)
                                val hasOutputs = currentOutputUris().isNotEmpty()
                                val lastTarget by viewModel.lastExportTarget.collectAsStateWithLifecycle()
                                val shareRun = lastTarget == ExportTarget.ShareCache
                                EditorExportPanel(
                                    recovery = recovery,
                                    items = editorExportItems(
                                        images,
                                        running = job.isSaving,
                                        finished = job.isFinished,
                                        parallel = true,
                                    ),
                                    format = userPreferences.outputFormat,
                                    quality = userPreferences.compressLevel,
                                    destination = EditorExportDestination.Album,
                                    onFormatChange = { viewModel.updateOutputFormat(it) },
                                    onQualityChange = { viewModel.updateOutputQuality(it) },
                                    onExport = startExport,
                                    onCancel = { viewModel.cancelExport() },
                                    onRetryFailed = if (shareRun) startShareWithoutSaving else startExport,
                                    share = EditorExportAction(recovery.canShare && hasOutputs, shareExports),
                                    view = EditorExportAction(job.isFinished && hasOutputs, openFirstExport),
                                    startEnabled = !pickerImporting,
                                    resultApplies = editorExportResultApplies(exportRun, launchState.waterMark, images),
                                    hasMark = editorWaterMark.hasExportableMark(),
                                    shareWithoutSaving = EditorExportAction(true, startShareWithoutSaving),
                                    shareOnly = shareRun,
                                    saveCopy = EditorExportAction(job.isFinished && !job.isSaving && hasOutputs, startExport),
                                )
                            }
                            val pickMultipleMedia =
                                rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
                                    val append = appendPickedImages
                                    appendPickedImages = false
                                    if (uris.isNotEmpty()) {
                                        Log.i(
                                            TAG,
                                            "PhotoPicker Number of items selected: ${uris.size}"
                                        )
                                        // System picker → Session EnterEditor (productRoute from Session).
                                        viewModel.process(Action.SystemPickerImageSelected(uris, append))
                                        showGalleryDialog = false
                                    } else {
                                        Log.i(TAG, "PhotoPicker No media selected")
                                    }
                                }

                            // Gallery-mode path only: open dialog when full or partial media access.
                            val galleryPermissionLauncher =
                                rememberLauncherForActivityResult(
                                    ActivityResultContracts.RequestMultiplePermissions(),
                                ) { results ->
                                    if (hasReadableMediaAccess(this@MainActivity, results)) {
                                        showGalleryDialog = true
                                    } else {
                                        appendPickedImages = false
                                        Log.i(TAG, "Media permission denied (full and partial)")
                                    }
                                }

                            val openSystemPhotoPicker: () -> Unit = {
                                pickMultipleMedia.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    ),
                                )
                            }
                            val openInAppGallery: () -> Unit = {
                                if (hasReadableMediaAccess(this@MainActivity)) {
                                    showGalleryDialog = true
                                } else {
                                    galleryPermissionLauncher.launch(mediaPermissionRequestKeys())
                                }
                            }
                            val onPickImages: (Boolean) -> Unit = { append ->
                                appendPickedImages = append
                                // Adding to an open editor: its preview has loaded all of it.
                                if (!append) viewModel.warmPreviewText()
                                if (userPreferences.preferInAppGallery) {
                                    openInAppGallery()
                                } else {
                                    openSystemPhotoPicker()
                                }
                            }

                            // v2.10.0 parity: leaving the editor asks to discard changes first
                            // (non-cancelable; Confirm = reset session + back to Launch).
                            var showEditorExitConfirm by remember { mutableStateOf(false) }

                            // System back: OpenSource → About → prior route; Editor → discard confirm.
                            BackHandler(enabled = showOpenSource) { showOpenSource = false }
                            BackHandler(enabled = !showOpenSource && productRoute == ProductShellNav.Route.About) {
                                viewModel.onBackPressed()
                            }
                            BackHandler(enabled = !showOpenSource && productRoute == ProductShellNav.Route.Editor) {
                                showEditorExitConfirm = true
                            }
                            BackHandler(enabled = showGalleryDialog) {
                                appendPickedImages = false
                                showGalleryDialog = false
                                viewModel.process(Action.DialogDismiss(false))
                            }

                            // Dialog page: opened inside the editor, so always the dark set
                            // (ADR-0042-D3); composed through its exit only. The scrim does
                            // not close it; system back is Cancel.
                            if (rememberEwmLayerComposed(showEditorExitConfirm)) {
                                EwmScreenTheme(EwmColorMode.Dark) {
                                    EwmDialog(
                                        visible = showEditorExitConfirm,
                                        onDismissRequest = { showEditorExitConfirm = false },
                                        title = cmpStringResource(Res.string.dialog_exit_title),
                                        text = cmpStringResource(Res.string.dialog_exit_body),
                                        confirmText = cmpStringResource(Res.string.dialog_exit_confirm),
                                        onConfirm = {
                                            showEditorExitConfirm = false
                                            viewModel.resetJobStatus()
                                            viewModel.onBackPressed()
                                        },
                                        dismissText = cmpStringResource(
                                            Res.string.dialog_cancel_exist_confirm,
                                        ),
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    // The editor pads for the keyboard itself, inside the box it sizes the
                                    // window by (AndroidEditorScreen): the keyboard never changes its layout class.
                                    .then(if (productRoute == ProductShellNav.Route.Editor) Modifier else Modifier.imePadding()),
                            ) {
                                ProductShellHost(
                                    route = productRoute,
                                    aboutReturn = aboutReturn,
                                    playProcessFirstReveal = false,
                                    openSourceOpen = showOpenSource,
                                ) { route ->
                                    when (route) {
                                        ProductShellNav.Route.Launch -> {
                                            // Shared Common LaunchScreen owns product layout/logo.
                                            // Keep animation flag local: stop logo before opening picker.
                                            var startLogoAnimation by remember { mutableStateOf(true) }
                                            // ADR-0045: the saved watermark (null until DataStore has
                                            // answered) is the backdrop; fonts and stickers resolve
                                            // as the editor preview resolves them.
                                            val savedWatermark by aboutViewModel.waterMark.collectAsStateWithLifecycle()
                                            LaunchScreen(
                                                watermark = savedWatermark,
                                                markAccess = rememberAndroidLaunchMarkAccess(),
                                                // The in-app gallery covers this composed Launch.
                                                obscured = showGalleryDialog,
                                                startLogoAnimation = startLogoAnimation,
                                                onPickImage = {
                                                    startLogoAnimation = false
                                                    onPickImages(false)
                                                },
                                                onGoAbout = {
                                                    viewModel.openAbout(
                                                        me.rosuh.easywatermark.ui.LaunchScreenUiState.Launch,
                                                    )
                                                },
                                            )
                                        }
                                        ProductShellNav.Route.Editor -> {
                                            AndroidEditorScreen(
                                                forcedBottomTab = storeChrome?.tab ?: 0,
                                                forcedOptionIndex = storeChrome?.option ?: 0,
                                                openTemplateSheetRequest = storeOpenTemplates,
                                                imageList = editorSelection.images,
                                                waterMark = editorWaterMark,
                                                selectedImage = editorSelection.selected,
                                                onUpdateUriFailed = { se ->
                                                    Log.w(TAG, "cannot open image", se)
                                                    AndroidToasts.show(
                                                        context,
                                                        sharedString(Res.string.toast_open_image_failed),
                                                        EwmToastKind.Failure,
                                                    )
                                                },
                                                onBack = {
                                                    showEditorExitConfirm = true
                                                },
                                                onOffsetChanged = { info ->
                                                    viewModel.updateOffset(info)
                                                },
                                                onWaterMrkChange = { change ->
                                                    viewModel.applyConfig(change)
                                                },
                                                onIconPicked = viewModel::importWatermarkIcon,
                                                onApplyBuiltInPng = viewModel::applyBuiltInPng,
                                                stickers = stickers,
                                                onApplySticker = viewModel::applySticker,
                                                onDeleteSticker = viewModel::deleteSticker,
                                                onDeleteStickers = viewModel::deleteStickers,
                                                onReloadStickers = viewModel::reloadStickers,
                                                onClearWatermark = viewModel::clearLiveIcon,
                                                onImageSelected = { ui ->
                                                    viewModel.process(
                                                        Action.EditorImageSelected(ui.toImageInfo()),
                                                    )
                                                },
                                                onGoAboutScreen = {
                                                    viewModel.openAbout(
                                                        me.rosuh.easywatermark.ui.LaunchScreenUiState.Editor,
                                                    )
                                                },
                                                onAddMoreImages = { onPickImages(true) },
                                                onShowSaveDialog = {
                                                    // A finished result belongs to the visit that ran it:
                                                    // the watermark may have moved since.
                                                    if (!viewModel.saveExportUiState.value.isSaving) {
                                                        viewModel.resetJobStatus()
                                                    }
                                                    showSaveSheet = true
                                                },
                                                export = exportBinding,
                                                templates = templates,
                                                onUseTemplate = { template ->
                                                    template.content?.let { viewModel.updateText(it) }
                                                },
                                                onAddTemplate = { content ->
                                                    viewModel.addTemplate(content)
                                                },
                                                onUpdateTemplate = { template ->
                                                    viewModel.updateTemplate(template)
                                                },
                                                onDeleteTemplate = { template ->
                                                    viewModel.deleteTemplate(template)
                                                },
                                                onTemplateSheetVisibilityChange = { open ->
                                                    templateSheetOpen = open
                                                },
                                            )
                                        }
                                        ProductShellNav.Route.About -> {
                                            val wm by aboutViewModel.waterMark.collectAsStateWithLifecycle()
                                            // Follow wallpaper is the preference bit (not isAvailable).
                                            var followWallpaper by remember {
                                                mutableStateOf(dynamicColorCapability.isFollowWallpaper())
                                            }
                                            AboutScreen(
                                                version = BuildConfig.VERSION_NAME,
                                                rateUrl = ABOUT_URL_MARKET,
                                                showBounds = wm?.enableBounds ?: false,
                                                // The row shows only where the system offers dynamic colour.
                                                followWallpaper = followWallpaper.takeIf {
                                                    dynamicColorCapability.isSystemSupported()
                                                },
                                                preferInAppGallery = userPreferences.preferInAppGallery,
                                                onBack = { viewModel.onBackPressed() },
                                                onOpenLink = { url ->
                                                    this@MainActivity.openLink(url)
                                                },
                                                onOpenSource = { showOpenSource = true },
                                                onToggleBounds = { aboutViewModel.toggleBounds(it) },
                                                onToggleFollowWallpaper = { enabled ->
                                                    aboutViewModel.toggleFollowWallpaper(enabled)
                                                    followWallpaper = enabled
                                                    wallpaperDynamicOn = dynamicColorCapability.isAvailable()
                                                },
                                                onTogglePreferInAppGallery = { enabled ->
                                                    viewModel.setPreferInAppGallery(enabled)
                                                },
                                            )
                                        }
                                    }
                                }

                                OpenSourceOverlayHost(
                                    visible = showOpenSource,
                                    onBack = { showOpenSource = false },
                                    onOpenLink = { url ->
                                        this@MainActivity.openLink(url)
                                    },
                                )

                                // Toast page: one host per window, `space-16` above the system
                                // bars, in the colours of the screen on top.
                                EwmTopScreenColors {
                                    EwmToastHost(
                                        toasts,
                                        Modifier
                                            .align(Alignment.BottomCenter)
                                            .windowInsetsPadding(WindowInsets.safeDrawing)
                                            .padding(bottom = EwmTheme.space.space16),
                                    )
                                }
                            }

                            if (showGalleryDialog) {
                                // P1/P3: gallery images collected only while dialog is open.
                                val galleryImages by viewModel.launchScreenUiStateFlow
                                    .map { it.imageList }
                                    .collectAsStateWithLifecycle(
                                        initialValue = viewModel.launchScreenUiStateFlow.value.imageList,
                                    )
                                // GalleryLoaded moves the session to GalleryDialog: until then the
                                // MediaStore query has not answered (loading, not "no photos").
                                val galleryLoaded by viewModel.launchScreenUiStateFlow
                                    .map { it.uiState == LaunchScreenUiState.GalleryDialog }
                                    .collectAsStateWithLifecycle(
                                        initialValue = viewModel.launchScreenUiStateFlow.value.uiState ==
                                            LaunchScreenUiState.GalleryDialog,
                                    )
                                Dialog(
                                    onDismissRequest = {
                                        appendPickedImages = false
                                        showGalleryDialog = false
                                        viewModel.process(Action.DialogDismiss(false))
                                    },
                                    // A full page: the window runs under both system bars and the
                                    // page pads itself by the insets (GalleryDialog styles the bars).
                                    properties = DialogProperties(
                                        usePlatformDefaultWidth = false,
                                        decorFitsSystemWindows = false,
                                    ),
                                ) {
                                    // Selection is local in the dialog (no per-tap list rebuild).
                                    // Commit once on Done via selectGallery.
                                    GalleryDialog(
                                        // Dark from Launch and from the editor's Add images alike,
                                        // like every product screen (ADR-0042-D3 as amended).
                                        colorMode = EwmColorMode.Dark,
                                        loading = !galleryLoaded,
                                        images = galleryImages,
                                        onLoadImages = {
                                            viewModel.process(
                                                Action.LoadImages(context.contentResolver)
                                            )
                                        },
                                        onDismiss = { selectedImages ->
                                            if (showGalleryDialog) {
                                                val append = appendPickedImages
                                                appendPickedImages = false
                                                showGalleryDialog = false
                                                if (selectedImages.isNotEmpty()) {
                                                    viewModel.selectGallery(selectedImages, append)
                                                } else {
                                                    viewModel.process(Action.DialogDismiss(false))
                                                }
                                            }
                                        },
                                        onPickImageViaSystem = {
                                            showGalleryDialog = false
                                            openSystemPhotoPicker()
                                        },
                                    )
                                }
                            }
                        }
                    }
                    } // ProvideMotionPolicy
                } // AppTheme
            } // CompositionLocalProvider WindowSizeClass
        } // setContent
    }
}

/** Permissions to request when opening the in-app gallery (not Photo Picker). */
private fun mediaPermissionRequestKeys(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/**
 * True when the app can list MediaStore images: full library grant, Android 14+ partial
 * (user-selected), or legacy external storage.
 */
private fun hasReadableMediaAccess(
    context: Context,
    grantResults: Map<String, Boolean>? = null,
): Boolean {
    fun granted(permission: String): Boolean {
        grantResults?.get(permission)?.let { return it }
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            granted(Manifest.permission.READ_MEDIA_IMAGES) -> true
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> true
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
            granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> true
        else -> false
    }
}

// About's rating row hands over to the store app (the other About links are AboutLinks).
private const val ABOUT_URL_MARKET = "market://details?id=me.rosuh.easywatermark"
