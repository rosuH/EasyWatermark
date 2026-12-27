package me.rosuh.easywatermark.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.domain.WatermarkConfigEditor
import me.rosuh.easywatermark.ui.Image
import me.rosuh.easywatermark.ui.LaunchScreenState
import me.rosuh.easywatermark.ui.UiState

/**
 * Shared product session host.
 *
 * Offset→export (narrow, KMP-safe) — E1:
 * - [applyOffset] is the **sole** offset entry: pure Session CAS on list+cur (same identity).
 * Call from UI/Main (or single-threaded hosts).
 * - Non-export intents: [sessionMutex] serializes one intent's **reduceAndPublish**
 * So they do not interleave with another intent's critical section. Mutex is mutual exclusion * only — it does **not** guarantee fire-and-forget [dispatch] FIFO across concurrent launchers.
 * - Reducer publish writes launch via [MutableStateFlow.update] + pure [mergeLaunchPreservingLiveImages]
 * so a concurrent [applyOffset] is not lost on final write.
 * - [requestExport] freezes images from the Session snapshot only; [exportAndAwait] joins its own job.
 *
 * Config edits ([applyConfig], [applyTextStyle], [applyConfigIf], [AppIntent.ApplyConfig]):
 * - They apply in call order ([configEdits] is a fair queue). A stored edit (text, icon, font) that
 *   is still being written holds back the edits made after it.
 * - The launch state gets the config only on Main, always the repository's newest live value, so a
 *   late collector emission cannot replace a newer one.
 * - A live edit from the main thread is in [launchScreenUiStateFlow] when the call returns, unless
 *   an earlier edit is still pending or the store has never been read.
 */
