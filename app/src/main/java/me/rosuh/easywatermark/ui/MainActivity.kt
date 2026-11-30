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
import me.rosuh.easywatermark.utils.FileUtils
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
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
import me.rosuh.easywatermark.shared.generated.resources.dialog_export_to_gallery
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cd_done
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_cd_progress
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_failed
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_partial
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_done_success
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_progress
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_exporting
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_destination_album
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_filename_policy_android
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_export_counts
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_success_where
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_generic
import me.rosuh.easywatermark.shared.generated.resources.dialog_save_error_cancelled
import me.rosuh.easywatermark.shared.generated.resources.recovery_mode_closed
import me.rosuh.easywatermark.shared.generated.resources.share
import me.rosuh.easywatermark.shared.generated.resources.store_not_found
import org.jetbrains.compose.resources.stringResource as cmpStringResource
import androidx.core.os.BuildCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.rosuh.easywatermark.MyApp
import androidx.compose.runtime.Composable
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.model.toEditorSelectionUi
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.usesLargeScreenDialog
import me.rosuh.easywatermark.ui.about.AboutViewModel
import me.rosuh.easywatermark.ui.about.OpenSourceOverlayHost
import me.rosuh.easywatermark.utils.ktx.openLink
import me.rosuh.easywatermark.utils.ktx.toUri
import me.rosuh.easywatermark.utils.ktx.uriFromExportResultData
import androidx.compose.ui.layout.ContentScale
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.ui.compose.GalleryDialog
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.image.ProductAsyncImage
import me.rosuh.easywatermark.ui.image.ProductThumb
import me.rosuh.easywatermark.ui.save.SaveExportSheetShell
import me.rosuh.easywatermark.ui.export.EditorExportAction
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportDestination
import me.rosuh.easywatermark.ui.export.EditorExportPanel
import me.rosuh.easywatermark.ui.export.editorExportItems
import org.koin.androidx.viewmodel.ext.android.viewModel

@BuildCompat.PrereleaseSdkCheck

class MainActivity : ComponentActivity() {

    companion object {
        const val TAG = "MainActivity"
    }

    private val viewModel: MainViewModel by viewModel()

    private val aboutViewModel: AboutViewModel by viewModel()

    // (ADR-0007): live dynamic-color reads route through the platform capability (Android
    // delegates to the :cmonet module). Replaces the prior direct isDynamicColorAvailable() calls.
    private val dynamicColorCapability: DynamicColorCapability by inject()

    // ACTION_SEND share-in bridge (ADR-0016): set from intent, observed in setContent → navigate.
    private var pendingShareUris by mutableStateOf<List<Uri>?>(null)

    /** Emulator store-capture: `--es storeSeedScene photo`. Null in production launches. */
    private var storeSeedScene by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
        handleStoreSeedIntent(intent)
        applyLegacyEditorSwitch(intent)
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

    /**
     * UI refresh phase 4 debug switch (EditorShellSwitch, removed in phase 7): `--ez ewm_legacy_editor
     * true|false` forces the old editor (phone and inspector) and is remembered until changed, so agent scripts that
     * plainly reopen the app keep it. Store capture runs on the new phone editor (its tab and sheet
     * hooks map onto the dock in `EditorScreen`).
     */
    private fun applyLegacyEditorSwitch(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        val prefs = getSharedPreferences("ewm_debug_switches", MODE_PRIVATE)
        if (intent?.hasExtra("ewm_legacy_editor") == true) {
            prefs.edit().putBoolean("legacy_editor", intent.getBooleanExtra("ewm_legacy_editor", false)).apply()
        }
        me.rosuh.easywatermark.ui.editor.EditorShellSwitch.forceLegacyEditor =
            prefs.getBoolean("legacy_editor", false)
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
        // Validate every shared uri, not just the first — a multi-share may mix in non-images.
        val images = uris.filter { FileUtils.isImage(contentResolver, it) }
        if (images.isNotEmpty()) {
            pendingShareUris = images
        }
    }

    // A stable launch resets the crash counter. Ported from the View-era onResume,
    // which became dead once the Compose launcher took over (ADR-0016).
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
        applyLegacyEditorSwitch(intent)

        // Crash-recovery self-heal: MyApp.recoveryMode is computed in MyApp.onCreate.
        // Port of the legacy MainActivity activity_recovery branch (ADR-0016).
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
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            // I3: feed MotionPolicy from OS animator scale / reduce-motion flags.
            val motionPolicy = remember {
                me.rosuh.easywatermark.platform.platformMotionPolicy()
            }

