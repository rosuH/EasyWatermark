package me.rosuh.easywatermark.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.MyApp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.crash_mail
import me.rosuh.easywatermark.shared.generated.resources.email_subject
import me.rosuh.easywatermark.shared.generated.resources.tip_not_mail_found
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.data.model.StickerCatalog
import me.rosuh.easywatermark.data.model.StickerPlacement
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.repo.TemplateRepository
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.domain.TemplateEditor
import me.rosuh.easywatermark.font.AndroidWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.platform.AndroidIconPersistence
import me.rosuh.easywatermark.platform.AndroidIconSelectionCoordinator
import me.rosuh.easywatermark.platform.AndroidStickerCatalogStore
import me.rosuh.easywatermark.render.AndroidCommonRaster
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.session.AndroidExportPipelinePort
import me.rosuh.easywatermark.session.AndroidMediaLibraryPort
import me.rosuh.easywatermark.session.AppIntent
import me.rosuh.easywatermark.session.ExportErrorCodes
import me.rosuh.easywatermark.session.ExportJobState
import me.rosuh.easywatermark.session.ExportTarget
import me.rosuh.easywatermark.session.ShareCacheStore
import me.rosuh.easywatermark.session.ShareExportPolicy
import me.rosuh.easywatermark.session.MediaLibraryPort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.utils.FileUtils
import me.rosuh.easywatermark.utils.ktx.formatDate
import me.rosuh.easywatermark.utils.ktx.launch
import me.rosuh.easywatermark.utils.bitmap.probeUprightSize
import me.rosuh.easywatermark.utils.ktx.toMediaRef
import me.rosuh.easywatermark.utils.ktx.toUri
import org.koin.java.KoinJavaComponent.inject

/** Android alias for shared [ExportJobState] (export-sheet presentation). */
typealias SaveExportUiState = ExportJobState

/**
 * Android product host over [WatermarkSessionViewModel].
 *
 * Maps legacy [Action] to [AppIntent]; owns MediaStore gallery query and crash export.
 * Pre-compress recovery UI dropped — OOM/export failures use recovery copy only.
 */