open class WatermarkSessionViewModel(
    protected val waterMarkRepo: WaterMarkRepository,
    protected val userConfigRepo: UserConfigRepository,
    exportPipeline: ExportPipelinePort? = null,
) : ViewModel() {

    protected val configEditor = WatermarkConfigEditor(waterMarkRepo)

    private val _uiState: MutableStateFlow<UiState> = MutableStateFlow(UiState.None)
    val uiStateFlow: StateFlow<UiState> = _uiState.asStateFlow()

    private val _launchScreenUiStateFlow: MutableStateFlow<LaunchScreenState> =
        MutableStateFlow(LaunchScreenState())
    val launchScreenUiStateFlow: StateFlow<LaunchScreenState> = _launchScreenUiStateFlow.asStateFlow()

    private val _galleryPickedImageList: MutableStateFlow<List<Image>?> = MutableStateFlow(null)
    val galleryPickedImageList: StateFlow<List<Image>?> = _galleryPickedImageList.asStateFlow()

    private val _exportJobState: MutableStateFlow<ExportJobState> = MutableStateFlow(ExportJobState())
    val exportJobState: StateFlow<ExportJobState> = _exportJobState.asStateFlow()

    private val _exportRun: MutableStateFlow<ExportRun?> = MutableStateFlow(null)

    /**
     * What the last export job drew with (null: none has read its config yet). Recorded by the job
     * itself, so a commit that lands as the user presses Export is on the side the job used. Compare
     * it with the launch state's watermark: that one is live, so a result is out of date as soon as
     * an edit is made, and applies again when the edit is taken back.
     */
    val exportRun: StateFlow<ExportRun?> = _exportRun.asStateFlow()

    var nextSelectedPos: Int = 0

    protected var exportPipeline: ExportPipelinePort? = exportPipeline

    protected var mediaLibrary: MediaLibraryPort? = null

    /**
 * Serializes non-export publication (coroutine Mutex — not JVM synchronized).
 * Fair, and [dispatch] asks for it in the call itself: intents of one thread apply in call order.
     */
    private val sessionMutex = Mutex()

    /**
     * Held by one config edit at a time; kotlinx [Mutex] serves waiters first come, first served.
     * Taken before [sessionMutex], never inside it.
     */
    private val configEdits = Mutex()

    /** The config last given to the launch state from the repository; null before the first. Written on Main. */
    @Volatile
    private var syncedWaterMark: WaterMark? = null
    private var exportJob: Job? = null
    /** The newest export job, also after a cancel: the next run starts when it has ended. */
    private var lastExportJob: Job? = null
    /** Bumps on each [startExport] so a cancelled job's finally cannot clobber a newer run. */
    private var exportGeneration: Int = 0

    /** How the job of [exportRun] wrote its files. Written on the run's thread, next to [exportRun]. */
    private var exportOutput: ExportOutput? = null

    /** Counts [resetJobStatus]. A host calls that when something the Session cannot see changes, as the folder. */
    @Volatile
    private var jobResets: Int = 0

    /**
     * Test hook: runs after a config emission is observed and **before** [sessionMutex]
     * is acquired. Production leaves this null.
     */
    internal var beforeWaterMarkSyncLock: (suspend () -> Unit)? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            waterMarkRepo.waterMark.collect {
                beforeWaterMarkSyncLock?.invoke()
                sessionMutex.withLock {
                    // The photos' job states stay as they are: iOS still saves a finished job's
                    // outputs to Photos. [exportRun] tells its result is out of date, and the next
                    // export writes every photo again.
                    onMain {
                        // The edit paths publish on their own: their echo has nothing left to do.
                        if (waterMarkRepo.currentConfig() != syncedWaterMark) publishLiveConfig()
                    }
                }
            }
        }
    }

    fun dispatch(intent: AppIntent) {
        when (intent) {
            is AppIntent.ApplyConfig -> applyConfig(intent.change)
            is AppIntent.ApplyTextStyle -> applyTextStyle(intent.style)
            is AppIntent.RequestExport, AppIntent.CancelExport -> {
                viewModelScope.launch(Dispatchers.Default) { applyIntent(intent) }
            }
            // Undispatched, as in applyConfig: the intent takes its place in the order in this call,
            // and from the main thread it is published when the call returns unless one is pending.
            else -> viewModelScope.launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                applyIntent(intent)
            }
        }
    }

    protected suspend fun applyIntent(intent: AppIntent) {
        when (intent) {
            is AppIntent.RequestExport -> {
                startExport(intent.images)
            }
            AppIntent.CancelExport -> {
                exportJob?.cancel()
                exportJob = null
            }
            is AppIntent.ApplyConfig -> {
                applyConfigInOrder(intent.change)
            }
            is AppIntent.ApplyTextStyle -> {
                applyConfigInOrder(WatermarkConfigChange.TextStyle(intent.style))
            }
            else -> {
                val configAtCall = syncedWaterMark
                sessionMutex.withLock {
                    reduceAndPublish(intent, configAtCall)
                }
            }
        }
    }

    /**
     * Runs [block] on the main thread, in place when already there: `withContext` may queue it
     * behind an outer unconfined block, and then a same-frame edit would not be done on return.
     */
    private suspend inline fun <T> onMain(crossinline block: suspend () -> T): T =
        if (Dispatchers.Main.immediate.isDispatchNeeded(EmptyCoroutineContext)) {
            withContext(Dispatchers.Main.immediate) { block() }
        } else {
            block()
        }

    /** [proposed], or the newer config when an edit was published since [configAtCall]. Main only. */
    private fun newestConfig(proposed: WaterMark, configAtCall: WaterMark?): WaterMark =
        syncedWaterMark?.takeIf { configAtCall != null && it != configAtCall } ?: proposed

    /**
 * Snapshot read → reduce → write on the main thread ([onMain]) with no suspend between.
 * Launch is published with CAS [MutableStateFlow.update] so concurrent [applyOffset] is merged.
     */
    private suspend fun reduceAndPublish(intent: AppIntent, configAtCall: WaterMark?) {
        onMain {
            val before = currentSnapshot()
            val upToDate = if (intent is AppIntent.EnterEditor) {
                intent.copy(waterMark = newestConfig(intent.waterMark, configAtCall))
            } else {
                intent
            }
            val result = reduceSessionUi(before, upToDate)
            if (result !== before &&
                (intent is AppIntent.EnterEditor || intent is AppIntent.DismissGallery && intent.selected)
            ) {
                nextSelectedPos = 0
            }
            _launchScreenUiStateFlow.update { current ->
                mergeLaunchPreservingLiveImages(
                    reduced = result.launch,
                    live = current,
                    before = before.launch,
                )
            }
            _galleryPickedImageList.value = result.galleryPicked
            _uiState.value = result.dialogUi
        }
    }

    private fun currentSnapshot(): SessionUiSnapshot = SessionUiSnapshot(
        launch = _launchScreenUiStateFlow.value,
        galleryPicked = _galleryPickedImageList.value,
        dialogUi = _uiState.value,
    )

    /**
     * Freeze export inputs from the Session snapshot only (E1).
     * Session list is offset/selection truth; caller object last if URI unknown to Session.
     */
    private fun resolveExportImages(requested: List<ImageInfo>): List<ImageInfo> {
        if (requested.isEmpty()) return emptyList()
        val sessionList = _launchScreenUiStateFlow.value.selectedImageList
        val resolved = requested.map { req ->
            sessionList.firstOrNull { it.uri == req.uri } ?: req
        }
        // The watermark changed or a photo was moved since the last job: none of its outputs counts as
        // done. The run decides again when it starts; this keeps them out of the progress until then.
        val last = _exportRun.value
        if (last != null && !last.matches(syncedWaterMark ?: last.waterMark, resolved)) requeueExported(resolved)
        return resolved
    }

    /**
     * Photos an earlier job exported are exported again: what it drew is out of date. So is what a
     * cancelled job is still drawing: no longer [JobState.Ing], that photo does not take its outcome.
     */
    private fun requeueExported(images: List<ImageInfo>) {
        for (info in images) {
            if (info.jobState is JobState.Success || info.jobState is JobState.Ing) {
                info.jobState = JobState.Ready
                info.result = null
            }
        }
    }

    private suspend fun applyConfigChange(change: WatermarkConfigChange) {
        when (change) {
            is WatermarkConfigChange.Text -> configEditor.updateText(change.text)
            is WatermarkConfigChange.Icon -> configEditor.updateIcon(change.icon)
            is WatermarkConfigChange.MarkMode -> configEditor.updateMarkMode(change.mode)
            is WatermarkConfigChange.Color -> configEditor.updateTextColor(change.color)
            is WatermarkConfigChange.AlphaPercent -> configEditor.updateAlpha(change.percent)
            is WatermarkConfigChange.Transform -> configEditor.updateTransform(change.size, change.degree, change.repeatOffsetX, change.repeatOffsetY)
            is WatermarkConfigChange.Degree -> configEditor.updateDegree(change.degree)
            is WatermarkConfigChange.TextSize -> configEditor.updateTextSize(change.size)
            is WatermarkConfigChange.Typeface -> configEditor.updateTextTypeface(change.typeface)
            is WatermarkConfigChange.FontSelection ->
                configEditor.updateFontSelection(change.ref, change.supportedStyles)
            is WatermarkConfigChange.TextStyle -> configEditor.updateTextStyle(change.style)
            is WatermarkConfigChange.TileMode -> configEditor.updateTileMode(change.tileMode)
            is WatermarkConfigChange.HorizontalGap -> configEditor.updateHorizon(change.gap)
            is WatermarkConfigChange.VerticalGap -> configEditor.updateVertical(change.gap)
        }
    }

    fun resetJobStatus() {
        jobResets += 1
        // E1: product export path owns job flags on Session list entries.
        _launchScreenUiStateFlow.value.selectedImageList.forEach {
            if (it.jobState !is JobState.Ready) it.jobState = JobState.Ready
        }
        _exportJobState.value = ExportJobState()
    }

    fun markExportFinished(completedCount: Int, totalCount: Int) {
        setExportJobState(
            ExportJobState(
                isFinished = true,
                completedCount = completedCount,
                totalCount = totalCount,
                successCount = completedCount,
                failureCount = 0,
                processedCount = completedCount,
            ),
        )
    }

    protected fun setExportJobState(state: ExportJobState) {
        _exportJobState.value = state
    }

    fun requestExport(images: List<ImageInfo>) {
        val resolved = resolveExportImages(images)
        // Eager isSaving on the caller's frame (UI thread) so the export sheet cannot dismiss
        // and bottom actions cannot unmount under the Retry finger before Default dispatch runs.
        showExportStarted(resolved)
        dispatch(AppIntent.RequestExport(resolved))
    }

    /**
     * Shows a run as saving before it has a thread: it may first wait for the photos of a cancelled
     * one, and the hosts lock the export's settings on `isSaving`.
     */
    private fun showExportStarted(images: List<ImageInfo>) {
        // No run would end this progress, or it has nothing to show.
        if (exportPipeline == null || images.isEmpty()) return
        val priorSuccess = images.count { it.jobState is JobState.Success }
        setExportJobState(
            ExportJobState(
                isSaving = true,
                isFinished = false,
                completedCount = priorSuccess,
                totalCount = images.size,
                successCount = priorSuccess,
                failureCount = 0,
                processedCount = priorSuccess,
            ),
        )
    }

    /**
     * Cancel the in-flight export job **synchronously** (D2).
     * Does not wait for a Default-dispatcher dispatch hop; the job is cancelled immediately so
     * cooperative cancel is observed at the next suspend point in the export loop.
     */
    open fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
    }

    suspend fun dispatchAndAwait(intent: AppIntent) = applyIntent(intent)

    /**
     * Generation-scoped EnterEditor (+ optional SelectCurrent) publication (F12/F16).
     *
     * Under [sessionMutex], a single [stillValid] check gates all selection StateFlow writes
     * on [Dispatchers.Main.immediate], with no suspension between the check and publication.
     * When [stillValid] is false, nothing is written. No publish-then-rollback.
     *
     * @return true if published; false if skipped.
     */
    suspend fun publishEditorSelectionIf(
        stillValid: () -> Boolean,
        selected: List<ImageInfo>,
        waterMark: WaterMark,
        focusUriIfNotFirst: MediaRef? = null,
        gallerySnapshot: List<Image> = emptyList(),
    ): Boolean {
        val configAtCall = syncedWaterMark
        return sessionMutex.withLock {
            var published = false
            withContext(Dispatchers.Main.immediate) {
                // Single validity check immediately before any StateFlow write.
                if (!stillValid()) return@withContext
                // Same selection-boundary reset as [enterEditor] (iOS progressive import path).
                if (!_exportJobState.value.isSaving) {
                    resetJobStatus()
                }
                val before = currentSnapshot()
                val enter = reduceSessionUi(
                    before,
                    AppIntent.EnterEditor(
                        selected = selected,
                        gallerySnapshot = gallerySnapshot,
                        waterMark = newestConfig(waterMark, configAtCall),
                    ),
                )
                var mid = enter

                if (
                    focusUriIfNotFirst != null &&
                    selected.firstOrNull()?.uri != focusUriIfNotFirst
                ) {
                    val select = reduceSessionUi(
                        mid,
                        AppIntent.SelectCurrent(focusUriIfNotFirst),
                    )
                    mid = select
                }

                if (selected.isNotEmpty()) nextSelectedPos = 0

                _launchScreenUiStateFlow.update { current ->
                    mergeLaunchPreservingLiveImages(
                        reduced = mid.launch,
                        live = current,
                        before = before.launch,
                    )
                }
                _galleryPickedImageList.value = mid.galleryPicked
                _uiState.value = mid.dialogUi
                published = true
            }
            published
        }
    }

    /**
     * Apply a config change only if [stillValid] is true immediately before the write (F16 icon).
     * Does not roll back a completed DataStore write; callers must not treat a null return as
     * "config was never attempted" when [stillValid] flipped during a suspending store edit —
     * icon host code re-checks generation after return and skips host-side bind when stale.
     *
     * On success, publishes the **live repository config** into LaunchScreenState so preview does
     * not patch a lagged Session object, and returns that [WaterMark]. A stored edit (text, icon,
     * font) is on disk by then; a live edit is stored right behind it.
     */
    suspend fun applyConfigIf(
        stillValid: () -> Boolean,
        change: WatermarkConfigChange,
    ): WaterMark? = applyConfigInOrder(change, stillValid)

    private val WatermarkConfigChange.isStoredEdit: Boolean
        get() = this is WatermarkConfigChange.Text ||
            this is WatermarkConfigChange.Icon ||
            this is WatermarkConfigChange.FontSelection

    /**
     * The one path of every config edit. It waits in the caller's context and goes to Main only for
     * steps that do not suspend, so a caller that blocks the main thread cannot deadlock on it.
     */
    private suspend fun applyConfigInOrder(
        change: WatermarkConfigChange,
        stillValid: (() -> Boolean)? = null,
    ): WaterMark? = configEdits.withLock {
        when {
            !change.isStoredEdit -> {
                waterMarkRepo.awaitLoaded()
                // One uninterrupted main-thread step, as every selection publication is.
                onMain { if (stillValid?.invoke() == false) null else writeAndPublish(change) }
            }
            // No selection may be published between the check and the write.
            stillValid != null -> sessionMutex.withLock {
                if (stillValid()) writeAndPublish(change) else null
            }
            else -> writeAndPublish(change)
        }
    }

    private suspend fun writeAndPublish(change: WatermarkConfigChange): WaterMark {
        applyConfigChange(change)
        return onMain { publishLiveConfig() }
    }

    /** Main only. Does not suspend: every caller has read the store. The photos' job states stay (see the collector). */
    private suspend fun publishLiveConfig(): WaterMark {
        val latest = waterMarkRepo.currentConfig()
        syncedWaterMark = latest
        _launchScreenUiStateFlow.update { if (it.waterMark == latest) it else it.copy(waterMark = latest) }
        return latest
    }

    /** Returns when every config edit made before the call is on disk; throws when the store refuses it. */
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    @kotlin.native.HiddenFromObjC
    suspend fun flushConfig() {
        configEdits.withLock { }
        waterMarkRepo.flush()
    }

    suspend fun exportAndAwait(images: List<ImageInfo>) {
        val resolved = resolveExportImages(images)
        startExport(resolved)?.join()
    }

    /**
     * One export run. [ExportPipelinePort.maxParallelExports] photos run at once, claimed in batch
     * order. Everything but [ExportPipelinePort.exportOne] itself runs on one confined dispatcher,
     * so counts and [ImageInfo] job flags have a single writer.
     */
    private fun startExport(images: List<ImageInfo>): Job? {
        val pipeline = exportPipeline ?: return null
        val generation = ++exportGeneration
        exportJob?.cancel()
        // After the new generation, so that a cancelled run cannot end this progress.
        showExportStarted(images)
        val previousRun = lastExportJob
        // Atomic: a run that is cancelled before it got a thread still waits for the one before it, as
        // the next run relies on, and still ends the progress that [showExportStarted] has shown.
        @OptIn(DelicateCoroutinesApi::class)
        val job = viewModelScope.launch(Dispatchers.Default.limitedParallelism(1), CoroutineStart.ATOMIC) {
            if (images.isEmpty()) {
                if (generation == exportGeneration) setExportJobState(ExportJobState())
                return@launch
            }
            val runJob = coroutineContext.job
            var successCount = 0
            var failureCount = 0
            var cancelledInFlight = 0
            fun publishExportState(saving: Boolean, finished: Boolean) {
                if (generation != exportGeneration) return
                val processed = successCount + failureCount + cancelledInFlight
                setExportJobState(
                    ExportJobState(
                        isSaving = saving,
                        isFinished = finished,
                        completedCount = successCount,
                        totalCount = images.size,
                        successCount = successCount,
                        failureCount = failureCount,
                        processedCount = processed,
                        inFlightCount = images.count { it.jobState is JobState.Ing },
                    ),
                )
            }
            suspend fun exportPhoto(info: ImageInfo, config: WaterMark, prefs: UserPreferences) {
                try {
                    // D1: consume typed ExportOutcome; bridge to Result<MediaRef> for hosts until D5.
                    val outcome = pipeline.exportOffRunThread(info, config, prefs)
                    // Queued again meanwhile ([requeueExported], [resetJobStatus]): this file is out of date.
                    if (info.jobState !is JobState.Ing) return
                    when (outcome) {
                        is ExportOutcome.Success -> {
                            val media = outcome.media
                            info.width = media.width
                            info.height = media.height
                            val result = outcome.toLegacyResult()
                            info.result = result
                            info.jobState = JobState.Success(result)
                            successCount += 1
                        }
                        is ExportOutcome.Failure -> {
                            val result = outcome.toLegacyResult()
                            info.result = result
                            info.jobState = JobState.Failure(result)
                            failureCount += 1
                        }
                    }
                } catch (e: CancellationException) {
                    // Never map cancel to FILE_NOT_FOUND. Leave item terminal if it was in-flight.
                    if (info.jobState is JobState.Ing) {
                        val cancelled = Result.failure<MediaRef>(
                            null,
                            code = ExportErrorCodes.CANCELLED,
                            message = e.message ?: "export cancelled",
                        )
                        info.result = cancelled
                        info.jobState = JobState.Failure(cancelled)
                        cancelledInFlight += 1
                    }
                    // A cancel that came from the port ends the whole run, not only this photo.
                    runJob.cancel(e)
                    throw e
                } catch (e: Exception) {
                    if (info.jobState !is JobState.Ing) return
                    val failure = Result.failure<MediaRef>(
                        null,
                        code = ExportErrorCodes.FILE_NOT_FOUND,
                        message = e.message ?: "export failed",
                    )
                    info.result = failure
                    info.jobState = JobState.Failure(failure)
                    failureCount += 1
                }
                publishExportState(saving = true, finished = false)
            }
            try {
                // A cancelled run may still be inside its last photos, and a retry has the same
                // ImageInfo objects: they get their final state before this run touches them.
                withContext(NonCancellable) { previousRun?.join() }
                ensureActive()
                val config = waterMarkRepo.currentConfig()
                val prefs = userConfigRepo.userPreferences.first()
                ensureActive()
                // D2 retry policy: preserve prior Success (no double-export) while an export now would
                // write the same file; clear stuck Ing; re-queue Failure as Ready so retry can re-run
                // failed items only. Decided here, not when the export was asked for: a photo of a
                // cancelled run may have succeeded since, with the watermark or placement of that run.
                // Before it only [showExportStarted] is published. iOS saves the successes it sees to
                // Photos, but none until a photo is Ing or has a new output, which comes after this.
                val run = ExportRun(config, exportPlacements(images))
                val output = ExportOutput(prefs.outputFormat, prefs.compressLevel, jobResets)
                if (_exportRun.value?.let { it != run || exportOutput != output } == true) requeueExported(images)
                for (info in images) {
                    when (info.jobState) {
                        is JobState.Ing -> info.jobState = JobState.Ready
                        is JobState.Failure -> {
                            info.jobState = JobState.Ready
                            info.result = null
                        }
                        else -> Unit
                    }
                }
                exportOutput = output
                _exportRun.value = run
                successCount = images.count { it.jobState is JobState.Success }
                publishExportState(saving = true, finished = false)
                val remaining = images.filter { it.jobState !is JobState.Success }
                if (remaining.isNotEmpty()) {
                    val slots = Semaphore(pipeline.maxParallelExports(remaining).coerceIn(1, remaining.size))
                    coroutineScope {
                        for (info in remaining) {
                            slots.acquire()
                            // Cooperative cancel: stop starting later items.
                            ensureActive()
                            // The same item listed twice: exported once, as after a success before it.
                            if (info.jobState is JobState.Success || info.jobState is JobState.Ing) {
                                slots.release()
                                continue
                            }
                            info.jobState = JobState.Ing
                            publishExportState(saving = true, finished = false)
                            launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    exportPhoto(info, config, prefs)
                                } finally {
                                    slots.release()
                                }
                            }
                        }
                    }
                }
            } finally {
                // Always leave isSaving and clear any stuck Ing (cancel / failure / success).
                for (info in images) {
                    if (info.jobState is JobState.Ing) {
                        val cancelled = Result.failure<MediaRef>(
                            null,
                            code = ExportErrorCodes.CANCELLED,
                            message = "export cancelled",
                        )
                        info.result = cancelled
                        info.jobState = JobState.Failure(cancelled)
                    }
                }
                successCount = images.count { it.jobState is JobState.Success }
                failureCount = images.count {
                    it.jobState is JobState.Failure &&
                        it.result?.code != ExportErrorCodes.CANCELLED
                }
                cancelledInFlight = images.count {
                    it.jobState is JobState.Failure &&
                        it.result?.code == ExportErrorCodes.CANCELLED
                }
                // Cancelled in-flight counts toward failureCount for taxonomy honesty in processed
                // split: processed = success + non-cancel failure + cancel; expose cancel inside
                // failureCount? Plan: success / failure / processed. Count cancel as processed
                // via cancelledInFlight folded into processedCount; failureCount = hard failures only.
                publishExportState(saving = false, finished = true)
            }
        }
        exportJob = job
        lastExportJob = job
        return job
    }

    /**
     * Runs the photo on [Dispatchers.Default], away from the run's single thread (a port may work
     * without changing dispatcher). An outcome the port returned counts even when a cancel arrived
     * meanwhile: the file exists, and a retry must not write it twice.
     */
    private suspend fun ExportPipelinePort.exportOffRunThread(
        info: ImageInfo,
        config: WaterMark,
        prefs: UserPreferences,
    ): ExportOutcome {
        var outcome: ExportOutcome? = null
        try {
            withContext(Dispatchers.Default) { outcome = exportOne(info, config, prefs) }
        } catch (e: CancellationException) {
            return outcome ?: throw e
        }
        return outcome!!
    }

    fun goTemplate() = dispatch(AppIntent.GoTemplate)
    fun resetEditDialog() = dispatch(AppIntent.ResetEditDialog)
    fun goTemplateEdit() = dispatch(AppIntent.GoEdit)
    fun useTemplate(template: Template) = dispatch(AppIntent.UseTemplate(template))
    fun goEditDialog() = dispatch(AppIntent.GoEditDialog)
    fun onBackPressed() = dispatch(AppIntent.NavigateBack)

    /** E0: open About from Launch (default) or Editor. */
    fun openAbout(returnTo: me.rosuh.easywatermark.ui.LaunchScreenUiState) =
        dispatch(AppIntent.OpenAbout(returnTo = returnTo))
    fun resetGalleryData() = dispatch(AppIntent.ResetGalleryData)

    fun selectImage(ref: MediaRef) = dispatch(AppIntent.SelectCurrent(ref))

    fun openGalleryWithImages(images: List<Image>) = dispatch(AppIntent.GalleryLoaded(images))

    fun loadGallery() {
        val library = mediaLibrary ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val images = library.listImages()
            applyIntent(AppIntent.GalleryLoaded(images))
        }
    }

    fun enterEditor(
        selected: List<ImageInfo>,
        gallerySnapshot: List<Image> = emptyList(),
        waterMark: WaterMark = _launchScreenUiStateFlow.value.waterMark,
    ) {
        // New selection batch must not inherit prior export finished/success chrome.
        // Never wipe an in-flight export; filmstrip focus uses SelectCurrent (not this path).
        if (!_exportJobState.value.isSaving) {
            resetJobStatus()
        }
        dispatch(AppIntent.EnterEditor(selected, gallerySnapshot, waterMark))
    }

    fun applyConfig(change: WatermarkConfigChange) {
        // Undispatched: the edit takes its place in the order, and a live one finishes, in this call.
        viewModelScope.launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            applyConfigInOrder(change)
        }
    }

    fun applyTextStyle(style: TextPaintStyle) = applyConfig(WatermarkConfigChange.TextStyle(style))

    /**
     * Synchronous offset commit — sole production entry (UI/Main callers only).
     *
     * E1: pure Session CAS on [launchScreenUiStateFlow]. List entry and cur share the same
     * committed object when URI matches. Offset-only: preserves dims/job flags from the
     * existing list entry; does not mutate the caller object. Missing URI is a no-op.
     * Do not invent a second async [AppIntent] path or cross-thread fire-and-forget dual write.
     */
    fun applyOffset(info: ImageInfo) {
        _launchScreenUiStateFlow.update { current ->
            val index = current.selectedImageList.indexOfFirst { it.uri == info.uri }
            if (index < 0) return@update current
            val existing = current.selectedImageList[index]
            val isCurrentFocus = current.curImageInfo?.uri == existing.uri
            if (existing.offsetX == info.offsetX && existing.offsetY == info.offsetY) {
                // Same offsets → keep existing list identity; rebind cur if needed.
                return@update if (isCurrentFocus && current.curImageInfo !== existing) {
                    current.copy(curImageInfo = existing)
                } else {
                    current
                }
            }
            val controlsSessionDefault = isCurrentFocus &&
                (current.defaultClampAnchorUri == null || current.defaultClampAnchorUri == existing.uri)
            if (controlsSessionDefault) {
                val newList = current.selectedImageList.mapIndexed { idx, item ->
                    when {
                        idx == index -> item.copy(
                            offsetX = info.offsetX,
                            offsetY = info.offsetY,
                            hasCustomOffset = false,
                        )
                        !item.hasCustomOffset -> item.copy(
                            offsetX = info.offsetX,
                            offsetY = info.offsetY,
                        )
                        else -> item
                    }
                }
                current.copy(
                    selectedImageList = newList,
                    curImageInfo = newList[index],
                    defaultClampOffsetX = info.offsetX,
                    defaultClampOffsetY = info.offsetY,
                    defaultClampAnchorUri = existing.uri,
                )
            } else {
                val committed = existing.copy(
                    offsetX = info.offsetX,
                    offsetY = info.offsetY,
                    hasCustomOffset = true,
                )
                val newList = current.selectedImageList.toMutableList().also { it[index] = committed }
                val newCur = if (isCurrentFocus) committed else current.curImageInfo
                current.copy(
                    selectedImageList = newList,
                    curImageInfo = newCur,
                )
            }
        }
    }
}