            CompositionLocalProvider(
                compositionLocalOf<WindowSizeClass> { error("SizeClass not present") } provides calculateWindowSizeClass(
                    this
                ),
                // ADR-0044-D10: the window's haptics (guide 05 table), read by kit and editor.
                me.rosuh.easywatermark.ui.haptics.LocalEwmHaptics provides androidx.compose.ui.platform.LocalView.current.let { view ->
                    remember(view) { me.rosuh.easywatermark.platform.AndroidEwmHaptics(view) }
                },
            ) {
                // ADR-0027: wallpaper accent = system available ∧ follow-wallpaper pref (reactive).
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
                            var appendPickedImages by rememberSaveable { mutableStateOf(false) }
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
                            val productRoute by viewModel.launchScreenUiStateFlow
                                .map { ProductShellNav.routeFromLaunchUi(it.uiState) }
                                .collectAsStateWithLifecycle(
                                    initialValue = ProductShellNav.routeFromLaunchUi(
                                        viewModel.launchScreenUiStateFlow.value.uiState,
                                    ),
                                )
                            // Leaving the editor by any path closes its export: the next batch opens without it.
                            LaunchedEffect(productRoute) {
                                if (productRoute == ProductShellNav.Route.Launch) showSaveSheet = false
                            }
                            val aboutReturn by viewModel.launchScreenUiStateFlow
                                .map { ProductShellNav.routeFromLaunchUi(it.aboutReturnUiState) }
                                .collectAsStateWithLifecycle(
                                    initialValue = ProductShellNav.routeFromLaunchUi(
                                        viewModel.launchScreenUiStateFlow.value.aboutReturnUiState,
                                    ),
                                )
                            val editorWaterMark by viewModel.launchScreenUiStateFlow
                                .map { it.waterMark }
                                .collectAsStateWithLifecycle(
                                    initialValue = viewModel.launchScreenUiStateFlow.value.waterMark,
                                )
                            val stickers by viewModel.stickers.collectAsStateWithLifecycle()
                            // P0: immutable projection for filmstrip/preview (drops jobState/result vars).
                            val editorSelection by viewModel.launchScreenUiStateFlow
                                .map { st ->
                                    st.selectedImageList.toEditorSelectionUi(st.curImageInfo)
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

                            // The photos the last export ran on: its result shows for that batch only.
                            var exportRanOn by remember { mutableStateOf<List<me.rosuh.easywatermark.data.model.MediaRef>?>(null) }
                            val doExport: () -> Unit = {
                                // Export always reads live Session list (mutable jobState/result).
                                val batch = viewModel.launchScreenUiStateFlow.value.selectedImageList
                                exportRanOn = batch.map { it.uri }
                                viewModel.saveImage(context.contentResolver, batch)
                            }

                            // Export port returns MediaRef; convert at the Android Intent edge.
                            fun currentOutputUris(): List<Uri> =
                                viewModel.launchScreenUiStateFlow.value.selectedImageList.mapNotNull { image ->
                                    if (image.jobState is me.rosuh.easywatermark.data.model.JobState.Success) {
                                        uriFromExportResultData(image.result?.data)
                                    } else null
                                }
                            val shareExports: () -> Unit = {
                                val outputUris = currentOutputUris()
                                if (outputUris.isNotEmpty()) {
                                    val intent = Intent().apply {
                                        type = "image/*"
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        if (outputUris.size == 1) {
                                            action = Intent.ACTION_SEND
                                            putExtra(Intent.EXTRA_STREAM, outputUris.single())
                                        } else {
                                            action = Intent.ACTION_SEND_MULTIPLE
                                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(outputUris))
                                        }
                                    }
                                    try {
                                        context.startActivity(intent)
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
                            // UI refresh phase 6: the new editors draw the export themselves (phone Sheet,
                            // inspector page) from this; the legacy editor keeps the old sheet below.
                            val legacyExport = me.rosuh.easywatermark.ui.editor.EditorShellSwitch.forceLegacyEditor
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
                            val exportBinding = EditorExportBinding(
                                open = showSaveSheet && !legacyExport,
                                running = exportRunning,
                                onDismiss = {
                                    if (!viewModel.saveExportUiState.value.isSaving) showSaveSheet = false
                                },
                                onCancel = { viewModel.cancelExport() },
                            ) {
                                // P1: export job ticks recompose the export alone, not the editor.
                                val job by viewModel.saveExportUiState.collectAsStateWithLifecycle()
                                val images = viewModel.launchScreenUiStateFlow.value.selectedImageList
                                val recovery = me.rosuh.easywatermark.ui.save.ExportRecoveryUi.fromJobState(job, images.size)
                                val hasOutputs = currentOutputUris().isNotEmpty()
                                EditorExportPanel(
                                    recovery = recovery,
                                    items = editorExportItems(images, running = job.isSaving, finished = job.isFinished),
                                    format = userPreferences.outputFormat,
                                    quality = userPreferences.compressLevel,
                                    destination = EditorExportDestination.Album,
                                    onFormatChange = { viewModel.updateOutputFormat(it) },
                                    onQualityChange = { viewModel.updateOutputQuality(it) },
                                    onExport = startExport,
                                    onCancel = { viewModel.cancelExport() },
                                    onRetryFailed = startExport,
                                    share = EditorExportAction(recovery.canShare && hasOutputs, shareExports),
                                    view = EditorExportAction(job.isFinished && hasOutputs, openFirstExport),
                                    startEnabled = !pickerImporting,
                                    ranOn = exportRanOn,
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
                                                // ADR-0027-A3: the row shows only where the system offers dynamic colour.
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
                                // ADR-0042-D3 (lead's ruling): follows the system when opened from
                                // Launch, dark when opened from the editor (Add images appends).
                                val galleryColorMode = remember {
                                    if (appendPickedImages) EwmColorMode.Dark else EwmColorMode.FollowSystem
                                }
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
                                        colorMode = galleryColorMode,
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

                            if (showSaveSheet && legacyExport) {
                                // P1: export job ticks only recompose the save sheet, not Editor.
                                val saveExportState by viewModel.saveExportUiState
                                    .collectAsStateWithLifecycle()
                                val exportImages =
                                    viewModel.launchScreenUiStateFlow.value.selectedImageList
                                val exportTotalCount = exportImages.size.coerceAtLeast(1)
                                // D5: Session counts are source of truth (not host invent).
                                val successCount = saveExportState.successCount
                                    .coerceAtLeast(saveExportState.completedCount)
                                val failureCount = saveExportState.failureCount
                                val processedCount = saveExportState.processedCount
                                    .coerceAtLeast(successCount + failureCount)
                                val totalCount = saveExportState.totalCount
                                    .takeIf { it > 0 } ?: exportImages.size
                                val recovery = me.rosuh.easywatermark.ui.save.ExportRecoveryUi.fromJob(
                                    isSaving = saveExportState.isSaving,
                                    isFinished = saveExportState.isFinished,
                                    successCount = successCount,
                                    failureCount = failureCount,
                                    processedCount = processedCount,
                                    totalCount = totalCount.coerceAtLeast(exportTotalCount),
                                )
                                val resultSummaryText = when {
                                    recovery.isExporting -> cmpStringResource(
                                        Res.string.dialog_save_export_progress,
                                        recovery.processedCount,
                                        recovery.totalCount.coerceAtLeast(1),
                                    )
                                    recovery.isCancelled ->
                                        cmpStringResource(Res.string.dialog_save_error_cancelled)
                                    recovery.isAllSuccess ->
                                        cmpStringResource(
                                            Res.string.dialog_save_export_done_success,
                                            recovery.successCount,
                                            recovery.totalCount.coerceAtLeast(1),
                                        )
                                    recovery.isFinished && recovery.successCount > 0 && recovery.failureCount > 0 ->
                                        cmpStringResource(
                                            Res.string.dialog_save_export_done_partial,
                                            recovery.successCount,
                                            recovery.totalCount.coerceAtLeast(1),
                                            recovery.failureCount,
                                        )
                                    recovery.isFinished && recovery.successCount == 0 ->
                                        cmpStringResource(
                                            Res.string.dialog_save_export_done_failed,
                                            recovery.totalCount.coerceAtLeast(1),
                                        )
                                    else -> "${recovery.successCount}/${recovery.totalCount.coerceAtLeast(1)}"
                                }
                                val statusCd = if (recovery.isExporting) {
                                    cmpStringResource(
                                        Res.string.dialog_save_export_cd_progress,
                                        recovery.processedCount,
                                        recovery.totalCount.coerceAtLeast(1),
                                        recovery.successCount,
                                        recovery.failureCount,
                                    )
                                } else {
                                    cmpStringResource(
                                        Res.string.dialog_save_export_cd_done,
                                        recovery.processedCount
                                            .coerceAtLeast(recovery.successCount + recovery.failureCount),
                                        recovery.successCount,
                                        recovery.failureCount,
                                        recovery.totalCount.coerceAtLeast(1),
                                    )
                                }
                                val destinationLine = cmpStringResource(
                                    Res.string.dialog_save_destination_album,
                                )
                                val filenamePolicyLine = cmpStringResource(
                                    Res.string.dialog_save_filename_policy_android,
                                )
                                // Icon counts: structured ints (total/success/fail). No Processed prose.
                                // Visible cancellation/failure, without Saved-to-destination prose.
                                val exportCountTotal =
                                    if (recovery.isExporting || recovery.isFinished) {
                                        recovery.totalCount.coerceAtLeast(exportImages.size.coerceAtLeast(1))
                                    } else {
                                        0
                                    }
                                val exportCountSuccess =
                                    if (recovery.isExporting || recovery.isFinished) recovery.successCount else 0
                                val exportCountFailure =
                                    if (recovery.isExporting || recovery.isFinished) recovery.failureCount else 0
                                val countsLine = if (exportCountTotal > 0) {
                                    cmpStringResource(
                                        Res.string.dialog_save_export_counts,
                                        exportCountTotal,
                                        exportCountSuccess,
                                        exportCountFailure,
                                    )
                                } else {
                                    ""
                                }
                                val outcomeDetailLine = when {
                                    recovery.isCancelled ->
                                        cmpStringResource(Res.string.dialog_save_error_cancelled)
                                    recovery.isAllFailed ->
                                        cmpStringResource(Res.string.dialog_save_error_generic)
                                    else -> ""
                                }
                                // Pack ticks into one int so thumbnails recompose on each export step.
                                val exportTick =
                                    saveExportState.processedCount * 10 +
                                        successCount * 100 +
                                        failureCount * 1000 +
                                        (if (saveExportState.isSaving) 1 else 0) +
                                        (if (saveExportState.isFinished) 2 else 0)
                                val exportWidthDp = LocalConfiguration.current.screenWidthDp
                                val exportHeightDp = LocalConfiguration.current.screenHeightDp
                                val canShareOutputs = recovery.canShare && currentOutputUris().isNotEmpty()
                                SaveExportSheetAndroid(
                                    imageCount = exportImages.size,
                                    images = exportImages,
                                    selectedFormatLabel = userPreferences.outputFormat,
                                    quality = userPreferences.compressLevel,
                                    useLargeDialog = usesLargeScreenDialog(
                                        editorLayoutClass(exportWidthDp.toFloat(), exportHeightDp.toFloat()),
                                    ),
                                    resultSummaryText = resultSummaryText,
                                    statusContentDescription = statusCd,
                                    destinationLine = destinationLine,
                                    filenamePolicyLine = filenamePolicyLine,
                                    countsLine = countsLine,
                                    outcomeDetailLine = outcomeDetailLine,
                                    exportTotalCount = exportCountTotal,
                                    exportSuccessCount = exportCountSuccess,
                                    exportFailureCount = exportCountFailure,
                                    primaryActionLabel = when {
                                        saveExportState.isSaving -> cmpStringResource(Res.string.dialog_save_exporting)
                                        canShareOutputs -> cmpStringResource(Res.string.share)
                                        else -> cmpStringResource(Res.string.dialog_export_to_gallery)
                                    },
                                    primaryActionEnabled = !saveExportState.isSaving,
                                    showOpenGallery = saveExportState.isFinished &&
                                        currentOutputUris().isNotEmpty(),
                                    isExporting = recovery.isExporting,
                                    showCancelButton = recovery.showCancel,
                                    showRetryFailedButton = recovery.showRetryFailed,
                                    exportTick = exportTick,
                                    onDismiss = {
                                        if (!saveExportState.isSaving) showSaveSheet = false
                                    },
                                    onFormatClick = { newFormat ->
                                        viewModel.updateOutputFormat(newFormat)
                                    },
                                    onQualityChange = { q ->
                                        viewModel.updateOutputQuality(q)
                                    },
                                    onCancelClick = { viewModel.cancelExport() },
                                    onRetryFailedClick = {
                                        if (exportImages.isEmpty()) return@SaveExportSheetAndroid
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                            doExport()
                                        } else {
                                            permissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                        }
                                    },
                                    onExportClick = {
                                        if (canShareOutputs) {
                                            shareExports()
                                        } else {
                                            if (exportImages.isEmpty()) {
                                                return@SaveExportSheetAndroid
                                            }
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                doExport()
                                            } else {
                                                permissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                            }
                                        }
                                    },
                                    onOpenGalleryClick = openFirstExport,
                                )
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

/**
 * Android edge for the shared save/export sheet: Coil URI thumbs + per-item jobState
 * Progress overlay. Export/share/MediaStore/permission stay on the Activity call site. */
@Composable
private fun SaveExportSheetAndroid(
    imageCount: Int,
    images: List<me.rosuh.easywatermark.data.model.ImageInfo> = emptyList(),
    selectedFormatLabel: ImageFormat,
    quality: Int,
    resultSummaryText: String,
    primaryActionLabel: String,
    primaryActionEnabled: Boolean = true,
    showOpenGallery: Boolean = true,
    isExporting: Boolean = false,
    showCancelButton: Boolean = false,
    showRetryFailedButton: Boolean = false,
    statusContentDescription: String = resultSummaryText,
    destinationLine: String = "",
    filenamePolicyLine: String = "",
    countsLine: String = "",
    outcomeDetailLine: String = "",
    exportTotalCount: Int = 0,
    exportSuccessCount: Int = 0,
    exportFailureCount: Int = 0,
    useLargeDialog: Boolean = false,
    /** Recomposition tick while exporting (processedCount / isSaving / isFinished). */
    exportTick: Int = 0,
    onDismiss: () -> Unit,
    onFormatClick: (newFormat: ImageFormat) -> Unit,
    onQualityChange: (Int) -> Unit,
    onExportClick: () -> Unit,
    onCancelClick: (() -> Unit)? = null,
    onRetryFailedClick: (() -> Unit)? = null,
    onOpenGalleryClick: () -> Unit,
) {
    // Prefer migrate SaveExportSheetShell (fixed-height thumbs). Branch-era
    // itemAspectRatio waterfall API was not taken in conflict resolution.
    SaveExportSheetShell(
        items = images,
        selectedFormat = selectedFormatLabel,
        quality = quality,
        useLargeDialog = useLargeDialog,
        exportListSubtitle = resultSummaryText,
        imageCount = imageCount,
        primaryActionLabel = primaryActionLabel,
        primaryActionEnabled = primaryActionEnabled,
        showOpenGallery = showOpenGallery,
        isExporting = isExporting,
        showCancelButton = showCancelButton,
        onCancelClick = onCancelClick,
        showRetryFailedButton = showRetryFailedButton,
        onRetryFailedClick = onRetryFailedClick,
        statusContentDescription = statusContentDescription,
        destinationLine = destinationLine,
        filenamePolicyLine = filenamePolicyLine,
        countsLine = countsLine,
        outcomeDetailLine = outcomeDetailLine,
        exportTotalCount = exportTotalCount,
        exportSuccessCount = exportSuccessCount,
        exportFailureCount = exportFailureCount,
        itemKey = { it.uri.value },
        onDismiss = onDismiss,
        onFormatClick = onFormatClick,
        onQualityChange = onQualityChange,
        onExportClick = onExportClick,
        onOpenGalleryClick = onOpenGalleryClick,
    ) { info, thumbnailModifier ->
        // exportTick invalidates this leaf so mutated [ImageInfo.jobState] is re-read. Do not
        // remember a stale JobState across ticks — but also avoid extra work for stable Success.
        @Suppress("UNUSED_VARIABLE")
        val tick = exportTick
        me.rosuh.easywatermark.ui.save.ExportProgressOverlay(
            jobState = info.jobState,
            modifier = thumbnailModifier,
        ) {
            // ADR-0028: ProductThumb → MediaStore Fetcher (never bare full-URI Coil decode).
            val density = androidx.compose.ui.platform.LocalDensity.current
            val thumbPx = with(density) { 72.dp.roundToPx() }.coerceIn(
                ProductThumb.UI_THUMB_MAX_EDGE,
                256,
            )
            ProductAsyncImage(
                thumb = ProductThumb(ref = info.uri, maxEdgePx = thumbPx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