class MainViewModel (
    private val userRepo: UserConfigRepository,
    waterMarkRepo: WaterMarkRepository,
    private val templateRepo: TemplateRepository,
) : WatermarkSessionViewModel(
    waterMarkRepo = waterMarkRepo,
    userConfigRepo = userRepo,
) {

    // template add/update/delete business logic lives in a commonMain use-case; the VM keeps
    // UiState mapping (the null-DAO -> UiState.DatabaseError branch stays here). Built from the
    // already-injected template repo (no DI change).
    private val templateEditor = TemplateEditor(templateRepo)

    /** Android UI name for shared export progress [exportJobState]. */
    val saveExportUiState: StateFlow<SaveExportUiState> get() = exportJobState

    private var _userPreferences: StateFlow<UserPreferences> = userRepo.userPreferences.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        UserPreferences.DEFAULT
    )

    val userPreferences: StateFlow<UserPreferences> = _userPreferences

    val outputFormat: ImageFormat
        get() = _userPreferences.value.outputFormat

    val compressLevel: Int
        get() = _userPreferences.value.compressLevel

    val templateListFlow: StateFlow<List<Template>> = templateRepo.getAllTemplate().stateIn(
        viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _stickers = MutableStateFlow<List<Sticker>>(emptyList())
    val stickers: StateFlow<List<Sticker>> = _stickers.asStateFlow()
    private val stickerCatalogMutex = Mutex()
    private val stickerActionGen = java.util.concurrent.atomic.AtomicInteger(0)
    private var stickerReloadJob: Job? = null

    private val applicationContext: Context by inject(Context::class.java)

    private val iconPersistence by lazy { AndroidIconPersistence(applicationContext) }
    private val iconSelectionCoordinator by lazy {
        AndroidIconSelectionCoordinator(
            store = iconPersistence,
            currentIcon = { waterMarkRepo.waterMark.first().iconUri },
            commitIcon = { ref ->
                dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.Icon(ref)))
            },
        )
    }
    private var iconImportJob: Job? = null
    private var pickerImportJob: Job? = null

    /** The type lookup of the newest share; a newer share or pick ends it ([importPhotos]). */
    private var shareLookupJob: Job? = null

    private val _pickerImporting = MutableStateFlow(false)

    /**
     * True while picked photos are being added to the batch (probe and publish after the picker or
     * the in-app gallery returned). An export started meanwhile would run on the batch before them,
     * so the export waits (as iOS waits for its progressive import).
     */
    val pickerImporting: StateFlow<Boolean> = _pickerImporting.asStateFlow()

    /** Records [job] as the running picker import; a replaced job ending does not clear the flag. */
    private fun trackPickerImport(job: Job) {
        pickerImportJob = job
        _pickerImporting.value = true
        job.invokeOnCompletion { if (pickerImportJob === job) _pickerImporting.value = false }
    }

    /** ADR-0050: app-private outputs of share without saving. */
    private val shareCache by lazy { ShareCacheStore.inCacheDir(applicationContext.cacheDir) }

    /** Where the next / running export writes; the port reads it per photo. */
    @Volatile
    private var exportTarget: ExportTarget = ExportTarget.Gallery

    private val _lastExportTarget = MutableStateFlow<ExportTarget?>(null)

    /**
     * The target of the last export run started (null before the first). With a job in progress or
     * finished, [ExportTarget.ShareCache] means the batch's results exist for sharing only.
     */
    val lastExportTarget: StateFlow<ExportTarget?> = _lastExportTarget.asStateFlow()

    /** A share run opens the share sheet once it finishes with every photo rendered. */
    @Volatile
    private var shareSheetArmed = false

    init {
        // Phase 2: shared export loop uses Android port (wrap of legacy generateImage).
        exportPipeline = AndroidExportPipelinePort(
            appContext = applicationContext,
            target = { exportTarget },
            shareCache = shareCache,
        )
        // ADR-0050: shared files of an earlier process are past any share sheet after an hour.
        viewModelScope.launch(Dispatchers.IO) { runCatching { shareCache.prune() } }
        // Media library port for gallery listing / picker enrichment (default app ContentResolver).
        mediaLibrary = AndroidMediaLibraryPort(applicationContext.contentResolver)
        reloadStickers()
    }

    fun addTemplate(content: String) {
        if (templateEditor.isDaoNull()) {
            dispatch(AppIntent.DatabaseError)
            return
        }
        viewModelScope.launch {
            templateEditor.add(content)
        }
    }

    fun updateTemplate(template: Template) {
        viewModelScope.launch {
            templateEditor.update(template)
        }
    }

    fun deleteTemplate(template: Template) {
        viewModelScope.launch {
            templateEditor.delete(template)
        }
    }

    /**
 * Batch export entry — orchestration lives in [WatermarkSessionViewModel.requestExport];
 * [contentResolver] retained for API compatibility (port uses application ContentResolver).
     */
    @Suppress("UNUSED_PARAMETER")
    fun saveImage(
        contentResolver: ContentResolver,
        imageList: List<ImageInfo>,
    ) {
        startExportRun(ExportTarget.Gallery, imageList)
    }

    /**
     * ADR-0050 share without saving: render [imageList] through the same export path into
     * app-private cache; the host opens the share sheet when [takeShareSheetOpen] says so. Needs no
     * storage permission on any API level. Also the retry of a share run.
     */
    fun shareWithoutSaving(imageList: List<ImageInfo>) {
        startExportRun(ExportTarget.ShareCache, imageList)
    }

    private fun startExportRun(target: ExportTarget, imageList: List<ImageInfo>) {
        // Export and Share sit side by side: a second tap must not turn a running run to the other target.
        if (exportJobState.value.isSaving) return
        if (ShareExportPolicy.needsReset(_lastExportTarget.value, target)) {
            resetJobStatus()
        }
        if (target == ExportTarget.ShareCache) {
            // Outputs this batch still hands out (kept by a retry) stay; older ones go.
            val keep = imageList.mapNotNull { info ->
                (info.jobState as? me.rosuh.easywatermark.data.model.JobState.Success)
                    ?.let { (info.result?.data as? MediaRef)?.value?.substringAfterLast('/') }
            }.toSet()
            viewModelScope.launch(Dispatchers.IO) { runCatching { shareCache.prune(keep) } }
        }
        exportTarget = target
        _lastExportTarget.value = target
        shareSheetArmed = target == ExportTarget.ShareCache
        requestExport(imageList)
    }

    /** The photos in progress may all still end well: a cancelled share run opens no share sheet even then. */
    override fun cancelExport() {
        shareSheetArmed = false
        super.cancelExport()
    }

    /**
     * Whether the host should open the share sheet now for [state], at most once per share run:
     * true when an armed share run finished with every photo rendered ([ShareExportPolicy]). Any
     * finished state disarms, so a cancelled or part run stays on the export.
     */
    fun takeShareSheetOpen(state: ExportJobState): Boolean {
        if (!shareSheetArmed || state.isSaving || !state.isFinished) return false
        shareSheetArmed = false
        return ShareExportPolicy.opensShareSheet(state)
    }

    /**
     * Gallery / Photo Picker / same-session share-in: enter Editor with the given content URIs
     * directly (no app-owned source copies, no process-death restore).
     */
    fun updateImageList(list: List<Uri>, append: Boolean = false) {
        importPhotos(list.map { it.toMediaRef() }, append)
    }

    /**
     * ACTION_SEND / ACTION_SEND_MULTIPLE: same-session direct URI entry (no staging directory).
     * Process-death restoration of imported sources is intentionally unsupported.
     *
     * Every shared uri is checked, not just the first: a multi-share may mix in non-images. Without
     * any image nothing happens and the app stays where it is.
     */
    fun enterEditorFromShareUris(list: List<Uri>) {
        warmPreviewText()
        shareLookupJob?.cancel()
        shareLookupJob = launch {
            val images = list.distinct()
                .mapInParallel { uri -> uri.takeIf { FileUtils.isImage(applicationContext.contentResolver, it) } }
                .filterNotNull()
            if (images.isNotEmpty()) updateImageList(images)
        }
    }

    private suspend fun persistedWaterMark(): WaterMark = waterMarkRepo.waterMark.first()

    /**
     * Loads the text stack and the saved font while the user is still picking: the first preview needs
     * both, and the first use of either costs more than the cell itself.
     */
    fun warmPreviewText() {
        viewModelScope.launch(Dispatchers.Default) {
            runCatching {
                val saved = persistedWaterMark()
                if (saved.markMode != WatermarkMode.Text) return@launch
                val font = AndroidWatermarkFontAccess.shared(applicationContext).resolve(saved.fontRef)
                CommonWatermarkPipeline.composeCellRaster(
                    imageWidth = WARM_UP_CELL_IMAGE_WIDTH,
                    config = saved,
                    env = AndroidCommonRaster.textRasterEnv(applicationContext),
                    fontFamily = (font as? FontResolution.Success ?: return@launch).family,
                )
            }
        }
    }

    /** The process may be killed in the background: the last edits go to disk now. */
    fun flushConfigInBackground() {
        processScope.launch { runCatching { flushConfig() } }
    }

    fun updateText(text: String) =
        applyConfig(WatermarkConfigChange.Text(text))

    fun updateTextSize(textSize: Float) =
        applyConfig(WatermarkConfigChange.TextSize(textSize))

    fun updateTextColor(color: Int) =
        applyConfig(WatermarkConfigChange.Color(color))

    fun updateTextStyle(style: TextPaintStyle) = applyTextStyle(style)

    fun updateTextTypeface(typeface: TextTypeface) =
        applyConfig(WatermarkConfigChange.Typeface(typeface))

    fun updateAlpha(alpha: Float) =
        applyConfig(WatermarkConfigChange.AlphaPercent(alpha))

    fun updateHorizon(gap: Int) =
        applyConfig(WatermarkConfigChange.HorizontalGap(gap))

    fun updateVertical(gap: Int) =
        applyConfig(WatermarkConfigChange.VerticalGap(gap))

    fun updateDegree(degree: Float) =
        applyConfig(WatermarkConfigChange.Degree(degree))

    fun updateIcon(iconUri: MediaRef) =
        applyConfig(WatermarkConfigChange.Icon(iconUri))

    /** Copy a transient Photo Picker Uri, then atomically advance the persisted icon reference. */
    fun importWatermarkIcon(source: Uri) {
        stickerActionGen.incrementAndGet()
        iconImportJob?.cancel()
        iconImportJob = viewModelScope.launch {
            val ref = iconSelectionCoordinator.import(source).getOrNull() ?: return@launch
            appendSticker(ref)
        }
    }

    fun applyBuiltInPng(key: String, bytes: ByteArray) {
        val gen = stickerActionGen.incrementAndGet()
        viewModelScope.launch {
            val ref = withContext(Dispatchers.IO) {
                iconPersistence.writeOwnedPng(bytes, fixedId = "builtin-$key")
            }
            if (gen != stickerActionGen.get()) return@launch
            applyConfigIf(
                stillValid = { gen == stickerActionGen.get() },
                change = WatermarkConfigChange.Icon(ref),
            ) ?: return@launch
            if (gen != stickerActionGen.get()) return@launch
            sanitizeCurrentSingleOffsetIfNeeded()
        }
    }

    private suspend fun sanitizeCurrentSingleOffsetIfNeeded() {
        val current = launchScreenUiStateFlow.value.curImageInfo ?: return
        if (waterMarkRepo.waterMark.first().tileMode != WatermarkTileMode.CLAMP) return
        val coerced = StickerPlacement.sanitizeLiveSingleOffset(current.offsetX, current.offsetY) ?: return
        updateOffset(current.copy(offsetX = coerced.first, offsetY = coerced.second))
    }

    private suspend fun appendSticker(icon: MediaRef) {
        val sticker = Sticker(
            id = java.util.UUID.randomUUID().toString(),
            icon = icon,
        )
        val loaded = stickerCatalogMutex.withLock {
            withContext(Dispatchers.IO) {
                val next = StickerCatalog.add(
                    AndroidStickerCatalogStore.readText(applicationContext),
                    sticker,
                )
                AndroidStickerCatalogStore.writeText(applicationContext, next)
                StickerCatalog.decode(next)
            }
        }
        stickerReloadJob?.cancel()
        _stickers.value = loaded
    }

    fun reloadStickers() {
        stickerReloadJob?.cancel()
        stickerReloadJob = viewModelScope.launch {
            val loaded = stickerCatalogMutex.withLock {
                withContext(Dispatchers.IO) {
                    StickerCatalog.decode(AndroidStickerCatalogStore.readText(applicationContext))
                }
            }
            _stickers.value = loaded
        }
    }

    fun clearLiveIcon() {
        val gen = stickerActionGen.incrementAndGet()
        viewModelScope.launch {
            stickerCatalogMutex.withLock {
                if (gen != stickerActionGen.get()) return@withLock
                waterMarkRepo.updateIcon(MediaRef.Empty)
            }
        }
    }

    fun applySticker(sticker: Sticker) {
        val gen = stickerActionGen.incrementAndGet()
        viewModelScope.launch {
            val applied = stickerCatalogMutex.withLock {
                if (gen != stickerActionGen.get()) return@withLock false
                val stillInCatalog = withContext(Dispatchers.IO) {
                    val existing = AndroidStickerCatalogStore.readText(applicationContext)
                    val decoded = StickerCatalog.decode(existing)
                    if (decoded.none { it.id == sticker.id }) {
                        false
                    } else {
                        val next = StickerCatalog.markUsed(existing, sticker.id)
                        if (next != existing) {
                            AndroidStickerCatalogStore.writeText(applicationContext, next)
                        }
                        true
                    }
                }
                if (!stillInCatalog || gen != stickerActionGen.get()) return@withLock false
                applyConfigIf(
                    stillValid = { gen == stickerActionGen.get() },
                    change = WatermarkConfigChange.Icon(sticker.icon),
                ) != null
            }
            if (!applied || gen != stickerActionGen.get()) return@launch
            sanitizeCurrentSingleOffsetIfNeeded()
        }
    }

    fun deleteSticker(sticker: Sticker) = deleteStickers(listOf(sticker))

    fun deleteStickers(targets: List<Sticker>) {
        if (targets.isEmpty()) return
        stickerActionGen.incrementAndGet()
        viewModelScope.launch {
            val ids = targets.map { it.id }.toSet()
            val remaining = stickerCatalogMutex.withLock {
                val (decoded, deletedOrphanIcons) = withContext(Dispatchers.IO) {
                    val existing = AndroidStickerCatalogStore.readText(applicationContext)
                    val next = StickerCatalog.removeAll(existing, ids)
                    AndroidStickerCatalogStore.writeText(applicationContext, next)
                    val decoded = StickerCatalog.decode(next)
                    val remainingIcons = decoded.mapTo(mutableSetOf()) { it.icon.value }
                    val orphaned = targets.asSequence()
                        .map { it.icon }
                        .distinctBy { it.value }
                        .filter { it.value !in remainingIcons }
                        .toList()
                    orphaned.forEach { iconPersistence.deleteIfOwned(it) }
                    decoded to orphaned.mapTo(mutableSetOf()) { it.value }
                }
                val currentLiveIcon = waterMarkRepo.waterMark.first().iconUri.value
                if (currentLiveIcon.isNotEmpty() && currentLiveIcon in deletedOrphanIcons) {
                    waterMarkRepo.updateIcon(MediaRef.Empty)
                }
                decoded
            }
            stickerReloadJob?.cancel()
            _stickers.value = remaining
        }
    }

    fun updateTileMode(tileMode: WatermarkTileMode) =
        applyConfig(WatermarkConfigChange.TileMode(tileMode))

    fun updateOffset(info: ImageInfo) = applyOffset(info)

    fun updateOutputFormat(format: ImageFormat) {
        viewModelScope.launch {
            userRepo.updateFormat(format)
        }
        resetJobStatus()
    }

    fun updateOutputQuality(level: Int) {
        viewModelScope.launch {
            userRepo.updateCompressLevel(level)
        }
        resetJobStatus()
    }

    /** About switch: prefer in-app MediaStore gallery over system Photo Picker (Android). */
    fun setPreferInAppGallery(enabled: Boolean) {
        viewModelScope.launch {
            userRepo.updatePreferInAppGallery(enabled)
        }
    }

    /**
     * E3: Session owns selection list. Remove one item and re-publish via EnterEditor
     * (or NavigateBack when empty). Does not call [WaterMarkRepository] list/select APIs.
     */
    fun removeImage(
        imageInfo: ImageInfo?,
        curSelectedPos: Int,
    ) {
        if (imageInfo == null) return
        val list = launchScreenUiStateFlow.value.selectedImageList.toMutableList()
        val removePos = list.indexOfFirst { it.uri == imageInfo.uri }
        if (removePos < 0) return
        list.removeAt(removePos)
        val selectedPos =
            if (removePos < curSelectedPos || removePos >= list.size) {
                (curSelectedPos - 1).coerceAtLeast(0)
            } else {
                curSelectedPos
            }
        launch {
            nextSelectedPos = selectedPos
            if (list.isEmpty()) {
                onBackPressed()
                return@launch
            }
            enterEditor(selected = list, waterMark = persistedWaterMark())
            if (removePos == curSelectedPos) {
                list.getOrNull(selectedPos)?.uri?.let { selectImage(it) }
            }
        }
    }

    override fun onCleared() {
        iconImportJob?.cancel()
        super.onCleared()
    }

    fun saveUpgradeInfo() {
        launch { userRepo.saveVersionCode(BuildConfig.VERSION_CODE) }
    }

    fun query(contentResolver: ContentResolver) {
        // Prefer the caller’s ContentResolver (Activity); session loadGallery uses [mediaLibrary].
        mediaLibrary = AndroidMediaLibraryPort(contentResolver)
        loadGallery()
    }

    fun selectGallery(selectedList: List<Image>, append: Boolean = false) {
        if (selectedList.isEmpty()) return
        importPhotos(selectedList.map { it.uri }, append) { selectedList }
    }

    fun process(action: Action) {
        when (action) {
            is Action.DialogDismiss -> {
                dispatch(AppIntent.DismissGallery(selected = action.isSelected))
            }

            is Action.LoadImages -> {
                query(action.resolver)
            }

            is Action.GalleryImageSelected -> {
                dispatch(
                    AppIntent.ToggleGalleryItem(
                        image = action.image,
                        index = action.index,
                        checked = action.isCheck,
                    ),
                )
            }

            is Action.EditorImageSelected -> {
                selectImage(action.image.uri)
            }

            is Action.SystemPickerImageSelected -> {
                importPhotos(action.uriList.map { it.toMediaRef() }, action.append, ::enrichPickerRefs)
            }
        }
    }

    /**
     * Photos from a picker or a share → session editor.
     *
     * They are published as soon as their identity is known. Sizes and the MediaStore join follow in a
     * second publication: both read every file, and the preview needs neither. The join is best-effort
     * metadata and must not block selection when it fails (partial access / non-MediaStore URIs).
     */
    private fun importPhotos(
        photos: List<MediaRef>,
        append: Boolean,
        gallerySnapshot: suspend (List<MediaRef>) -> List<Image> = { emptyList() },
    ) {
        val refs = photos.distinct()
        if (refs.isEmpty()) return
        val before = launchScreenUiStateFlow.value
        // A share that comes here itself has nothing left to cancel: this call is its last step.
        shareLookupJob?.cancel()
        pickerImportJob?.cancel()
        trackPickerImport(
            launch(Dispatchers.Default) {
                if (!commitPickedImages(refs.map { ImageInfo(it) }, append, before)) return@launch
                val snapshot = async { gallerySnapshot(refs) }
                // Batch order: the first photo of a new batch is the one on screen.
                val sizes = launchScreenUiStateFlow.value.selectedImageList
                    .filter { it.hasNoSize() }
                    .mapInParallel { it.uri to probeUprightSize(applicationContext.contentResolver, it.uri.toUri()) }
                    .filter { (_, size) -> size.first > 0 && size.second > 0 }
                    .toMap()
                completePickedImages(sizes, snapshot.await(), append)
            },
        )
    }

    private suspend fun enrichPickerRefs(refs: List<MediaRef>): List<Image> {
        val library = mediaLibrary ?: AndroidMediaLibraryPort(applicationContext.contentResolver)
        return try {
            library.enrichPickerRefs(refs)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** False when the page or the batch the pick started on is gone: nothing was published. */
    private suspend fun commitPickedImages(
        newly: List<ImageInfo>,
        append: Boolean,
        before: LaunchScreenState,
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        while (true) {
            ensureActive()
            val previous = launchScreenUiStateFlow.value
            // About opened while the pick loads is not leaving the page the pick started on:
            // the batch still lands, under About (ProductShellNav.sessionBase).
            if (ProductShellNav.sessionBase(previous) != ProductShellNav.sessionBase(before) ||
                !previous.selectedImageList.hasSameUris(before.selectedImageList)
            ) return@withContext false
            val waterMark: WaterMark
            if (append) {
                waterMark = previous.waterMark
            } else {
                waterMark = persistedWaterMark()
            }
            // importPhotos already made the incoming URIs unique. Only an append can add duplicates.
            val selected = if (append) (previous.selectedImageList + newly).distinctBy { it.uri } else newly
            val focus = ProductShellNav.focusAfterPick(selected, append, previous.curImageInfo)
            // Waiting for Session publication can allow a newer offset, focus, or watermark.
            // Re-read and merge that state instead of publishing the stale snapshot.
            if (publishEditorSelectionIf(
                    stillValid = { launchScreenUiStateFlow.value === previous },
                    selected = selected,
                    waterMark = waterMark,
                    focusUriIfNotFirst = focus?.uri,
                    gallerySnapshot = if (append) previous.imageList.distinctBy { it.uri } else emptyList(),
                )
            ) return@withContext true
        }
        false
    }

    /**
     * Adds what [importPhotos] learned after the photos were published. Only photos without a size are
     * replaced; focus, offsets and the watermark stay as they are by then.
     */
    private suspend fun completePickedImages(
        sizes: Map<MediaRef, Pair<Int, Int>>,
        gallerySnapshot: List<Image>,
        append: Boolean,
    ) = withContext(Dispatchers.Main.immediate) {
        while (true) {
            // The in-app gallery over the editor: publishing now would close it.
            val previous = launchScreenUiStateFlow.first { it.uiState != LaunchScreenUiState.GalleryDialog }
            if (ProductShellNav.sessionBase(previous) != LaunchScreenUiState.Editor) return@withContext
            if (publishEditorSelectionIf(
                    stillValid = { launchScreenUiStateFlow.value === previous },
                    selected = previous.selectedImageList.map { image ->
                        val size = sizes[image.uri]?.takeIf { image.hasNoSize() }
                        if (size == null) image else image.copy(width = size.first, height = size.second)
                    },
                    waterMark = previous.waterMark,
                    focusUriIfNotFirst = previous.curImageInfo?.uri,
                    gallerySnapshot = if (append) (previous.imageList + gallerySnapshot).distinctBy { it.uri }
                        else gallerySnapshot,
                )
            ) return@withContext
        }
    }

    private fun ImageInfo.hasNoSize(): Boolean = width <= 1 || height <= 1

    /** Reads the start of many files: a few at a time, so that the first decode keeps its bandwidth. */
    private suspend fun <T, R> List<T>.mapInParallel(transform: (T) -> R): List<R> = coroutineScope {
        map { async(probeDispatcher) { transform(it) } }.awaitAll()
    }

    companion object {
        const val TYPE_ERROR_FILE_NOT_FOUND = ExportErrorCodes.FILE_NOT_FOUND
        const val TYPE_ERROR_SAVE_OOM = ExportErrorCodes.SAVE_OOM

        private const val WARM_UP_CELL_IMAGE_WIDTH = 320

        private val probeDispatcher = Dispatchers.IO.limitedParallelism(4)

        /** Outlives the screen and its ViewModel. */
        private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

/** Offsets and decode metadata may change without changing the ordered batch of photos. */
private fun List<ImageInfo>.hasSameUris(other: List<ImageInfo>): Boolean {
    if (this === other) return true
    if (size != other.size) return false
    val remaining = other.iterator()
    return all { it.uri == remaining.next().uri }
}
